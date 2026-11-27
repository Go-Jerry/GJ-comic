package com.gcomic.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gcomic.app.data.BlockedWords
import com.gcomic.app.data.SearchRequest
import com.gcomic.app.data.SearchSession
import com.gcomic.app.data.online.PageSourcePref
import com.gcomic.app.data.online.ComicSource
import com.gcomic.app.data.online.OnlineComic
import com.gcomic.app.data.online.RepoStore
import com.gcomic.app.data.online.SourceStore
import com.gcomic.app.ui.components.BackToTopButton
import com.gcomic.app.ui.components.CrossSourceSearchDialog
import com.gcomic.app.ui.components.LoginRequiredPrompt
import com.gcomic.app.ui.components.OnlineComicCard
import com.gcomic.app.ui.components.SourceSwitcher
import com.gcomic.app.ui.components.SourceFailureHint
import com.gcomic.app.ui.components.StateHint
import com.gcomic.app.ui.components.smoothScrollToTop
import com.gcomic.app.ui.components.friendlyMessage
import com.gcomic.app.ui.components.rememberCoverGridColumns
import kotlinx.coroutines.launch
import com.gcomic.app.ui.components.Rdw
import com.gcomic.app.ui.components.RdwTopBar
import com.gcomic.app.ui.components.RdwChip
import com.gcomic.app.ui.components.RdwSectionTitle
import com.gcomic.app.ui.components.RdwOutlineButton
import androidx.compose.foundation.background
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search

/** 「搜索」页：在线图源搜索 */
/**
 * 搜索结果页的返回链路（与 MainActivity 的返回键联动）：
 * 搜索页展示结果时，返回键先清空回「空白搜索页」；已清空时再返回设定的启动页。
 */
object SearchBackState {
    private val showing = mutableStateOf(false)
    private val tick = mutableIntStateOf(0)

    /** 当前是否停在搜索结果上（有查询词且有结果） */
    var showingResults: Boolean
        get() = showing.value
        set(value) { showing.value = value }

    /** 每次加一表示收到一次「清空回空白搜索页」的请求 */
    var resetTick: Int
        get() = tick.value
        set(value) { tick.value = value }

    fun requestReset() { tick.value += 1 }
}

