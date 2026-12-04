package com.ytdown.app.ui.screens.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ytdown.app.R
import com.ytdown.app.core.Formatters
import com.ytdown.app.data.model.DownloadFormat
import com.ytdown.app.data.model.DownloadState
import com.ytdown.app.data.model.VideoItem
import com.ytdown.app.ui.components.EmptyState
import com.ytdown.app.ui.components.ExpandableText
import com.ytdown.app.ui.components.PagePresence
import com.ytdown.app.ui.components.PrimaryActionButton
import com.ytdown.app.ui.components.ProgressTrack
import com.ytdown.app.ui.components.SecondaryActionButton
import com.ytdown.app.ui.components.TopBarIconButton
import com.ytdown.app.ui.components.VideoThumbnail
import com.ytdown.app.ui.components.YTDownTopBar
import com.ytdown.app.ui.components.cardSurface
import com.ytdown.app.ui.theme.LocalYtExtendedColors
import com.ytdown.app.ui.theme.Radius
import com.ytdown.app.ui.theme.Spacing

/**
 * 视频详情页。
 *
 * 布局硬约束：
 * - 上半部分（预览图 / 标题 / 作者 / 数据 / 简介）位于 `weight(1f)` 的可滚动区；
 * - 下半部分（当前任务进度 + 操作按钮）是**固定区域**，高度不随文本长度变化，
 *   因此长标题、长简介绝不会挤压底部按钮。
 */
@Composable
fun VideoDetailScreen(
    item: VideoItem?,
    taskState: DownloadState?,
    onBack: () -> Unit,
    onDownload: (DownloadFormat) -> Unit,
    presence: PagePresence,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            // ★ 卡片材质必须排在 background **之前**：
            //   背景才会被圆角裁掉、影子才会画在圆角外侧（= 一张浮起来的卡片）。
            .cardSurface(presence)
            .background(MaterialTheme.colorScheme.background),
    ) {
        YTDownTopBar(
            title = stringResource(R.string.detail_title),
            navigationIcon = {
                TopBarIconButton(
                    icon = Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = stringResource(R.string.action_back),
                    onClick = onBack,
                )
            },
        )

        if (item == null) {
            EmptyState(
                icon = Icons.Outlined.Visibility,
                title = stringResource(R.string.detail_missing_title),
                description = stringResource(R.string.detail_missing_desc),
                modifier = Modifier.fillMaxWidth().weight(1f),
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
            ) {
                VideoThumbnail(
                    thumbnailUrl = item.thumbnailUrl,
                    thumbnailRes = item.thumbnailRes,
                    contentDescription = item.title,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                        .padding(horizontal = Spacing.lg),
                    shape = RoundedCornerShape(Radius.lg),
                )
                Spacer(Modifier.height(Spacing.md))

                ExpandableText(
                    text = item.title,
                    maxLines = 2,
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(horizontal = Spacing.lg),
                )
                Spacer(Modifier.height(Spacing.sm))

                AuthorRow(item = item, modifier = Modifier.padding(horizontal = Spacing.lg))
                Spacer(Modifier.height(Spacing.sm))

                StatsRow(item = item, modifier = Modifier.padding(horizontal = Spacing.lg))
                Spacer(Modifier.height(Spacing.md))

                Text(
                    text = stringResource(R.string.detail_description_header),
                    style = MaterialTheme.typography.labelMedium,
                    color = LocalYtExtendedColors.current.tertiaryText,
                    modifier = Modifier.padding(horizontal = Spacing.lg),
                )
                Spacer(Modifier.height(Spacing.xs))
                ExpandableText(
                    text = stringResource(R.string.detail_description_placeholder, item.title, item.author),
                    maxLines = 4,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(horizontal = Spacing.lg),
                )
                Spacer(Modifier.height(Spacing.lg))
            }

            DetailActionBar(
                taskState = taskState,
                onDownload = onDownload,
            )
        }
    }
}

/** 作者行：头像圆点 + 昵称 + 发布时间。 */
@Composable
private fun AuthorRow(item: VideoItem, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = item.author.take(1),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onPrimary,
            )
        }
        Spacer(Modifier.width(Spacing.sm))
        Column {
            Text(
                text = item.author,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (item.publishedAt.isNotEmpty()) {
                Text(
                    text = item.publishedAt,
                    style = MaterialTheme.typography.bodySmall,
                    color = LocalYtExtendedColors.current.tertiaryText,
                    maxLines = 1,
                )
            }
        }
    }
}

/** 数据行：播放量 + 点赞量。 */
@Composable
private fun StatsRow(item: VideoItem, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Spacing.lg),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StatChip(
            icon = Icons.Outlined.Visibility,
            text = stringResource(
                R.string.detail_views,
                Formatters.formatCount(item.viewCount),
            ),
        )
        StatChip(
            icon = Icons.Outlined.ThumbUp,
            text = stringResource(
                R.string.detail_likes,
                Formatters.formatCount(item.likeCount),
            ),
        )
    }
}

@Composable
private fun StatChip(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = LocalYtExtendedColors.current.tertiaryText,
            modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(Spacing.xs))
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = LocalYtExtendedColors.current.tertiaryText,
            maxLines = 1,
        )
    }
}

/**
 * 底部固定操作区：进度条（可选）+ 两个动作按钮。
 * 高度恒定，不参与滚动。
 */
@Composable
private fun DetailActionBar(
    taskState: DownloadState?,
    onDownload: (DownloadFormat) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            // ★ 修饰符顺序不能反：`background` 在外 ⇒ 底色仍铺到屏幕最底端（导航条那一条
            //   不露缝）；`navigationBarsPadding` 在内 ⇒ 只有**内容**被顶上去。
            //   反过来写会在导航条处留一条裸的页面底色带（浅色主题下 255 vs 247 肉眼可见）。
            .background(MaterialTheme.colorScheme.surface)
            // ★★ 固定底栏必须自带导航条 inset（edge-to-edge 下根节点铺满整屏）。
            //
            //   漏这一条的后果（真机 1260×2800 / density 3.5 实测）：
            //     导航条 inset      = 63px（18dp），手势条位于 y = 2761..2775
            //     按钮下沿（改前）  = y = 2761  ← **与手势条上沿完全重合，零净空**
            //   ⇒ 朱砂按钮底边直接压在系统手势区里，看着「贴地」。
            //
            //   加上之后按钮下沿 = 2800 − 63 − 42（12dp 内边距）= 2695，
            //   距手势条上沿留出 66px ≈ 19dp 净空。
            .navigationBarsPadding()
            .padding(horizontal = Spacing.lg, vertical = Spacing.md),
    ) {
        if (taskState != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(
                        R.string.detail_task_progress,
                        Formatters.formatPercent(taskState.progress),
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = Formatters.formatSpeed(taskState.bytesPerSecond),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(Spacing.sm))
            ProgressTrack(progress = taskState.progress)
            Spacer(Modifier.height(Spacing.md))
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            PrimaryActionButton(
                text = stringResource(R.string.format_video_audio),
                onClick = { onDownload(DownloadFormat.VIDEO_WITH_AUDIO) },
                modifier = Modifier.weight(1f),
            )
            SecondaryActionButton(
                text = stringResource(R.string.format_audio_only),
                onClick = { onDownload(DownloadFormat.AUDIO_ONLY) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}
