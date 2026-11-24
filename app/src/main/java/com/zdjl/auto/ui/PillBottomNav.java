package com.zdjl.auto.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;
import android.view.Choreographer;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.TextView;

import androidx.appcompat.content.res.AppCompatResources;

import com.zdjl.auto.R;

import java.util.ArrayList;
import java.util.List;

/**
 * XGesture 式底栏（三档样式 + 实时玻璃 backdrop）。
 *
 * <p>v2.37.70 三档：0 经典毛玻璃（通栏带文字+蓝色高亮） 1 液态玻璃（通栏悬浮胶囊带文字）
 * 2 Miuix 悬浮导航（窄幅居中纯图标）。
 *
 * <p>v2.37.71 实时毛玻璃（对齐 XGesture 底部导航 backdrop）：
 * Choreographer 节拍抓取 fragment_container（胶囊底下的内容区）画面 → 缩小采样 →
 * 绘制在本视图内（API31+ 由 RenderEffect 做硬件模糊，24~30 用盒式模糊兜底），
 * 再叠胶囊描边/高光/半透明底。绘制顺序 background → onDraw → 子视图，
 * 正好形成「内容模糊 → 玻璃材质 → 图标」三层，内容从胶囊底下穿过时实时透出。
 */
public class PillBottomNav extends LinearLayout {

    /** 选中项回调，签名对齐原 BottomNavigationView 的监听器，MainActivity 可平滑替换。 */
    public interface OnItemSelectedListener {
        boolean onNavigationItemSelected(MenuItem item);
    }

    /** 延迟持有的 Menu（PopupMenu 内部 MenuBuilder），便于皮肤切换时改菜单。 */
    private static final class MenuHolder {
        android.view.Menu menu;
    }

    /** 采样缩小倍率：缩小后模糊更省、放大后有玻璃柔感。 */
    private static final float SAMPLE_SCALE = 0.35f;

    /** 模糊半径（缩小后位图坐标系的 px）。 */
    private static final float BLUR_RADIUS_PX = 14f;

    private final MenuHolder menuHolder;
    private final List<Integer> itemIds = new ArrayList<>();
    private OnItemSelectedListener listener;
    private int selectedId = 0;
    private int colorActive;
    private int colorInactive;
    private int mode = 2;
    private boolean showLabels = false;

    // ---- 实时玻璃 backdrop ----
    private View sampleRoot;
    private Bitmap blurBuf;
    private Canvas blurCanvas;
    private final Paint blurPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Rect blurDst = new Rect();
    private final int[] locSelf = new int[2];
    private final int[] locSample = new int[2];
    private int frameCount;
    private boolean blurRunning;
    private android.graphics.drawable.Drawable glassFrame;

    private final Choreographer.FrameCallback frameLoop = new Choreographer.FrameCallback() {
        @Override
        public void doFrame(long frameTimeNanos) {
            if (!blurRunning || getVisibility() != VISIBLE) {
                return;
            }
            if (!isAttachedToWindow()) {
                // 还没 attach：跳过本帧但保持循环，attach 后自动恢复采样
                Choreographer.getInstance().postFrameCallback(this);
                return;
            }
            // 半帧率（~30fps）够用，软件采样太密会拖累滚动
            frameCount++;
            if (frameCount % 2 == 0) {
                captureBackdrop();
                invalidate();
            }
            Choreographer.getInstance().postFrameCallback(this);
        }
    };

