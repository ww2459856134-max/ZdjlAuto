package com.zdjl.auto.service;

import android.annotation.SuppressLint;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.DisplayMetrics;
import android.view.MotionEvent;
import android.view.LayoutInflater;
import android.os.Build;
import android.graphics.PixelFormat;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.zdjl.auto.R;
import com.zdjl.auto.util.EngineState;
import com.zdjl.auto.util.Prefs;
import com.zdjl.auto.util.TaskRunner;

/**
 * v2.35.94 架构#1 拆分 FloatingService 第七批：悬浮面板簇。
 * togglePanel/showPanel/hidePanel/stash/unstash、模式切换（switchMode/applyMode）、
 * 高度调整（updatePanelHeight/setupResize/savePanelSize）、焦点与键盘
 * （setPanelFocusable/hideKeyboard）。面板窗口状态字段（panelRoot/panelParams/
 * panelShown 等）留在 Service（多处共用），经 s.xxx 协作。
 */
final class FloatingPanel {

    private final FloatingService s;

    FloatingPanel(FloatingService s) {
        this.s = s;
    }

    /**
     * 执行测试匹配：摘配置对话框 + 收面板 → 截屏 → 多目标匹配 → 红框+分数。
     * 摘窗口而不是 INVISIBLE——独立窗口 INVISIBLE 后 SurfaceFlinger 仍可能
     * 合成残影，还会吞触摸（v2.5.5 踩坑）。对话框数据暂存仍在。
     *
     * @param fgCheck true=手动点击（含本应用前台防护）；
     *                false=录屏授权回来自动续跑（透明授权页刚 finish，
     *                前台计数尚未回落，跳过检查；屏幕此时是用户原界面）
     */
    void startTestMatch(String p, int thVal, TextView testBtn,
                                boolean fgCheck) {
        if (fgCheck && com.zdjl.auto.ZdjlApp.isAppForeground()) {
            s.toast("当前是本应用界面，截屏只会截到编辑器画面。"
                    + "请回到桌面或目标界面后，从悬浮球重新打开配置再测试");
            return;
        }
        if (s.addDialogRoot != null) {
            s.closeAddDialog();
        }
        stashPanel();
        if (testBtn != null) {
            testBtn.setEnabled(false);
            testBtn.setText("测试匹配中…");
        }
        // 等 SurfaceFlinger 合成掉对话框后再截屏
        s.mainHandler.postDelayed(() -> TaskRunner.io(() -> {
                        ImageMatcher.MatchResult[] multi = new ImageMatcher.MatchResult[0];
                        boolean fresh = false;
                        boolean cached = false;
                        int shotW = 0;
                        int shotH = 0;
                        try {
                            // 屏幕完全静止时 MediaProjection 不产新帧，
                            // freshCapture 会超时 null——重试一次，仍无则退缓存帧
                            android.graphics.Bitmap screen =
                                    ScreenCapture.freshCapture(s);
                            if (screen == null) {
                                try {
                                    Thread.sleep(400);
                                } catch (InterruptedException ie) {
                                    Thread.currentThread().interrupt();
                                }
                                screen = ScreenCapture.freshCapture(s);
                            }
                            if (screen == null) {
                                screen = ScreenCapture.lastFrameCopy();
                                cached = screen != null;
                            }
                            android.graphics.Bitmap tpl = screen == null
                                    ? null : TemplateStore.load(s, p);
                            if (screen != null && tpl != null) {
                                fresh = true;
                                shotW = screen.getWidth();
                                shotH = screen.getHeight();
                                // 多目标：框出当前屏上所有达到阈值的位置（带滤镜/多尺度）
                                ImageFilter.Config fcfg = s.dlgFilterConfig();
                                double[] fscales = s.dlgFilterMultiScale
                                        ? ImageFindEngine.Request.MULTI_SCALES
                                        : ImageFindEngine.Request.SINGLE_SCALE;
                                multi = ImageMatcher.matchAll(screen, tpl, null, thVal, 12,
                                        fcfg, fscales);
                                if (multi.length == 0) {
                                    // 阈值内一无所获：兜底给出最高分位置（标注真实分数）
                                    ImageMatcher.MatchResult best =
                                            ImageMatcher.match(screen, tpl, null, 0,
                                                    fcfg, fscales);
                                    if (best != null) {
                                        multi = new ImageMatcher.MatchResult[]{best};
                                    }
                                }
                            }
                        } catch (Throwable t) {
                            multi = new ImageMatcher.MatchResult[0];
                            fresh = false;
                        }
                        final ImageMatcher.MatchResult[] results = multi;
                        final boolean ffresh = fresh;
                        final boolean fcached = cached;
                        final int fShotW = shotW, fShotH = shotH;
                        s.mainHandler.post(() -> {
                            // 用户要求：测试后不自动弹回配置界面，保持当前画面
                            // 让红框+分数看得更久，由用户点悬浮球返回配置
                            s.testRestorePending = true;
                            s.toast("测试完成，点悬浮球返回配置");
                            if (!ffresh) {
                                // 没拿到帧（连缓存都没有）——旧帧里可能含模板
                                // 缩略图，不能用来出分数
                                if (testBtn != null) testBtn.setText("测试匹配（用当前屏试一次）");
                                s.toast("截屏未取到当前画面，请让屏幕有变化后重试");
                                return;
                            }
                            if (results.length == 0) {
                                if (testBtn != null) testBtn.setText("测试匹配（用当前屏试一次）");
                                s.toast("测试失败：模板读取为空");
                                return;
                            }
                            ImageMatcher.MatchResult top = results[0];
                            int th = thVal;
                            // 在屏幕上框出全部命中位置并标注相似度，3 秒后自动消失
                            s.showMatchRects(results, fShotW, fShotH);
                            if (results.length == 1) {
                                if (testBtn != null) testBtn.setText("测试匹配：" + top.score
                                        + " 分（" + top.centerX() + "," + top.centerY() + "）");
                            } else {
                                if (testBtn != null) testBtn.setText("测试匹配：" + results.length
                                        + " 处相似（最高 " + top.score + " 分）");
                            }
                            s.toast((fcached ? "屏幕静止无新帧，用最近缓存画面测试：" : "")
                                    + (results.length == 1 ? "当前屏匹配 " + top.score
                                    + " 分，位置 (" + top.centerX() + "," + top.centerY() + ")"
                                    : "当前屏找到 " + results.length + " 处相似，已用红框标出（含相似度）")
                                    + (top.score >= th
                                    ? "，已达阈值 " + th + "，可正常运行"
                                    : "，低于阈值 " + th + "：可降低相似度或重截模板"
                                    + "（只框图标主体、少带背景）"));
                        });
                    }), 350);
    }

