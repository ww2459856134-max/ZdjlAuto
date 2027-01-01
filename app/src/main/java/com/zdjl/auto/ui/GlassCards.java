package com.zdjl.auto.ui;

import com.zdjl.auto.R;

import android.content.res.ColorStateList;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.View;

import com.google.android.material.card.MaterialCardView;

/**
 * v2.37.6 液态玻璃卡片底板（按「INTERACTION CRAFT」配方重做）。
 *
 * <p><b>为什么之前一直是白块：</b>旧实现用 72% 不透明白打底
 * （{@code 0xB8FFFFFF}），叠在浅色页面上等于纯白——玻璃看起来就是一块死白方块，
 * 参考视频里管这叫「没有细节 → 只剩个框」。
 *
 * <p><b>本版配方</b>（与视频一致）：
 * <ol>
 *   <li>白色填充只占 <b>10%</b>（视频：{@code rgb(255 255 255 / 10%)}）；</li>
 *   <li><b>饱和增强</b>：背景色透过玻璃后饱和度提升（视频：{@code saturate(170%)}），
 *       这里用 ColorMatrix 提高可透色的饱和度；</li>
 *   <li><b>内上高光</b>（视频：{@code box-shadow: inset 1px 1px #fff8}）；</li>
 *   <li><b>边缘折射</b>：1.5dp 亮边，模拟玻璃边缘弯折光线。</li>
 * </ol>
 *
 * <p>玻璃质感来自「透过玻璃看到的背景」，而不是白色填充。因此页面背景已改成
 * 有彩度、有明暗的渐变（见 {@code bg_glass_page.xml}），卡片仍能透出色相变化。
 */
public final class GlassCards {

    /**
     * 脚本列表 / 脚本市场的卡片面。
     *
     * <p>v2.37.19「再透一点」：{@code 0x12FFFFFF}（7.1%）→
     * {@code 0x0FFFFFFF}（5.9%），相对基准 {@code 0x1A}（10.2%）累计降 42%。
     * 再往下（4% 以下）的背景渐变异色就会直接糊到文字上，
     * 卡片面基本等于没有，只剩高光和亮边在勾轮廓。
     *
     * <p>v2.37.27：基准值移入 {@link GlassTuning}（用户可调）。
     * 下面四个常量只作为「用户从未调过参数时」的兜底——真正的值
     * 一律经 {@link #surfaceAlpha}/{@link #hlAlpha} 等换算取自偏好。
     * 脚本卡片仍比通用面再透一档（×0.6），这个关系不随调节变。
     */
    private static final int SURFACE_SCRIPT = 0x0FFFFFFF;
    /** 通用玻璃面：10% 白（视频配方）。 */
    private static final int SURFACE = 0x1AFFFFFF;
    /** 左上高光：制造方向光。 */
    private static final int HL_START = 0x2EFFFFFF;
    private static final int HL_MID = 0x08FFFFFF;
    /** 边缘折射亮边。 */
    private static final int STROKE = 0x8CFFFFFF;
    /** 下沿阴影，制造厚度感。 */
    private static final int SHADOW_RGB = 0x171C33;

    private GlassCards() {
    }

    // ── v2.37.27 参数换算：滑杆 0～100 → 各层 alpha ──

    /** 玻璃面 alpha。surface 滑杆 0～30 直接当百分比用。 */
    private static int surfaceAlpha(View host, boolean scriptCard) {
        int pct = GlassTuning.surface(host.getContext());
        if (scriptCard) {
            pct = Math.round(pct * 0.6f);   // 脚本卡片保持「再透一档」的层次
        }
        return Math.round(255 * pct / 100f);
    }

    /** 高光层 alpha。滑杆 0～100 → 0～0x66（上限比默认 0x2E 高一倍，留出增强空间）。 */
    private static int hlAlpha(View host) {
        return Math.round(0x66 * GlassTuning.highlight(host.getContext()) / 100f);
    }

