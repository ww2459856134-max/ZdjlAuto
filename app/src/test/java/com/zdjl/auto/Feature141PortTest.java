package com.zdjl.auto;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.os.Build;

import androidx.test.core.app.ApplicationProvider;

import com.zdjl.auto.util.CacheCleaner;
import com.zdjl.auto.util.FeatureSettings;
import com.zdjl.auto.util.Prefs;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.File;
import java.io.FileOutputStream;

/** v2.37.141：点击助手设置页功能移植的开关默认值与缓存清理回归。 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {Build.VERSION_CODES.TIRAMISU})
public class Feature141PortTest {

    private Context ctx;
    private final String[] keys = {
            FeatureSettings.KEY_APP_ENABLED, FeatureSettings.KEY_KEEP_ALIVE,
            FeatureSettings.KEY_HIDE_BACKGROUND, FeatureSettings.KEY_GESTURE_TRACE,
            FeatureSettings.KEY_TARGET_MARK, FeatureSettings.KEY_RUNNING_TIPS,
            FeatureSettings.KEY_DETAIL_LOG, FeatureSettings.KEY_RESET_LOG,
            FeatureSettings.KEY_VOLUME_STOP
    };

    @Before
    public void setUp() {
        ctx = ApplicationProvider.getApplicationContext();
        clear();
    }

    @After
    public void tearDown() {
        clear();
    }

    private void clear() {
        android.content.SharedPreferences.Editor e = Prefs.of(ctx, Prefs.SETTINGS).edit();
        for (String key : keys) e.remove(key);
        e.commit();
    }

    @Test
    public void defaultsMatchTouchToolSettingSaver() {
        assertFalse(FeatureSettings.isAppEnabled(ctx));
        assertFalse(FeatureSettings.isKeepAliveEnabled(ctx));
        assertFalse(FeatureSettings.isHideBackgroundEnabled(ctx));
        assertFalse(FeatureSettings.isGestureTraceEnabled(ctx));
        assertFalse(FeatureSettings.isTargetMarkEnabled(ctx));
        assertTrue(FeatureSettings.isRunningTipsEnabled(ctx));
        assertTrue(FeatureSettings.isDetailLogEnabled(ctx));
        assertFalse(FeatureSettings.isResetLogEnabled(ctx));
        assertFalse(FeatureSettings.isVolumeKeyStopEnabled(ctx));
    }

    @Test
    public void switchesRoundTripInSettingsPreferences() {
        FeatureSettings.setAppEnabled(ctx, true);
        FeatureSettings.setKeepAliveEnabled(ctx, true);
        FeatureSettings.setHideBackgroundEnabled(ctx, true);
        FeatureSettings.setGestureTraceEnabled(ctx, true);
        FeatureSettings.setTargetMarkEnabled(ctx, true);
        FeatureSettings.setRunningTipsEnabled(ctx, false);
        FeatureSettings.setDetailLogEnabled(ctx, false);
        FeatureSettings.setResetLogEnabled(ctx, true);
        FeatureSettings.setVolumeKeyStopEnabled(ctx, true);
        assertTrue(FeatureSettings.isAppEnabled(ctx));
        assertTrue(FeatureSettings.isKeepAliveEnabled(ctx));
        assertTrue(FeatureSettings.isHideBackgroundEnabled(ctx));
        assertTrue(FeatureSettings.isGestureTraceEnabled(ctx));
        assertTrue(FeatureSettings.isTargetMarkEnabled(ctx));
        assertFalse(FeatureSettings.isRunningTipsEnabled(ctx));
        assertFalse(FeatureSettings.isDetailLogEnabled(ctx));
        assertTrue(FeatureSettings.isResetLogEnabled(ctx));
        assertTrue(FeatureSettings.isVolumeKeyStopEnabled(ctx));
    }

    @Test
    public void cacheCleanerDeletesOnlyCacheChildren() throws Exception {
        File cache = ctx.getCacheDir();
        File nested = new File(cache, "feature141-test/nested");
        assertTrue(nested.isDirectory() || nested.mkdirs());
        File temp = new File(nested, "temp.bin");
        try (FileOutputStream out = new FileOutputStream(temp)) {
            out.write(new byte[2048]);
        }
        assertTrue(CacheCleaner.sizeBytes(ctx) >= 2048);
        long freed = CacheCleaner.clear(ctx);
        assertTrue(freed >= 2048);
        assertFalse(temp.exists());
        assertTrue(cache.isDirectory());
    }

    /** v2.37.148：超级用户模式选择决定 Shizuku 提权通道是否允许使用。 */
    @Test
    public void superUserModeGatesShizukuChannel() {
        com.zdjl.auto.shizuku.SuperUserMode.setMode(ctx, 0);
        assertFalse(com.zdjl.auto.shizuku.ShizukuClick.isAllowed());
        com.zdjl.auto.shizuku.SuperUserMode.setMode(ctx,
                com.zdjl.auto.shizuku.SuperUserMode.MODE_SHIZUKU);
        assertEquals(com.zdjl.auto.shizuku.SuperUserMode.MODE_SHIZUKU,
                com.zdjl.auto.shizuku.SuperUserMode.getMode(ctx));
        assertTrue(com.zdjl.auto.shizuku.ShizukuClick.isAllowed());
        com.zdjl.auto.shizuku.SuperUserMode.setMode(ctx,
                com.zdjl.auto.shizuku.SuperUserMode.MODE_ROOT);
        assertFalse("Root 模式不得混用 Shizuku 通道",
                com.zdjl.auto.shizuku.ShizukuClick.isAllowed());
        com.zdjl.auto.shizuku.SuperUserMode.setMode(ctx, 0);
    }
}
