package com.zdjl.auto.service;

import android.app.AlertDialog;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import com.zdjl.auto.R;
import com.zdjl.auto.model.Action;
import com.zdjl.auto.util.Prefs;
import android.view.MotionEvent;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ScrollView;

/** 屏幕拾取协作者（架构#6 自 FloatingService 析出）。 */
class FloatingPick {
    final FloatingService s;

    FloatingPick(FloatingService s) {
        this.s = s;
    }

void startCoordinatePick(Action.ActionType type) {
    if (s.pickRoot != null) {
        return;
    }
    s.pickType = type;
    s.pickHaveFirst = false;
    s.pickPlaced = false;
    s.stashPanel();

    FrameLayout root = new FrameLayout(s);
    root.setBackgroundColor(0x26000000);

    // 顶部提示条 + 取消
    LinearLayout tipBar = new LinearLayout(s);
    tipBar.setOrientation(LinearLayout.HORIZONTAL);
    tipBar.setGravity(Gravity.CENTER_VERTICAL);
    tipBar.setPadding(s.dp(16), s.dp(10), s.dp(8), s.dp(10));
    GradientDrawable tipBg = new GradientDrawable();
    tipBg.setColor(0xE6222A2E);
    tipBg.setCornerRadii(new float[]{0, 0, 0, 0, s.dp(12), s.dp(12), s.dp(12), s.dp(12)});
    tipBar.setBackground(tipBg);

    s.pickTipText = new TextView(s);
    s.pickTipText.setText(s.pickMultiMode
            ? "依次点选多个位置：＋加入该点 ←撤销 ✓完成"
            : type == Action.ActionType.SWIPE
            ? "按住拖动选起点，松手定格；✓确认 ←重选；状态栏从屏幕内拖入"
            : "按住拖动选点，松手定格；✓确认 ←重选；状态栏从屏幕内拖入");
    s.pickTipText.setTextColor(0xFFFFFFFF);
    s.pickTipText.setTextSize(13);
    LinearLayout.LayoutParams tipLp = new LinearLayout.LayoutParams(
            0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
    s.pickTipText.setLayoutParams(tipLp);
    tipBar.addView(s.pickTipText);

    // v2.33.5 多点拾取去掉顶部「取消」按钮：✓ 空点列时视为取消退出
    if (!s.pickMultiMode) {
        TextView cancel = new TextView(s);
        cancel.setText("取消");
        cancel.setTextColor(0xFF3DDC84);
        cancel.setTextSize(13);
        cancel.setPadding(s.dp(16), s.dp(8), s.dp(8), s.dp(8));
        cancel.setOnClickListener(v -> s.cancelPick());
        tipBar.addView(cancel);
    }

    // v2.33.5 多点拾取去掉顶部「取消」按钮：✓ 空点列时视为取消退出
    // v2.33.6 多点拾取整个顶部提示条取消：底部 ← 即为取消/关闭拾取
    if (!s.pickMultiMode) {
        root.addView(tipBar, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT));
    }

    s.pickMarkLayer = new FrameLayout(s);
    root.addView(s.pickMarkLayer, new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT));

