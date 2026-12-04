package com.ytdown.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.foundation.MutatorMutex
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastCoerceIn
import androidx.compose.ui.util.fastFirstOrNull
import androidx.compose.ui.util.fastRoundToInt
import androidx.compose.ui.util.lerp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.RuntimeShader
import com.kyant.backdrop.asComposeShader
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.isRuntimeShaderSupported
import com.kyant.backdrop.shadow.InnerShadow
import com.kyant.backdrop.shadow.Shadow
import com.kyant.shapes.Capsule
import com.ytdown.app.ui.theme.LocalDockPalette
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs
import kotlin.math.sign
import kotlin.time.Clock

/* ============================================================================
 *  官方 AndroidLiquidGlass 液态玻璃底栏 —— **纯血照抄官方源码**
 *
 *  来源（全部为官方原文，本文件只是把 5 个官方文件合并到同一 package 下）：
 *    app/src/commonMain/kotlin/com/kyant/backdrop/catalog/components/LiquidBottomTab.kt
 *    app/src/commonMain/kotlin/com/kyant/backdrop/catalog/components/LiquidBottomTabs.kt
 *    app/src/commonMain/kotlin/com/kyant/backdrop/catalog/utils/DampedDragAnimation.kt
 *    app/src/commonMain/kotlin/com/kyant/backdrop/catalog/utils/InteractiveHighlight.kt
 *    app/src/commonMain/kotlin/com/kyant/backdrop/catalog/utils/DragGestureInspector.kt
 *
 *  ★ **改动清单（只动「交互 / 状态」，不动任何颜色与材质）**：
 *    ① `currentIndex` 的 `remember` 去掉 lambda key —— 官方 `remember(selectedTabIndex)`
 *       会因 lambda 每次重组都换新而**重建状态对象**，导致 `snapshotFlow { currentIndex }`
 *       捕获旧对象 → `animateToValue()` 永不触发 → **药丸不动、切页没有果冻滑动**。
 *    ② `LaunchedEffect` 的 key 换成稳定值 + 加 `distinctUntilChanged()`（否则每次快照提交
 *       都发射一次，药丸会持续抖动）。
 *    ③ `LiquidBottomTab` 接入**真实 `MutableInteractionSource`**（官方是 `null`），
 *       按下 → `press()`、松手 → `release()`，果冻膨胀由此驱动。
 *    ④ 隐形录制行 `LocalLiquidBottomTabInteractive = false` → 它是 alpha=0 的透明层，
 *       官方却给它挂了完整 clickable，还盖在可见行之上 ⇒ **透明层抢走点击**。
 *       现在它退回纯视觉录制层，点击落到可见行。
 *
 *  ★ **⑤ 长按 + 快速滑动的物理崩溃修复**（真机 dock.log 取证后落地，2026-10-25）：
 *
 *    ▸ 形变极值：官方速度项的分母最小只有 0.8，而按下态本身已是
 *      `pressedScale = 78/56 ≈ 1.393` ⇒ 最坏 1.393 / 0.8 ≈ **1.74 倍**，
 *      快速滑动会瞬间把胶囊拉爆。⇒ 算完后 `coerceIn(0.8f, 1.45f)` 硬钳死。
 *
 *    ▸ 按压生命周期必须与**真实手势**对齐（这才是灰雾 + 错位的真凶）：
 *      官方 FWD 转发用 `waitForUpOrCancellation()`，而它的判定是
 *      「事件里任一 change 被消费 ⇒ 返回 null」——可见行的 `clickable` 消费了 down，
 *      于是转发器会在**第一个 move 事件**就误判取消、提前发 Cancel
 *      ⇒ 果冻在拖拽途中就泄气（真机探针 `sx` 从 1.393 塌回 0.97），
 *      而 `InteractiveHighlight` 的手势还活着 ⇒ 它的 pressProgress 停在 1.0
 *      ⇒ 高光灰雾不退 + 胶囊与 Tab 错位。
 *      ⇒ 转发器改成自己等**真正的 up**，只有异常结束才在 finally 里补 Cancel。
 *
 *    ▸ `release()` 的收敛等待必须有上限：
 *      官方是**无限期**等 value 收敛，但 value 的弹簧是 `spring(1f, 1000f)`
 *      （阻尼比 500，极过阻尼），从半个 Tab 收敛到阈值内要 ~2 秒，
 *      拖拽中目标还被不断改写 ⇒ 这个 `first()` 极可能永远不返回
 *      ⇒ pressProgress / scale 的复位永远不执行。⇒ 加 400ms 上限，到点强制复位。
 *
 *    ▸ 兜底链（三层，任何一层断了都还有下一层）：
 *      ① `inspectDragGestures` 的 `try/finally` → 协程被取消时也一定跑 `onDragCancel`；
 *      ② `snapshotFlow { isPressing }` 状态监听 → 手势结束就强制高光归零；
 *      ③ `DisposableEffect.onDispose` → 节点离组合时 `snapTo` 硬复位。
 *
 *  ★ **材质 / 颜色 / 缓动 / 形变参数一律沿用官方原文**：
 *    vibrancy → blur → lens 顺序、`pressedScale = 78f/56f`、各 spring 参数、
 *    `Highlight.Default` / `Shadow` / `InnerShadow`、三层结构、accent 颜色。
 *    唯一的例外是 ⑤ 的**形变极值钳制**与**释放等待上限**（官方这两处都会失控）。
 * ========================================================================== */

/** 官方 `LiquidBottomTabs` 的高度（64dp）。 */
val DOCK_HEIGHT: Dp = 64.dp

