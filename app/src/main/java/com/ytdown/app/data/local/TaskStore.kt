package com.ytdown.app.data.local

import android.content.Context
import com.ytdown.app.data.model.DownloadTask
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File

/**
 * 任务持久化。
 *
 * 采用「内存缓存 + 原子落盘」：UI 读取走 [tasks] 的 StateFlow（同步、无 IO），
 * 写入时先写临时文件再 rename，避免进程被杀时留下半截 JSON。
 */
class TaskStore(context: Context) {

    private val file = File(context.filesDir, "tasks.json")
    private val mutex = Mutex()
    private val _tasks = MutableStateFlow<List<DownloadTask>>(emptyList())

    val tasks: StateFlow<List<DownloadTask>> = _tasks.asStateFlow()

    suspend fun load(): List<DownloadTask> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val parsed = if (file.exists()) {
                runCatching {
                    val array = JSONArray(file.readText())
                    (0 until array.length()).mapNotNull { index ->
                        array.optJSONObject(index)?.let { JsonCodec.decodeTask(it) }
                    }
                }.getOrDefault(emptyList())
            } else {
                emptyList()
            }
            _tasks.value = parsed
            parsed
        }
    }

    suspend fun upsert(task: DownloadTask): Unit = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = _tasks.value.toMutableList()
            val index = current.indexOfFirst { it.id == task.id }
            if (index >= 0) current[index] = task else current.add(0, task)
            _tasks.value = current
            persist(current)
        }
    }

    suspend fun remove(taskId: String): Unit = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = _tasks.value.filterNot { it.id == taskId }
            _tasks.value = current
            persist(current)
        }
    }

    /**
     * 就地修改一条任务记录。
     *
     * 为什么不直接用 [upsert]：[upsert] 是**整条覆盖**，
     * 而任务记录有多处独立写入点（`state` 由下载进度回写、`videoUrl/audioUrl` 由解析结果回写），
     * 各自 `find` 出来的旧副本再整条盖回去 ⇒ **后写的把先写的字段抹掉了**。
     * （实测 `tasks.json` 里 `state.phase` 与 `videoUrl` 就出现过互相矛盾的状态。）
     *
     * ⇒ 改成「读 → 变换 → 写」，且全程在锁内完成 ⇒ 并发写不会丢字段。
     *
     * @param transform 拿到当前记录，返回**改过之后**的记录；返回 null 表示放弃本次修改。
     */
    suspend fun update(
        taskId: String,
        transform: suspend (DownloadTask) -> DownloadTask?,
    ): Unit = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = _tasks.value.toMutableList()
            val index = current.indexOfFirst { it.id == taskId }
            if (index < 0) return@withLock
            val updated = transform(current[index]) ?: return@withLock
            current[index] = updated
            _tasks.value = current
            persist(current)
        }
    }

    fun find(taskId: String): DownloadTask? = _tasks.value.firstOrNull { it.id == taskId }

    private fun persist(tasks: List<DownloadTask>) {
        val array = JSONArray()
        tasks.forEach { array.put(JsonCodec.encodeTask(it)) }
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
}
