package com.gcomic.app.data.online

import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

/**
 * 哔哩哔哩漫画（manga.bilibili.com）图源。
 *
 * 联网实测（2026-11-09，匿名 + 站点下发的 buvid3/buvid4 风控 Cookie）：
 * - 风控 Cookie：`GET api.bilibili.com/x/frontend/finger/spi` 可匿名取到 `b_3` / `b_4`，
 *   拼成 `buvid3=…; buvid4=…` 后，漫画站 twirp 接口不再返回 code=99（风控拒绝）。
 * - 搜索：`POST {manga}/twirp/comic.v1.Comic/Search?device=phone&mobi_app=android_comic`，
 *   JSON body `{"key_word","page_num","page_size"}`，返回 `data.list[]`
 *   （`id`、`title`、`org_title`、`author_name[]`、`styles[]`、`vertical_cover`、`horizontal_cover`）。
 * - 详情：`POST …/ComicDetail`，body `{"comic_id"}`，返回 `title`、`author_name`、`styles`、
 *   `evaluate`（简介）、`is_finish`、`ep_list`。**匿名时 `ep_list` 恒为空**（章节需登录）。
 * - 章节图：`POST …/GetImageIndex`，body `{"ep_id"}`，返回 `host` 与 `images[].path`，
 *   图片地址为 `{host}/bfs/manga/{path}`，需要 `Referer: https://manga.bilibili.com/`。**需登录**。
 * - 推荐：`POST …/HomeRecommend`，body `{"page_num","page_size"}`，返回 `data.list[]`
 *   （`comic_id`、`title`、`sub_title`、`vertical_cover`/`img`、`styles[]`），支持翻页换批。
 * - 评论：`GET api.bilibili.com/x/v2/reply/main?type=22&oid={comic_id}&mode=3&next=0&ps=20`
 *   （type=22 为漫画评论区），匿名可读热门评论（`cursor.all_count` 为真实总数），
 *   登录后可按 `cursor.next` 继续翻页。
 *
 * - 推荐之外的题材榜 / 分类页走 m 站 SSR 页面：`GET /m/classify?styles=&areas=&status=&prices=&orders=`，
 *   维度表在页面 `vike_pageContext` 的 `tabListData` 里（题材 / 地区 / 状态 / 收费 / 排序），
 *   列表在 `data.firstDataList`；**匿名只下发首屏 15 部，页码参数一律不生效**。
 *
 * 登录：本图源**不提供登录入口**（登录选项已取消），只做匿名可用的浏览（搜索 / 详情 /
 * 推荐 / 分类 / 评论），章节列表与章节图片需要账号登录才下发，如实提示用户到官方客户端阅读。
 */
