package com.zdjl.auto.service;

/**
 * 图片匹配算法核心（v2.4.0 全量重写）。
 *
 * <p><b>为什么重写</b>：v2.2.9 的积分图实现存在 stride 错位 bug（查询行距
 * 少 1），导致 NCC 算出 1837 等违反数学边界的值，表现为「稳定 100 分但
 * 命中位置随机」。重写原则：<b>不使用积分图</b>——朴素单遍窗口统计，
 * 一个循环同时累加 Σx、Σx²、Σxy，没有任何索引技巧，正确性一目了然。
 *
 * <p><b>本类零 Android 依赖</b>（纯 Java 数组进出），可在桌面 JVM 直接
 * 用真实截屏数据运行，与 Python 同构实现逐位对拍后再进 APK。
 *
 * <p>算法：两级扫描。
 * <ol>
 *   <li><b>粗扫</b>：屏幕与模板都按 f×f 块平均降采样（f 自适应，受计算量
 *       预算约束），降采样网格上逐窗口朴素 NCC，步长 1，取最高分；</li>
 *   <li><b>精扫</b>：只对粗扫最优位置，在原分辨率上枚举 ±f 物理像素内的
 *       全部整数偏移窗口，朴素 NCC 取最高——精度到 1 像素。</li>
 * </ol>
 *
 * <p>NCC 定义（与 OpenCV TM_CCOEFF_NORMED 同义）：
 * ncc = cov(x,t) / (σx·σt)，∈[-1,1]，对线性亮度/对比度变化免疫。
 */
public final class ImageMatchCore {

    /** 粗扫降采样下模板最小边的目标像素数。 */
    public static final int COARSE_MIN_EDGE = 28;
    /** 粗扫计算量预算：窗口数 × 每窗采样点数。 */
    public static final long SCAN_BUDGET = 60_000_000L;

    private ImageMatchCore() {
    }

    /** 匹配结果（屏幕像素坐标，左上角 + 尺寸 + 得分）。 */
    public static final class Result {
        public final int x;
        public final int y;
        public final int w;
        public final int h;
        public final double ncc;
        /** 粗扫 top5 候选描述，"(cx,cy)分数 …"，诊断用。 */
        public final String topCandidates;
        /** 命中处的缩放比（1.0=原尺寸；多尺度匹配时 <1 表示目标比模板小）。 */
        public final double scale;

        Result(int x, int y, int w, int h, double ncc, String top) {
            this(x, y, w, h, ncc, top, 1.0);
        }

        Result(int x, int y, int w, int h, double ncc, String top,
               double scale) {
            this.x = x;
            this.y = y;
            this.w = w;
            this.h = h;
            this.ncc = ncc;
            this.topCandidates = top;
            this.scale = scale;
        }

        public int centerX() {
            return x + w / 2;
        }

        public int centerY() {
            return y + h / 2;
        }

        public int score() {
            return (int) Math.max(0, Math.min(100, Math.round(ncc * 100)));
        }
    }

    /**
     * 在灰度化的屏幕区域中查找模板。
     *
     * @param sGray 屏幕区域灰度（行优先，w×h，值 0-255）
     * @param tGray 模板灰度（行优先，tw×th）
     * @param ox    屏幕区域在整屏中的 X 偏移（结果坐标补偿）
     * @param oy    屏幕区域在整屏中的 Y 偏移
     */
    public static Result match(int[] sGray, int w, int h,
                               int[] tGray, int tw, int th,
                               int ox, int oy) {
        return match(sGray, w, h, tGray, tw, th, ox, oy, 1.0);
    }

    /**
     * 单目标匹配（支持模板缩放）。
     *
     * @param scale 模板缩放比：1.0=原尺寸；&lt;1 表示目标比模板小（模板需缩小），
     *              &gt;1 表示目标比模板大。缩放按最近邻抽点（保持灰度不失真）。
     */
    public static Result match(int[] sGray, int w, int h,
                               int[] tGray, int tw, int th,
                               int ox, int oy, double scale) {
        return match(sGray, w, h, tGray, tw, th, ox, oy, scale, null);
    }

    /**
     * 单目标匹配（支持模板缩放与屏蔽掩码）。
     *
     * @param scale 模板缩放比：1.0=原尺寸；&lt;1 表示目标比模板小（模板需缩小），
     *              &gt;1 表示目标比模板大。缩放按最近邻抽点（保持灰度不失真）。
     * @param tMask 模板屏蔽掩码（与 tGray 同尺寸，0=屏蔽/1=有效，null=全有效）。
     *              精扫阶段完全跳过被屏蔽像素（动态内容不参与 NCC）；
     *              粗扫阶段被屏蔽像素已由滤镜层填中性灰，作近似。
     */
    public static Result match(int[] sGray, int w, int h,
                               int[] tGray, int tw, int th,
                               int ox, int oy, double scale, int[] tMask) {
        double sc = (scale <= 0 || Math.abs(scale - 1.0) < 1e-6) ? 1.0 : scale;
        int tw2 = Math.max(4, (int) Math.round(tw * sc));
        int th2 = Math.max(4, (int) Math.round(th * sc));
        int[] t2 = sc == 1.0 ? tGray : resample(tGray, tw, th, tw2, th2);
        int[] m2 = tMask;
        if (sc != 1.0 && tMask != null) {
            m2 = resample(tMask, tw, th, tw2, th2);
        }
        if (t2 == null) {
            return null;
        }
        Result r = match1(sGray, w, h, t2, tw2, th2, ox, oy, m2);
        if (r == null) {
            return null;
        }
        // 结果尺寸回填为缩放后模板尺寸（框选/点击以此为准）
        return new Result(r.x, r.y, tw2, th2, r.ncc, r.topCandidates, sc);
    }

