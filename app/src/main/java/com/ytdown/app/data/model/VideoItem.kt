package com.ytdown.app.data.model

import androidx.annotation.DrawableRes

/**
 * 目录条目的媒体形态。
 *
 * 首页顶部的三个分段（视频 + 音频 / 仅视频 / 仅音频）就是靠它过滤列表：
 * - 「视频 + 音频」= 全部条目（视频与音频混排）；
 * - 「仅视频」= 只留 [VIDEO]；
 * - 「仅音频」= 只留 [AUDIO]。
 */
enum class MediaKind {
    /** 视频条目：演示、录屏、教程等有声视频。 */
    VIDEO,

    /** 音频条目：音乐、播客、有声书等纯音频内容。 */
    AUDIO,
}

/**
 * 首页 / 详情页展示的视频条目。
 *
 * [thumbnailUrl] 与 [thumbnailRes] 至少有一个非空：前者是网络封面（接入真实 API 后使用），
 * 后者是离线占位封面，保证原型阶段在没有网络时依然是一张完整界面。
 */
data class VideoItem(
    val id: String,
    val title: String,
    val author: String,
    val sourceUrl: String,
    val durationSeconds: Long,
    val viewCount: Long,
    val likeCount: Long,
    val thumbnailUrl: String? = null,
    @DrawableRes val thumbnailRes: Int? = null,
    val publishedAt: String = "",
    /**
     * 条目的媒体形态；首页分段切换据此过滤列表。
     * 默认按**视频**处理（绝大多数条目都是视频），音频条目显式标 [MediaKind.AUDIO]。
     */
    val mediaKind: MediaKind = MediaKind.VIDEO,
    /**
     * 解析时拿到的全部可选下载方案（画质弹窗的数据源）。
     *
     * 存在条目里 ⇒ 点下载弹窗时**不需要再发一次解析请求**，
     * 弹窗立刻就能列出这个视频自己支持的每一档分辨率。
     */
    val options: List<DownloadOption> = emptyList(),
)
