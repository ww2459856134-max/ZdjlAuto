package com.zdjl.auto.service;

import android.graphics.Bitmap;
import android.graphics.Rect;

/**
 * 图片识别入口：Bitmap 进、MatchResult 出；算法全部委托给
 * {@link ImageMatchCore}（v2.4.0 全量重写的朴素 NCC 实现）。
 *
 * <p>本类只负责：搜索区域求交、像素读出与灰度化、诊断字段维护。
 * 算法正确性由 ImageMatchCore 在桌面 JVM 与 Python 同构实现
 * 逐位对拍保证。
 */
public final class ImageMatcher {

    private ImageMatcher() {
    }

    /** 诊断用：最近一次 match 的最高得分（0-100，未过阈值也记录）。 */
    public static volatile int lastBestScore = -1;
    /** 诊断用：最近一次 match 的截屏尺寸（排查黑屏/尺寸异常）。 */
    public static volatile int lastScreenW;
    public static volatile int lastScreenH;
    /** 诊断用：最高分位置与模板尺寸（lastBestX=-1 表示无有效结果）。 */
    public static volatile int lastBestX = -1;
    public static volatile int lastBestY = -1;
    public static volatile int lastBestW;
    public static volatile int lastBestH;
    /** 诊断用：粗扫得分前 5 候选描述。 */
    public static volatile String lastTopCandidates = "";
    /** 诊断用：最佳命中对应的缩放比（多尺度匹配）。 */
    public static volatile double lastScale = 1.0;

    /** 匹配结果：屏幕像素坐标（左上角+尺寸）与得分。 */
    public static class MatchResult {
        public final int x;
        public final int y;
        public final int w;
        public final int h;
        public final int score;
        /** 命中处的缩放比（多尺度匹配时 &lt;1 表示目标比模板小）。 */
        public final double scale;

        MatchResult(int x, int y, int w, int h, int score) {
            this(x, y, w, h, score, 1.0);
        }

        MatchResult(int x, int y, int w, int h, int score, double scale) {
            this.x = x;
            this.y = y;
            this.w = w;
            this.h = h;
            this.score = score;
            this.scale = scale;
        }

        /** 命中区域中心 X（点击用）。 */
        public int centerX() {
            return x + w / 2;
        }

        /** 命中区域中心 Y（点击用）。 */
        public int centerY() {
            return y + h / 2;
        }
    }

    /**
     * 在屏幕截图中查找模板。
     *
     * @param screen   屏幕截图
     * @param tpl      模板图
     * @param region   搜索区域（屏幕坐标，null 表示全屏）
     * @param minScore 最低得分要求（0-99）
     * @return 得分最高的命中；区域非法或得分不达标返回 null
     */
    public static MatchResult match(Bitmap screen, Bitmap tpl, Rect region, int minScore) {
        return match(screen, tpl, region, minScore, null);
    }

    /**
     * 单目标匹配（v2.8.0：支持预处理滤镜与多尺度缩放）。
     *
     * @param filters 预处理滤镜配置（null=无滤镜）
     * @param scales  缩放比数组（null/空=仅原尺寸 1.0）；多档时取全局最高分
     */
    public static MatchResult match(Bitmap screen, Bitmap tpl, Rect region,
                                    int minScore, ImageFilter.Config filters) {
        return match(screen, tpl, region, minScore, filters, null);
    }

