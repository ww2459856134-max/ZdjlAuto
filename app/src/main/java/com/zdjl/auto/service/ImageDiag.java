package com.zdjl.auto.service;

import android.content.ContentValues;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;

/**
 * 诊断存证层（v2.5.0 图片识别重做）：命中/超时时把「匹配那一刻的画面」
 * 落盘取证，任何失败静默——诊断绝不能影响脚本主流程。
 *
 * <p>双通道：
 * <ul>
 *   <li><b>私有 diag 目录</b>（files/diag/）：永远是最近一次的
 *       screen.png / best.png / template.png；</li>
 *   <li><b>公共相册</b> Pictures/ZdjlAuto（Android 10+ MediaStore，无需权限）：
 *       文件名带事件/分数/坐标/时间戳，用户相册直接可见，方便回传。</li>
 * </ul>
 */
public final class ImageDiag {

    private ImageDiag() {
    }

    /**
     * 完整存证：帧（原分辨率进相册、≤720 宽进 diag）+ 最像区域 + 模板。
     *
     * @param tag  事件描述（进相册文件名），如 {@code hit_s100_x375_y1638}
     * @param best 系统认为最像的区域（无则传 null，不裁 best.png）
     */
    public static void save(android.content.Context ctx, Bitmap frame,
                            Bitmap tpl, Rect best, String tag) {
        try {
            if (frame == null || frame.isRecycled()) {
                return;
            }
            String stamp = String.valueOf(System.currentTimeMillis() % 100000000L);
            saveToGallery(ctx, frame, "zdjl_" + tag + "_frame_" + stamp + ".png");
            if (tpl != null && !tpl.isRecycled()) {
                saveToGallery(ctx, tpl, "zdjl_" + tag + "_template_" + stamp + ".png");
            }
            savePrivate(ctx, frame, tpl, best);
        } catch (Throwable ignore) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "ImageDiag Throwable: " + ignore);
        }
    }

    /** 私有 diag 目录：清旧存证 → screen.png / best.png / template.png。 */
    private static void savePrivate(android.content.Context ctx, Bitmap frame,
                                    Bitmap tpl, Rect best) {
        try {
            File dir = new File(ctx.getExternalFilesDir(null), "diag");
            if (!dir.exists() && !dir.mkdirs()) {
                return;
            }
            File[] olds = dir.listFiles();
            if (olds != null) {
                for (File f : olds) {
                    f.delete();
                }
            }
            int sw = frame.getWidth();
            int sh = frame.getHeight();
            int outW = Math.min(720, sw);
            Bitmap small = outW < sw
                    ? Bitmap.createScaledBitmap(frame, outW,
                            Math.max(1, sh * outW / sw), true)
                    : frame;
            pngSave(small, new File(dir, "screen.png"));
            if (small != frame) {
                small.recycle();
            }
            if (best != null && best.left >= 0 && best.width() > 0
                    && best.left < sw && best.top < sh) {
                int px = Math.max(0, best.left - 32);
                int py = Math.max(0, best.top - 32);
                int pw = Math.min(sw, best.right + 32) - px;
                int ph = Math.min(sh, best.bottom + 32) - py;
                if (pw > 0 && ph > 0) {
                    Bitmap crop = Bitmap.createBitmap(frame, px, py, pw, ph);
                    pngSave(crop, new File(dir, "best.png"));
                    crop.recycle();
                }
            }
            if (tpl != null && !tpl.isRecycled()) {
                pngSave(tpl, new File(dir, "template.png"));
            }
        } catch (Throwable ignore) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "ImageDiag Throwable: " + ignore);
        }
    }

    /** 公共相册 Pictures/ZdjlAuto（Android 10+ MediaStore；低版本跳过）。 */
    private static void saveToGallery(android.content.Context ctx, Bitmap bmp,
                                      String name) {
        if (Build.VERSION.SDK_INT < 29 || bmp == null || bmp.isRecycled()) {
            return;
        }
        try {
            ContentValues cv = new ContentValues();
            cv.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/ZdjlAuto");
            cv.put(MediaStore.Images.Media.DISPLAY_NAME, name);
            cv.put(MediaStore.Images.Media.MIME_TYPE, "image/png");
            Uri uri = ctx.getContentResolver()
                    .insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv);
            if (uri != null) {
                try (OutputStream os = ctx.getContentResolver()
                        .openOutputStream(uri)) {
                    bmp.compress(Bitmap.CompressFormat.PNG, 100, os);
                }
            }
        } catch (Throwable ignore) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "ImageDiag Throwable: " + ignore);
        }
    }

    private static void pngSave(Bitmap b, File f) throws Exception {
        try (FileOutputStream out = new FileOutputStream(f)) {
            b.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
    }
}
