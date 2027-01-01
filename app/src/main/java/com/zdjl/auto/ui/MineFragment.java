package com.zdjl.auto.ui;

import android.os.Build;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.google.android.material.materialswitch.MaterialSwitch;
import com.zdjl.auto.BuildConfig;
import com.zdjl.auto.util.Prefs;
import com.zdjl.auto.R;
import com.zdjl.auto.data.ScriptRepository;
import com.zdjl.auto.model.Script;
import com.zdjl.auto.service.FloatingService;
import com.zdjl.auto.util.PermissionUtils;
import com.zdjl.auto.ui.setting.SettingWidgetHero;
import com.zdjl.auto.util.TaskRunner;

import java.util.List;

/** "我的"页：权限状态、使用统计、设置入口与说明。 */
public class MineFragment extends Fragment {

    private TextView accessibilityStatus;
    private com.zdjl.auto.ui.setting.SettingRevealAnimator permissionReveal;
    private TextView statsView;
    private TextView captureModeValue;
    private TextView shizukuValue;
    private TextView bleHidValue;
    /** v2.37.25 自定义背景行的两个显示控件。 */
    private TextView bgImageValue;
    private android.widget.ImageView bgImageThumb;

    /** v2.37.25 相册选图请求码。和 OCR 包导入的 9001 必须错开。 */
    private static final int REQ_PICK_BG = 9002;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        // v2.37.144 闪退根治：设置页直接使用 Activity 的主题（Theme.Zdjl 已对齐
        // Material3 Expressive，并含全部 TouchTool 尺寸/行卡 attrs），动态取色在
        // Activity preCreated 已安全 applyStyle 在原主题上。
        // 不再另建 ContextThemeWrapper(Theme_TTSetting) 后二次套动态 overlay：
        // 真实机上那会把基础主题替换成 ThemeOverlay.PersonalizedColors，导致
        // ImageView 的 ?attr/selectableItemBackgroundBorderless 解析失败崩在
        // fragment_mine 第 48 行。
        return inflater.inflate(R.layout.fragment_mine, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        try {
            setupViews(view);
        } catch (Throwable t) {
            android.util.Log.e("ZdjlMine", "setupViews failed", t);
            // v2.26.1 定位用：页面出错不再闪退，直接在页面上显示异常
            TextView err = new TextView(requireContext());
            java.io.StringWriter sw = new java.io.StringWriter();
            t.printStackTrace(new java.io.PrintWriter(sw));
            err.setText("页面加载出错：\n" + sw.toString());
            err.setTextSize(11);
            err.setTextIsSelectable(true);
            android.view.ViewGroup host = (android.view.ViewGroup) view;
            if (host.getChildCount() > 0 && host.getChildAt(0) instanceof android.view.ViewGroup) {
                host = (android.view.ViewGroup) host.getChildAt(0);
            }
            host.addView(err);
        }
    }

    /** 原 onViewCreated 主体（v2.26.1 包一层防闪退）。 */
    private void setupViews(@NonNull View view) {
        accessibilityStatus = view.findViewById(R.id.status_accessibility);
        statsView = view.findViewById(R.id.mine_stats);

        // v2.37.141：Hero 行已替换为 TouchTool 的「功能启用」总开关（需无障碍服务在线）
        view.findViewById(R.id.row_accessibility).setOnClickListener(v ->
                onMasterEnableClicked());
        setupPermissionGroup(view);
        view.findViewById(R.id.row_about).setOnClickListener(v ->
                startActivity(new android.content.Intent(requireContext(),
                        com.zdjl.auto.ui.about.AboutActivity.class)));

        setupFloatingSwitch(view);
        setupCoordScaleSwitch(view);
        setupDarkModeSwitch(view);
        setupShizukuRow(view);
        setupBleHidRow(view);
        setupFeatureSwitches(view);
        setupTaskBehaviorSwitches(view);
        setupCacheRow(view);

        // 取图模式（截图模式/录屏模式）
        TextView modeValue = view.findViewById(R.id.capture_mode_value);
        modeValue.setText(com.zdjl.auto.service.ScreenCapture.modeName(requireContext()));
        captureModeValue = modeValue;
        view.findViewById(R.id.row_capture_mode).setOnClickListener(v ->
                com.zdjl.auto.service.ScreenCapture.showModePicker(requireActivity(),
                        () -> {
                            if (captureModeValue != null) {
                                captureModeValue.setText(
                                        com.zdjl.auto.service.ScreenCapture.modeName(requireContext()));
                            }
                        }));

        view.findViewById(R.id.row_help).setOnClickListener(v -> showHelp());
        setupSkinRow(view);
        setupDynamicColorRow(view);
        setupAutoBackupRow(view);
        setupNavStyleRow(view);
        setupBackgroundRow(view);
        setupGlassTuningRow(view);
        setupCrashRow(view);
        setupTemplateRow(view);
        setupBaiduOcrRow(view);
        setupOcrPackRow(view);
        setupTriggerRow(view);

        TextView version = view.findViewById(R.id.mine_version);
        version.setText("版本 " + BuildConfig.VERSION_NAME);

        refresh();
        // v2.37.25 从相册回来时 onResume 会先于 onActivityResult 跑，先刷一次
        refreshBackgroundRow();
    }

    @Override
    public void onResume() {
        super.onResume();
        refresh();
        refreshShizuku();
        refreshBleHid();
        refreshCacheRow();
    }

    // ────────────────────────────────────────── v2.37.141 点击助手设置页功能移植

    /** 功能启用：需无障碍服务可用；关闭时停止正在运行的任务。 */
    private void onMasterEnableClicked() {
        final android.content.Context ctx = requireContext();
        if (com.zdjl.auto.util.FeatureSettings.isAppEnabled(ctx)) {
            com.zdjl.auto.util.FeatureSettings.setAppEnabled(ctx, false);
            try {
                com.zdjl.auto.service.ScriptEngine.get(ctx.getApplicationContext()).stopAll();
            } catch (Throwable ignored) {
            }
            Toast.makeText(ctx, "功能已关闭", Toast.LENGTH_SHORT).show();
            refresh();
            return;
        }
        if (PermissionUtils.isAccessibilityEnabled(ctx)) {
            com.zdjl.auto.util.FeatureSettings.setAppEnabled(ctx, true);
            Toast.makeText(ctx, "功能已启用", Toast.LENGTH_SHORT).show();
            refresh();
            return;
        }
        // 与 TouchTool 一致：无障碍未就绪时只做引导，不偷偷写入总开关
        com.zdjl.auto.shizuku.ShizukuAccessibility.promptEnable(ctx, () -> {
            if (!isAdded()) return;
            if (PermissionUtils.isAccessibilityEnabled(requireContext())) {
                com.zdjl.auto.util.FeatureSettings.setAppEnabled(requireContext(), true);
                Toast.makeText(requireContext(), "功能已启用", Toast.LENGTH_SHORT).show();
                refresh();
            }
        });
    }

    private void setupFeatureSwitches(View view) {
        final android.content.Context ctx = requireContext().getApplicationContext();
        // 前台服务
        com.zdjl.auto.ui.setting.SettingWidgetSwitch fg =
                view.findViewById(R.id.row_foreground_service);
        if (fg != null) {
            fg.setChecked(com.zdjl.auto.util.FeatureSettings.isKeepAliveEnabled(ctx));
            fg.setOnSwitchClickListener(v -> {
                boolean on = fg.isChecked();
                if (on) requestNotificationPermissionIfNeeded();
                com.zdjl.auto.service.KeepAliveService.setEnabled(ctx, on);
                Toast.makeText(requireContext(),
                        on ? "前台服务已开启" : "前台服务已关闭", Toast.LENGTH_SHORT).show();
            });
        }
        // 隐藏后台（最近任务列表）
        com.zdjl.auto.ui.setting.SettingWidgetSwitch hb =
                view.findViewById(R.id.row_hide_background);
        if (hb != null) {
            hb.setChecked(com.zdjl.auto.util.FeatureSettings.isHideBackgroundEnabled(ctx));
            hb.setOnSwitchClickListener(v -> {
                com.zdjl.auto.util.FeatureSettings.setHideBackgroundEnabled(ctx, hb.isChecked());
                com.zdjl.auto.util.FeatureSettings.applyHideFromRecents(requireActivity());
                Toast.makeText(requireContext(), hb.isChecked()
                        ? "已从最近任务列表隐藏" : "已在最近任务列表显示", Toast.LENGTH_SHORT).show();
            });
        }
    }

    private interface BoolPrefSetter {
        void set(android.content.Context context, boolean on);
    }

    private void bindSwitch(View view, int id, boolean checked, BoolPrefSetter setter) {
        com.zdjl.auto.ui.setting.SettingWidgetSwitch row = view.findViewById(id);
        if (row == null) return;
        row.setChecked(checked);
        row.setOnSwitchClickListener(v -> {
            boolean on = row.isChecked();
            setter.set(requireContext().getApplicationContext(), on);
            Toast.makeText(requireContext(), on ? "已开启" : "已关闭", Toast.LENGTH_SHORT).show();
        });
    }

    private void setupTaskBehaviorSwitches(View view) {
        android.content.Context ctx = requireContext().getApplicationContext();
        bindSwitch(view, R.id.row_gesture_trace,
                com.zdjl.auto.util.FeatureSettings.isGestureTraceEnabled(ctx),
                com.zdjl.auto.util.FeatureSettings::setGestureTraceEnabled);
        bindSwitch(view, R.id.row_target_mark,
                com.zdjl.auto.util.FeatureSettings.isTargetMarkEnabled(ctx),
                com.zdjl.auto.util.FeatureSettings::setTargetMarkEnabled);
        bindSwitch(view, R.id.row_running_tips,
                com.zdjl.auto.util.FeatureSettings.isRunningTipsEnabled(ctx),
                com.zdjl.auto.util.FeatureSettings::setRunningTipsEnabled);
        bindSwitch(view, R.id.row_detail_log,
                com.zdjl.auto.util.FeatureSettings.isDetailLogEnabled(ctx),
                com.zdjl.auto.util.FeatureSettings::setDetailLogEnabled);
        bindSwitch(view, R.id.row_reset_log,
                com.zdjl.auto.util.FeatureSettings.isResetLogEnabled(ctx),
                com.zdjl.auto.util.FeatureSettings::setResetLogEnabled);
        bindSwitch(view, R.id.row_volume_stop,
                com.zdjl.auto.util.FeatureSettings.isVolumeKeyStopEnabled(ctx),
                com.zdjl.auto.util.FeatureSettings::setVolumeKeyStopEnabled);
    }

    private void setupCacheRow(View view) {
        com.zdjl.auto.ui.setting.SettingWidgetNormal row = view.findViewById(R.id.row_clean_cache);
        if (row == null) return;
        row.setDescription(cleanCacheDescription());
        row.setOnClickListener(v -> showCleanCacheDialog(row));
    }

    private void refreshCacheRow() {
        View root = getView();
        if (root == null) return;
        com.zdjl.auto.ui.setting.SettingWidgetNormal row = root.findViewById(R.id.row_clean_cache);
        if (row != null) row.setDescription(cleanCacheDescription());
    }

    private String cleanCacheDescription() {
        return "点击清理任务日志、更新下载与临时文件缓存。\n当前: "
                + com.zdjl.auto.util.CacheCleaner.sizeLabel(requireContext());
    }

