package com.zdjl.auto.util;

import com.zdjl.auto.model.Action;
import com.zdjl.auto.model.Script;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * v2.24.94 变量占位符工具：供「插入变量」候选列表与合法性检查共用。
 */
public class VarUtils {

    /** 内置系统变量（占位符可直接用，无需定义）。 */
    public static final String[] BUILTIN = {
            "日期", "时间", "剪贴板", "屏幕宽", "屏幕高", "当前应用", "随机数"};

    private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{([^{}]+)\\}\\}");

    public static boolean isBuiltin(String name) {
        for (String b : BUILTIN) {
            if (b.equals(name)) {
                return true;
            }
        }
        return false;
    }

    /** 提取文本里的全部 {{占位符}} 名字（按出现顺序去重）。 */
    public static List<String> placeholders(String text) {
        List<String> out = new ArrayList<>();
        if (text == null) {
            return out;
        }
        Matcher m = PLACEHOLDER.matcher(text);
        while (m.find()) {
            String n = m.group(1).trim();
            if (!out.contains(n)) {
                out.add(n);
            }
        }
        return out;
    }

    /**
     * 节点定义的变量名（结果写入的变量）。
     * JSON取值/正则提取的结果名在 text3，可能是逗号分隔的多个。
     */
    public static List<String> definedBy(Action a) {
        List<String> out = new ArrayList<>();
        if (a == null) {
            return out;
        }
        switch (a.getType()) {
            case SET_VAR:
            case CALC:
            case TIME_VAR:
            case RANDOM_VAR:
            case SYS_INFO:
            case STR_OP:
            case VAR_FROM_CLIPBOARD:
            case VAR_FROM_FILE:
                add(out, a.getText());
                break;
            case JSON_GET:
            case REGEX_GET:
                addAll(out, a.getText3());
                break;
            case LIST_OP:
                // 追加模式写回来源变量，其余写结果变量
                add(out, a.getOp() == 3 ? a.getText() : a.getText2());
                break;
            case NOTIFY_READ:
                add(out, a.getText2());
                break;
            case HTTP:
                add(out, a.getText2());
                break;
            default:
                break;
        }
        return out;
    }

    /** v2.25.2 Shell 命令模板库：名称 → 命令（{{}} 处替换为包名等）。 */
    public static final java.util.LinkedHashMap<String, String> SHELL_TEMPLATES
            = new java.util.LinkedHashMap<>();
    static {
        SHELL_TEMPLATES.put("模拟点击", "input tap 500 1000");
        SHELL_TEMPLATES.put("模拟滑动", "input swipe 500 1200 500 400 300");
        SHELL_TEMPLATES.put("模拟返回键", "input keyevent 4");
        SHELL_TEMPLATES.put("查询电量", "dumpsys battery | grep level");
        SHELL_TEMPLATES.put("启动应用", "monkey -p com.example.app "
                + "-c android.intent.category.LAUNCHER 1");
        SHELL_TEMPLATES.put("强制停止应用", "am force-stop com.example.app");
        SHELL_TEMPLATES.put("截屏到存储", "screencap -p /sdcard/zdjl_screen.png");
        SHELL_TEMPLATES.put("授予运行时权限", "pm grant com.example.app "
                + "android.permission.READ_PHONE_STATE");
        SHELL_TEMPLATES.put("列出顶层Activity", "dumpsys activity activities "
                + "| grep mResumedActivity");
    }

    /**
     * v2.25.2 预览插值：把 {{名}} 替换为运行变量/脚本内已知变量的当前值，
     * 静态内置变量（日期/时间/屏幕宽/屏幕高）现场求值；
     * 未知占位符原样保留，便于看出还没赋值。
     */
    public static String previewInterpolate(String raw, Script script,
                                            Map<String, String> runningVars) {
        if (raw == null || !raw.contains("{{")) {
            return raw;
        }
        Map<String, String> vals = new java.util.HashMap<>();
        if (runningVars != null) {
            vals.putAll(runningVars);
        }
        StringBuilder sb = new StringBuilder();
        int i = 0;
        while (i < raw.length()) {
            int start = raw.indexOf("{{", i);
            if (start < 0) {
                sb.append(raw, i, raw.length());
                break;
            }
            int end = raw.indexOf("}}", start + 2);
            if (end < 0) {
                sb.append(raw, i, raw.length());
                break;
            }
            sb.append(raw, i, start);
            String name = raw.substring(start + 2, end).trim();
            String v = vals.get(name);
            if (v == null) {
                v = builtinStatic(name);
            }
            if (v == null) {
                sb.append("{{").append(name).append("}}");
            } else {
                sb.append(v);
            }
            i = end + 2;
        }
        return sb.toString();
    }

    /** 静态内置变量求值；非静态/未知名返回 null。 */
    private static String builtinStatic(String name) {
        switch (name) {
            case "日期":
                return new java.text.SimpleDateFormat("yyyy-MM-dd",
                        java.util.Locale.CHINA).format(new java.util.Date());
            case "时间":
                return new java.text.SimpleDateFormat("HH:mm:ss",
                        java.util.Locale.CHINA).format(new java.util.Date());
            default:
                return null;
        }
    }

    /**
     * 汇总候选变量名：内置变量在前，随后是脚本各节点定义的变量、
     * 最后补充运行中引擎已有的变量（都按出现顺序去重）。
     */
    public static LinkedHashSet<String> collect(Script script,
                                                Map<String, String> runningVars) {
        LinkedHashSet<String> out = new LinkedHashSet<>();
        for (String b : BUILTIN) {
            out.add(b);
        }
        if (script != null && script.getActions() != null) {
            for (Action a : script.getActions()) {
                out.addAll(definedBy(a));
            }
        }
        if (runningVars != null) {
            out.addAll(runningVars.keySet());
        }
        return out;
    }

    private static void add(List<String> out, String name) {
        if (name != null && !name.trim().isEmpty() && !out.contains(name.trim())) {
            out.add(name.trim());
        }
    }

    private static void addAll(List<String> out, String csv) {
        if (csv == null) {
            return;
        }
        for (String n : csv.split("[,，]")) {
            add(out, n);
        }
    }
}
