package com.zdjl.auto.service;

import android.app.AlertDialog;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.Editable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.CompoundButton;
import android.widget.EditText;
import java.util.ArrayList;
import java.util.List;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.zdjl.auto.R;
import com.zdjl.auto.model.Action;
import com.zdjl.auto.util.Prefs;
import android.content.Intent;
import android.util.DisplayMetrics;
import android.widget.FrameLayout;
import android.widget.ImageView;
import com.zdjl.auto.ui.editor.ScriptEditActivity;

/** 脚本节点菜单/选择器协作者（架构#7 自 FloatingService 析出）。 */
class FloatingMenus {
    final FloatingService s;

    FloatingMenus(FloatingService s) {
        this.s = s;
    }

void showNodeLocDialog() {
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

    // 标题行：节点位置 + 从屏幕选择节点…
    LinearLayout ttlRow = new LinearLayout(s);
    ttlRow.setOrientation(LinearLayout.HORIZONTAL);
    ttlRow.setGravity(Gravity.CENTER_VERTICAL);
    TextView ttl = new TextView(s);
    ttl.setText("节点位置");
    ttl.setTextColor(0xDE000000);
    ttl.setTextSize(14);
    ttl.setTypeface(null, android.graphics.Typeface.BOLD);
    ttlRow.addView(ttl);
    TextView pickTv = new TextView(s);
    pickTv.setText("从屏幕选择节点…");
    pickTv.setTextColor(0xFF3D6BFB);
    pickTv.setTextSize(12);
    pickTv.setPadding(s.dp(10), s.dp(4), 0, s.dp(4));
    pickTv.setOnClickListener(v -> {
        s.closeAddDialog();
        s.startNodePick();
    });
    LinearLayout.LayoutParams pickLp = new LinearLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT);
    pickLp.leftMargin = s.dp(8);
    pickLp.weight = 1f;
    pickTv.setGravity(Gravity.END);
    ttlRow.addView(pickTv, pickLp);
    card.addView(ttlRow);

    // 可滚动表单区
    ScrollView sc = new ScrollView(s);
    LinearLayout body = new LinearLayout(s);
    body.setOrientation(LinearLayout.VERTICAL);
    sc.addView(body);

    final EditText[] edits = new EditText[6];
    String[] labels = {"节点文字", "节点ID", "节点类名", "节点描述", "应用包名", "节点深度"};
    String[] vals = {
            s.dlgMatchValue == null ? "" : s.dlgMatchValue,
            s.dlgNodeId == null ? "" : s.dlgNodeId,
            s.dlgNodeClass == null ? "" : s.dlgNodeClass,
            s.dlgNodeDesc == null ? "" : s.dlgNodeDesc,
            s.dlgNodePkg == null ? "" : s.dlgNodePkg,
            s.dlgNodeDepth == null ? "" : String.valueOf(s.dlgNodeDepth)
    };
    for (int i = 0; i < labels.length; i++) {
        LinearLayout row = s.makeConfigRow(labels[i]);
        EditText et = i == 5 ? s.makeNumEditSafe(vals[i]) : s.makeTextEdit(vals[i]);
        if (i == 5) {
            et.setHint("不填=不限");
        }
        edits[i] = et;
        row.addView(s.wrapWeight(et));
        body.addView(row);
    }
    LinearLayout.LayoutParams scLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, s.dp(300));
    card.addView(sc, scLp);

    TextView cancel = s.makeDialogButton("取消", false);
    TextView ok = s.makeDialogButton("确定", true);
    LinearLayout.LayoutParams bw = new LinearLayout.LayoutParams(0, s.dp(40), 1f);
    bw.rightMargin = s.dp(8);
    cancel.setLayoutParams(bw);
    ok.setLayoutParams(new LinearLayout.LayoutParams(0, s.dp(40), 1f));
    LinearLayout btnRow = new LinearLayout(s);
    btnRow.setOrientation(LinearLayout.HORIZONTAL);
    LinearLayout.LayoutParams btnRowLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT);
    btnRowLp.topMargin = s.dp(14);
    btnRow.setLayoutParams(btnRowLp);
    btnRow.addView(cancel);
    btnRow.addView(ok);
    card.addView(btnRow);

    cancel.setOnClickListener(v -> {
        // v2.22.1：取消返回控件识别配置窗口，而不是直接关闭
        s.closeAddDialog();
        s.buildNodeConfigDialog();
    });
    ok.setOnClickListener(v -> {
        String txt = edits[0].getText().toString().trim();
        s.dlgMatchValue = txt;
        s.dlgNodeId = edits[1].getText().toString().trim();
        s.dlgNodeClass = edits[2].getText().toString().trim();
        s.dlgNodeDesc = edits[3].getText().toString().trim();
        s.dlgNodePkg = edits[4].getText().toString().trim();
        String dStr = edits[5].getText().toString().trim();
        if (dStr.isEmpty()) {
            s.dlgNodeDepth = null;
        } else {
            try {
                s.dlgNodeDepth = Math.max(0, Integer.parseInt(dStr));
            } catch (NumberFormatException e) {
                s.toast("节点深度请输入数字");
                return;
            }
        }
        s.closeAddDialog();
        s.buildNodeConfigDialog();
    });

    FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(
            s.addDialogCardWidth(), FrameLayout.LayoutParams.WRAP_CONTENT);
    cardLp.gravity = Gravity.CENTER;
    root.addView(card, cardLp);
}

