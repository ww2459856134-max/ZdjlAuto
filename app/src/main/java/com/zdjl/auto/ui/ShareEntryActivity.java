package com.zdjl.auto.ui;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Toast;

import com.zdjl.auto.data.ScriptRepository;
import com.zdjl.auto.model.Script;
import com.zdjl.auto.model.Trigger;
import com.zdjl.auto.service.ScriptEngine;
import com.zdjl.auto.util.TriggerLog;
import com.zdjl.auto.util.TriggerStore;

import java.util.ArrayList;
import java.util.List;

/**
 * v2.24.82 收到分享时执行：其他 app 分享文本/图片到本应用时启动脚本。
 * 分享内容写入变量：
 *   {{shareText}} 文本内容（text/plain）
 *   {{shareUri}}  内容/图片 Uri 字符串（image/* 等）
 *   {{shareType}} MIME 类型
 * 执行目标：触发器里配置的「收到分享」类型（多个则弹窗选一次）；
 * 未配置时弹脚本列表临时选择执行。
 */
public class ShareEntryActivity extends Activity {

    /** 本次分享待写入的候选变量（真正写入前会按脚本声明过滤）。 */
    private final java.util.Map<String, String> pendingShareVars =
            new java.util.HashMap<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Intent intent = getIntent();
        if (intent == null
                || !(Intent.ACTION_SEND.equals(intent.getAction()))) {
            finish();
            return;
        }
        String type = intent.getType() == null ? "" : intent.getType();
        String text = null;
        String uri = null;
        if ("text/plain".equals(type)) {
            text = intent.getStringExtra(Intent.EXTRA_TEXT);
            if (text == null) {
                CharSequence cs = intent.getCharSequenceExtra(
                        Intent.EXTRA_TEXT);
                text = cs == null ? "" : cs.toString();
            }
        } else {
            Uri stream = intent.getParcelableExtra(Intent.EXTRA_STREAM);
            uri = stream == null ? null : stream.toString();
        }
        String shareTitle = intent.getStringExtra(Intent.EXTRA_SUBJECT);
        final String fText = text == null ? "" : text;
        final String fUri = uri == null ? "" : uri;
        final String fType = type;
        final String fTitle = shareTitle == null ? "" : shareTitle;

        ScriptEngine.get(this);
        // v2.35.84 分享变量同样走白名单：只有脚本里确实用到 {{shareText}}
        // 等变量时才写入。分享是用户主动操作，但不意味着外部 App 能向
        // 引擎灌任意变量。
        pendingShareVars.put("shareText", fText);
        pendingShareVars.put("shareUri", fUri);
        pendingShareVars.put("shareType", fType);
        pendingShareVars.put("shareTitle", fTitle);

        List<Trigger> targets = new ArrayList<>();
        for (Trigger t : TriggerStore.all(this)) {
            if (t.enabled && t.type == 7 && t.scriptId > 0) {
                targets.add(t);
            }
        }
        if (targets.size() == 1) {
            storeVar(targets.get(0), fText, fUri);
            runScript(targets.get(0).scriptId, "分享");
            finish();
            return;
        }
        if (targets.size() > 1) {
            String[] names = new String[targets.size()];
            for (int i = 0; i < targets.size(); i++) {
                names[i] = targets.get(i).scriptName;
            }
            new GlassDialogBuilder(this)
                    .setTitle("用哪个脚本处理分享？")
                    .setItems(names, (d, w) -> {
                        storeVar(targets.get(w), fText, fUri);
                        runScript(targets.get(w).scriptId, "分享");
                        finish();
                    })
                    .setOnCancelListener(d -> finish())
                    .show();
            return;
        }
        // 未配置触发器：临时选脚本执行
        List<Script> scripts = ScriptRepository.get(this).getAllScripts();
        if (scripts.isEmpty()) {
            Toast.makeText(this, "先创建脚本，再在「自动触发器」里配置分享处理",
                    Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        String[] names = new String[scripts.size()];
        for (int i = 0; i < scripts.size(); i++) {
            names[i] = scripts.get(i).getName();
        }
        new GlassDialogBuilder(this)
                .setTitle("分享给哪个脚本？（可在自动触发器里设默认）")
                .setItems(names, (d, w) -> {
                    runScript(scripts.get(w).getId(), "分享(临时)");
                    finish();
                })
                .setOnCancelListener(d -> finish())
                .show();
    }

    /** v2.24.83 触发器配置了「存入变量」时，把分享内容写入该变量。 */
    private void storeVar(Trigger t, String text, String uri) {
        if (t.param2 == null || t.param2.trim().isEmpty()) {
            return;
        }
        String v = !text.isEmpty() ? text : uri;
        ScriptEngine.setVar(t.param2.trim(), v == null ? "" : v);
    }

    private void runScript(long scriptId, String source) {
        Script s = ScriptRepository.get(this).getScript(scriptId);
        if (s == null) {
            Toast.makeText(this, "脚本不存在", Toast.LENGTH_SHORT).show();
            return;
        }
        // v2.35.84 按脚本声明过滤后再写入
        com.zdjl.auto.util.ExternalCallGuard.Filtered f =
                com.zdjl.auto.util.ExternalCallGuard
                        .filterVars(s, pendingShareVars);
        for (java.util.Map.Entry<String, String> e : f.accepted.entrySet()) {
            ScriptEngine.setVar(e.getKey(), e.getValue());
        }
        if (!f.rejected.isEmpty()) {
            TriggerLog.log(this, source, s.getName(),
                    "未声明的分享变量已忽略 " + f.rejected);
        }
        TriggerLog.log(this, source, s.getName(), "");
        ScriptEngine.get(this).enqueue(s);
    }
}
