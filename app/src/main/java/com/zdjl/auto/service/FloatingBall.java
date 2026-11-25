package com.zdjl.auto.service;

import android.annotation.SuppressLint;
import android.os.Build;
import android.graphics.PixelFormat;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.WindowManager;
import android.view.View;
import android.widget.TextView;

import com.zdjl.auto.R;
import com.zdjl.auto.util.EngineState;

/**
 * v2.35.94 架构#1 拆分 FloatingService 第二批：悬浮球簇。
 * 悬浮球的视图状态（root/params/text/badge/shown）与显示/隐藏/合并刷新逻辑，
 * 从 FloatingService 整体迁出；窗口增删仍走宿主的 windowManager。
 */
final class FloatingBall {

    private final FloatingService s;

    View ballRoot;
    WindowManager.LayoutParams ballParams;
    TextView ballText;
    TextView ballBadge;
    boolean ballShown;

    /** v2.37.32 TT 把手方向：true=停靠左侧（箭头朝右 ❯）。 */
    private boolean dockedLeft = true;
    private View ballBg;

    /** 悬浮球文本刷新节流：最快 80ms 一次，避免高频脚本下频繁跨进程 setText。 */
    private static final long BALL_REFRESH_MIN_MS = 80;
    /** 字段化任务：方法引用每次生成新对象，撤销须用同一实例。 */
    final Runnable ballRefreshTask = this::refreshNow;
    private long lastBallRefreshAt;

    FloatingBall(FloatingService s) {
        this.s = s;
    }

    @SuppressLint("ClickableViewAccessibility")
    void show() {
        if (ballShown) {
            return;
        }
        // v2.37.101 防御：悬浮窗异常不允许炸掉整个服务进程
        try {
            // v2.37.40 照抄 TT：把手颜色跟随系统动态取色（TT 主题为
            // Material3Expressive.DayNight），与点击助手在同一手机上取同一套壁纸配色
            android.content.Context ttCtx = new android.view.ContextThemeWrapper(
                    s, R.style.Theme_TTFloat);
            ttCtx = com.google.android.material.color.DynamicColors
                    .wrapContextIfAvailable(ttCtx);
            ballRoot = LayoutInflater.from(ttCtx).inflate(R.layout.overlay_task_ball, null);
            ballText = ballRoot.findViewById(R.id.ball_text);
            ballBadge = ballRoot.findViewById(R.id.ball_badge);
            ballBg = ballRoot.findViewById(R.id.ball_bg);

        int type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;

        // v2.37.100 XGesture 球：正方形窗口，边长 = 偏好 dp（36~96，默认 48）
        int sizePx = ballSizePx();
        ballParams = new WindowManager.LayoutParams(
                sizePx,
                sizePx,
                type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT);
        ballParams.gravity = Gravity.TOP | Gravity.START;
        // v2.37.102 初始位置按位置偏好（贴边侧 + 距边缘距离）
        android.content.SharedPreferences psp =
                com.zdjl.auto.util.Prefs.of(s, com.zdjl.auto.util.Prefs.FLOATING);
        DisplayMetrics dm = s.getResources().getDisplayMetrics();
        int marginDp = Math.max(-20, Math.min(32,
                psp.getInt(FloatingService.PREF_BALL_MARGIN_DP, 8)));
        int marginPx = Math.round(marginDp * dm.density);
        if ("right".equals(psp.getString(FloatingService.PREF_BALL_SIDE, null))) {
            ballParams.x = dm.widthPixels - sizePx - marginPx;
        } else {
            ballParams.x = marginPx;
        }
        // v2.37.104 纵向位置恢复上次拖到的值（x 每次由侧别/边距重新推导）
        int savedY = Math.max(0, Math.min(dm.heightPixels - sizePx,
                psp.getInt(FloatingService.PREF_BALL_POS_Y, 320)));
        ballParams.y = savedY;

        // v2.37.32 TT 把手：吸附动画结束后翻转朝向（贴边侧直角、箭头指向屏幕内）
        com.zdjl.auto.service.FloatingDrag.setup(s, ballRoot, ballParams,
                () -> s.runBallGesture(FloatingService.PREF_BALL_ACT_CLICK), true,
                () -> applyTabSide(computeSide()),
                up -> s.runBallGesture(up
                        ? FloatingService.PREF_BALL_ACT_UP
                        : FloatingService.PREF_BALL_ACT_DOWN),
                this::onBallTouchDown,
                () -> {
                    savePosition();
                    setDragPaused(false);
                    scheduleBallIdle();
                });

        s.windowManager.addView(ballRoot, ballParams);
        applyTabSide(computeSide());
        applyAppearance();
        applyStyle();
        scheduleBallIdle();
        ballShown = true;
        } catch (Exception e) {
            android.util.Log.w("ZdjlIgnored", "ball show: " + e);
            // v2.37.104 addView 成功但后续步骤抛异常时，窗口必须摘除，
            // 否则泄漏一个不可管理的悬浮窗（再次 show 会叠加第二个球）
            if (ballRoot != null) {
                try {
                    s.windowManager.removeView(ballRoot);
                } catch (Throwable ignored) {
                }
            }
            ballRoot = null;
            ballShown = false;
        }
    }