/**
 * 底栏与屏幕底部的外边距（不含系统导航条 / 手势条高度）。
 *
 * ⚠️ **2026-10-27：16dp → 4dp（Dock 下移 12dp）**
 *
 * 之前底部还压着一层实心渐变遮罩（`BottomFadeScrim`，已删），那块黑板一直铺到
 * 系统导航条上沿 ⇒ 胶囊是「坐在一块到底的板子上」的，视觉上很落地。
 * 遮罩删掉后，Dock 底下那 116px 空档全露出来 ⇒ 胶囊看着**悬得太高、不落地**。
 *
 * ⇒ 把外边距压到 4dp：胶囊底边离系统导航条上沿只剩 4dp，离手势条还有 ~10dp 净空，
 * 重新「贴住」屏幕底部（`navigationBarsPadding()` 仍然完整保留，
 * 胶囊**不会**压到系统手势区）。
 *
 * ⚠️ 这个值同时决定 `DOCK_CLEARANCE`（= 64 + 4 = 68dp），
 *   三个列表页的 `contentPadding` 与 Snackbar 的避让都跟着它走，
 *   ⇒ 最后一条依然精确停在胶囊上边缘之上，不会露馅。
 */
val DOCK_MARGIN: Dp = 4.dp

/**
 * 底栏之上需要留出的净空（底栏高度 + 外边距）。
 *
 * 列表页的 `contentPadding` 要用它把最后一条内容顶到底栏上边缘之上，
 * 否则最后一条内容会停在底栏上边缘之下，被半透明遮罩洗白。
 */
val DOCK_CLEARANCE: Dp = DOCK_HEIGHT + DOCK_MARGIN

/**
 * 深浅色判定。
 *
 * 官方用 `!isSystemInDarkTheme()`（跟着系统走）；本工程支持「浅色 / 深色 / 跟随系统」
 * 三档，所以取**应用实际主题**的背景色明度（`#F7F7F8` 浅 / `#0B0B0C` 深）。
 *
 * ⚠️ 这个函数问的是「**是不是浅色**」⇒ 调用处**不要**再取反（见 [LiquidBottomTabs] 里的用法）。
 */
@Composable
private fun isAppLightTheme(): Boolean =
    MaterialTheme.colorScheme.background.luminance() > 0.5f

private fun Color.luminance(): Float =
    (0.299f * red + 0.587f * green + 0.114f * blue)


internal val LocalLiquidBottomTabScale =
    staticCompositionLocalOf { { 1f } }

internal fun dockLog(msg: String) {
    try {
        java.io.File("/data/data/com.ytdown.app/files/dock.log").appendText(msg + "\n")
    } catch (t: Throwable) {
    }
}

/**
 * 当前可见行里，**各个 Tab 的按压信号源**（登记顺序 = Tab 序号）。
 *
 * `content` 会被画两遍：
 * - ① 可见行（`LocalLiquidBottomTabInteractive = true`）—— 真正接收点击的那一份，
 *   每个 Tab 在这里登记自己的 [MutableInteractionSource]；
 * - ② 隐形录制行（`= false`）—— 只用来录 accent 染色层，不登记、不参与命中。
 */
internal val LocalLiquidBottomTabSourceRegistry =
    staticCompositionLocalOf<SnapshotStateList<MutableInteractionSource>?> { null }

/**
 * 这一份 `content` 是否参与命中测试。
 *
 * 官方把同一份 `content` 画两遍，**隐形那一份（alpha = 0）却也带着完整 clickable**，
 * 而且它盖在可见行之上 —— 于是「透明层抢走点击」：真正被点到的永远是看不见的那份。
 * ⇒ 隐形录制行必须置为 `false`，让它退回成纯视觉录制层。
 */
internal val LocalLiquidBottomTabInteractive =
    staticCompositionLocalOf { true }

