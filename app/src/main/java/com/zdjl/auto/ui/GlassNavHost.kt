package com.zdjl.auto.ui

import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.platform.LocalContext
import top.yukonga.miuix.kmp.basic.NavigationItem
import top.yukonga.miuix.kmp.theme.MiuixTheme
import com.zdjl.auto.ui.miuix.bottombar.liquid.IosLiquidGlassNavigationBar

/**
 * v2.37.74 XGesture 玻璃底栏的 Compose 桥接层。
 *
 * 液态玻璃导航本体（IosLiquidGlassNavigationBar + 动画/材质）是从
 * XGesture（qpst4/XGesture）的 ui/miuix/bottombar 包原样搬来的，
 * 这里只负责把我们 View 侧的「菜单项 + 选中态」接进 Compose 世界。
 */
object NavBridge {

    /** 点击回调（Java 侧可传入的简单接口）。 */
    interface OnNavItemClick {
        fun invoke(idx: Int)
    }

    /**
     * v2.37.75 修复底栏消失：Java 侧只把 ComposeView 设为 VISIBLE，
     * 但从未 setContent——Compose 内容是空的，整条底栏不渲染。
     * 在这里统一绑定组合内容。
     */
    @JvmStatic
    fun bind(view: androidx.compose.ui.platform.ComposeView) {
        view.setContent { MiuixGlassNav() }
    }

    internal val selState = mutableIntStateOf(0)
    internal val itemsState = mutableStateOf(emptyList<Pair<Int, String>>())
    private var clickListener: OnNavItemClick? = null

    @JvmStatic
    fun setSelectedIndex(idx: Int) {
        selState.intValue = idx
    }

    @JvmStatic
    fun setItems(iconRes: IntArray, labels: Array<String>) {
        itemsState.value = iconRes.mapIndexed { i, r -> r to labels[i] }
    }

    @JvmStatic
    fun setOnItemClick(l: OnNavItemClick?) {
        clickListener = l
    }

    internal fun notifyClick(idx: Int) {
        clickListener?.invoke(idx)
    }
}

@Composable
fun MiuixGlassNav() {
    val ctx = LocalContext.current
    // 跟随系统深色模式（XGesture 里对应 LocalAppDarkTheme）
    val isDark = (ctx.resources.configuration.uiMode
            and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    MiuixTheme {
        val navigationItems = NavBridge.itemsState.value.map { (iconRes, label) ->
            NavigationItem(
                label = label,
                icon = ImageVector.vectorResource(iconRes),
            )
        }
        // 与 XGesture 的 MiuixFloatingBottomNavBar 等价接线：
        // backdrop 传 null（View 世界拿不到 LayerBackdrop），组件退化为纯材质胶囊；
        // 指示器/按压/拖拽预览动画全部由组件内部驱动
        IosLiquidGlassNavigationBar(
            items = navigationItems,
            selectedIndex = NavBridge.selState.intValue,
            onItemClick = { idx -> NavBridge.notifyClick(idx) },
            backdrop = null,
            isBlurActive = false,
            isDark = isDark,
            showLabels = true,
        )
    }
}
