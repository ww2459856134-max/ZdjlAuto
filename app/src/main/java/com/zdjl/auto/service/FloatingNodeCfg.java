package com.zdjl.auto.service;

import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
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
import android.widget.ImageView;
import android.widget.FrameLayout;
import android.widget.ScrollView;

/** 节点配置对话框协作者（架构#5 自 FloatingService 析出）。 */
class FloatingNodeCfg {
    final FloatingService s;

    FloatingNodeCfg(FloatingService s) {
        this.s = s;
    }

void buildCondScript(LinearLayout card) {
        LinearLayout row = s.makeConfigRow("特征类型");
        Spinner sp = s.makeSpinner(Action.MATCH_TYPES,
                s.cdNum != null && s.cdNum >= 0 && s.cdNum <= 2 ? s.cdNum : 0);
        sp.setOnItemSelectedListener(
                new android.widget.AdapterView.OnItemSelectedListener() {
                    @Override
                    public void onItemSelected(
                            android.widget.AdapterView<?> parent,
                            android.view.View view, int pos, long id) {
                        s.cdNum = pos;
                    }

                    @Override
                    public void onNothingSelected(
                            android.widget.AdapterView<?> parent) {
                    }
                });
        row.addView(s.wrapWeight(sp));
        card.addView(row);
        LinearLayout vRow = s.makeConfigRow("特征值");
        EditText et = s.cdEditText(s.cdText, v -> s.cdText = v);
        et.setHint("按 文本/类名/描述 查找控件");
        vRow.addView(s.wrapWeight(et));
        card.addView(vRow);
        card.addView(s.makeHintText(
                "按 文本/类名/描述 查找控件，出现即执行（不限区域，全屏匹配）。"));
}

void buildCondRegex(LinearLayout card) {
        // 色值 + 屏幕拾取 + 容差
        int cur = ColorFindEngine.parseColor(s.cdText);
        LinearLayout cRow = s.makeConfigRow("目标颜色");
        TextView cBtn = new TextView(s);
        cBtn.setText(cur >= 0
                ? ColorFindEngine.hex(cur) : "未设置 · 点击拾取");
        cBtn.setTextColor(cur >= 0 ? 0xDE000000 : 0x8A000000);
        cBtn.setTextSize(12);
        cBtn.setGravity(Gravity.CENTER);
        if (cur >= 0) {
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(s.dp(8));
            bg.setColor(cur | 0xFF000000);
            bg.setStroke(s.dp(1), 0x33000000);
            cBtn.setBackground(bg);
            int lum = ((cur >> 16 & 0xFF) * 77
                    + ((cur >> 8) & 0xFF) * 150
                    + (cur & 0xFF) * 29) >> 8;
            cBtn.setTextColor(lum > 140 ? 0xDE000000 : 0xFFFFFFFF);
        } else {
            cBtn.setBackground(s.boxBg());
        }
        cBtn.setPadding(s.dp(14), s.dp(7), s.dp(14), s.dp(7));
        cBtn.setOnClickListener(v -> {
            s.condColorPickPending = true;
            s.cdReopen = true;
            s.closeCondWindow();
            s.removeNodeConfigOverlayOnly();
            s.stashPanel();
            s.startColorPick();
        });
        cRow.addView(cBtn);
        card.addView(cRow);
        LinearLayout tolRow = s.makeConfigRow("颜色容差(0-255)");
        EditText tolEt = s.cdNumEdit(s.cdNum != null && s.cdNum > 0
                ? Math.min(255, s.cdNum) : 30, v -> s.cdNum = v);
        tolRow.addView(s.wrapWeight(tolEt));
        card.addView(tolRow);
        card.addView(s.makeHintText(
                "容差建议 20~30。容差越大越容易误命中。拾色请选目标"
                        + "主体的大面积纯色。"));
}

void buildCondContains(LinearLayout card) {
        // 模板缩略图 + 屏幕拾取 + 相似度
        LinearLayout ciRow = s.makeConfigRow("模板图片");
        ImageView tplView = new ImageView(s);
        android.graphics.Bitmap bmp = (s.cdText == null
                || s.cdText.isEmpty()) ? null
                : android.graphics.BitmapFactory.decodeFile(s.cdText);
        if (bmp != null) {
            tplView.setImageBitmap(bmp);
            tplView.setBackgroundColor(0xFFEEEEEE);
        }
        tplView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        tplView.setMaxHeight(s.dp(72));
        tplView.setLayoutParams(new LinearLayout.LayoutParams(
                s.dp(96), s.dp(64)));
        ciRow.addView(tplView);
        card.addView(ciRow);
        card.addView(s.cdGrabButton("从屏幕拾取模板", () -> {
            s.condPickPending = true;
            s.cdReopen = true;
            s.closeCondWindow();
            s.runCaptureFlow(
                    () -> s.startImagePick(s.MODE_PICK_TEMPLATE),
                    () -> {
                        try {
                            android.content.Intent it =
                                    new android.content.Intent(
                                            s,
                                            com.zdjl.auto.ui
                                                    .PickImageProxyActivity
                                                    .class);
                            it.addFlags(
                                    Intent.FLAG_ACTIVITY_NEW_TASK
                                            | Intent.FLAG_ACTIVITY_NO_ANIMATION);
                            s.startActivity(it);
                        } catch (Exception ex) {
                            s.condPickPending = false;
                            s.cdReopen = false;
                            s.toast("无法打开录屏授权页面");
                            s.openCondWindow();
                        }
                    });
        }));
        LinearLayout sRow = s.makeConfigRow("相似度(50-99)");
        EditText sEt = s.cdNumEdit(s.cdNum != null && s.cdNum > 0
                ? Math.min(99, s.cdNum) : 80, v -> s.cdNum = v);
        sRow.addView(s.wrapWeight(sEt));
        card.addView(sRow);
}

void applyFindColorParams(Action a) {
    if (a.getType() == Action.ActionType.FIND_COLOR) {
        // 色值/容差/动作/区域/多目标写回（similarity 复用为容差 0-255）
        if (s.dlgColor != null && !s.dlgColor.trim().isEmpty()) {
            a.setText(s.dlgColor.trim());
        }
        if (s.cfgSimilarity != null) {
            a.setSimilarity(Math.max(0, Math.min(255,
                    s.parseIntOr(s.cfgSimilarity, a.getSimilarity()))));
        }
        a.setNodeAction(s.dlgNodeAction != null ? s.dlgNodeAction : 0);
        a.setMatchType(s.dlgMultiMode != null
                ? Math.max(0, Math.min(4, s.dlgMultiMode)) : 0);
        int cNth = s.dlgMultiNth != null ? Math.max(1, s.dlgMultiNth)
                : Math.max(1, a.getNodeIndex());
        if (s.cfgMultiNth != null) {
            cNth = Math.max(1, s.parseIntOr(s.cfgMultiNth, cNth));
        }
        a.setNodeIndex(cNth);
        // 自选块序号（策略 4）与色块面积范围（复用滤镜面积字段）
        a.setPickList(s.cfgMultiPick != null
                ? s.cfgMultiPick.getText().toString().trim() : null);
        if (s.cfgFilterBandLo != null) {
            int lo = s.parseIntOr(s.cfgFilterBandLo, 0);
            a.setFilterBandLo(lo > 0 ? lo : -1);
        }
        if (s.cfgFilterBandHi != null) {
            int hi = s.parseIntOr(s.cfgFilterBandHi, 0);
            a.setFilterBandHi(hi > 0 ? hi : -1);
        }
        if (s.dlgRegionFull || s.dlgRegion == null) {
            a.setX1(0);
            a.setY1(0);
            a.setX2(0);
            a.setY2(0);
        } else {
            a.setX1(s.dlgRegion[0]);
            a.setY1(s.dlgRegion[1]);
            a.setX2(s.dlgRegion[2]);
            a.setY2(s.dlgRegion[3]);
        }
        if (a.getNodeAction() != 1) {
            a.setText2(null);
        }
    }
}

void applyOcrFindParams(Action a) {
    if (a.getType() == Action.ActionType.OCR_FIND) {
        // 目标文字/匹配方式/多目标/等待消失/命中后动作
        if (s.cfgText != null) {
            String tgt = s.cfgText.getText().toString().trim();
            a.setText(tgt.isEmpty() ? null : tgt);
        }
        a.setMatchType(s.dlgMatchType != null
                ? Math.max(0, Math.min(2, s.dlgMatchType)) : 0);
        a.setOcrMulti(Math.max(0, Math.min(3, s.dlgOcrMulti)));
        a.setOcrWaitGone(s.dlgOcrWaitGone);
        a.setImgRandOffset(s.dlgRandOffset);
        if (s.cfgMultiNth != null) {
            a.setNodeIndex(Math.max(1,
                    s.parseIntOr(s.cfgMultiNth, 1)));
        }
        a.setNodeAction(s.dlgNodeAction != null ? s.dlgNodeAction : 0);
        // 只有「坐标存变量」需要结果变量名
        if (a.getNodeAction() != 1) {
            a.setText2(null);
        }
    }
}

void applyOcrParams(Action a) {
    if (a.getType() == Action.ActionType.OCR_TEXT
            || a.getType() == Action.ActionType.OCR_FIND) {
        // v2.24.66 识别区域/OCR 参数写回
        a.setOcrEngine(s.dlgOcrEngine);
        if (s.dlgRegionFull || s.dlgRegion == null) {
            a.setX1(0);
            a.setY1(0);
            a.setX2(0);
            a.setY2(0);
        } else {
            a.setX1(s.dlgRegion[0]);
            a.setY1(s.dlgRegion[1]);
            a.setX2(s.dlgRegion[2]);
            a.setY2(s.dlgRegion[3]);
        }
        if (s.cfgOcrConf != null) {
            a.setOcrConf(Math.max(0, Math.min(99,
                    s.parseIntOr(s.cfgOcrConf, 60))));
        }
        a.setOcrKeep(s.dlgOcrKeep);
        // v2.24.74 等待变化 / 结果动作 / 区域变量写回
        a.setOcrChange(s.dlgOcrChange);
        a.setOcrShare(s.dlgOcrShare);
        a.setOcrAct(s.dlgOcrAct);
        if (s.cfgRegionVar != null) {
            String rv = s.cfgRegionVar.getText().toString().trim();
            a.setRegionVar(rv.isEmpty() ? null : rv);
        }
        if (s.cfgOcrLineN != null) {
            a.setOcrLineN(Math.max(0,
                    s.parseIntOr(s.cfgOcrLineN, 0)));
        }
        // 滤镜写回（与图片识别同一套暂存）
        if (s.dlgFilterDenoise != null) {
            a.setFilterDenoise(Math.max(0, Math.min(2, s.dlgFilterDenoise)));
        }
        if (s.dlgFilterContrast != null) {
            a.setFilterContrast(Math.max(-100, Math.min(100,
                    s.dlgFilterContrast)));
        }
        a.setFilterInvert(s.dlgFilterInvert != null && s.dlgFilterInvert);
        if (s.dlgFilterThreshold != null) {
            a.setFilterThreshold(Math.max(-1, Math.min(255,
                    s.dlgFilterThreshold)));
        }
        a.setFilterMultiScale(s.dlgFilterMultiScale);
        if (s.dlgFilterChannel != null) {
            a.setFilterChannel(Math.max(0, Math.min(3, s.dlgFilterChannel)));
        }
        if (s.dlgFilterBandLo != null) {
            a.setFilterBandLo(Math.max(-1, Math.min(255, s.dlgFilterBandLo)));
        }
        if (s.dlgFilterBandHi != null) {
            a.setFilterBandHi(Math.max(-1, Math.min(255, s.dlgFilterBandHi)));
        }
        a.setFilterEdge(s.dlgFilterEdge);
        if (s.cfgFilterMask != null) {
            a.setFilterMask(s.cfgFilterMask.getText().toString().trim());
        }
    }
}

void applyFindImageParams(Action a) {
    if (a.getType() == Action.ActionType.FIND_IMAGE) {
        if (s.dlgTplPath != null && !s.dlgTplPath.isEmpty()) {
            a.setText(s.dlgTplPath);
        }
        a.setNodeAction(s.dlgNodeAction != null ? s.dlgNodeAction : 0);
        if (s.cfgSimilarity != null) {
            a.setSimilarity(Math.max(0, Math.min(99,
                    s.parseIntOr(s.cfgSimilarity, a.getSimilarity()))));
        }
        // 多目标策略写回（matchType 复用为策略 0-4，nodeIndex 复用为 N，
        // 策略 4 的序号表存 pickList）
        a.setMatchType(s.dlgMultiMode != null
                ? Math.max(0, Math.min(4, s.dlgMultiMode)) : 0);
        int nth = s.dlgMultiNth != null ? Math.max(1, s.dlgMultiNth)
                : Math.max(1, a.getNodeIndex());
        if (s.cfgMultiNth != null) {
            nth = Math.max(1, s.parseIntOr(s.cfgMultiNth, nth));
        }
        a.setNodeIndex(nth);
        if (a.getMatchType() == 4) {
            String pick = s.cfgMultiPick != null
                    ? s.cfgMultiPick.getText().toString().trim()
                    : (s.dlgMultiPick != null ? s.dlgMultiPick.trim() : "");
            a.setPickList(pick.isEmpty() ? null : pick);
        } else {
            a.setPickList(null);
        }
        // 预处理滤镜：先读输入框（可能被用户改过）再写回
        if (s.cfgFilterContrast != null) {
            s.dlgFilterContrast = Math.max(-100, Math.min(100,
                    s.parseIntOr(s.cfgFilterContrast,
                            s.dlgFilterContrast != null ? s.dlgFilterContrast : 0)));
        }
        if (s.cfgFilterThreshold != null) {
            s.dlgFilterThreshold = Math.max(-1, Math.min(255,
                    s.parseIntOr(s.cfgFilterThreshold,
                            s.dlgFilterThreshold != null ? s.dlgFilterThreshold : -1)));
        }
        a.setFilterDenoise(s.dlgFilterDenoise != null
                ? Math.max(0, Math.min(2, s.dlgFilterDenoise)) : 0);
        a.setFilterContrast(s.dlgFilterContrast != null ? s.dlgFilterContrast : 0);
        a.setFilterInvert(s.dlgFilterInvert != null && s.dlgFilterInvert);
        a.setFilterThreshold(s.dlgFilterThreshold != null
                ? s.dlgFilterThreshold : -1);
        a.setFilterMultiScale(s.dlgFilterMultiScale);
        a.setFilterChannel(s.dlgFilterChannel != null
                ? Math.max(0, Math.min(3, s.dlgFilterChannel)) : 0);
        if (s.cfgFilterBandLo != null) {
            s.dlgFilterBandLo = Math.max(-1, Math.min(255,
                    s.parseIntOr(s.cfgFilterBandLo,
                            s.dlgFilterBandLo != null ? s.dlgFilterBandLo : -1)));
        }
        if (s.cfgFilterBandHi != null) {
            s.dlgFilterBandHi = Math.max(-1, Math.min(255,
                    s.parseIntOr(s.cfgFilterBandHi,
                            s.dlgFilterBandHi != null ? s.dlgFilterBandHi : -1)));
        }
        a.setFilterBandLo(s.dlgFilterBandLo != null ? s.dlgFilterBandLo : -1);
        a.setFilterBandHi(s.dlgFilterBandHi != null ? s.dlgFilterBandHi : -1);
        a.setFilterEdge(s.dlgFilterEdge);
        if (s.cfgFilterMask != null) {
            s.dlgFilterMask = s.cfgFilterMask.getText().toString().trim();
        }
        a.setFilterMask(s.dlgFilterMask != null && !s.dlgFilterMask.isEmpty()
                ? s.dlgFilterMask : null);
        // v2.24.51：多模板组 / 等待消失 / 随机偏移写回
        a.setTplExtra(s.tplExtraCount() > 0 ? s.dlgTplExtra : null);
        a.setImgWaitGone(s.dlgWaitGone);
        a.setImgRandOffset(s.dlgRandOffset);
        a.setImgQuiet(!s.dlgShowDiag);
        if (s.cfgGatePkg != null) {
            s.dlgGatePkg = s.cfgGatePkg.getText().toString().trim();
        }
        a.setImgMatchMode(Math.max(0, Math.min(2, s.dlgMatchMode)));
        a.setImgGatePkg(s.dlgGatePkg != null && !s.dlgGatePkg.isEmpty()
                ? s.dlgGatePkg : null);
        a.setImgTplScales(s.dlgTplScales);
        if (s.dlgRegionFull || s.dlgRegion == null) {
            a.setX1(0);
            a.setY1(0);
            a.setX2(0);
            a.setY2(0);
        } else {
            a.setX1(s.dlgRegion[0]);
            a.setY1(s.dlgRegion[1]);
            a.setX2(s.dlgRegion[2]);
            a.setY2(s.dlgRegion[3]);
        }
        // 只有「坐标给变量」需要结果变量名，清掉避免残留
        if (a.getNodeAction() != 1) {
            a.setText2(null);
        }
    }
}

void applyFindNodeParams(Action a) {
    if (a.getType() == Action.ActionType.FIND_NODE) {
        a.setMatchType(s.dlgMatchType != null ? s.dlgMatchType : 0);
        a.setNodePath(s.dlgNodePath == null || s.dlgNodePath.isEmpty()
                ? null : s.dlgNodePath);
        a.setNodeSubText(s.dlgNodeSubText == null
                || s.dlgNodeSubText.isEmpty()
                ? null : s.dlgNodeSubText);
        a.setNodeSW(s.dlgSW != null ? s.dlgSW : 0);
        a.setNodeSH(s.dlgSH != null ? s.dlgSH : 0);
        a.setNodeAppWin(s.dlgAppWin != null ? s.dlgAppWin : 0);
        a.setNodeClickMode(s.dlgClickMode != null ? s.dlgClickMode : 0);
        if (s.dlgNodeProp != null) {
            a.setNodeProp(s.dlgNodeProp);
        }
        if (s.cfgRunCount != null) {
            try {
                int rc = Integer.parseInt(s.cfgRunCount.getText()
                        .toString().trim());
                // v2.24.43：-1=无限，其余夹 1~99（0 视为 1）
                a.setNodeRunCount(rc == -1 ? -1
                        : Math.max(1, Math.min(99, rc)));
            } catch (NumberFormatException ignored) {
    // G18: 静默吞异常改为留痕，线上问题可查
    android.util.Log.w("ZdjlIgnored", "FloatingService NumberFormatException: " + ignored);
}
        }
        if (s.dlgCacheMatch != null) {
            a.setNodeCacheMatch(s.dlgCacheMatch);
        }
        if (s.dlgAnchorDir != null) {
            a.setNodeAnchorDir(s.dlgAnchorDir);
        }
        if (s.cfgAnchorDist != null) {
            a.setNodeAnchorDist(Math.max(0,
                    s.parseIntOr(s.cfgAnchorDist, a.getNodeAnchorDist())));
        }
        if (s.cfgPressMs != null) {
            a.setNodePressMs(Math.max(0,
                    s.parseIntOr(s.cfgPressMs, a.getNodePressMs())));
        }
        if (s.cfgJitter != null) {
            a.setNodeJitter(Math.max(0,
                    s.parseIntOr(s.cfgJitter, a.getNodeJitter())));
        }
        if (s.cfgActDelay != null) {
            // v2.24.32：支持 "500" 或 "300~800"（区间每次随机取值）
            String dt = s.cfgActDelay.getText().toString().trim();
            int dMin = 0;
            int dMax = 0;
            try {
                int tilde = dt.indexOf('~');
                if (tilde < 0) {
                    tilde = dt.indexOf('-');
                }
                if (tilde > 0) {
                    dMin = Integer.parseInt(
                            dt.substring(0, tilde).trim());
                    dMax = Integer.parseInt(
                            dt.substring(tilde + 1).trim());
                } else if (!dt.isEmpty()) {
                    dMin = dMax = Integer.parseInt(dt);
                }
            } catch (NumberFormatException ignored) {
    // G18: 静默吞异常改为留痕，线上问题可查
    android.util.Log.w("ZdjlIgnored", "FloatingService NumberFormatException: " + ignored);
}
            if (dMin < 0) {
                dMin = 0;
            }
            if (dMax < dMin) {
                dMax = dMin;
            }
            a.setNodeActDelay(dMin);
            a.setNodeActDelayMax(dMax);
        }
        if (s.cfgDblGap != null) {
            // v2.24.43：支持 "100" 或 "200~500"（区间每次随机）
            String gt = s.cfgDblGap.getText().toString().trim();
            int dMin = a.getNodeDblGapMs() > 0
                    ? a.getNodeDblGapMs() : 100;
            int dMax = a.getNodeDblGapMax();
            try {
                int tilde = gt.indexOf('~');
                if (tilde < 0) {
                    tilde = gt.indexOf('-');
                }
                if (tilde > 0) {
                    dMin = Integer.parseInt(
                            gt.substring(0, tilde).trim());
                    dMax = Integer.parseInt(
                            gt.substring(tilde + 1).trim());
                } else if (!gt.isEmpty()) {
                    dMin = Integer.parseInt(gt);
                    dMax = 0;
                }
            } catch (NumberFormatException ignored) {
    // G18: 静默吞异常改为留痕，线上问题可查
    android.util.Log.w("ZdjlIgnored", "FloatingService NumberFormatException: " + ignored);
}
            if (dMax < dMin) {
                dMax = 0;
            }
            a.setNodeDblGapMs(Math.max(30, dMin));
            a.setNodeDblGapMax(Math.max(0, dMax));
        }
        if (s.cfgPressure != null) {
            a.setNodePressure(Math.max(0, Math.min(100,
                    s.parseIntOr(s.cfgPressure, a.getNodePressure()))));
        }
        if (s.cfgTouchSize != null) {
            a.setNodeTouchSize(Math.max(0, Math.min(100,
                    s.parseIntOr(s.cfgTouchSize, a.getNodeTouchSize()))));
        }
        if (s.cfgTapCount != null) {
            a.setNodeTapCount(Math.max(1, Math.min(5,
                    s.parseIntOr(s.cfgTapCount, a.getNodeTapCount()))));
        }
        a.setNodeAction(s.dlgNodeAction != null ? s.dlgNodeAction : 0);
        a.setClickOnly(s.dlgClickOnly != null ? s.dlgClickOnly : 0);
        // v2.16.9「节点位置」多字段写回（节点文字走 dlgMatchValue）
        if (s.dlgMatchValue != null) {
            a.setText(s.dlgMatchValue);
        }
        String nid = s.dlgNodeId == null ? "" : s.dlgNodeId.trim();
        a.setNodeIdRes(nid.isEmpty() ? null : nid);
        String ncls = s.dlgNodeClass == null ? "" : s.dlgNodeClass.trim();
        a.setNodeClass(ncls.isEmpty() ? null : ncls);
        String ndsc = s.dlgNodeDesc == null ? "" : s.dlgNodeDesc.trim();
        a.setNodeDesc(ndsc.isEmpty() ? null : ndsc);
        String npkg = s.dlgNodePkg == null ? "" : s.dlgNodePkg.trim();
        a.setNodePkg(npkg.isEmpty() ? null : npkg);
        a.setNodeDepth(s.dlgNodeDepth != null ? s.dlgNodeDepth : -1);
        if (s.dlgNodeIndex != null) {
            a.setNodeIndex(s.dlgNodeIndex);
        }
        if (s.cfgPollMs != null) {
            a.setPollMs(Math.max(0,
                    s.parseIntOr(s.cfgPollMs, 300)));
        }
        if (s.dlgRegionFull || s.dlgRegion == null) {
            a.setX1(0);
            a.setY1(0);
            a.setX2(0);
            a.setY2(0);
        } else {
            a.setX1(s.dlgRegion[0]);
            a.setY1(s.dlgRegion[1]);
            a.setX2(s.dlgRegion[2]);
            a.setY2(s.dlgRegion[3]);
        }
        // v2.22.0：自定义框选区域与控件区域分开存储
        if (s.dlgFrameRegion != null && s.dlgFrameRegion.length == 4) {
            a.setFrameX1(s.dlgFrameRegion[0]);
            a.setFrameY1(s.dlgFrameRegion[1]);
            a.setFrameX2(s.dlgFrameRegion[2]);
            a.setFrameY2(s.dlgFrameRegion[3]);
        } else {
            a.setFrameX1(0);
            a.setFrameY1(0);
            a.setFrameX2(0);
            a.setFrameY2(0);
        }
        a.setRegionSrc(s.dlgRegionFull ? 0
                : (s.dlgRegionSrc != null ? s.dlgRegionSrc : 0));
        // 点击/长按不需要结果变量名，清掉避免残留
        // v2.24.39：1/2/4 用 text2 存变量名，7/11 存目标任务名，均保留
        int naNow = a.getNodeAction();
        if (naNow != 1 && naNow != 2 && naNow != 4
                && naNow != 7 && naNow != 11 && naNow != 12) {
            a.setText2(null);
        }
    }
}

void applyMultiClickParams(Action a) {
    if (a.getType() == Action.ActionType.MULTI_CLICK) {
        if (s.cfgTapN != null) {
            a.setNodeTapCount(s.parseIntOr(s.cfgTapN,
                    a.getNodeTapCount()));
        }
        if (s.cfgTapN2 != null) {
            a.setNodeTapCountMax(s.parseIntOr(s.cfgTapN2,
                    a.getNodeTapCountMax()));
        }
        if (s.cfgTapGap != null) {
            a.setNodeDblGapMs(s.parseIntOr(s.cfgTapGap,
                    a.getNodeDblGapMs()));
        }
        if (s.cfgTapGap2 != null) {
            a.setNodeDblGapMax(s.parseIntOr(s.cfgTapGap2,
                    a.getNodeDblGapMax()));
        }
        String mcp = s.ptsTextCache == null ? "" : s.ptsTextCache.trim();
        a.setText(mcp.isEmpty() ? null : mcp);
        if (s.dlgMcStagger != null) {
            a.setOp(s.dlgMcStagger);
        }
        if (s.cfgMcGroups != null) {
            a.setTargetIndex(Math.max(1, Math.min(9, s.parseIntOr(
                    s.cfgMcGroups, Math.max(1, a.getTargetIndex())))));
        }
        if (s.cfgMcGroupGap != null) {
            a.setNodeIndex(s.parseIntOr(s.cfgMcGroupGap,
                    a.getNodeIndex()));
        }
        if (s.cfgMcPress != null) {
            a.setDuration(s.parseIntOr(s.cfgMcPress,
                    (int) Math.min(a.getDuration(),
                            Integer.MAX_VALUE)));
        }
        if (s.cfgMcPressMax != null) {
            a.setText3(String.valueOf(s.parseIntOr(s.cfgMcPressMax, 0)));
        }
    }
}

void buildCondEditor(LinearLayout card) {
    // 条件类型
    LinearLayout tRow = s.makeConfigRow("条件类型");
    TextView tVal = new TextView(s);
    tVal.setText(Action.COND_TYPES[s.cdType]);
    tVal.setTextColor(0xFF3D6BFB);
    tVal.setTextSize(12);
    tVal.setGravity(Gravity.CENTER);
    tVal.setBackground(s.boxBg());
    tVal.setPadding(s.dp(14), s.dp(7), s.dp(14), s.dp(7));
    tVal.setOnClickListener(v -> {
        s.cdMenu = 1;
        s.buildCondWindow();
    });
    tRow.addView(tVal);
    card.addView(tRow);

    switch (s.cdType) {
        case 1: {
            LinearLayout row = s.makeConfigRow("出现的文字");
            EditText et = s.cdEditText(s.cdText, v -> s.cdText = v);
            et.setHint("屏幕上出现的文字");
            row.addView(s.wrapWeight(et));
            card.addView(row);
            break;
        }
        case 2: {
            buildCondContains(card);
            break;
        }
        case 3: {
            buildCondRegex(card);
            break;
        }
        case 4: {
            LinearLayout row = s.makeConfigRow("本次执行最多运行次数");
            EditText et = s.cdNumEdit(s.cdNum != null && s.cdNum > 0
                    ? s.cdNum : 1, v -> s.cdNum = v);
            row.addView(s.wrapWeight(et));
            card.addView(row);
            break;
        }
        case 5: {
            LinearLayout row = s.makeConfigRow("运行概率(1-99%)");
            EditText et = s.cdNumEdit(s.cdNum != null && s.cdNum > 0
                    ? s.cdNum : 50, v -> s.cdNum = v);
            row.addView(s.wrapWeight(et));
            card.addView(row);
            break;
        }
        case 6: {
            LinearLayout row = s.makeConfigRow("时间 HH:mm");
            EditText et = s.cdEditText(s.cdText, v -> s.cdText = v);
            et.setHint("如 08:30，到点后才运行");
            row.addView(s.wrapWeight(et));
            card.addView(row);
            break;
        }
        case 7: {
            LinearLayout row = s.makeConfigRow("间隔秒数");
            EditText et = s.cdNumEdit(s.cdNum != null ? s.cdNum : 0,
                    v -> s.cdNum = v);
            row.addView(s.wrapWeight(et));
            card.addView(row);
            break;
        }
        case 8: {
            buildCondScript(card);
            break;
        }
        default:
            card.addView(s.makeHintText("不设条件：节点直接执行。"));
            break;
    }

    // 出现类条件：重复检查
    if (s.cdType == 1 || s.cdType == 2 || s.cdType == 3 || s.cdType == 8) {
        LinearLayout r1 = s.makeConfigRow("重复上限(0=无限)");
        EditText e1 = s.cdNumEdit(s.cdRetryLimit != null && s.cdRetryLimit > 0
                ? s.cdRetryLimit : 0, v -> s.cdRetryLimit = v);
        r1.addView(s.wrapWeight(e1));
        card.addView(r1);
        LinearLayout r2 = s.makeConfigRow("重复间隔(ms)");
        EditText e2 = s.cdNumEdit(s.cdRetryInterval != null
                && s.cdRetryInterval > 0 ? s.cdRetryInterval : 1000,
                v -> s.cdRetryInterval = v);
        r2.addView(s.wrapWeight(e2));
        card.addView(r2);
        card.addView(s.makeHintText(
                "未满足时每隔重复间隔再查一次；上限 0 表示一直重复检查"
                        + "直到条件满足。"));
    }

    // 图片/颜色/控件：限制区域
    if (s.cdType == 2 || s.cdType == 3 || s.cdType == 8) {
        LinearLayout crRow = s.makeConfigRow("限制区域");
        TextView crVal = new TextView(s);
        crVal.setText(s.cdRegion != null
                ? s.cdRegion[0] + "," + s.cdRegion[1] + "-"
                        + s.cdRegion[2] + "," + s.cdRegion[3]
                : "未设置 · 全屏查找");
        crVal.setTextColor(s.cdRegion != null ? 0xFF3D6BFB : 0x8A000000);
        crVal.setTextSize(12);
        crVal.setGravity(Gravity.CENTER);
        crVal.setBackground(s.boxBg());
        crVal.setPadding(s.dp(14), s.dp(7), s.dp(14), s.dp(7));
        crVal.setOnClickListener(v -> {
            s.cdMenu = 2;
            s.buildCondWindow();
        });
        crRow.addView(crVal);
        card.addView(crRow);
    }

    // 取消 / 确定
    card.addView(s.makeCondBtnRow());
}

void confirmNodeConfig() {
    Action a = s.configAction;
    if (a == null) {
        return;
    }
    try {
        if (s.cfgX1 != null && s.cfgY1 != null) {
            // 输入坐标模式：读输入框
            a.setX1(s.parseIntOr(s.cfgX1, a.getX1()));
            a.setY1(s.parseIntOr(s.cfgY1, a.getY1()));
        } else if (s.dlgX1 != null && s.dlgY1 != null) {
            // 坐标按钮模式：写回屏幕拾取的暂存值
            a.setX1(s.dlgX1);
            a.setY1(s.dlgY1);
        }
        if (a.getType() == Action.ActionType.SWIPE) {
            if (s.cfgX2 != null && s.cfgY2 != null) {
                a.setX2(s.parseIntOr(s.cfgX2, a.getX2()));
                a.setY2(s.parseIntOr(s.cfgY2, a.getY2()));
            } else if (s.dlgX2 != null && s.dlgY2 != null) {
                a.setX2(s.dlgX2);
                a.setY2(s.dlgY2);
            }
        }
        // v2.26.7 INPUT 的间隔支持区间（50~150），由专用逻辑写回，此处跳过
        if (s.cfgDuration != null
                && a.getType() != Action.ActionType.INPUT) {
            a.setDuration(s.parseLongOr(s.cfgDuration, a.getDuration()));
        }
        // v2.32.2 坐标点击增强写回：力度/连击/多点/偏移/长按变量时长
        if (a.getType() == Action.ActionType.CLICK
                || a.getType() == Action.ActionType.SHELL_CLICK) {
            if (s.dlgPressure != null) {
                a.setNodePressure(s.dlgPressure);
            }
            if (s.cfgTapN != null) {
                a.setNodeTapCount(s.parseIntOr(s.cfgTapN,
                        a.getNodeTapCount()));
            }
            if (s.cfgTapN2 != null) {
                // v2.33.8 连击次数上限（0=固定次数）
                a.setNodeTapCountMax(s.parseIntOr(s.cfgTapN2,
                        a.getNodeTapCountMax()));
            }
            if (s.cfgTapGap != null) {
                a.setNodeDblGapMs(s.parseIntOr(s.cfgTapGap,
                        a.getNodeDblGapMs()));
            }
            if (s.cfgTapGap2 != null) {
                a.setNodeDblGapMax(s.parseIntOr(s.cfgTapGap2,
                        a.getNodeDblGapMax()));
            }
            {
                // v2.34.4 按点击模式写回：单点=清除多点串（引擎以 text
                // 是否含逗号判多点多点），多点=以行编辑结果为准
                String mp = s.ptsTextCache == null ? "" : s.ptsTextCache.trim();
                if (s.dlgClickMulti != null && s.dlgClickMulti == 0) {
                    a.setText(null);
                } else {
                    a.setText(mp.isEmpty() ? null : mp);
                }
            }
            if (s.dlgMultiRand != null) {
                a.setText2(s.dlgMultiRand == 1 ? "rand" : "");
            }
            // v2.34.2 点击链写回：仅多点模式保留，单点模式清除
            a.setNodeChain(s.dlgClickMulti != null && s.dlgClickMulti == 1
                    && !s.chainPts.isEmpty() ? s.chainToJson() : null);
            if (s.cfgDx != null) {
                a.setNodeActDelay(s.parseIntOr(s.cfgDx,
                        a.getNodeActDelay()));
            }
            if (s.cfgDy != null) {
                a.setNodeActDelayMax(s.parseIntOr(s.cfgDy,
                        a.getNodeActDelayMax()));
            }
            // v2.32.8 手势坐标校准写回（全局 prefs，百分比整数）
            if (s.cfgGsX != null && s.cfgGsY != null) {
                try {
                    float sx = Integer.parseInt(
                            s.cfgGsX.getText().toString().trim()) / 100f;
                    float sy = Integer.parseInt(
                            s.cfgGsY.getText().toString().trim()) / 100f;
                    Prefs.of(s, Prefs.SETTINGS)
                            .edit()
                            .putFloat("gesture_scale_x", sx)
                            .putFloat("gesture_scale_y", sy)
                            .apply();
                } catch (NumberFormatException ignored) {
        // G18: 静默吞异常改为留痕，线上问题可查
        android.util.Log.w("ZdjlIgnored", "FloatingService NumberFormatException: " + ignored);
    }
            }
        }
        if (a.getType() == Action.ActionType.LONG_CLICK
                && s.cfgLcDur != null) {
            String le = s.cfgLcDur.getText().toString().trim();
            a.setText(le);
        }
        if (s.cfgText != null) {
            String t = s.textOr(s.cfgText, a.getText());
            a.setText(t);
        }
        if (s.cfgText2 != null) {
            String t2 = s.textOr(s.cfgText2, a.getText2());
            a.setText2(t2);
        }
        if (s.cfgOpSpinner != null) {
            if (a.getType() == Action.ActionType.LIST_OP) {
                a.setOp(Action.uiToEngineOp(Action.LIST_UI_OP_MAP,
                        s.cfgOpSpinner.getSelectedItemPosition()));
            } else if (a.getType() == Action.ActionType.DICT_OP) {
                a.setOp(Action.uiToEngineOp(Action.DICT_OP_MAP,
                        s.cfgOpSpinner.getSelectedItemPosition()));
            } else {
                a.setOp(s.cfgOpSpinner.getSelectedItemPosition());
            }
        }
        if (s.cfgTargetSpinner != null) {
            a.setTargetIndex(s.cfgTargetSpinner.getSelectedItemPosition());
        }
        if (s.cfgFailSpinner != null) {
            a.setX1(s.cfgFailSpinner.getSelectedItemPosition());
        }
        // v2.34.8 多指点击写回：连击区间 + 手指坐标行
        // v2.35.0 列表操作：键/行列 写回 pickList
        // v2.35.14 Excel：行列/行号/查找条件 同样存 pickList
        if ((a.getType() == Action.ActionType.LIST_OP
                || a.getType() == Action.ActionType.EXCEL_OP)
                && s.cfgListKey != null) {
            a.setPickList(s.textOr(s.cfgListKey, a.getPickList()));
        }
        // v2.35.0 变量快照：名单写回 text3
        if (a.getType() == Action.ActionType.VAR_SNAPSHOT
                && s.cfgText3 != null) {
            a.setText3(s.textOr(s.cfgText3, a.getText3()));
        }
        // v2.35.12 发通知：按钮定义写回 text3
        if (a.getType() == Action.ActionType.NOTIFY_SEND && s.cfgText3 != null) {
            a.setText3(s.textOr(s.cfgText3, a.getText3()));
        }
        // v2.35.14 Excel 工作表写回 text3
        if (a.getType() == Action.ActionType.EXCEL_OP && s.cfgText3 != null) {
            a.setText3(s.textOr(s.cfgText3, a.getText3()));
        }
        // v2.35.15 Excel 节点确定时记录手填路径进历史
        if (a.getType() == Action.ActionType.EXCEL_OP
                && s.cfgText != null) {
            s.recordExcelFile(s.textOr(s.cfgText, a.getText()));
        }
        // v2.35.15 Excel 行/列双框合并回 pickList
        if (a.getType() == Action.ActionType.EXCEL_OP
                && s.cfgExcelRow != null && s.cfgExcelCol != null) {
            String rr = s.textOr(s.cfgExcelRow, "");
            String cc = s.textOr(s.cfgExcelCol, "");
            a.setPickList(rr.trim() + "," + cc.trim());
        }
        applyMultiClickParams(a);
        // v2.25.5 Shell 执行方式三按钮写回 op（cfgOpSpinner 为 null 不冲突）
        if (a.getType() == Action.ActionType.SHELL_CMD
                && s.dlgShellMode >= 0) {
            a.setOp(s.dlgShellMode);
        }
        // v2.25.6 输出写入两按钮写回 targetIndex
        if (a.getType() == Action.ActionType.SHELL_CMD && s.dlgShellAppend >= 0) {
            a.setTargetIndex(s.dlgShellAppend);
        }
        // v2.25.7/v2.25.8 启停节点：op=动作 targetIndex=执行通道
        if (a.getType() == Action.ActionType.LAUNCH_APP) {
            if (s.dlgLaunchAction >= 0) {
                a.setOp(s.dlgLaunchAction);
            }
            if (s.dlgLaunchMode >= 0) {
                a.setTargetIndex(s.dlgLaunchMode);
            }
        }
        // v2.25.10 文字输入：选项位=追加+回车*2；间隔=duration；重试=x2
        // v2.26.7 间隔支持区间（如 50~150）：区间存 text2，duration 存下限
        if (a.getType() == Action.ActionType.INPUT) {
            if (s.dlgInputMethod >= 0) {
                a.setOp(s.dlgInputMethod);
            }
            String durRaw = s.cfgDuration != null
                    ? s.textOr(s.cfgDuration, "").trim() : "";
            if (durRaw.matches("\\d+\\s*[~\\-]\\s*\\d+")) {
                long lo = Long.parseLong(durRaw.split("[~\\-]")[0].trim());
                a.setText2(durRaw);
                a.setDuration(Math.max(0, lo));
            } else if (durRaw.matches("\\d+")) {
                a.setDuration(Long.parseLong(durRaw));
                a.setText2("");
            }
            int srcW = Math.max(0, s.dlgInputSrc);
            if (srcW > 2) {
                srcW = 0;
            }
            int opts = Math.max(0, s.dlgInputAppend)
                    + 2 * Math.max(0, s.dlgInputEnter)
                    + (srcW << 2)
                    + (((Math.max(0, s.dlgFileRead) & 7)) << 4);
            a.setTargetIndex(opts);
            // v2.29.4 文件模式：text2 存行号（仅「指定行」），其余读取方式清空避免与间隔冲突
            if (s.dlgInputMethod == 3) {
                if (s.dlgFileRead == 4 && s.frNumRef != null) {
                    a.setText2(s.textOr(s.frNumRef, "").trim());
                } else {
                    a.setText2("");
                }
            }
            // v2.30.2 行过滤写回 pickList（INPUT 未占用该字段）
            a.setPickList(s.frFilterRef != null
                    ? s.textOr(s.frFilterRef, "").trim() : "");
            int srcN = Math.max(0, s.dlgInputSrc);
            // v2.28.1 列表模式：把条目合并为每行一条写入文字
            if ((srcN == 1 || srcN == 2) && s.dlgInputList != null) {
                StringBuilder sb = new StringBuilder();
                for (int li = 0; li < s.dlgInputList.size(); li++) {
                    if (li > 0) {
                        sb.append('\n');
                    }
                    sb.append(s.dlgInputList.get(li));
                }
                a.setText(sb.toString());
            } else if (srcN == 0 && s.cfgText != null) {
                String t = s.textOr(s.cfgText, "").trim();
                if (!t.isEmpty()) {
                    s.saveRecentInput(t);
                }
            }
            // v2.26.9 目标位置写回 text3 前缀：#n@ / #last@ / 无前缀
            if (s.cfgText3 != null && s.dlgTargetPick >= 0) {
                String t3 = s.textOr(s.cfgText3,
                        a.getText3() == null ? "" : a.getText3()).trim();
                String t3clean = t3;
                if (t3clean.matches("#\\d+@.*")) {
                    t3clean = t3clean.substring(t3clean.indexOf('@') + 1);
                } else if (t3clean.startsWith("#last@")) {
                    t3clean = t3clean.substring(6);
                }
                // v2.27.2：n 填了数字（>0）优先 → 第 n 个；否则按按钮（首个/最后一个）
                String pre = "";
                String nStr = s.cfgTargetN != null
                        ? s.cfgTargetN.getText().toString().trim() : "";
                if (nStr.matches("\\d+") && Integer.parseInt(nStr) > 0) {
                    pre = "#" + Integer.parseInt(nStr) + "@";
                } else if (s.dlgTargetPick == 2) {
                    pre = "#last@";
                }
                a.setText3(pre + t3clean);
            }
            if (s.cfgX2 != null) {
                a.setX2(Math.max(0,
                        s.parseIntOr(s.cfgX2, 0)));
            }
        }
        // v2.10.0 新节点写回
        Action.ActionType at = a.getType();
        // v2.24.92 变量增强节点的第三文本写回
        if (s.cfgText3 != null && (at == Action.ActionType.JSON_GET
                || at == Action.ActionType.REGEX_GET
                || at == Action.ActionType.STR_OP
                || at == Action.ActionType.RANDOM_VAR)) {
            a.setText3(s.textOr(s.cfgText3, a.getText3()));
        }
        if (at == Action.ActionType.WAIT_COND
                || at == Action.ActionType.RANDOM_CLICK) {
            if (s.cfgX2 != null && s.cfgY2 != null) {
                a.setX2(s.parseIntOr(s.cfgX2, a.getX2()));
                a.setY2(s.parseIntOr(s.cfgY2, a.getY2()));
            }
            if (at == Action.ActionType.WAIT_COND && s.cfgSimilarity != null) {
                a.setSimilarity(Math.max(0,
                        s.parseIntOr(s.cfgSimilarity, a.getSimilarity())));
            }
        }
        if (at == Action.ActionType.RANDOM_WAIT && s.cfgX1 != null) {
            a.setX1(s.parseIntOr(s.cfgX1, a.getX1()));
        }
        if (at == Action.ActionType.HTTP && s.cfgText3 != null) {
            String b = s.textOr(s.cfgText3, a.getBody());
            a.setBody(b);
        }
        // v2.15.0：LIST_OP 分隔符 / OCR 提取结果变量 共用 text3
        if ((at == Action.ActionType.LIST_OP
                || at == Action.ActionType.OCR_TEXT) && s.cfgText3 != null) {
            a.setText3(s.textOr(s.cfgText3, a.getText3()));
        }
        if (at == Action.ActionType.NOTIFY_SEND && s.cfgNodeIndex != null) {
            a.setNodeIndex(s.parseIntOr(s.cfgNodeIndex, a.getNodeIndex()));
        }
        if (at == Action.ActionType.LIST_OP && s.cfgNodeIndex != null) {
            a.setNodeIndex(Math.max(1,
                    s.parseIntOr(s.cfgNodeIndex, Math.max(1, a.getNodeIndex()))));
        }
        // v2.15.2 等待节点随机延迟：x1=最小，duration=最大；关掉开关清最小值
        if (at == Action.ActionType.WAIT) {
            if (s.dlgWaitRandom != null && s.dlgWaitRandom == 1) {
                int min = s.cfgWaitMin != null
                        ? Math.max(0, s.parseIntOr(s.cfgWaitMin, Math.max(0, a.getX1())))
                        : Math.max(0, a.getX1());
                if (s.cfgDuration != null) {
                    long max = s.parseLongOr(s.cfgDuration, a.getDuration());
                    a.setDuration(Math.max(max, min));
                }
                a.setX1(min);
            } else {
                a.setX1(0);
            }
        }
        // 运行条件已由独立「运行条件」弹窗直接写回 configAction
        applyFindNodeParams(a);
        applyFindImageParams(a);
        applyOcrParams(a);
        applyOcrFindParams(a);
        applyFindColorParams(a);
    } catch (NumberFormatException e) {
        s.toast("参数格式不对");
        return;
    }
    if (!s.pendingHookStack.isEmpty()) {
        // 监听子动作编辑完成：写回父节点（或上层钩子）钩子槽位，回到上层配置
        Action hook = s.configAction;
        Object[] fr = s.pendingHookStack.pop();
        Action parent = (Action) fr[0];
        int pIdx = (Integer) fr[1];
        int slot = (Integer) fr[2];
        // 关键：写回父级监听槽位（嵌套时父级是上层钩子）
        parent.setListenHook(slot, hook);
        s.removeNodeConfigOverlayOnly();
        s.configAction = parent;
        s.configIndex = pIdx;
        s.persistEditScript("已更新监听动作");
        s.renderEditNodes();
        buildNodeConfigDialog();
        return;
    }
    s.closeNodeConfig();
    s.persistEditScript("已更新节点参数");
    s.renderEditNodes();
}

void showImageFilterChooser() {
    if (s.cfgParamBox == null || s.configAction == null) {
        return;
    }
    // v2.24.62：整窗重建（隐藏「监听动作」入口行），再填子页内容
    if (!s.dlgSubPageFilter) {
        s.dlgSubPageFilter = true;
        buildNodeConfigDialog();
    }
    s.cfgParamBox.removeAllViews();

    // 滤镜效果预览：模板按当前配置处理后实时显示
    View preview = s.makeFilterPreview();
    if (preview != null) {
        s.cfgParamBox.addView(preview);
    }

    // ========== v2.24.62 滤镜子页分组排版 ==========
    LinearLayout gFilter = s.nodeGroup("滤镜参数",
            "降噪 · 对比度 · 反色 · 通道 · 边缘", s.filterGrpOpen, 0);

    // 降噪/模糊 + 颜色通道（双列按钮）
    int dn = s.dlgFilterDenoise != null ? s.dlgFilterDenoise : 0;
    int ch = s.dlgFilterChannel != null ? s.dlgFilterChannel : 0;
    LinearLayout dnRow = new LinearLayout(s);
    dnRow.setOrientation(LinearLayout.HORIZONTAL);
    dnRow.setGravity(Gravity.CENTER_VERTICAL);
    dnRow.setPadding(0, s.dp(8), 0, s.dp(8));
    dnRow.addView(s.makeInlineLabel("降噪", 0));
    TextView dBtn = new TextView(s);
    dBtn.setText(s.FILTER_DENOISE_MODES[Math.max(0, Math.min(2, dn))]);
    dBtn.setTextColor(0xDE000000);
    dBtn.setTextSize(12);
    dBtn.setGravity(Gravity.CENTER);
    dBtn.setBackground(s.boxBg());
    dBtn.setPadding(s.dp(12), s.dp(7), s.dp(12), s.dp(7));
    dBtn.setOnClickListener(v -> {
        int cur = s.dlgFilterDenoise != null ? s.dlgFilterDenoise : 0;
        s.dlgFilterDenoise = (cur + 1) % 3;
        showImageFilterChooser();
    });
    dnRow.addView(dBtn);
    dnRow.addView(s.makeInlineLabel("通道", 12));
    TextView chBtn = new TextView(s);
    chBtn.setText(ImageFilter.CHANNEL_NAMES[Math.max(0, Math.min(3, ch))]);
    chBtn.setTextColor(0xDE000000);
    chBtn.setTextSize(12);
    chBtn.setGravity(Gravity.CENTER);
    chBtn.setBackground(s.boxBg());
    chBtn.setPadding(s.dp(12), s.dp(7), s.dp(12), s.dp(7));
    chBtn.setOnClickListener(v -> {
        int cur = s.dlgFilterChannel != null ? s.dlgFilterChannel : 0;
        s.dlgFilterChannel = (cur + 1) % 4;
        showImageFilterChooser();
    });
    dnRow.addView(chBtn);
    gFilter.addView(dnRow);

    // 反色 + 多尺度（双列）
    LinearLayout isRow = new LinearLayout(s);
    isRow.setOrientation(LinearLayout.HORIZONTAL);
    isRow.setGravity(Gravity.CENTER_VERTICAL);
    isRow.setPadding(0, s.dp(8), 0, s.dp(8));
    isRow.addView(s.makeInlineLabel("反色", 0));
    TextView iBtn = s.makeToggleBtn(s.dlgFilterInvert != null && s.dlgFilterInvert,
            "开", "关");
    iBtn.setOnClickListener(v -> {
        s.dlgFilterInvert = !(s.dlgFilterInvert != null && s.dlgFilterInvert);
        showImageFilterChooser();
    });
    isRow.addView(iBtn);
    isRow.addView(s.makeInlineLabel("多尺度", 12));
    TextView sBtn = s.makeToggleBtn(s.dlgFilterMultiScale, "开", "关");
    sBtn.setOnClickListener(v -> {
        s.dlgFilterMultiScale = !s.dlgFilterMultiScale;
        showImageFilterChooser();
    });
    isRow.addView(sBtn);
    gFilter.addView(isRow);

    // 边缘提取（长段滤镜说明收进 ⓘ）
    LinearLayout eRow = s.makeConfigRow("边缘提取(Sobel)");
    TextView eBtn = s.makeToggleBtn(s.dlgFilterEdge, "开", "关");
    eBtn.setOnClickListener(v -> {
        s.dlgFilterEdge = !s.dlgFilterEdge;
        showImageFilterChooser();
    });
    eRow.addView(eBtn);
    eRow.addView(s.makeHelpBtn(
            "滤镜说明：\n\n降噪：轻度/强力平滑噪点。\n\n对比度：-100~100 增强目标与背景区分。\n\n"
                    + "反色：亮度反转（深底浅图场景）。\n\n多尺度：0.8~1.2 缩放模板重试，"
                    + "抗分辨率差异。\n\n通道：灰度撞色时换单通道区分。\n\n"
                    + "边缘：只比轮廓不比颜色（适合配色不同的同款图标）。"
                    + "\n\n开得越多越抗干扰，但也会损失细节。"));
    gFilter.addView(eRow);

    // 对比度（滑杆 -100~100，0=不增强）
    gFilter.addView(s.makeSliderRow("对比度", -100, 100,
            s.dlgFilterContrast != null ? s.dlgFilterContrast : 0,
            false, ImageFilter.DEFAULT_CONTRAST,
            v -> s.dlgFilterContrast = v));

    // 二值化阈值（滑杆 0~255，开关切换 -1=关）
    gFilter.addView(s.makeSliderRow("二值化", 0, 255,
            s.dlgFilterThreshold != null ? s.dlgFilterThreshold : -1,
            true, ImageFilter.DEFAULT_BIN_THRESHOLD,
            v -> s.dlgFilterThreshold = v));

    // 灰度容差带（下限/上限滑杆，lo=-1 关）
    int blo = s.dlgFilterBandLo != null ? s.dlgFilterBandLo : -1;
    int bhi = s.dlgFilterBandHi != null ? s.dlgFilterBandHi : -1;
    gFilter.addView(s.makeSliderRow("容差带下限", 0, 255, blo,
            true, 100, v -> s.dlgFilterBandLo = v));
    if (blo >= 0) {
        gFilter.addView(s.makeSliderRow("容差带上限", 0, 255,
                bhi >= 0 ? bhi : 255, false, 255,
                v -> s.dlgFilterBandHi = v));
    }

    // 屏蔽区域（动态内容涂抹）
    LinearLayout gMask = s.nodeGroup("屏蔽区域",
            s.dlgFilterMask != null && !s.dlgFilterMask.trim().isEmpty()
                    ? "已设 " + ImageFilter.Config.parseMaskRects(
                    s.dlgFilterMask).length + " 块" : "未设置",
            s.filterGrpOpen, 1);
    LinearLayout mRow = s.makeConfigRow("模板屏蔽(可多个;分隔)");
    s.cfgFilterMask = s.makeTextEdit(s.dlgFilterMask != null ? s.dlgFilterMask : "");
    s.cfgFilterMask.setHint("如 10,0,50,20;0,60,80,25");
    mRow.addView(s.wrapWeight(s.cfgFilterMask));
    TextView paintBtn = new TextView(s);
    paintBtn.setText("涂抹");
    paintBtn.setTextColor(0xFF3D6BFB);
    paintBtn.setTextSize(12);
    paintBtn.setGravity(Gravity.CENTER);
    paintBtn.setBackground(s.boxBg());
    paintBtn.setPadding(s.dp(14), s.dp(7), s.dp(14), s.dp(7));
    paintBtn.setOnClickListener(v -> {
        s.removeNodeConfigOverlayOnly();
        s.stashPanel();
        s.showMaskPainter();
    });
    mRow.addView(paintBtn);
    mRow.addView(s.makeHelpBtn(
            "屏蔽：模板里的动态内容（时间/计数/红点）框成矩形，"
                    + "匹配时置中性灰不参与区分。点「涂抹」在模板上直接框选，"
                    + "支持多个，坐标相对模板左上。"));
    gMask.addView(mRow);

    TextView done = s.makeMenuRow("完成");
    done.setOnClickListener(v -> {
        s.dlgSubPageFilter = false;
        buildNodeConfigDialog();
    });
    s.cfgParamBox.addView(done);
}

void testNodeMatch() {
    ZdjlAccessibilityService svc = ZdjlAccessibilityService.get();
    if (svc == null) {
        s.toast("无障碍服务未连接");
        return;
    }
    // 测试期间隐藏配置窗口与主面板，避免遮挡目标控件
    s.removeNodeConfigOverlayOnly();
    s.stashPanel();
    s.mainHandler.postDelayed(() -> {
        int[] reg = s.dlgRegionFull ? null
                : (s.dlgRegionSrc != null && s.dlgRegionSrc == 1
                        && s.dlgFrameRegion != null
                        ? s.dlgFrameRegion : s.dlgRegion);
        String result;
        java.util.List<android.view.accessibility
                .AccessibilityNodeInfo> found = null;
        try {
            java.util.List<android.view.accessibility
                    .AccessibilityNodeInfo> nodes = svc.findNodesMulti(
                    s.dlgMatchType,
                    s.dlgMatchValue == null ? "" : s.dlgMatchValue,
                    s.dlgNodeId == null ? "" : s.dlgNodeId,
                    s.dlgNodeClass == null ? "" : s.dlgNodeClass,
                    s.dlgNodeDesc == null ? "" : s.dlgNodeDesc,
                    s.dlgNodePkg == null ? "" : s.dlgNodePkg,
                    s.dlgNodeDepth == null ? -1 : s.dlgNodeDepth,
                    reg, s.dlgClickOnly != null && s.dlgClickOnly == 1,
                        s.dlgNodePath == null ? "" : s.dlgNodePath,
                        s.dlgNodeSubText == null ? "" : s.dlgNodeSubText,
                        s.dlgSW != null ? s.dlgSW : 0,
                        s.dlgSH != null ? s.dlgSH : 0,
                        s.dlgAppWin != null && s.dlgAppWin == 1);
            found = nodes;
            if (nodes.isEmpty() && reg != null) {
                // 与运行侧一致：区域内找不到时全屏回退取最近
                java.util.List<android.view.accessibility
                        .AccessibilityNodeInfo> full =
                        svc.findNodesMulti(s.dlgMatchType,
                                s.dlgMatchValue == null ? "" : s.dlgMatchValue,
                                s.dlgNodeId == null ? "" : s.dlgNodeId,
                                s.dlgNodeClass == null ? "" : s.dlgNodeClass,
                                s.dlgNodeDesc == null ? "" : s.dlgNodeDesc,
                                s.dlgNodePkg == null ? "" : s.dlgNodePkg,
                                s.dlgNodeDepth == null ? -1 : s.dlgNodeDepth,
                                null,
                                s.dlgClickOnly != null && s.dlgClickOnly == 1,
                        s.dlgNodePath == null ? "" : s.dlgNodePath,
                        s.dlgNodeSubText == null ? "" : s.dlgNodeSubText,
                        s.dlgSW != null ? s.dlgSW : 0,
                        s.dlgSH != null ? s.dlgSH : 0,
                        s.dlgAppWin != null && s.dlgAppWin == 1);
                if (!full.isEmpty()) {
                    android.graphics.Rect fr = new android.graphics.Rect();
                    final float cx = (reg[0] + reg[2]) / 2f;
                    final float cy = (reg[1] + reg[3]) / 2f;
                    android.view.accessibility.AccessibilityNodeInfo best =
                            full.get(0);
                    float bestD = Float.MAX_VALUE;
                    for (android.view.accessibility.AccessibilityNodeInfo n
                            : full) {
                        android.graphics.Rect nr = new android.graphics.Rect();
                        n.getBoundsInScreen(nr);
                        float d = (nr.exactCenterX() - cx)
                                * (nr.exactCenterX() - cx)
                                + (nr.exactCenterY() - cy)
                                * (nr.exactCenterY() - cy);
                        if (d < bestD) {
                            bestD = d;
                            best = n;
                        }
                    }
                    best.getBoundsInScreen(fr);
                    result = "区域内未找到；全屏找到 " + full.size()
                            + " 个（运行时自动取最近），最近在 " + fr.left
                            + "," + fr.top + "-" + fr.right + "," + fr.bottom;
                } else {
                    result = "未找到控件（全屏也没有）";
                }
            } else if (nodes.isEmpty()) {
                result = "未找到控件";
            } else {
                android.graphics.Rect fr = new android.graphics.Rect();
                nodes.get(0).getBoundsInScreen(fr);
                result = "找到 " + nodes.size() + " 个，第1个在 "
                        + fr.left + "," + fr.top + "-" + fr.right
                        + "," + fr.bottom;
            }
        } catch (Exception ex) {
            result = "测试异常：" + ex.getMessage();
        }
        String msg = "测试匹配：" + result;
        // v2.24.0：把命中的控件画在屏幕上 3 秒，序号标注（绿=将选中的）
        java.util.List<android.graphics.Rect> boxes =
                new java.util.ArrayList<>();
        int hi = 0;
        if (found != null) {
            if (!found.isEmpty()) {
                for (android.view.accessibility.AccessibilityNodeInfo n
                        : found) {
                    android.graphics.Rect nr = new android.graphics.Rect();
                    n.getBoundsInScreen(nr);
                    if (!nr.isEmpty()) {
                        boxes.add(new android.graphics.Rect(nr));
                    }
                }
            } else if (reg != null) {
                // 全屏回退路径：画全屏命中的框
                java.util.List<android.view.accessibility
                        .AccessibilityNodeInfo> full =
                        svc.findNodesMulti(s.dlgMatchType,
                                s.dlgMatchValue == null ? "" : s.dlgMatchValue,
                                s.dlgNodeId == null ? "" : s.dlgNodeId,
                                s.dlgNodeClass == null ? "" : s.dlgNodeClass,
                                s.dlgNodeDesc == null ? "" : s.dlgNodeDesc,
                                s.dlgNodePkg == null ? "" : s.dlgNodePkg,
                                s.dlgNodeDepth == null ? -1 : s.dlgNodeDepth,
                                null,
                                s.dlgClickOnly != null && s.dlgClickOnly == 1,
                        s.dlgNodePath == null ? "" : s.dlgNodePath,
                        s.dlgNodeSubText == null ? "" : s.dlgNodeSubText,
                        s.dlgSW != null ? s.dlgSW : 0,
                        s.dlgSH != null ? s.dlgSH : 0,
                        s.dlgAppWin != null && s.dlgAppWin == 1);
                final float cx = (reg[0] + reg[2]) / 2f;
                final float cy = (reg[1] + reg[3]) / 2f;
                float bestD = Float.MAX_VALUE;
                for (int i = 0; i < full.size(); i++) {
                    android.graphics.Rect nr = new android.graphics.Rect();
                    full.get(i).getBoundsInScreen(nr);
                    if (nr.isEmpty()) {
                        continue;
                    }
                    boxes.add(new android.graphics.Rect(nr));
                    float d = (nr.exactCenterX() - cx)
                            * (nr.exactCenterX() - cx)
                            + (nr.exactCenterY() - cy)
                            * (nr.exactCenterY() - cy);
                    if (d < bestD) {
                        bestD = d;
                        hi = boxes.size() - 1;
                    }
                }
            }
        }
        final int hiIdx = hi;
        s.mainHandler.postDelayed(() -> {
            s.unstashPanel();
            buildNodeConfigDialog();
            s.toast(msg);
        }, 5000);
        if (!boxes.isEmpty()) {
            s.mainHandler.postDelayed(() ->
                    s.showMatchPreview(boxes, hiIdx), 250);
        }
    }, 200);
}

void buildNodeConfigDialog() {
    if (s.configAction == null) {
        return;
    }
    FrameLayout root = s.ensureAddDialogWindow();
    if (root == null) {
        return;
    }
    root.removeAllViews();

    Action a = s.configAction;
    LinearLayout card = new LinearLayout(s);
    card.setOrientation(LinearLayout.VERTICAL);
    card.setPadding(s.dp(16), s.dp(14), s.dp(16), s.dp(14));
    GradientDrawable cardBg = new GradientDrawable();
    cardBg.setCornerRadius(s.dp(14));
    cardBg.setColor(0xFFFFFFFF);
    card.setBackground(cardBg);
    // 拦截点击（避免透传到窗口根的"点空白关闭"）+ 抢初始焦点防自动弹键盘
    card.setClickable(true);
    card.setFocusable(true);
    card.setFocusableInTouchMode(true);
    card.requestFocus();

    TextView title = new TextView(s);
    title.setText(a.getType().getLabel() + " 配置");
    title.setTextColor(0xDE000000);
    title.setTextSize(15);
    title.setGravity(Gravity.CENTER);
    title.setPadding(0, 0, 0, s.dp(10));
    // v2.37.50：「使用说明」从参数区行按钮改为标题右上角「?」圆形图标按钮
    android.widget.FrameLayout titleBar = new android.widget.FrameLayout(s);
    FrameLayout.LayoutParams titleLp = new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT);
    titleLp.rightMargin = s.dp(36); // 给右上角图标让位，标题视觉仍居中
    titleBar.addView(title, titleLp);
    FrameLayout.LayoutParams helpLp = new FrameLayout.LayoutParams(
            s.dp(28), s.dp(28), Gravity.TOP | Gravity.END);
    helpLp.topMargin = s.dp(-2);
    titleBar.addView(s.makeHelpIconBtn(), helpLp);
    card.addView(titleBar);

