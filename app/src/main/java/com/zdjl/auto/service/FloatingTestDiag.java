package com.zdjl.auto.service;

import android.graphics.Bitmap;
import android.widget.FrameLayout;
import android.graphics.drawable.GradientDrawable;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.annotation.SuppressLint;
import com.zdjl.auto.util.TaskRunner;
import android.widget.TextView;
import android.widget.EditText;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.os.Build;
import android.view.ViewGroup;

class FloatingTestDiag {
    final FloatingService s;
    FloatingTestDiag(FloatingService host) { s = host; }

    /**
     * v2.24.66 OCR 测试识别：按当前面板参数截屏识别一次，
     * 在截图上画出每行包围框（找字模式：命中绿框/其余红框）并弹窗展示。
     */
    void showOcrTest(int conf, int lineN, int keep,
            String target, int matchMode) {
        if (!ScreenCapture.isReady()) {
            s.toast("请先授权录屏（截图/截取模板）");
            return;
        }
        if (com.zdjl.auto.ZdjlApp.isAppForeground()) {
            s.toast("当前是本应用界面，请回到目标界面后再测试");
            return;
        }
        // 测试时隐藏配置对话框与悬浮面板，避免挡住/截进画面；
        // 结果弹窗关闭后恢复
        s.removeNodeConfigOverlayOnly();
        s.stashPanel();
        final int[] fConf = {conf};
        final int[] fKeep = {keep};
        final int[] fLineN = {lineN};
        final String[] fTgt = {target == null ? "" : target.trim()};
        // 等窗口合成掉再截屏（与图片测试同节奏）
        s.mainHandler.postDelayed(() -> {
            // 350ms 后截屏
            final int[] reg = (!s.dlgRegionFull && s.dlgRegion != null)
                    ? s.dlgRegion.clone() : null;
            final ImageFilter.Config cfg = s.dlgFilterConfig();
            final String tgt0 = fTgt[0];
            final int matchMode0 = matchMode;
            final int lineN0 = fLineN[0];
            final int conf0 = fConf[0];
            final int keep0 = fKeep[0];
            s.toast("识别中…");
            TaskRunner.io(() -> {
                try {
                Bitmap screen = ScreenCapture.freshCapture(s);
                if (screen == null) {
                    s.toast("截屏失败：屏幕采集未就绪");
                    return;
                }
                int l = 0;
                int t = 0;
                int r = screen.getWidth();
                int b = screen.getHeight();
                if (reg != null) {
                    l = Math.max(0, Math.min(screen.getWidth() - 2, reg[0]));
                    t = Math.max(0, Math.min(screen.getHeight() - 2, reg[1]));
                    r = Math.min(screen.getWidth(),
                            Math.max(l + 2, reg[2]));
                    b = Math.min(screen.getHeight(),
                            Math.max(t + 2, reg[3]));
                }
                Bitmap crop = Bitmap.createBitmap(screen, l, t, r - l, b - t);
                screen.recycle();
                Bitmap up = OcrCore.upscaleSmall(crop);
                float f = up.getWidth() / (float) crop.getWidth();
                Bitmap pre = OcrCore.preprocess(up, cfg);
                // 云端引擎：直接送原图（滤镜为本地处理，云端不适用）
                java.util.List<OcrCore.Line> lines;
                Bitmap base;
                if (s.dlgOcrEngine == 1) {
                    lines = BaiduOcrClient.recognize(s, crop);
                    base = crop;
                } else if (s.dlgOcrEngine == 2) {
                    lines = PaddleOcrEngine.recognize(s, pre,
                            conf0, keep0);
                    base = pre;
                } else if (s.dlgOcrEngine == 3) {
                    lines = PaddleOcrEngine.recognizeDigits(s, pre,
                            conf0, 1);
                    base = pre;
                } else {
                    lines = OcrCore.recognize(pre, conf0, keep0);
                    base = pre;
                }
                // 画框标注（先复制一份，不污染识别图）
                Bitmap anno = base.copy(Bitmap.Config.ARGB_8888, true);
                android.graphics.Canvas cv = new android.graphics.Canvas(anno);
                android.graphics.Paint p = new android.graphics.Paint();
                p.setStyle(android.graphics.Paint.Style.STROKE);
                p.setStrokeWidth(Math.max(2, anno.getWidth() / 300f));
                android.graphics.Paint tp = new android.graphics.Paint();
                tp.setTextSize(Math.max(24, anno.getWidth() / 26f));
                tp.setStyle(android.graphics.Paint.Style.FILL);
                String tgt = tgt0.toLowerCase();
                StringBuilder report = new StringBuilder();
                for (OcrCore.Line ln : lines) {
                    boolean hit = false;
                    if (!tgt.isEmpty()) {
                        String s = ln.text.toLowerCase();
                        hit = matchMode0 == 1 ? s.equals(tgt)
                                : matchMode0 == 2 ? s.startsWith(tgt)
                                : s.contains(tgt);
                    }
                    p.setColor(hit ? 0xFF2ECC71 : 0xFFE74C3C);
                    tp.setColor(hit ? 0xFF2ECC71 : 0xFFE74C3C);
                    cv.drawRect(ln.box.left / f, ln.box.top / f,
                            ln.box.right / f, ln.box.bottom / f, p);
                    cv.drawText(ln.text, ln.box.left / f,
                            Math.max(30, ln.box.top / f - 6), tp);
                    report.append(String.format("%.2f", ln.conf))
                            .append("  ").append(ln.text).append('\n');
                }
                if (pre != up && pre != crop && pre != base) {
                    pre.recycle();
                }
                if (up != crop && up != base) {
                    up.recycle();
                }
                if (crop != base) {
                    crop.recycle();
                }
                // 展示图限宽，避免超大弹窗
                Bitmap showImg = anno;
                if (anno.getWidth() > 1080) {
                    showImg = Bitmap.createScaledBitmap(anno, 1080,
                            Math.round(anno.getHeight() * 1080
                                    / (float) anno.getWidth()), true);
                    if (showImg != anno) {
                        anno.recycle();
                    }
                }
                final Bitmap fImg = showImg;
                // 结果正文：找字=命中情况；文字识别=按行提取后的存入值
                String body;
                if (!tgt.isEmpty()) {
                    int n = 0;
                    for (OcrCore.Line ln : lines) {
                        String s = ln.text.toLowerCase();
                        boolean hit = matchMode0 == 1 ? s.equals(tgt)
                                : matchMode0 == 2 ? s.startsWith(tgt)
                                : s.contains(tgt);
                        if (hit) {
                            n++;
                        }
                    }
                    body = n > 0 ? "目标「" + tgt0 + "」命中 " + n
                            + " 处 ✓" : "目标「" + tgt0 + "」未命中 ✗";
                } else if (lineN0 >= 1) {
                    body = "将存入变量：「" + (lines.size() >= lineN0
                            ? lines.get(lineN0 - 1).text : "") + "」";
                } else {
                    body = "将存入变量：「" + OcrCore.joinLines(lines) + "」";
                }
                final String fBody = body;
                final String fDetail = report.toString();
                s.mainHandler.post(() -> {
                    android.widget.LinearLayout box =
                            new android.widget.LinearLayout(s);
                    box.setOrientation(android.widget.LinearLayout.VERTICAL);
                    int pd = s.dp(12);
                    box.setPadding(pd, pd, pd, pd);
                    TextView title = new TextView(s);
                    title.setText(fBody);
                    title.setTextColor(0xDE000000);
                    title.setTextSize(13);
                    title.setPadding(0, 0, 0, s.dp(8));
                    box.addView(title);
                    ImageView iv = new ImageView(s);
                    iv.setImageBitmap(fImg);
                    iv.setBackgroundColor(0xFFEEEEEE);
                    box.addView(iv, new android.widget.LinearLayout.LayoutParams(
                            android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
                            s.dp(260)));
                    TextView detail = new TextView(s);
                    detail.setText(fDetail.isEmpty() ? "（无识别结果）" : fDetail);
                    detail.setTextColor(0x8A000000);
                    detail.setTextSize(11);
                    android.widget.ScrollView sv =
                            new android.widget.ScrollView(s);
                    sv.addView(detail);
                    box.addView(sv, new android.widget.LinearLayout.LayoutParams(
                            android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
                            s.dp(120)));
                    android.app.AlertDialog d =
                            new android.app.AlertDialog.Builder(s)
                                    .setTitle("OCR 测试识别")
                                    .setView(box)
                                    .setPositiveButton("关闭", (dd, w) -> {
                                        // 测试完恢复面板与配置对话框
                                        s.unstashPanel();
                                        if (s.panelRoot != null
                                                && s.configAction != null) {
                                            s.buildNodeConfigDialog();
                                        }
                                    })
                                    .create();
                    s.showOverlayDialog(d);
                });
            } catch (Throwable e) {
                final String err = e.getMessage();
                s.mainHandler.post(() -> {
                    s.toast("测试识别失败："
                            + (err == null ? "未知错误" : err));
                    s.unstashPanel();
                    if (s.panelRoot != null && s.configAction != null) {
                        s.buildNodeConfigDialog();
                    }
                });
            }
            });
        }, 350);
    }

