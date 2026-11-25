package com.zdjl.auto.util;

import android.content.Context;

import java.io.File;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * v2.37.104 全局崩溃留痕：未捕获异常写入 files/crash_latest.txt，
 * 让主进程闪退后仍能在下次启动时把真实堆栈展示给用户（截图发回即可定位）。
 * 线程安全：安装于 Application.onCreate，任何线程崩溃都会先落盘再走默认处理。
 */
public final class CrashReporter {

    private static final String FILE_NAME = "crash_latest.txt";

    private CrashReporter() {
    }

    /** 在 Application.onCreate 里安装；重复调用无副作用。 */
    public static void install(Context context) {
        final Context app = context.getApplicationContext();
        final Thread.UncaughtExceptionHandler prior =
                Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            try {
                StringWriter sw = new StringWriter();
                e.printStackTrace(new PrintWriter(sw));
                String content = "time: " + new SimpleDateFormat(
                        "yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date())
                        + "\nthread: " + t.getName() + "\n\n" + sw;
                File dir = app.getFilesDir();
                if (dir != null) {
                    java.io.FileWriter fw = new java.io.FileWriter(
                            new File(dir, FILE_NAME), false);
                    fw.write(content);
                    fw.close();
                }
            } catch (Throwable ignored) {
            }
            if (prior != null) {
                prior.uncaughtException(t, e);
            }
        });
    }

    /** 读取上次崩溃堆栈；无记录返回 null。 */
    public static String readLast(Context context) {
        try {
            File f = new File(context.getFilesDir(), FILE_NAME);
            if (!f.exists()) {
                return null;
            }
            byte[] data = java.nio.file.Files.readAllBytes(f.toPath());
            String s = new String(data, "UTF-8").trim();
            return s.isEmpty() ? null : s;
        } catch (Throwable t) {
            return null;
        }
    }

    /** 清除崩溃记录（用户确认后调用）。 */
    public static void clear(Context context) {
        try {
            new File(context.getFilesDir(), FILE_NAME).delete();
        } catch (Throwable ignored) {
        }
    }
}
