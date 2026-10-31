package com.zdjl.auto.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.util.TypedValue;
import android.view.MotionEvent;
import android.view.View;

import com.zdjl.auto.service.ColorFindEngine;

/**
 * 准星取色视图：截图等比适配视图 + 拖动准星 + 放大镜 + 色值标签。
 *
 * <p>映射完全在视图内自洽：截图按 min(视图宽/屏宽, 视图高/屏高) 等比缩放居中
 * （letterbox），触摸按 (事件坐标-偏移)/缩放 逆映射回截屏像素坐标。
 * 与承载它的窗口（Activity 或悬浮窗）是否被系统裁剪无关。
 */
public class ColorPickView extends View {
    final Bitmap shot;
    /** 显示时从截图顶部裁掉的像素数（状态栏高度）：ROM 会把窗口压到状态栏之下，
     *  裁掉后剩余画面与可视区域 1:1 对应，触摸映射时再加回该偏移。 */
    int cropTop;
    /** 顶部安全内缩（像素）：状态栏取色模式下预留一个状态栏高度，
     *  防止真实状态栏浮在窗口上方吃掉顶部触摸。 */
    int topInset;
    /** 当前显示的截图源区域（TouchTool 式：对齐模式下 = 窗口在屏幕上
     *  覆盖的那块截图区域，视图坐标与该块坐标一一对应）。 */
    int clipX;
    int clipY;
    int clipW = -1;
    int clipH = -1;
    /** 触摸微调状态（TouchTool 交互：拖动 5 倍减速精调，单击直接跳转）。 */
    float lastTX;
    float lastTY;
    boolean dragged;
    /** 准星位置（截屏像素坐标）。 */
    float px;
    float py;
    /** 截屏→视图缩放比与居中偏移。 */
    float scale;
    float offX;
    float offY;
    /** 放大镜倍数。 */
    static final float LOUPE_ZOOM = 8f;
    final int loupeR;

    public ColorPickView(Context c, Bitmap shot, int cropTop) {
        super(c);
        this.shot = shot;
        this.cropTop = clampCrop(cropTop);
        this.clipX = 0;
        this.clipY = 0;
        this.clipW = shot.getWidth();
        this.clipH = shot.getHeight();
        this.loupeR = dp(52);
        px = shot.getWidth() / 2f;
        py = shot.getHeight() / 2f;
    }

