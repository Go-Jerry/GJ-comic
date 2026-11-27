package com.gcomic.app.ui.screens

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gcomic.app.data.BlockedWords
import com.gcomic.app.data.CategoryPageSession
import com.gcomic.app.data.RecommendPageSession
import com.gcomic.app.data.online.CategoryEntry
import com.gcomic.app.data.online.ComicSource
import com.gcomic.app.data.online.FilterGroup
import com.gcomic.app.data.online.FilterQuery
import com.gcomic.app.data.online.OnlineComic
import com.gcomic.app.data.online.PageSourcePref
import com.gcomic.app.data.online.RecommendItem
import com.gcomic.app.data.online.RecommendSection
import com.gcomic.app.data.online.RecommendStyle
import com.gcomic.app.data.online.RecommendSwap
import com.gcomic.app.data.online.SourceStore
import com.gcomic.app.ui.components.BackToTopButton
import com.gcomic.app.ui.components.LoginRequiredPrompt
import com.gcomic.app.ui.components.OnlineComicCard
import com.gcomic.app.ui.components.SourceSwitcher
import com.gcomic.app.ui.components.SourceFailureHint
import com.gcomic.app.ui.components.StateHint
import com.gcomic.app.ui.components.friendlyMessage
import com.gcomic.app.ui.components.rememberCoverGridColumns
import com.gcomic.app.ui.components.rememberRemoteImage
import kotlinx.coroutines.launch
import com.gcomic.app.ui.components.Rdw
import com.gcomic.app.ui.components.RdwTopBar
import com.gcomic.app.ui.components.RdwChip
import com.gcomic.app.ui.components.RdwSectionTitle
import com.gcomic.app.ui.components.RdwDecorBar
import com.gcomic.app.ui.components.RdwFluidDecorBar
import com.gcomic.app.ui.components.trimInkBottom
import com.gcomic.app.ui.components.smoothScrollToTop
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed

/**
 * 「推荐」与「分类」两页：按各图源公开数据做原生 Compose 复刻，并可在页内切换图源。
 *
 * 图源切换控件固定在两页标题文字右侧（同一位置、同一个组件），可选范围与显示顺序取自
 * [PageSourcePref.ids]（只列出用户已启用的源），选择由 [PageSourcePref] 持久化且两页共用。
 * 数据通过各源自己实现的扩展点取得：[ComicSource.recommendSections]（推荐分区）、
 * [ComicSource.filterGroups] / [ComicSource.filterList]（分类筛选与分页）、
 * [ComicSource.resolvePathWord]（推荐条目进详情前的标识换算）。
 *
 * 图源没有原生推荐接口时，界面不再额外标注说明小字（1.4.9 起删除推荐页的说明文案，
 * 1.6.0 起分类页的来源说明条同样移除）；拿不到的能力一律不伪造。
 * 两个页面每次进入都实时联网拉取（不使用缓存快照），页内切源会丢弃旧源的会话数据防串源。
 */

/** 分类页每页条数兜底值（各源以其 [ComicSource.categoryPageSize] 为准） */
private const val CATEGORY_PAGE_SIZE = 30

/** 分类页结果区在网格中的固定下标（前两个为整行区块：筛选维度 / 结果标题） */
private const val RESULT_HEADER_INDEX = 1

/**
 * 两页可切换的图源：只保留白名单内且用户已启用的源（未勾选的源不进列表），
 * 顺序跟随「图源管理」页的拖动排序结果（即 [SourceStore.enabled] 的顺序）。
 */
private fun pageSources(context: Context, allowedIds: List<String>): List<ComicSource> {
    val allow = allowedIds.toSet()
    return SourceStore.enabled(context).filter { it.id in allow }
}

/** 当前选中图源；选择项已不可用时退回列表第一个，避免页面无源可用 */
private fun pickSource(available: List<ComicSource>, wanted: String): ComicSource? =
    available.firstOrNull { it.id == wanted } ?: available.firstOrNull()

/** 切换控件的选项（图源 id → 显示名），顺序即外部给出的展示顺序 */
private fun sourceOptionsOf(available: List<ComicSource>): List<Pair<String, String>> =
    available.map { it.id to it.displayName }

// ------------------------------------------------------------------ 推荐页

