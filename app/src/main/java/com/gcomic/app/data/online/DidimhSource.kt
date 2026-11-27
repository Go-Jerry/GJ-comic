package com.gcomic.app.data.online

import java.net.URLEncoder

/**
 * 滴滴漫画（didimh）图源。
 *
 * - 搜索：`/d4c?searchkey=关键词`（HTML 列表，单页最多 100 条，站点未提供翻页参数，`&page=N` 实测无效）
 * - 详情：`/comic/{slug}/`（og:title / og:novel:author / og:image / og:novel:category /
 *   og:description / og:novel:status / og:novel:update_time）
 * - 章节：详情页 `<a class="j-chapter-link" href="/comic/{slug}/{id}.html">`，页面按升序渲染（第 1 话在前）
 * - 章节图片：站点存在两套章节页模板，均已兼容解析——
 *   1. 新话：`<img key="N" ... data-original="直链">`（图床 res2.tupian.run，按 key 升序还原页序）
 *   2. 旧话：`<img src="http://img3.ppmh.top/tu36mh.php?...&tu=<真实地址>/N">` 代理形式，
 *      取 `tu` 参数还原真实地址，按文档顺序排列
 *
 * 实测（匿名无登录）：搜索 → 详情 → 章节 → 图片全链路可访问，图片直链无需 Referer
 * （仍统一携带站点请求头以降低被风控概率）。
 *
 * 实测遗留问题（如实记录，非客户端可修复）：旧模板话次图床 `img001.shmkks.com` /
 * `img3.ppmh.top` 当前已不可达（站点自身资源失效），这类历史话次会逐图加载失败；
 * 新模板话次（实测约第 51 话之后）图床 `res2.tupian.run` 可正常取图。
 *
 * 站点结构与字段可能调整，解析均保留兜底分支；实测记录见工程规格文档。
 */
