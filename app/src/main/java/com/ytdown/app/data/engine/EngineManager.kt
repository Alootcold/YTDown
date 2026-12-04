package com.ytdown.app.data.engine

import android.content.Context
import android.util.Log
import com.yausername.youtubedl_android.YoutubeDL
import com.ytdown.app.data.local.SettingsStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.MessageDigest

/**
 * 引擎检查的**过程状态**（供界面展示「正在检查引擎版本」）。
 *
 * ★ 之所以做成**状态**而不是一次函数返回值：
 *   「正在检查引擎版本」是给用户看的**过程反馈** —— 检查要联网、可能好几秒，
 *   用户必须知道 App 正在干什么（不然会以为「点了没反应」）。
 *   检查完还要能接着展示「发现新版本」的结果 ⇒ 用状态机串起来最自然。
 */
sealed interface EngineCheckState {
    /** 还没开始检查。 */
    data object Idle : EngineCheckState

    /** 正在检查（联网取最新版本号）。 */
    data object Checking : EngineCheckState

    /** 检查结束。[result] 是这次检查的结论。 */
    data class Finished(val result: EngineCheckResult) : EngineCheckState
}

/** 检查更新的结果。 */
sealed interface EngineCheckResult {
    /** 引擎脚本不在位（初始化失败或被清理）。 */
    data object NotInstalled : EngineCheckResult

    /** 已是最新版本。 */
    data class UpToDate(val version: String) : EngineCheckResult

    /** 存在可安装的新版本。 */
    data class UpdateAvailable(val release: EngineRelease) : EngineCheckResult

    /** 检查失败（网络异常 / 返回格式错误）。 */
    data class Failed(val message: String) : EngineCheckResult
}

/**
 * 解析引擎的版本检测与热更新。
 *
 * 引擎本体（Python 运行时 + yt-dlp 脚本）**随 APK 内置**，由 [YtDlpManager] 负责初始化；
 * 本类只管一件事：**把引擎里的 yt-dlp 脚本更新到最新版本**。
 *
 * 更新源是 yt-dlp 官方的 GitHub Release：
 * `https://api.github.com/repos/yt-dlp/yt-dlp/releases/latest`
 *
 * 该 Release 的资产里名为 `yt-dlp` 的那个是 **Python 脚本**（约 3MB），
 * 配合内置的 Python 运行时才是 Android 端需要的形态；
 * 其余 `yt-dlp_linux` / `yt-dlp.exe` / `yt-dlp_macos` 是桌面系统专用的二进制，Android 上跑不了。
 *
 * 所有网络访问都包在 try-catch 里：断网、超时、GitHub 限流、返回体异常
 * 一律降级成「检查失败」，绝不让异常冒到设置页把界面搞崩。
 */
