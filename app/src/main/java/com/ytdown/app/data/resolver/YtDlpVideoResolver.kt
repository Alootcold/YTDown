package com.ytdown.app.data.resolver

import android.content.Context
import android.util.Log
import com.ytdown.app.core.AppLog
import com.ytdown.app.data.engine.YtDlpFormat
import com.ytdown.app.data.engine.YtDlpInfo
import com.ytdown.app.data.engine.YtDlpLoginRequiredException
import com.ytdown.app.data.engine.YtDlpManager
import com.ytdown.app.data.model.DownloadFormat
import com.ytdown.app.data.model.DownloadOption
import com.ytdown.app.data.model.DownloadOptionKind

/**
 * 通过内置 yt-dlp 引擎换取直链。
 *
 * 与 [EngineBinaryResolver] 的唯一区别是引擎的来源：
 * 这里用的是随 APK 内置的引擎（无需运行时下载、也不需要用户先装引擎）；
 * **行为契约完全一致** —— 只换直链，不下载、不合并。
 */
class YtDlpVideoResolver(private val context: Context) : VideoResolver {

    override val id: String = "youtubedl-android"

    override suspend fun resolve(sourceUrl: String, request: ResolveRequest): ResolvedStream {
        if (!sourceUrl.startsWith("http://") && !sourceUrl.startsWith("https://")) {
            throw ResolverException(ResolverError.INVALID_URL, sourceUrl)
        }

        // ★★ 解析结果**可能是残缺的**：同一个视频，两次解析拿到的流不一样
        //   （实测：第一次有「视频 + 音频」，第二次**只有音频**）。
        //   成因多半是客户端 / PO Token 的时序问题 —— 那一轮 API 只吐出了部分格式。
        //
        //   ⇒ 最多解析两次，取**符合用户所选模式**的那一次；
        //     两次都不符合 ⇒ 明确报「没拿到可下载的流」，
        //     而不是拿残缺结果凑合（否则用户选了「视频 + 音频」，
        //     却下到一个 3 MB 的纯音频，还按 .mp4 发布出去）。
        var lastError: ResolverException? = null
        for (attempt in 1..MAX_RESOLVE_ATTEMPTS) {
            val info = try {
                YtDlpManager.resolveInfo(sourceUrl, request.useSystemProxy)
            } catch (error: Exception) {
                lastError = ResolverException(ResolverError.ENGINE_FAILED, error.message)
                AppLog.w(context, TAG, "第 $attempt 次解析失败：${error.message}")
                // ★ 被登录/反机器人校验拦下时，**不要再跑第二轮**：
                //   引擎内部已经把所有候选客户端试过了，再来一遍结果一样，
                //   只是让用户对着「正在解析」干等 ⇒ 直接把原因报出去。
                if (error is YtDlpLoginRequiredException) throw lastError
                continue
            }

            // ① 用户已在弹窗里选定方案 → 按 format id 精确取流
            // ② 否则按「画质偏好」挑最高
            val picked = request.explicitFormatIds
                ?.takeIf { it.isNotBlank() }
                ?.let { ids -> pickByIds(info.formats, ids) }
                ?: pickBest(info, request)

            val video = picked.first
            val audio = picked.second

            // 音频什么时候需要单独下一条？
            //   · 只选了纯音频方案 → 就是它；
            //   · 视频轨本身不带音频（纯视频流）→ 另外下一条音频轨；
            //   · 视频轨已内嵌音频（渐进式 mp4）→ 不用另下。
            val separateAudio = when {
                video == null -> audio
                !video.hasAudio -> audio
                else -> null
            }

            // ★ 拿到的流必须**满足用户选的模式**
            val mismatch = mismatchReason(request, video, separateAudio)
            if (mismatch != null) {
                // ★ 先看是不是「只解析到 HLS」这种特殊情况 —— 它的解法完全不同，
                //   不能报成笼统的「没拿到视频流」。
                val hlsHint = hlsOnlyHint(info)
                lastError = ResolverException(
                    ResolverError.NO_STREAM,
                    hlsHint ?: mismatch,
                )
                AppLog.w(context, TAG, "第 $attempt 次解析结果不符：${hlsHint ?: mismatch}")
                continue
            }

            return buildStream(info, video, separateAudio, audio)
        }
        throw lastError ?: ResolverException(ResolverError.NO_STREAM)
    }

