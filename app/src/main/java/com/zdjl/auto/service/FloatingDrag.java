package com.zdjl.auto.service;

import android.util.DisplayMetrics;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;

/**
 * v2.35.94 架构#1 拆分 FloatingService 第三批：拖拽与贴边工具簇。
 * setupDrag（按住拖动 + 区分点击）/ statusBarPad / snapToEdge（松手贴边动画），
 * 悬浮球、面板、取色指针等所有悬浮窗口共用。
 */
final class FloatingDrag {

    private FloatingDrag() {
    }

    public static void setup(FloatingService s, View root, WindowManager.LayoutParams params,
                           Runnable onClick, boolean snap) {
        setup(s, root, params, onClick, snap, null);
    }

    /**
     * v2.37.32 带「吸附完成」回调的重载：悬浮球需要在贴边动画结束后
     * 翻转 TT 把手方向。onSnapEnd 为 null 时行为与旧签名完全一致。
     */
    public static void setup(FloatingService s, View root, WindowManager.LayoutParams params,
                           Runnable onClick, boolean snap, Runnable onSnapEnd) {
        // v2.27.0：params 未初始化时不绑定拖拽，防止 NPE 崩溃
        if (root == null || params == null) {
            return;
        }
        final float[] downRaw = new float[2];
        final int[] downPos = new int[2];
        final boolean[] dragged = {false};
        final int touchSlop = 12;

        root.setOnTouchListener((v, event) -> {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downRaw[0] = event.getRawX();
                    downRaw[1] = event.getRawY();
                    downPos[0] = params.x;
                    downPos[1] = params.y;
                    dragged[0] = false;
                    return true;

                case MotionEvent.ACTION_MOVE:
                    float dx = event.getRawX() - downRaw[0];
                    float dy = event.getRawY() - downRaw[1];
                    if (Math.abs(dx) > touchSlop || Math.abs(dy) > touchSlop) {
                        dragged[0] = true;
                    }
                    if (dragged[0]) {
                        DisplayMetrics dm = s.getResources().getDisplayMetrics();
                        params.x = (int) Math.max(0, Math.min(
                                dm.widthPixels - root.getWidth(),
                                downPos[0] + dx));
                        params.y = (int) Math.max(0, Math.min(
                                dm.heightPixels - root.getHeight() - statusBarPad(),
                                downPos[1] + dy));
                        s.safeUpdate(root, params);
                    }
                    return true;

                case MotionEvent.ACTION_UP:
                    if (dragged[0]) {
                        if (snap) {
                            snapToEdge(s, root, params, onSnapEnd);
                        } else if (onSnapEnd != null) {
                            onSnapEnd.run();
                        }
                    } else if (onClick != null) {
                        onClick.run();
                    }
                    return true;

                default:
                    return false;
            }
        });
    }

    /**
     * v2.37.98 带上下滑手势的拖拽：快速竖向滑动（竖向位移 ≥60dp 且
     * 竖向明显大于横向）触发 onFling，球弹回原位；其余行为与旧签名一致。
     * v2.37.102 增加按下/抬起钩子（悬浮球闲置隐身计时用）。
     */
    public static void setup(FloatingService s, View root, WindowManager.LayoutParams params,
                             Runnable onClick, boolean snap, Runnable onSnapEnd,
                             FlingListener fling, Runnable onTouchDown, Runnable onTouchUp) {
        final float[] downRaw = new float[2];
        final int[] downPos = new int[2];
        final boolean[] dragged = {false};
        final int touchSlop = 12;
        final float flingDist = 60 * s.getResources().getDisplayMetrics().density;

        root.setOnTouchListener((v, event) -> {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downRaw[0] = event.getRawX();
                    downRaw[1] = event.getRawY();
                    downPos[0] = params.x;
                    downPos[1] = params.y;
                    dragged[0] = false;
                    if (onTouchDown != null) {
                        onTouchDown.run();
                    }
                    return true;

                case MotionEvent.ACTION_MOVE:
                    float dx = event.getRawX() - downRaw[0];
                    float dy = event.getRawY() - downRaw[1];
                    if (Math.abs(dx) > touchSlop || Math.abs(dy) > touchSlop) {
                        dragged[0] = true;
                    }
                    if (dragged[0]) {
                        DisplayMetrics dm = s.getResources().getDisplayMetrics();
                        params.x = (int) Math.max(0, Math.min(
                                dm.widthPixels - root.getWidth(),
                                downPos[0] + dx));
                        params.y = (int) Math.max(0, Math.min(
                                dm.heightPixels - root.getHeight() - statusBarPad(),
                                downPos[1] + dy));
                        s.safeUpdate(root, params);
                    }
                    return true;

                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (onTouchUp != null) {
                        onTouchUp.run();
                    }
                    if (dragged[0]) {
                        float fdx = event.getRawX() - downRaw[0];
                        float fdy = event.getRawY() - downRaw[1];
                        if (Math.abs(fdy) >= flingDist && Math.abs(fdy) > Math.abs(fdx) * 1.5f) {
                            // 竖向手势：球弹回原位，不贴边
                            params.x = downPos[0];
                            params.y = downPos[1];
                            s.safeUpdate(root, params);
                            fling.onFling(fdy < 0);
                            return true;
                        }
                        if (snap) {
                            snapToEdge(s, root, params, onSnapEnd);
                        } else if (onSnapEnd != null) {
                            onSnapEnd.run();
                        }
                    } else if (onClick != null) {
                        onClick.run();
                    }
                    return true;

                default:
                    return false;
            }
        });
    }

    /** v2.37.98 竖向快速滑动回调：up=true 上滑，false 下滑。 */
    interface FlingListener {
        void onFling(boolean up);
    }

    static int statusBarPad() {
        return 24;
    }

    /** 松手后贴边：吸附到较近的左右边缘。 */
    static void snapToEdge(FloatingService s, View root, WindowManager.LayoutParams params) {
        snapToEdge(s, root, params, null);
    }

    /** v2.37.32 带完成回调的贴边吸附：动画结束（含目标点已到位）后通知调用方。
     * v2.37.102 悬浮球侧读取位置偏好（贴边侧 + 距边缘距离）。 */
    static void snapToEdge(FloatingService s, View root, WindowManager.LayoutParams params,
            Runnable onEnd) {
        if (root == null) {
            return;
        }
        DisplayMetrics dm = s.getResources().getDisplayMetrics();
        android.content.SharedPreferences sp = com.zdjl.auto.util.Prefs.of(
                s, com.zdjl.auto.util.Prefs.FLOATING);
        String side = sp.getString("ball_position_side", null);
        int marginDp = sp.getInt("ball_edge_margin_dp", 8);
        marginDp = Math.max(-20, Math.min(32, marginDp));
        int marginPx = Math.round(marginDp * dm.density);
        int targetX;
        if ("left".equals(side)) {
            targetX = marginPx;
        } else if ("right".equals(side)) {
            targetX = dm.widthPixels - root.getWidth() - marginPx;
        } else {
            // 未设置位置偏好：沿用就近贴边 + 8px 余量
            targetX = params.x + root.getWidth() / 2 <= dm.widthPixels / 2
                    ? 8 : dm.widthPixels - root.getWidth() - 8;
        }

        if (targetX == params.x) {
            if (onEnd != null) {
                onEnd.run();
            }
            return;
        }

        int from = params.x;
        android.animation.ValueAnimator animator =
                android.animation.ValueAnimator.ofInt(from, targetX);
        animator.setDuration(180);
        animator.addUpdateListener(a -> {
            params.x = (int) a.getAnimatedValue();
            s.safeUpdate(root, params);
        });
        if (onEnd != null) {
            animator.addListener(new android.animation.AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(android.animation.Animator animation) {
                    onEnd.run();
                }

                @Override
                public void onAnimationCancel(android.animation.Animator animation) {
                    onEnd.run();
                }
            });
        }
        animator.start();
    }
}
