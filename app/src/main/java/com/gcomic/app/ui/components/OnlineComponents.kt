@file:OptIn(ExperimentalFoundationApi::class)

package com.gcomic.app.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Login
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gcomic.app.data.CacheManager
import com.gcomic.app.data.ImageLoader
import com.gcomic.app.data.online.OnlineComic

/** 网络图片异步加载（封面等）；[bucket] 指定落盘缓存分桶，便于分类清理 */
@Composable
fun rememberRemoteImage(
    path: String?,
    bucket: CacheManager.Bucket = CacheManager.Bucket.BROWSE
): ImageBitmap? {
    val context = LocalContext.current
    val bitmap by produceState<ImageBitmap?>(
        initialValue = path?.let { ImageLoader.peek(it, COVER_MAX_WIDTH)?.asImageBitmap() },
        key1 = path
    ) {
        value = path?.takeIf { it.isNotBlank() }?.let {
            ImageLoader.loadAsync(context, it, maxWidth = COVER_MAX_WIDTH, bucket = bucket)
                ?.asImageBitmap()
        }
    }
    return bitmap
}

/** 在线封面：加载中或失败时显示渐变占位 */
@Composable
fun OnlineCover(
    cover: String?,
    title: String,
    modifier: Modifier = Modifier,
    bucket: CacheManager.Bucket = CacheManager.Bucket.BROWSE
) {
    val bitmap = rememberRemoteImage(cover, bucket)
    // 登记封面：自动清理旧阅读缓存时跳过封面，避免书架封面被清空
    val context = LocalContext.current
    LaunchedEffect(cover) { CacheManager.markCover(context, cover) }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(2f / 3f)
            .clip(RoundedCornerShape(10.dp))
            .background(Brush.verticalGradient(listOf(Color(0xFF0E9A4C), Color(0xFF0B7A3C)))),
        contentAlignment = Alignment.Center
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap!!,
                contentDescription = title,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        } else {
            Text(
                text = title.take(1),
                color = Color.White,
                fontSize = 34.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

/** 多选态遮罩 + 勾选角标（书架 / 历史卡片共用，需在 Box 作用域内调用并传入 matchParentSize） */
@Composable
fun SelectionLayer(
    selectionMode: Boolean,
    selected: Boolean,
    modifier: Modifier = Modifier
) {
    if (!selectionMode) return
    Box(modifier = modifier) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(10.dp))
                .background(if (selected) Color(0x59000000) else Color.Transparent)
        )
        Icon(
            imageVector = if (selected) Icons.Filled.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
            contentDescription = null,
            tint = if (selected) Color(0xFF66BB6A) else Color.White,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(6.dp)
                .size(22.dp)
        )
    }
}

