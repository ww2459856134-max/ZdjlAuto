package com.zdjl.auto.util;

import java.text.ParsePosition;

/**
 * 公式求值（架构 #5：从 ScriptEngine 析出的纯函数）。
 *
 * <p>语法：四则与取模（加减乘除、取模、括号）、一元正负、函数 abs/floor/ceil/round/
 * sqrt/random(a,b)/max/min、比较运算 >= <= == != > <（返回 true/false）、
 * {@code &} 字符串拼接（空段保留原文）。非法公式返回空串，不抛异常。
 * 无 Android 依赖，可直接 JVM 单测。
 */
public final class FormulaEval {

    private FormulaEval() {
    }

    /** 尝试解析数字，失败返回 null。 */
    private static Double tryParse(String s) {
        try {
            return Double.parseDouble(s);
        } catch (Exception e) {
            return null;
        }
    }

    public static String eval(String expr) {
        try {
            if (expr == null) {
                return "";
            }
            String s = expr.replaceAll("\\s+", "");
            if (s.isEmpty()) {
                return "";
            }
            // v2.24.92 字符串拼接：用 & 连接，两侧原样保留
            if (s.contains("&")) {
                StringBuilder sb = new StringBuilder();
                for (String part : s.split("&")) {
                    String r = eval(part);
                    sb.append(r.isEmpty() ? part : r);
                }
                return sb.toString();
            }
            // v2.24.92 比较运算：>= <= == != > <，返回 true/false
            String[] ops = {">=", "<=", "==", "!=", ">", "<"};
            for (String op : ops) {
                int i = s.indexOf(op);
                if (i > 0 && i + op.length() < s.length()) {
                    String l = eval(s.substring(0, i));
                    String r = eval(s.substring(i + op.length()));
                    if (l.isEmpty()) {
                        l = s.substring(0, i);
                    }
                    if (r.isEmpty()) {
                        r = s.substring(i + op.length());
                    }
                    boolean res;
                    Double ln = tryParse(l);
                    Double rn = tryParse(r);
                    int cmp;
                    if (ln != null && rn != null) {
                        cmp = Double.compare(ln, rn);
                    } else {
                        cmp = l.compareTo(r);
                    }
                    switch (op) {
                        case ">=":
                            res = cmp >= 0;
                            break;
                        case "<=":
                            res = cmp <= 0;
                            break;
                        case "==":
                            res = cmp == 0;
                            break;
                        case "!=":
                            res = cmp != 0;
                            break;
                        case ">":
                            res = cmp > 0;
                            break;
                        default:
                            res = cmp < 0;
                    }
                    return String.valueOf(res);
                }
            }
            // v2.24.92 数学函数：abs/floor/ceil/round
            java.util.regex.Matcher fm = java.util.regex.Pattern
                    .compile("(abs|floor|ceil|round|sqrt|random|max|min)\\(([^()]*)\\)")
                    .matcher(s);
            while (fm.find()) {
                // 修复：单参函数才先整体求值；max/min 的参数含逗号，
                // 历史实现在此处对 "3,5" 整体 parseExpr 必然失败返回空，
                // 导致 max/min 自上线起实际不可用
                double v = parseExpr(eval(fm.group(2).split(",")[0]),
                        new java.text.ParsePosition(0));
                double r;
                switch (fm.group(1)) {
                    case "abs":
                        r = Math.abs(v);
                        break;
                    case "floor":
                        r = Math.floor(v);
                        break;
                    case "ceil":
                        r = Math.ceil(v);
                        break;
                    case "sqrt":
                        r = Math.sqrt(v);
                        break;
                    case "random": {
                        // random(a,b)：闭区间随机整数
                        String[] ab = fm.group(2).split(",");
                        double a1 = parseExpr(eval(ab[0]),
                                new java.text.ParsePosition(0));
                        double b1 = ab.length > 1
                                ? parseExpr(eval(ab[1]),
                                        new java.text.ParsePosition(0)) : a1;
                        int lo = (int) Math.min(a1, b1);
                        int hi = (int) Math.max(a1, b1);
                        r = lo + (int) (Math.random() * (hi - lo + 1));
                        break;
                    }
                    case "max": {
                        String[] ab = fm.group(2).split(",");
                        r = Double.NEGATIVE_INFINITY;
                        for (String a2 : ab) {
                            r = Math.max(r, parseExpr(eval(a2),
                                    new java.text.ParsePosition(0)));
                        }
                        break;
                    }
                    case "min": {
                        String[] ab = fm.group(2).split(",");
                        r = Double.POSITIVE_INFINITY;
                        for (String a2 : ab) {
                            r = Math.min(r, parseExpr(eval(a2),
                                    new java.text.ParsePosition(0)));
                        }
                        break;
                    }
                    default:
                        r = Math.round(v);
                }
                s = s.substring(0, fm.start())
                        + (r == Math.floor(r) && Math.abs(r) < 1e15
                        ? String.valueOf((long) r) : String.valueOf(r))
                        + s.substring(fm.end());
                fm = java.util.regex.Pattern
                        .compile("(abs|floor|ceil|round|sqrt|random|max|min)\\(([^()]*)\\)")
                        .matcher(s);
            }
            java.text.ParsePosition pos = new java.text.ParsePosition(0);
            double result = parseExpr(s, pos);
            if (pos.getIndex() != s.length()
                    || Double.isNaN(result) || Double.isInfinite(result)) {
                return "";
            }
            if (result == Math.floor(result) && Math.abs(result) < 1e15) {
                return String.valueOf((long) result);
            }
            return String.valueOf(result);
        } catch (Exception e) {
            // 公式不合法（含非数字文本等）：结果置空，不打断脚本
            return "";
        }
    }

