package com.zdjl.auto.service;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.widget.Toast;

import com.zdjl.auto.data.ScriptRepository;
import com.zdjl.auto.model.Script;
import com.zdjl.auto.util.TriggerLog;

import java.util.HashMap;
import java.util.Map;

/**
 * v2.24.81 广播触发：Tasker/自动化工具/adb 发自定义广播启动脚本。
 * adb 示例：
 * am broadcast -a zdjl.auto.RUN -e name 挂机 -e 血量 50
 * extras：name（模糊）/ id（精确）/ queue（批量逗号分隔），
 * 其余 extras 自动转为脚本同名变量。
 */
public class TriggerReceiver extends BroadcastReceiver {

    public static final String ACTION = "zdjl.auto.RUN";

    @Override
    public void onReceive(Context ctx, Intent intent) {
        if (intent == null || !ACTION.equals(intent.getAction())) {
            return;
        }
        try {
            // v2.35.84 Manifest 已用 signature 级权限拦截第三方 App 的广播；
            // 这里再加一道 secret 校验，覆盖用户为了兼容旧流程手动去掉
            // android:permission 属性的情况（此时广播仍会投递到这里）。
            if (!com.zdjl.auto.util.ExternalCallGuard.secretOk(ctx,
                    intent.getStringExtra("secret"))) {
                TriggerLog.log(ctx, "广播", "(reject)",
                        "缺少或不匹配的 secret，已拒绝");
                Toast.makeText(ctx, "广播触发被拒绝：请在 Intent 里携带"
                                + "应用显示的 secret 调用密钥",
                        Toast.LENGTH_LONG).show();
                return;
            }
            String name = intent.getStringExtra("name");
            String queue = intent.getStringExtra("queue");
            String idStr = intent.getStringExtra("id");
            if (queue != null && !queue.trim().isEmpty()) {
                StringBuilder started = new StringBuilder();
                for (String n : queue.split("[,，]")) {
                    String want = n.trim();
                    if (want.isEmpty()) {
                        continue;
                    }
                    Script s = findScript(ctx, -1, want);
                    if (s != null) {
                        ScriptEngine.get(ctx).enqueue(s);
                        if (started.length() > 0) {
                            started.append(",");
                        }
                        started.append(s.getName());
                    }
                }
                TriggerLog.log(ctx, "广播", started.toString(), "批量排队");
                return;
            }
            long id = -1;
            try {
                id = idStr == null ? -1 : Long.parseLong(idStr);
            } catch (NumberFormatException ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "TriggerReceiver NumberFormatException: " + ignored);
        }
            Script target = findScript(ctx, id, name);
            if (target == null) {
                Toast.makeText(ctx, "广播触发：" + missReason(ctx, id, name),
                        Toast.LENGTH_SHORT).show();
                return;
            }
            Map<String, String> vars = new HashMap<>();
            for (String key : intent.getExtras() == null
                    ? new java.util.ArrayList<String>()
                    : intent.getExtras().keySet()) {
                if (key.equals("name") || key.equals("id")
                        || key.equals("queue") || key.equals("secret")) {
                    continue;
                }
                Object v = intent.getExtras().get(key);
                if (v != null) {
                    vars.put(key, String.valueOf(v));
                }
            }
            ScriptEngine.get(ctx);
            // v2.35.84 变量白名单：外部广播无权覆盖脚本里没引用过的变量
            com.zdjl.auto.util.ExternalCallGuard.Filtered f =
                    com.zdjl.auto.util.ExternalCallGuard
                            .filterVars(target, vars);
            for (Map.Entry<String, String> e : f.accepted.entrySet()) {
                ScriptEngine.setVar(e.getKey(), e.getValue());
            }
            if (!f.rejected.isEmpty()) {
                TriggerLog.log(ctx, "广播", target.getName(),
                        "拒绝注入未声明变量 " + f.rejected);
            }
            Script s2 = ScriptRepository.get(ctx).getScript(target.getId());
            if (s2 != null) {
                ScriptEngine.get(ctx).enqueue(s2);
                TriggerLog.log(ctx, "广播", target.getName(),
                        f.accepted.isEmpty() ? ""
                                : "参数 " + f.accepted.keySet());
                Toast.makeText(ctx, "广播触发：「" + target.getName() + "」",
                        Toast.LENGTH_SHORT).show();
            }
        } catch (Throwable ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "TriggerReceiver Throwable: " + ignored);
        }
    }

    private static Script findScript(Context ctx, long id, String name) {
        // v2.35.84 统一解析（确定性优先 + 歧义拒绝），不再 contains 模糊命中
        com.zdjl.auto.data.ScriptResolver.Result rr =
                com.zdjl.auto.data.ScriptResolver.resolve(ctx, id, name);
        return rr.script;
    }

    /** v2.35.84 未命中时给出可读原因，替代原来含糊的「脚本未找到」。 */
    private static String missReason(Context ctx, long id, String name) {
        return com.zdjl.auto.data.ScriptResolver.resolve(ctx, id, name).reason;
    }
}
