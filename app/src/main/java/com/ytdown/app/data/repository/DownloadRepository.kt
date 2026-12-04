package com.ytdown.app.data.repository

import android.content.Context
import android.os.SystemClock
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.ytdown.app.data.local.HistoryStore
import com.ytdown.app.data.local.TaskStore
import com.ytdown.app.data.model.DownloadFormat
import com.ytdown.app.data.model.DownloadPhase
import com.ytdown.app.data.model.DownloadState
import com.ytdown.app.data.model.DownloadTask
import com.ytdown.app.data.model.HistoryEntry
import com.ytdown.app.data.model.QualityPreference
import com.ytdown.app.data.model.VideoItem
import com.ytdown.app.data.resolver.ResolveRequest
import com.ytdown.app.data.resolver.ResolvedStream
import com.ytdown.app.data.resolver.VideoResolver
import com.ytdown.app.core.taskDirectory
import com.ytdown.app.download.DownloadWorker
import com.ytdown.app.download.SpeedMeter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * 下载仓库：**整个应用唯一允许写 [DownloadState] 的地方**。
 *
 * 职责：
 * - 创建 / 暂停 / 取消 / 重试任务，并把任务交给 WorkManager；
 * - 汇总音视频两条分片的字节数，按字节加权派生出唯一的进度值；
 * - 用 1 秒滑动窗口换算瞬时网速；
 * - 持久化任务与历史。
 */