    /**
     * 判断「解析到了，但**一条可直下的流都没有**」这种特殊失败。
     *
     * ★ 为什么要单独识别 ★
     *   剔掉 HLS 之后，如果该视频只剩 HLS 可用，选流就会返回 null，
     *   报出来的是「没拿到视频流」—— 用户会以为是 App 坏了。
     *   实际上真相是：**这个视频只提供了 HLS 清单流**，
     *   而下载器（以及绝大多数直链下载方案）处理不了 m3u8 清单。
     *   ⇒ 说清楚「只有 HLS」，并给出可行的下一步（换客户端 / 登录）。
     */
    private fun hlsOnlyHint(info: YtDlpInfo): String? {
        if (info.formats.isEmpty()) return null
        if (info.formats.any { !it.isHls }) return null
        return "这个视频只提供了 HLS 清单流（m3u8），当前下载器无法直接下载。" +
            "可以换个网络节点重试，或在 App 内登录 YouTube 后再试（登录态通常能拿到直链流）。"
    }

    /**
     * 拿到的流是否满足用户选的模式。
     *
     * @return `null` = 满足；否则返回一句人话原因。
     */
    private fun mismatchReason(
        request: ResolveRequest,
        video: YtDlpFormat?,
        audio: YtDlpFormat?,
    ): String? = when (request.format) {
        DownloadFormat.VIDEO_WITH_AUDIO ->
            if (video == null) "要「视频 + 音频」，但这次解析没拿到视频流" else null

        DownloadFormat.VIDEO_ONLY ->
            if (video == null) "要「仅视频」，但这次解析没拿到视频流" else null

        DownloadFormat.AUDIO_ONLY ->
            if (audio == null) "要「仅音频」，但这次解析没拿到音频流" else null
    }

    /** 把挑好的流拼成 [ResolvedStream]。 */
    private fun buildStream(
        info: YtDlpInfo,
        video: YtDlpFormat?,
        separateAudio: YtDlpFormat?,
        audio: YtDlpFormat?,
    ): ResolvedStream = ResolvedStream(
        title = info.title,
        author = info.author,
        durationSeconds = info.durationSeconds,
        thumbnailUrl = info.thumbnailUrl,
        videoUrl = video?.url,
        audioUrl = separateAudio?.url,
        videoContainer = video?.container ?: "mp4",
        audioContainer = audio?.container ?: "m4a",
        audioEmbedded = video?.hasAudio == true,
        viewCount = info.viewCount,
        likeCount = info.likeCount,
        // ★★★ 下载这条流时**必须**原样带上引擎返回的请求头。
        //   yt-dlp 自己的下载器也是这么干的（把 format['http_headers'] 交给下载器）。
        //   两种模式天差地别，**别搞混**：
        //   · 不加 cookies（匿名解析）⇒ 头里主要是 User-Agent / Referer；
        //   · 加 cookies（登录态解析）⇒ 头里**还有 Cookie**（会话本身），
        //     CDN 直链不带这个 Cookie 就会 403。
        //   ⇒ 解析带 cookies 而下载不带，等于把登录态白送了。
        videoHeaders = video?.httpHeaders.orEmpty(),
        audioHeaders = separateAudio?.httpHeaders.orEmpty(),
        // ★★★ 登录态的**会话 Cookie** —— 由 App 侧从 cookies.txt 拼。
        //   yt-dlp 的 `http_headers` 里**没有** Cookie（源码 `_calc_headers` 主动 pop 掉了），
        //   引擎映射器也不暴露 cookies 字段 ⇒ 只能我们自己带过去。
        sessionCookie = info.sessionCookie,
        // ★ 解析时实际走通的网络路径（下载要照着走，出口 IP 必须一致）。
        resolvedPath = info.resolvedPath?.label,
        options = buildOptions(info),
    ).also {
        // ★ 只记**头名**、不记头值 —— 头值里可能有 Cookie，不能进日志。
        //   这一行是自检用：加 cookies 解析时若出现 "cookie" 字样，
        //   就说明下载层必须带上它（CDN 直链少了就 403）。
        Log.i(
            TAG,
            "直链请求头 video=${it.videoHeaders.keys.joinToString(",")} " +
                "audio=${it.audioHeaders.keys.joinToString(",")}",
        )
        // ★★★ 会话 Cookie / 网络路径的自检日志 ★★★
        //   只记**长度**不记内容（Cookie 是凭据，绝不能进日志）。
        //   · 会话 Cookie 有值 ⇒ 登录态的会话已带到下载阶段（否则 CDN 鉴权失败 ⇒ 403）；
        //   · 路径标签 ⇒ 下载会复刻同一条路径（出口 IP 必须与解析时一致）。
        AppLog.i(
            context,
            TAG,
            "会话 Cookie：${it.sessionCookie?.length ?: 0} 字符；网络路径：${it.resolvedPath ?: "默认"}；" +
                "请求头：${it.videoHeaders.keys.joinToString(",")}",
        )
        // ★ 记录「最终选了哪几条流」：下载体积异常小（比如只拿到 progressive 低清、
        //   或者拿不到高画质）时，靠这一行就能分清是「引擎没给高画质格式」
        //   还是「我们的选择逻辑选错了」。
        AppLog.i(
            context,
            TAG,
            "可用格式 ${info.formats.size} 个；选中 video=${video?.formatId}" +
                "(${video?.height}p/${video?.container}) audio=${separateAudio?.formatId}" +
                "(${separateAudio?.container})",
        )
    }

