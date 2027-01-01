package com.zdjl.auto.ui.setting;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.TypedArray;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.ColorUtils;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.color.MaterialColors;
import com.zdjl.auto.R;

/**
 * v2.37.148 从点击助手 SettingWidgetSelect 移植：
 * 一条可折叠的设置项，展开后显示 MaterialButtonToggleGroup 分段按钮。
 * 用于「权限设置 → 超级用户」的 不启用 / Shizuku模式 / Root模式。
 */
public class SettingWidgetSelect extends FrameLayout {
    private final MaterialCardView root;
    private final ImageView icon;
    private final TextView title;
    private final TextView description;
    private final TextView corner;
    private final ImageView arrow;
    private final MaterialButtonToggleGroup group;
    private final ColorStateList descriptionColor;
    private final GradientDrawable cornerBackground = new GradientDrawable();
    private final SettingRevealAnimator reveal;
    private final boolean collapsible;
    private final String descriptionText;
    private boolean expanded = false;
    private int selectedIndex = 0;
    private boolean collapsedOnce = false;

    public SettingWidgetSelect(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        LayoutInflater.from(context).inflate(R.layout.widget_setting_select, this, true);
        root = (MaterialCardView) getChildAt(0);
        icon = findViewById(R.id.icon);
        title = findViewById(R.id.title);
        description = findViewById(R.id.description);
        corner = findViewById(R.id.corner);
        arrow = findViewById(R.id.arrow);
        group = findViewById(R.id.group);

        SettingRowCorner.apply(context, attrs, root);
        reveal = new SettingRevealAnimator(group);
        descriptionColor = description.getTextColors();
        cornerBackground.setShape(GradientDrawable.RECTANGLE);
        cornerBackground.setCornerRadius(dimen(R.attr.smallIconButtonSize) / 2f);

        try (TypedArray ta = context.obtainStyledAttributes(attrs, R.styleable.SettingWidgetSelect)) {
            int ic = ta.getResourceId(R.styleable.SettingWidgetSelect_selectIcon, 0);
            if (ic != 0) icon.setImageResource(ic);
            CharSequence t = ta.getText(R.styleable.SettingWidgetSelect_selectTitle);
            if (t != null) title.setText(t);
            CharSequence d = ta.getText(R.styleable.SettingWidgetSelect_selectDescription);
            descriptionText = d == null ? "" : d.toString();
            description.setText(descriptionText);
            description.setVisibility(descriptionText.isEmpty() ? GONE : VISIBLE);

            int options = ta.getResourceId(R.styleable.SettingWidgetSelect_selectOptions, 0);
            if (options != 0) {
                for (String option : getResources().getStringArray(options)) {
                    MaterialButton button = (MaterialButton) LayoutInflater.from(context)
                            .inflate(R.layout.widget_setting_select_button_horizontal, group, false);
                    button.setText(option);
                    button.setId(generateViewId());
                    // v2.37.149 真实机上 XML 里 textColor 引用的主题 attrs 在动态取色 overlay 下
                    // 会被解析为透明，导致胶囊背景正常但文字不显示；这里直接解析成字面量
                    // ColorStateList（选中=onPrimary，未选中=primary）再设置。
                    int primary = MaterialColors.getColor(button,
                            androidx.appcompat.R.attr.colorPrimary, 0xFF00668B);
                    int onPrimary = MaterialColors.getColor(button,
                            com.google.android.material.R.attr.colorOnPrimary, 0xFFFFFFFF);
                    if ((primary >>> 24) == 0) primary = 0xFF00668B;
                    if ((onPrimary >>> 24) == 0) onPrimary = 0xFFFFFFFF;
                    button.setTextColor(new ColorStateList(
                            new int[][]{{android.R.attr.state_enabled, android.R.attr.state_checked}, {}},
                            new int[]{onPrimary, primary}));
                    button.setAllCaps(false);
                    group.addView(button);
                }
                if (group.getChildCount() > 0) group.check(group.getChildAt(0).getId());
            }
            collapsible = ta.getBoolean(R.styleable.SettingWidgetSelect_selectCollapsible, false);
            setCornerText(ta.getString(R.styleable.SettingWidgetSelect_selectCornerText));
        }

        if (collapsible) {
            arrow.setVisibility(VISIBLE);
            root.setOnClickListener(v -> setExpanded(!expanded, true));
            group.addOnButtonCheckedListener((g, checkedId, isChecked) -> {
                if (!isChecked) return;
                int index = g.indexOfChild(g.findViewById(checkedId));
                if (index >= 0) selectedIndex = index;
                refreshDescription();
            });
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        // 与 TouchTool 相同：首帧绘制前折叠，避免构造期 GONE 后按钮文字画不出
        if (collapsible && !collapsedOnce) {
            collapsedOnce = true;
            getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
                @Override
                public boolean onPreDraw() {
                    getViewTreeObserver().removeOnPreDrawListener(this);
                    setExpanded(false, false);
                    return true;
                }
            });
        }
    }

    @Override
    public void setOnClickListener(@Nullable OnClickListener listener) {
        root.setOnClickListener(listener);
    }

    public void setCornerText(String text) {
        corner.setVisibility(text == null || text.isEmpty() ? GONE : VISIBLE);
        corner.setText(text);
        if (text == null || text.isEmpty()) return;
        int accent = MaterialColors.getColor(corner, androidx.appcompat.R.attr.colorPrimary);
        cornerBackground.setColor(ColorUtils.setAlphaComponent(accent,
                Math.round(Color.alpha(accent) * 0.16f)));
        corner.setBackground(cornerBackground);
        corner.setTextColor(accent);
    }

    public void setOnCornerClickListener(OnClickListener listener) {
        corner.setOnClickListener(listener);
    }

    public void setOnButtonCheckedListener(MaterialButtonToggleGroup.OnButtonCheckedListener listener) {
        group.addOnButtonCheckedListener(listener);
    }

    public void check(int id) {
        group.check(id);
    }

    public void checkIndex(int index) {
        View child = group.getChildAt(index);
        if (child != null) {
            selectedIndex = index;
            group.check(child.getId());
            refreshDescription();
        }
    }

    public int getSelectedIndex() {
        return selectedIndex;
    }

    private void setExpanded(boolean value, boolean animate) {
        if (!collapsible) return;
        expanded = value;
        arrow.setImageResource(value ? R.drawable.icon_keyboard_arrow_up
                : R.drawable.icon_keyboard_arrow_down);
        if (value) {
            refreshDescription();
            reveal.apply(true, animate);
        } else {
            reveal.apply(false, animate, this::refreshDescription);
        }
    }

    private int dimen(int attr) {
        TypedValue value = new TypedValue();
        if (!getContext().getTheme().resolveAttribute(attr, value, true)) return 0;
        return TypedValue.complexToDimensionPixelSize(value.data,
                getResources().getDisplayMetrics());
    }

    private void refreshDescription() {
        if (!collapsible || description == null) return;
        if (expanded) {
            description.setText(descriptionText);
            description.setTextColor(descriptionColor);
            description.setVisibility(descriptionText.isEmpty() ? GONE : VISIBLE);
            return;
        }
        CharSequence current = descriptionText;
        View child = group.getChildAt(selectedIndex);
        if (child instanceof MaterialButton) current = ((MaterialButton) child).getText();
        description.setText(current);
        description.setTextColor(MaterialColors.getColor(description,
                androidx.appcompat.R.attr.colorPrimary));
        description.setVisibility(current == null || current.length() == 0 ? GONE : VISIBLE);
    }
}
