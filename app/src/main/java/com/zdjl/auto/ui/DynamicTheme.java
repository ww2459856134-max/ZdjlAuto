package com.zdjl.auto.ui;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.color.DynamicColors;
import com.google.android.material.color.DynamicColorsOptions;
import com.zdjl.auto.util.Prefs;

/**
 * v2.37.140 移植自点击助手（TouchTool）的动态颜色。
 *
 * <p>开启后，所有 Activity 创建前都会叠加 Material3 动态取色主题：
 * Android 12+ 默认跟随系统壁纸；也可以选择任意源色，由 Material Components
 * 生成整套 tonal palette。开关与源色保存在 {@link Prefs#SETTINGS}。
 */
public final class DynamicTheme {

    public static final String KEY_ENABLED = "dynamic_color_enabled";
    public static final String KEY_SOURCE_COLOR = "dynamic_color_source";
    /** 与 TouchTool 的 DynamicColorOption 默认值一致：Color.BLACK 代表跟随壁纸。 */
    public static final int COLOR_WALLPAPER = Color.BLACK;

    private DynamicTheme() {
    }

    public static boolean isEnabled(Context context) {
        return context != null && Prefs.of(context, Prefs.SETTINGS)
                .getBoolean(KEY_ENABLED, true);
    }

    public static int sourceColor(Context context) {
        if (context == null) return COLOR_WALLPAPER;
        return Prefs.of(context, Prefs.SETTINGS)
                .getInt(KEY_SOURCE_COLOR, COLOR_WALLPAPER);
    }

    /** Application 启动时调用一次，对所有 Activity 生效（TouchTool 同款 preCreated 时机）。 */
    public static void install(Application application) {
        if (application == null) return;
        application.registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
            @Override
            public void onActivityPreCreated(@NonNull Activity activity, @Nullable Bundle savedInstanceState) {
                apply(activity);
            }

            @Override
            public void onActivityCreated(@NonNull Activity activity, @Nullable Bundle savedInstanceState) {
            }

            @Override
            public void onActivityStarted(@NonNull Activity activity) {
            }

            @Override
            public void onActivityResumed(@NonNull Activity activity) {
            }

            @Override
            public void onActivityPaused(@NonNull Activity activity) {
            }

            @Override
            public void onActivityStopped(@NonNull Activity activity) {
            }

            @Override
            public void onActivitySaveInstanceState(@NonNull Activity activity, @NonNull Bundle outState) {
            }

            @Override
            public void onActivityDestroyed(@NonNull Activity activity) {
            }
        });
    }

    /** 对一个 Activity 应用动态取色；关开关或旧 ROM 不兼容时静默跳过，不影响启动。 */
    public static void apply(Activity activity) {
        try {
            if (activity == null || !isEnabled(activity)) return;
            DynamicColors.applyToActivityIfAvailable(activity, options(activity));
        } catch (Throwable t) {
            android.util.Log.w("ZdjlDynamicColor", "apply skipped", t);
        }
    }

    /** 给独立 ContextThemeWrapper（设置页 Theme_TTSetting）叠加同一套动态取色。 */
    public static Context wrap(Context context) {
        try {
            if (context == null || !isEnabled(context)) return context;
            int source = sourceColor(context);
            if (source != COLOR_WALLPAPER) {
                // 自选源色：Material 通过 ColorResourcesOverride 包装（API31+），
                // 保留原有 Theme_TTSetting，仅替换颜色资源。
                return DynamicColors.wrapContextIfAvailable(context, options(context));
            }
            // 跟随壁纸不能走 DynamicColors.wrapContextIfAvailable(context, options)：
            // 它内部 new ContextThemeWrapper(context, overlayTheme)，会把已经套在
            // Theme_TTSetting 上的整套主题替换成只有颜色属性的 ThemeOverlay
            // （真实设备上 ImageView 的 ?attr/selectableItemBackgroundBorderless /
            // colorOnSurfaceVariant 解析失败 → fragment_mine InflateException）。
            // 这里改成在现有主题上 applyStyle，保留继承链。
            android.util.TypedValue tv = new android.util.TypedValue();
            if (context.getTheme().resolveAttribute(
                    com.google.android.material.R.attr.dynamicColorThemeOverlay, tv, true)
                    && tv.resourceId != 0) {
                context.getTheme().applyStyle(tv.resourceId, true);
            }
            return context;
        } catch (Throwable t) {
            android.util.Log.w("ZdjlDynamicColor", "wrap skipped", t);
            return context;
        }
    }

    private static DynamicColorsOptions options(Context context) {
        DynamicColorsOptions.Builder builder = new DynamicColorsOptions.Builder();
        builder.setPrecondition((activity, theme) -> isEnabled(activity));
        int source = sourceColor(context);
        if (source != COLOR_WALLPAPER) builder.setContentBasedSource(source);
        return builder.build();
    }

    /**
     * 开关。TouchTool 在 MIUI 上实测立即 recreate 会吞掉按钮文字，因此延迟 600ms 重建。
     */
    public static void setEnabled(Activity activity, boolean enabled) {
        if (activity == null) return;
        Prefs.of(activity, Prefs.SETTINGS).edit().putBoolean(KEY_ENABLED, enabled).apply();
        scheduleRecreate(activity);
    }

    /** 自选源色（不透明 ARGB；Color.BLACK 表示恢复跟随壁纸）。 */
    public static void setSourceColor(Activity activity, int color) {
        if (activity == null) return;
        Prefs.of(activity, Prefs.SETTINGS).edit()
                .putInt(KEY_SOURCE_COLOR, color | 0xFF000000).apply();
        scheduleRecreate(activity);
    }

    private static void scheduleRecreate(Activity activity) {
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            try {
                if (!activity.isFinishing() && !activity.isDestroyed()) activity.recreate();
            } catch (Throwable ignored) {
            }
        }, 600L);
    }
}
