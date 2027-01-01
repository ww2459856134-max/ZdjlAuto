package com.zdjl.auto.ui.about;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;

import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;

import com.zdjl.auto.ui.MainActivity;

/**
 * 应用内升级安装完成后（MY_PACKAGE_REPLACED）自动拉起 App 并提示新版本，
 * 同时清理历史升级包残留。系统保护广播，仅自身包名更新时触发。
 */
public class UpdateInstalledReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (!Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction())) return;
        try {
            AppUpdater.cleanupOldUpdates(context, AppUpdater.installVersion(context));
        } catch (Throwable ignored) {
        }
        String version;
        try {
            PackageManager pm = context.getPackageManager();
            PackageInfo info = pm.getPackageInfo(context.getPackageName(), 0);
            version = info.versionName;
        } catch (Throwable error) {
            version = null;
        }
        try {
            Intent launch = new Intent(context, MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            context.startActivity(launch);
        } catch (Throwable ignored) {
            // 后台启动受限时退回通知
        }
        try {
            if (Build.VERSION.SDK_INT >= 33
                    && ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) return;
            Intent launch = new Intent(context, MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            android.app.PendingIntent pending = android.app.PendingIntent.getActivity(context, 1002, launch,
                    android.app.PendingIntent.FLAG_UPDATE_CURRENT | android.app.PendingIntent.FLAG_IMMUTABLE);
            androidx.core.app.NotificationCompat.Builder builder = new androidx.core.app.NotificationCompat.Builder(context, "app_update")
                    .setSmallIcon(com.zdjl.auto.R.drawable.icon_download)
                    .setContentTitle("自动精灵 已更新")
                    .setContentText("已更新到 " + (version == null ? "新版本" : version))
                    .setContentIntent(pending)
                    .setAutoCancel(true);
            NotificationManagerCompat.from(context).notify(1002, builder.build());
        } catch (Throwable ignored) {
        }
    }
}
