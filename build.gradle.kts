// AGP 9 起启用「内建 Kotlin」，Kotlin Gradle Plugin 由 AGP 自身提供。
// 这里把 KGP 版本钉在 2.4.10：
//   1) AGP 9.4 内建 Kotlin 默认带 KGP 2.2.10，而本工程用的 Compose 1.12.x
//      这批 2026 版依赖是按 Kotlin 2.4.10 编译的，版本过低会报
//      "compiled with an incompatible version of Kotlin"；
//   2) Compose 编译器插件（kotlin-compose）必须与 KGP 版本严格一致，故同为 2.4.10。
buildscript {
    dependencies {
        classpath("org.jetbrains.kotlin:kotlin-gradle-plugin") {
            version { strictly("2.4.10") }
        }
    }
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
}
