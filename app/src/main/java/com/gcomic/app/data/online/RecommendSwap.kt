package com.gcomic.app.data.online

/**
 * 推荐页「换一批」后的分区替换规则。
 *
 * 换一批只作用于被点击的那个分区：其余分区的内容与顺序原样保留（界面据此不动滚动位置），
 * 返回 null 或空条目时视为该分区没有更多内容，原样返回不做任何替换。
 */
object RecommendSwap {

    /** 用 [next] 替换 [sections] 中 id 为 [sectionId] 的分区；其余分区不动 */
    fun apply(
        sections: List<RecommendSection>,
        sectionId: Int,
        next: RecommendSection?
    ): List<RecommendSection> {
        if (next == null || next.items.isEmpty()) return sections
        val index = sections.indexOfFirst { it.id == sectionId }
        if (index < 0) return sections
        return sections.toMutableList().also { it[index] = next }
    }
}
