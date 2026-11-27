package com.gcomic.app.ui.components

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged

/** 双指缩放的最小 / 最大倍率 */
private const val MIN_SCALE = 1f
private const val MAX_SCALE = 4f

/** 倍率回落到该值以下即视为「未放大」并复位位移 */
private const val RESET_THRESHOLD = 1.01f

/**
 * 阅读页整体是否已被容器放大（ReaderStage 长按放大）。
 * 为 true 时单页内不再自行缩放，手势全部交给外层容器，避免两层同时变换。
 */
val LocalReaderZoomed = compositionLocalOf<Boolean> { false }

/**
 * 双指缩放的委托目标（双页阅读模式专用）。
 *
 * 双页排版下两页是并排的两个独立 [ZoomablePage]，各自捏合只会放大其中一页，
 * 于是由阅读页容器（ReaderStage）提供一个委托：捏合倍率交给容器整体缩放，
 * 并排两页作为整体一起放大，效果与长按放大一致。
 */
class ReaderPinchZoomDelegate(
    private val onZoom: (scaleFactor: Float, centroid: Offset, width: Float, height: Float) -> Unit
) {
    fun zoom(scaleFactor: Float, centroid: Offset, width: Float, height: Float) =
        onZoom(scaleFactor, centroid, width, height)
}

/** 非空即表示当前为双页阅读模式，捏合手势交给 [ReaderPinchZoomDelegate] 整体缩放 */
val LocalReaderPinchZoom = compositionLocalOf<ReaderPinchZoomDelegate?> { null }

/**
 * true 表示捏合手势已由上层阅读容器统一接管（双页并排模式）。
 *
 * 并排两页是两个独立可组合项，双指分别落在左右两页时各自只能拿到一根手指，
 * 页内判定捏合永远不会成立，因此在这种模式下页内彻底放弃手势处理，
 * 把所有指针事件留给父容器，由父容器对两页整体缩放。
 */
val LocalReaderPinchHandledByParent = compositionLocalOf { false }

/**
 * 阅读页的缩放容器：双指捏合缩放（1x~4x）+ 放大后单指平移。
 *
 * 长按放大不在这里做：统一由阅读页容器（ReaderStage）对整个阅读区放大，
 * 单页模式放大整页、双页模式把并排两页作为整体一起放大，相对位置保持不变，
 * 避免与点击翻页同时触发造成二次放大。
 */
@Composable
fun ZoomablePage(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    var scale by remember { mutableFloatStateOf(MIN_SCALE) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val outerZoomed = LocalReaderZoomed.current
    // 双页模式：捏合不放大本页，而是由外层容器把并排两页一起放大
    val delegatePinch = LocalReaderPinchHandledByParent.current

    Box(
        modifier = modifier
            .clipToBounds()
            .pointerInput(outerZoomed, delegatePinch) {
                // 双页并排模式下捏合统一由阅读容器（父节点）处理：两页是两个独立可组合项，
                // 双指分别落在左右两页时页内只拿得到一根手指，页内判定必然失败。
                // 这里直接放弃手势拦截，避免与容器的整体缩放互相抢事件。
                if (outerZoomed || delegatePinch) return@pointerInput
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    if (scale <= RESET_THRESHOLD) {
                        // 未放大：只有出现第二根手指（双指捏合）才接管，
                        // 单指手势一律放行，纵向滚动 / 点击翻页仍归父级
                        while (true) {
                            val event = awaitPointerEvent()
                            if (event.changes.none { it.pressed }) return@awaitEachGesture
                            if (event.changes.count { it.pressed } >= 2) break
                        }
                    }
                    var active = true
                    while (active) {
                        val event = awaitPointerEvent()
                        if (event.changes.none { it.pressed }) break
                        val zoomChange = event.calculateZoom()
                        val panChange = event.calculatePan()
                        val current = scale
                        val next = (current * zoomChange).coerceIn(MIN_SCALE, MAX_SCALE)
                        if (next != current) {
                            val centroid = event.calculateCentroid()
                            val center = Offset(size.width / 2f, size.height / 2f)
                            offset += (centroid - center) * (1f - next / current)
                        }
                        scale = next
                        if (next > RESET_THRESHOLD) offset += panChange
                        offset = clampOffset(offset, next, size.width.toFloat(), size.height.toFloat())
                        if (next <= RESET_THRESHOLD) offset = Offset.Zero
                        event.changes.forEach { if (it.positionChanged()) it.consume() }
                        active = event.changes.any { it.pressed }
                    }
                    if (scale <= RESET_THRESHOLD) {
                        scale = MIN_SCALE
                        offset = Offset.Zero
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                }
        ) {
            content()
        }
    }
}

/** 平移边界：放大后画面边缘不脱离容器 */
private fun clampOffset(offset: Offset, scale: Float, width: Float, height: Float): Offset {
    if (scale <= RESET_THRESHOLD) return Offset.Zero
    val maxX = (width * (scale - 1f) / 2f).coerceAtLeast(0f)
    val maxY = (height * (scale - 1f) / 2f).coerceAtLeast(0f)
    return Offset(
        offset.x.coerceIn(-maxX, maxX),
        offset.y.coerceIn(-maxY, maxY)
    )
}
