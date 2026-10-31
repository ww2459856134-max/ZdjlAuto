package com.zdjl.auto.ui;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Toast;

import com.zdjl.auto.data.ScriptRepository;
import com.zdjl.auto.model.Script;
import com.zdjl.auto.service.ScriptEngine;

import java.util.HashMap;
import java.util.Map;

/**
 * v2.24.78 脚本外部调用中转页（透明，执行后立即退出）。
 * 三种入口：
 * 1. 桌面快捷方式：extra scriptId / scriptName
 * 2. 自定义 scheme（v2.24.78，对标 tt://do_action）：
 *    zdjl://do_action?name=脚本名&id=123&血量=50&模式=挂机
 *    其他 app 用 Intent(ACTION_VIEW, Uri.parse(...)) 拉起；
 *    除 name/id 外的参数自动写入脚本同名变量。
 * 3. adb：am start -a android.intent.action.VIEW -d "zdjl://do_action?name=x"
 */
public class TriggerRunActivity extends Activity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Intent intent = getIntent();
        Uri data = intent.getData();
        if (data != null && "do_action".equals(data.getHost())) {
            handleUri(data);
        } else {
            long id = intent.getLongExtra("scriptId", -1);
            String name = intent.getStringExtra("scriptName");
            runScript(id, name, null);
        }
        finish();
    }

    /** 解析 zdjl://do_action?... 并执行。 */
    private void handleUri(Uri data) {
        // v2.35.84 scheme 是 exported 入口，拿不到可信调用方身份，
        // 因此要求携带应用内生成的 secret，否则任意 App / 网页都能拉起脚本。
        if (!com.zdjl.auto.util.ExternalCallGuard.secretOk(this,
                data.getQueryParameter("secret"))) {
            Toast.makeText(this, "外部调用被拒绝：缺少或不匹配的 secret。"
                            + "请在「我的 → 触发器 → 更多」里复制带密钥的调用链接",
                    Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        String name = data.getQueryParameter("name");
        String idStr = data.getQueryParameter("id");
        long id = -1;
        try {
            id = idStr == null ? -1 : Long.parseLong(idStr);
        } catch (NumberFormatException ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "TriggerRunActivity NumberFormatException: " + ignored);
        }
        Map<String, String> vars = new HashMap<>();
        for (String key : data.getQueryParameterNames()) {
            if (key == null || key.equals("name") || key.equals("id")
                    || key.equals("secret")) {
                continue;
            }
            String v = data.getQueryParameter(key);
            if (v != null) {
                vars.put(key, v);
            }
        }
        runScript(id, name, vars);
    }

    private void runScript(long id, String name, Map<String, String> vars) {
        // v2.35.84 统一解析：不再用 contains 模糊命中
        com.zdjl.auto.data.ScriptResolver.Result rr =
                com.zdjl.auto.data.ScriptResolver.resolve(this, id, name);
        Script target = rr.script;
        if (target == null) {
            Toast.makeText(this, "外部调用：" + rr.reason,
                    Toast.LENGTH_SHORT).show();
            return;
        }
        ScriptEngine.get(this); // 确保引擎实例，变量写入才生效
        // v2.35.84 变量白名单：只放行脚本里确实引用过的 {{变量名}}，
        // 否则外部调用方可以凭空覆盖「金额」「收款账号」「导出路径」等键。
        int passed = 0;
        if (vars != null && !vars.isEmpty()) {
            com.zdjl.auto.util.ExternalCallGuard.Filtered f =
                    com.zdjl.auto.util.ExternalCallGuard
                            .filterVars(target, vars);
            for (Map.Entry<String, String> e : f.accepted.entrySet()) {
                ScriptEngine.setVar(e.getKey(), e.getValue());
            }
            passed = f.accepted.size();
            if (!f.rejected.isEmpty()) {
                com.zdjl.auto.util.TriggerLog.log(this, "scheme",
                        target.getName(), "拒绝注入未声明变量 " + f.rejected);
            }
        }
        Script s2 = ScriptRepository.get(this).getScript(target.getId());
        if (s2 != null) {
            String src = getIntent().getData() != null ? "scheme" : "快捷方式";
            Toast.makeText(this, "外部调用：启动「" + target.getName() + "」"
                    + (passed > 0 ? "（" + passed + " 个参数）" : ""),
                    Toast.LENGTH_SHORT).show();
            com.zdjl.auto.util.TriggerLog.log(this, src, target.getName(),
                    passed == 0 ? "" : "参数已按白名单注入");
            ScriptEngine.get(this).enqueue(s2);
        }
    }

    /** 供桌面快捷方式构建 Intent。 */
    public static Intent runIntent(Context ctx, long scriptId,
            String scriptName) {
        Intent it = new Intent(ctx, TriggerRunActivity.class);
        it.setAction("com.zdjl.auto.RUN_SCRIPT");
        it.putExtra("scriptId", scriptId);
        it.putExtra("scriptName", scriptName == null ? "" : scriptName);
        it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return it;
    }
}
