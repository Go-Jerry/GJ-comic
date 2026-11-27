package com.gcomic.app.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * 底导展开请求总线。
 *
 * 需求：底部导航栏只在内容可以继续滚动时收起；任何不可上下划动的页面（空态页、
 * 条目不足一屏的页面）都必须保持展开。
 *
 * 承载页面在判定自身内容无法滚动时调用 [requestExpand]，MainActivity 订阅
 * [expandRequest] 的变化后把 navBarCollapsed 重置为 false，避免上一页面
 * 滚动收起的状态残留到当前页面。
 */
object NavBarState {
    var expandRequest by mutableStateOf(0)
        private set

    fun requestExpand() {
        expandRequest++
    }
}