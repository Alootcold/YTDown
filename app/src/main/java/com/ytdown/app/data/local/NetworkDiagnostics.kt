package com.ytdown.app.data.local

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.ProxyInfo
import android.provider.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL

/**
 * 网络体检：回答「我的流量到底有没有走代理」。
 *
 * 这条判断对 YouTube 下载器是生死攸关的：
 *
 * - Android 的系统解析器（netd）会按**活动网络**选择 DNS；
 * - 如果活动的不是 VPN 网络，DNS 就走运营商的服务器 → 国内 DNS 污染
 *   → `www.youtube.com` 被解析到 Facebook/Twitter 的 IP 段 → TLS 握手必然失败；
 * - 表现就是 yt-dlp 报 `Unable to download API page: handshake operation timed out`。
 *
 * 典型踩坑：VPN 应用的「访问控制 / 应用排除」把本 App 排除了，
 * 于是同一台手机上浏览器能上 YouTube，App 却不能。
 */
data class NetworkStatus(
    /** 活动网络是不是 VPN。 */
    val isVpn: Boolean,
    /** 活动网络的传输类型（VPN / CELLULAR / WIFI …）。 */
    val transport: String,
    /** 活动网络使用的 DNS 服务器。 */
    val dnsServers: List<String>,
    /** 本机解析 www.youtube.com 得到的地址（仅用于佐证）。 */
    val resolvedYoutubeIps: List<String>,
) {
    /** 解析结果是否落在 VPN 的 fake-ip 段（说明 DNS 已由代理接管）。 */
    val usesFakeIp: Boolean get() = resolvedYoutubeIps.any { it.isFakeIp() }

    /**
     * 结论：流量是否被代理接管。
     *
     * 判据是**活动网络是不是 VPN**，而不是 DNS 的返回值 ——
     * 后者在被排除时恰恰会给出被污染的答案。
     */
    val proxied: Boolean get() = isVpn
}

/** Clash / sing-box 等 fake-ip 池的常见网段。 */
private fun String.isFakeIp(): Boolean {
    val parts = split(".").mapNotNull { it.toIntOrNull() }
    if (parts.size != 4) return false
    return when {
        parts[0] == 28 -> true                       // 部分客户端用 28.0.0.0/8
        parts[0] == 198 && parts[1] in 18..19 -> true // 标准的 198.18.0.0/16
        else -> false
    }
}

/** 取当前网络状态。 */
suspend fun readNetworkStatus(context: Context): NetworkStatus =
    withContext(Dispatchers.IO) {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val network = cm?.activeNetwork
        val caps = network?.let { cm.getNetworkCapabilities(it) }
        val link = network?.let { cm.getLinkProperties(it) }

        val transport = when {
            caps == null -> "未知"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "蜂窝"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            else -> "其它"
        }

        val dns = link?.dnsServers?.mapNotNull { it.hostAddress }.orEmpty()

        // 解析一次 youtube：只是 DNS 查询，不产生 HTTP 流量。
        val ips = runCatching {
            InetAddress.getAllByName("www.youtube.com")
                .filterIsInstance<Inet4Address>()
                .map { it.hostAddress.orEmpty() }
        }.getOrDefault(emptyList())

        NetworkStatus(
            isVpn = caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true,
            transport = transport,
            dnsServers = dns,
            resolvedYoutubeIps = ips,
        )
    }

/**
 * 「直连这条路」到底通不通 —— 一次 DNS + 一次 TCP 握手（2.5s 超时）。
 *
 * ★ 为什么要探：
 *   解析被风控时会自动换一条**直连**路径重试（出口 IP 换了，可能就不再被拦）。
 *   但国内直连多半根本连不上 YouTube ⇒ 那次重试只会白等一轮超时。
 *   ⇒ 先探一下：直连不通就**不试**，把时间留给真正有用的那一次。
 *
 * ⚠ 这是**直连**（不走 --proxy）的连通性；Clash 挂 TUN 时它其实也走隧道，
 *   所以 TUN 场景下由调用方直接跳过（出口 IP 根本没变）。
 */
