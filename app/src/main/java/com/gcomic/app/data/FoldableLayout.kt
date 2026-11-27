package com.gcomic.app.data

/**
 * 折叠屏模式（阅读设置中的三态开关）。
 *
 * - [AUTO]      自动识别：按当前窗口尺寸判断是否处于折叠屏展开状态
 * - [FORCE_ON]  始终开启：不依赖硬件识别，任何设备都按双页展示（供宽屏 / 模拟器验证）
 * - [FORCE_OFF] 始终关闭：折叠屏展开也按单页展示
 */
enum class FoldableMode(val label: String) {
    AUTO("自动识别"),
    FORCE_ON("始终开启"),
    FORCE_OFF("始终关闭")
}

/**
 * 展开态每屏展示方式（阅读器内按钮即时切换，并在设置中持久化）。
 *
 * - [TWO_PAGES]   双页并排，每次翻动两页（默认，屏与屏之间不重叠）
 * - [ONE_PAGE]    双页并排，每次只前后移动一页（相邻两屏共享一页）
 * - [SINGLE_PAGE] 整屏只显示一页（即使折叠屏展开也不并排）
 */
enum class SpreadStep(val label: String, val shortLabel: String) {
    TWO_PAGES("一次翻两页", "双页"),
    ONE_PAGE("前后移动一页", "翻一页"),
    SINGLE_PAGE("整屏显示一页", "单页")
}

/**
 * 折叠屏双页布局的纯逻辑（无 Android 依赖，便于单元测试）。
 *
 * 识别策略：折叠屏展开后内屏接近方形，等效宽度普遍 ≥ 600dp 且宽高比不超过 1.25；
 * 普通手机横屏虽然宽度够，但宽高比通常在 1.8 以上，据此区分。
 * 尺寸异常（0 或负值）一律返回单页，保证无折叠信息时安全兜底、不崩溃。
 */
object FoldableLayout {
    /** 判定为「展开大屏」的最小等效宽度（dp），对齐 Material 的平板断点 */
    const val MIN_DUAL_WIDTH_DP = 600

    /** 判定为「展开大屏」的最大宽高比：超出视为普通手机横屏 */
    const val MAX_DUAL_ASPECT = 1.25f

    /** 当前窗口尺寸是否像折叠屏展开状态 */
    fun isExpandedLike(widthDp: Int, heightDp: Int): Boolean {
        if (widthDp <= 0 || heightDp <= 0) return false
        if (widthDp < MIN_DUAL_WIDTH_DP) return false
        return widthDp.toFloat() / heightDp.toFloat() <= MAX_DUAL_ASPECT
    }

    /** 依据三态设置与当前窗口尺寸决定是否启用双页 */
    fun shouldUseDualPage(mode: FoldableMode, widthDp: Int, heightDp: Int): Boolean = when (mode) {
        FoldableMode.FORCE_ON -> true
        FoldableMode.FORCE_OFF -> false
        FoldableMode.AUTO -> isExpandedLike(widthDp, heightDp)
    }

    /** 每屏展示的页数：双页 2，单页 1 */
    fun pagesPerScreen(dualPage: Boolean): Int = if (dualPage) 2 else 1

    /** 每屏并排的页数：双页且非「整屏单页」时 2，否则 1 */
    fun columns(step: SpreadStep, dualPage: Boolean): Int =
        if (dualPage && step != SpreadStep.SINGLE_PAGE) 2 else 1

    /** 每翻一屏推进的页数：「一次翻两页」为 2，其余（含前后移动一页）为 1 */
    fun stepPages(step: SpreadStep, dualPage: Boolean): Int =
        if (dualPage && step == SpreadStep.TWO_PAGES) 2 else 1

    /** 屏幕数量：按步进均分，末尾允许不满一屏 */
    fun screenCount(pageCount: Int, stepPages: Int): Int {
        if (pageCount <= 0 || stepPages <= 0) return 0
        return (pageCount + stepPages - 1) / stepPages
    }

    /** 页码换算为所属屏幕下标（0-based） */
    fun screenIndexOfPage(page: Int, stepPages: Int): Int {
        if (page <= 0 || stepPages <= 0) return 0
        return page / stepPages
    }

    /** 屏幕下标换算为该屏首页页码 */
    fun firstPageOfScreen(screen: Int, stepPages: Int): Int {
        if (screen <= 0 || stepPages <= 0) return 0
        return screen * stepPages
    }

    /** 某屏包含的页范围（末尾不满一屏时按实际页数截断；越界返回空区间） */
    fun pageRangeOfScreen(screen: Int, pageCount: Int, stepPages: Int, columns: Int): IntRange {
        if (pageCount <= 0) return IntRange.EMPTY
        val start = firstPageOfScreen(screen, stepPages)
        if (start >= pageCount) return IntRange.EMPTY
        val end = (start + columns - 1).coerceAtMost(pageCount - 1)
        return start..end
    }

