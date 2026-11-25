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
        Window w = getWindow();
        w.setFlags(WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            w.setStatusBarColor(0x00000000);
            w.setNavigationBarColor(0x00000000);
        }
        FrameLayout root = new FrameLayout(this);
        // v2.37.89 恢复全屏遮罩：87 实测本页能盖住状态栏后面（顶部 OK），
        // 但盖不到手势条后面（底部漏）；88 只画状态栏条时 insets 高度取不到
        // 导致顶部又漏。所以本页全屏盖（顶部+中部），底部手势条一条由
        // 无障碍层悬浮窗补（86 实测它能盖导航条后面），两层各盖一段不叠加
        root.setBackgroundColor(0x59000000);
        // 点遮罩关闭：转交悬浮服务统一走 closeAddDialog（含拾取冻结清理）
        root.setOnClickListener(v -> {
            com.zdjl.auto.service.FloatingService.closeDialogFromMask();
            finishSelf();
        });
        setContentView(root, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
    }

    /** 悬浮服务关闭弹窗时同步关掉遮罩页 */
    public static void finishSelf() {
        DialogMaskActivity a = instance;
        if (a != null) {
            try {
                a.finish();
            } catch (Exception ignored) {
            }
        }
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