void showNodeMenu(Action a, int idx) {
    FrameLayout root = s.ensureAddDialogWindow();
    if (root == null) {
        return;
    }

    LinearLayout card = new LinearLayout(s);
    card.setOrientation(LinearLayout.VERTICAL);
    card.setPadding(s.dp(16), s.dp(14), s.dp(16), s.dp(14));
    card.setBackground(s.dialogCardBg());
    card.setClickable(true);
    card.setFocusable(true);
    card.setFocusableInTouchMode(true);

    TextView title = new TextView(s);
    title.setText("节点菜单");
    title.setTextColor(0xDE000000);
    title.setTextSize(14);
    title.setTypeface(null, android.graphics.Typeface.BOLD);
    title.setPadding(s.dp(4), 0, 0, s.dp(10));
    card.addView(title);

    // 节点头：类型色块 + 类型 + 摘要
    LinearLayout head = new LinearLayout(s);
    head.setOrientation(LinearLayout.HORIZONTAL);
    head.setGravity(Gravity.CENTER_VERTICAL);
    head.setPadding(s.dp(4), s.dp(2), s.dp(4), s.dp(10));
    GradientDrawable hbg = new GradientDrawable();
    hbg.setShape(GradientDrawable.OVAL);
    hbg.setColor(a.getType().getColor());
    View dot = new View(s);
    LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(s.dp(26), s.dp(26));
    dot.setLayoutParams(dotLp);
    dot.setBackground(hbg);
    head.addView(dot);
    LinearLayout hcol = new LinearLayout(s);
    hcol.setOrientation(LinearLayout.VERTICAL);
    LinearLayout.LayoutParams hcolLp = new LinearLayout.LayoutParams(
            0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
    hcolLp.leftMargin = s.dp(10);
    hcol.setLayoutParams(hcolLp);
    TextView ht = new TextView(s);
    ht.setText(a.getType().getLabel());
    ht.setTextColor(0xDE000000);
    ht.setTextSize(13);
    hcol.addView(ht);
    TextView hs = new TextView(s);
    hs.setText(a.getSummary());
    hs.setTextColor(0x8A000000);
    hs.setTextSize(10);
    hs.setMaxLines(1);
    hcol.addView(hs);
    head.addView(hcol);
    card.addView(head);

    // 菜单项（3 列，照官方排布；MD3 矢量图标）
    String[][] items = {
            {"ic_act_edit", "编辑", "edit"},
            {"ic_act_copy", "复制\n(插入到下一条)", "copyNext"},
            {"ic_act_copy", "复制\n(插入到最后)", "copyLast"},
            {"ic_act_copy", "复制到剪切板", "copyClip"},
            {"ic_act_paste", "从剪切板插入", "pasteClip"},
            {"ic_act_add", "插入新节点", "insertNew"},
            {"ic_act_repeat", "循环执行次数", "loopN"},
            {"ic_act_play", "执行节点", "runOne"},
            {a.isEnabled() ? "ic_act_block" : "ic_act_eye",
                    a.isEnabled() ? "禁用节点" : "启用节点", "toggle"},
            {"ic_act_swap", "移动到第n个节点", "moveN"},
            {"ic_act_delete", "删除节点", "del"},
    };
    for (int r = 0; r < items.length; r += 3) {
        LinearLayout gridRow = new LinearLayout(s);
        gridRow.setOrientation(LinearLayout.HORIZONTAL);
        gridRow.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        for (int c = 0; c < 3; c++) {
            LinearLayout cell = new LinearLayout(s);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER);
            cell.setPadding(s.dp(4), s.dp(8), s.dp(4), s.dp(8));
            LinearLayout.LayoutParams cellLp = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            cellLp.setMargins(s.dp(3), s.dp(3), s.dp(3), s.dp(3));
            cell.setLayoutParams(cellLp);
            GradientDrawable cellBg = new GradientDrawable();
            cellBg.setCornerRadius(s.dp(8));
            cellBg.setColor(s.MD3_SURFACE_VARIANT);
            cell.setBackground(cellBg);
            if (r + c < items.length) {
                int iconRes = s.getResources().getIdentifier(
                        items[r + c][0], "drawable", s.getPackageName());
                ImageView ic = new ImageView(s);
                ic.setImageResource(iconRes);
                ic.setLayoutParams(new LinearLayout.LayoutParams(
                        s.dp(20), s.dp(20)));
                cell.addView(ic);
                TextView lb = new TextView(s);
                lb.setText(items[r + c][1]);
                lb.setTextColor(0xDE000000);
                lb.setTextSize(9);
                lb.setGravity(Gravity.CENTER);
                lb.setMaxLines(2);
                cell.addView(lb);
                final String key = items[r + c][2];
                final int fidx = idx;
                cell.setOnClickListener(v -> {
                    s.closeAddDialog();
                    s.applyNodeMenu(key, a, fidx);
                });
            } else {
                cell.setVisibility(View.INVISIBLE);
            }
            gridRow.addView(cell);
        }
        card.addView(gridRow);
    }

    // 底部：执行（从此节点执行脚本）/ 关闭
    LinearLayout btnRow = new LinearLayout(s);
    btnRow.setOrientation(LinearLayout.HORIZONTAL);
    LinearLayout.LayoutParams btnRowLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT);
    btnRowLp.topMargin = s.dp(10);
    btnRow.setLayoutParams(btnRowLp);
    TextView run = s.makeDialogButton("执行（从此节点开始）", true);
    TextView closeB = s.makeDialogButton("关闭", false);
    run.setLayoutParams(new LinearLayout.LayoutParams(0, s.dp(40), 1f));
    LinearLayout.LayoutParams clLp = new LinearLayout.LayoutParams(
            0, s.dp(40), 1f);
    clLp.leftMargin = s.dp(8);
    closeB.setLayoutParams(clLp);
    run.setOnClickListener(v -> {
        s.closeAddDialog();
        s.persistEditScript(null, false);
        s.hidePanel();
        ScriptEngine.get(s).start(s.editScript, null, idx);
    });
    closeB.setOnClickListener(v -> s.closeAddDialog());
    btnRow.addView(run);
    btnRow.addView(closeB);
    card.addView(btnRow);

    FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(
            s.addDialogCardWidth(), FrameLayout.LayoutParams.WRAP_CONTENT);
    cardLp.gravity = Gravity.CENTER;
    root.addView(card, cardLp);
}

