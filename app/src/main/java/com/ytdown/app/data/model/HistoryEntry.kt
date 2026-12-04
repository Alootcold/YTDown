package com.ytdown.app.data.model

import androidx.annotation.DrawableRes

/**
 * 一条下载完成的记录。
 */
data class HistoryEntry(
    val id: String,
    val title: String,
    val author: String,
    val filePath: String,
    /** 音视频分离且未合并时，音频文件路径。 */
    val companionPath: String? = null,
    val sizeBytes: Long,
    val durationSeconds: Long,
    val thumbnailUrl: String? = null,
    @DrawableRes val thumbnailRes: Int? = null,
    val completedAt: Long,
)
