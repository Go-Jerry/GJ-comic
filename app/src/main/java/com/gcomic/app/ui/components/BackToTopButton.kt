package com.gcomic.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * 列表右下角悬浮「回到顶部」圆形按钮。
 *
 * 由调用方用 [visible] 控制出现时机（向下划动一段距离后显示），
 * 点击时对列表状态执行滚动回顶部。
 *
 * 出现/消失只做透明度过渡，不做缩放：布局尺寸全程不变，
 * 阴影（shadowElevation）不会随缩放逐帧重算，折叠屏分栏等重布局场景下不再掉帧。
 */
@Composable
fun BackToTopButton(
    visible: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = fadeIn(animationSpec = tween(durationMillis = 160)),
        exit = fadeOut(animationSpec = tween(durationMillis = 160))
    ) {
        Surface(
            onClick = onClick,
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primaryContainer,
            shadowElevation = 6.dp,
            modifier = Modifier.size(44.dp)
        ) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Filled.KeyboardArrowUp,
                    contentDescription = "回到顶部",
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(24.dp)
                )
            }
        }
    }
}

/** 回顶滚动的最短时长（毫秒）：短行程也要有可感知的连续滚动 */
private const val BACK_TO_TOP_MIN_DURATION_MS = 300.0

/** 回顶滚动的最长时长（毫秒）：深列表不至于拖沓，配合单帧位移上限仍能保证帧数 */
private const val BACK_TO_TOP_MAX_DURATION_MS = 800.0

/** 距离折算时长的参考行程（px）：达到该行程即取最长时长，再远也不再继续加时 */
private const val BACK_TO_TOP_FULL_DURATION_DISTANCE_PX = 4000f

/** 单帧位移下限（px）：短行程时不至于碎成一像素一帧 */
private const val MIN_FRAME_STEP_PX = 80

/** 单帧位移上限基准：不超过可视高度的十分之一，保证深列表也能跑出足够多帧 */
private const val FRAME_STEP_VIEWPORT_DIVISOR = 10

/** 帧数保护上限：异常情况（尺寸估算严重偏差）下也不至于无限滚动 */
private const val MAX_FRAME_COUNT = 1200

/** 拿不到可见项时用的兜底单行高度（px），只用来把序号折算成像素距离 */
private const val FALLBACK_ROW_HEIGHT_PX = 240

/** 三次 ease-out 缓动：起手快、收尾缓，末段不会出现「刹停」式的停顿 */
private fun easeOutCubic(t: Float): Float {
    val inv = 1f - t
    return 1f - inv * inv * inv
}

/** 取可见项平均高度（px）；可见项为空或数据异常时退回兜底值 */
private fun List<Int>.averageRowHeightPx(): Int {
    if (isEmpty()) return FALLBACK_ROW_HEIGHT_PX
    val avg = sumOf { it } / size
    return if (avg > 0) avg else FALLBACK_ROW_HEIGHT_PX
}

/** 总时长按距离自适应：300ms（近）~ 800ms（远） */
private fun durationForDistanceMs(totalPx: Int): Double {
    val ratio = (totalPx.toFloat() / BACK_TO_TOP_FULL_DURATION_DISTANCE_PX).coerceIn(0f, 1f)
    return BACK_TO_TOP_MIN_DURATION_MS + (BACK_TO_TOP_MAX_DURATION_MS - BACK_TO_TOP_MIN_DURATION_MS) * ratio
}

/**
 * 分帧连续滚动回顶的核心实现。
 *
 * 计时完全基于 withFrameNanos 回调返回的帧时间戳做差（同一时基），
 * 不再混入系统时钟，避免首帧 elapsed 就超过总时长、进度一帧跳满的「瞬移」。
 * 每帧按三次 ease-out 曲线取累计位移，再受单帧位移上限约束，
 * 深列表会被切成足够多帧连续滚动，而不是一两次大跨步。
 *
 * @param startIndex 起始首个可见项序号
 * @param startOffset 起始首项滚动偏移（px）
 * @param averageRowHeightPx 平均行高（px），用于把序号折算成像素距离
 * @param viewportHeightPx 可视区高度（px），用于换算单帧位移上限
 * @param scrollByPx 向上滚 delta 像素，返回真正被消费掉的像素数
 */
