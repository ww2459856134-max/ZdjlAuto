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
 * v2.24.66 OCR 找字点击引擎：截屏识别文字，找到目标文字后点击其坐标框。
 * 支持 包含/精确/前缀 匹配、多目标策略、等待消失、随机偏移、置信度过滤、
 * 只留字符、滤镜预处理、小字放大。轮询节奏与图片识别一致（300ms/帧）。
 */
public final class OcrFindEngine {

    /** 请求描述（一次找字点击的全部参数）。 */
    public static final class Request {
        public final Context appContext;
        public final Handler main;
        /** 目标文字（匹配词）。 */
        public String target = "";
        /** 文字匹配方式：0=包含 1=精确 2=前缀。 */
        public int matchMode;
        /** 多目标：0=点第一个 1=点最后一个 2=点第 N 个 3=全部点击。 */
        public int multi;
        /** 策略 2 的序号 N（1-based，超出取最后一个）。 */
        public int nth = 1;
        /** 命中坐标写入的变量名（可空）。 */
        public String coordVar = "";
        /** 识别区域（屏幕物理像素坐标，null=全屏）。 */
        public Rect region;
        public long timeoutMs = 5000;
        /** 等待消失：文字还在=继续等，消失=成功。 */
        public boolean waitGone;
        /** 命中随机偏移（框内缩 25% 随机取点）。 */
        public boolean randOffset;
        /** 置信度下限百分比（0=默认 60）。 */
        public int confPct;
        /** 只留字符：0=全部 1=数字 2=数字+字母。 */
        public int keep;
        /** 滤镜预处理（可空）。 */
        public ImageFilter.Config filters;
        /** 识别引擎：0=本地 ML Kit 1=百度云 2=Paddle 高精度。 */
        public int engine;
        /** v2.24.74 点击方式：0=点击 1=长按 2=双击。 */
        public int clickMode;
        /** v2.24.74 结果动作位掩码：bit0=剪贴板 bit1=通知（作用于目标文字）。 */
        public int shareMask;
        public Runnable onDone;
        public ImageFindEngine.BooleanSupplier isCancelled;
        /** 未命中结束时的失败反馈（nodeFailed 标记）。 */
        public Runnable onFail;

        public Request(Context appContext) {
            this.appContext = appContext.getApplicationContext();
            this.main = new Handler(Looper.getMainLooper());
        }
    }

    private OcrFindEngine() {
    }

    /** 启动一次找字。 */
    public static void find(Request rq) {
        EventBus.post(new AppEvents.HideImageDiag());
        if (rq.target == null || rq.target.trim().isEmpty()) {
            failNow(rq, "找字点击：未填写目标文字");
            return;
        }
        if (!ScreenCapture.isReady()) {
            failNow(rq, "找字点击：屏幕采集未就绪（请先授权录屏）");
            return;
        }
        if (rq.timeoutMs <= 0) {
            rq.timeoutMs = 5000;
        }
        if (rq.engine == 2 || rq.engine == 3) {
            // Paddle/数字模型首次要加载模型：先预热（不计入超时）再开始轮询
            boolean digit = rq.engine == 3;
            TaskRunner.io(() -> {
                if (digit) {
                    PaddleOcrEngine.warmupDigit(rq.appContext);
                } else {
                    PaddleOcrEngine.warmup(rq.appContext);
                }
                new Runner(rq, System.currentTimeMillis() + rq.timeoutMs)
                        .attempt();
            });
        } else {
            new Runner(rq, System.currentTimeMillis() + rq.timeoutMs)
                    .attempt();
        }
    }

    private static void failNow(Request rq, String msg) {
        if (rq.onFail != null) {
            rq.onFail.run();
        }
        EventBus.post(new AppEvents.ImageDiag(msg));
        rq.main.postDelayed(FloatingService::hideImageDiag, 2800);
        Toast.makeText(rq.appContext, msg, Toast.LENGTH_LONG).show();
        rq.main.postDelayed(rq.onDone, 300);
    }

    private static final class Runner {
        final Request rq;
        final long deadline;
        /** 最近一次识别异常（用于超时诊断，v2.24.70）。 */
        String lastErr;

        Runner(Request rq, long deadline) {
            this.rq = rq;
            this.deadline = deadline;
        }

        boolean cancelled() {
            return rq.isCancelled != null && rq.isCancelled.get();
        }

        void attempt() {
            if (cancelled()) {
                EventBus.post(new AppEvents.HideImageDiag());
                return;
            }
            TaskRunner.io(this::ioAttempt);
        }