void renderEditNodes() {
    s.editNodesList.removeAllViews();
    if (s.editScript == null) {
        return;
    }
    List<Action> actions = s.editScript.getActions();
    if (s.batchMode) {
        s.editNodesList.addView(s.makeBatchBar(actions.size()));
    }
    for (int i = 0; i < actions.size(); i++) {
        final int idx = i;
        final Action a = actions.get(i);

        // 尾随操作：启停 + 删除（批量模式下隐藏，照官方）
        LinearLayout trailing = new LinearLayout(s);
        trailing.setOrientation(LinearLayout.HORIZONTAL);
        trailing.setGravity(Gravity.CENTER_VERTICAL);

        if (!s.batchMode) {
            ImageView eye = new ImageView(s);
            eye.setImageResource(a.isEnabled()
                    ? R.drawable.ic_act_eye : R.drawable.ic_act_eye_off);
            eye.setPadding(s.dp(8), s.dp(6), s.dp(4), s.dp(6));
            eye.setLayoutParams(new LinearLayout.LayoutParams(s.dp(30), s.dp(30)));
            eye.setOnClickListener(v -> {
                a.setEnabled(!a.isEnabled());
                s.persistEditScript(a.isEnabled() ? "已启用节点" : "已禁用节点");
                renderEditNodes();
            });
            trailing.addView(eye);

            ImageView del = new ImageView(s);
            del.setImageResource(R.drawable.ic_act_close);
            del.setPadding(s.dp(4), s.dp(6), s.dp(6), s.dp(6));
            del.setLayoutParams(new LinearLayout.LayoutParams(s.dp(30), s.dp(30)));
            del.setOnClickListener(v -> {
                s.editScript.getActions().remove(idx);
                s.persistEditScript("已删除节点", false);
                renderEditNodes();
            });
            trailing.addView(del);
        }

        // 行尾按钮：批量模式=拖动排序手柄（按住上下拖）；普通模式=节点菜单
        View grip;
        if (s.batchMode) {
            TextView h = new TextView(s);
            h.setText("≡");
            h.setTextColor(0x66000000);
            h.setTextSize(16);
            h.setPadding(10, 8, 12, 8);
            grip = h;
            trailing.addView(grip, 0);
        } else {
            ImageView m = new ImageView(s);
            m.setImageResource(R.drawable.ic_act_menu);
            m.setPadding(s.dp(6), s.dp(6), s.dp(6), s.dp(6));
            m.setLayoutParams(new LinearLayout.LayoutParams(s.dp(30), s.dp(30)));
            m.setOnClickListener(v -> showNodeMenu(a, idx));
            grip = m;
            trailing.addView(grip, 0);
        }

        View row = s.makeNodeRow(a, i, trailing);
        row.setAlpha(a.isEnabled() ? 1f : 0.42f);
        if (s.batchMode) {
            // 批量模式：行首圆形勾选框，点行=勾/取消
            TextView cb = new TextView(s);
            cb.setText(s.batchSel.contains(idx) ? "✓" : "");
            cb.setTextColor(0xFFFFFFFF);
            cb.setTextSize(11);
            cb.setGravity(Gravity.CENTER);
            GradientDrawable cbBg = new GradientDrawable();
            cbBg.setShape(GradientDrawable.OVAL);
            cbBg.setColor(s.batchSel.contains(idx)
                    ? 0xFF3DDC84 : 0x00000000);
            cbBg.setStroke(s.dp(2), 0xFF9AA4AE);
            cb.setBackground(cbBg);
            LinearLayout.LayoutParams cbLp = new LinearLayout.LayoutParams(
                    s.dp(18), s.dp(18));
            cbLp.rightMargin = s.dp(8);
            cb.setLayoutParams(cbLp);
            ((LinearLayout) row).addView(cb, 0);
            row.setOnClickListener(v -> {
                if (s.batchSel.contains(idx)) {
                    s.batchSel.remove(idx);
                } else {
                    s.batchSel.add(idx);
                }
                renderEditNodes();
            });
        } else {
            // 点击节点行 → 参数配置；长按 → 进入批量编辑
            row.setOnClickListener(v -> s.openNodeConfig(a, idx));
            row.setOnLongClickListener(v -> {
                s.batchMode = true;
                s.batchSel.clear();
                s.batchSel.add(idx);
                s.toast("已进入批量编辑，长按完成或点「完成编辑」退出");
                renderEditNodes();
                return true;
            });
        }
        // 只有批量模式的「≡」是拖动手柄；普通模式「⇆」是菜单按钮，
        // 不能绑拖动监听（其触摸事件会吞掉点击）
        if (s.batchMode) {
            s.attachNodeDrag(grip, row);
        }
        s.editNodesList.addView(row);
    }
    s.updatePanelHeight();
}

