package com.zdjl.auto;

import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.res.Configuration;
import android.util.TypedValue;
import android.view.ContextThemeWrapper;

import com.zdjl.auto.ui.Skin;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/**
 * v2.37.24 夜间模式：玻璃 / 经典两套皮肤在夜间下的实际取色。
 *
 * <h3>为什么不用 ActivityScenario</h3>
 * 它在整个用例里复用同一个 Activity 实例，而 Activity 的主题是在
 * {@code onCreate} 时按当时的配置构建好的。中途切到 night 之后，
 * 老 Activity 的主题不会重新解析——测出来永远是浅色，会让人误判
 * 「修了也没用」。所以这里统一用「按当前配置新建一个带主题的 Context」
 * 来读值，等价于真机上「切夜间 → Activity 重建 → 新实例按新配置构主题」。
 *
 * <h3>踩过的坑，别重复</h3>
 * Robolectric 里下面三条都不改资源解析用的 {@code uiMode}：
 * {@code AppCompatDelegate.setDefaultNightMode}、
 * {@code @Config(qualifiers="night")}、
 * {@code Resources.updateConfiguration}。
 * 唯一有效的是 {@code RuntimeEnvironment.setQualifiers("+night")}。
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {android.os.Build.VERSION_CODES.TIRAMISU})
public class NightModeClassicTest {

    private static Context app() {
        return RuntimeEnvironment.getApplication();
    }

    @Before
    public void setUp() {
        Skin.set(app(), Skin.GLASS);
        RuntimeEnvironment.setQualifiers("+notnight");
    }

    @After
    public void tearDown() {
        Skin.set(app(), Skin.GLASS);
        RuntimeEnvironment.setQualifiers("+notnight");
    }

    private static void toNight() {
        RuntimeEnvironment.setQualifiers("+night");
        int uiMode = app().getResources().getConfiguration().uiMode;
        assertTrue("测试环境未能切到夜间（Robolectric 资源选择器没生效）",
                (uiMode & Configuration.UI_MODE_NIGHT_MASK)
                        == Configuration.UI_MODE_NIGHT_YES);
    }

    /** 按当前皮肤与当前明暗新建一个带主题的 Context，等价于 Activity 重建。 */
    private static Context themed() {
        ContextThemeWrapper w = new ContextThemeWrapper(app(), R.style.Theme_Zdjl);
        // 经典皮肤在真机上由 Skin.apply 叠一层，这里照做
        if (Skin.isClassic(app())) {
            w.getTheme().applyStyle(R.style.SkinClassic, true);
        }
        return w;
    }

    private static int attr(Context c, int attr) {
        TypedValue tv = new TypedValue();
        if (!c.getTheme().resolveAttribute(attr, tv, true)) {
            return 0;
        }
        if (tv.type >= TypedValue.TYPE_FIRST_COLOR_INT
                && tv.type <= TypedValue.TYPE_LAST_COLOR_INT) {
            return tv.data;
        }
        if (tv.resourceId != 0) {
            return c.getColor(tv.resourceId);
        }
        return 0;
    }

    // ─────────────────────────── 玻璃

    /**
     * v2.37.151 回归：夜间 Theme.Zdjl 是 values-night 中的整套替换定义，
     * 必须与浅色版一样完整带 TouchTool 尺寸/组件属性；否则动态取色下
     * 切夜间重建，fragment_mine 的 ?attr/defaultPadding 会解析失败直接闪退。
     */
    @Test
    public void nightThemeResolvesAllTouchToolComponentAttrs() {
        toNight();
        Context c = themed();
        int[] attrs = {
                R.attr.defaultPadding, R.attr.defaultOffset,
                R.attr.iconButtonSize, R.attr.iconButtonPadding,
                R.attr.smallIconButtonSize, R.attr.halfIconButtonSize,
                R.attr.minTouchTargetSize,
                com.google.android.material.R.attr.listItemCardViewStyle
        };
        for (int attr : attrs) {
            TypedValue tv = new TypedValue();
            assertTrue("夜间 Theme.Zdjl 缺少属性 #" + attr,
                    c.getTheme().resolveAttribute(attr, tv, true));
        }
    }

    @Test
    public void glassLightIsLight() {
        int c = attr(themed(), R.attr.skinColorPageA);
        assertTrue("玻璃浅色底应偏亮：" + hex(c), luminance(c) > 150);
    }

    /** 玻璃皮肤：夜间页面底必须变暗。v2.37.23 及以前这里纹丝不动。 */
    @Test
    public void glassNightIsDark() {
        toNight();
        int c = attr(themed(), R.attr.skinColorPageA);
        assertTrue("玻璃夜间底应偏暗：" + hex(c), luminance(c) < 90);
    }

    /** 玻璃夜间必须同时把窗口底换成深色（v2.37.24 补的那条 item）。 */
    @Test
    public void glassNightWindowBackgroundIsDark() {
        toNight();
        int c = attr(themed(), android.R.attr.colorBackground);
        assertTrue("玻璃夜间 colorBackground 应偏暗：" + hex(c), luminance(c) < 90);
    }

    // ─────────────────────────── 经典

    @Test
    public void classicLightIsLight() {
        Skin.set(app(), Skin.CLASSIC);
        int c = attr(themed(), R.attr.skinColorPageA);
        assertTrue("经典浅色底应偏亮：" + hex(c), luminance(c) > 200);
    }

    /**
     * 经典皮肤：夜间页面底必须变暗。
     *
     * <p>这就是用户报的 bug——v2.37.23 及以前 {@code values-night} 里压根
     * 没有 {@code SkinClassic}，夜间拿到的还是 {@code #FFF5F6F8}。
     */
    @Test
    public void classicNightIsDark() {
        Skin.set(app(), Skin.CLASSIC);
        toNight();
        int c = attr(themed(), R.attr.skinColorPageA);
        assertTrue("经典夜间底应偏暗（v2.37.23 及以前这里是 fff5f6f8）：" + hex(c),
                luminance(c) < 90);
    }

    /** 经典夜间必须换上整套色板，不能只换页面底。 */
    @Test
    public void classicNightHasFullPalette() {
        Skin.set(app(), Skin.CLASSIC);
        toNight();
        Context c = themed();
        int page = attr(c, R.attr.skinColorPageA);
        int barBody = attr(c, R.attr.skinColorBarBody);
        int barTitle = attr(c, R.attr.skinColorBarTitle);
        int item = attr(c, R.attr.skinColorItemBody);
        int nav = attr(c, R.attr.skinColorNavBody);
        assertTrue("页面底应偏暗：" + hex(page), luminance(page) < 90);
        assertTrue("标题栏应偏暗：" + hex(barBody), luminance(barBody) < 90);
        assertTrue("标题文字应偏亮：" + hex(barTitle), luminance(barTitle) > 150);
        assertTrue("列表项卡片应偏暗：" + hex(item), luminance(item) < 90);
        assertTrue("底部导航应偏暗：" + hex(nav), luminance(nav) < 90);
    }

    /** 经典夜间的主按钮仍是品牌蓝，不能跟着变暗到看不见。 */
    @Test
    public void classicNightKeepsPrimaryButtonVisible() {
        Skin.set(app(), Skin.CLASSIC);
        toNight();
        Context c = themed();
        int btn = attr(c, R.attr.skinColorBtnBody);
        int txt = attr(c, R.attr.skinColorBtnText);
        assertTrue("按钮底色应可辨认：" + hex(btn), luminance(btn) > 60);
        assertTrue("按钮文字应偏亮：" + hex(txt), luminance(txt) > 150);
    }

    /** 浅色与夜间必须真的不同——防止「改了但没生效」。 */
    @Test
    public void skinsDifferBetweenLightAndNight() {
        for (int skin : new int[]{Skin.GLASS, Skin.CLASSIC}) {
            Skin.set(app(), skin);
            RuntimeEnvironment.setQualifiers("+notnight");
            int light = attr(themed(), R.attr.skinColorPageA);
            toNight();
            int dark = attr(themed(), R.attr.skinColorPageA);
            assertTrue("skin=" + skin + " 浅色与夜间不该相同：" + hex(light),
                    light != dark);
            assertTrue("skin=" + skin + " 夜间应更暗：light=" + hex(light)
                    + " dark=" + hex(dark), luminance(dark) < luminance(light));
            RuntimeEnvironment.setQualifiers("+notnight");
        }
    }

    private static int luminance(int argb) {
        return (((argb >> 16) & 0xFF) * 299
                + ((argb >> 8) & 0xFF) * 587
                + (argb & 0xFF) * 114) / 1000;
    }

    private static String hex(int c) {
        return String.format("#%08X(lum=%d)", c, luminance(c));
    }
}
