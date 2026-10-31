package com.zdjl.auto.service;

import android.graphics.Bitmap;
import android.graphics.Rect;

/**
 * 图片识别预处理滤镜（v2.8.0）：在灰度化之后、匹配之前对像素做统一处理，
 * 提升抗背景干扰与光照差异的能力。
 *
 * <p><b>铁律</b>：模板与屏幕必须走<b>完全相同的滤镜管线</b>，否则两侧特征
 * 分布不一致，分数会暴跌甚至匹配不到。{@link #apply} 是唯一入口，
 * {@code match}/{@code matchAll} 都由它生成灰度数组。
 *
 * <p>滤镜按固定顺序叠加（顺序影响结果，勿随意调整）：
 * <pre>
 * 灰度 → [降噪/模糊] → [对比度增强] → [反色] → [二值化]
 * </pre>
 */
public final class ImageFilter {

    /** 二值化阈值默认值（0-255）。 */
    public static final int DEFAULT_BIN_THRESHOLD = 128;
    /** 对比度增强强度默认值（-100~100，0=不增强）。 */
    public static final int DEFAULT_CONTRAST = 40;
    /** 降噪半径默认值（1=3×3 均值，2=5×5）。 */
    public static final int DEFAULT_DENOISE = 1;

    private ImageFilter() {
    }

    /** 滤镜配置（从 Action 读取，值域已裁剪）。 */
    public static final class Config {
        /** 降噪：0=关，1=3×3 均值模糊，2=5×5。 */
        public final int denoise;
        /** 对比度增强强度 -100~100（正值增强，负值减弱）。 */
        public final int contrast;
        /** 是否反色（亮度反转）。 */
        public final boolean invert;
        /** 二值化阈值 -1=关，否则 0-255。 */
        public final int threshold;
        /** 颜色通道：0=亮度(BT.601)，1=R，2=G，3=B。 */
        public final int channel;
        /** 灰度容差带下限（-1=关）：带外像素钳到边界，突出带内层次。 */
        public final int bandLo;
        /** 灰度容差带上限（小于下限时视为 255）。 */
        public final int bandHi;
        /** Sobel 边缘提取（只比轮廓不比颜色）。 */
        public final boolean edge;
        /** 模板屏蔽区域（相对模板左上，0 宽=关）：区域内置中性灰 128。 */
        public final int maskX;
        public final int maskY;
        public final int maskW;
        public final int maskH;
        /** v2.24.51 多矩形屏蔽：每项 {x,y,w,h}；含首个矩形。空=无屏蔽。 */
        public final int[][] maskRects;

        public Config(int denoise, int contrast, boolean invert, int threshold) {
            this(denoise, contrast, invert, threshold, 0, -1, -1, false, null);
        }

        public Config(int denoise, int contrast, boolean invert, int threshold,
                      int channel, int bandLo, int bandHi, boolean edge,
                      String mask) {
            this.denoise = Math.max(0, Math.min(2, denoise));
            this.contrast = Math.max(-100, Math.min(100, contrast));
            this.invert = invert;
            this.threshold = (threshold < 0 || threshold > 255) ? -1 : threshold;
            this.channel = Math.max(0, Math.min(3, channel));
            this.bandLo = (bandLo < 0 || bandLo > 255) ? -1 : bandLo;
            this.bandHi = (bandHi < 0 || bandHi > 255 || bandHi < this.bandLo)
                    ? 255 : bandHi;
            this.edge = edge;
            int[][] rects = parseMaskRects(mask);
            this.maskRects = rects;
            int[] m = rects.length > 0 ? rects[0] : new int[]{0, 0, 0, 0};
            this.maskX = m[0];
            this.maskY = m[1];
            this.maskW = m[2];
            this.maskH = m[3];
        }

        /** 解析 "x,y,w,h" 屏蔽区域；非法/全零返回 {0,0,0,0}。 */
        /** v2.24.51：解析多矩形屏蔽串 "x,y,w,h;x,y,w,h"（兼容旧单矩形格式）。 */
        public static int[][] parseMaskRects(String s) {
            if (s == null || s.trim().isEmpty()) {
                return new int[0][];
            }
            java.util.List<int[]> out = new java.util.ArrayList<>();
            for (String part : s.trim().split("[;；]+")) {
                int[] r = parseMask(part);
                if (r[2] > 0 && r[3] > 0) {
                    out.add(r);
                }
            }
            return out.toArray(new int[0][]);
        }

        public static int[] parseMask(String s) {
            int[] out = new int[]{0, 0, 0, 0};
            if (s == null) {
                return out;
            }
            String[] ps = s.trim().split("[,，\\s]+");
            if (ps.length != 4) {
                return out;
            }
            try {
                for (int i = 0; i < 4; i++) {
                    out[i] = Math.max(0, Integer.parseInt(ps[i].trim()));
                }
            } catch (NumberFormatException e) {
                return new int[]{0, 0, 0, 0};
            }
            if (out[2] <= 0 || out[3] <= 0) {
                return new int[]{0, 0, 0, 0};
            }
            return out;
        }

