package com.ytdown.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.Density
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop

/**
 * 采集源句柄 = 采集源侧的 [LayerBackdrop] + 消费者侧的 [Backdrop] + 「副本重录」触发器。
 *
 * ─────────────────────────────────────────────────────────────────────────
 * 根因（真机取证，屏宽 1260，详见 DESIGN.md「转场残留的坐标」）
 * ─────────────────────────────────────────────────────────────────────────
 *
 * `layerBackdrop` 录下来的**副本**是「录那一帧」的内容，副本活在
 * `rememberGraphicsLayer()` 里 —— 生命周期跟着 `LayerBackdrop`，
 * **跨页面导航不销毁，只有杀进程才清空**。
 *
 * NavHost 的转场给页面内容加了一个 `graphicsLayer` 平移（底层页退让 −30%W = −378px）。
 * 采集源节点在**这段平移里**录下了副本 ⇒ **副本内容整体偏 −378px**。
 *
 * 转场结束后页面回到 x=0，但采集源节点**不再重绘**
 * （转场只让**祖先**的 graphicsLayer 失效，子节点自己的 display list 是缓存的）
 * ⇒ `LayerBackdropNode.draw()` 不再执行 ⇒ **副本永远停在转场那一帧**。
 *
 * Dock 侧的几何是**对的**（实测采样偏移 `actual == expect`，`delta = 0`，
 * 偏移量在转场结束后确实回到 (66, 1758)），它只是按正确的偏移
 * 去采样一份**内容整体偏了 −378px 的旧副本**
 * ⇒ 玻璃里的橙色下载图标向左偏 378px（实测冷启动在 x≈1140，返回后在 x≈750）。
 *
 * ⚠️ 为什么不能用 `onGloballyPositioned` 触发：
 * `onGloballyPositioned` 只在**布局位置**变化时触发，而转场改的是
 * **绘制矩阵**（graphicsLayer 平移）—— 布局位置自始至终没变 ⇒ 回调不触发。
 * 但 `LayoutCoordinates` 对象是**活的**：转场中 `positionInWindow().x`
 * 实测会变成 −378，转场结束又回到 0 ⇒ **用它当「副本是否过期」的判据**。
 *
 * ── 修法 ──────────────────────────────────────────────────────────────────
 * ① 每帧检查采集源的**有效坐标**（布局位置 + 祖先平移）是否变化；
 *    变了 ⇒ 副本已过期（带着旧平移）⇒ `revision++`；
 * ② 采集源的 `onDraw` 读一次 `revision`
 *    ⇒ 它一变，`LayerBackdropNode` 的绘制失效 ⇒ `recordLayer()` 重跑 ⇒ 副本重录；
 * ③ 消费者侧的 [Backdrop] 包装器也读一次 `revision`
 *    ⇒ 它一变，Dock 重绘 ⇒ **同一帧内**（采集源在 NavHost 里、先画）
 *    Dock 就能显示新录的副本。
 *
 * ⇒ 转场期间副本跟着页面实时重录（玻璃始终贴在页面上），
 *   转场结束那一帧录到的是 x=0 的正确内容 ⇒ **偏移归零**。
 *
 * ⚠️ `onDraw` 的 lambda **必须 `remember` 住**：
 * `rememberLayerBackdrop` 内部是 `remember(graphicsLayer, onDraw)`，
 * lambda 一换身份就会**重建 `LayerBackdrop`** → `layerCoordinates` 被置 null
 * → 玻璃整个失效（比偏移更糟）。
 */
