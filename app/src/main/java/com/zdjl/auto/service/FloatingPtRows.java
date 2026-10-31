package com.zdjl.auto.service;

import android.view.Gravity;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

import com.zdjl.auto.model.Action;

/**
 * v2.35.94 架构#1 拆分 FloatingService 第六批：坐标/取点/多点/链行编辑簇。
 * showCondChooser、坐标按钮行、取点行编辑（addPtRow/buildPtRows/syncPtsText）、
 * 多点行编辑（addMcRow/buildMcRows）、点击链（buildChainRows / fillChainRows /
 * fillChainRowsFromPts / chainToJson）、showCoordChooser、控件工厂
 * （makePickBtnRow/makeSpinner/makeTargetSpinner），约 730 行。
 * 对话框状态字段仍在 Service（与 fillConfigParams 共享），经 s.xxx 协作。
 */
final class FloatingPtRows {

    private final FloatingService s;

    FloatingPtRows(FloatingService s) {
        this.s = s;
    }

    /** 「执行条件」选择菜单：选条件类型后重建对话框，参数区出现对应输入项。 */
    void showCondChooser() {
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
        s.cfgParamBox.addView(s.makeHintText("选择运行条件（满足条件才执行，"
                + "出现类条件最多等待 5 秒，超时跳过该节点）"));
        int current = s.dlgCondType != null ? s.dlgCondType
                : s.configAction.getCondType();
        for (int i = 0; i < Action.COND_TYPES.length; i++) {
            final int idx = i;
            TextView row = s.makeMenuRow(Action.COND_TYPES[i]);
            if (idx == current) {
                row.setTextColor(0xFF3D6BFB);
            }
            row.setOnClickListener(v -> {
                s.dlgCondType = idx;
                s.buildNodeConfigDialog();
            });
            s.cfgParamBox.addView(row);
        }
    }

    /** 坐标按钮行：label + "坐标: x, y" 按钮，点击弹选择坐标菜单。 */
    View makeCoordButtonRow(String label, int x, int y, int slot) {
        LinearLayout row = s.makeConfigRow(label);
        TextView btn = new TextView(s);
        btn.setText(x > 0 || y > 0 ? ("坐标: " + x + "," + y) : "未设置 · 点击拾取");
        btn.setTextColor(0xDE000000);
        btn.setTextSize(12);
        btn.setGravity(Gravity.CENTER);
        btn.setBackground(s.boxBg());
        btn.setPadding(s.dp(14), s.dp(7), s.dp(14), s.dp(7));
        btn.setOnClickListener(v -> showCoordChooser(slot));
        row.addView(btn);
        return row;
    }

    /** v2.30.4 手动输入坐标模式的拾取按钮行；second 为「标签|slot」可选第二按钮。 */
    // ------------------------------------------------ v2.34.4 多点行编辑

