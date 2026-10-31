package com.zdjl.auto.record;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;

import com.zdjl.auto.R;

/**
 * 录制用全屏透明覆盖层。
 *
 * <p>录制原理说明：普通应用无法直接监听其它应用的触摸事件，标准做法是在
 * 屏幕上方铺一层**透明的、可接收触摸**的 View，用户的手指先落到这层上，
 * 我们把事件记下来，再用无障碍手势把同一次操作"还"给下层的应用，
 * 这样用户看起来操作是正常的，同时我们完整拿到了轨迹。
 *
 * <p>覆盖层同时承担"悬浮控制条"的角色，所以它有两部分：
 * 一个透明的全屏触摸捕获层，以及底部/侧边的悬浮按钮条。
 */
public class RecordOverlay {

    public interface Listener {
        /** 录制开始。 */
        void onRecordStarted();

        /** 捕获到一次完整手势，需要被转发给下层应用。 */
        void onGestureForward(int x1, int y1, int x2, int y2, long duration, boolean isClick);

        /** 用户点了"暂停录制"。 */
        void onPauseToggle(boolean paused);

        /** 用户点了"停止录制"。 */
        void onStopRequested();
    }

    /** 判定为点击的最大位移（像素）。 */
    private static final int TAP_SLOP = 20;
    /** 判定为长按的最短时长（毫秒）。 */
    private static final long LONG_PRESS_TIME = 600;

    private final Context context;
    private final WindowManager windowManager;
    private final Listener listener;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private View rootView;
    private View controlBar;
    private boolean showing;
    private boolean paused;

    private float downX;
    private float downY;
    private long downTime;
    private boolean moved;

    public RecordOverlay(Context context, Listener listener) {
        this.context = context;
        this.listener = listener;
        this.windowManager = (WindowManager) context.getSystemService(Context.WINDOW_SERVICE);
    }

    @SuppressLint("ClickableViewAccessibility")
    public void show() {
        if (showing) {
            return;
        }
        rootView = LayoutInflater.from(context).inflate(R.layout.overlay_record, null);

        int type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;

        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;

        // 透明层：所有触摸都从这里经过
        rootView.setOnTouchListener(this::handleTouch);

        // 控制条部分要能单独点击，不参与触摸捕获
        controlBar = rootView.findViewById(R.id.record_control_bar);
        setupControlBar();

        windowManager.addView(rootView, lp);
        showing = true;

        if (listener != null) {
            listener.onRecordStarted();
        }
    }

    private void setupControlBar() {
        View pause = controlBar.findViewById(R.id.btn_overlay_pause);
        View stop = controlBar.findViewById(R.id.btn_overlay_stop);
        View dragHandle = controlBar.findViewById(R.id.overlay_drag_handle);

        pause.setOnClickListener(v -> {
            paused = !paused;
            listener.onPauseToggle(paused);
        });

        stop.setOnClickListener(v -> {
            if (listener != null) {
                listener.onStopRequested();
            }
        });

        // 拖动控制条
        dragHandle.setOnTouchListener(new View.OnTouchListener() {
            private int startX;
            private int startY;
            private float touchX;
            private float touchY;
            private WindowManager.LayoutParams params;

            @Override
            public boolean onTouch(View v, MotionEvent event) {
                WindowManager.LayoutParams lp =
                        (WindowManager.LayoutParams) controlBar.getLayoutParams();
                switch (event.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        params = lp;
                        startX = lp.x;
                        startY = lp.y;
                        touchX = event.getRawX();
                        touchY = event.getRawY();
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        if (params != null) {
                            params.x = startX + (int) (event.getRawX() - touchX);
                            params.y = startY + (int) (event.getRawY() - touchY);
                            windowManager.updateViewLayout(controlBar, params);
                        }
                        return true;
                    default:
                        return false;
                }
            }
        });
    }

    private boolean handleTouch(View v, MotionEvent event) {
        if (paused) {
            // 暂停时不拦截，让用户能正常操作手机
            return false;
        }
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = event.getRawX();
                downY = event.getRawY();
                downTime = System.currentTimeMillis();
                moved = false;
                return true;

            case MotionEvent.ACTION_MOVE:
                if (Math.abs(event.getRawX() - downX) > TAP_SLOP
                        || Math.abs(event.getRawY() - downY) > TAP_SLOP) {
                    moved = true;
                }
                return true;

            case MotionEvent.ACTION_UP:
                long duration = System.currentTimeMillis() - downTime;
                // 分辨率自适应：录制坐标转基准分辨率存储（v2.14.0）
                int x1 = com.zdjl.auto.service.CoordScale.ux(
                        v.getContext(), (int) downX);
                int y1 = com.zdjl.auto.service.CoordScale.uy(
                        v.getContext(), (int) downY);
                int x2 = com.zdjl.auto.service.CoordScale.ux(
                        v.getContext(), (int) event.getRawX());
                int y2 = com.zdjl.auto.service.CoordScale.uy(
                        v.getContext(), (int) event.getRawY());
                if (!moved) {
                    // 原地按下抬起：点击或长按
                    listener.onGestureForward(x1, y1, x2, y2,
                            duration, duration < LONG_PRESS_TIME);
                } else {
                    // 有位移：滑动，时长至少要给一个合理下限
                    listener.onGestureForward(x1, y1, x2, y2,
                            Math.max(duration, 100), false);
                }
                return true;

            case MotionEvent.ACTION_CANCEL:
                return true;

            default:
                return false;
        }
    }

    public void setPaused(boolean paused) {
        this.paused = paused;
    }

    public boolean isPaused() {
        return paused;
    }

    public void hide() {
        if (!showing || rootView == null) {
            return;
        }
        try {
            windowManager.removeView(rootView);
        } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "RecordOverlay Exception: " + ignored);
        }
        rootView = null;
        controlBar = null;
        showing = false;
    }

    public boolean isShowing() {
        return showing;
    }
}
