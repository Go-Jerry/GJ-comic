package com.gcomic.app.ui.screens

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Comment
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gcomic.app.data.CacheManager
import com.gcomic.app.data.DownloadManager
import com.gcomic.app.data.DownloadState
import com.gcomic.app.data.FavoritePrompt
import com.gcomic.app.data.Favorites
import com.gcomic.app.data.ReaderSettingsStore
import com.gcomic.app.data.ReadingProgress
import com.gcomic.app.data.ReadingRecords
import com.gcomic.app.data.UpdateChecker
import com.gcomic.app.data.online.OnlineChapter
import com.gcomic.app.data.online.OnlineComic
import com.gcomic.app.data.online.OnlineComicDetail
import com.gcomic.app.data.online.OnlineSession
import com.gcomic.app.data.online.Sources
import com.gcomic.app.ui.components.ChapterButtonGrid
import com.gcomic.app.ui.components.ChapterListHeader
import com.gcomic.app.ui.components.ChapterReadState
import com.gcomic.app.ui.components.CrossSourceSearchDialog
import com.gcomic.app.ui.components.DownloadDialog
import com.gcomic.app.ui.components.OnlineCover
import com.gcomic.app.ui.components.SourcePickerDialog
import com.gcomic.app.ui.components.StateHint
import com.gcomic.app.ui.components.friendlyMessage
import com.gcomic.app.ui.components.Rdw
import com.gcomic.app.ui.components.RdwChip
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Download

