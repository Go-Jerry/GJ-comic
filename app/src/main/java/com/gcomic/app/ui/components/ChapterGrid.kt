package com.gcomic.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 章节按钮网格一行展示的按钮数 */
const val CHAPTER_GRID_COLUMNS = 4

/** 章节列表折叠时展示的行数 */
const val CHAPTER_COLLAPSED_ROWS = 4

/** 章节列表折叠时展示的格子总数（含末尾的「展开」按钮，恰好四行） */
const val CHAPTER_COLLAPSED_SLOTS = CHAPTER_GRID_COLUMNS * CHAPTER_COLLAPSED_ROWS

/** 网格中的一格：章节按钮，或列表末尾的展开/收起按钮 */
private sealed interface ChapterCell {
    data class Item(val index: Int) : ChapterCell
    object Toggle : ChapterCell
}

/** 章节阅读状态：已读章节名变灰，上次阅读到的章节高亮 */
enum class ChapterReadState { UNREAD, READ, CURRENT }

/**
 * 章节列表：章节名以小按钮样式展示，一行排四个。
 *
 * 折叠时展示四行、共 [CHAPTER_COLLAPSED_SLOTS] 格，最后一格为同尺寸的「展开」按钮；
 * 展开后首格与末格均为同尺寸的「收起」按钮（双收起键），中间展示全部章节；
 * 章节数不超过折叠格数时不显示展开/收起按钮。
 */
@Composable
fun ChapterButtonGrid(
    chapters: List<String>,
    expanded: Boolean,
    onChapterClick: (Int) -> Unit,
    onToggleExpand: () -> Unit,
    modifier: Modifier = Modifier,
    /** 与 [chapters] 一一对应的阅读状态；省略时全部按未读渲染 */
    states: List<ChapterReadState> = emptyList(),
    /** 已下载到本地的章节索引；命中的格子右上角显示绿底对勾 */
    downloaded: Set<Int> = emptySet()
) {
    val toggleVisible = chapters.size > CHAPTER_COLLAPSED_SLOTS - 1
    val cells = buildList {
        // 展开状态下最上面的第一格也是「收起」键
        if (expanded && toggleVisible) add(ChapterCell.Toggle)
        val bodyCount = if (!expanded && toggleVisible) CHAPTER_COLLAPSED_SLOTS - 1 else chapters.size
        for (i in 0 until bodyCount) add(ChapterCell.Item(i))
        // 折叠时末格为「展开」键；展开时末格为第二个「收起」键
        if (toggleVisible) add(ChapterCell.Toggle)
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        cells.chunked(CHAPTER_GRID_COLUMNS).forEach { rowCells ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                rowCells.forEach { cell ->
                    when (cell) {
                        is ChapterCell.Item -> ChapterCellButton(
                            text = chapters.getOrElse(cell.index) { "" },
                            onClick = { onChapterClick(cell.index) },
                            modifier = Modifier.weight(1f),
                            state = states.getOrElse(cell.index) { ChapterReadState.UNREAD },
                            downloaded = cell.index in downloaded
                        )

                        ChapterCell.Toggle -> ChapterCellButton(
                            text = if (expanded) "收起" else "展开",
                            onClick = onToggleExpand,
                            highlighted = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                // 补齐末行空位，保证每个按钮宽度一致
                repeat(CHAPTER_GRID_COLUMNS - rowCells.size) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

/** 章节小按钮：固定尺寸样式，一行四个时宽度由外层 weight 均分；上下内边距压窄使胶囊更矮 */
@Composable
private fun ChapterCellButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
    state: ChapterReadState = ChapterReadState.UNREAD,
    downloaded: Boolean = false
) {
    val current = state == ChapterReadState.CURRENT
    Box(modifier = modifier) {
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = when {
                // 上次阅读到的章节：主题色高亮
                current -> MaterialTheme.colorScheme.primary
                highlighted -> MaterialTheme.colorScheme.primaryContainer
                state == ChapterReadState.READ -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                else -> MaterialTheme.colorScheme.surfaceVariant
            },
            modifier = Modifier.fillMaxWidth().clickable { onClick() }
        ) {
            Box(
                modifier = Modifier.padding(horizontal = 2.dp, vertical = 5.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = text.ifBlank { " " },
                    fontSize = 11.sp,
                    fontWeight = if (current) {
                        FontWeight.Bold
                    } else if (highlighted) {
                        FontWeight.Medium
                    } else {
                        FontWeight.Normal
                    },
                    color = when {
                        current -> MaterialTheme.colorScheme.onPrimary
                        highlighted -> MaterialTheme.colorScheme.onPrimaryContainer
                        // 已读：章节名变灰
                        state == ChapterReadState.READ ->
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
            }
        }
        // 已下载标记：右上角绿底圆形对勾，压在章节按钮的边角上
        if (downloaded) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 1.dp, y = (-1).dp)
                    .size(13.dp)
                    .clip(CircleShape)
                    .background(Rdw.Green),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = "已下载",
                    tint = Color.White,
                    modifier = Modifier.size(9.dp)
                )
            }
        }
    }
}
