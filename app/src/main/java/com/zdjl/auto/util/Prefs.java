package com.zdjl.auto.util;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * SharedPreferences 统一入口（架构解耦 #3：存储收口第一步）。
 *
 * <p>此前 8 个 prefs 文件名散落在 11 个类的常量里，谁在用哪个文件要全局翻。
 * 现在名称集中在这里定义，读写一律走 {@link #of}。
 *
 * <p>文件名与历史版本保持一致（不做数据迁移，升级后旧配置原样生效）：
 * <ul>
 *   <li>{@link #SETTINGS} 主设置（截屏缩放/执行默认值等）</li>
 *   <li>{@link #FLOATING} 悬浮窗开关（历史文件名就叫 "settings"）</li>
 *   <li>{@link #TRIGGER} 外部触发鉴权（token/限流）</li>
 *   <li>{@link #BAIDU_OCR} 百度 OCR 密钥</li>
 *   <li>{@link #PICK} 取色/坐标选取策略</li>
 *   <li>{@link #GLOBAL_VARS} 全局变量（「g.」前缀跨脚本共享）</li>
 *   <li>{@link #HOME_STATS} 首页统计（执行次数等）</li>
 *   <li>{@link #HOME_UI} 首页 UI 状态（排序等）</li>
 * </ul>
 *
 * <p>后续如需整体替换存储方案（如全部加密化/DataStore），只改本文件。
 */
public final class Prefs {

    public static final String SETTINGS = "zdjl_settings";
    public static final String FLOATING = "settings";
    public static final String TRIGGER = "trigger";
    public static final String BAIDU_OCR = "baidu_ocr";
    public static final String PICK = "zdjl_pick";
    public static final String GLOBAL_VARS = "zdjl_global_vars";
    public static final String HOME_STATS = "home_stats";
    public static final String HOME_UI = "home_ui";

    private Prefs() {
    }

    /** 统一读取入口（MODE_PRIVATE；任意 Context 可传，内部处理）。 */
    public static SharedPreferences of(Context context, String name) {
        return context.getApplicationContext()
                .getSharedPreferences(name, Context.MODE_PRIVATE);
    }
}
