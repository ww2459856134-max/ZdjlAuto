package com.zdjl.auto.service;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Movie;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.util.List;

/**
 * v2.37.105 悬浮球统一样式渲染视图，样式与绘制参数照搬 XGesture：
 * - default：FloatBallDefaultVisual 玻璃球（径向渐变 + 高光 + 白描边）
 * - animated_plane / animated_pulse / animated_orbit：
 *   FloatBallBuiltinAnimRenderer 逐行移植（纸飞机摇摆 / 呼吸光圈脉冲 / 星轨公转）
 * - custom_image / slideshow / gif：圆形裁剪位图，GIF 用 Movie 逐帧
 * 透明度统一按 floatBallOpacity 作用；广播 invalidate 自驱动 ~20fps。
 */
public class FloatBallStyleView extends View {

    public static final String STYLE_DEFAULT = "default";
    public static final String STYLE_PLANE = "animated_plane";
    public static final String STYLE_PULSE = "animated_pulse";
    public static final String STYLE_ORBIT = "animated_orbit";
    public static final String STYLE_CUSTOM_IMAGE = "custom_image";
    public static final String STYLE_SLIDESHOW = "slideshow";
    public static final String STYLE_GIF = "gif";

    private static final float BODY_SCALE = 0.72f;

    private String style = STYLE_DEFAULT;
    private int baseColor = 0xFF505D9B;
    private float opacity = 1f;
    private long animStartMs;

    /** 拖动中暂停动画（对齐 XGesture setPaused）。 */
    private boolean paused;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    // -------- 内置动画（FloatBallBuiltinAnimRenderer 移植） --------
    private static final Path PLANE_PATH = new Path();
    private static final Path PLANE_SHADOW = new Path();
    static {
        PLANE_PATH.moveTo(24f, 8f);
        PLANE_PATH.lineTo(38f, 24f);
        PLANE_PATH.lineTo(28f, 24f);
        PLANE_PATH.lineTo(32f, 38f);
        PLANE_PATH.lineTo(24f, 30f);
        PLANE_PATH.lineTo(16f, 38f);
        PLANE_PATH.lineTo(20f, 24f);
        PLANE_PATH.lineTo(10f, 24f);
        PLANE_PATH.close();
        PLANE_SHADOW.moveTo(24f, 30f);
        PLANE_SHADOW.lineTo(32f, 38f);
        PLANE_SHADOW.lineTo(28f, 24f);
        PLANE_SHADOW.close();
    }

    // -------- 图片样式 --------
    private Bitmap customBitmap;
    private List<Bitmap> slideshowBitmaps;
    private int slideshowIndex;
    private long slideshowLastSwitch;
    private Movie movie;
    private long movieStart;

    public FloatBallStyleView(Context context) {
        super(context);
    }

