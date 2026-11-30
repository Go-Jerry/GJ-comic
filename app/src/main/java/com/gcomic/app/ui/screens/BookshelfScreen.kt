@file:OptIn(ExperimentalFoundationApi::class)

package com.gcomic.app.ui.screens

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.core.content.ContextCompat
import com.gcomic.app.data.BlockedWords
import com.gcomic.app.data.Comic
import com.gcomic.app.data.CacheManager
import com.gcomic.app.data.EpubSource
import com.gcomic.app.data.Favorites
import com.gcomic.app.data.GroupStore
import com.gcomic.app.data.History
import com.gcomic.app.data.HistoryItem
import com.gcomic.app.data.LocalSource
import com.gcomic.app.data.ReadingProgress
import com.gcomic.app.data.ReadingRecords
import com.gcomic.app.data.ReaderSettingsStore
import com.gcomic.app.data.ShelfOrder
import com.gcomic.app.data.UpdateChecker
import com.gcomic.app.data.online.OnlineComic
import com.gcomic.app.ui.NavBarState
import com.gcomic.app.ui.components.BackToTopButton
import com.gcomic.app.ui.components.ComicCard
import com.gcomic.app.ui.components.ComicCover
import com.gcomic.app.ui.components.InfoDot
import com.gcomic.app.ui.components.OnlineComicCard
import com.gcomic.app.ui.components.SelectionLayer
import com.gcomic.app.ui.components.rememberCoverGridColumns
import com.gcomic.app.ui.components.RdwDecorBar
import com.gcomic.app.ui.components.RdwFluidDecorBar
import com.gcomic.app.ui.components.smoothScrollToTop
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.gcomic.app.ui.components.Rdw
import com.gcomic.app.ui.components.RdwTopBar
import com.gcomic.app.ui.components.trimInkBottom
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.ui.graphics.Brush

// 标签页索引：与 ShelfTabRow 的展示顺序一致（历史 / 收藏 / 最近更新）
private const val TAB_HISTORY = 0
private const val TAB_SHELF = 1
private const val TAB_RECENT_UPDATE = 2

private fun requiredPermissions(): Array<String> =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        arrayOf(Manifest.permission.READ_MEDIA_IMAGES)
    } else {
        arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }

private fun hasReadPermission(context: Context): Boolean =
    requiredPermissions().all {
        ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
    }

/** 多选选中集合用的 key：在线收藏 */
private fun onlineKey(comic: OnlineComic) = ShelfOrder.ONLINE_PREFIX + comic.key

/** 多选选中集合用的 key：阅读历史 */
private fun historyKey(item: HistoryItem) = "history:${item.key}"

private fun toggleSelection(selected: MutableList<String>, key: String) {
    if (!selected.remove(key)) selected.add(key)
}

/**
 * 最近阅读过的书排到最前（按最后阅读时间倒序），没读过的书保持原有顺序排在其后。
 *
 * @param readTimes 书籍 key -> 最后阅读时间（来自 `ReadingProgress.readTimes`），没有记录的书不在其中
 */
private fun <T> recentsFirst(
    items: List<T>,
    readTimes: Map<String, Long>,
    keyOf: (T) -> String
): List<T> {
    if (items.isEmpty() || readTimes.isEmpty()) return items
    val (read, unread) = items.partition { readTimes.containsKey(keyOf(it)) }
    if (read.isEmpty()) return items
    return read.sortedByDescending { readTimes[keyOf(it)] ?: 0L } + unread
}

/** 导入来源的显示名（目录取末段名称）*/
private fun rootLabel(root: String): String =
    runCatching { Uri.decode(root).trimEnd('/').substringAfterLast('/') }.getOrDefault(root)

/** 阅读时间：刚刚 / N 分钟前 / N 小时前 / N 天前 / MM-dd HH:mm */
private fun readTime(ts: Long): String {
    if (ts <= 0L) return ""
    val diff = System.currentTimeMillis() - ts
    return when {
        diff < 60_000L -> "刚刚"
        diff < 3_600_000L -> "${diff / 60_000L} 分钟前"
        diff < 86_400_000L -> "${diff / 3_600_000L} 小时前"
        diff < 7 * 86_400_000L -> "${diff / 86_400_000L} 天前"
        else -> SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(ts))
    }
}

/**
 * 书架分段标题：绿竖条 + 20sp 加粗标题 + 数量 + 收起/展开箭头。
 * 点击整行切换分段收起态（稿件：分组标题可收起）。
 */
private fun LazyGridScope.shelfSectionHeader(
    title: String,
    count: Int,
    collapsed: Boolean,
    onToggle: () -> Unit
) {
    item(key = "section:$title", span = { GridItemSpan(maxLineSpan) }) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggle)
                .padding(top = 14.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .width(Rdw.BarW)
                    .height(Rdw.BarH)
                    .background(Rdw.Green)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = title,
                fontSize = Rdw.SectionSize,
                fontWeight = FontWeight.Bold,
                color = Rdw.Ink,
                maxLines = 1
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "$count",
                fontSize = Rdw.SubSize,
                color = Rdw.Gray,
                modifier = Modifier.weight(1f),
                maxLines = 1
            )
            Icon(
                imageVector = if (collapsed) Icons.Filled.KeyboardArrowDown
                else Icons.Filled.KeyboardArrowUp,
                contentDescription = if (collapsed) "展开$title" else "收起$title",
                tint = Rdw.Gray,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

/** 分段之间的分隔：上下留白 + 8dp 浅灰圆角隔断条，让「历史 / 收藏 / 最近更新」三段各自独立成栏*/
@Composable
private fun SectionDivider() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 18.dp, bottom = 10.dp)
            .height(8.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(Rdw.Card)
    )
}

private fun LazyGridScope.emptyHint(text: String) {
    item(span = { GridItemSpan(maxLineSpan) }) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.fillMaxWidth().padding(top = 10.dp)
        ) {
            Text(
                text = text,
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(16.dp)
            )
        }
    }
}

