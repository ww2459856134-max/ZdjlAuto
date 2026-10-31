package com.zdjl.auto.service;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Rect;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtSession;

/**
 * v2.24.68 PaddleOCR 高精度引擎（PP-OCRv5 mobile，ONNX Runtime 推理）。
 *
 * <p>管线：DB 文本检测（det.onnx）→ 行裁剪 → CRNN 识别（rec.onnx）→
 * CTC 解码 + 字典映射。模型与字典来自引擎包（{@link OcrPackManager}），
 * 未安装引擎包时抛 {@link OcrException} 提示。
 *
 * <p>实现说明：
 * <ul>
 *   <li>检测后处理是简化版 DB（阈值化 + 连通域 + 外扩），不支持倾斜
 *       文本的最小旋转框——手机 UI 截图文本基本轴对齐，够用</li>
 *   <li>识别输出 CTC 解码：argmax → 去重 → 去空白帧 → 字典映射</li>
 *   <li>Session 单例复用（引擎包版本变更时自动重建），全流程加锁串行</li>
 * </ul>
 */
public final class PaddleOcrEngine {

    /** 引擎包未就绪等业务错误。 */
    public static final class OcrException extends RuntimeException {
        public OcrException(String msg) {
            super(msg);
        }
    }

    private static final Object LOCK = new Object();
    private static OrtEnvironment env;
    private static OrtSession detSession;
    private static OrtSession recSession;
    private static String[] dict = new String[0];
    private static String loadedVer = null;

    /** 检测输入最长边 / 缩放对齐。 */
    private static final int DET_MAX_SIDE = 960;
    private static final int DET_ALIGN = 32;
    private static final float DET_TH = 0.3f;
    private static final float UNCLIP = 1.5f;
    /** 识别输入高。 */
    private static final int REC_H = 48;

    // ------------------------------------------------------------ 帧指纹缓存（P1 性能）
    // 相邻两帧截图常常完全相同（脚本轮询等待画面变化），
    // 对 crop 做降采样像素哈希：2 秒内同一画面直接复用上次识别结果，
    // 省掉 det+rec 全管线推理（单次可上百毫秒）。

    /** 缓存有效期。 */
    private static final long OCR_CACHE_MS = 2000;

    /** 缓存键：识别模式 + 过滤参数 + 帧指纹。 */
    private static final class OcrCacheKey {
        final boolean digit;
        final int confPct;
        final int keep;
        final int hash;

        OcrCacheKey(boolean digit, int confPct, int keep, int hash) {
            this.digit = digit;
            this.confPct = confPct;
            this.keep = keep;
            this.hash = hash;
        }

        @Override public boolean equals(Object o) {
            if (!(o instanceof OcrCacheKey)) return false;
            OcrCacheKey k = (OcrCacheKey) o;
            return digit == k.digit && confPct == k.confPct
                    && keep == k.keep && hash == k.hash;
        }

        @Override public int hashCode() {
            return hash * 31 + (digit ? 1 : 0) * 7 + confPct * 3 + keep;
        }
    }

    private static final Object CACHE_LOCK = new Object();
    private static OcrCacheKey cachedKey;
    private static long cachedAt;
    private static List<OcrCore.Line> cachedLines;

    /** 对 Bitmap 降采样（≤64×64 网格）算像素哈希，只读原图不分配大内存。 */
    private static int frameHash(Bitmap bmp) {
        int w = bmp.getWidth();
        int h = bmp.getHeight();
        if (w <= 0 || h <= 0) return 0;
        int stepX = Math.max(1, w / 64);
        int stepY = Math.max(1, h / 64);
        int[] row = new int[w];
        int hash = 17;
        hash = hash * 31 + w;
        hash = hash * 31 + h;
        for (int y = 0; y < h; y += stepY) {
            bmp.getPixels(row, 0, w, 0, y, w, 1);
            for (int x = 0; x < w; x += stepX) {
                hash = hash * 31 + row[x];
            }
        }
        return hash;
    }

    /** 命中则返回缓存副本；未命中返回 null。 */
    private static List<OcrCore.Line> cacheHit(OcrCacheKey key) {
        synchronized (CACHE_LOCK) {
            if (cachedLines != null && key.equals(cachedKey)
                    && android.os.SystemClock.elapsedRealtime() - cachedAt
                            < OCR_CACHE_MS) {
                return new ArrayList<>(cachedLines);
            }
        }
        return null;
    }

