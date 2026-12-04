package com.ytdown.app.data.engine

import android.content.Context
import android.util.Log
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import com.yausername.youtubedl_android.mapper.VideoFormat
import com.yausername.youtubedl_android.mapper.VideoInfo
import com.ytdown.app.R
import com.ytdown.app.core.AppLog
import com.ytdown.app.core.cookieCandidates
import com.ytdown.app.data.local.EgressProbe
import com.ytdown.app.data.local.SessionMode
import com.ytdown.app.data.local.SettingsStore
import com.ytdown.app.data.local.analyzeCookieFile
import com.ytdown.app.data.local.buildYouTubeCookieHeader
import com.ytdown.app.data.local.canReachYoutubeDirectly
import com.ytdown.app.data.local.isProxyReachable
import com.ytdown.app.data.local.isVpnActive
import com.ytdown.app.data.local.readNetworkStatus
import com.ytdown.app.data.local.readSystemProxy
import com.ytdown.app.data.local.sessionMode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** 引擎侧异常：解析失败、引擎未就绪等。 */
open class YtDlpException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * 解析被 YouTube 的**登录 / 反机器人校验**拦下。
 *
 * 单独一个类型，是为了告诉调用方「**重试没有意义**」——
 * 同一批客户端再跑一遍还是这个结果，别让用户对着转圈干等。
 */
class YtDlpLoginRequiredException(message: String, cause: Throwable? = null) :
    YtDlpException(message, cause)

/**
 * 解析时的**网络路径**。
 *
 * ★ YouTube 的风控是按 **出口 IP** 判的，而出口 IP 取决于走哪条路：
 *   - [PROXY]：喂 `--proxy`（Clash / V2ray 等挂上来的 HTTP 代理）；
 *   - [DIRECT]：不喂代理，走系统默认路由（手机的直连出口常常是**住宅 IP**）。
 *
 *   代理节点大概率是机房段（被重点关注），直连反而可能是干净的住宅 IP
 *   ⇒ 被风控时**换一条路径**是除了 cookies 之外最有效的一招。
 */
/**
 * 解析时走的网络路径。
 *
 * ★ 下载阶段必须**复刻**它 ★
 *   YouTube 的 CDN 直链带 `ip=` 参数，与解析时的出口 IP 绑定。
 *   解析会回退（代理被风控 → 改走直连），若下载还按代理走 ⇒ 出口 IP 对不上 ⇒ 403。
 */
enum class NetworkPath(val label: String) {
    PROXY("代理"),
    DIRECT("直连"),
}

/** 引擎解析出的元信息。 */
data class YtDlpInfo(
    val title: String,
    val author: String,
    val durationSeconds: Long,
    val thumbnailUrl: String?,
    val viewCount: Long,
    val likeCount: Long,
    /** 该视频所有可选的流。 */
    val formats: List<YtDlpFormat>,
    /**
     * ★ 解析成功时**实际生效**的网络路径（下载阶段要照着走）。
     *
     * 为 null 表示"还没解析"或"走的是默认路径"。
     */
    val resolvedPath: NetworkPath? = null,
    /**
     * ★ 下载直链时必须附带的 `Cookie` 头（登录态会话本身）。
     *
     * 详见 [com.ytdown.app.data.resolver.ResolvedStream.sessionCookie] 的说明：
     * yt-dlp 故意把 Cookie 从 `http_headers` 里摘掉，引擎映射器又不暴露 cookies 字段，
     * ⇒ 只能由 App 侧自己拼。
     */
    val sessionCookie: String? = null,
)

/** 单条可选流。 */
data class YtDlpFormat(
    /** yt-dlp 的 format id（如 "137"）。选定方案后按它精确取流。 */
    val formatId: String,
    /** 直链。 */
    val url: String,
    /** 容器格式（mp4 / webm / m4a …）。 */
    val container: String,
    /** 是否含视频轨。 */
    val hasVideo: Boolean,
    /** 是否含音频轨。 */
    val hasAudio: Boolean,
    /** 视频高度；纯音频流为 0。 */
    val height: Int,
    /** 总码率（kbps）；同一分辨率下挑最高用。 */
    val bitrate: Int,
    /** 音频码率（kbps）；纯视频流为 0。 */
    val audioBitrate: Int,
    /**
     * 下载该直链时**必须**附带的请求头。
     *
     * YouTube 的 CDN 直链缺少这些头会直接返回 403，因此下载阶段必须带上。
     */
    val httpHeaders: Map<String, String>,
    /**
     * 该流的**协议**（`https` / `m3u8` / `dash` …）。
     *
     * ★ 为什么必须带这个字段 ★
     *   HLS（m3u8）流给回来的 `url` 是**播放清单**，不是媒体数据：
     *   下载器拿它当普通文件下，拿到的是一段 m3u8 文本（Content-Type
     *   `application/vnd.apple.mpegurl`），必然失败。
     *   而 App 的下载器只支持**直链媒体流**（DASH 拆分的单条流 / 渐进式 mp4），
     *   所以**选流时必须先把 HLS 排除掉**，否则会选中一条下不了的流。
     *
     *   判定依据：yt-dlp 对 HLS 格式会给出 `manifest_url`（引擎映射为 `manifestUrl`），
     *   非 HLS 格式没有这个字段 ⇒ 用它判断最可靠。
     */
    val protocol: String = "",
    /** 是否是 HLS（m3u8 清单）流。 */
    val isHls: Boolean = false,
)

/**
 * yt-dlp 解析引擎封装。
 *
 * 引擎来自 `io.github.deniscerri.youtubedl-android:library`，
 * 形态是「Python 运行时 + yt-dlp 脚本」随 APK 内置：
 * 首次 [init] 时把 Python 运行时从 `libpython.zip.so` 解压到应用私有目录。
 *
 * 职责边界（与项目既有约定一致，红线不变）：
 * - **只把页面链接换算成直链**，一个媒体字节都不下载；
 * - 真正的字节下载由原生 OkHttp 负责（见 `download/SegmentDownloader.kt`）；
 * - 音视频合并由 ffmpeg 负责（见 `download/MediaMerger.kt`）。
 */
object YtDlpManager {

    private const val TAG = "YTDown.YtDlp"

    /** 后台初始化用的作用域：与应用进程同生命周期。 */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** 初始化门闩：成功或失败都会完成它，失败时携带原因。 */
    private val ready = CompletableDeferred<Result<Unit>>()

    /**
     * 最新可用引擎版本（由 [EngineManager] 在检查更新后写入）。
     *
     * 解析被拦时，提示语里要能说清「你现在跑的是哪个版本、最新是哪个」，
     * 否则用户只能干瞪眼。
     */
    @Volatile
    var latestEngineVersion: String? = null

