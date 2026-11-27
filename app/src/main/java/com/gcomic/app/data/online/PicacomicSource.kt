package com.gcomic.app.data.online

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

/**
 * 哔咔漫画。
 *
 * 站点情况（2026-11-09 实测）：
 * - 官方主域 picacomic.com 在本机被 DNS 污染（解析到假 IP、443 不通）；镜像 picawang.com
 *   （PicaWeb 网页版）可直连。
 * - 接口（`picaapi.*`）要求请求头里带**网页端现场生成的签名**与登录态，属站点私有鉴权。
 *   按本软件「不逆向第三方鉴权体系」的约定，客户端不实现签名。
 *
 * 本图源的取数方式：**离屏网页取数**（见 [PicaWeb]）。在后台用不可见 WebView 打开网页版的
 * 检索页 / 详情页 / 阅读页，签名与登录态由网页自己在页内完成，客户端只读网页读到的数据，
 * 因此界面上是原生的搜索结果 / 详情 / 阅读器，**不会弹出网页**。
 *
 * 登录：仍走网页版登录（登录态存在网页版 localStorage 的 token 键），入口见
 * [SourceLogin] 的 picacomic 配置；离屏 WebView 与登录窗口共用同一份 WebView 存储，登录一次即可。
 */
class PicacomicSource : ComicSource {

    override val id: String = "picacomic"

    override val name: String = "哔咔漫画"

    /** 网页检索页一次给出一批结果，不做原生分页 */
    override val paginated: Boolean get() = false

    /** 原生检索已可用（经离屏网页取数），不再是「只能用网页搜索」的图源 */
    override val webOnly: Boolean get() = false

    override val pageSize: Int get() = 24

    /** 详情接口下发的章节表缓存（漫画 id → eps 数组），供 chapters() 直接取用 */
    private val episodeCache = ConcurrentHashMap<String, JSONArray>()

    // ------------------------------------------------------------------ 搜索

    override suspend fun search(keyword: String, offset: Int): List<OnlineComic> {
        val kw = keyword.trim()
        if (kw.isEmpty()) return emptyList()
        // 离屏取数靠页面自己的 XHR，抄不抄得到有概率（站点在模块初始化阶段就发请求）。
        // 实测单轮约 5 成，这里按轮重抓，最多 3 轮，把命中率抬到九成以上；总耗时仍在 45 秒内。
        var snap = PicaWeb.scrape(
            context = PicaWeb.appContext(),
            pageUrl = PicaWeb.searchPageUrl(PicaWeb.appContext(), kw),
            keys = listOf("advanced-search"),
            timeoutMs = 20_000L,
            ready = { it.bodyOf("advanced-search") != null || needLogin(it) }
        )
        var attempt = 1
        while (snap.bodyOf("advanced-search") == null && !needLogin(snap) && attempt < 3) {
            attempt++
            android.util.Log.d("GJ_PICA", "search retry #" + attempt + " kw=" + kw)
            snap = PicaWeb.scrape(
                context = PicaWeb.appContext(),
                pageUrl = PicaWeb.searchPageUrl(PicaWeb.appContext(), kw),
                keys = listOf("advanced-search"),
                timeoutMs = 18_000L,
                ready = { it.bodyOf("advanced-search") != null || needLogin(it) }
            )
        }
        if (hitAuthFail(snap)) throw SourceException(loginExpiredMessage(snap))
        android.util.Log.d("GJ_PICA", "search hits=" + snap.hits.size + " urls=" +
            snap.hits.joinToString(" ;; ") { it.first.take(100) } + " txt=" + snap.text.replace("\n", " ").take(120))
        val body = snap.bodyOf("advanced-search")
            ?: throw SourceException(unavailableMessage(snap))
        val comics = runCatching { JSONObject(body).optJSONObject("data")?.optJSONObject("comics") }.getOrNull()
            ?: throw SourceException("哔咔检索结果格式无法解析，站点可能已改版")
        val docs = PicaWeb.docsOf(comics) ?: return emptyList()
        val list = mutableListOf<OnlineComic>()
        for (i in 0 until docs.length()) {
            docs.optJSONObject(i)?.let { list.add(comicOf(it)) }
        }
        return list
    }

    // ------------------------------------------------------------------ 详情 / 章节

