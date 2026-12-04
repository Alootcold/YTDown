package com.ytdown.app.data.local

import android.content.Context
import android.net.Uri
import com.ytdown.app.R
import com.ytdown.app.core.cookieCandidates
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/** 已导入的 cookies.txt 状态。 */
data class CookieStatus(
    val sizeBytes: Long,
    val modifiedAt: Long,
)

/**
 * cookies.txt 的体检报告。
 *
 * [authenticated] 严格复刻 yt-dlp 自己的判定规则（yt_dlp/extractor/youtube/_base.py）：
 * ```python
 * has_login_info = 'LOGIN_INFO' in self._youtube_cookies
 * return bool(has_login_info and (yt_sapisid or yt_1psapisid or yt_3psapisid))
 * ```
 * 也就是说，**光有 `__Secure-3PSID` 不算登录态**，必须还有 `LOGIN_INFO`。
 * 缺了它，yt-dlp 会当匿名用户处理，于是照样撞上「Sign in to confirm you're not a bot」。
 */
data class CookieReport(
    val imported: Boolean,
    val sizeBytes: Long,
    val modifiedAt: Long,
    /** 是否含 yt-dlp 认可的登录态 Cookie。 */
    val authenticated: Boolean,
    /** 缺失的登录态 Cookie（人类可读的名字）。 */
    val missingAuthCookies: List<String>,
    /** YouTube Cookie 总数。 */
    val youtubeCookieCount: Int,
    /** 其中已过期的条数。 */
    val expiredCount: Int,
)

/**
 * yt-dlp 认可的三种会话 Cookie 之一即可。
 *
 * ★ 名称必须与 yt-dlp 源码**逐字一致**（`yt_dlp/extractor/youtube/_base.py`）：
 *   `SAPISID` / `__Secure-1PAPISID` / `__Secure-3PAPISID`
 *   —— 注意是 `__Secure-1PAPISID`（**1PA**），不是 `__Secure-1PSID`。
 *   写错一个字母 ⇒ 永远判不出登录态。
 */
private val AUTH_SID_COOKIES = setOf("SAPISID", "__Secure-1PAPISID", "__Secure-3PAPISID")

/** 判定登录态所必需的 Cookie。 */
private const val AUTH_LOGIN_INFO = "LOGIN_INFO"

/**
 * ★ YouTube 的**全部**相关 Cookie 域。
 *
 * 浏览器导出时，登录凭据分散在**两个**域上：
 * - `.youtube.com`：`LOGIN_INFO`、`__Secure-3PSID`、`SID`、`HSID` ……
 * - `.google.com`：`SAPISID`、`__Secure-1PAPISID`、`__Secure-3PAPISID`（**SID 家族在这里**）
 *
 * ⚠ 这不是理论推测，是实测（用 yt-dlp 自己的 `YoutubeDLCookieJar` 跑的）：
 *   只带 `.youtube.com` 域 + `.google.com` 域的 SAPISID ⇒
 *   `get_cookies_for_url('https://www.youtube.com')` **只拿到 LOGIN_INFO，拿不到 SID** ⇒
 *   `is_authenticated == False` ⇒ yt-dlp 把登录态当匿名处理 ⇒ 照样撞 bot 检测。
 *
 *   ⇒ 所以 SID 家族**必须**能从 `.youtube.com` 这个域被取到，
 *   否则「导了 cookies 也照样下不了」。规范化见 [normalizeCookieFile]。
 */
private val YOUTUBE_COOKIE_DOMAINS = setOf("youtube.com", "google.com")