@Composable
fun RowScope.LiquidBottomTab(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val scale = LocalLiquidBottomTabScale.current
    val interactive = LocalLiquidBottomTabInteractive.current
    val registry = LocalLiquidBottomTabSourceRegistry.current

    // ★ 官方这里是 `interactionSource = null` —— 拿不到任何按压状态，
    //   按下的那一刻没有任何东西可以通知上层。
    //   换成真实 source 后：clickable 的按压状态可被监听，
    //   按下 → press()、松手 → release()，果冻膨胀由此驱动。
    val interactionSource = remember { MutableInteractionSource() }

    if (interactive && registry != null) {
        DisposableEffect(interactionSource) {
            registry += interactionSource
            onDispose { registry -= interactionSource }
        }
    }

    Column(
        modifier
            .clip(Capsule())
            .then(
                if (interactive) {
                    Modifier.clickable(
                        interactionSource = interactionSource,
                        indication = null,
                        role = Role.Tab,
                        onClick = onClick
                    )
                } else {
                    // 隐形录制行：纯视觉层，不挂 clickable → 不再抢走可见行的点击
                    Modifier
                }
            )
            .fillMaxHeight()
            .weight(1f)
            .graphicsLayer {
                val scale = scale()
                scaleX = scale
                scaleY = scale
            },
        verticalArrangement = Arrangement.spacedBy(2f.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
        content = content
    )
}

@Composable
fun LiquidBottomTabs(
    selectedTabIndex: () -> Int,
    onTabSelected: (index: Int) -> Unit,
    backdrop: Backdrop,
    tabsCount: Int,
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit
) {
    // ★★ 主题判定：**不要加 `!`**。
    //
    // 官方原文是 `val isLightTheme = !isSystemInDarkTheme()`（`!` 是因为官方那个函数
    // 问的是「是不是深色」）。本工程换成了 `isAppLightTheme()`，它问的已经是
    // 「是不是浅色」⇒ 再取反就**整个反过来了**：
    // 浅色模式下 `isLightTheme = false` ⇒ 底色取到 `Color.Black.copy(0.6f)`
    // ⇒ 近白页面上压了一块半透明黑板 = 「死灰塑料板」，深色图标压在上面毫无对比度。
    // （这一条是浅色模式材质全错的**唯一根因**。）
    val isLightTheme = isAppLightTheme()
    val accentColor =
        if (isLightTheme) Color(0xFF0088FF)
        else Color(0xFF0091FF)
    // 亚克力底色走**主题 token**（`LocalDockPalette.baseColor`）：
    // 浅色 `#FFFFFF` @ 40% / 深色 `#1A1A1A` @ 40% —— 与官方 `#FAFAFA/#121212` @ 40% 同档。
    //
    // ⚠️ 为什么是 40% 而不是 60%：
    // 底色是**盖在模糊层之上**的，近白页面 + 60% 白 = 又白又闷的塑料板；
    // alpha 越大越不透，玻璃就没了。工程自己的 `DockPalette` 也写明了「压到 90% 以上
    // 就会发灰发闷、失去玻璃感」。用 token 也避免组件里出现裸色值。
    val containerColor = LocalDockPalette.current.baseColor

    val tabsBackdrop = rememberLayerBackdrop()

    BoxWithConstraints(
        modifier,
        contentAlignment = Alignment.CenterStart
    ) {
        val density = LocalDensity.current
        val tabWidth = with(density) {
            (constraints.maxWidth.toFloat() - 8f.dp.toPx()) / tabsCount
        }

        val offsetAnimation = remember { Animatable(0f) }
        val panelOffset by remember(density) {
            derivedStateOf {
                val fraction = (offsetAnimation.value / constraints.maxWidth).fastCoerceIn(-1f, 1f)
                with(density) {
                    4f.dp.toPx() * fraction.sign * EaseOut.transform(abs(fraction))
                }
            }
        }

        val isLtr = LocalLayoutDirection.current == LayoutDirection.Ltr
        val animationScope = rememberCoroutineScope()

        // 可见行各 Tab 的按压信号源（登记顺序 = Tab 序号）
        val tabSources = remember { mutableStateListOf<MutableInteractionSource>() }

        // ★★★ 根因修复（两层）★★★
        //
        // ① 状态对象必须稳定。
        //    官方是 `remember(selectedTabIndex) { mutableIntStateOf(selectedTabIndex()) }`，
        //    而 `selectedTabIndex` 是调用方每次重组都**新建的 lambda**
        //    （例如 `{ dockDestination.ordinal }`）⇒ 拿它当 `remember` 的 key，
        //    **每次重组都会重建 currentIndex 的状态对象**；
        //    而 `snapshotFlow { currentIndex }` 捕获的是第一次组合时那个**旧对象**，
        //    重建之后它永远读到旧值 ⇒ `animateToValue()` 永远不被调用
        //    ⇒ **药丸不跟随选中态、切页没有果冻滑动**。
        //    ⇒ 改成 keyless `remember`：状态对象全程稳定。
        //
        // ② 读取入口必须是**快照状态**，不能是「捕获到的普通 lambda」。
        //    effect 里如果直接 `snapshotFlow { selectedTabIndex() }`，
        //    捕获的是首次组合时的旧 lambda ⇒ 读到的永远是旧路由。
        //    ⇒ 用 `rememberUpdatedState` 包一层：它是一个稳定的状态对象，
        //    每次重组写入最新 lambda，而 `snapshotFlow` 能观察到它的变化。
        val selectedTabIndexState = rememberUpdatedState(selectedTabIndex)
        val onTabSelectedState = rememberUpdatedState(onTabSelected)

        var currentIndex by remember {
            mutableIntStateOf(selectedTabIndex())
        }
        val dampedDragAnimation = remember(animationScope) {
            DampedDragAnimation(
                animationScope = animationScope,
                initialValue = selectedTabIndex().toFloat(),
                valueRange = 0f..(tabsCount - 1).toFloat(),
                visibilityThreshold = 0.001f,
                initialScale = 1f,
                pressedScale = 78f / 56f,
                onDragStarted = {},
                onDragStopped = {
                    dockLog("DDA.onDragStopped targetValue=$targetValue")
                    val targetIndex = targetValue.fastRoundToInt().fastCoerceIn(0, tabsCount - 1)
                    currentIndex = targetIndex
                    animateToValue(targetIndex.toFloat())
                    animationScope.launch {
                        offsetAnimation.animateTo(
                            0f,
                            spring(1f, 300f, 0.5f)
                        )
                    }
                },
                onDrag = { _, dragAmount ->
                    dockLog("DDA.onDrag amount=${dragAmount.x}")
                    updateValue(
                        (targetValue + dragAmount.x / tabWidth * if (isLtr) 1f else -1f)
                            .fastCoerceIn(0f, (tabsCount - 1).toFloat())
                    )
                    animationScope.launch {
                        offsetAnimation.snapTo(offsetAnimation.value + dragAmount.x)
                    }
                }
            )
        }
        // 外部选中态（路由）→ 内部 currentIndex
        // ★ key 用 Unit：selectedTabIndex 每次重组都是新 lambda，拿它当 key 会反复重启 effect；
        //   新鲜度由上面的 rememberUpdatedState 保证。
        LaunchedEffect(Unit) {
            snapshotFlow { selectedTabIndexState.value() }
                .distinctUntilChanged()
                .collectLatest { index ->
                    currentIndex = index
                    // ★ 路由变了 → 拖拽偏移**强制归零**（snapTo，不播动画）。
                    //
                    //   `offsetAnimation` 只由手势推动，它给整条底栏（图标 + 文字 + 玻璃）
                    //   加一个最多 ±4dp 的整体平移。一旦路由切换时它还残留着非零值，
                    //   底栏就会整体偏出去 —— 这就是「图标、文字、背景采样一起偏」的那类症状。
                    //
                    //   为什么用 snapTo 而不是 animateTo(0f)：
                    //   `Animatable.snapTo` 会**掐掉在跑的动画并把值直接落位**（Compose 1.12.1
                    //   的 Animatable 没有 cancel()，value 也不可写，snapTo 是唯一的原语），
                    //   不会和官方的果冻动画抢同一个 Animatable。
                    //
                    //   只在**路由**变化时归零（不是 currentIndex 变化）：
                    //   拖拽松手也会改 currentIndex，那时官方果冻的收尾弹簧还在跑，
                    //   在这里 snapTo 会把果冻的手感砍掉。
                    offsetAnimation.snapTo(0f)
                }
        }
        // 内部选中态变化 → 官方的果冻滑动（animateToValue 内部就是 press → 移动 → release）
        // ★ distinctUntilChanged：snapshotFlow 每次快照提交都会发射一次，
        //   不去重的话药丸会被反复 press/release（持续抖动）。
        LaunchedEffect(dampedDragAnimation) {
            snapshotFlow { currentIndex }
                .distinctUntilChanged()
                .drop(1)
                .collectLatest { index ->
                    dampedDragAnimation.animateToValue(index.toFloat())
                    onTabSelectedState.value(index)
                }
        }

        // 当前选中 Tab 的按压信号源：按下 → press()，松手 → release()
        //
        // ⚠️ 只监听「当前选中」这一份：
        //   若监听全部 Tab，按住一个**未选中**的图标会让远处那颗药丸膨胀
        //   （就是之前踩过的「巨大白气球」坑）；官方本身也只有按住药丸才有反馈。
        val selectedTabSource = tabSources.getOrNull(currentIndex)
        LaunchedEffect(selectedTabSource) {
            selectedTabSource?.interactions?.collect { interaction ->
                when (interaction) {
                    is PressInteraction.Press -> {
                        dockLog("SRC Press -> press()")
                        dampedDragAnimation.press()
                    }
                    is PressInteraction.Release -> {
                        dockLog("SRC Release -> release()")
                        dampedDragAnimation.release()
                    }
                    is PressInteraction.Cancel -> {
                        dockLog("SRC Cancel -> release()")
                        dampedDragAnimation.release()
                    }
                }
            }
        }

        val interactiveHighlight = remember(animationScope) {
            InteractiveHighlight(
                animationScope = animationScope,
                position = { size, offset ->
                    Offset(
                        if (isLtr) (dampedDragAnimation.value + 0.5f) * tabWidth + panelOffset
                        else size.width - (dampedDragAnimation.value + 0.5f) * tabWidth + panelOffset,
                        size.height / 2f
                    )
                }
            )
        }

        // 探针：每 500ms 采样一次关键状态，用来抓「卡死」
        LaunchedEffect(Unit) {
            while (true) {
                kotlinx.coroutines.delay(500)
                dockLog(
                    "STATE pp=${dampedDragAnimation.pressProgress} val=${dampedDragAnimation.value} " +
                        "tgt=${dampedDragAnimation.targetValue} sx=${dampedDragAnimation.scaleX} " +
                        "ih=${interactiveHighlight.pressProgress} idx=$currentIndex"
                )
            }
        }

        // ★ 兜底：滑动手势一旦结束，强制把高光的 pressProgress 归零。
        //   高光若卡在 1.0（手势被吞 / Release 丢失 / 协程被取消），
        //   就会留下一层退不掉的灰雾 —— 这里用状态监听做最后一道保险。
        LaunchedEffect(interactiveHighlight) {
            snapshotFlow { interactiveHighlight.isPressing }
                .distinctUntilChanged()
                .collect { pressing ->
                    if (!pressing) {
                        dockLog("IH fallback -> pressProgress=0")
                        interactiveHighlight.release()
                    }
                }
        }

        // ★ 节点离开组合时的硬复位。
        //   ⚠️ 组合销毁时 rememberCoroutineScope() 的 job **先于** onDispose 被取消，
        //   所以这里不能往 animationScope 上 launch（那是空操作），
        //   必须用一个一次性的独立 scope 把按下态直接落回 0。
        DisposableEffect(dampedDragAnimation, interactiveHighlight) {
            onDispose {
                val scope = CoroutineScope(Dispatchers.Main.immediate)
                scope.launch {
                    try {
                        dampedDragAnimation.reset()
                        interactiveHighlight.reset()
                    } finally {
                        scope.cancel()
                    }
                }
            }
        }

        // ① 可见行：**唯一接收点击的一层**（Tab 在这里登记自己的按压信号源）
        CompositionLocalProvider(
            LocalLiquidBottomTabSourceRegistry provides tabSources
        ) {
            Row(
                Modifier
                    .graphicsLayer {
                        translationX = panelOffset
                    }
                    .drawBackdrop(
                        backdrop = backdrop,
                        shape = { Capsule() },
                        effects = {
                            vibrancy()
                            blur(8f.dp.toPx())
                            lens(24f.dp.toPx(), 24f.dp.toPx())
                        },
                        layerBlock = {
                            val progress = dampedDragAnimation.pressProgress
                            val scale = lerp(1f, 1f + 16f.dp.toPx() / size.width, progress)
                            // ★ 与水滴块同一把锁：形变极值统一钳死
                            scaleX = scale.coerceIn(0.8f, 1.45f)
                            scaleY = scale.coerceIn(0.8f, 1.45f)
                        },
                        onDrawSurface = { drawRect(containerColor) }
                    )
                    .then(interactiveHighlight.modifier)
                    .height(64f.dp)
                    .fillMaxWidth()
                    .padding(4f.dp),
                verticalAlignment = Alignment.CenterVertically,
                content = content
            )
        }

        // ② 隐形录制行：只负责把 accent 染色层录进 tabsBackdrop（水滴块靠它折射出选中态颜色）
        //    ⇒ `LocalLiquidBottomTabInteractive = false`：它**不挂 clickable**，
        //      不再作为一个看不见的透明层抢走可见行的点击。
        CompositionLocalProvider(
            LocalLiquidBottomTabScale provides {
                lerp(1f, 1.2f, dampedDragAnimation.pressProgress)
            },
            LocalLiquidBottomTabSourceRegistry provides tabSources,
            LocalLiquidBottomTabInteractive provides false
        ) {
            Row(
                Modifier
                    .clearAndSetSemantics {}
                    .alpha(0f)
                    .layerBackdrop(tabsBackdrop)
                    .graphicsLayer {
                        translationX = panelOffset
                    }
                    .drawBackdrop(
                        backdrop = backdrop,
                        shape = { Capsule() },
                        effects = {
                            val progress = dampedDragAnimation.pressProgress
                            vibrancy()
                            blur(8f.dp.toPx())
                            lens(
                                24f.dp.toPx() * progress,
                                24f.dp.toPx() * progress
                            )
                        },
                        highlight = {
                            val progress = dampedDragAnimation.pressProgress
                            Highlight.Default.copy(alpha = progress)
                        },
                        onDrawSurface = { drawRect(containerColor) }
                    )
                    .then(interactiveHighlight.modifier)
                    .height(56f.dp)
                    .fillMaxWidth()
                    .padding(horizontal = 4f.dp)
                    .graphicsLayer(colorFilter = ColorFilter.tint(accentColor)),
                verticalAlignment = Alignment.CenterVertically,
                content = content
            )
        }

        Box(
            Modifier
                .padding(horizontal = 4f.dp)
                .graphicsLayer {
                    translationX =
                        if (isLtr) dampedDragAnimation.value * tabWidth + panelOffset
                        else size.width - (dampedDragAnimation.value + 1f) * tabWidth + panelOffset
                }
                .then(interactiveHighlight.gestureModifier)
                .then(dampedDragAnimation.modifier)
                // ★ 把水滴块上的按下 / 抬起，转成「当前选中 Tab」的按压信号：
                //   水滴块是盖在选中 Tab 之上的顶层节点，真正的按下事件被它接走，
                //   Tab 自己的 clickable 拿不到 → 这里把 Press/Release 转发给它的
                //   MutableInteractionSource，于是 press() / release() 统一由
                //   「isPressed」驱动（与官方手势流同目标，幂等）。
                //   ⚠️ Compose 1.12 里旧名是 PressInteraction.Down，
                //      现在叫 PressInteraction.Press(pressPosition)。
                .then(
                    if (selectedTabSource != null) {
                        Modifier.pointerInput(selectedTabSource) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                val press = PressInteraction.Press(down.position)
                                var released = false
                                dockLog("FWD down pos=${down.position}")
                                selectedTabSource.tryEmit(press)
                                try {
                                    // ★ 不再用 waitForUpOrCancellation()：
                                    //   它的判定是「事件里任一 change 被消费 ⇒ 返回 null」，
                                    //   而可见行的 clickable 消费了 down
                                    //   ⇒ 它会在**第一个 move 事件**就返回 null，
                                    //   于是提前发出 Cancel ⇒ 果冻在拖拽途中就泄气
                                    //   （真机探针 sx 从 1.393 塌回 0.97），
                                    //   而 InteractiveHighlight 的手势还活着
                                    //   ⇒ 它的 pressProgress 停在 1.0 ⇒ 灰雾不退 + 胶囊错位。
                                    //   这里自己一直等到**真正的 up**。
                                    while (true) {
                                        val event = awaitPointerEvent()
                                        val change = event.changes
                                            .fastFirstOrNull { it.id == down.id } ?: break
                                        if (change.changedToUpIgnoreConsumed()) {
                                            dockLog(
                                                "FWD up ptr=${change.id} " +
                                                    "changes=${event.changes.size} " +
                                                    "consumed=${change.isConsumed}"
                                            )
                                            selectedTabSource.tryEmit(PressInteraction.Release(press))
                                            released = true
                                            break
                                        }
                                    }
                                } finally {
                                    // ★ 强制兜底：手势被吞 / 协程被取消时，
                                    //   Release 与 Cancel 都会**发不出去**
                                    //   ⇒ pressProgress 永远卡在 1.0 ⇒ 高光退不掉的灰雾。
                                    //   只要没有正常发出过 Release，就无条件补一次 Cancel。
                                    //   tryEmit 是非挂起调用，在取消态下依然安全。
                                    if (!released) {
                                        dockLog("FWD fallback -> Cancel")
                                        selectedTabSource.tryEmit(PressInteraction.Cancel(press))
                                    }
                                }
                            }
                        }
                    } else {
                        Modifier
                    }
                )
                .drawBackdrop(
                    backdrop = rememberCombinedBackdrop(backdrop, tabsBackdrop),
                    shape = { Capsule() },
                    effects = {
                        val progress = dampedDragAnimation.pressProgress
                        lens(
                            10f.dp.toPx() * progress,
                            14f.dp.toPx() * progress,
                            chromaticAberration = true
                        )
                    },
                    highlight = {
                        val progress = dampedDragAnimation.pressProgress
                        Highlight.Default.copy(alpha = progress)
                    },
                    shadow = {
                        val progress = dampedDragAnimation.pressProgress
                        Shadow(alpha = progress)
                    },
                    innerShadow = {
                        val progress = dampedDragAnimation.pressProgress
                        InnerShadow(
                            radius = 8f.dp * progress,
                            alpha = progress
                        )
                    },
                    layerBlock = {
                        scaleX = dampedDragAnimation.scaleX
                        scaleY = dampedDragAnimation.scaleY
                        val velocity = dampedDragAnimation.velocity / 10f
                        scaleX /= 1f - (velocity * 0.75f).fastCoerceIn(-0.2f, 0.2f)
                        scaleY *= 1f - (velocity * 0.25f).fastCoerceIn(-0.2f, 0.2f)
                        // ★ 锁定形变极值（防拉爆）
                        //   速度项的分母最小只有 0.8，而按下态本身已经是
                        //   pressedScale = 78/56 ≈ 1.393 ⇒ 最坏 1.393 / 0.8 ≈ 1.74 倍，
                        //   「长按 + 快速滑动」就会瞬间把胶囊拉爆。
                        //   这里在算完之后硬钳死，任何速度都再也突破不了。
                        scaleX = scaleX.coerceIn(0.8f, 1.45f)
                        scaleY = scaleY.coerceIn(0.8f, 1.45f)
                    },
                    onDrawSurface = {
                        val progress = dampedDragAnimation.pressProgress
                        drawRect(
                            if (isLightTheme) Color.Black.copy(0.1f)
                            else Color.White.copy(0.1f),
                            alpha = 1f - progress
                        )
                        drawRect(Color.Black.copy(alpha = 0.03f * progress))
                    }
                )
                .height(56f.dp)
                .fillMaxWidth(1f / tabsCount)
        )
    }
}

