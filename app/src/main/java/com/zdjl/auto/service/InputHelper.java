package com.zdjl.auto.service;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;

/**
 * 文本输入兜底方案。
 *
 * <p>当目标输入框不接受 {@code ACTION_SET_TEXT} 时（部分自绘控件、游戏内输入框），
 * 退回"写剪贴板 + 再尝试一次 SET_TEXT"的做法。
 */
public final class InputHelper {

    private InputHelper() {
    }

    /** 把文本放进剪贴板，稍后再尝试写入一次目标输入框。 */
    public static void inputText(Context context, String text) {
        if (text == null || text.isEmpty()) {
            return;
        }
        try {
            ClipboardManager cm = (ClipboardManager)
                    context.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm == null) {
                return;
            }
            cm.setPrimaryClip(ClipData.newPlainText("zdjl_auto_input", text));

            // 给系统一点时间把剪贴板同步给目标应用，再重试一次写入
            ZdjlAccessibilityService service = ZdjlAccessibilityService.get();
            if (service == null) {
                return;
            }
            new Handler(Looper.getMainLooper())
                    .postDelayed(() -> service.setTextOnFocused(text), 300);
        } catch (Exception e) {
            e.printStackTrace();
        }
    }
}
