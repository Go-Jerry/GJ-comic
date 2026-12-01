package com.gcomic.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 横向页面自动识别与分屏槽位规划纯逻辑单测 */
class PageSpreadTest {

    @Test
    fun landscapeDetectionUsesWidthGreaterThanHeight() {
        // 宽严格大于高才算横图
        assertTrue(PageSpread.isLandscape(1200, 800))
        assertTrue(PageSpread.isLandscape(2, 1))
        // 正方图按纵向处理，避免把方图也独占一屏
        assertFalse(PageSpread.isLandscape(800, 800))
        assertFalse(PageSpread.isLandscape(800, 1200))
        // 宽高未解码（0）或异常（负数）一律按纵向处理
        assertFalse(PageSpread.isLandscape(0, 0))
        assertFalse(PageSpread.isLandscape(1200, 0))
        assertFalse(PageSpread.isLandscape(-1200, 800))
    }

    @Test
    fun windowSizeGivesLandscapePageItsOwnSlotOnly() {
        // v2.1.19：横图只落在「独占整屏」这一种槽位里，绝不与纵向页并排。
        // 第 2 页是横图时，起页 0 的窗口只能是 1（否则横图先在并排屏出现一次、再独占屏出现一次，
        // 相邻两屏就都含这一张页面）
        val landscape = setOf(1)
        assertEquals(1, PageSpread.windowSize(0, 6, 2) { it in landscape })
        // 起页本身是横图 → 独占屏
        assertEquals(1, PageSpread.windowSize(1, 6, 2) { it in landscape })
        // 与横图无关的两张纵向页仍并排两页
        assertEquals(2, PageSpread.windowSize(2, 6, 2) { it in landscape })
        // 下一页是横图时，本屏同样退成单页，把横图留给下一槽位
        val landscapeAt3 = setOf(3)
        assertEquals(2, PageSpread.windowSize(0, 6, 2) { it in landscapeAt3 })
        assertEquals(1, PageSpread.windowSize(2, 6, 2) { it in landscapeAt3 })
        assertEquals(1, PageSpread.windowSize(3, 6, 2) { it in landscapeAt3 })
    }

    @Test
    fun singleColumnAlwaysOnePage() {
        // 整屏单页排版（双页关闭 / 折叠屏折叠）恒为 1 页，与横图识别无关
        assertEquals(1, PageSpread.windowSize(0, 6, 1) { false })
        assertEquals(1, PageSpread.windowSize(0, 6, 1) { true })
    }

    @Test
    fun windowSizeHandlesBounds() {
        // 越界 / 空章返回 0，避免异步解码期间页数变化导致越界访问
        assertEquals(0, PageSpread.windowSize(0, 0, 2) { false })
        assertEquals(0, PageSpread.windowSize(-1, 5, 2) { false })
        assertEquals(0, PageSpread.windowSize(5, 5, 2) { false })
        // 末页只剩一页
        assertEquals(1, PageSpread.windowSize(4, 5, 2) { false })
    }

    @Test
    fun planKeepsDualPageWhenNoLandscape() {
        // 全纵向：与 v2.1.15 一致，一次翻两页均分
        val plan = PageSpread.plan(pageCount = 5, columns = 2, stepPages = 2) { false }
        assertEquals(3, plan.screenCount)
        assertEquals(listOf(0, 2, 4), (0 until plan.screenCount).map { plan.startOf(it) })
        assertEquals(listOf(2, 2, 1), (0 until plan.screenCount).map { plan.sizeOf(it) })
        // 页到槽位：同屏两页落同一槽位
        assertEquals(0, plan.screenOf(0))
        assertEquals(0, plan.screenOf(1))
        assertEquals(1, plan.screenOf(2))
        assertEquals(2, plan.screenOf(4))
    }

