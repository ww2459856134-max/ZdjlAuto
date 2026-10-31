package com.zdjl.auto.util;

import android.os.Handler;
import android.os.Looper;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** 极简的后台任务调度：所有数据库/IO 操作走这里，结果回主线程。 */
public final class TaskRunner {

    /**
     * 健壮性加固：有界队列（200）——原 newFixedThreadPool 的队列无界，
     * 极端情况下任务堆积会拖垮内存。队列满时降级为"临时开一条线程执行"
     * （拒绝的概率极低，此时优先保任务不丢而不是省线程）。
     */
    private static final ExecutorService IO =
            new java.util.concurrent.ThreadPoolExecutor(
                    3, 3, 0L, java.util.concurrent.TimeUnit.MILLISECONDS,
                    new java.util.concurrent.LinkedBlockingQueue<>(200),
                    r -> {
                        Thread t = new Thread(r, "zdjl-io");
                        t.setDaemon(true);
                        return t;
                    },
                    (r, executor) -> {
                        android.util.Log.w("ZdjlAuto",
                                "IO 队列已满(200)，降级临时线程执行");
                        new Thread(r, "zdjl-io-overflow").start();
                    });
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private TaskRunner() {
    }

    public interface Task<T> {
        T run() throws Exception;
    }

    public interface Callback<T> {
        void onSuccess(T result);
    }

    public interface Failure {
        void onError(Exception e);
    }

    public static <T> void run(Task<T> task, Callback<T> callback) {
        run(task, callback, null);
    }

    public static <T> void run(Task<T> task, Callback<T> callback, Failure failure) {
        IO.execute(() -> {
            try {
                T result = task.run();
                if (callback != null) {
                    MAIN.post(() -> callback.onSuccess(result));
                }
            } catch (Exception e) {
                if (failure != null) {
                    MAIN.post(() -> failure.onError(e));
                } else {
                    e.printStackTrace();
                }
            }
        });
    }

    /** 直接投递到后台线程，不关心结果。v2.24.47：兜底捕获，防止后台线程异常杀进程。 */
    public static void io(Runnable r) {
        IO.execute(() -> {
            try {
                r.run();
            } catch (Throwable t) {
                t.printStackTrace();
                android.util.Log.e("ZdjlAuto", "io task crashed", t);
            }
        });
    }

    /** 投递到主线程。 */
    public static void main(Runnable r) {
        MAIN.post(r);
    }
}
