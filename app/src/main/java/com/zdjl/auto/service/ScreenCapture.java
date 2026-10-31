package com.zdjl.auto.service;

import com.zdjl.auto.util.Prefs;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.Display;
import android.view.Surface;

/**
 * MediaProjection 截屏管理器：图片识别取屏的唯一入口。
 *
 * <p>Android 14（targetSdk 34）硬性要求：调用 {@code getMediaProjection()} 前，
 * 必须已有一个 {@code foregroundServiceType="mediaProjection"} 的前台服务在运行
 * （且 {@code startForeground} 已被调用）。因此授权流程为：
 * <ol>
 *   <li>授权中转页弹出系统录屏授权对话框；</li>
 *   <li>用户允许后 {@link #requestStart} 以前台服务方式启动内部类
 *       {@link CaptureService}，resultCode/resultData 走 extras 传递；</li>
 *   <li>服务 {@code onStartCommand} 先 {@code startForeground(type=MEDIA_PROJECTION)}，
 *       再回调 {@link #handleProjection} 拿 MediaProjection 并挂 VirtualDisplay；</li>
 *   <li>此后任意线程调 {@link #capture()} 取当前屏幕位图。</li>
 * </ol>
 *
 * <p>帧缓存策略：屏幕静止时 VirtualDisplay 不会持续出帧，
 * {@link ImageReader#acquireLatestImage()} 会返回 null，
 * 此时直接返回上一次成功截取的位图（同一帧内容一致）。
 *
 * <p><b>v2.3.1 关键修正（图片识别"满分却点错位置"的真根因）</b>：
 * 早期版本 {@link #freshCapture()} 在拿不到新帧时会静默退回 {@code sCache}。
 * 而 {@code sCache} 可能是**设置模板对话框时代的旧帧**——那帧画面里
 * 正好含有模板缩略图（就是模板图片本身），于是 NCC 把模板跟自己的副本
 * 比出 1.0 满分，命中坐标也就是对话框缩略图的位置，与真实桌面图标无关。
 * 表现即"识别 100 分但准星打在别处、且两次运行落点还不同"。
 * 现在 {@code freshCapture()} 拿不到新帧时**重建 VirtualDisplay 再试一轮**，
 * 仍失败则**返回 null**，绝不把旧帧冒充当前屏幕。
 */
public final class ScreenCapture {

    private static final String CHANNEL_ID = "zdjl_screen_capture";
    private static final int NOTIF_ID = 0x2201;

    private static MediaProjection sProjection;
    private static ImageReader sReader;
    private static VirtualDisplay sDisplay;
    private static int sWidth;
    private static int sHeight;
    private static Bitmap sCache;
    private static final Handler sHandler = new Handler(Looper.getMainLooper());

    /**
     * 最近一次 {@link #freshCapture()} 是否成功拿到"新鲜帧"。
     * false 表示截屏链路当前不可信（帧可能陈旧），调用方应放弃本次识别。
     */
    public static volatile boolean lastFrameFresh;
    /** 最近一次成功刷新帧的时间戳（uptimeMillis），0 表示从未成功。 */
    public static volatile long lastFreshTimeMs;
    private ScreenCapture() {
    }

    /** 投影是否已就绪（可直接 capture）。 */
    public static synchronized boolean isReady() {
        return sReader != null || accessibilityAvailable();
    }

    /** v2.35.60 录屏投影本身是否就绪（不含无障碍回退）。 */
    public static synchronized boolean projectionReady() {
        return sReader != null && sDisplay != null && sProjection != null;
    }

    // ------------------------------------------------------------ 取图模式

    /** 取图模式：录屏（MediaProjection，连续取图快，需录屏授权）。 */
    public static final int MODE_PROJECTION = 1;
    /** 取图模式：无障碍截图（Android 11+ takeScreenshot，无需录屏授权，单次较慢）。 */
    public static final int MODE_ACCESSIBILITY = 2;


    /** 当前取图模式（默认录屏）。 */
    public static int getCaptureMode(Context ctx) {
        return Prefs.of(ctx, Prefs.SETTINGS)
                .getInt("capture_mode", MODE_PROJECTION);
    }