/** 「推荐」页：按选中图源的推荐分区展示（分区 + 横滑条目），每次进入实时联网拉取、页内可切源 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecommendScreen(
    onOpenComic: (ComicSource, String) -> Unit,
    /** 失败页的登录入口：跳到该图源的登录窗口 */
    onOpenLogin: (String) -> Unit = {}
) {
    val context = LocalContext.current
    // 竖版分区每排卡片数：折叠屏展开 4 本、非展开 3 本（判定统一走 FoldableLayout）
    val columnsPerRow = rememberCoverGridColumns()
    val revision = SourceStore.revision
    // 先同步本地记住的选择（只读偏好、不写状态，可在组合期安全调用）
    remember(context) { PageSourcePref.initial(context) }
    val available = remember(revision) { pageSources(context, PageSourcePref.ids) }
    val source = pickSource(available, PageSourcePref.current)
    val scope = rememberCoroutineScope()

    var reload by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    // 下拉刷新指示器：只在已有内容时跟随整页刷新；首次加载 / 切源（无内容）由内容区中央 LoadingBox 表示，
    // 两者互斥，保证任何时刻页面上只出现一个加载转圈
    var pullRefreshing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    // 从详情页返回时直接复用上次的分区数据，避免列表被清空导致滚动位置丢失
    var sections by remember { mutableStateOf(RecommendPageSession.sections) }
    var opening by remember { mutableStateOf(false) }
    // 每个分区「换一批」的进度与已换批次数（按分区 id 记录，互不影响）
    var swapping by remember { mutableStateOf<Int?>(null) }
    var swapBatch by remember { mutableStateOf<Map<Int, Int>>(emptyMap()) }
    // 分区收起状态，key = "源 id:分区 id"；离开页面时写进 RecommendPageSession，返回后维持原样
    val collapsedSections = remember {
        mutableStateMapOf<String, Boolean>().apply {
            RecommendPageSession.collapsedKeys.forEach { put(it, true) }
        }
    }

    // 本地记住的源已被取消勾选时，把选择落到当前可用列表的第一个（避免下次重新勾选又跳回旧源）
    LaunchedEffect(available) {
        if (available.isNotEmpty() && available.none { it.id == PageSourcePref.current }) {
            PageSourcePref.set(context, available.first().id)
        }
    }

    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = RecommendPageSession.scrollIndex,
        initialFirstVisibleItemScrollOffset = RecommendPageSession.scrollOffset
    )
    // 离开推荐页（点封面进详情）时记录滚动位置，返回时还原
    DisposableEffect(Unit) {
        onDispose {
            RecommendPageSession.scrollIndex = listState.firstVisibleItemIndex
            RecommendPageSession.scrollOffset = listState.firstVisibleItemScrollOffset
            RecommendPageSession.sections = sections
            RecommendPageSession.collapsedKeys = collapsedSections
                .filterValues { it }
                .keys
                .toMutableSet()
        }
    }

    // 每次进入页面都重新拉取（无缓存快照）；换源后 source?.id 变化同样触发重拉；
    // 手动刷新（右上角按钮 / 下拉）通过 reload 自增触发，网络层已强制回源，不会命中磁盘缓存
    LaunchedEffect(source?.id, reload) {
        val src = source ?: return@LaunchedEffect
        loading = true
        // 有内容才用顶部下拉指示器（页面已有内容时不遮挡内容）；无内容则走中央 LoadingBox
        pullRefreshing = sections.isNotEmpty()
        error = null
        try {
            runCatching { src.recommendSections() }
                .onSuccess { fresh ->
                    sections = fresh
                    if (fresh.isEmpty()) error = "推荐接口没有返回内容"
                    // 整页刷新后各分区的换批进度归零
                    swapBatch = emptyMap()
                }
                .onFailure { error = friendlyMessage(it) }
        } finally {
            // 协程被取消也要复位，否则刷新按钮会一直处于禁用状态
            loading = false
            pullRefreshing = false
        }
    }

    fun switchSource(id: String) {
        if (id == source?.id) return
        PageSourcePref.set(context, id)
        // 换源即换数据：旧源的分区与滚动位置不再复用，两页的会话一起清，避免串源
        sections = emptyList()
        error = null
        swapBatch = emptyMap()
        swapping = null
        RecommendPageSession.sections = emptyList()
        RecommendPageSession.scrollIndex = 0
        RecommendPageSession.scrollOffset = 0
    }

    // 分区「换一批」：只替换被点击的分区，其余分区与整页滚动位置都不动
    fun swapSection(section: RecommendSection) {
        val src = source ?: return
        // 仅「近期必看」这类运营位分区支持换批（与官方 App 一致），其余分区不提供该行为
        if (!section.swappable) return
        if (swapping != null) return
        swapping = section.id
        val batch = swapBatch[section.id] ?: 1
        scope.launch {
            try {
                val next = runCatching { src.recommendSectionNext(section, batch) }.getOrNull()
                if (next == null || next.items.isEmpty()) {
                    Toast.makeText(context, "「${section.title}」暂无更多内容", Toast.LENGTH_SHORT).show()
                } else {
                    sections = RecommendSwap.apply(sections, section.id, next)
                    swapBatch = swapBatch + (section.id to batch + 1)
                }
            } finally {
                swapping = null
            }
        }
    }

    fun open(item: RecommendItem) {
        val src = source ?: return
        if (opening) return
        opening = true
        scope.launch {
            // 推荐条目可能只有站点内标识，进详情前换算成详情页标识，保证与搜索 / 收藏同一身份
            val pathWord = runCatching { src.resolvePathWord(item.id) }.getOrNull()
            opening = false
            if (pathWord.isNullOrBlank()) {
                Toast.makeText(context, "《${item.title}》暂时打不开（未取到详情标识）", Toast.LENGTH_SHORT).show()
            } else {
                onOpenComic(src, pathWord)
            }
        }
    }

    // 横滑分区（BANNER / STRIP / wide）的行滚动状态缓存：点书后要把这本书精确横滑到最左边，
    // 需要从点击处拿到该行的 LazyListState，所以在组合该行时登记到这张表里
    val rowScrollStates = remember { mutableMapOf<Int, LazyListState>() }

    // 推荐页 LazyColumn 里「某一排」的下标：每个分区贡献 标题 1 项 +（未收起时）横滑 1 项或竖版每排各 1 项 + 间隔 1 项，
    // 与下面 LazyColumn 的渲染规则完全一致，收起/展开、换一批之后都算得对
    fun rowItemIndexOf(section: RecommendSection, entryIndex: Int): Int? {
        var index = 0
        for (s in sections) {
            val collapsed = collapsedSections["${source?.id}:${s.id}"] == true
            val vertical = s.style == RecommendStyle.VERTICAL && !s.wide
            if (s.id == section.id) {
                if (collapsed) return null
                return if (vertical) index + 1 + entryIndex / columnsPerRow else index + 1
            }
            index += 1
            if (!collapsed) {
                index += if (vertical) {
                    (BlockedWords.filterRecommends(s.items).size + columnsPerRow - 1) / columnsPerRow
                } else {
                    1
                }
            }
            index += 1
        }
        return null
    }

    // 点书进详情时先把这本书所在的那一排顶到列表第一排：竖版分区滚到对应一行，
    // 横滑分区滚到该分区那一行、并把这本书横滑到最左边
    fun focusOpenedRow(section: RecommendSection, entryIndex: Int) {
        val target = rowItemIndexOf(section, entryIndex) ?: return
        val vertical = section.style == RecommendStyle.VERTICAL && !section.wide
        val rowState = rowScrollStates[section.id]
        scope.launch {
            listState.animateScrollToItem(target)
            if (!vertical) rowState?.animateScrollToItem(entryIndex)
        }
    }

    val currentError = error
    // 向下划动一段距离后显示右下角「回到顶部」按钮
    val showBackToTop by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex > 2 || listState.firstVisibleItemScrollOffset > 400
        }
    }
    // 回顶进行中先隐藏按钮：避免按钮淡出动画和列表滚动在同一批帧里抢主线程造成掉帧
    var scrollingToTop by remember { mutableStateOf(false) }

    // 下拉刷新：整页可下拉，与右上角刷新按钮走同一套重新拉取逻辑；指示器只在有内容时出现（与 LoadingBox 互斥）
    PullToRefreshBox(
        isRefreshing = pullRefreshing,
        onRefresh = { reload++ },
        modifier = Modifier.fillMaxSize()
    ) {
    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize()) {
        PageHeader(
            title = "推荐",
            sourceOptions = sourceOptionsOf(available),
            currentSourceId = source?.id.orEmpty(),
            onPickSource = { switchSource(it) },
            busy = loading,
            onRefresh = { reload++ }
        )
        when {
            source == null -> StateHint(
                title = "没有可用的图源",
                detail = "本页可切换的图源都没有启用。请到「我的 → 图源」勾选后再回到本页重试",
                actionText = "重新检查",
                onAction = { SourceStore.bumpRevision() },
                modifier = Modifier.weight(1f)
            )

            sections.isEmpty() && loading -> LoadingBox(Modifier.weight(1f))

            sections.isEmpty() && currentError != null -> SourceFailureHint(
                sourceId = source?.id,
                error = currentError,
                onRetry = { reload++ },
                onOpenLogin = onOpenLogin,
                modifier = Modifier.weight(1f)
            )

            else -> LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(bottom = 110.dp)
            ) {
                sections.forEach { section ->
                    val shownItems = BlockedWords.filterRecommends(section.items)
                    val collapseKey = "${source?.id}:${section.id}"
                    val collapsed = collapsedSections[collapseKey] == true
                    // 竖版分区按「每排 3 本 / 折叠屏展开 4 本」拆成独立 item：
                    // 这样点书进详情后可以把那一排直接顶到第一排（整段 Column 里做不到按行定位）
                    val vertical = section.style == RecommendStyle.VERTICAL && !section.wide
                    item(key = "title-${section.id}") {
                        SectionHeader(
                            section = section,
                            swapping = swapping == section.id,
                            collapsed = collapsed,
                            onToggleCollapse = {
                                if (collapsed) collapsedSections.remove(collapseKey)
                                else collapsedSections[collapseKey] = true
                            },
                            onSwap = { swapSection(section) }
                        )
                    }
                    // 收起的分区只留标题行，条目 item 不再渲染（不占位、不参与滚动）
                    if (!collapsed && vertical) {
                        shownItems.chunked(columnsPerRow).forEachIndexed { rowIndex, rowItems ->
                            item(key = "row-${section.id}-$rowIndex") {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    rowItems.forEachIndexed { column, entry ->
                                        RecommendVerticalCard(
                                            item = entry,
                                            modifier = Modifier.weight(1f),
                                            onClick = {
                                                focusOpenedRow(section, rowIndex * columnsPerRow + column)
                                                open(entry)
                                            }
                                        )
                                    }
                                    // 末行不足一行时补占位，避免剩余卡片被拉宽
                                    repeat(columnsPerRow - rowItems.size) {
                                        Spacer(Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }
                    // 大图 / 横条类分区（BANNER / STRIP / wide）保持单行横滑：
                    // 改用 LazyRow 是为了点书后能把这本书精确横滑到最左边（Row + horizontalScroll 只能按像素估算）
                    if (!collapsed && !vertical) {
                        item(key = "row-${section.id}") {
                            val rowState = rememberRecommendRowState(
                                cache = rowScrollStates,
                                sectionId = section.id,
                                batch = swapBatch[section.id]
                            )
                            LazyRow(
                                state = rowState,
                                modifier = Modifier.fillMaxWidth(),
                                contentPadding = PaddingValues(horizontal = 14.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                itemsIndexed(shownItems) { index, entry ->
                                    val openHere: () -> Unit = {
                                        focusOpenedRow(section, index)
                                        open(entry)
                                    }
                                    when {
                                        // 官方主页「精选推荐」：约 2:1 横幅大图，图上叠运营文案
                                        section.style == RecommendStyle.BANNER ->
                                            RecommendBannerCard(entry, openHere)

                                        // 官方主页「专题」：200×80 横条小图；本软件无专题页，条目不可点击
                                        section.style == RecommendStyle.STRIP ->
                                            RecommendStripCard(entry, openHere)

                                        else -> RecommendWideCard(entry, openHere)
                                    }
                                }
                            }
                        }
                    }
                    item(key = "gap-${section.id}") {
                        Spacer(Modifier.height(if (collapsed) 10.dp else 18.dp))
                    }
                }
                if (currentError != null) {
                    item(key = "error") {
                        Text(
                            text = "刷新失败：$currentError",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                        )
                    }
                }
            }
        }
    }
    // 该图源必须登录才能用：屏幕正中给一个直接跳转该图源登录窗口的入口
    LoginRequiredPrompt(
        sourceId = source?.id,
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
                        listState.smoothScrollToTop()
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
    }
    }

    if (opening) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0x33000000)),
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator()
        }
    }
}