void showTypePickerDialog() {
    if (s.editScript == null) {
        return;
    }
    FrameLayout root = s.ensureAddDialogWindow();
    if (root == null) {
        return;
    }
    s.pickedType = null;

    // v2.37.82 选择功能弹窗引用快捷菜单弹窗样式：
    // 浅色大卡（白底 24dp 圆角、近全屏）+ 标题右上 ✕ + 搜索框过滤
    // + 分组白卡（组名 + 右侧折叠箭头）+ 每项「浅灰方块图标 + 名称」行式布局
    DisplayMetrics dm = s.getResources().getDisplayMetrics();

    LinearLayout card = new LinearLayout(s);
    card.setOrientation(LinearLayout.VERTICAL);
    card.setPadding(s.dp(20), s.dp(14), s.dp(20), s.dp(16));
    GradientDrawable cardBg = new GradientDrawable();
    cardBg.setCornerRadius(s.dp(24));
    cardBg.setColor(0xFFF6F7F9);   // 浅灰底，组卡纯白上浮（快捷菜单层次）
    card.setBackground(cardBg);
    card.setClickable(true);
    card.setFocusable(true);
    card.setFocusableInTouchMode(true);

    // 标题行：选择功能 + 右上 ✕
    FrameLayout titleRow = new FrameLayout(s);
    TextView title = new TextView(s);
    title.setText("选择功能");
    title.setTextColor(0xFF1A1C20);
    title.setTextSize(20);
    title.setTypeface(null, android.graphics.Typeface.BOLD);
    title.setGravity(Gravity.CENTER_VERTICAL);
    titleRow.addView(title, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, s.dp(40)));
    ImageView closeIc = new ImageView(s);
    closeIc.setImageResource(R.drawable.ic_act_close);
    closeIc.setColorFilter(0xFF1A1C20);
    closeIc.setScaleType(ImageView.ScaleType.FIT_CENTER);
    closeIc.setPadding(s.dp(9), s.dp(9), s.dp(9), s.dp(9));
    FrameLayout.LayoutParams clLp = new FrameLayout.LayoutParams(
            s.dp(36), s.dp(36), Gravity.END | Gravity.CENTER_VERTICAL);
    closeIc.setLayoutParams(clLp);
    closeIc.setOnClickListener(v -> s.closeAddDialog());
    titleRow.addView(closeIc);
    card.addView(titleRow, new LinearLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, s.dp(38)));

    // 搜索框：复用快捷菜单搜索框样式——高 50dp、大圆角、左放大镜、右扫码图标
    FrameLayout searchBox = new FrameLayout(s);
    GradientDrawable sbBg = new GradientDrawable();
    sbBg.setCornerRadius(s.dp(16));
    sbBg.setColor(0xFFF2F4F7);
    searchBox.setBackground(sbBg);
    searchBox.setPadding(s.dp(14), 0, s.dp(14), 0);
    ImageView searchIc = new ImageView(s);
    searchIc.setImageResource(R.drawable.ic_act_search);
    searchIc.setColorFilter(0xFF7A828D);
    searchIc.setScaleType(ImageView.ScaleType.FIT_CENTER);
    searchIc.setLayoutParams(new FrameLayout.LayoutParams(
            s.dp(20), s.dp(20), Gravity.START | Gravity.CENTER_VERTICAL));
    searchBox.addView(searchIc);
    EditText search = new EditText(s);
    search.setHint("搜索功能");
    search.setHintTextColor(0xFF9AA1AB);
    search.setTextColor(0xFF1A1C20);
    search.setTextSize(15);
    search.setBackground(null);
    search.setPadding(s.dp(30), 0, 0, 0);
    search.setSingleLine(true);
    search.setLayoutParams(new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, s.dp(50)));
    searchBox.addView(search);
    ImageView qrIc = new ImageView(s);
    qrIc.setImageResource(R.drawable.ic_act_qrcode);
    qrIc.setColorFilter(0xFF7A828D);
    qrIc.setScaleType(ImageView.ScaleType.FIT_CENTER);
    qrIc.setPadding(s.dp(2), s.dp(2), s.dp(2), s.dp(2));
    FrameLayout.LayoutParams qrLp = new FrameLayout.LayoutParams(
            s.dp(24), s.dp(24), Gravity.END | Gravity.CENTER_VERTICAL);
    qrIc.setLayoutParams(qrLp);
    qrIc.setOnClickListener(v -> s.toast("选择功能暂不支持扫码搜索"));
    searchBox.addView(qrIc);
    LinearLayout.LayoutParams sbLp = new LinearLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, s.dp(50));
    sbLp.topMargin = s.dp(10);
    card.addView(searchBox, sbLp);

    // 分组结构：组名 / 每项 {emoji, 名称, 类型}
    // v2.24.93 变量类节点整理：拆为 取值 / 加工 / 读写 三组，按流程排列
    // v2.35.13 修正：组名顺序必须与 items 完全一致
    String[] groupNames = {"基础功能", "手势点击", "系统控制", "文件 · 交互",
            "模拟操作", "识别",
            "变量 · 取值", "变量 · 加工", "变量 · 读写", "逻辑", "其他"};
    // v2.37.80 选择功能改 TouchTool 风格：方块 + 描边图标 + 下方名称
    // 每项 {图标名(对应 ic_act_*.xml), 名称, 类型}
    String[][][] items = {
            {{"rocket", "应用启停", "LAUNCH_APP"}, {"keyboard", "文字输入", "INPUT"},
                    {"hourglass", "延迟操作", "WAIT"}},
            {{"hand_click", "点击", "CLICK"}, {"terminal_2", "Shell点击", "SHELL_CLICK"},
                    {"hand_stop", "长按", "LONG_CLICK"},
                    {"swipe", "手势滑动", "SWIPE"}, {"route", "多点滑动", "GESTURE_PATH"},
                    {"target", "随机点击", "RANDOM_CLICK"},
                    {"hand-two-fingers", "多点触控", "MULTI_TOUCH"},
                    {"hand_finger", "多指点击", "MULTI_CLICK"}},
            // v2.35.8 系统控制：屏幕/声音/网络/按键/应用管理/设备信息
            {{"sun", "屏幕亮度", "SCREEN_BRIGHT"},
                    {"moon", "息屏亮屏", "SCREEN_POWER"},
                    {"rotate", "自动旋转", "AUTO_ROTATE"},
                    {"bulb", "手电筒", "FLASHLIGHT"},
                    {"player_play", "媒体控制", "MEDIA_CTRL"},
                    {"bell_off", "勿扰模式", "DND_MODE"},
                    {"bell", "铃声模式", "RINGER_MODE"},
                    {"wifi", "WiFi开关", "WIFI_SWITCH"},
                    {"antenna_bars_5", "流量开关", "DATA_SWITCH"},
                    {"plane", "飞行模式", "AIRPLANE_MODE"},
                    {"command", "系统按键", "SYS_KEY"},
                    {"rotate_2", "重启设备", "REBOOT_DEVICE"},
                    {"eraser", "清除应用数据", "CLEAR_APP_DATA"},
                    {"package", "安装卸载", "APP_INSTALL"},
                    {"player_stop", "强停应用", "FORCE_STOP"},
                    {"battery_4", "电量信息", "BATTERY_INFO"},
                    {"apps", "应用列表", "APP_LIST"}},
            // v2.35.9 文件 · 交互：文件管理 / 人机交互 / 网络
            {{"folder", "文件管理", "FILE_MGR"},
                    {"folder_open", "列目录", "LIST_DIR"},
                    {"file_text", "文件行读取", "FILE_LINES"},
                    {"file_zip", "压缩解压", "FILE_ZIP"},
                    {"help", "用户选择弹窗", "ASK_CHOICE"},
                    {"pencil", "用户输入弹窗", "ASK_INPUT"},
                    {"device-mobile-vibration", "振动", "VIBRATE"},
                    {"speakerphone", "语音播报", "TTS_SPEAK"},
                    {"bell_ringing", "发通知", "NOTIFY_SEND"},
                    {"activity", "网络诊断", "NET_DIAG"},
                    {"download", "下载文件", "DOWNLOAD_FILE"},
                    {"table", "Excel表格", "EXCEL_OP"}},
            {{"home", "桌面按键", "HOME"}, {"arrow_back", "返回按键", "BACK"},
                    {"volume", "音量/按键", "VOLUME"}},
            {{"photo", "图片识别", "FIND_IMAGE"}, {"hierarchy", "控件识别", "FIND_NODE"},
                    {"palette", "颜色识别", "FIND_COLOR"}, {"camera", "截图存文件", "SCREENSHOT_SAVE"},
                    {"scan", "文字识别", "OCR_TEXT"},
                    {"text_recognition", "找字点击", "OCR_FIND"}},
            // 变量 · 取值：把外部/系统数据读进变量
            {{"math_function", "设置变量", "SET_VAR"},
                    {"clock", "时间存变量", "TIME_VAR"},
                    {"dice", "随机存变量", "RANDOM_VAR"},
                    {"info_circle", "系统信息", "SYS_INFO"},
                    {"clipboard_text", "剪贴板存变量", "VAR_FROM_CLIPBOARD"},
                    {"file_import", "文件读变量", "VAR_FROM_FILE"},
                    {"inbox", "读通知栏", "NOTIFY_READ"}},
            // 变量 · 加工：对已有变量做计算/提取/转换
            {{"calculator", "公式计算", "CALC"},
                    {"braces", "JSON取值", "JSON_GET"},
                    {"regex", "正则提取", "REGEX_GET"},
                    {"letter_case", "文本处理", "STR_OP"},
                    {"list_details", "列表操作", "LIST_OP"},
                    {"book", "字典操作", "DICT_OP"}},
            // 变量 · 读写：把变量送到外部或整体备份
            {{"copy", "变量写剪贴板", "VAR_TO_CLIPBOARD"},
                    {"file_upload", "变量写文件", "VAR_TO_FILE"},
                    {"aperture", "变量快照", "VAR_SNAPSHOT"},
                    {"world", "HTTP请求", "HTTP"},
                    {"terminal", "Shell命令", "SHELL_CMD"}},
            {{"arrows-split-2", "条件跳转", "IF"},
                    {"rotate_clockwise", "循环开始", "LOOP_START"},
                    {"repeat", "遍历列表", "FOR_EACH"},
                    {"flag", "循环结束", "LOOP_END"},
                    {"arrow-bar-to-right", "跳出循环", "BREAK"},
                    {"alarm", "条件等待", "WAIT_COND"}},
            {{"message", "注释", "COMMENT"}, {"message_2", "提示", "TOAST"},
                    {"hourglass_high", "随机等待", "RANDOM_WAIT"}},
    };

    // 分组滚动区（固定卡片高度，weight=1 撑满）
    ScrollView contentScroll = new ScrollView(s);
    contentScroll.setVerticalScrollBarEnabled(false);
    LinearLayout inner = new LinearLayout(s);
    inner.setOrientation(LinearLayout.VERTICAL);
    contentScroll.addView(inner, new ScrollView.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT));

    // 记录全部选项行与组容器，选中态/折叠/搜索过滤统一刷新
    final List<LinearLayout> rowViews = new ArrayList<>();
    final List<FrameLayout> rowTiles = new ArrayList<>();
    final List<ImageView> rowIcons = new ArrayList<>();
    final List<TextView> rowNames = new ArrayList<>();
    final List<String> rowNameTexts = new ArrayList<>();
    final List<Integer> rowGroups = new ArrayList<>();
    final List<Action.ActionType> rowTypes = new ArrayList<>();
    final List<LinearLayout> groupCards = new ArrayList<>();
    final List<LinearLayout> groupGrids = new ArrayList<>();
    final List<ImageView> groupChevrons = new ArrayList<>();
    final boolean[] groupOpen = new boolean[groupNames.length];
    for (int g = 0; g < groupNames.length; g++) {
        groupOpen[g] = true;   // 默认全部展开（TouchTool 快捷菜单默认展开态）
    }

    // v2.37.83 对齐快捷菜单：每项灰色描述第二行 + 顶部「最近使用」区块
    String[][] descs = {
            {"LAUNCH_APP", "启动或关闭指定应用"}, {"INPUT", "向当前输入框填写文字"},
            {"WAIT", "暂停指定毫秒再继续"},
            {"CLICK", "点击指定坐标或控件"}, {"SHELL_CLICK", "通过 Shell 执行点击"},
            {"LONG_CLICK", "长按指定坐标或控件"},
            {"SWIPE", "沿路径滑动手势"}, {"GESTURE_PATH", "多个手指同时滑动"},
            {"RANDOM_CLICK", "在区域内随机取点点击"},
            {"MULTI_TOUCH", "同时多指触控操作"}, {"MULTI_CLICK", "多指同时点击不同位置"},
            {"SCREEN_BRIGHT", "调节屏幕亮度"}, {"SCREEN_POWER", "熄灭或点亮屏幕"},
            {"AUTO_ROTATE", "开关自动旋转"}, {"FLASHLIGHT", "开关手电筒"},
            {"MEDIA_CTRL", "播放/暂停/上一曲/下一曲"}, {"DND_MODE", "开关勿扰模式"},
            {"RINGER_MODE", "切换铃声/静音/振动"}, {"WIFI_SWITCH", "开关 WiFi"},
            {"DATA_SWITCH", "开关移动数据"}, {"AIRPLANE_MODE", "开关飞行模式"},
            {"SYS_KEY", "模拟系统按键"}, {"REBOOT_DEVICE", "重启手机"},
            {"CLEAR_APP_DATA", "清除指定应用数据"}, {"APP_INSTALL", "安装或卸载应用"},
            {"FORCE_STOP", "强制停止应用"}, {"BATTERY_INFO", "读取电池电量状态"},
            {"APP_LIST", "获取已安装应用列表"},
            {"FILE_MGR", "文件复制/移动/删除"}, {"LIST_DIR", "列出目录内容"},
            {"FILE_LINES", "按行读取文本文件"}, {"FILE_ZIP", "压缩或解压文件"},
            {"ASK_CHOICE", "弹出选项让用户选择"}, {"ASK_INPUT", "弹出输入框获取文字"},
            {"VIBRATE", "触发设备振动"}, {"TTS_SPEAK", "TTS 朗读文本"},
            {"NOTIFY_SEND", "发送系统通知"}, {"NET_DIAG", "ping/端口检测"},
            {"DOWNLOAD_FILE", "从 URL 下载保存"}, {"EXCEL_OP", "读写 Excel 表格"},
            {"HOME", "返回桌面主页"}, {"BACK", "模拟返回键"},
            {"VOLUME", "调节音量或媒体键"},
            {"FIND_IMAGE", "找图并返回坐标"}, {"FIND_NODE", "查找无障碍控件"},
            {"FIND_COLOR", "找指定颜色坐标"}, {"SCREENSHOT_SAVE", "截屏保存为文件"},
            {"OCR_TEXT", "OCR 提取屏幕文字"}, {"OCR_FIND", "识别文字并点击"},
            {"SET_VAR", "赋值或设置变量"}, {"TIME_VAR", "时间日期存入变量"},
            {"RANDOM_VAR", "随机数存入变量"}, {"SYS_INFO", "设备系统信息"},
            {"VAR_FROM_CLIPBOARD", "读剪贴板存变量"}, {"VAR_FROM_FILE", "读文件内容存变量"},
            {"NOTIFY_READ", "读取通知栏内容"},
            {"CALC", "计算数学表达式"}, {"JSON_GET", "从 JSON 提取字段"},
            {"REGEX_GET", "正则匹配提取文本"}, {"STR_OP", "截取/替换/分割文本"},
            {"LIST_OP", "列表增删改查"}, {"DICT_OP", "键值字典操作"},
            {"VAR_TO_CLIPBOARD", "变量写入剪贴板"}, {"VAR_TO_FILE", "变量写入文件"},
            {"VAR_SNAPSHOT", "备份/恢复全部变量"}, {"HTTP", "发送 HTTP 请求"},
            {"SHELL_CMD", "执行 Shell 命令"},
            {"IF", "满足条件时跳转"}, {"LOOP_START", "循环体开始"},
            {"FOR_EACH", "逐项遍历列表"}, {"LOOP_END", "循环体结束"},
            {"BREAK", "中断当前循环"}, {"WAIT_COND", "等待条件满足"},
            {"COMMENT", "备注说明"}, {"TOAST", "弹出轻提示"},
            {"RANDOM_WAIT", "随机延迟"},
    };
    final java.util.Map<String, String> descMap = new java.util.HashMap<>();
    for (String[] d : descs) {
        descMap.put(d[0], d[1]);
    }

    // 行构建器：浅灰方块图标 + 名称/描述两行（快捷菜单项样式），注册进选中刷新列表
    // g = 组索引用于搜索过滤归组；-1 表示「最近使用」等独立行
    final java.util.function.BiFunction<String[], Integer, LinearLayout> makeRow =
            (it, gIdx) -> {
        Action.ActionType t = Action.ActionType.valueOf(it[2]);

        LinearLayout row = new LinearLayout(s);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, s.dp(5), 0, s.dp(5));

        FrameLayout tile = new FrameLayout(s);
        GradientDrawable tileBg = new GradientDrawable();
        tileBg.setCornerRadius(s.dp(12));
        tileBg.setColor(0xFFF2F3F5);
        tile.setBackground(tileBg);
        ImageView icon = new ImageView(s);
        int rid = s.getResources().getIdentifier(
                "ic_act_" + it[0], "drawable", s.getPackageName());
        if (rid != 0) {
            icon.setImageResource(rid);
        }
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        icon.setColorFilter(0xFF49505C);
        icon.setPadding(s.dp(9), s.dp(9), s.dp(9), s.dp(9));
        tile.addView(icon, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        tile.setLayoutParams(new LinearLayout.LayoutParams(s.dp(40), s.dp(40)));
        row.addView(tile);

        LinearLayout txtCol = new LinearLayout(s);
        txtCol.setOrientation(LinearLayout.VERTICAL);
        TextView name = new TextView(s);
        name.setText(it[1]);
        name.setTextColor(0xFF24262B);
        name.setTextSize(14);
        name.setTypeface(null, android.graphics.Typeface.BOLD);
        txtCol.addView(name);
        TextView desc = new TextView(s);
        String ds = descMap.get(it[2]);
        desc.setText(ds == null ? "" : ds);
        desc.setTextColor(0xFF9AA1AB);
        desc.setTextSize(11);
        LinearLayout.LayoutParams dsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        dsLp.topMargin = s.dp(1);
        desc.setLayoutParams(dsLp);
        txtCol.addView(desc);
        LinearLayout.LayoutParams tcLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tcLp.leftMargin = s.dp(12);
        txtCol.setLayoutParams(tcLp);
        row.addView(txtCol);

        row.setOnClickListener(v -> {
            s.pickedType = t;
            for (int i = 0; i < rowTypes.size(); i++) {
                boolean sel = rowTypes.get(i) == s.pickedType;
                GradientDrawable bg =
                        (GradientDrawable) rowTiles.get(i).getBackground();
                bg.setColor(sel ? 0xFF3D6BFB : 0xFFF2F3F5);
                rowIcons.get(i).setColorFilter(sel ? 0xFFFFFFFF : 0xFF49505C);
                rowNames.get(i).setTextColor(sel ? 0xFF3D6BFB : 0xFF24262B);
            }
        });
        rowViews.add(row);
        rowTiles.add(tile);
        rowIcons.add(icon);
        rowNames.add(name);
        rowNameTexts.add(it[1]);
        rowGroups.add(gIdx);
        rowTypes.add(t);
        return row;
    };

    // 最近使用区块（快捷菜单同款：标题 + 暂无提示或最近项列表）
    LinearLayout recentCard = new LinearLayout(s);
    recentCard.setOrientation(LinearLayout.VERTICAL);
    GradientDrawable rcBg = new GradientDrawable();
    rcBg.setCornerRadius(s.dp(16));
    rcBg.setColor(0xFFFFFFFF);
    recentCard.setBackground(rcBg);
    LinearLayout.LayoutParams rcLp = new LinearLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT);
    rcLp.topMargin = s.dp(12);
    recentCard.setLayoutParams(rcLp);
    TextView rcHead = new TextView(s);
    rcHead.setText("最近使用");
    rcHead.setTextColor(0xFF1A1C20);
    rcHead.setTextSize(15);
    rcHead.setTypeface(null, android.graphics.Typeface.BOLD);
    rcHead.setPadding(s.dp(4), s.dp(8), s.dp(4), s.dp(2));
    recentCard.addView(rcHead);
    LinearLayout rcBody = new LinearLayout(s);
    rcBody.setOrientation(LinearLayout.VERTICAL);
    rcBody.setPadding(s.dp(4), 0, s.dp(4), s.dp(6));
    recentCard.addView(rcBody);
    String recentStr = Prefs.of(s, Prefs.SETTINGS)
            .getString("recent_actions", "");
    boolean hasRecent = false;
    if (!recentStr.isEmpty()) {
        for (String tn : recentStr.split(",")) {
            if (tn.isEmpty()) {
                continue;
            }
            outer:
            for (String[][] grp : items) {
                for (String[] it : grp) {
                    if (it[2].equals(tn)) {
                        rcBody.addView(makeRow.apply(it, -1));
                        hasRecent = true;
                        break outer;
                    }
                }
            }
        }
    }
    if (!hasRecent) {
        TextView empty = new TextView(s);
        empty.setText("暂无最近使用");
        empty.setTextColor(0xFF9AA1AB);
        empty.setTextSize(12);
        empty.setPadding(s.dp(4), s.dp(2), s.dp(4), s.dp(6));
        rcBody.addView(empty);
    }
    inner.addView(recentCard);

    for (int g = 0; g < groupNames.length; g++) {
        // 组卡：白色圆角卡片（浅灰底上浮）
        LinearLayout gCard = new LinearLayout(s);
        gCard.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable gCardBg = new GradientDrawable();
        gCardBg.setCornerRadius(s.dp(16));
        gCardBg.setColor(0xFFFFFFFF);
        gCard.setBackground(gCardBg);
        LinearLayout.LayoutParams gLp = new LinearLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT);
        gLp.topMargin = s.dp(10);
        gCard.setLayoutParams(gLp);

        // 组头：组名 + 右侧折叠箭头（点击折叠/展开）
        LinearLayout headRow = new LinearLayout(s);
        headRow.setGravity(Gravity.CENTER_VERTICAL);
        headRow.setPadding(s.dp(4), s.dp(8), s.dp(4), s.dp(8));
        TextView head = new TextView(s);
        head.setText(groupNames[g]);
        head.setTextColor(0xFF1A1C20);
        head.setTextSize(16);
        head.setTypeface(null, android.graphics.Typeface.BOLD);
        headRow.addView(head, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        ImageView chevron = new ImageView(s);
        chevron.setImageResource(R.drawable.ic_act_chevron_up);
        chevron.setColorFilter(0xFF7A828D);
        chevron.setScaleType(ImageView.ScaleType.FIT_CENTER);
        chevron.setLayoutParams(new LinearLayout.LayoutParams(s.dp(18), s.dp(18)));
        headRow.addView(chevron);
        groupChevrons.add(chevron);
        final int gi = g;
        headRow.setOnClickListener(v -> {
            groupOpen[gi] = !groupOpen[gi];
            LinearLayout grid = groupGrids.get(gi);
            grid.setVisibility(groupOpen[gi] ? View.VISIBLE : View.GONE);
            groupChevrons.get(gi).setRotation(groupOpen[gi] ? 0f : 180f);
        });
        gCard.addView(headRow);

        // 组体：行式列表（浅灰方块图标 + 名称）
        LinearLayout grid = new LinearLayout(s);
        grid.setOrientation(LinearLayout.VERTICAL);
        grid.setPadding(s.dp(4), 0, s.dp(4), s.dp(6));
        gCard.addView(grid);
        groupCards.add(gCard);
        groupGrids.add(grid);

        for (String[] it : items[g]) {
            grid.addView(makeRow.apply(it, g));
        }
        inner.addView(gCard);
    }
    card.addView(contentScroll, new LinearLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, 0, 1f));

    // 搜索过滤：非空时强制展开组并隐藏不匹配行/空组；空时恢复折叠状态
    final Runnable[] applyFilter = new Runnable[1];
    applyFilter[0] = () -> {
        String q = search.getText().toString().trim();
        boolean[] groupHas = new boolean[groupNames.length];
        for (int i = 0; i < rowViews.size(); i++) {
            boolean show = q.isEmpty() || rowNameTexts.get(i).contains(q);
            rowViews.get(i).setVisibility(show ? View.VISIBLE : View.GONE);
            int gg = rowGroups.get(i);
            if (show && gg >= 0) {
                groupHas[gg] = true;
            }
        }
        for (int g = 0; g < groupNames.length; g++) {
            boolean searchMode = !q.isEmpty();
            groupCards.get(g).setVisibility(
                    (!searchMode || groupHas[g]) ? View.VISIBLE : View.GONE);
            groupGrids.get(g).setVisibility(
                    (searchMode || groupOpen[g]) ? View.VISIBLE : View.GONE);
        }
    };
    search.addTextChangedListener(new TextWatcher() {
        @Override
        public void beforeTextChanged(CharSequence cs, int a, int b, int c) {
        }

        @Override
        public void onTextChanged(CharSequence cs, int a, int b, int c) {
        }

        @Override
        public void afterTextChanged(Editable ed) {
            applyFilter[0].run();
        }
    });

    // 底部 取消 / 确定（浅色风格，固定不随内容滚动）
    LinearLayout btnRow = new LinearLayout(s);
    btnRow.setOrientation(LinearLayout.HORIZONTAL);
    LinearLayout.LayoutParams btnRowLp = new LinearLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT);
    btnRowLp.topMargin = s.dp(12);
    btnRow.setLayoutParams(btnRowLp);

    TextView cancel = new TextView(s);
    cancel.setText("取消");
    cancel.setTextColor(0xFF24262B);
    cancel.setTextSize(13.5f);
    cancel.setGravity(Gravity.CENTER);
    GradientDrawable cancelBg = new GradientDrawable();
    cancelBg.setCornerRadius(s.dp(22));
    cancelBg.setColor(0xFFF1F2F5);
    cancel.setBackground(cancelBg);
    cancel.setLayoutParams(new LinearLayout.LayoutParams(0, s.dp(44), 1f));
    cancel.setOnClickListener(v -> s.closeAddDialog());
    btnRow.addView(cancel);

    TextView ok = new TextView(s);
    ok.setText("确定");
    ok.setTextColor(0xFFFFFFFF);
    ok.setTextSize(13.5f);
    ok.setTypeface(null, android.graphics.Typeface.BOLD);
    ok.setGravity(Gravity.CENTER);
    GradientDrawable okBg = new GradientDrawable();
    okBg.setCornerRadius(s.dp(22));
    okBg.setColor(0xFF3D6BFB);
    ok.setBackground(okBg);
    LinearLayout.LayoutParams okLp = new LinearLayout.LayoutParams(0, s.dp(44), 1f);
    okLp.leftMargin = s.dp(10);
    ok.setLayoutParams(okLp);
    ok.setOnClickListener(v -> {
        if (s.pickedType == null) {
            s.toast("请先选择一个功能");
            return;
        }
        // 记录最近使用（去重，最多 8 个）
        java.util.LinkedHashSet<String> rs = new java.util.LinkedHashSet<>();
        String oldStr = Prefs.of(s, Prefs.SETTINGS).getString("recent_actions", "");
        for (String tn : oldStr.split(",")) {
            if (!tn.isEmpty()) {
                rs.add(tn);
            }
        }
        rs.add(s.pickedType.name());
        StringBuilder sb = new StringBuilder();
        int n = 0;
        for (String tn : rs) {
            if (n++ >= 8) {
                break;
            }
            if (sb.length() > 0) {
                sb.append(',');
            }
            sb.append(tn);
        }
        Prefs.of(s, Prefs.SETTINGS).edit()
                .putString("recent_actions", sb.toString()).apply();
        s.createNodeAndConfigure(s.pickedType);
    });
    btnRow.addView(ok);

    card.addView(btnRow);

    // 尺寸：近全屏大卡（快捷菜单形态），上下留 22dp 边距，滚动区撑满
    int cardW = Math.min(dm.widthPixels - s.dp(24), s.dp(520));
    int cardH = (int) (dm.heightPixels * 0.88f);
    FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(cardW, cardH);
    cardLp.gravity = Gravity.CENTER;
    // 初始校准：让折叠/搜索视图状态与 groupOpen 严格一致
    applyFilter[0].run();
    root.addView(card, cardLp);
}

