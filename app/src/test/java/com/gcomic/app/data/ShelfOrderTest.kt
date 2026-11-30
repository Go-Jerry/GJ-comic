package com.gcomic.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/** 书架手动排序与在线收藏两层排序算法的纯 JVM 单元测试（[ShelfOrder]） */
class ShelfOrderTest {

    @Test
    fun apply_emptyOrderKeepsOriginalList() {
        val items = listOf("a", "b", "c")
        assertSame("顺序表为空时必须原样返回（不重排）", items, ShelfOrder.apply(emptyList(), items) { it })
    }

    @Test
    fun apply_emptyItemsKeepsEmptyList() {
        assertEquals(emptyList<String>(), ShelfOrder.apply(listOf("a", "b"), emptyList<String>()) { it })
    }

    @Test
    fun apply_reordersBySavedOrder() {
        assertEquals(
            listOf("c", "a", "b"),
            ShelfOrder.apply(listOf("c", "a", "b"), listOf("a", "b", "c")) { it }
        )
    }

    @Test
    fun apply_appendsUnregisteredItemsKeepingRelativeOrder() {
        // 已登记：c(0)、a(1)；未登记 b、d 按原相对顺序排在已登记之后
        assertEquals(
            listOf("c", "a", "b", "d"),
            ShelfOrder.apply(listOf("c", "a"), listOf("a", "b", "c", "d")) { it }
        )
    }

    @Test
    fun mergeToFront_movesKeysToHeadKeepingRestOrder() {
        assertEquals(
            listOf("d", "a", "b", "c"),
            ShelfOrder.mergeToFront(listOf("a", "b", "c", "d"), listOf("d"))
        )
    }

    @Test
    fun mergeToFront_multipleKeysKeepGivenOrderAndAppendNewOnes() {
        // e 尚未登记：按给定顺序排在已登记条目之前，其余条目 a / b / c 保持原相对顺序
        assertEquals(
            listOf("e", "d", "a", "b", "c"),
            ShelfOrder.mergeToFront(listOf("a", "b", "c", "d"), listOf("e", "d"))
        )
    }

    @Test
    fun mergeToFront_emptyKeysKeepsOrder() {
        val order = listOf("a", "b")
        assertEquals(order, ShelfOrder.mergeToFront(order, emptyList()))
    }

    @Test
    fun apply_ignoresSavedKeysNoLongerPresent() {
        // 顺序表里含已删除的条目 "gone"，不应影响其余条目排序
        assertEquals(
            listOf("c", "b", "a"),
            ShelfOrder.apply(listOf("gone", "c", "b", "a"), listOf("a", "b", "c")) { it }
        )
    }

    @Test
    fun orderOnline_updatingLayerKeepsPinnedOrder() {
        // pinned 顺序 c→a；只有 a 还有更新 → 第一层只有 a，其余全部进第二层
        val order = ShelfOrder.orderOnline(
            pinned = listOf("c", "a"),
            updated = setOf("a"),
            base = listOf("c", "a", "b")
        ) { it }
        assertEquals(listOf("a"), order.updating)
        assertEquals(listOf("c", "b"), order.rest)
        assertEquals(listOf("a", "c", "b"), order.concat())
    }

    @Test
    fun orderOnline_updatedKeyNotInPinnedAppendsAfterPinnedOnes() {
        val order = ShelfOrder.orderOnline(
            pinned = listOf("b"),
            updated = setOf("b", "z"),
            base = listOf("a", "b", "z", "n")
        ) { it }
        assertEquals(listOf("b", "z"), order.updating)
        assertEquals(listOf("a", "n"), order.rest)
    }

