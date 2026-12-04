package com.ytdown.app.ui.components

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.res.stringResource
import com.ytdown.app.R
import com.ytdown.app.ui.theme.Motion
import com.ytdown.app.ui.theme.Spacing

/**
 * 可折叠长文本。
 *
 * 默认限制行数并显示「展开」，展开后显示「收起」。
 * 折叠状态的高度是确定的，因此不会把页面底部操作区顶走。
 */
@Composable
fun ExpandableText(
    text: String,
    modifier: Modifier = Modifier,
    maxLines: Int = 3,
    style: TextStyle = MaterialTheme.typography.bodyLarge,
    color: Color = MaterialTheme.colorScheme.onSurface,
) {
    var expanded by remember { mutableStateOf(false) }
    var overflowing by remember { mutableStateOf(false) }

    Column(modifier = modifier) {
        Text(
            text = text,
            style = style,
            color = color,
            maxLines = if (expanded) Int.MAX_VALUE else maxLines,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { result ->
                if (!expanded) overflowing = result.hasVisualOverflow
            },
            modifier = Modifier.animateContentSize(
                animationSpec = tween(durationMillis = Motion.NORMAL, easing = Motion.easing),
            ),
        )
        if (overflowing) {
            Spacer(Modifier.height(Spacing.xs))
            Text(
                text = stringResource(if (expanded) R.string.action_collapse else R.string.action_expand),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .vivoClickable { expanded = !expanded }
                    .padding(vertical = Spacing.xs),
            )
        }
    }
}
