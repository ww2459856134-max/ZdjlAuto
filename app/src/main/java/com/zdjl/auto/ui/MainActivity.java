package com.zdjl.auto.ui;

import android.content.Intent;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.core.widget.NestedScrollView;
import androidx.constraintlayout.widget.ConstraintLayout;
import androidx.compose.ui.platform.ComposeView;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.RecyclerView;

import android.widget.AbsListView;
import android.widget.ScrollView;

import com.zdjl.auto.R;

/**
 * 主界面：底部四栏导航 —— 我的脚本 / 脚本市场 / 论坛 / 我的。
 *
 * <p>对应自动精灵的产品结构。论坛栏在这里实现为「常用动作模板 + 使用说明」，
 * 因为真正的论坛需要服务端，本工程是可离线运行的单机版本。
 */
public class MainActivity extends AppCompatActivity {

    public static final int TAB_SCRIPTS = 0;
    public static final int TAB_MARKET = 1;
    public static final int TAB_FORUM = 2;
    public static final int TAB_MINE = 3;

    private PillBottomNav navView;

    /** v2.37.70 底栏底部悬空基准（随样式变化：经典 0，液态玻璃/悬浮导航 12dp），applyNavStyle 更新。 */
    private int navBaseBottomMargin = 0;

    private final Fragment[] fragments = new Fragment[4];
    private int currentTab = -1;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // v2.37.21 界面风格：必须在 setContentView 之前把 colorBackground /
        // windowBackground / colorSurface 系列写回主题，否则布局已经按玻璃值
        // 解析完了，再改主题也追不回来。
        Skin.apply(this);
        // v2.37.7 修复底部白条：内容延伸进系统栏区域，导航栏与手势区继续透出玻璃底，
        // 不再留下一条没有被绘制、露出窗口白底的空白。
        setupEdgeToEdge();
        setContentView(R.layout.activity_main);
        applyBottomInset();

        // v2.37.25 自定义背景：布局建好后把根节点的玻璃渐变换成照片。
        // 放在 setContentView 之后而不是之前——根布局的背景属性在 inflate
        // 那一刻就固化了，事后只能直接换 View 的 background。
        CustomBackground.bind(this, findViewById(android.R.id.content));

        // v2.36.19 主题切换跨重建动画：重建后的新界面就绪，续播圆形扩散
        ThemeReveal.consumePending(this);

        // 悬浮球开关若已打开，App 启动时自动恢复服务
        com.zdjl.auto.service.FloatingService.ensureStartedIfEnabled(this);

        // v2.37.104 上次崩溃留痕展示：闪退后首次进入主界面弹窗展示堆栈
        showLastCrashDialog();

        navView = findViewById(R.id.bottom_nav);
        // v2.37.32 TouchTool 皮肤：底部导航对齐为 任务/工具/设置 三项
        boolean ttNav = com.zdjl.auto.ui.Skin.current(this)
                == com.zdjl.auto.ui.Skin.TOUCHTOOL;
        if (ttNav) {
            navView.getMenu().removeItem(R.id.nav_forum);
            navView.getMenu().findItem(R.id.nav_scripts).setTitle("任务");
            navView.getMenu().findItem(R.id.nav_market).setTitle("工具");
            navView.getMenu().findItem(R.id.nav_mine).setTitle("设置");
            navView.getMenu().findItem(R.id.nav_market)
                    .setIcon(R.drawable.ic_pill_grid);
        }
        // v2.37.67 自绘胶囊导航：v2.37.70 起按设置的底栏样式应用（含重建条目）
        applyNavStyle();
        navView.setOnItemSelectedListener(item -> {
            int id = item.getItemId();
            if (id == R.id.nav_scripts) {
                switchTab(TAB_SCRIPTS);
            } else if (id == R.id.nav_market) {
                // TouchTool 皮肤下第二个 Tab 是「工具」宫格
                switchTab(ttNav ? TAB_FORUM : TAB_MARKET);
            } else if (id == R.id.nav_forum) {
                switchTab(TAB_FORUM);
            } else if (id == R.id.nav_mine) {
                switchTab(TAB_MINE);
            }
            return true;
        });

