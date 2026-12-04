package com.ytdown.app.data.model

/**
 * 下载任务的阶段。状态机由 [DownloadRepository] 单点维护，UI 只读。
 */
enum class DownloadPhase {
    /** 已入队，等待调度。 */
    QUEUED,

    /** 正在调用解析引擎换取直链（不产生任何下载流量）。 */
    RESOLVING,

    /** 正在下载音视频分片。 */
    DOWNLOADING,

    /** 分片完成，正在合并（无可用 ffmpeg 时会跳过）。 */
    MERGING,

    /** 已完成。 */
    COMPLETED,

    /** 失败，可重试。 */
    FAILED,

    /** 用户暂停，可断点续传。 */
    PAUSED,

    /** 已取消。 */
    CANCELLED,
}

/**
 * 失败的归类。`null` = 普通失败（网络断了、引擎挂了……）。
 *
 * 只有一种需要 UI 特别对待：**上游返回了拦截页**。
 */
enum class DownloadErrorKind {
    /**
     * 服务端返回的不是媒体流，而是 HTML / JSON 拦截页。
     *
     * 未导入 Cookies 时 YouTube 的 CDN 直链不返回 403，而是返回一份约
     * **2.7 MB** 的拦截页 ⇒ 用户必须去设置里导入 Cookies 才能下。
     */
    BLOCKED,
}

/**
 * 全局唯一的下载状态载体。
 *
 * 设计约束（对应产品红线 3）：
 * 1. 进度是**纯派生值**，不存在独立的 progress 字段，因此不可能出现
 *    「进度条先跳 100% 再退回 20%」这种双写不同步的问题。
 * 2. 视频与音频的总大小在进入 [DownloadPhase.DOWNLOADING] 之前一次性冻结，
 *    一旦有分母变化，加权公式的分母与分子同时变化，进度保持单调。
 * 3. 字节计数只增不减（由仓库层做 max 保护），跨进程重试同样单调。
 */
data class DownloadState(
    val taskId: String,
    val phase: DownloadPhase = DownloadPhase.QUEUED,
    val title: String = "",
    val author: String = "",
    val sourceUrl: String = "",
    val videoBytes: Long = 0L,
    val videoTotalBytes: Long = 0L,
    val audioBytes: Long = 0L,
    val audioTotalBytes: Long = 0L,
    /** 瞬时网速（字节/秒），由 1 秒滑动窗口计算，起始即为 0。 */
    val bytesPerSecond: Double = 0.0,
    /** 预计剩余毫秒，网速为 0 时为 null。 */
    val etaMillis: Long? = null,
    val outputPath: String? = null,
    /** 音视频分离且无法合并时，音频单独存放的位置。 */
    val companionPath: String? = null,
    val errorMessage: String? = null,
    /** 失败归类（普通失败为 null）；UI 据此决定要不要弹「去导入 Cookies」的提示。 */
    val errorKind: DownloadErrorKind? = null,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
) {
    /** 分母：视频总大小 + 音频总大小。 */
    val totalBytes: Long get() = videoTotalBytes + audioTotalBytes

    /** 分子：视频已下载 + 音频已下载。 */
    val downloadedBytes: Long get() = videoBytes + audioBytes

    /** 字节加权总进度，取值 0f..1f。 */
    val progress: Float
        get() = if (totalBytes <= 0L) {
            0f
        } else {
            (downloadedBytes.toDouble() / totalBytes.toDouble()).coerceIn(0.0, 1.0).toFloat()
        }

    /** 总大小未知（服务端未返回 Content-Length）时进度无法计算。 */
    val hasKnownSize: Boolean get() = totalBytes > 0L

    val isActive: Boolean
        get() = phase == DownloadPhase.RESOLVING ||
            phase == DownloadPhase.DOWNLOADING ||
            phase == DownloadPhase.MERGING

    val isCompleted: Boolean get() = phase == DownloadPhase.COMPLETED
    val isFailed: Boolean get() = phase == DownloadPhase.FAILED
    val isPaused: Boolean get() = phase == DownloadPhase.PAUSED
    val isCancelled: Boolean get() = phase == DownloadPhase.CANCELLED

    /** 终态：不再有后续状态流转。 */
    val isTerminal: Boolean
        get() = phase == DownloadPhase.COMPLETED ||
            phase == DownloadPhase.FAILED ||
            phase == DownloadPhase.CANCELLED
}
