package com.zdjl.auto.util;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.Context;
import android.content.SharedPreferences;

import java.util.List;

/**
 * v2.37.141：移植点击助手设置页的功能开关。
 *
 * <p>开关统一写入 {@link Prefs#SETTINGS}，键名与 TouchTool SettingSaver 对应；
 * 默认值也与 TouchTool 一致。所有读取都带兜底，未写入时按默认值工作。
 */
public final class FeatureSettings {

    public static final String KEY_APP_ENABLED = "app_service_enabled";
    public static final String KEY_KEEP_ALIVE = "app_keep_alive_service";
    public static final String KEY_HIDE_BACKGROUND = "app_hide_activity_background";
    public static final String KEY_GESTURE_TRACE = "task_gesture_trace";
    public static final String KEY_TARGET_MARK = "task_target_mark";
    public static final String KEY_RUNNING_TIPS = "task_running_tips";
    public static final String KEY_DETAIL_LOG = "task_detail_log";
    public static final String KEY_RESET_LOG = "task_reset_detail_log";
    public static final String KEY_VOLUME_STOP = "task_volume_key_stop";

    private FeatureSettings() {
    }

    private static SharedPreferences p(Context context) {
        return Prefs.of(context, Prefs.SETTINGS);
    }

    /** 功能启用总开关（TouchTool APP_SERVICE，默认关闭）。 */
    public static boolean isAppEnabled(Context c) {
        return c != null && p(c).getBoolean(KEY_APP_ENABLED, false);
    }

    public static void setAppEnabled(Context c, boolean on) {
        p(c).edit().putBoolean(KEY_APP_ENABLED, on).apply();
    }

    /** 前台服务常驻通知（默认关闭）。 */
    public static boolean isKeepAliveEnabled(Context c) {
        return c != null && p(c).getBoolean(KEY_KEEP_ALIVE, false);
    }

    public static void setKeepAliveEnabled(Context c, boolean on) {
        p(c).edit().putBoolean(KEY_KEEP_ALIVE, on).apply();
    }

    /** 最近任务列表隐藏本应用（默认关闭）。 */
    public static boolean isHideBackgroundEnabled(Context c) {
        return c != null && p(c).getBoolean(KEY_HIDE_BACKGROUND, false);
    }

    public static void setHideBackgroundEnabled(Context c, boolean on) {
        p(c).edit().putBoolean(KEY_HIDE_BACKGROUND, on).apply();
    }

    public static boolean isGestureTraceEnabled(Context c) {
        return c != null && p(c).getBoolean(KEY_GESTURE_TRACE, false);
    }

    public static void setGestureTraceEnabled(Context c, boolean on) {
        p(c).edit().putBoolean(KEY_GESTURE_TRACE, on).apply();
    }

    public static boolean isTargetMarkEnabled(Context c) {
        return c != null && p(c).getBoolean(KEY_TARGET_MARK, false);
    }

    public static void setTargetMarkEnabled(Context c, boolean on) {
        p(c).edit().putBoolean(KEY_TARGET_MARK, on).apply();
    }

    /** 任务启动时屏幕顶部显示小圆点提示（默认开启）。 */
    public static boolean isRunningTipsEnabled(Context c) {
        return c == null || p(c).getBoolean(KEY_RUNNING_TIPS, true);
    }

    public static void setRunningTipsEnabled(Context c, boolean on) {
        p(c).edit().putBoolean(KEY_RUNNING_TIPS, on).apply();
    }

    /** 任务详细日志：记录每个节点的开始/完成/耗时（默认开启）。 */
    public static boolean isDetailLogEnabled(Context c) {
        return c == null || p(c).getBoolean(KEY_DETAIL_LOG, true);
    }

    public static void setDetailLogEnabled(Context c, boolean on) {
        p(c).edit().putBoolean(KEY_DETAIL_LOG, on).apply();
    }

    /** 任务日志重置：启动任务时先清空运行日志（默认关闭）。 */
    public static boolean isResetLogEnabled(Context c) {
        return c != null && p(c).getBoolean(KEY_RESET_LOG, false);
    }

    public static void setResetLogEnabled(Context c, boolean on) {
        p(c).edit().putBoolean(KEY_RESET_LOG, on).apply();
    }

    /** 音量按键关闭任务（默认关闭）。 */
    public static boolean isVolumeKeyStopEnabled(Context c) {
        return c != null && p(c).getBoolean(KEY_VOLUME_STOP, false);
    }

    public static void setVolumeKeyStopEnabled(Context c, boolean on) {
        p(c).edit().putBoolean(KEY_VOLUME_STOP, on).apply();
    }

    /** 立即把当前任务加入/移出最近任务列表（TouchTool AppHideActivityBackground 同款）。 */
    public static void applyHideFromRecents(Activity activity) {
        if (activity == null) return;
        try {
            ActivityManager manager = (ActivityManager)
                    activity.getSystemService(Context.ACTIVITY_SERVICE);
            if (manager == null) return;
            int taskId = activity.getTaskId();
            List<ActivityManager.AppTask> tasks = manager.getAppTasks();
            if (tasks == null) return;
            boolean hide = isHideBackgroundEnabled(activity);
            for (ActivityManager.AppTask task : tasks) {
                ActivityManager.RecentTaskInfo info = task.getTaskInfo();
                if (info != null && info.id == taskId) task.setExcludeFromRecents(hide);
            }
        } catch (Throwable ignored) {
        }
    }
}