    /** 折射亮边 alpha。滑杆 0～100 → 0～0xCC。 */
    private static int edgeAlpha(View host) {
        return Math.round(0xCC * GlassTuning.edge(host.getContext()) / 100f);
    }

    /** 可点击卡片：玻璃底 + 涟漪。 */
    public static void apply(MaterialCardView card) {
        apply(card, true);
    }

    /**
     * 脚本列表 / 脚本市场卡片：在通用配方基础上再透 10%。
     *
     * <p>只有「卡片面」变透，高光、亮边、下沿阴影保持原样——
     * 这三层是玻璃的轮廓光，一起减淡会让卡片彻底失去边界，
     * 从「玻璃」退化成「一团模糊的色块」。
     */
    public static void applyScript(MaterialCardView card) {
        apply(card, true, SURFACE_SCRIPT);
    }

    /**
     * v2.37.146 主页任务卡：按参考图改成白底 + 深色外描边卡片。
     *
     * <p>只改卡片本体：内容、按钮、圆角半径与点击涟漪保持原样。
     * 玻璃/经典/夜间皮肤都保留可用性：浅色为白底深色线，夜间为深底浅色线。
     */
    public static void applyTaskCard(MaterialCardView card) {
        if (card == null) return;
        // 先沿用原皮肤的圆角、点击反馈与夜/日基础设定
        applyScript(card);
        android.content.Context ctx = card.getContext();
        float radius = dp(card, Skin.isClassic(ctx)
                ? 16f : GlassTuning.radiusDp(ctx));
        GradientDrawable bg = taskCardOutline(ctx, radius);

        // 外框由背景 shape 绘制；再叠原来的圆角涟漪，按下有反馈且不会盖住黑线
        card.setCardBackgroundColor(0x00000000);
        card.setCardElevation(0f);
        card.setMaxCardElevation(0f);
        card.setStrokeWidth(0);
        card.setRadius(radius);
        card.setBackground(bg);
        card.setForeground(buildRipple(card, radius));
        card.setClipToOutline(false);
        card.setClipChildren(true);
    }

