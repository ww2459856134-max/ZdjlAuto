package com.zdjl.auto.service;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import androidx.annotation.Nullable;

import com.google.android.material.bottomsheet.BottomSheetDragHandleView;

import com.zdjl.auto.R;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.color.MaterialColors;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * v2.37.41 节点拾取层：照抄 TouchTool NodePicker（float_picker_node.xml +
 * NodePicker.java / NodePickerPreview.java）——
 * ① 截屏做全屏底图（进拾取层前先截，画面不含拾取层自身）
 * ② 全部控件描边：可用节点（可点击/可输入/可长按/可滑动）粗框 colorPrimary，
 *    其余可见节点细线
 * ③ 点击选框：同一点连点在候选链（叶→根）间轮换（TT findNodeByTop 的
 *    cachedFindNodes 逻辑），选中画白框 + 控件 ID 标题
 * ④ 按钮组跟随选中框（TT buttonBox 两行）：返回/确认/详情 + 上/下/左/右/查看，
 *    位置照抄 selectNode 的内部/上方/下方三段式规则
 * ⑤ 详情展开底部节点树面板（TT bottomSheet）：拖动条 + 搜索框 + 树列表
 */
class NodePickView extends FrameLayout {

    /** 快照节点（TT NodeInfo 的精简版）：保留父/子引用供树导航。 */
    static final class PickNode {
        final Rect r = new Rect();
        final boolean[] f = new boolean[11];
        String text, desc, vid, cls;
        AccessibilityNodeInfo src;
        PickNode parent;
        final List<PickNode> children = new ArrayList<>();
        int depth;
        boolean visible;

        /** 可用节点：TT usable = 可点击/可输入/可长按/可滑动。 */
        boolean usable() {
            return f[1] || f[3] || f[7] || f[8];
        }
    }

    final FloatingService s;
    /** 截屏底图（进拾取层前冻结，画面里没有拾取层）。 */
    Bitmap shot;
    final List<PickNode> roots = new ArrayList<>();

    PickNode sel;
    /** 同点连点轮换的候选缓存（TT cachedFindNodes）。 */
    final List<PickNode> cached = new ArrayList<>();
    int lastTapX = -1, lastTapY = -1;

    final View markBox;
    final TextView idTitle;
    final LinearLayout buttonBox;
    final LinearLayout treePanel;
    ListView treeList;
    final TreeAdapter adapter = new TreeAdapter();

