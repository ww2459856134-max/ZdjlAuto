package com.zdjl.auto.ui;

import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.zdjl.auto.R;
import com.zdjl.auto.ui.FilePickActivity;
import com.zdjl.auto.util.Prefs;
import com.zdjl.auto.data.ScriptRepository;
import com.zdjl.auto.model.Script;
import com.zdjl.auto.record.RecordOverlay;
import com.zdjl.auto.record.RecordSession;
import com.zdjl.auto.record.ScreenCaptureManager;
import com.zdjl.auto.service.FloatingService;
import com.zdjl.auto.service.ScriptEngine;
import com.zdjl.auto.ui.editor.ScriptEditActivity;
import com.zdjl.auto.util.PermissionUtils;
import com.zdjl.auto.util.TaskRunner;

import java.util.ArrayList;
import java.util.List;

/**
 * "我的脚本"页：脚本列表 + 制作入口。
 */
public class ScriptListFragment extends Fragment {

    private RecyclerView recyclerView;
    private ScriptAdapter adapter;
    private TextView emptyView;
    private View permissionBanner;
    private androidx.swiperefreshlayout.widget.SwipeRefreshLayout swipeRefresh;
    private android.widget.EditText searchInput;

    /** v2.24.91 主页偏好：0=按名称 1=最近使用 2=创建时间；网格模式。 */
    private android.content.SharedPreferences uiPrefs;
    private int sortMode;
    private boolean gridMode;
    /** 全量脚本（reload 结果），过滤/排序后交给 adapter。 */
    private final List<Script> allScripts = new ArrayList<>();

    // ---------------- v2.37.79 任务标签（照搬 TouchTool） ----------------
    /** 当前筛选标签："全部" / 标签名 / "未分类"。 */
    private String currentTag = "全部";
    /** 手动创建、尚未挂到任务上的标签登记表（挂上任务后入库）。 */
    private java.util.Set<String> tagRegistry;

    private RecordOverlay recordOverlay;
    private RecordSession recordSession;
    private View recordIndicator;

    private ActivityResultLauncher<Intent> captureLauncher;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_script_list, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        recyclerView = view.findViewById(R.id.script_recycler);
        emptyView = view.findViewById(R.id.empty_view);
        permissionBanner = view.findViewById(R.id.permission_banner);
        recordIndicator = view.findViewById(R.id.record_indicator);
        swipeRefresh = view.findViewById(R.id.swipe_refresh);
        searchInput = view.findViewById(R.id.search_input);
        uiPrefs = Prefs.of(requireContext(), Prefs.HOME_UI);
        sortMode = uiPrefs.getInt("sortMode", 1);
        gridMode = uiPrefs.getBoolean("gridMode",
                // v2.37.32 TouchTool 皮肤默认双列任务卡
                com.zdjl.auto.ui.Skin.current(requireContext())
                        == com.zdjl.auto.ui.Skin.TOUCHTOOL);
        // v2.37.79 任务标签：恢复上次筛选 + 标签登记表
        currentTag = uiPrefs.getString("currentTag", "全部");
        tagRegistry = new java.util.HashSet<>(uiPrefs.getStringSet(
                "tagRegistry", java.util.Collections.emptySet()));

        adapter = new ScriptAdapter();
        adapter.setListener(new ScriptAdapter.Listener() {
            @Override
            public void onOpen(Script script) {
                openEditor(script);
            }

            @Override
            public void onRun(Script script) {
                runScript(script);
            }

            @Override
            public void onMore(Script script, View anchor) {
                // v2.36.18 取消旧 AlertDialog 菜单：改为浮起预览。
                // anchor 是卡片右侧「⌄」按钮，向上找到卡片根（RecyclerView 直接子项）
                View card = anchor;
                android.view.ViewParent p = anchor.getParent();
                while (p instanceof View && !(((View) p).getParent()
                        instanceof RecyclerView)) {
                    card = (View) p;
                    p = ((View) p).getParent();
                }
                if (p instanceof View) {
                    card = (View) p;
                }
                showContextPreview(script, card);
            }

            @Override
            public void onLongPress(Script script, View card) {
                showContextPreview(script, card);
            }
        });
        applyLayoutManager();
        recyclerView.setAdapter(adapter);