    @Test
    fun orderOnline_threeOpKindsShareSecondLayerSortedByTimeDesc() {
        // 阅读(read)、刚取消更新(seen)、新收藏(new) 三类同等级，按各自最后一次操作时间倒序
        val lastOps = mapOf("seen" to 300L, "new" to 200L, "read" to 100L)
        val order = ShelfOrder.orderOnline(
            pinned = emptyList(),
            updated = emptySet(),
            base = listOf("a", "b", "c", "read", "seen", "new"),
            lastOps = lastOps
        ) { it }
        assertEquals(emptyList<String>(), order.updating)
        assertEquals(listOf("seen", "new", "read", "a", "b", "c"), order.rest)
    }

    @Test
    fun orderOnline_noOpTimeItemsKeepBaseOrderAtTail() {
        // 无任何操作时间的收藏按原顺序排在最后，不被时间戳打乱
        val order = ShelfOrder.orderOnline(
            pinned = emptyList(),
            updated = emptySet(),
            base = listOf("n1", "x", "n2", "y"),
            lastOps = mapOf("y" to 10L, "x" to 20L)
        ) { it }
        assertEquals(listOf("x", "y", "n1", "n2"), order.concat())
    }

    @Test
    fun orderOnline_clearedUpdateJoinsSecondLayerByTimeNotPinnedBlock() {
        // a、b、c 同时有更新且置顶 a→b→c；取消 b 的更新状态后 b 带着时间戳进入第二层，
        // 不再占「有更新」块，也不会回弹到手动排序的原始位置
        val before = ShelfOrder.orderOnline(
            pinned = listOf("a", "b", "c"),
            updated = setOf("a", "b", "c"),
            base = listOf("a", "b", "c", "n1", "n2")
        ) { it }
        assertEquals(listOf("a", "b", "c"), before.updating)

        val after = ShelfOrder.orderOnline(
            pinned = listOf("a", "b", "c"),
            updated = setOf("a", "c"),
            base = listOf("a", "b", "c", "n1", "n2"),
            lastOps = mapOf("b" to 999L)
        ) { it }
        assertEquals(listOf("a", "c"), after.updating)
        assertEquals(listOf("b", "n1", "n2"), after.rest)
        assertEquals(listOf("a", "c", "b", "n1", "n2"), after.concat())
    }

    @Test
    fun orderOnline_newFavoriteRanksByTimeAheadOfOlderOps() {
        // 新收藏 nf 时间最新，应排在第二层最前，但仍位于「有更新」块之后
        val order = ShelfOrder.orderOnline(
            pinned = listOf("a"),
            updated = setOf("a"),
            base = listOf("nf", "a", "old1", "old2"),
            lastOps = mapOf("nf" to 900L, "old1" to 500L, "old2" to 100L)
        ) { it }
        assertEquals(listOf("a"), order.updating)
        assertEquals(listOf("nf", "old1", "old2"), order.rest)
        assertEquals(listOf("a", "nf", "old1", "old2"), order.concat())
    }

    @Test
    fun orderOnline_updatingItemExcludedFromSecondLayerEvenWithOpTime() {
        // 仍有更新的书即使有时间戳也只出现在第一层，不得重复进入第二层
        val order = ShelfOrder.orderOnline(
            pinned = listOf("a"),
            updated = setOf("a"),
            base = listOf("a", "b"),
            lastOps = mapOf("a" to 100L, "b" to 200L)
        ) { it }
        assertEquals(listOf("a"), order.updating)
        assertEquals(listOf("b"), order.rest)
    }

    @Test
    fun orderOnline_pinnedItemNoLongerFavoritedIsDropped() {
        // "gone" 已取消收藏但置顶列表仍有残留：不得出现，也不得把其余条目打成第二层头部
        val order = ShelfOrder.orderOnline(
            pinned = listOf("gone", "a"),
            updated = setOf("gone"),
            base = listOf("a", "b")
        ) { it }
        assertEquals(emptyList<String>(), order.updating)
        assertEquals(listOf("a", "b"), order.rest)
    }

    @Test
    fun orderOnline_emptyBaseReturnsEmptyLayers() {
        val order = ShelfOrder.orderOnline(
            pinned = listOf("a"),
            updated = setOf("a"),
            base = emptyList<String>(),
            lastOps = mapOf("a" to 1L)
        ) { it }
        assertEquals(emptyList<String>(), order.updating)
        assertEquals(emptyList<String>(), order.rest)
    }