    override suspend fun detail(pathWord: String): OnlineComicDetail {
        val comicId = pathWord.trim()
        if (comicId.isEmpty()) throw SourceException("作品标识为空")
        // 作品本体一出现就只再等 1.5 秒的章节宽限；图集类作品网页版不下发 /eps，不能死等满超时
        var comicSeenAt = 0L
        val snap = PicaWeb.scrape(
            context = PicaWeb.appContext(),
            pageUrl = PicaWeb.detailPageUrl(PicaWeb.appContext(), comicId),
            // 详情页会先后请求 `comics/{id}`（作品）与 `comics/{id}/eps?page=1`（章节），两者都抄
            keys = listOf("/comics/$comicId"),
            timeoutMs = 30_000L,
            scrollTimes = 1,
            ready = { s ->
                when {
                    needLogin(s) -> true
                    comicJsonFrom(s, comicId) == null -> false
                    else -> {
                        if (comicSeenAt == 0L) comicSeenAt = System.currentTimeMillis()
                        (epsFrom(s, comicId)?.length() ?: 0) > 0 ||
                            System.currentTimeMillis() - comicSeenAt >= 1_500L
                    }
                }
            }
        )

        val comic = comicJsonFrom(snap, comicId)
            ?: if (hitAuthFail(snap)) throw SourceException(loginExpiredMessage(snap)) else throw SourceException(unavailableMessage(snap))
        val eps = epsFrom(snap, comicId) ?: episodesOf(comic)

        // 空章节也要写缓存：否则详情页的 chapters() 会误判「还没取到」，把整个详情再抓一遍
        episodeCache[comicId] = eps
        // 有些作品（图集 / 单话）网页版没有章节列表，只有一个「阅读」入口；这类给一个虚拟「全 1 话」，
        // 让详情页仍能直接进入阅读器（网页阅读页对这类作品同样用 order=1 定位）。
        val groups = if (eps.length() > 0) {
            listOf(OnlineGroup(name = "章节", pathWord = "all", count = eps.length()))
        } else {
            listOf(OnlineGroup(name = "章节", pathWord = "all", count = 1))
        }
        return OnlineComicDetail(comic = comicOf(comic), groups = groups, notice = "")
    }

    override suspend fun chapters(comic: OnlineComic, group: OnlineGroup): List<OnlineChapter> {
        val comicId = comic.pathWord
        val eps = episodeCache[comicId] ?: run {
            detail(comicId)
            episodeCache[comicId]
        } ?: return listOf(
            OnlineChapter(uuid = "1:$comicId", name = "全 1 话", comicPathWord = comicId)
        )
        if (eps.length() == 0) {
            return listOf(OnlineChapter(uuid = "1:$comicId", name = "全 1 话", comicPathWord = comicId))
        }
        val list = mutableListOf<OnlineChapter>()
        for (i in 0 until eps.length()) {
            val node = eps.optJSONObject(i) ?: continue
            val chapterId = node.optString("_id").ifBlank { node.optString("id") }
            val order = node.optInt("order", i + 1).let { if (it <= 0) i + 1 else it }
            val title = node.optString("name").ifBlank { node.optString("title") }.ifBlank { "第 ${order} 话" }
            // uuid 里带上站点章节 order（阅读页地址与章节图接口都以 order 定位），格式：order:章节id
            list.add(OnlineChapter(uuid = "$order:$chapterId", name = title, comicPathWord = comicId))
        }
        list.sortBy { it.uuid.substringBefore(':').toIntOrNull() ?: 0 }
        return list
    }

    // ------------------------------------------------------------------ 章节图片

    override suspend fun pages(chapter: OnlineChapter): ChapterPages {
        val comicId = chapter.comicPathWord
        val order = chapter.uuid.substringBefore(':').trim().toIntOrNull()
            ?: return ChapterPages(
                urls = emptyList(),
                locked = true,
                message = "章节信息不完整，请返回章节列表重新进入"
            )
        val ctx = PicaWeb.appContext()
        val urls = mutableListOf<String>()
        // 站点给的单话总张数（`pages.total`），用来判断有没有抄全
        var total = 0
        // 已经抄到的最大接口页码
        var maxApiPage = 0
        var firstSnap: PicaWeb.Snap? = null
        // 阅读页地址里的「定位页码」：站点把当前页换算成接口页后自己去补拉，开到后面就能把后面几页拉回来
        var cursor = 0
        var round = 0

        while (round < 12) {
            val baseline = maxApiPage
            val snap = PicaWeb.scrape(
                context = ctx,
                pageUrl = PicaWeb.readerPageUrl(ctx, comicId, order, cursor),
                keys = listOf("/pages"),
                timeoutMs = if (round == 0) 25_000L else 16_000L,
                // 第一轮多滚几次：滚到底时阅读器自己也会续拉下一页；后面几轮已经直接开到目标页，不用再滚
                scrollTimes = if (round == 0) 8 else 2,
                // 抄到「比上一轮更新的接口页」就算本轮成功；整话抄全或需要登录也立即收
                ready = { s ->
                    val hits = pageHits(s)
                    needLogin(s) ||
                        (hits.isNotEmpty() && (pagesComplete(s) || hits.any { it.page > baseline }))
                }
            )
            if (firstSnap == null && snap.hits.isNotEmpty()) firstSnap = snap

            var added = 0
            for (hit in pageHits(snap)) {
                if (hit.total > total) total = hit.total
                if (hit.page > maxApiPage) maxApiPage = hit.page
                for (u in hit.urls) {
                    if (!urls.contains(u)) {
                        urls.add(u)
                        added++
                    }
                }
            }
            if (urls.isEmpty() && needLogin(snap)) {
                return ChapterPages(urls = emptyList(), locked = true, message = unavailableMessage(snap))
            }
            // 抄全了，或这一轮没有任何新增（站点不再给后续页）就收手
            if (total > 0 && urls.size >= total) break
            if (total <= 0 || added == 0) break
            // 下一轮把阅读器直接开到「已拿到第 N 张」的位置，缺的那一页由阅读器自己补拉
            cursor = urls.size
            round++
        }

        if (urls.isEmpty()) {
            val snap = firstSnap
                ?: return ChapterPages(urls = emptyList(), locked = true, message = "章节图片没有取到，请稍后重试")
            // 接口没抄到时，退回阅读页 DOM 里已经渲染出来的图（一般只会拿到前几页，但没有更好）
            val dom = imagesFrom(snap)
            if (dom.isNotEmpty()) return ChapterPages(urls = dom)
            return ChapterPages(urls = emptyList(), locked = true, message = unavailableMessage(snap))
        }
        return ChapterPages(urls = urls)
    }

