package com.ytdown.app.ui.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ytdown.app.BuildConfig
import com.ytdown.app.R
import com.ytdown.app.ui.components.PagePresence
import com.ytdown.app.ui.components.TopBarIconButton
import com.ytdown.app.ui.components.YTDownTopBar
import com.ytdown.app.ui.components.cardSurface
import com.ytdown.app.ui.theme.LocalYtExtendedColors
import com.ytdown.app.ui.theme.Spacing

/**
 * 关于页：版本号、引擎信息与许可说明。
 */
@Composable
fun AboutScreen(
    engineVersion: String?,
    onBack: () -> Unit,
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
            title = stringResource(R.string.action_about),
            navigationIcon = {
                TopBarIconButton(
                    icon = Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = stringResource(R.string.action_back),
                    onClick = onBack,
                )
            },
        )

        Column(modifier = Modifier.padding(horizontal = Spacing.lg)) {
            Spacer(Modifier.height(Spacing.md))
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(Spacing.xs))
            Text(
                text = stringResource(
                    R.string.about_version,
                    BuildConfig.VERSION_NAME,
                    BuildConfig.VERSION_CODE,
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = LocalYtExtendedColors.current.tertiaryText,
                modifier = Modifier.padding(vertical = Spacing.md),
            )

            Spacer(Modifier.height(Spacing.xl))
            Text(
                text = stringResource(R.string.about_description),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )

            Spacer(Modifier.height(Spacing.xl))
            InfoLine(
                label = stringResource(R.string.settings_engine_version),
                value = engineVersion ?: stringResource(R.string.settings_engine_not_installed),
            )
            Spacer(Modifier.height(Spacing.sm))
            InfoLine(
                label = stringResource(R.string.about_min_sdk),
                value = stringResource(R.string.about_min_sdk_value),
            )
            Spacer(Modifier.height(Spacing.sm))
            InfoLine(
                label = stringResource(R.string.about_locales),
                value = stringResource(R.string.about_locales_value),
            )

            Spacer(Modifier.height(Spacing.xl))
            Text(
                text = stringResource(R.string.about_license_header),
                style = MaterialTheme.typography.labelMedium,
                color = LocalYtExtendedColors.current.tertiaryText,
            )
            Spacer(Modifier.height(Spacing.sm))
            Text(
                text = stringResource(R.string.about_license_body),
                style = MaterialTheme.typography.bodySmall,
                color = LocalYtExtendedColors.current.tertiaryText,
            )
        }
    }
}

@Composable
private fun InfoLine(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(Spacing.md))
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}
