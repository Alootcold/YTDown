package com.ytdown.app.download

import java.io.File
import java.io.IOException

/**
 * 一条流应该是什么类型。
 */
enum class StreamKind {
    VIDEO,
    AUDIO;

    /** 该类型的直链**应当**返回的 Content-Type 前缀。 */
    val mimePrefix: String get() = if (this == VIDEO) "video/" else "audio/"
}

/**
 * 对一条流的期待：用来判断服务端回来的到底是**媒体流**还是**拦截页**。
 *
 * @param kind 期望的流类型
 * @param durationSeconds 已知时长（秒）；未知时传 0 —— 它决定「多小才算小」
 */
data class StreamExpectation(
    val kind: StreamKind,
    val durationSeconds: Long,
)

/**
 * 服务端返回的**不是媒体流**，而是拦截页 / 错误页。
 *
 * ★ 实测事故：未导入 Cookies 时，YouTube 的 CDN 直链**不会**返回 403，
 *   而是返回一份约 **2.7 MB** 的 HTML / JSON 拦截页
 *   （"Sign in to confirm you're not a bot"）。
 *   旧版本不校验响应 ⇒ 这份拦截页被当成视频整份下载下来，
 *   还进了 FFmpeg 合并 ⇒ 白白吃掉流量与时间，最后产出一个打不开的文件。
 *
 * ⇒ 判定为拦截时：**立刻终止**、**删掉已落盘的垃圾**，
 *   并提示用户去设置里导入 Cookies。
 */
class BlockedStreamException(
    val kind: StreamKind,
    /** 服务端实际返回的 Content-Type（可能为空）。 */
    val mimeType: String?,
    /** 判定原因（写日志用，不直接展示给用户）。 */
    val reason: String,
) : IOException("响应不是媒体流：$reason")

/**
 * 响应校验器。
 *
 * 三道闸门，从便宜到贵：
 * 1. **Content-Type** —— 最便宜，也最准：`text/html` / `application/json` 一律拦下；
 * 2. **体积兜底** —— 服务端没给 Content-Length、或把拦截页标成了 `video/mp4` 时兜底；
 * 3. **魔数嗅探** —— 落盘前看头几个字节，是不是 HTML / JSON 文本。
 *
 * 三道闸门都通过，才允许这段字节进文件、进而进 FFmpeg。
 */
object StreamGuard {

    /** 媒体流的最小可信体积：1 MB。 */
    const val MIN_PLAUSIBLE_BYTES = 1L * 1024 * 1024

    /**
     * 最低码率下每秒的字节数（约 24 kbps）。
     *
     * 短视频的真实体积可能远小于 1 MB（一段 144p 的 10 秒片子只有几百 KB），
     * ⇒ 下限取「1 MB」与「时长 × 该值」中**较小**的那个，
     * 短片自动放宽，长视频仍守住 1 MB。
     */
    const val MIN_BYTES_PER_SECOND = 3_000L

    /**
     * 校验 Content-Type。
     *
     * @return 判定失败的原因；`null` 表示通过。
     */
    fun checkContentType(kind: StreamKind, mimeType: String?): String? {
        val mime = mimeType?.substringBefore(';')?.trim()?.lowercase().orEmpty()
        // 服务端没给类型 ⇒ 交给魔数与体积兜底，不在这里误杀
        if (mime.isEmpty()) return null
        // ★ 拦截页的两种典型形态
        if (mime == "text/html" || mime == "application/json") {
            return "服务端返回了 $mime（拦截页），不是媒体流"
        }
        // 其余 text/*（纯文本、XML）同样不是媒体
        if (mime.startsWith("text/")) {
            return "服务端返回了 $mime，不是媒体流"
        }
        // 二进制流：容器千变万化，放行，交给魔数判断
        if (mime.contains("octet-stream") || mime.startsWith("binary/")) return null
        if (mime.startsWith(kind.mimePrefix)) return null
        // ★ 例外：纯音频流（m4a）的容器本来就是 mp4，部分 CDN 会把它的
        //   Content-Type 报成 `video/mp4` ⇒ 音频流遇到 video/mp4 时放行。
        //   （解析器本来就优先挑 m4a/mp4 容器，见 YtDlpVideoResolver.PREFERRED_AUDIO_CONTAINERS；
        //     真正的拦截页由「魔数嗅探」那一道兜住。）
        if (kind == StreamKind.AUDIO && mime == "video/mp4") return null
        return "Content-Type 是 $mime，与预期的 ${kind.mimePrefix}* 不符"
    }