private suspend fun runFrameScrollToTop(
    startIndex: Int,
    startOffset: Int,
    averageRowHeightPx: Int,
    viewportHeightPx: Int,
    scrollByPx: suspend (Int) -> Float
) {
    if (startIndex <= 0 && startOffset <= 0) return
    val totalPx = (startIndex.toLong() * averageRowHeightPx.coerceAtLeast(1) + startOffset)
        .coerceIn(0L, Int.MAX_VALUE.toLong())
        .toInt()
    if (totalPx <= 0) return

    val durationMs = durationForDistanceMs(totalPx)
    val maxStepPx = maxOf(MIN_FRAME_STEP_PX, viewportHeightPx / FRAME_STEP_VIEWPORT_DIVISOR).toFloat()

    val startFrameNanos = withFrameNanos { it }
    var consumedPx = 0f
    var frameCount = 0
    while (frameCount < MAX_FRAME_COUNT && consumedPx < totalPx) {
        val frameNanos = withFrameNanos { it }
        frameCount++
        // 只做帧时间戳之间的减法：两者同一时基，进度必然从 0 连续爬升
        val elapsedMs = (frameNanos - startFrameNanos) / 1_000_000.0
        val progress = (elapsedMs / durationMs).coerceIn(0.0, 1.0).toFloat()
        val targetPx = totalPx * easeOutCubic(progress)
        // 本帧推进 = 曲线增量，但不超过单帧上限（深列表因此被摊成多帧）
        val stepPx = minOf(targetPx - consumedPx, maxStepPx)
        if (stepPx <= 0.5f) continue
        val real = scrollByPx(stepPx.toInt())
        consumedPx += real
        // 列表已到顶（消费为 0）：立即结束，不再空转剩余时长
        if (real <= 0f) break
    }
}

/**
 * 平滑回到顶部（网格列表）。
 *
 * 分帧连续滚动，结束后仅在估算误差导致真的没归位时才 scrollToItem(0) 校正，
 * 避免已经到顶还二次跳动。
 */
suspend fun LazyGridState.smoothScrollToTop() {
    val startIndex = firstVisibleItemIndex
    val startOffset = firstVisibleItemScrollOffset
    val averageHeight = layoutInfo.visibleItemsInfo.map { it.size.height }.averageRowHeightPx()
    val viewportHeight = (layoutInfo.viewportEndOffset - layoutInfo.viewportStartOffset).coerceAtLeast(1)
    val scroller: suspend (Int) -> Float = { delta ->
        var consumedPx = 0f
        scroll { consumedPx = scrollBy(delta.toFloat()) }
        consumedPx
    }
    runFrameScrollToTop(startIndex, startOffset, averageHeight, viewportHeight, scroller)
    // 累计误差可能停在半格位置，仅在确实未归位时精确校正
    if (firstVisibleItemIndex > 0 || firstVisibleItemScrollOffset > 0) scrollToItem(0)
}

/** 平滑回到顶部（普通纵向列表），策略同 [LazyGridState.smoothScrollToTop] */
suspend fun LazyListState.smoothScrollToTop() {
    val startIndex = firstVisibleItemIndex
    val startOffset = firstVisibleItemScrollOffset
    // LazyListItemInfo.size 本身就是像素高度（非 IntSize），直接取用
    val visibleHeights: List<Int> = layoutInfo.visibleItemsInfo.map { item -> item.size }
    val averageHeight = visibleHeights.averageRowHeightPx()
    val viewportHeight = (layoutInfo.viewportEndOffset - layoutInfo.viewportStartOffset).coerceAtLeast(1)
    val scroller: suspend (Int) -> Float = { delta ->
        var consumedPx = 0f
        scroll { consumedPx = scrollBy(delta.toFloat()) }
        consumedPx
    }
    runFrameScrollToTop(startIndex, startOffset, averageHeight, viewportHeight, scroller)
    if (firstVisibleItemIndex > 0 || firstVisibleItemScrollOffset > 0) scrollToItem(0)
}
