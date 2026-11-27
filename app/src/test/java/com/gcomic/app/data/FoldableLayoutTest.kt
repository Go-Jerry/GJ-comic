package com.gcomic.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 折叠屏双页布局纯逻辑单测 */
class FoldableLayoutTest {

    @Test
    fun expandedFoldableIsDetected() {
        // 折叠屏展开：等效 690 x 829 dp（近方形，宽 >= 600）
        assertTrue(FoldableLayout.isExpandedLike(690, 829))
        // 折叠屏横屏展开：829 x 690 dp，宽高比 1.20，仍在阈值内
        assertTrue(FoldableLayout.isExpandedLike(829, 690))
    }

    @Test
    fun regularPhoneIsNotExpanded() {
        // 普通手机竖屏
        assertFalse(FoldableLayout.isExpandedLike(412, 915))
        // 普通手机横屏：宽足够但宽高比过大
        assertFalse(FoldableLayout.isExpandedLike(915, 412))
        // 平板横屏：宽高比超过阈值，不按折叠屏展开处理
        assertFalse(FoldableLayout.isExpandedLike(1280, 800))
    }

    @Test
    fun invalidSizeFallsBackToSinglePage() {
        assertFalse(FoldableLayout.isExpandedLike(0, 0))
        assertFalse(FoldableLayout.isExpandedLike(700, 0))
        assertFalse(FoldableLayout.isExpandedLike(-700, 800))
        assertFalse(FoldableLayout.shouldUseDualPage(FoldableMode.AUTO, 0, 0))
    }

    @Test
    fun manualModeOverridesDetection() {
        // 始终开启：窄屏也双页
        assertTrue(FoldableLayout.shouldUseDualPage(FoldableMode.FORCE_ON, 412, 915))
        // 始终关闭：展开也单页
        assertFalse(FoldableLayout.shouldUseDualPage(FoldableMode.FORCE_OFF, 690, 829))
        // 自动：按尺寸判定
        assertTrue(FoldableLayout.shouldUseDualPage(FoldableMode.AUTO, 690, 829))
        assertFalse(FoldableLayout.shouldUseDualPage(FoldableMode.AUTO, 412, 915))
    }

    @Test
    fun spreadCountRoundsUpForOddPages() {
        assertEquals(0, FoldableLayout.spreadCount(0))
        assertEquals(1, FoldableLayout.spreadCount(1))
        assertEquals(1, FoldableLayout.spreadCount(2))
        assertEquals(2, FoldableLayout.spreadCount(3))
        assertEquals(5, FoldableLayout.spreadCount(10))
    }

    @Test
    fun pageToSpreadMapping() {
        assertEquals(0, FoldableLayout.spreadIndexOfPage(0))
        assertEquals(0, FoldableLayout.spreadIndexOfPage(1))
        assertEquals(1, FoldableLayout.spreadIndexOfPage(2))
        assertEquals(1, FoldableLayout.spreadIndexOfPage(3))
        assertEquals(0, FoldableLayout.firstPageOfSpread(0))
        assertEquals(2, FoldableLayout.firstPageOfSpread(1))
        assertEquals(4, FoldableLayout.firstPageOfSpread(2))
    }

    @Test
    fun pageRangeHandlesLastSinglePageSpread() {
        // 5 页：spread 0 -> 0..1, spread 1 -> 2..3, spread 2 -> 4..4
        assertEquals(0..1, FoldableLayout.pageRangeOfSpread(0, 5))
        assertEquals(2..3, FoldableLayout.pageRangeOfSpread(1, 5))
        assertEquals(4..4, FoldableLayout.pageRangeOfSpread(2, 5))
        // 越界屏幕返回空区间
        assertTrue(FoldableLayout.pageRangeOfSpread(3, 5).isEmpty())
        assertTrue(FoldableLayout.pageRangeOfSpread(0, 0).isEmpty())
    }

    @Test
    fun rightToLeftReversesSpreadOrder() {
        assertEquals(listOf(0, 1), FoldableLayout.spreadPageOrder(0, 10, false))
        assertEquals(listOf(1, 0), FoldableLayout.spreadPageOrder(0, 10, true))
        // 末尾单页屏反转后仍只有一页
        assertEquals(listOf(4), FoldableLayout.spreadPageOrder(2, 5, true))
        assertTrue(FoldableLayout.spreadPageOrder(9, 5, false).isEmpty())
    }

    @Test
    fun pagesPerScreenFollowsMode() {
        assertEquals(2, FoldableLayout.pagesPerScreen(true))
        assertEquals(1, FoldableLayout.pagesPerScreen(false))
    }

