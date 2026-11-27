package com.gcomic.app.data.online

import android.util.Base64
import org.json.JSONObject
import java.net.URLEncoder
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/** 漫画100 章节页图片载荷的 AES 密钥（取自站点前端脚本，实测可解密 `var params`） */
private const val MANHUA100_AES_KEY = "5V&RoR%Jf@pJPydF"

/**
 * 漫画100（manhua100）图源。
 *
 * 实测结论（匿名无登录，移动端 UA，2026-10-17）：
 * - 搜索：GET `/search` 取隐藏域 `__searchtoken__` → GET `/search?q=关键词&__searchtoken__=token`，
 *   结果区条目为 `<a class="main" href="/{id}" title="...">` + 封面 `data-original` + 标题/最新章节/人气；
 *   站点无翻页参数（实测 `&page=2` 返回 0 条）。
 * - 详情：`/{id}/`：`<h1 class="title">` 书名、`<span class="author">作者：`、封面 `<img src="..." class="bg">`、
 *   简介 `<div class="detail">`、题材 `<div class="tags">`、`<span class="time">更新时间：`。
 * - 章节：`<div class="chapter-list">` 内 `<a href="/{id}/{章节号}.html">`，站点按升序渲染（第 1 话在前），
 *   解析后再按章节号排序兜底。
 * - 章节图片：章节页 `var params = '<Base64>'`，Base64 解码后前 16 字节为 IV、其余为 AES-128-CBC 密文
 *   （PKCS5 填充，密钥见 [MANHUA100_AES_KEY]），解密得 JSON，图片直链在 `chapter_images`。
 *   实测图床 c-nd3-1.6wm.top / two.mhpic.net 已按 Referer 区分来源：带漫画100 站点 Referer 时
 *   只返回「请到本网站阅读 http://manhuafree.com」的导流占位图，改用新站 Referer 才返回真实图片，
 *   故图片请求头单独走 [imageHeaders]（Referer 指向新站），站点页面仍用 [headers]。
 *
 * 实测遗留：详情页无连载状态字段，[OnlineComic.status] 留空（界面按「连载中」回落显示）。
 */