    /**
     * 按 format id 精确取流。
     *
     * format 选择串形如 `"137+140"`：视频 id 在前、音频 id 在后。
     *
     * ★ HLS 清单流同样要跳过 ★
     *   用户选的 id 可能来自**旧版本**生成的选择串（历史记录里存着），
     *   那时可能选中了 m3u8 流 ⇒ 这里也要挡一道，
     *   否则会绕过 [pickBest] 的过滤、又选到下不了的流。
     */
    private fun pickByIds(
        formats: List<YtDlpFormat>,
        formatIds: String,
    ): Pair<YtDlpFormat?, YtDlpFormat?> {
        val ids = formatIds.split('+')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()
        val usable = formats.filter { !it.isHls }
        val video = usable.firstOrNull { it.formatId in ids && it.hasVideo }
        val audio = usable.firstOrNull { it.formatId in ids && !it.hasVideo }
        return video to audio
    }

    /** 未指定方案时：按画质偏好挑最高。 */
    private fun pickBest(
        info: YtDlpInfo,
        request: ResolveRequest,
    ): Pair<YtDlpFormat?, YtDlpFormat?> {
        // ★★ **先把 HLS 流剔掉** ★★
        //   HLS（m3u8）格式的 `url` 是**播放清单**而不是媒体数据，
        //   下载器把它当普通文件下，拿回来的是一段 m3u8 文本 ⇒ 必然失败。
        //   （实测踩过：选中 232(m3u8) 后下载报
        //    "Content-Type 是 application/vnd.apple.mpegurl，与预期的 video/* 不符"。）
        //   ⇒ 选流阶段就把它们排除，只保留**下载器能直下的**直链流。
        val usable = info.formats.filter { !it.isHls }
        val videoOnly = usable.filter { it.hasVideo && !it.hasAudio }
        val progressive = usable.filter { it.hasVideo && it.hasAudio }
        val audioOnly = usable.filter { !it.hasVideo && it.hasAudio }

        val wantsVideo = request.format != DownloadFormat.AUDIO_ONLY
        val wantsAudio = request.format != DownloadFormat.VIDEO_ONLY

        val video = if (wantsVideo) selectVideo(videoOnly, progressive, request) else null
        val audio = if (wantsAudio) selectAudio(audioOnly) else null
        return video to audio
    }