/**
 * 取（或新建）某个横滑分区的行滚动状态，并登记到 [cache]：
 * 点书进详情时要把这本书横滑到最左边，需要从点击处拿到该行的状态，所以在组合该行时登记。
 * 「换一批」后按新批次重建状态，位置回到开头（与此前 ScrollState 的行为一致）。
 */
@Composable
private fun rememberRecommendRowState(
    cache: MutableMap<Int, LazyListState>,
    sectionId: Int,
    batch: Int?
): LazyListState = remember(sectionId, batch) {
    LazyListState().also { cache[sectionId] = it }
}

/**
 * 分区标题行：标题 + 条目数 + 右侧「换一批」（仅 [RecommendSection.swappable] 分区显示，只换本分区）
 * 与「收起/展开」（收起后本分区条目不再占位，只留标题行）。
 */
@Composable
private fun SectionHeader(
    section: RecommendSection,
    swapping: Boolean,
    collapsed: Boolean,
    onToggleCollapse: () -> Unit,
    onSwap: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (section.banner.isNotBlank()) {
            val icon = rememberRemoteImage(section.banner)
            if (icon != null) {
                Image(
                    bitmap = icon,
                    contentDescription = null,
                    modifier = Modifier
                        .size(18.dp)
                        .clip(RoundedCornerShape(4.dp)),
                    contentScale = ContentScale.Crop
                )
                Spacer(Modifier.width(8.dp))
            }
        }
        Text(
            text = section.title,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            // 标题占满剩余宽度（超出省略），让右侧「换一批 / 收起」始终贴齐行尾
            modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            // 专题是运营栏目（横条图），按「个」计数；其余分区是作品，按「部」计数
            text = "${section.items.size} ${if (section.style == RecommendStyle.STRIP) "个" else "部"}",
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        // 换一批只对运营位分区（如「近期必看」）开放，与官方 App 的入口范围一致
        if (section.swappable) {
            SwapButton(swapping = swapping, onClick = onSwap)
            Spacer(Modifier.width(8.dp))
        }
        CollapseButton(collapsed = collapsed, onClick = onToggleCollapse)
    }
}