    void togglePanel() {
        if (s.testRestorePending) {
            // 测试匹配后用户主动返回：收掉红框标记，还原面板与配置对话框
            s.testRestorePending = false;
            s.hideMatchRect();
            unstashPanel();
            if (s.panelRoot != null && s.configAction != null) {
                s.buildNodeConfigDialog();
            }
            return;
        }
        if (s.panelStashed) {
            // 拾取坐标期间点悬浮球：取消拾取，恢复面板
            s.cancelPick();
            return;
        }
        if (s.panelShown) {
            hidePanel();
        } else {
            showPanel();
        }
    }

    void showPanel() {
        if (s.panelShown || s.ball.ballRoot == null) {
            return;
        }
        // v2.37.35：完全照搬 TouchTool——面板用独立 M3 主题 + 系统动态取色
        // （TT 主题为 Material3Expressive.DayNight，颜色跟随用户壁纸）
        s.panelRoot = LayoutInflater.from(
                com.google.android.material.color.DynamicColors.wrapContextIfAvailable(
                        s, R.style.Theme_TTFloat)
        ).inflate(R.layout.overlay_task_panel, null);

        s.panelTitle = s.panelRoot.findViewById(R.id.panel_title);
        s.panelBack = s.panelRoot.findViewById(R.id.panel_back);
        s.btnPanelSearch = s.panelRoot.findViewById(R.id.btn_panel_search);
        s.inputSearch = s.panelRoot.findViewById(R.id.input_search);
        s.pageList = s.panelRoot.findViewById(R.id.page_list);
        s.pageDetail = s.panelRoot.findViewById(R.id.page_detail);
        s.pageLog = s.panelRoot.findViewById(R.id.page_log);
        s.pageVars = s.panelRoot.findViewById(R.id.page_vars);
        s.varsStatus = s.panelRoot.findViewById(R.id.vars_status);
        s.varsListView = s.panelRoot.findViewById(R.id.vars_list);
        s.builtinVarsListView = s.panelRoot.findViewById(R.id.builtin_vars_list);

        s.runningSection = s.panelRoot.findViewById(R.id.running_container);
        s.runningTitle = s.panelRoot.findViewById(R.id.running_title);
        s.runningProgress = s.panelRoot.findViewById(R.id.running_progress);
        s.btnRunningPause = s.panelRoot.findViewById(R.id.btn_running_pause);

        s.scriptListView = s.panelRoot.findViewById(R.id.script_list);

        s.editNodesList = s.panelRoot.findViewById(R.id.edit_nodes_list);

        s.queueSection = s.panelRoot.findViewById(R.id.queue_container);
        s.queueListView = s.panelRoot.findViewById(R.id.queue_list);
        s.historyListView = s.panelRoot.findViewById(R.id.history_list);
        s.detailBtnRow = s.panelRoot.findViewById(R.id.detail_btn_row);

        // 搜索过滤任务列表
        s.inputSearch.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void afterTextChanged(Editable e) {
                s.renderScriptList();
            }
        });

        // 标题栏：左上「⌐」把手已取消（v2.15.1），拖动改绑标题栏空白——
        // 标题栏上的按钮（返回/搜索/关闭）触摸优先落在子控件上，不受影响；
        // 仅空白处按住可拖动窗口
        // 标题栏拖拽绑定移到 s.panelParams 创建之后（v2.27.0 修复首次
        // 显示面板时 s.panelParams 尚未初始化导致的 NPE 崩溃）

        s.panelRoot.findViewById(R.id.btn_panel_close).setOnClickListener(v -> hidePanel());
        // TT 顶栏左上 ⤢⤡：点一下在常规宽 / 近全屏宽之间切换（按住则随顶栏拖动窗口）
        s.panelRoot.findViewById(R.id.panel_move).setOnClickListener(v -> {
            if (s.panelRoot == null || s.panelParams == null) {
                return;
            }
            DisplayMetrics d = s.getResources().getDisplayMetrics();
            s.panelWide = !s.panelWide;
            s.panelParams.width = (int) (d.widthPixels * (s.panelWide ? 0.96f : 0.80f));
            s.safeUpdate(s.panelRoot, s.panelParams);
            updatePanelHeight();
        });
        s.btnPanelSearch.setOnClickListener(v -> {
            s.inputSearch.setVisibility(
                    s.inputSearch.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE);
            if (s.inputSearch.getVisibility() == View.VISIBLE) {
                s.inputSearch.requestFocus();
            } else {
                s.inputSearch.setText("");
                hideKeyboard();
            }
            updatePanelHeight();
        });
        s.panelBack.setOnClickListener(v -> switchMode(s.MODE_LIST));

        // 运行控制
        s.btnRunningPause.setOnClickListener(v -> ScriptEngine.get(s).togglePause());
        s.panelRoot.findViewById(R.id.btn_running_skip).setOnClickListener(v -> {
            ScriptEngine.get(s).skipCurrent();
            s.toast("已跳过当前任务");
        });

        // 详情页
        s.panelRoot.findViewById(R.id.btn_run_now).setOnClickListener(v -> s.runNow());
        // 添加节点 → 弹「选择菜单」（照官方：选择菜单 → 选择功能 → 参数配置）
        s.panelRoot.findViewById(R.id.btn_add_node)
                .setOnClickListener(v -> s.showAddMenuDialog());

        // 底部快捷栏
        s.panelRoot.findViewById(R.id.btn_quick_log).setOnClickListener(v -> switchMode(s.MODE_LOG));
        s.panelRoot.findViewById(R.id.btn_quick_vars).setOnClickListener(v -> switchMode(s.MODE_VARS));
        s.panelRoot.findViewById(R.id.btn_quick_stop).setOnClickListener(v -> {
            ScriptEngine.get(s).stopAll();
            s.toast("已停止全部任务");
        });
        s.panelRoot.findViewById(R.id.btn_quick_stealth).setOnClickListener(v -> s.enterStealth());
