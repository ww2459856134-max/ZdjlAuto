package com.zdjl.auto.ui.setting;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.TypedArray;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.ColorUtils;

import com.google.android.material.card.MaterialCardView;
import com.google.android.material.color.MaterialColors;
import com.zdjl.auto.R;

/**
 * v2.37.150 从点击助手 SettingWidgetSelect 移植：
 * 一条可折叠的设置项，展开后显示分段选择按钮。
 *
 * <p>注意：按钮不再使用 MaterialButton + MaterialButtonToggleGroup。
 * 真实设备在动态取色 ResourcesLoader overlay 下会出现胶囊背景正常、文字完全不绘制
 * （Robolectric 里 getText 和颜色都正常，无法复现）。这里改用纯 TextView + 自绘
 * GradientDrawable/RippleDrawable，文字颜色/字号全部用字面量显式设置，保证可见。
 */
public class SettingWidgetSelect extends FrameLayout {
    private final MaterialCardView root;
    private final ImageView icon;
    private final TextView title;
    private final TextView description;
    private final TextView corner;
    private final ImageView arrow;
    private final LinearLayout group;
    private final int primaryColor;
    private final int onPrimaryColor;
    private final int surfaceColor;
    private final ColorStateList descriptionColor;
    private final GradientDrawable cornerBackground = new GradientDrawable();
    private final SettingRevealAnimator reveal;
    private final boolean collapsible;
    private final String descriptionText;
    private boolean expanded = false;
    private int selectedIndex = 0;
    private boolean collapsedOnce = false;
    private OnOptionSelectedListener optionListener;

    public interface OnOptionSelectedListener {
        void onOptionSelected(int index);
    }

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

        // 直接把动态主题色解析成字面量，后续不再依赖主题 attr 的二次解析
        primaryColor = safeColor(MaterialColors.getColor(this,
                androidx.appcompat.R.attr.colorPrimary, 0xFF00668B), 0xFF00668B);
        onPrimaryColor = safeColor(MaterialColors.getColor(this,
                com.google.android.material.R.attr.colorOnPrimary, 0xFFFFFFFF), 0xFFFFFFFF);
        surfaceColor = safeColor(MaterialColors.getColor(this,
                com.google.android.material.R.attr.colorSurface, 0xFFF7F8FA), 0xFFF7F8FA);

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
                String[] labels = getResources().getStringArray(options);
                for (int i = 0; i < labels.length; i++) addOptionButton(labels[i], i);
            }
            collapsible = ta.getBoolean(R.styleable.SettingWidgetSelect_selectCollapsible, false);
            setCornerText(ta.getString(R.styleable.SettingWidgetSelect_selectCornerText));
        }

        applyOptionStyles();
        if (collapsible) {
            arrow.setVisibility(VISIBLE);
            root.setOnClickListener(v -> setExpanded(!expanded, true));
        }
    }

    private static int safeColor(int color, int fallback) {
        return ((color >>> 24) == 0) ? fallback : color;
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private GradientDrawable pill(int fill, float radius) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setColor(fill);
        d.setCornerRadius(radius);
        return d;
    }

    /**
     * 用纯 TextView 实现分段胶囊：MaterialButton 在本项目动态取色主题下文字不绘制，
     * 这里背景、文字颜色和文字大小全部显式字面量/像素，绕开 Material 按钮渲染链。
     */
    private void addOptionButton(String label, int index) {
        TextView button = new TextView(getContext());
        button.setText(label);
        button.setTag(index);
        button.setGravity(Gravity.CENTER);
        button.setSingleLine(true);
        button.setIncludeFontPadding(false);
        button.setTypeface(Typeface.DEFAULT, Typeface.NORMAL);
        // COMPLEX_UNIT_PX 传入实测像素，避免再受 sp/fontScale 或主题 textAppearance 影响
        button.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                14f * getResources().getDisplayMetrics().scaledDensity);
        button.setClickable(true);
        button.setFocusable(true);
        button.setMinimumHeight(0);
        button.setMinimumWidth(0);
        button.setPadding(dp(8), 0, dp(8), 0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(44), 1f);
        lp.setMargins(dp(3), dp(2), dp(3), dp(2));
        button.setLayoutParams(lp);
        button.setOnClickListener(v -> {
            int idx = (Integer) v.getTag();
            if (idx == selectedIndex) return;
            selectedIndex = idx;
            applyOptionStyles();
            refreshDescription();
            if (optionListener != null) optionListener.onOptionSelected(idx);
        });
        group.addView(button);
    }

    private void applyOptionStyles() {
        float radius = dp(22);
        for (int i = 0; i < group.getChildCount(); i++) {
            TextView b = (TextView) group.getChildAt(i);
            boolean selected = i == selectedIndex;
            int fill = selected ? primaryColor : surfaceColor;
            int text = selected ? onPrimaryColor : primaryColor;
            // 极端情况下若主题给的前景背景同色，强制改成高对比黑/白
            if (text == fill) text = selected ? 0xFFFFFFFF : 0xFF111111;
            if ((text >>> 24) == 0) text = selected ? 0xFFFFFFFF : 0xFF111111;
            b.setTextColor(text);
            GradientDrawable content = pill(fill, radius);
            GradientDrawable mask = pill(0xFFFFFFFF, radius);
            b.setBackground(new RippleDrawable(
                    ColorStateList.valueOf(0x1F000000), content, mask));
            b.invalidate();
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

    public void setOnOptionSelectedListener(OnOptionSelectedListener listener) {
        this.optionListener = listener;
    }

    public void checkIndex(int index) {
        View child = group.getChildAt(index);
        if (child == null) return;
        selectedIndex = index;
        applyOptionStyles();
        refreshDescription();
    }

    public int getSelectedIndex() {
        return selectedIndex;
    }

    public void setExpanded(boolean value, boolean animate) {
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
        if (child instanceof TextView) current = ((TextView) child).getText();
        description.setText(current);
        description.setTextColor(primaryColor);
        description.setVisibility(current == null || current.length() == 0 ? GONE : VISIBLE);
    }
}