    private static double parseExpr(String s, java.text.ParsePosition pos) {
        double v = parseTerm(s, pos);
        while (pos.getIndex() < s.length()) {
            char c = s.charAt(pos.getIndex());
            if (c == '+') {
                pos.setIndex(pos.getIndex() + 1);
                v += parseTerm(s, pos);
            } else if (c == '-') {
                pos.setIndex(pos.getIndex() + 1);
                v -= parseTerm(s, pos);
            } else {
                break;
            }
        }
        return v;
    }

    private static double parseTerm(String s, java.text.ParsePosition pos) {
        double v = parseFactor(s, pos);
        while (pos.getIndex() < s.length()) {
            char c = s.charAt(pos.getIndex());
            if (c == '*') {
                pos.setIndex(pos.getIndex() + 1);
                v *= parseFactor(s, pos);
            } else if (c == '/') {
                pos.setIndex(pos.getIndex() + 1);
                v /= parseFactor(s, pos);
            } else if (c == '%') {
                pos.setIndex(pos.getIndex() + 1);
                v %= parseFactor(s, pos);
            } else {
                break;
            }
        }
        return v;
    }

    private static double parseFactor(String s, java.text.ParsePosition pos) {
        if (pos.getIndex() >= s.length()) {
            throw new IllegalArgumentException("公式不完整");
        }
        char c = s.charAt(pos.getIndex());
        if (c == '(') {
            pos.setIndex(pos.getIndex() + 1);
            double v = parseExpr(s, pos);
            if (pos.getIndex() >= s.length() || s.charAt(pos.getIndex()) != ')') {
                throw new IllegalArgumentException("缺少右括号");
            }
            pos.setIndex(pos.getIndex() + 1);
            return v;
        }
        if (c == '+') {
            pos.setIndex(pos.getIndex() + 1);
            return parseFactor(s, pos);
        }
        if (c == '-') {
            pos.setIndex(pos.getIndex() + 1);
            return -parseFactor(s, pos);
        }
        int start = pos.getIndex();
        while (pos.getIndex() < s.length()) {
            char ch = s.charAt(pos.getIndex());
            if ((ch >= '0' && ch <= '9') || ch == '.') {
                pos.setIndex(pos.getIndex() + 1);
            } else {
                break;
            }
        }
        if (pos.getIndex() == start) {
            throw new IllegalArgumentException("无法解析: " + s.substring(start));
        }
        return Double.parseDouble(s.substring(start, pos.getIndex()));
    }
}
