package com.zdjl.auto.ui;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewAnimationUtils;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.ImageView;

import androidx.appcompat.app.AppCompatDelegate;

/**
 * v2.36.19 深色模式开关 + 圆形扩散换肤动画：
 * 切换时截取当前界面快照 → 切换夜间模式（Activity 重建）→ 重建后续播动画。
 *
 * <p>方向语义（v2.36.22 起）：
 * <ul>
 *   <li><b>切到深色＝黑色扩散</b>：新主题快照盖在旧快照之上，从开关位置
 *       圆形<b>生长</b>（半径 0→全屏）；</li>
 *   <li><b>切回浅色＝白色收回（原路收回）</b>：深色快照盖在新界面之上，
 *       从开关位置圆形<b>收缩</b>（全屏→0）。</li>
 * </ul>
 *
 * <p>v2.36.27：按用户要求回退到 v2.36.24 行为——动画在 Activity 窗口内
 * 播放（移除 v2.36.25/26 的独立悬浮窗方案）。
 */
public final class ThemeReveal {

    private static final String PREFS = "theme";
    private static final String KEY_DARK = "dark";
    private static final long DURATION = 900;

    /** 待播放的旧主题快照（Activity 重建后由新实例消费）。 */
    private static Bitmap pendingBitmap;
    private static int pendingCx;
    private static int pendingCy;
    private static boolean pending;
    /** 本次切换方向：true=切到深色（扩散），false=切回浅色（收回）。 */
    private static boolean pendingToDark;

    private ThemeReveal() {
    }

    /** 当前是否深色模式。 */
    public static boolean isDark(Context ctx) {
        return prefs(ctx).getBoolean(KEY_DARK, false);
    }

    /** 皮肤名字（"skin"），只影响重建，不影响视觉。v2.37.21 由 {@link Skin} 使用。 */
    public static final String PREF_SKIN = "skin";

