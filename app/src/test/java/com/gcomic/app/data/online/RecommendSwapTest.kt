package com.gcomic.app.data.online

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/**
 * 「换一批」只换被点击分区的替换规则测试（1.4.8）。
 *
 * 方法名保持纯 ASCII：JUnit 生成的 XML 报告对非 ASCII 方法名处理不稳，会导致报告乱码。
 */
class RecommendSwapTest {

    private fun item(id: String) = RecommendItem(id = id, title = "t-$id")

    private fun section(id: Int, vararg ids: String) =
        RecommendSection(id = id, title = "s$id", items = ids.map(::item))

    /** 换批只替换目标分区，其余分区与顺序不变，且不就地修改原列表 */
    @Test
    fun swapReplacesOnlyTargetSection() {
        val a = section(1, "a1", "a2")
        val b = section(2, "b1", "b2")
        val c = section(3, "c1")
        val next = section(2, "b3", "b4", "b5")

        val result = RecommendSwap.apply(listOf(a, b, c), 2, next)

        assertEquals(3, result.size)
        assertSame(a, result[0])
        assertEquals(listOf("b3", "b4", "b5"), result[1].items.map { it.id })
        assertSame(c, result[2])
        // 原列表不被就地修改（界面 state 依赖新列表触发重组）
        assertEquals(listOf("b1", "b2"), b.items.map { it.id })
    }

    /** 没有更多内容（null / 空条目 / 分区不存在）时原样返回 */
    @Test
    fun swapKeepsListWhenNothingMore() {
        val sections = listOf(section(1, "a1"))
        val before = sections
        assertSame(before, RecommendSwap.apply(sections, 1, null))
        assertSame(before, RecommendSwap.apply(sections, 1, section(1)))
        assertSame(before, RecommendSwap.apply(sections, 99, section(99, "z1")))
    }
}
