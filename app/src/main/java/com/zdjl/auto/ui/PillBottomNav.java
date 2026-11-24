package com.zdjl.auto.ui;

import android.content.Context;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * v2.37.67 XGesture 式悬浮胶囊底部导航（照搬其视觉规格）：
 *
 * <p>XGesture 用的是 Miuix Compose GlassNavigationBar（悬浮胶囊：图标+文字居中、
 * 选中深色/未选中灰色、无胶囊指示器）。Material 的 BottomNavigationView 自带
 * 80dp 高度和固定内距，套胶囊外壳会显胖，所以这里完全自绘：
 *
 * <ul>
 *   <li>胶囊高 56dp，四个 tab 均分宽度，每项图标 24dp + 文字 12sp 竖排居中</li>
 *   <li>选中 #1B1B1F（近黑），未选中 #79747E（灰），无指示器、无蓝色高亮</li>
 *   <li>菜单数据仍来自 res/menu/bottom_nav_menu.xml，支持运行期
 *       removeItem/setTitle/setIcon 后调用 {@link #rebuildItems()} 重建</li>
 * </ul>
 */
public class PillBottomNav extends LinearLayout {

    /** 选中项回调，签名对齐原 BottomNavigationView 的监听器，MainActivity 可平滑替换。 */
    public interface OnItemSelectedListener {
        boolean onNavigationItemSelected(MenuItem item);
    }

    private final MenuHolder menuHolder;
    private final List<Integer> itemIds = new ArrayList<>();
    private OnItemSelectedListener listener;
    private int selectedId = 0;
    private int colorActive;
    private int colorInactive;

    /** 延迟持有的 Menu（PopupMenu 内部 MenuBuilder），便于皮肤切换时改菜单。 */
    private static final class MenuHolder {
        android.view.Menu menu;
    }

    public PillBottomNav(Context context, AttributeSet attrs) {
        super(context, attrs);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);

        colorActive = 0xFF1B1B1F;
        colorInactive = 0xFF79747E;

        // 读 app:menu 属性（复用 Material 已声明的同名 attr，不重复定义 format）
        int menuRes = 0;
        if (attrs != null) {
            TypedValue tv = new TypedValue();
            // 手动解析 app:menu：命名空间下 attr 名为 "menu"
            for (int i = 0; i < attrs.getAttributeCount(); i++) {
                String name = attrs.getAttributeName(i);
                if ("menu".equals(name)) {
                    tv.data = 0;
                    menuRes = attrs.getAttributeResourceValue(i, 0);
                }
            }
        }
        menuHolder = new MenuHolder();
        if (menuRes != 0) {
            PopupMenu pm = new PopupMenu(context, this);
            pm.getMenuInflater().inflate(menuRes, pm.getMenu());
            menuHolder.menu = pm.getMenu();
        }
    }

    /** 供皮肤切换后（菜单项被增删/改名/换图标）重建条目。 */
    public void rebuildItems() {
        removeAllViews();
        itemIds.clear();
        if (menuHolder.menu == null) {
            return;
        }
        for (int i = 0; i < menuHolder.menu.size(); i++) {
            MenuItem item = menuHolder.menu.getItem(i);
            if (item == null || !item.isVisible()) {
                continue;
            }
            addView(buildItemView(item));
            itemIds.add(item.getItemId());
        }
        // 重建后恢复选中态
        select(selectedId, false);
    }

    private View buildItemView(final MenuItem item) {
        Context ctx = getContext();
        LinearLayout it = new LinearLayout(ctx);
        it.setOrientation(VERTICAL);
        it.setGravity(Gravity.CENTER);
        LayoutParams lp = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins(0, dp(4), 0, dp(4));
        it.setLayoutParams(lp);
        it.setPadding(0, dp(2), 0, dp(2));
        // 按压反馈：无边界 ripple
        TypedValue tv = new TypedValue();
        ctx.getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, tv, true);
        if (tv.resourceId != 0) {
            it.setBackgroundResource(tv.resourceId);
        }
        it.setTag(item.getItemId());

        ImageView icon = new ImageView(ctx);
        LayoutParams ilp = new LayoutParams(dp(24), dp(24));
        icon.setLayoutParams(ilp);
        Drawable d = item.getIcon();
        if (d != null) {
            icon.setImageDrawable(d.mutate());
        }
        it.addView(icon);

        TextView label = new TextView(ctx);
        label.setText(item.getTitle());
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        label.setMaxLines(1);
        LayoutParams tlp = new LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = dp(2);
        label.setLayoutParams(tlp);
        it.addView(label);

        it.setOnClickListener(v -> select(item.getItemId(), true));
        return it;
    }

    /** 切换选中项；fire=false 时只刷视觉（程序化切 tab 用）。 */
    private void select(int id, boolean fire) {
        selectedId = id;
        for (int i = 0; i < getChildCount(); i++) {
            View v = getChildAt(i);
            boolean sel = v.getTag() instanceof Integer && (Integer) v.getTag() == id;
            ViewGroup box = (ViewGroup) v;
            ImageView icon = (ImageView) box.getChildAt(0);
            TextView label = (TextView) box.getChildAt(1);
            int c = sel ? colorActive : colorInactive;
            icon.setColorFilter(c, PorterDuff.Mode.SRC_IN);
            label.setTextColor(c);
        }
        if (fire && listener != null) {
            MenuItem item = menuHolder.menu != null ? menuHolder.menu.findItem(id) : null;
            if (item != null) {
                listener.onNavigationItemSelected(item);
            }
        }
    }

    public void setOnItemSelectedListener(OnItemSelectedListener l) {
        listener = l;
    }

    /** 程序化选中某个菜单项（只刷视觉，不触发监听器）。 */
    public void setSelectedItemId(int id) {
        select(id, false);
    }

    public int getSelectedItemId() {
        return selectedId;
    }

    public android.view.Menu getMenu() {
        return menuHolder.menu;
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }
}