        private void ioAttempt() {
            // 自匹配守卫：本应用前台不截屏
            if (ZdjlApp.isAppForeground()) {
                finishMissed("当前是本应用界面，无法截屏识别");
                return;
            }
            java.util.List<OcrCore.Line> hits = null;
            boolean fresh = false;
            try {
                Bitmap screen = ScreenCapture.freshCapture(rq.appContext);
                if (screen != null) {
                    fresh = true;
                    int l = 0;
                    int t = 0;
                    int r = screen.getWidth();
                    int b = screen.getHeight();
                    if (rq.region != null) {
                        l = Math.max(0, Math.min(screen.getWidth() - 2,
                                rq.region.left));
                        t = Math.max(0, Math.min(screen.getHeight() - 2,
                                rq.region.top));
                        r = Math.min(screen.getWidth(),
                                Math.max(l + 2, rq.region.right));
                        b = Math.min(screen.getHeight(),
                                Math.max(t + 2, rq.region.bottom));
                    }
                    Bitmap crop = Bitmap.createBitmap(screen, l, t,
                            r - l, b - t);
                    // v2.24.69 三引擎：1=百度云 2=Paddle（原图直识，f=1），0=本地（放大+滤镜）
                    java.util.List<OcrCore.Line> lines;
                    float f;
                    if (rq.engine == 1) {
                        lines = BaiduOcrClient.recognize(rq.appContext, crop);
                        f = 1f;
                    } else if (rq.engine == 2) {
                        Bitmap pre = OcrCore.preprocess(crop, rq.filters);
                        lines = PaddleOcrEngine.recognize(rq.appContext, pre,
                                rq.confPct, rq.keep);
                        if (pre != crop) {
                            pre.recycle();
                        }
                        f = 1f;
                    } else if (rq.engine == 3) {
                        Bitmap pre = OcrCore.preprocess(crop, rq.filters);
                        lines = PaddleOcrEngine.recognizeDigits(
                                rq.appContext, pre, rq.confPct, 1);
                        if (pre != crop) {
                            pre.recycle();
                        }
                        f = 1f;
                    } else {
                        // 小字放大 + 滤镜预处理
                        Bitmap up = OcrCore.upscaleSmall(crop);
                        f = up.getWidth() / (float) crop.getWidth();
                        Bitmap pre = OcrCore.preprocess(up, rq.filters);
                        lines = OcrCore.recognize(pre, rq.confPct, rq.keep);
                        if (pre != up && pre != crop) {
                            pre.recycle();
                        }
                        if (up != crop) {
                            up.recycle();
                        }
                    }
                    // 匹配目标，框映射回屏幕坐标
                    String tgt = rq.target.trim().toLowerCase();
                    hits = new java.util.ArrayList<>();
                    for (OcrCore.Line ln : lines) {
                        String s = ln.text.toLowerCase();
                        boolean ok = rq.matchMode == 1 ? s.equals(tgt)
                                : rq.matchMode == 2 ? s.startsWith(tgt)
                                : s.contains(tgt);
                        if (!ok) {
                            continue;
                        }
                        Rect bb = new Rect(
                                l + Math.round(ln.box.left / f),
                                t + Math.round(ln.box.top / f),
                                l + Math.round(ln.box.right / f),
                                t + Math.round(ln.box.bottom / f));
                        hits.add(new OcrCore.Line(ln.text, ln.conf, bb));
                    }
                }
            } catch (Throwable e) {
                hits = null;
                fresh = false;
                String m = e.getMessage();
                lastErr = e.getClass().getSimpleName()
                        + (m == null ? "" : (": " + m));
                android.util.Log.e("OcrFindEngine", "识别失败", e);
            }
            if (cancelled()) {
                EventBus.post(new AppEvents.HideImageDiag());
                return;
            }
            final java.util.List<OcrCore.Line> fh = hits;
            if (rq.waitGone) {
                if (fh != null && !fh.isEmpty()) {
                    // 还在：继续等
                    repost();
                    return;
                }
                if (fresh) {
                    finishOk(null); // 消失=成功
                    return;
                }
                repost();
                return;
            }
            if (fh != null && !fh.isEmpty()) {
                finishOk(fh);
                return;
            }
            if (System.currentTimeMillis() >= deadline) {
                finishMissed("找字点击：超时未找到「" + rq.target.trim() + "」"
                        + (lastErr != null ? "（" + lastErr + "）" : ""));
                return;
            }
            repost();
        }