    /** v2.37.104 拖动结束后记住纵向位置，服务重启后恢复。 */
    private void savePosition() {
        if (ballParams == null) {
            return;
        }
        try {
            com.zdjl.auto.util.Prefs.of(s, com.zdjl.auto.util.Prefs.FLOATING)
                    .edit()
                    .putInt(FloatingService.PREF_BALL_POS_Y, ballParams.y)
                    .apply();
        } catch (Throwable ignored) {
        }
    }

    // ---------------- v2.37.102 闲置隐身（对齐 XGesture） ----------------

    private final Runnable ballIdleTask = this::applyIdleHidden;
    private boolean idleHidden;

    /** 触摸球区（按下）立即恢复正常不透明度，并取消待执行的隐身。 */
    void onBallTouchDown() {
        setDragPaused(true);
        if (ballBg instanceof FloatBallStyleView) {
            idleHidden = false;
            s.mainHandler.removeCallbacks(ballIdleTask);
            ((FloatBallStyleView) ballBg).setOrbOpacity(normalOpacity());
        }
    }

    /** 松手/拖动结束后重新开始闲置计时。 */
    void scheduleBallIdle() {
        if (ballBg == null) {
            return;
        }
        s.mainHandler.removeCallbacks(ballIdleTask);
        android.content.SharedPreferences sp =
                com.zdjl.auto.util.Prefs.of(s, com.zdjl.auto.util.Prefs.FLOATING);
        if (!sp.getBoolean(FloatingService.PREF_BALL_IDLE_HIDE, false)) {
            if (idleHidden) {
                idleHidden = false;
                onBallTouchDown();
            }
            return;
        }
        long delay = sp.getInt(FloatingService.PREF_BALL_IDLE_DELAY_MS, 3500);
        delay = Math.max(500, Math.min(10000, delay));
        s.mainHandler.postDelayed(ballIdleTask, delay);
    }

    /** 闲置：球按「闲置时不透明度」绘制，窗口与手势不受影响。 */
    private void applyIdleHidden() {
        if (!(ballBg instanceof FloatBallStyleView)) {
            return;
        }
        android.content.SharedPreferences sp =
                com.zdjl.auto.util.Prefs.of(s, com.zdjl.auto.util.Prefs.FLOATING);
        int idleAlpha = sp.getInt(FloatingService.PREF_BALL_IDLE_ALPHA, 25);
        idleAlpha = Math.max(5, Math.min(75, idleAlpha));
        idleHidden = true;
        ((FloatBallStyleView) ballBg).setOrbOpacity(idleAlpha / 100f);
    }

    /** v2.37.105 拖动中暂停动图样式动画（对齐 XGesture isDragging）。 */
    private void setDragPaused(boolean p) {
        if (ballBg instanceof FloatBallStyleView) {
            ((FloatBallStyleView) ballBg).setPaused(p);
        }
    }

    /** 正常态不透明度（0.3~1）。 */
    private float normalOpacity() {
        android.content.SharedPreferences sp =
                com.zdjl.auto.util.Prefs.of(s, com.zdjl.auto.util.Prefs.FLOATING);
        int alphaPct = Math.max(30, Math.min(100,
                sp.getInt(FloatingService.PREF_BALL_ALPHA, 88)));
        return alphaPct / 100f;
    }