    @Test
    fun planGivesLandscapePageItsOwnScreen() {
        // 第 2 页横图：屏序变为 0-1 | 2 | 3-4
        val plan = PageSpread.plan(pageCount = 5, columns = 2, stepPages = 2) { it == 2 }
        assertEquals(3, plan.screenCount)
        assertEquals(listOf(0, 2, 3), (0 until plan.screenCount).map { plan.startOf(it) })
        assertEquals(listOf(2, 1, 2), (0 until plan.screenCount).map { plan.sizeOf(it) })
        assertTrue(plan.isLandscapePage(2))
        assertFalse(plan.isLandscapePage(1))
        // 横图页与竖图页不会被划到同一槽位
        assertEquals(1, plan.screenOf(2))
        assertEquals(1, plan.screenOf(2))
        assertEquals(2, plan.screenOf(3))
    }

    @Test
    fun planNeverRepeatsLandscapePageInNeighborScreens() {
        // 第 4 页（下标 3）是横图：屏序 0-1 | 2 | 3 | 4-5
        // v2.1.19 前是 0-1 | 2+3 并排 | 3 独占，同一张横图被相邻两屏各渲染一次，
        // 翻页过渡时两屏并存，看起来就是左右两栏显示同一张页面
        val plan = PageSpread.plan(pageCount = 6, columns = 2, stepPages = 2) { it == 3 }
        assertEquals(listOf(0, 2, 3, 4), (0 until plan.screenCount).map { plan.startOf(it) })
        assertEquals(listOf(2, 1, 1, 2), (0 until plan.screenCount).map { plan.sizeOf(it) })
        // 纵向页 2 单独成屏，不与横图 3 并排
        assertEquals(listOf(2), plan.pagesFrom(2, rightToLeft = false))
        // 横图 3 只在自己独占的槽位出现一次
        assertEquals(3, plan.startOf(2))
        assertEquals(1, plan.sizeOf(2))
        assertEquals(listOf(3), plan.pagesFrom(3, rightToLeft = false))
        // 全章每一页恰好出现一次
        val seen = mutableListOf<Int>()
        for (screen in 0 until plan.screenCount) {
            seen.addAll(plan.pagesOf(screen, rightToLeft = false))
        }
        assertEquals((0 until 6).toList(), seen)
    }

    @Test
    fun planLandsOnDedicatedScreenWhenLandscapeIsHalfOfPair() {
        // 跳页 / 记进度落到横图页时，应落在它独占的整屏，而不是与纵向页并排的那一屏
        val plan = PageSpread.plan(pageCount = 6, columns = 2, stepPages = 2) { it == 3 }
        assertEquals(1, plan.screenOf(2))
        assertEquals(2, plan.screenOf(3))
        assertEquals(3, plan.startOf(plan.screenOf(3)))
        assertEquals(1, plan.sizeOf(plan.screenOf(3)))
    }

    @Test
    fun planCoversEveryPageExactlyOnce() {
        // 每页恰好一个槽位：既不跳过，也不重复（重复会让相邻两屏出现同一张页面）
        val landscape = setOf(1, 4, 5)
        val plan = PageSpread.plan(pageCount = 9, columns = 2, stepPages = 2) { it in landscape }
        val covered = mutableListOf<Int>()
        for (screen in 0 until plan.screenCount) {
            covered.addAll(plan.pagesOf(screen, rightToLeft = false))
        }
        assertEquals((0 until 9).toList(), covered)
        // 横图页恒独占一屏，且第二栏不可能是横图
        for (screen in 0 until plan.screenCount) {
            val start = plan.startOf(screen)
            if (plan.isLandscapePage(start)) assertEquals(1, plan.sizeOf(screen))
            if (plan.sizeOf(screen) == 2) {
                assertFalse(plan.isLandscapePage(start + 1))
            }
        }
    }

    @Test
    fun singleStepPlanKeepsOneSlotPerPage() {
        // 整屏单页 / 前后移动一页排版：每页一个槽位，槽位下标即页号
        val plan = PageSpread.plan(pageCount = 4, columns = 1, stepPages = 1) { false }
        assertEquals(4, plan.screenCount)
        assertEquals(0, plan.screenOf(0))
        assertEquals(3, plan.screenOf(3))
        assertEquals(1, plan.sizeOf(2))
    }