    // ------------------------------------------------------------------ 兜底 / 图片请求头

    /** 网页版检索页（图源接口异常时的备用通道，正常检索不会打开网页） */
    override fun webSearchUrl(keyword: String): String? {
        val kw = keyword.trim()
        if (kw.isEmpty()) return null
        val ctx = Http.appContextOrNull()
        if (ctx != null) return PicaWeb.searchPageUrl(ctx, kw)
        return "https://${PicaWeb.DEFAULT_HOST}/comics/search?keyword=" + URLEncoder.encode(kw, "UTF-8")
    }

    override val imageHeaders: Map<String, String>
        get() = mapOf(
            "User-Agent" to Http.MOBILE_UA,
            "Referer" to "https://${PicaWeb.host(PicaWeb.appContext())}/"
        )

    /**
     * 哔咔封面/章节图的真实域名由接口下发的 `fileServer` 决定（实测为 `storage-b.go2778.com`），
     * 与网页版前端域名不是同一套。早先只匹配 `pica` / `bika`，导致图片请求拿不到 Referer、UA。
     */
    override fun matchesImageHost(url: String): Boolean {
        val u = url.lowercase()
        return PicaWeb.isWebHost(u) || u.contains("pica") || u.contains("bika") ||
            u.contains("go2778") || u.contains("lbp2025")
    }

    // ------------------------------------------------------------------ 推荐（排行榜 + 随机本子）

    /**
     * 推荐页分区：哔咔网页版的两个真实推荐入口。
     *
     * - 「排行榜」：网页版 `/comics/leaderboard/H24/VC`，一个区，换一批切换 24 小时 / 7 天 / 30 天榜；
     * - 「随机本子」：网页版 `/comics/random`，每次进入由站点重新抽一批作品，换一批即再抽一次。
     *
     * 两个分区都只读网页自己拉到的数据（签名与登录态由网页在页内完成），
     * 任一分区取不到就跳过该分区，不伪造内容；两个都取不到时把站点给出的原因抛给界面。
     */
    override suspend fun recommendSections(): List<RecommendSection> {
        val sections = mutableListOf<RecommendSection>()
        var reason = ""
        try {
            sections.add(rankSection(0))
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Throwable) {
            reason = e.message.orEmpty()
            android.util.Log.d("GJ_PICA", "rank section failed: " + reason)
        }
        try {
            sections.add(randomSection())
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (reason.isBlank()) reason = e.message.orEmpty()
            android.util.Log.d("GJ_PICA", "random section failed: " + e.message)
        }
        if (sections.isEmpty()) {
            throw SourceException(reason.ifBlank { unavailableMessage(PicaWeb.Snap("", emptyList(), emptyList(), "")) })
        }
        return sections
    }

    /**
     * 分区「换一批」：排行榜按 H24 → D7 → D30 轮换（站点真实榜单），
     * 随机本子则再向站点要一批新的随机作品。[batch] 从 1 开始。
     */
    override suspend fun recommendSectionNext(section: RecommendSection, batch: Int): RecommendSection? {
        val next = when (section.id) {
            SECTION_RANK -> rankSection(batch.coerceAtLeast(1) % RANK_TIMEFRAMES.size)
            SECTION_RANDOM -> randomSection()
            else -> return null
        }
        return next.takeIf { it.items.isNotEmpty() }
    }

    /** 排行榜分区（[index] 为 [RANK_TIMEFRAMES] 的下标） */
    private suspend fun rankSection(index: Int): RecommendSection {
        val (timeframe, label) = RANK_TIMEFRAMES[index.coerceIn(0, RANK_TIMEFRAMES.lastIndex)]
        val ctx = PicaWeb.appContext()
        val snap = PicaWeb.scrape(
            context = ctx,
            pageUrl = PicaWeb.leaderboardPageUrl(ctx, timeframe, RANK_CATEGORY),
            keys = listOf("comics/leaderboard"),
            timeoutMs = 35_000L,
            ready = { it.bodyOf("comics/leaderboard") != null || needLogin(it) }
        )
        if (hitAuthFail(snap) || needLogin(snap)) throw SourceException(loginExpiredMessage(snap))
        val nodes = comicsOf(snap, "comics/leaderboard")
        if (nodes.isEmpty()) throw SourceException(unavailableMessage(snap))
        val items = nodes.take(RECOMMEND_RANK_SIZE).mapIndexed { i, node ->
            val comic = comicOf(node)
            // 名次就是站点返回顺序，作者可有可无；两者都取自站点数据
            RecommendItem(
                id = comic.pathWord,
                title = comic.title,
                subtitle = "#${i + 1}" + comic.author.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty(),
                cover = comic.cover
            )
        }
        android.util.Log.d("GJ_PICA", "rank $timeframe items=" + items.size)
        return RecommendSection(id = SECTION_RANK, title = "排行榜 · $label", swappable = true, items = items)
    }

