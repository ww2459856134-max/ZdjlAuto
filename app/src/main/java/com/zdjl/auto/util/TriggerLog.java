package com.zdjl.auto.util;

import android.content.Context;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * v2.24.81 外部调用日志：记录每次触发/调用的 来源、脚本、参数、结果。
 * 文件 files/trigger_log.txt，超 300 行裁到 200。
 */
public final class TriggerLog {

    private static final int MAX_LINES = 300;
    private static final int KEEP_LINES = 200;

    /** P1 性能：追加模式单次 IO。原实现每记一条日志都要
     * 整文件读入→追加→全量重写（三次磁盘 IO）；现改为追加一行一次 IO，
     * 每攒 20 条或超 10 秒才做一次裁剪检查。 */
    private static int linesSinceTrim;
    private static long lastTrimCheckAt;

    private TriggerLog() {
    }

    private static File file(Context ctx) {
        return new File(ctx.getFilesDir(), "trigger_log.txt");
    }

    /** source：触发器/HTTP/scheme/快捷方式/广播/通知。 */
    public static synchronized void log(Context ctx, String source,
            String script, String detail) {
        try {
            String ts = new SimpleDateFormat("MM-dd HH:mm:ss",
                    Locale.CHINA).format(new Date());
            String line = ts + " | " + source + " | " + script
                    + (detail == null || detail.isEmpty()
                    ? "" : " | " + detail);
            // 追加模式：单次 IO 写一行
            try (java.io.FileWriter w = new java.io.FileWriter(file(ctx), true)) {
                w.write(line);
                w.write('\n');
            }
            linesSinceTrim++;
            long now = System.currentTimeMillis();
            if (linesSinceTrim >= 20 || now - lastTrimCheckAt > 10_000) {
                trimIfNeeded(ctx);
                linesSinceTrim = 0;
                lastTrimCheckAt = now;
            }
        } catch (Throwable ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "TriggerLog Throwable: " + ignored);
        }
    }

    /** 周期性裁剪：仅在文件超限重写到 KEEP_LINES，平时零成本。 */
    private static void trimIfNeeded(Context ctx) {
        File f = file(ctx);
        long len = f.length();
        if (len < MAX_LINES * 80L) {
            return; // 80 字节/行的粗略上限估计，未超就跳过
        }
        try {
            List<String> tail = new ArrayList<>();
            try (BufferedReader r = new BufferedReader(new FileReader(f))) {
                String s;
                while ((s = r.readLine()) != null) {
                    tail.add(s);
                }
            }
            if (tail.size() <= MAX_LINES) {
                return;
            }
            try (FileWriter w = new FileWriter(f, false)) {
                for (String s : tail.subList(tail.size() - KEEP_LINES,
                        tail.size())) {
                    w.write(s);
                    w.write('\n');
                }
            }
        } catch (Throwable ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "TriggerLog Throwable: " + ignored);
        }
    }

    public static String read(Context ctx) {
        try (BufferedReader r = new BufferedReader(
                new FileReader(file(ctx)))) {
            StringBuilder sb = new StringBuilder();
            String s;
            while ((s = r.readLine()) != null) {
                sb.append(s).append('\n');
            }
            return sb.length() > 0 ? sb.toString() : "（暂无调用日志）";
        } catch (Exception e) {
            return "（暂无调用日志）";
        }
    }

    public static void clear(Context ctx) {
        try {
            //noinspection ResultOfMethodCallIgnored
            file(ctx).delete();
        } catch (Throwable ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "TriggerLog Throwable: " + ignored);
        }
    }
}
