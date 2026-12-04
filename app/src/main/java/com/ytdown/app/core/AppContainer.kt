package com.ytdown.app.core

import android.content.Context
import com.ytdown.app.data.local.CookieStore
import com.ytdown.app.data.local.FormatConverter
import com.ytdown.app.data.local.GlassParamsStore
import com.ytdown.app.data.local.HistoryStore
import com.ytdown.app.data.local.SettingsStore
import com.ytdown.app.data.local.TaskStore
import com.ytdown.app.data.local.isProxyReachable
import com.ytdown.app.data.local.readSystemProxy
import com.ytdown.app.data.repository.CatalogRepository
import com.ytdown.app.data.repository.DownloadRepository
import com.ytdown.app.data.resolver.VideoResolver
import com.ytdown.app.data.resolver.YtDlpVideoResolver
import com.ytdown.app.data.engine.EngineManager
import com.ytdown.app.download.FfmpegMediaMerger
import com.ytdown.app.download.MediaMerger
import com.ytdown.app.download.SegmentDownloader
import okhttp3.OkHttpClient
import java.io.File
import java.net.InetSocketAddress
import java.net.Proxy
import java.util.concurrent.TimeUnit

/**
 * 手工依赖容器。
 *
 * 刻意不引入 DI 框架：依赖关系只有十余条，手写容器反而更直观，
 * 也避免注解处理器与版本耦合带来的构建风险。
 */
class AppContainer(context: Context) {

    private val appContext: Context = context.applicationContext

    val httpClient: OkHttpClient by lazy { buildHttpClient(proxyFor(appContext)) }

    /**
     * 按**指定的网络路径**构建下载用的 OkHttp 客户端。
     *
     * ★★★ 为什么下载必须复刻解析时走通的那条路径 ★★★
     *   YouTube 的 CDN 直链里带着 `ip=` 参数，**与解析时的出口 IP 绑定**。
     *   而解析是会**回退**的：代理路径被风控 → 改走直连 → 解析成功。
     *   此时直链的 `ip=` 是**直连出口**，若下载还按代理走 ⇒ 出口 IP 对不上 ⇒ 403。
     *
     *   ⇒ 解析阶段把「实际生效的路径」记在 [ResolvedStream.resolvedPath] 里，
     *     下载阶段照着建客户端，两边出口 IP 才严格一致。
     *
     * @param proxy 代理地址（`scheme://host:port`）；传 null 表示**直连**。
     */
    fun buildHttpClient(proxy: String?): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .retryOnConnectionFailure(true)
        // ★★ 显式挂代理 —— 解析与下载必须走**同一条**网络路径 ★★
        //   解析阶段 yt-dlp 是带 `--proxy` 跑的（见 [YtDlpManager]），
        //   而下载阶段的 CDN 直链如果不走同一个代理，就会出现：
        //     · 解析成功、下载时 `SSLHandshakeException: connection closed`；
        //     · 或直链被 CDN 判 403（`ip=` 与出口不符）。
        //   实测踩过：解析走代理拿到直链，下载直连 ⇒ 握手直接被掐断。
        //
        //   ⚠ 端口探不通就当没有代理：喂一个连不上的代理反而会把能通的直连也搞挂。
        .apply { proxy?.let { raw -> proxyAddress(raw)?.let { proxy(Proxy(Proxy.Type.HTTP, it)) } } }
        .build()

    val settingsStore: SettingsStore by lazy { SettingsStore(appContext) }
    val taskStore: TaskStore by lazy { TaskStore(appContext) }
    val historyStore: HistoryStore by lazy { HistoryStore(appContext) }

    /** 液态玻璃材质参数（调参面板实时下发）。 */
    val glassParamsStore: GlassParamsStore by lazy { GlassParamsStore(appContext) }

    /** cookies.txt 的导入与状态（绕开 YouTube 的登录校验）。 */
    val cookieStore: CookieStore by lazy { CookieStore(appContext) }

    /** FFmpeg 格式转换器（设置页 → 工具 → 格式转换）。 */
    val formatConverter: FormatConverter by lazy {
        FormatConverter(
            context = appContext,
            ffmpegBinary = engineManager.ffmpegFile,
            ffprobeBinary = File(engineManager.ffmpegFile.parentFile, "libffprobe.so"),
            ffmpegLibraryDir = engineManager.ffmpegLibraryDir,
            pythonLibraryDir = engineManager.pythonLibraryDir,
        )
    }

    val engineManager: EngineManager by lazy {
        EngineManager(appContext, httpClient, settingsStore)
    }

    /** 解析器：只换直链，不下载。 */
    val videoResolver: VideoResolver by lazy {
        YtDlpVideoResolver(appContext)
    }

    /** 原生下载器（默认走系统代理；实际下载时按解析路径重建，见 [buildHttpClient]）。 */
    val segmentDownloader: SegmentDownloader by lazy { SegmentDownloader(httpClient) }

    /** 合并器：内置 ffmpeg 可用时合并，否则保留双文件。 */
    val mediaMerger: MediaMerger by lazy {
        FfmpegMediaMerger(
            context = appContext,
            binary = engineManager.ffmpegFile,
            libraryDir = engineManager.ffmpegLibraryDir,
            pythonLibraryDir = engineManager.pythonLibraryDir,
        )
    }

    val downloadRepository: DownloadRepository by lazy {
        DownloadRepository(appContext, taskStore, historyStore, videoResolver)
    }

    val catalogRepository: CatalogRepository by lazy { CatalogRepository() }

    /**
     * 当前可用的系统代理（地址 + 端口）。
     *
     * 探不通就返回 null —— 喂一个连不上的代理，
     * 反而会把本来能通的直连路径也搞挂（症状是 Connection refused）。
     */
    private fun proxyFor(context: Context): String? {
        val raw = readSystemProxy(context) ?: return null
        if (!isProxyReachable(raw)) return null
        return raw
    }

    /** `scheme://host:port` → [InetSocketAddress]；格式不对返回 null。 */
    private fun proxyAddress(raw: String): InetSocketAddress? = runCatching {
        val parsed = java.net.URL(raw)
        val port = parsed.port.takeIf { it > 0 } ?: 80
        InetSocketAddress(parsed.host, port)
    }.getOrNull()
}