    public static void setCaptureMode(Context ctx, int mode) {
        Prefs.of(ctx, Prefs.SETTINGS).edit()
                .putInt("capture_mode", mode).putBoolean("capture_mode_asked", true)
                .apply();
    }

    public static boolean isModeAsked(Context ctx) {
        return Prefs.of(ctx, Prefs.SETTINGS)
                .getBoolean("capture_mode_asked", false);
    }

    /** 无障碍截图是否可用（Android 11+ 且无障碍服务已连接）。 */
    public static boolean accessibilityAvailable() {
        return Build.VERSION.SDK_INT >= 30 && ZdjlAccessibilityService.isConnected();
    }

    /** 取图模式名（设置页/面板显示用）。 */
    public static String modeName(Context ctx) {
        return getCaptureMode(ctx) == MODE_ACCESSIBILITY
                ? "截图模式" : "录屏模式";
    }

    /** 取图模式选择对话框（自绘选项按钮，兼容选项列表不渲染的 ROM；点击即生效）。 */
    public static void showModePicker(android.content.Context act, Runnable onChosen) {
        boolean accOk = accessibilityAvailable();
        int cur = getCaptureMode(act);
        float density = act.getResources().getDisplayMetrics().density;
        int pad = Math.round(20 * density);
        int dp4 = Math.round(4 * density);
        int dp8 = Math.round(8 * density);
        int dp10 = Math.round(10 * density);
        int dp14 = Math.round(14 * density);
        int dp1 = Math.max(1, Math.round(density));

        android.widget.LinearLayout box = new android.widget.LinearLayout(act);
        box.setOrientation(android.widget.LinearLayout.VERTICAL);
        box.setPadding(pad, dp8, pad, dp4);

        String[] names = {"截图模式", "录屏模式"};
        String[] descs = {
                "使用无障碍截图 · 无需录屏授权，页面更新较慢"
                        + (accOk ? "" : "\n当前不可用：需 Android 11+ 并开启无障碍服务"),
                "连续取图更快 · 每次重新开启需系统授权"
        };
        int[] modes = {MODE_ACCESSIBILITY, MODE_PROJECTION};
        for (int i = 0; i < modes.length; i++) {
            final int mode = modes[i];
            android.widget.TextView row = new android.widget.TextView(act);
            row.setText((cur == mode ? "✓ " : "　") + names[i] + "\n"
                    + "　" + descs[i].replace("\n", "\n　"));
            row.setTextSize(13);
            row.setLineSpacing(0, 1.15f);
            row.setPadding(dp14, dp10, dp14, dp10);
            android.graphics.drawable.GradientDrawable bg =
                    new android.graphics.drawable.GradientDrawable();
            bg.setColor(cur == mode ? 0x1A2D7DFA : 0xFFF2F3F5);
            bg.setCornerRadius(dp10);
            bg.setStroke(dp1, cur == mode ? 0xFF2D7DFA : 0xFFE0E0E0);
            row.setBackground(bg);
            row.setTextColor(0xDE000000);
            android.widget.LinearLayout.LayoutParams lp =
                    new android.widget.LinearLayout.LayoutParams(
                            android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                            android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) {
                lp.topMargin = dp10;
            }
            // G13: 此处不再注册 setOnClickListener——对话框构建完成后
            // 下方的统一注册会覆盖它（且多了 dlg.dismiss()），原双注册是死代码。
            box.addView(row, lp);
        }

        android.app.AlertDialog dlg = new android.app.AlertDialog.Builder(act,
                android.R.style.Theme_DeviceDefault_Light_Dialog_Alert)
                .setTitle("选择取图模式")
                .setView(box)
                .setNegativeButton("取消", null)
                .show();
        // 点击卡片：生效 + 高亮实时刷新 + 自动关闭
        for (int i = 0; i < 2; i++) {
            final int idx = i;
            android.widget.TextView rowView = (android.widget.TextView) box.getChildAt(i);
            if (rowView == null) {
                continue;
            }
            rowView.setOnClickListener(v -> {
                int m = modes[idx];
                if (m == MODE_ACCESSIBILITY && !accOk) {
                    android.widget.Toast.makeText(act,
                            "截图模式当前不可用：需 Android 11+ 并开启无障碍服务",
                            android.widget.Toast.LENGTH_LONG).show();
                    return;
                }
                setCaptureMode(act, m);
                android.widget.Toast.makeText(act,
                        "已切换为" + modeName(act),
                        android.widget.Toast.LENGTH_SHORT).show();
                if (onChosen != null) {
                    onChosen.run();
                }
                dlg.dismiss();
            });
        }
    }

