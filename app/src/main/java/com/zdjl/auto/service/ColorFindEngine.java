package com.zdjl.auto.service;

import com.zdjl.auto.util.AppEvents;
import com.zdjl.auto.util.EventBus;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import com.zdjl.auto.util.TaskRunner;

/**
 * 颜色识别执行引擎（v2.9.0）：在指定区域内查找与目标颜色相近的像素点。
 *
 * <pre>
 * start → 校验 → attempt ─┬─ 命中 → 按多目标策略执行动作 → onDone
 *                         ├─ 帧不可用 → 重试
 *                         ├─ 未命中 → 重试
 *                         └─ 超时 → onDone
 * </pre>
 *
 * <p>颜色距离 = R/G/B 三通道差值的最大值（切比雪夫距离），≤ 容差即命中。
 * 命中点按网格间距去重，避免同色块内海量像素刷屏。多目标策略与图片识别
 * 一致：0=点第一个 1=点最后一个 2=点第 N 个 3=全部点击。
 */
public final class ColorFindEngine {

    /** 动作类型（与 Action.nodeAction 对应，同图片识别）。 */
    public static final int ACT_CLICK = 0;
    public static final int ACT_COORD_VAR = 1;
    public static final int ACT_LONG_CLICK = 2;

    /** 重试间隔。 */
    private static final long RETRY_MS = 300;
    /** 命中点去重间距（像素）。 */
    private static final int DEDUPE_GAP = 16;
    /** 最多返回的命中点数。 */
    private static final int MAX_HITS = 50;
    /** 扫描步长（像素）：颜色匹配无需逐像素。 */
    private static final int SCAN_STEP = 3;

    /** 一次识别请求的全部输入与回调。 */
    public static final class Request {
        final Context appContext;
        final Handler main;
        /** 目标颜色 0xRRGGBB。 */
        final int color;
        final Rect region;
        /** 颜色容差（每通道最大差值 0-255）。 */
        final int tolerance;
        final long timeoutMs;
        final int actionType;
        final String resultVar;
        final Runnable onDone;
        /** v2.24.22：失败/超时标记回调（可空），驱动引擎外「动作运行失败后」钩子。 */
        public Runnable onFail;
        final BooleanSupplier isCancelled;
        /** 多目标策略：0=点第一个 1=点最后一个 2=点第 N 个 3=全部点击 4=自选。 */
        final int multiMode;
        final int nth;
        /** 色块面积过滤（近似像素数，<=0 表示不限）。 */
        final int minArea;
        final int maxArea;
        /** 自选序号表（策略 4，如 "1,3,5"；null/空=不限）。 */
        final java.util.List<Integer> pickList;

        public Request(Context appContext, int color, Rect region,
                       int tolerance, long timeoutMs, int actionType,
                       String resultVar, Runnable onDone,
                       BooleanSupplier isCancelled, int multiMode, int nth) {
            this(appContext, color, region, tolerance, timeoutMs, actionType,
                    resultVar, onDone, isCancelled, multiMode, nth, 0, -1, null);
        }

        public Request(Context appContext, int color, Rect region,
                       int tolerance, long timeoutMs, int actionType,
                       String resultVar, Runnable onDone,
                       BooleanSupplier isCancelled, int multiMode, int nth,
                       int minArea, int maxArea,
                       java.util.List<Integer> pickList) {
            this.appContext = appContext.getApplicationContext();
            this.main = new Handler(Looper.getMainLooper());
            this.color = color;
            this.region = region;
            this.tolerance = Math.max(0, Math.min(255, tolerance));
            this.timeoutMs = timeoutMs > 0 ? timeoutMs : 5000;
            this.actionType = actionType;
            this.resultVar = resultVar == null ? "" : resultVar.trim();
            this.onDone = onDone;
            this.isCancelled = isCancelled;
            this.multiMode = Math.max(0, Math.min(4, multiMode));
            this.nth = Math.max(1, nth);
            this.minArea = Math.max(0, minArea);
            this.maxArea = maxArea > 0 ? maxArea : Integer.MAX_VALUE;
            this.pickList = pickList;
        }
    }

