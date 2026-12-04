package com.ytdown.app.data.repository

import com.ytdown.app.data.model.MediaKind
import com.ytdown.app.data.model.VideoItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 首页目录。
 *
 * ⚠️ **不含任何演示数据** —— 初始就是空列表。
 * 目录里的每一条都来自用户粘贴链接后的真实解析结果
 * （[com.ytdown.app.data.engine.YtDlpManager] 的 `--dump-json`）。
 *
 * 目录是**视频与音频混排**的（对齐 YouTube 的真实形态：技术视频 + 播客 + 音乐）。
 * 首页顶部的三个分段靠 [VideoItem.mediaKind] 过滤：
 * - 「视频 + 音频」= 全部条目；
 * - 「仅视频」= 只留 [MediaKind.VIDEO]；
 * - 「仅音频」= 只留 [MediaKind.AUDIO]。
 */
class CatalogRepository {

    private val _items = MutableStateFlow<List<VideoItem>>(emptyList())

    /** 首页列表数据源（初始为空）。 */
    val items: StateFlow<List<VideoItem>> = _items.asStateFlow()

    fun find(videoId: String): VideoItem? = _items.value.firstOrNull { it.id == videoId }

    /**
     * 把新解析出来的条目插到列表**最前面**。
     *
     * 同 id 的旧条目会被替换而不是并存 —— 首页 LazyColumn 用 id 当 key，
     * 重复 key 会直接崩列表。
     */
    fun upsert(item: VideoItem) {
        _items.value = listOf(item) + _items.value.filterNot { it.id == item.id }
    }

    /**
     * 从首页列表移除一个条目。
     *
     * 触发下载后立刻调用：避免用户对着同一个视频反复点下载。
     *
     * ⚠️ 只影响**首页目录**，不影响下载任务：
     * - 任务本身在 [DownloadRepository] 里，照常在后台跑；
     * - 下载页读的是任务状态流，不读这里；
     * - 详情页用进入时的快照兜住，移除后依然能正常显示与显示进度。
     */
    fun removeVideoFromHome(videoId: String) {
        val current = _items.value
        if (current.none { it.id == videoId }) return
        _items.value = current.filterNot { it.id == videoId }
    }
}
