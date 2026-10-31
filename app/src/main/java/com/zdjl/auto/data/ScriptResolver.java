package com.zdjl.auto.data;

import com.zdjl.auto.model.Script;

import java.util.ArrayList;
import java.util.List;

/**
 * v2.35.84 外部调用（HTTP / 广播 / scheme / 快捷方式）定位脚本的统一入口。
 *
 * <p>旧实现在四个地方各自手写 {@code script.getName().contains(want)}：
 * 传 "1" 会命中「每日签到1号」，而用户真正想跑的「签到」压根没启动；
 * 更糟的是这类调用通常来自 Tasker/局域网，用户看不到匹配到了谁。
 *
 * <p>这里改成「确定性优先 + 兜底必须唯一」：
 * <ol>
 *   <li>{@code id > 0}：精确命中，最高优先级；</li>
 *   <li>名称全等 {@code equals}；</li>
 *   <li>名称前缀 {@code startsWith}；</li>
 *   <li>才轮到 {@code contains}，且<b>必须唯一命中</b>；多个候选一律视为歧义拒绝。</li>
 * </ol>
 * 歧义宁报错也不猜——外部触发跑错脚本的代价远高于多敲几个字。
 */
public final class ScriptResolver {

    private ScriptResolver() {
    }

    /** 解析结果。{@code script == null} 时看 {@link #reason} 了解原因。 */
    public static final class Result {
        public final Script script;
        public final String reason;

        Result(Script script, String reason) {
            this.script = script;
            this.reason = reason;
        }

        public boolean matched() {
            return script != null;
        }
    }

    private static final Result OK_EMPTY = new Result(null, "未指定 name 或 id");

    /** 便捷入口：自行拉取脚本列表（单次查询）。 */
    public static Result resolve(android.content.Context ctx, long id,
            String name) {
        if (ctx == null) {
            return new Result(null, "上下文为空");
        }
        return resolve(ScriptRepository.get(ctx).getAllScripts(), id, name);
    }

    /**
     * @param all 已加载动作的脚本列表（复用同一份，避免每条 want 都查一次库）
     * @param id  &gt;0 时优先精确匹配
     * @param name 名称（可为 null，需已自行 URL 解码）
     */
    public static Result resolve(List<Script> all, long id, String name) {
        if (all == null || all.isEmpty()) {
            return new Result(null, "还没有任何脚本");
        }
        if (id > 0) {
            for (Script s : all) {
                if (s.getId() == id) {
                    return new Result(s, null);
                }
            }
            return new Result(null, "id=" + id + " 不存在");
        }
        String want = name == null ? "" : name.trim();
        if (want.isEmpty()) {
            return OK_EMPTY;
        }
        // 1) 全等
        for (Script s : all) {
            if (want.equals(s.getName())) {
                return new Result(s, null);
            }
        }
        // 2) 前缀
        List<Script> prefixed = new ArrayList<>();
        for (Script s : all) {
            String n = s.getName();
            if (n != null && n.startsWith(want)) {
                prefixed.add(s);
            }
        }
        if (prefixed.size() == 1) {
            return new Result(prefixed.get(0), null);
        }
        if (prefixed.size() > 1) {
            return ambiguous("前缀", prefixed, want);
        }
        // 3) 包含（兼容旧行为，但必须唯一）
        List<Script> hit = new ArrayList<>();
        for (Script s : all) {
            String n = s.getName();
            if (n != null && n.contains(want)) {
                hit.add(s);
            }
        }
        if (hit.size() == 1) {
            return new Result(hit.get(0), null);
        }
        if (hit.size() > 1) {
            return ambiguous("包含", hit, want);
        }
        return new Result(null, "未找到脚本：" + want);
    }

    private static Result ambiguous(String how, List<Script> cands,
            String want) {
        StringBuilder sb = new StringBuilder();
        int limit = Math.min(cands.size(), 6);
        for (int i = 0; i < limit; i++) {
            if (i > 0) {
                sb.append("、");
            }
            sb.append(cands.get(i).getName());
        }
        if (cands.size() > limit) {
            sb.append(" 等 ").append(cands.size()).append(" 个");
        }
        return new Result(null, "「" + want + "」" + how + "匹配到多个脚本（"
                + sb + "），请改用完整名称或 id");
    }
}
