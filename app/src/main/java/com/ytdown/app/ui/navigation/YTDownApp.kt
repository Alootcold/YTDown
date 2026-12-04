package com.ytdown.app.ui.navigation

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.ytdown.app.R
import com.ytdown.app.core.AppContainer
import com.ytdown.app.core.Formatters
import com.ytdown.app.core.MediaStorePublisher
import com.ytdown.app.data.engine.EngineCheckResult
import com.ytdown.app.data.engine.EngineCheckState
import com.ytdown.app.data.engine.YtDlpManager
import com.ytdown.app.data.model.AppSettings
import com.ytdown.app.data.model.DownloadErrorKind
import com.ytdown.app.data.model.DownloadFormat
import com.ytdown.app.data.model.HistoryEntry
import com.ytdown.app.data.model.VideoItem
import com.ytdown.app.data.model.DownloadOption
import com.ytdown.app.data.model.DownloadOptionKind
import com.ytdown.app.data.local.EgressProbe
import com.ytdown.app.data.local.NetworkStatus
import com.ytdown.app.data.local.readNetworkStatus
import com.ytdown.app.data.resolver.ResolveRequest
import com.ytdown.app.ui.components.CARD_ENTER_SCALE
import com.ytdown.app.ui.components.DOCK_MARGIN
import com.ytdown.app.ui.components.DockDestination
import com.ytdown.app.ui.components.EngineCheckingDialog
import com.ytdown.app.ui.components.EngineUpdateAvailableDialog
import com.ytdown.app.ui.components.FormatOptionDialog
import com.ytdown.app.ui.components.LiquidBottomTab
import com.ytdown.app.ui.components.LiquidBottomTabs
import com.ytdown.app.ui.components.ParseErrorDialog
import com.ytdown.app.ui.components.YoutubeLoginDialog
import com.ytdown.app.ui.components.dockLog
import com.ytdown.app.ui.components.rememberSamplingBackdrop
import com.ytdown.app.ui.components.showSystemToast
import com.ytdown.app.ui.theme.LocalDockPalette
import com.ytdown.app.ui.screens.detail.VideoDetailScreen
import com.ytdown.app.ui.screens.downloads.DownloadsScreen
import com.ytdown.app.ui.screens.history.HistoryScreen
import com.ytdown.app.ui.screens.home.HomeScreen
import com.ytdown.app.ui.screens.settings.AboutScreen
import com.ytdown.app.ui.screens.settings.FormatConverterScreen
import com.ytdown.app.ui.screens.settings.GlassPlaygroundScreen
import com.ytdown.app.ui.screens.settings.SettingsScreen
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.ytdown.app.ui.theme.Spacing
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.File

/**
 * 转场日志 tag：`adb logcat -s YTDownTransition`
 *
 * 每次转场都会打印**实际走的分支**与**实际算出的偏移**，
 * 用来把「方向对不对」从肉眼观感变成可核对的事实。
 */
private const val TRANSITION_LOG_TAG = "YTDownTransition"

/**
 * App Store 式「卡片浮现」转场的整段时长（毫秒）。
 *
 * ⚠️ **全工程只用这一根时间轴**：前进、返回、预测式返回全部 320ms，
 * 改动会让手感整体漂移，动它之前先问用户。
 */
private const val CARD_TRANSITION_MILLIS = 320

/**
 * 新页浮现时的**初始缩放**：[CARD_ENTER_SCALE] = 0.9 ⇒ 从 90% 放大到 100%。
 *
 * 取 0.9 而不是更小：再小就会露出大片底层内容，观感从「卡片浮现」变成「弹窗」。
 *
 * ⚠️ 常量本体在 `ui/components/CardSurface.kt`：那里的圆角 / 阴影补偿要用
 *   **同一个值**反推「视觉半径」，两边一旦不是同一个数，圆角会被缩放再缩一次。
 */
/**
 * 新页浮现时的**竖向偏移比例**：偏移量 = 屏高 / 15。
 *
 * 只做很小的下沉位移（≈ 屏高 6.7%）：再多就变成「从下方推上来」，
 * 少了又看不出「浮起来」的重量感。
 */
private const val CARD_ENTER_OFFSET_DIVISOR = 15

/**
 * 手动「立即检查」的网络超时（毫秒）。
 *
 * 弱网 / 代理不通时，OkHttp 自己的 20s 连接 + 30s 读取会把用户晾在原地；
 * 加个上限，至少能给一句明确的「检查超时」。
 */
private const val MANUAL_CHECK_TIMEOUT_MILLIS = 25_000L

/**
 * 底层页退场后保底的不透明度。
 *
 * 底层页**只变暗，绝不缩小**（没有 scaleOut）：缩小的底层页会露出根层底色
 * ⇒ 那就是「黑边」。停在 0.8 ⇒ 内容轻微后退，底色仍与根层同色 ⇒ 看不见缝。
 */
private const val UNDERLAY_ALPHA = 0.8f

/**
 * 卡片浮现的**缩放中心**：`x = 0.5`（水平正中）、`y = 0.8`（竖向 80% 处，屏幕偏下方）。
 *
 * ★ 这一个参数决定了整个观感：
 *   默认的 `TransformOrigin.Center`（0.5, 0.5）⇒ 页面从**屏幕绝对正中心**放大
 *   ⇒ 观感是「全局镜头拉伸 / 整个世界在推拉」，**不像卡片浮现**。
 *   把锚点压到 80% 高度 ⇒ 卡片像是**从偏下方的位置浮起来**，
 *   上方留白被「推开」得更多、下方几乎不动 —— 这正是 Apple App Store 点开应用的手感。
 *
 * ⚠ 前进（`enterTransition`）与返回（`popExitTransition`）**必须用同一个锚点**，
 * 否则前进是「从下方浮起」、返回是「缩回正中心」⇒ 一进一出不对称，一眼就露。
 */
private val CardScaleOrigin = TransformOrigin(0.5f, 0.8f)

/**
 * 缩放 / 透明度用的**定速**曲线。
 *
 * 🚨 这里**必须是 tween，不准是 spring**：
 * `scaleIn` / `scaleOut` 的默认 spec 是 `spring(visibilityThreshold = Scale(0.01f))`
 * ⇒ 缩放会冲过 1.0 再弹回来（过冲 ≈ 1%）= 用户说的「抽风」。
 * `tween` 严格单调收敛到终点，全程不回弹、不抖。
 */
private val CardScaleSpec = tween<Float>(
    durationMillis = CARD_TRANSITION_MILLIS,
    easing = FastOutSlowInEasing,
)

/** 竖向位移用的**定速**曲线（与缩放同一条时间轴 ⇒ 三者严格同步）。 */
private val CardOffsetSpec = tween<IntOffset>(
    durationMillis = CARD_TRANSITION_MILLIS,
    easing = FastOutSlowInEasing,
)

/**
 * 预测式返回（手势跟手档）的曲线：**同样 320ms、同样不用弹簧**，
 * 但 easing 必须是 [LinearEasing]。
 *
 * ⚠️ 原因与主转场不同：预测式返回是 **seekable** 转场，
 * `SeekableTransitionState.seekToFraction()` 把「手指走了多少」映射到时间轴，
 * 非线性 easing 会让「手指走 50%、页面走 87%」—— 那就不叫跟手了。
 * `LinearEasing` 仍是定速 tween，无过冲、不抽风。
 */
private val PredictiveScaleSpec = tween<Float>(
    durationMillis = CARD_TRANSITION_MILLIS,
    easing = LinearEasing,
)

/** 预测式返回的竖向位移曲线（跟手 ⇒ 线性）。 */
private val PredictiveOffsetSpec = tween<IntOffset>(
    durationMillis = CARD_TRANSITION_MILLIS,
    easing = LinearEasing,
)

/**
 * 转场日志闸门：**同一个转场分支只打一次**。
 *
 * ⚠️ 偏移 lambda（`initialOffsetY` / `targetOffsetY`）在动画的**每一帧**都会被调用 ——
 * 源码 `EnterExitTransition.kt` 里它们是 `DeferredAnimation.animate()` 的
 * **目标值提供者**（`slideTargetValueByState(it, target)`），每帧求值一次。
 * 而 `Log.d` 是**同步写 logcat**，每帧写一次日志 = 自己制造卡顿。
 * ⇒ 这里做去重：每次导航换一个新 token，同一分支只在第一次调用时真正写日志。
 */
