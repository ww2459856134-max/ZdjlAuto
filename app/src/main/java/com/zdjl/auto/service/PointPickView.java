package com.zdjl.auto.service;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;

import com.google.android.material.button.MaterialButton;

import com.zdjl.auto.R;

/**
 * v2.37.42 点击位置拾取层：照抄 TouchTool PointPicker（float_picker_point.xml +
 * PointPicker.java）——
 * ① 截屏全屏底图（上屏前先截，画面不含拾取层）
 * ② 指针：细竖线 + 顶端白点 + 命中点圆点（TT posBox 造型）
 * ③ 坐标气泡：大胶囊「x, y」，点下方 4dp；贴近底部翻转到底部（scaleY 翻转规则照抄）
 * ④ 手势照抄 onTouchEvent：首次触摸跳到指尖；拖动按 dx/5 微调；原地点击直接定位
 * ⑤ 拖动时 8 倍放大镜（dispatchDraw 的 canvas.scale(8) 照抄）
 * ⑥ 底部返回/确认按钮（TT backButton/saveButton），多点模式追加 ＋ / ✓
 */
class PointPickView extends FrameLayout {

    final FloatingService s;
    Bitmap shot;

    float currentX, currentY;
    float lastX, lastY;
    boolean picking;

    final LinearLayout posBox;
    final TextView posText;

    final Paint bitmapPaint = new Paint(Paint.ANTI_ALIAS_FLAG
            | Paint.FILTER_BITMAP_FLAG);
    final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Paint markPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    final int colorPrimary;
    final int colorOnPrimary;
    final int colorSurface;
    final int colorOnSurface;
    final int colorSurfaceContainer;

    /** 多点模式已加入的点（画小圆标记）。 */
    final java.util.List<int[]> marks = new java.util.ArrayList<>();

    PointPickView(FloatingService svc, Context themeCtx, boolean multiMode) {
        super(themeCtx);
        s = svc;
        colorPrimary = color(com.google.android.material.R.attr.colorPrimary,
                0xFF4C5B9E);
        colorOnPrimary = color(com.google.android.material.R.attr.colorOnPrimary,
                0xFFFFFFFF);
        colorSurface = color(com.google.android.material.R.attr.colorSurface,
                0xFFF2F1F6);
        colorOnSurface = color(com.google.android.material.R.attr.colorOnSurface,
                0xFF1B1B1F);
        colorSurfaceContainer = color(
                com.google.android.material.R.attr.colorSurfaceContainerHighest,
                0xFFE6E0E9);

        linePaint.setStrokeWidth(Math.max(2, s.dp(2) / 2));
        dotPaint.setStyle(Paint.Style.FILL);
        markPaint.setStyle(Paint.Style.STROKE);
        markPaint.setStrokeWidth(s.dp(2));

        // 坐标气泡（TT posBox + posText：胶囊，随点翻转）
        posBox = new LinearLayout(getContext());
        posBox.setOrientation(LinearLayout.VERTICAL);
        posBox.setGravity(Gravity.CENTER);
        posText = new TextView(getContext());
        posText.setTextSize(22);
        posText.setTextColor(colorOnSurface);
        posText.setTypeface(null, android.graphics.Typeface.BOLD);
        posText.setPadding(s.dp(20), s.dp(8), s.dp(20), s.dp(8));
        GradientDrawable pbBg = new GradientDrawable();
        pbBg.setCornerRadius(s.dp(28));
        pbBg.setColor(colorSurface);
        posBox.setBackground(pbBg);
        posBox.addView(posText);
        addView(posBox, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        // 底部按钮（TT backButton/saveButton；多点模式追加 ＋ / ✓）
        LinearLayout btns = new LinearLayout(getContext());
        btns.setOrientation(LinearLayout.HORIZONTAL);
        btns.setGravity(Gravity.CENTER);
        btns.addView(btn(R.drawable.icon_arrow_back, 44, true, v -> s.cancelPick()));
        if (multiMode) {
            btns.addView(btn(R.drawable.icon_check, 44, false, v -> addPoint()));
            btns.addView(btn(R.drawable.icon_more_horiz, 44, true, v -> finishMulti()));
        } else {
            btns.addView(btn(R.drawable.icon_check, 44, true, v -> confirm()));
        }
        addView(btns, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL));
        // 底部留白（避开手势条）
        post(() -> {
            View b = (View) btns.getParent() == null ? btns : btns;
            b.setTranslationY(-s.dp(28));
        });
    }

    int color(int attr, int fallback) {
        try {
            return com.google.android.material.color.MaterialColors.getColor(
                    this, attr, fallback);
        } catch (Exception e) {
            return fallback;
        }
    }

