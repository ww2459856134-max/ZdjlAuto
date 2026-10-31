package com.zdjl.auto.ui;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Rect;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.Window;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

/**
 * v2.36.11 长按浮起预览（Context Menu Preview，照官方视频 demo）：
 * 长按列表项 → 背景压暗（API 31+ 附加真模糊）、选中项浮起放大、
 * 菜单弹性展开，无需进入详情页即可执行常用操作。
 * 点击背景空白处收起。
 */
public class ContextMenuPreview {

    /** 菜单项：label 为空表示分隔线；danger 为红色态。 */
    public static class Item {
        public final String label;
        public final boolean danger;
        public final Runnable action;

        public Item(String label, boolean danger, Runnable action) {
            this.label = label;
            this.danger = danger;
            this.action = action;
        }
    }

    private final Activity activity;
    private final ViewGroup decor;
    private final View contentView;
    private FrameLayout overlay;
    private View scrim;
    private ImageView liftCard;

    /**
     * v2.37.16 投影画布四周留白（dp）。
     * 生成位图与布局尺寸两处必须用同一个值，所以提成常量，
     * 免得以后改一处忘另一处 —— 那种错会让卡片整体偏移半个 pad。
     */
    private static final float SHADOW_PAD_DP = 22f;

    private LinearLayout menuCard;
    private final RenderEffect blurEffect;
    private boolean dismissing;

