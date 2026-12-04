package com.ytdown.app.data.local

import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import android.util.Log
import com.yausername.ffmpeg.FFmpeg
import com.ytdown.app.core.MediaStorePublisher
import com.ytdown.app.data.model.ConvertTarget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * FFmpeg 格式转换器。
 *
 * 流程（严格按 FFmpeg 的能力边界来）：
 * 1. 用户选的 `content://` Uri → **复制到应用私有缓存**（FFmpeg 是 C 程序，只认真实路径）；
 * 2. `libffprobe.so` 读时长 → 用于算真实百分比；
 * 3. 先试 **`-c copy` 无损封装**（同编码换容器时秒级完成）；
 * 4. copy 失败（编码与目标容器不兼容）→ 回退**重编码**；
 * 5. 成品经 [MediaStorePublisher] 落到公共目录（视频 → Movies/YTDown/Converted，
 *    音频 → Music/YTDown/Converted）；
 * 6. 私有缓存里的临时文件**用完即删**。
 *
 * ⚠️ 跑 ffmpeg 必须带 `LD_LIBRARY_PATH`，且**python 目录排在前面**：
 * `librubberband.so` 依赖的 `libc++_shared.so` 只存在于 Python 运行时里，
 * ffmpeg 制品里没有 —— 少了它，进程会直接
 * `CANNOT LINK EXECUTABLE ... library "libc++_shared.so" not found`。
 */