    MaterialButton btn(int iconRes, int sizeDp, boolean filled,
                       View.OnClickListener l) {
        MaterialButton b = new MaterialButton(getContext());
        b.setText(" ");
        b.setIconResource(iconRes);
        b.setIconGravity(MaterialButton.ICON_GRAVITY_TEXT_END);
        b.setIconSize(s.dp(sizeDp - 16));
        b.setIconPadding(0);
        b.setInsetTop(0);
        b.setInsetBottom(0);
        b.setPadding(0, 0, 0, 0);
        b.setRippleColor(null);
        b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(
                filled ? colorPrimary : colorSurface));
        b.setIconTint(android.content.res.ColorStateList.valueOf(
                filled ? colorOnPrimary : colorOnSurface));
        b.setCornerRadius(s.dp(sizeDp));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                s.dp(sizeDp), s.dp(sizeDp));
        lp.setMargins(s.dp(4), 0, s.dp(4), 0);
        b.setLayoutParams(lp);
        b.setOnClickListener(l);
        return b;
    }

    // ==================== 手势（照抄 PointPicker.onTouchEvent） ====================

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        float x = event.getRawX();
        float y = event.getRawY();
        int action = event.getActionMasked();

        if (action == MotionEvent.ACTION_DOWN) {
            if (currentX == 0 && currentY == 0) {
                // 首次未放置：跳到指尖
                currentX = x;
                currentY = y;
            }
            picking = false;
            lastX = x;
            lastY = y;
        }

        if (action == MotionEvent.ACTION_MOVE) {
            float dx = x - lastX;
            float dy = y - lastY;
            if (dx == 0 && dy == 0) {
                return true;
            }
            // TT 微调：手指每滑 1px 指针走 1/5px
            currentX += dx / 5;
            currentY += dy / 5;
            currentX = Math.max(0, Math.min(getWidth() - 1, currentX));
            currentY = Math.max(0, Math.min(getHeight() - 1, currentY));
            lastX = x;
            lastY = y;
            picking = true;
        }

        if (action == MotionEvent.ACTION_UP) {
            if (picking) {
                picking = false;
            } else {
                // 原地点击：直接定位（TT 同款）
                currentX = x;
                currentY = y;
            }
        }
        refreshUI();
        return true;
    }

    // ==================== 绘制（TT dispatchDraw：放大镜照抄） ====================

    @Override
    protected void dispatchDraw(Canvas canvas) {
        if (picking && shot != null && !shot.isRecycled()) {
            // TT 8 倍放大镜：拖动时把指针周边区域放大到全屏（只放大底图）
            float scale = 8;
            int width = (int) (getWidth() / scale);
            int height = (int) (getHeight() / scale);
            Rect area = new Rect((int) (currentX - width / 2f),
                    (int) (currentY - height / 2f),
                    (int) (currentX + width / 2f),
                    (int) (currentY + height / 2f));
            float x = getWidth() / 2f - area.width() * scale / 2 - area.left * scale;
            float y = getHeight() / 2f - area.height() * scale / 2 - area.top * scale;
            canvas.save();
            canvas.translate(x, y);
            canvas.scale(scale, scale);
            canvas.drawBitmap(shot, 0, 0, bitmapPaint);
            canvas.restore();
        } else if (shot != null && !shot.isRecycled()) {
            canvas.drawBitmap(shot, 0, 0, bitmapPaint);
        }

        super.dispatchDraw(canvas);

        // 指针：细竖线 + 顶端白点 + 命中点圆点（缩放态也跟手放大，与 TT 一致）
        float cx = currentX;
        float cy = currentY;
        canvas.drawLine(cx, cy - s.dp(90), cx, cy, linePaint);
        linePaint.setColor(colorPrimary);
        dotPaint.setColor(0xFFFFFFFF);
        canvas.drawCircle(cx, cy - s.dp(90), s.dp(4), dotPaint);
        dotPaint.setColor(colorPrimary);
        canvas.drawCircle(cx, cy, s.dp(5), dotPaint);
        // 多点模式已加入的点
        for (int[] m : marks) {
            markPaint.setColor(colorPrimary);
            canvas.drawCircle(m[0], m[1], s.dp(8), markPaint);
        }
    }

    // ==================== 气泡定位（照抄 refreshUI） ====================

    void refreshUI() {
        posText.setText(String.format(java.util.Locale.ROOT, "%.0f, %.0f",
                currentX, currentY));
        post(() -> {
            posBox.setX(currentX - posBox.getWidth() / 2f);
            float px = s.dp(4);
            if (currentY + posBox.getHeight() > getHeight()) {
                // 贴底：气泡翻到点上方（TT 用 scaleY 翻转，视觉一致即可）
                posBox.setY(currentY - posBox.getHeight() + px);
            } else {
                posBox.setY(currentY + px);
            }
            invalidate();
        });
        invalidate();
    }

    void setShot(@Nullable Bitmap b) {
        shot = b;
        invalidate();
    }

    // ==================== 确认/多点（回接到原拾取链路） ====================

    void confirm() {
        s.pickPendX = (int) currentX;
        s.pickPendY = (int) currentY;
        s.onPickTouched(s.pickPendX, s.pickPendY);
    }

    void addPoint() {
        s.pickPendX = (int) currentX;
        s.pickPendY = (int) currentY;
        s.pickMultiList.add(new int[]{s.pickPendX, s.pickPendY});
        marks.add(new int[]{(int) currentX, (int) currentY});
        s.toast("已加入第 " + s.pickMultiList.size() + " 点 ("
                + s.pickPendX + "," + s.pickPendY + ")");
        invalidate();
    }

    void finishMulti() {
        s.pickPendX = (int) currentX;
        s.pickPendY = (int) currentY;
        if (s.pickMultiList.isEmpty()) {
            s.toast("未拾取任何点，已退出多点拾取");
            s.cancelPick();
            return;
        }
        s.finishMultiPick();
    }
}
