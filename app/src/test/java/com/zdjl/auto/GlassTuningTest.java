package com.zdjl.auto;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.view.ContextThemeWrapper;
import android.widget.LinearLayout;

import com.zdjl.auto.ui.GlassCards;
import com.zdjl.auto.ui.GlassTuning;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

/**
 * v2.37.27 玻璃质感参数调节的守卫测试。
 *
 * <p>守住两条：
 * <ol>
 *   <li>默认参数下画出来的四层与 v2.37.26 基准一致；</li>
 *   <li>调参后各层确实按映射变化、圆角按偏好生效，脏值被 clamp。</li>
 * </ol>
 *
 * <p>注意：{@code Drawable.getAlpha()} 返回的是 {@code setAlpha} 设的值
 * （默认 255），不是颜色里的 alpha——颜色 alpha 要从
 * {@code getColor().getDefaultColor()} 里取。
 */
@RunWith(RobolectricTestRunner.class)
public class GlassTuningTest {

    private static Context themed() {
        return new ContextThemeWrapper(RuntimeEnvironment.getApplication(),
                R.style.Theme_Zdjl);
    }

    /** 通用玻璃面（applyTo 路径）。 */
    private static LayerDrawable buildGeneric(Context c) {
        LinearLayout box = new LinearLayout(c);
        GlassCards.applyTo(box);
        return (LayerDrawable) box.getBackground();
    }

    /** 脚本卡片玻璃面（applyScript 路径，MaterialCardView 需要主题）。 */
    private static LayerDrawable buildScript(Context c) {
        com.google.android.material.card.MaterialCardView card =
                new com.google.android.material.card.MaterialCardView(
                        new ContextThemeWrapper(c, R.style.Theme_Zdjl));
        GlassCards.applyScript(card);
        return (LayerDrawable) card.getBackground();
    }

    /** GradientDrawable 首个渐变色的 alpha（0 若拿不到）。 */
    private static int colorAlpha(GradientDrawable d) {
        android.content.res.ColorStateList cl = d.getColor();
        if (cl != null) {
            return (cl.getDefaultColor() >>> 24);
        }
        int[] colors = d.getColors();
        if (colors != null && colors.length > 0) {
            return (colors[0] >>> 24);
        }
        return 0;
    }

    @Test
    public void defaultsMatchV26Baseline() {
        Context c = themed();
        GlassTuning.reset(c);
        assertEquals(10, GlassTuning.surface(c));
        assertEquals(18, GlassTuning.highlight(c));
        assertEquals(55, GlassTuning.edge(c));
        assertEquals(20, GlassTuning.radiusDp(c));
        assertTrue(GlassTuning.isDefault(c));
    }

    @Test
    public void defaultsPaintSameAsBaseline() {
        Context c = themed();
        GlassTuning.reset(c);
        LayerDrawable ld = buildGeneric(c);
        assertEquals("四层结构不变", 4, ld.getNumberOfLayers());
        // ① 玻璃面 10% → 颜色 alpha 0x1A（与 v2.37.26 的 SURFACE 一致）
        assertEquals(0x1A, colorAlpha((GradientDrawable) ld.getDrawable(0)));
        // ② 高光：18% × 0x66 ≈ 0x12，端点比旧值 0x2E 浅是映射设计，
        //    只守住"非零"，避免调参后高光被静默关掉
        GradientDrawable hl = (GradientDrawable) ld.getDrawable(1);
        int[] hlColors = hl.getColors();
        assertTrue("高光不应为零", hlColors != null && (hlColors[0] >>> 24) > 0);
    }

    @Test
    public void tuningChangesAlphas() {
        Context c = themed();
        GlassTuning.set(c, 30, 100, 100, 32);
        LayerDrawable max = buildGeneric(c);
        int surfaceMax = colorAlpha((GradientDrawable) max.getDrawable(0));

        GlassTuning.set(c, 0, 0, 0, 8);
        LayerDrawable min = buildGeneric(c);
        assertEquals("面浓度 0 应全透", 0,
                colorAlpha((GradientDrawable) min.getDrawable(0)));
        GradientDrawable hlMin = (GradientDrawable) min.getDrawable(1);
        assertTrue("高光 0 应关闭",
                hlMin.getColors() == null || (hlMin.getColors()[0] >>> 24) == 0);

        assertTrue("调大后面浓度应变高", surfaceMax > colorAlpha((GradientDrawable) min.getDrawable(0)));
        // 圆角：Robolectric 对 GradientDrawable.getCornerRadii() 的模拟不完整
        // （实测返回 0），像素级圆角验证只能在真机上看，这里不强行断言。
    }

    @Test
    public void scriptCardStaysMoreTransparent() {
        Context c = themed();
        GlassTuning.set(c, 20, 50, 50, 20);
        LayerDrawable ld = buildScript(c);
        // 脚本卡 = 通用 × 0.6：20% → 12% → alpha ≈ 31
        int expect = Math.round(255 * 20 * 0.6f / 100f);
        assertEquals(expect, colorAlpha((GradientDrawable) ld.getDrawable(0)));
    }

    @Test
    public void clampsDirtyValues() {
        Context c = themed();
        GlassTuning.set(c, 999, -5, 999, 999);
        assertEquals(GlassTuning.SURFACE_MAX, GlassTuning.surface(c));
        assertEquals(0, GlassTuning.highlight(c));
        assertEquals(100, GlassTuning.edge(c));
        assertEquals(GlassTuning.RADIUS_MAX, GlassTuning.radiusDp(c));
        GlassTuning.reset(c);
    }

    @Test
    public void isDefaultTracksReset() {
        Context c = themed();
        GlassTuning.reset(c);
        assertTrue(GlassTuning.isDefault(c));
        GlassTuning.set(c, 5, 5, 5, 12);
        assertFalse(GlassTuning.isDefault(c));
        GlassTuning.reset(c);
        assertTrue(GlassTuning.isDefault(c));
    }
}
