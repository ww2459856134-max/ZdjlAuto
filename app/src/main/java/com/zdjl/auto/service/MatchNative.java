package com.zdjl.auto.service;

/**
 * v2.37.55 图片匹配 native 核心（JNI 桥）。
 * <p>把 {@link ImageMatchCore} 的粗扫/精扫内层循环搬进 C（OpenMP 并行 +
 * int64 累加 + 向量化），算法与 Java 版完全一致；加载失败时
 * {@link #ok} 为 false，全部走原 Java 实现（行为不变，仅慢）。
 */
final class MatchNative {
    static final boolean ok;

    static {
        boolean o;
        try {
            System.loadLibrary("match_core");
            o = true;
        } catch (Throwable t) {
            o = false;
        }
        ok = o;
    }

    private MatchNative() {
    }

    /**
     * 粗扫整段循环：降采样网格上逐窗口 NCC。
     *
     * @param thresh 候选收集阈值（ncc≥thresh 才进候选列表）
     * @return {bestNcc, bestSX, bestSY, candCount, (ncc,sx,sy)*candCount}
     */
    static native double[] nccScan(int[] s, int sw, int[] t, int cw, int ch,
                                   double tMean, double tStd,
                                   int maxSX, int maxSY, double thresh);

    /**
     * 精扫：原分辨率逐步长枚举 x0..x1 / y0..y1，初值 initNcc/initX/initY。
     *
     * @return {ncc, x, y}
     */
    static native double[] nccFine(int[] s, int w, int[] t, int tw, int th,
                                   double tMean, double tStd,
                                   int x0, int x1, int y0, int y1,
                                   double initNcc, int initX, int initY);

    /** 精扫（掩码版）：tMask=0 的模板像素不参与统计。 */
    static native double[] nccFineMasked(int[] s, int w, int[] t, int tw,
                                         int th, double tMean, double tStd,
                                         int x0, int x1, int y0, int y1,
                                         int[] tMask, int validN,
                                         double initNcc, int initX,
                                         int initY);
}
