package com.gcomic.app.data.online

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream

/**
 * 如漫画（rumanhua）图源。
 *
 * 站点是服务端渲染的 PHP 站，阅读链路有两处限制，均已实测解决：
 * - 检索接口只接受 POST 表单：`POST /s`，参数 `k`（因此依赖 [Http.postForm]）；
 * - 章节页不给明文图片地址，而是 `__c0rst96` 密文：先做一次站点自定义 base64 解码，
 *   再按页面上 `readerContainer` 的 `data-id` 取密钥逐字节异或，最后再解一次 base64，
 *   得到 JSON 图片数组（CDN 直链）。
 *
 * 密文与密钥都藏在章节页内联的 Dean Edwards packer 脚本里，解析前需先解包；
 * 完整章节列表由 `POST /morechapter`（表单参数 `id`）给出，返回条数不受详情页
 * “只渲染最新 20 话”的限制，因此不存在「只能看最新 20 话」的残缺体验。
 *
 * 上述算法已在 Python 端复刻并逐页实测：搜索 / 详情 / 章节 / 图片四段链路均匿名可用，
 * 密钥索引与 data-id 一一对应（实测 data-id 0/1/5/6/7 均命中同索引密钥）。
 * 站点结构或密钥表变更时，解析会失败并给出明确原因，不会返回残缺或伪造数据。
 *
 * 镜像站实测：rumanhua.org / rumanhua1.com 当前 TCP 不可达，仅 rumanhua2.com 可匿名访问；
 * 导入图源时可用 `customBase` 指向其他可用线路。
 */
