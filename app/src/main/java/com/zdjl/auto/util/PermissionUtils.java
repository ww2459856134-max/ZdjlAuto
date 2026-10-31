package com.zdjl.auto.util;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.provider.Settings;
import android.text.TextUtils;

/** 各类系统权限的检查与跳转引导。 */
public final class PermissionUtils {

    private PermissionUtils() {
    }

    /** v2.24.74 诊断：最近一次读到的系统已启用无障碍服务串（误判排查用）。 */
    public static volatile String lastServicesSnapshot = "(未读取)";

    /** 无障碍服务是否已启用。 */
    public static boolean isAccessibilityEnabled(Context context) {
        String service = context.getPackageName() + "/"
                + "com.zdjl.auto.service.ZdjlAccessibilityService";
        int enabled;
        try {
            enabled = Settings.Secure.getInt(context.getContentResolver(),
                    Settings.Secure.ACCESSIBILITY_ENABLED);
        } catch (Settings.SettingNotFoundException e) {
            return false;
        }
        if (enabled != 1) {
            lastServicesSnapshot = "(无障碍总开关未开)";
            return false;
        }
        String services = Settings.Secure.getString(context.getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        lastServicesSnapshot = services;
        if (TextUtils.isEmpty(services)) {
            return false;
        }
        TextUtils.SimpleStringSplitter splitter = new TextUtils.SimpleStringSplitter(':');
        splitter.setString(services);
        while (splitter.hasNext()) {
            String item = splitter.next();
            if (matchesService(item, service, context.getPackageName())) {
                return true;
            }
        }
        return false;
    }

    /**
     * v2.24.74 匹配放宽：不同 ROM/无障碍管理工具写入的组件串格式不一
     * （全名 / 简写 .service.Xxx / 带空格 / 大小写差异），这里统一按
     * 「包名匹配 + 类名以 ZdjlAccessibilityService 结尾」判定，避免误报未开启。
     */
    private static boolean matchesService(String raw, String full,
            String pkg) {
        if (raw == null) {
            return false;
        }
        String item = raw.trim();
        if (item.equalsIgnoreCase(full)) {
            return true;
        }
        if (!item.toLowerCase().contains(pkg.toLowerCase())) {
            return false;
        }
        int slash = item.indexOf('/');
        String cls = slash >= 0 ? item.substring(slash + 1) : item;
        if (cls.startsWith(".")) {
            cls = pkg + cls;
        }
        return cls.equalsIgnoreCase(
                "com.zdjl.auto.service.ZdjlAccessibilityService");
    }

    /** 跳转到系统无障碍设置页。 */
    public static void openAccessibilitySettings(Context context) {
        try {
            Intent intent = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(intent);
        } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "PermissionUtils Exception: " + ignored);
        }
    }

    /**
     * 是否已获得"悬浮窗"权限。
     *
     * <p>系统并没有提供公开的检查接口，这里用 {@code canDrawOverlays}（API 23+），
     * 低版本直接视为已授权。
     */
    public static boolean canDrawOverlays(Context context) {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
            return Settings.canDrawOverlays(context);
        }
        return true;
    }

    /** 跳转到悬浮窗权限设置页，未授权时使用。 */
    public static void openOverlaySettings(Context context) {
        try {
            Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + context.getPackageName()));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(intent);
        } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "PermissionUtils Exception: " + ignored);
        }
    }

    /** 跳转到应用详情页，用于手动授予其它权限。 */
    public static void openAppSettings(Context context) {
        try {
            Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + context.getPackageName()));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(intent);
        } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "PermissionUtils Exception: " + ignored);
        }
    }
}
