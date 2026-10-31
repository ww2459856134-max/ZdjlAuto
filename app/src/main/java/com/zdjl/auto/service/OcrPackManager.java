package com.zdjl.auto.service;

import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * v2.24.68 PaddleOCR 引擎包管理器（档位一插件式）。
 *
 * <p>引擎包是一个 zip，解压后放在外部私有目录 ocrpack/ 下，包含：
 * <ul>
 *   <li>det.onnx —— PP-OCRv5_mobile_det（文本检测，~4.7MB）</li>
 *   <li>rec.onnx —— PP-OCRv5_mobile_rec（文本识别，~16MB）</li>
 *   <li>dict.txt —— 识别字典（ppocrv5_dict，每行一个字符）</li>
 *   <li>version.txt —— 包版本号（首行，如 "v5.0"）</li>
 * </ul>
 * 支持 URL 下载与本地 zip 导入（SAF），都走同一解压校验入口。
 */
public final class OcrPackManager {

    /** 包状态。 */
    public static final int ST_NONE = 0;
    public static final int ST_READY = 1;

    /** 包内固定文件名。 */
    public static final String F_DET = "det.onnx";
    public static final String F_REC = "rec.onnx";
    public static final String F_DICT = "dict.txt";
    public static final String F_VER = "version.txt";
    /** v2.24.73 数字专用包叠加文件（与 v5 包共存，共用 det）。 */
    public static final String F_REC_D = "rec_d.onnx";
    public static final String F_DICT_D = "dict_d.txt";

    private OcrPackManager() {
    }

    /** 引擎包目录。 */
    public static File packDir(Context ctx) {
        File d = new File(ctx.getExternalFilesDir(null), "ocrpack");
        if (!d.exists()) {
            d.mkdirs();
        }
        return d;
    }

    /** 是否已就绪（三件文件齐全）。 */
    public static boolean isReady(Context ctx) {
        File d = packDir(ctx);
        return new File(d, F_DET).length() > 1024
                && new File(d, F_REC).length() > 1024
                && new File(d, F_DICT).length() > 0;
    }

    /** 包版本（version.txt 首行；未就绪返回 null）。 */
    public static String version(Context ctx) {
        if (!isReady(ctx)) {
            return null;
        }
        try {
            java.util.Scanner sc = new java.util.Scanner(
                    new File(packDir(ctx), F_VER), StandardCharsets.UTF_8.name());
            String v = sc.hasNextLine() ? sc.nextLine().trim() : "";
            sc.close();
            return v.isEmpty() ? "未知版本" : v;
        } catch (Exception e) {
            return "未知版本";
        }
    }

    public static File detFile(Context ctx) {
        return new File(packDir(ctx), F_DET);
    }

    public static File recFile(Context ctx) {
        return new File(packDir(ctx), F_REC);
    }

    /** 数字专用包是否就绪（rec_d + dict_d 齐全，且共用 det）。 */
    public static boolean isDigitReady(Context ctx) {
        File d = packDir(ctx);
        return new File(d, F_DET).length() > 1024
                && new File(d, F_REC_D).length() > 1024
                && new File(d, F_DICT_D).length() > 0;
    }

    public static File recDigitFile(Context ctx) {
        return new File(packDir(ctx), F_REC_D);
    }

    /** 数字专用字典（每行一个字符，行数应 ≤ 32）。 */
    public static String[] digitDict(Context ctx) {
        try {
            byte[] all = readAll(new FileInputStream(
                    new File(packDir(ctx), F_DICT_D)));
            return new String(all, StandardCharsets.UTF_8)
                    .split("\r?\n", -1);
        } catch (Exception e) {
            return new String[0];
        }
    }

    public static String[] dict(Context ctx) {
        try {
            byte[] all = readAll(new FileInputStream(
                    new File(packDir(ctx), F_DICT)));
            return new String(all, StandardCharsets.UTF_8)
                    .split("\r?\n", -1);
        } catch (Exception e) {
            return new String[0];
        }
    }

    /** 删除引擎包（v5 与数字专用包一起删）。 */
    public static void delete(Context ctx) {
        File d = packDir(ctx);
        new File(d, F_DET).delete();
        new File(d, F_REC).delete();
        new File(d, F_DICT).delete();
        new File(d, F_VER).delete();
        new File(d, F_REC_D).delete();
        new File(d, F_DICT_D).delete();
        PaddleOcrEngine.invalidate();
    }