    /** 轻量布尔供给。 */
    public interface BooleanSupplier {
        boolean get();
    }

    private ColorFindEngine() {
    }

    /** 启动一次颜色识别。 */
    public static void find(Request rq) {
        if (!ScreenCapture.isReady()) {
            if (rq.onFail != null) {
                rq.onFail.run();
            }
            rq.main.postDelayed(rq.onDone, 100);
            toast(rq, "颜色识别：屏幕采集未就绪（请先授权录屏）", true);
            return;
        }
        new Runner(rq, System.currentTimeMillis() + rq.timeoutMs).attempt();
    }

    private static void toast(Request rq, String msg, boolean longer) {
        Toast.makeText(rq.appContext, msg,
                longer ? Toast.LENGTH_LONG : Toast.LENGTH_SHORT).show();
    }

    /** 命中色块（屏幕坐标，TouchTool 式连通区域）。 */
    public static class ColorBlock {
        /** 中心点（屏幕坐标）。 */
        public final int x;
        public final int y;
        /** 外接矩形（屏幕坐标）。 */
        public final int left;
        public final int top;
        public final int right;
        public final int bottom;
        /** 近似面积（像素数）。 */
        public final int area;
        /** 块内一个采样像素颜色。 */
        public final int argb;

        ColorBlock(int x, int y, int left, int top, int right, int bottom,
                   int area, int argb) {
            this.x = x;
            this.y = y;
            this.left = left;
            this.top = top;
            this.right = right;
            this.bottom = bottom;
            this.area = area;
            this.argb = argb;
        }
    }