    /**
     * 当前引擎**认不认识** `--remote-components` 这个选项。
     *
     * `null` = 还没试过（默认按「认识」处理，先传了再说）；
     * `false` = 这版引擎不认识 ⇒ 之后一律不再传这个选项。
     *
     * ★ 为什么需要它：`--remote-components` 是较新的 yt-dlp 才有的选项，
     *   APK 内置的引擎（2025.09.x）**根本不认识** ⇒ yt-dlp 会直接
     *   "Unrecognized option" 退出 ⇒ **所有**解析全挂。
     *   ⇒ 引擎一旦回退到内置版本，必须自动去掉这个选项。
     */
    @Volatile
    private var remoteComponentsSupported: Boolean? = null

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var initStarted = false

    /**
     * 启动**后台**初始化。
     *
     * 初始化要解压 Python 运行时（约 14MB），耗时可观，
     * 因此绝不能在主线程调用。重复调用安全：已在初始化中就直接返回。
     */
    fun init(context: Context) {
        if (initStarted) return
        initStarted = true
        val app = context.applicationContext
        appContext = app
        scope.launch {
            // YoutubeDL.init 不是挂起函数，可以安全地放进 runCatching。
            val result = runCatching { YoutubeDL.getInstance().init(app) }
            result.fold(
                onSuccess = {
                    logI("yt-dlp 引擎初始化完成")
                    ready.complete(Result.success(Unit))
                },
                onFailure = {
                    logE("yt-dlp 引擎初始化失败", it)
                    ready.complete(Result.failure(it))
                },
            )
        }
    }

    /**
     * 日志：**同时**写 logcat 与文件。
     *
     * ★ 实测：某些 ROM（vivo/OriginOS）默认不放行第三方 App 的 logcat 输出，
     *   只打 logcat 等于把关键信息打给空气 ⇒ 必须落文件。
     */
    private fun logI(message: String) {
        val ctx = appContext
        if (ctx != null) AppLog.i(ctx, TAG, message) else Log.i(TAG, message)
    }

    private fun logW(message: String) {
        val ctx = appContext
        if (ctx != null) AppLog.w(ctx, TAG, message) else Log.w(TAG, message)
    }

    private fun logE(message: String, error: Throwable? = null) {
        val ctx = appContext
        if (ctx != null) AppLog.e(ctx, TAG, message, error) else Log.e(TAG, message, error)
    }

    /**
     * 等待引擎就绪。
     *
     * 解析前必须调用：引擎没初始化好就跑进程，只会得到莫名其妙的失败。
     */
    suspend fun awaitReady() {
        val app = appContext ?: throw YtDlpException("yt-dlp 引擎尚未初始化")
        if (!initStarted) init(app)
        ready.await().getOrThrow()
    }

    /**
     * 解析直链：**只拿链接，不下载**。
     *
     * 用 yt-dlp 的 `-g`（--get-url）：引擎解析完就把直链打到 stdout 并退出，
     * 全程不产生任何媒体流量。直链会完整打印到 Logcat（TAG = `YTDown.YtDlp`），
     * 方便核验解析是否真的成功。
     *
     * @param useSystemProxy `true` = 只走系统代理；`false` = 只走直连；
     *   `null` = 自动（代理优先，被风控时自动再试一次直连）。
     * @return 直链（取引擎输出的第一条）
     */
    suspend fun resolveUrl(videoUrl: String, useSystemProxy: Boolean? = null): String {
        val urls = executeWithFallback(
            operation = "解析直链",
            videoUrl = videoUrl,
            extraOptions = listOf("-g"),
            useSystemProxy = useSystemProxy,
        ) { request ->
            val response = YoutubeDL.getInstance().execute(request, null, null)
            val lines = response.out.lineSequence()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .toList()
            if (lines.isEmpty()) {
                logE("引擎没有输出直链。stderr=${response.err.take(300)}")
                throw YtDlpException("引擎没有输出直链：${response.err.take(200).trim()}")
            }
            lines
        }

        // 完整打印直链：这是本引擎最关键的可观测点。
        urls.forEach { logI("解析直链：$it") }
        // 正常情况引擎只输出 http(s) 直链；万一混进了别的行，退回第一条，
        // 不要让 first{} 在找不到时抛 NoSuchElementException。
        return urls.firstOrNull { it.startsWith("http") } ?: urls.first()
    }

    /**
     * 解析元信息与全部可用格式。
     *
     * 走 `--dump-json`：拿到的除了直链，还有容器格式、码率，以及
     * **下载直链时必须带的 HTTP 头**（缺头会被 CDN 判 403）。
     */
    suspend fun resolveInfo(videoUrl: String, useSystemProxy: Boolean? = null): YtDlpInfo {
        var resolvedPath: NetworkPath? = null
        val info = executeWithFallback(
            operation = "解析视频信息",
            videoUrl = videoUrl,
            useSystemProxy = useSystemProxy,
            onPathResolved = { path -> resolvedPath = path },
        ) { request ->
            YoutubeDL.getInstance().getInfo(request)
        }
        return info.toYtDlpInfo().copy(
            resolvedPath = resolvedPath,
            // ★ 登录态时把会话 Cookie 一并带出来给下载阶段用。
            sessionCookie = appContext?.let { sessionCookieHeader(it) },
        )
    }

