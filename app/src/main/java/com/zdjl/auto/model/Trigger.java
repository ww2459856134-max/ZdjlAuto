package com.zdjl.auto.model;

import org.json.JSONObject;

/**
 * v2.24.77 脚本触发器：满足条件时自动启动指定脚本。
 * type 下标对应 {@link #TYPE_NAMES}：
 * 0=控件出现（无障碍窗口事件里找到含 param1 文本的控件）
 * 1=前台应用（前台包名匹配 param1，逗号分隔多个）
 * 2=定时（param1="HH:mm" 每日；或 num=间隔分钟，二选一）
 * 3=连上 Wi-Fi（SSID 含 param1 关键字，需位置权限）
 * 4=HTTP 接口（GET http://127.0.0.1:8765/run?name=脚本名）
 * 5=收到通知（通知标题/内容含 param1 关键字，空=任意）
 * 6=剪贴板出现（新剪贴板内容含 param1 关键字，空=任意变化）
 */
public class Trigger {

    public long id;
    public long scriptId;
    /** 冗余脚本名，展示用（脚本删除后触发器自动失效）。 */
    public String scriptName = "";
    public int type;
    public String param1 = "";
    /** v2.24.83：命中内容存入的变量名（分享/剪贴板/通知类触发）。 */
    public String param2 = "";
    /** 定时间隔分钟（type=2 时备用），其余类型不用。 */
    public int num;
    public boolean enabled = true;

    public static final String[] TYPE_NAMES = {"控件出现", "前台应用", "定时",
            "连上Wi-Fi", "HTTP接口", "收到通知", "剪贴板出现", "收到分享",
            "变量值"};

    public JSONObject toJson() {
        JSONObject o = new JSONObject();
        try {
            o.put("id", id);
            o.put("scriptId", scriptId);
            o.put("scriptName", scriptName == null ? "" : scriptName);
            o.put("type", type);
            o.put("param1", param1 == null ? "" : param1);
            o.put("param2", param2 == null ? "" : param2);
            o.put("num", num);
            o.put("enabled", enabled);
        } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "Trigger Exception: " + ignored);
        }
        return o;
    }

    public static Trigger fromJson(JSONObject o) {
        Trigger t = new Trigger();
        t.id = o.optLong("id", 0);
        t.scriptId = o.optLong("scriptId", 0);
        t.scriptName = o.optString("scriptName", "");
        t.type = o.optInt("type", 0);
        t.param1 = o.optString("param1", "");
        t.param2 = o.optString("param2", "");
        t.num = o.optInt("num", 0);
        t.enabled = o.optBoolean("enabled", true);
        return t;
    }

    /** 一行摘要（列表展示）。 */
    public String summary() {
        String p;
        switch (type) {
            case 2:
                if (num > 0) {
                    p = "每 " + num + " 分钟";
                } else if (param1 != null && param1.contains(",")) {
                    p = "每日 " + param1 + "（多时间点）";
                } else {
                    p = "每日 " + param1;
                }
                break;
            case 4:
                p = "/run?name=脚本名";
                break;
            case 7:
                p = "分享文本/图片给本应用时";
                break;
            case 8:
                p = "变量 " + (param1 == null || param1.isEmpty() ? "?"
                        : param1) + " " + (param2 == null || param2.isEmpty()
                        ? "变化时" : "含「" + param2 + "」时");
                break;
            default:
                p = param1 == null || param1.isEmpty() ? "(任意)" : param1;
        }
        return TYPE_NAMES[type] + " · " + p;
    }
}
