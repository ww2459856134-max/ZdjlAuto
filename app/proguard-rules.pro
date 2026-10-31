# 保留无障碍服务（系统通过反射方式实例化，必须保留）
-keep class com.zdjl.auto.service.ZdjlAccessibilityService { *; }

# 保留行号，便于阅读崩溃堆栈
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# ---- S-A6 R8 混淆规则 ----

# 模型类：脚本/动作/触发器 JSON 字段名序列化往返 + 用户数据兼容，
# 保守整体保留（体积损失可接受，正确性优先）
-keep class com.zdjl.auto.model.** { *; }

# 枚举按 name() 序列化/反序列化（valueOf 依赖常量名）
-keepclassmembers enum com.zdjl.auto.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# JSON 解析到的数据类字段
-keep class com.zdjl.auto.data.** { *; }

# 反射/跨进程回调的 service 与 shizuku / 蓝牙通道
-keep class com.zdjl.auto.shizuku.** { *; }
-keep class com.zdjl.auto.ble.** { *; }

# ONNX / ML Kit 的 JNI 层按 native 方法名绑定
-keepclasseswithmembernames class * {
    native <methods>;
}
