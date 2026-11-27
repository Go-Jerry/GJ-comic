package com.gcomic.app.data.online

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

/**
 * 官方 App 推荐页里封面为横幅大图的分区编号（大图推荐）：
 * index 接口为 95，旧 list 接口为 109，两者都按横幅大图展示。
 */
private val RECOMMEND_WIDE_SECTIONS = setOf(95, 109)

/** 本地追加的实时分区编号（站点运营位用 109~112，这里取 990 避免冲突） */
private const val SECTION_FRESH_UPDATE = 990

/** 官方 App 推荐页「近期必看」分区编号（App 同源接口 recommend/index 的 category_id） */
private const val SECTION_MUST_SEE = 47

/** 实时分区「最近更新」的取样条数 */
private const val RECOMMEND_SECTION_SIZE = 8

/**
 * 再漫画（zaimanhua）图源。
 *
 * - 搜索：`/app/v1/search/index`（errno + data.list，支持 page/size 分页）
 * - 详情：`/api/v1/comic1/comic/detail`（data.comicInfo，含 chapterList 分组）
 * - 章节图片：`/api/v1/comic1/chapter/detail`（data.chapterInfo.page_url 为图片直链数组）
 * - 推荐页：`/app/v1/comic/recommend/index`（官方 App 推荐页同源接口，运营位实时维护，返回分区与条目）
 * - 分类页：`/app/v1/comic/filter/category`（分类入口）、`/app/v1/comic/filter/classify`（筛选维度）、
 *   `/app/v1/comic/filter/list`（筛选结果，主题 / 地域 / 进度 / 读者群可组合）
 *
 * 以上接口均无需登录与签名，仅 comic_id 为必填，故阅读前需知道漫画的数字 id（详情接口获取后缓存）。
 */
