package com.gcomic.app.data

import com.gcomic.app.data.online.OnlineComic
import com.gcomic.app.data.online.RecommendItem

/**
 * 关键词屏蔽：命中屏蔽词的在线漫画在搜索 / 推荐 / 分类 / 书架列表中隐藏。
 *
 * 匹配范围为「书名 + 作者 + 题材」，忽略大小写与首尾空白；屏蔽词本身由
 * [ReaderSettingsStore] 持久化（可在阅读设置页增删）。
 * 中文简繁自动互通：输入简体屏蔽词也能命中繁体书名，繁体屏蔽词同样能命中简体内容
 * （见 [ChineseVariant.containsLoose]）。
 * 这里只做纯判断与列表过滤，不做持久化，便于单测直接覆盖。
 */
object BlockedWords {

    /** 漫画是否命中任一屏蔽词 */
    fun matches(comic: OnlineComic, words: List<String> = ReaderSettingsStore.blockedWords): Boolean {
        if (words.isEmpty()) return false
        val fields = listOf(comic.title, comic.author, comic.theme)
        return words.any { word ->
            val target = word.trim()
            target.isNotEmpty() && fields.any { ChineseVariant.containsLoose(it, target) }
        }
    }

    /** 推荐位条目是否命中任一屏蔽词（按标题 + 副标题匹配） */
    fun matches(item: RecommendItem, words: List<String> = ReaderSettingsStore.blockedWords): Boolean {
        if (words.isEmpty()) return false
        val fields = listOf(item.title, item.subtitle)
        return words.any { word ->
            val target = word.trim()
            target.isNotEmpty() && fields.any { ChineseVariant.containsLoose(it, target) }
        }
    }

    /** 过滤掉命中屏蔽词的推荐条目 */
    fun filterRecommends(item: List<RecommendItem>, words: List<String> = ReaderSettingsStore.blockedWords): List<RecommendItem> {
        if (words.isEmpty()) return item
        return item.filterNot { matches(it, words) }
    }

    /** 过滤掉命中屏蔽词的漫画（保持原顺序） */
    fun filter(comics: List<OnlineComic>, words: List<String> = ReaderSettingsStore.blockedWords): List<OnlineComic> {
        if (words.isEmpty()) return comics
        return comics.filterNot { matches(it, words) }
    }
}
