package com.zdjl.auto.ui.about;

import android.app.Activity;
import android.Manifest;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.content.pm.SigningInfo;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;


import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.Socket;
import java.net.URI;
import java.net.URL;
import java.net.URLConnection;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.spec.X509EncodedKeySpec;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;


/**
 * 自动精灵 应用内更新：
 * 更新清单为 JSON，字段 versionCode/versionName/apkUrl/sha256/size/notes。
 * 远端只接受 http(s)，也可以直接把 update.json 与 APK 放到 Download/ZdjlAuto 本地测试。
 * 安装前会校验 APK 包名、版本号和签名证书，确保只能用同一份 release 证书覆盖升级。
 */
public final class AppUpdater {
    private static final String PREFS = "app_updater";
    private static final String KEY_URL = "manifest_url";
    private static final String KEY_LAST_CHECK = "last_check";
    private static final String KEY_ANNOUNCED = "announced";
    private static final String KEY_IGNORED = "ignored_version";
    private static final String KEY_AUTO_INSTALL = "auto_install";
    private static final long AUTO_CHECK_INTERVAL = 6L * 60L * 60L * 1000L;
    private static final long MANIFEST_LIMIT = 128L * 1024L;
    private static final int CONNECT_TIMEOUT_MS = 2000;
    private static final int READ_TIMEOUT_MS = 15000;
    private static final int PROBE_TIMEOUT_MS = 3000;
    // 双钥槽：primary 为当前签名私钥；backup 为上一代公钥，密钥轮换时老版本无缝过渡
    private static final String[] UPDATE_PUBLIC_KEYS = {
            "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAE80LWYETZKcGv9S6fj5dpzwr8KhitKcCbLwlUjNFBZ6jDanoPmbqwxwyLJxUnNkMsmoelvH/cjLM5Cpn/F1ohDQ==",
            "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEmxFM5tzV16ROr1OM28sgxvIFrgs/zTyV5X5V06PiWUb7AxTgb10eeYAbshieZC8Uqu5RJI2KlTnrstLDxBETQA==",
    };
    private static final long PROBE_CACHE_MS = 6L * 60L * 60L * 1000L;
    private static final long PROBE_FAIL_MS = 30L * 60L * 1000L;
    private static final long SOURCE_FAIL_MS = 10L * 60L * 1000L;
    private static volatile boolean busy;
    private static final AtomicLong CHECK_SEQ = new AtomicLong();
    private static volatile android.app.Dialog checkingDialog;
    private static final String UPDATE_LOG = "自动精灵更新日志.txt";
    // GitHub 发布页（2276，借鉴 XGesture 更新弹窗的「查看发布页」入口）
    private static final String RELEASES_URL = "https://github.com/ww2459856134-max/ZdjlAuto/releases";
    // ZdjlAuto 仓库暂无 update.json：没有可用清单时回退解析 GitHub Releases Atom 与资产页
    private static final String RELEASES_ATOM_URL =
            "https://github.com/ww2459856134-max/ZdjlAuto/releases.atom";

    private static void diag(Context context, String text) {
        try {
            android.util.Log.i("ZdjlUpdate", text);
        } catch (Throwable ignored) {
        }
        try {
            File dir = new File(Environment.getExternalStorageDirectory(), "Download/ZdjlAuto");
            if (!dir.exists()) dir.mkdirs();
            File logFile = new File(dir, UPDATE_LOG);
            // 轮转：超过 256KB 时只保留尾部 64KB，避免日志无限增长
            if (logFile.isFile() && logFile.length() > 256L * 1024L) {
                try (java.io.RandomAccessFile raf = new java.io.RandomAccessFile(logFile, "r")) {
                    long keep = 64L * 1024L;
                    raf.seek(Math.max(0L, logFile.length() - keep));
                    byte[] tail = new byte[(int) Math.min(keep, logFile.length())];
                    raf.readFully(tail);
                    try (FileOutputStream out = new FileOutputStream(logFile, false)) {
                        out.write(tail);
                    }
                } catch (Throwable ignored) {
                }
            }
            try (FileOutputStream out = new FileOutputStream(logFile, true)) {
                out.write((new java.text.SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(new java.util.Date())
                        + " " + text + "\n").getBytes(StandardCharsets.UTF_8));
            }
        } catch (Throwable ignored) {
        }
    }
    // 用户提供的 GitHub 仓库作为默认更新源；依次尝试 main、master 和 Releases 的 latest 清单。
    private static final String[] DEFAULT_SOURCES = {
            "https://raw.githubusercontent.com/ww2459856134-max/ZdjlAuto/main/update.json",
            "https://raw.githubusercontent.com/ww2459856134-max/ZdjlAuto/master/update.json",
            "https://github.com/ww2459856134-max/ZdjlAuto/releases/latest/download/update.json",
    };

    private AppUpdater() {
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static final class Release {
        long versionCode;
        /**
         * 用于新旧比较的版本号：清单来源为 semver(versionName)（解析失败回退
         * versionCode）；GitHub Releases Atom 兜底来源没有 Android versionCode，
         * 也使用 semver。文件命名/差量基线仍用 versionCode。
         */
        long compareCode;
        String versionName;
        String apkUrl;
        List<String> apkUrls = new ArrayList<>();
        String sha256;
        long size;
        String notes;
        String channel = "stable";
        long minVersionCode = 0L;
        int manifestVersion = 1;
        // 差量更新（可选）：patches 列表可含多个基线，命中任一已装版本即可走差量，失败回退全量
        List<PatchInfo> patches = new ArrayList<>();
    }

    /** 一条差量基线：仅当本机已装 versionCode == baseCode 且 base.apk SHA-256 匹配时可用。 */
    private static final class PatchInfo {
        long baseCode;
        String baseSha256;
        String sha256;
        long size;
        List<String> urls = new ArrayList<>();
    }

    /** 更新源地址（2284，底部卡片形态）：标题 + 说明 + 圆角输入框 + 保存/使用本地文件/取消。 */
    public static void showSourceDialog(Activity activity) {
        Context context = activity;
        EditText input = new EditText(context);
        input.setSingleLine(true);
        input.setTextSize(14f);
        input.setHint("https://example.com/update.json");
        input.setText(prefs(context).getString(KEY_URL, ""));
        GradientDrawable inputBg = new GradientDrawable();
        inputBg.setCornerRadius(dp(context, 12));
        inputBg.setColor(dimColor(context, com.google.android.material.R.attr.colorSurfaceVariant, 0xFFF0F0F0));
        input.setBackground(inputBg);
        input.setPadding(dp(context, 14), dp(context, 12), dp(context, 14), dp(context, 12));

        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);

        TextView title = new TextView(context);
        title.setText("更新源地址");
        title.setTextSize(18f);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        title.setTextColor(dimColor(context, com.google.android.material.R.attr.colorOnSurface, 0xFF212121));
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        titleParams.bottomMargin = dp(context, 8);
        root.addView(title, titleParams);

        TextView desc = new TextView(context);
        desc.setText("填写更新清单 URL（http/https）。留空将默认使用 GitHub 仓库 ww2459856134-max/ZdjlAuto，并优先使用本地 /sdcard/Download/ZdjlAuto/update.json 测试。");
        desc.setTextSize(13f);
        desc.setLineSpacing(dp(context, 2), 1f);
        desc.setTextColor(dimColor(context, com.google.android.material.R.attr.colorOnSurfaceVariant, 0xFF666666));
        root.addView(desc, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout.LayoutParams inputParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        inputParams.setMargins(0, dp(context, 12), 0, 0);
        root.addView(input, inputParams);

        final AtomicReference<com.google.android.material.bottomsheet.BottomSheetDialog> sheetRef =
                new AtomicReference<>();
        Runnable dismiss = () -> {
            if (sheetRef.get() != null) sheetRef.get().dismiss();
        };
        com.google.android.material.button.MaterialButton save =
                new com.google.android.material.button.MaterialButton(context);
        save.setText("保存");
        save.setTextSize(15f);
        save.setTypeface(null, android.graphics.Typeface.BOLD);
        save.setCornerRadius(dp(context, 12));
        save.setOnClickListener(v -> {
            prefs(context).edit().putString(KEY_URL, input.getText().toString().trim()).apply();
            dismiss.run();
        });
        LinearLayout.LayoutParams saveParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 46));
        saveParams.topMargin = dp(context, 14);
        root.addView(save, saveParams);

        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        TextView useLocal = ghostButton(context, "使用本地文件",
                () -> {
                    prefs(context).edit().putString(KEY_URL, "").apply();
                    dismiss.run();
                });
        LinearLayout.LayoutParams useLocalParams = new LinearLayout.LayoutParams(0, dp(context, 44), 1f);
        useLocalParams.rightMargin = dp(context, 10);
        row.addView(useLocal, useLocalParams);
        row.addView(ghostButton(context, "取消", dismiss),
                new LinearLayout.LayoutParams(0, dp(context, 44), 1f));
        LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowParams.topMargin = dp(context, 10);
        root.addView(row, rowParams);

