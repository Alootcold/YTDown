package com.ytdown.app.ui.screens.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.net.Uri
import com.ytdown.app.R
import com.ytdown.app.core.Formatters
import com.ytdown.app.data.local.CookieReport
import com.ytdown.app.data.local.EgressInfo
import com.ytdown.app.data.local.CookieStatus
import com.ytdown.app.data.local.NetworkStatus
import com.ytdown.app.data.local.SessionMode
import com.ytdown.app.data.local.sessionMode
import com.ytdown.app.data.model.AppSettings
import com.ytdown.app.data.model.DownloadFormat
import com.ytdown.app.data.model.QualityPreference
import com.ytdown.app.data.model.ThemeMode
import com.ytdown.app.ui.components.PagePresence
import com.ytdown.app.ui.components.PrimaryActionButton
import com.ytdown.app.ui.components.SecondaryActionButton
import com.ytdown.app.ui.components.SegmentedToggle
import com.ytdown.app.ui.components.TopBarIconButton
import com.ytdown.app.ui.components.YTDownTopBar
import com.ytdown.app.ui.components.cardSurface
import com.ytdown.app.ui.components.vivoClickable
import com.ytdown.app.ui.theme.Radius
import com.ytdown.app.ui.theme.Spacing

/**
 * 设置页。
 *
 * 排版规则（对比全局字阶放大约 18%，让页面舒展、有呼吸感）：
 * - 分组标题：`titleSmall` + 加粗 + Primary 色 + 下方分割线；
 * - 选项主文本：`titleMedium`，高对比前景色；
 * - 选项副文本：`bodyMedium`，`onSurfaceVariant`；
 * - 每项上下内边距 16dp；
 * - 每组设置项装进 `surfaceVariant` 圆角卡片（radius 16dp）。
 */
