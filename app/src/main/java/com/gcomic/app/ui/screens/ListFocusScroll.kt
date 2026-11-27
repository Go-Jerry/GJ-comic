package com.gcomic.app.ui.screens

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState

/**
 * 把「当前打开详情的那本书」所在的那一排顶到列表第一排（首行）。
 *
 * 实现要点：用可见条目的 key 反查它在列表里的下标，再由 LazyGrid/LazyList 自己滚动。
 * 这样不需要各页面另外推算「筛选面板 + 结果标题 + 分组标题」等头部条目带来的下标偏移，
 * 分类页、搜索页、书架页（含收藏分组）都能共用同一份逻辑。
 *
 * 目标条目当前不在可见范围（被关键字过滤、所在分组被收起、还没滚动到那一屏等）时不滚动，
 * 避免把列表滚到一个与用户当前操作无关的位置。
 */
suspend fun LazyGridState.scrollVisibleKeyToFirstRow(key: Any?) {
    if (key == null) return
    val info = layoutInfo.visibleItemsInfo.firstOrNull { it.key == key } ?: return
    animateScrollToItem(info.index)
}

/** [LazyListState] 版本，语义同上（推荐页等纵向列表使用） */
suspend fun LazyListState.scrollVisibleKeyToFirstRow(key: Any?) {
    if (key == null) return
    val info = layoutInfo.visibleItemsInfo.firstOrNull { it.key == key } ?: return
    animateScrollToItem(info.index)
}