private class TransitionLogGate {
    private var token = 0

    /**
     * 已输出过的分支（存的是 `"$token#$key"`）。
     *
     * ⚠️ 之前这里是单个 `lastKey: String`，**去重根本不生效**：
     *   一次转场里 `FORWARD.enter` 与 `FORWARD.exit` 是**交替**被调用的
     *   （两个 slide lambda 每帧各求值一次）⇒ `lastKey` 每次都不同
     *   ⇒ 两个分支**每帧各写一次** dock.log ⇒ 转场期间一直在做文件 I/O，
     *      正好在要评估「转场是否顺滑」的时候给转场加压。
     *   ⇒ 改成**按分支累积的集合**，`newToken()` 时整体清空，
     *      语义与注释里写的「同一分支只打一次」完全一致。
     */
    private val seen = mutableSetOf<String>()

    /** 一次新导航开始时调用，旧的去重记录作废。 */
    fun newToken() {
        token++
        seen.clear()
    }

    /** 同一分支只在首次调用时输出。 */
    fun once(key: String, message: () -> String) {
        if (!seen.add("$token#$key")) return
        val text = message()
        Log.d(TRANSITION_LOG_TAG, text)
        // ⚠️ vivo ROM 默认过滤 app 的 Log.d，logcat 根本看不到 ⇒ 同时写一份到
        //    应用自己的 dock.log（run-as 可读），这台机器上只有这条路能取证。
        dockLog("TR $text")
    }
}

/**
 * 应用导航容器。
 *
 * 关键点：
 * - 底部 Dock 只有首页 / 下载 / 历史三项，且**悬浮**在内容之上；
 * - 设置与关于是普通页面，由首页右上角菜单进入；
 * - **返回事件一律不拦截**：Navigation Compose 2.10 的 `NavHost` 内部已经注册了
 *   系统预测式返回处理器（`NavHostEventHandler`），应用层再挂
 *   `BackHandler` / `PredictiveBackHandler` 只会抢走手势；
 * - 下载状态经 `sample(500)` 节流后进入 UI。
 */
