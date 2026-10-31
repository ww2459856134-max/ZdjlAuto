package com.zdjl.auto.shizuku;

import android.hardware.input.InputManager;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;

/**
 * v2.24.34：Shizuku 用户服务实现（app_process 以 shell uid 运行）。
 * shell 身份具备 INJECT_EVENTS 权限，可注入带 pressure/size 的 MotionEvent，
 * 这是无障碍 dispatchGesture 做不到的（那条通道没有压力参数）。
 */
public class ShizukuClickService extends IUserService.Stub {

    @Override
    public String ping() {
        return "pong";
    }

    @Override
    public boolean click(int x, int y, float pressure, float size, int pressMs) {
        try {
            MotionEvent.PointerProperties pp =
                    new MotionEvent.PointerProperties();
            pp.id = 0;
            pp.toolType = MotionEvent.TOOL_TYPE_FINGER;
            MotionEvent.PointerProperties[] pps =
                    new MotionEvent.PointerProperties[]{pp};
            MotionEvent.PointerCoords pc = new MotionEvent.PointerCoords();
            pc.x = x;
            pc.y = y;
            pc.pressure = Math.max(0f, Math.min(1f, pressure));
            pc.size = Math.max(0f, Math.min(1f, size));
            MotionEvent.PointerCoords[] pcs =
                    new MotionEvent.PointerCoords[]{pc};
            long now = SystemClock.uptimeMillis();
            MotionEvent down = MotionEvent.obtain(
                    now, now, MotionEvent.ACTION_DOWN,
                    1, pps, pcs,
                    0 /*metaState*/, 0 /*buttonState*/,
                    1f /*xPrecision*/, 1f /*yPrecision*/,
                    0 /*deviceId*/, 0 /*edgeFlags*/,
                    InputDevice.SOURCE_TOUCHSCREEN, 0 /*flags*/);
            boolean ok = inject(down);
            down.recycle();
            if (!ok) {
                return false;
            }
            int hold = Math.max(30, pressMs);
            SystemClock.sleep(hold);
            MotionEvent up = MotionEvent.obtain(
                    now, now + hold, MotionEvent.ACTION_UP,
                    1, pps, pcs,
                    0, 0, 1f, 1f, 0, 0,
                    InputDevice.SOURCE_TOUCHSCREEN, 0);
            ok = inject(up);
            up.recycle();
            return ok;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 反射调 InputManager.injectInputEvent(event, 0)。 */
    private boolean inject(MotionEvent event) {
        try {
            // getInstance() 在部分 SDK 标记 @hide，全部走反射
            Object im = Class.forName("android.hardware.input.InputManager")
                    .getMethod("getInstance").invoke(null);
            java.lang.reflect.Method m = im.getClass().getMethod(
                    "injectInputEvent", android.view.InputEvent.class, int.class);
            Object r = m.invoke(im, event, 0 /*INJECT_INPUT_EVENT_MODE_ASYNC*/);
            return r instanceof Boolean && (Boolean) r;
        } catch (Throwable t) {
            return false;
        }
    }

    @Override
    public void destroy() {
    }
}