    // v2.32.0 实时预览拆成三个独立元素：白点/竖线精确对准坐标，
    // 气泡单独钳制在屏幕内避免边缘被裁
    s.pickLiveDot = new View(s);
    GradientDrawable dotBg = new GradientDrawable();
    dotBg.setShape(GradientDrawable.OVAL);
    dotBg.setColor(0xFFFFFFFF);
    s.pickLiveDot.setBackground(dotBg);
    s.pickMarkLayer.addView(s.pickLiveDot, new FrameLayout.LayoutParams(
            s.dp(10), s.dp(10)));
    s.pickLiveLine = new View(s);
    s.pickLiveLine.setBackgroundColor(0xB3C6D8FF);
    s.pickMarkLayer.addView(s.pickLiveLine, new FrameLayout.LayoutParams(
            s.dp(3), s.dp(90)));
    s.pickLiveBubble = new TextView(s);
    s.pickLiveBubble.setTextColor(0xFF1F2933);
    s.pickLiveBubble.setTextSize(34);
    s.pickLiveBubble.setGravity(Gravity.CENTER);
    s.pickLiveBubble.setPadding(s.dp(18), s.dp(10), s.dp(18), s.dp(10));
    GradientDrawable bubBg = new GradientDrawable();
    bubBg.setCornerRadius(s.dp(30));
    bubBg.setColor(0xE6E8EBF0);
    s.pickLiveBubble.setBackground(bubBg);
    s.pickMarkLayer.addView(s.pickLiveBubble,
            new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT));
    s.hideLivePick();

    // v2.30.7 底部确认栏：← 重选 / ✓ 确认
    s.pickConfirmBar = new LinearLayout(s);
    s.pickConfirmBar.setOrientation(LinearLayout.HORIZONTAL);
    s.pickConfirmBar.setGravity(Gravity.CENTER);
    FrameLayout.LayoutParams cbLp = new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM);
    cbLp.setMargins(0, 0, 0, s.dp(28));
    root.addView(s.pickConfirmBar, cbLp);
    TextView redo = new TextView(s);
    redo.setText("←");
    redo.setTextColor(0xFFFFFFFF);
    redo.setTextSize(20);
    redo.setGravity(Gravity.CENTER);
    GradientDrawable redoBg = new GradientDrawable();
    redoBg.setShape(GradientDrawable.OVAL);
    redoBg.setColor(0x99222A2E);
    redo.setBackground(redoBg);
    redo.setOnClickListener(v -> {
        // v2.33.6 多点模式：← 改为取消拾取并关闭拾取界面
        if (s.pickMultiMode) {
            s.cancelPick();
            return;
        }
        s.pickConfirmBar.setVisibility(View.GONE);
    });
    LinearLayout.LayoutParams redoLp = new LinearLayout.LayoutParams(
            s.dp(52), s.dp(52));
    redoLp.setMargins(s.dp(28), 0, 0, 0);
    s.pickConfirmBar.addView(redo, redoLp);
    // v2.33.2 多点模式专用：把当前指针位置加入点列
    if (s.pickMultiMode) {
        TextView plus = new TextView(s);
        plus.setText("＋");
        plus.setTextColor(0xFFFFFFFF);
        plus.setTextSize(22);
        plus.setGravity(Gravity.CENTER);
        GradientDrawable plusBg = new GradientDrawable();
        plusBg.setShape(GradientDrawable.OVAL);
        plusBg.setColor(0xFF26A69A);
        plus.setBackground(plusBg);
        plus.setOnClickListener(v -> {
            if (!s.pickPlaced) {
                s.toast("请先拖动放置取点指针");
                return;
            }
            s.pickMultiList.add(new int[]{s.pickPendX, s.pickPendY});
            s.addPickMark(s.pickPendX, s.pickPendY);
            s.pickConfirmBar.setVisibility(View.GONE);
            s.pickPlaced = false;
            s.hideLivePick();
            s.toast("已加入第 " + s.pickMultiList.size() + " 点 ("
                    + s.pickPendX + "," + s.pickPendY + ")");
        });
        LinearLayout.LayoutParams plusLp = new LinearLayout.LayoutParams(
                s.dp(52), s.dp(52));
        s.pickConfirmBar.addView(plus, plusLp);
    }
    TextView ok = new TextView(s);
    ok.setText("✓");
    ok.setTextColor(0xFFFFFFFF);
    ok.setTextSize(20);
    ok.setGravity(Gravity.CENTER);
    GradientDrawable okBg = new GradientDrawable();
    okBg.setShape(GradientDrawable.OVAL);
    okBg.setColor(0xFF3D6BFB);
    ok.setBackground(okBg);
    ok.setOnClickListener(v -> {
        // v2.33.2 多点模式：完成 → 多点坐标写回对话框
        if (s.pickMultiMode) {
            if (s.pickMultiList.isEmpty()) {
                // v2.33.5 顶部「取消」已移除：空点列点 ✓ 视为取消退出
                s.toast("未拾取任何点，已退出多点拾取");
                s.cancelPick();
                return;
            }
            s.finishMultiPick();
            return;
        }
        s.pickConfirmBar.setVisibility(View.GONE);
        s.hideLivePick();
        s.onPickTouched(s.pickPendX, s.pickPendY);
    });
    LinearLayout.LayoutParams okLp = new LinearLayout.LayoutParams(
            s.dp(52), s.dp(52));
    okLp.setMargins(s.dp(24), 0, s.dp(28), 0);
    s.pickConfirmBar.addView(ok, okLp);
    s.pickConfirmBar.setVisibility(View.GONE);
    // v2.33.6 多点模式底部三键（←取消 ＋加点 ✓完成）全程可见
    if (s.pickMultiMode) {
        s.pickConfirmBar.setVisibility(View.VISIBLE);
    }

    final float[] down = new float[2];
    root.setOnTouchListener((v, event) -> {
        // v2.31.3 参考 TouchTool：点选后，在屏幕任意位置滑动按增量
        // 调整指针（相对移动，指针不跳到手指）；原地点击重选
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                s.pickConfirmBar.setVisibility(View.GONE);
                s.pickLastX = s.pickAbsX(event, root);
                s.pickLastY = s.pickAbsY(event, root);
                s.pickMoved = false;
                if (!s.pickPlaced) {
                    // v2.33.2 多点模式保留已加入的点标记，仅单点模式重选时清除
                    if (!s.pickMultiMode) {
                        for (int i = s.pickMarkLayer.getChildCount() - 1;
                                i >= 0; i--) {
                            View c = s.pickMarkLayer.getChildAt(i);
                            if ("mark".equals(c.getTag())) {
                                s.pickMarkLayer.removeView(c);
                            }
                        }
                    }
                    s.pickCurX = (int) s.pickAbsX(event, root);
                    s.pickCurY = (int) s.pickAbsY(event, root);
                    s.pickPlaced = true;
                    s.updateLivePick(s.pickCurX, s.pickCurY);
                }
                return true;
            case MotionEvent.ACTION_MOVE:
                float dx = s.pickAbsX(event, root) - s.pickLastX;
                float dy = s.pickAbsY(event, root) - s.pickLastY;
                if (dx == 0 && dy == 0) {
                    return true;
                }
                s.pickMoved = true;
                s.pickLastX = s.pickAbsX(event, root);
                s.pickLastY = s.pickAbsY(event, root);
                if (s.pickPlaced) {
                    // 相对调整：指针按滑动增量移动
                    int[] scr = s.screenSize();
                    s.pickCurX = Math.max(0, Math.min(
                            (int) (s.pickCurX + dx), scr[0] - 1));
                    s.pickCurY = Math.max(0, Math.min(
                            (int) (s.pickCurY + dy), scr[1] - 1));
                    s.updateLivePick(s.pickCurX, s.pickCurY);
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (s.pickPlaced && !s.pickMoved) {
                    // 原地点击：重选（清除指针重新点选）
                    s.pickPlaced = false;
                    s.hideLivePick();
                    s.pickConfirmBar.setVisibility(View.GONE);
                    return true;
                }
                if (s.pickPlaced) {
                    s.pickConfirmBar.setVisibility(View.VISIBLE);
                }
                return true;
            default:
                return true;
        }
    });

    // v2.31.4 无障碍覆盖层：层级在状态栏之上，可直接点选/滑动状态栏
    WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                    | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                    | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            android.graphics.PixelFormat.TRANSLUCENT);
    // v2.31.8 对齐 TouchTool：允许延伸进刘海/状态栏切槽，才能收到该区域触摸
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        lp.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams
                        .LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
    }
    lp.gravity = Gravity.TOP | Gravity.START;

    // v2.31.4 TYPE_ACCESSIBILITY_OVERLAY 必须用无障碍服务的 token 添加
    android.view.WindowManager addWm = s.pickWm();
    addWm.addView(root, lp);
    s.pickRoot = root;
}