/** 分区「收起/展开」按钮：收起后只保留标题行，条目区域不再占位 */
@Composable
private fun CollapseButton(collapsed: Boolean, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        modifier = Modifier.clickable { onClick() }
    ) {
        Row(
            modifier = Modifier.padding(start = 9.dp, end = 8.dp, top = 5.dp, bottom = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (collapsed) "展开" else "收起",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Icon(
                imageVector = if (collapsed) Icons.Filled.KeyboardArrowDown else Icons.Filled.KeyboardArrowUp,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(15.dp)
            )
        }
    }
}

/** 分区「换一批」按钮：换的过程中显示小转圈并禁止重复点击 */
@Composable
private fun SwapButton(swapping: Boolean, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = Rdw.Card,
        modifier = Modifier.clickable(enabled = !swapping) { onClick() }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (swapping) {
                CircularProgressIndicator(modifier = Modifier.size(12.dp), strokeWidth = 2.dp)
            } else {
                Icon(
                    imageVector = Icons.Filled.Refresh,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(13.dp)
                )
            }
            Spacer(Modifier.width(4.dp))
            Text(
                text = if (swapping) "换批中" else "换一批",
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

/**
 * 竖版条目卡（封面 3:4，与官方 App 分区条目一致）；[RecommendItem.clickable] 为 false 时不绑点击。
 * 宽度由调用方通过 [modifier] 决定（每排 3 个时传 weight(1f) 等宽平分，不再写死 104dp）。
 */
@Composable
private fun RecommendVerticalCard(
    item: RecommendItem,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Column(
        modifier = modifier
            .then(if (item.clickable) Modifier.clickable { onClick() } else Modifier)
    ) {
        RemoteCover(
            cover = item.cover,
            title = item.title,
            ratio = 3f / 4f,
            modifier = Modifier.fillMaxWidth()
        )
        // v2.0.29：书名行高收到与字号相等并关闭字体内边距，再套 trimInkBottom（复用 RdwStyle.kt 既有实现），
        // 把书名占位高度裁到「首行基线 + 墨迹下伸量」，让下方绿条贴住字形墨迹底部而不是行盒底部
        Text(
            text = item.title,
            style = MaterialTheme.typography.bodyMedium.copy(
                platformStyle = PlatformTextStyle(includeFontPadding = false)
            ),
            fontSize = 12.sp,
            lineHeight = 12.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .padding(top = 5.dp)
                .trimInkBottom(item.title, 12f)
        )
        // 书名与作者名（或最新章节）之间：横向绿色装饰条，靠左、宽度为本卡内容宽 70%（与书架页同一实现）
        // v2.0.29：上下 padding 归零，与书名文字块零间隙直接接触（本体仍 2dp 高、70% 宽、Rdw.Green）
        RdwFluidDecorBar(
            fraction = 0.7f,
            modifier = Modifier.padding(top = 0.dp, bottom = 0.dp)
        )
        if (item.subtitle.isNotBlank()) {
            Text(
                text = item.subtitle,
                fontSize = 11.sp,
                lineHeight = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** 横幅条目卡（大图分区封面为 750×480，标题压在底部渐变上）；不可点击条目只展示不绑点击 */
@Composable
private fun RecommendWideCard(item: RecommendItem, onClick: () -> Unit) {
    RemoteCover(
        cover = item.cover,
        title = item.title,
        ratio = 750f / 480f,
        modifier = Modifier
            .width(232.dp)
            .then(if (item.clickable) Modifier.clickable { onClick() } else Modifier)
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000))))
                .padding(horizontal = 10.dp, vertical = 8.dp)
        ) {
            Text(
                text = item.title,
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (item.subtitle.isNotBlank()) {
                Text(
                    text = item.subtitle,
                    color = Color(0xCCFFFFFF),
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
        }
    }
}

/**
 * 精选推荐卡（官方主页横幅位，接口图约 2:1）：大图 + 底部渐变，渐变上压运营文案（brief）与漫画名。
 * 与 [RecommendWideCard] 的区别是宽高比与文案来源不同：这里文案是运营写的 brief，不是作者名。
 */
@Composable
private fun RecommendBannerCard(item: RecommendItem, onClick: () -> Unit) {
    Box(modifier = Modifier.width(268.dp)) {
        RemoteCover(
            cover = item.cover,
            title = item.title,
            ratio = 2f / 1f,
            modifier = Modifier
                .fillMaxWidth()
                .then(if (item.clickable) Modifier.clickable { onClick() } else Modifier)
        ) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xD9000000))))
                    .padding(horizontal = 10.dp, vertical = 8.dp)
            ) {
                // 运营文案优先（官方主页横幅主文案即 brief）；为空时退回漫画名
                val headline = item.subtitle.ifBlank { item.title }
                Text(
                    text = headline,
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (item.subtitle.isNotBlank() && item.title.isNotBlank()) {
                    Text(
                        text = "《${item.title}》",
                        color = Color(0xCCFFFFFF),
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            }
        }
    }
}

/**
 * 专题卡（官方主页专题位，接口图 200×80）：横条小图 + 底部渐变，渐变上压专题标题。
 * 本软件没有专题页，故条目 [RecommendItem.clickable] 为 false，不绑点击、无点击波纹、点击不弹报错。
 */
@Composable
private fun RecommendStripCard(item: RecommendItem, onClick: () -> Unit) {
    RemoteCover(
        cover = item.cover,
        title = item.title,
        ratio = 200f / 80f,
        modifier = Modifier
            .width(168.dp)
            .then(if (item.clickable) Modifier.clickable { onClick() } else Modifier)
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000))))
                .padding(horizontal = 8.dp, vertical = 5.dp)
        ) {
            Text(
                text = item.title,
                color = Color.White,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

// ------------------------------------------------------------------ 分类页

/** 「分类」页：按选中图源的筛选维度与结果展示（筛选维度 + 结果网格），每次进入实时联网拉取、页内可切源 */
@Composable
fun CategoryScreen(
    onOpenComic: (ComicSource, String) -> Unit,
    /** 失败页的登录入口：跳到该图源的登录窗口 */
    onOpenLogin: (String) -> Unit = {}
) {
    val context = LocalContext.current
    // 结果网格列数：折叠屏展开 4 本、非展开 3 本（判定统一走 FoldableLayout）
    val columnsPerRow = rememberCoverGridColumns()
    val revision = SourceStore.revision
    // 先同步本地记住的选择（只读偏好、不写状态，可在组合期安全调用）
    remember(context) { PageSourcePref.initialCategory(context) }
    val available = remember(revision) { pageSources(context, PageSourcePref.categoryIds) }
    val source = pickSource(available, PageSourcePref.currentCategory)
    val gridState = rememberLazyGridState(
        initialFirstVisibleItemIndex = CategoryPageSession.scrollIndex,
        initialFirstVisibleItemScrollOffset = CategoryPageSession.scrollOffset
    )

    var reload by remember { mutableIntStateOf(0) }
    // 从详情页返回时复用上次的筛选维度与结果，避免列表被截断、滚动位置丢失
    var groups by remember { mutableStateOf(CategoryPageSession.groups) }
    var metaLoading by remember { mutableStateOf(false) }
    var metaError by remember { mutableStateOf<String?>(null) }

    var query by remember { mutableStateOf(CategoryPageSession.query) }
    var page by remember { mutableIntStateOf(CategoryPageSession.page) }
    var tick by remember { mutableIntStateOf(0) }
    var comics by remember { mutableStateOf(CategoryPageSession.comics) }
    var total by remember { mutableIntStateOf(CategoryPageSession.total) }
    var lastPageCount by remember { mutableIntStateOf(0) }
    var listLoading by remember { mutableStateOf(false) }
    var listError by remember { mutableStateOf<String?>(null) }
    var scrolledOnce by remember { mutableStateOf(false) }

    // 分类图块版式（哔咔类站点）：带封面的分类入口宫格，点一个分类只看这一个分类的作品
    var entries by remember { mutableStateOf<List<CategoryEntry>>(emptyList()) }
    var entryLoading by remember { mutableStateOf(false) }
    var entryError by remember { mutableStateOf<String?>(null) }

    // 本地记住的源已被取消勾选时，把选择落到当前可用列表的第一个（避免下次重新勾选又跳回旧源）
    LaunchedEffect(available) {
        if (available.isNotEmpty() && available.none { it.id == PageSourcePref.currentCategory }) {
            PageSourcePref.setCategory(context, available.first().id)
        }
    }

    // 离开分类页（点封面进详情）时记录滚动位置与当前筛选进度
    DisposableEffect(Unit) {
        onDispose {
            CategoryPageSession.scrollIndex = gridState.firstVisibleItemIndex
            CategoryPageSession.scrollOffset = gridState.firstVisibleItemScrollOffset
            CategoryPageSession.groups = groups
            CategoryPageSession.query = query
            CategoryPageSession.page = page
            CategoryPageSession.comics = comics
            CategoryPageSession.total = total
        }
    }

    // 筛选维度：每次进入页面实时拉取；换源后重新拉该源的维度
    LaunchedEffect(source?.id, reload) {
        val src = source ?: return@LaunchedEffect
        metaLoading = true
        metaError = null
        entries = emptyList()
        entryError = null
        try {
            if (src.categoryTileStyle) {
                // 图块版式：分类入口自带封面，取不到就如实报错，不编造分类
                entryLoading = true
                entryError = runCatching { entries = src.categoryEntries() }.exceptionOrNull()
                    ?.let { friendlyMessage(it) }
                entryLoading = false
            } else {
                groups = src.filterGroups()
            }
        } catch (c: kotlinx.coroutines.CancellationException) {
            // 切分类 / 换源会让旧的 LaunchedEffect 被取消，这不是错误，别把取消信息显示给用户
            throw c
        } catch (t: Throwable) {
            metaError = friendlyMessage(t)
        }
        metaLoading = false
    }

    // 图块版式：当前分类不在新图源的分类里（含首次进入 cate=0）时落到第一个分类
    LaunchedEffect(entries, source?.id) {
        val src = source ?: return@LaunchedEffect
        if (!src.categoryTileStyle || entries.isEmpty()) return@LaunchedEffect
        if (entries.none { it.tagId == query.cate }) {
            query = query.copy(cate = entries.first().tagId)
            page = 1
            comics = emptyList()
            total = 0
            lastPageCount = 0
            listError = null
        }
    }

    // 结果列表：随筛选条件与页码实时拉取（page=1 覆盖，翻页追加）
    LaunchedEffect(source?.id, query, page, tick) {
        val src = source ?: return@LaunchedEffect
        listLoading = true
        listError = null
        try {
            val result = src.filterList(query, page, src.categoryPageSize)
            total = result.total
            lastPageCount = result.comics.size
            comics = if (page <= 1) {
                result.comics
            } else {
                (comics + result.comics).distinctBy { "${it.sourceId}/${it.pathWord}" }
            }
        } catch (c: kotlinx.coroutines.CancellationException) {
            throw c
        } catch (t: Throwable) {
            listError = friendlyMessage(t)
        }
        listLoading = false
    }

    // 切换筛选条件：回到第一页，并把结果区滚到可视范围
    fun applyTag(groupId: Int, tagId: Int) {
        val src = source ?: return
        val next = src.filterTagOf(groupId, tagId, query)
        if (next == query) return
        query = next
        page = 1
        comics = emptyList()
        total = 0
        lastPageCount = 0
        listError = null
    }

    fun switchSource(id: String) {
        if (id == source?.id) return
        PageSourcePref.setCategory(context, id)
        // 换源即换数据：旧源的筛选维度 / 结果 / 分页进度全部丢弃，两页的会话一起清，避免串源
        groups = emptyList()
        entries = emptyList()
        entryError = null
        metaError = null
        query = FilterQuery()
        page = 1
        comics = emptyList()
        total = 0
        lastPageCount = 0
        listError = null
        CategoryPageSession.groups = emptyList()
        CategoryPageSession.query = FilterQuery()
        CategoryPageSession.page = 1
        CategoryPageSession.comics = emptyList()
        CategoryPageSession.total = 0
        CategoryPageSession.scrollIndex = 0
        CategoryPageSession.scrollOffset = 0
    }

    // 图块版式：点分类图块只看这一个分类的作品（单维分类列表，与再漫画的多维筛选不同）
    fun pickCategory(entry: CategoryEntry) {
        if (query.cate == entry.tagId) return
        query = query.copy(cate = entry.tagId)
        page = 1
        comics = emptyList()
        total = 0
        lastPageCount = 0
        listError = null
    }

    // 图块版式：切换排序（新到旧 / 旧到新 / 最多爱心 等）
    fun pickSort(index: Int) {
        val src = source ?: return
        val next = src.categorySortTagOf(index, query)
        if (next == query) return
        query = next
        page = 1
        comics = emptyList()
        total = 0
        lastPageCount = 0
        listError = null
    }

    LaunchedEffect(query) {
        // 图块版式下不自动滚动，让用户仍能看到分类图块与当前选中的分类
        if (source?.categoryTileStyle == true) return@LaunchedEffect
        if (scrolledOnce) gridState.animateScrollToItem(RESULT_HEADER_INDEX) else scrolledOnce = true
    }

    fun openComic(comic: OnlineComic) {
        val src = source ?: return
        // 分类结果本身已带 comic_py，直接跳本软件详情页
        onOpenComic(src, comic.pathWord)
    }

    val currentMetaError = metaError
    val currentListError = listError
    val tileStyle = source?.categoryTileStyle == true
    val scope = rememberCoroutineScope()
    // 向下划动一段距离后显示右下角「回到顶部」按钮
    val showBackToTop by remember {
        derivedStateOf {
            gridState.firstVisibleItemIndex > 2 || gridState.firstVisibleItemScrollOffset > 400
        }
    }
    // 回顶进行中先隐藏按钮：避免按钮淡出动画和列表滚动在同一批帧里抢主线程造成掉帧
    var scrollingToTop by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize()) {
        PageHeader(
            title = "分类",
            sourceOptions = sourceOptionsOf(available),
            currentSourceId = source?.id.orEmpty(),
            onPickSource = { switchSource(it) },
            busy = metaLoading || listLoading,
            onRefresh = {
                reload++
                tick++
            }
        )
        when {
            source == null -> StateHint(
                title = "没有可用的图源",
                detail = "本页可切换的图源都没有启用。请到「我的 → 图源」勾选后再回到本页重试",
                actionText = "重新检查",
                onAction = { SourceStore.bumpRevision() },
                modifier = Modifier.weight(1f)
            )

            groups.isEmpty() && metaLoading -> LoadingBox(Modifier.weight(1f))

            groups.isEmpty() && currentMetaError != null -> SourceFailureHint(
                sourceId = source?.id,
                error = currentMetaError,
                onRetry = { reload++ },
                onOpenLogin = onOpenLogin,
                modifier = Modifier.weight(1f)
            )

            // 图块版式：分类入口还在取（离屏取数较慢，单独给加载与失败态）
            tileStyle && entries.isEmpty() && entryLoading -> LoadingBox(Modifier.weight(1f))

            tileStyle && entries.isEmpty() && entryError != null -> SourceFailureHint(
                sourceId = source?.id,
                error = entryError,
                title = "分类加载失败",
                onRetry = { reload++ },
                onOpenLogin = onOpenLogin,
                modifier = Modifier.weight(1f)
            )

            else -> LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Fixed(columnsPerRow),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 110.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item(key = "filters", span = { GridItemSpan(maxLineSpan) }) {
                    if (tileStyle) {
                        Column(Modifier.fillMaxWidth()) {
                            CategoryTileGrid(entries, query.cate) { pickCategory(it) }
                            val sorts = source?.categorySortOptions.orEmpty()
                            if (sorts.isNotEmpty()) {
                                CategorySortBar(
                                    options = sorts,
                                    selected = source?.categorySortOf(query) ?: 0
                                ) { pickSort(it) }
                            }
                            val notice = source?.categoryNotice.orEmpty()
                            if (notice.isNotBlank()) {
                                Text(
                                    text = notice,
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(bottom = 6.dp)
                                )
                            }
                        }
                    } else {
                        FilterPanel(groups, query, source) { groupId, tagId -> applyTag(groupId, tagId) }
                    }
                }
                item(key = "result-title", span = { GridItemSpan(maxLineSpan) }) {
                    ResultHeader(total, listLoading)
                }

                BlockedWords.filter(comics).forEach { comic ->
                    item(key = "comic-${comic.sourceId}/${comic.pathWord}") {
                        OnlineComicCard(
                            comic = comic,
                            onClick = {
                                // 进详情前把这本书所在的那一排顶到列表第一排：
                                // 双页分屏时左栏要保持「当前打开的书就在第一排」
                                scope.launch {
                                    gridState.scrollVisibleKeyToFirstRow("comic-${comic.sourceId}/${comic.pathWord}")
                                }
                                openComic(comic)
                            }
                        )
                    }
                }

                // 有总数时按总数判断；无总数（部分网页源不返回）时按「上一页是否满页」判断
                val pageSize = source?.categoryPageSize ?: CATEGORY_PAGE_SIZE
                val hasMore = if (total > 0) comics.size < total
                else lastPageCount > 0 && lastPageCount >= pageSize

                if (currentListError != null) {
                    item(key = "list-error", span = { GridItemSpan(maxLineSpan) }) {
                        InlineError(currentListError) { tick++ }
                    }
                } else if (comics.isEmpty() && !listLoading) {
                    item(key = "list-empty", span = { GridItemSpan(maxLineSpan) }) {
                        if (tileStyle) {
                            InlineHint("该分类下暂时没有作品", "换一个分类图块试试")
                        } else {
                            InlineHint("没有符合条件的作品", "换个分类或筛选条件试试")
                        }
                    }
                } else if (comics.isNotEmpty() && hasMore) {
                    item(key = "list-more", span = { GridItemSpan(maxLineSpan) }) {
                        PillButton(
                            text = if (listLoading) "加载中…" else if (total > 0) {
                                "加载更多（已显示 ${comics.size} / $total）"
                            } else {
                                "加载更多（已显示 ${comics.size} 部）"
                            },
                            enabled = !listLoading
                        ) { page += 1 }
                    }
                } else if (comics.isNotEmpty()) {
                    item(key = "list-end", span = { GridItemSpan(maxLineSpan) }) {
                        InlineHint(
                            "已全部加载",
                            if (total > 0) "共 ${comics.size} 部" else "该图源不提供总数，已显示 ${comics.size} 部"
                        )
                    }
                }
            }
        }
    }
    // 该图源必须登录才能用：屏幕正中给一个直接跳转该图源登录窗口的入口
    LoginRequiredPrompt(
        sourceId = source?.id,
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
    }
}

