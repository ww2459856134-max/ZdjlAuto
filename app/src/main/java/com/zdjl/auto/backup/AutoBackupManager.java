package com.zdjl.auto.backup;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.Log;

import com.zdjl.auto.BuildConfig;
import com.zdjl.auto.data.ScriptRepository;
import com.zdjl.auto.model.Action;
import com.zdjl.auto.model.Script;
import com.zdjl.auto.util.Prefs;
import com.zdjl.auto.util.TaskRunner;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * v2.37.140 移植自点击助手的「自动备份」。
 *
 * <p>可选不备份 / 每 1 天 / 每 3 天 / 每 7 天（默认不备份）。每天午夜由
 * AlarmManager 唤醒计数，满周期后把 ZdjlAuto 的全部脚本（含每个动作的完整
 * JSON 配置、标签、排序、脚本钩子）和全局变量导出到
 * {@code Download/ZdjlAuto/ZdjlAuto_yyyyMMdd_HHmmss.json}。
 * 也可在设置里点「立即备份」。
 */
public final class AutoBackupManager {

    public static final String ACTION_AUTO_BACKUP = "com.zdjl.auto.action.AUTO_BACKUP";
    public static final String[] LABELS = {"不备份", "每 1 天", "每 3 天", "每 7 天"};
    public static final int[] DAYS = {0, 1, 3, 7};
    public static final String DOWNLOAD_SUBDIR = "ZdjlAuto";

    private static final String KEY_INDEX = "auto_backup_days";
    private static final String KEY_TIMES = "auto_backup_times";
    private static final String KEY_LAST_TIME = "auto_backup_last_time";
    private static final String KEY_LAST_NAME = "auto_backup_last_name";
    private static final int REQUEST_CODE = 4107;

    private AutoBackupManager() {
    }

    public interface Callback {
        void onFinished(Result result);
    }

    public static final class Result {
        public final boolean success;
        public final String message;
        public final String fileName;

        Result(boolean success, String message, String fileName) {
            this.success = success;
            this.message = message;
            this.fileName = fileName;
        }
    }

    public static int intervalIndex(Context context) {
        int idx = Prefs.of(context, Prefs.SETTINGS).getInt(KEY_INDEX, 0);
        return idx < 0 || idx >= DAYS.length ? 0 : idx;
    }

    public static String intervalLabel(Context context) {
        return LABELS[intervalIndex(context)];
    }

    public static void setIntervalIndex(Context context, int index) {
        if (index < 0 || index >= DAYS.length) index = 0;
        Prefs.of(context, Prefs.SETTINGS).edit()
                .putInt(KEY_INDEX, index)
                .putInt(KEY_TIMES, 0)
                .apply();
        scheduleNext(context);
    }

    public static long lastBackupTime(Context context) {
        return Prefs.of(context, Prefs.SETTINGS).getLong(KEY_LAST_TIME, 0L);
    }

    public static String lastBackupName(Context context) {
        return Prefs.of(context, Prefs.SETTINGS).getString(KEY_LAST_NAME, "");
    }

