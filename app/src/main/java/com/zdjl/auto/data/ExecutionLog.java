package com.zdjl.auto.data;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import java.util.ArrayList;
import java.util.List;

/** 一次脚本执行的记录。 */
public class ExecutionLog {

    public static final String STATUS_COMPLETED = "completed";
    public static final String STATUS_STOPPED = "stopped";
    public static final String STATUS_FAILED = "failed";

    public long id;
    public long scriptId;
    public String scriptName;
    public long startedAt;
    public long durationMs;
    public String status;
    public int actionsTotal;
    public int loopRounds;

    public boolean isCompleted() {
        return STATUS_COMPLETED.equals(status);
    }

    /** 悬浮面板用的状态符号。 */
    public String statusMark() {
        switch (status) {
            case STATUS_COMPLETED:
                return "✓";
            case STATUS_STOPPED:
                return "■";
            default:
                return "✕";
        }
    }

    /** ---------------------------------------------------------------- 仓库 */

    public static class Repository {

        private final DbHelper helper;

        private static volatile Repository instance;

        public static Repository get(Context context) {
            if (instance == null) {
                synchronized (Repository.class) {
                    if (instance == null) {
                        instance = new Repository(context.getApplicationContext());
                    }
                }
            }
            return instance;
        }

        private Repository(Context context) {
            this.helper = new DbHelper(context);
        }

        public void insert(ExecutionLog log) {
            SQLiteDatabase db = helper.getWritableDatabase();
            ContentValues v = new ContentValues();
            v.put("script_id", log.scriptId);
            v.put("script_name", log.scriptName);
            v.put("started_at", log.startedAt);
            v.put("duration_ms", log.durationMs);
            v.put("status", log.status);
            v.put("actions_total", log.actionsTotal);
            v.put("loop_rounds", log.loopRounds);
            db.insert(DbHelper.TABLE_EXECUTION_LOG, null, v);
            trim(db);
        }

        /** 只保留最近 limit 条，防止表无限膨胀。 */
        private void trim(SQLiteDatabase db) {
            db.execSQL("DELETE FROM " + DbHelper.TABLE_EXECUTION_LOG
                    + " WHERE id NOT IN (SELECT id FROM "
                    + DbHelper.TABLE_EXECUTION_LOG + " ORDER BY id DESC LIMIT 100)");
        }

        public List<ExecutionLog> getRecent(int limit) {
            SQLiteDatabase db = helper.getReadableDatabase();
            List<ExecutionLog> logs = new ArrayList<>();
            Cursor c = db.rawQuery("SELECT * FROM " + DbHelper.TABLE_EXECUTION_LOG
                    + " ORDER BY id DESC LIMIT " + Math.max(1, limit), null);
            try {
                while (c.moveToNext()) {
                    ExecutionLog log = new ExecutionLog();
                    log.id = c.getLong(c.getColumnIndexOrThrow("id"));
                    log.scriptId = c.getLong(c.getColumnIndexOrThrow("script_id"));
                    log.scriptName = c.getString(c.getColumnIndexOrThrow("script_name"));
                    log.startedAt = c.getLong(c.getColumnIndexOrThrow("started_at"));
                    log.durationMs = c.getLong(c.getColumnIndexOrThrow("duration_ms"));
                    log.status = c.getString(c.getColumnIndexOrThrow("status"));
                    log.actionsTotal = c.getInt(c.getColumnIndexOrThrow("actions_total"));
                    log.loopRounds = c.getInt(c.getColumnIndexOrThrow("loop_rounds"));
                    logs.add(log);
                }
            } finally {
                c.close();
            }
            return logs;
        }

        public void clear() {
            helper.getWritableDatabase()
                    .delete(DbHelper.TABLE_EXECUTION_LOG, null, null);
        }
    }
}
