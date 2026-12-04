package com.ytdown.app.ui.screens.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ytdown.app.R
import com.ytdown.app.data.model.DownloadFormat
import com.ytdown.app.data.model.MediaKind
import com.ytdown.app.data.model.VideoItem
import com.ytdown.app.ui.components.DOCK_CLEARANCE
import com.ytdown.app.ui.components.EmptyState
import com.ytdown.app.ui.components.SamplingBackdrop
import com.ytdown.app.ui.components.SegmentedToggle
import com.ytdown.app.ui.components.TooltipIconButton
import com.ytdown.app.ui.components.TopBarActions
import com.ytdown.app.ui.components.TopBarIconButton
import com.ytdown.app.ui.components.VideoRow
import com.ytdown.app.ui.components.YTDownTopBar
import com.ytdown.app.ui.components.samplingSource
import com.ytdown.app.ui.theme.Radius
import com.ytdown.app.ui.theme.Spacing

/**
 * 首页：链接输入 + 高密度视频列表。
 *
 * 设置与关于放在右上角溢出菜单，**不占用底部 Tab**。
 */
@Composable
fun HomeScreen(
    sampling: SamplingBackdrop,
    items: List<VideoItem>,
    defaultFormat: DownloadFormat,
    onOpenDetail: (VideoItem) -> Unit,
    onQuickDownload: (VideoItem) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAbout: () -> Unit,
    onSubmitLink: (String) -> Unit,
    modifier: Modifier = Modifier,
    initialLink: String? = null,
) {
    var link by rememberSaveable { mutableStateOf(initialLink.orEmpty()) }
    var menuExpanded by remember { mutableStateOf(false) }
    // ★ 分段状态**提升到首页顶层**：顶部分段与下方列表共用同一个 format，
    //   两者必须由同一份状态驱动，否则切了 Tab 而列表不换（这正是本 Bug 的根因）。
    //   初始值取自设置里的「默认格式」，rememberSaveable ⇒ 切后台/转屏不丢。
    var formatIndex by rememberSaveable { mutableStateOf(defaultFormat.ordinal) }
    // DownloadFormat.entries 的顺序 = [VIDEO_WITH_AUDIO, VIDEO_ONLY, AUDIO_ONLY]，
    // 与下面 SegmentedToggle 的三个文案顺序一一对应。
    val format = DownloadFormat.entries[formatIndex.coerceIn(DownloadFormat.entries.indices)]
    val focusManager = LocalFocusManager.current

    // ★ 列表数据源必须跟当前分段联动：
    //   「视频 + 音频」= 全部目录条目；「仅视频」/「仅音频」= 只保留对应形态。
    //   这份过滤结果**只由 format 决定**，切 Tab 即换列表，绝不残留上一个 Tab 的数据。
    val visibleItems = remember(items, format) {
        when (format) {
            DownloadFormat.VIDEO_WITH_AUDIO -> items
            DownloadFormat.VIDEO_ONLY -> items.filter { it.mediaKind == MediaKind.VIDEO }
            DownloadFormat.AUDIO_ONLY -> items.filter { it.mediaKind == MediaKind.AUDIO }
        }
    }
    // 列表是全屏铺开的（edge-to-edge），底部留白必须额外让开系统导航条，
    // 否则最后一条会停在 Dock 胶囊上边缘之下，被底部渐隐洗白。
    val navBottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        YTDownTopBar(
            title = stringResource(R.string.app_name),
            subtitle = stringResource(R.string.app_version_label),
            actions = {
                TopBarActions {
                    TopBarIconButton(
                        icon = Icons.Outlined.MoreVert,
                        contentDescription = stringResource(R.string.action_more_options),
                        onClick = { menuExpanded = true },
                    )
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.action_settings)) },
                            onClick = {
                                menuExpanded = false
                                onOpenSettings()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.action_about)) },
                            onClick = {
                                menuExpanded = false
                                onOpenAbout()
                            },
                        )
                    }
                }
            },
        )

        LinkInput(
            value = link,
            onValueChange = { link = it },
            onSubmit = {
                focusManager.clearFocus()
                if (link.isNotBlank()) onSubmitLink(link.trim())
            },
            modifier = Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.sm),
        )

        SegmentedToggle(
            options = listOf(
                stringResource(R.string.format_video_audio),
                stringResource(R.string.format_video_only),
                stringResource(R.string.format_audio_only),
            ),
            selectedIndex = formatIndex,
            onSelect = { formatIndex = it },
            modifier = Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.sm),
        )

        LazyColumn(
            // 用 weight(1f) 占满 Column 的剩余高度；用 fillMaxSize() 会让列表
            // 撑破屏幕，底部 padding 被挤出屏幕，最后一条就会穿模盖在 Dock 上。
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                // 🚨 背景记录源必须**自带不透明底色**，且底色要画在 layerBackdrop **之内**：
                // 录制的副本若大面积透明，就挡不住下方活的原始内容，
                // 锐利的海报直角会从透明缝隙里漏进 Dock（左下角黑块）。
                // 反过来，底色画在 layerBackdrop 之外则不会被录进副本，等于没画。
                //
                // ★ 采集源**常驻挂载**，转场期间也不摘：
                //   摘掉会让 `LayerBackdrop.layerCoordinates` 被置 null，
                //   恢复时序脆弱 → Dock 采样到空副本 → 看起来是「死白块」。
                //
                // ★★ `samplingSource` = layerBackdrop + 「位置变了就重录副本」：
                //   NavHost 转场给页面加了 graphicsLayer 平移，采集源在转场里录下的
                //   副本会带着那份平移（实测偏 −30%W = −378px）；
                //   转场结束后节点不再重绘 ⇒ 副本停在旧坐标 ⇒ Dock 玻璃整体采样偏移，
                //   且只有杀进程才恢复。自愈采集源在位置变化时强制重录 ⇒ 偏移归零。
                .samplingSource(sampling)
                .background(MaterialTheme.colorScheme.background),
            // 底部留白 = 系统导航条 + Dock 高度 + Dock 外边距，
            // 保证最后一条正好停在 Dock 胶囊的上边缘之上，不被遮罩洗白。
            contentPadding = PaddingValues(bottom = navBottomInset + DOCK_CLEARANCE),
        ) {
            // ★ 空状态：当前分段没有数据时渲染图标 + 文案，
            //   绝不能什么都不显示（那会像「卡住」），也绝不能留着上一个 Tab 的列表。
            if (visibleItems.isEmpty()) {
                item(key = "empty") {
                    Box(
                        modifier = Modifier
                            // 撑满可视高度 ⇒ 空状态在列表区里垂直居中，而不是顶在上边。
                            .fillParentMaxHeight()
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center,
                    ) {
                        EmptyState(
                            icon = when (format) {
                                DownloadFormat.VIDEO_WITH_AUDIO -> Icons.Outlined.VideoLibrary
                                DownloadFormat.VIDEO_ONLY -> Icons.Outlined.Movie
                                DownloadFormat.AUDIO_ONLY -> Icons.Outlined.MusicNote
                            },
                            title = stringResource(
                                when (format) {
                                    DownloadFormat.VIDEO_WITH_AUDIO -> R.string.home_empty_all_title
                                    DownloadFormat.VIDEO_ONLY -> R.string.home_empty_video_title
                                    DownloadFormat.AUDIO_ONLY -> R.string.home_empty_audio_title
                                },
                            ),
                            description = stringResource(
                                when (format) {
                                    DownloadFormat.VIDEO_WITH_AUDIO -> R.string.home_empty_all_desc
                                    DownloadFormat.VIDEO_ONLY -> R.string.home_empty_video_desc
                                    DownloadFormat.AUDIO_ONLY -> R.string.home_empty_audio_desc
                                },
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
            items(items = visibleItems, key = { it.id }) { item ->
                VideoRow(
                    item = item,
                    onClick = { onOpenDetail(item) },
                    onDownload = { onQuickDownload(item) },
                )
                RowDivider()
            }
        }
    }
}

/** 链接输入框：自绘，避免 Material TextField 的厚重装饰。 */
@Composable
private fun LinkInput(
    value: String,
    onValueChange: (String) -> Unit,
    onSubmit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(Radius.md)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(48.dp)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surface)
            .border(1.dp, MaterialTheme.colorScheme.outline, shape)
            .padding(start = Spacing.md, end = Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Outlined.Link,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(Spacing.sm))
        Box(modifier = Modifier.weight(1f)) {
            if (value.isEmpty()) {
                Text(
                    text = stringResource(R.string.home_link_hint),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(
                    color = MaterialTheme.colorScheme.onSurface,
                ),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { onSubmit() }),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (value.isNotEmpty()) {
            TooltipIconButton(
                icon = Icons.Outlined.Close,
                tooltipText = stringResource(R.string.action_clear),
                onClick = { onValueChange("") },
                modifier = Modifier.size(40.dp),
            )
        }
    }
}

/** 1dp 分隔线，仅在行尾缩进处起画。 */
@Composable
private fun RowDivider() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = Spacing.lg + 96.dp + Spacing.md)
            .height(1.dp)
            .background(MaterialTheme.colorScheme.outlineVariant),
    )
}