    @Test
    fun sizeFromSlotRespectsOffsetAndLandscape() {
        val plan = PageSpread.plan(pageCount = 6, columns = 2, stepPages = 2) { it == 3 }
        // 屏 0 起页 0：无偏移两页（0-1）；偏移 1 后起页 1，窗口 1-2 仍两页
        assertEquals(2, plan.sizeFromSlot(0, 0))
        assertEquals(2, plan.sizeFromSlot(0, 1))
        // 屏 1 起页 2 是纵向页，但下一页 3 是横图 → 只放这一页，把横图留给下一槽位
        assertEquals(1, plan.sizeFromSlot(1, 0))
        // 同屏内单页平移一页后起页变成横图 3 → 只剩一页
        assertEquals(1, plan.sizeFromSlot(1, 1))
        // 横图独占屏无偏移时只显示该横图一页
        assertEquals(1, plan.sizeFromSlot(2, 0))
        // 单页平移一格后起页后移到下一页 4（与其后 5 并排），不再停留在横图
        assertEquals(2, plan.sizeFromSlot(2, 1))
        // 偏移越界（负值）按 0 处理，不崩溃
        assertEquals(2, plan.sizeFromSlot(0, -3))
    }

    @Test
    fun screenOfClampsOutOfRangePage() {
        val plan = PageSpread.plan(pageCount = 3, columns = 2, stepPages = 2) { false }
        // 页号越界夹到首 / 末槽，保证异步解码期间不越界
        assertEquals(0, plan.screenOf(-5))
        assertEquals(plan.screenCount - 1, plan.screenOf(99))
        // 空章：槽位数为 0，起页 / 页数安全返回
        val empty = PageSpread.plan(pageCount = 0, columns = 2, stepPages = 2) { false }
        assertEquals(0, empty.screenCount)
        assertEquals(0, empty.startOf(0))
        assertEquals(0, empty.sizeOf(0))
    }

    @Test
    fun signatureChangesWithLandscapeLayout() {
        // 布局签名用于 Compose key：横图识别结果变化必须触发重建，否则分屏会停在旧排版
        val vertical = PageSpread.plan(pageCount = 4, columns = 2, stepPages = 2) { false }
        val withLandscape = PageSpread.plan(pageCount = 4, columns = 2, stepPages = 2) { it == 1 }
        assertTrue(vertical.signature() != withLandscape.signature())
        val sameAgain = PageSpread.plan(pageCount = 4, columns = 2, stepPages = 2) { false }
        assertEquals(vertical.signature(), sameAgain.signature())
    }

    @Test
    fun pagesFromFollowsReadingOrder() {
        // 横图页单独成屏，右向左阅读时先读的一页排在右侧
        val plan = PageSpread.plan(pageCount = 4, columns = 2, stepPages = 2) { false }
        assertEquals(listOf(0, 1), plan.pagesFrom(0, rightToLeft = false))
        assertEquals(listOf(1, 0), plan.pagesFrom(0, rightToLeft = true))
        // 横图屏只有一页
        val withLandscape = PageSpread.plan(pageCount = 4, columns = 2, stepPages = 2) { it == 2 }
        assertEquals(listOf(2), withLandscape.pagesFrom(2, rightToLeft = false))
        assertEquals(listOf(2), withLandscape.pagesFrom(2, rightToLeft = true))
    }

    // ---- v2.1.19 「双页模式两侧翻页后左右两栏显示同一张页面」回归覆盖 ----

