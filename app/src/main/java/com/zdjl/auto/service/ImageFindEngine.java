package com.zdjl.auto.service;

import com.zdjl.auto.util.AppEvents;
import com.zdjl.auto.util.EventBus;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import com.zdjl.auto.ZdjlApp;
import com.zdjl.auto.util.TaskRunner;

/**
 * 图片识别执行引擎（v2.5.0 全量重做）：一次识别请求的唯一入口。
 *
 * <p>此前轮询逻辑散在 ScriptEngine 的多个方法里（attempt 递归 + 外部字段
 * 存状态），现在收敛为一个<b>自包含的 Runner 状态机</b>，生命周期清晰：
 * <pre>
 * start → 前置校验 → attempt ─┬─ 命中 → 动作 + 可视化 + 存证 → onDone
 *                             ├─ 本应用前台 → 等待切屏（提示一次）
 *                             ├─ 帧不可用 → 重试
 *                             ├─ 未命中 → 重试
 *                             └─ 超时 → 存证 + 明确原因 → onDone
 * </pre>
 *
 * <p>各阶段铁律（历史教训，勿删）：
 * <ul>
 *   <li><b>自匹配守卫</b>：本应用 Activity 在前台时绝不截屏——截到自己的
 *       编辑器/配置画面（含模板预览），会命中预览位置；</li>
 *   <li><b>新鲜帧强制</b>：{@code freshCapture} 拿不到新帧返回 null，
 *       绝不拿旧帧冒充当前屏幕去匹配；</li>
 *   <li><b>轮询期零悬浮 UI</b>：诊断条/检查窗只允许在结果时刻短暂显示，
 *       且每轮 attempt 前先收掉残留（overlay 会被镜像进截屏污染匹配）。</li>
 * </ul>
 */
public final class ImageFindEngine {

    /** 动作类型（与 Action.nodeAction 对应）。 */
    public static final int ACT_CLICK = 0;
    public static final int ACT_COORD_VAR = 1;
    public static final int ACT_LONG_CLICK = 2;

    /** 重试间隔。 */
    private static final long RETRY_MS = 300;
    /** 前台守卫重查间隔。 */
    private static final long GUARD_RETRY_MS = 400;

    /** 一次识别请求的全部输入与回调。 */
    public static final class Request {
        final Context appContext;
        final Handler main;
        final String tplPath;
        final Rect region;
        final int similarity;
        final long timeoutMs;
        final int actionType;
        final String resultVar;
        final Runnable onDone;
        /** v2.24.22：失败/超时标记回调（可空），驱动引擎外「动作运行失败后」钩子。 */
        public Runnable onFail;
        final BooleanSupplier isCancelled;
        /** 多目标处理策略：0=点第一个 1=点最后一个 2=点第 N 个 3=全部点击 4=自选多个。 */
        final int multiMode;
        /** 策略 2 的目标序号 N（1-based，超出命中数取最后一个）。 */
        final int nth;
        /** 策略 4 的点击序号表，如 "1,3,5"（1-based，按此顺序执行）。 */
        final String pickList;
        /** 预处理滤镜配置（v2.8.0，null 视为无滤镜）。 */
        final ImageFilter.Config filters;
        /** 多尺度匹配缩放档（null/空=仅 1.0）。 */
        final double[] scales;

        // ---- v2.24.51 新增（构造后按需设置，默认关闭）----
        /** 多模板组：全部模板路径（含主模板），任一命中即成功；null=仅主模板。 */
        public String[] tplPaths;
        /** 等待消失：命中视为「还在」，未命中才算成功。 */
        public boolean waitGone;
        /** 命中随机偏移：点击点在命中矩形内随机取。 */
        public boolean randOffset;
        /** v2.24.56 匹配算法：0=普通 NCC，1=分块投票（抗遮挡）。 */
        public int matchMode;
        /** v2.24.56 场景门控：仅前台包名含此关键字时匹配，空=不限。 */
        public String gatePkg;
        /** v2.24.64 多分辨率模板集：自动生成 0.75x/1.5x 副本参与匹配。 */
        public boolean tplScales;
        /** v2.37.56 诊断静默：true=不弹帧检查窗/诊断条/toast/命中准星（diag 图仍存盘）。 */
        public boolean quiet;

