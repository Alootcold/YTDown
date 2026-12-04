package com.ytdown.app.data.local

import com.ytdown.app.data.model.DownloadErrorKind
import com.ytdown.app.data.model.DownloadFormat
import com.ytdown.app.data.model.DownloadPhase
import com.ytdown.app.data.model.DownloadState
import com.ytdown.app.data.model.DownloadTask
import com.ytdown.app.data.model.QualityPreference
import org.json.JSONObject

/**
 * 任务 / 历史的 JSON 编解码。
 *
 * 刻意不使用反射式序列化框架：字段少、格式稳定，手写编解码可避免
 * 混淆器混淆后字段名变化，也方便排查落盘文件。
 */
internal object JsonCodec {

    fun encodeTask(task: DownloadTask): JSONObject = JSONObject().apply {
        put("id", task.id)
        put("sourceUrl", task.sourceUrl)
        put("title", task.title)
        put("author", task.author)
        put("thumbnailUrl", task.thumbnailUrl ?: JSONObject.NULL)
        put("format", task.format.name)
        put("quality", task.quality.name)
        put("formatIds", task.formatIds ?: JSONObject.NULL)
        put("videoUrl", task.videoUrl ?: JSONObject.NULL)
        put("audioUrl", task.audioUrl ?: JSONObject.NULL)
        put("containerVideo", task.containerVideo)
        put("containerAudio", task.containerAudio)
        put("state", encodeState(task.state))
    }

    fun decodeTask(json: JSONObject): DownloadTask? {
        val id = json.optString("id").takeIf { it.isNotEmpty() } ?: return null
        return DownloadTask(
            id = id,
            sourceUrl = json.optString("sourceUrl"),
            title = json.optString("title"),
            author = json.optString("author"),
            thumbnailUrl = json.optStringOrNull("thumbnailUrl"),
            format = enumOrDefault(json.optString("format"), DownloadFormat.entries, DownloadFormat.VIDEO_WITH_AUDIO),
            quality = enumOrDefault(json.optString("quality"), QualityPreference.entries, QualityPreference.BEST),
            formatIds = json.optStringOrNull("formatIds"),
            videoUrl = json.optStringOrNull("videoUrl"),
            audioUrl = json.optStringOrNull("audioUrl"),
            containerVideo = json.optString("containerVideo").ifEmpty { "mp4" },
            containerAudio = json.optString("containerAudio").ifEmpty { "m4a" },
            state = json.optJSONObject("state")?.let { decodeState(it, id) }
                ?: DownloadState(taskId = id),
        )
    }

    fun encodeState(state: DownloadState): JSONObject = JSONObject().apply {
        // ★ 标题/作者/来源**必须持久化**：不存的话，App 一重启
        //   restore() 读回来的状态全是空标题 ⇒ 下载页渲染出一排
        //   「没有标题、0 B、0 MB/s」的幽灵任务。
        put("title", state.title)
        put("author", state.author)
        put("sourceUrl", state.sourceUrl)
        put("phase", state.phase.name)
        put("videoBytes", state.videoBytes)
        put("videoTotalBytes", state.videoTotalBytes)
        put("audioBytes", state.audioBytes)
        put("audioTotalBytes", state.audioTotalBytes)
        put("bytesPerSecond", state.bytesPerSecond)
        put("etaMillis", state.etaMillis ?: JSONObject.NULL)
        put("outputPath", state.outputPath ?: JSONObject.NULL)
        put("companionPath", state.companionPath ?: JSONObject.NULL)
        put("errorMessage", state.errorMessage ?: JSONObject.NULL)
        put("errorKind", state.errorKind?.name ?: JSONObject.NULL)
        put("createdAt", state.createdAt)
        put("updatedAt", state.updatedAt)
    }

    fun decodeState(json: JSONObject, taskId: String): DownloadState = DownloadState(
        taskId = taskId,
        title = json.optString("title"),
        author = json.optString("author"),
        sourceUrl = json.optString("sourceUrl"),
        phase = enumOrDefault(json.optString("phase"), DownloadPhase.entries, DownloadPhase.QUEUED),
        videoBytes = json.optLong("videoBytes", 0L),
        videoTotalBytes = json.optLong("videoTotalBytes", 0L),
        audioBytes = json.optLong("audioBytes", 0L),
        audioTotalBytes = json.optLong("audioTotalBytes", 0L),
        bytesPerSecond = json.optDouble("bytesPerSecond", 0.0),
        etaMillis = if (json.isNull("etaMillis")) null else json.optLong("etaMillis"),
        outputPath = json.optStringOrNull("outputPath"),
        companionPath = json.optStringOrNull("companionPath"),
        errorMessage = json.optStringOrNull("errorMessage"),
        errorKind = json.optStringOrNull("errorKind")
            ?.let { name -> DownloadErrorKind.entries.firstOrNull { it.name == name } },
        createdAt = json.optLong("createdAt", 0L),
        updatedAt = json.optLong("updatedAt", 0L),
    )

    /**
     * 读一个**可能为 null 的字符串字段**。
     *
     * ⚠️ **不能用 `optString(name).takeIf { it.isNotEmpty() }`**：
     * `JSONObject.NULL`（也就是 `JSONObject.put(key, JSONObject.NULL)` 写出去的 null）
     * 经 `optString` 会变成**字面量字符串 `"null"`**，不是空串 ⇒
     * `takeIf { isNotEmpty }` 判定通过 ⇒ `"null"` 被当成真实值留下。
     *
     * 实测后果：`tasks.json` 里出现过 `"videoUrl":"null"`、`"formatIds":"null"`，
     * 于是解析器拿着一串字面量 `"null"` 去取流，永远取不到流。
     *
     * ⇒ JSON null 一律翻译成 Kotlin 的 `null`。
     */
    private fun JSONObject.optStringOrNull(name: String): String? {
        if (isNull(name)) return null
        val value = optString(name)
        if (value.isEmpty() || value == "null") return null
        return value
    }

    private fun <T : Enum<T>> enumOrDefault(
        name: String,
        values: List<T>,
        default: T,
    ): T = values.firstOrNull { it.name == name } ?: default
}
