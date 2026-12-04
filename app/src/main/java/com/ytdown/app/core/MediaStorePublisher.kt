package com.ytdown.app.core

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 把下载好的成品写进**公共媒体库**（相册 / 音乐里能直接看到）。
 *
 * Android 10+ 的分区存储下，应用**不能**再拿 `File` 直接写公共目录 ——
 * 必须走 MediaStore：
 * - 视频 → `MediaStore.Video.Media.EXTERNAL_CONTENT_URI`，`RELATIVE_PATH = Movies/YTDown`
 * - 音频 → `MediaStore.Audio.Media.EXTERNAL_CONTENT_URI`，`RELATIVE_PATH = Music/YTDown`
 *
 * 全程**不需要任何存储权限** ✓（写入自己创建的文件，MediaStore 放行）。
 */
object MediaStorePublisher {

    /** 公共目录下的应用子目录名。 */
    const val FOLDER = "YTDown"

    /**
     * 把私有目录里的成品发布到公共媒体库。
     *
     * @param displayName 相册里显示的文件名（含后缀），如 "xxx.mp4"
     * @param audioOnly 是否纯音频（决定进 Music 还是 Movies）
     * @param subDir 子目录名（可选），如 "Converted" ⇒ `Movies/YTDown/Converted`
     * @return 媒体库里的 content Uri；失败返回 null
     */
    suspend fun publish(
        context: Context,
        source: File,
        displayName: String,
        audioOnly: Boolean,
        subDir: String? = null,
    ): Uri? = withContext(Dispatchers.IO) {
        if (!source.exists() || source.length() <= 0L) return@withContext null

        val resolver = context.contentResolver
        val collection = if (audioOnly) {
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        } else {
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        }
        val relativePath = buildString {
            append(if (audioOnly) Environment.DIRECTORY_MUSIC else Environment.DIRECTORY_MOVIES)
            append('/')
            append(FOLDER)
            if (!subDir.isNullOrEmpty()) {
                append('/')
                append(subDir)
            }
        }
        val mime = mimeOf(displayName, audioOnly)

        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            // 先挂起、写完再置 0 ⇒ 相册不会扫到半截文件
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }

        val uri = resolver.insert(collection, values)
        if (uri == null) {
            Log.w(TAG, "MediaStore insert 失败：$displayName")
            return@withContext null
        }
        try {
            resolver.openOutputStream(uri)?.use { output ->
                source.inputStream().use { input -> input.copyTo(output) }
            } ?: error("无法打开输出流")
            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            scanPublicFile(context, relativePath, displayName, mime)
            Log.i(TAG, "已发布到公共目录：$relativePath/$displayName")
            uri
        } catch (error: Exception) {
            Log.e(TAG, "发布到公共目录失败：$displayName", error)
            runCatching { resolver.delete(uri, null, null) }
            null
        }
    }

    /**
     * 删除成品。
     *
     * 公共媒体库里的文件用 ContentResolver 删；本地文件（发布失败的兜底）照旧。
     */
    suspend fun delete(context: Context, reference: String): Boolean = withContext(Dispatchers.IO) {
        if (reference.startsWith("content://")) {
            runCatching {
                context.contentResolver.delete(Uri.parse(reference), null, null) > 0
            }.getOrDefault(false)
        } else {
            val file = File(reference)
            !file.exists() || file.delete()
        }
    }

    /** 通知媒体扫描器（MediaStore 写入通常已自动登记，这里做一次兜底）。 */
    private fun scanPublicFile(
        context: Context,
        relativePath: String,
        displayName: String,
        mime: String,
    ) {
        @Suppress("DEPRECATION")
        val root = Environment.getExternalStorageDirectory()?.absolutePath ?: return
        // ⚠️ API 37 起 scanFile 的签名变成 4 参（监听器不再有 3 参重载），传 null 即可
        MediaScannerConnection.scanFile(
            context,
            arrayOf("$root/$relativePath/$displayName"),
            arrayOf(mime),
            null,
        )
    }

    /** 按扩展名推断 MIME 类型。 */
    private fun mimeOf(displayName: String, audioOnly: Boolean): String {
        val ext = displayName.substringAfterLast('.', "").lowercase()
        return when (ext) {
            "mp4" -> if (audioOnly) "audio/mp4" else "video/mp4"
            "m4a" -> "audio/mp4"
            "webm" -> if (audioOnly) "audio/webm" else "video/webm"
            "mkv" -> if (audioOnly) "audio/x-matroska" else "video/x-matroska"
            "opus" -> "audio/opus"
            "ogg" -> "audio/ogg"
            "3gp" -> "video/3gpp"
            else -> if (audioOnly) "audio/*" else "video/*"
        }
    }

    private const val TAG = "YTDown.Media"
}
