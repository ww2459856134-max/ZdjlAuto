package com.zdjl.auto.service;

import android.annotation.SuppressLint;
import android.os.Build;
import android.graphics.PixelFormat;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.WindowManager;
import android.view.View;
import android.widget.TextView;

import com.zdjl.auto.R;
import com.zdjl.auto.util.EngineState;

/**
 * v2.35.94 架构#1 拆分 FloatingService 第二批：悬浮球簇。
 * 悬浮球的视图状态（root/params/text/badge/shown）与显示/隐藏/合并刷新逻辑，
 * 从 FloatingService 整体迁出；窗口增删仍走宿主的 windowManager。
 */
final class FloatingBall {

    private final FloatingService s;

    View ballRoot;
    WindowManager.LayoutParams ballParams;
    TextView ballText;
    android.widget.ImageView ballArrow;
    TextView ballBadge;
    boolean ballShown;

    /** v2.37.32 TT 把手方向：true=停靠左侧（箭头朝右 ❯）。 */
    private boolean dockedLeft = true;
    private View ballBg;

    /** 悬浮球文本刷新节流：最快 80ms 一次，避免高频脚本下频繁跨进程 setText。 */
    private static final long BALL_REFRESH_MIN_MS = 80;
    /** 字段化任务：方法引用每次生成新对象，撤销须用同一实例。 */
    final Runnable ballRefreshTask = this::refreshNow;
    private long lastBallRefreshAt;

    FloatingBall(FloatingService s) {
        this.s = s;
    }

    @SuppressLint("ClickableViewAccessibility")
    void show() {
        if (ballShown) {
            return;
        }
        // v2.37.40 照抄 TT：把手颜色跟随系统动态取色（TT 主题为
        // Material3Expressive.DayNight），与点击助手在同一手机上取同一套壁纸配色
        android.content.Context ttCtx = new android.view.ContextThemeWrapper(
                s, R.style.Theme_TTFloat);
        ttCtx = com.google.android.material.color.DynamicColors
                .wrapContextIfAvailable(ttCtx);
        ballRoot = LayoutInflater.from(ttCtx).inflate(R.layout.overlay_task_ball, null);
        ballText = ballRoot.findViewById(R.id.ball_text);
        ballArrow = ballRoot.findViewById(R.id.ball_arrow);
        ballBadge = ballRoot.findViewById(R.id.ball_badge);
        ballBg = ballRoot.findViewById(R.id.ball_bg);

        int type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;

        ballParams = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT);
        ballParams.gravity = Gravity.TOP | Gravity.START;
        ballParams.x = 24;
        ballParams.y = 320;

        // v2.37.32 TT 把手：吸附动画结束后翻转朝向（贴边侧直角、箭头指向屏幕内）
        com.zdjl.auto.service.FloatingDrag.setup(s, ballRoot, ballParams,
                s::togglePanel, true, () -> applyTabSide(computeSide()));

        s.windowManager.addView(ballRoot, ballParams);
        applyTabSide(computeSide());
        // 注意：悬浮球会被 MediaProjection 镜像进截屏，但这不影响图片识别——
        // 截取模板时悬浮球就在屏幕上，执行时位置/内容一致，模板区域无差异。
        // （API 34 无 excludeFromMirroring 公开 API，API 35 才加入，勿再尝试）
        ballShown = true;
    }

    void hide() {
        if (ballRoot != null) {
            try {
                s.windowManager.removeView(ballRoot);
            } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "FloatingService Exception: " + ignored);
        }
            ballRoot = null;
            ballShown = false;
        }
    }
    void updateBall() {
        if (ballText == null) {
            return;
        }
        s.mainHandler.removeCallbacks(ballRefreshTask);
        long now = android.os.SystemClock.uptimeMillis();
        long due = Math.max(0, lastBallRefreshAt + BALL_REFRESH_MIN_MS - now);
        s.mainHandler.postDelayed(ballRefreshTask, due);
    }

    /** v2.37.32 判断当前停靠边：true=左半屏。 */
    private boolean computeSide() {
        if (ballRoot == null || ballParams == null) {
            return dockedLeft;
        }
        DisplayMetrics dm = s.getResources().getDisplayMetrics();
        return ballParams.x + ballRoot.getWidth() / 2 <= dm.widthPixels / 2;
    }

    /** v2.37.40 按停靠边生成 TT PlayFloatView.refreshCorner 同款形状：
     * 贴边侧 CUT 0、屏幕侧 ROUNDED 10.5dp（collapsed 常量 buttonDpSize/2），
     * 底色 = 动态取色 colorPrimary。 */
    private void applyTabSide(boolean left) {
        dockedLeft = left;
        if (ballBg != null) {
            float density = s.getResources().getDisplayMetrics().density;
            float r = 10.5f * density;
            android.graphics.drawable.GradientDrawable bg =
                    new android.graphics.drawable.GradientDrawable();
            // 顺序：topLeft、topRight、bottomRight、bottomLeft
            if (left) {
                bg.setCornerRadii(new float[]{0, 0, r, r, r, r, 0, 0});
            } else {
                bg.setCornerRadii(new float[]{r, r, 0, 0, 0, 0, r, r});
            }
            try {
                bg.setColor(com.google.android.material.color.MaterialColors
                        .getColor(ballBg,
                                com.google.android.material.R.attr.colorPrimary));
            } catch (Throwable t) {
                bg.setColor(0xFF505D9B);
            }
            ballBg.setBackground(bg);
        }
        refreshNow();
    }

    void refreshNow() {
        lastBallRefreshAt = android.os.SystemClock.uptimeMillis();
        if (ballText == null) {
            return;
        }
        EngineState.Status st = EngineState.getStatus();
        int total = EngineState.getTotalActions();
        int idx = EngineState.getCurrentIndex();
        boolean showText = false;
        int minWidthDp = 24;
        if (st == EngineState.Status.RUNNING && total > 0 && idx >= 0) {
            int percent = Math.min(100, (int) ((idx + 1) * 100f / total));
            ballText.setText(percent + "%");
            showText = true;
            minWidthDp = 44;
        } else if (st == EngineState.Status.PAUSED) {
            ballText.setText("‖");
            showText = true;
            minWidthDp = 24;
        }
        // v2.37.40 TT 把手：空闲态显示指向屏幕内的 M3 chevron，运行态显示进度
        ballText.setVisibility(showText ? View.VISIBLE : View.GONE);
        if (ballArrow != null) {
            ballArrow.setVisibility(showText ? View.GONE : View.VISIBLE);
            ballArrow.setImageResource(dockedLeft
                    ? R.drawable.ic_chevron_right_white
                    : R.drawable.ic_chevron_left_white);
        }
        if (ballBg != null) {
            ballBg.setMinimumWidth((int) (minWidthDp
                    * s.getResources().getDisplayMetrics().density));
            ballBg.requestLayout();
        }
        int q = EngineState.getQueue().size();
        if (ballBadge != null) {
            ballBadge.setVisibility(q > 0 ? View.VISIBLE : View.GONE);
            ballBadge.setText(String.valueOf(q));
        }
    }
}
