package com.ytdown.app.download

/**
 * 1 秒滑动窗口的瞬时速度计算。
 *
 * 规则（对应需求红线 4）：
 * - `speed = (当前已下载字节 - 1 秒前已下载字节) / 实际间隔`
 * - 第一次采样立刻返回 `0`，绝不做全程平均，也绝不延迟显示
 * - 采样窗口固定 1 秒，因此网速最多每秒刷新一次，UI 侧再用 `sample(500)` 节流
 */
class SpeedMeter(private val windowMillis: Long = DEFAULT_WINDOW_MILLIS) {

    private var sampleTimeMillis: Long = 0L
    private var sampleBytes: Long = 0L
    private var currentSpeed: Double = 0.0

    /**
     * 上报当前累计已下载字节，返回最新的瞬时速度（字节/秒）。
     */
    @Synchronized
    fun onBytes(totalBytes: Long, nowMillis: Long): Double {
        if (sampleTimeMillis == 0L) {
            sampleTimeMillis = nowMillis
            sampleBytes = totalBytes
            currentSpeed = 0.0
            return currentSpeed
        }
        val elapsed = nowMillis - sampleTimeMillis
        if (elapsed < windowMillis) return currentSpeed
        val delta = totalBytes - sampleBytes
        currentSpeed = if (delta <= 0L) 0.0 else delta * 1000.0 / elapsed.toDouble()
        sampleTimeMillis = nowMillis
        sampleBytes = totalBytes
        return currentSpeed
    }

    @Synchronized
    fun reset() {
        sampleTimeMillis = 0L
        sampleBytes = 0L
        currentSpeed = 0.0
    }

    companion object {
        const val DEFAULT_WINDOW_MILLIS = 1_000L
    }
}
