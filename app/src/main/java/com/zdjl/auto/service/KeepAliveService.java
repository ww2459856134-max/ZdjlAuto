package com.zdjl.auto.service;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;
import android.util.Log;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;

import com.zdjl.auto.R;
import com.zdjl.auto.ui.MainActivity;
import com.zdjl.auto.util.FeatureSettings;

/**
 * v2.37.141 移植点击助手 KeepAliveService：开启后显示一条常驻前台服务通知，
 * 提升应用在后台的存活能力。默认关闭，开关状态保存在 FeatureSettings。
 */
public class KeepAliveService extends Service {

    public static final String CHANNEL_ID = "zdjl_keep_alive_service";
    private static final int NOTIFICATION_ID = 0x4B41;

    /** 设置开关：保存偏好并立即启动/停止。 */
    public static void setEnabled(Context context, boolean enabled) {
        FeatureSettings.setKeepAliveEnabled(context, enabled);
        try {
            Intent intent = new Intent(context.getApplicationContext(), KeepAliveService.class);
            if (enabled) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.getApplicationContext().startForegroundService(intent);
                } else {
                    context.getApplicationContext().startService(intent);
                }
            } else {
                context.getApplicationContext().stopService(intent);
            }
        } catch (Throwable t) {
            Log.w("ZdjlKeepAlive", "toggle service skipped", t);
        }
    }

    /** 应用启动时恢复用户上次开启的前台服务。 */
    public static void sync(Context context) {
        if (!FeatureSettings.isKeepAliveEnabled(context)) return;
        try {
            Intent intent = new Intent(context.getApplicationContext(), KeepAliveService.class);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.getApplicationContext().startForegroundService(intent);
            } else {
                context.getApplicationContext().startService(intent);
            }
        } catch (Throwable t) {
            Log.w("ZdjlKeepAlive", "restore service skipped", t);
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        createChannel();
        startForeground(NOTIFICATION_ID, buildNotification());
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        startForeground(NOTIFICATION_ID, buildNotification());
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        try {
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) nm.cancel(NOTIFICATION_ID);
        } catch (Throwable ignored) {
        }
        super.onDestroy();
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm == null) return;
            NotificationChannel channel = nm.getNotificationChannel(CHANNEL_ID);
            if (channel == null) {
                channel = new NotificationChannel(CHANNEL_ID, "前台服务通知",
                        NotificationManager.IMPORTANCE_LOW);
                channel.setDescription("应用服务正在前台运行的通知");
                nm.createNotificationChannel(channel);
            }
        }
    }

    private Notification buildNotification() {
        Intent open = new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(this, 0x4B42, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.icon_bolt)
                .setContentTitle("自动精灵 · 前台服务")
                .setContentText("应用正在后台保持运行")
                .setOngoing(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setContentIntent(pi)
                .build();
    }
}
