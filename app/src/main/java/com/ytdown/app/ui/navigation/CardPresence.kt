package com.ytdown.app.ui.navigation

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.navigation.NavBackStackEntry
import com.ytdown.app.ui.components.PagePresence
import kotlinx.coroutines.CoroutineScope

/**
 * 需要「卡片浮现」质感的**二级页面**。
 *
 * 首页 / 下载 / 历史是常驻底座（底部 Dock 的三块内容），它们永远是全屏直角，
 * 不参与卡片化；设置、关于、玻璃调参台、视频详情才是「从别处浮起来」的页面。
 */
internal val CardRoutes: Set<String> = setOf(
    Routes.DETAIL,
    Routes.SETTINGS,
    Routes.ABOUT,
    Routes.GLASS_PLAYGROUND,
)

/** 这个 entry 对应的页面是否参与「卡片浮现」。 */
internal fun NavBackStackEntry.isCardPage(): Boolean = destination.route in CardRoutes

/**
 * 每个 [NavBackStackEntry] 的「卡片 ↔ 全屏」进度表。
 *
 * ⚠️ 必须按 **entry 身份**存，不能按路由存：
 *   同一个路由（详情页）可以同时存在多个实例（不同视频），
 *   共用一个进度会让两个页面的圆角互相牵制。
 */
internal class PagePresenceRegistry {
    private val holders = mutableMapOf<NavBackStackEntry, PagePresence>()

    /** 取出（必要时创建）该 entry 的进度。 */
    fun of(entry: NavBackStackEntry): PagePresence =
        holders.getOrPut(entry) { PagePresence() }

    /** 页面离开组合后释放：否则回退栈里的历史页面会被这张表一直持有。 */
    fun release(entry: NavBackStackEntry) {
        holders.remove(entry)
    }

    /**
     * 把某个页面的存在度推向目标值（0 = 卡片态，1 = 全屏态）。
     *
     * 非卡片页面直接跳过 —— 底座页没有圆角，也就不需要进度。
     */
    fun animate(
        entry: NavBackStackEntry,
        scope: CoroutineScope,
        target: Float,
        spec: FiniteAnimationSpec<Float>,
    ) {
        if (!entry.isCardPage()) return
        of(entry).animateTo(scope, target, spec)
    }
}