    /**
     * 带 **客户端矩阵 + 网络路径** 的执行。
     *
     * ★★ YouTube 的「Sign in to confirm you're not a bot」是按 **(客户端, 出口 IP)** 判定的：
     *   同一个出口 IP 下，换一个 player_client 往往就能过 ⇒ 必须**多试几个客户端**。
     *
     * ★★ 出口 IP 由**网络路径**决定（走代理 / 直连）：
     *   Clash 之类客户端挂上来的代理节点很可能本身就是**机房段**（YouTube 重点关注），
     *   而手机的直连出口往往是**住宅 IP** ⇒ 被风控时**换一条路径**有可能直接过。
     *   ⇒ 默认「代理 → 直连」各试一遍；用户点「直连重试」时反过来「直连 → 代理」。
     *
     * ★★ 但**不要一个客户端跑一个进程**：每跑一次都要冷启动 Python + 引擎（好几秒）。
     *   而 yt-dlp **一次调用内部就会把请求的所有客户端都试一遍**
     *   （`YoutubeIE._extract_player_responses`：单个客户端出错只 warning 后 continue，
     *   只有**所有**客户端都拿不到流才会报错）
     *   ⇒ 一次调用传逗号分隔的客户端列表：又快、又覆盖得全。
     */
    private suspend fun <T> executeWithFallback(
        operation: String,
        videoUrl: String,
        extraOptions: List<String> = emptyList(),
        useSystemProxy: Boolean? = null,
        /**
         * ★ 成功时回调「本次实际生效的网络路径」。
         *
         * 下载阶段要靠它复刻同一条路径 —— YouTube 的 CDN 直链里 `ip=` 参数
         * 与解析时的出口 IP 绑定，两边不一致就会 403。
         */
        onPathResolved: (NetworkPath) -> Unit = {},
        block: (YoutubeDLRequest) -> T,
    ): T {
        val context = appContext ?: throw YtDlpException("yt-dlp 引擎尚未初始化")
        awaitReady()

        // ★ 先定模式：**匿名**与**登录态**能用的客户端不同，别搞混（见 [SessionMode]）。
        val mode = sessionMode(context)
        val poToken = readPoToken(context)
        // ★ PO Token 有没有，决定匿名模式下**要不要试 web 系**：
        //   没有 PO Token 时 web 系的 HTTPS/DASH 自适应流会被 yt-dlp 整体丢弃（见 [clientStages]）。
        val stages = clientStages(mode, poToken != null)
        // ★ 网络路径：代理 / 直连。代理端口不通就当没有（喂一个连不上的代理反而更糟）。
        //   ⚠ 这些都是**阻塞**调用（DNS / socket）⇒ 必须放到 IO 线程，别卡住主线程。
        val netFacts = withContext(Dispatchers.IO) {
            val usable = usableProxy(context)
            // ★ TUN 模式下「直连」其实也走隧道（同一个出口 IP）⇒ 出口没变就别白跑一趟。
            val vpn = isVpnActive(context)
            // ★ 直连根本连不上 YouTube 时（国内没代理的裸连）⇒ 不试，省一轮超时。
            val direct = !vpn && canReachYoutubeDirectly(context)
            Triple(usable, vpn, direct)
        }
        val proxy = netFacts.first
        val vpnActive = netFacts.second
        val directReachable = netFacts.third
        val paths = resolvePaths(useSystemProxy, proxy, vpnActive, directReachable)

        // ★★★ 解析**之前**就把出口 IP 探出来 ★★★
        //   实测（真机）：同一个视频、同一个引擎，代理出口从 AWS 机房
        //   （13.214.191.10）换成香港住宅（45.149.92.89）之后，
        //   匿名解析从「全客户端被要求登录」直接变成「42 个格式」。
        //   ⇒ **出口 IP 信誉是匿名下载的决定性因素**，必须提前知道。
        //   探一次约 1 秒（有 30 分钟缓存），换节点后点「重新检测」可强制刷新。
        val egress = EgressProbe.refresh(context)
        if (egress != null) {
            logI(
                "出口 IP：${egress.ip}（${egress.summary} · ${egress.org}）" +
                    if (egress.looksLikeDatacenter) " —— 机房 / 数据中心段，匿名解析很可能被风控" else "",
            )
        }

        logI(
            "解析模式：${if (mode == SessionMode.AUTHENTICATED) "登录态" else "匿名"}；" +
                "网络路径：${paths.joinToString(" → ") { it.label }}；" +
                "客户端矩阵：${stages.joinToString(" → ") { it.joinToString(",") }}" +
                if (poToken != null) "；PO Token：已配置" else "",
        )

        var lastError: Exception? = null
        // ★ 有没有客户端是被「要求登录」拦下的？
        //   有 ⇒ 说明是登录/反机器人问题（提示语要往 cookies / IP 上引）；
        //   没有 ⇒ 是「所有客户端都拿不到流」（多半是 DRM / 地区限制 / 规则变动）。
        var sawLoginRequired = false
        var sawNetworkFailure = false
        var directUnreachable = false
        val triedClients = mutableListOf<String>()
        val triedPaths = mutableListOf<String>()

        for (path in paths) {
            triedPaths += path.label
            // ★ 只记**这条路径上**的风控结果：换一条路径（代理 ↔ 直连）
            //   换的是出口 IP，必须重新试一遍才公平。
            var loginBlockedOnThisPath = false
            for (clients in stages) {
                // ★ 注意：这里**不再**因为「被要求登录」就 break 掉剩余客户端。
                //   风控是按 (客户端, 出口 IP) 判的，不同客户端的阈值并不一样
                //   （`web_embedded` 这类嵌入播放器明显比 `tv` 宽松），
                //   上一版在这里 break ⇒ web 系那组一次都没跑过，白白丢掉最好的退路。
                //   现在客户端矩阵只有一组，yt-dlp 内部会自己逐个 try/continue。
                triedClients += clients
                val outcome = runStage(
                    context = context,
                    videoUrl = videoUrl,
                    clients = clients,
                    extraOptions = extraOptions,
                    path = path,
                    proxy = proxy,
                    poToken = poToken,
                    block = block,
                )
                when (outcome) {
                    is StageOutcome.Ok -> {
                        logI("$operation 成功：路径=${path.label}，客户端=${clients.joinToString(",")}")
                        // ★ 告诉调用方「走通的是哪条路径」：下载阶段要照着走，
                        //   否则直链里的 ip= 与下载出口对不上 ⇒ 403。
                        onPathResolved(path)
                        return outcome.value
                    }

                    is StageOutcome.Failed -> {
                        val error = outcome.error
                        lastError = error
                        // ① 输入本身就不对（链接不是 YouTube 链接）⇒ 换什么都没用，直接报。
                        if (error.isInvalidTarget()) {
                            logE("$operation 失败：$videoUrl", error)
                            throw YtDlpException("$operation 失败：${error.message}", error)
                        }
                        // ② 网络类失败：换客户端没用，但**换一条网络路径**可能有用 ⇒ 继续试。
                        if (error.isNetworkFailure()) {
                            sawNetworkFailure = true
                            if (path == NetworkPath.DIRECT) directUnreachable = true
                            logW("$operation：路径 ${path.label} 网络不通（${error.message?.take(120)}）")
                            continue
                        }
                        // ③ 反机器人/登录校验 ⇒ 换下一组客户端 / 下一条路径再试。
                        if (error.isLoginRequired()) {
                            sawLoginRequired = true
                            loginBlockedOnThisPath = true
                            // ★ 这一组客户端里可能还有别的客户端能过（web 系更宽松），
                            //   所以**不**在这里跳出循环 —— 让 yt-dlp 把这组全试完。
                            // ⚠ 文案改一下：现在客户端矩阵只有**一组**，
                            //   yt-dlp 内部已把这组全试完了 ⇒ 不是"换下一组"，是"这组全被拦了"。
                            logW("$operation：路径 ${path.label} 客户端 ${clients.joinToString(",")} 全部被要求登录")
                            continue
                        }
                        // ④ 这个客户端**拿不到流**（格式不可用 / 被 DRM 挑战 / 页面要重载）
                        //   ⇒ 也不是致命错误，换下一组往往能成。
                        if (error.isClientUnsupported()) {
                            logW("$operation：路径 ${path.label} 客户端 ${clients.joinToString(",")} 拿不到流，换下一组")
                            continue
                        }
                        // ⑤ 其它硬错误：先记着，换一条路径 / 下一组客户端再试
                        //   （代理节点挂掉时，直连往往就能通）。
                        logW(
                            "$operation：路径 ${path.label} 客户端 ${clients.joinToString(",")} 失败：" +
                                error.message?.take(160),
                        )
                        continue
                    }
                }
            }
        }

        // 所有客户端 + 所有路径都没拿到流 —— 给用户一条能照着做的提示
        val report = cookieFile(context)?.let { analyzeCookieFile(it) }
        val engineHint = engineVersionHint(context)
        val rawError = lastError?.message?.trim()?.takeLast(240)?.takeIf { it.isNotEmpty() }
        val rawPart = if (rawError.isNullOrEmpty()) "" else "\n引擎原始错误：$rawError"
        val triedPart = triedClients.distinct().joinToString("、")
        val pathPart = triedPaths.distinct().joinToString(" / ")
        val message = when {
            sawLoginRequired && report != null && report.imported && !report.authenticated -> {
                // cookies 确实加载了，但 yt-dlp 认定它**不是登录态** ——
                // 这时再换客户端、再换 IP 都没用，问题在导出源。
                "已导入的 cookies.txt 缺少登录态 Cookie（${report.missingAuthCookies.joinToString("、")}）。" +
                    "说明导出 cookies 的浏览器当时没有登录 YouTube —— 请登录后重新导出并导入。" +
                    "$engineHint$rawPart"
            }

            sawLoginRequired && report != null && report.authenticated -> {
                "YouTube 仍要求登录验证。cookies 已加载且登录态有效，" +
                    "多半是导出 cookies 的 IP 与当前下载用的代理节点不一致；" +
                    "请用同一个代理节点重新导出 cookies，或换一个非机房 IP 的节点。" +
                    "$engineHint$rawPart"
            }

            sawLoginRequired -> {
                // ★★★ 这条分支是**匿名下载**最常撞上的墙，务必说清「到底是什么原因、怎么解」★★★
                //
                //   实测（真机，同一引擎同一视频）：
                //   · 出口 IP = AWS 机房  → 8 个客户端全被拦，报「Sign in to confirm you're not a bot」
                //   · 出口 IP = 香港住宅  → 匿名直接成功，42~55 个格式
                //   ⇒ **九成是出口 IP 的问题**，不是引擎、也不是 App 的 bug。
                //   ⇒ 提示语必须把「换节点」摆在最前面（最快、零成本），
                //     「导 cookies」作为兜底（要用户动手，且要和代理节点同源）。
                val egress = EgressProbe.cached()
                val isDatacenter = egress?.looksLikeDatacenter == true
                buildString {
                    if (isDatacenter) {
                        // ★ 机房 IP：直接点名，用户一看就知道该换节点。
                        append("当前出口 IP 是机房 / 数据中心地址，被 YouTube 的机器人风控拦下了。")
                        append("\n这不是 App 的问题，也不需要登录 —— 换一个节点就能好。")
                    } else {
                        append("YouTube 要求登录验证 —— 这是对当前出口 IP 的机器人风控。")
                    }
                    append("\n已试遍客户端（$triedPart）")
                    if (pathPart.isNotEmpty()) {
                        val pathCount = triedPaths.distinct().size
                        append("，并试过 $pathPart（共 $pathCount 条网络路径）")
                    }
                    append("，仍被拦。")
                    append(proxyHint(context))
                    if (directUnreachable) append("（直连那条路在本机不通）")

                    // ★★★ 把**出口 IP**摊开给用户看 ★★★
                    //   风控是按出口 IP 的信誉判的，用户只有看到「我挂在机房 IP 上」
                    //   才会明白该换节点，而不是反复重试或怀疑 App 有 bug。
                    egress?.let { info ->
                        val where = listOf(info.summary, info.org)
                            .filter { it.isNotBlank() }
                            .joinToString(" · ")
                        append("\n当前出口 IP：${info.ip}（$where）")
                        if (info.looksLikeDatacenter) {
                            append(" —— 机房 / 数据中心段，被风控基本是常态。")
                        }
                    }

                    append("\n怎么做（按推荐顺序）：")
                    append("\n① 换一个代理节点再试 —— 最快、零成本，")
                    append("住宅 / 非机房节点通常立刻就能匿名下载；")
                    append("\n② 在 App 里点「登录 YouTube」（解析失败弹窗里就有）：")
                    append("登录一次会自动保存会话，等同于导入 cookies，")
                    append("机房 IP 下也能稳定下载；")
                    append("\n③ 导入 cookies.txt（设置 → 登录凭据 →「导入」）：")
                    append("用「已登录 YouTube」的浏览器导一份，放到 ")
                    append(cookieHint(context))
                    append("。⚠ cookies 与代理节点要**同源**，否则同样会被拦；")
                    append("\n④ 稍后重试（风控会随时间恢复）。")
                    if (poToken == null) {
                        append("\n（进阶：设置里填 PO Token 能解锁需要 GVS Token 的客户端的自适应流）")
                    }
                    append(engineHint)
                    append(rawPart)
                }
            }

            sawNetworkFailure -> networkFailureMessage(context, lastError ?: YtDlpException("网络不通"))

            else -> {
                "所有客户端都没能取到这个视频的流（已试：$triedPart）。" +
                    "可能是该视频有 DRM / 地区限制，或 YouTube 又改了规则。$engineHint$rawPart"
            }
        }
        logE("$operation：所有客户端均未能取到流", lastError)
        // ★ 登录/反机器人问题单独一个异常类型：调用方据此**不再重试**
        //   （同一批客户端再跑一遍还是这个结果，别让用户干等）。
        if (sawLoginRequired) {
            throw YtDlpLoginRequiredException(message, lastError)
        }
        throw YtDlpException(message, lastError)
    }