    private static void cachePut(OcrCacheKey key, List<OcrCore.Line> lines) {
        synchronized (CACHE_LOCK) {
            cachedKey = key;
            cachedAt = android.os.SystemClock.elapsedRealtime();
            cachedLines = new ArrayList<>(lines);
        }
    }

    private PaddleOcrEngine() {
    }

    /** 会话就绪（包变更时重建）。未装包抛 OcrException。 */
    private static void ensureLoaded(Context ctx) throws Exception {
        String ver = OcrPackManager.version(ctx);
        if (ver == null) {
            throw new OcrException("未安装 PaddleOCR 引擎包"
                    + "（设置 → OCR 引擎包）");
        }
        if (ver.equals(loadedVer) && detSession != null && recSession != null) {
            return;
        }
        close();
        env = OrtEnvironment.getEnvironment();
        detSession = env.createSession(
                OcrPackManager.detFile(ctx).getAbsolutePath());
        recSession = env.createSession(
                OcrPackManager.recFile(ctx).getAbsolutePath());
        dict = OcrPackManager.dict(ctx);
        if (dict.length < 100) {
            throw new OcrException("引擎包字典异常（行数 " + dict.length + "）");
        }
        loadedVer = ver;
    }

    /** 包更新/删除后调用，下次识别自动重建会话。 */
    public static void invalidate() {
        synchronized (LOCK) {
            close();
        }
    }