/** 在线漫画卡片（搜索结果 / 收藏列表通用，支持多选态展示与更新角标） */
@Composable
fun OnlineComicCard(
    comic: OnlineComic,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    selectionMode: Boolean = false,
    selected: Boolean = false,
    hasUpdate: Boolean = false,
    /** 观看至（已读章节名）；非空表示卡片按书架样式展示「观看至 / 更新至」两行进度信息 */
    watchedChapter: String? = null,
    /** 更新至（最新章节名）；空串表示未知 */
    latestChapter: String? = null,
    /** 封面缓存分桶：书架 / 历史等书籍场景传 COVER，推荐搜索分类传 BROWSE */
    coverBucket: CacheManager.Bucket = CacheManager.Bucket.BROWSE,
    /** 稿件：书架封面用贴左上角的 198×24 直角绿条「新」，浏览/搜索/分类用红色章节角标 */
    shelfNewTag: Boolean = false
) {
    Box(modifier = Modifier.fillMaxWidth()) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box {
                OnlineCover(comic.cover, comic.title, bucket = coverBucket)
                // 有更新：书架样式用左上角内缩的绿色圆角胶囊「新」；浏览样式用红描边 + 红底白字章节角标
                if (hasUpdate && !selectionMode && !shelfNewTag) {
                        Box(
                            modifier = Modifier
                                .matchParentSize()
                                .clip(RoundedCornerShape(10.dp))
                                .border(2.dp, UPDATE_RED, RoundedCornerShape(10.dp))
                        )
                        // 封面右上角红底白字角标：优先显示最新章节名，缺省回退「更新」
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(4.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(UPDATE_RED)
                                .padding(horizontal = 5.dp, vertical = 1.dp)
                        ) {
                            Text(
                                text = latestChapter?.takeIf { it.isNotBlank() } ?: "更新",
                                color = Color.White,
                                style = MaterialTheme.typography.labelSmall,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1
                            )
                        }
                }
                // 封面底部渐变蒙版：下缘压暗，叠两行白字（第一行阅读记录章节、第二行最近更新章节）
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            Brush.verticalGradient(
                                0.5f to Color.Transparent,
                                1f to Color(0x8A000000)
                            )
                        ),
                    contentAlignment = Alignment.BottomStart
                ) {
                    val readCaption = watchedChapter?.takeIf { it.isNotBlank() }
                    val updateCaption = latestChapter?.takeIf { it.isNotBlank() }
                    if (readCaption != null || updateCaption != null) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 6.dp, end = 6.dp, bottom = 6.dp)
                        ) {
                            // 第一行：阅读记录章节，从未阅读过的书不显示
                            if (readCaption != null) {
                                Text(
                                    text = readCaption,
                                    fontSize = 10.sp,
                                    lineHeight = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            // 第二行：最近更新章节；即使与「观看至」文本完全相同也两行同时显示，
                            // 不做文本去重（撤销上一版「相同则隐藏第二行」的逻辑）
                            if (updateCaption != null) {
                                Text(
                                    text = updateCaption,
                                    fontSize = 10.sp,
                                    lineHeight = 13.sp,
                                    fontWeight = FontWeight.Normal,
                                    color = if (readCaption != null) {
                                        Color.White.copy(alpha = 0.82f)
                                    } else {
                                        Color.White
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
                // 稿件「新」标：直角绿条 + 下方紧贴 2dp 纯色硬阴影；
                // 绿条宽 = 封面宽 − 20dp，左端与封面左缘严格对齐，右端距封面右缘 20dp，
                // 顶部内缩 9dp，绿条高 15dp，白字「新」靠左 6dp，色值 Rdw.Green
                if (hasUpdate && !selectionMode && shelfNewTag) {
                    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier
                                // end 内缩只作用于整体定位，不占用绿条宽度
                                .align(Alignment.TopEnd)
                                .padding(top = 9.dp, end = 20.dp)
                                .width(maxWidth - 20.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(15.dp)
                                    .background(Rdw.Green)
                                    .padding(start = 6.dp),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                Text(
                                    text = "新",
                                    fontSize = 10.sp,
                                    lineHeight = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    textAlign = TextAlign.Start
                                )
                            }
                            // 硬阴影：纯黑不透明、无模糊无扩散无渐变，紧贴绿条下缘（0 间隙）
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(2.dp)
                                    .background(Color.Black)
                            )
                        }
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
                    // v2.0.27：书名上距归零，书名行紧贴封面下沿
                    .padding(top = 0.dp, start = 2.dp, end = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = comic.title,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        // v2.0.28：关闭字体内边距，让行盒只由 lineHeight 决定，行盒内字形垂直居中
                        platformStyle = PlatformTextStyle(includeFontPadding = false)
                    ),
                    // 书名统一取推荐页基准：12sp / Medium；行高收到与字号相等
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    lineHeight = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Start,
                    // v2.0.28：把占位高度裁到「基线 + 墨迹下伸量」，绿条紧贴字形墨迹底部
                    modifier = Modifier
                        .weight(1f)
                        .trimInkBottom(comic.title, 12f)
                )
            }
            // 书名与作者名之间的横向绿色装饰条：靠左对齐，长度为卡片横向宽度的 70%（自适应）
            // v2.0.27：上距归零，与书名文字块零间隙直接接触（本体仍 2dp 高）
            RdwFluidDecorBar(
                modifier = Modifier.padding(top = 0.dp, bottom = 0.dp, start = 2.dp),
                fraction = 0.7f
            )
            // 书名下方固定显示作者名（章节进度统一只在封面渐变内的白字上展示）
            Text(
                text = comic.author.ifBlank { "未知作者" },
                style = MaterialTheme.typography.labelSmall,
                fontSize = 10.sp,
                lineHeight = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Start,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 2.dp, end = 2.dp, bottom = 1.dp)
            )
        }
    }
    }
}

