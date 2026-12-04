package com.ytdown.app.data.engine

import org.json.JSONObject

/**
 * 解析引擎的版本条目。
 *
 * 数据来源是 **yt-dlp 官方的 GitHub Release**：
 * `https://api.github.com/repos/yt-dlp/yt-dlp/releases/latest`
 *
 * 对应的 JSON 结构（节选）：
 * ```json
 * {
 *   "tag_name": "2026.10.26",
 *   "name": "yt-dlp 2026.10.26",
 *   "assets": [
 *     {
 *       "name": "yt-dlp",
 *       "browser_download_url": "https://github.com/yt-dlp/yt-dlp/releases/download/2026.10.26/yt-dlp",
 *       "size": 3073072,
 *       "digest": "sha256:e51e69e8…"
 *     }
 *   ]
 * }
 * ```
 *
 * ⚠️ 同一个 Release 里还有 `yt-dlp_linux` / `yt-dlp.exe` / `yt-dlp_macos` /
 * `yt-dlp.tar.gz` 等资产，那些是给 **桌面系统** 用的二进制，Android 上跑不起来。
 * 只有名为 `yt-dlp` 的那个是 **Python 脚本**（约 3MB），
 * 配合内置的 Python 运行时才是 Android 端需要的形态。
 */
data class EngineRelease(
    val version: String,
    val downloadUrl: String,
    val sha256: String,
    val sizeBytes: Long,
    val notes: String?,
) {
    companion object {
        /** Release 中代表「Python 脚本」的资产名。 */
        const val SCRIPT_ASSET_NAME = "yt-dlp"

        /**
         * 从 GitHub Release JSON 中解析出可安装的版本条目。
         *
         * 解析失败一律返回 null（而不是抛异常）：字段缺失、资产改名、
         * 返回体不是 JSON 都不该让调用方崩掉。
         */
        fun fromGitHubRelease(json: JSONObject): EngineRelease? {
            val version = json.optString("tag_name").trim().takeIf { it.isNotEmpty() }
                ?: return null
            val assets = json.optJSONArray("assets") ?: return null

            var downloadUrl = ""
            var sha256 = ""
            var sizeBytes = 0L
            for (index in 0 until assets.length()) {
                val asset = assets.optJSONObject(index) ?: continue
                if (asset.optString("name") != SCRIPT_ASSET_NAME) continue
                downloadUrl = asset.optString("browser_download_url").trim()
                // GitHub 较新的 API 会为每个资产附带 digest（"sha256:…"），旧资产没有
                sha256 = asset.optString("digest").trim().removePrefix("sha256:").trim()
                sizeBytes = asset.optLong("size", 0L)
                break
            }
            if (downloadUrl.isEmpty()) return null

            return EngineRelease(
                version = version,
                downloadUrl = downloadUrl,
                sha256 = sha256,
                sizeBytes = sizeBytes,
                notes = json.optString("name").trim().takeIf { it.isNotEmpty() },
            )
        }
    }
}
