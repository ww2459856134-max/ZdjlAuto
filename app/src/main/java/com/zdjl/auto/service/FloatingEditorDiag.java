package com.zdjl.auto.service;

import android.app.AlertDialog;
import java.util.List;
import java.util.Map;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.zdjl.auto.R;
import com.zdjl.auto.model.Action;
import com.zdjl.auto.util.Prefs;
import android.widget.FrameLayout;

/** 编辑器辅助对话框协作者（架构#8 自 FloatingService 析出）。 */
class FloatingEditorDiag {
    final FloatingService s;

    FloatingEditorDiag(FloatingService s) {
        this.s = s;
    }

void showVarDetail(String name, String value) {
    FrameLayout root = s.ensureAddDialogWindow();
    if (root == null) {
        return;
    }
    root.removeAllViews();

    LinearLayout card = new LinearLayout(s);
    card.setOrientation(LinearLayout.VERTICAL);
    card.setPadding(s.dp(18), s.dp(16), s.dp(18), s.dp(14));
    card.setBackground(s.dialogCardBg());
    card.setClickable(true);
    card.setFocusable(true);

    TextView title = new TextView(s);
    title.setText(name);
    title.setTextColor(0xDE000000);
    title.setTextSize(14);
    title.setTypeface(null, android.graphics.Typeface.BOLD);
    title.setPadding(s.dp(2), 0, 0, s.dp(8));
    card.addView(title);

    TextView valueView = new TextView(s);
    valueView.setText(value == null || value.isEmpty() ? "（空）" : value);
    valueView.setTextColor(0x8A000000);
    valueView.setTextSize(12.5f);
    valueView.setBackground(s.boxBg());
    valueView.setPadding(s.dp(10), s.dp(8), s.dp(10), s.dp(8));
    valueView.setTextIsSelectable(true);
    ScrollView valueScroll = new ScrollView(s);
    valueScroll.setVerticalScrollBarEnabled(false);
    valueScroll.addView(valueView, new ScrollView.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT));
    LinearLayout.LayoutParams valueLp = new LinearLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT);
    valueLp.bottomMargin = s.dp(12);
    valueScroll.setLayoutParams(valueLp);
    card.addView(valueScroll);

    LinearLayout btnRow = new LinearLayout(s);
    btnRow.setOrientation(LinearLayout.HORIZONTAL);
    TextView copyBtn = s.makeDialogButton("复制值", true);
    copyBtn.setLayoutParams(new LinearLayout.LayoutParams(0, s.dp(40), 1f));
    copyBtn.setOnClickListener(v -> {
        try {
            android.content.ClipboardManager cm =
                    (android.content.ClipboardManager) s.getSystemService(
                            android.content.Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(android.content.ClipData.newPlainText(
                        "zdjl_var", value == null ? "" : value));
            }
            s.toast("已复制「" + name + "」的值");
        } catch (Exception ex) {
            s.toast("复制失败");
        }
        s.closeAddDialog();
    });
    btnRow.addView(copyBtn);

    // v2.24.94 复制占位符 {{名}}，方便到别处粘贴引用
    if (!name.startsWith("{{")) {
        TextView phBtn = s.makeDialogButton("复制{{名}}", false);
        LinearLayout.LayoutParams phLp =
                new LinearLayout.LayoutParams(0, s.dp(40), 1f);
        phLp.leftMargin = s.dp(10);
        phBtn.setLayoutParams(phLp);
        phBtn.setOnClickListener(v -> {
            try {
                android.content.ClipboardManager cm =
                        (android.content.ClipboardManager) s.getSystemService(
                                android.content.Context.CLIPBOARD_SERVICE);
                if (cm != null) {
                    cm.setPrimaryClip(android.content.ClipData.newPlainText(
                            "zdjl_ph", "{{" + name + "}}"));
                }
                s.toast("已复制 {{" + name + "}}");
            } catch (Exception ex) {
                s.toast("复制失败");
            }
            s.closeAddDialog();
        });
        btnRow.addView(phBtn);
    }

    // v2.24.92 变量面板改值：直接写回引擎变量表（调试脚本用）
    TextView editBtn = s.makeDialogButton("修改", false);
    LinearLayout.LayoutParams editLp = new LinearLayout.LayoutParams(0, s.dp(40), 1f);
    editLp.leftMargin = s.dp(10);
    editBtn.setLayoutParams(editLp);
    editBtn.setOnClickListener(v -> {
        final android.widget.EditText input = new android.widget.EditText(s);
        input.setText(value == null ? "" : value);
        input.setMinLines(2);
        FrameLayout wrap = new FrameLayout(s);
        int pad = s.dp(16);
        wrap.setPadding(pad, 0, pad, 0);
        wrap.addView(input);
        // v2.24.97 Service 无窗口 token：走悬浮窗类型通道
        s.showOverlayDialog(new android.app.AlertDialog.Builder(s)
                .setTitle("修改变量「" + name + "」")
                .setView(wrap)
                .setPositiveButton("保存", (d, w) -> {
                    ScriptEngine.setVar(name,
                            input.getText().toString());
                    s.toast("已写入变量「" + name + "」");
                    s.renderVarsPage();
                })
                .setNegativeButton("取消", null)
                .create());
    });
    btnRow.addView(editBtn);

    TextView closeBtn = s.makeDialogButton("关闭", false);
    LinearLayout.LayoutParams closeLp = new LinearLayout.LayoutParams(0, s.dp(40), 1f);
    closeLp.leftMargin = s.dp(10);
    closeBtn.setLayoutParams(closeLp);
    closeBtn.setOnClickListener(v -> s.closeAddDialog());
    btnRow.addView(closeBtn);
    card.addView(btnRow);

    // v2.35.0 删除变量（编辑沿用原「修改」按钮）
    LinearLayout btnRow2 = new LinearLayout(s);
    btnRow2.setOrientation(LinearLayout.HORIZONTAL);
    TextView delBtn = s.makeDialogButton("删除变量", false);
    delBtn.setLayoutParams(new LinearLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, s.dp(40)));
    delBtn.setOnClickListener(v -> {
        ScriptEngine.get(s).removeVarManual(name);
        s.toast("已删除变量「" + name + "」");
        s.closeAddDialog();
        s.renderVarsPage();
    });
    TextView renameBtn = s.makeDialogButton("改名", false);
    renameBtn.setLayoutParams(new LinearLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, s.dp(40)));
    renameBtn.setOnClickListener(v -> {
        android.widget.EditText et = new android.widget.EditText(s);
        et.setText(name);
        et.setSelection(et.getText().length());
        s.showOverlayDialog(new android.app.AlertDialog.Builder(s)
                .setTitle("修改变量名")
                .setView(et)
                .setPositiveButton("确定", (d2, w2) -> {
                    String nn = et.getText().toString().trim();
                    if (!nn.isEmpty() && !nn.equals(name)) {
                        ScriptEngine.get(s)
                                .setVarManual(nn, value);
                        ScriptEngine.get(s)
                                .removeVarManual(name);
                        s.toast("已改名：「" + name + "」→「" + nn + "」");
                    }
                    s.closeAddDialog();
                    s.renderVarsPage();
                })
                .setNegativeButton("取消", null)
                .create());
    });
    btnRow2.addView(renameBtn);
    btnRow2.addView(delBtn);
    LinearLayout.LayoutParams btnRow2Lp = new LinearLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT);
    btnRow2Lp.topMargin = s.dp(8);
    card.addView(btnRow2, btnRow2Lp);

    s.addCardToOverlay(root, card, valueScroll, 0);
}