/** 「有更新」描边与角标的红色 */
private val UPDATE_RED = Color(0xFFE53935)

/** 通用状态提示：空结果 / 加载失败 / 锁定等 */
@Composable
fun StateHint(
    title: String,
    detail: String? = null,
    /** 补充说明：界面不常驻解释小字，统一收进标题旁的圆圈感叹号里 */
    info: String? = null,
    actionText: String? = null,
    onAction: (() -> Unit)? = null,
    /** 次要动作（描边按钮，如「换源搜索」）；与主动作并排展示 */
    secondaryActionText: String? = null,
    onSecondaryAction: (() -> Unit)? = null,
    /** 第三动作（纯文字按钮，如「在其它图源找同名作品」）；排在次要动作下方 */
    tertiaryActionText: String? = null,
    onTertiaryAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            if (!info.isNullOrBlank()) {
                Spacer(Modifier.width(6.dp))
                InfoDot(info)
            }
        }
        if (!detail.isNullOrBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = detail,
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
        if (actionText != null && onAction != null) {
            Spacer(Modifier.height(16.dp))
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.clickable { onAction() }
            ) {
                Text(
                    text = actionText,
                    color = Color.White,
                    fontSize = 14.sp,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp)
                )
            }
        }
        if (secondaryActionText != null && onSecondaryAction != null) {
            Spacer(Modifier.height(10.dp))
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = Color.Transparent,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
                modifier = Modifier.clickable { onSecondaryAction() }
            ) {
                Text(
                    text = secondaryActionText,
                    color = MaterialTheme.colorScheme.primary,
                    fontSize = 14.sp,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp)
                )
            }
        }
        if (tertiaryActionText != null && onTertiaryAction != null) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = tertiaryActionText,
                color = MaterialTheme.colorScheme.primary,
                fontSize = 13.sp,
                modifier = Modifier
                    .clickable { onTertiaryAction() }
                    .padding(horizontal = 8.dp, vertical = 6.dp)
            )
        }
    }
}

/** 把异常转换为用户可读的提示 */
fun friendlyMessage(t: Throwable): String {
    val msg = t.message.orEmpty().trim()
    return when {
        // 图源自身已给出带站点名的中文说明时原样展示，避免被下面的通用匹配改写掉真实原因
        msg.startsWith("拷贝漫画") || msg.startsWith("再漫画") -> msg
        msg.isEmpty() -> "加载失败，请检查网络后重试"
        msg.contains("Unable to resolve host", ignoreCase = true) -> "域名解析失败，请检查网络"
        msg.contains("timeout", ignoreCase = true) -> "请求超时，请检查网络后重试"
        msg.contains("Failed to connect", ignoreCase = true) -> "无法连接站点，请检查网络或稍后重试"
        msg.contains("Connection reset", ignoreCase = true) -> "连接被重置，站点可能限制了当前网络"
        else -> msg
    }
}

/** 列表封面解码的目标宽度：按 2 的幂采样，降低解码耗时与内存占用 */
private const val COVER_MAX_WIDTH = 480

/**
 * 图源加载失败态：在原错误文案下方补一行「需要登录 / 需要翻墙」的说明，
 * 需要登录的图源再给一个「登录」入口，直接跳到该图源的登录窗口。
 *
 * 推荐页、分类页、搜索页失败时统一走这里，避免每个页面各写一套判断。
 */
