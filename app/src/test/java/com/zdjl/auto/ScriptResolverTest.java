package com.zdjl.auto;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.zdjl.auto.data.ScriptResolver;
import com.zdjl.auto.model.Script;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * v2.35.94 外部触发脚本定位规则单测：
 * id 优先 → 全等 → 唯一前缀 → 唯一包含，歧义一律拒绝（宁报错不猜）。
 */
public class ScriptResolverTest {

    private static Script s(long id, String name) {
        Script sc = new Script(name);
        sc.setId(id);
        return sc;
    }

    @Test
    public void idPriority() {
        List<Script> all = Arrays.asList(s(1, "签到"), s(2, "每日签到"));
        ScriptResolver.Result r = ScriptResolver.resolve(all, 2, "签到");
        assertTrue(r.matched());
        assertEquals(2, r.script.getId()); // id 优先于名称歧义
    }

    @Test
    public void exactBeatsFuzzy() {
        List<Script> all = Arrays.asList(s(1, "每日签到1号"), s(2, "签到"));
        ScriptResolver.Result r = ScriptResolver.resolve(all, 0, "签到");
        assertTrue(r.matched());
        assertEquals(2, r.script.getId()); // 全等命中，不再做 contains
    }

    @Test
    public void prefixUnique() {
        List<Script> all = Arrays.asList(s(1, "签到打卡"), s(2, "每日签到"));
        ScriptResolver.Result r = ScriptResolver.resolve(all, 0, "签到打");
        assertTrue(r.matched());
        assertEquals(1, r.script.getId());
    }

    @Test
    public void ambiguousContainsRejected() {
        List<Script> all = Arrays.asList(s(1, "每日签到1号"), s(2, "每日签到2号"));
        // 旧实现传 "1" 会命中「每日签到1号」；新实现 contains 多命中即拒绝
        ScriptResolver.Result r = ScriptResolver.resolve(all, 0, "签到");
        assertFalse(r.matched());
        assertNull(r.script);
        assertTrue(r.reason.contains("多个") || r.reason.contains("歧义")
                || r.reason.contains("匹配"));
    }

    @Test
    public void uniqueContainsAllowed() {
        List<Script> all = Arrays.asList(s(1, "每日签到"), s(2, "数据备份"));
        ScriptResolver.Result r = ScriptResolver.resolve(all, 0, "签到");
        assertTrue(r.matched());
        assertEquals(1, r.script.getId());
    }

    @Test
    public void notFoundAndEmptyInput() {
        List<Script> all = Arrays.asList(s(1, "签到"));
        assertFalse(ScriptResolver.resolve(all, 0, "不存在").matched());
        assertFalse(ScriptResolver.resolve(all, 0, null).matched());
        assertFalse(ScriptResolver.resolve(new ArrayList<Script>(), 0, "签到")
                .matched());
    }
}
