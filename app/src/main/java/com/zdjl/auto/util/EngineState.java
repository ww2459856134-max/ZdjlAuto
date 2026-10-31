package com.zdjl.auto.util;

import android.os.Handler;
import android.os.Looper;

import java.util.ArrayList;
import java.util.List;

/**
 * 脚本执行引擎的共享状态。
 *
 * <p>无障碍服务、悬浮窗、编辑页等多个组件需要知道"现在有没有在跑脚本、
 * 跑到哪一条了"，统一放在这里，避免它们互相持有引用。
 */
public final class EngineState {

    public enum Status {
        IDLE("空闲"),
        RUNNING("运行中"),
        PAUSED("已暂停");

        private final String label;

        Status(String label) {
            this.label = label;
        }

        public String getLabel() {
            return label;
        }
    }

    /** 队列条目的轻量快照（不持有 Script，避免悬浮窗握住大对象）。 */
    public static class QueueItem {
        public final long scriptId;
        public final String name;

        public QueueItem(long scriptId, String name) {
            this.scriptId = scriptId;
            this.name = name;
        }
    }

    public interface Listener {
        void onStateChanged(Status status, long scriptId, int actionIndex, int totalActions);

        default void onScriptFinished(long scriptId, boolean completed) {
        }

        /** 队列变化（入队/出队/清空）。 */
        default void onQueueChanged(List<QueueItem> queue) {
        }
    }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static volatile Status status = Status.IDLE;
    private static volatile long currentScriptId = -1;
    private static volatile String currentScriptName = "";
    private static volatile int currentIndex = -1;
    private static volatile int totalActions = 0;
    private static volatile List<QueueItem> queue = new ArrayList<>();
    /** 架构解耦 #4：单 Listener 已废弃，状态变化改由 EventBus 广播（支持多订阅者）。 */
    private static volatile Listener listener;

    private EngineState() {
    }

    public static Status getStatus() {
        return status;
    }

    public static boolean isRunning() {
        return status == Status.RUNNING;
    }

    public static boolean isBusy() {
        return status != Status.IDLE;
    }

    public static long getCurrentScriptId() {
        return currentScriptId;
    }

    public static String getCurrentScriptName() {
        return currentScriptName;
    }

    public static int getCurrentIndex() {
        return currentIndex;
    }

    public static int getTotalActions() {
        return totalActions;
    }

    public static void setListener(Listener l) {
        listener = l;
    }

    /** 状态推进，由执行引擎调用，会自动切回主线程广播事件。 */
    public static void update(Status newStatus, long scriptId, String scriptName,
                              int index, int total) {
        status = newStatus;
        currentScriptId = scriptId;
        currentScriptName = scriptName;
        currentIndex = index;
        totalActions = total;
        MAIN.post(() -> {
            EventBus.post(new AppEvents.EngineStateChanged(
                    newStatus, scriptId, scriptName, index, total));
            final Listener l = listener;
            if (l != null) {
                l.onStateChanged(newStatus, scriptId, index, total);
            }
        });
    }

    public static void notifyFinished(long scriptId, boolean completed) {
        status = Status.IDLE;
        currentIndex = -1;
        MAIN.post(() -> {
            EventBus.post(new AppEvents.ScriptFinished(scriptId, completed));
            final Listener l = listener;
            if (l != null) {
                l.onScriptFinished(scriptId, completed);
            }
        });
    }

    /** 队列变化，由引擎在主线程调用。 */
    public static void updateQueue(List<QueueItem> newQueue) {
        queue = newQueue == null ? new ArrayList<>() : newQueue;
        final List<QueueItem> snapshot = queue;
        MAIN.post(() -> {
            EventBus.post(new AppEvents.QueueChanged(snapshot));
            final Listener l = listener;
            if (l != null) {
                l.onQueueChanged(snapshot);
            }
        });
    }

    public static List<QueueItem> getQueue() {
        return queue;
    }

    public static void reset() {
        status = Status.IDLE;
        currentScriptId = -1;
        currentScriptName = "";
        currentIndex = -1;
        totalActions = 0;
        queue = new ArrayList<>();
    }
}
