package com.gcomic.app.data

/**
 * 跨页面传递的一次性搜索请求。
 * 详情页点选图源后写入，搜索页进入时读取并清空；避免依赖路由参数导致底部导航状态异常。
 */
object SearchRequest {

    private var pending: Pair<String, String>? = null

    /** 记录待执行的搜索：图源 id + 关键词 */
    fun set(sourceId: String, keyword: String) {
        pending = sourceId to keyword
    }

    /** 取出并清空待执行搜索；无请求时返回 null */
    fun consume(): Pair<String, String>? {
        val request = pending
        pending = null
        return request
    }
}
