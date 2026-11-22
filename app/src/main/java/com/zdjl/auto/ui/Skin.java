package com.zdjl.auto.ui;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.view.View;

import com.zdjl.auto.R;


/**
 * v2.37.21 界面风格（外观皮肤）：液态玻璃 ⇄ 经典白底。
 *
 * <h3>为什么最后没用资源限定符</h3>
 * 最初设想的方案是「玻璃资源一套、经典资源一套，靠 {@code -classic} 目录分开」。
 * 实测几条路都不通，记录下来免得以后有人再试一遍：
 * <ol>
 *   <li>{@code res/drawable-classic/} —— AGP 资源合并直接报
 *       <i>Invalid resource directory name</i>。classic 不是系统认的限定符；</li>
 *   <li>改 {@code Configuration.uiMode} 自定义位 / 用 {@code -v99} 目录 ——
 *       资源选择按<b>运行设备的 sdk</b> 走，sdk=33 时永远选不到；</li>
 *   <li>两套值写成两个同名 color 文件 —— {@code values/} 下重复定义同名资源，
 *       aapt2 报 <i>Duplicate resources</i>；</li>
 *   <li>{@code ResourcesLoader} + {@code ResourcesProvider.loadFromTable} ——
 *       要求现成的 .arsc，运行时造不出来。</li>
 * </ol>
 *
 * <h3>实际做法：令牌指向主题属性，换皮肤 = 换整套主题值</h3>
 * 玻璃质感全在 drawable 里（{@code bg_glass_page}、{@code orb_blue}、
 * {@code bg_fab_glass} 等十几个），而 drawable 的颜色由
 * {@code Resources} 在解析期读走，没有运行时 setter。唯一能在运行时
 * 改动它们的通道是<b>主题</b>：
 * <pre>
 *   @color/skin_page_a  ==  ?attr/skinColorPageA  →  主题里的值
 * </pre>
 * 于是：
 * <ul>
 *   <li>{@code colors_skin_tokens.xml} 声明 55 个属性 + 55 个同名 color 别名；</li>
 *   <li>{@code Theme.Zdjl}（默认，内联玻璃色板）与 {@code SkinClassic}
 *       （经典白底）各下发一套值，{@code values-night} 另有夜间玻璃色板；</li>
 *   <li>{@link #apply(Activity)} 在 {@code setContentView} 之前，仅当处于
 *       经典皮肤时叠一层 {@code SkinClassic}。玻璃是默认值，不做任何事。
 *       资源 id 不变、drawable 不变、调用点零改动。</li>
 * </ul>
 *
 * <h3>为什么布局里必须写 {@code ?attr/} 而不是 {@code @color/skin_*}</h3>
 * {@code @color/skin_panel_body} 的值本身是 {@code ?attr/skinColorPanelBody}，
 * 这是两级间接。走 {@code obtainStyledAttributes} 的路径（如
 * {@code app:titleTextColor}）能正常展开，但 {@code android:background}
 * 在 inflate 时会直接取资源，两级间接不展开，抛
 * {@code UnsupportedOperationException: Failed to resolve attribute}。
 * 所以布局里一律直接写 {@code ?attr/skinColorXxx}；drawable 里仍可写
 * {@code @color/skin_*}，那条路径没问题。
 *
 * <h3>v2.37.23：前两版「切经典闪退」的真正死因</h3>
 * v2.37.21 / v2.37.22 都在加固重建流程（推迟重建、翻转明暗、换收缩动画、
 * 截图失败就不重建），结果照崩不误。原因很简单：<b>崩的根本不是重建</b>。
 *
 * <p>{@code GlassCards.applyClassic()} 里写过
 * {@code ctx.getColor(R.color.skin_card_ripple)}。那支 color 的值是
 * {@code ?attr/skinColorCardRipple}——一个主题引用。而
 * {@code Resources.getColor(int)} 只接受「字面值」或「@color 资源引用」，
 * 碰到主题引用直接抛：
 * <pre>
 * Resources$NotFoundException:
 *     Resource ID #0x7f050331 type #0x2 is not valid
 * </pre>
 * 这条代码只在经典皮肤下走到（玻璃皮肤用 {@code fg_card_ripple.xml}，
 * 由 Resources 自己解析，天然安全）。于是用户一点「经典白底」，偏好刚写进去
 * （{@code .apply()} 是异步落盘的，可能先于崩溃完成），列表里第一张卡片
 * 构造 ViewHolder 时立刻抛异常 → 进程被杀 → 回桌面。下次冷启动时偏好已是
 * 经典，于是直接以经典皮肤启动，也就"恢复正常"了——这解释了现象里那股
 * 「重开就好了」的诡异劲儿。
 *
 * <p><b>规矩</b>：{@code @color/skin_*} 只能被这几条通道读取——
 * <ul>
 *   <li>drawable / color selector 里引用（Resources 解析时展开）；</li>
 *   <li>布局里写 {@code ?attr/skinColorXxx}；</li>
 *   <li>代码里 {@code theme.resolveAttribute(R.attr.skinColorXxx, tv, true)}，
 *       第二个参数必须传 {@code true} 才会顺着主题引用解到底。</li>
 * </ul>
 * 绝不要 {@code getColor} / {@code getColorStateList} 直接吃这些令牌。
 * 这条规矩由 {@code SkinTokenGuardTest} 静态扫描守着。
 */
public final class Skin {

