package com.ytdown.app.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * 调色板：整个应用的颜色**只在这里定义一次**。
 * 组件一律通过 `MaterialTheme.colorScheme` / `LocalYtExtendedColors` 读取，
 * 禁止在业务代码里出现裸色值。
 */

// ---------------------------------------------------------------- 品牌主色
internal val EmberLight = Color(0xFFC2410C)
internal val EmberDark = Color(0xFFFF8A62)
internal val EmberOnDark = Color(0xFF2A0B03)

internal val TealLight = Color(0xFF256E62)
internal val TealDark = Color(0xFF5FC0AE)

// ---------------------------------------------------------------- 中性色阶
internal val BackgroundLight = Color(0xFFF7F7F8)
internal val BackgroundDark = Color(0xFF0B0B0C)

internal val SurfaceLight = Color(0xFFFFFFFF)
internal val SurfaceDark = Color(0xFF141416)

internal val SurfaceVariantLight = Color(0xFFEFEFF1)
internal val SurfaceVariantDark = Color(0xFF1D1D20)

/**
 * 转场幕布色（`unveilIn` / `veilOut` 用）。
 *
 * 必须与页面底色**差一档**，否则同色底上幕布等于没盖，转场又「看不见」：
 * 深色下比底色亮一档（像一层薄雾），浅色下比底色暗一档（像一层灰纱）。
 */
internal val ScrimLight = Color(0xFFDCDCE2)
internal val ScrimDark = Color(0xFF1E1E22)

internal val OutlineLight = Color(0xFFD9D9DE)
internal val OutlineDark = Color(0xFF2A2A2E)

internal val OutlineVariantLight = Color(0xFFE8E8EC)
internal val OutlineVariantDark = Color(0xFF222225)

internal val OnSurfaceLight = Color(0xFF17171A)
internal val OnSurfaceDark = Color(0xFFF3F3F5)

internal val OnSurfaceVariantLight = Color(0xFF5C5C66)
internal val OnSurfaceVariantDark = Color(0xFFA6A6AF)

internal val TertiaryTextLight = Color(0xFF6B6B76)
internal val TertiaryTextDark = Color(0xFF7E7E89)

internal val ErrorLight = Color(0xFFB3261E)
internal val ErrorDark = Color(0xFFF2B8B5)

/**
 * Material 3 之外的扩展色：元信息文本色、音视频轨道强调色。
 *
 * 注：底部 Dock 的亚克力材质配色集中在本文件的 [DockPalette] 里，
 * 组件通过 `LocalDockPalette` 读取，避免在业务代码里出现裸色值。
 */
@Immutable
data class YtExtendedColors(
    /** 三级文本（作者、播放量、时长）。 */
    val tertiaryText: Color,
    /** 视频轨道强调色。 */
    val videoAccent: Color,
    /** 音频轨道强调色。 */
    val audioAccent: Color,
)

internal val LightExtendedColors = YtExtendedColors(
    tertiaryText = TertiaryTextLight,
    videoAccent = EmberLight,
    audioAccent = TealLight,
)

internal val DarkExtendedColors = YtExtendedColors(
    tertiaryText = TertiaryTextDark,
    videoAccent = EmberDark,
    audioAccent = TealDark,
)

val LocalYtExtendedColors = staticCompositionLocalOf { LightExtendedColors }

/**
 * 底部 Dock 的材质配色。
 *
 * 浅色模式 = **半透明白亚克力**：`0xFFFFFFFF` @ 40%，只做一层薄薄的磨砂，
 * 底下的颜色必须透上来形成光晕 —— 压到 90% 以上就会发灰发闷、失去玻璃感。
 * 深色模式 = `0xFF1A1A1A` @ 40%，同样保持通透。
 */
@Immutable
data class DockPalette(
    /** 亚克力基底色（半透明，盖在模糊层之上）。 */
    val baseColor: Color,
    /** 棱边光线折射的渐变描边色。 */
    val borderColors: List<Color>,
    /** 图标与文字颜色。 */
    val contentColor: Color,
    /** 选中项气泡颜色（包裹图标 + 文字的胶囊）。 */
    val bubbleColor: Color,
    /** 按压涟漪光圈颜色。 */
    val rippleColor: Color,
    /** 长按水滴的极淡染色（官方做法：水滴几乎全透明，只留一点点体积感）。 */
    val dropletTint: Color,
)

internal val LightDockPalette = DockPalette(
    // 半透明白：让底下的颜色透上来形成光晕
    baseColor = Color(0xFFFFFFFF).copy(alpha = 0.40f),
    // 边缘光线折射：白 80% → 透明 → 白 20%
    borderColors = listOf(
        Color.White.copy(alpha = 0.80f),
        Color.Transparent,
        Color.White.copy(alpha = 0.20f),
    ),
    // 浅色玻璃上必须用深色图标，否则白底白图标完全看不见
    contentColor = Color(0xFF1A1A1C),
    // 选中胶囊：极淡的半透明白
    bubbleColor = Color.White.copy(alpha = 0.30f),
    rippleColor = Color(0xFF8A9099),
    // 水滴：极淡的暗色，暗示这块玻璃有厚度（官方 playground 同款做法）
    dropletTint = Color(0xFF000000).copy(alpha = 0.06f),
)

internal val DarkDockPalette = DockPalette(
    baseColor = Color(0xFF1A1A1A).copy(alpha = 0.40f),
    borderColors = listOf(
        Color.White.copy(alpha = 0.80f),
        Color.Transparent,
        Color.White.copy(alpha = 0.20f),
    ),
    contentColor = Color.White,
    // 选中胶囊：极淡的半透明黑
    bubbleColor = Color.Black.copy(alpha = 0.30f),
    rippleColor = Color.White,
    dropletTint = Color(0xFFFFFFFF).copy(alpha = 0.08f),
)

val LocalDockPalette = staticCompositionLocalOf { LightDockPalette }