    /**
     * 单目标匹配（完整参数）。
     *
     * @param scales 缩放比数组（如 {1.0, 0.8, 1.2}），null/空表示只用 1.0
     */
    public static MatchResult match(Bitmap screen, Bitmap tpl, Rect region,
                                    int minScore, ImageFilter.Config filters,
                                    double[] scales) {
        if (screen == null || tpl == null) {
            return null;
        }
        int tplW = tpl.getWidth();
        int tplH = tpl.getHeight();
        if (tplW < 4 || tplH < 4 || tplW > screen.getWidth()
                || tplH > screen.getHeight()) {
            return null;
        }

        // ---- 搜索区域：与屏幕求交，必须装得下模板 ----
        int rx = 0;
        int ry = 0;
        int rw = screen.getWidth();
        int rh = screen.getHeight();
        if (region != null) {
            rx = Math.max(0, region.left);
            ry = Math.max(0, region.top);
            rw = Math.min(screen.getWidth(), region.right) - rx;
            rh = Math.min(screen.getHeight(), region.bottom) - ry;
        }
        lastScreenW = screen.getWidth();
        lastScreenH = screen.getHeight();
        if (rw < tplW || rh < tplH) {
            lastBestScore = -1;
            lastBestX = -1;
            lastTopCandidates = "";
            return null;
        }

        // ---- 像素读出 + 灰度化 + 滤镜（模板/屏幕走同一管线）----
        ImageFilter.Config cfg = filters == null ? ImageFilter.NONE : filters;
        int[] sGray = ImageFilter.grayOf(screen, rx, ry, rw, rh, cfg);
        int[] tGray = ImageFilter.grayOf(tpl, 0, 0, tplW, tplH, cfg);
        int[] tMask = buildMask(cfg, tplW, tplH);

        // ---- 多尺度逐档匹配，取全局最高分 ----
        double[] scs = (scales == null || scales.length == 0)
                ? new double[]{1.0} : scales;
        ImageMatchCore.Result best = null;
        ImageMatcher.lastScale = 1.0;
        for (double sc : scs) {
            int tw2 = Math.max(4, (int) Math.round(tplW * sc));
            int th2 = Math.max(4, (int) Math.round(tplH * sc));
            // 缩放过大的模板装不下就跳过该档
            if (tw2 > rw || th2 > rh || tw2 < 4 || th2 < 4) {
                continue;
            }
            ImageMatchCore.Result r = ImageMatchCore.match(
                    sGray, rw, rh, tGray, tplW, tplH, rx, ry, sc, tMask);
            if (r != null && (best == null || r.ncc > best.ncc)) {
                best = r;
                lastScale = sc;
            }
        }
        if (best == null) {
            lastBestScore = -1;
            lastBestX = -1;
            lastTopCandidates = "";
            return null;
        }
        ImageMatchCore.Result r = best;

        lastBestScore = r.score();
        lastBestX = r.x;
        lastBestY = r.y;
        lastBestW = r.w;
        lastBestH = r.h;
        lastTopCandidates = r.topCandidates;
        if (lastBestScore < minScore) {
            return null;
        }
        return new MatchResult(r.x, r.y, r.w, r.h, r.score(), r.scale);
    }

    /**
     * 多目标匹配：找出屏幕上所有相似度 ≥ minScore 的位置（IoU 去重），
     * 按得分降序排列。「测试匹配」用：一次框出全部相似图片并标注分数。
     *
     * @param screen   屏幕截图
     * @param tpl      模板图
     * @param region   搜索区域（屏幕坐标，null 表示全屏）
     * @param minScore 相似度下限（0-99）
     * @param maxCount 最多返回个数
     */
    public static MatchResult[] matchAll(Bitmap screen, Bitmap tpl, Rect region,
                                         int minScore, int maxCount) {
        return matchAll(screen, tpl, region, minScore, maxCount, null, null);
    }

    /**
     * 多目标匹配（v2.8.0：支持预处理滤镜与多尺度缩放）。
     *
     * @param filters 预处理滤镜配置（null=无滤镜）
     * @param scales  缩放比数组（null/空=仅 1.0）；多档时各档结果合并去重
     */
    public static MatchResult[] matchAll(Bitmap screen, Bitmap tpl, Rect region,
                                         int minScore, int maxCount,
                                         ImageFilter.Config filters,
                                         double[] scales) {
        return matchAll(screen, tpl, region, minScore, maxCount, filters,
                scales, 0);
    }