    @Test
    fun columnsAndStepFollowSpreadStep() {
        // 展开态双页：一次两页 2 列 2 步，前后移动一页 2 列 1 步，整屏一页 1 列 1 步
        assertEquals(2, FoldableLayout.columns(SpreadStep.TWO_PAGES, true))
        assertEquals(2, FoldableLayout.stepPages(SpreadStep.TWO_PAGES, true))
        assertEquals(2, FoldableLayout.columns(SpreadStep.ONE_PAGE, true))
        assertEquals(1, FoldableLayout.stepPages(SpreadStep.ONE_PAGE, true))
        assertEquals(1, FoldableLayout.columns(SpreadStep.SINGLE_PAGE, true))
        assertEquals(1, FoldableLayout.stepPages(SpreadStep.SINGLE_PAGE, true))
        // 非展开态一律单页单步
        assertEquals(1, FoldableLayout.columns(SpreadStep.TWO_PAGES, false))
        assertEquals(1, FoldableLayout.stepPages(SpreadStep.TWO_PAGES, false))
    }

    @Test
    fun screenCountFollowsStepPages() {
        assertEquals(0, FoldableLayout.screenCount(0, 2))
        assertEquals(5, FoldableLayout.screenCount(10, 2))
        assertEquals(2, FoldableLayout.screenCount(3, 2))
        // 每次移动一页：屏数等于页数
        assertEquals(10, FoldableLayout.screenCount(10, 1))
    }

    @Test
    fun onePageStepScreensOverlapByOnePage() {
        // 5 页、每次移动一页：屏 0 -> 0..1，屏 1 -> 1..2，屏 4 -> 4..4
        assertEquals(0..1, FoldableLayout.pageRangeOfScreen(0, 5, stepPages = 1, columns = 2))
        assertEquals(1..2, FoldableLayout.pageRangeOfScreen(1, 5, stepPages = 1, columns = 2))
        assertEquals(3..4, FoldableLayout.pageRangeOfScreen(3, 5, stepPages = 1, columns = 2))
        assertEquals(4..4, FoldableLayout.pageRangeOfScreen(4, 5, stepPages = 1, columns = 2))
        assertTrue(FoldableLayout.pageRangeOfScreen(5, 5, stepPages = 1, columns = 2).isEmpty())
        // 页码与屏幕下标互为反函数
        assertEquals(0, FoldableLayout.screenIndexOfPage(0, 1))
        assertEquals(3, FoldableLayout.screenIndexOfPage(3, 1))
        assertEquals(3, FoldableLayout.firstPageOfScreen(3, 1))
        // 从右往左阅读时先读页在右侧
        assertEquals(listOf(1, 0), FoldableLayout.pageOrderOfScreen(0, 5, 1, 2, true))
    }

    @Test
    fun singleColumnShowsOnePagePerScreen() {
        assertEquals(0..0, FoldableLayout.pageRangeOfScreen(0, 5, stepPages = 1, columns = 1))
        assertEquals(4..4, FoldableLayout.pageRangeOfScreen(4, 5, stepPages = 1, columns = 1))
        assertEquals(listOf(3), FoldableLayout.pageOrderOfScreen(3, 5, 1, 1, true))
    }

    @Test
    fun coverGridColumnsFollowExpandedState() {
        // 折叠屏展开：封面网格横向同屏 4 本
        assertEquals(4, FoldableLayout.gridColumns(true))
        assertEquals(FoldableLayout.GRID_COLUMNS_EXPANDED, FoldableLayout.gridColumns(true))
        // 非展开：保持原有 3 本
        assertEquals(3, FoldableLayout.gridColumns(false))
        assertEquals(FoldableLayout.GRID_COLUMNS_FOLDED, FoldableLayout.gridColumns(false))
    }

    @Test
    fun coverGridColumnsFollowWindowSize() {
        // 折叠屏展开（690 x 829 dp）4 本
        assertEquals(4, FoldableLayout.gridColumnsFor(690, 829))
        // 折叠屏横屏展开（829 x 690 dp，宽高比 1.20）同样 4 本
        assertEquals(4, FoldableLayout.gridColumnsFor(829, 690))
        // 普通手机竖屏 / 横屏、平板横屏一律 3 本
        assertEquals(3, FoldableLayout.gridColumnsFor(412, 915))
        assertEquals(3, FoldableLayout.gridColumnsFor(915, 412))
        assertEquals(3, FoldableLayout.gridColumnsFor(1280, 800))
        // 尺寸异常（0 或负值）安全兜底为 3 本
        assertEquals(3, FoldableLayout.gridColumnsFor(0, 0))
        assertEquals(3, FoldableLayout.gridColumnsFor(-700, 800))
        assertEquals(3, FoldableLayout.gridColumnsFor(700, 0))
    }