    /**
     * 体积兜底：这个大小是否**小得不可能**是该时长的媒体流。
     *
     * @param totalBytes 总字节数（未知时传 0 或负数 ⇒ 不判）
     * @param durationSeconds 已知时长（秒），未知时传 0
     */
    fun isImplausiblySmall(totalBytes: Long, durationSeconds: Long): Boolean {
        if (totalBytes <= 0L) return false
        val floor = minOf(
            MIN_PLAUSIBLE_BYTES,
            durationSeconds.coerceAtLeast(0L) * MIN_BYTES_PER_SECOND,
        )
        return totalBytes < floor
    }

    /**
     * 魔数嗅探：开头是不是 HTML / JSON 文本。
     *
     * 媒体容器的开头永远是二进制签名（mp4 是 `00 00 00 ?? ftyp`、
     * webm 是 `1A 45 DF A3`），**绝不会**以 `<` 或 `{` 开头 ⇒ 判定安全。
     */
    fun looksLikeInterception(head: ByteArray): Boolean {
        var index = 0
        // 跳过 BOM 与前导空白
        while (index < head.size && head[index].toInt().toChar().isWhitespace()) index++
        if (index >= head.size) return false
        return when (head[index].toInt().toChar()) {
            '<' -> true // HTML / XML
            '{', '[' -> true // JSON
            else -> false
        }
    }

    /**
     * 魔数嗅探：开头是不是**已知媒体容器**的签名。
     *
     * 用于「已经落盘的文件」再验一次 —— 拦在 FFmpeg 合并之前。
     */
    fun looksLikeMedia(head: ByteArray): Boolean {
        if (head.size < 4) return false
        // ISO-BMFF：mp4 / m4a / mov / 3gp ⇒ 偏移 4 处是 "ftyp"
        if (head.size >= 8 && head[4] == 'f'.code.toByte() &&
            head[5] == 't'.code.toByte() &&
            head[6] == 'y'.code.toByte() &&
            head[7] == 'p'.code.toByte()
        ) {
            return true
        }
        // Matroska / WebM
        if (head[0] == 0x1A.toByte() && head[1] == 0x45.toByte() &&
            head[2] == 0xDF.toByte() && head[3] == 0xA3.toByte()
        ) {
            return true
        }
        // Ogg（opus / vorbis）
        if (head[0] == 'O'.code.toByte() && head[1] == 'g'.code.toByte() &&
            head[2] == 'g'.code.toByte() && head[3] == 'S'.code.toByte()
        ) {
            return true
        }
        // FLV
        if (head[0] == 'F'.code.toByte() && head[1] == 'L'.code.toByte() && head[2] == 'V'.code.toByte()) {
            return true
        }
        // MPEG-TS：每 188 字节一个同步字节
        if (head.size >= 189 && head[0] == 0x47.toByte() && head[188] == 0x47.toByte()) return true
        return false
    }

    /**
     * 判断一个已落盘的文件是不是「像媒体文件」。
     *
     * @return true = 头部是已知媒体容器；false = 不是（多半是拦截页）
     */
    fun looksLikeMediaFile(file: File): Boolean {
        if (!file.isFile || file.length() <= 0L) return false
        val head = ByteArray(192)
        var read = 0
        try {
            file.inputStream().use { input ->
                while (read < head.size) {
                    val count = input.read(head, read, head.size - read)
                    if (count <= 0) break
                    read += count
                }
            }
        } catch (error: IOException) {
            return false
        }
        return looksLikeMedia(head.copyOf(read))
    }
}