    public PillBottomNav(Context context, AttributeSet attrs) {
        super(context, attrs);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        // ViewGroup 默认跳过 onDraw，玻璃 backdrop（模糊+胶囊框）全靠 onDraw 画
        setWillNotDraw(false);
        setPadding(dp(6), 0, dp(6), 0);

        colorActive = 0xFF1B1B1F;
        colorInactive = 0xFF79747E;

        int menuRes = 0;
        if (attrs != null) {
            for (int i = 0; i < attrs.getAttributeCount(); i++) {
                if ("menu".equals(attrs.getAttributeName(i))) {
                    menuRes = attrs.getAttributeResourceValue(i, 0);
                }
            }
        }
        menuHolder = new MenuHolder();
        if (menuRes != 0) {
            PopupMenu pm = new PopupMenu(context, this);
            pm.getMenuInflater().inflate(menuRes, pm.getMenu());
            menuHolder.menu = pm.getMenu();
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (sampleRoot == null) {
            // 胶囊底下的内容区：实时采样的来源
            sampleRoot = getRootView().findViewById(R.id.fragment_container);
        }
        // 强制重启采样循环：setGlassFrame 可能在 attach 前就把 blurRunning 置 true，
        // 旧循环在那时的空转里死掉过，不重启的话玻璃 backdrop 永远不出现
        stopBlur();
        startBlur();
    }

    @Override
    protected void onDetachedFromWindow() {
        stopBlur();
        super.onDetachedFromWindow();
    }

    private void startBlur() {
        if (!blurRunning && glassFrame != null) {
            blurRunning = true;
            Choreographer.getInstance().postFrameCallback(frameLoop);
        }
    }

    private void stopBlur() {
        blurRunning = false;
        Choreographer.getInstance().removeFrameCallback(frameLoop);
    }

    /** 三档样式（见 {@link BottomNavStyle}），切换后需 rebuildItems() 重建条目。 */
    public void setMode(int m) {
        mode = m;
        if (m == BottomNavStyle.CLASSIC) {
            showLabels = true;
            colorActive = 0xFF1B4FC4;
        } else if (m == BottomNavStyle.LIQUID) {
            showLabels = true;
            colorActive = 0xFF1B1B1F;
        } else {
            showLabels = false;
            colorActive = 0xFF1B1B1F;
        }
    }

    /** 设置玻璃材质层（胶囊描边/高光/半透明底，叠在模糊内容之上）。 */
    public void setGlassFrame(int resId) {
        glassFrame = AppCompatResources.getDrawable(getContext(), resId);
        if (glassFrame != null) {
            startBlur();
        }
        invalidate();
    }

    /** 供皮肤切换后（菜单项被增删/改名/换图标）重建条目。 */
    public void rebuildItems() {
        removeAllViews();
        itemIds.clear();
        if (menuHolder.menu == null) {
            return;
        }
        for (int i = 0; i < menuHolder.menu.size(); i++) {
            MenuItem item = menuHolder.menu.getItem(i);
            if (item == null || !item.isVisible()) {
                continue;
            }
            addView(buildItemView(item));
            itemIds.add(item.getItemId());
        }
        select(selectedId, false);
    }

    private View buildItemView(final MenuItem item) {
        Context ctx = getContext();
        LinearLayout it = new LinearLayout(ctx);
        it.setGravity(Gravity.CENTER);
        if (showLabels) {
            LayoutParams lp = new LayoutParams(0, LayoutParams.MATCH_PARENT, 1f);
            it.setLayoutParams(lp);

            ImageView icon = new ImageView(ctx);
            LayoutParams ilp = new LayoutParams(dp(24), dp(24));
            icon.setLayoutParams(ilp);
            Drawable(item, icon);
            it.addView(icon);

            TextView label = new TextView(ctx);
            label.setText(item.getTitle());
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            label.setMaxLines(1);
            LayoutParams tlp = new LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tlp.topMargin = dp(2);
            label.setLayoutParams(tlp);
            it.addView(label);
        } else {
            LayoutParams lp = new LayoutParams(dp(54), LayoutParams.MATCH_PARENT);
            it.setLayoutParams(lp);

            ImageView icon = new ImageView(ctx);
            LayoutParams ilp = new LayoutParams(dp(24), dp(24));
            icon.setLayoutParams(ilp);
            Drawable(item, icon);
            it.addView(icon);
        }
        TypedValue tv = new TypedValue();
        ctx.getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, tv, true);
        if (tv.resourceId != 0) {
            it.setBackgroundResource(tv.resourceId);
        }
        it.setTag(item.getItemId());

        it.setOnClickListener(v -> select(item.getItemId(), true));
        return it;
    }

    private void Drawable(MenuItem item, ImageView icon) {
        android.graphics.drawable.Drawable d = item.getIcon();
        if (d != null) {
            icon.setImageDrawable(d.mutate());
        }
    }

    /** 切换选中项；fire=false 时只刷视觉（程序化切 tab 用）。 */
    private void select(int id, boolean fire) {
        selectedId = id;
        for (int i = 0; i < getChildCount(); i++) {
            View v = getChildAt(i);
            boolean sel = v.getTag() instanceof Integer && (Integer) v.getTag() == id;
            ImageView icon = (ImageView) ((LinearLayout) v).getChildAt(0);
            int c = sel ? colorActive : colorInactive;
            icon.setColorFilter(c, android.graphics.PorterDuff.Mode.SRC_IN);
        }
        if (fire && listener != null) {
            MenuItem item = menuHolder.menu != null ? menuHolder.menu.findItem(id) : null;
            if (item != null) {
                listener.onNavigationItemSelected(item);
            }
        }
    }

    public void setOnItemSelectedListener(OnItemSelectedListener l) {
        listener = l;
    }

    public void setSelectedItemId(int id) {
        select(id, false);
    }

    public int getSelectedItemId() {
        return selectedId;
    }

    public android.view.Menu getMenu() {
        return menuHolder.menu;
    }

    // ================= 实时玻璃 backdrop =================

