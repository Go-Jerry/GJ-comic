package com.gcomic.app.data.online

import java.net.URLEncoder

/**
 * 包子漫画（baozimh）图源。
 *
 * 站点现状（2026-10 实测）：原主域 `cn.baozimh.com` / `www.baozimh.com` 在本机被连接重置
 * （WinError 10054），改用可直连的同源镜像 `cn.webmota.com`（Mihon「包子漫画+」扩展登记域名同源），
 * 镜像列表见 [MIRRORS]，运行时按顺序探测、命中后缓存 30 分钟。
 *
 * - 搜索：`/search?q=关键词`（HTML 列表，站点无翻页参数，靠前端「加载更多」，故只展示一页）
 * - 详情：`/comic/{slug}`（标题 `h1.comics-detail__title`、作者 `h2.comics-detail__author`、
 *   状态/题材 `div.tag-list > span.tag`、封面取 `de-info__bg` 背景图、简介 `comics-detail__desc`）
 * - 章节：详情页 `<a class="comics-chapters__item" href="/user/page_direct?comic_id=...&section_slot=N&chapter_slot=M">`，
 *   页面按「最新话在前」渲染，这里统一反转为「第 1 话在前」，与其它图源约定一致
 * - 章节图片：`/comic/chapter/{comic_id}/{section_slot}_{chapter_slot}.html`，
 *   图片为 `<amp-img class="comic-contain__item" data-src="https://s1.bzcdn.net/scomic/...jpg">` 直链
 *
 * 实测（匿名无登录、无需 JS 挑战）：搜索 → 详情 → 章节 → 图片（JPEG 直链）全链路可用，
 * 图片裸请求亦可取图，仍统一携带站点请求头以降低被风控概率。
 * 注意：详情页章节锚点会同时出现带 `_i6wg8y` 后缀与不带后缀两种 `comic_id`，仅前者是可读章节 id。
 */
