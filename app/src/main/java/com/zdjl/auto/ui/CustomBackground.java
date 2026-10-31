package com.zdjl.auto.ui;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import android.net.Uri;
import android.util.TypedValue;
import android.view.View;
import android.widget.ImageView;

import com.zdjl.auto.R;

import java.io.Closeable;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * v2.37.25 液态玻璃「自定义背景」：把相册里的一张图铺成页面底色。
 *
 * <h3>为什么不是把 ImageView 塞到根布局底下</h3>
 * 玻璃质感来自「半透明白卡片叠在有颜色的底上」。原来的底是
 * {@code bg_glass_page}——对角渐变 + 顶部压深 + 底部高光，三层一起才让
 * 玻璃卡片有层次。直接换一张照片会丢掉顶部压深，状态栏下的玻璃标题栏
 * 就糊在照片里；深色照片上深色标题文字更会直接看不见。
 *
 * <p>所以这里给照片补两层（沿用 {@code bg_glass_page} 的配方）：
 * <ol>
 *   <li>照片本身，centerCrop 铺满；</li>
 *   <li><b>顶部压深</b>：顶部 42% 高度叠一层竖向淡出的暗色，保证状态栏与
 *       标题栏区始终有对比。强度按照片平均亮度自动取；</li>
 *   <li><b>底部高光</b>：轻微白色上浮，维持「下半区偏亮」的层次。</li>
 * </ol>
 * 另外整片会做一次明暗校正（{@link #tone}）：太亮的压一档免得白玻璃卡片
 * 和背景糊在一起，太暗的提一档免得玻璃封死在黑里只剩描边。
 *
 * <h3>落在哪一层</h3>
 * 一个 {@link Backdrop}（照片 + 压深 + 高光，全在 draw）。
 * <p>装法有两套，{@link #apply} 一次都做上：
 * <ol>
 *   <li><b>根布局背景</b>（主路径）：{@code activity_main} 根布局原本写的就是
 *       {@code ?android:attr/windowBackground}，主题里那份 {@code bg_glass_page}
 *       换成 {@link ShapedBackdrop} 后，inflate 出来就是照片背景；</li>
 *   <li><b>窗口背景</b>：让 {@link ThemeReveal} 换肤动画收尾时
 *       {@code restoreWindowBackground} 从主题重取的仍是照片，不会在动画
 *       结束那一刻变回渐变。</li>
 * </ol>
 */
public final class CustomBackground {

    private static final String PREFS = "theme";
    private static final String KEY_TONE = "bg_image_tone";

    /** 存成文件而不是记相册 URI：相册的图会被删、被移走，URI 授权也会失效。 */
    private static final String FILE_NAME = "custom_bg.png";
    /** 缩略图：给设置页那 34dp 的小预览用，省得为小图解码 2048 的大图。 */
    private static final String THUMB_NAME = "custom_bg_thumb.png";
    private static final int THUMB_EDGE = 160;
    /** 目标最长边。1080p 屏铺满约 2400px，再大只是白占内存。 */
    private static final int MAX_EDGE = 2048;

    public static final int TONE_AUTO = 0;
    public static final int TONE_LIGHT = 1;
    public static final int TONE_DARK = 2;
    public static final int TONE_NONE = 3;

    /** 顶部压深的色调：带一点冷调，与玻璃色板同一色系。 */
    private static final int TOP_RGB = 0x10141C;

    /**
     * 缓存的背景 drawable。
     *
     * <p>为什么要缓存：{@link #apply} 在 {@code onCreate} 里跑，同一帧内
     * 根布局 inflate 与窗口背景要各取一次；没有缓存就是每重建一次 Activity
     * 解码一次 2048 的大图。
     *
     * <p>只缓存一份、只由 UI 线程访问：同一时刻只有一个 Activity 在前台，
     * 重建时新实例覆盖同一份缓存，内存里始终只有一张背景图。
     */
    private static Drawable sCached;
    private static String sCachedKey;
    /** bind 时被换成照片的那个 View（弱引用，不阻止 View 被 GC）。 */
    private static java.lang.ref.WeakReference<View> sBoundView;

    private CustomBackground() {
    }

    // ────────────────────────────────────────────── 偏好读写

    private static android.content.SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static File bgFile(Context c) {
        return new File(c.getApplicationContext().getFilesDir(), FILE_NAME);
    }

    private static File thumbFile(Context c) {
        return new File(c.getApplicationContext().getFilesDir(), THUMB_NAME);
    }

    /** 当前是否设了自定义背景（文件真实存在才算）。 */
    public static boolean isEnabled(Context c) {
        return c != null && bgFile(c).exists();
    }

    public static int tone(Context c) {
        return c == null ? TONE_AUTO : prefs(c).getInt(KEY_TONE, TONE_AUTO);
    }

    /**
     * 只在「液态玻璃」下生效。
     *
     * <p>经典白底是纯 Material 白卡，铺照片会把白卡片边缘全吃掉，也不再是
     * 「经典白底」了。所以经典皮肤下这一整行直接隐藏。
     */
    public static boolean available(Context c) {
        return c != null && !Skin.isClassic(c);
    }

    // ────────────────────────────────────────────── 选图与保存

    /**
     * 打开系统相册。用 {@code ACTION_OPEN_DOCUMENT} 而不是 {@code ACTION_PICK}：
     * 前者不需要读存储权限，也不用担心各家图片选择器的差异。
     */
    public static void pick(androidx.fragment.app.Fragment fragment, int requestCode) {
        if (fragment == null || !fragment.isAdded() || fragment.isDetached()) {
            return;
        }
        try {
            android.content.Intent it = new android.content.Intent(
                    android.content.Intent.ACTION_OPEN_DOCUMENT);
            it.addCategory(android.content.Intent.CATEGORY_OPENABLE);
            it.setType("image/*");
            fragment.startActivityForResult(it, requestCode);
        } catch (Throwable t) {
            toast(fragment.requireContext(), "无法打开相册");
        }
    }

    /**
     * 处理选图结果：解码 → 按最长边降采样 → 无损 PNG 落盘 → 生成缩略图。
     *
     * <p><b>为什么是 PNG 不是 JPEG</b>：JPEG 有损，会把渐变压出色带和 8×8 块；
     * 背景是整屏大面积、天天盯着看的地方，色带特别显眼。代价是体积大一些
     * （2048px 照片约 2～4MB），但只留一份，换图时旧的立刻删。
     * 透明通道保留下来也有用：半透明 PNG 会自然透出底下的渐变。
     *
     * @return 成功返回 true（背景已替换，调用方负责刷新界面）
     */
    public static boolean saveFromUri(Context context, Uri uri) {
        if (context == null || uri == null) {
            return false;
        }
        Context app = context.getApplicationContext();
        InputStream in = null;
        File tmp = new File(app.getFilesDir(), FILE_NAME + ".tmp");
        try {
            android.content.ContentResolver cr = app.getContentResolver();

            android.graphics.BitmapFactory.Options bounds =
                    new android.graphics.BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            in = cr.openInputStream(uri);
            android.graphics.BitmapFactory.decodeStream(in, null, bounds);
            closeQuietly(in);
            in = null;
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                toast(app, "这张图片读不出来");
                return false;
            }

            android.graphics.BitmapFactory.Options opt =
                    new android.graphics.BitmapFactory.Options();
            opt.inSampleSize = 1;
            opt.inPreferredConfig = Bitmap.Config.ARGB_8888;
            while (Math.max(bounds.outWidth / opt.inSampleSize,
                    bounds.outHeight / opt.inSampleSize) > MAX_EDGE) {
                opt.inSampleSize *= 2;
            }
            in = cr.openInputStream(uri);
            Bitmap bmp = android.graphics.BitmapFactory.decodeStream(in, null, opt);
            closeQuietly(in);
            in = null;
            if (bmp == null) {
                toast(app, "这张图片读不出来");
                return false;
            }

            // 先写临时文件再改名：压缩中途被杀进程，不会留下半张图的坏文件
            OutputStream out = new FileOutputStream(tmp);
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out);
            out.flush();
            closeQuietly(out);

            File dst = bgFile(app);
            //noinspection ResultOfMethodCallIgnored
            dst.delete();
            if (!tmp.renameTo(dst)) {
                toast(app, "保存背景失败");
                return false;
            }
            writeThumb(app, bmp);
            bmp.recycle();
            invalidateCache();
            prefs(app).edit().putInt(KEY_TONE, TONE_AUTO).apply();
            return true;
        } catch (Throwable t) {
            toast(app, "图片读取失败");
            return false;
        } finally {
            closeQuietly(in);
            if (tmp.exists()) {
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
            }
        }
    }

    /** 缩略图写失败不影响主流程：列表里那格只是不显示预览。 */
    private static void writeThumb(Context app, Bitmap src) {
        try {
            int w = src.getWidth();
            int h = src.getHeight();
            float s = THUMB_EDGE / (float) Math.max(w, h);
            Bitmap small = Bitmap.createScaledBitmap(src,
                    Math.max(1, Math.round(w * s)), Math.max(1, Math.round(h * s)), true);
            FileOutputStream fo = new FileOutputStream(thumbFile(app));
            small.compress(Bitmap.CompressFormat.PNG, 100, fo);
            fo.flush();
            closeQuietly(fo);
            if (small != src) {
                small.recycle();
            }
        } catch (Throwable ignored) {
        }
    }

    /** 恢复默认渐变背景。 */
    public static void clear(Context c) {
        if (c == null) {
            return;
        }
        Context app = c.getApplicationContext();
        //noinspection ResultOfMethodCallIgnored
        bgFile(app).delete();
        //noinspection ResultOfMethodCallIgnored
        thumbFile(app).delete();
        invalidateCache();
        prefs(app).edit().remove(KEY_TONE).apply();
    }

    public static void setTone(Context c, int t) {
        if (c == null) {
            return;
        }
        prefs(c).edit().putInt(KEY_TONE, t).apply();
        invalidateCache();
    }

    public static String toneName(int t) {
        switch (t) {
            case TONE_LIGHT:
                return "更亮";
            case TONE_DARK:
                return "更暗";
            case TONE_NONE:
                return "原图";
            default:
                return "自动";
        }
    }

    private static void invalidateCache() {
        sCached = null;
        sCachedKey = null;
    }

    // ────────────────────────────────────────────── 套到界面上

    /**
     * 把背景套到 Activity。<b>在 setContentView 之前调用。</b>
     *
     * <p>这里只写<b>窗口层</b>：{@code ThemeReveal} 换肤动画收尾时会从主题重取
     * windowBackground，所以 {@link #obtain} 的缓存同时扮演"主题里那一份"的
     * 角色——动画结束后 {@code restoreWindowBackground} 取到的是渐变，
     * 还有 {@link #rebind} 在动画结束时把照片补回窗口与根布局。
     */
    public static void apply(Activity activity) {
        Drawable bg = prepare(activity);
        if (bg == null) {
            return;
        }
        try {
            activity.getWindow().setBackgroundDrawable(bg);
        } catch (Throwable ignored) {
            // 装饰性功能：失败就退回默认渐变，不影响启动
        }
    }

    /** 只取背景 drawable，不碰任何 View（布局 inflate 之前调）。 */
    static Drawable prepare(Activity activity) {
        if (activity == null || activity.isFinishing()) {
            return null;
        }
        if (!available(activity) || !isEnabled(activity)) {
            return null;
        }
        return obtain(activity);
    }

    /**
     * 把照片挂到界面上：根布局背景 + 窗口背景。
     *
     * <p><b>必须在 setContentView 之后调用。</b>做两件事：
     * <ol>
     *   <li>根布局：找到第一个铺满整屏、且背景是 {@code bg_glass_page} 的那层
     *       （就是 {@code activity_main} 的根节点），换成照片。
     *       判定方式见 {@link #isFullBleedGradient}；</li>
     *   <li>窗口层：让照片作为兜底，避免根布局被替换失败时整屏变白。</li>
     * </ol>
     */
    public static void bind(Activity activity, View root) {
        Drawable bg = prepare(activity);
        if (bg == null) {
            return;
        }
        try {
            View target = findFullBleedGradient(root);
            if (target != null) {
                target.setBackground(bg);
                // 记住换的是哪个 View：applyLive(false) 还原时根布局已经是照片，
                // findFullBleedGradient 找不到渐变层，必须靠这个引用找回去
                sBoundView = new java.lang.ref.WeakReference<>(target);
            }
            activity.getWindow().setBackgroundDrawable(bg);
        } catch (Throwable ignored) {
        }
    }

    /** 换肤动画结束后重新挂一次（动画把窗口背景还原成渐变的那一下）。 */
    public static void rebind(Activity activity) {
        if (activity == null || activity.isFinishing()) {
            return;
        }
        View decor = activity.getWindow().getDecorView();
        View root = decor instanceof android.view.ViewGroup
                ? ((android.view.ViewGroup) decor).getChildAt(0) : null;
        if (root != null) {
            bind(activity, root);
        }
    }

    /**
     * 从 root 往下找第一层「铺满 + 背景是玻璃渐变」的 View。
     *
     * <p>限定条件是为了不误伤：Fragment 里也有 {@code @drawable/bg_glass_page}
     * 样的引用（未来可能加），但只有根节点同时满足"铺满整屏"和"玻璃渐变"。
     * 找不到返回 null，调用方就退回只改窗口背景。
     */
    private static View findFullBleedGradient(View root) {
        if (root == null) {
            return null;
        }
        if (isFullBleedGradient(root)) {
            return root;
        }
        if (root instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) root;
            for (int i = 0; i < g.getChildCount(); i++) {
                View hit = findFullBleedGradient(g.getChildAt(i));
                if (hit != null) {
                    return hit;
                }
            }
        }
        return null;
    }

    /** 背景是否"就是那份玻璃渐变"：按图层数量与首层渐变判定，不依赖资源 id 比较。 */
    private static boolean isFullBleedGradient(View v) {
        android.view.ViewGroup.LayoutParams lp = v.getLayoutParams();
        if (lp == null
                || !(lp.width == android.view.ViewGroup.LayoutParams.MATCH_PARENT
                || lp.width == -1)
                || !(lp.height == android.view.ViewGroup.LayoutParams.MATCH_PARENT
                || lp.height == -1)) {
            return false;
        }
        Drawable d = v.getBackground();
        // bg_glass_page 是 3 层 layer-list；照片本身就是单个 Backdrop
        return d instanceof LayerDrawable && ((LayerDrawable) d).getNumberOfLayers() == 3;
    }

    /**
     * 立即刷新当前界面（设置弹窗里选完图 / 移除背景时调用，不必重启界面）。
     *
     * @param enabled 传 false 表示用户刚清掉背景，需要还原成渐变
     */
    public static void applyLive(Activity activity, boolean enabled) {
        if (activity == null || activity.isFinishing()) {
            return;
        }
        try {
            if (enabled && isEnabled(activity) && available(activity)) {
                rebind(activity);
                return;
            }
            // 还原：窗口背景回到主题（渐变），根布局背景补回 bg_glass_page
            TypedValue tv = new TypedValue();
            Drawable d = null;
            if (activity.getTheme().resolveAttribute(
                    android.R.attr.windowBackground, tv, true) && tv.resourceId != 0) {
                d = activity.getResources().getDrawable(tv.resourceId);
            }
            activity.getWindow().setBackgroundDrawable(d);
            // 优先用 bind 时记住的 View；Activity 重建后引用已失效，退回搜索
            View target = sBoundView != null ? sBoundView.get() : null;
            if (target != null && target.getParent() == null) {
                target = null;   // 已脱离视图树（旧 Activity 的残骸）
            }
            if (target == null) {
                View decor = activity.getWindow().getDecorView();
                View root = decor instanceof android.view.ViewGroup
                        ? ((android.view.ViewGroup) decor).getChildAt(0) : null;
                target = findFullBleedGradient(root);
            }
            if (target != null) {
                target.setBackgroundResource(R.drawable.bg_glass_page);
            }
            sBoundView = null;
        } catch (Throwable ignored) {
        }
    }

    /** 取（必要时构建）背景 drawable；缓存命中时不重复解码。 */
    private static Drawable obtain(Context context) {
        File f = bgFile(context);
        if (!f.exists()) {
            return null;
        }
        final String key = f.getAbsolutePath() + ":" + f.lastModified() + ":" + tone(context);
        if (sCached != null && key.equals(sCachedKey)) {
            return sCached;
        }
        Bitmap bmp = decode(f);
        if (bmp == null) {
            return null;
        }
        sCached = new Backdrop(context.getApplicationContext(), bmp,
                averageLuma(bmp), tone(context));
        sCachedKey = key;
        return sCached;
    }

    private static Bitmap decode(File f) {
        android.graphics.BitmapFactory.Options opt =
                new android.graphics.BitmapFactory.Options();
        opt.inPreferredConfig = Bitmap.Config.ARGB_8888;
        return android.graphics.BitmapFactory.decodeFile(f.getAbsolutePath(), opt);
    }

    /** 每隔若干像素采样求平均亮度（0～255），用来决定压暗还是提亮。 */
    private static int averageLuma(Bitmap bmp) {
        int w = bmp.getWidth();
        int h = bmp.getHeight();
        if (w <= 0 || h <= 0) {
            return 128;
        }
        int stepX = Math.max(1, w / 32);
        int stepY = Math.max(1, h / 32);
        long sum = 0;
        int n = 0;
        for (int y = 0; y < h; y += stepY) {
            for (int x = 0; x < w; x += stepX) {
                int p = bmp.getPixel(x, y);
                // 感知亮度（Rec.601）：纯算术平均会让红/蓝照片显得比实际亮
                sum += (299 * ((p >> 16) & 0xFF)
                        + 587 * ((p >> 8) & 0xFF)
                        + 114 * (p & 0xFF)) / 1000;
                n++;
            }
        }
        return n == 0 ? 128 : (int) (sum / n);
    }

    // ────────────────────────────────────────────── 预览

    /**
     * 设置弹窗顶部的预览：用整屏那份同样的 drawable 缩进框里，所见即所得
     * （连顶部压深、明暗校正都一致）。
     */
    public static void applyPreview(ImageView iv, Context context) {
        if (iv == null) {
            return;
        }
        Drawable d = isEnabled(context) ? obtain(context) : null;
        if (d == null) {
            iv.setImageDrawable(null);
            iv.setVisibility(View.GONE);
            return;
        }
        iv.setImageDrawable(d);
        iv.setVisibility(View.VISIBLE);
    }

    /** 行内 34dp 小缩略图：直接读缩略图文件，不解码大图。 */
    public static void applyThumb(ImageView iv, Context context) {
        if (iv == null) {
            return;
        }
        File t = thumbFile(context);
        if (!isEnabled(context) || !t.exists()) {
            iv.setImageDrawable(null);
            iv.setVisibility(View.GONE);
            return;
        }
        Bitmap bmp = decode(t);
        if (bmp == null) {
            iv.setVisibility(View.GONE);
            return;
        }
        iv.setImageDrawable(new BitmapDrawable(context.getResources(), bmp));
        iv.setVisibility(View.VISIBLE);
    }

    // ────────────────────────────────────────────── 背景层实现

    /**
     * 背景层：照片（centerCrop）+ 明暗校正 + 顶部压深 + 底部高光。
     * 一个 drawable 画完，避免多层 View 的可见性维护。
     */
    static final class Backdrop extends Drawable {

        private final Bitmap mPhoto;
        private final Paint mPhotoPaint = new Paint(
                Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
        private final Paint mTopPaint = new Paint(Paint.DITHER_FLAG);
        private final Paint mGlowPaint = new Paint(Paint.DITHER_FLAG);
        private final Rect mRect = new Rect();
        private final float mTopStrength;

        Backdrop(Context ctx, Bitmap photo, int luma, int toneMode) {
            mPhoto = photo;
            mPhotoPaint.setColorFilter(new ColorMatrixColorFilter(toneMatrix(luma, toneMode)));

            // 顶部压深强度：亮照片压深（0x5A），暗照片轻压（0x2C）。
            // 目的只有一个——保证状态栏与玻璃标题栏上的深色文字可读。
            int topAlpha = luma > 170 ? 0x5A : (luma > 110 ? 0x42 : 0x2C);
            mTopStrength = topAlpha / 255f;

            // 底部高光：从下往上 白→透明，保留「下半区偏亮」的层次
            mGlowPaint.setShader(new LinearGradient(0f, 1f, 0f, 0f,
                    new int[]{0x2EFFFFFF, 0x0FFFFFFF, 0x00FFFFFF},
                    new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
        }

        /** 明暗校正矩阵：自动档按平均亮度决定压/提，指定档直接照做。 */
        private static ColorMatrix toneMatrix(int luma, int mode) {
            float scale = 1f;
            float shift = 0f;
            if (mode == TONE_LIGHT) {
                scale = 1.10f;
                shift = 12f;
            } else if (mode == TONE_DARK) {
                scale = 0.72f;
                shift = -8f;
            } else if (mode == TONE_AUTO) {
                if (luma > 190) {           // 很亮（雪景/天空）：压深一档
                    scale = 0.80f;
                    shift = -6f;
                } else if (luma > 160) {    // 偏亮：轻压
                    scale = 0.90f;
                    shift = -3f;
                } else if (luma < 70) {     // 很暗（夜景）：提一档，别把玻璃封死
                    scale = 1.15f;
                    shift = 10f;
                }
            }
            ColorMatrix cm = new ColorMatrix();
            if (luma > 190) {
                // 高亮照片容易惨白，稍微加一点饱和找回层次
                cm.setSaturation(1.06f);
            }
            // 缩放在前、平移在后：矩阵作用在 [0,255] 区间
            cm.postConcat(new ColorMatrix(new float[]{
                    scale, 0, 0, 0, shift,
                    0, scale, 0, 0, shift,
                    0, 0, scale, 0, shift,
                    0, 0, 0, 1, 0
            }));
            return cm;
        }

        @Override
        public void draw(Canvas canvas) {
            mRect.set(getBounds());
            if (mRect.isEmpty() || mPhoto.isRecycled()) {
                return;
            }
            // 1. 照片：每次按控件尺寸重算 centerCrop，转屏后也不会拉伸变形
            drawCenterCrop(canvas);

            // 2. 顶部压深：竖向淡出，不留硬边
            float topH = mRect.height() * 0.42f;
            mTopPaint.setShader(new LinearGradient(
                    mRect.left, mRect.top, mRect.left, mRect.top + topH,
                    new int[]{withAlpha(mTopStrength), 0x00000000},
                    new float[]{0f, 1f}, Shader.TileMode.CLAMP));
            canvas.drawRect(mRect.left, mRect.top, mRect.right, mRect.top + topH, mTopPaint);
            mTopPaint.setShader(null);

            // 3. 底部高光：shader 用 0～1 归一坐标，这里映射到下方 35%
            canvas.save();
            canvas.translate(mRect.left, mRect.bottom - mRect.height() * 0.35f);
            canvas.scale(mRect.width(), mRect.height() * 0.35f);
            canvas.drawRect(0f, 0f, 1f, 1f, mGlowPaint);
            canvas.restore();
        }

        private void drawCenterCrop(Canvas canvas) {
            int bw = mPhoto.getWidth();
            int bh = mPhoto.getHeight();
            if (bw <= 0 || bh <= 0) {
                return;
            }
            float s = Math.max(mRect.width() / (float) bw, mRect.height() / (float) bh);
            canvas.save();
            canvas.translate(
                    mRect.left + (mRect.width() - bw * s) / 2f,
                    mRect.top + (mRect.height() - bh * s) / 2f);
            canvas.scale(s, s);
            canvas.drawBitmap(mPhoto, 0f, 0f, mPhotoPaint);
            canvas.restore();
        }

        private static int withAlpha(float strength) {
            int a = Math.max(0, Math.min(255, Math.round(255 * strength)));
            return (a << 24) | TOP_RGB;
        }

        @Override
        public void setAlpha(int alpha) {
            // 背景不参与整体透明度调节
        }

        @Override
        public void setColorFilter(ColorFilter cf) {
        }

        @Override
        public int getOpacity() {
            return PixelFormat.OPAQUE;
        }
    }

    // ────────────────────────────────────────────── 小工具

    private static void closeQuietly(Closeable c) {
        if (c != null) {
            try {
                c.close();
            } catch (Exception ignored) {
            }
        }
    }

    static void toast(Context c, String msg) {
        try {
            android.widget.Toast.makeText(c, msg, android.widget.Toast.LENGTH_SHORT).show();
        } catch (Throwable ignored) {
        }
    }
}
