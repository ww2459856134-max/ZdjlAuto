package com.zdjl.auto.model;

import java.util.ArrayList;
import java.util.List;

/** 一个脚本：由若干有序 {@link Action} 组成。 */
public class Script {

    private long id;
    private String name = "未命名脚本";
    private String description = "";
    /** 脚本运行前的起始等待，毫秒。 */
    private long startDelay;
    /** 是否循环执行。 */
    private boolean loop;
    /** 循环次数，仅在 loop 为 true 且大于 0 时生效；0 表示无限循环。 */
    private int loopCount;
    private long createdAt;
    private long updatedAt;
    /** 运行次数统计。 */
    private int runCount;

    private List<Action> actions = new ArrayList<>();

    public Script() {
        long now = System.currentTimeMillis();
        this.createdAt = now;
        this.updatedAt = now;
    }

    public Script(String name) {
        this();
        this.name = name;
    }

    /** 脚本总动作数（不含注释与已禁用的节点）。 */
    public int getExecutableCount() {
        int n = 0;
        for (Action a : actions) {
            if (a.isEnabled() && a.getType() != Action.ActionType.COMMENT) {
                n++;
            }
        }
        return n;
    }

    /** 供列表等静态场景直接调用。 */
    public static String formatDurationStatic(long millis) {
        return Action.formatDuration(millis);
    }

    /** 估算总时长，仅累加可预期的等待与滑动，点击按 200ms 估算。 */
    public long estimateDuration() {
        long total = startDelay;
        for (Action a : actions) {
            if (!a.isEnabled()) {
                continue;
            }
            switch (a.getType()) {
                case WAIT:
                    total += a.getDuration();
                    break;
                case SWIPE:
                case LONG_CLICK:
                    total += a.getDuration();
                    break;
                case COMMENT:
                    break;
                default:
                    total += 200;
                    break;
            }
        }
        if (loop && loopCount > 0) {
            total *= loopCount;
        }
        return total;
    }

    public long getId() {
        return id;
    }

    public void setId(long id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public long getStartDelay() {
        return startDelay;
    }

    public void setStartDelay(long startDelay) {
        this.startDelay = startDelay;
    }

    /** v2.37.32 任务启用开关（TouchTool 风格任务卡）：false 时引擎拒绝执行。 */
    private boolean enabled = true;

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public boolean isLoop() {
        return loop;
    }

    public void setLoop(boolean loop) {
        this.loop = loop;
    }

    public int getLoopCount() {
        return loopCount;
    }

    public void setLoopCount(int loopCount) {
        this.loopCount = loopCount;
    }

    public long getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(long createdAt) {
        this.createdAt = createdAt;
    }

    public long getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(long updatedAt) {
        this.updatedAt = updatedAt;
    }

    public int getRunCount() {
        return runCount;
    }

    public void setRunCount(int runCount) {
        this.runCount = runCount;
    }

    public List<Action> getActions() {
        return actions;
    }

    public void setActions(List<Action> actions) {
        this.actions = actions == null ? new ArrayList<Action>() : actions;
    }

    // ---------------- v2.37.79 任务标签（照搬 TouchTool） ----------------

    /** 标签名列表（空 = 未分类）。 */
    private List<String> tags = new ArrayList<>();

    // ---------------- v2.37.94 手动排序（任务列表悬浮窗拖动） ----------------

    /** 排序序号（>0 = 用户手动排过；0 = 未排序，按更新时间兜底）。 */
    private int sortIndex;

    public int getSortIndex() {
        return sortIndex;
    }

    public void setSortIndex(int sortIndex) {
        this.sortIndex = sortIndex;
    }

    public List<String> getTags() {
        return tags;
    }

    public void setTags(List<String> tags) {
        this.tags = tags == null ? new ArrayList<>() : tags;
    }

    /** 是否属于指定标签（"未分类"= 无任何标签）。 */
    public boolean inTag(String tag) {
        if ("未分类".equals(tag)) {
            return tags.isEmpty();
        }
        return tags.contains(tag);
    }

    public boolean addTag(String tag) {
        if (tag != null && !tag.trim().isEmpty() && !tags.contains(tag)) {
            tags.add(tag.trim());
            return true;
        }
        return false;
    }

    public boolean removeTag(String tag) {
        return tags.remove(tag);
    }

    // ---------------- v2.37.30 脚本级监听钩子 ----------------

    /**
     * 脚本级钩子，JSON 字符串（键 "s"=开始 / "e"=结束 / "f"=任意节点失败后，
     * 值为完整 Action JSON）。与节点级监听动作（Action.listen）互相独立。
     */
    private String listen;

    public String getListen() {
        return listen;
    }

    public void setListen(String listen) {
        this.listen = (listen == null || listen.isEmpty()) ? null : listen;
    }

    /** 读取脚本级钩子（未设置返回 null）。 */
    public Action scriptHook(String key) {
        if (listen == null || key == null || key.isEmpty()) {
            return null;
        }
        try {
            org.json.JSONObject o = new org.json.JSONObject(listen);
            org.json.JSONObject h = o.optJSONObject(key);
            return h == null ? null : Action.fromJson(h);
        } catch (Exception e) {
            return null;
        }
    }

    /** 设置/清除脚本级钩子（hook 为 null 清除）。 */
    public void setScriptHook(String key, Action hook) {
        try {
            org.json.JSONObject o = listen == null
                    ? new org.json.JSONObject()
                    : new org.json.JSONObject(listen);
            if (hook == null) {
                o.remove(key);
            } else {
                o.put(key, hook.toJson());
            }
            setListen(o.length() == 0 ? null : o.toString());
        } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "Script Exception: " + ignored);
        }
    }
}
