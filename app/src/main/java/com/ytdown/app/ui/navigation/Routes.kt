package com.ytdown.app.ui.navigation

/**
 * 全部导航目的地。
 *
 * 注意：底部 Tab 只有 [HOME] / [DOWNLOADS] / [HISTORY] 三项，
 * 设置与关于是普通页面，由右上角菜单进入。
 */
object Routes {
    const val HOME = "home"
    const val DOWNLOADS = "downloads"
    const val HISTORY = "history"
    const val SETTINGS = "settings"
    const val ABOUT = "about"
    const val GLASS_PLAYGROUND = "glass_playground"
    const val FORMAT_CONVERTER = "format_converter"

    const val ARG_VIDEO_ID = "videoId"
    const val DETAIL = "detail/{$ARG_VIDEO_ID}"

    fun detail(videoId: String): String = "detail/$videoId"
}