        /** 是否启用了任何滤镜（全关时走零开销直通）。 */
        public boolean active() {
            return denoise > 0 || contrast != 0 || invert || threshold >= 0
                    || channel != 0 || bandLo >= 0 || edge || maskW > 0;
        }

        @Override
        public String toString() {
            if (!active()) {
                return "无";
            }
            StringBuilder sb = new StringBuilder();
            if (channel != 0) {
                sb.append(CHANNEL_NAMES[channel]).append("通道 ");
            }
            if (denoise > 0) {
                sb.append("降噪").append(denoise == 1 ? "" : denoise).append(' ');
            }
            if (contrast != 0) {
                sb.append(contrast > 0 ? "增强" : "减弱").append(' ');
            }
            if (invert) {
                sb.append("反色 ");
            }
            if (threshold >= 0) {
                sb.append("二值化").append(threshold).append(' ');
            }
            if (bandLo >= 0) {
                sb.append("容差带").append(bandLo).append('-').append(bandHi).append(' ');
            }
            if (edge) {
                sb.append("边缘 ");
            }
            if (maskW > 0) {
                sb.append("屏蔽(").append(maskX).append(',').append(maskY)
                        .append(',').append(maskW).append(',').append(maskH).append(") ");
            }
            return sb.toString().trim();
        }
    }

    /** 通道名称（下标即 channel 值）。 */
    public static final String[] CHANNEL_NAMES = {"灰度", "红", "绿", "蓝"};

    /** 无滤镜配置。 */
    public static final Config NONE = new Config(0, 0, false, -1);

    /**
     * 从 Bitmap 指定区域读出 ARGB 并按配置生成灰度数组。
     *
     * @param bmp    源图
     * @param x/y    区域左上角（模板填 0,0）
     * @param w/h    区域宽高
     * @param cfg    滤镜配置（null 视为 NONE）
     * @return 灰度数组（长度 w*h）
     */
    public static int[] grayOf(Bitmap bmp, int x, int y, int w, int h,
                               Config cfg) {
        int[] argb = new int[w * h];
        bmp.getPixels(argb, 0, w, x, y, w, h);
        return grayOf(argb, w, h, cfg);
    }

    /** 从 ARGB 数组生成滤镜后的灰度数组（供模板/屏幕共用）。 */
    public static int[] grayOf(int[] argb, int w, int h, Config cfg) {
        int ch = cfg == null ? 0 : cfg.channel;
        int[] gray = new int[argb.length];
        if (ch == 0) {
            for (int i = 0; i < argb.length; i++) {
                gray[i] = ImageMatchCore.gray(argb[i]);
            }
        } else {
            // 单通道提取：红=16-23 位，绿=8-15 位，蓝=0-7 位
            int shift = ch == 1 ? 16 : (ch == 2 ? 8 : 0);
            for (int i = 0; i < argb.length; i++) {
                gray[i] = (argb[i] >> shift) & 0xFF;
            }
        }
        return apply(gray, w, h, cfg);
    }

    /**
     * 对已灰度化的数组按配置应用滤镜（原地返回新数组）。
     *
     * <p>顺序：降噪 → 对比度 → 反色 → 二值化 → 容差带 → 边缘 → 屏蔽
     * （屏蔽最后做，保证被屏蔽像素不受强度类滤镜影响，恒为中性灰）。
     *
     * @param gray 灰度数组（0-255，长度 w*h）
     */
    public static int[] apply(int[] gray, int w, int h, Config cfg) {
        if (gray == null || w <= 0 || h <= 0 || cfg == null || !cfg.active()) {
            return gray;
        }
        int[] out = gray;
        if (cfg.denoise > 0) {
            out = boxBlur(out, w, h, cfg.denoise);
        }
        if (cfg.contrast != 0) {
            out = contrast(out, w, h, cfg.contrast);
        }
        if (cfg.invert) {
            out = invert(out);
        }
        if (cfg.threshold >= 0) {
            out = threshold(out, cfg.threshold);
        }
        if (cfg.bandLo >= 0) {
            out = band(out, cfg.bandLo, cfg.bandHi);
        }
        if (cfg.edge) {
            out = sobel(out, w, h);
        }
        if (cfg.maskRects != null) {
            for (int[] r : cfg.maskRects) {
                out = mask(out, w, r[0], r[1], r[2], r[3]);
            }
        }
        return out;
    }

