package com.zdjl.auto.ui;

import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.card.MaterialCardView;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.zdjl.auto.R;
import com.zdjl.auto.service.FloatBallStyleView;
import com.zdjl.auto.service.FloatingService;
import com.zdjl.auto.util.Prefs;

/**
 * v2.37.102 悬浮球外观配置页（对齐 XGesture「外观」页）：
 * 样式 / 球体大小 / 不透明度 / 闲置判定时长 / 闲置隐身 / 闲置时不透明度 /
 * 位置（左右） / 距边缘距离。所有滑杆实时生效。
 */
public class BallAppearanceActivity extends AppCompatActivity {

    private android.content.SharedPreferences sp;
    private LinearLayout list;
    /** 样式行（onResume 刷新显示名）。 */
    private com.zdjl.auto.ui.setting.SettingWidgetNormal styleRow;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setTitle("外观");
        sp = Prefs.of(this, Prefs.FLOATING);

        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        scroll.setFillViewport(true);
        float den = getResources().getDisplayMetrics().density;
        int pad = (int) (16 * den);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(pad, pad, pad, pad);
        scroll.addView(list);
        setContentView(scroll);

        // ==================== 分组：外观 ====================
        addSectionLabel("外观");
        addStyleRow();
        addSliderRow("球体大小", " dp", 36, 96,
                sp.getInt(FloatingService.PREF_BALL_SIZE_DP, 48),
                v -> sp.edit().putInt(FloatingService.PREF_BALL_SIZE_DP, v).apply());
        addSliderRow("不透明度", "%", 30, 100,
                sp.getInt(FloatingService.PREF_BALL_ALPHA, 88),
                v -> sp.edit().putInt(FloatingService.PREF_BALL_ALPHA, v).apply());

        // 闲置判定时长：0.5s 步进（1~20 半秒），默认 3.5s
        int delayHalfSec = sp.getInt(FloatingService.PREF_BALL_IDLE_DELAY_MS, 3500) / 500;
        addSliderRow("闲置判定时长", " 秒", 1, 20, Math.max(1, Math.min(20, delayHalfSec)),
                v -> sp.edit().putInt(FloatingService.PREF_BALL_IDLE_DELAY_MS, v * 500).apply(),
                v -> {
                    float sec = v / 2f;
                    return (sec == (int) sec
                            ? String.valueOf((int) sec)
                            : String.valueOf(sec)) + " 秒";
                });

        addIdleHideSwitch();
        addSliderRow("闲置时不透明度", "%", 5, 75,
                sp.getInt(FloatingService.PREF_BALL_IDLE_ALPHA, 25),
                v -> sp.edit().putInt(FloatingService.PREF_BALL_IDLE_ALPHA, v).apply());

