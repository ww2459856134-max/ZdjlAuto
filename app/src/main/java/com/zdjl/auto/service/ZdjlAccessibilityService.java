package com.zdjl.auto.service;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.graphics.Bitmap;
import android.graphics.Path;
import android.graphics.Rect;
import android.os.Build;
import android.os.Bundle;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.zdjl.auto.model.Action;
import com.zdjl.auto.util.Prefs;

import java.util.ArrayList;
import java.util.List;

/**
 * 核心无障碍服务。
 *
 * <p>它承担三件事：
 * <ol>
 *   <li>作为脚本回放的执行通道——通过 {@code dispatchGesture} 派发点击/滑动手势；</li>
 *   <li>作为文本输入的通道——向当前聚焦的输入框写入文本；</li>
 *   <li>维护「当前前台应用包名」，供"启动应用/等待界面"类动作使用。</li>
 * </ol>
 *
 * <p>注意：本服务自身不持有任何脚本状态，全部执行逻辑在
 * {@link ScriptEngine} 中，服务只提供原语能力，这样引擎可以独立于服务的
 * 生命周期被测试和调度。
 */
public class ZdjlAccessibilityService extends AccessibilityService {

    private static volatile ZdjlAccessibilityService instance;

    private String foregroundPackage = "";

    /** 服务是否已连接。引擎在派发动作前会检查这里。 */
    public static boolean isConnected() {
        return instance != null;
    }

    @Nullable
    public static ZdjlAccessibilityService get() {
        return instance;
    }

    /** 无障碍截图回调（主线程）。 */
    public interface ShotCallback {
        void onShot(@Nullable Bitmap bmp);
    }

    private static final java.util.concurrent.ExecutorService SHOT_EXEC =
            java.util.concurrent.Executors.newSingleThreadExecutor();

    /** 最近一次无障碍截图请求失败的异常信息（诊断用）。 */
    public static volatile String lastShotError;

    /**
     * 无障碍截图（Android 11+ takeScreenshot，无需录屏授权）。
     * 返回 false 表示不支持（API &lt; 30）、服务未连接或调用抛异常；
     * 异常详情见 {@link #lastShotError}。结果经主线程回调。
     */
    public static boolean takeScreenshotCompat(final ShotCallback cb) {
        final ZdjlAccessibilityService s = get();
        if (s == null || Build.VERSION.SDK_INT < 30) {
            lastShotError = "API<30 或服务未连接";
            return false;
        }
        try {
            s.takeScreenshot(android.view.Display.DEFAULT_DISPLAY,
                    SHOT_EXEC, new TakeScreenshotCallback() {
                @Override
                public void onSuccess(@NonNull ScreenshotResult res) {
                    Bitmap out = null;
                    String err = null;
                    try {
                        Bitmap hw = Bitmap.wrapHardwareBuffer(
                                res.getHardwareBuffer(), res.getColorSpace());
                        if (hw != null) {
                            out = hw.copy(Bitmap.Config.ARGB_8888, false);
                            hw.recycle();
                        } else {
                            err = "wrapHardwareBuffer 返回 null";
                        }
                    } catch (Throwable t) {
                        err = "位图转换失败：" + t;
                    }
                    final Bitmap f = out;
                    final String fErr = err;
                    new android.os.Handler(android.os.Looper.getMainLooper())
                            .post(() -> {
                                lastShotError = fErr;
                                cb.onShot(f);
                            });
                }

                @Override
                public void onFailure(int errorCode) {
                    lastShotError = "onFailure 错误码 " + errorCode;
                    new android.os.Handler(android.os.Looper.getMainLooper())
                            .post(() -> cb.onShot(null));
                }
            });
            lastShotError = null;
            return true;
        } catch (Throwable t) {
            lastShotError = t.getClass().getName()
                    + (t.getMessage() != null ? ": " + t.getMessage() : "");
            return false;
        }
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        // v2.33.1 坐标管线重写：dispatchGesture 的落点坐标与无障碍节点
        // bounds、屏幕拾取 raw 坐标同属「物理屏」坐标系，无需任何自动
        // 换算。旧版反射 mGestureBounds / 显示尺寸兜底两套启发式在大量
        // 机型上猜错空间导致「拾取位置 ≠ 点击位置」，整体移除；
        // 特殊 ROM 由用户手动校准（gesture_scale_x/y，默认 1.0）。
    }

    /** v2.33.1 兼容保留：现恒为 -1（不参与任何换算）。 */
    private volatile int gestureW = -1;
    private volatile int gestureH = -1;
    /** v2.33.1 手势空间来源：恒为「物理屏(零换算)」。 */
    private volatile String gestureSrc = "物理屏(零换算)";

    /** v2.33.1 诊断：手势坐标系说明（屏 WxH + 来源 + 手动校准状态）。 */
    public String gestureDiag() {
        int[] real = getRealScreenSize();
        float mx = prefsScale("gesture_scale_x");
        float my = prefsScale("gesture_scale_y");
        boolean calib = Math.abs(mx - 1f) > 0.001f
                || Math.abs(my - 1f) > 0.001f;
        return "屏" + real[0] + "x" + real[1]
                + " 手势" + gestureSrc
                + (calib ? " 校准" + mx + "x" + my : "");
    }

    // v2.33.1 detectGestureBounds() 已删除：dispatchGesture 与节点 bounds、
    // 拾取 raw 坐标同属物理屏坐标系，反射 mGestureBounds / 显示尺寸两套
    // 启发式在多数机型上猜错空间（例如「显示大小」调大的设备被误缩放
    // 0.8x，拾取点与点击点整体错位），不再做任何自动换算。

    /**
     * v2.33.1 截屏坐标 → 手势坐标：截屏为物理屏像素，手势空间同为物理屏，
     * 恒等返回（保留方法签名兼容识别引擎调用点）。
     */
    public int adaptY(int shotY) {
        return shotY;
    }

    /** v2.33.1 同上，横向恒等返回。 */
    public int adaptX(int shotX) {
        return shotX;
    }

    /**
     * v2.33.1 物理屏坐标 → 手势坐标：默认恒等（所见即所点）。
     * 仅当用户在点击节点对话框里显式填写了手动校准比例
     * （gesture_scale_x/y，默认 1.0）时按比例换算——照顾极少数
     * dispatch 空间与节点空间不一致的 ROM。
     */
    public int[] adaptPoint(int x, int y) {
        float mx = prefsScale("gesture_scale_x");
        float my = prefsScale("gesture_scale_y");
        if (mx > 0 && Math.abs(mx - 1f) > 0.001f) {
            x = Math.round(x * mx);
        }
        if (my > 0 && Math.abs(my - 1f) > 0.001f) {
            y = Math.round(y * my);
        }
        return new int[]{x, y};
    }

    /** 读全局手动校准比例（默认 1.0 = 不缩放）。 */
    private float prefsScale(String key) {
        try {
            android.content.SharedPreferences sp = Prefs.of(this, Prefs.SETTINGS);
            return sp.getFloat(key, 1.0f);
        } catch (Throwable t) {
            return 1.0f;
        }
    }

