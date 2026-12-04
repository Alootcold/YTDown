package com.ytdown.app.ui.components

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ytdown.app.R
import com.ytdown.app.core.Formatters
import com.ytdown.app.data.model.DownloadPhase
import com.ytdown.app.data.model.DownloadState
import com.ytdown.app.ui.theme.LocalYtExtendedColors
import com.ytdown.app.ui.theme.Spacing
import kotlin.math.roundToInt

/**
 * 下载任务行。
 *
 * 进度条只画一条：音视频分离下载时，两路字节已由仓库按权重合并，
 * 这里呈现的是**唯一且单调**的总进度，不会出现两段跳变。
 *
 * 布局契约（别再退回去）：
 * - 标题与进度条之间必须留 16dp（`Spacing.lg`），进度条**不许**贴住上面的字；
 * - 底部信息组（百分比 / 大小 / 网速）整体 `weight(1f)`，
 *   右侧按钮永远是固定宽度 ⇒ 文字再长也挤不掉按钮；
 * - 信息从左到右按「重要性」排，空间不够时先舍弃次要项。
 *
 * ★ **长按 = 手动删除**：
 *   任务卡住时（例如停在「等待中」却没有任何进度），用户需要一条**自己**能走通的
 *   出口。长按判定挂在**标题行**上，行内的「暂停 / 重试 / 继续 / 删除」按钮
 *   各自消费自己的手势 ⇒ 两者互不打架。
 */
@Composable
fun DownloadProgressRow(
    state: DownloadState,
    onPause: () -> Unit,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onResume: () -> Unit,
    onLongPress: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val extended = LocalYtExtendedColors.current
    val accent = phaseColor(state, MaterialTheme.colorScheme.primary)
    val longPressLabel = stringResource(R.string.downloads_long_press_delete)

    Column(
        modifier = modifier
            .fillMaxWidth()
            // 16dp 内边距：内容不贴边，上下都有呼吸位
            .padding(horizontal = Spacing.lg, vertical = Spacing.lg),
    ) {
        // ───────────────────────────────────────────── 标题行（长按 = 删除）
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                // ⚠ 长按只在**标题行**上生效：行内按钮在别的行，各自消费自己的手势，
                //   不会互相抢。（detectTapGestures 不会吞掉子节点的点击）
                .pointerInput(state.taskId) {
                    detectTapGestures(onLongPress = { onLongPress() })
                }
                // 无障碍：长按是删除任务的唯一手势入口，必须有语义标签。
                // ⚠ **不能**用 contentDescription —— 它会覆盖子 Text 的语义，
                //   读屏就只念这一句拼接文本，标题本身反而听不到。
                //   用 onLongClick 语义单独暴露这个动作。
                .semantics {
                    onLongClick(label = longPressLabel) {
                        onLongPress()
                        true
                    }
                },
        ) {
            Text(
                text = state.title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(Spacing.sm))
            Text(
                text = phaseLabel(state),
                style = MaterialTheme.typography.labelMedium,
                color = accent,
                maxLines = 1,
            )
        }

        // ★ 标题与进度条之间留 16dp：进度条不许贴着标题，像贴在标题上。
        Spacer(Modifier.height(Spacing.lg))

        ProgressTrack(
            progress = state.progress,
            fillColor = accent,
            height = 6.dp,
        )

        Spacer(Modifier.height(Spacing.md))

        // ───────────────────────────────────────────── 信息行 + 操作按钮
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (state.isFailed) {
                // 失败态：整行显示错误原因，优先级高于任何进度信息
                Text(
                    text = state.errorMessage ?: stringResource(R.string.status_failed),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            } else {
                // ★ 信息组整体 weight(1f)：占据左侧全部剩余空间，
                //   右侧按钮的宽度是固定的 ⇒ 文字永远挤不掉按钮。
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                ) {
                    // ★ 百分比**始终显示**：任务刚排上队时总大小还没拿到，
                    //   这时显示真实的 0%，而不是把百分比整块藏起来。
                    Text(
                        text = stringResource(
                            R.string.percent_value,
                            (state.progress * 100f).roundToInt().coerceIn(0, 100),
                        ),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                    )
                    Text(
                        text = sizeText(state),
                        style = MaterialTheme.typography.bodySmall,
                        color = extended.tertiaryText,
                        maxLines = 1,
                    )
                    Text(
                        text = speedText(state),
                        style = MaterialTheme.typography.bodySmall,
                        color = extended.tertiaryText,
                        maxLines = 1,
                    )
                }
            }

            Spacer(Modifier.width(Spacing.sm))

            if (state.isActive) {
                TextButton(onClick = onPause) {
                    Icon(
                        Icons.Outlined.Pause,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(Spacing.xs))
                    Text(stringResource(R.string.action_pause), style = MaterialTheme.typography.labelLarge)
                }
                TextButton(onClick = onCancel) {
                    Icon(
                        Icons.Outlined.Close,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(Spacing.xs))
                    Text(stringResource(R.string.action_cancel), style = MaterialTheme.typography.labelLarge)
                }
            } else if (state.isFailed) {
                TextButton(onClick = onRetry) {
                    Icon(
                        Icons.Outlined.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(Spacing.xs))
                    Text(stringResource(R.string.action_retry), style = MaterialTheme.typography.labelLarge)
                }
                TextButton(onClick = onCancel) {
                    Text(stringResource(R.string.action_delete), style = MaterialTheme.typography.labelLarge)
                }
            } else if (state.isPaused) {
                TextButton(onClick = onResume) {
                    Icon(
                        Icons.Outlined.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(Spacing.xs))
                    Text(stringResource(R.string.action_resume), style = MaterialTheme.typography.labelLarge)
                }
                TextButton(onClick = onCancel) {
                    Text(stringResource(R.string.action_delete), style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
private fun phaseLabel(state: DownloadState): String = stringResource(
    when (state.phase) {
        DownloadPhase.QUEUED -> R.string.status_queued
        DownloadPhase.RESOLVING -> R.string.status_resolving
        DownloadPhase.DOWNLOADING -> R.string.status_downloading
        DownloadPhase.MERGING -> R.string.status_merging
        DownloadPhase.COMPLETED -> R.string.status_completed
        DownloadPhase.FAILED -> R.string.status_failed
        DownloadPhase.PAUSED -> R.string.status_paused
        DownloadPhase.CANCELLED -> R.string.status_cancelled
    },
)

@Composable
private fun phaseColor(state: DownloadState, primary: Color): Color = when (state.phase) {
    DownloadPhase.FAILED -> MaterialTheme.colorScheme.error
    DownloadPhase.COMPLETED -> MaterialTheme.colorScheme.secondary
    DownloadPhase.PAUSED -> MaterialTheme.colorScheme.onSurfaceVariant
    else -> primary
}

/** 已下载 / 总大小；总大小未知时只显示已下载。 */
@Composable
private fun sizeText(state: DownloadState): String = if (state.hasKnownSize) {
    stringResource(
        R.string.size_progress,
        Formatters.formatBytes(state.downloadedBytes),
        Formatters.formatBytes(state.totalBytes),
    )
} else {
    Formatters.formatBytes(state.downloadedBytes)
}

/** 瞬时网速。 */
@Composable
private fun speedText(state: DownloadState): String = stringResource(
    R.string.speed_label,
    Formatters.formatSpeed(state.bytesPerSecond),
)