    /**
     * 最近邻重采样（灰度）：多尺度匹配用。sc 缩放后像素少/多都按比例取最近点。
     *
     * @return 重采样后的灰度数组；参数非法返回 null
     */
    public static int[] resample(int[] src, int sw, int sh, int dw, int dh) {
        if (src == null || sw <= 0 || sh <= 0 || dw <= 0 || dh <= 0) {
            return null;
        }
        int[] out = new int[dw * dh];
        for (int y = 0; y < dh; y++) {
            int sy = (int) ((y + 0.5) * sh / dh);
            if (sy >= sh) {
                sy = sh - 1;
            }
            int sRow = sy * sw;
            int dRow = y * dw;
            for (int x = 0; x < dw; x++) {
                int sx = (int) ((x + 0.5) * sw / dw);
                if (sx >= sw) {
                    sx = sw - 1;
                }
                out[dRow + x] = src[sRow + sx];
            }
        }
        return out;
    }

    private static Result match1(int[] sGray, int w, int h,
                                 int[] tGray, int tw, int th,
                                 int ox, int oy) {
        return match1(sGray, w, h, tGray, tw, th, ox, oy, null);
    }

    private static Result match1(int[] sGray, int w, int h,
                                 int[] tGray, int tw, int th,
                                 int ox, int oy, int[] tMask) {
        if (sGray == null || tGray == null || tw < 4 || th < 4
                || tw > w || th > h || w <= 0 || h <= 0) {
            return null;
        }

        // ---- 模板统计（固定）----
        int tn = tw * th;
        double tSum = 0;
        double tSqSum = 0;
        for (int i = 0; i < tn; i++) {
            double v = tGray[i];
            tSum += v;
            tSqSum += v * v;
        }
        double tMean = tSum / tn;
        double tVar = tSqSum / tn - tMean * tMean;
        double tStd = tVar > 0 ? Math.sqrt(tVar) : 0;
        if (tStd <= 0) {
            return null; // 纯色模板无区分力
        }

        // ---- 粗扫：自适应降采样系数（计算量预算内取最小 f，保精度）----
        // 从 f=1 起步逐级翻倍直到达标——不能只依赖初始值，
        // 否则小模板（minEdge<2*COARSE_MIN_EDGE 时 f 初始为 1）会跳过预算检查
        int minEdge = Math.min(tw, th);
        int f = 1;
        while (true) {
            long cost = (long) Math.max(1, w / f - tw / f + 1)
                    * Math.max(1, h / f - th / f + 1)
                    * (long) Math.max(1, tw / f) * Math.max(1, th / f);
            if (cost <= SCAN_BUDGET || f >= minEdge) {
                break;
            }
            f *= 2;
        }

        int sw = Math.max(1, w / f);
        int sh = Math.max(1, h / f);
        int cw = Math.max(1, tw / f);
        int ch = Math.max(1, th / f);
        int[] sG = blockMean(sGray, w, h, f, sw, sh);
        int[] tG = blockMean(tGray, tw, th, f, cw, ch);

        int cn = cw * ch;
        double ctSum = 0;
        double ctSqSum = 0;
        for (int i = 0; i < cn; i++) {
            double v = tG[i];
            ctSum += v;
            ctSqSum += v * v;
        }
        double ctMean = ctSum / cn;
        double ctVar = ctSqSum / cn - ctMean * ctMean;
        double ctStd = ctVar > 0 ? Math.sqrt(ctVar) : 0;

        int maxSX = sw - cw;
        int maxSY = sh - ch;
        double bestNcc = -2;
        int bestSX = 0;
        int bestSY = 0;
        double[] topNcc = new double[5];
        int[] topX = new int[5];
        int[] topY = new int[5];
        // v2.37.55 native 优先：粗扫整段循环进 C（OpenMP 并行），失败走 Java
        if (MatchNative.ok) {
            double[] r = MatchNative.nccScan(sG, sw, tG, cw, ch, ctMean,
                    ctStd, maxSX, maxSY, 0.0);
            bestNcc = r[0];
            bestSX = (int) r[1];
            bestSY = (int) r[2];
            int cnCnt = (int) r[3];
            for (int i = 0; i < cnCnt; i++) {
                double ncc = r[4 + i * 3];
                int sx = (int) r[5 + i * 3];
                int sy = (int) r[6 + i * 3];
                if (ncc > topNcc[4]) {
                    for (int k = 0; k < 5; k++) {
                        if (ncc > topNcc[k]) {
                            for (int j = 4; j > k; j--) {
                                topNcc[j] = topNcc[j - 1];
                                topX[j] = topX[j - 1];
                                topY[j] = topY[j - 1];
                            }
                            topNcc[k] = ncc;
                            topX[k] = sx;
                            topY[k] = sy;
                            break;
                        }
                    }
                }
            }
        } else {
            for (int sy = 0; sy <= maxSY; sy++) {
                for (int sx = 0; sx <= maxSX; sx++) {
                    double ncc = naiveNcc(sG, sw, tG, cw, ch, cn, ctMean, ctStd, sx, sy);
                    if (ncc > bestNcc) {
                        bestNcc = ncc;
                        bestSX = sx;
                        bestSY = sy;
                    }
                    if (ncc > topNcc[4]) {
                        for (int i = 0; i < 5; i++) {
                            if (ncc > topNcc[i]) {
                                for (int j = 4; j > i; j--) {
                                    topNcc[j] = topNcc[j - 1];
                                    topX[j] = topX[j - 1];
                                    topY[j] = topY[j - 1];
                                }
                                topNcc[i] = ncc;
                                topX[i] = sx;
                                topY[i] = sy;
                                break;
                            }
                        }
                    }
                }
            }
        }

        // ---- 精扫：粗扫峰邻域 ±f 像素内，原分辨率逐步长枚举 ----
        // 有屏蔽掩码时用"剔除式"NCC：动态内容像素完全不参与（比 128 填充准得多）
        double finalNcc = bestNcc;
        int fineX = Math.min(w - tw, bestSX * f);
        int fineY = Math.min(h - th, bestSY * f);
        int baseX = bestSX * f;
        int baseY = bestSY * f;
        int x0 = Math.max(0, baseX - f);
        int y0 = Math.max(0, baseY - f);
        int x1 = Math.min(w - tw, baseX + f);
        int y1 = Math.min(h - th, baseY + f);
        // 掩码统计：有效像素数与均值/方差（仅掩码版本需要）
        int validN = -1;
        double mMean = 0;
        double mStd = 0;
        if (tMask != null) {
            int vn = 0;
            double vs = 0;
            double vsq = 0;
            for (int i = 0; i < tn; i++) {
                if (tMask[i] != 0) {
                    vn++;
                    double v = tGray[i];
                    vs += v;
                    vsq += v * v;
                }
            }
            if (vn >= 16) {
                validN = vn;
                mMean = vs / vn;
                double mv = vsq / vn - mMean * mMean;
                mStd = mv > 0 ? Math.sqrt(mv) : 0;
            }
        }
        // v2.37.55 native 优先：精扫整段循环进 C
        if (MatchNative.ok) {
            double[] r;
            if (tMask != null && validN > 0 && mStd > 0) {
                r = MatchNative.nccFineMasked(sGray, w, tGray, tw, th,
                        mMean, mStd, x0, x1, y0, y1, tMask, validN,
                        finalNcc, fineX, fineY);
            } else {
                r = MatchNative.nccFine(sGray, w, tGray, tw, th,
                        tMean, tStd, x0, x1, y0, y1,
                        finalNcc, fineX, fineY);
            }
            finalNcc = r[0];
            fineX = (int) r[1];
            fineY = (int) r[2];
        } else {
            for (int py = y0; py <= y1; py++) {
                for (int px = x0; px <= x1; px++) {
                    double ncc = tMask != null && validN > 0 && mStd > 0
                            ? naiveNccMasked(sGray, w, tGray, tw, th,
                                    mMean, mStd, px, py, tMask, validN)
                            : naiveNcc(sGray, w, tGray, tw, th, tn, tMean, tStd,
                                    px, py);
                    if (ncc > finalNcc) {
                        finalNcc = ncc;
                        fineX = px;
                        fineY = py;
                    }
                }
            }
        }

        // ---- top5 候选串（诊断；top1 用精扫后位置）----
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 5; i++) {
            if (topNcc[i] <= 0) {
                break;
            }
            int ccx = ox + topX[i] * f + tw / 2;
            int ccy = oy + topY[i] * f + th / 2;
            int cs = i == 0
                    ? (int) Math.round(Math.max(0, Math.min(1, finalNcc)) * 100)
                    : (int) Math.round(topNcc[i] * 100);
            sb.append('(').append(ccx).append(',').append(ccy).append(')')
                    .append(cs).append(' ');
        }

