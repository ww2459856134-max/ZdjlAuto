package com.zdjl.auto.ui.about;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * v2.37.136：后台更新检查（由 AppUpdater.scheduleBackgroundCheck 通过 AlarmManager
 * 每 12 小时触发）。替代原 TouchTool 的 WorkManager Worker——后者的 AndroidX
 * Startup 自动初始化在真机上会先于 Application.onCreate 运行并导致启动即闪退。
 */
public class UpdateCheckReceiver extends BroadcastReceiver {

    public static final String ACTION_BACKGROUND_CHECK =
            "com.zdjl.auto.action.UPDATE_BACKGROUND_CHECK";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !ACTION_BACKGROUND_CHECK.equals(intent.getAction())) {
            return;
        }
        final PendingResult pending = goAsync();
        final Context app = context.getApplicationContext();
        new Thread(() -> {
            try {
                AppUpdater.backgroundCheck(app);
            } catch (Throwable ignored) {
            } finally {
                pending.finish();
            }
        }, "app-update-alarm").start();
    }
}