    /** 随机本子分区（每次调用都是站点新抽的一批） */
    private suspend fun randomSection(): RecommendSection {
        val ctx = PicaWeb.appContext()
        val snap = PicaWeb.scrape(
            context = ctx,
            pageUrl = PicaWeb.randomPageUrl(ctx),
            keys = listOf("comics/random"),
            timeoutMs = 35_000L,
            ready = { it.bodyOf("comics/random") != null || needLogin(it) }
        )
        if (hitAuthFail(snap) || needLogin(snap)) throw SourceException(loginExpiredMessage(snap))
        val nodes = comicsOf(snap, "comics/random")
        if (nodes.isEmpty()) throw SourceException(unavailableMessage(snap))
        val items = nodes.take(RECOMMEND_RANDOM_SIZE).map { node ->
            val comic = comicOf(node)
            RecommendItem(
                id = comic.pathWord,
                title = comic.title,
                subtitle = comic.author.ifBlank { comic.theme },
                cover = comic.cover
            )
        }
        android.util.Log.d("GJ_PICA", "random items=" + items.size)
        return RecommendSection(id = SECTION_RANDOM, title = "随机本子", swappable = true, items = items)
    }

    /**
     * 抄到的「排行榜 / 随机」响应 → 作品节点。
     *
     * 这两个接口的作品数组直接放在 `data.comics` 里（不像检索 / 分类那样包一层分页对象），
     * 因此既兼容数组，也兼容 `docs` 分页结构；同一请求地址只取最后一份能解析出条目的响应。
     */
    private fun comicsOf(snap: PicaWeb.Snap, key: String): List<JSONObject> {
        for (i in snap.hits.indices.reversed()) {
            val (url, body) = snap.hits[i]
            if (!url.contains(key, ignoreCase = true)) continue
            val root = runCatching { JSONObject(body) }.getOrNull() ?: continue
            val docs = PicaWeb.docsOf(root.optJSONObject("data")?.opt("comics")) ?: continue
            val list = mutableListOf<JSONObject>()
            for (j in 0 until docs.length()) {
                val node = docs.optJSONObject(j) ?: continue
                if (node.optString("_id").ifBlank { node.optString("id") }.isNotBlank()) list.add(node)
            }
            if (list.isNotEmpty()) return list
        }
        return emptyList()
    }

    // ------------------------------------------------------------------ 分类（哔咔 APP 版式）

    /** 哔咔 APP 的分类页是「分类图块宫格 → 单个分类的作品列表 + 排序」，不是再漫画那套多维筛选 */
    override val categoryTileStyle: Boolean get() = true

    override val categorySortOptions: List<String>
        get() = SORTS.map { it.second }

    override val categoryPageSize: Int get() = 24

    override val categoryNotice: String
        get() = "分类与排序取自哔咔网页版的分类页；「最近更新」等聚合入口不是真分类，未列入"

    /** 分类总览缓存（网页版分类接口的数据，5 分钟内复用，避免每次进分类页都开一次离屏 WebView） */
    @Volatile
    private var categoryCache: List<Pair<String, String>> = emptyList()

    @Volatile
    private var categoryCacheAt: Long = 0L

    override suspend fun categoryEntries(): List<CategoryEntry> =
        loadCategories().mapIndexed { index, item ->
            CategoryEntry(tagGroup = CATEGORY_GROUP, tagId = index + 1, title = item.first, cover = item.second)
        }

    /**
     * 单个分类的作品列表。
     *
     * 网页版的分类列表是滚动触发的分页（没有 URL 页码），因此第 N 页要靠连续滚动把前 N 页都翻出来，
     * 再从抄到的响应里按 `page` 字段取第 N 页的 docs；取不到足够页数时退回已拿到的最后一页。
     */
    override suspend fun filterList(query: FilterQuery, page: Int, size: Int): FilterPage {
        val categories = loadCategories()
        // 未选分类（cate=0）时按哔咔 APP 的默认行为落在第一个分类上，避免进页空白
        val index = (query.cate - 1).coerceIn(0, categories.lastIndex)
        val name = categories[index].first
        val sort = SORTS.getOrNull(query.extra)?.first ?: SORTS.first().first
        val ctx = PicaWeb.appContext()
        val target = page.coerceAtLeast(1)
        val snap = PicaWeb.scrape(
            context = ctx,
            pageUrl = PicaWeb.categoryPageUrl(ctx, name, sort),
            keys = listOf("/comics?"),
            timeoutMs = 45_000L,
            scrollTimes = (target - 1) * 3,
            ready = { s -> listPages(s).any { it.first >= target } || needLogin(s) }
        )
        if (hitAuthFail(snap)) throw SourceException(loginExpiredMessage(snap))
        val pages = listPages(snap)
        if (pages.isEmpty()) throw SourceException(unavailableMessage(snap))
        val picked = pages.firstOrNull { it.first == target } ?: pages.last()
        val comics = picked.second.filter { it.optString("_id").isNotBlank() }.map { comicOf(it) }
        if (comics.isEmpty() && target == 1) throw SourceException("「$name」分类下暂时没有可显示的作品")
        return FilterPage(comics = comics, total = picked.third)
    }

