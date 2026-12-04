package com.ytdown.app.ui.components

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animate
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * 页面「卡片态 ↔ 全屏态」的存在度进度。
 *
 * - `0f` = **卡片态**：圆角 24dp + 阴影 16dp + 缩小到 90%（页面像一张浮起来的卡片）；
 * - `1f` = **全屏态**：直角 + 无阴影 + 铺满屏幕（卡片长成整屏）。
 *
 * ⚠️ 这个进度**必须**与 NavHost 的 `scaleIn` / `scaleOut` 共用同一条时间轴
 *   （见 `ui/navigation/YTDownApp.kt`）：两者不同步就会出现「先缩放、后长角」的错位感。
 */
@Stable
class PagePresence internal constructor() {
    /**
     * 当前进度。
     *
     * ⚠️ 初始值是 **1（全屏态）**，不是 0：
     *   进程被系统回收后恢复页面时 **不会**触发 enter 转场，
     *   若初始值是 0，页面会永远卡在「卡片态」（圆角 + 阴影去不掉）。
     *   真正需要卡片态时，由 [animateTo] 在**第一帧绘制之前**同步归位。
     */
    private val state = mutableFloatStateOf(1f)

    /** 本次动画的目标进度。 */
    private var target = 1f

    /** 动画是否正在进行。 */
    private var running = false

    /** 进场是否已经摆过一次「卡片态」。 */
    private var prepared = false

    private var job: Job? = null

    /** 当前进度：0 = 卡片态，1 = 全屏态。 */
    val value: Float get() = state.floatValue

    /**
     * 把进度推向目标值（0 = 卡片态，1 = 全屏态）。
     *
     * - **进场**（目标 1）：先**同步**摆成「卡片态」，再长成全屏；
     * - **退场**（目标 0）：直接缩回卡片态。
     *
     * ⚠️ 同一个目标值不会重启动画：重启会把剩余时长重新算一遍，
     *   圆角就追不上缩放了（转场 lambda 在一次转场里可能被调用多次）。
     *
     * ⚠️ 新的请求会**打断**上一段动画（页面被弹出的瞬间又立刻推进，
     *   旧动画必须让位，否则两段动画会同时写同一个值）。
     */
    fun animateTo(scope: CoroutineScope, target: Float, spec: FiniteAnimationSpec<Float>) {
        if (this.target == target && running) return
        this.target = target
        job?.cancel()
        if (!prepared && target > 0.5f) {
            prepared = true
            // 同步归位：必须在**第一帧绘制之前**完成，
            // 否则会先闪一帧「直角全屏」再塌成卡片。
            state.floatValue = 0f
        }
        running = true
        job = scope.launch {
            try {
                val from = state.floatValue
                if (from == target) return@launch
                animate(from, target, animationSpec = spec) { value, _ ->
                    state.floatValue = value
                }
            } finally {
                running = false
            }
        }
    }
}

/**
 * 新页浮现时的**初始缩放**。
 *
 * ⚠️ 与 NavHost 的 `scaleIn` 是**同一个值**：`cardSurface` 要靠它把
 *   层内的圆角 / 阴影补偿成「视觉上的 24dp / 16dp」，两边一旦不同步，
 *   圆角会在缩放之外再被缩一次 ⇒ 视觉半径对不上。
 */
const val CARD_ENTER_SCALE = 0.9f

/** 卡片态的圆角半径。 */
val CardCornerRadius: Dp = 24.dp

/** 卡片态的阴影高度。 */
val CardShadowElevation: Dp = 16.dp

/** 卡片棱边的发丝描边宽度。 */
private val CardRimWidth: Dp = 1.dp

/** 卡片棱边描边的透明度：深色底用亮边，浅色底用暗边。 */
private const val CARD_RIM_ALPHA_DARK = 0.18f
private const val CARD_RIM_ALPHA_LIGHT = 0.10f

/**
 * 给二级页面的**最外层容器**加上「卡片」质感。
 *
 * 三件事同时随进度 `p` 变化：
 *
 * 1. **圆角**：`RoundedCornerShape(24dp)` → `0dp`（铺满屏幕时是直角）；
 * 2. **阴影**：`16dp` → `0dp`（铺满时没有影子）；
 * 3. **棱边**：一条 1dp 发丝描边，`p = 1` 时完全透明（屏幕上不留任何边）。
 *
 * ⚠️ 为什么第 3 条不能省：页面底色与底层页**完全同色**，
 *   深色主题下纯黑阴影落在同色底上几乎看不见，卡片会「糊」在背景里；
 *   一条亮边（深色）/暗边（浅色）才能把卡片的轮廓钉出来 —— 这是玻璃质感的来源。
 *
 * ⚠️ 读值全部发生在**绘制阶段**（`graphicsLayer` 的 block / `drawWithContent` 的 block），
 *   逐帧只重绘、不重组。
 *
 * 用法：`Column(Modifier.fillMaxSize().cardSurface(presence).background(...))`
 * —— `cardSurface` 必须在 `background` **之前**，背景才会被圆角裁掉、影子才画在圆角外侧。
 */
@Composable
fun Modifier.cardSurface(presence: PagePresence): Modifier {
    // 深浅色不能看系统设置：本应用可以强制 LIGHT / DARK，
    // 只认真正生效的 `colorScheme.background` 才不会看错边。
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val rimColor = if (isDark) Color.White else Color.Black
    val rimAlpha = if (isDark) CARD_RIM_ALPHA_DARK else CARD_RIM_ALPHA_LIGHT

    return this
        .graphicsLayer {
            val p = presence.value
            // 外层 scaleIn / scaleOut 的等效缩放：圆角与阴影都写在**层内坐标**里，
            // 想拿到「视觉上的 24dp / 16dp」就得先除以这层缩放。
            val scale = CARD_ENTER_SCALE + (1f - CARD_ENTER_SCALE) * p
            val radius = CardCornerRadius * (1f - p) / scale
            shape = RoundedCornerShape(radius)
            clip = true
            shadowElevation = (CardShadowElevation * (1f - p) / scale).toPx()
        }
        .drawWithContent {
            val p = presence.value
            drawContent()
            if (p < 1f) {
                val scale = CARD_ENTER_SCALE + (1f - CARD_ENTER_SCALE) * p
                val radius = CardCornerRadius * (1f - p) / scale
                drawRoundRect(
                    color = rimColor.copy(alpha = rimAlpha * (1f - p)),
                    topLeft = Offset.Zero,
                    size = size,
                    cornerRadius = CornerRadius(radius.toPx()),
                    style = Stroke(width = CardRimWidth.toPx()),
                )
            }
        }
}
