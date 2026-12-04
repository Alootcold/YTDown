package com.ytdown.app.download

import android.app.ForegroundServiceStartNotAllowedException
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.ytdown.app.R
import com.ytdown.app.YtDownApplication
import com.ytdown.app.core.AppLog
import com.ytdown.app.core.AppContainer
import com.ytdown.app.core.MediaStorePublisher
import com.ytdown.app.core.sanitizeFileName
import com.ytdown.app.core.taskDirectory
import com.ytdown.app.data.local.SessionMode
import com.ytdown.app.data.local.isProxyReachable
import com.ytdown.app.data.local.readSystemProxy
import com.ytdown.app.data.local.sessionMode
import com.ytdown.app.data.model.DownloadErrorKind
import com.ytdown.app.data.model.DownloadPhase
import com.ytdown.app.data.model.HistoryEntry
import com.ytdown.app.data.resolver.ResolvedStream
import com.ytdown.app.data.resolver.ResolverError
import com.ytdown.app.data.resolver.ResolverException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicLong

/**
 * 下载任务执行器。
 *
 * 职责边界（严格遵守红线 1 / 2）：
 * - 本类**不做解析**：解析由 [com.ytdown.app.data.resolver.VideoResolver] 完成，
 *   本类只负责调用它拿到直链，然后用自己的 OkHttp 把字节写进文件。
 * - 解析引擎不参与任何字节传输，进度也完全由原生侧计算。
 */
class DownloadWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    private val notificationTicker = AtomicLong(0L)

    override suspend fun doWork(): Result {
        val taskId = inputData.getString(KEY_TASK_ID) ?: return Result.failure()
        val container = (applicationContext as? YtDownApplication)?.container
            ?: return Result.failure()
        val repository = container.downloadRepository
        val task = repository.findTask(taskId) ?: return Result.failure()

        // 前台服务类型三要件之二已在清单里声明（service 的 foregroundServiceType +
        // FOREGROUND_SERVICE_DATA_SYNC 权限），这里在运行时把第三件补上。
        //
        // ⚠️ Android 15+：不允许从 BOOT_COMPLETED 启动 dataSync 前台服务。
        // 设备重启后 WorkManager 会恢复未完成的任务，此时 setForeground() 会抛
        // ForegroundServiceStartNotAllowedException；类型/权限没声明时则是 SecurityException。
        // 这两种都属于「系统不让我们当前以前台服务身份跑」→ 把任务明确标记为失败并
        // 提示重试，而不是让 worker 直接崩掉、在下载列表里留下永远卡住的僵尸任务。
        try {
            setForeground(createForegroundInfo(task.title, 0f))
        } catch (error: RuntimeException) {
            if (error is SecurityException || error is ForegroundServiceStartNotAllowedException) {
                repository.updateState(taskId) {
                    it.copy(
                        phase = DownloadPhase.FAILED,
                        errorMessage = applicationContext.getString(R.string.error_foreground_denied),
                    )
                }
                return Result.failure()
            }
            throw error
        }

        // ---------------------------------------------------------- 1) 解析直链
        repository.updateState(taskId) { it.copy(phase = DownloadPhase.RESOLVING) }
        val resolved = try {
            repository.resolve(task)
        } catch (error: ResolverException) {
            repository.updateState(taskId) {
                it.copy(phase = DownloadPhase.FAILED, errorMessage = error.toUserMessage())
            }
            return Result.failure()
        } catch (error: Exception) {
            repository.updateState(taskId) {
                it.copy(phase = DownloadPhase.FAILED, errorMessage = error.message)
            }
            return Result.failure()
        }
        repository.saveResolved(taskId, resolved)
        repository.updateState(taskId) {
            it.copy(
                title = resolved.title.ifEmpty { it.title },
                author = resolved.author.ifEmpty { it.author },
            )
        }

        // ---------------------------------------------------------- 2) 原生下载
        repository.updateState(taskId) { it.copy(phase = DownloadPhase.DOWNLOADING) }

        val workDir = taskDirectory(applicationContext, taskId)
        val baseName = sanitizeFileName(resolved.title.ifEmpty { task.title })
        val videoFile = File(workDir, "$baseName.video.${resolved.videoContainer}")
        val audioFile = File(workDir, "$baseName.audio.${resolved.audioContainer}")

        // ★ 直链会过期、连接也会被掐断（unexpected end of stream / reset）。
        //   失败后**重新解析**拿一条新直链再试一次 —— 这是 yt-dlp 自己的做法。
        var attempt = 0
        var streams = resolved
        while (true) {
            attempt++
            try {
                downloadSegments(taskId, streams.title.ifEmpty { task.title }, streams, videoFile, audioFile, container)
                break
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (blocked: BlockedStreamException) {
                // ★ 上游返回的是**拦截页**（未导入 Cookies 时 YouTube 会给一份约 2.7 MB 的
                //   HTML/JSON 页面），不是网络抖动 ⇒ **不重试**，立刻失败并提示用户。
                AppLog.e(applicationContext, TAG, "上游返回拦截页，终止下载：${blocked.reason}", blocked)
                workDir.listFiles()?.forEach { it.delete() }
                repository.updateState(taskId) {
                    it.copy(
                        phase = DownloadPhase.FAILED,
                        errorMessage = blockedMessage(),
                        errorKind = DownloadErrorKind.BLOCKED,
                        // 进度清零：拦下来的字节是垃圾，不该留在进度条上
                        videoBytes = 0L,
                        audioBytes = 0L,
                        videoTotalBytes = 0L,
                        audioTotalBytes = 0L,
                    )
                }
                return Result.failure()
            } catch (error: Exception) {
                AppLog.e(applicationContext, TAG, "下载失败（第 $attempt 次）", error)
                if (attempt >= DOWNLOAD_ATTEMPTS || !error.isTransientNetworkError()) {
                    repository.updateState(taskId) {
                        it.copy(phase = DownloadPhase.FAILED, errorMessage = error.toDownloadMessage())
                    }
                    return Result.failure()
                }
                // 重新解析：旧直链很可能已经失效
                repository.updateState(taskId) { it.copy(phase = DownloadPhase.RESOLVING) }
                streams = try {
                    repository.resolve(task)
                } catch (resolveError: Exception) {
                    AppLog.e(applicationContext, TAG, "重新解析直链失败", resolveError)
                    repository.updateState(taskId) {
                        it.copy(phase = DownloadPhase.FAILED, errorMessage = error.toDownloadMessage())
                    }
                    return Result.failure()
                }
            }
        }

        // ★★ 合并前的最后一道闸门：分片必须是「像媒体的文件」。
        //   下载阶段已经拦过一次（Content-Type / 体积 / 魔数），
        //   这里再拦一次是为了兜住「旧版本留下的垃圾分片」与将来新增的下载路径 ——
        //   绝不能让拦截页进 FFmpeg：合出来的成品照样是打不开的。
        //
        // ★ 用 [streams]（**最后一次**解析的结果）而不是 [resolved]：
        //   重试时直链会重新解析，流的构成可能已经变了 ⇒ 按旧快照判断会误杀。
        val segmentsToCheck = listOfNotNull(
            if (streams.videoUrl != null) videoFile to StreamKind.VIDEO else null,
            if (streams.audioUrl != null) audioFile to StreamKind.AUDIO else null,
        )
        val badSegment = segmentsToCheck.firstOrNull { (file, _) ->
            !StreamGuard.looksLikeMediaFile(file) ||
                StreamGuard.isImplausiblySmall(file.length(), streams.durationSeconds)
        }
        if (badSegment != null) {
            val (file, _) = badSegment
            AppLog.e(applicationContext, TAG, "分片 ${file.name} 不是媒体文件，拒绝合并")
            workDir.listFiles()?.forEach { it.delete() }
            repository.updateState(taskId) {
                it.copy(
                    phase = DownloadPhase.FAILED,
                    errorMessage = applicationContext.getString(R.string.error_blocked_cookies),
                    errorKind = DownloadErrorKind.BLOCKED,
                    videoBytes = 0L,
                    audioBytes = 0L,
                    videoTotalBytes = 0L,
                    audioTotalBytes = 0L,
                )
            }
            return Result.failure()
        }

        // ---------------------------------------------------------- 3) 合并 + 发布到公共目录
        //
        // ★ 只有**真要合并**（视频轨 + 独立音频轨）才进 MERGING 阶段：
        //   只有一条流的时候 UI 显示「合并中」是假的
        //   （实测：只拿到纯音频时也会显示「合并中」，用户看着莫名其妙）。
        val needMerge = streams.videoUrl != null && streams.audioUrl != null
        if (needMerge) {
            repository.updateState(taskId) { it.copy(phase = DownloadPhase.MERGING) }
        }

        // ★ 全程在**应用私有目录**里做：
        //   ① FFmpeg 是 C 程序，只认真实文件路径，没法直接写 MediaStore；
        //   ② 合并成功后把成品复制进公共媒体库，再删掉私有目录里的临时文件。
        //
        // ★ 一律用 [streams]（最后一次解析的结果）判断流的构成：
        //   重试时直链会重新解析，实际下下来的分片跟着 [streams] 走；
        //   用旧快照 [resolved] 判断会拿着「不存在的分片」去合并。
        val primary: File
        val companionLocal: File?
        if (streams.videoUrl != null && streams.audioUrl != null) {
            val merged = container.mediaMerger.merge(
                videoFile,
                audioFile,
                File(workDir, "$baseName.mp4"),
            )
            if (merged != null) {
                primary = merged
                companionLocal = null
            } else {
                // 合并失败：分别发布（视频进 Movies、音频进 Music），保留双份
                primary = videoFile
                companionLocal = audioFile
            }
        } else if (streams.videoUrl != null) {
            primary = videoFile
            companionLocal = null
        } else {
            primary = audioFile
            companionLocal = null
        }

        // 纯音频任务 → 进 Music/YTDown；其余 → Movies/YTDown
        val audioOnly = streams.videoUrl == null

        if (!primary.exists()) {
            repository.updateState(taskId) {
                it.copy(phase = DownloadPhase.FAILED, errorMessage = "文件写入失败")
            }
            return Result.failure()
        }

        // 相册里显示的文件名：去掉内部的 ".video"/".audio" 中缀，
        // 扩展名取**成品文件真实的后缀**（合并产物是 mp4，不能沿用流的 webm）
        val finalExt = primary.extension.ifEmpty {
            if (streams.videoUrl != null) streams.videoContainer else streams.audioContainer
        }
        val displayName = "$baseName.$finalExt"

        // ★ 发布到公共媒体库：视频 → Movies/YTDown，纯音频 → Music/YTDown
        val publishedUri = MediaStorePublisher.publish(
            context = applicationContext,
            source = primary,
            displayName = displayName,
            audioOnly = audioOnly,
        )
        val companionUri = companionLocal?.let { companion ->
            MediaStorePublisher.publish(
                context = applicationContext,
                source = companion,
                displayName = companion.name,
                audioOnly = true,
            )
        }

        // ★ **必须在删掉私有目录的临时文件之前**量大小：
        //   文件一旦删掉，length() 恒为 0 ⇒ 历史页每个文件都显示「0 B」（实测）。
        val sizeBytes = primary.length() + (companionLocal?.length() ?: 0L)

        // 私有目录的临时文件用完即删（成品已在公共目录里了）
        workDir.listFiles()?.forEach { it.delete() }
        workDir.delete()

        // 历史里记 content Uri；发布失败时退回本地路径（仍可打开）
        val finalRef = publishedUri?.toString() ?: primary.absolutePath
        val companionRef = companionUri?.toString() ?: companionLocal?.absolutePath

        repository.updateState(taskId) {
            it.copy(
                phase = DownloadPhase.COMPLETED,
                outputPath = finalRef,
                companionPath = companionRef,
                errorMessage = null,
            )
        }
        repository.addHistory(
            HistoryEntry(
                id = taskId,
                title = resolved.title.ifEmpty { task.title },
                author = resolved.author.ifEmpty { task.author },
                filePath = finalRef,
                companionPath = companionRef,
                sizeBytes = sizeBytes,
                durationSeconds = streams.durationSeconds,
                thumbnailUrl = task.thumbnailUrl,
                completedAt = System.currentTimeMillis(),
            ),
        )
        return Result.success()
    }

    /**
     * 下载音视频两个分片。任一条抛异常都会让整个协程作用域失败。
     */
    private suspend fun downloadSegments(
        taskId: String,
        title: String,
        streams: ResolvedStream,
        videoFile: File,
        audioFile: File,
        container: AppContainer,
    ) = coroutineScope {
        val repository = container.downloadRepository

        // ★★★ 下载客户端必须**复刻解析时走通的那条网络路径** ★★★
        //   YouTube 的 CDN 直链带 `ip=` 参数，与解析时的出口 IP 绑定。
        //   解析会回退（代理被风控 → 改走直连），若下载还按代理走 ⇒ 出口 IP 对不上 ⇒ 403。
        val downloader = SegmentDownloader(downloadClientFor(streams, container))

        val jobs = mutableListOf<Deferred<Long>>()

        if (streams.videoUrl != null) {
            jobs += async {
                downloader.download(
                    url = streams.videoUrl,
                    target = videoFile,
                    headers = streams.videoHeaders,
                    // ★ 登录态的会话 Cookie：解析带登录态、下载不带 ⇒ 403。
                    sessionCookie = streams.sessionCookie,
                    expectation = StreamExpectation(StreamKind.VIDEO, streams.durationSeconds),
                    onTotalKnown = { total -> repository.onSegmentTotal(taskId, true, total) },
                    onProgress = { bytes ->
                        repository.onSegmentBytes(taskId, true, bytes)
                        refreshForeground(title)
                    },
                )
            }
        }
        if (streams.audioUrl != null) {
            jobs += async {
                downloader.download(
                    url = streams.audioUrl,
                    target = audioFile,
                    headers = streams.audioHeaders,
                    sessionCookie = streams.sessionCookie,
                    expectation = StreamExpectation(StreamKind.AUDIO, streams.durationSeconds),
                    onTotalKnown = { total -> repository.onSegmentTotal(taskId, false, total) },
                    onProgress = { bytes ->
                        repository.onSegmentBytes(taskId, false, bytes)
                        refreshForeground(title)
                    },
                )
            }
        }
        jobs.awaitAll()
    }

    /**
     * 按解析时实际生效的网络路径，构建下载用的客户端。
     *
     * - `resolvedPath == "直连"` ⇒ **直连**（不挂代理）；
     * - `resolvedPath == "代理"` 或为 null ⇒ 跟随**系统代理**（探不通就退化成直连）。
     */
    private fun downloadClientFor(
        streams: ResolvedStream,
        container: AppContainer,
    ): okhttp3.OkHttpClient = when (streams.resolvedPath) {
        "直连" -> container.buildHttpClient(null)
        else -> container.buildHttpClient(
            com.ytdown.app.data.local.readSystemProxy(applicationContext)
                ?.takeIf { com.ytdown.app.data.local.isProxyReachable(it) },
        )
    }

    /**
     * 是不是「值得重试」的网络类错误。
     *
     * unexpected end of stream / connection reset / timeout 都是 IO 异常，
     * 重新解析直链后通常能续上；解析类错误则不该重试。
     */
    private fun Throwable.isTransientNetworkError(): Boolean = this is IOException

    /**
     * 被上游拦截时的提示：**按模式分流**。
     *
     * ★ 登录态下再说「请导入 Cookies」就是让人白折腾 —— 他已经导了。
     *   登录态还被拦 ⇒ 多半是**出口 IP 被标记**（机房 IP 会被 YouTube 直接拒）
     *   或 **Cookies 已失效**，这两件事都不是「再导一次」能解决的。
     */
    private fun blockedMessage(): String =
        if (sessionMode(applicationContext) == SessionMode.AUTHENTICATED) {
            applicationContext.getString(R.string.error_blocked_cookies_authed)
        } else {
            applicationContext.getString(R.string.error_blocked_cookies)
        }

    /** 下载失败时给用户看的原因。 */
    private fun Throwable.toDownloadMessage(): String = when (this) {
        is BlockedStreamException -> blockedMessage()

        // ★ 403 的含义取决于走的是哪条下载路径，**别混为一谈**：
        //   · 匿名（无 cookies）⇒ 直链过期 / 缺 PO token，重新解析即可；
        //   · 登录态（有 cookies）⇒ 多半是**登录态失效**，或导出 cookies 的 IP
        //     与当前代理节点不一致 ⇒ 重解析没用，得重新导一份 cookies。
        is IOException -> if (message?.contains("HTTP 403") == true) {
            applicationContext.getString(R.string.error_download_403)
        } else {
            applicationContext.getString(
                R.string.error_download_io,
                message ?: javaClass.simpleName,
            )
        }

        else -> message?.takeIf { it.isNotBlank() } ?: javaClass.simpleName
    }

    private suspend fun refreshForeground(title: String) {
        val now = SystemClock.elapsedRealtime()
        val last = notificationTicker.get()
        if (now - last < NOTIFICATION_INTERVAL_MILLIS) return
        if (!notificationTicker.compareAndSet(last, now)) return
        try {
            setForeground(createForegroundInfo(title, 0f))
        } catch (ignored: Exception) {
            // 前台通知失败不应影响下载本身
        }
    }

    private fun createForegroundInfo(title: String, progress: Float): ForegroundInfo {
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setContentTitle(applicationContext.getString(R.string.notification_channel_downloads))
            .setContentText(title)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setProgress(100, (progress * 100).toInt(), progress <= 0f)
            .build()
        return ForegroundInfo(
            NOTIFICATION_ID,
            notification,
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
        )
    }

    private fun ResolverException.toUserMessage(): String = when (error) {
        ResolverError.ENGINE_MISSING -> applicationContext.getString(R.string.error_engine_missing)
        ResolverError.ENGINE_FAILED -> applicationContext.getString(R.string.error_resolve_failed, detail.orEmpty())
        ResolverError.INVALID_URL -> applicationContext.getString(R.string.error_invalid_url)
        ResolverError.NO_STREAM -> applicationContext.getString(R.string.error_no_stream)
    }

    companion object {
        const val KEY_TASK_ID = "ytdown_task_id"
        const val TAG_DOWNLOAD = "ytdown_download"

        const val CHANNEL_ID = "ytdown_downloads"
        const val NOTIFICATION_ID = 0x5944
        private const val NOTIFICATION_INTERVAL_MILLIS = 1_000L

        /** 下载尝试次数：第 1 次失败后重新解析直链再试 1 次。 */
        private const val DOWNLOAD_ATTEMPTS = 2

        private const val TAG = "YTDown.Download"

        fun createNotificationChannel(context: Context) {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            val channel = NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.notification_channel_downloads),
                NotificationManager.IMPORTANCE_LOW,
            )
            manager.createNotificationChannel(channel)
        }
    }
}
