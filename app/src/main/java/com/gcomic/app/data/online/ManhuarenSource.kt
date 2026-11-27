package com.gcomic.app.data.online

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

/**
 * 漫画人（manhuaren）图源。
 *
 * - 搜索：`search.ashx` 返回 JSON 数组（无分页参数，一次返回全部命中）
 * - 详情：移动端 HTML 页面，需解析标题 / 封面 / 作者 / 题材 / 简介 / 章节分组
 * - 章节图片：藏在章节页的 Dean Edwards packer 压缩脚本里，需先解包再抽取直链
 *
 * 站点结构与签名规则会不定期调整，解析逻辑均保留兜底分支；接口实测记录见工程 temp 目录规格文档。
 */
class ManhuarenSource(
    override val id: String = "manhuaren",
    override val name: String = "漫画人",
    customBase: String? = null
) : ComicSource {

    /** 站点线路：导入图源时可自定义域名 */
    private val BASE: String =
        customBase?.trim()?.trimEnd('/')?.takeIf { it.isNotEmpty() } ?: "https://www.manhuaren.com"

    private val UA =
        "Mozilla/5.0 (Linux; Android 13; SM-G991B) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36"

    private val headers = mapOf("User-Agent" to UA, "Referer" to "$BASE/")

    /** 图片必须带站点 Referer，否则可能被拒 */
    override val imageHeaders: Map<String, String> = mapOf("User-Agent" to UA, "Referer" to "$BASE/")

    override fun matchesImageHost(url: String): Boolean = url.contains("cdndm5.com", true)

    /** 搜索接口无分页参数，一次返回全部结果 */
    override val paginated: Boolean = false

    // ---------------------------------------------------------------- 详情页缓存

    private val PAGE_TTL_MS = 10 * 60 * 1000L

    private val pageLock = Any()
    private var cachedSlug: String? = null
    private var cachedHtml: String? = null
    private var cachedAt = 0L

    // ---------------------------------------------------------------- 推荐 / 分类页

    /** 分类页说明：站点未公开题材筛选入口，可用维度只有榜单排序与连载状态 */
    override val categoryNotice: String =
        "分类维度为站点榜单排序与连载状态（站点未公开题材筛选入口），结果为站点列表接口的真实数据"

    /** 站点分类列表接口每页 21 条 */
    override val categoryPageSize: Int = 21

    /** 推荐分区每区条数 */
    private val recommendSectionSize = 12

    /** 推荐页分区：站点三个榜单入口（最热门 / 最近更新 / 最新上架） */
    override suspend fun recommendSections(): List<RecommendSection> {
        val plans = listOf(
            Triple(1, "最热门", SORT_HOT),
            Triple(2, "最近更新", SORT_UPDATE),
            Triple(3, "最新上架", SORT_NEW)
        )
        val sections = mutableListOf<RecommendSection>()
        for ((sectionId, title, sort) in plans) {
            val comics = runCatching {
                classComics(sort = sort, status = 0, page = 1, size = recommendSectionSize).first
            }.getOrNull().orEmpty()
            if (comics.isEmpty()) continue
            sections.add(
                RecommendSection(
                    id = sectionId,
                    title = title,
                    items = comics.map {
                        RecommendItem(
                            id = it.pathWord,
                            title = it.title,
                            subtitle = it.author.ifBlank { it.updated },
                            cover = it.cover
                        )
                    }
                )
            )
        }
        return sections
    }

    /** 分类页筛选维度：榜单排序 / 连载状态（标签 id 直接取站点接口参数值） */
    override suspend fun filterGroups(): List<FilterGroup> = listOf(
        FilterGroup(
            id = GROUP_SORT,
            title = "榜单",
            tags = listOf(
                FilterTag(SORT_HOT, "最热门"),
                FilterTag(SORT_UPDATE, "最近更新"),
                FilterTag(SORT_NEW, "最新上架")
            )
        ),
        FilterGroup(
            id = GROUP_STATUS,
            title = "进度",
            tags = listOf(
                FilterTag(STATUS_ONGOING, "连载中"),
                FilterTag(STATUS_FINISHED, "已完结")
            )
        )
    )

    override fun filterValueOf(groupId: Int, query: FilterQuery): Int = when (groupId) {
        GROUP_SORT -> query.extra
        GROUP_STATUS -> query.status
        else -> 0
    }

    override fun filterTagOf(groupId: Int, tagId: Int, query: FilterQuery): FilterQuery = when (groupId) {
        GROUP_SORT -> query.copy(extra = tagId)
        GROUP_STATUS -> query.copy(status = tagId)
        else -> query
    }

    /** 分类页结果：站点分类列表接口分页拉取（排序 + 状态可组合） */
    override suspend fun filterList(query: FilterQuery, page: Int, size: Int): FilterPage {
        val sort = query.extra.takeIf { it > 0 } ?: SORT_HOT
        val status = query.status.takeIf { it > 0 } ?: 0
        val (comics, total) = classComics(
            sort = sort,
            status = status,
            page = page.coerceAtLeast(1),
            size = size.coerceAtLeast(1)
        )
        return FilterPage(comics, total)
    }

    /**
     * 站点分类列表接口：`POST dm5.ashx`（action=getclasscomics），返回 (漫画列表, 总数)。
     * [sort] 为榜单排序（10 最热门 / 2 最近更新 / 18 最新上架），[status] 为进度（0 全部 / 1 连载中 / 2 已完结）。
     */
    private suspend fun classComics(
        sort: Int,
        status: Int,
        page: Int,
        size: Int
    ): Pair<List<OnlineComic>, Int> {
        val text = Http.postForm(
            "$BASE/dm5.ashx?d=${System.currentTimeMillis()}",
            mapOf(
                "action" to "getclasscomics",
                "pageindex" to page.toString(),
                "pagesize" to size.toString(),
                "categoryid" to "0",
                "tagid" to "0",
                "status" to status.toString(),
                "usergroup" to "0",
                "pay" to "-1",
                "areaid" to "0",
                "sort" to sort.toString(),
                "iscopyright" to "0"
            ),
            headers + mapOf(
                "Referer" to "$BASE/manhua-list/",
                "X-Requested-With" to "XMLHttpRequest"
            )
        )
        val json = runCatching { JSONObject(text) }.getOrNull()
            ?: return emptyList<OnlineComic>() to 0
        val arr = json.optJSONArray("UpdateComicItems")
            ?: return emptyList<OnlineComic>() to 0
        val comics = (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            // UrlKey 形如 manhua-xxx，与详情页路径一致，可直接作为详情标识
            val key = o.optString("UrlKey", "").trim()
            if (key.isEmpty()) return@mapNotNull null
            OnlineComic(
                sourceId = id,
                pathWord = key,
                title = o.optString("Title", "").trim().ifBlank { "未命名" },
                author = o.optJSONArray("Author")?.let { a ->
                    (0 until a.length())
                        .mapNotNull { j -> a.optString(j, "").trim().takeIf { it.isNotEmpty() } }
                        .joinToString(" / ")
                }.orEmpty(),
                cover = o.optString("ShowPicUrlB", "").trim().ifBlank { o.optString("Logo", "").trim() },
                updated = o.optString("ShowLastPartName", "").trim(),
                status = if (o.optInt("Status", 0) == 1) "已完结" else "连载中"
            )
        }
        return comics to json.optInt("Count", 0)
    }

    private companion object {

        /** 站点未公开题材筛选入口，可用维度只有榜单与进度 */
        const val GROUP_SORT = 6
        const val GROUP_STATUS = 5

        /** 站点榜单排序值 */
        const val SORT_HOT = 10
        const val SORT_UPDATE = 2
        const val SORT_NEW = 18

        /** 站点连载状态值 */
        const val STATUS_ONGOING = 1
        const val STATUS_FINISHED = 2
    }

    // ---------------------------------------------------------------- 接口实现

    override suspend fun search(keyword: String, offset: Int): List<OnlineComic> {
        if (offset > 0) return emptyList()
        val q = URLEncoder.encode(keyword, "UTF-8")
        val text = Http.getText(
            "$BASE/search.ashx?d=${System.currentTimeMillis()}&t=$q&language=1&isremovehtml=1",
            headers
        ).trim()
        // 站点在异常/风控时会返回 HTML 页面而非 JSON
        if (!text.startsWith("[")) return emptyList()
        val arr = runCatching { JSONArray(text) }.getOrNull() ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val slug = o.optString("Url", "").trim()
            if (slug.isEmpty()) return@mapNotNull null
            OnlineComic(
                sourceId = id,
                pathWord = slug,
                title = o.optString("Title", "").trim().ifBlank { "未命名" },
                updated = o.optString("LastPartName", "").trim()
            )
        }
    }

    override suspend fun detail(pathWord: String): OnlineComicDetail {
        val html = loadDetailPage(pathWord)
        val groups = parseGroups(html)
        if (groups.isEmpty()) {
            throw SourceException("漫画人已不再提供该作品的在线阅读，请切换其他图源搜索")
        }
        return OnlineComicDetail(parseComic(pathWord, html), groups)
    }

    override suspend fun chapters(comic: OnlineComic, group: OnlineGroup): List<OnlineChapter> {
        val html = loadDetailPage(comic.pathWord)
        val ulId = "detail-list-select-${group.pathWord}"
        val body = ulBody(html, ulId)
            ?: throw SourceException("章节列表解析失败，站点页面结构可能已调整")
        return parseChapters(comic.pathWord, body, pageDescending(html))
    }

    override suspend fun pages(chapter: OnlineChapter): ChapterPages {
        val html = Http.getText("$BASE/m${chapter.uuid}/", headers)
        val urls = unpackImages(html)
        if (urls.isEmpty()) {
            val message = if (html.contains("不再提供在线阅读") || html.contains("已下架")) {
                "该话在漫画人已下架，请切换其他图源阅读"
            } else {
                "未获取到图片（站点页面结构可能已调整，或该话暂不可读）"
            }
            return ChapterPages(emptyList(), locked = true, message = message)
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
        val html = Http.getText("$BASE/$slug/", headers)
        synchronized(pageLock) {
            cachedSlug = slug
            cachedHtml = html
            cachedAt = now
        }
        return html
    }

    // ---------------------------------------------------------------- HTML 解析

    private fun parseComic(slug: String, html: String): OnlineComic {
        val title = firstGroup(html, TITLE_RE)
        val cover = firstGroup(html, COVER_RE).ifBlank { firstGroup(html, COVER_BG_RE) }
        val author = cleanAuthor(firstGroup(html, AUTHOR_BLOCK_RE))
        val theme = CLASS_BLOCK_RE.find(html)?.groupValues?.get(1)?.let { block ->
            TAG_RE.findAll(block)
                .map { clean(it.groupValues[1]) }
                .filter { it.isNotEmpty() }
                .joinToString("·")
        }.orEmpty()
        val brief = firstGroup(html, DESC_RE)
        val status = firstGroup(html, STATUS_RE)
        val updated = firstGroup(html, UPDATED_RE)
        return OnlineComic(
            sourceId = id,
            pathWord = slug,
            title = title.ifBlank { "未命名" },
            author = author,
            cover = cover,
            theme = theme,
            brief = brief,
            status = status,
            updated = updated
        )
    }

    /** 章节分组：优先取详情页的切换标签（连载 / 番外），标签缺失时按顺序兜底命名 */
    private fun parseGroups(html: String): List<OnlineGroup> {
        val tabNames = LinkedHashMap<String, String>()
        TAB_RE.findAll(html).forEach { m ->
            tabNames[m.groupValues[1]] = clean(m.groupValues[2])
        }
        val ulIds = UL_ID_RE.findAll(html).map { it.groupValues[1] }.distinct().toList()
        if (ulIds.isEmpty()) return emptyList()
        return ulIds.mapIndexed { index, ulId ->
            val fallback = if (index == 0) "正文" else "分组${index + 1}"
            val name = tabNames[ulId]?.ifBlank { fallback } ?: fallback
            val count = ulBody(html, ulId)?.let { body ->
                CHAPTER_A_RE.findAll(body).count()
            } ?: 0
            OnlineGroup(name = name, pathWord = ulId.substringAfterLast('-'), count = count)
        }
    }

    private fun ulBody(html: String, ulId: String): String? {
        val head = Regex("""<ul[^>]*\bid="\Q$ulId\E"[^>]*>""").find(html) ?: return null
        val start = head.range.last + 1
        val end = html.indexOf("</ul>", start)
        return html.substring(start, if (end > 0) end else html.length)
    }

    /**
     * 章节页默认可能按「最新在前」渲染（页面上 sort-2 标记），
     * 此时整页分组都需反转成「第 1 话在前」，与图源统一约定保持一致。
     */
    private fun pageDescending(html: String): Boolean =
        SORT_RE.find(html)?.groupValues?.get(1) == "2"

    private fun parseChapters(slug: String, body: String, descending: Boolean): List<OnlineChapter> {
        val list = CHAPTER_A_RE.findAll(body).mapNotNull { m ->
            val cid = m.groupValues[1]
            val inner = m.groupValues[2]
            // 长列表（detail-list-2）布局的章节名在 info-title 里，短列表直接是锚文本
            val name = INFO_TITLE_RE.find(inner)?.groupValues?.get(1)?.let { clean(it) } ?: clean(inner)
            if (cid.isEmpty() || name.isEmpty()) null else OnlineChapter(cid, name, slug)
        }.distinctBy { it.uuid }.toList()
        return if (descending) list.reversed() else list
    }

    // ---------------------------------------------------------------- 章节图解包

    /** 解包页面内 Dean Edwards packer 脚本并抽取图片直链；解包失败时回退到页面正则 */
    private fun unpackImages(html: String): List<String> {
        val unpacked = unpackPacker(html)
        val source = unpacked ?: html
        val all = IMG_RE.findAll(source).map { it.value }.toList()
        val images = all.filter { IMG_EXT_RE.containsMatchIn(it) }
        val picked = if (images.isNotEmpty()) images else if (unpacked != null) emptyList() else all
        return picked.distinct()
    }

    private fun unpackPacker(html: String): String? {
        val start = html.indexOf("eval(function(p,a,c,k,e,d)")
        if (start < 0) return null
        val m = PACKER_RE.find(html, start) ?: return null
        val template = m.groupValues[1]
        val base = m.groupValues[2].toIntOrNull() ?: return null
        val words = m.groupValues[4].split('|')
        if (words.isEmpty()) return null
        return TOKEN_RE.replace(template) { token ->
            val index = unbase(token.value, base)
            if (index >= 0 && index < words.size) words[index] else token.value
        }
    }

    /** packer 的 token → 索引：0-9 → 0..9，a-z → 10..35，其余字符取 charCode - 29 */
    private fun unbase(token: String, base: Int): Int {
        var value = 0
        for (ch in token) {
            val digit = when {
                ch in '0'..'9' -> ch - '0'
                ch in 'a'..'z' -> ch - 'a' + 10
                else -> ch.code - 29
            }
            if (digit < 0 || digit >= base) return -1
            value = value * base + digit
        }
        return value
    }

    // ---------------------------------------------------------------- 文本工具

    private fun firstGroup(html: String, regex: Regex): String =
        regex.find(html)?.groupValues?.get(1)?.let { clean(it) }.orEmpty()

    private fun cleanAuthor(block: String): String {
        val names = TAG_RE.findAll(block)
            .map { clean(it.groupValues[1]) }
            .filter { it.isNotEmpty() }
            .toList()
        if (names.isNotEmpty()) return names.joinToString(" / ")
        return clean(block).substringAfterLast("：").substringAfterLast(":").trim()
    }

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
        return text.replace(WHITESPACE_RE, " ").trim()
    }

    // ---------------------------------------------------------------- 正则常量

    private val TITLE_RE = Regex("""class="detail-main-info-title"[^>]*>(.*?)</p>""")
    private val COVER_RE = Regex("""class="detail-main-cover"[^>]*>\s*<img[^>]*(?:data-original|src)="([^"]+)"""")
    private val COVER_BG_RE = Regex("""class="detail-main-bg"[^>]*src="([^"]+)"""")
    private val AUTHOR_BLOCK_RE = Regex("""class="detail-main-info-author"[^>]*>(.*?)</p>""")
    private val CLASS_BLOCK_RE = Regex("""class="detail-main-info-class"[^>]*>(.*?)</p>""")
    private val DESC_RE = Regex("""<p class="detail-desc">(.*?)</p>""")
    private val STATUS_RE = Regex("""class="detail-list-title-1"[^>]*>(.*?)</span>""")
    private val UPDATED_RE = Regex("""class="detail-list-title-2"[^>]*>(.*?)</a>""")
    private val SORT_RE = Regex("""detail-list-title-right sort-(\d)""")
    private val UL_ID_RE = Regex("""<ul[^>]*\bid="(detail-list-select-\d+)"""")
    private val TAB_RE = Regex(
        """titleSelect\(this,\s*'detail-list-select',\s*'(detail-list-select-\d+)'\)[^>]*>\s*([^<]{1,30})<"""
    )
    private val CHAPTER_A_RE = Regex(
        """<a\s[^>]*href="/m(\d+)/"[^>]*class="chapteritem"[^>]*>(.*?)</a>""",
        RegexOption.DOT_MATCHES_ALL
    )
    private val INFO_TITLE_RE = Regex("""class="detail-list-2-info-title"[^>]*>(.*?)</p>""")
    private val TAG_RE = Regex("""<[^>]*>""")
    private val WHITESPACE_RE = Regex("""\s+""")
    private val TOKEN_RE = Regex("""\b\w+\b""")
    private val IMG_RE = Regex("""https?://[^"'\s\\]+""")
    private val IMG_EXT_RE = Regex("""\.(?:jpg|jpeg|png|webp|gif)(?:\?|$)""", RegexOption.IGNORE_CASE)
    private val PACKER_RE = Regex(
        """eval\(function\(p,a,c,k,e,d\)\{.*?\}\('(.*)',(\d+),(\d+),'(.*)'\.split\('\|'\),0,\{\}\)\)""",
        RegexOption.DOT_MATCHES_ALL
    )
}