@OptIn(ExperimentalAnimationApi::class)
@Composable
fun YTDownApp(
    container: AppContainer,
    initialSharedLink: String? = null,
) {
    val navController = rememberNavController()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    val settings by container.settingsStore.settings
        .collectAsStateWithLifecycle(initialValue = AppSettings())

    val states = collectSampled(container.downloadRepository.states)

    // ★ 被上游拦截的下载：**立刻**给一次明确提示（系统 Toast）。
    //   只让用户在下载列表里看到一行红字是不够的 —— 他根本不知道
    //   该去「设置 → Cookies」导入 Cookies 才会好。
    //   `notified` 记住已提示过的任务 ⇒ 同一次失败只弹一次；
    //   任务被重试后离开 FAILED ⇒ 自动从集合里消失 ⇒ 再失败还会再弹。
    val notifiedBlocked = remember { mutableStateOf(emptySet<String>()) }
    LaunchedEffect(states) {
        val blocked = states.values
            .filter { it.isFailed && it.errorKind == DownloadErrorKind.BLOCKED }
            .map { it.taskId }
            .toSet()
        val fresh = blocked - notifiedBlocked.value
        notifiedBlocked.value = blocked
        if (fresh.isNotEmpty()) {
            showSystemToast(context, context.getString(R.string.error_blocked_cookies), long = true)
        }
    }
    val history by container.historyStore.entries
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val engineRelease by container.engineManager.availableRelease
        .collectAsStateWithLifecycle(initialValue = null)
    // ★ 引擎检查的**过程状态**：启动时先弹「正在检查引擎版本…」，
    //   检查完再决定是「已是最新」还是「发现新版本（问用户要不要装）」。
    val engineCheckState by container.engineManager.checkState
        .collectAsStateWithLifecycle(initialValue = EngineCheckState.Idle)
    // ★ 引擎版本：展示的是**磁盘上真实**的版本（引擎脚本是 zipapp，
    //   版本号只能从文件里读；设置项里的缓存值可能滞后）。
    var liveEngineVersion by remember { mutableStateOf<String?>(null) }
    // 用户点「稍后」之后，就别再为**同一个版本**反复弹更新提示了
    // （rememberSaveable ⇒ 转屏 / 重建也不会又弹一遍）
    var dismissedEngineUpdate by rememberSaveable { mutableStateOf<String?>(null) }
    // 用户手动关掉「正在检查引擎版本…」后，就别再为**同一次**检查弹回来
    // （弱网时检查最长 25 秒，不能把人锁在门口）
    var engineCheckDismissed by remember { mutableStateOf(false) }

    // ★★ 首次进入应用 → 立刻检查引擎版本，并把过程**显式告诉用户**。
    //
    //   为什么必须有这个反馈：检查要联网（GitHub），可能好几秒；
    //   这段时间界面「什么都没发生」，用户只会以为 App 卡死 / 点了没反应。
    //   ⇒ 弹一个「正在检查引擎版本…」的窗，明确说出系统在忙什么。
    //
    //   触发点放在**界面层**（而不是 Application 的后台协程）：
    //   后台悄悄做的话用户完全感知不到，检查结果也就没人知道。
    LaunchedEffect(Unit) {
        // ★ 读**持久化**的值，而不是界面上那份 State：
        //   `collectAsStateWithLifecycle` 的 initialValue 是**默认值**
        //   （自动检查 = 开），用户明明关掉了，首帧读到的还是「开」
        //   ⇒ 会白检查一次、还会弹一次「正在检查引擎版本…」。
        val persisted = container.settingsStore.current()
        if (persisted.autoEngineUpdateEnabled) {
            container.engineManager.checkForUpdateAtLaunch(persisted.engineManifestUrl)
        }
    }

    // 检查结论：**没有新版本**时用一条轻提示带过（不打扰）；
    //   有新版本时交给弹窗问用户（见根 Box 末尾的弹窗）。
    LaunchedEffect(engineCheckState) {
        when (val state = engineCheckState) {
            EngineCheckState.Idle -> Unit

            // 又开始一次检查 ⇒ 重新允许弹「正在检查…」（上一次被关掉的算数作废）
            EngineCheckState.Checking -> engineCheckDismissed = false

            is EngineCheckState.Finished -> when (val result = state.result) {
                // 有新版本 → 由弹窗处理（弹窗要问「要不要现在装」）
                is EngineCheckResult.UpdateAvailable -> Unit
                is EngineCheckResult.UpToDate ->
                    showSystemToast(context, context.getString(R.string.settings_engine_up_to_date))
                is EngineCheckResult.Failed ->
                    showSystemToast(
                        context,
                        context.getString(R.string.engine_check_failed, result.message),
                        long = true,
                    )
                EngineCheckResult.NotInstalled ->
                    showSystemToast(context, context.getString(R.string.engine_not_ready))
            }
        }
    }
    // 玻璃材质参数：内存态实时下发，滑杆拖动即刻改变底栏材质
    val glassParams by container.glassParamsStore.params.collectAsStateWithLifecycle()

    // 解析完成后待用户选择画质的方案；null = 没有弹窗
    var pendingFormat by remember { mutableStateOf<PendingFormat?>(null) }

    // ★ 解析失败弹窗的内容（null = 不显示）。
    //
    //   为什么是弹窗而不是 Snackbar：失败提示很长（要说明成因 + 给可执行的下一步），
    //   Snackbar 只有一屏高、还会被底栏挤掉一截 ⇒ 用户只看得到「失败了」，
    //   看不到「怎么办」，等于白写。
    //
    //   为什么挂在**根层**（不属于任何页面）：挂在首页里的话，用户切一下 Tab
    //   页面就被销毁 ⇒ 错误提示会莫名其妙消失。
    var parseError by remember { mutableStateOf<ParseError?>(null) }

    // ★ 「导入 Cookies」时记下**原来那条链接**：导入成功后自动重新解析它。
    var pendingCookieRetryLink by remember { mutableStateOf<String?>(null) }

    // ★ 「在 App 里登录 YouTube」的弹窗开关。
    //   登录成功后自动把会话写成 cookies.txt，并重解析**原来那条链接**。
    var showLoginDialog by remember { mutableStateOf(false) }

    // ★ cookies 状态刷新信号：登录 / 导入 / 清除之后自增，
    //   设置页靠它刷新「已导入 / 是否登录态」的展示。
    var cookieRefreshSignal by remember { mutableIntStateOf(0) }

    // ⚠️ **首帧兜底**：冷启动第一帧 `currentBackStackEntryAsState()` 返回 **null**
    //   （源码：`currentBackStackEntryFlow.collectAsState(null)` —— 导航栈还没建立）。
    //   ⇒ 这里兜底成起始页 [Routes.HOME]，理由有两条：
    //     ① 底栏**第一帧就在**（不会先缺一块、再「跳」出来）；
    //     ② 玻璃的采集源第一帧就选对（首页列表源，而不是根层底图）。
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: Routes.HOME

    // 「预测式返回」开关：**先在 composable 体内读成普通值**再喂给转场 lambda。
    //
    // ⚠ NavHost 的转场 lambda 不是 composable 作用域，在那里直接读 `settings`
    //   会建立快照订阅 ⇒ 动画每变一阶段 NavHost 就重组。
    val predictiveBackOn = settings.predictiveBackEnabled

    // ★★ 一层 / 二层的**唯一判定**（显式白名单）★★
    //
    //   一层（首页 / 下载 / 历史）：底栏是**活的**，负责在这三个页面之间切换；
    //   二层（详情 / 设置 / 关于 / 玻璃游乐场）：底栏**彻底不渲染**。
    //
    // ⚠ 为什么用**显式白名单**、而不是「当前路由是不是 Dock 的目标」反推：
    //   白名单是「一层」这一定义的**唯一出处**。将来新增任何二级页面，
    //   默认**不在**白名单里 ⇒ 底栏自动不渲染，不需要记得改第二个地方。
    val isFirstLevelPage = currentRoute == Routes.HOME ||
        currentRoute == Routes.DOWNLOADS ||
        currentRoute == Routes.HISTORY

    // 液态玻璃：**根层兜底源 + 每页一个列表源**。
    //
    // ① rootBackdrop —— 官方 `BackdropDemoScaffold` 的角色：一层**全屏不透明**的底图，
    //    放在 NavHost **之外**。于是：
    //    - NavHost 的转场动画（graphicsLayer 平移）**永远碰不到它**，
    //      玻璃层不会因为动画而采样错位；
    //    - 它录进副本的是**不透明**内容 → 玻璃层永远有东西可采样，
    //      不会再出现「录到空 → 底下的文字和封面赤裸裸穿透上来」。
    //
    // ② 每页的列表源（home/downloads/history）—— 官方范式里采集源是壁纸，
    //    我们要的是**真实列表内容**的模糊形状，所以额外挂一层 LazyColumn。
    //    三页各一个实例，不能共用：切页动画期间 outgoing / incoming 两个列表
    //    会同时被组合，共用会写同一个 backdrop 的 layerCoordinates → 串页错位。
    //
    // Dock 最终采样的是两者的**组合**（rememberCombinedBackdrop 是官方 API，
    // 官方自己在水滴块里也用它）：先铺不透明底色，再叠列表内容，
    // 整体施加 blur → 既不透底，又能看出被模糊的文字/封面形状。
    val rootBackdrop = rememberLayerBackdrop()
    // 三个列表源用「会自愈」的采集源（rememberSamplingBackdrop）：
    // NavHost 转场会给页面加 graphicsLayer 平移，采集源节点在转场里录下的副本
    // 会带着那份平移；转场结束后节点不再重绘 ⇒ 副本停留在旧坐标 ⇒
    // Dock 玻璃整体采样偏移，且只有杀进程才恢复。
    // 自愈采集源在「采集源位置变化」时强制重录一次副本 ⇒ 偏移归零。
    // 详见 ui/components/SamplingBackdrop.kt 的注释。
    val homeSampling = rememberSamplingBackdrop()
    val downloadsSampling = rememberSamplingBackdrop()
    val historySampling = rememberSamplingBackdrop()
    val pageBackdrop = when (currentRoute) {
        Routes.HOME -> homeSampling.backdrop
        Routes.DOWNLOADS -> downloadsSampling.backdrop
        Routes.HISTORY -> historySampling.backdrop
        // 非列表页（详情 / 设置 / 关于）没有列表源，只用根层底图。
        else -> rootBackdrop
    }
    val dockBackdrop = rememberCombinedBackdrop(rootBackdrop, pageBackdrop)

    val catalog by container.catalogRepository.items
        .collectAsStateWithLifecycle(initialValue = container.catalogRepository.items.value)
    val activeCount = states.values.count { it.isActive }

    // 转场日志闸门：每次导航换一个新 token，保证同一分支只打一次日志
    // （偏移 lambda 每帧都会被调用，`Log.d` 每帧写 logcat 会自己制造卡顿）。
    val transitionLogGate = remember { TransitionLogGate() }

    // 「卡片浮现」进度表：每个二级页面一份，驱动圆角 / 阴影。
    //
    // ⚠️ 必须由 NavHost 的**转场 lambda**驱动，不能靠生命周期：
    //   Navigation 在 pop 时只把被弹页面的生命周期降到 CREATED
    //   （转场彻底结束才 DESTROYED），用生命周期会晚一整段动画才起步
    //   ⇒ 圆角追不上缩放，看着像「先缩放、后长角」。
    val presenceRegistry = remember { PagePresenceRegistry() }
    var lastEntry by remember { mutableStateOf<NavBackStackEntry?>(null) }
    LaunchedEffect(backStackEntry) {
        val previous = lastEntry
        lastEntry = backStackEntry
        // 首次组合 / 栈没变 → 不是一次导航
        if (previous == null || backStackEntry == null || previous === backStackEntry) {
            return@LaunchedEffect
        }
        transitionLogGate.newToken()
    }

    // ★ 解析链接：首页提交与失败弹窗里的「重试」共用这一份实现。
    //
    //   放在**根层**（而不是首页内部）：失败弹窗也挂在根层，
    //   它要能回调「再解析一次」，实现就得在同一层才拿得到。
    suspend fun submitLink(link: String, useSystemProxy: Boolean? = null) {
        // 「正在解析…」给一个系统 Toast：解析要跑引擎（好几秒），
        // 没有任何反馈的话用户会以为点了没反应。
        showSystemToast(context, context.getString(R.string.home_parsing))
        // ★ 顺手把**出口 IP**探出来（后台，不阻塞解析）：
        //   解析要十几秒，探测几秒就够 ⇒ 等失败提示出来时，出口信息已经在手边，
        //   用户能立刻知道「我是不是挂在机房 IP 上」。
        scope.launch { EgressProbe.refresh(context) }

        val resolved = try {
            container.videoResolver.resolve(
                link,
                ResolveRequest(
                    settings.defaultFormat,
                    settings.defaultQuality,
                    useSystemProxy = useSystemProxy,
                ),
            )
        } catch (error: Exception) {
            // ★ 失败一律**弹窗**：提示很长（要说明成因 + 给可执行的下一步）。
            //   有引擎新版时多一个「立即更新」动作——
            //   旧引擎跟不上 YouTube 的反爬规则是最常见的坑之一，
            //   别让用户自己猜「到底该点哪里」。
            //   另有「直连重试」：代理节点是机房段时，手机直连的住宅 IP 反而能过。
            parseError = ParseError(
                message = error.message.orEmpty(),
                hasEngineUpdate = container.engineManager.availableRelease.value != null,
                link = link,
                useSystemProxy = useSystemProxy,
                canDirectRetry = withContext(Dispatchers.IO) {
                    YtDlpManager.isUsingSystemProxy(context)
                },
            )
            return
        }
        val item = VideoItem(
            id = "link_${link.hashCode()}",
            title = resolved.title.ifEmpty { link },
            author = resolved.author,
            sourceUrl = link,
            durationSeconds = resolved.durationSeconds,
            viewCount = resolved.viewCount,
            likeCount = resolved.likeCount,
            thumbnailUrl = resolved.thumbnailUrl,
            publishedAt = "",
            // ★ 解析得到的方案**随条目一起存着**，
            //   点下载弹画质框时不必再解析一次。
            options = resolved.options,
        )
        container.catalogRepository.upsert(item)
        // ★ 解析阶段**不弹窗**：只把卡片放进首页列表，
        //   等用户点下载时才让他选画质。
    }

    // ★ 解析失败弹窗里的「导入 Cookies」：直接拉起系统文件选择器，
    //   导完**自动重新解析**一次（用户不用自己再点一次解析）。
    //
    //   为什么值得单独做这个入口：YouTube 的「Sign in to confirm you're not a bot」
    //   在没有登录态时基本无解，而 cookies.txt 的获取方式（浏览器导出）
    //   门槛不低 —— 让用户「自己去设置页找」多半就卡在这一步了。
    val cookiePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        val link = pendingCookieRetryLink
        pendingCookieRetryLink = null
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val result = container.cookieStore.import(uri)
            val report = container.cookieStore.report()
            result.fold(
                onSuccess = { status ->
                    showSystemToast(
                        context,
                        if (report.imported && !report.authenticated) {
                            context.getString(
                                R.string.settings_cookies_imported_no_auth,
                                report.missingAuthCookies.joinToString("、"),
                            )
                        } else {
                            context.getString(
                                R.string.settings_cookies_imported,
                                Formatters.formatBytes(status.sizeBytes),
                            )
                        },
                        long = true,
                    )
                },
                onFailure = { error ->
                    showSystemToast(
                        context,
                        context.getString(
                            R.string.settings_cookies_import_failed,
                            error.message.orEmpty(),
                        ),
                        long = true,
                    )
                },
            )
            // 导入成功 ⇒ 立刻用新 cookies 再解析一次（省得用户自己再点一遍）。
            if (result.isSuccess && link != null) {
                submitLink(link)
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        // ① 根层全屏不透明采集源（官方 BackdropDemoScaffold 的 Image 角色）。
        //    放在 NavHost **之外** → NavHost 的转场动画永远碰不到它，
        //    玻璃层不会因为动画而采样错位；它录进副本的是不透明内容，
        //    玻璃里永远有东西可模糊，不会再出现「原始内容直接穿透」。
        Box(
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(rootBackdrop)
                .background(MaterialTheme.colorScheme.background),
        )

        NavHost(
            navController = navController,
            startDestination = Routes.HOME,
            // NavHost 铺满整屏，外面不再套任何 padding / Card。
            // clipToBounds：转场中下沉 / 放大的页面内容**绝不溢出屏幕边缘**，
            // 也**绝不越过底边压到 Dock 上**（Dock 是本 Box 的兄弟节点，在上层）。
            modifier = Modifier
                .fillMaxSize()
                .clipToBounds(),
            // ── 转场：App Store 式「卡片浮现」（写死，全工程只此一份）─────────────────────────
            //
            // 视觉目标（用户指定）：Apple App Store 点开应用的那种「卡片浮现」。
            //
            //   **新页从 90% 尺寸 + 屏高 1/15 的下方位移里「浮起来」，
            //     底层页原地不动、只往后退一步（变暗）。**
            //
            // ★ 三条死命令：
            //   ① 全程 **tween(320, FastOutSlowInEasing)**，一根弹簧都不许有。
            //      弹簧会让缩放冲过 1.0 再弹回来（过冲 ≈ 1%）= 用户说的「抽风」；
            //      tween 严格单调收敛到终点。
            //   ② 底层页 **绝不缩小**（exit / popEnter 里没有 scaleOut）：
            //      缩小 ⇒ 边缘露出根层底色 ⇒ 那就是**黑边**。
            //   ③ 前后景分层：**新页画在上层**（`AnimatedContent` 的目标页恒在最上），
            //      所以新页的**几何必须实**（缩放 + 上浮，中心对称）——
            //      若是「半透明平移」，就会从它底下看穿到下一层、露出竖直接缝；
            //      这里是 `fadeIn()` 整页交叉溶解 + 中心对称缩放 ⇒ 不会有接缝。
            //
            // ★ 无黑边的三个前提（同时成立才有干净的边）：
            //   ① 7 个页面根节点统一是
            //      `Column(Modifier.fillMaxSize().background(colorScheme.background))`
            //      ⇒ 新页缩到 0.9 时，边缘露出的是**底层页**，不是黑色；
            //   ② NavHost 背后是根层 `rootBackdrop`（与页面同色的不透明底图）；
            //   ③ NavHost 上压了 `Modifier.clipToBounds()`，
            //      ⇒ 竖向下沉时溢出屏幕的那一条被裁掉，不会压到 Dock 上。
            enterTransition = {
                // 新页浮现：放大 + 上浮 + 淡入，三者共用同一条 320ms 时间轴 ⇒ 严格同步。
                //
                // ★ 圆角 / 阴影也挂在这条时间轴上：`targetState`（新页）从
                //   「卡片态」（圆角 24dp + 阴影 16dp）走到「全屏态」（直角、无阴影）。
                transitionLogGate.once("FORWARD.enter") {
                    "FORWARD.enter  newPage   scale $CARD_ENTER_SCALE -> 1, offsetY h/$CARD_ENTER_OFFSET_DIVISOR -> 0, corner 24dp -> 0, shadow 16dp -> 0"
                }
                presenceRegistry.animate(targetState, scope, 1f, CardScaleSpec)
                scaleIn(
                    initialScale = CARD_ENTER_SCALE,
                    animationSpec = CardScaleSpec,
                    // ★ 缩放中心压到屏幕偏下方（80% 高度）⇒ 卡片从下方「浮起来」，
                    //   而不是从正中心放大（那会像「全局镜头拉伸」）。
                    transformOrigin = CardScaleOrigin,
                ) + slideInVertically(
                    initialOffsetY = { fullHeight -> fullHeight / CARD_ENTER_OFFSET_DIVISOR },
                    animationSpec = CardOffsetSpec,
                ) + fadeIn(animationSpec = CardScaleSpec)
            },
            exitTransition = {
                // 底层页：**只变暗，绝不缩小、不位移**。
                // 位移 0、缩放恒 1 ⇒ 它的边永远不离开屏幕 ⇒ 露不出根层底色。
                transitionLogGate.once("FORWARD.exit") {
                    "FORWARD.exit   underlay  alpha 1 -> $UNDERLAY_ALPHA (no scale, no offset)"
                }
                fadeOut(
                    targetAlpha = UNDERLAY_ALPHA,
                    animationSpec = CardScaleSpec,
                )
            },
            popEnterTransition = {
                // 返回：底层页从 0.8 的暗度里亮回全亮（同样不缩放、不位移）。
                transitionLogGate.once("POP.enter") {
                    "POP.enter      underlay  alpha $UNDERLAY_ALPHA -> 1 (no scale, no offset)"
                }
                fadeIn(
                    initialAlpha = UNDERLAY_ALPHA,
                    animationSpec = CardScaleSpec,
                )
            },
            popExitTransition = {
                // 返回：当前页**反向**执行 —— 缩回 0.9 + 沉回下方 + 淡出。
                transitionLogGate.once("POP.exit") {
                    "POP.exit       newPage   scale 1 -> $CARD_ENTER_SCALE, offsetY 0 -> h/$CARD_ENTER_OFFSET_DIVISOR, corner 0 -> 24dp, shadow 0 -> 16dp"
                }
                // ★ 圆角 / 阴影跟着长回来：页面缩回去时重新变成一张「卡片」。
                //   `initialState` = 正在被弹出的那一页（`popExit` 只作用于它）。
                presenceRegistry.animate(initialState, scope, 0f, CardScaleSpec)
                scaleOut(
                    targetScale = CARD_ENTER_SCALE,
                    animationSpec = CardScaleSpec,
                    // ★ 与 enterTransition **同一个锚点**：否则一进一出不对称。
                    transformOrigin = CardScaleOrigin,
                ) + slideOutVertically(
                    targetOffsetY = { fullHeight -> fullHeight / CARD_ENTER_OFFSET_DIVISOR },
                    animationSpec = CardOffsetSpec,
                ) + fadeOut(animationSpec = CardScaleSpec)
            },
            // 预测式返回（全面屏侧滑）：**同样没有横向平移、同样没有弹簧**，
            // 视觉与 popEnter / popExit 保持同一套几何（缩回 0.9 + 下沉 + 淡出）。
            //
            // ⚠ 唯一区别是 easing：跟手档**必须 LinearEasing**
            // （seekable 转场把手势进度映射到时间轴，非线性 easing 会让
            //   「手指走 50% 页面却走 87%」—— 那就不是跟手了）。
            // 时长仍是 320ms 的 tween ⇒ 依然是定速、无过冲、不抽风。
            //
            // ⚠ 这两个参数**不能删**：删掉就回落到 Navigation 2.10 的默认值
            //   `predictivePopExitTransition = scaleOut(targetScale = 0.7f)`，
            //   当前页被缩到 70% → 上下漏出巨大白边 → 又是「没铺满全屏的悬浮卡片」。
            predictivePopEnterTransition = {
                // 底层页：从 0.8 的暗度亮回来（不缩放、不位移，与 popEnterTransition 同款）。
                fadeIn(
                    initialAlpha = UNDERLAY_ALPHA,
                    animationSpec = PredictiveScaleSpec,
                )
            },
            predictivePopExitTransition = {
                if (predictiveBackOn) {
                    // 当前页：缩回 0.9 + 沉回下方 + 淡出（与 popExitTransition 同款几何）。
                    transitionLogGate.once("PREDICTIVE.exit") {
                        "PREDICTIVE.exit newPage   scale 1 -> $CARD_ENTER_SCALE, corner 0 -> 24dp"
                    }
                    // 圆角 / 阴影同样跟手档一起长回来。
                    // ⚠️ 这一档是 seekable 转场（手指走多少、页面走多少），
                    //   而圆角进度是普通 tween —— 手势期间两者不是严格同帧，
                    //   但曲线与时长一致，视觉上仍是一条时间轴。
                    presenceRegistry.animate(initialState, scope, 0f, PredictiveScaleSpec)
                    scaleOut(
                        targetScale = CARD_ENTER_SCALE,
                        animationSpec = PredictiveScaleSpec,
                        // ★ 与 popExitTransition 同一个锚点：
                        //   否则「手势返回」会缩回正中心、「按钮返回」缩回下方，两种手势观感不一致。
                        transformOrigin = CardScaleOrigin,
                    ) + slideOutVertically(
                        targetOffsetY = { fullHeight -> fullHeight / CARD_ENTER_OFFSET_DIVISOR },
                        animationSpec = PredictiveOffsetSpec,
                    ) + fadeOut(animationSpec = PredictiveScaleSpec)
                } else {
                    // 「预测式返回」关：只跟手淡出，不缩放、不位移。
                    fadeOut(animationSpec = PredictiveScaleSpec)
                }
            },
        ) {
            composable(Routes.HOME) {
                // ★ 解析链接的实现放在**根层**的 `submitLink`：
                //   失败弹窗也挂在根层，它要能回调「再解析一次」，
                //   实现就得跟弹窗在同一层才拿得到。
                HomeScreen(
                    sampling = homeSampling,
                    items = catalog,
                    defaultFormat = settings.defaultFormat,
                    initialLink = initialSharedLink,
                    onOpenDetail = { item ->
                        navController.navigate(Routes.detail(item.id)) { launchSingleTop = true }
                    },
                    onQuickDownload = { item ->
                        // ★ 点下载时**才**弹画质选择框；
                        //   方案来自解析时存进 item 的那份列表，不用再解析一次。
                        pendingFormat = PendingFormat(
                            item = item,
                            options = item.options,
                            format = settings.defaultFormat,
                        )
                    },
                    onSubmitLink = { link ->
                        scope.launch { submitLink(link) }
                    },
                    onOpenSettings = { navController.navigatePage(Routes.SETTINGS) },
                    onOpenAbout = { navController.navigatePage(Routes.ABOUT) },
                )
            }

            composable(Routes.DOWNLOADS) {
                DownloadsScreen(
                    sampling = downloadsSampling,
                    states = states.values.sortedByDescending { it.createdAt },
                    onPause = { taskId -> container.downloadRepository.pause(taskId) },
                    onCancel = { taskId -> container.downloadRepository.cancel(taskId) },
                    onRetry = { taskId -> container.downloadRepository.retry(taskId) },
                    onResume = { taskId -> container.downloadRepository.resume(taskId) },
                    // 长按任务行 = 手动删除：取消作业 + 删记录 + 删分片目录
                    onDelete = { taskId -> container.downloadRepository.delete(taskId) },
                )
            }

            composable(Routes.HISTORY) {
                HistoryScreen(
                    sampling = historySampling,
                    entries = history,
                    onOpen = { entry -> openFile(context, entry) },
                    onShare = { entry -> shareFile(context, entry) },
                    onDelete = { entry ->
                        scope.launch {
                            // 公共媒体库里的文件用 ContentResolver 删；本地文件照旧
                            MediaStorePublisher.delete(context, entry.filePath)
                            entry.companionPath?.let { MediaStorePublisher.delete(context, it) }
                            container.historyStore.remove(entry.id)
                        }
                    },
                )
            }

            composable(Routes.SETTINGS) { entry ->
                val presence = remember(entry) { presenceRegistry.of(entry) }
                DisposableEffect(entry) { onDispose { presenceRegistry.release(entry) } }
                var cookieStatus by remember { mutableStateOf(container.cookieStore.status()) }
                var cookieReport by remember { mutableStateOf(container.cookieStore.report()) }
                var networkStatus by remember { mutableStateOf<NetworkStatus?>(null) }
                // ★ 出口 IP：YouTube 的风控就是按它判的，必须让用户看见。
                var egressInfo by remember { mutableStateOf(EgressProbe.cached()) }
                // ★ 在 App 里登录成功后 ⇒ 刷新「已导入 / 是否登录态」的展示。
                LaunchedEffect(cookieRefreshSignal) {
                    cookieStatus = container.cookieStore.status()
                    cookieReport = container.cookieStore.report()
                }
                LaunchedEffect(entry) {
                    networkStatus = readNetworkStatus(context)
                    // ★ 进设置页就把**真实**版本读出来（引擎可能刚在后台更新过）
                    liveEngineVersion = container.engineManager.installedVersion()
                        ?: settings.engineInstalledVersion
                }
                SettingsScreen(
                    presence = presence,
                    settings = settings,
                    engineVersion = liveEngineVersion ?: settings.engineInstalledVersion,
                    engineUpdateAvailable = engineRelease != null,
                    onThemeChange = { mode ->
                        scope.launch { container.settingsStore.setThemeMode(mode) }
                    },
                    onPredictiveBackChange = { enabled ->
                        scope.launch { container.settingsStore.setPredictiveBackEnabled(enabled) }
                    },
                    onAutoUpdateChange = { enabled ->
                        scope.launch { container.settingsStore.setAutoEngineUpdateEnabled(enabled) }
                    },
                    onQualityChange = { quality ->
                        scope.launch { container.settingsStore.setDefaultQuality(quality) }
                    },
                    onFormatChange = { format ->
                        scope.launch { container.settingsStore.setDefaultFormat(format) }
                    },
                    onCheckUpdate = {
                        scope.launch {
                            checkEngineUpdate(container, settings, context)
                        }
                    },
                    onInstallUpdate = {
                        scope.launch {
                            installEngine(container, context) { version ->
                                liveEngineVersion = version
                            }
                        }
                    },
                    cookieStatus = cookieStatus,
                    cookieReport = cookieReport,
                    networkStatus = networkStatus,
                    onRefreshNetwork = {
                        scope.launch { networkStatus = readNetworkStatus(context) }
                    },
                    egressInfo = egressInfo,
                    onProbeEgress = {
                        scope.launch {
                            val info = EgressProbe.refresh(context, force = true)
                            egressInfo = info
                            showSystemToast(
                                context,
                                if (info == null) {
                                    context.getString(R.string.settings_egress_unknown)
                                } else {
                                    context.getString(
                                        R.string.settings_egress_result,
                                        info.ip,
                                        info.summary,
                                    )
                                },
                            )
                        }
                    },
                    onSignInCookies = {
                        // 从设置页唤起登录；成功后由 cookieRefreshSignal 触发刷新。
                        pendingCookieRetryLink = null
                        showLoginDialog = true
                    },
                    onImportCookies = { uri ->
                        scope.launch {
                            val result = container.cookieStore.import(uri)
                            cookieStatus = result.getOrNull()
                            val report = container.cookieStore.report()
                            cookieReport = report
                            showSystemToast(
                                context,
                                result.fold(
                                    onSuccess = { status ->
                                        if (report.imported && !report.authenticated) {
                                            // 导入了但没有登录态：直接说清楚，别让用户白折腾
                                            context.getString(
                                                R.string.settings_cookies_imported_no_auth,
                                                report.missingAuthCookies.joinToString("、"),
                                            )
                                        } else {
                                            context.getString(
                                                R.string.settings_cookies_imported,
                                                Formatters.formatBytes(status.sizeBytes),
                                            )
                                        }
                                    },
                                    onFailure = { error ->
                                        context.getString(
                                            R.string.settings_cookies_import_failed,
                                            error.message.orEmpty(),
                                        )
                                    },
                                ),
                            )
                        }
                    },
                    onPoTokenChange = { token ->
                        scope.launch {
                            container.settingsStore.setPoToken(token)
                            showSystemToast(
                                context,
                                context.getString(
                                    if (token.isBlank()) {
                                        R.string.settings_po_token_cleared
                                    } else {
                                        R.string.settings_po_token_saved
                                    },
                                ),
                            )
                        }
                    },
                    onClearCookies = {
                        scope.launch {
                            container.cookieStore.clear()
                            cookieStatus = null
                            cookieReport = container.cookieStore.report()
                            showSystemToast(
                                context,
                                context.getString(R.string.settings_cookies_cleared),
                            )
                        }
                    },
                    onOpenAbout = { navController.navigatePage(Routes.ABOUT) },
                    onOpenFormatConverter = { navController.navigatePage(Routes.FORMAT_CONVERTER) },
                    onOpenGlassPlayground = { navController.navigatePage(Routes.GLASS_PLAYGROUND) },
                    onBack = { navController.popBackStack() },
                )
            }

            composable(Routes.GLASS_PLAYGROUND) { entry ->
                val presence = remember(entry) { presenceRegistry.of(entry) }
                DisposableEffect(entry) { onDispose { presenceRegistry.release(entry) } }
                GlassPlaygroundScreen(
                    presence = presence,
                    params = glassParams,
                    onParamsChange = { params -> container.glassParamsStore.setParams(params) },
                    onReset = { container.glassParamsStore.reset() },
                    onBack = { navController.popBackStack() },
                )
            }

            composable(Routes.FORMAT_CONVERTER) { entry ->
                val presence = remember(entry) { presenceRegistry.of(entry) }
                DisposableEffect(entry) { onDispose { presenceRegistry.release(entry) } }
                FormatConverterScreen(
                    presence = presence,
                    onConvert = { uri, target, onProgress ->
                        scope.launch {
                            val result = container.formatConverter.convert(
                                source = uri,
                                target = target,
                                onProgress = onProgress,
                            )
                            Toast.makeText(
                                context,
                                result.fold(
                                    onSuccess = {
                                        context.getString(R.string.converter_success)
                                    },
                                    onFailure = { error ->
                                        context.getString(
                                            R.string.converter_failed,
                                            error.message.orEmpty(),
                                        )
                                    },
                                ),
                                Toast.LENGTH_LONG,
                            ).show()
                        }
                    },
                    onBack = { navController.popBackStack() },
                )
            }

            composable(Routes.ABOUT) { entry ->
                val presence = remember(entry) { presenceRegistry.of(entry) }
                DisposableEffect(entry) { onDispose { presenceRegistry.release(entry) } }
                AboutScreen(
                    presence = presence,
                    engineVersion = liveEngineVersion ?: settings.engineInstalledVersion,
                    onBack = { navController.popBackStack() },
                )
            }

            composable(Routes.DETAIL) { entry ->
                val videoId = entry.arguments?.getString(Routes.ARG_VIDEO_ID).orEmpty()
                // ★ 用**进入时的快照**兜住条目：触发下载后条目会从首页列表移除，
                //   若每次都回查目录，详情页会立刻变成「视频不可用」。
                val item = remember(videoId) { catalog.firstOrNull { it.id == videoId } }
                val taskState = states.values.firstOrNull { state ->
                    item != null && state.sourceUrl == item.sourceUrl
                }
                val presence = remember(entry) { presenceRegistry.of(entry) }
                DisposableEffect(entry) { onDispose { presenceRegistry.release(entry) } }
                VideoDetailScreen(
                    presence = presence,
                    item = item,
                    taskState = taskState,
                    onBack = { navController.popBackStack() },
                    onDownload = { format ->
                        if (item != null) {
                            // ★ 详情页点下载按钮 ⇒ 同样弹画质选择框
                            pendingFormat = PendingFormat(
                                item = item,
                                options = item.options,
                                format = format,
                            )
                        }
                    },
                )
            }
        }

        // ★ 轻提示一律走**系统 Toast**（见 showSystemToast）：
        //   Material3 的 Snackbar 在浅色主题下是一块几乎纯黑的底，
        //   贴在浅色界面上非常突兀 ⇒ 改用 Android 原生那个灰底小提示。

        // ★★ 底栏：**最原始的 `if`** —— 一层在 / 二层不在 ★★
        //
        //   🚨 **绝不加任何显隐动画**（`AnimatedVisibility` / `animate*AsState` 一律不许）：
        //      底栏的显隐必须**瞬间**完成。二层页面自己就是全屏不透明的缩放转场，
        //      底栏再单独播一遍动画 = 两套时间轴打架（用户说的「抽风」）。
        //
        //   ⚠️ **层级事实**（别被视觉骗了，DESIGN.md §6.8 有完整记录）：
        //      Dock 是 NavHost 的**兄弟节点**，在 Box 里**后画 ⇒ 画在 NavHost 之上**。
        //      ⇒ 放大盖过来的二层页**盖不到** Dock，这里发生的是**真的瞬间消失**，
        //         而不是「被二层页盖住、跟着首页一起退场」。
        //      真要让底栏「跟着首页一起被盖住」，Dock 必须放进一层页面的子树里
        //      （那样 AnimatedContent 的目标页才会压在它上面）—— 那是另一套改法。
        if (isFirstLevelPage) {
            // 一层页面必然命中某个 Dock 目标（白名单与 DockDestination 一一对应）；
            // `?:` 只是兜底，保证将来白名单加了新路由时也不会崩。
            //
            // ★ 高亮**只以路由为准**：Dock 内部不保存任何 selectedIndex，
            //   避免切页后高亮还停在旧 Tab 上。
            val dockDestination = DockDestination.entries
                .firstOrNull { it.route == currentRoute } ?: DockDestination.HOME
            // ★ 这里**不再铺任何底部遮罩**（旧实现叫 `BottomFadeScrim`，已删除）。
            //
            //   旧实现在 Dock 正下方压了一条 80dp 的渐变带，而且**下半段是实心页面底色**，
            //   同时它被 `navigationBarsPadding()` 顶住 ⇒ 它**盖不到系统导航条那一条**。
            //   ⇒ 真机逐行像素实测（1260×2800 屏幕）得到三段泾渭分明的边界：
            //        Dock 玻璃底边   y = 2684
            //        实心黑带        y = 2684..2736   ← 生硬断层
            //        列表原文裸露    y = 2737..2799   ← 被黑带硬生生切成两半
            //   ⇒ 观感就是「底栏正下方一条黑条，列表最后一项的文字被切断在黑洞里」。
            //
            //   现在：**列表自己铺满到屏幕最底端**
            //   （实测 LazyColumn bounds = [0,729][1260,2800]，与屏幕同底），
            //   内容自然沉到 Dock 下方被玻璃模糊，系统导航条那一条也是连续的列表内容。
            //   最后一条在滚动到底时由 `contentPadding` 停在 Dock 上边缘之上。
            // 官方 AndroidLiquidGlass 的宽条液态玻璃底栏（逐字移植，未接调参面板）
            LiquidBottomTabs(
                // 选中态**只以路由为准**：切页后 NavController 改变 → 这里同步高亮 + 水滴位置
                selectedTabIndex = { dockDestination.ordinal },
                onTabSelected = { index ->
                    // ★ 拖拽松手的提交路径。
                    //   这里必须**幂等**：底栏修好状态同步之后，选中态变化会**回流**到
                    //   onTabSelected（切页 → selectedTabIndex 变 → currentIndex 变 → 这里再被调一次），
                    //   若无条件导航就会变成 navigate → 选中态回流 → 再 navigate 的回环，
                    //   表现为 pop + restoreState 的一次页面闪动。
                    //
                    //   判据用「当前**可见**路由」而不是返回栈：
                    //   可见页就是目标页时无需再导航；
                    //   而返回栈与可见页脱节时，可见页才是真相，照它导航才是对的。
                    DockDestination.entries.getOrNull(index)
                        ?.let { destination ->
                            if (destination.route != currentRoute) {
                                navController.navigateTab(destination.route)
                            }
                        }
                },
                backdrop = dockBackdrop,
                tabsCount = DockDestination.entries.size,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(start = Spacing.lg, end = Spacing.lg, bottom = DOCK_MARGIN)
                    .navigationBarsPadding(),
            ) {
                DockDestination.entries.forEach { destination ->
                    // 单点 → 立即切换路由（与长按滑动的松手走同一个 navigateTab）
                    LiquidBottomTab(
                        onClick = {
                            // 只在目标确实不是当前可见页时才导航：
                            // 点当前页若重复导航，会触发 restoreState 恢复陈旧返回栈。
                            if (destination.ordinal != dockDestination.ordinal) {
                                navController.navigateTab(destination.route)
                            }
                        },
                    ) {
                        // ★ 官方 `catalog/destinations/BottomTabsContent.kt` 原样：
                        //   val contentColor = if (isLightTheme) Color.Black else Color.White
                        //   val iconColorFilter = ColorFilter.tint(contentColor)
                        //
                        // 官方 **Tab 内容的颜色是统一的**（浅色纯黑 / 深色纯白），
                        // **不随选中变化** —— 选中的区分来自「② 隐形行被 tint(accentColor) 染色
                        // → ③ 水滴把那一层折射出来」的那层颜色。
                        //
                        // ⇒ 本工程对应物就是 [DockPalette.contentColor]
                        //   （浅色 #1A1A1C ≈ 官方纯黑 / 深色纯白）。
                        //
                        // ⚠️ 之前写成「选中 = colorScheme.primary」是**自创**的，
                        //   而且正是「深色黑底黑字 / 浅色粉白盲区」的元凶：
                        //   深色下朱砂被玻璃罩住变暗，浅色下朱砂被白色高光洗成淡粉。
                        //   ⇒ 删掉，恢复官方的统一 contentColor。
                        val contentColor = LocalDockPalette.current.contentColor
                        Box {
                            Icon(
                                imageVector = destination.icon,
                                contentDescription = stringResource(destination.labelRes),
                                tint = contentColor,
                                modifier = Modifier.size(22.dp),
                            )
                            if (destination == DockDestination.DOWNLOADS && activeCount > 0) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .offset(x = 8.dp, y = (-6).dp)
                                        .background(
                                            MaterialTheme.colorScheme.primary,
                                            RoundedCornerShape(percent = 50),
                                        )
                                        .padding(horizontal = 4.dp, vertical = 1.dp),
                                ) {
                                    Text(
                                        text = activeCount.coerceAtMost(99).toString(),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White,
                                    )
                                }
                            }
                        }
                        Text(
                            text = stringResource(destination.labelRes),
                            style = MaterialTheme.typography.labelSmall,
                            color = contentColor,
                            maxLines = 1,
                        )
                    }
                }
            }

            // ★ 画质选择弹窗：**点下载时才出现**，放在根 Box 的最后 ⇒ 压在 Dock 之上。
            //
            //   方案来自解析时存进 VideoItem 的那份列表（不用二次解析）；
            //   用户点的那一档（详情页的按钮 / 首页的默认格式）对应的方案排在最前。
            val pending = pendingFormat
            LaunchedEffect(pending) {
                if (pending != null && pending.options.isEmpty()) {
                    // 没有可选方案（极少见）：跳过弹窗直接下载
                    pendingFormat = null
                    startDownload(
                        container = container,
                        settings = settings,
                        item = pending.item,
                        format = pending.format,
                        formatIds = null,
                        context = context,
                    )
                }
            }
            pending?.takeIf { it.options.isNotEmpty() }?.let { p ->
                FormatOptionDialog(
                    options = p.options.sortedBy {
                        if (it.kind == p.format.toOptionKind()) 0 else 1
                    },
                    onSelect = { option ->
                        pendingFormat = null
                        scope.launch {
                            startDownload(
                                container = container,
                                settings = settings,
                                item = p.item,
                                format = p.format,
                                formatIds = option.formatIds,
                                context = context,
                            )
                        }
                    },
                    onDismiss = { pendingFormat = null },
                )
            }
        }   // ← 关闭 `if (isFirstLevelPage)`（底栏只在一层页面渲染）

        // ★ 解析失败弹窗：挂在**根 Box**上（不属于任何页面）。
        //
        //   Dialog 走的是独立窗口 ⇒ 不会被 NavHost 的转场裁切 / 缩放，
        //   也不会因为切了 Tab 就消失。
        parseError?.let { error ->
            ParseErrorDialog(
                message = error.message,
                hasEngineUpdate = error.hasEngineUpdate,
                canDirectRetry = error.canDirectRetry,
                onRetry = {
                    parseError = null
                    scope.launch { submitLink(error.link, error.useSystemProxy) }
                },
                onDirectRetry = {
                    parseError = null
                    scope.launch { submitLink(error.link, useSystemProxy = false) }
                },
                onSignIn = {
                    // ★ 记住原来那条链接：登录成功后自动重新解析它。
                    parseError = null
                    pendingCookieRetryLink = error.link
                    showLoginDialog = true
                },
                onImportCookies = {
                    parseError = null
                    pendingCookieRetryLink = error.link
                    cookiePicker.launch(arrayOf("*/*"))
                },
                onUpdateEngine = {
                    parseError = null
                    navController.navigatePage(Routes.SETTINGS)
                },
                onDismiss = { parseError = null },
            )
        }

        // ★ App 内登录 YouTube 的弹窗：挂在**根层**，
        //   任何页面都能唤起（设置页 / 解析失败弹窗都会用到它）。
        if (showLoginDialog) {
            YoutubeLoginDialog(
                onLoggedIn = {
                    showLoginDialog = false
                    cookieRefreshSignal++
                    // 登录态已落盘 ⇒ 重新解析原来那条链接。
                    val link = pendingCookieRetryLink
                    pendingCookieRetryLink = null
                    if (link != null) {
                        scope.launch { submitLink(link) }
                    } else {
                        showSystemToast(context, context.getString(R.string.login_saved))
                    }
                },
                onDismiss = { showLoginDialog = false },
            )
        }

        // ★ 引擎检查的两个弹窗：
        //   ① 检查中 → 「正在检查引擎版本…」（让用户知道系统在忙什么）；
        //   ② 有新版本 → 问一句要不要现在装（引擎更新必须由用户确认）。
        when (val state = engineCheckState) {
            EngineCheckState.Checking -> {
                if (!engineCheckDismissed) {
                    EngineCheckingDialog(onDismiss = { engineCheckDismissed = true })
                }
            }

            is EngineCheckState.Finished -> {
                val release = (state.result as? EngineCheckResult.UpdateAvailable)?.release
                // 同一个版本只问一次：用户点过「稍后」就别反复弹了
                if (release != null && dismissedEngineUpdate != release.version) {
                    EngineUpdateAvailableDialog(
                        version = release.version,
                        onUpdate = {
                            dismissedEngineUpdate = release.version
                            scope.launch {
                                installEngine(container, context) { version ->
                                    liveEngineVersion = version
                                }
                            }
                        },
                        onLater = { dismissedEngineUpdate = release.version },
                    )
                }
            }

            EngineCheckState.Idle -> Unit
        }
    }
}