@Composable
fun SettingsScreen(
    settings: AppSettings,
    engineVersion: String?,
    engineUpdateAvailable: Boolean,
    onThemeChange: (ThemeMode) -> Unit,
    onPredictiveBackChange: (Boolean) -> Unit,
    onAutoUpdateChange: (Boolean) -> Unit,
    onQualityChange: (QualityPreference) -> Unit,
    onFormatChange: (DownloadFormat) -> Unit,
    onCheckUpdate: () -> Unit,
    onInstallUpdate: () -> Unit,
    cookieStatus: CookieStatus?,
    cookieReport: CookieReport?,
    networkStatus: NetworkStatus?,
    onRefreshNetwork: () -> Unit,
    egressInfo: EgressInfo?,
    onProbeEgress: () -> Unit,
    onImportCookies: (Uri) -> Unit,
    onClearCookies: () -> Unit,
    onSignInCookies: () -> Unit,
    onPoTokenChange: (String) -> Unit,
    onOpenAbout: () -> Unit,
    onOpenFormatConverter: () -> Unit,
    onOpenGlassPlayground: () -> Unit,
    onBack: () -> Unit,
    presence: PagePresence,
    modifier: Modifier = Modifier,
) {
    // 系统文件选择器：挑一个导出的 cookies.txt 回来。
    // 用 "*/*" 是因为各家文件管理器给 .txt 报的 MIME 类型五花八门，
    // 限制类型反而会让文件选不中；选错文件由导入层的校验兜住。
    val cookiePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null) onImportCookies(uri) }

    // ★ 当前解析模式：**匿名** 还是 **登录态**。
    //   这两种模式能用的客户端、给的提示、下载要带的头全都不一样 ⇒ 必须让用户一眼看到。
    //   cookieReport 一变（导入/清除 cookies）就重算。
    val context = LocalContext.current
    val currentSession = remember(cookieReport) { sessionMode(context) }

    // ★ PO Token 的输入框：本地状态 + 「保存」时才写进设置
    //   （每次输入都落盘会拖慢输入，且用户多半是「粘贴一次就完事」）。
    var poTokenInput by remember(settings.poToken) { mutableStateOf(settings.poToken) }

    Column(
        modifier = modifier
            .fillMaxSize()
            // ★ 卡片材质必须排在 background **之前**：
            //   背景才会被圆角裁掉、影子才会画在圆角外侧（= 一张浮起来的卡片）。
            .cardSurface(presence)
            .background(MaterialTheme.colorScheme.background),
    ) {
        YTDownTopBar(
            title = stringResource(R.string.action_settings),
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
            contentPadding = PaddingValues(start = Spacing.lg, end = Spacing.lg, bottom = Spacing.xl),
        ) {
            // ---------------------------------------------------------- 外观
            item(key = "appearance-header") {
                SettingsSectionHeader(stringResource(R.string.settings_appearance))
            }
            item(key = "appearance-card") {
                SettingsCard {
                    SegmentedToggle(
                        options = listOf(
                            stringResource(R.string.settings_theme_system),
                            stringResource(R.string.settings_theme_light),
                            stringResource(R.string.settings_theme_dark),
                        ),
                        selectedIndex = settings.themeMode.ordinal,
                        onSelect = { index ->
                            onThemeChange(ThemeMode.entries[index.coerceIn(ThemeMode.entries.indices)])
                        },
                        containerColor = MaterialTheme.colorScheme.surface,
                        selectedColor = MaterialTheme.colorScheme.primaryContainer,
                        selectedContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        textStyle = MaterialTheme.typography.labelLarge.copy(
                            fontSize = 16.sp,
                            lineHeight = 22.sp,
                        ),
                        modifier = Modifier.padding(horizontal = Spacing.md, vertical = Spacing.md),
                    )
                }
            }

            // ---------------------------------------------------------- 玻璃游乐场
            item(key = "glass-header") {
                SettingsSectionHeader(stringResource(R.string.settings_glass))
            }
            item(key = "glass-card") {
                SettingsCard {
                    SettingsNavigationRow(
                        title = stringResource(R.string.action_glass_playground),
                        summary = stringResource(R.string.settings_glass_playground_summary),
                        onClick = onOpenGlassPlayground,
                    )
                }
            }

            // ---------------------------------------------------------- 系统
            item(key = "system-header") {
                SettingsSectionHeader(stringResource(R.string.settings_system))
            }
            item(key = "system-card") {
                SettingsCard {
                    SettingsSwitchRow(
                        title = stringResource(R.string.settings_predictive_back),
                        summary = stringResource(R.string.settings_predictive_back_summary),
                        checked = settings.predictiveBackEnabled,
                        onCheckedChange = onPredictiveBackChange,
                    )
                }
            }

            // ---------------------------------------------------------- 下载
            item(key = "download-header") {
                SettingsSectionHeader(stringResource(R.string.settings_download))
            }
            item(key = "download-card") {
                SettingsCard {
                    SettingsLabel(
                        title = stringResource(R.string.settings_default_quality),
                        summary = stringResource(R.string.settings_default_quality_summary),
                    )
                    SegmentedToggle(
                        options = listOf(
                            stringResource(R.string.quality_best),
                            stringResource(R.string.quality_1080),
                            stringResource(R.string.quality_720),
                            stringResource(R.string.quality_480),
                        ),
                        selectedIndex = settings.defaultQuality.ordinal,
                        onSelect = { index ->
                            onQualityChange(
                                QualityPreference.entries[index.coerceIn(QualityPreference.entries.indices)],
                            )
                        },
                        containerColor = MaterialTheme.colorScheme.surface,
                        selectedColor = MaterialTheme.colorScheme.primaryContainer,
                        selectedContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        textStyle = MaterialTheme.typography.labelLarge.copy(
                            fontSize = 16.sp,
                            lineHeight = 22.sp,
                        ),
                        modifier = Modifier.padding(horizontal = Spacing.md, vertical = Spacing.sm),
                    )
                    Spacer(Modifier.height(Spacing.sm))
                    SettingsLabel(
                        title = stringResource(R.string.settings_default_format),
                        summary = stringResource(R.string.settings_default_format_summary),
                    )
                    SegmentedToggle(
                        options = listOf(
                            stringResource(R.string.format_video_audio),
                            stringResource(R.string.format_video_only),
                            stringResource(R.string.format_audio_only),
                        ),
                        selectedIndex = settings.defaultFormat.ordinal,
                        onSelect = { index ->
                            onFormatChange(
                                DownloadFormat.entries[index.coerceIn(DownloadFormat.entries.indices)],
                            )
                        },
                        containerColor = MaterialTheme.colorScheme.surface,
                        selectedColor = MaterialTheme.colorScheme.primaryContainer,
                        selectedContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        textStyle = MaterialTheme.typography.labelLarge.copy(
                            fontSize = 16.sp,
                            lineHeight = 22.sp,
                        ),
                        modifier = Modifier.padding(horizontal = Spacing.md, vertical = Spacing.sm),
                    )
                    Spacer(Modifier.height(Spacing.sm))
                }
            }

            // ---------------------------------------------------------- 解析引擎
            item(key = "engine-header") {
                SettingsSectionHeader(stringResource(R.string.settings_engine))
            }
            item(key = "engine-card") {
                SettingsCard {
                    SettingsLabel(
                        title = stringResource(R.string.settings_engine_version),
                        summary = engineVersion ?: stringResource(R.string.settings_engine_not_installed),
                    )
                    Spacer(Modifier.height(Spacing.sm))
                    SettingsSwitchRow(
                        title = stringResource(R.string.settings_auto_update),
                        summary = stringResource(R.string.settings_auto_update_summary),
                        checked = settings.autoEngineUpdateEnabled,
                        onCheckedChange = onAutoUpdateChange,
                    )
                    Spacer(Modifier.height(Spacing.sm))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = Spacing.md, vertical = Spacing.sm),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                    ) {
                        SecondaryActionButton(
                            text = stringResource(R.string.settings_check_update),
                            onClick = onCheckUpdate,
                            modifier = Modifier.weight(1f),
                        )
                        if (engineUpdateAvailable) {
                            PrimaryActionButton(
                                text = stringResource(R.string.settings_update_now),
                                onClick = onInstallUpdate,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }

            // ---------------------------------------------------------- 网络诊断
            item(key = "network-header") {
                SettingsSectionHeader(stringResource(R.string.settings_network))
            }
            item(key = "network-card") {
                SettingsCard {
                    SettingsLabel(
                        title = stringResource(R.string.settings_network_title),
                        summary = if (networkStatus == null) {
                            stringResource(R.string.settings_network_checking)
                        } else if (networkStatus.proxied) {
                            stringResource(
                                R.string.settings_network_via_vpn,
                                networkStatus.transport,
                                networkStatus.dnsServers.joinToString("、"),
                            )
                        } else {
                            stringResource(
                                R.string.settings_network_not_vpn,
                                networkStatus.transport,
                            )
                        },
                    )
                    if (networkStatus != null && networkStatus.resolvedYoutubeIps.isNotEmpty()) {
                        SettingsLabel(
                            title = stringResource(R.string.settings_network_dns_title),
                            summary = stringResource(
                                R.string.settings_network_dns_detail,
                                networkStatus.resolvedYoutubeIps.joinToString("、"),
                            ),
                        )
                    }
                    // ★ 解析模式：匿名 / 登录态。这两种模式能用的客户端、
                    //   下载要带的头、给的提示全都不一样 ⇒ 必须让用户一眼看到。
                    SettingsLabel(
                        title = stringResource(R.string.settings_session_mode_title),
                        summary = stringResource(
                            if (currentSession == SessionMode.AUTHENTICATED) {
                                R.string.settings_session_mode_authed
                            } else {
                                R.string.settings_session_mode_anon
                            },
                        ),
                    )
                    // ★★★ 出口 IP：这是判断「能不能过 YouTube 风控」最直接的依据 ★★★
                    //   机房 IP 必被拦 —— 让用户看见自己的出口落在哪儿，
                    //   比让他反复重试、反复怀疑 App 有 bug 有用得多。
                    SettingsLabel(
                        title = stringResource(R.string.settings_egress_title),
                        summary = when {
                            egressInfo == null -> stringResource(R.string.settings_egress_unknown)
                            else -> buildString {
                                append(egressInfo.ip)
                                append(" · ")
                                append(egressInfo.summary)
                                if (egressInfo.org.isNotBlank()) {
                                    append(" · ")
                                    append(egressInfo.org)
                                }
                                if (egressInfo.looksLikeDatacenter) {
                                    append("\n")
                                    append(stringResource(R.string.settings_egress_datacenter))
                                }
                            }
                        },
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = Spacing.md, vertical = Spacing.sm),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                    ) {
                        SecondaryActionButton(
                            text = stringResource(R.string.settings_network_recheck),
                            onClick = onRefreshNetwork,
                            modifier = Modifier.weight(1f),
                        )
                        SecondaryActionButton(
                            text = stringResource(R.string.settings_egress_check),
                            onClick = onProbeEgress,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            // ---------------------------------------------------------- 登录凭据
            item(key = "cookies-header") {
                SettingsSectionHeader(stringResource(R.string.settings_cookies))
            }
            item(key = "cookies-card") {
                SettingsCard {
                    // ★★ 首选路径：在 App 里直接登录。
                    //   「导入 cookies.txt」要用户去浏览器装扩展、导出、再找文件，
                    //   门槛高、失败率高（很多人导出来的还不是登录态）。
                    SettingsLabel(
                        title = stringResource(R.string.settings_cookies_sign_in),
                        summary = stringResource(R.string.settings_cookies_sign_in_summary),
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = Spacing.md, vertical = Spacing.sm),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                    ) {
                        PrimaryActionButton(
                            text = stringResource(R.string.action_sign_in),
                            onClick = onSignInCookies,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    SettingsLabel(
                        title = stringResource(R.string.settings_cookies_title),
                        summary = if (cookieStatus != null) {
                            stringResource(
                                R.string.settings_cookies_summary_imported,
                                Formatters.formatBytes(cookieStatus.sizeBytes),
                                Formatters.formatDateTime(cookieStatus.modifiedAt),
                            )
                        } else {
                            stringResource(R.string.settings_cookies_summary_missing)
                        },
                    )
                    // 登录态体检：直接告诉用户「导入了但没登录」这种最常见的坑
                    if (cookieReport != null && cookieReport.imported) {
                        SettingsLabel(
                            title = if (cookieReport.authenticated) {
                                stringResource(R.string.settings_cookies_auth_ok)
                            } else {
                                stringResource(
                                    R.string.settings_cookies_auth_missing,
                                    cookieReport.missingAuthCookies.joinToString("、"),
                                )
                            },
                            summary = stringResource(
                                R.string.settings_cookies_auth_detail,
                                cookieReport.youtubeCookieCount,
                                cookieReport.expiredCount,
                            ),
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = Spacing.md, vertical = Spacing.sm),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                    ) {
                        PrimaryActionButton(
                            text = stringResource(
                                if (cookieStatus != null) {
                                    R.string.settings_cookies_replace
                                } else {
                                    R.string.settings_cookies_import
                                },
                            ),
                            onClick = { cookiePicker.launch(arrayOf("*/*")) },
                            modifier = Modifier.weight(1f),
                        )
                        if (cookieStatus != null) {
                            SecondaryActionButton(
                                text = stringResource(R.string.settings_cookies_clear),
                                onClick = onClearCookies,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    // ★ 怎么拿到 cookies.txt：这是「没 cookies 就解析不了」最常被问的问题，
                    //   直接把步骤写在脸上，别让用户自己猜。
                    SettingsLabel(
                        title = stringResource(R.string.settings_cookies_export_guide_title),
                        summary = stringResource(R.string.settings_cookies_export_guide),
                    )
                }
            }

            // ---------------------------------------------------------- 进阶
            item(key = "po-token-header") {
                SettingsSectionHeader(stringResource(R.string.settings_po_token))
            }
            item(key = "po-token-card") {
                SettingsCard {
                    SettingsLabel(
                        title = stringResource(R.string.settings_po_token_title),
                        summary = stringResource(R.string.settings_po_token_summary),
                    )
                    OutlinedTextField(
                        value = poTokenInput,
                        onValueChange = { poTokenInput = it },
                        label = { Text(stringResource(R.string.settings_po_token_hint)) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = Spacing.md, vertical = Spacing.sm),
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = Spacing.md, vertical = Spacing.sm),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                    ) {
                        PrimaryActionButton(
                            text = stringResource(R.string.settings_po_token_save),
                            onClick = { onPoTokenChange(poTokenInput) },
                            modifier = Modifier.weight(1f),
                        )
                        if (settings.poToken.isNotEmpty()) {
                            SecondaryActionButton(
                                text = stringResource(R.string.settings_cookies_clear),
                                onClick = {
                                    poTokenInput = ""
                                    onPoTokenChange("")
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }

            // ---------------------------------------------------------- 工具
            item(key = "tools-header") {
                SettingsSectionHeader(stringResource(R.string.settings_tools))
            }
            item(key = "tools-card") {
                SettingsCard {
                    SettingsNavigationRow(
                        title = stringResource(R.string.action_format_converter),
                        summary = stringResource(R.string.settings_format_converter_summary),
                        onClick = onOpenFormatConverter,
                    )
                }
            }

            // ---------------------------------------------------------- 关于
            item(key = "about-header") {
                SettingsSectionHeader(stringResource(R.string.settings_about))
            }
            item(key = "about-card") {
                SettingsCard {
                    SettingsNavigationRow(
                        title = stringResource(R.string.action_about),
                        summary = stringResource(R.string.app_version_label),
                        onClick = onOpenAbout,
                    )
                }
            }
        }
    }
}

/**
 * 一级分类标题：Primary 色 + 加粗 + 下方淡分割线。
 */
@Composable
private fun SettingsSectionHeader(title: String) {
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

/**
 * 分组容器：极淡 surfaceVariant 底 + 16dp 圆角。
 */
@Composable
private fun SettingsCard(content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = Spacing.md)
            .clip(RoundedCornerShape(Radius.lg))
            .background(MaterialTheme.colorScheme.surfaceVariant),
        content = content,
    )
}

/** 标题 + 副文本（副文本用于解释该项）。 */
@Composable
private fun SettingsLabel(title: String, summary: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = Spacing.lg, end = Spacing.lg, top = Spacing.lg, bottom = Spacing.sm),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium.copy(
                fontSize = 19.sp,
                lineHeight = 26.sp,
            ),
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(Spacing.xs))
        Text(
            text = summary,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontSize = 16.sp,
                lineHeight = 23.sp,
            ),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** 开关行：整行可点，触控区足够。 */
@Composable
private fun SettingsSwitchRow(
    title: String,
    summary: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .vivoClickable { onCheckedChange(!checked) }
            .padding(horizontal = Spacing.lg, vertical = Spacing.lg),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 19.sp,
                    lineHeight = 26.sp,
                ),
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(Spacing.xs))
            Text(
                text = summary,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 16.sp,
                    lineHeight = 23.sp,
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(Spacing.md))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
        )
    }
}

/** 可点击跳转行。 */
@Composable
private fun SettingsNavigationRow(
    title: String,
    summary: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .vivoClickable(onClick = onClick)
            .padding(horizontal = Spacing.lg, vertical = Spacing.lg),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 19.sp,
                    lineHeight = 26.sp,
                ),
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(Spacing.xs))
            Text(
                text = summary,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 16.sp,
                    lineHeight = 23.sp,
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(Spacing.md))
        Icon(
            imageVector = Icons.Outlined.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
