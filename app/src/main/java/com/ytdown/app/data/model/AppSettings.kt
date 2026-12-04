package com.ytdown.app.data.model

/** 主题模式。 */
enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK,
}

/**
 * 全局设置项。全部通过 DataStore 持久化。
 */
data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    /** 预测式返回总开关（对应需求红线 6）。 */
    val predictiveBackEnabled: Boolean = true,
    /** 解析引擎自动检查更新。 */
    val autoEngineUpdateEnabled: Boolean = true,
    val defaultQuality: QualityPreference = QualityPreference.BEST,
    val defaultFormat: DownloadFormat = DownloadFormat.VIDEO_WITH_AUDIO,
    /** 解析引擎版本清单地址。 */
    val engineManifestUrl: String = "",
    /** 已安装引擎的版本号，未安装为 null。 */
    val engineInstalledVersion: String? = null,
    /** 上次自动检查更新的时间戳。 */
    val lastEngineCheckAt: Long = 0L,
    /**
     * YouTube **PO Token**（进阶，可留空）。
     *
     * YouTube 现在给 `web` / `mweb` / `android` 这些客户端的自适应流
     * 加了「必须带 GVS PO Token」的校验；没有 Token 时这些客户端只能拿到 HLS，
     * 甚至直接被判定为机器人。
     *
     * 格式：`web.gvs+<base64url>`（一般从浏览器扩展 / bgutil 之类的工具拿到），
     * App 会自动补上 `web.gvs+` 前缀。
     */
    val poToken: String = "",
)