/**
 * 解析失败的中间态（弹窗数据源）。
 *
 * @param message 完整的失败原因。
 * @param hasEngineUpdate 有可安装的新引擎版本 ⇒ 主按钮变成「立即更新」。
 * @param link 出错的链接（供「重试」再解析一次）。
 */
private data class ParseError(
    val message: String,
    val hasEngineUpdate: Boolean,
    val link: String,
    /** 本次解析用的网络路径（null = 自动：代理优先，失败再直连）。 */
    val useSystemProxy: Boolean? = null,
    /** 当前确实在走代理 ⇒ 才给「直连重试」这个动作（否则它和「重试」没区别）。 */
    val canDirectRetry: Boolean = false,
)

/**
 * 解析完成、等待用户选择画质的中间态。
 */
private data class PendingFormat(
    val item: VideoItem,
    /** 解析时存下的方案（弹窗数据源）。 */
    val options: List<DownloadOption>,
    /** 触发下载时选定的内容形态（详情页按按钮，首页按默认设置）。 */
    val format: DownloadFormat,
)

/** 下载形态 → 方案类型。 */
private fun DownloadFormat.toOptionKind(): DownloadOptionKind = when (this) {
    DownloadFormat.VIDEO_WITH_AUDIO -> DownloadOptionKind.VIDEO_WITH_AUDIO
    DownloadFormat.VIDEO_ONLY -> DownloadOptionKind.VIDEO_ONLY
    DownloadFormat.AUDIO_ONLY -> DownloadOptionKind.AUDIO_ONLY
}

