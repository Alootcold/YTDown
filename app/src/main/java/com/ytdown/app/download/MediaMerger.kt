package com.ytdown.app.download

import android.content.Context
import android.util.Log
import com.yausername.ffmpeg.FFmpeg
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 音视频合并策略。
 *
 * 合并失败时**保留「视频 + 音频」两个文件**，这是有意的降级：
 * 宁可多一个文件，也不让下载任务前功尽弃。
 */
interface MediaMerger {
    /**
     * @return 合并后的文件；返回 null 表示无法合并，调用方应保留分片文件。
     */
    suspend fun merge(video: File, audio: File, target: File): File?
}

/**
 * 使用内置 ffmpeg 的无转码合并（`-c copy`），不重新编码，秒级完成。
 *
 * ⚠️ **两个必须做对的细节**（都是实测踩出来的）：
 *
 * 1. **必须带 `LD_LIBRARY_PATH`**。ffmpeg 的可执行文件是 `nativeLibraryDir/libffmpeg.so`
 *    （ffmpeg 制品把二进制塞在 .so 里），它依赖解压出来的动态库
 *    （`libavdevice.so.61`、`libavformat.so.61` …，在 `packages/ffmpeg/usr/lib`）。
 *    不带就会直接起不来：
 *    `CANNOT LINK EXECUTABLE ... library "libavdevice.so.61" not found`
 *
 * 2. **python 目录必须排在 ffmpeg 目录前面**。`librubberband.so` 依赖
 *    `libc++_shared.so`，而这个文件只存在于 **Python 运行时**里
 *    （`packages/python/usr/lib`），ffmpeg 制品里没有。
 *    与库内部给 yt-dlp 设的 `LD_LIBRARY_PATH` 顺序保持一致。
 */
class FfmpegMediaMerger(
    private val context: Context,
    private val binary: File,
    private val libraryDir: File,
    private val pythonLibraryDir: File,
) : MediaMerger {

    override suspend fun merge(video: File, audio: File, target: File): File? =
        withContext(Dispatchers.IO) {
            if (!binary.exists()) {
                Log.w(TAG, "ffmpeg 可执行文件不存在：${binary.absolutePath}")
                return@withContext null
            }
            if (!video.exists() || !audio.exists()) return@withContext null

            // 解压 ffmpeg 的动态库（幂等：库内部有版本判断）
            try {
                FFmpeg.getInstance().init(context)
            } catch (error: Exception) {
                Log.e(TAG, "ffmpeg 运行时初始化失败", error)
                return@withContext null
            }
            if (!libraryDir.isDirectory) {
                Log.w(TAG, "ffmpeg 动态库目录不存在：${libraryDir.absolutePath}")
                return@withContext null
            }

            // 首选目标容器（.mp4）；失败再退到 .mkv（yt-dlp 官方推荐格式）
            runMerge(video, audio, target)?.let { return@withContext it }
            val fallback = File(target.parentFile, "${target.nameWithoutExtension}.mkv")
            if (fallback.absolutePath == target.absolutePath) return@withContext null
            Log.w(TAG, "${target.extension} 封装失败，退回 ${fallback.extension}")
            runMerge(video, audio, fallback)
        }

    /** 执行一次 `-c copy` 合并，成功返回产物文件。 */
    private fun runMerge(video: File, audio: File, target: File): File? {
        target.parentFile?.mkdirs()
        val process = ProcessBuilder(
            binary.absolutePath,
            "-y",
            "-i", video.absolutePath,
            "-i", audio.absolutePath,
            "-c", "copy",
            "-shortest",
            target.absolutePath,
        ).redirectErrorStream(true).apply {
            // ★ 关键：没有这一行，linker 找不到 libavdevice.so.61 / libc++_shared.so，进程根本起不来
            environment()["LD_LIBRARY_PATH"] =
                "${pythonLibraryDir.absolutePath}:${libraryDir.absolutePath}"
            environment()["PATH"] =
                "${System.getenv("PATH")}:${binary.parentFile?.absolutePath.orEmpty()}"
        }.start()

        val output = process.inputStream.bufferedReader().use { it.readText() }
        val exitCode = process.waitFor()
        if (exitCode != 0) {
            Log.e(TAG, "ffmpeg 合并失败 exit=$exitCode：${output.take(400)}")
            target.delete()
            return null
        }
        if (!target.exists() || target.length() <= 0L) {
            Log.e(TAG, "ffmpeg 没有产出文件：${output.take(200)}")
            return null
        }
        Log.i(TAG, "ffmpeg 合并完成：${target.name}（${target.length()} 字节）")
        return target
    }

    private companion object {
        const val TAG = "YTDown.Merge"
    }
}
