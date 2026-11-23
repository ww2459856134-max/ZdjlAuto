// v2.37.55 图片匹配 native 核心：把 ImageMatchCore 的粗扫/精扫内层
// 循环搬进 C（OpenMP 行级并行 + int64 累加 + clang 自动向量化），
// 算法与 Java naiveNcc/naiveNccMasked 完全一致（纯 Java 版保留作回退）。
#include <jni.h>
#include <cstdint>
#include <cmath>
#include <vector>
#include <algorithm>
#ifdef _OPENMP
#include <omp.h>
#endif

// ---- 单窗口 NCC（与 Java naiveNcc 同公式：整数累加 + 末端浮点）----
static inline double ncc_at(const jint* s, jint stride, const jint* t,
                            jint tw, jint th, jint n, double tMean,
                            double tStd, int sx, int sy) {
    int64_t sSum = 0, sSqSum = 0, dot = 0;
    for (jint ty = 0; ty < th; ty++) {
        const jint* sRow = s + (size_t)(sy + ty) * stride + sx;
        const jint* tRow = t + (size_t)ty * tw;
        for (jint tx = 0; tx < tw; tx++) {
            int32_t v = sRow[tx];
            sSum += v;
            sSqSum += (int64_t)v * v;
            dot += (int64_t)v * tRow[tx];
        }
    }
    double sMean = (double)sSum / n;
    double varS = (double)sSqSum / n - sMean * sMean;
    if (varS <= 0) {
        return 0; // 纯色窗口无信息
    }
    double cov = (double)dot / n - sMean * tMean;
    double ncc = cov / (std::sqrt(varS) * tStd);
    if (ncc > 1) return 1;
    if (ncc < -1) return -1;
    return ncc;
}

// ---- 掩码版（与 Java naiveNccMasked 同公式：tMask=0 的像素不参与）----
static inline double ncc_at_masked(const jint* s, jint stride, const jint* t,
                                   jint tw, jint th, double tMean,
                                   double tStd, int sx, int sy,
                                   const jint* tMask, jint validN) {
    int64_t sSum = 0, sSqSum = 0, dot = 0;
    int n = 0;
    for (jint ty = 0; ty < th; ty++) {
        const jint* sRow = s + (size_t)(sy + ty) * stride + sx;
        const jint* tRow = t + (size_t)ty * tw;
        const jint* mRow = tMask + (size_t)ty * tw;
        for (jint tx = 0; tx < tw; tx++) {
            if (mRow[tx] == 0) continue;
            int32_t v = sRow[tx];
            sSum += v;
            sSqSum += (int64_t)v * v;
            dot += (int64_t)v * tRow[tx];
            n++;
        }
    }
    if (n == 0) return 0;
    double sMean = (double)sSum / n;
    double varS = (double)sSqSum / n - sMean * sMean;
    if (varS <= 0) return 0;
    double cov = (double)dot / n - sMean * tMean;
    double ncc = cov / (std::sqrt(varS) * tStd);
    if (ncc > 1) return 1;
    if (ncc < -1) return -1;
    return ncc;
}

// ---- 粗扫：第一遍 OpenMP 求 best，第二遍单线程收集候选 ----
// 输出 double[]{bestNcc, bestSX, bestSY, candCount, (ncc,sx,sy)*candCount}
extern "C" JNIEXPORT jdoubleArray JNICALL
Java_com_zdjl_auto_service_MatchNative_nccScan(
        JNIEnv* env, jclass, jintArray sArr, jint sw, jintArray tArr,
        jint cw, jint ch, jdouble tMean, jdouble tStd,
        jint maxSX, jint maxSY, jdouble thresh) {
    if (tStd <= 0 || cw < 4 || ch < 4 || maxSX < 0 || maxSY < 0) {
        return env->NewDoubleArray(0);
    }
    const jint* s = env->GetIntArrayElements(sArr, nullptr);
    const jint* t = env->GetIntArrayElements(tArr, nullptr);
    jint cn = cw * ch;

    double bestNcc = -2;
    int bestSX = 0, bestSY = 0;
    // 行级并行：每行本地 best，行间取最大
    const int rows = maxSY + 1;
    std::vector<double> rowNcc(rows, -2.0);
    std::vector<int> rowX(rows, 0), rowY(rows, 0);
#ifdef _OPENMP
#pragma omp parallel for schedule(static)
#endif
    for (int sy = 0; sy <= maxSY; sy++) {
        double bNcc = -2;
        int bX = 0, bY = sy;
        for (int sx = 0; sx <= maxSX; sx++) {
            double ncc = ncc_at(s, sw, t, cw, ch, cn, tMean, tStd, sx, sy);
            if (ncc > bNcc) {
                bNcc = ncc;
                bX = sx;
            }
        }
        rowNcc[sy] = bNcc;
        rowX[sy] = bX;
        rowY[sy] = bY;
    }
    for (int sy = 0; sy <= maxSY; sy++) {
        if (rowNcc[sy] > bestNcc) {
            bestNcc = rowNcc[sy];
            bestSX = rowX[sy];
            bestSY = sy;
        }
    }

    // 第二遍：收集候选（ncc >= thresh）
    std::vector<double> cand;
    for (int sy = 0; sy <= maxSY; sy++) {
        for (int sx = 0; sx <= maxSX; sx++) {
            double ncc = ncc_at(s, sw, t, cw, ch, cn, tMean, tStd, sx, sy);
            if (ncc >= thresh) {
                cand.push_back(ncc);
                cand.push_back((double)sx);
                cand.push_back((double)sy);
            }
        }
    }
    env->ReleaseIntArrayElements(sArr, const_cast<jint*>(s), JNI_ABORT);
    env->ReleaseIntArrayElements(tArr, const_cast<jint*>(t), JNI_ABORT);

    jdoubleArray out = env->NewDoubleArray(4 + (jsize)cand.size());
    std::vector<double> buf;
    buf.reserve(4 + cand.size());
    buf.push_back(bestNcc);
    buf.push_back((double)bestSX);
    buf.push_back((double)bestSY);
    buf.push_back((double)(cand.size() / 3));
    buf.insert(buf.end(), cand.begin(), cand.end());
    env->SetDoubleArrayRegion(out, 0, (jsize)buf.size(), buf.data());
    return out;
}