@Composable
private fun PermissionHint(onGrant: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 10.dp)
            .clickable { onGrant() }
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("需要「图片和视频」读取权限", fontSize = 14.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.width(6.dp))
                InfoDot("授权后即可扫描手机里的漫画文件夹")
                Spacer(Modifier.weight(1f))
                Text(
                    "去授权",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

/** 历史记录卡片：封面 + 标题 + 章节 + 阅读时间 */
@Composable
private fun HistoryCard(
    item: HistoryItem,
    selectionMode: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column {
            Box {
                ComicCover(item.cover.ifBlank { null }, item.title)
                // 封面底部渐变蒙版：下缘压暗，并叠加封面内白色章节小字
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            Brush.verticalGradient(
                                0.55f to Color.Transparent,
                                1f to Color(0x8A000000)
                            )
                        ),
                    contentAlignment = Alignment.BottomStart
                ) {
                    if (item.chapterTitle.isNotBlank()) {
                        Text(
                            text = item.chapterTitle,
                            fontSize = 8.sp,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(start = 6.dp, end = 6.dp, bottom = 6.dp)
                        )
                    }
                }
                SelectionLayer(
                    selectionMode = selectionMode,
                    selected = selected,
                    modifier = Modifier.matchParentSize()
                )
            }
            // 书名：稿件为封面下方黑色单行字，左侧无任何绿色装饰
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    // v2.0.27：书名上距归零，与在线卡同口径
                    .padding(top = 0.dp, start = 2.dp, end = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = item.title.ifBlank { "未知漫画" },
                    style = MaterialTheme.typography.bodyMedium.copy(
                        // v2.0.28：与在线卡同口径，关闭字体内边距
                        platformStyle = PlatformTextStyle(includeFontPadding = false)
                    ),
                    // 书名统一取推荐页基准：12sp / Medium；行高收到与字号相等
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    lineHeight = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    // v2.0.28：与在线卡同一裁剪量，绿条紧贴字形墨迹底部
                    modifier = Modifier
                        .weight(1f)
                        .trimInkBottom(item.title.ifBlank { "未知漫画" }, 12f)
                )
            }
            // 书名与章节时间之间的横向绿色装饰条：与在线卡同一实现、同一间距
            // v2.0.27：上距归零，与书名文字块零间隙直接接触（本体仍 2dp 高）
            RdwFluidDecorBar(
                modifier = Modifier.padding(top = 0.dp, bottom = 0.dp, start = 2.dp),
                fraction = 0.7f
            )
            Text(
                text = item.chapterTitle.ifBlank { "已阅读" },
                style = MaterialTheme.typography.labelSmall,
                // 与在线卡作者名同一行高口径（labelSmall 默认 16sp 行高）
                lineHeight = 14.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 2.dp, end = 2.dp, bottom = 1.dp)
            )
        }
    }
}

/**
 * 书架：本地漫画 + 在线收藏（可分组）+ 阅读历史，支持长按多选删除
 *
 * @param initialTab 首帧展示的页签（分屏左栏重建时用来还原用户所在的 历史 / 最近更新 页）
 * @param onTabChange 页签切换回调，宿主据此记住用户所在页，供分屏左栏还原
 */
