package com.gcomic.app.ui.screens

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gcomic.app.data.ReaderLayout
import com.gcomic.app.data.ReaderLayoutElement
import com.gcomic.app.data.ReaderLayoutNode
import com.gcomic.app.data.ReaderSettingsStore
import com.gcomic.app.data.TapTurnSide
import com.gcomic.app.ui.components.Rdw
import com.gcomic.app.ui.components.SetPageTitle
import com.gcomic.app.ui.components.SetPageTopBar
import kotlin.math.roundToInt
import java.util.Locale

/**
 * 阅读页自定义布局编辑器。
 *
 * - 画布 = 纯黑模拟页面，比例与当前设备屏幕一致
 * - 元素可任意拖动、通过右下角手柄缩放、删除，被删掉的元素可在底部「未放置元素」里重新添加
 * - 保存后立即生效于阅读页（菜单区 / 上一页 / 下一页点击区域，电量 / 标题 / 进度 / 时间 / 设置图标）
 */
@Composable
fun CustomLayoutEditorScreen(onBack: () -> Unit = {}) {
    val context = LocalContext.current
    val density = LocalDensity.current
    // 画布比例必须与阅读页覆盖层所在的全屏容器一致（像素比），否则「所见」与「所得」会有偏差
    val screenRatio = remember {
        val wm = context.getSystemService(android.content.Context.WINDOW_SERVICE) as android.view.WindowManager
        val w: Int
        val h: Int
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            val b = wm.currentWindowMetrics.bounds
            w = b.width()
            h = b.height()
        } else {
            val dm = android.util.DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(dm)
            w = dm.widthPixels
            h = dm.heightPixels
        }
        w.toFloat().coerceAtLeast(1f) / h.toFloat().coerceAtLeast(1f)
    }

    var nodes by remember { mutableStateOf(ReaderSettingsStore.layoutNodes) }
    var removed by remember { mutableStateOf(ReaderSettingsStore.layoutRemoved) }
    var selectedId by remember { mutableStateOf<String?>(null) }
    var canvas by remember { mutableStateOf(IntSize.Zero) }

    fun updateNode(id: String, transform: (ReaderLayoutNode) -> ReaderLayoutNode) {
        nodes = nodes.map { if (it.id == id) ReaderLayout.normalize(transform(it)) else it }
    }

    val selectedNode = nodes.firstOrNull { it.id == selectedId }
    // 设置里的「点击翻页」方向改变后，编辑器里的上一页 / 下一页区域要同步显示实际动作
    val tapLeftNext = ReaderSettingsStore.tapTurnSide == TapTurnSide.LEFT_NEXT
    fun areaLabel(element: ReaderLayoutElement): String = when (element) {
        ReaderLayoutElement.PREV -> if (tapLeftNext) "下一页区" else "上一页区"
        ReaderLayoutElement.NEXT -> if (tapLeftNext) "上一页区" else "下一页区"
        else -> element.label
    }
    // 已停用的元素（右上角设置键）不再出现在「未放置元素」里，也无法重新添加
    val missing = ReaderLayoutElement.entries.filter { e ->
        e != ReaderLayoutElement.SETTINGS && nodes.none { it.id == e.id }
    }

    // 画布级手势状态：在画布坐标系里算位移，避免元素自身移动导致拖动失真
    val handlePx = with(density) { 26.dp.toPx() }
    // 布局基准尺寸：首次量到画布尺寸后锁定，后续底部区域高度变化不再影响坐标换算
    var base by remember { mutableStateOf(IntSize.Zero) }

    fun hitAt(off: Offset, size: IntSize): Pair<ReaderLayoutNode, Int>? {
        if (size.width <= 0 || size.height <= 0) return null
        // 缩放手柄优先（右下角内侧），手柄区不超过节点自身 40%，避免小节点整块变成手柄
        for (n in nodes.asReversed()) {
            val r = (n.x + n.w) * size.width
            val b = (n.y + n.h) * size.height
            val hs = minOf(handlePx, minOf(n.w * size.width, n.h * size.height) * 0.4f)
            if (off.x >= r - hs && off.x <= r && off.y >= b - hs && off.y <= b) return n to 2
        }
        for (n in nodes.asReversed()) {
            val l = n.x * size.width
            val t = n.y * size.height
            val r = (n.x + n.w) * size.width
            val b = (n.y + n.h) * size.height
            if (off.x >= l && off.x <= r && off.y >= t && off.y <= b) return n to 1
        }
        return null
    }

    Scaffold(
        topBar = {
            SetPageTopBar(onBack = onBack) {
                Text(
                    text = "恢复默认",
                    fontSize = 14.sp,
                    color = Rdw.Gray,
                    modifier = Modifier
                        .clickable {
                            nodes = ReaderLayout.defaults()
                            removed = emptySet()
                            selectedId = null
                        }
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                )
                Text(
                    text = "保存",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = Rdw.Green,
                    modifier = Modifier
                        .clickable {
                            ReaderSettingsStore.saveLayoutNodes(context, nodes, removed = removed, enable = true)
                            Toast.makeText(context, "布局已保存并在阅读页生效", Toast.LENGTH_SHORT).show()
                            onBack()
                        }
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                )
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            Column(Modifier.padding(horizontal = 16.dp)) {
                SetPageTitle("自定义布局")
                Text(
                    text = "拖动调整位置，拖动右下角方块缩放；点击选中后可在下方用数字精确调整 X 轴 / Y 轴 / 宽度 / 高度。上一页 / 下一页区域会跟随设置里的「点击翻页」方向。",
                    fontSize = 12.sp,
                    color = Rdw.Gray,
                    lineHeight = 18.sp
                )
                Spacer(Modifier.height(10.dp))
            }

            // ---- 模拟页面画布 ----
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .aspectRatio(screenRatio)
                        .background(Color.Black)
                        .border(1.dp, Rdw.LGray.copy(alpha = 0.6f))
                        .onGloballyPositioned {
                            canvas = it.size
                            if (base == IntSize.Zero) base = it.size
                        }
                        // 点击选中 + 拖动移动/缩放合并在同一手势循环，避免两个检测器争抢按下事件
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                val hit = hitAt(down.position, base)
                                val nodeId = hit?.first?.id
                                val mode = hit?.second ?: 0
                                val startPos = down.position
                                val startNode = hit?.first
                                var dragging = false
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    if (change.changedToUpIgnoreConsumed()) break
                                    val dxPx = change.position.x - startPos.x
                                    val dyPx = change.position.y - startPos.y
                                    if (!dragging &&
                                        (dxPx * dxPx + dyPx * dyPx) > viewConfiguration.touchSlop * viewConfiguration.touchSlop
                                    ) {
                                        dragging = true
                                        if (nodeId != null) selectedId = nodeId
                                    }
                                    if (dragging && nodeId != null && startNode != null &&
                                        mode != 0 && base.width > 0 && base.height > 0
                                    ) {
                                        change.consume()
                                        val dx = dxPx / base.width
                                        val dy = dyPx / base.height
                                        updateNode(nodeId) { n ->
                                            if (mode == 1) {
                                                n.copy(x = startNode.x + dx, y = startNode.y + dy)
                                            } else {
                                                n.copy(w = startNode.w + dx, h = startNode.h + dy)
                                            }
                                        }
                                    }
                                }
                                if (!dragging) selectedId = nodeId
                            }
                        }
                ) {
                    if (base.width > 0 && base.height > 0) {
                        nodes.forEach { node ->
                            val element = node.element ?: return@forEach
                            val isSelected = node.id == selectedId
                            val boxW = with(density) { (base.width * node.w).toDp() }
                            val boxH = with(density) { (base.height * node.h).toDp() }
                            Box(
                                modifier = Modifier
                                    .offset {
                                        IntOffset(
                                            (base.width * node.x).roundToInt(),
                                            (base.height * node.y).roundToInt()
                                        )
                                    }
                                    .size(boxW, boxH)
                                    .background(
                                        if (element.isArea) {
                                            Color.White.copy(alpha = 0.06f)
                                        } else {
                                            Rdw.Green.copy(alpha = 0.22f)
                                        }
                                    )
                                    .border(
                                        width = if (isSelected) 2.dp else 1.dp,
                                        color = if (isSelected) Rdw.Green else Color.White.copy(alpha = 0.45f)
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = areaLabel(element),
                                    fontSize = 8.sp,
                                    color = Color.White.copy(alpha = 0.85f),
                                    maxLines = 1
                                )
                                // 右下角缩放手柄
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .size(16.dp)
                                        .background(Rdw.Green)
                                )
                            }
                        }
                    }
                }
            }

            // ---- 底部操作区 ----
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(206.dp) // 固定高度：选中与否不得改变画布尺寸
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = selectedNode?.element?.let { areaLabel(it) } ?: "未选中元素",
                        fontSize = 13.sp,
                        color = if (selectedNode == null) Rdw.Gray else Rdw.Ink,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f)
                    )
                    if (selectedNode != null) {
                        Text(
                            text = "删除",
                            fontSize = 13.sp,
                            color = Color(0xFFE05B4B),
                            modifier = Modifier
                                .clickable {
                                    nodes = nodes.filter { it.id != selectedNode.id }
                                    removed = removed + selectedNode.id
                                    selectedId = null
                                }
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                // 选中元素后可直接输入数字调整：X 轴 / Y 轴 / 宽度 / 高度（单位为百分比）
                val sel = selectedNode
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumberField(
                        label = "X轴 %",
                        value = (sel?.x ?: 0f) * 100f,
                        enabled = sel != null,
                        range = 0f..100f
                    ) { v -> sel?.let { s -> updateNode(s.id) { it.copy(x = v / 100f) } } }
                    NumberField(
                        label = "Y轴 %",
                        value = (sel?.y ?: 0f) * 100f,
                        enabled = sel != null,
                        range = 0f..100f
                    ) { v -> sel?.let { s -> updateNode(s.id) { it.copy(y = v / 100f) } } }
                    NumberField(
                        label = "宽度 %",
                        value = (sel?.w ?: 0f) * 100f,
                        enabled = sel != null,
                        range = 5f..100f
                    ) { v -> sel?.let { s -> updateNode(s.id) { it.copy(w = v / 100f) } } }
                    NumberField(
                        label = "高度 %",
                        value = (sel?.h ?: 0f) * 100f,
                        enabled = sel != null,
                        range = 2f..100f
                    ) { v -> sel?.let { s -> updateNode(s.id) { it.copy(h = v / 100f) } } }
                }
                Spacer(Modifier.height(8.dp))
                if (missing.isEmpty()) {
                    Text(
                        text = "全部元素均已在页面中",
                        fontSize = 12.sp,
                        color = Rdw.Gray
                    )
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(text = "未放置：", fontSize = 12.sp, color = Rdw.Gray)
                        missing.forEach { element ->
                            Box(
                                modifier = Modifier
                                    .padding(end = 8.dp)
                                    .background(Rdw.Green.copy(alpha = 0.12f), RoundedCornerShape(8.dp))
                                    .clickable {
                                        val fresh = ReaderLayout.defaults().first { it.id == element.id }
                                        nodes = nodes + fresh
                                        removed = removed - element.id
                                        selectedId = element.id
                                    }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = "+ ${areaLabel(element)}",
                                    fontSize = 12.sp,
                                    color = Rdw.Green
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 数值输入框：显示百分比数值（0-100），输入即生效，失焦后回填规范化数值。
 */
@Composable
private fun RowScope.NumberField(
    label: String,
    value: Float,
    enabled: Boolean,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    fun fmt(v: Float): String = String.format(Locale.US, "%.1f", v)
    var text by remember(label) { mutableStateOf(fmt(value)) }
    var focused by remember(label) { mutableStateOf(false) }
    LaunchedEffect(value, focused) {
        if (!focused) text = fmt(value)
    }
    Column(modifier = Modifier.weight(1f)) {
        Text(text = label, fontSize = 10.sp, color = Rdw.Gray, maxLines = 1)
        Spacer(Modifier.height(3.dp))
        BasicTextField(
            value = text,
            onValueChange = { raw ->
                val cleaned = raw.filter { it.isDigit() || it == '.' }.take(6)
                text = cleaned
                cleaned.toFloatOrNull()?.let { v -> onValueChange(v.coerceIn(range.start, range.endInclusive)) }
            },
            enabled = enabled,
            singleLine = true,
            textStyle = TextStyle(
                fontSize = 12.sp,
                color = if (enabled) Rdw.Ink else Rdw.Gray,
                fontWeight = FontWeight.Medium
            ),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            cursorBrush = androidx.compose.ui.graphics.SolidColor(Rdw.Green),
            modifier = Modifier
                .fillMaxWidth()
                .height(32.dp)
                .background(
                    if (enabled) Color.White else Rdw.LGray.copy(alpha = 0.35f),
                    RoundedCornerShape(6.dp)
                )
                .border(
                    1.dp,
                    if (focused && enabled) Rdw.Green else Rdw.LGray,
                    RoundedCornerShape(6.dp)
                )
                .padding(horizontal = 8.dp)
                .onFocusChanged { focused = it.isFocused },
            decorationBox = { inner ->
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
                    if (text.isEmpty()) {
                        Text(text = "--", fontSize = 12.sp, color = Rdw.Gray)
                    }
                    inner()
                }
            }
        )
    }
}
