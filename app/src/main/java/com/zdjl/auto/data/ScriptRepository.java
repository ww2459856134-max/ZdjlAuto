package com.zdjl.auto.data;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import com.zdjl.auto.model.Action;
import com.zdjl.auto.util.Prefs;
import com.zdjl.auto.model.Script;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * 脚本仓库：负责 {@link Script} 与 {@link Action} 的持久化。
 *
 * <p>所有方法都是同步阻塞的，调用方需自行放在后台线程（本工程统一由
 * {@link com.zdjl.auto.util.TaskRunner} 调度）。
 */
public class ScriptRepository {

    private final DbHelper helper;
    private final Context context;

    private static volatile ScriptRepository instance;

    public static ScriptRepository get(Context context) {
        if (instance == null) {
            synchronized (ScriptRepository.class) {
                if (instance == null) {
                    instance = new ScriptRepository(context.getApplicationContext());
                }
            }
        }
        return instance;
    }

    private ScriptRepository(Context context) {
        this.context = context.getApplicationContext();
        this.helper = new DbHelper(context);
    }

    // ------------------------------------------------------------ 查询

    /** 取出全部脚本（含动作）：手动排序优先，未排序的按更新时间倒序兜底。 */
    public List<Script> getAllScripts() {
        SQLiteDatabase db = DbHelper.open(context, false);
        List<Script> scripts = new ArrayList<>();
        Cursor c = db.query(DbHelper.TABLE_SCRIPT, null, null, null, null, null,
                "(sort_index <= 0) ASC, sort_index ASC, updated_at DESC");
        try {
            while (c.moveToNext()) {
                scripts.add(readScript(c));
            }
        } finally {
            c.close();
        }
        // v2.35.84 批量挂动作，替代原先逐个查询的 N+1
        attachActions(scripts, actionsGroupedByScript());
        return scripts;
    }

    /** 按 id 取单个脚本（含动作），不存在时返回 null。 */
    public Script getScript(long id) {
        SQLiteDatabase db = DbHelper.open(context, false);
        Cursor c = db.query(DbHelper.TABLE_SCRIPT, null, "id = ?",
                new String[]{String.valueOf(id)}, null, null, null);
        try {
            if (c.moveToFirst()) {
                Script s = readScript(c);
                s.setActions(getActionsOf(id));
                return s;
            }
        } finally {
            c.close();
        }
        return null;
    }

    /** 按关键词搜索脚本名与描述。 */
    public List<Script> searchScripts(String keyword) {
        if (keyword == null || keyword.trim().isEmpty()) {
            return getAllScripts();
        }
        SQLiteDatabase db = DbHelper.open(context, false);
        String like = "%" + keyword.trim() + "%";
        List<Script> scripts = new ArrayList<>();
        Cursor c = db.query(DbHelper.TABLE_SCRIPT, null,
                "name LIKE ? OR description LIKE ?", new String[]{like, like},
                null, null, "(sort_index <= 0) ASC, sort_index ASC, updated_at DESC");
        try {
            while (c.moveToNext()) {
                scripts.add(readScript(c));
            }
        } finally {
            c.close();
        }
        // v2.35.84 批量挂动作，替代原先逐个查询的 N+1
        attachActions(scripts, actionsGroupedByScript());
        return scripts;
    }

    public List<Action> getActionsOf(long scriptId) {
        SQLiteDatabase db = DbHelper.open(context, false);
        List<Action> actions = new ArrayList<>();
        Cursor c = db.query(DbHelper.TABLE_ACTION, null, "script_id = ?",
                new String[]{String.valueOf(scriptId)}, null, null, "sort_order ASC");
        try {
            while (c.moveToNext()) {
                Action a = readAction(c);
                if (a != null) {
                    actions.add(a);
                }
            }
        } finally {
            c.close();
        }
        return actions;
    }

