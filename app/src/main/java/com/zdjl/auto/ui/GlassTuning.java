package com.zdjl.auto.ui;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * v2.37.27 主页卡片「液态玻璃」参数调节。
 *
 * <h3>可调的四样</h3>
 * 对应 {@link GlassCards} 配方里的四层：
 * <ul>
 *   <li><b>玻璃面浓度</b> {@code surface}：白色填充的 alpha（0～30%）。
 *       调高更"奶"、更遮背景；调低更透、卡片边界只剩高光和亮边；</li>
 *   <li><b>高光</b> {@code highlight}：左上对角高光强度（0～100），
 *       方向光的来源；</li>
 *   <li><b>折射亮边</b> {@code edge}：1.5dp 描边强度（0～100），
 *       玻璃轮廓的主要来源；</li>
 *   <li><b>圆角</b> {@code radius}：8～32dp。</li>
 * </ul>
 *
 * <p>下沿阴影跟随玻璃面浓度联动（浓度高 → 阴影也重一点），不单独暴露，
 * 少一个滑杆，普通用户调不出"四层全关"的坏状态。
 *
 * <h3>存储</h3>
 * 和皮肤/夜间同用 {@code theme} 偏好文件。存的是 0～100 的原始滑杆值，
 * 换算成 alpha 在 {@link GlassCards} 里做——改映射不用迁移偏好。
 *
 * <p>经典白底下整行隐藏（同自定义背景），参数保留但不生效。
 */
public final class GlassTuning {

    private static final String PREFS = "theme";

    public static final String KEY_SURFACE = "glass_surface";
    public static final String KEY_HIGHLIGHT = "glass_highlight";
    public static final String KEY_EDGE = "glass_edge";
    public static final String KEY_RADIUS = "glass_radius";

    /** 滑杆范围与默认值（对齐 v2.37.26 的观感基准）。 */
    public static final int SURFACE_MAX = 30;      // %
    public static final int SURFACE_DEF = 10;
    public static final int HIGHLIGHT_DEF = 18;
    public static final int EDGE_DEF = 55;
    public static final int RADIUS_MIN = 8;        // dp
    public static final int RADIUS_MAX = 32;
    public static final int RADIUS_DEF = 20;

    private GlassTuning() {
    }

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static int surface(Context c) {
        return clamp(prefs(c).getInt(KEY_SURFACE, SURFACE_DEF), 0, SURFACE_MAX);
    }

    public static int highlight(Context c) {
        return clamp(prefs(c).getInt(KEY_HIGHLIGHT, HIGHLIGHT_DEF), 0, 100);
    }

    public static int edge(Context c) {
        return clamp(prefs(c).getInt(KEY_EDGE, EDGE_DEF), 0, 100);
    }

    public static int radiusDp(Context c) {
        return clamp(prefs(c).getInt(KEY_RADIUS, RADIUS_DEF), RADIUS_MIN, RADIUS_MAX);
    }

    public static void set(Context c, int surface, int highlight, int edge, int radiusDp) {
        prefs(c).edit()
                .putInt(KEY_SURFACE, clamp(surface, 0, SURFACE_MAX))
                .putInt(KEY_HIGHLIGHT, clamp(highlight, 0, 100))
                .putInt(KEY_EDGE, clamp(edge, 0, 100))
                .putInt(KEY_RADIUS, clamp(radiusDp, RADIUS_MIN, RADIUS_MAX))
                .apply();
    }

    /** 是否全部等于默认值（决定「重置」按钮显隐）。 */
    public static boolean isDefault(Context c) {
        return surface(c) == SURFACE_DEF && highlight(c) == HIGHLIGHT_DEF
                && edge(c) == EDGE_DEF && radiusDp(c) == RADIUS_DEF;
    }

    public static void reset(Context c) {
        set(c, SURFACE_DEF, HIGHLIGHT_DEF, EDGE_DEF, RADIUS_DEF);
    }

    private static int clamp(int v, int lo, int hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }
}
