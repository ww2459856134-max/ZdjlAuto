package com.zdjl.auto.util;

/**
 * JSON 路径取值（架构 #5 测试补课：从 ScriptEngine 析出的纯函数）。
 *
 * <p>路径语法：{@code a.b.c} 取对象字段，{@code [0]} 取数组下标，
 * 可混用如 {@code list[2].name}；路径以 {@code [} 开头表示根为数组。
 * 取不到 / JSON 非法 / 类型不支持一律返回 {@code ""}（不抛异常）。
 * 无 Android 依赖（org.json 在 JVM 测试中为真实实现），可直接单测。
 */
public final class JsonPath {

    private JsonPath() {
    }

    /** 按 {@code a.b[0].c} 语法取值；任何失败返回空串。 */
    public static String get(String json, String path) {
        try {
            Object cur;
            String p = path == null ? "" : path.trim();
            if (p.startsWith("[")) {
                cur = new org.json.JSONArray(json);
            } else {
                cur = new org.json.JSONObject(json);
            }
            java.util.regex.Matcher m = java.util.regex.Pattern
                    .compile("([^.\\[\\]]+)|\\[(\\d+)\\]")
                    .matcher(p);
            while (m.find()) {
                String key = m.group(1);
                if (cur instanceof org.json.JSONObject) {
                    cur = ((org.json.JSONObject) cur).opt(key);
                } else if (cur instanceof org.json.JSONArray && key == null) {
                    cur = ((org.json.JSONArray) cur)
                            .opt(Integer.parseInt(m.group(2)));
                } else if (cur instanceof org.json.JSONArray) {
                    // 对象路径出现在数组上：不支持
                    return "";
                } else {
                    return "";
                }
                if (cur == null) {
                    return "";
                }
            }
            return cur instanceof String ? (String) cur : cur.toString();
        } catch (Exception e) {
            return "";
        }
    }
}