/**
 * 分类图块宫格（哔咔类站点的分类页版式）。
 *
 * 与再漫画的多维筛选面板不同：这里给的是站点自己的分类入口（带封面），
 * 点一个图块就只看这一个分类的作品，选中项描边高亮。
 */
@Composable
private fun CategoryTileGrid(
    entries: List<CategoryEntry>,
    selectedId: Int,
    onPick: (CategoryEntry) -> Unit
) {
    if (entries.isEmpty()) return
    Column(Modifier.fillMaxWidth()) {
        BlockTitle("分类")
        // 分类项改为单行横向滑动，右侧未显示的项滑出可见
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(end = 6.dp)
        ) {
            items(entries, key = { it.tagId }) { entry ->
                CategoryTile(
                    entry = entry,
                    selected = entry.tagId == selectedId,
                    modifier = Modifier.width(104.dp)
                ) { onPick(entry) }
            }
        }
        Spacer(Modifier.height(10.dp))
    }
}

/** 单个分类图块：封面 + 底部标题；选中时加主色描边，整块可点 */
@Composable
private fun CategoryTile(
    entry: CategoryEntry,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(10.dp)
    val bitmap = rememberRemoteImage(entry.cover)
    Box(
        modifier = modifier
            .aspectRatio(1.45f)
            .clip(shape)
            .background(Rdw.Card)
            .then(
                if (selected) {
                    Modifier.border(1.dp, Rdw.Green, shape)
                } else {
                    Modifier
                }
            )
            .clickable(onClick = onClick)
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = entry.title,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        } else {
            Text(
                text = entry.title.take(1),
                color = Rdw.Gray,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.Center)
            )
        }
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(22.dp)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000))))
        )
        Text(
            text = entry.title,
            color = Color.White,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 6.dp, vertical = 4.dp)
        )
    }
}

