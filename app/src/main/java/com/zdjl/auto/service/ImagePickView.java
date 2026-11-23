package com.zdjl.auto.service;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * v2.37.51 图片模板截取层：照搬 TouchTool ImagePicker 源码。
 * <p>交互照抄 float_picker_area.xml + ImagePicker：
 * <ul>
 * <li>空框：按下拖动画框（右下角跟随）；原地点击吸附命中的可操作控件区域；有框时原地点击清空框；</li>
 * <li>有框：左上/右下 16dp 拖块改大小；框内拖动整体移动；点击下半屏=右下角慢速微调（dx÷5），
 *     上半屏=左上角慢速微调；微调时画面自动放大（最高 5 倍、中心对准框）；</li>
 * <li>框外区域 DST_OUT 挖洞变暗，框线 1px 主色；</li>
 * <li>按钮组（← 返回 / ✓ 确定 / ⛶ 全屏切换）跟随框定位：框下优先、放不下上移、再不行画框内部，
 *     空框时贴底居中。</li>
 * </ul>
 */
@SuppressLint("ClickableViewAccessibility")
class ImagePickView extends FrameLayout {
    private static final int MODE_NONE = 0;
    private static final int MODE_BR = 1;
    private static final int MODE_TL = 2;
    private static final int MODE_MOVE = 3;
    private static final int MODE_LOW_BR = 4;
    private static final int MODE_LOW_TL = 5;

    private final FloatingService s;
    private final Rect area = new Rect();
    private final Bitmap shot;
    private final float offset;
    private final Paint bitmapPaint;
    private final Paint markPaint;
    private final Paint markLinePaint;

    /** float_picker_area.xml：上下两个提示大区（点它=对应角慢速微调）。 */
    private final FrameLayout topArea;
    private final FrameLayout bottomArea;
    /** 选框容器：左上/右下两个拖块。 */
    private final FrameLayout markBox;
    private final View moveLeft;
    private final View moveRight;
    /** 底部按钮组：← ✓ ⛶。 */
    private final LinearLayout buttonBox;
    private final TextView fullButton;

    private float lastX, lastY;
    private int mode = MODE_NONE;
    private int moveMode = MODE_NONE;

