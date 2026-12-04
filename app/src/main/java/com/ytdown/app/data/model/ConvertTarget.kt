package com.ytdown.app.data.model

/**
 * 格式转换的目标格式。
 *
 * [isAudio] 决定成品进公共目录的哪一边（Music/YTDown/Converted 还是 Movies/…）。
 */
enum class ConvertTarget(
    /** 展示名（MP4 / MKV / MP3 / M4A）。 */
    val label: String,
    /** 输出文件扩展名（不含点）。 */
    val extension: String,
    /** 是否音频格式。 */
    val isAudio: Boolean,
) {
    MP4("MP4", "mp4", false),
    MKV("MKV", "mkv", false),
    MP3("MP3", "mp3", true),
    M4A("M4A", "m4a", true),
}