    private void captureBackdrop() {
        if (sampleRoot == null || getWidth() == 0 || getHeight() == 0) {
            return;
        }
        int bw = Math.max(1, (int) (getWidth() * SAMPLE_SCALE));
        int bh = Math.max(1, (int) (getHeight() * SAMPLE_SCALE));
        if (blurBuf == null || blurBuf.getWidth() != bw || blurBuf.getHeight() != bh) {
            blurBuf = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
            blurCanvas = new Canvas(blurBuf);
        }
        sampleRoot.getLocationInWindow(locSample);
        getLocationInWindow(locSelf);
        int dx = locSelf[0] - locSample[0];
        int dy = locSelf[1] - locSample[1];

        blurCanvas.save();
        Matrix m = new Matrix();
        m.setScale(SAMPLE_SCALE, SAMPLE_SCALE);
        m.preTranslate(-dx, -dy);
        blurCanvas.concat(m);
        try {
            sampleRoot.draw(blurCanvas);
        } catch (Throwable ignored) {
            // 采样时视图树正在改动的竞态，丢一帧无妨
        }
        blurCanvas.restore();

        // 小位图两趟盒式模糊（缩小后位图只有几十像素，30fps 毫无压力）
        boxBlur(blurBuf, Math.max(1, (int) BLUR_RADIUS_PX));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        // 1) 底下内容的模糊画面，裁剪成胶囊形（圆角外不露模糊）
        if (blurBuf != null && glassFrame != null) {
            int w = getWidth();
            int h = getHeight();
            if (clipPath == null || clipW != w || clipH != h) {
                clipW = w;
                clipH = h;
                clipPath = new android.graphics.Path();
                clipPath.addRoundRect(new android.graphics.RectF(0, 0, w, h),
                        h / 2f, h / 2f, android.graphics.Path.Direction.CW);
            }
            canvas.save();
            canvas.clipPath(clipPath);
            blurDst.set(0, 0, w, h);
            canvas.drawBitmap(blurBuf, null, blurDst, blurPaint);
            canvas.restore();
        }
        // 2) 玻璃材质：皮肤半透明底 + 高光带 + 描边
        if (glassFrame != null) {
            glassFrame.setBounds(0, 0, getWidth(), getHeight());
            glassFrame.draw(canvas);
        }
    }

    private android.graphics.Path clipPath;
    private int clipW;
    private int clipH;

    /** API 24~30 的模糊兜底：水平 + 垂直两趟盒式模糊（位图只有几十像素）。 */
    private static void boxBlur(Bitmap bitmap, int radius) {
        int w = bitmap.getWidth();
        int h = bitmap.getHeight();
        int[] pix = new int[w * h];
        bitmap.getPixels(pix, 0, w, 0, 0, w, h);
        int[] tmp = new int[w * h];
        blurPass(pix, tmp, w, h, radius, true);
        blurPass(tmp, pix, w, h, radius, false);
        bitmap.setPixels(pix, 0, w, 0, 0, w, h);
    }

    /** 一趟一维盒式模糊。 */
    private static void blurPass(int[] src, int[] dst, int w, int h, int r, boolean horizontal) {
        int div = r + r + 1;
        if (horizontal) {
            for (int y = 0; y < h; y++) {
                int sr = 0, sg = 0, sb = 0;
                for (int x = -r; x <= r; x++) {
                    int xx = Math.min(Math.max(x, 0), w - 1);
                    int p = src[y * w + xx];
                    sr += (p >> 16) & 0xFF;
                    sg += (p >> 8) & 0xFF;
                    sb += p & 0xFF;
                }
                for (int x = 0; x < w; x++) {
                    dst[y * w + x] = 0xFF000000 | ((sr / div) << 16) | ((sg / div) << 8) | (sb / div);
                    int out = Math.max(x - r, 0);
                    int in = Math.min(x + r + 1, w - 1);
                    int po = src[y * w + out];
                    int pi = src[y * w + in];
                    sr += ((pi >> 16) & 0xFF) - ((po >> 16) & 0xFF);
                    sg += ((pi >> 8) & 0xFF) - ((po >> 8) & 0xFF);
                    sb += (pi & 0xFF) - (po & 0xFF);
                }
            }
        } else {
            for (int x = 0; x < w; x++) {
                int sr = 0, sg = 0, sb = 0;
                for (int y = -r; y <= r; y++) {
                    int yy = Math.min(Math.max(y, 0), h - 1);
                    int p = src[yy * w + x];
                    sr += (p >> 16) & 0xFF;
                    sg += (p >> 8) & 0xFF;
                    sb += p & 0xFF;
                }
                for (int y = 0; y < h; y++) {
                    dst[y * w + x] = 0xFF000000 | ((sr / div) << 16) | ((sg / div) << 8) | (sb / div);
                    int out = Math.max(y - r, 0);
                    int in = Math.min(y + r + 1, h - 1);
                    int po = src[out * w + x];
                    int pi = src[in * w + x];
                    sr += ((pi >> 16) & 0xFF) - ((po >> 16) & 0xFF);
                    sg += ((pi >> 8) & 0xFF) - ((po >> 8) & 0xFF);
                    sb += (pi & 0xFF) - (po & 0xFF);
                }
            }
        }
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }
}