    /** 截屏帧宽度（物理屏宽，坐标换算用）；未就绪返回 0。 */
    public static synchronized int getFrameWidth() {
        return sWidth;
    }

    /** 截屏帧高度（物理屏高，坐标换算用）；未就绪返回 0。 */
    public static synchronized int getFrameHeight() {
        return sHeight;
    }

    /**
     * 请求启动截屏前台服务（在授权成功后调用）。
     * 结果码与授权 data 经 extras 传给服务，由服务在 startForeground 后再取投影。
     */
    public static void requestStart(Context ctx, int resultCode, Intent data) {
        release();
        Intent it = new Intent(ctx, CaptureService.class);
        it.putExtra("code", resultCode);
        it.putExtra("data", data);
        if (Build.VERSION.SDK_INT >= 26) {
            ctx.startForegroundService(it);
        } else {
            ctx.startService(it);
        }
    }

    /**
     * 服务回调：建立投影与 VirtualDisplay。
     * 必须在 CaptureService.startForeground() 之后调用。
     * 返回 false 表示建立失败（授权失效等），调用方应停掉服务。
     */
    static synchronized boolean handleProjection(Context ctx, int resultCode, Intent data) {
        try {
            MediaProjectionManager mgr = (MediaProjectionManager)
                    ctx.getSystemService(Context.MEDIA_PROJECTION_SERVICE);
            MediaProjection mp = mgr.getMediaProjection(resultCode, data);
            if (mp == null) {
                return false;
            }
            sProjection = mp;
            mp.registerCallback(new MediaProjection.Callback() {
                @Override
                public void onStop() {
                    // 健壮性加固：用户在系统设置撤销录屏授权时，
                    // 除释放资源外明确告知，避免用户误以为 App 坏了
                    android.widget.Toast.makeText(ctx.getApplicationContext(),
                            "录屏授权已失效/被撤销，截屏功能暂不可用（悬浮窗可重新授权）",
                            android.widget.Toast.LENGTH_LONG).show();
                    release();
                }
            }, sHandler);
            setupDisplay(ctx);
            return true;
        } catch (Exception e) {
            // 授权 data 失效 / 用户撤销 / 类型不允许等，统一静默降级
            release();
            return false;
        }
    }

    private static void setupDisplay(Context ctx) {
        DisplayMetrics real = realScreenSize(ctx);
        sWidth = real.widthPixels;
        sHeight = real.heightPixels;
        int dpi = Resources.getSystem().getDisplayMetrics().densityDpi;

        ImageReader reader = ImageReader.newInstance(sWidth, sHeight, PixelFormat.RGBA_8888, 2);
        sReader = reader;
        sDisplay = sProjection.createVirtualDisplay(
                "zdjl-image-capture", sWidth, sHeight, dpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader.getSurface(), null, sHandler);
    }

    /** 抓取当前屏幕；无新帧时返回上一次缓存帧；投影未就绪返回 null。 */
    public static synchronized Bitmap capture() {
        if (sReader == null) {
            return sCache;
        }
        Image img = null;
        try {
            img = sReader.acquireLatestImage();
        } catch (Exception e) {
            img = null;
        }
        if (img == null) {
            return sCache; // 无新帧：屏幕静止，缓存即当前画面
        }
        try {
            Bitmap bmp = toBitmap(img);
            if (bmp != null) {
                if (sCache != null && sCache != bmp) {
                    sCache.recycle();
                }
                sCache = bmp;
                return bmp;
            }
            return sCache;
        } catch (Exception e) {
            return sCache;
        } finally {
            img.close();
        }
    }