class BaozimhSource(
    override val id: String = "baozimh",
    override val name: String = "包子漫画",
    customBase: String? = null
) : ComicSource {

    /** 导入图源时可自定义域名（优先于内置镜像列表） */
    private val customBase: String? = customBase?.trim()?.trimEnd('/')?.takeIf { it.isNotEmpty() }

    /** 可直连镜像（探测顺序即优先级）；原主域 cn/www.baozimh.com 实测被重置，故不列入 */
    private val mirrors = listOf(
        "https://cn.webmota.com",
        "https://www.webmota.com",
        "https://cn.twmanga.com",
        "https://cn.kukuc.co",
        "https://www.dinnerku.com"
    )

    override val imageHeaders: Map<String, String> = Http.headers(
        referer = "https://cn.webmota.com/",
        userAgent = Http.MOBILE_UA
    )

    /** 详情页与章节页请求头（图片同源请求头） */
    private fun headers(base: String): Map<String, String> = Http.headers(
        referer = "$base/",
        userAgent = Http.MOBILE_UA,
        extra = mapOf("Accept-Language" to "zh-CN,zh;q=0.9")
    )

    /** 站点图片域名（章节图 s1.bzcdn.net、封面 static-tw.baozimh.com 等） */
    override fun matchesImageHost(url: String): Boolean =
        url.contains("bzcdn.net", true) ||
            url.contains("baozimh.com", true) ||
            url.contains("baozicdn.com", true) ||
            url.contains("webmota.com", true) ||
            url.contains("twmanga.com", true) ||
            url.contains("kukuc.co", true) ||
            url.contains("dinnerku.com", true)

    /** 搜索无翻页参数，界面只展示一页结果 */
    override val paginated: Boolean = false

    override val pageSize: Int = 100

    // ---------------------------------------------------------------- 线路探测

    private val baseLock = Any()
    private var cachedBase: String? = null
    private var cachedAt = 0L

    private val baseTtlMs = 30 * 60 * 1000L

    /** 线路探测用的关键词（站点自身检索名） */
    private val probeKeyword = "海贼王"

    /**
     * 返回当前可用线路：逐个探测镜像的搜索页，命中列表标记即采用，
     * 结果缓存 [baseTtlMs]，避免每次请求都重探。
     */
    private suspend fun base(): String {
        val now = System.currentTimeMillis()
        synchronized(baseLock) {
            val b = cachedBase
            if (b != null && now - cachedAt < baseTtlMs) return b
        }
        val candidates = buildList {
            customBase?.let { add(it) }
            addAll(mirrors)
        }.distinct()
        val failures = mutableListOf<String>()
        for (candidate in candidates) {
            try {
                val html = Http.getText(
                    "$candidate/search?q=${URLEncoder.encode(probeKeyword, "UTF-8")}",
                    headers(candidate)
                )
                if (html.contains(CARD_MARK)) {
                    synchronized(baseLock) {
                        cachedBase = candidate
                        cachedAt = System.currentTimeMillis()
                    }
                    return candidate
                }
                failures += "$candidate（返回页面无检索结果标记）"
            } catch (e: Exception) {
                failures += "$candidate（${e.message?.take(60) ?: "请求失败"}）"
            }
        }
        throw SourceException("包子漫画线路均不可用：${failures.joinToString("；")}")
    }

    // ---------------------------------------------------------------- 详情页缓存

    private val pageTtlMs = 10 * 60 * 1000L

    private val pageLock = Any()
    private var cachedSlug: String? = null
    private var cachedHtml: String? = null
    private var cachedPageAt = 0L

    private suspend fun loadDetailPage(slug: String): String {
        val now = System.currentTimeMillis()
        synchronized(pageLock) {
            val html = cachedHtml
            if (slug == cachedSlug && html != null && now - cachedPageAt < pageTtlMs) return html
        }
        val b = base()
        val html = Http.getText("$b/comic/$slug", headers(b))
        synchronized(pageLock) {
            cachedSlug = slug
            cachedHtml = html
            cachedPageAt = now
        }
        return html
    }

    // ---------------------------------------------------------------- 接口实现

    override suspend fun search(keyword: String, offset: Int): List<OnlineComic> {
        val b = base()
        val html = Http.getText(
            "$b/search?q=${URLEncoder.encode(keyword, "UTF-8")}",
            headers(b)
        )
        return parseSearch(html)
    }

    override suspend fun detail(pathWord: String): OnlineComicDetail {
        val html = loadDetailPage(pathWord)
        val list = parseChapters(html, pathWord)
        if (list.isEmpty()) {
            throw SourceException("该作品在包子漫画没有可读章节（可能已下架），请切换其他图源")
        }
        return OnlineComicDetail(
            comic = parseComic(pathWord, html),
            groups = listOf(OnlineGroup(name = "正文", pathWord = "0", count = list.size))
        )
    }

    override suspend fun chapters(comic: OnlineComic, group: OnlineGroup): List<OnlineChapter> {
        val html = loadDetailPage(comic.pathWord)
        val list = parseChapters(html, comic.pathWord)
        if (list.isEmpty()) throw SourceException("章节列表解析失败，站点页面结构可能已调整")
        return list
    }

    override suspend fun pages(chapter: OnlineChapter): ChapterPages {
        val parts = chapter.uuid.split("|")
        if (parts.size != 3) throw SourceException("章节标识异常，请返回重新进入该作品")
        val (comicId, section, slot) = parts
        val b = base()
        val html = Http.getText(
            "$b/comic/chapter/$comicId/${section}_$slot.html",
            headers("$b/comic/$comicId")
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

    // ---------------------------------------------------------------- 推荐 / 分类

    /** 分类列表每页条数（站点实测分类页固定 37 条） */
    override val categoryPageSize: Int = 37

    /** 推荐分区每区条数 */
    private val recommendSectionSize = 12

    /** 推荐分区 id → (站点题材 slug, 分区标题)；`/list/new` 无题材参数，单独处理 */
    private val recommendThemes = linkedMapOf(
        SECTION_REXIE to ("rexie" to "热血推荐"),
        SECTION_GUFENG to ("gufeng" to "古风精选"),
        SECTION_LIANAI to ("lianai" to "恋爱日常")
    )

    /**
     * 推荐页分区：最近上架（`/list/new`）+ 三个题材精选（分类页第一页）。
     * 任一分区拉取失败或为空则跳过该分区，不伪造内容。
     */
    override suspend fun recommendSections(): List<RecommendSection> {
        val b = base()
        val sections = mutableListOf<RecommendSection>()
        runCatching {
            parseCards(Http.getText("$b/list/new", headers(b))).take(recommendSectionSize)
        }.getOrNull().orEmpty().takeIf { it.isNotEmpty() }?.let {
            sections.add(sectionOf(SECTION_NEW, "最近上架", it))
        }
        recommendThemes.forEach { (sectionId, theme) ->
            runCatching {
                parseCards(Http.getText(classifyUrl(b, theme.first, null, null, 1), headers(b)))
                    .take(recommendSectionSize)
            }.getOrNull().orEmpty().takeIf { it.isNotEmpty() }?.let {
                sections.add(sectionOf(sectionId, theme.second, it, swappable = true))
            }
        }
        return sections
    }

    /** 分区「换一批」：题材分区按分类页 page 顺延；最近上架页无翻页参数，不提供换批 */
    override suspend fun recommendSectionNext(section: RecommendSection, batch: Int): RecommendSection? {
        val entry = recommendThemes[section.id] ?: return null
        val b = base()
        val page = batch + 1
        val comics = parseCards(
            Http.getText(classifyUrl(b, entry.first, null, null, page), headers(b))
        ).take(recommendSectionSize)
        if (comics.isEmpty()) return null
        return sectionOf(section.id, entry.second, comics, swappable = true)
    }

    /** 分类页筛选维度：题材 / 地区 / 进度（维度 id 沿用 1/4/5，标签 id 为下表下标 + 1，0 表示全部） */
    override suspend fun filterGroups(): List<FilterGroup> = listOf(
        FilterGroup(
            id = GROUP_THEME,
            title = "题材",
            tags = THEMES.mapIndexed { index, entry -> FilterTag(index + 1, entry.second) }
        ),
        FilterGroup(
            id = GROUP_ZONE,
            title = "地区",
            tags = ZONES.mapIndexed { index, entry -> FilterTag(index + 1, entry.second) }
        ),
        FilterGroup(
            id = GROUP_STATUS,
            title = "进度",
            tags = STATES.mapIndexed { index, entry -> FilterTag(index + 1, entry.second) }
        )
    )

    override fun filterValueOf(groupId: Int, query: FilterQuery): Int = when (groupId) {
        GROUP_THEME -> query.theme
        GROUP_ZONE -> query.zone
        GROUP_STATUS -> query.status
        else -> 0
    }

    override fun filterTagOf(groupId: Int, tagId: Int, query: FilterQuery): FilterQuery = when (groupId) {
        GROUP_THEME -> query.copy(theme = tagId)
        GROUP_ZONE -> query.copy(zone = tagId)
        GROUP_STATUS -> query.copy(status = tagId)
        else -> query
    }

    /** 分类页结果：分类页 `?type=&region=&state=&filter=*&page=`，三维度可组合、可按页拉取 */
    override suspend fun filterList(query: FilterQuery, page: Int, size: Int): FilterPage {
        val p = page.coerceAtLeast(1)
        val type = THEMES.getOrNull(query.theme - 1)?.first
        val region = ZONES.getOrNull(query.zone - 1)?.first
        val state = STATES.getOrNull(query.status - 1)?.first
        val b = base()
        val html = Http.getText(classifyUrl(b, type, region, state, p), headers(b))
        val comics = parseCards(html).take(size.coerceAtLeast(1))
        val hasNext = html.contains("page=${p + 1}&") || html.contains("page=${p + 1}\"")
        val total = if (hasNext) p * size + 1 else (p - 1) * size + comics.size
        return FilterPage(comics, total)
    }

    /** 分类页地址：三个维度为空时传 all，filter=%2a 表示不限首字母 */
    private fun classifyUrl(base: String, type: String?, region: String?, state: String?, page: Int): String =
        buildString {
            append(base).append("/classify?type=").append(type ?: "all")
            append("&region=").append(region ?: "all")
            append("&state=").append(state ?: "all")
            append("&filter=%2a&page=").append(page.coerceAtLeast(1))
        }

    /** 推荐分区条目包装（点击时按 pathWord 直接进详情，包子漫画的标识本身就是详情路径） */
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
                    subtitle = it.theme.ifBlank { it.author },
                    cover = it.cover
                )
            }
        )

    // ---------------------------------------------------------------- HTML 解析

    /** 搜索结果：按每个卡片的封面锚点切块，逐块解析（同一卡片内有两个指向同作品的 a） */
    private fun parseSearch(html: String): List<OnlineComic> = parseCards(html)

    /** 列表页（搜索 / 分类 / 最近上架）通用解析 */
    private fun parseCards(html: String): List<OnlineComic> =
        html.split(CARD_SPLIT_RE).mapNotNull { parseSearchCard(it) }.distinctBy { it.pathWord }

    private fun parseSearchCard(block: String): OnlineComic? {
        val slug = SLUG_RE.find(block)?.groupValues?.get(1)?.trim()?.trim('/') ?: return null
        if (slug.isEmpty()) return null
        val title = clean(SLUG_TITLE_RE.find(block)?.groupValues?.get(1).orEmpty())
            .ifBlank { clean(firstGroup(block, TITLE_RE)) }
            .ifBlank { "未命名" }
        return OnlineComic(
            sourceId = id,
            pathWord = slug,
            title = title,
            author = clean(firstGroup(block, AUTHOR_RE)),
            cover = coverOf(block),
            theme = clean(firstGroup(block, KIND_RE))
        )
    }

    /** 卡片封面：跳过占位图 default_cover.png，取第一张真实封面并去掉缩略参数 */
    private fun coverOf(block: String): String = COVER_RE.findAll(block)
        .map { clean(it.groupValues[1]) }
        .firstOrNull { it.startsWith("http") && !it.contains("default_cover") }
        .orEmpty()
        .substringBefore('?')

    private fun parseComic(slug: String, html: String): OnlineComic {
        val tags = TAG_LIST_RE.find(html)?.value?.let { block ->
            TAG_RE.findAll(block).map { clean(it.groupValues[1]) }.filter { it.isNotEmpty() }.toList()
        }.orEmpty()
        val status = tags.firstOrNull { it.contains("连载") || it.contains("完结") }.orEmpty()
        val theme = tags.filter { it != status }.joinToString("·")
        val cover = COVER_BG_RE.find(html)?.groupValues?.get(1)?.let { clean(it) }
            ?.takeIf { it.startsWith("http") }
            ?: coverOf(html)
        return OnlineComic(
            sourceId = id,
            pathWord = slug,
            title = clean(firstGroup(html, DETAIL_TITLE_RE)).ifBlank { "未命名" },
            author = clean(firstGroup(html, DETAIL_AUTHOR_RE)),
            cover = cover.substringBefore('?'),
            theme = theme,
            brief = clean(firstGroup(html, DETAIL_DESC_RE)),
            status = status,
            updated = clean(firstGroup(html, DETAIL_LATEST_RE))
        )
    }

    /**
     * 章节列表：页面按「最新话在前」渲染，按 `section_slot` + `chapter_slot` 升序还原为
     * 「第 1 话在前」；`uuid` 编码为 `comic_id|section_slot|chapter_slot`，供 [pages] 重建章节页地址。
     */
    private fun parseChapters(html: String, slug: String): List<OnlineChapter> =
        CHAPTER_RE.findAll(html)
            .mapNotNull { m ->
                val comicId = m.groupValues[1].trim()
                val section = m.groupValues[2].toIntOrNull() ?: 0
                val slot = m.groupValues[3].toIntOrNull() ?: return@mapNotNull null
                val name = clean(m.groupValues[4])
                if (comicId.isEmpty() || name.isEmpty()) return@mapNotNull null
                (section to slot) to OnlineChapter("$comicId|$section|$slot", name, slug)
            }
            .sortedWith(Comparator { a, b ->
                val bySection = a.first.first.compareTo(b.first.first)
                if (bySection != 0) bySection else a.first.second.compareTo(b.first.second)
            })
            .map { it.second }
            .distinctBy { it.uuid }
            .toList()

    /** 章节页图片：`data-src` 为主、`src` 兜底，按文档顺序即页序 */
    private fun parsePages(html: String): List<String> {
        val dataSrc = IMG_DATA_SRC_RE.findAll(html).map { clean(it.groupValues[1]) }
        val src = IMG_SRC_RE.findAll(html).map { clean(it.groupValues[1]) }
        return (dataSrc + src)
            .filter { it.startsWith("http") }
            .distinct()
            .toList()
    }

    // ---------------------------------------------------------------- 文本工具

    private fun firstGroup(html: String, regex: Regex): String =
        regex.find(html)?.groupValues?.get(1).orEmpty()

    private fun clean(raw: String): String {
        var text = raw.replace(HTML_TAG_RE, " ")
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

    /** 列表命中标记（搜索结果区容器 class） */
    private val CARD_MARK = "comics-card"

    /** 列表按卡片封面锚点切块（分类页锚点 class 额外带 `text-decoration-none`，故 class 值按前缀匹配） */
    private val CARD_SPLIT_RE = Regex("""(?=<a href="/comic/[^"]+"[^>]*class="comics-card__poster[^"]*")""")
    private val SLUG_RE = Regex("""<a href="/comic/([^"]+)"[^>]*class="comics-card__poster[^"]*"""")
    private val SLUG_TITLE_RE = Regex("""<a href="/comic/[^"]+"[^>]*\btitle="([^"]*)"""")
    private val TITLE_RE = Regex("""<h3[^>]*>([\s\S]*?)</h3>""")
    private val AUTHOR_RE = Regex("""<small class="tags[^"]*"[^>]*>([\s\S]*?)</small>""")
    private val KIND_RE = Regex("""<span class="tab[^"]*"[^>]*>([\s\S]*?)</span>""")
    /** 卡片封面：默认封面 default_cover.png 需跳过，优先取真实封面 */
    private val COVER_RE = Regex("""<amp-img[^>]*\bsrc="([^"]+)"[^>]*>""")

    private val DETAIL_TITLE_RE = Regex("""<h1 class="comics-detail__title"[^>]*>([\s\S]*?)</h1>""")
    private val DETAIL_AUTHOR_RE = Regex("""<h2 class="comics-detail__author"[^>]*>([\s\S]*?)</h2>""")
    private val TAG_LIST_RE = Regex("""<div class="tag-list"[^>]*>([\s\S]*?)</div>""")
    private val TAG_RE = Regex("""<span class="tag"[^>]*>([\s\S]*?)</span>""")
    private val DETAIL_DESC_RE = Regex("""<div class="comics-detail__desc[^"]*"[^>]*>([\s\S]*?)</div>""")
    private val DETAIL_LATEST_RE = Regex("""最新：\s*<a[^>]*>([\s\S]*?)</a>""")
    private val COVER_BG_RE = Regex("""<div class="de-info__bg"[^>]*background-image:url\('([^']+)'\)""")

    private val CHAPTER_RE = Regex(
        """<a href="/user/page_direct\?comic_id=([^"&]+)&amp;section_slot=(\d+)&amp;chapter_slot=(\d+)"[^>]*class="comics-chapters__item"[^>]*>[\s\S]{0,200}?<span[^>]*>([\s\S]*?)</span>"""
    )
    private val IMG_DATA_SRC_RE = Regex(
        """<amp-img[^>]*\bdata-src="([^"]+)"[^>]*class="comic-contain__item""""
    )
    private val IMG_SRC_RE = Regex(
        """<amp-img[^>]*\bsrc="([^"]+)"[^>]*class="comic-contain__item""""
    )

    private val HTML_TAG_RE = Regex("""<[^>]*>""")
    private val WHITESPACE_RE = Regex("""\s+""")

    // ---------------------------------------------------------------- 推荐 / 分类常量

    /** 推荐分区 id */
    private companion object {
        const val SECTION_NEW = 1
        const val SECTION_REXIE = 2
        const val SECTION_GUFENG = 3
        const val SECTION_LIANAI = 4

        /** 分类页筛选维度 id（与图源接口默认映射一致：1 题材 / 4 地区 / 5 进度） */
        const val GROUP_THEME = 1
        const val GROUP_ZONE = 4
        const val GROUP_STATUS = 5

        /** 分类页题材（站点 type 参数，实测取自分类页筛选栏） */
        val THEMES: List<Pair<String, String>> = listOf(
            "lianai" to "恋爱",
            "chunai" to "纯爱",
            "gufeng" to "古风",
            "yineng" to "异能",
            "xuanyi" to "悬疑",
            "juqing" to "剧情",
            "kehuan" to "科幻",
            "qihuan" to "奇幻",
            "xuanhuan" to "玄幻",
            "chuanyue" to "穿越",
            "mouxian" to "冒险",
            "tuili" to "推理",
            "wuxia" to "武侠",
            "gedou" to "格斗",
            "zhanzheng" to "战争",
            "rexie" to "热血",
            "gaoxiao" to "搞笑",
            "danuzhu" to "大女主",
            "dushi" to "都市",
            "zongcai" to "总裁",
            "hougong" to "后宫",
            "richang" to "日常",
            "hanman" to "韩漫",
            "shaonian" to "少年",
            "qita" to "其它"
        )

        /** 分类页地区 */
        val ZONES: List<Pair<String, String>> = listOf(
            "cn" to "国漫",
            "jp" to "日本",
            "kr" to "韩国",
            "en" to "欧美"
        )

        /** 分类页进度 */
        val STATES: List<Pair<String, String>> = listOf(
            "serial" to "连载中",
            "pub" to "已完结"
        )
    }
}
