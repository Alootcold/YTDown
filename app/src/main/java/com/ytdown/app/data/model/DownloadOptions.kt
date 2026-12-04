package com.ytdown.app.data.model

/**
 * 一次下载请求的内容选择。
 */
enum class DownloadFormat {
    /** 视频 + 音频：分离下载，完成后尝试合并为单文件。 */
    VIDEO_WITH_AUDIO,

    /** 仅视频轨（无声）。 */
    VIDEO_ONLY,

    /** 仅音频轨。 */
    AUDIO_ONLY,
}

/**
 * 画质偏好。[maxHeight] 为 null 表示不限制，取引擎可提供的最高画质。
 */
enum class QualityPreference(val maxHeight: Int?) {
    BEST(null),
    HD_1080(1080),
    HD_720(720),
    SD_480(480),
}
