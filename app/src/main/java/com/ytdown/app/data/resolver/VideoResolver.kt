package com.ytdown.app.data.resolver

import com.ytdown.app.data.model.DownloadFormat
import com.ytdown.app.data.model.DownloadOption
import com.ytdown.app.data.model.QualityPreference

/** 解析请求参数。 */
data class ResolveRequest(
    val format: DownloadFormat,
    val quality: QualityPreference,
    /**
     * 用户在「画质选择」弹窗里选定的 format 选择串（如 `"137+140"`）。
     *
     * 非空时按它**精确取流**（选了什么就下什么）；
     * 为空时按 [format] + [quality] 的默认规则挑最高。
     */
    val explicitFormatIds: String? = null,
    /**
     * 解析时走哪条**网络路径**。
     *
     * - `null`（默认）：自动 —— 先走系统代理，被 YouTube 风控拦下时**自动再试一次直连**
     *   （手机的直连出口常常是住宅 IP，而代理节点多半是机房段）；
     * - `true`：只走系统代理；
     * - `false`：只走直连（用户在解析失败弹窗里点「直连重试」时走这条）。
     */
    val useSystemProxy: Boolean? = null,
)

/**
 * 解析结果：只有直链与元信息，**不含任何文件内容**。
 */
data class ResolvedStream(
    val title: String,
    val author: String,
    val durationSeconds: Long,
    val thumbnailUrl: String?,
    val videoUrl: String?,
    val audioUrl: String?,
    val videoContainer: String,
    val audioContainer: String,
    /** 音频已内嵌在视频流中（渐进式格式），此时 [audioUrl] 为 null。 */
    val audioEmbedded: Boolean = false,
    /** 播放量；解析不到时为 0。 */
    val viewCount: Long = 0L,
    /** 点赞数；解析不到时为 0。 */
    val likeCount: Long = 0L,
    /**
     * 下载视频直链时必须附带的请求头。
     *
     * YouTube 的 CDN 直链缺少这些头会返回 403，因此下载阶段要原样带上。
     */
    val videoHeaders: Map<String, String> = emptyMap(),
    /** 下载音频直链时必须附带的请求头。 */
    val audioHeaders: Map<String, String> = emptyMap(),
    /**
     * ★★★ 下载直链时必须附带的 **`Cookie` 请求头**（登录态会话本身）。
     *
     * ★ 为什么单独一个字段、不能指望 `httpHeaders` 里带 ★★
     *   yt-dlp 源码 `_calc_headers()` 里有这么一段（`yt_dlp/YoutubeDL.py`）：
     *   ```python
     *   # The `Cookie` header is removed to prevent leaks and unscoped cookies.
     *   res.pop('Cookie', None)
     *   ```
     *   —— 它**故意**把 Cookie 从 `http_headers` 里摘掉（防泄漏到其它域），
     *   改放到 `info_dict['cookies']` 这个独立字段。
     *   而引擎库给我们的映射器（`VideoFormat`）**只暴露 `httpHeaders`**，
     *   **不暴露 cookies** ⇒ App 自己的 OkHttp 下载器天然拿不到会话 Cookie。
     *
     *   ⇒ 后果：登录态解析出来的**鉴权直链**，下载时照样 403。
     *     这就是「导了 cookies 也下不了」的第一大原因。
     *
     * ⇒ 这里由 App 侧从 cookies.txt 自己拼一份（同域口径，见
     *   [com.ytdown.app.data.local.buildYouTubeCookieHeader]），
     *   下载时注入到请求头里。
     *
     * 匿名状态下为 null（不带 Cookie，行为与之前一致）。
     */
    val sessionCookie: String? = null,
    /**
     * ★★★ 解析这条直链时**实际生效的网络路径**（`"代理"` / `"直连"`）。
     *
     * ★ 为什么必须记下来 ★★
     *   YouTube 的 CDN 直链里带着 `ip=` 参数，**与解析时的出口 IP 绑定**。
     *   而解析是会**回退**的：代理路径被风控 → 改走直连 → 解析成功。
     *   此时直链的 `ip=` 是**直连出口**，若下载器却按代理走 ⇒ 出口 IP 对不上 ⇒ 403。
     *
     *   ⇒ 下载阶段必须**复刻解析时真正走通的那条路径**，两边出口 IP 才一致。
     *
     * 为 null 表示"按默认（跟随系统代理）"。
     */
    val resolvedPath: String? = null,
    /**
     * 解析出来的可选下载方案（供下载前弹窗展示）。
     *
     * 由引擎的 `--dump-json` 结果生成：纯视频流按 height 取最高、
     * 纯音频流按 abr 取最高。没有可用流时为空列表。
     */
    val options: List<DownloadOption> = emptyList(),
)

/** 解析失败的原因分类，便于 UI 给出准确提示。 */
enum class ResolverError {
    ENGINE_MISSING,
    ENGINE_FAILED,
    INVALID_URL,
    NO_STREAM,
}

class ResolverException(
    val error: ResolverError,
    val detail: String? = null,
) : Exception(detail ?: error.name)

/**
 * 解析器契约。
 *
 * 实现类只允许做一件事：**把页面链接换算成真实的音视频直链**。
 * 禁止在此接口内进行任何文件下载或进度回调。
 */
interface VideoResolver {
    /** 解析器标识，便于设置页展示当前使用的解析后端。 */
    val id: String

    suspend fun resolve(sourceUrl: String, request: ResolveRequest): ResolvedStream
}