    /** 一次尝试的结果（成功 / 失败）。 */
    private sealed interface StageOutcome<out T> {
        data class Ok<T>(val value: T) : StageOutcome<T>
        data class Failed(val error: Exception) : StageOutcome<Nothing>
    }

    /**
     * 跑一次「客户端组 + 网络路径」。
     *
     * ★ 内含一次**自我修复**：老引擎（内置的 2025.09.x）根本不认识
     *   `--remote-components` 这个选项，yt-dlp 会直接报 "Unrecognized option" 退出
     *   ⇒ 引擎一旦回退到内置版本，**所有**解析都会因为一个不认识的参数而全挂。
     *   这里识别到这种错误就记住「这版引擎不支持」，去掉该选项**立刻重试**。
     */
    private suspend fun <T> runStage(
        context: Context,
        videoUrl: String,
        clients: List<String>,
        extraOptions: List<String>,
        path: NetworkPath,
        proxy: String?,
        poToken: String?,
        block: (YoutubeDLRequest) -> T,
    ): StageOutcome<T> {
        while (true) {
            val request = buildRequest(
                context = context,
                videoUrl = videoUrl,
                clients = clients,
                extraOptions = extraOptions,
                path = path,
                proxy = proxy,
                poToken = poToken,
            )
            try {
                val value = withContext(Dispatchers.IO) { block(request) }
                return StageOutcome.Ok(value)
            } catch (error: Exception) {
                if (error.isUnrecognizedOption() && remoteComponentsSupported == null) {
                    remoteComponentsSupported = false
                    logW("当前引擎不支持 --remote-components ⇒ 已停用该选项并重试")
                    continue
                }
                return StageOutcome.Failed(error)
            }
        }
    }