    private ContextMenuPreview(Activity activity, View anchor, List<Item> items) {
        this.activity = activity;
        this.decor = (ViewGroup) activity.getWindow().getDecorView();
        this.contentView = decor.findViewById(android.R.id.content);

        // 背景真模糊（API 31+；低版本仅压暗）
        boolean canBlur = Build.VERSION.SDK_INT >= 31;
        blurEffect = canBlur ? RenderEffect.createBlurEffect(
                20f, 20f, Shader.TileMode.CLAMP) : null;
        if (canBlur) {
            contentView.setRenderEffect(blurEffect);
        }

        overlay = new FrameLayout(activity);
        overlay.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        scrim = new View(activity);
        scrim.setBackgroundColor(0x88000000);
        scrim.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        scrim.setAlpha(0f);
        scrim.setOnClickListener(v -> dismiss());
        // API 31+ 模糊后压暗减淡，层次更接近截图
        scrim.getBackground().mutate().setAlpha(canBlur ? 0x55 : 0x88);
        overlay.addView(scrim);

        // 选中项浮起快照
        // v2.36.15 修复：浮起位置错乱（所有卡片都浮到第一张的位置）——
        // getDrawingRect + offsetDescendantRectToMyCoords 在 RecyclerView
        // 子项上不可靠，改用屏幕绝对坐标相减（不受层级偏移/裁剪影响）
        Rect r = new Rect();
        int[] aLoc = new int[2];
        anchor.getLocationOnScreen(aLoc);
        int[] dLoc = new int[2];
        decor.getLocationOnScreen(dLoc);
        r.offsetTo(aLoc[0] - dLoc[0], aLoc[1] - dLoc[1]);
        r.right = r.left + anchor.getWidth();
        r.bottom = r.top + anchor.getHeight();
        // v2.36.13 修复：长按顶部（部分滚出可视区）的卡片时浮起卡片
        // 被屏幕边缘裁掉——把浮起位置夹取到屏幕安全区内，保证完整可见
        int safeTop = dp(24) + getStatusBarHeight();
        int safeBottom = decor.getHeight() - dp(88);
        if (r.height() > safeBottom - safeTop) {
            // 卡片本身高过安全区（极端情况）：顶到安全区顶部
            r.offsetTo(r.left, safeTop);
        } else if (r.top < safeTop) {
            r.offset(0, safeTop - r.top);
        } else if (r.bottom > safeBottom) {
            r.offset(0, safeBottom - r.bottom);
        }
        Bitmap snap = Bitmap.createBitmap(
                Math.max(1, anchor.getWidth()), Math.max(1, anchor.getHeight()),
                Bitmap.Config.ARGB_8888);
        // v2.37.15 修复「长按浮起的卡片里有色块」。
        // 实测数据：色块比四周亮 16~23 阶，且横跨整宽、上下有硬边界。
        // 换算成叠加关系，正好等于「10% 白被叠了两层」——也就是背景被多画了一次。
        // 三个来源逐个断掉：
        //  ① contentView 上的 RenderEffect（20px 模糊）。离屏图层有边界，
        //    模糊的 CLAMP 采样会在边界处铺一层实心材质，被一起烘进快照。
        //  ② anchor 的前景涟漪。长按时卡片处于 pressed 态，
        //    RippleDrawable 会把涟漪烘进快照，浮起后成了擦不掉的污渍。
        //  ③ 背景 drawable 的 bounds 与 View 尺寸不同步。
        //    背景在 layout 后是延迟 attach 的，长按瞬间可能仍是旧 bounds，
        //    GradientDrawable 于是按旧尺寸画出一块错位的实心矩形。
        final android.graphics.drawable.Drawable bg = anchor.getBackground();
        final android.graphics.Rect bgBounds =
                bg == null ? null : new android.graphics.Rect(bg.getBounds());
        final android.graphics.drawable.Drawable fg = anchor.getForeground();

        boolean hadEffect = false;
        if (Build.VERSION.SDK_INT >= 31 && contentView != null) {
            hadEffect = true;
            contentView.setRenderEffect(null);
        }
        try {
            anchor.setForeground(null);
            // ③ 强制把背景 bounds 对齐到 View 的真实尺寸
            if (bg != null) {
                bg.setBounds(0, 0, anchor.getWidth(), anchor.getHeight());
            }
            anchor.draw(new Canvas(snap));
        } finally {
            if (bg != null && bgBounds != null) {
                bg.setBounds(bgBounds);
            }
            anchor.setForeground(fg);
            if (hadEffect) {
                contentView.setRenderEffect(blurEffect);
            }
        }

        liftCard = new ImageView(activity);
        liftCard.setScaleType(ImageView.ScaleType.FIT_XY);
        // v2.37.16 阴影直接烘进同一张 Bitmap，不再单独建阴影层。
        // 上一版用「右上偏移 5dp 的半透明黑矩形」垫在卡片后面，
        // 但卡片浮起时会缩放 1.06 倍 —— 缩放让卡片向外扩张，
        // 而阴影只是纯平移，两者边缘必然对不齐：
        // 实测阴影比卡片窄 26px、下沿又比卡片长出 15px，看起来就是明显的错位。
        // 现在阴影和卡片画在同一块画布上，共用同一个坐标系与同一条圆角路径，
        // 缩放/位移天然同步，从根本上消除错位。
        liftCard.setImageBitmap(compositeWithShadow(snap, cardRadiusPx(anchor)));
        // 合成后的位图四周各扩了一圈投影空间，布局尺寸与坐标要同步外扩，
        // 否则卡片本体整体偏右下 pad 的距离（视觉上就是"卡片被挤走了"）
        int pad = dp(SHADOW_PAD_DP);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                r.width() + pad * 2, r.height() + pad * 2);
        // v2.36.14 核心修复：之前漏设坐标，浮起卡片永远画在 (0,0)
        // 被屏幕左上角裁掉——这里把卡片实际位置写入 margins
        lp.leftMargin = r.left - pad;
        lp.topMargin = r.top - pad;
        liftCard.setLayoutParams(lp);
        liftCard.setClipToOutline(false);
        liftCard.setElevation(0f);
        liftCard.setScaleX(1f);
        liftCard.setScaleY(1f);
        // v2.36.16 照官方 demo：长按的卡片浮起后向上移动到「第一张卡片
        // 的位置」（顶部聚焦），菜单从聚焦位置下方展开
        int focusTop = safeTop;
        float rawDeltaY = focusTop - r.top;
        // 只向上聚拢；已在顶部则原位浮起（0）
        float liftDeltaY = rawDeltaY < 0 ? rawDeltaY : 0f;
        int cardBottom = r.top + (int) liftDeltaY + r.height();
        overlay.addView(liftCard);

