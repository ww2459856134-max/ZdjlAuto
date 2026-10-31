package com.zdjl.auto.record;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.zdjl.auto.model.Action;
import com.zdjl.auto.model.Script;
import com.zdjl.auto.service.ZdjlAccessibilityService;

import java.util.ArrayList;
import java.util.List;

/**
 * 录制会话：把 {@link RecordOverlay} 捕获到的原始手势翻译成 {@link Action} 序列。
 *
 * <p>翻译规则：
 * <ul>
 *   <li>两次操作之间的真实间隔 → 一条 {@code WAIT} 动作（超过阈值的间隔才补，
 *       避免脚本里塞满几十毫秒的无意义等待）；</li>
 *   <li>原地按下抬起 → 点击；按下超过 600ms 未移动 → 长按；</li>
 *   <li>有位移 → 滑动，采样真实时长。</li>
 * </ul>
 *
 * <p>同时负责把用户的手势"还"给下层应用——因为手势先被透明层吃掉了，
 * 必须由无障碍服务重新派发一次，否则用户在录制时会觉得屏幕失灵。
 */
public class RecordSession {

    /** 小于这个间隔就不生成等待动作。 */
    private static final long MIN_WAIT_TO_RECORD = 120;

    public interface Listener {
        void onActionRecorded(int totalActions);

        void onFinished(Script script);
    }

    private final Context context;
    private final Listener listener;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private final List<Action> actions = new ArrayList<>();
    private long lastActionTime;
    private boolean recording;

    public RecordSession(Context context, Listener listener) {
        this.context = context;
        this.listener = listener;
    }

    public void start(String scriptName) {
        actions.clear();
        actions.add(Action.comment("由录制生成，坐标基于当前设备分辨率"));
        lastActionTime = System.currentTimeMillis();
        recording = true;
    }

    /** 记录一次手势，并把它转发给下层应用。 */
    public void recordGesture(int x1, int y1, int x2, int y2, long duration, boolean isClick) {
        if (!recording) {
            return;
        }
        long now = System.currentTimeMillis();
        long gap = now - lastActionTime;
        if (gap >= MIN_WAIT_TO_RECORD) {
            actions.add(Action.ofWait(gap));
        }
        lastActionTime = now;

        if (isClick) {
            actions.add(Action.click(x1, y1));
        } else if (Math.abs(x2 - x1) <= 20 && Math.abs(y2 - y1) <= 20) {
            // 原地长时间按住
            actions.add(Action.longClick(x1, y1, Math.max(duration, 600)));
        } else {
            actions.add(Action.swipe(x1, y1, x2, y2, Math.max(duration, 100)));
        }

        forwardGesture(x1, y1, x2, y2, duration, isClick);

        if (listener != null) {
            listener.onActionRecorded(actions.size());
        }
    }

    /** 把捕获到的手势重新派发给下层应用。 */
    private void forwardGesture(int x1, int y1, int x2, int y2, long duration, boolean isClick) {
        dispatchTouchSampled(x1, y1, x2, y2, duration, isClick);
    }

    /** 把一次手势交给无障碍服务派发给下层应用。 */
    public static void dispatchTouchSampled(int x1, int y1, int x2, int y2,
                                            long duration, boolean isClick) {
        ZdjlAccessibilityService service = ZdjlAccessibilityService.get();
        if (service == null) {
            return;
        }
        if (isClick) {
            service.click(x1, y1, null);
        } else if (Math.abs(x2 - x1) <= 20 && Math.abs(y2 - y1) <= 20) {
            service.longClick(x1, y1, Math.max(duration, 600), null);
        } else {
            service.swipe(x1, y1, x2, y2, Math.max(duration, 100), null);
        }
    }

    /** 手动补一条等待动作（用户在悬浮窗上点"标记停顿"时用）。 */
    public void addManualWait(long millis) {
        if (!recording) {
            return;
        }
        actions.add(Action.ofWait(millis));
        lastActionTime = System.currentTimeMillis();
        if (listener != null) {
            listener.onActionRecorded(actions.size());
        }
    }

    /** 结束录制，产出脚本对象。 */
    public Script stop(String scriptName) {
        recording = false;
        Script script = new Script(scriptName);
        List<Action> copy = new ArrayList<>(actions);
        script.setActions(copy);
        if (listener != null) {
            listener.onFinished(script);
        }
        return script;
    }

    public boolean isRecording() {
        return recording;
    }

    public int getActionCount() {
        return actions.size();
    }

    public List<Action> getActions() {
        return actions;
    }
}