    /**
     * 安排下一个本地午夜检查；每触发一次后由 Receiver 再安排下一天。
     * 使用非精确 setAndAllowWhileIdle，无需 SCHEDULE_EXACT_ALARM 权限。
     */
    public static void scheduleNext(Context context) {
        if (context == null) return;
        try {
            Context app = context.getApplicationContext();
            AlarmManager am = (AlarmManager) app.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            PendingIntent pending = pendingIntent(app);
            if (intervalIndex(app) == 0) {
                am.cancel(pending);
                return;
            }
            Calendar cal = Calendar.getInstance();
            cal.setTimeInMillis(System.currentTimeMillis());
            cal.set(Calendar.HOUR_OF_DAY, 0);
            cal.set(Calendar.MINUTE, 0);
            cal.set(Calendar.SECOND, 0);
            cal.set(Calendar.MILLISECOND, 0);
            cal.add(Calendar.DAY_OF_MONTH, 1);
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, cal.getTimeInMillis(), pending);
        } catch (Throwable t) {
            Log.e("ZdjlAutoBackup", "schedule failed", t);
        }
    }

    private static PendingIntent pendingIntent(Context app) {
        Intent intent = new Intent(app, AutoBackupReceiver.class)
                .setAction(ACTION_AUTO_BACKUP);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getBroadcast(app, REQUEST_CODE, intent, flags);
    }

    /** Alarm 到点：先排下一天，再按 TouchTool 的计数逻辑判断是否满周期。 */
    public static void onAlarm(Context context) {
        Context app = context.getApplicationContext();
        scheduleNext(app);
        int index = intervalIndex(app);
        if (index == 0) return;
        SharedPreferences p = Prefs.of(app, Prefs.SETTINGS);
        int times = p.getInt(KEY_TIMES, 0) + 1;
        if (times < DAYS[index]) {
            p.edit().putInt(KEY_TIMES, times).apply();
            return;
        }
        p.edit().putInt(KEY_TIMES, 0).apply();
        try {
            Result result = backupNow(app);
            Log.i("ZdjlAutoBackup", result.message);
        } catch (Throwable t) {
            Log.e("ZdjlAutoBackup", "scheduled backup failed", t);
        }
    }

    /** 设置页「立即备份」：后台生成，完成后主线程提示。 */
    public static void backupNowAsync(Context context, Callback callback) {
        final Context app = context.getApplicationContext();
        TaskRunner.run(() -> backupNow(app), result -> {
            if (callback != null) callback.onFinished(result);
        }, error -> {
            if (callback != null) callback.onFinished(new Result(false,
                    "备份失败：" + (error.getMessage() == null ? error.toString() : error.getMessage()), ""));
        });
    }

    /** 立即生成一份完整备份到系统下载目录（应用专属子目录，MediaStore 无需存储权限）。 */
    public static Result backupNow(Context context) throws Exception {
        Context app = context.getApplicationContext();
        String json = buildBackupJson(app);
        String name = "ZdjlAuto_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)
                .format(new Date()) + ".json";
        ContentValues cv = new ContentValues();
        cv.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
        cv.put(MediaStore.MediaColumns.MIME_TYPE, "application/json");
        cv.put(MediaStore.MediaColumns.RELATIVE_PATH,
                Environment.DIRECTORY_DOWNLOADS + "/" + DOWNLOAD_SUBDIR);
        cv.put(MediaStore.MediaColumns.IS_PENDING, 1);
        Uri uri = app.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
        if (uri == null) throw new java.io.IOException("无法在下载目录创建备份文件");
        try {
            try (OutputStream os = app.getContentResolver().openOutputStream(uri)) {
                if (os == null) throw new java.io.IOException("无法打开备份输出流");
                os.write(json.getBytes(StandardCharsets.UTF_8));
                os.flush();
            }
            ContentValues done = new ContentValues();
            done.put(MediaStore.MediaColumns.IS_PENDING, 0);
            app.getContentResolver().update(uri, done, null, null);
        } catch (Exception error) {
            try {
                app.getContentResolver().delete(uri, null, null);
            } catch (Throwable ignored) {
            }
            throw error;
        }
        Prefs.of(app, Prefs.SETTINGS).edit()
                .putLong(KEY_LAST_TIME, System.currentTimeMillis())
                .putString(KEY_LAST_NAME, name).apply();
        return new Result(true,
                "已备份到 Download/" + DOWNLOAD_SUBDIR + "/" + name, name);
    }

    /** 完整备份内容（独立成包内方法便于单测校验 JSON 结构）。 */
    public static String buildBackupJson(Context context) throws Exception {
        JSONObject root = new JSONObject();
        root.put("schema", "zdjl-auto-backup");
        root.put("schemaVersion", 1);
        root.put("appVersion", BuildConfig.VERSION_NAME);
        root.put("versionCode", BuildConfig.VERSION_CODE);
        root.put("exportedAt", System.currentTimeMillis());

        List<Script> scripts = ScriptRepository.get(context).getAllScripts();
        JSONArray scriptArray = new JSONArray();
        for (Script script : scripts) {
            JSONObject so = new JSONObject();
            so.put("id", script.getId());
            so.put("name", script.getName());
            so.put("description", script.getDescription());
            so.put("startDelay", script.getStartDelay());
            so.put("enabled", script.isEnabled());
            so.put("loop", script.isLoop());
            so.put("loopCount", script.getLoopCount());
            so.put("createdAt", script.getCreatedAt());
            so.put("updatedAt", script.getUpdatedAt());
            so.put("runCount", script.getRunCount());
            so.put("sortIndex", script.getSortIndex());
            JSONArray tags = new JSONArray();
            for (String tag : script.getTags()) tags.put(tag);
            so.put("tags", tags);
            if (script.getListen() != null) so.put("listen", script.getListen());
            JSONArray actions = new JSONArray();
            for (Action action : script.getActions()) actions.put(action.toJson());
            so.put("actions", actions);
            scriptArray.put(so);
        }
        root.put("scripts", scriptArray);
        root.put("globalVariables", mapToJson(Prefs.of(context, Prefs.GLOBAL_VARS).getAll()));
        JSONObject prefs = new JSONObject();
        prefs.put("settings", mapToJson(Prefs.of(context, Prefs.SETTINGS).getAll()));
        prefs.put("triggers", mapToJson(Prefs.of(context, Prefs.TRIGGER).getAll()));
        root.put("preferences", prefs);
        return root.toString(2);
    }

    private static JSONObject mapToJson(Map<String, ?> map) throws Exception {
        JSONObject out = new JSONObject();
        for (Map.Entry<String, ?> e : map.entrySet()) {
            Object v = e.getValue();
            if (v == null) out.put(e.getKey(), JSONObject.NULL);
            else if (v instanceof String || v instanceof Number || v instanceof Boolean) {
                out.put(e.getKey(), v);
            } else {
                out.put(e.getKey(), String.valueOf(v));
            }
        }
        return out;
    }
}