void showPickAnalysis() {
    FrameLayout root = s.ensureAddDialogWindow();
    if (root == null) {
        return;
    }
    root.removeAllViews();
    LinearLayout card = new LinearLayout(s);
    card.setOrientation(LinearLayout.VERTICAL);
    card.setPadding(s.dp(16), s.dp(14), s.dp(16), s.dp(14));
    GradientDrawable bg = new GradientDrawable();
    bg.setCornerRadii(new float[]{s.dp(18), s.dp(18), s.dp(18), s.dp(18), 0, 0, 0, 0});
    bg.setColor(0xF21F2428);
    card.setBackground(bg);
    card.setClickable(true);

    LinearLayout ttlRow = new LinearLayout(s);
    ttlRow.setOrientation(LinearLayout.HORIZONTAL);
    ttlRow.setGravity(Gravity.CENTER_VERTICAL);
    TextView ttl = new TextView(s);
    ttl.setText("布局分析");
    ttl.setTextColor(0xFFECEFF1);
    ttl.setTextSize(14);
    ttl.setTypeface(null, android.graphics.Typeface.BOLD);
    ttlRow.addView(ttl, new LinearLayout.LayoutParams(0,
            LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
    TextView close = new TextView(s);
    close.setText("关闭");
    close.setTextColor(0xFFECEFF1);
    close.setTextSize(12);
    close.setGravity(Gravity.CENTER);
    GradientDrawable closeBg = new GradientDrawable();
    closeBg.setCornerRadius(s.dp(8));
    closeBg.setColor(0xFF3A4048);
    close.setBackground(closeBg);
    close.setPadding(s.dp(12), s.dp(5), s.dp(12), s.dp(5));
    close.setOnClickListener(v -> {
        // v2.24.15：关闭面板保留当前分析高亮（如「可点击」），想清除高亮点列表里的「关闭」项
        s.closeAddDialog();
    });
    ttlRow.addView(close);
    card.addView(ttlRow);

    // v2.24.16：分析条件位掩码表（下标 i = 特征位 i-1；可多选，AND 组合）
    String[][] items = {
            {"关闭", "清除高亮，恢复红框", "0"},
            {"全部节点", "显示当前屏幕内全部可见节点边框", "1"},
            {"可点击", "仅显示可点击节点边框", "2"},
            {"叶子节点", "仅显示没有子节点的末端节点边框", "4"},
            {"可输入", "仅显示可输入/可编辑节点边框", "8"},
            {"有文本", "仅显示带文本的节点边框", "16"},
            {"控件描述", "仅显示带 contentDescription 的节点", "32"},
            {"控件身份", "仅显示带 viewId 资源名的节点", "64"},
            {"可长按", "仅显示可长按节点边框", "128"},
            {"可滑动", "仅显示可滑动节点边框", "256"},
            {"可双击", "无独立标志，与可点击一致", "512"},
            {"可聚焦", "仅显示可聚焦节点边框", "1024"}
    };
    // v2.18.5：打开面板那一刻冻结页面控件快照（此后分析不再重读）
    ZdjlAccessibilityService svc = ZdjlAccessibilityService.get();
    if (s.pickSnapshot == null && svc != null) {
        // v2.18.6：读树偶发撞上 ROM 残缺快照，重试几次取最大结果
        int best = 0;
        for (int t = 0; t < 4 && best < 20; t++) {
            java.util.List<ZdjlAccessibilityService.NodeSnap> snap =
                    svc.snapshotAnalysisNodes();
            if (snap != null && snap.size() > best) {
                s.pickSnapshot = snap;
                best = snap.size();
            }
            if (best < 20 && t < 3) {
                try {
                    Thread.sleep(120);
                } catch (InterruptedException ignored) {
        // G18: 静默吞异常改为留痕，线上问题可查
        android.util.Log.w("ZdjlIgnored", "FloatingService InterruptedException: " + ignored);
    }
            }
        }
        if (s.pickSnapshot != null) {
            s.pickAnalysisCounts = svc.analysisScanFrom(s.pickSnapshot, 0).second;
        }
    }
    // v2.18.8：拾取时已预采样的话，这里只需补算计数
    if (s.pickSnapshot != null && s.pickAnalysisCounts == null && svc != null) {
        s.pickAnalysisCounts = svc.analysisScanFrom(s.pickSnapshot, 0).second;
    }
    for (int i = 0; i < items.length; i++) {
        final int idx = i;
        int bit = i - 1; // 特征位（-1=关闭行）
        int count = i >= 1
                && s.pickAnalysisCounts != null
                && s.pickAnalysisCounts.length > bit
                ? s.pickAnalysisCounts[bit] : 0;
        LinearLayout row = new LinearLayout(s);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(s.dp(12), s.dp(8), s.dp(12), s.dp(8));
        GradientDrawable rowBg = new GradientDrawable();
        rowBg.setCornerRadius(s.dp(10));
        rowBg.setColor(0xFF262B31);
        boolean active = i == 0
                ? s.pickAnalysisMode == 0
                : bit < 32 && (s.pickAnalysisMode & (1 << bit)) != 0;
        if (active) {
            rowBg.setStroke(s.dp(2), 0xFF3D6BFB);
        }
        row.setBackground(rowBg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = s.dp(8);
        row.setLayoutParams(lp);
        TextView l1 = new TextView(s);
        l1.setText(items[i][0] + (active && i > 0 ? "  ✓" : ""));
        l1.setTextColor(0xFFECEFF1);
        l1.setTextSize(12.5f);
        l1.setTypeface(null, android.graphics.Typeface.BOLD);
        TextView l2 = new TextView(s);
        l2.setText(items[i][1] + " · " + count + " 个节点");
        l2.setTextColor(0xFF78909C);
        l2.setTextSize(10.5f);
        row.addView(l1);
        row.addView(l2);
        row.setOnClickListener(v -> {
            // v2.24.16：多选——点击切换该特征位（关闭行=清空）
            int newMask = idx == 0 ? 0
                    : s.pickAnalysisMode ^ (1 << (idx - 1));
            s.applyPickAnalysis(newMask);
            showPickAnalysis();
        });
        card.addView(row);
    }

    FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT);
    cardLp.gravity = Gravity.BOTTOM;
    root.addView(card, cardLp);
}

void showPickHitMenu() {
    // v2.24.9：菜单窗口会抢焦点，冻结拾取层框线防止被清空
    s.pickFramesFrozen = true;
    FrameLayout root = s.ensureAddDialogWindow();
    if (root == null) {
        return;
    }
    root.removeAllViews();
    LinearLayout card = new LinearLayout(s);
    card.setOrientation(LinearLayout.VERTICAL);
    card.setPadding(s.dp(6), s.dp(6), s.dp(6), s.dp(6));
    GradientDrawable bg = new GradientDrawable();
    bg.setCornerRadius(s.dp(14));
    bg.setColor(0xF21F2428);
    card.setBackground(bg);
    card.setClickable(true);

    String[] names = {"节点摘要", "布局分析", "节点候选", "选择器策略"};
    int[] dotColors = {0xFF4FC3F7, 0xFFBA68C8, 0xFF4DB6AC, 0xFFFFB300};
    java.util.List<LinearLayout> rows = new java.util.ArrayList<>();
    for (int mi = 0; mi < names.length; mi++) {
        LinearLayout row = new LinearLayout(s);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(s.dp(12), 0, s.dp(12), 0);
        row.setMinimumHeight(s.dp(38));
        row.setBackground(s.darkRowBg());
        TextView dot = new TextView(s);
        dot.setText("●");
        dot.setTextColor(dotColors[mi]);
        dot.setTextSize(8);
        row.addView(dot);
        TextView tv = new TextView(s);
        tv.setText(names[mi]);
        tv.setTextColor(0xFFECEFF1);
        tv.setTextSize(12.5f);
        tv.setPadding(s.dp(8), 0, 0, 0);
        row.addView(tv);
        card.addView(row, new LinearLayout.LayoutParams(
                s.dp(168), s.dp(38)));
        rows.add(row);
    }
    rows.get(0).setOnClickListener(v -> s.showPickNodeInfo());
    rows.get(1).setOnClickListener(v -> showPickAnalysis());
    rows.get(2).setOnClickListener(v -> s.showPickCandidates());
    rows.get(3).setOnClickListener(v -> showPickStrategy());

    // 确认（绿）/ 取消（红字）按钮行，照官方配色
    LinearLayout btnRow = new LinearLayout(s);
    btnRow.setOrientation(LinearLayout.HORIZONTAL);
    btnRow.setPadding(s.dp(4), s.dp(6), s.dp(4), s.dp(2));
    TextView ok = new TextView(s);
    ok.setText("确认");
    ok.setTextColor(0xFFFFFFFF);
    ok.setTextSize(13);
    ok.setGravity(Gravity.CENTER);
    GradientDrawable okBg = new GradientDrawable();
    okBg.setCornerRadius(s.dp(10));
    okBg.setColor(0xFF2E9E5B);
    ok.setBackground(okBg);
    TextView cancel = new TextView(s);
    cancel.setText("重选");
    cancel.setTextColor(0xFFE57373);
    cancel.setTextSize(13);
    cancel.setGravity(Gravity.CENTER);
    cancel.setBackground(s.darkRowBg());
    LinearLayout.LayoutParams okLp = new LinearLayout.LayoutParams(0, s.dp(36), 1f);
    okLp.rightMargin = s.dp(6);
    ok.setLayoutParams(okLp);
    cancel.setLayoutParams(new LinearLayout.LayoutParams(0, s.dp(36), 1f));
    btnRow.addView(ok);
    btnRow.addView(cancel);
    card.addView(btnRow);

    ok.setOnClickListener(v -> {
        s.closeAddDialog();
        s.applyPickSelection();
    });
    cancel.setOnClickListener(v -> {
        s.closeAddDialog();
        // v2.24.11：重选=放弃当前命中，留在拾取层继续点选
        s.nodePickHitRect = null;
        s.pickSelNode = null;
        s.pickFramesFrozen = false;
        if (s.nodePickOverlay != null) {
            s.nodePickOverlay.invalidate();
        }
    });
    // v2.24.11：退出拾取按钮（原顶部「取消」移入菜单窗口）
    TextView exit = new TextView(s);
    exit.setText("退出拾取");
    exit.setTextColor(0xFFB0BEC5);
    exit.setTextSize(12);
    exit.setGravity(Gravity.CENTER);
    exit.setBackground(s.darkRowBg());
    LinearLayout.LayoutParams exitLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, s.dp(32));
    exitLp.topMargin = s.dp(6);
    exit.setLayoutParams(exitLp);
    exit.setOnClickListener(v -> {
        s.closeAddDialog();
        s.cancelNodePick();
    });
    card.addView(exit);
    // v2.24.13：忽略此控件——把选中控件的框加入忽略列表，不再绘制
    TextView ignore = new TextView(s);
    ignore.setText("忽略此控件");
    ignore.setTextColor(0xFFFFB300);
    ignore.setTextSize(12);
    ignore.setGravity(Gravity.CENTER);
    ignore.setBackground(s.darkRowBg());
    LinearLayout.LayoutParams igLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, s.dp(32));
    igLp.topMargin = s.dp(6);
    ignore.setLayoutParams(igLp);
    ignore.setOnClickListener(v -> {
        android.graphics.Rect ir = s.pickFeatRect != null
                && !s.pickFeatRect.isEmpty()
                ? new android.graphics.Rect(s.pickFeatRect)
                : s.nodePickHitRect;
        if (ir != null && !ir.isEmpty()) {
            if (!s.pickIgnoreRects.contains(ir)) {
                s.pickIgnoreRects.add(new android.graphics.Rect(ir));
            }
            s.toast("已忽略该控件框（可累计多个）");
        }
        s.closeAddDialog();
        s.nodePickHitRect = null;
        s.pickSelNode = null;
        s.pickFramesFrozen = false;
        if (s.nodePickOverlay != null) {
            s.nodePickOverlay.invalidate();
        }
    });
    card.addView(ignore);

    FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT);
    cardLp.gravity = Gravity.BOTTOM | Gravity.END;
    cardLp.rightMargin = s.dp(14);
    cardLp.bottomMargin = s.dp(120);
    root.addView(card, cardLp);
}

