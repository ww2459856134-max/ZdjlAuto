package com.zdjl.auto.util;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;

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
 * v2.24.74 OCR 识别日志：把每次识别的 引擎/区域/耗时/结果 追加到
 * 内部私有文件 {@code files/ocr_log.txt}，超过 500 行自动裁剪到最新 300 行，
 * 防止无限膨胀。日志仅在应用私有目录，卸载即清空。
 */
public final class OcrLog {

    /** 引擎名（与 OcrEngine 四态一致）。 */
    public static final String[] ENGINE_NAMES =
            {"MLKit", "百度云", "Paddle", "数字专用"};

    private static final int MAX_LINES = 500;
    private static final int KEEP_LINES = 300;

    private OcrLog() {
    }

    private static File file(Context ctx) {
        return new File(ctx.getFilesDir(), "ocr_log.txt");
    }

    /** 追加一条识别日志（异步安全：同步写但量小，调用方多在 IO 线程）。 */
    public static void log(Context ctx, int engine, String scene,
            String region, long costMs, String text) {
        try {
            String ts = new SimpleDateFormat("MM-dd HH:mm:ss.SSS",
                    Locale.CHINA).format(new Date());
            String line = ts + " | " + (engine >= 0 && engine < 4
                    ? ENGINE_NAMES[engine] : "?" + engine) + " | " + scene
                    + " | " + region + " | " + costMs + "ms | "
                    + (text == null ? "" : text.replace("\n", "\\n"));
            File f = file(ctx);
            List<String> old = new ArrayList<>();
            try (BufferedReader r = new BufferedReader(
                    new FileReader(f))) {
                String s;
                while ((s = r.readLine()) != null) {
                    old.add(s);
                }
            } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "OcrLog Exception: " + ignored);  // 首次无文件
        }
            old.add(line);
            if (old.size() > MAX_LINES) {
                old = new ArrayList<>(old.subList(
                        old.size() - KEEP_LINES, old.size()));
            }
            try (FileWriter w = new FileWriter(f, false)) {
                for (String s : old) {
                    w.write(s);
                    w.write('\n');
                }
            }
        } catch (Throwable ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "OcrLog Throwable: " + ignored);  // 日志失败不影响识别流程
        }
    }

    /** 读取全部日志行（MineFragment/帮助用）。 */
    public static String read(Context ctx) {
        try (BufferedReader r = new BufferedReader(
                new FileReader(file(ctx)))) {
            StringBuilder sb = new StringBuilder();
            String s;
            while ((s = r.readLine()) != null) {
                sb.append(s).append('\n');
            }
            return sb.toString();
        } catch (Exception e) {
            return "（暂无识别日志）";
        }
    }

    /** 清空日志。 */
    public static void clear(Context ctx) {
        try {
            //noinspection ResultOfMethodCallIgnored
            file(ctx).delete();
        } catch (Throwable ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "OcrLog Throwable: " + ignored);
        }
    }

    /** 结果动作 bit0：复制文本到剪贴板。 */
    public static void copyText(Context ctx, String text) {
        try {
            ClipboardManager cm = (ClipboardManager) ctx
                    .getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText(
                        "OCR", text == null ? "" : text));
            }
        } catch (Throwable ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "OcrLog Throwable: " + ignored);
        }
    }

    /** 结果动作 bit1：发一条系统通知（点击跳转本应用）。 */
    public static void notify(Context ctx, String title, String text) {
        try {
            NotificationManager nm = (NotificationManager) ctx
                    .getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) {
                return;
            }
            final String chId = "ocr_result";
            NotificationChannel ch = new NotificationChannel(chId,
                    "OCR 识别结果", NotificationManager.IMPORTANCE_DEFAULT);
            nm.createNotificationChannel(ch);
            Intent it = ctx.getPackageManager()
                    .getLaunchIntentForPackage(ctx.getPackageName());
            PendingIntent pi = it == null ? null : PendingIntent.getActivity(
                    ctx, 1001, it,
                    PendingIntent.FLAG_UPDATE_CURRENT
                            | PendingIntent.FLAG_IMMUTABLE);
            Notification n = new Notification.Builder(ctx, chId)
                    .setSmallIcon(ctx.getApplicationInfo().icon)
                    .setContentTitle(title)
                    .setContentText(text)
                    .setStyle(new Notification.BigTextStyle()
                            .bigText(text))
                    .setContentIntent(pi)
                    .setAutoCancel(true)
                    .build();
            nm.notify(2001, n);
        } catch (Throwable ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "OcrLog Throwable: " + ignored);
        }
    }

    /** 应用结果动作掩码：bit0=剪贴板 bit1=通知。返回提示后缀。 */
    public static String applyShare(Context ctx, int shareMask,
            String text) {
        if (shareMask <= 0 || text == null || text.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        if ((shareMask & 1) != 0) {
            copyText(ctx, text);
            sb.append("，已复制");
        }
        if ((shareMask & 2) != 0) {
            notify(ctx, "OCR 识别结果", text);
            sb.append("，已通知");
        }
        return sb.toString();
    }
}