    /**
     * 单轮尝试等待新帧：重挂 surface 触发 SurfaceFlinger 立即合成，
     * 在超时内取到新帧则返回位图，否则返回 null。不修改 sCache。
     */
    private static Bitmap tryGrabFresh(long timeoutMs) {
        try {
            drainImages();
            sDisplay.setSurface(null);
            sDisplay.setSurface(sReader.getSurface());
        } catch (Throwable t) {
            // setSurface 失败：本轮作废
            return null;
        }
        long deadline = android.os.SystemClock.uptimeMillis() + timeoutMs;
        while (android.os.SystemClock.uptimeMillis() < deadline) {
            Image img = null;
            try {
                img = sReader.acquireLatestImage();
            } catch (Exception e) {
                img = null;
            }
            if (img != null) {
                try {
                    Bitmap bmp = toBitmap(img);
                    if (bmp != null) {
                        return bmp;
                    }
                } finally {
                    img.close();
                }
            }
            try {
                Thread.sleep(30);
            } catch (InterruptedException e) {
                break;
            }
        }
        return null;
    }

    /** 把一帧 Image 转成 ARGB_8888 位图（含 rowStride 行尾填充处理）。 */
    private static Bitmap toBitmap(Image img) {
        try {
            Image.Plane plane = img.getPlanes()[0];
            int rowStride = plane.getRowStride();
            int pixelStride = plane.getPixelStride();
            int w = img.getWidth();
            int h = img.getHeight();
            java.nio.ByteBuffer buf = plane.getBuffer();
            buf.rewind();
            int rowPadding = rowStride - w * pixelStride;
            if (rowPadding == 0) {
                Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                bmp.copyPixelsFromBuffer(buf);
                return bmp;
            }
            // 行尾有填充：先按含填充的宽建位图再裁剪（官方示例做法）
            int wideW = rowStride / pixelStride;
            Bitmap wide = Bitmap.createBitmap(wideW, h, Bitmap.Config.ARGB_8888);
            wide.copyPixelsFromBuffer(buf);
            Bitmap bmp = Bitmap.createBitmap(wide, 0, 0, w, h);
            wide.recycle();
            return bmp;
        } catch (Exception e) {
            return null;
        }
    }

    /** 清空 ImageReader 里积压的旧帧（框选/弹窗时代的画面）。 */
    private static void drainImages() {
        if (sReader == null) {
            return;
        }
        int guard = 0;
        while (guard++ < 10) {
            Image img = null;
            try {
                img = sReader.acquireLatestImage();
            } catch (Exception e) {
                break;
            }
            if (img == null) {
                break;
            }
            img.close();
        }
    }

