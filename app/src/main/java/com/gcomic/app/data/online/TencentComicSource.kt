package com.gcomic.app.data.online

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONObject
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap

/**
 * 腾讯动漫（ac.qq.com）图源。
 *
 * 联网实测（2026-11-09，匿名，仅带 UA / Referer）：
 * - 搜索：`GET /Comic/searchList?search=关键词` → HTML 列表
 *   `ul.mod_book_list > li > a.mod_book_cover[href=/Comic/comicInfo/id/{id}][title]`
 *   ＋ `img[data-original]` 封面 ＋ `h3.mod_book_update`（如「更新至1198话」）；
 *   站点该接口一次返回整页结果，未提供可靠的分页参数，因此本图源不分页。
 * - 详情：`GET /Comic/comicInfo/id/{id}` → `h1.works-intro-title`（书名）、
 *   `works-cover img[src]`（封面）、`works-author-face[title]`（作者，可多个）、
 *   `p.works-intro-short`（简介，正文前带「[简介]」前缀）。
 * - 章节：详情页 `span.works-chapter-item > a[href=/ComicView/index/id/{id}/cid/{cid}]`，
 *   章节名取锚文本（如「第1话 ROMANCE DAWN」），站点按正序返回。
 * - 章节图片：章节页把图片地址写进 `var DATA = "..."` 的站点私有混淆串，需按站点脚本
 *   规则还原。本软件不做该还原（不逆向站点私有编码），因此 [pages] 如实报错，
 *   不返回任何伪造或推测的图片地址；搜索 / 详情 / 章节列表正常可用。
 */
