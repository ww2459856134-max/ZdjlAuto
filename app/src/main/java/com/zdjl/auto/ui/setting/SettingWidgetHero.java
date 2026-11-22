package com.zdjl.auto.ui.setting;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.TypedArray;
import android.graphics.Color;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.core.graphics.ColorUtils;

import com.google.android.material.card.MaterialCardView;
import com.google.android.material.color.MaterialColors;
import com.zdjl.auto.R;

/**
 * 照抄 TouchTool SettingWidgetHero：
 * 整宽的大号主操作行，用于承载主要动作（功能启用）。
 * 启用态用主色容器、未启用态用第三色容器——两种状态换色相而非只调明暗。
 */
public class SettingWidgetHero extends FrameLayout {

    private final MaterialCardView card;
    private final ImageView icon;
    private final TextView title;
    private final TextView state;
    private final TextView description;

    private boolean checked = false;

    public SettingWidgetHero(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        inflate(context, R.layout.widget_setting_hero, this);
        card = findViewById(R.id.card);
        icon = findViewById(R.id.icon);
        title = findViewById(R.id.title);
        state = findViewById(R.id.state);
        description = findViewById(R.id.description);

        try (TypedArray ta = context.obtainStyledAttributes(attrs, R.styleable.SettingWidget)) {
            int ic = ta.getResourceId(R.styleable.SettingWidget_swIcon, 0);
            if (ic != 0) {
                icon.setImageResource(ic);
            }
            CharSequence t = ta.getText(R.styleable.SettingWidget_swTitle);
            if (t != null) {
                title.setText(t);
            }
            CharSequence d = ta.getText(R.styleable.SettingWidget_swDescription);
            description.setText(d);
            description.setVisibility(d == null || d.length() == 0 ? GONE : VISIBLE);
            // id 透传：state(valueId) / title(titleId) / icon(iconId)
            int vid = ta.getResourceId(R.styleable.SettingWidget_valueId, 0);
            if (vid != 0) {
                state.setId(vid);
            }
            vid = ta.getResourceId(R.styleable.SettingWidget_titleId, 0);
            if (vid != 0) {
                title.setId(vid);
            }
            vid = ta.getResourceId(R.styleable.SettingWidget_iconId, 0);
            if (vid != 0) {
                icon.setId(vid);
            }
        }

        refresh();
    }

    @Override
    public void setOnClickListener(@Nullable OnClickListener listener) {
        card.setOnClickListener(listener);
    }

    @Override
    public void setOnLongClickListener(@Nullable OnLongClickListener listener) {
        card.setOnLongClickListener(listener);
    }

    public boolean isChecked() {
        return checked;
    }

    public void setChecked(boolean checked) {
        this.checked = checked;
        refresh();
    }

    // 启用态用主色、未启用态用第三色容器，两种状态换色相而非只调明暗
    private void refresh() {
        int containerColor;
        int contentColor;
        if (checked) {
            containerColor = MaterialColors.getColor(this,
                    androidx.appcompat.R.attr.colorPrimary);
            contentColor = MaterialColors.getColor(this,
                    com.google.android.material.R.attr.colorOnPrimary);
        } else {
            containerColor = MaterialColors.getColor(this,
                    com.google.android.material.R.attr.colorTertiaryContainer);
            contentColor = MaterialColors.getColor(this,
                    com.google.android.material.R.attr.colorOnTertiaryContainer);
        }

        card.setCardBackgroundColor(containerColor);
        icon.setImageTintList(ColorStateList.valueOf(contentColor));
        title.setTextColor(contentColor);
        state.setTextColor(withAlpha(contentColor, 0.78f));
        state.setText(checked ? "已开启" : "未开启");
        description.setTextColor(withAlpha(contentColor, 0.78f));
    }

    private static int withAlpha(int color, float alpha) {
        return ColorUtils.setAlphaComponent(color,
                Math.round(Color.alpha(color) * alpha));
    }
}
