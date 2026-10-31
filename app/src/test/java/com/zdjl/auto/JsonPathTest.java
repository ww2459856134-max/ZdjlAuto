package com.zdjl.auto;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.zdjl.auto.util.JsonPath;

import org.junit.Test;

/** JSON 路径取值单测（架构 #5 测试补课）。 */
public class JsonPathTest {

    private static final String OBJ =
            "{\"name\":\"zdjl\",\"ver\":2,\"nested\":{\"a\":{\"b\":\"deep\"}}}";
    private static final String ARR =
            "[{\"id\":1},{\"id\":2}]";

    @Test
    public void objectFields() {
        assertEquals("zdjl", JsonPath.get(OBJ, "name"));
        assertEquals("2", JsonPath.get(OBJ, "ver"));
        assertEquals("deep", JsonPath.get(OBJ, "nested.a.b"));
    }

    @Test
    public void arrayIndex() {
        assertEquals("{\"id\":1}", JsonPath.get(ARR, "[0]"));
        assertEquals("{\"id\":2}", JsonPath.get(ARR, "[1]"));
        assertEquals("2", JsonPath.get(ARR, "[1].id"));
        // 混合路径
        assertEquals("deep", JsonPath.get(
                "{\"list\":[{\"x\":\"deep\"}]}", "list[0].x"));
    }

    @Test
    public void missingAndInvalid() {
        assertEquals("", JsonPath.get(OBJ, "nope"));
        assertEquals("", JsonPath.get(OBJ, "nested.a.zzz"));
        assertEquals("", JsonPath.get(ARR, "[5]"));
        assertEquals("", JsonPath.get(ARR, "name")); // 数组上取对象字段
        assertEquals("", JsonPath.get("not-json", "a"));
        // 空路径 = 未走任何 token，历史行为是返回整个 JSON 串（键序不定）
        String whole = JsonPath.get(OBJ, null);
        assertTrue(whole.contains("\"zdjl\"") && whole.contains("nested"));
        assertEquals("", JsonPath.get(null, "a"));
    }

    @Test
    public void typeCoercion() {
        // 数字/布尔/对象 toString
        assertEquals("true", JsonPath.get("{\"ok\":true}", "ok"));
        assertEquals("1.5", JsonPath.get("{\"f\":1.5}", "f"));
        assertEquals("{\"a\":1}", JsonPath.get("{\"o\":{\"a\":1}}", "o")
                .replaceAll("\\s", ""));
        // 对象/数组也转字符串返回
        assertTrue(JsonPath.get(OBJ, "nested").contains("\"b\""));
    }

    @Test
    public void pathTolerance() {
        // 前后空格容忍
        assertEquals("zdjl", JsonPath.get(OBJ, " name "));
        // 越界负数路径不匹配 token → 返回 ""
        assertEquals("", JsonPath.get(ARR, "[-1]"));
    }
}
