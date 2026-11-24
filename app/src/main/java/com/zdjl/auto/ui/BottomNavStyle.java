package com.zdjl.auto.ui;

import android.content.Context;

import com.zdjl.auto.util.Prefs;

/**
 * v2.37.70 底栏样式三档（对齐 XGesture「交互与外观 → 底栏样式」）：
 *
 * <ul>
 *   <li>{@link #CLASSIC} 经典毛玻璃——通栏贴底 80dp、图标+文字、蓝色高亮（v2.37.65 及之前的观感）</li>
 *   <li>{@link #LIQUID} 液态玻璃——通栏悬浮胶囊 64dp、左右 24dp 留边、图标+文字、深色高亮</li>
 *   <li>{@link #MIUIX} Miuix 悬浮导航——窄幅居中悬浮胶囊 52dp、纯图标（默认）</li>
 * </ul>
 *
 * 存 Prefs.SETTINGS 的 nav_style 键，切换后 Activity 重建生效。
 */
public final class BottomNavStyle {

    public static final int CLASSIC = 0;
    public static final int LIQUID = 1;
    public static final int MIUIX = 2;

    public static final String[] NAMES = {"经典毛玻璃", "液态玻璃", "Miuix 悬浮导航"};

    private static final String KEY = "nav_style";

    public static int get(Context c) {
        return Prefs.of(c, Prefs.SETTINGS).getInt(KEY, MIUIX);
    }

    public static void set(Context c, int v) {
        Prefs.of(c, Prefs.SETTINGS).edit().putInt(KEY, v).apply();
    }

    /** 滚动列表让位高度（dp）＝底栏高 + 底部悬空。 */
    public static int clearanceDp(int style) {
        if (style == CLASSIC) {
            return 80;
        }
        return style == LIQUID ? 64 + 12 : 52 + 12;
    }

    private BottomNavStyle() {
    }
}