    @Test
    fun dualColumnsNeverShowSamePageWithinScreen() {
        // 左右两栏任何组合下都不能是同一页：整章全纵向，逐屏 + 逐偏移校验
        val plan = PageSpread.plan(pageCount = 10, columns = 2, stepPages = 2) { false }
        for (screen in 0 until plan.screenCount) {
            for (offset in 0..1) {
                val pages = plan.pagesOfSlot(screen, offset, screen, rightToLeft = false)
                assertEquals("屏 $screen 偏移 $offset 出现重复页: $pages", pages.distinct().size, pages.size)
            }
        }
        // 从右往左阅读同样成立
        for (screen in 0 until plan.screenCount) {
            val pages = plan.pagesOfSlot(screen, 0, screen, rightToLeft = true)
            assertEquals(pages.distinct().size, pages.size)
        }
    }

    @Test
    fun neighborScreensNeverSharePages() {
        // 整屏推进（无偏移）时相邻两屏不得有共同页面 —— 「翻页后左右两栏是同一张图」的直接判据。
        // 侧边按钮的单页偏移态允许与相邻屏重叠一页（这正是屏内平移一页的语义），
        // 但绝不允许与相邻屏呈现完全相同的页面组合。
        val landscapes = listOf(emptySet(), setOf(1), setOf(3), setOf(1, 4), setOf(2, 5, 7))
        for (landscape in landscapes) {
            val plan = PageSpread.plan(pageCount = 10, columns = 2, stepPages = 2) { it in landscape }
            for (screen in 0 until plan.screenCount - 1) {
                val current = plan.pagesOfSlot(screen, 0, screen, rightToLeft = false).toSet()
                val next = plan.pagesOfSlot(screen + 1, 0, screen, rightToLeft = false).toSet()
                assertTrue(
                    "横图集 $landscape 屏 $screen 与下一屏共享页面 $current / $next",
                    (current intersect next).isEmpty()
                )
                val stepped = plan.pagesOfSlot(screen, 1, screen, rightToLeft = false).toSet()
                assertTrue(
                    "横图集 $landscape 屏 $screen 单页平移后与下一屏完全相同 $stepped / $next",
                    stepped != next
                )
            }
        }
    }

    @Test
    fun singleStepOffsetOnlyAffectsOwnerScreen() {
        // 侧边按钮单页步进：spreadOffset 只对归属屏生效，其余屏必须按规划起页渲染，
        // 否则相邻屏会一起后移，两屏呈现同一组页面
        val plan = PageSpread.plan(pageCount = 8, columns = 2, stepPages = 2) { false }
        val offsetScreen = 1
        assertEquals(listOf(0, 1), plan.pagesOfSlot(0, 1, offsetScreen, rightToLeft = false))
        assertEquals(listOf(3, 4), plan.pagesOfSlot(1, 1, offsetScreen, rightToLeft = false))
        assertEquals(listOf(4, 5), plan.pagesOfSlot(2, 1, offsetScreen, rightToLeft = false))
        // 归属屏自己按 offset 后移，与「整屏推进」落点区分开
        assertEquals(listOf(2, 3), plan.pagesOfSlot(1, 0, offsetScreen, rightToLeft = false))
        // offsetScreen 越界（尚未设置时为 -1）时全部按规划起页渲染
        assertEquals(listOf(0, 1), plan.pagesOfSlot(0, 1, -1, rightToLeft = false))
        // 空章安全返回
        val empty = PageSpread.plan(pageCount = 0, columns = 2, stepPages = 2) { false }
        assertTrue(empty.pagesOfSlot(0, 1, 0, rightToLeft = false).isEmpty())
    }

    @Test
    fun plan_adjacentScreenStartStrictlyIncreases() {
        // v2.5.20：阅读页「上一页」按起页严格变小搜索目标屏。
        // 规划必须保证相邻屏起页严格递增——若两屏起页相同，翻上一页会停在原地（点了没反应）
        val landscape = setOf(3, 7)
        val plan = PageSpread.plan(pageCount = 10, columns = 2, stepPages = 2) { it in landscape }
        for (screen in 1 until plan.screenCount) {
            assertTrue(
                "第 ${screen} 屏起页必须大于前一屏",
                plan.startOf(screen - 1) < plan.startOf(screen)
            )
        }
    }