    /** 物理屏真实宽高（含刘海/手势条区域）。 */
    public int[] getRealScreenSize() {
        try {
            android.util.DisplayMetrics dm = new android.util.DisplayMetrics();
            android.view.WindowManager wm =
                    (android.view.WindowManager) getSystemService(
                            WINDOW_SERVICE);
            if (wm != null) {
                wm.getDefaultDisplay().getRealMetrics(dm);
                return new int[]{dm.widthPixels, dm.heightPixels};
            }
        } catch (Throwable ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "ZdjlAccessibilityService Throwable: " + ignored);
        }
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        return new int[]{dm.widthPixels, dm.heightPixels};
    }

    /** v2.24.49 诊断：手势坐标系尺寸描述（未知时提示）。 */
    public String gestureInfo() {
        return " 手势" + (gestureW > 0 ? gestureW + "×" + gestureH : "未知");
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null) {
            return;
        }
        // v2.33.0 移除「窗口边界法」：各前台窗口 bounds 大小各不相同
        // （桌面/设置/小窗），会检测出漂移的手势比例导致点击错乱。
        // 手势空间只信 AOSP 反射与手动校准。
        if (event.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                || event.getEventType() == AccessibilityEvent.TYPE_WINDOWS_CHANGED) {
            CharSequence pkg = event.getPackageName();
            if (pkg != null) {
                foregroundPackage = pkg.toString();
            }
        }
        // v2.18.4：记录最近事件源根节点。MIUI 上部分应用（如 QQ）的窗口
        // 可能整只不出现在 getWindows() 里，但事件流的 getSource() 仍带它的
        // 节点——缓存其根，供 pickRoots() 兜底，否则该应用整页拾取不到。
        CharSequence evPkg = event.getPackageName();
        if (evPkg != null && !getPackageName().contentEquals(evPkg)) {
            // v2.24.77 触发器：窗口状态变化时喂给触发管理器
            if (event.getEventType()
                    == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
                try {
                    TriggerManager.onWindowEvent(this,
                            foregroundPackage, getRootInActiveWindow());
                } catch (Throwable ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "ZdjlAccessibilityService Throwable: " + ignored);
        }
            }
            long now = android.os.SystemClock.uptimeMillis();
            synchronized (this) {
                if (lastEventRoot == null
                        || !evPkg.toString().contentEquals(lastEventRootPkg)
                        || now - lastEventClimbAt > 2000) {
                    AccessibilityNodeInfo src = event.getSource();
                    if (src != null) {
                        AccessibilityNodeInfo r = src;
                        int g = 0;
                        while (g++ < 128) {
                            AccessibilityNodeInfo p = r.getParent();
                            if (p == null) {
                                break;
                            }
                            r = p;
                        }
                        lastEventRoot = r;
                        lastEventRootPkg = evPkg.toString();
                        lastEventClimbAt = now;
                    }
                }
            }
        }
        if (event.getEventType()
                == AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED) {
            CharSequence pkg = event.getPackageName();
            // 自己应用的通知（toast 也会走此事件）不入缓存
            if (pkg != null && getPackageName().equals(pkg.toString())) {
                return;
            }
            StringBuilder sb = new StringBuilder();
            List<CharSequence> texts = event.getText();
            if (texts != null) {
                for (CharSequence t : texts) {
                    if (t != null && t.length() > 0) {
                        if (sb.length() > 0) {
                            sb.append(' ');
                        }
                        sb.append(t);
                    }
                }
            }
            if (event.getContentDescription() != null
                    && event.getContentDescription().length() > 0
                    && sb.length() == 0) {
                sb.append(event.getContentDescription());
            }
            if (sb.length() > 0) {
                synchronized (recentNotifications) {
                    recentNotifications.add(0, sb.toString());
                    while (recentNotifications.size() > 20) {
                        recentNotifications.remove(recentNotifications.size() - 1);
                    }
                }
            }
        }
    }

    /** 最近收到的通知文字缓存（最新在前，最多 20 条）。 */
    private final java.util.ArrayList<String> recentNotifications =
            new java.util.ArrayList<>();

    /** 最近无障碍事件源根节点（v2.18.4 拾取兜底：getWindows 缺窗口时用）。 */
    private AccessibilityNodeInfo lastEventRoot;
    private String lastEventRootPkg;
    private long lastEventClimbAt;

    /**
     * 取最近一条通知文字。keyword 非空时取第一条包含关键字的；
     * 没有匹配（或缓存为空）返回 null。
     */
    public String latestNotification(String keyword) {
        synchronized (recentNotifications) {
            if (recentNotifications.isEmpty()) {
                return null;
            }
            if (keyword == null || keyword.isEmpty()) {
                return recentNotifications.get(0);
            }
            for (String n : recentNotifications) {
                if (n.contains(keyword)) {
                    return n;
                }
            }
            return null;
        }
    }

    @Override
    public void onInterrupt() {
        // 无需处理：脚本引擎的停止走 ScriptEngine.stop()。
    }

    // ─────────────────────────────────────── v2.37.141 音量按键关闭任务（TouchTool 移植）

    private android.os.Handler volumeKeyHandler;
    private boolean volumeLongPressPending;
    private final Runnable volumeLongPress = () -> {
        volumeLongPressPending = false;
        boolean now = !com.zdjl.auto.util.FeatureSettings.isAppEnabled(getApplicationContext());
        com.zdjl.auto.util.FeatureSettings.setAppEnabled(getApplicationContext(), now);
        if (!now) ScriptEngine.get(getApplicationContext()).stopAll();
        android.widget.Toast.makeText(getApplicationContext(), now ? "功能已启用" : "功能已关闭",
                android.widget.Toast.LENGTH_SHORT).show();
    };

    /**
     * 音量下键：短按停止正在运行的任务；长按 2 秒切换「功能启用」总开关。
     * 与 TouchTool MainAccessibilityService.onKeyEvent 同款时序。
     */
    @Override
    protected boolean onKeyEvent(android.view.KeyEvent event) {
        if (event == null || event.getKeyCode() != android.view.KeyEvent.KEYCODE_VOLUME_DOWN
                || !com.zdjl.auto.util.FeatureSettings.isVolumeKeyStopEnabled(this)) {
            return super.onKeyEvent(event);
        }
        if (volumeKeyHandler == null) {
            volumeKeyHandler = new android.os.Handler(android.os.Looper.getMainLooper());
        }
        if (event.getAction() == android.view.KeyEvent.ACTION_DOWN) {
            if (!volumeLongPressPending) {
                volumeLongPressPending = true;
                volumeKeyHandler.removeCallbacks(volumeLongPress);
                volumeKeyHandler.postDelayed(volumeLongPress, 2000L);
            }
        } else if (event.getAction() == android.view.KeyEvent.ACTION_UP) {
            volumeKeyHandler.removeCallbacks(volumeLongPress);
            volumeLongPressPending = false;
            if (com.zdjl.auto.util.FeatureSettings.isAppEnabled(this)) {
                ScriptEngine.get(getApplicationContext()).stopAll();
                android.widget.Toast.makeText(this, "已通过音量键停止任务",
                        android.widget.Toast.LENGTH_SHORT).show();
            }
        }
        return super.onKeyEvent(event);
    }

    @Override
    public boolean onUnbind(android.content.Intent intent) {
        instance = null;
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        instance = null;
        super.onDestroy();
    }

    public String getForegroundPackage() {
        return foregroundPackage;
    }

    // ------------------------------------------------------------ 手势原语

    public interface GestureCallback {
        void onResult(boolean success);
    }

    /** 单击。 */
    public void click(int x, int y, @Nullable GestureCallback callback) {
        click(x, y, 0, callback);
    }

    /**
     * v2.32.2 带力度的单击。GestureDescription 无压感接口，力度用按压
     * 时长/微动轨迹模拟：0=标准(60ms)，1=轻点(30ms)，2=重按(2px 微动 150ms)。
     */
    public void click(int x, int y, int pressure,
                      @Nullable GestureCallback callback) {
        Path path = new Path();
        path.moveTo(x, y);
        long dur = 60;
        if (pressure == 1) {
            dur = 30;
        } else if (pressure == 2) {
            path.lineTo(x + 1, y + 1);
            dur = 150;
        }
        dispatch(path, 0, dur, callback);
    }

    /** 长按。v2.32.2 时长完全自定义（下限 60ms，支持 300ms 等短长按）。 */
    public void longClick(int x, int y, long duration, @Nullable GestureCallback callback) {
        Path path = new Path();
        path.moveTo(x, y);
        dispatch(path, 0, Math.max(duration, 60), callback);
    }

    /** 从 (x1,y1) 滑动到 (x2,y2)。 */
    public void swipe(int x1, int y1, int x2, int y2, long duration,
                      @Nullable GestureCallback callback) {
        Path path = new Path();
        path.moveTo(x1, y1);
        // 加入中间点，让部分应用的滑动手势识别更稳定。
        path.lineTo((x1 + x2) / 2f, (y1 + y2) / 2f);
        path.lineTo(x2, y2);
        dispatch(path, 0, Math.max(duration, 50), callback);
    }

    /**
     * 多点轨迹滑动（v2.10.0）：按顺序连点成折线手势（画圆/摇杆/长拖拽）。
     * points 至少 2 个点；duration 为整条轨迹的总时长毫秒。
     */
    public void gesturePath(List<int[]> points, long duration,
                            @Nullable GestureCallback callback) {
        if (points == null || points.size() < 2) {
            if (callback != null) {
                callback.onResult(false);
            }
            return;
        }
        Path path = new Path();
        int[] first = points.get(0);
        path.moveTo(first[0], first[1]);
        for (int i = 1; i < points.size(); i++) {
            path.lineTo(points.get(i)[0], points.get(i)[1]);
        }
        dispatch(path, 0, Math.max(duration, 50), callback);
    }

    /**
     * 多点触控（v2.15.0）：多条笔画同时派发（同一手势内多个 StrokeDescription
     * 共享同一时间轴，即多指并行按下/移动/抬起）。每条笔画为 {x1,y1,x2,y2}
     * 的直线滑动（起→终），duration 为全部笔画共用的总时长毫秒。
     */
    /**
     * v2.34.9 多指带延迟注入：每根手指可带独立起始延迟（错峰/分组）。
     * strokes 每项 {x1,y1,x2,y2}，delays 与之平行（null=全部 0）。
     */
    public void dispatchMultiDelayed(java.util.List<int[]> strokes,
                                     long[] delays, long duration,
                                     @Nullable GestureCallback callback) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N
                || strokes == null || strokes.isEmpty()) {
            if (callback != null) {
                callback.onResult(false);
            }
            return;
        }
        GestureDescription.Builder builder = new GestureDescription.Builder();
        long dur = Math.max(duration, 30);
        for (int i = 0; i < strokes.size(); i++) {
            int[] s = strokes.get(i);
            if (s == null || s.length < 4) {
                continue;
            }
            long st = delays != null && i < delays.length
                    ? Math.max(0, delays[i]) : 0;
            Path path = new Path();
            path.moveTo(s[0], s[1]);
            path.lineTo(s[2], s[3]);
            builder.addStroke(new GestureDescription.StrokeDescription(
                    path, st, dur));
        }
        boolean dispatched = dispatchGesture(builder.build(),
                new GestureResultCallback() {
                    @Override
                    public void onCompleted(GestureDescription g) {
                        if (callback != null) {
                            callback.onResult(true);
                        }
                    }

                    @Override
                    public void onCancelled(GestureDescription g) {
                        if (callback != null) {
                            callback.onResult(false);
                        }
                    }
                }, null);
        if (!dispatched && callback != null) {
            callback.onResult(false);
        }
    }

    public void dispatchMulti(List<int[]> strokes, long duration,
                              @Nullable GestureCallback callback) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N
                || strokes == null || strokes.isEmpty()) {
            if (callback != null) {
                callback.onResult(false);
            }
            return;
        }
        GestureDescription.Builder builder = new GestureDescription.Builder();
        long dur = Math.max(duration, 50);
        for (int[] s : strokes) {
            if (s == null || s.length < 4) {
                continue;
            }
            Path path = new Path();
            path.moveTo(s[0], s[1]);
            path.lineTo(s[2], s[3]);
            builder.addStroke(new GestureDescription.StrokeDescription(path, 0, dur));
        }
        boolean dispatched = dispatchGesture(builder.build(),
                new GestureResultCallback() {
                    @Override
                    public void onCompleted(GestureDescription gestureDescription) {
                        if (callback != null) {
                            callback.onResult(true);
                        }
                    }

                    @Override
                    public void onCancelled(GestureDescription gestureDescription) {
                        if (callback != null) {
                            callback.onResult(false);
                        }
                    }
                }, null);
        if (!dispatched && callback != null) {
            callback.onResult(false);
        }
    }

    private void dispatch(Path path, long startTime, long duration,
                          @Nullable GestureCallback callback) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
            // API 24 以下不支持 GestureDescription，只能逐点模拟，这里直接返回失败。
            if (callback != null) {
                callback.onResult(false);
            }
            return;
        }
        GestureDescription.StrokeDescription stroke =
                new GestureDescription.StrokeDescription(path, startTime, duration);
        GestureDescription gesture = new GestureDescription.Builder()
                .addStroke(stroke)
                .build();

        boolean dispatched = dispatchGesture(gesture,
                new GestureResultCallback() {
                    @Override
                    public void onCompleted(GestureDescription gestureDescription) {
                        if (callback != null) {
                            callback.onResult(true);
                        }
                    }

                    @Override
                    public void onCancelled(GestureDescription gestureDescription) {
                        if (callback != null) {
                            callback.onResult(false);
                        }
                    }
                }, null);

        if (!dispatched && callback != null) {
            callback.onResult(false);
        }
    }

    // ------------------------------------------------------------ 文本输入

    /**
     * 向当前聚焦的输入框写入文本。
     *
     * <p>优先使用 {@code ACTION_SET_TEXT}（一次写入，速度快且不会触发候选词）；
     * 若目标节点不支持，则退化为逐个字符粘贴（由 {@link InputHelper} 完成）。
     *
     * @return 是否通过无障碍接口成功写入
     */
    public boolean setTextOnFocused(String text) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) {
            return false;
        }
        AccessibilityNodeInfo focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if (focused == null) {
            return false;
        }
        Bundle args = new Bundle();
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text);
        return focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args);
    }

    /** v2.26.4 获取当前聚焦的可编辑节点（供逐字符输入锁定目标复用）。 */
    @Nullable
    public AccessibilityNodeInfo findFocusedEditable() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) {
            return null;
        }
        AccessibilityNodeInfo focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        return (focused != null && focused.isEditable()) ? focused : null;
    }

    /** v2.26.3 当前聚焦输入框的原文本；无焦点/不可编辑返回 null。 */
    @Nullable
    public String getFocusedText() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) {
            return null;
        }
        AccessibilityNodeInfo focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if (focused == null || !focused.isEditable()) {
            return null;
        }
        CharSequence t = focused.getText();
        return t == null ? "" : t.toString();
    }

    /** v2.25.10 当前是否存在可编辑的聚焦控件。 */
    public boolean hasFocusedEditable() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) {
            return false;
        }
        AccessibilityNodeInfo focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        return focused != null && focused.isEditable();
    }

    /**
     * v2.25.10 对聚焦输入框发送回车：优先 IME 确认动作，
     * 不支持时退化为点击该控件（多数搜索/聊天框等效发送）。
     */
    public boolean pressEnterOnFocused() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) {
            return false;
        }
        AccessibilityNodeInfo focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if (focused == null) {
            return false;
        }
        try {
            if (android.os.Build.VERSION.SDK_INT >= 30
                    && focused.performAction(
                            0x00000080 /* ACTION_IME_ENTER */)) {
                return true;
            }
        } catch (Throwable ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "ZdjlAccessibilityService Throwable: " + ignored);
        }
        return focused.performAction(AccessibilityNodeInfo.ACTION_CLICK);
    }

    /** 在当前界面按文本查找节点，返回第一个匹配的可点击节点，找不到返回 null。 */
    @Nullable
    public AccessibilityNodeInfo findByText(String text) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) {
            return null;
        }
        List<AccessibilityNodeInfo> nodes =
                root.findAccessibilityNodeInfosByText(text);
        if (nodes == null || nodes.isEmpty()) {
            return null;
        }
        return nodes.get(0);
    }

    /** v2.26.9 按文本查找全部匹配节点（供「第 n 个/最后一个」选择）。 */
    @NonNull
    public List<AccessibilityNodeInfo> findAllByText(String text) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) {
            return java.util.Collections.emptyList();
        }
        List<AccessibilityNodeInfo> nodes =
                root.findAccessibilityNodeInfosByText(text);
        return nodes == null ? java.util.Collections.emptyList() : nodes;
    }

    /**
     * v2.28.0 按控件 resource-id 名称查找全部匹配。
     * name 可填 "search_src_text"（自动补当前包名）或 "pkg:id/xxx"。
     */
    @NonNull
    public List<AccessibilityNodeInfo> findByViewIdName(String name) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null || name == null || name.isEmpty()) {
            return java.util.Collections.emptyList();
        }
        String full = name;
        if (full.startsWith("@id/")) {
            full = full.substring(4);
        }
        if (!full.contains(":id/")) {
            String pkg = root.getPackageName() == null
                    ? "" : root.getPackageName().toString();
            full = pkg + ":id/" + (full.startsWith("id/")
                    ? full.substring(3) : full);
        }
        List<AccessibilityNodeInfo> nodes =
                root.findAccessibilityNodeInfosByViewId(full);
        return nodes == null ? java.util.Collections.emptyList() : nodes;
    }

    /**
     * v2.27.1 剪贴板输入：对焦点框执行系统粘贴（ACTION_PASTE）。
     * 不附带剪贴板数据——由获得焦点的目标应用自行读取系统剪贴板
     * （悬浮窗服务自身在 Android 10+ 无权读取剪贴板）。
     */
    public boolean pasteOnFocused() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) {
            return false;
        }
        AccessibilityNodeInfo focused =
                root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if (focused == null || !focused.isEditable()) {
            return false;
        }
        try {
            return focused.performAction(
                    AccessibilityNodeInfo.ACTION_PASTE, null);
        } catch (Throwable t) {
            return false;
        }
    }

    /** v2.27.1 把焦点框光标移到指定位置（追加粘贴前用：移到文末）。 */
    public boolean selectEndOnFocused(int len) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) {
            return false;
        }
        AccessibilityNodeInfo focused =
                root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if (focused == null || !focused.isEditable()) {
            return false;
        }
        try {
            Bundle args = new Bundle();
            args.putInt(AccessibilityNodeInfo
                    .ACTION_ARGUMENT_SELECTION_START_INT, len);
            args.putInt(AccessibilityNodeInfo
                    .ACTION_ARGUMENT_SELECTION_END_INT, len);
            return focused.performAction(
                    AccessibilityNodeInfo.ACTION_SET_SELECTION, args);
        } catch (Throwable t) {
            return false;
        }
    }

    /** 取节点在屏幕上的中心点坐标。 */
    public static int[] centerOf(@NonNull AccessibilityNodeInfo node) {
        Rect r = new Rect();
        node.getBoundsInScreen(r);
        return new int[]{r.centerX(), r.centerY()};
    }

    // ------------------------------------------------------------ 控件识别查找

    /**
     * 选取用于控件识别的根节点。
     *
     * <p>选择顺序：① 有焦点的应用窗口（用户正在看的；多窗口同包名时
     * {@link #getRootInActiveWindow} 的"活动窗口"可能拿错——实测 MIUI 桌面
     * 同时存在桌面/负一屏两个 com.miui.home 窗口，画框位置会错乱）→
     * ② 活动窗口（非自身悬浮窗）→ ③ 可见面积最大的窗口兜底。
     * 始终跳过输入法与自身窗口。
     */
    private AccessibilityNodeInfo pickRoot() {
        List<AccessibilityWindowInfo> wins = null;
        try {
            wins = getWindows();
        } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "ZdjlAccessibilityService Exception: " + ignored);
        }
        AccessibilityNodeInfo bestRoot = null;
        long bestArea = -1;
        if (wins != null) {
            for (int i = 0; i < wins.size(); i++) {
                AccessibilityWindowInfo w = wins.get(i);
                if (w.getType() == AccessibilityWindowInfo.TYPE_INPUT_METHOD) {
                    continue;
                }
                AccessibilityNodeInfo r = w.getRoot();
                if (r == null || getPackageName().contentEquals(r.getPackageName())) {
                    continue;
                }
                if (w.isFocused()) {
                    return r;
                }
                Rect br = new Rect();
                r.getBoundsInScreen(br);
                long area = (long) br.width() * br.height();
                if (area > bestArea) {
                    bestArea = area;
                    bestRoot = r;
                }
            }
        }
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root != null && !getPackageName().contentEquals(root.getPackageName())) {
            return root;
        }
        return bestRoot != null ? bestRoot : root;
    }

    /**
     * 拾取用多窗口根列表（v2.17.1）：MIUI/HyperOS 等桌面焦点窗口树可能残缺
     * （childCount=0），只取一个窗口会漏控件；遍历除输入法与自身外的全部窗口。
     */
    private List<AccessibilityNodeInfo> pickRoots() {
        List<AccessibilityNodeInfo> out = new ArrayList<>();
        List<AccessibilityWindowInfo> wins = null;
        try {
            wins = getWindows();
        } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "ZdjlAccessibilityService Exception: " + ignored);
        }
        if (wins != null) {
            for (int i = 0; i < wins.size(); i++) {
                AccessibilityWindowInfo w = wins.get(i);
                if (w.getType() == AccessibilityWindowInfo.TYPE_INPUT_METHOD) {
                    continue;
                }
                AccessibilityNodeInfo r = w.getRoot();
                if (r == null || getPackageName().contentEquals(r.getPackageName())) {
                    continue;
                }
                // v2.18.7：先 refresh 再读（MIUI 上 QQ 等应用首次快照常残缺，
                // refresh 成功才能读出完整树；失败时保留原快照，不至于更糟）
                try {
                    r.refresh();
                } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "ZdjlAccessibilityService Exception: " + ignored);
        }
                out.add(r);
            }
        }
        AccessibilityNodeInfo active = getRootInActiveWindow();
        if (active != null && !getPackageName().contentEquals(active.getPackageName())) {
            boolean dup = false;
            for (AccessibilityNodeInfo r : out) {
                if (r.equals(active)) {
                    dup = true;
                    break;
                }
            }
            if (!dup) {
                out.add(active);
            }
        }
        // v2.18.4：事件源根兜底——getWindows() 缺失的应用（MIUI 上如 QQ）
        // 用最近无障碍事件爬到的根补上
        if (lastEventRoot != null) {
            boolean dup = false;
            for (AccessibilityNodeInfo r : out) {
                CharSequence p1 = r.getPackageName();
                if (p1 != null && p1.toString().contentEquals(lastEventRootPkg)) {
                    dup = true;
                    break;
                }
            }
            if (!dup && !getPackageName().contentEquals(lastEventRootPkg)) {
                out.add(lastEventRoot);
            }
        }
        return out;
    }

    /**
     * 拾取诊断：返回当前无障碍通道能看到的窗口情况
     * （活动窗口根包名 + 各窗口类型/包名/焦点），悬浮层实时显示，
     * 用于在 ROM 差异导致取不到节点时快速定位。
     */
    public String pickDiag() {
        StringBuilder sb = new StringBuilder();
        AccessibilityNodeInfo root = getRootInActiveWindow();
        sb.append("活动根:").append(root == null ? "null" : root.getPackageName());
        List<AccessibilityWindowInfo> wins;
        try {
            wins = getWindows();
        } catch (Exception e) {
            sb.append(" 窗口列表异常:").append(e.getClass().getSimpleName());
            return sb.toString();
        }
        sb.append(" 窗口数:").append(wins == null ? "null" : wins.size());
        if (wins != null) {
            for (int i = 0; i < wins.size() && i < 6; i++) {
                AccessibilityWindowInfo w = wins.get(i);
                AccessibilityNodeInfo r = w.getRoot();
                sb.append(" [t").append(w.getType()).append(':')
                        .append(r == null ? "无根" : r.getPackageName());
                if (r != null) {
                    sb.append('/').append(r.getChildCount()).append("子");
                    // v2.18.7：显示该窗口 BFS 实际可读节点数（ROM 隐藏子树时远小于 childCount）
                    sb.append('=').append(bfsCount(r)).append("读");
                }
                if (w.isFocused()) {
                    sb.append("/焦点");
                }
                sb.append(']');
            }
        }
        sb.append(" 框:").append(visibleNodeRects().size())
                .append('/').append(allNodeRects().size());
        Rect rb = pickRootBounds();
        sb.append(" 根框:").append(rb == null ? "null"
                : "(" + rb.left + "," + rb.top + "," + rb.right + "," + rb.bottom + ")");
        return sb.toString();
    }

    /** 诊断用：BFS 统计一个窗口根实际可读出的节点数（含根）。 */
    private int bfsCount(AccessibilityNodeInfo root) {
        int count = 0;
        java.util.ArrayDeque<AccessibilityNodeInfo> queue = new java.util.ArrayDeque<>();
        queue.add(root);
        int guard = 0;
        while (!queue.isEmpty() && guard++ < 2000) {
            AccessibilityNodeInfo n = queue.poll();
            if (n == null) {
                continue;
            }
            count++;
            for (int i = 0; i < n.getChildCount() && guard < 2000; i++) {
                AccessibilityNodeInfo c = n.getChild(i);
                if (c != null) {
                    queue.add(c);
                }
            }
        }
        return count;
    }

    /** 返回 pickRoot 选中根节点的屏幕区域（拾取层画青色标定框用），拿不到返回 null。 */
    public Rect pickRootBounds() {
        AccessibilityNodeInfo root = pickRoot();
        if (root == null) {
            return null;
        }
        Rect r = new Rect();
        root.getBoundsInScreen(r);
        return r;
    }

    /**
     * 遍历当前窗口的控件树（BFS，近似屏幕顺序），返回匹配特征且可见、
     * 与识别区域相交的节点。供「控件识别」节点执行与拾取层画框共用。
     *
     * <p>四轮兜底：标准可见过滤 → 全量（MIUI 等桌面可见位可能整树为 false）
     * → 文本包含退化（可见）→ 文本包含退化（全量）。
     *
     * @param matchType 0=文本,1=类名,2=描述（见 {@link Action#MATCH_TYPES}）
     * @param value     特征值；为空返回空列表
     * @param region    识别区域 {x1,y1,x2,y2}；全 0 表示全屏；传 null 也表示全屏
     */
    public List<AccessibilityNodeInfo> findNodes(int matchType, String value, int[] region) {
        return findNodes(matchType, value, region, false);
    }

    /**
     * 按特征查找节点（v2.15.0 增加 clickOnly 过滤）。
     *
     * @param clickOnly true=仅匹配 isClickable() 的节点
     */
    public List<AccessibilityNodeInfo> findNodes(int matchType, String value, int[] region,
                                                 boolean clickOnly) {
        List<AccessibilityNodeInfo> out = new ArrayList<>();
        if (value == null || value.isEmpty()) {
            return out;
        }
        AccessibilityNodeInfo root = pickRoot();
        if (root == null) {
            return out;
        }
        Rect area = new Rect();
        if (region != null && region.length == 4
                && (region[0] != 0 || region[1] != 0
                || region[2] != 0 || region[3] != 0)) {
            area.set(Math.min(region[0], region[2]), Math.min(region[1], region[3]),
                    Math.max(region[0], region[2]), Math.max(region[1], region[3]));
        } else {
            root.getBoundsInScreen(area);
        }
        collectMatches(out, root, area, matchType, value, true, false, clickOnly);
        if (out.isEmpty()) {
            // MIUI 等桌面可见位整树为 false，标准口径拿不到时全量兜底
            collectMatches(out, root, area, matchType, value, false, false, clickOnly);
        }
        if (out.isEmpty() && matchType == 0) {
            // 文本精确匹配为空时退化为包含匹配（容忍手填不完整的特征文本）
            collectMatches(out, root, area, matchType, value, true, true, clickOnly);
            if (out.isEmpty()) {
                collectMatches(out, root, area, matchType, value, false, true, clickOnly);
            }
        }
        return out;
    }

    /** BFS 收集匹配节点；requireVisible 控制可见位过滤，containsFallback 启用文本包含退化。 */
    private void collectMatches(List<AccessibilityNodeInfo> out, AccessibilityNodeInfo root,
                                Rect area, int matchType, String value,
                                boolean requireVisible, boolean containsFallback,
                                boolean clickOnly) {
        java.util.ArrayDeque<AccessibilityNodeInfo> queue = new java.util.ArrayDeque<>();
        queue.add(root);
        int guard = 0;
        while (!queue.isEmpty() && guard++ < 3000) {
            AccessibilityNodeInfo n = queue.poll();
            if (n == null) {
                continue;
            }
            Rect r = new Rect();
            n.getBoundsInScreen(r);
            if (r.isEmpty() || !Rect.intersects(r, area)) {
                continue;
            }
            if (requireVisible && !n.isVisibleToUser()) {
                continue;
            }
            if (clickOnly && !n.isClickable()) {
                continue;
            }
            boolean ok = containsFallback
                    ? matchType == 0 && n.getText() != null
                    && n.getText().toString().contains(value)
                    : nodeMatches(n, matchType, value);
            if (ok) {
                out.add(n);
            }
            for (int i = 0; i < n.getChildCount() && guard < 3000; i++) {
                AccessibilityNodeInfo child = n.getChild(i);
                if (child != null) {
                    queue.add(child);
                }
            }
        }
    }

    /**
     * 多特征查找（v2.16.9「节点位置」）：文字(text+matchType)、控件ID、类名、描述、
     * 包名、深度全部非空条件 AND 组合；value 为空时主特征不参与过滤。
     */
    public List<AccessibilityNodeInfo> findNodesMulti(int matchType, String value,
                                                      String idRes, String cls,
                                                      String desc, String pkg,
                                                      int depth, int[] region,
                                                      boolean clickOnly) {
        return findNodesMulti(matchType, value, idRes, cls, desc, pkg,
                depth, region, clickOnly, null);
    }

    public List<AccessibilityNodeInfo> findNodesMulti(int matchType, String value,
                                                      String idRes, String cls,
                                                      String desc, String pkg,
                                                      int depth, int[] region,
                                                      boolean clickOnly,
                                                      String path) {
        return findNodesMulti(matchType, value, idRes, cls, desc, pkg,
                depth, region, clickOnly, path, null, 0, 0, false);
    }

    /**
     * v2.24.20：完整查找——追加子文本锚（subText）、尺寸约束（sw/sh，25% 容差）、
     * 仅应用主窗口（appWin，排除输入法/系统弹窗）。
     */
    public List<AccessibilityNodeInfo> findNodesMulti(int matchType, String value,
                                                      String idRes, String cls,
                                                      String desc, String pkg,
                                                      int depth, int[] region,
                                                      boolean clickOnly,
                                                      String path,
                                                      String subText,
                                                      int sw, int sh,
                                                      boolean appWin) {
        List<AccessibilityNodeInfo> out = new ArrayList<>();
        boolean hasText = value != null && !value.isEmpty();
        boolean hasId = idRes != null && !idRes.isEmpty();
        boolean hasCls = cls != null && !cls.isEmpty();
        boolean hasDesc = desc != null && !desc.isEmpty();
        boolean hasPkg = pkg != null && !pkg.isEmpty();
        boolean hasPath = path != null && !path.isEmpty();
        boolean hasSub = subText != null && !subText.isEmpty();
        boolean hasSize = sw > 0 && sh > 0;
        if (!hasText && !hasId && !hasCls && !hasDesc && !hasPkg
                && depth < 0 && !hasPath && !hasSub && !hasSize) {
            return out;
        }
        // v2.24.20：应用主窗口包名集合（排除输入法/系统弹窗）
        java.util.Set<String> appPkgs = null;
        if (appWin && getWindows() != null) {
            appPkgs = new java.util.HashSet<>();
            for (android.view.accessibility.AccessibilityWindowInfo w
                    : getWindows()) {
                if (w.getType() == android.view.accessibility
                        .AccessibilityWindowInfo.TYPE_APPLICATION
                        && w.getRoot() != null) {
                    CharSequence p = w.getRoot().getPackageName();
                    if (p != null) {
                        appPkgs.add(p.toString());
                    }
                }
            }
        }
        // v2.17.2：遍历全部窗口（与拾取侧一致；MIUI 桌面单窗口树残缺会找不到节点）
        List<AccessibilityNodeInfo> roots = pickRoots();
        if (roots.isEmpty()) {
            return out;
        }
        boolean hasRegion = region != null && region.length == 4
                && (region[0] != 0 || region[1] != 0
                || region[2] != 0 || region[3] != 0);
        Rect area = new Rect();
        if (hasRegion) {
            area.set(Math.min(region[0], region[2]), Math.min(region[1], region[3]),
                    Math.max(region[0], region[2]), Math.max(region[1], region[3]));
        }
        for (AccessibilityNodeInfo root : roots) {
            if (!hasRegion) {
                root.getBoundsInScreen(area);
            }
            for (int pass = 0; pass < 2 && out.isEmpty(); pass++) {
                boolean requireVisible = pass == 0;
            // BFS 带深度：根深度 0
            java.util.ArrayDeque<AccessibilityNodeInfo> queue =
                    new java.util.ArrayDeque<>();
            java.util.ArrayDeque<Integer> depths = new java.util.ArrayDeque<>();
            queue.add(root);
            depths.add(0);
            int guard = 0;
            while (!queue.isEmpty() && guard++ < 3000) {
                AccessibilityNodeInfo n = queue.poll();
                int d = depths.poll();
                if (n == null) {
                    continue;
                }
                Rect r = new Rect();
                n.getBoundsInScreen(r);
                if (r.isEmpty() || !Rect.intersects(r, area)) {
                    continue;
                }
                if (requireVisible && !n.isVisibleToUser()) {
                    continue;
                }
                if (clickOnly && !n.isClickable()) {
                    continue;
                }
                boolean ok = (!hasText || nodeMatches(n, matchType, value))
                        && (!hasId || matchViewId(n, idRes))
                        && (!hasCls || matchContains(n.getClassName(), cls))
                        && (!hasDesc || matchEquals(n.getContentDescription(), desc))
                        && (!hasPkg || matchContains(n.getPackageName(), pkg))
                        && (depth < 0 || d == depth)
                        && (!hasPath || matchPath(n, path))
                        && (!hasSub || matchSubText(n, subText))
                        && (!hasSize || matchSize(n, sw, sh))
                        && (appPkgs == null
                            || (n.getPackageName() != null
                                && appPkgs.contains(
                                    n.getPackageName().toString())));
                if (ok) {
                    out.add(n);
                }
                for (int i = 0; i < n.getChildCount() && guard < 3000; i++) {
                    AccessibilityNodeInfo child = n.getChild(i);
                    if (child != null) {
                        queue.add(child);
                        depths.add(d + 1);
                    }
                }
            }
            // 文本精确为空时第二退包含退化（与 findNodes 行为一致）
            if (pass == 0 && hasText && matchType == 0 && out.isEmpty()) {
                List<AccessibilityNodeInfo> fuzzy = new ArrayList<>();
                java.util.ArrayDeque<AccessibilityNodeInfo> q2 =
                        new java.util.ArrayDeque<>();
                java.util.ArrayDeque<Integer> d2 = new java.util.ArrayDeque<>();
                q2.add(root);
                d2.add(0);
                int g2 = 0;
                while (!q2.isEmpty() && g2++ < 3000) {
                    AccessibilityNodeInfo n = q2.poll();
                    int dd = d2.poll();
                    if (n == null) {
                        continue;
                    }
                    Rect r = new Rect();
                    n.getBoundsInScreen(r);
                    if (r.isEmpty() || !Rect.intersects(r, area)) {
                        continue;
                    }
                    CharSequence t = n.getText();
                    boolean ok = t != null && t.toString().contains(value)
                            && (!hasId || matchViewId(n, idRes))
                            && (!hasCls || matchContains(n.getClassName(), cls))
                            && (!hasDesc || matchEquals(n.getContentDescription(), desc))
                            && (!hasPkg || matchContains(n.getPackageName(), pkg))
                            && (depth < 0 || dd == depth);
                    if (ok) {
                        fuzzy.add(n);
                    }
                    for (int i = 0; i < n.getChildCount() && g2 < 3000; i++) {
                        AccessibilityNodeInfo child = n.getChild(i);
                        if (child != null) {
                            q2.add(child);
                            d2.add(dd + 1);
                        }
                    }
                }
                out.addAll(fuzzy);
            }
            }
        }
        return out;
    }

    /**
     * 控件路径匹配（v2.24.17）：从目标沿 getParent 爬到窗口根，收集类名简单名，
     * 反转拼接成 "A/B/C" 与 path 忽略大小写比较。
     */
    private static boolean matchPath(AccessibilityNodeInfo n, String path) {
        if (path == null || path.isEmpty()) {
            return true;
        }
        java.util.ArrayDeque<String> chain = new java.util.ArrayDeque<>();
        AccessibilityNodeInfo cur = n;
        int g = 0;
        while (cur != null && g++ < 60) {
            CharSequence c = cur.getClassName();
            String s = c == null ? "?" : c.toString();
            int dot = s.lastIndexOf('.');
            chain.push(dot >= 0 && dot < s.length() - 1
                    ? s.substring(dot + 1) : s);
            cur = cur.getParent();
        }
        StringBuilder sb = new StringBuilder();
        for (String s : chain) {
            if (sb.length() > 0) {
                sb.append('/');
            }
            sb.append(s);
        }
        return sb.toString().equalsIgnoreCase(path);
    }

    /** v2.24.20：子文本锚——目标自身或子树（限深 6 层）内存在该文字/描述的节点。 */
    private static boolean matchSubText(AccessibilityNodeInfo n,
                                        String subText) {
        java.util.ArrayDeque<AccessibilityNodeInfo> q =
                new java.util.ArrayDeque<>();
        q.add(n);
        int guard = 0;
        while (!q.isEmpty() && guard++ < 80) {
            AccessibilityNodeInfo c = q.poll();
            if (c == null) {
                continue;
            }
            CharSequence t = c.getText();
            CharSequence d = c.getContentDescription();
            if ((t != null && subText.equals(t.toString()))
                    || (d != null && subText.equals(d.toString()))) {
                return true;
            }
            if (guard < 70) {
                for (int i = 0; i < c.getChildCount() && guard < 80; i++) {
                    AccessibilityNodeInfo ch = c.getChild(i);
                    if (ch != null) {
                        q.add(ch);
                    }
                }
            }
        }
        return false;
    }

    /** v2.24.20：尺寸约束——宽高误差在冻结值的 25% 内视为同一类控件。 */
    private static boolean matchSize(AccessibilityNodeInfo n,
                                     int sw, int sh) {
        Rect r = new Rect();
        n.getBoundsInScreen(r);
        if (r.isEmpty()) {
            return false;
        }
        int w = r.width();
        int h = r.height();
        return Math.abs(w - sw) <= sw * 0.25f
                && Math.abs(h - sh) <= sh * 0.25f;
    }

    private static boolean matchContains(CharSequence actual, String want) {
        return actual != null && actual.toString().toLowerCase().contains(
                want.toLowerCase());
    }

    private static boolean matchEquals(CharSequence actual, String want) {
        return actual != null && want.equals(actual.toString());
    }

    /** 控件 ID 匹配：支持 "pkg:id/name" 完整形式或裸 "name"（剥包名前缀比较）。 */
    private static boolean matchViewId(AccessibilityNodeInfo n, String value) {
        CharSequence idRes = n.getViewIdResourceName();
        if (idRes == null) {
            return false;
        }
        String id = idRes.toString();
        if (id.equals(value)) {
            return true;
        }
        int slash = id.lastIndexOf('/');
        String bare = slash >= 0 && slash < id.length() - 1
                ? id.substring(slash + 1) : id;
        int vSlash = value.lastIndexOf('/');
        String vBare = vSlash >= 0 && vSlash < value.length() - 1
                ? value.substring(vSlash + 1) : value;
        if (bare.equals(vBare)) {
            return true;
        }
        // v2.24.20：序号无关兜底——"item_3" vs "item_7" 这类自增序号 ID
        // 剥掉尾部数字后前缀一致即视为同类
        String bareP = bare.replaceAll("\\d+$", "");
        String vBareP = vBare.replaceAll("\\d+$", "");
        return !bareP.isEmpty() && !vBareP.isEmpty()
                && bareP.equalsIgnoreCase(vBareP);
    }

    /**
     * 特征匹配：文本按精确匹配（找不到调用方可退化为包含再查一次），类名/描述用包含，
     * 控件ID 支持 "pkg:id/name" 完整形式或裸 "name"（剥包名前缀比较）。
     */
    private boolean nodeMatches(AccessibilityNodeInfo n, int matchType, String value) {
        switch (matchType) {
            case 0: {
                CharSequence t = n.getText();
                return t != null && value.equals(t.toString());
            }
            case 1: {
                CharSequence c = n.getClassName();
                return c != null && c.toString().toLowerCase().contains(
                        value.toLowerCase());
            }
            case 2: {
                CharSequence d = n.getContentDescription();
                return d != null && value.equals(d.toString());
            }
            case 4: {
                // v2.24.17：文本正则匹配（find 语义，支持部分匹配）
                try {
                    CharSequence t = n.getText();
                    return t != null && java.util.regex.Pattern.compile(value)
                            .matcher(t.toString()).find();
                } catch (Exception e) {
                    return false;
                }
            }
            case 3: {
                CharSequence idRes = n.getViewIdResourceName();
                if (idRes == null) {
                    return false;
                }
                String id = idRes.toString();
                if (id.equals(value)) {
                    return true;
                }
                // 裸名比较："pkg:id/name" vs "name"，或反过来
                int slash = id.lastIndexOf('/');
                String bare = slash >= 0 && slash < id.length() - 1
                        ? id.substring(slash + 1) : id;
                int vSlash = value.lastIndexOf('/');
                String vBare = vSlash >= 0 && vSlash < value.length() - 1
                        ? value.substring(vSlash + 1) : value;
                return bare.equals(vBare);
            }
            default:
                return false;
        }
    }

    /**
     * 收集当前窗口全部可见节点的屏幕区域（拾取层画红框用），
     * 与节点一一对应（调用方按命中区域反查特征）。
     */
    public List<Rect> visibleNodeRects() {
        return collectNodeRects(true);
    }

    /**
     * 收集当前窗口全部节点的屏幕区域（不做可见位过滤）。
     *
     * <p>部分 ROM（如小米 MIUI/HyperOS）对无障碍上报的可见位有怪癖，
     * 桌面等场景下 {@code isVisibleToUser()} 可能整树为 false，
     * 按可见过滤会一颗节点都拿不到——拾取画框时先取全量兜底。
     */
    public List<Rect> allNodeRects() {
        return collectNodeRects(false);
    }

    private List<Rect> collectNodeRects(boolean requireVisible) {
        List<Rect> out = new ArrayList<>();
        AccessibilityNodeInfo root = pickRoot();
        if (root == null) {
            return out;
        }
        java.util.ArrayDeque<AccessibilityNodeInfo> queue = new java.util.ArrayDeque<>();
        queue.add(root);
        int guard = 0;
        while (!queue.isEmpty() && guard++ < 3000) {
            AccessibilityNodeInfo n = queue.poll();
            if (n == null) {
                continue;
            }
            if (!requireVisible || n.isVisibleToUser()) {
                Rect r = new Rect();
                n.getBoundsInScreen(r);
                if (!r.isEmpty()) {
                    out.add(r);
                }
            }
            for (int i = 0; i < n.getChildCount() && guard < 3000; i++) {
                AccessibilityNodeInfo child = n.getChild(i);
                if (child != null) {
                    queue.add(child);
                }
            }
        }
        return out;
    }

    /**
     * 收集「有特征（文本/描述）」节点的屏幕区域与特征文本，供拾取层画带标签的红框。
     *
     * <p>只画有身份的控件（图标带应用名、按钮带文字），跳过空白容器/槽位——
     * MIUI 桌面树里存在与显示内容无关的固定槽位层，全量画框会与真实控件错位，
     * 带标签的框即使坐标有偏差也能看出「这个框代表哪个控件」。
     */
    public List<android.util.Pair<Rect, String>> labelledNodeRects() {
        List<android.util.Pair<Rect, String>> out = new ArrayList<>();
        // v2.17.1：遍历全部窗口（MIUI 桌面单窗口树可能残缺）
        for (AccessibilityNodeInfo root : pickRoots()) {
            java.util.ArrayDeque<AccessibilityNodeInfo> queue =
                    new java.util.ArrayDeque<>();
            queue.add(root);
            int guard = 0;
            while (!queue.isEmpty() && guard++ < 3000) {
                AccessibilityNodeInfo n = queue.poll();
                if (n == null) {
                    continue;
                }
                CharSequence t = n.getText();
                CharSequence d = n.getContentDescription();
                String label = null;
                if (t != null && t.length() > 0) {
                    label = t.toString();
                } else if (d != null && d.length() > 0) {
                    label = d.toString();
                }
                if (label != null) {
                    Rect r = new Rect();
                    n.getBoundsInScreen(r);
                    if (!r.isEmpty()) {
                        out.add(new android.util.Pair<>(r, label));
                    }
                }
                for (int i = 0; i < n.getChildCount() && guard < 3000; i++) {
                    AccessibilityNodeInfo child = n.getChild(i);
                    if (child != null) {
                        queue.add(child);
                    }
                }
            }
        }
        return out;
    }

    /**
     * 收集「可点击但无文字」节点的屏幕区域（v2.24.7 拾取层补框用）。
     *
     * <p>拾取层默认只画带文本/描述的控件（防 MIUI 槽位层错位），纯图标按钮
     * 等无文字控件因此没有框。本方法补充这类节点：可点击、无文字、
     * 面积不超过 maxArea（由调用方按真实屏幕比例算，滤掉整页容器）、
     * 且不包含任何已画框的带标签控件（避免父子重复画框）。
     */
    public List<Rect> actionableNodeRects(List<Rect> labelledRects,
                                          int maxArea) {
        List<Rect> out = new ArrayList<>();
        for (AccessibilityNodeInfo root : pickRoots()) {
            java.util.ArrayDeque<AccessibilityNodeInfo> queue =
                    new java.util.ArrayDeque<>();
            queue.add(root);
            int guard = 0;
            while (!queue.isEmpty() && guard++ < 3000) {
                AccessibilityNodeInfo n = queue.poll();
                if (n == null) {
                    continue;
                }
                if (n.isClickable()) {
                    CharSequence t = n.getText();
                    CharSequence d = n.getContentDescription();
                    boolean noLabel = (t == null || t.length() == 0)
                            && (d == null || d.length() == 0);
                    if (noLabel) {
                        Rect r = new Rect();
                        n.getBoundsInScreen(r);
                        if (!r.isEmpty() && (long) r.width() * r.height()
                                <= maxArea) {
                            boolean wrapsLabel = false;
                            if (labelledRects != null) {
                                for (Rect lr : labelledRects) {
                                    if (r.contains(lr)) {
                                        wrapsLabel = true;
                                        break;
                                    }
                                }
                            }
                            if (!wrapsLabel) {
                                out.add(r);
                            }
                        }
                    }
                }
                for (int i = 0; i < n.getChildCount() && guard < 3000; i++) {
                    AccessibilityNodeInfo child = n.getChild(i);
                    if (child != null) {
                        queue.add(child);
                    }
                }
            }
        }
        return out;
    }

    /**
     * 收集全部窗口所有非空节点的屏幕区域（v2.24.8 拾取层淡框用）：
     * 不做任何特征/可见性过滤，展示无障碍树里「能看到的一切」。
     * 有淡框没红/橙框 = 树里有但无文字不可点击；屏幕上可见但连淡框
     * 都没有 = 系统根本没上报该控件（无障碍能力边界）。
     */
    public List<Rect> allNodeRectsMulti() {
        List<Rect> out = new ArrayList<>();
        for (AccessibilityNodeInfo root : pickRoots()) {
            java.util.ArrayDeque<AccessibilityNodeInfo> queue =
                    new java.util.ArrayDeque<>();
            queue.add(root);
            int guard = 0;
            while (!queue.isEmpty() && guard++ < 3000) {
                AccessibilityNodeInfo n = queue.poll();
                if (n == null) {
                    continue;
                }
                Rect r = new Rect();
                n.getBoundsInScreen(r);
                if (!r.isEmpty()) {
                    out.add(r);
                }
                for (int i = 0; i < n.getChildCount() && guard < 3000; i++) {
                    AccessibilityNodeInfo child = n.getChild(i);
                    if (child != null) {
                        queue.add(child);
                    }
                }
            }
        }
        return out;
    }

    /** 按屏幕区域反查节点（拾取回填特征用）：返回 bounds 等于该区域的第一个节点。 */
    @Nullable
    public AccessibilityNodeInfo nodeAtRect(Rect target) {
        AccessibilityNodeInfo root = pickRoot();
        if (root == null) {
            return null;
        }
        java.util.ArrayDeque<AccessibilityNodeInfo> queue = new java.util.ArrayDeque<>();
        queue.add(root);
        int guard = 0;
        while (!queue.isEmpty() && guard++ < 3000) {
            AccessibilityNodeInfo n = queue.poll();
            if (n == null) {
                continue;
            }
            // 不做可见位过滤：拾取框来自全量矩形，MIUI 等 ROM 可见位可能整树为 false
            Rect r = new Rect();
            n.getBoundsInScreen(r);
            if (r.equals(target)) {
                return n;
            }
            for (int i = 0; i < n.getChildCount() && guard < 3000; i++) {
                AccessibilityNodeInfo child = n.getChild(i);
                if (child != null) {
                    queue.add(child);
                }
            }
        }
        return null;
    }

    /**
     * 在节点的子树里找「带特征（文本/描述）」且面积最小的子孙。
     * 点在容器（无文本）上时，自动抓容器内的图标/文字，找不到返回 null。
     */
    @Nullable
    public AccessibilityNodeInfo findLabelledDescendant(AccessibilityNodeInfo node) {
        if (node == null) {
            return null;
        }
        AccessibilityNodeInfo best = null;
        long bestArea = Long.MAX_VALUE;
        java.util.ArrayDeque<AccessibilityNodeInfo> queue = new java.util.ArrayDeque<>();
        queue.add(node);
        int guard = 0;
        while (!queue.isEmpty() && guard++ < 3000) {
            AccessibilityNodeInfo n = queue.poll();
            if (n == null) {
                continue;
            }
            boolean hasLabel = (n.getText() != null && n.getText().length() > 0)
                    || (n.getContentDescription() != null
                    && n.getContentDescription().length() > 0);
            if (hasLabel && !n.equals(node)) {
                Rect r = new Rect();
                n.getBoundsInScreen(r);
                long area = (long) r.width() * r.height();
                if (area > 0 && area < bestArea) {
                    bestArea = area;
                    best = n;
                }
            }
            for (int i = 0; i < n.getChildCount() && guard < 3000; i++) {
                AccessibilityNodeInfo child = n.getChild(i);
                if (child != null) {
                    queue.add(child);
                }
            }
        }
        return best;
    }

    /**
     * 布局分析快照节点（v2.18.5）：拾取时刻冻结的控件信息。
     * v2.24.16：f[0..10] 特征位 —— 0恒真(全部) 1可点击 2叶子 3可输入
     * 4有文本 5有描述 6有ID(控件身份) 7可长按 8可滑动 9可双击(无独立标志，
     * 与可点击一致) 10可聚焦。
     */
    public static final class NodeSnap {
        public final Rect r;
        public final boolean[] f = new boolean[11];

        NodeSnap(Rect r, AccessibilityNodeInfo n, int childCount) {
            this.r = r;
            f[0] = true;
            f[1] = n.isClickable();
            f[2] = childCount == 0;
            f[3] = n.isEditable();
            CharSequence t = n.getText();
            CharSequence d = n.getContentDescription();
            f[4] = t != null && t.length() > 0;
            f[5] = d != null && d.length() > 0;
            f[6] = n.getViewIdResourceName() != null;
            f[7] = n.isLongClickable();
            f[8] = n.isScrollable();
            f[9] = n.isClickable();
            f[10] = n.isFocusable();
        }
    }

    /**
     * 布局分析快照（v2.18.5）：一次 BFS 冻结当前全部窗口的控件信息，
     * 之后的分析面板/高亮都用这份快照，不再实时读树（ROM 快照时好时坏）。
     */
    public List<NodeSnap> snapshotAnalysisNodes() {
        List<NodeSnap> out = new ArrayList<>();
        for (AccessibilityNodeInfo root : pickRoots()) {
            java.util.ArrayDeque<AccessibilityNodeInfo> queue =
                    new java.util.ArrayDeque<>();
            queue.add(root);
            int guard = 0;
            while (!queue.isEmpty() && guard++ < 3000) {
                AccessibilityNodeInfo n = queue.poll();
                if (n == null) {
                    continue;
                }
                Rect r = new Rect();
                n.getBoundsInScreen(r);
                if (!r.isEmpty()) {
                    out.add(new NodeSnap(r, n, n.getChildCount()));
                }
                for (int i = 0; i < n.getChildCount() && guard < 3000; i++) {
                    AccessibilityNodeInfo c = n.getChild(i);
                    if (c != null) {
                        queue.add(c);
                    }
                }
            }
        }
        return out;
    }

    /**
     * 从快照按位掩码过滤（v2.24.16 支持多选 AND）：mask 第 b 位 = 要求特征 b。
     * 返回高亮区域与 11 项计数（counts[b] = 满足特征 b 的节点数，counts[0] = 全部）。
     */
    public android.util.Pair<List<Rect>, int[]> analysisScanFrom(
            List<NodeSnap> snap, int mask) {
        List<Rect> rects = new ArrayList<>();
        int[] counts = new int[11];
        if (snap == null) {
            return new android.util.Pair<>(rects, counts);
        }
        for (NodeSnap s : snap) {
            for (int b = 0; b <= 10; b++) {
                if (s.f[b]) {
                    counts[b]++;
                }
            }
            if (matchMask(s.f, mask)) {
                rects.add(s.r);
            }
        }
        return new android.util.Pair<>(rects, counts);
    }

    /** 节点是否满足掩码里全部勾选的特征（bit0=全部恒真；mask=0 视为全部）。 */
    private static boolean matchMask(boolean[] f, int mask) {
        for (int b = 1; b <= 10; b++) {
            if ((mask & (1 << b)) != 0 && !f[b]) {
                return false;
            }
        }
        return true;
    }

    /**
     * 布局分析扫描（v2.18.3，v2.24.16 位掩码多选）：实时 BFS 产出当前
     * 掩码条件的高亮区域与 11 项特征计数。
     */
    public android.util.Pair<List<Rect>, int[]> analysisScan(int mask) {
        List<Rect> rects = new ArrayList<>();
        int[] counts = new int[11];
        for (AccessibilityNodeInfo root : pickRoots()) {
            java.util.ArrayDeque<AccessibilityNodeInfo> queue =
                    new java.util.ArrayDeque<>();
            queue.add(root);
            int guard = 0;
            while (!queue.isEmpty() && guard++ < 3000) {
                AccessibilityNodeInfo n = queue.poll();
                if (n == null) {
                    continue;
                }
                Rect r = new Rect();
                n.getBoundsInScreen(r);
                if (!r.isEmpty()) {
                    boolean[] f = nodeFlags(n, n.getChildCount());
                    for (int b = 0; b <= 10; b++) {
                        if (f[b]) {
                            counts[b]++;
                        }
                    }
                    if (matchMask(f, mask)) {
                        rects.add(r);
                    }
                }
                for (int i = 0; i < n.getChildCount() && guard < 3000; i++) {
                    AccessibilityNodeInfo c = n.getChild(i);
                    if (c != null) {
                        queue.add(c);
                    }
                }
            }
        }
        return new android.util.Pair<>(rects, counts);
    }

    /** 实时读取节点特征位（与 NodeSnap 的 f 数组同义）。 */
    private static boolean[] nodeFlags(AccessibilityNodeInfo n,
                                       int childCount) {
        boolean[] f = new boolean[11];
        f[0] = true;
        f[1] = n.isClickable();
        f[2] = childCount == 0;
        f[3] = n.isEditable();
        CharSequence t = n.getText();
        CharSequence d = n.getContentDescription();
        f[4] = t != null && t.length() > 0;
        f[5] = d != null && d.length() > 0;
        f[6] = n.getViewIdResourceName() != null;
        f[7] = n.isLongClickable();
        f[8] = n.isScrollable();
        f[9] = n.isClickable();
        f[10] = n.isFocusable();
        return f;
    }

    /**
     * 点选式拾取：返回包含该屏幕点且面积最小的节点（最具体控件），
     * 找不到返回 null。点击坐标来自用户手指，比预画框的布局更可靠，
     * 不受 MIUI 等桌面隐藏槽位层、可见位上报异常的影响。
     */
    @Nullable
    /** 布局分析（v2.24.16 位掩码）：收集满足全部勾选特征的节点区域（mask=0 视为全部）。 */
    public List<Rect> collectAnalysisRects(int mask) {
        List<Rect> out = new ArrayList<>();
        // v2.17.1：遍历全部窗口（MIUI 桌面单窗口树可能残缺）
        for (AccessibilityNodeInfo root : pickRoots()) {
            java.util.ArrayDeque<AccessibilityNodeInfo> queue =
                    new java.util.ArrayDeque<>();
            queue.add(root);
            int guard = 0;
            while (!queue.isEmpty() && guard++ < 3000) {
                AccessibilityNodeInfo n = queue.poll();
                if (n == null) {
                    continue;
                }
                boolean ok = matchMask(nodeFlags(n, n.getChildCount()),
                        mask);
                if (ok) {
                    Rect r = new Rect();
                    n.getBoundsInScreen(r);
                    if (!r.isEmpty()) {
                        out.add(r);
                    }
                }
                for (int i = 0; i < n.getChildCount() && guard < 3000; i++) {
                    AccessibilityNodeInfo c = n.getChild(i);
                    if (c != null) {
                        queue.add(c);
                    }
                }
            }
        }
        return out;
    }

    public AccessibilityNodeInfo nodeAtPoint(int x, int y) {
        AccessibilityNodeInfo best = null;
        long bestArea = Long.MAX_VALUE;
        // v2.17.1：遍历全部窗口（MIUI 桌面单窗口树可能残缺）
        for (AccessibilityNodeInfo root : pickRoots()) {
            java.util.ArrayDeque<AccessibilityNodeInfo> queue =
                    new java.util.ArrayDeque<>();
            queue.add(root);
            int guard = 0;
            while (!queue.isEmpty() && guard++ < 3000) {
                AccessibilityNodeInfo n = queue.poll();
                if (n == null) {
                    continue;
                }
                Rect r = new Rect();
                n.getBoundsInScreen(r);
                if (!r.isEmpty() && r.contains(x, y)) {
                    long area = (long) r.width() * r.height();
                    if (area < bestArea) {
                        bestArea = area;
                        best = n;
                    }
                }
                for (int i = 0; i < n.getChildCount() && guard < 3000; i++) {
                    AccessibilityNodeInfo c = n.getChild(i);
                    if (c != null) {
                        queue.add(c);
                    }
                }
            }
        }
        return best;
    }

    // ------------------------------------------------------------ 全局按键

    public void pressBack() {
        performGlobalAction(GLOBAL_ACTION_BACK);
    }

    public void pressHome() {
        performGlobalAction(GLOBAL_ACTION_HOME);
    }

    public void openRecents() {
        performGlobalAction(GLOBAL_ACTION_RECENTS);
    }

    /** 是否为注释类动作——引擎用，放在这里以便服务与引擎共享判断。 */
    public static boolean isNoOp(Action action) {
        return action.getType() == Action.ActionType.COMMENT;
    }
}