class DidimhSource(
    override val id: String = "didimh",
    override val name: String = "滴滴漫画",
    customBase: String? = null
) : ComicSource {

    /** 站点线路：导入图源时可自定义域名 */
    private val BASE: String =
        customBase?.trim()?.trimEnd('/')?.takeIf { it.isNotEmpty() } ?: "https://www.didimh.com"

    private val UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/120 Safari/537.36"

    private val headers = mapOf("User-Agent" to UA, "Referer" to "$BASE/")

    /** 章节图床 res2.tupian.run 实测裸请求亦可取图，仍统一携带站点请求头 */
    override val imageHeaders: Map<String, String> = mapOf("User-Agent" to UA, "Referer" to "$BASE/")

    /** 章节图床与封面图床（新模板 res2.tupian.run、旧模板 shmkks/ppmh 代理） */
    override fun matchesImageHost(url: String): Boolean =
        url.contains("tupian.run", true) ||
            url.contains("shmkks.com", true) ||
            url.contains("ppmh.top", true) ||
            url.contains("didimh.com", true)

    /** 搜索接口无翻页参数，界面只展示一页结果 */
    override val paginated: Boolean = false

    /** 搜索单页最多返回 100 条 */
    override val pageSize: Int = 100

    // ---------------------------------------------------------------- 详情页缓存

    private val PAGE_TTL_MS = 10 * 60 * 1000L

    private val pageLock = Any()
    private var cachedSlug: String? = null
    private var cachedHtml: String? = null
    private var cachedAt = 0L

    // ---------------------------------------------------------------- 接口实现

    override suspend fun search(keyword: String, offset: Int): List<OnlineComic> {
        val html = Http.getText(
            "$BASE/d4c?searchkey=${URLEncoder.encode(keyword, "UTF-8")}",
            headers
        )
        return parseSearch(html)
    }

    override suspend fun detail(pathWord: String): OnlineComicDetail {
        val html = loadDetailPage(pathWord)
        val chapters = parseChapters(html, pathWord)
        if (chapters.isEmpty()) {
            throw SourceException("该作品在滴滴漫画没有可读章节（可能已下架），请切换其他图源")
        }
        return OnlineComicDetail(
            comic = parseComic(pathWord, html),
            groups = listOf(OnlineGroup(name = "正文", pathWord = "0", count = chapters.size))
        )
    }

    override suspend fun chapters(comic: OnlineComic, group: OnlineGroup): List<OnlineChapter> {
        val html = loadDetailPage(comic.pathWord)
        val list = parseChapters(html, comic.pathWord)
        if (list.isEmpty()) throw SourceException("章节列表解析失败，站点页面结构可能已调整")
        return list
    }

    override suspend fun pages(chapter: OnlineChapter): ChapterPages {
        val html = Http.getText(
            "$BASE/comic/${chapter.comicPathWord}/${chapter.uuid}.html",
            headers
        )
        val urls = parsePages(html)
        if (urls.isEmpty()) {
            return ChapterPages(
                emptyList(),
                locked = true,
                message = "未获取到图片（站点页面结构可能已调整，或该话暂不可读）"
            )
        }
        return ChapterPages(urls)
    }

    /**
     * 章节图片解析，兼容站点两套章节页模板：
     * - 新模板：`<img key="N" ... data-original="直链">`，按 key 升序还原页序；
     * - 旧模板：`<img src="http://img3.ppmh.top/tu36mh.php?...&tu=<真实地址>/N">`，
     *   取代理参数 tu 还原真实地址，按文档顺序（即页面顺序）排列。
     * 先按新模板取图，取不到时回退旧模板，避免两套模板互相污染。
     */
    private fun parsePages(html: String): List<String> {
        val keyed = PAGE_IMG_RE.findAll(html)
            .map { (it.groupValues[1].toIntOrNull() ?: Int.MAX_VALUE) to clean(it.groupValues[2]) }
            .filter { it.second.startsWith("http") }
            .sortedBy { it.first }
            .map { it.second }
            .distinct()
            .toList()
        if (keyed.isNotEmpty()) return keyed

        // 旧模板：从代理地址的 tu 参数中取回真实图片地址（去掉代理追加的 /N 尾缀）
        return PROXY_IMG_RE.findAll(html)
            .mapNotNull { m ->
                TU_PARAM_RE.find(m.groupValues[1])?.groupValues?.get(1)
                    ?.let { clean(it).replace(PROXY_TAIL_RE, "") }
                    ?.takeIf { it.startsWith("http") }
            }
            .distinct()
            .toList()
    }

    // ---------------------------------------------------------------- 详情页加载

    private suspend fun loadDetailPage(slug: String): String {
        val now = System.currentTimeMillis()
        synchronized(pageLock) {
            val html = cachedHtml
            if (slug == cachedSlug && html != null && now - cachedAt < PAGE_TTL_MS) return html
        }
        val html = Http.getText("$BASE/comic/$slug/", headers)
        synchronized(pageLock) {
            cachedSlug = slug
            cachedHtml = html
            cachedAt = now
        }
        return html
    }

    // ---------------------------------------------------------------- HTML 解析

    /** 搜索结果区每个条目为一个 div.common-comic-item，按条目起始位置切块后逐块解析 */
    private fun parseSearch(html: String): List<OnlineComic> = html.split(ITEM_SPLIT_RE)
        .mapNotNull { parseSearchItem(it) }
        .distinctBy { it.pathWord }

    private fun parseSearchItem(block: String): OnlineComic? {
        val slug = SLUG_RE.find(block)?.groupValues?.get(1)?.trim() ?: return null
        if (slug.isEmpty()) return null
        // 标题取封面图 alt（站点模板中 comic__title 的 a[href] 误用了简介文本，不能作为标题）
        val title = firstGroup(block, ALT_RE)
            .ifBlank { firstGroup(block, TITLE_FALLBACK_RE) }
            .ifBlank { "未命名" }
        return OnlineComic(
            sourceId = id,
            pathWord = slug,
            title = title,
            cover = firstGroup(block, COVER_RE),
            brief = firstGroup(block, FEATURE_RE).trimEnd('…', '.', ' '),
            updated = firstGroup(block, UPDATE_RE).trimEnd('…', '.', ' ')
        )
    }

    private fun parseComic(slug: String, html: String): OnlineComic {
        val title = metaContent(html, "og:title").ifBlank {
            metaContent(html, "og:novel:book_name").removeSuffix("漫画")
        }
        return OnlineComic(
            sourceId = id,
            pathWord = slug,
            title = title.ifBlank { "未命名" },
            author = metaContent(html, "og:novel:author"),
            cover = metaContent(html, "og:image"),
            theme = metaContent(html, "og:novel:category"),
            brief = parseBrief(html),
            status = metaContent(html, "og:novel:status"),
            updated = metaContent(html, "og:novel:update_time")
        )
    }

    /** 章节列表：站点按「第 1 话在前」渲染，与其他图源约定一致，无需反转 */
    private fun parseChapters(html: String, slug: String): List<OnlineChapter> =
        CHAPTER_RE.findAll(html).mapNotNull { m ->
            val cid = m.groupValues[1].trim()
            val cname = clean(m.groupValues[2])
            if (cid.isEmpty() || cname.isEmpty()) null else OnlineChapter(cid, cname, slug)
        }.distinctBy { it.uuid }.toList()

    /** 简介取 og:description，去掉开头「《书名》漫画」这类冗余前缀 */
    private fun parseBrief(html: String): String {
        val desc = metaContent(html, "og:description")
        if (desc.isEmpty()) return ""
        return BRIEF_PREFIX_RE.replace(desc, "").trimEnd('…', '.', ' ').trim()
    }

    // ---------------------------------------------------------------- 文本工具

    /** 取 <meta property="..."> 标签的 content 值（兼容属性顺序不一致） */
    private fun metaContent(html: String, prop: String): String {
        val tag = META_TAG_RE.findAll(html)
            .firstOrNull { it.value.contains("property=\"$prop\"") }
            ?.value ?: return ""
        return clean(META_CONTENT_RE.find(tag)?.groupValues?.get(1).orEmpty())
    }

    private fun firstGroup(html: String, regex: Regex): String =
        regex.find(html)?.groupValues?.get(1)?.let { clean(it) }.orEmpty()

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

    // ---------------------------------------------------------------- 推荐页 / 分类页（HTML 列表页实测）

    /**
     * 推荐分区：站点分类列表页（`/sort/{slug}/{page}/`）。
     *
     * 实测（2026-11-09，匿名）：列表页与搜索结果页使用同一套卡片模板
     * （`div.common-comic-item` ＋ `a.cover[href=/comic/{slug}/]` ＋ `img[data-original]`），
     * 因此直接复用 [parseSearch] 解析；翻页为 `/sort/{slug}/{page}/`，用于「换一批」。
     */
    override suspend fun recommendSections(): List<RecommendSection> {
        val sections = mutableListOf<RecommendSection>()
        RECOMMEND_TOPICS.forEach { (sectionId, entry) ->
            runCatching {
                parseSearch(Http.getText(sortUrl(entry.first, 1, 0), headers)).take(RECOMMEND_SIZE)
            }.getOrNull().orEmpty().takeIf { it.isNotEmpty() }?.let {
                sections.add(
                    RecommendSection(
                        id = sectionId,
                        title = entry.second,
                        swappable = true,
                        items = it.map { c -> RecommendItem(id = c.pathWord, title = c.title, cover = c.cover) }
                    )
                )
            }
        }
        return sections
    }

    /** 分区「换一批」：按分类列表页 page 顺延（每页 12 条） */
    override suspend fun recommendSectionNext(section: RecommendSection, batch: Int): RecommendSection? {
        val entry = RECOMMEND_TOPICS[section.id] ?: return null
        val comics = parseSearch(Http.getText(sortUrl(entry.first, batch + 1, 0), headers))
            .take(RECOMMEND_SIZE)
        if (comics.isEmpty()) return null
        return RecommendSection(
            id = section.id,
            title = entry.second,
            swappable = true,
            items = comics.map { RecommendItem(id = it.pathWord, title = it.title, cover = it.cover) }
        )
    }

    /** 分类页筛选维度：题材（id=1，标签为下表下标）＋ 地区（id=4，站点 diqu_ 编号） */
    override suspend fun filterGroups(): List<FilterGroup> = listOf(
        FilterGroup(
            id = GROUP_THEME,
            title = "题材",
            tags = listOf(FilterTag(0, "全部")) +
                TOPICS.mapIndexed { index, entry -> FilterTag(index + 1, entry.second) }
        ),
        FilterGroup(
            id = GROUP_ZONE,
            title = "地区",
            tags = listOf(FilterTag(0, "全部")) + ZONES.map { FilterTag(it.first, it.second) }
        )
    )

    /**
     * 分类列表：`/sort/{slug}/{page}/`，地区筛选追加 `/diqu_{n}/`。
     * 实测 `/sort/all/1/diqu_1/`、`/sort/rexue/1/diqu_3/` 均返回真实筛选结果（每页 12 条）。
     */
    override suspend fun filterList(query: FilterQuery, page: Int, size: Int): FilterPage {
        val html = Http.getText(sortUrl(themeSlug(query.theme), page, query.zone), headers)
        val total = TOTAL_RE.find(html)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        return FilterPage(comics = parseSearch(html), total = total)
    }

    private fun themeSlug(themeId: Int): String =
        TOPICS.getOrNull(themeId - 1)?.first ?: "all"

    private fun sortUrl(slug: String, page: Int, zone: Int): String {
        val base = "$BASE/sort/$slug/$page/"
        return if (zone > 0) "$base" + "diqu_$zone/" else base
    }

    // ---------------------------------------------------------------- 正则常量

    private val ITEM_SPLIT_RE = Regex("""(?=<div class="common-comic-item">)""")
    private val SLUG_RE = Regex("""<a class="cover" href="/comic/([^"/]+)/"""")
    private val ALT_RE = Regex("""<img[^>]*\balt="([^"]*)"""")
    private val COVER_RE = Regex("""<img[^>]*\bdata-original="([^"]+)"""")
    private val TITLE_FALLBACK_RE = Regex("""<p class="comic__title">\s*<a[^>]*>(.*?)</a>""")
    private val FEATURE_RE = Regex("""<p class="comic-feature">(.*?)</p>""")
    private val UPDATE_RE = Regex("""<p class="comic-update">\s*更至：\s*<a[^>]*>(.*?)</a>""")

    private val CHAPTER_RE = Regex(
        """<a class="j-chapter-link" href="/comic/[^"]*?/(\d+)\.html"[^>]*>\s*(.*?)\s*</a>""",
        RegexOption.DOT_MATCHES_ALL
    )
    private val PAGE_IMG_RE = Regex("""<img\s+key="(\d+)"[^>]*?\bdata-original="([^"]+)"""")
    /** 旧模板章节图：代理脚本地址（真实地址内嵌在 tu 参数里） */
    private val PROXY_IMG_RE = Regex("""<img[^>]*\bsrc="(https?://[^"]*?tu36mh\.php\?[^"]*)"""")
    private val TU_PARAM_RE = Regex("""[?&]tu=([^&"]+)""")
    /** 代理追加在真实地址尾部的页码尾缀，如 `.../0` */
    private val PROXY_TAIL_RE = Regex("""/\d+$""")

    /** 列表页「共 N 条筛选结果」总条数 */
    private val TOTAL_RE = Regex("""共\s*<span[^>]*>(\d+)</span>\s*条""")

    /** 分类页每页条数（实测固定 12 条） */
    override val categoryPageSize: Int get() = 12

    override val categoryNotice: String get() =
        "滴滴漫画分类页每页固定 12 条，题材与地区可组合筛选；页码为站点真实分页。"

    private val META_TAG_RE = Regex("""<meta[^>]*>""")
    private val META_CONTENT_RE = Regex("""content="([^"]*)"""")
    private val BRIEF_PREFIX_RE = Regex("""^《[^》]{1,40}》\s*漫画[:：]?\s*""")

    private val TAG_RE = Regex("""<[^>]*>""")
    private val WHITESPACE_RE = Regex("""\s+""")

    // ---------------------------------------------------------------- 推荐 / 分类常量（2026-11-09 实测抓取 /sort/）

    private companion object {
        const val GROUP_THEME = 1
        const val GROUP_ZONE = 4
        const val RECOMMEND_SIZE = 18

        /** 站点题材（`/sort/{slug}/{page}/`），顺序即分类页标签 id（下标 + 1） */
        val TOPICS: List<Pair<String, String>> = listOf(
            "xiaoyuan" to "校园", "gaoxiao" to "搞笑", "hougong" to "后宫", "shenghuo" to "生活",
            "lianai" to "恋爱", "bazong" to "霸总", "rexue" to "热血", "kehuan" to "科幻",
            "gufeng" to "古风", "zhenren" to "真人", "xuanyi" to "悬疑", "chuanyue" to "穿越",
            "danmei" to "耽美", "kongbu" to "恐怖", "xiuzhen" to "修真", "baihe" to "百合",
            "hanman" to "韩漫", "nvzhu" to "女主"
        )

        /** 站点地区筛选（`/sort/all/{page}/diqu_{n}/`） */
        val ZONES: List<Pair<Int, String>> = listOf(
            1 to "韩国", 2 to "日本", 3 to "国漫", 4 to "欧美", 5 to "港台"
        )

        /** 推荐页分区（分区 id 与题材 slug） */
        val RECOMMEND_TOPICS: Map<Int, Pair<String, String>> = linkedMapOf(
            1 to ("rexue" to "热血连载"),
            2 to ("lianai" to "恋爱精选"),
            3 to ("danmei" to "耽美专区")
        )
    }
}
