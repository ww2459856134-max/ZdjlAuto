package com.zdjl.auto.service;

import android.graphics.Bitmap;
import android.graphics.Rect;

import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.Text;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * v2.24.66 OCR 共享识别核心：文字识别（OCR_TEXT）与找字点击（OCR_FIND）
 * 共用的 ML Kit 同步识别入口。
 *
 * <p>内置三项增强：
 * <ul>
 *   <li>置信度过滤：低于阈值的行丢弃（默认 60%，0=用默认）</li>
 *   <li>只留字符：1=只留数字（含小数点/负号），2=数字+字母</li>
 *   <li>预处理：复用 ImageFilter 滤镜配置（灰度/二值化/对比度等）</li>
 * </ul>
 */
public final class OcrCore {

    /** 识别出的一行文字：内容 + 置信度 + 在送识别图上的包围框。 */
    public static final class Line {
        public final String text;
        public final float conf;
        public final Rect box;

        Line(String text, float conf, Rect box) {
            this.text = text;
            this.conf = conf;
            this.box = box;
        }
    }

    private OcrCore() {
    }

    /** 小字放大：宽或高低于该值时放大 2 倍送识别（上限 2048）。 */
    private static final int SMALL_SIDE = 400;

    /**
     * 同步识别一张图，返回过滤后的行列表（识别失败抛异常）。
     *
     * @param confPct 置信度下限百分比（0=用默认 60）
     * @param keep    只留字符：0=全部 1=只留数字 2=数字+字母
     */
    public static List<Line> recognize(Bitmap bmp, int confPct, int keep)
            throws Exception {
        InputImage img = InputImage.fromBitmap(bmp, 0);
        TextRecognizer client = TextRecognition.getClient(
                new ChineseTextRecognizerOptions.Builder().build());
        try {
            Text result = Tasks.await(client.process(img), 15,
                    TimeUnit.SECONDS);
            List<Line> out = new ArrayList<>();
            if (result == null) {
                return out;
            }
            float minConf = confPct > 0 ? Math.min(99, confPct) / 100f : 0.6f;
            for (Text.TextBlock blk : result.getTextBlocks()) {
                if (blk.getLines() == null) {
                    continue;
                }
                for (Text.Line ln : blk.getLines()) {
                    String t = ln.getText() == null
                            ? "" : ln.getText().trim();
                    if (t.isEmpty()) {
                        continue;
                    }
                    float c = ln.getConfidence();
                    if (c > 0 && c < minConf) {
                        continue;
                    }
                    if (keep == 1) {
                        t = t.replaceAll("[^0-9.\\-]", "");
                    } else if (keep == 2) {
                        t = t.replaceAll("[^0-9A-Za-z.\\-]", "");
                    }
                    if (t.isEmpty()) {
                        continue;
                    }
                    Rect bb = ln.getBoundingBox();
                    out.add(new Line(t, c,
                            bb != null ? new Rect(bb) : new Rect(0, 0, 1, 1)));
                }
            }
            return out;
        } finally {
            client.close();
        }
    }

    /** 行列表拼回全文（\n 分隔）。 */
    public static String joinLines(List<Line> lines) {
        StringBuilder sb = new StringBuilder();
        if (lines != null) {
            for (Line l : lines) {
                if (sb.length() > 0) {
                    sb.append('\n');
                }
                sb.append(l.text);
            }
        }
        return sb.toString();
    }

    /** 小字放大：宽或高不足时 2 倍放大（返回新图；无需放大返回原图）。 */
    public static Bitmap upscaleSmall(Bitmap src) {
        if (src == null || src.getWidth() >= SMALL_SIDE
                || src.getHeight() >= SMALL_SIDE) {
            return src;
        }
        int nw = Math.min(2048, src.getWidth() * 2);
        int nh = Math.min(2048, src.getHeight() * 2);
        Bitmap up = Bitmap.createScaledBitmap(src, nw, nh, true);
        return (up != src) ? up : src;
    }

    /**
     * 滤镜预处理：按配置灰度化 + 滤镜链，重建 ARGB 图返回。
     * cfg 为空或未启用时返回原图。
     */
    public static Bitmap preprocess(Bitmap src, ImageFilter.Config cfg) {
        if (src == null || cfg == null || !cfg.active()) {
            return src;
        }
        try {
            int w = src.getWidth();
            int h = src.getHeight();
            int[] gray = ImageFilter.apply(
                    ImageFilter.grayOf(src, 0, 0, w, h, cfg), w, h, cfg);
            int[] argb = new int[w * h];
            for (int i = 0; i < argb.length; i++) {
                int g = gray[i] < 0 ? 0 : (gray[i] > 255 ? 255 : gray[i]);
                argb[i] = 0xFF000000 | (g << 16) | (g << 8) | g;
            }
            return Bitmap.createBitmap(argb, w, h, Bitmap.Config.ARGB_8888);
        } catch (Throwable t) {
            return src; // 滤镜失败不阻塞识别
        }
    }
}