// 取图模式快捷入口已移除（取图模式仍在「我的」页可切换）

        int type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;

        DisplayMetrics dm = s.getResources().getDisplayMetrics();
        // v2.37.33：TT（点击助手）面板宽度 ~0.80 屏宽（照官方悬浮窗实测比例）
        s.panelWide = false;
        int panelWidth = (int) (dm.widthPixels * 0.80f);

        s.panelParams = new WindowManager.LayoutParams(
                panelWidth,
                WindowManager.LayoutParams.WRAP_CONTENT,
                type,
                // NOT_TOUCH_MODAL：即使编辑模式下面板可聚焦（抢键盘），
                // 面板以外的触摸仍然传给下层应用，保证"非窗口区域可点击滑动"
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT);
        s.panelParams.gravity = Gravity.TOP | Gravity.START;

        // 位置：贴着悬浮球所在一侧展开，右对齐时面板右缘贴近球右缘
        int ballCenterX = s.ball.ballParams.x + s.ball.ballRoot.getWidth() / 2;
        if (ballCenterX <= dm.widthPixels / 2) {
            s.panelParams.x = Math.max(8, s.ball.ballParams.x);
        } else {
            s.panelParams.x = Math.max(8,
                    s.ball.ballParams.x + s.ball.ballRoot.getWidth() - panelWidth - 8);
        }
        s.panelParams.y = Math.max(40, Math.min(s.ball.ballParams.y,
                dm.heightPixels - s.statusBarPad() - 200));

        // 记忆大小：恢复用户上次调整的面板宽高，存在则由用户尺寸接管自适应
        android.content.SharedPreferences sp =
                Prefs.of(s, Prefs.FLOATING);
        int savedW = sp.getInt("panel_w", 0);
        int savedH = sp.getInt("panel_h", 0);
        if (savedW > 0 && savedH > 0) {
            s.panelParams.width = Math.max(s.dp(240),
                    Math.min(savedW, dm.widthPixels - 16));
            s.panelParams.height = Math.max(s.dp(180),
                    Math.min(savedH, dm.heightPixels - s.statusBarPad() - 16));
            s.userSized = true;
        }

        s.windowManager.addView(s.panelRoot, s.panelParams);
        // v2.37.36 顶栏整行拖动：DragTitleBar 拦截手势（照 TT FloatViewParent）
        ((DragTitleBar) s.panelRoot.findViewById(R.id.panel_titlebar))
                .bind(s, s.panelParams);
        setupResize(s.panelRoot.findViewById(R.id.resize_handle));
        s.panelShown = true;

        s.panelMode = s.MODE_LIST;
        applyMode();
        s.refreshPanelData();
        updatePanelHeight();
    }

    void hidePanel() {
        if (s.panelRoot == null) {
            return;
        }
        // 独立弹窗窗口随面板隐藏一并关闭，引用与状态全部重置
        s.closeAddDialog();
        s.cfgParamBox = null;
        s.cfgX1 = s.cfgY1 = s.cfgX2 = s.cfgY2 = s.cfgDuration = s.cfgText = s.cfgText2 = null;
        s.cfgNodeIndex = null;
        s.cfgExcelRow = s.cfgExcelCol = null;
        s.appPickGrid = null;
        s.appPickSearch = null;
        s.removeNodePickLayer();
        // 停止变量页自动刷新
        s.mainHandler.removeCallbacks(s.varsRefresh);
        if (s.pickRoot != null) {
            // 拾取层还挂着，一并移除
            try {
                s.pickWm().removeView(s.pickRoot);
            } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "FloatingService Exception: " + ignored);
        }
            s.pickRoot = null;
            s.panelStashed = false;
        }
        setPanelFocusable(false);
        try {
            s.windowManager.removeView(s.panelRoot);
        } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "FloatingService Exception: " + ignored);
        }
        s.panelRoot = null;
        s.panelShown = false;
        s.editScript = null;
        s.userSized = false;
    }

    /** 面板暂时收起（拾取坐标期间）：窗口摘下但 view 与状态全部保留。 */
    void stashPanel() {
        if (s.panelRoot == null || s.panelStashed) {
            return;
        }
        hideKeyboard();
        try {
            s.windowManager.removeView(s.panelRoot);
        } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "FloatingService Exception: " + ignored);
        }
        s.panelShown = false;
        s.panelStashed = true;
    }

    /** 拾取结束，把保留的面板原样挂回屏幕。 */
    void unstashPanel() {
        if (s.panelRoot == null || !s.panelStashed) {
            return;
        }
        try {
            s.windowManager.addView(s.panelRoot, s.panelParams);
        } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "FloatingService Exception: " + ignored);
        }
        s.panelStashed = false;
        s.panelShown = true;
    }

    /** 切换面板页面（列表 / 详情 / 日志），并同步标题栏与聚焦态。 */
    void switchMode(int mode) {
        if (s.panelRoot == null) {
            return;
        }
        s.panelMode = mode;
        applyMode();
    }

    void applyMode() {
        s.pageList.setVisibility(s.panelMode == s.MODE_LIST ? View.VISIBLE : View.GONE);
        s.pageDetail.setVisibility(s.panelMode == s.MODE_DETAIL ? View.VISIBLE : View.GONE);
        s.pageLog.setVisibility(s.panelMode == s.MODE_LOG ? View.VISIBLE : View.GONE);
        s.pageVars.setVisibility(s.panelMode == s.MODE_VARS ? View.VISIBLE : View.GONE);
        s.panelBack.setVisibility(s.panelMode == s.MODE_LIST ? View.GONE : View.VISIBLE);
        s.btnPanelSearch.setVisibility(s.panelMode == s.MODE_LIST ? View.VISIBLE : View.GONE);
        s.inputSearch.setVisibility(View.GONE);
        s.inputSearch.setText("");
        // 「立即执行 + 添加节点」固定行只在详情页显示
        s.detailBtnRow.setVisibility(s.panelMode == s.MODE_DETAIL ? View.VISIBLE : View.GONE);

        if (s.panelMode == s.MODE_DETAIL && s.editScript != null) {
            s.panelTitle.setText(s.editScript.getName());
            s.renderEditNodes();
        } else if (s.panelMode == s.MODE_LIST) {
            s.panelTitle.setText("任务列表");
            s.editScript = null;
        } else if (s.panelMode == s.MODE_LOG) {
            s.panelTitle.setText("执行日志");
            s.editScript = null;
        } else if (s.panelMode == s.MODE_VARS) {
            s.panelTitle.setText("变量");
            s.editScript = null;
            // 立即渲染一次，再启动自动刷新（运行中变量实时变化）
            s.renderVarsPage();
            s.mainHandler.removeCallbacks(s.varsRefresh);
            s.mainHandler.postDelayed(s.varsRefresh, 1200);
        }

        if (s.panelMode != s.MODE_VARS) {
            s.mainHandler.removeCallbacks(s.varsRefresh);
        }

        // 详情页要输入参数，面板需可聚焦；其它页恢复穿透
        setPanelFocusable(s.panelMode == s.MODE_DETAIL);
        updatePanelHeight();
    }

    /**
     * 面板高度自适应：内容不足时按内容收缩，超出屏幕 62% 时封顶滚动。
     * 用户拖过缩放把手（s.userSized）后由用户尺寸接管，不再自动调整。
     */
    void updatePanelHeight() {
        if (s.panelRoot == null || s.userSized) {
            return;
        }
        s.panelRoot.post(() -> {
            if (s.panelRoot == null || s.userSized) {
                return;
            }
            s.panelRoot.measure(
                    View.MeasureSpec.makeMeasureSpec(s.panelParams.width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            DisplayMetrics dm = s.getResources().getDisplayMetrics();
            int maxH = (int) (dm.heightPixels * 0.62f);
            int newH = Math.min(s.panelRoot.getMeasuredHeight(), maxH);
            if (newH != s.panelParams.height) {
                s.panelParams.height = newH;
                s.safeUpdate(s.panelRoot, s.panelParams);
            }
        });
    }

    /** 右下角 ⌟ 把手：按住拖拽实时调整面板宽高（clamp 到合理范围）。 */
    @SuppressLint("ClickableViewAccessibility")
    void setupResize(View handle) {
        final float[] downRaw = new float[2];
        final int[] downSize = new int[2];

        handle.setOnTouchListener((v, event) -> {
            if (s.panelRoot == null) {
                return false;
            }
            DisplayMetrics dm = s.getResources().getDisplayMetrics();
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downRaw[0] = event.getRawX();
                    downRaw[1] = event.getRawY();
                    downSize[0] = s.panelRoot.getWidth() > 0
                            ? s.panelRoot.getWidth() : s.panelParams.width;
                    downSize[1] = s.panelRoot.getHeight() > 0
                            ? s.panelRoot.getHeight() : dm.heightPixels / 2;
                    return true;

                case MotionEvent.ACTION_MOVE:
                    int newW = (int) (downSize[0] + (event.getRawX() - downRaw[0]));
                    int newH = (int) (downSize[1] + (event.getRawY() - downRaw[1]));
                    newW = Math.max(s.dp(240), Math.min(newW, dm.widthPixels - 16));
                    newH = Math.max(s.dp(180),
                            Math.min(newH, dm.heightPixels - s.statusBarPad() - 16));
                    if (newW != s.panelParams.width || newH != s.panelParams.height) {
                        s.userSized = true;
                        s.panelParams.width = newW;
                        s.panelParams.height = newH;
                        s.safeUpdate(s.panelRoot, s.panelParams);
                    }
                    return true;

                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    // 记忆大小：拖拽结束后保存用户尺寸，下次展开面板恢复
                    if (s.userSized) {
                        savePanelSize();
                    }
                    return true;

                default:
                    return false;
            }
        });
    }

    /** 保存用户调整后的面板宽高（记忆大小），下次展开面板时恢复。 */
    void savePanelSize() {
        if (s.panelParams == null) {
            return;
        }
        Prefs.of(s, Prefs.FLOATING)
                .edit()
                .putInt("panel_w", s.panelParams.width)
                .putInt("panel_h", s.panelParams.height)
                .apply();
    }

    /** 面板是否需要接收文本输入：详情页（参数表单/搜索）临时变为可聚焦。 */
    void setPanelFocusable(boolean focusable) {
        if (s.panelParams == null) {
            return;
        }
        if (focusable) {
            s.panelParams.flags &= ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        } else {
            s.panelParams.flags |= WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
            hideKeyboard();
        }
        s.safeUpdate(s.panelRoot, s.panelParams);
    }

    void hideKeyboard() {
        if (s.panelRoot == null) {
            return;
        }
        android.view.inputmethod.InputMethodManager imm =
                (android.view.inputmethod.InputMethodManager)
                        s.getSystemService(s.INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.hideSoftInputFromWindow(s.panelRoot.getWindowToken(), 0);
        }
    }
}