@Composable
fun DiscoverScreen(
    onOpenComic: (OnlineComic) -> Unit,
    /** 接口被站点风控时的官方网页兜底（打开站点自己的搜索页） */
    onOpenWeb: (url: String, title: String) -> Unit = { _, _ -> },
    /** 搜索失败时的登录入口：跳到该图源的登录窗口 */
    onOpenLogin: (String) -> Unit = {}
) {
    val scope = rememberCoroutineScope()
    // 进入时还原上次结果网格的滚动位置：分栏详情点击漫画后左栏重建也能停在原处
    val gridState = rememberLazyGridState(
        initialFirstVisibleItemIndex = SearchSession.scrollIndex
    )
    // 结果网格列数：折叠屏展开 4 本、非展开 3 本（判定统一走 FoldableLayout）
    val columnsPerRow = rememberCoverGridColumns()
    // 跨源搜同名作品的关键词：非空时弹出 CrossSourceSearchDialog
    var crossKeyword by remember { mutableStateOf<String?>(null) }
    // 向下划动一段距离后显示右下角「回到顶部」按钮
    val showBackToTop by remember {
        derivedStateOf {
            gridState.firstVisibleItemIndex > 2 || gridState.firstVisibleItemScrollOffset > 400
        }
    }
    // 回顶进行中先隐藏按钮：避免按钮淡出动画和列表滚动在同一批帧里抢主线程造成掉帧
    var scrollingToTop by remember { mutableStateOf(false) }

    // 图源列表：只列出「图源管理」中勾选启用的图源，管理页（含添加/删除仓库）变更后立即刷新
    val context = LocalContext.current
    val revision = SourceStore.revision
    val repoRevision = RepoStore.revision
    val sources = remember(revision, repoRevision) { SourceStore.enabled(context) }

    if (sources.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            StateHint(
                title = "没有可用图源",
                info = "请到「设置 → 图源管理」添加仓库，或恢复已移除的内置图源"
            )
        }
        return
    }

    // 先同步「推荐 / 分类 / 搜索」三页共用的图源选择（只读偏好、不写状态，可在组合期安全调用）
    remember(context) { PageSourcePref.initial(context) }
    // 上次搜索的图源 / 关键词 / 结果从内存会话恢复；没有会话时回落到三页共用的选择，
    // 保证搜索页默认选中的源和「推荐 / 分类」以及「我的 → 图源」一致
    var sourceIndex by remember {
        val restored = sources.indexOfFirst { it.id == SearchSession.sourceId }
        val shared = sources.indexOfFirst { it.id == PageSourcePref.current }
        mutableIntStateOf(if (restored >= 0) restored else shared.coerceAtLeast(0))
    }
    val source = sources.getOrElse(sourceIndex) { sources.first() }

    // 「图源管理」里取消勾选当前源后，把选择落到仍可用的第一个并同步给另外两页
    LaunchedEffect(sources) {
        if (sources.isNotEmpty() && sources.none { it.id == PageSourcePref.current }) {
            PageSourcePref.set(context, sources.first().id)
        }
    }
    val latestSource by rememberUpdatedState(source)

    var keyword by remember { mutableStateOf(SearchSession.keyword) }
    var results by remember { mutableStateOf(SearchSession.results) }
    var searching by remember { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var searched by remember { mutableStateOf(SearchSession.searched) }
    var noMore by remember { mutableStateOf(SearchSession.noMore) }

    // 有结果才算「停在搜索结果上」：此时返回键先清空回空白搜索页
    LaunchedEffect(searched, results.size) {
        SearchBackState.showingResults = searched && results.isNotEmpty()
    }

    // 收到返回键的清空请求：回到空白搜索页（保留历史搜索与图源，清空输入与结果）
    LaunchedEffect(SearchBackState.resetTick) {
        if (SearchBackState.resetTick > 0) {
            keyword = ""
            results = emptyList()
            searched = false
            noMore = false
            searching = false
            loadingMore = false
            error = null
            SearchSession.keyword = ""
            SearchSession.results = emptyList()
            SearchSession.searched = false
            SearchSession.noMore = false
            SearchSession.scrollIndex = 0
            SearchBackState.showingResults = false
        }
    }

    // 历史搜索：本机 SharedPreferences 持久化（最多 10 条，去重、最新在前）

    val historyPrefs = remember {
        context.getSharedPreferences("gj_search_history", android.content.Context.MODE_PRIVATE)
    }
    var history by remember {
        mutableStateOf(
            historyPrefs.getString("kw", "").orEmpty()
                .split("\n").filter { it.isNotBlank() }
        )
    }
    fun persistHistory(list: List<String>) {
        val clean = list.filter { it.isNotBlank() }.distinct().take(10)
        history = clean
        historyPrefs.edit().putString("kw", clean.joinToString("\n")).apply()
    }

    // 搜索有结果后落一条历史记录
    LaunchedEffect(searched, results.size) {
        if (searched && keyword.isNotBlank() && results.isNotEmpty()) {
            persistHistory(listOf(keyword.trim()) + history)
        }
    }

    /** 按指定图源与关键词检索；显式传入图源，避免图源刚切换时仍用旧图源发起请求 */
    fun runSearchFor(target: ComicSource, kw: String) {
        if (kw.isEmpty() || searching) return
        // 只支持网页检索的图源（哔咔漫画）：接口要求网页端现场签名，不逆向、也不拼假结果，
        // 这里直接开站内检索页，检索与鉴权都由站点自己在页内完成
        if (target.webOnly) {
            val url = runCatching { target.webSearchUrl(kw) }.getOrNull()
            if (url != null) {
                onOpenWeb(url, "${target.name}网页搜索")
                return
            }
        }
        searching = true
        error = null
        searched = true
        noMore = false
        // 新一轮关键词搜索从头展示结果，同时清掉会话里记住的旧滚动位置
        SearchSession.scrollIndex = 0
        scope.launch {
            runCatching { target.search(kw, 0) }
                .onSuccess {
                    results = it
                    noMore = !target.paginated || it.size < target.pageSize
                }
                .onFailure {
                    results = emptyList()
                    error = friendlyMessage(it)
                }
            searching = false
        }
    }

    fun runSearch() {
        runSearchFor(source, keyword.trim())
    }

    fun loadMore() {
        val kw = keyword.trim()
        if (kw.isEmpty() || loadingMore || searching || noMore || !source.paginated) return
        loadingMore = true
        scope.launch {
            runCatching { source.search(kw, results.size) }
                .onSuccess {
                    if (it.isEmpty()) noMore = true else results = results + it
                }
                .onFailure { error = friendlyMessage(it) }
            loadingMore = false
        }
    }

    // 详情页点选图源跳转过来：注入图源与关键词后立即执行搜索（图源不变也照常搜索）
    LaunchedEffect(Unit) {
        val request = SearchRequest.consume() ?: return@LaunchedEffect
        keyword = request.second
        val index = sources.indexOfFirst { it.id == request.first }
        val target = if (index >= 0) {
            sourceIndex = index
            sources[index]
        } else {
            source
        }
        results = emptyList()
        searched = false
        error = null
        noMore = false
        runSearchFor(target, request.second.trim())
    }

    // 离开搜索页（切 Tab / 进详情等）时暂存当前状态，返回后继续展示上一次的搜索结果
    DisposableEffect(Unit) {
        onDispose {
            SearchSession.keyword = keyword
            SearchSession.sourceId = latestSource.id
            SearchSession.results = results
            SearchSession.searched = searched
            SearchSession.noMore = noMore
            SearchSession.scrollIndex = gridState.firstVisibleItemIndex
        }
    }

    Box(Modifier.fillMaxSize()) {
    Column(modifier = Modifier.fillMaxSize()) {
        // 顶栏：只保留 GJ COMIC 字标（顶栏放大镜与搜索框内放大镜重复，已删除靠上的顶栏图标）
        RdwTopBar(trailing = {})

        Column(modifier = Modifier.padding(horizontal = Rdw.PageMargin)) {
            Row(
                modifier = Modifier.padding(top = 2.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .width(2.dp)
                        .height(8.dp)
                        .background(Rdw.Green)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "搜索",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = Rdw.Ink
                )
            }

            // 搜索框：稿件高 80px、圆角 12dp，浅灰底 + 1px 描边，聚焦时才用绿描边
            OutlinedTextField(
                value = keyword,
                onValueChange = { keyword = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                placeholder = { Text("搜索漫画，如：爆漫王", fontSize = 13.sp, color = Rdw.Gray) },
                textStyle = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { runSearch() }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Rdw.Green,
                    unfocusedBorderColor = Rdw.Line,
                    focusedContainerColor = Rdw.Card,
                    unfocusedContainerColor = Rdw.Card,
                    cursorColor = Rdw.Green
                ),
                trailingIcon = {
                    IconButton(onClick = { runSearch() }) {
                        Icon(
                            Icons.Outlined.Search,
                            contentDescription = "搜索",
                            tint = Rdw.Gray,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            )

            // 历史搜索：仅在本机保存关键词（最多 10 条），支持单条删除与一键清空
            // 图源切换：与推荐页 / 分类页共用同一套下拉控件（每页 7 个、整行可拖动滚动）
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Rdw.PageMargin, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "图源",
                    fontSize = 12.sp,
                    color = Rdw.Gray
                )
                Spacer(Modifier.width(8.dp))
                SourceSwitcher(
                    options = sources.map { it.id to it.displayName },
                    currentId = source.id,
                    onPick = { pickedId ->
                        val index = sources.indexOfFirst { it.id == pickedId }
                        if (index >= 0 && index != sourceIndex) {
                            // 切换图源：同步给「推荐 / 分类」两页，清空上一图源结果，
                            // 已有关键词时按新图源自动重搜
                            PageSourcePref.set(context, sources[index].id)
                            sourceIndex = index
                            results = emptyList()
                            searched = false
                            error = null
                            noMore = false
                            if (keyword.isNotBlank()) runSearchFor(sources[index], keyword.trim())
                        }
                    }
                )
            }

            if (history.isNotEmpty() && !searched) {
                Spacer(Modifier.height(14.dp))
                RdwSectionTitle(
                    text = "历史搜索",
                    trailing = {
                        Text(
                            text = "清空",
                            fontSize = 11.sp,
                            color = Rdw.Gray,
                            modifier = Modifier
                                .clickable { persistHistory(emptyList()) }
                                .padding(start = 8.dp, top = 2.dp, bottom = 2.dp)
                        )
                    }
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    history.forEach { kw ->
                        Row(
                            modifier = Modifier
                                .height(26.dp)
                                .background(Rdw.Card, RoundedCornerShape(13.dp))
                                .clickable {
                                    keyword = kw
                                    runSearchFor(source, kw)
                                }
                                .padding(start = 12.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(text = kw, fontSize = 11.sp, color = Rdw.Ink, maxLines = 1)
                            Box(
                                modifier = Modifier
                                    .size(18.dp)
                                    .clickable { persistHistory(history - kw) },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Outlined.Close,
                                    contentDescription = "删除该条",
                                    tint = Rdw.LGray,
                                    modifier = Modifier.size(12.dp)
                                )
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
        }


        // 「回车或点搜索图标开始检索」提示文案已按要求删除；仅在一次性返回全部结果的图源上保留该说明

        // 该图源的官方网页搜索地址（如哔哩哔哩漫画接口被风控时的兜底通道）
        val webFallback = remember(source.id, keyword) {
            runCatching { source.webSearchUrl(keyword) }.getOrNull()
        }

        when {
            searching -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }

            error != null -> SourceFailureHint(
                sourceId = source.id,
                error = error,
                title = "搜索失败",
                onRetry = { runSearch() },
                onOpenLogin = onOpenLogin,
                extraActionText = if (webFallback != null) "网页搜索" else null,
                onExtraAction = webFallback?.let { url ->
                    { onOpenWeb(url, "${source.name}网页搜索") }
                },
                // 接口被风控（如哔哩哔哩 code=99）时，最快的出路是换到别的图源搜同名作品
                moreActionText = if (keyword.isNotBlank()) "在其它图源找同名作品" else null,
                onMoreAction = if (keyword.isNotBlank()) {
                    { crossKeyword = keyword.trim() }
                } else {
                    null
                }
            )

            !searched -> StateHint(
                title = if (source.webOnly) "网页检索" else "搜索在线漫画",
                detail = "当前图源：${source.name}",
                info = if (source.webOnly) {
                    "该图源的接口要求网页端现场生成签名，本软件不逆向，输入关键词点搜索会用" +
                        "内置浏览器打开站内检索页，检索与阅读都在网页里完成。首次使用先到「我的 → 图源 → " +
                        "${source.name}」登录一次，登录态会随网页保存，之后再搜直接就出结果。"
                } else {
                    null
                }
            )
            results.isEmpty() -> StateHint(
                title = "没有找到相关漫画",
                detail = "换个关键词再试试，或切换其他图源",
                secondaryActionText = if (webFallback != null) "网页搜索" else null,
                onSecondaryAction = webFallback?.let { url ->
                    { onOpenWeb(url, "${source.name}网页搜索") }
                },
                tertiaryActionText = if (keyword.isNotBlank()) "在其它图源找同名作品" else null,
                onTertiaryAction = if (keyword.isNotBlank()) {
                    { crossKeyword = keyword.trim() }
                } else {
                    null
                }
            )

            else -> LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Fixed(columnsPerRow),
                contentPadding = PaddingValues(start = Rdw.PageMargin, end = Rdw.PageMargin, bottom = 110.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(BlockedWords.filter(results)) { comic ->
                    OnlineComicCard(
                        comic = comic,
                        onClick = {
                            // 进详情前把这本书所在的那一排顶到列表第一排：
                            // 双页分屏时左栏要保持「当前打开的书就在第一排」；
                            // 结果网格前没有任何头部条目，过滤后列表下标即条目下标
                            val row = BlockedWords.filter(results).indexOfFirst {
                                it.sourceId == comic.sourceId && it.pathWord == comic.pathWord
                            }
                            if (row >= 0) scope.launch { gridState.animateScrollToItem(row) }
                            onOpenComic(comic)
                        }
                    )
                }
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 14.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        when {
                            loadingMore -> CircularProgressIndicator(modifier = Modifier.size(24.dp))

                            noMore -> Text(
                                "没有更多了",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            else -> RdwOutlineButton(
                                text = "加载更多",
                                enabled = true,
                                onClick = { loadMore() },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }
        }
    }
    // 该图源必须登录才能用：屏幕正中给一个直接跳转该图源登录窗口的入口
    LoginRequiredPrompt(
        sourceId = source.id,
        onOpenLogin = onOpenLogin,
        modifier = Modifier.fillMaxSize()
    )
    BackToTopButton(
        visible = showBackToTop && !scrollingToTop,
        onClick = {
            if (!scrollingToTop) {
                scrollingToTop = true
                scope.launch {
                    try {
                        gridState.smoothScrollToTop()
                    } finally {
                        scrollingToTop = false
                    }
                }
            }
        },
        modifier = Modifier
            .align(Alignment.BottomEnd)
            .padding(end = 18.dp, bottom = 84.dp)
    )

    // 搜索被风控 / 无命中时，按关键词去其它已启用图源找同名作品
    crossKeyword?.let { kw ->
        CrossSourceSearchDialog(
            keyword = kw,
            excludeSourceId = source.id,
            onDismiss = { crossKeyword = null },
            onOpen = { otherSourceId, pathWord ->
                crossKeyword = null
                onOpenComic(
                    OnlineComic(
                        sourceId = otherSourceId,
                        pathWord = pathWord,
                        title = kw
                    )
                )
            }
        )
    }
    }
}
