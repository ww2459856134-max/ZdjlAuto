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

        // v2.37.32 TouchTool 皮肤：主页没有统计卡，整块隐藏
        if (com.zdjl.auto.ui.Skin.current(requireContext())
                == com.zdjl.auto.ui.Skin.TOUCHTOOL) {
            view.findViewById(R.id.stats_card).setVisibility(View.GONE);
        }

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
            hash.setOnClickListener(v -> showSortMenu());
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
        view.findViewById(R.id.fab_create).setOnClickListener(v -> showCreateDialog());

        view.findViewById(R.id.banner_action).setOnClickListener(v ->
                PermissionUtils.openAccessibilitySettings(requireContext()));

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

    /** v2.37.32 TouchTool 皮肤「下载」入口：导入菜单。 */
    private void showImportMenu() {
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(
                requireContext())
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
        adapter.submit(list, pinned);
        emptyView.setVisibility(list.isEmpty() ? View.VISIBLE : View.GONE);
    }

    /** v2.24.91 刷新统计卡片：脚本总数 / 今日运行 / 最近运行。 */
    private void refreshStats() {
        if (!isAdded()) {
            return;
        }
        TextView st = getView() == null ? null
                : getView().findViewById(R.id.stat_scripts);
        TextView td = getView() == null ? null
                : getView().findViewById(R.id.stat_today);
        TextView lt = getView() == null ? null
                : getView().findViewById(R.id.stat_last);
        if (st == null) {
            return;
        }
        st.setText(String.valueOf(allScripts.size()));
        android.content.SharedPreferences p = Prefs.of(requireContext(), Prefs.HOME_STATS);
        String today = new java.text.SimpleDateFormat("yyyy-MM-dd",
                java.util.Locale.US).format(new java.util.Date());
        td.setText(String.valueOf(today.equals(p.getString("today", ""))
                ? p.getInt("todayCount", 0) : 0));
        long last = p.getLong("lastRunAt", 0);
        if (last > 0) {
            String name = p.getString("lastRunName", "");
            lt.setText(new java.text.SimpleDateFormat("HH:mm",
                    java.util.Locale.getDefault()).format(new java.util.Date(last))
                    + (name == null || name.isEmpty() ? "" : " · " + name));
        } else {
            lt.setText("—");
        }
    }

    @Override
    public void onResume() {
        super.onResume();
        reload();
        refreshPermissionBanner();
    }

    private void refreshPermissionBanner() {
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
                    refreshStats();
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
            new GlassDialogBuilder(requireContext())
                    .setTitle("需要开启无障碍服务")
                    .setMessage("录制和运行脚本都依赖无障碍服务。\n"
                            + "请在「设置 → 无障碍 → 已安装的服务」中找到本应用并开启。")
                    .setNegativeButton("稍后", null)
                    .setPositiveButton("去开启", (d, w) ->
                            PermissionUtils.openAccessibilitySettings(requireContext()))
                    .show();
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