    /**
     * 本次解析要走哪几条**网络路径**。
     *
     * - `useSystemProxy = null`（默认）：**代理 → 直连**；
     * - `useSystemProxy = true`：只走代理（没有可用代理就退化成直连）；
     * - `useSystemProxy = false`（用户点「直连重试」）：**直连 → 代理**。
     *
     * ★ 顺序的意义：默认先用代理（国内直连多半连不上 YouTube），
     *   被风控了再换直连试试（手机的直连出口常常是住宅 IP）。
     */
    private fun resolvePaths(
        useSystemProxy: Boolean?,
        proxy: String?,
        vpnActive: Boolean,
        directReachable: Boolean,
    ): List<NetworkPath> {
        val proxyPath = if (proxy != null) listOf(NetworkPath.PROXY) else emptyList()
        val directPath = listOf(NetworkPath.DIRECT)
        return when (useSystemProxy) {
            // ★ 用户点名要直连 ⇒ 一定先试直连（哪怕当前是 TUN 模式、哪怕探不到）。
            false -> (directPath + proxyPath).distinct()
            true -> (proxyPath + directPath).distinct()
            // ★ 自动：
            //   · TUN 模式 ⇒ 「直连」也是同一个出口 IP ⇒ 不重复试；
            //   · 直连探不通 ⇒ 试了也是白等 ⇒ 不试。
            null -> {
                val fallback = if (vpnActive || !directReachable) emptyList() else directPath
                (proxyPath + fallback).ifEmpty { directPath }
            }
        }
    }

    /** 可用的系统代理（端口探不通就当没有）。 */
    private fun usableProxy(context: Context): String? {
        val proxy = readSystemProxy(context) ?: return null
        return if (isProxyReachable(proxy)) proxy else null
    }

    /**
     * 当前引擎**是不是真的在走系统代理**。
     *
     * 界面上用它决定要不要给「直连重试」这个动作：
     * 没走代理时，「直连重试」和「重试」是一回事 ⇒ 不该给用户一个没区别的按钮。
     */
    fun isUsingSystemProxy(context: Context): Boolean = usableProxy(context) != null

    /**
     * 引擎刚被换掉 ⇒ 「这版引擎认不认识 `--remote-components`」的结论作废，
     * 重新探测一次（老引擎的结论不能套到新引擎身上）。
     */
    fun onEngineReplaced() {
        remoteComponentsSupported = null
    }

    /** 读用户配置的 PO Token（没有就是 null）。 */
    private suspend fun readPoToken(context: Context): String? =
        runCatching { SettingsStore(context).current().poToken }
            .getOrNull()
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

    /**
     * 引擎版本提示语。
     *
     * 说清「现在跑的是哪个版本、最新是哪个」——
     * 但**只在引擎确实落后**时才让用户去更新：
     * 引擎已是最新时还让人「去点立即更新」纯属误导（那是 IP 风控，不是引擎问题）。
     */
    private fun engineVersionHint(context: Context): String {
        val installed = EngineScriptVersion.readInstalled(context)
        val latest = latestEngineVersion
        val outdated = !installed.isNullOrEmpty() && !latest.isNullOrEmpty() &&
            EngineManager.compareVersions(latest, installed) > 0
        return buildString {
            if (!installed.isNullOrEmpty()) {
                append("当前引擎 $installed")
                if (outdated) append("，最新可用 $latest")
                append("。")
            }
            if (outdated) {
                append("请先到「设置 → 解析引擎」点「立即更新」" +
                    "（YouTube 常改反爬规则，旧引擎会被直接拦）。")
            } else if (!installed.isNullOrEmpty()) {
                append("引擎已是最新，与本问题无关。")
            }
        }
    }

    /**
     * 当前出口是否走了系统代理 —— 写进提示语。
     *
     * 用途：用户常遇到「浏览器能开 YouTube、App 开不了」。
     * 若是「浏览器走节点 A、App 走节点 B」，那 B 大概率是机房段 ⇒ 必被风控。
     * 把实际用的代理地址摆出来，用户才能对上号。
     */
    private fun proxyHint(context: Context): String {
        val proxy = readSystemProxy(context) ?: return ""
        return if (isProxyReachable(proxy)) {
            "当前出口走系统代理 $proxy（若浏览器用的是另一个节点，请把两边调成同一个）。"
        } else {
            ""
        }
    }

