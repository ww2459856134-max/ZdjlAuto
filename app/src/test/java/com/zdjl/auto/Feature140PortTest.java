package com.zdjl.auto;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.graphics.Color;
import android.os.Build;

import androidx.test.core.app.ApplicationProvider;

import com.zdjl.auto.backup.AutoBackupManager;
import com.zdjl.auto.data.ScriptRepository;
import com.zdjl.auto.ui.DynamicTheme;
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
