package com.gcomic.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gcomic.app.data.CacheManager
import com.gcomic.app.data.DownloadGroup
import com.gcomic.app.data.DownloadManager
import com.gcomic.app.data.DownloadState
import com.gcomic.app.data.online.OnlineChapter
import com.gcomic.app.data.online.OnlineComic
import com.gcomic.app.ui.components.OnlineCover
import com.gcomic.app.ui.components.StateHint
import com.gcomic.app.ui.components.stateLabel
import com.gcomic.app.ui.components.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.gcomic.app.ui.components.BackToTopButton
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.derivedStateOf
import androidx.compose.foundation.lazy.rememberLazyListState

/** v2.4.2：下载页的小胶囊操作按钮（开始 / 暂停 / 重试），统一样式便于三级操作复用 */

/**
 * 下载管理页：按漫画查看已下载章节、进度与占用空间，支持单章 / 整部 / 全部删除。
 * 下载文件位于应用本地文件目录，不计入「缓存空间」统计，因此这里单独展示占用。
 * 已完成章节可直接点击进入阅读器（离线读本地文件）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadScreen(
    onBack: () -> Unit,
    onRead: (
        sourceId: String,
        pathWord: String,
        comicTitle: String,
        groupName: String,
        chapterUuid: String,
        chapterName: String
    ) -> Unit = { _, _, _, _, _, _ -> }
) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { DownloadManager.ensureLoaded(context) }

    // 可观察的下载记录：进度、增删都会实时刷新本页
    val groups = DownloadManager.groups()
    val totalChapters = groups.sumOf { it.chapters.size }
    val totalBytes = groups.sumOf { it.bytes }

    var expanded by remember { mutableStateOf(setOf<String>()) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    // 出现 / 消失用两套不同门槛（迟滞区间），避免在临界点附近来回抖动
    val scrolledPast by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex > 3 || listState.firstVisibleItemScrollOffset > 520
        }
    }
    val backAtTop by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset < 160
        }
    }
    // 按钮真正可见：必须「持续」离开顶部一小段时间才出现。
    // 分组展开/收起、下载进度刷新、列表重新测量都会让首个可见项的序号或偏移瞬时跳一下，
    // 直接拿瞬时值驱动显隐就会出现「刚出现又消失」的一次闪烁。
    // 这里 180ms 内条件若回落则直接取消，按钮根本不会开始淡入；回到顶部一侧立即隐藏，不延迟。
    var showBackToTop by remember { mutableStateOf(false) }
    LaunchedEffect(scrolledPast) {
        if (scrolledPast) {
            delay(180)
            // 延迟结束后再确认一次，期间夹带一次瞬时跳动不算数
            if (scrolledPast) showBackToTop = true
        }
    }
    LaunchedEffect(backAtTop) {
        if (backAtTop) showBackToTop = false
    }
    // 回顶进行中先隐藏按钮：避免按钮淡出动画和列表滚动在同一批帧里抢主线程造成掉帧
    var scrollingToTop by remember { mutableStateOf(false) }
    var pendingDeleteGroup by remember { mutableStateOf<DownloadGroup?>(null) }
    var pendingDeleteChapter by remember { mutableStateOf<Pair<String, String>?>(null) }
    var confirmClearAll by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            SetPageTopBar(
                onBack = onBack,
                trailing = {
                    if (groups.isNotEmpty()) {
                        IconButton(onClick = { confirmClearAll = true }) {
                            Icon(Icons.Filled.DeleteSweep, contentDescription = "清空全部下载", tint = Rdw.Ink)
                        }
                    }
                }
            )
        }
    ) { padding ->
        // v2.0.27：页面标题移出滚动容器，固定在屏幕顶部；仅下方列表随滚动
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp)
        ) {
            SetPageTitle("下载管理")
            // v2.4.2：全局「全部开始 / 全部暂停」固定在标题下方，作用于所有漫画的所有章节
            if (groups.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp, bottom = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    DownloadActionChip(
                        text = "全部开始",
                        icon = Icons.Filled.PlayArrow,
                        tint = Rdw.Green,
                        enabled = groups.any { it.pausedCount > 0 || it.failedCount > 0 }
                    ) { DownloadManager.resumeAll(context) }
                    DownloadActionChip(
                        text = "全部暂停",
                        icon = Icons.Filled.Pause,
                        enabled = groups.any { it.activeCount > 0 }
                    ) { DownloadManager.pauseAll(context) }
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {

            if (groups.isEmpty()) {
                item("empty") {
                    Box(
                        modifier = Modifier.fillParentMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        StateHint(
                            title = "暂无下载内容",
                            info = "在漫画详情页右上角点「下载」，即可把章节保存到本地离线阅读",
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            } else {
                item("summary") {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        SetGroup(title = "下载概况") {
                            SetRow(title = "已下载章节", value = "$totalChapters 话")
                            SetDivider()
                            SetRow(title = "占用空间", value = formatSize(totalBytes))
                        }
                        Spacer(Modifier.height(6.dp))
                    }
                }
            }

            items(groups, key = { it.sourceId + "/" + it.pathWord }) { group ->
                val key = group.sourceId + "/" + group.pathWord
                val opened = key in expanded
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(SetStyle.CardR),
                    color = Rdw.Card
                ) {
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    expanded = if (opened) expanded - key else expanded + key
                                }
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OnlineCover(
                                cover = group.cover,
                                title = group.title,
                                modifier = Modifier.width(52.dp),
                                bucket = CacheManager.Bucket.COVER
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = group.title,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    text = "${group.chapters.size} 话 · 已完成 ${group.doneCount} 话 · ${formatSize(group.bytes)}",
                                    fontSize = 12.sp,
                                    color = Rdw.Gray,
                                    maxLines = 2
                                )
                                if (group.activeCount > 0) {
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = "下载中 / 排队中 ${group.activeCount} 话",
                                        fontSize = 11.sp,
                                        color = Rdw.Green
                                    )
                                }
                                if (group.pausedCount > 0) {
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = "已暂停 ${group.pausedCount} 话",
                                        fontSize = 11.sp,
                                        color = Rdw.Gray
                                    )
                                }
                                if (group.failedCount > 0) {
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = "失败 ${group.failedCount} 话，可重试",
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                            IconButton(onClick = { pendingDeleteGroup = group }) {
                                Icon(
                                    Icons.Filled.DeleteOutline,
                                    contentDescription = "删除该漫画的下载",
                                    tint = Rdw.Gray
                                )
                            }
                            Icon(
                                imageVector = if (opened) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                contentDescription = null,
                                tint = Rdw.Gray
                            )
                        }

                        if (opened) {
                            // v2.4.2：单部漫画的全部开始 / 全部暂停（只作用于该漫画的章节）
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                DownloadActionChip(
                                    text = "全部开始",
                                    icon = Icons.Filled.PlayArrow,
                                    tint = Rdw.Green,
                                    enabled = group.chapters.any {
                                        it.state == DownloadState.PAUSED || it.state == DownloadState.FAILED
                                    }
                                ) { DownloadManager.resumeComic(context, "${group.sourceId}:${group.pathWord}") }
                                DownloadActionChip(
                                    text = "全部暂停",
                                    icon = Icons.Filled.Pause,
                                    enabled = group.chapters.any {
                                        it.state == DownloadState.QUEUED || it.state == DownloadState.RUNNING
                                    }
                                ) { DownloadManager.pauseComic(context, "${group.sourceId}:${group.pathWord}") }
                                if (group.failedCount > 0) {
                                    DownloadActionChip(
                                        text = "重试失败",
                                        icon = Icons.Filled.Refresh
                                    ) { retryFailed(context, group) }
                                }
                            }
                            SetDivider()
                            group.chapters.forEach { record ->
                                val playable = record.state == DownloadState.DONE
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable(enabled = playable) {
                                            onRead(
                                                record.sourceId,
                                                record.comicPathWord,
                                                record.comicTitle,
                                                record.groupName,
                                                record.chapterUuid,
                                                record.chapterName
                                            )
                                        }
                                        .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            text = record.chapterName,
                                            fontSize = 14.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Spacer(Modifier.height(2.dp))
                                        Text(
                                            text = buildString {
                                                append(stateLabel(record.state, record.percent, record.error))
                                                if (record.total > 0) {
                                                    append("（${record.done}/${record.total}）")
                                                }
                                                if (record.bytes > 0L) {
                                                    append(" · ${formatSize(record.bytes)}")
                                                }
                                                if (playable) append(" · 点击离线阅读")
                                            },
                                            fontSize = 11.sp,
                                            color = if (record.state == DownloadState.FAILED) {
                                                MaterialTheme.colorScheme.error
                                            } else {
                                                Rdw.Gray
                                            },
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (record.state != DownloadState.DONE) {
                                        val running = record.state == DownloadState.RUNNING ||
                                            record.state == DownloadState.QUEUED
                                        IconButton(
                                            onClick = {
                                                if (running) {
                                                    DownloadManager.pauseChapter(context, record.key)
                                                } else {
                                                    DownloadManager.resumeChapter(context, record.key)
                                                }
                                            }
                                        ) {
                                            Icon(
                                                if (running) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                                contentDescription = if (running) "暂停该话下载" else "开始下载该话",
                                                tint = if (running) Rdw.Gray else Rdw.Green,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                    }
                                    IconButton(
                                        onClick = { pendingDeleteChapter = record.key to record.chapterName }
                                    ) {
                                        Icon(
                                            Icons.Filled.DeleteOutline,
                                            contentDescription = "删除该章节下载",
                                            tint = Rdw.Gray,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item("bottom") { Spacer(Modifier.height(12.dp)) }
            }
            // 右下角「回到顶部」：下载条目较多时快速回到「下载概况」
            BackToTopButton(
                visible = showBackToTop && !scrollingToTop,
                onClick = {
                    if (!scrollingToTop) {
                        scrollingToTop = true
                        scope.launch {
                            try {
                                listState.animateScrollToItem(0)
                            } finally {
                                scrollingToTop = false
                            }
                        }
                    }
                },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 18.dp, bottom = 18.dp)
            )
            }
        }
    }

    pendingDeleteGroup?.let { group ->
        AlertDialog(
            onDismissRequest = { pendingDeleteGroup = null },
            title = { Text("删除下载") },
            text = { Text("将删除《${group.title}》的 ${group.chapters.size} 话下载文件，删除后需要重新下载。") },
            confirmButton = {
                TextButton(onClick = {
                    DownloadManager.deleteComic(context, group.sourceId, group.pathWord)
                    pendingDeleteGroup = null
                }) { Text("删除") }
            },
            dismissButton = { TextButton(onClick = { pendingDeleteGroup = null }) { Text("取消") } }
        )
    }

    pendingDeleteChapter?.let { (key, name) ->
        AlertDialog(
            onDismissRequest = { pendingDeleteChapter = null },
            title = { Text("删除下载") },
            text = { Text("将删除章节「$name」的下载文件。") },
            confirmButton = {
                TextButton(onClick = {
                    DownloadManager.deleteChapter(context, key)
                    pendingDeleteChapter = null
                }) { Text("删除") }
            },
            dismissButton = { TextButton(onClick = { pendingDeleteChapter = null }) { Text("取消") } }
        )
    }

    if (confirmClearAll) {
        AlertDialog(
            onDismissRequest = { confirmClearAll = false },
            title = { Text("清空全部下载") },
            text = { Text("将删除全部已下载章节（共 $totalChapters 话，${formatSize(totalBytes)}），删除后需要重新下载。") },
            confirmButton = {
                TextButton(onClick = {
                    DownloadManager.clearAll(context)
                    confirmClearAll = false
                }) { Text("清空") }
            },
            dismissButton = { TextButton(onClick = { confirmClearAll = false }) { Text("取消") } }
        )
    }
}

/** 重新下载该漫画中失败的章节 */
private fun retryFailed(context: android.content.Context, group: DownloadGroup) {
    val comic = OnlineComic(
        sourceId = group.sourceId,
        pathWord = group.pathWord,
        title = group.title,
        cover = group.cover
    )
    group.chapters.filter { it.state == DownloadState.FAILED }.forEach { record ->
        DownloadManager.enqueue(
            context,
            comic,
            OnlineChapter(record.chapterUuid, record.chapterName, group.pathWord)
        )
    }
}

/** 字节数转可读文案 */
private fun formatSize(bytes: Long): String = when {
    bytes >= 1024L * 1024 * 1024 -> "%.2f GB".format(bytes / 1024.0 / 1024 / 1024)
    bytes >= 1024L * 1024 -> "%.1f MB".format(bytes / 1024.0 / 1024)
    bytes >= 1024L -> "%.0f KB".format(bytes / 1024.0)
    else -> "$bytes B"
}

/**
 * v2.4.2：下载页的小胶囊操作按钮。
 * 全局「全部开始/全部暂停」、单部漫画的「全部开始/全部暂停」以及「重试失败」共用同一视觉样式，
 * enabled=false 时置灰不可点（例如没有任何排队/下载中的章节时「全部暂停」无意义）。
 */
@Composable
private fun DownloadActionChip(
    text: String,
    icon: ImageVector,
    tint: Color = Rdw.Ink,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(Rdw.Card)
            .clickable(enabled = enabled) { onClick() }
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (enabled) tint else Rdw.Gray,
            modifier = Modifier.size(16.dp)
        )
        Spacer(Modifier.width(5.dp))
        Text(
            text = text,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = if (enabled) Rdw.Ink else Rdw.Gray
        )
    }
}
