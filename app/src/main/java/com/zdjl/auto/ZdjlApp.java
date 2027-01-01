package com.zdjl.auto;

import android.app.Application;
import android.app.Activity;
import android.os.Bundle;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * 全局 Application：统计本应用前台 Activity 数量。
 *
 * <p><b>v2.3.2 图片识别「自匹配陷阱」防护的判定依据</b>：
 * 用户在编辑器/配置界面点「运行」时，脚本立刻截屏——此刻屏幕上
 * 是本应用自己的界面，其中模板预览缩略图（配置对话框、节点卡片）
 * 会被 NCC 匹配当成目标比出满分，命中坐标是预览的位置；等用户
 * 切回目标界面后，点击就落在桌面的随机位置，表现为「100 分但乱点」。
 * 因此前台只要有本应用 Activity，就必须暂停匹配并引导用户先切屏。
 *
 * <p>用 ActivityLifecycleCallbacks 的 started/stopped 计数实现，
 * 无需任何权限；悬浮球/悬浮窗（Service 窗口）不计入——
 * 用户在桌面用悬浮球操作时计数为 0，匹配正常进行。
 */
public class ZdjlApp extends Application {

    private static final AtomicInteger sStarted = new AtomicInteger(0);

    /** 本应用是否有 Activity 处于前台（started 且未 stopped）。 */
    public static boolean isAppForeground() {
        return sStarted.get() > 0;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        // v2.37.104 崩溃留痕：闪退堆栈落盘，MainActivity 启动时弹窗展示
        com.zdjl.auto.util.CrashReporter.install(this);
        // v2.36.19 启动即恢复用户选择的深色/浅色模式（在任意界面渲染前）
        com.zdjl.auto.ui.ThemeReveal.applySavedNightMode(this);
        // v2.37.140：移植点击助手的动态颜色，Activity preCreated 时统一叠加动态取色。
        // 默认开启（跟随壁纸）；可在「我的 → 动态颜色」关闭或改自选源色。
        com.zdjl.auto.ui.DynamicTheme.install(this);
        // v2.37.148：恢复超级用户模式（仅选中的 Shizuku / Root 通道可用）
        try {
            com.zdjl.auto.shizuku.SuperUserMode.sync(this);
        } catch (Throwable ignored) {
        }
        registerActivityLifecycleCallbacks(new ActivityLifecycleCallbacks() {
            @Override
            public void onActivityStarted(Activity a) {
                sStarted.incrementAndGet();
            }

            @Override
            public void onActivityStopped(Activity a) {
                sStarted.decrementAndGet();
            }

            @Override
            public void onActivityCreated(Activity a, Bundle b) {
            }

            @Override
            public void onActivityResumed(Activity a) {
            }

            @Override
            public void onActivityPaused(Activity a) {
            }

            @Override
            public void onActivitySaveInstanceState(Activity a, Bundle b) {
            }

            @Override
            public void onActivityDestroyed(Activity a) {
            }
        });

        installCrashGuard();

        // v2.37.136：关于页更新器——系统 AlarmManager 每 12 小时触发一次后台检查。
        // 不再在此处使用 WorkManager：其自动初始化 Provider 会先于 Application 运行，
        // 真机升级后出现启动即闪退；整段再兜底 catch，绝不影响主程序启动。
        try {
            com.zdjl.auto.ui.about.AppUpdater.scheduleBackgroundCheck(this);
        } catch (Throwable ignored) {
        }
        // v2.37.140：移植点击助手自动备份——按设置的天数周期，下一个午夜开始计数
        try {
            com.zdjl.auto.backup.AutoBackupManager.scheduleNext(this);
        } catch (Throwable ignored) {
        }
        // v2.37.141：前台服务开关（TouchTool KeepAliveService 移植）
        try {
            com.zdjl.auto.service.KeepAliveService.sync(this);
        } catch (Throwable ignored) {
        }

        // v2.37.140：动态颜色已改为可控移植，见上方 DynamicTheme.install 与
        // MineFragment「动态颜色」设置。动态取色只叠加 Material 颜色属性，
        // 浅色纯白窗口底（bg_glass_page）与 ZdjlAuto 玻璃色板不受影响。
    }

    /**
     * v2.24.47 全局崩溃捕获：任何线程的未捕获异常先落盘到
     * Android/data/com.zdjl.auto/files/crash/（保留最近 10 份），
     * 再交给系统默认处理器结束进程。
     * 设置页「崩溃日志」可查看/分享，便于远程定位闪退。
     */
    private void installCrashGuard() {
        final Thread.UncaughtExceptionHandler prev =
                Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, throwable) -> {
            try {
                // G4: getFilesDir() 永不为 null（getExternalFilesDir 可能因
                // 存储未挂载返回 null 导致 NPE），且崩溃日志属敏感信息，
                // 写应用私有目录更合适。
                java.io.File dir =
                        new java.io.File(getFilesDir(), "crash");
                if (dir.isDirectory() || dir.mkdirs()) {
                    // v2.35.82 只保留最近 10 份
                    java.io.File[] olds = dir.listFiles();
                    if (olds != null && olds.length >= 10) {
                        java.util.Arrays.sort(olds,
                                java.util.Comparator.comparingLong(
                                        f -> f.lastModified()));
                        for (int i = 0; i <= olds.length - 10; i++) {
                            olds[i].delete();
                        }
                    }
                    java.io.File out = new java.io.File(dir,
                            "crash-"
                                    + new java.text.SimpleDateFormat(
                                            "yyyy-MM-dd-HHmmss", java.util.Locale.US)
                                            .format(new java.util.Date())
                                    + ".txt");
                    // G4: try-with-resources 保证句柄必关；tmp+rename 原子落盘，
                    // 崩溃瞬间被杀不会留下半截日志。
                    java.io.File tmp = new java.io.File(dir, out.getName() + ".tmp");
                    try (java.io.FileOutputStream fos = new java.io.FileOutputStream(tmp)) {
                        java.io.PrintWriter pw = new java.io.PrintWriter(fos);
                        pw.println("thread: " + thread.getName());
                        pw.println("version: "
                                + com.zdjl.auto.BuildConfig.VERSION_NAME);
                        pw.println("time: " + new java.util.Date());
                        throwable.printStackTrace(pw);
                        pw.flush();
                        fos.getFD().sync();
                    } catch (java.io.IOException ioIgnore) {
                        tmp.delete();
                    }
                    if (!tmp.renameTo(out)) {
                        tmp.delete();
                    }
                }
            } catch (Throwable ignore) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "ZdjlApp Throwable: " + ignore);
        }
            if (prev != null) {
                prev.uncaughtException(thread, throwable);
            }
        });
    }
}
