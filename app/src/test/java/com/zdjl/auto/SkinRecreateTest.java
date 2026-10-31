package com.zdjl.auto;

import android.os.Build;

import androidx.appcompat.app.AppCompatActivity;
import androidx.test.core.app.ActivityScenario;

import com.zdjl.auto.ui.MainActivity;
import com.zdjl.auto.ui.Skin;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

/**
 * v2.37.21 切换经典皮肤的完整链路：改偏好 → 触发重建 → 新界面续播扩散。
 *
 * <p>真机上是这条路径闪退（重建后只剩半张卡片，然后回桌面），
 * 这里把每一步都走一遍，把崩溃点逼出来。
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {Build.VERSION_CODES.TIRAMISU})
public class SkinRecreateTest {

    @Before
    public void setUp() {
        Skin.set(
                androidx.test.core.app.ApplicationProvider.getApplicationContext(),
                Skin.GLASS);
    }

    @After
    public void tearDown() {
        Skin.set(
                androidx.test.core.app.ApplicationProvider.getApplicationContext(),
                Skin.GLASS);
    }

    @Test
    public void switchToClassicRebuildsSafely() {
        try (ActivityScenario<MainActivity> sc = ActivityScenario.launch(MainActivity.class)) {
            sc.onActivity(a -> {
                Skin.set(a, Skin.CLASSIC);
                Skin.apply(a);
            });
            ShadowLooper.idleMainLooper();
            sc.onActivity(a -> {
                // 重建后界面应仍然存活
                System.out.println("PROBE alive=" + !a.isFinishing());
            });
        }
    }

    /** 走 switchTo 的完整路径（含快照 + 触发重建 + 扩散）。 */
    @Test
    public void switchToWithRevealDoesNotCrash() {
        try (ActivityScenario<MainActivity> sc = ActivityScenario.launch(MainActivity.class)) {
            sc.onActivity(a -> {
                android.view.View anchor = a.findViewById(R.id.bottom_nav);
                Skin.switchTo(a, Skin.CLASSIC, anchor);
            });
            ShadowLooper.idleMainLooper();
            System.out.println("PROBE done, no crash");
        }
    }

    /** 经典皮肤 + 夜间模式下，布局仍要能 inflate（attr 全覆盖）。 */
    @Test
    public void classicInNightModeInflates() {
        Skin.set(
                androidx.test.core.app.ApplicationProvider.getApplicationContext(),
                Skin.CLASSIC);
        androidx.appcompat.app.AppCompatDelegate.setDefaultNightMode(
                androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_YES);
        try (ActivityScenario<MainActivity> sc = ActivityScenario.launch(MainActivity.class)) {
            sc.onActivity(a -> {
                System.out.println("PROBE night classic alive=" + !a.isFinishing());
                android.view.View v = a.findViewById(R.id.bottom_nav);
                org.junit.Assert.assertNotNull("底部导航应存在", v);
            });
        } finally {
            androidx.appcompat.app.AppCompatDelegate.setDefaultNightMode(
                    androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_NO);
        }
    }

    /** 逐个 Inflate 关键布局，任何 attr 缺值都会在这里炸。 */
    @Test
    public void allKeyLayoutsInflateUnderBothSkins() {
        int[] layouts = {R.layout.activity_main, R.layout.fragment_script_list,
                R.layout.fragment_market, R.layout.fragment_mine,
                R.layout.fragment_templates, R.layout.activity_script_edit,
                R.layout.item_market};
        for (int skin : new int[]{Skin.GLASS, Skin.CLASSIC}) {
            Skin.set(
                androidx.test.core.app.ApplicationProvider.getApplicationContext(), skin);
            for (int layout : layouts) {
                try (ActivityScenario<MainActivity> sc =
                             ActivityScenario.launch(MainActivity.class)) {
                    sc.onActivity(a -> {
                        android.view.View root = a.getLayoutInflater()
                                .inflate(layout, null);
                        org.junit.Assert.assertNotNull(
                                "布局应能 inflate: " + layout, root);
                    });
                }
            }
        }
        System.out.println("PROBE all layouts ok");
    }
}
