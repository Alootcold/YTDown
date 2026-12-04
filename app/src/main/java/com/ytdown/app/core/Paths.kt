package com.ytdown.app.core

import android.content.Context
import java.io.File

/**
 * 下载过程中的**私有工作目录**（分段文件 + 合并成品的中转站）。
 *
 * 为什么不再用 `Android/data/<pkg>/files/Movies`：
 * 那个目录**相册看不到**，用户得自己去文件管理器翻；
 * 成品现在改由 [MediaStorePublisher] 发布到公共 `Movies/YTDown`。
 *
 * 为什么用 `filesDir` 而不是 `cacheDir`：
 * 系统在空间紧张时会清 `cacheDir`，188MB 的任务下到一半被清掉就白下了；
 * `filesDir` 只在卸载应用时才会没 ✓。
 */
fun downloadRoot(context: Context): File = File(context.filesDir, "yt_tasks")

/** 单个任务的分片工作目录（私有，FFmpeg 只认这种真实路径）。 */
fun taskDirectory(context: Context, taskId: String): File =
    File(downloadRoot(context), "task_$taskId")

/**
 * `cookies.txt` 的候选位置（按优先级）。
 *
 * YouTube 的「Sign in to confirm you're not a bot」必须靠登录态绕过，
 * 而 Android 上应用拿不到浏览器的 cookie，只能让用户自己放一份导出的 cookies.txt。
 *
 * ⚠️ **第一项必须是内部目录**：应用被覆盖安装（`adb install -r`、应用商店更新）时，
 * Android 会**清空 `/sdcard/Android/data/<pkg>/`**；内部目录 `filesDir` 则能存活。
 * 登录态 cookie 重新导一次很麻烦，所以主存放在内部目录，
 * 外部目录只作为「手动放文件」的备选。
 *
 * 格式必须是 Netscape 格式（首行 `# HTTP Cookie File` 或 `# Netscape HTTP Cookie File`，
 * 换行用 LF）。
 */
fun cookieCandidates(context: Context): List<File> = listOfNotNull(
    context.filesDir.resolve("cookies/cookies.txt"),
    context.getExternalFilesDir(null)?.resolve("cookies/cookies.txt"),
    context.getExternalFilesDir(null)?.resolve("cookies.txt"),
    context.filesDir.resolve("cookies.txt"),
)

/** 清理文件名中的非法字符，并限制长度。 */
fun sanitizeFileName(name: String, maxLength: Int = 72): String {
    val illegal = charArrayOf('/', '\\', ':', '*', '?', '"', '<', '>', '|', '\n', '\r', '\t')
    val cleaned = name.map { if (it in illegal) '_' else it }
        .joinToString("")
        .trim()
        .trim('.')
    val shortened = if (cleaned.length > maxLength) cleaned.take(maxLength).trim() else cleaned
    return shortened.ifEmpty { "video" }
}
