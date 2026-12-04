package com.ytdown.app.data.local

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.InetSocketAddress
import java.net.Proxy
import java.util.concurrent.TimeUnit

/**
 * **出口 IP 体检**：这条流量到底是**从哪个 IP 出去的**。
 *
 * ★★ 为什么这个诊断价值极高 ★★
 *   YouTube 的「Sign in to confirm you're not a bot」是按 **出口 IP 的信誉**判的：
 *   机房段（Cloud / VPS / 机场中转）几乎**必被拦**，住宅 IP 基本都能过。
 *   而用户在 App 里只看得到「解析失败」，根本不知道自己是挂在机房 IP 上。
 *   ⇒ 把出口 IP、归属地、运营商摊开给他看，他自己就知道该换节点还是该登录。
 *
 * ★ 走的是**和引擎一样的代理** ★
 *   查询请求显式带上 [readSystemProxy] 拿到的代理 ⇒ 查出来的就是 yt-dlp 用的那个出口，
 *   不会出现"查到的是直连 IP、实际用的是代理 IP"这种误导。
 *
 * ⚠ 隐私：只在用户**主动点击检测**时才会发这个请求，
 *   查的是公开的 IP 归属服务（ipinfo / ipapi），不会带上任何账号信息。
 */
data class EgressInfo(
    /** 出口 IP。 */
    val ip: String,
    /** 城市。 */
    val city: String,
    /** 州 / 省。 */
    val region: String,
    /** 国家 / 地区代码。 */
    val country: String,
    /** 运营商 / 机房名。 */
    val org: String,
    /**
     * 该 IP 是否被归属服务标记为 **hosting / 数据中心**。
     *
     * ★ 为什么这个字段比「关键词匹配」更可靠 ★
     *   ip-api / ipwho.is 这类服务会**直接给出** `hosting` 布尔值——
     *   它是按 IP 段的 WHOIS 归属判定的（AWS、GCP、Linode 等整段都会命中），
     *   比我们用关键词去猜运营商名字准得多。
     *   ⇒ 有这个字段就用它；没有才退回关键词匹配。
     */
    val hosting: Boolean? = null,
) {
    /** 拼成一行给人看的描述。 */
    val summary: String
        get() = listOf(city, region, country).filter { it.isNotBlank() && it != "null" }
            .distinct()
            .joinToString(" · ")
            .ifEmpty { "未知地区" }

    /**
     * 是不是**机房 / 数据中心** IP。
     *
     * 判据优先级：
     * 1. 归属服务直接给的 `hosting` 标记（最准）；
     * 2. 退回运营商名关键词匹配 —— 覆盖了绝大多数机场 / VPS 的落地点。
     *
     * 这是给用户的**直观提示**：机房段被风控是常态，不是 App 的 bug。
     */
    val looksLikeDatacenter: Boolean
        get() {
            if (hosting != null) return hosting
            val haystack = org.lowercase()
            val keywords = listOf(
                "amazon", "aws", "google", "gcp", "microsoft", "azure",
                "hetzner", "ovh", "digitalocean", "linode", "akamai",
                "vultr", "contabo", "cloudflare", "oracle", "alibaba",
                "tencent", "huawei", "ucloud", "leaseweb", "scaleway",
                "cogent", "gcore", "m247", "datacamp", "choopa", "quadranet",
                "hostkey", "vultr", "bandwagon", "dmit", "racknerd",
            )
            return keywords.any { haystack.contains(it) }
        }
}

/**
 * 出口 IP 探测器（带内存缓存）。
 *
 * 缓存的意义：解析失败提示里要**顺带报出出口 IP**，
 * 但那时不能再发网络请求（会拖慢失败响应）⇒ 平时后台探一次，失败时直接读缓存。
 */
object EgressProbe {

    private const val TAG = "YTDown.Egress"

    @Volatile
    private var cached: EgressInfo? = null

    /** 上次探测的时间戳（用于 TTL）。 */
    @Volatile
    private var lastProbeAt: Long = 0L

    /** 缓存有效期：30 分钟内不重复探测（换节点后要手动点"重新检测"）。 */
    private const val TTL_MILLIS = 30L * 60L * 1000L

    /** 最近一次探到的出口信息（没有则 null）。 */
    fun cached(): EgressInfo? = cached

