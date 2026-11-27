package com.gcomic.app.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 阅读器跨章落点换算：确保「回到上一章」落在上一章最后一页，
 * 而「进入下一章 / 目录跳转」仍从各自目标页开始。
 */
class ReaderLandingTest {

    @Test
    fun prevChapterLandsOnLastPageSlot() {
        // initialPage < 0 表示上一章末页：槽位 = pageCount（末尾真实页），页下标 = pageCount - 1
        assertEquals(20, resolveStartSlot(-1, 20))
        assertEquals(19, resolveStartPageIndex(-1, 20))
    }

    @Test
    fun prevChapterLandsOnLastPageWhenOnlyOnePage() {
        assertEquals(1, resolveStartSlot(-1, 1))
        assertEquals(0, resolveStartPageIndex(-1, 1))
    }

    @Test
    fun normalPageMapsToOffsetSlot() {
        // 0-based 页码 -> 槽位 = page + 1
        assertEquals(1, resolveStartSlot(0, 20))
        assertEquals(0, resolveStartPageIndex(0, 20))
        assertEquals(6, resolveStartSlot(5, 20))
        assertEquals(5, resolveStartPageIndex(5, 20))
    }

    @Test
    fun outOfRangePageIsClamped() {
        assertEquals(20, resolveStartSlot(99, 20))
        assertEquals(19, resolveStartPageIndex(99, 20))
        // 负数一律视为「上一章末页」标记，不做页码解释
        assertEquals(20, resolveStartSlot(-2, 20))
        assertEquals(19, resolveStartPageIndex(-2, 20))
    }

    @Test
    fun emptyChapterIsSafe() {
        assertEquals(0, resolveStartSlot(-1, 0))
        assertEquals(0, resolveStartPageIndex(-1, 0))
    }
}