void showPreWaitEditor(Action a) {
    LinearLayout box = new LinearLayout(s);
    box.setOrientation(LinearLayout.VERTICAL);
    int pad = s.dp(18);
    box.setPadding(pad, s.dp(10), pad, s.dp(4));

    TextView lbFixed = new TextView(s);
    lbFixed.setText("延迟时间(ms)");
    lbFixed.setTextColor(0x8A000000);
    lbFixed.setTextSize(11);
    box.addView(lbFixed);

    EditText inFixed = new EditText(s);
    inFixed.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
    inFixed.setTextSize(13);
    boolean random = a.getPreWaitMax() > a.getPreWaitMin();
    inFixed.setHint("如 500");
    if (a.getPreWaitMin() > 0 && !random) {
        inFixed.setText(String.valueOf(a.getPreWaitMin()));
    } else if (!random) {
        inFixed.setText("500"); // 默认 500ms（照官方）
    }
    box.addView(inFixed);

    TextView lbToggle = new TextView(s);
    lbToggle.setText("使用随机延迟时间");
    lbToggle.setTextColor(0xDE000000);
    lbToggle.setTextSize(12.5f);
    lbToggle.setPadding(0, s.dp(14), 0, s.dp(6));
    box.addView(lbToggle);

    TextView toggle = new TextView(s);
    toggle.setTextSize(12);
    toggle.setGravity(Gravity.CENTER);
    toggle.setPadding(s.dp(14), s.dp(7), s.dp(14), s.dp(7));
    LinearLayout.LayoutParams toggleLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, s.dp(34));
    toggle.setLayoutParams(toggleLp);
    box.addView(toggle);

    TextView lbMin = new TextView(s);
    lbMin.setText("最小延迟(ms)");
    lbMin.setTextColor(0x8A000000);
    lbMin.setTextSize(11);
    lbMin.setPadding(0, s.dp(10), 0, s.dp(2));
    box.addView(lbMin);
    EditText inMin = new EditText(s);
    inMin.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
    inMin.setTextSize(13);
    if (a.getPreWaitMin() > 0) {
        inMin.setText(String.valueOf(a.getPreWaitMin()));
    }
    box.addView(inMin);

    TextView lbMax = new TextView(s);
    lbMax.setText("最大延迟(ms)");
    lbMax.setTextColor(0x8A000000);
    lbMax.setTextSize(11);
    lbMax.setPadding(0, s.dp(8), 0, s.dp(2));
    box.addView(lbMax);
    EditText inMax = new EditText(s);
    inMax.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
    inMax.setTextSize(13);
    if (random) {
        inMax.setText(String.valueOf(a.getPreWaitMax()));
    }
    box.addView(inMax);

    Runnable applyMode = () -> {
        boolean on = toggle.getTag() != null && (boolean) toggle.getTag();
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(s.dp(8));
        bg.setColor(on ? 0xFF3D6BFB : 0xFFF1F2F5);
        toggle.setBackground(bg);
        toggle.setTextColor(on ? 0xFFFFFFFF : 0xDE000000);
        toggle.setText(on ? "开（每次在区间内随机取值）" : "关");
        int fixedVis = on ? View.GONE : View.VISIBLE;
        int randVis = on ? View.VISIBLE : View.GONE;
        lbFixed.setVisibility(fixedVis);
        inFixed.setVisibility(fixedVis);
        lbMin.setVisibility(randVis);
        inMin.setVisibility(randVis);
        lbMax.setVisibility(randVis);
        inMax.setVisibility(randVis);
    };
    toggle.setTag(random);
    applyMode.run();
    toggle.setOnClickListener(v -> {
        toggle.setTag(!(boolean) toggle.getTag());
        applyMode.run();
    });

    // 无障碍 Service 不能用系统 AlertDialog（会 BadTokenException 闪退），
    // 与其他弹窗一致：自绘在悬浮窗窗口 addDialogRoot 中
    FrameLayout root = s.ensureAddDialogWindow();
    if (root == null) {
        return;
    }

    LinearLayout card = new LinearLayout(s);
    card.setOrientation(LinearLayout.VERTICAL);
    card.setPadding(s.dp(18), s.dp(16), s.dp(18), s.dp(16));
    card.setBackground(s.dialogCardBg());
    card.setClickable(true);
    card.setFocusable(true);
    card.setFocusableInTouchMode(true);

    TextView title = new TextView(s);
    title.setText("设置延迟时间");
    title.setTextColor(0xDE000000);
    title.setTextSize(14);
    title.setTypeface(null, android.graphics.Typeface.BOLD);
    title.setPadding(s.dp(4), 0, 0, s.dp(12));
    card.addView(title);

    box.setPadding(0, 0, 0, 0);
    card.addView(box);

    LinearLayout btnRow = new LinearLayout(s);
    btnRow.setOrientation(LinearLayout.HORIZONTAL);
    LinearLayout.LayoutParams btnRowLp = new LinearLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT);
    btnRowLp.topMargin = s.dp(16);
    btnRow.setLayoutParams(btnRowLp);

    TextView clear = s.makeDialogButton("清除", false);
    TextView cancel = s.makeDialogButton("取消", false);
    TextView ok = s.makeDialogButton("确定", true);
    LinearLayout.LayoutParams cw = new LinearLayout.LayoutParams(
            0, s.dp(40), 1f);
    cw.rightMargin = s.dp(8);
    clear.setLayoutParams(cw);
    LinearLayout.LayoutParams cw2 = new LinearLayout.LayoutParams(
            0, s.dp(40), 1f);
    cw2.rightMargin = s.dp(8);
    cancel.setLayoutParams(cw2);
    ok.setLayoutParams(new LinearLayout.LayoutParams(0, s.dp(40), 1f));
    clear.setOnClickListener(v -> {
        a.setPreWaitMin(0);
        a.setPreWaitMax(0);
        s.closeAddDialog();
        s.persistEditScript("已清除前置等待");
        s.renderEditNodes();
    });
    cancel.setOnClickListener(v -> s.closeAddDialog());
    ok.setOnClickListener(v -> {
        try {
            if ((boolean) toggle.getTag()) {
                int min = Integer.parseInt(
                        inMin.getText().toString().trim());
                int max = Integer.parseInt(
                        inMax.getText().toString().trim());
                if (min <= 0 || max < min) {
                    s.toast("请填写有效的最小/最大延迟（最大 ≥ 最小）");
                    return;
                }
                a.setPreWaitMin(min);
                a.setPreWaitMax(max);
            } else {
                String txt = inFixed.getText().toString().trim();
                int ms = txt.isEmpty() ? 0 : Integer.parseInt(txt);
                if (ms < 0) {
                    ms = 0;
                }
                a.setPreWaitMin(ms);
                a.setPreWaitMax(ms);
            }
            s.closeAddDialog();
            s.persistEditScript("已设置前置等待");
            s.renderEditNodes();
        } catch (NumberFormatException e) {
            s.toast("延迟时间格式不正确");
        }
    });
    btnRow.addView(clear);
    btnRow.addView(cancel);
    btnRow.addView(ok);
    card.addView(btnRow);

    FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(
            s.addDialogCardWidth(), FrameLayout.LayoutParams.WRAP_CONTENT);
    cardLp.gravity = Gravity.CENTER;
    root.addView(card, cardLp);
}