        private void repost() {
            if (System.currentTimeMillis() >= deadline) {
                finishMissed("找字点击：超时未找到「" + rq.target.trim() + "」"
                        + (lastErr != null ? "（" + lastErr + "）" : ""));
                return;
            }
            rq.main.postDelayed(this::attempt, 300);
        }

        /** 按多目标策略挑出要执行的命中（null=不点，等待消失成功）。 */
        private java.util.List<OcrCore.Line> pick(
                java.util.List<OcrCore.Line> hits) {
            int n = hits.size();
            java.util.List<OcrCore.Line> out = new java.util.ArrayList<>();
            switch (Math.max(0, Math.min(3, rq.multi))) {
                case 1:
                    out.add(hits.get(n - 1));
                    break;
                case 2:
                    out.add(hits.get(Math.min(n, Math.max(1, rq.nth)) - 1));
                    break;
                case 3:
                    out.addAll(hits);
                    break;
                default:
                    out.add(hits.get(0));
            }
            return out;
        }

        private void finishOk(java.util.List<OcrCore.Line> hits) {
            if (hits == null || hits.isEmpty()) {
                // 等待消失成功
                rq.main.post(() -> {
                    EventBus.post(new AppEvents.ImageDiag(
                            "找字点击：目标文字已消失 ✓"));
                    rq.main.postDelayed(FloatingService::hideImageDiag, 2000);
                    rq.onDone.run();
                });
                return;
            }
            final java.util.List<OcrCore.Line> sel = pick(hits);
            rq.main.post(() -> {
                ZdjlAccessibilityService svc = ZdjlAccessibilityService.get();
                StringBuilder desc = new StringBuilder();
                for (OcrCore.Line ln : sel) {
                    Rect bb = ln.box;
                    int cx = bb.centerX();
                    int cy = bb.centerY();
                    if (rq.randOffset && bb.width() > 8 && bb.height() > 8) {
                        int mx = Math.max(1, bb.width() / 4);
                        int my = Math.max(1, bb.height() / 4);
                        cx = bb.left + mx
                                + (int) (Math.random() * (bb.width() - 2 * mx));
                        cy = bb.top + my
                                + (int) (Math.random() * (bb.height() - 2 * my));
                    }
                    int gx = svc != null ? svc.adaptX(cx) : cx;
                    int gy = svc != null ? svc.adaptY(cy) : cy;
                    if (svc != null) {
                        // v2.24.74 点击方式扩展：点击/长按/双击
                        if (rq.clickMode == 1) {
                            svc.longClick(gx, gy, 600, null);
                        } else if (rq.clickMode == 2) {
                            svc.click(gx, gy, null);
                            svc.click(gx, gy, null);
                        } else {
                            svc.click(gx, gy, null);
                        }
                        EventBus.post(new AppEvents.HitMark(gx, gy));
                    }
                    if (!rq.coordVar.isEmpty()) {
                        ScriptEngine.setVar(rq.coordVar, cx + "," + cy);
                    }
                    if (desc.length() > 0) {
                        desc.append("、");
                    }
                    desc.append("「").append(ln.text).append("」(")
                            .append(gx).append(",").append(gy).append(")");
                }
                String msg = "找字点击：" + desc + " ✓"
                        + com.zdjl.auto.util.OcrLog.applyShare(
                        rq.appContext, rq.shareMask,
                        sel.get(0).text);
                com.zdjl.auto.util.TaskRunner.io(() ->
                        com.zdjl.auto.util.OcrLog.log(rq.appContext,
                                rq.engine, "找字点击",
                                rq.region == null ? "全屏"
                                        : rq.region.toString(),
                                rq.timeoutMs, msg));
                EventBus.post(new AppEvents.ImageDiag(msg));
                rq.main.postDelayed(FloatingService::hideImageDiag, 2000);
                rq.onDone.run();
            });
        }

        private void finishMissed(String msg) {
            rq.main.post(() -> {
                if (rq.onFail != null) {
                    rq.onFail.run();
                }
                // v2.24.74 识别日志：未命中也记录（含诊断信息）
                com.zdjl.auto.util.TaskRunner.io(() ->
                        com.zdjl.auto.util.OcrLog.log(rq.appContext,
                                rq.engine, "找字点击",
                                rq.region == null ? "全屏"
                                        : rq.region.toString(),
                                rq.timeoutMs, msg));
                EventBus.post(new AppEvents.ImageDiag(msg));
                rq.main.postDelayed(FloatingService::hideImageDiag, 2800);
                Toast.makeText(rq.appContext, msg, Toast.LENGTH_LONG).show();
                rq.onDone.run();
            });
        }
    }
}