class DampedDragAnimation(
    private val animationScope: CoroutineScope,
    val initialValue: Float,
    val valueRange: ClosedRange<Float>,
    val visibilityThreshold: Float,
    val initialScale: Float,
    val pressedScale: Float,
    val onDragStarted: DampedDragAnimation.(position: Offset) -> Unit,
    val onDragStopped: DampedDragAnimation.() -> Unit,
    val onDrag: DampedDragAnimation.(size: IntSize, dragAmount: Offset) -> Unit,
) {

    private val valueAnimationSpec =
        spring(1f, 1000f, visibilityThreshold)
    private val velocityAnimationSpec =
        spring(0.5f, 300f, visibilityThreshold * 10f)
    private val pressProgressAnimationSpec =
        spring(1f, 1000f, 0.001f)
    private val scaleXAnimationSpec =
        spring(0.6f, 250f, 0.001f)
    private val scaleYAnimationSpec =
        spring(0.7f, 250f, 0.001f)

    private val valueAnimation =
        Animatable(initialValue, visibilityThreshold)
    private val velocityAnimation =
        Animatable(0f, 5f)
    private val pressProgressAnimation =
        Animatable(0f, 0.001f)
    private val scaleXAnimation =
        Animatable(initialScale, 0.001f)
    private val scaleYAnimation =
        Animatable(initialScale, 0.001f)

    private val mutatorMutex = MutatorMutex()

    private val velocityTracker = VelocityTracker()

    val value: Float get() = valueAnimation.value
    val progress: Float get() = (value - valueRange.start) / (valueRange.endInclusive - valueRange.start)
    val targetValue: Float get() = valueAnimation.targetValue
    val pressProgress: Float get() = pressProgressAnimation.value
    val scaleX: Float get() = scaleXAnimation.value
    val scaleY: Float get() = scaleYAnimation.value
    val velocity: Float get() = velocityAnimation.value

    val modifier: Modifier = Modifier.pointerInput(Unit) {
        inspectDragGestures(
            onDragStart = { down ->
                dockLog("DDA.gesture START pos=${down.position}")
                onDragStarted(down.position)
                press()
            },
            onDragEnd = {
                dockLog("DDA.gesture END")
                onDragStopped()
                release()
            },
            onDragCancel = {
                dockLog("DDA.gesture CANCEL")
                onDragStopped()
                release()
            }
        ) { change, dragAmount ->
            onDrag(size, dragAmount)
        }
    }

    fun press() {
        dockLog("DDA.press() enter")
        velocityTracker.resetTracking()
        animationScope.launch {
            launch { pressProgressAnimation.animateTo(1f, pressProgressAnimationSpec) }
            launch { scaleXAnimation.animateTo(pressedScale, scaleXAnimationSpec) }
            launch { scaleYAnimation.animateTo(pressedScale, scaleYAnimationSpec) }
        }
    }

    fun release() {
        dockLog("DDA.release() enter value=$value target=$targetValue")
        animationScope.launch {
            awaitFrame()
            if (value != targetValue) {
                val threshold = (valueRange.endInclusive - valueRange.start) * 0.025f
                dockLog("DDA.release() WAIT value=$value target=$targetValue thr=$threshold")
                // ★ 收敛等待必须有上限（真机取证后加的）：
                //   value 的弹簧是 spring(1f, 1000f) ⇒ 阻尼比 500（极过阻尼），
                //   从半个 Tab 收敛到阈值内要 ~2 秒；拖拽中目标还在被不断改写，
                //   这个 first() 极可能永远不返回
                //   ⇒ pressProgress / scale 的复位永远不执行
                //   ⇒ 高光卡在 1.0（灰雾）+ 胶囊停在 1.393 倍（错位）。
                //   超过上限就强制复位：按下态不允许无限期挂着。
                val settled = withTimeoutOrNull(RELEASE_SETTLE_TIMEOUT_MS) {
                    snapshotFlow { valueAnimation.value }
                        .filter { abs(it - valueAnimation.targetValue) < threshold }
                        .first()
                    true
                } ?: false
                dockLog("DDA.release() settled=$settled")
            }
            launch { pressProgressAnimation.animateTo(0f, pressProgressAnimationSpec) }
            launch { scaleXAnimation.animateTo(initialScale, scaleXAnimationSpec) }
            launch { scaleYAnimation.animateTo(initialScale, scaleYAnimationSpec) }
            dockLog("DDA.release() exit")
        }
    }

    /**
     * 彻底复位（不播动画，直接落位）。
     *
     * ★ API 事实（javap `androidx.compose.animation.core.Animatable` @ Compose 1.12.1）：
     *   **没有** `cancel()`，也**没有**可写的 `value`（只有 `getValue()`）。
     *   可用的只有 `snapTo()` / `stop()` / `animateTo()`。
     *   `stop()` 是「让动画跑完」，方向相反；
     *   `snapTo()` 会**掐掉在跑的动画并把值直接落位** —— 正是这里需要的原语。
     */
    suspend fun reset() {
        pressProgressAnimation.snapTo(0f)
        scaleXAnimation.snapTo(initialScale)
        scaleYAnimation.snapTo(initialScale)
    }

    fun updateValue(value: Float) {
        val targetValue = value.coerceIn(valueRange)
        animationScope.launch {
            launch { valueAnimation.animateTo(targetValue, valueAnimationSpec) { updateVelocity() } }
        }
    }

    fun animateToValue(value: Float) {
        animationScope.launch {
            mutatorMutex.mutate {
                press()
                val targetValue = value.coerceIn(valueRange)
                launch { valueAnimation.animateTo(targetValue, valueAnimationSpec) }
                if (velocity != 0f) {
                    launch { velocityAnimation.animateTo(0f, velocityAnimationSpec) }
                }
                release()
            }
        }
    }

    private fun updateVelocity() {
        velocityTracker.addPosition(
            Clock.System.now().toEpochMilliseconds(),
            Offset(value, 0f)
        )
        val targetVelocity = velocityTracker.calculateVelocity().x / (valueRange.endInclusive - valueRange.start)
        animationScope.launch { velocityAnimation.animateTo(targetVelocity, velocityAnimationSpec) }
    }

    private companion object {
        /**
         * 复位前等待 value 收敛的上限（毫秒）。
         *
         * 官方是**无限期**等 value 收敛，但本工程 value 的弹簧是 `spring(1f, 1000f)`
         * （阻尼比 500，极过阻尼），从半个 Tab 收敛到阈值内要 ~2 秒，
         * 拖拽中甚至永远不收敛 ⇒ 按下态退不回去。
         * 这里给一个有界等待，果冻的「按住感」保留，但状态一定会回来。
         */
        const val RELEASE_SETTLE_TIMEOUT_MS = 400L
    }
}