    void hide() {
        if (ballRoot != null) {
            s.mainHandler.removeCallbacks(ballIdleTask);
            try {
                s.windowManager.removeView(ballRoot);
            } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "FloatingService Exception: " + ignored);
        }
            ballRoot = null;
            ballShown = false;
        }
    }

    /**
     * v2.37.100 应用悬浮球外观偏好（大小/不透明度），show 时与设置页实时刷新共用。
     * 对齐 XGesture：窗口为正方形（36~96dp，默认 48），球体占窗 72%；
     * 不透明度 30~100%（默认 88%）只作用在球体上，进度文本/角标不受影响。
     */
    void applyAppearance() {
        if (ballRoot == null) {
            return;
        }
        android.content.SharedPreferences sp =
                com.zdjl.auto.util.Prefs.of(s, com.zdjl.auto.util.Prefs.FLOATING);
        int sizeDp = sp.getInt(FloatingService.PREF_BALL_SIZE_DP, 48);
        sizeDp = Math.max(36, Math.min(96, sizeDp));
        int alphaPct = sp.getInt(FloatingService.PREF_BALL_ALPHA, 88);
        alphaPct = Math.max(30, Math.min(100, alphaPct));

        float den = s.getResources().getDisplayMetrics().density;
        int sizePx = (int) (sizeDp * den);
        if (ballParams != null
                && ballParams.width != sizePx) {
            ballParams.width = sizePx;
            ballParams.height = sizePx;
            s.safeUpdate(ballRoot, ballParams);
        }
        if (ballBg instanceof FloatBallStyleView) {
            ((FloatBallStyleView) ballBg).setOrbOpacity(alphaPct / 100f);
            try {
                ((FloatBallStyleView) ballBg).setBallColor(
                        com.google.android.material.color.MaterialColors
                                .getColor(ballRoot,
                                        com.google.android.material.R.attr.colorPrimary));
            } catch (Throwable t) {
                ((FloatBallStyleView) ballBg).setBallColor(0xFF505D9B);
            }
        }
        if (ballText != null) {
            ballText.setTextSize(12f * sizeDp / 48f);
        }
        if (ballBadge != null) {
            android.view.ViewGroup.LayoutParams bp = ballBadge.getLayoutParams();
            bp.width = (int) (18 * den * sizeDp / 48f);
            bp.height = bp.width;
            ballBadge.setLayoutParams(bp);
        }
        ballRoot.setAlpha(1f);
    }

    /** 窗口边长 px（含贴边余量 8dp，避免球被裁掉半个描边）。 */
    private int ballSizePx() {
        android.content.SharedPreferences sp =
                com.zdjl.auto.util.Prefs.of(s, com.zdjl.auto.util.Prefs.FLOATING);
        int sizeDp = sp.getInt(FloatingService.PREF_BALL_SIZE_DP, 48);
        sizeDp = Math.max(36, Math.min(96, sizeDp));
        return (int) (sizeDp * s.getResources().getDisplayMetrics().density);
    }

    /** v2.37.105 按偏好加载悬浮球外观样式与媒体资源（照搬 XGesture）。 */
    void applyStyle() {
        if (!(ballBg instanceof FloatBallStyleView)) {
            return;
        }
        FloatBallStyleView v = (FloatBallStyleView) ballBg;
        android.content.SharedPreferences sp =
                com.zdjl.auto.util.Prefs.of(s, com.zdjl.auto.util.Prefs.FLOATING);
        String style = sp.getString(FloatingService.PREF_BALL_STYLE, "default");
        v.setStyle(style);

        java.io.File dir = s.getFilesDir();
        if (FloatBallStyleView.STYLE_CUSTOM_IMAGE.equals(style)) {
            java.io.File f = new java.io.File(dir, "ball_custom.png");
            v.setCustomImage(f.exists() ? decodeScaled(f) : null);
        } else if (FloatBallStyleView.STYLE_SLIDESHOW.equals(style)) {
            java.io.File sd = new java.io.File(dir, "ball_slide");
            java.io.File[] fs = sd.listFiles();
            java.util.List<android.graphics.Bitmap> list =
                    new java.util.ArrayList<>();
            if (fs != null) {
                for (java.io.File f : fs) {
                    android.graphics.Bitmap b = decodeScaled(f);
                    if (b != null) {
                        list.add(b);
                    }
                }
            }
            v.setSlideshow(list.isEmpty() ? null : list);
        } else if (FloatBallStyleView.STYLE_GIF.equals(style)) {
            v.setGif(new java.io.File(dir, "ball_gif.gif"));
        }
    }

    /** 按窗口尺寸采样解码，避免大图进内存。 */
    private android.graphics.Bitmap decodeScaled(java.io.File f) {
        try {
            android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            android.graphics.BitmapFactory.decodeFile(f.getAbsolutePath(), o);
            int target = Math.max(ballSizePx(), 96);
            int sample = 1;
            while (o.outWidth / sample > target * 2
                    || o.outHeight / sample > target * 2) {
                sample *= 2;
            }
            android.graphics.BitmapFactory.Options o2 = new android.graphics.BitmapFactory.Options();
            o2.inSampleSize = sample;
            return android.graphics.BitmapFactory.decodeFile(
                    f.getAbsolutePath(), o2);
        } catch (Throwable t) {
            return null;
        }
    }

    /** v2.37.102 位置偏好（贴边侧 + 距边缘距离）变化后重新定位。 */
    void applyPosition() {
        if (ballRoot == null || ballParams == null) {
            return;
        }
        android.content.SharedPreferences sp =
                com.zdjl.auto.util.Prefs.of(s, com.zdjl.auto.util.Prefs.FLOATING);
        DisplayMetrics dm = s.getResources().getDisplayMetrics();
        int marginDp = Math.max(-20, Math.min(32,
                sp.getInt(FloatingService.PREF_BALL_MARGIN_DP, 8)));
        int marginPx = Math.round(marginDp * dm.density);
        int x;
        if ("right".equals(sp.getString(FloatingService.PREF_BALL_SIDE, null))) {
            x = dm.widthPixels - ballRoot.getWidth() - marginPx;
        } else {
            x = marginPx;
        }
        if (ballParams.x != x) {
            ballParams.x = x;
            s.safeUpdate(ballRoot, ballParams);
        }
    }

    void updateBall() {
        if (ballText == null) {
            return;
        }
        s.mainHandler.removeCallbacks(ballRefreshTask);
        long now = android.os.SystemClock.uptimeMillis();
        long due = Math.max(0, lastBallRefreshAt + BALL_REFRESH_MIN_MS - now);
        s.mainHandler.postDelayed(ballRefreshTask, due);
    }

    /** v2.37.32 判断当前停靠边：true=左半屏。 */
    private boolean computeSide() {
        if (ballRoot == null || ballParams == null) {
            return dockedLeft;
        }
        DisplayMetrics dm = s.getResources().getDisplayMetrics();
        return ballParams.x + ballRoot.getWidth() / 2 <= dm.widthPixels / 2;
    }

    /** v2.37.40 按停靠边记录方向并刷新进度文本。
     * v2.37.100 起 D 形把手改为 XGesture 玻璃球，不再需要形状着色。 */
    private void applyTabSide(boolean left) {
        dockedLeft = left;
        refreshNow();
    }

    void refreshNow() {
        lastBallRefreshAt = android.os.SystemClock.uptimeMillis();
        if (ballText == null) {
            return;
        }
        EngineState.Status st = EngineState.getStatus();
        int total = EngineState.getTotalActions();
        int idx = EngineState.getCurrentIndex();
        boolean showText = false;
        if (st == EngineState.Status.RUNNING && total > 0 && idx >= 0) {
            int percent = Math.min(100, (int) ((idx + 1) * 100f / total));
            ballText.setText(percent + "%");
            showText = true;
        } else if (st == EngineState.Status.PAUSED) {
            ballText.setText("‖");
            showText = true;
        }
        // v2.37.100 XGesture 玻璃球：空闲态无箭头，运行态显示进度
        ballText.setVisibility(showText ? View.VISIBLE : View.GONE);
        int q = EngineState.getQueue().size();
        if (ballBadge != null) {
            ballBadge.setVisibility(q > 0 ? View.VISIBLE : View.GONE);
            ballBadge.setText(String.valueOf(q));
        }
    }
}
