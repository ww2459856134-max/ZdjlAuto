package com.zdjl.auto.ui.setting;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.TypedArray;
import android.util.AttributeSet;
import android.view.LayoutInflater;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.Nullable;

import com.google.android.material.card.MaterialCardView;
import com.google.android.material.color.MaterialColors;
import com.zdjl.auto.R;

/**
 * 照抄 TouchTool SettingWidgetNormal：
 * 普通设置行——图标 + 标题/说明 + 右箭头，MaterialCardView 承载。
 */
public class SettingWidgetNormal extends FrameLayout {

    protected final MaterialCardView card;
    protected final ImageView icon;
    protected final TextView title;
    protected final TextView description;
    protected final ImageView arrow;

    public SettingWidgetNormal(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        LayoutInflater.from(context).inflate(R.layout.widget_setting_normal, this, true);
        card = findViewById(R.id.card);
        icon = findViewById(R.id.icon);
        title = findViewById(R.id.title);
        description = findViewById(R.id.description);
        arrow = findViewById(R.id.arrow);

        // 分组首末行的大圆角由布局里的 app:rowCorner 标注
        SettingRowCorner.apply(context, attrs, card);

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

            // 说明即当前状态时用主色强调
            if (ta.getBoolean(R.styleable.SettingWidget_swDescriptionAccent, false)) {
                description.setTextColor(MaterialColors.getColor(description,
                        androidx.appcompat.R.attr.colorPrimary));
            }

            boolean tint = ta.getBoolean(R.styleable.SettingWidget_tintIcon, true);
            if (tint) {
                icon.setImageTintList(ColorStateList.valueOf(MaterialColors.getColor(
                        icon, androidx.appcompat.R.attr.colorPrimary)));
            }

            boolean showArrow = ta.getBoolean(R.styleable.SettingWidget_showArrow, true);
            arrow.setVisibility(showArrow ? VISIBLE : GONE);

            // 内部视图 id 透传：valueId=说明 / titleId=标题 / iconId=图标
            int vid = ta.getResourceId(R.styleable.SettingWidget_valueId, 0);
            if (vid != 0) {
                description.setId(vid);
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
    }

    @Override
    public void setOnClickListener(@Nullable OnClickListener listener) {
        card.setOnClickListener(listener);
    }

    @Override
    public void setOnLongClickListener(@Nullable OnLongClickListener listener) {
        card.setOnLongClickListener(listener);
    }

    public void setTitle(CharSequence text) {
        title.setText(text);
    }

    public void setDescription(CharSequence text) {
        description.setText(text);
        description.setVisibility(text == null || text.length() == 0 ? GONE : VISIBLE);
    }

    public ImageView getIcon() {
        return icon;
    }
}
