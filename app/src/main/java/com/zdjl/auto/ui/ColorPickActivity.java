package com.zdjl.auto.ui;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.zdjl.auto.service.ColorFindEngine;
import com.zdjl.auto.service.FloatingService;

/**
 * 全屏取色页：承载 {@link ColorPickView} 的透明 Activity。
 *
 * <p>此前取色层用 TYPE_APPLICATION_OVERLAY 悬浮窗实现，部分 ROM 会把这类
 * 窗口裁到状态栏之下，导致截图顶部（状态栏区域）无法显示与拾取。改用
 * Activity 承载：Activity 窗口不受悬浮窗裁剪行为影响，配合
 * FLAG_LAYOUT_NO_LIMITS 可完整覆盖含状态栏的整屏。
 *
 * <p>截图由 FloatingService 截好后经 {@link #pendingShot} 传入；确认/取消
 * 通过 startService 通知 FloatingService（还原面板与配置对话框）。本页
 * taskAffinity 独立且透明，进出均无过渡动画，finish 后屏幕回到拾取前界面。
 */
public class ColorPickActivity extends Activity {

    /** FloatingService 截好并拷贝的整屏截图，onCreate 取走后置空。 */
    public static Bitmap pendingShot;

    private ColorPickView pick;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // v2.37.21 应用界面风格（玻璃 / 经典），须在 setContentView 之前
        Skin.apply(this);
        overridePendingTransition(0, 0);
        Bitmap shot = pendingShot;
        pendingShot = null;
        if (shot == null) {
            Toast.makeText(this, "截屏失败，请重试", Toast.LENGTH_SHORT).show();
            notifyCancelled();
            finishQuietly();
            return;
        }

        // 对齐显示采用 TouchTool（github.com/ww2459856134-max/TouchTool）的拾取
        // 方案：布局完成后实测本视图在屏幕上的位置，从整屏截图中裁出窗口覆盖的
        // 那一块显示——视图内任一点与真实屏幕一一对应，不依赖状态栏高度资源，
        // 也不受窗口从哪里开始的影响。实测失败时回退到裁状态栏条的旧方案