@Composable
fun BookshelfScreen(
    onComicClick: (Comic) -> Unit,
    onOnlineComicClick: (OnlineComic) -> Unit,
    onHistoryClick: (HistoryItem) -> Unit,
    initialTab: Int = TAB_SHELF,
    onTabChange: (Int) -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val gridState = rememberLazyGridState()
    // 书架封面网格列数：折叠屏展开 4 本、非展开 3 本（判定统一走 FoldableLayout）
    val columnsPerRow = rememberCoverGridColumns()
    // 向下划动一段距离后显示右下角「回到顶部」按钮
    val showBackToTop by remember {
        derivedStateOf {
            gridState.firstVisibleItemIndex > 2 || gridState.firstVisibleItemScrollOffset > 400
        }
    }
    // 回顶进行中先隐藏按钮：避免按钮淡出动画和列表滚动在同一批帧里抢主线程造成掉帧
    var scrollingToTop by remember { mutableStateOf(false) }
    var refreshTick by remember { mutableStateOf(0) }
    var checkingUpdates by remember { mutableStateOf(false) }

    /** 批量检查更新的结果：超时 / 有书籍检查失败时非空，据此弹出提示并列出书名 */
    var scanReport by remember { mutableStateOf<UpdateChecker.ScanReport?>(null) }
    var permissionTick by remember { mutableStateOf(0) }
    var showImportDialog by remember { mutableStateOf(false) }
    var zipImporting by remember { mutableStateOf(false) }
    var epubImporting by remember { mutableStateOf(false) }
    var pendingRemove by remember { mutableStateOf<Pair<String, String>?>(null) }
    // 先用缓存结果立即渲染，扫描放 IO 线程，避免切换页面时在主线程做文件 IO 掉帧
    var comics by remember { mutableStateOf(LocalSource.cachedComics().orEmpty()) }
    var scanning by remember { mutableStateOf(LocalSource.cachedComics() == null) }

    LaunchedEffect(refreshTick) {
        comics = LocalSource.loadComicsAsync(context, force = refreshTick > 0)
        scanning = false
    }

    Favorites.ensureLoaded(context)
    GroupStore.ensureLoaded(context)
    History.ensureLoaded(context)
    ShelfOrder.ensureLoaded(context)
    UpdateChecker.ensureLoaded(context)
    // 「最近更新」标签页的条数上限沿用「最近阅读条数」设置（默认 20 条）
    ReaderSettingsStore.ensureLoaded(context)
    val recentUpdateLimit = ReaderSettingsStore.historyLimit

    // 每天第一次打开书架：自动检查在线收藏的更新状态（有更新则红点 + 置顶）
    LaunchedEffect(Unit) {
        if (UpdateChecker.checkedToday(context)) return@LaunchedEffect
        checkingUpdates = true
        val updated = runCatching { UpdateChecker.checkDaily(context) }.getOrDefault(0)
        checkingUpdates = false
        if (updated > 0) {
            Toast.makeText(context, "有 ${updated} 本收藏更新了", Toast.LENGTH_SHORT).show()
        }
    }

    // 手动拖拽排序保存后 +1，用于触发书架按新顺序重排
    var orderTick by remember { mutableStateOf(0) }

    val favorites = Favorites.items
    val history = History.items
    val groups = GroupStore.groups
    val hasPermission = remember(permissionTick) { hasReadPermission(context) }
    val importedDirs = remember(refreshTick) { LocalSource.importedRoots(context) }
    val importedZips = remember(refreshTick) { LocalSource.importedZips(context) }
    val importedEpubs = remember(refreshTick) { EpubSource.importedEpubs(context) }
    // 每天首次打开时检查出的「有更新」收藏：红点 + 排最前
    val updatedKeys = UpdateChecker.updatedKeys
    // 阅读进度里的「最后阅读时间」：书架据此把最近读过的书排到最前
    val readTimes = ReadingProgress.readTimes(context)
    val orderedComics = recentsFirst(
        ShelfOrder.apply(ShelfOrder.localOrder, comics) { "local:${it.id}" },
        readTimes
    ) { it.id }
    // 在线收藏两层排序（.4.5 规则）：
    //   ① 当前仍有「更新」状态：按因更新置顶列表的先后，列表外的按原顺序补在其后
    //   ② 其余收藏：「最近阅读 / 刚刚取消有更新状态 / 最近收藏」三类同等级，
    //      按各自最后一次操作时间倒序（越近越靠前）；没有任何操作时间的收藏按原顺序排在最后
    // 最后一次操作时间 = ShelfOrder.onlineLastOps（新收藏 / 取消更新时打点）
    //   与 ReadingProgress.readTimes（阅读事件）按 key 取较大值合并，阅读因此不必逐页打点。
    val baseFavorites = with(orderTick) {
        ShelfOrder.apply(ShelfOrder.onlineOrder, favorites) { onlineKey(it) }
    }
    val lastOps = ShelfOrder.mergedOps(readTimes)
    val orderedFavorites = ShelfOrder.orderOnline(
        pinned = ShelfOrder.onlinePinned,
        updated = updatedKeys,
        base = baseFavorites,
        lastOps = lastOps,
        // v2.5.20：已清更新标识但仍需留在原位的收藏，位置与「有更新」时完全一致
        hold = ShelfOrder.onlineHold
    ) { it.key }.concat()
    // 「最近更新」：按检查到更新的时间倒序，条数与「最近阅读条数」设置一致
    val updateTimes = UpdateChecker.updateTimes
    val recentUpdated = favorites
        .mapNotNull { comic -> updateTimes[comic.key]?.let { comic to it } }
        .sortedByDescending { it.second }
        .take(recentUpdateLimit)
        .map { it.first }

    // 书架同页三段（继续阅读 / 本地收藏 / 最近更新）各自的折叠状态
    var historyCollapsed by remember { mutableStateOf(false) }
    var favoritesCollapsed by remember { mutableStateOf(false) }
    var updatesCollapsed by remember { mutableStateOf(false) }
// 三段改为三个独立标签页：0 历史 / 1 收藏 / 2 最近更新
// 默认停在「收藏」（标签顺序已改为 收藏 / 历史 / 最近更新）
    // 页签：分屏左栏重建时用路由带回来的 initialTab 还原（历史 / 收藏 / 最近更新）
    var shelfTab by rememberSaveable { mutableStateOf(initialTab) }
// 分组折叠状态存在 GroupStore 里（非 Compose 状态），用版本号强制重建列表
var groupTick by remember { mutableStateOf(0) }
    var selectionMode by remember { mutableStateOf(false) }
    val selected = remember { mutableStateListOf<String>() }
    var showGroupManager by remember { mutableStateOf(false) }
    // 「更多」菜单：多选 / 分组管理 / 导入 / 搜索
    var showMoreMenu by remember { mutableStateOf(false) }
    var showMoveDialog by remember { mutableStateOf(false) }
    var showSortDialog by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    // 多选模式的「更多」菜单：多选 / 「清空所选书籍阅读记录」确认框
    var showSelectionMenu by remember { mutableStateOf(false) }
    var confirmClearRecords by remember { mutableStateOf(false) }

    // 书架搜索
    var searchActive by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val keyword = if (searchActive) query.trim() else ""
    val visibleComics = if (keyword.isEmpty()) {
        orderedComics
    } else {
        orderedComics.filter {
            it.title.contains(keyword, ignoreCase = true) ||
                it.author.contains(keyword, ignoreCase = true)
        }
    }
    val visibleFavorites = if (keyword.isEmpty()) {
        orderedFavorites
    } else {
        orderedFavorites.filter {
            it.title.contains(keyword, ignoreCase = true) ||
                it.author.contains(keyword, ignoreCase = true)
        }
    }
    val visibleHistory = if (keyword.isEmpty()) {
        history
    } else {
        history.filter {
            it.title.contains(keyword, ignoreCase = true) ||
                it.chapterTitle.contains(keyword, ignoreCase = true)
        }
    }
    val visibleRecentUpdated = if (keyword.isEmpty()) {
        recentUpdated
    } else {
        recentUpdated.filter {
            it.title.contains(keyword, ignoreCase = true) ||
                it.author.contains(keyword, ignoreCase = true)
        }
    }
    val noResult = keyword.isNotEmpty() &&
        visibleComics.isEmpty() && visibleFavorites.isEmpty() && visibleHistory.isEmpty() &&
        visibleRecentUpdated.isEmpty()

    // 当前页内容不足以滚动（空态、条目少于半屏）时，请求底导强制展开，
    // 需求要求不可上下划动的页面不隐藏导航栏，避免沿用上一页面滚动收起的状态。
    LaunchedEffect(
        shelfTab,
        keyword,
        visibleFavorites.size,
        visibleRecentUpdated.size,
        visibleComics.size,
        favoritesCollapsed,
        updatesCollapsed
    ) {
        // 等待一帧完成布局后再判断可滚动性
        kotlinx.coroutines.delay(80)
        if (!gridState.canScrollForward && !gridState.canScrollBackward) {
            NavBarState.requestExpand()
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        permissionTick++
        refreshTick++
    }

    // 「导入」：用系统文件选择器挑选漫画目录，授权持久化，之后旧扫描自动带上
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            val added = LocalSource.addImportedRoot(context, uri)
            Toast.makeText(
                context,
                if (added) "已导入，正在刷新书架" else "该目录已在书架中",
                Toast.LENGTH_SHORT
            ).show()
            refreshTick++
        }
    }

    // 「导入压缩包」：选择 zip / cbz，解压到应用内部存储后并入书架
    val zipImportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val name = LocalSource.displayNameOf(context, uri).orEmpty()
        if (!LocalSource.isZipName(name)) {
            Toast.makeText(context, "暂只支持 zip / cbz 压缩包", Toast.LENGTH_SHORT).show()
            return@rememberLauncherForActivityResult
        }
        zipImporting = true
        scope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) { LocalSource.importZip(context, uri, name) }
            }
            zipImporting = false
            result.onSuccess { count ->
                Toast.makeText(context, "已导入「$name」，识别出 $count 本漫画", Toast.LENGTH_SHORT).show()
                refreshTick++
            }.onFailure { error ->
                Toast.makeText(
                    context,
                    "导入失败：${error.message ?: "无法读取压缩包"}",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    // 「导入电子书」：选择 .epub，解包并解析章节（正文提取为纯文本）后并入书架
    val epubImportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val name = LocalSource.displayNameOf(context, uri).orEmpty()
        if (!EpubSource.isEpubName(name)) {
            Toast.makeText(context, "请选择 .epub 格式的电子书", Toast.LENGTH_SHORT).show()
            return@rememberLauncherForActivityResult
        }
        epubImporting = true
        scope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) { EpubSource.importEpub(context, uri, name) }
            }
            epubImporting = false
            result.onSuccess { info ->
                Toast.makeText(
                    context,
                    "已导入《${info.title}》，共 ${info.chapterCount} 章",
                    Toast.LENGTH_SHORT
                ).show()
                refreshTick++
            }.onFailure { error ->
                Toast.makeText(
                    context,
                    "导入失败：${error.message ?: "无法解析该 epub 文件"}",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    fun exitSelection() {
        selectionMode = false
        selected.clear()
    }

    // 多选状态下返回键只退出多选，不离开书架页（否则会一路退出 App）
    BackHandler(enabled = selectionMode) { exitSelection() }

    fun startSelection(key: String) {
        selected.clear()
        selected.add(key)
        selectionMode = true
    }

    fun deleteSelected() {
        val keys = selected.toList()
        val onlineKeys = keys.filter { it.startsWith("online:") }.map { it.removePrefix("online:") }
        val historyKeys = keys.filter { it.startsWith("history:") }.map { it.removePrefix("history:") }
        var handled = 0
        // 历史页：只删阅读记录，绝不动收藏
        if (historyKeys.isNotEmpty()) {
            History.remove(historyKeys)
            handled += historyKeys.size
        }
        if (onlineKeys.isNotEmpty()) {
            if (shelfTab == TAB_RECENT_UPDATE) {
                // 最近更新页：只清「有更新」标记与最近更新时间线，收藏保持不动
                UpdateChecker.clearUpdateMarks(context, onlineKeys)
                handled += onlineKeys.size
            } else {
                // 收藏页：删除即取消收藏
                Favorites.removeAll(context, onlineKeys)
                GroupStore.forget(keys.filter { it.startsWith("online:") })
                handled += onlineKeys.size
            }
        }
        Toast.makeText(context, "已删除 $handled 项", Toast.LENGTH_SHORT).show()
        exitSelection()
    }

    /**
     * 清空所选书籍的阅读记录：阅读进度、已读标记 + 阅读历史条目。
     * 只清记录，不删除收藏、不删除已下载章节、不动本地漫画文件。
     */
    fun clearSelectedRecords() {
        // 选中 key 形如 "online:<key>" / "history:<key>"，去掉前缀即为书籍 key
        val keys = selected.map { it.substringAfter(":") }.distinct()
        val cleared = ReadingRecords.clearAll(context, keys)
        Toast.makeText(
            context,
            if (cleared > 0) "已清空 ${cleared} 本书的阅读记录" else "所选书籍暂无阅读记录",
            Toast.LENGTH_SHORT
        ).show()
        exitSelection()
    }

    /** 刷新：本地漫画重新扫描，并检查所有在线收藏的更新状态 */
    fun checkUpdates() {
        if (checkingUpdates) return
        checkingUpdates = true
        refreshTick++
        scope.launch {
            val report = runCatching { UpdateChecker.checkAllReport(context) }.getOrNull()
            checkingUpdates = false
            if (report == null) {
                Toast.makeText(context, "检查失败，请稍后重试", Toast.LENGTH_SHORT).show()
                return@launch
            }
            // 全部检查成功：沿用原有轻提示；有失败 / 超时则弹窗列出书名
            if (report.failedTitles.isEmpty() && !report.timedOut) {
                Toast.makeText(
                    context,
                    if (report.updatedCount > 0) "检查完成，${report.updatedCount} 本有更新" else "检查完成，暂无更新",
                    Toast.LENGTH_SHORT
                ).show()
            } else {
                scanReport = report
            }
        }
    }

    // 多选模式下的长按拖拽排序（仅在书架平铺视图生效）：
    //   dragOrder 为拖动过程中的实时顺序（key 形如 online:<来源>:<标识>），松手后写入 ShelfOrder
    var dragKey by remember { mutableStateOf<String?>(null) }
    var dragDelta by remember { mutableStateOf(Offset.Zero) }
    var dragOrder by remember { mutableStateOf<List<String>?>(null) }
    val cellBounds = remember { mutableStateMapOf<String, Rect>() }
    // 拖动过程中的实时顺序（松手后归一，避免与排序规则打架）
    val displayedFavorites = dragOrder?.let { order ->
        ShelfOrder.apply(order, visibleFavorites) { onlineKey(it) }
    } ?: visibleFavorites

    // 书架内的在线收藏卡片（分组 / 平铺 / 最近更新共用）
    val onlineCell: @Composable (OnlineComic) -> Unit = { comic ->
        val cellKey = onlineKey(comic)
        // 分组展开 / 搜索过滤时禁用拖拽，避免顺序在不同分组间串位
        val dragEnabled = selectionMode && shelfTab == TAB_SHELF &&
            keyword.isEmpty() && !GroupStore.shouldShowGroups
        val dragging = dragKey == cellKey
        Box(
            modifier = Modifier
                .onGloballyPositioned { cellBounds[cellKey] = it.boundsInRoot() }
                .zIndex(if (dragging) 2f else 0f)
                .graphicsLayer {
                    if (dragging) {
                        translationX = dragDelta.x
                        translationY = dragDelta.y
                        scaleX = 1.04f
                        scaleY = 1.04f
                        alpha = 0.92f
                    }
                }
                .then(
                    if (!dragEnabled) Modifier else Modifier.pointerInput(cellKey) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = {
                                dragKey = cellKey
                                dragDelta = Offset.Zero
                                dragOrder = visibleFavorites.map { onlineKey(it) }
                            },
                            onDrag = { change, delta ->
                                change.consume()
                                dragDelta += delta
                                val work = dragOrder ?: return@detectDragGesturesAfterLongPress
                                val origin = cellBounds[cellKey] ?: return@detectDragGesturesAfterLongPress
                                // 用「拖动中卡片的中心点」命中其他卡片边界，命中即把卡片插入目标位置
                                val center = Offset(
                                    origin.center.x + dragDelta.x,
                                    origin.center.y + dragDelta.y
                                )
                                val targetKey = cellBounds.entries.firstOrNull { entry ->
                                    entry.key != cellKey && entry.value.contains(center)
                                }?.key
                                if (targetKey != null) {
                                    val from = work.indexOf(cellKey)
                                    val to = work.indexOf(targetKey)
                                    if (from >= 0 && to >= 0 && from != to) {
                                        dragOrder = work.toMutableList().apply { add(to, removeAt(from)) }
                                    }
                                }
                            },
                            onDragEnd = {
                                dragOrder?.let { order ->
                                    ShelfOrder.saveOnlineOrder(context, order)
                                    // 手动顺序优先：清空「因更新置顶」列表，避免下次检查到更新前顺序被覆盖
                                    ShelfOrder.clearOnlinePinned(context)
                                    orderTick++
                                    Toast.makeText(context, "书架顺序已保存", Toast.LENGTH_SHORT).show()
                                }
                                dragKey = null
                                dragDelta = Offset.Zero
                                dragOrder = null
                            },
                            onDragCancel = {
                                dragKey = null
                                dragDelta = Offset.Zero
                                dragOrder = null
                            }
                        )
                    }
                )
        ) {
            OnlineComicCard(
                comic = comic,
                onClick = {
                    if (selectionMode) {
                        toggleSelection(selected, onlineKey(comic))
                    } else {
                        // 更新状态由详情页在展示后清除，这里只负责跳转
                        // 进详情前把这本书顶到第一排：双页分屏时左栏要保持「当前打开的书就在第一排」
                        scope.launch { gridState.scrollVisibleKeyToFirstRow(onlineKey(comic)) }
                        onOnlineComicClick(comic)
                    }
                },
                onLongClick = {
                    // 收藏 / 最近更新都支持长按进入多选（历史条目由 HistoryCard 自己处理）
                    if (!selectionMode) startSelection(onlineKey(comic))
                },
                selectionMode = selectionMode,
                selected = selected.contains(onlineKey(comic)),
                hasUpdate = comic.key in updatedKeys,
                // 封面下方两行：观看至（阅读进度章节）/ 更新至（扫描缓存的最新章节）
                watchedChapter = ReadingProgress.get(context, comic.key)?.chapterTitle,
                latestChapter = UpdateChecker.latestChapterOf(comic),
                coverBucket = CacheManager.Bucket.COVER,
                // 书架封面用稿件 198×24 直角绿条「新」，替代红描边角标
                shelfNewTag = true
            )
        }
    }

    Box(Modifier.fillMaxSize()) {
    // 顶栏灰底打底：外层 Column 带 16dp 左右内边距，仅靠顶栏自身的背景会在屏幕两侧留白边，
    // 这里先铺一条整屏宽的浅灰底（高度与顶栏一致），让最上方的灰色区域横向铺满
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .align(Alignment.TopCenter)
            .height(40.dp)
            .background(Rdw.TopBar)
    )
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
    ) {
        // 顶栏：稿件 y=60–140px，左侧 GJ COMIC 字标，右侧沿用原有入口（检查更新 / 更多）
        // 本页外层已有 16dp 水平内边距，字标用差值 4dp 补齐，使五页字标统一落在距屏幕左 20dp
        RdwTopBar(startInset = Rdw.PageMargin - 16.dp, trailing = {
            // 刷新：检查所有书籍的更新状态（本地重新扫描 + 在线收藏检查更新）
            IconButton(onClick = { checkUpdates() }, modifier = Modifier.size(40.dp), enabled = !checkingUpdates) {
                if (checkingUpdates) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp
                    )
                } else {
                    Icon(Icons.Outlined.Refresh, contentDescription = "检查所有书籍更新")
                }
            }
            // 多选 / 分组管理 / 导入 / 搜索整合为「更多」菜单（三个点图标）
            // 三个标签页都保留菜单：非书架页只显示「搜索」，避免入口缺失
            run {
                Box {
                    IconButton(onClick = { showMoreMenu = true }, modifier = Modifier.size(40.dp)) {
                        Icon(Icons.Outlined.MoreVert, contentDescription = "更多")
                    }
                    DropdownMenu(
                        expanded = showMoreMenu,
                        onDismissRequest = { showMoreMenu = false }
                    ) {
                        val canMultiSelect = when (shelfTab) {
                            TAB_SHELF -> favorites.isNotEmpty() || comics.isNotEmpty()
                            TAB_RECENT_UPDATE -> recentUpdated.isNotEmpty()
                            else -> history.isNotEmpty()
                        }
                        if (canMultiSelect) {
                            DropdownMenuItem(
                                text = { Text("多选") },
                                leadingIcon = {
                                    Icon(Icons.Outlined.Checklist, contentDescription = null)
                                },
                                onClick = {
                                    showMoreMenu = false
                                    selected.clear()
                                    selectionMode = true
                                }
                            )
                        }
                        if (shelfTab == TAB_SHELF) {
                            DropdownMenuItem(
                                text = { Text("分组管理") },
                                leadingIcon = {
                                    Icon(Icons.Outlined.FolderOpen, contentDescription = null)
                                },
                                onClick = {
                                    showMoreMenu = false
                                    showGroupManager = true
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("导入本地漫画") },
                                leadingIcon = {
                                    Icon(
                                        Icons.AutoMirrored.Filled.DriveFileMove,
                                        contentDescription = null
                                    )
                                },
                                onClick = {
                                    showMoreMenu = false
                                    showImportDialog = true
                                }
                            )
                        }
                        // 「清除更新状态」：一键清掉所有收藏的「有更新」红点与最近更新时间线
                        if (shelfTab == TAB_SHELF || shelfTab == TAB_RECENT_UPDATE) {
                            DropdownMenuItem(
                                text = { Text("清除更新状态") },
                                leadingIcon = {
                                    Icon(Icons.Outlined.DoneAll, contentDescription = null)
                                },
                                enabled = updatedKeys.isNotEmpty(),
                                onClick = {
                                    showMoreMenu = false
                                    val cleared = UpdateChecker.clearAllUpdates(context)
                                    Toast.makeText(
                                        context,
                                        if (cleared > 0) "已清除 $cleared 本书封面上的更新标识（位置与最近更新均未改变）"
                                        else "当前没有书籍处于有更新状态",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            )
                        }
                        DropdownMenuItem(
                            text = { Text(if (searchActive) "关闭搜索" else "搜索") },
                            leadingIcon = {
                                Icon(
                                    imageVector = if (searchActive) Icons.Outlined.Close
                                    else Icons.Outlined.Search,
                                    contentDescription = null
                                )
                            },
                            onClick = {
                                showMoreMenu = false
                                searchActive = !searchActive
                                if (!searchActive) query = ""
                            }
                        )
                    }
                }
            }
        })

        // 多选栏：仅多选时占用独立一行，非多选时书架内容紧贴顶栏（整体上移约 40dp）
        if (selectionMode) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (selectionMode) {
                IconButton(onClick = { exitSelection() }) {
                    Icon(Icons.Filled.Close, contentDescription = "退出多选")
                }
                Text(
                    text = "已选 ${selected.size}",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = {
                    val keys = when (shelfTab) {
                        TAB_SHELF -> favorites.map { onlineKey(it) }
                        TAB_RECENT_UPDATE -> recentUpdated.map { onlineKey(it) }
                        else -> history.map { historyKey(it) }
                    }
                    selected.clear()
                    selected.addAll(keys)
                }) {
                    Text("全选")
                }
                if (shelfTab == TAB_SHELF) {
                    TextButton(
                        onClick = { if (selected.isNotEmpty()) showMoveDialog = true },
                        enabled = selected.isNotEmpty()
                    ) {
                        Text("分组")
                    }
                    TextButton(onClick = { showSortDialog = true }) {
                        Text("排序")
                    }
                }
                // 「清空已选书籍的阅读记录」收进「更多」菜单，避免多选栏按钮过多
                // 历史 / 最近更新页只提供「全选 + 删除」，其余操作收在收藏页
                if (shelfTab == TAB_SHELF) Box {
                    IconButton(onClick = { showSelectionMenu = true }) {
                        Icon(Icons.Outlined.MoreVert, contentDescription = "更多操作")
                    }
                    DropdownMenu(
                        expanded = showSelectionMenu,
                        onDismissRequest = { showSelectionMenu = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("清空阅读记录") },
                            leadingIcon = {
                                Icon(Icons.Filled.DeleteSweep, contentDescription = null)
                            },
                            enabled = selected.isNotEmpty(),
                            onClick = {
                                showSelectionMenu = false
                                confirmClearRecords = true
                            }
                        )
                        if (shelfTab == TAB_SHELF) {
                            DropdownMenuItem(
                                text = { Text("移动到分组") },
                                leadingIcon = {
                                    Icon(Icons.Filled.FolderOpen, contentDescription = null)
                                },
                                enabled = selected.isNotEmpty(),
                                onClick = {
                                    showSelectionMenu = false
                                    showMoveDialog = true
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("书架排序") },
                                leadingIcon = {
                                    Icon(Icons.Filled.SwapVert, contentDescription = null)
                                },
                                onClick = {
                                    showSelectionMenu = false
                                    showSortDialog = true
                                }
                            )
                        }
                    }
                }
                TextButton(
                    onClick = { if (selected.isNotEmpty()) confirmDelete = true },
                    enabled = selected.isNotEmpty()
                ) {
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            }
        }
        }

        if (searchActive) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = {
                    Text(if (shelfTab == TAB_SHELF) "搜索书名 / 作者" else "搜索书名 / 章节名")
                },
                singleLine = true,
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) {
                            Icon(Icons.Outlined.Close, contentDescription = "清空")
                        }
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp)
            )
        }

        // 三段改为三个独立标签页，标签条常驻搜索框下方
        ShelfTabRow(
            selected = shelfTab,
            counts = listOf(
                visibleHistory.size,
                visibleComics.size + visibleFavorites.size,
                visibleRecentUpdated.size
            ),
            onSelect = {
                shelfTab = it
                onTabChange(it)
            }
        )

        LazyVerticalGrid(
            state = gridState,
            columns = GridCells.Fixed(columnsPerRow),
            contentPadding = PaddingValues(top = 2.dp, bottom = 110.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            if (!hasPermission) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    PermissionHint(onGrant = { permissionLauncher.launch(requiredPermissions()) })
                }
            }

            // ---------- 第一段：继续阅读（阅读历史，整行卡片）---------
            if (shelfTab == 0) {
            if (!historyCollapsed) {
                if (visibleHistory.isEmpty()) {
                    emptyHint(
                        if (keyword.isNotEmpty()) "没有找到与「$keyword」匹配的阅读记录"
                        else "还没有阅读记录，读过的漫画会显示在这里"
                    )
                } else {
                    items(
                        items = visibleHistory,
                        key = { historyKey(it) }
                    ) { item ->
                        HistoryCard(
                            item = item,
                            selectionMode = selectionMode,
                            selected = selected.contains(historyKey(item)),
                            onClick = {
                                if (selectionMode) toggleSelection(selected, historyKey(item))
                                else {
                                    // 进详情前把这条记录顶到第一排：双页分屏时左栏要保持「当前打开的书就在第一排」
                                    scope.launch { gridState.scrollVisibleKeyToFirstRow(historyKey(item)) }
                                    onHistoryClick(item)
                                }
                            },
                            onLongClick = {
                                if (!selectionMode) startSelection(historyKey(item))
                            }
                        )
                    }
                }
            }
            }

            // ---------- 标签页 1：收藏（每排 3 个封面，分组可展开/收起）---------
            if (shelfTab == 1) {
            if (!favoritesCollapsed) {
                if (visibleComics.isNotEmpty()) {
                    items(visibleComics, key = { "local:${it.id}" }) { comic ->
                        ComicCard(
                            comic = comic,
                            onClick = {
                                if (selectionMode) {
                                    Toast.makeText(
                                        context,
                                        "本地漫画文件请在文件管理中删除",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                } else {
                                    // 进详情前把这本书顶到第一排：双页分屏时左栏要保持「当前打开的书就在第一排」
                                    scope.launch {
                                        gridState.scrollVisibleKeyToFirstRow("local:${comic.id}")
                                    }
                                    onComicClick(comic)
                                }
                            },
                            onLongClick = {
                                Toast.makeText(
                                    context,
                                    "本地漫画文件请在文件管理中删除",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        )
                    }
                }

                // 在线收藏：分组数 ≥ 2 时才按分组展示（每组可收起），只有默认分组时平铺
                if (GroupStore.shouldShowGroups) {
                    groups.forEach { group ->
                        val groupItems = visibleFavorites.filter {
                            GroupStore.groupOf(onlineKey(it)) == group
                        }
                        if (groupItems.isEmpty() && keyword.isNotEmpty()) return@forEach
                        // 读取 groupTick 让折叠状态变化后能重建列表
                        val collapsed = groupTick >= 0 && keyword.isEmpty() &&
                            GroupStore.isCollapsed(group)
                        item(key = "group:$group", span = { GridItemSpan(maxLineSpan) }) {
                            GroupHeader(
                                name = group,
                                count = groupItems.size,
                                collapsed = collapsed,
                                onToggle = {
                                    GroupStore.toggleCollapsed(group)
                                    groupTick++
                                }
                            )
                        }
                        if (!collapsed) {
                            items(BlockedWords.filter(groupItems), key = { onlineKey(it) }) { comic ->
                                onlineCell(comic)
                            }
                        }
                    }
                } else if (visibleFavorites.isNotEmpty()) {
                    items(BlockedWords.filter(displayedFavorites), key = { onlineKey(it) }) { comic ->
                        onlineCell(comic)
                    }
                }

                if (noResult) {
                    emptyHint("没有找到与「$keyword」匹配的本地漫画或收藏")
                } else if (!scanning && comics.isEmpty() && favorites.isEmpty() && keyword.isEmpty()) {
                    emptyHint("书架还是空的，去「搜索」页搜索并收藏漫画吧")
                }
            }
            }

            // ---------- 标签页 2：最近更新 ----------
            if (shelfTab == 2) {
            if (!updatesCollapsed) {
                if (visibleRecentUpdated.isEmpty()) {
                    emptyHint(
                        if (keyword.isNotEmpty()) "没有找到与「$keyword」匹配的更新"
                        else "暂无更新记录，检查到收藏有新章节后会显示在这里"
                    )
                } else {
                    items(BlockedWords.filter(visibleRecentUpdated), key = { onlineKey(it) }) { comic ->
                        onlineCell(comic)
                    }
                }
            }
            }
        }
    }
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

    if (showGroupManager) {
        var input by remember { mutableStateOf("") }
        var renaming by remember { mutableStateOf<String?>(null) }
        var error by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { showGroupManager = false },
            title = { Text("分组管理") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = input,
                            onValueChange = { input = it; error = null },
                            label = { Text(if (renaming == null) "新建分组" else "重命名为") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(8.dp))
                        Button(onClick = {
                            val err = if (renaming == null) {
                                GroupStore.addGroup(input)
                            } else {
                                GroupStore.renameGroup(renaming!!, input)
                            }
                            if (err == null) {
                                if (renaming != null) renaming = null
                                input = ""
                            }
                            error = err
                        }) {
                            Text(if (renaming == null) "新建" else "保存")
                        }
                    }
                    error?.let {
                        Text(
                            text = it,
                            color = MaterialTheme.colorScheme.error,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    groups.forEachIndexed { index, group ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "$group（${favorites.count { GroupStore.groupOf(onlineKey(it)) == group }}）",
                                fontSize = 14.sp,
                                modifier = Modifier.weight(1f)
                            )
                            // 上移 / 下移：所有分组（含默认分组）都能调整在书架上的显示顺序
                            IconButton(
                                onClick = { GroupStore.moveGroup(group, -1) },
                                enabled = index > 0,
                                modifier = Modifier.size(30.dp)
                            ) {
                                Icon(
                                    Icons.Filled.KeyboardArrowUp,
                                    contentDescription = "上移「$group」",
                                    tint = if (index > 0) MaterialTheme.colorScheme.onSurface
                                    else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.3f)
                                )
                            }
                            IconButton(
                                onClick = { GroupStore.moveGroup(group, 1) },
                                enabled = index < groups.lastIndex,
                                modifier = Modifier.size(30.dp)
                            ) {
                                Icon(
                                    Icons.Filled.KeyboardArrowDown,
                                    contentDescription = "下移「$group」",
                                    tint = if (index < groups.lastIndex) MaterialTheme.colorScheme.onSurface
                                    else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.3f)
                                )
                            }
                            // 所有分组（含默认分组）都可改名，默认分组只禁止删除
                            TextButton(
                                onClick = {
                                    renaming = group
                                    input = group
                                    error = null
                                },
                                contentPadding = PaddingValues(horizontal = 6.dp)
                            ) {
                                Text("改名", fontSize = 13.sp)
                            }
                            if (group != GroupStore.defaultGroup) {
                                TextButton(
                                    onClick = {
                                        GroupStore.removeGroup(group)
                                        if (renaming == group) {
                                            renaming = null
                                            input = ""
                                        }
                                    },
                                    contentPadding = PaddingValues(horizontal = 6.dp)
                                ) {
                                    Text("删除", fontSize = 13.sp)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showGroupManager = false
                    input = ""
                    renaming = null
                    error = null
                }) {
                    Text("完成")
                }
            }
        )
    }

    if (showMoveDialog) {
        AlertDialog(
            onDismissRequest = { showMoveDialog = false },
            title = { Text("移动到分组") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    groups.forEach { group ->
                        Text(
                            text = group,
                            fontSize = 15.sp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    val keys = selected.filter { it.startsWith("online:") }
                                    GroupStore.assign(keys, group)
                                    Toast.makeText(context, "已移动到「$group」", Toast.LENGTH_SHORT).show()
                                    showMoveDialog = false
                                    exitSelection()
                                }
                                .padding(vertical = 12.dp)
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showMoveDialog = false }) { Text("取消") }
            }
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("删除所选") },
            text = {
                Text("将从书架移除所选的 ${selected.size} 项（在线收藏或阅读记录），不会删除本地漫画文件。")
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    deleteSelected()
                }) {
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("取消") }
            }
        )
    }

    // 清空多选书籍的阅读记录：二次确认（清掉后不可恢复）
    if (confirmClearRecords) {
        AlertDialog(
            onDismissRequest = { confirmClearRecords = false },
            title = { Text("清空阅读记录") },
            text = {
                Text(
                    "将清空已选 ${selected.size} 本书的阅读进度、已读章节标记与阅读历史条目。" +
                        "书籍本身（收藏、已下载章节、本地文件）不会被删除。"
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmClearRecords = false
                    clearSelectedRecords()
                }) {
                    Text("清空", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearRecords = false }) { Text("取消") }
            }
        )
    }

    // 导入面板：文件夹导入 / 压缩包导入 + 已导入来源管理
    if (showImportDialog) {
        AlertDialog(
            onDismissRequest = { if (!zipImporting && !epubImporting) showImportDialog = false },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("导入本地漫画")
                    Spacer(Modifier.width(6.dp))
                    InfoDot(
                        "支持三种导入方式：选择整个文件夹（其中每个子文件夹识别为一本漫画）。" +
                            "选择 zip / cbz 压缩包（包内图片会解压到应用内并自动识别），或选择 epub 电子书" +
                            "（解析书名、封面与章节后作为文本漫画上架）。"
                    )
                }
            },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Spacer(Modifier.height(4.dp))
                    Button(
                        onClick = {
                            showImportDialog = false
                            importLauncher.launch(null)
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("选择文件夹导入")
                    }
                    Spacer(Modifier.height(8.dp))
                    Button(
                        onClick = { zipImportLauncher.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")) },
                        enabled = !zipImporting && !epubImporting,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (zipImporting) "正在解压导入…" else "选择压缩包导入（zip / cbz）")
                    }
                    Spacer(Modifier.height(8.dp))
                    Button(
                        onClick = { epubImportLauncher.launch(arrayOf("application/epub+zip", "application/octet-stream", "application/zip")) },
                        enabled = !zipImporting && !epubImporting,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (epubImporting) "正在解析电子书…" else "选择电子书导入（epub）")
                    }
                    if (importedDirs.isEmpty() && importedZips.isEmpty() && importedEpubs.isEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "尚未导入任何外部来源。",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Spacer(Modifier.height(14.dp))
                        Text("已导入来源", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        importedDirs.forEach { root ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(rootLabel(root), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("文件夹", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                TextButton(onClick = { pendingRemove = "dir" to root }) { Text("移除") }
                            }
                        }
                        importedZips.forEach { (path, displayName) ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(displayName, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("压缩包", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                TextButton(onClick = { pendingRemove = "zip" to path }) { Text("移除") }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showImportDialog = false }) { Text("完成") }
            }
        )
    }

    // 移除导入来源：仅解除导入记录（文件夹不动磁盘文件，压缩包/电子书删除本应用解包出的文件）
    pendingRemove?.let { (kind, path) ->
        AlertDialog(
            onDismissRequest = { pendingRemove = null },
            title = {
                Text(
                    when (kind) {
                        "zip" -> "移除压缩包"
                        "epub" -> "移除电子书"
                        else -> "移除文件夹"
                    }
                )
            },
            text = {
                Text(
                    when (kind) {
                        "zip" -> "将从书架移除该压缩包导入的漫画，并删除应用内解压出的图片；原始压缩包文件不受影响。"
                        "epub" -> "将从书架移除该电子书导入的所有章节，并删除应用内解包出的文件；原始 epub 文件不受影响。"
                        else -> "将从书架移除该文件夹的导入记录；磁盘上的原始文件不受影响。"
                    }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingRemove = null
                    when (kind) {
                        "zip" -> LocalSource.removeImportedZip(context, path)
                        "epub" -> EpubSource.removeImportedEpub(context, path)
                        else -> LocalSource.removeImportedRoot(context, path)
                    }
                    refreshTick++
                    Toast.makeText(context, "已移除导入来源", Toast.LENGTH_SHORT).show()
                }) {
                    Text("移除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingRemove = null }) { Text("取消") }
            }
        )
    }

    if (showSortDialog) {
        val entries = buildList {
            orderedComics.forEach { add(SortEntry("local:${it.id}", it.title, 0)) }
            orderedFavorites.forEach { add(SortEntry(onlineKey(it), it.title, 1)) }
        }
        ManualSortDialog(
            entries = entries,
            onDismiss = { showSortDialog = false },
            onSave = { list ->
                ShelfOrder.saveLocalOrder(context, list.filter { it.section == 0 }.map { it.key })
                ShelfOrder.saveOnlineOrder(context, list.filter { it.section == 1 }.map { it.key })
                // 手动顺序优先：清空「因更新置顶」列表，避免下次检查到更新前顺序与用户设定冲突
                ShelfOrder.clearOnlinePinned(context)
                showSortDialog = false
                Toast.makeText(context, "书架顺序已保存", Toast.LENGTH_SHORT).show()
            }
        )
    }
}

/**
 * 书架分组标题行：整行可点击折叠/ 展开，右侧显示组内本数；空分组显示「空」，
 * 保证新建分组后立刻能在书架上看到该组。
 */
@Composable
private fun GroupHeader(
    name: String,
    count: Int,
    collapsed: Boolean,
    onToggle: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .padding(top = 12.dp, bottom = 0.dp)
    ) {
        // 分组标题上下结构：分组名（含折叠箭头、本数）在上，横向绿色装饰条在下
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = if (collapsed) Icons.Filled.KeyboardArrowRight else Icons.Filled.KeyboardArrowDown,
                contentDescription = if (collapsed) "展开分组" else "折叠分组",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(2.dp))
            Text(
                text = name,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = if (count > 0) "$count 本" else "空",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        // 装饰条：靠左对齐，长度为该行宽度的 70%（随行宽自适应，不用固定 dp）
        RdwFluidDecorBar(
            modifier = Modifier.padding(top = 3.dp),
            fraction = 0.7f
        )
    }
}


