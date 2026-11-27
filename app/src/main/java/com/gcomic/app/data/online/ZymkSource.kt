package com.gcomic.app.data.online

import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale

/**
 * 知音漫客（zymk.cn）图源。
 *
 * 本轮联网实测（2026-10-18，匿名、仅带 UA / Referer）：
 * - 搜索：`GET /apinew/getsortlist_new?key=关键词&page=N` → `status=0`，`data.page.comic_list`
 *   （`page_size=30`、`total_page` 可翻页；关键词命中无结果时 `comic_list` 为空数组）
 * - 详情：`GET /{comicId}/` HTML，`h1.title` 书名、`og:novel:*` 元信息（作者 / 分类 / 状态 / 最新话）、
 *   `div.desc-con` 简介、`li.item[data-id] > a` 章节列表（站点按最新在前返回，需反转）
 * - 章节图片：`GET /{comicId}/{chapterId}.html` HTML 内
 *   `window.comicInfo.current_chapter.chapter_img_list` 为图片直链数组（带 `auth_key`，需原样使用）
 *
 * 全链路无需登录与签名；图片域 hw-chapter*.kaimanhua.com 匿名可取（HEAD 200）。
 */
class ZymkSource(
    override val id: String = "zymk",
    override val name: String = "知音漫客",
    customBase: String? = null
) : ComicSource {

    /** 站点线路：导入图源时可自定义域名 */
    private val BASE: String =
        customBase?.trim()?.trimEnd('/')?.takeIf { it.isNotEmpty() } ?: "https://www.zymk.cn"

    private val UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/119.0.0.0 Safari/537.36"

    private val headers = mapOf("User-Agent" to UA, "Referer" to "$BASE/")

    override val imageHeaders: Map<String, String> = mapOf("User-Agent" to UA, "Referer" to "$BASE/")

    /** 站点封面域（chapter-cover.yyhao.com）与章节图域（hw-chapter*.kaimanhua.com） */
    override fun matchesImageHost(url: String): Boolean =
        url.contains("kaimanhua.com", true) || url.contains("yyhao.com", true)

    /** 站点固定单页 30 条（page_size=30），支持 page 翻页 */
    override val pageSize: Int = 30

    // ---------------------------------------------------------------- 接口实现

    override suspend fun search(keyword: String, offset: Int): List<OnlineComic> {
        val page = offset / pageSize + 1
        val url = "$BASE/apinew/getsortlist_new?key=${URLEncoder.encode(keyword, "UTF-8")}&page=$page"
        val json = JSONObject(Http.getText(url, headers))
        val status = json.optInt("status", -1)
        if (status != 0) throw SourceException("搜索接口异常（status=$status）")
        val list = json.optJSONObject("data")?.optJSONObject("page")?.optJSONArray("comic_list")
            ?: return emptyList()
        return (0 until list.length()).mapNotNull { i ->
            val o = list.optJSONObject(i) ?: return@mapNotNull null
            val comicId = o.optInt("comic_id", 0)
            if (comicId <= 0) return@mapNotNull null
            OnlineComic(
                sourceId = id,
                pathWord = comicId.toString(),
                title = stripTags(o.optString("comic_name", "")).ifBlank { "未命名" },
                cover = coverUrl(comicId),
                brief = stripTags(o.optString("comic_feature", "")),
                updated = o.optJSONObject("last_chapter")?.optString("name", "").orEmpty().trim()
            )
        }
    }

    override suspend fun detail(pathWord: String): OnlineComicDetail {
        val comicId = pathWord.trim().toIntOrNull()
            ?: throw SourceException("漫画标识无效：$pathWord")
        val html = loadDetail(comicId)
        val chapters = parseChapters(html)
        if (chapters.isEmpty()) {
            throw SourceException("该漫画没有可读章节（可能已下架或仅限知音漫客官方 App 内阅读）")
        }
        return OnlineComicDetail(
            comic = parseComic(html, comicId),
            groups = listOf(OnlineGroup(name = "正文", pathWord = "0", count = chapters.size))
        )
    }

    override suspend fun chapters(comic: OnlineComic, group: OnlineGroup): List<OnlineChapter> {
        val comicId = comic.pathWord.trim().toIntOrNull() ?: return emptyList()
        return parseChapters(loadDetail(comicId)).map { OnlineChapter(it.id, it.name, comic.pathWord) }
    }

    override suspend fun pages(chapter: OnlineChapter): ChapterPages {
        val comicId = chapter.comicPathWord.trim().toIntOrNull()
            ?: throw SourceException("漫画标识无效：${chapter.comicPathWord}")
        val html = Http.getText("$BASE/$comicId/${chapter.uuid}.html", headers)
        val urls = parseChapterImages(html)
        if (urls.isEmpty()) {
            return ChapterPages(
                emptyList(),
                locked = true,
                message = "未获取到图片（可能为付费 / 已下架章节，请在知音漫客官方渠道阅读）"
            )
        }
        return ChapterPages(urls)
    }

    // ---------------------------------------------------------------- 页面解析

    private suspend fun loadDetail(comicId: Int): String = Http.getText("$BASE/$comicId/", headers)

    private data class RawChapter(val id: String, val name: String)

    /** 章节列表：站点按「最新在前」输出，反转后第 1 话在最前；同一 id 去重（页面顶部「最新章节」可能重复出现） */
    private fun parseChapters(html: String): List<RawChapter> {
        val raw = Regex(
            "<li class=\"item\"[^>]*data-id=\"(\\d+)\"[^>]*>\\s*<a\\s+href=\"(\\d+)\\.html\"[^>]*title=\"([^\"]*)\""
        ).findAll(html).mapNotNull { m ->
            val chapterId = m.groupValues[2].trim()
            if (chapterId.isEmpty()) null
            else RawChapter(chapterId, stripTags(m.groupValues[3]).ifBlank { "未命名" })
        }.toList()
        val seen = HashSet<String>()
        return raw.reversed().filter { seen.add(it.id) }
    }

    /**
     * 章节图片：定位 `chapter_img_list` 后的首个 `[` 起做括号配对，取出其中的 http(s) 直链。
     * 直链带 `auth_key` 鉴权参数，必须原样使用（不可改写域名或参数）。
     */
    private fun parseChapterImages(html: String): List<String> {
        val start = html.indexOf("chapter_img_list")
        if (start < 0) return emptyList()
        val open = html.indexOf('[', start)
        if (open < 0) return emptyList()
        var depth = 0
        var end = -1
        var quote = ' '
        var i = open
        while (i < html.length) {
            val c = html[i]
            if (quote != ' ') {
                if (c == quote) quote = ' '
            } else {
                when (c) {
                    '"', '\'' -> quote = c
                    '[' -> depth++
                    ']' -> {
                        depth--
                        if (depth == 0) {
                            end = i
                        }
                    }
                }
            }
            if (end >= 0) break
            i++
        }
        if (end < 0) return emptyList()
        val block = html.substring(open + 1, end)
        return Regex("[\"']([^\"']+)[\"']").findAll(block)
            .map { it.groupValues[1].trim() }
            .map { if (it.startsWith("//")) "https:$it" else it }
            .filter { it.startsWith("http") }
            .toList()
    }

    private fun parseComic(html: String, comicId: Int): OnlineComic {
        val title = Regex("<h1 class=\"title\"[^>]*>([^<]*)</h1>")
            .find(html)?.groupValues?.get(1)?.let { stripTags(it) }.orEmpty()
            .ifBlank { meta(html, "og:novel:book_name") }
            .ifBlank { "未命名" }
        val brief = Regex("<div class=\"desc-con\">(.*?)</div>", RegexOption.DOT_MATCHES_ALL)
            .find(html)?.groupValues?.get(1)?.let { collapse(stripTags(it)) }.orEmpty()
            .ifBlank { collapse(stripTags(meta(html, "og:description"))) }
        return OnlineComic(
            sourceId = id,
            pathWord = comicId.toString(),
            title = title,
            author = stripTags(meta(html, "og:novel:author")),
            cover = meta(html, "og:image").ifBlank { coverUrl(comicId) },
            theme = stripTags(meta(html, "og:novel:category")).replace(" ", "·"),
            brief = brief,
            status = stripTags(meta(html, "og:novel:status")),
            updated = stripTags(meta(html, "og:novel:latest_chapter_name"))
        )
    }

    /** 读取 `<meta property="og:xxx" content="...">`，兼容属性先后顺序颠倒的写法 */
    private fun meta(html: String, property: String): String {
        val key = Regex.escape(property)
        val patterns = listOf(
            "<meta\\s+(?:property|name)=\"$key\"\\s+content=\"([^\"]*)\"",
            "<meta\\s+content=\"([^\"]*)\"\\s+(?:property|name)=\"$key\""
        )
        for (p in patterns) {
            val v = Regex(p).find(html)?.groupValues?.get(1)?.trim()
            if (!v.isNullOrEmpty()) return v
        }
        return ""
    }

    /** 封面直链规则（实测 12 例全命中）：chapter-cover.yyhao.com/file/cover/{id/1000000}/{id/1000%1000}/{id%1000}.jpg-300x400 */
    private fun coverUrl(comicId: Int): String = String.format(
        Locale.US,
        "https://chapter-cover.yyhao.com/file/cover/%03d/%03d/%03d.jpg-300x400",
        comicId / 1_000_000,
        (comicId / 1000) % 1000,
        comicId % 1000
    )

    // ---------------------------------------------------------------- 推荐页 / 分类页（HTML 列表页）

    /**
     * 推荐分区：首页（`/`）与两个题材列表页 `/sort/{tag}.html`。
     *
     * 实测（2026-11-09，匿名）：首页与列表页使用同一套卡片模板
     * （`div.thumbnail > img[data-src]` ＋ `h3.title > a[href=/{comicId}/]`），
     * 可直接复用解析；`/sort/{tag}_{page}.html` 为真实翻页，用于「换一批」。
     */
    override suspend fun recommendSections(): List<RecommendSection> {
        val sections = mutableListOf<RecommendSection>()
        runCatching { parseListComics(Http.getText("$BASE/", headers)).take(RECOMMEND_SIZE) }
            .getOrNull().orEmpty().takeIf { it.isNotEmpty() }?.let {
                sections.add(
                    RecommendSection(id = SECTION_HOME, title = "首页推荐", items = it.toRecommendItems())
                )
            }
        RECOMMEND_TAGS.forEach { (sectionId, entry) ->
            runCatching { parseListComics(Http.getText(tagUrl(entry.first, 1), headers)).take(RECOMMEND_SIZE) }
                .getOrNull().orEmpty().takeIf { it.isNotEmpty() }?.let {
                    sections.add(
                        RecommendSection(
                            id = sectionId,
                            title = entry.second,
                            swappable = true,
                            items = it.toRecommendItems()
                        )
                    )
                }
        }
        return sections
    }

    /** 分区「换一批」：题材分区按 `/sort/{tag}_{page}.html` 顺延；首页分区无翻页参数，不提供换批 */
    override suspend fun recommendSectionNext(section: RecommendSection, batch: Int): RecommendSection? {
        val entry = RECOMMEND_TAGS[section.id] ?: return null
        val page = batch + 1
        val comics = parseListComics(Http.getText(tagUrl(entry.first, page), headers)).take(RECOMMEND_SIZE)
        if (comics.isEmpty()) return null
        return RecommendSection(
            id = section.id,
            title = entry.second,
            swappable = true,
            items = comics.toRecommendItems()
        )
    }

    /**
     * 分类页筛选维度：站点列表页 URL 只接受一个 tag（`/sort/{tag}.html`，不支持组合筛选），
     * 因此所有维度合并成一个「分类」标签组，标签 id 直接用站点 tag 编号（0 表示全部）。
     * 维度 id 沿用 1（题材），标签语义映射到 [FilterQuery.theme]。
     */
    override suspend fun filterGroups(): List<FilterGroup> = listOf(
        FilterGroup(
            id = GROUP_ALL,
            title = "分类",
            tags = listOf(FilterTag(0, "全部")) + CATEGORY_TAGS.map { FilterTag(it.first, it.second) }
        )
    )

    override fun filterValueOf(groupId: Int, query: FilterQuery): Int =
        if (groupId == GROUP_ALL) query.theme else super.filterValueOf(groupId, query)

    override fun filterTagOf(groupId: Int, tagId: Int, query: FilterQuery): FilterQuery =
        if (groupId == GROUP_ALL) query.copy(theme = tagId) else super.filterTagOf(groupId, tagId, query)

    /** 分类列表：`/sort/all.html` 或 `/sort/{tag}.html`，翻页为 `{tag}_{page}.html` */
    override suspend fun filterList(query: FilterQuery, page: Int, size: Int): FilterPage {
        val html = Http.getText(tagUrl(query.theme, page), headers)
        return FilterPage(comics = parseListComics(html))
    }

    override val categoryPageSize: Int get() = PAGE_ITEMS

    override val categoryNotice: String get() =
        "知音漫客站点列表页一次只能选一个分类（URL 不支持题材＋进度＋受众组合），分类已合并为一个标签组；" +
            "总条数站点未提供，按页累加。"

    private fun tagUrl(tag: Int, page: Int): String {
        val path = if (tag <= 0) "all" else tag.toString()
        val suffix = if (page <= 1) "" else "_p$page"
        return "$BASE/sort/$path$suffix.html"
    }

    /** 列表页卡片解析（站点两套模板都兼容，按漫画编号去重）：`a.thumbnail[href=/{id}/][title]` ＋ `img[data-src]` ＋ `h3.title` */
    private fun parseListComics(html: String): List<OnlineComic> {
        val out = LinkedHashMap<String, OnlineComic>()
        // 新模板：<li class="item"><a class="thumbnail" href="/{id}/" title="…"><img data-src> … <h3 class="title">
        CARD_RE.findAll(html).forEach { m ->
            val comicId = m.groupValues[1].trim().toIntOrNull() ?: return@forEach
            out[comicId.toString()] = OnlineComic(
                sourceId = id,
                pathWord = comicId.toString(),
                title = stripTags(m.groupValues[4]).ifBlank { m.groupValues[2].trim() }.ifBlank { "未命名" },
                cover = m.groupValues[3].trim().ifBlank { coverUrl(comicId) }
            )
        }
        // 旧模板：<div class="thumbnail"><img data-src alt> … <h3 class="title"><a href="/{id}/">
        CARD_LEGACY_RE.findAll(html).forEach { m ->
            val comicId = m.groupValues[3].trim().toIntOrNull() ?: return@forEach
            val key = comicId.toString()
            if (out.containsKey(key)) return@forEach
            out[key] = OnlineComic(
                sourceId = id,
                pathWord = key,
                title = stripTags(m.groupValues[4]).ifBlank { m.groupValues[2].trim() }.ifBlank { "未命名" },
                cover = m.groupValues[1].trim().ifBlank { coverUrl(comicId) }
            )
        }
        return out.values.toList()
    }

    private fun List<OnlineComic>.toRecommendItems(): List<RecommendItem> = map {
        RecommendItem(id = it.pathWord, title = it.title, cover = it.cover)
    }

    private fun stripTags(text: String): String =
        text.replace(Regex("<[^>]+>"), "").replace("&nbsp;", " ").replace("&amp;", "&").trim()

    private fun collapse(text: String): String = text.replace(Regex("\\s+"), " ").trim()

    private companion object {
        /** 列表页新模板：`a.thumbnail[href=/{id}/][title]` ＋ `img[data-src]` ＋ `h3.title` */
        val CARD_RE = Regex(
            """<a class="thumbnail" href="/(\d+)/"[^>]*?title="([^"]*)"[^>]*>\s*<img[^>]*?data-src="([^"]+)""" +
                """[\s\S]{0,300}?<div class="info">\s*<h3 class="title"><a[^>]*>([^<]*)</a>""",
            RegexOption.DOT_MATCHES_ALL
        )

        /** 列表页旧模板：`div.thumbnail > img[data-src][alt]` … `h3.title > a[href=/{comicId}/]` */
        val CARD_LEGACY_RE = Regex(
            """<div class="thumbnail">\s*<img[^>]*?data-src="([^"]+)"[^>]*?alt="([^"]*)""" +
                """[\s\S]{0,400}?<h3 class="title"><a href="/(\d+)/"[^>]*>([^<]*)</a>""",
            RegexOption.DOT_MATCHES_ALL
        )

        const val RECOMMEND_SIZE = 18
        /** 列表页实测每页 25～28 条，取最小值作为翻页判断基准 */
        const val PAGE_ITEMS = 25

        const val SECTION_HOME = 1
        const val SECTION_LIANZAI = 2
        const val SECTION_REXUE = 3

        const val GROUP_ALL = 1

        /** 推荐分区（分区 id 与站点 tag 编号） */
        val RECOMMEND_TAGS = linkedMapOf(
            SECTION_LIANZAI to (23 to "连载热门"),
            SECTION_REXUE to (5 to "热血精选")
        )

        /** 站点「分类索引」实测标签（2026-11-09 抓取 /sort/all.html 的 dl.filter 组） */
        val CATEGORY_TAGS: List<Pair<Int, String>> = listOf(
            5 to "热血", 6 to "搞笑", 7 to "玄幻", 8 to "生活", 9 to "恋爱", 10 to "动作",
            11 to "科幻", 12 to "战争", 13 to "悬疑", 14 to "恐怖", 15 to "校园", 16 to "历史",
            17 to "穿越", 18 to "后宫", 19 to "体育", 20 to "都市", 21 to "萝莉", 22 to "漫改",
            53 to "修真", 62 to "霸总", 63 to "古风", 64 to "游戏", 65 to "真人", 66 to "武侠",
            23 to "连载", 24 to "完结", 57 to "短篇",
            25 to "少男", 26 to "少女", 27 to "青年",
            28 to "知音漫客", 29 to "神漫", 30 to "飒漫画", 51 to "漫客栈", 52 to "飒漫乐画", 58 to "其他"
        )
    }
}