    /**
     * 探测出口 IP。
     *
     * @param force true = 忽略缓存，重新探（用户手动点"重新检测"时用）。
     */
    suspend fun refresh(context: Context, force: Boolean = false): EgressInfo? {
        if (!force) {
            cached?.let {
                if (System.currentTimeMillis() - lastProbeAt < TTL_MILLIS) return it
            }
        }
        val info = withContext(Dispatchers.IO) { query(context) }
        if (info != null) {
            cached = info
            lastProbeAt = System.currentTimeMillis()
            Log.i(TAG, "出口 IP：${info.ip}（${info.summary}，${info.org}）")
        }
        return info
    }

    /** 依次试几个公开的 IP 归属服务，第一个成功的就用它。 */
    private fun query(context: Context): EgressInfo? {
        val proxy = readSystemProxy(context)
        // ⚠ ipinfo.io 免费额度限流很紧（实测同一出口连着查两次就 429），
        //   ⇒ 把 ip-api 放前面（它不限流、还直接给 `hosting` 字段），
        //   ipinfo / ipwho.is 退居兜底。
        val endpoints = listOf(
            "http://ip-api.com/json/?fields=query,country,regionName,city,isp,org,hosting,proxy",
            "https://ipwho.is/",
            "https://ipinfo.io/json",
            "https://ipapi.co/json/",
        )
        endpoints.forEach { endpoint ->
            val text = runCatching { fetch(endpoint, proxy) }.getOrNull() ?: return@forEach
            val parsed = runCatching { parse(text) }.getOrNull()
            if (parsed != null) return parsed
        }
        return null
    }

    /**
     * 用 OkHttp 取一次 JSON。
     *
     * ★ 为什么不用 `HttpURLConnection.setProxy()` ★
     *   那个 setter 是 **Java 8 才加的**，Android 的 libcore 长期没实现
     *   （SDK 里根本没有这个符号，编译直接报 unresolved reference）。
     *   而且 Android 13+ 真调它也会抛 `UnsupportedOperationException`。
     *   ⇒ 用项目本来就有的 OkHttp，显式挂 `Proxy`，行为可预期。
     */
    private fun fetch(endpoint: String, proxy: String?): String {
        val builder = OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .callTimeout(8, TimeUnit.SECONDS)
        // ★ 显式挂代理：查出来的必须就是引擎用的那个出口。
        proxy?.let { raw ->
            runCatching {
                val parsed = java.net.URL(raw)
                val port = parsed.port.takeIf { it > 0 } ?: 80
                builder.proxy(
                    Proxy(Proxy.Type.HTTP, InetSocketAddress(parsed.host, port)),
                )
            }
        }
        val request = Request.Builder()
            .url(endpoint)
            .header("Accept", "application/json")
            .get()
            .build()
        return builder.build().newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("HTTP ${response.code}")
            response.body?.string() ?: error("空响应")
        }
    }

    /**
     * 解析几个服务的 JSON。
     *
     * 字段名各家不一致，这里逐个兼容：
     *
     * | 服务      | IP | 地区 | 运营商 | 机房标记 |
     * |-----------|---|------|--------|----------|
     * | ip-api    | `query` | `regionName` | `isp` | `hosting` |
     * | ipinfo    | `ip` | `region` | `org` | 无 |
     * | ipapi.co  | `ip` | `region` | `org` | 无 |
     * | ipwho.is  | `ip`（在 `data` 里） | `region` | `connection.org` | 无 |
     */
    private fun parse(text: String): EgressInfo? {
        val root = JSONObject(text)
        // ipwho.is 的响应多包了一层 `data`；其余服务是平铺的。
        val obj = if (root.has("ip")) {
            root
        } else if (root.has("query")) {
            root
        } else {
            JSONObject(root.optString("data", "{}"))
        }
        val ip = obj.optString("ip").trim().ifEmpty { obj.optString("query").trim() }
        if (ip.isEmpty()) return null
        val city = obj.optString("city").trim()
        val region = obj.optString("region").trim()
            .ifEmpty { obj.optString("regionName").trim() }
        // ⚠ ipinfo 对 IPv6 的响应里 `country` 可能是空的，值放在 `country_name`。
        val country = obj.optString("country").trim().ifEmpty {
            obj.optString("country_name").trim()
        }
        val org = obj.optString("org").trim().ifEmpty {
            obj.optString("isp").trim().ifEmpty {
                // ipwho.is 把运营商放在 connection 对象里。
                obj.optJSONObject("connection")?.optString("org")?.trim().orEmpty()
            }
        }
        // `hosting` 只有 ip-api 给得出；没有就是 null（退回关键词匹配）。
        val hosting = if (obj.has("hosting")) obj.optBoolean("hosting") else null
        return EgressInfo(
            ip = ip,
            city = city,
            region = region,
            country = country,
            org = org,
            hosting = hosting,
        )
    }
}