/** 建任务 → 卡片从首页消失 → 提示。 */
private suspend fun startDownload(
    container: AppContainer,
    settings: AppSettings,
    item: VideoItem,
    format: DownloadFormat,
    formatIds: String?,
    context: Context,
) {
    container.downloadRepository.start(
        item = item,
        format = format,
        quality = settings.defaultQuality,
        formatIds = formatIds,
    )
    // 任务已建立 ⇒ 卡片立刻从首页消失，避免重复点击
    container.catalogRepository.removeVideoFromHome(item.id)
    showSystemToast(context, context.getString(R.string.download_queued_message))
}

/**
 * Tab 切换：**单点与长按滑动的松手，最终都走这一个方法**。
 *
 * NavOptions 说明：
 * - ``launchSingleTop = true``：目标已在栈顶时不重复创建实例；
 * - ``popUpTo(startDestination) { saveState = true }``：把栈收敛到首页并保存各 Tab 状态；
 * - ``restoreState = true``：回到某个 Tab 时恢复它之前的滚动位置。
 *
 * ⚠️ 这里**不能**再写 ``if (currentDestination?.route == route) return``：
 * 返回栈与可见页面一旦脱节（例如被 restoreState 恢复了陈旧栈），
 * 这个守卫会把「本该发生的导航」直接拦掉 → 页面卡死、必须点别的 Tab 才能恢复。
 * 是否需要导航，交由调用方按**当前可见路由**判断。
 */
