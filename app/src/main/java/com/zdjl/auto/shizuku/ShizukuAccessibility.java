package com.zdjl.auto.shizuku;

import android.app.Activity;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.widget.Toast;

import com.zdjl.auto.ui.Dialogs;
import com.zdjl.auto.ui.GlassDialogBuilder;
import com.zdjl.auto.util.PermissionUtils;
import com.zdjl.auto.util.TaskRunner;

import java.util.ArrayList;
import java.util.List;

/**
 * v2.37.129：通过 Shizuku 一键开启本应用的无障碍服务。
 *
 * <p>等效于 adb 授权命令：
 * {@code settings put secure enabled_accessibility_services <原列表:本服务>} +
 * {@code settings put secure accessibility_enabled 1}。写完后回读校验（部分 ROM
 * 会拦截或回退写入）。需要 Shizuku 已启动并授权本应用。
 *
 * <p>v2.37.130：弹窗必须使用带主题的 Activity Context——Application Context
 * 没有主题，MaterialAlertDialogBuilder 会抛 IllegalArgumentException。
 */
public final class ShizukuAccessibility {

    public static final String SERVICE_COMPONENT =
            "com.zdjl.auto/com.zdjl.auto.service.ZdjlAccessibilityService";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static volatile Context appCtx;

    private ShizukuAccessibility() {
    }

