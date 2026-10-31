package com.zdjl.auto.service;

import android.content.Context;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.TextView;

/**
 * 脚本「提示」节点用自绘悬浮横幅（v2.10.1）。
 *
 * <p>部分云手机/定制 ROM 会限制或吞掉普通应用的 Toast，改用
 * SYSTEM_ALERT_WINDOW 悬浮窗横幅显示（应用已有悬浮窗权限），
 * 任何 ROM 上都必然可见。横幅居屏幕中上部显示 2.2 秒后自动移除；
 * 连续多条时依次向下偏移，不互相覆盖。
 */
public final class ScriptToast {

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    /** 当前在屏的横幅数量，用于垂直偏移。 */
    private static int shown;

    private ScriptToast() {
    }

    /** 显示横幅（位置 0=顶部/1=居中/2=底部，时长毫秒，<=0 用默认 2200）。 */
    public static void show(Context context, String msg, long durationMs, int position) {
        if (msg == null || msg.isEmpty()) {
            return;
        }
        final long dur = durationMs > 0 ? durationMs : 2200;
        MAIN.post(() -> {
            WindowManager wm = (WindowManager)
                    context.getSystemService(Context.WINDOW_SERVICE);
            if (wm == null) {
                return;
            }
            final TextView tv = new TextView(context);
            tv.setText(msg);
            tv.setTextColor(Color.WHITE);
            tv.setTextSize(14);
            tv.setGravity(Gravity.CENTER);
            tv.setPadding(40, 24, 40, 24);
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(24);
            bg.setColor(0xE6323232);
            bg.setStroke(1, 0x33FFFFFF);
            tv.setBackground(bg);

            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                    PixelFormat.TRANSLUCENT);
            int dm = context.getResources().getDisplayMetrics().heightPixels;
            switch (position) {
                case 1:
                    lp.gravity = Gravity.CENTER;
                    break;
                case 2:
                    lp.gravity = Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM;
                    lp.y = (int) (dm * 0.15f) + shown * 120;
                    break;
                case 0:
                default:
                    lp.gravity = Gravity.CENTER_HORIZONTAL | Gravity.TOP;
                    lp.y = 160 + shown * 120;
                    break;
            }
            shown++;
            try {
                wm.addView(tv, lp);
            } catch (Exception e) {
                shown--;
                return;
            }
            MAIN.postDelayed(() -> {
                try {
                    wm.removeView(tv);
                } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "ScriptToast Exception: " + ignored);
        }
                shown = Math.max(0, shown - 1);
            }, dur);
        });
    }

    /** 兼容旧签名：顶部显示 2.2 秒。 */
    public static void show(Context context, String msg) {
        show(context, msg, 2200, 0);
    }
}