/**
 * 「该图源必须登录才能用」时，在页面正中给出的登录入口。
 *
 * 推荐 / 分类 / 搜索页遇到要登录的图源（[com.gcomic.app.data.online.SourceAccess] 判定的 needsLogin）时，
 * 页面往往是空的或只有失败提示，用户不知道该点哪里；这里统一在屏幕中间放一个按钮，
 * 直接跳到该图源的登录窗口（[com.gcomic.app.ui.screens.SourceLoginScreen]）。
 *
 * 只在「需要登录 + 尚未登录 + 该图源确实提供登录方式」三个条件同时成立时显示，
 * 登录完成后 [com.gcomic.app.data.online.SourceLogin.revision] 自增，本组件随之隐藏。
 */
@Composable
fun LoginRequiredPrompt(
    sourceId: String?,
    onOpenLogin: ((String) -> Unit)?,
    modifier: Modifier = Modifier,
    text: String = "该图源需要登录后使用"
) {
    val context = LocalContext.current
    val id = sourceId.orEmpty()
    val loginRevision = com.gcomic.app.data.online.SourceLogin.revision
    if (id.isBlank() || onOpenLogin == null) return
    val needsLogin = remember(id) {
        com.gcomic.app.data.online.SourceAccess.hintOf(id).needsLogin
    }
    val loginable = remember(id, loginRevision) {
        com.gcomic.app.data.online.SourceLogin.loginable(context, id)
    }
    val loggedIn = remember(id, loginRevision) {
        com.gcomic.app.data.online.SourceLogin.isLoggedIn(context, id)
    }
    if (!needsLogin || !loginable || loggedIn) return
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Surface(
            onClick = { onOpenLogin.invoke(id) },
            shape = RoundedCornerShape(18.dp),
            color = androidx.compose.material3.MaterialTheme.colorScheme.primary,
            shadowElevation = 6.dp
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    Icons.Filled.Login,
                    contentDescription = null,
                    tint = androidx.compose.ui.graphics.Color.White,
                    modifier = Modifier.size(18.dp)
                )
                Column {
                    Text(
                        text = "去登录",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = androidx.compose.ui.graphics.Color.White
                    )
                    Text(
                        text = text,
                        fontSize = 11.sp,
                        color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.85f)
                    )
                }
            }
        }
    }
}

@Composable
fun SourceFailureHint(
    sourceId: String?,
    error: String?,
    title: String = "加载失败",
    onRetry: () -> Unit,
    onOpenLogin: ((String) -> Unit)? = null,
    extraActionText: String? = null,
    onExtraAction: (() -> Unit)? = null,
    moreActionText: String? = null,
    onMoreAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val id = sourceId.orEmpty()
    val note = remember(id, error) { com.gcomic.app.data.online.SourceAccess.failureNote(id, error) }
    val loginable = remember(id) {
        id.isNotBlank() && com.gcomic.app.data.online.SourceLogin.loginable(context, id)
    }
    val detail = remember(error, note) {
        listOfNotNull(error?.takeIf { it.isNotBlank() }, note).joinToString("\n\n")
    }
    // 次要动作优先给「登录」，其余动作依次退到第三位，StateHint 最多承载三个动作
    val actions = ArrayList<Pair<String, () -> Unit>>(3)
    if (loginable && onOpenLogin != null) actions.add("登录" to { onOpenLogin.invoke(id) })
    if (!extraActionText.isNullOrBlank() && onExtraAction != null) actions.add(extraActionText to onExtraAction)
    if (!moreActionText.isNullOrBlank() && onMoreAction != null) actions.add(moreActionText to onMoreAction)
    StateHint(
        title = title,
        detail = detail.ifBlank { null },
        actionText = "重试",
        onAction = onRetry,
        secondaryActionText = actions.getOrNull(0)?.first,
        onSecondaryAction = actions.getOrNull(0)?.second,
        tertiaryActionText = actions.getOrNull(1)?.first,
        onTertiaryAction = actions.getOrNull(1)?.second,
        modifier = modifier
    )
}
