package com.zdjl.auto.util;

import android.os.Handler;
import android.os.Looper;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * 轻量事件总线（架构解耦 #4）。
 *
 * <p>目的：服务/引擎/UI 之间不再互相持有引用——引擎只管 post 事件，
 * 关心的组件自己订阅（FloatingService、TriggerRunActivity 等可同时订阅）。
 *
 * <p>设计要点：
 * <ul>
 *   <li><b>主线程分发</b>：post 任意线程可调，回调一律在主线程执行，
 *       订阅者可安全更新 UI</li>
 *   <li><b>弱引用</b>：订阅者以 WeakReference 持有，组件销毁后即使忘记
 *       unsubscribe 也不会泄漏（dispatch 时顺手清理失效引用）</li>
 *   <li><b>零依赖</b>：自实现约 80 行，不引入第三方库；
 *       minSdk 24，可直接用 {@link java.util.function.Consumer}</li>
 * </ul>
 *
 * <p>事件类型见 {@link AppEvents}（跨模块共享事件集中定义）。
 * 注意：订阅者需持有 Consumer 引用以便 unsubscribe（匿名 lambda 每次
 * new 出来不相等，弱引用兜底 + 主动退订双保险）。
 */
public final class EventBus {

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Object LOCK = new Object();
    private static final Map<Class<?>, List<WeakReference<Consumer<?>>>> SUBS =
            new HashMap<>();

    private EventBus() {
    }

    /** 订阅某类事件（回调在主线程）。重复订阅同一 Consumer 会收到多次回调。 */
    public static <T> void subscribe(Class<T> type, Consumer<T> consumer) {
        synchronized (LOCK) {
            List<WeakReference<Consumer<?>>> list = SUBS.get(type);
            if (list == null) {
                list = new ArrayList<>();
                SUBS.put(type, list);
            }
            list.add(new WeakReference<>(consumer));
        }
    }

    /** 退订。组件 onDestroy 时调用（忘调也有弱引用兜底）。 */
    public static <T> void unsubscribe(Class<T> type, Consumer<T> consumer) {
        synchronized (LOCK) {
            List<WeakReference<Consumer<?>>> list = SUBS.get(type);
            if (list == null) {
                return;
            }
            Iterator<WeakReference<Consumer<?>>> it = list.iterator();
            while (it.hasNext()) {
                Consumer<?> c = it.next().get();
                if (c == null || c == consumer) {
                    it.remove();
                }
            }
            if (list.isEmpty()) {
                SUBS.remove(type);
            }
        }
    }

    /** 发布事件（任意线程可调，回调统一切主线程）。 */
    public static void post(Object event) {
        MAIN.post(() -> dispatch(event));
    }

    @SuppressWarnings("unchecked")
    private static void dispatch(Object event) {
        List<WeakReference<Consumer<?>>> snapshot;
        synchronized (LOCK) {
            List<WeakReference<Consumer<?>>> list = SUBS.get(event.getClass());
            if (list == null || list.isEmpty()) {
                return;
            }
            // 清理失效引用并快照，避免回调过程中持有锁
            Iterator<WeakReference<Consumer<?>>> it = list.iterator();
            while (it.hasNext()) {
                if (it.next().get() == null) {
                    it.remove();
                }
            }
            if (list.isEmpty()) {
                SUBS.remove(event.getClass());
                return;
            }
            snapshot = new ArrayList<>(list);
        }
        for (WeakReference<Consumer<?>> ref : snapshot) {
            Consumer<Object> c = (Consumer<Object>) ref.get();
            if (c != null) {
                try {
                    c.accept(event);
                } catch (Exception e) {
                    // 单个订阅者出错不影响其他订阅者
                    android.util.Log.w("ZdjlEventBus",
                            "dispatch " + event.getClass().getSimpleName(), e);
                }
            }
        }
    }
}
