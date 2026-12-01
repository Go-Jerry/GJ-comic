package com.gcomic.app.ui.screens

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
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
import com.gcomic.app.data.DownloadManager
import com.gcomic.app.data.FavoritePrompt
import com.gcomic.app.data.History
import com.gcomic.app.data.ImageLoader
import com.gcomic.app.data.ReadingProgress
import com.gcomic.app.data.online.ComicSource
import com.gcomic.app.data.online.OnlineChapter
import com.gcomic.app.data.online.OnlineComic
import com.gcomic.app.data.online.OnlineSession
import com.gcomic.app.data.online.Sources
import com.gcomic.app.ui.components.StateHint
import com.gcomic.app.ui.components.ZoomablePage
import com.gcomic.app.ui.components.friendlyMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 在线漫画阅读器。
 * 章节切换、跨章衔接、进度记录由本页负责，翻页/控制栏内核在 [ReaderStage]。
 * 章节列表优先复用详情页缓存（[OnlineSession]），缓存失效时自行重新拉取。
 */
@Composable
fun OnlineReaderScreen(
    sourceId: String,
    pathWord: String,
    chapterUuid: String,
    chapterTitle: String,
    groupName: String,
    initialPage: Int = 0,
    onBack: () -> Unit
) {
    val source = remember(sourceId) { Sources.byId(sourceId) ?: Sources.default }
    val context = LocalContext.current

    var comic by remember(sourceId, pathWord) { mutableStateOf<OnlineComic?>(null) }
    var chapters by remember(sourceId, pathWord) { mutableStateOf<List<OnlineChapter>>(emptyList()) }
    var loading by remember(sourceId, pathWord, groupName) { mutableStateOf(true) }
    var error by remember(sourceId, pathWord, groupName) { mutableStateOf<String?>(null) }
    var retryTick by remember(sourceId, pathWord, groupName) { mutableIntStateOf(0) }

    LaunchedEffect(sourceId, pathWord, groupName, retryTick) {
        val cachedComic = OnlineSession.comic(sourceId, pathWord)
        val cachedChapters = OnlineSession.chapters(sourceId, pathWord, groupName)
        if (cachedComic != null && cachedChapters != null) {
            comic = cachedComic
            chapters = cachedChapters
            error = null
            loading = false
            return@LaunchedEffect
        }
        loading = true
        error = null
        runCatching {
            val detail = source.detail(pathWord)
            val group = detail.groups.firstOrNull { it.name == groupName }
                ?: detail.groups.firstOrNull { it.pathWord == groupName }
                ?: detail.groups.firstOrNull()
                ?: throw IllegalStateException("该漫画暂无可用章节")
            val list = source.chapters(detail.comic, group)
            if (list.isEmpty()) throw IllegalStateException("该漫画暂无可用章节")
            OnlineSession.put(sourceId, pathWord, detail.comic, group.name, list)
            detail.comic to list
        }.onSuccess { (c, list) ->
            comic = c
            chapters = list
        }.onFailure {
            // 联网失败时兜底：用已下载的章节直接离线阅读，无需网络
            val pack = DownloadManager.offlinePack(context, sourceId, pathWord)
            if (pack != null && pack.chapters.isNotEmpty()) {
                comic = pack.comic
                chapters = pack.chapters
                OnlineSession.put(
                    sourceId,
                    pathWord,
                    pack.comic,
                    pack.groupName.ifBlank { groupName }.ifBlank { "默认" },
                    pack.chapters
                )
            } else {
                error = friendlyMessage(it)
            }
        }
        loading = false
    }

    val loadedComic = comic
    when {
        loadedComic != null && chapters.isNotEmpty() -> OnlineReaderContent(
            source = source,
            comic = loadedComic,
            chapters = chapters,
            startUuid = chapterUuid,
            initialPage = initialPage,
            onBack = onBack
        )

        loading -> Box(
            modifier = Modifier.fillMaxSize().background(Color.Black),
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator(color = Color.White)
        }

        error != null -> Box(Modifier.fillMaxSize().background(Color.Black)) {
            StateHint(
                title = "加载失败",
                detail = error,
                actionText = "重试",
                onAction = { retryTick++ }
            )
        }

        else -> Box(Modifier.fillMaxSize().background(Color.Black)) {
            StateHint(
                title = if (chapterTitle.isBlank()) "无法打开该章节" else chapterTitle,
                detail = "章节列表为空，可能已下架或需要登录",
                actionText = "返回",
                onAction = onBack
            )
        }
    }
}

