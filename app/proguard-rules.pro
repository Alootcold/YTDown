# ============ OkHttp / Okio (你原有的) ============
-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn okio.**

# ============ WorkManager (你原有的) ============
-keep class * extends androidx.work.Worker
-keep class * extends androidx.work.ListenableWorker { <init>(...); }

# ============ yt-dlp / youtubedl-android (保命核心！) ============
-keep class com.yausername.** { *; }
-keep class org.schabi.newpipe.** { *; }
-dontwarn com.yausername.**
-dontwarn org.schabi.newpipe.**

# ============ FFmpeg / ffmpeg-kit (保命核心！) ============
-keep class com.arthenica.** { *; }
-keep class com.arthenica.ffmpegkit.** { *; }
-keep class com.arthenica.mobileffmpeg.** { *; }
-dontwarn com.arthenica.**

# ============ backdrop / Liquid Glass 库 (防底栏崩) ============
-keep class com.kyant.backdrop.** { *; }
-keep class io.github.kyant0.** { *; }
-dontwarn com.kyant.backdrop.**
-dontwarn io.github.kyant0.**

# ============ 协程 (防反射挂) ============
-keepclassmembers class kotlinx.coroutines.** { *; }
-dontwarn kotlinx.coroutines.**

# ============ 所有 native 方法保活 ============
-keepclasseswithmembernames class * {
    native <methods>;
}

# ============ 枚举保活 ============
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# ============ 你的数据模型 (被序列化用到的) ============
# 注意：这里的包名 com.ytdown.app.data.model 要换成你真实的模型类包名
-keep class com.ytdown.app.** { *; }

# ============ 终极保命：防止 R8 胡乱优化 ============
-dontoptimize

# ============ 针对 youtubedl-android 及其底层依赖的保活 ============
-keep class com.yausername.** { *; }
-keep class com.yausername.youtubedl_common.** { *; }
-dontwarn com.yausername.**

# 保活解压库和文件操作相关的类（解决 class rf is not a concrete class）
-keep class java.util.zip.** { *; }
-keep class kotlin.io.** { *; }
-keep class kotlin.collections.** { *; }

# ============ 解决 Jackson 在 Android 上的缺失类报错 ============
-dontwarn java.beans.ConstructorProperties
-dontwarn java.beans.Transient
-dontwarn com.fasterxml.jackson.databind.ext.Java7SupportImpl
