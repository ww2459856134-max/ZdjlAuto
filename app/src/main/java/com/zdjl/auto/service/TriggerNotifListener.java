package com.zdjl.auto.service;

import android.content.Context;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import com.zdjl.auto.model.Trigger;
import com.zdjl.auto.util.TriggerStore;

import java.util.List;

/**
 * v2.24.77 通知触发：监听系统通知，标题/内容含关键字时启动对应脚本。
 * 需要用户在「设置 → 通知使用权」中授予本应用权限。
 */
public class TriggerNotifListener extends NotificationListenerService {

    /** v2.35.13 静态引用：引擎「读取当前通知」用。 */
    private static TriggerNotifListener instance;

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
    }

    @Override
    public void onDestroy() {
        if (instance == this) {
            instance = null;
        }
        super.onDestroy();
    }

    /**
     * v2.35.13 读取当前通知栏全部通知（仅已授予通知使用权时可用）。
     * @param max 最多返回条数，<=0 表示全部
     * @return 每行「来源|标题|内容」，未授权/无通知返回空串
     */
    public static String activeNotifsText(int max) {
        TriggerNotifListener svc = instance;
        if (svc == null) {
            return "";
        }
        try {
            StatusBarNotification[] list = svc.getActiveNotifications();
            if (list == null) {
                return "";
            }
            StringBuilder sb = new StringBuilder();
            int n = 0;
            for (StatusBarNotification sbn : list) {
                if (sbn == null || sbn.getNotification() == null) {
                    continue;
                }
                if (max > 0 && n >= max) {
                    break;
                }
                android.os.Bundle ex = sbn.getNotification().extras;
                CharSequence t = ex != null
                        ? ex.getCharSequence(
                        android.app.Notification.EXTRA_TITLE) : null;
                CharSequence c = ex != null
                        ? ex.getCharSequence(
                        android.app.Notification.EXTRA_TEXT) : null;
                sb.append(sbn.getPackageName()).append('|')
                        .append(t == null ? "" : t.toString()).append('|')
                        .append(c == null ? "" : c.toString()).append('\n');
                n++;
            }
            return sb.toString().trim();
        } catch (Throwable e) {
            return "";
        }
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        try {
            if (sbn == null || sbn.getNotification() == null) {
                return;
            }
            Context ctx = this;
            // v2.35.13 监听开关开启时：写变量 通知_来源/标题/内容 + 记历史
            // （须在触发器短路判断之前执行）
            CharSequence nTitle = sbn.getNotification().extras != null
                    ? sbn.getNotification().extras.getCharSequence(
                    android.app.Notification.EXTRA_TITLE) : null;
            CharSequence nText = sbn.getNotification().extras != null
                    ? sbn.getNotification().extras.getCharSequence(
                    android.app.Notification.EXTRA_TEXT) : null;
            ScriptEngine.onNotifObserved(ctx,
                    sbn.getPackageName() == null ? "" : sbn.getPackageName(),
                    nTitle == null ? "" : nTitle.toString(),
                    nText == null ? "" : nText.toString());
            List<Trigger> list = TriggerStore.all(ctx);
            if (list.isEmpty()) {
                return;
            }
            boolean any = false;
            for (Trigger t : list) {
                if (t.enabled && t.type == 5) {
                    any = true;
                    break;
                }
            }
            if (!any) {
                return;
            }
            CharSequence title = sbn.getNotification().extras != null
                    ? sbn.getNotification().extras.getCharSequence(
                    android.app.Notification.EXTRA_TITLE) : null;
            CharSequence text = sbn.getNotification().extras != null
                    ? sbn.getNotification().extras.getCharSequence(
                    android.app.Notification.EXTRA_TEXT) : null;
            String content = (title == null ? "" : title.toString())
                    + "\n" + (text == null ? "" : text.toString());
            String pkg = sbn.getPackageName() == null
                    ? "" : sbn.getPackageName();
            // v2.35.13 监听开关开启时：写变量 通知_来源/标题/内容 + 记历史
            ScriptEngine.onNotifObserved(ctx, pkg,
                    title == null ? "" : title.toString(),
                    text == null ? "" : text.toString());
            for (final Trigger t : list) {
                if (!t.enabled || t.type != 5) {
                    continue;
                }
                String key = t.param1 == null ? "" : t.param1.trim();
                boolean hit = key.isEmpty()
                        ? content.trim().length() > 0
                        : content.contains(key);
                if (hit) {
                    if (t.param2 != null && !t.param2.trim().isEmpty()) {
                        ScriptEngine.setVar(t.param2.trim(), content);
                    }
                    TriggerManager.fire(ctx, t);
                }
            }
        } catch (Throwable ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "TriggerNotifListener Throwable: " + ignored);
        }
    }
}