void showPickStrategy() {
    android.view.accessibility.AccessibilityNodeInfo node = s.pickSelNode;
    if (node == null && !s.strategyFromConfig) {
        s.toast("未选中控件");
        return;
    }
    // v2.18.10：直接用命中瞬间冻结的特征（重读失效节点会得到空值）
    String text = s.pickFeatText == null ? "" : s.pickFeatText;
    String desc = s.pickFeatDesc;
    String vid = s.pickFeatId;
    String cls = s.pickFeatClass;
    int depth = s.pickFeatDepth;

    // 每条策略：0名称 1预览 2matchType 3value 4idRes 5cls 6desc 7depth 8pkg(-1不限/包名可空)
    java.util.List<String[]> list = new java.util.ArrayList<>();
    if (!text.isEmpty() && vid != null) {
        list.add(new String[]{"文字 + 控件ID（推荐）",
                "文字=" + s.cut10(text) + " · ID=" + s.cut10(vid),
                "0", text, vid, null, null, "-1", null});
    }
    if (!text.isEmpty()) {
        list.add(new String[]{"仅文字",
                "文字=" + s.cut10(text) + " · 深度不限",
                "0", text, null, null, null, "-1", null});
    }
    if (vid != null) {
        list.add(new String[]{"仅控件ID",
                "ID=" + s.cut10(vid) + " · 同类控件都能命中",
                "3", vid, null, null, null, "-1", null});
    }
    if (!text.isEmpty() && cls != null) {
        list.add(new String[]{"文字 + 类名",
                "文字=" + s.cut10(text) + " · 类名=" + s.cut10(cls),
                "0", text, null, cls, null, "-1", null});
    }
    if (desc != null) {
        list.add(new String[]{"仅描述",
                "描述=" + s.cut10(desc),
                "2", desc, null, null, null, "-1", null});
    }
    if (!text.isEmpty()) {
        list.add(new String[]{"文字 + 深度",
                "文字=" + s.cut10(text) + " · 深度=" + depth + "（防同名）",
                "0", text, null, null, null, String.valueOf(depth), null});
    }
    // v2.24.17：控件路径（根到目标的类名链，第 10 槽传 path）
    if (s.pickFeatPath != null) {
        list.add(new String[]{"控件路径",
                "路径=" + s.cut10(s.pickFeatPath),
                "0", "", null, null, null, "-1", null, s.pickFeatPath});
    }
    // v2.24.17：文本正则（数字转 \d+，动态内容也能匹配）
    if (!text.isEmpty()) {
        String rx = s.textToLooseRegex(text);
        if (rx != null && !rx.equals(text)) {
            list.add(new String[]{"文本正则（动态文字）",
                    "正则=" + s.cut10(rx),
                    "5", rx, null, null, null, "-1", null});
        }
    }
    // v2.24.17：ID + 类名（比仅 ID 更严格）
    if (vid != null && cls != null) {
        list.add(new String[]{"ID + 类名",
                "ID=" + s.cut10(vid) + " · 类名=" + s.cut10(cls),
                "3", "", vid, cls, null, "-1", null});
    }
    // 兜底：任何节点至少有类名/深度，全特征组合永远可用
    {
        StringBuilder pv = new StringBuilder();
        if (!text.isEmpty()) {
            pv.append("文字=").append(s.cut10(text)).append(" · ");
        }
        if (vid != null) {
            pv.append("ID=").append(s.cut10(vid)).append(" · ");
        }
        if (cls != null) {
            pv.append("类名=").append(s.cut10(cls)).append(" · ");
        }
        if (desc != null) {
            pv.append("描述=").append(s.cut10(desc)).append(" · ");
        }
        pv.append("深度=").append(depth);
        // v2.20.0：最严格组合带上包名，避免匹配到别的窗口里的同名控件
        String pkgC = s.pickFeatPkg == null ? "" : s.pickFeatPkg;
        list.add(new String[]{"全特征组合（最严格）", pv.toString(),
                "0", text, vid, cls, desc, String.valueOf(depth), pkgC});
    }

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

    LinearLayout ttlRow = new LinearLayout(s);
    ttlRow.setOrientation(LinearLayout.HORIZONTAL);
    ttlRow.setGravity(Gravity.CENTER_VERTICAL);
    TextView ttl = new TextView(s);
    ttl.setText("选择器策略");
    ttl.setTextColor(0xFFECEFF1);
    ttl.setTextSize(14);
    ttl.setTypeface(null, android.graphics.Typeface.BOLD);
    ttlRow.addView(ttl, new LinearLayout.LayoutParams(0,
            LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
    TextView back = new TextView(s);
    back.setText("返回");
    back.setTextColor(0xFF4FC3F7);
    back.setTextSize(12);
    back.setPadding(s.dp(10), s.dp(4), 0, s.dp(4));
    back.setOnClickListener(v -> {
        if (s.strategyFromConfig) {
            s.strategyFromConfig = false;
            s.closeAddDialog();
            s.buildNodeConfigDialog();
        } else {
            showPickHitMenu();
        }
    });
    ttlRow.addView(back);
    card.addView(ttlRow);

    ScrollView sc = new ScrollView(s);
    sc.setVerticalScrollBarEnabled(false);
    LinearLayout box = new LinearLayout(s);
    box.setOrientation(LinearLayout.VERTICAL);
    String[][] items = list.toArray(new String[0][]);
    for (int i = 0; i < items.length; i++) {
        final String[] st = items[i];
        LinearLayout row = new LinearLayout(s);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(s.dp(12), s.dp(8), s.dp(12), s.dp(8));
        row.setBackground(s.darkRowBg());
        TextView l1 = new TextView(s);
        l1.setText(st[0]);
        l1.setTextColor(0xFFECEFF1);
        l1.setTextSize(12.5f);
        l1.setTypeface(null, android.graphics.Typeface.BOLD);
        row.addView(l1);
        TextView l2 = new TextView(s);
        l2.setText(st[1]);
        l2.setTextColor(0xFF90A4AE);
        l2.setTextSize(10.5f);
        l2.setSingleLine(true);
        l2.setEllipsize(android.text.TextUtils.TruncateAt.END);
        row.addView(l2);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = s.dp(8);
        row.setOnClickListener(v -> s.applyStrategySt(st));
        box.addView(row, rlp);
    }
    // v2.24.20：已保存的自定义组合（直接套用当前冻结特征）
    for (Object[] cb : s.loadCustomStrategies()) {
        final String cname = (String) cb[0];
        final int cmask = (Integer) cb[1];
        LinearLayout cRow = new LinearLayout(s);
        cRow.setOrientation(LinearLayout.VERTICAL);
        cRow.setPadding(s.dp(12), s.dp(8), s.dp(12), s.dp(8));
        cRow.setBackground(s.darkRowBg());
        TextView t1 = new TextView(s);
        t1.setText("★ " + cname);
        t1.setTextColor(0xFFFFB300);
        t1.setTextSize(12.5f);
        t1.setTypeface(null, android.graphics.Typeface.BOLD);
        cRow.addView(t1);
        TextView t2 = new TextView(s);
        t2.setText(s.comboPreview(cmask));
        t2.setTextColor(0xFF90A4AE);
        t2.setTextSize(10.5f);
        t2.setSingleLine(true);
        t2.setEllipsize(android.text.TextUtils.TruncateAt.END);
        cRow.addView(t2);
        LinearLayout.LayoutParams crLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        crLp.topMargin = s.dp(8);
        cRow.setOnClickListener(v -> s.applyComboStrategy(cname, cmask));
        box.addView(cRow, crLp);
    }
    // v2.24.18：自定义组合入口（保存的特征组合，所有控件可引用）
    LinearLayout customRow = new LinearLayout(s);
    customRow.setOrientation(LinearLayout.VERTICAL);
    customRow.setPadding(s.dp(12), s.dp(8), s.dp(12), s.dp(8));
    customRow.setBackground(s.darkRowBg());
    TextView cl1 = new TextView(s);
    cl1.setText("＋ 自定义组合…");
    cl1.setTextColor(0xFFFFB300);
    cl1.setTextSize(12.5f);
    cl1.setTypeface(null, android.graphics.Typeface.BOLD);
    customRow.addView(cl1);
    TextView cl2 = new TextView(s);
    cl2.setText("勾选特征组合并命名，保存后任何控件拾取都能直接引用");
    cl2.setTextColor(0xFF78909C);
    cl2.setTextSize(10.5f);
    customRow.addView(cl2);
    LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT);
    clp.topMargin = s.dp(8);
    customRow.setOnClickListener(v -> s.showCustomStrategyBuilder());
    box.addView(customRow, clp);
    // v2.24.20：管理组合（重命名/删除）
    TextView mgrRow = new TextView(s);
    mgrRow.setText("管理组合…");
    mgrRow.setTextColor(0xFF90A4AE);
    mgrRow.setTextSize(11.5f);
    mgrRow.setGravity(Gravity.CENTER);
    mgrRow.setPadding(s.dp(12), s.dp(8), s.dp(12), s.dp(8));
    mgrRow.setBackground(s.darkRowBg());
    LinearLayout.LayoutParams mgrLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT);
    mgrLp.topMargin = s.dp(6);
    mgrRow.setOnClickListener(v -> s.showComboManager());
    box.addView(mgrRow, mgrLp);
    sc.addView(box);
    LinearLayout.LayoutParams scLp = new LinearLayout.LayoutParams(
            s.dp(268), s.dp(360));
    scLp.topMargin = s.dp(10);
    card.addView(sc, scLp);

    FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT);
    cardLp.gravity = Gravity.CENTER;
    root.addView(card, cardLp);
}

