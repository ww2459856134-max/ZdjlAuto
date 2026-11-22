package com.zdjl.auto.service;

import android.annotation.SuppressLint;
import android.content.Context;
import android.util.AttributeSet;
import android.util.DisplayMetrics;
import android.view.MotionEvent;
import android.view.WindowManager;
import android.widget.FrameLayout;

/**
 * v2.37.36 TT FloatViewParent.onInterceptTouchEvent 同款拖动逻辑：
 * 顶栏整行（含拖动条/按钮间空隙）滑动超过阈值即拦截为窗口拖动；
 * 子按钮的单击（✕/🔍/⤢⤡）不受影响——拦截只发生在位移超阈值后。
 */
public class DragTitleBar extends FrameLayout {

    private static final int SLOP = 9; // 与 TT 一致：位移平方 <81 不算拖动

    private FloatingService s;
    private WindowManager.LayoutParams params;

    private float downRawX, downRawY;
    private int downX, downY;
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
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent ev) {
        if (params == null) {
            return super.onInterceptTouchEvent(ev);
        }
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downRawX = ev.getRawX();
                downRawY = ev.getRawY();
                downX = params.x;
                downY = params.y;
                dragging = false;
                return false;
            case MotionEvent.ACTION_MOVE:
                float dx = ev.getRawX() - downRawX;
                float dy = ev.getRawY() - downRawY;
                if (dx * dx + dy * dy >= SLOP * SLOP) {
                    dragging = true;
                    return true; // 位移超阈值：抢过手势，拖动窗口
                }
                return false;
            default:
                return dragging;
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        if (s == null || params == null) {
            return super.onTouchEvent(ev);
        }
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_MOVE: {
                if (!dragging) {
                    return true;
                }
                DisplayMetrics dm = s.getResources().getDisplayMetrics();
                int nx = (int) (downX + (ev.getRawX() - downRawX));
                int ny = (int) (downY + (ev.getRawY() - downRawY));
                params.x = (int) Math.max(0, Math.min(
                        dm.widthPixels - getWidth(), nx));
                params.y = (int) Math.max(0, Math.min(
                        dm.heightPixels - getHeight() - FloatingDrag.statusBarPad(),
                        ny));
                s.safeUpdate(this, params);
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                dragging = false;
                return true;
            default:
                return dragging;
        }
    }
}