        // 菜单卡片
        menuCard = new LinearLayout(activity);
        menuCard.setOrientation(LinearLayout.VERTICAL);
        // v2.37.14 玻璃化：原来是纯白不透明底板 + 12dp 投影，跟全局玻璃割裂。
        // 换成与卡片同一套配方：半透明白 + 左上高光 + 细亮边 + 底部微阴影。
        // v2.37.21：经典白底皮肤下退回纯白 + 12dp 投影（原版观感）。
        menuCard.setBackground(Skin.isClassic(activity)
                ? buildClassicMenu(dp(12))
                : buildGlassMenu(dp(18)));
        menuCard.setElevation(0f);
        // v2.37.15 与浮起卡片同样的处理：不用 outline 裁切。
        // 背景本身就是圆角 GradientDrawable，再叠一层 View 级裁切没有收益，
        // 反而可能在缩放动画时把文字边缘切出毛边。
        menuCard.setClipToOutline(false);
        menuCard.setAlpha(0f);
        menuCard.setScaleX(0.6f);
        menuCard.setScaleY(0.6f);
        int maxText = 0;
        android.graphics.Paint paint = new android.graphics.Paint();
        paint.setTextSize(sp(16));
        for (Item it : items) {
            if (it.label == null) {
                View line = new View(activity);
                line.setLayoutParams(new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));
                GradientDrawable lg = new GradientDrawable();
                lg.setColor(isNight() ? 0x1AFFFFFF : 0x14000000);
                line.setBackground(lg);
                menuCard.addView(line);
                continue;
            }
            float tw = paint.measureText(it.label);
            maxText = Math.max(maxText, (int) tw);
            TextView tv = new TextView(activity);
            tv.setText(it.label);
            tv.setTextSize(16);
            tv.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            tv.setTextColor(it.danger ? 0xFFD32F2F
                    : (isNight() ? 0xFFE8ECF6 : 0xFF1F2124));
            int hp = dp(20), vp = dp(14);
            tv.setPadding(hp, vp, hp, vp);
            tv.setClickable(true);
            tv.setBackground(circleRipple());
            tv.setOnClickListener(v -> {
                dismiss();
                if (it.action != null) {
                    // 等收起动画起步后再执行，视觉更连贯
                    tv.postDelayed(it.action, 120);
                }
            });
            menuCard.addView(tv);
        }
        FrameLayout.LayoutParams mp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        int menuMin = dp(180);
        mp.width = Math.max(menuMin, maxText + dp(40));
        // 菜单放在浮起卡片下方；底部空间不足则放到上方
        boolean below = cardBottom + dp(80) + menuEstimate(items)
                < decor.getHeight() - dp(24);
        mp.topMargin = below ? cardBottom + dp(10)
                : Math.max(dp(24), r.top - dp(10) - menuEstimate(items));
        // 靠右对齐更接近截图里的菜单位置，但不超出屏幕
        mp.gravity = Gravity.START;
        int left = Math.min(r.left, decor.getWidth() - mp.width - dp(16));
        mp.leftMargin = Math.max(dp(16), left);
        menuCard.setLayoutParams(mp);
        overlay.addView(menuCard);

        decor.addView(overlay, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        // 入场动画：背景淡入 + 卡片浮起聚拢（平滑过渡）+ 菜单弹性展开
        // v2.36.17：位移与缩放由同一条 ValueAnimator 时间轴驱动——
        // 位移用 Decelerate（缓出、无回跳），缩放用轻微 Overshoot（回弹），
        // 两个属性节奏统一，浮起→聚拢一气呵成无割裂感
        scrim.animate().alpha(1f).setDuration(200).start();
        float targetScale = 1.06f;
        final float startDeltaY = liftCard.getTranslationY();
        android.view.animation.DecelerateInterpolator easeOut =
                new android.view.animation.DecelerateInterpolator(1.6f);
        android.view.animation.OvershootInterpolator popIn =
                new android.view.animation.OvershootInterpolator(1.2f);
        android.animation.ValueAnimator lift =
                android.animation.ValueAnimator.ofFloat(0f, 1f);
        lift.setDuration(420);
        lift.setInterpolator(new android.view.animation
                .LinearInterpolator());
        lift.addUpdateListener(anim -> {
            if (liftCard == null || liftCard.getParent() == null) {
                anim.cancel();
                return;
            }
            float f = (Float) anim.getAnimatedValue();
            // 位移：缓出平滑聚拢；缩放：同步轻回弹
            float ty = startDeltaY
                    + (liftDeltaY - startDeltaY) * easeOut.getInterpolation(f);
            liftCard.setTranslationY(ty);
            float s = 1f + (targetScale - 1f) * popIn.getInterpolation(f);
            liftCard.setScaleX(s);
            liftCard.setScaleY(s);
        });
        lift.start();
        // 菜单等卡片聚拢到位后再展开（错峰衔接，节奏更顺）
        menuCard.postDelayed(() -> {
            if (menuCard != null && menuCard.getParent() != null) {
                menuCard.animate().scaleX(1f).scaleY(1f)
                        .setDuration(240).setInterpolator(popIn).start();
                menuCard.animate().alpha(1f).setDuration(140).start();
            }
        }, 220);
        // 菜单锚点定到卡片中心（pivot 需在 layout 后取宽度）
        menuCard.post(() -> {
            if (menuCard != null) {
                menuCard.setPivotX(menuCard.getWidth() / 2f);
                menuCard.setPivotY(0f);
            }
        });
    }

    /**
     * v2.37.21 经典白底皮肤的菜单底板：纯白 + 12dp 圆角 + 12dp 投影，
     * 即玻璃化之前（v2.37.13 及更早）的原版。
     */
    private android.graphics.drawable.Drawable buildClassicMenu(float radius) {
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setColor(0xFFFFFFFF);
        bg.setCornerRadius(radius);
        menuCard.setElevation(dp(12));
        return bg;
    }

    /**
     * v2.37.14 菜单玻璃底：与 GlassCards / Dialogs 同一套配方。
     * 深色模式下换成深色玻璃，保证白字可读。
     */
    private android.graphics.drawable.Drawable buildGlassMenu(float radius) {
        boolean night = isNight();

        // v2.37.14 第二版：第一版用 0xD9F2F7FF（浅）/0xE61E232B（深），实测
        // 合成到白底 / 深底上分别得到 #F2F7FE 与 #1D222A —— 跟背景几乎同色，
        // 看上去就是「一整块纯白 / 纯黑」，玻璃质感完全丢失。原因是背景本身
        // 就接近纯白，降低 alpha 只会让颜色更贴近背景，越降越白。
        // 正确做法是换冷蓝底（主动压低明度拉开与纯白的差距）+ 加强底部压暗，
        // 让面板自身产生「上亮下暗」的纵深，这才是玻璃被看到的关键。
        GradientDrawable body = new GradientDrawable();
        body.setShape(GradientDrawable.RECTANGLE);
        body.setColor(night ? 0x8C2A3140 : 0xB8E4EEFF);
        body.setCornerRadius(radius);

        GradientDrawable highlight = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{night ? 0x2EFFFFFF : 0x8CFFFFFF,
                        night ? 0x0EFFFFFF : 0x1FFFFFFF,
                        0x00FFFFFF});
        highlight.setShape(GradientDrawable.RECTANGLE);
        highlight.setCornerRadius(radius);

        GradientDrawable edge = new GradientDrawable();
        edge.setShape(GradientDrawable.RECTANGLE);
        edge.setColor(0x00000000);
        edge.setCornerRadius(radius);
        edge.setStroke(Math.max(1, dp(1.2f)),
                night ? 0x2EFFFFFF : 0xE6FFFFFF);

        GradientDrawable shade = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x00FFFFFF, night ? 0x4D000000 : 0x2E2B3A67});
        shade.setShape(GradientDrawable.RECTANGLE);
        shade.setCornerRadius(radius);

        return new android.graphics.drawable.LayerDrawable(
                new android.graphics.drawable.Drawable[]{body, highlight, edge, shade});
    }

    /** 入口：展示长按浮起预览。 */
    public static void show(Activity activity, View anchor, List<Item> items) {
        if (activity == null || activity.isFinishing()
                || anchor == null || items == null || items.isEmpty()) {
            return;
        }
        anchor.post(() -> new ContextMenuPreview(activity, anchor, items));
    }

    private int menuEstimate(List<Item> items) {
        return items.size() * dp(48) + dp(12);
    }

    /** v2.36.13 状态栏高度，用于浮起卡片顶部安全区。 */
    private int getStatusBarHeight() {
        int id = activity.getResources().getIdentifier(
                "status_bar_height", "dimen", "android");
        return id > 0 ? activity.getResources()
                .getDimensionPixelSize(id) : dp(24);
    }

    /**
     * v2.37.14 条目点击态：原来用 ?attr/selectableItemBackground，
     * 会给每个条目刷一块方形灰底，在玻璃面上特别突兀。
     * 改成圆角水波纹，mask 与菜单圆角一致。
     */
    private android.graphics.drawable.Drawable circleRipple() {
        android.graphics.drawable.GradientDrawable mask =
                new android.graphics.drawable.GradientDrawable();
        mask.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        mask.setColor(0xFFFFFFFF);
        mask.setCornerRadius(dp(12));
        return new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x2E2B3A67),
                new android.graphics.drawable.ColorDrawable(0x00000000),
                mask);
    }

    /** 收起：反向动画后移除并还原模糊。 */
    public void dismiss() {
        if (dismissing || overlay == null) {
            return;
        }
        dismissing = true;
        scrim.animate().alpha(0f).setDuration(140).start();
        liftCard.animate().scaleX(1f).scaleY(1f).alpha(0.6f)
                .translationY(0f)
                .setDuration(140).start();
        menuCard.animate().alpha(0f).scaleX(0.7f).scaleY(0.7f)
                .setDuration(140)
                .withEndAction(() -> {
                    if (Build.VERSION.SDK_INT >= 31) {
                        contentView.setRenderEffect(null);
                    }
                    if (overlay != null) {
                        decor.removeView(overlay);
                    }
                    overlay = null;
                }).start();
    }

    /** 当前是否深色模式。 */
    private boolean isNight() {
        try {
            return (activity.getResources().getConfiguration().uiMode
                    & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                    == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * v2.37.16 把卡片快照与投影合成到同一张位图。
     *
     * <p>上一版把阴影做成独立的 View 垫在卡片后面，结果两者各自缩放平移，
     * 边缘对不齐（实测阴影比卡片窄 26px）。这里改成画在同一块画布上：
     * 同一坐标系、同一条圆角路径、同一次缩放，物理上不可能错位。
     *
     * <p>阴影做法：先把圆角矩形画成一张模糊位图（Box blur 近似高斯），
     * 再与卡片叠合。不用 elevation，也不建任何离屏渲染层。
     */
    private android.graphics.Bitmap compositeWithShadow(
            android.graphics.Bitmap src, float radius) {
        if (src == null) {
            return null;
        }
        int w = src.getWidth();
        int h = src.getHeight();
        // v2.37.16 参数实测选定：pad 必须大于模糊半径，否则模糊被画布边缘裁掉，
        // 表现就是「上方和左右完全没有阴影，只有下方一条」。
        // 这一组（pad=22dp / blur=14dp / 下移2dp）实测四侧压暗量约 8~12，
        // 紧贴边缘 8px 处约 25，过渡柔和且下方略重，符合光源在上的直觉。
        int pad = dp(SHADOW_PAD_DP);   // 四周留出投影扩散空间
        int blur = dp(14);         // 模糊半径，越大越柔

        // 阴影层：把圆角矩形画在带 pad 的画布上
        android.graphics.Bitmap shadow = android.graphics.Bitmap.createBitmap(
                w + pad * 2, h + pad * 2,
                android.graphics.Bitmap.Config.ARGB_8888);
        Canvas sc = new Canvas(shadow);
        android.graphics.Paint sp = new android.graphics.Paint(
                android.graphics.Paint.ANTI_ALIAS_FLAG);
        sp.setColor(0x40000000);
        android.graphics.RectF srf = new android.graphics.RectF(
                pad, pad, pad + w, pad + h);
        sc.drawRoundRect(srf, radius, radius, sp);

        // 用缩放技巧做低成本高斯近似：缩小 -> 放大
        int sw = Math.max(1, shadow.getWidth() / blur);
        int shh = Math.max(1, shadow.getHeight() / blur);
        android.graphics.Bitmap small = android.graphics.Bitmap.createScaledBitmap(
                shadow, sw, shh, true);
        android.graphics.Bitmap blurred = android.graphics.Bitmap.createScaledBitmap(
                small, shadow.getWidth(), shadow.getHeight(), true);
        shadow.recycle();
        small.recycle();

        // 输出画布：底部居中略偏下铺阴影，再把卡片圆角贴上去
        android.graphics.Bitmap out = android.graphics.Bitmap.createBitmap(
                w + pad * 2, h + pad * 2,
                android.graphics.Bitmap.Config.ARGB_8888);
        Canvas oc = new Canvas(out);
        oc.drawBitmap(blurred, 0, dp(2), null);   // 只轻微下移，重心保持居中
        blurred.recycle();

        android.graphics.Path path = new android.graphics.Path();
        path.addRoundRect(new android.graphics.RectF(pad, pad, pad + w, pad + h),
                radius, radius, android.graphics.Path.Direction.CW);
        oc.save();
        oc.clipPath(path);
        oc.drawBitmap(src, pad, pad, null);
        oc.restore();
        return out;
    }

    /**
     * v2.37.15 取 anchor 的真实圆角（px）。
     * MaterialCardView 有 getRadius()，普通 View 没有圆角概念，回退 20dp。
     */
    private float cardRadiusPx(View anchor) {
        try {
            if (anchor instanceof com.google.android.material.card.MaterialCardView) {
                float r = ((com.google.android.material.card.MaterialCardView) anchor)
                        .getRadius();
                if (r > 0f) {
                    return r;
                }
            }
        } catch (Throwable ignore) {
        }
        return dp(20);
    }

    private int dp(float v) {
        return (int) (v * activity.getResources().getDisplayMetrics().density
                + 0.5f);
    }

    private float sp(float v) {
        return v * activity.getResources().getDisplayMetrics().scaledDensity;
    }
}
