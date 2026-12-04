package com.ytdown.app.data.model

/**
 * 解析后可供用户选择的下载方案。
 *
 * 每个方案对应 yt-dlp 的 **format 选择串**（如 `"137+140"`）：
 * 用户在弹窗里选定后，format id 会写进下载任务，
 * 解析时按它**精确取流** —— 保证「选了什么就下什么」，
 * 而不是重新按默认规则挑一遍。
 */
data class DownloadOption(
    val kind: DownloadOptionKind,
    /** 分辨率标签，如 "1080p"；纯音频方案为 null。 */
    val resolution: String?,
    /** 容器格式，如 "M4A"、"WEBM"。 */
    val container: String,
    /** 补充说明，如码率 / 编码。 */
    val detail: String?,
    /** yt-dlp 的 format 选择串；视频+音频为 `"视频id+音频id"`。 */
    val formatIds: String,
)

/** 下载方案的类型。 */
enum class DownloadOptionKind {
    /** 最高分辨率，视频 + 音频（下载后由 ffmpeg 无转码合并）。 */
    VIDEO_WITH_AUDIO,

    /** 最高分辨率，仅视频轨（无声）。 */
    VIDEO_ONLY,

    /** 最高音质，仅音频轨。 */
    AUDIO_ONLY,
}