private fun NavHostController.navigateTab(route: String) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

/**
 * 历史条目的可读 Uri。
 *
 * 成品现在由 MediaStore 发布到公共目录 ⇒ 历史里存的是 `content://` Uri，
 * 直接拿它发 ACTION_VIEW / ACTION_SEND 即可（不需要 FileProvider）。
 * 老的记录仍是本地路径 ⇒ 走 FileProvider 兜底。
 */
private fun HistoryEntry.contentUri(context: Context): Uri? {
    if (filePath.startsWith("content://")) return Uri.parse(filePath)
    val file = File(filePath)
    if (!file.exists()) return null
    return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
}

/**
 * 普通页面（设置 / 关于 / 玻璃调参面板）的跳转选项。
 *
 * - **纯压栈**：`navigate(route)` 之后**只加** `launchSingleTop = true`
 *   （同一个页面不会被 push 两份，连点两次右上角菜单不会叠出两层设置页）。
 *
 * ⚠️ **这里绝对不能加 `popUpTo`**（曾经的 Bug）：
 * 之前写的是 `popUpTo(Routes.HOME) { inclusive = false }`，本意是「清掉首页之上的旧页面」，
 * 但它会把 **HOME 之上的所有页面**一起弹掉 ——
 * 于是「首页 → 设置 → 关于」打开关于时，设置页被弹掉，栈变成 `[HOME, ABOUT]`，
 * 在「关于」按返回就直接跳回首页，**回不到设置页**。
 *
 * ⇒ 现在是纯压栈：
 * - 首页 → 设置 → 关于 ⇒ 栈 `[HOME, SETTINGS, ABOUT]`
 *   · 「关于」返回 ⇒ 回**设置** ✓
 *   · 「设置」返回 ⇒ 回**首页** ✓
 *
 * 视频详情页不走这里：不同视频是不同的 route，需要各自成栈，
 * 只加 ``launchSingleTop`` 防止同一个视频被叠开两份。
 */
