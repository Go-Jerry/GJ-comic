package com.gcomic.app.ui.screens

import android.widget.Toast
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.gcomic.app.data.online.CommentSort
import com.gcomic.app.data.online.Comments
import com.gcomic.app.data.online.OnlineComment
import com.gcomic.app.ui.components.InfoDot
import com.gcomic.app.ui.components.StateHint
import com.gcomic.app.ui.components.friendlyMessage
import com.gcomic.app.ui.components.rememberRemoteImage
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 漫画评论页：展示该漫画在「评论来源」站点上的评论列表，并支持发表评论。
 *
 * 行为约定（与需求一一对应）：
 * 1. 评论列表来自再漫画站点的公开评论接口，未登录也能浏览；
 * 2. 顶栏右上角是「切换评论来源」按钮：当前只有再漫画可用，其他来源先列出来并标注「待接入」；
 * 3. 底部输入区在未登录时显示「点击登录发送评论」，点击进入该来源的网页登录页；
 *    登录（Cookie 中含 token）后变为正常输入框 + 发送按钮，发送成功刷新列表。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OnlineCommentsScreen(
    sourceId: String,
    pathWord: String,
    comicTitle: String,
    onBack: () -> Unit,
    /** 参数：评论来源 id；跳该来源的网页登录页（登录完成后返回本页会自动刷新登录态） */
    onOpenLogin: (String) -> Unit,
    /** 参数：url、标题；该来源没有评论接口时，用内嵌浏览器打开站点自己的同名漫画页看评论 */
    onOpenWeb: (String, String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // 当前评论来源：跟随本页漫画的图源（腾讯 / 哔哩哔哩 / 再漫画），该图源无评论接口时回落到再漫画
    var commentSourceId by remember {
        mutableStateOf(
            if (Comments.isAvailable(sourceId)) sourceId else Comments.DEFAULT_SOURCE
        )
    }
    var sort by remember { mutableStateOf(CommentSort.HOTTEST) }
    var showSourceDialog by remember { mutableStateOf(false) }

    var comments by remember { mutableStateOf<List<OnlineComment>>(emptyList()) }
    var total by remember { mutableIntStateOf(0) }
    var page by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var loadingMore by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var reloadTick by remember { mutableIntStateOf(0) }

    // 评论目标漫画在评论来源（再漫画）里的详情标识：任意图源的漫画都会按书名映射到再漫画的同名漫画
    var targetPathWord by remember { mutableStateOf(pathWord) }

    // 是否可发送评论（已登录且 Cookie 中有 token）；从登录页返回本页时重新判定
    var canSend by remember { mutableStateOf(Comments.canSend(context, commentSourceId)) }
    var draft by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    val lifecycleOwner = LocalLifecycleOwner.current

    LaunchedEffect(commentSourceId) {
        canSend = Comments.canSend(context, commentSourceId)
    }

    DisposableEffect(lifecycleOwner, commentSourceId) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                canSend = Comments.canSend(context, commentSourceId)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // 首屏 / 切来源 / 切排序 / 发送成功后重新拉第一页
    LaunchedEffect(commentSourceId, sort, reloadTick) {
        loading = true
        error = null
        comments = emptyList()
        total = 0
        page = 0
        if (!Comments.isAvailable(commentSourceId)) {
            error = "「${Comments.source(commentSourceId).name}」的评论暂未接入，后续版本支持"
            loading = false
            return@LaunchedEffect
        }
        // 其他图源的漫画：先按书名映射到再漫画里的同名漫画，再取它的评论（不再直接拿本图源的 id 去请求）
        val target = runCatching { Comments.resolveTarget(sourceId, pathWord, comicTitle, commentSourceId) }
            .getOrElse {
                error = friendlyMessage(it)
                loading = false
                return@LaunchedEffect
            }
        targetPathWord = target.pathWord
        runCatching { Comments.list(commentSourceId, target.pathWord, 1, PAGE_SIZE, sort) }
            .onSuccess {
                comments = it.comments
                total = it.total
                page = 1
            }
            .onFailure { error = friendlyMessage(it) }
        loading = false
    }

    fun loadMore() {
        if (loadingMore || loading || error != null) return
        if (comments.size >= total) return
        loadingMore = true
        scope.launch {
            runCatching { Comments.list(commentSourceId, targetPathWord, page + 1, PAGE_SIZE, sort) }
                .onSuccess {
                    // 站点分页可能返回重复条目，按 id 去重
                    val known = comments.map { c -> c.id }.toSet()
                    comments = comments + it.comments.filter { c -> c.id !in known }
                    total = it.total
                    page += 1
                }
                .onFailure {
                    Toast.makeText(context, friendlyMessage(it), Toast.LENGTH_SHORT).show()
                }
            loadingMore = false
        }
    }

    fun send() {
        val text = draft.trim()
        if (text.isEmpty() || sending) return
        if (!canSend) {
            onOpenLogin(commentSourceId)
            return
        }
        sending = true
        scope.launch {
            runCatching { Comments.send(context, commentSourceId, targetPathWord, text, comicTitle) }
                .onSuccess {
                    draft = ""
                    Toast.makeText(context, "评论已发表", Toast.LENGTH_SHORT).show()
                    reloadTick++
                }
                .onFailure {
                    Toast.makeText(context, friendlyMessage(it), Toast.LENGTH_LONG).show()
                    // 登录态可能已失效：重新判定，失效后底栏回到「点击登录发送评论」
                    canSend = Comments.canSend(context, commentSourceId)
                }
            sending = false
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    // 标题下方不再显示评论来源与评论数量小字
                    Text("评论", color = MaterialTheme.colorScheme.primary)
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    // 切换评论来源：当前只有再漫画可用，其余为占位项
                    TextButton(onClick = { showSourceDialog = true }) {
                        Text(Comments.source(commentSourceId).name, fontSize = 13.sp)
                        Icon(
                            Icons.Filled.ArrowDropDown,
                            contentDescription = "切换评论来源",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                },
                // Scaffold 已按状态栏处理顶部 inset，TopAppBar 再补一次会多出一段空白
                windowInsets = WindowInsets(0, 0, 0, 0),
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        },
        bottomBar = {
            CommentInputBar(
                canSend = canSend,
                draft = draft,
                sending = sending,
                onDraftChange = { draft = it },
                onLoginClick = { onOpenLogin(commentSourceId) },
                onSend = { send() }
            )
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (Comments.source(commentSourceId).sortable) {
                SortRow(sort = sort, onPick = { sort = it })
            }

            when {
                loading -> Box(
                    Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) { CircularProgressIndicator() }

                error != null -> StateHint(
                    title = "评论加载失败",
                    detail = error,
                    // 有评论接口的来源给「重试」；没有接口的来源给「在原站查看」（打开站点搜索同名漫画）
                    actionText = when {
                        Comments.isAvailable(commentSourceId) -> "重试"
                        Comments.source(commentSourceId).webUrl(comicTitle) != null -> "在原站查看"
                        else -> ""
                    },
                    onAction = {
                        val web = Comments.source(commentSourceId).webUrl(comicTitle)
                        if (Comments.isAvailable(commentSourceId) || web == null) reloadTick++
                        else onOpenWeb(web, "${Comments.source(commentSourceId).name}·$comicTitle")
                    },
                    modifier = Modifier.fillMaxSize()
                )

                comments.isEmpty() -> Box(
                    Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "还没有评论，来发第一条吧",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 12.dp)
                ) {
                    items(comments, key = { it.id }) { comment ->
                        CommentRow(comment)
                        HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
                    }
                    item(key = "footer") {
                        Box(
                            Modifier.fillMaxWidth().padding(vertical = 14.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            if (comments.size < total) {
                                // 滚动到底部时组合到本项，自动加载下一页
                                LaunchedEffect(comments.size) { loadMore() }
                                if (loadingMore) {
                                    CircularProgressIndicator(modifier = Modifier.size(20.dp))
                                } else {
                                    Text(
                                        "上拉加载更多",
                                        fontSize = 12.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            } else {
                                Text(
                                    "没有更多评论了",
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showSourceDialog) {
        AlertDialog(
            onDismissRequest = { showSourceDialog = false },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("切换评论来源")
                    Spacer(Modifier.width(6.dp))
                    InfoDot(
                        if (comicTitle.isBlank()) "评论来自不同站点，来源可切换。"
                        else "《$comicTitle》的评论来自不同站点，来源可切换。"
                    )
                }
            },
            text = {
                Column {
                    Spacer(Modifier.height(4.dp))
                    Comments.sources.forEach { s ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = s.available) {
                                    showSourceDialog = false
                                    commentSourceId = s.id
                                }
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        s.name,
                                        fontSize = 14.sp,
                                        color = if (s.available) MaterialTheme.colorScheme.onSurface
                                        else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    if (!s.available) {
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            "待接入",
                                            fontSize = 11.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                if (s.note.isNotBlank()) {
                                    Text(
                                        s.note,
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
                                    )
                                }
                            }
                            Spacer(Modifier.width(8.dp))
                            // 没有评论接口的来源：提供「原站」入口，用内嵌浏览器打开站点搜索同名漫画
                            if (!s.available) {
                                val web = s.webUrl(comicTitle)
                                if (web != null) {
                                    Text(
                                        "原站",
                                        fontSize = 12.sp,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier
                                            .clickable {
                                                showSourceDialog = false
                                                onOpenWeb(web, "${s.name}·$comicTitle")
                                            }
                                            .padding(horizontal = 6.dp, vertical = 4.dp)
                                    )
                                    Spacer(Modifier.width(4.dp))
                                }
                            }
                            if (s.id == commentSourceId) {
                                Icon(
                                    Icons.Filled.Check,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSourceDialog = false }) { Text("关闭") }
            }
        )
    }
}

/** 排序切换（最新 / 最热）：取值为站点接口真实支持的两种排序 */
@Composable
private fun SortRow(sort: CommentSort, onPick: (CommentSort) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CommentSort.values().forEach { option ->
            val selected = option == sort
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = if (selected) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.clickable { onPick(option) }
            ) {
                Text(
                    option.label,
                    fontSize = 13.sp,
                    color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 5.dp)
                )
            }
        }
    }
}

/** 单条评论：头像 + 昵称 + 时间 + 正文 + 点赞 / 回复数 */
@Composable
private fun CommentRow(comment: OnlineComment) {
    val avatar = rememberRemoteImage(comment.avatar.ifBlank { null })
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(
                    Brush.verticalGradient(listOf(Color(0xFF0E9A4C), Color(0xFF0B7A3C)))
                ),
            contentAlignment = Alignment.Center
        ) {
            if (avatar != null) {
                androidx.compose.foundation.Image(
                    bitmap = avatar,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Text(
                    comment.nickname.take(1),
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    comment.nickname,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    commentTime(comment.timeSeconds),
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                comment.content,
                fontSize = 14.sp,
                lineHeight = 21.sp,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (comment.likeCount > 0 || comment.replyCount > 0) {
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    if (comment.likeCount > 0) {
                        Text(
                            "赞 ${comment.likeCount}",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (comment.replyCount > 0) {
                        Text(
                            "回复 ${comment.replyCount}",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

/**
 * 底部输入区。
 *
 * 未登录：整条为可点击的提示「点击登录发送评论」，点击进入该来源网页登录页；
 * 已登录：正常输入框 + 发送按钮。
 */
@Composable
private fun CommentInputBar(
    canSend: Boolean,
    draft: String,
    sending: Boolean,
    onDraftChange: (String) -> Unit,
    onLoginClick: () -> Unit,
    onSend: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 3.dp
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
        ) {
            HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
            if (!canSend) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onLoginClick() }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        Comments.LOGIN_HINT,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.Bottom
                ) {
                    OutlinedTextField(
                        value = draft,
                        onValueChange = onDraftChange,
                        modifier = Modifier.weight(1f),
                        placeholder = { Text("说点什么…", fontSize = 13.sp) },
                        textStyle = MaterialTheme.typography.bodyMedium,
                        maxLines = 3,
                        shape = RoundedCornerShape(12.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    IconButton(
                        onClick = onSend,
                        enabled = draft.isNotBlank() && !sending
                    ) {
                        if (sending) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp))
                        } else {
                            Icon(
                                Icons.AutoMirrored.Filled.Send,
                                contentDescription = "发送",
                                tint = if (draft.isNotBlank()) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 每页条数：与站点 App 列表密度接近 */
private const val PAGE_SIZE = 20

/** 评论时间：当天显示「x小时前」，更早显示日期 */
private fun commentTime(seconds: Long): String {
    if (seconds <= 0L) return ""
    val millis = seconds * 1000L
    val diff = System.currentTimeMillis() - millis
    return when {
        diff in 0..60_000L -> "刚刚"
        diff in 0..3_600_000L -> "${diff / 60_000L} 分钟前"
        diff in 0..86_400_000L -> "${diff / 3_600_000L} 小时前"
        diff in 0..172_800_000L -> "昨天"
        else -> SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(Date(millis))
    }
}