        /** 多尺度档位：0.8~1.2 每 0.1 一档。 */
        static final double[] MULTI_SCALES = {0.8, 0.9, 1.0, 1.1, 1.2};
        /** 单尺度档位。 */
        static final double[] SINGLE_SCALE = {1.0};

        /**
         * @param tplPath     模板图片绝对路径
         * @param region      匹配区域（屏幕坐标，null 表示全屏）
         * @param similarity  阈值 0-99
         * @param actionType  ACT_*
         * @param resultVar   命中坐标写入的变量名（可空）
         * @param onDone      结束回调（主线程，无论命中/超时/失败都会回调一次）
         * @param isCancelled 取消检查（脚本停止/切换时返回 true）
         */
        public Request(Context appContext, String tplPath, Rect region,
                       int similarity, long timeoutMs, int actionType,
                       String resultVar, Runnable onDone,
                       BooleanSupplier isCancelled) {
            this(appContext, tplPath, region, similarity, timeoutMs,
                    actionType, resultVar, onDone, isCancelled, 0, 1, null,
                    null, false);
        }

        /**
         * 完整构造（v2.7.0 多目标策略）。
         *
         * @param multiMode 多目标策略 0-4（见字段注释）
         * @param nth       策略 2 的目标序号（1-based）
         * @param pickList  策略 4 的点击序号表，如 "1,3,5"（可空）
         * @param filters   预处理滤镜配置（可空=无滤镜）
         * @param multiScale 是否多尺度匹配
         */
        public Request(Context appContext, String tplPath, Rect region,
                       int similarity, long timeoutMs, int actionType,
                       String resultVar, Runnable onDone,
                       BooleanSupplier isCancelled, int multiMode, int nth,
                       String pickList, ImageFilter.Config filters,
                       boolean multiScale) {
            this.appContext = appContext.getApplicationContext();
            this.main = new Handler(Looper.getMainLooper());
            this.tplPath = tplPath;
            this.region = region;
            this.similarity = Math.max(0, Math.min(99, similarity));
            this.timeoutMs = timeoutMs > 0 ? timeoutMs : 5000;
            this.actionType = actionType;
            this.resultVar = resultVar == null ? "" : resultVar.trim();
            this.onDone = onDone;
            this.isCancelled = isCancelled;
            this.multiMode = Math.max(0, Math.min(4, multiMode));
            this.nth = Math.max(1, nth);
            this.pickList = pickList == null ? "" : pickList.trim();
            this.filters = filters == null ? ImageFilter.NONE : filters;
            this.scales = multiScale ? MULTI_SCALES : SINGLE_SCALE;
        }
    }

    /** 轻量布尔供给（避免依赖 androidx）。 */
    public interface BooleanSupplier {
        boolean get();
    }

    /** 保留两位小数（诊断展示缩放比）。 */
    static String fmt2(double v) {
        return String.valueOf(Math.round(v * 100) / 100.0);
    }

    private ImageFindEngine() {
    }

    /** 缩放副本缓存上限（防模板无限增多撑爆内存）。 */
    private static final int SCALED_CACHE_MAX = 32;

