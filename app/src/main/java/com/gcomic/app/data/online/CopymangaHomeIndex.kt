package com.gcomic.app.data.online

import org.json.JSONArray
import org.json.JSONObject

/**
 * 拷贝漫画官方 App 主页数据（`GET /api/v3/h5/homeIndex?platform=4`）的解析器。
 *
 * 官方主页由运营位驱动：横幅（banners）、专题（topics）、漫画推荐（recComics）、
 * 本周排行（rankWeeklyFreeComics）、最近更新（updateWeeklyFreeComics）。
 * 接口里同名的 `*Cartoons` 字段属于动画（cartoon）分区，本软件没有动画详情能力，
 * 一律跳过；`openOrders` 为活动广告位，也跳过 —— 不伪造无法落地的入口。
 *
 * 解析抽成纯函数（无网络、无 Android 依赖），便于单测覆盖分区顺序、样式与不可点击语义。
 */
object CopymangaHomeIndex {

    /** 精选推荐（横幅大图，点击进漫画详情） */
    const val SECTION_BANNER = 11

    /** 专题（横条小图，本软件没有专题页，条目不可点击） */
    const val SECTION_TOPIC = 12

    /** 漫画推荐 */
    const val SECTION_RECOMMEND = 13

    /** 本周排行 */
    const val SECTION_RANK = 14

    /** 最近更新 */
    const val SECTION_UPDATE = 15

    /** 横幅类型：1 = 指向漫画，3 = 外链/下载页，5 = 动画；只有 type==1 能在本软件内打开 */
    private const val BANNER_TYPE_COMIC = 1

    /**
     * 把 homeIndex 的响应体解析成推荐分区列表（顺序即官方主页顺序）。
     *
     * 空响应、字段缺失或结构异常时返回空列表，由调用方回退到列表接口方案，页面不会空白。
     */
    fun parse(json: JSONObject?): List<RecommendSection> {
        val results = json?.optJSONObject("results") ?: return emptyList()
        val sections = mutableListOf<RecommendSection>()

        bannerSection(results)?.let { sections.add(it) }
        topicSection(results)?.let { sections.add(it) }
        recommendSection(results)?.let { sections.add(it) }
        rankSection(results)?.let { sections.add(it) }
        updateSection(results)?.let { sections.add(it) }

        return sections
    }

    /** 精选推荐：只取 type==1 且带 path_word 的横幅（type=3 为外链、type=5 为动画，均跳过） */
    private fun bannerSection(results: JSONObject): RecommendSection? {
        val arr = results.optJSONArray("banners") ?: return null
        val items = mutableListOf<RecommendItem>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optInt("type", 0) != BANNER_TYPE_COMIC) continue
            val comic = o.optJSONObject("comic") ?: continue
            val pathWord = comic.optString("path_word", "").trim()
            if (pathWord.isEmpty()) continue
            val cover = comic.optString("cover", "").ifBlank { o.optString("cover", "") }
            items.add(
                RecommendItem(
                    id = pathWord,
                    title = comic.optString("name", ""),
                    subtitle = o.optString("brief", ""),
                    cover = cover
                )
            )
        }
        if (items.isEmpty()) return null
        return RecommendSection(
            id = SECTION_BANNER,
            title = "精选推荐",
            style = RecommendStyle.BANNER,
            items = items
        )
    }

    /** 专题：横条小图；点击不跳转（本软件没有专题页），故条目 clickable=false */
    private fun topicSection(results: JSONObject): RecommendSection? {
        val list = results.optJSONObject("topics")?.optJSONArray("list") ?: return null
        val items = mutableListOf<RecommendItem>()
        for (i in 0 until list.length()) {
            val o = list.optJSONObject(i) ?: continue
            val title = o.optString("title", "").trim()
            if (title.isEmpty()) continue
            items.add(
                RecommendItem(
                    id = o.optString("path_word", ""),
                    title = title,
                    cover = o.optString("cover", ""),
                    clickable = false
                )
            )
        }
        if (items.isEmpty()) return null
        return RecommendSection(
            id = SECTION_TOPIC,
            title = "专题",
            style = RecommendStyle.STRIP,
            items = items
        )
    }

    /** 漫画推荐：副标题取作者（无作者时退回题材） */
    private fun recommendSection(results: JSONObject): RecommendSection? {
        val list = results.optJSONObject("recComics")?.optJSONArray("list") ?: return null
        val items = mutableListOf<RecommendItem>()
        for (i in 0 until list.length()) {
            val comic = list.optJSONObject(i)?.optJSONObject("comic") ?: continue
            val item = comicItem(comic) ?: continue
            val author = names(comic.optJSONArray("author"))
            val theme = names(comic.optJSONArray("theme"))
            items.add(item.copy(subtitle = author.ifBlank { theme }))
        }
        if (items.isEmpty()) return null
        return RecommendSection(id = SECTION_RECOMMEND, title = "漫画推荐", items = items)
    }

    /** 本周排行：副标题带官方位次（sort 字段），如「TOP1 · 作者」 */
    private fun rankSection(results: JSONObject): RecommendSection? {
        val list = results.optJSONObject("rankWeeklyFreeComics")?.optJSONArray("list") ?: return null
        val items = mutableListOf<RecommendItem>()
        for (i in 0 until list.length()) {
            val o = list.optJSONObject(i) ?: continue
            val comic = o.optJSONObject("comic") ?: continue
            val item = comicItem(comic) ?: continue
            val sort = o.optInt("sort", 0).takeIf { it > 0 } ?: (i + 1)
            val author = names(comic.optJSONArray("author"))
            items.add(
                item.copy(subtitle = if (author.isBlank()) "TOP$sort" else "TOP$sort · $author")
            )
        }
        if (items.isEmpty()) return null
        return RecommendSection(id = SECTION_RANK, title = "本周排行", items = items)
    }

    /** 最近更新：副标题取章节名（缺失时退回更新时间） */
    private fun updateSection(results: JSONObject): RecommendSection? {
        val list = results.optJSONObject("updateWeeklyFreeComics")?.optJSONArray("list") ?: return null
        val items = mutableListOf<RecommendItem>()
        for (i in 0 until list.length()) {
            val o = list.optJSONObject(i) ?: continue
            val comic = o.optJSONObject("comic") ?: continue
            val item = comicItem(comic) ?: continue
            val chapter = o.optString("name", "").trim()
            val created = o.optString("datetime_created", "").trim()
            items.add(item.copy(subtitle = chapter.ifBlank { created }))
        }
        if (items.isEmpty()) return null
        return RecommendSection(id = SECTION_UPDATE, title = "最近更新", items = items)
    }

    /** 漫画字段 → 推荐条目；缺 path_word（无法打开详情）时返回 null，不造假条目 */
    private fun comicItem(comic: JSONObject): RecommendItem? {
        val pathWord = comic.optString("path_word", "").trim()
        if (pathWord.isEmpty()) return null
        val name = comic.optString("name", "").trim()
        if (name.isEmpty()) return null
        return RecommendItem(
            id = pathWord,
            title = name,
            cover = comic.optString("cover", "")
        )
    }

    /** 取 [{name:...}] 数组里的名称并用「 / 」连接（与列表接口的作者展示一致） */
    private fun names(arr: JSONArray?): String {
        if (arr == null) return ""
        val out = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            arr.optJSONObject(i)?.optString("name", "")?.trim()?.takeIf { it.isNotEmpty() }?.let(out::add)
        }
        return out.joinToString(" / ")
    }
}