    /** 后台预热（加载模型建会话，首次约 1~3 秒）。失败静默，正式识别时报错。 */
    public static void warmup(Context ctx) {
        try {
            synchronized (LOCK) {
                ensureLoaded(ctx);
            }
        } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "PaddleOcrEngine Exception: " + ignored);
        }
    }

    /** 数字引擎预热（与 v5 同模型）。 */
    public static void warmupDigit(Context ctx) {
        warmup(ctx);
    }

    /**
     * 数字专用识别（v2.24.73）：复用 PP-OCRv5 模型 + 受限解码——
     * CTC 解码时只在 blank/数字字符/空格里取 argmax，
     * 识别质量与 v5 一致，数字场景绝不输出字母混入（如 8/B、0/O）。
     * 无需单独模型包。
     */
    public static List<OcrCore.Line> recognizeDigits(Context ctx, Bitmap bmp,
            int confPct, int keep) throws Exception {
        // 帧指纹缓存：画面未变（2s 内）直接复用上次识别结果
        OcrCacheKey ckey = new OcrCacheKey(true,
                confPct > 0 ? Math.min(99, confPct) : 60, 1, frameHash(bmp));
        List<OcrCore.Line> chit = cacheHit(ckey);
        if (chit != null) {
            return chit;
        }
        synchronized (LOCK) {
            ensureLoaded(ctx);
            int[] allow = digitAllowed();
            List<Rect> boxes = detect(bmp);
            List<OcrCore.Line> out = new ArrayList<>();
            float minConf = confPct > 0
                    ? Math.min(99, confPct) / 100f : 0.6f;
            for (Rect box : boxes) {
                Rect c = new Rect(Math.max(0, box.left),
                        Math.max(0, box.top),
                        Math.min(bmp.getWidth(), box.right),
                        Math.min(bmp.getHeight(), box.bottom));
                if (c.width() < 8 || c.height() < 8) {
                    continue;
                }
                Bitmap crop = Bitmap.createBitmap(bmp, c.left, c.top,
                        c.width(), c.height());
                RecResult r = recWith(recSession, dict, crop, allow);
                crop.recycle();
                if (r == null || r.text.trim().isEmpty()) {
                    continue;
                }
                if (r.conf < minConf) {
                    continue;
                }
                String text = keepFilter(r.text, 1);
                if (text.isEmpty()) {
                    continue;
                }
                out.add(new OcrCore.Line(text, r.conf, box));
            }
            Collections.sort(out, (a, b) -> {
                int ya = a.box.centerY();
                int yb = b.box.centerY();
                int band = Math.max(12, Math.min(a.box.height(),
                        b.box.height()) / 2);
                if (Math.abs(ya - yb) <= band) {
                    return Integer.compare(a.box.left, b.box.left);
                }
                return Integer.compare(ya, yb);
            });
            cachePut(ckey, out);
            return out;
        }
    }

    /** 数字模式允许的类别索引（blank + 数字字符 + 空格），缓存。 */
    private static int[] digitAllowed;
    private static final String DIGIT_CHARS = "0123456789.:-";

    private static int[] digitAllowed() {
        if (digitAllowed != null) {
            return digitAllowed;
        }
        java.util.List<Integer> al = new ArrayList<>();
        al.add(0); // blank
        for (int i = 0; i < dict.length; i++) {
            String s = dict[i];
            if (s != null && s.length() == 1
                    && DIGIT_CHARS.contains(s)) {
                al.add(i + 1);
            }
        }
        al.add(dict.length + 1); // 空格
        int[] arr = new int[al.size()];
        for (int i = 0; i < arr.length; i++) {
            arr[i] = al.get(i);
        }
        digitAllowed = arr;
        return arr;
    }

    /** rec 推理（指定会话/字典/允许类别）。 */
    private static RecResult recWith(OrtSession rec, String[] dct,
            Bitmap crop, int[] allowed) throws Exception {
        int cw = crop.getWidth();
        int ch = crop.getHeight();
        int rw = Math.max(16, Math.min(1200,
                Math.round(REC_H * cw / (float) ch)));
        Bitmap rs = Bitmap.createScaledBitmap(crop, rw, REC_H, true);
        int[] argb = new int[rw * REC_H];
        rs.getPixels(argb, 0, rw, 0, 0, rw, REC_H);
        if (rs != crop) {
            rs.recycle();
        }
        float[] input = recChwNorm(argb, rw, REC_H);
        long[] shape = {1, 3, REC_H, rw};
        checkSize(input, 3L * REC_H * rw, "rec");
        OnnxTensor t = OnnxTensor.createTensor(env,
                java.nio.FloatBuffer.wrap(input), shape);
        try (OrtSession.Result res = rec.run(
                Collections.singletonMap(inputName(rec), t))) {
            float[][][] out = (float[][][]) res.get(0).getValue();
            return ctcDecode(out[0], dct, allowed);
        } finally {
            t.close();
        }
    }

    /** CTC 解码：逐帧在允许类别内 argmax → 跳空白与重复 → 字典映射。 */
    private static RecResult ctcDecode(float[][] frames, String[] dct,
            int[] allowed) {
        StringBuilder sb = new StringBuilder();
        float confSum = 0f;
        int confN = 0;
        int prev = -1;
        for (float[] frame : frames) {
            int best;
            float bv;
            if (allowed != null) {
                // 受限解码：只在允许类别内取 argmax
                best = allowed[0];
                bv = frame[allowed[0]];
                for (int k = 1; k < allowed.length; k++) {
                    if (frame[allowed[k]] > bv) {
                        bv = frame[allowed[k]];
                        best = allowed[k];
                    }
                }
            } else {
                best = 0;
                bv = frame[0];
                for (int k = 1; k < frame.length; k++) {
                    if (frame[k] > bv) {
                        bv = frame[k];
                        best = k;
                    }
                }
            }
            if (best == 0 || best == prev) {
                prev = best;
                continue;
            }
            prev = best;
            confSum += bv;
            confN++;
            // 字典映射：0=空白，1..n=dict，n+1=空格
            if (best <= dct.length) {
                sb.append(dct[best - 1]);
            } else {
                sb.append(' ');
            }
        }
        return new RecResult(sb.toString(),
                confN > 0 ? confSum / confN : 0f);
    }

    private static void close() {
        try {
            if (detSession != null) {
                detSession.close();
            }
            if (recSession != null) {
                recSession.close();
            }
        } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "PaddleOcrEngine Exception: " + ignored);
        }
        detSession = null;
        recSession = null;
        loadedVer = null;
        digitAllowed = null;
    }

    /**
     * 识别一张图，返回行列表（行框为原图坐标）。
     * confPct/keep 语义与 {@link OcrCore#recognize} 一致。
     */
    public static List<OcrCore.Line> recognize(Context ctx, Bitmap bmp,
            int confPct, int keep) throws Exception {
        // 帧指纹缓存：画面未变（2s 内）直接复用上次识别结果
        OcrCacheKey ckey = new OcrCacheKey(false,
                confPct > 0 ? Math.min(99, confPct) : 60, keep,
                frameHash(bmp));
        List<OcrCore.Line> chit = cacheHit(ckey);
        if (chit != null) {
            return chit;
        }
        synchronized (LOCK) {
            ensureLoaded(ctx);
            List<Rect> boxes = detect(bmp);
            List<OcrCore.Line> out = new ArrayList<>();
            float minConf = confPct > 0
                    ? Math.min(99, confPct) / 100f : 0.6f;
            for (Rect box : boxes) {
                Rect c = new Rect(Math.max(0, box.left),
                        Math.max(0, box.top),
                        Math.min(bmp.getWidth(), box.right),
                        Math.min(bmp.getHeight(), box.bottom));
                if (c.width() < 8 || c.height() < 8) {
                    continue;
                }
                Bitmap crop = Bitmap.createBitmap(bmp, c.left, c.top,
                        c.width(), c.height());
                RecResult r = recWith(recSession, dict, crop, null);
                crop.recycle();
                if (r == null || r.text.trim().isEmpty()) {
                    continue;
                }
                if (r.conf < minConf) {
                    continue;
                }
                String text = keepFilter(r.text, keep);
                if (text.isEmpty()) {
                    continue;
                }
                out.add(new OcrCore.Line(text, r.conf, box));
            }
            // 阅读顺序：先按行带再按 x
            Collections.sort(out, (a, b) -> {
                int ya = a.box.centerY();
                int yb = b.box.centerY();
                int band = Math.max(12, Math.min(a.box.height(),
                        b.box.height()) / 2);
                if (Math.abs(ya - yb) <= band) {
                    return Integer.compare(a.box.left, b.box.left);
                }
                return Integer.compare(ya, yb);
            });
            cachePut(ckey, out);
            return out;
        }
    }

    /** 只留字符过滤（与 OcrCore 同规则）。 */
    private static String keepFilter(String t, int keep) {
        if (keep == 1) {
            return t.replaceAll("[^0-9.\\-]", "");
        }
        if (keep == 2) {
            return t.replaceAll("[^0-9A-Za-z.\\-]", "");
        }
        return t;
    }

    // ------------------------------------------------------ 文本检测

    private static List<Rect> detect(Bitmap src) throws Exception {
        // v2.24.69b 修正：等比缩放（不拉伸）+ 右/下黑边 pad 到 32 倍数
        //（letterbox；拉伸版会导致检测框残缺——Python 端验证结论）
        int w = src.getWidth();
        int h = src.getHeight();
        float scale = Math.min(1f, DET_MAX_SIDE / (float) Math.max(w, h));
        int sw = Math.max(1, Math.round(w * scale));
        int sh = Math.max(1, Math.round(h * scale));
        int rw = Math.max(DET_ALIGN, (sw + DET_ALIGN - 1) / DET_ALIGN * DET_ALIGN);
        int rh = Math.max(DET_ALIGN, (sh + DET_ALIGN - 1) / DET_ALIGN * DET_ALIGN);
        Bitmap rs = Bitmap.createScaledBitmap(src, sw, sh, true);
        Bitmap canvas = Bitmap.createBitmap(rw, rh, Bitmap.Config.ARGB_8888);
        android.graphics.Canvas cv = new android.graphics.Canvas(canvas);
        cv.drawColor(0xFF000000);
        cv.drawBitmap(rs, 0f, 0f, null);
        if (rs != src) {
            rs.recycle();
        }
        int[] argb = new int[rw * rh];
        canvas.getPixels(argb, 0, rw, 0, 0, rw, rh);
        canvas.recycle();
        float[] input = toChwNorm(argb, rw, rh);
        long[] shape = {1, 3, rh, rw};
        List<Rect> boxes = new ArrayList<>();
        checkSize(input, 3L * rh * rw, "det");
        OnnxTensor t = OnnxTensor.createTensor(env,
                java.nio.FloatBuffer.wrap(input), shape);
        try (OrtSession.Result res = detSession.run(
                Collections.singletonMap(inputName(detSession), t))) {
            float[][][][] prob = (float[][][][])
                    res.get(0).getValue();
            float[][] grid = prob[0][0];
            boxes = extractBoxes(grid, rh, rw, scale, sw, sh);
        } finally {
            t.close();
        }
        return boxes;
    }

    /**
     * 简化 DB 后处理：阈值化 → 4 邻接连通域 → 外接矩形 → 官方 unclip
     * （offset = area * ratio / perimeter，v2.24.69b 换掉过弱外扩）。
     */
    private static List<Rect> extractBoxes(float[][] prob, int h, int w,
            float scale, int srcW, int srcH) {
        boolean[] bin = new boolean[h * w];
        int minArea = 12;
        List<Rect> out = new ArrayList<>();
        int[] stack = new int[h * w];
        for (int i = 0; i < h * w; i++) {
            if (bin[i] || prob[i / w][i % w] < DET_TH) {
                continue;
            }
            // BFS 收集连通域
            int sp = 0;
            stack[sp++] = i;
            bin[i] = true;
            int minR = h;
            int maxR = 0;
            int minC = w;
            int maxC = 0;
            int area = 0;
            while (sp > 0) {
                int p = stack[--sp];
                int pr = p / w;
                int pc = p % w;
                area++;
                if (pr < minR) {
                    minR = pr;
                }
                if (pr > maxR) {
                    maxR = pr;
                }
                if (pc < minC) {
                    minC = pc;
                }
                if (pc > maxC) {
                    maxC = pc;
                }
                if (pr > 0 && !bin[p - w] && prob[pr - 1][pc] >= DET_TH) {
                    bin[p - w] = true;
                    stack[sp++] = p - w;
                }
                if (pr < h - 1 && !bin[p + w] && prob[pr + 1][pc] >= DET_TH) {
                    bin[p + w] = true;
                    stack[sp++] = p + w;
                }
                if (pc > 0 && !bin[p - 1] && prob[pr][pc - 1] >= DET_TH) {
                    bin[p - 1] = true;
                    stack[sp++] = p - 1;
                }
                if (pc < w - 1 && !bin[p + 1] && prob[pr][pc + 1] >= DET_TH) {
                    bin[p + 1] = true;
                    stack[sp++] = p + 1;
                }
            }
            if (area < minArea) {
                continue;
            }
            // 官方 unclip：offset = area * ratio / perimeter
            int bw = maxC - minC + 1;
            int bh = maxR - minR + 1;
            float dist = (bw * (float) bh * UNCLIP)
                    / (2f * (bw + bh));
            int l = Math.max(0, Math.round((minC - dist) / scale));
            int t = Math.max(0, Math.round((minR - dist) / scale));
            int r = (int) Math.min(srcW, Math.round((maxC + 1 + dist) / scale));
            int b = (int) Math.min(srcH, Math.round((maxR + 1 + dist) / scale));
            if (r - l >= 8 && b - t >= 8) {
                out.add(new Rect(l, t, r, b));
            }
        }
        return out;
    }

    // ------------------------------------------------------ 文本识别

    private static final class RecResult {
        final String text;
        final float conf;

        RecResult(String text, float conf) {
            this.text = text;
            this.conf = conf;
        }
    }

    // ------------------------------------------------------ 公共工具

    private static String inputName(OrtSession s) {
        return s.getInputNames().iterator().next();
    }

    /** ARGB → 归一化 NCHW float（Paddle 标准均值/方差）。 */
    private static float[] toChwNorm(int[] argb, int w, int h) {
        float[] out = new float[3 * w * h];
        float[] mean = {0.485f, 0.456f, 0.406f};
        float[] std = {0.229f, 0.224f, 0.225f};
        int plane = w * h;
        for (int i = 0; i < plane; i++) {
            int px = argb[i];
            out[i] = (((px >> 16) & 0xFF) / 255f - mean[0]) / std[0];
            out[plane + i] = (((px >> 8) & 0xFF) / 255f - mean[1]) / std[1];
            out[2 * plane + i] = ((px & 0xFF) / 255f - mean[2]) / std[2];
        }
        return out;
    }

    /** rec 专用归一化：ARGB → NCHW planar，(x/255 - 0.5) / 0.5（PP-OCR 官方）。 */
    private static float[] recChwNorm(int[] argb, int w, int h) {
        float[] out = new float[3 * w * h];
        int plane = w * h;
        for (int i = 0; i < plane; i++) {
            int px = argb[i];
            out[i] = (((px >> 16) & 0xFF) / 255f - 0.5f) * 2f;
            out[plane + i] = (((px >> 8) & 0xFF) / 255f - 0.5f) * 2f;
            out[2 * plane + i] = ((px & 0xFF) / 255f - 0.5f) * 2f;
        }
        return out;
    }

    /** 输入尺寸自检：不符直接抛带数字的清晰错误（v2.24.72）。 */
    private static void checkSize(float[] input, long expect, String tag) {
        if (input.length != expect) {
            throw new IllegalStateException("Paddle[" + tag + "] 输入尺寸异常: "
                    + input.length + " != " + expect);
        }
    }

    private static java.nio.ByteBuffer floatToBytes(float[] arr) {
        java.nio.ByteBuffer bb =
                java.nio.ByteBuffer.allocateDirect(arr.length * 4)
                        .order(java.nio.ByteOrder.nativeOrder());
        for (float v : arr) {
            bb.putFloat(v);
        }
        bb.rewind();
        return bb;
    }
}