    int dp(float v) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, v,
                getResources().getDisplayMetrics()));
    }

    int clampCrop(int v) {
        return Math.max(0, Math.min(v, shot.getHeight() / 2));
    }

    /**
     * 设置截图源区域（TouchTool 式对齐）：传入本视图在屏幕上的位置与尺寸，
     * 只显示整屏截图中该窗口覆盖的那一块——视图内任一点与真实屏幕一一对应。
     * @return 是否设置成功（视图位置越界时返回 false，调用方可回退）
     */
    public boolean setScreenClip(int sx, int sy, int vw, int vh) {
        int x = Math.max(0, Math.min(sx, shot.getWidth() - 1));
        int y = Math.max(0, Math.min(sy, shot.getHeight() - 1));
        int w = Math.min(vw, shot.getWidth() - x);
        int h = Math.min(vh, shot.getHeight() - y);
        if (w <= 0 || h <= 0) {
            return false;
        }
        clipX = x;
        clipY = y;
        clipW = w;
        clipH = h;
        cropTop = 0;
        topInset = 0;
        requestLayout();
        invalidate();
        return true;
    }

    /** 切换模式并按当前视图尺寸重算映射。
     *  aligned=true：对齐模式（裁掉截图状态栏条，画面与屏幕一一对应）；
     *  aligned=false：状态栏取色模式（完整截图下移一个状态栏高度显示，
     *  顶部条避开真实状态栏的触摸拦截，可拾取）。 */
    public void setMode(boolean aligned, int statusBarH) {
        this.cropTop = clampCrop(aligned ? statusBarH : 0);
        this.topInset = aligned ? 0 : statusBarH;
        // 重置源区域为整幅截图（对齐模式的窗口裁剪只在 aligned 下使用）
        this.clipX = 0;
        this.clipY = 0;
        this.clipW = shot.getWidth();
        this.clipH = shot.getHeight();
        requestLayout();
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        remap(w, h);
    }

    private void remap(int w, int h) {
        int sw2 = clipW > 0 ? clipW : shot.getWidth();
        int sh2 = clipH > 0 ? clipH : shot.getHeight() - cropTop;
        int avail = Math.max(1, h - topInset);
        if (w > 0 && h > 0 && sw2 > 0 && sh2 > 0) {
            scale = Math.min(w / (float) sw2, avail / (float) sh2);
            offX = (w - sw2 * scale) / 2f;
            offY = topInset + (avail - sh2 * scale) / 2f;
        }
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        remap(r - l, b - t);
    }

    public int pickedColor() {
        int x = Math.max(0, Math.min(shot.getWidth() - 1, (int) px));
        int y = Math.max(0, Math.min(shot.getHeight() - 1, (int) py));
        return shot.getPixel(x, y);
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        // TouchTool 交互：拖动 5 倍减速精调，单击（未拖动）直接跳转
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                lastTX = ev.getX();
                lastTY = ev.getY();
                dragged = false;
                if (px == 0 && py == 0) {
                    jumpTo(ev.getX(), ev.getY());
                }
                break;
            case MotionEvent.ACTION_MOVE: {
                float dx = ev.getX() - lastTX;
                float dy = ev.getY() - lastTY;
                if (dx != 0 || dy != 0) {
                    dragged = true;
                    // 视图位移 → 截图像素位移（含缩放），再 5 倍减速
                    float sx = dx / (5 * Math.max(scale, 0.0001f));
                    float sy = dy / (5 * Math.max(scale, 0.0001f));
                    px = clampPx(px + sx);
                    py = clampPy(py + sy);
                }
                lastTX = ev.getX();
                lastTY = ev.getY();
                break;
            }
            case MotionEvent.ACTION_UP:
                if (!dragged) {
                    jumpTo(ev.getX(), ev.getY());
                }
                break;
        }
        invalidate();
        return true;
    }

    private float clampPx(float v) {
        return Math.max(0, Math.min(shot.getWidth() - 1, v));
    }

    private float clampPy(float v) {
        return Math.max(0, Math.min(shot.getHeight() - 1, v));
    }

    /** 视图坐标 → 截图像素坐标并跳转准星。 */
    private void jumpTo(float vx, float vy) {
        px = clampPx(clipX + (vx - offX) / Math.max(scale, 0.0001f));
        py = clampPy(clipY + (vy - offY) / Math.max(scale, 0.0001f) + cropTop);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        canvas.drawColor(0xFF15181C);
        if (scale > 0) {
            Matrix m = new Matrix();
            m.postScale(scale, scale);
            m.postTranslate(offX - clipX * scale,
                    offY - (clipY + cropTop) * scale);
            canvas.drawBitmap(shot, m, null);
        }
        // 半透明压暗，突出准星与放大镜
        canvas.drawColor(0x33000000);

        float vx = px * scale + offX - clipX * scale;
        float vy = py * scale + offY - (clipY + cropTop) * scale;
        Paint p = new Paint();
        p.setAntiAlias(true);

        // ---- 放大镜（准星上方偏移，太靠上则放下方）----
        int lr = loupeR;
        float lx = vx;
        float ly = vy - lr - dp(60);
        if (ly - lr < dp(8)) {
            ly = vy + lr + dp(60);
        }
        float srcR = lr / LOUPE_ZOOM;
        Path circle = new Path();
        circle.addCircle(lx, ly, lr, Path.Direction.CW);
        canvas.save();
        canvas.clipPath(circle);
        int sx0 = Math.max(0, (int) (px - srcR));
        int sy0 = Math.max(0, (int) (py - srcR));
        int sx1 = Math.min(shot.getWidth(), (int) (px + srcR));
        int sy1 = Math.min(shot.getHeight(), (int) (py + srcR));
        if (sx1 > sx0 && sy1 > sy0) {
            Rect src = new Rect(sx0, sy0, sx1, sy1);
            RectF dst = new RectF(lx - lr, ly - lr, lx + lr, ly + lr);
            p.setFilterBitmap(false);
            p.setDither(false);
            canvas.drawBitmap(shot, src, dst, p);
            // 像素网格：每源像素一格，取色点一目了然
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1);
            p.setColor(0x2EFFFFFF);
            float g0x = lx - ((px - sx0) * LOUPE_ZOOM);
            for (float gx = g0x; gx <= lx + lr; gx += LOUPE_ZOOM) {
                if (gx >= lx - lr) {
                    canvas.drawLine(gx, ly - lr, gx, ly + lr, p);
                }
            }
            float g0y = ly - ((py - sy0) * LOUPE_ZOOM);
            for (float gy = g0y; gy <= ly + lr; gy += LOUPE_ZOOM) {
                if (gy >= ly - lr) {
                    canvas.drawLine(lx - lr, gy, lx + lr, gy, p);
                }
            }
            p.setFilterBitmap(true);
        }
        canvas.restore();
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(dp(2));
        p.setColor(0xFFFFFFFF);
        canvas.drawCircle(lx, ly, lr, p);
        p.setStrokeWidth(dp(1));
        p.setColor(0x66000000);
        canvas.drawCircle(lx, ly, lr + dp(3), p);
        int color = pickedColor();
        // 中心色点直径正好 1 个源像素（LOUPE_ZOOM 屏幕像素），红圈精确指示取色点
        p.setStyle(Paint.Style.FILL);
        p.setColor(color | 0xFF000000);
        canvas.drawCircle(lx, ly, LOUPE_ZOOM / 2f, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1);
        p.setColor(0xFFFF3B30);
        canvas.drawCircle(lx, ly, LOUPE_ZOOM / 2f, p);

        // ---- 准星十字线 ----
        p.setStrokeWidth(dp(1));
        p.setColor(0xFFFFFFFF);
        canvas.drawLine(vx, 0, vx, getHeight(), p);
        canvas.drawLine(0, vy, getWidth(), vy, p);
        p.setColor(0x99000000);
        canvas.drawLine(vx - dp(14), vy, vx + dp(14), vy, p);
        canvas.drawLine(vx, vy - dp(14), vx, vy + dp(14), p);
        p.setColor(color | 0xFF000000);
        canvas.drawCircle(vx, vy, dp(4), p);

        // ---- 色值标签（放大镜下沿）----
        String hexStr = ColorFindEngine.hex(color);
        int r = (color >> 16) & 0xFF;
        int g = (color >> 8) & 0xFF;
        int b = color & 0xFF;
        String label = hexStr + "   " + r + "," + g + "," + b;
        p.setTextSize(dp(14));
        float tw = p.measureText(label);
        float tagW = tw + dp(24);
        float tagH = dp(28);
        float tagX = Math.max(dp(8), Math.min(getWidth() - tagW - dp(8),
                lx - tagW / 2));
        float tagY = ly + lr + dp(10);
        Paint bp = new Paint();
        bp.setAntiAlias(true);
        bp.setColor(0xEE1A1C20);
        canvas.drawRoundRect(tagX, tagY, tagX + tagW, tagY + tagH,
                dp(8), dp(8), bp);
        p.setColor(0xFFFFFFFF);
        p.setTextAlign(Paint.Align.CENTER);
        canvas.drawText(label, tagX + tagW / 2, tagY + tagH / 2 + dp(5), p);
        p.setTextAlign(Paint.Align.LEFT);
    }
}