class EngineManager(
    private val context: Context,
    private val client: OkHttpClient,
    private val settingsStore: SettingsStore,
) {

    private val _availableRelease = MutableStateFlow<EngineRelease?>(null)

    /** 检测到但尚未安装的新版本（供设置页提示）。 */
    val availableRelease: StateFlow<EngineRelease?> = _availableRelease.asStateFlow()

    private val _checkState = MutableStateFlow<EngineCheckState>(EngineCheckState.Idle)

    /**
     * 启动检查的**过程状态**。
     *
     * 界面据此展示「正在检查引擎版本…」以及随后的检查结论。
     */
    val checkState: StateFlow<EngineCheckState> = _checkState.asStateFlow()

    /**
     * 启动检查是否已经发起过。
     *
     * ★ 用它保证**一个进程只检查一次**：
     *   界面旋转 / Activity 重建都会让 `LaunchedEffect(Unit)` 重新跑，
     *   没有这道闸门就会每次转屏都打一次 GitHub。
     */
    @Volatile
    private var launchCheckStarted = false

    /**
     * 引擎脚本的安装位置。
     *
     * 由库在初始化时写入（[YtDlpManager] 调 `YoutubeDL.init`），
     * 路径必须与库内部保持一致，否则更新会装错地方。
     */
    val binaryFile: File
        get() = EngineScriptVersion.installedFile(context)

    /**
     * ffmpeg：由 ffmpeg 制品提供，位于原生库目录。
     *
     * ⚠️ 它依赖解压出来的动态库（`packages/ffmpeg/usr/lib`），
     * 直接执行时必须带上对应的 `LD_LIBRARY_PATH` —— 合并流程见 [FfmpegMediaMerger]。
     */
    val ffmpegFile: File
        get() = File(context.applicationInfo.nativeLibraryDir, "libffmpeg.so")

    /**
     * ffmpeg 动态库目录（由 ffmpeg 制品的 `FFmpeg.init()` 解压得到）。
     *
     * 路径与 ffmpeg 制品内部一致：`<noBackup>/youtubedl-android/packages/ffmpeg/usr/lib`。
     */
    val ffmpegLibraryDir: File
        get() = File(
            File(context.noBackupFilesDir, YoutubeDL.baseName),
            "packages/ffmpeg/usr/lib",
        )

    /**
     * Python 运行时库目录。
     *
     * ⚠️ `libc++_shared.so` **只存在于这里**（ffmpeg 制品里没有），
     * 而 ffmpeg 的 `librubberband.so` 依赖它 ⇒ 跑 ffmpeg 时这个目录必须排在
     * [ffmpegLibraryDir] 前面。
     */
    val pythonLibraryDir: File
        get() = File(
            File(context.noBackupFilesDir, YoutubeDL.baseName),
            "packages/python/usr/lib",
        )

    fun isInstalled(): Boolean = binaryFile.exists() && binaryFile.length() > 0L

    /**
     * 引擎的**真实**版本号。
     *
     * ★ 以**磁盘上的脚本**为准：官方 `yt-dlp` 资产是 zipapp，
     *   版本号在压缩包里的 `yt_dlp/version.py` ⇒ 必须用 [EngineScriptVersion] 读；
     *   读文件开头那几十行是读不到的（那是二进制）⇒ 以前只能退回库的缓存，
     *   而那个缓存我们从不更新 ⇒ 「更新完还显示旧版本」。
     *
     * 读不到再退回库记录的 tag，最后退回本地设置值。
     */
    suspend fun installedVersion(): String? = withContext(Dispatchers.IO) {
        val file = binaryFile
        if (!file.exists() || file.length() == 0L) return@withContext null
        EngineScriptVersion.read(file)
            ?: YoutubeDL.version(context)
            ?: settingsStore.current().engineInstalledVersion
    }

    /**
     * **启动时**的引擎检查（界面会显示「正在检查引擎版本…」）。
     *
     * 与 [checkForUpdate] 的差别只有两点：
     * - 先等引擎就绪：版本号是从磁盘上的脚本读的，引擎没解压完就读不到
     *   ⇒ 会误报「未安装」；
     * - 把过程写进 [checkState]，界面才能给出可见的反馈与结论。
     *
     * 一个进程只跑一次（[launchCheckStarted]），转屏 / 重建不会重复打网络。
     */
    suspend fun checkForUpdateAtLaunch(manifestUrl: String): EngineCheckResult? {
        if (launchCheckStarted) return null
        launchCheckStarted = true

        _checkState.value = EngineCheckState.Checking

        // ① 先等引擎就绪：版本号是从磁盘上的脚本读的，
        //    引擎还没解压完就读不到 ⇒ 会误报「未安装」。
        //    这一步只做本地解压，耗时有限，但也要设个上限（万一卡死）。
        try {
            withTimeout(ENGINE_READY_TIMEOUT_MILLIS) { YtDlpManager.awaitReady() }
        } catch (error: TimeoutCancellationException) {
            Log.w(TAG, "等待引擎就绪超时，继续检查版本")
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Log.w(TAG, "等待引擎就绪失败：${error.message}")
        }

        // ② 网络检查：**必须限时**，否则弱网 / 代理挂掉时
        //    「正在检查引擎版本…」的弹窗会一直挂着，用户干等。
        val result = try {
            withTimeout(ENGINE_CHECK_TIMEOUT_MILLIS) { checkForUpdate(manifestUrl) }
        } catch (error: TimeoutCancellationException) {
            Log.w(TAG, "引擎版本检查超时")
            EngineCheckResult.Failed("检查超时，请稍后在「设置 → 解析引擎」里点「立即检查」")
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Log.w(TAG, "启动检查引擎版本失败：${error.message}")
            EngineCheckResult.Failed(error.message ?: "检查失败")
        }
        _checkState.value = EngineCheckState.Finished(result)
        return result
    }

    /**
     * 检查是否有新版本。
     *
     * @param manifestUrl 历史遗留的「版本清单地址」入参。
     *   只在它本身就是官方 GitHub Release API 时才采用；
     *   其它任何值（包括曾经的自建 CDN）一律忽略并回落到官方地址，
     *   以免访问来路不明的地址。
     */
    suspend fun checkForUpdate(manifestUrl: String): EngineCheckResult {
        // 放在 try 之外：suspend 调用不需要（也不应该）落在捕获 Throwable 的块里
        val installed = installedVersion()
        val endpoint = resolveEndpoint(manifestUrl)
        // 记下检查时间（启动检查与手动检查都记）
        settingsStore.setLastEngineCheckAt(System.currentTimeMillis())

        return withContext(Dispatchers.IO) {
            // ★ **两条路**：先走官方 API（带 digest），API 不可用时走
            //   「releases/latest 重定向」那条（不依赖 API ⇒ 不会被限流卡死）。
            //   匿名调 api.github.com 很容易撞 403 速率限制（实测同出口 IP 已被限流），
            //   那时若没有兜底，用户看到的就只是「检查失败」，永远更新不了引擎。
            val release = fetchFromApi(endpoint) ?: run {
                Log.w(TAG, "GitHub API 不可用，改用 releases/latest 重定向兜底")
                fetchFromLatestRedirect()
            }

            // 记下「最新可用版本」：解析失败时提示语里要能说清
            // 「你现在的引擎是多少、最新是多少」。
            release?.let { YtDlpManager.latestEngineVersion = it.version }

            when {
                release == null -> EngineCheckResult.Failed("无法获取引擎版本信息")
                installed.isNullOrEmpty() -> {
                    _availableRelease.value = release
                    EngineCheckResult.NotInstalled
                }

                compareVersions(release.version, installed) > 0 -> {
                    _availableRelease.value = release
                    EngineCheckResult.UpdateAvailable(release)
                }

                else -> {
                    _availableRelease.value = null
                    EngineCheckResult.UpToDate(installed)
                }
            }
        }
    }

    /**
     * 主路径：GitHub Release API（能拿到 digest，校验更严）。
     *
     * ⚠ 匿名调 API 会被限流（HTTP 403）⇒ 这里失败**不算致命**，
     *   由 [fetchFromLatestRedirect] 兜底。
     */
    private fun fetchFromApi(endpoint: String): EngineRelease? = runCatching {
        val request = Request.Builder()
            .url(endpoint)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", API_USER_AGENT)
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@use null
            val payload = response.body?.string().orEmpty()
            EngineRelease.fromGitHubRelease(JSONObject(payload))
        }
    }.getOrNull()

    /**
     * 兜底路径：**完全不碰 api.github.com**，因此不会被限流卡住。
     *
     * - 版本号：`https://github.com/yt-dlp/yt-dlp/releases/latest` 会 302 到
     *   `/releases/tag/<版本号>` ⇒ 取最终 URL 的最后一段就是版本号；
     * - 下载：同 tag 下的 `yt-dlp` 资产（Python 脚本，约 3MB）；
     * - 校验：同 tag 下的 `SHA2-256SUMS` 里有该脚本的摘要。
     */
    private fun fetchFromLatestRedirect(): EngineRelease? = runCatching {
        val tag = client.newCall(
            Request.Builder()
                .url(LATEST_RELEASE_PAGE)
                .header("User-Agent", API_USER_AGENT)
                .build(),
        ).execute().use { response ->
            // 跟随重定向后的最终 URL 就是 /releases/tag/<版本号>
            response.request.url.pathSegments.lastOrNull { it.isNotBlank() }
        }
        val version = tag?.trim()?.takeIf { it.isNotEmpty() } ?: return@runCatching null

        val base = "https://github.com/yt-dlp/yt-dlp/releases/download/$version"
        val sha256 = fetchSha256("$base/$SHA_SUMS_ASSET", version)
        EngineRelease(
            version = version,
            downloadUrl = "$base/$SCRIPT_ASSET_NAME",
            sha256 = sha256,
            sizeBytes = 0L,
            notes = "yt-dlp $version",
        )
    }.getOrNull()

    /**
     * 从 `SHA2-256SUMS` 里取出 `yt-dlp` 那一行的摘要。
     *
     * 文件格式：`<hex>  <文件名>`（两个空格分隔）⇒ 取第一个空格前的部分。
     */
    private fun fetchSha256(sumsUrl: String, version: String): String = runCatching {
        val request = Request.Builder()
            .url(sumsUrl)
            .header("User-Agent", API_USER_AGENT)
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@use ""
            val text = response.body?.string().orEmpty()
            text.lineSequence()
                .map { it.trim() }
                .firstOrNull { line ->
                    line.isNotEmpty() &&
                        !line.startsWith("#") &&
                        line.endsWith(" $SCRIPT_ASSET_NAME")
                }
                ?.substringBefore(" ")
                ?.trim()
                ?.takeIf { it.length == 64 }
                ?: ""
        }
    }.getOrDefault("")

    /**
     * 安装指定版本。
     *
     * 下载走**应用自己的 OkHttp**，而不是库内置的 updater：
     * - 超时宽松得多（库的内置实现连接超时只有 5 秒，移动网络下很容易失败）；
     * - 自动遵循系统代理选择器（手机开了 VPN / Wi-Fi 代理时直接生效）；
     * - **校验 sha256**（GitHub Release 的资产带 digest，库的实现并不校验）。
     *
     * 安装位置与库的内部路径保持一致（[binaryFile]），
     * 装失败会退回**上一份可用引擎**（而不是 APK 内置的那个更老的）。
     *
     * @param onProgress 下载进度回调（已下载字节 / 总字节）。
     * @return 装好之后**回读文件**得到的真实版本号（失败则是失败原因）。
     */
    suspend fun install(
        release: EngineRelease,
        onProgress: suspend (downloaded: Long, total: Long) -> Unit,
    ): Result<String> {
        // 解析引擎必须已初始化，否则后续一切都是空中楼阁
        try {
            YtDlpManager.awaitReady()
        } catch (error: Exception) {
            return Result.failure(error)
        }

        return withContext(Dispatchers.IO) {
            try {
                downloadAndInstall(release, onProgress)
            } catch (error: Exception) {
                Log.e(TAG, "引擎更新失败", error)
                return@withContext Result.failure(error)
            }

            // ★★ 装完必须**回读磁盘上的文件**确认版本，而不是相信「下载下来的那个字符串」。
            //   否则会出现「提示已更新、实际还是旧引擎」的假成功。
            val actual = installedVersion()
            if (actual.isNullOrEmpty()) {
                return@withContext Result.failure(
                    IllegalStateException("引擎已写入，但读不出版本号，请重试"),
                )
            }
            if (!isSameVersion(actual, release.version)) {
                return@withContext Result.failure(
                    IllegalStateException(
                        "引擎文件已替换，但版本是 $actual，与目标 ${release.version} 不一致",
                    ),
                )
            }

            settingsStore.setEngineInstalledVersion(actual)
            // 库自己也缓存了一份版本（SharedPreferences「dlpVersion」），
            // 不同步的话 YoutubeDL.version() 会一直返回旧值 ⇒ 别的读法全被带偏。
            syncLibraryVersion(actual)
            // ★ 引擎换了 ⇒ 「这版引擎认不认识 --remote-components」的结论作废，
            //   让解析侧重新探测一次（老引擎的结论不能套到新引擎身上）。
            YtDlpManager.onEngineReplaced()
            _availableRelease.value = null
            Log.i(TAG, "引擎已更新到 $actual")
            Result.success(actual)
        }
    }

    /**
     * 下载脚本 → 校验 sha256 → 换装到引擎目录；失败则回滚。
     *
     * 换装用「同目录暂存 + 改名」：同分区 rename 是**原子**的，
     * 不会出现「引擎只写了一半 ⇒ 解析直接崩」。
     */
    private suspend fun downloadAndInstall(
        release: EngineRelease,
        onProgress: suspend (downloaded: Long, total: Long) -> Unit,
    ) {
        val temp = File(context.cacheDir, "ytdlp-${release.version}.download")
        val engineDir = File(File(context.noBackupFilesDir, YoutubeDL.baseName), YoutubeDL.ytdlpDirName)
        val target = File(engineDir, YoutubeDL.ytdlpBin)
        // 暂存名与备份名都放在**引擎目录里**（同分区 ⇒ rename 原子）
        val staged = File(engineDir, "${YoutubeDL.ytdlpBin}.new")
        val backup = File(engineDir, "${YoutubeDL.ytdlpBin}.bak")

        try {
            downloadToFile(release, temp, onProgress)

            // ① 下载件自检：版本对不上就别装（免得装进去才发现拿错了资产）
            val downloadedVersion = EngineScriptVersion.read(temp)
            if (!downloadedVersion.isNullOrEmpty() &&
                !isSameVersion(downloadedVersion, release.version)
            ) {
                error("下载到的引擎版本是 $downloadedVersion，与目标 ${release.version} 不符，已放弃安装")
            }

            if (!engineDir.exists() && !engineDir.mkdirs()) {
                error("引擎目录创建失败：${engineDir.absolutePath}")
            }

            // ② 备份旧引擎：装坏了能退回来（而不是退回到 APK 里更老的那一份）
            backup.delete()
            val hadOld = target.isFile && target.length() > 0L
            if (hadOld) target.copyTo(backup, overwrite = true)

            // ③ 换装
            try {
                temp.copyTo(staged, overwrite = true)
                if (!staged.renameTo(target)) {
                    // 个别 ROM 上 rename 语义诡异 ⇒ 退化为覆盖写
                    staged.copyTo(target, overwrite = true)
                    staged.delete()
                }
            } catch (error: Exception) {
                if (hadOld && backup.isFile) {
                    backup.copyTo(target, overwrite = true)
                } else {
                    target.delete()
                    runCatching { YoutubeDL.getInstance().init_ytdlp(context, engineDir) }
                        .onFailure { Log.e(TAG, "回滚内置引擎失败", it) }
                }
                throw error
            }
            backup.delete()
        } finally {
            temp.delete()
            staged.delete()
        }
    }

    /**
     * 把新脚本下载到临时文件（边下边算 sha256）。
     */
    private suspend fun downloadToFile(
        release: EngineRelease,
        temp: File,
        onProgress: suspend (downloaded: Long, total: Long) -> Unit,
    ) {
        val request = Request.Builder()
            .url(release.downloadUrl)
            .header("User-Agent", API_USER_AGENT)
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("下载失败：HTTP ${response.code}")
            val body = response.body ?: error("下载失败：响应体为空")
            val total = body.contentLength()
            val digest = MessageDigest.getInstance("SHA-256")
            var written = 0L

            // 流式读取，边下边算摘要，不把整个文件塞进内存
            body.source().use { source ->
                temp.outputStream().use { sink ->
                    val buffer = ByteArray(BUFFER_SIZE)
                    while (true) {
                        val read = source.read(buffer)
                        if (read == -1) break
                        sink.write(buffer, 0, read)
                        digest.update(buffer, 0, read)
                        written += read
                        onProgress(written, if (total > 0L) total else 0L)
                    }
                }
            }

            // GitHub 现在会给资产带 sha256 摘要；没有摘要时跳过校验
            if (release.sha256.isNotEmpty()) {
                val actual = digest.digest().joinToString(separator = "") { "%02x".format(it) }
                if (!actual.equals(release.sha256, ignoreCase = true)) {
                    error("SHA-256 校验失败，脚本可能已损坏")
                }
            }
        }
    }

    /**
     * 把版本同步到**库自己的缓存**（SharedPreferences「dlpVersion」）。
     *
     * 库的 `YoutubeDL.version(context)` 读的就是它；
     * 我们用自有更新流程，不写这个缓存 ⇒ 它永远停在旧版本 ⇒
     * 任何走库缓存的读法都会显示旧版本。更新成功后必须同步一次。
     */
    private fun syncLibraryVersion(version: String) {
        runCatching {
            context.getSharedPreferences(LIBRARY_PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(LIBRARY_VERSION_KEY, version)
                .putString(LIBRARY_VERSION_NAME_KEY, "yt-dlp $version")
                .apply()
        }.onFailure { Log.w(TAG, "同步引擎版本到库缓存失败：${it.message}") }
    }

    /**
     * 把引擎的**真实**版本写回设置，供设置页展示。
     *
     * 引擎是内置的，版本来自脚本自身；不写回的话设置页永远显示「未安装」。
     */
    suspend fun refreshInstalledVersion() {
        val version = installedVersion() ?: return
        if (version != settingsStore.current().engineInstalledVersion) {
            settingsStore.setEngineInstalledVersion(version)
        }
        // 库的缓存也一并对齐（它读的是 SharedPreferences，不同步就会一直停在旧值）
        syncLibraryVersion(version)
    }

    /**
     * 解析更新检查地址。
     *
     * 只接受 yt-dlp 官方的 GitHub Release API；
     * 其它任何配置值一律回落到官方地址。
     */
    private fun resolveEndpoint(manifestUrl: String): String {
        val candidate = manifestUrl.trim()
        return if (candidate.startsWith(OFFICIAL_UPDATE_API)) candidate else OFFICIAL_UPDATE_API
    }

    /**
     * 把网络异常翻译成用户看得懂的原因。
     *
     * 「Connection reset」这类原始信息对用户没有意义，
     * 真正要说的是「网络不可达」——那通常意味着代理没开 / DNS 被污染。
     */
    private fun Throwable.describeNetworkError(): String = when (this) {
        is SocketTimeoutException -> "网络超时，请检查代理是否可用"
        is UnknownHostException -> "域名解析失败（DNS 被污染或无网络）"
        is ConnectException -> "连接被拒绝，请检查代理是否可用"
        is java.io.IOException -> "网络不可达（${message?.takeIf { it.isNotEmpty() } ?: "未知原因"}）"
        else -> message?.takeIf { it.isNotEmpty() } ?: javaClass.simpleName
    }

    companion object {
        private const val TAG = "YTDown.Engine"

        /** yt-dlp 官方 GitHub Release API（真实地址，无自建 CDN）。 */
        const val OFFICIAL_UPDATE_API =
            "https://api.github.com/repos/yt-dlp/yt-dlp/releases/latest"

        /**
         * 兜底用的「最新版本」页面。
         *
         * 它会 302 到 `/releases/tag/<版本号>` ⇒ 最终 URL 的最后一段就是版本号。
         * **不依赖 api.github.com** ⇒ 不会被匿名 API 限流卡住。
         */
        const val LATEST_RELEASE_PAGE = "https://github.com/yt-dlp/yt-dlp/releases/latest"

        /** Release 里代表「Python 脚本」的资产名。 */
        private const val SCRIPT_ASSET_NAME = "yt-dlp"

        /** 校验和文件（里面每行是 `<sha256>  <文件名>`）。 */
        private const val SHA_SUMS_ASSET = "SHA2-256SUMS"

        /** GitHub API 要求带 User-Agent。 */
        private const val API_USER_AGENT = "YTDown-Android/3.0.0"

        /** 下载缓冲区。 */
        private const val BUFFER_SIZE = 64 * 1024

        /**
         * 启动检查时，等待引擎解压就绪的上限（毫秒）。
         *
         * 只做本地解压，正常是几秒；设上限是为了「万一卡死」时弹窗不会永远挂着。
         */
        private const val ENGINE_READY_TIMEOUT_MILLIS = 60_000L

        /**
         * 启动检查时，网络请求的上限（毫秒）。
         *
         * ★ 弱网 / 代理挂掉时，OkHttp 自己要 20s 连接 + 30s 读取，
         *   再加上「API 失败 → 重定向兜底」再来一遍 ⇒ 最坏能拖到一分多钟。
         *   那段时间「正在检查引擎版本…」的弹窗一直挡着界面，用户会以为 App 卡死。
         */
        private const val ENGINE_CHECK_TIMEOUT_MILLIS = 25_000L

        /** 库用的 SharedPreferences 名（见库的 SharedPrefsHelper）。 */
        private const val LIBRARY_PREFS = "youtubedl-android"

        /** 库记录引擎版本号的键。 */
        private const val LIBRARY_VERSION_KEY = "dlpVersion"

        /** 库记录引擎版本名的键。 */
        private const val LIBRARY_VERSION_NAME_KEY = "dlpVersionName"

        /** 比较两个版本号（点分数字），返回 >0 表示 left 更新。 */
        fun compareVersions(left: String, right: String): Int {
            val leftParts = left.split('.', '-')
            val rightParts = right.split('.', '-')
            val size = maxOf(leftParts.size, rightParts.size)
            for (index in 0 until size) {
                val leftValue = leftParts.getOrNull(index)?.toIntOrNull() ?: 0
                val rightValue = rightParts.getOrNull(index)?.toIntOrNull() ?: 0
                if (leftValue != rightValue) return leftValue.compareTo(rightValue)
            }
            return 0
        }

        /** 两个版本号是否指同一个版本（容忍前后空格与 `2026.11` / `2026.11.0` 的写法差异）。 */
        fun isSameVersion(left: String, right: String): Boolean =
            left.trim() == right.trim() || compareVersions(left, right) == 0
    }
}
