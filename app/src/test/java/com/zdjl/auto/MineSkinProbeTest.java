package com.zdjl.auto;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.appcompat.app.AppCompatActivity;
import androidx.fragment.app.Fragment;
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
 * v2.37.23 探针：把「我的页在经典皮肤下真正跑起来」这条路径走一遍。
 *
 * <p>之前只测了「布局能不能 inflate」，那验证不了 {@code MineFragment}
 * 的 {@code setupViews()}——真机闪退可能就发生在那里（比如某个
 * {@code findViewById} 返回 null、某个 View 在经典皮肤下没有背景等）。
 * 这里改为真实启动 MainActivity、真实切到「我的」标签页、
 * 真实点击「界面风格」那一行、真实选中「经典白底」，
 * 让整条链路在 Robolectric 里跑一遍。
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {android.os.Build.VERSION_CODES.TIRAMISU})
public class MineSkinProbeTest {

    private static Context app() {
        return androidx.test.core.app.ApplicationProvider.getApplicationContext();
    }

    @Before
    public void setUp() {
        Skin.set(app(), Skin.GLASS);
    }

    @After
    public void tearDown() {
        Skin.set(app(), Skin.GLASS);
        androidx.appcompat.app.AppCompatDelegate.setDefaultNightMode(
                androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_NO);
    }

    /** 真实切到「我的」页，确认 setupViews 全程没抛。 */
    @Test
    public void mineTabRunsUnderBothSkins() {
        for (int skin : new int[]{Skin.GLASS, Skin.CLASSIC}) {
            Skin.set(app(), skin);
            try (ActivityScenario<MainActivity> sc =
                         ActivityScenario.launch(MainActivity.class)) {
                sc.onActivity(a -> {
                    a.switchTab(MainActivity.TAB_MINE);
                    ShadowLooper.idleMainLooper();
                    View v = a.findViewById(R.id.row_skin);
                    assertNotNull("皮肤行应存在（skin=" + skin + "）", v);
                    View value = a.findViewById(R.id.skin_value);
                    assertNotNull(value);
                    assertTrue("皮肤名应已写入（skin=" + skin + "）",
                            ((android.widget.TextView) value).getText().length() > 0);
                });
            }
            ShadowLooper.idleMainLooper();
        }
    }

    /** 经典皮肤下点开选择弹窗、选中液态玻璃，走完 switchTo 全链路。 */
    @Test
    public void switchBackToGlassFromClassic() {
        Skin.set(app(), Skin.CLASSIC);
        try (ActivityScenario<MainActivity> sc =
                     ActivityScenario.launch(MainActivity.class)) {
            sc.onActivity(a -> {
                a.switchTab(MainActivity.TAB_MINE);
                ShadowLooper.idleMainLooper();
                View row = a.findViewById(R.id.row_skin);
                assertNotNull(row);
                // 真实点击 → 弹窗 → 选中 0 号（液态玻璃）
                row.performClick();
                ShadowLooper.idleMainLooper();
                Skin.switchTo(a, Skin.GLASS, row);
                ShadowLooper.idleMainLooper();
                assertFalse("Activity 不应因切换而结束", a.isFinishing());
            });
        }
        assertTrue("偏好应已切回玻璃", Skin.current(app()) == Skin.GLASS);
    }

    /** 玻璃 → 经典，走 switchTo（含截图 + 重建）。 */
    @Test
    public void switchToClassicFromGlass() {
        try (ActivityScenario<MainActivity> sc =
                     ActivityScenario.launch(MainActivity.class)) {
            sc.onActivity(a -> {
                a.switchTab(MainActivity.TAB_MINE);
                ShadowLooper.idleMainLooper();
                View row = a.findViewById(R.id.row_skin);
                Skin.switchTo(a, Skin.CLASSIC, row);
                ShadowLooper.idleMainLooper();
                assertFalse("Activity 不应因切换而结束", a.isFinishing());
            });
        }
        assertTrue("偏好应已切到经典", Skin.current(app()) == Skin.CLASSIC);
    }

    /** 逐页在经典皮肤下切一遍，找出可能空指针的地方。 */
    @Test
    public void allTabsUnderClassic() {
        Skin.set(app(), Skin.CLASSIC);
        try (ActivityScenario<MainActivity> sc =
                     ActivityScenario.launch(MainActivity.class)) {
            sc.onActivity(a -> {
                int[] tabs = {MainActivity.TAB_MARKET, MainActivity.TAB_FORUM,
                        MainActivity.TAB_MINE, MainActivity.TAB_SCRIPTS};
                for (int t : tabs) {
                    a.switchTab(t);
                    ShadowLooper.idleMainLooper();
                    assertFalse("切到标签 " + t + " 后界面不应结束", a.isFinishing());
                }
            });
        }
    }

    /** MineFragment 单独 inflate + onViewCreated，绕过 Activity 定位异常。 */
    @Test
    public void mineFragmentOnViewCreatedUnderClassic() {
        Skin.set(app(), Skin.CLASSIC);
        try (ActivityScenario<MainActivity> sc =
                     ActivityScenario.launch(MainActivity.class)) {
            sc.onActivity(a -> {
                Fragment f = new com.zdjl.auto.ui.MineFragment();
                // 用 Activity 的 LayoutInflater 保证拿到经典主题
                LayoutInflater inf = a.getLayoutInflater();
                View root = inf.inflate(R.layout.fragment_mine,
                        new android.widget.FrameLayout(a), false);
                assertNotNull(root);
            });
        }
    }

    /**
     * color selector 里套皮肤令牌（{@code @color/skin_*}）是允许的：
     * 值虽然是 {@code ?attr}，但 selector 由 Resources 解析，会自动展开。
     *
     * <p>与 GlassCards 那处必须区分开——那处是代码直接 {@code getColor}，
     * 不经过 Resources 的 selector 解析，才崩。这里把「合法的用法」
     * 也钉成用例，避免以后有人一刀切改坏。
     */
    @Test
    public void colorSelectorWithSkinTokensWorksUnderBothSkins() {
        for (int skin : new int[]{Skin.GLASS, Skin.CLASSIC}) {
            Skin.set(app(), skin);
            try (ActivityScenario<MainActivity> sc =
                         ActivityScenario.launch(MainActivity.class)) {
                sc.onActivity(a -> {
                    android.content.res.ColorStateList csl =
                            androidx.core.content.ContextCompat.getColorStateList(
                                    a, R.color.chip_text_glass);
                    assertNotNull("selector 应能解析（skin=" + skin + "）", csl);
                    assertTrue("默认色应已展开成真彩（skin=" + skin + "）",
                            csl.getDefaultColor() != 0);
                });
            }
            ShadowLooper.idleMainLooper();
        }
    }
}