    /** LayoutInflater 从 XML 实例化自定义 View 必须走这个构造器。 */
    public FloatBallStyleView(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public void setBallColor(int color) {
        if (color != baseColor) {
            baseColor = color;
            invalidate();
        }
    }

    public void setOrbOpacity(float value) {
        float v = Math.max(0f, Math.min(1f, value));
        if (v != opacity) {
            opacity = v;
            invalidate();
        }
    }

    /** 切换样式；media 样式需随后调对应的资源方法。 */
    public void setStyle(String s) {
        if (s == null) {
            s = STYLE_DEFAULT;
        }
        if (!s.equals(style)) {
            style = s;
            animStartMs = android.os.SystemClock.uptimeMillis();
            movieStart = 0;
            slideshowLastSwitch = 0;
            invalidate();
        }
    }

    public String getStyle() {
        return style;
    }

    public void setPaused(boolean p) {
        if (paused != p) {
            paused = p;
            if (!paused) {
                invalidate();
            }
        }
    }

    /** 自定义图片（圆形裁剪）。 */
    public void setCustomImage(Bitmap b) {
        customBitmap = b;
        invalidate();
    }

    /** 幻灯片图组。 */
    public void setSlideshow(List<Bitmap> list) {
        slideshowBitmaps = list;
        slideshowIndex = 0;
        invalidate();
    }

    /** GIF（从文件解码）。 */
    public void setGif(File f) {
        movie = null;
        if (f != null && f.exists()) {
            try (InputStream is = new FileInputStream(f)) {
                movie = Movie.decodeStream(is);
                movieStart = 0;
            } catch (Throwable t) {
                movie = null;
            }
        }
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        float cx = w / 2f;
        float cy = h / 2f;
        float radius = Math.min(w, h) / 2f * BODY_SCALE;
        long now = android.os.SystemClock.uptimeMillis();

        switch (style) {
            case STYLE_PLANE:
            case STYLE_PULSE:
            case STYLE_ORBIT:
                if (!paused) {
                    postInvalidateOnAnimation();
                }
                drawBuiltinAnim(canvas, w, now - animStartMs);
                return;
            case STYLE_CUSTOM_IMAGE:
                drawCircleBitmap(canvas, customBitmap, cx, cy, radius);
                return;
            case STYLE_SLIDESHOW:
                if (slideshowBitmaps != null && !slideshowBitmaps.isEmpty()) {
                    if (now - slideshowLastSwitch > 2500
                            || slideshowLastSwitch == 0) {
                        slideshowLastSwitch = now;
                        slideshowIndex = (slideshowIndex + 1)
                                % slideshowBitmaps.size();
                    }
                    drawCircleBitmap(canvas,
                            slideshowBitmaps.get(slideshowIndex), cx, cy, radius);
                    postInvalidateOnAnimation();
                }
                return;
            case STYLE_GIF:
                if (movie != null) {
                    if (movieStart == 0) {
                        movieStart = now;
                    }
                    int dur = movie.duration();
                    if (dur <= 0) {
                        dur = 1000;
                    }
                    int rel = (int) ((now - movieStart) % dur);
                    movie.setTime(rel);
                    movie.draw(canvas, cx - movie.width() / 2f,
                            cy - movie.height() / 2f);
                    postInvalidateOnAnimation();
                }
                return;
            default:
                drawDefaultOrb(canvas, cx, cy, radius, now);
        }
    }

    // ---------------- default：FloatBallDefaultVisual 移植 ----------------

    private void drawDefaultOrb(Canvas canvas, float cx, float cy,
            float radius, long now) {
        if (radius <= 0) {
            return;
        }
        int inner = shade(baseColor, opacity, 0.42f, 0f);
        int mid = shade(baseColor, opacity, 0.08f, 0f);
        int outer = shade(baseColor, opacity, 0f, 0.32f);

        paint.setShader(new RadialGradient(
                cx - radius * 0.28f, cy - radius * 0.32f, radius * 1.05f,
                new int[]{inner, mid, outer},
                new float[]{0f, 0.55f, 1f},
                Shader.TileMode.CLAMP));
        paint.setStyle(Paint.Style.FILL);
        canvas.drawCircle(cx, cy, radius, paint);
        paint.setShader(null);

        paint.setColor(withAlpha(Color.WHITE, opacity * 0.38f));
        canvas.drawCircle(cx - radius * 0.28f, cy - radius * 0.34f,
                radius * 0.22f, paint);

        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(radius * 0.04f);
        paint.setColor(withAlpha(Color.WHITE, opacity * 0.28f));
        canvas.drawCircle(cx, cy, radius * 0.98f, paint);
    }

    // ---------------- 内置动画：FloatBallBuiltinAnimRenderer 移植 ----------------

    private void drawBuiltinAnim(Canvas canvas, float sizePx, long timeMs) {
        if (style.equals(STYLE_PLANE)) {
            drawPlane(canvas, sizePx, timeMs);
        } else if (style.equals(STYLE_PULSE)) {
            drawPulse(canvas, sizePx, timeMs);
        } else {
            drawOrbit(canvas, sizePx, timeMs);
        }
    }

    private void drawPlane(Canvas canvas, float sizePx, long timeMs) {
        float cx = sizePx / 2f;
        float cy = sizePx / 2f;
        float scale = sizePx / 48f * 0.88f;
        float wobble = (float) Math.sin(timeMs / 700.0) * 18f;
        float bob = (float) Math.sin(timeMs / 900.0) * sizePx * 0.02f;

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(withAlpha(0xFFFFFFFF, opacity));
        paint.setShader(null);
        paint.setStrokeWidth(0);

        canvas.save();
        canvas.translate(cx, cy + bob);
        canvas.scale(scale, scale);
        canvas.rotate(wobble);
        canvas.translate(-24f, -24f);
        canvas.drawPath(PLANE_PATH, paint);
        paint.setColor(withAlpha(0x331A237E, opacity));
        canvas.drawPath(PLANE_SHADOW, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStrokeWidth(1.6f * scale);
        paint.setColor(withAlpha(0xFF1A237E, opacity));
        canvas.drawPath(PLANE_PATH, paint);
        paint.setStrokeJoin(Paint.Join.MITER);
        canvas.restore();
    }

    private void drawPulse(Canvas canvas, float sizePx, long timeMs) {
        float cx = sizePx / 2f;
        float cy = sizePx / 2f;
        float base = sizePx * 0.18f;
        float pulse = 0.88f + 0.12f * (float) Math.sin(timeMs / 800.0);
        paint.setShader(null);

        paint.setStyle(Paint.Style.FILL);
        paint.setStrokeWidth(0);
        paint.setColor(withAlpha(0xFF1565C0, opacity));
        canvas.drawCircle(cx, cy, base, paint);

        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(sizePx * 0.055f);
        paint.setColor(withAlpha(0xFF42A5F5, opacity * 0.85f));
        canvas.drawCircle(cx, cy, sizePx * 0.34f * pulse, paint);
    }

    private void drawOrbit(Canvas canvas, float sizePx, long timeMs) {
        float cx = sizePx / 2f;
        float cy = sizePx / 2f;
        float orbitR = sizePx * 0.30f;
        double angleDeg = (timeMs / 12.0) % 360.0;
        float dotX = cx + orbitR * (float) Math.cos(Math.toRadians(angleDeg));
        float dotY = cy + orbitR * (float) Math.sin(Math.toRadians(angleDeg));
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setStrokeWidth(0);

        paint.setColor(withAlpha(0xFF1565C0, opacity * 0.55f));
        canvas.drawCircle(cx, cy, sizePx * 0.07f, paint);

        paint.setColor(withAlpha(0xFFFFA726, opacity));
        canvas.drawCircle(dotX, dotY, sizePx * 0.09f, paint);
    }

    // ---------------- 图片绘制 ----------------

    private void drawCircleBitmap(Canvas canvas, Bitmap src,
            float cx, float cy, float radius) {
        if (src == null || src.isRecycled()) {
            // 无图时退回玻璃球
            drawDefaultOrb(canvas, cx, cy, radius,
                    android.os.SystemClock.uptimeMillis());
            return;
        }
        canvas.save();
        Path clip = new Path();
        clip.addCircle(cx, cy, radius, Path.Direction.CW);
        canvas.clipPath(clip);
        // CENTER_CROP 等效：按比例缩放到覆盖圆形外接方
        float scale = Math.max(radius * 2f / src.getWidth(),
                radius * 2f / src.getHeight());
        Matrix m = new Matrix();
        m.setScale(scale, scale);
        m.postTranslate(cx - src.getWidth() * scale / 2f,
                cy - src.getHeight() * scale / 2f);
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setStrokeWidth(0);
        paint.setColorFilter(null);
        canvas.drawBitmap(src, m, paint);
        canvas.restore();
    }

    /** XGesture shadeArgb：lighten 向白靠、darken 向黑压，透明度 = opacity。 */
    private static int shade(int rgb, float opacity, float lighten, float darken) {
        int r = (rgb >> 16) & 0xFF;
        int g = (rgb >> 8) & 0xFF;
        int b = rgb & 0xFF;
        if (lighten > 0f) {
            r = Math.round(r + (255 - r) * lighten);
            g = Math.round(g + (255 - g) * lighten);
            b = Math.round(b + (255 - b) * lighten);
        }
        if (darken > 0f) {
            r = Math.round(r * (1f - darken));
            g = Math.round(g * (1f - darken));
            b = Math.round(b * (1f - darken));
        }
        return withAlpha((r << 16) | (g << 8) | b, opacity);
    }

    private static int withAlpha(int rgb, float a) {
        int alpha = Math.round(Math.max(0f, Math.min(1f, a)) * 255f);
        return (Math.max(0, Math.min(255, alpha)) << 24) | (rgb & 0x00FFFFFF);
    }
}