    @Test
    fun plan_pageRollbackAlwaysFindsEarlierScreen() {
        // 任何一页（非首页）都能回退到起页更小的屏，保证「上一页」不会丢点击
        val landscape = setOf(3, 7)
        val plan = PageSpread.plan(pageCount = 10, columns = 2, stepPages = 2) { it in landscape }
        for (page in 1 until 10) {
            val cur = plan.screenOf(page)
            // 屏首页自身就在屏内回退（偏移左移），只有跨屏回退才需要更早的屏
            if (plan.startOf(cur) == 0) continue
            val prev = ((cur - 1) downTo 0).firstOrNull { plan.startOf(it) < plan.startOf(cur) }
            assertTrue("第 $page 页应能回退到更早的屏", prev != null)
        }
    }

    @Test
    fun sizeFrom_verticalPageBesideLandscapeIsSingleScreen() {
        // 竖图落单屏（相邻页是横图）时 sizeFrom 返回 1，阅读页据此整屏渲染且偏移归零
        val plan = PageSpread.plan(pageCount = 6, columns = 2, stepPages = 2) { it == 2 }
        assertEquals(1, plan.sizeFrom(1))
        assertEquals(0, plan.screenOf(1))
        assertEquals(0, plan.stickyOffset(0, 0))
        // 独占屏（横图本身）同样只能给出 0 偏移，避免图像被挤到一侧
        assertEquals(1, plan.sizeFrom(2))
        assertEquals(0, plan.stickyOffset(1, 0))
    }

    @Test
    fun stickyOffset_neverShiftsSinglePageScreens() {
        // v2.5.22：单页屏（横图独占屏 / 相邻页是横图的竖图屏 / 末页落单屏）不接受单页偏移。
        // 一旦被平移，起页会挪到下一槽位起页上，该屏本页整屏不出现（真机表现为单页屏后移一页点了没反应）
        // 规划：页 2 是横图 → 屏 0 = [0]（下一页横图，竖图落单屏）、屏 1 = [1]（横图独占）、屏 2 起页 2
        val plan = PageSpread.plan(pageCount = 6, columns = 2, stepPages = 2) { it == 1 }
        assertEquals(0, plan.startOf(0))
        assertEquals(1, plan.sizeOf(0))
        assertEquals(1, plan.startOf(1))
        assertEquals(1, plan.sizeOf(1))
        for (screen in 0 until plan.screenCount) {
            if (plan.sizeOf(screen) <= 1) {
                assertEquals(
                    "单页屏 $screen 不得接受单页偏移",
                    0,
                    plan.stickyOffset(screen, 1)
                )
            }
        }
        // 单页屏起页不受偏移影响：渲染与步进都以规划起页为基准，后移 / 上一页才能逐页推进
        assertEquals(0, plan.startOf(0) + plan.stickyOffset(0, 1))
        assertEquals(1, plan.startOf(1) + plan.stickyOffset(1, 1))
        // 末页落单屏（奇数页数）同样不接受偏移
        val odd = PageSpread.plan(pageCount = 5, columns = 2, stepPages = 2) { false }
        val last = odd.screenCount - 1
        assertEquals(1, odd.sizeOf(last))
        assertEquals(0, odd.stickyOffset(last, 1))
    }

    @Test
    fun singleStep_fromSinglePageScreenReachesNextPageScreen() {
        // 单页屏上「后移一页」必须能推进到下一页所在屏，不会停在原屏
        val plan = PageSpread.plan(pageCount = 6, columns = 2, stepPages = 2) { it == 1 }
        // 屏 0 是单页屏（只有第 1 页），后移一页 → 第 2 页（横图独占屏 1）
        val curScreen = 0
        val base = plan.startOf(curScreen) + plan.stickyOffset(curScreen, 1)
        assertEquals(0, base)
        val targetPage = base + 1
        val targetScreen = plan.screenOf(targetPage)
        assertEquals(1, targetScreen)
        assertTrue("目标屏起页必须大于当前屏起页", plan.startOf(targetScreen) > base)
        // 横图独占屏再后移一页 → 第 3 页所在屏
        val base2 = plan.startOf(1) + plan.stickyOffset(1, 1)
        assertEquals(1, base2)
        val screen3 = plan.screenOf(base2 + 1)
        assertEquals(2, screen3)
        assertTrue(plan.startOf(screen3) > base2)
        // 单页屏上「上一页」同样能回退
        val back = plan.screenOf(base2 - 1)
        assertEquals(0, back)
        assertTrue(plan.startOf(back) < base2)
    }

