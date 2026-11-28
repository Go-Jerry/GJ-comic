package com.gcomic.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 书架批量检查更新的时间预算（[UpdateScanBudget]）单测。
 *
 * 关注点：总超时必须与待检查书籍数量正相关、受上下限约束，
 * 且单本上限不得超过「只有一本书」时的总预算（否则单本兜底永远轮不到）。
 */
class UpdateScanBudgetTest {

    @Test
    fun totalTimeoutMs_emptyShelfUsesMinimum() {
        assertEquals(UpdateScanBudget.MIN_MS, UpdateScanBudget.totalTimeoutMs(0))
    }

    @Test
    fun totalTimeoutMs_negativeCountTreatedAsEmpty() {
        assertEquals(UpdateScanBudget.totalTimeoutMs(0), UpdateScanBudget.totalTimeoutMs(-5))
    }

    @Test
    fun totalTimeoutMs_growsWithBookCount() {
        val small = UpdateScanBudget.totalTimeoutMs(20)
        val medium = UpdateScanBudget.totalTimeoutMs(60)
        val large = UpdateScanBudget.totalTimeoutMs(200)
        assertTrue("书籍越多总超时应越长", small < medium && medium < large)
    }

    @Test
    fun totalTimeoutMs_extraBooksAddPerBookBudget() {
        val base = UpdateScanBudget.totalTimeoutMs(100)
        val extra = UpdateScanBudget.totalTimeoutMs(150)
        assertEquals(UpdateScanBudget.PER_BOOK_MS * 50L, extra - base)
    }

    @Test
    fun totalTimeoutMs_hugeShelfIsCapped() {
        assertEquals(UpdateScanBudget.MAX_MS, UpdateScanBudget.totalTimeoutMs(100_000))
    }

    @Test
    fun minBudget_notBelowBase() {
        assertTrue(UpdateScanBudget.MIN_MS >= UpdateScanBudget.BASE_MS)
    }

    @Test
    fun perBookTimeout_smallerThanSingleBookTotal() {
        assertTrue("单本上限必须为正", UpdateScanBudget.perBookTimeoutMs > 0L)
        assertTrue(
            "单本上限不得超过单本时的总预算",
            UpdateScanBudget.perBookTimeoutMs <= UpdateScanBudget.totalTimeoutMs(1)
        )
    }
}