private fun NavHostController.navigatePage(route: String) {
    navigate(route) {
        launchSingleTop = true
    }
}


private suspend fun checkEngineUpdate(
    container: AppContainer,
    settings: AppSettings,
    context: Context,
) {
    // ★ 也要限时：弱网时 OkHttp 自己能拖到一分多钟，
    //   用户点了「立即检查」却一点反馈都没有 ⇒ 会以为按钮坏了。
    val message = try {
        val result = withTimeout(MANUAL_CHECK_TIMEOUT_MILLIS) {
            container.engineManager.checkForUpdate(settings.engineManifestUrl)
        }
        when (result) {
            is EngineCheckResult.UpdateAvailable ->
                context.getString(R.string.settings_update_available, result.release.version)

            is EngineCheckResult.UpToDate ->
                context.getString(R.string.settings_engine_up_to_date)

            is EngineCheckResult.NotInstalled ->
                context.getString(R.string.settings_engine_not_installed)

            is EngineCheckResult.Failed ->
                context.getString(R.string.settings_engine_update_failed, result.message)
        }
    } catch (error: TimeoutCancellationException) {
        context.getString(R.string.engine_check_failed, "检查超时")
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        context.getString(R.string.settings_engine_update_failed, error.message.orEmpty())
    }
    showSystemToast(context, message)
}

private suspend fun installEngine(
    container: AppContainer,
    context: Context,
    onInstalled: (String) -> Unit = {},
) {
    val release = container.engineManager.availableRelease.value ?: return
    showSystemToast(context, context.getString(R.string.settings_engine_installing))
    val result = container.engineManager.install(release) { _, _ -> }
    showSystemToast(
        context,
        if (result.isSuccess) {
            // ★ 显示**回读文件**得到的版本，而不是「我们想装的版本」——
            //   两者一致才说明真的换成功了。
            val installed = result.getOrNull().orEmpty().ifEmpty { release.version }
            onInstalled(installed)
            context.getString(R.string.settings_engine_updated, installed)
        } else {
            context.getString(
                R.string.settings_engine_update_failed,
                result.exceptionOrNull()?.message.orEmpty(),
            )
        },
    )
}

private fun openFile(context: Context, entry: HistoryEntry) {
    val uri = entry.contentUri(context) ?: return
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, "*/*")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    runCatching { context.startActivity(intent) }
}

private fun shareFile(context: Context, entry: HistoryEntry) {
    val uri = entry.contentUri(context) ?: return
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "video/*"
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    runCatching {
        context.startActivity(Intent.createChooser(intent, context.getString(R.string.action_share)))
    }
}
