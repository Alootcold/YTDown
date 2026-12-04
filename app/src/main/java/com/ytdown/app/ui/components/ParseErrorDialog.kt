package com.ytdown.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.ytdown.app.R

/**
 * 「解析失败」弹窗。
 *
 * ★ 为什么用弹窗而不是 Snackbar：
 *   解析失败的提示往往**很长**（要告诉用户这是风控、该换节点、还是该导 cookies），
 *   Snackbar 只有一屏高、还会被下边的 Dock 挤掉一截 ⇒ 用户只能看到前半句，
 *   后面「该怎么做」的部分全被截断，等于白写。
 *   弹窗可以滚动、不会被遮住，还能挂一排**可执行的动作**。
 *
 * ★ 动作设计（每一个都是「下一步真能做的事」）：
 *   - 重试：同一套条件再跑一遍（风控是按 (客户端, 出口 IP) 判的，稍后重试就能过）；
 *   - 直连重试：**不喂代理**再跑一遍（代理节点是机房段时，手机直连的住宅 IP 反而能过）；
 *   - 登录 YouTube：**App 内 WebView 登录**，自动把会话存成 cookies.txt（最省事）；
 *   - 导入 Cookies：拉起系统文件选择器导入别人导好的 cookies.txt；
 *   - 立即更新：有新引擎时出现（旧引擎跟不上反爬规则是最常见的坑）。
 *
 * @param message 完整的失败原因（可能很长，弹窗内可滚动）。
 * @param hasEngineUpdate 有可安装的新引擎版本 ⇒ 多一个「立即更新」动作。
 * @param canDirectRetry 当前确实在走代理 ⇒ 才给「直连重试」（否则它和「重试」没区别）。
 * @param onRetry 再解析一次。
 * @param onDirectRetry 不走代理再解析一次。
 * @param onSignIn 打开 App 内登录页（登录后自动保存会话并重新解析）。
 * @param onImportCookies 打开系统文件选择器导入 cookies.txt。
 * @param onUpdateEngine 跳到设置页更新引擎。
 * @param onDismiss 关掉弹窗。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ParseErrorDialog(
    message: String,
    hasEngineUpdate: Boolean,
    canDirectRetry: Boolean,
    onRetry: () -> Unit,
    onDirectRetry: () -> Unit,
    onSignIn: () -> Unit,
    onImportCookies: () -> Unit,
    onUpdateEngine: () -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
        ) {
            Column(modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 12.dp)) {
                Text(
                    text = stringResource(R.string.home_parse_failed_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Column(
                    // 提示可能很长（要说明成因 + 给可执行的下一步）⇒ 必须能滚，
                    // 否则矮屏上后半段根本看不到。
                    modifier = Modifier
                        .heightIn(max = 320.dp)
                        .padding(top = 12.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                // ★ 动作区：FlowRow ⇒ 按钮多的时候自动换行，**不会被窄屏挤掉**。
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(0.dp),
                    maxItemsInEachRow = 3,
                ) {
                    TextButton(onClick = onRetry) {
                        Text(
                            text = stringResource(R.string.action_retry),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                    if (canDirectRetry) {
                        TextButton(onClick = onDirectRetry) {
                            Text(
                                text = stringResource(R.string.action_direct_retry),
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                    }
                    // ★ 「登录 YouTube」放第一个 —— 它是**唯一不用离开 App、
                    //   不用装浏览器扩展**就能拿到登录态的办法。
                    TextButton(onClick = onSignIn) {
                        Text(
                            text = stringResource(R.string.action_sign_in),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                    TextButton(onClick = onImportCookies) {
                        Text(
                            text = stringResource(R.string.action_import_cookies),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                    if (hasEngineUpdate) {
                        TextButton(onClick = onUpdateEngine) {
                            Text(
                                text = stringResource(R.string.settings_update_now),
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = onDismiss) {
                        Text(
                            text = stringResource(R.string.action_close),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
            }
        }
    }
}
