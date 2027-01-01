package com.zdjl.auto.shizuku;

import android.content.ComponentName;
import android.content.Context;
import android.content.ServiceConnection;

import rikka.shizuku.Shizuku;
import rikka.shizuku.ShizukuBinderWrapper;
import rikka.shizuku.SystemServiceHelper;

/**
 * v2.24.34：Shizuku 客户端封装——绑定用户服务并提供带压力的点击。
 *
 * <p>使用前提：设备安装 Shizuku App 且已授权（无线调试或 root 启动）。
 * 未就绪时 {@link #click} 返回 false，调用方回退无障碍手势点击。
 */
public final class ShizukuClick {

    private static IUserService service;
    private static boolean binding;
    private static long bindAt;
    /** v2.37.148：只有「超级用户」选择 Shizuku 模式才允许使用该通道。 */
    private static volatile boolean allowed = false;

    private ShizukuClick() {
    }

    public static void setAllowed(boolean value) {
        allowed = value;
    }

    public static boolean isAllowed() {
        return allowed;
    }

    /** Shizuku 是否可用（服务已运行且 binder 存活）。 */
    public static boolean ready() {
        return allowed && service != null && service.asBinder().isBinderAlive();
    }

    /** Shizuku App 本身是否在运行（binder 存在即可，不要求已授权）。 */
    public static boolean shizukuAlive() {
        try {
            return Shizuku.pingBinder();
        } catch (Throwable t) {
            return false;
        }
    }

    /** 请求绑定用户服务（异步）。 */
    public static void ensure(Context ctx) {
        if (!allowed || ready() || binding) {
            return;
        }
        if (!shizukuAlive()) {
            return;
        }
        try {
            // 已授权则直接绑；未授权返回 false，由调用方提示
            if (Shizuku.checkSelfPermission() != 0 /*PERMISSION_GRANTED*/) {
                return;
            }
            binding = true;
            bindAt = System.currentTimeMillis();
            Shizuku.UserServiceArgs args = new Shizuku.UserServiceArgs(
                    new ComponentName(ctx, ShizukuClickService.class))
                    .processNameSuffix("shizuku_click")
                    .debuggable(false)
                    // v2.37.129：接口新增 execCmd，版本号 +1 让 Shizuku 重启旧用户服务
                    .version(2);
            Shizuku.bindUserService(args, new ServiceConnection() {
                @Override
                public void onServiceConnected(
                        ComponentName name, android.os.IBinder binder) {
                    service = IUserService.Stub.asInterface(
                            new ShizukuBinderWrapper(binder));
                    binding = false;
                }

                @Override
                public void onServiceDisconnected(ComponentName name) {
                    service = null;
                    binding = false;
                }
            });
        } catch (Throwable t) {
            binding = false;
        }
    }

    /**
     * v2.37.129：通过已绑定的 Shizuku 用户服务执行命令（阻塞调用，勿在主线程用）。
     *
     * @return [stdout, stderr, exitCode]；Shizuku 未就绪或调用异常时返回 null
     */
    public static String[] execCmd(String[] cmd) {
        if (cmd == null || !ready()) {
            return null;
        }
        try {
            return service.execCmd(cmd);
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * 注入带压力的点击（阻塞至注入完成）。
     *
     * @return true=注入成功；false=Shizuku 未就绪或注入失败
     */
    public static boolean click(int x, int y, float pressure, float size,
                                int pressMs) {
        if (!ready()) {
            // 刚发起绑定还没连上时给一小段等待窗口
            if (binding && System.currentTimeMillis() - bindAt < 1500) {
                try {
                    Thread.sleep(300);
                } catch (InterruptedException ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "ShizukuClick InterruptedException: " + ignored);
        }
                if (!ready()) {
                    return false;
                }
            } else {
                return false;
            }
        }
        try {
            return service.click(x, y, pressure, size, pressMs);
        } catch (Throwable t) {
            service = null;
            return false;
        }
    }

    /** 未就绪时的提示文案。 */
    public static String hint() {
        if (!allowed) return "超级用户未开启 Shizuku 模式";
        if (!shizukuAlive()) {
            return "未检测到 Shizuku，请安装并启动 Shizuku App";
        }
        if (Shizuku.checkSelfPermission() != 0) {
            return "请在 Shizuku App 中授权本应用";
        }
        return "Shizuku 服务连接中，请重试";
    }
}
