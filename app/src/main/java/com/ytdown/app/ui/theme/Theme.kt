package com.ytdown.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import com.ytdown.app.data.model.ThemeMode

private val LightColorScheme = lightColorScheme(
    primary = EmberLight,
    onPrimary = Color.White,
    primaryContainer = EmberLight,
    onPrimaryContainer = Color.White,
    secondary = TealLight,
    onSecondary = Color.White,
    background = BackgroundLight,
    onBackground = OnSurfaceLight,
    surface = SurfaceLight,
    onSurface = OnSurfaceLight,
    surfaceVariant = SurfaceVariantLight,
    onSurfaceVariant = OnSurfaceVariantLight,
    outline = OutlineLight,
    outlineVariant = OutlineVariantLight,
    error = ErrorLight,
    onError = Color.White,
)

private val DarkColorScheme = darkColorScheme(
    primary = EmberDark,
    onPrimary = EmberOnDark,
    primaryContainer = EmberDark,
    onPrimaryContainer = EmberOnDark,
    secondary = TealDark,
    onSecondary = EmberOnDark,
    background = BackgroundDark,
    onBackground = OnSurfaceDark,
    surface = SurfaceDark,
    onSurface = OnSurfaceDark,
    surfaceVariant = SurfaceVariantDark,
    onSurfaceVariant = OnSurfaceVariantDark,
    outline = OutlineDark,
    outlineVariant = OutlineVariantDark,
    error = ErrorDark,
    onError = BackgroundDark,
)

private val YTShapes = Shapes(
    extraSmall = RoundedCornerShape(Radius.sm),
    small = RoundedCornerShape(Radius.sm),
    medium = RoundedCornerShape(Radius.md),
    large = RoundedCornerShape(Radius.lg),
    extraLarge = RoundedCornerShape(Radius.lg),
)

/**
 * 应用主题。颜色逐色手工指定，不使用 `fromSeed` 推导，
 * 避免出现与设计稿不符的紫蓝色系。
 */
@Composable
fun YTDownTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    content: @Composable () -> Unit,
) {
    val darkTheme = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val extendedColors = if (darkTheme) DarkExtendedColors else LightExtendedColors
    val dockPalette = if (darkTheme) DarkDockPalette else LightDockPalette

    CompositionLocalProvider(
        LocalYtExtendedColors provides extendedColors,
        LocalDockPalette provides dockPalette,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = YTTypography,
            shapes = YTShapes,
            content = content,
        )
    }
}