// ---- 精扫（无掩码）：窗口范围 x0..x1 / y0..y1，初值 initNcc/initX/initY ----
// 输出 double[]{ncc, x, y}
static jdoubleArray fineResult(JNIEnv* env, double ncc, int x, int y) {
    jdoubleArray out = env->NewDoubleArray(3);
    double b[3] = {ncc, (double)x, (double)y};
    env->SetDoubleArrayRegion(out, 0, 3, b);
    return out;
}

extern "C" JNIEXPORT jdoubleArray JNICALL
Java_com_zdjl_auto_service_MatchNative_nccFine(
        JNIEnv* env, jclass, jintArray sArr, jint w, jintArray tArr,
        jint tw, jint th, jdouble tMean, jdouble tStd,
        jint x0, jint x1, jint y0, jint y1,
        jdouble initNcc, jint initX, jint initY) {
    if (tStd <= 0 || x1 < x0 || y1 < y0) {
        return fineResult(env, initNcc, initX, initY);
    }
    const jint* s = env->GetIntArrayElements(sArr, nullptr);
    const jint* t = env->GetIntArrayElements(tArr, nullptr);
    jint n = tw * th;

    double best = initNcc;
    int bx = initX, by = initY;
    const int rows = y1 - y0 + 1;
    std::vector<double> rowNcc(rows, -2.0);
    std::vector<int> rowX(rows, 0), rowY(rows, 0);
#ifdef _OPENMP
#pragma omp parallel for schedule(static)
#endif
    for (int py = y0; py <= y1; py++) {
        double bNcc = -2;
        int bX = 0;
        for (int px = x0; px <= x1; px++) {
            double ncc = ncc_at(s, w, t, tw, th, n, tMean, tStd, px, py);
            if (ncc > bNcc) {
                bNcc = ncc;
                bX = px;
            }
        }
        int i = py - y0;
        rowNcc[i] = bNcc;
        rowX[i] = bX;
        rowY[i] = py;
    }
    env->ReleaseIntArrayElements(sArr, const_cast<jint*>(s), JNI_ABORT);
    env->ReleaseIntArrayElements(tArr, const_cast<jint*>(t), JNI_ABORT);
    for (int i = 0; i < rows; i++) {
        if (rowNcc[i] > best) {
            best = rowNcc[i];
            bx = rowX[i];
            by = rowY[i];
        }
    }
    return fineResult(env, best, bx, by);
}

// ---- 精扫（掩码版）----
extern "C" JNIEXPORT jdoubleArray JNICALL
Java_com_zdjl_auto_service_MatchNative_nccFineMasked(
        JNIEnv* env, jclass, jintArray sArr, jint w, jintArray tArr,
        jint tw, jint th, jdouble tMean, jdouble tStd,
        jint x0, jint x1, jint y0, jint y1,
        jintArray maskArr, jint validN,
        jdouble initNcc, jint initX, jint initY) {
    if (tStd <= 0 || x1 < x0 || y1 < y0 || validN <= 0) {
        return fineResult(env, initNcc, initX, initY);
    }
    const jint* s = env->GetIntArrayElements(sArr, nullptr);
    const jint* t = env->GetIntArrayElements(tArr, nullptr);
    const jint* m = env->GetIntArrayElements(maskArr, nullptr);

    double best = initNcc;
    int bx = initX, by = initY;
    const int rows = y1 - y0 + 1;
    std::vector<double> rowNcc(rows, -2.0);
    std::vector<int> rowX(rows, 0), rowY(rows, 0);
#ifdef _OPENMP
#pragma omp parallel for schedule(static)
#endif
    for (int py = y0; py <= y1; py++) {
        double bNcc = -2;
        int bX = 0;
        for (int px = x0; px <= x1; px++) {
            double ncc = ncc_at_masked(s, w, t, tw, th, tMean, tStd,
                                       px, py, m, validN);
            if (ncc > bNcc) {
                bNcc = ncc;
                bX = px;
            }
        }
        int i = py - y0;
        rowNcc[i] = bNcc;
        rowX[i] = bX;
        rowY[i] = py;
    }
    env->ReleaseIntArrayElements(sArr, const_cast<jint*>(s), JNI_ABORT);
    env->ReleaseIntArrayElements(tArr, const_cast<jint*>(t), JNI_ABORT);
    env->ReleaseIntArrayElements(maskArr, const_cast<jint*>(m), JNI_ABORT);
    for (int i = 0; i < rows; i++) {
        if (rowNcc[i] > best) {
            best = rowNcc[i];
            bx = rowX[i];
            by = rowY[i];
        }
    }
    return fineResult(env, best, bx, by);
}