    /**
     * 强制刷新截屏：先清掉积压旧帧，再重挂 VirtualDisplay 的 surface
     * 触发 SurfaceFlinger 立即合成一张「此时此刻」的新帧，返回该帧。
     *
     * <p>为什么必须有它：ImageReader 队列只有 2 个 buffer，框选模板期间
     * 屏幕一直是自己的框选界面，积压满后框选结束后的所有新帧都被丢弃；
     * 若执行时屏幕又完全静止（VirtualDisplay 不送新帧），普通 capture()
     * 只能反复返回框选界面的旧帧——模板区域被遮罩暗化，永远匹配不到。
     * 重挂 surface（setSurface(null) 再 setSurface(surface)）不依赖屏幕
     * 变化即可强制出一帧，是截图类工具的标准做法。
     *
     * <p><b>v2.3.1</b>：第一轮重挂 surface 失败时，会把 VirtualDisplay
     * 整体重建（release + 重新 create）后再抓一轮——某些 ROM（HyperOS）
     * 在长时间静止后重挂 surface 不再产帧，只有重建 display 才能唤醒。
     * 两轮都拿不到新帧则**返回 null**（不再退回旧缓存帧），避免把
     * 设置对话框时代的旧画面（内含模板缩略图）当成当前屏幕去做匹配，
     * 那会导致 NCC 与模板自身比出 1.0 满分、命中坐标却是旧画面里的位置。
     *
     * <p>须在 IO 线程调用（内部会短暂等待新帧）。
     *
     * @return 当前屏幕的新鲜帧；无法获取新帧时返回 null
     */
    public static synchronized Bitmap freshCapture(Context ctx) {
        lastFrameFresh = false;
        // 异步刷新自身悬浮窗遮罩区域（悬浮球/面板），下一轮截屏生效
        FloatingService.refreshOverlayMask();
        // 截图模式（或录屏不可用但无障碍可用）：走无障碍 takeScreenshot
        boolean accMode = ctx != null
                && getCaptureMode(ctx) == MODE_ACCESSIBILITY;
        if (accMode) {
            if (accessibilityAvailable()) {
                Bitmap accBmp = accessibilityCapture();
                // 屏蔽自身悬浮窗：避免取色/识别命中悬浮球颜色
                return accBmp == null ? null : FloatingService.maskOverlays(accBmp);
            }
            return null;
        }
        // v2.35.58 录屏模式下投影未就绪：不再静默降级无障碍截图，
        // 明确报错提示重新授权（避免"选了录屏却走无障碍"的慢速陷阱）
        if (sReader == null || sDisplay == null || sProjection == null) {
            lastCaptureError = "录屏模式未授权：请重新开启录屏授权";
            Runnable cb = onProjectionNeeded;
            if (cb != null) {
                onProjectionNeeded = null;
                cb.run();
            }
            return null;
        }
        // 第一轮：重挂 surface 强制出一帧
        Bitmap bmp = tryGrabFresh(900);
        if (bmp == null) {
            // 第二轮：重建 VirtualDisplay 再抓（应对重挂 surface 无效的 ROM）
            if (rebuildDisplay(ctx)) {
                bmp = tryGrabFresh(900);
            }
        }
        if (bmp != null) {
            // 屏蔽自身悬浮窗：避免取色/识别命中悬浮球颜色
            bmp = FloatingService.maskOverlays(bmp);
            if (sCache != null && sCache != bmp) {
                sCache.recycle();
            }
            sCache = bmp;
            lastFrameFresh = true;
            lastFreshTimeMs = android.os.SystemClock.uptimeMillis();
            return bmp;
        }
        // 两轮都失败：不再退还旧帧（旧帧可能就是含模板缩略图的对话框画面）
        return null;
    }

    /**
     * v2.35.56 分流轮询专用：短等待拿新帧，拿不到就退回最近缓存帧。
     * 分流场景下「屏幕无变化」本身就是有效信息——上一帧没命中、
     * 这一帧没变化就不用重测，避免每轮都等满 900ms×2 导致命中延迟。
     */
    public static synchronized Bitmap freshCaptureLenient(Context ctx) {
        lastFrameFresh = false;
        boolean accMode = ctx != null
                && getCaptureMode(ctx) == MODE_ACCESSIBILITY;
        if (accMode) {
            if (accessibilityAvailable()) {
                Bitmap accBmp = accessibilityCapture();
                return accBmp == null ? null
                        : FloatingService.maskOverlays(accBmp);
            }
            return null;
        }
        if (sReader == null || sDisplay == null || sProjection == null) {
            lastCaptureError = "录屏模式未授权：请重新开启录屏授权";
            Runnable cb = onProjectionNeeded;
            if (cb != null) {
                onProjectionNeeded = null;
                cb.run();
            }
            return null;
        }
        Bitmap bmp = tryGrabFresh(400);
        if (bmp == null) {
            // 短等待拿不到新帧（屏幕静止）时回退完整流程
            //（重挂 surface / 重建 display），保证至少出一张可用帧
            bmp = freshCapture(ctx);
        }
        if (bmp != null) {
            if (sCache != null && sCache != bmp) {
                sCache.recycle();
            }
            sCache = bmp;
            lastFrameFresh = true;
            lastFreshTimeMs = android.os.SystemClock.uptimeMillis();
            return bmp;
        }
        Bitmap c = sCache;
        return (c == null || c.isRecycled()) ? null
                : Bitmap.createBitmap(c);
    }

