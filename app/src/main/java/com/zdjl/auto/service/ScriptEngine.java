package com.zdjl.auto.service;

import com.zdjl.auto.util.Prefs;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.widget.Toast;

import com.zdjl.auto.data.ExecutionLog;
import com.zdjl.auto.data.ScriptRepository;
import com.zdjl.auto.model.Action;
import com.zdjl.auto.model.Script;
import com.zdjl.auto.util.RunLog;
import com.zdjl.auto.util.AppEvents;
import com.zdjl.auto.util.EngineState;
import com.zdjl.auto.util.EventBus;
import com.zdjl.auto.util.MiniXlsx;
import com.zdjl.auto.util.TaskRunner;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 脚本执行引擎（支持任务队列）。
 *
 * <p>逐条取出脚本中的 {@link Action} 并交给无障碍服务执行，支持暂停/继续/停止，
 * 每执行一条都会通过 {@link EngineState} 把进度广播出去，供悬浮窗和界面高亮显示。
 *
 * <p><b>队列语义</b>（悬浮窗任务管理器使用）：
 * <ul>
 *   <li>{@link #enqueue(Script)}：空闲则立即执行，否则追加到队列尾部；</li>
 *   <li>当前任务正常完成后自动从队列取下一个（间隔 600ms）；</li>
 *   <li>{@link #stopAll()}：停止当前 + 清空队列（列表页"运行"的语义，避免旧任务残留）；</li>
 *   <li>{@link #skipCurrent()}：跳过当前，队列继续；</li>
 *   <li>{@link #removeFromQueue(long)}：从队列中移除指定脚本。</li>
 * </ul>
 *
 * <p>线程模型：整个执行循环跑在主线程的 {@link Handler} 上（无障碍手势派发必须在
 * 主线程调用），等待类动作通过 {@code postDelayed} 实现，因此不会阻塞 UI。
 * 执行历史在结束时异步写入数据库，不阻塞主循环。
 */
public final class ScriptEngine {

    private static volatile ScriptEngine instance;

    /** v2.35.84 解压安全上限：条目数与解压总量，防止「解压炸弹」写满存储。 */
    private static final int MAX_ZIP_ENTRIES = 10000;
    private static final long MAX_ZIP_TOTAL_BYTES = 512L * 1024 * 1024;

    /** v2.35.84 待启动的队列续跑任务引用，供 stopAll 精确撤销（见 M2 修复）。 */
    private Runnable pendingQueueRun;

    public interface CompletionCallback {
        void onFinished(long scriptId, boolean completed);
    }

    private final Context appContext;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private Script script;
    private List<Action> actions;
    private int index;
    private int loopRound;
    private boolean paused;
    /** G6: 暂停期间挂起的动作恢复入口（见 execute 的 paused 分支）。 */
    private Runnable pendingPausedExecute;
    private boolean stopped;
    // v2.32.4 坐标诊断只弹一次
    private boolean coordDiagShown;
    /** v2.24.21：当前节点是否以「失败」结束（超时/点击失败/异常），驱动「动作运行失败后」钩子。 */
    private boolean nodeFailed;

    // ---- v2.37.30 失败上下文与统一失败入口 ----
    /** 失败序号：每次 markFailed 自增；主循环用它判断「本轮节点是否发生过失败」。 */
    private long failSeq;
    /** 最近一次失败的上下文（供「运行失败后」钩子读取 err.* 变量与 RunLog 使用）。 */
    private int lastErrStep;
    private String lastErrType = "";
    private String lastErrMsg = "";
    private long lastErrAt;
    /** v2.24.39：节点动作（跳转节点/点击后跳节点）请求的目标步骤（1-based）。 */
    private Integer nodeJumpTo;
    /** v2.24.44：匹配缓存（actionIdentity → {node, windowId}），开关控制。 */
    private final java.util.HashMap<Integer, Object[]> nodeMatchCache =
            new java.util.HashMap<>();
    /** v2.24.23：失败钩子连续触发计数（防「失败→钩子→又失败」无限循环），任一节点成功即清零。 */
    private int failHookRun;
    /** 执行步数计数器：用于死循环保护（跳转次数过多时强制停止）。 */
    private long stepCount;

    /** 脚本域变量表：v2.24.98 起持久化到 engine_vars.json，跨任务/跨进程保留。 */
    /**
     * S-A4b：vars 换 synchronizedMap 包装——Excel 节点下沉后台线程后，
     * 后台写 / 主线程读并发成为常态。synchronizedMap 每方法互斥且容忍
     * null 值（ConcurrentHashMap 不允许 null，会崩）；迭代必须持 VARS_LOCK。
     */
    private static final Object VARS_LOCK = new Object();
    private final Map<String, String> vars =
            java.util.Collections.synchronizedMap(new HashMap<>());

    /**
     * 循环栈（v2.10.0）：每项为 {循环开始节点序号, 循环结束节点序号, 剩余次数}
     * （次数 -1 表示无限）。LOOP_START 入栈、LOOP_END 判断回跳、BREAK 弹栈，
     * 支持嵌套，随每次执行清空。
     */
    private final ArrayDeque<long[]> loopStack = new ArrayDeque<>();
    /** v2.35.4 与 loopStack 平行的轮次索引变量名栈（null=不记录）。 */
    private final ArrayDeque<String> loopIdxVars = new ArrayDeque<>();
    /**
     * v2.37.30 遍历列表（FOR_EACH）帧栈。帧：{start, end, cursor, items, cap}，
     * cursor 为下一项下标（0-based），cap 为上限轮数（0=不限）。
     */
    private final ArrayDeque<Object[]> feStack = new ArrayDeque<>();

    /** 运行条件「限制运行次数」：节点序号 → 已执行次数（每轮执行清空）。 */
    private final Map<Integer, Integer> runCounts = new HashMap<>();
    /** 运行条件「时间间隔」：节点序号 → 上次实际执行的毫秒时刻。 */
    private final Map<Integer, Long> lastRunMs = new HashMap<>();

    private final ArrayDeque<Script> queue = new ArrayDeque<>();

    // ---------------- v2.35.13 通知监听写变量 + 通知历史 ----------------
    /** 监听开关（发通知节点「监听其他通知(开关)」控制）。 */
    public static volatile boolean notifMonitorOn = false;
    /** 最近通知历史（最新在前，最多 50 条），格式 HH:mm:ss 来源|标题|内容。 */
    private static final java.util.Deque<String> notifHistory =
            new java.util.ArrayDeque<>();

    /** TriggerNotifListener 回调：监听开启时写入变量并记录历史。 */
    public static void onNotifObserved(Context ctx, String pkg,
                                       String title, String text) {
        if (!notifMonitorOn) {
            return;
        }
        if (pkg != null && pkg.equals(ctx.getPackageName())) {
            return; // 忽略本应用自己发的通知，防自激励
        }
        String t = title == null ? "" : title.toString();
        String c = text == null ? "" : text.toString();
        setVar("通知_来源", pkg);
        setVar("通知_标题", t);
        setVar("通知_内容", c);
        String time = new java.text.SimpleDateFormat("HH:mm:ss",
                java.util.Locale.CHINA).format(new java.util.Date());
        synchronized (notifHistory) {
            notifHistory.addFirst(time + " " + pkg + "|" + t + "|" + c);
            while (notifHistory.size() > 50) {
                notifHistory.removeLast();
            }
        }
    }

    /** 检查本应用是否已被授予「通知使用权」。 */
    private boolean isNotifListenerGranted() {
        try {
            String s = android.provider.Settings.Secure.getString(
                    appContext.getContentResolver(),
                    "enabled_notification_listeners");
            if (s == null) {
                return false;
            }
            // G5: 该设置值是 "pkg1:pkg2:pkg3" 冒号分隔列表，
            // contains 会被 com.zdjl.auto.fake 这类前缀包名误判为已授权
            String pkg = appContext.getPackageName();
            for (String p : s.split(":")) {
                if (pkg.equals(p.trim())) {
                    return true;
                }
            }
            return false;
        } catch (Exception e) {
            return false;
        }
    }

    /** 取最近 n 条历史，换行拼接（最新在前）。 */
    public static String notifHistoryText(int n) {
        synchronized (notifHistory) {
            StringBuilder sb = new StringBuilder();
            int i = 0;
            for (String s : notifHistory) {
                if (i++ >= n) {
                    break;
                }
                if (sb.length() > 0) {
                    sb.append('\n');
                }
                sb.append(s);
            }
            return sb.toString();
        }
    }

    private long startedAt;
    /** skipCurrent 之后队列应继续调度一次。 */
    private boolean autoContinue;

    private CompletionCallback completionCallback;

    private ScriptEngine(Context context) {
        this.appContext = context.getApplicationContext();
    }

    public static ScriptEngine get(Context context) {
        // v2.35.84 双重检查加锁：触发器线程与 UI 线程可能同时首次取值，
        // 旧的懒汉写法会产生两个引擎实例，各自维护一套变量表与队列。
        if (instance == null) {
            synchronized (ScriptEngine.class) {
                if (instance == null) {
                    instance = new ScriptEngine(context);
                }
            }
        }
        return instance;
    }

    // ------------------------------------------------------------ 生命周期

    /** 立即执行一个脚本：先全停（含队列），再开始。 */
    public void start(Script script, CompletionCallback callback) {
        stopAll();
        startInternal(script, callback);
    }

    /**
     * 入队一个脚本。空闲时立即执行；否则排队等待当前任务完成后串行执行。
     * 队列变化会通过 {@link EngineState} 广播。
     */
    public void enqueue(Script script) {
        if (script == null) {
            return;
        }
        if (this.script == null) {
            startInternal(script, null);
        } else {
            queue.addLast(script);
            EngineState.updateQueue(queueSnapshot());
        }
    }

    /** 从指定节点开始执行（「从此节点执行脚本」），startIdx 越界自动钳制。 */
    public void start(Script script, CompletionCallback callback, int startIdx) {
        stopAll();
        startInternal(script, callback, startIdx);
    }

    private void startInternal(Script script, CompletionCallback callback) {
        startInternal(script, callback, 0);
    }

    private void startInternal(Script script, CompletionCallback callback,
            int startIdx) {
        if (script == null || script.getActions().isEmpty()) {
            if (callback != null) {
                callback.onFinished(script == null ? -1 : script.getId(), false);
            }
            return;
        }
        // v2.37.32 启用开关：任务卡上关掉的脚本，引擎一律拒绝执行
        if (!script.isEnabled()) {
            toast("脚本「" + script.getName() + "」已停用，请先在任务卡上开启");
            if (callback != null) {
                callback.onFinished(script.getId(), false);
            }
            return;
        }
        // v2.37.141「功能启用」总开关（TouchTool APP_SERVICE 移植）：关闭时拒绝执行
        if (!com.zdjl.auto.util.FeatureSettings.isAppEnabled(appContext)) {
            toast("功能未启用，请先在「我的 → 功能启用」中开启");
            if (callback != null) {
                callback.onFinished(script.getId(), false);
            }
            return;
        }
        this.script = script;
        this.actions = script.getActions();
        this.index = Math.max(0,
                Math.min(startIdx, script.getActions().size() - 1));
        this.loopRound = 0;
        this.paused = false;
        this.stopped = false;
        this.stepCount = 0;
        this.loopStack.clear();
        this.loopIdxVars.clear();
        this.feStack.clear();
        this.runCounts.clear();
        this.lastRunMs.clear();
        this.startedAt = System.currentTimeMillis();
        this.completionCallback = callback;
        // 健壮性加固：心跳自检——节点长时间无进展时留痕（不强行停止，
        // 因为等待类节点合法等待可达数分钟，只做可观察性）
        this.lastProgressAt = System.currentTimeMillis();
        if (heartbeatTask == null) {
            heartbeatTask = this::heartbeatCheck;
        }
        handler.postDelayed(heartbeatTask, HEARTBEAT_MS);
        // v2.37.141「任务日志重置」：任务开始时按开关清空运行日志
        if (com.zdjl.auto.util.FeatureSettings.isResetLogEnabled(appContext)) {
            RunLog.clear();
        }
        RunLog.log("▶▶▶ 开始执行任务:" + script.getName());
        // v2.37.141「任务运行时提示」：顶部小圆点 1.5s
        RunFeedback.showRunningTip(appContext);
        // v2.24.98：不再无条件清空，改为加载上次落盘的持久化变量
        loadVarsPersistent();
        // v2.35.65 懒授权：不再启动时无条件检查，只有真正需要截屏的节点
        // 执行失败（授权失效）时，才通过回调弹一次授权窗口
        ScreenCapture.onProjectionNeeded = () -> handler.post(() -> {
            if (stopped) {
                return;
            }
            toast("录屏模式未授权，请确认授权以继续");
            try {
                android.content.Intent it = new android.content.Intent(
                        appContext,
                        com.zdjl.auto.ui.PickImageProxyActivity.class);
                it.putExtra("authOnly", true);
                it.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK
                        | android.content.Intent
                                .FLAG_ACTIVITY_NO_ANIMATION);
                appContext.startActivity(it);
            } catch (Throwable ignore) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "ScriptEngine Throwable: " + ignore);
        }
        });

        EngineState.update(EngineState.Status.RUNNING, script.getId(),
                script.getName(), 0, actions.size());

        if (script.getId() > 0) {
            ScriptRepository.get(appContext).incrementRunCount(script.getId());
        }

        long delay = Math.max(0, script.getStartDelay());
        // v2.37.30 脚本级「脚本开始」钩子：先跑钩子再进入主循环
        runScriptHook("s", "脚本开始",
                () -> handler.postDelayed(this::runNext, delay));
    }

    public void pause() {
        if (script == null || stopped) {
            return;
        }
        paused = true;
        EngineState.update(EngineState.Status.PAUSED, script.getId(),
                script.getName(), index, actions.size());
    }

    public void resume() {
        if (script == null || stopped || !paused) {
            return;
        }
        paused = false;
        EngineState.update(EngineState.Status.RUNNING, script.getId(),
                script.getName(), index, actions.size());
        // G6: 优先恢复暂停时挂起的动作；没有挂起动作（在 runNext 处被暂停）
        // 才重新派发，避免当前节点被执行两次。
        Runnable p = pendingPausedExecute;
        pendingPausedExecute = null;
        if (p != null) {
            handler.post(p);
        } else {
            handler.post(this::runNext);
        }
    }

    public void togglePause() {
        if (paused) {
            resume();
        } else {
            pause();
        }
    }

    /** 停止当前任务并清空整个队列。 */

    public void stopAll() {
        ScreenCapture.onProjectionNeeded = null;
        queue.clear();
        EngineState.updateQueue(queueSnapshot());
        autoContinue = false;
        finishCurrent(ExecutionLog.STATUS_STOPPED);
        // v2.35.84 关键：任务完成后队列续跑的消息排在 handler 上，此刻 script
        // 可能已为 null（finishCurrent 直接 return），而等到生效时用户已经点了
        // 「全部停止」。不带引用地 removeCallbacksAndMessages(null) 只能清理它
        // 执行那一刻之前的消息，清不掉这条已排队的续跑，导致「点了全停，
        // 下一个任务却在 600ms 后自己跑起来」。用引用清理可精确撤销。
        // 注意不能用 postDelayed(r, token, delay) 三参重载——那是 API 28 才有的
        // 方法，minSdk 24 的设备会直接 NoSuchMethodError。
        if (pendingQueueRun != null) {
            handler.removeCallbacks(pendingQueueRun);
            pendingQueueRun = null;
        }
        // G6: 暂停期间挂起的动作随停止一并丢弃
        pendingPausedExecute = null;
        // 健壮性：心跳自检随任务结束停止
        if (heartbeatTask != null) {
            handler.removeCallbacks(heartbeatTask);
        }
    }

    /** 兼容旧调用点：等价于 stopAll。 */
    public void stop() {
        stopAll();
    }

    /** 跳过当前任务，队列中的下一个自动开始。 */
    public void skipCurrent() {
        if (script == null) {
            return;
        }
        autoContinue = true;
        finishCurrent(ExecutionLog.STATUS_STOPPED);
    }

    /** 从队列移除指定脚本，返回是否移除成功。 */
    public boolean removeFromQueue(long scriptId) {
        boolean removed = queue.removeIf(s -> s.getId() == scriptId);
        if (removed) {
            EngineState.updateQueue(queueSnapshot());
        }
        return removed;
    }

    public int getQueueSize() {
        return queue.size();
    }

    // ------------------------------------------------------------ 执行循环

    private void runNext() {
        if (stopped || script == null) {
            return;
        }
        if (paused) {
            return;
        }
        if (actions == null || index >= actions.size()) {
            // 一轮结束，判断是否继续循环
            if (script.isLoop()) {
                int limit = script.getLoopCount();
                loopRound++;
                if (limit <= 0 || loopRound < limit) {
                    index = 0;
                    EngineState.update(EngineState.Status.RUNNING, script.getId(),
                            script.getName(), 0, actions.size());
                    handler.postDelayed(this::runNext, 300);
                    return;
                }
            }
            finish(true);
            return;
        }

        Action action = actions.get(index);
        if (!action.isEnabled()) {
            // 节点被禁用（悬浮窗详情页 👁 关闭）：直接跳过
            index++;
            handler.post(this::runNext);
            return;
        }
        EngineState.update(EngineState.Status.RUNNING, script.getId(),
                script.getName(), index, actions.size());

        // 死循环保护：跳转类节点可能导致无限循环，超过阈值强制停止，避免卡死
        if (++stepCount > 1_000_000) {
            Toast.makeText(appContext, "脚本跳转次数过多，可能陷入死循环，已停止执行",
                    Toast.LENGTH_LONG).show();
            finish(false);
            return;
        }

        // v2.35.83 运行日志：记录每个节点的开始与耗时
        final long nodeStartMs = System.currentTimeMillis();
        // 心跳：每派发一个节点都算"有进展"（等待类节点合法等待不误报——
        // 心跳只看"是否有新节点被派发"）
        lastProgressAt = nodeStartMs;
        final String nodeDesc = (index + 1) + "/" + actions.size()
                + " [" + action.getType().name() + "] " + action.getSummary();
        lastProgressNode = nodeDesc;
        detailLog("▶ " + nodeDesc);

        final boolean[] advanced = {false};
        // v2.37.30：用失败序号判断本轮节点是否失败——nodeFailed 在失败钩子
        // 出口会被重置，onDone 里读到的一律是 false（旧"✗ 失败"前缀因此
        // 从未生效）；failSeq 单调递增无此问题
        final long failSeqBefore = failSeq;
        Runnable onDone = () -> {
            if (advanced[0] || stopped || script == null) {
                return;
            }
            advanced[0] = true;
            final boolean failed = failSeq != failSeqBefore;
            detailLog((failed ? "✗ 失败 " : "✓ ") + nodeDesc
                    + " 耗时" + (System.currentTimeMillis() - nodeStartMs)
                    + "ms");
            // v2.37.30 脚本级「任意节点失败后」钩子：本轮节点失败时先跑钩子
            // 再推进主流程（无需逐节点配「运行失败后」）
            if (failed && script != null && script.scriptHook("f") != null) {
                runScriptHook("f", "任意节点失败后", () -> {
                    if (stopped || script == null) {
                        return;
                    }
                    index++;
                    handler.postDelayed(this::runNext, 80);
                });
                return;
            }
            index++;
            // 把索引推进后，重新回主循环；pause 状态下 runNext 会自己等待
            handler.postDelayed(this::runNext, 80);
        };

        execute(action, onDone);
    }

    private void execute(Action action, Runnable onDone) {
        execute(action, onDone, false);
    }

    private void execute(Action action, Runnable onDone, boolean isHook) {
        // 分辨率自适应（v2.14.0）：坐标按 当前屏幕/基准分辨率 换算后执行，
        // 不修改原节点（换算产物仅为本次执行的副本）
        final Action scaledAction = CoordScale.adapt(appContext, action);
        final Runnable scaledDone = onDone;
        // 再检查一次暂停/停止，覆盖"等待过程中被暂停"的情况
        if (stopped || script == null) {
            return;
        }
        if (paused) {
            // G6: 不再 150ms 轮询空转主线程——挂起当前动作，resume() 时恢复。
            // 也顺带修掉原实现的隐患：resume() 会 post runNext，而轮询醒来后
            // 也会继续执行，两者都走会导致当前节点被执行两次。
            pendingPausedExecute = () -> execute(scaledAction, scaledDone);
            return;
        }

        ZdjlAccessibilityService service = ZdjlAccessibilityService.get();
        if (service == null) {
            // 服务掉线，无法继续执行，记为失败
            finishWith(ExecutionLog.STATUS_FAILED);
            return;
        }

        // 监听动作（v2.12.0）：钩子按运行时机插入执行流
        // 0=检查运行条件前 → 条件门控 → 1=条件满足后 → 3=开始运行前 → 动作
        // → 4=运行成功后；跳过路径走 2=条件失败后；失败路径走 5/6=运行失败后/继续后
        // v2.24.21：失败钩子不再依赖异常——识别超时/点击失败等也会触发
        nodeFailed = false;
        final Runnable hookedDone = () ->
                runAfterActionHooks(scaledAction, scaledDone, isHook);
        runListenHook(0, scaledAction, () -> {
            Runnable success = () -> runListenHook(1, scaledAction, () ->
                    dispatch(scaledAction, () ->
                            runListenHook(4, scaledAction, hookedDone)));
            if (!checkRunCondition(scaledAction,
                    () -> runListenHook(2, scaledAction, scaledDone))) {
                return;
            }
            success.run();
        });
    }

    /** v2.24.23：失败钩子连续触发上限（超过则跳过钩子并提示，防死循环）。 */
    private static final int FAIL_HOOK_MAX = 10;

    /**
     * v2.37.30 统一失败入口：此前 23 处散写 {@code nodeFailed = true}，
     * 漏写即「节点失败了但失败钩子不触发」。现在所有失败路径只调本方法，
     * 同时记录失败上下文——「运行失败后」钩子可通过 {{err.step}}/{{err.type}}/
     * {{err.msg}}/{{err.time}} 读取并做分支处理（变量保留到下次失败覆盖）。
     *
     * @param node 失败的节点（可为 null，仅记引擎级失败）
     * @param msg  失败摘要（人读，写入 err.msg 与 RunLog）
     */
    private void markFailed(Action node, String msg) {
        nodeFailed = true;
        failSeq++;
        lastErrStep = index + 1;
        lastErrType = node == null ? "" : node.getType().getLabel();
        lastErrMsg = msg == null ? "" : msg;
        lastErrAt = System.currentTimeMillis();
        RunLog.log("✗ 节点" + lastErrStep + " ["
                + lastErrType + "] " + lastErrMsg);
    }

    /** v2.24.21：动作结束统一出口——失败时先执行「运行失败后/运行继续后」钩子。 */
    private void runAfterActionHooks(Action node, Runnable next, boolean isHook) {
        Action h = null;
        if (nodeFailed) {
            h = node.listenHookAt(6) != null
                    ? node.listenHookAt(6) : node.listenHookAt(5);
            // v2.37.30：失败钩子触发前写入失败上下文变量，钩子内可用
            // {{err.step}}/{{err.type}}/{{err.msg}}/{{err.time}} 做分支；
            // 保留到下次失败覆盖（不清除，便于「结束后提示上次错误」类用法）
            synchronized (VARS_LOCK) {
                vars.put("err.step", String.valueOf(lastErrStep));
                vars.put("err.type", lastErrType);
                vars.put("err.msg", lastErrMsg);
                vars.put("err.time", new java.text.SimpleDateFormat(
                        "HH:mm:ss", java.util.Locale.US)
                        .format(new java.util.Date(lastErrAt)));
            }
        }
        nodeFailed = false;
        if (h == null) {
            // 主节点正常完成（或失败但没设失败钩子）：清零连续计数；
            // 监听钩子自身完成不清零，否则「失败→钩子→又失败」的限流会失效
            if (!isHook) {
                failHookRun = 0;
            }
            next.run();
            return;
        }
        failHookRun++;
        if (failHookRun > FAIL_HOOK_MAX) {
            // v2.37.30：限流跳过也记 RunLog——Toast 用户看不到
        detailLog("⎋ 钩子[运行失败后] 已连续触发 " + FAIL_HOOK_MAX
                    + " 次，本次跳过以防死循环");
            toast("「运行失败后」监听动作已连续触发 " + FAIL_HOOK_MAX
                    + " 次，本次跳过以防死循环");
            if (!isHook) {
                failHookRun = 0;
            }
            next.run();
            return;
        }
        detailLog("⎋ 钩子["
                + (node.listenHookAt(6) != null ? "运行失败后" : "运行继续后")
                + "] 节点" + (index + 1) + " 触发");
        // v2.24.25：钩子也按完整节点执行（可配条件/等待/嵌套监听动作）
        execute(h, next, true);
    }

    /** 运行节点某时机的监听动作（未设置直接继续）。v2.24.25：按完整节点执行，监听动作可再配监听动作。
     *  v2.37.30：钩子执行接入 RunLog——此前钩子完全无日志，线上无法区分
     *  「没触发 / 触发了但自身失败 / 被限流跳过」。 */
    private void runListenHook(int at, Action node, Runnable next) {
        Action hook = node.listenHookAt(at);
        if (hook == null || stopped || script == null) {
            next.run();
            return;
        }
        final long t0 = System.currentTimeMillis();
        final String desc = "⎋ 钩子[" + Action.LISTEN_AT_NAMES[at] + "] 节点"
                + (index + 1) + " → " + hook.getSummary();
        detailLog("▶ " + desc);
        execute(hook, () -> {
            detailLog((failStampChanged(t0) ? "✗ 失败 " : "✓ ") + desc
                    + " 耗时" + (System.currentTimeMillis() - t0) + "ms");
            next.run();
        }, true);
    }

    /** t0 之后是否发生过失败（用于钩子日志 ✓/✗ 前缀；nodeFailed 会被出口重置，不能直接用）。 */
    private boolean failStampChanged(long t0) {
        return lastErrAt >= t0;
    }

    /** 脚本级钩子（v2.37.30）：Script.listen JSON 的 "s"=开始 "e"=结束 "f"=任意节点失败后。 */
    private void runScriptHook(String key, String label, Runnable next) {
        if (script == null) {
            next.run();
            return;
        }
        Action hook = script.scriptHook(key);
        if (hook == null || stopped) {
            next.run();
            return;
        }
        final long t0 = System.currentTimeMillis();
        final String desc = "⎋ 脚本钩子[" + label + "] → " + hook.getSummary();
        detailLog("▶ " + desc);
        execute(hook, () -> {
            detailLog((failStampChanged(t0) ? "✗ 失败 " : "✓ ") + desc
                    + " 耗时" + (System.currentTimeMillis() - t0) + "ms");
            next.run();
        }, true);
    }

    /** 按节点类型执行动作的分发表：先跑前置等待与 3=开始运行前钩子，异常落入 5/6 失败钩子。 */
    private void dispatch(Action action, Runnable onDone) {
        // v2.15.3 前置等待（照官方节点列表「⏱ 等待：Xms」行）：节点执行前先延迟，
        // max>min 时在区间内随机取值（官方「使用随机延迟时间」）
        int min = action.getPreWaitMin();
        int max = action.getPreWaitMax();
        long pre = 0;
        if (min > 0) {
            pre = max > min
                    ? min + (long) (Math.random() * (max - min + 1))
                    : min;
        }
        if (pre > 0) {
            handler.postDelayed(() -> dispatchAfterPreWait(action, onDone), pre);
        } else {
            dispatchAfterPreWait(action, onDone);
        }
    }

    private void dispatchAfterPreWait(Action action, Runnable onDone) {
        runListenHook(3, action, () -> {
            try {
                doDispatch(action, onDone);
            } catch (Exception e) {
                toast("动作执行出错：" + e.getMessage());
                // v2.24.21：失败标记统一由 execute 的出口执行 5/6 失败钩子
                markFailed(action, "动作执行出错：" + e.getMessage());
                handler.post(onDone);
            }
        });
    }

    /** 按节点类型执行动作的原始分发表（条件门控通过后调用）。 */
    /**
     * v2.33.1 重写：坐标点击/长按节点执行（唯一入口，所见即所点）。
     *
     * <p>坐标系约定：节点存储、拾取、闪点、dispatchGesture 全链路
     * <b>统一使用物理屏像素</b>（真实分辨率，含状态栏/导航栏），
     * 中间不做任何自动缩放——旧版「窗口边界/反射手势区域/显示尺寸」
     * 三套启发式互相矛盾，是「拾取位置 ≠ 点击位置」的根因。
     * 特殊 ROM 由用户手动校准（adaptPoint 只认 gesture_scale_x/y）。
     *
     * <p>流程：收集坐标（多点 text 优先）→ 应用相对偏移 → 按物理屏
     * 钳制 → 物理画闪点（所见即所点）→ 派发 → 按次数/间隔连击 →
     * 力度/时长。每次脚本首个点击弹一次诊断（屏幕 + 校准状态）。
     */
    private void executeCoordTap(Action action, boolean longPress,
                                 Runnable onDone) {
        ZdjlAccessibilityService service = ZdjlAccessibilityService.get();
        if (service == null) {
            markFailed(action, "无障碍服务未连接");
            handler.post(onDone);
            return;
        }
        // v2.33.1 统一用物理屏真实宽高钳制（appContext 的内容区尺寸
        // 不含状态栏/导航栏，且随「显示大小」设置变化，不能作边界）
        final int[] scr = service.getRealScreenSize();

        // ---- 1. 收集物理坐标（多点 "x,y;x,y" 优先；text2="rand" 随机取一）
        java.util.ArrayList<int[]> pts = new java.util.ArrayList<>();
        String rawPts = action.getText();
        if (!longPress && rawPts != null && rawPts.contains(",")) {
            for (String p : rawPts.split(";")) {
                String[] xy = p.trim().split(",");
                if (xy.length >= 2) {
                    try {
                        pts.add(new int[]{Integer.parseInt(xy[0].trim()),
                                Integer.parseInt(xy[1].trim())});
                    } catch (NumberFormatException ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "ScriptEngine NumberFormatException: " + ignored);
        }
                }
            }
        }
        if (pts.isEmpty()) {
            pts.add(new int[]{action.getX1(), action.getY1()});
        } else if ("rand".equals(action.getText2()) && pts.size() > 1) {
            int[] one = pts.get(new java.util.Random().nextInt(pts.size()));
            pts = new java.util.ArrayList<>();
            pts.add(one);
        }

        // ---- 2. 相对偏移
        int dx = action.getNodeActDelay();
        int dy = action.getNodeActDelayMax();

        // ---- 3. 逐点：偏移 → 物理屏钳制 → 闪点（所见即所点）→ 派发
        int[][] taps = new int[pts.size()][];
        for (int i = 0; i < pts.size(); i++) {
            int px = Math.max(0, Math.min(scr[0] - 1,
                    pts.get(i)[0] + dx));
            int py = Math.max(0, Math.min(scr[1] - 1,
                    pts.get(i)[1] + dy));
            EventBus.post(new AppEvents.ClickDot(px, py));
            int[] g = service.adaptPoint(px, py);
            g[0] = Math.max(0, Math.min(scr[0] - 1, g[0]));
            g[1] = Math.max(0, Math.min(scr[1] - 1, g[1]));
            taps[i] = new int[]{g[0], g[1]};
        }

        // ---- 4. 诊断（每脚本首个坐标点击弹一次，全程透明）
        if (!coordDiagShown) {
            coordDiagShown = true;
            toast((longPress ? "长按" : "点击") + "诊断: "
                    + service.gestureDiag() + " | 节点("
                    + pts.get(0)[0] + "," + pts.get(0)[1] + ")→派发("
                    + taps[0][0] + "," + taps[0][1] + ")");
        }

        // ---- 5. 派发参数
        int pressure = action.getNodePressure();
        // v2.33.8 连击次数区间随机：上限 0 或 <下限时固定为下限
        int tapMin = Math.max(1, Math.min(9, action.getNodeTapCount()));
        int tapMax = Math.max(tapMin,
                Math.min(9, action.getNodeTapCountMax()));
        int gapMin = Math.max(30, action.getNodeDblGapMs() > 0
                ? action.getNodeDblGapMs() : 100);
        int gapMax = Math.max(action.getNodeDblGapMax(), gapMin);
        long holdMs = longPress
                ? resolveLongClickDur(action) : 60;

        // ---- 6. 链式派发：每点 tapMin~tapMax 次随机，间隔区间随机；
        // v2.34.2 点击链启用时每点用链内独立 次数/间隔 区间
        final int[][] fTaps = taps;
        final int[][] fChain = parseClickChain(action.getNodeChain());
        final int[] pi = {0};
        final int[] ti = {0};
        final int[] curCnt = {1};
        Runnable[] step = new Runnable[1];
        step[0] = () -> {
            if (stopped || script == null) {
                return;
            }
            int[] cp = (fChain != null && pi[0] < fChain.length)
                    ? fChain[pi[0]] : null;
            if (ti[0] == 0) {
                int n1 = cp != null && cp[0] > 0 ? cp[0] : tapMin;
                int n2 = cp != null && cp[1] >= n1 ? cp[1] : n1;
                curCnt[0] = randRange(n1, n2);
            }
            int[] g = fTaps[pi[0]];
            // v2.37.141 手势轨迹（TouchTool TouchPathFloatView 移植）
            RunFeedback.showGesturePoint(appContext, g[0], g[1]);
            if (longPress) {
                service.longClick(g[0], g[1], holdMs, ok -> {
                    if (!ok) markFailed(action, "长按手势执行失败");
                });
            } else {
                service.click(g[0], g[1], pressure, ok -> {
                    if (!ok) markFailed(action, "点击手势执行失败");
                });
            }
            ti[0]++;
            if (ti[0] >= curCnt[0]) {
                ti[0] = 0;
                pi[0]++;
            }
            if (pi[0] >= fTaps.length) {
                advanceOnce(onDone);
                return;
            }
            int g1 = cp != null && cp[2] > 0 ? Math.max(30, cp[2]) : gapMin;
            int g2 = cp != null && cp[3] >= g1 ? cp[3] : g1;
            handler.postDelayed(step[0], randRange(g1, g2));
        };
        step[0].run();
        long worst = (long) fTaps.length * tapMax * gapMax + 800
                + (longPress ? holdMs : 0);
        postDoneFallback(onDone, Math.max(600, worst));
    }

    /**
     * v2.34.2 解析点击链 JSON：[{"n1":..,"n2":..,"g1":..,"g2":..},…]
     * 逐点独立 连击次数/间隔 区间；空或非法返回 null（用全局区间）。
     */
    private static int[][] parseClickChain(String json) {
        if (json == null || json.trim().isEmpty()) {
            return null;
        }
        try {
            org.json.JSONArray arr = new org.json.JSONArray(json);
            int[][] r = new int[arr.length()][];
            for (int i = 0; i < arr.length(); i++) {
                org.json.JSONObject o = arr.getJSONObject(i);
                r[i] = new int[]{o.optInt("n1", 0), o.optInt("n2", 0),
                        o.optInt("g1", 0), o.optInt("g2", 0)};
            }
            return r;
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * v2.34.6 Shell点击：通过 shell `input tap` 命令完成点击。
     * 通道自动：Shizuku → su 依次尝试。坐标/多点/随机单点/连击区间/点击链
     * 与「点击」节点同数据字段；duration>=100 时按住（input swipe 原地）。
     */
    private void executeShellTap(Action action, Runnable onDone) {
        ZdjlAccessibilityService service = ZdjlAccessibilityService.get();
        final int[] scr = service != null ? service.getRealScreenSize()
                : new int[]{1080, 2400};
        // 收集坐标（多点 "x,y;x,y" 优先；text2="rand" 随机取一）
        java.util.ArrayList<int[]> pts = new java.util.ArrayList<>();
        String rawPts = action.getText();
        if (rawPts != null && rawPts.contains(",")) {
            for (String p : rawPts.split(";")) {
                String[] xy = p.trim().split(",");
                if (xy.length >= 2) {
                    try {
                        pts.add(new int[]{Integer.parseInt(xy[0].trim()),
                                Integer.parseInt(xy[1].trim())});
                    } catch (NumberFormatException ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "ScriptEngine NumberFormatException: " + ignored);
        }
                }
            }
        }
        if (pts.isEmpty()) {
            pts.add(new int[]{action.getX1(), action.getY1()});
        } else if ("rand".equals(action.getText2()) && pts.size() > 1) {
            int[] one = pts.get(new java.util.Random().nextInt(pts.size()));
            pts = new java.util.ArrayList<>();
            pts.add(one);
        }
        int dx = action.getNodeActDelay();
        int dy = action.getNodeActDelayMax();
        int[][] taps = new int[pts.size()][];
        for (int i = 0; i < pts.size(); i++) {
            int px = Math.max(0, Math.min(scr[0] - 1,
                    pts.get(i)[0] + dx));
            int py = Math.max(0, Math.min(scr[1] - 1,
                    pts.get(i)[1] + dy));
            taps[i] = new int[]{px, py};
            EventBus.post(new AppEvents.ClickDot(px, py));
        }
        // v2.34.7 不分通道：自动依次尝试 Shizuku → su
        int tapMin0 = Math.max(1, Math.min(9, action.getNodeTapCount()));
        int tapMax0 = Math.max(tapMin0,
                Math.min(9, action.getNodeTapCountMax()));
        int gapMin = Math.max(30, action.getNodeDblGapMs() > 0
                ? action.getNodeDblGapMs() : 100);
        int gapMax = Math.max(action.getNodeDblGapMax(), gapMin);
        final int fTapMin = tapMin0;
        final int fTapMax = tapMax0;
        final int fGapMin = gapMin;
        final int fGapMax = gapMax;
        final long holdMs = action.getDuration() >= 100
                ? action.getDuration() : 0;
        final int[][] fTaps = taps;
        final int[][] fChain = parseClickChain(action.getNodeChain());
        new Thread(() -> {
            boolean ok = true;
            outer:
            for (int pi = 0; pi < fTaps.length; pi++) {
                int[] cp = fChain != null && pi < fChain.length
                        ? fChain[pi] : null;
                int n1 = cp != null && cp[0] > 0 ? cp[0] : fTapMin;
                int n2 = cp != null && cp[1] >= n1 ? cp[1] : n1;
                int g1 = cp != null && cp[2] > 0
                        ? Math.max(30, cp[2]) : fGapMin;
                int g2 = cp != null && cp[3] >= g1 ? cp[3] : g1;
                int cnt = randRange(n1, n2);
                for (int t = 0; t < cnt; t++) {
                    if (stopped || script == null) {
                        break outer;
                    }
                    if (!shellTapSync(fTaps[pi][0], fTaps[pi][1],
                            holdMs)) {
                        ok = false;
                    }
                    if (t < cnt - 1 || pi < fTaps.length - 1) {
                        try {
                            Thread.sleep(randRange(g1, g2));
                        } catch (InterruptedException ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "ScriptEngine InterruptedException: " + ignored);
        }
                    }
                }
            }
            final boolean fOk = ok;
            handler.postDelayed(() -> {
                if (!fOk) {
                    markFailed(action, "Shell点击失败：请检查 Shizuku/su 通道后重试");
                    toast("Shell点击失败：请检查 Shizuku/su 通道后重试");
                }
                onDone.run();
            }, 30);
        }).start();
    }

    /** 单次 shell 点击：自动通道 Shizuku → su 依次尝试。 */
    /** v2.35.10 日志单条值截断（保留完整前 160 字符）。 */
    private static String trimLog(String s) {
        if (s == null) {
            return "";
        }
        String t = s.replace("\n", "\\n");
        return t.length() <= 160 ? t : t.substring(0, 160) + "…(共 "
                + s.length() + " 字)";
    }

    /** v2.35.9 TTS 懒加载实例与待播内容。 */
    private android.speech.tts.TextToSpeech tts;
    /** G11: TTS 引擎是否已就绪（onInit SUCCESS 后为 true）。 */
    private volatile boolean ttsReady;
    /**
     * G11: 本地播报队列。原实现用单个 ttsPending 字符串 + onInit 回调，
     * 首句播报依赖"回调晚于赋值"的时序赌注，且回调迟到时播的是最后一句；
     * 改为队列串行，init 成功后按序 drain，播报顺序与脚本顺序严格一致。
     */
    private final java.util.ArrayDeque<String> ttsQueue =
            new java.util.ArrayDeque<>();

    private void drainTtsQueue() {
        if (tts == null || !ttsReady) {
            return;
        }
        String s;
        while ((s = ttsQueue.pollFirst()) != null) {
            tts.speak(s, android.speech.tts.TextToSpeech.QUEUE_ADD, null, "zdjl");
        }
    }

    /** v2.35.9 文件 / 交互 / 网络节点组统一执行器。 */
    // ---------------- v2.35.14 Excel/CSV 表格节点 ----------------

    /** Excel 方式：0读单元格 1读一行 2逐行递进 3读全部 4条件查找
     *  5写单元格 6追加行 7覆盖行 8插入行 9删除行 10列表写入 */
    private void executeExcelOp(Action action, Runnable onDone) {
        final int op = action.getOp();
        final String a1 = interpolate(action.getText() == null
                ? "" : action.getText()).trim();
        final String a2 = interpolate(action.getText2() == null
                ? "" : action.getText2()).trim();
        final String key = interpolate(action.getPickList() == null
                ? "" : action.getPickList()).trim();
        final String sheet = interpolate(action.getText3() == null
                ? "" : action.getText3()).trim();
        final Runnable fail = () -> handler.postDelayed(onDone, 80);
        if (a1.isEmpty()) {
            toast("Excel 文件路径不能为空");
            fail.run();
            return;
        }
        java.io.File f = resolveVarFile(a1);
        String path = f.getAbsolutePath();
        // 读类操作：文件必须存在（0~4 读单元格/行/全部/查找，
        // 11~15 读区域/倒序/多条件/模糊/字典，20 行列数，22 导出）
        boolean isRead = op <= 4 || op == 11 || op == 12 || op == 13
                || op == 14 || op == 15 || op == 20 || op == 22;
        if (isRead && !MiniXlsx.isTableFile(path)) {
            toast("不支持的表格文件（仅 .xlsx/.csv）：" + a1);
            fail.run();
            return;
        }
        if (isRead && !f.exists()) {
            toast("文件不存在：" + a1);
            fail.run();
            return;
        }
        // S-A4b：xlsx 解析/写盘是重 IO，整体下沉后台线程——主线程零阻塞。
        // toast 已统一 post 回主线程，vars 已换线程安全 Map，回调 onDone
        // 经 handler 调度（线程无关）。内部 return 语义不变（退出本 lambda）。
        TaskRunner.io(() -> {
        try {
            switch (op) {
                case 0: { // 读取单元格：key="行,列"（1-based），结果→text2
                    String[] rc = key.split("[,，]");
                    int r = (int) parseNum(interpolate(rc[0]));
                    int c = (int) parseNum(interpolate(
                            rc.length > 1 ? rc[1] : "1"));
                    List<List<String>> g = MiniXlsx.read(path, sheet);
                    String v = cellAt(g, r, c);
                    setVar(a2.isEmpty() ? "单元格" : a2, v);
                    toast("读取 [" + r + "," + c + "] = " + v);
                    break;
                }
                case 1:
                case 2: { // 读取一行 / 逐行递进：表头开关=targetIndex>=1
                    boolean header = action.getTargetIndex() >= 1;
                    List<List<String>> g = MiniXlsx.read(path, sheet);
                    List<String> head = header && !g.isEmpty()
                            ? g.get(0) : null;
                    int r;
                    if (op == 2) {
                        String ck = "Excel游标_" + path + "@"
                                + (sheet.isEmpty() ? "0" : sheet);
                        r = (int) parseNum(getVar(ck)) + 1;
                        if (r < 1) {
                            r = 1;
                        }
                        // 有表头时数据从第2行开始
                        if (header && r < 2 && g.size() > 1) {
                            r = 2;
                        }
                        if (r > g.size()) {
                            toast("已读完全表（共 "
                                    + Math.max(0, g.size()
                                    - (header ? 1 : 0)) + " 行数据），"
                                    + "请走失败动作");
                            fail.run();
                            return;
                        }
                        setVar(ck, String.valueOf(r));
                    } else {
                        r = (int) parseNum(interpolate(key));
                        if (r < 1) {
                            r = 1;
                        }
                    }
                    if (r > g.size()) {
                        toast("行号超出范围：共 " + g.size() + " 行");
                        fail.run();
                        return;
                    }
                    List<String> row = g.get(r - 1);
                    String prefix = a2.isEmpty() ? "" : a2 + "_";
                    for (int i = 0; i < row.size(); i++) {
                        String name;
                        if (head != null && i < head.size()
                                && !head.get(i).trim().isEmpty()) {
                            name = head.get(i).trim();
                        } else {
                            name = "列" + (i + 1);
                        }
                        setVar(prefix + name, row.get(i));
                    }
                    setVar((a2.isEmpty() ? "" : a2 + "_") + "行号",
                            String.valueOf(r));
                    toast("已读取第 " + r + " 行（" + row.size() + " 列）");
                    break;
                }
                case 3: { // 读取全部→列表：一行一项，单元格用 | 连接
                    List<List<String>> g = MiniXlsx.read(path, sheet);
                    StringBuilder sb = new StringBuilder();
                    for (List<String> row : g) {
                        if (sb.length() > 0) {
                            sb.append(',');
                        }
                        sb.append(joinCols(row));
                    }
                    String name = a2.isEmpty() ? "表格" : a2;
                    vars.put(name, sb.toString());
                    logVarChange(name, "", sb.toString());
                    toast("已读取 " + g.size() + " 行到列表「" + name + "」");
                    break;
                }
                case 4: { // 条件查找：key="列号,值"，结果行号→text2（0=未找到）
                    String[] kv = key.split("[,，]", 2);
                    int c = (int) parseNum(interpolate(kv[0]));
                    String want = interpolate(
                            kv.length > 1 ? kv[1] : "").trim();
                    List<List<String>> g = MiniXlsx.read(path, sheet);
                    int found = 0;
                    for (int i = 0; i < g.size(); i++) {
                        String v = cellAt(g, i + 1, c).trim();
                        if (v.equals(want)) {
                            found = i + 1;
                            break;
                        }
                    }
                    String base = a2.isEmpty() ? "查找行" : a2;
                    setVar(base, String.valueOf(found));
                    setVar(base + "_整行", found > 0
                            ? new ArrayList<>(g.get(found - 1)).toString()
                            : "");
                    toast(found > 0 ? "找到于第 " + found + " 行"
                            : "未找到：" + want);
                    break;
                }
                case 5: { // 写入单元格：key="行,列"，值=text2
                    String[] rc = key.split("[,，]");
                    int r = (int) parseNum(interpolate(rc[0]));
                    int c = (int) parseNum(interpolate(
                            rc.length > 1 ? rc[1] : "1"));
                    List<List<String>> g = f.exists()
                            ? MiniXlsx.read(path, sheet)
                            : new ArrayList<>();
                    while (g.size() < r) {
                        g.add(new ArrayList<>());
                    }
                    List<String> row = g.get(r - 1);
                    while (row.size() < c) {
                        row.add("");
                    }
                    row.set(c - 1, a2);
                    MiniXlsx.write(path, g);
                    toast("已写入 [" + r + "," + c + "]（原文件备份 .bak）");
                    break;
                }
                case 6: { // 追加一行：内容=text2，逗号/|分隔多列
                    List<List<String>> row = new ArrayList<>();
                    row.add(splitCols(a2));
                    if (f.exists()
                            && path.toLowerCase().endsWith(".csv")) {
                        // v2.35.15 CSV 直写末尾，不重建文件
                        MiniXlsx.appendCsvLine(path, row.get(0));
                        toast("已追加（CSV 直写）");
                        break;
                    }
                    List<List<String>> g = f.exists()
                            ? MiniXlsx.read(path, sheet)
                            : new ArrayList<>();
                    g.add(row.get(0));
                    MiniXlsx.write(path, g);
                    toast("已追加第 " + g.size() + " 行");
                    break;
                }
                case 7:
                case 8:
                case 9: { // 覆盖行/插入行/删除行：行号=key
                    int r = (int) parseNum(interpolate(key));
                    if (r < 1) {
                        r = 1;
                    }
                    List<List<String>> g = f.exists()
                            ? MiniXlsx.read(path, sheet)
                            : new ArrayList<>();
                    if (op == 7) { // 覆盖
                        while (g.size() < r) {
                            g.add(new ArrayList<>());
                        }
                        g.set(r - 1, splitCols(a2));
                    } else if (op == 8) { // 插入
                        while (g.size() < r) {
                            g.add(new ArrayList<>());
                        }
                        g.add(r - 1, splitCols(a2));
                    } else { // 删除
                        if (r > g.size()) {
                            toast("行号超出范围：共 " + g.size() + " 行");
                            fail.run();
                            return;
                        }
                        g.remove(r - 1);
                    }
                    MiniXlsx.write(path, g);
                    toast("已完成（共 " + g.size() + " 行，备份 .bak）");
                    break;
                }
                case 11: { // 读取区域 key="起行:止行,起列:止列"（止=空/0 到末尾）
                    String[] rc = key.split("[,，]");
                    String[] rs = rc[0].split("[:：]");
                    String[] cs = (rc.length > 1 ? rc[1] : "").split("[:：]");
                    int r1 = (int) parseNum(interpolate(rs[0]));
                    int r2 = rs.length > 1
                            ? (int) parseNum(interpolate(rs[1])) : 0;
                    int c1 = (int) parseNum(interpolate(
                            cs.length > 0 ? cs[0] : "1"));
                    int c2 = cs.length > 1
                            ? (int) parseNum(interpolate(cs[1])) : 0;
                    List<List<String>> g = MiniXlsx.read(path, sheet);
                    if (r1 < 1) {
                        r1 = 1;
                    }
                    if (r2 <= 0 || r2 > g.size()) {
                        r2 = g.size();
                    }
                    if (c1 < 1) {
                        c1 = 1;
                    }
                    StringBuilder sb = new StringBuilder();
                    int cnt = 0;
                    for (int r = r1; r <= r2; r++) {
                        List<String> row = g.get(r - 1);
                        int hi = c2 <= 0 || c2 > row.size()
                                ? row.size() : c2;
                        if (sb.length() > 0) {
                            sb.append(',');
                        }
                        StringBuilder line = new StringBuilder();
                        for (int c = c1; c <= hi; c++) {
                            if (line.length() > 0) {
                                line.append('|');
                            }
                            line.append(cellAt(g, r, c));
                        }
                        sb.append(line);
                        cnt++;
                    }
                    setVar(a2.isEmpty() ? "表格区域" : a2, sb.toString());
                    toast("已读取 " + cnt + " 行区域");
                    break;
                }
                case 12: { // 倒序递进读取：从末行往前，读完全表走失败
                    boolean header = action.getTargetIndex() >= 1;
                    List<List<String>> g = MiniXlsx.read(path, sheet);
                    int floor = header && g.size() > 1 ? 2 : 1;
                    String ck = "Excel游标R_" + path + "@"
                            + (sheet.isEmpty() ? "0" : sheet);
                    int r = (int) parseNum(getVar(ck));
                    if (r <= 0) {
                        r = g.size() + 1;
                    }
                    r--;
                    if (r < floor || r > g.size()) {
                        toast("已读完全表，请走失败动作");
                        fail.run();
                        return;
                    }
                    setVar(ck, String.valueOf(r));
                    List<String> row = g.get(r - 1);
                    String prefix = a2.isEmpty() ? "" : a2 + "_";
                    for (int i = 0; i < row.size(); i++) {
                        setVar(prefix + "列" + (i + 1), row.get(i));
                    }
                    setVar((a2.isEmpty() ? "" : a2 + "_") + "行号",
                            String.valueOf(r));
                    toast("已读取第 " + r + " 行（倒序）");
                    break;
                }
                case 13: { // 多条件查找 key="列=值,列=值"（全部满足）
                    List<List<String>> g = MiniXlsx.read(path, sheet);
                    int found = 0;
                    String[] conds = key.split("[,，]");
                    for (int i = 0; i < g.size() && found == 0; i++) {
                        boolean ok = !conds[0].trim().isEmpty();
                        for (String cond : conds) {
                            String[] kv = cond.split("=", 2);
                            if (kv.length < 2) {
                                ok = false;
                                break;
                            }
                            int c = (int) parseNum(interpolate(kv[0]));
                            String want = interpolate(kv[1]).trim();
                            if (!cellAt(g, i + 1, c).trim().equals(want)) {
                                ok = false;
                                break;
                            }
                        }
                        if (ok) {
                            found = i + 1;
                        }
                    }
                    String base = a2.isEmpty() ? "查找行" : a2;
                    setVar(base, String.valueOf(found));
                    setVar(base + "_整行", found > 0
                            ? joinCols(g.get(found - 1)) : "");
                    toast(found > 0 ? "找到于第 " + found + " 行"
                            : "未找到满足全部条件的行");
                    break;
                }
                case 14: { // 模糊/正则查找 key="列号,值" 模式=targetIndex 0精确1包含2正则
                    int mode = action.getTargetIndex();
                    String[] kv = key.split("[,，]", 2);
                    int c = (int) parseNum(interpolate(kv[0]));
                    String want = interpolate(
                            kv.length > 1 ? kv[1] : "");
                    List<List<String>> g = MiniXlsx.read(path, sheet);
                    int found = 0;
                    for (int i = 0; i < g.size(); i++) {
                        String v = cellAt(g, i + 1, c).trim();
                        boolean hit;
                        if (mode == 1) {
                            hit = v.contains(want.trim());
                        } else if (mode == 2) {
                            try {
                                hit = java.util.regex.Pattern.compile(want)
                                        .matcher(v).find();
                            } catch (Exception e) {
                                hit = false;
                            }
                        } else {
                            hit = v.equals(want.trim());
                        }
                        if (hit) {
                            found = i + 1;
                            break;
                        }
                    }
                    String base = a2.isEmpty() ? "查找行" : a2;
                    setVar(base, String.valueOf(found));
                    setVar(base + "_整行", found > 0
                            ? joinCols(g.get(found - 1)) : "");
                    toast(found > 0 ? "找到于第 " + found + " 行"
                            : "未找到：" + want);
                    break;
                }
                case 15: { // 读取到字典：key=行号，表头(targetIndex>=1)做键
                    boolean header = action.getTargetIndex() >= 1;
                    int r = (int) parseNum(interpolate(key));
                    List<List<String>> g = MiniXlsx.read(path, sheet);
                    if (r < 1 || r > g.size()) {
                        toast("行号超出范围：共 " + g.size() + " 行");
                        fail.run();
                        return;
                    }
                    List<String> head = header && !g.isEmpty()
                            ? g.get(0) : null;
                    List<String> row = g.get(r - 1);
                    StringBuilder sb = new StringBuilder();
                    for (int i = 0; i < row.size(); i++) {
                        String k = head != null && i < head.size()
                                && !head.get(i).trim().isEmpty()
                                ? head.get(i).trim() : "列" + (i + 1);
                        if (sb.length() > 0) {
                            sb.append(',');
                        }
                        sb.append(k).append('=').append(row.get(i));
                    }
                    setVar(a2.isEmpty() ? "表字典" : a2, sb.toString());
                    toast("第 " + r + " 行已读为字典（" + row.size() + " 项）");
                    break;
                }
                case 16: { // 查找替换 key="旧值,新值[,列号]" text2=次数变量
                    String[] parts = key.split("[,，]");
                    String oldV = interpolate(parts[0]);
                    String newV = parts.length > 1
                            ? interpolate(parts[1]) : "";
                    int onlyCol = parts.length > 2
                            ? (int) parseNum(interpolate(parts[2])) : 0;
                    List<List<String>> g = MiniXlsx.read(path, sheet);
                    int n = 0;
                    for (List<String> row : g) {
                        for (int i = 0; i < row.size(); i++) {
                            if (onlyCol > 0 && i != onlyCol - 1) {
                                continue;
                            }
                            String v = row.get(i) == null ? "" : row.get(i);
                            if (v.contains(oldV)) {
                                row.set(i, v.replace(oldV, newV));
                                n++;
                            }
                        }
                    }
                    if (n > 0) {
                        MiniXlsx.write(path, g);
                    }
                    setVar(a2.isEmpty() ? "替换次数" : a2,
                            String.valueOf(n));
                    toast("已替换 " + n + " 个单元格");
                    break;
                }
                case 17: { // 排序 key="列号,升/降"
                    String[] parts = key.split("[,，]");
                    final int c = (int) parseNum(interpolate(parts[0]));
                    final boolean desc = parts.length > 1
                            && interpolate(parts[1]).contains("降");
                    List<List<String>> g = MiniXlsx.read(path, sheet);
                    g.sort((x, y) -> {
                        String a = c <= x.size() && c >= 1
                                ? x.get(c - 1) : "";
                        String b = c <= y.size() && c >= 1
                                ? y.get(c - 1) : "";
                        Double na = tryD(a);
                        Double nb = tryD(b);
                        int r;
                        if (na != null && nb != null) {
                            r = Double.compare(na, nb);
                        } else {
                            r = a.compareTo(b);
                        }
                        return desc ? -r : r;
                    });
                    MiniXlsx.write(path, g);
                    toast("已按第 " + c + " 列" + (desc ? "降序" : "升序")
                            + "排序（共 " + g.size() + " 行）");
                    break;
                }
                case 18: { // 去重 key=列号（空=整行）text2=删除行数
                    int c = (int) parseNum(interpolate(key));
                    List<List<String>> g = MiniXlsx.read(path, sheet);
                    java.util.Set<String> seen = new java.util.HashSet<>();
                    List<List<String>> out = new ArrayList<>();
                    for (List<String> row : g) {
                        String sig = c >= 1 && c <= row.size()
                                ? row.get(c - 1) : joinCols(row);
                        if (seen.add(sig)) {
                            out.add(row);
                        }
                    }
                    int removed = g.size() - out.size();
                    if (removed > 0) {
                        MiniXlsx.write(path, out);
                    }
                    setVar(a2.isEmpty() ? "删除行数" : a2,
                            String.valueOf(removed));
                    toast("已去重：删除 " + removed + " 行");
                    break;
                }
                case 19: { // 追加去重：内容=text2，key=判重列号（空=整行）
                    int c = (int) parseNum(interpolate(key));
                    List<String> newRow = splitCols(a2);
                    boolean dup = false;
                    if (f.exists()) {
                        List<List<String>> g = MiniXlsx.read(path, sheet);
                        for (List<String> r0 : g) {
                            String a1s = c >= 1 && c <= r0.size()
                                    ? r0.get(c - 1) : joinCols(r0);
                            String b1s = c >= 1 && c <= newRow.size()
                                    ? newRow.get(c - 1) : joinCols(newRow);
                            if (a1s.equals(b1s)) {
                                dup = true;
                                break;
                            }
                        }
                    }
                    if (dup) {
                        toast("已存在相同行，跳过追加");
                    } else if (path.toLowerCase().endsWith(".csv")) {
                        MiniXlsx.appendCsvLine(path, newRow);
                        toast("已追加（CSV 直写）");
                    } else {
                        List<List<String>> g = f.exists()
                                ? MiniXlsx.read(path, sheet)
                                : new ArrayList<>();
                        g.add(newRow);
                        MiniXlsx.write(path, g);
                        toast("已追加第 " + g.size() + " 行");
                    }
                    break;
                }
                case 20: { // 行列数查询：写 前缀_行数 / 前缀_列数
                    List<List<String>> g = MiniXlsx.read(path, sheet);
                    String base = a2.isEmpty() ? "表格" : a2;
                    int maxC = 0;
                    for (List<String> row : g) {
                        if (row.size() > maxC) {
                            maxC = row.size();
                        }
                    }
                    setVar(base + "_行数", String.valueOf(g.size()));
                    setVar(base + "_列数", String.valueOf(maxC));
                    toast("共 " + g.size() + " 行 × " + maxC + " 列");
                    break;
                }
                case 21: { // 游标重置：清正序+倒序游标（按文件+工作表）
                    String sfx = (sheet.isEmpty() ? "0" : sheet);
                    String removed = "";
                    for (String pk : new String[]{"Excel游标_",
                            "Excel游标R_"}) {
                        String k = pk + path + "@" + sfx;
                        if (vars.remove(k) != null) {
                            removed = k;
                        }
                    }
                    toast(removed.isEmpty() ? "该文件无游标记录"
                            : "游标已重置");
                    break;
                }
                case 22: { // 导出CSV：源=text(xlsx/csv)，目标=text2
                    List<List<String>> g = MiniXlsx.read(path, sheet);
                    String out = a2.isEmpty()
                            ? a1.replaceAll("\\.[^.]*$", "") + ".csv" : a2;
                    MiniXlsx.writeCsv(resolveVarFile(out)
                            .getAbsolutePath(), g);
                    toast("已导出 " + g.size() + " 行 → " + out);
                    break;
                }
                case 23: { // 新建表格(模板)：text2="表头1,表头2,..."；
                    // 文件已存在则提示不覆盖
                    if (f.exists()) {
                        toast("文件已存在，未覆盖：" + a1);
                        break;
                    }
                    List<List<String>> g = new ArrayList<>();
                    g.add(splitCols(a2));
                    MiniXlsx.write(path, g);
                    toast("已创建 " + a1 + "（表头 "
                            + g.get(0).size() + " 列）");
                    break;
                }
                case 10: { // 列表写入：起始行=key，列表变量=text2（一项一行）
                    int start = (int) parseNum(interpolate(key));
                    if (start < 1) {
                        start = 1;
                    }
                    String listStr = vars.containsKey(a2)
                            ? String.valueOf(vars.get(a2)) : "";
                    if (listStr.isEmpty()) {
                        toast("列表变量为空或不存在：" + a2);
                        fail.run();
                        return;
                    }
                    String[] items = splitList(listStr, ",");
                    List<List<String>> g = f.exists()
                            ? MiniXlsx.read(path, sheet)
                            : new ArrayList<>();
                    while (g.size() < start - 1) {
                        g.add(new ArrayList<>());
                    }
                    int at = start - 1;
                    for (String item : items) {
                        List<String> row = splitCols(item.trim());
                        while (g.size() < at + 1) {
                            g.add(new ArrayList<>());
                        }
                        g.set(at, row);
                        at++;
                    }
                    MiniXlsx.write(path, g);
                    toast("已写入 " + items.length + " 行（备份 .bak）");
                    break;
                }
                default:
                    toast("未知 Excel 方式：" + op);
                    fail.run();
                    return;
            }
        } catch (Exception e) {
            toastLong("Excel 操作失败：" + e.getMessage());
        }
        handler.postDelayed(onDone, 80);
        });
    }

    /** 取单元格（1-based，越界返回空串）。 */
    private static String cellAt(List<List<String>> grid, int r, int c) {
        if (r < 1 || c < 1 || r > grid.size()) {
            return "";
        }
        List<String> row = grid.get(r - 1);
        return c <= row.size() && row.get(c - 1) != null
                ? row.get(c - 1) : "";
    }

    /** 多列内容拆分：优先 |，其次逗号（保留引号内逗号交给 csv 转义）。 */
    private static List<String> splitCols(String s) {
        List<String> out = new ArrayList<>();
        if (s.contains("|")) {
            for (String p : s.split("\\|", -1)) {
                out.add(p);
            }
        } else {
            List<String> raw = new ArrayList<>();
            StringBuilder cur = new StringBuilder();
            boolean inQ = false;
            for (int i = 0; i < s.length(); i++) {
                char ch = s.charAt(i);
                if (ch == '"') {
                    inQ = !inQ;
                    continue;
                }
                if (ch == ',' && !inQ) {
                    raw.add(cur.toString());
                    cur.setLength(0);
                } else {
                    cur.append(ch);
                }
            }
            raw.add(cur.toString());
            out.addAll(raw);
        }
        return out;
    }

    /** 多列合并：单元格用 | 连接（列表项展示用）。 */
    private static String joinCols(List<String> row) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < row.size(); i++) {
            if (i > 0) {
                sb.append('|');
            }
            sb.append(row.get(i) == null ? "" : row.get(i));
        }
        return sb.toString();
    }

    /** 读变量（不存在返回 ""）。 */
    private String getVar(String name) {
        Object v = vars.get(name);
        return v == null ? "" : String.valueOf(v);
    }

    /** 数值解析（支持小数，失败返回 0）。 */
    private static double parseNum(String s) {
        try {
            return Double.parseDouble(s.trim());
        } catch (Exception e) {
            return 0;
        }
    }

    /** v2.35.15 排序用：可解析为数字返回之，否则 null。 */
    private static Double tryD(String s) {
        try {
            String t = s == null ? "" : s.trim();
            if (t.isEmpty()) {
                return null;
            }
            return Double.parseDouble(t);
        } catch (Exception e) {
            return null;
        }
    }

    private void executeFileInteract(Action action, Runnable onDone) {
        final Action.ActionType t = action.getType();
        final int op = action.getOp();
        final String a1 = interpolate(action.getText() == null
                ? "" : action.getText()).trim();
        final String a2 = interpolate(action.getText2() == null
                ? "" : action.getText2()).trim();
        final String a3 = interpolate(action.getPickList() == null
                ? "" : action.getPickList()).trim();

        // ---- 弹窗类：主线程展示，用户操作后续跑 ----
        if (t == Action.ActionType.ASK_CHOICE) {
            String[] opts = a2.split("[,，]");
            handler.post(() -> {
                android.app.AlertDialog d = new android.app.AlertDialog.Builder(appContext)
                        .setTitle(a1.isEmpty() ? "请选择" : a1)
                        .setItems(opts, (di, w) -> {
                            String pick = opts[w].trim();
                            if (!a3.isEmpty()) {
                                setVarManual(a3, pick);
                            }
                            toast("已选择：" + pick);
                            onDone.run();
                        })
                        .setOnCancelListener(di -> {
                            if (!a3.isEmpty()) {
                                setVarManual(a3, "");
                            }
                            onDone.run();
                        })
                        .create();
                d.getWindow().setType(
                        android.view.WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY);
                d.show();
            });
            return;
        }
        if (t == Action.ActionType.ASK_INPUT) {
            handler.post(() -> {
                android.widget.EditText et = new android.widget.EditText(appContext);
                et.setText(a3);
                android.app.AlertDialog d = new android.app.AlertDialog.Builder(appContext)
                        .setTitle(a1.isEmpty() ? "请输入" : a1)
                        .setView(et)
                        .setPositiveButton("确定", (di, w) -> {
                            if (!a2.isEmpty()) {
                                setVarManual(a2, et.getText().toString());
                            }
                            onDone.run();
                        })
                        .setNegativeButton("取消", (di, w) -> {
                            if (!a2.isEmpty()) {
                                setVarManual(a2, "");
                            }
                            onDone.run();
                        })
                        .create();
                d.getWindow().setType(
                        android.view.WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY);
                d.show();
            });
            return;
        }
        if (t == Action.ActionType.VIBRATE) {
            try {
                android.os.Vibrator v = (android.os.Vibrator)
                        appContext.getSystemService(Context.VIBRATOR_SERVICE);
                if (v == null || !v.hasVibrator()) {
                    toast("设备不支持振动");
                } else if (op == 0) {
                    v.vibrate(100);
                } else if (op == 1) {
                    v.vibrate(600);
                } else {
                    String[] ps = a1.split("[,，]");
                    long[] pat = new long[ps.length];
                    for (int i = 0; i < ps.length; i++) {
                        pat[i] = parseIntSafe(ps[i], 100);
                    }
                    if (android.os.Build.VERSION.SDK_INT >= 26) {
                        v.vibrate(android.os.VibrationEffect.createWaveform(pat, -1));
                    } else {
                        v.vibrate(pat, -1);
                    }
                }
            } catch (Exception e) {
                toastLong("振动失败：" + e.getMessage());
            }
            handler.postDelayed(onDone, 100);
            return;
        }
        if (t == Action.ActionType.TTS_SPEAK) {
            if (tts == null) {
                tts = new android.speech.tts.TextToSpeech(appContext, st -> {
                    if (st == android.speech.tts.TextToSpeech.SUCCESS) {
                        ttsReady = true;
                        // G11: init 回调迟到也不丢句——按序补播队列内容
                        drainTtsQueue();
                    }
                });
            }
            if (op == 1) {
                // 打断模式：清掉尚未播出的本地队列，并清空引擎队列
                ttsQueue.clear();
                if (ttsReady) {
                    tts.speak(a1, android.speech.tts.TextToSpeech.QUEUE_FLUSH,
                            null, "zdjl");
                } else {
                    ttsQueue.addFirst(a1);
                }
            } else {
                ttsQueue.addLast(a1);
                drainTtsQueue();
            }
            toast("播报：" + brief(a1));
            handler.postDelayed(onDone, 200);
            return;
        }
        if (t == Action.ActionType.NOTIFY_SEND) {
            sendNotify(action, a1, a2, a3, op, onDone);
            return;
        }
        if (t == Action.ActionType.FILE_MGR) {
            try {
                java.io.File src = resolveVarFile(a1);
                java.io.File dst = a2.isEmpty() ? null : resolveVarFile(a2);
                boolean ok;
                switch (op) {
                    case 0: ok = copyFile(src, dst); break;
                    case 1:
                    case 2: ok = renameOrCopy(src, dst); break;
                    case 3: ok = deleteRecursive(src); break;
                    case 4: ok = src.mkdirs(); break;
                    default: ok = src.exists(); break;
                }
                if (op == 5) {
                    if (!a2.isEmpty()) {
                        setVarManual(a2, ok ? "是" : "否");
                    }
                    toast("「" + a1 + "」" + (ok ? "存在" : "不存在"));
                } else {
                    toast("文件" + Action.FILE_MGR_OPS[op]
                            + (ok ? " 成功" : " 失败（检查路径/权限）"));
                }
            } catch (Exception e) {
                toastLong("文件操作失败：" + e.getMessage());
            }
            handler.postDelayed(onDone, 100);
            return;
        }
        if (t == Action.ActionType.LIST_DIR) {
            try {
                java.io.File dir = resolveVarFile(a1);
                java.io.File[] fs = dir.listFiles();
                java.util.List<String> names = new java.util.ArrayList<>();
                if (fs != null) {
                    for (java.io.File f : fs) {
                        boolean isDir = f.isDirectory();
                        if (op == 1 && !isDir) continue;
                        if (op == 2 && isDir) continue;
                        names.add(isDir ? f.getName() + "/" : f.getName());
                    }
                }
                java.util.Collections.sort(names);
                if (!a2.isEmpty()) {
                    setVarManual(a2, String.join(",", names));
                }
                toast("列目录 → " + names.size() + " 项");
            } catch (Exception e) {
                toastLong("列目录失败：" + e.getMessage());
            }
            handler.postDelayed(onDone, 100);
            return;
        }
        if (t == Action.ActionType.FILE_LINES) {
            try {
                String content = readVarFile(a1);
                String[] lines = content.split("\n");
                String res;
                if (op == 1) {
                    res = String.valueOf(content.isEmpty() ? 0 : lines.length);
                } else {
                    int ln = Math.max(1, action.getNodeIndex());
                    res = ln <= lines.length ? lines[ln - 1] : "";
                }
                if (!a2.isEmpty()) {
                    setVarManual(a2, res);
                }
                toast("文件行读取 → " + brief(res));
            } catch (Exception e) {
                toastLong("文件行读取失败：" + e.getMessage());
            }
            handler.postDelayed(onDone, 100);
            return;
        }
        if (t == Action.ActionType.FILE_ZIP) {
            final java.io.File src = resolveVarFile(a1);
            final java.io.File dst = a2.isEmpty() ? null : resolveVarFile(a2);
            new Thread(() -> {
                String err = null;
                try {
                    if (op == 0) {
                        java.util.zip.ZipOutputStream zos =
                                new java.util.zip.ZipOutputStream(
                                        new java.io.FileOutputStream(dst));
                        zipAdd(zos, src, src.getName());
                        zos.close();
                    } else {
                        java.util.zip.ZipInputStream zis =
                                new java.util.zip.ZipInputStream(
                                        new java.io.FileInputStream(src));
                        // v2.35.84 Zip Slip 防护：ZipEntry 的名字由压缩包作者
                        // 决定，可能是 "../../../../sdcard/x" 或绝对路径。
                        // 直接 new File(dst, entry.getName()) 会写穿目标目录。
                        // 统一用 canonical path 做前缀校验，并限制总条目数与
                        // 解压总量（防「解压炸弹」把存储写满）。
                        final java.io.File baseDir = (dst == null
                                ? src.getParentFile() : dst)
                                .getCanonicalFile();
                        final String basePrefix =
                                baseDir.getPath() + java.io.File.separator;
                        byte[] buf = new byte[8192];
                        long totalBytes = 0;
                        int totalEntries = 0;
                        java.util.zip.ZipEntry e2;
                        while ((e2 = zis.getNextEntry()) != null) {
                            java.io.File out = new java.io.File(baseDir,
                                    e2.getName()).getCanonicalFile();
                            boolean inRoot = out.getPath()
                                    .equals(baseDir.getPath())
                                    || out.getPath().startsWith(basePrefix);
                            if (!inRoot) {
                                throw new java.io.IOException(
                                        "非法压缩包条目（路径穿越）："
                                                + e2.getName());
                            }
                            if (++totalEntries > MAX_ZIP_ENTRIES) {
                                throw new java.io.IOException("压缩包条目过多"
                                        + "（上限 " + MAX_ZIP_ENTRIES + "）");
                            }
                            if (e2.isDirectory()) {
                                out.mkdirs();
                                continue;
                            }
                            out.getParentFile().mkdirs();
                            java.io.FileOutputStream fos =
                                    new java.io.FileOutputStream(out);
                            boolean sizeOk = true;
                            try {
                                int n;
                                while ((n = zis.read(buf)) > 0) {
                                    totalBytes += n;
                                    if (totalBytes > MAX_ZIP_TOTAL_BYTES) {
                                        sizeOk = false;
                                        break;
                                    }
                                    fos.write(buf, 0, n);
                                }
                            } finally {
                                fos.close();
                            }
                            if (!sizeOk) {
                                out.delete();
                                throw new java.io.IOException("解压数据超限"
                                        + "（上限 "
                                        + MAX_ZIP_TOTAL_BYTES / 1048576
                                        + "MB）");
                            }
                            zis.closeEntry();
                        }
                        zis.close();
                    }
                } catch (Exception e2) {
                    err = e2.getMessage();
                }
                final String fErr = err;
                handler.postDelayed(() -> {
                    if (fErr == null) {
                        toast(Action.ZIP_OPS[op >= 0 && op < 2 ? op : 0] + " 完成");
                    } else {
                        toastLong(Action.ZIP_OPS[op >= 0 && op < 2 ? op : 0]
                                + "失败：" + fErr);
                    }
                    onDone.run();
                }, 50);
            }).start();
            return;
        }
        if (t == Action.ActionType.NET_DIAG) {
            final long timeout = action.getDuration() > 0
                    ? action.getDuration() : 3000L;
            new Thread(() -> {
                String res;
                if (op == 0) {
                    // v2.35.84 主机名白名单：a1 来自 {{变量}}，原样拼进 ping
                    // 命令可被 "; rm -rf" 之类注入。同时仍用 shellQuote 兜底。
                    if (!HOST_RE.matcher(a1.trim()).matches()) {
                        res = "地址不合法";
                    } else {
                        int[] code = {-1};
                        String out = runCmdSync("ping -c 1 -W "
                                + (timeout / 1000 + 1) + " "
                                + shellQuote(a1.trim()), 0,
                                timeout + 2000, code);
                        java.util.regex.Matcher m = java.util.regex.Pattern
                                .compile("time=([\\d.]+)").matcher(out);
                        res = code[0] == 0 && m.find()
                                ? m.group(1) + "ms" : "超时";
                    }
                } else {
                    long st0 = System.currentTimeMillis();
                    String res2 = "超时";
                    if (!safeHttpUrl(a1)) {
                        res2 = "URL 必须是 http/https";
                    } else try {
                        java.net.HttpURLConnection c =
                                (java.net.HttpURLConnection)
                                        new java.net.URL(a1).openConnection();
                        c.setConnectTimeout((int) timeout);
                        c.setReadTimeout((int) timeout);
                        c.setRequestMethod("GET");
                        int cd = c.getResponseCode();
                        res2 = "HTTP " + cd + ", "
                                + (System.currentTimeMillis() - st0) + "ms";
                    } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "ScriptEngine Exception: " + ignored);
        }
                    res = res2;
                }
                final String fRes = res;
                handler.postDelayed(() -> {
                    if (!a2.isEmpty()) {
                        setVarManual(a2, fRes);
                    }
                    toast("网络诊断 → " + a1 + " = " + fRes);
                    onDone.run();
                }, 50);
            }).start();
            return;
        }
        if (t == Action.ActionType.DOWNLOAD_FILE) {
            new Thread(() -> {
                String msg;
                if (!safeHttpUrl(a1)) {
                    msg = "下载失败：URL 必须是 http/https";
                    toastLong(msg);
                    handler.postDelayed(onDone, 100);
                    return;
                }
                try {
                    java.io.File out = resolveVarFile(a2.isEmpty()
                            ? "download_" + System.currentTimeMillis() : a2);
                    out.getParentFile().mkdirs();
                    java.net.HttpURLConnection c = (java.net.HttpURLConnection)
                            new java.net.URL(a1).openConnection();
                    c.setConnectTimeout(10000);
                    c.setReadTimeout(30000);
                    c.connect();
                    long total = c.getContentLength();
                    java.io.InputStream in = c.getInputStream();
                    java.io.FileOutputStream fo =
                            new java.io.FileOutputStream(out);
                    byte[] buf = new byte[8192];
                    long done = 0;
                    long lastUp = 0;
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        fo.write(buf, 0, n);
                        done += n;
                        if (!a3.isEmpty() && total > 0
                                && System.currentTimeMillis() - lastUp > 800) {
                            lastUp = System.currentTimeMillis();
                            setVarManual(a3, (done * 100 / total) + "%");
                        }
                    }
                    fo.close();
                    in.close();
                    if (!a3.isEmpty()) {
                        setVarManual(a3, "完成");
                    }
                    msg = "下载完成 → " + out.getName() + "（" + done / 1024 + "KB）";
                } catch (Exception e2) {
                    if (!a3.isEmpty()) {
                        setVarManual(a3, "失败");
                    }
                    msg = "下载失败：" + e2.getMessage();
                }
                final String fMsg = msg;
                handler.postDelayed(() -> {
                    toast(fMsg);
                    onDone.run();
                }, 50);
            }).start();
            return;
        }
        handler.postDelayed(onDone, 30);
    }

    /** v2.35.12 发通知全功能实现（发送/更新/移除/清除/定时/按钮/点击动作）。 */
    private void sendNotify(Action action, String a1, String a2, String a3,
                            int op, Runnable onDone) {
        android.app.NotificationManager nm = (android.app.NotificationManager)
                appContext.getSystemService(Context.NOTIFICATION_SERVICE);
        int nid = Math.max(0, action.getNodeIndex());
        // 0=发送 1=更新(ID) 2=移除(ID) 3=清除全部 4=定时提醒 5=禁其他应用通知
        // 6=监听其他通知开关 7=通知历史（v2.35.13）
        if (op == 6) {
            boolean on = !a1.contains("关") && !a1.contains("0");
            notifMonitorOn = on;
            boolean granted = isNotifListenerGranted();
            if (on && !granted) {
                toast("请先在系统「通知使用权」中授权本应用，已打开设置");
                try {
                    appContext.startActivity(new android.content.Intent(
                            android.provider.Settings
                                    .ACTION_NOTIFICATION_LISTENER_SETTINGS)
                            .addFlags(android.content.Intent
                                    .FLAG_ACTIVITY_NEW_TASK));
                } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "ScriptEngine Exception: " + ignored);
        }
            } else {
                toast(on ? "通知监听已开启：收到的通知写入变量"
                                + " 通知_来源/通知_标题/通知_内容"
                        : "通知监听已关闭");
            }
            handler.postDelayed(onDone, 80);
            return;
        }
        if (op == 7) {
            int n;
            try {
                n = Integer.parseInt(a1.trim());
            } catch (Exception e) {
                n = 10;
            }
            n = Math.max(1, Math.min(50, n));
            String out = notifHistoryText(n);
            setVar(a2.isEmpty() ? "通知历史" : a2, out);
            toast("已取最近 " + n + " 条通知历史"
                    + (out.isEmpty() ? "（暂无记录）" : ""));
            handler.postDelayed(onDone, 80);
            return;
        }
        if (op == 8) {
            int n;
            try {
                n = Integer.parseInt(a1.trim());
            } catch (Exception e) {
                n = 0;
            }
            String out = TriggerNotifListener.activeNotifsText(n);
            setVar(a2.isEmpty() ? "当前通知" : a2, out);
            toast(out.isEmpty()
                    ? "读取失败：请先用「监听其他通知(开关)」授予通知使用权"
                    : "已读取通知栏 " + out.split("\n").length + " 条通知");
            handler.postDelayed(onDone, 80);
            return;
        }
        if (op == 3) {
            nm.cancelAll();
            toast("已清除本应用全部通知");
            handler.postDelayed(onDone, 80);
            return;
        }
        if (op == 2) {
            if (nid > 0) {
                nm.cancel(nid);
                toast("已移除通知 #" + nid);
            } else {
                nm.cancelAll();
                toast("已清除本应用全部通知");
            }
            handler.postDelayed(onDone, 80);
            return;
        }
        if (op == 5) {
            final String pkg = a1;
            new Thread(() -> {
                int rc = sysCmd("cmd appops set " + pkg
                        + " POST_NOTIFICATION ignore");
                handler.postDelayed(() -> {
                    toast(rc == 0 ? "已禁用「" + pkg + "」通知（新通知不再显示）"
                            : "失败：需要 Shizuku 或 root");
                    onDone.run();
                }, 50);
            }).start();
            return;
        }
        final Runnable doSend = () -> {
            try {
                int pri = Math.max(0, Math.min(3, action.getTargetIndex()));
                String chId = "zdjl_script"
                        + (pri == 1 ? "_high" : pri == 2 ? "_silent"
                        : pri == 3 ? "_vibe" : "");
                if (android.os.Build.VERSION.SDK_INT >= 26) {
                    android.app.NotificationChannel ch =
                            new android.app.NotificationChannel(chId,
                            "脚本通知·" + Action.NOTIFY_PRI[pri],
                            pri == 2
                                    ? android.app.NotificationManager.IMPORTANCE_LOW
                                    : pri == 1 || pri == 3
                                    ? android.app.NotificationManager.IMPORTANCE_HIGH
                                    : android.app.NotificationManager.IMPORTANCE_DEFAULT);
                    if (pri == 3) { // v2.35.13 重要+震动档
                        ch.enableVibration(true);
                        ch.setVibrationPattern(new long[]{0, 300, 200, 300});
                    }
                    nm.createNotificationChannel(ch);
                }
                android.app.Notification.Builder nb =
                        android.os.Build.VERSION.SDK_INT >= 26
                                ? new android.app.Notification.Builder(appContext, chId)
                                : new android.app.Notification.Builder(appContext);
                nb.setSmallIcon(android.R.drawable.ic_dialog_info)
                        .setContentTitle(a2.isEmpty() ? "脚本通知" : a2)
                        .setContentText(a1)
                        .setAutoCancel(true);
                // v2.35.13 多行内容用收件箱样式折叠展示，单行用大文本
                String[] lines = a1.split("\n");
                int nonEmpty = 0;
                for (String ln : lines) {
                    if (!ln.trim().isEmpty()) {
                        nonEmpty++;
                    }
                }
                if (nonEmpty >= 2) {
                    android.app.Notification.InboxStyle ib =
                            new android.app.Notification.InboxStyle();
                    for (String ln : lines) {
                        if (!ln.trim().isEmpty()) {
                            ib.addLine(ln);
                        }
                    }
                    ib.setBigContentTitle(
                            a2.isEmpty() ? "脚本通知" : a2);
                    nb.setStyle(ib);
                } else {
                    nb.setStyle(new android.app.Notification.BigTextStyle()
                            .bigText(a1));
                }
                // 点击动作：包名=打开应用，http(s)=打开网页，脚本:名称=执行脚本
                if (!a3.isEmpty()) {
                    android.content.Intent ci;
                    if (a3.startsWith("脚本:")) {
                        ci = new android.content.Intent(appContext,
                                FloatingService.class);
                        ci.setAction("com.zdjl.auto.action.RUN_SCRIPT");
                        ci.putExtra("script_name",
                                a3.substring(3).trim());
                    } else if (a3.startsWith("http")) {
                        ci = new android.content.Intent(
                                android.content.Intent.ACTION_VIEW,
                                android.net.Uri.parse(a3));
                    } else {
                        ci = appContext.getPackageManager()
                                .getLaunchIntentForPackage(a3);
                    }
                    if (ci != null) {
                        ci.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
                        nb.setContentIntent(android.app.PendingIntent.getActivity(
                                appContext, nid == 0 ? 1001 : nid, ci,
                                android.app.PendingIntent.FLAG_IMMUTABLE
                                        | android.app.PendingIntent.FLAG_UPDATE_CURRENT));
                    }
                }
                // 通知按钮：text3 格式 标签=值，分隔符支持 | 、 , ，（最多 3 个，写入变量「通知按钮」）
                if (action.getText3() != null
                        && !action.getText3().trim().isEmpty()) {
                    String[] btns = action.getText3().split("[|｜,，]");
                    int added = 0;
                    for (String b : btns) {
                        if (added >= 3) {
                            break;
                        }
                        int eq = b.indexOf('=');
                        if (eq <= 0) {
                            continue;
                        }
                        String label = b.substring(0, eq).trim();
                        String val = b.substring(eq + 1).trim();
                        // v2.35.13 按钮值支持变量：值恰为已有变量名时取其当前值
                        if (vars.containsKey(val)) {
                            val = String.valueOf(vars.get(val));
                        }
                        android.content.Intent bi = new android.content.Intent(
                                "com.zdjl.auto.NOTIFY_BTN");
                        bi.setPackage(appContext.getPackageName());
                        bi.putExtra("value", val);
                        android.app.PendingIntent pi =
                                android.app.PendingIntent.getBroadcast(appContext,
                                        2000 + added, bi,
                                        android.app.PendingIntent.FLAG_IMMUTABLE
                                                | android.app.PendingIntent.FLAG_UPDATE_CURRENT);
                        nb.addAction(new android.app.Notification.Action.Builder(
                                android.graphics.drawable.Icon.createWithResource(
                                        appContext, android.R.drawable.ic_menu_send),
                                label, pi).build());
                        added++;
                    }
                }
                nm.notify(nid == 0
                        ? (int) (System.currentTimeMillis() & 0x7fffffff) : nid,
                        nb.build());
                toast(nid > 0 ? "通知已更新 #" + nid : "通知已发送");
            } catch (Exception e) {
                toastLong("发通知失败（可能未授予通知权限）：" + e.getMessage());
            }
            handler.postDelayed(onDone, 80);
        };
        if (op == 4) {
            // G7: UI（FloatingService「定时秒数」输入框）保存的就是秒数，
            // 原引擎按毫秒 /1000 读——用户填 60 会被算成 0 取整后只剩 1 秒。
            // 单位统一为秒（与 Action.SYS_MODE_RINGER 的"定时提醒(秒)"
            // 及三处 UI 提示文案一致）。
            long sec = Math.max(1, action.getDuration());
            final long fSec = sec;
            toast("将在 " + fSec + " 秒后发送通知");
            handler.postDelayed(doSend, fSec * 1000);
        } else {
            doSend.run();
        }
    }

    /**
     * G9: renameTo 无法跨文件系统分区（/data → /sdcard 等），
     * 失败时降级为"复制 + 删除"，让「移动」节点在跨分区场景也能成功。
     * 重命名（case 2）复用同一入口，降级行为与用户预期的重命名一致。
     */
    private boolean renameOrCopy(java.io.File src, java.io.File dst) {
        if (src.renameTo(dst)) {
            return true;
        }
        if (copyFile(src, dst)) {
            return deleteRecursive(src);
        }
        return false;
    }

    /** 递归复制文件/目录。 */
    private boolean copyFile(java.io.File src, java.io.File dst) {
        if (src.isDirectory()) {
            dst.mkdirs();
            java.io.File[] fs = src.listFiles();
            boolean ok = true;
            if (fs != null) {
                for (java.io.File f : fs) {
                    ok &= copyFile(f, new java.io.File(dst, f.getName()));
                }
            }
            return ok;
        }
        try (java.io.FileInputStream in = new java.io.FileInputStream(src);
             java.io.FileOutputStream out = new java.io.FileOutputStream(dst)) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** 递归删除文件/目录。 */
    private boolean deleteRecursive(java.io.File f) {
        if (f.isDirectory()) {
            java.io.File[] fs = f.listFiles();
            if (fs != null) {
                for (java.io.File c : fs) {
                    deleteRecursive(c);
                }
            }
        }
        return f.delete();
    }

    /** 递归打包文件/目录到 zip。 */
    private void zipAdd(java.util.zip.ZipOutputStream zos,
                        java.io.File f, String entry) throws Exception {
        if (f.isDirectory()) {
            java.io.File[] fs = f.listFiles();
            if (fs != null) {
                for (java.io.File c : fs) {
                    zipAdd(zos, c, entry + "/" + c.getName());
                }
            }
            return;
        }
        zos.putNextEntry(new java.util.zip.ZipEntry(entry));
        try (java.io.FileInputStream in = new java.io.FileInputStream(f)) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                zos.write(buf, 0, n);
            }
        }
        zos.closeEntry();
    }

    /** v2.35.8 系统控制：shell 通道（Shizuku→su 自动）执行命令，返回退出码。 */
    private int sysCmd(String cmd) {
        // S-A3 shell 审计：sysCmd 是全应用最高危能力（pm/am/reboot...），
        // 每次调用全文留痕，用户可在「我的 → 调用日志」看到脚本用 shell 干了什么
        com.zdjl.auto.util.TriggerLog.log(appContext, "SHELL",
                currentScriptNameSafe(), cmd);
        int[] code = {-1};
        runCmdSync(cmd, 2, 8000, code);
        if (code[0] == 0) {
            return 0;
        }
        code[0] = -1;
        runCmdSync(cmd, 1, 8000, code);
        return code[0];
    }

    /** 审计用：当前脚本名（无任务时标 unknown）。 */
    private String currentScriptNameSafe() {
        Script s = script;
        return s == null ? "(unknown)" : s.getName();
    }

    /**
     * S-A5：网络节点 URL scheme 白名单（仅 http/https）。
     * {@code new URL("file://...").openConnection()} 会强转失败抛异常
     * （HttpURLConnection 强转处），但 jar:ftp 等可绕出非预期行为；
     * 显式校验让报错更明确，也防后续实现变化引入 SSRF 类读文件路径。
     */
    private static boolean safeHttpUrl(String url) {
        if (url == null) {
            return false;
        }
        String u = url.trim().toLowerCase();
        return u.startsWith("http://") || u.startsWith("https://");
    }

    /** v2.35.8 系统控制节点组统一执行器。 */
    private void executeSysCtrl(Action action, Runnable onDone) {
        final Action.ActionType t = action.getType();
        final int op = action.getOp();
        final String arg = interpolate(action.getText() == null
                ? "" : action.getText()).trim();

        // ---- 免 root：手电筒 / 铃声 / 电量 / 应用列表 直接走系统 API ----
        if (t == Action.ActionType.FLASHLIGHT) {
            try {
                android.hardware.camera2.CameraManager cm =
                        (android.hardware.camera2.CameraManager) appContext
                                .getSystemService(Context.CAMERA_SERVICE);
                String id = cm.getCameraIdList()[0];
                cm.setTorchMode(id, op == 0);
                toast("手电筒已" + (op == 0 ? "开启" : "关闭"));
            } catch (Exception e) {
                toastLong("手电筒切换失败：" + e.getMessage());
            }
            handler.postDelayed(onDone, 100);
            return;
        }
        if (t == Action.ActionType.RINGER_MODE) {
            android.media.AudioManager am = (android.media.AudioManager)
                    appContext.getSystemService(Context.AUDIO_SERVICE);
            int m = op == 0 ? android.media.AudioManager.RINGER_MODE_NORMAL
                    : op == 1 ? android.media.AudioManager.RINGER_MODE_VIBRATE
                    : android.media.AudioManager.RINGER_MODE_SILENT;
            am.setRingerMode(m);
            toast("铃声模式 → " + Action.SYS_MODE_RINGER[op]);
            handler.postDelayed(onDone, 100);
            return;
        }
        if (t == Action.ActionType.BATTERY_INFO) {
            String pfx = arg.isEmpty() ? "电池" : arg;
            android.content.Intent bt = appContext.registerReceiver(null,
                    new android.content.IntentFilter(
                            android.content.Intent.ACTION_BATTERY_CHANGED));
            int level = bt == null ? -1 : bt.getIntExtra("level", -1);
            int scale = bt == null ? 0 : bt.getIntExtra("scale", 100);
            int status = bt == null ? 0 : bt.getIntExtra("status", 0);
            int temp = bt == null ? 0 : bt.getIntExtra("temperature", 0);
            android.os.PowerManager pm = (android.os.PowerManager)
                    appContext.getSystemService(Context.POWER_SERVICE);
            setVarManual(pfx + "_电量",
                    level >= 0 ? String.valueOf(level * 100 / scale) : "");
            setVarManual(pfx + "_充电中",
                    status == 2 || status == 5 ? "是" : "否");
            setVarManual(pfx + "_温度", temp > 0
                    ? String.valueOf(temp / 10.0) : "");
            setVarManual(pfx + "_亮屏",
                    pm != null && pm.isInteractive() ? "是" : "否");
            toast("电量信息 → " + pfx + "_电量=" + vars.get(pfx + "_电量")
                    // G8: setVarManual 可能因变量表未就绪而没写入，
                    // 常量在前避免 NPE
                    + "%" + ("是".equals(vars.get(pfx + "_充电中"))
                    ? "（充电中）" : ""));
            handler.postDelayed(onDone, 100);
            return;
        }
        if (t == Action.ActionType.APP_LIST) {
            android.content.pm.PackageManager pm2 =
                    appContext.getPackageManager();
            java.util.List<android.content.pm.ApplicationInfo> apps =
                    pm2.getInstalledApplications(0);
            java.util.List<String> out = new java.util.ArrayList<>();
            for (android.content.pm.ApplicationInfo ai : apps) {
                boolean user = (ai.flags
                        & android.content.pm.ApplicationInfo.FLAG_SYSTEM) == 0;
                if (op == 1 && !user) {
                    continue;
                }
                out.add(pm2.getApplicationLabel(ai) + ":" + ai.packageName);
            }
            java.util.Collections.sort(out);
            String target = interpolate(action.getText2() == null
                    ? "" : action.getText2()).trim();
            if (target.isEmpty()) {
                toastLong("应用列表：请填写结果变量名");
            } else {
                setVarManual(target, String.join(",", out));
                toast("应用列表 → " + target + "（共 " + out.size() + " 个）");
            }
            handler.postDelayed(onDone, 100);
            return;
        }

        // ---- 需要 shell 通道（Shizuku→su）的类型 ----
        String cmd;
        switch (t) {
            case SCREEN_BRIGHT:
                cmd = op == 1
                        ? "settings put system screen_brightness_mode 1"
                        : "settings put system screen_brightness_mode 0"
                        + " && settings put system screen_brightness "
                        + Math.max(1, Math.min(255, parseIntSafe(arg, 128)));
                break;
            case SCREEN_POWER:
                cmd = "input keyevent " + (op == 0 ? 26 : 224);
                break;
            case AUTO_ROTATE:
                cmd = "settings put system accelerometer_rotation "
                        + (op == 0 ? 1 : 0);
                break;
            case MEDIA_CTRL: {
                int[] keys = {85, 127, 126, 88, 87};
                cmd = "input keyevent " + keys[op >= 0 && op < keys.length
                        ? op : 0];
                break;
            }
            case DND_MODE:
                cmd = "settings put global zen_mode "
                        + (op == 0 ? 0 : op == 1 ? 2 : 3);
                break;
            case WIFI_SWITCH:
                cmd = "svc wifi " + (op == 0 ? "enable" : "disable");
                break;
            case DATA_SWITCH:
                cmd = "svc data " + (op == 0 ? "enable" : "disable");
                break;
            case AIRPLANE_MODE:
                cmd = "settings put global airplane_mode_on "
                        + (op == 0 ? 1 : 0)
                        + " && am broadcast -a android.intent.action.AIRPLANE_MODE"
                        + " --ez state " + (op == 0 ? "true" : "false");
                break;
            case SYS_KEY: {
                int[] keys = {4, 3, 187};
                if (op == 3) {
                    cmd = "cmd statusbar expand-notifications";
                } else if (op == 4) {
                    cmd = "input keyevent 26";
                } else if (op == 5) {
                    cmd = "input keyevent 24";
                } else if (op == 6) {
                    cmd = "input keyevent 25";
                } else {
                    cmd = "input keyevent " + keys[op >= 0 && op < keys.length
                            ? op : 0];
                }
                break;
            }
            case REBOOT_DEVICE:
                cmd = op == 0 ? "reboot" : "reboot bootloader";
                break;
            case CLEAR_APP_DATA:
                // v2.35.84 arg 来自 {{变量}}，先按包名白名单校验，
                // 否则 "com.x; reboot" 会原样进 sh
                if (!safePkg(arg)) {
                    toastLong("包名不合法，已拒绝执行：" + arg);
                    markFailed(action, "包名不合法，已拒绝执行：" + arg); // G11b
                    handler.postDelayed(onDone, 30);
                    return;
                }
                cmd = "pm clear " + arg;
                break;
            case APP_INSTALL:
                if (!safePkg(arg)) {
                    toastLong("包名/apk 路径不合法，已拒绝执行：" + arg);
                    markFailed(action, "包名/apk 路径不合法，已拒绝执行：" + arg); // G11b
                    handler.postDelayed(onDone, 30);
                    return;
                }
                cmd = op == 1 ? "pm uninstall " + arg
                        : "pm install -r " + shellQuote(arg);
                break;
            case FORCE_STOP:
                if (!safePkg(arg)) {
                    toastLong("包名不合法，已拒绝执行：" + arg);
                    markFailed(action, "包名不合法，已拒绝执行：" + arg); // G11b
                    handler.postDelayed(onDone, 30);
                    return;
                }
                cmd = "am force-stop " + arg;
                break;
            default:
                handler.postDelayed(onDone, 30);
                return;
        }
        final String fCmd = cmd;
        new Thread(() -> {
            int rc = sysCmd(fCmd);
            handler.postDelayed(() -> {
                if (rc == 0) {
                    toast(t.getLabel() + " 完成");
                    onDone.run();
                } else {
                    // G11b: 失败必须让「动作运行失败后」钩子走得到，
                    // 否则用户配置的失败分支对 shell 类节点永远不生效
                    markFailed(action, t.getLabel() + " 失败（需要 Shizuku 运行并授权，或设备已 root）");
                    toastLong(t.getLabel() + " 失败（需要 Shizuku 运行并授权，"
                            + "或设备已 root）");
                    onDone.run();
                }
            }, 50);
        }).start();
    }

    /** 简易整数解析，失败返回默认值。 */
    private static int parseIntSafe(String s, int def) {
        try {
            return Integer.parseInt(s.trim());
        } catch (Exception e) {
            return def;
        }
    }

    // ---------------------------------------------- v2.35.84 shell 安全辅助

    /**
     * shell 参数安全化：用单引号整体包裹，并把内部的单引号写成
     * {@code '\''}。sh 在单引号内不做任何解释，因此 {@code ; && | $(...) `
     * 等元字符全部退化为字面量，命令注入被阻断。
     *
     * <p>此前用的是 {@code "...\" 转义"} 双引号写法：双引号内 sh 仍会解释
     * {@code $}、反引号与反斜杠，形如 {@code $(reboot)} 的输入会被执行。
     */
    private static String shellQuote(String s) {
        if (s == null || s.isEmpty()) {
            return "''";
        }
        return "'" + s.replace("'", "'\\''") + "'";
    }

    /** Android 包名字符集白名单（字母数字、下划线、点、连字符、冒号）。 */
    private static final java.util.regex.Pattern PKG_RE =
            java.util.regex.Pattern.compile("^[A-Za-z0-9_.:-]{1,256}$");

    /** 主机名 / IP 白名单，用于 ping 等把外部串拼进命令的场景。 */
    private static final java.util.regex.Pattern HOST_RE =
            java.util.regex.Pattern.compile("^[A-Za-z0-9._:-]{1,253}$");

    /** 校验是否为合法包名（先 trim 再匹配，同时拒绝包含空白的串）。 */
    private static boolean safePkg(String s) {
        return s != null && PKG_RE.matcher(s.trim()).matches();
    }

    private boolean shellTapSync(int x, int y, long holdMs) {
        String cmd = holdMs > 0
                ? "input swipe " + x + " " + y + " " + x + " " + y
                        + " " + holdMs
                : "input tap " + x + " " + y;
        int[] code = {-1};
        // v2.37.148：不再自动 Shizuku → su 兜底，严格使用「超级用户」选择的模式
        int superMode = com.zdjl.auto.shizuku.SuperUserMode.getMode(appContext);
        if (superMode == com.zdjl.auto.shizuku.SuperUserMode.MODE_SHIZUKU) {
            runCmdSync(cmd, 2, 8000, code);
            return code[0] == 0;
        }
        if (superMode == com.zdjl.auto.shizuku.SuperUserMode.MODE_ROOT) {
            runCmdSync(cmd, 1, 8000, code);
            return code[0] == 0;
        }
        return false;
    }

    /** 长按 duration：text 支持 {{变量}} 表达式，优先于 duration 字段。 */
    private long resolveLongClickDur(Action action) {
        long dur = action.getDuration();
        String expr = action.getText();
        if (expr != null && expr.contains("{{")) {
            try {
                dur = Long.parseLong(interpolate(expr).trim());
            } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "ScriptEngine Exception: " + ignored);
        }
        }
        return Math.max(dur, 60);
    }

    // ------------------------------------------------------------ 动作执行器注册表（架构 #2）
    // 查表分发：新动作类型只需 register 一行，不再往巨型 switch 里加分支。
    // 本轮已收编全部"委托型"case（约 40 个类型）；内联型（SET_VAR/TOAST/
    // SCREENSHOT_SAVE 等）仍在 doDispatch 的 switch 中，后续逐个抽方法迁入。

    /** 单个动作类型的执行器。 */
    private interface ActionHandler {
        void run(Action action, Runnable onDone);
    }

    private final java.util.Map<Action.ActionType, ActionHandler> actionHandlers
            = buildActionHandlers();

    private java.util.Map<Action.ActionType, ActionHandler> buildActionHandlers() {
        java.util.Map<Action.ActionType, ActionHandler> m =
                new java.util.EnumMap<>(Action.ActionType.class);
        m.put(Action.ActionType.SHELL_CLICK, (a, d) -> executeShellTap(a, d));
        m.put(Action.ActionType.CLICK, (a, d) -> executeCoordTap(a, false, d));
        m.put(Action.ActionType.LONG_CLICK, (a, d) -> executeCoordTap(a, true, d));
        m.put(Action.ActionType.INPUT, this::executeInput);
        m.put(Action.ActionType.LAUNCH_APP, this::hLaunchApp);
        Action.ActionType[] sysCtrl = {
                Action.ActionType.SCREEN_BRIGHT, Action.ActionType.SCREEN_POWER,
                Action.ActionType.AUTO_ROTATE, Action.ActionType.FLASHLIGHT,
                Action.ActionType.MEDIA_CTRL, Action.ActionType.DND_MODE,
                Action.ActionType.RINGER_MODE, Action.ActionType.WIFI_SWITCH,
                Action.ActionType.DATA_SWITCH, Action.ActionType.AIRPLANE_MODE,
                Action.ActionType.SYS_KEY, Action.ActionType.REBOOT_DEVICE,
                Action.ActionType.CLEAR_APP_DATA, Action.ActionType.APP_INSTALL,
                Action.ActionType.FORCE_STOP, Action.ActionType.BATTERY_INFO,
                Action.ActionType.APP_LIST};
        for (Action.ActionType t : sysCtrl) {
            m.put(t, this::executeSysCtrl);
        }
        Action.ActionType[] fileIntr = {
                Action.ActionType.FILE_MGR, Action.ActionType.LIST_DIR,
                Action.ActionType.FILE_LINES, Action.ActionType.FILE_ZIP,
                Action.ActionType.ASK_CHOICE, Action.ActionType.ASK_INPUT,
                Action.ActionType.VIBRATE, Action.ActionType.TTS_SPEAK,
                Action.ActionType.NOTIFY_SEND, Action.ActionType.NET_DIAG,
                Action.ActionType.DOWNLOAD_FILE};
        for (Action.ActionType t : fileIntr) {
            m.put(t, this::executeFileInteract);
        }
        m.put(Action.ActionType.EXCEL_OP, this::executeExcelOp);
        m.put(Action.ActionType.CLOSE_APP, this::hCloseApp);
        m.put(Action.ActionType.VAR_SNAPSHOT, this::hVarSnapshot);
        m.put(Action.ActionType.SHELL_CMD, this::executeShell);
        m.put(Action.ActionType.FIND_NODE, this::findNodeAndAct);
        m.put(Action.ActionType.FIND_IMAGE, this::findImageAndAct);
        m.put(Action.ActionType.FIND_COLOR, this::findColorAndAct);
        m.put(Action.ActionType.OCR_TEXT, this::executeOcr);
        m.put(Action.ActionType.OCR_FIND, this::ocrFindAndAct);
        m.put(Action.ActionType.IF, this::executeIf);
        m.put(Action.ActionType.LOOP_START, this::executeLoopStart);
        m.put(Action.ActionType.FOR_EACH, this::executeForEach);
        m.put(Action.ActionType.LOOP_END, this::executeLoopEnd);
        m.put(Action.ActionType.BREAK, (a, d) -> executeBreak(d));
        m.put(Action.ActionType.MULTI_CLICK, this::executeMultiClick);
        m.put(Action.ActionType.MULTI_TOUCH, this::executeMultiTouch);
        m.put(Action.ActionType.LIST_OP, this::hListDictOp);
        m.put(Action.ActionType.DICT_OP, this::hListDictOp);
        m.put(Action.ActionType.VOLUME, this::hVolume);
        m.put(Action.ActionType.HTTP, this::executeHttp);
        m.put(Action.ActionType.SWIPE, this::hSwipe);
        m.put(Action.ActionType.WAIT, this::hWait);
        m.put(Action.ActionType.BACK, this::hBack);
        m.put(Action.ActionType.HOME, this::hHome);
        m.put(Action.ActionType.SET_VAR, this::hSetVar);
        m.put(Action.ActionType.VAR_FROM_CLIPBOARD, this::hVarFromClipboard);
        m.put(Action.ActionType.VAR_TO_CLIPBOARD, this::hVarToClipboard);
        m.put(Action.ActionType.VAR_FROM_FILE, this::hVarFromFile);
        m.put(Action.ActionType.VAR_TO_FILE, this::hVarToFile);
        m.put(Action.ActionType.CALC, this::hCalc);
        m.put(Action.ActionType.SYS_INFO, this::hSysInfo);
        m.put(Action.ActionType.TIME_VAR, this::hTimeVar);
        m.put(Action.ActionType.RANDOM_VAR, this::hRandomVar);
        m.put(Action.ActionType.JSON_GET, this::hJsonGet);
        m.put(Action.ActionType.REGEX_GET, this::hRegexGet);
        m.put(Action.ActionType.STR_OP, this::hStrOp);
        m.put(Action.ActionType.JUMP, this::hJump);
        m.put(Action.ActionType.STOP_SCRIPT, this::hStopScript);
        m.put(Action.ActionType.WAIT_COND, this::hWaitCond);
        m.put(Action.ActionType.RANDOM_CLICK, this::hRandomClick);
        m.put(Action.ActionType.RANDOM_WAIT, this::hRandomWait);
        m.put(Action.ActionType.TOAST, this::hToast);
        m.put(Action.ActionType.NOTIFY_READ, this::hNotifyRead);
        m.put(Action.ActionType.SCREENSHOT_SAVE, this::hScreenshotSave);
        m.put(Action.ActionType.GESTURE_PATH, this::hGesturePath);
        return m;
    }

    private void hLaunchApp(Action action, Runnable onDone) {
        // v2.25.8 合并启停：op 0=启动 1=关闭；targetIndex 1=走 Shizuku
        if (action.getOp() == 1) {
            closeApp(interpolate(action.getText()),
                    action.getTargetIndex() == 1);
        } else {
            launchApp(interpolate(action.getText()),
                    action.getTargetIndex() == 1);
        }
        handler.postDelayed(onDone, 1200);
    }

    private void hCloseApp(Action action, Runnable onDone) {
        // v2.25.8 兼容旧脚本：等价于应用启停=关闭·常规
        closeApp(interpolate(action.getText()), false);
        handler.postDelayed(onDone, 1200);
    }

    private void hVarSnapshot(Action action, Runnable onDone) {
        // v2.24.92 变量快照：op 0=导出 1=恢复
        exportOrRestoreVars(action);
        handler.postDelayed(onDone, 100);
    }

    private void hListDictOp(Action action, Runnable onDone) {
        executeListOp(action);
        handler.post(onDone);
    }

    private void hVolume(Action action, Runnable onDone) {
        executeVolume(action);
        handler.postDelayed(onDone, 150);
    }

    private void doDispatch(Action action, Runnable onDone) {
        // 架构 #2：全部动作类型已注册表化；未识别类型静默跳过（原 COMMENT/default）
        ActionHandler ah = actionHandlers.get(action.getType());
        if (ah != null) {
            ah.run(action, onDone);
            return;
        }
        handler.post(onDone);
    }

    private void hSwipe(Action action, Runnable onDone) {
        {
        ZdjlAccessibilityService service = ZdjlAccessibilityService.get();
                // v2.32.3 物理→手势坐标换算（显示缩放设备）
                int[] apS1 = service.adaptPoint(action.getX1(),
                        action.getY1());
                int[] apS2 = service.adaptPoint(action.getX2(),
                        action.getY2());
                RunFeedback.showGestureSwipe(appContext,
                        apS1[0], apS1[1], apS2[0], apS2[1]);
                service.swipe(apS1[0], apS1[1],
                        apS2[0], apS2[1], action.getDuration(),
                        ok -> {
                    if (!ok) markFailed(action, "手势执行失败");
                    advanceOnce(onDone);
                });
                postDoneFallback(onDone, action.getDuration() + 800);
                return;
            }}

    private void hWait(Action action, Runnable onDone) {
        {
                // v2.15.2 随机延迟：x1>0 且 duration>=x1 时在 [x1, duration] 随机取值
                long delay = Math.max(0, action.getDuration());
                int min = action.getX1();
                if (min > 0 && action.getDuration() >= min) {
                    delay = min + (long) (Math.random()
                            * (action.getDuration() - min + 1));
                }
                final long waitMs = delay;
                handler.postDelayed(onDone, waitMs);
                return;
            }}

    private void hBack(Action action, Runnable onDone) {
        ZdjlAccessibilityService service = ZdjlAccessibilityService.get();
                service.pressBack();
                handler.postDelayed(onDone, 400);
                return;}

    private void hHome(Action action, Runnable onDone) {
        ZdjlAccessibilityService service = ZdjlAccessibilityService.get();
                service.pressHome();
                handler.postDelayed(onDone, 400);
                return;}

    private void hSetVar(Action action, Runnable onDone) {
        {
                // v2.35.0 快捷运算：op 0=赋值 1=自增 2=自减 3=追加
                String name = action.getText() == null ? "" : action.getText().trim();
                if (!name.isEmpty()) {
                    String rawVal = action.getText2() == null
                            ? "" : action.getText2();
                    int mode = action.getOp();
                    String oldLog = vars.get(name);
                    if (mode == 1 || mode == 2) {
                        double cur = 0;
                        try {
                            cur = Double.parseDouble(
                                    vars.get(name) == null ? "0" : vars.get(name));
                        } catch (NumberFormatException ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "ScriptEngine NumberFormatException: " + ignored);
        }
                        double d = 0;
                        try {
                            d = Double.parseDouble(interpolate(rawVal).trim());
                        } catch (NumberFormatException ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "ScriptEngine NumberFormatException: " + ignored);
        }
                        double r = mode == 1 ? cur + d : cur - d;
                        vars.put(name, r == Math.floor(r)
                                && Math.abs(r) < 1e15
                                ? String.valueOf((long) r) : String.valueOf(r));
                    } else if (mode == 3) {
                        String old = vars.get(name) == null ? "" : vars.get(name);
                        vars.put(name, old + interpolate(rawVal));
                    } else if (mode == 4) {
                        // v2.35.2 类型判断：text=被检测变量名，text2=结果变量
                        String v = vars.get(name);
                        String res;
                        if (v == null || v.isEmpty()) {
                            res = "空";
                        } else {
                            try {
                                Double.parseDouble(v.trim());
                                res = "数字";
                            } catch (NumberFormatException e) {
                                res = "文本";
                            }
                        }
                        String out = interpolate(rawVal).trim();
                        if (!out.isEmpty()) {
                            vars.put(out, res);
                        }
                        toast("类型判断 → " + name + " 是「" + res + "」"
                                + (out.isEmpty() ? "" : "，已存入 " + out));
                    } else if (mode == 5) {
                        // v2.35.2 随机数：text2=下限,上限[,小数位]
                        String[] ps = interpolate(rawVal).split("[,，]");
                        try {
                            double lo = Double.parseDouble(ps[0].trim());
                            double hi = ps.length > 1
                                    ? Double.parseDouble(ps[1].trim()) : lo;
                            if (hi < lo) {
                                double t2 = lo; lo = hi; hi = t2;
                            }
                            int digits = ps.length > 2
                                    ? Math.max(0, Math.min(6,
                                        (int) Double.parseDouble(ps[2].trim()))) : 0;
                            double r = lo + Math.random() * (hi - lo);
                            if (digits == 0) {
                                long ri = Math.round(lo + Math.random()
                                        * Math.floor(hi - lo + 1));
                                ri = Math.min(ri, Math.round(hi));
                                vars.put(name, String.valueOf(ri));
                            } else {
                                double m = Math.pow(10, digits);
                                vars.put(name, String.valueOf(
                                        Math.round(r * m) / m));
                            }
                            toast("随机数 → " + name + " = " + vars.get(name));
                        } catch (NumberFormatException e) {
                            toastLong("随机数：值请填 下限,上限[,小数位]");
                        }
                    } else if (mode == 6) {
                        // v2.35.3 临时赋值：仅本次运行有效，结束自动清除且不落盘
                        vars.put(name, interpolate(rawVal));
                        ephemeralVars.add(name);
                        toast("临时变量 → " + name + " = "
                                + brief(vars.get(name)) + "（仅本次运行）");
                    } else {
                        vars.put(name, interpolate(rawVal));
                    }
                    logVarChange(name, oldLog, vars.get(name));
                }
                handler.postDelayed(onDone, 50);
                return;
            }}

    private void hVarFromClipboard(Action action, Runnable onDone) {
        {
                String name = action.getText() == null ? "" : action.getText().trim();
                if (!name.isEmpty()) {
                    vars.put(name, resolveVar("剪贴板"));
                }
                handler.postDelayed(onDone, 100);
                return;
            }}

    private void hVarToClipboard(Action action, Runnable onDone) {
        {
                String name = action.getText() == null ? "" : action.getText().trim();
                String value = name.isEmpty() ? "" : vars.get(name);
                if (value == null) {
                    value = "";
                }
                try {
                    ClipboardManager cm = (ClipboardManager) appContext
                            .getSystemService(Context.CLIPBOARD_SERVICE);
                    if (cm != null) {
                        cm.setPrimaryClip(ClipData.newPlainText("zdjl", value));
                    }
                } catch (Exception e) {
                    e.printStackTrace();
                }
                handler.postDelayed(onDone, 100);
                return;
            }}

    private void hVarFromFile(Action action, Runnable onDone) {
        {
                String name = action.getText() == null ? "" : action.getText().trim();
                if (!name.isEmpty()) {
                    vars.put(name, readVarFile(action.getText2()));
                }
                handler.postDelayed(onDone, 100);
                return;
            }}

    private void hVarToFile(Action action, Runnable onDone) {
        {
                String name = action.getText() == null ? "" : action.getText().trim();
                if (!name.isEmpty()) {
                    String value = vars.get(name);
                    writeVarFile(action.getText2(), value == null ? "" : value);
                }
                handler.postDelayed(onDone, 100);
                return;
            }}

    private void hCalc(Action action, Runnable onDone) {
        {
                // 公式计算：text 存结果变量名，text2 存公式（{{变量}} 先插值再求值）
                String target = action.getText() == null ? "" : action.getText().trim();
                if (!target.isEmpty()) {
                    String expr = interpolate(
                            action.getText2() == null ? "" : action.getText2());
                    vars.put(target, com.zdjl.auto.util.FormulaEval.eval(expr));
                }
                handler.postDelayed(onDone, 50);
                return;
            }}

    private void hSysInfo(Action action, Runnable onDone) {
        {
                // v2.24.92 系统信息：text2=类型，结果存 text 变量
                String target = action.getText() == null ? "" : action.getText().trim();
                if (!target.isEmpty()) {
                    vars.put(target, collectSysInfo(
                            action.getText2() == null ? "" : action.getText2().trim()));
                }
                handler.postDelayed(onDone, 50);
                return;
            }}

    private void hTimeVar(Action action, Runnable onDone) {
        {
                // v2.24.92 时间：text2=格式（timestamp/week/SimpleDateFormat）
                String target = action.getText() == null ? "" : action.getText().trim();
                if (!target.isEmpty()) {
                    vars.put(target, formatNow(
                            action.getText2() == null ? "" : action.getText2().trim()));
                }
                handler.postDelayed(onDone, 50);
                return;
            }}

    private void hRandomVar(Action action, Runnable onDone) {
        {
                // v2.24.92 随机值：op 0=数字区间 1=字符串 2=列表随机
                String target = action.getText() == null ? "" : action.getText().trim();
                if (!target.isEmpty()) {
                    vars.put(target, makeRandom(action));
                }
                handler.postDelayed(onDone, 50);
                return;
            }}

    private void hJsonGet(Action action, Runnable onDone) {
        {
                // v2.24.92 JSON 取值：text=变量名 text2=JSON text3=路径
                String target = action.getText() == null ? "" : action.getText().trim();
                if (!target.isEmpty()) {
                    vars.put(target, com.zdjl.auto.util.JsonPath.get(
                            interpolate(action.getText2() == null ? ""
                                    : action.getText2()),
                            action.getText3() == null ? ""
                                    : action.getText3().trim()));
                }
                handler.postDelayed(onDone, 50);
                return;
            }}

    private void hRegexGet(Action action, Runnable onDone) {
        {
                // v2.24.92 正则提取：text=源文本 text2=正则 text3=变量名列表
                String src = interpolate(action.getText() == null ? ""
                        : action.getText());
                String regex = action.getText2() == null ? ""
                        : action.getText2();
                String names = action.getText3() == null ? ""
                        : action.getText3().trim();
                try {
                    java.util.regex.Matcher m = java.util.regex.Pattern
                            .compile(regex).matcher(src);
                    if (m.find()) {
                        int groups = m.groupCount();
                        String[] targets = names.split("[,，]");
                        if (targets.length == 1 && !targets[0].trim().isEmpty()
                                && groups == 0) {
                            vars.put(targets[0].trim(), m.group(0));
                        } else {
                            for (int g = 0; g < targets.length && g < groups;
                                 g++) {
                                String name = targets[g].trim();
                                if (!name.isEmpty()) {
                                    vars.put(name, m.group(g + 1) == null
                                            ? "" : m.group(g + 1));
                                }
                            }
                        }
                    }
                } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "ScriptEngine Exception: " + ignored);  // 正则不合法：不打断脚本
        }
                handler.postDelayed(onDone, 50);
                return;
            }}

    private void hStrOp(Action action, Runnable onDone) {
        {
                // v2.24.92 文本处理：结果回写 text 变量
                String target = action.getText() == null ? "" : action.getText().trim();
                if (!target.isEmpty()) {
                    String src = action.getText2() == null
                            || action.getText2().trim().isEmpty()
                            ? (vars.get(target) == null ? "" : vars.get(target))
                            : interpolate(action.getText2());
                    vars.put(target,
                            com.zdjl.auto.util.StrOps.apply(action, src));
                }
                handler.postDelayed(onDone, 50);
                return;
            }}

    private void hJump(Action action, Runnable onDone) {
                // 无条件跳转（监听动作触发时改写主流程执行位置）
                if (action.getTargetIndex() > 0
                        && action.getTargetIndex() <= actions.size()) {
                    // v2.35.69 同步修复落点差一步（onDone 会 index++）
                    index = Math.max(-1, action.getTargetIndex() - 2);
                }
                handler.postDelayed(onDone, 50);
                return;}

    private void hStopScript(Action action, Runnable onDone) {
                toast("脚本已停止（「停止脚本」动作）");
                stopAll();
                return;}

    private void hWaitCond(Action action, Runnable onDone) {
                waitCondAttempt(action, onDone,
                        System.currentTimeMillis()
                                + (action.getDuration() > 0 ? action.getDuration() : 5000));
                return;}

    private void hRandomClick(Action action, Runnable onDone) {
        {
        ZdjlAccessibilityService service = ZdjlAccessibilityService.get();
                int x1 = action.getX1();
                int y1 = action.getY1();
                int x2 = Math.max(action.getX2(), x1);
                int y2 = Math.max(action.getY2(), y1);
                java.util.Random rnd = new java.util.Random();
                int px = x1 + rnd.nextInt(Math.max(1, x2 - x1 + 1));
                int py = y1 + rnd.nextInt(Math.max(1, y2 - y1 + 1));
                // v2.32.3 物理→手势坐标换算
                int[] apR = service.adaptPoint(px, py);
                px = apR[0];
                py = apR[1];
                if (action.getDuration() > 0) {
                    service.longClick(px, py, action.getDuration(),
                            ok -> {
                    if (!ok) markFailed(action, "手势执行失败");
                    advanceOnce(onDone);
                });
                    postDoneFallback(onDone, action.getDuration() + 800);
                } else {
                    service.click(px, py, ok -> {
                    if (!ok) markFailed(action, "点击手势执行失败");
                    advanceOnce(onDone);
                });
                    postDoneFallback(onDone, 600);
                }
                return;
            }}

    private void hRandomWait(Action action, Runnable onDone) {
        {
                int min = Math.max(0, action.getX1());
                int max = action.getDuration() > 0 ? (int) action.getDuration() : 1000;
                if (max < min) {
                    max = min;
                }
                long delay = min + new java.util.Random()
                        .nextInt(Math.max(1, max - min + 1));
                handler.postDelayed(onDone, delay);
                return;
            }}

    private void hToast(Action action, Runnable onDone) {
                // v2.10.1：自绘悬浮横幅（部分 ROM 吞 Toast），系统 Toast 兜底
                String toastMsg = interpolate(action.getText() == null
                        ? "" : action.getText());
                if (toastMsg.isEmpty()) {
                    toastMsg = "（提示内容为空）";
                }
                ScriptToast.show(appContext, toastMsg,
                        action.getDuration(), action.getOp());
                toast(toastMsg);
                // v2.35.72 提示节点不再阻塞流程：横幅按设置时长自行显示/消失，
                // 引擎 300ms 后即继续下一个节点（对齐竞品；此前会等横幅
                // 显示满 duration 才继续，表现为"等一段时间才执行下一节点"）
                handler.postDelayed(onDone, 300);
                return;}

    private void hNotifyRead(Action action, Runnable onDone) {
        {
                ZdjlAccessibilityService svc = ZdjlAccessibilityService.get();
                String keyword = interpolate(action.getText() == null
                        ? "" : action.getText()).trim();
                String target = action.getText2() == null
                        ? "" : action.getText2().trim();
                String got = svc == null ? null : svc.latestNotification(keyword);
                if (got != null && !target.isEmpty()) {
                    vars.put(target, got);
                }
                toast(got == null ? "通知栏暂无匹配的通知"
                        : ("已读取「" + brief(got) + "」"
                        + (target.isEmpty() ? "" : " → " + target)));
                handler.postDelayed(onDone, 100);
                return;
            }}

    private void hScreenshotSave(Action action, Runnable onDone) {
        {
                String name = interpolate(action.getText() == null
                        ? "" : action.getText()).trim();
                final String fileName = (name.isEmpty()
                        ? new java.text.SimpleDateFormat("yyyyMMdd_HHmmss",
                        java.util.Locale.CHINA).format(new java.util.Date())
                        : name.replaceAll("[\\\\/:*?\"<>|]", "_"))
                        + ".png";
                TaskRunner.io(() -> {
                    android.graphics.Bitmap shot =
                            ScreenCapture.freshCapture(appContext);
                    if (shot == null) {
                        String why = ScreenCapture.lastCaptureError;
                        handler.post(() -> toastLong("截图存文件失败：截屏失败"
                                + (why == null || why.isEmpty() ? "" : "（" + why + "）")));
                        handler.post(onDone);
                        return;
                    }
                    try {
                        java.io.File dir = new java.io.File(varDir(), "zdjl_screens");
                        if (!dir.exists()) {
                            dir.mkdirs();
                        }
                        java.io.File out = new java.io.File(dir, fileName);
                        try (java.io.FileOutputStream fo =
                                     new java.io.FileOutputStream(out)) {
                            shot.compress(android.graphics.Bitmap.CompressFormat.PNG,
                                    100, fo);
                        }
                        handler.post(() -> toast("已保存截图 " + out.getAbsolutePath()));
                    } catch (Exception e) {
                        handler.post(() -> toastLong("截图保存失败：" + e.getMessage()));
                    } finally {
                        shot.recycle();
                    }
                    handler.post(onDone);
                });
                return;
            }}

    private void hGesturePath(Action action, Runnable onDone) {
        {
        ZdjlAccessibilityService service = ZdjlAccessibilityService.get();
                List<int[]> pts = parsePointList(interpolate(
                        action.getText() == null ? "" : action.getText()));
                if (pts == null || pts.size() < 2) {
                    toastLong("多点滑动：轨迹点无效（格式 x1,y1;x2,y2;… 至少 2 点）");
                    handler.postDelayed(onDone, 100);
                    return;
                }
                long dur = Math.max(100, action.getDuration() > 0
                        ? action.getDuration() : 500);
                RunFeedback.showGesturePath(appContext, pts);
                service.gesturePath(pts, dur, ok -> {
                    if (!ok) markFailed(action, "多点滑动手势执行失败");
                    advanceOnce(onDone);
                });
                postDoneFallback(onDone, dur + 800);
                return;
            }}

    /**
     * IF 条件跳转：比较左值与右值，成立且目标合法时跳转到目标步骤。
     *
     * <p>实现方式：预置 {@code index} 到目标前一格（1-based 序号转 0-based 减一），
     * 由 {@code onDone} 的 {@code index++} 落到目标节点；不成立时不动 index，
     * 顺序执行下一节点。左右值均经过 {@link #interpolate(String)} 插值。
     */
    private void executeIf(Action action, Runnable onDone) {
        String lhs = interpolate(action.getText() == null ? "" : action.getText());
        String rhs = interpolate(action.getText2() == null ? "" : action.getText2());
        boolean matched = com.zdjl.auto.util.ConditionEval.eval(
                lhs, action.getOp(), rhs);
        if (matched && action.getTargetIndex() > 0
                && action.getTargetIndex() <= actions.size()) {
            // v2.35.69 同步修复落点差一步（onDone 会 index++）
            index = Math.max(-1, action.getTargetIndex() - 2);
        }
        handler.postDelayed(onDone, 50);
    }

            /** v2.35.39 模板路径兜底：路径不存在时按文件名到模板目录找回。 */
    private String resolveTplPath(String raw) {
        String p = raw == null ? "" : raw.trim();
        if (p.isEmpty() || new java.io.File(p).isFile()) {
            return p;
        }
        String base = new java.io.File(p).getName();
        java.io.File dir = TemplateStore.dir(appContext);
        java.io.File cand = new java.io.File(dir, base);
        if (cand.isFile()) {
            return cand.getAbsolutePath();
        }
        return p;
    }

    private static long parseLongSafe(String s) {
        try {
            return Long.parseLong(s == null ? "" : s.trim());
        } catch (NumberFormatException e) {
            return 0L;
        }
    }

    private static int parseIntSafe(String s) {
        try {
            return Integer.parseInt(s == null ? "" : s.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static int parseSimSafe(String s) {
        int v = parseIntSafe(s);
        return v > 0 ? v : 0;
    }

    /**
     * IF 条件判断。运算符语义见 {@link Action#IF_OPERATORS}。
     * 大小比较按 double 解析，非数字统一返回 false。
     */
    // ------------------------------------------------------------ 运行条件（condType）

    /**
     * 运行条件门控。返回 true = 条件满足（或无条件），继续执行 dispatch；
     * 返回 false = 已决定跳过（onDone 已安排）或正在异步轮询（命中后调 dispatch）。
     */
    private boolean checkRunCondition(Action action, Runnable onDone) {
        final int ct = action.getCondType();
        boolean needText = ct == 1 || ct == 2 || ct == 3 || ct == 8;
        if (ct <= 0 || (needText && action.getCondText() == null)) {
            if (ct <= 0) {
                return true;
            }
            // 1/2/3 未配置参数：视为不满足，跳过并提示
            toast("运行条件未配置，跳过此节点");
            handler.post(onDone);
            return false;
        }
        switch (ct) {
            case 1:
            case 2:
            case 3:
            case 8: {
                // 出现文字/图片/颜色/控件：按重复间隔反复检查，
                // 重复上限 0=无限（直到成功），>0 次数用尽跳过
                condAttempt(action, onDone, action.getRetryLimit() > 0
                        ? action.getRetryLimit() : -1, 0);
                return false;
            }
            case 4: {
                int limit = action.getCondNum();
                if (limit > 0) {
                    int count = runCounts.merge(index, 1, Integer::sum);
                    if (count > limit) {
                        handler.post(onDone);
                        return false;
                    }
                }
                return true;
            }
            case 5: {
                int prob = action.getCondNum() > 0 ? action.getCondNum() : 50;
                if (new java.util.Random().nextInt(100) >= prob) {
                    handler.post(onDone);
                    return false;
                }
                return true;
            }
            case 6: {
                int target = parseHhmm(action.getCondText());
                int nowMin = java.util.Calendar.getInstance().get(
                        java.util.Calendar.HOUR_OF_DAY) * 60
                        + java.util.Calendar.getInstance().get(
                        java.util.Calendar.MINUTE);
                if (target >= 0 && nowMin < target) {
                    handler.post(onDone);
                    return false;
                }
                return true;
            }
            case 7: {
                long interval = Math.max(0, action.getCondNum()) * 1000L;
                Long last = lastRunMs.get(index);
                long now = System.currentTimeMillis();
                if (last != null && now - last < interval) {
                    handler.post(onDone);
                    return false;
                }
                lastRunMs.put(index, now);
                return true;
            }
            default:
                return true;
        }
    }

    /** 解析 "HH:mm" 为当天分钟数，非法返回 -1。 */
    private static int parseHhmm(String s) {
        if (s == null) {
            return -1;
        }
        String[] p = s.trim().split("[:：]");
        if (p.length != 2) {
            return -1;
        }
        try {
            int h = Integer.parseInt(p[0].trim());
            int m = Integer.parseInt(p[1].trim());
            if (h < 0 || h > 23 || m < 0 || m > 59) {
                return -1;
            }
            return h * 60 + m;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /**
     * 运行条件的出现类检测：按 retryInterval（默认 1000ms）反复检查，
     * 命中执行；remaining 为剩余次数（-1=无限，硬上限 100000 次防死循环）。
     */
    private void condAttempt(Action action, Runnable onDone, int remaining, int doneCount) {
        TaskRunner.io(() -> {
            final boolean hit = condHit(action);
            handler.post(() -> {
                if (stopped || script == null) {
                    return;
                }
                if (hit) {
                    toast("运行条件满足："
                            + Action.COND_TYPES[action.getCondType()]);
                    dispatch(action, onDone);
                    return;
                }
                boolean infinite = remaining < 0;
                int done = doneCount + 1;
                if (!infinite && remaining - 1 <= 0) {
                    toast("重复检查上限已到，跳过（共检查 "
                            + done + " 次）");
                    handler.post(onDone);
                    return;
                }
                if (infinite && done >= 100000) {
                    toast("重复检查次数超限，跳过");
                    handler.post(onDone);
                    return;
                }
                long interval = action.getRetryInterval() > 0
                        ? action.getRetryInterval() : 1000;
                // v2.37.30 重试级钩子：8=重试后（本次检查未命中）
                // → 7=重试前（即将发起下一次检查）→ 调度下一轮
                Runnable schedule = () -> handler.postDelayed(() ->
                        condAttempt(action, onDone,
                                infinite ? -1 : remaining - 1, done), interval);
                runListenHook(8, action, () ->
                        runListenHook(7, action, schedule));
            });
        });
    }

    /** 运行条件单次检测（io 线程调用）：出现文字/图片/颜色。 */
    private boolean condHit(Action action) {
        String val = action.getCondText() == null ? "" : action.getCondText().trim();
        if (action.getCondType() == 1 || action.getCondType() == 8) {
            ZdjlAccessibilityService svc = ZdjlAccessibilityService.get();
            if (svc == null || val.isEmpty()) {
                return false;
            }
            // 出现文字=按文本；出现控件=condNum 复用为特征类型（0文本/1类名/2描述）
            int mt = action.getCondType() == 1 ? 0 : action.getCondNum();
            if (mt < 0 || mt > 2) {
                mt = 0;
            }
            return !svc.findNodes(mt, val,
                    condRegionRect(action)).isEmpty();
        }
        if (action.getCondType() == 2) {
            android.graphics.Bitmap tpl = android.graphics.BitmapFactory
                    .decodeFile(val);
            if (tpl == null) {
                return false;
            }
            try {
                android.graphics.Bitmap screen =
                        ScreenCapture.freshCaptureLenient(appContext);
                if (screen == null) {
                    return false;
                }
                try {
                    return ImageMatcher.match(screen, tpl,
                            condRegionRect2(action),
                            action.getCondNum() > 0
                                    ? Math.max(50, action.getCondNum()) : 80) != null;
                } finally {
                    screen.recycle();
                }
            } finally {
                tpl.recycle();
            }
        }
        // 出现颜色
        int color = ColorFindEngine.parseColor(val);
        if (color < 0) {
            return false;
        }
        android.graphics.Bitmap screen = ScreenCapture.freshCaptureLenient(appContext);
        if (screen == null) {
            return false;
        }
        try {
            // minArea=3：过滤孤立噪声像素，命中块至少 3 个像素才算出现
            return ColorFindEngine.scanBitmap(screen, color,
                    condRegionRect2(action),
                    action.getCondNum() > 0 ? action.getCondNum() : 30,
                    3, 0, 0, null).length > 0;
        } finally {
            screen.recycle();
        }
    }

    /** 条件限制区域 → int[4]（全屏时 {0,0,0,0}），供 findNodes 用。 */
    private static int[] condRegionRect(Action action) {
        int[] r = parseCondRegion(action.getCondRegion());
        return r != null ? r : new int[]{0, 0, 0, 0};
    }

    /** 条件限制区域 → Rect（全屏时 null），供 ImageMatcher/scanBitmap 用。 */
    private static android.graphics.Rect condRegionRect2(Action action) {
        int[] r = parseCondRegion(action.getCondRegion());
        return r == null ? null : new android.graphics.Rect(
                r[0], r[1], r[2], r[3]);
    }

    /** 解析 "x1,y1,x2,y2"，非法返回 null（=全屏）。 */
    private static int[] parseCondRegion(String s) {
        if (s == null || s.trim().isEmpty()) {
            return null;
        }
        try {
            String[] p = s.trim().split("[,，]");
            if (p.length != 4) {
                return null;
            }
            int[] r = new int[4];
            for (int i = 0; i < 4; i++) {
                r[i] = Integer.parseInt(p[i].trim());
            }
            if (r[2] <= r[0] || r[3] <= r[1]) {
                return null;
            }
            return r;
        } catch (NumberFormatException e) {
            return null;
        }
    }


    // ------------------------------------------------------------ 循环（LOOP_START/LOOP_END/BREAK）

    /** 从 from 开始向后找配对的「循环结束」（跳过嵌套的内层循环），找不到返回 -1。 */
    private int matchingLoopEnd(int from) {
        int depth = 0;
        for (int i = from; i < actions.size(); i++) {
            Action.ActionType t = actions.get(i).getType();
            if (t == Action.ActionType.LOOP_START
                    || t == Action.ActionType.FOR_EACH) {
                depth++;
            } else if (t == Action.ActionType.LOOP_END) {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
        }
        return -1;
    }

    /**
     * 循环开始：首次到达时入栈 {start, end, 剩余次数}；从 LOOP_END 跳回时
     * （栈顶 start == 当前 index）直接放行进入循环体。
     */
    private void executeLoopStart(Action action, Runnable onDone) {
        long[] top = loopStack.peek();
        if (top == null || top[0] != index) {
            int end = matchingLoopEnd(index + 1);
            if (end < 0) {
                toast("循环开始：后面没有配对的「循环结束」节点，本节点跳过");
                loopStack.removeIf(e -> e[0] == index);
            } else {
                // v2.35.4 次数支持变量/公式：text 非空时优先于 duration
                long count = action.getDuration();
                String ce = interpolate(action.getText() == null
                        ? "" : action.getText()).trim();
                if (!ce.isEmpty()) {
                    Double d = tryParse(com.zdjl.auto.util.FormulaEval.eval(ce));
                    if (d != null && d >= 0) {
                        count = d.longValue();
                    } else {
                        toast("循环次数表达式无效：「" + ce + "」，改用固定次数");
                    }
                }
                long remaining = count <= 0 ? -1 : count;
                loopStack.push(new long[]{index, end, remaining, 1});
                // v2.35.4 轮次索引变量：text2 填变量名，每轮写入当前轮次（1-based）
                String iv = interpolate(action.getText2() == null
                        ? "" : action.getText2()).trim();
                loopIdxVars.push(iv.isEmpty() ? null : iv);
                if (!iv.isEmpty()) {
                    vars.put(iv, "1");
                }
            }
        } else {
            // v2.35.4 回到循环头：轮次 +1 并写索引变量
            top[3]++;
            String iv = loopIdxVars.peek();
            if (iv != null) {
                vars.put(iv, String.valueOf(top[3]));
            }
        }
        handler.postDelayed(onDone, 30);
    }

    /** 循环结束：次数未用完则回跳到「循环开始」的下一节点，否则继续往下。 */
    private void executeLoopEnd(Action action, Runnable onDone) {
        // v2.37.30 先看是否属于「遍历列表」块
        Object[] fe = feStack.isEmpty() ? null : feStack.peek();
        if (fe != null && (int) fe[1] == index) {
            advanceForEach(fe);
        } else {
            long[] top = loopStack.peek();
            if (top != null && top[1] == index) {
                loopStack.pop();
                String iv = loopIdxVars.poll();
                if (top[2] == -1 || top[2] > 1) {
                    if (top[2] > 1) {
                        top[2]--;
                    }
                    loopStack.push(top);
                    loopIdxVars.push(iv);
                    index = (int) top[0];
                }
            }
        }
        handler.postDelayed(onDone, 30);
    }

    /**
     * v2.37.30 遍历列表帧推进：取下一项写入当前项/下标变量并回跳循环头；
     * 列表耗尽或达到上限时弹帧、清变量并继续往下执行。
     */
    private void advanceForEach(Object[] fe) {
        @SuppressWarnings("unchecked")
        List<String> items = (List<String>) fe[3];
        int cursor = (int) fe[2];
        int cap = (int) fe[4];
        Action head = actions.get((int) fe[0]);
        String itemVar = interpolate(head.getText2() == null
                ? "" : head.getText2()).trim();
        String idxVar = interpolate(head.getText3() == null
                ? "" : head.getText3()).trim();
        feStack.pop();
        if (cursor < items.size() && (cap <= 0 || cursor < cap)) {
            String item = items.get(cursor);
            if (!itemVar.isEmpty()) {
                vars.put(itemVar, item);
            }
            if (!idxVar.isEmpty()) {
                vars.put(idxVar, String.valueOf(cursor + 1));
            }
            fe[2] = cursor + 1;
            feStack.push(fe);
            index = (int) fe[0];
        } else {
            // 迭代结束：清掉本轮变量，避免残留值污染后续节点
            vars.remove(itemVar);
            vars.remove(idxVar);
        }
    }

    /**
     * v2.37.30 遍历列表：首次到达时解析来源列表并入栈帧、写第 1 项；
     * 由「循环结束」驱动逐项迭代。来源 text 支持 逗号/顿号/空格/换行 分隔，
     * 或 JSON 数组字符串（以 [ 开头）。duration 存上限轮数（0=不限）。
     */
    private void executeForEach(Action action, Runnable onDone) {
        Object[] top = feStack.isEmpty() ? null : feStack.peek();
        if (top == null || (int) top[0] != index) {
            int end = matchingLoopEnd(index + 1);
            if (end < 0) {
                toast("遍历列表：后面没有配对的「循环结束」节点，本节点跳过");
            } else {
                String src = interpolate(action.getText() == null
                        ? "" : action.getText()).trim();
                List<String> items = splitListValue(src);
                if (items.isEmpty()) {
                    toast("遍历列表：来源「" + brief(src)
                            + "」为空或不是列表，跳过本次迭代");
                } else {
                    int cap = (int) Math.max(0, action.getDuration());
                    Object[] fe = new Object[]{index, end, 0, items, cap};
                    feStack.push(fe);
                    advanceForEach(fe);
                }
            }
        }
        // 回跳进入（栈顶 start == 当前 index）：当前项变量已由 LOOP_END 写好，直接放行
        handler.postDelayed(onDone, 30);
    }

    /** 列表值拆分：JSON 数组或 逗号/中文逗号/顿号/空格/换行 分隔。 */
    private static List<String> splitListValue(String src) {
        List<String> out = new java.util.ArrayList<>();
        if (src == null || src.isEmpty()) {
            return out;
        }
        if (src.startsWith("[")) {
            try {
                org.json.JSONArray arr = new org.json.JSONArray(src);
                for (int i = 0; i < arr.length(); i++) {
                    out.add(String.valueOf(arr.get(i)));
                }
                return out;
            } catch (Exception ignored) {
                // 不是合法 JSON，退回分隔符拆分
            }
        }
        for (String s : src.split("[,，、\\s]+")) {
            if (!s.trim().isEmpty()) {
                out.add(s.trim());
            }
        }
        return out;
    }

    /** 跳出循环：弹出最内层循环（普通循环或遍历列表），从其「循环结束」之后继续执行。 */
    private void executeBreak(Runnable onDone) {
        long[] top = loopStack.peek();
        Object[] fe = feStack.isEmpty() ? null : feStack.peek();
        // 取 start 更大（更内层）的那个循环块退出
        if (fe != null && (top == null || (int) fe[0] > top[0])) {
            feStack.pop();
            Action head = actions.get((int) fe[0]);
            String itemVar = interpolate(head.getText2() == null
                    ? "" : head.getText2()).trim();
            String idxVar = interpolate(head.getText3() == null
                    ? "" : head.getText3()).trim();
            vars.remove(itemVar);
            vars.remove(idxVar);
            index = (int) fe[1];
        } else {
            loopStack.poll();
            loopIdxVars.poll();
            if (top == null) {
                toast("跳出循环：当前不在任何循环内，继续下一步");
            } else {
                index = (int) top[1];
            }
        }
        handler.postDelayed(onDone, 30);
    }

    // ------------------------------------------------------------ 条件等待（WAIT_COND）

    /**
     * 条件等待：每 300ms 检测一次（op：0=控件文本/1=图片/2=颜色），
     * 目标出现即继续下一节点；超时则提示后继续（不打断脚本）。
     */
    private void waitCondAttempt(Action action, Runnable onDone, long deadline) {
        if (stopped || script == null) {
            return;
        }
        TaskRunner.io(() -> {
            final boolean hit = detectCondition(action);
            handler.post(() -> {
                if (stopped || script == null) {
                    return;
                }
                if (hit) {
                    handler.postDelayed(onDone, 100);
                    return;
                }
                if (System.currentTimeMillis() < deadline) {
                    handler.postDelayed(() -> waitCondAttempt(action, onDone, deadline),
                            300);
                    return;
                }
                int dt = action.getOp() >= 0
                        && action.getOp() < Action.WAIT_COND_TYPES.length
                        ? action.getOp() : 0;
                String wtMsg = "条件等待超时：" + Action.WAIT_COND_TYPES[dt] + "「"
                        + brief(action.getText() == null ? "" : action.getText())
                        + "」未出现";
                toast(wtMsg);
                markFailed(action, wtMsg);
                handler.post(onDone);
            });
        });
    }

    /** 条件等待单次检测（在 io 线程调用）。 */
    private boolean detectCondition(Action action) {
        int dt = action.getOp();
        android.graphics.Rect region = null;
        if (action.getX1() > 0 || action.getY1() > 0
                || action.getX2() > 0 || action.getY2() > 0) {
            region = new android.graphics.Rect(action.getX1(), action.getY1(),
                    action.getX2(), action.getY2());
        }
        if (dt == 0) {
            ZdjlAccessibilityService svc = ZdjlAccessibilityService.get();
            return svc != null && !svc.findNodes(0,
                    interpolate(action.getText() == null ? "" : action.getText()),
                    new int[]{action.getX1(), action.getY1(),
                            action.getX2(), action.getY2()}).isEmpty();
        }
        if (dt == 1) {
            String path = action.getText() == null ? "" : action.getText().trim();
            android.graphics.Bitmap tpl = android.graphics.BitmapFactory
                    .decodeFile(path);
            if (tpl == null) {
                return false;
            }
            try {
                android.graphics.Bitmap screen =
                        ScreenCapture.freshCaptureLenient(appContext);
                if (screen == null) {
                    return false;
                }
                try {
                    return ImageMatcher.match(screen, tpl, region,
                            Math.max(50, action.getSimilarity())) != null;
                } finally {
                    screen.recycle();
                }
            } finally {
                tpl.recycle();
            }
        }
        // v2.35.0 变量条件：文本格式「名字>=值」「名字==值」「名字包含xx」等
        if (dt == 3) {
            String raw = interpolate(action.getText() == null
                    ? "" : action.getText()).trim();
            for (String op : new String[]{">=", "<=", "==", "!=",
                    "包含", ">", "<"}) {
                int i = raw.indexOf(op);
                if (i <= 0) {
                    continue;
                }
                String l = raw.substring(0, i).trim();
                String r = raw.substring(i + op.length()).trim();
                // v2.35.4 左值为裸变量名（非 {{}} 写法）时先取变量值
                if (vars.containsKey(l)) {
                    l = vars.get(l);
                }
                switch (op) {
                    case "包含":
                        return l.contains(r);
                    case "==":
                        return l.equals(r);
                    case "!=":
                        return !l.equals(r);
                    default: {
                        Double ln = tryParse(l);
                        Double rn = tryParse(r);
                        // v2.35.4 解析失败再按公式计算（如 {{a}}+1、10*2）
                        if (ln == null) {
                            ln = tryParse(com.zdjl.auto.util.FormulaEval.eval(l));
                        }
                        if (rn == null) {
                            rn = tryParse(com.zdjl.auto.util.FormulaEval.eval(r));
                        }
                        if (ln == null || rn == null) {
                            return false;
                        }
                        int c = Double.compare(ln, rn);
                        if (">=".equals(op)) {
                            return c >= 0;
                        }
                        if ("<=".equals(op)) {
                            return c <= 0;
                        }
                        if (">".equals(op)) {
                            return c > 0;
                        }
                        return c < 0;
                    }
                }
            }
            return false;
        }
        // v2.35.0 文件内容：text=路径，text2=包含文字（留空=文件存在即可）
        if (dt == 4) {
            String path = interpolate(action.getText() == null
                    ? "" : action.getText()).trim();
            if (path.isEmpty()) {
                return false;
            }
            try {
                java.io.File f = resolveVarFile(path);
                if (!f.isFile()) {
                    return false;
                }
                String need = interpolate(action.getText2() == null
                        ? "" : action.getText2()).trim();
                if (need.isEmpty()) {
                    return true;
                }
                StringBuilder sb = new StringBuilder();
                try (java.io.BufferedReader r = new java.io.BufferedReader(
                        new java.io.InputStreamReader(
                                new java.io.FileInputStream(f), "UTF-8"))) {
                    String line;
                    while ((line = r.readLine()) != null) {
                        sb.append(line).append('\n');
                    }
                }
                return sb.toString().contains(need);
            } catch (Exception e) {
                return false;
            }
        }
        if (dt != 2) {
            return false;
        }
        // 颜色
        int color = ColorFindEngine.parseColor(action.getText());
        if (color < 0) {
            return false;
        }
        android.graphics.Bitmap screen = ScreenCapture.freshCaptureLenient(appContext);
        if (screen == null) {
            return false;
        }
        try {
            return ColorFindEngine.scanBitmap(screen, color, region,
                    action.getSimilarity() > 0 ? action.getSimilarity() : 30,
                    0, 0, 0, null).length > 0;
        } finally {
            screen.recycle();
        }
    }

    /** 解析 "x1,y1;x2,y2;…" 轨迹点（至少 2 点，非法返回 null）。 */
    private static List<int[]> parsePointList(String s) {
        if (s == null || s.trim().isEmpty()) {
            return null;
        }
        List<int[]> pts = new ArrayList<>();
        for (String part : s.split("[;；]+")) {
            String[] xy = part.trim().split("[,，]");
            if (xy.length != 2) {
                return null;
            }
            try {
                pts.add(new int[]{Integer.parseInt(xy[0].trim()),
                        Integer.parseInt(xy[1].trim())});
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return pts.size() >= 2 ? pts : null;
    }

    /** 音量/按键节点：0=音量+ 1=音量- 2=静音切换 3=亮屏 4=息屏。 */
    private void executeVolume(Action action) {
        android.media.AudioManager am =
                (android.media.AudioManager) appContext
                        .getSystemService(Context.AUDIO_SERVICE);
        switch (action.getOp()) {
            case 1:
                if (am != null) {
                    am.adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC,
                            android.media.AudioManager.ADJUST_LOWER,
                            android.media.AudioManager.FLAG_SHOW_UI);
                }
                break;
            case 2:
                if (am != null) {
                    am.adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC,
                            android.media.AudioManager.ADJUST_TOGGLE_MUTE,
                            android.media.AudioManager.FLAG_SHOW_UI);
                }
                break;
            case 3: {
                // 亮屏：全亮唤醒锁点亮屏幕（不自动解锁，锁屏密码仍需手动输入）
                try {
                    android.os.PowerManager pm =
                            (android.os.PowerManager) appContext
                                    .getSystemService(Context.POWER_SERVICE);
                    android.os.PowerManager.WakeLock wl = pm == null ? null
                            : pm.newWakeLock(
                            android.os.PowerManager.SCREEN_BRIGHT_WAKE_LOCK
                                    | android.os.PowerManager.ACQUIRE_CAUSES_WAKEUP,
                            "zdjl:WakeScreen");
                    if (wl != null) {
                        wl.acquire(5000);
                    }
                } catch (Exception e) {
                    toastLong("亮屏失败：" + e.getMessage());
                }
                break;
            }
            case 4: {
                ZdjlAccessibilityService svc = ZdjlAccessibilityService.get();
                if (android.os.Build.VERSION.SDK_INT >= 28 && svc != null) {
                    svc.performGlobalAction(
                            android.accessibilityservice.AccessibilityService
                                    .GLOBAL_ACTION_LOCK_SCREEN);
                } else {
                    toastLong("息屏需要 Android 9 以上系统");
                }
                break;
            }
            case 0:
            default:
                if (am != null) {
                    am.adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC,
                            android.media.AudioManager.ADJUST_RAISE,
                            android.media.AudioManager.FLAG_SHOW_UI);
                }
                break;
        }
    }

    /** HTTP 请求节点：io 线程请求，响应文本（截断 1MB）存入变量。 */
    private void executeHttp(Action action, Runnable onDone) {
        String url = interpolate(action.getText() == null ? "" : action.getText()).trim();
        String target = action.getText2() == null ? "" : action.getText2().trim();
        boolean post = action.getOp() == 1;
        String body = action.getBody() == null ? "" : interpolate(action.getBody());
        if (url.isEmpty()) {
            toastLong("HTTP请求：URL 未设置");
            handler.postDelayed(onDone, 100);
            return;
        }
        // S-A5：仅放行 http/https，非 http scheme 直接进失败分支
        if (!safeHttpUrl(url)) {
            setVar(target.isEmpty() ? "HTTP结果" : target,
                    "URL 必须是 http/https");
            toastLong("HTTP请求：URL 必须是 http/https");
            handler.postDelayed(onDone, 100);
            return;
        }
        TaskRunner.io(() -> {
            String result;
            try {
                java.net.HttpURLConnection conn =
                        (java.net.HttpURLConnection) new java.net.URL(url)
                                .openConnection();
                conn.setConnectTimeout(10000);
                conn.setReadTimeout(15000);
                conn.setRequestMethod(post ? "POST" : "GET");
                if (post) {
                    conn.setDoOutput(true);
                    conn.setRequestProperty("Content-Type",
                            "application/x-www-form-urlencoded; charset=utf-8");
                    try (java.io.OutputStream os = conn.getOutputStream()) {
                        os.write(body.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    }
                }
                int code = conn.getResponseCode();
                java.io.InputStream in = code >= 400
                        ? conn.getErrorStream() : conn.getInputStream();
                java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
                if (in != null) {
                    byte[] buf = new byte[4096];
                    int n;
                    while ((n = in.read(buf)) > 0
                            && bos.size() < 1024 * 1024) {
                        bos.write(buf, 0, n);
                    }
                    in.close();
                }
                result = "HTTP " + code + " " + new String(bos.toByteArray(),
                        java.nio.charset.StandardCharsets.UTF_8);
            } catch (Exception e) {
                result = "请求失败: " + e.getMessage();
            }
            final String out = result;
            handler.post(() -> {
                if (stopped || script == null) {
                    return;
                }
                if (!target.isEmpty()) {
                    vars.put(target, out);
                }
                toast("HTTP " + brief(out));
                handler.postDelayed(onDone, 100);
            });
        });
    }

    // ------------------------------------------------------------ 控件识别（FIND_NODE）

    /**
     * 控件识别：按特征轮询查找节点直到超时（默认 5 秒，每 300ms 一次），
     * 命中后执行「匹配成功后执行」动作；超时未命中按官方默认「跳转下一个节点」。
     */
    private void findNodeAndAct(Action action, Runnable onDone) {
        long timeout = action.getDuration() > 0 ? action.getDuration() : 5000;
        findNodeAttempt(action, onDone, System.currentTimeMillis() + timeout);
    }

    /** v2.22.0：按区域来源计算控件识别的有效区域（全屏返回 null）。 */
    private static int[] effectiveNodeRegion(Action a) {
        boolean ctrlEmpty = a.getX1() == 0 && a.getY1() == 0
                && a.getX2() == 0 && a.getY2() == 0;
        if (ctrlEmpty) {
            return null;
        }
        if (a.getRegionSrc() == 1) {
            boolean frameEmpty = a.getFrameX1() == 0 && a.getFrameY1() == 0
                    && a.getFrameX2() == 0 && a.getFrameY2() == 0;
            if (!frameEmpty) {
                return new int[]{a.getFrameX1(), a.getFrameY1(),
                        a.getFrameX2(), a.getFrameY2()};
            }
        }
        return new int[]{a.getX1(), a.getY1(), a.getX2(), a.getY2()};
    }

    private void findNodeAttempt(Action action, Runnable onDone, long deadline) {
        if (stopped || script == null) {
            return;
        }
        ZdjlAccessibilityService service = ZdjlAccessibilityService.get();
        if (service == null) {
            finishWith(ExecutionLog.STATUS_FAILED);
            return;
        }
        String value = interpolate(
                action.getText() == null ? "" : action.getText());
        // v2.24.45：匹配缓存——节点开关开启时先试上次命中的节点（省全屏扫描）
        boolean cacheOn = action.getNodeCacheMatch() == 1;
        android.view.accessibility.AccessibilityNodeInfo cachedTarget =
                cacheOn ? getCachedNode(action, value) : null;
        if (cachedTarget != null) {
            final android.view.accessibility.AccessibilityNodeInfo ct =
                    cachedTarget;
            handler.postDelayed(() -> {
                if (stopped || script == null) {
                    return;
                }
                String res = applyNodeAction(action, ct, service);
                // v2.37.60：取消命中提示 toast（用户要求）
                if (nodeJumpTo != null) {
                    int t = nodeJumpTo;
                    nodeJumpTo = null;
                    if (t > 0 && t <= actions.size()) {
                        index = t - 1;
                    }
                }
                handler.postDelayed(onDone, 300);
            }, randRange(action.getNodeActDelay(),
                    action.getNodeActDelayMax()));
            return;
        }
        // v2.16.9「节点位置」多特征：文字 + 控件ID/类名/描述/包名/深度 AND 组合
        // v2.22.0：区域来源可切换（0=控件区域，1=自定义框选区域）
        int[] reg = effectiveNodeRegion(action);
        List<android.view.accessibility.AccessibilityNodeInfo> nodes =
                service.findNodesMulti(action.getMatchType(), value,
                        interpolate(action.getNodeIdRes() == null
                                ? "" : action.getNodeIdRes()),
                        interpolate(action.getNodeClass() == null
                                ? "" : action.getNodeClass()),
                        interpolate(action.getNodeDesc() == null
                                ? "" : action.getNodeDesc()),
                        interpolate(action.getNodePkg() == null
                                ? "" : action.getNodePkg()),
                        action.getNodeDepth(), reg,
                        action.getClickOnly() == 1,
                        action.getNodePath(),
                        interpolate(action.getNodeSubText() == null
                                ? "" : action.getNodeSubText()),
                        action.getNodeSW(), action.getNodeSH(),
                        action.getNodeAppWin() == 1);
        // v2.20.2：区域只作优先约束——区域内没找到时，退回全屏匹配中
        // 离区域中心最近的节点（MIUI 拾取瞬间坐标可能带动画偏移，硬过滤会误杀）
        int[] regC = reg;
        boolean hasRegC = regC != null;
        if (nodes.isEmpty() && hasRegC) {
            nodes = service.findNodesMulti(action.getMatchType(), value,
                    interpolate(action.getNodeIdRes() == null
                            ? "" : action.getNodeIdRes()),
                    interpolate(action.getNodeClass() == null
                            ? "" : action.getNodeClass()),
                    interpolate(action.getNodeDesc() == null
                            ? "" : action.getNodeDesc()),
                    interpolate(action.getNodePkg() == null
                            ? "" : action.getNodePkg()),
                    action.getNodeDepth(), null,
                    action.getClickOnly() == 1,
                    action.getNodePath(),
                    interpolate(action.getNodeSubText() == null
                            ? "" : action.getNodeSubText()),
                    action.getNodeSW(), action.getNodeSH(),
                    action.getNodeAppWin() == 1);
            if (!nodes.isEmpty()) {
                final float cx = (regC[0] + regC[2]) / 2f;
                final float cy = (regC[1] + regC[3]) / 2f;
                java.util.Collections.sort(nodes, (a, b) -> {
                    android.graphics.Rect ra = new android.graphics.Rect();
                    android.graphics.Rect rb = new android.graphics.Rect();
                    a.getBoundsInScreen(ra);
                    b.getBoundsInScreen(rb);
                    float da = (ra.exactCenterX() - cx) * (ra.exactCenterX() - cx)
                            + (ra.exactCenterY() - cy) * (ra.exactCenterY() - cy);
                    float dbb = (rb.exactCenterX() - cx) * (rb.exactCenterX() - cx)
                            + (rb.exactCenterY() - cy) * (rb.exactCenterY() - cy);
                    return Float.compare(da, dbb);
                });
            }
        }
        // v2.37.30 多命中信息导出：命中总数→变量、全部命中坐标→变量（x1,y1;x2,y2;…）
        String cntVar = interpolate(action.getNodeCountVar() == null
                ? "" : action.getNodeCountVar()).trim();
        if (!cntVar.isEmpty()) {
            vars.put(cntVar, String.valueOf(nodes.size()));
        }
        String allVar = interpolate(action.getNodeAllVar() == null
                ? "" : action.getNodeAllVar()).trim();
        if (!allVar.isEmpty()) {
            StringBuilder ab = new StringBuilder();
            for (int i = 0; i < nodes.size(); i++) {
                android.graphics.Rect ar = new android.graphics.Rect();
                nodes.get(i).getBoundsInScreen(ar);
                if (i > 0) {
                    ab.append(';');
                }
                ab.append(ar.centerX()).append(',').append(ar.centerY());
            }
            vars.put(allVar, ab.toString());
        }
        // v2.23.0：第N个元素支持 最后一个(-1) / 随机一个(-2)
        int want = action.getNodeIndex();
        android.view.accessibility.AccessibilityNodeInfo target;
        if (nodes.isEmpty()) {
            target = null;
        } else if (want == -1) {
            target = nodes.get(nodes.size() - 1);
        } else if (want == -2) {
            target = nodes.get((int) (Math.random() * nodes.size()));
        } else {
            target = want <= nodes.size()
                    ? nodes.get(Math.max(1, want) - 1) : null;
        }
        if (target != null) {
            if (cacheOn) {
                android.view.accessibility.AccessibilityNodeInfo root =
                        service.getRootInActiveWindow();
                if (root != null) {
                    nodeMatchCache.put(System.identityHashCode(action),
                            new Object[]{target, root.getWindowId()});
                }
            }
            // v2.24.32：操作前延迟（固定值或 min~max 区间随机），默认 0 立即执行
            int actDelay = randRange(action.getNodeActDelay(),
                    action.getNodeActDelayMax());
            handler.postDelayed(() -> {
                if (stopped || script == null) {
                    return;
                }
                String res = applyNodeAction(action, target, service);
                // v2.37.60：取消命中提示 toast（用户要求）
                // v2.24.39：跳转类节点动作（跳转节点/点击后跳节点）改写执行位置
                if (nodeJumpTo != null) {
                    int t = nodeJumpTo;
                    nodeJumpTo = null;
                    if (t > 0 && t <= actions.size()) {
                        index = t - 1;
                    }
                }
                handler.postDelayed(onDone, 300);
            }, actDelay);
            return;
        }
        if (System.currentTimeMillis() < deadline) {
            // v2.23.0：轮询间隔可配（默认 300ms）
            long step = action.getPollMs() > 0 ? action.getPollMs() : 300;
            handler.postDelayed(() -> {
                if (!stopped && script != null) {
                    findNodeAttempt(action, onDone, deadline);
                }
            }, step);
            return;
        }
        // 超时未匹配：给出原因反馈后继续下一个节点
        // v2.20.0：区域模式下做一次全屏对照诊断，区分「控件没出现」和「控件不在区域内」
        boolean hasReg = reg != null;
        String diag = "";
        if (hasReg && service != null) {
            List<android.view.accessibility.AccessibilityNodeInfo> full =
                    service.findNodesMulti(action.getMatchType(), value,
                            interpolate(action.getNodeIdRes() == null
                                    ? "" : action.getNodeIdRes()),
                            interpolate(action.getNodeClass() == null
                                    ? "" : action.getNodeClass()),
                            interpolate(action.getNodeDesc() == null
                                    ? "" : action.getNodeDesc()),
                            interpolate(action.getNodePkg() == null
                                    ? "" : action.getNodePkg()),
                            action.getNodeDepth(), null,
                            action.getClickOnly() == 1,
                            action.getNodePath(),
                            interpolate(action.getNodeSubText() == null
                                    ? "" : action.getNodeSubText()),
                            action.getNodeSW(), action.getNodeSH(),
                            action.getNodeAppWin() == 1);
            StringBuilder db = new StringBuilder();
            for (int i = 0; i < full.size() && i < 3; i++) {
                android.graphics.Rect fr = new android.graphics.Rect();
                full.get(i).getBoundsInScreen(fr);
                CharSequence fp = full.get(i).getPackageName();
                if (i > 0) {
                    db.append(" / ");
                }
                db.append(fr.left).append(",").append(fr.top)
                        .append("-").append(fr.right).append(",")
                        .append(fr.bottom)
                        .append("(").append(fp).append(")");
            }
            diag = "；但全屏找到 " + full.size() + " 个：" + db
                    + "，均不在区域内";
        }
        toast("控件识别超时：未找到" + matchTypeName(action.getMatchType())
                + "「" + brief(value) + "」"
                + (hasReg ? "（区域 " + reg[0] + "," + reg[1] + "-"
                + reg[2] + "," + reg[3] + "）" : "") + diag);
        // v2.24.21：超时算「动作运行失败」，触发失败后钩子
        markFailed(action, "控件识别超时：未找到"
                + matchTypeName(action.getMatchType()) + "「" + brief(value) + "」");
        handler.post(onDone);
    }

    /** v2.24.32：min~max 区间随机（max<=min 时返回 min）。 */
    private static int randRange(int min, int max) {
        if (max <= min) {
            return Math.max(0, min);
        }
        return min + (int) (Math.random() * (max - min + 1));
    }

    /** 对命中的节点执行配置的动作，返回给用户看的结果描述。 */
    private String applyNodeAction(Action action,
                                   android.view.accessibility.AccessibilityNodeInfo node,
                                   ZdjlAccessibilityService service) {
        String resultVar = action.getText2() == null ? "" : action.getText2().trim();
        switch (action.getNodeAction()) {
            case 1: { // 文本给变量
                CharSequence t = node.getText();
                if (t == null || t.length() == 0) {
                    t = node.getContentDescription();
                }
                if (!resultVar.isEmpty()) {
                    vars.put(resultVar, t == null ? "" : t.toString());
                }
                return "文本" + (resultVar.isEmpty() ? "" : "→" + resultVar);
            }
            case 2: { // 坐标给变量（控件中心，格式 x,y）
                int[] c = ZdjlAccessibilityService.centerOf(node);
                if (!resultVar.isEmpty()) {
                    vars.put(resultVar, c[0] + "," + c[1]);
                }
                return "坐标(" + c[0] + "," + c[1] + ")"
                        + (resultVar.isEmpty() ? "" : "→" + resultVar);
            }
            case 3: { // 长按控件（手势长按中心 800ms）
                int[] c = ZdjlAccessibilityService.centerOf(node);
                service.longClick(c[0], c[1], 800, null);
                return "已长按(" + c[0] + "," + c[1] + ")";
            }
            case 4: { // v2.24.39：区域坐标给变量（识别区域四角，格式 x1,y1,x2,y2）
                String var = action.getText2() == null
                        ? "" : action.getText2().trim();
                String region = action.getX1() + "," + action.getY1()
                        + "," + action.getX2() + "," + action.getY2();
                if (!var.isEmpty()) {
                    vars.put(var, region);
                }
                return "区域(" + region + ")"
                        + (var.isEmpty() ? "" : "→" + var);
            }
            case 5: { // v2.24.39：复制控件文本到剪贴板
                CharSequence t = node.getText();
                String text = t == null ? "" : t.toString();
                try {
                    android.content.ClipboardManager cm =
                            (android.content.ClipboardManager) appContext
                                    .getSystemService(Context.CLIPBOARD_SERVICE);
                    cm.setPrimaryClip(android.content.ClipData.newPlainText(
                            "zdjl", text));
                } catch (Throwable ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "ScriptEngine Throwable: " + ignored);
        }
                return "已复制" + (text.isEmpty() ? "（控件无文本）"
                        : "「" + brief(text) + "」");
            }
            case 6: { // v2.24.39：跳转节点（跳到目标步骤，targetIndex 1-based）
                int t = action.getTargetIndex();
                nodeJumpTo = t;
                return t > 0 ? "跳转到第 " + t + " 步" : "继续下一步";
            }
            case 7: { // v2.24.39：跳转任务（停止当前，启动目标任务）
                jumpToScript(action.getText2());
                return "跳转任务：" + (action.getText2() == null
                        ? "（未设置）" : action.getText2());
            }
            case 8: { // v2.24.39：结束任务
                toast("任务已结束（控件识别「结束任务」）");
                stopAll();
                return "已结束任务";
            }
            case 9: // v2.24.39：跳转下一个节点（顺序继续，等价默认行为）
                return "继续下一个节点";
            case 10: { // v2.24.39：点击后跳节点
                android.graphics.Rect rb = new android.graphics.Rect();
                node.getBoundsInScreen(rb);
                EventBus.post(new AppEvents.ClickDot(rb.centerX(), rb.centerY()));
                service.click(rb.centerX(), rb.centerY(), null);
                int t = action.getTargetIndex();
                nodeJumpTo = t;
                return "已点击并跳转第 " + t + " 步";
            }
            case 11: { // v2.24.39：点击后跳任务
                android.graphics.Rect rb = new android.graphics.Rect();
                node.getBoundsInScreen(rb);
                EventBus.post(new AppEvents.ClickDot(rb.centerX(), rb.centerY()));
                service.click(rb.centerX(), rb.centerY(), null);
                jumpToScript(action.getText2());
                return "已点击，跳转任务：" + (action.getText2() == null
                        ? "（未设置）" : action.getText2());
            }
            case 12: { // v2.24.42：控件信息给变量（ID/描述/类名/全部）
                String var = action.getText2() == null
                        ? "" : action.getText2().trim();
                if (var.isEmpty()) {
                    return "未设置变量名";
                }
                String id = node.getViewIdResourceName();
                CharSequence desc = node.getContentDescription();
                CharSequence cls = node.getClassName();
                String idS = id == null ? "" : id;
                String descS = desc == null ? "" : desc.toString();
                String clsS = cls == null ? "" : cls.toString();
                String val;
                switch (Math.max(0, Math.min(3, action.getNodeProp()))) {
                    case 0:
                        val = idS;
                        break;
                    case 1:
                        val = descS;
                        break;
                    case 2:
                        val = clsS;
                        break;
                    default:
                        val = "id=" + idS + "|desc=" + descS
                                + "|cls=" + clsS;
                        break;
                }
                vars.put(var, val);
                return val.isEmpty()
                        ? "控件无该属性，已存空值→" + var
                        : "信息(" + brief(val) + ")→" + var;
            }
            case 0:
            default: { // 点击元素（v2.24.27：点击方式/按压时长/随机偏移可配）
                android.graphics.Rect jb = new android.graphics.Rect();
                node.getBoundsInScreen(jb);
                // 随机偏移：在半径 nodeJitter 内随机取点，并夹在控件 bounds 内
                int jit = Math.max(0, action.getNodeJitter());
                int[] c = ZdjlAccessibilityService.centerOf(node);
                if (jit > 0) {
                    c[0] += (int) ((Math.random() * 2 - 1) * jit);
                    c[1] += (int) ((Math.random() * 2 - 1) * jit);
                    c[0] = Math.max(jb.left + 1, Math.min(jb.right - 1, c[0]));
                    c[1] = Math.max(jb.top + 1, Math.min(jb.bottom - 1, c[1]));
                }
                // v2.24.44：相对定位（锚点偏移）——点控件旁边的位置
                int adir = action.getNodeAnchorDir();
                int adist = Math.max(0, action.getNodeAnchorDist());
                if (adir > 0 && adist > 0) {
                    int acx = jb.centerX();
                    int acy = jb.centerY();
                    android.util.DisplayMetrics dm =
                            appContext.getResources().getDisplayMetrics();
                    int nx;
                    int ny;
                    if (adir == 1) {
                        nx = jb.left - adist;
                        ny = acy;
                    } else if (adir == 2) {
                        nx = jb.right + adist;
                        ny = acy;
                    } else if (adir == 3) {
                        nx = acx;
                        ny = jb.top - adist;
                    } else {
                        nx = acx;
                        ny = jb.bottom + adist;
                    }
                    c[0] = Math.max(0, Math.min(dm.widthPixels - 1, nx));
                    c[1] = Math.max(0, Math.min(dm.heightPixels - 1, ny));
                }
                int mode = action.getNodeClickMode();
                // v2.24.43：节点运行次数（1=单次，-1=无限直到脚本停止）
                int runs = action.getNodeRunCount();
                boolean runInf = runs < 0;
                if (runs == 0) {
                    runs = 1;
                }
                long press0 = action.getNodePressMs() > 0
                        ? action.getNodePressMs() : 80;
                long gMin = action.getNodeDblGapMs() > 0
                        ? action.getNodeDblGapMs() : 100;
                long gMax = Math.max(action.getNodeDblGapMax(), 0);
                if (runs > 1 || runInf) {
                    // 重复执行：只重复动作不重找控件；失败中断；间隔支持区间随机
                    EventBus.post(new AppEvents.ClickDot(c[0], c[1]));
                    final int fMode = mode;
                    final long fPress = press0;
                    final int fTaps = Math.max(1, Math.min(5,
                            action.getNodeTapCount()));
                    final ZdjlAccessibilityService fSvc = service;
                    final android.view.accessibility.AccessibilityNodeInfo
                            fNode = node;
                    final Action fAct = action;
                    final int[] remain = {runInf ? -1 : runs};
                    final boolean inf = runInf;
                    final int fRuns = runs;
                    Runnable[] step = new Runnable[1];
                    step[0] = () -> {
                        if (stopped || script == null) {
                            return;
                        }
                        boolean ok = nodeClickOnce(fAct, fNode, fSvc,
                                c, fMode, fPress, fTaps, gMin, gMax);
                        if (!ok) {
                            markFailed(fAct, "点击元素失败");
                            toast("重复执行第 "
                                    + (inf ? "?" : (fRuns - remain[0] + 1))
                                    + " 次失败，已中断");
                            return;
                        }
                        if (inf || --remain[0] > 0) {
                            long d = Math.max(30,
                                    randRange((int) gMin, (int) gMax));
                            handler.postDelayed(step[0], d);
                        }
                    };
                    step[0].run();
                    return "重复执行" + (runInf ? "（无限）" : " ×" + runs)
                            + "(" + c[0] + "," + c[1] + ")";
                }
                if (mode == 1) {
                    // 直接点击：仅 ACTION_CLICK（被遮挡也能点，但易被检测）
                    if (node.performAction(
                            android.view.accessibility
                                    .AccessibilityNodeInfo.ACTION_CLICK)) {
                        EventBus.post(new AppEvents.ClickDot(c[0], c[1]));
                        return "已直接点击控件";
                    }
                    return "直接点击失败（控件不支持 ACTION_CLICK）";
                }
                long press = action.getNodePressMs() > 0
                        ? action.getNodePressMs() : 80;
                if (mode == 5) {
                    // v2.24.36：蓝牙 HID 点击（ESP32 模拟真触摸屏，零注入标记）
                    EventBus.post(new AppEvents.ClickDot(c[0], c[1]));
                    int taps = Math.max(1, Math.min(5,
                            action.getNodeTapCount()));
                    long gap = Math.max(30, randRange(
                            action.getNodeDblGapMs(),
                            action.getNodeDblGapMax()));
                    boolean ok = true;
                    for (int ti = 0; ti < taps && ok; ti++) {
                        if (ti > 0) {
                            try {
                                Thread.sleep(gap);
                            } catch (InterruptedException ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "ScriptEngine InterruptedException: " + ignored);
        }
                        }
                        ok = com.zdjl.auto.ble.BleHidTouch.click(
                                c[0], c[1], (int) press);
                    }
                    if (ok) {
                        return "已蓝牙HID点击(" + c[0] + "," + c[1] + ")"
                                + (taps > 1 ? " ×" + taps : "");
                    }
                    // 未连接时尝试自动重连，本次回退手势
                    com.zdjl.auto.ble.BleHidTouch.connect(appContext);
                    toast("蓝牙 HID 未连接，请在设置页连接 ZDJL-Touch，回退手势点击");
                }
                if (mode == 4) {
                    // v2.24.34：Shizuku 注入点击（shell uid，可带压力/触点大小）
                    EventBus.post(new AppEvents.ClickDot(c[0], c[1]));
                    float pressure = action.getNodePressure() > 0
                            ? Math.min(100, action.getNodePressure()) / 100f : 0.7f;
                    float tsize = action.getNodeTouchSize() > 0
                            ? Math.min(100, action.getNodeTouchSize()) / 100f : 0.15f;
                    com.zdjl.auto.shizuku.ShizukuClick.ensure(appContext);
                    // 连击：1~5 次（2=双击），间隔复用双击间隔（默认 100ms）
                    int taps = Math.max(1, Math.min(5,
                            action.getNodeTapCount()));
                    long gap = Math.max(30, randRange(
                            action.getNodeDblGapMs(),
                            action.getNodeDblGapMax()));
                    boolean ok = true;
                    for (int ti = 0; ti < taps && ok; ti++) {
                        if (ti > 0) {
                            try {
                                Thread.sleep(gap);
                            } catch (InterruptedException ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "ScriptEngine InterruptedException: " + ignored);
        }
                        }
                        ok = com.zdjl.auto.shizuku.ShizukuClick.click(
                                c[0], c[1], pressure, tsize, (int) press);
                    }
                    if (ok) {
                        return "已注入点击(" + c[0] + "," + c[1]
                                + ") 压力" + (int) (pressure * 100) + "%"
                                + (taps > 1 ? " ×" + taps : "");
                    }
                    toast("Shizuku 未就绪：" + com.zdjl.auto.shizuku
                            .ShizukuClick.hint() + "，回退手势点击");
                }
                if (mode == 3) {
                    // 双击：两次快速手势点击（间隔可配，默认 100ms）
                    EventBus.post(new AppEvents.ClickDot(c[0], c[1]));
                    service.click(c[0], c[1], null);
                    long gap = Math.max(30, randRange(
                            action.getNodeDblGapMs(),
                            action.getNodeDblGapMax()));
                    handler.postDelayed(() ->
                            service.click(c[0], c[1], null), gap);
                    return "已双击(" + c[0] + "," + c[1] + ")";
                }
                if (mode == 2) {
                    // 手势点击：可配按压时长（模拟真人按下-抬起）
                    EventBus.post(new AppEvents.ClickDot(c[0], c[1]));
                    if (press > 120) {
                        service.longClick(c[0], c[1], press, null);
                        return "已手势点击(" + c[0] + "," + c[1]
                                + ") 按压" + press + "ms";
                    }
                    service.click(c[0], c[1], null);
                    return "已手势点击(" + c[0] + "," + c[1] + ")";
                }
                // 自动（默认）：优先 ACTION_CLICK，失败退手势点击
                EventBus.post(new AppEvents.ClickDot(c[0], c[1]));
                if (node.performAction(
                        android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK)) {
                    return "已点击控件";
                }
                EventBus.post(new AppEvents.ClickDot(c[0], c[1]));
                service.click(c[0], c[1], null);
                return "已手势点击(" + c[0] + "," + c[1] + ")";
            }
        }
    }

    /** v2.25.2 配置预览用：当前引擎变量快照（无实例则空表）。 */
    public static Map<String, String> engineVarsSnapshot() {
        return instance == null
                ? new HashMap<>() : instance.getVarsSnapshot();
    }

    /** 写入变量（v2.24.78 起公开：HTTP/scheme 外部调用传参使用）。 */
    public static void setVar(String name, String value) {
        if (instance != null && name != null && !name.isEmpty()) {
            instance.vars.put(name, value);
            instance.saveVarsPersistent();
        }
    }

    // ------------------------------------------------ 持久化变量（v2.24.98）

    /** 变量持久化文件：应用私有目录，随运行结束与外部写入落盘。 */
    private java.io.File varsFile() {
        return new java.io.File(appContext.getFilesDir(), "engine_vars.json");
    }

    /**
     * P1 性能：变量落盘去抖。
     * 原实现任何一次写变量都同步全量序列化+写文件——循环脚本「逐行递进」
     * 每行落盘一次，一秒能触发十几轮完整 JSON 序列化 + 磁盘写。
     * 现改为：标记脏 + 2 秒去抖，实际写盘挪到 IO 线程；
     * 任务结束等需要"立即持久化"的场景调 saveVarsPersistentNow()。
     */
    private volatile boolean varsDirty;
    private boolean varsFlushPending;

    private void saveVarsPersistent() {
        varsDirty = true;
        if (varsFlushPending) {
            return;
        }
        varsFlushPending = true;
        handler.postDelayed(() -> {
            varsFlushPending = false;
            if (varsDirty) {
                saveVarsPersistentNow();
            }
        }, 2000);
    }

    /** 把当前变量表整体落盘（静默，失败不影响运行），同步执行。 */
    private void saveVarsPersistentNow() {
        final org.json.JSONObject o = new org.json.JSONObject();
        synchronized (VARS_LOCK) {
            varsDirty = false;
            try {
                for (java.util.Map.Entry<String, String> e : vars.entrySet()) {
                    // v2.35.3 临时变量仅本次运行，不落盘
                    if (ephemeralVars.contains(e.getKey())) {
                        continue;
                    }
                    o.put(e.getKey(), e.getValue() == null ? "" : e.getValue());
                }
            } catch (org.json.JSONException je) {
                android.util.Log.w("ZdjlIgnored",
                        "ScriptEngine JSONException: " + je);
            }
        }
        // P1 性能：序列化在锁内取快照，磁盘写在 IO 线程，主线程零阻塞
        TaskRunner.io(() -> {
            // S-A2：变量可能含账号/API Key，Keystore AES/GCM 加密落盘
            if (!com.zdjl.auto.util.VarCipher.write(varsFile(), o.toString())) {
                android.util.Log.w("ZdjlIgnored", "vars 加密写盘失败");
                // v2.37.59：按用户要求取消「变量保存失败」toast，仅留日志
            }
        });
    }


    // ------------------------------------------------ 健壮性：心跳自检

    private static final long HEARTBEAT_MS = 5 * 60_000L;
    private static final long STALL_MS = 15 * 60_000L;
    private volatile long lastProgressAt;
    private String lastProgressNode = "";
    /** 心跳任务的稳定引用（方法引用每次生成新对象，撤销必须用同一实例）。 */
    private Runnable heartbeatTask;

    /** 每 5 分钟自检一次：15 分钟无节点推进 → 写运行日志留痕。 */
    private void heartbeatCheck() {
        if (stopped || script == null || paused) {
            return;
        }
        long idle = System.currentTimeMillis() - lastProgressAt;
        if (idle > STALL_MS) {
            RunLog.log("⚠ 疑似卡住：" + idle / 60000 + " 分钟无节点推进"
                    + "（最后节点：" + lastProgressNode + "，"
                    + index + "/" + actions.size() + "）");
            lastProgressAt = System.currentTimeMillis(); // 避免每 5 分钟重复刷
        }
        handler.postDelayed(this::heartbeatCheck, HEARTBEAT_MS);
    }

    /** 启动新任务前加载上次落盘的变量（无文件或解析失败则从空表开始）。 */
    private void loadVarsPersistent() {
        synchronized (this) {
            vars.clear();
            // v2.35.0 先载入跨脚本共享的全局变量（「g.」前缀）
            try {
                for (java.util.Map.Entry<String, ?> e
                        : globalPrefs().getAll().entrySet()) {
                    if (e.getKey().startsWith("g.")) {
                        vars.put(e.getKey(),
                                e.getValue() == null ? "" : e.getValue().toString());
                    }
                }
            } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "ScriptEngine Exception: " + ignored);
        }
            try {
                java.io.File f = varsFile();
                if (!f.isFile()) {
                    return;
                }
                // S-A2：读加密文件（兼容旧明文，解密后自动迁移——下次落盘即密文）
                String json = com.zdjl.auto.util.VarCipher.read(f);
                if (json == null) {
                    return;
                }
                org.json.JSONObject o = new org.json.JSONObject(json);
                java.util.Iterator<String> it = o.keys();
                while (it.hasNext()) {
                    String k = it.next();
                    vars.put(k, o.optString(k, ""));
                }
            } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "ScriptEngine Exception: " + ignored);
        }
        }
    }

    // v2.24.81 外部调用 /status 用：运行状态查询
    public static boolean isBusy() {
        return instance != null && instance.script != null;
    }

    public static String currentScriptName() {
        return instance != null && instance.script != null
                ? instance.script.getName() : "";
    }

    public static int queueCount() {
        return instance == null ? 0 : instance.queue.size();
    }

    /**
     * v2.24.44：取缓存的命中节点。校验：同窗口 + refresh 存活 + bounds
     * 有效 + 主特征文本仍吻合（不吻合回退全屏搜，绝不误用错节点）。
     */
    private android.view.accessibility.AccessibilityNodeInfo getCachedNode(
            Action action, String value) {
        try {
            int key = System.identityHashCode(action);
            Object[] e = nodeMatchCache.get(key);
            if (e == null) {
                return null;
            }
            ZdjlAccessibilityService service = ZdjlAccessibilityService.get();
            android.view.accessibility.AccessibilityNodeInfo root =
                    service == null ? null : service.getRootInActiveWindow();
            if (root == null || root.getWindowId() != (Integer) e[1]) {
                nodeMatchCache.remove(key);
                return null;
            }
            android.view.accessibility.AccessibilityNodeInfo n =
                    (android.view.accessibility.AccessibilityNodeInfo) e[0];
            if (!n.refresh()) {
                nodeMatchCache.remove(key);
                return null;
            }
            android.graphics.Rect r = new android.graphics.Rect();
            n.getBoundsInScreen(r);
            if (r.isEmpty()) {
                nodeMatchCache.remove(key);
                return null;
            }
            if (value != null && !value.isEmpty()) {
                String t = n.getText() == null ? ""
                        : n.getText().toString();
                String d = n.getContentDescription() == null ? ""
                        : n.getContentDescription().toString();
                String idr = n.getViewIdResourceName() == null ? ""
                        : n.getViewIdResourceName();
                String cls = n.getClassName() == null ? ""
                        : n.getClassName().toString();
                if (!t.contains(value) && !d.contains(value)
                        && !idr.contains(value) && !cls.contains(value)) {
                    nodeMatchCache.remove(key);
                    return null;
                }
            }
            return n;
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * v2.24.43：单次点击动作（供「节点运行次数」重复链调用）。
     * taps>1 时内部连击；间隔支持区间随机。
     *
     * @return false=失败（外层中断剩余次数并触发失败逻辑）
     */
    private boolean nodeClickOnce(Action action,
            android.view.accessibility.AccessibilityNodeInfo node,
            ZdjlAccessibilityService service, int[] c, int mode,
            long press, int taps, long gapMin, long gapMax) {
        if (node != null) {
            android.graphics.Rect nodeRect = new android.graphics.Rect();
            node.getBoundsInScreen(nodeRect);
            RunFeedback.showTargetArea(appContext, nodeRect);
        }
        EventBus.post(new AppEvents.ClickDot(c[0], c[1]));
        switch (mode) {
            case 1:
                return node.performAction(
                        android.view.accessibility
                                .AccessibilityNodeInfo.ACTION_CLICK);
            case 4: {
                float pressure = action.getNodePressure() > 0
                        ? Math.min(100, action.getNodePressure()) / 100f
                        : 0.7f;
                float tsize = action.getNodeTouchSize() > 0
                        ? Math.min(100, action.getNodeTouchSize()) / 100f
                        : 0.15f;
                com.zdjl.auto.shizuku.ShizukuClick.ensure(appContext);
                boolean ok = true;
                for (int ti = 0; ti < taps && ok; ti++) {
                    if (ti > 0) {
                        try {
                            Thread.sleep(Math.max(30, randRange(
                                    (int) gapMin, (int) gapMax)));
                        } catch (InterruptedException ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "ScriptEngine InterruptedException: " + ignored);
        }
                    }
                    ok = com.zdjl.auto.shizuku.ShizukuClick.click(
                            c[0], c[1], pressure, tsize, (int) press);
                }
                return ok;
            }
            case 5: {
                boolean ok = true;
                for (int ti = 0; ti < taps && ok; ti++) {
                    if (ti > 0) {
                        try {
                            Thread.sleep(Math.max(30, randRange(
                                    (int) gapMin, (int) gapMax)));
                        } catch (InterruptedException ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "ScriptEngine InterruptedException: " + ignored);
        }
                    }
                    ok = com.zdjl.auto.ble.BleHidTouch.click(
                            c[0], c[1], (int) press);
                }
                return ok;
            }
            case 3:
                service.click(c[0], c[1], null);
                handler.postDelayed(() ->
                        service.click(c[0], c[1], null),
                        Math.max(30, randRange(
                                (int) gapMin, (int) gapMax)));
                return true;
            case 2:
                if (press > 120) {
                    service.longClick(c[0], c[1], press, null);
                } else {
                    service.click(c[0], c[1], null);
                }
                return true;
            default:
                if (node.performAction(
                        android.view.accessibility
                                .AccessibilityNodeInfo.ACTION_CLICK)) {
                    return true;
                }
                service.click(c[0], c[1], null);
                return true;
        }
    }

    /**
     * v2.24.39：跳转任务——按脚本名查找并启动目标任务（start 内部会
     * stopAll 停掉当前脚本）。找不到时提示并保持当前脚本继续。
     */
    private void jumpToScript(String name) {
        String n = name == null ? "" : name.trim();
        if (n.isEmpty()) {
            toast("跳转任务未设置目标任务名");
            return;
        }
        com.zdjl.auto.util.TaskRunner.run(
                () -> com.zdjl.auto.data.ScriptRepository
                        .get(appContext).getAllScripts(),
                list -> {
                    for (com.zdjl.auto.model.Script s : list) {
                        if (n.equals(s.getName())) {
                            ScriptEngine.get(appContext).start(s, null);
                            return;
                        }
                    }
                    toast("未找到任务「" + n + "」，当前脚本继续");
                });
    }

    // ------------------------------------------------------------ 图片识别（FIND_IMAGE）
    // v2.5.0 全量重做：执行逻辑已迁移到 ImageFindEngine（自包含状态机），
    // 模板存取迁到 TemplateStore，诊断存证迁到 ImageDiag。
    // 本类只保留一个薄入口，负责把节点配置翻译成引擎请求。

    /**
     * 图片识别节点入口：组装请求交给 {@link ImageFindEngine}，
     * 引擎在主线程回调 onDone（命中/超时/失败都会回调一次）。
     */
    private void findImageAndAct(Action action, Runnable onDone) {
        String path = action.getText() == null ? "" : action.getText().trim();
        android.graphics.Rect region = null;
        if (action.getX1() > 0 || action.getY1() > 0
                || action.getX2() > 0 || action.getY2() > 0) {
            region = new android.graphics.Rect(action.getX1(), action.getY1(),
                    action.getX2(), action.getY2());
        }
        ImageFindEngine.Request imgRq = new ImageFindEngine.Request(
                appContext,
                path,
                region,
                action.getSimilarity(),
                action.getDuration(),
                action.getNodeAction(),
                action.getText2(),
                onDone,
                () -> stopped || script == null,
                action.getMatchType(),
                action.getNodeIndex(),
                action.getPickList(),
                new ImageFilter.Config(action.getFilterDenoise(),
                        action.getFilterContrast(), action.isFilterInvert(),
                        action.getFilterThreshold(), action.getFilterChannel(),
                        action.getFilterBandLo(), action.getFilterBandHi(),
                        action.isFilterEdge(), action.getFilterMask()),
                action.isFilterMultiScale());
        imgRq.onFail = () -> markFailed(action, "图片识别失败/超时");
        // v2.24.51：多模板组 / 等待消失 / 命中随机偏移
        String extra = action.getTplExtra();
        if (extra != null && !extra.trim().isEmpty()) {
            java.util.List<String> ps = new java.util.ArrayList<>();
            for (String p : extra.split("[,，]+")) {
                if (!p.trim().isEmpty()) {
                    ps.add(p.trim());
                }
            }
            if (!ps.isEmpty()) {
                imgRq.tplPaths = ps.toArray(new String[0]);
            }
        }
        imgRq.waitGone = action.isImgWaitGone();
        imgRq.randOffset = action.isImgRandOffset();
        imgRq.matchMode = action.getImgMatchMode();
        imgRq.gatePkg = action.getImgGatePkg();
        imgRq.tplScales = action.isImgTplScales();
        imgRq.quiet = action.isImgQuiet();
        ImageFindEngine.find(imgRq);
    }

    // ------------------------------------------------------------ 找字点击（OCR_FIND）
    // v2.24.66：文字版图片识别——找目标文字并点击其坐标框。

    /** 找字点击节点入口：组装请求交给 {@link OcrFindEngine}。 */
    private void ocrFindAndAct(Action action, Runnable onDone) {
        OcrFindEngine.Request rq = new OcrFindEngine.Request(appContext);
        rq.target = interpolate(
                action.getText() == null ? "" : action.getText().trim());
        rq.matchMode = Math.max(0, Math.min(2, action.getMatchType()));
        rq.multi = Math.max(0, Math.min(3, action.getOcrMulti()));
        rq.nth = Math.max(1, action.getNodeIndex());
        rq.coordVar = action.getNodeAction() == 1
                && action.getText2() != null ? action.getText2().trim() : "";
        // v2.24.74 区域变量化：regionVar 变量里存 "l,t,r,b" 时优先使用
        rq.region = resolveRegionVar(action.getRegionVar());
        if (rq.region == null && (action.getX1() > 0 || action.getY1() > 0
                || action.getX2() > 0 || action.getY2() > 0)) {
            rq.region = new android.graphics.Rect(action.getX1(),
                    action.getY1(), action.getX2(), action.getY2());
        }
        // v2.24.70 Paddle 首次推理较慢，默认超时放宽到 15s
        rq.timeoutMs = action.getDuration() > 0 ? action.getDuration()
                : (Math.max(0, Math.min(2, action.getOcrEngine())) == 2
                ? 15000 : 5000);
        rq.waitGone = action.isOcrWaitGone();
        rq.randOffset = action.isImgRandOffset();
        rq.confPct = action.getOcrConf();
        rq.keep = Math.max(0, Math.min(2, action.getOcrKeep()));
        rq.engine = Math.max(0, Math.min(3, action.getOcrEngine()));
        // v2.24.74 点击方式扩展 + 结果动作
        rq.clickMode = Math.max(0, Math.min(2, action.getOcrAct()));
        rq.shareMask = Math.max(0, action.getOcrShare());
        rq.filters = new ImageFilter.Config(action.getFilterDenoise(),
                action.getFilterContrast(), action.isFilterInvert(),
                action.getFilterThreshold(), action.getFilterChannel(),
                action.getFilterBandLo(), action.getFilterBandHi(),
                action.isFilterEdge(), action.getFilterMask());
        rq.onDone = onDone;
        rq.onFail = () -> markFailed(action, "找字识别失败/超时");
        rq.isCancelled = () -> stopped || script == null;
        OcrFindEngine.find(rq);
    }

    private void toast(String msg) {
        // v2.35.38 修复：后台线程直接 Toast 会抛异常被吞掉 → 统一切回主线程
        if (handler != null) {
            handler.post(() -> Toast.makeText(appContext, msg,
                    Toast.LENGTH_SHORT).show());
        } else {
            Toast.makeText(appContext, msg, Toast.LENGTH_SHORT).show();
        }
    }

    /**
     * v2.24.74 区域变量化：从变量表读 "l,t,r,b"（支持中英文逗号），
     * 返回识别区域；变量不存在/格式非法返回 null（回退到节点自带区域）。
     */
    private android.graphics.Rect resolveRegionVar(String name) {
        if (name == null || name.trim().isEmpty()) {
            return null;
        }
        Object v = vars.get(name.trim());
        if (v == null) {
            return null;
        }
        try {
            String[] p = v.toString().trim().split("[,，]");
            if (p.length < 4) {
                return null;
            }
            int l = (int) Double.parseDouble(p[0].trim());
            int t = (int) Double.parseDouble(p[1].trim());
            int r = (int) Double.parseDouble(p[2].trim());
            int b = (int) Double.parseDouble(p[3].trim());
            if (r < l) {
                int tmp = l;
                l = r;
                r = tmp;
            }
            if (b < t) {
                int tmp = t;
                t = b;
                b = tmp;
            }
            return new android.graphics.Rect(l, t, r, b);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * OCR 文字识别节点（v2.13.0）：截屏裁剪识别区域，ML Kit 中文模型识别，
     * 全文存入 text 指定的变量；识别到空且未超时则每 500ms 重试。
     */
    private void executeOcr(Action action, Runnable onDone) {
        final String varName = action.getText() == null
                ? "" : action.getText().trim();
        final long deadline = System.currentTimeMillis()
                + (action.getDuration() > 0 ? action.getDuration()
                : (Math.max(0, Math.min(2, action.getOcrEngine())) == 2
                ? 15000 : 5000));
        TaskRunner.io(() -> ocrAttempt(action, varName, deadline, onDone));
    }

    private void ocrAttempt(Action action, String varName,
            long deadline, Runnable onDone) {
        // v2.24.68 云端引擎出错时置位，停止重试（防烧额度）
        final boolean[] cloudErr = {false};
        if (stopped || script == null) {
            return;
        }
        final long t0 = System.currentTimeMillis();
        String text = null;
        android.graphics.Bitmap screen = null;
        try {
            screen = ScreenCapture.freshCapture(appContext);
            if (screen == null) {
                throw new IllegalStateException(
                        ScreenCapture.lastCaptureError != null
                                ? ScreenCapture.lastCaptureError
                                : "屏幕采集未就绪");
            }
            // 识别区域（全 0 = 全屏）；屏幕坐标按 帧/屏 分辨率比换算
            int l = 0;
            int t = 0;
            int r = screen.getWidth();
            int b = screen.getHeight();
            // v2.24.74 区域变量化：regionVar 变量存 "l,t,r,b" 时优先使用
            android.graphics.Rect rvRaw = resolveRegionVar(
                    action.getRegionVar());
            if (rvRaw != null || action.getX1() > 0 || action.getY1() > 0
                    || action.getX2() > 0 || action.getY2() > 0) {
            android.util.DisplayMetrics dm = appContext.getResources()
                    .getDisplayMetrics();
            float kx = screen.getWidth() / (float) dm.widthPixels;
            float ky = screen.getHeight() / (float) dm.heightPixels;
            if (rvRaw != null) {
                l = Math.max(0, Math.min(screen.getWidth() - 2,
                        Math.round(rvRaw.left * kx)));
                t = Math.max(0, Math.min(screen.getHeight() - 2,
                        Math.round(rvRaw.top * ky)));
                r = Math.min(screen.getWidth(),
                        Math.max(l + 2, Math.round(rvRaw.right * kx)));
                b = Math.min(screen.getHeight(),
                        Math.max(t + 2, Math.round(rvRaw.bottom * ky)));
            } else {
                l = Math.max(0, Math.min(screen.getWidth() - 2,
                        Math.round(action.getX1() * kx)));
                t = Math.max(0, Math.min(screen.getHeight() - 2,
                        Math.round(action.getY1() * ky)));
                r = Math.min(screen.getWidth(),
                        Math.max(l + 2, Math.round(action.getX2() * kx)));
                b = Math.min(screen.getHeight(),
                        Math.max(t + 2, Math.round(action.getY2() * ky)));
            }
            }
            android.graphics.Bitmap crop = android.graphics.Bitmap
                    .createBitmap(screen, l, t, r - l, b - t);
            // v2.24.68 引擎选择：1=百度云 2=Paddle 3=数字专用（失败不重试）
            java.util.List<OcrCore.Line> lines;
            if (action.getOcrEngine() == 1) {
                lines = BaiduOcrClient.recognize(appContext, crop);
            } else if (action.getOcrEngine() == 2) {
                lines = PaddleOcrEngine.recognize(appContext, crop,
                        action.getOcrConf(), action.getOcrKeep());
            } else if (action.getOcrEngine() == 3) {
                lines = PaddleOcrEngine.recognizeDigits(appContext, crop,
                        action.getOcrConf(), 1);
            } else {
                // v2.24.66 增强：小字放大 → 滤镜预处理 → 带置信度过滤的行级识别
                android.graphics.Bitmap up = OcrCore.upscaleSmall(crop);
                android.graphics.Bitmap pre = OcrCore.preprocess(up,
                        new ImageFilter.Config(action.getFilterDenoise(),
                                action.getFilterContrast(),
                                action.isFilterInvert(),
                                action.getFilterThreshold(),
                                action.getFilterChannel(),
                                action.getFilterBandLo(),
                                action.getFilterBandHi(),
                                action.isFilterEdge(),
                                action.getFilterMask()));
                lines = OcrCore.recognize(pre, action.getOcrConf(),
                        action.getOcrKeep());
                if (pre != up && pre != crop) {
                    pre.recycle();
                }
                if (up != crop) {
                    up.recycle();
                }
            }
            // 按行提取：0=全文，≥1=只取第 N 行（超出行数存空串）
            int lineN = action.getOcrLineN();
            if (lineN >= 1) {
                text = lines.size() >= lineN
                        ? lines.get(lineN - 1).text : "";
            } else {
                text = OcrCore.joinLines(lines);
            }
        } catch (Throwable e) {
            text = null;
            // 云端/重模型引擎出错不再重试（计费/耗时），直接走超时收尾
            if (action.getOcrEngine() >= 1) {
                cloudErr[0] = true;
            }
            if (System.currentTimeMillis() >= deadline) {
                final String err = e.getMessage();
                handler.post(() -> toast("文字识别失败："
                        + (err == null ? "未知错误" : err)));
            }
        } finally {
            if (screen != null) {
                screen.recycle();
            }
        }
        // v2.24.74 识别变化触发：开启后与上次识别结果相同视为未命中，
        // 继续重试直到文字变化或超时（上次结果记在内部变量里）
        if (action.getOcrChange() == 1 && text != null) {
            String cur = text.trim();
            if (!cur.isEmpty()) {
                String prevKey = "\u0001ocrPrev:"
                        + (varName.isEmpty() ? "@" : varName);
                String prev = String.valueOf(vars.get(prevKey));
                if (vars.get(prevKey) != null && cur.equals(prev)) {
                    text = null;
                } else {
                    vars.put(prevKey, cur);
                }
            }
        }
        final boolean empty = text == null || text.trim().isEmpty();
        if (empty && !cloudErr[0]
                && System.currentTimeMillis() < deadline) {
            // 未识别到文字且未超时：500ms 后重试（等页面加载出内容）
            handler.postDelayed(() -> TaskRunner.io(() ->
                    ocrAttempt(action, varName, deadline, onDone)), 500);
            return;
        }
        final String result = empty ? "" : text.trim();
        if (!varName.isEmpty()) {
            vars.put(varName, result);
        }
        // v2.15.0 正则提取（v2.24.74 多正则）：text2 存正则，text3 存变量名。
        // text2 支持多行（每行一个正则），text3 支持逗号/分号分隔多个变量名，
        // 一一对应，各自存第 1 个捕获组（无分组取整个匹配）；
        // 单行单变量保持原语义。未命中/正则非法存空串，不中断脚本。
        final String regexRaw = interpolate(
                action.getText2() == null ? "" : action.getText2());
        final String extractVarRaw = action.getText3() == null
                ? "" : action.getText3().trim();
        String extractedAll = null;
        if (!regexRaw.trim().isEmpty() && !extractVarRaw.isEmpty()
                && !empty) {
            String[] regs = regexRaw.split("\n");
            String[] evars = extractVarRaw.split("[,，;；]");
            StringBuilder got = new StringBuilder();
            for (int i = 0; i < regs.length; i++) {
                String re = regs[i].trim();
                if (re.isEmpty()) {
                    continue;
                }
                String ev;
                if (evars.length == 1) {
                    ev = evars[0].trim();
                } else if (i < evars.length) {
                    ev = evars[i].trim();
                } else {
                    break;
                }
                if (ev.isEmpty()) {
                    continue;
                }
                String ex = "";
                try {
                    java.util.regex.Matcher m = java.util.regex.Pattern
                            .compile(re).matcher(result);
                    if (m.find()) {
                        ex = m.groupCount() >= 1 ? m.group(1) : m.group();
                        if (ex == null) {
                            ex = "";
                        }
                    }
                } catch (Exception e) {
                    final String err = e.getMessage();
                    handler.post(() -> toast("正则提取失败："
                            + (err == null ? "表达式无效" : err)));
                    ex = "";
                }
                vars.put(ev, ex);
                if (got.length() > 0) {
                    got.append("、");
                }
                got.append(ex).append("→").append(ev);
            }
            if (got.length() > 0) {
                extractedAll = got.toString();
            }
        }
        final String extracted = extractedAll;
        // v2.24.74 识别日志 + 结果动作（剪贴板/通知）
        final int engIdx = Math.max(0, Math.min(3,
                action.getOcrEngine()));
        final String regStr = action.getRegionVar() != null
                && !action.getRegionVar().trim().isEmpty()
                ? "{{" + action.getRegionVar().trim() + "}"
                : action.getX1() <= 0 && action.getY1() <= 0
                && action.getX2() <= 0 && action.getY2() <= 0
                ? "全屏" : action.getX1() + "," + action.getY1()
                + "," + action.getX2() + "," + action.getY2();
        TaskRunner.io(() -> com.zdjl.auto.util.OcrLog.log(appContext,
                engIdx, "文字识别", regStr,
                System.currentTimeMillis() - t0,
                empty ? "（未识别到" + (action.getOcrChange() == 1
                        ? "变化）" : "）") : result));
        handler.post(() -> {
            // v2.24.21：超时仍未识别到文字 → 触发失败后钩子
            if (empty) {
                markFailed(action, "文字识别超时：未识别到文字");
            }
            String shared = empty ? ""
                    : com.zdjl.auto.util.OcrLog.applyShare(appContext,
                    action.getOcrShare(), result);
            toast(empty ? "文字识别：未识别到文字"
                    + (action.getOcrChange() == 1
                    ? "（等待变化或超时）" : "")
                    : "文字识别：已存入「"
                    + (varName.isEmpty() ? "(未设变量)" : varName) + "」"
                    + result.length() + " 字" + shared
                    + (extracted != null ? "，提取 " + extracted : ""));
            handler.post(onDone);
        });
    }

    /**
     * 颜色识别节点入口（v2.9.0）：text 存色值，similarity 复用为容差，
     * 多目标策略复用 matchType/nodeIndex。
     */
    private void findColorAndAct(Action action, Runnable onDone) {
        int color = ColorFindEngine.parseColor(action.getText());
        if (color < 0) {
            toastLong("颜色识别：节点未设置颜色（进配置对话框点「选取颜色」）");
            handler.postDelayed(onDone, 100);
            return;
        }
        android.graphics.Rect region = null;
        if (action.getX1() > 0 || action.getY1() > 0
                || action.getX2() > 0 || action.getY2() > 0) {
            region = new android.graphics.Rect(action.getX1(), action.getY1(),
                    action.getX2(), action.getY2());
        }
        ColorFindEngine.Request colRq = new ColorFindEngine.Request(
                appContext,
                color,
                region,
                action.getSimilarity() > 0 ? action.getSimilarity() : 30,
                action.getDuration(),
                action.getNodeAction(),
                action.getText2(),
                onDone,
                () -> stopped || script == null,
                action.getMatchType(),
                action.getNodeIndex(),
                action.getFilterBandLo() > 0 ? action.getFilterBandLo() : 0,
                action.getFilterBandHi() > 0 ? action.getFilterBandHi() : -1,
                parsePickList(action.getPickList()));
        colRq.onFail = () -> markFailed(action, "颜色识别失败/超时");
        ColorFindEngine.find(colRq);
    }

    /** 解析自选序号表 "1,3,5" → [1,3,5]（空/非法返回 null）。 */
    private static java.util.List<Integer> parsePickList(String s) {
        if (s == null || s.trim().isEmpty()) {
            return null;
        }
        java.util.List<Integer> out = new java.util.ArrayList<>();
        for (String part : s.split("[,，、\\s]+")) {
            try {
                int n = Integer.parseInt(part.trim());
                if (n >= 1) {
                    out.add(n);
                }
            } catch (NumberFormatException ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "ScriptEngine NumberFormatException: " + ignored);
        }
        }
        return out.isEmpty() ? null : out;
    }

    /** v2.37.141「任务详细日志」：关闭时只保留任务开始/结束等关键行。 */
    private void detailLog(String msg) {
        if (com.zdjl.auto.util.FeatureSettings.isDetailLogEnabled(appContext)) {
            RunLog.log(msg);
        }
    }

    /** 长时 toast：诊断信息字符多，短 toast 看不全。 */
    private void toastLong(String msg) {
        if (handler != null) {
            handler.post(() -> Toast.makeText(appContext, msg,
                    Toast.LENGTH_LONG).show());
        } else {
            Toast.makeText(appContext, msg, Toast.LENGTH_LONG).show();
        }
    }

    private static String brief(String s) {
        if (s == null) {
            return "";
        }
        return s.length() > 10 ? s.substring(0, 10) + "…" : s;
    }

    private static String matchTypeName(int matchType) {
        return matchType >= 0 && matchType < com.zdjl.auto.model.Action.MATCH_TYPES.length
                ? com.zdjl.auto.model.Action.MATCH_TYPES[matchType]
                : "特征";
    }

    // ------------------------------------------------------------ 多点触控（MULTI_TOUCH, v2.15.0）

    /**
     * 双指并行手势：op 存手势类型（0=捏合 1=张开 2=双指滑动 3=双击）。
     * x1,y1 中心坐标；text 间距/距离 px；text2 滑动方向（上下左右）；duration 总时长。
     */
    private void executeMultiTouch(Action action, Runnable onDone) {
        final ZdjlAccessibilityService service = ZdjlAccessibilityService.get();
        if (service == null) {
            finishWith(ExecutionLog.STATUS_FAILED);
            return;
        }
        int cx = action.getX1();
        int cy = action.getY1();
        if (cx <= 0 || cy <= 0) {
            toastLong("多点触控：请先在配置里设置中心坐标");
            handler.postDelayed(onDone, 100);
            return;
        }
        final long dur = Math.max(80, action.getDuration() > 0 ? action.getDuration() : 500);
        int dist = 0;
        try {
            dist = Integer.parseInt(interpolate(
                    action.getText() == null ? "" : action.getText()).trim());
        } catch (NumberFormatException ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "ScriptEngine NumberFormatException: " + ignored);
        }
        final int gap = dist;
        final int gesture = action.getOp();
        final String dir = interpolate(
                action.getText2() == null ? "" : action.getText2()).trim();

        if (gesture == 3) { // 双击：两指点距默认 160px，两次并行点按间隔 120ms
            final int d2 = gap > 0 ? gap : 160;
            Runnable tapOnce = () -> {
                List<int[]> strokes = new ArrayList<>();
                strokes.add(new int[]{cx - d2 / 2, cy, cx - d2 / 2, cy});
                strokes.add(new int[]{cx + d2 / 2, cy, cx + d2 / 2, cy});
                service.dispatchMulti(strokes, 60, null);
            };
            tapOnce.run();
            handler.postDelayed(tapOnce::run, 120);
            handler.postDelayed(onDone, 120 + 600);
            return;
        }

        List<int[]> strokes = new ArrayList<>();
        if (gesture == 0 || gesture == 1) { // 捏合 / 张开（水平相向 / 相背）
            int startGap = gesture == 0 ? (gap > 0 ? gap : 400) : 100;
            int endGap = gesture == 0 ? 100 : (gap > 0 ? gap : 400);
            int sy = cy;
            strokes.add(new int[]{cx - startGap / 2, sy, cx - endGap / 2, sy});
            strokes.add(new int[]{cx + startGap / 2, sy, cx + endGap / 2, sy});
        } else { // 双指滑动（垂直排列两点，同向滑动 dir 方向 dist 距离）
            int len = gap > 0 ? gap : 400;
            int dx = 0;
            int dy = 0;
            if (dir.contains("左")) {
                dx = -len;
            } else if (dir.contains("右") || dir.isEmpty()) {
                dx = len;
            } else if (dir.contains("上")) {
                dy = -len;
            } else if (dir.contains("下")) {
                dy = len;
            }
            if (dx != 0) {
                strokes.add(new int[]{cx, cy - 50, cx + dx, cy - 50 + dy});
                strokes.add(new int[]{cx, cy + 50, cx + dx, cy + 50 + dy});
            } else {
                strokes.add(new int[]{cx - 50, cy, cx - 50 + dx, cy + dy});
                strokes.add(new int[]{cx + 50, cy, cx + 50 + dx, cy + dy});
            }
        }
        service.dispatchMulti(strokes, dur, ok -> {
                    if (!ok) markFailed(action, "多点触控手势执行失败");
                    advanceOnce(onDone);
                });
        postDoneFallback(onDone, dur + 800);
    }

    /**
     * v2.34.9 多指点击：text 每指 "x,y"(按) 或 "x,y>x2,y2"(滑)，';' 分隔。
     * op=1 错峰（每指随机延迟 0~50ms）；targetIndex=分组数（1=全同时），
     * nodeIndex=组间隔 ms；duration/text3=按压时长下限/上限（0=固定）。
     * 每指坐标带 ±3px 随机抖动拟人化；连击次数/间隔区间随机。
     */
    private void executeMultiClick(Action action, Runnable onDone) {
        ZdjlAccessibilityService service = ZdjlAccessibilityService.get();
        if (service == null) {
            markFailed(action, "无障碍服务未连接");
            handler.post(onDone);
            return;
        }
        final int[] scr = service.getRealScreenSize();
        java.util.ArrayList<int[]> fingers = new java.util.ArrayList<>();
        String rawPts = action.getText();
        if (rawPts != null && rawPts.contains(",")) {
            for (String p : rawPts.split(";")) {
                if (p.trim().isEmpty()) {
                    continue;
                }
                boolean sw = p.contains(">");
                String start = sw ? p.split(">")[0] : p;
                String end = sw ? p.split(">")[1] : null;
                String[] xy = start.trim().split(",");
                if (xy.length < 2) {
                    continue;
                }
                try {
                    int x2 = Integer.parseInt(xy[0].trim());
                    int y2 = Integer.parseInt(xy[1].trim());
                    if (end != null) {
                        String[] exy = end.trim().split(",");
                        if (exy.length >= 2) {
                            // 滑动：x1,y1 存起点，x2,y2 存终点
                            fingers.add(new int[]{x2, y2,
                                    Integer.parseInt(exy[0].trim()),
                                    Integer.parseInt(exy[1].trim())});
                            continue;
                        }
                    }
                    fingers.add(new int[]{x2, y2, x2, y2});
                } catch (NumberFormatException ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "ScriptEngine NumberFormatException: " + ignored);
        }
            }
        }
        if (fingers.isEmpty()) {
            toastLong("多指点击：请先添加手指坐标（每行一根手指）");
            handler.postDelayed(onDone, 100);
            return;
        }
        // 分组：chunks 依次按下，组内同时
        int groups = Math.max(1, Math.min(9, action.getTargetIndex() > 0
                ? action.getTargetIndex() : 1));
        int per = (int) Math.ceil((double) fingers.size() / groups);
        int groupGap = action.getNodeIndex() > 0
                ? action.getNodeIndex() : 300;
        boolean stagger = action.getOp() == 1;
        int pressMin = Math.max(30, action.getDuration() > 0
                ? (int) Math.min(action.getDuration(), 3000) : 60);
        int pressMax = 0;
        try {
            pressMax = Integer.parseInt(action.getText3() == null
                    ? "" : action.getText3().trim());
        } catch (NumberFormatException ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "ScriptEngine NumberFormatException: " + ignored);
        }
        final int fPressMax = pressMax >= pressMin
                ? Math.min(pressMax, 3000) : pressMin;
        final int tapMin = Math.max(1, Math.min(9,
                action.getNodeTapCount()));
        final int tapMax = Math.max(tapMin,
                Math.min(9, action.getNodeTapCountMax()));
        final int gapMin = Math.max(30, action.getNodeDblGapMs() > 0
                ? action.getNodeDblGapMs() : 100);
        final int gapMax = Math.max(action.getNodeDblGapMax(), gapMin);
        final ZdjlAccessibilityService fSvc = service;
        final java.util.List<int[]> fFingers = fingers;
        final int fGroups = groups;
        final int fPer = per;
        final int fGroupGap = groupGap;
        final boolean fStagger = stagger;
        final int[] ci = {0};
        final int[] cnt = {randRange(tapMin, tapMax)};
        Runnable[] step = new Runnable[1];
        step[0] = () -> {
            if (stopped || script == null) {
                return;
            }
            int press = pressMin + randRange(0, fPressMax - pressMin);
            java.util.Random rnd = new java.util.Random();
            // 逐组派发：每组一次 dispatchMultiDelayed（组内带错峰延迟）
            for (int g = 0; g * fPer < fFingers.size(); g++) {
                java.util.List<int[]> strokes =
                        new java.util.ArrayList<>();
                java.util.List<Long> delays = new java.util.ArrayList<>();
                for (int i = g * fPer; i < fFingers.size()
                        && i < (g + 1) * fPer; i++) {
                    int[] f = fFingers.get(i);
                    // ±3px 拟人抖动
                    int jx1 = f[0] + randRange(-3, 3);
                    int jy1 = f[1] + randRange(-3, 3);
                    int jx2 = (f[2] != f[0] || f[3] != f[1])
                            ? f[2] + randRange(-3, 3) : jx1;
                    int jy2 = (f[2] != f[0] || f[3] != f[1])
                            ? f[3] + randRange(-3, 3) : jy1;
                    jx1 = Math.max(0, Math.min(scr[0] - 1, jx1));
                    jy1 = Math.max(0, Math.min(scr[1] - 1, jy1));
                    jx2 = Math.max(0, Math.min(scr[0] - 1, jx2));
                    jy2 = Math.max(0, Math.min(scr[1] - 1, jy2));
                    strokes.add(new int[]{jx1, jy1, jx2, jy2});
                    delays.add((long) (fStagger ? rnd.nextInt(50) : 0));
                    final int fx = jx1;
                    final int fy = jy1;
                    final long dOff = g * (long) fGroupGap
                            + delays.get(delays.size() - 1);
                    handler.postDelayed(() -> EventBus.post(
                            new AppEvents.ClickDot(fx, fy)), dOff);
                }
                final java.util.List<int[]> gStrokes = strokes;
                final long[] gDelays = new long[delays.size()];
                for (int i = 0; i < delays.size(); i++) {
                    gDelays[i] = delays.get(i);
                }
                handler.postDelayed(() -> fSvc.dispatchMultiDelayed(
                        gStrokes, gDelays, press, ok -> {
                    if (!ok) {
                        markFailed(action, "多指点击手势执行失败");
                    }
                }), g * (long) fGroupGap);
            }
            ci[0]++;
            if (ci[0] >= cnt[0]) {
                advanceOnce(onDone);
                return;
            }
            handler.postDelayed(step[0],
                    randRange(gapMin, gapMax)
                            + (long) (fGroups - 1) * fGroupGap + press);
        };
        step[0].run();
        postDoneFallback(onDone, (long) cnt[0]
                * (gapMax + (long) fGroups * fGroupGap + fPressMax) + 1200);
    }

    // ------------------------------------------------------------ 列表操作（LIST_OP, v2.15.0）

    /**
     * 列表操作：列表 = 用分隔符（text3，默认英文逗号）连接的字符串。
     * op：0=拆分取项(nodeIndex 第 N 项) 1=计数 2=随机取一项 3=追加 4=拼接。
     */
    private void executeListOp(Action action) {
        String sep = interpolate(action.getText3() == null ? "" : action.getText3());
        if (sep.isEmpty()) {
            sep = ",";
        }
        final String src = interpolate(action.getText() == null ? "" : action.getText());
        int li = action.getOp();
        String outVar = action.getText2() == null ? "" : action.getText2().trim();

        if (li == 3) { // 追加：text 为变量名，text2 为要追加的值，结果写回该变量
            String name = src.trim();
            if (name.isEmpty()) {
                toastLong("列表追加：请填写目标变量名");
                return;
            }
            String cur = vars.containsKey(name) ? vars.get(name) : "";
            String addVal = interpolate(action.getText2() == null ? "" : action.getText2());
            String next = cur.isEmpty() ? addVal : cur + sep + addVal;
            vars.put(name, next);
            logVarChange(name, cur, next);
            toast("列表追加 → " + name + "（现 " + splitList(next, sep).length + " 项）");
            return;
        }

        // v2.35.0 字典写入：text=字典变量名，pickList=键，text2=值（格式 k=v,k=v）
        if (li == 6) {
            String name = src.trim();
            String key = interpolate(action.getPickList() == null
                    ? "" : action.getPickList()).trim();
            String val = interpolate(action.getText2() == null
                    ? "" : action.getText2());
            if (name.isEmpty() || key.isEmpty()) {
                toastLong("字典写入：请填写字典变量名和键");
                return;
            }
            String old = vars.get(name) == null ? "" : vars.get(name);
            StringBuilder sb = new StringBuilder();
            boolean replaced = false;
            for (String it : old.split(",")) {
                if (it.trim().isEmpty()) {
                    continue;
                }
                int eq = it.indexOf('=');
                String k = eq > 0 ? it.substring(0, eq).trim() : it.trim();
                if (k.equals(key)) {
                    if (sb.length() > 0) {
                        sb.append(',');
                    }
                    sb.append(key).append('=').append(val);
                    replaced = true;
                } else {
                    if (sb.length() > 0) {
                        sb.append(',');
                    }
                    sb.append(it);
                }
            }
            if (!replaced) {
                if (sb.length() > 0) {
                    sb.append(',');
                }
                sb.append(key).append('=').append(val);
            }
            String oldD = vars.get(name);
            vars.put(name, sb.toString());
            logVarChange(name, oldD, sb.toString());
            toast("字典写入 → " + name + "[" + key + "]=" + brief(val));
            return;
        }

        if (li == 8) { // v2.35.2 拆分到多项：text=来源，text2=变量前缀，写 前缀1..N
            String prefix = outVar;
            if (prefix.isEmpty()) {
                toastLong("拆分到多项：请填写变量前缀");
                return;
            }
            String[] its = splitList(src, sep);
            int n = Math.min(its.length, 100);
            for (int i = 0; i < n; i++) {
                logVarChange(prefix + (i + 1), vars.get(prefix + (i + 1)), its[i]);
                vars.put(prefix + (i + 1), its[i]);
            }
            toast("拆分到多项 → " + prefix + "1 ~ " + prefix + n
                    + "（共 " + its.length + " 项" + (its.length > 100 ? "，超出 100 截断" : "") + "）");
            return;
        }

        if (li == 18) { // v2.35.5 字典删除键：text=字典变量名，pickList=键（原地修改）
            String name = src.trim();
            String key = interpolate(action.getPickList() == null
                    ? "" : action.getPickList()).trim();
            if (name.isEmpty() || key.isEmpty()) {
                toastLong("字典删除键：请填写字典变量名和键");
                return;
            }
            String old = vars.get(name) == null ? "" : vars.get(name);
            StringBuilder sb = new StringBuilder();
            boolean removed = false;
            for (String it : old.split(",")) {
                if (it.trim().isEmpty()) {
                    continue;
                }
                int eq = it.indexOf('=');
                String k = eq > 0 ? it.substring(0, eq).trim() : it.trim();
                if (k.equals(key)) {
                    removed = true;
                    continue;
                }
                if (sb.length() > 0) {
                    sb.append(',');
                }
                sb.append(it);
            }
            vars.put(name, sb.toString());
            logVarChange(name, old, sb.toString());
            toast(removed ? "字典删除键 → " + name + "[" + key + "] 已删除"
                    : "字典删除键：未找到键「" + key + "」");
            return;
        }

        if (li == 25) { // v2.35.6 清空字典：text=字典变量名（原地清空）
            String name = src.trim();
            if (name.isEmpty()) {
                toastLong("清空字典：请填写字典变量名");
                return;
            }
            String old = vars.get(name) == null ? "" : vars.get(name);
            vars.put(name, "");
            logVarChange(name, old, "");
            toast("清空字典 → " + name + "（原 " + old.split(",").length + " 项）");
            return;
        }

        if (outVar.isEmpty()) {
            toastLong("列表操作：请填写结果变量名");
            return;
        }
        String[] items = splitList(src, sep);
        String result;
        switch (li) {
            case 0: { // 拆分取项（1-based）
                int idx = Math.max(1, action.getNodeIndex());
                result = idx <= items.length ? items[idx - 1] : "";
                if (idx > items.length) {
                    toast("列表取项：第 " + idx + " 项超出范围（共 " + items.length + " 项），存空");
                }
                break;
            }
            case 1: // 计数
                result = String.valueOf(items.length);
                break;
            case 2: // 随机取一项
                result = items.length == 0 ? "" : items[
                        (int) (Math.random() * items.length)];
                break;
            case 5: { // v2.35.0 字典取值：src "k=v,k=v"，pickList=键
                String key = interpolate(action.getPickList() == null
                        ? "" : action.getPickList()).trim();
                result = "";
                for (String it : items) {
                    int eq = it.indexOf('=');
                    if (eq > 0 && it.substring(0, eq).trim().equals(key)) {
                        result = it.substring(eq + 1);
                        break;
                    }
                }
                break;
            }
            case 7: { // v2.35.0 CSV取值：src=CSV文本，pickList="行,列"（1-based）
                String rc = interpolate(action.getPickList() == null
                        ? "" : action.getPickList()).trim();
                result = "";
                try {
                    String[] rc2 = rc.split("[,，]");
                    int r = Integer.parseInt(rc2[0].trim());
                    int c = rc2.length > 1
                            ? Integer.parseInt(rc2[1].trim()) : 1;
                    String[] rows = src.split("\n");
                    if (r >= 1 && r <= rows.length) {
                        String[] cells = rows[r - 1]
                                .split(java.util.regex.Pattern.quote(sep));
                        result = c >= 1 && c <= cells.length
                                ? cells[c - 1].trim() : "";
                    }
                } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "ScriptEngine Exception: " + ignored);
        }
                break;
            }
            case 4: { // 拼接：去空项重新连接
                StringBuilder sb = new StringBuilder();
                for (String it : items) {
                    if (it == null || it.isEmpty()) {
                        continue;
                    }
                    if (sb.length() > 0) {
                        sb.append(sep);
                    }
                    sb.append(it);
                }
                result = sb.toString();
                break;
            }
            case 9: { // v2.35.5 移除索引项（nodeIndex 1-based）
                int ridx = Math.max(1, action.getNodeIndex());
                StringBuilder sb = new StringBuilder();
                for (int i2 = 0; i2 < items.length; i2++) {
                    if (i2 == ridx - 1) {
                        continue;
                    }
                    if (sb.length() > 0) {
                        sb.append(sep);
                    }
                    sb.append(items[i2]);
                }
                result = sb.toString();
                if (ridx > items.length) {
                    toast("移除索引项：第 " + ridx + " 项超出范围（共 "
                            + items.length + " 项）");
                }
                break;
            }
            case 10: { // v2.35.5 移除指定值（第一个匹配）
                String tgt = interpolate(action.getPickList() == null
                        ? "" : action.getPickList()).trim();
                StringBuilder sb = new StringBuilder();
                boolean rm = false;
                for (String it : items) {
                    if (!rm && it.equals(tgt)) {
                        rm = true;
                        continue;
                    }
                    if (sb.length() > 0) {
                        sb.append(sep);
                    }
                    sb.append(it);
                }
                result = sb.toString();
                if (!rm) {
                    toast("移除指定值：未找到「" + tgt + "」");
                }
                break;
            }
            case 11: { // v2.35.5 是否包含：pickList=目标值，结果 是/否
                String tgt = interpolate(action.getPickList() == null
                        ? "" : action.getPickList()).trim();
                boolean has = false;
                for (String it : items) {
                    if (it.equals(tgt)) {
                        has = true;
                        break;
                    }
                }
                result = has ? "是" : "否";
                break;
            }
            case 12: { // v2.35.5 元素索引：第一个匹配位置（1-based，未找到=0）
                String tgt = interpolate(action.getPickList() == null
                        ? "" : action.getPickList()).trim();
                int f = 0;
                for (int i2 = 0; i2 < items.length; i2++) {
                    if (items[i2].equals(tgt)) {
                        f = i2 + 1;
                        break;
                    }
                }
                result = String.valueOf(f);
                break;
            }
            case 13: { // v2.35.5 排序：全为数字按数值升序，否则字典序
                java.util.List<String> ls = new java.util.ArrayList<>(
                        java.util.Arrays.asList(items));
                boolean num = items.length > 0;
                for (String it : items) {
                    try {
                        Double.parseDouble(it);
                    } catch (NumberFormatException e) {
                        num = false;
                        break;
                    }
                }
                if (num) {
                    java.util.Collections.sort(ls, (x, y) -> Double.compare(
                            Double.parseDouble(x), Double.parseDouble(y)));
                } else {
                    java.util.Collections.sort(ls);
                }
                StringBuilder sb = new StringBuilder();
                for (String it : ls) {
                    if (sb.length() > 0) {
                        sb.append(sep);
                    }
                    sb.append(it);
                }
                result = sb.toString();
                break;
            }
            case 14: { // v2.35.5 翻转
                StringBuilder sb = new StringBuilder();
                for (int i2 = items.length - 1; i2 >= 0; i2--) {
                    if (sb.length() > 0) {
                        sb.append(sep);
                    }
                    sb.append(items[i2]);
                }
                result = sb.toString();
                break;
            }
            case 15: { // v2.35.5 取子列表：pickList=起,止（1-based 含端点）
                String rc = interpolate(action.getPickList() == null
                        ? "" : action.getPickList()).trim();
                String[] rc2 = rc.split("[,，]");
                int a2 = rc2.length > 0 ? Integer.parseInt(rc2[0].trim()) : 1;
                int b2 = rc2.length > 1 ? Integer.parseInt(rc2[1].trim())
                        : items.length;
                a2 = Math.max(1, a2);
                b2 = Math.min(items.length, b2);
                StringBuilder sb = new StringBuilder();
                for (int i2 = a2 - 1; i2 < b2; i2++) {
                    if (sb.length() > 0) {
                        sb.append(sep);
                    }
                    sb.append(items[i2]);
                }
                result = sb.toString();
                break;
            }
            case 16: { // v2.35.5 去重（保留首次出现）
                StringBuilder sb = new StringBuilder();
                java.util.Set<String> seen = new java.util.HashSet<>();
                for (String it : items) {
                    if (seen.add(it)) {
                        if (sb.length() > 0) {
                            sb.append(sep);
                        }
                        sb.append(it);
                    }
                }
                result = sb.toString();
                break;
            }
            case 17: // v2.35.5 清空
                result = "";
                break;
            case 19: { // v2.35.5 字典取所有键/值：pickList 填 键 或 值（默认键）
                boolean keys = !"值".equals(interpolate(
                        action.getPickList() == null ? "" : action.getPickList())
                        .trim());
                StringBuilder sb = new StringBuilder();
                for (String it : items) {
                    int eq = it.indexOf('=');
                    if (eq <= 0) {
                        continue;
                    }
                    if (sb.length() > 0) {
                        sb.append(sep);
                    }
                    sb.append(keys ? it.substring(0, eq) : it.substring(eq + 1));
                }
                result = sb.toString();
                break;
            }
            case 20: { // v2.35.6 字典长度
                int n = 0;
                for (String it : items) {
                    if (it.indexOf('=') > 0) {
                        n++;
                    }
                }
                result = String.valueOf(n);
                break;
            }
            case 21:  // v2.35.6 字典是否为空 → 是/否
                result = src.trim().isEmpty() ? "是" : "否";
                break;
            case 22: { // v2.35.6 是否包含键：pickList=键 → 是/否
                String key = interpolate(action.getPickList() == null
                        ? "" : action.getPickList()).trim();
                boolean has = false;
                for (String it : items) {
                    int eq = it.indexOf('=');
                    if (eq > 0 && it.substring(0, eq).trim().equals(key)) {
                        has = true;
                        break;
                    }
                }
                result = has ? "是" : "否";
                break;
            }
            case 23: { // v2.35.6 是否包含值：pickList=值 → 是/否
                String val = interpolate(action.getPickList() == null
                        ? "" : action.getPickList()).trim();
                boolean has = false;
                for (String it : items) {
                    int eq = it.indexOf('=');
                    if (eq > 0 && it.substring(eq + 1).trim().equals(val)) {
                        has = true;
                        break;
                    }
                }
                result = has ? "是" : "否";
                break;
            }
            case 24: { // v2.35.6 字典拼接：pickList=第二个字典（变量名），键相同以来源优先
                String other = vars.get(interpolate(action.getPickList() == null
                        ? "" : action.getPickList()).trim());
                if (other == null) {
                    other = "";
                }
                java.util.LinkedHashMap<String, String> map =
                        new java.util.LinkedHashMap<>();
                for (String it : items) {
                    int eq = it.indexOf('=');
                    if (eq > 0) {
                        map.putIfAbsent(it.substring(0, eq).trim(),
                                it.substring(eq + 1));
                    }
                }
                for (String it : other.split(",")) {
                    int eq = it.indexOf('=');
                    if (eq > 0) {
                        map.putIfAbsent(it.substring(0, eq).trim(),
                                it.substring(eq + 1));
                    }
                }
                StringBuilder sb = new StringBuilder();
                for (java.util.Map.Entry<String, String> e2 : map.entrySet()) {
                    if (sb.length() > 0) {
                        sb.append(',');
                    }
                    sb.append(e2.getKey()).append('=').append(e2.getValue());
                }
                result = sb.toString();
                break;
            }
            default:
                result = "";
                break;
        }
        logVarChange(outVar, vars.get(outVar), result);
        vars.put(outVar, result);
        toast("列表" + (li >= 0 && li < Action.LIST_OPS.length ? Action.LIST_OPS[li] : "操作")
                + " → " + outVar + " = " + brief(result));
    }

    /** 按分隔符拆分列表字符串；空串返回 0 项数组（不产生占位空项）。 */
    private static String[] splitList(String src, String sep) {
        if (src == null || src.isEmpty()) {
            return new String[0];
        }
        String[] raw = src.split(java.util.regex.Pattern.quote(sep));
        List<String> out = new ArrayList<>();
        for (String s : raw) {
            out.add(s == null ? "" : s.trim());
        }
        return out.toArray(new String[0]);
    }


    // ------------------------------------------------------------ 公式求值（CALC）

    /**
     * 公式求值：支持 {@code + - * / %}、括号、一元正负号，操作数为数字或
     * 插值后的变量值。运算符优先级按常规（括号 &gt; 一元 &gt; 乘除模 &gt; 加减）。
     *
     * <p>结果为整数时输出不带小数点；NaN/无穷/解析失败返回空串。
     */


    /** 尝试解析数字，失败返回 null。 */
    private static Double tryParse(String s) {
        try {
            return Double.parseDouble(s);
        } catch (Exception e) {
            return null;
        }
    }

    /** 加减层。 */


    /** 乘除模层。 */


    /** 因子层：括号、一元正负号或数字字面量。 */


    /**
     * 保证一次动作只推进一次索引。
     *
     * <p>手势完成回调与兜底计时器可能都触发，两处都调用本方法，先到者生效。
     */
    private void advanceOnce(Runnable onDone) {
        onDone.run();
    }

    /**
     * 手势回调在某些机型上可能不触发，这里挂一个兜底计时器。
     * 重复调用是安全的——外层的 {@code advanced} 标志保证索引只推进一次。
     */
    private void postDoneFallback(Runnable onDone, long millis) {
        handler.postDelayed(onDone, millis);
    }

    private void launchApp(String packageName, boolean shizuku) {
        if (TextUtils.isEmpty(packageName)) {
            return;
        }
        if (shizuku) {
            // v2.35.84 包名白名单：packageName 可能来自 {{变量}}
            if (!safePkg(packageName)) {
                Toast.makeText(appContext, "包名不合法，已拒绝启动：" + packageName,
                        Toast.LENGTH_LONG).show();
                return;
            }
            final String pkgArg = packageName.trim();
            // v2.25.7 Shizuku 启动：monkey 在 shell uid 下执行，
            // 不受 Android 10+ 后台启动 Activity 限制
            new Thread(() -> {
                int[] code = {-1};
                String out = runCmdSync("monkey -p " + pkgArg
                        + " -c android.intent.category.LAUNCHER 1",
                        2, 8000, code);
                if (code[0] != 0) {
                    handler.post(() -> Toast.makeText(appContext,
                            "Shizuku 启动失败：" + out.trim(),
                            Toast.LENGTH_LONG).show());
                }
            }).start();
            return;
        }
        try {
            Intent intent = appContext.getPackageManager()
                    .getLaunchIntentForPackage(packageName);
            if (intent != null) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                appContext.startActivity(intent);
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    /**
     * 关闭应用（免 root 方案）：先回桌面把目标应用切到后台，再延迟清理其
     * 后台进程。目标包名为空时关闭执行时的当前前台应用。
     */
    private void closeApp(String packageName, boolean shizuku) {
        // v2.25.8 Shizuku 关闭：am force-stop 在 shell uid 下执行，直接杀进程
        if (shizuku) {
            if (packageName == null || packageName.trim().isEmpty()) {
                ZdjlAccessibilityService svc0 = ZdjlAccessibilityService.get();
                packageName = svc0 == null ? "" : svc0.getForegroundPackage();
            }
            if (packageName == null || packageName.trim().isEmpty()) {
                return;
            }
            final String pkg = packageName.trim();
            if (!safePkg(pkg)) {
                Toast.makeText(appContext, "包名不合法，已拒绝关闭：" + pkg,
                        Toast.LENGTH_LONG).show();
                return;
            }
            new Thread(() -> {
                int[] code = {-1};
                String out = runCmdSync("am force-stop " + pkg, 2, 8000, code);
                if (code[0] != 0) {
                    handler.post(() -> Toast.makeText(appContext,
                            "Shizuku 关闭失败：" + out.trim(),
                            Toast.LENGTH_LONG).show());
                }
            }).start();
            return;
        }
        ZdjlAccessibilityService service = ZdjlAccessibilityService.get();
        String target = TextUtils.isEmpty(packageName) && service != null
                ? service.getForegroundPackage() : packageName;
        if (service != null) {
            // 回桌面，让目标应用退到后台（后台进程才允许被清理）
            service.pressHome();
        }
        if (TextUtils.isEmpty(target)
                || target.equals(appContext.getPackageName())) {
            // 无目标或目标是自己（悬浮窗/服务），不处理
            return;
        }
        // 等应用真正切到后台后再清理进程
        handler.postDelayed(() -> {
            try {
                android.app.ActivityManager am =
                        (android.app.ActivityManager) appContext
                                .getSystemService(
                                        android.content.Context.ACTIVITY_SERVICE);
                if (am != null) {
                    am.killBackgroundProcesses(target);
                }
            } catch (Exception e) {
                e.printStackTrace();
            }
        }, 600);
    }

    // -------------------------------------------------- v2.24.92 变量增强节点

    /** 系统信息采集：text2=类型关键字，返回对应值。 */
    private String collectSysInfo(String type) {
        try {
            android.content.Context ctx = appContext;
            switch (type) {
                case "电量":
                case "电池": {
                    android.content.Intent it = ctx.registerReceiver(null,
                            new android.content.IntentFilter(
                                    android.content.Intent.ACTION_BATTERY_CHANGED));
                    return it == null ? "" : String.valueOf(it.getIntExtra(
                            android.os.BatteryManager.EXTRA_LEVEL, -1) * 100
                            / Math.max(1, it.getIntExtra(
                            android.os.BatteryManager.EXTRA_SCALE, 100)));
                }
                case "电池温度": {
                    android.content.Intent it = ctx.registerReceiver(null,
                            new android.content.IntentFilter(
                                    android.content.Intent.ACTION_BATTERY_CHANGED));
                    return it == null ? "" : String.valueOf(
                            it.getIntExtra(
                                    android.os.BatteryManager.EXTRA_TEMPERATURE,
                                    0) / 10.0);
                }
                case "分辨率": {
                    android.util.DisplayMetrics dm = ctx.getResources()
                            .getDisplayMetrics();
                    return dm.widthPixels + "x" + dm.heightPixels;
                }
                case "包名":
                case "当前包名": {
                    return getForegroundPackageSafe();
                }
                case "前台应用":
                case "当前应用": {
                    String pkg = getForegroundPackageSafe();
                    if (pkg.isEmpty()) {
                        return "";
                    }
                    android.content.pm.PackageManager pm =
                            ctx.getPackageManager();
                    try {
                        return (String) pm.getApplicationLabel(
                                pm.getApplicationInfo(pkg, 0));
                    } catch (Exception e) {
                        return pkg;
                    }
                }
                case "音量": {
                    android.media.AudioManager am =
                            (android.media.AudioManager) ctx.getSystemService(
                                    android.content.Context.AUDIO_SERVICE);
                    return am == null ? "" : String.valueOf(
                            am.getStreamVolume(
                                    android.media.AudioManager.STREAM_MUSIC));
                }
                case "WiFi":
                case "SSID": {
                    android.net.wifi.WifiManager wm =
                            (android.net.wifi.WifiManager) ctx
                                    .getApplicationContext()
                                    .getSystemService(
                                            android.content.Context.WIFI_SERVICE);
                    if (wm == null) {
                        return "";
                    }
                    @SuppressWarnings("deprecation")
                    String ssid = wm.getConnectionInfo().getSSID();
                    return ssid == null ? ""
                            : ssid.replace("\"", "").trim();
                }
                case "IP":
                case "IP地址": {
                    java.util.Enumeration<java.net.NetworkInterface> nis =
                            java.net.NetworkInterface.getNetworkInterfaces();
                    while (nis != null && nis.hasMoreElements()) {
                        java.util.Enumeration<java.net.InetAddress> addrs =
                                nis.nextElement().getInetAddresses();
                        while (addrs.hasMoreElements()) {
                            java.net.InetAddress a = addrs.nextElement();
                            if (!a.isLoopbackAddress()
                                    && a instanceof java.net.Inet4Address) {
                                return a.getHostAddress();
                            }
                        }
                    }
                    return "";
                }
                default:
                    return "";
            }
        } catch (Exception e) {
            return "";
        }
    }

    private String getForegroundPackageSafe() {
        com.zdjl.auto.service.ZdjlAccessibilityService svc =
                com.zdjl.auto.service.ZdjlAccessibilityService.get();
        return svc == null ? "" : svc.getForegroundPackage() == null
                ? "" : svc.getForegroundPackage();
    }

    /** 时间格式化：timestamp=毫秒，week=星期几，其他/空=SimpleDateFormat。 */
    private String formatNow(String fmt) {
        java.util.Date now = new java.util.Date();
        if ("timestamp".equalsIgnoreCase(fmt)
                || "时间戳".equals(fmt)) {
            return String.valueOf(System.currentTimeMillis());
        }
        if ("week".equalsIgnoreCase(fmt) || "星期".equals(fmt)) {
            String[] weeks = {"星期一", "星期二", "星期三", "星期四",
                    "星期五", "星期六", "星期日"};
            java.util.Calendar c = java.util.Calendar.getInstance();
            int w = c.get(java.util.Calendar.DAY_OF_WEEK) - 1;
            if (w < 0) {
                w = 0;
            }
            return weeks[w];
        }
        return new java.text.SimpleDateFormat(
                fmt == null || fmt.isEmpty() ? "yyyy-MM-dd HH:mm:ss" : fmt,
                java.util.Locale.getDefault()).format(now);
    }

    /** 随机值生成：op 0=数字区间(x1~duration) 1=字符串(x1=长度) 2=列表随机。 */
    private String makeRandom(Action action) {
        java.util.Random r = new java.util.Random();
        switch (action.getOp()) {
            case 1: {
                int len = Math.max(1, action.getX1());
                String chars = "abcdefghijkmnpqrstuvwxyz"
                        + "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < len; i++) {
                    sb.append(chars.charAt(r.nextInt(chars.length())));
                }
                return sb.toString();
            }
            case 2: {
                String src = interpolate(action.getText2() == null ? ""
                        : action.getText2());
                String sep = action.getText3() == null
                        || action.getText3().isEmpty() ? "," : action.getText3();
                String[] items = src.split(java.util.regex.Pattern.quote(sep));
                return items.length == 0 ? "" : items[r.nextInt(items.length)]
                        .trim();
            }
            default: {
                int min = (int) action.getX1();
                int max = (int) action.getDuration();
                if (max < min) {
                    int t = min;
                    min = max;
                    max = t;
                }
                return String.valueOf(min == max ? min
                        : min + r.nextInt(max - min + 1));
            }
        }
    }

    /**
     * JSON 路径取值：路径形如 {@code a.b[0].c}，支持数组下标；
     * 根是数组时路径以 {@code [0].x} 开头。
     */
    /**
     * v2.24.99 Shell 命令执行（异步）：在子线程跑命令，结束后把
     * stdout+stderr 写入 text2 变量、退出码写入「text2+_code」。
     * op 1 用 su（root 设备）；duration 为超时毫秒（默认 15000）。
     */
    private void executeShell(Action action, Runnable onDone) {
        String cmd = interpolate(action.getText() == null
                ? "" : action.getText()).trim();
        if (cmd.isEmpty()) {
            handler.postDelayed(onDone, 50);
            return;
        }
        final String target = action.getText2() == null
                ? "" : action.getText2().trim();
        final long timeout = action.getDuration() > 0
                ? action.getDuration() : 15000L;
        // 整个执行+等待都放在子线程，结束后回主线程写变量并续跑，
        // 避免阻塞引擎 handler（主 looper）
        new Thread(() -> {
            int[] code = {-1};
            String result = runCmdSync(cmd, action.getOp(), timeout, code);
            if (!target.isEmpty()) {
                synchronized (ScriptEngine.this) {
                    // v2.25.2 输出写入模式：targetIndex 1=追加，0/其他=覆盖
                    if (action.getTargetIndex() == 1) {
                        String old = vars.get(target);
                        vars.put(target, old == null || old.isEmpty()
                                ? result : old + "\n" + result);
                    } else {
                        vars.put(target, result);
                    }
                    vars.put(target + "_code", String.valueOf(code[0]));
                }
            }
            // v2.25.2 失败动作：x1==1 且退出码非 0 → 停止脚本
            final boolean failStop = code[0] != 0 && action.getX1() == 1;
            final int failCode = code[0];
            handler.postDelayed(() -> {
                if (failStop) {
                    Toast.makeText(appContext, "Shell 命令失败（退出码 "
                            + failCode + "），脚本已停止", Toast.LENGTH_SHORT).show();
                    finishWith(ExecutionLog.STATUS_FAILED);
                } else {
                    onDone.run();
                }
            }, 50);
        }).start();
    }

    /**
     * v2.25.10 文字输入执行：
     * 定位（text3 目标控件文字 或 x1/y1 坐标）→ 点击聚焦 → 写入 → 回车。
     * op=1 走 Shizuku（input text / 剪贴板粘贴兜底）；
     * targetIndex bit0=追加到原文本、bit1=输入后回车；
     * duration=逐字符间隔毫秒（0=瞬间）；x2=焦点重试次数。
     */
    private void executeInput(Action action, Runnable onDone) {
        // v2.28.9 输入方式：targetIndex bit2-3 —— 0直接 1随机列表 2顺序列表；
        // 执行方式 op：0常规 1Shizuku 2剪贴板 3文件（文件=每次取下一行）
        int rawOp = action.getOp();
        int src = (action.getTargetIndex() >> 2) & 3;
        if (src > 2) {
            src = 0;
        }
        String text0;
        if (rawOp == 3) {
            String path = interpolate(action.getText() == null
                    ? "" : action.getText()).trim();
            // v2.30.2 行过滤：pickList 存正则，仅保留匹配的行
            java.util.List<String> lines = filterLines(
                    readTextLines(path),
                    action.getPickList());
            // v2.30.2 读取方式：bit4-6 —— 0循环 1取完 2随机 3整个文件 4指定行
            int fm = (action.getTargetIndex() >> 4) & 7;
            if (fm == 4) {
                // v2.29.4 指定行：text2=行号（支持 {{变量}}；last=最后一行；
                // v2.30.2 支持范围 3~10 取多行合并）
                String lnRaw = interpolate(action.getText2() == null
                        ? "" : action.getText2()).trim();
                if (lnRaw.matches("\\d+\\s*[~\\-]\\s*\\d+")) {
                    String[] parts = lnRaw.split("[~\\-]");
                    int lo = Integer.parseInt(parts[0].trim()) - 1;
                    int hi = Integer.parseInt(parts[1].trim());
                    lo = Math.max(0, lo);
                    hi = Math.min(hi, lines.size());
                    if (lo >= hi) {
                        handler.postDelayed(onDone, 50);
                        return;
                    }
                    StringBuilder rsb = new StringBuilder();
                    for (int ri = lo; ri < hi; ri++) {
                        if (ri > lo) {
                            rsb.append('\n');
                        }
                        rsb.append(lines.get(ri));
                    }
                    text0 = rsb.toString();
                } else {
                int li = -1;
                if (lnRaw.equalsIgnoreCase("last")
                        || lnRaw.equals("末") || lnRaw.equals("末行")) {
                    li = lines.size() - 1;
                } else {
                    try {
                        li = Integer.parseInt(lnRaw) - 1;
                    } catch (NumberFormatException ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "ScriptEngine NumberFormatException: " + ignored);
        }
                }
                if (li < 0 || li >= lines.size()) {
                    // 行号越界/无效：跳过该节点继续
                    handler.postDelayed(onDone, 50);
                    return;
                }
                text0 = lines.get(li);
                }
            } else if (fm == 3) {
                StringBuilder sb = new StringBuilder();
                for (int li = 0; li < lines.size(); li++) {
                    if (li > 0) {
                        sb.append('\n');
                    }
                    sb.append(lines.get(li));
                }
                text0 = sb.toString();
            } else if (fm == 2) {
                text0 = pickRandomLine(lines);
            } else if (fm == 1) {
                // 依次不循环：取完则跳过该节点继续
                String k = "zdjl_seq_" + Integer.toHexString(
                        ("file:" + path).hashCode());
                int idx = 0;
                String prev = vars.get(k);
                if (prev != null) {
                    try {
                        idx = Integer.parseInt(prev.trim());
                    } catch (NumberFormatException ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "ScriptEngine NumberFormatException: " + ignored);
        }
                }
                if (idx >= lines.size()) {
                    handler.postDelayed(onDone, 50);
                    return;
                }
                text0 = lines.get(idx);
                vars.put(k, String.valueOf(idx + 1));
                saveVarsPersistent();
                flushGlobalVars();
            } else {
                text0 = pickSeqLine(lines, "file:" + path);
            }
        } else if (src == 1) {
            text0 = pickRandomLine(filterLines(
                    splitLines(action.getText()), action.getPickList()));
        } else if (src == 2) {
            text0 = pickSeqLine(filterLines(
                    splitLines(action.getText()), action.getPickList()),
                    "seq:" + currentScriptName() + "|" + action.getText());
        } else {
            text0 = interpolate(action.getText() == null
                    ? "" : action.getText());
        }
        text0 = text0 == null ? "" : interpolate(text0);
        // v2.29.2：行内 \n 转义为真实换行（文件/列表单行表达多行文本）
        text0 = text0.replace("\\n", "\n");
        final String text = text0;
        ZdjlAccessibilityService svc = ZdjlAccessibilityService.get();
        if (svc == null) {
            InputHelper.inputText(appContext, text);
            handler.postDelayed(onDone, 100);
            return;
        }
        // v2.26.9：0=常规 1=Shizuku 2=剪贴板
        final int inputMode = action.getOp() == 1 ? 1
                : (action.getOp() == 2 ? 2 : 0);
        boolean append = (action.getTargetIndex() & 1) != 0;
        boolean enter = (action.getTargetIndex() & 2) != 0;
        // v2.26.7 间隔支持区间（text2 存 "50~150"）：逐字符随机化更真实
        long speedMin;
        long speedMax;
        String rng = action.getText2() == null ? "" : action.getText2().trim();
        if (rng.matches("\\d+\\s*[~\\-]\\s*\\d+")) {
            String[] parts = rng.split("[~\\-]");
            speedMin = Long.parseLong(parts[0].trim());
            speedMax = Long.parseLong(parts[1].trim());
        } else {
            speedMin = speedMax = Math.max(0, action.getDuration());
        }
        final long spMinF;
        final long spMaxF;
        if (speedMax < speedMin) {
            spMinF = speedMax;
            spMaxF = speedMin;
        } else {
            spMinF = speedMin;
            spMaxF = speedMax;
        }
        int retries = Math.max(0, action.getX2());
        android.view.accessibility.AccessibilityNodeInfo targetNode =
                locateTarget(svc, action);
        boolean locate0 = false;
        if (targetNode != null) {
            targetNode.performAction(
                    android.view.accessibility.AccessibilityNodeInfo
                            .ACTION_CLICK);
            locate0 = true;
        } else if (action.getX1() > 0 && action.getY1() > 0) {
            svc.click(action.getX1(), action.getY1(), null);
            locate0 = true;
        }
        handler.postDelayed(() -> inputAttempt(action, svc, text, inputMode,
                append, enter, spMinF, spMaxF, retries, 0, onDone),
                locate0 ? 600 : 100);
    }

    /**
     * v2.26.9 按目标控件文字定位节点：支持前缀指定第几个/最后一个——
     * "#3@文字"=第3个；"#last@文字"=最后一个；无前缀=首个。
     */
    private android.view.accessibility.AccessibilityNodeInfo locateTarget(
            ZdjlAccessibilityService svc, Action action) {
        String raw3 = interpolate(action.getText3() == null
                ? "" : action.getText3()).trim();
        if (raw3.isEmpty()) {
            return null;
        }
        int idx = 0;
        boolean last = false;
        String t = raw3;
        if (raw3.matches("#\\d+@.*")) {
            idx = Integer.parseInt(raw3.substring(1, raw3.indexOf('@')));
            t = raw3.substring(raw3.indexOf('@') + 1);
        } else if (raw3.startsWith("#last@")) {
            last = true;
            t = raw3.substring(6);
        }
        t = t.trim();
        if (t.isEmpty()) {
            return null;
        }
        // v2.28.0：支持 id:xxx 按控件 resource-id 定位（更稳，不受文案影响）
        java.util.List<android.view.accessibility.AccessibilityNodeInfo> ns =
                t.startsWith("id:")
                        ? svc.findByViewIdName(t.substring(3).trim())
                        : svc.findAllByText(t);
        if (ns == null || ns.isEmpty()) {
            return null;
        }
        return last ? ns.get(ns.size() - 1)
                : ns.get(Math.min(idx, ns.size() - 1));
    }

    /** v2.28.0 拆多行文本（每行一条，去空白，跳过空行）。 */
    private static java.util.List<String> splitLines(String s) {
        java.util.List<String> out = new java.util.ArrayList<>();
        if (s == null) {
            return out;
        }
        for (String l : s.split("\n")) {
            l = l.trim();
            if (!l.isEmpty()) {
                out.add(l);
            }
        }
        return out;
    }

    /** v2.28.0 随机取一条。 */
    private static String pickRandomLine(java.util.List<String> ls) {
        return ls.isEmpty() ? ""
                : ls.get((int) (Math.random() * ls.size()));
    }

    /** v2.28.0 顺序取一条：用持久化变量记住游标，每次运行取下一条。 */
    /** v2.30.2 行过滤：正则非空时仅保留匹配的行（非法正则原样返回）。 */
    private java.util.List<String> filterLines(
            java.util.List<String> ls, String regex) {
        if (regex == null || regex.trim().isEmpty() || ls == null) {
            return ls;
        }
        try {
            java.util.regex.Pattern p =
                    java.util.regex.Pattern.compile(regex.trim());
            java.util.List<String> out = new java.util.ArrayList<>();
            for (String l : ls) {
                if (p.matcher(l).find()) {
                    out.add(l);
                }
            }
            return out;
        } catch (Exception e) {
            return ls;
        }
    }

    private String pickSeqLine(java.util.List<String> ls, String key) {
        if (ls.isEmpty()) {
            return "";
        }
        String k = "zdjl_seq_" + Integer.toHexString(key.hashCode());
        int idx = 0;
        String prev = vars.get(k);
        if (prev != null) {
            try {
                idx = Integer.parseInt(prev.trim());
            } catch (NumberFormatException ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "ScriptEngine NumberFormatException: " + ignored);
        }
        }
        String line = ls.get(Math.abs(idx % ls.size()));
        vars.put(k, String.valueOf(idx + 1));
        saveVarsPersistent();
        flushGlobalVars();
        return line;
    }

    /** v2.28.0 读取文本文件的行（UTF-8，失败返回空表）。 */
    private static java.util.List<String> readTextLines(String path) {
        java.util.List<String> out = new java.util.ArrayList<>();
        try {
            java.io.BufferedReader r = new java.io.BufferedReader(
                    new java.io.InputStreamReader(
                            new java.io.FileInputStream(path), "UTF-8"));
            String l;
            while ((l = r.readLine()) != null) {
                l = l.trim();
                if (!l.isEmpty()) {
                    out.add(l);
                }
            }
            r.close();
        } catch (Throwable ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "ScriptEngine Throwable: " + ignored);
        }
        return out;
    }

    /**
     * v2.28.0 输入完成校验：覆盖模式下焦点框内容与预期不一致（忽略空格）
     * 时清空重写一次，最多两轮，然后正常续跑。
     */
    private void verifyThenFinish(ZdjlAccessibilityService svc,
            String expected, boolean append, boolean enter,
            Runnable onDone, int pass) {
        handler.postDelayed(() -> {
            if (append) {
                finishInput(enter, false, expected, svc, onDone);
                return;
            }
            String cur = svc.getFocusedText();
            String want = expected.replace(" ", "");
            String got = cur == null ? "" : cur.toString().replace(" ", "");
            if (!got.equals(want) && pass < 2) {
                // 输错/被格式化改写：清空重写一次
                svc.setTextOnFocused(expected);
                verifyThenFinish(svc, expected, append, enter, onDone,
                        pass + 1);
                return;
            }
            finishInput(enter, false, expected, svc, onDone);
        }, pass == 0 ? 200 : 150);
    }

    /** v2.26.9 读取系统剪贴板文本（无内容返回空串）。 */
    private String clipboardText() {
        try {
            android.content.ClipboardManager cm =
                    (android.content.ClipboardManager) appContext
                            .getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null && cm.getPrimaryClip() != null
                    && cm.getPrimaryClip().getItemCount() > 0) {
                CharSequence t = cm.getPrimaryClip().getItemAt(0).getText();
                return t == null ? "" : t.toString();
            }
        } catch (Throwable ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "ScriptEngine Throwable: " + ignored);
        }
        return "";
    }

    /** 输入尝试（含重试递归）。 */
    private void inputAttempt(Action action, ZdjlAccessibilityService svc,
            String text, int mode, boolean append, boolean enter,
            long speedMin, long speedMax, int retries, int attempt,
            Runnable onDone) {
        if (mode == 0) {
            String finalText = text;
            if (append) {
                String old = svc.getFocusedText();
                if (old != null && !old.isEmpty()) {
                    finalText = old + text;
                }
            }
            final String expected = finalText;
            if (speedMax > 0 && finalText.length() > 1) {
                android.view.accessibility.AccessibilityNodeInfo startNode =
                        svc.findFocusedEditable();
                typeCharByChar(svc, startNode, finalText, 0,
                        speedMin, speedMax, append, 0,
                        () -> verifyThenFinish(svc, expected, append,
                                enter, onDone, 0));
                return;
            }
            boolean handled = svc.setTextOnFocused(finalText);
            if (!handled) {
                InputHelper.inputText(appContext, finalText);
                handled = true;
            }
            verifyThenFinish(svc, finalText, append, enter, onDone, 0);
            return;
        }
        // Shizuku/剪贴板模式：仍需无障碍点击聚焦；无焦点时先重试
        if (mode != 0 && !svc.hasFocusedEditable() && attempt < retries) {
            if (action.getX1() > 0 && action.getY1() > 0) {
                svc.click(action.getX1(), action.getY1(), null);
            } else {
                android.view.accessibility.AccessibilityNodeInfo n =
                        locateTarget(svc, action);
                if (n != null) {
                    n.performAction(
                            android.view.accessibility.AccessibilityNodeInfo
                                    .ACTION_CLICK);
                }
            }
            handler.postDelayed(() -> inputAttempt(action, svc, text,
                    mode, append, enter, speedMin, speedMax, retries,
                    attempt + 1, onDone), 500);
            return;
        }
        // v2.27.1 剪贴板输入：目标应用执行系统粘贴（Android 10+ 服务自身
        // 读不到剪贴板，改让有焦点的应用粘贴）；失败才降级读取+写入
        if (mode == 2) {
            String oldText = "";
            if (append) {
                String old = svc.getFocusedText();
                oldText = old == null ? "" : old;
                // 光标移到文末，粘贴在末尾追加
                svc.selectEndOnFocused(oldText.length());
            } else {
                // 覆盖：先清空原内容
                svc.setTextOnFocused("");
            }
            if (svc.pasteOnFocused()) {
                finishInput(enter, false, "", svc, onDone);
                return;
            }
            // 降级：服务端读剪贴板（部分设备可用）+ 写入
            String clip = clipboardText();
            String clipFinal = append ? oldText + clip : clip;
            svc.setTextOnFocused(clipFinal);
            finishInput(enter, false, clipFinal, svc, onDone);
            return;
        }
        final String finalText0;
        if (append) {
            String old = svc.getFocusedText();
            finalText0 = (old == null ? "" : old) + text;
        } else {
            // v2.26.6 覆盖模式：input text 是在光标处插入不清空，
            // 先用无障碍清空焦点框原内容
            svc.setTextOnFocused("");
            finalText0 = text;
        }
        // v2.26.3/v2.26.7：Shizuku 模式同样支持逐字符间隔（含区间随机）
        if (speedMax > 0 && finalText0.length() > 1) {
            typeCharByCharShizuku(finalText0, 0, speedMin, speedMax,
                    enter, svc, onDone);
            return;
        }
        new Thread(() -> {
            int[] code = {-1};
            String cmd;
            boolean ascii = finalText0.matches("\\A[\\x20-\\x7E]+\\z");
            if (ascii) {
                // v2.35.84 单引号包裹：ASCII 可打印字符集里包含 $ ` ; 等
                // sh 元字符，原先的 \" 转义挡不住 "$(...)" 形式的注入
                cmd = "input text " + shellQuote(finalText0);
            } else {
                // input text 不支持中文/换行：写入剪贴板后粘贴
                handler.post(() -> setAppClipboard(finalText0));
                cmd = "input keyevent 279";
            }
            runCmdSync(cmd, 2, 5000, code);
            handler.postDelayed(() -> finishInput(enter, true,
                    finalText0, svc, onDone), 150);
        }).start();
    }

    /**
     * v2.26.3 Shizuku 逐字符输入：让间隔参数在 Shizuku 模式同样生效。
     * ASCII 字符逐个 input text（空格用 %s），非 ASCII 字符走剪贴板粘贴。
     */
    private void typeCharByCharShizuku(String text, int pos, long speedMin,
            long speedMax, boolean enter, ZdjlAccessibilityService svc,
            Runnable onDone) {
        if (pos >= text.length()) {
            finishInput(enter, true, text, svc, onDone);
            return;
        }
        char c = text.charAt(pos);
        final String cmd;
        if (c == ' ') {
            cmd = "input text %s";
        } else if (c >= 0x20 && c <= 0x7E) {
            // v2.35.84 同上：单引号包裹，避免 $ ` \ 等字符被 sh 解释
            cmd = "input text " + shellQuote(String.valueOf(c));
        } else {
            setAppClipboard(String.valueOf(c));
            cmd = "input keyevent 279";
        }
        final int np = pos + 1;
        new Thread(() -> {
            runCmdSync(cmd, 2, 5000, new int[]{-1});
            final long d = speedMin + (long) (Math.random()
                    * (speedMax - speedMin));
            handler.postDelayed(() -> typeCharByCharShizuku(text, np,
                    speedMin, speedMax, enter, svc, onDone), d);
        }).start();
    }

    /** 输入后回车（常规=IME 确认；Shizuku=keyevent 66）并续跑。 */
    private void finishInput(boolean enter, boolean shizuku, String text,
            ZdjlAccessibilityService svc, Runnable onDone) {
        if (!enter) {
            handler.postDelayed(onDone, 50);
            return;
        }
        if (shizuku) {
            new Thread(() -> {
                int[] code = {-1};
                runCmdSync("input keyevent 66", 2, 3000, code);
                handler.postDelayed(onDone, 100);
            }).start();
            return;
        }
        // v2.26.7 常规回车降级链：IME 确认/点击（失败稍等重试一次）
        // → keyevent 66（root/shizuku 可用时兜底）
        if (svc.pressEnterOnFocused()) {
            handler.postDelayed(onDone, 150);
        } else {
            handler.postDelayed(() -> {
                if (svc.pressEnterOnFocused()) {
                    handler.postDelayed(onDone, 150);
                } else {
                    new Thread(() -> {
                        int[] code = {-1};
                        runCmdSync("input keyevent 66", 0, 2000, code);
                        if (code[0] != 0) {
                            int[] code2 = {-1};
                            runCmdSync("input keyevent 66", 2, 3000, code2);
                        }
                        handler.postDelayed(onDone, 100);
                    }).start();
                }
            }, 300);
        }
    }

    /**
     * 逐字符输入：每 speed 毫秒写一个字符（模拟真实输入节奏）。
     * v2.26.5：区分覆盖/追加——覆盖模式每步写入标准前缀（清除旧内容）；
     * 追加模式在现有内容后追加下一字符。开局锁定目标节点全程复用
     * （联想弹层抢焦点不再中断）；连续失败 3 次降级一次性写入剩余文本。
     */
    private void typeCharByChar(ZdjlAccessibilityService svc,
            android.view.accessibility.AccessibilityNodeInfo node,
            String text, int pos, long speedMin, long speedMax,
            boolean append, int fails, Runnable onDone) {
        if (pos >= text.length()) {
            handler.postDelayed(onDone, 50);
            return;
        }
        android.view.accessibility.AccessibilityNodeInfo n = node;
        if (n != null) {
            try {
                n.refresh();
            } catch (Throwable ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "ScriptEngine Throwable: " + ignored);
        }
            if (!n.isEditable()) {
                n = svc.findFocusedEditable();
            }
        } else {
            n = svc.findFocusedEditable();
        }
        if (n == null) {
            // 节点暂不可用：重试，超限则放弃剩余部分直接续跑
            if (fails + 1 >= 3) {
                handler.postDelayed(onDone, 50);
                return;
            }
            final android.view.accessibility.AccessibilityNodeInfo held = node;
            handler.postDelayed(() -> typeCharByChar(svc, held, text, pos,
                    speedMin, speedMax, append, fails + 1, onDone), 300);
            return;
        }
        CharSequence curCs = n.getText();
        String cur = curCs == null ? "" : curCs.toString();
        // 覆盖模式：每步覆盖为标准前缀（清除旧内容）；
        // 追加模式：在现有内容后追加下一字符
        String next = append
                ? cur + text.charAt(pos) : text.substring(0, pos + 1);
        android.os.Bundle args = new android.os.Bundle();
        args.putCharSequence(
                android.view.accessibility.AccessibilityNodeInfo
                        .ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, next);
        if (n.performAction(android.view.accessibility.AccessibilityNodeInfo
                .ACTION_SET_TEXT, args)) {
            final android.view.accessibility.AccessibilityNodeInfo nn = n;
            final long d = speedMin + (long) (Math.random()
                    * (speedMax - speedMin));
            handler.postDelayed(() -> typeCharByChar(svc, nn, text, pos + 1,
                    speedMin, speedMax, append, 0, onDone), d);
            return;
        }
        if (fails + 1 >= 3) {
            // 连续失败：一次性补齐剩余文本（覆盖=整段写入；追加=现有内容后续写）
            android.os.Bundle args2 = new android.os.Bundle();
            args2.putCharSequence(
                    android.view.accessibility.AccessibilityNodeInfo
                            .ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                    append ? cur + text.substring(pos) : text);
            try {
                n.performAction(android.view.accessibility
                        .AccessibilityNodeInfo.ACTION_SET_TEXT, args2);
            } catch (Throwable ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "ScriptEngine Throwable: " + ignored);
        }
            final android.view.accessibility.AccessibilityNodeInfo nn2 = n;
            handler.postDelayed(() -> typeCharByChar(svc, nn2, text,
                    text.length(), speedMin, speedMax, append, 0, onDone), 100);
            return;
        }
        // 瞬时失败：短暂等待后重试同一字符
        final android.view.accessibility.AccessibilityNodeInfo nn3 = n;
        handler.postDelayed(() -> typeCharByChar(svc, nn3, text, pos,
                speedMin, speedMax, append, fails + 1, onDone), 300);
    }

    /** 把文本写入系统剪贴板（Shizuku 粘贴兜底用）。 */
    private void setAppClipboard(String text) {
        try {
            android.content.ClipboardManager cm =
                    (android.content.ClipboardManager) appContext
                            .getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(android.content.ClipData.newPlainText(
                        "zdjl", text));
            }
        } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "ScriptEngine Exception: " + ignored);
        }
    }

    /**
     * v2.25.7 阻塞执行一条 shell 命令（在当前线程调用，勿在主线程用）。
     * mode：0=普通 sh，1=su，2=Shizuku；超时放弃等待并在输出里附标记，
     * 退出码写入 codeOut[0]（-1 表示超时/异常），返回完整输出。
     */
    private String runCmdSync(String cmd, int mode, long timeout,
            int[] codeOut) {
        StringBuilder out = new StringBuilder();
        int superMode = com.zdjl.auto.shizuku.SuperUserMode.getMode(appContext);
        if (mode == 2 && superMode != com.zdjl.auto.shizuku.SuperUserMode.MODE_SHIZUKU) {
            out.append("超级用户未开启 Shizuku 模式，请到「我的 → 权限设置 → 超级用户」选择 Shizuku模式");
            codeOut[0] = -1;
            return out.toString();
        }
        if (mode == 1 && superMode != com.zdjl.auto.shizuku.SuperUserMode.MODE_ROOT) {
            out.append("超级用户未开启 Root 模式，请到「我的 → 权限设置 → 超级用户」选择 Root模式");
            codeOut[0] = -1;
            return out.toString();
        }
        Process proc = null;
        moe.shizuku.server.IRemoteProcess remote = null;
        int code = -1;
        try {
            if (mode == 2) {
                // Shizuku 执行（shell uid，需已激活并授权）
                if (!rikka.shizuku.Shizuku.pingBinder()) {
                    out.append("Shizuku 未运行：请在「我的」页连接 Shizuku"
                            + "（无线调试或 root 启动）");
                    codeOut[0] = -1;
                    return out.toString();
                } else if (rikka.shizuku.Shizuku.checkSelfPermission()
                        != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    out.append("Shizuku 未授权：请在「我的」页点击"
                            + " Shizuku 行完成授权");
                    codeOut[0] = -1;
                    return out.toString();
                }
                moe.shizuku.server.IShizukuService svc =
                        moe.shizuku.server.IShizukuService.Stub.asInterface(
                                new rikka.shizuku.ShizukuBinderWrapper(
                                        rikka.shizuku.Shizuku.getBinder()));
                remote = svc.newProcess(
                        new String[]{"sh", "-c", cmd}, null, null);
                final moe.shizuku.server.IRemoteProcess r = remote;
                Thread err = new Thread(() -> {
                    try {
                        readPfd(r.getErrorStream(), out);
                    } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "ScriptEngine Exception: " + ignored);
        }
                });
                err.start();
                readPfd(r.getInputStream(), out);
                code = r.waitFor();
                err.join(2000);
            } else {
                proc = mode == 1
                        ? Runtime.getRuntime().exec(new String[]{"su", "-c", cmd})
                        : Runtime.getRuntime().exec(new String[]{"sh", "-c", cmd});
                final Process p = proc;
                Thread err = new Thread(() -> readStream(p.getErrorStream(), out));
                err.start();
                readStream(p.getInputStream(), out);
                code = p.waitFor();
                err.join(2000);
            }
        } catch (Exception e) {
            out.append("\n执行失败：").append(e.getMessage());
        } finally {
            if (remote != null) {
                try {
                    remote.destroy();
                } catch (Throwable ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "ScriptEngine Throwable: " + ignored);
        }
            }
            if (proc != null) {
                proc.destroy();
            }
        }
        codeOut[0] = code;
        return out.toString();
    }

    /** 读取 Shizuku 远程进程的 ParcelFileDescriptor 输出。 */
    private void readPfd(android.os.ParcelFileDescriptor pfd,
            StringBuilder out) {
        try (java.io.InputStream is =
                new android.os.ParcelFileDescriptor.AutoCloseInputStream(pfd)) {
            readStream(is, out);
        } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "ScriptEngine Exception: " + ignored);
        }
    }

    /** 逐行读取流追加到 out（shell 输出收集用）。 */
    private void readStream(java.io.InputStream is, StringBuilder out) {
        try (java.io.BufferedReader r = new java.io.BufferedReader(
                new java.io.InputStreamReader(is, "UTF-8"))) {
            String line;
            while ((line = r.readLine()) != null) {
                synchronized (out) {
                    out.append(line).append('\n');
                }
            }
        } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "ScriptEngine Exception: " + ignored);
        }
    }

    /** 变量快照：op 0=导出全部变量为 JSON 到 text 文件；1=从文件恢复。 */
    private void exportOrRestoreVars(Action action) {
        String path = interpolate(action.getText() == null ? ""
                : action.getText()).trim();
        if (path.isEmpty()) {
            path = new java.io.File(
                    appContext.getExternalFilesDir(null),
                    "vars_snapshot.json").getAbsolutePath();
        }
        try {
            int op = action.getOp();
            if (op == 2) {
                // v2.35.0 导出部分变量：text3=逗号分隔变量名
                String list = interpolate(action.getText3() == null
                        ? "" : action.getText3());
                org.json.JSONObject o = new org.json.JSONObject();
                int n = 0;
                synchronized (this) {
                    for (String nm : list.split("[,，]")) {
                        String k = nm.trim();
                        if (!k.isEmpty() && vars.containsKey(k)) {
                            o.put(k, vars.get(k) == null
                                    ? "" : vars.get(k));
                            n++;
                        }
                    }
                }
                java.io.Writer w = new java.io.OutputStreamWriter(
                        new java.io.FileOutputStream(path), "UTF-8");
                w.write(o.toString(2));
                w.close();
                Toast.makeText(appContext, "已导出 " + n + " 个变量到 "
                        + path, Toast.LENGTH_SHORT).show();
                return;
            }
            if (op == 3) {
                // v2.35.0 从剪贴板导入恢复
                String json = "";
                try {
                    android.content.ClipboardManager cm =
                            (android.content.ClipboardManager) appContext
                                    .getSystemService(Context.CLIPBOARD_SERVICE);
                    if (cm != null && cm.getPrimaryClip() != null
                            && cm.getPrimaryClip().getItemCount() > 0) {
                        json = cm.getPrimaryClip().getItemAt(0)
                                .coerceToText(appContext).toString();
                    }
                } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "ScriptEngine Exception: " + ignored);
        }
                org.json.JSONObject o = new org.json.JSONObject(json);
                java.util.Iterator<String> it = o.keys();
                int n = 0;
                while (it.hasNext()) {
                    String k = it.next();
                    vars.put(k, o.optString(k, ""));
                    n++;
                }
                saveVarsPersistentNow();
                flushGlobalVars();
                Toast.makeText(appContext, "已从剪贴板恢复 " + n + " 个变量",
                        Toast.LENGTH_SHORT).show();
                return;
            }
            if (op == 4) {
                // v2.35.0 定时快照：duration 秒间隔循环导出，脚本停止自动终止
                final long interval = Math.max(5,
                        action.getDuration() > 0 ? action.getDuration() : 60)
                        * 1000L;
                final String fPath = path;
                Runnable[] task = new Runnable[1];
                task[0] = () -> {
                    if (stopped || script == null) {
                        return;
                    }
                    try {
                        org.json.JSONObject o = new org.json.JSONObject();
                        synchronized (VARS_LOCK) {
                            for (java.util.Map.Entry<String, String> e
                                    : vars.entrySet()) {
                                o.put(e.getKey(), e.getValue() == null
                                        ? "" : e.getValue());
                            }
                        }
                        java.io.Writer w = new java.io.OutputStreamWriter(
                                new java.io.FileOutputStream(fPath), "UTF-8");
                        w.write(o.toString(2));
                        w.close();
                    } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "ScriptEngine Exception: " + ignored);
        }
                    handler.postDelayed(task[0], interval);
                };
                handler.postDelayed(task[0], interval);
                Toast.makeText(appContext, "定时快照已启动（每 "
                        + interval / 1000 + " 秒写入 " + path + "）",
                        Toast.LENGTH_SHORT).show();
                return;
            }
            if (op == 1) {
                java.io.File f = new java.io.File(path);
                if (!f.isFile()) {
                    Toast.makeText(appContext, "快照文件不存在：" + path,
                            Toast.LENGTH_SHORT).show();
                    return;
                }
                StringBuilder sb = new StringBuilder();
                try (java.io.BufferedReader r = new java.io.BufferedReader(
                        new java.io.InputStreamReader(
                                new java.io.FileInputStream(f), "UTF-8"))) {
                    String line;
                    while ((line = r.readLine()) != null) {
                        sb.append(line);
                    }
                }
                org.json.JSONObject o = new org.json.JSONObject(sb.toString());
                java.util.Iterator<String> it = o.keys();
                int n = 0;
                while (it.hasNext()) {
                    String k = it.next();
                    vars.put(k, o.optString(k, ""));
                    n++;
                }
                Toast.makeText(appContext, "已恢复 " + n + " 个变量",
                        Toast.LENGTH_SHORT).show();
            } else {
                org.json.JSONObject o = new org.json.JSONObject();
                synchronized (VARS_LOCK) {
                    for (java.util.Map.Entry<String, String> e
                            : vars.entrySet()) {
                        o.put(e.getKey(), e.getValue() == null ? "" : e.getValue());
                    }
                }
                java.io.Writer w = new java.io.OutputStreamWriter(
                        new java.io.FileOutputStream(path), "UTF-8");
                w.write(o.toString(2));
                w.close();
                Toast.makeText(appContext, "已导出到 " + path,
                        Toast.LENGTH_SHORT).show();
            }
        } catch (Exception e) {
            Toast.makeText(appContext, "变量快照失败：" + e.getMessage(),
                    Toast.LENGTH_SHORT).show();
        }
    }

    // ------------------------------------------------------------ 变量与插值

    /**
     * {{变量}} 占位插值：把文本中的 {@code {{名字}}} 依次替换为变量值。
     * 变量名先查脚本变量表，再查内置系统变量；识别不到的替换为空串。
     */
    private String interpolate(String raw) {
        if (raw == null || raw.indexOf("{{") < 0) {
            return raw;
        }
        StringBuilder sb = new StringBuilder();
        int i = 0;
        while (i < raw.length()) {
            int start = raw.indexOf("{{", i);
            if (start < 0) {
                sb.append(raw, i, raw.length());
                break;
            }
            int end = raw.indexOf("}}", start + 2);
            if (end < 0) {
                sb.append(raw, i, raw.length());
                break;
            }
            sb.append(raw, i, start);
            sb.append(resolveVar(raw.substring(start + 2, end).trim()));
            i = end + 2;
        }
        return sb.toString();
    }

    /**
     * 取变量值：脚本变量优先，其次内置系统变量。
     * 内置：剪贴板 / 屏幕宽 / 屏幕高 / 当前应用 / 随机数 / 日期 / 时间。
     */
    /** P1 性能：剪贴板 1 秒缓存（见 resolveVar 的「剪贴板」分支）。 */
    private long clipCacheAt;
    private String clipCacheVal;

    /** P1 性能：共享日期格式化实例（ThreadLocal 保证线程安全；
     * 不用 withInitial——那是 API 26 才有的方法，minSdk 24 会崩）。 */
    private static final ThreadLocal<java.text.SimpleDateFormat> FMT_DATE =
            new ThreadLocal<java.text.SimpleDateFormat>() {
                @Override
                protected java.text.SimpleDateFormat initialValue() {
                    return new java.text.SimpleDateFormat("yyyy-MM-dd",
                            java.util.Locale.CHINA);
                }
            };
    private static final ThreadLocal<java.text.SimpleDateFormat> FMT_TIME =
            new ThreadLocal<java.text.SimpleDateFormat>() {
                @Override
                protected java.text.SimpleDateFormat initialValue() {
                    return new java.text.SimpleDateFormat("HH:mm:ss",
                            java.util.Locale.CHINA);
                }
            };

    private String resolveVar(String name) {
        if (name == null || name.isEmpty()) {
            return "";
        }
        String v = vars.get(name);
        if (v != null) {
            return v;
        }
        switch (name) {
            case "剪贴板": {
                // P1 性能：剪贴板读取是 binder IPC，同一秒内多次插值
                // （长文本里的多个 {{剪贴板}}）结果不变，缓存 1 秒
                long now = android.os.SystemClock.uptimeMillis();
                if (clipCacheVal != null && now - clipCacheAt < 1000) {
                    return clipCacheVal;
                }
                try {
                    ClipboardManager cm = (ClipboardManager) appContext
                            .getSystemService(Context.CLIPBOARD_SERVICE);
                    if (cm != null && cm.getPrimaryClip() != null
                            && cm.getPrimaryClip().getItemAt(0) != null) {
                        CharSequence c = cm.getPrimaryClip().getItemAt(0).getText();
                        String r = c == null ? "" : c.toString();
                        clipCacheAt = now;
                        clipCacheVal = r;
                        return r;
                    }
                } catch (Exception e) {
                    e.printStackTrace();
                }
                return "";
            }
            case "屏幕宽":
                return String.valueOf(
                        appContext.getResources().getDisplayMetrics().widthPixels);
            case "屏幕高":
                return String.valueOf(
                        appContext.getResources().getDisplayMetrics().heightPixels);
            case "当前应用": {
                ZdjlAccessibilityService s = ZdjlAccessibilityService.get();
                String pkg = s == null ? "" : s.getForegroundPackage();
                return pkg == null ? "" : pkg;
            }
            case "随机数":
                return String.valueOf(new java.util.Random().nextInt(1000000));
            case "日期":
                // P1 性能：SimpleDateFormat 构造较贵，用共享实例（本方法
                // 只在主线程 handler 链路调用，无线程安全问题）
                return FMT_DATE.get().format(new java.util.Date());
            case "时间":
                return FMT_TIME.get().format(new java.util.Date());
            default:
                // 未定义变量：替换为空串
                return "";
        }
    }

    /** 变量文件默认目录：应用外部专属目录（免存储权限，文件管理器可见）。 */
    private java.io.File varDir() {
        java.io.File dir = appContext.getExternalFilesDir(null);
        return dir != null ? dir : appContext.getFilesDir();
    }

    /** 解析变量文件路径：留空用默认 zdjl_var.txt，相对路径基于应用专属目录。 */
    private java.io.File resolveVarFile(String path) {
        String p = path == null ? "" : path.trim();
        if (p.isEmpty()) {
            return new java.io.File(varDir(), "zdjl_var.txt");
        }
        if (new java.io.File(p).isAbsolute()) {
            return new java.io.File(p);
        }
        return new java.io.File(varDir(), p);
    }

    /** 读取文件全部内容（UTF-8）；文件不存在或读取失败返回空串。 */
    private String readVarFile(String path) {
        try {
            java.io.File f = resolveVarFile(path);
            if (!f.exists()) {
                return "";
            }
            try (java.io.FileInputStream in = new java.io.FileInputStream(f)) {
                java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                }
                return new String(out.toByteArray(),
                        java.nio.charset.StandardCharsets.UTF_8);
            }
        } catch (Exception e) {
            e.printStackTrace();
            return "";
        }
    }

    /** 把内容写入文件（覆盖，UTF-8）；自动创建父目录。 */
    private void writeVarFile(String path, String content) {
        try {
            java.io.File f = resolveVarFile(path);
            java.io.File parent = f.getParentFile();
            if (parent != null && !parent.exists()) {
                parent.mkdirs();
            }
            try (java.io.FileOutputStream out = new java.io.FileOutputStream(f)) {
                out.write(content.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private void finish(boolean completed) {
        finishWith(completed ? ExecutionLog.STATUS_COMPLETED : ExecutionLog.STATUS_STOPPED);
    }

    // ------------------------------------------------------------ 变量快照（悬浮面板变量页）

    /** 当前脚本域变量快照（拷贝），供悬浮面板「变量」页展示。 */
    public Map<String, String> getVarsSnapshot() {
        // S-A4b：复制是迭代操作，必须持 VARS_LOCK（后台线程会并发写）
        synchronized (VARS_LOCK) {
            return new HashMap<>(vars);
        }
    }

    // ---------------- v2.35.3 临时变量（仅本次运行）+ 变量变更日志 ----------------

    /** 仅本次运行有效的临时变量名集合：不落盘，任务结束自动清除。 */
    private final java.util.Set<String> ephemeralVars = new java.util.HashSet<>();

    /** 变量变更日志开关与环形记录（最新在前，最多 200 条）。 */
    private volatile boolean varLogEnabled = false;
    private final java.util.Deque<String> varLog = new java.util.ArrayDeque<>();

    /** 设置变更日志开关；关闭时清空已记录内容。 */
    public synchronized void setVarLogEnabled(boolean b) {
        varLogEnabled = b;
        if (!b) {
            varLog.clear();
        }
    }

    public synchronized boolean isVarLogEnabled() {
        return varLogEnabled;
    }

    /** 取变更日志快照（最新在前）。 */
    public synchronized java.util.List<String> getVarLog() {
        return new java.util.ArrayList<>(varLog);
    }

    /** 记录一次变量变更（开关打开才记录）。 */
    private void logVarChange(String name, String oldV, String newV) {
        if (!varLogEnabled || java.util.Objects.equals(oldV, newV)) {
            return;
        }
        // v2.35.10 完整记录值（单条超长截断），不再用 brief 缩略
        String o = oldV == null ? "(未设置)" : trimLog(oldV);
        String nv = newV == null ? "(已删除)" : trimLog(newV);
        String t = new java.text.SimpleDateFormat("HH:mm:ss",
                java.util.Locale.CHINA).format(new java.util.Date());
        synchronized (this) {
            varLog.addFirst(t + "  " + name + ": " + o + " → " + nv);
            while (varLog.size() > 200) {
                varLog.removeLast();
            }
        }
    }

    // ---------------- v2.35.0 变量浏览器手动管理 + 全局变量 ----------------

    /** 手动写入变量（变量浏览器编辑用），带持久化。 */
    public synchronized void setVarManual(String name, String value) {
        logVarChange(name, vars.get(name), value);
        vars.put(name, value);
        saveVarsPersistentNow();
        flushGlobalVars();
    }

    /** 手动删除变量，带持久化。 */
    public synchronized void removeVarManual(String name) {
        logVarChange(name, vars.get(name), null);
        vars.remove(name);
        saveVarsPersistentNow();
        flushGlobalVars();
    }

    /** 清空全部脚本变量，带持久化。 */
    public synchronized void clearVarsManual() {
        vars.clear();
        saveVarsPersistentNow();
        flushGlobalVars();
    }

    /** 全局变量存取（前缀「g.」的变量跨脚本共享，落 SharedPreferences）。 */
    private android.content.SharedPreferences globalPrefs() {
        return Prefs.of(appContext, Prefs.GLOBAL_VARS);
    }

    /** 把当前变量表中「g.」前缀的全局变量同步到全局存储。 */
    private void flushGlobalVars() {
        try {
            android.content.SharedPreferences p = globalPrefs();
            java.util.HashSet<String> cur = new java.util.HashSet<>();
            android.content.SharedPreferences.Editor ed = p.edit();
            // P1 性能：单次 edit 批量提交——原实现每个 key 一次 apply，
            // 全局变量多时一次 flush 就是几十次写队列
            synchronized (VARS_LOCK) {
                for (java.util.Map.Entry<String, String> e
                        : vars.entrySet()) {
                    if (e.getKey() != null && e.getKey().startsWith("g.")) {
                        ed.putString(e.getKey(),
                                e.getValue() == null ? "" : e.getValue());
                        cur.add(e.getKey());
                    }
                }
            }
            // 清理已不存在的全局变量
            for (String k : p.getAll().keySet()) {
                if (!cur.contains(k)) {
                    ed.remove(k);
                }
            }
            ed.apply();
        } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "ScriptEngine Exception: " + ignored);
        }
    }

    /** 是否有正在执行（含暂停）的脚本。 */
    public synchronized boolean hasActiveScript() {
        return script != null && !stopped;
    }

    /** 正在执行的脚本名；无则返回 null。 */
    public synchronized String getActiveScriptName() {
        return script == null || stopped ? null : script.getName();
    }

    /** 内置系统变量当前取值快照（{{随机数}} 为本次取样），供变量页参考展示。 */
    public Map<String, String> getBuiltinVarsSnapshot() {
        Map<String, String> snapshot = new LinkedHashMap<>();
        for (String name : new String[]{
                "剪贴板", "屏幕宽", "屏幕高", "当前应用", "随机数", "日期", "时间"}) {
            snapshot.put(name, resolveVar(name));
        }
        return snapshot;
    }

    /**
     * 结束当前任务并写入执行历史。
     * 正常完成或"跳过当前"时继续调度队列；手动全停则不继续。
     */
    private void finishWith(String status) {
        if (script == null) {
            return;
        }
        // v2.37.30 脚本级「脚本结束」钩子：在清空执行状态前先跑钩子
        // （stopAll 的手动全停走 finishCurrent，不触发本钩子——用户点了停止
        // 通常希望立即停下，自动结束/队列续跑才走这里）
        if (script.scriptHook("e") != null) {
            final String st = status;
            runScriptHook("e", "脚本结束", () -> finishWithInner(st));
            return;
        }
        finishWithInner(status);
    }

    private void finishWithInner(String status) {
        if (script == null) {
            return;
        }
        boolean completed = ExecutionLog.STATUS_COMPLETED.equals(status);
        RunLog.log("■ 任务结束[" + status + "]:" + script.getName());
        writeHistory(status);
        // v2.35.3 任务结束时清除「仅本次运行」的临时变量
        if (!ephemeralVars.isEmpty()) {
            for (String en : ephemeralVars) {
                vars.remove(en);
            }
            ephemeralVars.clear();
        }
        // v2.24.98：任务结束（完成/失败/手动停止）时把变量落盘
        saveVarsPersistentNow();
        flushGlobalVars();

        long id = script.getId();
        stopped = true;
        script = null;
        actions = null;
        // 清理本轮任务遗留的挂起回调（等待/重试等）。注意：这里清理不到本行之后
        // 新 post 的消息，队列续跑因此使用 QUEUE_TOKEN 单独标记，由 stopAll 清理。
        handler.removeCallbacksAndMessages(null);
        EngineState.notifyFinished(id, completed);
        CompletionCallback cb = completionCallback;
        completionCallback = null;
        if (cb != null) {
            cb.onFinished(id, completed);
        }

        boolean goNext = (completed || autoContinue) && !queue.isEmpty();
        autoContinue = false;
        if (goNext) {
            Script next = queue.poll();
            EngineState.updateQueue(queueSnapshot());
            // v2.35.84 保存引用，stopAll 才能把这 600ms 窗口里的续跑撤销
            pendingQueueRun = () -> startInternal(next, null);
            handler.postDelayed(pendingQueueRun, 600);
        } else {
            EngineState.updateQueue(queueSnapshot());
        }
    }

    /** 结束当前任务但不写历史（stopAll 等场景无 startedAt 也可写，统一在此写）。 */
    private void finishCurrent(String status) {
        ScreenCapture.onProjectionNeeded = null;
        if (script == null) {
            return;
        }
        finishWith(status);
    }

    // ------------------------------------------------------------ 执行历史

    private void writeHistory(String status) {
        if (script == null) {
            return;
        }
        ExecutionLog log = new ExecutionLog();
        log.scriptId = script.getId();
        log.scriptName = script.getName();
        log.startedAt = startedAt;
        log.durationMs = System.currentTimeMillis() - startedAt;
        log.status = status;
        log.actionsTotal = actions == null ? 0 : actions.size();
        // G16: loopRound 在每轮结束时自增，"开始即停止"（还没执行任何动作）
        // 时 loopRound==0 但 index==0，此时不应记成跑了 1 轮
        log.loopRounds = (index > 0) ? loopRound + 1 : loopRound;
        TaskRunner.io(() -> ExecutionLog.Repository.get(appContext).insert(log));
    }

    // ------------------------------------------------------------ 队列快照

    private List<EngineState.QueueItem> queueSnapshot() {
        List<EngineState.QueueItem> list = new ArrayList<>();
        for (Script s : queue) {
            list.add(new EngineState.QueueItem(s.getId(), s.getName()));
        }
        return list;
    }
}
