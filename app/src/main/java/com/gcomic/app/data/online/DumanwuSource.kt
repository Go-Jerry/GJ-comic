package com.gcomic.app.data.online

import android.util.Base64
import org.json.JSONObject
import java.net.URLEncoder
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/** 读漫屋 章节页图片载荷的 AES 密钥（取自站点前端脚本，实测可解密 `params`） */
private const val DUMANWU_AES_KEY = "9S8\$vJnU2ANeSRoF"

/**
 * 读漫屋（dumanwu）图源。
 *
 * 实测结论（匿名无登录，移动端 UA，2026-10-17）：
 * - 搜索：GET `/search/{URL 编码关键词}`（搜索结果路径式，无翻页：`/search/{词}/2` 实测 500），
 *   条目结构 `<a href="/comic/{码}"><img src="封面"></a><div class="info">` + 标题 +
 *   最新章节（`<p class="subtitle">`）+ 作者（`<p class="bottom">`）。
 * - 详情：`/comic/{码}/`：封面 `<img class="cover" src="…" alt="书名">`、`<p class="title">`、
 *   `<p class="subtitle">作者：`、`<p class="subtitle">类型：`（多个 `<a>` 标签）、
 *   `<p class="subtitle y">更新至：`、简介 `<div class="detailContent"><p>`。
 * - 章节：`<ul class="chapterList">` 内 `<li><a href="/comic/{章节码}.html">章节名</a></li>`，
 *   站点按升序渲染（第 1 话在前），单组（`chapter_1`）。
 * - 章节图片：章节页 `params = '<Base64>'`，Base64 解码后前 16 字节为 IV、其余为 AES-128-CBC 密文
 *   （PKCS5 填充，密钥见 [DUMANWU_AES_KEY]），解密得 JSON，图片直链在 `images`。
 *   实测图床 dmw.546457.xyz 裸请求（无 Referer）即可 200 加载，仍统一携带站点请求头。
 *
 * 实测遗留：详情页无连载状态字段，[OnlineComic.status] 留空（界面按「连载中」回落显示）。
 */