        /**
     * 重建 VirtualDisplay（释放旧的、按当前屏幕尺寸新建 reader + display）。
     * 失败返回 false，且不破坏已有投影。
     */
    private static boolean rebuildDisplay(Context ctx) {
        if (sProjection == null) {
            return false;
        }
        try {
            if (sDisplay != null) {
                try {
                    sDisplay.release();
                } catch (Exception ignore) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "ScreenCapture Exception: " + ignore);
        }
                sDisplay = null;
            }
            if (sReader != null) {
                try {
                    sReader.close();
                } catch (Exception ignore) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "ScreenCapture Exception: " + ignore);
        }
                sReader = null;
            }
            setupDisplay(ctx);
            return sReader != null && sDisplay != null;
        } catch (Throwable t) {
            sReader = null;
            sDisplay = null;
            return false;
        }
    }

    /** 诊断用：最近一帧的独立拷贝（与缓存隔离，避免回收竞态）；无帧返回 null。
     *  v2.24.47：源帧可能恰被回收（帧重建/回收竞态），先检查再拷贝，杜绝崩溃。 */
    public static synchronized Bitmap lastFrameCopy() {
        Bitmap src = sCache;
        return (src == null || src.isRecycled()) ? null
                : Bitmap.createBitmap(src);
    }

    /** 最近一次截屏失败的具体原因（诊断用，成功时清空）。 */
    public static volatile String lastCaptureError;

    /** v2.35.65 录屏未授权回调（引擎注册，触发一次即清，用于懒授权）。 */
    public static volatile Runnable onProjectionNeeded;

    /**
     * 无障碍单次截图（阻塞至回调或超时；须在 IO 线程调用）。
     * 成功帧同样写入 sCache 供 lastFrameCopy/诊断使用。
     */
    private static Bitmap accessibilityCapture() {
        if (Build.VERSION.SDK_INT < 30) {
            lastCaptureError = "无障碍截图需要 Android 11+（当前 "
                    + Build.VERSION.SDK_INT + "）";
            return null;
        }
        if (!ZdjlAccessibilityService.isConnected()) {
            lastCaptureError = "无障碍服务未连接";
            return null;
        }
        final java.util.concurrent.CountDownLatch latch =
                new java.util.concurrent.CountDownLatch(1);
        final Bitmap[] out = new Bitmap[1];
        boolean req;
        try {
            req = ZdjlAccessibilityService.takeScreenshotCompat(bmp -> {
                out[0] = bmp;
                latch.countDown();
            });
        } catch (Throwable t) {
            lastCaptureError = "无障碍截图异常：" + t.getMessage();
            return null;
        }
        if (!req) {
            String detail = ZdjlAccessibilityService.lastShotError;
            lastCaptureError = "无障碍截图请求失败"
                    + (detail != null ? "：" + detail : "（服务未就绪）");
            return null;
        }
        try {
            if (!latch.await(2500, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                lastCaptureError = "无障碍截图超时（ROM 可能限制 takeScreenshot）";
                return null;
            }
        } catch (InterruptedException e) {
            lastCaptureError = "无障碍截图被中断";
            return null;
        }
        Bitmap b = out[0];
        if (b == null) {
            String detail = ZdjlAccessibilityService.lastShotError;
            lastCaptureError = "无障碍截图被系统拒绝"
                    + (detail != null ? "（" + detail + "）" : "")
                    + "：请在系统设置中关闭再重新开启无障碍服务后重试";
            return null;
        }
        lastCaptureError = null;
        if (sCache != null && sCache != b) {
            sCache.recycle();
        }
        sCache = b;
        lastFrameFresh = true;
        lastFreshTimeMs = android.os.SystemClock.uptimeMillis();
        return b;
    }

    /** 释放投影资源（用户停止投屏 / 授权失效 / 应用退出时调用）。 */
    public static synchronized void release() {
        if (sDisplay != null) {
            try {
                sDisplay.release();
            } catch (Exception ignore) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "ScreenCapture Exception: " + ignore);
        }
            sDisplay = null;
        }
        if (sReader != null) {
            try {
                sReader.close();
            } catch (Exception ignore) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "ScreenCapture Exception: " + ignore);
        }
            sReader = null;
        }
        if (sProjection != null) {
            try {
                sProjection.stop();
            } catch (Exception ignore) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "ScreenCapture Exception: " + ignore);
        }
            sProjection = null;
        }
        if (sCache != null) {
            sCache.recycle();
            sCache = null;
        }
        sWidth = 0;
        sHeight = 0;
    }

    /** 真实屏幕尺寸（与悬浮窗拾取层同源口径：含状态栏/导航栏）。 */
    private static DisplayMetrics realScreenSize(Context ctx) {
        DisplayMetrics dm = new DisplayMetrics();
        try {
            DisplayManager dmgr = (DisplayManager)
                    ctx.getSystemService(Context.DISPLAY_SERVICE);
            Display d = dmgr.getDisplay(Display.DEFAULT_DISPLAY);
            if (d != null && Build.VERSION.SDK_INT >= 23) {
                d.getRealMetrics(dm);
                if (dm.widthPixels > 0 && dm.heightPixels > 0) {
                    return dm;
                }
            }
        } catch (Exception ignore) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "ScreenCapture Exception: " + ignore);
        }
        try {
            android.view.WindowManager wm = (android.view.WindowManager)
                    ctx.getSystemService(Context.WINDOW_SERVICE);
            if (wm != null) {
                wm.getDefaultDisplay().getRealMetrics(dm);
                if (dm.widthPixels > 0 && dm.heightPixels > 0) {
                    return dm;
                }
            }
        } catch (Exception ignore) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "ScreenCapture Exception: " + ignore);
        }
        DisplayMetrics fb = Resources.getSystem().getDisplayMetrics();
        if (fb.widthPixels > 0 && fb.heightPixels > 0) {
            return fb;
        }
        dm.widthPixels = 1080;
        dm.heightPixels = 1920;
        return dm;
    }

    /**
     * 截屏前台服务：Android 14 要求 MediaProjection 投影必须由
     * mediaProjection 类型的前台服务持有。
     */
    public static class CaptureService extends Service {

        @Override
        public IBinder onBind(Intent intent) {
            return null;
        }

        @Override
        public int onStartCommand(Intent intent, int flags, int startId) {
            if (intent != null && intent.getBooleanExtra("stop", false)) {
                release();
                stopSelf();
                return START_NOT_STICKY;
            }
            startAsForeground();
            if (intent != null) {
                int code = intent.getIntExtra("code", -1);
                Intent data = intent.getParcelableExtra("data");
                if (!handleProjection(this, code, data)) {
                    // 建立投影失败：撤下前台服务，避免僵尸通知
                    stopSelf();
                }
            }
            return START_NOT_STICKY;
        }

        private void startAsForeground() {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (Build.VERSION.SDK_INT >= 26) {
                NotificationChannel ch = new NotificationChannel(CHANNEL_ID, "屏幕采集",
                        NotificationManager.IMPORTANCE_LOW);
                ch.setDescription("图片识别功能截取屏幕所需");
                nm.createNotificationChannel(ch);
            }
            Notification.Builder b;
            if (Build.VERSION.SDK_INT >= 26) {
                b = new Notification.Builder(this, CHANNEL_ID);
            } else {
                b = new Notification.Builder(this);
            }
            b.setSmallIcon(android.R.drawable.ic_menu_camera)
                    .setContentTitle("图片识别截屏中")
                    .setContentText("正在为图片识别提供屏幕采集能力")
                    .setOngoing(true);
            Notification notif = b.build();
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIF_ID, notif,
                        android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
            } else {
                startForeground(NOTIF_ID, notif);
            }
        }
    }
}
