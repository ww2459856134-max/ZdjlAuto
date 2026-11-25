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
        // v2.37.104 页面构建异常不闪退：展示错误信息便于定位
        try {
            setContentView(R.layout.activity_ball_settings);
        } catch (Throwable t) {
            android.widget.Toast.makeText(this, "页面加载失败：" + t,
                    android.widget.Toast.LENGTH_LONG).show();
            android.util.Log.w("ZdjlIgnored", "ballSettings: " + t);
            finish();
            return;
        }
        setTitle("悬浮球");
        sp = Prefs.of(this, Prefs.FLOATING);

        setupShowSwitch();
        setupAppearanceRow();
        setupGestureRow();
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
        // v2.37.102 外观行改为跳转独立配置页（对齐 XGesture「外观」页）
        row.setOnClickListener(v -> startActivity(
                new android.content.Intent(this, BallAppearanceActivity.class)));
        onResumeRefresh = row;
    }

    /** onResume 时刷新外观行副标题（从外观页返回后显示新值）。 */
    private com.zdjl.auto.ui.setting.SettingWidgetNormal onResumeRefresh;

    @Override
    protected void onResume() {
        super.onResume();
        setupShowSwitch();
        if (onResumeRefresh != null) {
            refreshAppearanceDesc(onResumeRefresh);
        }
    }

    private void refreshAppearanceDesc(com.zdjl.auto.ui.setting.SettingWidgetNormal row) {
        int size = sp.getInt(FloatingService.PREF_BALL_SIZE_DP, 48);
        int alpha = sp.getInt(FloatingService.PREF_BALL_ALPHA, 88);
        row.setDescription(size + " dp · 不透明度 " + alpha + "%");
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
