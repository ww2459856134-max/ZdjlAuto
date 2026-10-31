package com.zdjl.auto.ui;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.util.TypedValue;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;

import androidx.appcompat.app.AlertDialog;

import com.zdjl.auto.R;


/**
 * v2.37.11 全局液态玻璃对话框。
 *
 * <p>本项目所有弹窗都由 {@code AlertDialog.Builder} 生成。与其逐个改 40 多处调用点，
 * 这里只做一件事：给弹窗构造函数的 Context 套一层带玻璃主题的包装。
 * 弹窗显示后由 {@link GlassDialogStyle} 把不透明底板换成半透明玻璃，
 * 业务代码的链式写法一个字都不用动。
 */
public final class Dialogs {

    private Dialogs() {
    }

    private static final float RADIUS_DP = 24f;

    /** 从任意 Context 里扒出 Activity，找不到返回 null。 */
    public static Activity findActivity(Context ctx) {
        Context c = ctx;
        while (c instanceof ContextWrapper) {
            if (c instanceof Activity) {
                return (Activity) c;
            }
            c = ((ContextWrapper) c).getBaseContext();
        }
        return null;
    }

    /** window token 失效时 isShowing 可能抛异常。 */
    public static boolean safeShowing(AlertDialog d) {
        if (d == null) {
            return false;
        }
        try {
            return d.isShowing();
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * show 之后把不透明底板换成玻璃。由窗口回调统一触发，业务代码不需要关心。
     */
    static void polish(AlertDialog dialog) {
        if (dialog == null) {
            return;
        }
        // v2.37.21：经典白底皮肤下弹窗保持 Material 原样（白底 + 28dp 圆角 + 自绘阴影）
        if (Skin.isClassic(dialog.getContext())) {
            return;
        }
        try {
            Window w = dialog.getWindow();
            if (w == null) {
                return;
            }
            w.setBackgroundDrawable(new ColorDrawable(0x00000000));
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.dimAmount = 0.30f;
            w.setAttributes(lp);

            View decor = w.getDecorView();
            if (decor != null) {
                decor.setBackground(new ColorDrawable(0x00000000));
            }
            View content = w.findViewById(android.R.id.content);
            if (content != null) {
                content.setBackground(buildGlass(content));
                int ph = dp(content, 22f);
                content.setPadding(ph, dp(content, 18f), ph, dp(content, 10f));
            }
            glassList(dialog);
            tintText(dialog, w);
        } catch (Throwable ignore) {
            // 不同 ROM 的 Window 结构有差异，取不到就保持原样，不影响功能
        }
    }

    /** 列表型弹窗：条目背景、分隔线、内边距全换透明，否则会刷出白色方块。 */
    static void glassList(AlertDialog dialog) {
        try {
            android.widget.ListView list = dialog.getListView();
            if (list != null) {
                list.setBackground(new ColorDrawable(0x00000000));
                list.setDivider(null);
                list.setDividerHeight(0);
                list.setSelector(new ColorDrawable(0x00000000));
                list.setPadding(0, dp(list, 2f), 0, dp(list, 2f));
            }
        } catch (Throwable ignore) {
            // ignore
        }
    }

    /** 标题深色、正文次要色，让玻璃面上的层次清楚。 */
    private static void tintText(AlertDialog dialog, Window w) {
        Context c = dialog.getContext();
        int primary = color(c, R.color.text_primary, 0xFF1F2124);
        int secondary = color(c, R.color.text_secondary, 0xFF565C64);
        setTextStyle(w, android.R.id.title, primary, 18f, true);
        setTextStyle(w, android.R.id.message, secondary, 14f, false);
        try {
            int id = c.getResources().getIdentifier(
                    "m3_alert_dialog_title", "id", c.getPackageName());
            if (id != 0) {
                View t = w.findViewById(id);
                if (t instanceof android.widget.TextView) {
                    ((android.widget.TextView) t).setTextColor(primary);
                }
            }
        } catch (Throwable ignore) {
            // ignore
        }
    }

    private static void setTextStyle(Window w, int id, int color, float sp, boolean bold) {
        try {
            View v = w.findViewById(id);
            if (v instanceof android.widget.TextView) {
                android.widget.TextView tv = (android.widget.TextView) v;
                tv.setTextColor(color);
                tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
                if (bold) {
                    tv.setTypeface(null, android.graphics.Typeface.BOLD);
                }
            }
        } catch (Throwable ignore) {
            // ignore
        }
    }

    private static int color(Context c, int resId, int fallback) {
        try {
            return androidx.core.content.ContextCompat.getColor(c, resId);
        } catch (Throwable t) {
            return fallback;
        }
    }

    /** 与卡片同一套玻璃配方：半透明白 + 左上高光 + 细亮边 + 底部微阴影。 */
    private static Drawable buildGlass(View host) {
        final float r = dp(host, RADIUS_DP);
        final boolean night = isNight(host.getContext());

        GradientDrawable body = new GradientDrawable();
        body.setShape(GradientDrawable.RECTANGLE);
        body.setColor(night ? 0xE61E232B : 0xD1EEF4FF);
        body.setCornerRadius(r);

        GradientDrawable highlight = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{night ? 0x26FFFFFF : 0x70FFFFFF,
                        night ? 0x0AFFFFFF : 0x14FFFFFF,
                        0x00FFFFFF});
        highlight.setShape(GradientDrawable.RECTANGLE);
        highlight.setCornerRadius(r);

        GradientDrawable edge = new GradientDrawable();
        edge.setShape(GradientDrawable.RECTANGLE);
        edge.setColor(0x00000000);
        edge.setCornerRadius(r);
        edge.setStroke(Math.max(1, Math.round(dp(host, 1.2f))),
                night ? 0x33FFFFFF : 0xD9FFFFFF);

        GradientDrawable shade = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x00FFFFFF, night ? 0x40000000 : 0x1A2B3A67});
        shade.setShape(GradientDrawable.RECTANGLE);
        shade.setCornerRadius(r);

        return new LayerDrawable(new Drawable[]{body, highlight, edge, shade});
    }

    static boolean isNight(Context c) {
        try {
            int mode = c.getResources().getConfiguration().uiMode
                    & android.content.res.Configuration.UI_MODE_NIGHT_MASK;
            return mode == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        } catch (Throwable t) {
            return false;
        }
    }

    static int dp(View v, float value) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value,
                v.getContext().getResources().getDisplayMetrics()));
    }
}
