package com.ytdown.app.core

import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

/**
 * 数值格式化工具。所有与「单位」相关的文案由字符串资源提供，
 * 这里只负责数值本身，避免把语言相关的内容写死在代码里。
 */
object Formatters {

    private const val KB = 1024.0
    private const val MB = KB * 1024.0
    private const val GB = MB * 1024.0

    /** 12.4 MB / 918 KB / 2.1 GB */
    fun formatBytes(bytes: Long): String {
        if (bytes < 0L) return "—"
        val value = bytes.toDouble()
        return when {
            value >= GB -> "%.1f GB".format(Locale.US, value / GB)
            value >= MB -> "%.1f MB".format(Locale.US, value / MB)
            value >= KB -> "%.0f KB".format(Locale.US, value / KB)
            else -> "$bytes B"
        }
    }

    /** 3.1 MB/s */
    fun formatSpeed(bytesPerSecond: Double): String {
        if (bytesPerSecond <= 0.0) return "0 MB/s"
        return "${formatBytes(bytesPerSecond.toLong())}/s"
    }

    /** 08:12 / 1:02:03 */
    fun formatDuration(millis: Long): String {
        if (millis <= 0L) return "--:--"
        val totalSeconds = millis / 1000
        return formatDurationSeconds(totalSeconds)
    }

    /** 08:12 / 1:02:03 */
    fun formatDurationSeconds(seconds: Long): String {
        if (seconds <= 0L) return "--:--"
        val hours = seconds / 3600
        val minutes = (seconds % 3600) / 60
        val rest = seconds % 60
        return if (hours > 0) {
            "%d:%02d:%02d".format(Locale.US, hours, minutes, rest)
        } else {
            "%02d:%02d".format(Locale.US, minutes, rest)
        }
    }

    /** 1,234,567 */
    fun formatCount(count: Long): String {
        if (count <= 0L) return "0"
        return NumberFormat.getIntegerInstance().format(count)
    }

    /** 用于「剩余约 xx」这类模糊表达。 */
    fun formatEta(millis: Long?): String = millis?.let { formatDuration(it) } ?: "--:--"

    /** 百分比展示，保留一位小数。 */
    fun formatPercent(fraction: Float): String = "%.1f%%".format(Locale.US, fraction * 100f)

    /** 保留一位小数的数值（用于速度等）。 */
    fun formatDecimal(value: Double): String = "%.1f".format(Locale.US, abs(value))

    /** 本地化的日期时间。 */
    fun formatDateTime(timestamp: Long): String {
        if (timestamp <= 0L) return "—"
        val formatter = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
        return formatter.format(Date(timestamp))
    }
}
