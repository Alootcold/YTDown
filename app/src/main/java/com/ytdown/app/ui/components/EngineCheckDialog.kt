package com.ytdown.app.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ytdown.app.R
import com.ytdown.app.ui.theme.Spacing

/**
 * 「正在检查引擎版本…」弹窗。
 *
 * ★ 为什么要专门弹窗而不是用 Snackbar：
 *   检查引擎版本要联网、可能好几秒，用户在这段时间里点哪儿都没反应。
 *   不给反馈的话，他只会以为「App 卡了 / 点了没反应」。
 *   ⇒ 把「正在检查」这件事**明确地说出来**，用户才知道系统在忙什么。
 *
 * ⚠️ **允许手动关掉**（[onDismiss]）：
 *   弱网时检查最长要 25 秒，一个**不可关闭**的模态窗会把用户锁在门口。
 *   关掉只是收起这个提示，检查照常在后台跑 ——
 *   结果出来时（有新版本）该弹的弹窗照弹。
 */
@Composable
fun EngineCheckingDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.engine_checking_title),
                style = MaterialTheme.typography.titleLarge,
            )
        },
        text = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.width(Spacing.md))
                Text(
                    text = stringResource(R.string.engine_checking_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(
                    text = stringResource(R.string.action_close),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        },
    )
}

/**
 * 「发现新版本」弹窗：问用户要不要现在装。
 *
 * 引擎更新必须由用户确认 —— 换掉正在跑的解析引擎不是能悄悄做的事。
 */
@Composable
fun EngineUpdateAvailableDialog(
    version: String,
    onUpdate: () -> Unit,
    onLater: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onLater,
        title = {
            Text(
                text = stringResource(R.string.engine_update_title),
                style = MaterialTheme.typography.titleLarge,
            )
        },
        text = {
            Column {
                Text(
                    text = stringResource(R.string.engine_update_body, version),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onUpdate) {
                Text(
                    text = stringResource(R.string.settings_update_now),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onLater) {
                Text(
                    text = stringResource(R.string.engine_update_later),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        },
    )
}