    @Test
    fun singleStep_everyScreenAdvancesOnePage() {
        // 任何一屏（含单页屏）上点后移一页都必然换屏，不会出现「停在原页 / 无响应」
        val landscapes = listOf(emptySet(), setOf(1), setOf(2), setOf(1, 4), setOf(3, 5, 6))
        for (landscape in landscapes) {
            val plan = PageSpread.plan(pageCount = 9, columns = 2, stepPages = 2) { it in landscape }
            for (screen in 0 until plan.screenCount) {
                val base = plan.startOf(screen) + plan.stickyOffset(screen, 1)
                val target = base + 1
                if (target >= plan.pageCount) continue
                assertTrue(
                    "横图集 $landscape 屏 $screen（起页 $base）后移一页后仍停在原屏",
                    plan.startOf(plan.screenOf(target)) > base
                )
            }
        }
    }

    /** 复刻 ReaderStage.turnPage 的整屏翻页换算：返回（目标屏, 目标屏内偏移, 目标起页） */
    private fun fullTurn(
        plan: SpreadPlan,
        curScreen: Int,
        offset: Int,
        forward: Boolean
    ): Triple<Int, Int, Int> {
        val base = plan.startOf(curScreen) + plan.stickyOffset(curScreen, offset)
        val step = plan.sizeFromSlot(curScreen, offset).coerceIn(1, plan.columns)
        var target = base + if (forward) step else -step
        target = target.coerceIn(0, plan.pageCount - 1)
        val screen = plan.screenOf(target)
        val desired = (target - plan.startOf(screen)).coerceIn(0, plan.columns - 1)
        val shift = plan.stickyOffset(screen, desired)
        return Triple(screen, shift, plan.startOf(screen) + shift)
    }

    @Test
    fun fullScreenTurn_keepsAdjustedParityShift() {
        // v2.5.23：侧边按钮把画面平移一页后（1-2 → 2-3，偏移 1），
        // 随后点「下一页 / 上一页」必须沿用该偏移，奇偶顺位不被重置回 0
        val plan = PageSpread.plan(pageCount = 12, columns = 2, stepPages = 2) { false }
        // 屏 0 起页 0，偏移 1 → 实际起页 1（第二、三页）
        assertEquals(1, plan.startOf(0) + plan.stickyOffset(0, 1))
        val next = fullTurn(plan, 0, 1, forward = true)
        assertEquals("下一页沿用偏移后应落到起页 3（第 4-5 页）", 3, next.third)
        assertEquals(1, next.second)
        // 同一屏上继续下一页，偏移仍保持
        val next2 = fullTurn(plan, next.first, next.second, forward = true)
        assertEquals(5, next2.third)
        assertEquals(1, next2.second)
        // 回退：上一页沿同样的偏移基准回到起页 3、再回到起页 1
        val back = fullTurn(plan, next2.first, next2.second, forward = false)
        assertEquals(3, back.third)
        assertEquals(1, back.second)
        val back2 = fullTurn(plan, back.first, back.second, forward = false)
        assertEquals(1, back2.third)
        assertEquals(1, back2.second)
        // 未调整偏移时（偏移 0）仍按规划起页逐屏整页推进，行为不回退
        val plain = fullTurn(plan, 0, 0, forward = true)
        assertEquals(2, plain.third)
        assertEquals(0, plain.second)
    }

