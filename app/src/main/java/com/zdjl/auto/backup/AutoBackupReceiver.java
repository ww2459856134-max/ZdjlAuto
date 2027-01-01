package com.zdjl.auto.backup;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

/**
 * v2.37.140：AlarmManager 每天午夜发来的自动备份检查。
 * 在 goAsync + 工作线程里执行数据库/文件操作，结束后一定 finish。
 */
public class AutoBackupReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !AutoBackupManager.ACTION_AUTO_BACKUP.equals(intent.getAction())) {
            return;
        }
        final PendingResult pending = goAsync();
        final Context app = context.getApplicationContext();
        new Thread(() -> {
            try {
                AutoBackupManager.onAlarm(app);
            } catch (Throwable t) {
                Log.e("ZdjlAutoBackup", "alarm handling failed", t);
            } finally {
                pending.finish();
            }
        }, "zdjl-auto-backup").start();
    }
}
