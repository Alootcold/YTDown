package com.ytdown.app.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Home
import androidx.compose.ui.graphics.vector.ImageVector
import com.ytdown.app.R
import com.ytdown.app.ui.navigation.Routes

/**
 * 底部底栏的三个目的地。
 *
 * 这里只放「内容」（路由 / 文案 / 图标），
 * 玻璃材质与手势逻辑全部在官方移植的 [LiquidBottomTabs] 里，未做任何改动。
 */
enum class DockDestination(
    val route: String,
    val labelRes: Int,
    val icon: ImageVector,
) {
    HOME(Routes.HOME, R.string.nav_home, Icons.Outlined.Home),
    DOWNLOADS(Routes.DOWNLOADS, R.string.nav_downloads, Icons.Outlined.Download),
    HISTORY(Routes.HISTORY, R.string.nav_history, Icons.Outlined.History),
}