void showAddMenuDialog() {
    if (s.editScript == null) {
        return;
    }
    FrameLayout root = s.ensureAddDialogWindow();
    if (root == null) {
        return;
    }
    s.pickedType = null;

    LinearLayout card = new LinearLayout(s);
    card.setOrientation(LinearLayout.VERTICAL);
    card.setPadding(s.dp(18), s.dp(16), s.dp(18), s.dp(16));
    card.setBackground(s.dialogCardBg());
    card.setClickable(true);
    card.setFocusable(true);
    card.setFocusableInTouchMode(true);

    TextView title = new TextView(s);
    title.setText("选择菜单");
    title.setTextColor(0x8A000000);
    title.setTextSize(13);
    title.setPadding(s.dp(4), 0, 0, s.dp(10));
    card.addView(title);

    String[][] options = {
            {"添加单个节点", "single"},
            {"从剪切板插入", "clipboard"},
            {"继续录制", "record"},
    };
    for (String[] opt : options) {
        TextView row = new TextView(s);
        row.setText(opt[0]);
        row.setTextColor(0xDE000000);
        row.setTextSize(14);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setHeight(s.dp(44));
        row.setPadding(s.dp(12), 0, s.dp(12), 0);
        GradientDrawable rowBg = new GradientDrawable();
        rowBg.setCornerRadius(s.dp(8));
        rowBg.setColor(s.MD3_SURFACE_VARIANT);
        row.setBackground(rowBg);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, s.dp(44));
        rowLp.topMargin = s.dp(2);
        row.setLayoutParams(rowLp);
        row.setOnClickListener(v -> {
            s.pickedType = null;
            switch (opt[1]) {
                case "single":
                    showTypePickerDialog();
                    break;
                case "clipboard":
                    s.addNodeFromClipboard();
                    break;
                default:
                    // 继续录制：跳转应用内编辑页
                    s.closeAddDialog();
                    s.hidePanel();
                    Intent intent = new Intent(s, ScriptEditActivity.class);
                    intent.putExtra(ScriptEditActivity.EXTRA_SCRIPT_ID,
                            s.editScript.getId());
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    s.startActivity(intent);
                    break;
            }
        });
        card.addView(row);
    }

    TextView cancel = s.makeDialogButton("取消", false);
    LinearLayout.LayoutParams cancelLp = new LinearLayout.LayoutParams(s.dp(150), s.dp(40));
    cancelLp.gravity = Gravity.CENTER_HORIZONTAL;
    cancelLp.topMargin = s.dp(14);
    cancel.setLayoutParams(cancelLp);
    cancel.setOnClickListener(v -> s.closeAddDialog());
    card.addView(cancel);

    FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(
            s.addDialogCardWidth(), FrameLayout.LayoutParams.WRAP_CONTENT);
    cardLp.gravity = Gravity.CENTER;
    root.addView(card, cardLp);
}

