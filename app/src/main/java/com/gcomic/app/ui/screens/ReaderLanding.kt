package com.gcomic.app.ui.screens

/**
 * 阅读器落点换算（纯函数，便于单元测试）。
 *
 * 槽位布局约定（翻页模式）：
 * - slot 0            ：上一章的过渡页
 * - slot 1..pageCount ：本章真实页，第 p 页（0-based）= slot p + 1
 * - slot pageCount + 1：下一章的过渡页
 *
 * [initialPage] 为 -1 时表示「上一章的最后一页」，落点必须是本章最后一个真实页槽位（= pageCount），
 * 而不是第一个真实页；其余情况按 0-based 页码换算为 slot。
 */
internal fun resolveStartSlot(initialPage: Int, pageCount: Int): Int {
    if (pageCount <= 0) return 0
    return if (initialPage < 0) pageCount else (initialPage + 1).coerceIn(1, pageCount)
}

/** 落点对应的真实页下标（0-based）：与 [resolveStartSlot] 保持一致 */
internal fun resolveStartPageIndex(initialPage: Int, pageCount: Int): Int {
    if (pageCount <= 0) return 0
    return (resolveStartSlot(initialPage, pageCount) - 1).coerceIn(0, pageCount - 1)
}