    /**
     * v2.24.51 遮挡容忍涂抹器：显示当前模板，拖拽框选要屏蔽的矩形
     * （可多个），确定后以 "x,y,w,h;x,y,w,h" 追加进屏蔽串。
     */
    @SuppressLint("ClickableViewAccessibility")
    void showMaskPainter() {
        String path = s.dlgTplPath != null ? s.dlgTplPath.trim() : "";
        if (path.isEmpty()) {
            s.toast("请先截取模板");
            return;
        }
        Bitmap tpl = TemplateStore.load(s, path);
        if (tpl == null) {
            s.toast("模板读取失败");
            return;
        }
        java.util.List<android.graphics.RectF> rects = new java.util.ArrayList<>();
        // 已有屏蔽串回显
        if (s.dlgFilterMask != null && !s.dlgFilterMask.trim().isEmpty()) {
            for (int[] r : ImageFilter.Config.parseMaskRects(s.dlgFilterMask)) {
                rects.add(new android.graphics.RectF(r[0], r[1],
                        r[0] + r[2], r[1] + r[3]));
            }
        }

        android.widget.LinearLayout box = new android.widget.LinearLayout(s);
        box.setOrientation(android.widget.LinearLayout.VERTICAL);
        int pad = s.dp(12);
        box.setPadding(pad, pad, pad, pad);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(s.dp(12));
        bg.setColor(0xFFFFFFFF);
        box.setBackground(bg);

        TextView tip = new TextView(s);
        tip.setText("在模板上拖拽框选动态内容（红点/计数/时间），"
                + "匹配时自动忽略；可框多个");
        tip.setTextColor(0xFF444444);
        tip.setTextSize(12);
        box.addView(tip);

        // 模板显示画布：等比缩放至宽 min(屏宽-64, 480)
        android.util.DisplayMetrics scr = s.getResources().getDisplayMetrics();
        float dispW = Math.min(scr.widthPixels - s.dp(64), s.dp(480));
        float k = dispW / tpl.getWidth();
        float dispH = tpl.getHeight() * k;
        if (dispH > scr.heightPixels * 0.45f) {
            k = scr.heightPixels * 0.45f / tpl.getHeight();
            dispW = tpl.getWidth() * k;
            dispH = tpl.getHeight() * k;
        }
        final float kk = k;

        android.widget.FrameLayout canvas = new android.widget.FrameLayout(s);
        android.widget.ImageView iv = new android.widget.ImageView(s);
        iv.setImageBitmap(tpl);
        iv.setScaleType(android.widget.ImageView.ScaleType.FIT_XY);
        canvas.addView(iv, new android.widget.FrameLayout.LayoutParams(
                (int) dispW, (int) dispH));
        // 矩形绘制层
        android.view.View paintLayer = new android.view.View(s) {
            private android.graphics.Paint rectPaint;
            private android.graphics.RectF dragging;
            private float sx, sy;

            {
                rectPaint = new android.graphics.Paint();
                rectPaint.setStyle(android.graphics.Paint.Style.STROKE);
                rectPaint.setStrokeWidth(s.dp(2));
                rectPaint.setColor(0xFFE53935);
                setOnTouchListener((v, ev) -> {
                    switch (ev.getActionMasked()) {
                        case android.view.MotionEvent.ACTION_DOWN:
                            dragging = new android.graphics.RectF(ev.getX(),
                                    ev.getY(), ev.getX(), ev.getY());
                            sx = ev.getX();
                            sy = ev.getY();
                            rects.add(dragging);
                            break;
                        case android.view.MotionEvent.ACTION_MOVE:
                            dragging.set(Math.min(sx, ev.getX()),
                                    Math.min(sy, ev.getY()),
                                    Math.max(sx, ev.getX()),
                                    Math.max(sy, ev.getY()));
                            break;
                        case android.view.MotionEvent.ACTION_UP:
                            if (dragging.width() < s.dp(6)
                                    || dragging.height() < s.dp(6)) {
                                rects.remove(dragging); // 误触剔除
                            }
                            dragging = null;
                            break;
                    }
                    invalidate();
                    return true;
                });
            }

            @Override
            protected void onDraw(android.graphics.Canvas c) {
                super.onDraw(c);
                for (android.graphics.RectF r : rects) {
                    c.drawRect(r, rectPaint);
                }
            }
        };
        canvas.addView(paintLayer, new android.widget.FrameLayout.LayoutParams(
                (int) dispW, (int) dispH));
        box.addView(canvas, new android.widget.LinearLayout.LayoutParams(
                android.widget.LinearLayout.LayoutParams.WRAP_CONTENT,
                android.widget.LinearLayout.LayoutParams.WRAP_CONTENT));

        // v2.24.55 修复：Service 上下文用 OVERLAY 系统对话框替代 PopupWindow
        android.app.AlertDialog win = new android.app.AlertDialog.Builder(s)
                .setView(box)
                .setPositiveButton("完成", (d, w) -> s.applyMaskResult(rects, kk))
                .setNeutralButton("清空全部", (d, w) -> {
                    rects.clear();
                    s.applyMaskResult(rects, kk);
                })
                .setNegativeButton("取消", null)
                .create();
        s.dlgFilterMaskDialog = win;
        s.showOverlayDialog(win);
        win.setOnDismissListener(d -> {
            // 统一恢复面板并重建对话框（含新屏蔽数据），回到滤镜菜单
            s.unstashPanel();
            if (s.panelRoot != null && s.configAction != null) {
                s.buildNodeConfigDialog();
                s.showImageFilterChooser();
            }
        });
    }

