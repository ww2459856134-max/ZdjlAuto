package com.zdjl.auto.ui;

import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.zdjl.auto.R;
import com.zdjl.auto.service.FloatingService;
import com.zdjl.auto.util.Prefs;

/**
 * v2.37.98 悬浮球设置页（对齐 TouchTool「悬浮球」页）：
 * 显示悬浮球开关 / 外观（大小+不透明度）/ 手势（点击、上滑、下滑动作）。
 */
public class BallSettingsActivity extends AppCompatActivity {

    /** 手势动作选项。 */
    private static final String[] ACT_NAMES = {"打开任务面板", "无操作"};
    private static final String[] ACT_VALUES = {"panel", "none"};

    private android.content.SharedPreferences sp;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_ball_settings);
        setTitle("悬浮球");
        sp = Prefs.of(this, Prefs.FLOATING);

        setupShowSwitch();
        setupAppearanceRow();
        setupGestureRow();
    }

    @Override
    protected void onResume() {
        super.onResume();
        // 对齐 XGesture：从系统设置开完无障碍回来要立即解锁开关
        setupShowSwitch();
    }

    private void setupShowSwitch() {
        com.zdjl.auto.ui.setting.SettingWidgetSwitch row =
                findViewById(R.id.row_show_ball);
        boolean enabled = sp.getBoolean(FloatingService.PREF_FLOATING_ENABLED, false);
        // 对齐 XGesture：无障碍未连接时开关置灰，文案提示去开无障碍
        boolean acc = com.zdjl.auto.util.PermissionUtils.isAccessibilityEnabled(this);
        android.widget.TextView desc = row.findViewById(R.id.description);
        if (desc != null) {
            desc.setText(acc
                    ? "需要无障碍服务已连接；开启后球体会立即出现在屏幕上"
                    : "需要开启无障碍服务");
        }
        row.setOnSwitchClickListener(null);
        com.google.android.material.materialswitch.MaterialSwitch sw = row.getSwitch();
        sw.setEnabled(acc);
        sw.setChecked(acc && enabled);
        sw.setOnCheckedChangeListener((b, checked) -> {
            if (!acc) {
                return;
            }
            sp.edit().putBoolean(FloatingService.PREF_FLOATING_ENABLED, checked).apply();
            if (checked) {
                FloatingService.ensureStarted(this);
                Toast.makeText(this, "悬浮球已开启，可在任意界面管理任务",
                        Toast.LENGTH_SHORT).show();
            } else {
                stopService(new android.content.Intent(this, FloatingService.class));
                Toast.makeText(this, "悬浮球已关闭", Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void setupAppearanceRow() {
        com.zdjl.auto.ui.setting.SettingWidgetNormal row =
                findViewById(R.id.row_appearance);
        refreshAppearanceDesc(row);
        row.setOnClickListener(v -> showAppearanceDialog(row));
    }

    private void refreshAppearanceDesc(com.zdjl.auto.ui.setting.SettingWidgetNormal row) {
        int size = sp.getInt(FloatingService.PREF_BALL_SIZE_DP, 30);
        int alpha = sp.getInt(FloatingService.PREF_BALL_ALPHA, 100);
        row.setDescription(size + " dp · 不透明度 " + alpha + "%");
    }

    /** 外观弹窗：两条 seekbar（大小 24~72dp、不透明度 30~100%），实时预览。 */
    private void showAppearanceDialog(com.zdjl.auto.ui.setting.SettingWidgetNormal row) {
        int size = sp.getInt(FloatingService.PREF_BALL_SIZE_DP, 30);
        int alpha = sp.getInt(FloatingService.PREF_BALL_ALPHA, 100);

        float den = getResources().getDisplayMetrics().density;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (24 * den);
        box.setPadding(pad, (int) (8 * den), pad, 0);

        TextView sizeLabel = new TextView(this);
        TextView alphaLabel = new TextView(this);
        SeekBar sizeBar = new SeekBar(this);
        SeekBar alphaBar = new SeekBar(this);
        sizeBar.setMax(72 - 24);
        sizeBar.setProgress(size - 24);
        alphaBar.setMax(100 - 30);
        alphaBar.setProgress(alpha - 30);
        sizeLabel.setText("大小：" + size + " dp");
        alphaLabel.setText("不透明度：" + alpha + "%");

        // 松手才落库+应用，拖动中只刷新文案（避免高频写盘）
        sizeBar.setOnSeekBarChangeListener(new SimpleSeek() {
            @Override public void onStopTrackingTouch(SeekBar sb) {
                int v = 24 + sb.getProgress();
                sp.edit().putInt(FloatingService.PREF_BALL_SIZE_DP, v).apply();
                FloatingService.refreshBallAppearance(BallSettingsActivity.this);
            }
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                sizeLabel.setText("大小：" + (24 + p) + " dp");
            }
        });
        alphaBar.setOnSeekBarChangeListener(new SimpleSeek() {
            @Override public void onStopTrackingTouch(SeekBar sb) {
                int v = 30 + sb.getProgress();
                sp.edit().putInt(FloatingService.PREF_BALL_ALPHA, v).apply();
                FloatingService.refreshBallAppearance(BallSettingsActivity.this);
            }
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                alphaLabel.setText("不透明度：" + (30 + p) + "%");
            }
        });

        box.addView(sizeLabel);
        box.addView(sizeBar);
        box.addView(alphaLabel, new LinearLayout.LayoutParams(-2, -2) {{
            topMargin = (int) (12 * den);
        }});
        box.addView(alphaBar);

        new GlassDialogBuilder(this)
                .setTitle("外观")
                .setView(box)
                .setPositiveButton("完成", (d, w) -> refreshAppearanceDesc(row))
                .show();
    }

    private void setupGestureRow() {
        findViewById(R.id.row_gesture).setOnClickListener(v -> showGestureDialog());
    }

    /** 手势弹窗：点击 / 上滑 / 下滑三个动作各一组单选。 */
    private void showGestureDialog() {
        float den = getResources().getDisplayMetrics().density;
        String[][] specs = {
                {"点击", FloatingService.PREF_BALL_ACT_CLICK},
                {"上滑", FloatingService.PREF_BALL_ACT_UP},
                {"下滑", FloatingService.PREF_BALL_ACT_DOWN},
        };
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (24 * den);
        box.setPadding(pad, (int) (8 * den), pad, 0);

        android.widget.RadioGroup[] groups = new android.widget.RadioGroup[specs.length];
        for (int i = 0; i < specs.length; i++) {
            TextView label = new TextView(this);
            label.setText(specs[i][0]);
            label.setTypeface(null, android.graphics.Typeface.BOLD);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.topMargin = (int) (i == 0 ? 0 : 16 * den);
            box.addView(label, lp);
            android.widget.RadioGroup rg = new android.widget.RadioGroup(this);
            String cur = sp.getString(specs[i][1], "panel");
            for (int j = 0; j < ACT_VALUES.length; j++) {
                android.widget.RadioButton rb = new android.widget.RadioButton(this);
                rb.setId(j + 1);
                rb.setText(ACT_NAMES[j]);
                rb.setChecked(ACT_VALUES[j].equals(cur));
                rg.addView(rb);
            }
            groups[i] = rg;
            box.addView(rg);
        }

        new GlassDialogBuilder(this)
                .setTitle("手势")
                .setView(box)
                .setPositiveButton("保存", (d, w) -> {
                    for (int i = 0; i < specs.length; i++) {
                        int sel = groups[i].getCheckedRadioButtonId() - 1;
                        if (sel >= 0 && sel < ACT_VALUES.length) {
                            sp.edit().putString(specs[i][1], ACT_VALUES[sel]).apply();
                        }
                    }
                    Toast.makeText(this, "手势已保存", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    /** 空实现基类，减少匿名类样板。 */
    private static abstract class SimpleSeek implements SeekBar.OnSeekBarChangeListener {
        @Override public void onStartTrackingTouch(SeekBar seekBar) { }
    }
}