        final int sbH = statusBarHeight();
        FrameLayout root = new FrameLayout(this);
        pick = new ColorPickView(this, shot, sbH);
        // TouchTool 式对齐：等布局完成后按视图在屏幕上的实际位置裁源区域
        final Bitmap fShot = shot;
        pick.post(() -> {
            int[] loc = new int[2];
            pick.getLocationOnScreen(loc);
            int cw = Math.min(pick.getWidth(), fShot.getWidth() - Math.max(0, loc[0]));
            int ch = Math.min(pick.getHeight(), fShot.getHeight() - Math.max(0, loc[1]));
            boolean ok = loc[0] >= 0 && loc[1] >= 0 && cw > 0 && ch > 0
                    && pick.setScreenClip(loc[0], loc[1], cw, ch);
            if (!ok) {
                // 回退：按资源表状态栏高度裁顶（确定性数值）
                pick.setScreenClip(0, sbH, fShot.getWidth(),
                        fShot.getHeight() - sbH);
            }
        });
        root.addView(pick, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));

        // 底部按钮条：← 取消 / ✓ 确定
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams barLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        barLp.bottomMargin = dp(28);
        bar.setLayoutParams(barLp);
        TextView cancel = circleBtn("←", 0xFF5B6FD4);
        cancel.setOnClickListener(v -> {
            notifyCancelled();
            finishQuietly();
        });
        TextView ok = circleBtn("✓", 0xFF4C7FE0);
        ok.setOnClickListener(v -> {
            String hex = ColorFindEngine.hex(pick.pickedColor());
            try {
                Intent it = new Intent(this, FloatingService.class);
                it.setAction(FloatingService.ACTION_COLOR_PICK_RESULT);
                it.putExtra("hex", hex);
                startService(it);
            } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "ColorPickActivity Exception: " + ignored);
        }
            finishQuietly();
        });
        // 「栏」按钮：对齐模式 ↔ 状态栏取色模式
        final TextView sbBtn = circleBtn("栏", 0xFF4C7F60);
        sbBtn.setTextSize(14);
        sbBtn.setOnClickListener(v -> {
            boolean toAligned = pick.cropTop != 0 || pick.clipY != 0;
            if (toAligned) {
                int[] loc = new int[2];
                pick.getLocationOnScreen(loc);
                int cw = Math.min(pick.getWidth(), shot.getWidth() - Math.max(0, loc[0]));
                int ch = Math.min(pick.getHeight(), shot.getHeight() - Math.max(0, loc[1]));
                boolean ok2 = loc[0] >= 0 && loc[1] >= 0 && cw > 0 && ch > 0
                        && pick.setScreenClip(loc[0], loc[1], cw, ch);
                if (!ok2) {
                    pick.setScreenClip(0, sbH, shot.getWidth(),
                            shot.getHeight() - sbH);
                }
                Toast.makeText(this, "对齐模式：画面与屏幕一一对应",
                        Toast.LENGTH_SHORT).show();
            } else {
                // 状态栏取色模式：完整截图下移显示，顶部条避开真实状态栏拦截
                pick.setMode(false, sbH);
                Toast.makeText(this, "状态栏取色模式：下移显示，顶部条可拾取",
                        Toast.LENGTH_SHORT).show();
            }
        });
        // ↻ 重新截屏：画面异常（如整幅泛绿）时重取新鲜帧
        TextView retake = circleBtn("↻", 0xFF5B6FD4);
        retake.setOnClickListener(v -> {
            try {
                Intent it = new Intent(this, FloatingService.class);
                it.setAction(FloatingService.ACTION_START_IMAGE_PICK);
                startService(it);
            } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "ColorPickActivity Exception: " + ignored);
        }
            finishQuietly();
        });
        bar.addView(cancel);
        bar.addView(retake);
        bar.addView(sbBtn);
        bar.addView(gap());
        bar.addView(ok);
        root.addView(bar);
        setContentView(root);
    }

    /** 资源表状态栏高度（确定性数值，不依赖窗口位置回读）。 */
    private int statusBarHeight() {
        int id = getResources().getIdentifier(
                "status_bar_height", "dimen", "android");
        if (id > 0) {
            return getResources().getDimensionPixelSize(id);
        }
        return dp(24);
    }

    private TextView circleBtn(String glyph, int color) {
        TextView t = new TextView(this);
        t.setText(glyph);
        t.setTextColor(0xFFFFFFFF);
        t.setTextSize(18);
        t.setGravity(Gravity.CENTER);
        t.setTypeface(null, android.graphics.Typeface.BOLD);
        android.graphics.drawable.GradientDrawable bg =
                new android.graphics.drawable.GradientDrawable();
        bg.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        bg.setColor(color);
        bg.setStroke(dp(1), 0x55FFFFFF);
        t.setBackground(bg);
        int s = dp(52);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(s, s);
        lp.setMargins(dp(14), 0, dp(14), 0);
        t.setLayoutParams(lp);
        return t;
    }

    private View gap() {
        View v = new View(this);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, 1, 0f);
        lp.setMargins(0, 0, 0, 0);
        v.setLayoutParams(lp);
        return v;
    }

    int dp(float v) {
        return Math.round(android.util.TypedValue.applyDimension(
                android.util.TypedValue.COMPLEX_UNIT_DIP, v,
                getResources().getDisplayMetrics()));
    }

    /** 通知悬浮窗服务：取色取消，还原面板与配置对话框。 */
    private void notifyCancelled() {
        try {
            Intent it = new Intent(this, FloatingService.class);
            it.setAction(FloatingService.ACTION_IMAGE_PICK_CANCELLED);
            startService(it);
        } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "ColorPickActivity Exception: " + ignored);
        }
    }

    private void finishQuietly() {
        finish();
        overridePendingTransition(0, 0);
    }
}