    /** 玻璃：当前默认外观。 */
    public static final int GLASS = 0;
    /** 经典：项目 v2.36.37 上传时的白底 Material3 外观。 */
    public static final int CLASSIC = 1;
    /** v2.37.31 TouchTool 深蓝：对齐 mr-bogey/TouchTool 的深色实心卡片风格。 */
    public static final int TOUCHTOOL = 2;

    private static final String PREFS = "theme";
    private static final String KEY_SKIN = "skin";

    /**
     * 经典皮肤对应的主题。
     *
     * <p>只有经典需要叠——玻璃就是 {@code Theme.Zdjl} 的默认值。
     * {@code SkinGlass} 仍然保留在资源里：{@code values-night} 用它承载
     * 夜间色板，且未来若要「预览某套皮肤」可以直接引。
     */
    private static final int THEME_CLASSIC = R.style.SkinClassic;
    /** v2.37.31 TouchTool 深蓝对应的主题 overlay。 */
    private static final int THEME_TOUCHTOOL = R.style.SkinTouchTool;

    private Skin() {
    }

    // ────────────────────────────────────────────── 偏好读写

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static int current(Context c) {
        return c == null ? GLASS : prefs(c).getInt(KEY_SKIN, GLASS);
    }

    public static boolean isClassic(Context c) {
        return c != null && current(c) == CLASSIC;
    }

    public static String name(Context c) {
        switch (current(c)) {
            case CLASSIC:
                return "经典白底";
            case TOUCHTOOL:
                return "TouchTool 深蓝";
            default:
                return "液态玻璃";
        }
    }

    /**
     * v2.37.31 该皮肤是否还保留「液态玻璃特效」类增值功能
     * （玻璃参数调节、自定义背景照片）。实心卡片的深蓝皮肤与白底经典
     * 一样不配套，应隐藏对应设置行。
     */
    public static boolean hasGlassEffects(Context c) {
        return c != null && current(c) == GLASS;
    }

    /** 只写偏好，不触发重建。 */
    public static void set(Context c, int skin) {
        prefs(c).edit().putInt(KEY_SKIN, skin).apply();
    }

    // ────────────────────────────────────────────── 应用与切换

    /**
     * 把当前皮肤套到 Activity 上。<b>必须在 setContentView 之前调用。</b>
     *
     * <p>玻璃是默认主题，不需要额外动作；只有经典需要换主题。
     * 换失败就保持玻璃外观——少一个开关的效力，总比崩了强。
     */
    public static void apply(Activity activity) {
        if (activity == null) {
            return;
        }
        // 换皮肤靠「把明暗翻到相反一侧」触发重建，重建完成后必须在这里把
        // 明暗设回用户真正选的值，否则界面会停在翻转后的错误配色上。
        // 值与当前一致时 AppCompat 不会重复重建，所以每次 onCreate 调都安全。
        ThemeReveal.restoreNightMode(activity);
        if (isClassic(activity)) {
            overlay(activity, THEME_CLASSIC);
        } else if (current(activity) == TOUCHTOOL) {
            overlay(activity, THEME_TOUCHTOOL);
        }
    }

    /** 叠加一层皮肤主题值；失败保持默认外观（装饰性功能不阻断启动）。 */
    private static void overlay(Activity activity, int styleRes) {
        try {
            // 用 applyStyle 叠加而不是 setTheme 整体替换：
            // setTheme 会把 Activity 当前主题（含 Theme.Zdjl 的品牌色与
            // DynamicColors 的 overlay）整个丢掉，MD3 组件随即取不到
            // colorPrimary / colorSurface，inflate 直接抛
            // 「Failed to resolve attribute」。applyStyle 只在现有主题上
            // 再叠一层属性，继承链保持完整。
            activity.getTheme().applyStyle(styleRes, true);
        } catch (Throwable ignore) {
            // 装饰性功能，失败不影响启动
        }
    }

    /**
     * 切换外观并从 anchor 位置播放圆形扩散动画。
     *
     * <p>重建复用 {@link ThemeReveal} 的机制：先截当前界面快照，再触发
     * Activity 重建，新界面里 {@code ThemeReveal.consumePending()} 接着播完动画。
     */
    public static void switchTo(Activity activity, int skin, View anchor) {
        if (activity == null) {
            return;
        }
        int from = current(activity);
        if (from == skin) {
            return;
        }
        // 在弹窗回调里直接触发重建，真机上会和弹窗的退出动画撞车，
        // 所以推迟 120ms 等弹窗收完。
        //
        // 注意：这段延迟与截图防护是 v2.37.22 加的，当时误以为闪退发生在
        // 重建流程里。v2.37.23 查明真凶是 GlassCards 的 getColor 读主题引用
        // （见类注释），这两处防护并没有修掉那个 bug，但都保留了——
        // 它们各自解决的是真实存在的观感问题（弹窗动画撞车、快照糊掉）。
        // 截图也放在延迟里：此刻弹窗已经消失，抓到的才是干净的界面。
        set(activity, skin);
        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(
                () -> {
                    if (activity.isFinishing() || activity.isDestroyed()) {
                        return;
                    }
                    // 截图失败（界面尺寸异常 / 已进入销毁）就不要重建了：
                    // 重建后没有快照可播，界面会硬闪一下，体验更差
                    if (ThemeReveal.prepareReveal(activity, anchor)) {
                        ThemeReveal.recreateForSkin(activity);
                    }
                }, 120);
    }

    public static void toggle(Activity activity, View anchor) {
        switchTo(activity, isClassic(activity) ? GLASS : CLASSIC, anchor);
    }
}
