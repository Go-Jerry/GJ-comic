package com.gcomic.app.data

import com.gcomic.app.data.online.OnlineComic

/**
 * 搜索页的内存会话：记录上次的图源、关键词与搜索结果。
 * 离开搜索页（切换 Tab / 进入详情等）时写入，再次进入时读取恢复，
 * 保证返回搜索页后仍展示上一次的搜索结果，不会被重置。
 */
object SearchSession {

    /** 上次搜索使用的关键词 */
    var keyword: String = ""

    /** 上次搜索使用的图源 id；为 null 时按图源列表首个启用图源处理 */
    var sourceId: String? = null

    /** 上次的搜索结果 */
    var results: List<OnlineComic> = emptyList()

    /** 上次是否已执行过搜索 */
    var searched: Boolean = false

    /** 上次结果是否已到底（无更多） */
    var noMore: Boolean = false

    /** 结果网格上次停留的首个可见行下标：分栏详情点击漫画后左栏重建时据此还原位置 */
    var scrollIndex: Int = 0
}