    /** 序列化当前行（跳过空行）为 "x,y;x,y"；无有效点返回空串。 */
    String syncPtsText() {
        StringBuilder sb = new StringBuilder();
        for (EditText[] r : s.ptRows) {
            String x = r[0].getText().toString().trim();
            String y = r[1].getText().toString().trim();
            if (x.isEmpty() || y.isEmpty()) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append(';');
            }
            sb.append(x).append(',').append(y);
            // v2.34.9 多指点击滑动模式：追加 ">x2,y2"
            int mi = s.ptRows.indexOf(r);
            if (mi >= 0 && mi < s.mcFingers.size()
                    && s.mcFingers.get(mi).swipe) {
                McFinger mf = s.mcFingers.get(mi);
                String x2 = mf.x2.getText().toString().trim();
                String y2 = mf.y2.getText().toString().trim();
                if (!x2.isEmpty() && !y2.isEmpty()) {
                    sb.append('>').append(x2).append(',').append(y2);
                }
            }
        }
        return sb.toString();
    }

    /** v2.34.9 多指点击每指扩展：滑动终点/模式。 */
    static class McFinger {
        EditText x2;
        EditText y2;
        TextView modeBtn;
        View extra;
        boolean swipe;
    }

    /** v2.34.9 多指点击的手指扩展信息（与 s.ptRows 平行，仅 MULTI_CLICK 填充）。 */
    /** v2.34.9 多指点击面板：按下方式 / 分组 / 按压时长。 */

    /** v2.34.9 添加一根手指行（支持 按 / 滑 两种模式）。 */
    void addMcRow(int x1, int y1, int x2, int y2, boolean swipe) {
        if (s.cfgPtsBox == null) {
            return;
        }
        final EditText[] edits = new EditText[2];
        final McFinger mf = new McFinger();
        LinearLayout row = new LinearLayout(s);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(s.dp(4), s.dp(3), s.dp(4), s.dp(3));

        EditText xe = s.makeNumEdit(x1);
        xe.setTextSize(12);
        xe.setMinimumHeight(s.dp(38));
        xe.setPadding(s.dp(12), s.dp(8), s.dp(12), s.dp(8));
        EditText ye = s.makeNumEdit(y1);
        ye.setTextSize(12);
        ye.setMinimumHeight(s.dp(38));
        ye.setPadding(s.dp(12), s.dp(8), s.dp(12), s.dp(8));
        edits[0] = xe;
        edits[1] = ye;
        TextView xl = new TextView(s);
        xl.setText("X");
        xl.setTextColor(0x99000000);
        xl.setTextSize(12);
        row.addView(xl);
        LinearLayout.LayoutParams half =
                new LinearLayout.LayoutParams(0,
                        android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                        1f);
        half.setMargins(s.dp(2), 0, s.dp(2), 0);
        row.addView(xe, half);
        TextView yl = new TextView(s);
        yl.setText("Y");
        yl.setTextColor(0x99000000);
        yl.setTextSize(12);
        yl.setPadding(s.dp(6), 0, 0, 0);
        row.addView(yl);
        row.addView(ye, half);

        // 滑动终点 X2/Y2（仅滑动模式显示）
        LinearLayout extraBox = new LinearLayout(s);
        extraBox.setOrientation(LinearLayout.HORIZONTAL);
        extraBox.setGravity(Gravity.CENTER_VERTICAL);
        EditText xe2 = s.makeNumEdit(x2);
        xe2.setTextSize(12);
        xe2.setMinimumHeight(s.dp(38));
        xe2.setPadding(s.dp(12), s.dp(8), s.dp(12), s.dp(8));
        EditText ye2 = s.makeNumEdit(y2);
        ye2.setTextSize(12);
        ye2.setMinimumHeight(s.dp(38));
        ye2.setPadding(s.dp(12), s.dp(8), s.dp(12), s.dp(8));
        extraBox.addView(xe2, new LinearLayout.LayoutParams(0,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        extraBox.addView(ye2, new LinearLayout.LayoutParams(0,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        extraBox.setVisibility(swipe ? View.VISIBLE : View.GONE);
        mf.x2 = xe2;
        mf.y2 = ye2;
        mf.extra = extraBox;
        mf.swipe = swipe;

        // 模式切换：按 / 滑
        TextView modeBtn = new TextView(s);
        modeBtn.setText(swipe ? "滑" : "按");
        modeBtn.setTextColor(0xFF3D6BFB);
        modeBtn.setTextSize(12);
        modeBtn.setGravity(Gravity.CENTER);
        modeBtn.setBackground(s.boxBg());
        modeBtn.setPadding(s.dp(6), s.dp(4), s.dp(6), s.dp(4));
        modeBtn.setOnClickListener(v -> {
            mf.swipe = !mf.swipe;
            modeBtn.setText(mf.swipe ? "滑" : "按");
            extraBox.setVisibility(mf.swipe ? View.VISIBLE : View.GONE);
            s.ptsTextCache = syncPtsText();
        });
        mf.modeBtn = modeBtn;

        android.text.TextWatcher watcher = new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence c,
                    int a, int b, int d) { }
            @Override public void onTextChanged(CharSequence c,
                    int a, int b, int d) { }
            @Override public void afterTextChanged(
                    android.text.Editable e) {
                s.ptsTextCache = syncPtsText();
            }
        };
        xe.addTextChangedListener(watcher);
        ye.addTextChangedListener(watcher);
        xe2.addTextChangedListener(watcher);
        ye2.addTextChangedListener(watcher);

        // ◎ 行内定位拾取：写回本行起点
        TextView pick = new TextView(s);
        pick.setText("◎");
        pick.setTextColor(0xFF3D6BFB);
        pick.setTextSize(14);
        pick.setGravity(Gravity.CENTER);
        pick.setPadding(s.dp(8), 0, s.dp(8), 0);
        pick.setOnClickListener(v -> {
            final int idx = s.ptRows.indexOf(edits);
            if (idx < 0) {
                return;
            }
            s.ptsTextCache = syncPtsText();
            s.pickRowIndex = idx;
            s.pickForDialog = true;
            s.pickSlot = 1;
            s.removeNodeConfigOverlayOnly();
            s.stashPanel();
            s.startCoordinatePick(Action.ActionType.CLICK);
        });
        row.addView(modeBtn);
        row.addView(pick);

        // ⊖ 删除本行（至少保留一行）
        TextView del = new TextView(s);
        del.setText("⊖");
        del.setTextColor(0xFFEF5350);
        del.setTextSize(14);
        del.setGravity(Gravity.CENTER);
        del.setPadding(s.dp(8), 0, s.dp(8), 0);
        del.setOnClickListener(v -> {
            final int idx = s.ptRows.indexOf(edits);
            if (idx <= 0 && s.ptRows.size() <= 1) {
                xe.setText("0");
                ye.setText("0");
                return;
            }
            if (idx < 0) {
                return;
            }
            s.ptRows.remove(idx);
            if (idx < s.mcFingers.size()) {
            }
            s.cfgPtsBox.removeView(row);
            s.ptsTextCache = syncPtsText();
        });
        row.addView(del);

        s.cfgPtsBox.addView(row);
        s.ptRows.add(edits);
        s.ptsTextCache = syncPtsText();
    }

    /** v2.34.9 按文本重建多指行："x,y"=按，"x,y>x2,y2"=滑。 */
    void buildMcRows(String text) {
        if (s.cfgPtsBox == null) {
            return;
        }
        s.cfgPtsBox.removeAllViews();
        s.ptRows.clear();
        boolean any = false;
        if (text != null && text.contains(",")) {
            for (String pt : text.split(";")) {
                if (pt.trim().isEmpty()) {
                    continue;
                }
                boolean sw = pt.contains(">");
                String start = sw ? pt.split(">")[0] : pt;
                String end = sw ? pt.split(">")[1] : "0,0";
                String[] xy = start.trim().split(",");
                String[] exy = end.trim().split(",");
                if (xy.length >= 2 && exy.length >= 2) {
                    try {
                        addMcRow(Integer.parseInt(xy[0].trim()),
                                Integer.parseInt(xy[1].trim()),
                                Integer.parseInt(exy[0].trim()),
                                Integer.parseInt(exy[1].trim()), sw);
                        any = true;
                    } catch (NumberFormatException ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "FloatingService NumberFormatException: " + ignored);
        }
                }
            }
        }
        if (!any) {
            addMcRow(0, 0, 0, 0, false);
        }
    }

    /** 按文本重建点行。 */
    void buildPtRows(String text) {
        if (s.cfgPtsBox == null) {
            return;
        }
        s.cfgPtsBox.removeAllViews();
        s.ptRows.clear();
        java.util.ArrayList<int[]> pts = new java.util.ArrayList<>();
        if (text != null && text.contains(",")) {
            for (String pt : text.split(";")) {
                String[] xy = pt.trim().split(",");
                if (xy.length >= 2) {
                    try {
                        pts.add(new int[]{Integer.parseInt(xy[0].trim()),
                                Integer.parseInt(xy[1].trim())});
                    } catch (NumberFormatException ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "FloatingService NumberFormatException: " + ignored);
        }
                }
            }
        }
        if (pts.isEmpty()) {
            addPtRow(0, 0);
        } else {
            for (int[] p : pts) {
                addPtRow(p[0], p[1]);
            }
        }
    }

    /** 追加一个点行：X/Y 输入 + ◎定位拾取 + ⊖删除。 */
    void addPtRow(int x, int y) {
        if (s.cfgPtsBox == null) {
            return;
        }
        final EditText[] edits = new EditText[2];
        LinearLayout row = new LinearLayout(s);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(s.dp(4), s.dp(3), s.dp(4), s.dp(3));

        EditText xEdit = s.makeNumEdit(x);
        xEdit.setTextSize(12);
        xEdit.setHint("X");
        EditText yEdit = s.makeNumEdit(y);
        yEdit.setTextSize(12);
        yEdit.setHint("Y");
        // v2.34.5 输入框加高，避免过扁难点
        xEdit.setMinimumHeight(s.dp(38));
        xEdit.setPadding(s.dp(12), s.dp(8), s.dp(12), s.dp(8));
        yEdit.setMinimumHeight(s.dp(38));
        yEdit.setPadding(s.dp(12), s.dp(8), s.dp(12), s.dp(8));
        edits[0] = xEdit;
        edits[1] = yEdit;
        // v2.34.5 显式标注 X / Y
        TextView xLab = new TextView(s);
        xLab.setText("X");
        xLab.setTextColor(0x99000000);
        xLab.setTextSize(12);
        row.addView(xLab);
        LinearLayout.LayoutParams half =
                new LinearLayout.LayoutParams(0,
                        android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                        1f);
        half.setMargins(s.dp(2), 0, s.dp(2), 0);
        row.addView(xEdit, half);
        TextView yLab = new TextView(s);
        yLab.setText("Y");
        yLab.setTextColor(0x99000000);
        yLab.setTextSize(12);
        yLab.setPadding(s.dp(6), 0, 0, 0);
        row.addView(yLab);
        row.addView(yEdit, half);
        android.text.TextWatcher watcher = new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence c,
                    int a, int b, int d) { }
            @Override public void onTextChanged(CharSequence c,
                    int a, int b, int d) { }
            @Override public void afterTextChanged(
                    android.text.Editable e) {
                s.ptsTextCache = syncPtsText();
            }
        };
        xEdit.addTextChangedListener(watcher);
        yEdit.addTextChangedListener(watcher);

        // ◎ 行内定位拾取：拾取结果写回本行
        TextView pick = new TextView(s);
        pick.setText("◎");
        pick.setTextColor(0xFF3D6BFB);
        pick.setTextSize(14);
        pick.setGravity(Gravity.CENTER);
        pick.setPadding(s.dp(8), 0, s.dp(8), 0);
        pick.setOnClickListener(v -> {
            final int idx = s.ptRows.indexOf(edits);
            if (idx < 0) {
                return;
            }
            s.ptsTextCache = syncPtsText();
            s.pickRowIndex = idx;
            s.pickForDialog = true;
            s.pickSlot = 1;
            s.removeNodeConfigOverlayOnly();
            s.stashPanel();
            s.startCoordinatePick(Action.ActionType.CLICK);
        });
        row.addView(pick);

        // ⊖ 删除本行（至少保留一行）
        TextView del = new TextView(s);
        del.setText("⊖");
        del.setTextColor(0xFFEF5350);
        del.setTextSize(14);
        del.setGravity(Gravity.CENTER);
        del.setPadding(s.dp(8), 0, s.dp(8), 0);
        del.setOnClickListener(v -> {
            final int idx = s.ptRows.indexOf(edits);
            if (idx <= 0 && s.ptRows.size() <= 1) {
                // 仅剩一行时清空内容而不是删除
                xEdit.setText("0");
                yEdit.setText("0");
                return;
            }
            if (idx < 0) {
                return;
            }
            s.ptRows.remove(idx);
            s.cfgPtsBox.removeView(row);
            s.ptsTextCache = syncPtsText();
        });
        row.addView(del);

        s.cfgPtsBox.addView(row);
        s.ptRows.add(edits);
        s.ptsTextCache = syncPtsText();
    }

    /** v2.34.2 解析 "a-b" 或 "a" 区间，非法返回 null。 */
    static int[] parseRangeTxt(String t) {
        if (t == null || t.trim().isEmpty()) {
            return null;
        }
        try {
            String[] ab = t.trim().split("[~—-]");
            int a = Integer.parseInt(ab[0].trim());
            int b = ab.length > 1
                    ? Integer.parseInt(ab[1].trim()) : a;
            return new int[]{a, Math.max(a, b)};
        } catch (Exception e) {
            return null;
        }
    }

    /** v2.34.2 按多点坐标框内容生成链编辑行（每点默认沿用全局连击）。 */
    void buildChainRows() {
        if (s.cfgChainBox == null) {
            return;
        }
        String txt = s.ptsTextCache == null ? "" : s.ptsTextCache.trim();
        if (!txt.contains(",")) {
            s.toast("请先在多点坐标填入 x,y;x,y 或多点拾取");
            return;
        }
        java.util.ArrayList<int[]> pts = new java.util.ArrayList<>();
        for (String pt : txt.split(";")) {
            String[] xy = pt.trim().split(",");
            if (xy.length >= 2) {
                try {
                    pts.add(new int[]{Integer.parseInt(xy[0].trim()),
                            Integer.parseInt(xy[1].trim())});
                } catch (NumberFormatException ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "FloatingService NumberFormatException: " + ignored);
        }
            }
        }
        if (pts.isEmpty()) {
            s.toast("多点坐标格式不正确");
            return;
        }
        fillChainRowsFromPts(pts, null);
        s.toast("已生成 " + pts.size() + " 行，按需填写每点参数");
    }

    /** 从已有链 JSON 回显编辑行。 */
    void fillChainRows(String json) {
        try {
            org.json.JSONArray arr = new org.json.JSONArray(json);
            java.util.ArrayList<int[]> pts = new java.util.ArrayList<>();
            java.util.ArrayList<String[]> vals = new java.util.ArrayList<>();
            for (int i = 0; i < arr.length(); i++) {
                org.json.JSONObject o = arr.getJSONObject(i);
                pts.add(new int[]{o.optInt("x"), o.optInt("y")});
                int n1 = o.optInt("n1", 0), n2 = o.optInt("n2", 0);
                int g1 = o.optInt("g1", 0), g2 = o.optInt("g2", 0);
                vals.add(new String[]{
                        n1 > 0 ? (n2 > n1 ? n1 + "-" + n2
                                : String.valueOf(n1)) : "",
                        g1 > 0 ? (g2 > g1 ? g1 + "-" + g2
                                : String.valueOf(g1)) : ""});
            }
            fillChainRowsFromPts(pts, vals);
        } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "FloatingService Exception: " + ignored);
        }
    }

    /** 渲染链编辑行：每点一行「序号: x,y | 次数区间 | 间隔区间」。 */
    void fillChainRowsFromPts(java.util.ArrayList<int[]> pts,
                                      java.util.ArrayList<String[]> vals) {
        s.cfgChainBox.removeAllViews();
        s.chainPts.clear();
        s.chainEdits.clear();
        for (int i = 0; i < pts.size(); i++) {
            int[] p = pts.get(i);
            s.chainPts.add(p);
            LinearLayout row = new LinearLayout(s);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            TextView label = new TextView(s);
            label.setText((i + 1) + ": " + p[0] + "," + p[1]);
            label.setTextColor(0xFF555B63);
            label.setTextSize(11);
            label.setPadding(s.dp(4), 0, s.dp(4), 0);
            row.addView(label, new LinearLayout.LayoutParams(0,
                    android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1.2f));
            EditText nEdit = s.makeNumEdit(0);
            nEdit.setTextSize(11);
            nEdit.setHint("次数");
            if (vals != null) {
                nEdit.setText(vals.get(i)[0]);
            }
            row.addView(s.wrapWeight(nEdit));
            EditText gEdit = s.makeNumEdit(0);
            gEdit.setTextSize(11);
            gEdit.setHint("间隔");
            if (vals != null) {
                gEdit.setText(vals.get(i)[1]);
            }
            row.addView(s.wrapWeight(gEdit));
            s.cfgChainBox.addView(row);
            s.chainEdits.add(new EditText[]{nEdit, gEdit});
        }
    }

    /** v2.34.2 把链编辑行序列化为 JSON（空链返回 null）。 */
    String chainToJson() {
        if (s.chainPts.isEmpty() || s.chainPts.size() != s.chainEdits.size()) {
            return null;
        }
        org.json.JSONArray arr = new org.json.JSONArray();
        for (int i = 0; i < s.chainPts.size(); i++) {
            int[] p = s.chainPts.get(i);
            int[] n = s.parseRangeTxt(
                    s.chainEdits.get(i)[0].getText().toString());
            int[] g = s.parseRangeTxt(
                    s.chainEdits.get(i)[1].getText().toString());
            org.json.JSONObject o = new org.json.JSONObject();
            try {
                o.put("x", p[0]);
                o.put("y", p[1]);
                o.put("n1", n != null ? n[0] : 0);
                o.put("n2", n != null ? n[1] : 0);
                o.put("g1", g != null ? g[0] : 0);
                o.put("g2", g != null ? g[1] : 0);
            } catch (org.json.JSONException ignored) {
            }
            arr.put(o);
        }
        return arr.toString();
    }

    /** v2.34.2 点击节点：单点内容收进 s.cfgSingleBox（多点模式下整块隐藏）。 */
    void addToClickSingle(View v) {
        if (s.configAction != null
                && (s.configAction.getType() == Action.ActionType.CLICK
                || s.configAction.getType() == Action.ActionType.SHELL_CLICK)) {
            if (s.cfgSingleBox == null) {
                s.cfgSingleBox = new LinearLayout(s);
                s.cfgSingleBox.setOrientation(LinearLayout.VERTICAL);
                s.cfgParamBox.addView(s.cfgSingleBox);
            }
            s.cfgSingleBox.addView(v);
        } else {
            s.cfgParamBox.addView(v);
        }
    }

    /** v2.34.2 配置了点击链时隐藏全局连击行（链优先，避免两处配置冲突）。 */
    void updateTapBoxVis() {
        if (s.cfgTapBox == null) {
            return;
        }
        boolean chainOn = s.dlgClickMulti != null && s.dlgClickMulti == 1
                && !s.chainPts.isEmpty();
        s.cfgTapBox.setVisibility(chainOn ? View.GONE : View.VISIBLE);
    }

    /** v2.33.4 按「点击模式」显隐单点/多点区块。 */
    void updateClickModeVis() {
        updateTapBoxVis();
        boolean multi = s.dlgClickMulti != null && s.dlgClickMulti == 1;
        if (s.cfgSingleBox != null) {
            s.cfgSingleBox.setVisibility(multi ? View.GONE : View.VISIBLE);
        }
        if (s.cfgMultiBox != null) {
            s.cfgMultiBox.setVisibility(multi ? View.VISIBLE : View.GONE);
        }
    }

    View makePickBtnRow(String label, int slot, String second) {
        LinearLayout row = s.makeConfigRow(label);
        LinearLayout btns = new LinearLayout(s);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        TextView b1 = new TextView(s);
        b1.setText("点击拾取");
        b1.setTextColor(0xFF3D6BFB);
        b1.setTextSize(12);
        b1.setGravity(Gravity.CENTER);
        b1.setBackground(s.boxBg());
        b1.setPadding(s.dp(14), s.dp(7), s.dp(14), s.dp(7));
        b1.setOnClickListener(v -> showCoordChooser(slot));
        LinearLayout.LayoutParams p1 = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        p1.setMargins(s.dp(6), 0, 0, 0);
        btns.addView(b1, p1);
        if (second != null && second.contains("|")) {
            String lb = second.substring(0, second.indexOf('|'));
            int sl = Integer.parseInt(
                    second.substring(second.indexOf('|') + 1));
            TextView b2 = new TextView(s);
            b2.setText(lb);
            b2.setTextColor(0xFF3D6BFB);
            b2.setTextSize(12);
            b2.setGravity(Gravity.CENTER);
            b2.setBackground(s.boxBg());
            b2.setPadding(s.dp(14), s.dp(7), s.dp(14), s.dp(7));
            b2.setOnClickListener(v -> showCoordChooser(sl));
            LinearLayout.LayoutParams p2 = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            p2.setMargins(s.dp(6), 0, 0, 0);
            btns.addView(b2, p2);
        }
        row.addView(btns);
        return row;
    }

    /** 下拉选择器（条件跳转的运算符等）。 */
    Spinner makeSpinner(String[] items, int selection) {
        Spinner spinner = new Spinner(s, Spinner.MODE_DROPDOWN);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(s,
                android.R.layout.simple_spinner_item, items);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter);
        if (selection >= 0 && selection < items.length) {
            spinner.setSelection(selection);
        }
        return spinner;
    }

    /** 跳转目标下拉：首项"继续（默认下一步）"，其后为脚本各节点（序号 + 摘要）。 */
    Spinner makeTargetSpinner(int selection) {
        List<String> labels = new ArrayList<>();
        labels.add("继续（默认下一步）");
        if (s.editScript != null && s.editScript.getActions() != null) {
            List<Action> acts = s.editScript.getActions();
            for (int i = 0; i < acts.size(); i++) {
                labels.add("第 " + (i + 1) + " 步 · " + acts.get(i).getSummary());
            }
        }
        Spinner spinner = new Spinner(s, Spinner.MODE_DROPDOWN);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(s,
                android.R.layout.simple_spinner_item, labels);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter);
        int sel = selection >= 0 && selection < labels.size() ? selection : 0;
        spinner.setSelection(sel);
        return spinner;
    }

    /** 选择坐标菜单：屏幕上选取 / 输入坐标。 */
    void showCoordChooser(int slot) {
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

        TextView head = s.makeHintText("选择坐标");
        s.cfgParamBox.addView(head);

        TextView pick = s.makeMenuRow("屏幕上选取");
        pick.setOnClickListener(v -> {
            s.pickForDialog = true;
            s.pickSlot = slot;
            s.pickMultiMode = false;
            Action.ActionType type = s.configAction.getType();
            s.removeNodeConfigOverlayOnly();
            s.stashPanel();
            s.startCoordinatePick(type);
            s.toast("请点击屏幕上要拾取的位置");
        });
        s.cfgParamBox.addView(pick);

        // v2.33.2 多点拾取：仅点击节点提供，依次点选后写回多点坐标框
        if (s.configAction.getType() == Action.ActionType.CLICK
                || s.configAction.getType() == Action.ActionType.SHELL_CLICK) {
            TextView mpick = s.makeMenuRow("多点拾取（依次点选多个位置）");
            mpick.setOnClickListener(v -> {
                s.pickForDialog = true;
                s.pickSlot = slot;
                s.pickMultiMode = true;
                s.pickMultiList.clear();
                s.removeNodeConfigOverlayOnly();
                s.stashPanel();
                s.startCoordinatePick(Action.ActionType.CLICK);
            });
            s.cfgParamBox.addView(mpick);
        }

        TextView input = s.makeMenuRow("输入坐标");
        input.setOnClickListener(v -> {
            s.coordsInputMode = true;
            s.buildNodeConfigDialog();
        });
        s.cfgParamBox.addView(input);

        TextView back = s.makeMenuRow("返回");
        back.setOnClickListener(v -> {
            s.coordsInputMode = false;
            s.buildNodeConfigDialog();
        });
        s.cfgParamBox.addView(back);
    }
}