void showComboManager() {
    FrameLayout root = s.ensureAddDialogWindow();
    if (root == null) {
        return;
    }
    root.removeAllViews();
    LinearLayout card = new LinearLayout(s);
    card.setOrientation(LinearLayout.VERTICAL);
    card.setPadding(s.dp(16), s.dp(12), s.dp(16), s.dp(16));
    GradientDrawable bg = new GradientDrawable();
    bg.setCornerRadius(s.dp(16));
    bg.setColor(0xF21F2428);
    card.setBackground(bg);
    card.setClickable(true);

    TextView ttl = new TextView(s);
    ttl.setText("管理组合");
    ttl.setTextColor(0xFFECEFF1);
    ttl.setTextSize(14);
    ttl.setTypeface(null, android.graphics.Typeface.BOLD);
    card.addView(ttl);

    ScrollView sc = new ScrollView(s);
    LinearLayout box = new LinearLayout(s);
    box.setOrientation(LinearLayout.VERTICAL);
    java.util.List<Object[]> combos = s.loadCustomStrategies();
    if (combos.isEmpty()) {
        TextView empty = new TextView(s);
        empty.setText("还没有保存的组合");
        empty.setTextColor(0xFF78909C);
        empty.setTextSize(12);
        empty.setPadding(0, s.dp(12), 0, s.dp(12));
        box.addView(empty);
    }
    for (Object[] cb : combos) {
        final String cname = (String) cb[0];
        final int cmask = (Integer) cb[1];
        LinearLayout row = new LinearLayout(s);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(s.dp(8), s.dp(6), s.dp(8), s.dp(6));
        row.setBackground(s.darkRowBg());
        TextView n = new TextView(s);
        n.setText(cname + "\n" + s.comboPreview(cmask));
        n.setTextColor(0xFFECEFF1);
        n.setTextSize(11.5f);
        row.addView(n, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView ren = new TextView(s);
        ren.setText("重命名");
        ren.setTextColor(0xFF4FC3F7);
        ren.setTextSize(11.5f);
        ren.setPadding(s.dp(10), s.dp(6), s.dp(10), s.dp(6));
        ren.setOnClickListener(v -> {
            // 行内改名：换成输入框 + 确定
            row.removeAllViews();
            EditText et = new EditText(s);
            et.setText(cname);
            et.setTextSize(12);
            et.setTextColor(0xFFECEFF1);
            et.setFocusableInTouchMode(true);
            et.requestFocus();
            row.addView(et, new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            TextView okR = new TextView(s);
            okR.setText("确定");
            okR.setTextColor(0xFF3DDC84);
            okR.setTextSize(12);
            okR.setPadding(s.dp(10), s.dp(6), 0, s.dp(6));
            okR.setOnClickListener(v2 -> {
                String nn = et.getText().toString().trim();
                if (!nn.isEmpty() && !nn.equals(cname)) {
                    java.util.List<Object[]> cs = s.loadCustomStrategies();
                    cs.removeIf(c -> ((String) c[0]).equals(cname)
                            || ((String) c[0]).equals(nn));
                    cs.add(new Object[]{nn, cmask});
                    s.saveCustomStrategies(cs);
                }
                showComboManager();
            });
            row.addView(okR);
        });
        row.addView(ren);
        TextView del = new TextView(s);
        del.setText("删除");
        del.setTextColor(0xFFE57373);
        del.setTextSize(11.5f);
        del.setPadding(s.dp(10), s.dp(6), 0, s.dp(6));
        del.setOnClickListener(v -> {
            java.util.List<Object[]> cs = s.loadCustomStrategies();
            cs.removeIf(c -> ((String) c[0]).equals(cname));
            s.saveCustomStrategies(cs);
            showComboManager();
        });
        row.addView(del);
        LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        rLp.topMargin = s.dp(8);
        box.addView(row, rLp);
    }
    sc.addView(box);
    LinearLayout.LayoutParams scLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, s.dp(360));
    scLp.topMargin = s.dp(10);
    card.addView(sc, scLp);

    TextView back = new TextView(s);
    back.setText("返回");
    back.setTextColor(0xFF4FC3F7);
    back.setTextSize(12.5f);
    back.setGravity(Gravity.CENTER);
    back.setPadding(0, s.dp(10), 0, 0);
    back.setOnClickListener(v -> s.showPickStrategy());
    card.addView(back);

    FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(
            s.addDialogCardWidth(), FrameLayout.LayoutParams.WRAP_CONTENT);
    cardLp.gravity = Gravity.CENTER;
    root.addView(card, cardLp);
}
}