        sheetRef.set(showAsBottomSheet(activity, root, true));
    }

    /** 下载完成后是否自动静默安装（默认开）。 */
    public static boolean isAutoInstall(Context context) {
        return prefs(context).getBoolean(KEY_AUTO_INSTALL, true);
    }

    public static void setAutoInstall(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(KEY_AUTO_INSTALL, enabled).apply();
        diag(context, "auto install " + (enabled ? "enabled" : "disabled"));
    }

    public static void scheduleBackgroundCheck(Context context) {
        try {
            // v2.37.136：不用 WorkManager/AndroidX Startup（它会在 Application.onCreate
            // 之前自动初始化，真机上曾导致启动即闪退）。改为系统 AlarmManager
            // 每 12 小时发一次显式广播，无新增启动期 Provider，也不引入常驻进程。
            Context app = context.getApplicationContext();
            android.app.AlarmManager am = (android.app.AlarmManager)
                    app.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            android.content.Intent intent = new android.content.Intent(
                    app, UpdateCheckReceiver.class)
                    .setAction(UpdateCheckReceiver.ACTION_BACKGROUND_CHECK);
            int flags = android.app.PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 23) {
                flags |= android.app.PendingIntent.FLAG_IMMUTABLE;
            }
            android.app.PendingIntent pending = android.app.PendingIntent.getBroadcast(
                    app, 1003, intent, flags);
            long interval = 12L * 60L * 60L * 1000L;
            am.setInexactRepeating(android.app.AlarmManager.ELAPSED_REALTIME,
                    android.os.SystemClock.elapsedRealtime() + interval, interval, pending);
        } catch (Throwable error) {
            android.util.Log.e("ZdjlUpdate", "update error", error);
        }
    }

    public static void backgroundCheck(Context context) {
        try {
            List<String> sources = resolveSources(context, false);
            Release release = fetchBest(context, sources, false);
            PackageInfo current = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
            long installed = installedCompareCode(current);
            if (release.compareCode <= installed) return;
            SharedPreferences p = prefs(context);
            // 用户在此版本上点过「忽略此版本」：不再发通知提醒（下个新版本自动恢复）
            if (p.getString(KEY_IGNORED, "").equals(String.valueOf(release.compareCode))) {
                diag(context, "background check skipped: ignored " + release.versionCode);
                return;
            }
            if (p.getString(KEY_ANNOUNCED, "").equals(String.valueOf(release.compareCode))) return;
            p.edit().putString(KEY_ANNOUNCED, String.valueOf(release.compareCode)).apply();
            if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) return;
            NotificationManager manager = context.getSystemService(NotificationManager.class);
            if (manager != null && Build.VERSION.SDK_INT >= 26) {
                manager.createNotificationChannel(new NotificationChannel("app_update", "软件更新", NotificationManager.IMPORTANCE_DEFAULT));
            }
            Intent intent = new Intent(context, com.zdjl.auto.ui.MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            PendingIntent pending = PendingIntent.getActivity(context, 1001, intent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            android.app.Notification notification = new NotificationCompat.Builder(context, "app_update")
                    .setSmallIcon(com.zdjl.auto.R.drawable.icon_download)
                    .setContentTitle("自动精灵 有新版本")
                    .setContentText(release.versionName + " 可更新")
                    .setContentIntent(pending)
                    .setAutoCancel(true)
                    .build();
            NotificationManagerCompat.from(context).notify(1001, notification);
            diag(context, "background check found " + release.versionName + " " + release.versionCode);
        } catch (Throwable error) {
            android.util.Log.e("ZdjlUpdate", "update error", error);
            diag(context, "background check failed: " + error);
        }
    }

    public static void autoCheck(Activity activity) {
        if (busy || activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        long now = System.currentTimeMillis();
        SharedPreferences p = prefs(activity);
        if (now - p.getLong(KEY_LAST_CHECK, 0L) < AUTO_CHECK_INTERVAL) return;
        p.edit().putLong(KEY_LAST_CHECK, now).apply();
        check(activity, false);
    }

    /** 安全关闭对话框：Activity 销毁后 DecorView 已 detach，直接 dismiss 会崩溃 */
    private static void safeDismiss(android.app.Dialog dialog) {
        if (dialog == null) return;
        try {
            if (dialog.getContext() instanceof Activity) {
                Activity owner = (Activity) dialog.getContext();
                if (owner.isFinishing() || owner.isDestroyed()) return;
            }
        } catch (Throwable ignored) {
        }
        try {
            dialog.dismiss();
        } catch (Throwable ignored) {
        }
    }

    public static void check(Activity activity, boolean manual) {
        // 自动检查被占时让路；手动检查可抢占（递增序号使旧检查结果作废）
        if (!manual && busy) return;
        long seq = CHECK_SEQ.incrementAndGet();
        busy = true;
        List<String> sources = resolveSources(activity, manual);
        Handler handler = new Handler(Looper.getMainLooper());
        android.app.Dialog progress = null;
        if (manual) {
            if (checkingDialog != null) {
                try { checkingDialog.dismiss(); } catch (Throwable ignored) {}
                checkingDialog = null;
            }
            // 底部小卡片加载（2287）：标题 + 转圈行，与其他更新弹窗形态统一
            LinearLayout loadingCard = new LinearLayout(activity);
            loadingCard.setOrientation(LinearLayout.VERTICAL);
            TextView loadingTitle = new TextView(activity);
            loadingTitle.setText("检查更新");
            loadingTitle.setTextSize(18f);
            loadingTitle.setTypeface(null, android.graphics.Typeface.BOLD);
            loadingTitle.setTextColor(dimColor(activity, com.google.android.material.R.attr.colorOnSurface, 0xFF212121));
            LinearLayout.LayoutParams loadingTitleParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            loadingTitleParams.bottomMargin = dp(activity, 14);
            loadingCard.addView(loadingTitle, loadingTitleParams);
            LinearLayout loadingRow = new LinearLayout(activity);
            loadingRow.setOrientation(LinearLayout.HORIZONTAL);
            loadingRow.setGravity(Gravity.CENTER_VERTICAL);
            ProgressBar spinner = new ProgressBar(activity);
            LinearLayout.LayoutParams spinnerParams = new LinearLayout.LayoutParams(dp(activity, 28), dp(activity, 28));
            spinnerParams.rightMargin = dp(activity, 14);
            loadingRow.addView(spinner, spinnerParams);
            TextView loadingText = new TextView(activity);
            loadingText.setText("正在并行读取更新源…");
            loadingText.setTextSize(14f);
            loadingText.setTextColor(dimColor(activity, com.google.android.material.R.attr.colorOnSurfaceVariant, 0xFF666666));
            loadingRow.addView(loadingText, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            loadingCard.addView(loadingRow, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            progress = showAsBottomSheet(activity, loadingCard, false, true);
            checkingDialog = progress;
        }
        final android.app.Dialog loading = progress;
        new Thread(() -> {
            Release result = null;
            Exception failure = null;
            try {
                result = fetchBest(activity, sources, manual);
            } catch (Exception error) {
                failure = error;
            }
            final Release found = result;
            final Exception error = failure;
            handler.post(() -> {
                if (seq != CHECK_SEQ.get()) return;
                // 必须先判 Activity 状态再 dismiss：检查期间 Activity 销毁的话
                // 对话框已 detach，直接 dismiss 会抛 IllegalArgumentException 崩溃
                if (activity.isFinishing() || activity.isDestroyed()) {
                    busy = false;
                    return;
                }
                safeDismiss(loading);
                if (loading != null && checkingDialog == loading) checkingDialog = null;
                busy = false;
                if (found == null) {
                    if (manual) {
                        // 检查失败小卡片（2287）：与其他更新弹窗形态统一
                        LinearLayout failView = new LinearLayout(activity);
                        failView.setOrientation(LinearLayout.VERTICAL);
                        TextView failTitle = new TextView(activity);
                        failTitle.setText("检查更新失败");
                        failTitle.setTextSize(18f);
                        failTitle.setTypeface(null, android.graphics.Typeface.BOLD);
                        failTitle.setTextColor(dimColor(activity, com.google.android.material.R.attr.colorOnSurface, 0xFF212121));
                        LinearLayout.LayoutParams failTitleParams = new LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                        failTitleParams.bottomMargin = dp(activity, 10);
                        failView.addView(failTitle, failTitleParams);
                        TextView failMsg = new TextView(activity);
                        failMsg.setText(error == null || error.getMessage() == null ? "没有可用的更新源" : error.getMessage());
                        failMsg.setTextSize(14f);
                        failMsg.setLineSpacing(dp(activity, 2), 1f);
                        failMsg.setTextColor(dimColor(activity, com.google.android.material.R.attr.colorOnSurfaceVariant, 0xFF666666));
                        failView.addView(failMsg, new LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                        final AtomicReference<com.google.android.material.bottomsheet.BottomSheetDialog> failRef =
                                new AtomicReference<>();
                        com.google.android.material.button.MaterialButton ok =
                                new com.google.android.material.button.MaterialButton(activity);
                        ok.setText("确定");
                        ok.setTextSize(15f);
                        ok.setTypeface(null, android.graphics.Typeface.BOLD);
                        ok.setCornerRadius(dp(activity, 12));
                        ok.setOnClickListener(v -> {
                            if (failRef.get() != null) failRef.get().dismiss();
                        });
                        LinearLayout.LayoutParams okParams = new LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 46));
                        okParams.topMargin = dp(activity, 14);
                        failView.addView(ok, okParams);
                        failRef.set(showAsBottomSheet(activity, failView, true, true));
                    }
                    return;
                }
                try {
                    PackageInfo current = activity.getPackageManager().getPackageInfo(activity.getPackageName(), 0);
                    long installed = installedCompareCode(current);
                    long installedCode = Build.VERSION.SDK_INT >= 28 ? current.getLongVersionCode() : current.versionCode;
                    if (found.compareCode <= installed) {
                        // 手动检查已是最新：XGesture 风格的「已是最新版本」图标弹窗替代 Toast
                        if (manual) showUpToDateDialog(activity, current.versionName);
                        return;
                    }
                    if (installedCode < found.minVersionCode) {
                        // 强制升级：当前版本低于清单要求的最低版本，弹不可取消的升级框
                        showForceUpdateDialog(activity, found);
                        return;
                    }
                    SharedPreferences p = prefs(activity);
                    // 自动检查跳过用户忽略的版本；手动检查照常弹窗（用户主动想知道）
                    if (!manual && p.getString(KEY_IGNORED, "").equals(String.valueOf(found.compareCode))) {
                        diag(activity, "check suppressed: ignored " + found.versionCode);
                        return;
                    }
                    if (!manual && p.getString(KEY_ANNOUNCED, "").equals(String.valueOf(found.compareCode))) return;
                    p.edit().putString(KEY_ANNOUNCED, String.valueOf(found.compareCode)).apply();
                    showUpdateDialog(activity, found, found.apkUrl);
                } catch (Exception error2) {
                    if (manual) Toast.makeText(activity, "检查更新失败：" + error2, Toast.LENGTH_LONG).show();
                }
            });
        }, "app-update-check").start();
    }

    /** 并行读取清单源，取 versionCode 最高的那个；失败源加入 10 分钟黑名单。 */
    private static Release fetchBest(Context context, List<String> sources, boolean manual) throws Exception {
        if (sources.isEmpty()) throw new Exception("没有可用的更新源");
        ExecutorService pool = Executors.newFixedThreadPool(Math.min(4, sources.size()));
        List<Callable<Release>> tasks = new ArrayList<>();
        for (String source : sources) {
            tasks.add(() -> {
                try {
                    Release release = fetchRelease(context, source);
                    clearSourceFailed(context, source);
                    diag(context, "manifest source ok: " + source + " version=" + release.versionName + " code=" + release.versionCode);
                    return release;
                } catch (Exception error) {
                    markSourceFailed(context, source);
                    diag(context, "manifest source failed: " + source + " => " + error);
                    throw error;
                }
            });
        }
        Exception lastError = null;
        Release best = null;
        String accepted = prefs(context).getString("update_channel", "stable");
        try {
            // 给 GitHub Releases Atom 回退源留出时间（atom + expanded_assets 两次请求）
            List<Future<Release>> futures = pool.invokeAll(tasks, 8, TimeUnit.SECONDS);
            for (Future<Release> future : futures) {
                if (future.isCancelled()) continue;
                try {
                    Release release = future.get();
                    // channel 先过滤再比较：beta 源返回更高版本时不能挡住 stable 的可用更新
                    if (release != null && !"stable".equals(release.channel) && !accepted.equals(release.channel)) {
                        diag(context, "manifest skip channel=" + release.channel + " code=" + release.versionCode);
                        continue;
                    }
                    if (release != null && (best == null || release.compareCode > best.compareCode)) best = release;
                } catch (Exception error) {
                    lastError = error;
                }
            }
        } finally {
            pool.shutdownNow();
        }
        if (best == null) throw lastError == null ? new Exception("没有可接受的更新（检查更新频道设置）") : lastError;
        diag(context, "manifest best: " + best.versionName + " code=" + best.versionCode + " mv=" + best.manifestVersion
                + " patches=" + best.patches.size() + " url=" + best.apkUrl);
        return best;
    }

    private static String sourceKey(String url) {
        int query = url.indexOf('?');
        return query < 0 ? url : url.substring(0, query);
    }

    private static boolean sourceBlacklisted(Context context, String url) {
        return prefs(context).getLong("fail:" + sourceKey(url), 0L) > System.currentTimeMillis();
    }

    private static void markSourceFailed(Context context, String url) {
        prefs(context).edit().putLong("fail:" + sourceKey(url), System.currentTimeMillis() + SOURCE_FAIL_MS).apply();
    }

    private static void clearSourceFailed(Context context, String url) {
        prefs(context).edit().remove("fail:" + sourceKey(url)).apply();
    }

    private static List<String> resolveSources(Context context, boolean manual) {
        List<String> manualSources = new ArrayList<>();
        String configured = prefs(context).getString(KEY_URL, "").trim();
        if (!configured.isEmpty()) manualSources.add(configured);
        File local = new File(Environment.getExternalStorageDirectory(), "Download/ZdjlAuto/update.json");
        if (local.isFile()) manualSources.add(local.getAbsolutePath());
        long now = System.currentTimeMillis();
        String rawMain = "https://raw.githubusercontent.com/ww2459856134-max/ZdjlAuto/main/update.json";
        // 清单可达性优先：raw 直连 + 多个代理镜像（DNS 污染场景 raw 直连可能整体失败）
        manualSources.add(rawMain + "?t=" + now);
        manualSources.add("https://gh-proxy.com/" + rawMain + "?t=" + now);
        manualSources.add("https://ghfast.top/" + rawMain + "?t=" + now);
        manualSources.add("https://gh-proxy.org/" + rawMain + "?t=" + now);
        manualSources.add("https://edgeone.gh-proxy.org/" + rawMain + "?t=" + now);
        String relLatest = "https://github.com/ww2459856134-max/ZdjlAuto/releases/latest/download/update.json";
        manualSources.add("https://gh-proxy.com/" + relLatest + "?t=" + now);
        manualSources.add(relLatest + "?t=" + now);
        manualSources.add("doh://raw.githubusercontent.com/ww2459856134-max/ZdjlAuto/main/update.json");
        manualSources.add(RELEASES_ATOM_URL);
        for (String fallback : DEFAULT_SOURCES) {
            // 带 ?t= 的同路径源已存在时不再重复追加，避免同一 CDN 路径重复请求
            boolean dup = false;
            for (String existing : manualSources) {
                if (sourceKey(existing).equals(sourceKey(fallback))) { dup = true; break; }
            }
            if (!dup) manualSources.add(fallback);
        }
        if (manual) return manualSources;
        // 自动检查只取主源和一个备用源，减少请求和等待。
        List<String> automatic = new ArrayList<>();
        if (!configured.isEmpty()) automatic.add(configured);
        if (local.isFile()) automatic.add(local.getAbsolutePath());
        for (int i = 2; automatic.size() < 2 && i < manualSources.size(); i++) {
            String candidate = manualSources.get(i);
            if (!automatic.contains(candidate)) automatic.add(candidate);
        }
        // 即使 raw/update.json 还没有发布，也保证 GitHub Releases 回退源参与自动检查
        if (!automatic.contains(RELEASES_ATOM_URL)) automatic.add(RELEASES_ATOM_URL);
        List<String> filtered = new ArrayList<>();
        for (String source : automatic) if (!sourceBlacklisted(context, source)) filtered.add(source);
        if (filtered.isEmpty()) filtered = automatic;
        return filtered;
    }

    private static Release fetchRelease(Context context, String source) throws Exception {
        String body = source.startsWith("doh://")
                ? readTextViaDoh(context, source, MANIFEST_LIMIT)
                : readText(source, MANIFEST_LIMIT);
        String trimmed = body == null ? "" : body.trim();
        if (trimmed.startsWith("<")) {
            return parseAtomRelease(trimmed);
        }
        JSONObject outer = new JSONObject(body);
        JSONObject json = verifySignedManifest(outer);
        Release release = new Release();
        release.versionCode = json.getLong("versionCode");
        release.versionName = json.optString("versionName", String.valueOf(release.versionCode));
        release.compareCode = semanticCode(release.versionName, release.versionCode);
        String primary = json.optString("apkUrl", "");
        release.sha256 = json.getString("sha256").toLowerCase(Locale.ROOT);
        release.size = json.optLong("size", 0L);
        release.notes = json.optString("notes", "");
        release.channel = json.optString("channel", "stable");
        release.minVersionCode = json.optLong("minVersionCode", 0L);
        if (release.versionCode <= 0 || primary.isEmpty() || !release.sha256.matches("[0-9a-f]{64}")) {
            throw new Exception("更新清单格式不正确");
        }
        if (!primary.isEmpty()) release.apkUrls.add(resolveUrl(source, primary));
        JSONArray list = json.optJSONArray("apkUrls");
        if (list != null) {
            for (int i = 0; i < list.length(); i++) {
                String item = list.optString(i, "");
                if (item.isEmpty()) continue;
                String resolved = resolveUrl(source, item);
                if (!release.apkUrls.contains(resolved)) release.apkUrls.add(resolved);
            }
        }
        if (release.apkUrls.isEmpty()) throw new Exception("更新清单没有 APK 地址");
        release.apkUrl = release.apkUrls.get(0);
        release.manifestVersion = json.optInt("manifestVersion", 1);
        // patches 数组（manifestVersion 2）：多基线差量
        JSONArray patchArray = json.optJSONArray("patches");
        if (patchArray != null) {
            for (int i = 0; i < patchArray.length(); i++) {
                JSONObject p = patchArray.optJSONObject(i);
                if (p == null) continue;
                PatchInfo info = new PatchInfo();
                info.baseCode = p.optLong("baseCode", 0L);
                info.baseSha256 = p.optString("baseSha256", "").toLowerCase(Locale.ROOT);
                info.sha256 = p.optString("sha256", "").toLowerCase(Locale.ROOT);
                info.size = p.optLong("size", 0L);
                String patchPrimary = p.optString("url", "");
                if (!patchPrimary.isEmpty()) info.urls.add(resolveUrl(source, patchPrimary));
                JSONArray urls = p.optJSONArray("urls");
                if (urls != null) {
                    for (int j = 0; j < urls.length(); j++) {
                        String item = urls.optString(j, "");
                        if (item.isEmpty()) continue;
                        String resolved = resolveUrl(source, item);
                        if (!info.urls.contains(resolved)) info.urls.add(resolved);
                    }
                }
                if (info.baseCode > 0 && !info.sha256.isEmpty() && !info.baseSha256.isEmpty() && !info.urls.isEmpty()) {
                    release.patches.add(info);
                }
            }
        }
        // 旧清单（manifestVersion 1）的单 patch 字段：转成一条基线，保持向后兼容
        if (release.patches.isEmpty()) {
            String patchPrimary = json.optString("patchUrl", "");
            String patchSha = json.optString("patchSha256", "");
            long patchBase = json.optLong("patchBaseCode", 0L);
            String patchBaseSha = json.optString("patchBaseSha256", "");
            if (!patchPrimary.isEmpty() && !patchSha.isEmpty() && patchBase > 0 && !patchBaseSha.isEmpty()) {
                PatchInfo info = new PatchInfo();
                info.baseCode = patchBase;
                info.baseSha256 = patchBaseSha.toLowerCase(Locale.ROOT);
                info.sha256 = patchSha.toLowerCase(Locale.ROOT);
                info.size = json.optLong("patchSize", 0L);
                info.urls.add(resolveUrl(source, patchPrimary));
                JSONArray patchList = json.optJSONArray("patchUrls");
                if (patchList != null) {
                    for (int i = 0; i < patchList.length(); i++) {
                        String item = patchList.optString(i, "");
                        if (item.isEmpty()) continue;
                        String resolved = resolveUrl(source, item);
                        if (!info.urls.contains(resolved)) info.urls.add(resolved);
                    }
                }
                release.patches.add(info);
            }
        }
        return release;
    }

    /**
     * v2.37.135：ZdjlAuto 仓库尚未发布 update.json 时的 GitHub Releases 回退源。
     *
     * <p>解析 releases.atom 最新 entry 的版本号与更新说明，再去 expanded_assets
     * 页找 APK 资产地址。该来源没有清单里的版本码/SHA-256：版本比较用 semver，
     * 安装前的包名、versionCode 与 APK 签名证书校验仍然保留。
     */
    private static Release parseAtomRelease(String body) throws Exception {
        int start = body.indexOf("<entry>");
        int end = start < 0 ? -1 : body.indexOf("</entry>", start);
        if (start < 0 || end < 0) throw new Exception("暂无发布记录");
        String entry = body.substring(start, end);

        java.util.regex.Matcher titleMatcher = java.util.regex.Pattern.compile(
                "<title[^>]*>([\\s\\S]*?)</title>").matcher(entry);
        String title = titleMatcher.find() ? decodeXml(titleMatcher.group(1)).trim() : "";
        String link = "";
        java.util.regex.Matcher linkMatcher = java.util.regex.Pattern.compile(
                "<link[^>]*href=\"([^\"]+)\"").matcher(entry);
        if (linkMatcher.find()) link = linkMatcher.group(1);

        String versionName = null;
        java.util.regex.Matcher versionMatcher = java.util.regex.Pattern.compile(
                "(\\d+\\.\\d+\\.\\d+)").matcher(link + " " + title);
        if (versionMatcher.find()) versionName = versionMatcher.group(1);
        long compareCode = semanticCode(versionName, -1L);
        if (versionName == null || compareCode <= 0) throw new Exception("无法解析发布版本号");

        String notes = "";
        int contentStart = entry.indexOf("<content");
        if (contentStart >= 0) {
            int contentTagEnd = entry.indexOf('>', contentStart);
            int contentEnd = entry.indexOf("</content>", contentStart);
            if (contentTagEnd >= 0 && contentEnd > contentTagEnd) {
                String html = decodeXml(entry.substring(contentTagEnd + 1, contentEnd));
                try {
                    notes = android.text.Html.fromHtml(html,
                            android.text.Html.FROM_HTML_MODE_LEGACY).toString().trim();
                } catch (Throwable ignored) {
                    notes = html.replaceAll("<[^>]+>", " ").trim();
                }
            }
        }

        // 资产列表不在 releases.atom 里，GitHub 把它单独放在 expanded_assets 页
        String tag = link.isEmpty() ? "" : link.substring(link.lastIndexOf('/') + 1);
        String assetUrl = null;
        if (!tag.isEmpty()) {
            try {
                String assets = readText(
                        "https://github.com/ww2459856134-max/ZdjlAuto/releases/expanded_assets/" + tag,
                        256L * 1024L);
                java.util.regex.Matcher assetMatcher = java.util.regex.Pattern.compile(
                        "href=\"([^\"]*releases/download/[^\"]*?\\.apk[^\"]*)\"").matcher(assets);
                if (assetMatcher.find()) {
                    String href = assetMatcher.group(1);
                    assetUrl = href.startsWith("http") ? href : "https://github.com" + href;
                }
            } catch (Exception ignored) {
            }
        }
        if (assetUrl == null) throw new Exception("最新发布页没有可用 APK");

        Release release = new Release();
        release.versionName = versionName;
        release.compareCode = compareCode;
        // GitHub Release 未提供 Android versionCode；内部键与临时文件名使用 semver 映射值
        release.versionCode = compareCode;
        release.apkUrl = assetUrl;
        release.apkUrls.add(assetUrl);
        release.notes = notes;
        release.channel = "stable";
        release.manifestVersion = 1;
        release.sha256 = "";   // 该来源无哈希，verifyFile 会退化为 ZIP 结构校验
        return release;
    }

    private static String decodeXml(String text) {
        if (text == null) return "";
        return text.replace("&lt;", "<").replace("&gt;", ">")
                .replace("&quot;", "\"").replace("&#39;", "'")
                .replace("&#x27;", "'").replace("&amp;", "&");
    }

    /** 版本名 → 可比较的长整数（2.37.135 → 2037135）；解析失败回退 fallback。 */
    private static long semanticCode(String versionName, long fallback) {
        if (versionName != null) {
            java.util.regex.Matcher matcher = java.util.regex.Pattern.compile(
                    "(\\d{1,4})\\.(\\d{1,3})\\.(\\d{1,3})").matcher(versionName);
            if (matcher.find()) {
                try {
                    long major = Long.parseLong(matcher.group(1));
                    long minor = Long.parseLong(matcher.group(2));
                    long patch = Long.parseLong(matcher.group(3));
                    return major * 1_000_000L + minor * 1_000L + patch;
                } catch (Throwable ignored) {
                }
            }
        }
        return fallback;
    }

    private static long installedCompareCode(PackageInfo info) {
        long actual = Build.VERSION.SDK_INT >= 28
                ? info.getLongVersionCode() : info.versionCode;
        return semanticCode(info.versionName, actual);
    }

    /**
     * 清单可包含 payload + signature：有签名时用内置 ECDSA P-256 公钥验签。
     * ZdjlAuto 仓库当前发布的是普通 update.json（无签名），HTTPS 下载后仍会在
     * 安装前校验包名、versionCode、SHA-256 与 APK 签名证书；两种格式都接受。
     */
    private static JSONObject verifySignedManifest(JSONObject outer) throws Exception {
        String payloadText = outer.optString("payload", "");
        String signatureText = outer.optString("signature", "");
        if (payloadText.isEmpty() || signatureText.isEmpty()) {
            if (outer.has("versionCode") && outer.has("apkUrl") && outer.has("sha256")) {
                return outer;
            }
            throw new Exception("更新清单格式不正确");
        }
        byte[] payload = android.util.Base64.decode(payloadText, android.util.Base64.DEFAULT);
        byte[] signature = android.util.Base64.decode(signatureText, android.util.Base64.DEFAULT);
        Exception last = null;
        for (String keyB64 : UPDATE_PUBLIC_KEYS) {
            try {
                PublicKey key = KeyFactory.getInstance("EC").generatePublic(
                        new X509EncodedKeySpec(android.util.Base64.decode(keyB64, android.util.Base64.DEFAULT)));
                java.security.Signature verifier = java.security.Signature.getInstance("SHA256withECDSA");
                verifier.initVerify(key);
                verifier.update(payload);
                if (verifier.verify(signature)) return new JSONObject(new String(payload, StandardCharsets.UTF_8));
            } catch (Exception error) {
                last = error;
            }
        }
        throw last == null ? new Exception("更新清单签名校验失败") : new Exception("更新清单签名校验失败", last);
    }

    private static String resolveUrl(String source, String value) throws Exception {
        if (value.startsWith("http://") || value.startsWith("https://") || value.startsWith("file:")) return value;
        if (value.startsWith("/")) return new File(value).toURI().toString();
        if (!source.startsWith("http://") && !source.startsWith("https://") && !source.startsWith("file:")) {
            source = new File(source).toURI().toString();
        }
        return URI.create(source).resolve(value).toString();
    }

    private static final String[] DOH_SERVERS = {"https://223.5.5.5/resolve", "https://120.53.53.53/resolve"};

    /**
     * DoH 备援清单源：代理全挂 + DNS 污染的兜底通道。
     * 用阿里/腾讯 DoH（IP 直连，不走域名解析）拿 A 记录，带 SNI 直连拉清单，
     * 证书校验仍按原域名执行。格式：doh://<域名>/<路径>。
     */
    private static String readTextViaDoh(Context context, String source, long limit) throws Exception {
        String rest = source.substring("doh://".length());
        int slash = rest.indexOf('/');
        if (slash <= 0) throw new Exception("DoH 源格式不正确");
        String hostname = rest.substring(0, slash);
        String path = rest.substring(slash);
        Exception last = null;
        for (String server : DOH_SERVERS) {
            try {
                List<String> ips = dohResolve(server, hostname);
                diag(context, "doh resolve " + hostname + " => " + ips);
                for (String ip : ips) {
                    try {
                        return fetchByIp("https://" + ip + path, hostname, limit);
                    } catch (Exception error) {
                        last = error;
                        diag(context, "doh fetch failed ip=" + ip + " => " + error);
                    }
                }
            } catch (Exception error) {
                last = error;
                diag(context, "doh server failed: " + server + " => " + error);
            }
        }
        throw last == null ? new Exception("DoH 备援失败") : last;
    }

    private static List<String> dohResolve(String server, String hostname) throws Exception {
        HttpURLConnection http = (HttpURLConnection) new URL(server + "?name=" + hostname + "&type=A").openConnection();
        http.setConnectTimeout(3000);
        http.setReadTimeout(3000);
        http.setRequestProperty("Accept", "application/dns-json");
        int code = http.getResponseCode();
        if (code != 200) throw new Exception("DoH HTTP " + code);
        JSONObject json;
        try (InputStream in = new BufferedInputStream(http.getInputStream())) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int n;
            while ((n = in.read(buffer)) != -1) out.write(buffer, 0, n);
            json = new JSONObject(new String(out.toByteArray(), StandardCharsets.UTF_8));
        }
        List<String> ips = new ArrayList<>();
        JSONArray answers = json.optJSONArray("Answer");
        if (answers != null) {
            for (int i = 0; i < answers.length(); i++) {
                JSONObject a = answers.optJSONObject(i);
                if (a != null && a.optInt("type", 0) == 1) {
                    String data = a.optString("data", "");
                    if (data.matches("\\d+\\.\\d+\\.\\d+\\.\\d+")) ips.add(data);
                }
            }
        }
        if (ips.isEmpty()) throw new Exception("DoH 无 A 记录");
        return ips;
    }

    /** 直连 IP 拉文本：SNI 与证书校验均按原域名（自定义 SSL 工厂 + HostnameVerifier）。 */
    private static String fetchByIp(String ipUrl, String hostname, long limit) throws Exception {
        javax.net.ssl.HttpsURLConnection https = (javax.net.ssl.HttpsURLConnection) new URL(ipUrl).openConnection();
        https.setConnectTimeout(3000);
        https.setReadTimeout(3000);
        https.setInstanceFollowRedirects(true);
        https.setSSLSocketFactory(sniFactory(hostname));
        https.setHostnameVerifier((peer, session) -> hostname.equalsIgnoreCase(peer));
        https.setRequestProperty("Host", hostname);
        https.setRequestProperty("Cache-Control", "no-cache");
        int code = https.getResponseCode();
        if (code < 200 || code >= 300) {
            https.disconnect();
            throw new Exception("DoH 直连请求失败：HTTP " + code);
        }
        try (InputStream stream = new BufferedInputStream(https.getInputStream())) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int read;
            while ((read = stream.read(buffer)) != -1) {
                out.write(buffer, 0, read);
                if (out.size() > limit) throw new Exception("更新清单过大");
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static javax.net.ssl.SSLSocketFactory sniFactory(String hostname) {
        javax.net.ssl.SSLSocketFactory base = (javax.net.ssl.SSLSocketFactory) javax.net.ssl.SSLSocketFactory.getDefault();
        return new javax.net.ssl.SSLSocketFactory() {
            private void setSni(javax.net.ssl.SSLSocket socket) {
                try {
                    javax.net.ssl.SSLParameters p = socket.getSSLParameters();
                    p.setServerNames(java.util.Collections.singletonList(new javax.net.ssl.SNIHostName(hostname)));
                    socket.setSSLParameters(p);
                } catch (Throwable ignored) {
                }
            }

            @Override public Socket createSocket(Socket s, String host, int port, boolean autoClose) throws java.io.IOException {
                javax.net.ssl.SSLSocket socket = (javax.net.ssl.SSLSocket) base.createSocket(s, host, port, autoClose);
                setSni(socket);
                return socket;
            }

            @Override public String[] getDefaultCipherSuites() { return base.getDefaultCipherSuites(); }
            @Override public String[] getSupportedCipherSuites() { return base.getSupportedCipherSuites(); }

            @Override public Socket createSocket(String host, int port) throws java.io.IOException {
                javax.net.ssl.SSLSocket socket = (javax.net.ssl.SSLSocket) base.createSocket(host, port);
                setSni(socket);
                return socket;
            }

            @Override public Socket createSocket(String host, int port, java.net.InetAddress localHost, int localPort) throws java.io.IOException {
                javax.net.ssl.SSLSocket socket = (javax.net.ssl.SSLSocket) base.createSocket(host, port, localHost, localPort);
                setSni(socket);
                return socket;
            }

            @Override public Socket createSocket(java.net.InetAddress host, int port) throws java.io.IOException {
                javax.net.ssl.SSLSocket socket = (javax.net.ssl.SSLSocket) base.createSocket(host, port);
                setSni(socket);
                return socket;
            }

            @Override public Socket createSocket(java.net.InetAddress address, int port, java.net.InetAddress localAddress, int localPort) throws java.io.IOException {
                javax.net.ssl.SSLSocket socket = (javax.net.ssl.SSLSocket) base.createSocket(address, port, localAddress, localPort);
                setSni(socket);
                return socket;
            }
        };
    }

    private static String readText(String source, long limit) throws Exception {
        InputStream stream;
        if (source.startsWith("file:") || !source.contains("://")) {
            File file = source.startsWith("file:") ? new File(URI.create(source)) : new File(source);
            stream = new BufferedInputStream(new java.io.FileInputStream(file));
        } else {
            URLConnection connection = new URL(source).openConnection();
            connection.setConnectTimeout(3000);
            connection.setReadTimeout(3000);
            if (connection instanceof HttpURLConnection) {
                HttpURLConnection http = (HttpURLConnection) connection;
                http.setInstanceFollowRedirects(true);
                // 绕过 CDN 边缘缓存，保证点「检查更新」拿到的一定是新清单
                http.setRequestProperty("Cache-Control", "no-cache");
                http.setRequestProperty("Pragma", "no-cache");
                int code = http.getResponseCode();
                if (code < 200 || code >= 300) {
                    http.disconnect();
                    throw new Exception("更新清单请求失败：HTTP " + code);
                }
            }
            stream = new BufferedInputStream(connection.getInputStream());
        }
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int read;
            while ((read = stream.read(buffer)) != -1) {
                out.write(buffer, 0, read);
                if (out.size() > limit) throw new Exception("更新清单过大");
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } finally {
            stream.close();
        }
    }

    /**
     * 发现新版本弹窗（XGesture 风格）：版本对比胶囊（当前 → 最新）+
     * 分组更新说明卡片（## 新增/变更/修复，旧版扁平 notes 自动兼容）+
     * 内容区双按钮行（忽略此版本 / 立即更新）与底部链接（更新源 / GitHub 发布页）。
     */
    private static void showUpdateDialog(Activity activity, Release release, String source) {
        final AtomicReference<com.google.android.material.bottomsheet.BottomSheetDialog> sheetRef =
                new AtomicReference<>();
        Runnable dismiss = () -> {
            if (sheetRef.get() != null) sheetRef.get().dismiss();
        };
        View content = buildUpdateContent(activity, release, dismiss);
        sheetRef.set(showAsBottomSheet(activity, content, true));
    }

    /**
     * 底部弹出卡片容器（XGesture 原版形态）：从屏幕底部滑入的圆角顶卡片 + 拖拽条，
     * 替代居中的系统对话框，观感更现代。
     */
    private static com.google.android.material.bottomsheet.BottomSheetDialog showAsBottomSheet(Activity activity, View content, boolean cancelable) {
        return showAsBottomSheet(activity, content, cancelable, false);
    }

    /**
     * 底部弹出卡片容器：从屏幕底部滑入的圆角顶卡片 + 拖拽条。
     * autoPeek=true 时卡片高度随内容收缩（适合加载、失败提示等小卡片），否则占屏约 90%。
     */
    private static com.google.android.material.bottomsheet.BottomSheetDialog showAsBottomSheet(Activity activity, View content, boolean cancelable, boolean autoPeek) {
        com.google.android.material.bottomsheet.BottomSheetDialog sheet =
                new com.google.android.material.bottomsheet.BottomSheetDialog(activity);
        sheet.setCancelable(cancelable);
        sheet.setDismissWithAnimation(true);

        LinearLayout wrapper = new LinearLayout(activity);
        wrapper.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable background = new GradientDrawable();
        float radius = dp(activity, 24);
        background.setCornerRadii(new float[]{radius, radius, radius, radius, 0, 0, 0, 0});
        background.setColor(dimColor(activity, com.google.android.material.R.attr.colorSurface, 0xFFFFFFFF));
        wrapper.setBackground(background);
        wrapper.setPadding(dp(activity, 20), dp(activity, 12), dp(activity, 20), dp(activity, 20));

        // 顶部拖拽条
        View handle = new View_(activity);
        GradientDrawable handleBg = new GradientDrawable();
        handleBg.setCornerRadius(dp(activity, 2));
        handleBg.setColor(dimColor(activity, com.google.android.material.R.attr.colorOutlineVariant, 0x33999999));
        handle.setBackground(handleBg);
        LinearLayout.LayoutParams handleParams = new LinearLayout.LayoutParams(dp(activity, 36), dp(activity, 4));
        handleParams.gravity = Gravity.CENTER_HORIZONTAL;
        handleParams.bottomMargin = dp(activity, 16);
        wrapper.addView(handle, handleParams);

        wrapper.addView(content, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        sheet.setContentView(wrapper);
        sheet.show();
        if (autoPeek) {
            sheet.getBehavior().setPeekHeight(com.google.android.material.bottomsheet.BottomSheetBehavior.PEEK_HEIGHT_AUTO);
        } else {
            sheet.getBehavior().setPeekHeight(
                    Math.round(activity.getResources().getDisplayMetrics().heightPixels * 0.9f));
        }
        sheet.getBehavior().setState(com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED);
        return sheet;
    }

    /** XGesture 风格内容区：版本胶囊行 + 更新说明卡片 + GitHub 发布页入口。 */
    private static LinearLayout buildUpdateContent(Activity activity, Release release, Runnable onProceed) {
        int pad = dp(activity, 4);
        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(0, 0, 0, pad);

        // 版本对比胶囊行：当前版本 → 最新版本
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowParams.bottomMargin = dp(activity, 12);
        row.setLayoutParams(rowParams);
        TextView current = pill(activity, "当前 " + installedVersionName(activity),
                dimColor(activity, com.google.android.material.R.attr.colorSurfaceVariant, 0xFFEEEEEE),
                dimColor(activity, com.google.android.material.R.attr.colorOnSurfaceVariant, 0xFF666666), false);
        row.addView(current);
        TextView arrow = new TextView(activity);
        arrow.setText("→");
        arrow.setTextSize(14f);
        arrow.setTextColor(dimColor(activity, com.google.android.material.R.attr.colorOnSurfaceVariant, 0xFF999999));
        LinearLayout.LayoutParams arrowParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        arrowParams.setMargins(dp(activity, 8), 0, dp(activity, 8), 0);
        arrow.setLayoutParams(arrowParams);
        row.addView(arrow);
        row.addView(pill(activity, "最新 " + release.versionName,
                dimColor(activity, com.google.android.material.R.attr.colorPrimaryContainer, 0xFFD8E2FF),
                dimColor(activity, com.google.android.material.R.attr.colorOnPrimaryContainer, 0xFF101C3D), true));
        root.addView(row);

        // 更新说明 header
        TextView header = new TextView(activity);
        header.setText("更新说明");
        header.setTextSize(15f);
        header.setTypeface(null, android.graphics.Typeface.BOLD);
        header.setTextColor(dimColor(activity, com.google.android.material.R.attr.colorOnSurface, 0xFF212121));
        LinearLayout.LayoutParams headerParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        headerParams.bottomMargin = dp(activity, 6);
        header.setLayoutParams(headerParams);
        root.addView(header);

        // 说明卡片：分组渲染 + 高度上限 36% 屏高内滚动
        root.addView(buildNotesScroll(activity, release.notes), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // GitHub 发布页 / 更新源 链接行
        LinearLayout links = new LinearLayout(activity);
        links.setOrientation(LinearLayout.HORIZONTAL);
        links.setGravity(Gravity.CENTER_VERTICAL);
        TextView openRelease = new TextView(activity);
        openRelease.setText("GitHub 发布页");
        openRelease.setTextSize(13f);
        openRelease.setTextColor(dimColor(activity, androidx.appcompat.R.attr.colorPrimary, 0xFF335CFF));
        openRelease.setOnClickListener(v -> {
            try {
                activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(RELEASES_URL))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (Throwable ignored) {
            }
        });
        links.addView(openRelease);
        TextView dot = new TextView(activity);
        dot.setText("  ·  ");
        dot.setTextSize(13f);
        dot.setTextColor(dimColor(activity, com.google.android.material.R.attr.colorOnSurfaceVariant, 0xFF999999));
        links.addView(dot);
        TextView changeSource = new TextView(activity);
        changeSource.setText("更新源");
        changeSource.setTextSize(13f);
        changeSource.setTextColor(dimColor(activity, androidx.appcompat.R.attr.colorPrimary, 0xFF335CFF));
        changeSource.setOnClickListener(v -> showSourceDialog(activity));
        links.addView(changeSource);
        LinearLayout.LayoutParams linksParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        linksParams.setMargins(0, dp(activity, 10), 0, dp(activity, 4));
        root.addView(links, linksParams);

        // 底部动作区：忽略此版本（文本钮） + 立即更新（实心钮）并排
        LinearLayout actions = new LinearLayout(activity);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER_VERTICAL);
        TextView ignore = ghostButton(activity, "忽略此版本", () -> {
            prefs(activity).edit().putString(KEY_IGNORED, String.valueOf(release.compareCode)).apply();
            diag(activity, "update ignored: " + release.versionCode);
            Toast.makeText(activity, "已忽略 " + release.versionName
                    + "，此版本不再自动提醒（下个新版本会恢复）", Toast.LENGTH_LONG).show();
            if (onProceed != null) onProceed.run();
        });
        LinearLayout.LayoutParams ignoreParams = new LinearLayout.LayoutParams(0, dp(activity, 44), 1f);
        ignoreParams.rightMargin = dp(activity, 10);
        actions.addView(ignore, ignoreParams);
        com.google.android.material.button.MaterialButton update = new com.google.android.material.button.MaterialButton(activity);
        update.setText("立即更新");
        update.setTextSize(15f);
        update.setTypeface(null, android.graphics.Typeface.BOLD);
        update.setCornerRadius(dp(activity, 12));
        update.setOnClickListener(v -> {
            if (onProceed != null) onProceed.run();
            downloadAndInstall(activity, release);
        });
        actions.addView(update, new LinearLayout.LayoutParams(0, dp(activity, 44), 1f));
        root.addView(actions, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return root;
    }

    /** 更新说明卡片（公共）：分组渲染（主题色分组标题 + 中文序号条目），实底色，限高 36% 屏高内滚动。 */
    private static ScrollView buildNotesScroll(Activity activity, String notes) {
        int cardBg = dimColor(activity, com.google.android.material.R.attr.colorSurfaceVariant, 0xFFF0F0F0);
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(activity, 14), dp(activity, 12), dp(activity, 14), dp(activity, 12));
        GradientDrawable cardDrawable = new GradientDrawable();
        cardDrawable.setCornerRadius(dp(activity, 14));
        cardDrawable.setColor(cardBg);
        card.setBackground(cardDrawable);
        int index = 0;
        for (UpdateNotes.Group group : UpdateNotes.parse(notes)) {
            if (group.items.isEmpty()) continue;
            if (index > 0) {
                LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(1, dp(activity, 10));
                card.addView(new View_(activity), gap);
            }
            if (group.title != null && !group.title.isEmpty()) {
                TextView title = new TextView(activity);
                title.setText(group.title);
                title.setTextSize(13f);
                title.setTypeface(null, android.graphics.Typeface.BOLD);
                title.setTextColor(dimColor(activity, androidx.appcompat.R.attr.colorPrimary, 0xFF335CFF));
                LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                titleParams.bottomMargin = dp(activity, 6);
                title.setLayoutParams(titleParams);
                card.addView(title);
            }
            int itemIndex = 0;
            for (String item : group.items) {
                TextView itemText = new TextView(activity);
                itemText.setText(UpdateNotes.itemPrefix(++itemIndex) + item);
                itemText.setTextSize(14f);
                itemText.setLineSpacing(dp(activity, 3), 1f);
                itemText.setTextColor(dimColor(activity, com.google.android.material.R.attr.colorOnSurface, 0xFF212121));
                card.addView(itemText);
            }
            index++;
        }
        if (index == 0) {
            TextView empty = new TextView(activity);
            empty.setText("—");
            empty.setTextSize(14f);
            empty.setTextColor(dimColor(activity, com.google.android.material.R.attr.colorOnSurface, 0xFF212121));
            card.addView(empty);
        }
        ScrollView scroll = new ScrollView(activity) {
            @Override
            protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                int max = Math.round(getResources().getDisplayMetrics().heightPixels * 0.36f);
                super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(max, MeasureSpec.AT_MOST));
            }
        };
        scroll.addView(card);
        scroll.setVerticalScrollBarEnabled(false);
        return scroll;
    }

    /** 灰底胶囊文字按钮（次级动作）。 */
    private static TextView ghostButton(Context context, String text, Runnable onClick) {
        TextView view = new TextView(context);
        view.setText(text);
        view.setTextSize(15f);
        view.setGravity(Gravity.CENTER);
        view.setTextColor(dimColor(context, com.google.android.material.R.attr.colorOnSurfaceVariant, 0xFF666666));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(context, 12));
        bg.setColor(dimColor(context, com.google.android.material.R.attr.colorSurfaceVariant, 0xFFEEEEEE));
        view.setBackground(bg);
        view.setOnClickListener(v -> onClick.run());
        return view;
    }

    private static String installedVersionName(Context context) {
        try {
            return context.getPackageManager().getPackageInfo(context.getPackageName(), 0).versionName;
        } catch (Throwable error) {
            return "";
        }
    }

    /** 圆角胶囊：当前版本（灰）与最新版本（主题容器色加粗）。 */
    private static TextView pill(Context context, String text, int bgColor, int textColor, boolean bold) {
        TextView view = new TextView(context);
        view.setText(text);
        view.setTextSize(13f);
        view.setTextColor(textColor);
        if (bold) view.setTypeface(null, android.graphics.Typeface.BOLD);
        GradientDrawable background = new GradientDrawable();
        background.setCornerRadius(dp(context, 8));
        background.setColor(bgColor);
        view.setBackground(background);
        view.setPadding(dp(context, 10), dp(context, 5), dp(context, 10), dp(context, 5));
        return view;
    }

    private static int dimColor(Context context, int attr, int fallback) {
        try {
            return com.google.android.material.color.MaterialColors.getColor(context, attr, fallback);
        } catch (Throwable ignored) {
            return fallback;
        }
    }

    /** 「已是最新版本」弹窗（XGesture UpToDateContent 风格）：居中卡片布局 + 全宽确认按钮。 */
    private static void showUpToDateDialog(Activity activity, String versionName) {
        LinearLayout content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setGravity(Gravity.CENTER_HORIZONTAL);
        content.setPadding(0, dp(activity, 4), 0, 0);

        TextView checkMark = new TextView(activity);
        checkMark.setText("✓");
        checkMark.setTextSize(24f);
        checkMark.setTypeface(null, android.graphics.Typeface.BOLD);
        checkMark.setTextColor(dimColor(activity, androidx.appcompat.R.attr.colorPrimary, 0xFF43A047));
        checkMark.setGravity(Gravity.CENTER);
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        int accent = dimColor(activity, androidx.appcompat.R.attr.colorPrimary, 0xFF43A047);
        circle.setColor((accent & 0x00FFFFFF) | 0x1F000000);   // 主题色 12% 透明底
        checkMark.setBackground(circle);
        LinearLayout.LayoutParams checkParams = new LinearLayout.LayoutParams(dp(activity, 52), dp(activity, 52));
        checkParams.bottomMargin = dp(activity, 14);
        checkMark.setLayoutParams(checkParams);
        content.addView(checkMark);

        TextView title = new TextView(activity);
        title.setText("已是最新版本");
        title.setTextSize(16f);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        title.setTextColor(dimColor(activity, com.google.android.material.R.attr.colorOnSurface, 0xFF212121));
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        titleParams.gravity = Gravity.CENTER_HORIZONTAL;
        titleParams.bottomMargin = dp(activity, 10);
        title.setLayoutParams(titleParams);
        content.addView(title);

        // 版本胶囊：显式 wrap_content，避免竖向 LinearLayout 默认 MATCH_PARENT 拉成通栏
        TextView version = pill(activity, versionName,
                dimColor(activity, com.google.android.material.R.attr.colorSurfaceVariant, 0xFFEEEEEE),
                dimColor(activity, com.google.android.material.R.attr.colorOnSurfaceVariant, 0xFF666666), false);
        version.setPadding(dp(activity, 12), dp(activity, 6), dp(activity, 12), dp(activity, 6));
        LinearLayout.LayoutParams versionParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        versionParams.gravity = Gravity.CENTER_HORIZONTAL;
        versionParams.bottomMargin = dp(activity, 18);
        content.addView(version, versionParams);

        com.google.android.material.button.MaterialButton confirm = new com.google.android.material.button.MaterialButton(activity);
        confirm.setText("确定");
        confirm.setTextSize(15f);
        confirm.setTypeface(null, android.graphics.Typeface.BOLD);
        confirm.setCornerRadius(dp(activity, 12));
        LinearLayout.LayoutParams confirmParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 44));
        confirmParams.setMargins(0, 0, 0, dp(activity, 4));
        final AtomicReference<com.google.android.material.bottomsheet.BottomSheetDialog> sheetRef =
                new AtomicReference<>();
        confirm.setOnClickListener(v -> {
            if (sheetRef.get() != null) sheetRef.get().dismiss();
        });
        content.addView(confirm, confirmParams);
        sheetRef.set(showAsBottomSheet(activity, content, true));
    }

    /** 占位视图：用于分组间距（避免引入额外依赖）。 */
    private static final class View_ extends android.view.View {
        View_(Context context) {
            super(context);
        }
    }

    /** 强制升级：当前版本低于清单 minVersionCode 时弹不可取消的升级框。 */
    /** 强制升级（2284，底部卡片形态）：当前版本低于清单 minVersionCode，不可关闭、无法跳过。 */
    private static void showForceUpdateDialog(Activity activity, Release release) {
        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);

        // 标题 + 版本胶囊
        LinearLayout titleRow = new LinearLayout(activity);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(activity);
        title.setText("必须更新");
        title.setTextSize(18f);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        title.setTextColor(dimColor(activity, com.google.android.material.R.attr.colorOnSurface, 0xFF212121));
        titleRow.addView(title);
        TextView version = pill(activity, release.versionName,
                dimColor(activity, com.google.android.material.R.attr.colorPrimaryContainer, 0xFFD8E2FF),
                dimColor(activity, com.google.android.material.R.attr.colorOnPrimaryContainer, 0xFF101C3D), true);
        LinearLayout.LayoutParams versionParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        versionParams.leftMargin = dp(activity, 10);
        titleRow.addView(version, versionParams);
        LinearLayout.LayoutParams titleRowParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        titleRowParams.bottomMargin = dp(activity, 12);
        root.addView(titleRow, titleRowParams);

        // 说明：有 notes 走分组卡片，否则给默认文案
        if (release.notes.isEmpty()) {
            TextView empty = new TextView(activity);
            empty.setText("当前版本过低，必须更新后才能继续使用。");
            empty.setTextSize(14f);
            empty.setTextColor(dimColor(activity, com.google.android.material.R.attr.colorOnSurface, 0xFF212121));
            root.addView(empty, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        } else {
            root.addView(buildNotesScroll(activity, release.notes), new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        TextView tip = new TextView(activity);
        tip.setText("当前版本低于最低支持版本（" + release.minVersionCode + "），此更新无法跳过。");
        tip.setTextSize(13f);
        tip.setLineSpacing(dp(activity, 2), 1f);
        tip.setTextColor(dimColor(activity, com.google.android.material.R.attr.colorOnSurfaceVariant, 0xFF666666));
        LinearLayout.LayoutParams tipParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tipParams.setMargins(0, dp(activity, 10), 0, 0);
        root.addView(tip, tipParams);

        final AtomicReference<com.google.android.material.bottomsheet.BottomSheetDialog> sheetRef =
                new AtomicReference<>();
        com.google.android.material.button.MaterialButton update =
                new com.google.android.material.button.MaterialButton(activity);
        update.setText("立即更新");
        update.setTextSize(15f);
        update.setTypeface(null, android.graphics.Typeface.BOLD);
        update.setCornerRadius(dp(activity, 12));
        update.setOnClickListener(v -> {
            if (sheetRef.get() != null) sheetRef.get().dismiss();
            downloadAndInstall(activity, release);
        });
        LinearLayout.LayoutParams updateParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 46));
        updateParams.topMargin = dp(activity, 14);
        root.addView(update, updateParams);

        sheetRef.set(showAsBottomSheet(activity, root, false));
    }

    private static File updateFile(Context context, Release release) {
        File dir = new File(Environment.getExternalStorageDirectory(), "Download/ZdjlAuto");
        if (!dir.exists()) dir.mkdirs();
        File preferred = new File(dir, "update-" + release.versionCode + ".apk");
        if (dir.isDirectory() && dir.canWrite()) return preferred;
        File fallback = new File(context.getExternalFilesDir("updates"), "update-" + release.versionCode + ".apk");
        fallback.getParentFile().mkdirs();
        return fallback;
    }

    /** 下载进度视图（XGesture DownloadingContent 风格）：状态行 + 大号百分比 + 圆角粗进度条。 */
    private static final class DownloadProgressView extends LinearLayout {
        private final TextView status;
        private final TextView percent;
        private final View fill;
        private int progressValue;

        DownloadProgressView(Context context) {
            super(context);
            setOrientation(LinearLayout.VERTICAL);
            setPadding(dp(context, 8), dp(context, 4), dp(context, 8), dp(context, 4));
            // 状态行：说明文字居左 + 大号百分比居右（同一行，消除空行）
            LinearLayout statusRow = new LinearLayout(context);
            statusRow.setOrientation(LinearLayout.HORIZONTAL);
            statusRow.setGravity(Gravity.CENTER_VERTICAL);
            status = new TextView(context);
            status.setTextSize(14f);
            status.setTextColor(dimColor(context, com.google.android.material.R.attr.colorOnSurfaceVariant, 0xFF666666));
            statusRow.addView(status, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            percent = new TextView(context);
            percent.setTextSize(18f);
            percent.setTypeface(null, android.graphics.Typeface.BOLD);
            percent.setTextColor(dimColor(context, androidx.appcompat.R.attr.colorPrimary, 0xFF43A047));
            LinearLayout.LayoutParams percentParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            percentParams.leftMargin = dp(context, 12);
            statusRow.addView(percent, percentParams);
            addView(statusRow, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            FrameLayout track = new FrameLayout(context);
            GradientDrawable trackBg = new GradientDrawable();
            trackBg.setCornerRadius(dp(context, 5));
            trackBg.setColor(dimColor(context, com.google.android.material.R.attr.colorSurfaceVariant, 0xFFE0E0E0));
            track.setBackground(trackBg);
            fill = new View(context);
            GradientDrawable fillBg = new GradientDrawable();
            fillBg.setCornerRadius(dp(context, 5));
            fillBg.setColor(dimColor(context, androidx.appcompat.R.attr.colorPrimary, 0xFF43A047));
            fill.setBackground(fillBg);
            FrameLayout.LayoutParams fillParams = new FrameLayout.LayoutParams(
                    0, dp(context, 10));
            fillParams.gravity = Gravity.START | Gravity.CENTER_VERTICAL;
            fill.setLayoutParams(fillParams);
            track.addView(fill);
            LinearLayout.LayoutParams trackParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 10));
            trackParams.topMargin = dp(context, 12);
            addView(track, trackParams);
        }

        void setMax(int max) {
        }

        void setProgress(int value) {
            progressValue = Math.max(0, Math.min(100, value));
            percent.setText(progressValue + "%");
            applyFill();
        }

        void setMessage(CharSequence text) {
            status.setText(text);
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            applyFill();
        }

        private void applyFill() {
            int width = getWidth();
            if (width <= 0) return;
            FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) fill.getLayoutParams();
            params.width = (int) ((long) width * progressValue / 100);
            fill.setLayoutParams(params);
        }
    }

    private static void downloadAndInstall(Activity activity, Release release) {
        downloadAndInstall(activity, release, null);
    }

    private static void downloadAndInstall(Activity activity, Release release, String forcedSource) {
        File target = updateFile(activity, release);
        // .part 断点带版本号：跨版本的同名 .part 是旧文件的半截数据，续传必然 416
        File part = new File(target.getParentFile(),
                target.getName() + "." + release.versionCode + ".part");
        DownloadProgressView bar = new DownloadProgressView(activity);
        final AtomicBoolean cancelled = new AtomicBoolean(false);
        final AtomicReference<String> forced = new AtomicReference<>();
        final AtomicReference<String> currentSource = new AtomicReference<>("");
        // 换源支持：保存"当前正在下载的资源"的源列表，差分与全量路径各自设置，
        // 换源对话框据此展示（差分包的源列表 != APK 的源列表）
        final AtomicReference<List<String>> activeUrlsRef = new AtomicReference<>();
        // 下载进度底部卡片（2288）：标题 + 版本胶囊 + 进度视图 + 取消/换源按钮行，
        // 与其他更新弹窗形态统一（原为居中系统对话框）
        LinearLayout downloadCard = new LinearLayout(activity);
        downloadCard.setOrientation(LinearLayout.VERTICAL);
        LinearLayout downloadTitleRow = new LinearLayout(activity);
        downloadTitleRow.setOrientation(LinearLayout.HORIZONTAL);
        downloadTitleRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView downloadTitle = new TextView(activity);
        downloadTitle.setText("正在下载");
        downloadTitle.setTextSize(18f);
        downloadTitle.setTypeface(null, android.graphics.Typeface.BOLD);
        downloadTitle.setTextColor(dimColor(activity, com.google.android.material.R.attr.colorOnSurface, 0xFF212121));
        downloadTitleRow.addView(downloadTitle);
        TextView downloadVersion = pill(activity, release.versionName,
                dimColor(activity, com.google.android.material.R.attr.colorPrimaryContainer, 0xFFD8E2FF),
                dimColor(activity, com.google.android.material.R.attr.colorOnPrimaryContainer, 0xFF101C3D), true);
        LinearLayout.LayoutParams downloadVersionParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        downloadVersionParams.leftMargin = dp(activity, 10);
        downloadTitleRow.addView(downloadVersion, downloadVersionParams);
        LinearLayout.LayoutParams downloadTitleRowParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        downloadTitleRowParams.bottomMargin = dp(activity, 14);
        downloadCard.addView(downloadTitleRow, downloadTitleRowParams);
        downloadCard.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout downloadActions = new LinearLayout(activity);
        downloadActions.setOrientation(LinearLayout.HORIZONTAL);
        TextView cancelButton = ghostButton(activity, "取消", () -> cancelled.set(true));
        LinearLayout.LayoutParams cancelParams = new LinearLayout.LayoutParams(0, dp(activity, 44), 1f);
        cancelParams.rightMargin = dp(activity, 10);
        downloadActions.addView(cancelButton, cancelParams);
        downloadActions.addView(ghostButton(activity, "换源", () ->
                        showSourcePicker(activity, release, forced, cancelled, currentSource.get(), activeUrlsRef)),
                new LinearLayout.LayoutParams(0, dp(activity, 44), 1f));
        LinearLayout.LayoutParams downloadActionsParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        downloadActionsParams.topMargin = dp(activity, 14);
        downloadCard.addView(downloadActions, downloadActionsParams);
        android.app.Dialog progress = showAsBottomSheet(activity, downloadCard, false, true);
        Handler handler = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            try {
                if (target.isFile() && verifyFile(target, release)) {
                    handler.post(() -> { safeDismiss(progress); confirmInstall(activity, release, target); });
                    return;
                }
                if (target.isFile()) target.delete();
                diag(activity, "download start " + release.versionName + " urls=" + release.apkUrls.size());
                if (tryDelta(activity, release, target, bar, handler, progress, cancelled, forcedSource, currentSource, activeUrlsRef)) return;
                activeUrlsRef.set(null);
                cleanupOldUpdates(activity, release.versionCode);
                handler.post(() -> bar.setMessage("正在检测优质下载源…"));
                Exception lastError = null;
                List<String> rawUrls = release.apkUrls.isEmpty() ? java.util.Collections.singletonList(release.apkUrl) : release.apkUrls;
                List<String> urls;
                if (forcedSource != null) {
                    urls = new ArrayList<>();
                    urls.add(forcedSource);
                    for (String raw : rawUrls) if (!urls.contains(raw)) urls.add(raw);
                } else {
                    urls = rankSources(activity, rawUrls);
                }
                for (int i = 0; i < urls.size(); i++) {
                    String url = urls.get(i);
                    currentSource.set(url);
                    activeUrlsRef.set(urls);
                    try {
                        diag(activity, "download source " + (i + 1) + "/" + urls.size() + ": " + url);
                        downloadSource(release, url, target, part, bar, handler, progress, cancelled, urls.size());
                        if (release.size > 0 && target.length() != release.size) throw new Exception("APK 大小不正确");
                        if (!verifyFile(target, release)) throw new Exception("APK SHA-256 校验失败");
                        handler.post(() -> { safeDismiss(progress); confirmInstall(activity, release, target); });
                        return;
                    } catch (Exception error) {
                        lastError = error;
                        android.util.Log.e("ZdjlUpdate", "update error", error);
                        diag(activity, "download source failed: " + url + " => " + error);
                        if (cancelled.get() && forced.get() != null) {
                            final String next = forced.get();
                            forced.set(null);
                            cancelled.set(false);
                            handler.post(() -> { safeDismiss(progress); downloadAndInstall(activity, release, next); });
                            return;
                        }
                        if (cancelled.get()) throw error;
                    }
                }
                throw lastError == null ? new Exception("没有可用的下载地址") : lastError;
            } catch (Exception error) {
                android.util.Log.e("ZdjlUpdate", "update error", error);
                diag(activity, "download all failed: " + error);
                if (target.isFile() && !verifyFile(target, release)) target.delete();
                final String next = forced.get();
                handler.post(() -> {
                    safeDismiss(progress);
                    if (next != null) {
                        downloadAndInstall(activity, release, next);
                    } else if (cancelled.get()) {
                        Toast.makeText(activity, "已取消，断点已保留", Toast.LENGTH_SHORT).show();
                    } else {
                        new MaterialAlertDialogBuilder(activity)
                                .setTitle("下载失败")
                                .setMessage((error.getMessage() == null ? error.toString() : error.getMessage()) + "\n\n已保留断点，下次重试会继续下载。")
                                .setPositiveButton("确定", null)
                                .show();
                    }
                });
            }
        }, "app-update-download").start();
    }

    private static void showSourcePicker(Activity activity, Release release, AtomicReference<String> forced, AtomicBoolean cancelled, String current, AtomicReference<List<String>> activeUrlsRef) {
        // 优先展示"当前正在下载的资源"的源列表：差分下载中是差分包的源，全量时是 APK 的源
        List<String> active = activeUrlsRef != null ? activeUrlsRef.get() : null;
        List<String> urls = (active != null && !active.isEmpty()) ? new ArrayList<>(active)
                : (release.apkUrls.isEmpty() ? java.util.Collections.singletonList(release.apkUrl) : new ArrayList<>(release.apkUrls));
        final AlertDialog[] dialogRef = new AlertDialog[1];
        android.widget.LinearLayout list = new android.widget.LinearLayout(activity);
        list.setOrientation(android.widget.LinearLayout.VERTICAL);
        int pad = dp(activity, 20);
        list.setPadding(pad, dp(activity, 4), pad, dp(activity, 4));
        android.widget.TextView header = new android.widget.TextView(activity);
        header.setText("点击一个源立即切换，已下载的断点会保留");
        header.setTextSize(13f);
        header.setPadding(0, 0, 0, dp(activity, 6));
        header.setTextColor(themeColor(activity, android.R.attr.textColorSecondary, 0xFF757575));
        list.addView(header);
        List<android.widget.TextView> rows = new ArrayList<>();
        java.util.Map<String, Long> speeds = new java.util.HashMap<>();
        for (String url : urls) {
            speeds.put(url, cachedProbeSpeed(activity, url));
            android.widget.TextView row = new android.widget.TextView(activity);
            row.setTextSize(16f);
            row.setTextColor(themeColor(activity, android.R.attr.textColorPrimary, 0xFF212121));
            row.setPadding(0, dp(activity, 12), 0, dp(activity, 12));
            row.setBackgroundResource(selectableBackground(activity));
            row.setText(sourceRowText(url, speeds.get(url), current));
            row.setOnClickListener(v -> {
                forced.set(url);
                cancelled.set(true);
                if (dialogRef[0] != null) dialogRef[0].dismiss();
            });
            rows.add(row);
            list.addView(row);
        }
        android.widget.ScrollView scroll = new android.widget.ScrollView(activity);
        scroll.addView(list);
        AlertDialog dialog = new MaterialAlertDialogBuilder(activity)
                .setTitle("选择下载源")
                .setView(scroll)
                .setNegativeButton("取消", null)
                .setNeutralButton("测速", null)
                .create();
        dialogRef[0] = dialog;
        dialog.show();
        android.widget.Button testButton = dialog.getButton(android.content.DialogInterface.BUTTON_NEUTRAL);
        if (testButton != null) {
            testButton.setOnClickListener(v -> {
                testButton.setEnabled(false);
                testButton.setText("测速中…");
                new Thread(() -> {
                    List<RankedSource> stats = rankSourceStats(activity, urls, true);
                    java.util.Map<String, Long> result = new java.util.HashMap<>();
                    for (RankedSource stat : stats) result.put(stat.url, stat.ok ? stat.speedScore() : 0L);
                    activity.runOnUiThread(() -> {
                        for (int i = 0; i < urls.size(); i++) rows.get(i).setText(sourceRowText(urls.get(i), result.getOrDefault(urls.get(i), 0L), current));
                        testButton.setEnabled(true);
                        testButton.setText("测速");
                    });
                }, "update-source-test").start();
            });
        }
    }

    private static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    private static int themeColor(Context context, int attr, int fallback) {
        try {
            android.util.TypedValue value = new android.util.TypedValue();
            if (context.getTheme().resolveAttribute(attr, value, true) && value.resourceId != 0) {
                return androidx.core.content.ContextCompat.getColor(context, value.resourceId);
            }
        } catch (Throwable ignored) {
        }
        return fallback;
    }

    private static int selectableBackground(Context context) {
        try {
            android.util.TypedValue value = new android.util.TypedValue();
            if (context.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, value, true)) return value.resourceId;
        } catch (Throwable ignored) {
        }
        return 0;
    }

    private static String sourceRowText(String url, long speed, String current) {
        StringBuilder text = new StringBuilder(hostLabel(url));
        if (url.equals(current)) text.append("  ·  当前");
        text.append("\n");
        if (url.startsWith("file:") || !url.contains("://")) {
            text.append("本地文件");
        } else if (speed > 0) {
            text.append(formatSpeed(speed));
        } else {
            text.append("未测速");
        }
        return text.toString();
    }

    private static String formatSpeed(long bytesPerSecond) {
        if (bytesPerSecond >= 1024L * 1024L) return String.format(Locale.ROOT, "%.1f MB/s", bytesPerSecond / 1048576.0);
        return String.format(Locale.ROOT, "%.0f KB/s", bytesPerSecond / 1024.0);
    }

    private static long cachedProbeSpeed(Context context, String url) {
        if (url.startsWith("file:") || !url.contains("://")) return -1L;
        String key = probeKey(context, url);
        SharedPreferences p = prefs(context);
        long ts = p.getLong(key + ":ts", 0L);
        long score = p.getLong(key + ":score", 0L);
        if (ts > 0 && score > 0 && System.currentTimeMillis() - ts < PROBE_CACHE_MS) return score;
        return -1L;
    }

    private static class RankedSource {
        final String url;
        final long durationMs;
        final long bytes;
        final boolean ok;
        RankedSource(String url, long durationMs, long bytes, boolean ok) {
            this.url = url; this.durationMs = durationMs; this.bytes = bytes; this.ok = ok;
        }
        long speedScore() { return durationMs <= 0 ? Long.MAX_VALUE : bytes * 1000L / durationMs; }
    }

    private static List<String> rankSources(Activity activity, List<String> urls) {
        List<RankedSource> stats = rankSourceStats(activity, urls, false);
        List<String> ranked = new ArrayList<>();
        for (RankedSource source : stats) ranked.add(source.url);
        diag(activity, "source ranking picked=" + (ranked.isEmpty() ? "-" : ranked.get(0)));
        return ranked;
    }

    /** 并行探测所有源，按真实吞吐量排序；force 为 true 时忽略缓存。 */
    private static List<RankedSource> rankSourceStats(Context context, List<String> urls, boolean force) {
        if (urls.isEmpty()) return new ArrayList<>();
        ExecutorService pool = Executors.newFixedThreadPool(Math.min(5, urls.size()));
        List<Future<RankedSource>> futures = new ArrayList<>();
        try {
            for (String url : urls) futures.add(pool.submit(() -> probeSource(context, url, force)));
            List<RankedSource> good = new ArrayList<>();
            List<RankedSource> bad = new ArrayList<>();
            long deadline = System.currentTimeMillis() + 3500L;
            for (Future<RankedSource> future : futures) {
                try {
                    long remain = Math.max(1L, deadline - System.currentTimeMillis());
                    RankedSource result = future.get(remain, TimeUnit.MILLISECONDS);
                    if (result != null && result.ok) good.add(result); else if (result != null) bad.add(result);
                } catch (Exception ignored) {
                    future.cancel(true);
                }
            }
            good.sort((a, b) -> Long.compare(b.speedScore(), a.speedScore()));
            List<RankedSource> result = new ArrayList<>(good);
            result.addAll(bad);
            for (String url : urls) {
                boolean exists = false;
                for (RankedSource source : result) if (source.url.equals(url)) { exists = true; break; }
                if (!exists) result.add(new RankedSource(url, 1, 0, false));
            }
            StringBuilder log = new StringBuilder();
            for (RankedSource source : result) log.append(" ").append(source.ok ? source.speedScore() / 1024L + "KB/s" : "FAIL");
            diag(context, "source ranking" + log + " total=" + result.size());
            return result;
        } catch (Throwable error) {
            android.util.Log.e("ZdjlUpdate", "update error", error);
            List<RankedSource> fallback = new ArrayList<>();
            for (String url : urls) fallback.add(new RankedSource(url, 1, 0, false));
            return fallback;
        } finally {
            pool.shutdownNow();
        }
    }

    private static String probeKey(Context context, String url) {
        return "probe:" + networkKey(context) + ":" + Integer.toHexString(url.hashCode());
    }

    private static String networkKey(Context context) {
        try {
            ConnectivityManager manager = context.getSystemService(ConnectivityManager.class);
            Network network = manager == null ? null : manager.getActiveNetwork();
            if (network == null) return "offline";
            NetworkCapabilities caps = manager.getNetworkCapabilities(network);
            String type = caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ? "wifi"
                    : caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ? "mobile" : "other";
            LinkProperties properties = manager.getLinkProperties(network);
            return type + ":" + (properties == null ? "" : properties.getInterfaceName());
        } catch (Throwable ignored) {
            return "unknown";
        }
    }

    private static RankedSource probeSource(Context context, String url, boolean force) {
        String key = probeKey(context, url);
        SharedPreferences p = prefs(context);
        long cacheTime = p.getLong(key + ":ts", 0L);
        long cacheScore = p.getLong(key + ":score", 0L);
        long now = System.currentTimeMillis();
        if (!force && cacheTime > 0) {
            if (cacheScore > 0 && now - cacheTime < PROBE_CACHE_MS) return new RankedSource(url, 1000L, cacheScore, true);
            if (cacheScore == 0 && now - cacheTime < PROBE_FAIL_MS) return new RankedSource(url, 1L, 0L, false);
        }
        long start = System.currentTimeMillis();
        int totalRead = 0;
        try {
            if (url.startsWith("file:") || !url.contains("://")) {
                File file = url.startsWith("file:") ? new File(URI.create(url)) : new File(url);
                return new RankedSource(url, 1, file.isFile() ? 1 : 0, file.isFile());
            }
            byte[] buffer = new byte[256 * 1024];
            URLConnection connection = new URL(url).openConnection();
            connection.setConnectTimeout(PROBE_TIMEOUT_MS);
            connection.setReadTimeout(PROBE_TIMEOUT_MS);
            if (connection instanceof HttpURLConnection) {
                HttpURLConnection http = (HttpURLConnection) connection;
                http.setInstanceFollowRedirects(true);
                http.setRequestProperty("Range", "bytes=0-" + (buffer.length - 1));
                http.setRequestProperty("Accept-Encoding", "identity");
                http.setRequestProperty("User-Agent", "ZdjlAuto-Updater/1.0");
                int code = http.getResponseCode();
                if (code != 200 && code != 206) {
                    p.edit().putLong(key + ":score", 0L).putLong(key + ":ts", now).apply();
                    return new RankedSource(url, 1, 0, false);
                }
                try (InputStream input = http.getInputStream()) {
                    int n;
                    while (totalRead < buffer.length && (n = input.read(buffer, totalRead, Math.min(8192, buffer.length - totalRead))) != -1) {
                        totalRead += n;
                    }
                }
            } else {
                connection.connect();
                try (InputStream input = connection.getInputStream()) {
                    int n;
                    while (totalRead < buffer.length && (n = input.read(buffer, totalRead, Math.min(8192, buffer.length - totalRead))) != -1) {
                        totalRead += n;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        long duration = Math.max(1L, System.currentTimeMillis() - start);
        long score = totalRead * 1000L / duration;
        p.edit().putLong(key + ":score", totalRead > 0 ? score : 0L).putLong(key + ":ts", now).apply();
        return new RankedSource(url, duration, totalRead, totalRead > 0);
    }


    /**
     * 差量更新：遍历清单 patches 基线列表，找到已装版本 == baseCode 且本机 base.apk SHA-256 匹配的
     * 基线后，下载增量包并 bspatch 合成，SHA-256 验证通过即进入安装；基线不匹配继续找下一条，
     * 全部失败或无匹配基线则回退全量下载。
     */
    private static boolean tryDelta(Activity activity, Release release, File target, DownloadProgressView bar, Handler handler,
                                    android.app.Dialog progress, AtomicBoolean cancelled, String forcedSource,
                                    AtomicReference<String> currentSource, AtomicReference<List<String>> activeUrlsRef) {
        if (release.patches.isEmpty()) return false;
        // 用户在差分下载期间换源到 APK 源（不属于任何差分包）→ 按用户意愿走全量
        if (forcedSource != null && release.patches.stream().noneMatch(p -> p.urls.contains(forcedSource))) {
            diag(activity, "delta skip: forced source not a patch url");
            return false;
        }
        long installed = installVersion(activity);
        File baseApk = new File(activity.getApplicationInfo().sourceDir);
        if (!baseApk.isFile()) return false;
        // 筛出基线匹配的候选（基线版本相同且本机安装包摘要待逐条校验）
        List<PatchInfo> candidates = new ArrayList<>();
        for (PatchInfo info : release.patches) {
            if (info.baseCode == installed && info.sha256 != null && !info.sha256.isEmpty()
                    && info.baseSha256 != null && !info.baseSha256.isEmpty() && !info.urls.isEmpty()) {
                candidates.add(info);
            }
        }
        if (candidates.isEmpty()) {
            diag(activity, "delta skip: no base match, installed=" + installed
                    + " bases=" + baseCodes(release.patches));
            return false;
        }
        RuntimeException pending = null;
        for (PatchInfo info : candidates) {
            try {
                if (applyOnePatch(activity, release, info, baseApk, target, bar, handler, progress, cancelled, forcedSource, currentSource, activeUrlsRef)) return true;
            } catch (RuntimeException error) {
                if (cancelled.get()) throw error;
                pending = error;
            }
        }
        diag(activity, "delta all failed => " + (pending == null ? "no usable base" : pending.getMessage()) + "，回退全量下载");
        return false;
    }

    private static String baseCodes(List<PatchInfo> patches) {
        StringBuilder sb = new StringBuilder();
        for (PatchInfo info : patches) {
            if (sb.length() > 0) sb.append(',');
            sb.append(info.baseCode);
        }
        return sb.length() == 0 ? "-" : sb.toString();
    }

    /** 对单条基线执行下载 + 合成 + 校验；成功进入安装流程并返回 true，失败抛异常交由上层回退。 */
    private static boolean applyOnePatch(Activity activity, Release release, PatchInfo info, File baseApk, File target,
                                         DownloadProgressView bar, Handler handler, android.app.Dialog progress, AtomicBoolean cancelled,
                                         String forcedSource, AtomicReference<String> currentSource,
                                         AtomicReference<List<String>> activeUrlsRef) {
        try {
            // 差分包自己的源列表暴露给换源对话框；用户 forced 的源若属于此列表则置顶
            activeUrlsRef.set(info.urls);
            List<String> sourceUrls = new ArrayList<>(info.urls);
            if (forcedSource != null && sourceUrls.contains(forcedSource)) {
                sourceUrls.remove(forcedSource);
                sourceUrls.add(0, forcedSource);
            }
            handler.post(() -> bar.setMessage("正在校验本机安装包…"));
            if (!digestFile(baseApk).equalsIgnoreCase(info.baseSha256)) {
                diag(activity, "delta skip: base apk sha mismatch base=" + info.baseCode);
                return false;
            }
            File patchFile = new File(target.getParentFile(), "update-" + info.baseCode + ".patch");
            File patchPart = new File(patchFile.getParentFile(), patchFile.getName() + ".part");
            if (patchFile.isFile()) patchFile.delete();
            // 差量路径也走并行测速排序（2307）：全量下载早已有 rankSources，但差量之前是按
            // 清单顺序尝试——群友实测（米14/安卓17）第一个源 gh-proxy.com 只有 0.06MB/s 且不断流，
            // 一直挂住不动。与全量一致：先并行探测排序，快源优先
            handler.post(() -> bar.setMessage("正在检测优质下载源…"));
            List<String> rankedUrls = forcedSource != null ? sourceUrls : rankSources(activity, sourceUrls);
            activeUrlsRef.set(rankedUrls);
            Exception lastError = null;
            for (int i = 0; i < rankedUrls.size(); i++) {
                String url = rankedUrls.get(i);
                final int srcNo = i + 1;
                final int srcTotal = rankedUrls.size();
                try {
                    if (cancelled.get()) throw new Exception("已取消");
                    currentSource.set(url);
                    handler.post(() -> bar.setMessage("发现差量更新，正在下载增量包（源 " + srcNo + "/" + srcTotal + "）…"));
                    diag(activity, "delta download base=" + info.baseCode + " " + srcNo + "/" + srcTotal + ": " + url);
                    downloadWithResume(url, patchPart, info.size, bar, handler, progress, cancelled, srcTotal);
                    if (info.size > 0 && patchPart.length() != info.size) throw new Exception("差量包大小不正确");
                    if (!digestFile(patchPart).equalsIgnoreCase(info.sha256)) {
                        patchPart.delete();   // 内容损坏，断点无意义，下个源重新下载
                        throw new Exception("差量包 SHA-256 校验失败");
                    }
                    moveToTarget(patchPart, patchFile);
                    handler.post(() -> bar.setMessage("正在合成新版本…"));
                    File deltaOut = new File(target.getParentFile(), target.getName() + ".delta");
                    BsPatch.apply(baseApk, patchFile, deltaOut);
                    boolean ok = (release.size <= 0 || deltaOut.length() == release.size)
                            && digestFile(deltaOut).equalsIgnoreCase(release.sha256);
                    if (!ok) throw new Exception("合成结果校验失败");
                    moveToTarget(deltaOut, target);
                    diag(activity, "delta ok: base=" + info.baseCode + " " + patchFile.getName());
                    cleanupOldUpdates(activity, release.versionCode);
                    handler.post(() -> { safeDismiss(progress); confirmInstall(activity, release, target); });
                    return true;
                } catch (Exception error) {
                    lastError = error;
                    diag(activity, "delta source failed: " + url + " => " + error);
                    if (cancelled.get()) throw error instanceof RuntimeException ? (RuntimeException) error : new RuntimeException(error);
                }
            }
            diag(activity, "delta base=" + info.baseCode + " all sources failed => " + lastError);
            return false;
        } catch (RuntimeException error) {
            throw error;
        } catch (Exception error) {
            throw new RuntimeException(error);
        }
    }

    /** 支持断点续传的下载（差量包用）：.part 保留断点，源间切换零成本续传。 */
    private static void downloadWithResume(String url, File part, long expectedSize, DownloadProgressView bar, Handler handler,
                                           android.app.Dialog progress, AtomicBoolean cancelled, int sourceCount) throws Exception {
        long have = 0L;
        if (part.isFile()) {
            have = part.length();
            if (expectedSize > 0 && have > expectedSize) {
                part.delete();
                have = 0L;
            }
        }
        InputStream input;
        boolean append = false;
        URLConnection connection = new URL(url).openConnection();
        connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
        connection.setReadTimeout(READ_TIMEOUT_MS);
        connection.setRequestProperty("Accept-Encoding", "identity");
        connection.setRequestProperty("User-Agent", "ZdjlAuto-Updater/1.0");
        if (connection instanceof HttpURLConnection) {
            HttpURLConnection http = (HttpURLConnection) connection;
            http.setInstanceFollowRedirects(true);
            if (have > 0) http.setRequestProperty("Range", "bytes=" + have + "-");
            int code = http.getResponseCode();
            if (code == 416) {
                if (expectedSize > 0 && have == expectedSize) return;   // 断点已完整
                // 断点对应的是旧版本/旧文件的半截数据，续传无意义：删掉从头下载
                part.delete();
                downloadWithResume(url, part, expectedSize, bar, handler, progress, cancelled, sourceCount);
                return;
            }
            if (code == 206) {
                append = true;
            } else if (code == 200) {
                append = false;
                have = 0L;
            } else {
                throw new Exception("差量包下载失败：HTTP " + code);
            }
            input = http.getInputStream();
        } else {
            connection.connect();
            input = connection.getInputStream();
            have = 0L;
            append = false;
        }
        OutputStream out = new BufferedOutputStream(new FileOutputStream(part, append));
        copyWithProgress(input, out, have, expectedSize, bar, handler, progress, hostLabel(url), cancelled, sourceCount);
        if (expectedSize > 0 && part.length() != expectedSize) throw new Exception("差量包大小不正确，已下载 " + part.length() + "/" + expectedSize);
    }

    private static String digestFile(File file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream input = new BufferedInputStream(new java.io.FileInputStream(file))) {
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = input.read(buffer)) != -1) digest.update(buffer, 0, read);
        }
        StringBuilder sb = new StringBuilder();
        for (byte b : digest.digest()) sb.append(String.format("%02x", b));
        return sb.toString();
    }

    /** 清理 Download/ZdjlAuto 中版本号不等于 keepCode 的历史 update-*.{apk,patch} 文件。 */
    static void cleanupOldUpdates(Context context, long keepCode) {
        try {
            File dir = new File(Environment.getExternalStorageDirectory(), "Download/ZdjlAuto");
            File[] files = dir.listFiles();
            if (files == null) return;
            for (File file : files) {
                String name = file.getName();
                if (!name.startsWith("update-")) continue;
                String digits = name.substring(7);
                int dot = digits.indexOf('.');
                if (dot > 0) digits = digits.substring(0, dot);
                try {
                    if (Long.parseLong(digits) != keepCode) file.delete();
                } catch (NumberFormatException ignored) {
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static void downloadSource(Release release, String url, File target, File part, DownloadProgressView bar, Handler handler, android.app.Dialog progress, AtomicBoolean cancelled, int sourceCount) throws Exception {
        boolean local = url.startsWith("file:") || !url.contains("://");
        if (part.isFile() && release.size > 0 && part.length() >= release.size) {
            if (verifyFile(part, release)) {
                moveToTarget(part, target);
                return;
            }
            part.delete();
        }
        String sourceLabel = hostLabel(url);
        if (local) {
            File source = url.startsWith("file:") ? new File(URI.create(url)) : new File(url);
            if (!source.isFile()) throw new Exception("本地更新文件不存在：" + source);
            if (source.getCanonicalPath().equals(part.getCanonicalPath())) throw new Exception("本地更新文件路径冲突");
            long total = release.size > 0 ? release.size : source.length();
            InputStream input = new BufferedInputStream(new FileInputStream(source));
            OutputStream out = new BufferedOutputStream(new FileOutputStream(part));
            copyWithProgress(input, out, 0, total, bar, handler, progress, sourceLabel, cancelled, sourceCount);
            if (release.size > 0 && part.length() != release.size) throw new Exception("APK 大小不正确");
            moveToTarget(part, target);
            return;
        }
        long have = part.isFile() ? part.length() : 0L;
        HttpURLConnection http = null;
        InputStream input;
        boolean append = false;
        URLConnection connection = new URL(url).openConnection();
        connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
        connection.setReadTimeout(READ_TIMEOUT_MS);
        if (connection instanceof HttpURLConnection) {
            http = (HttpURLConnection) connection;
            http.setInstanceFollowRedirects(true);
            http.setRequestProperty("Accept-Encoding", "identity");
            http.setRequestProperty("User-Agent", "ZdjlAuto-Updater/1.0");
            if (have > 0) http.setRequestProperty("Range", "bytes=" + have + "-");
            int code = http.getResponseCode();
            if (code == 416) {
                if (release.size > 0 && have == release.size) {
                    if (verifyFile(part, release)) { moveToTarget(part, target); return; }
                }
                // 断点对应的是旧版本/旧文件的半截数据（版本升级后同名 .part 已失配）：
                // 删掉从头下载，不再抛错保留坏断点
                part.delete();
                downloadSource(release, url, target, part, bar, handler, progress, cancelled, sourceCount);
                return;
            }
            if (code == 206) {
                String range = http.getHeaderField("Content-Range");
                if (range == null || !range.startsWith("bytes " + have + "-")) {
                    throw new Exception("断点范围不匹配：" + range);
                }
                append = true;
            } else if (code == 200) {
                append = false;
                have = 0L;
            } else {
                throw new Exception("APK 下载失败：HTTP " + code);
            }
            input = http.getInputStream();
        } else {
            connection.connect();
            input = connection.getInputStream();
            have = 0L;
            append = false;
        }
        OutputStream out = new BufferedOutputStream(new FileOutputStream(part, append));
        copyWithProgress(input, out, have, release.size, bar, handler, progress, sourceLabel, cancelled, sourceCount);
        if (release.size > 0 && part.length() != release.size) throw new Exception("APK 大小不正确，已下载 " + part.length() + "/" + release.size);
        moveToTarget(part, target);
    }

    private static String hostLabel(String url) {
        try {
            if (url.startsWith("file:") || !url.contains("://")) return "本地文件";
            String host = new URL(url).getHost();
            if (host != null && host.startsWith("192.168.")) return "局域网 " + host;
            return host == null ? url : host;
        } catch (Throwable ignored) {
            return url;
        }
    }

    private static final long STALL_MS = 10_000L;
    private static final long STALL_BYTES = 256L * 1024L;

    private static void copyWithProgress(InputStream input, OutputStream output, long done, long total, DownloadProgressView bar, Handler handler, android.app.Dialog progress, String sourceLabel, AtomicBoolean cancelled, int sourceCount) throws Exception {
        long lastPosted = 0;
        long lastTime = System.currentTimeMillis();
        long sessionStart = lastTime;
        long startBytes = done;
        long stallBytes = done;
        long stallTime = lastTime;
        try (input; output) {
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = input.read(buffer)) != -1) {
                if (cancelled != null && cancelled.get()) throw new Exception("已取消");
                output.write(buffer, 0, read);
                done += read;
                long now = System.currentTimeMillis();
                // 停滞检测：10 秒内累计进度不足 256KB 视为滴流卡死，抛出后由上层切下一源（断点保留）
                if (done - stallBytes >= STALL_BYTES) {
                    stallBytes = done;
                    stallTime = now;
                } else if (now - stallTime >= STALL_MS) {
                    throw new Exception("下载停滞超过 10 秒（源 " + sourceLabel + "），自动切换");
                }
                // 慢速切源（2307）：停滞检测只抓"完全不动"的源，慢速滴流（如 gh-proxy.com 0.06MB/s）
                // 不会触发。有备选源时，会话已传 ≥512KB 且平均速率 <80KB/s → 主动切下一源（断点保留）
                long sessionBytes = done - startBytes;
                long sessionMs = now - sessionStart;
                if (sourceCount > 1 && sessionBytes >= 512 * 1024 && sessionMs >= 12_000L
                        && sessionBytes * 1000L / Math.max(1L, sessionMs) < 80L * 1024L) {
                    throw new Exception("下载源速度过低（" + sourceLabel + " " + sessionBytes * 1000L / Math.max(1L, sessionMs) / 1024L + "KB/s），自动切换");
                }
                if (done - lastPosted >= 256 * 1024 || now - lastTime >= 600) {
                    lastPosted = done;
                    lastTime = now;
                    int percent = total > 0 ? (int) Math.min(100, done * 100 / total) : 0;
                    double seconds = Math.max(0.001, (now - sessionStart) / 1000.0);
                    double speed = (done - startBytes) / 1048576.0 / seconds;
                    final long finalDone = done;
                    final int finalPercent = percent;
                    final double finalSpeed = speed;
                    handler.post(() -> {
                        bar.setProgress(finalPercent);
                        long remain = finalSpeed > 0 && total > finalDone ? (long) ((total - finalDone) / 1048576.0 / finalSpeed) : 0L;
                        bar.setMessage(String.format(Locale.ROOT, "%s · %.1f / %.1f MB · %.2f MB/s · 剩余 %d:%02d", sourceLabel, finalDone / 1048576.0, total / 1048576.0, finalSpeed, remain / 60, remain % 60));
                    });
                }
            }
        }
    }

    private static void moveToTarget(File part, File target) throws Exception {
        if (target.exists()) target.delete();
        if (!part.renameTo(target)) {
            try (InputStream input = new FileInputStream(part); OutputStream out = new FileOutputStream(target)) {
                byte[] buffer = new byte[64 * 1024];
                int read;
                while ((read = input.read(buffer)) != -1) out.write(buffer, 0, read);
            }
            part.delete();
        }
    }

    private static boolean verifyFile(File file, Release release) {
        try {
            if (!file.isFile() || file.length() <= 0) return false;
            if (release.size > 0 && file.length() != release.size) return false;
            if (release.sha256 == null || release.sha256.isEmpty()) {
                // GitHub Releases 回退源没有清单哈希：至少校验 ZIP 结构完整，
                // 安装前 confirmInstall 仍会校验包名、versionCode 与签名证书。
                try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(file)) {
                    return zip.getEntry("AndroidManifest.xml") != null
                            && zip.getEntry("classes.dex") != null;
                }
            }
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (InputStream input = new BufferedInputStream(new java.io.FileInputStream(file))) {
                byte[] buffer = new byte[64 * 1024];
                int read;
                while ((read = input.read(buffer)) != -1) digest.update(buffer, 0, read);
            }
            StringBuilder sb = new StringBuilder();
            for (byte b : digest.digest()) sb.append(String.format("%02x", b));
            return sb.toString().equalsIgnoreCase(release.sha256);
        } catch (Exception error) {
            android.util.Log.e("ZdjlUpdate", "update error", error);
            return false;
        }
    }

    /**
     * v2.37.135：适配 ZdjlAuto 的安装链路——Shizuku 走应用自己的
     * ShizukuClick 用户服务 execCmd，Root 走 su；均失败或不可用时回落系统安装器。
     */
    private static void confirmInstall(Activity activity, Release release, File file) {
        PackageManager pm = activity.getPackageManager();
        PackageInfo archive;
        try {
            archive = pm.getPackageArchiveInfo(file.getAbsolutePath(), PackageManager.GET_ACTIVITIES);
        } catch (Throwable error) {
            archive = null;
        }
        if (archive == null || !activity.getPackageName().equals(archive.packageName)) {
            Toast.makeText(activity, "更新包不是自动精灵，已取消", Toast.LENGTH_LONG).show();
            return;
        }
        try {
            PackageInfo installedInfo = pm.getPackageInfo(activity.getPackageName(), 0);
            long installedCode = Build.VERSION.SDK_INT >= 28 ? installedInfo.getLongVersionCode() : installedInfo.versionCode;
            long archiveCode = Build.VERSION.SDK_INT >= 28 ? archive.getLongVersionCode() : archive.versionCode;
            if (archiveCode <= installedCode) {
                Toast.makeText(activity, "更新包版本不高于当前版本，已取消", Toast.LENGTH_LONG).show();
                return;
            }
        } catch (Throwable ignored) {
        }
        if (!sameSignature(activity, file)) {
            Toast.makeText(activity, "更新包签名不一致，已取消", Toast.LENGTH_LONG).show();
            return;
        }
        boolean shizukuReady = isShizukuReady(activity);
        boolean rootReady = !shizukuReady && isRootAvailable();

        // 下载完成后自动安装：SHA-256 与签名校验已通过，开关开启且
        // Shizuku/Root 可用时跳过确认弹窗直接静默安装；否则走下方确认卡片。
        if (isAutoInstall(activity) && shizukuReady) {
            Toast.makeText(activity, "下载完成，正在通过 Shizuku 静默安装…", Toast.LENGTH_LONG).show();
            installViaShizuku(activity, release, file);
            return;
        }
        if (isAutoInstall(activity) && rootReady) {
            Toast.makeText(activity, "下载完成，正在静默安装…", Toast.LENGTH_LONG).show();
            installSilent(activity, release, file);
            return;
        }

        String primaryText;
        String secondaryText = null;
        String tip;
        Runnable primaryAction;
        Runnable secondaryAction = null;
        if (shizukuReady) {
            primaryText = "Shizuku 安装";
            primaryAction = () -> installViaShizuku(activity, release, file);
            secondaryText = "系统安装";
            secondaryAction = () -> installSystem(activity, file);
            tip = "可通过 Shizuku 静默安装（推荐），也可以打开系统安装器。";
        } else if (rootReady) {
            primaryText = "静默安装";
            primaryAction = () -> installSilent(activity, release, file);
            secondaryText = "系统安装";
            secondaryAction = () -> installSystem(activity, file);
            tip = "可通过超级用户（Shizuku/Root）静默安装，失败时自动回退系统安装器。";
        } else {
            primaryText = "系统安装";
            primaryAction = () -> installSystem(activity, file);
            tip = "将打开系统安装界面，请确认安装。";
            if (com.zdjl.auto.shizuku.ShizukuClick.shizukuAlive())
                tip += "\n检测到 Shizuku，但尚未连接或未授权，可先在「我的」页 Shizuku 行授权后再试。";
        }

        final AtomicReference<com.google.android.material.bottomsheet.BottomSheetDialog> sheetRef =
                new AtomicReference<>();
        Runnable dismiss = () -> {
            if (sheetRef.get() != null) sheetRef.get().dismiss();
        };
        View content = buildInstallContent(activity, release, tip,
                primaryText, secondaryText, primaryAction, secondaryAction, dismiss);
        sheetRef.set(showAsBottomSheet(activity, content, true));
    }
    /**
     * 安装确认内容区（2283，底部卡片形态）：标题「安装新版本」+ 版本胶囊 +
     * 分组更新说明卡片 + 安装方式提示 + 主按钮（实心全宽）/ 次级动作与取消（灰底胶囊并排）。
     */
    private static LinearLayout buildInstallContent(Activity activity, Release release, String tip,
            String primaryText, String secondaryText, Runnable primaryAction, Runnable secondaryAction,
            Runnable dismiss) {
        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);

        // 标题 + 版本胶囊
        LinearLayout titleRow = new LinearLayout(activity);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(activity);
        title.setText("安装新版本");
        title.setTextSize(18f);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        title.setTextColor(dimColor(activity, com.google.android.material.R.attr.colorOnSurface, 0xFF212121));
        titleRow.addView(title);
        TextView version = pill(activity, release.versionName,
                dimColor(activity, com.google.android.material.R.attr.colorPrimaryContainer, 0xFFD8E2FF),
                dimColor(activity, com.google.android.material.R.attr.colorOnPrimaryContainer, 0xFF101C3D), true);
        LinearLayout.LayoutParams versionParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        versionParams.leftMargin = dp(activity, 10);
        titleRow.addView(version, versionParams);
        LinearLayout.LayoutParams titleRowParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        titleRowParams.bottomMargin = dp(activity, 12);
        root.addView(titleRow, titleRowParams);

        // 更新说明 header + 分组卡片
        TextView header = new TextView(activity);
        header.setText("更新说明");
        header.setTextSize(15f);
        header.setTypeface(null, android.graphics.Typeface.BOLD);
        header.setTextColor(dimColor(activity, com.google.android.material.R.attr.colorOnSurface, 0xFF212121));
        LinearLayout.LayoutParams headerParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        headerParams.bottomMargin = dp(activity, 6);
        root.addView(header, headerParams);
        root.addView(buildNotesScroll(activity, release.notes), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 安装方式提示
        TextView tipText = new TextView(activity);
        tipText.setText(tip);
        tipText.setTextSize(13f);
        tipText.setLineSpacing(dp(activity, 2), 1f);
        tipText.setTextColor(dimColor(activity, com.google.android.material.R.attr.colorOnSurfaceVariant, 0xFF666666));
        LinearLayout.LayoutParams tipParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tipParams.setMargins(0, dp(activity, 10), 0, 0);
        root.addView(tipText, tipParams);

        // 主按钮：实心全宽
        com.google.android.material.button.MaterialButton primary =
                new com.google.android.material.button.MaterialButton(activity);
        primary.setText(primaryText);
        primary.setTextSize(15f);
        primary.setTypeface(null, android.graphics.Typeface.BOLD);
        primary.setCornerRadius(dp(activity, 12));
        primary.setOnClickListener(v -> {
            dismiss.run();
            primaryAction.run();
        });
        LinearLayout.LayoutParams primaryParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 46));
        primaryParams.topMargin = dp(activity, 14);
        root.addView(primary, primaryParams);

        // 次级动作（系统安装）与取消：灰底胶囊并排
        if (secondaryText != null) {
            LinearLayout row = new LinearLayout(activity);
            row.setOrientation(LinearLayout.HORIZONTAL);
            TextView secondary = ghostButton(activity, secondaryText, () -> {
                dismiss.run();
                secondaryAction.run();
            });
            LinearLayout.LayoutParams secondaryParams = new LinearLayout.LayoutParams(0, dp(activity, 44), 1f);
            secondaryParams.rightMargin = dp(activity, 10);
            row.addView(secondary, secondaryParams);
            row.addView(ghostButton(activity, "取消", dismiss),
                    new LinearLayout.LayoutParams(0, dp(activity, 44), 1f));
            LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rowParams.topMargin = dp(activity, 10);
            root.addView(row, rowParams);
        } else {
            TextView cancel = ghostButton(activity, "取消", dismiss);
            LinearLayout.LayoutParams cancelParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(activity, 44));
            cancelParams.topMargin = dp(activity, 10);
            root.addView(cancel, cancelParams);
        }
        return root;
    }

    /** 应用自己的 Shizuku 用户服务是否已授权并连接。 */
    private static boolean isShizukuReady(Context context) {
        try {
            if (!com.zdjl.auto.shizuku.ShizukuClick.shizukuAlive()) return false;
            if (rikka.shizuku.Shizuku.checkSelfPermission() != 0) return false;
            if (com.zdjl.auto.shizuku.ShizukuClick.ready()) return true;
            com.zdjl.auto.shizuku.ShizukuClick.ensure(context.getApplicationContext());
            long deadline = System.currentTimeMillis() + 1500L;
            while (!com.zdjl.auto.shizuku.ShizukuClick.ready()
                    && System.currentTimeMillis() < deadline) {
                try {
                    Thread.sleep(80L);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            return com.zdjl.auto.shizuku.ShizukuClick.ready();
        } catch (Throwable error) {
            return false;
        }
    }

    /** 通过 ZdjlAuto 的 Shizuku 用户服务执行命令，返回 stdout（含 stderr 便于诊断）。 */
    private static String shizukuExec(Activity activity, String cmd) throws Exception {
        if (!isShizukuReady(activity)) throw new Exception("Shizuku 未授权或不可用");
        String[] result = com.zdjl.auto.shizuku.ShizukuClick.execCmd(
                new String[]{"sh", "-c", cmd});
        if (result == null) throw new Exception("Shizuku 命令执行失败");
        String out = result.length > 0 && result[0] != null ? result[0] : "";
        String err = result.length > 1 && result[1] != null ? result[1] : "";
        return err.trim().isEmpty() ? out : out + "\n" + err;
    }

    private static void installViaShizuku(Activity activity, Release release, File file) {
        long before = installVersion(activity);
        new Thread(() -> {
            boolean ok = false;
            StringBuilder log = new StringBuilder();
            try {
                String path = file.getAbsolutePath().replace("'", "'\\''");
                String tmp = "/data/local/tmp/zdjl-update.apk";
                String[] commands = {
                        "cp '" + path + "' '" + tmp + "' && pm install -r --user 0 '" + tmp + "'",
                        "pm install -r --user 0 '" + path + "'",
                        "cp '" + path + "' '" + tmp + "' && cmd package install -r --user 0 '" + tmp + "'",
                };
                for (String cmd : commands) {
                    String output = shizukuExec(activity, cmd);
                    log.append(output).append("\n");
                    Thread.sleep(1000L);
                    long shellVersion = installedVersionViaShizuku(activity);
                    long localVersion = installVersion(activity);
                    if (shellVersion > before || localVersion > before
                            || output.toLowerCase(Locale.ROOT).contains("success")) {
                        ok = true;
                        break;
                    }
                }
            } catch (Throwable error) {
                android.util.Log.e("ZdjlUpdate", "shizuku install error", error);
                log.append(error).append("\n");
            }
            final boolean installed = ok;
            final String message = log.toString().trim();
            activity.runOnUiThread(() -> {
                if (installed) {
                    Toast.makeText(activity, "Shizuku 安装成功，正在重启应用", Toast.LENGTH_LONG).show();
                    new Handler(Looper.getMainLooper()).postDelayed(
                            () -> android.os.Process.killProcess(android.os.Process.myPid()), 1500L);
                } else {
                    showShizukuFailure(activity, file, message);
                }
            });
        }, "app-update-shizuku").start();
    }

    private static long installedVersionViaShizuku(Activity activity) {
        try {
            String output = shizukuExec(activity,
                    "dumpsys package " + activity.getPackageName() + " | grep versionCode | head -1");
            int index = output.indexOf("versionCode=");
            if (index < 0) return -1L;
            int start = index + "versionCode=".length();
            int end = start;
            while (end < output.length() && Character.isDigit(output.charAt(end))) end++;
            return Long.parseLong(output.substring(start, end));
        } catch (Throwable error) {
            return -1L;
        }
    }

    private static void showShizukuFailure(Activity activity, File file, String message) {
        String detail = message == null || message.trim().isEmpty() ? "系统没有完成安装。" : message.trim();
        if (detail.length() > 3000) detail = detail.substring(0, 3000) + "…";
        String manufacturer = Build.MANUFACTURER == null ? "" : Build.MANUFACTURER.toLowerCase(Locale.ROOT);
        if (manufacturer.contains("vivo") || manufacturer.contains("iqoo")) {
            detail += "\n\nVivo/OriginOS 可能会拦截 Shizuku shell 安装。请到开发者选项开启「USB安装」和「USB调试（安全设置）」；如果 Shizuku 没有以 root 启动，需要 root 才能绕过系统安装器。";
        }
        if (activity.isFinishing() || activity.isDestroyed()) return;
        new com.zdjl.auto.ui.GlassDialogBuilder(activity)
                .setTitle("Shizuku 安装未生效")
                .setMessage(detail + "\n\n可以改用系统安装器继续。")
                .setPositiveButton("系统安装", (dialog, which) -> installSystem(activity, file))
                .setNegativeButton("取消", null)
                .show();
    }

    private static Boolean rootAvailableCache;

    /** 判断 su 是否可用（只探测一次；超时/未授权视为不可用，不阻塞下载流程）。 */
    private static boolean isRootAvailable() {
        Boolean cached = rootAvailableCache;
        if (cached != null) return cached;
        boolean ok = false;
        Process process = null;
        try {
            process = Runtime.getRuntime().exec(new String[]{"su", "-c", "id"});
            if (process.waitFor(1200L, TimeUnit.MILLISECONDS)) {
                String out = readProcessOutput(process.getInputStream());
                ok = process.exitValue() == 0 && out.contains("uid=0");
            }
        } catch (Throwable ignored) {
        } finally {
            if (process != null) {
                try { process.destroy(); } catch (Throwable ignored) {}
            }
        }
        rootAvailableCache = ok;
        return ok;
    }

    private static String readProcessOutput(InputStream input) {
        try (InputStream in = input) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[1024];
            int read;
            while ((read = in.read(buffer)) != -1) out.write(buffer, 0, read);
            return out.toString("UTF-8");
        } catch (Throwable error) {
            return "";
        }
    }
    private static boolean sameSignature(Context context, File apk) {
        try {
            PackageManager pm = context.getPackageManager();
            int flags = Build.VERSION.SDK_INT >= 28 ? PackageManager.GET_SIGNING_CERTIFICATES : PackageManager.GET_SIGNATURES;
            PackageInfo current = pm.getPackageInfo(context.getPackageName(), flags);
            PackageInfo archive = pm.getPackageArchiveInfo(apk.getAbsolutePath(), flags);
            if (archive == null) return false;
            Set<String> a = signerHashes(current);
            Set<String> b = signerHashes(archive);
            return !a.isEmpty() && a.equals(b);
        } catch (Throwable error) {
            android.util.Log.e("ZdjlUpdate", "update error", error);
            return false;
        }
    }

    private static Set<String> signerHashes(PackageInfo info) throws Exception {
        Set<String> result = new HashSet<>();
        Signature[] signatures = null;
        if (Build.VERSION.SDK_INT >= 28 && info.signingInfo != null) {
            SigningInfo signing = info.signingInfo;
            signatures = signing.hasMultipleSigners() ? signing.getApkContentsSigners() : signing.getSigningCertificateHistory();
        } else if (info.signatures != null) {
            signatures = info.signatures;
        }
        if (signatures == null) return result;
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        for (Signature signature : signatures) {
            byte[] hash = digest.digest(signature.toByteArray());
            StringBuilder sb = new StringBuilder();
            for (byte b : hash) sb.append(String.format("%02x", b));
            result.add(sb.toString());
        }
        return result;
    }

    private static void installSilent(Activity activity, Release release, File file) {
        long before = installVersion(activity);
        new Thread(() -> {
            boolean ok = false;
            String output = "";
            Process process = null;
            try {
                String path = file.getAbsolutePath().replace("'", "'\\''");
                String cmd = "cp '" + path + "' '/data/local/tmp/zdjl-update.apk' && "
                        + "pm install -r /data/local/tmp/zdjl-update.apk";
                process = Runtime.getRuntime().exec(new String[]{"su", "-c", cmd});
                String out = readProcessOutput(process.getInputStream());
                String err = readProcessOutput(process.getErrorStream());
                process.waitFor();
                output = out + (err.trim().isEmpty() ? "" : "\n" + err);
                Thread.sleep(1200L);
                long after = installVersion(activity);
                ok = after > before;
            } catch (Throwable error) {
                android.util.Log.e("ZdjlUpdate", "silent install error", error);
                output = error.toString();
            } finally {
                if (process != null) {
                    try { process.destroy(); } catch (Throwable ignored) {}
                }
            }
            final boolean installed = ok;
            final String message = output;
            activity.runOnUiThread(() -> {
                if (installed) {
                    Toast.makeText(activity, "更新已安装，正在重启应用", Toast.LENGTH_LONG).show();
                    new Handler(Looper.getMainLooper()).postDelayed(
                            () -> android.os.Process.killProcess(android.os.Process.myPid()), 1500L);
                } else {
                    Toast.makeText(activity, "静默安装未生效，改用系统安装器", Toast.LENGTH_LONG).show();
                    diag(activity, "silent install failed: " + message);
                    installSystem(activity, file);
                }
            });
        }, "app-update-install").start();
    }
    static long installVersion(Context context) {
        try {
            PackageInfo info = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
            return Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode;
        } catch (Throwable error) {
            return -1L;
        }
    }

    private static void installSystem(Activity activity, File file) {
        if (Build.VERSION.SDK_INT >= 26 && !activity.getPackageManager().canRequestPackageInstalls()) {
            try {
                activity.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + activity.getPackageName())));
                Toast.makeText(activity, "请允许自动精灵安装未知应用后再试", Toast.LENGTH_LONG).show();
            } catch (Throwable error) {
                Toast.makeText(activity, "无法打开安装权限设置", Toast.LENGTH_LONG).show();
            }
            return;
        }
        try {
            Uri uri = FileProvider.getUriForFile(activity, activity.getPackageName() + ".file_provider", file);
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(uri, "application/vnd.android.package-archive");
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            intent.setClipData(android.content.ClipData.newRawUri("apk", uri));
            activity.startActivity(intent);
        } catch (Throwable error) {
            android.util.Log.e("ZdjlUpdate", "update error", error);
            Toast.makeText(activity, "无法打开安装器：" + error, Toast.LENGTH_LONG).show();
        }
    }
}