    /**
     * 从 zip 流安装引擎包（下载/导入共用）。校验三件文件存在且 det/rec
     * 大小合理，先写临时目录再原子替换，失败不留半包。
     *
     * @return 包版本
     */
    public static String installFromZip(Context ctx, InputStream in)
            throws Exception {
        File tmp = new File(packDir(ctx), "tmp_" + System.currentTimeMillis());
        tmp.mkdirs();
        try {
            boolean hasDet = false;
            boolean hasRec = false;
            boolean hasDict = false;
            boolean hasRecD = false;
            boolean hasDictD = false;
            ZipInputStream zis = new ZipInputStream(in);
            ZipEntry e;
            byte[] buf = new byte[16384];
            while ((e = zis.getNextEntry()) != null) {
                if (e.isDirectory()) {
                    continue;
                }
                String name = new File(e.getName()).getName();
                File out;
                if (F_DET.equals(name)) {
                    out = new File(tmp, F_DET);
                    hasDet = true;
                } else if (F_REC.equals(name)) {
                    out = new File(tmp, F_REC);
                    hasRec = true;
                } else if (F_DICT.equals(name)) {
                    out = new File(tmp, F_DICT);
                    hasDict = true;
                } else if (F_REC_D.equals(name)) {
                    out = new File(tmp, F_REC_D);
                    hasRecD = true;
                } else if (F_DICT_D.equals(name)) {
                    out = new File(tmp, F_DICT_D);
                    hasDictD = true;
                } else if (F_VER.equals(name)) {
                    out = new File(tmp, F_VER);
                } else {
                    continue;
                }
                FileOutputStream fos = new FileOutputStream(out);
                int n;
                while ((n = zis.read(buf)) > 0) {
                    fos.write(buf, 0, n);
                }
                fos.close();
            }
            zis.close();
            if (!hasDet || !hasRec || !hasDict) {
                throw new Exception("包内容缺失：需要 det.onnx / rec.onnx / dict.txt"
                        + (hasDet ? "" : "（缺 det）")
                        + (hasRec ? "" : "（缺 rec）")
                        + (hasDict ? "" : "（缺 dict）"));
            }
            if (new File(tmp, F_DET).length() < 1024 * 1024
                    || new File(tmp, F_REC).length() < 1024 * 1024) {
                throw new Exception("模型文件过小，疑似损坏");
            }
            // 原子替换到正式目录
            File d = packDir(ctx);
            for (String f : new String[]{F_DET, F_REC, F_DICT, F_VER}) {
                File src = new File(tmp, f);
                File dst = new File(d, f);
                dst.delete();
                if (src.exists()) {
                    if (!src.renameTo(dst)) {
                        copy(src, dst);
                        src.delete();
                    }
                }
            }
            PaddleOcrEngine.invalidate();
            return version(ctx);
        } finally {
            for (File f : tmp.listFiles() != null ? tmp.listFiles() : new File[0]) {
                f.delete();
            }
            tmp.delete();
        }
    }

    /** 从 URL 下载引擎包并安装（下载到临时文件再解压，进度经回调百分比）。 */
    public static String download(Context ctx, String url,
            ProgressCb cb) throws Exception {
        File dl = new File(packDir(ctx), "pack_download.zip");
        HttpURLConnection conn =
                (HttpURLConnection) new URL(url).openConnection();
        try {
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(30000);
            long total = conn.getContentLength();
            InputStream is = conn.getInputStream();
            FileOutputStream fos = new FileOutputStream(dl);
            byte[] buf = new byte[16384];
            long done = 0;
            int n;
            while ((n = is.read(buf)) > 0) {
                fos.write(buf, 0, n);
                done += n;
                if (cb != null && total > 0) {
                    cb.onProgress((int) (done * 100 / total));
                }
            }
            fos.close();
            is.close();
            return installFromZip(ctx, new FileInputStream(dl));
        } finally {
            conn.disconnect();
            dl.delete();
        }
    }

    /** 下载进度回调（主线程外）。 */
    public interface ProgressCb {
        void onProgress(int percent);
    }

    private static void copy(File src, File dst) throws Exception {
        FileInputStream in = new FileInputStream(src);
        FileOutputStream out = new FileOutputStream(dst);
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
        }
        in.close();
        out.close();
    }

    private static byte[] readAll(InputStream in) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) {
            bos.write(buf, 0, n);
        }
        in.close();
        return bos.toByteArray();
    }
}