    /**
     * 多目标匹配（v2.24.56：支持匹配算法选择）。
     *
     * @param matchMode 0=普通整模板 NCC；1=分块投票（抗遮挡，4×4 分块
     *                  多数命中即通过，得分=块命中率）
     */
    public static MatchResult[] matchAll(Bitmap screen, Bitmap tpl, Rect region,
                                         int minScore, int maxCount,
                                         ImageFilter.Config filters,
                                         double[] scales, int matchMode) {
        if (screen == null || tpl == null || maxCount <= 0) {
            return new MatchResult[0];
        }
        int tplW = tpl.getWidth();
        int tplH = tpl.getHeight();
        if (tplW < 4 || tplH < 4 || tplW > screen.getWidth()
                || tplH > screen.getHeight()) {
            return new MatchResult[0];
        }
        int rx = 0;
        int ry = 0;
        int rw = screen.getWidth();
        int rh = screen.getHeight();
        if (region != null) {
            rx = Math.max(0, region.left);
            ry = Math.max(0, region.top);
            rw = Math.min(screen.getWidth(), region.right) - rx;
            rh = Math.min(screen.getHeight(), region.bottom) - ry;
        }
        if (rw < tplW || rh < tplH) {
            return new MatchResult[0];
        }
        ImageFilter.Config cfg = filters == null ? ImageFilter.NONE : filters;
        // v2.24.58 彩色匹配：R/G/B 三通道独立数组（仅灰度/彩色用；滤镜不适用，
        // 彩色模式本身就是抗撞色方案）
        if (matchMode == 2) {
            int[][] sCh = new int[][]{
                    ImageFilter.channelOf(screen, rx, ry, rw, rh, 0),
                    ImageFilter.channelOf(screen, rx, ry, rw, rh, 1),
                    ImageFilter.channelOf(screen, rx, ry, rw, rh, 2)};
            int[][] tCh = new int[][]{
                    ImageFilter.channelOf(tpl, 0, 0, tplW, tplH, 0),
                    ImageFilter.channelOf(tpl, 0, 0, tplW, tplH, 1),
                    ImageFilter.channelOf(tpl, 0, 0, tplW, tplH, 2)};
            ImageMatchCore.Result[] crs = ImageMatchCore.colorMatchAll(
                    sCh, rw, rh, tCh, tplW, tplH, rx, ry,
                    Math.max(0, minScore) / 100.0, maxCount);
            MatchResult[] out2 = new MatchResult[crs.length];
            for (int i = 0; i < crs.length; i++) {
                out2[i] = new MatchResult(crs[i].x, crs[i].y, crs[i].w,
                        crs[i].h, crs[i].score(), 1.0);
            }
            return out2;
        }
        int[] sGray = ImageFilter.grayOf(screen, rx, ry, rw, rh, cfg);
        int[] tGray = ImageFilter.grayOf(tpl, 0, 0, tplW, tplH, cfg);
        int[] tMask = buildMask(cfg, tplW, tplH);

        double[] scs = (scales == null || scales.length == 0)
                ? new double[]{1.0} : scales;
        java.util.List<MatchResult> all = new java.util.ArrayList<>();
        for (double sc : scs) {
            int tw2 = Math.max(4, (int) Math.round(tplW * sc));
            int th2 = Math.max(4, (int) Math.round(tplH * sc));
            if (tw2 > rw || th2 > rh || tw2 < 4 || th2 < 4) {
                continue;
            }
            ImageMatchCore.Result[] rs = matchMode == 1 && sc == 1.0
                    ? ImageMatchCore.featureMatchAll(
                            sGray, rw, rh, tGray, tplW, tplH, rx, ry,
                            Math.max(0, minScore) / 100.0, maxCount)
                    : ImageMatchCore.matchAll(
                            sGray, rw, rh, tGray, tplW, tplH, rx, ry,
                            Math.max(0, minScore) / 100.0, maxCount, sc, tMask);
            for (ImageMatchCore.Result r : rs) {
                all.add(new MatchResult(r.x, r.y, r.w, r.h, r.score(), r.scale));
            }
        }
        // 多档合并：按分数降序，并对不同档位的重叠框做去重（IoU>0.35）
        all.sort((a, b) -> Integer.compare(b.score, a.score));
        java.util.List<MatchResult> out = new java.util.ArrayList<>();
        for (MatchResult m : all) {
            boolean dup = false;
            for (MatchResult kept : out) {
                if (iou(m, kept) > 0.35) {
                    dup = true;
                    break;
                }
            }
            if (!dup) {
                out.add(m);
                if (out.size() >= maxCount) {
                    break;
                }
            }
        }
        return out.toArray(new MatchResult[0]);
    }

    /** 两矩形交并比（去重用）。 */
    private static double iou(MatchResult a, MatchResult b) {
        int x1 = Math.max(a.x, b.x);
        int y1 = Math.max(a.y, b.y);
        int x2 = Math.min(a.x + a.w, b.x + b.w);
        int y2 = Math.min(a.y + a.h, b.y + b.h);
        int iw = Math.max(0, x2 - x1);
        int ih = Math.max(0, y2 - y1);
        double inter = (double) iw * ih;
        double union = (double) a.w * a.h + (double) b.w * b.h - inter;
        return union <= 0 ? 0 : inter / union;
    }

    /** 按滤镜配置构建模板屏蔽掩码（1=有效，0=屏蔽；无屏蔽返回 null）。
     *  v2.24.51：支持多矩形（maskRects）。 */
    private static int[] buildMask(ImageFilter.Config cfg, int tw, int th) {
        if (cfg == null || cfg.maskRects == null || cfg.maskRects.length == 0) {
            return null;
        }
        int[] m = new int[tw * th];
        java.util.Arrays.fill(m, 1);
        for (int[] rect : cfg.maskRects) {
            int x1 = Math.max(0, rect[0]);
            int y1 = Math.max(0, rect[1]);
            int x2 = Math.min(tw, rect[0] + rect[2]);
            int y2 = Math.min(th, rect[1] + rect[3]);
            for (int y = y1; y < y2; y++) {
                for (int x = x1; x < x2; x++) {
                    m[y * tw + x] = 0;
                }
            }
        }
        return m;
    }
}