    // v2.22.6：「执行条件」行已移除，入口并入「监听动作」窗口（功能类似合并）

    // v2.24.26：编辑监听子动作时顶部显示「动作类型」，点击可原地切换（照官方编辑动作）
    if (!s.pendingHookStack.isEmpty()) {
        LinearLayout typeRow = s.makeConfigRow("动作类型");
        TextView typeVal = new TextView(s);
        typeVal.setText(a.getType().getLabel());
        typeVal.setTextColor(0xFF3D6BFB);
        typeVal.setTextSize(12);
        typeVal.setGravity(Gravity.CENTER);
        typeVal.setBackground(s.boxBg());
        typeVal.setPadding(s.dp(14), s.dp(7), s.dp(14), s.dp(7));
        typeVal.setOnClickListener(v -> s.showHookTypePicker());
        typeRow.addView(typeVal);
        card.addView(typeRow);
    }

    // 监听动作（入口行，独立弹窗编辑；v2.24.62 滤镜子页隐藏）
    if (!s.dlgSubPageFilter) {
    LinearLayout lsRow = s.makeConfigRow("监听动作");
    TextView lsVal = new TextView(s);
    lsVal.setText(s.configAction.listenCount() > 0
            ? "已设置 " + s.configAction.listenCount() + " 个" : "未设置");
    lsVal.setTextColor(s.configAction.listenCount() > 0
            ? 0xFF3D6BFB : 0x8A000000);
    lsVal.setTextSize(12);
    lsVal.setGravity(Gravity.CENTER);
    lsVal.setBackground(s.boxBg());
    lsVal.setPadding(s.dp(14), s.dp(7), s.dp(14), s.dp(7));
    lsVal.setOnClickListener(v -> s.openListenWindow());
    lsRow.addView(lsVal);
    card.addView(lsRow);
    s.cfgListenRowView = lsRow;
    } else {
        s.cfgListenRowView = null;
    }

