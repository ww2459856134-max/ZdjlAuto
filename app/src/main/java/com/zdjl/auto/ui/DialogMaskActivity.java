package com.zdjl.auto.ui;

import android.app.Activity;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;

/**
 * v2.37.87 弹窗遮罩页（照 TouchTool 快捷菜单的实现）：
 * 系统会限制悬浮窗延伸进状态栏后面并在那里画保护层，导致状态栏/手势条
 * 区域的颜色和弹窗遮罩不一致。透明全屏 Activity 没有这个限制——窗口可以
 * 完整覆盖含状态栏的整屏（同 ColorPickActivity 的既有结论）。
 * 弹窗卡片仍在无障碍层悬浮窗中，层级高于本遮罩页。
 */
public class DialogMaskActivity extends Activity {

    private static volatile DialogMaskActivity instance;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        instance = this;
        // v2.37.91 关掉进入动画：遮罩必须和悬浮层弹窗同帧出现
        if (savedInstanceState == null) {
            overridePendingTransition(0, 0);
        }
        Window w = getWindow();
        w.setFlags(WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            w.setStatusBarColor(0x00000000);
            w.setNavigationBarColor(0x00000000);
        }
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0x00000000);
        // v2.37.90 分工再修正：无障碍层全屏遮罩盖中部+手势条后面（88 实测
        // 统一），本页只补状态栏一条。高度不用 insets（88 实测半透明窗口取
        // 不到，条高 0 导致顶部漏），改用系统资源 status_bar_height
        final View topMask = new View(this);
        topMask.setBackgroundColor(0x59000000);
        root.addView(topMask, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, getStatusBarHeight(),
                Gravity.TOP));
        // v2.37.92 状态栏条同步淡入（与悬浮层遮罩 150ms 一致）
        topMask.setAlpha(0f);
        topMask.animate().alpha(1f).setDuration(150).start();
        // 点遮罩关闭：转交悬浮服务统一走 closeAddDialog（含拾取冻结清理）
        root.setOnClickListener(v -> {
            com.zdjl.auto.service.FloatingService.closeDialogFromMask();
            finishSelf();
        });
        setContentView(root, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
    }

    /** 状态栏高度：系统资源 status_bar_height，取不到时兜底 30dp。 */
    private int getStatusBarHeight() {
        int rid = getResources().getIdentifier(
                "status_bar_height", "dimen", "android");
        if (rid > 0) {
            return getResources().getDimensionPixelSize(rid);
        }
        return (int) (30 * getResources().getDisplayMetrics().density + 0.5f);
    }

    /** 悬浮服务关闭弹窗时同步关掉遮罩页 */
    public static void finishSelf() {
        DialogMaskActivity a = instance;
        if (a != null) {
            try {
                a.finish();
                // v2.37.91 关掉进出动画：无障碍层遮罩是瞬间消失的，Activity
                // 若带系统退出动画，顶部遮罩条会残留一瞬造成闪烁
                a.overridePendingTransition(0, 0);
            } catch (Exception ignored) {
            }
        }
    }

    /**
     * v2.37.92 淡出后关闭：状态栏遮罩条 150ms 渐隐与悬浮层同步，
     * 结束后再 finish，避免硬切闪屏。
     */
    public static void fadeOutAndFinish() {
        DialogMaskActivity a = instance;
        if (a == null) {
            return;
        }
        try {
            View tm = a.findViewById(android.R.id.content);
            if (tm != null) {
                tm.animate().alpha(0f).setDuration(150).withEndAction(
                        finishRunnable(a)).start();
                return;
            }
        } catch (Exception ignored) {
        }
        finishSelf();
    }

    private static Runnable finishRunnable(DialogMaskActivity a) {
        return () -> {
            finishSelf();
        };
    }

    public static boolean isShowing() {
        return instance != null;
    }

    @Override
    protected void onDestroy() {
        if (instance == this) {
            instance = null;
        }
        super.onDestroy();
    }
}