class SamplingBackdrop internal constructor(
    /** 采集源侧：给 `layerBackdrop(...)` 用。 */
    val layer: LayerBackdrop,
    /** 消费者侧：给 Dock 采样用（读版本号 → 触发 Dock 重绘）。 */
    val backdrop: Backdrop,
    private val revision: MutableIntState,
) {
    /**
     * 采集源节点的**活**坐标对象。
     *
     * 转场改的是绘制矩阵，`LayoutCoordinates` 对象本身一直有效，
     * 随时读 `positionInWindow()` 都能拿到**当前**的有效位置。
     */
    @Volatile
    internal var sourceCoordinates: LayoutCoordinates? = null

    /** 副本已过期 ⇒ 强制重录一次。 */
    fun invalidateRecording() {
        revision.intValue++
    }
}

/**
 * 消费者侧的包装器：读一次版本号，让**消费者**（Dock）也跟着重绘。
 *
 * 没有它的话，采集源重录了副本，但 Dock 不重绘 ⇒ 新副本永远显示不出来。
 */
private class RevisionAwareBackdrop(
    private val delegate: Backdrop,
    private val revision: MutableIntState,
) : Backdrop {

    override val isCoordinatesDependent: Boolean
        get() = delegate.isCoordinatesDependent

    override fun DrawScope.drawBackdrop(
        density: Density,
        coordinates: LayoutCoordinates?,
        layerBlock: (GraphicsLayerScope.() -> Unit)?,
    ) {
        // 读一次版本号：它一变 → 本节点的绘制失效 → Dock 重绘 → 显示新副本。
        revision.intValue
        with(delegate) { drawBackdrop(density, coordinates, layerBlock) }
    }
}

/**
 * 创建一个**会自愈**的采集源。
 *
 * 与 [rememberLayerBackdrop] 的区别：副本会在「采集源的有效坐标变化」时自动重录。
 */
@Composable
fun rememberSamplingBackdrop(): SamplingBackdrop {
    val revision = remember { mutableIntStateOf(0) }

    // ⚠️ 必须 remember 住：lambda 换身份 ⇒ LayerBackdrop 被重建 ⇒ 玻璃失效。
    val onDraw: ContentDrawScope.() -> Unit = remember(revision) {
        val r = revision
        {
            drawContent()
            // 读一次 revision：它一变，本节点（layerBackdrop 的绘制）就失效
            // ⇒ recordLayer() 重跑 ⇒ 副本重录。
            r.intValue
        }
    }
    val layer = rememberLayerBackdrop(onDraw = onDraw)
    val backdrop = remember(layer, revision) { RevisionAwareBackdrop(layer, revision) }
    val handle = remember(backdrop, layer, revision) {
        SamplingBackdrop(layer, backdrop, revision)
    }

    // ★ 副本过期检测器：每帧比对采集源的**有效坐标**。
    //
    //   转场改的是绘制矩阵，布局位置不变 ⇒ `onGloballyPositioned` 不会触发
    //   ⇒ 只能主动轮询活坐标对象（实测转场中 x 会变成 −378，结束后回到 0）。
    //
    //   坐标一变 ⇒ 副本里录的是旧矩阵下的内容 ⇒ 强制重录。
    LaunchedEffect(handle) {
        var lastX = Float.NaN
        var lastY = Float.NaN
        while (true) {
            withFrameNanos { }
            val coordinates = handle.sourceCoordinates ?: continue
            if (!coordinates.isAttached) continue
            val position = coordinates.positionInWindow()
            if (position.x != lastX || position.y != lastY) {
                lastX = position.x
                lastY = position.y
                handle.invalidateRecording()
            }
        }
    }

    return handle
}

/**
 * 采集源修饰符：挂上 [layerBackdrop]，并把采集源的活坐标交给句柄。
 *
 * 用法（顺序很重要，底色必须留在 `layerBackdrop` **之内**）：
 * ```
 * Modifier
 *     .samplingSource(sampling)
 *     .background(MaterialTheme.colorScheme.background)
 * ```
 */
fun Modifier.samplingSource(sampling: SamplingBackdrop): Modifier =
    this
        .layerBackdrop(sampling.layer)
        .onGloballyPositioned { sampling.sourceCoordinates = it }
