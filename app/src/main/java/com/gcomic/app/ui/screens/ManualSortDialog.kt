@file:OptIn(ExperimentalFoundationApi::class)

package com.gcomic.app.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.gcomic.app.ui.components.InfoDot
import kotlin.math.roundToInt

/** 手动排序中的一条目；section 用于区分「本地漫画 / 在线收藏」两个分区 */
data class SortEntry(
    val key: String,
    val title: String,
    val section: Int
)

private val SORT_ROW_HEIGHT = 52.dp

/**
 * 书架手动排序对话框：长按条目拖动即可调整顺序，同分区内可自由上下移动，
 * 确认后由调用方负责持久化。
 */
@Composable
fun ManualSortDialog(
    entries: List<SortEntry>,
    note: String? = null,
    onDismiss: () -> Unit,
    onSave: (List<SortEntry>) -> Unit
) {
    val list = remember { mutableStateListOf<SortEntry>().also { it.addAll(entries) } }
    var draggingKey by remember { mutableStateOf<String?>(null) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    val rowHeightPx = with(LocalDensity.current) { SORT_ROW_HEIGHT.toPx() }

    fun moveBy(key: String, steps: Int) {
        val from = list.indexOfFirst { it.key == key }
        if (from < 0) return
        val section = list[from].section
        val start = list.indexOfFirst { it.section == section }
        val end = list.indexOfLast { it.section == section }
        if (start < 0 || end < start) return
        val to = (from + steps).coerceIn(start, end)
        if (to == from) return
        val moved = list.removeAt(from)
        list.add(to, moved)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("手动排序")
                Spacer(Modifier.width(6.dp))
                InfoDot("长按条目并上下拖动即可调整位置，顺序会自动保存。")
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 400.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                note?.let {
                    Text(
                        text = it,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
                Spacer(Modifier.height(10.dp))

                list.forEachIndexed { index, entry ->
                    key(entry.key) {
                        val dragging = draggingKey == entry.key
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(SORT_ROW_HEIGHT)
                                .zIndex(if (dragging) 1f else 0f)
                                .offset { IntOffset(0, if (dragging) dragOffset.roundToInt() else 0) }
                                .background(
                                    color = if (dragging) {
                                        MaterialTheme.colorScheme.surfaceVariant
                                    } else {
                                        MaterialTheme.colorScheme.surface
                                    },
                                    shape = RoundedCornerShape(8.dp)
                                )
                                .clip(RoundedCornerShape(8.dp))
                                .pointerInput(entry.key) {
                                    detectDragGesturesAfterLongPress(
                                        onDragStart = {
                                            draggingKey = entry.key
                                            dragOffset = 0f
                                        },
                                        onDragEnd = {
                                            draggingKey = null
                                            dragOffset = 0f
                                        },
                                        onDragCancel = {
                                            draggingKey = null
                                            dragOffset = 0f
                                        },
                                        onDrag = { change, dragAmount ->
                                            change.consume()
                                            dragOffset += dragAmount.y
                                            val steps = (dragOffset / rowHeightPx).roundToInt()
                                            if (steps != 0) {
                                                moveBy(entry.key, steps)
                                                dragOffset -= steps * rowHeightPx
                                            }
                                        }
                                    )
                                },
                            contentAlignment = Alignment.CenterStart
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${index + 1}",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.width(28.dp)
                                )
                                Text(
                                    text = entry.title.ifBlank { "未命名" },
                                    fontSize = 14.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Icon(
                                    imageVector = Icons.Filled.DragHandle,
                                    contentDescription = "拖动",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }

                if (list.isEmpty()) {
                    Text(
                        text = "暂无可排序的条目",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 12.dp)
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(list.toList()) }) { Text("保存") }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.Start) {
                TextButton(onClick = {
                    list.clear()
                    list.addAll(entries)
                    draggingKey = null
                    dragOffset = 0f
                }) {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("重置")
                }
                TextButton(onClick = onDismiss) { Text("取消") }
            }
        }
    )
}

