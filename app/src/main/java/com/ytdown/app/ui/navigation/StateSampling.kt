package com.ytdown.app.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.sample

/**
 * 以 [intervalMillis] 为周期对状态流做采样节流。
 *
 * 下载进度每秒变化数次，但 UI 只需要 2Hz 的刷新率；
 * 节流放在数据进入 UI 的入口处，保证重组频率可控。
 */
@OptIn(FlowPreview::class)
@Composable
fun <T> collectSampled(
    flow: StateFlow<T>,
    intervalMillis: Long = 500L,
): T {
    val sampled: Flow<T> = remember(flow, intervalMillis) {
        flow.sample(intervalMillis).onStart { emit(flow.value) }
    }
    return sampled.collectAsStateWithLifecycle(initialValue = flow.value).value
}
