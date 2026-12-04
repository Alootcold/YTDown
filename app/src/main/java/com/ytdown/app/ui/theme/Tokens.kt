package com.ytdown.app.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 间距令牌：**只允许 4 / 8 / 12 / 16 / 24** 五档。
 */
object Spacing {
    val xs: Dp = 4.dp
    val sm: Dp = 8.dp
    val md: Dp = 12.dp
    val lg: Dp = 16.dp
    val xl: Dp = 24.dp
}

/**
 * 圆角令牌：**只允许 6 / 10 / 16** 三档。
 */
object Radius {
    val sm: Dp = 6.dp
    val md: Dp = 10.dp
    val lg: Dp = 16.dp
}

/**
 * 动效令牌：统一缓动曲线，禁止 bounce / elastic。
 */
object Motion {
    /** 标准曲线：快出慢入，克制、不弹跳。 */
    val easing: CubicBezierEasing = CubicBezierEasing(0.2f, 0f, 0f, 1f)

    const val FAST: Int = 120
    const val NORMAL: Int = 200
    const val SLOW: Int = 320
}
