package com.gcomic.app.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gcomic.app.data.online.OnlineComic
import com.gcomic.app.data.online.SourceStore
import com.gcomic.app.ui.components.InfoDot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull

/** 单个图源在跨源搜索里的结果 */
private data class SourceHits(
    val sourceId: String,
    val sourceName: String,
    val items: List<OnlineComic>,
    val error: String?
)

/**
 * 跨源「同名作品」搜索：把当前作品名拿到**其它已启用图源**里同时搜一遍，
 * 直接告诉用户这部漫画在哪些源能看、点一下就跳过去。
 *
 * 用于站点侧硬限制无法绕过的场景，例如：
 * - 再漫画把作品标记为「仅限 App 内阅读」：章节列表与图片接口都返回「漫画不存在或已被删除」，
 *   这是站方限制，客户端侧无法合法获取，只能换源；
 * - 哔哩哔哩漫画接口被风控（code=99）时，搜索走不通，同样可以靠其它源兜底。
 *
 * 注意：这里只做「按标题在其它源搜索」，不伪造任何作品，也不做跨站 id 猜测。
 */
@Composable
fun CrossSourceSearchDialog(
    keyword: String,
    /** 排除的图源（通常是当前已确认看不了的那一个） */
    excludeSourceId: String?,
    onDismiss: () -> Unit,
    /** 点击某个命中条目：图源 id + 该源内的作品标识 */
    onOpen: (sourceId: String, pathWord: String) -> Unit
) {
    val context = LocalContext.current
    var results by remember(keyword, excludeSourceId) { mutableStateOf<List<SourceHits>?>(null) }
    var reloadTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(keyword, excludeSourceId, reloadTick) {
        results = null
        val sources = SourceStore.enabled(context).filter { it.id != excludeSourceId }
        if (sources.isEmpty()) {
            results = emptyList()
            return@LaunchedEffect
        }
        results = coroutineScope {
            sources.map { src ->
                async(Dispatchers.IO) {
                    runCatching {
                        // 单源最多等 12 秒：某个源卡住不能拖住整个弹窗
                        withTimeoutOrNull(12_000L) { src.search(keyword, 0) } ?: emptyList()
                    }.fold(
                        onSuccess = { list ->
                            SourceHits(src.id, src.name, list.take(SHOW_PER_SOURCE), null)
                        },
                        onFailure = { e ->
                            SourceHits(src.id, src.name, emptyList(), friendlyMessage(e))
                        }
                    )
                }
            }.awaitAll()
        }
    }

    val loaded = results
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "在其它图源找「$keyword」",
                    modifier = Modifier.weight(1f, fill = false),
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.size(6.dp))
                InfoDot("当前图源看不了这部作品，这里同时在其它已启用图源里搜同名作品")
            }
        },
        text = {
            when {
                loaded == null -> Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Text("正在其它图源搜索…", fontSize = 13.sp, modifier = Modifier.padding(start = 10.dp))
                }

                loaded.isEmpty() -> Text(
                    "没有其它已启用的图源可选，先到「我的 → 图源」里勾选几个图源再试",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                else -> LazyColumn(
                    modifier = Modifier.heightIn(max = 380.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(loaded) { group ->
                        Column {
                            Text(
                                "${group.sourceName}（${group.items.size}${if (group.items.isEmpty()) "" else "+"}）",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            when {
                                group.items.isNotEmpty() -> group.items.forEach { comic ->
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = 6.dp)
                                            .clickable { onOpen(group.sourceId, comic.pathWord) }
                                    ) {
                                        Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                                            Text(
                                                comic.title,
                                                fontSize = 13.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            val sub = listOf(comic.author, comic.updated)
                                                .filter { it.isNotBlank() }
                                                .joinToString(" · ")
                                            if (sub.isNotEmpty()) {
                                                Text(
                                                    sub,
                                                    fontSize = 11.sp,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }
                                }

                                group.error != null -> Text(
                                    group.error,
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )

                                else -> Text(
                                    "没有搜到同名作品",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { reloadTick++ }) { Text("重新搜索") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        }
    )
}

/** 每个图源展示的命中条数上限 */
private const val SHOW_PER_SOURCE = 5