/** 分类图块版式的排序栏（新到旧 / 最多爱心 等，单选） */
@Composable
private fun CategorySortBar(
    options: List<String>,
    selected: Int,
    onPick: (Int) -> Unit
) {
    if (options.isEmpty()) return
    Column(Modifier.fillMaxWidth()) {
        BlockTitle("排序")
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            options.forEachIndexed { index, label ->
                TagChip(label, selected = index == selected) { onPick(index) }
            }
        }
    }
}

/** 筛选维度面板（维度与选项由选中图源提供，可横向滑动） */
@Composable
private fun FilterPanel(
    groups: List<FilterGroup>,
    query: FilterQuery,
    source: ComicSource,
    onPick: (Int, Int) -> Unit
) {
    if (groups.isEmpty()) return
    Column(Modifier.fillMaxWidth()) {
        groups.forEach { group ->
            BlockTitle(group.title)
            // 定稿稿件：分类选项为单行胶囊，可向右滑动看剩余项；选中项绿描边绿字，未选中浅卡底墨字
            val entries = listOf(0 to "全部") + group.tags.map { it.id to it.name }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                entries.forEach { item ->
                    val selected = source.filterValueOf(group.id, query) == item.first
                    TagChip(item.second, selected) { onPick(group.id, item.first) }
                }
            }
            Spacer(Modifier.height(4.dp))
        }
        Spacer(Modifier.height(6.dp))
    }
}

