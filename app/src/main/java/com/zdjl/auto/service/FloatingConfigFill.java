package com.zdjl.auto.service;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import com.zdjl.auto.R;
import com.zdjl.auto.model.Action;
import com.zdjl.auto.util.Prefs;
import android.graphics.drawable.GradientDrawable;
import android.widget.FrameLayout;
import android.widget.ImageView;

/** 配置面板参数填充协作者（架构#1 第八批自 FloatingService 析出）。 */
class FloatingConfigFill {
    final FloatingService s;

    FloatingConfigFill(FloatingService s) {
        this.s = s;
    }

    void fillConfigParams(Action a) {
        s.cfgMenuMode = false;
        if (s.cfgCondRowView != null) {
            s.cfgCondRowView.setVisibility(LinearLayout.VISIBLE);
        }
        if (s.cfgListenRowView != null) {
            s.cfgListenRowView.setVisibility(LinearLayout.VISIBLE);
        }
        s.cfgParamBox.removeAllViews();
        s.cfgX1 = s.cfgY1 = s.cfgX2 = s.cfgY2 = s.cfgDuration = s.cfgText = s.cfgText2 = null;
        s.cfgText3 = null;
        s.cfgNodeCountVar = null;
        s.cfgNodeAllVar = null;
        s.cfgListKey = null;
        s.cfgCondText = null;
        s.cfgCondNum = null;
        s.cfgRetryLimit = null;
        s.cfgRetryInterval = null;
        s.cfgOpSpinner = null;

        s.cfgTargetSpinner = null;
        s.dftTargetOverride = Integer.MIN_VALUE;
        s.cfgNodeIndex = null;
        s.cfgWaitMin = null;
        s.cfgFailSpinner = null;
        s.dlgLaunchAction = -1;
        s.dlgInputAppend = -1;
        s.dlgInputEnter = -1;
        s.dlgInputMethod = -1;
        s.dlgTargetPick = -1;
        s.cfgTargetN = null;
        s.dlgInputSrc = -1;
        s.dlgFileRead = -1;
        s.inRowRef = null;
        s.srcRowRef = null;
        s.fReadRowRef = null;
        s.frNumRef = null;
        s.fnRowRef = null;
        s.frFilterRef = null;
        s.ffRowRef = null;
        s.tplMtB = null;
        s.tplSrcB = null;
        s.tplFrB = null;
        s.tplImB = null;
        s.tplEnB = null;
        s.spRowRef = null;
        s.browseRef = null;
        s.listRowRef = null;
        s.addRowRef = null;
        s.dlgInputList = null;
        s.dlgListContainer = null;
        s.dlgListRow = null;
        s.dlgAddRow = null;
        s.dlgListAdd = null;
        s.cfgTapN = null;
        s.cfgTapN2 = null;
        s.cfgTapGap = null;
        s.cfgTapGap2 = null;
        s.cfgPtsBox = null;
        s.ptRows.clear();
        s.mcFingers.clear();
        s.ptsTextCache = null;
        s.dlgMcStagger = null;
        s.cfgMcGroups = null;
        s.cfgMcGroupGap = null;
        s.cfgMcPress = null;
        s.cfgMcPressMax = null;
        s.pickRowIndex = -1;
        s.cfgSingleBox = null;
        s.cfgMultiBox = null;
        s.cfgChainBox = null;
        s.cfgTapBox = null;
        s.chainPts.clear();
        s.chainEdits.clear();
        s.cfgDx = null;
        s.cfgDy = null;
        s.cfgLcDur = null;
        s.cfgGsX = null;
        s.cfgGsY = null;
        s.dlgPressure = null;
        s.dlgMultiRand = null;

        switch (a.getType()) {
            case MULTI_CLICK: {
                fillMultiClick(a);
            }
            break;

            case CLICK:
            case SHELL_CLICK:
            case LONG_CLICK:
            case SWIPE:
                fillClickSwipe(a);
            break;

            case WAIT:
                // 照官方「设置延迟时间」：单个毫秒数 + 「使用随机延迟时间」开关，
                // 开启后变 最小-最大 两个输入框（x1=最小，duration=最大）
                boolean waitRandom = s.dlgWaitRandom != null && s.dlgWaitRandom == 1;
                LinearLayout wrToggleRow = s.makeConfigRow("使用随机延迟时间");
                TextView wrToggle = new TextView(s);
                wrToggle.setText(waitRandom ? "开" : "关");
                wrToggle.setTextSize(12);
                wrToggle.setGravity(Gravity.CENTER);
                GradientDrawable wrBg = new GradientDrawable();
                wrBg.setCornerRadius(s.dp(6));
                wrBg.setColor(waitRandom ? 0xFF3D6BFB : 0xFFF1F2F5);
                wrToggle.setBackground(wrBg);
                wrToggle.setTextColor(waitRandom ? 0xFFFFFFFF : 0xDE000000);
                wrToggle.setPadding(s.dp(14), s.dp(7), s.dp(14), s.dp(7));
                wrToggle.setOnClickListener(v -> {
                    s.dlgWaitRandom = (s.dlgWaitRandom != null && s.dlgWaitRandom == 1) ? 0 : 1;
                    s.buildNodeConfigDialog();
                });
                wrToggleRow.addView(s.wrapWeight(wrToggle));
                s.cfgParamBox.addView(wrToggleRow);

                if (waitRandom) {
                    LinearLayout wrMinRow = s.makeConfigRow("最小延迟(ms)");
                    s.cfgWaitMin = s.makeNumEdit(a.getX1() > 0 ? a.getX1() : 50);
                    wrMinRow.addView(s.wrapWeight(s.cfgWaitMin));
                    s.cfgParamBox.addView(wrMinRow);

                    LinearLayout wrMaxRow = s.makeConfigRow("最大延迟(ms)");
                    s.cfgDuration = s.makeNumEdit(a.getDuration() > 0
                            ? a.getDuration() : 500);
                    wrMaxRow.addView(s.wrapWeight(s.cfgDuration));
                    s.cfgParamBox.addView(wrMaxRow);
                } else {
                    LinearLayout waitRow = s.makeConfigRow("等待时长(ms)");
                    s.cfgDuration = s.makeNumEdit(a.getDuration());
                    waitRow.addView(s.wrapWeight(s.cfgDuration));
                    s.cfgParamBox.addView(waitRow);
                }
                break;

            case INPUT:
                fillWaitInput(a);
            break;

            case COMMENT:
                LinearLayout textRow = s.makeConfigRow("备注内容");
                s.cfgText = s.makeTextEdit(a.getText());
                textRow.addView(s.wrapWeight(s.cfgText));
                s.cfgParamBox.addView(textRow);
                break;

            case LAUNCH_APP:
            case CLOSE_APP: {
                fillLaunchClose(a);
            }
            break;

            case SET_VAR:
            case VAR_FROM_CLIPBOARD:
            case VAR_TO_CLIPBOARD:
            case VAR_FROM_FILE:
            case VAR_TO_FILE:
            case CALC: {
                fillVarOps(a);
            }
            break;

            case FIND_NODE: {
                fillFindNode(a);
            }
            break;

            case FIND_IMAGE: {
                fillFindImage(a);
            }
            break;

            case FIND_COLOR: {
                fillFindColor(a);
            }
            break;

            case IF: {
                fillIf(a);
            }
            break;

            case JUMP: {
                fillJump(a);
            }
            break;

            case STOP_SCRIPT:
                s.cfgParamBox.addView(s.makeHintText(
                        "运行到此动作（含监听触发）时，立即停止整个脚本运行。"
                                + "常用于「动作运行失败后」监听，失败即终止。"));
                break;

            case LOOP_START: {
                fillLoopStart(a);
            }
            break;

            case LOOP_END:
                s.cfgParamBox.addView(s.makeHintText(
                        "回到配对的「循环开始」处继续下一轮；次数用完则继续执行"
                                + "本节点之后的节点。无需其他参数。"));
                break;

            case FOR_EACH: {
                fillForEach(a);
            }
            break;

            case BREAK:
                s.cfgParamBox.addView(s.makeHintText(
                        "结束当前所在的最内层循环，从其「循环结束」之后继续。"
                                + "常与「条件跳转」配合实现循环内提前退出。"));
                break;

            case WAIT_COND: {
                fillWaitCond(a);
            }
            break;

            case RANDOM_CLICK: {
                fillRandomClick(a);
            }
            break;

            case RANDOM_WAIT: {
                fillRandomWait(a);
            }
            break;

            case TOAST: {
                fillToast(a);
            }
            break;

            case NOTIFY_READ: {
                fillNotifyRead(a);
            }
            break;

            case SCREENSHOT_SAVE: {
                fillScreenshotSave(a);
            }
            break;

            case GESTURE_PATH: {
                fillGesturePath(a);
            }
            break;

            case SYS_INFO: {
                fillSysInfo(a);
            }
            break;

            case TIME_VAR: {
                fillTimeVar(a);
            }
            break;

            case RANDOM_VAR: {
                fillRandomVar(a);
            }
            break;

            case JSON_GET: {
                fillJsonGet(a);
            }
            break;

            case REGEX_GET: {
                fillRegexGet(a);
            }
            break;

            case STR_OP: {
                fillStrOp(a);
            }
            break;

            case VAR_SNAPSHOT: {
                fillVarSnapshot(a);
            }
            break;

            case FILE_MGR: case LIST_DIR: case FILE_LINES: case FILE_ZIP:
            case ASK_CHOICE: case ASK_INPUT: case VIBRATE: case TTS_SPEAK:
            case NOTIFY_SEND: case NET_DIAG: case DOWNLOAD_FILE:
            case EXCEL_OP: {
                fillFileExcel(a);
            }
            break;

            case SCREEN_BRIGHT: case SCREEN_POWER: case AUTO_ROTATE:
            case FLASHLIGHT: case MEDIA_CTRL: case DND_MODE: case RINGER_MODE:
            case WIFI_SWITCH: case DATA_SWITCH: case AIRPLANE_MODE: case SYS_KEY:
            case REBOOT_DEVICE: case CLEAR_APP_DATA: case APP_INSTALL:
            case FORCE_STOP: case BATTERY_INFO: case APP_LIST: {
                fillSysMode(a);
            }
            break;

            case SHELL_CMD: {
                fillShellCmd(a);
            }
            break;

            case LIST_OP:
            case DICT_OP: {
                fillListDictOp(a);
            }
            break;

            case MULTI_TOUCH: {
                fillMultiTouch(a);
            }
            break;

            case VOLUME: {
                LinearLayout row = s.makeConfigRow("动作");
                s.cfgOpSpinner = s.makeSpinner(Action.VOLUME_KEYS,
                        a.getOp() >= 0 && a.getOp() < Action.VOLUME_KEYS.length
                                ? a.getOp() : 0);
                row.addView(s.wrapWeight(s.cfgOpSpinner));
                s.cfgParamBox.addView(row);
                s.cfgParamBox.addView(s.makeHintText(
                        "音量调节针对媒体音量并弹系统音量条；亮屏点亮屏幕"
                                + "（不解锁，有锁屏密码仍需手动）；息屏需要 Android 9+。"));
                break;
            }

            case OCR_TEXT: {
                fillOcrText(a);
            }
            break;

            case OCR_FIND: {
                fillOcrFind(a);
            }
            break;

            case HTTP: {
                fillHttp(a);
            }
            break;

            default:
                s.cfgParamBox.addView(s.makeHintText("此节点无需配置参数"));
                break;
        }
    }

