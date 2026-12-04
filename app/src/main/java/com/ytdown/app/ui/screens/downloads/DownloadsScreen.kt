package com.ytdown.app.ui.screens.downloads

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ytdown.app.R
import com.ytdown.app.data.model.DownloadPhase
import com.ytdown.app.data.model.DownloadState
import com.ytdown.app.ui.components.DOCK_CLEARANCE
import com.ytdown.app.ui.components.DownloadProgressRow
import com.ytdown.app.ui.components.EmptyState
import com.ytdown.app.ui.components.SectionHeader
import com.ytdown.app.ui.components.SamplingBackdrop
import com.ytdown.app.ui.components.YTDownTopBar
import com.ytdown.app.ui.components.samplingSource

/**
 * 下载列表：进行中 / 等待中 / 已暂停 / 失败。
 */
@Composable
fun DownloadsScreen(
    sampling: SamplingBackdrop,
    states: List<DownloadState>,
    onPause: (String) -> Unit,
    onCancel: (String) -> Unit,
    onRetry: (String) -> Unit,
    onResume: (String) -> Unit,
    onDelete: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    // ──────────────────────────────────────────────────────────── 数据过滤
    //
    // ★ 这里只做**呈现层**的过滤；「这条任务到底还该不该存在」由
    //   [com.ytdown.app.data.repository.DownloadRepository.restore] 判定
    //   （它拿 WorkManager 的作业状态对账），UI 不再自己猜。
    //
    //   仍然保留两道保险：
    //   ① 标题为空 ⇒ 空壳（历史遗留），不渲染；
    //   ② 已取消 ⇒ 不渲染。
    val valid = states.filter { it.title.isNotBlank() && !it.isCancelled }

    // 「进行中」= 真正在跑的 + 排队等着的。
    //   （排队中的任务同样属于"没干完的活"，单列一节会让顶部的计数和列表对不上。）
    val running = valid.filter { it.isActive || it.phase == DownloadPhase.QUEUED }
    val paused = valid.filter { it.isPaused }
    val failed = valid.filter { it.isFailed }
    // 列表全屏铺开，底部留白额外让开系统导航条，最后一条才不会被 Dock 遮罩洗白。
    val navBottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    // 待确认删除的任务（长按触发）
    var pendingDelete by remember { mutableStateOf<DownloadState?>(null) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        YTDownTopBar(
            title = stringResource(R.string.nav_downloads),
            subtitle = stringResource(R.string.downloads_subtitle, running.size),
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
            if (valid.isEmpty()) {
                item(key = "empty") {
                    EmptyState(
                        icon = Icons.Outlined.CloudDownload,
                        title = stringResource(R.string.downloads_empty_title),
                        description = stringResource(R.string.downloads_empty_desc),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            if (running.isNotEmpty()) {
                item(key = "header-active") {
                    SectionHeader(stringResource(R.string.downloads_section_active))
                }
                items(items = running, key = { it.taskId }) { state ->
                    DownloadProgressRow(
                        state = state,
                        onPause = { onPause(state.taskId) },
                        onCancel = { onCancel(state.taskId) },
                        onRetry = { onRetry(state.taskId) },
                        onResume = { onResume(state.taskId) },
                        onLongPress = { pendingDelete = state },
                    )
                }
            }
            if (paused.isNotEmpty()) {
                item(key = "header-paused") {
                    SectionHeader(stringResource(R.string.downloads_section_paused))
                }
                items(items = paused, key = { it.taskId }) { state ->
                    DownloadProgressRow(
                        state = state,
                        onPause = { onPause(state.taskId) },
                        onCancel = { onCancel(state.taskId) },
                        onRetry = { onRetry(state.taskId) },
                        onResume = { onResume(state.taskId) },
                        onLongPress = { pendingDelete = state },
                    )
                }
            }
            if (failed.isNotEmpty()) {
                item(key = "header-failed") {
                    SectionHeader(stringResource(R.string.downloads_section_failed))
                }
                items(items = failed, key = { it.taskId }) { state ->
                    DownloadProgressRow(
                        state = state,
                        onPause = { onPause(state.taskId) },
                        onCancel = { onCancel(state.taskId) },
                        onRetry = { onRetry(state.taskId) },
                        onResume = { onResume(state.taskId) },
                        onLongPress = { pendingDelete = state },
                    )
                }
            }
        }
    }

    // ───────────────────────────────────────────── 长按 → 删除确认
    //
    // ★ 删除是**不可逆**的（分片文件一并清掉），所以必须有一次确认。
    //   弹窗挂在页面最外层（不在 LazyColumn 里）⇒ 不会被列表滚动裁掉。
    pendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = {
                Text(
                    text = stringResource(R.string.downloads_delete_dialog_title),
                    style = MaterialTheme.typography.titleLarge,
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.downloads_delete_dialog_message, target.title),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingDelete = null
                        onDelete(target.taskId)
                    },
                ) {
                    Text(
                        text = stringResource(R.string.action_delete),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text(
                        text = stringResource(R.string.action_cancel),
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            },
        )
    }
}