    /**
     * 抄到的分类列表响应 → (页码, 作品节点, 总数)。
     * 同一页只留最后一份，避免站点重新渲染时的重复命中。
     */
    private fun listPages(snap: PicaWeb.Snap): List<Triple<Int, List<JSONObject>, Int>> {
        val grouped = LinkedHashMap<Int, Triple<Int, List<JSONObject>, Int>>()
        for ((url, body) in snap.hits) {
            if (!url.contains("/comics?")) continue
            val root = runCatching { JSONObject(body) }.getOrNull() ?: continue
            val comics = root.optJSONObject("data")?.optJSONObject("comics") ?: continue
            val docs = PicaWeb.docsOf(comics) ?: continue
            val list = mutableListOf<JSONObject>()
            for (i in 0 until docs.length()) docs.optJSONObject(i)?.let { list.add(it) }
            if (list.isEmpty()) continue
            val page = comics.optInt("page", 1)
            grouped[page] = Triple(page, list, comics.optInt("total", 0))
        }
        return grouped.values.sortedBy { it.first }
    }

    private suspend fun loadCategories(): List<Pair<String, String>> {
        val cached = categoryCache
        if (cached.isNotEmpty() && System.currentTimeMillis() - categoryCacheAt < 5 * 60_000L) return cached
        val ctx = PicaWeb.appContext()
        val snap = PicaWeb.scrape(
            context = ctx,
            pageUrl = PicaWeb.categoriesPageUrl(ctx),
            keys = listOf("categor"),
            timeoutMs = 35_000L,
            ready = { categoriesOf(it).isNotEmpty() || needLogin(it) }
        )
        if (hitAuthFail(snap)) throw SourceException(loginExpiredMessage(snap))
        val list = categoriesOf(snap)
        if (list.isEmpty()) throw SourceException(unavailableMessage(snap))
        categoryCache = list
        categoryCacheAt = System.currentTimeMillis()
        return list
    }

    /** 站点分类数组里的聚合入口（与站点搜索页共用同一份白名单），不是真分类 */
    private val PICA_AGGREGATE_TITLES =
        setOf("最近更新", "大家都在看", "大濕推薦", "那年今天", "官方都在看")

    /**
     * 抄到的分类接口响应 → 分类名与封面。
     *
     * 网页版的分类接口里混着「最近更新」「大家都在看」这类聚合入口（`isWeb=true`），
     * 它们不是真分类、点了也不是分类列表，因此按标题与标记剔除。
     */
    private fun categoriesOf(snap: PicaWeb.Snap): List<Pair<String, String>> {
        val out = mutableListOf<Pair<String, String>>()
        for ((url, body) in snap.hits) {
            if (!url.contains("categor")) continue
            val root = runCatching { JSONObject(body) }.getOrNull() ?: continue
            val arr = root.optJSONObject("data")?.optJSONArray("categories") ?: continue
            for (i in 0 until arr.length()) {
                val node = arr.optJSONObject(i) ?: continue
                val title = node.optString("title").trim()
                if (title.isEmpty()) continue
                // 网页版会把聚合入口混进分类数组（带 isWeb 与跳转 link），不是真分类。
                // 站点自己的搜索页也用同一份白名单过滤：isWeb 标记在部分响应里会缺字段，
                // 因此再按标题兜底，避免「大家都在看」这类入口混进分类宫格。
                if (node.optBoolean("isWeb")) continue
                if (node.optString("link").isNotBlank()) continue
                if (title in PICA_AGGREGATE_TITLES) continue
                val cover = PicaWeb.mediaUrl(node.optJSONObject("thumb"))
                    ?: node.optJSONObject("thumb")?.optString("url")?.takeIf { it.isNotBlank() }
                    ?: ""
                if (out.none { it.first == title }) out.add(title to cover)
            }
        }
        return out
    }

    // ------------------------------------------------------------------ 评论

    /**
     * 作品评论列表（只读站点网页版评论接口的数据）。
     *
     * 网页评论列表同样是滚动触发的分页，第 N 页靠连续滚动翻出前 N 页后按 `page` 取值。
     * 排序：哔咔网页版的评论列表按站点默认顺序（最新在前），接口不接受排序参数，
     * 因此忽略界面的排序开关，[sortBy] 仅保留签名兼容。
     */
    suspend fun commentList(pathWord: String, page: Int, size: Int, sortBy: Int): CommentPage {
        val comicId = pathWord.trim()
        if (comicId.isEmpty()) throw SourceException("作品标识为空")
        val ctx = PicaWeb.appContext()
        val target = page.coerceAtLeast(1)
        val snap = PicaWeb.scrape(
            context = ctx,
            pageUrl = PicaWeb.commentsPageUrl(ctx, comicId),
            keys = listOf("/comments"),
            timeoutMs = 45_000L,
            scrollTimes = (target - 1) * 3,
            ready = { s -> commentPages(s).any { it.first >= target } || needLogin(s) }
        )
        if (hitAuthFail(snap)) throw SourceException(loginExpiredMessage(snap))
        val pages = commentPages(snap)
        if (pages.isEmpty()) throw SourceException(commentUnavailableMessage(snap))
        val picked = pages.firstOrNull { it.first == target } ?: pages.last()
        val comments = picked.second.mapNotNull { commentOf(it) }
        val total = picked.third
        return CommentPage(comments = comments, total = total)
    }