    // 参数区（v2.28.2 包一层滚动：列表编辑等动态行不再被面板高度截断）
    s.cfgParamBox = new LinearLayout(s);
    s.cfgParamBox.setOrientation(LinearLayout.VERTICAL);
    android.widget.ScrollView cfgScroll = new ScrollView(s);
    cfgScroll.setVerticalScrollBarEnabled(false);
    cfgScroll.addView(s.cfgParamBox, new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT));
    card.addView(cfgScroll);
    s.fillConfigParams(a);

    // v2.24.94 「{{}}」插入变量按钮：点选后插入最后聚焦的参数输入框
    TextView insertVar = new TextView(s);
    insertVar.setText("{{  插入变量  }}");
    insertVar.setTextColor(0xFF3D6BFB);
    insertVar.setTextSize(12);
    insertVar.setTypeface(null, android.graphics.Typeface.BOLD);
    insertVar.setGravity(Gravity.CENTER);
    insertVar.setHeight(s.dp(30));
    insertVar.setBackground(s.boxBg());
    LinearLayout.LayoutParams insertLp = new LinearLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, s.dp(30));
    insertLp.topMargin = s.dp(10);
    insertVar.setLayoutParams(insertLp);
    insertVar.setOnClickListener(v -> s.showVarInsertPicker());
    LinearLayout insertWrap = new LinearLayout(s);
    insertWrap.setOrientation(LinearLayout.VERTICAL);
    insertWrap.addView(insertVar);
    card.addView(insertWrap);

    // 取消 / 确定
    LinearLayout btnRow = new LinearLayout(s);
    btnRow.setOrientation(LinearLayout.HORIZONTAL);
    btnRow.setGravity(Gravity.CENTER);
    LinearLayout.LayoutParams btnRowLp = new LinearLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT);
    btnRowLp.topMargin = s.dp(14);
    btnRow.setLayoutParams(btnRowLp);

    TextView cancel = new TextView(s);
    cancel.setText("取消");
    cancel.setTextColor(0xDE000000);
    cancel.setTextSize(13);
    cancel.setGravity(Gravity.CENTER);
    cancel.setHeight(s.dp(38));
    cancel.setBackground(s.boxBg());
    cancel.setOnClickListener(v -> {
        // v2.22.2：子弹出菜单（识别区域/执行动作等）显示中，取消先回主配置
        if (s.cfgMenuMode) {
            buildNodeConfigDialog();
        } else {
            s.closeNodeConfig();
        }
    });
    LinearLayout.LayoutParams cancelLp = new LinearLayout.LayoutParams(
            0, s.dp(38), 1f);
    cancel.setLayoutParams(cancelLp);
    btnRow.addView(cancel);

    TextView ok = new TextView(s);
    ok.setText("确定");
    ok.setTextColor(0xFFFFFFFF);
    ok.setTextSize(13);
    ok.setTypeface(null, android.graphics.Typeface.BOLD);
    ok.setGravity(Gravity.CENTER);
    GradientDrawable okBg = new GradientDrawable();
    okBg.setCornerRadius(s.dp(19));
    okBg.setColor(0xFF3D6BFB);
    ok.setBackground(okBg);
    LinearLayout.LayoutParams okLp = new LinearLayout.LayoutParams(
            0, s.dp(38), 1f);
    okLp.leftMargin = s.dp(10);
    ok.setLayoutParams(okLp);
    ok.setOnClickListener(v -> confirmNodeConfig());
    btnRow.addView(ok);
    // v2.37.50：使用说明已移至标题右上角「?」图标按钮，参数区不再加行按钮

    card.addView(btnRow);
    s.addCardToOverlay(root, card, null, 0);
}