/**
 * 把 cookies.txt 里属于 YouTube / Google 的条目**统一**成 `.youtube.com` 域。
 *
 * ★ 为什么必须做这一步 ★
 *   yt-dlp 判定登录态时只取 `https://www.youtube.com` 的 cookie
 *   （`_youtube_cookies` ⇒ `_get_cookies('https://www.youtube.com')`）。
 *   而浏览器导出工具经常把 SID 家族写成 `.google.com` 域 ⇒ 取不到 ⇒ 登录态失效。
 *
 *   ⇒ 把 `youtube.com` / `google.com` 域的条目统一改成 `.youtube.com` +
 *     `include_subdomains=TRUE`，保证 `www.youtube.com` 一定命中。
 *
 * ⚠ 只改这两个域，**别的域一律原样保留**（`accounts.google.com` 之类不动），
 *   免得把用户其它站点的会话搅乱。
 */
internal fun normalizeCookieFile(text: String): String {
    val out = StringBuilder()
    text.lineSequence().forEach { raw ->
        val line = raw.trimEnd('\r')
        if (line.isBlank() || line.startsWith("#")) {
            out.append(line).append('\n')
            return@forEach
        }
        // Netscape 格式是 TAB 分隔的 7 段：domain / include_subdomains / path /
        // secure / expires / name / value
        val parts = line.split('\t')
        if (parts.size < 7) {
            out.append(line).append('\n')
            return@forEach
        }
        val domain = parts[0].removePrefix("#HttpOnly_").trim().lowercase()
        val bare = domain.removePrefix(".")
        if (bare !in YOUTUBE_COOKIE_DOMAINS) {
            // 其它域：原样保留
            out.append(line).append('\n')
            return@forEach
        }
        // 统一成 `.youtube.com` + TRUE（带前导点才能匹配 www. / m. 等所有子域）
        val fixed = buildList {
            add(".youtube.com")
            add("TRUE")
            add(parts[2])
            add(parts[3])
            add(parts[4])
            add(parts[5])
            add(parts[6])
        }
        out.append(fixed.joinToString("\t")).append('\n')
    }
    return out.toString()
}

/**
 * 从 cookies.txt 里取出**能命中 `www.youtube.com`** 的 Cookie，拼成 HTTP `Cookie` 头。
 *
 * ★ 为什么 App 需要自己拼这个头 ★
 *   yt-dlp 解析出来的 format 里，`http_headers` **不含 Cookie** —— 源码
 *   `_calc_headers()` 里明写：
 *   ```python
 *   # The `Cookie` header is removed to prevent leaks and unscoped cookies.
 *   res.pop('Cookie', None)
 *   ```
 *   而引擎库给我们的映射器（`VideoFormat`）**只暴露 `httpHeaders`，不暴露 cookies**。
 *   ⇒ 我们自己的 OkHttp 下载器**天然拿不到会话 Cookie** ⇒
 *     登录态解析出来的鉴权直链，下载时照样 403。
 *
 * ★ 口径必须与 yt-dlp 一致 ★
 *   这里只取**域匹配 `www.youtube.com`** 的条目（与 yt-dlp 的 `_youtube_cookies` 同口径），
 *   否则会带上引擎根本不认的 cookie，反而可能触发 CDN 的异常判定。
 *
 * @return 形如 `k=v; k2=v2`；没有可用条目时返回 null。
 */
internal fun buildYouTubeCookieHeader(text: String): String? {
    val pairs = LinkedHashMap<String, String>()
    text.lineSequence().forEach { raw ->
        val line = raw.trimEnd('\r')
        if (line.isBlank() || line.startsWith("#")) return@forEach
        val parts = line.split('\t')
        if (parts.size < 7) return@forEach
        val domain = parts[0].removePrefix("#HttpOnly_").trim().lowercase()
        val bare = domain.removePrefix(".")
        // 只要能命中 www.youtube.com 的域：.youtube.com / youtube.com（子域）
        // 以及被规范化过的 .google.com（罕见，保留兼容）
        val matchesYoutube = bare == "youtube.com"
        if (!matchesYoutube) return@forEach
        val name = parts[5].trim()
        val value = parts[6]
        if (name.isEmpty()) return@forEach
        pairs[name] = value
    }
    if (pairs.isEmpty()) return null
    return pairs.entries.joinToString("; ") { "${it.key}=${it.value}" }
}

