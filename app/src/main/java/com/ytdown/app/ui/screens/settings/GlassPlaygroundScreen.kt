package com.ytdown.app.ui.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.backdrops.layerBackdrop
import com.ytdown.app.ui.components.rememberSamplingBackdrop
import com.ytdown.app.ui.components.samplingSource
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.ytdown.app.R
import com.ytdown.app.data.model.GlassParams
import com.ytdown.app.ui.components.GlassSurface
import com.ytdown.app.ui.components.PagePresence
import com.ytdown.app.ui.components.SecondaryActionButton
import com.ytdown.app.ui.components.TopBarIconButton
import com.ytdown.app.ui.components.YTDownTopBar
import com.ytdown.app.ui.components.cardSurface
import com.ytdown.app.ui.theme.LocalDockPalette
import com.ytdown.app.ui.theme.Radius
import com.ytdown.app.ui.theme.Spacing

/**
 * 玻璃游乐场（Glass Playground）。
 *
 * 官方 AndroidLiquidGlass 的调参面板移植版：5 个滑杆直接驱动
 * 底栏的**真实**液态玻璃材质（模糊 → 折射 → 色散 → 半透明亚克力 → 渐变棱边），
 * 改完立刻回灌到底栏，不是预览图。
 *
 * 面板上方的预览卡片用的是**同一套** [GlassSurface] 实现，
 * 所以预览与底栏的观感完全一致。
 */
@Composable
fun GlassPlaygroundScreen(
    params: GlassParams,
    onParamsChange: (GlassParams) -> Unit,
    onReset: () -> Unit,
    onBack: () -> Unit,
    presence: PagePresence,
    modifier: Modifier = Modifier,
) {
    // 面板自己持有瞬时值：拖动时零延迟，写回上层只负责落盘与回灌底栏
    var local by remember { mutableStateOf(params) }

    fun update(transform: (GlassParams) -> GlassParams) {
        val next = transform(local)
        local = next
        onParamsChange(next)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            // ★ 卡片材质必须排在 background **之前**：
            //   背景才会被圆角裁掉、影子才会画在圆角外侧（= 一张浮起来的卡片）。
            .cardSurface(presence)
            .background(MaterialTheme.colorScheme.background),
    ) {
        YTDownTopBar(
            title = stringResource(R.string.glass_playground_title),
            navigationIcon = {
                TopBarIconButton(
                    icon = Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = stringResource(R.string.action_back),
                    onClick = onBack,
                )
            },
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = Spacing.lg,
                end = Spacing.lg,
                bottom = Spacing.xl,
            ),
        ) {
            item(key = "preview") {
                GlassPreview(params = local)
            }

            item(key = "params-header") {
                PlaygroundSectionHeader(stringResource(R.string.glass_playground_params))
            }

            item(key = "params-card") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = Spacing.md)
                        .clip(RoundedCornerShape(Radius.lg))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                ) {
                    GlassSliderRow(
                        label = stringResource(R.string.glass_param_corner_radius),
                        value = local.cornerRadius.value,
                        valueRange = 0f..40f,
                        onValueChange = { value ->
                            update { it.copy(cornerRadius = value.dp) }
                        },
                    )
                    GlassSliderRow(
                        label = stringResource(R.string.glass_param_blur_radius),
                        value = local.blurRadius.value,
                        valueRange = 0f..30f,
                        onValueChange = { value ->
                            update { it.copy(blurRadius = value.dp) }
                        },
                    )
                    GlassSliderRow(
                        label = stringResource(R.string.glass_param_refraction_height),
                        value = local.refractionHeight.value,
                        valueRange = 0f..32f,
                        onValueChange = { value ->
                            update { it.copy(refractionHeight = value.dp) }
                        },
                    )
                    GlassSliderRow(
                        label = stringResource(R.string.glass_param_refraction_amount),
                        value = local.refractionAmount.value,
                        valueRange = 0f..40f,
                        onValueChange = { value ->
                            update { it.copy(refractionAmount = value.dp) }
                        },
                    )
                    GlassSliderRow(
                        label = stringResource(R.string.glass_param_chromatic_aberration),
                        value = local.chromaticAberration,
                        valueRange = 0f..2f,
                        onValueChange = { value ->
                            update { it.copy(chromaticAberration = value) }
                        },
                        valueFormatter = { "%.2f".format(it) },
                    )
                }
            }

            item(key = "reset") {
                SecondaryActionButton(
                    text = stringResource(R.string.glass_param_reset),
                    onClick = {
                        local = GlassParams.Default
                        onReset()
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = Spacing.lg),
                )
            }
        }
    }
}

/**
 * 实时预览：彩色条纹背景 + 一块与底栏同款材质的玻璃。
 *
 * 背景源必须**自带不透明底色**，且底色画在 `layerBackdrop` **之内** ——
 * 否则录制的副本透明，玻璃会漏出下方活的原始内容（锐利直角黑块）。
 */
@Composable
private fun GlassPreview(params: GlassParams, modifier: Modifier = Modifier) {
    // 用「会自愈」的采集源：本预览在 NavHost 里，转场平移同样会污染副本
    // （转场结束后副本停在旧坐标 ⇒ 预览里的玻璃整体偏移，只有杀进程才恢复）。
    val sampling = rememberSamplingBackdrop()
    val backdrop = sampling.backdrop
    val shape = RoundedCornerShape(params.cornerRadius)
    val palette = LocalDockPalette.current

    // 高对比条纹最能看出「折射把背景拉弯」和边缘色散
    val stripes = listOf(
        MaterialTheme.colorScheme.primary,
        MaterialTheme.colorScheme.surface,
        MaterialTheme.colorScheme.secondary,
        MaterialTheme.colorScheme.outline,
        MaterialTheme.colorScheme.primary,
        MaterialTheme.colorScheme.surface,
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(180.dp)
            .clip(RoundedCornerShape(Radius.lg)),
    ) {
        Row(
            modifier = Modifier
                .matchParentSize()
                .samplingSource(sampling)
                .background(MaterialTheme.colorScheme.surface),
        ) {
            stripes.forEach { color ->
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .weight(1f)
                        .background(color),
                )
            }
        }

        GlassSurface(
            backdrop = backdrop,
            params = params,
            shape = shape,
            baseColor = palette.baseColor,
            borderBrush = Brush.linearGradient(colors = palette.borderColors),
            modifier = Modifier
                .align(Alignment.Center)
                .fillMaxWidth(0.78f)
                .height(92.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = Spacing.md),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.glass_playground_preview_text),
                    style = MaterialTheme.typography.labelLarge,
                    color = palette.contentColor,
                    maxLines = 1,
                )
            }
        }
    }
}

/** 一级分类标题：Primary 色 + 加粗 + 下方淡分割线。 */
@Composable
private fun PlaygroundSectionHeader(title: String) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = Spacing.xs, top = Spacing.xl, bottom = Spacing.sm),
        )
    }
}

/** 滑杆行：标题 + 实时数值 + 滑杆。触控区由 Material3 Slider 保证 ≥ 48dp。 */
@Composable
private fun GlassSliderRow(
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    valueFormatter: (Float) -> String = { "%.0f dp".format(it) },
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.lg, vertical = Spacing.md),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = valueFormatter(value),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Spacer(Modifier.height(Spacing.xs))
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            modifier = Modifier.fillMaxWidth(),
            colors = SliderDefaults.colors(
                activeTrackColor = MaterialTheme.colorScheme.primary,
                inactiveTrackColor = MaterialTheme.colorScheme.outlineVariant,
            ),
        )
    }
}