    /**
     * 发表评论：在离屏打开的网页版评论页里，替用户把评论写进网页自己的输入框并点发送，
     * 全程由网页用自己的登录态与签名提交（客户端不实现站点私有签名）。
     * 未登录时网页评论页只有登录框、找不到输入框，此时提示去网页版登录。
     */
    suspend fun postComment(comicId: String, content: String): Unit {
        val text = content.trim()
        if (text.isEmpty()) throw SourceException("评论内容不能为空")
        val ctx = PicaWeb.appContext()
        val payload = JSONObject.quote(text)
        val script = """
            (function(){
              var form=document.querySelector('form.comment-form-modern');
              var ta=form&&form.querySelector('textarea.comment-form-textarea-modern');
              if(!ta) return 'noligin';
              var setter=Object.getOwnPropertyDescriptor(window.HTMLTextAreaElement.prototype,'value').set;
              setter.call(ta, $payload);
              ta.dispatchEvent(new Event('input',{bubbles:true}));
              setTimeout(function(){
                var btn=form.querySelector('button[type=submit]');
                if(btn){ btn.click(); }
              },400);
              return 'ok';
            })()
        """.trimIndent()
        val snap = PicaWeb.scrape(
            context = ctx,
            pageUrl = PicaWeb.commentsPageUrl(ctx, comicId),
            keys = listOf("/comments"),
            timeoutMs = 50_000L,
            scrollTimes = 0,
            ready = { s -> postResult(s) != null },
            actionWhen = { s -> s.bodyOf("/comments?") != null || commentPages(s).isNotEmpty() },
            actionScript = script
        )
        when (postResult(snap)) {
            true -> return
            false -> throw SourceException("评论未能提交（站点拒绝或内容不合规），请到哔咔网页版确认后再试")
            else -> throw SourceException(postFailMessage(snap))
        }
    }

    /** 发表评论接口（POST `comics/{id}/comments`，成功返回 200/201）的返回是否成功 */
    private fun postResult(snap: PicaWeb.Snap): Boolean? {
        for ((url, body) in snap.hits) {
            // 发表接口不带查询串；列表接口是 `comments?page=`，子评论 / 点赞 / 举报是别的路径
            if (!url.contains("/comments") || url.contains("?")) continue
            if (url.contains("/childrens") || url.contains("/like") || url.contains("/report")) continue
            val root = runCatching { JSONObject(body) }.getOrNull() ?: continue
            if (!root.has("code")) continue
            val code = root.optInt("code", 0)
            return code == 200 || code == 201
        }
        return null
    }

    private fun postFailMessage(snap: PicaWeb.Snap): String = when {
        hitAuthFail(snap) || needLogin(snap) ->
            "哔咔网页版未登录或登录态已失效：请到「我的 → 图源 → 哔咔漫画」登录网页版后再发表评论"
        snap.text.isBlank() ->
            "网页版没有加载出来（可能网络不通或站点风控），请稍后重试"
        else ->
            "没能取到发表结果，请到哔咔网页版确认评论是否已发出，避免重复提交"
    }

    /** 抄到的评论接口响应 → (页码, 评论节点, 总数) */
    private fun commentPages(snap: PicaWeb.Snap): List<Triple<Int, List<JSONObject>, Int>> {
        val out = mutableListOf<Triple<Int, List<JSONObject>, Int>>()
        for ((url, body) in snap.hits) {
            // 只要列表接口（`comics/{id}/comments?page=n`），跳过发表接口与子评论接口
            if (!url.contains("/comments?")) continue
            if (url.contains("/childrens") || url.contains("/like") || url.contains("/report")) continue
            val root = runCatching { JSONObject(body) }.getOrNull() ?: continue
            val node = root.optJSONObject("data")?.optJSONObject("comments") ?: continue
            val docs = PicaWeb.docsOf(node) ?: continue
            val list = mutableListOf<JSONObject>()
            for (i in 0 until docs.length()) docs.optJSONObject(i)?.let { list.add(it) }
            val page = node.optInt("page", 1)
            val total = node.optInt("total", 0)
            out.add(Triple(page, list, total))
        }
        return out.sortedBy { it.first }
    }

    /** 评论接口节点 → 界面用的评论（字段全部取自站点返回，不臆测） */
    private fun commentOf(node: JSONObject): OnlineComment? {
        val id = node.optString("_id").ifBlank { node.optString("id") }
        if (id.isBlank()) return null
        val user = node.optJSONObject("_user")
        val avatar = PicaWeb.mediaUrl(user?.optJSONObject("avatar")) ?: ""
        val replies = node.optInt("totalComments").let { if (it > 0) it else node.optInt("commentsCount") }
        return OnlineComment(
            // 站点评论 id 是 24 位十六进制串，界面按 Long 用：取稳定哈希，保证同一条评论 id 不变
            id = id.hashCode().toLong().and(0xFFFFFFFFL),
            nickname = user?.optString("name")?.ifBlank { null } ?: "匿名用户",
            avatar = avatar,
            content = node.optString("content"),
            likeCount = node.optInt("likesCount"),
            replyCount = replies,
            timeSeconds = isoSeconds(node.optString("created_at")),
            replyToNickname = node.optJSONObject("_parentComment")
                ?.optJSONObject("_user")?.optString("name") ?: ""
        )
    }