    /** 均值模糊（盒式）：r 半径对应 (2r+1)×(2r+1) 窗口。 */
    public static int[] boxBlur(int[] src, int w, int h, int r) {
        if (r <= 0 || w <= 0 || h <= 0) {
            return src;
        }
        // 先横向再纵向，O(n) 分离式（每行用滑动窗口累加）
        int[] tmp = new int[w * h];
        int win = r * 2 + 1;
        for (int y = 0; y < h; y++) {
            int row = y * w;
            long sum = 0;
            int cnt = 0;
            // 初始化窗口 [0, r]
            for (int x = 0; x <= r && x < w; x++) {
                sum += src[row + x];
                cnt++;
            }
            for (int x = 0; x < w; x++) {
                tmp[row + x] = (int) (sum / cnt);
                // 窗口右移：移出 x-r，移入 x+r+1
                int outIdx = x - r;
                int inIdx = x + r + 1;
                if (outIdx >= 0) {
                    sum -= src[row + outIdx];
                    cnt--;
                }
                if (inIdx < w) {
                    sum += src[row + inIdx];
                    cnt++;
                }
            }
        }
        int[] out = new int[w * h];
        for (int x = 0; x < w; x++) {
            long sum = 0;
            int cnt = 0;
            for (int y = 0; y <= r && y < h; y++) {
                sum += tmp[y * w + x];
                cnt++;
            }
            for (int y = 0; y < h; y++) {
                out[y * w + x] = (int) (sum / cnt);
                int outIdx = y - r;
                int inIdx = y + r + 1;
                if (outIdx >= 0) {
                    sum -= tmp[outIdx * w + x];
                    cnt--;
                }
                if (inIdx < h) {
                    sum += tmp[inIdx * w + x];
                    cnt++;
                }
            }
        }
        return out;
    }

    /**
     * 对比度增强：以 128 为中心按强度拉伸，并做 0-255 钳位。
     * strength &gt; 0 增强（暗更暗、亮更亮），&lt; 0 减弱。
     */
    public static int[] contrast(int[] src, int w, int h, int strength) {
        int[] out = new int[src.length];
        // 强度 → 增益：±100 对应约 2.0 倍 / 0.5 倍
        double k = strength >= 0
                ? 1.0 + strength / 100.0
                : 1.0 / (1.0 + (-strength) / 100.0);
        for (int i = 0; i < src.length; i++) {
            int v = (int) Math.round((src[i] - 128) * k + 128);
            out[i] = v < 0 ? 0 : (v > 255 ? 255 : v);
        }
        return out;
    }

    /** 反色（亮度反转）：255 - v。 */
    public static int[] invert(int[] src) {
        int[] out = new int[src.length];
        for (int i = 0; i < src.length; i++) {
            out[i] = 255 - src[i];
        }
        return out;
    }

    /** 二值化：≥阈值取 255，否则取 0。 */
    public static int[] threshold(int[] src, int th) {
        int[] out = new int[src.length];
        for (int i = 0; i < src.length; i++) {
            out[i] = src[i] >= th ? 255 : 0;
        }
        return out;
    }

    /**
     * 灰度容差带：只保留 [lo,hi] 内的层次，带外像素钳到边界——
     * 突出指定亮度区间的目标、压平带外背景（软屏蔽，保留梯度信息）。
     */
    public static int[] band(int[] src, int lo, int hi) {
        int[] out = new int[src.length];
        for (int i = 0; i < src.length; i++) {
            int v = src[i];
            out[i] = v < lo ? lo : (v > hi ? hi : v);
        }
        return out;
    }

    /** Sobel 边缘提取：3×3 梯度幅值，只比轮廓不比颜色。 */
    public static int[] sobel(int[] src, int w, int h) {
        int[] out = new int[w * h];
        for (int y = 1; y < h - 1; y++) {
            for (int x = 1; x < w - 1; x++) {
                int i = y * w + x;
                int p00 = src[i - w - 1];
                int p01 = src[i - w];
                int p02 = src[i - w + 1];
                int p10 = src[i - 1];
                int p12 = src[i + 1];
                int p20 = src[i + w - 1];
                int p21 = src[i + w];
                int p22 = src[i + w + 1];
                int gx = -p00 - 2 * p10 - p20 + p02 + 2 * p12 + p22;
                int gy = -p00 - 2 * p01 - p02 + p20 + 2 * p21 + p22;
                int v = (int) Math.sqrt((double) gx * gx + (double) gy * gy);
                out[i] = v > 255 ? 255 : v;
            }
        }
        return out;
    }

    /** 屏蔽区域：模板内指定矩形置中性灰 128（动态内容区域，匹配时不参与区分）。 */
    public static int[] mask(int[] src, int w, int mx, int my, int mw, int mh) {
        int[] out = src.clone();
        for (int y = my; y < my + mh; y++) {
            int row = y * w;
            for (int x = mx; x < mx + mw; x++) {
                if (y >= 0 && y < out.length / w && x >= 0 && x < w) {
                    out[row + x] = 128;
                }
            }
        }
        return out;
    }

    /** v2.24.58 提取原始颜色通道（0=R 1=G 2=B，0-255 灰度数组），不做任何滤镜。 */
    public static int[] channelOf(Bitmap bmp, int x, int y, int w, int h,
                                  int channel) {
        int[] argb = new int[w * h];
        bmp.getPixels(argb, 0, w, x, y, w, h);
        int[] out = new int[argb.length];
        int shift = channel == 0 ? 16 : (channel == 1 ? 8 : 0);
        for (int i = 0; i < argb.length; i++) {
            out[i] = (argb[i] >> shift) & 0xFF;
        }
        return out;
    }
}
