package com.ytdown.app.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ytdown.app.R
import com.ytdown.app.data.model.DownloadOption
import com.ytdown.app.data.model.DownloadOptionKind
import com.ytdown.app.ui.theme.LocalYtExtendedColors
import com.ytdown.app.ui.theme.Spacing

/**
 * 下载前的「画质选择」弹窗。
 *
 * 选项由引擎的 `--dump-json` 结果动态生成：
 * 最高分辨率（视频+音频）/ 最高分辨率（仅视频）/ 最高音质（仅音频）。
 *
 * ⚠️ 本组件是**新增**的，不改动任何既有布局 / 动画 / 图标。
 */
@Composable
fun FormatOptionDialog(
    options: List<DownloadOption>,
    onSelect: (DownloadOption) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.option_dialog_title),
                style = MaterialTheme.typography.titleLarge,
            )
        },
        text = {
            // 每个分辨率都占一行 ⇒ 列表可能很长，必须可滚动，
            // 否则低分辨率选项会被挤出弹窗、根本选不到。
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
            ) {
                options.forEach { option ->
                    FormatOptionRow(
                        option = option,
                        onClick = { onSelect(option) },
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}

/** 弹窗里的单个方案行。整行可点，触控区足够。 */
@Composable
private fun FormatOptionRow(
    option: DownloadOption,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .vivoClickable(onClick = onClick)
            .padding(vertical = Spacing.md, horizontal = Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = option.title(),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!option.detail.isNullOrEmpty()) {
                Spacer(Modifier.height(Spacing.xs))
                Text(
                    text = option.detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = LocalYtExtendedColors.current.tertiaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** 方案标题（本地化）。 */
@Composable
private fun DownloadOption.title(): String = when (kind) {
    DownloadOptionKind.VIDEO_WITH_AUDIO -> stringResource(
        R.string.option_video_audio,
        resolution.orEmpty(),
    )

    DownloadOptionKind.VIDEO_ONLY -> stringResource(
        R.string.option_video_only,
        resolution.orEmpty(),
    )

    DownloadOptionKind.AUDIO_ONLY -> stringResource(
        R.string.option_audio_only,
        container.uppercase(),
    )
}
