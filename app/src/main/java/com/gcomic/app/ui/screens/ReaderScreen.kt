package com.gcomic.app.ui.screens

import android.content.Context
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.clickable
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gcomic.app.data.History
import com.gcomic.app.data.ImageLoader
import com.gcomic.app.data.LocalSource
import com.gcomic.app.data.ReadingProgress
import com.gcomic.app.ui.components.ZoomablePage

/**
 * 本地漫画阅读器：章节切换、进度记录由本页负责，翻页/控制栏内核在 [ReaderStage]。
 */
@Composable
fun ReaderScreen(
    comicId: String,
    chapterIndex: Int,
    initialPage: Int = 0,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val comic = remember(comicId) { LocalSource.getComic(context, comicId) }

    if (comic == null || comic.chapters.isEmpty()) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("找不到这本漫画", color = Color.White)
                Spacer(Modifier.height(10.dp))
                Text(
                    "点击返回",
                    color = Color(0xFF0E9A4C),
                    fontSize = 13.sp,
                    modifier = Modifier.clickable { onBack() }
                )
            }
        }
        return
    }

    // epub 导入的电子书正文为纯文本，交给文本阅读器渲染（图片漫画链路不变）
    if (comic.isText) {
        EpubReaderScreen(comic = comic, chapterIndex = chapterIndex, onBack = onBack)
        return
    }

    val chapters = comic.chapters
    var index by remember(comicId) {
        mutableStateOf(chapterIndex.coerceIn(0, chapters.lastIndex))
    }
    var pendingPage by remember(comicId) { mutableStateOf(if (initialPage < 0) -1 else initialPage) }
    val chapter = chapters.getOrNull(index)

    // 阅读历史（同一本漫画只保留最近阅读的一章）
    LaunchedEffect(comicId, index) {
        History.recordLocal(context, comic, index)
    }

    ReaderImmersiveBars {
        key(index) {
            ReaderStage(
                pages = chapter?.pages ?: emptyList(),
                initialPage = pendingPage,
                chapterTitle = chapter?.title.orEmpty(),
                prevChapterTitle = chapters.getOrNull(index - 1)?.title,
                nextChapterTitle = chapters.getOrNull(index + 1)?.title,
                hasPrevChapter = index > 0,
                hasNextChapter = index < chapters.lastIndex,
                onPrevChapter = {
                    if (index > 0) {
                        index -= 1
                        pendingPage = -1
                    }
                },
                onNextChapter = {
                    if (index < chapters.lastIndex) {
                        index += 1
                        pendingPage = 0
                    }
                },
                onPageChanged = { page ->
                    ReadingProgress.saveLocal(context, comic, index, page)
                },
                onBack = onBack,
                chapters = chapters.map { it.title },
                currentChapterIndex = index,
                onSelectChapter = { target ->
                    if (target != index && target in chapters.indices) {
                        index = target
                        pendingPage = 0
                    }
                },
                pageContent = { page, contentColor, fillWidth, onPageSize ->
                    LocalReaderPage(
                        context = context,
                        path = chapter?.pages?.getOrNull(page).orEmpty(),
                        index = page,
                        contentColor = contentColor,
                        fillWidth = fillWidth,
                        onSize = onPageSize
                    )
                }
            )
        }
    }
}

@Composable
private fun LocalReaderPage(
    context: Context,
    path: String,
    index: Int,
    contentColor: Color,
    fillWidth: Boolean,
    /** 解码完成后回传宽高（页下标、宽、高），供阅读页判定横图并让该页独占一屏 */
    onSize: (Int, Int, Int) -> Unit
) {
    val bitmap by produceState<ImageBitmap?>(initialValue = null, path) {
        value = ImageLoader.loadAsync(context, path)?.asImageBitmap()
    }
    val page = bitmap
    LaunchedEffect(index, page) {
        if (page != null) onSize(index, page.width, page.height)
    }
    // 连续滚动：按屏宽等比铺满一页（不裁切、不留黑边）；翻页模式：整屏等比适配
    val boxModifier = if (fillWidth) {
        Modifier
            .fillMaxWidth()
            .aspectRatio(
                if (page != null && page.height > 0) {
                    page.width.toFloat() / page.height.toFloat()
                } else {
                    0.7f
                }
            )
    } else {
        Modifier.fillMaxSize()
    }
    // 双指捏合可放大页面（1x~4x），放大后单指拖动平移；未放大时手势仍交给翻页 / 滚动
    ZoomablePage(modifier = boxModifier) {
        if (page != null) {
            Image(
                bitmap = page,
                contentDescription = "第 ${index + 1} 页",
                modifier = Modifier.fillMaxSize(),
                contentScale = if (fillWidth) ContentScale.FillWidth else ContentScale.Fit
            )
        } else {
            // 加载占位需要居中显示
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("加载中…", color = contentColor.copy(alpha = 0.6f))
            }
        }
    }
}
