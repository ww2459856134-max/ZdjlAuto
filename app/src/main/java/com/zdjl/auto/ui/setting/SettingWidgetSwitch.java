package com.zdjl.auto.ui.setting;

import android.content.Context;
import android.content.res.TypedArray;
import android.util.AttributeSet;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;

import com.google.android.material.card.MaterialCardView;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.zdjl.auto.R;

/**
 * 照抄 TouchTool SettingWidgetSwitch：
 * 带开关的设置行——图标 + 标题/说明 + MaterialSwitch。
 */
public class SettingWidgetSwitch extends FrameLayout {

    private final MaterialCardView card;
    private final MaterialSwitch switchButton;

    public SettingWidgetSwitch(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        LayoutInflater.from(context).inflate(R.layout.widget_setting_switch, this, true);
        card = findViewById(R.id.card);
        switchButton = findViewById(R.id.switchButton);

        SettingRowCorner.apply(context, attrs, card);

        try (TypedArray ta = context.obtainStyledAttributes(attrs, R.styleable.SettingWidget)) {
            int ic = ta.getResourceId(R.styleable.SettingWidget_swIcon, 0);
            if (ic != 0) {
                com.google.android.material.imageview.ShapeableImageView icon =
                        findViewById(R.id.icon);
                icon.setImageResource(ic);
            }
            CharSequence t = ta.getText(R.styleable.SettingWidget_swTitle);
            if (t != null) {
                ((android.widget.TextView) findViewById(R.id.title)).setText(t);
            }
            CharSequence d = ta.getText(R.styleable.SettingWidget_swDescription);
            TextView desc = findViewById(R.id.description);
            desc.setText(d);
            desc.setVisibility(d == null || d.length() == 0 ? GONE : VISIBLE);

            int vid = ta.getResourceId(R.styleable.SettingWidget_switchId, 0);
            if (vid != 0) {
                switchButton.setId(vid);
            }
        }
        switchButton.setSaveEnabled(false);
    }

    @Override
    public void setOnClickListener(@Nullable OnClickListener listener) {
        findViewById(R.id.divider).setVisibility(listener == null ? GONE : VISIBLE);
        card.setOnClickListener(listener);
    }

    @Override
    public void setOnLongClickListener(@Nullable OnLongClickListener listener) {
        card.setOnLongClickListener(listener);
    }

    /** 照抄 TT：整行点击转发给开关本身。 */
    public void setOnSwitchClickListener(View.OnClickListener listener) {
        switchButton.setOnClickListener(listener);
        card.setOnClickListener(v -> switchButton.performClick());
    }

    public MaterialSwitch getSwitch() {
        return switchButton;
    }

    public void setChecked(boolean checked) {
        switchButton.setChecked(checked);
    }

    public boolean isChecked() {
        return switchButton.isChecked();
    }
}
