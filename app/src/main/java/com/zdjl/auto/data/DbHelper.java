package com.zdjl.auto.data;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import androidx.annotation.NonNull;

/** SQLite 建表与版本管理。 */
public class DbHelper extends SQLiteOpenHelper {

    private static final String DB_NAME = "zdjl_auto.db";
    private static final int DB_VERSION = 7;

    public static final String TABLE_SCRIPT = "script";
    public static final String TABLE_ACTION = "action";
    public static final String TABLE_EXECUTION_LOG = "execution_log";

    public DbHelper(Context context) {
        super(context, DB_NAME, null, DB_VERSION);
    }

    /**
     * 健壮性加固：统一 DB 打开入口，带损坏自愈。
     * SQLite 文件意外损坏（断电/root 误删/磁盘坏块）时，
     * getWritableDatabase 原本会每次抛 SQLiteException——表现为
     * 「脚本列表永远空白且重启也好不了」。
     * 现在捕获后把坏库（含 journal/wal/shm 附属文件）改名留档
     * （.corrupt-时间戳，供手动抢救），再重新打开即触发 onCreate 重建空库。
     */
    public static SQLiteDatabase open(Context context, boolean writable) {
        DbHelper h = new DbHelper(context);
        try {
            return writable ? h.getWritableDatabase()
                    : h.getReadableDatabase();
        } catch (Throwable corrupted) {
            android.util.Log.e("ZdjlDb", "数据库打开失败，尝试重建（坏库已留档）",
                    corrupted);
            for (String suffix : new String[]{"", "-journal", "-wal", "-shm"}) {
                java.io.File f = context.getDatabasePath(DB_NAME + suffix);
                if (f.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    f.renameTo(new java.io.File(f.getPath()
                            + ".corrupt-" + System.currentTimeMillis()));
                }
            }
            // 同一 helper 实例内部状态可能已被污染，换新实例重开
            DbHelper fresh = new DbHelper(context);
            return writable ? fresh.getWritableDatabase()
                    : fresh.getReadableDatabase();
        }
    }

    @Override
    public void onCreate(@NonNull SQLiteDatabase db) {
        db.execSQL("CREATE TABLE " + TABLE_SCRIPT + " ("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                + "name TEXT NOT NULL,"
                + "description TEXT,"
                + "start_delay INTEGER NOT NULL DEFAULT 0,"
                + "loop INTEGER NOT NULL DEFAULT 0,"
                + "loop_count INTEGER NOT NULL DEFAULT 1,"
                + "created_at INTEGER NOT NULL,"
                + "updated_at INTEGER NOT NULL,"
                + "run_count INTEGER NOT NULL DEFAULT 0,"
                + "listen TEXT,"
                + "tags TEXT,"
                + "sort_index INTEGER NOT NULL DEFAULT 0,"
                + "enabled INTEGER NOT NULL DEFAULT 1"
                + ")");

        db.execSQL("CREATE TABLE " + TABLE_ACTION + " ("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                + "script_id INTEGER NOT NULL,"
                + "sort_order INTEGER NOT NULL,"
                + "type TEXT NOT NULL,"
                + "x1 INTEGER NOT NULL DEFAULT 0,"
                + "y1 INTEGER NOT NULL DEFAULT 0,"
                + "x2 INTEGER NOT NULL DEFAULT 0,"
                + "y2 INTEGER NOT NULL DEFAULT 0,"
                + "duration INTEGER NOT NULL DEFAULT 0,"
                + "text TEXT,"
                + "json TEXT,"
                + "FOREIGN KEY(script_id) REFERENCES " + TABLE_SCRIPT + "(id) ON DELETE CASCADE"
                + ")");

        db.execSQL("CREATE INDEX idx_action_script ON " + TABLE_ACTION + "(script_id, sort_order)");

        db.execSQL("CREATE TABLE " + TABLE_EXECUTION_LOG + " ("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                + "script_id INTEGER,"
                + "script_name TEXT NOT NULL,"
                + "started_at INTEGER NOT NULL,"
                + "duration_ms INTEGER NOT NULL,"
                + "status TEXT NOT NULL,"
                + "actions_total INTEGER NOT NULL DEFAULT 0,"
                + "loop_rounds INTEGER NOT NULL DEFAULT 0"
                + ")");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion < 2) {
            db.execSQL("CREATE TABLE IF NOT EXISTS " + TABLE_EXECUTION_LOG + " ("
                    + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                    + "script_id INTEGER,"
                    + "script_name TEXT NOT NULL,"
                    + "started_at INTEGER NOT NULL,"
                    + "duration_ms INTEGER NOT NULL,"
                    + "status TEXT NOT NULL,"
                    + "actions_total INTEGER NOT NULL DEFAULT 0,"
                    + "loop_rounds INTEGER NOT NULL DEFAULT 0"
                    + ")");
        }
        // v3：action 表补 json 列——此前逐列存储漏掉 text2/matchType/nodeIndex/
        // similarity/pickList 等字段，重开脚本后配置回默认。改存完整 JSON 快照
        if (oldVersion < 3) {
            db.execSQL("ALTER TABLE " + TABLE_ACTION
                    + " ADD COLUMN json TEXT");
        }
        // v4：script 表补 listen 列——脚本级监听钩子（开始/结束/任意节点失败后）
        if (oldVersion < 4) {
            db.execSQL("ALTER TABLE " + TABLE_SCRIPT
                    + " ADD COLUMN listen TEXT");
        }
        // v5：script 表补 enabled 列——TouchTool 风格任务卡上的启用开关
        if (oldVersion < 5) {
            db.execSQL("ALTER TABLE " + TABLE_SCRIPT
                    + " ADD COLUMN enabled INTEGER NOT NULL DEFAULT 1");
        }
        // v6：script 表补 tags 列——任务标签（JSON 数组字符串），照搬 TouchTool
        if (oldVersion < 6) {
            db.execSQL("ALTER TABLE " + TABLE_SCRIPT
                    + " ADD COLUMN tags TEXT");
        }
        // v7：script 表补 sort_index 列——任务列表悬浮窗手动拖动排序
        if (oldVersion < 7) {
            db.execSQL("ALTER TABLE " + TABLE_SCRIPT
                    + " ADD COLUMN sort_index INTEGER NOT NULL DEFAULT 0");
        }
    }

    @Override
    public void onConfigure(SQLiteDatabase db) {
        super.onConfigure(db);
        db.setForeignKeyConstraintsEnabled(true);
    }

    /**
     * 健壮性加固：降级保护。SQLiteOpenHelper 的默认 onDowngrade 直接抛异常
     * ——用户装回旧版 App 打开新库会闪退。这里重建表结构保打开成功
     * （新数据字段旧版读不了属预期，但至少不崩）。
     */
    @Override
    public void onDowngrade(@NonNull SQLiteDatabase db, int oldVersion,
            int newVersion) {
        android.util.Log.w("ZdjlDb",
                "数据库降级 " + oldVersion + " → " + newVersion + "，重建表");
        db.execSQL("DROP TABLE IF EXISTS " + TABLE_ACTION);
        db.execSQL("DROP TABLE IF EXISTS " + TABLE_SCRIPT);
        db.execSQL("DROP TABLE IF EXISTS " + TABLE_EXECUTION_LOG);
        onCreate(db);
    }
}