/** 「分类」维度的图块宫格：3 列，底卡 + 首字 + 选中绿描边，与稿件分类区版式一致 */
@Composable
private fun TagTileGrid(
    group: FilterGroup,
    query: FilterQuery,
    source: ComicSource,
    onPick: (Int, Int) -> Unit
) {
    val entries = listOf(0 to "全部") + group.tags.map { it.id to it.name }
    val palette = listOf(
        Rdw.SixOrange, Rdw.SixBlue, Rdw.SixPurple,
        Rdw.SixRed, Rdw.SixTeal, Rdw.SixOchre
    )
    Column(Modifier.fillMaxWidth()) {
        entries.chunked(3).forEach { row ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                row.forEachIndexed { idx, pair ->
                    val (id, name) = pair
                    val selected = source.filterValueOf(group.id, query) == id
                    val tint = palette[idx % palette.size]
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .clip(RectangleShape)
                            .background(tint)
                            .then(
                                if (selected) Modifier.border(2.dp, Color.White, RectangleShape)
                                else Modifier
                            )
                            .clickable { onPick(group.id, id) },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = name,
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        Spacer(Modifier.height(4.dp))
    }
}

/** 稿件筛选单元格：等宽铺满一列，选中实心绿底白字 */
/** 分类页横向滑动的筛选项芯片：胶囊形，选中绿底白字，未选浅底细描边 */
@Composable
private fun FilterChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .height(34.dp)
            .clip(RoundedCornerShape(17.dp))
            .background(if (selected) Rdw.Green else Rdw.Card)
            .border(
                1.dp,
                if (selected) Rdw.Green else Rdw.Line,
                RoundedCornerShape(17.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            fontSize = 13.sp,
            maxLines = 1,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            color = if (selected) Color.White else Rdw.Ink
        )
    }
}

@Composable
private fun FilterCell(
    text: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .height(42.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) Rdw.Green else Rdw.Card)
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            fontSize = 13.sp,
            maxLines = 1,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            color = if (selected) Color.White else Rdw.Ink
        )
    }
}