    /**
     * 生成弹窗用的方案列表。
     *
     * **每个可用分辨率都出一项**，从该视频自己支持的最高档一路排到最低档
     * （不同视频的上下限都不一样，所以必须逐个视频动态算，不能写死）。
     *
     * - 视频流：纯视频流 + 渐进式流按 height 去重后降序排列，
     *   同一分辨率内取码率最高的那个；
     * - 音频流：纯音频流按 abr 降序取最高。
     */
    private fun buildOptions(info: YtDlpInfo): List<DownloadOption> {
        // ★ 同 [pickBest]：HLS 清单流下不了 ⇒ 不进方案列表，
        //   否则用户在弹窗里选中的会是「看着有、实际下不动」的流。
        val usable = info.formats.filter { !it.isHls }
        val videoOnly = usable.filter { it.hasVideo && !it.hasAudio }
        val progressive = usable.filter { it.hasVideo && it.hasAudio }
        val audioOnly = usable.filter { !it.hasVideo && it.hasAudio }

        val bestAudio = audioOnly.maxByOrNull { it.audioBitrate }

        // 该视频实际支持的每一个分辨率（最高 → 最低）
        val resolutions = (videoOnly + progressive)
            .map { it.height }
            .filter { it > 0 }
            .distinct()
            .sortedDescending()

        return buildList {
            // ① 视频 + 音频：逐个分辨率
            for (height in resolutions) {
                val video = bestVideoAt(videoOnly, progressive, height) ?: continue
                if (bestAudio != null) {
                    add(
                        DownloadOption(
                            kind = DownloadOptionKind.VIDEO_WITH_AUDIO,
                            resolution = "${height}p",
                            container = video.container,
                            detail = "${video.container.uppercase()} + ${bestAudio.container.uppercase()}",
                            formatIds = "${video.formatId}+${bestAudio.formatId}",
                        )
                    )
                }
            }

            // ② 仅视频：逐个分辨率
            for (height in resolutions) {
                val video = bestVideoAt(videoOnly, progressive, height) ?: continue
                add(
                    DownloadOption(
                        kind = DownloadOptionKind.VIDEO_ONLY,
                        resolution = "${height}p",
                        container = video.container,
                        detail = "${video.container.uppercase()} · 无声",
                        formatIds = video.formatId,
                    )
                )
            }

            // ③ 仅音频：最高音质
            if (bestAudio != null) {
                add(
                    DownloadOption(
                        kind = DownloadOptionKind.AUDIO_ONLY,
                        resolution = null,
                        container = bestAudio.container,
                        detail = "${bestAudio.audioBitrate} kbps",
                        formatIds = bestAudio.formatId,
                    )
                )
            }
        }
    }

    /** 同一分辨率下挑最好的那条：优先纯视频流，其次渐进式；同源里取码率最高的。 */
    private fun bestVideoAt(
        videoOnly: List<YtDlpFormat>,
        progressive: List<YtDlpFormat>,
        height: Int,
    ): YtDlpFormat? =
        videoOnly.filter { it.height == height }.maxByOrNull { it.bitrate }
            ?: progressive.filter { it.height == height }.maxByOrNull { it.bitrate }

    private fun selectVideo(
        videoOnly: List<YtDlpFormat>,
        progressive: List<YtDlpFormat>,
        request: ResolveRequest,
    ): YtDlpFormat? {
        val maxHeight = request.quality.maxHeight
        val pool = if (videoOnly.isNotEmpty()) videoOnly else progressive
        if (pool.isEmpty()) return null
        val withinLimit = pool.filter { maxHeight == null || it.height <= maxHeight }
        return if (withinLimit.isNotEmpty()) {
            withinLimit.maxByOrNull { it.height }
        } else {
            // 全部高于画质上限时，退而取最低的一档，保证不违背用户偏好。
            pool.minByOrNull { it.height }
        }
    }

    private fun selectAudio(audioOnly: List<YtDlpFormat>): YtDlpFormat? {
        if (audioOnly.isEmpty()) return null
        return audioOnly.sortedWith(
            compareByDescending<YtDlpFormat> { it.container in PREFERRED_AUDIO_CONTAINERS }
                .thenByDescending { it.audioBitrate },
        ).firstOrNull()
    }

    private companion object {
        private val PREFERRED_AUDIO_CONTAINERS = setOf("m4a", "mp4", "m4b")

        /**
         * 最多解析几次。
         *
         * 解析结果可能**残缺**（同一视频两次拿到的流不一样）⇒ 第一次不符就重试一次。
         * 两次都不符 ⇒ 报「没拿到可下载的流」，不拿残缺结果凑合。
         */
        private const val MAX_RESOLVE_ATTEMPTS = 2

        private const val TAG = "YTDown.Resolver"
    }
}
