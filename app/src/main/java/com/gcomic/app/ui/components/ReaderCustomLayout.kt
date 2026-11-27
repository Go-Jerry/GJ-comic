package com.gcomic.app.ui.components

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryFull
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.gcomic.app.data.ReaderLayoutElement
import com.gcomic.app.data.ReaderLayoutNode
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private const val OVERLAY_CLOCK_TICK_MS = 30_000L

/**
 * 阅读页「自定义布局」覆盖层：
 * 按节点比例坐标渲染电量 / 本话标题 / 阅读进度 / 时间 / 设置图标。
 * 区域类节点（上一页 / 下一页 / 菜单）只用于手势命中，这里不绘制。
 */
@Composable
fun ReaderLayoutOverlay(
    nodes: List<ReaderLayoutNode>,
    page: Int,
    pageCount: Int,
    pagesPerScreen: Int,
    chapterTitle: String,
    contentColor: Color,
    modifier: Modifier = Modifier,
    showPageNumber: Boolean = true,
    showTime: Boolean = true,
    showBattery: Boolean = true,
    showTitle: Boolean = true,
    onSettingsClick: () -> Unit = {}
) {
    val density = LocalDensity.current
    val battery = rememberOverlayBattery()
    val clock = rememberOverlayClock()

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val widthPx = with(density) { maxWidth.toPx() }
        val heightPx = with(density) { maxHeight.toPx() }

        nodes.forEach { node ->
            val element = node.element ?: return@forEach
            if (element.isArea) return@forEach
            // 与「阅读辅助」中的显示开关保持一致：关闭的项不绘制
            val visible = when (element) {
                ReaderLayoutElement.TIME -> showTime
                ReaderLayoutElement.PROGRESS -> showPageNumber
                ReaderLayoutElement.BATTERY -> showBattery
                ReaderLayoutElement.TITLE -> showTitle
                else -> true
            }
            if (!visible) return@forEach

            val boxWidth = with(density) { (widthPx * node.w).toDp() }
            val boxHeight = with(density) { (heightPx * node.h).toDp() }
            // 字号取节点高度的 60%，限制在 8-18sp，缩放后仍然清晰
            val fontSize = with(density) { (heightPx * node.h * 0.6f).toSp() }
                .value.coerceIn(8f, 18f).sp

            Box(
                modifier = Modifier
                    .offset(
                        x = with(density) { (widthPx * node.x).toDp() },
                        y = with(density) { (heightPx * node.y).toDp() }
                    )
                    .size(boxWidth, boxHeight)
                    .then(
                        if (element == ReaderLayoutElement.SETTINGS) {
                            Modifier.clickable { onSettingsClick() }
                        } else {
                            Modifier
                        }
                    ),
                contentAlignment = Alignment.Center
            ) {
                when (element) {
                    ReaderLayoutElement.TIME -> Text(
                        text = clock,
                        color = contentColor.copy(alpha = 0.85f),
                        fontSize = fontSize,
                        maxLines = 1
                    )

                    ReaderLayoutElement.PROGRESS -> Text(
                        text = overlayPageLabel(page, pageCount, pagesPerScreen),
                        color = contentColor.copy(alpha = 0.85f),
                        fontSize = fontSize,
                        maxLines = 1
                    )

                    ReaderLayoutElement.BATTERY -> Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            Icons.Filled.BatteryFull,
                            contentDescription = "电量",
                            tint = contentColor.copy(alpha = 0.85f),
                            modifier = Modifier.size(fontSize.value.dp * 1.1f)
                        )
                        Spacer(Modifier.width(3.dp))
                        Text(
                            text = if (battery >= 0) "$battery%" else "--",
                            color = contentColor.copy(alpha = 0.85f),
                            fontSize = fontSize,
                            maxLines = 1
                        )
                    }

                    ReaderLayoutElement.TITLE -> Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = chapterTitle.ifBlank { "阅读中" },
                            color = Color.White,
                            fontSize = fontSize,
                            fontWeight = FontWeight.Medium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    ReaderLayoutElement.SETTINGS -> Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.35f), RoundedCornerShape(8.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Filled.Settings,
                            contentDescription = "阅读设置",
                            tint = Color.White,
                            modifier = Modifier.size(fontSize.value.dp * 1.2f)
                        )
                    }

                    else -> Unit
                }
            }
        }
    }
}

/** 页码文案：双页模式显示为「首-末 / 总数」 */
private fun overlayPageLabel(page: Int, pageCount: Int, pagesPerScreen: Int): String {
    if (pagesPerScreen <= 1) return "$page / $pageCount"
    val end = (page + pagesPerScreen - 1).coerceAtMost(pageCount)
    return "$page-$end / $pageCount"
}

/** 当前时间（HH:mm），对齐分钟边界刷新 */
@Composable
private fun rememberOverlayClock(): String {
    var text by remember { mutableStateOf(overlayFormatClock(System.currentTimeMillis())) }
    LaunchedEffect(Unit) {
        while (true) {
            val now = System.currentTimeMillis()
            text = overlayFormatClock(now)
            delay(OVERLAY_CLOCK_TICK_MS - now % OVERLAY_CLOCK_TICK_MS)
        }
    }
    return text
}

private fun overlayFormatClock(millis: Long): String =
    SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(millis))

/** 电量百分比（-1 表示取不到） */
@Composable
private fun rememberOverlayBattery(): Int {
    val context = LocalContext.current
    var level by remember { mutableStateOf(-1) }
    DisposableEffect(Unit) {
        fun update(intent: Intent?) {
            val lvl = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
            if (lvl >= 0 && scale > 0) level = (lvl * 100 / scale).coerceIn(0, 100)
        }

        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, intent: Intent?) = update(intent)
        }
        val sticky = runCatching {
            ContextCompat.registerReceiver(
                context,
                receiver,
                IntentFilter(Intent.ACTION_BATTERY_CHANGED),
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
        }.getOrNull()
        update(sticky)
        onDispose { runCatching { context.unregisterReceiver(receiver) } }
    }
    return level
}

/** 供编辑器预览使用：把比例坐标换算为像素左上角 */
fun ReaderLayoutNode.toPxOffset(widthPx: Float, heightPx: Float) =
    (widthPx * x).roundToInt() to (heightPx * y).roundToInt()