    /**
     * 组装一次解析请求。
     *
     * - `clients`：本次要试的 player_client 列表（**一次调用全交给 yt-dlp**，
     *   它内部会逐个试，任一成功即可）；
     * - `--cookies`：检测到用户放的 cookies.txt 才加（没有就保持匿名）。
     */
    private fun buildRequest(
        context: Context,
        videoUrl: String,
        clients: List<String>,
        extraOptions: List<String>,
        path: NetworkPath,
        proxy: String?,
        poToken: String?,
    ): YoutubeDLRequest {
        val request = YoutubeDLRequest(videoUrl)
            .addOption("--no-playlist")
            .addOption("--no-warnings")
        // ★ 强制 IPv4：移动网络的 IPv6 解析常给出黑洞地址（如 2001::1），
        //   Python 会优先试 IPv6，结果卡到握手超时；走 IPv4 才稳。
        request.addOption("--force-ipv4")
        // ★ 打开缓存目录：引擎库默认会加 `--no-cache-dir`，把缓存整个关掉。
        //   开着缓存的好处有两个：
        //   ① player JS（约 1MB）只下一次 ⇒ 解析快很多；
        //   ② 挑战求解脚本（EJS）只下一次 ⇒ 不用每次解析都去 GitHub 拉。
        //   缓存在 App 的 cache 目录里，系统随时可清，不会脏到用户数据。
        request.addOption("--cache-dir", File(context.cacheDir, "ytdlp").absolutePath)
        // ★ 允许从 GitHub 取挑战求解脚本（yt-dlp-ejs）。
        //   官方发行版一般**已经内置**这套脚本（内置的话这一项不起作用）；
        //   万一发行版没带，tv 系客户端就解不开签名挑战 → 只能拿到残缺格式。
        //   这时 yt-dlp 会从 GitHub 的 ejs release 拉一次并缓存起来
        //   （手机能下引擎就说明 GitHub 打得通）。
        // ⚠ 这个选项只有**较新**的 yt-dlp 才有；老引擎会报 "Unrecognized option" 直接退出
        //   ⇒ 见 [remoteComponentsSupported]：报错了就自动去掉它重试。
        if (remoteComponentsSupported != false) {
            request.addOption("--remote-components", "ejs:github")
        }
        extraOptions.forEach { request.addOption(it) }
        // ★★ `--extractor-args` **同一个 key 只能给一次**（给两次后者会覆盖前者）：
        //   所以 player_client 与 po_token 必须**拼在同一个参数值里**（用 `;` 分隔）。
        val extractorArgs = buildList {
            if (clients.isNotEmpty()) {
                // ★ 逗号分隔的客户端列表：yt-dlp 一次调用内部会把它们**全试一遍**
                //   （单个客户端失败只 warning 后 continue；全部失败才报错）。
                //   这比「一个客户端一个进程」快一个数量级，覆盖面还更大。
                //
                // ⚠ **绝不要加 `player_skip=webpage`**：
                //   实测（yt-dlp 2026.10.26）任何客户端加上它都会报
                //   "The page needs to be reloaded." ⇒ 直接把解析搞挂。
                add("player_client=${clients.joinToString(",")}")
            }
            poToken?.takeIf { it.isNotBlank() }?.let { raw ->
                // 格式：`web.gvs+<base64url>`（yt-dlp 自己按第一个 `+` 拆开）。
                // ★ 用户可能粘的**已经是完整的一串**（带 `web.gvs+` 前缀）⇒ 别再补前缀。
                //   判断依据：里面带 `+` 就当成完整串（urlsafe base64 本身不含 `+`）。
                val spec = if (raw.contains('+')) raw else "web.gvs+$raw"
                add("po_token=$spec")
            }
        }
        if (extractorArgs.isNotEmpty()) {
            request.addOption("--extractor-args", "youtube:${extractorArgs.joinToString(";")}")
        }
        // ★ 系统代理：浏览器和 OkHttp 都认 Android 的系统代理设置，
        //   但**内置的 Python 引擎不认**（它只看 http_proxy 环境变量）⇒
        //   「浏览器能上 YouTube、App 却上不了」的割裂就是这么来的。
        //   这里把代理显式喂给 yt-dlp，两条路径口径一致。
        //
        //   代理地址有两个来源：全局 `http_proxy` 设置，或**活动网络的 LinkProperties**
        //   （FlClash 这类客户端把 `127.0.0.1:7890` 挂在那里，全局却是 null）。
        //
        //   ⚠ 喂之前先**探一下端口通不通**：端口不通还给引擎喂代理，
        //   反而会把本来能通的默认路径搞挂（症状正是 Errno 111 Connection refused）。
        //   ⇒ 探不通就当没有代理（探测在 [usableProxy] 里已经做过一次）。
        if (path == NetworkPath.PROXY && proxy != null) {
            logI("使用系统代理：$proxy")
            request.addOption("--proxy", proxy)
        } else if (path == NetworkPath.DIRECT) {
            logI("直连（不喂 --proxy）")
        }
        cookieFile(context)?.let { cookies ->
            logI("使用 cookies：${cookies.absolutePath}")
            request.addOption("--cookies", cookies.absolutePath)
        }
        return request
    }

    /** 找到用户放的 cookies.txt；没有则返回 null。 */
    private fun cookieFile(context: Context): File? =
        cookieCandidates(context).firstOrNull { it.isFile && it.length() > 0L }

    /**
     * ★ 从 cookies.txt 拼出下载阶段要用的 `Cookie` 请求头。
     *
     * ★ 为什么必须自己拼 ★★
     *   yt-dlp 源码 `_calc_headers()`（`yt_dlp/YoutubeDL.py`）：
     *   ```python
     *   # The `Cookie` header is removed to prevent leaks and unscoped cookies.
     *   res.pop('Cookie', None)
     *   ```
     *   它**故意**把 Cookie 从 `http_headers` 摘掉；而引擎库的 `VideoFormat`
     *   映射器只暴露 `httpHeaders`、**不暴露 cookies** ⇒
     *   App 自己的 OkHttp 下载器拿不到会话 Cookie ⇒
     *   **登录态解析出的鉴权直链，下载时照样 403**（"导了 cookies 也下不了"）。
     *
     *   ⇒ 这里按 yt-dlp 同口径（域匹配 `www.youtube.com`）自己拼一份。
     *
     * 匿名状态（没有可用的登录态 cookie）时返回 null，行为与之前完全一致。
     */
    private fun sessionCookieHeader(context: Context): String? {
        val file = cookieFile(context) ?: return null
        // 只有**登录态**才需要带（匿名带上反而可能被 CDN 判异常）
        if (!analyzeCookieFile(file).authenticated) return null
        val text = runCatching { file.readText() }.getOrNull() ?: return null
        return buildYouTubeCookieHeader(text)
    }

    /** 提示用户把 cookies.txt 放在哪里。 */
    private fun cookieHint(context: Context): String {
        // ★ 内部目录（filesDir）普通用户**根本进不去**（没有 root 写不进去），
        //   ⇒ 提示里只能给**外部目录**（文件管理器能进）或直接让人走设置页导入。
        val external = context.getExternalFilesDir(null)
            ?.resolve("cookies/cookies.txt")
            ?.absolutePath
        return external ?: "设置 → Cookies →「导入 cookies.txt」"
    }

    /**
     * 判断异常是不是「引擎不认识这个命令行选项」。
     *
     * 老引擎遇到不认识的选项会直接退出（`Unrecognized option: --remote-components`），
     * 这时**必须**去掉那个选项重试，否则这次解析（以及以后每一次）都会挂。
     */
    private fun Throwable.isUnrecognizedOption(): Boolean {
        val text = (message ?: "").lowercase()
        return UNKNOWN_OPTION_MARKERS.any { text.contains(it) }
    }

    /**
     * 判断异常是不是「链接本身就不对」。
     *
     * 这类错误换客户端、换路径都没用 ⇒ 立刻报错，别让用户白等。
     */
    private fun Throwable.isInvalidTarget(): Boolean {
        val text = (message ?: "").lowercase()
        return INVALID_TARGET_MARKERS.any { text.contains(it) }
    }

