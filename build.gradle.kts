// v2.37.74 工具链整体升级以承载 XGesture 玻璃底栏（原样搬运其 Compose 实现）：
// AGP 9.4.1 + Kotlin 2.4.20 + Compose 插件（对齐 qpst4/XGesture 的版本组合）
plugins {
    id("com.android.application") version "9.4.1" apply false
    // AGP 9 自带 Kotlin 支持；compose 编译器插件仍需单独应用
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.20" apply false
}
