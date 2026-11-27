package com.gcomic.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gcomic.app.data.Comic
import com.gcomic.app.data.EpubSource
import com.gcomic.app.data.History
import com.gcomic.app.data.ReadingProgress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * epub 电子书阅读器：按章渲染纯文本（每章一页），
 * 提供上一章 / 下一章、目录跳章，并写入阅读进度与历史记录（与图片漫画共用同一套进度 / 历史）。
 */
@Composable
fun EpubReaderScreen(
    comic: Comic,
    chapterIndex: Int,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val chapters = comic.chapters
    var index by remember(comic.id) {
        mutableStateOf(chapterIndex.coerceIn(0, chapters.lastIndex))
    }
    var showCatalog by remember { mutableStateOf(false) }
    val chapter = chapters.getOrNull(index)

    // 阅读历史 + 进度（每章一页，页码固定为 0）
    LaunchedEffect(comic.id, index) {
        History.recordLocal(context, comic, index)
        ReadingProgress.saveLocal(context, comic, index, 0)
    }

    val body by produceState(initialValue = "", comic.id, index) {
        value = withContext(Dispatchers.IO) {
            EpubSource.readChapterText(chapter?.pages?.firstOrNull().orEmpty())
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF101010))
    ) {
        // 顶栏：返回 + 章节名 + 目录
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "返回",
                    tint = Color(0xFFE6E6E6)
                )
            }
            Text(
                text = comic.title,
                color = Color(0xFFE6E6E6),
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = { showCatalog = true }) {
                Icon(
                    Icons.AutoMirrored.Filled.List,
                    contentDescription = "目录",
                    tint = Color(0xFFE6E6E6)
                )
            }
        }

        Text(
            text = chapter?.title.orEmpty(),
            color = Color(0xFF0E9A4C),
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
        )

        // 正文
        if (body.isBlank()) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text("正在加载章节…", color = Color(0xFF9E9E9E), fontSize = 14.sp)
            }
        } else {
            val paragraphs = remember(body) {
                body.split(Regex("\\n+")).map { it.trim() }.filter { it.isNotEmpty() }
            }
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                itemsIndexed(paragraphs) { _, paragraph ->
                    Text(
                        text = paragraph,
                        color = Color(0xFFDCDCDC),
                        fontSize = 17.sp,
                        lineHeight = 28.sp
                    )
                }
                item { Spacer(Modifier.height(24.dp)) }
            }
        }

        // 底栏：上一章 / 章节进度 / 下一章
        Surface(color = Color(0xFF1B1B1B)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    onClick = { if (index > 0) index -= 1 },
                    enabled = index > 0
                ) {
                    Text("上一章", color = if (index > 0) Color(0xFFE6E6E6) else Color(0xFF616161))
                }
                Text(
                    text = "第 ${index + 1} / ${chapters.size} 章",
                    color = Color(0xFF9E9E9E),
                    fontSize = 13.sp,
                    modifier = Modifier.weight(1f),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
                TextButton(
                    onClick = { if (index < chapters.lastIndex) index += 1 },
                    enabled = index < chapters.lastIndex
                ) {
                    Text(
                        "下一章",
                        color = if (index < chapters.lastIndex) Color(0xFFE6E6E6) else Color(0xFF616161)
                    )
                }
            }
        }
    }

    if (showCatalog) {
        AlertDialog(
            onDismissRequest = { showCatalog = false },
            title = { Text("目录（共 ${chapters.size} 章）") },
            text = {
                LazyColumn(modifier = Modifier.fillMaxWidth()) {
                    itemsIndexed(chapters) { i, item ->
                        Text(
                            text = item.title,
                            fontSize = 14.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            color = if (i == index) {
                                androidx.compose.material3.MaterialTheme.colorScheme.primary
                            } else {
                                androidx.compose.material3.MaterialTheme.colorScheme.onSurface
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    index = i
                                    showCatalog = false
                                }
                                .padding(vertical = 10.dp)
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showCatalog = false }) { Text("关闭") }
            }
        )
    }
}