    /**
     * 判断异常是不是「YouTube 要求登录/反机器人校验」。
     *
     * yt-dlp 把服务端返回的 playabilityStatus 直接透传，
     * 所以文案是英文原文；这里只认关键词，不依赖具体的错误类型。
     */
    private fun Throwable.isLoginRequired(): Boolean {
        val text = (message ?: "").lowercase()
        return LOGIN_REQUIRED_MARKERS.any { text.contains(it) }
    }

    /**
     * 判断异常是不是「这个客户端拿不到流」。
     *
     * 这类错误**不是致命错误**：不同客户端支持的视频范围不一样
     * （有的视频只有某个客户端能解出来），遇到它应该换客户端重试，
     * 而不是直接判死刑、把用户挡在门外。
     */
    private fun Throwable.isClientUnsupported(): Boolean {
        val text = (message ?: "").lowercase()
        return CLIENT_UNSUPPORTED_MARKERS.any { text.contains(it) }
    }

    /**
     * 判断异常是不是「网络没通」。
     *
     * yt-dlp 把底层 socket 错误原样透传（`TransportError('[Errno 111] Connection refused')`），
     * 这里只认关键词，不依赖具体的错误类型。
     */
    private fun Throwable.isNetworkFailure(): Boolean {
        val text = (message ?: "").lowercase()
        return NETWORK_FAILURE_MARKERS.any { text.contains(it) }
    }

    /**
     * 网络不通时给用户的话：**说清发生了什么 + 该做什么**。
     *
     * 判据取自 [readNetworkStatus] 的活动网络：
     * - 不是 VPN ⇒ 流量没被代理接管，DNS 必被污染；
     * - 是 VPN 仍然连不上 ⇒ 代理在跑但**本 App 的流量没走通**
     *   （节点不通，或被 Clash 的「访问控制 / 应用排除」挡掉了）——
     *   这是最容易踩、又最难自查的一种。
     */
    private suspend fun networkFailureMessage(context: Context, error: Throwable): String {
        val status = runCatching { readNetworkStatus(context) }.getOrNull()
        val reason = error.shortNetworkReason(context)
        return when {
            status == null -> context.getString(R.string.error_network_generic, reason)
            status.isVpn -> context.getString(R.string.error_network_vpn_blocked, reason)
            else -> context.getString(
                R.string.error_network_no_proxy,
                reason,
                status.transport,
            )
        }
    }

    /** 把 socket 错误翻译成一句中文。 */
    private fun Throwable.shortNetworkReason(context: Context): String {
        val text = (message ?: "").lowercase()
        return when {
            text.contains("connection refused") || text.contains("errno 111") ->
                context.getString(R.string.error_network_reason_refused)

            text.contains("timed out") || text.contains("timeout") ->
                context.getString(R.string.error_network_reason_timeout)

            text.contains("name resolution") || text.contains("not known") ||
                text.contains("no address") -> context.getString(R.string.error_network_reason_dns)

            else -> context.getString(R.string.error_network_reason_unreachable)
        }
    }

    private fun VideoInfo.toYtDlpInfo(): YtDlpInfo = YtDlpInfo(
        title = title.orEmpty(),
        author = uploader.orEmpty(),
        durationSeconds = duration.toLong().coerceAtLeast(0L),
        thumbnailUrl = thumbnail?.takeIf { it.isNotEmpty() },
        // 这两个字段在引擎里是字符串（可能带 "1,234" 这样的分隔符），统一转成数字
        viewCount = viewCount.toLongOrZero(),
        likeCount = likeCount.toLongOrZero(),
        formats = formats.orEmpty().mapNotNull { it.toYtDlpFormat() },
    )

    /** 解析 "1,234" / "12.3万" 这类展示值时，退回 0。 */
    private fun String?.toLongOrZero(): Long =
        this?.filter { it.isDigit() }?.toLongOrNull() ?: 0L

    private fun VideoFormat.toYtDlpFormat(): YtDlpFormat? {
        val link = url?.takeIf { it.isNotEmpty() } ?: return null
        val videoCodec = vcodec.orEmpty()
        val audioCodec = acodec.orEmpty()
        // ★ 判定是不是 HLS（m3u8 清单）流：
        //   yt-dlp 给 HLS 格式带 `manifest_url`（引擎映射为 `manifestUrl`），
        //   非 HLS 格式没有这个字段 ⇒ 用它判断最可靠。
        //   （映射器没有暴露 `protocol` 字段，只能这样反推。）
        val manifest = runCatching { manifestUrl }.getOrNull()?.takeIf { it.isNotEmpty() }
        val note = runCatching { formatNote }.getOrNull().orEmpty()
        val isHls = manifest != null ||
            note.contains("HLS", ignoreCase = true) ||
            note.contains("m3u8", ignoreCase = true)
        return YtDlpFormat(
            formatId = formatId.orEmpty(),
            url = link,
            container = ext?.takeIf { it.isNotEmpty() } ?: "mp4",
            hasVideo = videoCodec.isNotEmpty() && videoCodec != "none",
            hasAudio = audioCodec.isNotEmpty() && audioCodec != "none",
            height = height,
            bitrate = tbr,
            audioBitrate = abr,
            httpHeaders = httpHeaders.orEmpty(),
            protocol = if (isHls) "m3u8" else "https",
            isHls = isHls,
        )
    }

    /**
     * 解析模式：**匿名** 还是 **登录态**（定义见 [SessionMode]）。
     *
     * ★★ 这两种模式的可用客户端**不一样**，解析与下载必须同源，**别搞混**：
     *
     * - **匿名**（没有登录态 cookies）：任何带 cookies 的客户端都用不上，
     *   可用的是 `tv_samsung` / `tv` / `tv_downgraded` / `visionos` / `ios_producer`
     *   这批**不需要 PO Token** 的（详见 [clientStages] 的对照表）。
     * - **登录态**（有登录态 cookies）：yt-dlp 会**自动剔除不支持 cookies 的客户端**
     *   （见 yt-dlp `youtube/_video.py`：`SUPPORTS_COOKIES` 为假的客户端一律跳过），
     *   所以矩阵里只列**支持 cookies** 的那批；
     *   用 `visionos` / `ios_producer` 这种不吃 cookies 的客户端，
     *   等于把登录态丢掉、又回到机器人校验。
     */