class TencentComicSource(
    override val id: String = "tencent",
    override val name: String = "腾讯动漫",
    customBase: String? = null
) : ComicSource {

    /** 站点线路：导入图源时可自定义域名 */
    private val BASE: String =
        customBase?.trim()?.trimEnd('/')?.takeIf { it.isNotEmpty() } ?: "https://ac.qq.com"

    private val UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/119.0.0.0 Safari/537.36"

    private val headers = mapOf("User-Agent" to UA, "Referer" to "$BASE/")

    /** 站点封面与章节图域名（manhua.acimg.cn / 旧 ac.gtimg.com） */
    override val imageHeaders: Map<String, String> =
        mapOf("User-Agent" to UA, "Referer" to "$BASE/")

    override fun matchesImageHost(url: String): Boolean =
        url.contains("acimg.cn", true) || url.contains("gtimg.com", true) || url.contains("qq.com", true)

    /** 搜索接口一次返回整页，未提供可靠分页参数：界面只展示一页 */
    override val paginated: Boolean = false

    override val pageSize: Int = 30

    /**
     * 登录态自检：腾讯动漫的 `/Ajax/getUserInfo` 是站点自己用来渲染「我的」区域的接口，
     * 未登录时固定返回 `{"status":-99}`（2026-11-09 实测），登录后返回 status=0 与用户信息。
     * 因此这里让站点自己回答登录是否成立，而不是只看 Cookie 里有没有 uin（未登录页面也会下发 luin=0）。
     */
    override suspend fun verifyLogin(): String? {
        val raw = Http.getText("$BASE/Ajax/getUserInfo", headers)
        val json = runCatching { JSONObject(raw) }.getOrNull()
            ?: throw SourceException("腾讯动漫登录校验返回的不是 JSON：${raw.take(80)}")
        when (val status = json.optInt("status", -1)) {
            -99 -> throw SourceException("腾讯动漫仍认为未登录（站点 /Ajax/getUserInfo 返回 status=-99），登录态没有生效")
            0 -> Unit
            else -> throw SourceException("腾讯动漫登录校验返回 status=$status，无法确认登录态")
        }
        val data = json.optJSONObject("data") ?: json
        return listOf("nickname", "nick", "nickName", "name", "uin", "username")
            .map { data.optString(it, "").trim() }
            .firstOrNull { it.isNotEmpty() }
            ?: "已通过站点校验"
    }

    // ---------------------------------------------------------------- 接口实现

    override suspend fun search(keyword: String, offset: Int): List<OnlineComic> {
        if (offset > 0) return emptyList()
        val q = URLEncoder.encode(keyword, "UTF-8")
        val html = Http.getText("$BASE/Comic/searchList?search=$q", headers)
        val items = parseSearch(html)
        if (items.isEmpty()) return items
        return fillAuthors(items)
    }

    /**
     * 搜索列表页 HTML 里只有书名 / 封面 / 更新时间，没有作者，
     * 因此对首屏可见的前 [AUTHOR_FILL_LIMIT] 条补取详情页的作者（详情页 `works-author-face[title]`）。
     *
     * - 并发上限 [AUTHOR_FILL_CONCURRENCY]，Http 层本身还有全局限速，不会把站点打爆；
     * - 取不到就留空，不写任何推测值；
     * - 结果按 pathWord 缓存在内存里，同一关键词再搜索时不重复请求。
     */
    private suspend fun fillAuthors(items: List<OnlineComic>): List<OnlineComic> = coroutineScope {
        val gate = Semaphore(AUTHOR_FILL_CONCURRENCY)
        items.mapIndexed { index, comic ->
            if (index >= AUTHOR_FILL_LIMIT) return@mapIndexed async { comic }
            async {
                val cached = authorCache[comic.pathWord]
                if (cached != null) return@async comic.copy(author = cached)
                val author = gate.withPermit {
                    runCatching {
                        val page = Http.getText("$BASE/Comic/comicInfo/id/${comic.pathWord}", headers)
                        AUTHOR.findAll(page)
                            .map { clean(it.groupValues[1]) }
                            .filter { it.isNotEmpty() }
                            .distinct()
                            .joinToString(" / ")
                    }.getOrDefault("")
                }
                if (author.isNotEmpty()) authorCache[comic.pathWord] = author
                comic.copy(author = author)
            }
        }.awaitAll()
    }

    /** 搜索补作者用的内存缓存：comicId → 作者串（含多作者，用「 / 」连接） */
    private val authorCache = ConcurrentHashMap<String, String>()

    override suspend fun detail(pathWord: String): OnlineComicDetail {
        val comicId = pathWord.trim().takeIf { it.isNotEmpty() }
            ?: throw SourceException("漫画标识无效：$pathWord")
        val html = Http.getText("$BASE/Comic/comicInfo/id/$comicId", headers)
        val chapters = parseChapters(html)
        if (chapters.isEmpty()) {
            throw SourceException("该作品未取到章节列表（可能已下架，或仅限腾讯动漫客户端内阅读）")
        }
        return OnlineComicDetail(
            comic = parseComic(comicId, html),
            groups = listOf(OnlineGroup(name = "正文", pathWord = comicId, count = chapters.size))
        )
    }

    override suspend fun chapters(comic: OnlineComic, group: OnlineGroup): List<OnlineChapter> {
        val comicId = comic.pathWord.trim().takeIf { it.isNotEmpty() } ?: return emptyList()
        val html = Http.getText("$BASE/Comic/comicInfo/id/$comicId", headers)
        return parseChapters(html).map { OnlineChapter(it.id, it.name, comic.pathWord) }
    }

    override suspend fun pages(chapter: OnlineChapter): ChapterPages {
        // 章节图地址由站点前端脚本按私有规则混淆后写入页面，本软件不做逆向还原。
        throw SourceException(
            "腾讯动漫的章节图片地址由站点私有脚本混淆生成，本软件不逆向该编码，暂不支持在线阅读；" +
                "可在浏览器打开 www.ac.qq.com 阅读该话。"
        )
    }

    // ---------------------------------------------------------------- 解析

    private fun parseSearch(html: String): List<OnlineComic> {
        val out = LinkedHashMap<String, OnlineComic>()
        SEARCH_ITEM.findAll(html).forEach { m ->
            val comicId = m.groupValues[1]
            val title = clean(m.groupValues[2])
            val body = m.groupValues[3]
            if (title.isEmpty()) return@forEach
            val cover = COVER_ATTR.find(body)?.groupValues?.get(1)?.trim()
                ?: IMG_SRC.find(body)?.groupValues?.get(1)?.trim().orEmpty()
            val updated = UPDATE.find(body)?.groupValues?.get(1)?.let { clean(it) }.orEmpty()
            out[comicId] = OnlineComic(
                sourceId = id,
                pathWord = comicId,
                title = title,
                cover = absolute(cover),
                updated = updated
            )
        }
        return out.values.toList()
    }

    private fun parseComic(comicId: String, html: String): OnlineComic {
        val title = TITLE.find(html)?.groupValues?.get(1)?.let { clean(it) }.orEmpty()
        val cover = COVER_BLOCK.find(html)?.groupValues?.get(1)?.trim()
            ?: IMG_280.find(html)?.groupValues?.get(1)?.trim().orEmpty()
        val authors = AUTHOR.findAll(html)
            .map { clean(it.groupValues[1]) }
            .filter { it.isNotEmpty() }
            .distinct()
            .joinToString(" / ")
        val brief = SHORT.find(html)?.groupValues?.get(1)
            ?.let { clean(it).replace("[简介]", "").trim() }
            ?.take(300)
            .orEmpty()
        val status = STATUS.find(html)?.groupValues?.get(1)?.let { clean(it) }.orEmpty()
        return OnlineComic(
            sourceId = id,
            pathWord = comicId,
            title = title.ifBlank { "漫画 $comicId" },
            author = authors,
            cover = absolute(cover),
            brief = brief,
            status = status
        )
    }

    private data class ChapterRef(val id: String, val name: String)

    private fun parseChapters(html: String): List<ChapterRef> {
        val out = LinkedHashMap<String, ChapterRef>()
        CHAPTER.findAll(html).forEach { m ->
            val comicId = m.groupValues[1]
            val cid = m.groupValues[2]
            if (comicId.isEmpty() || cid.isEmpty()) return@forEach
            val name = clean(m.groupValues[3]).ifBlank { "第 $cid 话" }
            out.putIfAbsent(cid, ChapterRef(cid, name))
        }
        return out.values.toList()
    }

    // ---------------------------------------------------------------- 推荐页 / 分类页（HTML 列表页实测）

    /**
     * 推荐分区：站点分类页（`/Comic/all/` 与 `/Comic/all/theme/{id}`）。
     *
     * 实测（2026-11-09，匿名）：分类页条目结构为
     * `<li class="ret-search-item">` ＋ `a[href=/Comic/comicInfo/id/{id}][title]` ＋
     * `img[data-original]` ＋ `span.mod-cover-list-text`（更新进度），与搜索页模板不同，故单独解析；
     * 翻页为 `/page/{n}`，用于「换一批」。
     */
    override suspend fun recommendSections(): List<RecommendSection> = coroutineScope {
        // 各分区互不依赖：并发拉取（限 3 个并发，避免同一 IP 被站点限流），任一分区失败不影响其它分区
        val gate = Semaphore(3)
        RECOMMEND_SECTIONS.map { (sectionId, def) ->
            async {
                gate.withPermit {
                    runCatching {
                        parseClassify(Http.getText(classifyUrl(def.theme, def.status, def.vip, 1), headers))
                            .take(RECOMMEND_SIZE)
                    }.getOrNull().orEmpty().takeIf { it.isNotEmpty() }?.let { comics ->
                        RecommendSection(
                            id = sectionId,
                            title = def.title,
                            swappable = true,
                            items = comics.map { c -> RecommendItem(id = c.pathWord, title = c.title, cover = c.cover) }
                        )
                    }
                }
            }
        }.awaitAll().filterNotNull()
    }

    override suspend fun recommendSectionNext(section: RecommendSection, batch: Int): RecommendSection? {
        val def = RECOMMEND_SECTIONS[section.id] ?: return null
        val comics = parseClassify(Http.getText(classifyUrl(def.theme, def.status, def.vip, batch + 1), headers))
            .take(RECOMMEND_SIZE)
        if (comics.isEmpty()) return null
        return RecommendSection(
            id = section.id,
            title = def.title,
            swappable = true,
            items = comics.map { RecommendItem(id = it.pathWord, title = it.title, cover = it.cover) }
        )
    }

    /** 分类页筛选维度：题材（id=1）＋ 状态（id=5，finish）＋ 收费（id=6，vip），三者可组合 */
    override suspend fun filterGroups(): List<FilterGroup> = listOf(
        FilterGroup(
            id = GROUP_THEME,
            title = "题材",
            tags = listOf(FilterTag(0, "全部")) + THEMES.map { FilterTag(it.first, it.second) }
        ),
        FilterGroup(
            id = GROUP_STATUS,
            title = "状态",
            tags = listOf(FilterTag(0, "全部"), FilterTag(1, "连载中"), FilterTag(2, "已完结"))
        ),
        FilterGroup(
            id = GROUP_VIP,
            title = "收费",
            tags = listOf(FilterTag(0, "全部"), FilterTag(1, "免费"), FilterTag(2, "付费"))
        )
    )

    override fun filterValueOf(groupId: Int, query: FilterQuery): Int = when (groupId) {
        GROUP_THEME -> query.theme
        GROUP_STATUS -> query.status
        GROUP_VIP -> query.cate
        else -> super.filterValueOf(groupId, query)
    }

    override fun filterTagOf(groupId: Int, tagId: Int, query: FilterQuery): FilterQuery = when (groupId) {
        GROUP_THEME -> query.copy(theme = tagId)
        GROUP_STATUS -> query.copy(status = tagId)
        GROUP_VIP -> query.copy(cate = tagId)
        else -> super.filterTagOf(groupId, tagId, query)
    }

    /** 分类列表：`/Comic/all[/theme/{t}][/finish/{s}][/vip/{v}]/page/{p}`（实测段顺序生效） */
    override suspend fun filterList(query: FilterQuery, page: Int, size: Int): FilterPage {
        val html = Http.getText(classifyUrl(query.theme, query.status, query.cate, page), headers)
        return FilterPage(comics = parseClassify(html))
    }

    override val categoryPageSize: Int get() = CLASSIFY_PAGE_ITEMS

    override val categoryNotice: String get() =
        "腾讯动漫分类页每页 12 部作品，题材 / 状态 / 收费可组合筛选；" +
            "章节图片地址为站点私有混淆串，本软件不逆向，因此这些作品可看详情与目录、暂不能阅读正文。"

    private fun classifyUrl(theme: Int, status: Int, vip: Int, page: Int): String {
        val sb = StringBuilder("$BASE/Comic/all")
        if (theme > 0) sb.append("/theme/").append(theme)
        if (status > 0) sb.append("/finish/").append(status)
        if (vip > 0) sb.append("/vip/").append(vip)
        if (page > 1) sb.append("/page/").append(page)
        return sb.toString()
    }

    /** 分类页条目解析：`li.ret-search-item` 内取 编号 / 书名 / 封面 / 更新进度 */
    private fun parseClassify(html: String): List<OnlineComic> {
        val out = LinkedHashMap<String, OnlineComic>()
        CLASSIFY_ITEM.findAll(html).forEach { m ->
            val block = m.groupValues[1]
            val pair = CLASSIFY_ID_TITLE.find(block)?.let { it.groupValues[1] to it.groupValues[2] }
                ?: CLASSIFY_TITLE_ID.find(block)?.let { it.groupValues[2] to it.groupValues[1] }
                ?: return@forEach
            val comicId = pair.first.trim()
            val title = clean(pair.second)
            if (comicId.isEmpty() || title.isEmpty()) return@forEach
            out[comicId] = OnlineComic(
                sourceId = id,
                pathWord = comicId,
                title = title,
                cover = absolute(COVER_ATTR.find(block)?.groupValues?.get(1).orEmpty()),
                updated = clean(CLASSIFY_UPDATE.find(block)?.groupValues?.get(1).orEmpty())
            )
        }
        return out.values.toList()
    }

    // ---------------------------------------------------------------- 评论（2026-11-09 实测）

    /**
     * 评论列表（站点「讨论」区，公开数据，未登录可读）。
     *
     * 接口：`GET {BASE}/Community/topicList?targetId={漫画id}&page={页码}&type=0&hd=0`，返回 HTML。
     * 每条讨论为 `div.comment-list-content-wr[data-c][data-nick]`，内含
     * `img.userhead-b`（头像）、`a.comment-content-detail`（正文）、
     * `span.comment-zan-num`（赞数）、`span.comment-time`（时间，末个为发帖时间）。
     * 站点固定每页 10 条，页面不给可靠总数（页首的「共 N 条讨论」是全站数值），
     * 因此总数按「已读条数 + 是否还有下一页」推算，避免凭空造数导致无限翻页。
     */
    suspend fun commentList(pathWord: String, page: Int, size: Int, sortBy: Int): CommentPage {
        val comicId = pathWord.trim().takeIf { it.isNotEmpty() }
            ?: throw SourceException("漫画标识无效：$pathWord")
        val p = page.coerceAtLeast(1)
        val url = "$BASE/Community/topicList?targetId=$comicId&page=$p&type=0&hd=0"
        val html = Http.getText(
            url,
            headers + mapOf("Referer" to "$BASE/Comic/comicInfo/id/$comicId")
        )
        return parseComments(html, p)
    }

    /** 解析讨论列表 HTML（纯函数，便于单测） */
    internal fun parseComments(html: String, page: Int): CommentPage {
        val out = ArrayList<OnlineComment>()
        COMMENT_ITEM.findAll(html).forEach { m ->
            val attrs = m.groupValues[1]
            val block = m.groupValues[2]
            val content = COMMENT_TEXT.find(block)?.groupValues?.get(1)?.let { clean(it) }.orEmpty()
            if (content.isEmpty()) return@forEach
            val cid = CID_ATTR.find(attrs)?.groupValues?.get(1)?.trim().orEmpty()
            val nick = NICK_ATTR.find(attrs)?.groupValues?.get(1)?.trim().orEmpty()
            val avatar = AVATAR.find(block)?.groupValues?.get(1)?.let { normalizeAvatar(it) }.orEmpty()
            val like = LIKE_NUM.find(block)?.groupValues?.get(1)?.trim()?.toIntOrNull() ?: 0
            val time = TIME_TEXT.findAll(block).lastOrNull()?.groupValues?.get(1)?.trim()
                ?.let { parseTime(it) } ?: 0L
            out.add(
                OnlineComment(
                    id = cid.toLongOrNull() ?: 0L,
                    nickname = nick.ifBlank { "匿名用户" },
                    avatar = avatar,
                    content = content,
                    likeCount = like,
                    timeSeconds = time
                )
            )
        }
        val full = out.size >= COMMENT_PAGE_SIZE
        val total = (page - 1) * COMMENT_PAGE_SIZE + out.size + if (full) 1 else 0
        return CommentPage(out, total)
    }

    /**
     * 发表评论（必须已登录腾讯动漫）。
     *
     * 站点讨论区表单提交到 `POST {BASE}/Community/addComment`；未登录时站点返回
     * `{"status":1,"msg":"系统错误"}`，本方法如实抛出站点给的提示，不伪造成功。
     */
    suspend fun postComment(pathWord: String, content: String, title: String) {
        val comicId = pathWord.trim().takeIf { it.isNotEmpty() }
            ?: throw SourceException("漫画标识无效：$pathWord")
        val form = mapOf(
            "comic_id" to comicId,
            "topic_id" to "0",
            "title" to title,
            "content" to content,
            "to_uin" to "0",
            "to_nick" to "",
            "is_reply" to "0",
            "floor" to "0",
            "action" to "addComment"
        )
        val raw = Http.postForm(
            "$BASE/Community/addComment",
            form,
            headers + mapOf(
                "Referer" to "$BASE/Community/topicList?targetId=$comicId",
                "X-Requested-With" to "XMLHttpRequest"
            )
        )
        val json = runCatching { JSONObject(raw) }.getOrNull()
            ?: throw SourceException("发表评论失败：站点未返回可解析的结果")
        if (json.optInt("status", -1) == 0) return
        val msg = json.optString("msg", "").trim()
        throw SourceException(
            when {
                msg.isNotBlank() -> "发表评论失败：$msg（腾讯动漫发表评论需要账号登录态，本图源已不提供登录入口）"
                else -> "发表评论失败（status=${json.optInt("status", -1)}）：腾讯动漫发表评论需要账号登录态，本图源已不提供登录入口"
            }
        )
    }

    /** 头像地址：站点给出的 `https:///thirdqq…`（三斜杠）统一修正为正常 https 地址 */
    private fun normalizeAvatar(raw: String): String {
        val u = raw.trim()
        return when {
            u.isEmpty() -> ""
            u.startsWith("https:///") -> "https://" + u.removePrefix("https:///")
            u.startsWith("http:///") -> "https://" + u.removePrefix("http:///")
            u.startsWith("//") -> "https:$u"
            u.startsWith("http://") -> "https://" + u.removePrefix("http://")
            else -> u
        }
    }

    /** 站点时间文案（`2026-11-09 09:28`）转秒级时间戳；解析失败返回 0 */
    private fun parseTime(text: String): Long = runCatching {
        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).apply {
            timeZone = TimeZone.getTimeZone("Asia/Shanghai")
        }.parse(text)?.let { Date(it.time).time / 1000 } ?: 0L
    }.getOrDefault(0L)

    /** 相对地址补全为绝对地址 */
    private fun absolute(url: String): String {
        val u = url.trim()
        return when {
            u.isEmpty() -> ""
            u.startsWith("http://") || u.startsWith("https://") -> u
            u.startsWith("//") -> "https:$u"
            else -> "$BASE/${u.trimStart('/')}"
        }
    }

    /** 去标签、解实体、压空白 */
    private fun clean(raw: String): String = raw
        .replace(Regex("<[^>]+>"), " ")
        .replace("&nbsp;", " ")
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace(Regex("\\s+"), " ")
        .trim()

    private companion object {
        /** 搜索时补取作者的条数上限（首屏可见范围，避免一次搜索打太多详情页请求） */
        const val AUTHOR_FILL_LIMIT = 12

        /** 搜索补作者时的并发上限 */
        const val AUTHOR_FILL_CONCURRENCY = 3

        /** 搜索结果条目：<a href="/Comic/comicInfo/id/{id}" title="{书名}" class="mod_book_cover ..."> ... </li> */
        val SEARCH_ITEM = Regex(
            """<a\s+href="/Comic/comicInfo/id/(\d+)"\s+title="([^"]*)"[^>]*class="mod_book_cover[^"]*"(.*?)</li>""",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
        )

        val COVER_ATTR = Regex("""data-original=["']([^"']+)["']""", RegexOption.IGNORE_CASE)

        val IMG_SRC = Regex("""<img[^>]+src=["']([^"']+)["']""", RegexOption.IGNORE_CASE)

        val UPDATE = Regex("""<h3[^>]*class="mod_book_update[^"]*"[^>]*>([^<]*)</h3>""", RegexOption.IGNORE_CASE)

        val TITLE = Regex("""<h1[^>]*class="works-intro-title[^"]*"[^>]*>(.*?)</h1>""", RegexOption.DOT_MATCHES_ALL)

        val COVER_BLOCK = Regex(
            """class="works-cover[^"]*"[^>]*>\s*<img[^>]+src=["']([^"']+)["']""",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
        )

        val IMG_280 = Regex("""<img[^>]+src=["']([^"']+)["'][^>]*height="280""", RegexOption.IGNORE_CASE)

        val AUTHOR = Regex("""class="works-author-face[^"]*"[^>]*title="([^"]+)"""", RegexOption.IGNORE_CASE)

        val SHORT = Regex(
            """<p[^>]*class="works-intro-short[^"]*"[^>]*>(.*?)</p>""",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
        )

        val STATUS = Regex(
            """class="[^"]*works-intro-status[^"]*"[^>]*>\s*([^<]+?)\s*<""",
            RegexOption.IGNORE_CASE
        )

        /** 章节：<a ... href="/ComicView/index/id/{comicId}/cid/{cid}" ...>{章节名}</a> */
        val CHAPTER = Regex(
            """<a[^>]+href="/ComicView/index/id/(\d+)/cid/(\d+)"[^>]*>(.*?)</a>""",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
        )

        // ------------------------------------------------------------ 推荐 / 分类（2026-11-09 实测）

        /** 分类页条目：`<li class="ret-search-item ..."> … </li>` */
        val CLASSIFY_ITEM = Regex(
            """<li[^>]*class="ret-search-item[^"]*"[^>]*>(.*?)</li>""",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
        )

        /** 条目内「先 href 后 title」写法 */
        val CLASSIFY_ID_TITLE = Regex(
            """href="/Comic/comicInfo/id/(\d+)"[^>]*?title="([^"]*)"""",
            RegexOption.IGNORE_CASE
        )

        /** 条目内「先 title 后 href」写法 */
        val CLASSIFY_TITLE_ID = Regex(
            """title="([^"]*)"[^>]*?href="/Comic/comicInfo/id/(\d+)"""",
            RegexOption.IGNORE_CASE
        )

        /** 分类页更新进度：`<span class="mod-cover-list-text">更新至838话</span>` */
        val CLASSIFY_UPDATE = Regex(
            """class="mod-cover-list-text"[^>]*>([^<]*)<""",
            RegexOption.IGNORE_CASE
        )

        // ------------------------------------------------------------ 评论（2026-11-09 实测）

        /** 讨论条目：`<div class="comment-list-content-wr …" data-c="…" data-nick="…" …> … </div>` */
        val COMMENT_ITEM = Regex(
            """<div[^>]*class="comment-list-content-wr[^"]*"([^>]*)>(.*?)(?=<div[^>]*class="comment-list-content-wr|$)""",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
        )

        /** 条目属性里的评论编号 */
        val CID_ATTR = Regex("""data-c="(\d+)"""")

        /** 条目属性里的昵称 */
        val NICK_ATTR = Regex("""data-nick="([^"]*)"""")

        /** 评论正文：`<a class="comment-content-detail" …>正文</a>`（可能含[:044:]表情码，按原文保留） */
        val COMMENT_TEXT = Regex(
            """class="comment-content-detail"[^>]*>(.*?)</a>""",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
        )

        /** 头像：`<img src="…" … class="userhead-b"` */
        val AVATAR = Regex("""src="([^"]+)"[^>]*class="userhead-b"""", RegexOption.IGNORE_CASE)

        /** 赞数：`赞(<span class="comment-zan-num"> 0 </span>)` */
        val LIKE_NUM = Regex("""class="comment-zan-num"[^>]*>\s*(\d*)\s*<""", RegexOption.IGNORE_CASE)

        /** 时间：条目内多个 `span.comment-time`（首个为「来自iPhone版」），末个才是发帖时间 */
        val TIME_TEXT = Regex("""class="comment-time"[^>]*>([^<]*)<""", RegexOption.IGNORE_CASE)

        /** 讨论区分页固定每页 10 条（站点分页参数 page 生效，无每页条数参数） */
        const val COMMENT_PAGE_SIZE = 10

        const val GROUP_THEME = 1
        const val GROUP_STATUS = 5
        const val GROUP_VIP = 6

        /** 分类页实测每页 12 部作品 */
        const val CLASSIFY_PAGE_ITEMS = 12
        const val RECOMMEND_SIZE = 18

        /** 站点题材编号（`/Comic/all/theme/{id}`），实测抓取 /Comic/all/ 筛选区 */
        val THEMES: List<Pair<Int, String>> = listOf(
            105 to "恋爱", 101 to "玄幻", 103 to "异能", 110 to "恐怖", 106 to "剧情", 108 to "科幻",
            112 to "悬疑", 102 to "奇幻", 104 to "冒险", 111 to "犯罪", 109 to "动作", 113 to "日常",
            114 to "竞技", 115 to "武侠", 116 to "历史", 117 to "战争"
        )

        /** 推荐页分区定义：题材 / 状态（1 连载 2 完结）/ 收费（1 免费 2 付费），三者互斥使用 */
        data class RecDef(
            val title: String,
            val theme: Int = 0,
            val status: Int = 0,
            val vip: Int = 0
        )

        /** 推荐页分区（每个分区一类真实榜单：题材榜 + 完结榜 + 免费榜，均可用「换一批」翻页） */
        val RECOMMEND_SECTIONS: Map<Int, RecDef> = linkedMapOf(
            1 to RecDef("玄幻热门", theme = 101),
            2 to RecDef("恋爱精选", theme = 105),
            3 to RecDef("动作冒险", theme = 109),
            4 to RecDef("悬疑推理", theme = 112),
            5 to RecDef("完结佳作", status = 2),
            6 to RecDef("免费畅读", vip = 1)
        )
    }
}
