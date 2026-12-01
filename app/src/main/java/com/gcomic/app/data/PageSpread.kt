package com.gcomic.app.data

/**
 * 横向页面（宽 > 高）自动识别与分屏槽位规划（纯逻辑，无 Android 依赖，便于单元测试）。
 *
 * 规则（v2.1.17 起）：
 * - 横图（宽严格大于高）**独占一屏**：即使处于双页排版，这一屏也只显示该页一幅；
 * - 纵向图维持原有排版：双页模式下与相邻纵向图并排，一屏最多 [columns] 页；
 * - 纵向页后面紧跟横图时，两者**同屏并排**（横图在该屏内按列宽缩放显示），
 *   随后这张横图再独占一屏完整展示，即横图会连续出现两次；
 * - 只有「起页本身是横图」才是单页独占屏；纵向页不会因为后面有横图而退化成单屏；
 * - 尺寸未知（图片尚未解码、解码失败或宽高异常）一律按纵向处理；
 * - 除「并排屏里的横图随后重复独占一屏」外，页序列不被跳过。
 *
 * 单页步进（侧边按钮）仍允许画面在任意起页处开窗（相邻两屏共享一页），
 * 此时窗口页数按 [windowSize] 现算，横图所在窗口自然退化为 1 页。
 */
object PageSpread {

    /** 横图判定：宽、高均有效且宽严格大于高；任一无效（0 / 负值）按纵向处理 */
    fun isLandscape(width: Int, height: Int): Boolean =
        width > 0 && height > 0 && width > height

    /**
     * 从 [startPage] 起的一屏最多容纳几页。
     *
     * - [columns] <= 1（整屏单页）恒为 1；
     * - 起页本身是横图 → 1（横图独占整屏）；
     * - 起页是纵向图、下一页也是纵向图 → 2（正常双页并排）；
     * - 起页是纵向图、下一页是横图 → 1（横图留给下一屏独占整屏，绝不与纵向页并排：
     *   并排一次再独占一次会让同一张横图在相邻两屏各渲染一遍，翻页时两屏并存即表现为
     *   「左右两栏显示同一张页面」）；
     * - 末页只剩一页 → 1。
     *
     * 越界（页数 / 起页非法）返回 0。
     */
    fun windowSize(
        startPage: Int,
        pageCount: Int,
        columns: Int,
        isLandscape: (Int) -> Boolean
    ): Int {
        if (pageCount <= 0 || columns <= 0) return 0
        if (startPage < 0 || startPage >= pageCount) return 0
        if (columns <= 1) return 1
        if (isLandscape(startPage)) return 1
        if (startPage + 1 >= pageCount) return 1
        // 下一页是横图：本屏只放起页这一页，横图在下一槽位独占整屏。
        // 这是「每页只落一个槽位」的关键——否则横图会先在并排屏出现一次、再独占屏出现一次
        if (isLandscape(startPage + 1)) return 1
        return 2
    }

    /**
     * 规划整章的槽位：[columns] 为双页排版 2 / 单页 1，[stepPages] 为整屏步进（2 / 1）。
     *
     * 步进 >= 2（一次翻两页）时槽位按 [windowSize] 顺序严格推进，每页只归属一个槽位：
     * 横图由 [windowSize] 保证独占整屏，不会出现「并排一次 + 独占一次」的重复画面；
     * 步进 = 1（前后移动一页 / 整屏单页）时每页都是独立槽位，窗口内页数按 [windowSize] 现算。
     */
    fun plan(
        pageCount: Int,
        columns: Int,
        stepPages: Int,
        isLandscape: (Int) -> Boolean
    ): SpreadPlan {
        val count = pageCount.coerceAtLeast(0)
        val cols = columns.coerceAtLeast(1)
        val step = stepPages.coerceAtLeast(1)
        val flags = BooleanArray(count) { isLandscape(it) }
        val starts = ArrayList<Int>(count)
        val sizes = ArrayList<Int>(count)
        if (count > 0) {
            if (step <= 1) {
                for (page in 0 until count) {
                    starts.add(page)
                    sizes.add(windowSize(page, count, cols, flags::get))
                }
            } else {
                var page = 0
                while (page < count) {
                    val size = windowSize(page, count, cols, flags::get).coerceAtLeast(1)
                    starts.add(page)
                    sizes.add(size)
                    // 槽位严格按窗口页数推进，每页只落一个槽位。
                    // 横图由 windowSize 保证独占整屏，不再「并排一次 + 独占一次」重复渲染，
                    // 因此相邻两屏里不会出现同一张页面。
                    page += size
                }
            }
        }
        return SpreadPlan(count, cols, step, starts.toIntArray(), sizes.toIntArray(), flags)
    }
}