    /**
     * 各模式的**客户端矩阵**：外层 = 依次尝试的组，内层 = 一次调用里交给 yt-dlp 的客户端。
     *
     * ★★★ 客户端怎么选，依据是 yt-dlp **2026.11.23 的源码**
     *   （`yt_dlp/extractor/youtube/_base.py` 的 `INNERTUBE_CLIENTS`）★★★
     *
     * | 客户端 | 需要 JS 运行时 | **GVS PO Token** | 支持 cookies |
     * |---|---|---|---|
     * | `tv_samsung` / `tv` / `tv_downgraded` | 是 | **否** | 是 |
     * | `visionos` / `ios_producer` | **否** | **否** | 否 |
     * | `web` / `web_safari` / `web_embedded` | 是 | **是**（HTTPS/DASH） | 是 |
     * | `mweb` / `ios` / `android` / `android_vr` | 否/是 | **是** | 部分 |
     *
     * ★★ 匿名模式下，**web 系是「纯浪费」** ★★
     *   源码 `_video.py::_report_pot_format_skipped` 明写：
     *   没有 GVS PO Token 时，web 系的 **HTTPS / DASH 自适应流会被整体丢弃**
     *   （"require a GVS PO Token which was not provided"）。
     *   ⇒ 匿名 + 无 PO Token 时，web 系只剩 HLS 兜底，
     *     而源码注释又写明 **2026.07 起 HLS 只对登录 / 可信会话返回** ⇒ 基本拿不到流。
     *   ⇒ 所以：**有 PO Token 才把 web 系加进来**（此时它能给更高清的流），
     *     **没有 PO Token 就别试**（省掉 3 次注定失败的 player API 请求）。
     *
     * ★★ 为什么 tv 系是匿名的**主力** ★★
     *   tv 系（TVHTML5 / Cobalt）是**唯一一组既不需要 PO Token、又支持 cookies** 的客户端：
     *   - 不需要 PO Token ⇒ 匿名可以拿自适应流（实测 720p mp4 + m4a 稳定可得）；
     *   - 支持 cookies ⇒ 登录态下也能用，且能拿到**带鉴权的直链**（下载不会 403）。
     *
     * ★★ 登录态另有一层过滤：yt-dlp 会**自动剔除不支持 cookies 的客户端**
     *   （`SUPPORTS_COOKIES` 为假的），所以登录态的矩阵只列支持 cookies 的那些。
     *   用 `visionos` / `ios_producer` 这种不吃 cookies 的客户端，
     *   等于把登录态丢掉、又回到机器人校验。
     */
    private fun clientStages(mode: SessionMode, hasPoToken: Boolean): List<List<String>> =
        when (mode) {
            SessionMode.AUTHENTICATED -> {
                // ★★★ 登录态矩阵：只列 **支持 cookies** 的客户端 ★★★
                //
                // 源码依据（yt-dlp 2026.11 `yt_dlp/extractor/youtube/_video.py:3020`）：
                // ```python
                // if self.is_authenticated:
                //     unsupported_clients = [c for c in requested_clients
                //                          if not INNERTUBE_CLIENTS[c]['SUPPORTS_COOKIES']]
                //     for client in unsupported_clients:
                //         self.report_warning(f'Skipping client "{client}" '
                //                              'since it does not support cookies')
                // ```
                // ⇒ **登录态下 `visionos` / `ios_producer` 会被引擎自己剔除**，
                //   列进去只是白占位置（之前误列了，已去掉）。
                //
                // 逐个客户端核对 `INNERTUBE_CLIENTS` 的结果：
                // | 客户端 | SUPPORTS_COOKIES | GVS PO Token |
                // |---|---|---|
                // | tv_samsung / tv / tv_downgraded | ✓ | **不需要** |
                // | web_embedded / web_safari / web | ✓ | **不需要**（策略为空）|
                // | mweb | ✓ | **需要**（HTTPS/DASH required=True）|
                // | visionos / ios_producer | ✗ | 不需要 |
                //
                // ⇒ tv 系 + web 系是登录态的主力；
                //   `mweb` 必须**放最后**（没配 PO Token 时它必定失败，白等好几秒）。
                val base = listOf(
                    "tv_samsung",
                    "tv",
                    "tv_downgraded",
                    "web_embedded",
                    "web_safari",
                    "web",
                )
                val withMweb = if (hasPoToken) base + listOf("mweb") else base
                listOf(withMweb)
            }

            SessionMode.ANONYMOUS -> {
                // 匿名：**tv 系是主力**（不需要 PO Token）。
                // ⚠ `visionos` / `ios_producer` 不吃 cookies，匿名模式下**能用**
                //   （且不需要 JS 运行时 / PO Token），所以这里保留。
                val base = listOf(
                    "tv_samsung",
                    "tv",
                    "tv_downgraded",
                    "visionos",
                    "ios_producer",
                )
                // ★ 有 PO Token 时才补 web 系：没有 PO Token 时它们的自适应流会被丢弃，
                //   白白多跑 3 次 player API 请求，还把失败原因搅浑。
                val withWeb = if (hasPoToken) {
                    base + listOf("web_embedded", "web_safari", "web")
                } else {
                    base
                }
                listOf(withWeb)
            }
        }

    /** YouTube 反机器人 / 登录校验的特征文案（小写匹配）。 */
    private val LOGIN_REQUIRED_MARKERS = listOf(
        "sign in to confirm",
        "not a bot",
        "login required",
        "this helps protect our community",
        "confirm you're not a bot",
    )

    /**
     * 「这个客户端拿不到流」的特征文案（小写匹配）。
     *
     * 这些都是**换个客户端也许能成**的错误，不该直接判死刑。
     */
    private val CLIENT_UNSUPPORTED_MARKERS = listOf(
        "requested format is not available",
        "no video formats found",
        "no formats found",
        "this video is drm protected",
        "the page needs to be reloaded",
        "unable to extract player response",
    )

    /**
     * 网络不通的特征文案（小写匹配）。
     *
     * `Unable to download API page` 是 yt-dlp 抓取页面失败的统一前缀，
     * 后面跟着的才是真正的原因（Errno 111 / timeout / DNS 失败）。
     */
    private val NETWORK_FAILURE_MARKERS = listOf(
        "unable to download api page",
        "connection refused",
        "errno 111",
        "errno 113",
        "connection reset",
        "network is unreachable",
        "timed out",
        "name resolution",
        "temporary failure in name resolution",
        "failed to establish a new connection",
        "eof occurred in violation",
        "proxyerror",
    )

    /** 「引擎不认识这个选项」的特征文案（小写匹配）。 */
    private val UNKNOWN_OPTION_MARKERS = listOf(
        "unrecognized option",
        "unrecognized arguments",
        "no such option",
        "unknown option",
        "option --",
    )

    /** 「链接本身就不对」的特征文案（小写匹配）。 */
    private val INVALID_TARGET_MARKERS = listOf(
        "unsupported url",
        "incomplete youtube id",
        "invalid url",
    )
}
