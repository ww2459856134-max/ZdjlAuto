package com.zdjl.auto.service;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.util.Log;

import com.zdjl.auto.util.FeatureSettings;

import java.util.List;

/**
 * v2.37.141 移植点击助手任务运行时的可视化反馈：
 * <ul>
 *     <li>{@link #showRunningTip} → KeepAliveFloatView：启动时顶部小圆点 1.5s</li>
 *     <li>{@link #showGesturePoint}/{@link #showGestureSwipe}/{@link #showGesturePath}
 *         → TouchPathFloatView：手势轨迹（可关）</li>
 *     <li>{@link #showTargetArea} → MarkTargetFloatView：命中目标框（可关）</li>
 * </ul>
 * 采用无障碍服务的 TYPE_ACCESSIBILITY_OVERLAY，不需要悬浮窗权限，也不拦截触摸。
 */
public final class RunFeedback {

    private static final Handler UI = new Handler(Looper.getMainLooper());
    private static final int ACCENT = 0xFF3B82F6;
    private static final int MODE_POINT = 1;
    private static final int MODE_PATH = 2;
    private static final int MODE_RECT = 3;
    private static int lastPointX = Integer.MIN_VALUE;
    private static int lastPointY = Integer.MIN_VALUE;
    private static long lastPointAt = 0L;

    private RunFeedback() {
    }

    private static float dp(Context context, float v) {
        return v * context.getResources().getDisplayMetrics().density;
    }