class ZaimanhuaSource(
    override val id: String = "zaimanhua",
    override val name: String = "再漫画",
    customBase: String? = null
) : ComicSource {

    /** 站点线路：导入图源时可自定义域名 */
    private val BASE: String =
        customBase?.trim()?.trimEnd('/')?.takeIf { it.isNotEmpty() } ?: "https://manhua.zaimanhua.com"

    private val UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/120 Safari/537.36"

    private val headers = mapOf("User-Agent" to UA, "Referer" to "$BASE/")

    /**
     * 官方 App 同源接口（v4api）：`/app/v1/comic/detail/{comicId}`、
     * `/app/v1/comic/chapter/{comicId}/{chapterId}`，返回结构与网页版 comic1 的 chapterList / page_url 一致，
     * 差别是全部按**数字 id** 定位。未登录即可读取大部分作品；已登录时可见范围与官方 App 对齐，
     * 故作为网页接口之后的补充通道（部分作品只在其中一侧有数据）。
     */
    private val v4Base: String = "https://v4api.zaimanhua.com"

    override val imageHeaders: Map<String, String> = mapOf("User-Agent" to UA, "Referer" to "$BASE/")

    override fun matchesImageHost(url: String): Boolean = url.contains("zaimanhua", true)

    /** 单页 15 条，与站点搜索结果密度保持一致 */
    override val pageSize: Int = 15

    // ------------------------------------------------ 推荐 / 分类页（照搬官方 App 同源接口）

    /**
     * 实时联网：推荐 / 分类页要求每次进入都回源，故这两类请求显式带 no-cache，
     * 不使用本地已缓存的响应快照（OkHttp 会与站点协商,服务端有新数据即返回新数据）。
     */
    private val freshHeaders: Map<String, String> =
        headers + mapOf("Cache-Control" to "no-cache", "Pragma" to "no-cache")

    /**
     * 推荐页：官方 App 推荐页所用的 `/app/v1/comic/recommend/index`。
     *
     * 实测结论（与官方 App 逐个分区比对得出）：
     * - `index` 是 App 推荐页真正在用的接口，运营位实时维护，含大图推荐(95) / 近期必看(47) /
     *   火热专题(48) / 国漫也精彩(52) / 美漫大事件(53) / 热门连载(54) / 猜你喜欢(45) / 最新上架(56)；
     *   实测「近期必看」返回的是站点当前在推的作品，与 App 一致；
     * - 旧的 `recommend/list` 接口返回的是同一套运营位的**旧快照**（近期必看等条目停在多天前），
     *   1.4.7 之前误用了它，导致「近期必看」长期陈旧，故改为 index 优先、list 仅作兜底。
     *
     * 另在运营位之后追加一个实时分区「最近更新」（`/app/v1/comic/filter/list` 按更新时间倒序），
     * 保证下拉刷新后一定能看到真正变化的新内容。
     */
    override suspend fun recommendSections(): List<RecommendSection> {
        // index 优先：App 推荐页同源，运营位实时
        val indexed = runCatching {
            parseRecommendSections(JSONArray(Http.getText("$BASE/app/v1/comic/recommend/index", freshHeaders)))
        }.getOrNull().orEmpty()

        val sections = indexed.toMutableList()
        if (sections.isEmpty()) {
            // index 不可用时退回 list（同一份运营位结构，内容可能偏旧，但保证页面不至于空）
            runCatching {
                parseRecommendSections(JSONArray(Http.getText("$BASE/app/v1/comic/recommend/list", freshHeaders)))
            }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { sections.addAll(it) }
        }

        // 实时分区「最近更新」：站点列表接口默认按更新时间倒序，新章节一发布这里就会变
        liveItems(page = 1)?.let { items ->
            val live = RecommendSection(id = SECTION_FRESH_UPDATE, title = "最近更新", items = items)
            // 有运营位时插在「大图推荐」之后，没有则直接放首位
            val at = if (sections.isEmpty()) 0 else 1.coerceAtMost(sections.size)
            sections.add(at, live)
        }
        return sections
    }

    /**
     * 推荐页单个分区「换一批」——只对「近期必看」（[SECTION_MUST_SEE]）开放，其余分区不显示按钮。
     *
     * 站点侧没有「某个运营位的更多内容」接口（`recommend/more` 实测无论怎么传参都返回 errno=1，
     * POST 直接 404；`recommend/index?page=2` 的「近期必看」也恒为同样 3 条），
     * 故换批取的是站点「近期」这一语义下的真实数据：`/app/v1/comic/filter/list`
     * （按更新时间倒序的真实漫画列表）按批次向后取第 batch+1 页，条数与原分区一致，
     * 并剔除当前已展示的条目。内容确实会变，且不是本地打乱列表。
     */
    override suspend fun recommendSectionNext(section: RecommendSection, batch: Int): RecommendSection? {
        // 其余分区不支持换批：界面本就不显示按钮，这里返回 null 兜底
        if (section.id != SECTION_MUST_SEE) return null
        val shown = section.items.map { it.id }.toSet()
        val page = batch.coerceAtLeast(1) + 1
        val items = siteListItems(page, section.items.size) ?: return null
        val fresh = items.filterNot { it.id in shown }
        return section.copy(items = fresh.ifEmpty { items })
    }

    /** 解析 `recommend/index`（或 `list`）返回的分区数组；非漫画条目（专题 / 图集 / 公告）不计入 */
    private fun parseRecommendSections(arr: JSONArray): List<RecommendSection> =
        (0 until arr.length()).mapNotNull { i ->
            val section = arr.optJSONObject(i) ?: return@mapNotNull null
            val raw = section.optJSONArray("data") ?: JSONArray()
            val items = (0 until raw.length()).mapNotNull { j ->
                val o = raw.optJSONObject(j) ?: return@mapNotNull null
                // 运营位里混有专题 / 图集 / 公告等条目（type != 1，obj_id 为专题编号），
                // 点开无法进入漫画详情，故只保留真正的漫画条目
                val objId = o.optString("obj_id", "").trim()
                if (o.optInt("type", 0) != 1 || objId.toIntOrNull() == null) return@mapNotNull null
                RecommendItem(
                    id = objId,
                    title = o.optString("title", "").trim().ifBlank { "未命名" },
                    subtitle = o.optString("sub_title", "").trim()
                        .ifBlank { o.optString("authors", "").trim() },
                    cover = o.optString("cover", "").trim()
                )
            }
            val id = section.optInt("category_id", 0)
            RecommendSection(
                id = id,
                title = section.optString("title", "").trim(),
                banner = section.optString("pic", "").trim(),
                // 「大图推荐」的封面是 750×480 横幅图，其余分区封面是 270×360 竖版
                wide = id in RECOMMEND_WIDE_SECTIONS,
                // 「换一批」只保留在「近期必看」分区，其余分区不显示按钮
                swappable = id == SECTION_MUST_SEE,
                items = items
            )
        }.filter { it.title.isNotEmpty() && it.items.isNotEmpty() }

    /** 实时分区「最近更新」的取数：`/app/v1/comic/filter/list` 第 [page] 页（按更新时间倒序） */
    private suspend fun liveItems(page: Int): List<RecommendItem>? = runCatching {
        val json = JSONObject(
            Http.getText(
                "$BASE/app/v1/comic/filter/list?page=${page.coerceAtLeast(1)}&size=$RECOMMEND_SECTION_SIZE",
                freshHeaders
            )
        )
        val list = json.optJSONObject("data")?.optJSONArray("comicList") ?: JSONArray()
        (0 until list.length()).mapNotNull { k ->
            val o = list.optJSONObject(k) ?: return@mapNotNull null
            val py = o.optString("comic_py", "").trim()
            if (py.isEmpty()) return@mapNotNull null
            RecommendItem(
                // filter/list 直接给 comic_py，已是详情页标识，无需再换算
                id = py,
                title = o.optString("name", "").trim().ifBlank { "未命名" },
                subtitle = o.optString("last_update_chapter_name", "").trim()
                    .ifBlank { o.optString("authors", "").trim() },
                cover = o.optString("cover", "").trim()
            )
        }
    }.getOrNull()?.takeIf { it.isNotEmpty() }

    /** 换批取数：站点列表接口第 [page] 页，条数与原分区一致（[sizeHint]，最少 3 条） */
    private suspend fun siteListItems(page: Int, sizeHint: Int): List<RecommendItem>? = runCatching {
        val size = sizeHint.coerceIn(3, RECOMMEND_SECTION_SIZE)
        val json = JSONObject(
            Http.getText("$BASE/app/v1/comic/filter/list?page=${page.coerceAtLeast(1)}&size=$size", freshHeaders)
        )
        if (json.optInt("errno", -1) != 0) return@runCatching null
        val list = json.optJSONObject("data")?.optJSONArray("comicList") ?: JSONArray()
        (0 until list.length()).mapNotNull { k ->
            val o = list.optJSONObject(k) ?: return@mapNotNull null
            val py = o.optString("comic_py", "").trim()
            if (py.isEmpty()) return@mapNotNull null
            RecommendItem(
                id = py,
                title = o.optString("name", "").trim().ifBlank { "未命名" },
                subtitle = o.optString("last_update_chapter_name", "").trim()
                    .ifBlank { o.optString("authors", "").trim() },
                cover = o.optString("cover", "").trim()
            )
        }
    }.getOrNull()?.takeIf { it.isNotEmpty() }

    /** 分类页筛选维度：`/app/v1/comic/filter/classify` → 题材 / 读者群 / 进度 / 地域四组标签 */
    override suspend fun filterGroups(): List<FilterGroup> {
        val json = JSONObject(Http.getText("$BASE/app/v1/comic/filter/classify", freshHeaders))
        if (json.optInt("errno", -1) != 0) return emptyList()
        val arr = json.optJSONObject("data")?.optJSONArray("classifyList") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val group = arr.optJSONObject(i) ?: return@mapNotNull null
            val raw = group.optJSONArray("list") ?: JSONArray()
            val tags = (0 until raw.length()).mapNotNull { j ->
                val t = raw.optJSONObject(j) ?: return@mapNotNull null
                FilterTag(t.optInt("tagId", 0), t.optString("tagName", "").trim())
            // 接口在每个维度首位返回 tagId=0 的「全部」，界面自己会补一个「全部」按钮，这里过滤掉避免重复
            }.filter { it.name.isNotEmpty() && it.id > 0 }
            FilterGroup(
                id = group.optInt("id", 0),
                title = group.optString("title", "").trim(),
                tags = tags
            )
        }.filter { it.title.isNotEmpty() && it.tags.isNotEmpty() }
    }

    /**
     * 分类页分类入口图块：`/app/v1/comic/filter/category?source=1`。
     * 返回带封面的分类条目，[CategoryEntry.tagGroup] 即所属筛选维度
     * （1 题材 / 4 地域 / 5 进度 / 6 读者群），点击即按该维度筛选。
     */
    override suspend fun categoryEntries(): List<CategoryEntry> {
        val json = JSONObject(Http.getText("$BASE/app/v1/comic/filter/category?source=1", freshHeaders))
        if (json.optInt("errno", -1) != 0) return emptyList()
        val arr = json.optJSONObject("data")?.optJSONArray("cateList") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val title = o.optString("title", "").trim()
            if (title.isEmpty()) return@mapNotNull null
            CategoryEntry(
                tagGroup = o.optInt("tagType", 0),
                tagId = o.optInt("tagId", 0),
                title = title,
                cover = o.optString("cover", "").trim()
            )
        }
    }

    /** 分类页结果列表：`/app/v1/comic/filter/list`，各维度可组合（0 表示不限） */
    override suspend fun filterList(query: FilterQuery, page: Int, size: Int): FilterPage {
        val url = StringBuilder("$BASE/app/v1/comic/filter/list")
            .append("?page=").append(page.coerceAtLeast(1))
            .append("&size=").append(size.coerceAtLeast(1))
        if (query.theme > 0) url.append("&theme=").append(query.theme)
        if (query.zone > 0) url.append("&zone=").append(query.zone)
        if (query.status > 0) url.append("&status=").append(query.status)
        if (query.cate > 0) url.append("&cate=").append(query.cate)

        val json = JSONObject(Http.getText(url.toString(), freshHeaders))
        val errno = json.optInt("errno", -1)
        if (errno != 0) throw SourceException("分类接口异常（errno=$errno）")
        val data = json.optJSONObject("data") ?: return FilterPage()
        val arr = data.optJSONArray("comicList") ?: JSONArray()
        val comics = (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val pathWord = o.optString("comic_py", "").trim()
            if (pathWord.isEmpty()) return@mapNotNull null
            OnlineComic(
                sourceId = id,
                pathWord = pathWord,
                title = o.optString("name", "").trim().ifBlank { "未命名" },
                author = o.optString("authors", "").trim(),
                cover = o.optString("cover", "").trim(),
                theme = o.optString("types", "").trim().replace("/", "·"),
                status = o.optString("status", "").trim(),
                updated = o.optString("last_update_chapter_name", "").trim()
            ).also { rememberTitle(pathWord, it.title) }
        }
        return FilterPage(comics, data.optInt("totalNum", 0))
    }

    /**
     * 换算详情标识：推荐页条目只带数字 obj_id，需经 comic2 接口换成 comic_py
     * （与搜索 / 收藏同一标识）；入参已是 comic_py 时原样返回。
     */
    override suspend fun resolvePathWord(rawId: String): String? {
        val raw = rawId.trim()
        if (raw.isEmpty()) return null
        val numeric = raw.toIntOrNull()
        if (numeric == null || numeric <= 0) return raw
        synchronized(idLock) { pyCache[numeric] }?.let { return it }
        val json = JSONObject(Http.getText("$BASE/api/v1/comic2/comic/detail?id=$numeric", headers))
        if (json.optInt("errno", -1) != 0) return null
        val py = json.optJSONObject("data")?.optJSONObject("comicInfo")
            ?.optString("comicPy", "").orEmpty().trim()
        if (py.isEmpty()) return null
        synchronized(idLock) {
            if (pyCache.size >= ID_CACHE_MAX) pyCache.clear()
            pyCache[numeric] = py
        }
        return py
    }

    // ---------------------------------------------------------------- 漫画 id 缓存

    private val ID_CACHE_MAX = 200
    private val idLock = Any()
    private val idCache = LinkedHashMap<String, Int>()

    /** 数字 id（推荐页 obj_id）→ comic_py 的换算缓存 */
    private val pyCache = LinkedHashMap<Int, String>()

    /** comic_py → 作品名缓存：详情接口失效时用作品名回站内重搜纠错 */
    private val titleCache = LinkedHashMap<String, String>()

    private fun rememberTitle(pathWord: String, title: String) {
        if (pathWord.isBlank() || title.isBlank()) return
        synchronized(idLock) {
            if (titleCache.size >= ID_CACHE_MAX * 2) titleCache.clear()
            titleCache[pathWord] = title
        }
    }

    private fun rememberId(pathWord: String, id: Int) {
        if (id <= 0) return
        synchronized(idLock) {
            if (idCache.size >= ID_CACHE_MAX) idCache.clear()
            idCache[pathWord] = id
        }
    }

    private fun cachedId(pathWord: String): Int? = synchronized(idLock) { idCache[pathWord] }

    // ---------------------------------------------------------------- 接口实现

    override suspend fun search(keyword: String, offset: Int): List<OnlineComic> {
        val q = URLEncoder.encode(keyword, "UTF-8")
        val page = offset / pageSize + 1
        val json = JSONObject(
            Http.getText("$BASE/app/v1/search/index?keyword=$q&source=0&page=$page&size=$pageSize", headers)
        )
        val errno = json.optInt("errno", -1)
        if (errno != 0) throw SourceException("搜索接口异常（errno=$errno）")
        val list = json.optJSONObject("data")?.optJSONArray("list") ?: return emptyList()
        return (0 until list.length()).mapNotNull { i ->
            val o = list.optJSONObject(i) ?: return@mapNotNull null
            val pathWord = o.optString("comic_py", "").trim()
            if (pathWord.isEmpty()) return@mapNotNull null
            OnlineComic(
                sourceId = id,
                pathWord = pathWord,
                title = o.optString("title", "").trim().ifBlank { "未命名" },
                author = o.optString("authors", "").trim(),
                cover = o.optString("cover", "").trim(),
                theme = o.optString("types", "").trim().replace("/", "·"),
                status = o.optString("status", "").trim(),
                updated = o.optString(
                    "last_update_chapter_name",
                    o.optString("last_name", "")
                ).trim()
            ).also {
                rememberTitle(pathWord, it.title)
                // 搜索记录里的 `id` 是站内数字主键：v4api（官方 App 同源）通道全靠它定位，
                // 网页版详情接口对某些作品会返回「不存在」，此时这里是唯一的 id 来源。
                rememberId(pathWord, o.optInt("id", 0))
            }
        }
    }

    override suspend fun detail(pathWord: String): OnlineComicDetail {
        val comic = loadComic(pathWord)
        val groups = mutableListOf<OnlineGroup>()
        val chapterList = comic.chapterList
        for (i in 0 until (chapterList?.length() ?: 0)) {
            val group = chapterList!!.optJSONObject(i) ?: continue
            groups.add(
                OnlineGroup(
                    name = group.optString("title", "").trim().ifBlank { "正文" },
                    pathWord = i.toString(),
                    count = group.optJSONArray("data")?.length() ?: 0
                )
            )
        }
        if (groups.isEmpty()) {
            // 站点标记 canRead=false、且 comic1 / comic2 / v4api 三条通道都拿不到章节
            // （如《无用王子西行记》id=74848、《三组青梅》）：详情页能打开、封面简介都在，章节区是空的。
            // 此前这里写过「只对官方 App 开放 / 登录也不会解锁」一类说明，表述不准确，已按要求删除；
            // 现在只给一句中性的现状说明，并把出路指向跨源检索。
            val notice = if (!comic.canRead) {
                ""
            } else {
                "该作品在再漫画暂无公开章节，点「在其它图源找这部漫画」可在其它图源阅读。"
            }
            return OnlineComicDetail(comic.comic, emptyList(), notice)
        }
        return OnlineComicDetail(comic.comic, groups)
    }

    override suspend fun chapters(comic: OnlineComic, group: OnlineGroup): List<OnlineChapter> {
        val loaded = loadComic(comic.pathWord)
        val index = group.pathWord.toIntOrNull() ?: 0
        val list = loaded.chapterList?.optJSONObject(index)?.optJSONArray("data") ?: return emptyList()
        val raw = (0 until list.length()).mapNotNull { i ->
            val o = list.optJSONObject(i) ?: return@mapNotNull null
            val cid = o.optString("chapter_id", "").trim()
            if (cid.isEmpty()) return@mapNotNull null
            RawChapter(cid, o.optString("chapter_title", "").trim().ifBlank { "未命名" }, o.optInt("chapter_order", -1))
        }
        // 接口按最新在前返回：有 chapter_order 时按序号升序（第 1 话在前），否则整体反转
        val ordered = if (raw.isNotEmpty() && raw.all { it.order >= 0 }) {
            raw.sortedBy { it.order }
        } else {
            raw.reversed()
        }
        return ordered.map { OnlineChapter(it.uuid, it.name, comic.pathWord) }
    }

    override suspend fun pages(chapter: OnlineChapter): ChapterPages {
        val comicId = cachedId(chapter.comicPathWord) ?: loadComic(chapter.comicPathWord).id
        // 站点有两套图片接口（comic1 旧库带签名 / comic2 新库不带签名），
        // 不同作品只在其中一套里有图，故两套都试一遍，都拿不到才判定为受限章节。
        for (lib in listOf("comic1", "comic2")) {
            val arr = runCatching {
                val json = JSONObject(
                    Http.getText(
                        "$BASE/api/v1/$lib/chapter/detail?comic_id=$comicId&chapter_id=${chapter.uuid}",
                        headers
                    )
                )
                val errno = json.optInt("errno", -1)
                if (errno != 0) throw SourceException("errno=$errno")
                json.optJSONObject("data")?.optJSONObject("chapterInfo")?.optJSONArray("page_url")
            }.getOrNull()
            val urls = (0 until (arr?.length() ?: 0)).mapNotNull { i ->
                arr?.optString(i, "")?.trim()?.takeIf { it.isNotEmpty() }
            }
            if (urls.isNotEmpty()) return ChapterPages(urls)
        }
        // 第三条通道：v4api（官方 App 同源）`/app/v1/comic/chapter/{comicId}/{chapterId}`，
        // 返回 data.data.page_url。部分章节只在这条线上有图（网页两套库给空 page_url）。
        runCatching {
            val json = JSONObject(
                Http.getText("$v4Base/app/v1/comic/chapter/$comicId/${chapter.uuid}", headers)
            )
            if (json.optInt("errno", -1) != 0) throw SourceException("v4api 无此章节")
            json.optJSONObject("data")?.optJSONObject("data")?.optJSONArray("page_url")
        }.getOrNull()?.let { arr ->
            val urls = (0 until arr.length()).mapNotNull { i ->
                arr.optString(i, "").trim().takeIf { it.isNotEmpty() }
            }
            if (urls.isNotEmpty()) return ChapterPages(urls)
        }
        return ChapterPages(
            emptyList(),
            locked = true,
            // 具体原因不由本图源臆测（此前「需在再漫画 App 内阅读」的表述不准确，已按要求删除）
            message = ""
        )
    }

    // ---------------------------------------------------------------- 详情接口封装

    private data class RawChapter(val uuid: String, val name: String, val order: Int)

    private class LoadedComic(
        val id: Int,
        val comic: OnlineComic,
        val chapterList: org.json.JSONArray?,
        /**
         * 站点对该作品的可读标记：`comicInfo.canRead`。
         * 为 false 时站点只允许在再漫画官方 App 内阅读（页面会显示「仅限APP内阅读」），
         * 网页 / 接口端返回的 chapterList 为空、章节接口报错，属站方限制而非解析失败。
         */
        val canRead: Boolean = true
    )

    /**
     * 详情加载：站点同时存在 `comic1`（旧库，字段最全）与 `comic2`（新库，字段以 tag 列表返回）两套详情接口，
     * 两套库收录的作品集合并不完全一致——只查 comic1 会把 comic2 已收录的作品误判成「不可用」。
     * 故按 comic1 → comic2 → comic2(id) → 书名重搜纠错 的顺序逐级兜底，
     * 只有全部通道都拿不到才抛错，避免误报。
     */
    private suspend fun loadComic(pathWord: String): LoadedComic {
        // 归一化：纯数字 id（推荐页条目编号 / 站内链接形态）统一换算成 comic_py，
        // 保证与搜索 / 收藏使用同一标识（sourceId + comic_py）
        val raw = pathWord.trim()
        val numeric = raw.toIntOrNull()
        val key = if (numeric != null) resolvePathWord(raw) ?: raw else raw

        // 通道 1：comic1（旧库）。注意：命中但 canRead=false 且章节为空时不能就此定论——
        // comic2 新库对同一作品未必也是同一个限制，故继续往下试，避免把「另一个库能看」
        // 的作品误判成「整站都不能看」。
        val viaComic1 = requestComic1(key)
        if (viaComic1 != null && isReadable(viaComic1)) return viaComic1
        // 通道 2：comic2（新库，comic_py 定位）
        val viaComic2 = requestComic2(key, null)
        if (viaComic2 != null && isReadable(viaComic2)) return viaComic2
        // 通道 3：comic2（新库，数字 id 定位）——数字标识换算失败时的兜底
        if (numeric != null && numeric > 0) {
            requestComic2(null, numeric)?.let { if (isReadable(it)) return it }
        }
        // 通道 4：v4api（再漫画官方 App 真正在用的接口）。
        // 网页版的两套库与 App 的出口并不完全一致：部分作品网页接口报「不存在」，
        // 但 App 同源接口能正常返回章节；反过来也有只挂在网页库上的作品，故两路都要试。
        v4IdFor(key)?.let { id -> requestV4(id)?.let { if (isReadable(it)) return it } }
        // 通道 5：用作品名回站内重搜，命中同作品的另一条可用记录时改用其标识
        correctedByTitle(key)?.let { if (isReadable(it)) return it }

        // 所有通道都没拿到可读章节时，若有详情（只是 canRead=false）就把详情返回，
        // 由 detail() 展示「仅限 App 内阅读」的说明，而不是抛一个看不出原因的错。
        viaComic2?.let { return it }
        viaComic1?.let { return it }

        val detailMsg = lastError.ifBlank { "站点未返回该作品" }
        throw SourceException("该漫画在再漫画暂无可读章节（$detailMsg），可换其他图源搜索")
    }

    /** 该库返回的详情是否真的带得动章节（canRead 且至少有一个章节组） */
    private fun isReadable(loaded: LoadedComic): Boolean =
        loaded.canRead && (loaded.chapterList?.length() ?: 0) > 0

    /** 最近一次详情请求的站点返回说明，用于失败提示 */
    private var lastError: String = ""

    /** comic1 详情（旧库）：失败返回 null */
    private suspend fun requestComic1(key: String): LoadedComic? = runCatching {
        val json = JSONObject(
            Http.getText(
                "$BASE/api/v1/comic1/comic/detail?comic_py=${URLEncoder.encode(key, "UTF-8")}",
                headers
            )
        )
        val errno = json.optInt("errno", -1)
        if (errno != 0) {
            lastError = json.optString("errmsg", "").trim().ifBlank { "errno=$errno" }
            return@runCatching null
        }
        val ci = json.optJSONObject("data")?.optJSONObject("comicInfo") ?: return@runCatching null
        val comicId = ci.optInt("id", 0)
        rememberId(key, comicId)
        val author = ci.optJSONObject("authorInfo")?.optString("authorName", "").orEmpty().trim()
        val comic = OnlineComic(
            sourceId = id,
            pathWord = key,
            title = ci.optString("title", "").trim().ifBlank { "未命名" },
            author = author,
            cover = ci.optString("cover", "").trim(),
            theme = ci.optString("types", "").trim().replace("/", "·"),
            brief = ci.optString("description", "").trim(),
            status = ci.optString("status", "").trim(),
            updated = ci.optString("lastUpdateChapterName", "").trim()
        )
        rememberTitle(key, comic.title)
        LoadedComic(comicId, comic, ci.optJSONArray("chapterList"), ci.optBoolean("canRead", true))
    }.getOrNull()

    /**
     * comic2 详情（新库）：[key] 与 [numeric] 二者取其一，后者为 `id` 定位。
     * 该接口把作者 / 状态 / 题材拆成 tag 列表返回，需自行拼装成展示字段。
     */
    private suspend fun requestComic2(key: String?, numeric: Int?): LoadedComic? = runCatching {
        val query = when {
            !key.isNullOrBlank() -> "comic_py=${URLEncoder.encode(key, "UTF-8")}"
            numeric != null && numeric > 0 -> "id=$numeric"
            else -> return@runCatching null
        }
        val json = JSONObject(Http.getText("$BASE/api/v1/comic2/comic/detail?$query", headers))
        val errno = json.optInt("errno", -1)
        if (errno != 0) {
            if (lastError.isBlank()) lastError = json.optString("errmsg", "").trim().ifBlank { "errno=$errno" }
            return@runCatching null
        }
        val ci = json.optJSONObject("data")?.optJSONObject("comicInfo") ?: return@runCatching null
        val comicPy = ci.optString("comicPy", "").trim().ifBlank { key.orEmpty() }
        if (comicPy.isBlank()) return@runCatching null
        val comicId = ci.optInt("id", 0)
        rememberId(comicPy, comicId)
        val author = tagNames(ci.optJSONArray("authorsTagList")).ifBlank {
            ci.optString("authors", "").trim()
        }
        val comic = OnlineComic(
            sourceId = id,
            pathWord = comicPy,
            title = ci.optString("title", "").trim().ifBlank { "未命名" },
            author = author,
            cover = ci.optString("cover", "").trim(),
            theme = tagNames(ci.optJSONArray("themeTagList")).ifBlank {
                ci.optString("types", "").trim().replace("/", "·")
            },
            brief = ci.optString("description", "").trim(),
            status = tagNames(ci.optJSONArray("statusTagList")).ifBlank {
                ci.optString("status", "").trim()
            },
            updated = ci.optString("lastUpdateChapterName", "").trim()
        )
        rememberTitle(comicPy, comic.title)
        LoadedComic(comicId, comic, ci.optJSONArray("chapterList"), ci.optBoolean("canRead", true))
    }.getOrNull()

    /**
     * 为 v4api 通道定位数字 id：优先用缓存（搜索 / 详情接口记下的），
     * 其次把入参当数字主键，最后用已缓存的作品名回站内重搜一次取同 `comic_py` 记录的 `id`。
     * 这部作品在网页详情接口里报「不存在」时，搜索记录里的 id 是唯一能拿到手的定位符。
     */
    private suspend fun v4IdFor(key: String): Int? {
        cachedId(key)?.takeIf { it > 0 }?.let { return it }
        key.toIntOrNull()?.takeIf { it > 0 }?.let { return it }
        val title = synchronized(idLock) { titleCache[key] } ?: return null
        val hit = runCatching { search(title, 0) }.getOrNull().orEmpty()
            .firstOrNull { it.pathWord == key } ?: return null
        return cachedId(hit.pathWord)?.takeIf { it > 0 }
    }

    /**
     * v4api 详情（再漫画官方 App 同源）：`/app/v1/comic/detail/{comicId}`。
     *
     * 返回体多包一层 `data.data`，章节结构与网页版 `comicInfo.chapterList` 一致
     * （`[{title, data:[{chapter_id, chapter_title, chapter_order, is_fee, canRead}]}]`），
     * 故 [detail] / [chapters] 的解析逻辑可原样复用。登录态由 CookieJar 自动带上，
     * 未登录时站点只下发公开作品。
     */
    private suspend fun requestV4(comicId: Int): LoadedComic? = runCatching {
        if (comicId <= 0) return@runCatching null
        val json = JSONObject(Http.getText("$v4Base/app/v1/comic/detail/$comicId", headers))
        val errno = json.optInt("errno", -1)
        if (errno != 0) {
            if (lastError.isBlank()) lastError = json.optString("errmsg", "").trim().ifBlank { "errno=$errno" }
            return@runCatching null
        }
        val ci = json.optJSONObject("data")?.optJSONObject("data") ?: return@runCatching null
        val comicPy = ci.optString("comic_py", "").trim()
        val comic = OnlineComic(
            sourceId = id,
            pathWord = comicPy.ifBlank { comicId.toString() },
            title = ci.optString("title", "").trim().ifBlank { "未命名" },
            // 该接口的 authors / types / status 是字符串数组，与 comic2 的 tag 对象列表不同
            author = stringArray(ci.optJSONArray("authors")),
            cover = ci.optString("cover", "").trim(),
            theme = stringArray(ci.optJSONArray("types")).replace(",", "·"),
            brief = ci.optString("description", "").trim(),
            status = stringArray(ci.optJSONArray("status")).replace(",", "·"),
            updated = ci.optString("last_update_chapter_name", "").trim()
        )
        rememberId(comic.pathWord, comicId)
        rememberTitle(comic.pathWord, comic.title)
        LoadedComic(comicId, comic, ci.optJSONArray("chapters"), ci.optBoolean("canRead", true))
    }.getOrNull()

    /** 字符串数组（`["冒险","奇幻"]`）拼成逗号串 */
    private fun stringArray(arr: JSONArray?): String {
        if (arr == null || arr.length() == 0) return ""
        return (0 until arr.length()).mapNotNull { i ->
            arr.optString(i, "").trim().takeIf { it.isNotEmpty() }
        }.joinToString(",")
    }

    /** tag 列表（`[{tagName:...}]`）拼成展示串 */
    private fun tagNames(arr: JSONArray?): String {
        if (arr == null || arr.length() == 0) return ""
        return (0 until arr.length()).mapNotNull { i ->
            arr.optJSONObject(i)?.optString("tagName", "")?.trim()?.takeIf { it.isNotEmpty() }
        }.joinToString("·")
    }

    /**
     * 书名纠错：部分作品的旧 comic_py 在站点改版后失效（详情接口报「漫画不存在或已被删除」），
     * 但站内仍有同名可读记录。用已缓存的作品名重搜，命中标题一致且能解析出章节的候选时改用其标识。
     */
    private suspend fun correctedByTitle(key: String): LoadedComic? {
        val title = synchronized(idLock) { titleCache[key] } ?: return null
        val candidates = runCatching { search(title, 0) }.getOrNull().orEmpty()
        if (candidates.isEmpty()) return null
        val target = normalizeTitle(title)
        for (c in candidates) {
            if (c.pathWord == key || c.pathWord.isBlank()) continue
            if (normalizeTitle(c.title) != target) continue
            val hit = requestComic1(c.pathWord) ?: requestComic2(c.pathWord, null) ?: continue
            if ((hit.chapterList?.length() ?: 0) > 0) return hit
        }
        return null
    }

    /** 标题归一化：去掉空白与常见标点，便于同名判定 */
    private fun normalizeTitle(raw: String): String =
        raw.lowercase().replace(Regex("[\\s\\p{Punct}·~！？，。、—…《》「」『』（）()【】\\[\\]]"), "")

    // ---------------------------------------------------------------- 评论（再漫画站内评论接口）

    /** 评论接口域名：站点评论走 v4api 线路 */
    private val commentBase: String = BASE.replace("//manhua.", "//v4api.")

    /**
     * 漫画数字 id（评论接口用 `objId` 定位）。
     * 入参为 comic_py 或数字 id 均可；已缓存的直接复用，未缓存的先请求一次详情接口换算。
     */
    suspend fun numericId(pathWord: String): Int {
        cachedId(pathWord)?.let { return it }
        loadComic(pathWord)
        return cachedId(pathWord) ?: throw SourceException("无法定位该漫画的评论")
    }

    /**
     * 评论列表（公开数据，未登录也可读取）。
     *
     * 站点接口：`GET {commentBase}/app/v1/comment/list`，必填 `objId`（漫画数字 id）、
     * `type=4`（漫画评论）、`page`、`size`、`sortBy`（1=最新、2=最热）、`top_status`、`is_goods`。
     * 返回中 `commentIdList` 与 `commentList` 配合使用：id 列表决定顺序，map 里取具体评论。
     */
    suspend fun commentList(pathWord: String, page: Int, size: Int, sortBy: Int): CommentPage {
        val comicId = numericId(pathWord)
        val url = "$commentBase/app/v1/comment/list?objId=$comicId&type=4&page=$page&size=$size" +
            "&sortBy=$sortBy&top_status=0&is_goods=0"
        return parseCommentPage(Http.getText(url, headers))
    }

    /** 解析评论列表响应（纯函数，便于单测） */
    internal fun parseCommentPage(raw: String): CommentPage {
        val json = JSONObject(raw)
        val errno = json.optInt("errno", -1)
        if (errno != 0) throw SourceException("评论加载失败（errno=$errno）")
        val data = json.optJSONObject("data") ?: return CommentPage()
        val map = data.optJSONObject("commentList") ?: JSONObject()
        val ids = data.optJSONArray("commentIdList") ?: JSONArray()
        val result = mutableListOf<OnlineComment>()
        for (i in 0 until ids.length()) {
            // 键可能是单条 id，也可能是「父id,子id,...」的回复链，取逗号前的主评论
            val key = ids.optString(i, "").substringBefore(',')
            if (key.isBlank()) continue
            val o = map.optJSONObject(key) ?: continue
            val content = o.optString("content", "")
            if (content.isBlank()) continue
            result.add(
                OnlineComment(
                    id = o.optLong("id", 0L),
                    nickname = o.optString("nickname", "").trim().ifBlank { "匿名用户" },
                    avatar = o.optString("photo", "").trim(),
                    content = content,
                    likeCount = o.optInt("like_amount", 0),
                    replyCount = o.optInt("reply_amount", 0),
                    timeSeconds = o.optLong("create_time", 0L),
                    replyToNickname = o.optString("to_nickname", "").trim()
                )
            )
        }
        return CommentPage(result, data.optInt("total", 0))
    }

    /**
     * 发表评论（必须已登录）。
     *
     * 站点接口：`POST {commentBase}/app/v1/comment/create`，JSON body 含
     * `obj_id`（漫画数字 id）、`content`、`to_comment_id`（0 表示直接评论漫画）、`type=4`、`mentions`；
     * 请求头需 `Authorization: Bearer <token>`（站点登录态 Cookie 中的 token）、`X-Client-ID`（站点下发）。
     * 未登录时站点返回 `errno=99 请先登录`。
     */
    suspend fun postComment(
        pathWord: String,
        content: String,
        token: String,
        clientId: String,
        toCommentId: Long = 0L
    ) {
        val comicId = numericId(pathWord)
        val body = JSONObject().apply {
            put("obj_id", comicId)
            put("content", content)
            put("to_comment_id", toCommentId)
            put("type", 4)
            put("mentions", JSONArray())
        }.toString()
        val postHeaders = headers + mapOf(
            "Authorization" to "Bearer $token",
            "X-Client-ID" to clientId,
            "Platform" to "pc",
            "Origin" to BASE
        )
        val resp = JSONObject(
            Http.postJson("$commentBase/app/v1/comment/create", body, postHeaders)
        )
        val errno = resp.optInt("errno", -1)
        if (errno == 0) return
        val message = resp.optString("errmsg", "").trim()
        throw SourceException(
            when {
                errno == 99 -> "登录已失效，请重新登录后再发表评论"
                message.isNotBlank() -> message
                else -> "评论发送失败（errno=$errno）"
            }
        )
    }
}