        // ==================== 分组：位置 ====================
        addSectionLabel("位置");
        TextView posHint = new TextView(this);
        posHint.setText("负值表示球体露出屏幕外，贴边时只露出部分球体");
        posHint.setTextSize(12);
        posHint.setTextColor(colorOnSurfaceVariant());
        list.addView(posHint, new LinearLayout.LayoutParams(-2, -2) {{
            setMargins(0, 0, 0, (int) (8 * den));
        }});
        addPositionRow();
        addSliderRowSigned("距边缘距离", " dp", -20, 32,
                sp.getInt(FloatingService.PREF_BALL_MARGIN_DP, 8),
                v -> sp.edit().putInt(FloatingService.PREF_BALL_MARGIN_DP, v).apply());
    }

    // ==================== 行构建 ====================

    private void addSectionLabel(String text) {
        TextView label = new TextView(this);
        label.setText(text);
        label.setTextSize(12);
        label.setTypeface(null, Typeface.BOLD);
        label.setTextColor(colorOnSurfaceVariant());
        float den = getResources().getDisplayMetrics().density;
        list.addView(label, new LinearLayout.LayoutParams(-2, -2) {{
            setMargins((int) (4 * den), (int) (16 * den), 0, (int) (8 * den));
        }});
    }

    /** 悬浮球样式行：跳转独立样式选择页（对齐 XGesture「悬浮球样式」页）。 */
    private void addStyleRow() {
        styleRow = new com.zdjl.auto.ui.setting.SettingWidgetNormal(this, null);
        styleRow.setTitle("悬浮球样式");
        styleRow.setDescription(styleName());
        styleRow.setOnClickListener(v -> startActivity(
                new android.content.Intent(this, BallStyleActivity.class)));
        addRow(styleRow);
    }

    /** 当前样式显示名（与 BallStyleActivity.STYLES 一致）。 */
    private String styleName() {
        String key = sp.getString(FloatingService.PREF_BALL_STYLE, "default");
        if (FloatBallStyleView.STYLE_PLANE.equals(key)) {
            return "纸飞机";
        }
        if (FloatBallStyleView.STYLE_PULSE.equals(key)) {
            return "呼吸光圈";
        }
        if (FloatBallStyleView.STYLE_ORBIT.equals(key)) {
            return "星轨";
        }
        if (FloatBallStyleView.STYLE_CUSTOM_IMAGE.equals(key)) {
            return "自定义图片";
        }
        if (FloatBallStyleView.STYLE_SLIDESHOW.equals(key)) {
            return "幻灯片";
        }
        if (FloatBallStyleView.STYLE_GIF.equals(key)) {
            return "GIF";
        }
        return "默认样式";
    }

    /** 闲置隐身开关（描述对齐 XGesture 文案）。 */
    private void addIdleHideSwitch() {
        com.zdjl.auto.ui.setting.SettingWidgetSwitch row =
                new com.zdjl.auto.ui.setting.SettingWidgetSwitch(this, null);
        ((TextView) row.findViewById(R.id.title)).setText("闲置隐身");
        ((TextView) row.findViewById(R.id.description)).setText(
                "超过闲置判定时间没有触摸球区后，球按「闲置时不透明度」绘制。"
                        + "触摸球区立即显示；隐身期间手势照常响应。");
        MaterialSwitch sw = row.getSwitch();
        sw.setChecked(sp.getBoolean(FloatingService.PREF_BALL_IDLE_HIDE, false));
        sw.setOnCheckedChangeListener((b, checked) -> {
            sp.edit().putBoolean(FloatingService.PREF_BALL_IDLE_HIDE, checked).apply();
            FloatingService.refreshBallAppearance(this);
        });
        addRow(row);
    }

    /** 位置行：左边 / 右边单选弹窗。 */
    private void addPositionRow() {
        com.zdjl.auto.ui.setting.SettingWidgetNormal row =
                new com.zdjl.auto.ui.setting.SettingWidgetNormal(this, null);
        row.setTitle("位置");
        row.setDescription(sideText());
        row.setOnClickListener(v -> {
            String[] names = {"左边", "右边"};
            String[] values = {"left", "right"};
            String cur = sp.getString(FloatingService.PREF_BALL_SIDE, "left");
            int checked = "right".equals(cur) ? 1 : 0;
            new GlassDialogBuilder(this)
                    .setTitle("位置")
                    .setSingleChoiceItems(names, checked, (d, which) -> {
                        sp.edit().putString(FloatingService.PREF_BALL_SIDE, values[which]).apply();
                        row.setDescription(sideText());
                        FloatingService.refreshBallAppearance(this);
                        d.dismiss();
                    })
                    .setNegativeButton("取消", null)
                    .show();
        });
        addRow(row);
    }

    private String sideText() {
        return "right".equals(sp.getString(FloatingService.PREF_BALL_SIDE, "left"))
                ? "右边" : "左边";
    }

    /** 滑杆行：标题 + 右侧当前值 + SeekBar（松手保存并实时应用）。 */
    private void addSliderRow(String title, String unit, int min, int max,
                              int init, java.util.function.IntConsumer onSave) {
        addSliderRow(title, unit, min, max, init, onSave,
                v -> v + (unit.equals("%") ? "%" : unit));
    }

    /** 带符号滑杆（距边缘距离可为负）。 */
    private void addSliderRowSigned(String title, String unit, int min, int max,
                                    int init, java.util.function.IntConsumer onSave) {
        addSliderRow(title, unit, min, max, init, onSave,
                v -> (v > 0 ? "+" : "") + v + unit);
    }

    private void addSliderRow(String title, String unit, int min, int max, int init,
                              java.util.function.IntConsumer onSave,
                              java.util.function.IntFunction<String> fmt) {
        float den = getResources().getDisplayMetrics().density;
        MaterialCardView card = new MaterialCardView(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (16 * den);
        box.setPadding(pad, (int) (12 * den), pad, (int) (16 * den));
        card.addView(box);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        TextView tv = new TextView(this);
        tv.setText(title);
        tv.setTextSize(15);
        TextView val = new TextView(this);
        val.setText(fmt.apply(init));
        val.setTextSize(13);
        val.setTextColor(colorOnSurfaceVariant());
        val.setGravity(Gravity.END);
        head.addView(tv, new LinearLayout.LayoutParams(0, -2, 1f));
        head.addView(val, new LinearLayout.LayoutParams(-2, -2));
        box.addView(head);

        SeekBar bar = new SeekBar(this);
        bar.setMax(max - min);
        bar.setProgress(init - min);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                val.setText(fmt.apply(min + p));
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) { }
            @Override public void onStopTrackingTouch(SeekBar sb) {
                int v = min + sb.getProgress();
                onSave.accept(v);
                FloatingService.refreshBallAppearance(BallAppearanceActivity.this);
            }
        });
        box.addView(bar, new LinearLayout.LayoutParams(-1, -2) {{
            topMargin = (int) (8 * den);
        }});

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = (int) (2 * den);
        list.addView(card, lp);
    }

    private void addRow(View row) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = (int) (2 * getResources().getDisplayMetrics().density);
        list.addView(row, lp);
    }

    private int colorOnSurfaceVariant() {
        try {
            return com.google.android.material.color.MaterialColors.getColor(
                    list, com.google.android.material.R.attr.colorOnSurfaceVariant);
        } catch (Throwable t) {
            return 0xFF666666;
        }
    }
    @Override
    protected void onResume() {
        super.onResume();
        if (styleRow != null) {
            styleRow.setDescription(styleName());
        }
    }

}