class InteractiveHighlight(
    val animationScope: CoroutineScope,
    val position: (size: Size, offset: Offset) -> Offset = { _, offset -> offset }
) {

    private val pressProgressAnimationSpec =
        spring(0.5f, 300f, 0.001f)
    private val positionAnimationSpec =
        spring(0.5f, 300f, Offset.VisibilityThreshold)

    private val pressProgressAnimation =
        Animatable(0f, 0.001f)
    private val positionAnimation =
        Animatable(Offset.Zero, Offset.VectorConverter, Offset.VisibilityThreshold)

    private var startPosition = Offset.Zero
    val pressProgress: Float get() = pressProgressAnimation.value
    val offset: Offset get() = positionAnimation.value - startPosition

    /**
     * 高光手势是否正在进行中（**可观察状态**）。
     *
     * ★ 用途：状态监听兜底。
     *   手势一旦结束（正常抬起 / 异常取消 / 协程被取消），
     *   它就翻回 false，外部据此强制把 [pressProgress] 归零，
     *   避免高光卡在 1.0 变成一层退不掉的灰雾。
     */
    private val pressingState = mutableStateOf(false)

    var isPressing: Boolean
        get() = pressingState.value
        private set(value) {
            pressingState.value = value
        }

    /**
     * 强制把高光按下态归零（幂等，可重复调用）。
     *
     * 正常路径由手势的 `onDragEnd` / `onDragCancel` 触发；
     * 异常路径由 `inspectDragGestures` 的 finally 兜底 + 上层状态监听兜底。
     */
    fun release() {
        animationScope.launch {
            launch { pressProgressAnimation.animateTo(0f, pressProgressAnimationSpec) }
            launch { positionAnimation.animateTo(startPosition, positionAnimationSpec) }
        }
    }

    /**
     * 彻底复位高光（不播动画，直接落位）。
     *
     * ★ API 事实（javap `Animatable` @ Compose 1.12.1）：**没有** `cancel()`，
     *   `value` 也**不可写**；`stop()` 是「让动画跑完」，方向相反。
     *   `snapTo()` 会掐掉在跑的动画并把值直接落位 —— 正是这里需要的原语。
     */
    suspend fun reset() {
        pressProgressAnimation.snapTo(0f)
        positionAnimation.snapTo(startPosition)
    }

    private val shader =
        if (isRuntimeShaderSupported()) {
            RuntimeShader(
                """
uniform float2 size;
layout(color) uniform half4 color;
uniform float radius;
uniform float2 position;

half4 main(float2 coord) {
    float dist = distance(coord, position);
    float intensity = smoothstep(radius, radius * 0.5, dist);
    return color * intensity;
}"""
            )
        } else {
            null
        }

    val modifier: Modifier =
        Modifier.drawWithContent {
            val progress = pressProgressAnimation.value
            if (progress > 0f) {
                if (shader != null) {
                    drawRect(
                        Color.White.copy(0.08f * progress),
                        blendMode = BlendMode.Plus
                    )
                    shader.apply {
                        val position = position(size, positionAnimation.value)
                        setFloatUniform("size", size.width, size.height)
                        setColorUniform("color", Color.White.copy(0.15f * progress))
                        setFloatUniform("radius", size.minDimension * 1.5f)
                        setFloatUniform(
                            "position",
                            position.x.fastCoerceIn(0f, size.width),
                            position.y.fastCoerceIn(0f, size.height)
                        )
                    }
                    drawRect(
                        ShaderBrush(shader.asComposeShader()),
                        blendMode = BlendMode.Plus
                    )
                } else {
                    drawRect(
                        Color.White.copy(0.25f * progress),
                        blendMode = BlendMode.Plus
                    )
                }
            }

            drawContent()
        }

    val gestureModifier: Modifier =
        Modifier.pointerInput(animationScope) {
            inspectDragGestures(
                onDragStart = { down ->
                    dockLog("IH.gesture START pos=${down.position}")
                    isPressing = true
                    startPosition = down.position
                    animationScope.launch {
                        launch { pressProgressAnimation.animateTo(1f, pressProgressAnimationSpec) }
                        launch { positionAnimation.snapTo(startPosition) }
                    }
                },
                onDragEnd = {
                    dockLog("IH.gesture END")
                    isPressing = false
                    release()
                },
                onDragCancel = {
                    dockLog("IH.gesture CANCEL")
                    isPressing = false
                    release()
                }
            ) { change, _ ->
                animationScope.launch { positionAnimation.snapTo(change.position) }
            }
        }
}

