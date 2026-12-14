plugins {
    id("com.android.application")
    // The Flutter Gradle Plugin must be applied after the Android and Kotlin Gradle plugins.
    id("dev.flutter.flutter-gradle-plugin")
}

android {
    namespace = "com.bubble.water"
    compileSdk = 36
    ndkVersion = flutter.ndkVersion

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    defaultConfig {
        // 咪咕伪装包：包名与官方「咪咕音乐」一致，vivo / OriginOS 的原子随身听
        // 白名单（按包名识别）会把它当系统级音源，媒体卡片按完整样式上岛。
        // 与官方咪咕签名不同，且与本项目其它包名不互通数据。
        applicationId = "cmccwm.mobilemusic"
        // 车机适配：minSdk 22 覆盖安卓 5.1 车机（截图那台 SWF51 车机即 5.1）。
        // 插件库(audio_session/mobile_scanner/shared_preferences)的 minSdk
        // 由 app/AndroidManifest.xml 的 tools:overrideLibrary 覆盖。
        // 写成 21+1 而非字面量 22：Flutter 3.47 迁移脚本会把 16~23 的字面量
        // 强行改回 flutter.minSdkVersion(=24)，表达式可绕过（Gradle 算出 22）。
        // targetSdk 固定 34 规避 Android 16(API36) 对 targetSdk>=35 的强制
        // edge-to-edge 等行为变更，这批变更在部分国产 ROM 上会引起启动即崩。
        minSdk = 21 + 1
        targetSdk = 34
        versionCode = 1127
        versionName = "1.071"
        ndk {
            // 安卓4 车机多为 32 位 armeabi-v7a，必须保留；同时留 arm64 兼容新机。
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }
    }

    signingConfigs {
        create("release") {
            storeFile = file("bubble.jks")
            storePassword = "bubble2026"
            keyAlias = "bubble"
            keyPassword = "bubble2026"
        }
    }

    buildTypes {
        release {
            // 代码加固：R8 混淆 + 代码裁剪（Dart 层另有 --obfuscate）。
            // 资源压缩与 release lint 在 8G 容器里会显著抬高内存峰值，
            // 它们与「防逆向」无关，这里关掉以稳定构建。
            // 8G 容器 + 沙箱代理常驻 3G socket 缓冲时，R8 偶发会被 OOM kill；
            // 提供 -PnoR8=true 作为低内存兜底（Dart 层混淆不受影响）。
            isMinifyEnabled = (project.findProperty("noR8") != "true")
            isShrinkResources = false
            signingConfig = signingConfigs.getByName("release")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    // 体积优化：只保留 arm64 的 .so（这是 arm64 单架构包，
    // 但第三方 AAR 会把 x86_64 / armeabi-v7a 的库一起塞进来，白占 9MB）。
    // 同时把 .so 改成压缩存放（默认 targetSdk>=23 是 Stored 不压缩），
    // 下载体积再降一截；安装时由系统解压，运行无影响。
    packaging {
        jniLibs {
            useLegacyPackaging = true
            // 车机包需保留 armeabi-v7a，只排除 x86 架构。
            excludes += listOf("lib/x86_64/**", "lib/x86_64/*/**", "lib/x86/**", "lib/x86/*/**")
            pickFirsts += listOf("lib/arm64-v8a/libc++_shared.so", "lib/armeabi-v7a/libc++_shared.so")
        }
    }

    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }
}

flutter {
    source = "../.."
}

kotlin {
    compilerOptions {
        jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17
    }
}
