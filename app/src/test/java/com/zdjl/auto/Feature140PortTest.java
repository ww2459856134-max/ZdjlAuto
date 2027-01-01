package com.zdjl.auto;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.graphics.Color;
import android.os.Build;
import android.util.TypedValue;
import android.view.ContextThemeWrapper;
import android.view.View;

import androidx.fragment.app.Fragment;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;

import com.zdjl.auto.backup.AutoBackupManager;
import com.zdjl.auto.data.ScriptRepository;
import com.zdjl.auto.ui.DynamicTheme;
import com.zdjl.auto.ui.MineFragment;
import com.zdjl.auto.util.Prefs;

import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/** v2.37.140：动态颜色与自动备份移植的回归测试。 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {Build.VERSION_CODES.TIRAMISU})
public class Feature140PortTest {

    private Context ctx;

    @Before
    public void setUp() {
        ctx = ApplicationProvider.getApplicationContext();
        Prefs.of(ctx, Prefs.SETTINGS).edit()
                .remove(DynamicTheme.KEY_ENABLED)
                .remove(DynamicTheme.KEY_SOURCE_COLOR)
                .remove("auto_backup_days")
                .remove("auto_backup_times").commit();
    }

    @After
    public void tearDown() {
        Prefs.of(ctx, Prefs.SETTINGS).edit()
                .remove(DynamicTheme.KEY_ENABLED)
                .remove(DynamicTheme.KEY_SOURCE_COLOR)
                .remove("auto_backup_days")
                .remove("auto_backup_times").commit();
    }

    @Test
    public void dynamicColorDefaultsAndCustomSourceSurviveRestart() {
        assertTrue("TouchTool 默认开启动态颜色", DynamicTheme.isEnabled(ctx));
        assertEquals(Color.BLACK, DynamicTheme.sourceColor(ctx));
        Prefs.of(ctx, Prefs.SETTINGS).edit()
                .putBoolean(DynamicTheme.KEY_ENABLED, false)
                .putInt(DynamicTheme.KEY_SOURCE_COLOR, 0xFF3B82F6).commit();
        assertTrue(!DynamicTheme.isEnabled(ctx));
        assertEquals(0xFF3B82F6, DynamicTheme.sourceColor(ctx));
    }

    /**
     * v2.37.143 回归：跟随壁纸时给设置页 Theme_TTSetting 套动态颜色，
     * 不能把原主题替换成只有颜色属性的 ThemeOverlay，否则 ImageView 的
     * selectableItemBackgroundBorderless / colorOnSurfaceVariant 解析失败。
     */
    @Test
    public void wallpaperWrapKeepsThemeBaseAttributes() {
        Context tt = new ContextThemeWrapper(ctx, R.style.Theme_TTSetting);
        Context wrapped = DynamicTheme.wrap(tt);
        TypedValue tv = new TypedValue();
        assertTrue(wrapped.getTheme().resolveAttribute(
                android.R.attr.selectableItemBackgroundBorderless, tv, true));
        assertTrue(wrapped.getTheme().resolveAttribute(
                com.google.android.material.R.attr.colorOnSurfaceVariant, tv, true));
    }

    /**
     * v2.37.144 真正还原用户路径：动态颜色默认开、跟随壁纸时切到「我的」设置页，
     * 应直接使用 Activity 的动态主题 inflate 成功（不再二次套 ThemeOverlay）。
     */
    @Test
    public void mineSettingsTabInflatesWithDynamicWallpaperTheme() {
        try (ActivityScenario<com.zdjl.auto.ui.MainActivity> sc =
                     ActivityScenario.launch(com.zdjl.auto.ui.MainActivity.class)) {
            sc.onActivity(a -> {
                a.switchTab(com.zdjl.auto.ui.MainActivity.TAB_MINE);
                a.getSupportFragmentManager().executePendingTransactions();
                Fragment f = null;
                for (Fragment item : a.getSupportFragmentManager().getFragments()) {
                    if (item instanceof MineFragment) f = item;
                }
                assertTrue("我的页面应已挂载", f instanceof MineFragment);
                View root = f.getView();
                assertTrue(root != null);
                assertTrue(root.findViewById(R.id.btn_dark_mode_toggle) != null);
                assertTrue(root.findViewById(R.id.row_gesture_trace) != null);
                assertTrue(root.findViewById(R.id.row_volume_stop) != null);
            });
        }
    }

    /** v2.37.145：权限设置必须像 TouchTool 一样是页内可折叠分组，而不是弹窗。 */
    @Test
    public void permissionSettingsExpandsInlineGroup() {
        try (ActivityScenario<com.zdjl.auto.ui.MainActivity> sc =
                     ActivityScenario.launch(com.zdjl.auto.ui.MainActivity.class)) {
            sc.onActivity(a -> {
                a.switchTab(com.zdjl.auto.ui.MainActivity.TAB_MINE);
                a.getSupportFragmentManager().executePendingTransactions();
                Fragment f = null;
                for (Fragment item : a.getSupportFragmentManager().getFragments()) {
                    if (item instanceof MineFragment) f = item;
                }
                assertTrue(f instanceof MineFragment);
                View root = f.getView();
                assertTrue(root != null);
                View entry = root.findViewById(R.id.row_permission_entry);
                View group = root.findViewById(R.id.permission_group);
                assertTrue(entry != null);
                assertTrue(group != null);
                assertTrue("权限分组默认收起", group.getVisibility() == View.GONE);
                assertTrue(root.findViewById(R.id.row_permission_overlay) != null);
                assertTrue(root.findViewById(R.id.row_permission_notification) != null);
                assertTrue(root.findViewById(R.id.row_permission_battery) != null);
                assertTrue(root.findViewById(R.id.row_permission_storage) != null);
                assertTrue("权限分组应有点击助手同款超级用户分段选择",
                        root.findViewById(R.id.super_user_select) != null);
                View select = root.findViewById(R.id.super_user_select);
                android.widget.LinearLayout tg = select.findViewById(R.id.group);
                assertEquals(3, tg.getChildCount());
                android.widget.TextView b0 = (android.widget.TextView) tg.getChildAt(0);
                android.widget.TextView b1 = (android.widget.TextView) tg.getChildAt(1);
                android.widget.TextView b2 = (android.widget.TextView) tg.getChildAt(2);
                assertEquals("不启用", b0.getText().toString());
                assertEquals("Shizuku模式", b1.getText().toString());
                assertEquals("Root模式", b2.getText().toString());
                assertTrue("按钮文字必须有不透明字号", b0.getTextSize() > 0f);
                assertEquals("选中文字 alpha 必须不透明", 0xFF,
                        b0.getCurrentTextColor() >>> 24);
                assertEquals("未选中文字 alpha 必须不透明", 0xFF,
                        b1.getCurrentTextColor() >>> 24);
                assertTrue("选中/未选中文字颜色应有对比",
                        b0.getCurrentTextColor() != b1.getCurrentTextColor());
                // 改回纯 TextView 胶囊后，保留可访问文本且 background 是 RippleDrawable
                assertTrue(b0.getBackground() instanceof android.graphics.drawable.RippleDrawable);
                assertEquals("旧的独立 Shizuku 行应已删除", 0, a.getResources().getIdentifier(
                        "row_shizuku", "id", a.getPackageName()));
                // SettingWidgetNormal 把点击监听挂在内部 MaterialCardView 上，真实点击也落在这里
                View card = entry.findViewById(R.id.card);
                assertTrue(card != null);
                card.performClick();
                assertTrue("点击权限设置标题应展开分组", group.getVisibility() == View.VISIBLE);
            });
        }
    }

    @Test
    public void autoBackupIntervalOptionsRoundTrip() {
        assertEquals(0, AutoBackupManager.intervalIndex(ctx));
        assertEquals("不备份", AutoBackupManager.intervalLabel(ctx));
        for (int i = 1; i < AutoBackupManager.DAYS.length; i++) {
            AutoBackupManager.setIntervalIndex(ctx, i);
            assertEquals(i, AutoBackupManager.intervalIndex(ctx));
            assertEquals(AutoBackupManager.LABELS[i], AutoBackupManager.intervalLabel(ctx));
        }
        AutoBackupManager.setIntervalIndex(ctx, 0);
        assertEquals("不备份", AutoBackupManager.intervalLabel(ctx));
    }

    @Test
    public void backupJsonContainsAllScriptsAndGlobalVariables() throws Exception {
        Prefs.of(ctx, Prefs.GLOBAL_VARS).edit()
                .putString("g.feature140", "backup-ok").commit();
        JSONObject root = new JSONObject(AutoBackupManager.buildBackupJson(ctx));
        assertEquals("zdjl-auto-backup", root.getString("schema"));
        assertEquals(1, root.getInt("schemaVersion"));
        assertEquals("backup-ok",
                root.getJSONObject("globalVariables").getString("g.feature140"));
        assertEquals(ScriptRepository.get(ctx).getAllScripts().size(),
                root.getJSONArray("scripts").length());
        assertTrue(root.has("preferences"));
        assertTrue(root.getLong("exportedAt") > 0);
        Prefs.of(ctx, Prefs.GLOBAL_VARS).edit().remove("g.feature140").commit();
    }
}