    /** 站点时间（ISO8601 带时区）→ 秒级时间戳；解析失败返回 0（界面显示为空时间） */
    private fun isoSeconds(raw: String): Long {
        val text = raw.trim()
        if (text.isEmpty()) return 0L
        val patterns = listOf("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", "yyyy-MM-dd'T'HH:mm:ss'Z'", "yyyy-MM-dd'T'HH:mm:ss.SSSXXX", "yyyy-MM-dd'T'HH:mm:ssXXX")
        for (p in patterns) {
            val parsed = runCatching {
                java.text.SimpleDateFormat(p, java.util.Locale.US).apply {
                    timeZone = java.util.TimeZone.getTimeZone("UTC")
                }.parse(text)
            }.getOrNull()
            if (parsed != null) return parsed.time / 1000
        }
        return 0L
    }

    private fun commentUnavailableMessage(snap: PicaWeb.Snap): String = when {
        hitAuthFail(snap) || needLogin(snap) -> loginExpiredMessage()
        snap.text.contains("还没有评论") || snap.text.contains("暂无评论") || snap.text.contains("第一个评论") ->
            "这部作品还没有评论"
        snap.hits.isEmpty() && snap.text.isBlank() ->
            "页面没有取到任何数据（可能网络不通或站点风控），请稍后重试"
        else -> "未能从哔咔网页版取到评论，请稍后重试"
    }

    private companion object {
        /** 分类图块版式下分类入口的分组标识（与再漫画的 1/4/5/6 维度区分开） */
        const val CATEGORY_GROUP = 7

        /** 推荐页分区标识（只在哔咔源内唯一，与其它源的分区号互不相干） */
        const val SECTION_RANK = 91
        const val SECTION_RANDOM = 92

        /** 排行榜的时间维度（网页版 `tt` 参数的取值）与说明文案 */
        val RANK_TIMEFRAMES = listOf(
            "H24" to "24小时榜",
            "D7" to "7天榜",
            "D30" to "30天榜"
        )

        /** 排行榜的分类维度（网页版 `ct` 参数；站点当前只提供按观看数 VC） */
        const val RANK_CATEGORY = "VC"

        /** 推荐分区一次展示的条目数（榜单条目展示前 20，随机本子取 18 条） */
        const val RECOMMEND_RANK_SIZE = 20
        const val RECOMMEND_RANDOM_SIZE = 18

        /** 网页版排序值 → 界面文案（取自分类页 `s` 参数的真实取值） */
        val SORTS = listOf(
            "dd" to "新到旧",
            "da" to "旧到新",
            "ld" to "最多爱心",
            "vd" to "最多绅士指名"
        )
    }

    // ------------------------------------------------------------------ 解析

    private fun comicOf(node: JSONObject): OnlineComic {
        val comicId = node.optString("_id").ifBlank { node.optString("id") }
        val authors = textOf(node, "author").ifBlank { textOf(node, "authors") }
        val categories = textOf(node, "categories").ifBlank { textOf(node, "category") }
        val cover = PicaWeb.mediaUrl(node.optJSONObject("thumb")) ?: ""
        return OnlineComic(
            sourceId = id,
            pathWord = comicId,
            title = node.optString("title").ifBlank { "未命名作品" },
            author = authors,
            cover = cover,
            theme = categories,
            brief = node.optString("description").ifBlank { node.optString("brief") },
            status = if (node.optBoolean("finished")) "已完结" else "连载中",
            updated = node.optString("updated_at")
        )
    }

    /** 取字符串字段：字段可能是字符串，也可能是字符串数组 / 对象数组（如 author、categories） */
    private fun textOf(node: JSONObject, key: String): String {
        node.opt(key)?.let { value ->
            when (value) {
                is String -> return value.trim()
                is JSONArray -> {
                    val parts = mutableListOf<String>()
                    for (i in 0 until value.length()) {
                        when (val item = value.opt(i)) {
                            is String -> parts.add(item)
                            is JSONObject -> parts.add(item.optString("name").ifBlank { item.optString("title") })
                        }
                    }
                    return parts.filter { it.isNotBlank() }.joinToString(" / ")
                }
                is JSONObject -> return value.optString("name").ifBlank { value.optString("title") }
            }
        }
        return ""
    }

    /** 从抄到的响应里找详情对象 `data.comic`（按请求顺序倒着找，取最后一份能解析的） */
    private fun comicJsonFrom(snap: PicaWeb.Snap, comicId: String): JSONObject? {
        for (i in snap.hits.indices.reversed()) {
            val (url, body) = snap.hits[i]
            if (!url.contains("/comics/$comicId")) continue
            val root = runCatching { JSONObject(body) }.getOrNull() ?: continue
            val comic = root.optJSONObject("data")?.optJSONObject("comic") ?: root.optJSONObject("comic")
            if (comic != null && comic.optString("_id").ifBlank { comic.optString("id") }.isNotBlank()) return comic
        }
        return null
    }

    /** 章节接口 `comics/{id}/eps?page=1` 的响应里取章节表（兼容 `data.eps.docs` / `data.docs` / `data.eps`） */
    private fun epsFrom(snap: PicaWeb.Snap, comicId: String): JSONArray? {
        for (i in snap.hits.indices.reversed()) {
            val (url, body) = snap.hits[i]
            if (!url.contains("/$comicId/eps")) continue
            val root = runCatching { JSONObject(body) }.getOrNull() ?: continue
            val data = root.optJSONObject("data") ?: continue
            PicaWeb.docsOf(data.opt("eps"))?.let { if (it.length() > 0) return it }
            PicaWeb.docsOf(data)?.let { if (it.length() > 0) return it }
        }
        return null
    }

