package com.ytdown.app.data.resolver

import android.content.Context
import com.ytdown.app.data.engine.EngineManager
import com.ytdown.app.data.model.DownloadFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * 通过外部解析引擎换取直链。
 *
 * 实现要点：
 * 1. 引擎以 `--dump-single-json` 运行，**只输出元信息与直链**，不下载任何媒体；
 * 2. 引擎进程执行完立即退出，随后由原生 OkHttp 负责真正的字节下载；
 * 3. 引擎二进制位于应用私有目录，APK 内不携带解释器。
 *
 * @deprecated **已废弃，当前不再被使用。**
 *   引擎已改为随 APK 内置（`io.github.deniscerri.youtubedl-android`），
 *   解析走 [YtDlpVideoResolver]。本类依赖「运行时下载一个独立可执行文件」的旧模型，
 *   而 [com.ytdown.app.data.engine.EngineManager.binaryFile] 现在指向的是内置的
 *   **Python 脚本**（需要 Python 运行时才能执行），因此本类的执行方式已不再成立。
 *   保留文件仅作历史参考，待确认后删除。
 */
class EngineBinaryResolver(
    private val context: Context,
    private val engineManager: EngineManager,
) : VideoResolver {

    override val id: String = "engine-binary"

    override suspend fun resolve(sourceUrl: String, request: ResolveRequest): ResolvedStream =
        withContext(Dispatchers.IO) {
            val binary = engineManager.binaryFile
            if (!binary.exists() || binary.length() == 0L) {
                throw ResolverException(ResolverError.ENGINE_MISSING)
            }
            if (!sourceUrl.startsWith("http://") && !sourceUrl.startsWith("https://")) {
                throw ResolverException(ResolverError.INVALID_URL, sourceUrl)
            }

            val command = buildList {
                add(binary.absolutePath)
                add("--no-playlist")
                add("--no-warnings")
                add("--no-progress")
                add("--dump-single-json")
                add("--user-agent")
                add(USER_AGENT)
                add(sourceUrl)
            }

            val process = ProcessBuilder(command)
                .redirectErrorStream(true)
                .start()

            val output = process.inputStream.bufferedReader().use { reader -> reader.readText() }
            val exitCode = process.waitFor()
            if (exitCode != 0) {
                throw ResolverException(ResolverError.ENGINE_FAILED, output.take(300).trim())
            }

            val json = runCatching { JSONObject(output) }
                .getOrElse { throw ResolverException(ResolverError.ENGINE_FAILED, it.message) }

            val formats = json.optJSONArray("formats")
                ?: throw ResolverException(ResolverError.NO_STREAM)

            val videoOnly = mutableListOf<JSONObject>()
            val progressive = mutableListOf<JSONObject>()
            val audioOnly = mutableListOf<JSONObject>()

            for (index in 0 until formats.length()) {
                val format = formats.optJSONObject(index) ?: continue
                if (format.optString("url").isEmpty()) continue
                val extension = format.optString("ext")
                if (extension in EXCLUDED_EXTENSIONS) continue
                val hasVideo = format.optString("vcodec").let { it.isNotEmpty() && it != "none" }
                val hasAudio = format.optString("acodec").let { it.isNotEmpty() && it != "none" }
                when {
                    hasVideo && !hasAudio -> videoOnly += format
                    hasVideo && hasAudio -> progressive += format
                    !hasVideo && hasAudio -> audioOnly += format
                }
            }

            val wantsVideo = request.format != DownloadFormat.AUDIO_ONLY
            val wantsAudio = request.format != DownloadFormat.VIDEO_ONLY

            val videoFormat = if (wantsVideo) selectVideo(videoOnly, progressive, request) else null
            val audioFormat = if (wantsAudio && videoFormat == null) {
                selectAudio(audioOnly)
            } else {
                null
            }

            if (videoFormat == null && audioFormat == null) {
                throw ResolverException(ResolverError.NO_STREAM)
            }

            val embedded = videoFormat != null && audioFormat == null

            ResolvedStream(
                title = json.optString("title").ifEmpty { json.optString("id") },
                author = json.optString("uploader").ifEmpty { json.optString("channel") },
                durationSeconds = json.optLong("duration", 0L),
                thumbnailUrl = json.optString("thumbnail").takeIf { it.isNotEmpty() },
                videoUrl = videoFormat?.optString("url")?.takeIf { it.isNotEmpty() },
                audioUrl = audioFormat?.optString("url")?.takeIf { it.isNotEmpty() },
                videoContainer = videoFormat?.optString("ext")?.ifEmpty { "mp4" } ?: "mp4",
                audioContainer = audioFormat?.optString("ext")?.ifEmpty { "m4a" } ?: "m4a",
                audioEmbedded = embedded,
            )
        }

    private fun selectVideo(
        videoOnly: List<JSONObject>,
        progressive: List<JSONObject>,
        request: ResolveRequest,
    ): JSONObject? {
        val maxHeight = request.quality.maxHeight
        val pool = if (videoOnly.isNotEmpty()) videoOnly else progressive
        if (pool.isEmpty()) return null
        val withinLimit = pool.filter { maxHeight == null || it.optInt("height", 0) <= maxHeight }
        return if (withinLimit.isNotEmpty()) {
            withinLimit.maxByOrNull { it.optInt("height", 0) }
        } else {
            // 全部高于画质上限时，退而取最低的一档，保证不违背用户偏好。
            pool.minByOrNull { it.optInt("height", 0) }
        }
    }

    private fun selectAudio(audioOnly: List<JSONObject>): JSONObject? {
        if (audioOnly.isEmpty()) return null
        return audioOnly.sortedWith(
            compareByDescending<JSONObject> { it.optString("ext") in PREFERRED_AUDIO_EXTENSIONS }
                .thenByDescending { it.optDouble("abr", 0.0) }
                .thenByDescending { it.optDouble("tbr", 0.0) },
        ).firstOrNull()
    }

    companion object {
        const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/125.0.0.0 Safari/537.36"

        private val EXCLUDED_EXTENSIONS = setOf("mhtml", "sb0", "sb1", "sb2", "sb3", "json")
        private val PREFERRED_AUDIO_EXTENSIONS = setOf("m4a", "mp4", "m4b")
    }
}