class FormatConverter(
    private val context: Context,
    private val ffmpegBinary: File,
    private val ffprobeBinary: File,
    private val ffmpegLibraryDir: File,
    private val pythonLibraryDir: File,
) {

    /**
     * 执行一次转换。
     *
     * @param onProgress 0f..1f 的进度（来自 ffmpeg 的 `-progress` 输出）
     * @return 成功时返回公共媒体库里的 content Uri
     */
    suspend fun convert(
        source: Uri,
        target: ConvertTarget,
        onProgress: (Float) -> Unit,
    ): Result<String> = withContext(Dispatchers.IO) {
        var workDir: File? = null
        try {
            if (!ffmpegBinary.exists()) error("ffmpeg 可执行文件不存在：${ffmpegBinary.absolutePath}")

            // 解压 ffmpeg 的动态库（幂等：库内部有版本判断）
            runCatching { FFmpeg.getInstance().init(context) }
                .onFailure { Log.w(TAG, "ffmpeg 运行时初始化失败", it) }

            // ① 复制到私有缓存
            val work = File(context.cacheDir, "converter/${System.currentTimeMillis()}")
            if (!work.mkdirs()) error("无法创建临时目录")
            workDir = work
            val input = File(work, "source${extensionOf(source)}")
            context.contentResolver.openInputStream(source)?.use { inputStream ->
                input.outputStream().use { output -> inputStream.copyTo(output) }
            } ?: error("无法读取所选文件")
            if (input.length() <= 0L) error("所选文件是空的")

            // ② 探测源文件（时长用于算进度；有没有视频流决定转码参数）
            val probe = probeInfo(input)

            // ③ 先无损封装，失败再重编码
            val output = File(work, "out.${target.extension}")
            val ok = runFfmpeg(
                args = listOf("-y", "-i", input.absolutePath, "-c", "copy", output.absolutePath),
                workDir = work,
                duration = probe.duration,
                onProgress = onProgress,
            ) || runFfmpeg(
                args = transcodeArgs(target, input, output, probe.hasVideo),
                workDir = work,
                duration = probe.duration,
                onProgress = onProgress,
            )
            if (!ok || !output.exists() || output.length() <= 0L) error("FFmpeg 转换失败")

            // ④ 发布到公共媒体库
            val displayName = "${baseNameOf(source)}.${target.extension}"
            val uri = MediaStorePublisher.publish(
                context = context,
                source = output,
                displayName = displayName,
                audioOnly = target.isAudio,
                subDir = "Converted",
            ) ?: error("写入公共目录失败")

            Log.i(TAG, "转换完成：$displayName → $uri")
            Result.success(uri.toString())
        } catch (error: Exception) {
            Log.e(TAG, "格式转换失败", error)
            Result.failure(error)
        } finally {
            // 私有缓存里的临时文件（含源文件副本）一律清掉
            workDir?.deleteRecursively()
        }
    }

    /**
     * 重编码参数（`-c copy` 失败时兜底）。
     *
     * 编码器都是 ffmpeg 制品里现成的：`libx264`（视频）、`libmp3lame`（MP3）。
     *
     * ⚠️ 源文件没有视频流时**不能**带 `-c:v libx264`，否则 ffmpeg 直接报错。
     */
    private fun transcodeArgs(
        target: ConvertTarget,
        input: File,
        output: File,
        hasVideo: Boolean,
    ): List<String> = when (target) {
        ConvertTarget.MP4, ConvertTarget.MKV -> if (hasVideo) {
            listOf(
                "-y", "-i", input.absolutePath,
                "-c:v", "libx264", "-crf", "20", "-preset", "veryfast",
                "-c:a", "aac", "-b:a", "192k",
                output.absolutePath,
            )
        } else {
            // 纯音频源：只转音频轨
            listOf(
                "-y", "-i", input.absolutePath,
                "-vn", "-c:a", "aac", "-b:a", "192k",
                output.absolutePath,
            )
        }

        ConvertTarget.MP3 -> listOf(
            "-y", "-i", input.absolutePath,
            "-vn", "-c:a", "libmp3lame", "-q:a", "2",
            output.absolutePath,
        )

        ConvertTarget.M4A -> listOf(
            "-y", "-i", input.absolutePath,
            "-vn", "-c:a", "aac", "-b:a", "192k",
            output.absolutePath,
        )
    }

    /**
     * 跑一次 ffmpeg。
     *
     * 用 `-progress pipe:1` 把进度打到 stdout（`out_time_us=…`），
     * 正常日志走 stderr 落文件 —— 两边互不干扰，也不用开线程去读两条流。
     *
     * @return 退出码是否为 0
     */
    private fun runFfmpeg(
        args: List<String>,
        workDir: File,
        duration: Double,
        onProgress: (Float) -> Unit,
    ): Boolean {
        val errorFile = File(workDir, "ffmpeg-${System.nanoTime()}.err")
        val command = buildList {
            addAll(args)
            add("-progress")
            add("pipe:1")
        }
        val process = ProcessBuilder(command).apply {
            environment()["LD_LIBRARY_PATH"] =
                "${pythonLibraryDir.absolutePath}:${ffmpegLibraryDir.absolutePath}"
            environment()["PATH"] =
                "${System.getenv("PATH")}:${ffmpegBinary.parentFile?.absolutePath.orEmpty()}"
            redirectError(errorFile)
        }.start()

        process.inputStream.bufferedReader().use { reader ->
            reader.forEachLine { line ->
                if (line.startsWith("out_time_us=")) {
                    val micros = line.removePrefix("out_time_us=").trim().toLongOrNull() ?: 0L
                    if (duration > 0.0) {
                        val ratio = (micros / 1_000_000.0) / duration
                        onProgress(ratio.coerceIn(0.0, 1.0).toFloat())
                    }
                }
            }
        }
        val exitCode = process.waitFor()
        if (exitCode != 0) {
            Log.w(TAG, "ffmpeg 退出码 $exitCode：${errorFile.readText().take(300)}")
            return false
        }
        onProgress(1f)
        return true
    }

    /** 源文件的探测结果。 */
    private data class ProbeInfo(
        /** 时长（秒）；读不到为 0。 */
        val duration: Double,
        /** 是否含视频流。 */
        val hasVideo: Boolean,
    )

    /**
     * 用 libffprobe 探测源文件：时长 + 有没有视频流。
     *
     * 时长用来算真实百分比；有没有视频流决定转码参数里能不能带 `-c:v`。
     */
    private fun probeInfo(input: File): ProbeInfo {
        if (!ffprobeBinary.exists()) return ProbeInfo(0.0, false)
        val duration = probeValue(
            listOf(
                "-v", "error",
                "-show_entries", "format=duration",
                "-of", "default=noprint_wrappers=1:nokey=1",
                input.absolutePath,
            )
        ).toDoubleOrNull() ?: 0.0
        val hasVideo = probeValue(
            listOf(
                "-v", "error",
                "-select_streams", "v",
                "-show_entries", "stream=codec_type",
                "-of", "csv=p=0",
                input.absolutePath,
            )
        ).contains("video")
        return ProbeInfo(duration, hasVideo)
    }

    /** 跑一次 libffprobe，取 stdout 的第一行。 */
    private fun probeValue(args: List<String>): String {
        val process = ProcessBuilder(
            listOf(ffprobeBinary.absolutePath) + args
        ).apply {
            environment()["LD_LIBRARY_PATH"] =
                "${pythonLibraryDir.absolutePath}:${ffmpegLibraryDir.absolutePath}"
            redirectErrorStream(true)
        }.start()
        val text = process.inputStream.bufferedReader().use { it.readText() }
        process.waitFor(30, TimeUnit.SECONDS)
        return text.lineSequence().firstOrNull { it.isNotBlank() }?.trim().orEmpty()
    }

    /** 源文件扩展名（含点），决定 ffmpeg 怎么解封装。 */
    private fun extensionOf(uri: Uri): String {
        val name = queryDisplayName(uri).substringAfterLast('.', "")
        return if (name.isEmpty()) "" else ".$name"
    }

    /** 源文件主名（不含扩展名），用作成品文件名。 */
    private fun baseNameOf(uri: Uri): String {
        val name = queryDisplayName(uri).substringBeforeLast('.', queryDisplayName(uri))
        return name.ifBlank { "converted" }
    }

    private fun queryDisplayName(uri: Uri): String =
        runCatching {
            context.contentResolver
                .query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
        }.getOrNull()
            ?: uri.lastPathSegment?.substringAfterLast('/')
            ?: "media"

    private companion object {
        const val TAG = "YTDown.Converter"
    }
}