class DumanwuSource(
    override val id: String = "dumanwu",
    override val name: String = "读漫屋",
    customBase: String? = null
) : ComicSource {

    /** 站点线路：导入图源时可自定义域名 */
    private val BASE: String =
        customBase?.trim()?.trimEnd('/')?.takeIf { it.isNotEmpty() } ?: "https://m.dumanwu.org"

    private val UA =
        "Mozilla/5.0 (Linux; Android 13; Pixel 6) AppleWebKit/537.36 Chrome/119 Mobile Safari/537.36"

    private val headers = mapOf(
        "User-Agent" to UA,
        "Referer" to "$BASE/",
        "Accept-Language" to "zh-CN,zh;q=0.9"
    )

    /** 章节图床（dmw.546457.xyz）与封面图床（p6.ecombdimg.com） */
    override val imageHeaders: Map<String, String> = mapOf("User-Agent" to UA, "Referer" to "$BASE/")

    override fun matchesImageHost(url: String): Boolean =
        url.contains("dumanwu", true) ||
            url.contains("546457.xyz", true) ||
            url.contains("ecombdimg.com", true)

    /** 搜索无翻页（`/search/{词}/2` 实测 500），界面只展示一页结果 */
    override val paginated: Boolean = false

    /** 搜索单页返回全部匹配结果 */
    override val pageSize: Int = 100

    // ---------------------------------------------------------------- 详情页缓存

    private val PAGE_TTL_MS = 10 * 60 * 1000L

    private val pageLock = Any()
    private var cachedCode: String? = null
    private var cachedHtml: String? = null
    private var cachedAt = 0L

    // ---------------------------------------------------------------- 接口实现

    override suspend fun search(keyword: String, offset: Int): List<OnlineComic> {
        val html = Http.getText("$BASE/search/${URLEncoder.encode(keyword, "UTF-8")}", headers)
        return parseSearch(html)
    }

    override suspend fun detail(pathWord: String): OnlineComicDetail {
        val html = loadDetailPage(pathWord)
        val chapters = parseChapters(html, pathWord)
        if (chapters.isEmpty()) {
            throw SourceException("该作品在读漫屋没有可读章节（可能已下架），请切换其他图源")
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
        val html = Http.getText("$BASE/comic/${chapter.uuid}.html", headers)
        val encoded = PARAMS_RE.find(html)?.groupValues?.get(1)?.trim()
        if (encoded.isNullOrEmpty()) {
            return ChapterPages(
                emptyList(),
                locked = true,
                message = "未在章节页找到图片数据（站点页面结构可能已调整）"
            )
        }
        val json = runCatching { JSONObject(trimToJsonObject(decryptPayload(encoded))) }.getOrNull()
            ?: return ChapterPages(
                emptyList(),
                locked = true,
                message = "章节图片数据解密失败（站点可能已更换密钥）"
            )
        val domain = json.optString("images_domain", "").trim().trimEnd('/')
        val array = json.optJSONArray("images")
            ?: json.optJSONArray("chapter_images")
        val urls = (0 until (array?.length() ?: 0)).mapNotNull { i ->
            val raw = array?.optString(i, "")?.trim().orEmpty()
            when {
                raw.isEmpty() -> null
                raw.startsWith("http") -> raw
                domain.isNotEmpty() -> "$domain/${raw.trimStart('/')}"
                else -> null
            }
        }.distinct()
        if (urls.isEmpty()) {
            return ChapterPages(emptyList(), locked = true, message = "未获取到图片（该话可能暂不可读）")
        }
        return ChapterPages(urls)
    }

    // ---------------------------------------------------------------- 推荐 / 分类页

    /** 分类页说明：站点分类列表没有题材 / 进度维度，只有漫画大全分页与站点人气总榜 */
    override val categoryNotice: String =
        "读漫屋分类页只提供漫画大全列表（每页 10 部）与站点人气总榜，站点没有题材 / 进度筛选维度"

    /** 站点漫画大全每页 10 部（实测 /category 每页 10 条） */
    override val categoryPageSize: Int = 10

    /** 推荐分区每区条数 */
    private val recommendSectionSize = 12

    /** 推荐页分区：站点四个专区页，取不到内容的分区不展示 */
    override suspend fun recommendSections(): List<RecommendSection> {
        val plans = listOf(
            Triple(SECTION_BOUTIQUE, "精品推荐", "/custom/boutique"),
            Triple(SECTION_UPDATE, "最新更新", "/custom/update"),
            Triple(SECTION_RECOMMEND, "编辑推荐", "/custom/recom"),
            Triple(SECTION_RANK, "人气总榜", "/custom/top")
        )
        val sections = mutableListOf<RecommendSection>()
        for ((sectionId, title, path) in plans) {
            val comics = runCatching {
                parseSearch(Http.getText("$BASE$path", headers)).take(recommendSectionSize)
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
                            subtitle = it.updated.ifBlank { it.author },
                            cover = it.cover
                        )
                    }
                )
            )
        }
        return sections
    }

    /** 分类页筛选维度：站点没有题材筛选，只有「漫画大全」与「人气总榜」两个列表入口 */
    override suspend fun filterGroups(): List<FilterGroup> = listOf(
        FilterGroup(
            id = GROUP_LIST,
            title = "列表",
            tags = listOf(FilterTag(LIST_ALL, "漫画大全"), FilterTag(LIST_RANK, "人气总榜"))
        )
    )

    override fun filterValueOf(groupId: Int, query: FilterQuery): Int =
        if (groupId == GROUP_LIST) query.extra else 0

    override fun filterTagOf(groupId: Int, tagId: Int, query: FilterQuery): FilterQuery =
        if (groupId == GROUP_LIST) query.copy(extra = tagId) else query

    /** 分类页结果：漫画大全按页拉取；人气总榜为站点单页榜单 */
    override suspend fun filterList(query: FilterQuery, page: Int, size: Int): FilterPage {
        val p = page.coerceAtLeast(1)
        if (query.extra == LIST_RANK) {
            val ranked = parseSearch(Http.getText("$BASE/custom/top", headers))
            return FilterPage(ranked, ranked.size)
        }
        val html = Http.getText(if (p == 1) "$BASE/category" else "$BASE/category/page/$p", headers)
        val comics = parseSearch(html).take(size.coerceAtLeast(1))
        val hasNext = html.contains("/category/page/${p + 1}\"")
        val total = if (hasNext) p * size + 1 else (p - 1) * size + comics.size
        return FilterPage(comics, total)
    }

    // ---------------------------------------------------------------- 推荐 / 分类页常量

    private val SECTION_BOUTIQUE = 1
    private val SECTION_UPDATE = 2
    private val SECTION_RECOMMEND = 3
    private val SECTION_RANK = 4

    /** 分类页列表维度占用 FilterQuery.extra 位 */
    private val GROUP_LIST = 6
    private val LIST_ALL = 1
    private val LIST_RANK = 2

    // ---------------------------------------------------------------- 解析

    private fun parseSearch(html: String): List<OnlineComic> = SEARCH_ITEM_RE.findAll(html)
        .mapNotNull { m ->
            val code = m.groupValues[1].trim()
            if (code.isEmpty()) return@mapNotNull null
            OnlineComic(
                sourceId = id,
                pathWord = code,
                title = clean(m.groupValues[3]).ifBlank { "未命名" },
                author = clean(m.groupValues[5]),
                cover = clean(m.groupValues[2]),
                updated = clean(m.groupValues[4])
            )
        }
        .distinctBy { it.pathWord }
        .toList()

    private fun parseComic(code: String, html: String): OnlineComic = OnlineComic(
        sourceId = id,
        pathWord = code,
        title = firstMatch(COVER_ALT_RE, html)
            .ifBlank { firstMatch(TITLE_RE, html) }
            .ifBlank { "未命名" },
        author = firstMatch(AUTHOR_RE, html).removePrefix("作者：").removePrefix("作者:").trim(),
        cover = firstMatch(COVER_RE, html),
        theme = parseTheme(html),
        brief = firstMatch(BRIEF_RE, html),
        status = "",
        updated = firstMatch(UPDATED_RE, html).removePrefix("更新至：").removePrefix("更新至:").trim()
    )

    /** 题材：`<p class="subtitle">类型：</p>` 内多个 `<a>` 标签，以「·」连接 */
    private fun parseTheme(html: String): String {
        val block = THEME_BLOCK_RE.find(html)?.groupValues?.get(1) ?: return ""
        return THEME_ITEM_RE.findAll(block)
            .map { clean(it.groupValues[1]) }
            .filter { it.isNotEmpty() }
            .distinct()
            .joinToString("·")
    }

    /** 章节列表：只取 `<ul class="chapterList">` 容器，避免混入推荐位；站点本身为升序 */
    private fun parseChapters(html: String, code: String): List<OnlineChapter> {
        val box = CHAPTER_BOX_RE.find(html)?.groupValues?.get(1) ?: return emptyList()
        return CHAPTER_ITEM_RE.findAll(box)
            .mapNotNull { m ->
                val chapterCode = m.groupValues[1].trim()
                val cname = clean(m.groupValues[2])
                if (chapterCode.isEmpty() || cname.isEmpty()) {
                    null
                } else {
                    OnlineChapter(uuid = chapterCode, name = cname, comicPathWord = code)
                }
            }
            .distinctBy { it.uuid }
            .toList()
    }

    // ---------------------------------------------------------------- 详情页加载

    private suspend fun loadDetailPage(code: String): String {
        val now = System.currentTimeMillis()
        synchronized(pageLock) {
            val html = cachedHtml
            if (code == cachedCode && html != null && now - cachedAt < PAGE_TTL_MS) return html
        }
        val html = Http.getText("$BASE/comic/$code/", headers)
        synchronized(pageLock) {
            cachedCode = code
            cachedHtml = html
            cachedAt = now
        }
        return html
    }

    // ---------------------------------------------------------------- 解密与文本工具

    /** 章节页 `params = '<Base64>'`：前 16 字节为 IV，其余为 AES-128-CBC 密文（PKCS5 填充） */
    private fun decryptPayload(encoded: String): String {
        val raw = Base64.decode(encoded, Base64.DEFAULT)
        if (raw.size <= IV_LEN) throw SourceException("章节图片数据长度异常")
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(
            Cipher.DECRYPT_MODE,
            SecretKeySpec(DUMANWU_AES_KEY.toByteArray(Charsets.UTF_8), "AES"),
            IvParameterSpec(raw.copyOfRange(0, IV_LEN))
        )
        return String(cipher.doFinal(raw.copyOfRange(IV_LEN, raw.size)), Charsets.UTF_8)
    }

    /** 站点密文解密后尾部可能残留填充 / 附加内容，截取到最后一个 `}` 保证 JSON 解析稳定 */
    private fun trimToJsonObject(text: String): String {
        val end = text.lastIndexOf('}')
        return if (end >= 0) text.substring(0, end + 1) else text
    }

    private fun firstMatch(regex: Regex, html: String): String =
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
        text = NUM_ENTITY_RE.replace(text) { m ->
            m.groupValues[1].toIntOrNull()?.toChar()?.toString() ?: m.value
        }
        return text.replace(WHITESPACE_RE, " ").trim()
    }

    // ---------------------------------------------------------------- 正则常量

    private val IV_LEN = 16

    /** 搜索结果条目：封面链接（码 + 封面）→ info 块 → 标题 → 最新章节 → 作者（读按钮锚点之前） */
    private val SEARCH_ITEM_RE = Regex(
        """<a href="/comic/([A-Za-z0-9]+)">\s*<img[^>]*\bsrc="([^"]+)"[\s\S]{0,200}?</a>\s*<div class="info">\s*<a href="/comic/[A-Za-z0-9]+">\s*<p class="title">([\s\S]*?)</p>\s*</a>\s*<p class="subtitle">([\s\S]*?)</p>\s*<p class="bottom">([\s\S]*?)<a"""
    )

    private val TITLE_RE = Regex("""<p class="title">([\s\S]*?)</p>""")
    private val COVER_RE = Regex("<img[^>]*class=\"cover\"[^>]*\\bsrc=\"([^\"]+)\"")
    private val COVER_ALT_RE = Regex("<img[^>]*class=\"cover\"[^>]*\\balt=\"([^\"]+)\"")
    private val AUTHOR_RE = Regex("""<p class="subtitle">作者：([\s\S]*?)</p>""")
    private val THEME_BLOCK_RE = Regex("""<p class="subtitle">类型：([\s\S]*?)</p>""")
    private val THEME_ITEM_RE = Regex("""<a[^>]*>([\s\S]*?)</a>""")
    private val UPDATED_RE = Regex("""<p class="subtitle y">更新至：([\s\S]*?)</p>""")
    private val BRIEF_RE = Regex("""<div class="detailContent">\s*<p>([\s\S]*?)</p>""")
    private val CHAPTER_BOX_RE = Regex("""<ul class="chapterList[^"]*">([\s\S]*?)</ul>""")
    private val CHAPTER_ITEM_RE = Regex("""<a href="/comic/([A-Za-z0-9]+)\.html"\s*>([\s\S]*?)</a>""")
    private val PARAMS_RE = Regex("""params\s*=\s*'([^']+)'""")

    private val TAG_RE = Regex("""<[^>]*>""")
    private val NUM_ENTITY_RE = Regex("""&#(\d+);""")
    private val WHITESPACE_RE = Regex("""\s+""")
}