suspend fun PointerInputScope.inspectDragGestures(
    onDragStart: (down: PointerInputChange) -> Unit = {},
    onDragEnd: (change: PointerInputChange) -> Unit = {},
    onDragCancel: () -> Unit = {},
    onDrag: (change: PointerInputChange, dragAmount: Offset) -> Unit
) {
    awaitEachGesture {
        val initialDown = awaitFirstDown(false, PointerEventPass.Initial)

        val down = awaitFirstDown(false)
        val drag = initialDown

        var settled = false
        try {
            onDragStart(down)
            onDrag(drag, Offset.Zero)
            val upEvent =
                drag(
                    pointerId = drag.id,
                    onDrag = { onDrag(it, it.positionChange()) }
                )
            if (upEvent == null) {
                onDragCancel()
            } else {
                onDragEnd(upEvent)
            }
            settled = true
        } finally {
            // ★ 兜底：协程被取消（节点离开组合 / 指针被别处抢走 / 手势被吞）时，
            //   onDragEnd 与 onDragCancel 可能**一次都没跑**
            //   ⇒ 果冻按下态与高光 pressProgress 永远退不回去 ⇒ 灰雾卡死。
            //   这里保证「手势结束」这个信号一定送达。
            //   onDragCancel 是非挂起 lambda，取消态下依然可安全调用。
            if (!settled) {
                onDragCancel()
            }
        }
    }
}