    /** 详情对象里的章节表：兼容 `eps` 为数组或 `eps.docs` 分页结构 */
    private fun episodesOf(comic: JSONObject): JSONArray {
        PicaWeb.docsOf(comic.opt("eps"))?.let { if (it.length() > 0) return it }
        PicaWeb.docsOf(comic.opt("episodes"))?.let { if (it.length() > 0) return it }
        return JSONArray()
    }

    /**
     * `/pages` 接口的一页（哔咔单话图片按 40 张一页下发）。
     * [page] 接口页码、[total] 该话总张数、[urls] 这一页的图片地址。
     */
    private data class PageHit(val page: Int, val total: Int, val urls: List<String>)

    /** 把抄到的全部 `/pages` 响应解析成 [PageHit]，并按接口页码升序（多页合并时顺序才不会乱） */
    private fun pageHits(snap: PicaWeb.Snap): List<PageHit> {
        val out = mutableListOf<PageHit>()
        for ((url, body) in snap.hits) {
            if (!url.contains("/pages")) continue
            val root = runCatching { JSONObject(body) }.getOrNull() ?: continue
            val pages = root.optJSONObject("data")?.optJSONObject("pages") ?: continue
            val docs = PicaWeb.docsOf(pages) ?: continue
            val urls = mutableListOf<String>()
            for (i in 0 until docs.length()) {
                PicaWeb.mediaUrl(docs.optJSONObject(i))?.let { urls.add(it) }
            }
            if (urls.isEmpty()) continue
            out.add(
                PageHit(
                    page = pages.optInt("page", out.size + 1),
                    total = pages.optInt("total", urls.size),
                    urls = urls
                )
            )
        }
        return out.sortedBy { it.page }
    }

    /** 图片是否已经抄全：累计张数 ≥ 接口下发的 total（单话超过 40 张时需要多页合并） */
    private fun pagesComplete(snap: PicaWeb.Snap): Boolean {
        val hits = pageHits(snap)
        if (hits.isEmpty()) return false
        val total = hits.maxOf { it.total }
        if (total <= 0) return true
        return hits.flatMap { it.urls }.distinct().size >= total
    }

    /**
     * 章节图片地址：先读网页自己拉到的 `pages` 响应（按接口页码合并，兼容 40 张一页的分页），
     * 取不到再从阅读页 DOM 里捞渲染出的图。
     */
    private fun imagesFrom(snap: PicaWeb.Snap): List<String> {
        val out = mutableListOf<String>()
        for (hit in pageHits(snap)) {
            for (u in hit.urls) if (!out.contains(u)) out.add(u)
        }
        if (out.isNotEmpty()) return out
        return snap.images.filter { isChapterImage(it) }
    }

    private fun isChapterImage(url: String): Boolean {
        val u = url.lowercase()
        if (u.contains("logo") || u.contains("icon") || u.contains("avatar") || u.contains("qrcode")) return false
        if (u.contains(".svg")) return false
        val path = u.substringBefore('?')
        return listOf(".jpg", ".jpeg", ".png", ".webp", ".gif", ".avif", ".bmp").any { path.endsWith(it) }
    }

    private fun needLogin(snap: PicaWeb.Snap): Boolean {
        // 网页版把登录态放在 localStorage：没有 token 时接口一律 401，抓取必然空手而归，
        // 不必再等满超时（页面上通常已经压着站点自己的登录弹窗）
        if (!snap.loggedIn) return true
        val t = snap.text
        return t.contains("会话已过期") || t.contains("会话过期") || t.contains("请先登录") ||
            t.contains("请重新登录") || t.contains("登录后")
    }

    /** 抄到的响应里是否有鉴权失败（接口 401/403）：网页版的登录态（localStorage 里的 token）失效时会这样 */
    private fun hitAuthFail(snap: PicaWeb.Snap): Boolean = snap.hits.any { (_, body) ->
        body.contains("\"code\":401") || body.contains("\"code\": 401") ||
            body.contains("\"code\":403") || body.contains("\"code\": 403")
    }

    private fun loginExpiredMessage(snap: PicaWeb.Snap? = null): String =
        if (snap != null && !snap.loggedIn)
            "哔咔网页版还没登录：请到「我的 → 图源 → 哔咔漫画」用账号密码登录一次" +
                "（登录页已是本应用原生表单，不需要看站点网页），登录后即可正常取数据"
        else
            "哔咔网页版登录态已失效（接口返回 401）：请到「我的 → 图源 → 哔咔漫画」重新登录，然后再试"

    private fun unavailableMessage(snap: PicaWeb.Snap): String = when {
        !snap.loggedIn -> loginExpiredMessage(snap)
        needLogin(snap) || hitAuthFail(snap) -> loginExpiredMessage(snap)
        snap.text.contains("404") || snap.text.contains("不存在") || snap.text.contains("已下架") ->
            "该作品在哔咔网页版不存在或已下架"
        snap.hits.isEmpty() && snap.images.isEmpty() && snap.text.isBlank() ->
            "页面没有取到任何数据（可能网络不通或站点风控），请稍后重试"
        else ->
            "未能从哔咔网页版取到数据，请稍后重试；若反复失败，可到「我的 → 图源 → 哔咔漫画」确认网页版登录是否有效"
    }
}