    @Test
    fun splitPaneAlwaysTwoColumns() {
        // 详情分栏：左栏窄栏固定 2 本一行，与窗口是否展开无关
        assertEquals(2, FoldableLayout.SPLIT_PANE_COLUMNS)
        assertEquals(2, FoldableLayout.gridColumnsFor(690, 829, splitPane = true))
        assertEquals(2, FoldableLayout.gridColumnsFor(829, 690, splitPane = true))
        assertEquals(2, FoldableLayout.gridColumnsFor(412, 915, splitPane = true))
        assertEquals(2, FoldableLayout.gridColumnsFor(1280, 800, splitPane = true))
        // 尺寸异常时窄栏同样保持 2 列，不退回整屏的兜底 3 列
        assertEquals(2, FoldableLayout.gridColumnsFor(0, 0, splitPane = true))
        assertEquals(2, FoldableLayout.gridColumnsFor(700, 0, splitPane = true))
        // 不传 splitPane 时保持原口径，分栏改造不影响整屏列表
        assertEquals(4, FoldableLayout.gridColumnsFor(690, 829, splitPane = false))
        assertEquals(3, FoldableLayout.gridColumnsFor(412, 915, splitPane = false))
    }

    @Test
    fun splitEnabledOnlyWhenExpanded() {
        // 展开态启用左右分栏
        assertTrue(FoldableLayout.splitEnabled(FoldableMode.AUTO, 690, 829))
        assertTrue(FoldableLayout.splitEnabled(FoldableMode.AUTO, 829, 690))
        // 折叠（非展开）状态维持原有整屏跳转
        assertFalse(FoldableLayout.splitEnabled(FoldableMode.AUTO, 412, 915))
        assertFalse(FoldableLayout.splitEnabled(FoldableMode.AUTO, 915, 412))
        assertFalse(FoldableLayout.splitEnabled(FoldableMode.AUTO, 1280, 800))
        // 手动开关跟随阅读器折叠屏模式设置
        assertTrue(FoldableLayout.splitEnabled(FoldableMode.FORCE_ON, 412, 915))
        assertFalse(FoldableLayout.splitEnabled(FoldableMode.FORCE_OFF, 690, 829))
        // 尺寸无效时不分栏，保持整屏详情
        assertFalse(FoldableLayout.splitEnabled(FoldableMode.AUTO, 0, 0))
        assertFalse(FoldableLayout.splitEnabled(FoldableMode.AUTO, 700, 0))
    }

    @Test
    fun pageOrderOfWindowSupportsSinglePageStep() {
        // 单页步进：起页可为奇数（2-3 → 3-4），一屏仍并排两页
        assertEquals(listOf(0, 1), FoldableLayout.pageOrderOfWindow(0, 10, 2, false))
        assertEquals(listOf(2, 3), FoldableLayout.pageOrderOfWindow(2, 10, 2, false))
        assertEquals(listOf(3, 4), FoldableLayout.pageOrderOfWindow(3, 10, 2, false))
        // 起页越界时夹到末页，只返回剩余页
        assertEquals(listOf(9), FoldableLayout.pageOrderOfWindow(9, 10, 2, false))
        assertEquals(listOf(9), FoldableLayout.pageOrderOfWindow(12, 10, 2, false))
        // 反向越界夹到首页
        assertEquals(listOf(0, 1), FoldableLayout.pageOrderOfWindow(-3, 10, 2, false))
        // 从右往左阅读：先读页排右侧
        assertEquals(listOf(4, 3), FoldableLayout.pageOrderOfWindow(3, 10, 2, true))
        // 整屏单页时只返回一页
        assertEquals(listOf(3), FoldableLayout.pageOrderOfWindow(3, 10, 1, false))
        // 非法入参返回空
        assertEquals(emptyList<Int>(), FoldableLayout.pageOrderOfWindow(0, 0, 2, false))
        assertEquals(emptyList<Int>(), FoldableLayout.pageOrderOfWindow(0, 10, 0, false))
    }

    @Test
    fun singlePageOffsetKeepsScreenAlignment() {
        // 双页「一次翻两页」：整屏步进 2，侧边按钮单页偏移后起页 = 屏下标 × 2 + 偏移
        assertEquals(2, FoldableLayout.stepPages(SpreadStep.TWO_PAGES, true))
        assertEquals(1, FoldableLayout.stepPages(SpreadStep.SINGLE_PAGE, true))
        // 屏 1（起页 2）在偏移 1 时起页变 3，即 2-3 → 3-4 的单页推进
        val screenStart = FoldableLayout.firstPageOfScreen(1, 2)
        assertEquals(2, screenStart)
        assertEquals(3, screenStart + 1)
        // 起页 4 跨到屏 2（起页 4、偏移 0）
        val crossStart = FoldableLayout.firstPageOfScreen(1, 2) + 1 + 1
        assertEquals(2, FoldableLayout.screenIndexOfPage(crossStart, 2))
        assertEquals(0, crossStart % 2)
    }
}