void showVarInsertPicker() {
    java.util.LinkedHashSet<String> names = com.zdjl.auto.util.VarUtils
            .collect(s.editScript,
                    ScriptEngine.get(s).getVarsSnapshot());
    java.util.List<String> list = new java.util.ArrayList<>(names);
    if (list.isEmpty()) {
        s.toast("暂无可用变量");
        return;
    }
    String[] items = new String[list.size()];
    for (int i = 0; i < list.size(); i++) {
        String n = list.get(i);
        items[i] = (com.zdjl.auto.util.VarUtils.isBuiltin(n)
                ? "⚙ " : "{{ ") + n
                + (com.zdjl.auto.util.VarUtils.isBuiltin(n) ? "" : " }}");
    }
    final EditText target = s.lastVarTarget != null ? s.lastVarTarget
            : s.cfgText != null ? s.cfgText
            : s.cfgText2 != null ? s.cfgText2 : s.cfgText3;
    if (target == null) {
        s.toast("当前节点没有可插入的文本参数");
        return;
    }
    // v2.35.0 搜索框 + 实时值预览 + 列表过滤
    Map<String, String> snapshot = ScriptEngine.get(s).getVarsSnapshot();
    android.widget.LinearLayout box = new android.widget.LinearLayout(s);
    box.setOrientation(android.widget.LinearLayout.VERTICAL);
    android.widget.EditText search = new android.widget.EditText(s);
    search.setHint("搜索变量名…");
    search.setTextSize(12.5f);
    search.setSingleLine(true);
    box.addView(search, new android.widget.LinearLayout.LayoutParams(
            android.view.ViewGroup.LayoutParams.MATCH_PARENT,
            android.view.ViewGroup.LayoutParams.WRAP_CONTENT));
    android.widget.ListView lv = new android.widget.ListView(s);
    box.addView(lv, new android.widget.LinearLayout.LayoutParams(
            android.view.ViewGroup.LayoutParams.MATCH_PARENT, s.dp(360)));
    java.util.ArrayList<String> filtered = new java.util.ArrayList<>(list);
    android.widget.ArrayAdapter<String> adapter =
            new android.widget.ArrayAdapter<>(s,
                    android.R.layout.simple_list_item_1) {
        @Override
        public View getView(int position, View convertView,
                android.view.ViewGroup parent) {
            View v = super.getView(position, convertView, parent);
            if (v instanceof android.widget.TextView) {
                ((android.widget.TextView) v).setTextSize(12.5f);
            }
            return v;
        }
    };
    Runnable[] refill = new Runnable[1];
    refill[0] = () -> {
        adapter.clear();
        String q = search.getText().toString().trim();
        for (String n : filtered) {
            String val = snapshot.containsKey(n)
                    ? previewValue(snapshot.get(n)) : "（内置/实时取值）";
            adapter.add((com.zdjl.auto.util.VarUtils.isBuiltin(n) ? "⚙ " : "{{ ") + n
                    + (com.zdjl.auto.util.VarUtils.isBuiltin(n) ? "" : " }}")
                    + "    =    " + val);
        }
        adapter.notifyDataSetChanged();
    };
    Runnable[] refilter = new Runnable[1];
    refilter[0] = () -> {
        String q = search.getText().toString().trim();
        filtered.clear();
        for (String n : list) {
            if (q.isEmpty() || n.contains(q)) {
                filtered.add(n);
            }
        }
        refill[0].run();
    };
    lv.setAdapter(adapter);
    lv.setOnItemClickListener((parent, view, position, id) -> {
        if (position < 0 || position >= filtered.size()) {
            return;
        }
        String ph = "{{" + filtered.get(position) + "}}";
        int start = Math.max(0, target.getSelectionStart());
        int end = Math.max(start, target.getSelectionEnd());
        target.getText().replace(
                Math.min(start, target.length()),
                Math.min(end, target.length()), ph);
        target.requestFocus();
        target.setSelection(start + ph.length());
    });
    search.addTextChangedListener(new android.text.TextWatcher() {
        @Override public void beforeTextChanged(CharSequence c,
                int a, int b, int d) { }
        @Override public void onTextChanged(CharSequence c,
                int a, int b, int d) { }
        @Override public void afterTextChanged(android.text.Editable e) {
            refilter[0].run();
        }
    });
    refilter[0].run();
    // v2.24.97 Service 无窗口 token：必须走悬浮窗类型通道显示
    s.showOverlayDialog(new android.app.AlertDialog.Builder(s)
            .setTitle("插入变量")
            .setView(box)
            .setNegativeButton("取消", null)
            .create());
}