/**
 * 解析 cookies.txt，给出体检报告。
 *
 * 只读名称与过期时间，**不读 Cookie 值**。
 */
fun analyzeCookieFile(file: File): CookieReport {
    if (!file.isFile || file.length() <= 0L) {
        return CookieReport(
            imported = false,
            sizeBytes = 0L,
            modifiedAt = 0L,
            authenticated = false,
            missingAuthCookies = emptyList(),
            youtubeCookieCount = 0,
            expiredCount = 0,
        )
    }

    val now = System.currentTimeMillis() / 1000L
    val names = mutableSetOf<String>()
    var youtubeCount = 0
    var expired = 0

    runCatching {
        file.useLines { lines ->
            lines.forEach { line ->
                if (line.isBlank() || line.startsWith("#")) return@forEach
                // Netscape 格式是 TAB 分隔；值里可能含空格，所以优先按 TAB 切。
                val parts = line.split('\t').let { fields ->
                    if (fields.size >= 7) fields else line.split(Regex("\\s+"), limit = 7)
                }
                if (parts.size < 7) return@forEach
                val domain = parts[0].removePrefix("#HttpOnly_").trim().lowercase()
                val bare = domain.removePrefix(".")
                // ★ 与 yt-dlp 同口径：**域能命中 www.youtube.com** 的才算
                //   （yt-dlp 取的是 `get_cookies_for_url('https://www.youtube.com')`）。
                //   `.google.com` 域上的条目取不到 ⇒ 不计入登录态判定。
                if (bare != "youtube.com") return@forEach
                youtubeCount++
                val expiry = parts[4].toLongOrNull() ?: 0L
                // expiry = 0 表示会话 Cookie，随浏览器会话结束而失效
                if (expiry in 1..now) expired++
                names += parts[5]
            }
        }
    }

    val missing = buildList {
        if (AUTH_LOGIN_INFO !in names) add(AUTH_LOGIN_INFO)
        if (names.none { it in AUTH_SID_COOKIES }) {
            add("SAPISID / __Secure-1PAPISID / __Secure-3PAPISID")
        }
    }

    return CookieReport(
        imported = true,
        sizeBytes = file.length(),
        modifiedAt = file.lastModified(),
        authenticated = missing.isEmpty(),
        missingAuthCookies = missing,
        youtubeCookieCount = youtubeCount,
        expiredCount = expired,
    )
}

/**
 * 当前会话模式：**匿名** 还是 **登录态**。
 *
 * ⚠️ 这两种模式**到处都不一样**，别搞混：
 * - 能用的 yt-dlp 客户端不同（登录态只能吃 cookies 的客户端）；
 * - 解析出来的直链请求头不同（登录态的 `http_headers` 里含 Cookie）；
 * - **给用户的提示也不同** —— 登录态下还叫人家「导入 Cookies」就是让人白折腾。
 */
enum class SessionMode { ANONYMOUS, AUTHENTICATED }

/**
 * 判定当前是匿名还是登录态。
 *
 * 口径与 yt-dlp 的 `is_authenticated` 一致（判定规则见 [analyzeCookieFile]）：
 * 必须同时有 `LOGIN_INFO` 与 `SAPISID` 家族 Cookie。
 *
 * ★ **光有 cookies.txt 文件不算登录态** —— 那份文件若不是从已登录的浏览器导出的，
 *   yt-dlp 自己也按匿名处理（`is_authenticated == False`）。
 */
fun sessionMode(context: Context): SessionMode {
    val file = cookieCandidates(context).firstOrNull { it.isFile && it.length() > 0L }
        ?: return SessionMode.ANONYMOUS
    return if (analyzeCookieFile(file).authenticated) {
        SessionMode.AUTHENTICATED
    } else {
        SessionMode.ANONYMOUS
    }
}

