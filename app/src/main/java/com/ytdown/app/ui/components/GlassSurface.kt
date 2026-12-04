package com.ytdown.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.BackdropEffectScope
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.ytdown.app.data.model.GlassParams

/**
 * 液态玻璃的渲染链：**通透提纯 → 模糊 → 折射**。
 *
 * 与官方 `LiquidBottomTabs` 的效果链**完全一致**（`vibrancy` → `blur` → `lens`），
 * 保证调参面板的预览卡与底栏的观感一致。
 *
 * @param lensScale 折射强度倍率（官方用它做「按压时折射逐渐增强」）。
 */
internal fun BackdropEffectScope.applyGlassEffects(
    params: GlassParams,
    lensScale: Float = 1f,
) {
    vibrancy()
    blur(radius = params.blurRadius.toPx())
    lens(
        refractionHeight = params.refractionHeight.toPx() * lensScale,
        refractionAmount = params.refractionAmount.toPx() * lensScale,
        // 官方 playground 的色散滑杆也是布尔用法：> 0 即开启
        chromaticAberration = params.chromaticAberration > 0f,
    )
}

/**
 * 液态玻璃材质层。
 *
 * 渲染层级（自下而上）：
 * 1. **真实背景模糊**：`blur(radius)` 景深模糊，把底下的列表内容糊成柔和色块；
 * 2. **折射 + 色散**：官方 AGSL 着色器，按圆角矩形的 SDF 梯度位移采样坐标，
 *    边缘把背景「拉弯」，并按 7 个通道分级偏移产生彩虹边；
 * 3. **通透提纯**：`vibrancy()`（饱和度 ×1.5），把模糊洗淡的颜色重新提亮；
 * 4. **半透明亚克力底**：`baseColor`（白 / 黑 @ 40%），让被模糊的底色透上来形成光晕；
 * 5. **渐变棱边描边**：1dp 线性渐变（白 80% → 透明 → 白 20%），模拟边缘光线折射。
 *
 * 库内置的高光（`highlight`）与阴影（`shadow`）在这里**显式关掉**：
 * 棱边由渐变描边负责，阴影由外层容器负责，避免边缘与投影叠成两套。
 */
@Composable
fun GlassSurface(
    backdrop: Backdrop,
    params: GlassParams,
    shape: Shape,
    baseColor: Color,
    borderBrush: Brush,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit = {},
) {
    Box(
        modifier = modifier
            // 焊死裁剪：模糊层、亚克力底、描边全部收在圆角内
            .clip(shape)
            .drawBackdrop(
                backdrop = backdrop,
                shape = { shape },
                highlight = null,
                shadow = null,
                // 注意：effects 必须具名传参。drawBackdrop 的最后一个参数是 onDrawFront，
                // 尾随 lambda 会被绑到它身上而不是 effects。
                effects = { applyGlassEffects(params) },
            )
            // 半透明亚克力底：让底下的颜色透上来形成光晕，而不是发灰发闷
            .background(baseColor)
            // 渐变棱边描边：边缘光线折射
            .border(1.dp, borderBrush, shape),
        content = content,
    )
}
