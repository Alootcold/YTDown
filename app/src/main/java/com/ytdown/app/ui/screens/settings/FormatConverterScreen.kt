package com.ytdown.app.ui.screens.settings

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ytdown.app.R
import com.ytdown.app.core.Formatters
import com.ytdown.app.data.model.ConvertTarget
import com.ytdown.app.ui.components.PagePresence
import com.ytdown.app.ui.components.PrimaryActionButton
import com.ytdown.app.ui.components.SegmentedToggle
import com.ytdown.app.ui.components.TopBarIconButton
import com.ytdown.app.ui.components.YTDownTopBar
import com.ytdown.app.ui.components.cardSurface
import com.ytdown.app.ui.components.vivoClickable
import com.ytdown.app.ui.theme.LocalYtExtendedColors
import com.ytdown.app.ui.theme.Radius
import com.ytdown.app.ui.theme.Spacing

/**
 * FFmpeg 格式转换器。
 *
 * 页面只回答三个问题：**转哪个文件 → 转成什么格式 → 开始**。
 * 所以界面上只有三块：文件选择区（整块可点）、目标格式、主按钮。
 *
 * ⚠️ 本页只负责**交互**；真正的 FFmpeg 执行在
 * [com.ytdown.app.data.local.FormatConverter] 里。
 */
@Composable
fun FormatConverterScreen(
    onConvert: (sourceUri: Uri, target: ConvertTarget, onProgress: (Float) -> Unit) -> Unit,
    onBack: () -> Unit,
    presence: PagePresence,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var sourceUri by rememberSaveable { mutableStateOf<Uri?>(null) }
    var sourceName by rememberSaveable { mutableStateOf("") }
    var sourceSize by rememberSaveable { mutableStateOf(0L) }
    var targetIndex by rememberSaveable { mutableStateOf(0) }
    var converting by rememberSaveable { mutableStateOf(false) }
    var progress by remember { mutableStateOf(0f) }

    // 系统文件选择器：只收媒体文件；选完立刻能拿到文件名与大小
    val picker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            sourceUri = uri
            val info = queryMediaInfo(context, uri)
            sourceName = info.name
            sourceSize = info.sizeBytes
        }
    }

    val target = ConvertTarget.entries[targetIndex.coerceIn(ConvertTarget.entries.indices)]

    Column(
        modifier = modifier
            .fillMaxSize()
            // ★ 卡片材质必须排在 background **之前**
            .cardSurface(presence)
            .background(MaterialTheme.colorScheme.background),
    ) {
        YTDownTopBar(
            title = stringResource(R.string.converter_title),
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
            // ───────────────────────────── ① 选文件（整块可点）
            item(key = "file") {
                FilePickerBox(
                    name = sourceName,
                    sizeBytes = sourceSize,
                    onClick = { picker.launch(arrayOf("video/*", "audio/*")) },
                    modifier = Modifier.padding(top = Spacing.md),
                )
            }

            // ───────────────────────────── ② 目标格式
            item(key = "target-header") {
                ConverterSectionHeader(stringResource(R.string.converter_target))
            }
            item(key = "target-card") {
                ConverterCard {
                    SegmentedToggle(
                        options = ConvertTarget.entries.map { it.label },
                        selectedIndex = targetIndex,
                        onSelect = { index -> targetIndex = index },
                        containerColor = MaterialTheme.colorScheme.surface,
                        selectedColor = MaterialTheme.colorScheme.primaryContainer,
                        selectedContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        textStyle = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(horizontal = Spacing.md, vertical = Spacing.md),
                    )
                }
            }

            // ───────────────────────────── ③ 主操作
            item(key = "action") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = Spacing.lg),
                ) {
                    if (converting) {
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier.fillMaxWidth(),
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.surfaceVariant,
                        )
                        Spacer(Modifier.height(Spacing.sm))
                        Text(
                            text = stringResource(R.string.converter_running),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    } else {
                        PrimaryActionButton(
                            text = stringResource(R.string.converter_start),
                            onClick = {
                                val uri = sourceUri ?: return@PrimaryActionButton
                                converting = true
                                progress = 0f
                                onConvert(uri, target) { value -> progress = value }
                            },
                            enabled = sourceUri != null,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Spacer(Modifier.height(Spacing.sm))
                    Text(
                        text = stringResource(R.string.converter_save_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = LocalYtExtendedColors.current.tertiaryText,
                    )
                }
            }
        }
    }
}