@Composable
private fun OnlineReaderContent(
    source: ComicSource,
    comic: OnlineComic,
    chapters: List<OnlineChapter>,
    startUuid: String,
    initialPage: Int,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var index by remember(startUuid, chapters.size) {
        mutableIntStateOf(chapters.indexOfFirst { it.uuid == startUuid }.takeIf { it >= 0 } ?: 0)
    }
    var pendingPage by remember { mutableIntStateOf(if (initialPage < 0) -1 else initialPage) }
    val chapter = chapters.getOrNull(index)

    // 返回详情页前登记一次标记：详情页回到前台时若这本书还没收藏，会询问是否收藏
    val backToDetail: () -> Unit = {
        FavoritePrompt.mark(comic.key)
        onBack()
    }

    // 已读过的章节图片列表缓存，前后翻章返回时不再重复请求
    val cache = remember { mutableStateMapOf<String, List<String>>() }
    var pages by remember { mutableStateOf<List<String>>(emptyList()) }
    // pages 当前归属的章节 uuid：换章瞬间 pages 仍是上一章的列表，必须等新章节页列表就绪再渲染阅读器，
    // 否则阅读器会按旧章节的页数固化起始槽位，导致「回到上一章」停不在上一章最后一页。
    var pagesOwner by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var locked by remember { mutableStateOf<String?>(null) }
    var retryTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(chapter?.uuid, retryTick) {
        val current = chapter ?: return@LaunchedEffect
        val cached = cache[current.uuid]
        if (cached != null) {
            pages = cached
            pagesOwner = current.uuid
            loading = false
            error = null
            locked = null
            return@LaunchedEffect
        }
        loading = true
        error = null
        locked = null
        pages = emptyList()
        pagesOwner = null
        // 已下载章节优先读本地文件，实现完全离线阅读（下载内容不计入缓存空间）
        val local = DownloadManager.localPages(context, comic.sourceId, comic.pathWord, current.uuid)
        if (local != null) {
            pages = local
            pagesOwner = current.uuid
            cache[current.uuid] = local
            loading = false
            return@LaunchedEffect
        }
        runCatching { source.pages(current) }
            .onSuccess { result ->
                when {
                    result.locked -> locked = result.message.ifBlank { "该章节暂时无法阅读（可能需要登录或已下架）" }
                    result.urls.isEmpty() -> error = "本章节没有可显示的图片"
                    else -> {
                        pages = result.urls
                        pagesOwner = current.uuid
                        cache[current.uuid] = result.urls
                    }
                }
            }
            .onFailure { error = friendlyMessage(it) }
        loading = false
    }

    // 缓存策略：本章图片就绪后，预取「前后各两章」（下一章 → 下下章 → 上一章 → 上上章，由近及远）
    LaunchedEffect(chapter?.uuid, pages.size, index, chapters.size) {
        val current = chapter ?: return@LaunchedEffect
        if (pages.isEmpty()) return@LaunchedEffect
        for (offset in intArrayOf(1, 2, -1, -2)) {
            val target = index + offset
            // 用户已切换章节则停止预取，避免无谓流量
            if (chapter?.uuid != current.uuid) return@LaunchedEffect
            val neighbor = chapters.getOrNull(target) ?: continue
            if (cache.containsKey(neighbor.uuid)) continue
            // 邻居章节已下载：直接挂本地文件，无需联网
            val neighborLocal =
                DownloadManager.localPages(context, comic.sourceId, comic.pathWord, neighbor.uuid)
            if (neighborLocal != null) {
                cache[neighbor.uuid] = neighborLocal
                continue
            }
            val result = runCatching { source.pages(neighbor) }.getOrNull() ?: continue
            if (result.locked || result.urls.isEmpty()) continue
            cache[neighbor.uuid] = result.urls
            for (url in result.urls) {
                if (chapter?.uuid != current.uuid) return@LaunchedEffect
                ImageLoader.prefetch(context, url)
            }
        }
    }

    // 阅读历史（同一本漫画只保留最近阅读的一章）
    LaunchedEffect(chapter?.uuid) {
        val current = chapter ?: return@LaunchedEffect
        History.recordOnline(
            context = context,
            sourceId = comic.sourceId,
            pathWord = comic.pathWord,
            title = comic.title,
            cover = comic.cover,
            chapterUuid = current.uuid,
            chapterTitle = current.name
        )
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        val current = chapter
        when {
            current == null -> StateHint(
                title = "章节不存在",
                detail = "该章节可能已被移除",
                actionText = "返回",
                onAction = onBack
            )

            loading -> CircularProgressIndicator(
                color = Color.White,
                modifier = Modifier.align(Alignment.Center).size(36.dp)
            )

            locked != null -> StateHint(
                title = "无法阅读该章节",
                detail = locked,
                actionText = "重试",
                onAction = { retryTick++ }
            )

            error != null -> StateHint(
                title = "加载失败",
                detail = error,
                actionText = "重试",
                onAction = { retryTick++ }
            )

            // 新章节的页列表尚未就绪（pages 仍属于上一章）：先转圈，等页列表归属本章后再渲染阅读器
            pagesOwner != current.uuid -> CircularProgressIndicator(
                color = Color.White,
                modifier = Modifier.align(Alignment.Center).size(36.dp)
            )

            else -> ReaderImmersiveBars {
                key(current.uuid) {
                    ReaderStage(
                        pages = pages,
                        initialPage = pendingPage,
                        chapterTitle = current.name,
                        prevChapterTitle = chapters.getOrNull(index - 1)?.name,
                        nextChapterTitle = chapters.getOrNull(index + 1)?.name,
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
                            ReadingProgress.saveOnline(
                                context = context,
                                sourceId = comic.sourceId,
                                pathWord = comic.pathWord,
                                title = comic.title,
                                cover = comic.cover,
                                chapterUuid = current.uuid,
                                chapterTitle = current.name,
                                page = page
                            )
                        },
                        onBack = backToDetail,
                        chapters = chapters.map { it.name },
                        currentChapterIndex = index,
                        onSelectChapter = { target ->
                            if (target != index && target in chapters.indices) {
                                index = target
                                pendingPage = 0
                            }
                        },
                        pageContent = { page, contentColor, fillWidth, onPageSize ->
                            OnlineReaderPage(
                                context = context,
                                url = pages.getOrNull(page).orEmpty(),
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
    }
}

@Composable
private fun OnlineReaderPage(
    context: Context,
    url: String,
    index: Int,
    contentColor: Color,
    fillWidth: Boolean,
    /** 解码完成后回传宽高（页下标、宽、高），供阅读页判定横图并让该页独占一屏 */
    onSize: (Int, Int, Int) -> Unit
) {
    // 以绝对路径给出的页面即「已下载」的本地文件，直接从磁盘解码
    val localPath = remember(url) {
        url.takeIf { it.isNotBlank() && File(it).isAbsolute }
    }
    val bitmap by produceState<ImageBitmap?>(
        initialValue = url.takeIf { it.isNotBlank() && localPath == null }
            ?.let { ImageLoader.peek(it)?.asImageBitmap() },
        key1 = url
    ) {
        value = when {
            url.isBlank() -> null
            localPath != null -> withContext(Dispatchers.IO) {
                runCatching { BitmapFactory.decodeFile(localPath)?.asImageBitmap() }.getOrNull()
            }
            else -> ImageLoader.loadAsync(context, url)?.asImageBitmap()
        }
    }
    val page = bitmap
    LaunchedEffect(index, page) {
        if (page != null) onSize(index, page.width, page.height)
    }
    // 连续滚动：按屏宽等比铺满一页；翻页模式：整屏等比适配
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
        } else if (url.isBlank()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("这一页没有图片", color = contentColor.copy(alpha = 0.6f))
            }
        } else {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(
                    color = contentColor.copy(alpha = 0.8f),
                    modifier = Modifier.size(32.dp)
                )
            }
        }
    }
}