        // v2.36.21 修复：主题切换触发 Activity 重建后回到主页——
        // 重建（savedInstanceState 非空）时恢复之前的标签页；冷启动仍进主页
        int restoreTab = savedInstanceState != null
                ? savedInstanceState.getInt(KEY_TAB, TAB_SCRIPTS)
                : TAB_SCRIPTS;
        switchTab(restoreTab);
        // v2.37.32 TouchTool 皮肤下没有「模板」菜单项，恢复时映射到「工具」
        if (ttNav && restoreTab == TAB_FORUM) {
            navView.setSelectedItemId(R.id.nav_market);
        } else {
            navView.setSelectedItemId(tabToNavId(restoreTab));
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        // v2.37.141：隐藏后台（最近任务列表隐藏本应用）每次回到前台重新应用
        com.zdjl.auto.util.FeatureSettings.applyHideFromRecents(this);
    }

    private static final String KEY_TAB = "currentTab";

    private int tabToNavId(int tab) {
        switch (tab) {
            case TAB_MARKET:
                return R.id.nav_market;
            case TAB_FORUM:
                return R.id.nav_forum;
            case TAB_MINE:
                return R.id.nav_mine;
            default:
                return R.id.nav_scripts;
        }
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        outState.putInt(KEY_TAB, currentTab < 0 ? TAB_SCRIPTS : currentTab);
        super.onSaveInstanceState(outState);
    }

    /** 切换底部标签页。 */
    public void switchTab(int tab) {
        if (tab == currentTab) {
            return;
        }
        if (fragments[tab] == null) {
            fragments[tab] = createFragment(tab);
        }
        // v2.37.77 快速切换卡顿修复：replace 每次销毁并重建整棵视图树
        // （inflate + RecyclerView 全量重绑），改为 add + show/hide 复用已建页面
        androidx.fragment.app.FragmentTransaction tx = getSupportFragmentManager().beginTransaction();
        java.util.List<Fragment> ours = new java.util.ArrayList<>();
        for (Fragment f : fragments) {
            if (f != null) {
                ours.add(f);
            }
        }
        // 进程重建后 FragmentManager 里可能残留系统恢复的旧实例，先移除
        for (Fragment f : new java.util.ArrayList<>(getSupportFragmentManager().getFragments())) {
            if (!ours.contains(f)) {
                tx.remove(f);
            }
        }
        for (int i = 0; i < fragments.length; i++) {
            Fragment f = fragments[i];
            if (f == null) {
                continue;
            }
            if (i == tab) {
                if (f.isAdded()) {
                    tx.show(f);
                } else {
                    tx.add(R.id.fragment_container, f);
                }
            } else if (f.isAdded() && !f.isHidden()) {
                tx.hide(f);
            }
        }
        tx.commit();
        currentTab = tab;

        // v2.37.69 胶囊悬浮在内容之上（对齐 XGesture：内容从胶囊底下穿过）。
        // v2.37.77 让位改 post 异步，不再 executePendingTransactions 同步阻塞主线程
        View container = findViewById(R.id.fragment_container);
        if (container != null) {
            container.post(this::applyNavClearance);
        }

        // v2.37.74 同步 Compose 玻璃导航选中态
        boolean tt = com.zdjl.auto.ui.Skin.current(this)
                == com.zdjl.auto.ui.Skin.TOUCHTOOL;
        NavBridge.setSelectedIndex(tabToIdx(tab, tt));

        int menuId;
        switch (tab) {
            case TAB_MARKET:
                menuId = R.id.nav_market;
                break;
            case TAB_FORUM:
                // v2.37.32 TouchTool 皮肤没有「模板」菜单项，映射到「工具」
                menuId = Skin.current(this) == Skin.TOUCHTOOL
                        ? R.id.nav_market : R.id.nav_forum;
                break;
            case TAB_MINE:
                menuId = R.id.nav_mine;
                break;
            default:
                menuId = R.id.nav_scripts;
                break;
        }
        if (navView.getSelectedItemId() != menuId) {
            navView.setSelectedItemId(menuId);
        }

        // v2.37.139：应用内推送更新——每次进入主界面（6 小时内最多一次）
        // 自动检查 GitHub Releases / update.json；有新版本直接弹更新卡片。
        // 延迟到导航/首帧完成后执行，避免和崩溃留痕弹窗同时抢焦点。
        View updateAnchor = findViewById(android.R.id.content);
        if (updateAnchor != null) {
            updateAnchor.postDelayed(() -> {
                try {
                    com.zdjl.auto.ui.about.AppUpdater.autoCheck(this);
                } catch (Throwable ignored) {
                }
            }, 1500L);
        }
    }

