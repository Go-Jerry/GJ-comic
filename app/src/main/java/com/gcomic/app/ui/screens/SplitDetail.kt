package com.gcomic.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import com.gcomic.app.data.FoldableLayout
import com.gcomic.app.data.HistoryItem
import com.gcomic.app.data.ReaderSettingsStore
import com.gcomic.app.ui.components.LocalCoverGridColumns
import com.gcomic.app.ui.components.Rdw

/**
 * 分栏来源：用户在哪个列表页点的书。决定左栏重新渲染哪一个列表页。
 *
 * 取值写入详情路由的可选 query 参数 `split`，空串表示保持原有的整屏详情页。
 */
object SplitOrigin {
    const val RECOMMEND = "recommend"
    const val CATEGORY = "category"
    const val SEARCH = "search"
    const val BOOKSHELF = "bookshelf"

    /** 是否为合法的分栏来源（脏参数直接退回整屏详情，不做分栏） */
    fun isKnown(value: String): Boolean = value == RECOMMEND || value == CATEGORY ||
        value == SEARCH || value == BOOKSHELF
}

/** 分栏右栏当前展示的书籍：本地收藏 / 已下载走本地详情，在线图源走在线详情 */
sealed interface SplitTarget {
    data class Local(val comicId: String) : SplitTarget
    data class Online(val sourceId: String, val pathWord: String) : SplitTarget
}

/** 左栏（列表）宽度占比：约 44%，保证窄栏内两本封面并排仍有足够宽度 */
const val SPLIT_LIST_WEIGHT = 0.44f

/** 左栏与右栏之间的竖向分隔线宽度 */
private val SPLIT_DIVIDER_WIDTH = 1.dp

/**
 * 本次详情页是否按分栏展示：来源合法 + 当前窗口处于折叠屏展开态（含「始终开启」设置）。
 *
 * 判定口径统一由 [FoldableLayout.splitEnabled] 提供；折叠（非展开）状态返回 false，
 * 详情页保持原有的整屏替换行为。
 */
@Composable
fun rememberSplitLayoutEnabled(origin: String): Boolean {
    val configuration = LocalConfiguration.current
    val foldableMode = ReaderSettingsStore.foldableMode
    return SplitOrigin.isKnown(origin) && FoldableLayout.splitEnabled(
        mode = foldableMode,
        widthDp = configuration.screenWidthDp,
        heightDp = configuration.screenHeightDp
    )
}

/**
 * 折叠屏展开态下的「左列表 + 右详情」两栏容器。
 *
 * 左栏固定按 [FoldableLayout.SPLIT_PANE_COLUMNS] 列渲染封面网格（通过
 * [LocalCoverGridColumns] 覆盖，列表页自身无需感知分栏），右栏显示被点书籍的详情页。
 */
@Composable
fun SplitDetailScaffold(
    listPane: @Composable () -> Unit,
    detailPane: @Composable () -> Unit
) {
    Row(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .weight(SPLIT_LIST_WEIGHT)
                .fillMaxHeight()
        ) {
            CompositionLocalProvider(
                // 分栏窄栏按「双页分屏」模式设置的每行封面数量排布
                LocalCoverGridColumns provides ReaderSettingsStore.gridColumnsSplit,
                content = listPane
            )
        }
        Box(
            modifier = Modifier
                .width(SPLIT_DIVIDER_WIDTH)
                .fillMaxHeight()
                .background(Rdw.Line)
        )
        Box(
            modifier = Modifier
                .weight(1f - SPLIT_LIST_WEIGHT)
                .fillMaxHeight()
        ) {
            detailPane()
        }
    }
}

/**
 * 分栏左栏：重建刚才点击的那个列表页（推荐 / 分类 / 搜索 / 书架）。
 *
 * 左栏内的点击不再走导航整屏跳转，而是回调给宿主替换右栏内容，
 * 这样左栏保持不动、右栏换书，返回键则整体退出分栏回到整屏列表。
 */
@Composable
fun SplitListPane(
    origin: String,
    onOpenOnline: (sourceId: String, pathWord: String) -> Unit,
    onOpenLocal: (comicId: String) -> Unit,
    onOpenWeb: (url: String, title: String) -> Unit = { _, _ -> },
    /**
     * 书架左栏首帧展示的页签（0 历史 / 1 收藏 / 2 最近更新）。
     * 由详情路由的 tab 参数带入，保证从历史或最近更新点进来后左栏仍停在同一页。
     */
    initialTab: Int = 1
) {
    when (origin) {
        SplitOrigin.RECOMMEND -> RecommendScreen(
            onOpenComic = { source, pathWord -> onOpenOnline(source.id, pathWord) }
        )

        SplitOrigin.CATEGORY -> CategoryScreen(
            onOpenComic = { source, pathWord -> onOpenOnline(source.id, pathWord) }
        )

        SplitOrigin.SEARCH -> DiscoverScreen(
            onOpenComic = { comic -> onOpenOnline(comic.sourceId, comic.pathWord) },
            onOpenWeb = onOpenWeb
        )

        SplitOrigin.BOOKSHELF -> BookshelfScreen(
            onComicClick = { comic -> onOpenLocal(comic.id) },
            onOnlineComicClick = { comic -> onOpenOnline(comic.sourceId, comic.pathWord) },
            onHistoryClick = { item: HistoryItem ->
                if (item.isLocal) onOpenLocal(item.comicId) else onOpenOnline(item.sourceId, item.comicId)
            },
            initialTab = initialTab
        )
    }
}