@Composable
private fun TagChip(text: String, selected: Boolean, onClick: () -> Unit) {
    // 稿件筛选/排序芯片：圆角胶囊，选中态只用绿描边与绿字
    // v2.0.27：纵向压窄，默认 38dp → 29dp（约 -24%）；横向内边距 12dp 与全圆角风格不变
    RdwChip(text = text, selected = selected, onClick = onClick, chipHeight = 29.dp)
}

@Composable
private fun ResultHeader(total: Int, loading: Boolean) {
    // 分区标题与书架页统一：去掉左侧竖条，标题在上、绿色横条在下，绿条靠左占 70%
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp, bottom = 2.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "作品列表",
                fontSize = Rdw.SectionSize,
                fontWeight = FontWeight.Bold,
                color = Rdw.Ink
            )
            if (total > 0) {
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "共 $total 部",
                    fontSize = Rdw.SubSize,
                    color = Rdw.Gray
                )
            }
            Spacer(Modifier.weight(1f))
            if (loading) {
                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
            }
        }
        RdwFluidDecorBar(
            fraction = 0.7f,
            modifier = Modifier.padding(top = 4.dp)
        )
    }
}

// ------------------------------------------------------------------ 通用小组件

@Composable
private fun BlockTitle(text: String) {
    // 与书架页分组名一致：分组名在上、绿色横条在下，绿条靠左、长度为该行内容宽 70%
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp)
    ) {
        Text(
            text = text,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = Rdw.Ink
        )
        RdwFluidDecorBar(
            fraction = 0.7f,
            modifier = Modifier.padding(top = 3.dp)
        )
    }
}

@Composable
private fun LoadingBox(modifier: Modifier = Modifier) {
    Box(modifier = modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
    }
}

@Composable
private fun InlineHint(title: String, detail: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(title, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(4.dp))
        Text(
            text = detail,
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun InlineError(message: String, onRetry: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(message, fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
        Spacer(Modifier.height(10.dp))
        PillButton("重试", enabled = true, onClick = onRetry)
    }
}

@Composable
private fun PillButton(text: String, enabled: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    Surface(
        shape = shape,
        color = Color.Transparent,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
            .border(1.dp, Rdw.Line, shape)
            .clickable(enabled = enabled) { onClick() }
    ) {
        Text(
            text = text,
            color = if (enabled) Rdw.Ink else Rdw.LGray,
            fontSize = 13.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 10.dp)
        )
    }
}

/** 页头：标题 + 图源切换控件（紧贴标题文字右侧，两个页面同一位置同一组件）+ 刷新按钮 */
@Composable
private fun PageHeader(
    title: String,
    sourceOptions: List<Pair<String, String>>,
    currentSourceId: String,
    onPickSource: (String) -> Unit,
    busy: Boolean,
    onRefresh: () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        // 顶栏只保留 GJ COMIC 字标；图源切换与刷新按用户要求下移到页面标题行右端
        RdwTopBar(trailing = {})
        // 页面标题行：标题文字与下方内容左对齐（去掉前置竖条与缩进），图源切换 + 刷新（右端）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = 14.dp,
                    end = 14.dp,
                    top = 2.dp,
                    bottom = 8.dp
                ),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                color = Rdw.Ink
            )
            Spacer(Modifier.weight(1f))
            // 图源切换：不足两个可用源时无可切换项，不显示控件
            if (sourceOptions.size > 1) {
                SourceSwitcher(sourceOptions, currentSourceId, onPickSource)
                Spacer(Modifier.width(8.dp))
            }
            // 加载转圈统一放到内容区，标题行只留刷新入口
            IconButton(
                onClick = onRefresh,
                enabled = !busy,
                modifier = Modifier.size(30.dp)
            ) {
                Icon(
                    Icons.Filled.Refresh,
                    contentDescription = "刷新",
                    tint = Rdw.Ink,
                    modifier = Modifier.size(19.dp)
                )
            }
        }
    }
}


/**
 * 封面（可指定宽高比，加载中显示渐变占位，[overlay] 用于叠加标题等信息）。
 * 与 [com.gcomic.app.ui.components.OnlineCover] 的区别：宽高比可变，供横幅卡与方图块使用。
 */
@Composable
private fun RemoteCover(
    cover: String?,
    title: String,
    ratio: Float,
    modifier: Modifier = Modifier,
    overlay: (@Composable BoxScope.() -> Unit)? = null
) {
    val bitmap = rememberRemoteImage(cover)
    Box(
        modifier = modifier
            .aspectRatio(ratio)
            .clip(RoundedCornerShape(10.dp))
            .background(Brush.verticalGradient(listOf(Color(0xFF0E9A4C), Color(0xFF0B7A3C))))
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = title,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        } else {
            Text(
                text = title.take(1),
                color = Color.White,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.Center)
            )
        }
        overlay?.invoke(this)
    }
}
