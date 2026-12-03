package com.gcomic.app.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Comment
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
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
import com.gcomic.app.data.LocalSource
import com.gcomic.app.data.ReaderSettingsStore
import com.gcomic.app.data.ReadingProgress
import com.gcomic.app.ui.components.ChapterButtonGrid
import com.gcomic.app.ui.components.ChapterListHeader
import com.gcomic.app.ui.components.ChapterReadState
import com.gcomic.app.ui.components.ComicCover
import com.gcomic.app.ui.components.SourcePickerDialog

/** 本地漫画详情页：简介（可展开）/ 章节列表 / 评论占位 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailScreen(
    comicId: String,
    onBack: () -> Unit,
    /** 参数：漫画、章节下标、起始页码 */
    onRead: (Comic, Int, Int) -> Unit,
    /** 参数：图源 id、搜索关键词；点书名 / 作者 / 来源选源后跳转搜索页 */
    onSearch: (String, String) -> Unit
) {
    val context = LocalContext.current
    val comic = remember(comicId) { LocalSource.getComic(context, comicId) }

    if (comic == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("未找到该漫画", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                Text(
                    "点击返回",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.clickable { onBack() }
                )
            }
        }
        return
    }

    ReadingProgress.ensureLoaded(context)
    val progress = ReadingProgress.get(context, comic.id)
    // 已读章节标识（本地为章节下标字符串）：用于章节列表置灰
    val readKeys = ReadingProgress.readKeys(context, comic.id)

    var tabIndex by remember { mutableIntStateOf(0) }
    var chaptersExpanded by remember { mutableStateOf(false) }
    // 非空时展示图源选择弹窗，值为待搜索的关键词
    var searchTerm by remember { mutableStateOf<String?>(null) }
    // 是否由「来源」触发：来源弹窗标题为「查找其他源」，书名 / 作者仍为「选择图源」
    var searchFromSource by remember { mutableStateOf(false) }
    // 章节列表默认排序读取「阅读设置 - 章节列表默认顺序」，用户仍可在列表头临时切换
    var chaptersAscending by remember { mutableStateOf(!ReaderSettingsStore.chapterOrderDescending) }
    val tabs = listOf("简介", "章节", "评论")

    // 「开始阅读」的章节：当前章节列表顺序的第一章（倒序时为倒序后的第一章）
    val firstIndex = if (chaptersAscending) 0 else comic.chapters.lastIndex
    // 有有效阅读进度时改为「继续阅读」
    val resumeIndex = progress?.chapterIndex?.takeIf { it in comic.chapters.indices }
    val resumePage = if (resumeIndex != null) progress?.page ?: 0 else 0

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
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            // 头部信息：封面 + 书名等信息
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.Top
            ) {
                ComicCover(
                    coverPath = comic.coverPath,
                    title = comic.title,
                    modifier = Modifier.width(110.dp)
                )
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    // 书名 / 作者 / 来源均可点击：弹图源列表，选源后带关键词跳搜索页
                    Text(
                        comic.title,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.clickable {
                            searchFromSource = false
                            searchTerm = comic.title
                        }
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        comic.author.ifBlank { "未知作者" },
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.clickable {
                            searchFromSource = false
                            searchTerm = comic.author.ifBlank { comic.title }
                        }
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "来源：本地漫画",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.clickable {
                            searchFromSource = true
                            searchTerm = comic.title
                        }
                    )
                    Spacer(Modifier.height(4.dp))
                    // 本地漫画为已导入的完整内容，连载状态固定为「已完结」
                    Text(
                        "连载状态：已完结",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Text(
                            "共 ${comic.chapters.size} 话",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            // 阅读按钮：位于封面与书名信息区域下方
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.clickable {
                        if (comic.chapters.isNotEmpty()) {
                            onRead(comic, resumeIndex ?: firstIndex, resumePage)
                        }
                    }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Filled.PlayArrow,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            if (resumeIndex != null) "继续阅读" else "开始阅读",
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
                if (resumeIndex != null) {
                    Text(
                        "上次读到：${comic.chapters[resumeIndex].title} 第 ${resumePage + 1} 页",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 10.dp)
                    )
                }
            }

            // 标签页
            TabRow(selectedTabIndex = tabIndex, modifier = Modifier.padding(top = 10.dp)) {
                tabs.forEachIndexed { i, title ->
                    Tab(
                        selected = tabIndex == i,
                        onClick = { tabIndex = i },
                        text = { Text(title) }
                    )
                }
            }

            when (tabIndex) {
                0 -> {
                    var expanded by remember { mutableStateOf(false) }
                    var overflow by remember { mutableStateOf(false) }
                    LazyColumn(
                        contentPadding = PaddingValues(16.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        item {
                            Text("简介", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(8.dp))
                            Text(
                                comic.description.ifBlank { "暂无简介" },
                                fontSize = 14.sp,
                                lineHeight = 22.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = if (expanded) Int.MAX_VALUE else 4,
                                overflow = TextOverflow.Ellipsis,
                                onTextLayout = { result ->
                                    if (!expanded) overflow = result.hasVisualOverflow
                                }
                            )
                            if (overflow || expanded) {
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    if (expanded) "收起" else "展开",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.clickable { expanded = !expanded }
                                )
                            }
                        }
                    }
                }

                1 -> {
                    val ordered = comic.chapters.withIndex().toList().let {
                        if (chaptersAscending) it else it.reversed()
                    }
                    LazyColumn(
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        item {
                            ChapterListHeader(
                                total = comic.chapters.size,
                                ascending = chaptersAscending,
                                onToggleOrder = { chaptersAscending = !chaptersAscending }
                            )
                        }
                        item {
                            ChapterButtonGrid(
                                chapters = ordered.map { it.value.title },
                                expanded = chaptersExpanded,
                                onChapterClick = { i ->
                                    ordered.getOrNull(i)?.let { onRead(comic, it.index, 0) }
                                },
                                onToggleExpand = { chaptersExpanded = !chaptersExpanded },
                                // 已读章节名置灰；上次阅读到的章节高亮
                                states = ordered.map { cell ->
                                    when {
                                        cell.index == resumeIndex -> ChapterReadState.CURRENT
                                        cell.index.toString() in readKeys -> ChapterReadState.READ
                                        else -> ChapterReadState.UNREAD
                                    }
                                }
                            )
                        }
                    }
                }

                else -> {
                    Column(
                        modifier = Modifier.fillMaxSize().padding(32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Box(
                            modifier = Modifier.size(64.dp).background(
                                MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(16.dp)
                            ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Filled.Comment,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(30.dp)
                            )
                        }
                        Spacer(Modifier.height(14.dp))
                        Text("评论区", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "评论数据接入中，初版暂未开放",
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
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