    /** 任务启动提示：与 TouchTool KeepAliveFloatView 相同的顶部小点，约 1.5s。 */
    public static void showRunningTip(Context context) {
        if (context == null || !FeatureSettings.isRunningTipsEnabled(context)) return;
        final ZdjlAccessibilityService svc = ZdjlAccessibilityService.get();
        if (svc == null) return;
        UI.post(() -> {
            try {
                int size = Math.max(4, Math.round(dp(svc, 5)));
                View dot = new View(svc);
                GradientDrawable bg = new GradientDrawable();
                bg.setShape(GradientDrawable.OVAL);
                bg.setColor(ACCENT);
                dot.setBackground(bg);
                dot.setAlpha(0.55f);
                WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                        size, size,
                        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                                | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                        PixelFormat.TRANSLUCENT);
                lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
                lp.y = Math.max(0, Math.round(dp(svc, 2)));
                WindowManager wm = (WindowManager) svc.getSystemService(Context.WINDOW_SERVICE);
                if (wm == null) return;
                wm.addView(dot, lp);
                UI.postDelayed(() -> remove(wm, dot), 1500L);
            } catch (Throwable t) {
                Log.w("ZdjlRunFeedback", "running tip skipped", t);
            }
        });
    }

    /** 手势轨迹：点按落点。由旧的 ClickDot 可视化统一转发到这里，并由设置控制。 */
    public static void showGesturePoint(Context context, int x, int y) {
        if (context == null || !FeatureSettings.isGestureTraceEnabled(context)) return;
        // 同一次点击既会由脚本直接上报，也会经既有 ClickDot 事件转发，去重避免叠两层
        long now = android.os.SystemClock.uptimeMillis();
        if (x == lastPointX && y == lastPointY && now - lastPointAt < 40L) return;
        lastPointX = x;
        lastPointY = y;
        lastPointAt = now;
        showOverlay(context, new FeedbackView(context, MODE_POINT,
                new float[]{x, y}, null), 650L);
    }

    /** 手势轨迹：滑动手势的起止连线。 */
    public static void showGestureSwipe(Context context, int x1, int y1, int x2, int y2) {
        if (context == null || !FeatureSettings.isGestureTraceEnabled(context)) return;
        showOverlay(context, new FeedbackView(context, MODE_PATH,
                new float[]{x1, y1, x2, y2}, null), 650L);
    }

    /** 手势轨迹：多点滑动折线。 */
    public static void showGesturePath(Context context, List<int[]> points) {
        if (context == null || !FeatureSettings.isGestureTraceEnabled(context) || points == null
                || points.size() < 2) return;
        float[] coords = new float[points.size() * 2];
        for (int i = 0; i < points.size(); i++) {
            coords[i * 2] = points.get(i)[0];
            coords[i * 2 + 1] = points.get(i)[1];
        }
        showOverlay(context, new FeedbackView(context, MODE_PATH, coords, null), 900L);
    }

    /** 目标标记：在图片/颜色/节点命中区域画一个短时矩形框（500ms，TouchTool 同款）。 */
    public static void showTargetArea(Context context, Rect rect) {
        if (context == null || !FeatureSettings.isTargetMarkEnabled(context)
                || rect == null || rect.isEmpty()) return;
        showOverlay(context, new FeedbackView(context, MODE_RECT, null,
                new RectF(rect)), 500L);
    }

    private static void showOverlay(Context context, FeedbackView view, long durationMs) {
        final ZdjlAccessibilityService svc = ZdjlAccessibilityService.get();
        if (svc == null) return;
        UI.post(() -> {
            try {
                WindowManager wm = (WindowManager) svc.getSystemService(Context.WINDOW_SERVICE);
                if (wm == null) return;
                WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                        WindowManager.LayoutParams.MATCH_PARENT,
                        WindowManager.LayoutParams.MATCH_PARENT,
                        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                                | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                                | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                        PixelFormat.TRANSLUCENT);
                lp.gravity = Gravity.TOP | Gravity.START;
                wm.addView(view, lp);
                UI.postDelayed(() -> remove(wm, view), durationMs);
            } catch (Throwable t) {
                Log.w("ZdjlRunFeedback", "overlay skipped", t);
            }
        });
    }

    private static void remove(WindowManager wm, View view) {
        try {
            wm.removeViewImmediate(view);
        } catch (Throwable ignored) {
        }
    }

    private static final class FeedbackView extends View {
        private final int mode;
        private final float[] coords;
        private final RectF rect;
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);

        FeedbackView(Context context, int mode, float[] coords, RectF rect) {
            super(context);
            this.mode = mode;
            this.coords = coords;
            this.rect = rect;
            setWillNotDraw(false);
            fill.setStyle(Paint.Style.FILL);
            fill.setColor(Color.argb(70, 59, 130, 246));
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setColor(ACCENT);
            stroke.setStrokeCap(Paint.Cap.ROUND);
            stroke.setStrokeJoin(Paint.Join.ROUND);
            stroke.setStrokeWidth(dp(context, 5));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            if (mode == MODE_RECT) {
                if (rect != null) {
                    float half = stroke.getStrokeWidth() / 2f;
                    canvas.drawRect(rect.left + half, rect.top + half,
                            rect.right - half, rect.bottom - half, fill);
                    canvas.drawRect(rect.left + half, rect.top + half,
                            rect.right - half, rect.bottom - half, stroke);
                }
                return;
            }
            if (coords == null || coords.length < 2) return;
            if (mode == MODE_POINT) {
                float x = coords[0];
                float y = coords[1];
                float radius = dp(getContext(), 12);
                canvas.drawCircle(x, y, radius, fill);
                canvas.drawCircle(x, y, radius, stroke);
                canvas.drawCircle(x, y, dp(getContext(), 4), stroke);
                return;
            }
            Path path = new Path();
            path.moveTo(coords[0], coords[1]);
            for (int i = 2; i + 1 < coords.length; i += 2) {
                path.lineTo(coords[i], coords[i + 1]);
            }
            canvas.drawPath(path, stroke);
            canvas.drawCircle(coords[0], coords[1], dp(getContext(), 8), fill);
            canvas.drawCircle(coords[coords.length - 2], coords[coords.length - 1],
                    dp(getContext(), 8), stroke);
        }
    }
}
