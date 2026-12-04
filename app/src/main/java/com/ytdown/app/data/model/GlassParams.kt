package com.ytdown.app.data.model

import androidx.compose.runtime.Immutable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 液态玻璃材质参数。
 *
 * 这 5 个值就是「玻璃游乐场」调参面板的全部旋钮，直接驱动
 * `ui/components/GlassSurface.kt` 里的模糊 / 折射 / 色散链路。
 *
 * 默认值取自官方 AndroidLiquidGlass 的玻璃游乐场：
 * 圆角 27dp、模糊 10dp、折射高度 12dp、折射量 18dp、色散强度 1.0。
 */
@Immutable
data class GlassParams(
    /** 玻璃形状的圆角半径。 */
    val cornerRadius: Dp = 27.dp,
    /** 景深模糊半径。 */
    val blurRadius: Dp = 10.dp,
    /** 边缘折射生效的深度带宽度（越大，折射区域越宽）。 */
    val refractionHeight: Dp = 12.dp,
    /** 边缘把背景拉弯的位移量。 */
    val refractionAmount: Dp = 18.dp,
    /** 色散强度，0 = 无色散（官方 playground 的默认值）。 */
    val chromaticAberration: Float = 0f,
) {
    companion object {
        /** 默认参数（官方值）。 */
        val Default: GlassParams = GlassParams()
    }
}
