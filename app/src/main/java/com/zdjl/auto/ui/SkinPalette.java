package com.zdjl.auto.ui;

/**
 * v2.37.21 已废弃——本方案的实现已迁到 {@link Skin}。
 *
 * <p>保留这个空壳只是为了记录一条走过的死路，免得以后有人重新想一遍：
 * 曾计划用 {@code ResourcesLoader} + {@code ResourcesProvider.loadFromTable}
 * 在运行时给 {@code @color/skin_*} 叠加一张替换色板，好处是连 Activity
 * 都不用重建。实际行不通：
 * <ul>
 *   <li>{@code loadFromTable} 要一个 <b>由 aapt2 编好的 .arsc</b>。
 *       运行时既没有 aapt2，也不可能在设备上现场编一张资源表；</li>
 *   <li>把两套值写成两个同名 XML 放在 {@code values/} 下，aapt2 直接报
 *       <i>Duplicate resources</i>（同限定符下同名资源冲突），这条路也被堵死。</li>
 * </ul>
 *
 * <p>最终采用的方案见 {@link Skin}：令牌不改名、改用「同一组颜色资源，
 * 值由皮肤主题下发」+ Activity 重建，简单、可验证、没有隐藏 API 依赖。
 *
 * @deprecated 无实现，勿引用。
 */
@Deprecated
final class SkinPalette {

    private SkinPalette() {
    }
}