void startNodePick() {
    if (s.nodePickRoot != null) {
        return;
    }
    s.strategyFromConfig = false;
    ZdjlAccessibilityService service = ZdjlAccessibilityService.get();
    if (service == null) {
        s.toast("无障碍服务未连接");
        return;
    }
    // 关闭配置对话框窗口（保留 configAction/dlg* 暂存），面板收纳后进入拾取
    s.removeNodeConfigOverlayOnly();
    s.stashPanel();

    // v2.18.8：进入拾取模式立刻预采样布局分析快照。此刻焦点还在目标应用，
    // 控件树可读；等点「布局分析」再采样时面板悬浮窗已抢到焦点，
    // MIUI 会把非焦点窗口的子树藏起来，每次只能读到系统栏那 12 个节点。
    s.pickSnapshot = null;
    s.pickAnalysisCounts = null;
    final ZdjlAccessibilityService snapSvc = service;
    new Thread(() -> {
        try {
            java.util.List<ZdjlAccessibilityService.NodeSnap> snap =
                    snapSvc.snapshotAnalysisNodes();
            if (snap != null && !snap.isEmpty()) {
                s.pickSnapshot = snap;
            }
        } catch (Exception ignored) {
        // G18: 静默吞异常改为留痕，线上问题可查
        android.util.Log.w("ZdjlIgnored", "FloatingService Exception: " + ignored);
    }
    }, "pick-snap").start();

    FrameLayout root = new FrameLayout(s);
    root.setBackgroundColor(0x26000000);

    LinearLayout tipBar = new LinearLayout(s);
    tipBar.setOrientation(LinearLayout.HORIZONTAL);
    tipBar.setGravity(Gravity.CENTER_VERTICAL);
    tipBar.setPadding(s.dp(16), s.dp(10), s.dp(8), s.dp(10));
    GradientDrawable tipBg = new GradientDrawable();
    tipBg.setColor(0xE6222A2E);
    tipBg.setCornerRadii(new float[]{0, 0, 0, 0, s.dp(12), s.dp(12), s.dp(12), s.dp(12)});
    tipBar.setBackground(tipBg);

    TextView tip = new TextView(s);
    tip.setText("点击红框标出的控件");
    tip.setTextColor(0xFFFFFFFF);
    tip.setTextSize(13);
    LinearLayout.LayoutParams tipLp = new LinearLayout.LayoutParams(
            0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
    tip.setLayoutParams(tipLp);
    tipBar.addView(tip);
    // v2.24.13：「忽略」按钮已移入确认菜单（只忽略选中的控件框）
    // v2.24.11：顶部「取消」已移入确认菜单（「退出拾取」），顶栏只留提示文字
    // 提示条要避开状态栏：窗口已强制全屏（含状态栏），顶部内容需下移
    tipBar.setPadding(s.dp(16), s.getStatusBarHeight() + s.dp(10), s.dp(8), s.dp(10));
    LinearLayout topBox = new LinearLayout(s);
    topBox.setOrientation(LinearLayout.VERTICAL);
    topBox.addView(tipBar, new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT));
    s.nodePickDiag = new TextView(s);
    s.nodePickDiag.setTextColor(0xFF9ADBB2);
    s.nodePickDiag.setTextSize(10);
    s.nodePickDiag.setPadding(s.dp(16), s.dp(2), s.dp(16), s.dp(10));
    s.nodePickDiag.setText("诊断 初始化…");
    topBox.addView(s.nodePickDiag, new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT));
    root.addView(topBox, new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT));

    s.nodePickOverlay = s.new NodeRectOverlay();
    root.addView(s.nodePickOverlay, new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT));

    final float[] down = new float[2];
    root.setOnTouchListener((v, event) -> {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                down[0] = event.getRawX();
                down[1] = event.getRawY();
                return true;
            case MotionEvent.ACTION_UP:
                float dx = event.getRawX() - down[0];
                float dy = event.getRawY() - down[1];
                if (Math.abs(dx) > 24 || Math.abs(dy) > 24) {
                    return true;
                }
                s.onNodePickTouched((int) event.getRawX(), (int) event.getRawY());
                return true;
            default:
                return true;
        }
    });

    int type2 = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
            ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            : WindowManager.LayoutParams.TYPE_PHONE;
    // 显式按「整块物理屏」的尺寸布局（含状态栏与导航栏区域）：
    // 部分 ROM（MIUI/HyperOS）默认会把悬浮窗压在状态栏之下，
    // 导致画布 (0,0) 对应屏幕 (0,状态栏高)，红框整体偏移一个状态栏。
    // 注意 Service 的 displayMetrics 是扣除系统栏的可用区域，
    // 必须用 getRealSize 取物理屏全尺寸，否则底部导航栏区域盖不住。
    int[] real = s.getRealScreenSize();
    WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
            real[0],
            real[1],
            type2,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                    | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                    | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            android.graphics.PixelFormat.TRANSLUCENT);
    lp.gravity = Gravity.TOP | Gravity.START;
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        lp.layoutInDisplayCutoutMode = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                ? WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                : WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
    }
    s.windowManager.addView(root, lp);
    s.nodePickRoot = root;
}
}