    /** 某屏页的展示顺序：从右往左阅读需把先读的一页放在右侧 */
    fun pageOrderOfScreen(
        screen: Int,
        pageCount: Int,
        stepPages: Int,
        columns: Int,
        rightToLeft: Boolean
    ): List<Int> {
        val range = pageRangeOfScreen(screen, pageCount, stepPages, columns)
        if (range.isEmpty()) return emptyList()
        val pages = range.toList()
        return if (rightToLeft) pages.reversed() else pages
    }

    /** 从任意起始页开始的一屏展示顺序（用于「单页步进」时画面整体后移的窗口，起页可为奇数） */
    fun pageOrderOfWindow(
        startPage: Int,
        pageCount: Int,
        columns: Int,
        rightToLeft: Boolean
    ): List<Int> {
        if (pageCount <= 0 || columns <= 0) return emptyList()
        val start = startPage.coerceIn(0, pageCount - 1)
        val end = (start + columns - 1).coerceAtMost(pageCount - 1)
        val pages = (start..end).toList()
        return if (rightToLeft) pages.reversed() else pages
    }

    /** 一屏（spread）数量：默认「一次翻两页」时两页一屏，末尾允许只有一页 */
    fun spreadCount(pageCount: Int): Int = screenCount(pageCount, 2)

    /** 页码换算为所属屏幕下标（「一次翻两页」模式） */
    fun spreadIndexOfPage(page: Int): Int = screenIndexOfPage(page, 2)

    /** 屏幕下标换算为该屏首页页码（「一次翻两页」模式） */
    fun firstPageOfSpread(spread: Int): Int = firstPageOfScreen(spread, 2)

    /** 某屏包含的页范围（「一次翻两页」模式） */
    fun pageRangeOfSpread(spread: Int, pageCount: Int): IntRange =
        pageRangeOfScreen(spread, pageCount, stepPages = 2, columns = 2)

    /** 双页展示顺序（「一次翻两页」模式） */
    fun spreadPageOrder(spread: Int, pageCount: Int, rightToLeft: Boolean): List<Int> =
        pageOrderOfScreen(spread, pageCount, stepPages = 2, columns = 2, rightToLeft = rightToLeft)

    /** 非展开（折叠）状态下封面网格每行本数 */
    const val GRID_COLUMNS_FOLDED = 3

    /** 折叠屏展开状态下封面网格每行本数 */
    const val GRID_COLUMNS_EXPANDED = 4

    /** 分栏（左列表 + 右详情）时左栏封面网格每行本数：窄栏空间有限，固定 2 本 */
    const val SPLIT_PANE_COLUMNS = 2

    /**
     * 推荐页 / 搜索页 / 分类页 / 书架页的封面网格每行本数：
     * 展开 4 本、非展开保持 3 本。四处统一走这里，不再各自写死列数。
     */
    fun gridColumns(expandedLike: Boolean): Int =
        if (expandedLike) GRID_COLUMNS_EXPANDED else GRID_COLUMNS_FOLDED

    /**
     * 依据当前窗口尺寸给出封面网格每行本数（尺寸异常时按非展开的默认值兜底）。
     *
     * [splitPane] 为 true 表示该网格位于分栏左栏（窄栏）内，此时不看窗口尺寸、按
     * [splitColumns] 本排布；[singleColumns] / [dualColumns] 由「阅读设置 → 每行展示图片数量」
     * 里单屏模式、双页模式各自的设置值传入，未配置时回落到 [GRID_COLUMNS_FOLDED] /
     * [GRID_COLUMNS_EXPANDED]。列数变化时封面宽度按行数均分，封面会自动等比缩放。
     */
    fun gridColumnsFor(
        widthDp: Int,
        heightDp: Int,
        splitPane: Boolean = false,
        singleColumns: Int = GRID_COLUMNS_FOLDED,
        dualColumns: Int = GRID_COLUMNS_EXPANDED,
        splitColumns: Int = SPLIT_PANE_COLUMNS
    ): Int = when {
        splitPane -> splitColumns
        isExpandedLike(widthDp, heightDp) -> dualColumns
        else -> singleColumns
    }

    /**
     * 列表页点击书籍时是否采用「左列表 + 右详情」分栏，而不是整屏替换为详情页。
     *
     * 折叠屏展开态（含三态设置里的「始终开启」）才分栏；折叠 / 非展开状态返回 false，
     * 维持原有的整屏跳转行为。
     */
    fun splitEnabled(mode: FoldableMode, widthDp: Int, heightDp: Int): Boolean =
        shouldUseDualPage(mode, widthDp, heightDp)
}
