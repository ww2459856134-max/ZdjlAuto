plugins {
    id("com.android.application")
    // v2.37.74 XGesture 玻璃底栏需要 Compose（AGP 9 内置 Kotlin，无需 kotlin.android）
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.zdjl.auto"
    // v2.37.74 miuix 0.9.5 玻璃材质要求 compileSdk 37.2（AGP 9 支持小版本号）
    compileSdk = 37
    compileSdkMinor = 2
    // v2.37.55 图片匹配 native 核心（match_core.cpp，OpenMP+向量化）
    ndkVersion = "26.3.11579264"
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    defaultConfig {
        applicationId = "com.zdjl.auto"
        // v2.37.74 miuix 玻璃材质要求 minSdk 33（XGesture 同级要求；旧系统无法装新包）
        minSdk = 33
        targetSdk = 34
        // 必须高于误发布的全量迁移包 202701321，才能让已安装该包的用户直接覆盖回正确 UI
        versionCode = 202701331
        versionName = "2.37.146"
        // 只保留真机 ABI（砍 x86 系省 ~37MB；模拟器回退 ML Kit 引擎）
        ndk {
            abiFilters += listOf("armeabi-v7a", "arm64-v8a")
        }
    }

    buildTypes {
        getByName("release") {
            // S-A6：开启 R8 混淆 + 资源收缩。模型/数据/枚举类已在
            // proguard-rules.pro 整体 keep；发布前仍需真机全功能回归一次
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        viewBinding = true
        // AGP 8.x 起默认不生成 BuildConfig，版本号显示依赖它，需显式开启
        buildConfig = true
        // v2.24.34：Shizuku UserService AIDL
        aidl = true
        // v2.37.74 XGesture 玻璃底栏（Miuix Glass Navigation）
        compose = true
    }
}

dependencies {
    // v2.37.137 UI 样式/组件移植：对齐点击助手（-x）的 Material3 Expressive 组件库版本
    implementation("androidx.appcompat:appcompat:1.8.0")
    implementation("com.google.android.material:material:1.14.0")
    implementation("androidx.constraintlayout:constraintlayout:2.2.0")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("androidx.swiperefreshlayout:swiperefreshlayout:1.1.0")
    implementation("androidx.cardview:cardview:1.0.0")
    // v2.36.11 长按浮起预览：Spring 弹性动画
    implementation("androidx.core:core:1.13.1")
    implementation("androidx.activity:activity:1.9.3")
    // OCR 文字识别（v2.13.0）：ML Kit 内置中文模型，免 Google Play 服务
    implementation("com.google.mlkit:text-recognition-chinese:16.0.1")
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.18.0")
    // v2.24.34：Shizuku（shell uid 注入带压力的 MotionEvent）
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
    // v2.37.135 关于页更新器：纯 Java bspatch 差量合成（后台检查改用 AlarmManager）
    implementation("org.apache.commons:commons-compress:1.26.2")

    // v2.37.74 XGesture 玻璃底栏：Compose + Miuix 玻璃材质（原样搬运其依赖组合）
    implementation(platform("androidx.compose:compose-bom:2026.09.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.activity:activity-compose")
    implementation("top.yukonga.miuix.kmp:miuix-core-android:0.9.5-beta03")
    implementation("top.yukonga.miuix.kmp:miuix-ui-android:0.9.5-beta03")
    implementation("top.yukonga.miuix.kmp:miuix-material-android:0.9.5-beta03")
    implementation("top.yukonga.miuix.kmp:miuix-blur-android:0.9.5-beta03")
    implementation("top.yukonga.miuix.kmp:miuix-glass-android:0.9.5-beta03")

    // 秒表专项：核心纯逻辑单元测试（org.json 在 JVM 上没有 android.jar
    // 桩实现，用真实实现替换；returnDefaultValues 让 android.util.Log 变 no-op）
    testImplementation("junit:junit:4.13.2")
    // v2.37.13 临时诊断：在 JVM 里真实加载 Activity，抓启动期崩溃堆栈
    testImplementation("org.robolectric:robolectric:4.12.2")
    testImplementation("androidx.test:core:1.5.0")
    testImplementation("org.json:json:20231013")
}

android {
    testOptions {
        unitTests.isReturnDefaultValues = true
        // v2.37.13 诊断用：让 Robolectric 能读到真实资源与清单
        unitTests.isIncludeAndroidResources = true
    }
}
