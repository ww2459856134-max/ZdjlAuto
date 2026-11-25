package com.zdjl.auto.service;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.view.View;

/**
 * v2.37.100 玻璃质感圆球，逐行移植 XGesture FloatBallDefaultVisual.draw()：
 * 圆体占窗口 72%（BODY_SCALE），径向渐变中心偏左上（内亮 42% → 外暗 32%），
 * 左上高光小圆 + 白色细描边，底色跟随主题动态取色 colorPrimary。
 */
public class FloatOrbView extends View {

    /** 球体直径 / 窗口边长（XGesture 常量）。 */
    private static final float BODY_SCALE = 0.72f;

    private int baseColor = 0xFF505D9B;
    private float opacity = 1f;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    public FloatOrbView(Context context) {
        super(context);
    }

    /** LayoutInflater 从 XML 实例化自定义 View 必须走这个构造器。 */
    public FloatOrbView(Context context, android.util.AttributeSet attrs) {
        super(context, attrs);
    }

    public void setBallColor(int color) {
        if (color != baseColor) {
            baseColor = color;
            invalidate();
        }
    }

    public void setOrbOpacity(float value) {
        float v = Math.max(0.3f, Math.min(1f, value));
        if (v != opacity) {
            opacity = v;
            invalidate();
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float cx = getWidth() / 2f;
        float cy = getHeight() / 2f;
        float radius = Math.min(getWidth(), getHeight()) / 2f * BODY_SCALE;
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

        // 左上高光
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(withAlpha(Color.WHITE, opacity * 0.38f));
        canvas.drawCircle(cx - radius * 0.28f, cy - radius * 0.34f,
                radius * 0.22f, paint);

        // 白色细描边
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(radius * 0.04f);
        paint.setColor(withAlpha(Color.WHITE, opacity * 0.28f));
        canvas.drawCircle(cx, cy, radius * 0.98f, paint);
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
