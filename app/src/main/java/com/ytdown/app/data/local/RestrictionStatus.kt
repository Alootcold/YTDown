package com.ytdown.app.data.local

import android.app.AppOpsManager
import android.content.Context
import android.os.Build
import android.os.PowerManager

/**
 * 系统对**本 App** 的限制状态。
 *
 * ★ 为什么要在 App 里自检：
 *   市面上的「权限管理 / 清理加速 / 后台冻结」类工具（用户手机上装的是 SystemHelper）
 *   能在系统层面对单个 App 撤权、限后台、冻结进程 ——
 *   表现就是「任务一直排队不启动」「解析起不来」「日志被吞」，但 App 自己完全不知情。
 *
 *   把这两项状态直接显示在设置页，用户一眼就能看出是不是被系统卡住了，
 *   不用再去猜。
 */
data class RestrictionStatus(
    /** 是否在电池优化（doze）白名单里。false = 休眠期会被断网/限后台。 */
    val ignoringBatteryOptimizations: Boolean,
    /** 是否允许后台运行。false = WorkManager 作业排不上队，任务会一直「等待中」。 */
    val runInBackgroundAllowed: Boolean,
) {
    /** 是否有任何一项限制会拖住下载。 */
    val restricted: Boolean get() = !ignoringBatteryOptimizations || !runInBackgroundAllowed
}

/**
 * 读取系统限制状态。
 *
 * - 电池优化白名单：[PowerManager.isIgnoringBatteryOptimizations]
 * - 后台运行：[AppOpsManager] 的 `RUN_ANY_IN_BACKGROUND` / `RUN_IN_BACKGROUND`
 *
 * 厂商的「自启动」开关（vivo / 小米 / OPPO 各有各的私有开关）**读不到**，
 * 只能靠上面两项间接推断 ⇒ 文案里要留一句「还需要检查厂商的自启动开关」。
 */
fun readRestrictionStatus(context: Context): RestrictionStatus {
    val pm = context.getSystemService(PowerManager::class.java)
    val ignoringBattery = runCatching {
        pm?.isIgnoringBatteryOptimizations(context.packageName) == true
    }.getOrDefault(false)

    val ops = context.getSystemService(AppOpsManager::class.java)
    val uid = context.applicationInfo.uid
    val packageName = context.packageName
    val backgroundAllowed = runCatching {
        val modes = listOf(BackgroundOp.RUN_ANY_IN_BACKGROUND, BackgroundOp.RUN_IN_BACKGROUND)
            .mapNotNull { op -> queryOpMode(ops, op, uid, packageName) }
        // 一个都没查出来 ⇒ 按「允许」处理（查不到 ≠ 被限，保持旧行为）
        if (modes.isEmpty()) {
            true
        } else {
            // MODE_DEFAULT（= 系统默认）按允许处理；只有明确 MODE_IGNORED 才算被限
            modes.all { it != AppOpsManager.MODE_IGNORED }
        }
    }.getOrDefault(true)

    return RestrictionStatus(
        ignoringBatteryOptimizations = ignoringBattery,
        runInBackgroundAllowed = backgroundAllowed,
    )
}

/**
 * 查一个 op 当前的模式；查不到返回 `null`。
 *
 * ★★ **op 名的格式跨版本不同**，这是本函数必须两种都试的原因：
 *   - **Android 16（API 36）起**：字符串在**客户端**就转成 op 编号
 *     （`AppOpsManager.strOpToOp`）⇒ 只认 `"android:run_in_background"`；
 *   - **更早的系统**：字符串原样丢给系统服务，由**服务端**转
 *     （`strDebugOpToOp`）⇒ 只认 `"RUN_IN_BACKGROUND"`。
 *   格式不对会直接抛 `IllegalArgumentException`（op 找不到）⇒ 用 runCatching 兜住，
 *   再换另一种格式重试，谁先被认下就用谁。
 *
 * ★ 用 [AppOpsManager.checkOpNoThrow] 而不是 `unsafeCheckOpNoThrow`：
 *   后者在 API 36 已被标记废弃（API 37 SDK 里带 `@Deprecated`），
 *   `checkOpNoThrow` 则已重新反废弃；两者行为一致，且都不抛 SecurityException。
 */
private fun queryOpMode(
    ops: AppOpsManager?,
    op: BackgroundOp,
    uid: Int,
    packageName: String,
): Int? {
    if (ops == null) return null
    for (name in op.candidateNames()) {
        val mode = runCatching { ops.checkOpNoThrow(name, uid, packageName) }.getOrNull() ?: continue
        // MODE_ERRORED = 底层调用失败（或这个 op 名不被认可），不当成有效结果
        if (mode != AppOpsManager.MODE_ERRORED) return mode
    }
    return null
}

/**
 * 「后台运行」相关的两个 op。
 *
 * ⚠ `AppOpsManager.OP_RUN_IN_BACKGROUND` / `OP_RUN_ANY_IN_BACKGROUND` 在公开 SDK 里是
 *   @hide（引用不到，编译不过）；能用的只有 **op 名字符串**。
 *   而字符串的写法又有两种（见 [queryOpMode]），所以两种都备着。
 */
private enum class BackgroundOp(
    /** API 36+ 客户端自己转 op 编号时认的格式。 */
    private val opStr: String,
    /** 更早的系统由服务端转 op 编号时认的格式。 */
    private val simpleName: String,
) {
    /** 允许 App 自己在后台跑任何东西。 */
    RUN_ANY_IN_BACKGROUND("android:run_any_in_background", "RUN_ANY_IN_BACKGROUND"),

    /** 允许 App 启动后台服务/进程。 */
    RUN_IN_BACKGROUND("android:run_in_background", "RUN_IN_BACKGROUND");

    /**
     * 按系统版本给出尝试顺序：优先用当前版本认得的那个，
     * 万一不认再退回另一种（多一次调用而已，失败会被忽略）。
     */
    fun candidateNames(): List<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
            listOf(opStr, simpleName)
        } else {
            listOf(simpleName, opStr)
        }
}