/**
 * cookies.txt 的导入、校验与状态。
 *
 * 为什么需要它：YouTube 的「Sign in to confirm you're not a bot」必须靠登录态绕过，
 * 而 Android 上应用拿不到浏览器的 cookie，只能让用户自己导出一份 cookies.txt 再导入。
 *
 * 文件落在**应用专属外部目录**（`Android/data/<pkg>/files/cookies/cookies.txt`），
 * Android 11+ 分区存储下无需任何存储权限。
 */
class CookieStore(private val context: Context) {

    /** 导入目标：候选位置里的第一个（与解析引擎读取的路径一致）。 */
    val targetFile: File get() = cookieCandidates(context).first()

    /** 当前是否已导入。 */
    fun status(): CookieStatus? {
        val file = targetFile
        if (!file.isFile || file.length() <= 0L) return null
        return CookieStatus(sizeBytes = file.length(), modifiedAt = file.lastModified())
    }

    /**
     * 体检报告：除了「有没有导入」，还判断**登录态是否有效**。
     *
     * 这一项决定了「导入了 cookies 却还是被要求登录」这种问题能不能自查出来。
     */
    fun report(): CookieReport = analyzeCookieFile(targetFile)

    /**
     * 从用户选中的 Uri 导入 cookies.txt。
     *
     * 会做两层校验：
     * 1. 必须是 Netscape 格式（首行 `# HTTP Cookie File` 或 `# Netscape HTTP Cookie File`）；
     * 2. 必须含有 youtube.com 的条目 —— 否则几乎可以肯定是导错了文件。
     *
     * 换行符统一规范成 LF（Windows 导出的 CRLF 会让 yt-dlp 报 HTTP 400）。
     */
    suspend fun import(uri: Uri): Result<CookieStatus> = withContext(Dispatchers.IO) {
        try {
            val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
                input.readBytes()
            } ?: throw IOException(context.getString(R.string.cookies_error_unreadable))

            if (bytes.size > MAX_BYTES) {
                throw IOException(context.getString(R.string.cookies_error_too_large))
            }

            val normalized = normalizeNewlines(bytes.toString(Charsets.UTF_8))
            validate(normalized)?.let { throw IOException(it) }

            // ★★★ **规范化域** ★★★
            //   浏览器导出的 SID 家族（SAPISID / __Secure-1PAPISID / __Secure-3PAPISID）
            //   常常在 `.google.com` 域上，而 yt-dlp 判定登录态时**只取**
            //   `https://www.youtube.com` 的 cookie ⇒ 域对不上 ⇒ 登录态直接失效，
            //   表现为「明明导了 cookies，App 却还是说没登录 / 还是被要求登录」。
            //   ⇒ 统一改成 `.youtube.com` + TRUE，让引擎一定能取到。
            val scoped = normalizeCookieFile(normalized)

            val file = targetFile
            file.parentFile?.mkdirs()
            file.writeText(scoped, Charsets.UTF_8)

            Result.success(status() ?: CookieStatus(file.length(), file.lastModified()))
        } catch (error: Exception) {
            Result.failure(error)
        }
    }

    /** 删除已导入的 cookies.txt。 */
    fun clear(): Boolean {
        val file = targetFile
        return !file.exists() || file.delete()
    }

    private fun validate(text: String): String? {
        val header = text.lineSequence().firstOrNull { it.isNotBlank() }?.trim().orEmpty()
        if (!header.startsWith("# HTTP Cookie File") &&
            !header.startsWith("# Netscape HTTP Cookie File")
        ) {
            return context.getString(R.string.cookies_error_not_netscape)
        }
        if (!text.contains("youtube.com")) {
            return context.getString(R.string.cookies_error_no_youtube)
        }
        return null
    }

    private fun normalizeNewlines(text: String): String =
        text.replace("\r\n", "\n").replace("\r", "\n")

    private companion object {
        /** cookies.txt 正常只有几十 KB，给个宽松上限防止误选了大文件。 */
        const val MAX_BYTES = 8L * 1024L * 1024L
    }
}