void showImageActionChooser() {
    s.cfgMenuMode = true;
    if (s.cfgCondRowView != null) {
        s.cfgCondRowView.setVisibility(LinearLayout.GONE);
    }
    if (s.cfgListenRowView != null) {
        s.cfgListenRowView.setVisibility(LinearLayout.GONE);
    }
    if (s.cfgParamBox == null || s.configAction == null) {
        return;
    }
    s.cfgParamBox.removeAllViews();
    boolean color = s.configAction != null
            && s.configAction.getType() == Action.ActionType.FIND_COLOR;
    String[] acts = color ? Action.COLOR_ACTIONS : Action.IMAGE_ACTIONS;
    s.cfgParamBox.addView(s.makeHintText("选择匹配成功后执行"));
    int current = s.dlgNodeAction != null ? s.dlgNodeAction : 0;
    for (int i = 0; i < acts.length; i++) {
        final int idx = i;
        TextView row = s.makeMenuRow(acts[i]);
        if (idx == current) {
            row.setTextColor(0xFF3D6BFB);
        }
        row.setOnClickListener(v -> {
            s.dlgNodeAction = idx;
            s.buildNodeConfigDialog();
        });
        s.cfgParamBox.addView(row);
    }
}

    /** 变量值单行预览：换行显示为 ⏎，超长截断。 */
    private static String previewValue(String value) {
        String v = value == null ? "" : value.replace("\n", "⏎");
        return v.length() > 40 ? v.substring(0, 40) + "…" : v;
    }
}
