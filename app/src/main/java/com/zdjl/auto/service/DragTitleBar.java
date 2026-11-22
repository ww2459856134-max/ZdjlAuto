package com.zdjl.auto.service;

import android.annotation.SuppressLint;
import android.content.Context;
import android.util.AttributeSet;
import android.util.DisplayMetrics;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;

/**
 * v2.37.38 照抄 TouchTool FloatViewParent 的拖动实现：
 * - onTouchEvent 处理 DOWN（记录坐标、接住事件流）+ MOVE（增量 params += d，
 *   逐帧 updateViewLayout）——与 TT 源码 ACTION_MOVE 分支一致
 * - onInterceptTouchEvent 照抄 TT：滑动超阈值(81=9px²)后接管子按钮上的手势，
 *   单击 ✕/🔍/⤢⤡ 不受影响
 * - 更新传窗口根视图（updateViewLayout 只接受 addView 的根视图）
 */
public class DragTitleBar extends FrameLayout {

    private static final int SLOP_SQ = 81; // TT 源码：dx*dx+dy*dy < 81 不算拖动

    private FloatingService s;
    private WindowManager.LayoutParams params;
    private View windowRoot;

    private float lastX, lastY;
    private boolean dragging;

    public DragTitleBar(Context context) {
        super(context);
    }

    public DragTitleBar(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    /** 面板窗口参数就绪后绑定（FloatingPanel.showPanel 调用）。 */
    public void bind(FloatingService svc, WindowManager.LayoutParams lp) {
        this.s = svc;
        this.params = lp;
        this.windowRoot = getRootView();
    }

    private void applyMove(float dx, float dy) {
        DisplayMetrics dm = s.getResources().getDisplayMetrics();
        int winW = windowRoot != null ? windowRoot.getWidth() : getWidth();
        int winH = windowRoot != null ? windowRoot.getHeight() : getHeight();
        params.x = (int) clamp(params.x + dx, 0, dm.widthPixels - winW);
        params.y = (int) clamp(params.y + dy, 0,
                dm.heightPixels - winH - FloatingDrag.statusBarPad());
        s.safeUpdate(windowRoot != null ? windowRoot : this, params);
    }

    private static float clamp(float v, float min, float max) {
        return Math.max(min, Math.min(max, v));
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent ev) {
        if (params == null) {
            return super.onInterceptTouchEvent(ev);
        }
        float x = ev.getRawX();
        float y = ev.getRawY();
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                dragging = false;
                lastX = x;
                lastY = y;
                break;
            case MotionEvent.ACTION_MOVE:
                float dx = x - lastX;
                float dy = y - lastY;
                if (dx * dx + dy * dy < SLOP_SQ) {
                    return false;
                }
                lastX = x;
                lastY = y;
                dragging = true;
                break;
            default:
                break;
        }
        return dragging || super.onInterceptTouchEvent(ev);
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        if (s == null || params == null) {
            return super.onTouchEvent(ev);
        }
        float x = ev.getRawX();
        float y = ev.getRawY();
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                // 照 TT：DOWN 记录坐标并接住事件流（否则空白处触摸被
                // 外层卡片消费，拖动永远不触发）
                dragging = false;
                lastX = x;
                lastY = y;
                return true;
            case MotionEvent.ACTION_MOVE:
                float dx = x - lastX;
                float dy = y - lastY;
                if (!dragging && dx * dx + dy * dy < SLOP_SQ) {
                    return true;
                }
                dragging = true;
                applyMove(dx, dy);
                lastX = x;
                lastY = y;
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                dragging = false;
                return true;
            default:
                return dragging || super.onTouchEvent(ev);
        }
    }
}