    private void showCleanCacheDialog(com.zdjl.auto.ui.setting.SettingWidgetNormal row) {
        final android.content.Context ctx = requireContext();
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(ctx)
                .setTitle("清理缓存")
                .setMessage("当前缓存: " + com.zdjl.auto.util.CacheCleaner.sizeLabel(ctx)
                        + "\n\n将清除日志、更新下载包与临时文件缓存，不影响脚本和设置。")
                .setPositiveButton("清理", (d, w) -> {
                    long freed = com.zdjl.auto.util.CacheCleaner.clear(ctx);
                    row.setDescription(cleanCacheDescription());
                    Toast.makeText(ctx, "已清理 " + com.zdjl.auto.util.CacheCleaner.formatSize(freed),
                            Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    // ────────────────────────────────────────── v2.37.145 权限设置（TouchTool 可折叠分组）

    private void setupPermissionGroup(View view) {
        View entry = view.findViewById(R.id.row_permission_entry);
        View group = view.findViewById(R.id.permission_group);
        if (entry == null || group == null) return;
        // 与 TouchTool 相同：默认收起，点击 entry 用 SettingRevealAnimator 200ms 划出/收起
        group.setVisibility(View.GONE);
        permissionReveal = new com.zdjl.auto.ui.setting.SettingRevealAnimator(group);
        permissionReveal.apply(false, false);
        entry.setOnClickListener(v -> {
            boolean expand = group.getVisibility() != View.VISIBLE;
            permissionReveal.apply(expand, true);
            ((com.zdjl.auto.ui.setting.SettingWidgetNormal) entry).setDescription(
                    expand ? "点击收起" : "点击展开或收起全部权限相关设置");
        });

        // 悬浮窗权限
        com.zdjl.auto.ui.setting.SettingWidgetSwitch overlay =
                view.findViewById(R.id.row_permission_overlay);
        if (overlay != null) {
            overlay.setOnSwitchClickListener(v -> {
                PermissionUtils.openOverlaySettings(requireContext());
                refreshPermissionGroup();
            });
        }
        // 通知权限
        com.zdjl.auto.ui.setting.SettingWidgetSwitch notify =
                view.findViewById(R.id.row_permission_notification);
        if (notify != null) {
            notify.setOnSwitchClickListener(v -> {
                if (hasNotificationPermission()) {
                    PermissionUtils.openAppSettings(requireContext());
                } else {
                    requestNotificationPermissionIfNeeded();
                }
                refreshPermissionGroup();
            });
        }
        // 电池优化
        com.zdjl.auto.ui.setting.SettingWidgetSwitch battery =
                view.findViewById(R.id.row_permission_battery);
        if (battery != null) {
            battery.setOnSwitchClickListener(v -> {
                if (isIgnoringBatteryOptimization()) {
                    try {
                        startActivity(new android.content.Intent(android.provider.Settings
                                .ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
                    } catch (Throwable t) {
                        PermissionUtils.openAppSettings(requireContext());
                    }
                } else {
                    try {
                        startActivity(new android.content.Intent(android.provider.Settings
                                .ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                android.net.Uri.parse("package:" + requireContext().getPackageName())));
                    } catch (Throwable t) {
                        PermissionUtils.openAppSettings(requireContext());
                    }
                }
                refreshPermissionGroup();
            });
        }
        // 所有文件访问
        com.zdjl.auto.ui.setting.SettingWidgetSwitch storage =
                view.findViewById(R.id.row_permission_storage);
        if (storage != null) {
            storage.setOnSwitchClickListener(v -> {
                try {
                    startActivity(new android.content.Intent(android.provider.Settings
                            .ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                            android.net.Uri.parse("package:" + requireContext().getPackageName())));
                } catch (Throwable t) {
                    try {
                        startActivity(new android.content.Intent(android.provider.Settings
                                .ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
                    } catch (Throwable ignored) {
                        PermissionUtils.openAppSettings(requireContext());
                    }
                }
                refreshPermissionGroup();
            });
        }
        refreshPermissionGroup();
    }

    private boolean hasNotificationPermission() {
        return requireContext().checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                == android.content.pm.PackageManager.PERMISSION_GRANTED;
    }

    private boolean isIgnoringBatteryOptimization() {
        android.os.PowerManager pm = (android.os.PowerManager)
                requireContext().getSystemService(android.content.Context.POWER_SERVICE);
        return pm != null && pm.isIgnoringBatteryOptimizations(requireContext().getPackageName());
    }

    private boolean isAllFilesAccessGranted() {
        try {
            return android.os.Environment.isExternalStorageManager();
        } catch (Throwable ignored) {
            // 个别 ROM / 单测环境没有 StorageVolume 实现，按未授权处理即可
            return false;
        }
    }

    /** 权限开关不直接写偏好：始终显示系统真实授权状态（点击去系统授权，返回后刷新）。 */
    private void refreshPermissionGroup() {
        if (!isAdded()) return;
        View root = getView();
        if (root == null) return;
        android.content.Context ctx = requireContext();
        com.zdjl.auto.ui.setting.SettingWidgetSwitch overlay =
                root.findViewById(R.id.row_permission_overlay);
        if (overlay != null) overlay.setChecked(PermissionUtils.canDrawOverlays(ctx));
        com.zdjl.auto.ui.setting.SettingWidgetSwitch notify =
                root.findViewById(R.id.row_permission_notification);
        if (notify != null) notify.setChecked(hasNotificationPermission());
        com.zdjl.auto.ui.setting.SettingWidgetSwitch battery =
                root.findViewById(R.id.row_permission_battery);
        if (battery != null) battery.setChecked(isIgnoringBatteryOptimization());
        com.zdjl.auto.ui.setting.SettingWidgetSwitch storage =
                root.findViewById(R.id.row_permission_storage);
        if (storage != null) storage.setChecked(isAllFilesAccessGranted());
    }

    /**
     * v2.37.21 界面风格入口：液态玻璃 / 经典白底。
     *
     * <p>选中后调 {@link Skin#switchTo}：截当前界面快照 → 写偏好 →
     * 借夜间模式那条链路触发 Activity 重建 → 新界面从点击的这行位置
     * 圆形扩散揭开。跟标题栏那个深色模式按钮是同一套动画。
     */
    private void setupSkinRow(View view) {
        TextView value = view.findViewById(R.id.skin_value);
        if (value != null) {
            value.setText(Skin.name(requireContext()));
        }
        View row = view.findViewById(R.id.row_skin);
        if (row != null) {
            row.setOnClickListener(v -> showSkinPicker(v));
        }
    }

    // ────────────────────────────────────────── v2.37.140 动态颜色（TouchTool 移植）

    private void setupDynamicColorRow(View view) {
        com.zdjl.auto.ui.setting.SettingWidgetSwitch row =
                view.findViewById(R.id.row_dynamic_color);
        if (row == null) return;
        row.setChecked(DynamicTheme.isEnabled(requireContext()));
        // 与 TouchTool 一致：开关本身只管开关；点击整行进入自选源色
        row.setOnSwitchClickListener(v -> {
            DynamicTheme.setEnabled(requireActivity(), row.isChecked());
            Toast.makeText(requireContext(),
                    row.isChecked() ? "动态颜色已开启" : "动态颜色已关闭",
                    Toast.LENGTH_SHORT).show();
        });
        row.setOnClickListener(v -> showDynamicColorPicker());
    }

    /** 动态颜色源色选择：跟随壁纸 / 常用色板 / 手输十六进制。 */
    private void showDynamicColorPicker() {
        if (!isAdded() || getActivity() == null) return;
        final android.content.Context ctx = requireContext();
        final float dp = getResources().getDisplayMetrics().density;
        final int current = DynamicTheme.sourceColor(ctx);
        final int[] palette = {
                0xFF6750A4, 0xFF3B82F6, 0xFF00897B, 0xFF2E7D32,
                0xFF9CCC65, 0xFFF9A825, 0xFFEF6C00, 0xFFD32F2F,
                0xFFC2185B, 0xFF8E24AA, 0xFF5D4037, 0xFF546E7A
        };

        android.widget.LinearLayout box = new android.widget.LinearLayout(ctx);
        box.setOrientation(android.widget.LinearLayout.VERTICAL);
        int pad = Math.round(20 * dp);
        box.setPadding(pad, Math.round(4 * dp), pad, 0);

        android.widget.TextView hint = new android.widget.TextView(ctx);
        hint.setText("选择源色后，开关、按钮、设置行等 Material 组件会按它生成整套配色。"
                + "\n不选色则跟随系统壁纸（Android 12+）。");
        hint.setTextSize(13);
        hint.setLineSpacing(dp * 2, 1f);
        box.addView(hint);

        android.widget.GridLayout grid = new android.widget.GridLayout(ctx);
        grid.setColumnCount(4);
        grid.setPadding(0, Math.round(10 * dp), 0, Math.round(4 * dp));
        android.widget.LinearLayout.LayoutParams glp =
                new android.widget.LinearLayout.LayoutParams(
                        android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                        android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
        box.addView(grid, glp);

        final androidx.appcompat.app.AlertDialog[] holder = new androidx.appcompat.app.AlertDialog[1];
        for (int i = 0; i < palette.length; i++) {
            final int color = palette[i];
            android.widget.TextView swatch = new android.widget.TextView(ctx);
            swatch.setText(color == current ? "✓" : "");
            swatch.setTextColor(0xFFFFFFFF);
            swatch.setTextSize(18);
            swatch.setGravity(android.view.Gravity.CENTER);
            android.graphics.drawable.GradientDrawable bg =
                    new android.graphics.drawable.GradientDrawable();
            bg.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            bg.setColor(color);
            if (color == current) {
                bg.setStroke(Math.round(3 * dp), 0xFF2B2B2B);
            }
            swatch.setBackground(bg);
            swatch.setOnClickListener(v -> {
                DynamicTheme.setSourceColor(getActivity(), color);
                if (holder[0] != null) holder[0].dismiss();
                Toast.makeText(ctx, "颜色已应用", Toast.LENGTH_SHORT).show();
            });
            int size = Math.round(46 * dp);
            android.widget.GridLayout.LayoutParams lp =
                    new android.widget.GridLayout.LayoutParams();
            lp.width = size;
            lp.height = size;
            lp.setMargins(Math.round(6 * dp), Math.round(5 * dp),
                    Math.round(6 * dp), Math.round(5 * dp));
            lp.columnSpec = android.widget.GridLayout.spec(i % 4);
            lp.rowSpec = android.widget.GridLayout.spec(i / 4);
            grid.addView(swatch, lp);
        }

        final android.widget.EditText hex = new android.widget.EditText(ctx);
        hex.setHint("自定义颜色，如 #3B82F6");
        hex.setSingleLine(true);
        hex.setTextSize(14);
        box.addView(hex, new android.widget.LinearLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT));

        androidx.appcompat.app.AlertDialog dlg =
                new com.google.android.material.dialog.MaterialAlertDialogBuilder(ctx)
                        .setTitle("动态颜色源色")
                        .setView(box)
                        .setNeutralButton("跟随壁纸", (d, w) -> {
                            DynamicTheme.setSourceColor(getActivity(), DynamicTheme.COLOR_WALLPAPER);
                            Toast.makeText(ctx, "已恢复跟随壁纸", Toast.LENGTH_SHORT).show();
                        })
                        .setNegativeButton("取消", null)
                        .setPositiveButton("应用", null)
                        .create();
        holder[0] = dlg;
        dlg.setOnShowListener(d -> dlg.getButton(android.app.AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    String s = hex.getText().toString().trim();
                    if (!s.startsWith("#")) s = "#" + s;
                    try {
                        int color = android.graphics.Color.parseColor(s) | 0xFF000000;
                        DynamicTheme.setSourceColor(getActivity(), color);
                        dlg.dismiss();
                        Toast.makeText(ctx, "颜色已应用", Toast.LENGTH_SHORT).show();
                    } catch (Throwable t) {
                        hex.setError("请输入 #RRGGBB，例如 #3B82F6");
                    }
                }));
        dlg.show();
    }

    // ────────────────────────────────────────── v2.37.25 自定义背景

    /**
     * 「自定义背景」行：显示当前状态与缩略图，点击进入设置弹窗。
     *
     * <p>经典白底皮肤下整行隐藏——铺照片会把白卡片边缘全吃掉，
     * 也不再是「经典白底」了（见 {@link CustomBackground#available}）。
     */
    private void setupBackgroundRow(View view) {
        View row = view.findViewById(R.id.row_bg_image);
        if (row == null) {
            return;
        }
        bgImageValue = view.findViewById(R.id.bg_image_value);
        bgImageThumb = view.findViewById(R.id.bg_image_thumb);

        boolean visible = CustomBackground.available(requireContext());
        row.setVisibility(visible ? View.VISIBLE : View.GONE);
        // v2.37.39 TT 设置页行卡片之间无分割线，原 divider 联动逻辑移除
        if (visible) {
            row.setOnClickListener(v -> showBackgroundPicker());
            refreshBackgroundRow();
        }
    }

    /** 刷新「已设置 / 默认渐变」文案与缩略图。 */
    private void refreshBackgroundRow() {
        if (!isAdded() || bgImageValue == null) {
            return;
        }
        boolean on = CustomBackground.isEnabled(requireContext());
        bgImageValue.setText(on
                ? CustomBackground.toneName(CustomBackground.tone(requireContext()))
                : "默认渐变");
        CustomBackground.applyThumb(bgImageThumb, requireContext());
    }

    /**
     * 背景设置弹窗：一块即时预览 + 三个动作。
     *
     * <p>用自定义视图而不是 MaterialAlertDialog 的列表项，是因为用户要能
     * <b>先看到效果再决定</b>。预览用的就是整屏那份 drawable，缩进去看
     * 和铺开后一致（连顶部压深、明暗校正都一样）。
     */
    private void showBackgroundPicker() {
        if (!isAdded() || getActivity() == null) {
            return;
        }
        final android.content.Context ctx = requireContext();
        final float dp = getResources().getDisplayMetrics().density;

        android.widget.LinearLayout box = new android.widget.LinearLayout(ctx);
        box.setOrientation(android.widget.LinearLayout.VERTICAL);
        int pad = Math.round(20 * dp);
        box.setPadding(pad, Math.round(8 * dp), pad, 0);

        // 预览：固定比例（比手机屏略方），走 bg_bg_thumb_frame 的圆角
        android.widget.ImageView preview = new android.widget.ImageView(ctx);
        preview.setAdjustViewBounds(false);
        preview.setScaleType(android.widget.ImageView.ScaleType.FIT_XY);
        preview.setBackgroundResource(R.drawable.bg_bg_thumb_frame);
        preview.setClipToOutline(true);
        android.widget.LinearLayout.LayoutParams plp = new android.widget.LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.round(150 * dp));
        box.addView(preview, plp);

        android.widget.TextView hint = new android.widget.TextView(ctx);
        hint.setTextSize(12);
        hint.setTextColor(resolveSecondaryTextColor(ctx));
        hint.setPadding(0, Math.round(8 * dp), 0, 0);
        box.addView(hint);

        // 预览与提示随选择实时更新
        final Runnable refresh = () -> {
            boolean on = CustomBackground.isEnabled(ctx);
            if (on) {
                CustomBackground.applyPreview(preview, ctx);
                hint.setText("明亮程度：" + CustomBackground.toneName(
                        CustomBackground.tone(ctx))
                        + "\n照片偏亮时选「更暗」、偏暗时选「更亮」，可随时改。");
            } else {
                preview.setImageDrawable(null);
                preview.setImageResource(R.drawable.bg_glass_page);
                preview.setVisibility(View.VISIBLE);
                hint.setText("用一张相册图片替代渐变底色，玻璃卡片会透出这张图。"
                        + "\n建议选颜色柔和的图，太花会盖住卡片上的文字。");
            }
        };
        refresh.run();

        com.google.android.material.dialog.MaterialAlertDialogBuilder b =
                new com.google.android.material.dialog.MaterialAlertDialogBuilder(ctx)
                        .setTitle("自定义背景")
                        .setView(box);

        if (CustomBackground.isEnabled(ctx)) {
            b.setNeutralButton("明亮程度", (d, w) -> showTonePicker());
        }
        b.setNegativeButton(CustomBackground.isEnabled(ctx) ? "移除" : "取消",
                (d, w) -> {
                    if (CustomBackground.isEnabled(ctx)) {
                        CustomBackground.clear(ctx);
                        CustomBackground.applyLive(getActivity(), false);
                        refreshBackgroundRow();
                        Toast.makeText(ctx, "已恢复默认渐变背景", Toast.LENGTH_SHORT).show();
                    }
                });
        b.setPositiveButton(CustomBackground.isEnabled(ctx) ? "更换图片" : "选择图片",
                (d, w) -> CustomBackground.pick(this, REQ_PICK_BG));
        androidx.appcompat.app.AlertDialog dlg = b.show();
        opaqueGlass(dlg);
        refreshBackgroundRow();
    }

    /**
     * v2.37.26 把玻璃弹窗底板压成近实底。
     *
     * <p>项目统一的玻璃弹窗（{@link Dialogs#polish}）底板是半透明的，
     * 普通一两行文字的弹窗透出页面反而有层次感。但「自定义背景」弹窗里有
     * 一大块预览图 + 多行提示，半透底把后面的页面行（开关、分割线）全叠进
     * 来，文字和背景搅在一起读不了（真机截图确认）。
     *
     * <p>所以这个弹窗在 polish 之后再把 content 背景叠一层近不透明的
     * 浅色/深色（跟随系统夜间模式），保留一点玻璃描边观感但文字干净。
     * 失败就维持 polish 的半透玻璃，不影响功能。
     */
    private static void opaqueGlass(androidx.appcompat.app.AlertDialog dlg) {
        try {
            android.view.Window w = dlg.getWindow();
            if (w == null) {
                return;
            }
            View content = w.findViewById(android.R.id.content);
            if (content == null) {
                return;
            }
            android.graphics.drawable.Drawable glass = content.getBackground();
            android.content.Context wc = w.getContext();
            boolean night = (wc.getResources().getConfiguration().uiMode
                    & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                    == android.content.res.Configuration.UI_MODE_NIGHT_YES;
            // 28dp 圆角对齐 Material 弹窗默认形状，实色垫底不露方角
            android.graphics.drawable.GradientDrawable solid =
                    new android.graphics.drawable.GradientDrawable();
            solid.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
            solid.setColor(night ? 0xF7222520 : 0xF7FBFBFD);
            solid.setCornerRadius(28 * wc.getResources().getDisplayMetrics().density);
            if (glass != null) {
                // 保留原有玻璃层（描边、高光），底下垫实色
                android.graphics.drawable.LayerDrawable layered =
                        new android.graphics.drawable.LayerDrawable(
                                new android.graphics.drawable.Drawable[]{solid, glass});
                content.setBackground(layered);
            } else {
                content.setBackground(solid);
            }
        } catch (Throwable ignored) {
        }
    }

    // ────────────────────────────────────────── v2.37.27 玻璃质感调节

    /** 「玻璃质感」行：经典白底下隐藏（玻璃参数不生效）。 */
    private void setupGlassTuningRow(View view) {
        View row = view.findViewById(R.id.row_glass_tuning);
        if (row == null) {
            return;
        }
        TextView value = view.findViewById(R.id.glass_tuning_value);
        boolean visible = com.zdjl.auto.ui.Skin.hasGlassEffects(requireContext());
        row.setVisibility(visible ? View.VISIBLE : View.GONE);
        // v2.37.39 TT 设置页行卡片之间无分割线，原 divider 联动逻辑移除
        if (!visible) {
            return;
        }
        if (value != null) {
            value.setText(com.zdjl.auto.ui.GlassTuning.isDefault(requireContext())
                    ? "默认" : "自定义");
        }
        row.setOnClickListener(v -> showGlassTuning());
    }

    /**
     * 玻璃质感调节弹窗：一块真实观感的预览卡 + 四根滑杆。
     *
     * <p>预览卡直接走 {@link GlassCards} 的配方（同一个 buildGlass），
     * 滑杆一动就重画——所见即所得。点「保存」写偏好并重建界面让全部卡片
     * 生效；「取消」不写任何东西。
     */
    private void showGlassTuning() {
        if (!isAdded() || getActivity() == null) {
            return;
        }
        final android.content.Context ctx = requireContext();
        final float den = getResources().getDisplayMetrics().density;

        android.widget.LinearLayout box = new android.widget.LinearLayout(ctx);
        box.setOrientation(android.widget.LinearLayout.VERTICAL);
        int pad = Math.round(20 * den);
        box.setPadding(pad, Math.round(8 * den), pad, 0);

        // ── 预览卡：和主页同一配方 ──
        com.google.android.material.card.MaterialCardView preview =
                new com.google.android.material.card.MaterialCardView(ctx);
        android.widget.TextView pvText = new android.widget.TextView(ctx);
        pvText.setText("每日签到任务\n12 个动作 · 循环 3 次");
        pvText.setTextSize(14);
        pvText.setTextColor(resolveAttrColor(ctx, android.R.attr.textColorPrimary,
                0xFF1F2124));
        pvText.setPadding(Math.round(16 * den), Math.round(14 * den),
                Math.round(16 * den), Math.round(14 * den));
        preview.addView(pvText);
        box.addView(preview, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        android.widget.TextView pvHint = new android.widget.TextView(ctx);
        pvHint.setTextSize(11);
        pvHint.setTextColor(resolveSecondaryTextColor(ctx));
        pvHint.setPadding(0, Math.round(6 * den), 0, Math.round(10 * den));
        pvHint.setText("▲ 预览即主页卡片观感（脚本列表卡片会比这再透一档）");
        box.addView(pvHint);

        // ── 四根滑杆（记录初始值，取消时还原偏好）──
        final int[] surface = {com.zdjl.auto.ui.GlassTuning.surface(ctx)};
        final int[] highlight = {com.zdjl.auto.ui.GlassTuning.highlight(ctx)};
        final int[] edge = {com.zdjl.auto.ui.GlassTuning.edge(ctx)};
        final int[] radius = {com.zdjl.auto.ui.GlassTuning.radiusDp(ctx)};
        final int[] init = {surface[0], highlight[0], edge[0], radius[0]};

        final Runnable redraw = () -> {
            // 写临时偏好再画：buildGlass 只从偏好读，改完立刻还原
            com.zdjl.auto.ui.GlassTuning.set(ctx, surface[0], highlight[0],
                    edge[0], radius[0]);
            com.zdjl.auto.ui.GlassCards.applyTo(preview);
        };
        redraw.run();

        android.widget.LinearLayout sliders = new android.widget.LinearLayout(ctx);
        sliders.setOrientation(android.widget.LinearLayout.VERTICAL);
        box.addView(sliders);

        addSlider(sliders, "玻璃面浓度（越低越透）", surface,
                0, com.zdjl.auto.ui.GlassTuning.SURFACE_MAX, redraw);
        addSlider(sliders, "高光", highlight, 0, 100, redraw);
        addSlider(sliders, "折射亮边", edge, 0, 100, redraw);
        addSlider(sliders, "圆角（dp）", radius,
                com.zdjl.auto.ui.GlassTuning.RADIUS_MIN,
                com.zdjl.auto.ui.GlassTuning.RADIUS_MAX, redraw);

        com.google.android.material.dialog.MaterialAlertDialogBuilder b =
                new com.google.android.material.dialog.MaterialAlertDialogBuilder(ctx)
                        .setTitle("玻璃质感")
                        .setView(box)
                        .setPositiveButton("保存", (d, w) -> {
                            com.zdjl.auto.ui.GlassTuning.set(ctx, surface[0],
                                    highlight[0], edge[0], radius[0]);
                            if (getActivity() != null) {
                                // 卡片散布在各页 Fragment 里，整体重建一次最干净
                                getActivity().recreate();
                            }
                        })
                        .setNeutralButton("恢复默认", (d, w) -> {
                            com.zdjl.auto.ui.GlassTuning.reset(ctx);
                            if (getActivity() != null) {
                                getActivity().recreate();
                            }
                        })
                        .setNegativeButton("取消", (d, w) ->
                                // 预览时写脏了偏好，还原到进弹窗前的值
                                com.zdjl.auto.ui.GlassTuning.set(ctx,
                                        init[0], init[1], init[2], init[3]));
        androidx.appcompat.app.AlertDialog dlg = b.show();
        opaqueGlass(dlg);
        // 点外部 / 返回键关闭等同取消：还原预览写脏的偏好。
        // 按钮（保存/恢复默认）路径里已把偏好写成最终值，这里用标记跳过。
        final boolean[] handled = {false};
        dlg.setOnCancelListener(d -> handled[0] = true);
        dlg.setOnDismissListener(d -> {
            if (!handled[0]) {
                // cancel 路径：CancelListener 先跑，handled 已置位；
                // 走到这里说明是按钮 dismiss，偏好已是最终值，不动
                return;
            }
            com.zdjl.auto.ui.GlassTuning.set(ctx, init[0], init[1], init[2], init[3]);
        });
    }

    /** 弹窗里的一根滑杆：label + 当前值 + Slider，拖动即回调。 */
    private void addSlider(android.widget.LinearLayout parent, String label,
            final int[] value, int min, int max, Runnable onChange) {
        android.content.Context ctx = parent.getContext();
        float den = ctx.getResources().getDisplayMetrics().density;

        android.widget.TextView tv = new android.widget.TextView(ctx);
        tv.setTextSize(13);
        tv.setTextColor(resolveAttrColor(ctx, android.R.attr.textColorPrimary, 0xFF1F2124));
        tv.setPadding(0, Math.round(10 * den), 0, Math.round(2 * den));
        tv.setText(label + "：" + value[0]);
        parent.addView(tv);

        com.google.android.material.slider.Slider s = new com.google.android.material.slider.Slider(ctx);
        s.setValueFrom(min);
        s.setValueTo(max);
        s.setStepSize(1f);
        s.setValue(Math.max(min, Math.min(max, value[0])));
        s.addOnChangeListener((slider, v, fromUser) -> {
            if (!fromUser) {
                return;
            }
            value[0] = Math.round(v);
            tv.setText(label + "：" + value[0]);
            onChange.run();
        });
        parent.addView(s, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    /** 主题属性取色（textPrimary 等），取不到用兜底。 */
    private static int resolveAttrColor(android.content.Context ctx, int attr, int fallback) {
        try {
            android.util.TypedValue tv = new android.util.TypedValue();
            if (ctx.getTheme().resolveAttribute(attr, tv, true)) {
                if (tv.type >= android.util.TypedValue.TYPE_FIRST_COLOR_INT
                        && tv.type <= android.util.TypedValue.TYPE_LAST_COLOR_INT) {
                    return tv.data;
                }
                if (tv.resourceId != 0) {
                    return ctx.getResources().getColor(tv.resourceId);
                }
            }
        } catch (Throwable ignored) {
        }
        return fallback;
    }

    /** 明暗三档：自动 / 更亮 / 更暗 / 原图。 */    private void showTonePicker() {
        final android.content.Context ctx = requireContext();
        final int[] tones = {CustomBackground.TONE_AUTO, CustomBackground.TONE_LIGHT,
                CustomBackground.TONE_DARK, CustomBackground.TONE_NONE};
        String[] names = new String[tones.length];
        int checked = 0;
        int cur = CustomBackground.tone(ctx);
        for (int i = 0; i < tones.length; i++) {
            names[i] = CustomBackground.toneName(tones[i]);
            if (tones[i] == cur) {
                checked = i;
            }
        }
        new GlassDialogBuilder(ctx)
                .setTitle("明亮程度")
                .setSingleChoiceItems(names, checked, (d, which) -> {
                    d.dismiss();
                    CustomBackground.setTone(ctx, tones[which]);
                    // 明暗参数变了，要重新构建 drawable 才生效
                    CustomBackground.applyLive(getActivity(),
                            CustomBackground.isEnabled(ctx));
                    refreshBackgroundRow();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    /** 弹窗里提示文字的颜色：跟随主题的次要文字色（玻璃/经典、浅色/夜间都适配）。 */
    private static int resolveSecondaryTextColor(android.content.Context ctx) {
        android.util.TypedValue tv = new android.util.TypedValue();
        if (ctx.getTheme().resolveAttribute(
                com.google.android.material.R.attr.colorOnSurfaceVariant, tv, true)
                && tv.resourceId != 0) {
            return ctx.getResources().getColor(tv.resourceId);
        }
        return 0xFF565C64;
    }

    private void showSkinPicker(View anchor) {
        String[] items = {"液态玻璃", "经典白底", "TouchTool 深蓝"};
        int current = Skin.current(requireContext());
        new GlassDialogBuilder(requireContext())
                .setTitle("界面风格")
                .setSingleChoiceItems(items, current, (d, which) -> {
                    d.dismiss();
                    if (which == current || !isAdded()) {
                        return;
                    }
                    // anchor 必须还挂在视图树上，否则截图取到的是过期的 decor
                    if (anchor == null || anchor.getWindowToken() == null) {
                        return;
                    }
                    Skin.switchTo(requireActivity(), which, anchor);
                })
                .setNegativeButton("取消", null)
                .show();
    }

    // ────────────────────────────────────────── v2.37.140 自动备份（TouchTool 移植）

    private void setupAutoBackupRow(View view) {
        refreshAutoBackupLabel(view);
        View row = view.findViewById(R.id.row_auto_backup);
        if (row != null) row.setOnClickListener(v -> showAutoBackupDialog());
    }

    private void refreshAutoBackupLabel(View view) {
        if (view == null) return;
        TextView value = view.findViewById(R.id.auto_backup_value);
        if (value != null) {
            value.setText(com.zdjl.auto.backup.AutoBackupManager
                    .intervalLabel(requireContext()));
        }
    }

    private void showAutoBackupDialog() {
        if (!isAdded() || getActivity() == null) return;
        final android.content.Context ctx = requireContext();
        final int current = com.zdjl.auto.backup.AutoBackupManager.intervalIndex(ctx);
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(ctx)
                .setTitle("自动备份")
                .setSingleChoiceItems(com.zdjl.auto.backup.AutoBackupManager.LABELS,
                        current, (d, which) -> {
                            com.zdjl.auto.backup.AutoBackupManager
                                    .setIntervalIndex(ctx.getApplicationContext(), which);
                            refreshAutoBackupLabel(getView());
                            d.dismiss();
                            Toast.makeText(ctx, which == 0
                                    ? "已关闭自动备份"
                                    : "已开启：" + com.zdjl.auto.backup.AutoBackupManager
                                            .LABELS[which], Toast.LENGTH_SHORT).show();
                        })
                .setNeutralButton("立即备份", (d, w) ->
                        com.zdjl.auto.backup.AutoBackupManager.backupNowAsync(ctx,
                                result -> Toast.makeText(ctx, result.message,
                                        Toast.LENGTH_LONG).show()))
                .setNegativeButton("关闭", null)
                .show();
    }

    /**
     * v2.37.70 底栏样式三档（对齐 XGesture 交互与外观设置）：
     * 经典毛玻璃 / 液态玻璃 / Miuix 悬浮导航。切换后 Activity 重建生效。
     */
    private void setupNavStyleRow(View view) {
        TextView value = view.findViewById(R.id.nav_style_value);
        if (value != null) {
            value.setText(BottomNavStyle.NAMES[BottomNavStyle.get(requireContext())]);
        }
        view.findViewById(R.id.row_nav_style).setOnClickListener(v -> {
            int cur = BottomNavStyle.get(requireContext());
            new GlassDialogBuilder(requireContext())
                    .setTitle("底栏样式")
                    .setSingleChoiceItems(BottomNavStyle.NAMES, cur, (d, which) -> {
                        d.dismiss();
                        if (which == cur || !isAdded()) {
                            return;
                        }
                        BottomNavStyle.set(requireContext(), which);
                        if (value != null) {
                            value.setText(BottomNavStyle.NAMES[which]);
                        }
                        Toast.makeText(requireContext(), "底栏样式：" + BottomNavStyle.NAMES[which],
                                Toast.LENGTH_SHORT).show();
                        if (getActivity() != null) {
                            getActivity().recreate();
                        }
                    })
                    .setNegativeButton("取消", null)
                    .show();
        });
    }
    /** v2.37.98 悬浮球行：跳转悬浮球设置页（对齐 TT「悬浮球」页）。 */
    private void setupFloatingSwitch(View view) {
        view.findViewById(R.id.row_floating).setOnClickListener(v ->
                startActivity(new android.content.Intent(requireContext(),
                        BallSettingsActivity.class)));
    }

    /**
     * v2.36.30 深色模式开关移到标题栏右上角：点击即从按钮位置圆形换肤。
     *
     * <p>v2.37.28 Morphicons 形变：图标不再是静态的月亮，点按后
     * 「月亮 ⇄ 太阳」矢量形变（月牙变圆 + 光线长出/缩回），形变播完
     * 再触发主题切换——和参考视频（UI 高级审美 · 图标变形）同款。
     */
    private void setupDarkModeSwitch(View view) {
        View btn = view.findViewById(R.id.btn_dark_mode_toggle);
        // 初始图标对齐当前模式：夜间显示太阳（点它变亮），浅色显示月亮
        btn.post(() -> syncMorphIcon(btn));
        btn.setOnClickListener(v -> {
            if (!isAdded() || getActivity() == null) {
                return;
            }
            boolean toDark = !ThemeReveal.isDark(requireContext());
            // 播形变：从当前态到目标态
            ((android.widget.ImageView) btn).setImageDrawable(
                    androidx.appcompat.content.res.AppCompatResources.getDrawable(
                            requireContext(), toDark
                                    ? R.drawable.ic_glass_morph_to_sun
                                    : R.drawable.ic_glass_morph_to_moon));
            android.graphics.drawable.Drawable d =
                    ((android.widget.ImageView) btn).getDrawable();
            if (d instanceof android.graphics.drawable.Animatable) {
                try {
                    ((android.graphics.drawable.Animatable) d).start();
                } catch (Throwable ignored) {
                }
            }
            // 300ms 形变走完再切主题（圆形扩散动画接棒）
            btn.postDelayed(() -> {
                if (isAdded() && getActivity() != null && !getActivity().isFinishing()) {
                    ThemeReveal.toggle(requireActivity(), btn);
                }
            }, 260);
        });
    }

    /** 按钮静态态：浅色 = 月亮（原 ic_md3_dark_mode），夜间 = 太阳终态。 */
    private void syncMorphIcon(View btn) {
        if (!isAdded()) {
            return;
        }
        ((android.widget.ImageView) btn).setImageResource(ThemeReveal.isDark(requireContext())
                ? R.drawable.ic_glass_sun_static
                : R.drawable.ic_md3_dark_mode);
    }

    /** 分辨率自适应开关（v2.14.0）：坐标按 720×1600 基准存储与执行。 */
    private void setupCoordScaleSwitch(View view) {
        MaterialSwitch sw = view.findViewById(R.id.switch_coord_scale);
        sw.setChecked(com.zdjl.auto.service.CoordScale.enabled(requireContext()));
        sw.setOnCheckedChangeListener((buttonView, checked) -> {
            com.zdjl.auto.service.CoordScale.setEnabled(requireContext(), checked);
            Toast.makeText(requireContext(), checked
                    ? "分辨率自适应已开启：坐标按 720×1600 基准换算"
                    : "分辨率自适应已关闭：坐标按录制设备原样执行",
                    Toast.LENGTH_SHORT).show();
        });
    }

    /** v2.24.36：Shizuku 权限行——显示连接状态，点击请求授权并绑定服务。 */
    private void setupShizukuRow(View view) {
        shizukuValue = view.findViewById(R.id.shizuku_value);
        refreshShizuku();

        view.findViewById(R.id.row_shizuku).setOnClickListener(v -> {
            if (com.zdjl.auto.shizuku.ShizukuClick.ready()) {
                Toast.makeText(requireContext(), "Shizuku 已连接，可使用压力点击",
                        Toast.LENGTH_SHORT).show();
                return;
            }
            if (!com.zdjl.auto.shizuku.ShizukuClick.shizukuAlive()) {
                // 未安装/未启动 Shizuku：尝试打开 Shizuku App
                try {
                    android.content.Intent it = requireContext()
                            .getPackageManager()
                            .getLaunchIntentForPackage("moe.shizuku.privileged.api");
                    if (it != null) {
                        startActivity(it);
                        Toast.makeText(requireContext(),
                                "请先在 Shizuku 中启动服务（无线调试或 root）",
                                Toast.LENGTH_LONG).show();
                    } else {
                        Toast.makeText(requireContext(),
                                "未安装 Shizuku，请先下载安装 Shizuku App",
                                Toast.LENGTH_LONG).show();
                    }
                } catch (Throwable ignored) {
                    Toast.makeText(requireContext(), "未安装 Shizuku",
                            Toast.LENGTH_SHORT).show();
                }
                return;
            }
            // Shizuku 在运行：请求授权
            try {
                if (rikka.shizuku.Shizuku.checkSelfPermission() != 0) {
                    rikka.shizuku.Shizuku.addRequestPermissionResultListener(
                            (requestCode, grantResult) -> {
                                if (grantResult == 0) {
                                    com.zdjl.auto.shizuku.ShizukuClick
                                            .ensure(requireContext());
                                    Toast.makeText(requireContext(),
                                            "授权成功，正在连接 Shizuku 服务",
                                            Toast.LENGTH_SHORT).show();
                                } else {
                                    Toast.makeText(requireContext(), "授权被拒绝",
                                            Toast.LENGTH_SHORT).show();
                                }
                                refreshShizuku();
                            });
                    rikka.shizuku.Shizuku.requestPermission(2001);
                } else {
                    com.zdjl.auto.shizuku.ShizukuClick.ensure(requireContext());
                    Toast.makeText(requireContext(), "正在连接 Shizuku 服务",
                            Toast.LENGTH_SHORT).show();
                    // 绑定是异步的，稍后刷新状态
                    view.postDelayed(this::refreshShizuku, 800);
                }
            } catch (Throwable t) {
                Toast.makeText(requireContext(),
                        com.zdjl.auto.shizuku.ShizukuClick.hint(),
                        Toast.LENGTH_LONG).show();
            }
        });
    }

    private void refreshShizuku() {
        if (shizukuValue == null || !isAdded()) {
            return;
        }
        boolean ready = com.zdjl.auto.shizuku.ShizukuClick.ready();
        boolean alive = com.zdjl.auto.shizuku.ShizukuClick.shizukuAlive();
        String text;
        int color;
        if (ready) {
            text = "已连接";
            color = 0xFF2D7DFA;
        } else if (!alive) {
            text = "未安装 Shizuku";
            color = 0xFFD32F2F;
        } else {
            try {
                if (rikka.shizuku.Shizuku.checkSelfPermission() != 0) {
                    text = "未授权 · 点击授权";
                } else {
                    text = "未连接 · 点击连接";
                }
            } catch (Throwable t) {
                text = "未连接 · 点击连接";
            }
            color = 0xFFD32F2F;
        }
        shizukuValue.setText(text);
        shizukuValue.setTextColor(color);
    }

    /** v2.24.36：蓝牙 HID 触摸行——配对/连接 ESP32 ZDJL-Touch 设备。 */
    private void setupBleHidRow(View view) {
        bleHidValue = view.findViewById(R.id.ble_hid_value);
        refreshBleHid();

        view.findViewById(R.id.row_ble_hid).setOnClickListener(v -> {
            // v2.26.2：Android 12+ 需先授予 BLUETOOTH_CONNECT 才能查配对设备
            if (!com.zdjl.auto.ble.BleHidTouch.hasPermission(requireContext())) {
                if (Build.VERSION.SDK_INT >= 31) {
                    requestPermissions(new String[]{
                            "android.permission.BLUETOOTH_CONNECT",
                            "android.permission.BLUETOOTH_SCAN"}, 2002);
                    Toast.makeText(requireContext(),
                            "需要「附近的设备」权限才能连接蓝牙 HID",
                            Toast.LENGTH_SHORT).show();
                }
                return;
            }
            if (com.zdjl.auto.ble.BleHidTouch.connected()) {
                Toast.makeText(requireContext(),
                        "蓝牙 HID 已连接，点击方式选「蓝牙 HID」即可使用",
                        Toast.LENGTH_SHORT).show();
                return;
            }
            if (com.zdjl.auto.ble.BleHidTouch.bondedDevice(requireContext())
                    != null) {
                com.zdjl.auto.ble.BleHidTouch.connect(requireContext());
                Toast.makeText(requireContext(), "正在连接 ZDJL-Touch…",
                        Toast.LENGTH_SHORT).show();
                view.postDelayed(this::refreshBleHid, 1500);
                return;
            }
            // 未配对：检查权限后提示去系统蓝牙配对（HOGP 配对走系统蓝牙）
            if (!com.zdjl.auto.ble.BleHidTouch.hasPermission(requireContext())) {
                if (Build.VERSION.SDK_INT >= 31) {
                    requestPermissions(new String[]{
                            "android.permission.BLUETOOTH_CONNECT",
                            "android.permission.BLUETOOTH_SCAN"}, 2002);
                }
                return;
            }
            Toast.makeText(requireContext(),
                    "请先在系统蓝牙设置中搜索并配对「ZDJL-Touch」，"
                            + "配对完成后回到本页点击连接",
                    Toast.LENGTH_LONG).show();
            try {
                startActivity(new android.content.Intent(
                        android.provider.Settings.ACTION_BLUETOOTH_SETTINGS));
            } catch (Throwable ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "MineFragment Throwable: " + ignored);
        }
        });
    }

    private void refreshBleHid() {
        if (bleHidValue == null || !isAdded()) {
            return;
        }
        // v2.26.2：未授权 BLUETOOTH_CONNECT 时不查配对设备，引导点击授权
        if (!com.zdjl.auto.ble.BleHidTouch.hasPermission(requireContext())) {
            bleHidValue.setText("未授权 · 点击授权");
            bleHidValue.setTextColor(0xFFFF9800);
            return;
        }
        if (com.zdjl.auto.ble.BleHidTouch.connected()) {
            bleHidValue.setText("已连接");
            bleHidValue.setTextColor(0xFF2D7DFA);
            return;
        }
        if (com.zdjl.auto.ble.BleHidTouch.bondedDevice(requireContext())
                != null) {
            bleHidValue.setText("已配对 · 点击连接");
            bleHidValue.setTextColor(0xFFFF9800);
        } else {
            bleHidValue.setText("未配对 · 点击配对");
            bleHidValue.setTextColor(0xFFD32F2F);
        }
    }

    /** Android 13+ 通知权限：前台服务通知需要它才可见。 */
    private void requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33) {
            if (requireContext().checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                    != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1001);
            }
        }
    }

    private void refresh() {
        if (!isAdded()) {
            return;
        }
        boolean acc = PermissionUtils.isAccessibilityEnabled(requireContext());

        // v2.37.39：Hero 行状态色由 widget 自己管理（主色/第三色容器），
        // 这里只更新文字；颜色写死会盖掉 M3 动态配色
        SettingWidgetHero hero = ((SettingWidgetHero) requireView()
                .findViewById(R.id.row_accessibility));
        boolean masterOn = acc
                && com.zdjl.auto.util.FeatureSettings.isAppEnabled(requireContext());
        if (hero != null) {
            hero.setChecked(masterOn);
        }
        accessibilityStatus.setText(masterOn ? "功能已启用"
                : (acc ? "未启用 · 点击启用" : "需先开启无障碍 · 点击开启"));
        refreshPermissionGroup();

        if (captureModeValue != null) {
            captureModeValue.setText(
                    com.zdjl.auto.service.ScreenCapture.modeName(requireContext()));
        }

        TaskRunner.run(() -> ScriptRepository.get(requireContext()).getAllScripts(),
                scripts -> {
                    if (!isAdded()) {
                        return;
                    }
                    int totalActions = 0;
                    int totalRuns = 0;
                    for (Script s : scripts) {
                        totalActions += s.getExecutableCount();
                        totalRuns += s.getRunCount();
                    }
                    statsView.setText("我共有 " + scripts.size() + " 个脚本，"
                            + totalActions + " 个动作，累计运行 " + totalRuns + " 次");
                });
    }

    /** v2.24.68 百度云 OCR 密钥配置入口。 */
    private void setupBaiduOcrRow(View view) {
        TextView title = view.findViewById(R.id.baidu_ocr_title);
        android.content.Context ctx = requireContext();
        boolean ok = com.zdjl.auto.service.BaiduOcrClient.isConfigured(ctx);
        if (title != null) {
            title.setText(ok ? "百度云 OCR（已配置）" : "百度云 OCR（未配置）");
        }
        view.findViewById(R.id.row_baidu_ocr).setOnClickListener(v -> showBaiduOcrDialog());
    }

    /** 百度云 OCR 密钥输入弹窗。 */
    private void showBaiduOcrDialog() {
        android.content.Context ctx = requireContext();
        android.widget.LinearLayout box = new android.widget.LinearLayout(ctx);
        box.setOrientation(android.widget.LinearLayout.VERTICAL);
        int pd = (int) (16 * getResources().getDisplayMetrics().density);
        box.setPadding(pd, pd, pd, 0);
        android.widget.EditText ak = new android.widget.EditText(ctx);
        ak.setHint("API Key");
        ak.setText(com.zdjl.auto.service.BaiduOcrClient.getAk(ctx));
        ak.setSingleLine(true);
        box.addView(ak);
        android.widget.EditText sk = new android.widget.EditText(ctx);
        sk.setHint("Secret Key");
        sk.setText(com.zdjl.auto.service.BaiduOcrClient.getSk(ctx));
        sk.setSingleLine(true);
        box.addView(sk);
        android.widget.TextView tip = new android.widget.TextView(ctx);
        tip.setText("获取方式：百度智能云控制台 → 文字识别 → 创建应用，取 API Key 与 Secret Key。密钥仅保存在本机，用于文字识别节点的「百度云·高精度」引擎。");
        tip.setTextSize(12);
        tip.setPadding(0, pd, 0, 0);
        box.addView(tip);
        new GlassDialogBuilder(ctx)
                .setTitle("百度云 OCR 密钥")
                .setView(box)
                .setPositiveButton("保存", (d, w) -> {
                    com.zdjl.auto.service.BaiduOcrClient.saveKeys(ctx,
                            ak.getText().toString(), sk.getText().toString());
                    setupBaiduOcrRow(getView());
                })
                .setNegativeButton("取消", null)
                .show();
    }

    /** v2.24.69 PaddleOCR 引擎包管理入口。 */
    private void setupOcrPackRow(View view) {
        TextView title = view.findViewById(R.id.ocr_pack_title);
        android.content.Context ctx = requireContext();
        String ver = com.zdjl.auto.service.OcrPackManager.version(ctx);
        if (title != null) {
            title.setText(ver != null
                    ? "OCR 引擎包（已安装 " + ver + "）" : "OCR 引擎包（未安装）");
        }
        view.findViewById(R.id.row_ocr_pack)
                .setOnClickListener(v -> showOcrPackDialog());
        // v2.24.74 长按查看识别日志
        view.findViewById(R.id.row_ocr_pack)
                .setOnLongClickListener(v -> {
                    showOcrLogDialog();
                    return true;
                });
    }

    /** v2.24.77 自动触发器管理入口。 */
    private void setupTriggerRow(View view) {
        android.content.Context ctx = requireContext();
        // v2.35.84 写盘失败必须让用户看见，否则只会在下次打开时发现配置不见了
        String err = com.zdjl.auto.util.TriggerStore.takeLastSaveError();
        if (err != null) {
            Toast.makeText(ctx, err + "，请重试", Toast.LENGTH_LONG).show();
        }
        android.widget.TextView title =
                view.findViewById(R.id.trigger_title);
        if (title != null) {
            int n = com.zdjl.auto.util.TriggerStore.all(ctx).size();
            title.setText(n > 0 ? "自动触发器（" + n + " 个）" : "自动触发器");
        }
        view.findViewById(R.id.row_triggers)
                .setOnClickListener(v -> showTriggerDialog());
        // v2.24.81 长按查看调用日志
        view.findViewById(R.id.row_triggers)
                .setOnLongClickListener(v -> {
                    showTriggerLog();
                    return true;
                });
    }

    /** 触发器列表对话框：启动/停止服务、开关、删除、新建。 */
    private void showTriggerDialog() {
        android.content.Context ctx = requireContext();
        java.util.List<com.zdjl.auto.model.Trigger> list =
                com.zdjl.auto.util.TriggerStore.all(ctx);
        StringBuilder info = new StringBuilder();
        if (com.zdjl.auto.service.TriggerService.isRunning()) {
            info.append("服务：运行中\n");
            String ip = getWifiIp(ctx);
            boolean lan = com.zdjl.auto.util.TriggerAuth.allowLan(ctx);
            info.append(lan && ip != null
                    ? "本机地址：http://" + ip + ":8765/run?name=脚本名\n"
                    : "HTTP 接口：http://127.0.0.1:8765/run?name=脚本名"
                      + "（仅本机，未开放局域网）\n");
            info.append("鉴权：")
                    .append(com.zdjl.auto.util.TriggerAuth.ensureToken(ctx))
                    .append("\n（调用需带 &token=…）\n\n");
        } else {
            info.append("服务：已停止\n\n");
        }
        if (list.isEmpty()) {
            info.append("还没有触发器。触发器 = 满足条件时自动启动脚本："
                    + "控件出现 / 前台应用 / 定时 / 连上Wi-Fi / HTTP接口 / "
                    + "收到通知 / 剪贴板出现 / 变量值。");
        } else {
            for (com.zdjl.auto.model.Trigger t : list) {
                info.append(t.enabled ? "● " : "○ ")
                        .append(t.scriptName).append("｜")
                        .append(t.summary()).append("\n");
            }
            info.append("\n点「管理」可逐个开关/删除。");
        }
        com.google.android.material.dialog.MaterialAlertDialogBuilder b =
                new GlassDialogBuilder(ctx)
                        .setTitle("自动触发器")
                        .setMessage(info.toString())
                        .setPositiveButton(
                                com.zdjl.auto.service.TriggerService.isRunning()
                                        ? "停止服务" : "启动服务",
                                (d, w) -> {
                                    if (com.zdjl.auto.service.TriggerService
                                            .isRunning()) {
                                        com.zdjl.auto.service.TriggerService
                                                .stop(ctx);
                                        Toast.makeText(ctx, "触发服务已停止",
                                                Toast.LENGTH_SHORT).show();
                                    } else {
                                        com.zdjl.auto.service.TriggerService
                                                .start(ctx);
                                        Toast.makeText(ctx, "触发服务已启动",
                                                Toast.LENGTH_SHORT).show();
                                    }
                                    setupTriggerRow(getView());
                                })
                        .setNeutralButton("更多", (d, w) -> {
                            String[] opts = {"新建触发器", "复制脚本调用链接",
                                    "管理桌面快捷方式", "HTTP 鉴权与访问范围",
                                    "查看调用日志"};
                            new GlassDialogBuilder(ctx)
                                    .setTitle("更多操作")
                                    .setItems(opts, (d2, w2) -> {
                                        if (w2 == 0) {
                                            pickScriptForTrigger();
                                        } else if (w2 == 1) {
                                            copyScriptLink();
                                        } else if (w2 == 2) {
                                            manageShortcuts();
                                        } else if (w2 == 3) {
                                            editToken();
                                        } else {
                                            showTriggerLog();
                                        }
                                    })
                                    .show();
                        });
        if (!list.isEmpty()) {
            b.setNegativeButton("管理", (d, w) -> manageTrigger(0));
        } else {
            b.setNegativeButton("关闭", null);
        }
        b.show();
    }

    /** 新建第一步：选脚本。 */
    private void pickScriptForTrigger() {
        android.content.Context ctx = requireContext();
        java.util.List<com.zdjl.auto.model.Script> scripts =
                com.zdjl.auto.data.ScriptRepository.get(ctx).getAllScripts();
        if (scripts.isEmpty()) {
            Toast.makeText(ctx, "先创建一个脚本再来配置触发器", Toast.LENGTH_SHORT).show();
            return;
        }
        String[] names = new String[scripts.size()];
        for (int i = 0; i < scripts.size(); i++) {
            names[i] = scripts.get(i).getName();
        }
        new GlassDialogBuilder(ctx)
                .setTitle("选择要触发的脚本")
                .setItems(names, (d, w) ->
                        pickTriggerType(scripts.get(w).getId(),
                                scripts.get(w).getName()))
                .setNegativeButton("取消", null)
                .show();
    }

    /** v2.24.81 取 Wi-Fi IP（点分十进制），取不到返回 null。 */
    private String getWifiIp(android.content.Context ctx) {
        try {
            android.net.wifi.WifiManager wm = (android.net.wifi.WifiManager)
                    ctx.getApplicationContext()
                            .getSystemService(android.content.Context.WIFI_SERVICE);
            @SuppressWarnings("deprecation")
            int ip = wm == null ? 0 : wm.getConnectionInfo().getIpAddress();
            if (ip == 0) {
                return null;
            }
            return (ip & 0xFF) + "." + (ip >> 8 & 0xFF) + "."
                    + (ip >> 16 & 0xFF) + "." + (ip >> 24 & 0xFF);
        } catch (Exception e) {
            return null;
        }
    }

    /** v2.35.84 HTTP 接口的鉴权 token 与访问范围设置。 */
    private void editToken() {
        android.content.Context ctx = requireContext();
        android.widget.LinearLayout box = new android.widget.LinearLayout(ctx);
        box.setOrientation(android.widget.LinearLayout.VERTICAL);
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad / 2, pad, 0);

        android.widget.TextView tip = new android.widget.TextView(ctx);
        tip.setTextSize(12);
        tip.setText("HTTP 接口已强制鉴权，调用时必须携带 &token=…\n"
                + "留空保存 = 自动生成新的随机 token。");
        box.addView(tip);

        android.widget.TextView curTv = new android.widget.TextView(ctx);
        curTv.setTextSize(11);
        curTv.setPadding(0, 8, 0, 8);
        curTv.setTextIsSelectable(true);
        curTv.setText("当前 token："
                + com.zdjl.auto.util.TriggerAuth.ensureToken(ctx));
        box.addView(curTv);

        android.widget.EditText et = new android.widget.EditText(ctx);
        et.setHint("留空 = 自动生成随机 token");
        et.setText(com.zdjl.auto.util.TriggerAuth.peekToken(ctx));
        et.setSingleLine(true);
        box.addView(et);

        android.widget.Switch swLan = new android.widget.Switch(ctx);
        swLan.setText("允许局域网访问（绑定 0.0.0.0）");
        swLan.setChecked(com.zdjl.auto.util.TriggerAuth.allowLan(ctx));
        box.addView(swLan);

        android.widget.Switch swLoop = new android.widget.Switch(ctx);
        swLoop.setText("本机调用免鉴权（兼容旧调用，不安全）");
        swLoop.setChecked(com.zdjl.auto.util.TriggerAuth.loopbackNoAuth(ctx));
        box.addView(swLoop);

        android.widget.Switch swAny = new android.widget.Switch(ctx);
        swAny.setText("允许任意 App 调用 scheme/广播（不安全）");
        swAny.setChecked(
                com.zdjl.auto.util.ExternalCallGuard.allowAnyCaller(ctx));
        box.addView(swAny);

        android.widget.TextView secTv = new android.widget.TextView(ctx);
        secTv.setTextSize(11);
        secTv.setPadding(0, 8, 0, 8);
        secTv.setTextIsSelectable(true);
        secTv.setText("外部调用密钥 secret："
                + com.zdjl.auto.util.ExternalCallGuard.ensureSecret(ctx)
                + "\n（scheme 链接与广播 Intent 需带上它）");
        box.addView(secTv);

        new GlassDialogBuilder(ctx)
                .setTitle("HTTP 鉴权与访问范围")
                .setView(box)
                .setPositiveButton("保存", (d, w) -> {
                    com.zdjl.auto.util.TriggerAuth.setToken(ctx,
                            et.getText().toString());
                    com.zdjl.auto.util.TriggerAuth.setAllowLan(ctx,
                            swLan.isChecked());
                    com.zdjl.auto.util.TriggerAuth.setLoopbackNoAuth(ctx,
                            swLoop.isChecked());
                    com.zdjl.auto.util.ExternalCallGuard.setAllowAnyCaller(ctx,
                            swAny.isChecked());
                    restartTriggerService(ctx);
                    Toast.makeText(ctx, "已保存，触发服务重启后生效",
                            Toast.LENGTH_SHORT).show();
                    setupTriggerRow(getView());
                })
                .setNeutralButton("随机生成", (d, w) -> {
                    com.zdjl.auto.util.TriggerAuth.rotateToken(ctx);
                    Toast.makeText(ctx, "已生成新 token",
                            Toast.LENGTH_SHORT).show();
                    editToken();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    /** v2.35.84 监听地址变更后必须重启触发服务才能重新 bind。 */
    private void restartTriggerService(android.content.Context ctx) {
        boolean was = com.zdjl.auto.service.TriggerService.isRunning();
        com.zdjl.auto.service.TriggerService.stop(ctx);
        if (was) {
            new android.os.Handler(android.os.Looper.getMainLooper())
                    .postDelayed(() ->
                            com.zdjl.auto.service.TriggerService.start(ctx),
                            300);
        }
    }

    /** v2.24.81 查看外部调用/触发日志。 */
    private void showTriggerLog() {
        android.content.Context ctx = requireContext();
        android.widget.ScrollView sv = new android.widget.ScrollView(ctx);
        android.widget.TextView tv = new android.widget.TextView(ctx);
        tv.setTextSize(11);
        tv.setPadding(40, 24, 40, 24);
        tv.setText(com.zdjl.auto.util.TriggerLog.read(ctx));
        sv.addView(tv);
        new GlassDialogBuilder(ctx)
                .setTitle("调用日志（时间 | 来源 | 脚本 | 详情）")
                .setView(sv)
                .setPositiveButton("清空", (d, w) -> {
                    com.zdjl.auto.util.TriggerLog.clear(ctx);
                    Toast.makeText(ctx, "日志已清空", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("关闭", null)
                .show();
    }

    /** v2.24.81 管理已创建的桌面快捷方式（更新/停用）。 */
    private void manageShortcuts() {
        android.content.Context ctx = requireContext();
        android.content.pm.ShortcutManager sm = ctx.getSystemService(
                android.content.pm.ShortcutManager.class);
        if (sm == null || sm.getPinnedShortcuts().isEmpty()) {
            Toast.makeText(ctx, "还没有创建桌面快捷方式", Toast.LENGTH_SHORT).show();
            return;
        }
        java.util.List<android.content.pm.ShortcutInfo> pinned =
                sm.getPinnedShortcuts();
        String[] names = new String[pinned.size()];
        for (int i = 0; i < pinned.size(); i++) {
            names[i] = pinned.get(i).getShortLabel() == null
                    ? pinned.get(i).getId()
                    : pinned.get(i).getShortLabel().toString()
                    + "（" + pinned.get(i).getId() + "）";
        }
        new GlassDialogBuilder(ctx)
                .setTitle("桌面快捷方式（点按停用）")
                .setItems(names, (d, w) -> {
                    try {
                        sm.disableShortcuts(java.util.Collections
                                .singletonList(pinned.get(w).getId()),
                                "快捷方式已停用");
                        Toast.makeText(ctx, "已停用，可在系统设置中彻底删除",
                                Toast.LENGTH_LONG).show();
                    } catch (Exception e) {
                        Toast.makeText(ctx, "停用失败：" + e.getMessage(),
                                Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("关闭", null)
                .show();
    }

    /** v2.24.79 复制脚本调用链接（zdjl://do_action?...），弹窗展示可再复制。 */
    private void copyScriptLink() {
        android.content.Context ctx = requireContext();
        java.util.List<com.zdjl.auto.model.Script> scripts =
                com.zdjl.auto.data.ScriptRepository.get(ctx).getAllScripts();
        if (scripts.isEmpty()) {
            Toast.makeText(ctx, "还没有脚本", Toast.LENGTH_SHORT).show();
            return;
        }
        String[] names = new String[scripts.size()];
        for (int i = 0; i < scripts.size(); i++) {
            names[i] = scripts.get(i).getName();
        }
        new GlassDialogBuilder(ctx)
                .setTitle("复制哪个脚本的调用链接？")
                .setItems(names, (d, w) -> {
                    com.zdjl.auto.model.Script s = scripts.get(w);
                    String secret = com.zdjl.auto.util.ExternalCallGuard
                            .ensureSecret(ctx);
                    String link = "zdjl://do_action?id=" + s.getId()
                            + "&name=" + android.net.Uri.encode(
                            s.getName() == null ? "" : s.getName())
                            + "&secret=" + android.net.Uri.encode(secret);
                    android.content.ClipboardManager cm =
                            (android.content.ClipboardManager) ctx
                                    .getSystemService(
                                            android.content.Context.CLIPBOARD_SERVICE);
                    if (cm != null) {
                        cm.setPrimaryClip(android.content.ClipData
                                .newPlainText("zdjl", link));
                    }
                    // 弹窗展示完整链接，可手动再复制或扫码分享
                    android.widget.EditText et =
                            new android.widget.EditText(ctx);
                    et.setText(link);
                    et.setSingleLine(false);
                    et.setTextSize(12);
                    int pad = (int) (16 * getResources()
                            .getDisplayMetrics().density);
                    et.setPadding(pad, pad, pad, 0);
                    new GlassDialogBuilder(ctx)
                            .setTitle("调用链接（已复制到剪贴板）")
                            .setView(et)
                            .setPositiveButton("完成", null)
                            .show();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    /** 新建第二步：选触发类型（第 8 项=桌面快捷方式）。 */
    private void pickTriggerType(long scriptId, String scriptName) {
        android.content.Context ctx = requireContext();
        String[] items = new String[com.zdjl.auto.model.Trigger.TYPE_NAMES.length + 1];
        System.arraycopy(com.zdjl.auto.model.Trigger.TYPE_NAMES, 0,
                items, 0, com.zdjl.auto.model.Trigger.TYPE_NAMES.length);
        items[items.length - 1] = "桌面快捷方式";
        new GlassDialogBuilder(ctx)
                .setTitle("触发类型（触发「" + scriptName + "」）")
                .setItems(items, (d, w) -> {
                    if (w == items.length - 1) {
                        createShortcut(ctx, scriptId, scriptName);
                    } else {
                        editTrigger(ctx,
                                newTriggerDraft(scriptId, scriptName, w));
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    /** v2.24.78 为脚本创建桌面快捷方式（点击图标直接运行）。 */
    private void createShortcut(android.content.Context ctx, long scriptId,
            String scriptName) {
        try {
            android.content.pm.ShortcutManager sm = ctx.getSystemService(
                    android.content.pm.ShortcutManager.class);
            if (sm == null || !sm.isRequestPinShortcutSupported()) {
                Toast.makeText(ctx, "当前桌面不支持固定快捷方式",
                        Toast.LENGTH_LONG).show();
                return;
            }
            android.content.Intent run = TriggerRunActivity.runIntent(
                    ctx, scriptId, scriptName);
            android.content.pm.ShortcutInfo info =
                    new android.content.pm.ShortcutInfo.Builder(ctx,
                            "script_" + scriptId)
                            .setShortLabel(scriptName)
                            .setLongLabel("运行「" + scriptName + "」")
                            .setIcon(android.graphics.drawable.Icon
                                    .createWithResource(ctx,
                                            R.mipmap.ic_launcher))
                            .setIntent(run)
                            .build();
            sm.requestPinShortcut(info, null);
            Toast.makeText(ctx, "请在弹窗中确认添加到桌面", Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(ctx, "创建快捷方式失败：" + e.getMessage(),
                    Toast.LENGTH_LONG).show();
        }
    }

    private com.zdjl.auto.model.Trigger newTriggerDraft(
            long scriptId, String scriptName, int type) {
        com.zdjl.auto.model.Trigger t = new com.zdjl.auto.model.Trigger();
        t.scriptId = scriptId;
        t.scriptName = scriptName;
        t.type = type;
        return t;
    }

    /** 新建/编辑第三步：按类型填参数（内联 TextView 输入框）。 */
    private void editTrigger(android.content.Context ctx,
            com.zdjl.auto.model.Trigger t) {
        android.widget.LinearLayout box =
                new android.widget.LinearLayout(ctx);
        box.setOrientation(android.widget.LinearLayout.VERTICAL);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad / 2, pad, 0);
        android.widget.EditText et1 = new android.widget.EditText(ctx);
        et1.setHint("参数");
        et1.setText(t.param1 == null ? "" : t.param1);
        final android.widget.EditText[] et2h =
                new android.widget.EditText[1];
        switch (t.type) {
            case 0:
                et1.setHint("控件文字关键字（如 领取奖励）");
                break;
            case 1:
                et1.setHint("前台应用包名关键字，逗号分隔（如 com.tencent）");
                break;
            case 2:
                et1.setHint("每日时间 HH:mm，多个用逗号分隔（如 08:00,12:30,22:00；留空=用间隔模式）");
                android.widget.EditText et2 = new android.widget.EditText(ctx);
                et2.setHint("或：每隔 N 分钟（填数字）");
                et2.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
                if (t.num > 0) {
                    et2.setText(String.valueOf(t.num));
                }
                et2h[0] = et2;
                box.addView(et2);
                break;
            case 3:
                et1.setHint("Wi-Fi 名（SSID）关键字（需授予位置权限）");
                break;
            case 4:
                et1.setVisibility(android.view.View.GONE);
                break;
            case 5:
                et1.setHint("通知标题/内容关键字（留空=任意通知）");
                break;
            case 7:
                et1.setVisibility(android.view.View.GONE);
                break;
            case 8:
                et1.setHint("要监听的变量名（如 status）");
                break;
            default:
                et1.setHint("剪贴板内容关键字（留空=任意变化）");
        }
        box.addView(et1);

        // v2.24.83 命中内容存入变量（分享/剪贴板/通知类触发有意义）
        final android.widget.EditText etVar = new android.widget.EditText(ctx);
        etVar.setHint("命中内容存入变量（可选）");
        etVar.setText(t.param2 == null ? "" : t.param2);
        String varHint;
        switch (t.type) {
            case 5:
                varHint = "如 notif（通知标题+内容存入该变量）";
                break;
            case 6:
                varHint = "如 clip（剪贴板内容存入该变量）";
                break;
            case 7:
                varHint = "如 input（分享文本存入该变量；固定另有 shareText/shareUri）";
                break;
            case 8:
                varHint = "期望值（留空=变量发生任意变化即触发）";
                break;
            default:
                varHint = null;
        }
        if (varHint != null) {
            etVar.setHint(varHint);
            box.addView(etVar);
        }

        String title = "触发「" + t.scriptName + "」 · "
                + com.zdjl.auto.model.Trigger.TYPE_NAMES[t.type];
        new GlassDialogBuilder(ctx)
                .setTitle(title)
                .setView(box)
                .setPositiveButton("保存", (d, w) -> {
                    t.param1 = et1.getText().toString().trim();
                    t.param2 = etVar.getText().toString().trim();
                    if (et2h[0] != null) {
                        try {
                            t.num = Integer.parseInt(
                                    et2h[0].getText().toString().trim());
                        } catch (Exception e) {
                            t.num = 0;
                        }
                    }
                    if (t.type == 2 && t.num <= 0
                            && parseHhmmSafe(t.param1) < 0) {
                        Toast.makeText(ctx, "定时触发需要填 HH:mm（可逗号分隔多个）或间隔分钟",
                                Toast.LENGTH_SHORT).show();
                        return;
                    }
                    com.zdjl.auto.util.TriggerStore.add(ctx, t);
                    if (com.zdjl.auto.service.TriggerService.isRunning()) {
                        com.zdjl.auto.service.TriggerService.start(ctx);
                    }
                    Toast.makeText(ctx, "触发器已添加", Toast.LENGTH_SHORT).show();
                    setupTriggerRow(getView());
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private static int parseHhmmSafe(String s) {
        if (s == null || s.trim().isEmpty()) {
            return -1;
        }
        // v2.24.84 支持多时间点：任一合法即通过
        int ok = -1;
        for (String tp : s.trim().split("[,，]")) {
            String[] p = tp.trim().split("[:：]");
            if (p.length != 2) {
                continue;
            }
            try {
                int h = Integer.parseInt(p[0].trim());
                int m = Integer.parseInt(p[1].trim());
                if (h >= 0 && h <= 23 && m >= 0 && m <= 59) {
                    ok = h * 60 + m;
                }
            } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "MineFragment Exception: " + ignored);
        }
        }
        return ok;
    }

    /** 逐个管理触发器（从 index 开始弹）：开关 / 删除 / 下一个。 */
    private void manageTrigger(int index) {
        android.content.Context ctx = requireContext();
        java.util.List<com.zdjl.auto.model.Trigger> list =
                com.zdjl.auto.util.TriggerStore.all(ctx);
        if (index >= list.size()) {
            setupTriggerRow(getView());
            Toast.makeText(ctx, "已到最后一个", Toast.LENGTH_SHORT).show();
            return;
        }
        com.zdjl.auto.model.Trigger t = list.get(index);
        new GlassDialogBuilder(ctx)
                .setTitle(t.scriptName + "｜" + t.summary())
                .setMessage(t.enabled ? "状态：启用中" : "状态：已停用")
                .setPositiveButton(t.enabled ? "停用" : "启用", (d, w) -> {
                    t.enabled = !t.enabled;
                    com.zdjl.auto.util.TriggerStore.update(ctx, t);
                    manageTrigger(index + 1);
                })
                .setNeutralButton("删除", (d, w) -> {
                    com.zdjl.auto.util.TriggerStore.remove(ctx, t.id);
                    Toast.makeText(ctx, "已删除", Toast.LENGTH_SHORT).show();
                    manageTrigger(index);
                })
                .setNegativeButton("关闭", (d, w) -> setupTriggerRow(getView()))
                .show();
    }

    /** OCR 引擎包管理弹窗：状态 / 下载 / 本地导入 / 删除。 */
    private void showOcrPackDialog() {
        android.content.Context ctx = requireContext();
        String ver = com.zdjl.auto.service.OcrPackManager.version(ctx);
        StringBuilder info = new StringBuilder();
        info.append(ver != null
                ? "已安装：PP-OCRv5 mobile（" + ver + "）\n"
                : "未安装。安装后可在 OCR 节点选择「Paddle·离线高精度」引擎，"
                + "完全离线免费、识别质量高。\n");
        info.append("\n方式一：Wi-Fi 下直接「在线下载」（约 21MB）。\n\n"
                + "方式二：电脑下载引擎包 zip 后拷到手机，用「本地导入」选择。");
        if (ver != null) {
            info.append("\n\n已安装时可直接删除释放空间（Paddle 引擎将不可用）。");
        }
        info.append("\n\n提示：长按本行可查看/清空识别日志。");
        android.content.DialogInterface.OnClickListener onDl = (d, w) -> {
            android.widget.EditText et = new android.widget.EditText(ctx);
            et.setSingleLine(true);
            et.setHint("https://…/ZdjlAuto-OCR引擎包-PaddleOCRv5.zip");
            new GlassDialogBuilder(ctx)
                    .setTitle("在线下载引擎包")
                    .setView(et)
                    .setPositiveButton("下载", (d2, w2) -> {
                        String url = et.getText().toString().trim();
                        if (url.isEmpty()) {
                            return;
                        }
                        doDownloadPack(url);
                    })
                    .setNegativeButton("取消", null)
                    .show();
        };
        com.google.android.material.dialog.MaterialAlertDialogBuilder b =
                new GlassDialogBuilder(ctx)
                        .setTitle("OCR 引擎包")
                        .setMessage(info.toString())
                        .setPositiveButton("在线下载", onDl)
                        .setNeutralButton("本地导入", (d, w) -> {
                            android.content.Intent it = new android.content.Intent(
                                    android.content.Intent.ACTION_OPEN_DOCUMENT);
                            it.addCategory(android.content.Intent.CATEGORY_OPENABLE);
                            it.setType("application/zip");
                            startActivityForResult(it, 9001);
                        });
        if (ver != null) {
            b.setNegativeButton("删除", (d, w) -> {
                com.zdjl.auto.service.OcrPackManager.delete(ctx);
                Toast.makeText(ctx, "引擎包已删除", Toast.LENGTH_SHORT).show();
                setupOcrPackRow(getView());
            });
        }
        b.show();
    }

    /** v2.24.74 识别日志：查看最近 500 条识别记录，可清空。 */
    private void showOcrLogDialog() {
        android.content.Context ctx = requireContext();
        android.widget.ScrollView sv = new android.widget.ScrollView(ctx);
        android.widget.TextView tv = new android.widget.TextView(ctx);
        tv.setTextSize(11);
        tv.setPadding(40, 24, 40, 24);
        tv.setText(com.zdjl.auto.util.OcrLog.read(ctx));
        sv.addView(tv);
        new GlassDialogBuilder(ctx)
                .setTitle("识别日志（时间 | 引擎 | 场景 | 区域 | 耗时 | 结果）")
                .setView(sv)
                .setPositiveButton("清空", (d, w) -> {
                    com.zdjl.auto.util.OcrLog.clear(ctx);
                    Toast.makeText(ctx, "识别日志已清空", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("关闭", null)
                .show();
    }

    /** 后台下载引擎包，带进度提示。 */
    private void doDownloadPack(String url) {
        android.content.Context ctx = requireContext().getApplicationContext();
        Toast.makeText(ctx, "开始下载引擎包…", Toast.LENGTH_SHORT).show();
        android.app.ProgressDialog dlg = new android.app.ProgressDialog(getActivity());
        dlg.setTitle("下载引擎包");
        dlg.setMessage("0%");
        dlg.setIndeterminate(false);
        dlg.setProgressStyle(android.app.ProgressDialog.STYLE_HORIZONTAL);
        dlg.setMax(100);
        dlg.setCancelable(false);
        dlg.show();
        TaskRunner.io(() -> {
            android.os.Handler main = new android.os.Handler(
                    android.os.Looper.getMainLooper());
            try {
                String ver = com.zdjl.auto.service.OcrPackManager
                        .download(ctx, url, p -> main.post(() -> {
                            if (dlg.isShowing()) {
                                dlg.setProgress(p);
                                dlg.setMessage(p + "%");
                            }
                        }));
                dlg.dismiss();
                Toast.makeText(ctx, "引擎包安装成功：" + ver,
                        Toast.LENGTH_LONG).show();
            } catch (Exception e) {
                dlg.dismiss();
                Toast.makeText(ctx, "下载失败："
                        + (e.getMessage() == null ? "未知错误" : e.getMessage()),
                        Toast.LENGTH_LONG).show();
            }
        });
    }

    @Override
    public void onActivityResult(int requestCode, int resultCode,
            @Nullable android.content.Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        // v2.37.25 相册选图当背景：解码压缩放到后台线程，大图不会卡住界面
        if (requestCode == REQ_PICK_BG) {
            if (resultCode != android.app.Activity.RESULT_OK || data == null
                    || data.getData() == null || !isAdded()) {
                return;
            }
            final android.net.Uri uri = data.getData();
            final android.content.Context ctx = requireContext().getApplicationContext();
            final android.app.Activity act = getActivity();
            Toast.makeText(ctx, "正在处理图片…", Toast.LENGTH_SHORT).show();
            TaskRunner.run(() -> CustomBackground.saveFromUri(ctx, uri), ok -> {
                if (!isAdded()) {
                    return;
                }
                if (ok) {
                    CustomBackground.applyLive(act, true);
                    Toast.makeText(ctx, "背景已更换", Toast.LENGTH_SHORT).show();
                }
                refreshBackgroundRow();
            });
            return;
        }
        if (requestCode != 9001 || resultCode != -1 || data == null
                || data.getData() == null || !isAdded()) {
            return;
        }
        android.content.Context ctx = requireContext().getApplicationContext();
        try (java.io.InputStream in = ctx.getContentResolver()
                .openInputStream(data.getData())) {
            String ver = com.zdjl.auto.service.OcrPackManager
                    .installFromZip(ctx, in);
            Toast.makeText(ctx, "引擎包安装成功：" + ver,
                    Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            Toast.makeText(ctx, "导入失败："
                    + (e.getMessage() == null ? "未知错误" : e.getMessage()),
                    Toast.LENGTH_LONG).show();
        }
        setupOcrPackRow(getView());
    }

    /** v2.24.47 崩溃日志入口：标题带条数，点击查看/分享。 */
    private void setupCrashRow(View view) {
        TextView title = view.findViewById(R.id.crash_title);
        java.io.File[] fs = crashFiles();
        if (title != null) {
            title.setText(fs.length > 0
                    ? "崩溃日志（" + fs.length + " 条）" : "崩溃日志");
        }
        view.findViewById(R.id.row_crash).setOnClickListener(v -> showCrashLogs());
        // v2.35.83 运行日志入口
        TextView rlTitle = view.findViewById(R.id.runlog_title);
        if (rlTitle != null) {
            int n = com.zdjl.auto.util.RunLog.count();
            rlTitle.setText(n > 0
                    ? "运行日志（" + n + " 条）" : "运行日志");
        }
        view.findViewById(R.id.row_runlog).setOnClickListener(v -> showRunLogs());
    }

    /** v2.35.83 运行日志弹窗：查看/复制/清空。 */
    private void showRunLogs() {
        java.util.List<String> logs = com.zdjl.auto.util.RunLog.snapshot();
        if (logs.isEmpty()) {
            Toast.makeText(requireContext(), "暂无运行日志",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        StringBuilder sb = new StringBuilder();
        for (String l : logs) {
            sb.append(l).append('\n');
        }
        new GlassDialogBuilder(requireContext())
                .setTitle("运行日志")
                .setMessage(sb.toString())
                .setPositiveButton("复制", (d, w) -> copyText(requireContext(),
                        sb.toString()))
                .setNeutralButton("清空", (d, w) -> {
                    com.zdjl.auto.util.RunLog.clear();
                    TextView t = getView() == null ? null
                            : getView().findViewById(R.id.runlog_title);
                    if (t != null) {
                        t.setText("运行日志");
                    }
                })
                .setNegativeButton("关闭", null)
                .show();
    }

    private java.io.File[] crashFiles() {
        // G4: 崩溃日志改存内部 files/crash/（getExternalFilesDir 可能为 null
        // 且属于可被 adb 直接读取的外部存储），与 ZdjlApp 写入侧保持一致。
        java.io.File dir = new java.io.File(
                requireContext().getFilesDir(), "crash");
        java.io.File[] fs = dir.listFiles();
        if (fs == null || fs.length == 0) {
            return new java.io.File[0];
        }
        java.util.Arrays.sort(fs, java.util.Collections.reverseOrder(
                java.util.Comparator.comparingLong(f -> f.lastModified())));
        return fs;
    }

    private void showCrashLogs() {
        java.io.File[] fs = crashFiles();
        if (fs.length == 0) {
            Toast.makeText(requireContext(), "暂无崩溃记录",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        String[] names = new String[fs.length];
        for (int i = 0; i < fs.length; i++) {
            names[i] = fs[i].getName();
        }
        new GlassDialogBuilder(requireContext())
                .setTitle("崩溃日志")
                .setItems(names, (d, which) -> showCrashDetail(fs[which]))
                .setPositiveButton("复制全部", (d, w) -> copyCrashToClipboard(fs))
                .setNegativeButton("关闭", null)
                .show();
    }

    /** v2.35.82 复制全部崩溃日志到剪贴板（每份带文件名头）。 */
    private void copyCrashToClipboard(java.io.File[] fs) {
        StringBuilder sb = new StringBuilder();
        for (java.io.File f : fs) {
            sb.append("===== ").append(f.getName()).append(" =====\n");
            try (java.io.BufferedReader br = new java.io.BufferedReader(
                    new java.io.InputStreamReader(
                            new java.io.FileInputStream(f), "UTF-8"))) {
                String line;
                while ((line = br.readLine()) != null) {
                    sb.append(line).append('\n');
                }
            } catch (Exception e) {
                sb.append("读取失败：").append(e).append('\n');
            }
            sb.append('\n');
        }
        copyText(requireContext(), sb.toString());
    }

    /** v2.35.82 文本写入剪贴板并提示。 */
    private static void copyText(android.content.Context ctx, String text) {
        android.content.ClipboardManager cm =
                (android.content.ClipboardManager) ctx.getSystemService(
                        android.content.Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(android.content.ClipData.newPlainText(
                    "crash", text));
            Toast.makeText(ctx, "已复制", Toast.LENGTH_SHORT).show();
        }
    }

    private void showCrashDetail(java.io.File f) {
        StringBuilder sb = new StringBuilder();
        try (java.io.BufferedReader br = new java.io.BufferedReader(
                new java.io.InputStreamReader(
                        new java.io.FileInputStream(f), "UTF-8"))) {
            String line;
            while ((line = br.readLine()) != null) {
                sb.append(line).append('\n');
            }
        } catch (Exception e) {
            sb.append("读取失败：").append(e);
        }
        String content = sb.length() > 6000
                ? sb.substring(0, 6000) + "\n…（已截断）" : sb.toString();
        new GlassDialogBuilder(requireContext())
                .setTitle(f.getName())
                .setMessage(content)
                .setNeutralButton("复制", (d, w) -> {
                    copyText(requireContext(), content);
                })
                .setPositiveButton("分享", (d, w) -> {
                    android.content.Intent it = new android.content.Intent(
                            android.content.Intent.ACTION_SEND);
                    it.setType("text/plain");
                    it.putExtra(android.content.Intent.EXTRA_SUBJECT,
                            f.getName());
                    it.putExtra(android.content.Intent.EXTRA_TEXT,
                            content);
                    startActivity(android.content.Intent.createChooser(
                            it, "分享崩溃日志"));
                })
                .setNegativeButton("关闭", null)
                .show();
    }

    /** v2.24.51 模板库：列出/预览/删除已存模板。 */
    private void setupTemplateRow(View view) {
        TextView title = view.findViewById(R.id.templates_title);
        java.io.File[] fs = templateFiles();
        if (title != null) {
            title.setText(fs.length > 0
                    ? "模板库（" + fs.length + " 张）" : "模板库");
        }
        view.findViewById(R.id.row_templates).setOnClickListener(v -> showTemplateLibrary());
    }

    private java.io.File[] templateFiles() {
        java.io.File dir = new java.io.File(
                requireContext().getExternalFilesDir(null), "templates");
        java.io.File[] fs = dir.listFiles();
        if (fs == null || fs.length == 0) {
            return new java.io.File[0];
        }
        java.util.Arrays.sort(fs, java.util.Collections.reverseOrder(
                java.util.Comparator.comparingLong(f -> f.lastModified())));
        return fs;
    }

    private void showTemplateLibrary() {
        java.io.File[] fs = templateFiles();
        if (fs.length == 0) {
            Toast.makeText(requireContext(), "还没有模板（截图模板后自动存入）",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        String[] names = new String[fs.length];
        java.text.SimpleDateFormat fmt =
                new java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.US);
        for (int i = 0; i < fs.length; i++) {
            names[i] = fs[i].getName() + "  "
                    + (fs[i].length() / 1024) + "KB  "
                    + fmt.format(new java.util.Date(fs[i].lastModified()));
        }
        new GlassDialogBuilder(requireContext())
                .setTitle("模板库（" + fs.length + " 张）")
                .setItems(names, (d, which) -> showTemplateDetail(fs[which]))
                .setNegativeButton("关闭", null)
                .show();
    }

    private void showTemplateDetail(java.io.File f) {
        android.widget.ImageView iv = new android.widget.ImageView(requireContext());
        android.graphics.Bitmap bmp = android.graphics.BitmapFactory.decodeFile(
                f.getAbsolutePath());
        iv.setImageBitmap(bmp);
        iv.setAdjustViewBounds(true);
        float density = getResources().getDisplayMetrics().density;
        int pad = (int) (16 * density);
        iv.setPadding(pad, pad, pad, pad);

        String warn = "删除后引用它的图片识别节点将无法匹配（提示模板读取失败）。";
        new GlassDialogBuilder(requireContext())
                .setTitle(f.getName())
                .setView(iv)
                .setPositiveButton("删除", (d, w) ->
                        new GlassDialogBuilder(requireContext())
                                .setTitle("确认删除？")
                                .setMessage(warn)
                                .setPositiveButton("删除", (d2, w2) -> {
                                    // android 8+ LRU 缓存在进程内，删除后重启进程才彻底
                                    f.delete();
                                    setupTemplateRow(getView());
                                    Toast.makeText(requireContext(),
                                            "已删除", Toast.LENGTH_SHORT).show();
                                })
                                .setNegativeButton("取消", null)
                                .show())
                .setNegativeButton("关闭", null)
                .show();
    }

    private void showHelp() {
        String help = "1. 先在「我的」页开启无障碍服务与悬浮窗权限。\n\n"
                + "2. 回到「我的脚本」点右下角按钮，选择「开始录制」，"
                + "然后在屏幕上正常操作，所有点击与滑动都会被记下来。\n\n"
                + "3. 录完点悬浮条上的停止按钮，脚本会自动保存并打开编辑器。\n\n"
                + "4. 在编辑器里可以增删动作、拖动排序、修改坐标和等待时长。\n\n"
                + "5. 点脚本卡片上的运行按钮开始执行，运行时会显示悬浮控制条，"
                + "可随时暂停或停止。\n\n"
                + "常见问题：脚本执行没反应，通常是无障碍服务被系统杀掉了，"
                + "回到本页确认状态为「已开启」；若坐标不准，"
                + "请在编辑器里按当前设备分辨率调整。";

        new GlassDialogBuilder(requireContext())
                .setTitle("使用说明")
                .setMessage(help)
                .setPositiveButton("知道了", null)
                .show();
    }
}
