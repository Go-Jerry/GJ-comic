package com.gcomic.app.data

import com.gcomic.app.data.online.FilterGroup
import com.gcomic.app.data.online.FilterQuery
import com.gcomic.app.data.online.OnlineComic
import com.gcomic.app.data.online.RecommendSection

/**
 * 「推荐」页的跨导航记忆。
 *
 * 点封面进详情页再返回时，推荐页会重新组合；把已加载的分区数据与滚动位置存在这里，
 * 返回后即可瞬间还原原来的下拉位置，而不是回到顶部。
 */
object RecommendPageSession {
    var sections: List<RecommendSection> = emptyList()
    var scrollIndex: Int = 0
    var scrollOffset: Int = 0

    /** 已收起的分区，key = "源 id:分区 id"；跨导航保留，从详情页返回后维持收起状态 */
    var collapsedKeys: MutableSet<String> = mutableSetOf()

    /** 上面这份数据属于哪个图源；换源后旧源的数据不再复用（界面据此丢弃） */
    var sourceId: String = ""
}

/**
 * 「分类」页的跨导航记忆：筛选条件、已加载结果、分页与滚动位置。
 * 返回分类页时直接复用，避免重新拉取第一页导致列表被截断、滚动位置丢失。
 */
object CategoryPageSession {
    var groups: List<FilterGroup> = emptyList()
    var query: FilterQuery = FilterQuery()
    var page: Int = 1
    var comics: List<OnlineComic> = emptyList()
    var total: Int = 0
    var scrollIndex: Int = 0
    var scrollOffset: Int = 0

    /** 上面这份筛选维度与结果属于哪个图源；换源后旧源的数据不再复用（界面据此丢弃） */
    var sourceId: String = ""
}