    private void fillMultiClick(Action a) {
            // v2.34.8 多指点击：N 行坐标 = N 根手指同时点击
            LinearLayout mcHead = s.makeConfigRow("手指坐标(每行一根手指)");
            TextView mcAdd = new TextView(s);
            mcAdd.setText("添加手指 +");
            mcAdd.setTextColor(0xFF3D6BFB);
            mcAdd.setTextSize(12);
            mcAdd.setGravity(Gravity.CENTER);
            mcAdd.setBackground(s.boxBg());
            mcAdd.setPadding(s.dp(10), s.dp(6), s.dp(10), s.dp(6));
            mcAdd.setOnClickListener(v -> s.addMcRow(0, 0, 0, 0, false));
            mcHead.addView(mcAdd, new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            s.cfgParamBox.addView(mcHead);
            s.cfgPtsBox = new LinearLayout(s);
            s.cfgPtsBox.setOrientation(LinearLayout.VERTICAL);
            s.cfgParamBox.addView(s.cfgPtsBox);
            // 初始化行：拾取结果 > 未保存编辑 > 节点数据
            if (s.dlgMultiPts != null) {
                s.ptsTextCache = s.dlgMultiPts;
                s.dlgMultiPts = null;
            } else if (s.ptsTextCache == null) {
                s.ptsTextCache = a.getText() != null
                        && a.getText().contains(",")
                        ? a.getText() : "";
            }
            s.buildMcRows(s.ptsTextCache);
            // 多指拾取：依次点选，每点一根手指
            LinearLayout mcPickRow = s.makeConfigRow("屏幕拾取");
            TextView mcPickBtn = new TextView(s);
            mcPickBtn.setText("多指拾取");
            mcPickBtn.setTextColor(0xFF3D6BFB);
            mcPickBtn.setTextSize(12);
            mcPickBtn.setGravity(Gravity.CENTER);
            mcPickBtn.setBackground(s.boxBg());
            mcPickBtn.setPadding(s.dp(14), s.dp(7), s.dp(14), s.dp(7));
            mcPickBtn.setOnClickListener(v -> {
                if (s.configAction == null) {
                    return;
                }
                s.pickForDialog = true;
                s.pickSlot = 1;
                s.pickMultiMode = true;
                s.pickMultiList.clear();
                s.removeNodeConfigOverlayOnly();
                s.stashPanel();
                s.startCoordinatePick(Action.ActionType.CLICK);
            });
            mcPickRow.addView(mcPickBtn, new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            s.cfgParamBox.addView(mcPickRow);
            // 连击：整组手指重复按下的次数与间隔（区间随机）
            LinearLayout mcTapRow = s.makeConfigRow("连击次数(下限 / 上限)");
            s.cfgTapN = s.makeNumEdit(a.getNodeTapCount() > 0
                    ? a.getNodeTapCount() : 1);
            mcTapRow.addView(s.wrapWeight(s.cfgTapN));
            s.cfgTapN2 = s.makeNumEdit(a.getNodeTapCountMax());
            s.cfgTapN2.setHint("0=固定次数");
            mcTapRow.addView(s.wrapWeight(s.cfgTapN2));
            s.cfgParamBox.addView(mcTapRow);
            LinearLayout mcGapRow = s.makeConfigRow("间隔 ms(下限 / 上限)");
            s.cfgTapGap = s.makeNumEdit(a.getNodeDblGapMs() > 0
                    ? a.getNodeDblGapMs() : 100);
            mcGapRow.addView(s.wrapWeight(s.cfgTapGap));
            s.cfgTapGap2 = s.makeNumEdit(a.getNodeDblGapMax());
            s.cfgTapGap2.setHint("0=固定间隔");
            mcGapRow.addView(s.wrapWeight(s.cfgTapGap2));
            s.cfgParamBox.addView(mcGapRow);
            // v2.34.9 按下方式：同时 / 错峰（每指随机延迟 0~50ms）
            LinearLayout mcStRow = s.makeConfigRow("按下方式");
            LinearLayout mcStBtns = new LinearLayout(s);
            mcStBtns.setOrientation(LinearLayout.HORIZONTAL);
            final TextView[] mcStB = new TextView[2];
            final String[] mcStNames = {"同时按下", "错峰按下"};
            s.dlgMcStagger = a.getOp() == 1 ? 1 : 0;
            for (int i = 0; i < 2; i++) {
                final int idx = i;
                TextView b = new TextView(s);
                b.setText(mcStNames[i]);
                b.setTextSize(12);
                b.setGravity(Gravity.CENTER);
                b.setPadding(s.dp(2), s.dp(8), s.dp(2), s.dp(8));
                b.setOnClickListener(v -> {
                    s.dlgMcStagger = idx;
                    s.applyShellModeButtons(mcStB, idx);
                });
                mcStB[i] = b;
                LinearLayout.LayoutParams blp =
                        new LinearLayout.LayoutParams(0,
                                android.view.ViewGroup.LayoutParams
                                        .WRAP_CONTENT, 1f);
                blp.setMargins(s.dp(i == 0 ? 0 : 3), 0, 0, 0);
                mcStBtns.addView(b, blp);
            }
            s.applyShellModeButtons(mcStB, s.dlgMcStagger);
            mcStRow.addView(s.wrapWeight(mcStBtns));
            s.cfgParamBox.addView(mcStRow);
            // v2.34.9 分组：N 组依次按下，组内同时
            LinearLayout mcGrRow = s.makeConfigRow("分组数 / 组间隔ms");
            s.cfgMcGroups = s.makeNumEdit(a.getTargetIndex() > 0
                    ? a.getTargetIndex() : 1);
            mcGrRow.addView(s.wrapWeight(s.cfgMcGroups));
            s.cfgMcGroupGap = s.makeNumEdit(a.getNodeIndex() > 0
                    ? a.getNodeIndex() : 300);
            mcGrRow.addView(s.wrapWeight(s.cfgMcGroupGap));
            s.cfgParamBox.addView(mcGrRow);
            // v2.34.9 按压时长区间
            LinearLayout mcPrRow = s.makeConfigRow("按压时长ms(下限 / 上限)");
            s.cfgMcPress = s.makeNumEdit(a.getDuration() > 0
                    ? a.getDuration() : 60);
            mcPrRow.addView(s.wrapWeight(s.cfgMcPress));
            s.cfgMcPressMax = s.makeNumEdit(0);
            s.cfgMcPressMax.setHint("0=固定时长");
            mcPrRow.addView(s.wrapWeight(s.cfgMcPressMax));
            s.cfgParamBox.addView(mcPrRow);
            // v2.34.9 预览：不点击，播放各手指按下/抬起动画
            LinearLayout mcPvRow = s.makeConfigRow("预览");
            TextView mcPvBtn = new TextView(s);
            mcPvBtn.setText("▶ 预览手势");
            mcPvBtn.setTextColor(0xFF3D6BFB);
            mcPvBtn.setTextSize(12);
            mcPvBtn.setGravity(Gravity.CENTER);
            mcPvBtn.setBackground(s.boxBg());
            mcPvBtn.setPadding(s.dp(14), s.dp(7), s.dp(14), s.dp(7));
            mcPvBtn.setOnClickListener(v -> s.previewMultiClick());
            mcPvRow.addView(mcPvBtn, new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            s.cfgParamBox.addView(mcPvRow);
            s.cfgParamBox.addView(s.makeHintTextDark(
                    "每行=一根手指。「按」=原地点击，「滑」=按住滑到终点。错峰=每指随机延迟 0~50ms 按下；分组=手指分批依次按下，组内同时。"));
            s.cfgParamBox.addView(s.makeHelpBtnRow());
    }

    private void fillClickSwipe(Action a) {
            // v2.33.4 点击配置面板整理：顶部「点击模式」行（单点/多点），
            // 切换时显隐下方对应区块；保存时按模式写回
            if (a.getType() == Action.ActionType.CLICK
                    || a.getType() == Action.ActionType.SHELL_CLICK) {
                boolean mi = s.dlgClickMulti != null ? s.dlgClickMulti == 1
                        : (a.getText() != null && a.getText().contains(","));
                s.dlgClickMulti = mi ? 1 : 0;
                LinearLayout modeRow = s.makeConfigRow("点击模式");
                LinearLayout modeBtns = new LinearLayout(s);
                modeBtns.setOrientation(LinearLayout.HORIZONTAL);
                final TextView[] cmB = new TextView[2];
                final String[] cmNames = {"单点", "多点"};
                for (int i = 0; i < 2; i++) {
                    final int idx = i;
                    TextView b = new TextView(s);
                    b.setText(cmNames[i]);
                    b.setTextSize(12);
                    b.setGravity(Gravity.CENTER);
                    b.setPadding(s.dp(2), s.dp(8), s.dp(2), s.dp(8));
                    b.setOnClickListener(v -> {
                        s.dlgClickMulti = idx;
                        s.applyShellModeButtons(cmB, idx);
                        s.updateClickModeVis();
                    });
                    cmB[i] = b;
                    LinearLayout.LayoutParams clp =
                            new LinearLayout.LayoutParams(0,
                                    android.view.ViewGroup.LayoutParams
                                            .WRAP_CONTENT, 1f);
                    clp.setMargins(s.dp(i == 0 ? 0 : 3), 0, 0, 0);
                    modeBtns.addView(b, clp);
                }
                s.applyShellModeButtons(cmB, s.dlgClickMulti);
                LinearLayout.LayoutParams clp2 =
                        new LinearLayout.LayoutParams(
                                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                                android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
                clp2.topMargin = s.dp(6);
                modeRow.addView(modeBtns, clp2);
                s.cfgParamBox.addView(modeRow);
            }
            if (s.coordsInputMode) {
                // 输入坐标模式
                if (a.getType() != Action.ActionType.SWIPE) {
                    LinearLayout row = s.makeConfigRow("点击坐标");
                    s.cfgX1 = s.makeNumEdit(s.dlgX1 != null ? s.dlgX1 : a.getX1());
                    s.cfgY1 = s.makeNumEdit(s.dlgY1 != null ? s.dlgY1 : a.getY1());
                    row.addView(s.wrapWeight(s.cfgX1));
                    row.addView(s.wrapWeight(s.cfgY1));
                    s.addToClickSingle(row);
                    s.addToClickSingle(s.makePickBtnRow(
                            "拾取坐标", 1, null));
                } else {
                    LinearLayout row1 = s.makeConfigRow("起点");
                    s.cfgX1 = s.makeNumEdit(s.dlgX1 != null ? s.dlgX1 : a.getX1());
                    s.cfgY1 = s.makeNumEdit(s.dlgY1 != null ? s.dlgY1 : a.getY1());
                    row1.addView(s.wrapWeight(s.cfgX1));
                    row1.addView(s.wrapWeight(s.cfgY1));
                    s.cfgParamBox.addView(row1);

                    LinearLayout row2 = s.makeConfigRow("终点");
                    s.cfgX2 = s.makeNumEdit(s.dlgX2 != null ? s.dlgX2 : a.getX2());
                    s.cfgY2 = s.makeNumEdit(s.dlgY2 != null ? s.dlgY2 : a.getY2());
                    row2.addView(s.wrapWeight(s.cfgX2));
                    row2.addView(s.wrapWeight(s.cfgY2));
                    s.cfgParamBox.addView(row2);
                    // v2.30.4 起点/终点分别拾取
                    s.cfgParamBox.addView(s.makePickBtnRow(
                            "拾取起点", 1, "拾取终点|2"));
                }
            } else {
                // 坐标按钮模式（点击按钮 → 屏幕拾取 / 输入坐标）
                if (a.getType() == Action.ActionType.SWIPE) {
                    s.cfgParamBox.addView(s.makeCoordButtonRow("起点",
                            s.dlgX1 != null ? s.dlgX1 : a.getX1(),
                            s.dlgY1 != null ? s.dlgY1 : a.getY1(), 1));
                    s.cfgParamBox.addView(s.makeCoordButtonRow("终点",
                            s.dlgX2 != null ? s.dlgX2 : a.getX2(),
                            s.dlgY2 != null ? s.dlgY2 : a.getY2(), 2));
                } else {
                    s.addToClickSingle(s.makeCoordButtonRow("点击坐标",
                            s.dlgX1 != null ? s.dlgX1 : a.getX1(),
                            s.dlgY1 != null ? s.dlgY1 : a.getY1(), 1));
                }
            }
            if (a.getType() != Action.ActionType.CLICK
                    && a.getType() != Action.ActionType.SHELL_CLICK) {
                LinearLayout durRow = s.makeConfigRow(
                        a.getType() == Action.ActionType.WAIT ? "时长(ms)" :
                                (a.getType() == Action.ActionType.SWIPE ? "滑动时长(ms)" : "按住时长(ms)"));
                s.cfgDuration = s.makeNumEdit(a.getDuration());
                durRow.addView(s.wrapWeight(s.cfgDuration));
                s.cfgParamBox.addView(durRow);
            }
            // v2.32.2 坐标点击增强：力度/连击/多点/偏移
            if (a.getType() == Action.ActionType.CLICK
                    || a.getType() == Action.ActionType.SHELL_CLICK) {
                s.dlgMultiRand = "rand".equals(a.getText2()) ? 1 : 0;
                if (a.getType() == Action.ActionType.CLICK) {
                // 力度：标准 / 轻点 / 重按
                LinearLayout prsRow = s.makeConfigRow("点击力度");
                LinearLayout prsBtns = new LinearLayout(s);
                prsBtns.setOrientation(LinearLayout.HORIZONTAL);
                final TextView[] prsB = new TextView[3];
                final String[] prsNames = {"标准", "轻点", "重按"};
                int curPrs = s.dlgPressure != null ? s.dlgPressure
                        : a.getNodePressure();
                s.dlgPressure = curPrs;
                s.dlgMultiRand = "rand".equals(a.getText2()) ? 1 : 0;
                for (int i = 0; i < 3; i++) {
                    final int idx = i;
                    TextView b = new TextView(s);
                    b.setText(prsNames[i]);
                    b.setTextSize(12);
                    b.setGravity(Gravity.CENTER);
                    b.setPadding(s.dp(2), s.dp(8), s.dp(2), s.dp(8));
                    b.setOnClickListener(v -> {
                        s.dlgPressure = idx;
                        s.applyShellModeButtons(prsB, idx);
                    });
                    prsB[i] = b;
                    LinearLayout.LayoutParams plp =
                            new LinearLayout.LayoutParams(0,
                                    android.view.ViewGroup.LayoutParams
                                            .WRAP_CONTENT, 1f);
                    plp.setMargins(s.dp(i == 0 ? 0 : 3), 0, 0, 0);
                    prsBtns.addView(b, plp);
                }
                s.applyShellModeButtons(prsB, s.dlgPressure);
                LinearLayout.LayoutParams prsLp =
                        new LinearLayout.LayoutParams(
                                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                                android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
                prsLp.topMargin = s.dp(6);
                prsRow.addView(prsBtns, prsLp);
                s.cfgParamBox.addView(prsRow);
                }
                // v2.33.8 连击次数区间：下限 / 上限（上限留空或0=固定次数）
                // v2.34.2 全局连击行收进 cfgTapBox：启用点击链时整块隐藏
                s.cfgTapBox = new LinearLayout(s);
                s.cfgTapBox.setOrientation(LinearLayout.VERTICAL);
                LinearLayout tapRow = s.makeConfigRow("连击次数(下限 / 上限)");
                s.cfgTapN = s.makeNumEdit(a.getNodeTapCount() > 0
                        ? a.getNodeTapCount() : 1);
                tapRow.addView(s.wrapWeight(s.cfgTapN));
                s.cfgTapN2 = s.makeNumEdit(a.getNodeTapCountMax());
                s.cfgTapN2.setHint("0=固定次数");
                tapRow.addView(s.wrapWeight(s.cfgTapN2));
                s.cfgTapBox.addView(tapRow);
                // 连击间隔区间：下限 / 上限（上限0=固定间隔）
                LinearLayout tapRow2 = s.makeConfigRow("间隔 ms(下限 / 上限)");
                s.cfgTapGap = s.makeNumEdit(a.getNodeDblGapMs() > 0
                        ? a.getNodeDblGapMs() : 100);
                tapRow2.addView(s.wrapWeight(s.cfgTapGap));
                s.cfgTapGap2 = s.makeNumEdit(a.getNodeDblGapMax());
                s.cfgTapGap2.setHint("0=固定间隔");
                tapRow2.addView(s.wrapWeight(s.cfgTapGap2));
                s.cfgTapBox.addView(tapRow2);
                s.cfgParamBox.addView(s.cfgTapBox);
                // 多点坐标：text 存 "x,y;x,y"，随机单点 text2="rand"
                // v2.33.4 多点相关行收进 cfgMultiBox，单点模式下整块隐藏
                s.cfgMultiBox = new LinearLayout(s);
                s.cfgMultiBox.setOrientation(LinearLayout.VERTICAL);
                // v2.34.4 结构化行编辑：每行 X/Y + 行内定位拾取 + 删除；底部「添加坐标」
                LinearLayout mpHead = s.makeConfigRow("多点坐标");
                TextView ptAdd = new TextView(s);
                ptAdd.setText("添加坐标 +");
                ptAdd.setTextColor(0xFF3D6BFB);
                ptAdd.setTextSize(12);
                ptAdd.setGravity(Gravity.CENTER);
                ptAdd.setBackground(s.boxBg());
                ptAdd.setPadding(s.dp(10), s.dp(6), s.dp(10), s.dp(6));
                ptAdd.setOnClickListener(v -> s.addPtRow(0, 0));
                mpHead.addView(ptAdd, new LinearLayout.LayoutParams(
                        0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
                s.cfgMultiBox.addView(mpHead);
                s.cfgPtsBox = new LinearLayout(s);
                s.cfgPtsBox.setOrientation(LinearLayout.VERTICAL);
                s.cfgMultiBox.addView(s.cfgPtsBox);
                // 初始化行：拾取结果 > 未保存编辑 > 节点数据
                if (s.dlgMultiPts != null) {
                    s.ptsTextCache = s.dlgMultiPts;
                    s.dlgMultiPts = null;
                } else if (s.ptsTextCache == null) {
                    s.ptsTextCache = a.getText() != null
                            && a.getText().contains(",")
                            ? a.getText() : "";
                }
                s.buildPtRows(s.ptsTextCache);
                // v2.33.4 多点模式下内嵌「多点拾取」入口
                LinearLayout mpPickRow = s.makeConfigRow("屏幕拾取");
                TextView mpPickBtn = new TextView(s);
                mpPickBtn.setText("多点拾取");
                mpPickBtn.setTextColor(0xFF3D6BFB);
                mpPickBtn.setTextSize(12);
                mpPickBtn.setGravity(Gravity.CENTER);
                mpPickBtn.setBackground(s.boxBg());
                mpPickBtn.setPadding(s.dp(14), s.dp(7), s.dp(14), s.dp(7));
                mpPickBtn.setOnClickListener(v -> {
                    if (s.configAction == null) {
                        return;
                    }
                    s.pickForDialog = true;
                    s.pickSlot = 1;
                    s.pickMultiMode = true;
                    s.pickMultiList.clear();
                    s.removeNodeConfigOverlayOnly();
                    s.stashPanel();
                    s.startCoordinatePick(Action.ActionType.CLICK);
                });
                mpPickRow.addView(mpPickBtn, new LinearLayout.LayoutParams(
                        0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
                s.cfgMultiBox.addView(mpPickRow);
                // v2.34.2 点击链：每点独立 次数/间隔 区间
                LinearLayout chainHead = s.makeConfigRow("点击链(每点独立参数)");
                TextView chainGen = new TextView(s);
                chainGen.setText("按多点坐标生成链");
                chainGen.setTextColor(0xFF3D6BFB);
                chainGen.setTextSize(12);
                chainGen.setGravity(Gravity.CENTER);
                chainGen.setBackground(s.boxBg());
                chainGen.setPadding(s.dp(10), s.dp(6), s.dp(10), s.dp(6));
                chainGen.setOnClickListener(v -> {
                    s.buildChainRows();
                    s.updateTapBoxVis();
                });
                chainHead.addView(chainGen, new LinearLayout.LayoutParams(
                        0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
                TextView chainClr = new TextView(s);
                chainClr.setText("清除链");
                chainClr.setTextColor(0xFFEF5350);
                chainClr.setTextSize(12);
                chainClr.setGravity(Gravity.CENTER);
                chainClr.setBackground(s.boxBg());
                chainClr.setPadding(s.dp(10), s.dp(6), s.dp(10), s.dp(6));
                chainClr.setOnClickListener(v -> {
                    if (s.cfgChainBox != null) {
                        s.cfgChainBox.removeAllViews();
                    }
                    s.chainPts.clear();
                    s.chainEdits.clear();
                    s.updateTapBoxVis();
                    s.toast("已清除点击链，恢复全局连击设置");
                });
                LinearLayout.LayoutParams ccLp =
                        new LinearLayout.LayoutParams(
                                android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                                android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
                ccLp.leftMargin = s.dp(6);
                chainHead.addView(chainClr, ccLp);
                s.cfgMultiBox.addView(chainHead);
                s.cfgChainBox = new LinearLayout(s);
                s.cfgChainBox.setOrientation(LinearLayout.VERTICAL);
                s.cfgMultiBox.addView(s.cfgChainBox);
                // 已有链则直接回显编辑行
                if (a.getNodeChain() != null) {
                    s.fillChainRows(a.getNodeChain());
                    s.updateTapBoxVis();
                }
                s.cfgMultiBox.addView(s.makeHintTextDark(
                        "每行：次数区间(如 2-5，固定填 2)、间隔区间(如 80-200，固定填 80)。留空沿用上方连击设置。坐标变化后请重新生成链。"));
                // 多点执行方式：顺序点击 / 随机取一点
                boolean mpRand = "rand".equals(a.getText2());
                LinearLayout mpModeRow = s.makeConfigRow("多点执行方式");
                LinearLayout mpModeBtns = new LinearLayout(s);
                mpModeBtns.setOrientation(LinearLayout.HORIZONTAL);
                final TextView[] mpB = new TextView[2];
                final String[] mpNames = {"顺序点击", "随机取一点"};
                for (int i = 0; i < 2; i++) {
                    final int idx = i;
                    TextView b = new TextView(s);
                    b.setText(mpNames[i]);
                    b.setTextSize(12);
                    b.setGravity(Gravity.CENTER);
                    b.setPadding(s.dp(2), s.dp(8), s.dp(2), s.dp(8));
                    b.setOnClickListener(v -> {
                        s.dlgMultiRand = idx;
                        s.applyShellModeButtons(mpB, idx);
                    });
                    mpB[i] = b;
                    LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(0,
                            android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                    ml.setMargins(s.dp(i == 0 ? 0 : 3), 0, 0, 0);
                    mpModeBtns.addView(b, ml);
                }
                s.applyShellModeButtons(mpB, mpRand ? 1 : 0);
                LinearLayout.LayoutParams mpModeLp =
                        new LinearLayout.LayoutParams(
                                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                                android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
                mpModeLp.topMargin = s.dp(6);
                mpModeRow.addView(mpModeBtns, mpModeLp);
                s.cfgMultiBox.addView(mpModeRow);
                s.cfgParamBox.addView(s.cfgMultiBox);
                s.updateClickModeVis();
                // 相对偏移 dx/dy（在坐标基础上偏移）
                LinearLayout offRow = s.makeConfigRow("相对偏移(dx / dy)");
                s.cfgDx = s.makeNumEdit(a.getNodeActDelay());
                offRow.addView(s.wrapWeight(s.cfgDx));
                s.cfgDy = s.makeNumEdit(a.getNodeActDelayMax());
                offRow.addView(s.wrapWeight(s.cfgDy));
                s.cfgParamBox.addView(offRow);
                // v2.33.9 使用说明按钮（样式同输入节点 v2.29.9）：弹窗说明
                TextView clickHelpBtn = new TextView(s);
                clickHelpBtn.setText("使用说明");
                clickHelpBtn.setTextColor(0xFF3D6BFB);
                clickHelpBtn.setTextSize(12);
                clickHelpBtn.setTypeface(null, android.graphics.Typeface.BOLD);
                clickHelpBtn.setGravity(Gravity.CENTER);
                clickHelpBtn.setHeight(s.dp(30));
                clickHelpBtn.setBackground(s.boxBg());
                LinearLayout.LayoutParams chLp = new LinearLayout.LayoutParams(
                        android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                        s.dp(30));
                chLp.topMargin = s.dp(8);
                clickHelpBtn.setLayoutParams(chLp);
                clickHelpBtn.setOnClickListener(v -> { if (a.getType() == Action.ActionType.SHELL_CLICK) s.showShellClickHelp(); else s.showClickHelp(); });
                s.cfgParamBox.addView(clickHelpBtn);
            }
            if (a.getType() == Action.ActionType.LONG_CLICK) {
                // v2.32.2 长按时长支持 {{变量}}（text 存表达式，优先于 duration）
                LinearLayout lcRow = s.makeConfigRow("时长变量(可选)");
                s.cfgLcDur = new EditText(s);
                s.cfgLcDur.setTextSize(13);
                s.cfgLcDur.setSingleLine(true);
                s.cfgLcDur.setHint("{{变量}}，优先于「按住时长」");
                if (a.getText() != null && a.getText().contains("{{")) {
                    s.cfgLcDur.setText(a.getText());
                }
                lcRow.addView(s.wrapWeight(s.cfgLcDur));
                s.cfgParamBox.addView(lcRow);
            }
    }

    private void fillWaitInput(Action a) {
            // v2.26.9 输入方式：常规 / Shizuku / 剪贴板（单行三按钮）
            LinearLayout inputRow0 = s.makeConfigRow("执行方式");
            LinearLayout mtBtns = new LinearLayout(s);
            mtBtns.setOrientation(LinearLayout.HORIZONTAL);
            final TextView[] mtB = new TextView[4];
            final String[] mtNames =
                    {"常规", "Shizuku", "剪贴板", "文件"};
            int mtPre = a.getOp();
            if (mtPre < 0 || mtPre > 3) {
                mtPre = 0;
            }
            s.dlgInputMethod = mtPre;
            for (int mi = 0; mi < 4; mi++) {
                final int idx = mi;
                TextView b = new TextView(s);
                b.setText(mtNames[mi]);
                b.setTextSize(12);
                b.setGravity(Gravity.CENTER);
                b.setPadding(s.dp(4), s.dp(8), s.dp(4), s.dp(8));
                b.setOnClickListener(v -> {
                    s.dlgInputMethod = idx;
                    s.applyShellModeButtons(mtB, idx);
                    // v2.28.6 切换输入方式立即联动显隐
                    s.refreshInputVis();
                });
                mtB[mi] = b;
                LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                        0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                mlp.setMargins(s.dp(mi == 0 ? 0 : 4), 0, 0, 0);
                mtBtns.addView(b, mlp);
            }
            s.applyShellModeButtons(mtB, s.dlgInputMethod);
            inputRow0.addView(s.wrapWeight(mtBtns));
            s.cfgParamBox.addView(inputRow0);
            // 输入文字（v2.28.0 加历史快捷回填）
            LinearLayout inputRow = s.makeConfigRow("输入文字");
            s.cfgText = s.makeTextEdit(a.getText());
            s.cfgText.setHint("要输入的文字内容；支持 {{变量}} 与多行");
            inputRow.addView(s.wrapWeight(s.cfgText));
            TextView histBtn = new TextView(s);
            histBtn.setText("历史");
            histBtn.setTextSize(12);
            histBtn.setTextColor(0xFF3D6BFB);
            histBtn.setGravity(Gravity.CENTER);
            histBtn.setPadding(s.dp(10), 0, s.dp(10), 0);
            histBtn.setOnClickListener(v -> s.showInputHistory());
            inputRow.addView(histBtn);
            // v2.28.8 文件浏览按钮（文件来源模式显示）
            TextView browseBtn = new TextView(s);
            browseBtn.setText("浏览");
            browseBtn.setTextSize(12);
            browseBtn.setTextColor(0xFF3D6BFB);
            browseBtn.setGravity(Gravity.CENTER);
            browseBtn.setPadding(s.dp(10), 0, s.dp(10), 0);
            browseBtn.setOnClickListener(v -> s.showFileBrowser());
            s.browseRef = browseBtn;
            inputRow.addView(browseBtn);
            s.cfgParamBox.addView(s.makeSection("输入内容"));
            s.cfgParamBox.addView(inputRow);
            s.inRowRef = inputRow;
            // v2.28.1 列表编辑区（随机/顺序模式显示，仿官方样式）
            // v2.28.3 列表容器高度自适应（wrapWeight 固定 32dp 会截断多行）
            s.dlgListRow = s.makeConfigRow("文字列表");
            s.dlgListContainer = new LinearLayout(s);
            s.dlgListContainer.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams listLp = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            listLp.leftMargin = s.dp(8);
            s.dlgListRow.addView(s.dlgListContainer, listLp);
            s.cfgParamBox.addView(s.dlgListRow);
            s.dlgAddRow = s.makeConfigRow("添加文字");
            s.dlgListAdd = s.makeTextEdit("");
            s.dlgListAdd.setHint("输入一条文字");
            s.dlgAddRow.addView(s.wrapWeight(s.dlgListAdd));
            TextView addBtn = new TextView(s);
            addBtn.setText("添加");
            addBtn.setTextSize(12);
            addBtn.setTextColor(0xFFFFFFFF);
            addBtn.setGravity(Gravity.CENTER);
            addBtn.setPadding(s.dp(12), s.dp(8), s.dp(12), s.dp(8));
            GradientDrawable addBg = new GradientDrawable();
            addBg.setCornerRadius(s.dp(14));
            addBg.setColor(0xFF3D6BFB);
            addBtn.setBackground(addBg);
            addBtn.setOnClickListener(v -> {
                if (s.dlgListAdd != null && s.dlgInputList != null) {
                    String t = s.dlgListAdd.getText().toString().trim();
                    if (!t.isEmpty()) {
                        s.dlgInputList.add(t);
                        s.dlgListAdd.setText("");
                        s.renderInputList();
                    }
                }
            });
            s.dlgAddRow.addView(addBtn);
            s.cfgParamBox.addView(s.dlgAddRow);
            s.listRowRef = s.dlgListRow;
            s.addRowRef = s.dlgAddRow;
            // v2.28.0 内容来源：直接 / 随机列表 / 顺序列表 / 文件
            LinearLayout srcRow = s.makeConfigRow("输入方式");
            LinearLayout srcBtns = new LinearLayout(s);
            srcBtns.setOrientation(LinearLayout.HORIZONTAL);
            final TextView[] srcB = new TextView[3];
            final String[] srcNames =
                    {"直接", "随机列表", "顺序列表"};
            int srcPre = (a.getTargetIndex() >> 2) & 3;
            if (a.getOp() == 3) {
                srcPre = 0; // v2.28.9 旧「文件」来源迁移为执行方式
            }
            s.dlgInputSrc = srcPre;
            s.dlgInputList = new java.util.ArrayList<>();
            for (String l : s.splitLinesStr(a.getText())) {
                s.dlgInputList.add(l);
            }
            s.renderInputList();
            final String[] srcHints = {
                    "要输入的文字内容；支持 {{变量}} 与多行",
                    "在「文字列表」里添加多条，运行时随机取一条输入",
                    "在「文字列表」里添加多条，每次运行按顺序取下一条"};
            for (int si = 0; si < 3; si++) {
                final int idx = si;
                TextView b = new TextView(s);
                b.setText(srcNames[si]);
                b.setTextSize(12);
                b.setGravity(Gravity.CENTER);
                b.setPadding(s.dp(2), s.dp(8), s.dp(2), s.dp(8));
                b.setOnClickListener(v -> {
                    s.dlgInputSrc = idx;
                    s.applyShellModeButtons(srcB, idx);
                    s.cfgText.setHint(srcHints[idx]);
                    s.refreshInputVis();
                });
                srcB[si] = b;
                LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                        0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                slp.setMargins(s.dp(si == 0 ? 0 : 3), 0, 0, 0);
                srcBtns.addView(b, slp);
            }
            s.applyShellModeButtons(srcB, s.dlgInputSrc);
            if (srcPre > 0 && srcPre < srcHints.length) {
                s.cfgText.setHint(srcHints[srcPre]);
            }
            srcRow.addView(s.wrapWeight(srcBtns));
            s.refreshInputVis();
            s.cfgParamBox.addView(srcRow);
            s.srcRowRef = srcRow;
            // v2.29.3 文件读取方式：依次循环 / 取完停止 / 随机 / 整个文件
            // v2.29.5 标题独占一行，按钮占满整行，避免五个按钮被挤成单字
            LinearLayout frRow = new LinearLayout(s);
            frRow.setOrientation(LinearLayout.VERTICAL);
            frRow.setPadding(0, s.dp(8), 0, s.dp(8));
            TextView frLbl = new TextView(s);
            frLbl.setText("读取方式");
            frLbl.setTextColor(0xDE000000);
            frLbl.setTextSize(12.5f);
            frRow.addView(frLbl);
            LinearLayout frBtns = new LinearLayout(s);
            frBtns.setOrientation(LinearLayout.HORIZONTAL);
            final TextView[] frB = new TextView[5];
            final String[] frNames = {"循环", "取完", "随机", "全部", "指定"};
            int frPre = (a.getTargetIndex() >> 4) & 7;
            s.dlgFileRead = a.getOp() == 3 ? frPre : 0;
            final String[] frHints = {
                    "每次运行依次取文件下一行，取到末尾后回到第一行",
                    "每次运行依次取文件下一行，取完所有行后跳过本节点",
                    "每次运行随机取文件中的一行输入",
                    "读取文件全部内容（多行以换行合并）一次输入",
                    "输入「行号」指定的那一行，支持 {{变量}} 与 last（最后一行）"};
            for (int fi = 0; fi < 5; fi++) {
                final int idx = fi;
                TextView b = new TextView(s);
                b.setText(frNames[fi]);
                b.setTextSize(12);
                b.setGravity(Gravity.CENTER);
                b.setPadding(s.dp(2), s.dp(8), s.dp(2), s.dp(8));
                b.setOnClickListener(v -> {
                    s.dlgFileRead = idx;
                    s.applyShellModeButtons(frB, idx);
                    s.refreshInputVis();
                });
                frB[fi] = b;
                LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(
                        0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                flp.setMargins(s.dp(fi == 0 ? 0 : 3), 0, 0, 0);
                frBtns.addView(b, flp);
            }
            s.applyShellModeButtons(frB, s.dlgFileRead);
            if (a.getOp() == 3 && frPre < frHints.length) {
                s.cfgText.setHint(frHints[frPre]);
            }
            LinearLayout.LayoutParams frBtnLp =
                    new LinearLayout.LayoutParams(
                            android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                            android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
            frBtnLp.topMargin = s.dp(6);
            frRow.addView(frBtns, frBtnLp);
            s.refreshInputVis();
            s.cfgParamBox.addView(frRow);
            s.fReadRowRef = frRow;
            // v2.29.4 指定行：行号输入框（text2 存回，支持 {{变量}} / last）
            LinearLayout fnRow = s.makeConfigRow("行号");
            final EditText frNum = new EditText(s);
            frNum.setTextSize(13);
            frNum.setSingleLine(true);
            frNum.setHint("3、3~10 或 {{变量}}、last");
            if (a.getOp() == 3 && s.dlgFileRead == 4
                    && a.getText2() != null) {
                frNum.setText(a.getText2());
            }
            LinearLayout.LayoutParams fnLp = new LinearLayout.LayoutParams(
                    0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            fnLp.setMargins(s.dp(6), 0, 0, 0);
            fnRow.addView(frNum, fnLp);
            s.refreshInputVis();
            s.cfgParamBox.addView(fnRow);
            s.frNumRef = frNum;
            s.fnRowRef = fnRow;
            // v2.30.2 行过滤：正则仅保留匹配行（文件/列表模式显示，存 pickList）
            LinearLayout ffRow = s.makeConfigRow("行过滤");
            final EditText frFilter = new EditText(s);
            frFilter.setTextSize(13);
            frFilter.setSingleLine(true);
            frFilter.setHint("正则，仅保留匹配的行；留空不过滤");
            String pickPre = a.getPickList() == null
                    ? "" : a.getPickList();
            if (!pickPre.isEmpty()) {
                frFilter.setText(pickPre);
            }
            LinearLayout.LayoutParams ffLp = new LinearLayout.LayoutParams(
                    0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            ffLp.setMargins(s.dp(6), 0, 0, 0);
            ffRow.addView(frFilter, ffLp);
            s.refreshInputVis();
            s.cfgParamBox.addView(ffRow);
            s.frFilterRef = frFilter;
            s.ffRowRef = ffRow;
            // 输入模式：覆盖 / 追加
            LinearLayout imRow = s.makeConfigRow("输入模式");
            LinearLayout imBtns = new LinearLayout(s);
            imBtns.setOrientation(LinearLayout.HORIZONTAL);
            final TextView[] imB = new TextView[2];
            final String[] imNames = {"覆盖", "追加"};
            s.dlgInputAppend = (a.getTargetIndex() & 1) != 0 ? 1 : 0;
            for (int ii = 0; ii < 2; ii++) {
                final int idx = ii;
                TextView b = new TextView(s);
                b.setText(imNames[ii]);
                b.setTextSize(12);
                b.setGravity(Gravity.CENTER);
                b.setPadding(s.dp(4), s.dp(8), s.dp(4), s.dp(8));
                b.setOnClickListener(v -> {
                    s.dlgInputAppend = idx;
                    s.applyTwoButtons(imB, idx);
                });
                imB[ii] = b;
                LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                        0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                blp.setMargins(s.dp(ii == 0 ? 0 : 4), 0, 0, 0);
                imBtns.addView(b, blp);
            }
            s.applyTwoButtons(imB, s.dlgInputAppend);
            imRow.addView(s.wrapWeight(imBtns));
            s.cfgParamBox.addView(s.makeSection("输入行为"));
            s.cfgParamBox.addView(imRow);
            // 输入后回车
            LinearLayout enRow = s.makeConfigRow("输入后回车");
            LinearLayout enBtns = new LinearLayout(s);
            enBtns.setOrientation(LinearLayout.HORIZONTAL);
            final TextView[] enB = new TextView[2];
            final String[] enNames = {"不加", "回车"};
            s.dlgInputEnter = (a.getTargetIndex() & 2) != 0 ? 1 : 0;
            for (int ei = 0; ei < 2; ei++) {
                final int idx = ei;
                TextView b = new TextView(s);
                b.setText(enNames[ei]);
                b.setTextSize(12);
                b.setGravity(Gravity.CENTER);
                b.setPadding(s.dp(4), s.dp(8), s.dp(4), s.dp(8));
                b.setOnClickListener(v -> {
                    s.dlgInputEnter = idx;
                    s.applyTwoButtons(enB, idx);
                });
                enB[ei] = b;
                LinearLayout.LayoutParams blp2 = new LinearLayout.LayoutParams(
                        0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                blp2.setMargins(s.dp(ei == 0 ? 0 : 4), 0, 0, 0);
                enBtns.addView(b, blp2);
            }
            s.applyTwoButtons(enB, s.dlgInputEnter);
            enRow.addView(s.wrapWeight(enBtns));
            // v2.30.2 保存按钮引用供「套用模板」回填选中态
            s.tplMtB = mtB;
            s.tplSrcB = srcB;
            s.tplFrB = frB;
            s.tplImB = imB;
            s.tplEnB = enB;
            s.cfgParamBox.addView(enRow);
            // 逐字符间隔 + 重试次数（v2.26.7 间隔支持区间 50~150 随机）
            // v2.29.8 移入「输入行为」分组
            LinearLayout spRow = s.makeConfigRow("逐字符间隔ms");
            String durPrefill = a.getText2() != null
                    && a.getText2().trim().matches("\\d+\\s*[~\\-]\\s*\\d+")
                    ? a.getText2().trim()
                    : String.valueOf(Math.max(0, a.getDuration()));
            s.cfgDuration = s.makeTextEdit(durPrefill);
            s.cfgDuration.setHint("如 100 或 50~150 随机");
            spRow.addView(s.wrapWeight(s.cfgDuration));
            s.cfgParamBox.addView(spRow);
            s.spRowRef = spRow;
            s.refreshInputVis();
            LinearLayout rtRow = s.makeConfigRow("焦点重试次数");
            s.cfgX2 = s.makeNumEdit(Math.max(0, a.getX2()));
            rtRow.addView(s.wrapWeight(s.cfgX2));
            s.cfgParamBox.addView(rtRow);
            // 目标控件文字（可选）
            LinearLayout ttRow = s.makeConfigRow("目标控件文字");
            s.cfgText3 = s.makeTextEdit(a.getText3());
            s.cfgText3.setHint("填文字匹配；或填 id:控件ID 更稳定");
            ttRow.addView(s.wrapWeight(s.cfgText3));
            s.cfgParamBox.addView(s.makeSection("目标定位"));
            s.cfgParamBox.addView(ttRow);
            // v2.27.3 目标位置：[首个] [n 输入框] [最后一个]
            // n 填了数字（>0）即按第 n 个定位；留空按两侧按钮
            LinearLayout tpRow = s.makeConfigRow("匹配第几个");
            LinearLayout tpBtns = new LinearLayout(s);
            tpBtns.setOrientation(LinearLayout.HORIZONTAL);
            final TextView[] tpB = new TextView[2];
            final String[] tpNames = {"首个", "最后一个"};
            String t3raw0 = a.getText3() == null
                    ? "" : a.getText3().trim();
            int tpPre = 0;
            String tpNPre = "";
            if (t3raw0.matches("#\\d+@.*")) {
                tpPre = 1;
                tpNPre = t3raw0.substring(1, t3raw0.indexOf('@'));
            } else if (t3raw0.startsWith("#last@")) {
                tpPre = 2;
            }
            s.dlgTargetPick = tpPre == 2 ? 2 : 0;
            s.cfgTargetN = s.makeNumEdit(
                    tpNPre.isEmpty() ? 0 : Integer.parseInt(tpNPre));
            s.cfgTargetN.setHint("n=第几个");
            for (int ti = 0; ti < 2; ti++) {
                final int idx = ti;
                TextView b = new TextView(s);
                b.setText(tpNames[ti]);
                b.setTextSize(12);
                b.setGravity(Gravity.CENTER);
                b.setPadding(s.dp(4), s.dp(8), s.dp(4), s.dp(8));
                b.setOnClickListener(v -> {
                    s.dlgTargetPick = idx == 1 ? 2 : 0;
                    s.cfgTargetN.setText("");
                    s.applyTwoButtons(tpB, idx);
                });
                tpB[ti] = b;
                // v2.27.3：按钮与中间输入框统一固定高度，视觉齐平
                LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                        0, s.dp(32), 1f);
                tlp.setMargins(s.dp(ti == 0 ? 0 : 4), 0, 0, 0);
                tpBtns.addView(b, tlp);
            }
            s.applyTwoButtons(tpB, s.dlgTargetPick == 2 ? 1 : 0);
            // n 输入框夹在两个按钮中间，样式与按钮一致
            GradientDrawable nBg = new GradientDrawable();
            nBg.setCornerRadius(s.dp(14));
            nBg.setColor(0xFFEEF1F6);
            s.cfgTargetN.setTextSize(12);
            s.cfgTargetN.setGravity(Gravity.CENTER);
            s.cfgTargetN.setPadding(s.dp(4), 0, s.dp(4), 0);
            s.cfgTargetN.setBackground(nBg);
            s.cfgTargetN.setHintTextColor(0xFF9AA3AF);
            LinearLayout.LayoutParams nLp = new LinearLayout.LayoutParams(
                    0, s.dp(32), 1.4f);
            nLp.setMargins(s.dp(4), 0, s.dp(4), 0);
            tpBtns.addView(s.cfgTargetN, 1, nLp);
            tpRow.addView(s.wrapWeight(tpBtns));
            s.cfgParamBox.addView(tpRow);
            // 坐标（可选）
            if (s.coordsInputMode) {
                LinearLayout coordRow = s.makeConfigRow("输入框坐标");
                s.cfgX1 = s.makeNumEdit(s.dlgX1 != null ? s.dlgX1 : a.getX1());
                s.cfgY1 = s.makeNumEdit(s.dlgY1 != null ? s.dlgY1 : a.getY1());
                coordRow.addView(s.wrapWeight(s.cfgX1));
                coordRow.addView(s.wrapWeight(s.cfgY1));
                s.cfgParamBox.addView(coordRow);
            } else {
                s.cfgParamBox.addView(s.makeCoordButtonRow("输入框坐标（可选）",
                        s.dlgX1 != null ? s.dlgX1 : a.getX1(),
                        s.dlgY1 != null ? s.dlgY1 : a.getY1(), 1));
            }
            // v2.30.2 套用模板：常用输入配置一键填充
            TextView tplBtn = new TextView(s);
            tplBtn.setText("套用模板");
            tplBtn.setTextColor(0xFF3D6BFB);
            tplBtn.setTextSize(12);
            tplBtn.setTypeface(null, android.graphics.Typeface.BOLD);
            tplBtn.setGravity(Gravity.CENTER);
            tplBtn.setHeight(s.dp(30));
            tplBtn.setBackground(s.boxBg());
            LinearLayout.LayoutParams tplLp = new LinearLayout.LayoutParams(
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                    s.dp(30));
            tplLp.topMargin = s.dp(8);
            tplBtn.setLayoutParams(tplLp);
            tplBtn.setOnClickListener(v -> s.showInputTemplates());
            s.cfgParamBox.addView(tplBtn);
            // v2.29.9 使用说明按钮：弹出输入节点使用方法与示例
            TextView inputHelpBtn = new TextView(s);
            inputHelpBtn.setText("使用说明");
            inputHelpBtn.setTextColor(0xFF3D6BFB);
            inputHelpBtn.setTextSize(12);
            inputHelpBtn.setTypeface(null, android.graphics.Typeface.BOLD);
            inputHelpBtn.setGravity(Gravity.CENTER);
            inputHelpBtn.setHeight(s.dp(30));
            inputHelpBtn.setBackground(s.boxBg());
            LinearLayout.LayoutParams ihLp = new LinearLayout.LayoutParams(
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT, s.dp(30));
            ihLp.topMargin = s.dp(8);
            inputHelpBtn.setLayoutParams(ihLp);
            inputHelpBtn.setOnClickListener(v -> s.showInputHelp());
            s.cfgParamBox.addView(inputHelpBtn);
    }

    private void fillVarOps(Action a) {
            Action.ActionType t = a.getType();
            boolean hasValue = t == Action.ActionType.SET_VAR;
            boolean hasFile = t == Action.ActionType.VAR_FROM_FILE
                    || t == Action.ActionType.VAR_TO_FILE;
            boolean isCalc = t == Action.ActionType.CALC;

            LinearLayout nameRow = s.makeConfigRow("变量名");
            s.cfgText = s.makeTextEdit(a.getText());
            s.cfgText.setHint("如 account");
            nameRow.addView(s.wrapWeight(s.cfgText));
            s.cfgParamBox.addView(nameRow);

            if (hasValue || hasFile || isCalc) {
                LinearLayout row2 = s.makeConfigRow(
                        hasValue ? "变量值" : (isCalc ? "计算公式" : "文件路径"));
                s.cfgText2 = s.makeTextEdit(a.getText2());
                if (hasValue) {
                    s.cfgText2.setHint("支持 {{其他变量}} 引用");
                } else if (isCalc) {
                    s.cfgText2.setHint("如 ({{a}} + 2) * 3");
                } else {
                    s.cfgText2.setHint("留空用默认 zdjl_var.txt");
                }
                row2.addView(s.wrapWeight(s.cfgText2));
                s.cfgParamBox.addView(row2);
            }

            if (hasValue) {
                // v2.35.0 快捷运算：赋值/自增/自减/追加
                LinearLayout vOpRow = s.makeConfigRow("运算方式");
                s.cfgOpSpinner = s.makeSpinner(Action.SET_VAR_MODES,
                        a.getOp() >= 0
                                && a.getOp() < Action.SET_VAR_MODES.length
                                ? a.getOp() : 0);
                vOpRow.addView(s.wrapWeight(s.cfgOpSpinner));
                s.cfgParamBox.addView(vOpRow);
                s.cfgParamBox.addView(s.makeHintText(
                        "值里可用 {{名字}} 引用其他变量，或用内置变量：{{剪贴板}} {{屏幕宽}} {{屏幕高}} {{当前应用}} {{随机数}} {{日期}} {{时间}}。\n"
                        + "变量名以 g. 开头 = 全局变量，跨脚本共享（如 g.总签到次数）。\n"
                        + "自增/自减：值为步长；追加：原值尾部拼接。\n"
                        + "类型判断：值填结果变量名，写入 数字/文本/空。\n"
                        + "随机数：值填 下限,上限[,小数位]，如 1,100 或 0,1,2。\n"
                        + "临时赋值：仅本次运行有效，结束自动清除、不落盘。"));
            } else if (isCalc) {
                s.cfgParamBox.addView(s.makeHintText(
                        "公式支持 + - * / % 和括号，{{变量}} 先插值再计算（变量值需为数字）；结果存入变量，整数不带小数点，公式不合法结果为空。"));
            } else if (t == Action.ActionType.VAR_FROM_CLIPBOARD) {
                s.cfgParamBox.addView(s.makeHintText("执行时把当前剪贴板内容存入该变量。"));
            } else if (t == Action.ActionType.VAR_TO_CLIPBOARD) {
                s.cfgParamBox.addView(s.makeHintText(
                        "执行时把该变量的值复制到剪贴板；变量未设置过则为空。"));
            } else if (t == Action.ActionType.VAR_FROM_FILE) {
                s.cfgParamBox.addView(s.makeHintText(
                        "执行时读取文件全部内容存入变量；相对路径存于应用专属目录 Android/data/com.zdjl.auto/files/。"));
            } else {
                s.cfgParamBox.addView(s.makeHintText(
                        "执行时把变量值写入文件（覆盖）；相对路径存于应用专属目录 Android/data/com.zdjl.auto/files/。"));
            }
            s.cfgParamBox.addView(s.makeHelpBtnRow());
    }

    private void fillFindNode(Action a) {
            // v2.24.38：顶部两个入口按钮并排（选取控件 / 选择器策略）
            LinearLayout topBtns = new LinearLayout(s);
            topBtns.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams tbLp = new LinearLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, s.dp(34));
            tbLp.bottomMargin = s.dp(4);
            topBtns.setLayoutParams(tbLp);

            TextView repick = new TextView(s);
            repick.setText("🎯 选取控件");
            repick.setTextColor(0xFF3D6BFB);
            repick.setTextSize(12.5f);
            repick.setTypeface(null, android.graphics.Typeface.BOLD);
            repick.setGravity(Gravity.CENTER);
            repick.setBackground(s.boxBg());
            LinearLayout.LayoutParams rpLp =
                    new LinearLayout.LayoutParams(0, s.dp(34), 1f);
            rpLp.rightMargin = s.dp(4);
            repick.setLayoutParams(rpLp);
            repick.setOnClickListener(v -> s.startNodePick());
            topBtns.addView(repick);

            TextView stratEntry = new TextView(s);
            stratEntry.setText("⚙ 选择器策略");
            stratEntry.setTextColor(0xFF3D6BFB);
            stratEntry.setTextSize(12.5f);
            stratEntry.setTypeface(null, android.graphics.Typeface.BOLD);
            stratEntry.setGravity(Gravity.CENTER);
            stratEntry.setBackground(s.boxBg());
            LinearLayout.LayoutParams stLp =
                    new LinearLayout.LayoutParams(0, s.dp(34), 1f);
            stLp.leftMargin = s.dp(4);
            stratEntry.setLayoutParams(stLp);
            stratEntry.setOnClickListener(v -> {
                s.strategyFromConfig = true;
                s.showPickStrategy();
            });
            topBtns.addView(stratEntry);
            s.cfgParamBox.addView(topBtns);

            // 分组公共值
            final boolean clickOn = s.dlgClickOnly != null && s.dlgClickOnly == 1;
            final int na = s.dlgNodeAction != null ? s.dlgNodeAction : 0;
            final int cm = s.dlgClickMode != null
                    ? s.dlgClickMode : a.getNodeClickMode();
            String[] CM_SHORT = {"自动", "直接点击", "手势点击",
                    "双击", "Shizuku 注入", "蓝牙 HID"};
            int durMs = a.getDuration() > 0
                    ? (int) a.getDuration() : 5000;

            // —— 选择器组：节点位置 / 仅可点击 / 第几个元素
            LinearLayout gSel = s.nodeGroup("选择器", s.nodeLocSummary()
                    + (clickOn ? " · 可点击" : ""), 0);

            // 节点位置（v2.16.9）：摘要行 +「…」打开多字段弹窗（照官方）
            LinearLayout locRow = s.makeConfigRow("节点位置");
            TextView locBtn = new TextView(s);
            locBtn.setText(s.nodeLocSummary());
            locBtn.setTextColor(0xDE000000);
            locBtn.setTextSize(11);
            locBtn.setGravity(Gravity.CENTER);
            locBtn.setSingleLine(true);
            locBtn.setEllipsize(android.text.TextUtils.TruncateAt.END);
            locBtn.setBackground(s.boxBg());
            locBtn.setPadding(s.dp(14), s.dp(7), s.dp(14), s.dp(7));
            locBtn.setOnClickListener(v -> s.showNodeLocDialog());
            locRow.addView(s.wrapWeight(locBtn));
            gSel.addView(locRow);

            // 仅可点击开关（v2.15.0）：只认 isClickable() 的控件，过滤容器噪音
            LinearLayout clickRow = s.makeConfigRow("仅可点击控件");
            TextView clickBtn = new TextView(s);
            clickBtn.setText(clickOn ? "开" : "关");
            clickBtn.setTextSize(12);
            clickBtn.setGravity(Gravity.CENTER);
            GradientDrawable clickBg = new GradientDrawable();
            clickBg.setCornerRadius(s.dp(6));
            clickBg.setColor(clickOn ? 0xFF3D6BFB : 0xFFF1F2F5);
            clickBtn.setBackground(clickBg);
            clickBtn.setTextColor(clickOn ? 0xFFFFFFFF : 0xDE000000);
            clickBtn.setPadding(s.dp(14), s.dp(7), s.dp(14), s.dp(7));
            clickBtn.setOnClickListener(v -> {
                s.dlgClickOnly = (s.dlgClickOnly != null && s.dlgClickOnly == 1) ? 0 : 1;
                s.buildNodeConfigDialog();
            });
            clickRow.addView(s.wrapWeight(clickBtn));
            gSel.addView(clickRow);

            // 第几个元素（v2.23.0：菜单选择 第1/2/3个、最后一个、随机一个）
            LinearLayout idxRow = s.makeConfigRow("选择第几个元素");
            TextView idxBtn = new TextView(s);
            idxBtn.setText(s.idxLabel(s.dlgNodeIndex != null
                    ? s.dlgNodeIndex : Math.max(1, a.getNodeIndex())));
            idxBtn.setTextColor(0xDE000000);
            idxBtn.setTextSize(12);
            idxBtn.setGravity(Gravity.CENTER);
            idxBtn.setBackground(s.boxBg());
            idxBtn.setPadding(s.dp(14), s.dp(7), s.dp(14), s.dp(7));
            idxBtn.setOnClickListener(v -> s.showIndexChooser());
            idxRow.addView(idxBtn);
            gSel.addView(idxRow);

            // v2.37.30 多命中导出：命中总数→变量 / 全部命中坐标→变量
            LinearLayout cntRow = s.makeConfigRow("命中总数→变量");
            s.cfgNodeCountVar = s.makeTextEdit(a.getNodeCountVar());
            s.cfgNodeCountVar.setHint("如 命中数；0 表示未命中");
            cntRow.addView(s.wrapWeight(s.cfgNodeCountVar));
            gSel.addView(cntRow);
            LinearLayout allRow = s.makeConfigRow("全部坐标→变量");
            s.cfgNodeAllVar = s.makeTextEdit(a.getNodeAllVar());
            s.cfgNodeAllVar.setHint("如 命中坐标；格式 x1,y1;x2,y2;…");
            allRow.addView(s.wrapWeight(s.cfgNodeAllVar));
            gSel.addView(allRow);

            // —— 匹配组：超时 / 区域 / 轮询 / 测试
            LinearLayout gMatch = s.nodeGroup("匹配",
                    "超时" + (durMs >= 1000
                            ? (durMs / 1000f) + "s" : durMs + "ms")
                            + " · " + (s.dlgRegionFull ? "全屏" : "自定义区域")
                            + ((s.dlgCacheMatch != null ? s.dlgCacheMatch
                            : a.getNodeCacheMatch()) == 1
                            ? " · 缓存" : ""),
                    1);

            // 匹配超时
            LinearLayout timeoutRow = s.makeConfigRow("匹配超时(ms)");
            s.cfgDuration = s.makeNumEdit(durMs);
            timeoutRow.addView(s.wrapWeight(s.cfgDuration));
            gMatch.addView(timeoutRow);

            // 识别区域
            String regionText = s.activeRegionText();
            LinearLayout regionRow = s.makeConfigRow("识别区域");
            TextView regionBtn = new TextView(s);
            regionBtn.setText(regionText);
            regionBtn.setTextColor(0xDE000000);
            regionBtn.setTextSize(12);
            regionBtn.setGravity(Gravity.CENTER);
            regionBtn.setBackground(s.boxBg());
            regionBtn.setPadding(s.dp(14), s.dp(7), s.dp(14), s.dp(7));
            regionBtn.setOnClickListener(v -> s.showRegionChooser());
            regionRow.addView(regionBtn);
            gMatch.addView(regionRow);

            // 轮询间隔（v2.23.0：区域轮询查找的步进，默认 300ms）
            LinearLayout pollRow = s.makeConfigRow("轮询间隔(ms)");
            s.cfgPollMs = s.makeNumEdit(a.getPollMs() > 0 ? a.getPollMs() : 300);
            pollRow.addView(s.wrapWeight(s.cfgPollMs));
            gMatch.addView(pollRow);

            // 测试匹配（v2.23.0：按当前配置立即查一次并提示结果）
            LinearLayout testRow = s.makeConfigRow("测试匹配");
            TextView testBtn = new TextView(s);
            testBtn.setText("立即测试");
            testBtn.setTextColor(0xFF3D6BFB);
            testBtn.setTextSize(12);
            testBtn.setGravity(Gravity.CENTER);
            testBtn.setBackground(s.boxBg());
            testBtn.setPadding(s.dp(14), s.dp(7), s.dp(14), s.dp(7));
            testBtn.setOnClickListener(v -> s.testNodeMatch());
            testRow.addView(testBtn);
            gMatch.addView(testRow);

            // v2.24.45：匹配缓存开关（节点级，循环查找复用上次命中）
            final boolean cacheOn =
                    (s.dlgCacheMatch != null ? s.dlgCacheMatch
                            : a.getNodeCacheMatch()) == 1;
            LinearLayout cacheRow = s.makeConfigRow("匹配缓存");
            TextView cacheBtn = new TextView(s);
            cacheBtn.setText(cacheOn ? "开" : "关");
            cacheBtn.setTextSize(12);
            cacheBtn.setGravity(Gravity.CENTER);
            GradientDrawable cacheBg = new GradientDrawable();
            cacheBg.setCornerRadius(s.dp(6));
            cacheBg.setColor(cacheOn ? 0xFF3D6BFB : 0xFFF1F2F5);
            cacheBtn.setBackground(cacheBg);
            cacheBtn.setTextColor(cacheOn ? 0xFFFFFFFF : 0xDE000000);
            cacheBtn.setPadding(s.dp(14), s.dp(7), s.dp(14), s.dp(7));
            cacheBtn.setOnClickListener(v -> {
                s.dlgCacheMatch = (s.dlgCacheMatch != null
                        ? s.dlgCacheMatch
                        : a.getNodeCacheMatch()) == 1 ? 0 : 1;
                s.buildNodeConfigDialog();
            });
            cacheRow.addView(s.wrapWeight(cacheBtn));
            gMatch.addView(cacheRow);

            // —— 执行组：成功后动作 / 点击方式及参数
            String execSummary = Action.NODE_ACTIONS[na];
            if (na == 0 || na == 3) {
                execSummary += " · " + CM_SHORT[
                        Math.max(0, Math.min(5, cm))];
                int rc = a.getNodeRunCount();
                if (rc == -1) {
                    execSummary += " ×∞";
                } else if (rc > 1) {
                    execSummary += " ×" + rc;
                }
                int adS = s.dlgAnchorDir != null ? s.dlgAnchorDir
                        : a.getNodeAnchorDir();
                if (adS > 0) {
                    execSummary += " · 锚点" + new String[]{"无",
                            "左侧", "右侧", "上方", "下方"}[adS];
                }
            } else if ((na == 7 || na == 11)
                    && a.getText2() != null && !a.getText2().isEmpty()) {
                execSummary += " · " + a.getText2();
            }
            LinearLayout gExec = s.nodeGroup("执行", execSummary, 2);

            // 匹配成功后执行
            LinearLayout actRow = s.makeConfigRow("匹配成功后执行");
            TextView actBtn = new TextView(s);
            actBtn.setText(Action.NODE_ACTIONS[na]);
            actBtn.setTextColor(0xDE000000);
            actBtn.setTextSize(12);
            actBtn.setGravity(Gravity.CENTER);
            actBtn.setBackground(s.boxBg());
            actBtn.setPadding(s.dp(14), s.dp(7), s.dp(14), s.dp(7));
            actBtn.setOnClickListener(v -> s.showNodeActionChooser());
            actRow.addView(actBtn);
            gExec.addView(actRow);

            // 结果变量名 / 目标任务名（读文本/取坐标/区域坐标/跳转任务时）
            if (na == 1 || na == 2 || na == 4 || na == 7 || na == 11
                    || na == 12) {
                String lbl = na == 1 ? "文本存入变量"
                        : na == 2 ? "坐标存入变量"
                        : na == 4 ? "区域存入变量"
                        : na == 12 ? "信息存入变量"
                        : "目标任务名";
                LinearLayout varRow = s.makeConfigRow(lbl);
                s.cfgText2 = s.makeTextEdit(a.getText2());
                s.cfgText2.setHint(na == 7 || na == 11
                        ? "填写要跳转的脚本名" : "如 result");
                varRow.addView(s.wrapWeight(s.cfgText2));
                gExec.addView(varRow);
            }

            // v2.24.42：控件信息给变量——保存内容循环切换
            if (na == 12) {
                int prop = s.dlgNodeProp != null ? s.dlgNodeProp
                        : a.getNodeProp();
                LinearLayout propRow = s.makeConfigRow("保存内容");
                TextView propBtn = new TextView(s);
                propBtn.setText(Action.NODE_PROPS[
                        Math.max(0, Math.min(3, prop))]);
                propBtn.setTextColor(0xDE000000);
                propBtn.setTextSize(12);
                propBtn.setGravity(Gravity.CENTER);
                propBtn.setBackground(s.boxBg());
                propBtn.setPadding(s.dp(14), s.dp(7), s.dp(14), s.dp(7));
                propBtn.setOnClickListener(v -> {
                    int cur = s.dlgNodeProp != null ? s.dlgNodeProp
                            : a.getNodeProp();
                    s.dlgNodeProp = (cur + 1) % 4;
                    s.buildNodeConfigDialog();
                });
                propRow.addView(s.wrapWeight(propBtn));
                gExec.addView(propRow);
            }

            // v2.24.39：跳转目标下拉（跳转节点/点击后跳节点）
            if (na == 6 || na == 10) {
                LinearLayout jumpRow = s.makeConfigRow("跳转到节点");
                s.cfgTargetSpinner = s.makeTargetSpinner(a.getTargetIndex());
                jumpRow.addView(s.wrapWeight(s.cfgTargetSpinner));
                gExec.addView(jumpRow);
            }

            // v2.24.41：跳转任务类加「从列表选择」，避免手打脚本名打错
            if (na == 7 || na == 11) {
                LinearLayout pickRow = s.makeConfigRow("从列表选择");
                TextView pickBtn = new TextView(s);
                pickBtn.setText("📋 选择任务");
                pickBtn.setTextColor(0xFF3D6BFB);
                pickBtn.setTextSize(12);
                pickBtn.setGravity(Gravity.CENTER);
                pickBtn.setBackground(s.boxBg());
                pickBtn.setPadding(s.dp(14), s.dp(7), s.dp(14), s.dp(7));
                pickBtn.setOnClickListener(v -> {
                    if (s.cfgText2 != null) {
                        s.showTaskPicker(s.cfgText2);
                    }
                });
                pickRow.addView(s.wrapWeight(pickBtn));
                gExec.addView(pickRow);
            }

            // v2.24.28：点击方式三行（仅「点击元素」时显示，照官方挂在执行动作下）
            // v2.24.30：旧节点「长按控件」(na==3) 也保留编辑入口；并新增「操作前延迟」
            if (na == 0 || na == 3) {
                LinearLayout cmRow = s.makeConfigRow("点击方式");
                TextView cmBtn = new TextView(s);
                // v2.24.38：短名显示，避免长文案被截断
                cmBtn.setText(CM_SHORT[Math.max(0, Math.min(5, cm))]);
                cmBtn.setTextColor(0xDE000000);
                cmBtn.setTextSize(12);
                cmBtn.setGravity(Gravity.CENTER);
                cmBtn.setBackground(s.boxBg());
                cmBtn.setPadding(s.dp(14), s.dp(7), s.dp(14), s.dp(7));
                cmBtn.setOnClickListener(v -> {
                    int cur = s.dlgClickMode != null
                            ? s.dlgClickMode : a.getNodeClickMode();
                    s.dlgClickMode = (cur + 1) % 6;
                    s.buildNodeConfigDialog();
                });
                cmRow.addView(s.wrapWeight(cmBtn));
                gExec.addView(cmRow);

                // v2.24.43：运行次数（1=单次，-1=无限直到脚本停止）
                LinearLayout runRow = s.makeConfigRow("运行次数");
                s.cfgRunCount = s.makeNumEdit(a.getNodeRunCount());
                s.cfgRunCount.setHint("1=单次  -1=无限");
                runRow.addView(s.wrapWeight(s.cfgRunCount));
                gExec.addView(runRow);

                // v2.24.44：相对定位（锚点偏移）——点控件旁边的位置
                String[] ANCHORS = {"无", "控件左侧", "控件右侧",
                        "控件上方", "控件下方"};
                int ad = s.dlgAnchorDir != null ? s.dlgAnchorDir
                        : a.getNodeAnchorDir();
                LinearLayout anRow = s.makeConfigRow("锚点偏移");
                TextView anBtn = new TextView(s);
                anBtn.setText(ANCHORS[Math.max(0, Math.min(4, ad))]);
                anBtn.setTextColor(0xDE000000);
                anBtn.setTextSize(12);
                anBtn.setGravity(Gravity.CENTER);
                anBtn.setBackground(s.boxBg());
                anBtn.setPadding(s.dp(14), s.dp(7), s.dp(14), s.dp(7));
                anBtn.setOnClickListener(v -> {
                    int cur = s.dlgAnchorDir != null ? s.dlgAnchorDir
                            : a.getNodeAnchorDir();
                    s.dlgAnchorDir = (cur + 1) % 5;
                    s.buildNodeConfigDialog();
                });
                anRow.addView(s.wrapWeight(anBtn));
                gExec.addView(anRow);
                if (ad > 0) {
                    LinearLayout adRow = s.makeConfigRow("偏移距离(px)");
                    s.cfgAnchorDist = s.makeNumEdit(a.getNodeAnchorDist() > 0
                            ? a.getNodeAnchorDist() : 40);
                    adRow.addView(s.wrapWeight(s.cfgAnchorDist));
                    gExec.addView(adRow);
                }

                // 按压时长（手势点击有效，>120ms 走长按手势）
                LinearLayout pressRow = s.makeConfigRow("按压时长(ms)");
                s.cfgPressMs = s.makeNumEdit(a.getNodePressMs() > 0
                        ? a.getNodePressMs() : 80);
                pressRow.addView(s.wrapWeight(s.cfgPressMs));
                gExec.addView(pressRow);

                // 随机偏移半径（px，0=控件正中心）
                LinearLayout jitRow = s.makeConfigRow("随机偏移(px)");
                s.cfgJitter = s.makeNumEdit(a.getNodeJitter());
                jitRow.addView(s.wrapWeight(s.cfgJitter));
                gExec.addView(jitRow);

                // v2.24.32：操作前延迟（可填固定值或区间如 300~800，每次随机）
                LinearLayout adRow = s.makeConfigRow("操作前延迟(ms)");
                s.cfgActDelay = s.makeTextEdit(s.delayText(a));
                s.cfgActDelay.setHint("如 500 或 300~800");
                adRow.addView(s.wrapWeight(s.cfgActDelay));
                gExec.addView(adRow);

                // v2.24.43：运行次数>1 时连击次数由运行次数接管，隐藏避免歧义
                int curRuns = a.getNodeRunCount();
                if (s.cfgRunCount != null) {
                    try {
                        curRuns = Integer.parseInt(s.cfgRunCount.getText()
                                .toString().trim());
                    } catch (NumberFormatException ignored) {
        // G18: 静默吞异常改为留痕，线上问题可查
        android.util.Log.w("ZdjlIgnored", "FloatingService NumberFormatException: " + ignored);
    }
                }
                // v2.24.34：Shizuku 压力/触点大小（点击方式=Shizuku 注入时有效）
                if (cm == 4 && (curRuns == 1 || curRuns == 0)) {
                    LinearLayout prRow = s.makeConfigRow("按压压力(%)");
                    s.cfgPressure = s.makeNumEdit(a.getNodePressure() > 0
                            ? a.getNodePressure() : 70);
                    prRow.addView(s.wrapWeight(s.cfgPressure));
                    gExec.addView(prRow);
                    LinearLayout tsRow = s.makeConfigRow("触点大小(%)");
                    s.cfgTouchSize = s.makeNumEdit(a.getNodeTouchSize() > 0
                            ? a.getNodeTouchSize() : 15);
                    tsRow.addView(s.wrapWeight(s.cfgTouchSize));
                    gExec.addView(tsRow);
                    // v2.24.34：连击次数（2=双击，最多 5 连击）
                    LinearLayout tcRow = s.makeConfigRow("连击次数");
                    s.cfgTapCount = s.makeNumEdit(a.getNodeTapCount() > 0
                            ? a.getNodeTapCount() : 1);
                    tcRow.addView(s.wrapWeight(s.cfgTapCount));
                    gExec.addView(tcRow);
                }

                // v2.24.32：连击间隔（双击/Shizuku/蓝牙HID 连击时有效）
                if (cm == 3 || cm == 4 || cm == 5) {
                    LinearLayout gapRow = s.makeConfigRow("连击间隔(ms)");
                    s.cfgDblGap = s.makeTextEdit(a.getNodeDblGapMax() > 0
                            ? a.getNodeDblGapMs() + "~"
                                    + a.getNodeDblGapMax()
                            : String.valueOf(a.getNodeDblGapMs() > 0
                                    ? a.getNodeDblGapMs() : 100));
                    s.cfgDblGap.setHint("如 100 或 200~500");
                    gapRow.addView(s.wrapWeight(s.cfgDblGap));
                    gExec.addView(gapRow);
                }
            }

            s.cfgParamBox.addView(s.makeHintText(
                    "执行时按特征在区域内轮询查找控件（每 300ms 一次），超时未找到则跳下一个节点。读文本/取坐标的结果可配合公式计算与条件跳转。"));
    }

    private void fillFindImage(Action a) {
            // 模板图片：缩略图预览 + 截取按钮
            String tplPath = s.dlgTplPath != null ? s.dlgTplPath : a.getText();
            LinearLayout tplRow = s.makeConfigRow("模板图片");
            LinearLayout tplBox = new LinearLayout(s);
            tplBox.setOrientation(LinearLayout.VERTICAL);
            tplBox.setGravity(Gravity.CENTER);
            // v2.24.51 模板预览条：主模板 + 全部追加模板横向排列，
            // 长按追加模板可移除（主模板只能替换）
            java.util.List<String> allPaths = new java.util.ArrayList<>();
            if (tplPath != null && !tplPath.trim().isEmpty()) {
                allPaths.add(tplPath.trim());
            }
            if (s.dlgTplExtra != null) {
                for (String ep : s.dlgTplExtra.split("[,，]+")) {
                    if (!ep.trim().isEmpty() && !allPaths.contains(ep.trim())) {
                        allPaths.add(ep.trim());
                    }
                }
            }
            LinearLayout tplStrip = new LinearLayout(s);
            tplStrip.setOrientation(LinearLayout.HORIZONTAL);
            tplStrip.setGravity(Gravity.CENTER_VERTICAL);
            int stripN = 0;
            for (String pth : allPaths) {
                android.graphics.Bitmap bmp = android.graphics.BitmapFactory
                        .decodeFile(pth);
                if (bmp == null) {
                    continue;
                }
                stripN++;
                android.widget.FrameLayout cell =
                        new android.widget.FrameLayout(s);
                ImageView tplView = new ImageView(s);
                tplView.setImageBitmap(bmp);
                // 注意：纯颜色背景必须用 setBackgroundColor，
                // setBackgroundResource 传颜色值会抛 Resources$NotFoundException
                tplView.setBackgroundColor(0xFFEEEEEE);
                tplView.setScaleType(ImageView.ScaleType.FIT_CENTER);
                LinearLayout.LayoutParams cellLp = new LinearLayout.LayoutParams(
                        s.dp(72), s.dp(52));
                cellLp.rightMargin = s.dp(6);
                cell.addView(tplView, new android.widget.FrameLayout.LayoutParams(
                        android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                        android.widget.FrameLayout.LayoutParams.MATCH_PARENT));
                // v2.24.54 点击放大：全屏预览该模板（Service 上下文走 OVERLAY 弹窗）
                tplView.setOnClickListener(vc ->
                        s.showTemplateZoom(bmp, pth));
                final boolean isExtra = !pth.equals(allPaths.get(0));
                final String delPath = pth;
                if (isExtra) {
                    TextView x = new TextView(s);
                    x.setText("×");
                    x.setTextColor(0xFFFFFFFF);
                    x.setTextSize(12);
                    x.setTypeface(null, android.graphics.Typeface.BOLD);
                    x.setGravity(Gravity.CENTER);
                    android.graphics.drawable.GradientDrawable xBg =
                            new android.graphics.drawable.GradientDrawable();
                    xBg.setShape(android.graphics.drawable.GradientDrawable.OVAL);
                    xBg.setColor(0xCCD33935);
                    x.setBackground(xBg);
                    android.widget.FrameLayout.LayoutParams xLp =
                            new android.widget.FrameLayout.LayoutParams(
                                    s.dp(18), s.dp(18));
                    xLp.gravity = Gravity.TOP | Gravity.END;
                    xLp.topMargin = s.dp(-4);
                    xLp.rightMargin = s.dp(-4);
                    cell.addView(x, xLp);
                    cell.setOnLongClickListener(vc -> {
                        // 移除追加模板
                        StringBuilder sb = new StringBuilder();
                        for (String ep : s.dlgTplExtra.split("[,，]+")) {
                            if (!ep.trim().isEmpty() && !ep.trim().equals(delPath)) {
                                if (sb.length() > 0) {
                                    sb.append(',');
                                }
                                sb.append(ep.trim());
                            }
                        }
                        s.dlgTplExtra = sb.length() > 0 ? sb.toString() : null;
                        s.buildNodeConfigDialog(); // 刷新预览条
                        s.toast("已移除该模板");
                        return true;
                    });
                } else {
                    cell.setOnLongClickListener(vc -> {
                        s.toast("主模板请用「截取模板→替换」更换");
                        return true;
                    });
                }
                tplStrip.addView(cell, cellLp);
            }
            if (stripN > 0) {
                tplBox.addView(tplStrip);
            }
            TextView tplName = new TextView(s);
            int n = stripN;
            tplName.setText(n == 0 ? "未选择模板"
                    : (n > 1 ? "已选 " + n + " 张模板（任一命中即成功，长按可移除）"
                            // v2.24.60 只显示文件名，完整路径点击缩略图放大可见
                            : new java.io.File(tplPath).getName()));
            tplName.setTextColor(0x8A000000);
            tplName.setTextSize(10);
            tplName.setMaxLines(1);
            tplName.setPadding(0, s.dp(2), 0, 0);
            tplBox.addView(tplName);
            tplRow.addView(tplBox);
            s.cfgParamBox.addView(tplRow);

            // v2.24.63 三个主操作按钮单行三列：截取模板 / 相册选图 / 测试匹配
            // （测试匹配按钮在下方创建后也加入本行）
            LinearLayout tplBtnRow = new LinearLayout(s);
            tplBtnRow.setOrientation(LinearLayout.HORIZONTAL);
            tplBtnRow.setGravity(Gravity.CENTER);
            tplBtnRow.setPadding(0, s.dp(2), 0, s.dp(2));
            s.cfgParamBox.addView(tplBtnRow);

            TextView grab = new TextView(s);
            grab.setText("截取模板");
            grab.setTextColor(0xFF3D6BFB);
            grab.setTextSize(11.5f);
            grab.setTypeface(null, android.graphics.Typeface.BOLD);
            grab.setGravity(Gravity.CENTER);
            grab.setHeight(s.dp(34));
            grab.setBackground(s.boxBg());
            LinearLayout.LayoutParams grabLp = new LinearLayout.LayoutParams(
                    0, s.dp(34), 1f);
            grabLp.rightMargin = s.dp(4);
            grab.setLayoutParams(grabLp);
            grab.setOnClickListener(v -> {
                String cur = s.dlgTplPath != null ? s.dlgTplPath.trim() : "";
                if (cur.isEmpty()) {
                    s.dlgTplAppendMode = false;
                    s.runCaptureFlow(
                            () -> s.startImagePick(s.MODE_PICK_TEMPLATE),
                    () -> {
                        // 未授权截屏：跳授权中转页，授权成功后自动回来框选。
                        // 必须先关掉配置对话框并预收起面板：授权回来走 startImagePick
                        // 才处理的话，对话框/面板会在授权弹窗关闭后短暂可见（"闪一下"）。
                        // 配置数据（configAction/dlg*）暂存仍在，取消授权会全部还原。
                        s.removeNodeConfigOverlayOnly();
                        s.stashPanel();
                        try {
                            android.content.Intent it = new android.content.Intent(
                                    s,
                                    com.zdjl.auto.ui.PickImageProxyActivity.class);
                            it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                                    | Intent.FLAG_ACTIVITY_NO_ANIMATION);
                            s.startActivity(it);
                        } catch (Exception ex) {
                            s.toast("无法打开录屏授权页面");
                            // 中转页没起来，把面板和配置对话框还原回来
                            s.unstashPanel();
                            if (s.panelRoot != null && s.configAction != null) {
                                s.buildNodeConfigDialog();
                            }
                        }
                    });
                } else {
                    // 已有模板：问替换还是追加（多模板组）
                    java.util.List<String> names = new java.util.ArrayList<>();
                    names.add("替换当前模板");
                    names.add("追加为第 " + (1 + s.tplExtraCount()) + " 张模板");
                    android.app.AlertDialog dlg = new android.app.AlertDialog.Builder(s)
                            .setTitle("已有 " + (1 + s.tplExtraCount()) + " 张模板")
                            .setItems(names.toArray(new String[0]), (d, w) -> {
                                s.dlgTplAppendMode = w == 1;
                                s.runCaptureFlow(
                                        () -> s.startImagePick(s.MODE_PICK_TEMPLATE),
                                        () -> {
                                            s.removeNodeConfigOverlayOnly();
                                            s.stashPanel();
                                            try {
                                                android.content.Intent it = new android.content.Intent(
                                                        s,
                                                        com.zdjl.auto.ui.PickImageProxyActivity.class);
                                                it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                                                        | Intent.FLAG_ACTIVITY_NO_ANIMATION);
                                                s.startActivity(it);
                                            } catch (Exception ex) {
                                                s.toast("无法打开录屏授权页面");
                                                s.unstashPanel();
                                                if (s.panelRoot != null && s.configAction != null) {
                                                    s.buildNodeConfigDialog();
                                                }
                                            }
                                        });
                            })
                            .setNegativeButton("取消", null)
                            .create();
                    s.showOverlayDialog(dlg);
                }
            });
            tplBtnRow.addView(grab);

            // v2.24.51 从相册选模板：选一张图片当底图再框选裁剪
            TextView album = new TextView(s);
            album.setText("相册选图");
            album.setTextColor(0xFF3D6BFB);
            album.setTextSize(11.5f);
            album.setTypeface(null, android.graphics.Typeface.BOLD);
            album.setGravity(Gravity.CENTER);
            album.setHeight(s.dp(34));
            album.setBackground(s.boxBg());
            LinearLayout.LayoutParams albumLp = new LinearLayout.LayoutParams(
                    0, s.dp(34), 1f);
            albumLp.leftMargin = s.dp(4);
            albumLp.rightMargin = s.dp(4);
            album.setLayoutParams(albumLp);
            album.setOnClickListener(v -> {
                try {
                    // 与截取模板同流程：先收掉面板与对话框，避免被截进底图/挡住框选层
                    s.removeNodeConfigOverlayOnly();
                    s.stashPanel();
                    android.content.Intent it = new android.content.Intent(
                            s,
                            com.zdjl.auto.ui.PickImageProxyActivity.class);
                    it.putExtra("album", true);
                    it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                            | Intent.FLAG_ACTIVITY_NO_ANIMATION);
                    s.startActivity(it);
                } catch (Exception ex) {
                    s.toast("无法打开相册选择页");
                    s.unstashPanel();
                    if (s.panelRoot != null && s.configAction != null) {
                        s.buildNodeConfigDialog();
                    }
                }
            });
            tplBtnRow.addView(album);

            if (stripN == 0) {
                s.cfgParamBox.addView(s.makeHintText(
                        "先「截取模板」框选屏幕上一小块目标图案（如按钮、图标），执行时在屏幕上找它。"));
            }

            // ========== v2.24.60 面板分组排版 ==========
            // 分组一：触发与执行（默认展开）
            LinearLayout gTrig = s.nodeGroup("触发与执行",
                    "等待消失 · 随机偏移 · 多目标 · 界面门控 · 命中后动作",
                    s.imgGrpOpen, 0);

            // 等待消失 + 命中随机偏移（双列一行）
            LinearLayout trRow = new LinearLayout(s);
            trRow.setOrientation(LinearLayout.HORIZONTAL);
            trRow.setGravity(Gravity.CENTER_VERTICAL);
            trRow.setPadding(0, s.dp(8), 0, s.dp(8));
            trRow.addView(s.makeInlineLabel("等待消失", 0));
            TextView wgBtn = s.makeToggleBtn(s.dlgWaitGone, "开", "关");
            LinearLayout.LayoutParams wgLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            wgLp.leftMargin = s.dp(4);
            wgBtn.setLayoutParams(wgLp);
            wgBtn.setOnClickListener(v -> {
                s.dlgWaitGone = !s.dlgWaitGone;
                wgBtn.setText(s.dlgWaitGone ? "开" : "关");
            });
            trRow.addView(wgBtn);
            trRow.addView(s.makeInlineLabel("随机偏移", 12));
            TextView roBtn = s.makeToggleBtn(s.dlgRandOffset, "开", "关");
            LinearLayout.LayoutParams roLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            roLp.leftMargin = s.dp(4);
            roBtn.setLayoutParams(roLp);
            roBtn.setOnClickListener(v -> {
                s.dlgRandOffset = !s.dlgRandOffset;
                roBtn.setText(s.dlgRandOffset ? "开" : "关");
            });
            trRow.addView(roBtn);
            gTrig.addView(trRow);

            // 多目标处理：识别到多个相同图片时怎么处理
            int mm = s.dlgMultiMode != null ? s.dlgMultiMode : 0;
            int mn = s.dlgMultiNth != null ? Math.max(1, s.dlgMultiNth) : 1;
            LinearLayout multiRow = s.makeConfigRow("多目标处理");
            TextView multiBtn = new TextView(s);
            multiBtn.setText(s.MULTI_MODES[mm] + (mm == 2 ? "（第 " + mn + " 个）"
                    : (mm == 4 && s.dlgMultiPick != null && !s.dlgMultiPick.trim().isEmpty()
                            ? "（" + s.dlgMultiPick.trim() + "）" : "")));
            multiBtn.setTextColor(0xDE000000);
            multiBtn.setTextSize(12);
            multiBtn.setGravity(Gravity.CENTER);
            multiBtn.setBackground(s.boxBg());
            multiBtn.setPadding(s.dp(14), s.dp(7), s.dp(14), s.dp(7));
            multiBtn.setOnClickListener(v -> s.showMultiTargetChooser());
            multiRow.addView(multiBtn);
            gTrig.addView(multiRow);
            if (mm == 2) {
                LinearLayout nthRow = s.makeConfigRow("目标序号 N（1 起）");
                s.cfgMultiNth = s.makeNumEdit(mn);
                nthRow.addView(s.wrapWeight(s.cfgMultiNth));
                gTrig.addView(nthRow);
            }
            if (mm == 4) {
                LinearLayout pickRow = s.makeConfigRow("点击序号（如 1,3,5）");
                s.cfgMultiPick = s.makeTextEdit(
                        s.dlgMultiPick != null ? s.dlgMultiPick : "");
                s.cfgMultiPick.setHint("如 1,3,5（按此顺序依次点击）");
                pickRow.addView(s.wrapWeight(s.cfgMultiPick));
                gTrig.addView(pickRow);
            }

            // 场景门控（长段说明收进 ⓘ）
            LinearLayout gpRow = s.makeConfigRow("限定界面(包名关键字)");
            s.cfgGatePkg = s.makeTextEdit(s.dlgGatePkg != null ? s.dlgGatePkg : "");
            s.cfgGatePkg.setHint("如 tencent.mobileqq（空=不限）");
            gpRow.addView(s.wrapWeight(s.cfgGatePkg));
            TextView gpPick = new TextView(s);
            gpPick.setText("选取");
            gpPick.setTextColor(0xFF3D6BFB);
            gpPick.setTextSize(12);
            gpPick.setGravity(Gravity.CENTER);
            gpPick.setBackground(s.boxBg());
            gpPick.setPadding(s.dp(14), s.dp(7), s.dp(14), s.dp(7));
            gpPick.setOnClickListener(v -> s.showAppPickerDialog(1));
            gpRow.addView(gpPick);
            gpRow.addView(s.makeHelpBtn(
                    "限定界面：运行时前台应用包名含此关键字才开始匹配，"
                            + "否则等待切屏——防止其它应用弹窗里的同款图标被误命中。\n\n"
                            + "点「选取」可直接从已安装应用中选，自动填入包名。"));
            gTrig.addView(gpRow);

            // 匹配成功后执行
            int na = s.dlgNodeAction != null ? s.dlgNodeAction : 0;
            LinearLayout actRow = s.makeConfigRow("匹配成功后执行");
            TextView actBtn = new TextView(s);
            actBtn.setText(Action.IMAGE_ACTIONS[na]);
            actBtn.setTextColor(0xDE000000);
            actBtn.setTextSize(12);
            actBtn.setGravity(Gravity.CENTER);
            actBtn.setBackground(s.boxBg());
            actBtn.setPadding(s.dp(14), s.dp(7), s.dp(14), s.dp(7));
            actBtn.setOnClickListener(v -> s.showImageActionChooser());
            actRow.addView(actBtn);
            gTrig.addView(actRow);
            if (na == 1) {
                LinearLayout varRow = s.makeConfigRow("坐标存入变量");
                s.cfgText2 = s.makeTextEdit(a.getText2());
                s.cfgText2.setHint("如 pos");
                varRow.addView(s.wrapWeight(s.cfgText2));
                gTrig.addView(varRow);
            }

            // 分组二：匹配参数（默认收起，调一次就不动）
            LinearLayout gAdv = s.nodeGroup("匹配参数",
                    (s.dlgMatchMode == 1 ? "分块投票" : s.dlgMatchMode == 2 ? "彩色"
                            : "普通") + " · 滤镜 · 区域",
                    s.imgGrpOpen, 1);

            // 匹配算法 + ⓘ 说明
            LinearLayout mmRow = s.makeConfigRow("匹配算法");
            TextView mmBtn = new TextView(s);
            mmBtn.setText(s.dlgMatchMode == 1 ? "分块投票(抗遮挡)"
                    : s.dlgMatchMode == 2 ? "彩色(抗撞色)" : "普通(默认)");
            mmBtn.setTextColor(0xDE000000);
            mmBtn.setTextSize(12);
            mmBtn.setGravity(Gravity.CENTER);
            mmBtn.setBackground(s.boxBg());
            mmBtn.setPadding(s.dp(14), s.dp(7), s.dp(14), s.dp(7));
            mmBtn.setOnClickListener(v -> {
                s.dlgMatchMode = (s.dlgMatchMode + 1) % 3;
                mmBtn.setText(s.dlgMatchMode == 1 ? "分块投票(抗遮挡)"
                        : s.dlgMatchMode == 2 ? "彩色(抗撞色)" : "普通(默认)");
            });
            mmRow.addView(mmBtn);
            mmRow.addView(s.makeHelpBtn(
                    "匹配算法说明：\n\n普通 = 整模板灰度比对（默认，最通用）。\n\n"
                            + "分块投票 = 模板分 16 块独立比对、多数命中即成功"
                            + "（抗遮挡/角标变化，阈值=块命中率）。\n\n"
                            + "彩色 = R/G/B 三通道综合比对（同形状不同色目标，"
                            + "抗撞色；此模式下滤镜不生效）。"));
            gAdv.addView(mmRow);

            // v2.24.64 多分辨率模板集
            LinearLayout tsRow = s.makeConfigRow("多分辨率模板");
            TextView tsBtn = s.makeToggleBtn(s.dlgTplScales, "开", "关");
            tsBtn.setOnClickListener(v -> {
                s.dlgTplScales = !s.dlgTplScales;
                tsBtn.setText(s.dlgTplScales ? "开" : "关");
            });
            tsRow.addView(tsBtn);
            tsRow.addView(s.makeHelpBtn(
                    "多分辨率模板集：开启后自动为每张模板生成 0.75x 与 1.5x "
                            + "两个缩放副本一起参与匹配，取最高分——换分辨率不同的"
                            + "设备跑同一脚本也能命中，不必重截模板。\n\n"
                            + "代价：匹配耗时约变 3 倍，且开了屏蔽涂抹时本功能自动"
                            + "不生效（蒙版坐标不随缩放）。目标尺寸固定的场景建议"
                            + "保持关闭。"));
            gAdv.addView(tsRow);

            // 匹配相似度 + 匹配超时（双列一行）
            LinearLayout stRow = new LinearLayout(s);
            stRow.setOrientation(LinearLayout.HORIZONTAL);
            stRow.setGravity(Gravity.CENTER_VERTICAL);
            stRow.setPadding(0, s.dp(8), 0, s.dp(8));
            stRow.addView(s.makeInlineLabel("相似度", 0));
            s.cfgSimilarity = s.makeNumEdit(a.getSimilarity() > 0 ? a.getSimilarity() : 80);
            stRow.addView(s.wrapWeight(s.cfgSimilarity));
            stRow.addView(s.makeInlineLabel("超时ms", 8));
            s.cfgDuration = s.makeNumEdit(a.getDuration() > 0 ? a.getDuration() : 5000);
            stRow.addView(s.wrapWeight(s.cfgDuration));
            gAdv.addView(stRow);

            // 预处理滤镜
            LinearLayout filterRow = s.makeConfigRow("预处理滤镜");
            TextView filterBtn = new TextView(s);
            filterBtn.setText(s.dlgFilterConfig().toString() + " ›");
            filterBtn.setTextColor(s.dlgFilterConfig().active() ? 0xFF3D6BFB : 0xDE000000);
            filterBtn.setTextSize(12);
            filterBtn.setGravity(Gravity.CENTER);
            filterBtn.setBackground(s.boxBg());
            filterBtn.setPadding(s.dp(14), s.dp(7), s.dp(14), s.dp(7));
            filterBtn.setOnClickListener(v -> s.showImageFilterChooser());
            filterRow.addView(filterBtn);
            gAdv.addView(filterRow);

            // 匹配区域
            String regionText = !s.dlgRegionFull && s.dlgRegion != null
                    ? s.dlgRegion[0] + "," + s.dlgRegion[1] + "-" + s.dlgRegion[2] + ","
                    + s.dlgRegion[3] : "全屏匹配";
            LinearLayout regionRow = s.makeConfigRow("匹配区域");
            TextView regionBtn = new TextView(s);
            regionBtn.setText(regionText);
            regionBtn.setTextColor(0xDE000000);
            regionBtn.setTextSize(12);
            regionBtn.setGravity(Gravity.CENTER);
            regionBtn.setBackground(s.boxBg());
            regionBtn.setPadding(s.dp(14), s.dp(7), s.dp(14), s.dp(7));
            regionBtn.setOnClickListener(v -> s.showImageRegionChooser());
            regionRow.addView(regionBtn);
            gAdv.addView(regionRow);

            // 测试匹配（固定在面板底部，调参时不用来回滚）
            TextView testBtn = new TextView(s);
            testBtn.setText("测试匹配（用当前屏试一次）");
            testBtn.setTextColor(0xFF1A73E8);
            testBtn.setTextSize(12);
            testBtn.setGravity(Gravity.CENTER);
            testBtn.setBackground(s.boxBg());
            testBtn.setPadding(s.dp(14), s.dp(8), s.dp(14), s.dp(8));
            testBtn.setOnClickListener(v -> {
                // 暂存优先，退到节点已保存路径（编辑已有节点且未重截时）
                String p = s.dlgTplPath != null && !s.dlgTplPath.trim().isEmpty()
                        ? s.dlgTplPath.trim()
                        : s.configAction.getText() == null
                                ? "" : s.configAction.getText().trim();
                if (p.isEmpty()) {
                    s.toast("请先截取模板");
                    return;
                }
                // 阈值要在对话框还在时读（摘窗后 cfgSimilarity 引用被清）
                int th0;
                try {
                    th0 = Integer.parseInt(s.cfgSimilarity.getText().toString().trim());
                } catch (Exception e) {
                    th0 = 80;
                }
                final int thVal = Math.max(0, Math.min(99, th0));
                if (!ScreenCapture.isReady()) {
                    // 未授权录屏：直接弹系统授权窗（与截取模板同一条链路），
                    // 授权成功后自动回来执行测试（testAfterAuth 标记续跑）
                    s.testAfterAuth = true;
                    s.pendingTestPath = p;
                    s.pendingTestTh = thVal;
                    s.removeNodeConfigOverlayOnly();
                    s.stashPanel();
                    try {
                        android.content.Intent it = new android.content.Intent(
                                s,
                                com.zdjl.auto.ui.PickImageProxyActivity.class);
                        it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                                | Intent.FLAG_ACTIVITY_NO_ANIMATION);
                        s.startActivity(it);
                    } catch (Exception ex) {
                        s.toast("无法打开录屏授权页面");
                        s.testAfterAuth = false;
                        s.unstashPanel();
                        if (s.panelRoot != null && s.configAction != null) {
                            s.buildNodeConfigDialog();
                        }
                    }
                    return;
                }
                // v2.3.2 自匹配防护：本应用 Activity 在前台时，截屏截到的
                // 是编辑器画面（无目标），测出来的分数毫无意义
                if (com.zdjl.auto.ZdjlApp.isAppForeground()) {
                    s.toast("当前是本应用界面，截屏只会截到编辑器画面。"
                            + "请回到桌面或目标界面后，从悬浮球重新打开配置再测试");
                    return;
                }
                s.startTestMatch(p, thVal, testBtn, true);
            });
            LinearLayout.LayoutParams testLp = new LinearLayout.LayoutParams(
                    0, s.dp(34), 1f);
            testLp.leftMargin = s.dp(4);
            testBtn.setLayoutParams(testLp);
            testBtn.setTextSize(11.5f);
            testBtn.setTypeface(null, android.graphics.Typeface.BOLD);
            testBtn.setHeight(s.dp(34));
            testBtn.setText("测试匹配");
            tplBtnRow.addView(testBtn);
            s.cfgParamBox.addView(s.makeHintText(
                    "若本配置框正好遮住目标位置，测试分数会偏低。"));
    }

    private void fillFindColor(Action a) {
            // 目标颜色块：显示当前色 + 色值，点击进取色器
            LinearLayout colorRow = s.makeConfigRow("目标颜色");
            TextView colorBtn = new TextView(s);
            int cur = ColorFindEngine.parseColor(s.dlgColor);
            colorBtn.setText(cur >= 0
                    ? ColorFindEngine.hex(cur) : "未设置 · 点击取色");
            colorBtn.setTextColor(cur >= 0 ? 0xDE000000 : 0x8A000000);
            colorBtn.setTextSize(12);
            colorBtn.setTypeface(null, android.graphics.Typeface.BOLD);
            colorBtn.setGravity(Gravity.CENTER);
            colorBtn.setBackground(s.boxBg());
            if (cur >= 0) {
                GradientDrawable bg = new GradientDrawable();
                bg.setCornerRadius(s.dp(8));
                bg.setColor(cur | 0xFF000000);
                bg.setStroke(s.dp(1), 0x33000000);
                colorBtn.setBackground(bg);
                // 深浅自适应文字色
                int lum = ((cur >> 16 & 0xFF) * 77
                        + ((cur >> 8) & 0xFF) * 150 + (cur & 0xFF) * 29) >> 8;
                colorBtn.setTextColor(lum > 140 ? 0xDE000000 : 0xFFFFFFFF);
            }
            colorBtn.setPadding(s.dp(14), s.dp(7), s.dp(14), s.dp(7));
            colorBtn.setOnClickListener(v -> s.runCaptureFlow(
                    () -> {
                        // 与截取模板一致：先摘掉配置对话框并预收起面板，
                        // 否则它们会浮在取色层上面（截屏也会截到它们）
                        s.removeNodeConfigOverlayOnly();
                        s.stashPanel();
                        s.startColorPick();
                    },
                    () -> {
                        // 录屏模式未授权：走授权中转，回来直接进取色器
                        s.colorPickPending = true;
                        s.removeNodeConfigOverlayOnly();
                        s.stashPanel();
                        try {
                            android.content.Intent it = new android.content.Intent(
                                    s,
                                    com.zdjl.auto.ui.PickImageProxyActivity.class);
                            it.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
                            s.startActivity(it);
                        } catch (Throwable t) {
                            s.colorPickPending = false;
                            s.unstashPanel();
                            s.buildNodeConfigDialog();
                            s.toast("无法打开授权页面");
                        }
                    }));
            colorRow.addView(colorBtn);
            s.cfgParamBox.addView(colorRow);

            // 颜色容差（复用 similarity，0-255）
            LinearLayout tolRow = s.makeConfigRow("颜色容差(0-255)");
            s.cfgSimilarity = s.makeNumEdit(a.getSimilarity() > 0
                    ? Math.min(255, a.getSimilarity()) : 30);
            tolRow.addView(s.wrapWeight(s.cfgSimilarity));
            s.cfgParamBox.addView(tolRow);

            // 匹配区域（复用图片识别的区域选择）
            String cRegionText = !s.dlgRegionFull && s.dlgRegion != null
                    ? s.dlgRegion[0] + "," + s.dlgRegion[1] + "-" + s.dlgRegion[2] + ","
                    + s.dlgRegion[3] : "全屏匹配";
            LinearLayout cRegionRow = s.makeConfigRow("识别区域");
            TextView cRegionBtn = new TextView(s);
            cRegionBtn.setText(cRegionText);
            cRegionBtn.setTextColor(0xDE000000);
            cRegionBtn.setTextSize(12);
            cRegionBtn.setGravity(Gravity.CENTER);
            cRegionBtn.setBackground(s.boxBg());
            cRegionBtn.setPadding(s.dp(14), s.dp(7), s.dp(14), s.dp(7));
            cRegionBtn.setOnClickListener(v -> s.showImageRegionChooser());
            cRegionRow.addView(cRegionBtn);
            s.cfgParamBox.addView(cRegionRow);

            // 匹配超时
            LinearLayout cTimeoutRow = s.makeConfigRow("匹配超时(ms)");
            s.cfgDuration = s.makeNumEdit(a.getDuration() > 0 ? a.getDuration() : 5000);
            cTimeoutRow.addView(s.wrapWeight(s.cfgDuration));
            s.cfgParamBox.addView(cTimeoutRow);

            // 匹配成功后执行（复用图片识别动作）
            int cNa = s.dlgNodeAction != null ? s.dlgNodeAction : 0;
            LinearLayout cActRow = s.makeConfigRow("识别成功后执行");
            TextView cActBtn = new TextView(s);
            cActBtn.setText(new String[]{"点击色块", "坐标给变量", "长按色块"}[cNa]);
            cActBtn.setTextColor(0xDE000000);
            cActBtn.setTextSize(12);
            cActBtn.setGravity(Gravity.CENTER);
            cActBtn.setBackground(s.boxBg());
            cActBtn.setPadding(s.dp(14), s.dp(7), s.dp(14), s.dp(7));
            cActBtn.setOnClickListener(v -> s.showImageActionChooser());
            cActRow.addView(cActBtn);
            s.cfgParamBox.addView(cActRow);
            if (cNa == 1) {
                LinearLayout cVarRow = s.makeConfigRow("坐标存入变量");
                s.cfgText2 = s.makeTextEdit(a.getText2());
                s.cfgText2.setHint("如 pos");
                cVarRow.addView(s.wrapWeight(s.cfgText2));
                s.cfgParamBox.addView(cVarRow);
            }

            // 多目标处理（复用图片识别菜单，策略 0-3）
            int cMm = s.dlgMultiMode != null ? s.dlgMultiMode : 0;
            int cMn = s.dlgMultiNth != null ? Math.max(1, s.dlgMultiNth) : 1;
            LinearLayout cMultiRow = s.makeConfigRow("多目标处理");
            TextView cMultiBtn = new TextView(s);
            cMultiBtn.setText(s.MULTI_MODES[cMm] + (cMm == 2 ? "（第 " + cMn + " 个）" : ""));
            cMultiBtn.setTextColor(0xDE000000);
            cMultiBtn.setTextSize(12);
            cMultiBtn.setGravity(Gravity.CENTER);
            cMultiBtn.setBackground(s.boxBg());
            cMultiBtn.setPadding(s.dp(14), s.dp(7), s.dp(14), s.dp(7));
            cMultiBtn.setOnClickListener(v -> s.showMultiTargetChooser());
            cMultiRow.addView(cMultiBtn);
            s.cfgParamBox.addView(cMultiRow);
            if (cMm == 2) {
                LinearLayout cNthRow = s.makeConfigRow("目标序号 N（1 起）");
                s.cfgMultiNth = s.makeNumEdit(cMn);
                cNthRow.addView(s.wrapWeight(s.cfgMultiNth));
                s.cfgParamBox.addView(cNthRow);
            }
            if (cMm == 4) {
                LinearLayout cPickRow = s.makeConfigRow("自选块序号（如 1,3,5）");
                s.cfgMultiPick = s.makeTextEdit(a.getPickList());
                s.cfgMultiPick.setHint("1,3,5");
                cPickRow.addView(s.wrapWeight(s.cfgMultiPick));
                s.cfgParamBox.addView(cPickRow);
            }

            // 色块面积范围（近似像素数，TouchTool 式面积过滤；空=不限）
            LinearLayout cAreaRow = s.makeConfigRow("色块面积范围(像素)");
            int lo0 = a.getFilterBandLo() > 0 ? a.getFilterBandLo() : 0;
            int hi0 = a.getFilterBandHi() > 0 ? a.getFilterBandHi() : 0;
            s.cfgFilterBandLo = s.makeNumEdit(lo0);
            s.cfgFilterBandLo.setHint("最小 0=不限");
            s.cfgFilterBandHi = s.makeNumEdit(hi0);
            s.cfgFilterBandHi.setHint("最大 0=不限");
            cAreaRow.addView(s.wrapWeight(s.cfgFilterBandLo));
            cAreaRow.addView(s.wrapWeight(s.cfgFilterBandHi));
            s.cfgParamBox.addView(cAreaRow);

            // 测试识别：按当前参数实际扫一次并标出命中块，不执行动作
            LinearLayout cTestRow = s.makeConfigRow("测试");
            TextView cTestBtn = new TextView(s);
            cTestBtn.setText("▶ 测试识别");
            cTestBtn.setTextColor(0xFFFFFFFF);
            cTestBtn.setTextSize(12);
            cTestBtn.setGravity(Gravity.CENTER);
            cTestBtn.setBackground(s.boxBg());
            cTestBtn.getBackground().setColorFilter(0xFF4C6EF5,
                    android.graphics.PorterDuff.Mode.SRC_IN);
            cTestBtn.setPadding(s.dp(14), s.dp(7), s.dp(14), s.dp(7));
            cTestBtn.setOnClickListener(v -> s.testColorFindNow());
            cTestRow.addView(cTestBtn);
            s.cfgParamBox.addView(cTestRow);

            s.cfgParamBox.addView(s.makeHintText(
                    "执行时每 300ms 截屏一次，在区域内找与目标颜色相近的像素点"
                            + "（三通道差值都不超过容差即命中）；「全部点击」按从上到下"
                            + "顺序最多点 50 处。取色请选目标主体的大面积纯色（避开边缘"
                            + "过渡像素），容差建议 20~50；容差越小要求颜色越精确，"
                            + "拾取色在下一帧可能因画面噪声找不到。「测试识别」立即按"
                            + "当前参数扫一次，屏幕标红框显示各命中块，不执行点击。"));
    }

    /** v2.37.30 遍历列表参数面板：来源 / 当前项 / 下标 / 上限。 */
    private void fillForEach(Action a) {
            LinearLayout srcRow = s.makeConfigRow("来源变量");
            s.cfgText = s.makeTextEdit(a.getText());
            s.cfgText.setHint("列表变量名或直接填 a,b,c；支持 JSON 数组");
            srcRow.addView(s.wrapWeight(s.cfgText));
            s.cfgParamBox.addView(srcRow);
            LinearLayout itemRow = s.makeConfigRow("当前项变量");
            s.cfgText2 = s.makeTextEdit(a.getText2());
            s.cfgText2.setHint("如 item；每轮写入当前项");
            itemRow.addView(s.wrapWeight(s.cfgText2));
            s.cfgParamBox.addView(itemRow);
            LinearLayout idxRow = s.makeConfigRow("下标变量(可选)");
            s.cfgText3 = s.makeTextEdit(a.getText3());
            s.cfgText3.setHint("如 i；写入 1、2、3…");
            idxRow.addView(s.wrapWeight(s.cfgText3));
            s.cfgParamBox.addView(idxRow);
            LinearLayout capRow = s.makeConfigRow("上限轮数(0=不限)");
            s.cfgDuration = s.makeNumEdit(a.getDuration() > 0
                    ? a.getDuration() : 0);
            capRow.addView(s.wrapWeight(s.cfgDuration));
            s.cfgParamBox.addView(capRow);
            s.cfgParamBox.addView(s.makeHintText(
                    "循环体为「遍历列表」与其后配对的「循环结束」之间的节点，"
                            + "逐项迭代：每轮把当前项写入「当前项变量」、"
                            + "序号写入「下标变量」，循环体内用 {{item}} 引用。"
                            + "支持嵌套；「跳出循环」同样适用于遍历。"));
    }

    private void fillLoopStart(Action a) {
            LinearLayout row = s.makeConfigRow("循环次数（0=无限）");
            s.cfgDuration = s.makeNumEdit(a.getDuration() > 0 ? a.getDuration() : 10);
            row.addView(s.wrapWeight(s.cfgDuration));
            s.cfgParamBox.addView(row);
            // v2.35.4 次数表达式 + 轮次索引变量
            LinearLayout lExprRow = s.makeConfigRow("次数变量/公式(可选)");
            s.cfgText = s.makeTextEdit(a.getText());
            s.cfgText.setHint("如 {{列表长度}}；留空用上方次数");
            lExprRow.addView(s.wrapWeight(s.cfgText));
            s.cfgParamBox.addView(lExprRow);
            LinearLayout lIdxRow = s.makeConfigRow("轮次索引变量(可选)");
            s.cfgText2 = s.makeTextEdit(a.getText2());
            s.cfgText2.setHint("如 i；每轮写入 1、2、3…");
            lIdxRow.addView(s.wrapWeight(s.cfgText2));
            s.cfgParamBox.addView(lIdxRow);
            s.cfgParamBox.addView(s.makeHintText(
                    "循环体为「循环开始」与其后配对的「循环结束」之间的节点，"
                            + "支持嵌套（内层先结束）。无限循环受脚本保护："
                            + "总步数超限会被强制停止。搭配「条件跳转+跳出循环」"
                            + "可实现「找到就退出」的轮询。\n"
                            + "次数变量/公式填 {{列表长度}} 等，优先于固定次数；"
                            + "轮次索引变量每轮自动写入 1、2、3…，循环体内用 {{i}} 引用。"));
    }

    private void fillWaitCond(Action a) {
            LinearLayout typeRow = s.makeConfigRow("检测类型");
            s.cfgOpSpinner = s.makeSpinner(Action.WAIT_COND_TYPES,
                    a.getOp() >= 0 && a.getOp() < Action.WAIT_COND_TYPES.length
                            ? a.getOp() : 0);
            typeRow.addView(s.wrapWeight(s.cfgOpSpinner));
            s.cfgParamBox.addView(typeRow);

            LinearLayout valRow = s.makeConfigRow("目标");
            s.cfgText = s.makeTextEdit(a.getText());
            s.cfgText.setHint(
                    "控件文本如「确定」/ 图片路径 / #RRGGBB；"
                    + "变量条件如「次数>=100」「状态==完成」「文本包含xx」"
                    + "（变量名直接写或 {{次数}}>=100 均可）；"
                    + "文件内容=文件路径");
            valRow.addView(s.wrapWeight(s.cfgText));
            s.cfgParamBox.addView(valRow);

            LinearLayout thrRow = s.makeConfigRow(
                    a.getOp() == 2 ? "颜色容差(0-255)" : "相似度(50-99)");
            s.cfgSimilarity = s.makeNumEdit(a.getSimilarity() > 0
                    ? Math.min(a.getOp() == 2 ? 255 : 99, a.getSimilarity())
                    : (a.getOp() == 2 ? 30 : 80));
            thrRow.addView(s.wrapWeight(s.cfgSimilarity));
            s.cfgParamBox.addView(thrRow);

            LinearLayout timeoutRow = s.makeConfigRow("超时(ms)");
            s.cfgDuration = s.makeNumEdit(a.getDuration() > 0 ? a.getDuration() : 5000);
            timeoutRow.addView(s.wrapWeight(s.cfgDuration));
            s.cfgParamBox.addView(timeoutRow);

            LinearLayout rRow = s.makeConfigRow("检测区域 x1,y1");
            s.cfgX1 = s.makeNumEdit(a.getX1());
            s.cfgY1 = s.makeNumEdit(a.getY1());
            rRow.addView(s.wrapWeight(s.cfgX1));
            rRow.addView(s.wrapWeight(s.cfgY1));
            s.cfgParamBox.addView(rRow);
            LinearLayout r2Row = s.makeConfigRow("检测区域 x2,y2（0,0=全屏）");
            s.cfgX2 = s.makeNumEdit(a.getX2());
            s.cfgY2 = s.makeNumEdit(a.getY2());
            r2Row.addView(s.wrapWeight(s.cfgX2));
            r2Row.addView(s.wrapWeight(s.cfgY2));
            s.cfgParamBox.addView(r2Row);

            s.cfgParamBox.addView(s.makeHintText(
                    "每 300ms 检测一次，目标出现立即继续下一节点；"
                            + "超时未出现也继续（不打断脚本，可用条件跳转判断）。"
                            + "比固定等待更快也更稳定——等待图片比「等待+图片识别」"
                            + "组合省一个节点。"));
            s.cfgParamBox.addView(s.makeHelpBtnRow());
    }

    private void fillFileExcel(Action a) {
            Action.ActionType ft = a.getType();
            String[] fmodes = null;
            String h1 = null, h2 = null, hk = null;
            boolean needIdx = false, needDur = false;
            switch (ft) {
                case FILE_MGR:
                    fmodes = Action.FILE_MGR_OPS;
                    h1 = "源路径（相对=应用目录）";
                    h2 = a.getOp() == 5 ? "结果变量（是/否）" : "目标路径";
                    break;
                case LIST_DIR:
                    fmodes = Action.LIST_DIR_OPS;
                    h1 = "目录路径"; h2 = "结果存入变量";
                    break;
                case FILE_LINES:
                    fmodes = Action.FILE_LINE_OPS;
                    h1 = "文件路径"; h2 = "结果存入变量";
                    needIdx = true;
                    break;
                case FILE_ZIP:
                    fmodes = Action.ZIP_OPS;
                    h1 = a.getOp() == 0 ? "源文件/目录" : "zip 文件路径";
                    h2 = a.getOp() == 0 ? "目标 zip 路径" : "解压到目录";
                    break;
                case ASK_CHOICE:
                    h1 = "标题"; h2 = "选项（逗号分隔）"; hk = "结果存入变量";
                    break;
                case ASK_INPUT:
                    h1 = "标题"; h2 = "结果存入变量"; hk = "默认值（可选）";
                    break;
                case VIBRATE:
                    fmodes = Action.VIBRATE_OPS;
                    h1 = "自定义：毫秒或节奏（如 100,50,100）";
                    break;
                case TTS_SPEAK:
                    fmodes = Action.TTS_OPS;
                    h1 = "播报内容（支持 {{变量}}）";
                    break;
                case NOTIFY_SEND:
                    fmodes = Action.NOTIFY_OPS;
                    // v2.35.13 按方式显隐：不相关的行直接隐藏
                    if (a.getOp() == 2 || a.getOp() == 3) {
                        h1 = null; h2 = null; hk = null;
                    } else if (a.getOp() == 5) {
                        h1 = "目标应用包名（如 com.tencent.mm）";
                        h2 = null; hk = null;
                    } else if (a.getOp() == 6) {
                        h1 = "开 或 关";
                        h2 = null; hk = null;
                    } else if (a.getOp() == 7) {
                        h1 = "条数（1~50，默认10）";
                        h2 = "结果存入变量（空=通知历史）";
                        hk = null;
                    } else if (a.getOp() == 8) {
                        h1 = "条数（0=全部，默认全部）";
                        h2 = "结果存入变量（空=当前通知）";
                        hk = null;
                    } else {
                        h1 = "内容（多行自动折叠为收件箱列表）";
                        h2 = "标题";
                        hk = "点击动作（包名/网址/脚本:名称，留空=仅关闭）";
                    }
                    break;
                case NET_DIAG:
                    fmodes = Action.NET_DIAG_OPS;
                    h1 = "目标（域名/IP 或 URL）";
                    h2 = "结果存入变量";
                    needDur = true;
                    break;
                case DOWNLOAD_FILE:
                    h1 = "下载地址 URL";
                    h2 = "保存路径（相对=应用目录）";
                    hk = "进度变量（可选，0%~完成）";
                    break;
                case EXCEL_OP:
                    // v2.35.14 按方式动态提示（不相关行隐藏）
                    fmodes = Action.EXCEL_OPS;
                    hk = null;
                    switch (a.getOp()) {
                        case 0: // 读单元格
                            h1 = "Excel 文件路径（.xlsx/.csv）";
                            h2 = "结果存入变量（空=单元格）";
                            hk = null;
                            break;
                        case 1: case 2: // 读一行/递进
                            h1 = "Excel 文件路径（.xlsx/.csv）";
                            h2 = "变量前缀（空=用列名/列N）";
                            if (a.getOp() == 1) {
                                hk = "行号";
                            }
                            break;
                        case 3: // 读全部
                            h1 = "Excel 文件路径（.xlsx/.csv）";
                            h2 = "列表变量名（空=表格）";
                            break;
                        case 4: // 查找
                            h1 = "Excel 文件路径（.xlsx/.csv）";
                            h2 = "行号结果变量（空=查找行）";
                            hk = "列号,要查找的值";
                            break;
                        case 5: // 写单元格
                            h1 = "Excel 文件路径（.xlsx/.csv）";
                            h2 = "写入的值";
                            hk = null;
                            break;
                        case 6: // 追加
                            h1 = "Excel 文件路径（.xlsx/.csv）";
                            h2 = "整行内容（多列用 | 分隔）";
                            break;
                        case 7: case 8: case 9: // 覆盖/插入/删除
                            h1 = "Excel 文件路径（.xlsx/.csv）";
                            h2 = a.getOp() == 9 ? "" : "整行内容（多列用 | 分隔）";
                            hk = "行号";
                            break;
                        case 10: // 列表写入
                            h1 = "Excel 文件路径（.xlsx/.csv）";
                            h2 = "列表变量名";
                            hk = "起始行（默认1）";
                            break;
                        // ---- v2.35.15 增强 ----
                        case 11: // 读取区域
                            h1 = "Excel 文件路径（.xlsx/.csv）";
                            h2 = "列表变量名（空=表格区域）";
                            hk = "起行:止行,起列:止列（止空=到末尾）";
                            break;
                        case 12: // 倒序递进
                            h1 = "Excel 文件路径（.xlsx/.csv）";
                            h2 = "变量前缀（空=列1/列2…）";
                            break;
                        case 13: // 多条件查找
                            h1 = "Excel 文件路径（.xlsx/.csv）";
                            h2 = "行号结果变量（空=查找行）";
                            hk = "列=值,列=值（全部满足）";
                            break;
                        case 14: // 模糊/正则查找
                            h1 = "Excel 文件路径（.xlsx/.csv）";
                            h2 = "行号结果变量（空=查找行）";
                            hk = "列号,要查找的值";
                            break;
                        case 15: // 读取到字典
                            h1 = "Excel 文件路径（.xlsx/.csv）";
                            h2 = "字典变量名（空=表字典）";
                            hk = "行号";
                            break;
                        case 16: // 查找替换
                            h1 = "Excel 文件路径（.xlsx/.csv）";
                            h2 = "替换次数变量（空=替换次数）";
                            hk = "旧值,新值[,仅限列号]";
                            break;
                        case 17: // 排序
                            h1 = "Excel 文件路径（.xlsx/.csv）";
                            hk = "列号,升 或 降";
                            break;
                        case 18: // 去重
                            h1 = "Excel 文件路径（.xlsx/.csv）";
                            h2 = "删除行数变量（空=删除行数）";
                            hk = "判重列号（空=整行）";
                            break;
                        case 19: // 追加去重
                            h1 = "Excel 文件路径（.xlsx/.csv）";
                            h2 = "整行内容（多列用 | 分隔）";
                            hk = "判重列号（空=整行）";
                            break;
                        case 20: // 行列数
                            h1 = "Excel 文件路径（.xlsx/.csv）";
                            h2 = "变量前缀（空=表格，得 表格_行数/_列数）";
                            break;
                        case 21: // 游标重置
                            h1 = "Excel 文件路径（.xlsx/.csv）";
                            break;
                        case 22: // 导出CSV
                            h1 = "源表格（.xlsx/.csv）";
                            h2 = "目标 csv 路径（空=同名.csv）";
                            break;
                        case 23: // 新建表格
                            h1 = "新文件路径（.xlsx/.csv）";
                            h2 = "表头模板（如 姓名,电话,邮箱）";
                            break;
                        default:
                            break;
                    }
                    break;
                default: break;
            }
            if (fmodes != null) {
                LinearLayout fmRow = s.makeConfigRow("方式");
                s.cfgOpSpinner = s.makeSpinner(fmodes,
                        a.getOp() >= 0 ? a.getOp() : 0);
                // v2.35.15 Excel：方式切换即时重建面板（参数行按新方式显隐）
                if (ft == Action.ActionType.EXCEL_OP) {
                    s.cfgOpSpinner.setOnItemSelectedListener(
                            new android.widget.AdapterView
                                    .OnItemSelectedListener() {
                                @Override public void onItemSelected(
                                        android.widget.AdapterView<?>
                                                parent, View view,
                                        int pos, long id) {
                                    Action ca = s.configAction;
                                    if (ca == null
                                            || ca.getOp() == pos) {
                                        return; // 初始回显不触发
                                    }
                                    s.snapshotCfgToAction();
                                    ca.setOp(pos);
                                    s.buildNodeConfigDialog();
                                }

                                @Override public void onNothingSelected(
                                        android.widget.AdapterView<?>
                                                parent) {
                                }
                            });
                }
                fmRow.addView(s.wrapWeight(s.cfgOpSpinner));
                s.cfgParamBox.addView(fmRow);
            }
            if (needIdx) {
                LinearLayout fiRow = s.makeConfigRow("行号");
                s.cfgNodeIndex = s.makeNumEdit(Math.max(1, a.getNodeIndex()));
                fiRow.addView(s.wrapWeight(s.cfgNodeIndex));
                s.cfgParamBox.addView(fiRow);
            }
            if (needDur) {
                LinearLayout fdRow = s.makeConfigRow("超时(ms)");
                s.cfgDuration = s.makeNumEdit(a.getDuration() > 0
                        ? a.getDuration() : 3000);
                fdRow.addView(s.wrapWeight(s.cfgDuration));
                s.cfgParamBox.addView(fdRow);
            }
            if (h1 != null) {
                LinearLayout f1Row = s.makeConfigRow(
                        ft == Action.ActionType.EXCEL_OP ? "文件"
                                : ft == Action.ActionType.NOTIFY_SEND
                                ? (a.getOp() == 5 ? "包名"
                                : a.getOp() == 6 ? "开关"
                                : a.getOp() == 7 || a.getOp() == 8
                                ? "条数" : "内容")
                                : ft == Action.ActionType.ASK_CHOICE
                                || ft == Action.ActionType.ASK_INPUT ? "标题"
                                : ft == Action.ActionType.TTS_SPEAK ? "内容"
                                : ft == Action.ActionType.DOWNLOAD_FILE ? "URL"
                                : ft == Action.ActionType.EXCEL_OP ? "文件"
                                : "参数1");
                s.cfgText = s.makeTextEdit(a.getText());
                s.cfgText.setHint(h1);
                f1Row.addView(s.wrapWeight(s.cfgText));
                // v2.35.14/15 Excel：选择文件 + 历史按钮（独立一行）
                if (ft == Action.ActionType.EXCEL_OP) {
                    s.excelPickBtn = new android.widget.Button(s);
                    android.widget.Button pickBtn = s.excelPickBtn;
                    pickBtn.setText("📁 选择文件");
                    pickBtn.setOnClickListener(v -> {
                        // 先把面板上已填的参数快照写回节点，选完重建面板
                        s.snapshotCfgToAction();
                        s.filePickTarget = null;
                        s.removeNodeConfigOverlayOnly();
                        s.pickerHidOverlay = true;
                        s.pickerHidBall = s.ball.ballShown;
                        if (s.pickerHidBall) {
                            s.hideBall();
                        }
                        // 主面板也一并暂收（拾取流程同款 stash 机制）
                        s.stashPanel();
                        android.content.Intent fi =
                                new android.content.Intent(s,
                                        com.zdjl.auto.ui.FilePickActivity
                                                .class);
                        fi.addFlags(android.content.Intent
                                .FLAG_ACTIVITY_NEW_TASK);
                        s.startActivity(fi);
                    });
                    // v2.35.15 历史按键：列出曾用过的文件，点选即填
                    s.excelHistBtn = new android.widget.Button(s);
                    android.widget.Button hisBtn = s.excelHistBtn;
                    hisBtn.setText("🕘 历史文件");
                    hisBtn.setOnClickListener(v -> {
                        android.widget.EditText target = s.cfgText;
                        java.util.List<String> hist = s.excelFileHistory();
                        if (hist.isEmpty()) {
                            s.toast("暂无历史文件");
                            return;
                        }
                        s.showOverlayDialog(
                                new android.app.AlertDialog.Builder(s)
                                .setTitle("曾用文件（新→旧）")
                                .setItems(hist.toArray(new String[0]),
                                        (dg, which) -> {
                                            if (target != null) {
                                                target.setText(
                                                        hist.get(which));
                                                s.recordExcelFile(
                                                        hist.get(which));
                                            }
                                        })
                                .setNegativeButton("关闭", null)
                                .create());
                    });
                }
                s.cfgParamBox.addView(f1Row);
                if (ft == Action.ActionType.EXCEL_OP
                        && s.excelPickBtn != null && s.excelHistBtn != null) {
                    android.widget.Button pickBtn = s.excelPickBtn;
                    android.widget.Button hisBtn = s.excelHistBtn;
                    // 按钮行：独立于文件输入框的下一行
                    LinearLayout btnRow = new LinearLayout(s);
                    btnRow.setOrientation(LinearLayout.HORIZONTAL);
                    LinearLayout.LayoutParams pbLp =
                            new LinearLayout.LayoutParams(
                                    0, s.dp(38), 1f);
                    pbLp.rightMargin = s.dp(5);
                    pickBtn.setLayoutParams(pbLp);
                    pickBtn.setTextSize(13);
                    pickBtn.setTypeface(null,
                            android.graphics.Typeface.BOLD);
                    pickBtn.setTextColor(0xFFFFFFFF);
                    pickBtn.setGravity(Gravity.CENTER);
                    pickBtn.setAllCaps(false);
                    GradientDrawable pbBg = new GradientDrawable();
                    pbBg.setCornerRadius(s.dp(19));
                    pbBg.setColor(0xFF3D6BFB);
                    pickBtn.setBackground(pbBg);
                    pickBtn.setPadding(0, 0, 0, 0);
                    LinearLayout.LayoutParams hbLp =
                            new LinearLayout.LayoutParams(
                                    0, s.dp(38), 1f);
                    hbLp.leftMargin = s.dp(5);
                    hisBtn.setLayoutParams(hbLp);
                    hisBtn.setTextSize(13);
                    hisBtn.setTypeface(null,
                            android.graphics.Typeface.BOLD);
                    hisBtn.setTextColor(0xFFFFFFFF);
                    hisBtn.setGravity(Gravity.CENTER);
                    hisBtn.setAllCaps(false);
                    GradientDrawable hbBg = new GradientDrawable();
                    hbBg.setCornerRadius(s.dp(19));
                    hbBg.setColor(0xFF4A5568);
                    hisBtn.setBackground(hbBg);
                    hisBtn.setPadding(0, 0, 0, 0);
                    btnRow.addView(pickBtn, pbLp);
                    btnRow.addView(hisBtn, hbLp);
                    LinearLayout.LayoutParams brLp =
                            new LinearLayout.LayoutParams(
                                    LinearLayout.LayoutParams.MATCH_PARENT,
                                    LinearLayout.LayoutParams.WRAP_CONTENT);
                    brLp.topMargin = s.dp(6);
                    s.cfgParamBox.addView(btnRow, brLp);
                }
            }
            if (h2 != null) {
                LinearLayout f2Row = s.makeConfigRow(
                        ft == Action.ActionType.EXCEL_OP
                                ? "值 / 变量"
                                : ft == Action.ActionType.NOTIFY_SEND
                                && a.getOp() == 7 ? "结果存入变量"
                                : ft == Action.ActionType.NOTIFY_SEND
                                ? "标题" : "参数2");
                s.cfgText2 = s.makeTextEdit(a.getText2());
                s.cfgText2.setHint(h2);
                f2Row.addView(s.wrapWeight(s.cfgText2));
                s.cfgParamBox.addView(f2Row);
            }
            if (hk != null) {
                // v2.35.15 Excel：键行标签按方式明确化
                String fkLabel = null;
                if (ft == Action.ActionType.NOTIFY_SEND) {
                    fkLabel = "点击动作";
                } else if (ft == Action.ActionType.EXCEL_OP) {
                    switch (a.getOp()) {
                        case 1: fkLabel = "行号"; break;
                        case 4: case 13: case 14:
                            fkLabel = "查找条件"; break;
                        case 10: fkLabel = "起始行"; break;
                        case 15: fkLabel = "行号"; break;
                        case 16: fkLabel = "查找替换"; break;
                        case 17: fkLabel = "排序（列号,升/降）"; break;
                        case 18: fkLabel = "判重列号（空=整行）"; break;
                        case 19: fkLabel = "判重列号（空=整行）"; break;
                        default: fkLabel = "参数"; break;
                    }
                } else {
                    fkLabel = "键 / 结果变量";
                }
                LinearLayout fkRow = s.makeConfigRow(fkLabel);
                s.cfgListKey = s.makeTextEdit(a.getPickList());
                s.cfgListKey.setHint(hk);
                fkRow.addView(s.wrapWeight(s.cfgListKey));
                s.cfgParamBox.addView(fkRow);
            }
            if (ft == Action.ActionType.NOTIFY_SEND
                    && (a.getOp() <= 1 || a.getOp() == 4)) {
                // 仅 发送/更新/定时提醒 需要这些行，其余方式隐藏
                LinearLayout npRow = s.makeConfigRow("重要性");
                s.cfgTargetSpinner = s.makeSpinner(Action.NOTIFY_PRI,
                        a.getTargetIndex() >= 0
                                && a.getTargetIndex()
                                < Action.NOTIFY_PRI.length
                                ? a.getTargetIndex() : 0);
                npRow.addView(s.wrapWeight(s.cfgTargetSpinner));
                s.cfgParamBox.addView(npRow);
                LinearLayout niRow = s.makeConfigRow("通知ID（0=随机）");
                s.cfgNodeIndex = s.makeNumEdit(Math.max(0, a.getNodeIndex()));
                niRow.addView(s.wrapWeight(s.cfgNodeIndex));
                s.cfgParamBox.addView(niRow);
                LinearLayout nbRow = s.makeConfigRow("通知按钮");
                s.cfgText3 = s.makeTextEdit(a.getText3());
                s.cfgText3.setHint("标签=值,标签=值（≤3个，点击写入变量「通知按钮」）");
                nbRow.addView(s.wrapWeight(s.cfgText3));
                s.cfgParamBox.addView(nbRow);
                if (a.getOp() == 4) {
                    LinearLayout ndRow = s.makeConfigRow("定时秒数");
                    // G7: 单位统一为秒，不再做 /1000 的毫秒换算
                    //（与引擎侧 sendNotify 的秒语义一致）
                    s.cfgDuration = s.makeNumEdit(a.getDuration() > 0
                            ? a.getDuration() : 60);
                    ndRow.addView(s.wrapWeight(s.cfgDuration));
                    s.cfgParamBox.addView(ndRow);
                }
            }
            if (ft == Action.ActionType.EXCEL_OP) {
                s.cfgExcelRow = null;
                s.cfgExcelCol = null;
                s.excelPickBtn = null;
                s.excelHistBtn = null;
                // v2.35.15 读取/写入单元格：行、列两个并排输入框
                if (a.getOp() == 0 || a.getOp() == 5) {
                    String oldRc = a.getPickList() == null
                            ? "" : a.getPickList().trim();
                    String[] pc = oldRc.split("[,，]");
                    LinearLayout rcRow = s.makeConfigRow("行 / 列");
                    s.cfgExcelRow = s.makeTextEdit(pc.length > 0
                            ? pc[0] : "");
                    s.cfgExcelRow.setHint("行号");
                    rcRow.addView(s.wrapWeight(s.cfgExcelRow));
                    s.cfgExcelCol = s.makeTextEdit(pc.length > 1
                            ? pc[1] : "");
                    s.cfgExcelCol.setHint("列号");
                    rcRow.addView(s.wrapWeight(s.cfgExcelCol));
                    s.cfgParamBox.addView(rcRow);
                }
                // v2.35.14/15 按方式附加开关行
                if (a.getOp() == 1 || a.getOp() == 2
                        || a.getOp() == 12 || a.getOp() == 15) {
                    LinearLayout ehRow = s.makeConfigRow("第一行是表头");
                    s.cfgTargetSpinner = s.makeSpinner(
                            new String[]{"关闭", "开启"},
                            a.getTargetIndex() >= 1 ? 1 : 0);
                    ehRow.addView(s.wrapWeight(s.cfgTargetSpinner));
                    s.cfgParamBox.addView(ehRow);
                } else if (a.getOp() == 14) {
                    LinearLayout emRow = s.makeConfigRow("匹配模式");
                    s.cfgTargetSpinner = s.makeSpinner(
                            new String[]{"精确", "包含", "正则"},
                            a.getTargetIndex() >= 0
                                    && a.getTargetIndex() <= 2
                                    ? a.getTargetIndex() : 0);
                    emRow.addView(s.wrapWeight(s.cfgTargetSpinner));
                    s.cfgParamBox.addView(emRow);
                }
                // 工作表选择：名称或序号（csv 忽略）
                LinearLayout esRow = s.makeConfigRow(
                        "工作表（名称或序号，空=第1个）");
                s.cfgText3 = s.makeTextEdit(a.getText3());
                s.cfgText3.setHint("如 Sheet2 或 2");
                esRow.addView(s.wrapWeight(s.cfgText3));
                s.cfgParamBox.addView(esRow);
            }
            s.cfgParamBox.addView(s.makeHintText(
                    "相对路径基于应用目录 Android/data/com.zdjl.auto/files/。\n"
                    + "选择/输入弹窗会暂停脚本等待用户操作，取消存空。\n"
                    + "网络诊断 Ping 用系统 ping，HTTP 探测返回状态码和耗时；"
                    + "配合变量条件可做断网重连。\n"
                    + "· 发通知：多行内容收件箱折叠；重要性=重要可横幅弹出；"
                    + "更新/移除需固定通知ID；定时提醒按秒数；\n"
                    + "· 监听其他通知：开→收到的通知写变量 通知_来源/标题/内容；"
                    + "通知历史→取最近N条存变量；\n"
                    + "· 点击动作支持「脚本:名称」点通知直接跑脚本；\n"
                    + "· 验证码模板=监听通知→正则提取→发通知(重要)。"));
    }

    private void fillSysMode(Action a) {
            Action.ActionType st = a.getType();
            String[] modes = null;
            String argHint = null;
            switch (st) {
                case SCREEN_BRIGHT:
                    modes = Action.SYS_MODE_BRIGHT;
                    argHint = "亮度值 0~255（自动亮度时忽略）";
                    break;
                case SCREEN_POWER: modes = Action.SYS_MODE_POWER; break;
                case AUTO_ROTATE: case FLASHLIGHT: case WIFI_SWITCH:
                case DATA_SWITCH: case AIRPLANE_MODE:
                    modes = Action.SYS_MODE_ONOFF;
                    break;
                case MEDIA_CTRL: modes = Action.SYS_MODE_MEDIA; break;
                case DND_MODE: modes = Action.SYS_MODE_DND; break;
                case RINGER_MODE: modes = Action.SYS_MODE_RINGER; break;
                case SYS_KEY: modes = Action.SYS_MODE_KEY; break;
                case REBOOT_DEVICE: modes = Action.SYS_MODE_REBOOT; break;
                case APP_INSTALL:
                    modes = Action.SYS_MODE_INSTALL;
                    argHint = a.getOp() == 1 ? "应用包名" : "APK 文件路径";
                    break;
                case CLEAR_APP_DATA: argHint = "应用包名"; break;
                case FORCE_STOP: argHint = "应用包名"; break;
                case BATTERY_INFO:
                    argHint = "变量前缀（默认 电池）";
                    break;
                case APP_LIST:
                    modes = Action.SYS_MODE_APPLIST;
                    break;
                default: break;
            }
            if (modes != null) {
                LinearLayout smRow = s.makeConfigRow("方式");
                s.cfgOpSpinner = s.makeSpinner(modes,
                        a.getOp() >= 0 ? a.getOp() : 0);
                smRow.addView(s.wrapWeight(s.cfgOpSpinner));
                s.cfgParamBox.addView(smRow);
                if (st == Action.ActionType.APP_INSTALL) {
                    // 安装/卸载切换时参数提示不同，选择即更新
                    s.cfgOpSpinner.setOnItemSelectedListener(
                            new android.widget.AdapterView.OnItemSelectedListener() {
                                @Override public void onItemSelected(
                                        android.widget.AdapterView<?> p,
                                        View v, int pos, long id) {
                                    // 提示文案在保存时按 op 解释，无需动态改
                                }
                                @Override public void onNothingSelected(
                                        android.widget.AdapterView<?> p) { }
                            });
                }
            }
            if (argHint != null) {
                LinearLayout saRow = s.makeConfigRow("参数");
                s.cfgText = s.makeTextEdit(a.getText());
                s.cfgText.setHint(argHint);
                saRow.addView(s.wrapWeight(s.cfgText));
                s.cfgParamBox.addView(saRow);
            }
            if (st == Action.ActionType.APP_LIST) {
                LinearLayout svRow = s.makeConfigRow("结果存入变量");
                s.cfgText2 = s.makeTextEdit(a.getText2());
                s.cfgText2.setHint("如 appList（名称:包名 逗号分隔）");
                svRow.addView(s.wrapWeight(s.cfgText2));
                s.cfgParamBox.addView(svRow);
            }
            s.cfgParamBox.addView(s.makeHintText(
                    "免 root：手电筒、铃声模式、电量信息、应用列表。\n"
                    + "🌙 其余需要 Shizuku 运行并授权（我的页可连接），"
                    + "或设备已 root；失败会提示。\n"
                    + "电量信息写入 4 个变量：前缀_电量、前缀_充电中、"
                    + "前缀_温度、前缀_亮屏，配合变量条件做低电量暂停等流程。\n"
                    + "重启设备请谨慎：脚本会随设备重启中断。"));
    }

    private void fillLaunchClose(Action a) {
            boolean legacyClose = a.getType() == Action.ActionType.CLOSE_APP;
            // v2.25.8 合并节点：动作两按钮（启动/关闭，写 op）
            LinearLayout actRow = s.makeConfigRow("动作");
            LinearLayout actBtns = new LinearLayout(s);
            actBtns.setOrientation(LinearLayout.HORIZONTAL);
            final TextView[] actB = new TextView[2];
            final String[] actNames = {"启动", "关闭"};
            s.dlgLaunchAction = legacyClose ? 1
                    : (a.getOp() == 1 ? 1 : 0);
            for (int ai = 0; ai < 2; ai++) {
                final int idx = ai;
                TextView b = new TextView(s);
                b.setText(actNames[ai]);
                b.setTextSize(12);
                b.setGravity(Gravity.CENTER);
                b.setPadding(s.dp(4), s.dp(8), s.dp(4), s.dp(8));
                b.setOnClickListener(v -> {
                    s.dlgLaunchAction = idx;
                    s.applyTwoButtons(actB, idx);
                });
                actB[ai] = b;
                LinearLayout.LayoutParams ablp = new LinearLayout.LayoutParams(
                        0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                        1f);
                ablp.setMargins(s.dp(ai == 0 ? 0 : 4), 0, 0, 0);
                actBtns.addView(b, ablp);
            }
            s.applyTwoButtons(actB, s.dlgLaunchAction);
            actRow.addView(s.wrapWeight(actBtns));
            s.cfgParamBox.addView(actRow);
            // 执行通道：常规 / Shizuku（写 targetIndex；Shizuku 后台可用）
            LinearLayout lmRow = s.makeConfigRow("执行通道");
                LinearLayout lmBtns = new LinearLayout(s);
                lmBtns.setOrientation(LinearLayout.HORIZONTAL);
                final TextView[] lmB = new TextView[2];
                final String[] lmNames = {"常规", "Shizuku"};
            s.dlgLaunchMode = a.getTargetIndex() == 1 ? 1 : 0;
            for (int li = 0; li < 2; li++) {
                final int idx = li;
                TextView b = new TextView(s);
                b.setText(lmNames[li]);
                b.setTextSize(12);
                b.setGravity(Gravity.CENTER);
                b.setPadding(s.dp(4), s.dp(8), s.dp(4), s.dp(8));
                b.setOnClickListener(v -> {
                    s.dlgLaunchMode = idx;
                    s.applyTwoButtons(lmB, idx);
                });
                lmB[li] = b;
                LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                        0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                        1f);
                blp.setMargins(s.dp(li == 0 ? 0 : 4), 0, 0, 0);
                lmBtns.addView(b, blp);
            }
            s.applyTwoButtons(lmB, s.dlgLaunchMode);
            lmRow.addView(s.wrapWeight(lmBtns));
            s.cfgParamBox.addView(lmRow);
            LinearLayout pkgRow = s.makeConfigRow("应用包名");
            s.cfgText = s.makeTextEdit(a.getText());
            s.cfgText.setHint(s.dlgLaunchAction == 1
                    ? "如 com.tencent.mm；留空则关闭当前前台应用"
                    : "如 com.tencent.mm");
            pkgRow.addView(s.wrapWeight(s.cfgText));
            s.cfgParamBox.addView(pkgRow);

            // 弹窗内搜索选择应用，选完回填包名（不销毁配置对话框）
            TextView pickApp = new TextView(s);
            pickApp.setText("📱 选择应用");
            pickApp.setTextColor(0xFF3D6BFB);
            pickApp.setTextSize(12.5f);
            pickApp.setTypeface(null, android.graphics.Typeface.BOLD);
            pickApp.setGravity(Gravity.CENTER);
            pickApp.setHeight(s.dp(34));
            pickApp.setBackground(s.boxBg());
            LinearLayout.LayoutParams pickAppLp = new LinearLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, s.dp(34));
            pickAppLp.topMargin = s.dp(8);
            pickApp.setLayoutParams(pickAppLp);
            pickApp.setOnClickListener(v -> s.showAppPickerDialog());
            s.cfgParamBox.addView(pickApp);
    }

    private void fillIf(Action a) {
            // 左值（被比较的值，支持 {{变量}} 与系统变量）
            LinearLayout lhsRow = s.makeConfigRow("左值（被比较，支持 {{变量}}）");
            s.cfgText = s.makeTextEdit(a.getText());
            s.cfgText.setHint("如 {{当前应用}} 或字面量");
            lhsRow.addView(s.wrapWeight(s.cfgText));
            s.cfgParamBox.addView(lhsRow);

            // 比较方式下拉
            LinearLayout opRow = s.makeConfigRow("比较方式");
            s.cfgOpSpinner = s.makeSpinner(Action.IF_OPERATORS, a.getOp());
            opRow.addView(s.wrapWeight(s.cfgOpSpinner));
            s.cfgParamBox.addView(opRow);

            // 右值（比较对象，支持 {{变量}}；为空/不为空比较时忽略）
            LinearLayout rhsRow = s.makeConfigRow("右值（比较对象，支持 {{变量}}）");
            s.cfgText2 = s.makeTextEdit(a.getText2());
            s.cfgText2.setHint("为空/不为空比较时忽略");
            rhsRow.addView(s.wrapWeight(s.cfgText2));
            s.cfgParamBox.addView(rhsRow);

            // 跳转目标下拉：列出脚本全部节点（1-based 序号 + 摘要）
            LinearLayout jumpRow = s.makeConfigRow("条件成立时跳转到");
            s.cfgTargetSpinner = s.makeTargetSpinner(a.getTargetIndex());
            jumpRow.addView(s.wrapWeight(s.cfgTargetSpinner));
            s.cfgParamBox.addView(jumpRow);

            s.cfgParamBox.addView(s.makeHintText(
                    "条件成立则跳转到指定步骤，否则继续顺序执行下一步。"));
    }

    private void fillJump(Action a) {
            LinearLayout jumpRow = s.makeConfigRow("跳转到");
            s.cfgTargetSpinner = s.makeTargetSpinner(a.getTargetIndex());
            jumpRow.addView(s.wrapWeight(s.cfgTargetSpinner));
            s.cfgParamBox.addView(jumpRow);
            s.cfgParamBox.addView(s.makeHintText(
                    "运行到此动作（含监听触发）时，直接跳转到指定步骤继续。"));
    }

    private void fillRandomClick(Action a) {
            LinearLayout rRow = s.makeConfigRow("随机区域 x1,y1");
            s.cfgX1 = s.makeNumEdit(a.getX1());
            s.cfgY1 = s.makeNumEdit(a.getY1());
            rRow.addView(s.wrapWeight(s.cfgX1));
            rRow.addView(s.wrapWeight(s.cfgY1));
            s.cfgParamBox.addView(rRow);
            LinearLayout r2Row = s.makeConfigRow("随机区域 x2,y2");
            s.cfgX2 = s.makeNumEdit(a.getX2());
            s.cfgY2 = s.makeNumEdit(a.getY2());
            r2Row.addView(s.wrapWeight(s.cfgX2));
            r2Row.addView(s.wrapWeight(s.cfgY2));
            s.cfgParamBox.addView(r2Row);

            LinearLayout holdRow = s.makeConfigRow("按住时长(ms，0=单击)");
            s.cfgDuration = s.makeNumEdit(a.getDuration());
            holdRow.addView(s.wrapWeight(s.cfgDuration));
            s.cfgParamBox.addView(holdRow);

            s.cfgParamBox.addView(s.makeHintText(
                    "在区域内随机取一点点击，每次执行位置都不同——"
                            + "游戏挂机防检测常用（区域中心附近随机比全区域随机更自然）。"));
    }

    private void fillRandomWait(Action a) {
            LinearLayout minRow = s.makeConfigRow("最小等待(ms)");
            s.cfgX1 = s.makeNumEdit(Math.max(0, a.getX1()));
            minRow.addView(s.wrapWeight(s.cfgX1));
            s.cfgParamBox.addView(minRow);

            LinearLayout maxRow = s.makeConfigRow("最大等待(ms)");
            s.cfgDuration = s.makeNumEdit(a.getDuration() > 0 ? a.getDuration() : 1000);
            maxRow.addView(s.wrapWeight(s.cfgDuration));
            s.cfgParamBox.addView(maxRow);

            s.cfgParamBox.addView(s.makeHintText(
                    "随机延迟[min, max]毫秒。固定间隔的脚本容易被识别为机器操作，"
                            + "加随机抖动更接近真人。"));
    }

    private void fillToast(Action a) {
            LinearLayout row = s.makeConfigRow("提示内容");
            s.cfgText = s.makeTextEdit(a.getText());
            s.cfgText.setHint("如 当前进度 {{计数}}（支持 {{变量}}）");
            row.addView(s.wrapWeight(s.cfgText));
            s.cfgParamBox.addView(row);

            LinearLayout posRow = s.makeConfigRow("显示位置");
            s.cfgOpSpinner = s.makeSpinner(Action.TOAST_POSITIONS,
                    a.getOp() >= 0 && a.getOp() < Action.TOAST_POSITIONS.length
                            ? a.getOp() : 0);
            posRow.addView(s.wrapWeight(s.cfgOpSpinner));
            s.cfgParamBox.addView(posRow);

            LinearLayout durRow = s.makeConfigRow("显示时长(ms)");
            s.cfgDuration = s.makeNumEdit(a.getDuration() > 0 ? a.getDuration() : 2200);
            durRow.addView(s.wrapWeight(s.cfgDuration));
            s.cfgParamBox.addView(durRow);
    }

    private void fillNotifyRead(Action a) {
            LinearLayout kwRow = s.makeConfigRow("关键字过滤（空=最新一条）");
            s.cfgText = s.makeTextEdit(a.getText());
            kwRow.addView(s.wrapWeight(s.cfgText));
            s.cfgParamBox.addView(kwRow);

            LinearLayout varRow = s.makeConfigRow("存入变量");
            s.cfgText2 = s.makeTextEdit(a.getText2());
            varRow.addView(s.wrapWeight(s.cfgText2));
            s.cfgParamBox.addView(varRow);

            s.cfgParamBox.addView(s.makeHintText(
                    "读取执行期间收到的通知文字（本应用通知不计）。"
                            + "可配合条件等待/循环轮询。注意：部分 ROM 会静默限制"
                            + "通知事件，可用「提示」节点先验证能否读到。"));
    }

    private void fillScreenshotSave(Action a) {
            LinearLayout row = s.makeConfigRow("文件名（空=按时间命名）");
            s.cfgText = s.makeTextEdit(a.getText());
            s.cfgText.setHint("如 level1（自动加 .png）");
            row.addView(s.wrapWeight(s.cfgText));
            s.cfgParamBox.addView(row);
            s.cfgParamBox.addView(s.makeHintText(
                    "保存到应用目录 Android/data/com.zdjl.auto/files/"
                            + "zdjl_screens/，文件管理器可见。执行时使用当前"
                            + "取图模式截屏。"));
    }

    private void fillGesturePath(Action a) {
            LinearLayout row = s.makeConfigRow("轨迹点 x1,y1;x2,y2;…");
            s.cfgText = s.makeTextEdit(a.getText());
            s.cfgText.setHint("如 540,1500;540,1200;540,900（至少 2 点）");
            row.addView(s.wrapWeight(s.cfgText));
            s.cfgParamBox.addView(row);

            LinearLayout durRow = s.makeConfigRow("总时长(ms)");
            s.cfgDuration = s.makeNumEdit(a.getDuration() > 0 ? a.getDuration() : 500);
            durRow.addView(s.wrapWeight(s.cfgDuration));
            s.cfgParamBox.addView(durRow);

            s.cfgParamBox.addView(s.makeHintText(
                    "按顺序连线为一条折线手势：长拖拽、画圆（多给几个点）、"
                            + "游戏摇杆、滑块验证都能做。坐标支持 {{变量}} 插值。"));
    }

    private void fillSysInfo(Action a) {
            LinearLayout r1 = s.makeConfigRow("结果变量名");
            s.cfgText = s.makeTextEdit(a.getText());
            s.cfgText.setHint("如 battery");
            r1.addView(s.wrapWeight(s.cfgText));
            s.cfgParamBox.addView(r1);
            LinearLayout r2 = s.makeConfigRow("信息类型");
            s.cfgText2 = s.makeTextEdit(a.getText2());
            s.cfgText2.setHint("电量 / 电池温度 / 分辨率 / 包名 / 前台应用 / 音量 / WiFi / IP");
            r2.addView(s.wrapWeight(s.cfgText2));
            s.cfgParamBox.addView(r2);
            s.cfgParamBox.addView(s.makeHintText(
                    "电量=0-100；电池温度=℃；分辨率=宽x高；包名/前台应用=当前前台（需无障碍）；音量=媒体音量级数；WiFi=当前 SSID（需定位权限）；IP=第一个 IPv4。"));
    }

    private void fillTimeVar(Action a) {
            LinearLayout r1 = s.makeConfigRow("结果变量名");
            s.cfgText = s.makeTextEdit(a.getText());
            s.cfgText.setHint("如 now");
            r1.addView(s.wrapWeight(s.cfgText));
            s.cfgParamBox.addView(r1);
            LinearLayout r2 = s.makeConfigRow("格式");
            s.cfgText2 = s.makeTextEdit(a.getText2());
            s.cfgText2.setHint("timestamp / week / 或 yyyy-MM-dd HH:mm:ss");
            r2.addView(s.wrapWeight(s.cfgText2));
            s.cfgParamBox.addView(r2);
            s.cfgParamBox.addView(s.makeHintText(
                    "timestamp=毫秒时间戳；week=星期几（中文）；留空=yyyy-MM-dd HH:mm:ss；其他按 Java 日期格式解析。"));
    }

    private void fillRandomVar(Action a) {
            LinearLayout r0 = s.makeConfigRow("随机方式");
            s.cfgOpSpinner = s.makeSpinner(Action.RANDOM_MODES,
                    a.getOp() >= 0 && a.getOp() < Action.RANDOM_MODES.length
                            ? a.getOp() : 0);
            r0.addView(s.wrapWeight(s.cfgOpSpinner));
            s.cfgParamBox.addView(r0);
            LinearLayout r1 = s.makeConfigRow("结果变量名");
            s.cfgText = s.makeTextEdit(a.getText());
            r1.addView(s.wrapWeight(s.cfgText));
            s.cfgParamBox.addView(r1);
            LinearLayout r2 = s.makeConfigRow("最小值 / 长度");
            s.cfgX1 = s.makeNumEdit(a.getX1());
            r2.addView(s.wrapWeight(s.cfgX1));
            s.cfgParamBox.addView(r2);
            LinearLayout r3 = s.makeConfigRow("最大值（数字区间用）");
            s.cfgDuration = s.makeNumEdit(a.getDuration());
            r3.addView(s.wrapWeight(s.cfgDuration));
            s.cfgParamBox.addView(r3);
            LinearLayout r4 = s.makeConfigRow("列表来源（列表随机用）");
            s.cfgText2 = s.makeTextEdit(a.getText2());
            s.cfgText2.setHint("{{list}} 或字面量");
            r4.addView(s.wrapWeight(s.cfgText2));
            s.cfgParamBox.addView(r4);
            LinearLayout r5 = s.makeConfigRow("分隔符（列表随机用）");
            s.cfgText3 = s.makeTextEdit(a.getText3());
            s.cfgText3.setHint("默认英文逗号 ,");
            r5.addView(s.wrapWeight(s.cfgText3));
            s.cfgParamBox.addView(r5);
    }

    private void fillJsonGet(Action a) {
            LinearLayout r1 = s.makeConfigRow("结果变量名");
            s.cfgText = s.makeTextEdit(a.getText());
            r1.addView(s.wrapWeight(s.cfgText));
            s.cfgParamBox.addView(r1);
            LinearLayout r2 = s.makeConfigRow("JSON 文本");
            s.cfgText2 = s.makeTextEdit(a.getText2());
            s.cfgText2.setHint("支持 {{变量}}（如 HTTP 结果变量）");
            r2.addView(s.wrapWeight(s.cfgText2));
            s.cfgParamBox.addView(r2);
            LinearLayout r3 = s.makeConfigRow("取值路径");
            s.cfgText3 = s.makeTextEdit(a.getText3());
            s.cfgText3.setHint("如 data.list[0].name；根为数组用 [0].x");
            r3.addView(s.wrapWeight(s.cfgText3));
            s.cfgParamBox.addView(r3);
    }

    private void fillRegexGet(Action a) {
            LinearLayout r1 = s.makeConfigRow("源文本");
            s.cfgText = s.makeTextEdit(a.getText());
            s.cfgText.setHint("支持 {{变量}}");
            r1.addView(s.wrapWeight(s.cfgText));
            s.cfgParamBox.addView(r1);
            LinearLayout r2 = s.makeConfigRow("正则表达式");
            s.cfgText2 = s.makeTextEdit(a.getText2());
            s.cfgText2.setHint("如 订单号：(\\d+)");
            r2.addView(s.wrapWeight(s.cfgText2));
            s.cfgParamBox.addView(r2);
            LinearLayout r3 = s.makeConfigRow("结果变量名");
            s.cfgText3 = s.makeTextEdit(a.getText3());
            s.cfgText3.setHint("逗号分隔对应捕获组；无组=整匹配存第一个");
            r3.addView(s.wrapWeight(s.cfgText3));
            s.cfgParamBox.addView(r3);
    }

    private void fillStrOp(Action a) {
            LinearLayout r0 = s.makeConfigRow("处理方式");
            s.cfgOpSpinner = s.makeSpinner(Action.STR_OPS,
                    a.getOp() >= 0 && a.getOp() < Action.STR_OPS.length
                            ? a.getOp() : 0);
            r0.addView(s.wrapWeight(s.cfgOpSpinner));
            s.cfgParamBox.addView(r0);
            LinearLayout r1 = s.makeConfigRow("变量名（结果回写）");
            s.cfgText = s.makeTextEdit(a.getText());
            r1.addView(s.wrapWeight(s.cfgText));
            s.cfgParamBox.addView(r1);
            LinearLayout r2 = s.makeConfigRow("来源文本");
            s.cfgText2 = s.makeTextEdit(a.getText2());
            s.cfgText2.setHint("留空=用变量当前值；支持 {{变量}}");
            r2.addView(s.wrapWeight(s.cfgText2));
            s.cfgParamBox.addView(r2);
            LinearLayout r3 = s.makeConfigRow("附加参数");
            s.cfgText3 = s.makeTextEdit(a.getText3());
            s.cfgText3.setHint("替换填 旧=新；取段填分隔符；其余留空");
            r3.addView(s.wrapWeight(s.cfgText3));
            s.cfgParamBox.addView(r3);
    }

    private void fillVarSnapshot(Action a) {
            LinearLayout r0 = s.makeConfigRow("方向");
            s.cfgOpSpinner = s.makeSpinner(Action.SNAPSHOT_MODES,
                    a.getOp() >= 0 && a.getOp() < Action.SNAPSHOT_MODES.length
                            ? a.getOp() : 0);
            r0.addView(s.wrapWeight(s.cfgOpSpinner));
            s.cfgParamBox.addView(r0);
            LinearLayout r1 = s.makeConfigRow("文件路径");
            s.cfgText = s.makeTextEdit(a.getText());
            s.cfgText.setHint("留空=应用目录 vars_snapshot.json");
            r1.addView(s.wrapWeight(s.cfgText));
            s.cfgParamBox.addView(r1);
            // v2.35.0 部分导出名单 / 定时间隔
            LinearLayout r2 = s.makeConfigRow("名单 / 定时间隔(秒)");
            s.cfgText3 = s.makeTextEdit(a.getText3());
            s.cfgText3.setHint("导出部分=变量名逗号分隔，如 a,b,c");
            r2.addView(s.wrapWeight(s.cfgText3));
            s.cfgDuration = s.makeNumEdit(a.getDuration() > 0
                    ? a.getDuration() : 60);
            r2.addView(s.wrapWeight(s.cfgDuration));
            s.cfgParamBox.addView(r2);
            s.cfgParamBox.addView(s.makeHintText(
                    "导出=全部变量写 JSON；从文件恢复=逐个写回；导出部分=只写名单内变量；"
                    + "剪贴板导入恢复=读取剪贴板 JSON 写回；定时快照=运行期间每隔 N 秒自动导出，脚本停止自动结束。"));
            s.cfgParamBox.addView(s.makeHelpBtnRow());
    }

    private void fillShellCmd(Action a) {
            final TextView[] szRef = new TextView[1];
            // v2.25.5 执行方式改为单行三按钮（替代下拉）
            LinearLayout sh0 = s.makeConfigRow("执行方式");
            LinearLayout modeRow = new LinearLayout(s);
            modeRow.setOrientation(LinearLayout.HORIZONTAL);
            final TextView[] modeBtns = new TextView[3];
            final String[] modeShort = {"普通sh", "Shizuku", "su"};
            s.dlgShellMode = a.getOp() >= 0 && a.getOp() <= 2 ? a.getOp() : 0;
            for (int mi = 0; mi < 3; mi++) {
                final int idx = mi;
                TextView b = new TextView(s);
                b.setText(modeShort[mi]);
                b.setTextSize(12);
                b.setGravity(Gravity.CENTER);
                b.setPadding(s.dp(4), s.dp(8), s.dp(4), s.dp(8));
                b.setOnClickListener(v -> {
                    s.dlgShellMode = idx;
                    s.applyShellModeButtons(modeBtns, idx);
                    if (szRef[0] != null) {
                        szRef[0].setText(s.shizukuStatusText());
                    }
                });
                modeBtns[mi] = b;
                LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                        0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                        1f);
                blp.setMargins(s.dp(mi == 0 ? 0 : 4), 0, 0, 0);
                modeRow.addView(b, blp);
            }
            s.applyShellModeButtons(modeBtns, s.dlgShellMode);
            sh0.addView(s.wrapWeight(modeRow));
            s.cfgParamBox.addView(sh0);
            // v2.25.3 命令内容区改为「标题在上、通栏在下」的分区排版：
            // 标签 / 多行命令框 / 模板下拉 / 预览 依次纵向铺满整行
            LinearLayout cmdBlock = new LinearLayout(s);
            cmdBlock.setOrientation(LinearLayout.VERTICAL);
            TextView cmdLabel = new TextView(s);
            cmdLabel.setText("命令内容");
            cmdLabel.setTextSize(13);
            cmdLabel.setTextColor(0xFF666666);
            cmdLabel.setGravity(Gravity.CENTER);
            cmdBlock.addView(cmdLabel, new LinearLayout.LayoutParams(
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                    android.view.ViewGroup.LayoutParams.WRAP_CONTENT));
            s.cfgText = s.makeTextEdit(a.getText());
            s.cfgText.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                    | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE);
            s.cfgText.setMinLines(4);
            s.cfgText.setGravity(Gravity.TOP | Gravity.START);
            s.cfgText.setHint("支持 {{变量}}；下方「插入模板…」可快速填入");
            cmdBlock.addView(s.cfgText, new LinearLayout.LayoutParams(
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                    android.view.ViewGroup.LayoutParams.WRAP_CONTENT));
            // 模板库下拉（通栏）
            java.util.List<String> names = new java.util.ArrayList<>(
                    com.zdjl.auto.util.VarUtils.SHELL_TEMPLATES.keySet());
            java.util.List<String> all = new java.util.ArrayList<>();
            all.add("插入模板…");
            all.addAll(names);
            Spinner tplSpin = s.makeSpinner(
                    all.toArray(new String[0]), 0);
            tplSpin.setOnItemSelectedListener(
                    new android.widget.AdapterView.OnItemSelectedListener() {
                        @Override public void onItemSelected(
                                android.widget.AdapterView<?> p, View v,
                                int pos, long id) {
                            if (pos > 0 && s.cfgText != null) {
                                String cmd = com.zdjl.auto.util.VarUtils
                                        .SHELL_TEMPLATES.get(names.get(pos - 1));
                                String cur = s.cfgText.getText().toString();
                                s.cfgText.setText(cur.isEmpty()
                                        ? cmd : cur + "\n" + cmd);
                                s.cfgText.setSelection(
                                        s.cfgText.getText().length());
                            }
                        }
                        @Override public void onNothingSelected(
                                android.widget.AdapterView<?> p) { }
                    });
            cmdBlock.addView(tplSpin, new LinearLayout.LayoutParams(
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                    android.view.ViewGroup.LayoutParams.WRAP_CONTENT));
            // 命令预览（通栏，随输入实时刷新）
            TextView pv = new TextView(s);
            pv.setTextSize(12);
            pv.setTextColor(0xFF888888);
            Runnable refreshPv = () -> pv.setText("预览："
                    + com.zdjl.auto.util.VarUtils.previewInterpolate(
                            s.cfgText.getText().toString(), s.editScript,
                            ScriptEngine.engineVarsSnapshot()));
            refreshPv.run();
            s.cfgText.addTextChangedListener(new android.text.TextWatcher() {
                @Override public void beforeTextChanged(CharSequence c,
                        int a2, int b, int n) { }
                @Override public void onTextChanged(CharSequence c,
                        int a2, int b, int n) { }
                @Override public void afterTextChanged(
                        android.text.Editable e) { refreshPv.run(); }
            });
            cmdBlock.addView(pv);
            LinearLayout.LayoutParams cmdBlockLp = new LinearLayout.LayoutParams(
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                    android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
            cmdBlockLp.setMargins(0, s.dp(10), 0, 0);
            s.cfgParamBox.addView(cmdBlock, cmdBlockLp);
            LinearLayout sh2 = s.makeConfigRow("结果变量名");
            s.cfgText2 = s.makeTextEdit(a.getText2());
            s.cfgText2.setHint("输出存该变量，退出码存该变量+_code；留空=只执行不存");
            sh2.addView(s.wrapWeight(s.cfgText2));
            s.cfgParamBox.addView(sh2);
            // v2.25.6 输出写入改为单行两按钮（覆盖/追加，写 targetIndex）
            LinearLayout sh3 = s.makeConfigRow("输出写入");
            LinearLayout wrRow = new LinearLayout(s);
            wrRow.setOrientation(LinearLayout.HORIZONTAL);
            final TextView[] wrBtns = new TextView[2];
            final String[] wrNames = {"覆盖", "追加"};
            for (int wi = 0; wi < 2; wi++) {
                final int idx = wi;
                TextView b = new TextView(s);
                b.setText(wrNames[wi]);
                b.setTextSize(12);
                b.setGravity(Gravity.CENTER);
                b.setPadding(s.dp(4), s.dp(8), s.dp(4), s.dp(8));
                b.setOnClickListener(v -> {
                    s.dlgShellAppend = idx;
                    s.applyTwoButtons(wrBtns, idx);
                });
                wrBtns[wi] = b;
                LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                        0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                        1f);
                blp.setMargins(s.dp(wi == 0 ? 0 : 4), 0, 0, 0);
                wrRow.addView(b, blp);
            }
            s.dlgShellAppend = a.getTargetIndex() == 1 ? 1 : 0;
            s.applyTwoButtons(wrBtns, s.dlgShellAppend);
            sh3.addView(s.wrapWeight(wrRow));
            s.cfgParamBox.addView(sh3);
            // v2.25.2 失败动作（写 x1）
            LinearLayout sh4 = s.makeConfigRow("失败时动作");
            s.cfgFailSpinner = s.makeSpinner(
                    new String[]{"继续执行", "停止脚本"},
                    a.getX1() == 1 ? 1 : 0);
            sh4.addView(s.wrapWeight(s.cfgFailSpinner));
            s.cfgParamBox.addView(sh4);
            // v2.25.2 Shizuku 状态提示（切换执行方式按钮时刷新）
            TextView sz = new TextView(s);
            sz.setTextSize(12);
            sz.setTextColor(0xFF888888);
            sz.setText(s.shizukuStatusText());
            szRef[0] = sz;
            s.cfgParamBox.addView(sz);
            s.cfgParamBox.addView(s.makeHintText(
                    "普通 sh=app 自身权限；Shizuku=adb 权限（可 input tap 模拟点击"
                    + "，需在「我的」页激活并授权）；su=root 特权。超时默认 15 秒。"));
    }

    private void fillListDictOp(Action a) {
            boolean isDict = a.getType() == Action.ActionType.DICT_OP;
            LinearLayout lOpRow = s.makeConfigRow(isDict ? "字典操作" : "操作");
            s.cfgOpSpinner = s.makeSpinner(
                    isDict ? Action.DICT_OPS : Action.LIST_UI_OPS,
                    isDict
                            ? Action.engineToUiOp(Action.DICT_OP_MAP,
                                    a.getOp() >= 0 ? a.getOp() : 0)
                            : Action.engineToUiOp(Action.LIST_UI_OP_MAP,
                                    a.getOp() >= 0 ? a.getOp() : 0));
            lOpRow.addView(s.wrapWeight(s.cfgOpSpinner));
            s.cfgParamBox.addView(lOpRow);

            LinearLayout lSrcRow = s.makeConfigRow("列表来源");
            s.cfgText = s.makeTextEdit(a.getText());
            s.cfgText.setHint("{{list}} 或字面量；追加时填目标变量名");
            lSrcRow.addView(s.wrapWeight(s.cfgText));
            s.cfgParamBox.addView(lSrcRow);

            LinearLayout lSepRow = s.makeConfigRow("分隔符");
            s.cfgText3 = s.makeTextEdit(a.getText3());
            s.cfgText3.setHint("默认英文逗号 ,");
            lSepRow.addView(s.wrapWeight(s.cfgText3));
            s.cfgParamBox.addView(lSepRow);

            LinearLayout lIdxRow = s.makeConfigRow("序号（拆分取项/移除索引项用）");
            s.cfgNodeIndex = s.makeNumEdit(Math.max(1, a.getNodeIndex()));
            lIdxRow.addView(s.wrapWeight(s.cfgNodeIndex));
            s.cfgParamBox.addView(lIdxRow);

            // v2.35.0 字典键 / CSV 行,列
            LinearLayout lKeyRow = s.makeConfigRow("键 / 行,列（字典、CSV 用）");
            s.cfgListKey = s.makeTextEdit(a.getPickList());
            s.cfgListKey.setHint("字典=键名；CSV=行,列（1-based，如 2,3）");
            lKeyRow.addView(s.wrapWeight(s.cfgListKey));
            s.cfgParamBox.addView(lKeyRow);

            LinearLayout lOutRow = s.makeConfigRow("结果存入变量");
            s.cfgText2 = s.makeTextEdit(a.getText2());
            s.cfgText2.setHint(a.getOp() == 3 ? "要追加的值（结果写回来源变量）"
                    : (a.getOp() == 6 ? "要写入的值" : "如 item"));
            lOutRow.addView(s.wrapWeight(s.cfgText2));
            s.cfgParamBox.addView(lOutRow);

            s.cfgParamBox.addView(s.makeHintText(
                    "列表 = 用分隔符连接的字符串（如 \"a,b,c\"）。\n"
                            + "· 拆分取项=按序号取一项；计数=项数；随机取一项；拼接=去空项重连\n"
                            + "· 移除索引项=按序号删；移除指定值/是否包含/元素索引=键处填目标值\n"
                            + "· 排序（全数字按数值升序）/翻转/去重；取子列表=键处填 起,止\n"
                            + "· 清空=结果存空；字典删除键=键处填键名（原地修改）\n"
                            + "· 字典取所有键：键处填「键」或「值」\n"
                            + "· 字典增强v2.35.6：长度/是否为空/包含键/包含值/"
                            + "拼接（键处填另一字典变量名）/清空字典（原地）\n"
                            + "全部支持 {{变量}} 插值。"));
            s.cfgParamBox.addView(s.makeHelpBtnRow());
    }

    private void fillMultiTouch(Action a) {
            LinearLayout mOpRow = s.makeConfigRow("手势");
            s.cfgOpSpinner = s.makeSpinner(Action.MULTI_GESTURES,
                    a.getOp() >= 0 && a.getOp() < Action.MULTI_GESTURES.length
                            ? a.getOp() : 0);
            mOpRow.addView(s.wrapWeight(s.cfgOpSpinner));
            s.cfgParamBox.addView(mOpRow);

            LinearLayout mXYRow = s.makeConfigRow("中心坐标");
            s.cfgX1 = s.makeNumEdit(a.getX1() > 0 ? a.getX1() : 540);
            s.cfgY1 = s.makeNumEdit(a.getY1() > 0 ? a.getY1() : 1200);
            mXYRow.addView(s.wrapWeight(s.cfgX1));
            mXYRow.addView(s.wrapWeight(s.cfgY1));
            s.cfgParamBox.addView(mXYRow);

            LinearLayout mDistRow = s.makeConfigRow("间距/距离(px)");
            s.cfgText = s.makeTextEdit(a.getText());
            s.cfgText.setHint("捏合=起距 张开=终距 滑动=滑动距离 双击=点距");
            mDistRow.addView(s.wrapWeight(s.cfgText));
            s.cfgParamBox.addView(mDistRow);

            LinearLayout mDirRow = s.makeConfigRow("滑动方向");
            s.cfgText2 = s.makeTextEdit(a.getText2());
            s.cfgText2.setHint("上/下/左/右（仅双指滑动用，默认右）");
            mDirRow.addView(s.wrapWeight(s.cfgText2));
            s.cfgParamBox.addView(mDirRow);

            LinearLayout mDurRow = s.makeConfigRow("手势时长(ms)");
            s.cfgDuration = s.makeNumEdit(a.getDuration() > 0 ? a.getDuration() : 500);
            mDurRow.addView(s.wrapWeight(s.cfgDuration));
            s.cfgParamBox.addView(mDurRow);

            s.cfgParamBox.addView(s.makeHintText(
                    "双指并行手势：捏合/张开模拟地图图片缩放，双指滑动两指同向"
                            + "移动，双击为两指同时点两下。两指分别位于中心坐标左右两侧。"));
    }

    private void fillOcrText(Action a) {
            // 识别区域（复用图片识别的区域选择，含屏幕框选）
            String oRegionText = !s.dlgRegionFull && s.dlgRegion != null
                    ? s.dlgRegion[0] + "," + s.dlgRegion[1] + "-"
                    + s.dlgRegion[2] + "," + s.dlgRegion[3] : "全屏识别";
            LinearLayout oRegionRow = s.makeConfigRow("识别区域");
            TextView oRegionBtn = new TextView(s);
            oRegionBtn.setText(oRegionText);
            oRegionBtn.setTextColor(0xDE000000);
            oRegionBtn.setTextSize(12);
            oRegionBtn.setGravity(Gravity.CENTER);
            oRegionBtn.setBackground(s.boxBg());
            oRegionBtn.setPadding(s.dp(14), s.dp(7), s.dp(14), s.dp(7));
            oRegionBtn.setOnClickListener(v -> s.showImageRegionChooser());
            oRegionRow.addView(oRegionBtn);
            oRegionRow.addView(s.makeHelpBtn(
                    "也可用「区域变量」：变量值格式 左,上,右,下，运行时动态"
                            + "决定识别区域（见下方区域变量输入框）。"));
            s.cfgParamBox.addView(oRegionRow);

            // v2.24.74：区域变量化
            LinearLayout oRvRow = s.makeConfigRow("区域变量（可选）");
            s.cfgRegionVar = s.makeTextEdit(a.getRegionVar());
            s.cfgRegionVar.setHint("如 box（变量值为 l,t,r,b 时覆盖上方区域）");
            oRvRow.addView(s.wrapWeight(s.cfgRegionVar));
            s.cfgParamBox.addView(oRvRow);

            // v2.24.73 识别引擎：本地 / 百度云 / Paddle / 数字专用
            LinearLayout oEngRow = s.makeConfigRow("识别引擎");
            TextView oEngBtn = new TextView(s);
            String[] oEngNames = {"本地离线（默认）", "百度云·高精度",
                    "Paddle·离线高精度", "数字专用·极速"};
            oEngBtn.setText(oEngNames[s.dlgOcrEngine]);
            oEngBtn.setTextColor(s.dlgOcrEngine > 0
                    ? 0xFF3D6BFB : 0xDE000000);
            oEngBtn.setTextSize(12);
            oEngBtn.setGravity(Gravity.CENTER);
            oEngBtn.setBackground(s.boxBg());
            oEngBtn.setPadding(s.dp(14), s.dp(7), s.dp(14), s.dp(7));
            oEngBtn.setOnClickListener(v -> {
                s.dlgOcrEngine = (s.dlgOcrEngine + 1) % 4;
                if (s.dlgOcrEngine == 2
                        && !OcrPackManager.isReady(s)) {
                    s.toast("Paddle 引擎包未安装：请在「我的 → OCR 引擎包」下载");
                }
                if (s.dlgOcrEngine == 3
                        && !OcrPackManager.isReady(s)) {
                    s.toast("数字专用模式需要 Paddle 引擎包：请先在「我的 → OCR 引擎包」下载");
                }
                oEngBtn.setText(oEngNames[s.dlgOcrEngine]);
                oEngBtn.setTextColor(s.dlgOcrEngine > 0
                        ? 0xFF3D6BFB : 0xDE000000);
            });
            oEngRow.addView(oEngBtn);
            oEngRow.addView(s.makeHelpBtn(
                    "识别引擎：\n\n本地离线 = ML Kit 中文模型（默认，快、免费、无网可用）。\n\n"
                            + "百度云·高精度 = 云端接口，识别质量最高，适合低质量图/手写体；"
                            + "需联网、延迟较高，免费额度约 500~1000 次/月，超出按次计费；"
                            + "密钥在「我的 → 百度云 OCR」配置。\n\n"
                            + "Paddle·离线高精度 = 本地 PP-OCRv5 模型推理，"
                            + "识别质量接近云端且完全离线免费；需先在"
                            + "「我的 → OCR 引擎包」下载模型包（约 21MB），"
                            + "首次推理需初始化稍慢。\n\n"
                            + "数字专用 = 只输出 0-9 . - : 的识别模式，"
                            + "读数字场景更稳（字母绝不会混入）；"
                            + "复用 Paddle 引擎包，无需额外下载。\n\n"
                            + "云/Paddle/数字包出错不重试。"));
            s.cfgParamBox.addView(oEngRow);

            // 结果变量
            LinearLayout oVarRow = s.makeConfigRow("结果存入变量");
            s.cfgText = s.makeTextEdit(a.getText());
            s.cfgText.setHint("如 ocrText，留空只识别不存");
            oVarRow.addView(s.wrapWeight(s.cfgText));
            s.cfgParamBox.addView(oVarRow);

            // 识别超时（识别不到时每 500ms 重试直到超时）
            LinearLayout oTimeoutRow = s.makeConfigRow("识别超时(ms)");
            s.cfgDuration = s.makeNumEdit(a.getDuration() > 0
                    ? a.getDuration() : 5000);
            oTimeoutRow.addView(s.wrapWeight(s.cfgDuration));
            s.cfgParamBox.addView(oTimeoutRow);

            // 正则提取（v2.15.0，可选）：命中片段另存到独立变量，全文不受影响
            LinearLayout oRegexRow = s.makeConfigRow("正则提取（可选）");
            s.cfgText2 = s.makeTextEdit(a.getText2());
            s.cfgText2.setHint("如 \\d+\\.\\d{2}；可多行=多个正则");
            oRegexRow.addView(s.wrapWeight(s.cfgText2));
            s.cfgParamBox.addView(oRegexRow);

            LinearLayout oExVarRow = s.makeConfigRow("提取结果存入");
            s.cfgText3 = s.makeTextEdit(a.getText3());
            s.cfgText3.setHint("如 price；多正则时逗号分隔多个变量名");
            oExVarRow.addView(s.wrapWeight(s.cfgText3));
            s.cfgParamBox.addView(oExVarRow);

            // v2.24.66 增强：置信度 / 只留字符 / 按行提取 / 滤镜 / 测试
            LinearLayout oConfRow = s.makeConfigRow("置信度下限(%)");
            s.cfgOcrConf = s.makeNumEdit(a.getOcrConf() > 0 ? a.getOcrConf() : 60);
            oConfRow.addView(s.makeHelpBtn(
                    "置信度：ML Kit 对每行文字的识别把握（0~1）。低于下限的行"
                            + "丢弃不进结果，减少误识别。默认 60；识别结果缺字时"
                            + "可调低，杂字多时调高。填 0 恢复默认。"));
            oConfRow.addView(s.wrapWeight(s.cfgOcrConf));
            s.cfgParamBox.addView(oConfRow);

            // v2.24.74：等待变化（识别变化触发）+ 结果动作（剪贴板/通知）
            LinearLayout oChRow = new LinearLayout(s);
            oChRow.setOrientation(LinearLayout.HORIZONTAL);
            oChRow.setGravity(Gravity.CENTER_VERTICAL);
            oChRow.setPadding(0, s.dp(8), 0, s.dp(8));
            oChRow.addView(s.makeInlineLabel("等待变化", 0));
            TextView oChBtn = s.makeToggleBtn(s.dlgOcrChange == 1, "开", "关");
            oChBtn.setOnClickListener(v -> {
                s.dlgOcrChange = s.dlgOcrChange == 1 ? 0 : 1;
                oChBtn.setText(s.dlgOcrChange == 1 ? "开" : "关");
            });
            oChRow.addView(oChBtn);
            oChRow.addView(s.makeInlineLabel("结果动作", 12));
            TextView oShareBtn = new TextView(s);
            String[] oShareNames = {"无", "复制剪贴板", "系统通知",
                    "复制+通知"};
            oShareBtn.setText(oShareNames[s.dlgOcrShare]);
            oShareBtn.setTextColor(s.dlgOcrShare > 0
                    ? 0xFF3D6BFB : 0xDE000000);
            oShareBtn.setTextSize(12);
            oShareBtn.setGravity(Gravity.CENTER);
            oShareBtn.setBackground(s.boxBg());
            oShareBtn.setPadding(s.dp(12), s.dp(7), s.dp(12), s.dp(7));
            oShareBtn.setOnClickListener(v -> {
                s.dlgOcrShare = (s.dlgOcrShare + 1) % 4;
                oShareBtn.setText(oShareNames[s.dlgOcrShare]);
                oShareBtn.setTextColor(s.dlgOcrShare > 0
                        ? 0xFF3D6BFB : 0xDE000000);
            });
            oChRow.addView(oShareBtn);
            oChRow.addView(s.makeHelpBtn(
                    "等待变化：开启后本次识别结果与上次相同时不算成功，"
                            + "持续重试直到文字发生变化或超时——适合等"
                            + "「余额变动」「状态切换」这类画面。\n\n结果动作："
                            + "识别成功后把全文复制到剪贴板和/或发系统通知。"));
            s.cfgParamBox.addView(oChRow);

            LinearLayout oKeepRow = s.makeConfigRow("只留字符");
            TextView oKeepBtn = new TextView(s);
            String[] keepNames = {"全部（默认）", "只留数字", "数字+字母"};
            oKeepBtn.setText(keepNames[s.dlgOcrKeep]);
            oKeepBtn.setTextColor(0xDE000000);
            oKeepBtn.setTextSize(12);
            oKeepBtn.setGravity(Gravity.CENTER);
            oKeepBtn.setBackground(s.boxBg());
            oKeepBtn.setPadding(s.dp(14), s.dp(7), s.dp(14), s.dp(7));
            oKeepBtn.setOnClickListener(v -> {
                s.dlgOcrKeep = (s.dlgOcrKeep + 1) % 3;
                oKeepBtn.setText(keepNames[s.dlgOcrKeep]);
            });
            oKeepRow.addView(oKeepBtn);
            oKeepRow.addView(s.makeHelpBtn(
                    "只留字符：识别结果按白名单过滤。提取价格/计数时选"
                            + "「只留数字」，杂字不会进变量；配合正则效果更好。"));
            s.cfgParamBox.addView(oKeepRow);

            LinearLayout oLineRow = s.makeConfigRow("按行提取");
            s.cfgOcrLineN = s.makeNumEdit(a.getOcrLineN());
            s.cfgOcrLineN.setHint("0=全文");
            oLineRow.addView(s.makeHelpBtn(
                    "按行提取：0=存全文（\\n 分隔）；N=只把第 N 行文字存入"
                            + "结果变量（超出行数存空串）。适合列表/账单页取固定行。"));
            oLineRow.addView(s.wrapWeight(s.cfgOcrLineN));
            s.cfgParamBox.addView(oLineRow);

            LinearLayout oFilterRow = s.makeConfigRow("预处理滤镜");
            TextView oFilterBtn = new TextView(s);
            oFilterBtn.setText(s.dlgFilterConfig().toString() + " ›");
            oFilterBtn.setTextColor(s.dlgFilterConfig().active()
                    ? 0xFF3D6BFB : 0xDE000000);
            oFilterBtn.setTextSize(12);
            oFilterBtn.setGravity(Gravity.CENTER);
            oFilterBtn.setBackground(s.boxBg());
            oFilterBtn.setPadding(s.dp(14), s.dp(7), s.dp(14), s.dp(7));
            oFilterBtn.setOnClickListener(v -> s.showImageFilterChooser());
            oFilterRow.addView(oFilterBtn);
            oFilterRow.addView(s.makeHelpBtn(
                    "滤镜在识别前作用于截图：灰度/二值化/对比度等，专治浅色"
                            + "文字、深色背景、花哨背景。与图片识别共用同一套配置。"));
            s.cfgParamBox.addView(oFilterRow);

            TextView oTestBtn = new TextView(s);
            oTestBtn.setText("测试识别（用当前屏试一次）");
            oTestBtn.setTextColor(0xFF1A73E8);
            oTestBtn.setTextSize(12);
            oTestBtn.setGravity(Gravity.CENTER);
            oTestBtn.setBackground(s.boxBg());
            oTestBtn.setPadding(s.dp(14), s.dp(8), s.dp(14), s.dp(8));
            oTestBtn.setOnClickListener(v -> {
                int c0 = 60;
                if (s.cfgOcrConf != null) {
                    try {
                        c0 = Integer.parseInt(
                                s.cfgOcrConf.getText().toString().trim());
                    } catch (Exception ignored) {
        // G18: 静默吞异常改为留痕，线上问题可查
        android.util.Log.w("ZdjlIgnored", "FloatingService Exception: " + ignored);
    }
                }
                int l0 = 0;
                if (s.cfgOcrLineN != null) {
                    try {
                        l0 = Integer.parseInt(
                                s.cfgOcrLineN.getText().toString().trim());
                    } catch (Exception ignored) {
        // G18: 静默吞异常改为留痕，线上问题可查
        android.util.Log.w("ZdjlIgnored", "FloatingService Exception: " + ignored);
    }
                }
                s.showOcrTest(Math.max(0, Math.min(99, c0)), l0,
                        s.dlgOcrKeep, null, 0);
            });
            LinearLayout.LayoutParams oTestLp =
                    new LinearLayout.LayoutParams(
                            FrameLayout.LayoutParams.MATCH_PARENT,
                            FrameLayout.LayoutParams.WRAP_CONTENT);
            oTestLp.topMargin = s.dp(10);
            oTestBtn.setLayoutParams(oTestLp);
            s.cfgParamBox.addView(oTestBtn);

            s.cfgParamBox.addView(s.makeHintText(
                    "对识别区域截图做中文文字识别（内置 ML Kit 模型，离线运行），"
                            + "识别全文存入变量，可配合 {{变量}} 插值与条件跳转使用。"
                            + "识别到空文字会每 500ms 重试直到超时。\n\n"
                            + "正则提取支持多行：每行一个正则，「提取结果存入」"
                            + "用逗号分隔对应变量名，一一存入。\n\n"
                            + "「等待变化」做识别变化触发；识别日志自动记录在"
                            + "应用私有目录 ocr_log.txt。"));
    }

    private void fillOcrFind(Action a) {
            // v2.24.66 找字点击：目标文字 + 匹配方式 + 多目标 + 等待消失
            LinearLayout fTargetRow = s.makeConfigRow("目标文字");
            s.cfgText = s.makeTextEdit(a.getText());
            s.cfgText.setHint("如 领取奖励（支持 {{变量}} 插值）");
            fTargetRow.addView(s.wrapWeight(s.cfgText));
            s.cfgParamBox.addView(fTargetRow);

            LinearLayout fMatchRow = s.makeConfigRow("文字匹配");
            TextView fMatchBtn = new TextView(s);
            String[] matchNames = {"包含（默认）", "精确相等", "前缀"};
            fMatchBtn.setText(matchNames[s.dlgMatchType != null
                    ? Math.max(0, Math.min(2, s.dlgMatchType)) : 0]);
            fMatchBtn.setTextColor(0xDE000000);
            fMatchBtn.setTextSize(12);
            fMatchBtn.setGravity(Gravity.CENTER);
            fMatchBtn.setBackground(s.boxBg());
            fMatchBtn.setPadding(s.dp(14), s.dp(7), s.dp(14), s.dp(7));
            fMatchBtn.setOnClickListener(v -> {
                s.dlgMatchType = ((s.dlgMatchType == null ? 0 : s.dlgMatchType) + 1) % 3;
                fMatchBtn.setText(matchNames[s.dlgMatchType]);
            });
            fMatchRow.addView(fMatchBtn);
            fMatchRow.addView(s.makeHelpBtn(
                    "文字匹配：包含=行文字含目标词即命中；精确=整行相等；"
                            + "前缀=行以目标词开头。匹配不区分大小写。"));
            s.cfgParamBox.addView(fMatchRow);

            int om = s.dlgOcrMulti;
            int on = a.getNodeIndex() > 0 ? a.getNodeIndex() : 1;
            LinearLayout fMultiRow = s.makeConfigRow("多目标处理");
            TextView fMultiBtn = new TextView(s);
            String[] oMultiNames = {"点第一个（默认）", "点最后一个",
                    "点第 N 个", "全部依次点击"};
            fMultiBtn.setText(oMultiNames[om] + (om == 2 ? "（第 " + on + " 个）" : ""));
            fMultiBtn.setTextColor(0xDE000000);
            fMultiBtn.setTextSize(12);
            fMultiBtn.setGravity(Gravity.CENTER);
            fMultiBtn.setBackground(s.boxBg());
            fMultiBtn.setPadding(s.dp(14), s.dp(7), s.dp(14), s.dp(7));
            fMultiBtn.setOnClickListener(v -> {
                s.dlgOcrMulti = (s.dlgOcrMulti + 1) % 4;
                fMultiBtn.setText(oMultiNames[s.dlgOcrMulti]
                        + (s.dlgOcrMulti == 2 ? "（第 " + on + " 个）" : ""));
            });
            fMultiRow.addView(fMultiBtn);
            s.cfgParamBox.addView(fMultiRow);
            if (om == 2) {
                LinearLayout fNthRow = s.makeConfigRow("目标序号 N（1 起）");
                s.cfgMultiNth = s.makeNumEdit(on);
                fNthRow.addView(s.wrapWeight(s.cfgMultiNth));
                s.cfgParamBox.addView(fNthRow);
            }

            // 等待消失 + 随机偏移（双列）
            LinearLayout fWrRow = new LinearLayout(s);
            fWrRow.setOrientation(LinearLayout.HORIZONTAL);
            fWrRow.setGravity(Gravity.CENTER_VERTICAL);
            fWrRow.setPadding(0, s.dp(8), 0, s.dp(8));
            fWrRow.addView(s.makeInlineLabel("等待消失", 0));
            TextView fWgBtn = s.makeToggleBtn(s.dlgOcrWaitGone, "开", "关");
            fWgBtn.setOnClickListener(v -> {
                s.dlgOcrWaitGone = !s.dlgOcrWaitGone;
                fWgBtn.setText(s.dlgOcrWaitGone ? "开" : "关");
            });
            fWrRow.addView(fWgBtn);
            fWrRow.addView(s.makeInlineLabel("随机偏移", 12));
            TextView fRoBtn = s.makeToggleBtn(s.dlgRandOffset, "开", "关");
            fRoBtn.setOnClickListener(v -> {
                s.dlgRandOffset = !s.dlgRandOffset;
                fRoBtn.setText(s.dlgRandOffset ? "开" : "关");
            });
            fWrRow.addView(fRoBtn);
            s.cfgParamBox.addView(fWrRow);

            // 识别区域（复用屏幕框选）
            String fRegionText = !s.dlgRegionFull && s.dlgRegion != null
                    ? s.dlgRegion[0] + "," + s.dlgRegion[1] + "-"
                    + s.dlgRegion[2] + "," + s.dlgRegion[3] : "全屏识别";
            LinearLayout fRegionRow = s.makeConfigRow("识别区域");
            TextView fRegionBtn = new TextView(s);
            fRegionBtn.setText(fRegionText);
            fRegionBtn.setTextColor(0xDE000000);
            fRegionBtn.setTextSize(12);
            fRegionBtn.setGravity(Gravity.CENTER);
            fRegionBtn.setBackground(s.boxBg());
            fRegionBtn.setPadding(s.dp(14), s.dp(7), s.dp(14), s.dp(7));
            fRegionBtn.setOnClickListener(v -> s.showImageRegionChooser());
            fRegionRow.addView(fRegionBtn);
            s.cfgParamBox.addView(fRegionRow);

            // 置信度 + 只留字符（复用 OCR_TEXT 的暂存字段）
            LinearLayout fConfRow = s.makeConfigRow("置信度下限(%)");
            s.cfgOcrConf = s.makeNumEdit(a.getOcrConf() > 0 ? a.getOcrConf() : 60);
            fConfRow.addView(s.wrapWeight(s.cfgOcrConf));
            s.cfgParamBox.addView(fConfRow);
            LinearLayout fKeepRow = s.makeConfigRow("只留字符");
            TextView fKeepBtn = new TextView(s);
            String[] fKeepNames = {"全部（默认）", "只留数字", "数字+字母"};
            fKeepBtn.setText(fKeepNames[s.dlgOcrKeep]);
            fKeepBtn.setTextColor(0xDE000000);
            fKeepBtn.setTextSize(12);
            fKeepBtn.setGravity(Gravity.CENTER);
            fKeepBtn.setBackground(s.boxBg());
            fKeepBtn.setPadding(s.dp(14), s.dp(7), s.dp(14), s.dp(7));
            fKeepBtn.setOnClickListener(v -> {
                s.dlgOcrKeep = (s.dlgOcrKeep + 1) % 3;
                fKeepBtn.setText(fKeepNames[s.dlgOcrKeep]);
            });
            fKeepRow.addView(fKeepBtn);
            s.cfgParamBox.addView(fKeepRow);

            // v2.24.69 识别引擎（找字点击同样支持三引擎）
            LinearLayout fEngRow = s.makeConfigRow("识别引擎");
            TextView fEngBtn = new TextView(s);
            String[] oEngNames = {"本地离线（默认）", "百度云·高精度",
                    "Paddle·离线高精度", "数字专用·极速"};
            fEngBtn.setText(oEngNames[s.dlgOcrEngine]);
            fEngBtn.setTextColor(s.dlgOcrEngine > 0
                    ? 0xFF3D6BFB : 0xDE000000);
            fEngBtn.setTextSize(12);
            fEngBtn.setGravity(Gravity.CENTER);
            fEngBtn.setBackground(s.boxBg());
            fEngBtn.setPadding(s.dp(14), s.dp(7), s.dp(14), s.dp(7));
            fEngBtn.setOnClickListener(v -> {
                s.dlgOcrEngine = (s.dlgOcrEngine + 1) % 4;
                if (s.dlgOcrEngine == 2
                        && !OcrPackManager.isReady(s)) {
                    s.toast("Paddle 引擎包未安装：请在「我的 → OCR 引擎包」下载");
                }
                if (s.dlgOcrEngine == 3
                        && !OcrPackManager.isReady(s)) {
                    s.toast("数字专用模式需要 Paddle 引擎包：请先在「我的 → OCR 引擎包」下载");
                }
                fEngBtn.setText(oEngNames[s.dlgOcrEngine]);
                fEngBtn.setTextColor(s.dlgOcrEngine > 0
                        ? 0xFF3D6BFB : 0xDE000000);
            });
            fEngRow.addView(fEngBtn);
            fEngRow.addView(s.makeHelpBtn(
                    "识别引擎：本地 ML Kit（快）/ 百度云（最准，需密钥）/ "
                            + "Paddle 离线高精度 / 数字专用（只输出数字，"
                            + "复用 Paddle 引擎包）。"));
            s.cfgParamBox.addView(fEngRow);

            // 滤镜 + 超时（双列）
            LinearLayout fFtRow = new LinearLayout(s);
            fFtRow.setOrientation(LinearLayout.HORIZONTAL);
            fFtRow.setGravity(Gravity.CENTER_VERTICAL);
            fFtRow.setPadding(0, s.dp(8), 0, s.dp(8));
            fFtRow.addView(s.makeInlineLabel("滤镜", 0));
            TextView fFilterBtn = new TextView(s);
            fFilterBtn.setText(s.dlgFilterConfig().toString() + " ›");
            fFilterBtn.setTextColor(s.dlgFilterConfig().active()
                    ? 0xFF3D6BFB : 0xDE000000);
            fFilterBtn.setTextSize(11.5f);
            fFilterBtn.setGravity(Gravity.CENTER);
            fFilterBtn.setBackground(s.boxBg());
            fFilterBtn.setPadding(s.dp(10), s.dp(7), s.dp(10), s.dp(7));
            fFilterBtn.setOnClickListener(v -> s.showImageFilterChooser());
            fFtRow.addView(fFilterBtn);
            fFtRow.addView(s.makeInlineLabel("超时ms", 12));
            s.cfgDuration = s.makeNumEdit(a.getDuration() > 0
                    ? a.getDuration() : 5000);
            fFtRow.addView(s.wrapWeight(s.cfgDuration));
            s.cfgParamBox.addView(fFtRow);

            // 命中后：点击 / 坐标存变量
            LinearLayout fActRow = s.makeConfigRow("命中后");
            TextView fActBtn = new TextView(s);
            fActBtn.setText(s.dlgNodeAction != null && s.dlgNodeAction == 1
                    ? "坐标存入变量" : "点击（默认）");
            fActBtn.setTextColor(0xDE000000);
            fActBtn.setTextSize(12);
            fActBtn.setGravity(Gravity.CENTER);
            fActBtn.setBackground(s.boxBg());
            fActBtn.setPadding(s.dp(14), s.dp(7), s.dp(14), s.dp(7));
            fActBtn.setOnClickListener(v -> {
                s.dlgNodeAction = (s.dlgNodeAction != null && s.dlgNodeAction == 1)
                        ? 0 : 1;
                fActBtn.setText(s.dlgNodeAction == 1
                        ? "坐标存入变量" : "点击（默认）");
            });
            fActRow.addView(fActBtn);
            s.cfgParamBox.addView(fActRow);
            if (s.dlgNodeAction != null && s.dlgNodeAction == 1) {
                LinearLayout fVarRow = s.makeConfigRow("坐标存入变量");
                s.cfgText2 = s.makeTextEdit(a.getText2());
                s.cfgText2.setHint("如 pos（存 x,y）");
                fVarRow.addView(s.wrapWeight(s.cfgText2));
                s.cfgParamBox.addView(fVarRow);
            }

            // v2.24.74：点击方式扩展 + 结果动作
            LinearLayout fCmRow = new LinearLayout(s);
            fCmRow.setOrientation(LinearLayout.HORIZONTAL);
            fCmRow.setGravity(Gravity.CENTER_VERTICAL);
            fCmRow.setPadding(0, s.dp(8), 0, s.dp(8));
            fCmRow.addView(s.makeInlineLabel("点击方式", 0));
            TextView fCmBtn = new TextView(s);
            String[] fCmNames = {"点击（默认）", "长按 600ms", "双击"};
            fCmBtn.setText(fCmNames[s.dlgOcrAct]);
            fCmBtn.setTextColor(s.dlgOcrAct > 0 ? 0xFF3D6BFB : 0xDE000000);
            fCmBtn.setTextSize(12);
            fCmBtn.setGravity(Gravity.CENTER);
            fCmBtn.setBackground(s.boxBg());
            fCmBtn.setPadding(s.dp(12), s.dp(7), s.dp(12), s.dp(7));
            fCmBtn.setOnClickListener(v -> {
                s.dlgOcrAct = (s.dlgOcrAct + 1) % 3;
                fCmBtn.setText(fCmNames[s.dlgOcrAct]);
                fCmBtn.setTextColor(s.dlgOcrAct > 0
                        ? 0xFF3D6BFB : 0xDE000000);
            });
            fCmRow.addView(fCmBtn);
            fCmRow.addView(s.makeInlineLabel("结果动作", 12));
            String[] fShareNames = {"无", "复制剪贴板", "系统通知",
                    "复制+通知"};
            TextView fShareBtn = new TextView(s);
            fShareBtn.setText(fShareNames[s.dlgOcrShare]);
            fShareBtn.setTextColor(s.dlgOcrShare > 0
                    ? 0xFF3D6BFB : 0xDE000000);
            fShareBtn.setTextSize(12);
            fShareBtn.setGravity(Gravity.CENTER);
            fShareBtn.setBackground(s.boxBg());
            fShareBtn.setPadding(s.dp(12), s.dp(7), s.dp(12), s.dp(7));
            fShareBtn.setOnClickListener(v -> {
                s.dlgOcrShare = (s.dlgOcrShare + 1) % 4;
                fShareBtn.setText(fShareNames[s.dlgOcrShare]);
                fShareBtn.setTextColor(s.dlgOcrShare > 0
                        ? 0xFF3D6BFB : 0xDE000000);
            });
            fCmRow.addView(fShareBtn);
            fCmRow.addView(s.makeHelpBtn(
                    "点击方式：命中后单击 / 长按 600ms / 双击目标文字框中心。\n\n"
                            + "结果动作：命中后把目标文字复制到剪贴板和/或"
                            + "发系统通知。"));
            s.cfgParamBox.addView(fCmRow);

            // v2.24.74：区域变量化（变量存 "l,t,r,b" 覆盖框选区域）
            LinearLayout fRvRow = s.makeConfigRow("区域变量（可选）");
            s.cfgRegionVar = s.makeTextEdit(a.getRegionVar());
            s.cfgRegionVar.setHint("如 box（变量值为 l,t,r,b 时覆盖上方区域）");
            fRvRow.addView(s.wrapWeight(s.cfgRegionVar));
            fRvRow.addView(s.makeHelpBtn(
                    "区域变量化：把识别区域存进变量（格式 左,上,右,下），"
                            + "运行时动态决定在哪识别——上一节点把坐标存变量，"
                            + "本节点用变量框区域。留空则用上方框选的区域。"));
            s.cfgParamBox.addView(fRvRow);

            TextView fTestBtn = new TextView(s);
            fTestBtn.setText("测试识别（用当前屏试一次）");
            fTestBtn.setTextColor(0xFF1A73E8);
            fTestBtn.setTextSize(12);
            fTestBtn.setGravity(Gravity.CENTER);
            fTestBtn.setBackground(s.boxBg());
            fTestBtn.setPadding(s.dp(14), s.dp(8), s.dp(14), s.dp(8));
            fTestBtn.setOnClickListener(v -> {
                String tgt = s.cfgText != null
                        ? s.cfgText.getText().toString().trim() : "";
                if (tgt.isEmpty()) {
                    s.toast("请先填写目标文字");
                    return;
                }
                int c0 = 60;
                if (s.cfgOcrConf != null) {
                    try {
                        c0 = Integer.parseInt(
                                s.cfgOcrConf.getText().toString().trim());
                    } catch (Exception ignored) {
        // G18: 静默吞异常改为留痕，线上问题可查
        android.util.Log.w("ZdjlIgnored", "FloatingService Exception: " + ignored);
    }
                }
                s.showOcrTest(Math.max(0, Math.min(99, c0)), 0, s.dlgOcrKeep,
                        tgt, s.dlgMatchType != null ? s.dlgMatchType : 0);
            });
            LinearLayout.LayoutParams fTestLp =
                    new LinearLayout.LayoutParams(
                            FrameLayout.LayoutParams.MATCH_PARENT,
                            FrameLayout.LayoutParams.WRAP_CONTENT);
            fTestLp.topMargin = s.dp(10);
            fTestBtn.setLayoutParams(fTestLp);
            s.cfgParamBox.addView(fTestBtn);
            s.cfgParamBox.addView(s.makeHintText(
                    "每 300ms 截屏识别一次找目标文字，命中点击其文字框；"
                            + "超时未找到则标记失败并跳下一节点。"));
    }

    private void fillHttp(Action a) {
            LinearLayout urlRow = s.makeConfigRow("URL");
            s.cfgText = s.makeTextEdit(a.getText());
            urlRow.addView(s.wrapWeight(s.cfgText));
            s.cfgParamBox.addView(urlRow);

            LinearLayout mRow = s.makeConfigRow("请求方式");
            s.cfgOpSpinner = s.makeSpinner(Action.HTTP_METHODS,
                    a.getOp() == 1 ? 1 : 0);
            mRow.addView(s.wrapWeight(s.cfgOpSpinner));
            s.cfgParamBox.addView(mRow);

            LinearLayout bodyRow = s.makeConfigRow("POST 请求体");
            s.cfgText3 = s.makeTextEdit(a.getBody());
            s.cfgText3.setHint("key=value&key2=value2（GET 时忽略）");
            bodyRow.addView(s.wrapWeight(s.cfgText3));
            s.cfgParamBox.addView(bodyRow);

            LinearLayout varRow = s.makeConfigRow("响应存入变量");
            s.cfgText2 = s.makeTextEdit(a.getText2());
            varRow.addView(s.wrapWeight(s.cfgText2));
            s.cfgParamBox.addView(varRow);

            s.cfgParamBox.addView(s.makeHintText(
                    "结果为「HTTP 状态码 响应文本」（截断 1MB），"
                            + "可用「条件跳转-包含」判断状态。URL 与请求体"
                            + "均支持 {{变量}} 插值。"));
    }
}