/** 在线漫画详情页：图源详情 + 章节列表 + 收藏 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OnlineDetailScreen(
    sourceId: String,
    pathWord: String,
    onBack: () -> Unit,
    /** 参数：漫画、章节、所属分组名、起始页码 */
    onRead: (OnlineComic, OnlineChapter, String, Int) -> Unit,
    /** 参数：图源 id、搜索关键词；点书名 / 作者 / 来源选源后跳转搜索页 */
    onSearch: (String, String) -> Unit,
    /** 打开该漫画的评论页（评论来源可在评论页内切换） */
    onOpenComments: (OnlineComic) -> Unit,
    /** 跨源跳转：在其它图源里点中同名作品后，直接打开该源的作品详情（参数：图源 id、作品标识） */
    onOpenComic: (String, String) -> Unit
) {
    val context = LocalContext.current
    val source = remember(sourceId) { Sources.byId(sourceId) ?: Sources.default }

    var detail by remember { mutableStateOf<OnlineComicDetail?>(null) }
    var chapters by remember { mutableStateOf<List<OnlineChapter>>(emptyList()) }
    var groupIndex by remember { mutableIntStateOf(0) }
    var loadingDetail by remember { mutableStateOf(true) }
    var loadingChapters by remember { mutableStateOf(false) }
    var detailError by remember { mutableStateOf<String?>(null) }
    var chapterError by remember { mutableStateOf<String?>(null) }
    var favorite by remember { mutableStateOf(false) }
    var retryTick by remember { mutableIntStateOf(0) }
    var chaptersExpanded by remember { mutableStateOf(false) }
    // 章节列表默认排序读取「阅读设置 - 章节列表默认顺序」，用户仍可在列表头临时切换
    var chaptersAscending by remember { mutableStateOf(!ReaderSettingsStore.chapterOrderDescending) }
    var briefExpanded by remember { mutableStateOf(false) }
    var briefOverflow by remember { mutableStateOf(false) }
    // 非空时展示图源选择弹窗，值为待搜索的关键词
    var searchTerm by remember { mutableStateOf<String?>(null) }
    // 是否由「来源」触发：来源弹窗标题为「查找其他源」，书名 / 作者仍为「选择图源」
    var searchFromSource by remember { mutableStateOf(false) }
    // 下载章节选择弹窗
    var showDownloadDialog by remember { mutableStateOf(false) }
    // 「清空本漫画阅读记录」二次确认弹窗
    var showClearRecordDialog by remember { mutableStateOf(false) }
    // 「在其它图源找同名作品」弹窗（站点侧限制无法绕过时，跨源是唯一可行出路）
    var showCrossSearch by remember { mutableStateOf(false) }
    // 从阅读界面退回详情页时，未收藏本书则弹窗询问是否收藏
    var showFavoriteHint by remember { mutableStateOf(false) }

    LaunchedEffect(pathWord, retryTick) {
        loadingDetail = true
        detailError = null
        runCatching { source.detail(pathWord) }
            .onSuccess {
                detail = it
                groupIndex = 0
                favorite = Favorites.isFavorite(context, it.comic.key)
                // 进入详情页即视为已查看更新，取消该书的「有更新」状态；其他情况（搜索、浏览列表等）不取消
                UpdateChecker.markSeen(context, it.comic.key)
            }
            .onFailure {
                detailError = friendlyMessage(it)
                detail = null
            }
        loadingDetail = false
    }

    LaunchedEffect(detail, groupIndex) {
        val d = detail ?: return@LaunchedEffect
        val group = d.groups.getOrNull(groupIndex) ?: d.groups.firstOrNull() ?: return@LaunchedEffect
        loadingChapters = true
        chapterError = null
        runCatching { source.chapters(d.comic, group) }
            .onSuccess {
                chapters = it
                // 缓存给阅读器复用，避免进入阅读时重复请求
                OnlineSession.put(sourceId, pathWord, d.comic, group.name, it)
            }
            .onFailure {
                chapterError = friendlyMessage(it)
                chapters = emptyList()
            }
        loadingChapters = false
    }

    val comic = detail?.comic
    val groupName = detail?.groups?.getOrNull(groupIndex)?.name
        ?: detail?.groups?.firstOrNull()?.name.orEmpty()

    // 从阅读界面返回后：详情页重新回到前台（ON_RESUME）时取用一次标记，
    // 本书未收藏就弹窗询问；标记取用后立即失效，正常浏览 / 翻列表都不会重复弹
    val lifecycleOwner = LocalContext.current as? LifecycleOwner
    DisposableEffect(lifecycleOwner, comic) {
        var observer: LifecycleEventObserver? = null
        if (lifecycleOwner != null && comic != null) {
            val key = comic.key
            observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME &&
                    FavoritePrompt.consume(key) &&
                    !Favorites.isFavorite(context, key)
                ) {
                    showFavoriteHint = true
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
        }
        onDispose {
            observer?.let { lifecycleOwner?.lifecycle?.removeObserver(it) }
        }
    }

    if (comic != null) ReadingProgress.ensureLoaded(context)
    val progress = comic?.let { ReadingProgress.get(context, it.key) }
    // 已读章节 uuid 集合：用于章节列表置灰
    val readKeys = comic?.let { ReadingProgress.readKeys(context, it.key) }.orEmpty()
    val resumeChapter = progress?.let { p -> chapters.firstOrNull { it.uuid == p.chapterUuid } }
    val resumePage = if (resumeChapter != null) progress?.page ?: 0 else 0
    // 「开始阅读」：当前分组章节列表顺序的第一章（倒序时为倒序后的第一章）
    val startChapter = if (chaptersAscending) chapters.firstOrNull() else chapters.lastOrNull()

    // 「在其它图源找这部漫画」弹窗：关键词用作品正式书名（拿不到详情时退回路径标识）
    if (showCrossSearch) {
        CrossSourceSearchDialog(
            keyword = comic?.title?.takeIf { it.isNotBlank() } ?: pathWord,
            excludeSourceId = source.id,
            onDismiss = { showCrossSearch = false },
            onOpen = { targetSourceId, targetPathWord ->
                showCrossSearch = false
                onOpenComic(targetSourceId, targetPathWord)
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                // 详情页内容已被根容器按状态栏 inset 整体下移（MainActivity 在该区域铺灰色条），
                // TopAppBar 默认还会再补一次状态栏内边距，顶栏上方就会多出一条空白；这里显式归零。
                windowInsets = WindowInsets(0, 0, 0, 0),
                // 返回键右侧不再显示书名（书名已在页面头部信息区展示）
                title = {},
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    // 下载按钮旁：清空本漫画阅读记录（阅读进度 + 已读章节标记 + 阅读历史条目）
                    IconButton(
                        onClick = {
                            if (progress == null) {
                                Toast.makeText(context, "本漫画暂无阅读记录", Toast.LENGTH_SHORT).show()
                            } else {
                                showClearRecordDialog = true
                            }
                        },
                        enabled = comic != null
                    ) {
                        Icon(Icons.Outlined.DeleteSweep, contentDescription = "清空本漫画阅读记录")
                    }
                    // 右上角下载：进入章节下载选择弹窗（下载内容不计入缓存空间）
                    IconButton(
                        onClick = { showDownloadDialog = true },
                        enabled = comic != null && chapters.isNotEmpty()
                    ) {
                        Icon(Icons.Outlined.Download, contentDescription = "下载")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { padding ->
        when {
            loadingDetail -> Box(
                Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center
            ) { CircularProgressIndicator() }

            detailError != null -> StateHint(
                title = "加载失败",
                detail = detailError,
                actionText = "重试",
                onAction = { retryTick++ },
                // 加载失败（典型如站点未收录 / 已下架）时给出换源搜索入口：
                // 关键词优先用收藏记录里的作品名，没有则退回当前标识
                secondaryActionText = "换源搜索",
                onSecondaryAction = {
                    Favorites.ensureLoaded(context)
                    val cachedTitle = Favorites.items
                        .firstOrNull { it.key == "$sourceId:$pathWord" }?.title
                        ?.takeIf { it.isNotBlank() } ?: pathWord
                    searchFromSource = false
                    searchTerm = cachedTitle
                },
                modifier = Modifier.padding(padding)
            )

            comic != null -> LazyColumn(
                contentPadding = PaddingValues(bottom = 80.dp),
                modifier = Modifier.fillMaxSize().padding(padding)
            ) {
                item {
                    Column(Modifier.fillMaxWidth().padding(horizontal = Rdw.PageMargin, vertical = 10.dp)) {
                        Row(verticalAlignment = Alignment.Top) {
                            OnlineCover(
                                cover = comic.cover,
                                title = comic.title,
                                modifier = Modifier.width(110.dp),
                                bucket = CacheManager.Bucket.COVER
                            )
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                // 书名 / 作者 / 来源均可点击：弹图源列表，选源后带关键词跳搜索页
                                Text(
                                    comic.title,
                                    fontSize = 19.sp,
                                    lineHeight = 22.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.clickable {
                                        searchFromSource = false
                                        searchTerm = comic.title
                                    }
                                )
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    comic.author.ifBlank { "未知作者" },
                                    fontSize = 13.sp,
                                    lineHeight = 17.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.clickable {
                                        searchFromSource = false
                                        searchTerm = comic.author.ifBlank { comic.title }
                                    }
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    "来源：${source.name}",
                                    fontSize = 12.sp,
                                    lineHeight = 16.sp,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.clickable {
                                        searchFromSource = true
                                        searchTerm = comic.title
                                    }
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    "连载状态：${comic.statusLabel}",
                                    fontSize = 12.sp,
                                    lineHeight = 16.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (comic.theme.isNotBlank()) {
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        comic.theme,
                                        fontSize = 12.sp,
                                        lineHeight = 16.sp,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                if (comic.updated.isNotBlank()) {
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        "更新至：${comic.updated}",
                                        fontSize = 12.sp,
                                        lineHeight = 16.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                // 上次读到：挪到封面右侧、最近更新时间的下方（不再单独占一行）
                                if (resumeChapter != null) {
                                    Spacer(Modifier.height(3.dp))
                                    Text(
                                        "上次读到：${resumeChapter.name} 第 ${resumePage + 1} 页",
                                        fontSize = 12.sp,
                                        lineHeight = 16.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                            }
                        }

                    }
                }

                // 三个主操作按钮：位置在简介上方，宽度与简介正文一致，横向等分、大小一致
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = Rdw.PageMargin, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        DetailActionButton(
                            text = if (resumeChapter != null) "继续阅读" else "开始阅读",
                            icon = Icons.Filled.PlayArrow,
                            container = Rdw.Ink,
                            contentTint = Color.White,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                if (resumeChapter != null) {
                                    onRead(comic, resumeChapter, groupName, resumePage)
                                } else {
                                    startChapter?.let { onRead(comic, it, groupName, 0) }
                                }
                            }
                        )
                        DetailActionButton(
                            text = if (favorite) "已收藏" else "收藏",
                            icon = if (favorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                            container = Rdw.Card,
                            contentTint = if (favorite) Color(0xFFA8443A) else Rdw.Ink,
                            modifier = Modifier.weight(1f),
                            onClick = { favorite = Favorites.toggle(context, comic) }
                        )
                        // 评论：进入该漫画的评论列表（未登录也能浏览，来源可切换）
                        DetailActionButton(
                            text = "评论",
                            icon = Icons.AutoMirrored.Filled.Comment,
                            container = Rdw.Card,
                            contentTint = Rdw.Ink,
                            modifier = Modifier.weight(1f),
                            onClick = { onOpenComments(comic) }
                        )
                    }
                }

                if (comic.brief.isNotBlank()) {
                    item {
                        Column(Modifier.padding(horizontal = Rdw.PageMargin, vertical = 6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .width(2.dp)
                                        .height(8.dp)
                                        .background(Rdw.Green)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text("简介", fontSize = Rdw.SectionSize, fontWeight = FontWeight.Bold, color = Rdw.Ink)
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                comic.brief,
                                fontSize = 13.sp,
                                lineHeight = 21.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = if (briefExpanded) Int.MAX_VALUE else 4,
                                overflow = TextOverflow.Ellipsis,
                                onTextLayout = { result ->
                                    if (!briefExpanded) briefOverflow = result.hasVisualOverflow
                                }
                            )
                            if (briefOverflow || briefExpanded) {
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    if (briefExpanded) "收起" else "展开",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.clickable { briefExpanded = !briefExpanded }
                                )
                            }
                        }
                    }
                }

                val groupList = detail?.groups.orEmpty()
                if (groupList.size > 1) {
                    item {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(top = 12.dp)
                        ) {
                            items(groupList.size) { i ->
                                val group = groupList[i]
                                RdwChip(
                                    text = group.name,
                                    selected = i == groupIndex,
                                    onClick = { groupIndex = i }
                                )
                            }
                        }
                    }
                }

                // 站点对该作品的限制说明（如再漫画「仅限 App 内阅读」）：原样展示 + 直接给换源入口
                val notice = detail?.notice.orEmpty()
                if (notice.isNotEmpty()) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = Rdw.Card,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = Rdw.PageMargin, vertical = 10.dp)
                        ) {
                            Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                                Text(
                                    text = notice,
                                    fontSize = 13.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                // 站点限制（如再漫画「仅限 App 内阅读」）时，接口层已确认拿不到章节，
                                // 这里直接给跨源搜索：一次在其它图源里搜同名作品，点到即跳转
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = Color.Transparent,
                                    modifier = Modifier
                                        .padding(top = 8.dp)
                                        .border(1.dp, Rdw.Green, RoundedCornerShape(8.dp))
                                        .clickable { showCrossSearch = true }
                                ) {
                                    Text(
                                        "在其它图源找这部漫画",
                                        fontSize = 13.sp,
                                        color = Rdw.Green,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                    )
                                }
                                TextButton(
                                    onClick = {
                                        searchFromSource = true
                                        searchTerm = comic?.title.orEmpty()
                                    },
                                    contentPadding = PaddingValues(horizontal = 0.dp, vertical = 6.dp)
                                ) {
                                    Text("换源搜索（选图源后跳搜索页）", fontSize = 13.sp)
                                }
                            }
                        }
                    }
                }

                item {
                    ChapterListHeader(
                        total = chapters.size,
                        ascending = chaptersAscending,
                        onToggleOrder = { chaptersAscending = !chaptersAscending },
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                }

                if (loadingChapters) {
                    item {
                        Box(
                            Modifier.fillMaxWidth().padding(20.dp),
                            contentAlignment = Alignment.Center
                        ) { CircularProgressIndicator() }
                    }
                } else if (chapterError != null) {
                    item {
                        Box(
                            Modifier.fillMaxWidth().padding(20.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                chapterError ?: "",
                                fontSize = 13.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else if (chapters.isEmpty()) {
                    // 已有 notice 说明原因时不再重复一句「没有获取到章节」
                    if (detail?.notice.isNullOrEmpty()) {
                        item {
                            Box(
                                Modifier.fillMaxWidth().padding(20.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    "没有获取到章节",
                                    fontSize = 13.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                } else {
                    val ordered = if (chaptersAscending) chapters else chapters.reversed()
                    // 已下载章节：读下载记录（Compose 快照列表，下载完成会自动刷新标记）
                    val downloadedUuids = DownloadManager.chapters
                        .filter {
                            it.state == DownloadState.DONE &&
                                it.sourceId == comic.sourceId &&
                                it.comicPathWord == comic.pathWord
                        }
                        .map { it.chapterUuid }
                        .toSet()
                    item {
                        ChapterButtonGrid(
                            chapters = ordered.map { it.name },
                            expanded = chaptersExpanded,
                            onChapterClick = { i ->
                                ordered.getOrNull(i)?.let { onRead(comic, it, groupName, 0) }
                            },
                            onToggleExpand = { chaptersExpanded = !chaptersExpanded },
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                            // 已读章节名置灰；上次阅读到的章节高亮
                            states = ordered.map { chapter ->
                                when {
                                    chapter.uuid == progress?.chapterUuid -> ChapterReadState.CURRENT
                                    chapter.uuid in readKeys -> ChapterReadState.READ
                                    else -> ChapterReadState.UNREAD
                                }
                            },
                            // 已下载到本地的章节：右上角绿底对勾
                            downloaded = ordered.mapIndexedNotNull { index, chapter ->
                                index.takeIf { chapter.uuid in downloadedUuids }
                            }.toSet()
                        )
                    }
                }
            }
        }
    }

    // 清空本漫画阅读记录：二次确认（清掉后不可恢复）
    if (showClearRecordDialog && comic != null) {
        AlertDialog(
            onDismissRequest = { showClearRecordDialog = false },
            title = { Text("清空阅读记录") },
            text = {
                Text(
                    "将清空《${comic.title}》的阅读进度、已读章节标记与阅读历史条目，下次打开从第一章开始。" +
                        "漫画文件、收藏与已下载章节都不受影响。"
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showClearRecordDialog = false
                    ReadingRecords.clearAll(context, listOf(comic.key))
                    Toast.makeText(context, "已清空《${comic.title}》的阅读记录", Toast.LENGTH_SHORT).show()
                }) {
                    Text("清空", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearRecordDialog = false }) { Text("取消") }
            }
        )
    }

    // 从阅读界面退回且未收藏：询问是否加入书架（取消则不再提示，不影响继续阅读）
    if (showFavoriteHint && comic != null) {
        AlertDialog(
            onDismissRequest = { showFavoriteHint = false },
            title = { Text("收藏本书") },
            text = { Text("《${comic.title}》还没有加入书架，是否收藏？") },
            confirmButton = {
                TextButton(onClick = {
                    showFavoriteHint = false
                    favorite = Favorites.toggle(context, comic)
                    Toast.makeText(context, "已收藏《${comic.title}》", Toast.LENGTH_SHORT).show()
                }) {
                    Text("收藏")
                }
            },
            dismissButton = {
                TextButton(onClick = { showFavoriteHint = false }) { Text("暂不收藏") }
            }
        )
    }

    // 下载弹窗：勾选当前分组的章节加入下载队列
    if (showDownloadDialog && comic != null && chapters.isNotEmpty()) {
        DownloadDialog(
            comic = comic,
            chapters = chapters,
            groupName = groupName,
            onDismiss = { showDownloadDialog = false }
        )
    }

    // 点书名 / 作者 / 来源后弹出图源选择，点选图源跳转搜索页
    searchTerm?.let { term ->
        SourcePickerDialog(
            keyword = term,
            onDismiss = { searchTerm = null },
            onPick = { picked ->
                searchTerm = null
                onSearch(picked.id, term)
            },
            title = if (searchFromSource) "查找其他源" else "选择图源"
        )
    }
}


/**
 * 详情页操作按钮：图标 + 文字，宽度由外层 weight 决定（三步按钮横向等分），内容居中。
 * 「开始阅读 / 收藏 / 评论」三个按钮共用，保证样式与高度完全一致。
 * 圆角背景高度已压窄：垂直内边距 6dp→3dp、图标 18dp→16dp，三按钮仍完全等高。
 */
@Composable
private fun DetailActionButton(
    text: String,
    icon: ImageVector,
    container: Color,
    contentTint: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(9.dp),
        color = container,
        modifier = modifier.clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 3.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = contentTint, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text(
                text,
                color = contentTint,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