    /**
     * v2.37.147 共用任务卡外框：主页任务卡与悬浮窗任务列表使用同一套
     * 白底/深色描边（夜间深底浅色描边）与圆角，供普通 View 背景复用。
     */
    public static GradientDrawable taskCardOutline(android.content.Context ctx, float radius) {
        boolean night = (ctx.getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        return taskCardOutline(ctx, radius, night);
    }

    /** 同上，可显式指定明暗（悬浮窗面板文字固定深色，始终用浅色白底描边）。 */
    public static GradientDrawable taskCardOutline(android.content.Context ctx,
                                                   float radius, boolean night) {
        int fill = night ? 0xFF1C1F24 : 0xFFFFFFFF;
        int outline = night ? 0xFFE5E7EB : 0xFF1B1B1F;
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setColor(fill);
        bg.setCornerRadius(radius);
        bg.setStroke(Math.max(1, Math.round(1.6f
                * ctx.getResources().getDisplayMetrics().density)), outline);
        return bg;
    }

    /** 纯展示卡片：只有玻璃底。 */
    public static void applyPlain(MaterialCardView card) {
        apply(card, false);
    }

    private static void apply(MaterialCardView card, boolean clickable) {
        apply(card, clickable, SURFACE);
    }

    private static void apply(MaterialCardView card, boolean clickable, int surface) {
        if (card == null) {
            return;
        }
        // v2.37.21：经典白底皮肤下退回 Material 实心卡片，玻璃四层全关
        if (Skin.isClassic(card.getContext())) {
            applyClassic(card, clickable);
            return;
        }
        // 1. 关掉 CardView 自绘层（白底与阴影都会毁掉玻璃）
        card.setCardBackgroundColor(0x00000000);
        card.setCardElevation(0f);
        card.setMaxCardElevation(0f);
        card.setStrokeWidth(0);
        card.setPreventCornerOverlap(false);
        card.setContentPadding(0, 0, 0, 0);

        // 2. 圆角：以用户调节值为准（默认 20dp 与原布局一致，覆盖无感）
        float r = dp(card, GlassTuning.radiusDp(card.getContext()));
        card.setRadius(r);

        // 3. 一层玻璃底
        card.setBackground(buildGlass(card, r, surface));
        if (clickable) {
            card.setForeground(card.getContext().getDrawable(R.drawable.fg_card_ripple));
        }
        card.setClipToOutline(false);
        card.setClipChildren(true);
    }

    /**
     * 经典白底：还原 v2.36.37 上传版本的 Material 卡片观感。
     *
     * <p>玻璃那套是「CardView 关自绘 + 自绘四层背景」，经典则相反：
     * 重新打开 CardView 自绘层（实心白 + 16dp 圆角 + 1dp 阴影），
     * 背景清空，涟漪换成白色卡片用的那支。
     */
    private static void applyClassic(MaterialCardView card, boolean clickable) {
        card.setBackground(null);
        // R.color.surface 自带夜间值（values-night/colors.xml 里是 #1C1F1C），
        // 所以经典皮肤切夜间时卡片会自动变深，不需要额外判断。
        card.setCardBackgroundColor(card.getContext().getColor(R.color.surface));
        float r = dp(card, 16f);           // 原版 16dp
        card.setRadius(r);
        card.setCardElevation(dp(card, 1f));
        card.setMaxCardElevation(dp(card, 1f));
        card.setStrokeWidth(0);
        card.setPreventCornerOverlap(true);
        card.setContentPadding(0, 0, 0, 0);
        card.setClipToOutline(false);
        card.setClipChildren(true);
        card.setForeground(clickable ? buildRipple(card, r) : null);
    }

    /**
     * 卡片前景涟漪。
     *
     * <p>不复用 {@code fg_card_ripple.xml}：那份 mask 圆角写死 20dp（玻璃卡片的半径），
     * 套到经典 16dp 卡片上，按下时会在四个角露出 4dp 的方块涟漪。
     * 这里按实际半径现建一份，两套皮肤各自正确。
     */
    private static Drawable buildRipple(View host, float radius) {
        GradientDrawable mask = new GradientDrawable();
        mask.setShape(GradientDrawable.RECTANGLE);
        mask.setColor(0xFFFFFFFF);
        mask.setCornerRadius(radius);
        return new RippleDrawable(
                ColorStateList.valueOf(skinColor(host,
                        com.zdjl.auto.R.attr.skinColorCardRipple, 0x1F000000)),
                null, mask);
    }

    /**
     * 从主题里读一个皮肤色板属性，读不到就返回兜底色。
     *
     * <p><b>v2.37.23 血泪教训，别再踩：</b>
     * 不能写 {@code ctx.getColor(R.color.skin_card_ripple)}。
     * 那支 color 的值是 {@code ?attr/skinColorCardRipple}，一个主题引用。
     * {@code Resources.getColor(int)} 只认「字面值或 @color 资源引用」，
     * 碰到主题引用就抛
     * <pre>
     * Resources$NotFoundException:
     *     Resource ID #0x7f050331 type #0x2 is not valid
     * </pre>
     * 而这条路径只在<b>经典皮肤</b>下走到（玻璃皮肤用的是
     * {@code fg_card_ripple.xml}，由 Resources 解析，天然没问题），
     * 于是现象就是：一点「经典白底」，列表里第一张卡片构造 ViewHolder
     * 时立刻崩溃 → 闪退。四层防护（延迟、翻转明暗、收缩动画、
     * 截图失败不重建）全都挡不住，因为崩的根本不是重建流程。
     *
     * <p>正确做法是 {@code resolveAttribute(..., true)} 第二参数传 true，
     * 让 TypedValue 顺着主题引用把真正的颜色值解出来。
     */
    private static int skinColor(View host, int attrRes, int fallback) {
        try {
            android.util.TypedValue tv = new android.util.TypedValue();
            if (host.getContext().getTheme().resolveAttribute(attrRes, tv, true)) {
                if (tv.type >= android.util.TypedValue.TYPE_FIRST_COLOR_INT
                        && tv.type <= android.util.TypedValue.TYPE_LAST_COLOR_INT) {
                    return tv.data;
                }
                if (tv.resourceId != 0) {
                    return host.getResources().getColor(tv.resourceId);
                }
            }
        } catch (Throwable ignore) {
            // 取不到就用兜底色，绝不因为一个涟漪色崩掉整个列表
        }
        return fallback;
    }

    private static Drawable buildGlass(View host, float radius) {
        return buildGlass(host, radius, SURFACE);
    }

    private static Drawable buildGlass(View host, float radius, int surface) {
        // v2.37.27 各层强度从 GlassTuning 换算；surface 参数仅表示
        // 「脚本卡片比通用卡片再透一档」的相对关系
        int surfaceA = surfaceAlpha(host, surface == SURFACE_SCRIPT);
        int hlA = hlAlpha(host);
        int edgeA = edgeAlpha(host);
        // 下沿阴影跟随玻璃面浓度联动（浓度高 → 阴影重一点），不单独暴露
        int shadowA = Math.max(0x08, surfaceA * 3 / 4);

        // ① 玻璃本体：白面 + 饱和增强
        GradientDrawable body = new GradientDrawable();
        body.setShape(GradientDrawable.RECTANGLE);
        body.setColor(android.graphics.Color.argb(surfaceA, 0xFF, 0xFF, 0xFF));
        body.setCornerRadius(radius);
        body.setColorFilter(new ColorMatrixColorFilter(saturation(1.2f)));

        // ② 对角高光（左上亮 → 右下透）
        GradientDrawable highlight = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{android.graphics.Color.argb(hlA, 0xFF, 0xFF, 0xFF),
                        android.graphics.Color.argb(hlA / 4, 0xFF, 0xFF, 0xFF),
                        0x00FFFFFF});
        highlight.setShape(GradientDrawable.RECTANGLE);
        highlight.setCornerRadius(radius);

        // ③ 边缘折射：1.5dp 亮边
        GradientDrawable edge = new GradientDrawable();
        edge.setShape(GradientDrawable.RECTANGLE);
        edge.setColor(0x00000000);
        edge.setCornerRadius(radius);
        edge.setStroke(Math.max(1, Math.round(dp(host, 1.5f))),
                android.graphics.Color.argb(edgeA, 0xFF, 0xFF, 0xFF));

        // ④ 下沿阴影：只在下半部，模拟玻璃厚度
        GradientDrawable shade = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x00FFFFFF,
                        android.graphics.Color.argb(shadowA,
                                (SHADOW_RGB >> 16) & 0xFF,
                                (SHADOW_RGB >> 8) & 0xFF,
                                SHADOW_RGB & 0xFF)});
        shade.setShape(GradientDrawable.RECTANGLE);
        shade.setCornerRadius(radius);

        return new LayerDrawable(new Drawable[]{body, highlight, edge, shade});
    }

    /** 饱和度矩阵：s>1 增强，s<1 降低。 */
    static ColorMatrix saturation(float s) {
        ColorMatrix cm = new ColorMatrix();
        cm.setSaturation(s);
        return cm;
    }

    /** 给普通容器（非 CardView）套一层玻璃底。 */
    public static void applyTo(View view) {
        if (view == null) {
            return;
        }
        view.setBackground(buildGlass(view, dp(view, GlassTuning.radiusDp(view.getContext()))));
    }

    static float dp(View v, float value) {
        return value * v.getResources().getDisplayMetrics().density;
    }
}
