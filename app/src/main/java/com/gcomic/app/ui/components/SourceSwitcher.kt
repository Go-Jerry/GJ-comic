package com.gcomic.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 图源下拉菜单一屏（每页）展示的图源条数 */
const val SOURCE_DROPDOWN_PAGE_SIZE = 7

/** 下拉菜单单行高度 */
private val SourceRowHeight = 40.dp

/** 下拉菜单滚动条厚度与轨道区留白（滚动条不压在文字上，靠右侧留白独立成条） */
private val ScrollbarWidth = 3.dp
private val ScrollbarTrackPadding = 4.dp

/**
 * 图源切换下拉控件（推荐页 / 分类页 / 搜索页共用，交互完全一致）。
 *
 * - 收起态：胶囊按钮显示当前图源名 + 下拉箭头，点击展开；
 * - 展开态：可视区域固定展示 [SOURCE_DROPDOWN_PAGE_SIZE] 个图源，超出部分上下滚动查看；
 * - 图源数量超出可视区域时，菜单右侧显示一条纵向滚动条，滑块位置随滚动进度同步移动；
 * - 当前图源以主题色加粗 + 右侧对勾标记。
 */
@Composable
fun SourceSwitcher(
    options: List<Pair<String, String>>,
    currentId: String,
    onPick: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    val currentName = options.firstOrNull { it.first == currentId }?.second
        ?: options.firstOrNull()?.second.orEmpty()

    Box(modifier = modifier) {
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.10f),
            modifier = Modifier.clickable { expanded = true }
        ) {
            Row(
                modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = currentName,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Icon(
                    imageVector = Icons.Filled.KeyboardArrowDown,
                    contentDescription = "切换图源",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            val visibleRows = options.size.coerceAtMost(SOURCE_DROPDOWN_PAGE_SIZE)
            val needScrollbar = options.size > visibleRows
            val scrollState = rememberScrollState()
            val menuHeight = SourceRowHeight * visibleRows

            Box(modifier = Modifier.widthIn(min = 152.dp).height(menuHeight)) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(scrollState)
                        // 有滚动条时右端让出留白，保证条体不压住文字与对勾
                        .padding(end = if (needScrollbar) ScrollbarWidth + 5.dp else 0.dp)
                ) {
                    options.forEachIndexed { index, _ ->
                        val (id, name) = options[index]
                        val selected = id == currentId
                        if (index > 0) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(SourceRowHeight)
                                .clickable {
                                    expanded = false
                                    if (!selected) onPick(id)
                                }
                                .padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = name,
                                fontSize = 13.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (selected) {
                                Spacer(Modifier.width(6.dp))
                                Icon(
                                    imageVector = Icons.Filled.Check,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                        }
                    }
                }

                if (needScrollbar) {
                    // 轨道可用高度、滑块高度（按可视条数占全部条数的比例）与可滑动余量
                    val trackHeight = menuHeight - ScrollbarTrackPadding * 2
                    val ratio = visibleRows.toFloat() / options.size.toFloat()
                    val thumbHeight = (trackHeight * ratio).coerceAtLeast(20.dp).coerceAtMost(trackHeight)
                    val maxOffset = trackHeight - thumbHeight
                    val progress = if (scrollState.maxValue > 0) {
                        scrollState.value.toFloat() / scrollState.maxValue.toFloat()
                    } else {
                        0f
                    }
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .padding(end = 2.dp, top = ScrollbarTrackPadding, bottom = ScrollbarTrackPadding)
                            .width(ScrollbarWidth)
                            .fillMaxHeight()
                    ) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .width(ScrollbarWidth)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(ScrollbarWidth / 2))
                                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f))
                        )
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .offset(y = maxOffset * progress)
                                .width(ScrollbarWidth)
                                .height(thumbHeight)
                                .clip(RoundedCornerShape(ScrollbarWidth / 2))
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.60f))
                        )
                    }
                }
            }
        }
    }
}
