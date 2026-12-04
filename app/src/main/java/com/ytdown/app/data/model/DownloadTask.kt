package com.ytdown.app.data.model

/**
 * 持久化的下载任务。任务本身即状态机载体，[state] 保存最新的 [DownloadState]。
 */
data class DownloadTask(
    val id: String,
    val sourceUrl: String,
    val title: String,
    val author: String,
    val thumbnailUrl: String? = null,
    val format: DownloadFormat,
    val quality: QualityPreference,
    /**
     * 用户在「画质选择」弹窗里选定的 format 选择串（如 `"137+140"`）。
     *
     * 为空表示没选过，按 [format] + [quality] 的默认规则取流。
     */
    val formatIds: String? = null,
    /** 解析出来的视频直链。 */
    val videoUrl: String? = null,
    /** 解析出来的音频直链。 */
    val audioUrl: String? = null,
    val containerVideo: String = "mp4",
    val containerAudio: String = "m4a",
    val state: DownloadState = DownloadState(taskId = ""),
)
