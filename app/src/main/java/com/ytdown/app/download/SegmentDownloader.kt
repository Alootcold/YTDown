package com.ytdown.app.download

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import kotlin.coroutines.coroutineContext

/**
 * 原生分片下载器（OkHttp）。
 *
 * 职责边界：
 * - 只负责把一条直链的内容写进本地文件；
 * - 进度以**字节**形式上报，绝不自己计算百分比，避免多方各算一份导致跳变；
 * - 支持 HTTP Range 断点续传：文件已存在且服务端支持时从断点继续。
 */
class SegmentDownloader(private val client: OkHttpClient) {

    /**
     * 下载单个分片。
     *
     * @param headers 解析时引擎随直链一起给回来的请求头（`http_headers`）。
     *   **必须原样带上**：YouTube 的 CDN 直链缺少这些头会直接返回 403。
     * @param sessionCookie **登录态的会话 Cookie**（`Cookie` 头的值）。
     *   ★ 登录态下**必须**带，否则 CDN 直链鉴权失败 ⇒ 403。
     *   （解析阶段 yt-dlp 故意把 Cookie 从 `http_headers` 里摘掉了，
     *   引擎映射器又不暴露 cookies 字段 ⇒ 由 App 侧自己拼、自己带。）
     * @param expectation 对这条流的期待（类型 + 时长）—— 用于**响应校验**
     * @param onTotalKnown 服务端返回的总大小（未知时为 -1），只会回调一次，用于冻结进度分母
     * @param onProgress 已写入文件的累计字节数
     * @return 最终写入的累计字节数
     * @throws BlockedStreamException 服务端返回的不是媒体流（拦截页 / 错误页）
     */
    suspend fun download(
        url: String,
        target: File,
        headers: Map<String, String> = emptyMap(),
        sessionCookie: String? = null,
        expectation: StreamExpectation,
        onTotalKnown: (Long) -> Unit,
        onProgress: suspend (Long) -> Unit,
    ): Long = withContext(Dispatchers.IO) {
        target.parentFile?.mkdirs()
        val existing = if (target.exists()) target.length() else 0L

        val request = Request.Builder()
            .url(url)
            .apply {
                headers.forEach { (name, value) ->
                    if (name.lowercase() !in IGNORED_REQUEST_HEADERS) header(name, value)
                }
                // 引擎没给 UA 时才用兜底的那个（引擎给的更贴近期解析会话）
                if (headers.keys.none { it.equals("User-Agent", ignoreCase = true) }) {
                    header("User-Agent", USER_AGENT)
                }
                // ★★★ 登录态的会话 Cookie ★★★
                //   解析带登录态、下载不带 ⇒ CDN 鉴权失败 ⇒ 403。
                //   这里显式补上（引擎给的头里没有 Cookie，见 kdoc）。
                sessionCookie?.takeIf { it.isNotBlank() }?.let { header("Cookie", it) }
            }
            .apply { if (existing > 0L) header("Range", "bytes=$existing-") }
            .build()

        // ★ 自检：确认会话 Cookie **真的**进了请求头。
        //   只记长度不记内容（Cookie 是凭据，不能进日志）。
        Log.i(
            TAG,
            "下载请求：host=${runCatching { java.net.URI(url).host }.getOrNull()}；" +
                "Cookie=${sessionCookie?.length ?: 0} 字符；" +
                "头=${request.headers.names().joinToString(",")}",
        )

        try {
            client.newCall(request).execute().use { response ->
                val body = response.body ?: throw IOException("响应体为空")
                if (!response.isSuccessful) throw IOException("HTTP ${response.code}")

                // ★★ 响应校验（第 1 道）：Content-Type 必须对得上。
                //   未导入 Cookies 时 YouTube 不返回 403，而是返回一份约 2.7 MB 的
                //   HTML / JSON 拦截页 ⇒ 不校验的话它会被当成视频整份下下来，
                //   再进 FFmpeg 合并，白白吃掉流量还产出一个打不开的文件。
                val mimeType = body.contentType()?.toString()
                StreamGuard.checkContentType(expectation.kind, mimeType)?.let { reason ->
                    throw BlockedStreamException(expectation.kind, mimeType, reason)
                }

                val contentLength = body.contentLength()
                val append = response.code == 206 && existing > 0L
                val startOffset = if (append) existing else 0L
                val total = when {
                    contentLength < 0L -> -1L
                    append -> startOffset + contentLength
                    else -> contentLength
                }

                // ★ 响应校验（第 2 道）：体积兜底。
                //   服务端把拦截页标成 `video/mp4` 时，Content-Type 拦不住，
                //   但「这个时长只给得出这么点字节」依然可疑。
                if (total > 0L && StreamGuard.isImplausiblySmall(total, expectation.durationSeconds)) {
                    throw BlockedStreamException(
                        expectation.kind,
                        mimeType,
                        "内容长度只有 $total 字节，不可能是媒体流",
                    )
                }

                // 总大小只在这里冻结一次，避免进度分母中途变化导致百分比回退。
                onTotalKnown(total)

                var written = startOffset
                var sniffed = false
                body.byteStream().use { input ->
                    FileOutputStream(target, append).use { sink ->
                        val buffer = ByteArray(BUFFER_SIZE)
                        while (true) {
                            coroutineContext.ensureActive()
                            val read = input.read(buffer)
                            if (read == -1) break
                            // ★ 响应校验（第 3 道）：魔数嗅探 —— 落盘之前看一眼头几个字节。
                            //   媒体容器的开头是二进制签名（mp4 的 "ftyp"、webm 的 EBML），
                            //   绝不会以 `<` 或 `{` 开头 ⇒ 判定安全、且拦在写盘之前。
                            if (!sniffed && read > 0) {
                                sniffed = true
                                val head = buffer.copyOf(read)
                                if (StreamGuard.looksLikeInterception(head)) {
                                    throw BlockedStreamException(
                                        expectation.kind,
                                        mimeType,
                                        "响应开头是 HTML/JSON 文本",
                                    )
                                }
                            }
                            sink.write(buffer, 0, read)
                            written += read
                            onProgress(written)
                        }
                    }
                }

                // 服务端没给 Content-Length 时，只能落完盘再判一次体积
                if (StreamGuard.isImplausiblySmall(written, expectation.durationSeconds)) {
                    throw BlockedStreamException(
                        expectation.kind,
                        mimeType,
                        "落盘后只有 $written 字节，不可能是媒体流",
                    )
                }
                written
            }
        } catch (blocked: BlockedStreamException) {
            // ★ 垃圾文件绝不能留在盘上：留着会被下一次「断点续传」当成已有分片接上去，
            //   或者被误当成成品发布。判定为拦截 ⇒ 连同已写入的部分一起删掉。
            target.delete()
            throw blocked
        }
    }

    companion object {
        private const val TAG = "YTDown.Segment"
        private const val BUFFER_SIZE = 256 * 1024

        /**
         * **不能**照抄引擎给的这些头：
         * - `Accept-Encoding`：OkHttp 自己管透明解压（gzip）；
         *   一旦手工写上，OkHttp 就不再自动解压 ⇒ 落盘的是 gzip 原始字节，文件直接坏掉。
         * - `Connection` / `Host` / `Content-Length` / `Transfer-Encoding`：逐跳头，由 HTTP 栈自己管。
         */
        private val IGNORED_REQUEST_HEADERS = setOf(
            "accept-encoding",
            "connection",
            "host",
            "content-length",
            "transfer-encoding",
        )

        const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/125.0.0.0 Safari/537.36"
    }
}
