package com.gcomic.app.data

/**
 * 「从阅读界面返回详情页时询问是否收藏」的一次性标记。
 *
 * 阅读器返回前登记本书 key，详情页回到前台时取用一次即清除，
 * 因此只在「刚看完书退回来」时提示，正常浏览详情页或翻动列表都不会重复弹窗。
 */
object FavoritePrompt {

    private var pendingKey: String? = null

    /** 阅读器返回详情页前登记：value 为 OnlineComic.key */
    fun mark(key: String) {
        pendingKey = key
    }

    /**
     * 取用标记：仅在登记过且 key 与当前书一致时返回 true，取用后立即清除，
     * 保证同一次返回只提示一次。
     */
    fun consume(key: String): Boolean {
        if (pendingKey != key) return false
        pendingKey = null
        return true
    }

    /** 丢弃标记（未产生提示就离开详情页时调用，避免污染下一本同名书） */
    fun clear() {
        pendingKey = null
    }
}