    /** v2.24.18：自定义策略组合构建弹窗（勾选特征 + 命名 + 保存并应用）。 */
    void showCustomStrategyBuilder() {
        FrameLayout root = s.ensureAddDialogWindow();
        if (root == null) {
            return;
        }
        root.removeAllViews();
        LinearLayout card = new LinearLayout(s);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(s.dp(16), s.dp(12), s.dp(16), s.dp(16));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(s.dp(16));
        bg.setColor(0xF21F2428);
        card.setBackground(bg);
        card.setClickable(true);
        card.setFocusable(true);
        card.setFocusableInTouchMode(true);
        card.requestFocus();

        TextView ttl = new TextView(s);
        ttl.setText("自定义策略组合");
        ttl.setTextColor(0xFFECEFF1);
        ttl.setTextSize(14);
        ttl.setTypeface(null, android.graphics.Typeface.BOLD);
        card.addView(ttl);
        card.addView(s.makeHintTextDark(
                "勾选要参与匹配的特征（保存后所有控件拾取都能引用该组合），"
                        + "应用时若当前控件缺少某特征会自动跳过该组合。"));

        EditText nameEt = new EditText(s);
        nameEt.setHint("组合名称（可留空自动命名）");
        nameEt.setTextSize(12.5f);
        nameEt.setTextColor(0xFFECEFF1);
        nameEt.setHintTextColor(0xFF607D8B);
        nameEt.setFocusableInTouchMode(true);
        nameEt.requestFocus();
        card.addView(nameEt);

        String[] featNames = {"文本", "控件ID", "类名", "描述",
                "包名", "深度", "控件路径", "子文本锚", "可点击",
                "尺寸约束", "索引=第1个", "仅应用窗口", "文本正则"};
        final android.widget.CheckBox[] boxes =
                new android.widget.CheckBox[featNames.length];
        for (int i = 0; i < featNames.length; i++) {
            android.widget.CheckBox cb = new android.widget.CheckBox(s);
            cb.setText(featNames[i]);
            cb.setTextColor(0xFFECEFF1);
            cb.setTextSize(12.5f);
            // 默认勾选常用的 文本+ID+描述
            cb.setChecked(i == 0 || i == 1 || i == 3);
            card.addView(cb);
            boxes[i] = cb;
        }

        LinearLayout btnRow = new LinearLayout(s);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setPadding(s.dp(4), s.dp(8), s.dp(4), s.dp(2));
        TextView ok = new TextView(s);
        ok.setText("保存并应用");
        ok.setTextColor(0xFFFFFFFF);
        ok.setTextSize(13);
        ok.setGravity(Gravity.CENTER);
        GradientDrawable okBg = new GradientDrawable();
        okBg.setCornerRadius(s.dp(10));
        okBg.setColor(0xFF2E9E5B);
        ok.setBackground(okBg);
        TextView cancel = new TextView(s);
        cancel.setText("取消");
        cancel.setTextColor(0xFFE57373);
        cancel.setTextSize(13);
        cancel.setGravity(Gravity.CENTER);
        cancel.setBackground(s.darkRowBg());
        LinearLayout.LayoutParams okLp = new LinearLayout.LayoutParams(
                0, s.dp(36), 1f);
        okLp.rightMargin = s.dp(6);
        ok.setLayoutParams(okLp);
        cancel.setLayoutParams(new LinearLayout.LayoutParams(0, s.dp(36), 1f));
        btnRow.addView(ok);
        btnRow.addView(cancel);
        card.addView(btnRow);

        final EditText nameRef = nameEt;
        final android.widget.CheckBox[] boxesRef = boxes;
        ok.setOnClickListener(v -> {
            int mask = 0;
            for (int i = 0; i < boxesRef.length; i++) {
                if (boxesRef[i].isChecked()) {
                    mask |= (1 << i);
                }
            }
            if (mask == 0) {
                s.toast("至少勾选一个特征");
                return;
            }
            String name = nameRef.getText().toString().trim();
            java.util.List<Object[]> combos = s.loadCustomStrategies();
            String fname = name.isEmpty()
                    ? "组合" + (combos.size() + 1) : name;
            // 同名覆盖
            combos.removeIf(c -> ((String) c[0]).equals(fname));
            combos.add(new Object[]{fname, mask});
            s.saveCustomStrategies(combos);
            s.toast("已保存「" + fname + "」，其他控件拾取可直接引用");
            s.applyComboStrategy(fname, mask);
        });
        cancel.setOnClickListener(v -> s.showPickStrategy());

        FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT);
        cardLp.gravity = Gravity.CENTER;
        root.addView(card, cardLp);
    }

    /**
     * 全屏测试模式：直接显示被检测的截屏帧（fit 居中），红框与序号画在帧上
     * ——框与颜色同帧坐标，必然对齐；顶部结果/取消栏。点「取消」退出并恢复面板。
     */
    void showColorTestMarkers(java.util.List<ColorFindEngine.ColorBlock> blocks,
                                      String msg, Bitmap frame) {
        s.removeColorTestOverlay();
        final int type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        final android.graphics.Paint fp = new android.graphics.Paint();
        View frameView = new View(s) {
            /** 实测窗口在屏幕上的 Y（ROM 可能把窗口压到状态栏下）。 */
            int vy0 = -1;
            @Override
            protected void onDraw(android.graphics.Canvas c) {
                c.drawColor(0xFF101216);
                if (frame == null || frame.isRecycled()) {
                    return;
                }
                if (vy0 < 0) {
                    int[] loc = new int[2];
                    getLocationOnScreen(loc);
                    vy0 = loc[1];
                    postInvalidate();
                    return;
                }
                // TouchTool 式对齐：帧与屏幕 1:1，只显示窗口覆盖的帧区域，
                // 帧 y=vy0+k 画在屏幕 vy0+k，不受 fit 缩放/窗口裁剪影响
                float sc = getWidth() / (float) frame.getWidth();
                float sy0f = vy0 / sc;
                int sy0 = Math.max(0, (int) sy0f);
                int sh = (int) (getHeight() / sc);
                int sy1 = Math.min(frame.getHeight(), sy0 + sh);
                if (sy1 <= sy0) {
                    return;
                }
                android.graphics.Rect src = new android.graphics.Rect(
                        0, sy0, frame.getWidth(), sy1);
                android.graphics.RectF dst = new android.graphics.RectF(
                        0, 0, getWidth(), (sy1 - sy0) * sc);
                fp.setFilterBitmap(true);
                c.drawBitmap(frame, src, dst, fp);
                if (blocks == null) {
                    return;
                }
                // 红框与序号（帧坐标 → 视图坐标，含窗口偏移）
                fp.setAntiAlias(true);
                fp.setTextSize(s.dp(12));
                fp.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
                for (int i = 0; i < blocks.size(); i++) {
                    ColorFindEngine.ColorBlock b = blocks.get(i);
                    float l = b.left * sc;
                    float r = b.right * sc;
                    float t = (b.top - sy0) * sc;
                    float btm = (b.bottom - sy0) * sc;
                    fp.setStyle(android.graphics.Paint.Style.STROKE);
                    fp.setStrokeWidth(s.dp(2));
                    fp.setColor(0xFFFF3B30);
                    c.drawRect(l, t, r, btm, fp);
                    fp.setStyle(android.graphics.Paint.Style.FILL);
                    String tag = "#" + (i + 1);
                    float tw = fp.measureText(tag);
                    float tx = Math.max(0, Math.min(getWidth() - tw - s.dp(6), l));
                    float ty = Math.max(s.dp(14), t - s.dp(3));
                    c.drawRect(tx, ty - s.dp(13), tx + tw + s.dp(6), ty + s.dp(2), fp);
                    fp.setColor(0xFFFFFFFF);
                    c.drawText(tag, tx + s.dp(3), ty, fp);
                }
            }
        };
        frameView.setOnClickListener(v -> { });
        WindowManager.LayoutParams flp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                android.graphics.PixelFormat.TRANSLUCENT);
        try {
            s.windowManager.addView(frameView, flp);
            s.colorTestOverlay = frameView;
        } catch (Exception e) {
            return;
        }
        // 顶部结果/取消栏
        LinearLayout bar = new LinearLayout(s);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(s.dp(12), s.dp(8), s.dp(12), s.dp(8));
        GradientDrawable barBg = new GradientDrawable();
        barBg.setColor(0xEE1C1C1E);
        barBg.setCornerRadius(s.dp(20));
        bar.setBackground(barBg);
        TextView info = new TextView(s);
        String detail = blocks.isEmpty()
                ? "颜色测试：" + msg + "，可尝试增大颜色容差后重测"
                : "颜色测试：" + msg + "（红框已标在帧上）";
        if (frame != null) {
            detail += "  帧 " + frame.getWidth() + "×" + frame.getHeight();
        }
        info.setText(detail);
        info.setTextColor(0xFFFFFFFF);
        info.setTextSize(12);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(0,
                WindowManager.LayoutParams.WRAP_CONTENT, 1f);
        bar.addView(info, ilp);
        TextView cancel = new TextView(s);
        cancel.setText("取消");
        cancel.setTextColor(0xFFFFFFFF);
        cancel.setTextSize(12);
        cancel.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        GradientDrawable cBg = new GradientDrawable();
        cBg.setColor(0xFFFF3B30);
        cBg.setCornerRadius(s.dp(14));
        cancel.setBackground(cBg);
        cancel.setPadding(s.dp(14), s.dp(5), s.dp(14), s.dp(5));
        cancel.setOnClickListener(v -> {
            s.removeColorTestOverlay();
            s.unstashPanel();
        });
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT);
        clp.leftMargin = s.dp(10);
        bar.addView(cancel, clp);
        WindowManager.LayoutParams blp2 = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                android.graphics.PixelFormat.TRANSLUCENT);
        blp2.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        blp2.y = s.dp(40);
        try {
            s.windowManager.addView(bar, blp2);
            s.colorTestBar = bar;
        } catch (Exception e) {
            s.removeColorTestOverlay();
        }
    }

}