# 更新日志

本文件记录 YTDown 各版本的变更，按版本倒序排列。

> ℹ️ **关于上游仓库的说明**
> 本项目源自 `github.com/Alootcold/YouTubeDownForAndroid`（同系列另有 Windows 版
> [`YouTubeDownloader`](https://github.com/Alootcold/YouTubeDownloader)（WinUI 3 + .NET 8）、
> macOS 版 [`YouTubeMacDownloader`](https://github.com/Alootcold/YouTubeMacDownloader)（Swift / SwiftUI）、
> 浏览器扩展 `Youtube-Downloader-Extension`，官网 `videokeep.pages.dev`）。
> 三个平台是**独立仓库、独立版本线**，发布节奏互不影响：
> 本仓库（Android 版）发版不会导致 Windows / macOS 版归档，反之亦然。
>
> 上游账号 `Alootcold` 曾于 2026-07-15 被 GitHub 暂停（依据 DSA 第 16 条），
> 仓库一度全部返回 404；**申诉工单 #4660609 已通过，仓库现已恢复访问**，
> 源码与历史 release notes 均可正常获取。
>
> ⇒ 下文「历史版本」一节的 2.x 条目即从上游 release notes 回填，
> 3.0.0 及之后的记录以本仓库的实际提交与代码为准。

---

## 3.0.0（versionCode 300）— 正式版

> 首个以「独立引擎 + 原生下载」为架构的完整版本。界面全面重做，解析与下载链路
> 修到「导入 Cookies ⇒ 稳定下载」。

### 全新视觉设计

3.0 换掉了此前朴素的 Material 列表风格，整套界面重做为**液态玻璃（Liquid Glass）**
语言，并新增了可实时调参的材质面板。

| 页面 | 截图 |
|---|---|
| 首页 · 解析结果 | <img src="docs/screenshots/01-home-parse.jpg" width="240" alt="首页解析结果"> |
| 画质选择弹窗 | <img src="docs/screenshots/02-quality-options.jpg" width="240" alt="画质选择"> |
| 下载中 · 进度与网速 | <img src="docs/screenshots/03-downloads.jpg" width="240" alt="下载列表"> |
| 历史记录 | <img src="docs/screenshots/04-history.jpg" width="240" alt="历史记录"> |
| 首页 · 空状态 | <img src="docs/screenshots/05-home-empty.jpg" width="240" alt="首页空状态"> |
| 关于页 | <img src="docs/screenshots/07-about.jpg" width="240" alt="关于页"> |

设置页是长页面，按顺序分三段：

| 外观 / 系统 / 下载 / 引擎 | 网络 / 登录凭据 | 进阶 / 工具 / 关于 |
|---|---|---|
| <img src="docs/screenshots/06-settings-1.jpg" width="240" alt="设置页 1"> | <img src="docs/screenshots/06-settings-2.jpg" width="240" alt="设置页 2"> | <img src="docs/screenshots/06-settings-3.jpg" width="240" alt="设置页 3"> |

具体变化：

- **亚克力 Dock**：官方 `LiquidBottomTabs` 的 5 个文件**逐字移植**
  （`backdrop 2.0.1` + `kyant-shapes 1.2.1`），三层叠加 ——
  玻璃条 / 隐形图标行录背景 / 水滴玻璃块消费 `CombinedBackdrop` ⇒ Tab 图标被真实折射，
  含景深模糊与色散。手势与逆变换逻辑一字未改，只替换 3 Tab、中文文案、Material 图标与配色。
- **玻璃游乐场**（设置 → 液态玻璃）：实时调节圆角半径、模糊半径、折射高度、折射量、
  色散强度，可直接看到 Dock 材质的变化；参数落盘持久化，支持一键恢复默认。
- **卡片化层级**：内容统一走 `cardSurface` —— 背景被圆角裁切、阴影画在圆角外侧，
  形成「一张浮起来的卡片」的观感，而不是贴在底色上。
- **轻提示统一改用系统 Toast**：Material3 的 Snackbar 在浅色主题下是一块近乎纯黑的长条，
  贴在浅色界面上非常突兀 ⇒ 全工程改为 Android 原生 Toast，跟随系统深浅色。
- **预测式返回**：侧滑返回时页面跟手横向滑动，可在设置里关闭、改为淡入淡出。
- **三语**：英文 / 简体中文 / 繁體中文。

### 解析引擎

- **版本号读取修复**：官方发布的 `yt-dlp` 是 **zipapp**，版本号在压缩包内的
  `yt_dlp/version.py`，文件头是二进制 ⇒ 正则扫文件头**永远读不到**。此前因此出现
  「点了立即更新、提示已更新，设置页还显示旧版本」。现统一由 `EngineScriptVersion`
  解 zipapp 取 `__version__`，**以磁盘上的文件为准**，更新完成后还会**回读文件校验版本**，
  对不上直接判失败（绝不报假成功），并把版本同步回库自己的 `SharedPreferences` 缓存。
- **更新流程加固**：下载 → 边下边算 SHA-256 → 校验 → 同目录暂存 → **原子替换**；
  失败自动**回滚**到上一份可用引擎，不留半截文件。
- **启动自动检查**：每次进入应用检查一次，**只检测不静默安装**；检查过程有可见弹窗反馈
  （否则那几秒联网等待看着就像卡死），弱网限时 25s，超时给明确提示。
- **客户端矩阵修正**（照 `INNERTUBE_CLIENTS` 源码逐个核对，不是凭印象）：
  - 匿名：`tv_samsung` → `tv` → `tv_downgraded` → `visionos` → `ios_producer`
    （后两个不吃 cookies，但匿名模式下可用，且不需要 JS 运行时 / PO Token）。
  - 登录态：**只列支持 cookies 的客户端** —— `tv_samsung` → `tv` → `tv_downgraded` →
    `web_embedded` → `web_safari` → `web`。`visionos` / `ios_producer` 的
    `SUPPORTS_COOKIES` 是 `False`，登录态下会被 yt-dlp **自动剔除**（源码 `_video.py`），
    列进去等于把登录态白送出去。
  - `web` 系三个客户端的 `GVS_PO_TOKEN_POLICY` 是**空的** ⇒ 它们**不需要** PO Token，
    是正经主力（此前误以为需要，白白少用了三个最宽松的客户端）。
  - `mweb` 必须排**最后** —— 它 `required=True` 必须要 GVS PO Token，没配时必定失败，
    放前面纯属白等好几秒。
- **不再按组 break**：曾把客户端拆成「tv 组」+「web 组」两批，并在第一组报
  「要求登录」时直接 break 掉剩余组 ⇒ **web 组一次都没跑过**，而 web 组恰恰是最可能过的那批，
  日志却写着「已试遍客户端」。现改为**只传一组**给 yt-dlp，由它内部对每个客户端
  `report_warning` 后 `continue`，一次进程启动覆盖全部客户端。
- **⚠️ 绝不加 `player_skip=webpage`**：任何客户端加上它都报 "The page needs to be reloaded"，
  直接把解析搞挂。

### 登录态与 Cookies —— 本版本的核心

> 目标：**导入 Cookies ⇒ 100% 能下载**。为此修掉了三个各自独立、都足以致命的根因。

**① 下载请求里根本没有 Cookie（影响最大的一条）**

yt-dlp 源码 `_calc_headers()`（`yt_dlp/YoutubeDL.py`）里明写：

```python
# The 'Cookie' header is removed to prevent leaks and unscoped cookies.
res.pop('Cookie', None)
```

它**故意**把 Cookie 从 `http_headers` 里摘掉，改放到 `info_dict['cookies']`；
而引擎库给我们的映射器 `VideoFormat` **只暴露 `httpHeaders`、不暴露 cookies**
⇒ 自研 OkHttp 下载器**天然拿不到会话 Cookie**
⇒ 登录态解析出来的**鉴权直链**，下载时照样 403。

⇒ **解法**：App 侧从 cookies.txt 自行拼一份 `Cookie` 头，经
`ResolvedStream.sessionCookie` 传到 `SegmentDownloader.download(sessionCookie = …)`
显式注入请求头。自检日志只记长度不记内容（Cookie 是凭据，绝不能进日志）。

**② 浏览器导出的 SID 家族在 `.google.com` 域，yt-dlp 取不到**

yt-dlp 判定登录态时只取 `https://www.youtube.com` 的 cookie
（`_youtube_cookies` ⇒ `get_cookies_for_url('https://www.youtube.com')`）。
而浏览器真实导出时 `LOGIN_INFO` 在 `.youtube.com`，
**`SAPISID` / `__Secure-1PAPISID` / `__Secure-3PSID` 却在 `.google.com`**
⇒ 取不到 SID ⇒ `is_authenticated == False` ⇒ yt-dlp 把登录态当匿名处理
⇒ **照样撞 bot 检测**。用 yt-dlp 自己的 `YoutubeDLCookieJar` 实测：

```
原始导出：  www.youtube.com 拿到 2 条 → is_authenticated = False
规范化后：  www.youtube.com 拿到 5 条 → is_authenticated = True
```

⇒ **解法**：导入时把 `youtube.com` / `google.com` 域的条目统一成 `.youtube.com` + `TRUE`
（`CookieStore.normalizeCookieFile`），保证引擎一定能取到。其它域一律原样保留。

**③ 解析与下载可能走不同的出口 IP**

YouTube 的 CDN 直链带 `ip=` 参数，**与解析时的出口 IP 绑定**。而解析是会**回退**的：
代理路径被风控 → 改走直连 → 解析成功。此时直链的 `ip=` 是**直连出口**，
若下载器还按代理走 ⇒ 出口 IP 对不上 ⇒ 403 / 断流。

⇒ **解法**：解析阶段记录「实际生效的路径」（`YtDlpInfo.resolvedPath`），
经 `ResolvedStream.resolvedPath` 传到下载阶段，下载按**同一条路径**建 OkHttp 客户端。

此外：

- **App 内登录 YouTube**（设置 → 登录凭据 →「登录 YouTube」）：内嵌 WebView 登录，
  成功后从 `CookieManager` 导出 Netscape 格式 cookies.txt。
  `CookieManager.getCookie()` 走 native `net::CookieMonster` +
  `CookieOptions::MakeAllinclusive()` ⇒ **能拿到 HttpOnly** 的 cookie
  （`LOGIN_INFO` / `SAPISID` / `__Secure-3PSID` 全是 HttpOnly 的）。
  WebView 与引擎共用同一套系统代理 ⇒ 出口 IP 一致。
  User-Agent 必须换成不带 `wv` 标记的 Chrome UA，否则 Google 会以
  "This browser or app may not be secure" 拒绝登录；仍被拒的机型留了「切换桌面版页面」逃生口。
- **登录态判定与 yt-dlp 同口径**：必须同时具备 `LOGIN_INFO` 与
  `SAPISID` / `__Secure-1PAPISID` / `__Secure-3PSID` 之一，缺任一项都会明确告诉用户
  缺的是哪一个，而不是笼统地说「没登录」。
- **提示语分流**：登录态下不再叫用户「去导入 Cookies」（他已经导了）；
  登录态还被拦 ⇒ 明确指向「出口 IP 被标记」或「Cookies 已失效」。

### 网络与风控诊断

- **出口 IP 探针**（`EgressProbe`）：走**和引擎一样的代理**查出口 IP，
  按运营商名判断是不是数据中心，30 分钟 TTL 缓存，解析前预取一次。
  失败提示里直接给出「当前出口 IP：x.x.x.x（某运营商 · 机房段）」，
  让用户一眼看懂自己挂在机房 IP 上 —— 机房段几乎**必被** YouTube 风控，住宅 IP 基本都能过。
- **代理 ↔ 直连双路径回退**：解析被风控时自动再走一遍直连（不喂 `--proxy`），
  这是除 cookies 之外最有效的一招。
  ⚠ **TUN 模式例外**：Clash 挂 TUN 时「不喂代理」那条路其实也走隧道，出口 IP 一样
  ⇒ 自动模式下不重复试（省一轮等待），用户手动点「直连重试」时仍照试。
- **连接状态自检**：设置页显示当前是否走代理、DNS 解析结果、当前解析模式（匿名 / 登录态），
  并可手动「重新检测」。
- **网络错误翻译**：Python 引擎的原文（`Errno 111 Connection refused` 等）会被翻译成
  可执行的中文提示，并结合「活动网络是不是 VPN」指出该改哪一端。

### 下载链路

- **HLS 清单流一律排除**：HLS（m3u8）格式的 `url` 是**播放清单**而不是媒体数据，
  下载器把它当普通文件下，拿回来的是一段 m3u8 文本 ⇒ 必然失败。
  此前自动选流按画质排序挑中了 **232（1080p 的 m3u8）**，于是出现
  「Content-Type 是 application/vnd.apple.mpegurl，与预期的 video/* 不符」。
  现自动选流、方案列表、指定 format ID **三处全部过滤** HLS，
  只保留下载器能直下的直链流。
- **拦截页识别**：未导入 Cookies 时，YouTube 的直链**不会**返回 403，
  而是返回一份约 **2.7 MB** 的 HTML / JSON 拦截页。不校验响应的话它会被当成视频
  整份下下来再进合并，白白吃掉流量，产出的还是打不开的文件
  ⇒ 下载阶段先验 Content-Type / 体积 / 魔数，命中即终止、不落盘；
  合并前再兜一道，**绝不让拦截页进 FFmpeg**。
- **断流自动重试**：直链会过期、连接也会被掐断（unexpected end of stream / reset）。
  失败后**重新解析**拿一条新直链再试一次 —— 这是 yt-dlp 自己的做法。
- **媒体文件校验**：合并前校验分片确实是媒体文件、且体积与时长匹配，
  拦下「旧版本留下的垃圾分片」。
- **进度算法**：`(视频已下 + 音频已下) / (视频总 + 音频总)`，分母在下载前一次性冻结，
  字节计数只增不减 ⇒ 进度单调不回退，跨进程重试同样单调。
- **网速**：1 秒滑动窗口瞬时值，首次采样直接返回 0，不做全程平均、不延迟显示。

### 错误提示与交互

- **解析失败用弹窗而不是 Snackbar**：失败提示很长（成因 + 该换节点还是该导 cookies），
  Snackbar 只有一屏高、还会被底栏挤掉后半截 ⇒ 用户只看得到「失败了」看不到「怎么办」。
  弹窗可滚动，并挂一排**可执行的动作**：
  「重试」/「直连重试」（不喂代理，出口 IP 换一条）/「导入 Cookies」（拉起系统文件选择器，
  导完**自动重新解析**）/「立即更新」/「关闭」。
- **引擎检查弹窗**：启动时检查引擎版本有明确反馈；发现新版本时询问是否立即更新。
- **画质选择弹窗**：逐个分辨率列出（2160p / 1440p / 1080p / 720p / 480p / 360p / 240p / 144p），
  区分「视频+音频」与「仅视频」，并标注容器组合（MP4 + WEBM 等）。
- **下载被拦截时立刻 Toast 提示**，而不是只在下载列表里留一行红字。

### 工具

- **格式转换**（设置 → 工具）：用内置 FFmpeg 转换本地视频 / 音频文件，
  结果保存到「相册 / YTDown / Converted」。
- **音视频合并**：内置 ffmpeg，`-c copy` 无转码合并为单文件；
  合并失败则保留「视频 + 音频」双文件，**不让整个任务失败**。
- **成品发布**：经 MediaStore 发布到 `Movies/YTDown`（视频）与 `Music/YTDown`（音频），
  相册 / 音乐 App 里直接可见，无需任何存储权限。

### 工程与合规

- **前台服务类型（Android 14+）**：下载跑在 WorkManager 的 `SystemForegroundService` 里，
  面向 34+ 的应用必须为每个前台服务声明类型，否则 `startForeground()` 抛 `SecurityException`
  ⇒ 声明 `dataSync`（对应「用户点击下载 → 原生 OkHttp 写入文件」），
  并在清单里 `tools:node="merge"` 补上库缺失的 `foregroundServiceType`。
- **Android 15+ 限制**：不允许从 `BOOT_COMPLETED` 广播接收器启动 `dataSync` 前台服务
  ⇒ `DownloadWorker` 已兜住：把任务明确标记为失败并提示重试，
  而不是让 worker 崩掉、在下载列表里留下永远卡住的僵尸任务。
- **工具链升级**：`backdrop 2.0.1` 的 AAR metadata 声明了 `compileSdk 37 + AGP ≥ 9.1`，
  用 AGP 8.x 会在 `:app:checkDebugAarMetadata` 阶段直接失败 ⇒
  升级到 **AGP 9.4.1 / Gradle 9.6.0 / Kotlin 2.4.10 / Compose BOM 2026.09.00**。
  AGP 9 起默认启用内建 Kotlin，与 `org.jetbrains.kotlin.android` 插件不兼容
  ⇒ 本工程不应用该插件，只用 `com.android.application` +
  `org.jetbrains.kotlin.plugin.compose`，并在根 `buildscript` 里把 KGP 钉在 **2.4.10**。
- **系统兼容性**：`minSdk 31`（Android 12 起）/ `targetSdk 36` / `compileSdk 37`。
- **调试变体独立包名**（`com.ytdown.app.dbg`）：手机上已装的正式签名版**不用卸载**就能共存，
  调试不会覆盖正式版的数据（已更新的引擎 / 设置 / 下载记录都在）。
- `RestrictionStatus` 改用 `checkOpNoThrow`，消除 2 个编译警告。

### 已知限制

- DRM 保护的内容无法下载（任何直链方案都一样）。
- 直播没有直链（只有 HLS 清单），本版本按「只下点播视频」设计，未做直播下载。
- YouTube 的反机器人风控按 **(客户端, 出口 IP)** 判定，机房 / 数据中心段 IP 几乎必被拦
  ⇒ 这不是 App 的 bug，换住宅节点或登录即可。

---

## 历史版本

> 以下条目自上游仓库（已恢复访问）回填，原始 release notes：
> [v2.0.0](https://github.com/Alootcold/YouTubeDownForAndroid/releases/tag/ytdown)、
> [华为特供版 / Android 12 特供版](https://github.com/Alootcold/YouTubeDownForAndroid/releases/tag/huaweiorandroid)。

### 2.0.0（上游 tag `ytdown`，2026-04-09 发布）— 上游最后一版

包名 `com.youtubedown.alootcold`，APK 资产 `app.apk`（约 236 MB）。

**包名与版本**
- 全新包名 `com.youtubedown.alootcold`（本项目沿用 `com.ytdown.app`）
- 版本从 1.0.0 升级至 2.0.0，构建版本 Build 2

**用户界面**
- 全新界面，整体 UI 重做；新增悬浮式底部导航栏
- 支持 Android 预测性返回手势
- 完善中英文双语

**核心功能**
- 视频下载，最高 1080p；实时进度条、速度显示、批量选择与删除
- 下载历史、自定义保存路径、内置播放器直接播放已下载视频

**设置**
- 预测性返回开关；Cookie 导入与管理（访问受限内容）；实时显示 yt-dlp 引擎版本

**性能与体验**
- 优化下载队列管理、内存占用、数据库查询
- 优化视频信息获取、错误提示、空状态、下载完成 Snackbar

**修复**
- 历史记录删除后无法恢复；多选模式返回按钮异常；进度显示不准
- 部分设备音视频合并失败；断网后下载任务处理不当；路径含特殊字符时保存失败
- 长时间使用卡顿；后台下载通知栏显示不正确；偶发闪退；预览图加载失败

### 2.0.0 Build 2（上游 tag `huaweiorandroid`，2026-04-10 发布）— 华为 / Android 12 特供版

**新特性**
- 接入 Android 12+ 原生 SplashScreen API，消除冷启动白屏；
  红底白色 YouTube 风格矢量 Logo 动画 + 底部品牌名（按分辨率缩放适配）
- 重构路由栈，剥离与原生动画冲突的 `PredictiveBackHandler`，
  实现无透明闪烁的原生预见式返回（Shared Z-Axis 缩放 + 渐隐）
- 设置页与关于页新增「华为特供版 / Android 12 特供版」后缀标识

**修复**
- 核心崩溃：Android 12+（含鸿蒙 4.2 等搭载 Python 3.12 的系统）上
  `http.cookiejar` 模块 Bug 导入 Cookie 引发 `AssertionError` 闪退
  ⇒ 实现 Cookie 文件的智能静默净化（**本项目 3.0 沿用并强化了这一净化思路**）
- `HistoryScreen.kt` / `SettingsScreen.kt` 包导入与代码闭合错误导致的编译报错
- 「预测性返回」开关点击瞬间闪回原状态的 Compose 状态同步问题
- 移除冗余的「清除缓存」选项及其底层逻辑