    final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Paint faintPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Paint analysisPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Paint bitmapPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);

    final int colorPrimary;
    final int colorOnPrimary;
    final int colorSurface;
    final int colorOnSurface;
    final int colorOnSurfaceVariant;
    final int colorSurfaceContainer;

    NodePickView(FloatingService svc, Context themeCtx) {
        super(themeCtx);
        s = svc;
        colorPrimary = color(com.google.android.material.R.attr.colorPrimary,
                0xFF4C5B9E);
        colorOnPrimary = color(com.google.android.material.R.attr.colorOnPrimary,
                0xFFFFFFFF);
        colorSurface = color(com.google.android.material.R.attr.colorSurface,
                0xFFF2F1F6);
        colorOnSurface = color(com.google.android.material.R.attr.colorOnSurface,
                0xFF1B1B1F);
        colorOnSurfaceVariant = color(
                com.google.android.material.R.attr.colorOnSurfaceVariant,
                0xFF49454F);
        colorSurfaceContainer = color(
                com.google.android.material.R.attr.colorSurfaceContainerHighest,
                0xFFE6E0E9);

        gridPaint.setStyle(Paint.Style.STROKE);
        gridPaint.setStrokeCap(Paint.Cap.ROUND);
        gridPaint.setStrokeJoin(Paint.Join.ROUND);
        faintPaint.setStyle(Paint.Style.STROKE);
        analysisPaint.setStyle(Paint.Style.STROKE);

        buildTree();

        // 选中框（TT markBox：shape_border 白描边）
        markBox = new View(getContext());
        GradientDrawable mb = new GradientDrawable();
        mb.setColor(0x00000000);
        mb.setStroke(s.dp(2), 0xFFFFFFFF);
        markBox.setBackground(mb);
        markBox.setVisibility(View.GONE);
        addView(markBox, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        // 控件 ID 标题（TT idTitle：anchor 在 markBox 上方居中）
        idTitle = new TextView(getContext());
        idTitle.setTextSize(11);
        idTitle.setTextColor(colorOnSurfaceVariant);
        idTitle.setTypeface(null, android.graphics.Typeface.BOLD);
        idTitle.setSingleLine(true);
        idTitle.setEllipsize(TextUtils.TruncateAt.END);
        idTitle.setPadding(s.dp(8), s.dp(3), s.dp(8), s.dp(3));
        GradientDrawable itBg = new GradientDrawable();
        itBg.setCornerRadius(s.dp(9));
        itBg.setColor(0xD9FFFFFF);
        idTitle.setBackground(itBg);
        idTitle.setVisibility(View.GONE);
        addView(idTitle, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        buttonBox = buildButtonBox();
        addView(buttonBox, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        treePanel = buildTreePanel();
        treePanel.setVisibility(View.GONE);
        addView(treePanel, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT, Gravity.BOTTOM));
    }

    int color(int attr, int fallback) {
        try {
            return MaterialColors.getColor(this, attr, fallback);
        } catch (Exception e) {
            return fallback;
        }
    }

    // ==================== 节点树快照 ====================

    void buildTree() {
        roots.clear();
        ZdjlAccessibilityService svc = ZdjlAccessibilityService.get();
        if (svc == null) {
            return;
        }
        int[] guard = {2500};
        List<AccessibilityNodeInfo> rs = svc.getPickRoots();
        if (rs == null) {
            return;
        }
        for (AccessibilityNodeInfo r : rs) {
            PickNode n = buildNode(r, 0, null, guard);
            if (n != null) {
                roots.add(n);
            }
        }
    }

    @Nullable
    PickNode buildNode(AccessibilityNodeInfo n, int depth,
                       PickNode parent, int[] guard) {
        if (n == null || guard[0]-- <= 0) {
            return null;
        }
        PickNode p = new PickNode();
        n.getBoundsInScreen(p.r);
        p.depth = depth;
        p.parent = parent;
        p.src = n;
        p.visible = !p.r.isEmpty() && p.r.width() > 0 && p.r.height() > 0;
        CharSequence t = n.getText();
        CharSequence d = n.getContentDescription();
        CharSequence v = n.getViewIdResourceName();
        CharSequence c = n.getClassName();
        p.text = t == null ? null : t.toString();
        p.desc = d == null ? null : d.toString();
        p.vid = v == null ? null : v.toString();
        p.cls = c == null ? null : c.toString();
        boolean[] f = p.f;
        int cc = n.getChildCount();
        f[0] = true;
        f[1] = n.isClickable();
        f[2] = cc == 0;
        f[3] = n.isEditable();
        f[4] = p.text != null && !p.text.isEmpty();
        f[5] = p.desc != null && !p.desc.isEmpty();
        f[6] = p.vid != null;
        f[7] = n.isLongClickable();
        f[8] = n.isScrollable();
        f[9] = n.isClickable();
        f[10] = n.isFocusable();
        for (int i = 0; i < cc && guard[0] > 0; i++) {
            AccessibilityNodeInfo ch = null;
            try {
                ch = n.getChild(i);
            } catch (Exception ignored) {
                // G18: 静默吞异常改为留痕，线上问题可查
                android.util.Log.w("ZdjlIgnored", "NodePickView getChild: " + ignored);
            }
            if (ch != null) {
                PickNode cn = buildNode(ch, depth + 1, p, guard);
                if (cn != null) {
                    p.children.add(cn);
                }
            }
        }
        return p;
    }

    boolean ignored(Rect r) {
        return s.pickIgnoreRects.contains(r);
    }

    // ==================== 绘制（TT dispatchDraw/drawNode） ====================

    @Override
    protected void onDraw(Canvas canvas) {
        // 截屏底图（TT：canvas.drawBitmap(screenShot, ...)）
        if (shot != null && !shot.isRecycled()) {
            canvas.drawBitmap(shot, null,
                    new Rect(0, 0, getWidth(), getHeight()), bitmapPaint);
        }
        for (PickNode root : roots) {
            drawNode(canvas, root);
        }
        // 布局分析高亮（确认菜单「布局分析」开着的模式）
        if (s.pickAnalysisRects != null && !s.pickAnalysisRects.isEmpty()) {
            analysisPaint.setStrokeWidth(s.dp(2));
            analysisPaint.setColor(s.pickAnalysisColor);
            for (Rect r : s.pickAnalysisRects) {
                canvas.drawRect(r, analysisPaint);
            }
        }
    }

    private void drawNode(Canvas canvas, PickNode node) {
        if (node == null) {
            return;
        }
        if (node.visible && !ignored(node.r)) {
            Rect r = node.r;
            if (node.usable()) {
                // TT：usable 节点 3px colorPrimaryLight 粗框
                gridPaint.setStrokeWidth(s.dp(2));
                gridPaint.setColor(colorPrimary);
                canvas.drawRect(r, gridPaint);
            } else {
                // 其余可见节点细线
                faintPaint.setStrokeWidth(Math.max(1, s.dp(1) / 2));
                faintPaint.setColor(0x59FFFFFF);
                canvas.drawRect(r, faintPaint);
            }
        }
        for (PickNode ch : node.children) {
            drawNode(canvas, ch);
        }
    }

    // ==================== 点击选框（TT onTouchEvent/findNodeByTop） ====================

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (Math.abs(event.getRawX() - downX) < 24
                        && Math.abs(event.getRawY() - downY) < 24) {
                    onTap(Math.round(event.getRawX()), Math.round(event.getRawY()));
                }
                return true;
            case MotionEvent.ACTION_DOWN:
                downX = event.getRawX();
                downY = event.getRawY();
                return true;
            default:
                return true;
        }
    }

    float downX, downY;

    void onTap(int x, int y) {
        List<PickNode> all = new ArrayList<>();
        for (PickNode root : roots) {
            collect(root, x, y, all);
        }
        if (all.isEmpty()) {
            return;
        }
        // TT 默认拾取类型：优先可用节点；点空处则退回全部可见节点
        List<PickNode> usable = new ArrayList<>();
        for (PickNode n : all) {
            if (n.usable()) {
                usable.add(n);
            }
        }
        List<PickNode> target = usable.isEmpty() ? all : usable;
        if (x == lastTapX && y == lastTapY && cachedEquals(target, cached)
                && cached.contains(sel)) {
            // 同一点连点：叶→根轮换（TT findNodeByTop 的 cached 分支）
            int idx = cached.indexOf(sel);
            sel = idx <= 0 ? cached.get(cached.size() - 1) : cached.get(idx - 1);
        } else {
            cached.clear();
            cached.addAll(target);
            sel = cached.get(cached.size() - 1);
        }
        lastTapX = x;
        lastTapY = y;
        selectNode(sel);
    }

    void collect(PickNode n, int x, int y, List<PickNode> out) {
        if (n == null) {
            return;
        }
        if (n.visible && !ignored(n.r) && n.r.contains(x, y)) {
            out.add(n);
        }
        for (PickNode ch : n.children) {
            collect(ch, x, y, out);
        }
    }

    boolean cachedEquals(List<PickNode> a, List<PickNode> b) {
        if (a.size() != b.size()) {
            return false;
        }
        for (int i = 0; i < a.size(); i++) {
            if (a.get(i) != b.get(i)) {
                return false;
            }
        }
        return true;
    }

    // ==================== 选中（TT selectNode） ====================

    void selectNode(@Nullable PickNode n) {
        sel = n;
        markBox.setVisibility(n == null ? View.GONE : View.VISIBLE);
        idTitle.setVisibility(n == null ? View.GONE : View.VISIBLE);
        if (n != null) {
            // 命中瞬间冻结特征（v2.18.10 同款，供确认/策略/摘要回填）
            if (n.src != null) {
                s.pickSelNode = n.src;
                s.nodePickHitRect = new Rect(n.r);
                s.capturePickFeatures(n.src);
            }
            idTitle.setText(n.vid != null ? n.vid : summary(n));
        }
        positionSel();
        invalidate();
    }

    /** 选中框/标题/按钮组定位（照抄 TT selectNode 的三段式规则）。 */
    void positionSel() {
        int w = getWidth();
        int h = getHeight();
        if (w == 0 || h == 0) {
            return;
        }
        buttonBox.measure(
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
        int bbw = Math.min(buttonBox.getMeasuredWidth(), w);
        int bbh = buttonBox.getMeasuredHeight();
        if (sel == null) {
            // 无选中：按钮组放底部居中（TT 兜底分支）
            int bx = (w - bbw) / 2;
            int by = h - s.dp(64) - bbh;
            buttonBox.layout(bx, by, bx + bbw, by + bbh);
            markBox.layout(0, 0, 0, 0);
            idTitle.layout(0, 0, 0, 0);
            return;
        }
        Rect a = new Rect(sel.r);
        a.left = Math.max(0, a.left);
        a.top = Math.max(0, a.top);
        a.right = Math.min(w, a.right);
        a.bottom = Math.min(h, a.bottom);
        markBox.layout(a.left, a.top, a.right, a.bottom);

        // idTitle：框上方居中，越界落到框下方
        idTitle.measure(
                MeasureSpec.makeMeasureSpec(w, MeasureSpec.AT_MOST),
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
        int tw = idTitle.getMeasuredWidth();
        int th = idTitle.getMeasuredHeight();
        int tx = Math.max(0, Math.min(w - tw,
                (a.left + a.right) / 2 - tw / 2));
        int ty = a.top - th - s.dp(4);
        if (ty < s.getStatusBarHeight()) {
            ty = Math.min(h - th, a.bottom + s.dp(4));
        }
        idTitle.layout(tx, ty, tx + tw, ty + th);

        // buttonBox：照 TT —— 大框内部放、放不下放上方、其余放下方
        float bx = a.left + (a.width() - bbw) / 2f;
        bx = Math.max(0, Math.min(w - bbw, bx));
        float by;
        float off = s.dp(8);
        if (a.height() * 2 > h) {
            by = a.bottom - bbh - off;            // 内部
        } else if (h < a.bottom + bbh + off) {
            by = a.top - bbh - off;               // 外部·上方
        } else {
            by = a.bottom + off;                  // 外部·下方
        }
        by = Math.max(0, Math.min(h - bbh, by));
        buttonBox.layout((int) bx, (int) by, (int) bx + bbw, (int) by + bbh);
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        // 底部树面板高度 = 70% 屏（TT bottomSheet 0.7f）
        int ph = (int) (getHeight() * 0.7f);
        FrameLayout.LayoutParams plp = (FrameLayout.LayoutParams)
                treePanel.getLayoutParams();
        if (plp.height != ph) {
            plp.height = ph;
            treePanel.setLayoutParams(plp);
        }
        if (changed) {
            positionSel();
        }
    }

    // ==================== 按钮组（TT buttonBox 两行） ====================

    LinearLayout buildButtonBox() {
        LinearLayout box = new LinearLayout(getContext());
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);

        LinearLayout row1 = new LinearLayout(getContext());
        row1.setOrientation(LinearLayout.HORIZONTAL);
        row1.setGravity(Gravity.CENTER);
        // 返回（TT backButton：回调 null 并 dismiss）
        row1.addView(btn(R.drawable.icon_arrow_back, 44, true,
                v -> s.cancelNodePick()));
        // 确认（TT saveButton：callback.onResult(nodeInfo)）
        row1.addView(btn(R.drawable.icon_check, 44, true, v -> confirm()));
        // 详情（TT detailButton：展开/收起底部节点树面板）
        row1.addView(btn(R.drawable.icon_more_horiz, 44, true, v -> toggleTree()));
        box.addView(row1, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout row2 = new LinearLayout(getContext());
        row2.setOrientation(LinearLayout.HORIZONTAL);
        row2.setGravity(Gravity.CENTER);
        row2.addView(btn(R.drawable.icon_keyboard_arrow_up, 32, false,
                v -> navParent()));
        row2.addView(btn(R.drawable.icon_keyboard_arrow_down, 32, false,
                v -> navChild()));
        row2.addView(btn(R.drawable.icon_keyboard_arrow_left, 32, false,
                v -> navSibling(-1)));
        row2.addView(btn(R.drawable.icon_keyboard_arrow_right, 32, false,
                v -> navSibling(1)));
        row2.addView(btn(R.drawable.icon_visibility, 32, false,
                v -> showInfo()));
        LinearLayout.LayoutParams r2lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        r2lp.topMargin = s.dp(4);
        box.addView(row2, r2lp);
        return box;
    }

    MaterialButton btn(int iconRes, int sizeDp, boolean filled,
                       View.OnClickListener l) {
        MaterialButton b = new MaterialButton(getContext());
        b.setText(" ");
        b.setIconResource(iconRes);
        b.setIconGravity(MaterialButton.ICON_GRAVITY_TEXT_END);
        b.setIconSize(s.dp(sizeDp - 16));
        b.setIconPadding(0);
        b.setInsetTop(0);
        b.setInsetBottom(0);
        b.setPadding(0, 0, 0, 0);
        b.setRippleColor(null);
        b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(
                filled ? colorPrimary : colorSurface));
        b.setIconTint(android.content.res.ColorStateList.valueOf(
                filled ? colorOnPrimary : colorOnSurface));
        b.setCornerRadius(s.dp(sizeDp));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                s.dp(sizeDp), s.dp(sizeDp));
        lp.setMargins(s.dp(3), 0, s.dp(3), 0);
        b.setLayoutParams(lp);
        b.setOnClickListener(l);
        return b;
    }

    void confirm() {
        if (sel == null) {
            s.toast("未选中控件");
            return;
        }
        s.closeAddDialog();
        s.applyPickSelection();
    }

    // 树导航（TT up/down/left/rightButton：父/首子/前后兄弟环绕）
    void navParent() {
        if (sel != null && sel.parent != null) {
            selectNode(sel.parent);
        }
    }

    void navChild() {
        if (sel != null && !sel.children.isEmpty()) {
            selectNode(sel.children.get(0));
        }
    }

    void navSibling(int dir) {
        if (sel == null || sel.parent == null) {
            return;
        }
        int cc = sel.parent.children.size();
        int idx = sel.parent.children.indexOf(sel) + dir;
        if (idx < 0) {
            idx = cc - 1;
        }
        if (idx >= cc) {
            idx = 0;
        }
        selectNode(sel.parent.children.get(idx));
    }

    void showInfo() {
        if (sel == null) {
            return;
        }
        treePanel.setVisibility(View.GONE);
        s.showPickNodeInfo();
    }

    // ==================== 底部节点树面板（TT bottomSheet） ====================

    LinearLayout buildTreePanel() {
        LinearLayout p = new LinearLayout(getContext());
        p.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(colorSurface);
        bg.setCornerRadii(new float[]{
                s.dp(28), s.dp(28), s.dp(28), s.dp(28), 0, 0, 0, 0});
        p.setBackground(bg);
        p.setClickable(true);

        BottomSheetDragHandleView handle = new BottomSheetDragHandleView(getContext());
        p.addView(handle, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout sr = new LinearLayout(getContext());
        sr.setOrientation(LinearLayout.HORIZONTAL);
        sr.setGravity(Gravity.CENTER_VERTICAL);
        sr.setPadding(s.dp(12), 0, s.dp(12), s.dp(4));
        EditText search = new EditText(getContext());
        search.setHint("搜索控件树");
        search.setTextSize(13);
        search.setTextColor(colorOnSurface);
        search.setHintTextColor(colorOnSurfaceVariant);
        search.setSingleLine(true);
        search.setBackground(null);
        search.setPadding(s.dp(12), 0, s.dp(12), 0);
        GradientDrawable sBg = new GradientDrawable();
        sBg.setCornerRadius(s.dp(20));
        sBg.setColor(colorSurfaceContainer);
        search.setBackground(sBg);
        sr.addView(search, new LinearLayout.LayoutParams(
                0, s.dp(40), 1f));
        p.addView(sr, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        search.addTextChangedListener(new android.text.TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence cs, int a, int b, int c) {
            }

            @Override
            public void onTextChanged(CharSequence cs, int a, int b, int c) {
            }

            @Override
            public void afterTextChanged(Editable ed) {
                adapter.setQuery(ed.toString());
            }
        });

        treeList = new ListView(getContext());
        treeList.setAdapter(adapter);
        treeList.setDivider(null);
        treeList.setVerticalScrollBarEnabled(false);
        p.addView(treeList, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        return p;
    }

    void toggleTree() {
        if (treePanel.getVisibility() == View.VISIBLE) {
            treePanel.setVisibility(View.GONE);
        } else {
            adapter.rebuild();
            treePanel.setVisibility(View.VISIBLE);
        }
        positionSel();
        invalidate();
    }

    /** 树摘要（控件文本/描述/ID/类名，TT NodePickerTreeAdapter 同信息位）。 */
    static String summary(PickNode n) {
        StringBuilder sb = new StringBuilder();
        if (n.text != null && !n.text.isEmpty()) {
            sb.append(cut(n.text, 16));
        } else if (n.desc != null && !n.desc.isEmpty()) {
            sb.append(cut(n.desc, 16));
        }
        if (n.vid != null) {
            if (sb.length() > 0) {
                sb.append(" · ");
            }
            sb.append('#').append(cut(n.vid, 18));
        }
        if (n.cls != null) {
            if (sb.length() > 0) {
                sb.append(" · ");
            }
            int dot = n.cls.lastIndexOf('.');
            sb.append(cut(dot >= 0 ? n.cls.substring(dot + 1) : n.cls, 14));
        }
        return sb.length() == 0 ? "(容器)" : sb.toString();
    }

    static String cut(String s, int n) {
        return s.length() <= n ? s : s.substring(0, n) + "…";
    }

    class TreeAdapter extends BaseAdapter {
        final List<PickNode> rows = new ArrayList<>();
        String query = "";

        void setQuery(String q) {
            query = q == null ? "" : q;
            rebuild();
        }

        void rebuild() {
            rows.clear();
            for (PickNode r : roots) {
                flatten(r);
            }
            if (!query.isEmpty()) {
                String q = query.toLowerCase(Locale.ROOT);
                List<PickNode> hit = new ArrayList<>();
                for (PickNode n : rows) {
                    String sum = summary(n).toLowerCase(Locale.ROOT);
                    if (sum.contains(q)) {
                        hit.add(n);
                    }
                }
                rows.clear();
                rows.addAll(hit);
            }
            notifyDataSetChanged();
        }

        void flatten(PickNode n) {
            if (!n.visible) {
                return;
            }
            rows.add(n);
            for (PickNode ch : n.children) {
                flatten(ch);
            }
        }

        @Override
        public int getCount() {
            return rows.size();
        }

        @Override
        public Object getItem(int position) {
            return rows.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            TextView tv = convertView instanceof TextView ? (TextView) convertView
                    : new TextView(getContext());
            PickNode n = rows.get(position);
            tv.setText(summary(n));
            tv.setTextSize(13);
            tv.setTextColor(n == sel ? colorPrimary : colorOnSurface);
            tv.setSingleLine(true);
            tv.setEllipsize(TextUtils.TruncateAt.END);
            tv.setTypeface(null, n == sel
                    ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
            tv.setPadding(s.dp(16 + Math.min(n.depth, 8) * 14),
                    s.dp(10), s.dp(12), s.dp(10));
            return tv;
        }
    }

    /** 截屏底图到位后回调（主线程）。 */
    void setShot(@Nullable Bitmap b) {
        shot = b;
        invalidate();
    }
}