class DownloadRepository(
    private val context: Context,
    private val taskStore: TaskStore,
    private val historyStore: HistoryStore,
    private val resolver: VideoResolver,
) {

    private val workManager: WorkManager by lazy { WorkManager.getInstance(context) }

    /** 后台命令（清理分片目录等）使用的进程级作用域。 */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _states = MutableStateFlow<Map<String, DownloadState>>(emptyMap())

    /** 全部任务的实时状态，UI 直接订阅（再由 UI 侧 sample(500) 节流）。 */
    val states: StateFlow<Map<String, DownloadState>> = _states.asStateFlow()

    /** 每个任务的分片计数器与速度窗口。 */
    private val trackers = ConcurrentHashMap<String, TaskProgress>()

    /** 每个任务上次落盘进度的时间戳（用于节流）。 */
    private val lastPersistAt = ConcurrentHashMap<String, Long>()

    // ---------------------------------------------------------------- 生命周期

    /**
     * 应用启动时恢复任务快照。
     *
     * ★ **必须与 WorkManager 对账**（实测事故，见 DESIGN.md §6.3.1）：
     *   磁盘上的 `tasks.json` 可能留着早已终结的任务 —— 旧版本不落盘状态，
     *   磁盘上的 `phase` 永远停在 `QUEUED`；而对应的 WorkManager 作业
     *   其实早已 `SUCCEEDED` / `CANCELLED`。这类记录原样恢复出来，
     *   就是下载列表里那排「等待中 / 0% / 0 B / 0 MB/s」的幽灵行。
     *
     * 判定规则（以 WorkManager 为准，它才是「任务是否还活着」的唯一真相）：
     * - 作业 `SUCCEEDED` ⇒ 任务已完成（成功品在历史页）⇒ **从列表移除**；
     * - 作业 `CANCELLED` ⇒ 任务已被取消 ⇒ **从列表移除**；
     * - 作业 `ENQUEUED` / `RUNNING` ⇒ 任务还在跑 ⇒ 正常恢复；
     * - 查不到作业 ⇒ 孤儿记录 ⇒ **直接丢弃**（连同分片目录）。
     */
    suspend fun restore() {
        val tasks = taskStore.load()
        val restored = mutableMapOf<String, DownloadState>()
        for (task in tasks) {
            when (queryWorkState(task.id)) {
                WorkState.FINISHED -> {
                    // 已完成 / 已取消：不在下载列表里待着，磁盘记录一并清掉
                    taskStore.remove(task.id)
                    deleteTaskFiles(task.id)
                }

                WorkState.MISSING -> {
                    // 孤儿记录：没有任何作业对应它 ⇒ 永远不会再动，直接丢弃
                    taskStore.remove(task.id)
                    deleteTaskFiles(task.id)
                }

                WorkState.ALIVE -> {
                    val state = task.state
                    val restoredState = if (state.isActive) {
                        // 进程重启时正在跑的任务：交回 WorkManager 续跑，
                        // UI 先显示成「已暂停」，等 Worker 重新接手。
                        state.copy(phase = DownloadPhase.PAUSED)
                    } else {
                        state
                    }
                    restored[task.id] = restoredState.copy(
                        taskId = task.id,
                        // 老版本没把标题写进 state，用任务记录本身兜底
                        title = restoredState.title.ifBlank { task.title },
                        author = restoredState.author.ifBlank { task.author },
                        sourceUrl = restoredState.sourceUrl.ifBlank { task.sourceUrl },
                    )
                }
            }
        }
        _states.value = restored
    }

    /**
     * 查这条任务在 WorkManager 里的真实状态。
     *
     * 用 `getWorkInfosForUniqueWork(uniqueName)` 而不是自己查数据库：
     * WorkManager 自己知道作业是否被系统清理过、是否还在重试队列里。
     *
     * ⚠️ 返回的是 `ListenableFuture`，这里**直接 `get()`**（而不是 `await()`）：
     * `await()` 需要额外引入 `kotlinx-coroutines-guava`，
     * 而本工程已经在 IO 线程上，`get()` 的阻塞代价可以忽略。
     *
     * ⚠️ 同一 unique name 可能关联**多条** WorkSpec（`REPLACE` 策略会取消旧作业、
     * 但旧记录在数据库里还会留一阵）⇒ **只看最新的一条**，
     * 否则一条早就 CANCELLED 的旧记录不会误判，但一条旧的 ENQUEUED 记录
     * 反而会把已结束的任务判成"还活着" ⇒ 幽灵又回来了。
     */
    private suspend fun queryWorkState(taskId: String): WorkState = withContext(Dispatchers.IO) {
        val infos = runCatching {
            workManager.getWorkInfosForUniqueWork(uniqueName(taskId))
                .get(WORK_QUERY_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        }.getOrNull()
        // ⚠️ **查失败 ≠ 任务不存在**：
        //   WorkManager 可能还没初始化完、或查询超时。此时若按"查不到作业 ⇒ 孤儿"
        //   处理，会把**正在跑的任务**误删。
        //   ⇒ 查失败一律按"还活着"处理，最多让这条任务多显示一屏，等下次冷启动再判。
        if (infos == null) return@withContext WorkState.ALIVE
        // 只看最新的一条：同一 unique name 下可能留着已被 REPLACE 掉的旧作业，
        // 旧记录还活着会把已结束的任务误判成"还在跑" ⇒ 幽灵又回来了。
        val latest = infos.maxByOrNull { it.generation }
        when {
            latest == null -> WorkState.MISSING
            latest.state == WorkInfo.State.ENQUEUED ||
                latest.state == WorkInfo.State.RUNNING ||
                latest.state == WorkInfo.State.BLOCKED -> WorkState.ALIVE
            else -> WorkState.FINISHED
        }
    }

    /** 任务在 WorkManager 里的三种归属。 */
    private enum class WorkState { ALIVE, FINISHED, MISSING }

    // ------------------------------------------------------------------ 命令

    /** 新建下载任务并交给 WorkManager 执行，返回任务 id。 */
    suspend fun start(
        item: VideoItem,
        format: DownloadFormat,
        quality: QualityPreference,
        formatIds: String? = null,
    ): String {
        val taskId = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        val task = DownloadTask(
            id = taskId,
            sourceUrl = item.sourceUrl,
            title = item.title,
            author = item.author,
            thumbnailUrl = item.thumbnailUrl,
            format = format,
            quality = quality,
            formatIds = formatIds,
            state = DownloadState(
                taskId = taskId,
                phase = DownloadPhase.QUEUED,
                title = item.title,
                author = item.author,
                sourceUrl = item.sourceUrl,
                createdAt = now,
                updatedAt = now,
            ),
        )
        taskStore.upsert(task)
        trackers.remove(taskId)
        updateState(taskId) { task.state }
        enqueue(taskId)
        return taskId
    }

    /** 暂停（保留分片文件，可断点续传）。 */
    fun pause(taskId: String) {
        workManager.cancelUniqueWork(uniqueName(taskId))
        trackers.remove(taskId)
        updateState(taskId) { it.copy(phase = DownloadPhase.PAUSED) }
    }

    /**
     * 取消并清理分片文件。
     *
     * ★ 取消后**把任务记录也从磁盘删掉**：
     *   只把 `phase` 改成 `CANCELLED` 而留着记录的话，下次冷启动它仍是磁盘上的一条任务
     *   （`restore()` 会按 WorkManager 作业状态判定它是 FINISHED 而丢弃），
     *   但记录本身白白占着 `tasks.json`；删干净最省事。
     */
    fun cancel(taskId: String) {
        workManager.cancelUniqueWork(uniqueName(taskId))
        trackers.remove(taskId)
        lastPersistAt.remove(taskId)
        _states.update { map -> map - taskId }
        scope.launch {
            taskStore.remove(taskId)
            deleteTaskFiles(taskId)
        }
    }

    /**
     * 彻底删除一条任务（用户长按手动删除时走这里）。
     *
     * 与 [cancel] 的差别：语义上就是「把这条任务抹掉」——
     * 取消 WorkManager 作业 + 删任务记录 + 删分片目录 + 移出列表。
     */
    fun delete(taskId: String) {
        cancel(taskId)
    }

    /**
     * 失败后重试：**丢弃**分片文件，从头再来一次。
     */
    fun retry(taskId: String) {
        trackers.remove(taskId)
        scope.launch {
            deleteTaskFiles(taskId)
            updateState(taskId) {
                it.copy(
                    phase = DownloadPhase.QUEUED,
                    errorMessage = null,
                    errorKind = null,
                    videoBytes = 0L,
                    audioBytes = 0L,
                    videoTotalBytes = 0L,
                    audioTotalBytes = 0L,
                    bytesPerSecond = 0.0,
                    etaMillis = null,
                )
            }
            enqueue(taskId)
        }
    }

    /**
     * 暂停后继续：**保留**分片文件与已下载字节，
     * 断点续传时进度从原处接着走，不会回退。
     */
    fun resume(taskId: String) {
        updateState(taskId) {
            it.copy(phase = DownloadPhase.QUEUED, errorMessage = null, errorKind = null)
        }
        enqueue(taskId)
    }

    /** 删除任务记录（不动历史文件）。 */
    // 注：手动删除走 [delete]（与 [cancel] 同义），此处不再重复定义。

    // ------------------------------------------------------- Worker 回调入口

    /** 解析引擎换直链（不产生下载流量）。 */
    suspend fun resolve(task: DownloadTask): ResolvedStream =
        resolver.resolve(
            task.sourceUrl,
            // ★ 把用户选定的 format id 带进去：选了什么就下什么
            ResolveRequest(task.format, task.quality, task.formatIds),
        )

    /**
     * 保存解析结果，供断点续传时复用元信息。
     *
     * ★ 用 [TaskStore.update]（就地变换）而不是整条 `upsert` 覆盖：
     *   此刻磁盘上的 `state` 可能已经被进度回写更新过（阶段 / 字节），
     *   整条覆盖会用**旧快照**把它抹回去 ⇒ 状态回退。
     */
    suspend fun saveResolved(taskId: String, resolved: ResolvedStream) {
        taskStore.update(taskId) { task ->
            task.copy(
                videoUrl = resolved.videoUrl,
                audioUrl = resolved.audioUrl,
                containerVideo = resolved.videoContainer,
                containerAudio = resolved.audioContainer,
                state = task.state.copy(
                    title = resolved.title.ifEmpty { task.title },
                    author = resolved.author.ifEmpty { task.author },
                ),
            )
        }
    }

    /**
     * 冻结某一分片的总大小。**只接受第一次有效值**，
     * 保证进度分母在下载期间恒定，不会出现百分比回退。
     */
    internal fun onSegmentTotal(taskId: String, isVideo: Boolean, total: Long) {
        if (total <= 0L) return
        val tracker = trackers.getOrPut(taskId) { TaskProgress() }
        synchronized(tracker) {
            if (isVideo) {
                if (tracker.videoTotalBytes == 0L) tracker.videoTotalBytes = total
            } else {
                if (tracker.audioTotalBytes == 0L) tracker.audioTotalBytes = total
            }
        }
        // ★ 必须把总大小**写回状态**：只存在 tracker 里的话，
        //   DownloadState.totalBytes 恒为 0 ⇒ progress 恒为 0 ⇒
        //   进度条永远是空的、百分比永远算不出来。
        updateState(taskId) {
            it.copy(
                videoTotalBytes = tracker.videoTotalBytes,
                audioTotalBytes = tracker.audioTotalBytes,
            )
        }
    }

    /**
     * 上报分片已下载字节。仓库负责合并两路字节、计算瞬时网速与剩余时间，
     * 并以单调不降的方式刷新 [DownloadState]。
     */
    internal fun onSegmentBytes(taskId: String, isVideo: Boolean, bytes: Long) {
        val tracker = trackers.getOrPut(taskId) { TaskProgress() }
        val combined: Long
        val total: Long
        synchronized(tracker) {
            if (isVideo) {
                if (bytes > tracker.videoBytes) tracker.videoBytes = bytes
            } else {
                if (bytes > tracker.audioBytes) tracker.audioBytes = bytes
            }
            combined = tracker.videoBytes + tracker.audioBytes
            total = tracker.videoTotalBytes + tracker.audioTotalBytes
        }

        val speed = tracker.speedMeter.onBytes(combined, SystemClock.elapsedRealtime())
        val remaining = (total - combined).coerceAtLeast(0L)
        val eta = if (speed > 0.0 && total > 0L) (remaining * 1000.0 / speed).toLong() else null

        updateState(taskId) {
            it.copy(
                videoBytes = tracker.videoBytes,
                audioBytes = tracker.audioBytes,
                // 总大小一并带上：状态可能晚于 onSegmentTotal 才被创建
                videoTotalBytes = tracker.videoTotalBytes,
                audioTotalBytes = tracker.audioTotalBytes,
                bytesPerSecond = speed,
                etaMillis = eta,
            )
        }
    }

    /**
     * 写入一条状态（唯一入口，内部保证单调性）。
     *
     * ★ **必须落盘**：`state` 只在内存里的话，进程一死磁盘上就只剩
     *   `start()` 那一刻的 `QUEUED` 快照 ⇒ 冷启动后任务集体变回
     *   「等待中 / 0% / 0 B」的幽灵行（实测事故，见 DESIGN.md §6.3.1）。
     *
     * 写盘策略：
     * - **阶段变化** ⇒ 立刻写（不能丢，否则重启后状态对不上）；
     * - **仅字节进度变化** ⇒ 按 [PROGRESS_PERSIST_INTERVAL_MS] 节流写。
     */
    internal fun updateState(taskId: String, transform: (DownloadState) -> DownloadState) {
        val before = _states.value[taskId]?.phase
        _states.update { map ->
            val current = map[taskId] ?: DownloadState(taskId = taskId)
            val next = transform(current).copy(taskId = taskId, updatedAt = System.currentTimeMillis())
            map + (taskId to next)
        }
        val after = _states.value[taskId]?.phase
        if (before != after) {
            persistState(taskId)
        } else {
            scheduleProgressPersist(taskId)
        }
    }

    /**
     * 阶段变了 ⇒ 立刻把最新状态写回任务表。
     *
     * ⚠️ **写盘时重新读一次内存状态**，而不是用调用点的快照：
     *   `updateState` 可能被连续调用多次（阶段跳变 + 进度回调），
     *   异步写盘若携带旧快照，就会把**更新的状态盖回去** ⇒ 状态回退。
     */
    private fun persistState(taskId: String) {
        scope.launch {
            taskStore.update(taskId) { task ->
                val latest = _states.value[taskId] ?: return@update task
                task.copy(state = latest)
            }
        }
    }

    /** 只是进度在动 ⇒ 节流写盘。 */
    private fun scheduleProgressPersist(taskId: String) {
        val now = SystemClock.elapsedRealtime()
        val last = lastPersistAt[taskId] ?: 0L
        if (now - last < PROGRESS_PERSIST_INTERVAL_MS) return
        lastPersistAt[taskId] = now
        persistState(taskId)
    }

    /** 任务完成后写入历史。 */
    suspend fun addHistory(entry: HistoryEntry) = historyStore.add(entry)

    fun findTask(taskId: String): DownloadTask? = taskStore.find(taskId)

    // ------------------------------------------------------------------ 内部

    private fun enqueue(taskId: String) {
        val request = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setInputData(workDataOf(DownloadWorker.KEY_TASK_ID to taskId))
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build(),
            )
            .addTag(DownloadWorker.TAG_DOWNLOAD)
            .build()
        workManager.enqueueUniqueWork(uniqueName(taskId), ExistingWorkPolicy.REPLACE, request)
    }

    private fun uniqueName(taskId: String) = "ytdown_download_$taskId"

    private suspend fun deleteTaskFiles(taskId: String) {
        // 只依赖 taskId 定位目录：任务记录可能已经被移除，文件仍需清理。
        val dir = taskDirectory(context, taskId)
        dir.listFiles()?.forEach { it.delete() }
        dir.delete()
    }

    /** 单个任务的分片计数器。 */
    private class TaskProgress {
        var videoBytes: Long = 0L
        var videoTotalBytes: Long = 0L
        var audioBytes: Long = 0L
        var audioTotalBytes: Long = 0L
        val speedMeter = SpeedMeter()
    }

    /**
     * 任务状态**落盘**的节流间隔（毫秒）。
     *
     * 下载中每收到一块数据就会回调一次 `onSegmentBytes`，
     * 每一次都写盘会把 flash 写爆 ⇒ 进度按 1 秒节流写；
     * 但**阶段变化（QUEUED→RESOLVING→…→COMPLETED/FAILED）必须立刻写**，
     * 否则进程被杀就丢状态（这正是幽灵任务的成因，见 DESIGN.md §6.3.1）。
     */
    private companion object {
        const val PROGRESS_PERSIST_INTERVAL_MS = 1_000L

        /** 查 WorkManager 作业状态的超时（毫秒）。 */
        const val WORK_QUERY_TIMEOUT_MS = 3_000L
    }
}
