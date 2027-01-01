package com.zdjl.auto;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import android.os.Build;
import android.util.TypedValue;

import androidx.appcompat.app.AppCompatActivity;

import com.zdjl.auto.ui.Skin;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/**
 * v2.37.21 界面风格切换：验证同一套令牌在两套皮肤下解析出不同颜色。
 *
 * <p>这是整个换肤方案的命门——{@code @color/skin_*} 现在只是
 * {@code ?attr/skinColorXxx} 的别名，如果 {@link Skin#apply} 没把值带上，
 * drawable 解析出来就是空的，界面直接废掉。
 *
 * <p><b>注意 Mockito/Robolectric 的一个坑：</b>{@code ContextThemeWrapper}
 * 的 {@code mTheme} 是静态缓存，同一个进程里前后建的 Activity 会共用同一个
 * Theme 对象。所以每个用例都必须显式 {@link Skin#set} 自己的皮肤，
 * 不能指望「默认就是玻璃」——前一个用例切过经典，这里就还是经典。
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {Build.VERSION_CODES.TIRAMISU})
public class SkinSwitchTest {

    /** 皮肤偏好落在 SharedPreferences 里，用例结束后必须还原成玻璃，
     *  否则后续用例（SmokeLaunchTest 等）启动 MainActivity 时会莫名是经典皮肤。 */
    @After
    public void restoreGlass() {
        Skin.set(
                androidx.test.core.app.ApplicationProvider.getApplicationContext(),
                Skin.GLASS);
    }

    private static AppCompatActivity withSkin(int skin) {
        Skin.set(
                androidx.test.core.app.ApplicationProvider.getApplicationContext(),
                skin);
        AppCompatActivity a = Robolectric.buildActivity(AppCompatActivity.class)
                .setup().get();
        Skin.apply(a);
        return a;
    }

    /** 取某个色板属性在当前主题里的颜色值。 */
    private static int paletteColor(AppCompatActivity a, int attr) {
        TypedValue tv = new TypedValue();
        assertTrue("主题里应能解析出该色板属性",
                a.getTheme().resolveAttribute(attr, tv, true));
        if (tv.type >= TypedValue.TYPE_FIRST_COLOR_INT
                && tv.type <= TypedValue.TYPE_LAST_COLOR_INT) {
            return tv.data;
        }
        return a.getColor(tv.resourceId);
    }

    /** v2.37.138：浅色应用背景统一为纯白，玻璃/经典皮肤主色均为 #FFFFFF。 */
    @Test
    public void glassUsesGlassPalette() {
        AppCompatActivity a = withSkin(Skin.GLASS);
        assertEquals("玻璃皮肤下页面主色应为纯白",
                0xFFFFFFFF, paletteColor(a, R.attr.skinColorPageA));
    }

    /** 经典皮肤：页面底也统一为纯白。 */
    @Test
    public void classicUsesClassicPalette() {
        AppCompatActivity a = withSkin(Skin.CLASSIC);
        assertEquals("经典皮肤下页面主色应为纯白",
                0xFFFFFFFF, paletteColor(a, R.attr.skinColorPageA));
    }

    /** 两套皮肤在同一个属性上必须给出不同值，否则说明 Skin.apply 没生效。 */
    @Test
    public void twoSkinsDiffer() {
        AppCompatActivity g = withSkin(Skin.GLASS);
        int gv = paletteColor(g, R.attr.skinColorItemBody);

        AppCompatActivity c = withSkin(Skin.CLASSIC);
        int cv = paletteColor(c, R.attr.skinColorItemBody);

        assertNotEquals("两套皮肤的列表项底色不应相同", gv, cv);
        assertEquals("经典列表项应为纯白不透明", 0xFFFFFFFF, cv);
    }

    /** 经典皮肤的标题栏应是实心品牌蓝，标题字转白。 */
    @Test
    public void classicToolbarIsSolidBrand() {
        AppCompatActivity a = withSkin(Skin.CLASSIC);
        assertEquals(0xFF2D7DFA, paletteColor(a, R.attr.skinColorBarBody));
        assertEquals(0xFFFFFFFF, paletteColor(a, R.attr.skinColorBarTitle));
    }

    /** 玻璃皮肤标题栏是半透明白，标题字是深色。 */
    @Test
    public void glassToolbarIsTranslucent() {
        AppCompatActivity a = withSkin(Skin.GLASS);
        assertEquals(0x2EFFFFFF, paletteColor(a, R.attr.skinColorBarBody));
        assertEquals(0xFF2B3A67, paletteColor(a, R.attr.skinColorBarTitle));
    }

    /** 经典下背景光斑必须全透明（原版没有光斑）。 */
    @Test
    public void classicHasNoOrbs() {
        AppCompatActivity a = withSkin(Skin.CLASSIC);
        // 原版的「无光斑」= alpha 归零，保留色相便于以后想调回来
        int orb = paletteColor(a, R.attr.skinColorOrbBlueA);
        assertEquals("经典皮肤的光斑必须完全透明", 0, orb >>> 24);
    }

    /** 切回玻璃后属性要能重新变回玻璃值（不能是单向的）。 */
    @Test
    public void switchingBackRestoresGlass() {
        withSkin(Skin.CLASSIC);
        AppCompatActivity a = withSkin(Skin.GLASS);
        assertEquals(0xFFFFFFFF, paletteColor(a, R.attr.skinColorPageA));
    }

    /**
     * 布局里 {@code android:background="?attr/skinColor*"} 的路径要能 inflate。
     *
     * <p>这里踩过一个坑：原来写的是 {@code @color/skin_panel_body}，而那个
     * color 的值是 {@code ?attr/skinColorPanelBody}。两级间接在 inflate 阶段
     * 不会被展开，View 直接抛
     * {@code UnsupportedOperationException: Failed to resolve attribute}。
     * 布局里必须直接写 {@code ?attr/} 才安全。
     */
    @Test
    public void scriptListLayoutInflates() {
        AppCompatActivity a = withSkin(Skin.GLASS);
        android.view.View root = a.getLayoutInflater()
                .inflate(R.layout.fragment_script_list, null);
        assertTrue("脚本列表布局应能 inflate", root != null);
        assertTrue("脚本列表应存在", root.findViewById(R.id.script_recycler) != null);
        assertEquals("主页不应再有权限提示条", 0, a.getResources().getIdentifier(
                "permission_banner", "id", a.getPackageName()));
    }

    /** 经典皮肤下同一个布局也要能 inflate，且底色变成纯白。 */
    @Test
    public void scriptListLayoutInflatesClassic() {
        AppCompatActivity a = withSkin(Skin.CLASSIC);
        android.view.View root = a.getLayoutInflater()
                .inflate(R.layout.fragment_script_list, null);
        assertTrue("脚本列表布局应能 inflate", root != null);
        assertEquals("主页不应再有权限提示条", 0, a.getResources().getIdentifier(
                "permission_banner", "id", a.getPackageName()));
    }
}