void resetNodeDlgState(Action a) {
    s.dlgMatchType = null;
    s.dlgMatchValue = null;
    s.dlgNodeId = null;
    s.dlgNodeClass = null;
    s.dlgNodeDesc = null;
    s.dlgNodePkg = null;
    s.dlgNodeDepth = null;
    s.dlgNodeAction = null;
    s.dlgClickOnly = null;
    s.dlgNodeProp = null;
    s.dlgAnchorDir = null;
    s.dlgCacheMatch = null;
    s.dlgWaitRandom = null;
    // 编辑已有等待节点：x1>0 说明存了随机区间，预填开关状态
    if (a != null && a.getType() == Action.ActionType.WAIT && a.getX1() > 0) {
        s.dlgWaitRandom = 1;
    }
    s.dlgRegion = null;
    s.dlgTplPath = null;
    s.dlgMultiMode = null;
    s.dlgMultiNth = null;
    s.dlgMultiPick = null;
    s.dlgColor = null;
    s.dlgCondType = a != null ? a.getCondType() : 0;
    s.dlgCondText = null;
    s.condPickPending = false;
    s.condColorPickPending = false;
    s.dlgCondRegion = s.parseRegionStr(a != null ? a.getCondRegion() : null);
    s.condRegionPickPending = false;
    s.cfgCondSpinner = null;
    s.colorPickPending = false;
    s.dlgFilterDenoise = null;
    s.dlgFilterContrast = null;
    s.dlgFilterInvert = null;
    s.dlgFilterThreshold = null;
    s.dlgFilterMultiScale = false;
    s.dlgFilterChannel = null;
    s.dlgFilterBandLo = null;
    s.dlgFilterBandHi = null;
    s.dlgFilterEdge = false;
    s.dlgFilterMask = null;
    boolean findNode = a != null
            && a.getType() == Action.ActionType.FIND_NODE;
    // v2.24.66 OCR 类节点（文字识别/找字点击）预填
    boolean isOcr = a != null && (a.getType() == Action.ActionType.OCR_TEXT
            || a.getType() == Action.ActionType.OCR_FIND);
    if (isOcr) {
        s.dlgOcrMulti = Math.max(0, Math.min(3, a.getOcrMulti()));
        s.dlgOcrKeep = Math.max(0, Math.min(2, a.getOcrKeep()));
        s.dlgOcrWaitGone = a.isOcrWaitGone();
        s.dlgOcrEngine = Math.max(0, Math.min(3, a.getOcrEngine()));
        s.dlgOcrChange = Math.max(0, Math.min(1, a.getOcrChange()));
        s.dlgOcrAct = Math.max(0, Math.min(2, a.getOcrAct()));
        s.dlgOcrShare = Math.max(0, Math.min(3, a.getOcrShare()));
        s.dlgRandOffset = a.isImgRandOffset();
        if (a.getType() == Action.ActionType.OCR_FIND) {
            s.dlgMatchType = Math.max(0, Math.min(2, a.getMatchType()));
            s.dlgNodeAction = a.getNodeAction();
        }
        if (!s.dlgRegionFull) {
            s.dlgRegion = (a.getX1() > 0 || a.getY1() > 0
                    || a.getX2() > 0 || a.getY2() > 0)
                    ? new int[]{a.getX1(), a.getY1(), a.getX2(), a.getY2()}
                    : null;
        }
        // 滤镜暂存预填（与图片识别共用滤镜子页）
        s.dlgFilterDenoise = a.getFilterDenoise();
        s.dlgFilterContrast = a.getFilterContrast();
        s.dlgFilterInvert = a.isFilterInvert();
        s.dlgFilterThreshold = a.getFilterThreshold();
        s.dlgFilterMultiScale = a.isFilterMultiScale();
        s.dlgFilterChannel = a.getFilterChannel();
        s.dlgFilterBandLo = a.getFilterBandLo();
        s.dlgFilterBandHi = a.getFilterBandHi();
        s.dlgFilterEdge = a.isFilterEdge();
        s.dlgFilterMask = a.getFilterMask();
    }
    boolean findImage = a != null
            && a.getType() == Action.ActionType.FIND_IMAGE;
    boolean findColor = a != null
            && (a.getType() == Action.ActionType.FIND_COLOR
            || a.getType() == Action.ActionType.OCR_TEXT);
    s.dlgRegionFull = !(findNode || findImage || findColor)
            || (a.getX1() == 0 && a.getY1() == 0 && a.getX2() == 0 && a.getY2() == 0);
    if (findNode) {
        s.dlgMatchType = a.getMatchType();
        s.dlgNodeAction = a.getNodeAction();
        s.dlgClickOnly = a.getClickOnly();
        s.dlgNodeIndex = a.getNodeIndex();
        s.dlgNodeProp = a.getNodeProp();
        s.dlgAnchorDir = a.getNodeAnchorDir();
        s.dlgCacheMatch = a.getNodeCacheMatch();
        // v2.16.9「节点位置」多字段预填
        s.dlgNodeId = a.getNodeIdRes();
        s.dlgNodeClass = a.getNodeClass();
        s.dlgNodeDesc = a.getNodeDesc();
        s.dlgNodePkg = a.getNodePkg();
        s.dlgNodeDepth = a.getNodeDepth() >= 0 ? a.getNodeDepth() : null;
        s.dlgNodePath = a.getNodePath();
        s.dlgNodeSubText = a.getNodeSubText();
        s.dlgSW = a.getNodeSW() > 0 ? a.getNodeSW() : null;
        s.dlgSH = a.getNodeSH() > 0 ? a.getNodeSH() : null;
        s.dlgAppWin = a.getNodeAppWin() == 1 ? 1 : null;
        // 旧版单特征迁移：matchType!=0 时把特征值搬进对应字段，主特征改文字
        if (s.dlgMatchType != null && s.dlgMatchType != 0
                && a.getText() != null && !a.getText().trim().isEmpty()) {
            String old = a.getText().trim();
            if (s.dlgMatchType == 1) {
                s.dlgNodeClass = old;
            } else if (s.dlgMatchType == 2) {
                s.dlgNodeDesc = old;
            } else if (s.dlgMatchType == 3) {
                s.dlgNodeId = old;
            }
            s.dlgMatchType = 0;
            s.dlgMatchValue = "";
        }
        if (!s.dlgRegionFull) {
            s.dlgRegion = new int[]{a.getX1(), a.getY1(), a.getX2(), a.getY2()};
        }
        // v2.22.0：自定义框选区域独立预填
        s.dlgFrameRegion = (a.getFrameX1() != 0 || a.getFrameY1() != 0
                || a.getFrameX2() != 0 || a.getFrameY2() != 0)
                ? new int[]{a.getFrameX1(), a.getFrameY1(),
                a.getFrameX2(), a.getFrameY2()} : null;
        s.dlgRegionSrc = a.getRegionSrc();
    } else if (findImage) {
        s.dlgNodeAction = a.getNodeAction();
        if (!s.dlgRegionFull) {
            s.dlgRegion = new int[]{a.getX1(), a.getY1(), a.getX2(), a.getY2()};
        }
        // 编辑已有图片识别节点：预填已保存的模板路径。
        // 不预填的话「测试匹配」只认 dlgTplPath，会误报"请先截取模板"，
        // 且测试后重建对话框时刚截的模板（未确定写回）也会丢
        if (a.getText() != null && !a.getText().trim().isEmpty()) {
            s.dlgTplPath = a.getText().trim();
        }
        // 多目标策略预填（FIND_IMAGE 复用 matchType 存策略、nodeIndex 存 N，
        // 策略 4 的序号表存 pickList）
        s.dlgMultiMode = Math.max(0, Math.min(4, a.getMatchType()));
        s.dlgMultiNth = Math.max(1, a.getNodeIndex());
        s.dlgMultiPick = a.getPickList();
        s.dlgFilterDenoise = a.getFilterDenoise();
        s.dlgFilterContrast = a.getFilterContrast();
        s.dlgFilterInvert = a.isFilterInvert();
        s.dlgFilterThreshold = a.getFilterThreshold();
        s.dlgFilterMultiScale = a.isFilterMultiScale();
        s.dlgFilterChannel = a.getFilterChannel();
        s.dlgFilterBandLo = a.getFilterBandLo();
        s.dlgFilterBandHi = a.getFilterBandHi();
        s.dlgFilterEdge = a.isFilterEdge();
        s.dlgFilterMask = a.getFilterMask();
        s.dlgTplExtra = a.getTplExtra();
        s.dlgWaitGone = a.isImgWaitGone();
        s.dlgRandOffset = a.isImgRandOffset();
        s.dlgShowDiag = !a.isImgQuiet();
        s.dlgMatchMode = a.getImgMatchMode();
        s.dlgGatePkg = a.getImgGatePkg();
        s.dlgTplScales = a.isImgTplScales();
    } else if (findColor) {
        // 与 FIND_IMAGE 的 dlgTplPath 同理：必须预填已保存的色值，
        // 否则重新打开配置显示"未设置"，再点确定会把空色值写回节点
        if (a.getText() != null && !a.getText().trim().isEmpty()) {
            s.dlgColor = a.getText().trim();
        }
        s.dlgNodeAction = a.getNodeAction();
        if (!s.dlgRegionFull) {
            s.dlgRegion = new int[]{a.getX1(), a.getY1(), a.getX2(), a.getY2()};
        }
        s.dlgMultiMode = Math.max(0, Math.min(4, a.getMatchType()));
        s.dlgMultiNth = Math.max(1, a.getNodeIndex());
        s.dlgMultiPick = a.getPickList();
    }
}
}