    @NonNull
    private Fragment createFragment(int tab) {
        switch (tab) {
            case TAB_MARKET:
                return new MarketFragment();
            case TAB_FORUM:
                // v2.37.32 TouchTool 皮肤：复用该 Tab 承载「工具」宫格
                if (com.zdjl.auto.ui.Skin.current(this)
                        == com.zdjl.auto.ui.Skin.TOUCHTOOL) {
                    return new ToolsFragment();
                }
                return new TemplatesFragment();
            case TAB_MINE:
                return new MineFragment();
            default:
                return new ScriptListFragment();
        }
    }

    /** 从脚本市场导入成功后跳回"我的脚本"。 */
    public void jumpToMyScripts() {
        switchTab(TAB_SCRIPTS);
    }

    /**
     * v2.37.70 按设置的底栏样式（经典毛玻璃/液态玻璃/Miuix 悬浮导航）应用外观。
     * v2.37.74 起 Miuix 悬浮导航改用 XGesture 原样搬来的 Compose 玻璃导航
     * （IosLiquidGlassNavigationBar），经典/液态两档仍走自绘 PillBottomNav。
     */
    private void applyNavStyle() {
        int d = Math.round(getResources().getDisplayMetrics().density);
        int style = BottomNavStyle.get(this);
        View host = findViewById(R.id.bottom_nav_host);
        PillBottomNav pill = findViewById(R.id.bottom_nav);
        ComposeView composeView = findViewById(R.id.bottom_nav_compose);
        if (host == null || pill == null || composeView == null) {
            return;
        }
        boolean ttNav = com.zdjl.auto.ui.Skin.current(this)
                == com.zdjl.auto.ui.Skin.TOUCHTOOL;
        ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) host.getLayoutParams();

