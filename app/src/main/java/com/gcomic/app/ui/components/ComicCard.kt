@file:OptIn(ExperimentalFoundationApi::class)

package com.gcomic.app.ui.components

import android.content.Context
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gcomic.app.data.CacheManager
import com.gcomic.app.data.Comic
import com.gcomic.app.data.ImageLoader

/** 异步加载封面图 */
@Composable
fun rememberCover(
    context: Context,
    path: String?,
    bucket: CacheManager.Bucket = CacheManager.Bucket.COVER
): ImageBitmap? {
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

/** 封面：有图显示图，无图显示渐变占位（标题首字） */
@Composable
fun ComicCover(
    coverPath: String?,
    title: String,
    modifier: Modifier = Modifier,
    bucket: CacheManager.Bucket = CacheManager.Bucket.COVER
) {
    val context = LocalContext.current
    val bitmap = rememberCover(context, coverPath, bucket)
    Box(
        modifier = modifier
            .aspectRatio(2f / 3f)
            .clip(RoundedCornerShape(10.dp))
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF0E9A4C), Color(0xFF0B7A3C))
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = title,
                modifier = Modifier.fillMaxSize(),
                contentScale = androidx.compose.ui.layout.ContentScale.Crop
            )
        } else {
            Text(
                text = title.take(1),
                color = Color.White,
                fontSize = 36.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

/** 书架/列表通用漫画卡片（支持多选态展示） */
@Composable
fun ComicCard(
    comic: Comic,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    selectionMode: Boolean = false,
    selected: Boolean = false,
    coverBucket: CacheManager.Bucket = CacheManager.Bucket.COVER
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
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box {
                ComicCover(comic.coverPath, comic.title, bucket = coverBucket)
                SelectionLayer(
                    selectionMode = selectionMode,
                    selected = selected,
                    modifier = Modifier.matchParentSize()
                )
            }
            Text(
                text = comic.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                // v2.1.18：书名由居中改为左对齐，与 OnlineComicCard 及历史页同一口径
                textAlign = TextAlign.Start,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp, start = 2.dp, end = 2.dp)
            )
            Text(
                text = "${comic.chapters.size} 话",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                // v2.1.18：话数行与书名同步左对齐，避免书名左、话数居中的错位
                textAlign = TextAlign.Start,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 2.dp, end = 2.dp, bottom = 2.dp)
            )
        }
    }
}

/** 渐变占位封面（用于发现页 mock） */
@Composable
fun GradientCover(
    title: String,
    tag: String,
    colors: List<Color>,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .aspectRatio(2f / 3f)
            .clip(RoundedCornerShape(10.dp))
            .background(Brush.verticalGradient(colors)),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = title.take(1),
                color = Color.White,
                fontSize = 34.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )
            Text(
                text = tag,
                color = Color.White.copy(alpha = 0.85f),
                fontSize = 11.sp,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
    }
}

/** 列表封面解码的目标宽度：按 2 的幂采样，降低解码耗时与内存占用 */
private const val COVER_MAX_WIDTH = 480
