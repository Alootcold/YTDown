package com.ytdown.app.ui.screens.history

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ytdown.app.R
import com.ytdown.app.core.Formatters
import com.ytdown.app.data.model.HistoryEntry
import com.ytdown.app.ui.components.DOCK_CLEARANCE
import com.ytdown.app.ui.components.EmptyState
import com.ytdown.app.ui.components.SamplingBackdrop
import com.ytdown.app.ui.components.TooltipIconButton
import com.ytdown.app.ui.components.VideoThumbnail
import com.ytdown.app.ui.components.listItemClickable
import com.ytdown.app.ui.components.YTDownTopBar
import com.ytdown.app.ui.components.samplingSource
import com.ytdown.app.ui.theme.LocalYtExtendedColors
import com.ytdown.app.ui.theme.Spacing

/**
 * 下载历史：已完成文件，可打开 / 分享 / 删除。
 */
@Composable
fun HistoryScreen(
    sampling: SamplingBackdrop,
    entries: List<HistoryEntry>,
    onOpen: (HistoryEntry) -> Unit,
    onShare: (HistoryEntry) -> Unit,
    onDelete: (HistoryEntry) -> Unit,
    modifier: Modifier = Modifier,
) {
    // 列表全屏铺开，底部留白额外让开系统导航条，最后一条才不会被 Dock 遮罩洗白。
    val navBottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        YTDownTopBar(
            title = stringResource(R.string.nav_history),
            subtitle = stringResource(R.string.history_subtitle, entries.size),
        )

        LazyColumn(
            // 用 weight(1f) 占满 Column 的剩余高度；用 fillMaxSize() 会撑破屏幕，
            // 底部留白被挤出屏幕，最后一条就会穿模盖在 Dock 上。
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                // 背景记录源必须自带不透明底色，且底色画在 layerBackdrop 之内，
                // 否则录制的副本透明，Dock 会漏出下方活的原始内容（锐利直角黑块）。
                //
                // ★ 采集源**常驻挂载**，转场期间也不摘（摘掉会让 layerCoordinates
                //   变 null，恢复时序脆弱 → Dock 采样到空副本 → 看起来是「死白块」）。
                //
                // ★★ `samplingSource` = layerBackdrop + 「位置变了就重录副本」：
                //   转场平移录下的副本会带着旧坐标，转场结束后不重绘 ⇒ 副本停在
                //   旧坐标 ⇒ Dock 玻璃整体采样偏移（只有杀进程才恢复）。
                .samplingSource(sampling)
                .background(MaterialTheme.colorScheme.background),
            contentPadding = PaddingValues(bottom = navBottomInset + DOCK_CLEARANCE),
        ) {
            if (entries.isEmpty()) {
                item(key = "empty") {
                    EmptyState(
                        icon = Icons.Outlined.History,
                        title = stringResource(R.string.history_empty_title),
                        description = stringResource(R.string.history_empty_desc),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            items(items = entries, key = { it.id }) { entry ->
                HistoryRow(
                    entry = entry,
                    onOpen = { onOpen(entry) },
                    onShare = { onShare(entry) },
                    onDelete = { onDelete(entry) },
                )
            }
        }
    }
}

@Composable
private fun HistoryRow(
    entry: HistoryEntry,
    onOpen: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .listItemClickable(onClick = onOpen)
            .padding(horizontal = Spacing.lg, vertical = Spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        VideoThumbnail(
            thumbnailUrl = entry.thumbnailUrl,
            thumbnailRes = entry.thumbnailRes,
            contentDescription = entry.title,
            modifier = Modifier.size(width = 96.dp, height = 54.dp),
        )
        Spacer(Modifier.width(Spacing.md))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = entry.title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(Spacing.xs))
            Text(
                text = stringResource(
                    R.string.history_meta_line,
                    Formatters.formatBytes(entry.sizeBytes),
                    Formatters.formatDurationSeconds(entry.durationSeconds),
                    Formatters.formatDateTime(entry.completedAt),
                ),
                style = MaterialTheme.typography.bodySmall,
                color = LocalYtExtendedColors.current.tertiaryText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            TooltipIconButton(
                icon = Icons.AutoMirrored.Outlined.OpenInNew,
                tooltipText = stringResource(R.string.action_open),
                onClick = onOpen,
            )
            TooltipIconButton(
                icon = Icons.Outlined.Share,
                tooltipText = stringResource(R.string.action_share),
                onClick = onShare,
            )
            TooltipIconButton(
                icon = Icons.Outlined.Delete,
                tooltipText = stringResource(R.string.action_delete),
                onClick = onDelete,
                tint = MaterialTheme.colorScheme.error,
            )
        }
    }
}