/**
 * 一章的分屏槽位规划结果：每屏起页、每屏页数、每页是否为横图。
 *
 * 所有下标访问都做了越界夹取，调用方无需自行判断，避免异步解码期间页数变化导致崩溃。
 */
class SpreadPlan internal constructor(
    val pageCount: Int,
    /** 一屏最多并排的页数（双页 2 / 整屏单页 1） */
    val columns: Int,
    /** 整屏步进：一次翻两页为 2，前后移动一页 / 整屏单页为 1 */
    val stepPages: Int,
    private val starts: IntArray,
    private val sizes: IntArray,
    private val landscapes: BooleanArray
) {

    /** 内容槽位数（不含首尾两张跨章过渡页） */
    val screenCount: Int get() = starts.size

    /** 该屏的起页（下标越界时夹到首 / 末屏） */
    fun startOf(screen: Int): Int = if (starts.isEmpty()) 0 else starts[screen.coerceIn(0, starts.size - 1)]

    /** 该屏在规划时确定的页数（1 或 2；横图恒独占一屏为 1；两张纵向页并排为 2） */
    fun sizeOf(screen: Int): Int = if (sizes.isEmpty()) 0 else sizes[screen.coerceIn(0, sizes.size - 1)]

    /** 该页是否横图（未解码 / 越界按纵向处理） */
    fun isLandscapePage(page: Int): Boolean = page in landscapes.indices && landscapes[page]

    /**
     * 某页所属的槽位下标。
     *
     * 步进 1 的槽位每页一个，下标即页号；步进 2 的槽位按起页递增划分，
     * 取「起页 <= 该页」的最后一个槽位。
     *
     * 槽位规划保证每页只归属一个槽位，所以同一页的 [screenOf] 结果唯一，
     * 横图页恒返回它独占整屏的那个槽位。越界夹到首 / 末槽。
     */
    fun screenOf(page: Int): Int {
        if (starts.isEmpty()) return 0
        val target = page.coerceIn(0, pageCount - 1)
        var low = 0
        var high = starts.size - 1
        var answer = 0
        while (low <= high) {
            val mid = (low + high) / 2
            if (starts[mid] <= target) {
                answer = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        return answer
    }

    /** 以任意起页开窗时的窗口页数（横图起页为 1；纵向起页且下一页纵向为 2；末尾不足两页或下一页是横图时为 1） */
    fun sizeFrom(startPage: Int): Int =
        PageSpread.windowSize(
            startPage = startPage.coerceIn(0, (pageCount - 1).coerceAtLeast(0)),
            pageCount = pageCount,
            columns = columns,
            isLandscape = ::isLandscapePage
        )

    /** 某槽位在给定单页偏移下的并排页数（横图页 / 整屏单页排版为 1，纵向双页为 2） */
    fun sizeFromSlot(screen: Int, spreadOffset: Int): Int =
        sizeFrom(startOf(screen) + spreadOffset.coerceAtLeast(0))

    /** 以任意起页开窗的展示页（含阅读顺序：从右往左阅读时先读的一页排在右侧） */
    fun pagesFrom(startPage: Int, rightToLeft: Boolean): List<Int> {
        if (pageCount <= 0) return emptyList()
        val size = sizeFrom(startPage)
        if (size <= 0) return emptyList()
        return FoldableLayout.pageOrderOfWindow(
            startPage = startPage.coerceIn(0, pageCount - 1),
            pageCount = pageCount,
            columns = size,
            rightToLeft = rightToLeft
        )
    }

    /** 某槽位整屏的展示页 */
    fun pagesOf(screen: Int, rightToLeft: Boolean): List<Int> =
        pagesFrom(startOf(screen), rightToLeft)

    /**
     * 某槽位实际生效的单页步进偏移。
     *
     * [offsetScreen] 是偏移归属的槽位：**只有这一屏**可能带偏移，其余槽位恒为 0。
     * 单页槽位（横图独占屏、整屏单页排版）**不接受屏内偏移**——它没有第二栏可就地平移，
     * 一旦被施加偏移，起页就会挪到下一槽位的起页，两屏遂渲染出同一页
     * （阅读器里表现为翻页后左右两栏是同一张页面）。
     */
    fun effectiveOffset(screen: Int, spreadOffset: Int, offsetScreen: Int): Int {
        if (screenCount <= 0) return 0
        val safe = screen.coerceIn(0, screenCount - 1)
        if (safe != offsetScreen) return 0
        if (sizeFromSlot(safe, 0) <= 1) return 0
        return spreadOffset.coerceIn(0, (columns - 1).coerceAtLeast(0))
    }

    /**
     * 粘性单页偏移（v2.5.0 起）：侧边按钮「前移一页 / 后移一页」把双页画面平移一页后，
     * **后续每一屏都沿用同一偏移**，即双页阅读的左右顺位整体翻转（原本「左奇右偶」变成
     * 「左偶右奇」），不会在下一屏退回原顺位。
     *
     * - 偏移上限为 [columns] - 1（双页排版最多 1 页）；
     * - 末屏起页后移会越过页尾，该屏退回不偏移，避免把末页重复渲染一次；
     * - 整屏单页排版（[columns] <= 1）恒为 0。
     */
    fun stickyOffset(screen: Int, offset: Int): Int {
        if (screenCount <= 0 || columns <= 1) return 0
        val safe = screen.coerceIn(0, screenCount - 1)
        val shift = offset.coerceIn(0, (columns - 1).coerceAtLeast(0))
        if (shift == 0) return 0
        // v2.5.22：单页屏（横图独占屏、相邻页是横图的竖图屏、末页落单屏）不接受偏移。
        // 它没有第二栏可就地平移，一旦被平移起页就会挪到下一槽位的起页上，
        // 该屏本该显示的那一页整屏不出现（真机表现为「单页屏卡住 / 后移一页点了没反应」）
        if (sizeFrom(starts[safe]) <= 1) return 0
        return if (starts[safe] + shift >= pageCount) 0 else shift
    }

    /** 某槽位在粘性偏移下实际展示的页 */
    fun pagesOfSticky(screen: Int, offset: Int, rightToLeft: Boolean): List<Int> =
        pagesFrom(startOf(screen.coerceIn(0, (screenCount - 1).coerceAtLeast(0))) + stickyOffset(screen, offset), rightToLeft)

    /** 某槽位叠加单页步进偏移后实际展示的页（偏移规则见 [effectiveOffset]） */
    fun pagesOfSlot(
        screen: Int,
        spreadOffset: Int,
        offsetScreen: Int,
        rightToLeft: Boolean
    ): List<Int> {
        if (screenCount <= 0) return emptyList()
        val safe = screen.coerceIn(0, screenCount - 1)
        return pagesFrom(startOf(safe) + effectiveOffset(safe, spreadOffset, offsetScreen), rightToLeft)
    }

    /** 布局签名：起页与页数任一变化即视为布局重建（Compose 里作为 key 用） */
    fun signature(): String = starts.joinToString(",") + "|" + sizes.joinToString(",") + "|" + columns

    /**
     * v2.5.24：单页步进后目标屏是否退化为「只显示一页」的单页屏。
     *
     * 场景：双页排版下用侧边按钮「后移一页」把画面起页平移一页（1-2 → 2-3），此时再点「上一页」，
     * 目标页回到该屏起页。若仍按并排渲染，会把当前屏刚显示过的相邻页再并排一次（又出现 1-2），
     * 因此该屏只渲染目标页一幅、另一侧留黑。
     *
     * 条件：双页排版、当前屏带单页偏移（画面已后移）、本次方向为后退、
     * 目标页正是该屏起页（目标偏移归 0）、目标页不是横图（横图本就独占整屏）。
     */
    fun shouldSoloAfterStep(
        columns: Int,
        currentShift: Int,
        delta: Int,
        targetShift: Int,
        targetIsLandscape: Boolean
    ): Boolean =
        columns >= 2 && currentShift > 0 && delta < 0 && targetShift == 0 && !targetIsLandscape
}