    @Test
    fun mergeTimes_takesLatestPerKey() {
        // 阅读时间与打点时间取较大值：同一本书分别命中两类操作时不丢最新时间
        val merged = ShelfOrder.mergeTimes(
            mapOf("a" to 100L, "b" to 300L),
            mapOf("a" to 200L, "c" to 50L)
        )
        assertEquals(200L, merged["a"])
        assertEquals(300L, merged["b"])
        assertEquals(50L, merged["c"])
    }

    @Test
    fun mergeTimes_emptySidesReturnOtherSide() {
        val ops = mapOf("a" to 1L)
        assertSame(ops, ShelfOrder.mergeTimes(ops, emptyMap()))
        assertSame(ops, ShelfOrder.mergeTimes(emptyMap(), ops))
    }

    @Test
    fun withoutKeys_dropsGivenKeysKeepingOrder() {
        assertEquals(listOf("a", "c"), ShelfOrder.withoutKeys(listOf("a", "b", "c"), listOf("b")))
    }

    @Test
    fun withoutKeys_noMatchKeepsSameOrder() {
        val order = listOf("a", "b")
        assertEquals(order, ShelfOrder.withoutKeys(order, listOf("z")))
    }

    @Test
    fun mergeHold_keepsPinnedOrderThenAppendsRemaining() {
        // 位置锁定顺序优先沿用「因更新置顶」的先后，未登记的按传入顺序补在其后并去重
        assertEquals(
            listOf("a", "b", "c"),
            ShelfOrder.mergeHold(
                pinned = listOf("a", "b", "x"),
                hold = listOf("c"),
                keys = listOf("a", "b", "c", "a")
            )
        )
    }

    @Test
    fun mergeHold_emptyTargetsKeepsExistingHold() {
        val hold = listOf("a")
        assertEquals(hold, ShelfOrder.mergeHold(emptyList(), hold, emptyList()))
    }

    @Test
    fun orderOnline_holdKeepsClearedComicInPlace() {
        // 清除更新状态：封面角标消失（updated 变空），但书必须停在与「有更新」时完全一致的位置
        val base = listOf("a", "b", "c", "d")
        val before = ShelfOrder.orderOnline(
            pinned = listOf("c"),
            updated = setOf("c"),
            base = base
        ) { it }.concat()
        assertEquals(listOf("c", "a", "b", "d"), before)

        val after = ShelfOrder.orderOnline(
            pinned = listOf("c"),
            updated = emptySet(),
            base = base,
            hold = listOf("c")
        ) { it }.concat()
        assertEquals("清除更新标识后书架位置不得变化", before, after)
    }

    @Test
    fun orderOnline_withoutHoldClearedComicMovesBack() {
        // 反证：没有位置锁定时，清掉更新状态会把书从第一层挪回原位（旧行为）
        val after = ShelfOrder.orderOnline(
            pinned = listOf("c"),
            updated = emptySet(),
            base = listOf("a", "b", "c", "d")
        ) { it }.concat()
        assertEquals(listOf("a", "b", "c", "d"), after)
    }

    @Test
    fun orderOnline_holdKeepsRecentlyUpdatedEntry() {
        // 「最近更新」两本都被清掉标识后，两本的相对先后同样不得改变
        val base = listOf("a", "b", "c", "d", "e")
        val before = ShelfOrder.orderOnline(
            pinned = listOf("d", "b"),
            updated = setOf("b", "d"),
            base = base
        ) { it }.concat()
        assertEquals(listOf("d", "b", "a", "c", "e"), before)

        val after = ShelfOrder.orderOnline(
            pinned = listOf("d", "b"),
            updated = emptySet(),
            base = base,
            hold = listOf("d", "b")
        ) { it }.concat()
        assertEquals("最近更新的顺序与项目都不得变化", before, after)
    }

}