class RumanhuaSource(
    override val id: String = "rumanhua",
    override val name: String = "如漫画",
    customBase: String? = null
) : ComicSource {

    /** 站点线路：默认 rumanhua2.com（另有镜像可经导入参数替换） */
    private val BASE: String =
        customBase?.trim()?.trimEnd('/')?.takeIf { it.isNotEmpty() } ?: DEFAULT_BASE

    /** 站点请求头：桌面版页面 + 站点来源页 */
    private val headers: Map<String, String> = Http.headers(referer = "$BASE/")

    /** 图片走 CDN，实测不校验 Referer，仍带上站点来源页以求稳妥 */
    override val imageHeaders: Map<String, String> = Http.headers(referer = "$BASE/")

    override fun matchesImageHost(url: String): Boolean =
        url.contains("ecombdimg.com", true) ||
            url.contains("shimolife.com", true) ||
            url.contains("uslook.top", true)

    /** 检索接口无分页参数，一次返回全部命中 */
    override val paginated: Boolean = false

    // ---------------------------------------------------------------- 章节列表缓存（详情与章节接口共用，避免重复请求）

    private val cacheLock = Any()
    private var cachePath: String? = null
    private var cacheChapters: List<OnlineChapter> = emptyList()
    private var cacheAt = 0L

    private fun cachedChapters(pathWord: String): List<OnlineChapter>? = synchronized(cacheLock) {
        if (cachePath == pathWord && System.currentTimeMillis() - cacheAt < CACHE_TTL_MS) {
            cacheChapters
        } else {
            null
        }
    }

    private fun rememberChapters(pathWord: String, list: List<OnlineChapter>) = synchronized(cacheLock) {
        cachePath = pathWord
        cacheChapters = list
        cacheAt = System.currentTimeMillis()
    }

    // ---------------------------------------------------------------- 接口实现

    override suspend fun search(keyword: String, offset: Int): List<OnlineComic> {
        if (offset > 0) return emptyList()
        val text = Http.postForm("$BASE/s", mapOf("k" to keyword), headers)
        val result = ArrayList<OnlineComic>()
        // 搜索结果每张卡片一个 col-auto 容器，切块后逐块抽取，避免跨卡片误匹配
        text.split("<div class=\"col-auto\">").drop(1).forEach { card ->
            val slug = SLUG_RE.find(card)?.groupValues?.get(1)?.trim()
            if (slug.isNullOrEmpty()) return@forEach
            val title = cleanText(TITLE_RE.find(card)?.groupValues?.get(1)).ifBlank { "未命名" }
            val cover = COVER_RE.find(card)?.groupValues?.get(1).orEmpty()
            if (result.any { it.pathWord == slug }) return@forEach
            result.add(
                OnlineComic(
                    sourceId = id,
                    pathWord = slug,
                    title = title,
                    author = cleanText(AUTHOR_CARD_RE.find(card)?.groupValues?.get(1)),
                    cover = cover
                )
            )
        }
        return result
    }

    // ---------------------------------------------------------------- 推荐 / 分类

    /** 分类页每页条数：站点分类页是单页静态列表，实测每类固定 99 部、无分页 */
    override val categoryPageSize: Int = 99

    /** 站点分类（`/sort/{id}`）：16 个题材；连载 / 完结也走同一路径，故并入同一维度 */
    private val CATEGORIES: List<Pair<Int, String>> = listOf(
        1 to "冒险",
        2 to "热血",
        3 to "都市",
        4 to "玄幻",
        5 to "悬疑",
        6 to "耽美",
        7 to "恋爱",
        8 to "生活",
        9 to "搞笑",
        10 to "穿越",
        11 to "修真",
        12 to "后宫",
        13 to "女主",
        14 to "古风",
        15 to "连载",
        16 to "完结"
    )

    override val categoryNotice: String =
        "如漫画分类页为单页静态列表（每类约 99 部），站点不提供分页与多维度组合；连载 / 完结以独立分类项列出。"

    private val recommendSectionSize = 12

    /** 推荐分区：榜单页与题材页的列表结构一致，统一按卡片切块解析 */
    override suspend fun recommendSections(): List<RecommendSection> {
        val sections = mutableListOf<RecommendSection>()
        runCatching {
            parseListCards(Http.getText("$BASE/rank/1", headers)).take(recommendSectionSize)
        }.getOrNull().orEmpty().takeIf { it.isNotEmpty() }?.let {
            sections.add(sectionOf(SECTION_RANK, "排行榜精选", it))
        }
        runCatching {
            parseListCards(Http.getText("$BASE/rank/5", headers)).take(recommendSectionSize)
        }.getOrNull().orEmpty().takeIf { it.isNotEmpty() }?.let {
            sections.add(sectionOf(SECTION_UPDATE, "最近更新", it))
        }
        listOf(2 to "热血推荐", 4 to "玄幻精选", 7 to "恋爱精选").forEach { (sortId, title) ->
            runCatching {
                parseListCards(Http.getText("$BASE/sort/$sortId", headers)).take(recommendSectionSize)
            }.getOrNull().orEmpty().takeIf { it.isNotEmpty() }?.let {
                sections.add(sectionOf(100 + sortId, title, it))
            }
        }
        return sections
    }

    /** 分类页只有一个维度：题材（标签 id 为 [CATEGORIES] 下标 + 1，0 表示不限） */
    override suspend fun filterGroups(): List<FilterGroup> = listOf(
        FilterGroup(
            id = GROUP_CATEGORY,
            title = "题材",
            tags = CATEGORIES.mapIndexed { index, entry -> FilterTag(index + 1, entry.second) }
        )
    )

    override fun filterValueOf(groupId: Int, query: FilterQuery): Int =
        if (groupId == GROUP_CATEGORY) query.theme else 0

    override fun filterTagOf(groupId: Int, tagId: Int, query: FilterQuery): FilterQuery =
        if (groupId == GROUP_CATEGORY) query.copy(theme = tagId) else query

    /** 分类页结果：站点分类页一次列全（约 99 部），无下一页，故忽略 size 直接返回整页 */
    override suspend fun filterList(query: FilterQuery, page: Int, size: Int): FilterPage {
        if (page > 1) return FilterPage(emptyList(), 0)
        val sortId = CATEGORIES.getOrNull(query.theme - 1)?.first ?: 1
        val comics = parseListCards(Http.getText("$BASE/sort/$sortId", headers))
        return FilterPage(comics, comics.size)
    }

    private fun sectionOf(sectionId: Int, title: String, comics: List<OnlineComic>): RecommendSection =
        RecommendSection(
            id = sectionId,
            title = title,
            items = comics.map {
                RecommendItem(
                    id = it.pathWord,
                    title = it.title,
                    subtitle = it.updated.ifBlank { it.author },
                    cover = it.cover
                )
            }
        )

    /** 榜单 / 分类页卡片：`div.likedata` 内 `div.likeimg > a[href=/slug/] > img` + `div.likeinfo > p.le-t` */
    private fun parseListCards(html: String): List<OnlineComic> {
        val anchor = html.indexOf("class=\"likedata\"")
        val source = if (anchor >= 0) html.substring(anchor) else html
        return source.split("class=\"likedata\"").drop(1).mapNotNull { block ->
            val slug = LIST_SLUG_RE.find(block)?.groupValues?.get(1)?.trim()
                ?: return@mapNotNull null
            if (slug.isEmpty() || slug.contains('/')) return@mapNotNull null
            OnlineComic(
                sourceId = id,
                pathWord = slug,
                title = cleanText(LIST_TITLE_RE.find(block)?.groupValues?.get(1)).ifBlank { "未命名" },
                author = cleanText(LIST_AUTHOR_RE.find(block)?.groupValues?.get(1)),
                cover = LIST_COVER_RE.find(block)?.groupValues?.get(1).orEmpty(),
                updated = cleanText(LIST_UPDATE_RE.find(block)?.groupValues?.get(1))
            )
        }.distinctBy { it.pathWord }
    }

    override suspend fun detail(pathWord: String): OnlineComicDetail {
        val html = Http.getText("$BASE/$pathWord/", headers)
        val title = cleanText(NAME_RE.find(html)?.groupValues?.get(1))
        if (title.isEmpty()) {
            throw SourceException("如漫画未收录该作品（或详情页结构已调整），请切换其他图源")
        }
        val chapters = loadChapters(pathWord, html)
        if (chapters.isEmpty()) {
            throw SourceException("如漫画未返回章节列表，站点接口可能已调整，请稍后重试")
        }
        val comic = OnlineComic(
            sourceId = id,
            pathWord = pathWord,
            title = title,
            author = cleanText(AUTHOR_RE.find(html)?.groupValues?.get(1)),
            cover = COVER_RE.find(html)?.groupValues?.get(1).orEmpty(),
            theme = cleanText(TAGS_RE.find(html)?.groupValues?.get(1)),
            brief = cleanText(BRIEF_RE.find(html)?.groupValues?.get(1)),
            status = cleanText(STATUS_RE.find(html)?.groupValues?.get(1)),
            updated = cleanText(UPDATE_RE.find(html)?.groupValues?.get(1))
        )
        return OnlineComicDetail(
            comic = comic,
            groups = listOf(OnlineGroup(name = "全部章节", pathWord = pathWord, count = chapters.size))
        )
    }

    override suspend fun chapters(comic: OnlineComic, group: OnlineGroup): List<OnlineChapter> {
        cachedChapters(comic.pathWord)?.let { return it }
        val html = Http.getText("$BASE/${comic.pathWord}/", headers)
        val list = loadChapters(comic.pathWord, html)
        if (list.isEmpty()) throw SourceException("如漫画章节列表解析失败，站点页面结构可能已调整")
        return list
    }

    override suspend fun pages(chapter: OnlineChapter): ChapterPages {
        val referer = "$BASE/${chapter.comicPathWord}/"
        val html = try {
            Http.getText("$BASE/${chapter.comicPathWord}/${chapter.uuid}.html", Http.headers(referer = referer))
        } catch (e: Exception) {
            return ChapterPages(
                emptyList(),
                locked = true,
                message = "如漫画章节页访问失败：${e.message ?: "网络异常"}"
            )
        }
        val texts = unpackChain(html)
        val cipher = firstMatch(listOf(html) + texts, CIPHER_RE)
            ?: return ChapterPages(emptyList(), true, "如漫画未返回章节图片密文（该话可能已下架，或站点页面结构已调整）")
        val dataId = firstMatch(listOf(html) + texts, DATA_ID_RE)?.toIntOrNull()
            ?: return ChapterPages(emptyList(), true, "如漫画未返回章节图片密钥标识（站点页面结构可能已调整）")
        val urls = decodeImageUrls(cipher, dataId)
        if (urls.isEmpty()) {
            return ChapterPages(emptyList(), true, "如漫画章节图片解密失败（站点密钥或加密方式可能已更新）")
        }
        return ChapterPages(urls)
    }

    // ---------------------------------------------------------------- 章节列表

    /**
     * 章节列表优先取 `POST /morechapter`（完整列表），失败时退回详情页内联的最近章节。
     * 两种来源都是「最新在前」，统一反转为「最早在前」，与阅读顺序一致。
     */
    private suspend fun loadChapters(pathWord: String, detailHtml: String): List<OnlineChapter> {
        cachedChapters(pathWord)?.let { return it }
        val list = loadChaptersFromApi(pathWord).takeIf { it.isNotEmpty() }
            ?: parseInlineChapters(pathWord, detailHtml)
        if (list.isNotEmpty()) rememberChapters(pathWord, list)
        return list
    }

    private suspend fun loadChaptersFromApi(pathWord: String): List<OnlineChapter> {
        val body = runCatching {
            Http.postForm("$BASE/morechapter", mapOf("id" to pathWord), Http.headers(referer = "$BASE/$pathWord/"))
        }.getOrNull() ?: return emptyList()
        val data = runCatching { JSONObject(body).optJSONArray("data") }.getOrNull() ?: return emptyList()
        val list = ArrayList<OnlineChapter>(data.length())
        for (i in 0 until data.length()) {
            val item = data.optJSONObject(i) ?: continue
            val uuid = item.optString("chapterid", "").trim()
            if (uuid.isEmpty()) continue
            list.add(
                OnlineChapter(
                    uuid = uuid,
                    name = cleanText(item.optString("chaptername", "")).ifBlank { "第 ${i + 1} 话" },
                    comicPathWord = pathWord
                )
            )
        }
        list.reverse()
        return list
    }

    /** 详情页内联章节（仅最新 20 话，作为接口不可用时的兜底） */
    private fun parseInlineChapters(pathWord: String, html: String): List<OnlineChapter> {
        val start = html.indexOf("chapterlistload")
        if (start < 0) return emptyList()
        val end = html.indexOf("chaplist-more", start)
        val section = if (end > start) html.substring(start, end) else html.substring(start)
        val list = ArrayList<OnlineChapter>()
        INLINE_CHAPTER_RE.findAll(section).forEach { m ->
            val slug = m.groupValues[1].trim()
            val uuid = m.groupValues[2].trim()
            if (slug != pathWord || uuid.isEmpty()) return@forEach
            list.add(
                OnlineChapter(
                    uuid = uuid,
                    name = cleanText(m.groupValues[3]).ifBlank { uuid },
                    comicPathWord = pathWord
                )
            )
        }
        list.reverse()
        return list
    }

    // ---------------------------------------------------------------- 章节图片解密

    /**
     * 按 data-id 取密钥解密；若与 data-id 对应的密钥失效，则按输出合法性（JSON 数组 + http 直链）
     * 遍历其余已知密钥，覆盖站点调整密钥顺序的情况。
     */
    private fun decodeImageUrls(cipher: String, dataId: Int): List<String> {
        KEYS.getOrNull(dataId)?.let { decodeImages(cipher, it)?.let { urls -> return urls } }
        for ((index, key) in KEYS.withIndex()) {
            if (index == dataId) continue
            decodeImages(cipher, key)?.let { return it }
        }
        return emptyList()
    }

    /** 密文 → 图片直链；解密结果不合法时返回 null，交由上层报错，绝不返回残缺数据 */
    private fun decodeImages(cipher: String, key: String): List<String>? = runCatching {
        val first = base64SiteDecode(cipher)
        if (first.isEmpty()) return@runCatching null
        val kb = key.toByteArray(Charsets.UTF_8)
        val xored = ByteArray(first.size) { i -> (first[i].toInt() xor kb[i % kb.size].toInt()).toByte() }
        val json = String(base64SiteDecode(String(xored, Charsets.ISO_8859_1)), Charsets.UTF_8)
        val arr = JSONArray(json)
        val urls = ArrayList<String>(arr.length())
        for (i in 0 until arr.length()) {
            val url = arr.optString(i, "").trim()
            if (url.startsWith("http")) urls.add(url)
        }
        urls.takeIf { it.isNotEmpty() }
    }.getOrNull()

    /** 站点自定义 base64 解码（字母表为通用表，省略填充时按缺失位补 0，与页面脚本行为一致） */
    private fun base64SiteDecode(input: String): ByteArray {
        val n = input.length
        if (n == 0) return ByteArray(0)
        val out = ByteArrayOutputStream(n * 3 / 4 + 3)
        fun at(index: Int): Int = if (index < n) ALPHABET.indexOf(input[index]) else 0
        var i = 0
        while (true) {
            val c1 = at(i)
            val c2 = at(i + 1)
            val c3 = at(i + 2)
            val c4 = at(i + 3)
            i += 4
            val v = (c1 shl 18) or (c2 shl 12) or (c3 shl 6) or c4
            out.write((v shr 16) and 0xFF)
            if (c3 != 64) {
                out.write((v shr 8) and 0xFF)
                if (c4 != 64) out.write(v and 0xFF)
            }
            if (i >= n) break
        }
        return out.toByteArray()
    }

    // ---------------------------------------------------------------- Dean Edwards packer 解包

    /** 章节页密文藏在 packer 脚本里，连续解包直到取不到新的 packer 为止 */
    private fun unpackChain(html: String): List<String> {
        val texts = ArrayList<String>()
        var current = html
        for (step in 0 until MAX_UNPACK_PASSES) {
            val next = unpackOnce(current) ?: break
            texts.add(next)
            current = next
        }
        return texts
    }

    private fun unpackOnce(text: String): String? {
        val start = text.indexOf(PACKER_HEAD)
        if (start < 0) return null
        val end = text.indexOf(PACKER_TAIL, start)
        if (end < 0) return null
        val segment = text.substring(start, end + PACKER_TAIL.length)
        val open = segment.indexOf("}(")
        if (open < 0) return null
        val payload = readQuoted(segment, open + 2) ?: return null
        val payloadText = payload.first
        var cursor = payload.second
        val commaA = segment.indexOf(',', cursor)
        if (commaA < 0) return null
        cursor = commaA
        val commaB = segment.indexOf(',', cursor + 1)
        if (commaB < 0) return null
        val base = segment.substring(cursor + 1, commaB).trim().toIntOrNull() ?: return null
        val quoteK = segment.indexOf('\'', commaB + 1)
        if (quoteK < 0) return null
        val count = segment.substring(commaB + 1, quoteK).trim().trim(',').toIntOrNull() ?: return null
        val words = (readQuoted(segment, quoteK)?.first ?: return null).split("|")
        var out = payloadText
        for (index in count - 1 downTo 0) {
            val word = words.getOrNull(index) ?: continue
            if (word.isEmpty()) continue
            val token = packerToken(index, base)
            if (token.isEmpty()) continue
            out = Regex("\\b" + Regex.escape(token) + "\\b").replace(out) { word }
        }
        return out
    }

    /** 读取从 [start] 处单引号开始的字符串字面量，支持反斜杠转义；返回内容与结束位置 */
    private fun readQuoted(text: String, start: Int): Pair<String, Int>? {
        if (start >= text.length || (text[start] != '\'' && text[start] != '"')) return null
        val quote = text[start]
        val sb = StringBuilder()
        var i = start + 1
        while (i < text.length) {
            val c = text[i]
            if (c == '\\' && i + 1 < text.length) {
                sb.append(text[i + 1])
                i += 2
                continue
            }
            if (c == quote) return sb.toString() to (i + 1)
            sb.append(c)
            i++
        }
        return null
    }

    /** packer 的基数编码：0-9 / a-z / 其后按 fromCharCode(d+29)，与页面脚本一致 */
    private fun packerToken(value: Int, base: Int): String {
        if (base <= 1) return ""
        var v = value
        val sb = StringBuilder()
        while (true) {
            val digit = v % base
            sb.insert(
                0,
                when {
                    digit < 10 -> ('0' + digit)
                    digit < 36 -> ('a' + digit - 10)
                    else -> (digit + 29).toChar()
                }
            )
            v /= base
            if (v == 0) break
        }
        return sb.toString()
    }

    // ---------------------------------------------------------------- 小工具

    private fun firstMatch(texts: List<String>, regex: Regex): String? {
        for (text in texts) {
            regex.find(text)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }?.let { return it }
        }
        return null
    }

    private fun cleanText(raw: String?): String =
        raw.orEmpty().replace(Regex("<[^>]+>"), " ").replace("&nbsp;", " ").replace(Regex("\\s+"), " ").trim()

    companion object {

        /** 默认站点线路（rumanhua.org / rumanhua1.com 实测不可达） */
        private const val DEFAULT_BASE = "https://www.rumanhua2.com"

        private const val CACHE_TTL_MS = 10 * 60 * 1000L

        private const val MAX_UNPACK_PASSES = 3

        private const val PACKER_HEAD = "eval(function(p,a,c,k,e,d)"
        private const val PACKER_TAIL = ",0,{}))"

        private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/="

        /**
         * 章节图片解密密钥表（10 个固定密钥，索引与章节页 `readerContainer` 的 data-id 一一对应）。
         * 来源：站点 /static/js/all2.js（jsjiami.v6 混淆）解密所得的密钥数组，实测 data-id 0/1/5/6/7 均可命中。
         */
        private val KEYS = listOf(
            "smkhy258",
            "smkd95fv",
            "md496952",
            "cdcsdwq",
            "vbfsa256",
            "cawf151c",
            "cd56cvda",
            "8kihnt9",
            "dso15tlo",
            "5ko6plhy"
        )

        private val CIPHER_RE = Regex("__c0rst96\\s*=\\s*\"([^\"]+)\"")
        private val DATA_ID_RE = Regex("class=\"readerContainer\"\\s+data-id=\"(\\d+)\"")
        private val NAME_RE = Regex("<h1[^>]*class=\"name_mh\"[^>]*>(.*?)</h1>", RegexOption.DOT_MATCHES_ALL)
        private val COVER_RE = Regex("class=\"mhcover\".*?data-src=\"([^\"]+)\"", RegexOption.DOT_MATCHES_ALL)
        private val AUTHOR_RE = Regex("<span>\\s*作\\s*者\\s*[：:]\\s*([^<]*)</span>")
        private val TAGS_RE = Regex("<span>\\s*标\\s*签\\s*[：:]\\s*([^<]*)</span>")
        private val STATUS_RE = Regex("<span>\\s*状\\s*态\\s*[：:]\\s*([^<]*)</span>")
        private val UPDATE_RE = Regex("<span>\\s*更新时间\\s*[：:]\\s*([^<]*)</span>")
        private val BRIEF_RE = Regex("<p class=\"content\">(.*?)</p>", RegexOption.DOT_MATCHES_ALL)
        /** 分类页唯一天度 id */
        private const val GROUP_CATEGORY = 1

        /** 推荐分区 id：榜单 / 更新 */
        private const val SECTION_RANK = 1
        private const val SECTION_UPDATE = 2

        private val LIST_SLUG_RE = Regex("""<div class="likeimg">\s*<a href="/([^"/?#]+)/"""")
        private val LIST_TITLE_RE = Regex("""<p class="le-t">(.*?)</p>""", RegexOption.DOT_MATCHES_ALL)
        private val LIST_COVER_RE = Regex("""data-src="([^"]+)"""")
        private val LIST_AUTHOR_RE = Regex("""<p>作者[：:]\s*(.*?)</p>""", RegexOption.DOT_MATCHES_ALL)
        private val LIST_UPDATE_RE = Regex("""<p>最新[：:]\s*(.*?)</p>""", RegexOption.DOT_MATCHES_ALL)

        private val SLUG_RE = Regex("href=\"/([^\"?#]+)/\"")
        private val TITLE_RE = Regex("class=\"e-title\"[^>]*>(.*?)</p>", RegexOption.DOT_MATCHES_ALL)

        /** 搜索结果卡片的作者行（`<p class="tip">作者</p>`） */
        private val AUTHOR_CARD_RE = Regex("class=\"tip\"[^>]*>(.*?)</p>", RegexOption.DOT_MATCHES_ALL)
        private val INLINE_CHAPTER_RE = Regex(
            "href=\"/([^/\"]+)/([^/\"]+?)\\.html\"[^>]*>\\s*<li[^>]*>(.*?)</li>",
            RegexOption.DOT_MATCHES_ALL
        )
    }
}
