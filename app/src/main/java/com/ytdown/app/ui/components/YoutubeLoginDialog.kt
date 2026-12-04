package com.ytdown.app.ui.components

import android.annotation.SuppressLint
import android.os.Build
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ytdown.app.R
import com.ytdown.app.data.local.AuthCookieBridge
import com.ytdown.app.ui.theme.Radius
import com.ytdown.app.ui.theme.Spacing
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/**
 * 「在 App 里登录 YouTube」弹窗。
 *
 * ★ 解决什么问题 ★
 *   解析被「Sign in to confirm you're not a bot」拦下时，唯一的根治办法是**带上登录态**。
 *   而 Android 应用读不到浏览器的 cookie ⇒ 传统做法要用户去浏览器装扩展、导出文件、
 *   再用文件选择器导进来 —— 门槛高、失败率高。
 *   这里用**内嵌 WebView** 直接登录，登录成功后把 cookie 导出成 yt-dlp 认得的
 *   cookies.txt（见 [AuthCookieBridge]）⇒ 用户只要输一次账号密码。
 *
 * ★ 为什么用 WebView 而不是系统浏览器 ★
 *   - WebView 与解析引擎**共用同一个系统代理** ⇒ 出口 IP 一致。
 *     （用系统浏览器登录、App 走代理，IP 不一致时 cookies 会被判成异常会话。）
 *   - 登录完的 cookie 能**直接**被应用读到，不用再导文件。
 *
 * ★ 两个必须处理的坑 ★
 *   1. **User-Agent**：WebView 默认 UA 里带 `wv` 标记，Google 会直接拒绝
 *      （"This browser or app may not be secure"）⇒ 必须换成**不带 wv 的 Chrome UA**。
 *      对少数机型还不管用的，留了「切换桌面版页面」这个逃生口。
 *   2. **HttpOnly**：登录态 cookie 全是 HttpOnly 的，JS 读不到 ⇒ 必须用
 *      `CookieManager.getCookie()`（native API，能拿到 HttpOnly）。
 */
@androidx.compose.runtime.Composable
fun YoutubeLoginDialog(
    onLoggedIn: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var statusText by remember { mutableStateOf(context.getString(R.string.login_waiting)) }
    var currentUrl by remember { mutableStateOf("") }
    var useDesktopSite by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf(false) }
    var webView by remember { mutableStateOf<WebView?>(null) }

    // ── 轮询：登录一完成就把 cookie 落盘 ──
    //   频率 1.2 秒一次；命中即刻落盘并回调，不让用户再点一次"完成"。
    LaunchedEffect(Unit) {
        while (isActive && !saved) {
            delay(1200)
            if (AuthCookieBridge.hasLoginCookie()) {
                val result = AuthCookieBridge.exportToFile(context)
                if (result.isSuccess) {
                    saved = true
                    statusText = context.getString(R.string.login_saved)
                    onLoggedIn()
                    break
                } else {
                    statusText = result.exceptionOrNull()?.message
                        ?: context.getString(R.string.login_failed)
                }
                continue
            }
            // ★ 三态提示：让用户知道到底卡在哪一步 ——
            //   「一个 cookie 都没拿到」= 网页还没跑起来；
            //   「拿到 N 条但没有登录态」= 登录页开了、还没登进去；
            //   「登录态齐了」= 正在保存。
            val count = AuthCookieBridge.youtubeCookieCount()
            statusText = if (count > 0) {
                context.getString(R.string.login_partial, count)
            } else {
                context.getString(R.string.login_waiting)
            }
        }
    }

    // ── WebView 实例：remember 住，避免每次重组都重建（重建会丢失登录进度）──
    @SuppressLint("SetJavaScriptEnabled")
    val view = remember {
        WebView(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.loadWithOverviewMode = true
            settings.useWideViewPort = true
            settings.userAgentString = mobileUserAgent()
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String) {
                    currentUrl = url
                }
            }
            loadUrl(LOGIN_URL)
        }
    }
    webView = view

    DisposableEffect(Unit) {
        onDispose {
            view.stopLoading()
            view.destroy()
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(Spacing.md),
            shape = RoundedCornerShape(Radius.lg),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
        ) {
            Column(modifier = Modifier.padding(Spacing.md)) {
                Text(
                    text = stringResource(R.string.login_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = stringResource(R.string.login_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = Spacing.xs, bottom = Spacing.sm),
                )

                AndroidView(
                    factory = { view },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(380.dp),
                )

                Text(
                    text = statusText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = Spacing.sm),
                )
                if (currentUrl.isNotEmpty()) {
                    Text(
                        text = currentUrl,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        // ⚠ 登录链接带着一长串 continue 参数，不限行会占掉三四行，
                        //   把下面的按钮挤到屏幕外 ⇒ 压成一行 + 省略号。
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = Spacing.xs),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = {
                            // 手动核对：回到 YouTube 首页刷新一次 cookie，再立刻试一次。
                            view.loadUrl("https://m.youtube.com/")
                            statusText = context.getString(R.string.login_waiting)
                        },
                    ) {
                        Text(
                            text = stringResource(R.string.login_check_now),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                    TextButton(
                        onClick = {
                            useDesktopSite = !useDesktopSite
                            view.settings.userAgentString =
                                if (useDesktopSite) desktopUserAgent() else mobileUserAgent()
                            view.loadUrl(LOGIN_URL)
                        },
                    ) {
                        Text(
                            text = stringResource(
                                if (useDesktopSite) R.string.login_use_mobile else R.string.login_use_desktop,
                            ),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                    TextButton(onClick = onDismiss) {
                        Text(
                            text = stringResource(R.string.action_close),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
            }
        }
    }
}

/** 登录入口：走移动版 YouTube 的登录页（会自动跳到 accounts.google.com）。 */
private const val LOGIN_URL = "https://m.youtube.com/signin"

/**
 * 移动版 Chrome 的 UA —— **必须去掉 `wv` 标记**。
 *
 * WebView 默认 UA 形如 `... ; wv) ... Version/4.0`，
 * Google 一看就知道是 WebView，直接拒绝登录。
 */
private fun mobileUserAgent(): String {
    val release = Build.VERSION.RELEASE?.takeIf { it.isNotBlank() } ?: "13"
    val model = Build.MODEL?.takeIf { it.isNotBlank() } ?: "Android"
    return "Mozilla/5.0 (Linux; Android $release; $model) " +
        "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
}

/** 桌面版 Chrome 的 UA —— 少数机型上 Google 只认这个。 */
private fun desktopUserAgent(): String =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
