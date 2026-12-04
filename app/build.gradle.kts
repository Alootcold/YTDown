import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    // AGP 9 的内建 Kotlin 已负责编译 Kotlin 源码，无需再应用 org.jetbrains.kotlin.android
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.ytdown.app"
    // Android 17 (API 37)：backdrop 2.0.1 及 Compose 1.12.x 等 2026 版依赖
    // 强制要求 compileSdk 37 + AGP ≥ 9.1（见 gradle/libs.versions.toml 说明）。
    compileSdk = 37

    defaultConfig {
        applicationId = "com.ytdown.app"
        minSdk = 31          // Android 12
        targetSdk = 36       // 保持现有运行时行为；Android 17 上行为不变
        versionCode = 300
        versionName = "3.0.0"

        // 解析引擎的版本检查地址：yt-dlp 官方 GitHub Release API。
        // 返回的 assets 里名为 "yt-dlp" 的那个是 Python 脚本（约 3MB），
        // 正是 Android 端需要的形态；其余 yt-dlp_linux / yt-dlp.exe 是桌面系统专用的。
        // 详见 data/engine/EngineRelease.kt 的注释。
        buildConfigField(
            "String",
            "ENGINE_MANIFEST_URL",
            "\"https://api.github.com/repos/yt-dlp/yt-dlp/releases/latest\"",
        )

        // yt-dlp 引擎以「Python 运行时 + ffmpeg」的原生库形式随 APK 内置，
        // 每个 ABI 分别打包（arm64-v8a 约 50MB，四个 ABI 约 200MB）。
        // 因此只保留真机与模拟器常用的两种 ABI，避免 APK 体积失控。
        ndk {
            abiFilters += listOf("arm64-v8a", "x86_64")
        }
    }

    // 多语言白名单：显式排除日语（ja）以及其它未翻译语种。
    // AGP 8.7 起 resourceConfigurations 已弃用，改用官方推荐的 localeFilters。
    androidResources {
        localeFilters += listOf("en", "zh-rCN", "zh-rTW")
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
            // ★ 调试变体用**独立包名**（com.ytdown.app.dbg）。
            //   好处：手机上已装的**正式签名版**不用卸载就能共存，
            //   调试不会覆盖正式版的数据（已更新的引擎 / 设置 / 下载记录都在）。
            //   ⚠ 只有 debug 变体带这个后缀，release 的 applicationId 不变，
            //      所以上架包名依旧是 com.ytdown.app，不受影响。
            applicationIdSuffix = ".dbg"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
        // 解析引擎需要从 nativeLibraryDir 里读取解压出来的 Python 运行时
        // （libpython.zip.so）与 ffmpeg（libffmpeg.so），因此必须保留
        // 「安装时解压 .so」这一行为。AGP 8+ 用 useLegacyPackaging 表达，
        // 它等价于清单里的 android:extractNativeLibs="true"。
        jniLibs {
            useLegacyPackaging = true
        }
    }
}

// Kotlin 2.x：android.kotlinOptions 已弃用，改用顶层 kotlin { compilerOptions }
kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    // 官方预测式返回适配：activity ≥ 1.6.0 / activity-compose ≥ 1.8.0。
    // 应用层不注册任何返回回调，手势由 NavHost 内建处理器接管。
    implementation(libs.androidx.activity)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)
    debugImplementation(libs.androidx.ui.tooling)

    implementation(libs.androidx.navigation.compose)
    // 系统预测式返回事件（NavigationEvent.EDGE_LEFT / EDGE_RIGHT）：
    // navigation-compose 只在 runtime 作用域传递它，编译期要直接引用常量必须显式引入
    implementation(libs.androidx.navigationevent)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.datastore.preferences)

    implementation(libs.okhttp)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.coil.compose)

    // 液态玻璃：真实背景折射 + 景深模糊 + 色散（Android 13+ AGSL，12 降级为基础模糊）
    implementation(libs.backdrop)
    // 官方 LiquidBottomTabs 使用的 Capsule() 形状（backdrop 仅 runtime 传递，需显式引入）
    implementation(libs.kyant.shapes)

    // 解析引擎：APK 内置 Python 运行时 + yt-dlp 脚本（只解析直链，不参与下载）
    implementation(libs.youtubedl.library)
    // 引擎运行期需要 ffmpeg（合并音视频），单独成制品
    implementation(libs.youtubedl.ffmpeg)
}