    /** Shizuku 已启动且已授权，可以尝试一键开启。 */
    public static boolean canTry() {
        try {
            return ShizukuClick.isAllowed()
                    && ShizukuClick.shizukuAlive()
                    && rikka.shizuku.Shizuku.checkSelfPermission() == 0;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * 入口统一调用：已开启→提示；Shizuku 可用→弹窗选择一键开启/去系统设置；
     * 否则保持原行为直接跳系统无障碍设置页。
     *
     * @param runnable 开启成功后的刷新回调（可空）
     */
    public static void promptEnable(Context context, Runnable runnable) {
        if (context == null) {
            return;
        }
        Context app = context.getApplicationContext();
        appCtx = app != null ? app : context;
        if (PermissionUtils.isAccessibilityEnabled(context)) {
            toast("无障碍服务已开启");
            return;
        }
        if (!canTry()) {
            PermissionUtils.openAccessibilitySettings(context);
            return;
        }
        // v2.37.130：只能用 Activity Context 构造弹窗，Application Context 无主题会崩。
        Activity activity = Dialogs.findActivity(context);
        if (activity == null) {
            PermissionUtils.openAccessibilitySettings(context);
            return;
        }
        new GlassDialogBuilder(activity)
                .setTitle("无障碍服务未开启")
                .setMessage("检测到 Shizuku 已连接。\n\n「Shizuku 开启」等效于 adb 授权命令，"
                        + "免进系统设置手动翻找；个别 ROM 会拦截写入，"
                        + "被拦截时再用「去系统设置」。")
                .setPositiveButton("Shizuku 开启", (d, w) ->
                        enable(activity, runnable))
                .setNegativeButton("去系统设置", (d, w) ->
                        PermissionUtils.openAccessibilitySettings(activity))
                .show();
    }

    /**
     * 后台执行 Shizuku 命令开启无障碍；结果和刷新回调总是投递回主线程。
     *
     * @param onEnabled 开启成功后的回调（可空）
     */
    public static void enable(Context context, Runnable onEnabled) {
        if (context == null) {
            return;
        }
        Context app = context.getApplicationContext();
        appCtx = app != null ? app : context;
        if (!ShizukuClick.shizukuAlive()) {
            toast("未检测到 Shizuku，请先安装并启动 Shizuku");
            return;
        }
        try {
            if (rikka.shizuku.Shizuku.checkSelfPermission() != 0) {
                toast("请在 Shizuku 中授权本应用后再试");
                return;
            }
        } catch (Throwable t) {
            toast("请在 Shizuku 中授权本应用后再试");
            return;
        }
        toast("正在通过 Shizuku 开启无障碍…");
        ShizukuClick.ensure(context);
        TaskRunner.io(() -> {
            long deadline = System.currentTimeMillis() + 3000;
            while (!ShizukuClick.ready() && System.currentTimeMillis() < deadline) {
                try {
                    Thread.sleep(150);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            if (!ShizukuClick.ready()) {
                TaskRunner.main(() -> {
                    toast("Shizuku 服务连接超时，请稍后重试");
                    toast(ShizukuClick.hint());
                });
                return;
            }
            final String error = apply();
            if (error != null) {
                TaskRunner.main(() -> toast("开启失败：" + error));
                return;
            }
            TaskRunner.main(() -> {
                toast("无障碍服务已开启（服务连接需一两秒）");
                if (onEnabled != null) {
                    onEnabled.run();
                }
            });
        });
    }

    /** 写入 enabled_accessibility_services / accessibility_enabled 并回读校验。 */
    private static String apply() {
        String[] got = ShizukuClick.execCmd(new String[]{
                "settings", "get", "secure", "enabled_accessibility_services"});
        if (got == null || got.length < 3 || !"0".equals(got[2])) {
            return "无法读取系统设置（" + errOf(got) + "）";
        }
        String current = got[0] == null ? "" : got[0].trim();
        if ("null".equalsIgnoreCase(current)) {
            current = "";
        }
        String merged = mergeServiceList(current);
        String[] put = ShizukuClick.execCmd(new String[]{
                "settings", "put", "secure", "enabled_accessibility_services", merged});
        if (put == null || put.length < 3 || !"0".equals(put[2])) {
            return "写入服务列表失败（" + errOf(put) + "）";
        }
        String[] enabled = ShizukuClick.execCmd(new String[]{
                "settings", "put", "secure", "accessibility_enabled", "1"});
        if (enabled == null || enabled.length < 3 || !"0".equals(enabled[2])) {
            return "打开无障碍总开关失败（" + errOf(enabled) + "）";
        }
        String[] verify = ShizukuClick.execCmd(new String[]{
                "settings", "get", "secure", "enabled_accessibility_services"});
        if (verify == null || verify.length < 3 || !"0".equals(verify[2])) {
            return "写入被系统拦截或已回退（部分 ROM 不允许这种方式）";
        }
        if (containsService(verify[0] == null ? "" : verify[0])) {
            return null;
        }
        return "写入被系统拦截或已回退（部分 ROM 不允许这种方式）";
    }

    /** 保留原有其它无障碍服务，去重后追加本应用组件。 */
    static String mergeServiceList(String current) {
        List<String> keep = new ArrayList<>();
        if (!TextUtils.isEmpty(current)) {
            for (String item : current.split(":")) {
                if (!TextUtils.isEmpty(item) && !matches(item)) {
                    keep.add(item);
                }
            }
        }
        keep.add(SERVICE_COMPONENT);
        return TextUtils.join(":", keep);
    }

    private static boolean containsService(String raw) {
        if (TextUtils.isEmpty(raw)) {
            return false;
        }
        for (String item : raw.split(":")) {
            if (matches(item)) {
                return true;
            }
        }
        return false;
    }

    private static boolean matches(String raw) {
        if (raw == null) {
            return false;
        }
        String s = raw.trim().toLowerCase();
        return s.contains("com.zdjl.auto")
                && s.contains("zdjlaccessibilityservice");
    }

    private static String errOf(String[] result) {
        if (result == null) {
            return "Shizuku 服务未就绪";
        }
        String err = result.length > 1 ? result[1] : null;
        String trimmed = err == null ? "" : err.trim();
        if (!trimmed.isEmpty()) {
            return trimmed;
        }
        return "退出码 " + (result.length > 2 ? result[2] : "?");
    }

    private static void toast(String text) {
        Context ctx = appCtx;
        if (ctx == null) {
            return;
        }
        MAIN.post(() -> {
            try {
                Toast.makeText(ctx, text, Toast.LENGTH_SHORT).show();
            } catch (Throwable ignored) {
            }
        });
    }
}