fun canReachYoutubeDirectly(context: Context, timeoutMillis: Int = 2500): Boolean = runCatching {
    val address = InetAddress.getAllByName("www.youtube.com")
        .firstOrNull { it is Inet4Address }
        ?: return false
    Socket().use { socket ->
        socket.connect(InetSocketAddress(address, 443), timeoutMillis)
        true
    }
}.getOrDefault(false)

/**
 * 当前活动网络是不是 **VPN（TUN 模式）**。
 *
 * ★ 为什么要单独判断：
 *   Clash / FlClash 挂在 TUN 模式时，**不喂代理**的那条路其实也走隧道
 *   ⇒ 出口 IP 完全一样 ⇒ 「再直连试一次」纯属白跑（还白等一轮超时）。
 *   ⇒ 自动模式下碰到 TUN 就不重复试直连；用户手动点「直连重试」时仍然照试。
 *
 * 只读能力（不做 DNS 查询），几微秒。
 */
fun isVpnActive(context: Context): Boolean = runCatching {
    val cm = context.getSystemService(ConnectivityManager::class.java)
    val network = cm?.activeNetwork ?: return false
    val caps = cm.getNetworkCapabilities(network) ?: return false
    caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
}.getOrDefault(false)

/**
 * 读取**当前活动网络**上的 HTTP / SOCKS 代理。
 *
 * ★ 为什么不能只读 `Settings.Global.http_proxy`：
 *   FlClash / Clash for Android 在「TUN + 按应用代理」模式下，代理地址是挂在
 *   **活动网络的 LinkProperties** 上的
 *   （实测 `dumpsys connectivity`：VPN 网络带 `HttpProxy: [127.0.0.1] 7890`），
 *   而全局设置仍然是 null ⇒ 只读全局会**漏掉它**。
 *
 *   Android 上所有应用**共享同一个 loopback** ⇒ `127.0.0.1:7890` 对 App 同样可达
 *   （实测从 adb shell 直连该端口访问 YouTube：HTTP 200）。
 *
 * @return 形如 `http://127.0.0.1:7890`；没有可用代理时返回 null。
 */
fun readSystemProxy(context: Context): String? {
    // ① 活动网络上的代理（VPN 携带的 / 按应用代理）
    runCatching {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val network = cm?.activeNetwork
        val link = network?.let { cm.getLinkProperties(it) }
        // ⚠ LinkProperties.getSocksProxy() 在公开 SDK 里是 @hide ⇒ 只取 HTTP 代理。
        //   FlClash / Clash 挂上来的也正是 HTTP 代理（实测 127.0.0.1:7890）。
        link?.httpProxy?.let { info -> proxyUrl(info, "http") }?.let { return it }
    }
    // ② 全局系统代理
    val raw = runCatching {
        Settings.Global.getString(context.contentResolver, Settings.Global.HTTP_PROXY)
    }.getOrNull()?.trim().orEmpty()
    if (raw.isEmpty() || raw == ":0") return null
    return if (raw.contains("://")) raw else "http://$raw"
}

/** 从 [ProxyInfo] 拼出 `scheme://host:port`；PAC 代理会抛异常 ⇒ 返回 null。 */
private fun proxyUrl(info: ProxyInfo, scheme: String): String? = runCatching {
    val host = info.host ?: return null
    if (host.isBlank() || info.port <= 0) return null
    "$scheme://$host:${info.port}"
}.getOrNull()

/**
 * 探测代理端口**是不是真的在监听**。
 *
 * ★ 为什么必须探一下：
 *   Clash 可能「TUN 活着但 HTTP 端口没开」（或反之）。
 *   端口不通还给引擎喂 `--proxy` ⇒ 反而把本来能通的默认路径搞挂
 *   （实测症状就是 `Errno 111 Connection refused`）。
 *
 * @param timeoutMillis 连接超时；几百毫秒足够判断本机端口有没有人监听。
 */
fun isProxyReachable(proxyUrl: String, timeoutMillis: Int = 400): Boolean = runCatching {
    val url = URL(proxyUrl)
    val port = url.port.takeIf { it > 0 } ?: return false
    Socket().use { socket ->
        socket.connect(InetSocketAddress(url.host, port), timeoutMillis)
        true
    }
}.getOrDefault(false)