class Manhua100Source(
    override val id: String = "manhua100",
    override val name: String = "漫画100",
    customBase: String? = null
) : ComicSource {

    /** 站点线路：导入图源时可自定义域名 */
    private val BASE: String =
        customBase?.trim()?.trimEnd('/')?.takeIf { it.isNotEmpty() } ?: "https://m.manhua100.com"

    private val UA =
        "Mozilla/5.0 (Linux; Android 13; Pixel 6) AppleWebKit/537.36 Chrome/119 Mobile Safari/537.36"

    private val headers = mapOf(
        "User-Agent" to UA,
        "Referer" to "$BASE/",
        "Accept-Language" to "zh-CN,zh;q=0.9"
    )

    /**
     * 图片 Referer。
     *
     * 章节图床（c-nd3-1.6wm.top / two.mhpic.net 等 6wm.top 系）已按来源 Referer 做区分：
     * 带漫画100 站点 Referer 时不再返回真实图片，而是统一回一张
     * 「请到本网站阅读 http://manhuafree.com」的导流占位图；换成新站 Referer
     * （或不带 Referer）才返回真实图片。因此图片请求一律使用新站 Referer。
     *
     * 封面图床（cover.manhua100.com）不校验 Referer，共用该请求头无影响。
     */
    private val IMAGE_REFERER = "https://manhuafree.com/"

    /** 章节图床与封面图床的请求头（仅用于图片，不走 [headers] 的站点 Referer） */
    override val imageHeaders: Map<String, String> = mapOf(
        "User-Agent" to UA,
        "Referer" to IMAGE_REFERER
    )

    /**
     * 图片地址缓存破除标记：旧版本曾把导流占位图按图片地址写入本地缓存，
     * 地址不变则升级后仍会命中旧占位图，故阅读图片地址统一追加该 query
     * （图床忽略 query，实测同一地址加参数仍返回原图）。
     */
    private val IMAGE_CACHE_TAG = "gv=2"

    override fun matchesImageHost(url: String): Boolean =
        url.contains("manhua100", true) ||
            url.contains("godamanga", true) ||
            url.contains("6wm.top", true) ||
            url.contains("mhpic.net", true)

    /** 搜索无翻页参数（实测 `&page=2` 返回空），界面只展示一页结果 */
    override val paginated: Boolean = false

    /** 搜索单页返回全部匹配结果 */
    override val pageSize: Int = 100

    // ---------------------------------------------------------------- 详情页缓存

    private val PAGE_TTL_MS = 10 * 60 * 1000L

    private val pageLock = Any()
    private var cachedId: String? = null
    private var cachedHtml: String? = null
    private var cachedAt = 0L

    // ---------------------------------------------------------------- 接口实现

    override suspend fun search(keyword: String, offset: Int): List<OnlineComic> {
        val token = runCatching {
            TOKEN_TAG_RE.find(Http.getText("$BASE/search", headers))
                ?.value?.let { VALUE_RE.find(it)?.groupValues?.get(1) }
        }.getOrNull()
        val url = buildString {
            append("$BASE/search?q=").append(URLEncoder.encode(keyword, "UTF-8"))
            if (!token.isNullOrBlank()) {
                append("&__searchtoken__=").append(URLEncoder.encode(token, "UTF-8"))
            }
        }
        return parseSearch(Http.getText(url, headers))
    }

    override suspend fun detail(pathWord: String): OnlineComicDetail {
        val html = loadDetailPage(pathWord)
        val chapters = parseChapters(html, pathWord)
        if (chapters.isEmpty()) {
            throw SourceException("该作品在漫画100没有可读章节（可能已下架），请切换其他图源")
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
        val html = Http.getText("$BASE/${chapter.comicPathWord}/${chapter.uuid}.html", headers)
        val encoded = PARAMS_RE.find(html)?.groupValues?.get(1)?.trim()
        if (encoded.isNullOrEmpty()) {
            return ChapterPages(
                emptyList(),
                locked = true,
                message = "未在章节页找到图片数据（站点页面结构可能已调整）"
            )
        }
        val json = runCatching { JSONObject(decryptPayload(encoded)) }.getOrNull()
            ?: return ChapterPages(
                emptyList(),
                locked = true,
                message = "章节图片数据解密失败（站点可能已更换密钥）"
            )
        val domain = json.optString("images_domain", "").trim().trimEnd('/')
        val array = json.optJSONArray("chapter_images")
            ?: json.optJSONArray("comic_image")
            ?: json.optJSONArray("images")
        val urls = (0 until (array?.length() ?: 0)).mapNotNull { i ->
            val raw = array?.optString(i, "")?.trim().orEmpty()
            when {
                raw.isEmpty() -> null
                raw.startsWith("http") -> raw
                domain.isNotEmpty() -> "$domain/${raw.trimStart('/')}"
                else -> null
            }
        }.distinct().map { url ->
            // 追加缓存破除标记，避免升级后仍命中旧版本缓存的导流占位图
            if ('?' in url) "$url&$IMAGE_CACHE_TAG" else "$url?$IMAGE_CACHE_TAG"
        }
        if (urls.isEmpty()) {
            return ChapterPages(emptyList(), locked = true, message = "未获取到图片（该话可能暂不可读）")
        }
        // 旧图床（/scomic/ 等非 /hp/ 路径）的图片已被站点陆续下线：逐张加载只会得到 404，
        // 阅读器表现为整话空白，容易被误判为卡顿，故先探首图并给出明确结论。
        if (!urls.first().contains("/hp/")) {
            val reachable = runCatching { Http.getBytes(urls.first(), imageHeaders) }.isSuccess
            if (!reachable) {
                return ChapterPages(
                    emptyList(),
                    locked = true,
                    message = "该话图片已在漫画100 图源下线（站点只保留跳转到 manhuafree.com 的提示），请切换到其他图源阅读"
                )
            }
        }
        return ChapterPages(urls)
    }

    // ---------------------------------------------------------------- 推荐 / 分类页

    /** 分类页说明：维度取自站点分类页的筛选标签，结果为站点分类列表的真实数据 */
    override val categoryNotice: String =
        "分类维度（题材 / 地区 / 进度 / 排序）取自站点分类页，结果为站点分类列表的真实数据"

    /** 站点分类列表每页 35 部（实测 /category 每页 35 条） */
    override val categoryPageSize: Int = 35

    /** 推荐分区每区条数 */
    private val recommendSectionSize = 12

    /** 推荐页分区：站点更新页 / 排行页 / 首页新作专区，取不到内容的分区不展示 */
    override suspend fun recommendSections(): List<RecommendSection> {
        val sections = mutableListOf<RecommendSection>()
        runCatching {
            parseList(Http.getText("$BASE/update", headers)).take(recommendSectionSize)
        }.getOrNull().orEmpty().takeIf { it.isNotEmpty() }?.let {
            sections.add(sectionOf(SECTION_UPDATE, "今日更新", it))
        }
        runCatching {
            parseList(Http.getText("$BASE/ranking", headers)).take(recommendSectionSize)
        }.getOrNull().orEmpty().takeIf { it.isNotEmpty() }?.let {
            sections.add(sectionOf(SECTION_RANK, "人气排行", it))
        }
        runCatching {
            parseHomeSection(Http.getText("$BASE/", headers), "新作尝鲜").take(recommendSectionSize)
        }.getOrNull().orEmpty().takeIf { it.isNotEmpty() }?.let {
            sections.add(sectionOf(SECTION_NEW, "新作尝鲜", it))
        }
        return sections
    }

    /** 分类页筛选维度：题材 / 地区 / 进度 / 排序（标签 id 为下表下标 + 1） */
    override suspend fun filterGroups(): List<FilterGroup> = listOf(
        FilterGroup(
            id = GROUP_THEME,
            title = "题材",
            tags = THEMES.mapIndexed { index, entry -> FilterTag(index + 1, entry.second) }
        ),
        FilterGroup(
            id = GROUP_ZONE,
            title = "地区",
            tags = AREAS.mapIndexed { index, entry -> FilterTag(index + 1, entry.second) }
        ),
        FilterGroup(
            id = GROUP_STATUS,
            title = "进度",
            tags = STATES.mapIndexed { index, entry -> FilterTag(index + 1, entry.second) }
        ),
        FilterGroup(
            id = GROUP_SORT,
            title = "排序",
            tags = ORDERS.mapIndexed { index, entry -> FilterTag(index + 1, entry.second) }
        )
    )

    override fun filterValueOf(groupId: Int, query: FilterQuery): Int = when (groupId) {
        GROUP_THEME -> query.theme
        GROUP_ZONE -> query.zone
        GROUP_STATUS -> query.status
        GROUP_SORT -> query.extra
        else -> 0
    }

    override fun filterTagOf(groupId: Int, tagId: Int, query: FilterQuery): FilterQuery = when (groupId) {
        GROUP_THEME -> query.copy(theme = tagId)
        GROUP_ZONE -> query.copy(zone = tagId)
        GROUP_STATUS -> query.copy(status = tagId)
        GROUP_SORT -> query.copy(extra = tagId)
        else -> query
    }

    /** 分类页结果：站点分类列表页分页拉取（题材 / 地区 / 进度 / 排序可组合） */
    override suspend fun filterList(query: FilterQuery, page: Int, size: Int): FilterPage {
        val p = page.coerceAtLeast(1)
        val url = StringBuilder("$BASE/category")
        THEMES.getOrNull(query.theme - 1)?.first?.let { url.append("/theme/").append(it) }
        AREAS.getOrNull(query.zone - 1)?.first?.let { url.append("/area/").append(it) }
        STATES.getOrNull(query.status - 1)?.first?.let { url.append("/state/").append(it) }
        ORDERS.getOrNull(query.extra - 1)?.first?.let { url.append("/order/").append(it) }
        url.append("/page/").append(p)
        val html = Http.getText(url.toString(), headers)
        val comics = parseList(html).take(size.coerceAtLeast(1))
        val hasNext = html.contains("/page/${p + 1}\"")
        val total = if (hasNext) p * size + 1 else (p - 1) * size + comics.size
        return FilterPage(comics, total)
    }

    /** 推荐分区条目包装 */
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

    /** 列表条目：`<div class="item">` 块内的主链接 / 封面 / 标题 / 最新章节（更新页、排行页、分类页与首页专区通用） */
    private fun parseList(html: String): List<OnlineComic> = html.split(ITEM_BLOCK_OPEN)
        .drop(1)
        .mapNotNull { block ->
            val seg = block.take(ITEM_BLOCK_MAX)
            val cid = LIST_ID_RE.find(seg)?.groupValues?.get(1)?.trim()
            if (cid.isNullOrEmpty()) return@mapNotNull null
            val title = clean(LIST_TITLE_RE.find(seg)?.groupValues?.get(1).orEmpty())
                .ifBlank {
                    clean(LIST_TITLE_ATTR_RE.find(seg)?.groupValues?.get(1).orEmpty()).removeSuffix("漫画")
                }
            if (title.isBlank()) return@mapNotNull null
            val updated = LIST_ROW_RE.findAll(seg)
                .map { clean(it.groupValues[1]) }
                .firstOrNull { it.isNotBlank() && !it.startsWith("人气") }
                .orEmpty()
            OnlineComic(
                sourceId = id,
                pathWord = cid,
                title = title,
                cover = clean(LIST_COVER_RE.find(seg)?.groupValues?.get(1).orEmpty()),
                updated = updated
            )
        }
        .distinctBy { it.pathWord }
        .toList()

    /** 首页专区：按站点首页 `<div class="box">` 区块切分，取标题命中的专区条目 */
    private fun parseHomeSection(html: String, keyword: String): List<OnlineComic> =
        html.split(BOX_BLOCK_OPEN)
            .drop(1)
            .firstOrNull { block ->
                BOX_TITLE_RE.find(block.take(ITEM_BLOCK_MAX))?.groupValues?.get(1)?.contains(keyword) == true
            }
            ?.let { parseList(it) }
            .orEmpty()

    // ---------------------------------------------------------------- 推荐 / 分类页常量

    private val SECTION_UPDATE = 1
    private val SECTION_RANK = 2
    private val SECTION_NEW = 3

    private val GROUP_THEME = 1
    private val GROUP_ZONE = 4
    private val GROUP_STATUS = 5
    private val GROUP_SORT = 6

    /** 站点分类页的地区 / 进度 / 排序标签（slug 直接用于 URL 段） */
    private val AREAS: List<Pair<String, String>> = listOf(
        "guonei" to "国内",
        "riben" to "日本",
        "hanguo" to "韩国",
        "oumei" to "欧美"
    )
    private val STATES: List<Pair<String, String>> = listOf(
        "lianzai" to "连载",
        "wanjie" to "完结"
    )
    private val ORDERS: List<Pair<String, String>> = listOf(
        "views" to "热门人气",
        "update" to "更新时间"
    )

    /** 站点分类页题材标签（实测筛选区 slug，剔除站点自身重复 / 脏数据项） */
    private val THEMES: List<Pair<String, String>> = listOf(
        "rexue" to "热血",
        "xianxia" to "仙侠",
        "xuanhuan" to "玄幻",
        "dushi" to "都市",
        "maoxian" to "冒险",
        "wuxia" to "武侠",
        "gedou" to "格斗",
        "kehuan" to "科幻",
        "yineng" to "异能",
        "chongsheng" to "重生",
        "tuili" to "推理",
        "xuanyi" to "悬疑",
        "jingji" to "竞技",
        "gaoxiao" to "搞笑",
        "kongbu" to "恐怖",
        "shenghuo" to "生活",
        "xiaoyuan" to "校园",
        "lianai" to "恋爱",
        "baihe" to "百合",
        "danmei" to "耽美",
        "erciyuan" to "二次元",
        "mengxi" to "萌系",
        "weiniang" to "伪娘",
        "lishi" to "历史",
        "zhanzheng" to "战争",
        "xiandai" to "现代",
        "zongcai" to "总裁",
        "zhichang" to "职场",
        "juqing" to "剧情",
        "chuanyue" to "穿越",
        "nixi" to "逆袭",
        "qinqing" to "亲情",
        "danvzhu" to "大女主",
        "chunai" to "纯爱",
        "qihuan" to "奇幻",
        "shaonian" to "少年",
        "zhandou" to "战斗",
        "lingyi" to "灵异",
        "zhengnengliang" to "正能量",
        "fuchou" to "复仇",
        "qingchun" to "青春",
        "naodong" to "脑洞",
        "shehui" to "社会",
        "nvshen" to "女神",
        "tongren" to "同人",
        "jingsong" to "惊悚",
        "dongzuo" to "动作",
        "langman" to "浪漫",
        "mohuan" to "魔幻",
        "xitong" to "系统",
        "egao" to "恶搞",
        "jijia" to "机甲",
        "zhiyu" to "治愈",
        "lieqi" to "猎奇",
        "lizhi" to "励志",
        "gongdou" to "宫斗",
        "meishi" to "美食",
        "nuexin" to "虐心",
        "mori" to "末日",
        "gaotian" to "高甜",
        "ouxiang" to "偶像"
    )

    /** 列表块 / 首页区块解析用的固定片段与正则 */
    private val ITEM_BLOCK_OPEN = "<div class=\"item\">"
    private val BOX_BLOCK_OPEN = "<div class=\"box"
    private val ITEM_BLOCK_MAX = 1200
    private val LIST_ID_RE = Regex("""href="/(\d+)"""")
    private val LIST_TITLE_RE = Regex("""<div class="title">([\s\S]*?)</div>""")
    private val LIST_TITLE_ATTR_RE = Regex("""title="([^"]*)"""")
    private val LIST_COVER_RE = Regex("""data-original="([^"]*)"""")
    private val LIST_ROW_RE = Regex("""<div class="row">([\s\S]*?)</div>""")
    private val BOX_TITLE_RE = Regex("""<div class="title">([^<]*)</div>""")

    // ---------------------------------------------------------------- 解析

    private fun parseSearch(html: String): List<OnlineComic> = SEARCH_ITEM_RE.findAll(html)
        .mapNotNull { m ->
            val cid = m.groupValues[1].trim()
            if (cid.isEmpty()) return@mapNotNull null
            val title = clean(m.groupValues[4]).ifBlank {
                clean(m.groupValues[2]).removeSuffix("漫画")
            }
            OnlineComic(
                sourceId = id,
                pathWord = cid,
                title = title.ifBlank { "未命名" },
                cover = clean(m.groupValues[3]),
                updated = clean(m.groupValues[5]).let { if (it == "待更新") "" else it }
            )
        }
        .distinctBy { it.pathWord }
        .toList()

    private fun parseComic(cid: String, html: String): OnlineComic = OnlineComic(
        sourceId = id,
        pathWord = cid,
        title = firstMatch(TITLE_RE, html)
            .ifBlank { clean(firstMatch(PAGE_TITLE_RE, html)) }
            .ifBlank { "未命名" },
        author = firstMatch(AUTHOR_RE, html).removePrefix("作者：").removePrefix("作者:").trim(),
        cover = firstMatch(COVER_RE, html).ifBlank { firstMatch(COVER_ALT_RE, html) },
        theme = parseTheme(html),
        brief = firstMatch(BRIEF_RE, html),
        status = "",
        updated = firstMatch(UPDATED_RE, html).removePrefix("更新时间：").removePrefix("更新时间:").trim()
    )

    /** 题材：`<div class="tags">` 内多个 `<div class="item">`，以「·」连接 */
    private fun parseTheme(html: String): String {
        val block = THEME_BLOCK_RE.find(html)?.groupValues?.get(1) ?: return ""
        return THEME_ITEM_RE.findAll(block)
            .map { clean(it.groupValues[1]) }
            .filter { it.isNotEmpty() }
            .distinct()
            .joinToString("·")
    }

    /** 章节列表：站点按「第 1 话在前」升序渲染，解析后再按章节号排序兜底 */
    private fun parseChapters(html: String, cid: String): List<OnlineChapter> {
        val box = CHAPTER_BOX_RE.find(html)?.groupValues?.get(1) ?: return emptyList()
        return CHAPTER_ITEM_RE.findAll(box)
            .mapNotNull { m ->
                val no = m.groupValues[1].trim()
                val cname = clean(m.groupValues[2])
                if (no.isEmpty() || cname.isEmpty()) {
                    null
                } else {
                    OnlineChapter(uuid = no, name = cname, comicPathWord = cid) to
                        (no.toIntOrNull() ?: Int.MAX_VALUE)
                }
            }
            .sortedBy { it.second }
            .map { it.first }
            .distinctBy { it.uuid }
            .toList()
    }

    // ---------------------------------------------------------------- 详情页加载

    private suspend fun loadDetailPage(cid: String): String {
        val now = System.currentTimeMillis()
        synchronized(pageLock) {
            val html = cachedHtml
            if (cid == cachedId && html != null && now - cachedAt < PAGE_TTL_MS) return html
        }
        val html = Http.getText("$BASE/$cid/", headers)
        synchronized(pageLock) {
            cachedId = cid
            cachedHtml = html
            cachedAt = now
        }
        return html
    }

    // ---------------------------------------------------------------- 解密与文本工具

    /** 章节页 `var params = '<Base64>'`：前 16 字节为 IV，其余为 AES-128-CBC 密文（PKCS5 填充） */
    private fun decryptPayload(encoded: String): String {
        val raw = Base64.decode(encoded, Base64.DEFAULT)
        if (raw.size <= IV_LEN) throw SourceException("章节图片数据长度异常")
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(
            Cipher.DECRYPT_MODE,
            SecretKeySpec(MANHUA100_AES_KEY.toByteArray(Charsets.UTF_8), "AES"),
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

    /** 搜索页隐藏域 `<input ... name="__searchtoken__" ... value="...">` */
    private val TOKEN_TAG_RE = Regex("<input[^>]*__searchtoken__[^>]*>")
    private val VALUE_RE = Regex("value=\"([^\"]*)\"")

    /** 搜索结果条目：主链接（id + title 属性）→ 封面 data-original → 标题 → 最新章节 */
    private val SEARCH_ITEM_RE = Regex(
        """<a class="main" href="/(\d+)"[^>]*\btitle="([^"]*)"[\s\S]{0,600}?\bdata-original="([^"]*)"[\s\S]{0,400}?<div class="title">([\s\S]*?)</div>\s*<div class="row">([\s\S]*?)</div>"""
    )

    private val TITLE_RE = Regex("""<h1[^>]*class="title"[^>]*>([\s\S]*?)</h1>""")
    private val PAGE_TITLE_RE = Regex("""<title>([\s\S]*?)</title>""")
    private val AUTHOR_RE = Regex("""<span class="author">([\s\S]*?)</span>""")
    private val COVER_RE = Regex("<img[^>]*\\bsrc=\"([^\"]+)\"[^>]*class=\"bg\"")
    private val COVER_ALT_RE = Regex("<img[^>]*class=\"bg\"[^>]*\\bsrc=\"([^\"]+)\"")
    private val BRIEF_RE = Regex("""<div class="detail">([\s\S]*?)</div>""")
    private val UPDATED_RE = Regex("""<span class="time">([\s\S]*?)</span>""")
    private val THEME_BLOCK_RE = Regex("""<div class="tags">([\s\S]{0,600}?)</div>\s*</div>""")
    private val THEME_ITEM_RE = Regex("""<div class="item">([\s\S]*?)</div>""")
    private val CHAPTER_BOX_RE = Regex("""<div class="chapter-list">([\s\S]*?)</div>\s*</div>""")
    private val CHAPTER_ITEM_RE = Regex("""<a href="/\d+/(\d+)\.html"[^>]*>([\s\S]*?)</a>""")
    private val PARAMS_RE = Regex("""var\s+params\s*=\s*'([^']+)'""")

    private val TAG_RE = Regex("""<[^>]*>""")
    private val NUM_ENTITY_RE = Regex("""&#(\d+);""")
    private val WHITESPACE_RE = Regex("""\s+""")
}