    /** 从游标解析单个动作：JSON 快照优先，旧数据回退逐列读取。 */
    private static Action readAction(Cursor c) {
        // 优先用完整 JSON 快照恢复（v2.7.2 起）——旧版逐列存储漏掉
        // text2/matchType/nodeIndex/similarity/pickList 等字段
        int jsonIdx = c.getColumnIndex("json");
        if (jsonIdx >= 0 && !c.isNull(jsonIdx)) {
            String js = c.getString(jsonIdx);
            if (js != null && !js.isEmpty()) {
                try {
                    Action a = Action.fromJson(new JSONObject(js));
                    a.setId(c.getLong(c.getColumnIndexOrThrow("id")));
                    a.setScriptId(c.getLong(
                            c.getColumnIndexOrThrow("script_id")));
                    a.setOrder(c.getInt(
                            c.getColumnIndexOrThrow("sort_order")));
                    return a;
                } catch (JSONException ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "ScriptRepository JSONException: " + ignored);  // 落到下面的逐列回退
        }
            }
        }
        // 旧数据回退：只有基础列
        Action a = new Action();
        a.setId(c.getLong(c.getColumnIndexOrThrow("id")));
        a.setScriptId(c.getLong(c.getColumnIndexOrThrow("script_id")));
        a.setOrder(c.getInt(c.getColumnIndexOrThrow("sort_order")));
        a.setType(Action.ActionType.fromName(
                c.getString(c.getColumnIndexOrThrow("type"))));
        a.setX1(c.getInt(c.getColumnIndexOrThrow("x1")));
        a.setY1(c.getInt(c.getColumnIndexOrThrow("y1")));
        a.setX2(c.getInt(c.getColumnIndexOrThrow("x2")));
        a.setY2(c.getInt(c.getColumnIndexOrThrow("y2")));
        a.setDuration(c.getLong(c.getColumnIndexOrThrow("duration")));
        int textIdx = c.getColumnIndexOrThrow("text");
        a.setText(c.isNull(textIdx) ? null : c.getString(textIdx));
        return a;
    }

    /**
     * v2.35.84 一次性读出全部动作并按 script_id 归组。
     * 此前 getAllScripts()/searchScripts() 对每个脚本各查一次动作表（N+1）：
     * 30 个脚本就是 31 次查询 + 31 次游标开关，列表页首屏开销主要来自这里。
     */
    private java.util.Map<Long, List<Action>> actionsGroupedByScript() {
        SQLiteDatabase db = DbHelper.open(context, false);
        java.util.Map<Long, List<Action>> map = new java.util.HashMap<>();
        Cursor c = null;
        try {
            c = db.query(DbHelper.TABLE_ACTION, null, null, null, null, null,
                    "script_id ASC, sort_order ASC");
            while (c.moveToNext()) {
                Action a = readAction(c);
                if (a == null) {
                    continue;
                }
                long sid = c.getLong(c.getColumnIndexOrThrow("script_id"));
                List<Action> list = map.get(sid);
                if (list == null) {
                    list = new ArrayList<>();
                    map.put(sid, list);
                }
                list.add(a);
            }
        } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "ScriptRepository Exception: " + ignored);
        } finally {
            if (c != null) {
                c.close();
            }
        }
        return map;
    }

    /** 给一批脚本批量挂上动作（无动作的脚本挂空列表）。 */
    private static void attachActions(List<Script> scripts,
            java.util.Map<Long, List<Action>> grouped) {
        for (Script s : scripts) {
            List<Action> acts = grouped.get(s.getId());
            s.setActions(acts == null ? new ArrayList<>() : acts);
        }
    }

    // ------------------------------------------------------------ 写入

    /**
     * 保存脚本。id 为 0 表示新建，否则整体覆盖（先删动作再重新写入，保证顺序一致）。
     *
     * @return 脚本 id
     */
    public long save(Script script) {
        SQLiteDatabase db = DbHelper.open(context, true);
        db.beginTransaction();
        try {
            ContentValues v = new ContentValues();
            v.put("name", script.getName());
            v.put("description", script.getDescription());
            v.put("start_delay", script.getStartDelay());
            v.put("loop", script.isLoop() ? 1 : 0);
            v.put("loop_count", script.getLoopCount());
            v.put("updated_at", System.currentTimeMillis());
            v.put("run_count", script.getRunCount());
            // v2.37.30 脚本级监听钩子
            v.put("listen", script.getListen());
            // v2.37.79 任务标签（JSON 数组字符串）
            v.put("tags", tagsToJson(script.getTags()));
            // v2.37.32 启用开关（v5 新增列）
            v.put("enabled", script.isEnabled() ? 1 : 0);

            long id = script.getId();
            if (id > 0) {
                db.update(DbHelper.TABLE_SCRIPT, v, "id = ?",
                        new String[]{String.valueOf(id)});
                db.delete(DbHelper.TABLE_ACTION, "script_id = ?",
                        new String[]{String.valueOf(id)});
            } else {
                v.put("created_at", script.getCreatedAt());
                // v2.37.94 新脚本追加到手动排序末尾
                Cursor mc = db.rawQuery(
                        "SELECT COALESCE(MAX(sort_index), 0) FROM "
                                + DbHelper.TABLE_SCRIPT, null);
                int maxSort = 0;
                if (mc.moveToFirst()) {
                    maxSort = mc.getInt(0);
                }
                mc.close();
                v.put("sort_index", maxSort + 1);
                id = db.insert(DbHelper.TABLE_SCRIPT, null, v);
                script.setId(id);
            }

            int order = 0;
            for (Action a : script.getActions()) {
                ContentValues av = new ContentValues();
                av.put("script_id", id);
                av.put("sort_order", order++);
                av.put("type", a.getType().name());
                av.put("x1", a.getX1());
                av.put("y1", a.getY1());
                av.put("x2", a.getX2());
                av.put("y2", a.getY2());
                av.put("duration", a.getDuration());
                av.put("text", a.getText());
                // 完整 JSON 快照：动作全部字段（含相似度/多目标策略/pickList 等）
                // 统一从这里恢复，逐列只兜底旧数据
                try {
                    av.put("json", a.toJson().toString());
                } catch (JSONException e) {
                    av.put("json", (String) null);
                }
                db.insert(DbHelper.TABLE_ACTION, null, av);
            }

            db.setTransactionSuccessful();
            return id;
        } finally {
            db.endTransaction();
        }
    }

    /** 删除脚本及其全部动作，返回是否删除成功。 */
    public boolean delete(long scriptId) {
        SQLiteDatabase db = DbHelper.open(context, true);
        return db.delete(DbHelper.TABLE_SCRIPT, "id = ?",
                new String[]{String.valueOf(scriptId)}) > 0;
    }

    /** 复制一个脚本，名字追加"(副本)"。 */
    public long duplicate(long scriptId) {
        Script src = getScript(scriptId);
        if (src == null) {
            return -1;
        }
        Script copy = new Script(src.getName() + "(副本)");
        copy.setDescription(src.getDescription());
        copy.setStartDelay(src.getStartDelay());
        copy.setLoop(src.isLoop());
        copy.setLoopCount(src.getLoopCount());
        List<Action> actions = new ArrayList<>();
        for (Action a : src.getActions()) {
            actions.add(a.copy());
        }
        copy.setActions(actions);
        return save(copy);
    }

    /** 运行次数 +1。 */
    public void incrementRunCount(long scriptId) {
        SQLiteDatabase db = DbHelper.open(context, true);
        db.execSQL("UPDATE " + DbHelper.TABLE_SCRIPT
                + " SET run_count = run_count + 1 WHERE id = ?",
                new Object[]{scriptId});
        // v2.24.91 主页统计：今日运行次数 + 最近运行时间。
        // v2.35.84 原先这里调用 getScript(id)，会把该脚本的全部动作 JSON
        // 也反序列化一遍——而本方法在 startInternal 里同步执行（主线程），
        // 200 节点的脚本每次启动都白白解析一次。统计只需要脚本名。
        String sname = queryScriptName(db, scriptId);
        try {
            android.content.SharedPreferences p = Prefs.of(context, Prefs.HOME_STATS);
            String today = new java.text.SimpleDateFormat("yyyy-MM-dd",
                    java.util.Locale.US)
                    .format(new java.util.Date());
            boolean dayChanged = !today.equals(p.getString("today", ""));
            int todayCount = dayChanged ? 0 : p.getInt("todayCount", 0);
            p.edit()
                    .putString("today", today)
                    .putInt("todayCount", todayCount + 1)
                    .putLong("lastRunAt", System.currentTimeMillis())
                    .putString("lastRunName", sname)
                    .apply();
        } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "ScriptRepository Exception: " + ignored);
        }
    }

    /** 只投影 name 一列，避免连带读取并反序列化全部动作。 */
    private static String queryScriptName(SQLiteDatabase db, long id) {
        Cursor c = null;
        try {
            c = db.query(DbHelper.TABLE_SCRIPT, new String[]{"name"}, "id = ?",
                    new String[]{String.valueOf(id)}, null, null, null);
            if (c.moveToFirst()) {
                String n = c.getString(0);
                return n == null ? "" : n;
            }
        } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "ScriptRepository Exception: " + ignored);
        } finally {
            if (c != null) {
                c.close();
            }
        }
        return "";
    }

    // ------------------------------------------------------------ 工具

    private Script readScript(Cursor c) {
        Script s = new Script();
        s.setId(c.getLong(c.getColumnIndexOrThrow("id")));
        s.setName(c.getString(c.getColumnIndexOrThrow("name")));
        int descIdx = c.getColumnIndexOrThrow("description");
        s.setDescription(c.isNull(descIdx) ? "" : c.getString(descIdx));
        s.setStartDelay(c.getLong(c.getColumnIndexOrThrow("start_delay")));
        s.setLoop(c.getInt(c.getColumnIndexOrThrow("loop")) == 1);
        s.setLoopCount(c.getInt(c.getColumnIndexOrThrow("loop_count")));
        s.setCreatedAt(c.getLong(c.getColumnIndexOrThrow("created_at")));
        s.setUpdatedAt(c.getLong(c.getColumnIndexOrThrow("updated_at")));
        s.setRunCount(c.getInt(c.getColumnIndexOrThrow("run_count")));
        // v2.37.30 脚本级监听钩子（v4 新增列，旧库列不存在时安全跳过）
        int listenIdx = c.getColumnIndex("listen");
        if (listenIdx >= 0 && !c.isNull(listenIdx)) {
            s.setListen(c.getString(listenIdx));
        }
        // v2.37.32 启用开关（v5 新增列，旧库缺列时默认 true）
        int enabledIdx = c.getColumnIndex("enabled");
        if (enabledIdx >= 0 && !c.isNull(enabledIdx)) {
            s.setEnabled(c.getInt(enabledIdx) == 1);
        }
        // v2.37.79 任务标签（v6 新增列，旧库缺列时安全跳过）
        int tagsIdx = c.getColumnIndex("tags");
        if (tagsIdx >= 0 && !c.isNull(tagsIdx)) {
            s.setTags(tagsFromJson(c.getString(tagsIdx)));
        }
        // v2.37.94 手动排序序号（v7 新增列，旧库缺列时安全跳过）
        int sortIdx = c.getColumnIndex("sort_index");
        if (sortIdx >= 0 && !c.isNull(sortIdx)) {
            s.setSortIndex(c.getInt(sortIdx));
        }
        return s;
    }

    // ---------------- v2.37.94 任务列表手动排序 ----------------

    /** 按传入顺序批量持久化 sort_index（1..n），事务保证一致性。 */
    public void updateSortIndexes(List<Script> ordered) {
        SQLiteDatabase db = DbHelper.open(context, true);
        db.beginTransaction();
        try {
            android.content.ContentValues cv = new android.content.ContentValues();
            for (int i = 0; i < ordered.size(); i++) {
                Script s = ordered.get(i);
                cv.clear();
                cv.put("sort_index", i + 1);
                db.update(DbHelper.TABLE_SCRIPT, cv, "id = ?",
                        new String[]{String.valueOf(s.getId())});
                s.setSortIndex(i + 1);
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    // ---------------- v2.37.79 任务标签 ----------------

    /** 标签列表 → JSON 数组字符串。 */
    private static String tagsToJson(List<String> tags) {
        if (tags == null || tags.isEmpty()) {
            return null;
        }
        try {
            org.json.JSONArray a = new org.json.JSONArray();
            for (String t : tags) {
                a.put(t);
            }
            return a.toString();
        } catch (Exception e) {
            return null;
        }
    }

    /** JSON 数组字符串 → 标签列表。 */
    private static List<String> tagsFromJson(String json) {
        List<String> out = new ArrayList<>();
        if (json == null || json.isEmpty()) {
            return out;
        }
        try {
            org.json.JSONArray a = new org.json.JSONArray(json);
            for (int i = 0; i < a.length(); i++) {
                String t = a.optString(i, null);
                if (t != null && !t.isEmpty()) {
                    out.add(t);
                }
            }
        } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "ScriptRepository tags JSONException: " + ignored);
        }
        return out;
    }

    /** 全部标签名（按出现顺序去重）。 */
    public List<String> getAllTags() {
        List<String> out = new ArrayList<>();
        SQLiteDatabase db = DbHelper.open(context, false);
        Cursor c = db.query(DbHelper.TABLE_SCRIPT, new String[]{"tags"},
                null, null, null, null, null);
        try {
            while (c.moveToNext()) {
                int idx = c.getColumnIndex("tags");
                if (idx < 0 || c.isNull(idx)) {
                    continue;
                }
                for (String t : tagsFromJson(c.getString(idx))) {
                    if (!out.contains(t)) {
                        out.add(t);
                    }
                }
            }
        } finally {
            c.close();
        }
        return out;
    }

    /** 删除标签：从所有任务上移除该标签（标签本身只存在任务里，无需单独表）。 */
    public void deleteTagEverywhere(String tag) {
        SQLiteDatabase db = DbHelper.open(context, true);
        db.beginTransaction();
        try {
            Cursor c = db.query(DbHelper.TABLE_SCRIPT,
                    new String[]{"id", "tags"}, null, null, null, null, null);
            java.util.List<long[]> touched = new ArrayList<>();
            java.util.List<String> newJson = new ArrayList<>();
            try {
                while (c.moveToNext()) {
                    int idx = c.getColumnIndex("tags");
                    if (idx < 0 || c.isNull(idx)) {
                        continue;
                    }
                    List<String> tags = tagsFromJson(c.getString(idx));
                    if (tags.remove(tag)) {
                        touched.add(new long[]{c.getLong(0)});
                        newJson.add(tagsToJson(tags));
                    }
                }
            } finally {
                c.close();
            }
            for (int i = 0; i < touched.size(); i++) {
                ContentValues v = new ContentValues();
                v.put("tags", newJson.get(i));
                db.update(DbHelper.TABLE_SCRIPT, v, "id = ?",
                        new String[]{String.valueOf(touched.get(i)[0])});
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }
}
