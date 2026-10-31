package com.zdjl.auto.util;

import com.zdjl.auto.model.Action;

/**
 * 文本处理动作（STR_OP）的运算实现（架构 #5：从 ScriptEngine 析出的纯函数）。
 *
 * <p>op 语义：0转数字 1转大写 2转小写 3去空格 4替换(text3="旧=新")
 * 5截取(x1=起始,x2=长度,≤0取到尾) 6按分隔符取第x1段(text3=分隔符,默认逗号)。
 * 未知 op 原样返回；异常一律返回空串。
 * 无 Android 依赖，可直接 JVM 单测。
 */
public final class StrOps {

    private StrOps() {
    }

    /** 对 src 施加 action 指定的文本运算。 */
    public static String apply(Action action, String src) {
        try {
            switch (action.getOp()) {
                case 0: {
                    // 转数字：去掉数字以外的字符，解析失败返回空
                    String cleaned = src.replaceAll("[^0-9.\\-]", "");
                    Double d = tryParse(cleaned);
                    if (d == null) {
                        return "";
                    }
                    return d == Math.floor(d) && Math.abs(d) < 1e15
                            ? String.valueOf((long) (double) d)
                            : String.valueOf(d);
                }
                case 1:
                    return src.toUpperCase();
                case 2:
                    return src.toLowerCase();
                case 3:
                    return src.trim();
                case 4: {
                    String pair = action.getText3() == null ? ""
                            : action.getText3();
                    int eq = pair.indexOf('=');
                    if (eq <= 0) {
                        return src;
                    }
                    return src.replace(pair.substring(0, eq),
                            pair.substring(eq + 1));
                }
                case 5: {
                    int start = Math.max(0, action.getX1());
                    if (start >= src.length()) {
                        return "";
                    }
                    int len = action.getX2();
                    if (len <= 0 || start + len > src.length()) {
                        return src.substring(start);
                    }
                    return src.substring(start, start + len);
                }
                case 6: {
                    String sep = action.getText3() == null
                            || action.getText3().isEmpty() ? ","
                            : action.getText3();
                    String[] parts = src.split(
                            java.util.regex.Pattern.quote(sep));
                    int idx = action.getX1();
                    if (idx < 0 || idx >= parts.length) {
                        return "";
                    }
                    return parts[idx].trim();
                }
                default:
                    return src;
            }
        } catch (Exception e) {
            return "";
        }
    }

    private static Double tryParse(String s) {
        try {
            return Double.parseDouble(s);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
