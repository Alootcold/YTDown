package com.ytdown.app.ui.components

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast

/**
 * **系统级 Toast**（Android 原生那个灰底黑字的小提示）。
 *
 * ★ 为什么不用 Material3 的 `Snackbar`：
 *   Snackbar 的默认配色是 `colorScheme.inverseSurface` —— 在**浅色主题**下
 *   就是一块几乎纯黑的底 + 白字，贴在浅色界面上非常突兀（用户反馈「太突兀」）。
 *   而系统 Toast 是 Android 自己的样式（跟随系统深浅色、带应用图标），
 *   看起来就是「系统的提示」，和 App 自己的 UI 不打架。
 *
 * ★ 为什么不用「自己画一个 Toast」：
 *   自绘就得自己处理深浅色、位置、遮挡 —— 反而更容易和系统行为不一致。
 *   直接用系统那一个，最省事也最不违和。
 *
 * @param long 提示较长时用 `LENGTH_LONG`（约 3.5 秒），否则约 2 秒。
 */
fun showSystemToast(
    context: Context,
    message: String,
    long: Boolean = false,
) {
    if (message.isBlank()) return
    val appContext = context.applicationContext
    val show = {
        runCatching {
            Toast.makeText(
                appContext,
                message,
                if (long) Toast.LENGTH_LONG else Toast.LENGTH_SHORT,
            ).show()
        }
    }
    // ★ Toast 必须在主线程弹：后台线程调用会被系统吞掉（什么都不显示）。
    if (Looper.myLooper() == Looper.getMainLooper()) {
        show()
    } else {
        Handler(Looper.getMainLooper()).post { show() }
    }
}