        return new Result(ox + fineX, oy + fineY, tw, th, finalNcc,
                sb.toString().trim());
    }

    /**
     * 多目标匹配：找出屏幕上<b>所有</b>相似度达到 minScore 的位置。
     *
     * <p>流程：粗扫收集全部 ncc ≥ minScore·0.75 的降采样候选（宽松留余量）→
     * 粗扫网格上按位置去重（邻域合并）→ 逐候选精扫（±f 邻域原分辨率）→
     * 精扫结果做 IoU 非极大值抑制（NMS）→ 按分数降序取前 maxCount 个且
     * ncc ≥ minScore。单个最优匹配请用 {@link #match}（更快，只精扫 top1）。
     *
     * @param minScore 相似度下限（0-1，如 0.8 表示 80 分）
     * @param maxCount 最多返回个数
     */
    public static Result[] matchAll(int[] sGray, int w, int h,
                                    int[] tGray, int tw, int th,
                                    int ox, int oy,
                                    double minScore, int maxCount) {
        return matchAll(sGray, w, h, tGray, tw, th, ox, oy,
                minScore, maxCount, 1.0);
    }

    /**
     * 多目标匹配（支持模板缩放）。语义同 {@link #matchAll(int[], int, int,
     * int[], int, int, int, int, double, int)}，额外接受缩放比。
     */
    public static Result[] matchAll(int[] sGray, int w, int h,
                                    int[] tGray, int tw, int th,
                                    int ox, int oy,
                                    double minScore, int maxCount,
                                    double scale) {
        return matchAll(sGray, w, h, tGray, tw, th, ox, oy,
                minScore, maxCount, scale, null);
    }

    /**
     * 多目标匹配（支持模板缩放与屏蔽掩码）。掩码语义同
     * {@link #match(int[], int, int, int[], int, int, int, int, double, int[])}。
     */
    public static Result[] matchAll(int[] sGray, int w, int h,
                                    int[] tGray, int tw, int th,
                                    int ox, int oy,
                                    double minScore, int maxCount,
                                    double scale, int[] tMask) {
        double sc = (scale <= 0 || Math.abs(scale - 1.0) < 1e-6) ? 1.0 : scale;
        if (sc != 1.0) {
            int tw2 = Math.max(4, (int) Math.round(tw * sc));
            int th2 = Math.max(4, (int) Math.round(th * sc));
            int[] t2 = resample(tGray, tw, th, tw2, th2);
            int[] m2 = tMask != null ? resample(tMask, tw, th, tw2, th2) : null;
            if (t2 == null) {
                return new Result[0];
            }
            Result[] rs = matchAll1(sGray, w, h, t2, tw2, th2, ox, oy,
                    minScore, maxCount, m2);
            Result[] out = new Result[rs.length];
            for (int i = 0; i < rs.length; i++) {
                out[i] = new Result(rs[i].x, rs[i].y, tw2, th2, rs[i].ncc,
                        rs[i].topCandidates, sc);
            }
            return out;
        }
        return matchAll1(sGray, w, h, tGray, tw, th, ox, oy, minScore, maxCount,
                tMask);
    }

    private static Result[] matchAll1(int[] sGray, int w, int h,
                                      int[] tGray, int tw, int th,
                                      int ox, int oy,
                                      double minScore, int maxCount,
                                      int[] tMask) {
        if (sGray == null || tGray == null || tw < 4 || th < 4
                || tw > w || th > h || w <= 0 || h <= 0 || maxCount <= 0) {
            return new Result[0];
        }

        // ---- 模板统计（同 match）----
        int tn = tw * th;
        double tSum = 0;
        double tSqSum = 0;
        for (int i = 0; i < tn; i++) {
            double v = tGray[i];
            tSum += v;
            tSqSum += v * v;
        }
        double tMean = tSum / tn;
        double tVar = tSqSum / tn - tMean * tMean;
        double tStd = tVar > 0 ? Math.sqrt(tVar) : 0;
        if (tStd <= 0) {
            return new Result[0];
        }

        // ---- 粗扫降采样系数（同 match）----
        int minEdge = Math.min(tw, th);
        int f = 1;
        while (true) {
            long cost = (long) Math.max(1, w / f - tw / f + 1)
                    * Math.max(1, h / f - th / f + 1)
                    * (long) Math.max(1, tw / f) * Math.max(1, th / f);
            if (cost <= SCAN_BUDGET || f >= minEdge) {
                break;
            }
            f *= 2;
        }

        int sw = Math.max(1, w / f);
        int sh = Math.max(1, h / f);
        int cw = Math.max(1, tw / f);
        int ch = Math.max(1, th / f);
        int[] sG = blockMean(sGray, w, h, f, sw, sh);
        int[] tG = blockMean(tGray, tw, th, f, cw, ch);

        int cn = cw * ch;
        double ctSum = 0;
        double ctSqSum = 0;
        for (int i = 0; i < cn; i++) {
            double v = tG[i];
            ctSum += v;
            ctSqSum += v * v;
        }
        double ctMean = ctSum / cn;
        double ctVar = ctSqSum / cn - ctMean * ctMean;
        double ctStd = ctVar > 0 ? Math.sqrt(ctVar) : 0;

        // ---- 粗扫：收集所有达到宽松线的候选（邻域连片只留最高分峰）----
        // 峰收集半径：粗扫网格上 ±2 窗口内的点视为同一目标
        double coarseCut = Math.max(0.1, minScore * 0.75);
        int peakR = 2;
        long[] candNccBits = new long[0];
        int[] candX = new int[0];
        int[] candY = new int[0];
        int candN = 0;
        int maxSX = sw - cw;
        int maxSY = sh - ch;
        // v2.37.55 native 优先：粗扫候选收集进 C，Java 只做邻域去重
        if (MatchNative.ok) {
            double[] r = MatchNative.nccScan(sG, sw, tG, cw, ch, ctMean,
                    ctStd, maxSX, maxSY, coarseCut);
            int cnCnt = (int) r[3];
            for (int i = 0; i < cnCnt; i++) {
                double ncc = r[4 + i * 3];
                int sx = (int) r[5 + i * 3];
                int sy = (int) r[6 + i * 3];
                // 邻域内有更高分峰就跳过（连片去重，逻辑同 Java 路径）
                boolean dominated = false;
                for (int k = 0; k < candN; k++) {
                    if (Math.abs(candX[k] - sx) <= peakR
                            && Math.abs(candY[k] - sy) <= peakR
                            && candNccBits[k] > Double.doubleToLongBits(ncc)) {
                        dominated = true;
                        break;
                    }
                }
                if (dominated) {
                    continue;
                }
                for (int k = candN - 1; k >= 0; k--) {
                    if (Math.abs(candX[k] - sx) <= peakR
                            && Math.abs(candY[k] - sy) <= peakR) {
                        candNccBits[k] = candNccBits[candN - 1];
                        candX[k] = candX[candN - 1];
                        candY[k] = candY[candN - 1];
                        candN--;
                    }
                }
                if (candN == candX.length) {
                    candNccBits = java.util.Arrays.copyOf(candNccBits, candN + 32);
                    candX = java.util.Arrays.copyOf(candX, candN + 32);
                    candY = java.util.Arrays.copyOf(candY, candN + 32);
                }
                candNccBits[candN] = Double.doubleToLongBits(ncc);
                candX[candN] = sx;
                candY[candN] = sy;
                candN++;
            }
        } else {
            for (int sy = 0; sy <= maxSY; sy++) {
                for (int sx = 0; sx <= maxSX; sx++) {
                    double ncc = naiveNcc(sG, sw, tG, cw, ch, cn, ctMean, ctStd, sx, sy);
                    if (ncc < coarseCut) {
                        continue;
                    }
                    // 邻域内有更高分峰就跳过（连片去重）
                    boolean dominated = false;
                    for (int i = 0; i < candN; i++) {
                        if (Math.abs(candX[i] - sx) <= peakR
                                && Math.abs(candY[i] - sy) <= peakR
                                && candNccBits[i] > Double.doubleToLongBits(ncc)) {
                            dominated = true;
                            break;
                        }
                    }
                    if (dominated) {
                        continue;
                    }
                    // 移除被我支配的旧候选
                    for (int i = candN - 1; i >= 0; i--) {
                        if (Math.abs(candX[i] - sx) <= peakR
                                && Math.abs(candY[i] - sy) <= peakR) {
                            candNccBits[i] = candNccBits[candN - 1];
                            candX[i] = candX[candN - 1];
                            candY[i] = candY[candN - 1];
                            candN--;
                        }
                    }
                    if (candN == candX.length) {
                        candNccBits = java.util.Arrays.copyOf(candNccBits, candN + 32);
                        candX = java.util.Arrays.copyOf(candX, candN + 32);
                        candY = java.util.Arrays.copyOf(candY, candN + 32);
                    }
                    candNccBits[candN] = Double.doubleToLongBits(ncc);
                    candX[candN] = sx;
                    candY[candN] = sy;
                    candN++;
                }
            }
        }
        if (candN == 0) {
            return new Result[0];
        }

        // ---- 逐候选精扫 + IoU NMS ----
        double[] fNcc = new double[candN];
        int[] fX = new int[candN];
        int[] fY = new int[candN];
        boolean[] suppressed = new boolean[candN];
        int kept = 0;
        for (int c = 0; c < candN; c++) {
            int baseX = candX[c] * f;
            int baseY = candY[c] * f;
            int x0 = Math.max(0, baseX - f);
            int y0 = Math.max(0, baseY - f);
            int x1 = Math.min(w - tw, baseX + f);
            int y1 = Math.min(h - th, baseY + f);
            double best = -2;
            int bx = Math.min(baseX, w - tw);
            int by = Math.min(baseY, h - th);
            // 掩码统计（与 match1 相同：剔除式精扫）
            int validN = -1;
            double mMean = 0;
            double mStd = 0;
            if (tMask != null) {
                int vn = 0;
                double vs = 0;
                double vsq = 0;
                for (int i = 0; i < tn; i++) {
                    if (tMask[i] != 0) {
                        vn++;
                        double v = tGray[i];
                        vs += v;
                        vsq += v * v;
                    }
                }
                if (vn >= 16) {
                    validN = vn;
                    mMean = vs / vn;
                    double mv = vsq / vn - mMean * mMean;
                    mStd = mv > 0 ? Math.sqrt(mv) : 0;
                }
            }
            // v2.37.55 native 优先：每候选精扫整段进 C
            if (MatchNative.ok) {
                double[] r;
                if (tMask != null && validN > 0 && mStd > 0) {
                    r = MatchNative.nccFineMasked(sGray, w, tGray, tw, th,
                            mMean, mStd, x0, x1, y0, y1, tMask, validN,
                            best, bx, by);
                } else {
                    r = MatchNative.nccFine(sGray, w, tGray, tw, th,
                            tMean, tStd, x0, x1, y0, y1, best, bx, by);
                }
                best = r[0];
                bx = (int) r[1];
                by = (int) r[2];
            } else {
                for (int py = y0; py <= y1; py++) {
                    for (int px = x0; px <= x1; px++) {
                        double ncc = tMask != null && validN > 0 && mStd > 0
                                ? naiveNccMasked(sGray, w, tGray, tw, th,
                                        mMean, mStd, px, py, tMask, validN)
                                : naiveNcc(sGray, w, tGray, tw, th, tn,
                                        tMean, tStd, px, py);
                        if (ncc > best) {
                            best = ncc;
                            bx = px;
                            by = py;
                        }
                    }
                }
            }
            // 精扫后 NMS：与已保留结果重叠过大则丢弃（分低的被分高的压掉）
            boolean dup = false;
            for (int i = 0; i < c; i++) {
                if (suppressed[i] || fNcc[i] < best) {
                    continue;
                }
                int ix = Math.max(0, Math.min(fX[i] + tw, bx + tw)
                        - Math.max(fX[i], bx));
                int iy = Math.max(0, Math.min(fY[i] + th, by + th)
                        - Math.max(fY[i], by));
                double inter = (double) ix * iy;
                double union = 2.0 * tw * th - inter;
                if (union > 0 && inter / union > 0.35) {
                    dup = true;
                    break;
                }
            }
            fNcc[c] = best;
            fX[c] = bx;
            fY[c] = by;
            suppressed[c] = dup;
            if (!dup && best >= minScore) {
                kept++;
            }
        }

        // ---- 按分数降序输出 ----
        java.util.ArrayList<Result> keptList = new java.util.ArrayList<>(kept);
        for (int c = 0; c < candN; c++) {
            if (suppressed[c] || fNcc[c] < minScore) {
                continue;
            }
            keptList.add(new Result(ox + fX[c], oy + fY[c], tw, th, fNcc[c], null));
        }
        keptList.sort((a, b) -> Double.compare(b.ncc, a.ncc));
        if (keptList.size() > maxCount) {
            keptList.subList(maxCount, keptList.size()).clear();
        }
        return keptList.toArray(new Result[0]);
    }

    /**
     * 朴素 NCC：单遍遍历窗口，同时累加 Σx、Σx²、Σ(x·t)。
     * 无积分图、无索引变换——正确性靠简单性保证。
     */
    /**
     * 剔除式 NCC（屏蔽掩码版）：tMask 为 0 的模板像素完全不参与统计，
     * 用于模板含动态内容（时间/计数/红点）的精确匹配。
     */
    private static double naiveNccMasked(int[] sG, int stride, int[] tG,
                                         int tw, int th,
                                         double tMean, double tStd,
                                         int sx, int sy,
                                         int[] tMask, int validN) {
        double sSum = 0;
        double sSqSum = 0;
        double dot = 0;
        int n = 0;
        for (int ty = 0; ty < th; ty++) {
            int sRow = (sy + ty) * stride + sx;
            int tRow = ty * tw;
            for (int tx = 0; tx < tw; tx++) {
                if (tMask[tRow + tx] == 0) {
                    continue;
                }
                double v = sG[sRow + tx];
                sSum += v;
                sSqSum += v * v;
                dot += v * tG[tRow + tx];
                n++;
            }
        }
        if (n == 0) {
            return 0;
        }
        double sMean = sSum / n;
        double varS = sSqSum / n - sMean * sMean;
        if (varS <= 0) {
            return 0;
        }
        double cov = dot / n - sMean * tMean;
        double ncc = cov / (Math.sqrt(varS) * tStd);
        if (ncc > 1) {
            ncc = 1;
        } else if (ncc < -1) {
            ncc = -1;
        }
        return ncc;
    }

    private static double naiveNcc(int[] sG, int stride, int[] tG,                                   int tw, int th, int n,
                                   double tMean, double tStd, int sx, int sy) {
        double sSum = 0;
        double sSqSum = 0;
        double dot = 0;
        for (int ty = 0; ty < th; ty++) {
            int sRow = (sy + ty) * stride + sx;
            int tRow = ty * tw;
            for (int tx = 0; tx < tw; tx++) {
                double v = sG[sRow + tx];
                sSum += v;
                sSqSum += v * v;
                dot += v * tG[tRow + tx];
            }
        }
        double sMean = sSum / n;
        double varS = sSqSum / n - sMean * sMean;
        if (varS <= 0) {
            return 0; // 纯色窗口无信息
        }
        double cov = dot / n - sMean * tMean;
        double ncc = cov / (Math.sqrt(varS) * tStd);
        // 数值噪声防御：NCC 数学上 ∈[-1,1]，越界一律钳回（正确实现不应触发）
        if (ncc > 1) {
            ncc = 1;
        } else if (ncc < -1) {
            ncc = -1;
        }
        return ncc;
    }

    /** f×f 块平均降采样（边缘块按实际范围平均），输出行优先灰度。 */
    public static int[] blockMean(int[] src, int srcW, int srcH,
                                  int f, int outW, int outH) {
        int[] out = new int[outW * outH];
        for (int y = 0; y < outH; y++) {
            int sy0 = y * f;
            int sy1 = Math.min(srcH, sy0 + f);
            for (int x = 0; x < outW; x++) {
                int sx0 = x * f;
                int sx1 = Math.min(srcW, sx0 + f);
                long sum = 0;
                int cnt = 0;
                for (int yy = sy0; yy < sy1; yy++) {
                    int row = yy * srcW;
                    for (int xx = sx0; xx < sx1; xx++) {
                        sum += src[row + xx];
                        cnt++;
                    }
                }
                out[y * outW + x] = cnt > 0 ? (int) (sum / cnt) : 0;
            }
        }
        return out;
    }

    /** BT.601 灰度（与旧版一致）：g = (R*77 + G*150 + B*29) >> 8。 */
    public static int gray(int argb) {
        return (((argb >> 16) & 0xFF) * 77
                + ((argb >> 8) & 0xFF) * 150
                + (argb & 0xFF) * 29) >> 8;
    }

    // ==================== v2.24.56 分块投票匹配（抗遮挡模式） ====================

    /** 分块数（bw×bh 网格）。 */
    private static final int GRID = 4;
    /** 单块视为匹配成功的块内 NCC 下限。 */
    private static final double BLOCK_HIT = 0.65;
    /** 粗扫候选收集线（整体 NCC，遮挡会拉低整模板分，故取得较低）。 */
    private static final double FEAT_CUT = 0.40;
    /** 最多验证的粗扫候选数。 */
    private static final int FEAT_CANDS = 24;

    /**
     * 分块投票多目标匹配：粗扫收集候选（宽松线）→ 每候选做 4×4 分块
     * 独立 NCC 验证（块分 ≥ 0.65 计一票）→ 票数比例作为得分。
     *
     * <p>与整模板 NCC 的区别：目标被遮挡/局部变化时，整模板 NCC 被
     * 拉低直接落选；分块投票只要求多数块命中（如 ≥80%），少数块
     * （角标、红点、被覆盖角）不影响结果。旋转不支持（块位置固定）。
     *
     * @param minScore 票数比例下限（0-1，如 0.8 = 至少 80% 的块命中）
     */
    public static Result[] featureMatchAll(int[] sGray, int w, int h,
                                           int[] tGray, int tw, int th,
                                           int ox, int oy,
                                           double minScore, int maxCount) {
        if (sGray == null || tGray == null || tw < GRID * 10
                || th < GRID * 10 || tw > w || th > h || maxCount <= 0) {
            // 模板太小分块无意义：退回普通匹配
            return matchAll1(sGray, w, h, tGray, tw, th, ox, oy,
                    minScore, maxCount, null);
        }
        int bw = tw / GRID;
        int bh = th / GRID;

        // ---- 粗扫：自适应降采样，收集宽松线以上候选 ----
        int minEdge = Math.min(tw, th);
        int f = 1;
        while (true) {
            long cost = (long) Math.max(1, w / f - tw / f + 1)
                    * Math.max(1, h / f - th / f + 1)
                    * (long) Math.max(1, tw / f) * Math.max(1, th / f);
            if (cost <= SCAN_BUDGET || f >= minEdge) {
                break;
            }
            f *= 2;
        }
        int sw = Math.max(1, w / f);
        int sh = Math.max(1, h / f);
        int cw = Math.max(1, tw / f);
        int ch = Math.max(1, th / f);
        int[] sG = blockMean(sGray, w, h, f, sw, sh);
        int[] tG = blockMean(tGray, tw, th, f, cw, ch);
        int cn = cw * ch;
        double ctSum = 0;
        double ctSqSum = 0;
        for (int i = 0; i < cn; i++) {
            double v = tG[i];
            ctSum += v;
            ctSqSum += v * v;
        }
        double ctMean = ctSum / cn;
        double ctStd = Math.sqrt(Math.max(0, ctSqSum / cn - ctMean * ctMean));
        if (ctStd <= 0) {
            return new Result[0];
        }
        double coarseCut = Math.max(0.15, FEAT_CUT * Math.max(0.3, minScore));
        long[] cNcc = new long[FEAT_CANDS];
        int[] cX = new int[FEAT_CANDS];
        int[] cY = new int[FEAT_CANDS];
        int cN = 0;
        int maxSX = sw - cw;
        int maxSY = sh - ch;
        for (int sy = 0; sy <= maxSY; sy++) {
            for (int sx = 0; sx <= maxSX; sx++) {
                double ncc = naiveNcc(sG, sw, tG, cw, ch, cn, ctMean, ctStd,
                        sx, sy);
                if (ncc < coarseCut) {
                    continue;
                }
                // 保留前 FEAT_CANDS 个（连片去重：±2 内有更高分则跳过）
                boolean dominated = false;
                for (int i = 0; i < cN; i++) {
                    if (Math.abs(cX[i] - sx) <= 2 && Math.abs(cY[i] - sy) <= 2
                            && Double.doubleToLongBits(cNcc[i])
                            > Double.doubleToLongBits(ncc)) {
                        dominated = true;
                        break;
                    }
                }
                if (dominated) {
                    continue;
                }
                for (int i = cN - 1; i >= 0; i--) {
                    if (Math.abs(cX[i] - sx) <= 2
                            && Math.abs(cY[i] - sy) <= 2) {
                        cNcc[i] = cNcc[cN - 1];
                        cX[i] = cX[cN - 1];
                        cY[i] = cY[cN - 1];
                        cN--;
                    }
                }
                int ins;
                if (cN < FEAT_CANDS) {
                    ins = cN++;
                } else {
                    // 挤掉最低分
                    int worst = 0;
                    for (int i = 1; i < FEAT_CANDS; i++) {
                        if (cNcc[i] < cNcc[worst]) {
                            worst = i;
                        }
                    }
                    if (Double.doubleToLongBits(ncc) < cNcc[worst]) {
                        continue;
                    }
                    ins = worst;
                }
                cNcc[ins] = Double.doubleToLongBits(ncc);
                cX[ins] = sx;
                cY[ins] = sy;
            }
        }

        // ---- 逐候选分块验证 ----
        java.util.ArrayList<Result> out = new java.util.ArrayList<>();
        for (int c = 0; c < cN; c++) {
            int baseX = Math.min(Math.max(0, cX[c] * f), w - tw);
            int baseY = Math.min(Math.max(0, cY[c] * f), h - th);
            int votes = 0;
            double blockSum = 0;
            // 块中心参考（用于输出中心微调）
            for (int gy = 0; gy < GRID; gy++) {
                for (int gx = 0; gx < GRID; gx++) {
                    int bx = gx * bw;
                    int by = gy * bh;
                    double best = -2;
                    // 块在 ±f*2 邻域内原分辨率搜索（块级精配）
                    for (int dy = -2 * f; dy <= 2 * f; dy++) {
                        int py = baseY + by + dy;
                        if (py < 0 || py + bh > h) {
                            continue;
                        }
                        for (int dx = -2 * f; dx <= 2 * f; dx++) {
                            int px = baseX + bx + dx;
                            if (px < 0 || px + bw > w) {
                                continue;
                            }
                            double ncc = blockNcc(sGray, w, tGray, tw,
                                    bx, by, bw, bh, px, py);
                            if (ncc > best) {
                                best = ncc;
                            }
                        }
                    }
                    if (best >= BLOCK_HIT) {
                        votes++;
                        blockSum += best;
                    }
                }
            }
            double voteRatio = votes / (double) (GRID * GRID);
            if (voteRatio < minScore) {
                continue;
            }
            double avgHit = votes > 0 ? blockSum / votes : 0;
            // 得分 = 票数比例 ×100（块分下限 0.65 已由 BLOCK_HIT 保证）
            double score = voteRatio;
            // NMS
            boolean dup = false;
            for (Result r : out) {
                int ix = Math.max(0, Math.min(r.x + tw, baseX + tw)
                        - Math.max(r.x, baseX));
                int iy = Math.max(0, Math.min(r.y + th, baseY + th)
                        - Math.max(r.y, baseY));
                double union = 2.0 * tw * th - (double) ix * iy;
                if (union > 0 && (double) ix * iy / union > 0.35) {
                    dup = true;
                    break;
                }
            }
            if (dup) {
                continue;
            }
            out.add(new Result(ox + baseX, oy + baseY, tw, th, score,
                    "块" + votes + "/" + (GRID * GRID)));
            if (out.size() >= maxCount) {
                break;
            }
        }
        out.sort((a, b) -> Double.compare(b.ncc, a.ncc));
        return out.toArray(new Result[0]);
    }

    /** 单块 NCC：模板内 (bx,by) 尺寸 (bw,bh) 的块与屏幕 (px,py) 处窗口比对。 */
    private static double blockNcc(int[] sG, int stride, int[] tG, int tw,
                                   int bx, int by, int bw, int bh,
                                   int px, int py) {
        double sSum = 0;
        double sSqSum = 0;
        double dot = 0;
        int n = bw * bh;
        for (int y = 0; y < bh; y++) {
            int sRow = (py + y) * stride + px;
            int tRow = (by + y) * tw + bx;
            for (int x = 0; x < bw; x++) {
                double v = sG[sRow + x];
                sSum += v;
                sSqSum += v * v;
                dot += v * tG[tRow + x];
            }
        }
        double sMean = sSum / n;
        double varS = sSqSum / n - sMean * sMean;
        if (varS <= 0) {
            return 0;
        }
        double tMean = 0;
        double tSq = 0;
        for (int y = 0; y < bh; y++) {
            int tRow = (by + y) * tw + bx;
            for (int x = 0; x < bw; x++) {
                double v = tG[tRow + x];
                tMean += v;
                tSq += v * v;
            }
        }
        tMean /= n;
        double tStd = Math.sqrt(Math.max(0, tSq / n - tMean * tMean));
        if (tStd <= 0) {
            return 0;
        }
        double cov = dot / n - sMean * tMean;
        double ncc = cov / (Math.sqrt(varS) * tStd);
        if (ncc > 1) {
            ncc = 1;
        } else if (ncc < -1) {
            ncc = -1;
        }
        return ncc;
    }

    // ==================== v2.24.58 彩色三通道匹配 ====================

    /**
     * 彩色多目标匹配：灰度（三通道平均）粗扫收集候选 → 每候选邻域内用
     * R/G/B 三通道平均 NCC 精扫。三个通道色相差异大（如红/绿按钮同形状）
     * 时，灰度可能打平，彩色精扫能把分数拉开。
     *
     * @param sCh 屏幕 R/G/B 三通道数组（各 w*h，0-255）
     * @param tCh 模板 R/G/B 三通道数组
     */
    public static Result[] colorMatchAll(int[][] sCh, int w, int h,
                                         int[][] tCh, int tw, int th,
                                         int ox, int oy,
                                         double minScore, int maxCount) {
        if (sCh == null || tCh == null || sCh.length < 3 || tCh.length < 3) {
            return new Result[0];
        }
        // 灰度 = 三通道平均（粗扫用）
        int[] sGray = new int[w * h];
        for (int i = 0; i < sGray.length; i++) {
            sGray[i] = (sCh[0][i] + sCh[1][i] + sCh[2][i]) / 3;
        }
        int[] tGray = new int[tw * th];
        for (int i = 0; i < tGray.length; i++) {
            tGray[i] = (tCh[0][i] + tCh[1][i] + tCh[2][i]) / 3;
        }
        if (tw < 4 || th < 4 || tw > w || th > h) {
            return new Result[0];
        }

        // ---- 模板灰度统计 ----
        int tn = tw * th;
        double tMean = 0;
        double tSq = 0;
        for (int i = 0; i < tn; i++) {
            tMean += tGray[i];
            tSq += (double) tGray[i] * tGray[i];
        }
        tMean /= tn;
        double tStd = Math.sqrt(Math.max(0, tSq / tn - tMean * tMean));
        if (tStd <= 0) {
            return new Result[0];
        }
        // 三通道模板统计（精扫用）
        double[][] tMeans = new double[3][1];
        double[] tStds = new double[3];
        for (int c = 0; c < 3; c++) {
            double m = 0;
            double q = 0;
            for (int i = 0; i < tn; i++) {
                m += tCh[c][i];
                q += (double) tCh[c][i] * tCh[c][i];
            }
            m /= tn;
            tMeans[c][0] = m;
            tStds[c] = Math.sqrt(Math.max(0, q / tn - m * m));
        }

        // ---- 粗扫（同普通匹配）----
        int minEdge = Math.min(tw, th);
        int f = 1;
        while (true) {
            long cost = (long) Math.max(1, w / f - tw / f + 1)
                    * Math.max(1, h / f - th / f + 1)
                    * (long) Math.max(1, tw / f) * Math.max(1, th / f);
            if (cost <= SCAN_BUDGET || f >= minEdge) {
                break;
            }
            f *= 2;
        }
        int sw = Math.max(1, w / f);
        int sh = Math.max(1, h / f);
        int cw = Math.max(1, tw / f);
        int chh = Math.max(1, th / f);
        int[] sG = blockMean(sGray, w, h, f, sw, sh);
        int[] tG = blockMean(tGray, tw, th, f, cw, chh);
        int cn = cw * chh;
        double ctMean = 0;
        double ctSq = 0;
        for (int i = 0; i < cn; i++) {
            ctMean += tG[i];
            ctSq += (double) tG[i] * tG[i];
        }
        ctMean /= cn;
        double ctStd = Math.sqrt(Math.max(0, ctSq / cn - ctMean * ctMean));
        if (ctStd <= 0) {
            return new Result[0];
        }
        double coarseCut = Math.max(0.15, 0.55 * Math.max(0.3, minScore));
        long[] cNcc = new long[FEAT_CANDS];
        int[] cX = new int[FEAT_CANDS];
        int[] cY = new int[FEAT_CANDS];
        int cN = 0;
        for (int sy = 0; sy <= sh - chh; sy++) {
            for (int sx = 0; sx <= sw - cw; sx++) {
                double ncc = naiveNcc(sG, sw, tG, cw, chh, cn, ctMean, ctStd,
                        sx, sy);
                if (ncc < coarseCut) {
                    continue;
                }
                boolean dominated = false;
                for (int i = 0; i < cN; i++) {
                    if (Math.abs(cX[i] - sx) <= 2 && Math.abs(cY[i] - sy) <= 2
                            && Double.doubleToLongBits(cNcc[i])
                            > Double.doubleToLongBits(ncc)) {
                        dominated = true;
                        break;
                    }
                }
                if (dominated) {
                    continue;
                }
                for (int i = cN - 1; i >= 0; i--) {
                    if (Math.abs(cX[i] - sx) <= 2
                            && Math.abs(cY[i] - sy) <= 2) {
                        cNcc[i] = cNcc[cN - 1];
                        cX[i] = cX[cN - 1];
                        cY[i] = cY[cN - 1];
                        cN--;
                    }
                }
                int ins;
                if (cN < FEAT_CANDS) {
                    ins = cN++;
                } else {
                    int worst = 0;
                    for (int i = 1; i < FEAT_CANDS; i++) {
                        if (cNcc[i] < cNcc[worst]) {
                            worst = i;
                        }
                    }
                    if (Double.doubleToLongBits(ncc) < cNcc[worst]) {
                        continue;
                    }
                    ins = worst;
                }
                cNcc[ins] = Double.doubleToLongBits(ncc);
                cX[ins] = sx;
                cY[ins] = sy;
            }
        }

        // ---- 逐候选：三通道平均 NCC 精扫（±f 邻域）----
        java.util.ArrayList<Result> out = new java.util.ArrayList<>();
        for (int c = 0; c < cN; c++) {
            int baseX = Math.min(Math.max(0, cX[c] * f), w - tw);
            int baseY = Math.min(Math.max(0, cY[c] * f), h - th);
            int x0 = Math.max(0, baseX - f);
            int y0 = Math.max(0, baseY - f);
            int x1 = Math.min(w - tw, baseX + f);
            int y1 = Math.min(h - th, baseY + f);
            double best = -2;
            int bx = baseX;
            int by = baseY;
            for (int py = y0; py <= y1; py++) {
                for (int px = x0; px <= x1; px++) {
                    // 三通道各自 NCC 后平均
                    double sum = 0;
                    for (int ci = 0; ci < 3; ci++) {
                        sum += naiveNcc(sCh[ci], w, tCh[ci], tw, th, tn,
                                tMeans[ci][0], tStds[ci], px, py);
                    }
                    double ncc = sum / 3.0;
                    if (ncc > best) {
                        best = ncc;
                        bx = px;
                        by = py;
                    }
                }
            }
            if (best < minScore) {
                continue;
            }
            boolean dup = false;
            for (Result r : out) {
                int ix = Math.max(0, Math.min(r.x + tw, bx + tw)
                        - Math.max(r.x, bx));
                int iy = Math.max(0, Math.min(r.y + th, by + th)
                        - Math.max(r.y, by));
                double union = 2.0 * tw * th - (double) ix * iy;
                if (union > 0 && (double) ix * iy / union > 0.35) {
                    dup = true;
                    break;
                }
            }
            if (dup) {
                continue;
            }
            out.add(new Result(ox + bx, oy + by, tw, th, best, "彩色"));
            if (out.size() >= maxCount) {
                break;
            }
        }
        out.sort((a, b) -> Double.compare(b.ncc, a.ncc));
        return out.toArray(new Result[0]);
    }
}
