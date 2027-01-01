package com.zdjl.auto.util;

import android.content.Context;

import java.io.File;
import java.util.Locale;

/** v2.37.141 移植点击助手「清理缓存」：统计/清理应用日志、临时文件等 cache 目录。 */
public final class CacheCleaner {

    private CacheCleaner() {
    }

    public static long sizeBytes(Context context) {
        return size(context.getCacheDir()) + size(context.getExternalCacheDir());
    }

    public static String sizeLabel(Context context) {
        return formatSize(sizeBytes(context));
    }

    public static String formatSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        double kb = bytes / 1024.0;
        if (kb < 1024) return String.format(Locale.US, "%.1f KB", kb);
        double mb = kb / 1024.0;
        if (mb < 1024) return String.format(Locale.US, "%.1f MB", mb);
        return String.format(Locale.US, "%.2f GB", mb / 1024.0);
    }

    /** 清理 cache 目录的子项（保留目录本身），返回清理的字节数。 */
    public static long clear(Context context) {
        long before = sizeBytes(context);
        clearDir(context.getCacheDir());
        clearDir(context.getExternalCacheDir());
        return Math.max(0, before - sizeBytes(context));
    }

    private static void clearDir(File dir) {
        if (dir == null || !dir.isDirectory()) return;
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) delete(f);
    }

    private static long size(File file) {
        if (file == null || !file.exists()) return 0;
        if (file.isFile()) return file.length();
        long total = 0;
        File[] files = file.listFiles();
        if (files != null) for (File f : files) total += size(f);
        return total;
    }

    private static boolean delete(File file) {
        if (file == null || !file.exists()) return true;
        if (file.isDirectory()) {
            File[] files = file.listFiles();
            if (files != null) for (File f : files) delete(f);
        }
        return file.delete();
    }
}