/**
 * 文件选择区。
 *
 * - 没选文件：**虚线**边框（一眼就是「点这里放个文件」），图标 + 主文案 + 支持格式提示；
 * - 已选文件：实线边框 + 文件名 + 大小 + 「点击更换」。
 *
 * 内容一律**左对齐**（图标在左、文案跟在右边），
 * 和 App 里其它列表行（VideoRow / SettingsNavigationRow）是同一套路数；
 * 居中排会让整块内容浮在框里，看着松散。
 *
 * 只保留**一个**可点区域 —— 之前「状态文字 + 按钮」两个控件做同一件事，很别扭。
 */
@Composable
private fun FilePickerBox(
    name: String,
    sizeBytes: Long,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val hasFile = name.isNotEmpty()
    val outline = MaterialTheme.colorScheme.outline
    val shape = RoundedCornerShape(Radius.lg)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(MaterialTheme.colorScheme.surface)
            .then(
                if (hasFile) {
                    Modifier.dashedBorder(outline.copy(alpha = 0.55f), Radius.lg, dashed = false)
                } else {
                    Modifier.dashedBorder(outline, Radius.lg, dashed = true)
                }
            )
            .vivoClickable(onClick = onClick)
            .padding(horizontal = Spacing.lg, vertical = Spacing.lg),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Outlined.FolderOpen,
            contentDescription = null,
            tint = if (hasFile) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier.size(24.dp),
        )
        Spacer(Modifier.width(Spacing.md))
        Column(modifier = Modifier.weight(1f)) {
            if (hasFile) {
                Text(
                    text = name,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = 17.sp,
                        lineHeight = 22.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(Spacing.xs))
                Text(
                    text = stringResource(
                        R.string.converter_picked_detail,
                        Formatters.formatBytes(sizeBytes),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = LocalYtExtendedColors.current.tertiaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            } else {
                Text(
                    text = stringResource(R.string.converter_pick_title),
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = 17.sp,
                        lineHeight = 22.sp,
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(Spacing.xs))
                Text(
                    text = stringResource(R.string.converter_pick_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = LocalYtExtendedColors.current.tertiaryText,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * 圆角虚线 / 实线边框。
 *
 * 虚线是「拖一个文件进来」的通用视觉语言，用来把「选文件」和普通按钮区分开。
 */
private fun Modifier.dashedBorder(
    color: Color,
    radius: Dp,
    dashed: Boolean,
    strokeWidth: Dp = 1.dp,
): Modifier = drawBehind {
    val half = strokeWidth.toPx() / 2f
    val path = Path().apply {
        addRoundRect(
            RoundRect(
                left = half,
                top = half,
                right = size.width - half,
                bottom = size.height - half,
                cornerRadius = CornerRadius(radius.toPx()),
            )
        )
    }
    drawPath(
        path = path,
        color = color,
        style = Stroke(
            width = strokeWidth.toPx(),
            pathEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(10f, 8f)) else null,
        ),
    )
}

/** 分组标题（与设置页同款样式）。 */
@Composable
private fun ConverterSectionHeader(title: String) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall.copy(
                fontSize = 17.sp,
                lineHeight = 22.sp,
                fontWeight = FontWeight.Bold,
            ),
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = Spacing.xs, top = Spacing.xl, bottom = Spacing.sm),
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}

/** 卡片容器（极淡 surfaceVariant 底 + 16dp 圆角）。 */
@Composable
private fun ConverterCard(content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = Spacing.md)
            .clip(RoundedCornerShape(Radius.lg))
            .background(MaterialTheme.colorScheme.surfaceVariant),
        content = content,
    )
}

/** 选中的媒体文件信息。 */
private data class MediaInfo(
    val name: String,
    val sizeBytes: Long,
)

/** 查一下 Uri 的文件名与大小（媒体库里带 DISPLAY_NAME / SIZE）。 */
private fun queryMediaInfo(context: Context, uri: Uri): MediaInfo {
    var name = ""
    var size = 0L
    runCatching {
        context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
            null,
            null,
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (nameIndex >= 0 && !cursor.isNull(nameIndex)) name = cursor.getString(nameIndex)
                val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) size = cursor.getLong(sizeIndex)
            }
        }
    }
    if (name.isEmpty()) name = uri.lastPathSegment?.substringAfterLast('/').orEmpty()
    return MediaInfo(name = name, sizeBytes = size)
}
