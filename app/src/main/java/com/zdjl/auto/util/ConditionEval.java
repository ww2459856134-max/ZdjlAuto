package com.zdjl.auto.util;

/**
 * IF 条件跳转的运算求值（架构 #5 测试补课：从 ScriptEngine 提取的纯函数）。
 *
 * <p>运算符下标与 {@code Action.IF_OPERATORS} 一一对应：
 * 0等于 1不等于 2包含 3大于 4小于 5为空 6不为空。
 * 大小比较按 double 解析，任一侧无法解析为数字返回 false。
 * 无 UI / Context 依赖，可直接 JVM 单测。
 */
public final class ConditionEval {

    private ConditionEval() {
    }

    /** 求值。未知运算符返回 false（与历史行为一致）。 */
    public static boolean eval(String lhs, int op, String rhs) {
        switch (op) {
            case 0: // 等于
                return lhs.equals(rhs);
            case 1: // 不等于
                return !lhs.equals(rhs);
            case 2: // 包含
                return lhs.contains(rhs);
            case 3: // 大于
                return compareNumber(lhs, rhs, 1);
            case 4: // 小于
                return compareNumber(lhs, rhs, -1);
            case 5: // 为空
                return lhs.isEmpty();
            case 6: // 不为空
                return !lhs.isEmpty();
            default:
                return false;
        }
    }

    /** 按 double 比较两字符串：c == expect 时成立；任一无法解析为数字返回 false。 */
    static boolean compareNumber(String lhs, String rhs, int expect) {
        try {
            double a = Double.parseDouble(lhs.trim());
            double b = Double.parseDouble(rhs.trim());
            return Double.compare(a, b) == expect;
        } catch (NumberFormatException e) {
            return false;
        }
    }
}