        // v2.24.91 搜索过滤
        searchInput.addTextChangedListener(
                new android.text.TextWatcher() {
                    @Override
                    public void beforeTextChanged(CharSequence s, int st,
                                                  int c, int a) {
                    }

                    @Override
                    public void onTextChanged(CharSequence s, int st,
                                              int c, int a) {
                        applyFilterAndSort();
                    }

                    @Override
                    public void afterTextChanged(
                            android.text.Editable s) {
                    }
                });

        // v2.24.91 排序菜单
        view.findViewById(R.id.sort_btn).setOnClickListener(v ->
                showSortMenu());

        // v2.37.32 TouchTool 皮肤：顶部左侧「#」分类入口 + 右侧下载入口；
        // 隐藏文字版「排序」按钮（# 承担其职责）
        boolean tt = com.zdjl.auto.ui.Skin.current(requireContext())
                == com.zdjl.auto.ui.Skin.TOUCHTOOL;
        View hash = view.findViewById(R.id.tt_hash);
        View download = view.findViewById(R.id.tt_download);
        if (tt) {
            view.findViewById(R.id.sort_btn).setVisibility(View.GONE);
            hash.setVisibility(View.VISIBLE);
            download.setVisibility(View.VISIBLE);
            // v2.37.79 「#」改为任务标签管理入口（排序挪进管理弹窗）
            hash.setOnClickListener(v -> showTagManager());
            download.setOnClickListener(v -> showImportMenu());
        }

        // v2.24.91 列表/网格切换
        view.findViewById(R.id.grid_toggle).setOnClickListener(v -> {
            gridMode = !gridMode;
            uiPrefs.edit().putBoolean("gridMode", gridMode).apply();
            applyLayoutManager();
            ((android.widget.ImageButton) v).setImageResource(
                    gridMode ? R.drawable.ic_md3_list : R.drawable.ic_md3_grid);
        });

        // v2.24.91 下拉刷新
        swipeRefresh.setOnRefreshListener(() -> {
            reload();
            refreshPermissionBanner();
            swipeRefresh.setRefreshing(false);
        });

        // v2.37.13 修复启动闪退：v2.37.8 把 fab_create 从 ExtendedFloatingActionButton
        // 换成了 LinearLayout（为了绕开 MaterialButton 内层矩形色块），这里忘了同步改类型，
        // 强转失败 → ClassCastException → 一进主页就崩。
        View fabCreate = view.findViewById(R.id.fab_create);
        fabCreate.setOnClickListener(v -> showCreateDialog());
        applyFabNavClearance(fabCreate);

        // v2.37.129：主页无障碍提示卡——Shizuku 可用时一键开启，否则回落系统设置
        view.findViewById(R.id.banner_action).setOnClickListener(v ->
                com.zdjl.auto.shizuku.ShizukuAccessibility.promptEnable(
                        requireContext(), this::refreshPermissionBanner));

        captureLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(),
                result -> {
                    if (result.getResultCode() == android.app.Activity.RESULT_OK
                            && result.getData() != null) {
                        ScreenCaptureManager.get().start(requireContext(),
                                result.getResultCode(), result.getData());
                    }
                });

        reload();
    }

    /**
     * v2.37.133：把右下角新建按钮垫到悬浮底栏上方。
     *
     * <p>底栏改为悬浮胶囊后，bottom_nav_host 仍铺满屏幕宽度并位于 FAB 上层：
     * Miuix 导航两侧留白里的 pointerInput 会吞掉落在 FAB 上的触摸，自绘底栏则
     * 把该区域当成最后一个 tab。FAB 被画出来却收不到点击。这里按当前底栏
     * 样式的让位高度 + 手势条 inset 抬升 FAB，让两者触摸区域不再重叠。
     */
    private void applyFabNavClearance(View fab) {
        if (fab == null || !(fab.getLayoutParams() instanceof ViewGroup.MarginLayoutParams)) {
            return;
        }
        final ViewGroup.MarginLayoutParams initial =
                (ViewGroup.MarginLayoutParams) fab.getLayoutParams();
        final int baseBottom = initial.bottomMargin;
        final int density = Math.round(getResources().getDisplayMetrics().density);
        final int clearance = BottomNavStyle.clearanceDp(
                BottomNavStyle.get(requireContext())) * density;
        // 20dp 额外留白：Miuix 在无手势条 inset 时仍自带 28dp 底部 padding，
        // 留足这段误差后 FAB 的整个触摸矩形都在底栏之上，而不只是中心点可用。
        final int breathing = 20 * density;
        ViewCompat.setOnApplyWindowInsetsListener(fab, (v, insets) -> {
            ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) v.getLayoutParams();
            int navBar = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom;
            lp.bottomMargin = baseBottom + clearance + breathing + navBar;
            v.setLayoutParams(lp);
            return insets;
        });
        ViewCompat.requestApplyInsets(fab);
    }

    /** v2.37.32 TouchTool 皮肤「下载」入口：导入菜单。 */
    private void showImportMenu() {
        new GlassDialogBuilder(requireContext())
                .setTitle("导入任务")
                .setItems(new String[]{"从脚本市场导入", "从文件导入"},
                        (d, w) -> {
                            if (w == 0 && getActivity() instanceof MainActivity) {
                                ((MainActivity) getActivity())
                                        .switchTab(MainActivity.TAB_MARKET);
                            } else if (w == 1) {
                                try {
                                    startActivity(new android.content.Intent(
                                            requireContext(),
                                            FilePickActivity.class));
                                } catch (Exception ignored) {
                                }
                            }
                        })
                .setNegativeButton("取消", null)
                .show();
    }

    /** v2.24.91 网格/列表布局切换（含图标初始状态）。 */
    private void applyLayoutManager() {
        if (gridMode) {
            recyclerView.setLayoutManager(
                    new androidx.recyclerview.widget.GridLayoutManager(
                            getContext(), 2));
        } else {
            recyclerView.setLayoutManager(new LinearLayoutManager(getContext()));
        }
        View toggle = getView() == null ? null
                : getView().findViewById(R.id.grid_toggle);
        if (toggle instanceof android.widget.ImageButton) {
            ((android.widget.ImageButton) toggle).setImageResource(
                    gridMode ? R.drawable.ic_md3_list : R.drawable.ic_md3_grid);
        }
    }

    /** v2.24.91 排序方式：名称 / 最近使用 / 创建时间。 */
    private void showSortMenu() {
        String[] items = {"按名称", "最近使用", "创建时间"};
        new GlassDialogBuilder(requireContext())
                .setTitle("排序方式")
                .setSingleChoiceItems(items, sortMode, (d, which) -> {
                    sortMode = which;
                    uiPrefs.edit().putInt("sortMode", which).apply();
                    applyFilterAndSort();
                    d.dismiss();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    /** v2.24.91 置顶优先 → 排序 → 关键字过滤，然后刷新列表。 */
    private void applyFilterAndSort() {
        String q = searchInput.getText() == null ? ""
                : searchInput.getText().toString().trim().toLowerCase();
        List<Script> list = new ArrayList<>(allScripts);
        java.util.Set<Long> pinned = adapter.getPinnedIds();
        java.util.Collections.sort(list, (a, b) -> {
            boolean pa = pinned.contains(a.getId());
            boolean pb = pinned.contains(b.getId());
            if (pa != pb) {
                return pa ? -1 : 1;
            }
            int r;
            switch (sortMode) {
                case 0:
                    r = a.getName().compareToIgnoreCase(b.getName());
                    break;
                case 2:
                    r = Long.compare(b.getCreatedAt(), a.getCreatedAt());
                    break;
                default:
                    r = Long.compare(b.getUpdatedAt(), a.getUpdatedAt());
            }
            return r;
        });
        if (!q.isEmpty()) {
            List<Script> filtered = new ArrayList<>();
            for (Script s : list) {
                if ((s.getName() != null
                        && s.getName().toLowerCase().contains(q))
                        || (s.getDescription() != null
                        && s.getDescription().toLowerCase().contains(q))) {
                    filtered.add(s);
                }
            }
            list = filtered;
        }
        // v2.37.79 标签筛选（"全部" 不过滤）
        if (!"全部".equals(currentTag)) {
            List<Script> byTag = new ArrayList<>();
            for (Script s : list) {
                if (s.inTag(currentTag)) {
                    byTag.add(s);
                }
            }
            list = byTag;
        }
        adapter.submit(list, pinned);
        emptyView.setVisibility(list.isEmpty() ? View.VISIBLE : View.GONE);
    }

    // ---------------- v2.37.79 任务标签（照搬 TouchTool） ----------------

    /** 标签全集 = 已挂到任务上的（DB）+ 手动创建登记的，按字母序。 */
    private List<String> collectAllTags() {
        java.util.Set<String> set = new java.util.HashSet<>(tagRegistry);
        set.addAll(ScriptRepository.get(requireContext()).getAllTags());
        List<String> out = new ArrayList<>(set);
        java.util.Collections.sort(out);
        return out;
    }

    private void persistTagRegistry() {
        uiPrefs.edit().putStringSet("tagRegistry", tagRegistry).apply();
    }

    /** 重建标签页签（全部 / 各标签 / 未分类），无标签且无未分类任务时隐藏。 */
    private void buildTagTabs() {
        if (!isAdded() || getView() == null) {
            return;
        }
        android.widget.LinearLayout row = getView().findViewById(R.id.tag_tab_row);
        View scroll = getView().findViewById(R.id.tag_tabs_scroll);
        if (row == null || scroll == null) {
            return;
        }
        boolean tt = com.zdjl.auto.ui.Skin.current(requireContext())
                == com.zdjl.auto.ui.Skin.TOUCHTOOL;
        if (!tt) {
            scroll.setVisibility(View.GONE);
            return;
        }
        row.removeAllViews();
        List<String> tabs = new ArrayList<>();
        tabs.add("全部");
        tabs.addAll(collectAllTags());
        tabs.add("未分类");
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        for (String tab : tabs) {
            TextView tv = new TextView(requireContext());
            tv.setText(tab);
            tv.setTextSize(13);
            tv.setPadding((int) (14 * dm.density), (int) (7 * dm.density),
                    (int) (14 * dm.density), (int) (7 * dm.density));
            tv.setOnClickListener(v -> {
                currentTag = tab;
                uiPrefs.edit().putString("currentTag", tab).apply();
                buildTagTabs();
                applyFilterAndSort();
            });
            if (tab.equals(currentTag)) {
                tv.setBackgroundResource(R.drawable.bg_tag_tab_sel);
                tv.setTypeface(tv.getTypeface(), android.graphics.Typeface.BOLD);
                tv.setTextColor(getResources().getColor(R.color.primary));
            } else {
                tv.setBackground(null);
                tv.setTypeface(tv.getTypeface(), android.graphics.Typeface.NORMAL);
                tv.setTextColor(getResources().getColor(R.color.text_secondary));
            }
            android.widget.LinearLayout.LayoutParams lp =
                    new android.widget.LinearLayout.LayoutParams(
                            android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                            android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = (int) (10 * dm.density);
            row.addView(tv, lp);
        }
        scroll.setVisibility(View.VISIBLE);
    }

    /** 「#」标签管理：添加 / 删除标签，排序入口挪到这里。 */
    private void showTagManager() {
        android.widget.LinearLayout box = new android.widget.LinearLayout(requireContext());
        box.setOrientation(android.widget.LinearLayout.VERTICAL);
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad / 2, pad, pad / 2);

        List<String> tags = collectAllTags();
        if (tags.isEmpty()) {
            TextView empty = new TextView(requireContext());
            empty.setText("还没有标签，点下方「添加标签」创建");
            empty.setTextSize(13);
            empty.setTextColor(getResources().getColor(R.color.text_secondary));
            box.addView(empty);
        }
        for (String tag : tags) {
            android.widget.LinearLayout r = new android.widget.LinearLayout(requireContext());
            r.setOrientation(android.widget.LinearLayout.HORIZONTAL);
            r.setGravity(android.view.Gravity.CENTER_VERTICAL);
            TextView name = new TextView(requireContext());
            name.setText(tag);
            name.setTextSize(15);
            name.setTextColor(getResources().getColor(R.color.text_primary));
            r.addView(name, new android.widget.LinearLayout.LayoutParams(
                    0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            TextView del = new TextView(requireContext());
            del.setText("✕");
            del.setTextSize(15);
            del.setPadding((int) (12 * getResources().getDisplayMetrics().density), 0,
                    (int) (4 * getResources().getDisplayMetrics().density), 0);
            del.setTextColor(getResources().getColor(R.color.text_secondary));
            del.setOnClickListener(v -> confirmDeleteTag(tag));
            r.addView(del);
            box.addView(r, new android.widget.LinearLayout.LayoutParams(
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                    (int) (44 * getResources().getDisplayMetrics().density)));
        }

        TextView add = new TextView(requireContext());
        add.setText("＋ 添加标签");
        add.setTextSize(15);
        add.setTextColor(getResources().getColor(R.color.primary));
        add.setPadding(0, (int) (12 * getResources().getDisplayMetrics().density), 0,
                (int) (6 * getResources().getDisplayMetrics().density));
        add.setOnClickListener(v -> showAddTagDialog());
        box.addView(add);

        new GlassDialogBuilder(requireContext())
                .setTitle("标签管理")
                .setView(box)
                .setNeutralButton("排序方式", (d, w) -> showSortMenu())
                .setNegativeButton("关闭", null)
                .show();
    }

    private void showAddTagDialog() {
        EditText input = new EditText(requireContext());
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.setHint("标签名");
        new GlassDialogBuilder(requireContext())
                .setTitle("添加标签")
                .setView(input)
                .setNegativeButton("取消", null)
                .setPositiveButton("确定", (d, w) -> {
                    String tag = input.getText().toString().trim();
                    if (tag.isEmpty()) {
                        return;
                    }
                    if (collectAllTags().contains(tag)) {
                        Toast.makeText(requireContext(), "标签已存在",
                                Toast.LENGTH_SHORT).show();
                        return;
                    }
                    tagRegistry.add(tag);
                    persistTagRegistry();
                    buildTagTabs();
                })
                .show();
    }

    private void confirmDeleteTag(String tag) {
        new GlassDialogBuilder(requireContext())
                .setTitle("删除标签")
                .setMessage("从所有任务上移除标签「" + tag + "」？")
                .setNegativeButton("取消", null)
                .setPositiveButton("删除", (d, w) -> {
                    tagRegistry.remove(tag);
                    persistTagRegistry();
                    if (tag.equals(currentTag)) {
                        currentTag = "全部";
                        uiPrefs.edit().putString("currentTag", "全部").apply();
                    }
                    TaskRunner.run(() -> {
                                ScriptRepository.get(requireContext()).deleteTagEverywhere(tag);
                                return true;
                            },
                            ok -> {
                                reload();
                                buildTagTabs();
                            });
                })
                .show();
    }

    /** 给任务分配标签（长按菜单 / 标签管理入口）。 */
    private void assignTagDialog(Script script) {
        List<String> all = collectAllTags();
        String[] items = all.toArray(new String[0]);
        boolean[] checked = new boolean[items.length];
        for (int i = 0; i < items.length; i++) {
            checked[i] = script.getTags().contains(items[i]);
        }
        new GlassDialogBuilder(requireContext())
                .setTitle("任务标签 · " + script.getName())
                .setMultiChoiceItems(items, checked, (d, which, isChecked) ->
                        checked[which] = isChecked)
                .setNeutralButton("新建标签", (d, w) -> {
                    EditText input = new EditText(requireContext());
                    input.setInputType(InputType.TYPE_CLASS_TEXT);
                    input.setHint("标签名");
                    new GlassDialogBuilder(requireContext())
                            .setTitle("新建标签")
                            .setView(input)
                            .setNegativeButton("取消", null)
                            .setPositiveButton("确定", (d2, w2) -> {
                                String tag = input.getText().toString().trim();
                                if (tag.isEmpty()) {
                                    return;
                                }
                                script.addTag(tag);
                                tagRegistry.add(tag);
                                persistTagRegistry();
                                saveScriptTags(script);
                            })
                            .show();
                })
                .setNegativeButton("取消", null)
                .setPositiveButton("确定", (d, w) -> {
                    List<String> picked = new ArrayList<>();
                    for (int i = 0; i < items.length; i++) {
                        if (checked[i]) {
                            picked.add(items[i]);
                        }
                    }
                    script.setTags(picked);
                    saveScriptTags(script);
                })
                .show();
    }

    private void saveScriptTags(Script script) {
        TaskRunner.run(() -> {
            // 只更新 tags 字段，避免整卡重写覆盖并发修改
            ScriptRepository.get(requireContext()).save(script);
            return true;
        }, ok -> {
            if (isAdded()) {
                reload();
                buildTagTabs();
            }
        });
    }

    @Override
    public void onResume() {
        super.onResume();
        reload();
        refreshPermissionBanner();
    }

    private void refreshPermissionBanner() {
        if (!isAdded() || permissionBanner == null) {
            return;
        }
        boolean ok = PermissionUtils.isAccessibilityEnabled(requireContext());
        permissionBanner.setVisibility(ok ? View.GONE : View.VISIBLE);
    }

    public void reload() {
        if (!isAdded()) {
            return;
        }
        TaskRunner.run(
                () -> ScriptRepository.get(requireContext()).getAllScripts(),
                scripts -> {
                    if (!isAdded()) {
                        return;
                    }
                    // v2.24.91 恢复持久化置顶（id 集合存 prefs）
                    java.util.Set<String> raw = uiPrefs.getStringSet(
                            "pinned", java.util.Collections.emptySet());
                    java.util.Set<Long> pinned = new java.util.HashSet<>();
                    for (String id : raw) {
                        try {
                            pinned.add(Long.parseLong(id));
                        } catch (NumberFormatException ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "ScriptListFragment NumberFormatException: " + ignored);
        }
                    }
                    adapter.setPinnedIds(pinned);
                    allScripts.clear();
                    allScripts.addAll(scripts);
                    applyFilterAndSort();
                    // v2.37.79 标签可能变化，页签跟着重建
                    buildTagTabs();
                });
    }

    // ------------------------------------------------------------ 制作

    private void showCreateDialog() {
        if (!checkReadyForRecord()) {
            return;
        }
        View content = LayoutInflater.from(requireContext())
                .inflate(R.layout.dialog_create_script, null);
        EditText nameInput = content.findViewById(R.id.input_script_name);
        nameInput.setText("我的脚本 " + (adapter.getItemCount() + 1));

        new GlassDialogBuilder(requireContext())
                .setTitle("新建脚本")
                .setView(content)
                .setNegativeButton("手写创建", (d, w) -> {
                    String name = nameInput.getText().toString().trim();
                    createBlankScript(name);
                })
                .setPositiveButton("开始录制", (d, w) -> {
                    String name = nameInput.getText().toString().trim();
                    startRecording(name);
                })
                .show();
    }

    private void createBlankScript(String name) {
        Script script = new Script(name.isEmpty() ? "未命名脚本" : name);
        TaskRunner.run(() -> ScriptRepository.get(requireContext()).save(script),
                id -> {
                    script.setId(id);
                    openEditor(script);
                });
    }

    private boolean checkReadyForRecord() {
        if (!PermissionUtils.isAccessibilityEnabled(requireContext())) {
            boolean canTry = com.zdjl.auto.shizuku.ShizukuAccessibility.canTry();
            GlassDialogBuilder builder = new GlassDialogBuilder(requireContext());
            builder.setTitle("需要开启无障碍服务");
            if (canTry) {
                builder.setMessage("录制和运行脚本都依赖无障碍服务。\n"
                                + "检测到 Shizuku 已连接，可一键开启（等效 adb 授权命令，"
                                + "免进系统设置）。")
                        .setPositiveButton("Shizuku 开启", (d, w) ->
                                com.zdjl.auto.shizuku.ShizukuAccessibility.enable(
                                        requireContext(), this::refreshPermissionBanner))
                        .setNegativeButton("去系统设置", (d, w) ->
                                PermissionUtils.openAccessibilitySettings(requireContext()));
            } else {
                builder.setMessage("录制和运行脚本都依赖无障碍服务。\n"
                                + "请在「设置 → 无障碍 → 已安装的服务」中找到本应用并开启。")
                        .setNegativeButton("稍后", null)
                        .setPositiveButton("去开启", (d, w) ->
                                PermissionUtils.openAccessibilitySettings(requireContext()));
            }
            builder.show();
            return false;
        }
        if (!PermissionUtils.canDrawOverlays(requireContext())) {
            new GlassDialogBuilder(requireContext())
                    .setTitle("需要悬浮窗权限")
                    .setMessage("录制时需要在屏幕上显示控制条，请授予悬浮窗权限。")
                    .setNegativeButton("稍后", null)
                    .setPositiveButton("去授权", (d, w) ->
                            PermissionUtils.openOverlaySettings(requireContext()))
                    .show();
            return false;
        }
        return true;
    }

    private void startRecording(String scriptName) {
        final String finalName = scriptName.isEmpty() ? "我的脚本" : scriptName;

        recordSession = new RecordSession(requireContext(), new RecordSession.Listener() {
            @Override
            public void onActionRecorded(int totalActions) {
                if (!isAdded()) {
                    return;
                }
                if (recordIndicator != null) {
                    recordIndicator.setVisibility(View.VISIBLE);
                    TextView count = recordIndicator.findViewById(R.id.record_count);
                    if (count != null) {
                        count.setText("已录制 " + totalActions + " 个动作");
                    }
                }
            }

            @Override
            public void onFinished(Script script) {
                // 由 stopRecording 处理
            }
        });

        recordOverlay = new RecordOverlay(requireContext(), new RecordOverlay.Listener() {
            @Override
            public void onRecordStarted() {
                recordSession.start(finalName);
            }

            @Override
            public void onGestureForward(int x1, int y1, int x2, int y2,
                                         long duration, boolean isClick) {
                recordSession.recordGesture(x1, y1, x2, y2, duration, isClick);
            }

            @Override
            public void onPauseToggle(boolean paused) {
                Toast.makeText(requireContext(),
                        paused ? "录制已暂停，可正常操作手机" : "录制继续",
                        Toast.LENGTH_SHORT).show();
            }

            @Override
            public void onStopRequested() {
                stopRecording(finalName);
            }
        });

        recordOverlay.show();
        Toast.makeText(requireContext(), "开始录制，操作屏幕即可（点击悬浮条上的 × 结束）",
                Toast.LENGTH_LONG).show();

        // 顺便申请一次录屏投射权限，为后续找图能力做准备；用户拒绝不影响录制
        Intent captureIntent = ScreenCaptureManager.createCaptureIntent(requireContext());
        if (captureIntent != null) {
            captureLauncher.launch(captureIntent);
        }
    }

    private void stopRecording(String scriptName) {
        if (recordOverlay != null) {
            recordOverlay.hide();
            recordOverlay = null;
        }
        if (recordIndicator != null) {
            recordIndicator.setVisibility(View.GONE);
        }
        if (recordSession == null) {
            return;
        }
        Script script = recordSession.stop(scriptName);
        recordSession = null;

        if (script.getActions().isEmpty()) {
            Toast.makeText(requireContext(), "没有录到任何动作", Toast.LENGTH_SHORT).show();
            return;
        }

        TaskRunner.run(() -> ScriptRepository.get(requireContext()).save(script),
                id -> {
                    if (!isAdded()) {
                        return;
                    }
                    script.setId(id);
                    reload();
                    Toast.makeText(requireContext(),
                            "录制完成，共 " + script.getActions().size() + " 个动作",
                            Toast.LENGTH_SHORT).show();
                    openEditor(script);
                });
    }

    // ------------------------------------------------------------ 运行

    private void runScript(Script script) {
        if (!checkReadyForRecord()) {
            return;
        }
        if (script.getActions().isEmpty()) {
            Toast.makeText(requireContext(), "脚本是空的，先去编辑器添加动作",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        // 悬浮控制统一交给 FloatingService 的任务管理器（含暂停/跳过/全停）
        FloatingService.ensureStarted(requireContext());

        ScriptEngine.get(requireContext()).start(script, (scriptId, completed) -> {
            if (completed && isAdded()) {
                Toast.makeText(getContext(), "脚本执行完成", Toast.LENGTH_SHORT).show();
            }
        });

        Toast.makeText(requireContext(), "脚本开始运行，可在悬浮球里暂停或停止",
                Toast.LENGTH_SHORT).show();
        // 回到桌面，让脚本从桌面开始执行
        if (getActivity() != null) {
            getActivity().moveTaskToBack(true);
        }
    }

    private void openEditor(Script script) {
        Intent intent = new Intent(requireContext(), ScriptEditActivity.class);
        intent.putExtra(ScriptEditActivity.EXTRA_SCRIPT_ID, script.getId());
        startActivity(intent);
    }

    /** v2.36.11 长按浮起预览：背景压暗 + 卡片浮起 + 菜单弹出，不进详情页。 */
    private void showContextPreview(Script script, View card) {
        boolean pinned = adapter.getPinnedIds().contains(script.getId());
        java.util.List<ContextMenuPreview.Item> items = new ArrayList<>();
        items.add(new ContextMenuPreview.Item("打开（编辑）", false,
                () -> openEditor(script)));
        items.add(new ContextMenuPreview.Item("运行", false,
                () -> runScript(script)));
        items.add(new ContextMenuPreview.Item(
                pinned ? "取消置顶" : "置顶", false, () -> togglePin(script, pinned)));
        items.add(new ContextMenuPreview.Item("重命名", false,
                () -> renameScript(script)));
        // v2.37.79 任务标签分配入口
        items.add(new ContextMenuPreview.Item("标签", false,
                () -> assignTagDialog(script)));
        items.add(new ContextMenuPreview.Item("复制脚本", false,
                () -> duplicate(script)));
        items.add(new ContextMenuPreview.Item("导出为文本", false,
                () -> exportScript(script)));
        items.add(new ContextMenuPreview.Item(null, false, null));
        items.add(new ContextMenuPreview.Item("删除", true,
                () -> confirmDelete(script)));
        ContextMenuPreview.show(requireActivity(), card, items);
    }

    /** v2.24.91 置顶/取消置顶（持久化到 prefs，列表置顶排序 + ⭐ 标识）。 */
    private void togglePin(Script script, boolean pinned) {
        java.util.Set<String> raw = new java.util.HashSet<>(uiPrefs
                .getStringSet("pinned", java.util.Collections.emptySet()));
        String key = String.valueOf(script.getId());
        if (pinned) {
            raw.remove(key);
        } else {
            raw.add(key);
        }
        uiPrefs.edit().putStringSet("pinned", raw).apply();
        java.util.Set<Long> ids = adapter.getPinnedIds();
        if (pinned) {
            ids.remove(script.getId());
        } else {
            ids.add(script.getId());
        }
        applyFilterAndSort();
    }

    private void renameScript(Script script) {
        EditText input = new EditText(requireContext());
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.setText(script.getName());
        input.setSelection(input.getText().length());

        new GlassDialogBuilder(requireContext())
                .setTitle("重命名")
                .setView(input)
                .setNegativeButton("取消", null)
                .setPositiveButton("确定", (d, w) -> {
                    String name = input.getText().toString().trim();
                    if (name.isEmpty()) {
                        return;
                    }
                    script.setName(name);
                    TaskRunner.run(() -> ScriptRepository.get(requireContext()).save(script),
                            id -> reload());
                })
                .show();
    }

    private void duplicate(Script script) {
        TaskRunner.run(() -> ScriptRepository.get(requireContext()).duplicate(script.getId()),
                id -> {
                    if (!isAdded()) {
                        return;
                    }
                    reload();
                    Toast.makeText(requireContext(), "已复制", Toast.LENGTH_SHORT).show();
                });
    }

    private void confirmDelete(Script script) {
        new GlassDialogBuilder(requireContext())
                .setTitle("删除脚本")
                .setMessage("确定删除「" + script.getName() + "」吗？此操作不可撤销。")
                .setNegativeButton("取消", null)
                .setPositiveButton("删除", (d, w) ->
                        TaskRunner.run(
                                () -> ScriptRepository.get(requireContext()).delete(script.getId()),
                                ok -> reload()))
                .show();
    }

    /** 导出为可读文本，方便分享或备份。 */
    private void exportScript(Script script) {
        StringBuilder sb = new StringBuilder();
        sb.append("# ").append(script.getName()).append("\n");
        if (!script.getDescription().isEmpty()) {
            sb.append(script.getDescription()).append("\n");
        }
        sb.append("\n");
        int i = 1;
        for (com.zdjl.auto.model.Action a : script.getActions()) {
            sb.append(i++).append(". ").append(a.getSummary()).append("\n");
        }

        new GlassDialogBuilder(requireContext())
                .setTitle("脚本内容")
                .setMessage(sb.toString())
                .setPositiveButton("复制到剪贴板", (d, w) -> {
                    android.content.ClipboardManager cm = (android.content.ClipboardManager)
                            requireContext().getSystemService(Context.CLIPBOARD_SERVICE);
                    if (cm != null) {
                        cm.setPrimaryClip(android.content.ClipData.newPlainText(
                                script.getName(), sb.toString()));
                        Toast.makeText(requireContext(), "已复制", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("关闭", null)
                .show();
    }

    @Override
    public void onDestroyView() {
        if (recordOverlay != null) {
            recordOverlay.hide();
            recordOverlay = null;
        }
        super.onDestroyView();
    }
}