    @Test
    fun fullScreenTurn_dropsShiftOnSinglePageScreen() {
        // 目标屏是横图独占屏 / 末页落单屏时没有左右顺位，偏移归一为 0，不把起页推过页尾
        val withLandscape = PageSpread.plan(pageCount = 8, columns = 2, stepPages = 2) { it == 3 }
        // 屏 1（起页 2）偏移 1 → 起页 3 是横图屏自身，偏移必须是 0
        val landscapeScreen = withLandscape.screenOf(3)
        assertEquals(0, withLandscape.stickyOffset(landscapeScreen, 1))
        assertEquals(3, withLandscape.startOf(landscapeScreen) + withLandscape.stickyOffset(landscapeScreen, 1))
        // 从横图屏整屏前翻得到的屏：偏移 0 起算，起页确为目标屏起页
        val afterLandscape = fullTurn(withLandscape, landscapeScreen, 0, forward = true)
        assertTrue(afterLandscape.third > 3)
        // 末屏后移越界时偏移同样为 0
        val odd = PageSpread.plan(pageCount = 7, columns = 2, stepPages = 2) { false }
        val lastScreen = odd.screenCount - 1
        assertEquals(0, odd.stickyOffset(lastScreen, 1))
        val intoLast = fullTurn(odd, lastScreen - 1, 1, forward = true)
        assertEquals(0, intoLast.second)
        assertEquals(odd.startOf(intoLast.first), intoLast.third)
    }

    @Test
    fun singlePageScreenDegradesOnlyWhenSteppingBackToScreenStartWithShift() {
        val plan = PageSpread.plan(pageCount = 6, columns = 2, stepPages = 2) { false }
        // 1-2 并排时「后移一页」得到 2-3（本屏起页被平移，shift = 1）；
        // 此时点「上一页」目标页回到本屏起页，该屏应退化为只显示一页（第 1 页），而不是又并排 1-2
        assertTrue(plan.shouldSoloAfterStep(columns = 2, currentShift = 1, delta = -1, targetShift = 0, targetIsLandscape = false))
        // 同条件但目标页是横图：横图本就独占整屏，无需退化
        assertFalse(plan.shouldSoloAfterStep(columns = 2, currentShift = 1, delta = -1, targetShift = 0, targetIsLandscape = true))
        // 未平移（当前屏没有单页偏移）：后退只是正常整屏翻页，保持并排
        assertFalse(plan.shouldSoloAfterStep(columns = 2, currentShift = 0, delta = -1, targetShift = 0, targetIsLandscape = false))
        // 前进方向不退化
        assertFalse(plan.shouldSoloAfterStep(columns = 2, currentShift = 1, delta = 1, targetShift = 0, targetIsLandscape = false))
        // 单页排版（关闭双页）不涉及
        assertFalse(plan.shouldSoloAfterStep(columns = 1, currentShift = 1, delta = -1, targetShift = 0, targetIsLandscape = false))
        // 目标偏移未归零时保持并排
        assertFalse(plan.shouldSoloAfterStep(columns = 2, currentShift = 1, delta = -1, targetShift = 1, targetIsLandscape = false))
    }

    @Test
    fun pageOneSoloScreenShowsOnlyFirstPageOfDualLayout() {
        // 双页排版下第 1 页所在屏是 0-1 并排；退化后只渲染起页 1 页，偏移固定 0
        val plan = PageSpread.plan(pageCount = 6, columns = 2, stepPages = 2) { false }
        val screen = plan.screenOf(0)
        assertEquals(0, screen)
        assertEquals(2, plan.sizeFromSlot(screen, plan.stickyOffset(screen, 1)))
        // 「后移一页」的偏移落在本屏内，目标页正是本屏起页时触发退化
        assertEquals(1, plan.stickyOffset(screen, 1))
        assertTrue(plan.shouldSoloAfterStep(
            columns = plan.columns,
            currentShift = plan.stickyOffset(screen, 1),
            delta = -1,
            targetShift = 0,
            targetIsLandscape = plan.isLandscapePage(0)
        ))
    }

}
