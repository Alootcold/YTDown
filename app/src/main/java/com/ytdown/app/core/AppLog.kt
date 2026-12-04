package com.ytdown.app.core

import android.content.Context
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 应用日志：**同时**写 logcat 与文件。
 *
 * ★ 为什么必须落文件：
 *   某些 ROM（实测 vivo/OriginOS）默认**不把第三方 App 的 logcat 输出放出来**——
 *   `logcat -b all -d` 里只剩系统/内核（auditd / jank / input_interaction）的行，
 *   第三方 App 自己打的日志一条都没有 ⇒ 线上问题只能抓瞎。
 *
 *   落一份到**外部专属目录**（`Android/data/<pkg>/files/ytdown.log`）：
 *   - 用户用文件管理器直接能看；
 *   - `adb shell cat` 也能读（外部目录不需要 root）。
 *
 *   内部目录（filesDir）在覆盖安装时会被清空 ⇒ 日志放外部目录更耐用。
 */
object AppLog {

    private const val FILE_NAME = "ytdown.log"

    /** 超过这个大小就砍掉前半段，保证文件不会无限膨胀。 */
    private const val MAX_BYTES = 256 * 1024

    private val lock = Any()

    private val timeFormat = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US)

    /** 日志文件位置（外部目录优先，拿不到就退回内部目录）。 */
    fun file(context: Context): File =
        (context.getExternalFilesDir(null) ?: context.filesDir).resolve(FILE_NAME)

    /** 普通信息。 */
    fun i(context: Context, tag: String, message: String) {
        Log.i(tag, message)
        write(context, "I/$tag", message)
    }

    /** 警告。 */
    fun w(context: Context, tag: String, message: String) {
        Log.w(tag, message)
        write(context, "W/$tag", message)
    }

    /** 错误；带堆栈（只取前面一段，避免日志被单条撑爆）。 */
    fun e(context: Context, tag: String, message: String, error: Throwable? = null) {
        Log.e(tag, message, error)
        val detail = error?.let { "\n${it.stackTraceToString().take(1200)}" }.orEmpty()
        write(context, "E/$tag", message + detail)
    }

    /** 读取最近若干行（给设置页「诊断」用）。 */
    fun tail(context: Context, maxLines: Int = 40): List<String> = runCatching {
        val target = file(context)
        if (!target.isFile) return emptyList()
        target.readLines().takeLast(maxLines)
    }.getOrDefault(emptyList())

    private fun write(context: Context, level: String, message: String) {
        synchronized(lock) {
            runCatching {
                val target = file(context)
                target.parentFile?.mkdirs()
                if (target.length() > MAX_BYTES) {
                    // 只保留后半段，前半段直接扔掉
                    val all = target.readBytes()
                    val keep = all.copyOfRange(all.size / 2, all.size)
                    target.writeBytes(keep)
                }
                target.appendText("${timeFormat.format(Date())} $level $message\n")
            }
        }
    }
}