    /** 缓存 key：模板路径@缩放比 → 缩放副本。 */
    private static final java.util.LinkedHashMap<String, Bitmap> SCALED_CACHE =
            new java.util.LinkedHashMap<String, Bitmap>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(
                        java.util.Map.Entry<String, Bitmap> e) {
                    return size() > SCALED_CACHE_MAX;
                }
            };

    /**
     * P1 性能：按 (模板路径, 缩放比) 缓存缩放副本。
     * 原实现每次 find() 都 createScaledBitmap 分配两张新位图，
     * 等待类节点 300ms 轮询期间虽复用 Runner，但节点重跑/多节点共用
     * 同一模板时反复做大图缩放 + GC。模板文件不变时副本可复用。
     */
    private static Bitmap scaledTemplate(String path, float f, Bitmap base) {
        // 模板保存即生成新路径（文件名带时间戳），路径不变则内容不变，
        // key 无需纳入文件时间
        String key = path + "@" + f;
        Bitmap hit = SCALED_CACHE.get(key);
        if (hit != null && !hit.isRecycled()) {
            return hit;
        }
        int nw = Math.round(base.getWidth() * f);
        int nh = Math.round(base.getHeight() * f);
        if (nw < 8 || nh < 8 || nw > 2048 || nh > 2048) {
            return null;
        }
        Bitmap bm = Bitmap.createScaledBitmap(base, nw, nh, true);
        SCALED_CACHE.put(key, bm);
        return bm;
    }

    /** 启动一次识别。前置校验失败直接走失败反馈并回调 onDone。 */
    public static void find(Request rq) {
        EventBus.post(new AppEvents.HideImageDiag());
        EventBus.post(new AppEvents.HideFrameInspect());
        if (rq.tplPath == null || rq.tplPath.isEmpty()) {
            fail(rq, "图片识别：节点未选择模板图片（进配置对话框点「截取模板」）");
            return;
        }
        if (!ScreenCapture.isReady()) {
            fail(rq, "图片识别：屏幕采集未就绪，请在悬浮窗重新截取一次模板（授权录屏）");
            return;
        }
        // v2.24.51 多模板组：逐个加载，任一命中即成功
        java.util.List<Bitmap> tpls = new java.util.ArrayList<>();
        java.util.List<String> paths = new java.util.ArrayList<>();
        paths.add(rq.tplPath);
        if (rq.tplPaths != null) {
            for (String p : rq.tplPaths) {
                if (p != null && !p.isEmpty() && !paths.contains(p)) {
                    paths.add(p);
                }
            }
        }
        for (String p : paths) {
            Bitmap b = TemplateStore.load(rq.appContext, p);
            if (b == null) {
                if (p.equals(rq.tplPath)) {
                    fail(rq, "图片识别：模板图片读取失败（"
                            + TemplateStore.name(p) + "）");
                    return;
                }
                continue; // 追加模板失效不致命，跳过
            }
            tpls.add(b);
            // v2.24.64 多分辨率模板集：生成 0.75x/1.5x 缩放副本参与匹配，
            // 跨分辨率设备也能命中。开了屏蔽蒙版时不生成——蒙版坐标是相对
            // 模板左上的，缩放副本会对不上位置。
            if (rq.tplScales
                    && (rq.filters == null
                    || rq.filters.maskRects == null
                    || rq.filters.maskRects.length == 0)) {
                for (float f : new float[]{0.75f, 1.5f}) {
                    Bitmap scaled = scaledTemplate(p, f, b);
                    if (scaled != null) {
                        tpls.add(scaled);
                    }
                }
            }
        }
        new Runner(rq, tpls.toArray(new Bitmap[0]),
                System.currentTimeMillis() + rq.timeoutMs).attempt();
    }

    /** 前置失败：诊断条 + 长 toast，之后继续流程。 */
    private static void fail(Request rq, String msg) {
        if (rq.onFail != null) {
            rq.onFail.run();
        }
        EventBus.post(new AppEvents.ImageDiag(msg));
        rq.main.postDelayed(FloatingService::hideImageDiag, 2800);
        toast(rq, msg, true);
        rq.main.postDelayed(rq.onDone, 300);
    }

    private static void toast(Request rq, String msg, boolean longer) {
        Toast.makeText(rq.appContext, msg,
                longer ? Toast.LENGTH_LONG : Toast.LENGTH_SHORT).show();
    }

    /** 单次识别的运行状态。 */
    private static final class Runner {
        final Request rq;
        final Bitmap[] tpls;
        final long deadline;
        boolean selfWarned;
        /** v2.24.51：命中的是第几张模板（索引），诊断展示用。 */
        int hitTplIdx = -1;

        Runner(Request rq, Bitmap[] tpls, long deadline) {
            this.rq = rq;
            this.tpls = tpls;
            this.deadline = deadline;
        }

        private Bitmap tpl() {
            return (tpls != null && tpls.length > 0) ? tpls[0] : null;
        }

        boolean cancelled() {
            return rq.isCancelled.get();
        }

        void attempt() {
            if (cancelled()) {
                EventBus.post(new AppEvents.HideImageDiag());
                return;
            }
            TaskRunner.io(this::ioAttempt);
        }

        private void ioAttempt() {
            // ---- 自匹配守卫：本应用前台时绝不截屏 ----
            if (ZdjlApp.isAppForeground()) {
                rq.main.post(this::onForegroundBlocked);
                return;
            }
            // ---- v2.24.56 场景门控：前台界面不含关键字时不匹配，等待切屏 ----
            if (rq.gatePkg != null && !rq.gatePkg.trim().isEmpty()) {
                ZdjlAccessibilityService svc = ZdjlAccessibilityService.get();
                String fg = svc != null ? svc.getForegroundPackage() : null;
                if (fg == null || !fg.toLowerCase().contains(
                        rq.gatePkg.trim().toLowerCase())) {
                    rq.main.post(this::onGateBlocked);
                    return;
                }
            }
            ImageMatcher.MatchResult[] rs = null;
            boolean fresh = false;
            int bestTpl = -1;
            try {
                Bitmap screen = ScreenCapture.freshCapture(rq.appContext);
                if (screen != null) {
                    fresh = true;
                    // v2.24.51 多模板：逐张匹配，取最高分那组的全部命中
                    ImageMatcher.MatchResult[] bestHits = null;
                    int bestScore = -1;
                    for (int i = 0; i < tpls.length; i++) {
                        ImageMatcher.MatchResult[] hits =
                                ImageMatcher.matchAll(screen, tpls[i], rq.region,
                                        rq.similarity, 12, rq.filters,
                                        rq.scales, rq.matchMode);
                        if (hits != null && hits.length > 0) {
                            int top = hits[0].score;
                            if (top > bestScore) {
                                bestScore = top;
                                bestHits = hits;
                                bestTpl = i;
                            }
                        }
                    }
                    if (bestHits != null) {
                        rs = bestHits;
                        final int bi = bestTpl;
                        rq.main.post(() -> hitTplIdx = bi);
                    } else {
                        // 全部未命中：补一次主模板单匹配，填充超时诊断字段
                        ImageMatcher.match(screen, tpl(), rq.region, rq.similarity,
                                rq.filters, rq.scales);
                    }
                }
            } catch (Throwable t) {
                rs = null;
                fresh = false;
            }
            final ImageMatcher.MatchResult[] frs0 = rs;
            final int fbestTpl = bestTpl;
            // v2.24.51 等待消失：命中=「还在」继续等；未命中且帧新鲜=成功
            if (rq.waitGone && frs0 != null) {
                rs = null; // 当作未命中，走轮询
            } else if (rq.waitGone && fresh) {
                rq.main.post(() -> {
                    if (cancelled()) {
                        EventBus.post(new AppEvents.HideImageDiag());
                        return;
                    }
                    if (!rq.quiet) {
                        EventBus.post(new AppEvents.ImageDiag("图片已消失 ✓"));
                        toast(rq, "图片识别「" + TemplateStore.name(rq.tplPath)
                                + "」已消失，条件达成", false);
                    }
                    rq.main.postDelayed(rq.onDone, 300);
                });
                return;
            }
            final ImageMatcher.MatchResult[] frs = rs;
            final boolean ffresh = fresh;
            rq.main.post(() -> {
                if (cancelled()) {
                    EventBus.post(new AppEvents.HideImageDiag());
                    return;
                }
                if (frs != null) {
                    onHit(frs);
                    return;
                }
                if (!ffresh) {
                    // 帧不可用：绝不拿旧帧匹配，告警重试到超时
                    if (System.currentTimeMillis() < deadline) {
                        schedule(RETRY_MS);
                        return;
                    }
                    finishWithDiag("图片识别超时：截屏未取到当前画面（帧刷新失败）"
                            + "，未找到「" + TemplateStore.name(rq.tplPath) + "」", false);
                    return;
                }
                if (System.currentTimeMillis() < deadline) {
                    // 轮询期绝不显示诊断条（会镜像进截屏污染匹配区域）
                    schedule(RETRY_MS);
                    return;
                }
                finishWithDiag(rq.waitGone
                        ? "等待消失超时：图片一直存在（最高分"
                        + ImageMatcher.lastBestScore + "）"
                        : "图片识别超时：屏" + ImageMatcher.lastScreenW + "x"
                        + ImageMatcher.lastScreenH + " 最高分"
                        + ImageMatcher.lastBestScore + "/阈值" + rq.similarity
                        + "，未找到「" + TemplateStore.name(rq.tplPath) + "」", true);
            });
        }

        /** 场景门控等待提示只发一次。 */
        boolean gateWarned;

        private void onGateBlocked() {
            if (cancelled()) {
                EventBus.post(new AppEvents.HideImageDiag());
                return;
            }
            if (!gateWarned) {
                gateWarned = true;
                toast(rq, "场景门控：当前界面不是「" + rq.gatePkg.trim()
                        + "」，等待切换到目标界面后自动继续", true);
            }
            if (System.currentTimeMillis() < deadline) {
                schedule(GUARD_RETRY_MS);
            } else {
                EventBus.post(new AppEvents.HideImageDiag());
                toast(rq, "图片识别失败：等待「" + rq.gatePkg.trim()
                        + "」界面超时", true);
                if (rq.onFail != null) {
                    rq.onFail.run();
                }
                rq.onDone.run();
            }
        }

        private void onForegroundBlocked() {
            if (cancelled()) {
                EventBus.post(new AppEvents.HideImageDiag());
                return;
            }
            if (!selfWarned) {
                selfWarned = true;
                EventBus.post(new AppEvents.ImageDiag("图片识别等待切屏：本应用界面在前台"));
                toast(rq, "图片识别暂停：当前是本应用界面，截屏会截到自己的画面"
                        + "（模板预览会被当成目标）。请切换到桌面或目标界面，"
                        + "识别将自动继续", true);
            }
            if (System.currentTimeMillis() < deadline) {
                schedule(GUARD_RETRY_MS);
            } else {
                EventBus.post(new AppEvents.HideImageDiag());
                toast(rq, "图片识别失败：运行期间一直停在本应用界面。"
                        + "请回到目标界面后再运行脚本", true);
                if (rq.onFail != null) {
                    rq.onFail.run();
                }
                rq.onDone.run();
            }
        }

        private void schedule(long delay) {
            rq.main.postDelayed(this::attempt, delay);
        }

        /** 按多目标策略从命中数组中选出要执行的目标。 */
        private ImageMatcher.MatchResult pickTarget(ImageMatcher.MatchResult[] rs) {
            int idx;
            switch (rq.multiMode) {
                case 1:
                    idx = rs.length - 1;
                    break;
                case 2:
                    idx = rq.nth - 1;
                    if (idx >= rs.length) {
                        idx = rs.length - 1;
                    }
                    break;
                case 4:
                    // 自选多个：取序号表第一个有效项
                    idx = firstPickedIdx();
                    if (idx >= rs.length) {
                        idx = rs.length - 1;
                    }
                    break;
                case 0:
                default:
                    idx = 0;
                    break;
            }
            return rs[idx];
        }

        /** 策略 4：解析序号表，返回第一个有效序号（1-based）-1；无有效项返回 0。 */
        private int firstPickedIdx() {
            if (!rq.pickList.isEmpty()) {
                for (String part : rq.pickList.split("[,，、\\s]+")) {
                    try {
                        int n = Integer.parseInt(part.trim());
                        if (n >= 1) {
                            return n - 1;
                        }
                    } catch (NumberFormatException ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "ImageFindEngine NumberFormatException: " + ignored);
        }
                }
            }
            return 0;
        }

        /**
         * 按策略算出最终要执行的目标集合：策略 3=全部命中；策略 4=序号表
         * 选中项（按表中顺序、去重、超出取最后一处）；其余=单个目标。
         */
        private ImageMatcher.MatchResult[] selectTargets(
                ImageMatcher.MatchResult[] rs) {
            if (rq.multiMode == 3) {
                return rs;
            }
            if (rq.multiMode == 4 && !rq.pickList.isEmpty()) {
                java.util.List<ImageMatcher.MatchResult> out =
                        new java.util.ArrayList<>();
                for (String part : rq.pickList.split("[,，、\\s]+")) {
                    try {
                        int n = Integer.parseInt(part.trim());
                        if (n < 1) {
                            continue;
                        }
                        int idx = Math.min(n, rs.length) - 1;
                        ImageMatcher.MatchResult m = rs[idx];
                        if (!out.contains(m)) {
                            out.add(m);
                        }
                    } catch (NumberFormatException ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "ImageFindEngine NumberFormatException: " + ignored);
        }
                }
                if (!out.isEmpty()) {
                    return out.toArray(new ImageMatcher.MatchResult[0]);
                }
            }
            return new ImageMatcher.MatchResult[]{pickTarget(rs)};
        }

        /**
         * 命中：可视化 + 存证 + 执行动作 + 反馈 + onDone。
         * 策略 3（全部点击）依次执行每个命中，间隔 150ms；坐标给变量时
         * 只取第一个（变量只装得下一对坐标）。
         */
        private void onHit(ImageMatcher.MatchResult[] rs) {
            ImageMatcher.MatchResult[] targets = selectTargets(rs);
            ImageMatcher.MatchResult r = targets[0];
            // 帧检查窗（红框标命中位置）：独立拷贝，主线程同步生成缩略图后
            // 才交给 IO 线程写盘回收（可视化取按策略选中的首个目标）
            Bitmap hitFrame = ScreenCapture.lastFrameCopy();
            String inspectInfo = (rs.length > 1
                    ? "命中 " + rs.length + " 处  " : "")
                    + "命中 " + r.score + " 分  中心("
                    + r.centerX() + "," + r.centerY() + ")  帧"
                    + ImageMatcher.lastScreenW + "x" + ImageMatcher.lastScreenH
                    + (r.scale != 1.0
                            ? "  缩放×" + fmt2(r.scale) : "")
                    + (rq.filters.active()
                            ? "  滤镜:" + rq.filters : "")
                    + "\n候选: " + ImageMatcher.lastTopCandidates;
            // v2.37.56 诊断显示=关时跳过可视化，diag 图仍存盘
            if (!rq.quiet) {
                EventBus.post(new AppEvents.ShowFrameInspect(hitFrame, r.x, r.y, r.w, r.h,
                        hitTpl(), inspectInfo));
            }
            String tag = "hit_s" + r.score + "_x" + r.centerX()
                    + "_y" + r.centerY();
            TaskRunner.io(() -> ImageDiag.save(rq.appContext, hitFrame, hitTpl(),
                    new Rect(r.x, r.y, r.x + r.w, r.y + r.h), tag));

            if (targets.length > 1 && rq.actionType != ACT_COORD_VAR) {
                // 多目标执行：主线程 postDelayed 链依次 applyAction
                applyAll(targets, 0);
                return;
            }

            String res = applyAction(r);
            if (!rq.quiet) {
                String msg = "图片识别 命中 " + r.score + " 分 → " + res;
                EventBus.post(new AppEvents.ImageDiag(msg));
                rq.main.postDelayed(FloatingService::hideImageDiag, 1800);
                toast(rq, "图片识别「" + TemplateStore.name(rq.tplPath) + "」命中 "
                        + r.score + " 分 " + res, false);
            }
            rq.main.postDelayed(rq.onDone, 300);
        }

        /** v2.24.51：命中模板位图（多模板组时取命中的那张，诊断展示用）。 */
    private Bitmap hitTpl() {
        return (hitTplIdx >= 0 && tpls != null && hitTplIdx < tpls.length)
                ? tpls[hitTplIdx] : tpl();
    }

    /** 策略 3：依次执行全部命中，间隔 150ms，最后一个完成后回调 onDone。 */
        private void applyAll(ImageMatcher.MatchResult[] rs, int i) {
            if (cancelled()) {
                EventBus.post(new AppEvents.HideImageDiag());
                return;
            }
            String res = applyAction(rs[i]);
            if (!rq.quiet) {
                EventBus.post(new AppEvents.ImageDiag("图片识别 多目标 "
                        + (i + 1) + "/" + rs.length + " → " + res));
            }
            if (i + 1 < rs.length) {
                rq.main.postDelayed(() -> applyAll(rs, i + 1), 150);
                return;
            }
            if (!rq.quiet) {
                String msg = "图片识别 多目标已执行 " + rs.length + " 处";
                EventBus.post(new AppEvents.ImageDiag(msg));
                rq.main.postDelayed(FloatingService::hideImageDiag, 1800);
                toast(rq, "图片识别「" + TemplateStore.name(rq.tplPath)
                        + "」已执行 " + rs.length + " 处点击", false);
            }
            rq.main.postDelayed(rq.onDone, 300);
        }

        /** 超时收尾：帧检查窗 + 存证 + 明确原因 + onDone。 */
        private void finishWithDiag(String msg, boolean withBest) {
            boolean show = !rq.quiet;
            if (show) {
                EventBus.post(new AppEvents.ImageDiag(msg));
                rq.main.postDelayed(FloatingService::hideImageDiag, 3200);
                toast(rq, msg + "（已存诊断图 diag 目录与相册）", true);
            }
            Bitmap diagFrame = ScreenCapture.lastFrameCopy();
            String inspectInfo = "超时 最高" + ImageMatcher.lastBestScore
                    + "/阈值" + rq.similarity + "  帧"
                    + ImageMatcher.lastScreenW + "x" + ImageMatcher.lastScreenH
                    + "\n候选: " + ImageMatcher.lastTopCandidates;
            if (show) {
                EventBus.post(new AppEvents.ShowFrameInspect(diagFrame,
                        ImageMatcher.lastBestX, ImageMatcher.lastBestY,
                        ImageMatcher.lastBestX >= 0 ? ImageMatcher.lastBestW : 0,
                        ImageMatcher.lastBestX >= 0 ? ImageMatcher.lastBestH : 0,
                        tpl(), inspectInfo));
            }
            String tag = "timeout_s" + ImageMatcher.lastBestScore;
            Rect best = withBest && ImageMatcher.lastBestX >= 0
                    ? new Rect(ImageMatcher.lastBestX, ImageMatcher.lastBestY,
                            ImageMatcher.lastBestX + ImageMatcher.lastBestW,
                            ImageMatcher.lastBestY + ImageMatcher.lastBestH)
                    : null;
            TaskRunner.io(() -> ImageDiag.save(rq.appContext, diagFrame, tpl(),
                    best, tag));
            if (rq.onFail != null) {
                rq.onFail.run();
            }
            rq.onDone.run();
        }

        /** 对命中执行配置的动作，返回给用户看的结果描述。 */
        private String applyAction(ImageMatcher.MatchResult r) {
            // v2.37.141 目标标记（TouchTool MarkTargetFloatView 移植）
            RunFeedback.showTargetArea(rq.appContext,
                    new Rect(r.x, r.y, r.x + r.w, r.y + r.h));
            ZdjlAccessibilityService service = ZdjlAccessibilityService.get();
            int cx = r.centerX();
            int cy = r.centerY();
            // v2.24.51 命中随机偏移：矩形内缩 25% 后随机取点，避免每次都点同一像素
            if (rq.randOffset && r.w > 8 && r.h > 8) {
                int mx = Math.max(1, r.w / 4);
                int my = Math.max(1, r.h / 4);
                cx = r.x + mx + (int) (Math.random() * (r.w - 2 * mx));
                cy = r.y + my + (int) (Math.random() * (r.h - 2 * my));
            }
            // 坐标换算：截屏=物理屏坐标系，dispatchGesture=内容坐标系；
            // 两者尺寸一致时是零成本直通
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
                        return "已命中但无障碍服务未连接，无法点击";
                    }
                    // 回调明确反映手势是否真被系统接受
                    service.click(gx, gy, ok -> {
                        if (!ok) {
                            toast(rq, "图片识别：手势被系统取消"
                                    + "（可能被其它悬浮窗拦截）", true);
                        }
                    });
                    if (!rq.quiet) {
                        EventBus.post(new AppEvents.HitMark(gx, gy));
                    }
                    return "已点击(" + gx + "," + gy + ")";
                }
            }
        }
    }
}