class BilibiliComicSource(
    override val id: String = "bilibili",
    override val name: String = "哔哩哔哩漫画",
    customBase: String? = null
) : ComicSource {

    private val BASE: String =
        customBase?.trim()?.trimEnd('/')?.takeIf { it.isNotEmpty() } ?: "https://manga.bilibili.com"

    private val API = "https://api.bilibili.com"

    /** 漫画站主机名（拼显式 Cookie 头时用） */
    private val MANGA_HOST = "manga.bilibili.com"

    /** 主站 API 主机名（评论等接口用） */
    private val API_HOST = "api.bilibili.com"

    private val UA = Http.MOBILE_UA

    private val headers = mapOf(
        "User-Agent" to UA,
        "Referer" to "$BASE/",
        "Origin" to BASE
    )

    private val twirpHeaders = headers + mapOf(
        "Content-Type" to "application/json; charset=UTF-8",
        "Accept" to "application/json"
    )

    /** 图片同样是 hdslb 图床，必须带漫画站 Referer，否则 403 */
    override val imageHeaders: Map<String, String> =
        mapOf("User-Agent" to UA, "Referer" to "$BASE/")

    override fun matchesImageHost(url: String): Boolean =
        url.contains("hdslb.com", true) || url.contains("bilibili.com", true)

    override val paginated: Boolean = true

    override val pageSize: Int = PAGE_SIZE

    // ---------------------------------------------------------------- 风控 Cookie（buvid）

    /** 进程内缓存的风控 Cookie 串（`buvid3=…; buvid4=…`） */
    @Volatile
    private var buvid: String? = null

    /** 上一次取风控 Cookie 失败的原因（用于把「为什么被风控」如实告诉用户） */
    @Volatile
    private var riskCookieError: String? = null

    /**
     * 取站点下发的风控 Cookie 并交给 [SourceCookieJar]，之后所有请求自动携带。
     * 失败不抛异常：由后续接口返回 code=99 时给出可读提示。
     */
    private suspend fun ensureBuvid() {
        if (buvid != null) return
        runCatching {
            val raw = Http.getText(
                "$API/x/frontend/finger/spi",
                mapOf("User-Agent" to UA, "Referer" to "$BASE/")
            )
            val data = JSONObject(raw).optJSONObject("data") ?: return@runCatching
            val b3 = data.optString("b_3", "").trim()
            val b4 = data.optString("b_4", "").trim()
            if (b3.isBlank()) return@runCatching
            val cookie = buildString {
                append("buvid3=").append(b3)
                if (b4.isNotBlank()) append("; buvid4=").append(b4)
            }
            buvid = cookie
            riskCookieError = null
            SourceCookieJar.putExtra("bilibili.com", cookie)
        }.onFailure {
            riskCookieError = it.message ?: it.javaClass.simpleName
        }
    }

    /**
     * 把风控 Cookie（buvid3/4）与登录 Cookie 合并成**显式** Cookie 头。
     *
     * OkHttp 只在请求本身没有 Cookie 头时才从 CookieJar 注入；一旦 [SourceCookieJar] 里
     * 的字符串没能被 `Cookie.parseAll` 解析出来，风控 Cookie 就会静默丢失，搜索直接吃
     * code=99。2026-11-09 实测：同 IP 下带 buvid3 的请求 code=0、不带即 code=99，
     * 因此这里显式拼头，不把成败押在 jar 解析上。
     */
    private fun withRiskCookie(host: String, base: Map<String, String>): Map<String, String> {
        val parts = ArrayList<String>(2)
        buvid?.takeIf { it.isNotBlank() }?.let { parts.add(it) }
        SourceLogin.cookieHeaderFor(host)?.takeIf { it.isNotBlank() }?.let { parts.add(it) }
        if (parts.isEmpty()) return base
        return base + ("Cookie" to parts.joinToString("; "))
    }

    // ---------------------------------------------------------------- 接口实现

    /**
     * 接口被风控（code=99）时的官方网页兜底：用内置浏览器打开漫画站搜索页。
     * WebView 带完整浏览器指纹，正常情况不会再被风控拒绝。
     */
    override fun webSearchUrl(keyword: String): String? {
        val kw = keyword.trim()
        if (kw.isEmpty()) return null
        return "https://manga.bilibili.com/search?keyword=" + URLEncoder.encode(kw, "UTF-8")
    }

    override suspend fun search(keyword: String, offset: Int): List<OnlineComic> {
        val kw = keyword.trim()
        if (kw.isEmpty()) return emptyList()
        ensureBuvid()
        val page = if (offset <= 0) 1 else offset / PAGE_SIZE + 1
        val body = JSONObject()
            .put("key_word", kw)
            .put("page_num", page)
            .put("page_size", PAGE_SIZE)
            .toString()
        val data = twirp("Search", body)
        val list = data.optJSONArray("list") ?: return emptyList()
        val out = ArrayList<OnlineComic>(list.length())
        for (i in 0 until list.length()) {
            val o = list.optJSONObject(i) ?: continue
            val cid = o.optString("id", "").trim().ifBlank { o.optString("comic_id", "").trim() }
            if (cid.isBlank()) continue
            out.add(
                OnlineComic(
                    sourceId = id,
                    pathWord = cid,
                    title = pickTitle(o),
                    author = joinArray(o.optJSONArray("author_name")),
                    cover = coverOf(o),
                    theme = joinArray(o.optJSONArray("styles")),
                    brief = o.optString("evaluate", "").trim(),
                    status = if (o.optInt("is_finish", 0) == 1) "已完结" else "连载中"
                )
            )
        }
        return out
    }

    override suspend fun detail(pathWord: String): OnlineComicDetail {
        val comicId = comicIdOf(pathWord)
        ensureBuvid()
        val data = twirp("ComicDetail", JSONObject().put("comic_id", comicId).toString())
        val comic = OnlineComic(
            sourceId = id,
            pathWord = comicId.toString(),
            title = pickTitle(data).ifBlank { "哔哩哔哩漫画 $comicId" },
            author = joinArray(data.optJSONArray("author_name")),
            cover = coverOf(data),
            theme = joinArray(data.optJSONArray("styles")),
            brief = data.optString("evaluate", "").trim(),
            status = if (data.optInt("is_finish", 0) == 1) "已完结" else "连载中"
        )
        val eps = data.optJSONArray("ep_list") ?: JSONArray()
        return OnlineComicDetail(
            comic = comic,
            groups = listOf(OnlineGroup(name = "章节", pathWord = comicId.toString(), count = eps.length()))
        )
    }

    override suspend fun chapters(comic: OnlineComic, group: OnlineGroup): List<OnlineChapter> {
        val comicId = comicIdOf(comic.pathWord)
        ensureBuvid()
        val data = twirp("ComicDetail", JSONObject().put("comic_id", comicId).toString())
        val eps = data.optJSONArray("ep_list") ?: JSONArray()
        if (eps.length() == 0) {
            throw SourceException(
                "《${comic.title}》的章节列表需要哔哩哔哩账号登录后才会下发，本图源已不提供登录入口：" +
                    "可先用推荐 / 分类浏览作品信息，阅读正文请到官方客户端"
            )
        }
        val out = ArrayList<OnlineChapter>(eps.length())
        for (i in 0 until eps.length()) {
            val o = eps.optJSONObject(i) ?: continue
            val epId = o.optString("id", "").trim()
            if (epId.isBlank()) continue
            val ordinal = o.optInt("ordinal", 0)
            val title = o.optString("title", "").trim()
            val longTitle = o.optString("long_title", "").trim()
            val name = buildString {
                if (ordinal > 0) append(ordinal).append(' ')
                append(title.ifBlank { "第${i + 1}话" })
                if (longTitle.isNotBlank() && longTitle != title) append(' ').append(longTitle)
            }.trim()
            out.add(OnlineChapter(uuid = epId, name = name, comicPathWord = comicId.toString()))
        }
        return out
    }

    override suspend fun pages(chapter: OnlineChapter): ChapterPages {
        val epId = chapter.uuid.trim().toLongOrNull()
            ?: throw SourceException("章节标识无效：${chapter.uuid}")
        ensureBuvid()
        val url = "$BASE/twirp/comic.v1.Comic/GetImageIndex?device=phone&mobi_app=android_comic&platform=android"
        val raw = Http.postJson(url, JSONObject().put("ep_id", epId).toString(), withRiskCookie(MANGA_HOST, twirpHeaders))
        val json = JSONObject(raw)
        val code = json.optInt("code", -1)
        if (code != 0) {
            // 风控 / 未登录 / 需要付费：如实说明，不返回任何伪造图片
            return ChapterPages(urls = emptyList(), locked = true, message = biliMessage(code, json.optString("msg", "")))
        }
        val data = json.optJSONObject("data") ?: return ChapterPages(emptyList(), true, "接口未返回图片数据")
        val host = data.optString("host", "https://manga.hdslb.com").trimEnd('/')
        val images = data.optJSONArray("images") ?: JSONArray()
        val urls = ArrayList<String>(images.length())
        for (i in 0 until images.length()) {
            val o = images.optJSONObject(i) ?: continue
            val path = o.optString("path", "").trim()
            if (path.isBlank()) continue
            urls.add(
                when {
                    path.startsWith("http") -> path
                    path.startsWith("/") -> "$host$path"
                    else -> "$host/bfs/manga/$path"
                }
            )
        }
        if (urls.isEmpty()) return ChapterPages(emptyList(), true, "该章节没有取到图片（可能为付费章节或仅 App 内可读）")
        return ChapterPages(urls)
    }

    override suspend fun recommendSections(): List<RecommendSection> = coroutineScope {
        // 编辑推荐（twirp）+ 各题材榜（m 站分类页 SSR）互不依赖：并发拉取，限 2 个并发避免站点限流
        val gate = Semaphore(2)
        val tasks = ArrayList<Deferred<RecommendSection?>>(STYLE_SECTIONS.size + 1)
        tasks.add(
            async {
                gate.withPermit {
                    // 编辑推荐走 twirp 接口，风控时整段失败不影响后面的题材榜
                    ensureBuvid()
                    runCatching { fetchRecommend(1) }.getOrNull()
                }
            }
        )
        STYLE_SECTIONS.forEach { def ->
            tasks.add(async { gate.withPermit { runCatching { fetchStyleSection(def) }.getOrNull() } })
        }
        tasks.awaitAll().filterNotNull()
    }

    override suspend fun recommendSectionNext(section: RecommendSection, batch: Int): RecommendSection? {
        // 只有「编辑推荐」支持换一批（题材榜是站点首屏固定榜，没有下一页）
        if (section.id != SECTION_EDITOR) return null
        ensureBuvid()
        return fetchRecommend(batch + 1)
    }

    /** 题材榜：把 m 站分类页按题材筛选后的首屏结果做成一个分区（站点真实数据） */
    private suspend fun fetchStyleSection(def: StyleSection): RecommendSection? {
        val data = classifyPage(listOf("styles" to def.styleId.toString())) ?: return null
        val list = data.optJSONArray("firstDataList") ?: return null
        val items = ArrayList<RecommendItem>(list.length())
        for (i in 0 until list.length()) {
            val o = list.optJSONObject(i) ?: continue
            val cid = o.optString("season_id", "").trim()
            val title = pickTitle(o)
            if (cid.isBlank() || title.isBlank()) continue
            items.add(
                RecommendItem(
                    id = cid,
                    title = title,
                    subtitle = o.optString("bottom_info", "").trim(),
                    cover = coverOf(o)
                )
            )
        }
        if (items.isEmpty()) return null
        return RecommendSection(
            id = def.id,
            title = def.title,
            swappable = false,
            items = items
        )
    }

    // ---------------------------------------------------------------- 分类页（m 站分类页 SSR）

    /**
     * 分类页筛选维度：题材 / 地区 / 状态 / 收费 / 排序，五项可组合。
     *
     * 维度与选项全部取自 m 站分类页 SSR 里的 `tabListData`（站点自己下发的维度表），
     * 不在本地写死题材名单；站点改版后跟随站点变化。
     */
    override suspend fun filterGroups(): List<FilterGroup> {
        val labels = ensureLabels() ?: return emptyList()
        fun group(id: Int, title: String, list: List<ClassifyLabel>): FilterGroup = FilterGroup(
            id = id,
            title = title,
            tags = listOf(FilterTag(0, "全部")) + list.mapIndexed { i, l -> FilterTag(i + 1, l.name) }
        )
        return listOf(
            group(GROUP_STYLE, "题材", labels.styles),
            group(GROUP_AREA, "地区", labels.areas),
            FilterGroup(
                id = GROUP_STATUS,
                title = "状态",
                tags = listOf(FilterTag(0, "全部"), FilterTag(1, "连载"), FilterTag(2, "完结"))
            ),
            group(GROUP_PRICE, "收费", labels.prices),
            // 排序没有「全部」：0 号即站点默认的「人气推荐」
            FilterGroup(
                id = GROUP_ORDER,
                title = "排序",
                tags = labels.orders.mapIndexed { i, l -> FilterTag(i, l.name) }
            )
        )
    }

    override fun filterValueOf(groupId: Int, query: FilterQuery): Int = when (groupId) {
        GROUP_STYLE -> query.theme
        GROUP_AREA -> query.zone
        GROUP_STATUS -> query.status
        GROUP_PRICE -> query.cate
        GROUP_ORDER -> query.extra
        else -> super.filterValueOf(groupId, query)
    }

    override fun filterTagOf(groupId: Int, tagId: Int, query: FilterQuery): FilterQuery = when (groupId) {
        GROUP_STYLE -> query.copy(theme = tagId)
        GROUP_AREA -> query.copy(zone = tagId)
        GROUP_STATUS -> query.copy(status = tagId)
        GROUP_PRICE -> query.copy(cate = tagId)
        GROUP_ORDER -> query.copy(extra = tagId)
        else -> super.filterTagOf(groupId, tagId, query)
    }

    /**
     * 分类列表：`GET {BASE}/m/classify?styles=&areas=&status=&prices=&orders=`（SSR 页面）。
     *
     * 实测：站点只下发首屏 15 部，`page` / `p` / `pn` / `offset` 等参数一律不生效，
     * 因此第 2 页起如实返回空结果（不伪造翻页），界面据此显示「已全部加载」。
     */
    override suspend fun filterList(query: FilterQuery, page: Int, size: Int): FilterPage {
        if (page > 1) return FilterPage()
        val labels = ensureLabels() ?: return FilterPage()
        val params = ArrayList<Pair<String, String>>(5)
        labels.styles.getOrNull(query.theme - 1)?.let { params.add("styles" to it.siteId.toString()) }
        labels.areas.getOrNull(query.zone - 1)?.let { params.add("areas" to it.siteId.toString()) }
        if (query.status > 0) params.add("status" to (query.status - 1).toString())
        labels.prices.getOrNull(query.cate - 1)?.let { params.add("prices" to it.siteId.toString()) }
        labels.orders.getOrNull(query.extra)?.let { params.add("orders" to it.siteId.toString()) }
        val data = classifyPage(params) ?: return FilterPage()
        val list = data.optJSONArray("firstDataList") ?: return FilterPage()
        val out = ArrayList<OnlineComic>(list.length())
        for (i in 0 until list.length()) {
            val o = list.optJSONObject(i) ?: continue
            val cid = o.optString("season_id", "").trim()
            if (cid.isBlank()) continue
            out.add(classifyComic(o, cid))
        }
        return FilterPage(out, 0)
    }

    /** 站点分类页只给首屏 15 部：每页条数按 50 报，界面直接判为「已全部加载」，不给无意义的翻页按钮 */
    override val categoryPageSize: Int get() = 50

    override val categoryNotice: String get() =
        "哔哩哔哩漫画分类页匿名只下发首屏 15 部作品（站点不提供页码参数，翻页需要登录态），" +
            "可用题材 / 地区 / 状态 / 收费 / 排序组合换榜查看；本图源已不提供登录入口，" +
            "章节与正文需到官方客户端阅读。"

    /** 把分类页/落地页的一条作品转成列表用的在线漫画（字段只取站点真实返回） */
    private fun classifyComic(o: JSONObject, comicId: String): OnlineComic = OnlineComic(
        sourceId = id,
        pathWord = comicId,
        title = pickTitle(o),
        author = joinArray(o.optJSONArray("author")),
        cover = coverOf(o),
        theme = joinArray(o.optJSONArray("styles")),
        brief = o.optString("evaluate", "").trim(),
        status = if (o.optInt("is_finish", 0) == 1) "已完结" else "连载中"
    )

    /**
     * 抓 m 站分类页并按 [params] 筛选，返回 SSR 里的 `data` 对象。
     * 页面结构：`<script id="vike_pageContext" type="application/json">{...}</script>`，
     * 里面是 `data.firstDataList`（作品列表）与 `data.tabListData`（维度表）。
     */
    private suspend fun classifyPage(params: List<Pair<String, String>>): JSONObject? {
        val query = if (params.isEmpty()) "" else "?" + params.joinToString("&") { "${it.first}=${it.second}" }
        val html = Http.getText("$BASE/m/classify$query", withRiskCookie(MANGA_HOST, headers))
        val raw = PAGE_CONTEXT.find(html)?.groupValues?.get(1) ?: return null
        return runCatching { JSONObject(raw).optJSONObject("data") }.getOrNull()
    }

    /** 维度表（题材 / 地区 / 收费 / 排序），取一次后缓存；站点改版导致取不到时返回 null，界面退回无筛选 */
    private suspend fun ensureLabels(): ClassifyLabels? {
        classifyLabels?.let { return it }
        val data = classifyPage(emptyList()) ?: return null
        val tabs = data.optJSONObject("tabListData") ?: return null
        fun read(key: String): List<ClassifyLabel> {
            val arr = tabs.optJSONArray(key) ?: return emptyList()
            val list = ArrayList<ClassifyLabel>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val siteId = o.optInt("id", -1)
                val name = o.optString("name", "").trim()
                // -1 是站点自己的「全部」，本软件用 tagId=0 表达，这里剔掉避免重复
                if (siteId < 0 || name.isBlank()) continue
                list.add(ClassifyLabel(siteId, name))
            }
            return list
        }
        val labels = ClassifyLabels(
            styles = read("styles"),
            areas = read("areas"),
            prices = read("prices"),
            orders = read("orders")
        )
        if (labels.styles.isEmpty() || labels.orders.isEmpty()) return null
        classifyLabels = labels
        return labels
    }

    private suspend fun fetchRecommend(page: Int): RecommendSection? {
        val body = JSONObject()
            .put("page_num", page)
            .put("page_size", RECOMMEND_SIZE)
            .toString()
        val data = twirp("HomeRecommend", body)
        val list = data.optJSONArray("list") ?: return null
        val items = ArrayList<RecommendItem>(list.length())
        for (i in 0 until list.length()) {
            val o = list.optJSONObject(i) ?: continue
            val cid = o.optString("comic_id", "").trim().ifBlank { o.optString("jump_value", "").trim() }
            if (cid.isBlank()) continue
            val title = pickTitle(o)
            if (title.isBlank()) continue
            items.add(
                RecommendItem(
                    id = cid,
                    title = title,
                    subtitle = o.optString("sub_title", "").trim(),
                    cover = coverOf(o)
                )
            )
        }
        if (items.isEmpty()) return null
        return RecommendSection(
            id = page,
            title = if (page <= 1) "哔哩哔哩漫画·编辑推荐" else "哔哩哔哩漫画·编辑推荐（第${page}批）",
            swappable = true,
            items = items
        )
    }

    // ---------------------------------------------------------------- 评论

    /**
     * 评论列表：`GET {api}/x/v2/reply/main`（type=22 漫画分区）。
     * [sortBy] 1=最新（mode=2）、2=最热（mode=3）。
     *
     * 站点该接口用 `cursor.next` 翻页而不是页码，因此按页码请求时从第 1 页顺序翻到目标页，
     * 结果是站点真实数据，不做本地拼接。
     */
    suspend fun commentList(pathWord: String, page: Int, size: Int, sortBy: Int): CommentPage {
        val comicId = comicIdOf(pathWord)
        ensureBuvid()
        val mode = if (sortBy == 1) 2 else 3
        var next = 0
        var lastPage: JSONObject? = null
        val target = page.coerceAtLeast(1)
        for (p in 1..target) {
            val url = "$API/x/v2/reply/main?type=22&oid=$comicId&mode=$mode&next=$next&ps=${size.coerceIn(1, 20)}"
            val json = JSONObject(Http.getText(url, withRiskCookie(API_HOST, headers)))
            val code = json.optInt("code", -1)
            if (code != 0) throw SourceException(biliMessage(code, json.optString("message", "")))
            val data = json.optJSONObject("data") ?: return CommentPage()
            lastPage = data
            val cursor = data.optJSONObject("cursor") ?: JSONObject()
            if (p == target) break
            if (cursor.optBoolean("is_end", false)) return CommentPage()
            next = cursor.optInt("next", 0)
            if (next <= 0) return CommentPage()
        }
        val data = lastPage ?: return CommentPage()
        val cursor = data.optJSONObject("cursor") ?: JSONObject()
        val total = cursor.optInt("all_count", 0)
        val arr = data.optJSONArray("replies") ?: return CommentPage(emptyList(), total)
        val out = ArrayList<OnlineComment>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val member = o.optJSONObject("member") ?: JSONObject()
            val content = o.optJSONObject("content")
            val message = content?.optString("message", "")?.trim().orEmpty()
            if (message.isBlank()) continue
            out.add(
                OnlineComment(
                    id = o.optLong("rpid", 0L),
                    nickname = member.optString("uname", "").trim().ifBlank { "匿名用户" },
                    avatar = httpsize(member.optString("avatar", "").trim()),
                    content = message,
                    likeCount = o.optInt("like", 0),
                    replyCount = o.optInt("rcount", 0),
                    timeSeconds = o.optLong("ctime", 0L)
                )
            )
        }
        return CommentPage(out, total)
    }

    /**
     * 发表评论：`POST {api}/x/v2/reply/add`（表单），需要登录 Cookie（SESSDATA）与
     * `csrf`（取自 Cookie 中的 `bili_jct`）。未登录站点返回 code=-101。
     */
    suspend fun postComment(pathWord: String, content: String, csrf: String) {
        val comicId = comicIdOf(pathWord)
        ensureBuvid()
        val form = mapOf(
            "type" to "22",
            "oid" to comicId.toString(),
            "message" to content,
            "plat" to "2",
            "csrf" to csrf
        )
        val raw = Http.postForm("$API/x/v2/reply/add", form, withRiskCookie(API_HOST, headers))
        val json = JSONObject(raw)
        val code = json.optInt("code", -1)
        if (code == 0) return
        throw SourceException(biliMessage(code, json.optString("message", "")))
    }

    // ---------------------------------------------------------------- 内部工具

    private fun comicIdOf(pathWord: String): Long =
        pathWord.trim().substringAfterLast(':').toLongOrNull()
            ?: throw SourceException("不支持的漫画标识：$pathWord（哔哩哔哩漫画需要数字编号）")

    /** twirp 调用：统一拼查询参数、校验 code，返回 data 对象 */
    private suspend fun twirp(path: String, body: String): JSONObject {
        val url = "$BASE/twirp/comic.v1.Comic/$path?device=phone&mobi_app=android_comic&platform=android"
        val raw = Http.postJson(url, body, withRiskCookie(MANGA_HOST, twirpHeaders))
        val json = JSONObject(raw)
        val code = json.optInt("code", -1)
        if (code != 0) {
            throw SourceException(
                biliMessage(code, json.optString("msg", json.optString("message", "")))
            )
        }
        return json.optJSONObject("data") ?: JSONObject()
    }

    /** 站点错误码 → 可读中文（不猜接口，只解释实测到的码） */
    private fun biliMessage(code: Int, msg: String): String {
        val extra = msg.trim()
        return when (code) {
            -101 -> "哔哩哔哩漫画：该接口需要账号登录态，本图源已不提供登录入口，无法继续"
            -352, -412, 99 -> buildString {
                append("哔哩哔哩漫画：请求被站点风控拦截")
                if (buvid.isNullOrBlank()) {
                    append("，风控 Cookie（buvid3）没能取到")
                    riskCookieError?.takeIf { it.isNotBlank() }?.let { append("：").append(it) }
                    append("。请检查网络后重试")
                } else {
                    append("（已携带风控 Cookie，通常是当前网络 IP 被站点限流），请稍后重试")
                }
                if (extra.isNotBlank()) append("（站点原话：").append(extra).append("）")
            }
            -400 -> "哔哩哔哩漫画：请求参数被站点拒绝" + if (extra.isNotBlank()) "（$extra）" else ""
            -404 -> "哔哩哔哩漫画：作品不存在或已下架"
            else -> "哔哩哔哩漫画：接口返回 code=$code" + if (extra.isNotBlank()) "（$extra）" else ""
        }
    }

    /** 书名：优先中文标题（title），其次原名（org_title） */
    private fun pickTitle(o: JSONObject): String {
        val t = o.optString("title", "").trim()
        if (t.isNotBlank()) return t
        val real = o.optString("real_title", "").trim()
        if (real.isNotBlank()) return real
        return o.optString("org_title", "").trim()
    }

    /** 封面：竖版优先，其次横版 / 方版 / img（不同接口字段名不同） */
    private fun coverOf(o: JSONObject): String {
        val candidates = listOf(
            o.optString("vertical_cover", ""),
            o.optString("cover", ""),
            o.optString("horizontal_cover", ""),
            o.optString("square_cover", ""),
            o.optString("img", "")
        )
        return candidates.firstOrNull { it.isNotBlank() }?.trim()?.let { httpsize(it) }.orEmpty()
    }

    private fun joinArray(arr: JSONArray?): String {
        if (arr == null || arr.length() == 0) return ""
        val list = ArrayList<String>(arr.length())
        for (i in 0 until arr.length()) {
            val v = arr.optString(i, "").trim()
            if (v.isNotBlank()) list.add(v)
        }
        return list.joinToString(" / ")
    }

    /** 头像地址可能是 http，统一升级到 https（WebView / 图片加载器都要求） */
    private fun httpsize(url: String): String =
        if (url.startsWith("http://")) "https://" + url.removePrefix("http://") else url

    /** 站点搜索关键词编码（保留给导入图源复用） */
    @Suppress("unused")
    private fun encode(raw: String): String = URLEncoder.encode(raw, "UTF-8")

    /** 题材榜分区定义（题材编号取自站点分类页 `tabListData.styles`） */
    private data class StyleSection(val id: Int, val styleId: Int, val title: String)

    /** 分类页维度表里的一项（站点编号 + 显示名） */
    private data class ClassifyLabel(val siteId: Int, val name: String)

    /** 分类页维度表（题材 / 地区 / 收费 / 排序，均由站点下发） */
    private data class ClassifyLabels(
        val styles: List<ClassifyLabel>,
        val areas: List<ClassifyLabel>,
        val prices: List<ClassifyLabel>,
        val orders: List<ClassifyLabel>
    )

    /** 分类页维度表缓存：一次进程内只抓一次分类页 SSR */
    @Volatile
    private var classifyLabels: ClassifyLabels? = null

    private companion object {
        const val PAGE_SIZE = 20
        const val RECOMMEND_SIZE = 18

        /** 分区 id：1 为编辑推荐（可换一批），101 起为题材榜（站点固定榜，无下一页） */
        const val SECTION_EDITOR = 1

        /** 分类页筛选维度 id（题材 / 地区 / 状态 / 收费 / 排序） */
        const val GROUP_STYLE = 1
        const val GROUP_AREA = 4
        const val GROUP_STATUS = 5
        const val GROUP_PRICE = 6
        const val GROUP_ORDER = 8

        /** m 站分类页 SSR 的页面上下文脚本 */
        val PAGE_CONTEXT = Regex(
            """<script id="vike_pageContext" type="application/json">(.*?)</script>""",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
        )

        /**
         * 推荐页题材榜：题材编号取自 m 站分类页 `tabListData.styles`
         * （2026-11-11 实测：999 热血 / 1016 玄幻 / 1002 都市 / 1023 悬疑）。
         */
        val STYLE_SECTIONS: List<StyleSection> = listOf(
            StyleSection(101, 999, "哔哩哔哩漫画·热血"),
            StyleSection(102, 1016, "哔哩哔哩漫画·玄幻"),
            StyleSection(103, 1002, "哔哩哔哩漫画·都市"),
            StyleSection(104, 1023, "哔哩哔哩漫画·悬疑")
        )
    }
}
