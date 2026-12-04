# YTDown 3.0.0

> Android 原生 YouTube 视频下载器。Kotlin + Jetpack Compose + Coroutines + StateFlow + WorkManager + OkHttp。
> 版本 `3.0.0`（versionCode `300`）。

> 📦 **版本策略：发布新版本 = 上一版本归档。**
> 本项目只维护**一个活动版本**。新版本发布时，旧版本立即进入归档状态：
> 归档版的安装包仍可下载安装，但**不再更新、不再修复问题、不再适配新的引擎与 YouTube 策略**；
> 所有修复与功能一律只进最新版本。当前活动版本：**`3.0.0`**。详见 [第 4 节](#4-版本与兼容性)。
>
> ⚠️ **该规则只适用于本仓库（Android 版）**：同系列的
> [Windows 版（WinUI 3）](https://github.com/Alootcold/YouTubeDownloader) 与
> [macOS 版](https://github.com/Alootcold/YouTubeMacDownloader) 是**各自独立的项目与版本线**，
> 发布节奏互不影响，不会因为本仓库发版而归档。

**上游仓库**：`github.com/Alootcold/YouTubeDownForAndroid`（同系列另有
[Windows 版](https://github.com/Alootcold/YouTubeDownloader)、
[macOS 版](https://github.com/Alootcold/YouTubeMacDownloader)、
浏览器扩展 `Youtube-Downloader-Extension`，官网 `videokeep.pages.dev`）。

> ℹ️ 上游账号 `Alootcold` 曾于 2026-07-15 被 GitHub 暂停（依据 DSA 第 16 条），
> 仓库一度全部返回 404；**申诉工单 #4660609 已通过，仓库现已恢复访问**。
> 上游 README、源码与历史 release notes 均可正常获取，2.x 的更新日志已回填至
> [`CHANGELOG.md`](CHANGELOG.md) 的「历史版本」一节。

---

## 0. 3.0 全新视觉设计

3.0 换掉了朴素的 Material 列表风格，整套界面重做为**液态玻璃（Liquid Glass）**语言：
官方 `LiquidBottomTabs` 逐字移植，Tab 图标被真实折射（含景深模糊与色散）；
卡片浮起、阴影画在圆角外侧；轻提示统一改用系统 Toast；新增可实时调参的「玻璃游乐场」。

| 首页 · 解析结果 | 画质选择 | 下载中 |
|---|---|---|
| <img src="docs/screenshots/01-home-parse.jpg" width="240" alt="首页解析结果"> | <img src="docs/screenshots/02-quality-options.jpg" width="240" alt="画质选择"> | <img src="docs/screenshots/03-downloads.jpg" width="240" alt="下载列表"> |

| 历史记录 | 首页 · 空状态 | 关于页 |
|---|---|---|
| <img src="docs/screenshots/04-history.jpg" width="240" alt="历史记录"> | <img src="docs/screenshots/05-home-empty.jpg" width="240" alt="首页空状态"> | <img src="docs/screenshots/07-about.jpg" width="240" alt="关于页"> |

**设置页**（长页面，按顺序分三段）：

| 外观 / 系统 / 下载 / 引擎 | 网络 / 登录凭据 | 进阶 / 工具 / 关于 |
|---|---|---|
| <img src="docs/screenshots/06-settings-1.jpg" width="240" alt="设置页 1"> | <img src="docs/screenshots/06-settings-2.jpg" width="240" alt="设置页 2"> | <img src="docs/screenshots/06-settings-3.jpg" width="240" alt="设置页 3"> |

> 设计规范以 `ui/theme/Tokens.kt`、`ui/theme/Color.kt` 为准；
> 本轮变更的完整清单见 [`CHANGELOG.md`](CHANGELOG.md)。

---

## 1. 这个工程解决什么

一句话：**用内置的轻量引擎换直链，用 Android 原生能力把文件稳定下载下来。**

```
粘贴链接 → 解析引擎(只出直链) → OkHttp(原生下载) → WorkManager(前台服务化) → StateFlow(UI)
```

四条硬约束在代码里的落点：

| 约束 | 落点 |
|---|---|
| 引擎只解析，不下载 | `data/resolver/YtDlpVideoResolver.kt` 只产出直链，拿到 URL 就退出 |
| 进度不许乱跳 | `DownloadState.progress` 是**纯派生值** `(视频已下+音频已下)/(视频总+音频总)`，分母在下载前一次性冻结 |
| 响应先验再落盘 | `download/SegmentDownloader.kt` 校验 Content-Type / 体积 / 魔数，拦截页一律不落盘、不进 FFmpeg |
| 下载必须带解析时的头 | `download/SegmentDownloader.kt` 原样带上引擎给的 `http_headers`，**另外单独注入会话 Cookie**（引擎给的头里没有 Cookie），少了就 403 |

> 未导入 Cookies 时，YouTube 的直链不会返回 403，而是返回一份约 2.7 MB 的
> HTML / JSON 拦截页。不校验响应的话，它会被当成视频整份下下来再进合并，
> 白白吃掉流量，产出的还是打不开的文件 ⇒ 命中即终止，并提示去设置导入 Cookies。

---

## 2. 目录结构

```
YTDown/
├── CHANGELOG.md                更新日志（按版本倒序）
├── docs/screenshots/           README 与 CHANGELOG 引用的 3.0 界面截图
├── settings.gradle.kts
├── build.gradle.kts
├── gradle.properties
├── gradle/libs.versions.toml   依赖版本集中管理
└── app/
    ├── build.gradle.kts         versionName 3.0.0 / versionCode 300
    └── src/main/
        ├── AndroidManifest.xml
        ├── java/com/ytdown/app/
        │   ├── YtDownApplication.kt
        │   ├── MainActivity.kt
        │   ├── core/           AppContainer、格式化、下载目录
        │   ├── data/
        │   │   ├── model/      DownloadState（唯一状态载体）等
        │   │   ├── local/      DataStore 设置 + JSON 任务/历史落盘
        │   │   ├── engine/     引擎安装、版本检测、热更新
        │   │   ├── resolver/   VideoResolver 契约 + 引擎实现
        │   │   └── repository/ DownloadRepository（唯一状态写入方）、CatalogRepository
        │   ├── download/       DownloadWorker、SegmentDownloader、SpeedMeter、MediaMerger
        │   └── ui/
        │       ├── theme/      颜色 / 排印 / 间距圆角动效令牌
        │       ├── components/ LiquidBottomTabs（官方液态玻璃底栏逐字移植）、GlassSurface、VideoRow、进度行、折叠文本
        │       ├── navigation/ YTDownApp（返回转场与路由）、Routes、采样节流
        │       └── screens/    home / detail / downloads / history / settings
        └── res/
            ├── values/                 英文 + 主题 + 颜色
            ├── values-zh-rCN/          简体中文
            ├── values-zh-rTW/          繁體中文
            ├── drawable/               通知图标与离线占位封面
            └── xml/                    backup / file_paths
```

> **应用图标**：本轮不提供图标资源，清单临时使用系统默认图标
> `@android:drawable/sym_def_app_icon`；相关自适应图标文件已移除，无悬空引用。
> 后续按第 7 节的设计令牌表补齐。

---

## 3. 在 Android Studio 里打开

1. `File → Open` 选择本目录，等待 Gradle Sync。
2. **若提示缺少 `gradle-wrapper.jar`**（仓库只分发文本文件，未附带二进制）：
   - 方案 A（推荐）：`Settings → Build, Execution, Deployment → Build Tools → Gradle → Gradle distribution` 选择 `gradle-8.11.1-all.zip`，Sync 即可；
   - 方案 B：本机装有 Gradle 8.11+ 时执行 `gradle wrapper --gradle-version 8.11.1` 生成 wrapper。
3. 编译产物为 debug APK，版本信息可在「设置 → 关于」查看。

环境要求：JDK 17、Android SDK Platform 36、Build Tools 34+。

---

## 4. 版本与兼容性

### 版本归档规则

**发布新版本即意味着原旧版本进入归档。** 归档是单向的：新版本发布的那一刻，
上一版本就不再是活动版本，随即归档。

> 📌 **适用范围：仅限本仓库的 Android 版。**
> 同系列的 Windows 版（WinUI 3 + .NET 8，`YouTubeDownloader`）与
> macOS 版（Swift / SwiftUI，`YouTubeMacDownloader`）是**独立仓库、独立版本线**，
> 各自按自己的节奏发布，**不受本仓库归档规则影响**——本项目发版不会导致它们归档，
> 反之亦然。三个平台共享的是产品理念与 yt-dlp 引擎底座，不是发布节奏。

| 状态 | 含义 | 安装包 | 功能 / 修复 | 引擎与 YouTube 策略适配 |
|---|---|---|---|---|
| **活动版本** | 当前最新版，唯一的维护对象 | 可下载 | 持续更新 | 跟进 |
| **归档版本** | 历史版本，仅作留档 | 保留可下载，不再更新 | **不再修复、不再新增** | **不再适配** |

归档的具体含义：

- **安装包保留** — 旧版 APK 不从分发渠道撤下，仍可下载安装，避免老设备因系统升级而失去可用版本；
- **不再维护** — 归档版本不接收 bug 修复，也不加新功能；发现的问题只在活动版本上处理；
- **不再适配** — 内置 yt-dlp 引擎会随 YouTube 反机器人策略调整而更新，
  归档版本会被钉在旧引擎上，可能随时间推移出现「解析不出」「直链 403」等**不可自行修复**的失效；
  这类问题只能通过升级到活动版本解决。
- **升级路径** — 新版在设置页的「关于」里检查版本并引导升级；
  升级后设置与下载历史保留在 `%LOCALAPPDATA%`，重装 / 更新都不会丢。

> 因此：如果你在使用某个旧版本时遇到了问题，**先升级到最新版**，
> 而不是期待旧版本被修复 —— 旧版本已经是归档状态。

### 兼容性

| 项 | 值 | 说明 |
|---|---|---|
| `minSdk` | 31 | Android 12 起 |
| `targetSdk` | 36 | 保持现有运行时行为；Android 17 (API 37) 设备上行为不变 |
| `compileSdk` | 37 | Android 17；`backdrop 2.0.1` 与 Compose 1.12.x 强制要求 |
| AGP | 9.4.1 | 内建 Kotlin（KGP 2.4.10 已在根 buildscript 钉版） |
| Gradle | 9.6.0 | AGP 9.4 的最低/默认 Gradle 版本 |
| Build-Tools | 36.0.0 | AGP 9.4 默认值 |

**为什么必须升级到 AGP 9 / compileSdk 37**：
`backdrop:2.0.1`（以及它带来的 Compose 1.12.1、core 1.19.1、navigation 2.10.2、lifecycle 2.11.0）
在 AAR metadata 中声明了 `compileSdk 37 + AGP ≥ 9.1.0`，用 AGP 8.x 会在
`:app:checkDebugAarMetadata` 阶段直接失败——这不是能绕过的配置问题。

**AGP 9 的内建 Kotlin**：
AGP 9.0 起默认启用内建 Kotlin，`org.jetbrains.kotlin.android` 插件与新 DSL 不兼容。
本工程因此**不应用**该插件，只用 `com.android.application` + `org.jetbrains.kotlin.plugin.compose`，
并在根 `buildscript` 里把 KGP 钉在 **2.4.10**（与 Compose 编译器插件严格同版）；
AGP 9 内建 Kotlin 默认只带 KGP 2.2.10，版本过低会报
"compiled with an incompatible version of Kotlin"。

预测式返回需要 Android 13+；13 以下自动退化为传统返回（系统按版本处理，无需额外分支）。
应用层不注册任何 `BackHandler` / `PredictiveBackHandler`：手势由 Navigation Compose 2.10 的
`NavHost` 内建处理器接管，转场为跟手横向滑动。

---

## 5. 解析引擎（唯一外部依赖）

引擎**已内置进 APK**（`youtubedl-android` 的 `library` + `ffmpeg` 0.19.0，
含 Python 运行时 + yt-dlp 脚本），**开箱即用**，无需先下载安装。
引擎只负责换直链，**不参与任何字节下载**。

**代理**：内置的 Python 引擎不认 Android 的系统代理设置（它只看环境变量），
而浏览器和 OkHttp 都认 ⇒ 会出现「浏览器能上 YouTube、App 却上不了」的割裂。
因此解析时会把系统代理显式喂给引擎（`--proxy`），两条路径口径一致；
真机被拒时（`Errno 111 Connection refused`）会翻译成可执行的中文提示，
并结合「活动网络是不是 VPN」指出该改哪一端，而不是把 Python 原文甩给用户。

**客户端矩阵**：YouTube 的「Sign in to confirm you're not a bot」是按 **(客户端, 出口 IP)** 判定的，
同一个出口换一个 player_client 往往就能过 ⇒ 必须多试客户端。
但**不要一个客户端跑一个进程**（每跑一次都要冷启动 Python + 引擎），
yt-dlp **一次调用内部就会把请求的所有客户端都试一遍**
（`YoutubeIE._extract_player_responses`：单个客户端出错只 warning 后 continue，
只有全部客户端都拿不到流才报错）⇒ 一次调用传逗号分隔的客户端列表，又快又覆盖得全。

客户端怎么选，依据 yt-dlp 源码 `yt_dlp/extractor/youtube/_base.py` 的 `INNERTUBE_CLIENTS`
（⚠ 下面这张表是**从源码逐个解析出来的**，不是凭印象写的 —— 凭印象会写错，见后面的踩坑记录）：

| 客户端 | 需要 JS 运行时 | 需要 GVS PO Token | 支持 cookies |
|---|---|---|---|
| `tv_samsung` / `tv` / `tv_downgraded` | 是 | **否** | 是 |
| `web` / `web_safari` / `web_embedded` | 是 | **否**（`GVS_PO_TOKEN_POLICY` 为空） | 是 |
| `visionos` / `ios_producer` | **否** | **否** | 否 |
| `mweb` | 是 | **是** | 是 |
| `android` / `android_vr` / `ios` | 是 | 是（`recommended`） | 否 |
| `tv_simply` / `web_music` / `web_creator` | 是 | **是** | 部分 |

⇒ **一次把「不需要 PO Token」的那批全交给 yt-dlp**：
`tv_samsung` → `tv` → `tv_downgraded` → `visionos` → `ios_producer` → `web_embedded` → `web_safari` → `web`。
`web` 系三个（`web_embedded`/`web_safari`/`web`）**不需要 PO Token**，是**正经主力**而不是"只有 HLS 的兜底"——
它们还是 bot 检测最宽松的一批（嵌入播放器的门槛比 `tv` 低）。
⇒ `mweb` 排在**最后**：它必须要 GVS PO Token，匿名状态下必定失败，放前面纯属白等好几秒。
⇒ 登录态另有一层过滤：yt-dlp 自动剔除不支持 cookies 的客户端（源码 `_video.py`），
  所以登录态矩阵里**不能**有 `visionos` / `ios_producer`（它们的 `SUPPORTS_COOKIES` 是 `False`）。

⚠⚠ **踩坑记录（这个坑让「已试遍客户端」变成一句假话）**：
曾在 App 层把客户端拆成「tv 组」+「web 组」两批，并在第一组报「要求登录」时 **break** 掉剩余组
（理由是"同一个 IP 基本全被拦，换客户端也是白等"）。
**结果 web 组一次都没跑过** —— 而 web 组恰恰是最可能过的那批。
日志里还写着"已试遍客户端（tv_samsung、tv、tv_downgraded、visionos、ios_producer）"，
看着像很努力地全试了，实际上把最好的退路丢掉了。
⇒ 现在**只有一组**，全部交给 yt-dlp：它内部对每个客户端失败都 `report_warning` 后 `continue`
（`LoginRequiredError` 是 `ExtractorError` 的子类，也在被捕获之列），只有**全部**失败才抛错。
⇒ 结论：**不要在 App 层按组 break**，让 yt-dlp 自己遍历；一次进程启动覆盖全部客户端，
比"拆组逐个重试"还少几次 Python 冷启动（每次 3~5 秒）。
⚠ **绝不要加 `player_skip=webpage`**：任何客户端加上它都报 "The page needs to be reloaded"，直接把解析搞挂。
遇到「这个客户端拿不到流」（Requested format is not available / DRM / 页面要重载）换下一组，
而不是直接判死刑；只有网络类错误才立即中止并翻译成可执行的中文提示。

**★ 在 App 内登录 YouTube（`AuthCookieBridge` + `YoutubeLoginDialog`）**：
「Sign in to confirm you're not a bot」只能靠**登录态**绕过，而 Android 应用**读不到浏览器的 cookie**
⇒ 传统做法是「去浏览器装扩展 → 导出 cookies.txt → 文件选择器导进来」，
门槛高、失败率高（很多人导出来的**根本不是登录态**，yt-dlp 照样当匿名处理）。
这里直接用**内嵌 WebView** 登录，登录成功后从 `CookieManager` 把 cookie 导出成 Netscape 格式的 cookies.txt：
- **WebView 与引擎共用同一个系统代理** ⇒ 出口 IP 一致（用系统浏览器登录、App 走代理会不一致）。
- **`CookieManager.getCookie()` 走 native `net::CookieMonster` + `CookieOptions::MakeAllinclusive()`**
  ⇒ **能拿到 HttpOnly** 的 cookie（`LOGIN_INFO` / `SAPISID` / `__Secure-3PSID` 全是 HttpOnly 的，
  HttpOnly 只挡 JS 读，不挡 native API 读）。
- ★ **User-Agent 必须换成不带 `wv` 标记的 Chrome UA**：WebView 默认 UA 带 `wv`，
  Google 一看就知道是 WebView，直接拒绝登录（"This browser or app may not be secure"）。
  仍被拒的机型留了「切换桌面版页面」这个逃生口。
- 导出格式：domain 写 `.youtube.com`（带前导点才能匹配 `www.`/`m.` 所有子域），
  `secure=TRUE`，`expires=0`（会话 cookie，不过期判断）。判定口径与 yt-dlp 的 `is_authenticated` 一致：
  **必须同时有 `LOGIN_INFO` 和 `SAPISID`/`__Secure-1PAPISID`/`__Secure-3PAPISID` 之一**。

★ **实测结论（同一台 vivo / AWS 新加坡出口，2026-12-03）**：
| 条件 | 结果 |
|---|---|
| 匿名 + 旧版客户端矩阵（只有 tv 系，`web` 组被 break 掉） | ❌ `Sign in to confirm you're not a bot` |
| 匿名 + **修好的矩阵**（8 个客户端一次跑完，含 `web_embedded`/`web_safari`/`web`） | ❌ 仍被拦 |
| **登录态**（App 内 WebView 登录导出 cookies）+ 修好的矩阵 | ✅ **解析成功**，28 个可用格式，下载完成并发布到相册 |

⇒ **光换客户端不够，必须有登录态**；而登录态用 App 内 WebView 一次登录就能拿到，
**不用装浏览器扩展、不用导文件、不用手动复制**。
⇒ 顺带验证了 `CookieManager.getCookie()` 确实能拿到 HttpOnly cookie：
导出的 25 条里有 `LOGIN_INFO` + `SAPISID` + `__Secure-3PSID` + `__Secure-3PSIDTS` 全套。

**出口 IP 要摊开给用户看（`EgressProbe`）**：
风控是按**出口 IP 的信誉**判的，机房段（AWS / Hetzner / OVH / 机场中转）几乎**必被拦**，
住宅 IP 基本都能过。但用户在 App 里只看得到「解析失败」，根本不知道自己挂在机房 IP 上
⇒ 把它探出来（走**和引擎一样的代理**，查 ipinfo / ipapi），并按运营商名判断是不是数据中心，
直接告诉用户「这是机房 IP，换个住宅节点就行」。
探测结果带 30 分钟 TTL；解析开始时后台预取一次，失败提示里就能直接给出出口 IP 与所在地。

**网络路径也要一起试（代理 ↔ 直连）**：风控是按 **出口 IP** 判的，而出口 IP 由走哪条路决定。
Clash / 机场节点多半是**机房段**（必被拦），手机的直连出口常常是**住宅 IP**（能过）⇒
解析被风控时**自动再走一遍直连**（`--proxy` 不喂），这是除了 cookies 之外最有效的一招。
⚠ **TUN 模式例外**：Clash 挂 TUN 时「不喂代理」那条路其实也走隧道，出口 IP 完全一样
⇒ 自动模式下不重复试（省一轮等待）；用户手动点「直连重试」时仍然照试。

**PO Token（进阶，可留空）**：YouTube 现在对 `web` / `mweb` / `android` 客户端的
自适应流强制校验 GVS PO Token，没有 Token 这些流会被直接丢弃（甚至判成机器人）。
设置页「进阶 → YouTube PO Token」可填一个令牌（`web.gvs+<base64url>`），
App 会拼成 `--extractor-args "youtube:player_client=…;po_token=web.gvs+…"`。
⚠ `--extractor-args` **同一个 key 只能给一次**（给两次后者覆盖前者）⇒ 两个参数必须拼在同一个值里。

⚠ **`--remote-components` 只有新引擎认识**：APK 内置的 yt-dlp（2025.09.26）根本没有这个选项，
yt-dlp 会直接 `no such option` 退出 ⇒ **所有**解析全挂。
⇒ 引擎一旦回退到内置版本，必须自动去掉这个选项（`remoteComponentsSupported` 标记 + 立刻重试）。

**JS 运行时在 Android 上是有的**：引擎库内置 `libqjs.so`（QuickJS 2025-04-26，支持 `--script`），
并会自动加 `--js-runtimes quickjs:<nativeLibraryDir>/libqjs.so` ⇒ yt-dlp 判定有 JS 运行时，
走的是 `_DEFAULT_CLIENTS`（含 `tv_samsung`），而不是「无 JS 兜底集」（只剩 `visionos`）。
挑战求解脚本（yt-dlp-ejs）来自独立的 `yt-dlp-ejs` 包：官方发行版一般已内置，
万一没带则用 `--remote-components ejs:github` 让它从 GitHub 拉一次并缓存。
另开 `--cache-dir`：player JS（约 1MB）只下一次，解析快很多。

**两种模式，别搞混**：匿名（没导入 cookies）与登录态（导入且是有效登录态）**能用的客户端不同**——
yt-dlp 在带 cookies 时会自动剔除不支持 cookies 的客户端（源码 `_video.py`：
`unsupported_clients = [c for c in requested_clients if not INNERTUBE_CLIENTS[c]['SUPPORTS_COOKIES']]`）。
所以解析与下载必须同源：登录态只用支持 cookies 的客户端。

⚠⚠⚠ **「导了 cookies 也照样下不了」的三个根因（实测踩出来的，逐条都对着源码）**：

**① 下载请求里根本没有 Cookie（最大的一条）**
yt-dlp 源码 `_calc_headers()`（`yt_dlp/YoutubeDL.py`）里有这么一段：
```python
# The `Cookie` header is removed to prevent leaks and unscoped cookies.
res.pop('Cookie', None)
```
它**故意**把 Cookie 从 `http_headers` 里摘掉（防泄漏到别的域），改放到 `info_dict['cookies']` 字段。
而引擎库给我们的映射器 `VideoFormat` **只暴露 `httpHeaders`、不暴露 cookies**。
⇒ 我们自己的 OkHttp 下载器**天然拿不到会话 Cookie** ⇒
  登录态解析出来的**鉴权直链**，下载时照样 403。
⇒ **解法**：App 侧从 cookies.txt 自己拼一份 `Cookie` 头，
经 `ResolvedStream.sessionCookie` 传到 `SegmentDownloader.download(sessionCookie = …)` 注入请求。
（实测日志：修复前 `会话 Cookie：0 字符` ⇒ 修复后 `会话 Cookie：2170 字符`。）

**② 浏览器导出的 SID 家族在 `.google.com` 域，yt-dlp 取不到**
yt-dlp 判定登录态时只取 `https://www.youtube.com` 的 cookie
（`_youtube_cookies` ⇒ `get_cookies_for_url('https://www.youtube.com')`）。
而浏览器真实导出时：`LOGIN_INFO` 在 `.youtube.com`，**`SAPISID` / `__Secure-1PAPISID` /
`__Secure-3PAPISID` 在 `.google.com`** ⇒ 取不到 SID ⇒ `is_authenticated == False`
⇒ yt-dlp 把登录态当匿名处理 ⇒ **照样撞 bot 检测**。
用 yt-dlp 自己的 `YoutubeDLCookieJar` 实测：
```
原始导出：  www.youtube.com 拿到 2 条 → is_authenticated = False
规范化后：  www.youtube.com 拿到 5 条 → is_authenticated = True
```
⇒ **解法**：导入时把 `youtube.com` / `google.com` 域的条目统一成 `.youtube.com` + `TRUE`
（`CookieStore.normalizeCookieFile`），保证引擎一定能取到。
★ App 内 WebView 登录导出的 cookies 本来就全写 `.youtube.com`，所以那条路径不受影响。

**③ 解析与下载可能走不同的出口 IP**
YouTube 的 CDN 直链里带 `ip=` 参数，**与解析时的出口 IP 绑定**。
而解析是会**回退**的：代理路径被风控 → 改走直连 → 解析成功。
此时直链的 `ip=` 是**直连出口**，若下载器还按代理走 ⇒ 出口 IP 对不上 ⇒ 403 / 断流。
⇒ **解法**：解析阶段记录「实际生效的路径」（`YtDlpInfo.resolvedPath`），
经 `ResolvedStream.resolvedPath` 传到下载阶段，下载按**同一条路径**建 OkHttp 客户端
（`AppContainer.buildHttpClient(proxy)`）。

★ 附带修掉的两处客户端矩阵错误（也是照源码核对的）：
- 登录态矩阵里原本含 `visionos` / `ios_producer` ⇒ 它们的 `SUPPORTS_COOKIES` 是 `False`
  ⇒ **yt-dlp 在登录态下会自己把它们剔掉**（源码 `_video.py`），列进去纯属浪费。
- `web` / `web_safari` / `web_embedded` 的 `GVS_PO_TOKEN_POLICY` 是**空的** ⇒
  它们**不需要** PO Token，是正经主力（之前误以为需要，白白少用了三个最宽松的客户端）。
  真正必须要 GVS PO Token 的是 **`mweb`**（`required=True`）⇒ 它只能排最后。

**引擎要跟得上**：YouTube 改反爬规则后，**旧引擎的提取器会被直接拦**。
内置的 yt-dlp 是 2025.09.26，最新已到 2026.11.x ⇒ 设置页「立即更新」可热更新脚本
（下载 GitHub Release 的 `yt-dlp` 资产、校验 SHA-256、同目录暂存后原子替换、失败回滚到上一份可用引擎）。

⚠ **提示语要分清「引擎问题」「IP 问题」和「缺登录态」**：
三者症状完全一样（都是 `Sign in to confirm you're not a bot`），
但药方完全不同 ⇒ 提示语必须**一次把三件事说全**：
① 出口 IP 是多少、是不是机房段（`EgressProbe`）；
② 当前有没有登录态（`AuthCookieBridge` / `CookieReport`）；
③ 客户端矩阵已经试了哪些（别再写"已试遍客户端"这种假话）。
★ 实测里发现**匿名 + 全客户端矩阵照样被拦**，所以**首选动作永远是"登录 YouTube"**，
不是"换客户端"、也不是"去点立即更新"。

⚠ **提示语要分清「引擎问题」和「IP 问题」**：引擎已是最新却仍被拦 ⇒ 是 YouTube 对**出口 IP** 的风控
（机房 / 共享代理段基本必被拦），这时让用户「去点立即更新」纯属误导；
提示语要说清已试遍哪些客户端、当前出口走的是哪个代理，并给出「换住宅节点 / 导入 cookies / 稍后重试」三条路。

⚠ **版本号必须从 zipapp 里读**：官方发布的 `yt-dlp` 资产是 **zipapp**
（`#!/usr/bin/env python3` + ZIP 归档），版本号在压缩包内的 `yt_dlp/version.py`，
文件开头那几十行是二进制 ⇒ 正则扫文件头**永远读不到**。
读不到就只能退回 `YoutubeDL.version()`（库自己 updater 的 SharedPreferences 缓存），
而我们用的是自有更新流程、从不写那个缓存 ⇒ 「点了立即更新、提示已更新，设置页还显示旧版本」。
现在统一由 `EngineScriptVersion` 解 zipapp 取 `__version__`，**以磁盘上的文件为准**；
更新完成后还会**回读文件校验版本**，对不上直接判失败（绝不报假成功），并把版本同步回库的缓存。

版本检查地址在 `app/build.gradle.kts` 的 `ENGINE_MANIFEST_URL`，
默认指向 yt-dlp 官方 GitHub Release API：

```
https://api.github.com/repos/yt-dlp/yt-dlp/releases/latest
```

- 自动检测：**每次进入应用**检查一次，**只检测不静默安装**；
  检查过程有**可见反馈**（弹「正在检查引擎版本…」），否则那几秒联网等待看着就像卡死；
  弱网时限时 25s，超时给明确提示，不让弹窗无限挂着；
- 手动更新：设置页「立即检查 / 立即更新」，下载后校验 SHA-256、同目录暂存后原子替换，
  装完回读文件校验版本（不一致直接判失败），失败自动回滚到上一份可用引擎；
- 想换别的解析后端：实现 `VideoResolver` 接口后在 `AppContainer.videoResolver`
  处替换实现即可，UI 与下载层零改动。

**解析失败用弹窗而不是 Snackbar**：失败提示很长（成因 + 该换节点还是该导 cookies），
Snackbar 只有一屏高、还会被底栏挤掉后半截 ⇒ 用户只看得到「失败了」看不到「怎么办」。
弹窗可滚动，并挂一排**可执行的动作**：
「重试」（同条件再跑一遍）、「直连重试」（不喂代理，出口 IP 换一条）、
「导入 Cookies」（直接拉起系统文件选择器，导完**自动重新解析**）、
「立即更新」（有新引擎时出现）、「关闭」。

⚠ **cookies 的提示不能给内部目录路径**：`/data/user/0/<pkg>/files/...` 普通用户根本进不去
（没有 root 写不进去）⇒ 提示只能指向「设置 → Cookies → 导入」这个入口，
或给**外部目录**（`Android/data/<pkg>/files/cookies/cookies.txt`，文件管理器能进）。

**轻提示统一用系统 Toast**：Material3 的 Snackbar 在**浅色主题**下是一块几乎纯黑的底，
贴在浅色界面上非常突兀 ⇒ 全工程改用 Android 原生的系统 Toast（`showSystemToast`），
跟随系统深浅色、不与自己的 UI 打架。

下载目录：成品经 MediaStore 发布到 `Movies/YTDown`（视频）与 `Music/YTDown`（音频），
相册 / 音乐 App 里直接可见，无需任何存储权限。

---

## 6. 三个关键算法

**进度（字节加权，单调不回退）**

```kotlin
progress = (videoBytes + audioBytes) / (videoTotalBytes + audioTotalBytes)
```

- 分母在进入 `DOWNLOADING` 前冻结：分片响应的 `Content-Length` 只接受第一次有效值；
- 字节计数只增不减，跨进程重试同样单调；
- UI 侧 `animateFloatAsState` 200ms 过渡，状态流 `sample(500)` 节流。

**网速（1 秒滑动窗口瞬时值）**

```kotlin
speed = (当前已下载字节 - 1 秒前已下载字节) / 实际间隔
```

首次采样直接返回 `0`，不做全程平均、不延迟显示；采样点每秒刷新一次。

**重试语义**

- 失败后「重试」：清空分片文件与计数，从头再来；
- 暂停后「继续」：保留分片文件与计数，走 HTTP Range 断点续传，进度从原处接着走。

---

## 7. 设计约束速查

| 项 | 值 |
|---|---|
| 间距 | 4 / 8 / 12 / 16 / 24 |
| 圆角 | 6 / 10 / 16 |
| 动效 | `CubicBezierEasing(0.2f, 0f, 0f, 1f)`，120 / 200 / 320ms |
| 主色 | 朱砂 `#C2410C` + 青玉 `#256E62`（≤2 个），其余全中性灰 |
| 亚克力 Dock | **官方 `LiquidBottomTabs` 的 5 个文件逐字移植**（backdrop 2.0.1 + kyant-shapes 1.2.1）：三层叠加（玻璃条 / 隐形图标行录背景 / 水滴玻璃块消费 `CombinedBackdrop`）→ Tab 图标被玻璃折射；手势与逆变换逻辑一字未改，只替换 3 Tab / 中文 / Material 图标 / 配色，色散模糊折射用官方默认值 |
| 触控区 | ≥ 48dp |
| 字体 | 平台系统字型，不打包第三方字体 |

> ℹ️ 规范条目以本表与代码里的 `ui/theme/Tokens.kt`、`ui/theme/Color.kt` 为准。

---

## 8. 当前 mock 与待接入项

- 首页列表：只放**用户自己解析出来的**条目（`CatalogRepository` 只接受 `upsert`，
  没有预置假数据）；空列表时显示空状态；
- 搜索 / 排行榜：接口已抽象（`CatalogRepository`），接入真实 API 时替换实现；
- 音视频合并：**内置 ffmpeg**，`-c copy` 无转码合并为单文件；
  合并失败则保留「视频 + 音频」双文件，不让任务失败；
- 内置播放器：3.0.0 不做。

---

## 9. 依赖版本一览

Kotlin 2.4.10 · AGP 9.4.1 · Gradle 9.6.0 · Compose BOM 2026.09.00（UI 1.12.1 / Material3 1.4.0）·
activity 1.13.0 / activity-compose 1.13.0（预测式返回要求 activity ≥ 1.6.0、activity-compose ≥ 1.8.0）·
navigation-compose 2.10.2 · navigationevent 1.1.2 · work-runtime 2.12.0 ·
datastore-preferences 1.1.2 · okhttp 4.12.0 · coroutines 1.10.1 · coil 2.7.0 ·
**backdrop 2.0.1**（Kyant0 / AndroidLiquidGlass，液态玻璃：真实折射 + 景深模糊 + 色散）

> **为什么工具链升了级**：`backdrop:2.0.1` 的二进制元数据是 Kotlin **2.4.10**、要求 Compose UI **≥ 1.12.0**，
> 与原来的 Kotlin 2.1.0 / Compose 1.7.8 不兼容（会报 "compiled with an incompatible version of Kotlin"）。
> 因此 Kotlin / Compose BOM / AGP / Gradle 一并升级到满足其要求的版本。

---

## 10. 前台服务类型（Android 14+ 合规）

下载任务跑在 WorkManager 的 `SystemForegroundService` 里。**从 Android 14（API 34）起，
面向 34+ 的应用必须为每一个前台服务声明类型**，否则调用 `startForeground()` 会抛 `SecurityException`。

官方对 `dataSync` 类型的定义就是「Data upload or download」——正好对应本 App
「用户点击下载 → 原生 OkHttp 写入文件」的行为，所以选 `dataSync`（**不需要** `specialUse`，
那个类型要额外写 `<property>` 使用场景说明）。

### 代码侧三要件（缺一不可）

| # | 位置 | 内容 |
| --- | --- | --- |
| ① | `AndroidManifest.xml` | `<service android:name="androidx.work.impl.foreground.SystemForegroundService" android:foregroundServiceType="dataSync" tools:node="merge" />` |
| ② | `AndroidManifest.xml` | `<uses-permission android:name="android.permission.FOREGROUND_SERVICE_DATA_SYNC" />` |
| ③ | `download/DownloadWorker.kt` | `ForegroundInfo(id, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)` |

①里的 `tools:node="merge"` 是关键：`androidx.work` 库**自带**了同名 service 的声明，
但**不含** `foregroundServiceType`，所以必须由应用侧合并补上；少了 `merge` 会与库的声明冲突。

### Android 15+ 的额外限制

官方明确：**面向 Android 15+ 的应用不允许从 `BOOT_COMPLETED` 广播接收器启动 `dataSync` 前台服务**。
设备重启后 WorkManager 会恢复未完成的任务，此时 `setForeground()` 可能抛
`ForegroundServiceStartNotAllowedException`。`DownloadWorker` 已兜住这一条：把任务明确标记为
**失败并提示重试**，而不是让 worker 崩掉、在下载列表里留下永远卡住的僵尸任务。

### Google Play 上架时还要做的一件事（不在代码里）

Play Console 要求为**每一个**你声明的前台服务类型提供 **justification（用途说明）**，
否则审核会被打回。对本 App：

- 声明的类型：`dataSync`
- 建议的 justification：**「用户主动发起的文件下载 / 用户发起的传输操作」**
  （对应 Play 对 `dataSync` 的可选理由 "User-initiated file transfer" / "Transferring files"）
- 同时在 Play Console 的 **Data safety** 里如实申报：下载流量会**离开设备**到 YouTube（CDN），
  应用**不收集**任何数据。

另外提醒：`dataSync` 在 Android 15+ 有**每 24 小时累计 6 小时**的运行上限（超时后系统会
`onTimeout` 并停掉服务）。单个视频下载远达不到，但批量下载时需要留意。
