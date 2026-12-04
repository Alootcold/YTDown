package com.ytdown.app.data.engine

import android.content.Context
import android.util.Log
import com.yausername.youtubedl_android.YoutubeDL
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.util.zip.ZipInputStream

/**
 * 读取引擎脚本里的**真实**版本号。
 *
 * ★★ 为什么必须单独写一个读取器（这正是「更新完还显示旧版本」的根因）：
 *
 * 官方发布的 `yt-dlp` 资产不是普通的 .py 脚本，而是一个 **zipapp**：
 * ```
 * #!/usr/bin/env python3
 * PK\x03\x04 ...（ZIP 归档）...
 * ```
 * 版本号藏在压缩包里的 `yt_dlp/version.py`（`__version__ = '2026.11.23'`），
 * **文件开头那几十行是二进制** ⇒ 用正则去匹配文件头的 `__version__` 永远匹配不到。
 *
 * 匹配不到就只能退回 `YoutubeDL.version(context)`，而那是
 * **库自己的 updater 写进 SharedPreferences 的缓存**（`dlpVersion`）。
 * 我们用的是自己的更新流程，从不写那个缓存 ⇒ 它永远停在旧版本 ⇒
 * 「点了立即更新、提示已更新到 2026.11.23，『已安装版本』还是 2026.10.26」。
 *
 * 这里改成**直接读文件**（zipapp 走压缩包，纯文本走头部扫描），
 * 版本号从此以磁盘上的文件为准。
 */
object EngineScriptVersion {

    private const val TAG = "YTDown.EngineVersion"

    /** 匹配 `__version__ = '2026.11.23'` / `__version__ = "2026.11.23"`。 */
    private val VERSION_PATTERN = Regex("""__version__\s*=\s*["']([^"']+)["']""")

    /** ZIP 局部文件头魔数（`PK\x03\x04`）。 */
    private val ZIP_LOCAL_HEADER = byteArrayOf(0x50, 0x4B, 0x03, 0x04)

    /** zipapp 的 shebang 通常只有几十字节，扫前 4KB 足够找到 ZIP 起点。 */
    private const val PREFIX_SCAN_BYTES = 4096

    /** 纯文本脚本兜底时扫描的字节数。 */
    private const val TEXT_SCAN_BYTES = 64 * 1024

    /** zipapp 里版本号所在条目（yt-dlp 固定放在 `yt_dlp/version.py`）。 */
    private const val VERSION_ENTRY_NAME = "yt_dlp/version.py"

    /**
     * 引擎脚本在应用私有目录里的位置。
     *
     * 必须与库内部保持一致（`YoutubeDL.init` 写的就是这个路径），
     * 否则更新会装到没人用的地方去。
     */
    fun installedFile(context: Context): File = File(
        File(context.noBackupFilesDir, YoutubeDL.baseName),
        "${YoutubeDL.ytdlpDirName}/${YoutubeDL.ytdlpBin}",
    )

    /** 读取引擎脚本的真实版本；读不到返回 null。 */
    fun readInstalled(context: Context): String? = read(installedFile(context))

    /** 从任意 yt-dlp 脚本文件里读版本号；读不到返回 null。 */
    fun read(file: File): String? {
        if (!file.isFile || file.length() <= 0L) return null
        return readFromZipApp(file) ?: readFromPlainText(file)
    }

    /**
     * zipapp 路径：把文件当 ZIP 解开，取 `yt_dlp/version.py`。
     *
     * 用 [ZipInputStream]（而不是 `ZipFile`）是因为 zipapp 在 ZIP 前面多了一段
     * shebang —— `ZipFile` 会按「文件起点 = ZIP 起点」算偏移，遇到前缀直接报错；
     * `ZipInputStream` 是顺序读的，只要把前缀那几十字节跳过去就行。
     */
    private fun readFromZipApp(file: File): String? {
        val prefix = findZipStart(file) ?: return null
        return try {
            FileInputStream(file).use { raw ->
                skipFully(raw, prefix)
                ZipInputStream(raw).use { zip ->
                    var entry = zip.nextEntry
                    while (entry != null) {
                        if (entry.name == VERSION_ENTRY_NAME ||
                            entry.name.endsWith("/version.py")
                        ) {
                            val text = zip.readBytes().toString(Charsets.UTF_8)
                            val version = VERSION_PATTERN.find(text)
                                ?.groupValues
                                ?.getOrNull(1)
                            if (!version.isNullOrEmpty()) return version
                        }
                        zip.closeEntry()
                        entry = zip.nextEntry
                    }
                }
                null
            }
        } catch (error: Exception) {
            Log.w(TAG, "读取引擎版本（zipapp）失败：${error.message}")
            null
        }
    }

    /**
     * 纯文本脚本兜底：扫文件开头的若干字节找 `__version__`。
     *
     * 非 zipapp 的发行形态（源码包、自编译脚本）走这条路。
     */
    private fun readFromPlainText(file: File): String? = try {
        FileInputStream(file).use { input ->
            val buffer = ByteArray(TEXT_SCAN_BYTES)
            val read = input.read(buffer)
            if (read <= 0) {
                null
            } else {
                val text = String(buffer, 0, read, Charsets.UTF_8)
                VERSION_PATTERN.find(text)?.groupValues?.getOrNull(1)
            }
        }
    } catch (error: Exception) {
        Log.w(TAG, "读取引擎版本（纯文本）失败：${error.message}")
        null
    }

    /**
     * 找到 ZIP 局部文件头在文件里的偏移（zipapp 的 shebang 长度）。
     *
     * 返回 null ⇒ 这不是 zipapp。
     */
    private fun findZipStart(file: File): Int? {
        FileInputStream(file).use { input ->
            val buffer = ByteArray(PREFIX_SCAN_BYTES)
            val read = input.read(buffer)
            if (read < ZIP_LOCAL_HEADER.size) return null
            for (index in 0..read - ZIP_LOCAL_HEADER.size) {
                var matched = true
                for (offset in ZIP_LOCAL_HEADER.indices) {
                    if (buffer[index + offset] != ZIP_LOCAL_HEADER[offset]) {
                        matched = false
                        break
                    }
                }
                if (matched) return index
            }
        }
        return null
    }

    /** 跳过指定字节数（`InputStream.skip` 可能一次跳不完，得循环）。 */
    private fun skipFully(input: InputStream, count: Int) {
        var remaining = count.toLong()
        while (remaining > 0) {
            val skipped = input.skip(remaining)
            if (skipped > 0) {
                remaining -= skipped
                continue
            }
            if (input.read() == -1) return
            remaining--
        }
    }
}