        if (style == BottomNavStyle.CLASSIC) {
            pill.setMode(BottomNavStyle.CLASSIC);
            pill.setGlassFrame(R.drawable.bg_glass_nav);
            lp.height = 80 * d;
            lp.leftMargin = 0;
            lp.rightMargin = 0;
            navBaseBottomMargin = 0;
            setComposeHeight(composeView, ViewGroup.LayoutParams.MATCH_PARENT);
            pill.setVisibility(View.VISIBLE);
            composeView.setVisibility(View.GONE);
            pill.rebuildItems();
        } else if (style == BottomNavStyle.LIQUID) {
            pill.setMode(BottomNavStyle.LIQUID);
            pill.setGlassFrame(R.drawable.bg_glass_nav_pill);
            lp.height = 64 * d;
            lp.leftMargin = 24 * d;
            lp.rightMargin = 24 * d;
            navBaseBottomMargin = 12 * d;
            setComposeHeight(composeView, ViewGroup.LayoutParams.MATCH_PARENT);
            pill.setVisibility(View.VISIBLE);
            composeView.setVisibility(View.GONE);
            pill.rebuildItems();
        } else {
            // Miuix 悬浮导航：XGesture 原样玻璃导航（Compose）。
            // v2.37.76：组件自身高度 showLabels=true 时为 62dp，内部还垫
            // 8dp+手势条的底部 padding，外层不能写死高度——写死 56dp 会把
            // 文字整段裁掉（未选中项标签消失、选中项文字叠在图标上）。
            lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
            lp.leftMargin = 24 * d;
            lp.rightMargin = 24 * d;
            navBaseBottomMargin = 12 * d;
            setComposeHeight(composeView, ViewGroup.LayoutParams.WRAP_CONTENT);
            pill.setVisibility(View.GONE);
            composeView.setVisibility(View.VISIBLE);
            // v2.37.75 修复：之前从未 setContent，ComposeView 是空壳，底栏整条消失
            NavBridge.bind(composeView);
            syncNavBridgeItems(ttNav);
        }
        host.setLayoutParams(lp);
        ViewCompat.requestApplyInsets(host);
        applyNavClearance();
    }

    /** ComposeView 的布局高度（MIUIX 档 wrap_content 让组件自量尺寸）。 */
    private void setComposeHeight(View composeView, int h) {
        ViewGroup.LayoutParams clp = composeView.getLayoutParams();
        clp.height = h;
        composeView.setLayoutParams(clp);
    }

    /** 把当前皮肤/样式的菜单项喂给 Compose 玻璃导航，并接上点击回调。 */
    private void syncNavBridgeItems(boolean ttNav) {
        java.util.List<Integer> icons = new java.util.ArrayList<>();
        java.util.List<String> labels = new java.util.ArrayList<>();
        icons.add(R.drawable.ic_pill_clipboard);
        labels.add(ttNav ? "任务" : getString(R.string.nav_scripts));
        icons.add(ttNav ? R.drawable.ic_pill_grid : R.drawable.ic_pill_search);
        labels.add(ttNav ? "工具" : getString(R.string.nav_market));
        if (!ttNav) {
            icons.add(R.drawable.ic_pill_pencil);
            labels.add(getString(R.string.nav_templates));
        }
        icons.add(R.drawable.ic_pill_user);
        labels.add(ttNav ? "设置" : getString(R.string.nav_mine));

        int[] iconArr = new int[icons.size()];
        for (int i = 0; i < icons.size(); i++) {
            iconArr[i] = icons.get(i);
        }
        NavBridge.setItems(iconArr, labels.toArray(new String[0]));
        final boolean tt = ttNav;
        NavBridge.setOnItemClick(new NavBridge.OnNavItemClick() {
            @Override
            public void invoke(int idx) {
                switchTab(idxToTab(idx, tt));
            }
        });
    }

    /** Compose 导航下标 → tab 常量（TouchTool 皮肤没有「模板」项）。 */
    private static int idxToTab(int idx, boolean ttNav) {
        if (ttNav) {
            switch (idx) {
                case 1:
                    return TAB_FORUM; // 「工具」宫格
                case 2:
                    return TAB_MINE;
                default:
                    return TAB_SCRIPTS;
            }
        }
        switch (idx) {
            case 1:
                return TAB_MARKET;
            case 2:
                return TAB_FORUM;
            case 3:
                return TAB_MINE;
            default:
                return TAB_SCRIPTS;
        }
    }

    /** tab 常量 → Compose 导航下标（用于切换 tab 时同步选中态）。 */
    private static int tabToIdx(int tab, boolean ttNav) {
        if (ttNav) {
            switch (tab) {
                case TAB_FORUM:
                    return 1;
                case TAB_MINE:
                    return 2;
                default:
                    return 0;
            }
        }
        switch (tab) {
            case TAB_MARKET:
                return 1;
            case TAB_FORUM:
                return 2;
            case TAB_MINE:
                return 3;
            default:
                return 0;
        }
    }

    /**
     * v2.37.69 胶囊底栏悬浮在内容之上后，给当前页的滚动列表垫底部让位空间：
     * clipToPadding=false + paddingBottom = 原 padding + 让位高度 + 手势条高度。
     * 让位高度随底栏样式变化（见 {@link BottomNavStyle#clearanceDp}）。
     */
    private void applyNavClearance() {
        // v2.37.77：去掉 executePendingTransactions（切换卡顿来源之一）；
        // 调用方已用 container.post 保证事务完成后执行
        View root = findViewById(R.id.fragment_container);
        if (root instanceof ViewGroup) {
            applyClearanceRecursive((ViewGroup) root);
        }
    }

    private void applyClearanceRecursive(View v) {
        if (v instanceof RecyclerView || v instanceof AbsListView
                || v instanceof NestedScrollView || v instanceof ScrollView) {
            applyClearanceTo(v);
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                applyClearanceRecursive(g.getChildAt(i));
            }
        }
    }

    private void applyClearanceTo(final View v) {
        // v2.37.77 防重复叠加：以前每次切 tab 都会重设 insets 监听，
        // basePad 取的是已含上次让位的 padding，越切越大。
        // tag 存已应用的让位 dp；样式切换让位变化时允许重设
        final int density = Math.round(getResources().getDisplayMetrics().density);
        final int clearanceDp = BottomNavStyle.clearanceDp(BottomNavStyle.get(this));
        if (Integer.valueOf(clearanceDp).equals(v.getTag(R.id.fragment_container))) {
            ViewCompat.requestApplyInsets(v);
            return;
        }
        final int clearance = clearanceDp * density;
        final int basePad = v.getPaddingBottom();
        ((ViewGroup) v).setClipToPadding(false);
        v.setTag(R.id.fragment_container, clearanceDp);
        ViewCompat.setOnApplyWindowInsetsListener(v, (vv, insets) -> {
            int navBar = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom;
            vv.setPadding(vv.getPaddingLeft(), vv.getPaddingTop(),
                    vv.getPaddingRight(), basePad + clearance + navBar);
            return insets;
        });
        ViewCompat.requestApplyInsets(v);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        // 转发给当前 Fragment，录制授权的回调在 ScriptListFragment 里处理
        for (Fragment f : fragments) {
            if (f != null && f.isAdded()) {
                f.onActivityResult(requestCode, resultCode, data);
            }
        }
    }

    /**
     * v2.37.7 边到边显示：内容铺满整屏，状态栏与导航栏透明。
     * 底部导航的玻璃会一直延伸到手势条下方，消除底部白条。
     */
    /** v2.37.104 上次崩溃堆栈展示：可复制全文，确认后清除记录。 */
    private void showLastCrashDialog() {
        final String log = com.zdjl.auto.util.CrashReporter.readLast(this);
        if (log == null) {
            return;
        }
        new GlassDialogBuilder(this)
                .setTitle("检测到上次异常退出")
                .setMessage("请截图此页发给开发者，便于定位闪退原因。\n\n"
                        + (log.length() > 2600 ? log.substring(0, 2600) + " …" : log))
                .setPositiveButton("复制并清除", (d, w) -> {
                    android.content.ClipboardManager cm =
                            (android.content.ClipboardManager) getSystemService(
                                    CLIPBOARD_SERVICE);
                    if (cm != null) {
                        cm.setPrimaryClip(android.content.ClipData.newPlainText(
                                "crash", log));
                        android.widget.Toast.makeText(this, "已复制崩溃日志",
                                android.widget.Toast.LENGTH_SHORT).show();
                    }
                    com.zdjl.auto.util.CrashReporter.clear(this);
                })
                .setNegativeButton("下次再说", null)
                .show();
    }

    private void setupEdgeToEdge() {
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= 29) {
            getWindow().setNavigationBarDividerColor(Color.TRANSPARENT);
            getWindow().setStatusBarContrastEnforced(false);
            getWindow().setNavigationBarContrastEnforced(false);
        }
        WindowInsetsControllerCompat c = WindowCompat.getInsetsController(
                getWindow(), getWindow().getDecorView());
        if (c != null) {
            // v2.37.21 状态栏图标颜色：主题里 windowLightStatusBar 默认 false
            // （浅色图标），但玻璃皮肤的背景是浅色渐变，必须用深色图标；
            // 经典皮肤则保留主题值。这里读主题而不是写死 true，
            // 否则两套皮肤里总有一套状态栏图标看不清。
            TypedValue tv = new TypedValue();
            boolean lightIcons = !(getTheme().resolveAttribute(
                    android.R.attr.windowLightStatusBar, tv, true) && tv.data != 0);
            // v2.37.25：自定义背景的照片明暗不可控，玻璃皮肤下统一用浅色图标
            if (CustomBackground.isEnabled(this) && Skin.hasGlassEffects(this)) {
                lightIcons = false;
            }
            c.setAppearanceLightStatusBars(lightIcons);
            c.setAppearanceLightNavigationBars(true);
        }
    }

    /**
     * v2.37.7 内边距处理（v2.37.70 改为按底栏样式悬空）：
     * 底部——导航栏底部 margin = 样式悬空基准 + 手势条高度；
     * 顶部——把状态栏高度垫给根布局，避免工具栏被状态栏压住。
     */
    private void applyBottomInset() {
        final View host = findViewById(R.id.bottom_nav_host);
        if (host != null) {
            ViewCompat.setOnApplyWindowInsetsListener(host, (v, insets) -> {
                int navBar = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom;
                // v2.37.76 Miuix 档：IosLiquidGlassNavigationBar 内部自己避让手势条
                // （8dp + navBar 底 padding），外层不再叠加，否则双重让位、胶囊悬空过高
                boolean miuix = BottomNavStyle.get(this) == BottomNavStyle.MIUIX;
                ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) v.getLayoutParams();
                lp.bottomMargin = navBaseBottomMargin + (miuix ? 0 : navBar);
                v.setLayoutParams(lp);
                return insets;
            });
            ViewCompat.requestApplyInsets(host);
        }

        // 顶部：给页面容器垫状态栏高度（各页工具栏随之整体下移），
        // 根布局背景仍铺满全屏，不会在状态栏下方露出缝
        final View contentHost = findViewById(R.id.fragment_container);
        if (contentHost != null) {
            final int baseTop = contentHost.getPaddingTop();
            ViewCompat.setOnApplyWindowInsetsListener(contentHost, (v, insets) -> {
                int status = insets.getInsets(WindowInsetsCompat.Type.statusBars()).top;
                v.setPadding(v.getPaddingLeft(), baseTop + status,
                        v.getPaddingRight(), v.getPaddingBottom());
                return insets;
            });
            ViewCompat.requestApplyInsets(host);
        }
    }
}
