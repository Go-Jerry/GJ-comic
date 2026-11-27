package com.gcomic.app.data.online

import android.util.Base64
import java.net.URLEncoder

/**
 * 猫咪漫画（maomimh）图源。
 *
 * - 搜索：`/statics/search.aspx?key=关键词&page=N`（HTML 列表，每页 30 条，`page` 从 1 开始）
 * - 详情：`/manhua/{slug}/`（h1 标题 / 作者 / 状态 / 最新话 / 章节列表 ul#mh-chapter-list-ol-N）
 * - 章节图片：章节页内 `qTcms_S_m_murl_e` 为 base64 密文，解码后以 `$qingtiandy$` 分隔图片直链
 *
 * 实测（匿名无登录）：搜索 → 详情 → 章节 → 图片全链路可访问；图片直链无需 Referer（仍统一携带）。
 * 站点结构与字段可能调整，解析均保留兜底分支；实测记录见工程规格文档。
 */
class MaomiSource(
    override val id: String = "maomi",
    override val name: String = "猫咪漫画",
    customBase: String? = null
) : ComicSource {

    /** 站点线路：导入图源时可自定义域名 */
    private val BASE: String =
        customBase?.trim()?.trimEnd('/')?.takeIf { it.isNotEmpty() } ?: "https://www.maomimh.com"

    private val UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/120 Safari/537.36"

    private val headers = mapOf("User-Agent" to UA, "Referer" to "$BASE/")

    /** 章节图床实测无需 Referer，仍统一携带站点请求头以降低被风控概率 */
    override val imageHeaders: Map<String, String> = mapOf("User-Agent" to UA, "Referer" to "$BASE/")

    /** 章节图床 f2-img.534zm.com，同时覆盖站点自身与同系站点域名 */
    override fun matchesImageHost(url: String): Boolean =
        url.contains("534zm.com", true) ||
            url.contains("maomimh.com", true) ||
            url.contains("baozimh.com", true)

    /** 搜索页每页 30 条 */
    override val pageSize: Int = 30

    // ---------------------------------------------------------------- 详情页缓存

    private val PAGE_TTL_MS = 10 * 60 * 1000L

    private val pageLock = Any()
    private var cachedSlug: String? = null
    private var cachedHtml: String? = null
    private var cachedAt = 0L

    // ---------------------------------------------------------------- 接口实现

    override suspend fun search(keyword: String, offset: Int): List<OnlineComic> {
        val page = offset / pageSize + 1
        val html = Http.getText(
            "$BASE/statics/search.aspx?key=${URLEncoder.encode(keyword, "UTF-8")}&page=$page",
            headers
        )
        return parseSearch(html)
    }

    override suspend fun detail(pathWord: String): OnlineComicDetail {
        val html = loadDetailPage(pathWord)
        val groups = parseGroups(html)
        if (groups.isEmpty()) {
            throw SourceException("该作品在猫咪漫画没有可读章节（可能已下架），请切换其他图源")
        }
        return OnlineComicDetail(parseComic(pathWord, html), groups)
    }

    override suspend fun chapters(comic: OnlineComic, group: OnlineGroup): List<OnlineChapter> {
        val html = loadDetailPage(comic.pathWord)
        val ulIds = UL_ID_RE.findAll(html).map { it.groupValues[1] }.distinct().toList()
        val index = group.pathWord.toIntOrNull() ?: 0
        val ulId = ulIds.getOrNull(index)
            ?: throw SourceException("章节列表解析失败，站点页面结构可能已调整")
        val body = ulBody(html, ulId)
            ?: throw SourceException("章节列表解析失败，站点页面结构可能已调整")
        // 页面默认「最新在前」渲染，反转为「第 1 话在前」，与其他图源约定一致
        val list = CHAPTER_A_RE.findAll(body).mapNotNull { m ->
            val cid = m.groupValues[1].trim()
            val cname = clean(m.groupValues[2])
            if (cid.isEmpty() || cname.isEmpty()) null else OnlineChapter(cid, cname, comic.pathWord)
        }.distinctBy { it.uuid }.toList()
        return list.reversed()
    }

    override suspend fun pages(chapter: OnlineChapter): ChapterPages {
        val html = Http.getText("$BASE/manhua/${chapter.comicPathWord}/${chapter.uuid}.html", headers)
        val urls = decryptImages(html)
        if (urls.isEmpty()) {
            return ChapterPages(
                emptyList(),
                locked = true,
                message = "未获取到图片（站点页面结构可能已调整，或该话暂不可读）"
            )
        }
        return ChapterPages(urls)
    }

    // ---------------------------------------------------------------- 详情页加载

    private suspend fun loadDetailPage(slug: String): String {
        val now = System.currentTimeMillis()
        synchronized(pageLock) {
            val html = cachedHtml
            if (slug == cachedSlug && html != null && now - cachedAt < PAGE_TTL_MS) return html
        }
        val html = Http.getText("$BASE/manhua/$slug/", headers)
        synchronized(pageLock) {
            cachedSlug = slug
            cachedHtml = html
            cachedAt = now
        }
        return html
    }

    // ---------------------------------------------------------------- HTML 解析

    /**
     * 通用列表解析：分类页（`li` > `a.pic`）、最新更新页（`li.pic` > `a`）、排行榜（`li.pic` > `a`）
     * 三种结构共用同一套切块 + 字段抽取，块内优先取 `li.title`，其次取图片 alt。
     */
    private fun parseListCards(html: String): List<OnlineComic> {
        val anchors = listOf(html.indexOf("cy_list_mh"), html.indexOf("cy_new_list_mh")).filter { it >= 0 }
        val source = if (anchors.isEmpty()) html else html.substring(anchors.min())
        return source.split(LIST_ITEM_SPLIT_RE).drop(1).mapNotNull { block ->
            val slug = RANK_SLUG_RE.find(block)?.groupValues?.get(1)?.trim()?.trim('/')
                ?: return@mapNotNull null
            if (slug.isEmpty() || slug.contains('/')) return@mapNotNull null
            val title = firstGroup(block, SEARCH_TITLE_RE)
                .ifBlank { clean(firstGroup(block, RANK_ALT_RE)).removeSuffix("漫画") }
                .ifBlank { "未命名" }
            OnlineComic(
                sourceId = id,
                pathWord = slug,
                title = title,
                cover = firstGroup(block, RANK_SRC_RE),
                status = stripLabel(firstGroup(block, SEARCH_STATUS_RE), "状态"),
                updated = stripLabel(firstGroup(block, SEARCH_UPDATE_RE), "最新")
                    .ifBlank { stripLabel(clean(firstGroup(block, ZUIXIN_RE)), "最新") }
            )
        }.distinctBy { it.pathWord }
    }

    /** 搜索结果区每个条目由若干个 li 组成，按「下一个条目的起始 li」切块后逐块解析 */
    private fun parseSearch(html: String): List<OnlineComic> {
        val anchor = html.indexOf("cy_list_mh")
        val source = if (anchor >= 0) html.substring(anchor) else html
        return source.split(SEARCH_ITEM_SPLIT_RE)
            .mapNotNull { parseSearchItem(it) }
            .distinctBy { it.pathWord }
    }

    private fun parseSearchItem(block: String): OnlineComic? {
        val slug = SEARCH_SLUG_RE.find(block)?.groupValues?.get(1)
            ?.trim()?.trim('/')?.substringAfterLast('/') ?: return null
        if (slug.isEmpty()) return null
        return OnlineComic(
            sourceId = id,
            pathWord = slug,
            title = firstGroup(block, SEARCH_TITLE_RE).ifBlank { "未命名" },
            cover = firstGroup(block, SEARCH_COVER_RE),
            status = stripLabel(firstGroup(block, SEARCH_STATUS_RE), "状态"),
            updated = stripLabel(firstGroup(block, SEARCH_UPDATE_RE), "最新")
        )
    }

    private fun parseComic(slug: String, html: String): OnlineComic {
        val title = firstGroup(html, TITLE_RE)
        val author = firstGroup(html, AUTHOR_RE).ifBlank { firstGroup(html, AUTHOR_FALLBACK_RE) }
        val status = firstGroup(html, STATUS_RE).ifBlank { firstGroup(html, STATUS_FALLBACK_RE) }
        return OnlineComic(
            sourceId = id,
            pathWord = slug,
            title = title.ifBlank { "未命名" },
            author = author,
            cover = firstGroup(html, COVER_RE),
            theme = parseTheme(html),
            brief = parseBrief(html),
            status = status,
            updated = firstGroup(html, UPDATED_RE)
        )
    }

    /** 章节分组：一个 ul#mh-chapter-list-ol-N 为一组，站点当前通常只有「正文」一组 */
    private fun parseGroups(html: String): List<OnlineGroup> =
        UL_ID_RE.findAll(html).map { it.groupValues[1] }.distinct()
            .mapIndexed { index, ulId ->
                OnlineGroup(
                    name = if (index == 0) "正文" else "分组${index + 1}",
                    pathWord = index.toString(),
                    count = ulBody(html, ulId)?.let { CHAPTER_A_RE.findAll(it).count() } ?: 0
                )
            }.toList()

    private fun parseTheme(html: String): String {
        val block = TAG_BLOCK_RE.find(html)?.groupValues?.get(1) ?: return ""
        return A_TEXT_RE.findAll(block)
            .map { clean(it.groupValues[1]) }
            .filter { it.isNotEmpty() }
            .joinToString("·")
    }

    /** 简介取 meta description，去掉站点前缀与结尾省略号 */
    private fun parseBrief(html: String): String {
        val desc = firstGroup(html, DESC_META_RE)
        if (desc.isEmpty()) return ""
        val tail = desc.substringAfter("的简介", desc).trimStart('，', ',', '：', ':', ' ')
        return tail.trimEnd('…', '。', '.', ' ').trim()
    }

    private fun ulBody(html: String, ulId: String): String? {
        val head = Regex("""<ul[^>]*\bid="\Q$ulId\E"[^>]*>""").find(html) ?: return null
        val start = head.range.last + 1
        val end = html.indexOf("</ul>", start)
        return html.substring(start, if (end > 0) end else html.length)
    }

    // ---------------------------------------------------------------- 推荐 / 分类

    /** 分类页每页条数（站点分类页实测固定 30 条） */
    override val categoryPageSize: Int = 30

    /**
     * 站点分类为「单维路径」（/rexue/、/rihan/、/lianzai/），实测不支持题材 + 地区 + 进度组合，
     * 因此分类页只给一个「分类」维度，把题材、地区、进度并列在同一维度里，选谁就取谁的真实列表。
     */
    private val CATEGORIES: List<Pair<String, String>> = listOf(
        "rexue" to "热血",
        "gedou" to "格斗",
        "kehuan" to "科幻",
        "jingji" to "竞技",
        "gaoxiao" to "搞笑",
        "tuili" to "推理",
        "kongbu" to "恐怖",
        "danmei" to "耽美",
        "shaonv" to "少女",
        "lianai" to "恋爱",
        "shenghuo" to "生活",
        "zhanzheng" to "战争",
        "gushi" to "故事",
        "maoxian" to "冒险",
        "mohuan" to "魔幻",
        "xuanhuan" to "玄幻",
        "xiaoyuan" to "校园",
        "xuanyi" to "悬疑",
        "mengxi" to "萌系",
        "chuanyue" to "穿越",
        "hougong" to "后宫",
        "dushi" to "都市",
        "wuxia" to "武侠",
        "lishi" to "历史",
        "tongren" to "同人",
        "rihan" to "日韩",
        "neidi" to "内地",
        "gangntai" to "港台",
        "lianzai" to "连载中",
        "wanjie" to "完结"
    )

    override val categoryNotice: String =
        "猫咪漫画分类为单维路径，题材 / 地区 / 进度并列在同一维度；每类按站点分页每页 30 部。"

    /** 推荐分区每区条数 */
    private val recommendSectionSize = 12

    /** 推荐页三个可「换一批」的题材分区：分区 id → (题材路径, 标题) */
    private val recommendThemes = linkedMapOf(
        3 to ("rexue" to "热血推荐"),
        4 to ("lianai" to "恋爱精选"),
        5 to ("xuanhuan" to "玄幻热门")
    )

    /**
     * 推荐页分区：人气排行榜 TOP（`/paihang/`）+ 最新更新（`/new/`）+ 三个题材精选。
     * 任一分区拉取失败或为空则跳过，不伪造内容。
     */
    override suspend fun recommendSections(): List<RecommendSection> {
        val sections = mutableListOf<RecommendSection>()
        runCatching {
            parseRankCards(Http.getText("$BASE/paihang/", headers)).take(recommendSectionSize)
        }.getOrNull().orEmpty().takeIf { it.isNotEmpty() }?.let {
            sections.add(sectionOf(1, "人气排行榜", it))
        }
        runCatching {
            parseListCards(Http.getText("$BASE/new/", headers)).take(recommendSectionSize)
        }.getOrNull().orEmpty().takeIf { it.isNotEmpty() }?.let {
            sections.add(sectionOf(2, "最新更新", it))
        }
        recommendThemes.forEach { (sectionId, theme) ->
            runCatching {
                parseListCards(Http.getText("$BASE/${theme.first}/", headers)).take(recommendSectionSize)
            }.getOrNull().orEmpty().takeIf { it.isNotEmpty() }?.let {
                sections.add(sectionOf(sectionId, theme.second, it, swappable = true))
            }
        }
        return sections
    }

    /** 分区「换一批」：题材页按 `/题材/N.html` 顺延翻页，翻不到内容即返回 null */
    override suspend fun recommendSectionNext(section: RecommendSection, batch: Int): RecommendSection? {
        val entry = recommendThemes[section.id] ?: return null
        val page = batch + 1
        val comics = parseListCards(
            Http.getText("$BASE/${entry.first}/$page.html", headers)
        ).take(recommendSectionSize)
        if (comics.isEmpty()) return null
        return sectionOf(section.id, entry.second, comics, swappable = true)
    }

    /** 分类页筛选维度：单组「分类」（标签 id 为 [CATEGORIES] 下标 + 1，0 表示不限） */
    override suspend fun filterGroups(): List<FilterGroup> = listOf(
        FilterGroup(
            id = GROUP_CATEGORY,
            title = "分类",
            tags = CATEGORIES.mapIndexed { index, entry -> FilterTag(index + 1, entry.second) }
        )
    )

    override fun filterValueOf(groupId: Int, query: FilterQuery): Int =
        if (groupId == GROUP_CATEGORY) query.theme else 0

    override fun filterTagOf(groupId: Int, tagId: Int, query: FilterQuery): FilterQuery =
        if (groupId == GROUP_CATEGORY) query.copy(theme = tagId) else query

    /** 分类页结果：`/题材/` 第 1 页、`/题材/N.html` 第 N 页；站点无总数，按「满页即还有下一页」判断 */
    override suspend fun filterList(query: FilterQuery, page: Int, size: Int): FilterPage {
        val p = page.coerceAtLeast(1)
        val slug = CATEGORIES.getOrNull(query.theme - 1)?.first ?: "all"
        val url = if (p <= 1) "$BASE/$slug/" else "$BASE/$slug/$p.html"
        val comics = parseListCards(Http.getText(url, headers)).take(size.coerceAtLeast(1))
        val total = if (comics.size >= categoryPageSize) p * categoryPageSize + 1
        else (p - 1) * categoryPageSize + comics.size
        return FilterPage(comics, total)
    }

    private fun sectionOf(
        sectionId: Int,
        title: String,
        comics: List<OnlineComic>,
        swappable: Boolean = false
    ): RecommendSection =
        RecommendSection(
            id = sectionId,
            title = title,
            swappable = swappable,
            items = comics.map {
                RecommendItem(
                    id = it.pathWord,
                    title = it.title,
                    subtitle = it.updated.ifBlank { it.status },
                    cover = it.cover
                )
            }
        )

    /** 排行榜卡片：`<li class="pic"><a href="/manhua/slug/"><img alt=… src=…>` + `<li class="title">` */
    private fun parseRankCards(html: String): List<OnlineComic> {
        val anchor = html.indexOf("cy_ph_list")
        val source = if (anchor >= 0) html.substring(anchor) else html
        return source.split("<li class=\"pic\">").drop(1).mapNotNull { block ->
            val slug = RANK_SLUG_RE.find(block)?.groupValues?.get(1)?.trim()?.trim('/') ?: return@mapNotNull null
            if (slug.isEmpty() || slug.contains('/')) return@mapNotNull null
            val title = clean(firstGroup(block, RANK_ALT_RE)).removeSuffix("漫画")
                .ifBlank { clean(firstGroup(block, RANK_TITLE_RE)) }
                .ifBlank { "未命名" }
            OnlineComic(
                sourceId = id,
                pathWord = slug,
                title = title,
                cover = firstGroup(block, RANK_SRC_RE)
            )
        }.distinctBy { it.pathWord }
    }

    // ---------------------------------------------------------------- 章节图解密

    /** 解码 `qTcms_S_m_murl_e`：base64 → `$qingtiandy$` 分隔的图片直链 */
    private fun decryptImages(html: String): List<String> {
        val raw = CIPHER_RE.find(html)?.groupValues?.get(1)?.trim().orEmpty()
        if (raw.isEmpty()) return emptyList()
        val decoded = runCatching {
            String(Base64.decode(raw.replace("\\/", "/"), Base64.DEFAULT), Charsets.UTF_8)
        }.getOrNull() ?: return emptyList()
        return decoded.split("\$qingtiandy\$")
            .map { it.trim() }
            .filter { it.startsWith("http") }
            .distinct()
    }

    // ---------------------------------------------------------------- 文本工具

    private fun firstGroup(html: String, regex: Regex): String =
        regex.find(html)?.groupValues?.get(1)?.let { clean(it) }.orEmpty()

    /** 去掉「状态：」「最新：」这类标签前缀，保留值本身 */
    private fun stripLabel(raw: String, label: String): String =
        if (raw.startsWith(label)) raw.removePrefix(label).trimStart('：', ':', ' ') else raw

    private fun clean(raw: String): String {
        var text = raw.replace(TAG_RE, " ")
        text = text
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&hellip;", "…")
            .replace("&mdash;", "—")
        return text.replace(WHITESPACE_RE, " ").trim()
    }

    // ---------------------------------------------------------------- 正则常量

    /** 分类页唯一天度 id */
    private val GROUP_CATEGORY = 1

    private val RANK_SLUG_RE = Regex("""<a[^>]*href="/manhua/([^"/]+)/"""")
    private val RANK_ALT_RE = Regex("""alt="([^"]*)"""")
    private val RANK_SRC_RE = Regex("""<img[^>]*(?:data-src|src)="([^"]+)"""")
    private val RANK_TITLE_RE = Regex("""<li class="title">\s*<a[^>]*>(.*?)</a>""")

    private val SEARCH_ITEM_SPLIT_RE = Regex("""(?=<li>\s*<a[^>]*href="/manhua/)""")
    private val LIST_ITEM_SPLIT_RE = Regex("""(?=<li(?:\s[^>]*)?>\s*<a[^>]*href="/manhua/)""")
    private val ZUIXIN_RE = Regex("""<li class="zuixin"[^>]*>(.*?)</li>""", RegexOption.DOT_MATCHES_ALL)
    private val SEARCH_SLUG_RE = Regex("""<li>\s*<a[^>]*href="/manhua/([^"]+?)/"""")
    private val SEARCH_TITLE_RE = Regex("""<li class="title">\s*<a[^>]*>(.*?)</a>""")
    private val SEARCH_COVER_RE = Regex("""<img[^>]*src="([^"]+)"""")
    private val SEARCH_STATUS_RE = Regex("""<li class="zuozhe">(.*?)</li>""")
    private val SEARCH_UPDATE_RE = Regex("""<li class="updata">(.*?)</li>""")

    private val TITLE_RE = Regex("""<h1[^>]*>(.*?)</h1>""")
    private val AUTHOR_RE = Regex("""作者[：:]\s*<a[^>]*?title="([^"]+)"""")
    private val AUTHOR_FALLBACK_RE = Regex("""作者[：:]\s*<a[^>]*>([^<]+)<""")
    private val STATUS_RE = Regex("""状态[：:]\s*<font[^>]*>([^<]{1,10})</font>""")
    private val STATUS_FALLBACK_RE = Regex("""状态[：:]\s*([^<\s]{1,10})""")
    private val COVER_RE = Regex("""<img[^>]*src="(https?://img\.maomimh\.com/[^"]+)"""")
    private val TAG_BLOCK_RE = Regex("""<li class="biaoqian">(.*?)</li>""")
    private val A_TEXT_RE = Regex("""<a[^>]*>(.*?)</a>""")
    private val UPDATED_RE = Regex("""最新话[：:]\s*<a[^>]*>(.*?)</a>""")
    private val DESC_META_RE = Regex("""<meta[^>]*name="description"[^>]*content="([^"]*)"""")

    private val UL_ID_RE = Regex("""<ul[^>]*\bid="(mh-chapter-list-ol-\d+)"""")
    private val CHAPTER_A_RE = Regex(
        """<a[^>]*href="/manhua/[^"]*?/(\d+)\.html"[^>]*>\s*<p>(.*?)</p>""",
        RegexOption.DOT_MATCHES_ALL
    )
    private val CIPHER_RE = Regex("""qTcms_S_m_murl_e\s*=\s*["']([^"']+)["']""")

    private val TAG_RE = Regex("""<[^>]*>""")
    private val WHITESPACE_RE = Regex("""\s+""")
}
