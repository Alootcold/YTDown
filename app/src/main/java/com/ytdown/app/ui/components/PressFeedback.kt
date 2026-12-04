package com.ytdown.app.ui.components

import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.material3.MaterialTheme

/**
 * vivo 设置的按压反馈曲线。
 *
 * 取自 vivo 设置反编译 `VSelectorOpacity`：
 * `SELECTOR_OPACITY_ENTER_INTERPOLATOR` 与 `EXIT_INTERPOLATOR` 均为
 * `PathInterpolator(0.33f, 0.0f, 0.67f, 1.0f)`（即 Android 标准 easing）。
 */
val VivoPressEasing = CubicBezierEasing(0.33f, 0f, 0.67f, 1f)

/** 按下达到按下色的时长（vivo：`SELECTOR_OPACITY_ENTER_DURATION` = 60ms）。 */
private const val PRESS_IN_MILLIS = 60

/** 松开后淡出的时长（vivo：`SELECTOR_OPACITY_EXIT_DURATION` = 300ms）。 */
private const val PRESS_OUT_MILLIS = 300

/** 按下后的最短可见时长（vivo：`SELECTOR_OPACITY_HOLD_DURATION` = 100ms）。 */
private const val PRESS_MIN_HOLD_MILLIS = 100L

/** 列表项按下时的缩放目标值（0.96 = 轻微内缩 4%）。 */
private const val PRESSED_SCALE = 0.96f

/**
 * vivo 式按压反馈：**不走系统 Ripple**，而是画一层半透明「按下色」覆盖层。
 *
 * 完全对齐 vivo 设置的 `VListItemSelectorDrawable` / `VSelectorOpacity`：
 * - **按下**：60ms 迅速达到按下色（曲线 `PathInterpolator(0.33, 0, 0.67, 1)`）；
 * - **松开**：先保证「按下后至少可见 100ms」（vivo 的 `computeFadeOutDelay()`，
 *   防止快速点击时高亮一闪而过），再 300ms 淡出。
 *
 * 按下色取 `onSurface` 的 8% —— 浅色模式约等于 vivo 的 `#14000000`（8% 黑），
 * 深色模式则自动变成 8% 白（深色下用黑会完全看不见）。
 */
@Composable
fun Modifier.vivoPressHighlight(
    interactionSource: MutableInteractionSource,
    pressColor: Color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f),
): Modifier {
    val overlay = remember { Animatable(0f) }
    val pressedAt = remember { mutableLongStateOf(0L) }

    LaunchedEffect(interactionSource) {
        interactionSource.interactions.collect { interaction ->
            when (interaction) {
                is PressInteraction.Press -> {
                    pressedAt.longValue = SystemClock.uptimeMillis()
                    overlay.animateTo(
                        targetValue = 1f,
                        animationSpec = tween(PRESS_IN_MILLIS, easing = VivoPressEasing),
                    )
                }

                is PressInteraction.Release, is PressInteraction.Cancel -> {
                    // 最短可见保持：按下后不足 100ms 就松开时，延迟到满 100ms 再开始淡出。
                    val elapsed = SystemClock.uptimeMillis() - pressedAt.longValue
                    val hold = (PRESS_MIN_HOLD_MILLIS - elapsed).coerceAtLeast(0L)
                    overlay.animateTo(
                        targetValue = 0f,
                        animationSpec = tween(
                            durationMillis = PRESS_OUT_MILLIS,
                            delayMillis = hold.toInt(),
                            easing = VivoPressEasing,
                        ),
                    )
                }
            }
        }
    }

    return this.drawBehind {
        val value = overlay.value
        if (value > 0f) {
            drawRect(pressColor.copy(alpha = pressColor.alpha * value))
        }
    }
}

/**
 * 带 vivo 按压反馈的可点击区域（**取代默认 Ripple**）。
 *
 * 用法与 [Modifier.clickable] 一致：`.vivoClickable(onClick = …)`，
 * 或尾随 lambda `.vivoClickable { … }`。
 *
 * ⚠️ 参数顺序**刻意**与 Compose 官方 `Modifier.clickable` 一致 —— `onClick` 放在**最后**，
 * 这样尾随 lambda 才会绑定到 `onClick` 而不是别的参数（否则 `.vivoClickable { … }`
 * 会把 lambda 当成 `pressColor` 传，编译期直接报类型不匹配）。
 */
@Composable
fun Modifier.vivoClickable(
    enabled: Boolean = true,
    onClickLabel: String? = null,
    role: Role? = null,
    pressColor: Color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f),
    onClick: () -> Unit,
): Modifier {
    val interactionSource = remember { MutableInteractionSource() }
    return this
        .vivoPressHighlight(interactionSource, pressColor)
        .clickable(
            interactionSource = interactionSource,
            indication = null,
            enabled = enabled,
            onClickLabel = onClickLabel,
            role = role,
            onClick = onClick,
        )
}

/**
 * 列表项点击：**微缩反馈** —— 按下缩到 [PRESSED_SCALE]、松手弹回。
 *
 * **不要水波纹**（`indication = null`），用缩放本身代替按压反馈，
 * 整块内容绕中心缩放，配合页面的卡片化转场手感很统一。
 *
 * 曲线：
 * - 按下：`tween(60ms)` —— 瞬间缩到位，不能有拖沓；
 * - 松手：`spring(dampingRatio = 0.75f)` —— 弹回，带一点点过冲，很「解压」。
 *
 * ⚠ 两个 spec 必须 `remember` 住：`animateFloatAsState` 的 `LaunchedEffect` 以
 *   `animationSpec` 为 key，每次重组都新建一个 spec 会让动画**反复重启**。
 * ⚠ 缩放值在 **graphicsLayer 的 block 里**读（绘制阶段），
 *   不在组合阶段读 ⇒ 动画逐帧推进**不会**触发重组。
 */
@Composable
fun Modifier.listItemClickable(
    enabled: Boolean = true,
    onClickLabel: String? = null,
    role: Role? = null,
    onClick: () -> Unit,
): Modifier {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val pressDownSpec = remember { tween<Float>(PRESS_IN_MILLIS, easing = VivoPressEasing) }
    val releaseSpec = remember {
        spring<Float>(dampingRatio = 0.75f, stiffness = Spring.StiffnessMedium)
    }
    val scale by animateFloatAsState(
        targetValue = if (isPressed) PRESSED_SCALE else 1f,
        animationSpec = if (isPressed) pressDownSpec else releaseSpec,
        label = "clickScale",
    )

    return this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .clickable(
            interactionSource = interactionSource,
            indication = null,
            enabled = enabled,
            onClickLabel = onClickLabel,
            role = role,
            onClick = onClick,
        )
}