    /**
     * 换皮肤后触发 Activity 重建。
     *
     * <p>Android 没有「重建全部界面」的公开 API，工程里现成可用的只有
     * {@link AppCompatDelegate#setDefaultNightMode(int)}——它会把已启动的
     * Activity 全部重建一遍。
     *
     * <p><b>v2.37.24 起改为「先对齐、再重建」</b>：
     * <ol>
     *   <li>先把夜间模式设成用户真正的选择（{@link #isDark}）。若此刻值本来就
     *       对，这一步不触发任何重建；</li>
     *   <li>再翻转一次明暗，触发重建；
     *       新 Activity 起来后 {@link #restoreNightMode} 把值设回真正选择。</li>
     * </ol>
     * 旧版本是「直接翻转」（第 1 步不做），于是在「偏好已是深色、界面却是
     * 浅色」这种状态下会先翻转成更深、再翻回来，形成两次重建。
     * 实测录屏里标签页从「我的」跳到「我的脚本」又跳回「我的」，就是这个。
     *
     * <p>先对齐的好处是消除这个中间态：不管进来时状态多乱，第 2 步的翻转
     * 方向都是确定的，且新界面上的 {@code restoreNightMode} 一定能让值回到
     * 用户选择。
     */
    public static void recreateForSkin(Activity activity) {
        if (activity == null) {
            return;
        }
        activity.getWindow().setWindowAnimations(0);
        // 第 1 步：把明暗对齐到用户真正的选择。
        // 不一致时 AppCompat 自己就会重建一次；下面第 2 步翻转就成了第二次，
        // 所以这里只对齐、不指望它触发重建——真正负责触发的是第 2 步。
        restoreNightMode(activity);
        // 第 2 步：翻转，必定触发重建。
        boolean nowDark =
                (activity.getResources().getConfiguration().uiMode
                        & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                        == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        AppCompatDelegate.setDefaultNightMode(nowDark
                ? AppCompatDelegate.MODE_NIGHT_NO
                : AppCompatDelegate.MODE_NIGHT_YES);
    }

    /**
     * 重建完成后把明暗模式设回用户选择的值。
     *
     * <p>由新 Activity 在 {@code onCreate} 里调（{@link #consumePending} 之前）。
     * 与当前值相同时 AppCompat 什么都不做，所以不会引发二次重建。
     */
    public static void restoreNightMode(Context ctx) {
        if (ctx == null) {
            return;
        }
        // 先比对：界面现在的明暗与偏好一致就什么都不做。
        // 不做这个判断，每次 onCreate 都会调一次 setDefaultNightMode——
        // 值没变 AppCompat 确实不重建，但没必要每次都走一遍反射与缓存清理。
        boolean wantDark = isDark(ctx);
        boolean nowDark = (ctx.getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        if (wantDark == nowDark) {
            return;
        }
        AppCompatDelegate.setDefaultNightMode(wantDark
                ? AppCompatDelegate.MODE_NIGHT_YES
                : AppCompatDelegate.MODE_NIGHT_NO);
    }

    /** App 启动时恢复上次选择的夜间模式（在 setContentView 之前调用）。 */
    public static void applySavedNightMode(Context ctx) {
        AppCompatDelegate.setDefaultNightMode(isDark(ctx)
                ? AppCompatDelegate.MODE_NIGHT_YES
                : AppCompatDelegate.MODE_NIGHT_NO);
    }

    /**
     * 只为「播放扩散动画」做准备：截当前界面快照、记下扩散中心。
     * 不写偏好、不切夜间模式——由调用方自己触发重建（v2.37.21 换皮肤用）。
     */
    public static boolean prepareReveal(Activity activity, View anchor) {
        if (activity == null || anchor == null) {
            return false;
        }
        View decor = activity.getWindow().getDecorView();
        if (decor.getWidth() <= 0 || decor.getHeight() <= 0) {
            return false;
        }
        try {
            Bitmap b = Bitmap.createBitmap(decor.getWidth(),
                    decor.getHeight(), Bitmap.Config.ARGB_8888);
            decor.draw(new Canvas(b));
            int[] loc = new int[2];
            anchor.getLocationOnScreen(loc);
            pendingBitmap = b;
            pendingCx = loc[0] + anchor.getWidth() / 2;
            pendingCy = loc[1] + anchor.getHeight() / 2;
            // 换皮肤走「旧快照收缩」路径，不走颜色扩散那条。
            //
            // 扩散路径（pendingToDark=true）会在 OnPreDrawListener 里再截一张
            // 新界面快照，两张 bitmap + 两个 ImageView 交织，且第一张是在重建前
            // 用 decor.draw() 抓的——真机上 TextureView / RenderEffect 的内容
            // 抓不全，叠出来的垫底层是半透明的，表现为「新界面只剩半张卡片」。
            //
            // 收缩路径只有一张快照、一个 ImageView，不依赖二次截图，任何机型都稳。
            // 换皮肤是「同色系换装」，收缩比扩散更贴合语义，观感也更好。
            pendingToDark = false;
            pending = true;
            return true;
        } catch (Throwable ignored) {
            pending = false;
            return false;
        }
    }

    /** 切换深色模式并从 anchor（开关）位置播放圆形扩散动画。 */
    public static void toggle(Activity activity, View anchor) {
        if (activity == null) {
            return;
        }
        boolean toDark = !isDark(activity);

        // 1. 截取旧主题界面快照（含状态栏区域）
        View decor = activity.getWindow().getDecorView();
        if (decor.getWidth() > 0 && decor.getHeight() > 0) {
            try {
                Bitmap b = Bitmap.createBitmap(decor.getWidth(),
                        decor.getHeight(), Bitmap.Config.ARGB_8888);
                decor.draw(new Canvas(b));
                int[] loc = new int[2];
                anchor.getLocationOnScreen(loc);
                pendingBitmap = b;
                pendingCx = loc[0] + anchor.getWidth() / 2;
                pendingCy = loc[1] + anchor.getHeight() / 2;
                pendingToDark = toDark;
                pending = true;
            } catch (Throwable ignored) {
                pending = false;
            }
        }

        // 2. 写偏好并切换夜间模式（触发 Activity 重建，动画由新实例续播）
        // 禁用窗口过渡动画，让圆形 reveal 成为唯一过渡（v2.36.20）
        activity.getWindow().setWindowAnimations(0);
        prefs(activity).edit().putBoolean(KEY_DARK, toDark).apply();
        AppCompatDelegate.setDefaultNightMode(toDark
                ? AppCompatDelegate.MODE_NIGHT_YES
                : AppCompatDelegate.MODE_NIGHT_NO);
    }

    /**
     * Activity 重建后调用（onCreate / setContentView 之后）：按切换方向续播
     * 圆形动画——切深色＝新主题圆形生长（扩散），切浅色＝旧主题圆形收缩（收回）。
     */
    public static void consumePending(final Activity activity) {
        if (!pending || activity.isFinishing()) {
            return;
        }
        pending = false;
        final Bitmap oldBm = pendingBitmap;
        pendingBitmap = null;
        if (oldBm == null || oldBm.isRecycled()) {
            return;
        }
        final ViewGroup decor =
                (ViewGroup) activity.getWindow().getDecorView();
        if (decor.getWidth() <= 0 || decor.getHeight() <= 0) {
            return;
        }
        // 新窗口禁用进入动画，确保圆形 reveal 是唯一过渡（v2.36.20）
        activity.getWindow().setWindowAnimations(0);
        activity.overridePendingTransition(0, 0);
        // v2.36.28 修复「切换瞬间全黑」：间隙帧显示的是新窗口的
        // windowBackground（深色主题下近全黑）——把旧主题快照设为新窗口
        // 背景并拉伸铺满，间隙帧显示的就是旧界面；动画结束后还原主题背景
        try {
            final android.graphics.drawable.BitmapDrawable gap = new android.graphics.drawable.BitmapDrawable(
                    activity.getResources(), oldBm);
            gap.setGravity(android.view.Gravity.FILL);
            activity.getWindow().setBackgroundDrawable(gap);
        } catch (Throwable ignored) {
            // 设置失败不影响动画主流程
        }
        // v2.36.29 修复圆心偏移：toggle 时记录的是屏幕绝对坐标（含状态栏），
        // 而 Activity 窗口坐标不含状态栏——减去 decor 在屏幕上的偏移换算
        int[] dLoc = new int[2];
        decor.getLocationOnScreen(dLoc);
        final int cx = Math.max(0, Math.min(pendingCx - dLoc[0],
                decor.getWidth()));
        final int cy = Math.max(0, Math.min(pendingCy - dLoc[1],
                decor.getHeight()));
        final int maxR = (int) (Math.hypot(
                Math.max(cx, decor.getWidth() - cx),
                Math.max(cy, decor.getHeight() - cy)) + 1);
        final FrameLayout.LayoutParams full = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT);

        if (pendingToDark) {
            // ── 切深色（v2.36.37）：真正的黑色扩散（v2.36.24 观感）──
            // 浅色旧快照垫底盖住真实深色内容；等新深色界面完成首次
            // 布局后截取它作为 over 层，createCircularReveal 从开关
            // 位置圆形生长（RenderThread 动画，本机型实测可渲染）。
            // 截取失败则回退为旧快照收缩方案。
            final ImageView under = new ImageView(activity);
            under.setImageBitmap(oldBm);
            under.setScaleType(ImageView.ScaleType.FIT_XY);
            decor.addView(under, full);
            final ViewTreeObserver vto = decor.getViewTreeObserver();
            vto.addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
                @Override
                public boolean onPreDraw() {
                    decor.getViewTreeObserver()
                            .removeOnPreDrawListener(this);
                    Bitmap darkBm = null;
                    try {
                        // 临时隐藏垫底浅色层，截到的才是深色新界面
                        under.setVisibility(View.GONE);
                        darkBm = Bitmap.createBitmap(decor.getWidth(),
                                decor.getHeight(),
                                Bitmap.Config.ARGB_8888);
                        decor.draw(new Canvas(darkBm));
                    } catch (Throwable t) {
                        darkBm = null;
                    } finally {
                        under.setVisibility(View.VISIBLE);
                    }
                    if (darkBm == null) {
                        // 兜底：旧快照收缩（视觉近似黑色扩散）
                        if (under.getParent() == decor) {
                            decor.removeView(under);
                        }
                        fallbackShrink(activity, decor, oldBm,
                                cx, cy, maxR, full);
                        return true;
                    }
                    final Bitmap darkBm2 = darkBm;
                    final ImageView over = new ImageView(activity);
                    over.setImageBitmap(darkBm);
                    over.setScaleType(ImageView.ScaleType.FIT_XY);
                    decor.addView(over, full);
                    Animator reveal = ViewAnimationUtils
                            .createCircularReveal(over, cx, cy, 0, maxR);
                    reveal.setDuration(DURATION);
                    reveal.addListener(new AnimatorListenerAdapter() {
                        @Override
                        public void onAnimationEnd(Animator animation) {
                            restoreWindowBackground(activity);
                            if (over.getParent() == decor) {
                                decor.removeView(over);
                            }
                            if (under.getParent() == decor) {
                                decor.removeView(under);
                            }
                            oldBm.recycle();
                            darkBm2.recycle();
                        }
                    });
                    reveal.start();
                    return true;
                }
            });
        } else {
            // ── 白色收回（原路收回）：深色快照盖在新界面上，圆形收缩 ──
            fallbackShrink(activity, decor, oldBm, cx, cy, maxR, full);
        }
    }

    /** 旧快照盖顶、圆形收缩到开关位置（也作为扩散方案的兜底）。 */
    private static void fallbackShrink(final Activity activity,
            final ViewGroup decor, final Bitmap bm,
            int cx, int cy, int maxR, FrameLayout.LayoutParams full) {
        final ImageView old = new ImageView(activity);
        old.setImageBitmap(bm);
        old.setScaleType(ImageView.ScaleType.FIT_XY);
        decor.addView(old, full);
        Animator reveal = ViewAnimationUtils.createCircularReveal(
                old, cx, cy, maxR, 0);
        reveal.setDuration(DURATION);
        reveal.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                restoreWindowBackground(activity);
                if (old.getParent() == decor) {
                    decor.removeView(old);
                }
                bm.recycle();
            }
        });
        reveal.start();
    }

    /** 动画结束后把窗口背景还原为主题默认（v2.36.28）。 */
    private static void restoreWindowBackground(Activity activity) {
        // v2.37.25：自定义背景不走主题（运行时注不进去），动画把窗口背景
        // 还原成主题渐变后，再调一次 bind 把照片补回根布局与窗口。
        try {
            if (CustomBackground.isEnabled(activity) && CustomBackground.available(activity)) {
                CustomBackground.rebind(activity);
                return;
            }
        } catch (Throwable ignored) {
        }
        try {
            android.util.TypedValue tv = new android.util.TypedValue();
            if (activity.getTheme().resolveAttribute(
                    android.R.attr.windowBackground, tv, true)) {
                android.graphics.drawable.Drawable d = activity
                        .getTheme().getDrawable(tv.resourceId);
                activity.getWindow().setBackgroundDrawable(d);
            } else {
                activity.getWindow().setBackgroundDrawable(null);
            }
        } catch (Throwable ignored) {
        }
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

}