/** 书架三段标签条：浅灰分段容器 + 选中项白色胶囊（收藏 / 历史 / 最近更新） */
@Composable
private fun ShelfTabRow(
    selected: Int,
    counts: List<Int>,
    onSelect: (Int) -> Unit
) {
    // 展示顺序：收藏最先，其次历史，最后最近更新（内部索引不变，便于沿用各段既有渲染逻辑）
    val order = listOf(1, 0, 2)
    val labels = mapOf(0 to "历史", 1 to "收藏", 2 to "最近更新")
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 2.dp, bottom = 2.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xFFF2F4F3))
            .padding(3.dp)
    ) {
        order.forEach { index ->
            val active = selected == index
            val label = labels[index] ?: ""
            val count = counts.getOrNull(index)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(34.dp)
                    .then(
                        if (active) Modifier.shadow(3.dp, RoundedCornerShape(9.dp), clip = false)
                        else Modifier
                    )
                    .clip(RoundedCornerShape(9.dp))
                    .background(if (active) Color.White else Color.Transparent)
                    .clickable { onSelect(index) },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    // 稿件标签为纯文字（收藏 / 历史 / 最近更新），条数不挂在标签上
                    text = label,
                    fontSize = 13.sp,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                    color = if (active) Rdw.Green else Rdw.Gray,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