private suspend inline fun AwaitPointerEventScope.drag(
    pointerId: PointerId,
    onDrag: (PointerInputChange) -> Unit
): PointerInputChange? {
    val isPointerUp = currentEvent.changes.fastFirstOrNull { it.id == pointerId }?.pressed != true
    if (isPointerUp) {
        return null
    }
    var pointer = pointerId
    while (true) {
        val change = awaitDragOrUp(pointer) ?: return null
        if (change.isConsumed) {
            return null
        }
        if (change.changedToUpIgnoreConsumed()) {
            return change
        }
        onDrag(change)
        pointer = change.id
    }
}

private suspend inline fun AwaitPointerEventScope.awaitDragOrUp(
    pointerId: PointerId
): PointerInputChange? {
    var pointer = pointerId
    while (true) {
        val event = awaitPointerEvent()
        val dragEvent = event.changes.fastFirstOrNull { it.id == pointer } ?: return null
        if (dragEvent.changedToUpIgnoreConsumed()) {
            // ★ 取证探针：只在 up 事件上打（不刷屏）。
            //   changes = 该事件里的指针总数；otherDown = 仍然按着的另一根手指。
            //   若 otherDown != null，官方逻辑会把拖拽**转交给第二根手指**，
            //   抬手后 onDrag 仍会继续推进 ⇒ 药丸乱窜（错位）+ 高光永不结束（灰雾）。
            val otherDown = event.changes.fastFirstOrNull { it.pressed }
            dockLog(
                "UP ptr=${dragEvent.id} changes=${event.changes.size} " +
                    "otherDown=${otherDown?.id} consumed=${dragEvent.isConsumed}"
            )
            if (otherDown == null) {
                return dragEvent
            } else {
                pointer = otherDown.id
            }
        } else {
            val hasDragged = dragEvent.previousPosition != dragEvent.position
            if (hasDragged) {
                return dragEvent
            }
        }
    }
}
