package com.ytdown.app.data.local

import android.content.Context
import com.ytdown.app.data.model.HistoryEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 下载历史持久化（结构与 [TaskStore] 一致：内存缓存 + 原子落盘）。
 */
class HistoryStore(context: Context) {

    private val file = File(context.filesDir, "history.json")
    private val mutex = Mutex()
    private val _entries = MutableStateFlow<List<HistoryEntry>>(emptyList())

    val entries: StateFlow<List<HistoryEntry>> = _entries.asStateFlow()

    suspend fun load(): List<HistoryEntry> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val parsed = if (file.exists()) {
                runCatching {
                    val array = JSONArray(file.readText())
                    (0 until array.length()).mapNotNull { index ->
                        array.optJSONObject(index)?.let { decode(it) }
                    }
                }.getOrDefault(emptyList())
            } else {
                emptyList()
            }
            _entries.value = parsed
            parsed
        }
    }

    suspend fun add(entry: HistoryEntry): Unit = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = (listOf(entry) + _entries.value.filterNot { it.id == entry.id })
                .sortedByDescending { it.completedAt }
            _entries.value = current
            persist(current)
        }
    }

    suspend fun remove(entryId: String): Unit = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = _entries.value.filterNot { it.id == entryId }
            _entries.value = current
            persist(current)
        }
    }

    private fun persist(entries: List<HistoryEntry>) {
        val array = JSONArray()
        entries.forEach { array.put(encode(it)) }
        val payload = array.toString()
        val temp = File(file.parentFile, "${file.name}.tmp")
        runCatching {
            temp.writeText(payload)
            if (!temp.renameTo(file)) {
                file.writeText(payload)
                temp.delete()
            }
        }
    }

    private fun encode(entry: HistoryEntry): JSONObject = JSONObject().apply {
        put("id", entry.id)
        put("title", entry.title)
        put("author", entry.author)
        put("filePath", entry.filePath)
        put("companionPath", entry.companionPath ?: JSONObject.NULL)
        put("sizeBytes", entry.sizeBytes)
        put("durationSeconds", entry.durationSeconds)
        put("thumbnailUrl", entry.thumbnailUrl ?: JSONObject.NULL)
        put("thumbnailRes", entry.thumbnailRes ?: JSONObject.NULL)
        put("completedAt", entry.completedAt)
    }

    private fun decode(json: JSONObject): HistoryEntry? {
        val id = json.optString("id").takeIf { it.isNotEmpty() } ?: return null
        return HistoryEntry(
            id = id,
            title = json.optString("title"),
            author = json.optString("author"),
            filePath = json.optString("filePath"),
            // ⚠️ JSON null 必须翻译成真正的 null：`optString` 会把 JSONObject.NULL
            //   变成字面量字符串 "null"（实测 history.json 里确实出现过
            //   `"companionPath":"null"`，点"分享"就会去分享一个叫 null 的文件）。
            companionPath = json.optStringOrNull("companionPath"),
            sizeBytes = json.optLong("sizeBytes", 0L),
            durationSeconds = json.optLong("durationSeconds", 0L),
            thumbnailUrl = json.optStringOrNull("thumbnailUrl"),
            thumbnailRes = if (json.isNull("thumbnailRes")) null else json.optInt("thumbnailRes"),
            completedAt = json.optLong("completedAt", 0L),
        )
    }

    /** 读一个**可能为 null 的字符串字段**（JSON null ⇒ Kotlin null）。 */
    private fun JSONObject.optStringOrNull(name: String): String? {
        if (isNull(name)) return null
        val value = optString(name)
        if (value.isEmpty() || value == "null") return null
        return value
    }
}