    /**
     * 连通色块聚类（并查集，纯 Java 等效 TouchTool 的 nativeMatchColor）：
     * 把命中采样点按 8 邻接归并成块，返回外接矩形与近似面积。
     *
     * @param hitGrid 命中标记（行优先，0/1）
     * @param gw      采样网格宽
     * @param gh      采样网格高
     * @param step    采样步长（像素）
     * @param ox      区域左上角 X（屏幕坐标）
     * @param oy      区域左上角 Y（屏幕坐标）
     * @return 色块列表（按扫描顺序）
     */
    static java.util.List<ColorBlock> cluster(byte[] hitGrid, int gw, int gh,
                                              int step, int ox, int oy) {
        int n = gw * gh;
        int[] parent = new int[n];
        for (int i = 0; i < n; i++) {
            parent[i] = i;
        }
        java.util.function.IntBinaryOperator find = new java.util.function.IntBinaryOperator() {
            @Override
            public int applyAsInt(int i, int ignored) {
                while (parent[i] != i) {
                    parent[i] = parent[parent[i]];
                    i = parent[i];
                }
                return i;
            }
        };
        for (int y = 0; y < gh; y++) {
            for (int x = 0; x < gw; x++) {
                int i = y * gw + x;
                if (hitGrid[i] == 0) {
                    continue;
                }
                // 8 邻接归并
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dx = -1; dx <= 1; dx++) {
                        if (dx == 0 && dy == 0) {
                            continue;
                        }
                        int nx = x + dx;
                        int ny = y + dy;
                        if (nx < 0 || ny < 0 || nx >= gw || ny >= gh) {
                            continue;
                        }
                        int j = ny * gw + nx;
                        if (hitGrid[j] == 0) {
                            continue;
                        }
                        int a = find.applyAsInt(i, 0);
                        int b = find.applyAsInt(j, 0);
                        if (a != b) {
                            parent[a] = b;
                        }
                    }
                }
            }
        }
        // 汇总各连通分量的外接矩形与采样数
        int[] minX = new int[n];
        int[] minY = new int[n];
        int[] maxX = new int[n];
        int[] maxY = new int[n];
        int[] cnt = new int[n];
        java.util.Arrays.fill(minX, Integer.MAX_VALUE);
        java.util.Arrays.fill(minY, Integer.MAX_VALUE);
        java.util.List<ColorBlock> out = new java.util.ArrayList<>();
        for (int y = 0; y < gh; y++) {
            for (int x = 0; x < gw; x++) {
                int i = y * gw + x;
                if (hitGrid[i] == 0) {
                    continue;
                }
                int r = find.applyAsInt(i, 0);
                cnt[r]++;
                if (x < minX[r]) {
                    minX[r] = x;
                }
                if (x > maxX[r]) {
                    maxX[r] = x;
                }
                if (y < minY[r]) {
                    minY[r] = y;
                }
                if (y > maxY[r]) {
                    maxY[r] = y;
                }
            }
        }
        java.util.HashSet<Integer> seen = new java.util.HashSet<>();
        for (int y = 0; y < gh; y++) {
            for (int x = 0; x < gw; x++) {
                int i = y * gw + x;
                if (hitGrid[i] == 0 || !seen.add(find.applyAsInt(i, 0))) {
                    continue;
                }
                int r = find.applyAsInt(i, 0);
                int pxCount = cnt[r] * step * step;
                int l = ox + minX[r] * step;
                int t = oy + minY[r] * step;
                int rr = ox + (maxX[r] + 1) * step;
                int b = oy + (maxY[r] + 1) * step;
                int cx = (l + rr) / 2;
                int cy = (t + b) / 2;
                out.add(new ColorBlock(cx, cy, l, t, rr, b, pxCount, 0));
                if (out.size() >= MAX_HITS) {
                    return out;
                }
            }
        }
        return out;
    }

    /**
     * 静态扫描核心：采样命中 + 连通聚类 + 面积过滤 + 自选序号过滤。
     * Runner.scan 与 testOnce 共用。
     */
    static ColorBlock[] scanBitmap(Bitmap screen, int color, Rect region,
                                   int tolerance, int minArea, int maxArea,
                                   int multiMode, java.util.List<Integer> pickList) {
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
        if (rw <= 0 || rh <= 0) {
            return new ColorBlock[0];
        }
        int tr = (color >> 16) & 0xFF;
        int tg = (color >> 8) & 0xFF;
        int tb = color & 0xFF;
        int tol = Math.max(0, Math.min(255, tolerance));
        int gw = (rw + SCAN_STEP - 1) / SCAN_STEP;
        int gh = (rh + SCAN_STEP - 1) / SCAN_STEP;
        byte[] hitGrid = new byte[gw * gh];
        int[] row = new int[rw];
        for (int gy = 0; gy < gh; gy++) {
            screen.getPixels(row, 0, rw, rx, ry + gy * SCAN_STEP, rw, 1);
            for (int gx = 0; gx < gw; gx++) {
                int p = row[gx * SCAN_STEP];
                int dr = Math.abs(((p >> 16) & 0xFF) - tr);
                if (dr > tol) {
                    continue;
                }
                int dg = Math.abs(((p >> 8) & 0xFF) - tg);
                if (dg > tol) {
                    continue;
                }
                int db = Math.abs((p & 0xFF) - tb);
                if (db > tol) {
                    continue;
                }
                hitGrid[gy * gw + gx] = 1;
            }
        }
        java.util.List<ColorBlock> blocks = cluster(hitGrid, gw, gh, SCAN_STEP, rx, ry);
        // 面积过滤（近似像素数）
        int maxA = maxArea > 0 ? maxArea : Integer.MAX_VALUE;
        if (minArea > 0 || maxArea > 0) {
            java.util.List<ColorBlock> filtered = new java.util.ArrayList<>();
            for (ColorBlock b : blocks) {
                if (b.area >= minArea && b.area <= maxA) {
                    filtered.add(b);
                }
            }
            blocks = filtered;
        }
        // 自选序号（策略 4）
        if (multiMode == 4 && pickList != null && !pickList.isEmpty()) {
            java.util.List<ColorBlock> picked = new java.util.ArrayList<>();
            for (int idx : pickList) {
                if (idx >= 1 && idx <= blocks.size()) {
                    picked.add(blocks.get(idx - 1));
                }
            }
            blocks = picked;
        }
        return blocks.toArray(new ColorBlock[0]);
    }

    /** 测试回调：msg 为可读结果描述，blocks 为命中色块，frame 为被检测的截屏帧。 */
    public interface TestCallback {
        void onResult(String msg, java.util.List<ColorBlock> blocks, Bitmap frame);
    }

    /**
     * 测试识别：截一次屏按给定参数扫一遍，只报告结果、不执行任何动作。
     * 在 io 线程执行，回调回主线程。
     */
    public static void testOnce(Context appContext, int color, Rect region,
                                int tolerance, int minArea, int maxArea,
                                TestCallback cb) {
        TaskRunner.io(() -> {
            String msg;
            Bitmap screen = null;
            java.util.List<ColorBlock> blocks = new java.util.ArrayList<>();
            try {
                screen = ScreenCapture.freshCapture(appContext.getApplicationContext());
                if (screen == null) {
                    msg = "截屏失败：" + (ScreenCapture.lastCaptureError != null
                            ? ScreenCapture.lastCaptureError
                            : "请先授权屏幕采集后再试");
                } else {
                    ColorBlock[] arr = scanBitmap(screen, color, region, tolerance,
                            minArea, maxArea, 0, null);
                    blocks.addAll(java.util.Arrays.asList(arr));
                    msg = arr.length == 0
                            ? "未命中（容差 " + Math.max(0, Math.min(255, tolerance)) + "）"
                            : "命中 " + arr.length + " 块";
                }
            } catch (Throwable t) {
                msg = "测试失败：" + t.getMessage();
            }
            final String fmsg = msg;
            final Bitmap fframe = screen;
            new Handler(Looper.getMainLooper()).post(
                    () -> cb.onResult(fmsg, blocks, fframe));
        });
    }

    private static final class Runner {
        final Request rq;
        final long deadline;

        Runner(Request rq, long deadline) {
            this.rq = rq;
            this.deadline = deadline;
        }

        boolean cancelled() {
            return rq.isCancelled.get();
        }

        void attempt() {
            if (cancelled()) {
                return;
            }
            TaskRunner.io(this::ioAttempt);
        }

        private void ioAttempt() {
            ColorBlock[] hits = null;
            boolean fresh = false;
            try {
                Bitmap screen = ScreenCapture.freshCapture(rq.appContext);
                if (screen != null) {
                    fresh = true;
                    hits = scan(screen);
                }
            } catch (Throwable t) {
                hits = null;
                fresh = false;
            }
            final ColorBlock[] fh = hits;
            final boolean ffresh = fresh;
            rq.main.post(() -> {
                if (cancelled()) {
                    return;
                }
                if (fh != null && fh.length > 0) {
                    onHit(fh);
                    return;
                }
                if (!ffresh && System.currentTimeMillis() < deadline) {
                    schedule(RETRY_MS);
                    return;
                }
                if (System.currentTimeMillis() < deadline) {
                    schedule(RETRY_MS);
                    return;
                }
                toast(rq, "颜色识别超时：区域内未找到 "
                        + hex(rq.color) + "（容差 " + rq.tolerance + "）", true);
                if (rq.onFail != null) {
                    rq.onFail.run();
                }
                rq.onDone.run();
            });
        }

        /** 扫描截屏区域，返回连通色块。 */
        private ColorBlock[] scan(Bitmap screen) {
            return scanBitmap(screen, rq.color, rq.region, rq.tolerance,
                    rq.minArea, rq.maxArea, rq.multiMode, rq.pickList);
        }

        private void onHit(ColorBlock[] hits) {
            ColorBlock target = pick(hits);
            int n = applyAll(hits, 0, target);
            String msg = "颜色识别 命中 " + hits.length + " 块 → " + n;
            EventBus.post(new AppEvents.ImageDiag(msg));
            rq.main.postDelayed(FloatingService::hideImageDiag, 1800);
            rq.main.postDelayed(rq.onDone, 300);
        }

        /** 按策略选目标。 */
        private ColorBlock pick(ColorBlock[] hits) {
            int idx;
            switch (rq.multiMode) {
                case 1:
                    idx = hits.length - 1;
                    break;
                case 2:
                    idx = Math.min(rq.nth, hits.length) - 1;
                    break;
                default:
                    idx = 0;
                    break;
            }
            return hits[idx];
        }

        /**
         * 执行动作。策略 3（全部点击）依次执行全部命中（间隔 150ms），
         * 其余只执行选中的一个；坐标给变量只装第一个。
         *
         * @return 结果描述
         */
        private int applyAll(ColorBlock[] hits, int i, ColorBlock single) {
            if (cancelled()) {
                return i;
            }
            boolean batch = (rq.multiMode == 3 || rq.multiMode == 4)
                    && rq.actionType != ACT_COORD_VAR;
            ColorBlock h = batch ? hits[i] : single;
            String res = applyAction(h);
            EventBus.post(new AppEvents.ImageDiag("颜色识别 "
                    + (batch ? (i + 1) + "/" + hits.length + " → " : "") + res));
            if (batch && i + 1 < hits.length) {
                rq.main.postDelayed(() -> applyAll(hits, i + 1, single), 150);
                return i;
            }
            return i + 1;
        }

        /** 对命中点执行配置的动作，返回描述。 */
        private String applyAction(ColorBlock h) {
            // v2.37.141 目标标记（TouchTool MarkTargetFloatView 移植）
            RunFeedback.showTargetArea(rq.appContext,
                    new Rect(h.left, h.top, h.right, h.bottom));
            ZdjlAccessibilityService service = ZdjlAccessibilityService.get();
            int cx = h.x;
            int cy = h.y;
            int gx = cx;
            int gy = cy;
            if (service != null) {
                gx = service.adaptX(cx);
                gy = service.adaptY(cy);
            }
            switch (rq.actionType) {
                case ACT_COORD_VAR: {
                    if (!rq.resultVar.isEmpty()) {
                        ScriptEngine.setVar(rq.resultVar, cx + "," + cy);
                    }
                    return "坐标(" + cx + "," + cy + ")"
                            + (rq.resultVar.isEmpty() ? "" : "→" + rq.resultVar);
                }
                case ACT_LONG_CLICK: {
                    if (service != null) {
                        service.longClick(gx, gy, 800, null);
                    }
                    return "已长按(" + gx + "," + gy + ")";
                }
                case ACT_CLICK:
                default: {
                    if (service == null) {
                        return "已命中但无障碍服务未连接";
                    }
                    service.click(gx, gy, ok -> {
                        if (!ok) {
                            toast(rq, "颜色识别：手势被系统取消", true);
                        }
                    });
                    EventBus.post(new AppEvents.HitMark(gx, gy));
                    return "已点击(" + gx + "," + gy + ")";
                }
            }
        }

        private void schedule(long delay) {
            rq.main.postDelayed(this::attempt, delay);
        }
    }

    /** 颜色转 #RRGGBB 文本。 */
    public static String hex(int color) {
        return String.format("#%02X%02X%02X",
                (color >> 16) & 0xFF, (color >> 8) & 0xFF, color & 0xFF);
    }

    /** 解析 "#RRGGBB" 或 "R,G,B"；失败返回 -1。 */
    public static int parseColor(String s) {
        if (s == null) {
            return -1;
        }
        s = s.trim();
        try {
            if (s.startsWith("#") && s.length() >= 7) {
                return Integer.parseInt(s.substring(1, 7), 16);
            }
            String[] ps = s.split("[,，\\s]+");
            if (ps.length == 3) {
                int r = Integer.parseInt(ps[0].trim());
                int g = Integer.parseInt(ps[1].trim());
                int b = Integer.parseInt(ps[2].trim());
                if (r >= 0 && r < 256 && g >= 0 && g < 256 && b >= 0 && b < 256) {
                    return (r << 16) | (g << 8) | b;
                }
            }
        } catch (NumberFormatException ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "ColorFindEngine NumberFormatException: " + ignored);
        }
        return -1;
    }
}