    ImagePickView(FloatingService svc, Bitmap screenshot) {
        super(svc);
        s = svc;
        shot = screenshot;
        offset = s.dp(4);

        markPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        markPaint.setStyle(Paint.Style.FILL);
        markPaint.setXfermode(new android.graphics.PorterDuffXfermode(
                android.graphics.PorterDuff.Mode.DST_OUT));

        bitmapPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        bitmapPaint.setFilterBitmap(true);
        bitmapPaint.setDither(true);

        markLinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        markLinePaint.setStyle(Paint.Style.STROKE);
        markLinePaint.setStrokeWidth(1);
        markLinePaint.setColor(0xFF7C93F5); // TT colorPrimaryLight

        // ---- float_picker_area.xml 逐行等价构建 ----
        LinearLayout dimArea = new LinearLayout(svc);
        dimArea.setOrientation(LinearLayout.VERTICAL);
        addView(dimArea, new LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        topArea = new FrameLayout(svc);
        topArea.setBackgroundColor(0x88220000);
        TextView topHint = areaHintText("拖 动 改 变 位 置");
        topArea.addView(topHint, new LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT,
                Gravity.CENTER));
        dimArea.addView(topArea, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        bottomArea = new FrameLayout(svc);
        bottomArea.setBackgroundColor(0x88002200);
        TextView bottomHint = areaHintText("拖 动 改 变 大 小");
        bottomArea.addView(bottomHint, new LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT,
                Gravity.CENTER));
        dimArea.addView(bottomArea, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        markBox = new FrameLayout(svc);
        addView(markBox, new LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        moveLeft = dragHandleView("↖");
        markBox.addView(moveLeft, new LayoutParams(
                s.dp(16), s.dp(16), Gravity.START | Gravity.TOP));
        moveRight = dragHandleView("↘");
        markBox.addView(moveRight, new LayoutParams(
                s.dp(16), s.dp(16), Gravity.BOTTOM | Gravity.END));

        buttonBox = new LinearLayout(svc);
        buttonBox.setOrientation(LinearLayout.HORIZONTAL);
        buttonBox.setGravity(Gravity.CENTER);
        addView(buttonBox, new LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));

        TextView backButton = iconButton("←");
        backButton.setOnClickListener(v -> s.cancelImagePick());
        buttonBox.addView(backButton, iconBtnLp());
        buttonBox.addView(gap());
        TextView saveButton = iconButton("✓");
        saveButton.setOnClickListener(v -> {
            if (area.isEmpty()) {
                s.toast("拖拽框选一块区域，或点 ⛶ 选全屏");
                return;
            }
            s.imgPickRect = new Rect(area);
            s.confirmImagePick();
        });
        buttonBox.addView(saveButton, iconBtnLp());
        buttonBox.addView(gap());
        fullButton = iconButton("⛶");
        fullButton.setOnClickListener(v -> {
            if (area.isEmpty()) {
                area.set(0, 0, getWidth(), getHeight());
            } else {
                area.set(0, 0, 0, 0);
            }
            refreshUI();
        });
        buttonBox.addView(fullButton, iconBtnLp());

        // 布局完成后刷新一次（按钮组宽高就绪后定位才准）
        post(this::refreshUI);
    }

    private TextView areaHintText(String text) {
        TextView tv = new TextView(s);
        tv.setText(text);
        tv.setAlpha(0.1f);
        tv.setTextSize(48);
        tv.setTextColor(0xFFFFFFFF);
        return tv;
    }

    /** TT icon_drag_left_top / icon_drag_right_bottom：主色小拖块。 */
    private View dragHandleView(String glyph) {
        TextView tv = new TextView(s);
        tv.setText(glyph);
        tv.setTextColor(0xFF3D6BFB);
        tv.setTextSize(12);
        tv.setGravity(Gravity.CENTER);
        return tv;
    }

    /** TT defaultIconButtonFilled：主色圆形图标按钮。 */
    private TextView iconButton(String glyph) {
        TextView b = new TextView(s);
        b.setText(glyph);
        b.setTextColor(0xFFFFFFFF);
        b.setTextSize(17f);
        b.setGravity(Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(0xFF3D6BFB);
        b.setBackground(bg);
        b.setClickable(true);
        return b;
    }

    private LinearLayout.LayoutParams iconBtnLp() {
        return new LinearLayout.LayoutParams(s.dp(44), s.dp(44));
    }

    private View gap() {
        View v = new View(s);
        v.setLayoutParams(new LinearLayout.LayoutParams(s.dp(8), 1));
        return v;
    }

    // ---------------- onTouchEvent：照抄 TT ImagePicker ----------------

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        float x = event.getX();
        float y = event.getY();

        int action = event.getAction();
        if (action == MotionEvent.ACTION_DOWN) {
            lastX = x;
            lastY = y;
            mode = MODE_NONE;
            moveMode = MODE_NONE;

            if (area.isEmpty()) {
                area.set((int) x, (int) y, (int) x, (int) y);
            } else {
                View[] views = new View[]{moveRight, moveLeft, markBox,
                        bottomArea, topArea};
                for (int i = 0; i < views.length; i++) {
                    View view = views[i];
                    if (view.getVisibility() != VISIBLE) continue;
                    float[] pos = locationRelativeToView(view, this);
                    RectF rect = new RectF(pos[0], pos[1],
                            pos[0] + view.getWidth(), pos[1] + view.getHeight());
                    if (rect.contains(x, y)) {
                        moveMode = i + 1;
                        break;
                    }
                }
            }
        }

        if (action == MotionEvent.ACTION_MOVE) {
            float dx = x - lastX;
            float dy = y - lastY;
            if (dx == 0 && dy == 0) return true;
            mode = moveMode;

            boolean flag = true;
            if (mode == MODE_NONE) {
                mode = MODE_BR;
            }
            if (mode == MODE_BR) {
                area.right = (int) x;
                area.bottom = (int) y;
            }
            if (mode == MODE_TL) {
                area.left = (int) x;
                area.top = (int) y;
            }
            if (mode == MODE_MOVE) {
                area.offset((int) dx, (int) dy);
            }

            int xOffset = (int) dx / 5;
            int yOffset = (int) dy / 5;
            if (mode == MODE_LOW_BR) {
                flag = xOffset + yOffset != 0;
                if (flag) {
                    area.right += xOffset;
                    area.bottom += yOffset;
                }
            }
            if (mode == MODE_LOW_TL) {
                flag = xOffset + yOffset != 0;
                if (flag) {
                    area.offset(xOffset, yOffset);
                }
            }
            if (flag) {
                area.sort();
                lastX = x;
                lastY = y;
            }
        }

        if (action == MotionEvent.ACTION_UP) {
            if (mode == MODE_NONE) {
                if (area.isEmpty()) {
                    Rect node = findUsableNodeArea((int) x, (int) y);
                    if (node != null) {
                        area.set(node);
                    }
                } else {
                    area.setEmpty();
                }
            }
            mode = MODE_NONE;
        }

        refreshUI();
        return true;
    }

    // ---------------- 显示刷新 / 绘制：照抄 TT ----------------

    private void refreshUI() {
        area.sort();
        area.left = Math.max(0, area.left);
        area.top = Math.max(0, area.top);
        area.right = Math.min(getWidth(), area.right);
        area.bottom = Math.min(getHeight(), area.bottom);

        if (area.isEmpty()) {
            fullButton.setText("⛶");
            markBox.setVisibility(GONE);
            moveLeft.setVisibility(GONE);
            moveRight.setVisibility(GONE);
            buttonBox.setX(getWidth() / 2f - buttonBox.getWidth() / 2f);
            buttonBox.setY(getHeight() - buttonBox.getHeight() - s.dp(64));
        } else {
            int doubleOffset = (int) (offset * 2);
            markBox.setVisibility(VISIBLE);
            moveLeft.setVisibility(VISIBLE);
            moveRight.setVisibility(VISIBLE);
            LayoutParams mLp = (LayoutParams) markBox.getLayoutParams();
            mLp.width = area.width() + doubleOffset;
            mLp.height = area.height() + doubleOffset;
            markBox.setLayoutParams(mLp);
            markBox.setX(area.left - offset);
            markBox.setY(area.top - offset);

            float x = area.left + (area.width() - buttonBox.getWidth()) / 2f;
            x = clamp(x, 0, getWidth() - buttonBox.getWidth());
            buttonBox.setX(x);

            if (getHeight() < area.height() + buttonBox.getHeight()
                    + doubleOffset) {
                // 内部
                buttonBox.setY(area.bottom - buttonBox.getHeight()
                        - doubleOffset);
            } else if (getHeight() < area.bottom + buttonBox.getHeight()
                    + doubleOffset) {
                // 外部 顶上
                buttonBox.setY(area.top - buttonBox.getHeight()
                        - doubleOffset);
            } else {
                // 外部 底下
                buttonBox.setY(area.bottom + doubleOffset);
            }
        }
        invalidate();
    }

    private static float clamp(float v, float min, float max) {
        return Math.max(min, Math.min(max, v));
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        if (mode == MODE_LOW_BR || mode == MODE_LOW_TL) {
            // TT 放大微调：以框为中心放大（最高 5 倍）
            float wScale = getWidth() * 1f / Math.max(1, area.width());
            float hScale = getHeight() * 1f / Math.max(1, area.height());
            float scale = Math.min(5, Math.min(wScale, hScale) * 2 / 3);
            if (scale > 1) {
                float x = getWidth() / 2f - area.width() * scale / 2
                        - area.left * scale;
                float y = getHeight() / 2f - area.height() * scale / 2
                        - area.top * scale;
                canvas.translate(x, y);
                canvas.scale(scale, scale);
            }
        }

        // v2.37.52：底图拉伸铺满窗口（画布坐标→快照坐标 = 线性比例，
        // 与 rectToShotCoords 的比例换算严格闭环）。录屏模式快照常为
        // 内容区尺寸（≠物理屏），1:1 绘制会画不满导致"截取没反应"
        if (shot != null) {
            canvas.drawBitmap(shot, null,
                    new RectF(0, 0, getWidth(), getHeight()), bitmapPaint);
        }

        canvas.saveLayer(0, 0, getWidth(), getHeight(), bitmapPaint);
        super.dispatchDraw(canvas);
        canvas.drawRect(area, markPaint);
        canvas.restore();
        canvas.drawRect(area, markLinePaint);

        drawChild(canvas, buttonBox, getDrawingTime());
    }

    // ---------------- 工具 ----------------

    /** TT DisplayUtil.getLocationRelativeToView 等价实现。 */
    private static float[] locationRelativeToView(View child, View ancestor) {
        int[] c = new int[2];
        int[] a = new int[2];
        child.getLocationOnScreen(c);
        ancestor.getLocationOnScreen(a);
        return new float[]{c[0] - a[0], c[1] - a[1]};
    }

    /**
     * TT findUsableChild：原地点击吸附命中的可操作控件区域（画布=屏幕坐标）。
     * 深度优先找包含点、可见、可交互（点击/长按/可编辑）的最深节点。
     */
    private Rect findUsableNodeArea(int x, int y) {
        ZdjlAccessibilityService as = ZdjlAccessibilityService.get();
        if (as == null) return null;
        AccessibilityNodeInfo root = as.getRootInActiveWindow();
        if (root == null) return null;
        Rect out = new Rect();
        if (findUsableChild(root, x, y, out)) return out;
        return null;
    }

    private boolean findUsableChild(AccessibilityNodeInfo node, int x, int y,
                                    Rect out) {
        for (int i = node.getChildCount() - 1; i >= 0; i--) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child == null) continue;
            if (findUsableChild(child, x, y, out)) {
                return true;
            }
            child.recycle();
        }
        Rect r = new Rect();
        node.getBoundsInScreen(r);
        boolean usable = r.contains(x, y)
                && (node.isClickable() || node.isLongClickable()
                || node.isEditable())
                && node.isVisibleToUser();
        if (usable) {
            out.set(r);
            return true;
        }
        return false;
    }
}
