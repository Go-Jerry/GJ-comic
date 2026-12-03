package com.gcomic.app.data.online.script

import android.content.Context
import com.gcomic.app.data.online.ChapterPages
import com.gcomic.app.data.online.ComicSource
import com.gcomic.app.data.online.FilterGroup
import com.gcomic.app.data.online.FilterPage
import com.gcomic.app.data.online.FilterQuery
import com.gcomic.app.data.online.FilterTag
import com.gcomic.app.data.online.Http
import com.gcomic.app.data.online.OnlineChapter
import com.gcomic.app.data.online.OnlineComic
import com.gcomic.app.data.online.OnlineComicDetail
import com.gcomic.app.data.online.OnlineGroup
import com.gcomic.app.data.online.RecommendItem
import com.gcomic.app.data.online.RecommendSection
import com.gcomic.app.data.online.SourceException
import com.gcomic.app.data.online.js.VeneraEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * 用 Venera 脚本实现的图源。
 *
 * Venera 的图源是「一个 js 文件 + 一套宿主 API」，脚本自己负责抓页面、解析 HTML、
 * 拼接口签名，宿主只提供 http / cookie / html / convert 等基础能力。这里把这套脚本
 * 直接接到 GJ comic 的 [ComicSource] 接口上，因此：
 * - 官方仓库里的 Venera 源脚本可以原样使用（[builtInFile] 指向 assets 内的脚本）；
 * - 用户自己写的 Venera 脚本也能照同样的方式导入（[scriptText] 走本地文件）。
 *
 * 脚本能力边界完全由脚本自身决定：脚本没实现分类 / 排行榜时，对应入口自然为空，
 * 不会返回伪造数据。
 */
/** 分类页最多展示的筛选维度数（受 FilterQuery 五个槽位限制） */
private const val MAX_FILTER_GROUPS = 5

class VeneraComicSource(
    override val id: String,
    override val name: String,
    /** 脚本内部登记的源 key（Venera 以 key 区分源） */
    val scriptKey: String,
    val version: String = "",
    /** 站点首页，用于给章节图补 Referer，绕开常见防盗链 */
    val siteUrl: String = "",
    /** assets 内脚本路径（内置源） */
    private val builtInFile: String? = null,
    /** 本地脚本内容（用户自定义源） */
    private val scriptText: String = "",
    /** 是否由用户自定义添加 */
    val custom: Boolean = false
) : ComicSource {

    override val paginated: Boolean get() = true
    override val pageSize: Int get() = 30

    /** 脚本源不区分「外部仓库扩展」，它们是可以真正运行的实现 */
    override val external: Boolean get() = false

    private val detailCache = ConcurrentHashMap<String, JSONObject>()
    private val scriptCache = ConcurrentHashMap<String, String>()

    /** 脚本 `category` 定义的解析缓存（分类组元数据） */
    private val categoryMeta = ConcurrentHashMap<String, JSONObject>()

    /** 分类组序号 → 脚本 category.parts 索引 */
    private val categoryPartIndex = ConcurrentHashMap<Int, Int>()

    /** 分类组序号 → 组内 tags 对应的 categories 索引 */
    private val categoryTagIndex = ConcurrentHashMap<Int, List<Int>>()

    // ------------------------------------------------------------------ 脚本装配

    private suspend fun script(): String = withContext(Dispatchers.IO) {
        scriptCache[id]?.let { return@withContext it }
        val text = when {
            scriptText.isNotBlank() -> scriptText
            builtInFile != null -> {
                val context = Http.appContextOrNull() ?: throw SourceException("「$name」加载失败：应用上下文未就绪")
                readAsset(context, builtInFile)
            }
            else -> throw SourceException("「$name」没有可用的脚本内容")
        }
        if (text.isBlank()) throw SourceException("「$name」的脚本内容为空")
        scriptCache[id] = text
        text
    }

    private fun readAsset(context: Context, path: String): String =
        runCatching { context.assets.open(path).bufferedReader().use { it.readText() } }
            .getOrElse { throw SourceException("「$name」脚本缺失（$path）：${it.message}") }

    /**
     * 取脚本自报的源信息（含 settings 设置项结构），用于「图源设置」界面。
     *
     * 引擎里已有缓存就直接用；没有则先注入脚本。整个过程不抛异常：设置界面拿不到结构时
     * 只是不显示设置入口，不应该让图源管理页崩掉。
     */
    suspend fun sourceMeta(): VeneraEngine.SourceMeta? {
        VeneraEngine.cached(scriptKey)?.let { return it }
        val code = runCatching { script() }.getOrElse { return null }
        return runCatching { VeneraEngine.ensureSource(scriptKey, code) }.getOrNull()
    }

    private suspend fun invoke(action: String, args: JSONObject = JSONObject()): JSONObject {
        val code = script()
        try {
            // 首次调用时才真正把脚本注入引擎，之后命中引擎内的已加载缓存
            if (VeneraEngine.cached(scriptKey) == null) VeneraEngine.ensureSource(scriptKey, code)
        } catch (e: Exception) {
            throw SourceException("「$name」脚本加载失败：${e.message ?: e.javaClass.simpleName}")
        }
        val raw = try {
            VeneraEngine.call(scriptKey, action, args)
        } catch (e: SourceException) {
            throw e
        } catch (e: Exception) {
            throw SourceException("「$name」执行失败：${e.message ?: e.javaClass.simpleName}")
        }
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed == "null") return JSONObject()
        return runCatching { JSONObject(trimmed) }.getOrElse {
            throw SourceException("「$name」返回了无法解析的数据")
        }
    }


    /**
     * 把脚本给的图片地址补成绝对地址。
     * 多数脚本直接返回完整 URL，但 hitomi / jcomic 这类会漏出 /path 形式或 //host 形式，
     * 直接丢给图片加载器会变成空图（推荐页没封面、阅读页没图）。
     */
    private fun absImage(u: String): String {
        val s = u.trim()
        if (s.isEmpty()) return s
        if (s.startsWith("//")) return "https:$s"
        if (s.startsWith("http")) return s
        val base = runCatching { siteUrl }.getOrNull().orEmpty().trimEnd('/')
        if (base.isEmpty()) return s
        return if (s.startsWith("/")) base + s else "$base/$s"
    }

    // ------------------------------------------------------------------ 搜索

    override suspend fun search(keyword: String, offset: Int): List<OnlineComic> {
        val page = offset / pageSize + 1
        val result = invoke("search", JSONObject().put("keyword", keyword).put("page", page))
        val arr = result.optJSONArray("comics") ?: return emptyList()
        val list = ArrayList<OnlineComic>(arr.length())
        for (i in 0 until arr.length()) {
            val c = arr.optJSONObject(i) ?: continue
            val pathWord = c.optString("id")
            val title = c.optString("title")
            if (pathWord.isBlank() || title.isBlank()) continue
            list.add(
                OnlineComic(
                    sourceId = id,
                    pathWord = pathWord,
                    title = title,
                    author = subTitleOf(c),
                    cover = c.optString("cover").let { absImage(it) },
                    theme = tagsOf(c),
                    brief = c.optString("description"),
                    status = c.optString("status"),
                    updated = c.optString("updateTime")
                )
            )
        }
        return list
    }

    private fun tagsOf(json: JSONObject): String {
        val arr = json.optJSONArray("tags") ?: return json.optString("tags")
        val out = ArrayList<String>(arr.length())
        for (i in 0 until arr.length()) {
            val t = arr.optString(i)
            if (t.isNotBlank()) out.add(t)
        }
        return out.joinToString(" / ")
    }

    // ------------------------------------------------------------------ 详情 / 章节

    /** 脚本 Comic 对象字段为 subTitle；宿主桥接的 JSON 可能为 null，此处统一兜底并兼容大小写。 */
    private fun subTitleOf(o: JSONObject): String {
        val v = o.optString("subTitle").ifBlank { o.optString("subtitle") }
        if (v.isNotBlank() && v != "null") return v
        // 详情接口没有 subTitle，作者放在 tags 的 Author 里
        val tags = o.optJSONObject("tags") ?: return ""
        for (name in listOf("Author", "Author(s)", "作者")) {
            val arr = tags.optJSONArray(name) ?: continue
            val first = arr.optString(0)
            if (first.isNotBlank()) return first
        }
        return ""
    }

    override suspend fun detail(pathWord: String): OnlineComicDetail {
        val data = detailData(pathWord)
        val comic = OnlineComic(
            sourceId = id,
            pathWord = pathWord,
            title = data.optString("title"),
            author = subTitleOf(data),
            cover = data.optString("cover").let { absImage(it) },
            theme = tagsOf(data),
            brief = data.optString("description"),
            status = data.optString("status"),
            updated = data.optString("updateTime")
        )
        val groups = groupArray(data)
        val result = ArrayList<OnlineGroup>(groups.length())
        for (i in 0 until groups.length()) {
            val g = groups.optJSONObject(i) ?: continue
            val groupName = g.optString("name").ifBlank { "正文" }
            val count = g.optJSONArray("chapters")?.length() ?: 0
            result.add(OnlineGroup(name = groupName, pathWord = groupName, count = count))
        }
        if (result.isEmpty()) {
            // 单篇章源（如 hitomi 一个画廊就是一话、jcomic 一部作品直接给图）：
            // 脚本只回了作品信息没给章节结构，这里补一个「全一话」，
            // 章节 id 直接用作品 id —— 这类脚本的图片接口本来就按作品 id 取图。
            result.add(OnlineGroup(name = "正文", pathWord = "正文", count = 1))
        }
        return OnlineComicDetail(comic = comic, groups = result)
    }

    override suspend fun chapters(comic: OnlineComic, group: OnlineGroup): List<OnlineChapter> {
        val data = detailData(comic.pathWord)
        val groups = groupArray(data)
        val target = if (group.pathWord.isBlank()) 0 else {
            var found = -1
            for (i in 0 until groups.length()) {
                val g = groups.optJSONObject(i) ?: continue
                val n = g.optString("name").ifBlank { "正文" }
                if (n == group.pathWord) {
                    found = i
                    break
                }
            }
            if (found >= 0) found else 0
        }
        val chapterArr = groups.optJSONObject(target)?.optJSONArray("chapters")
        if (chapterArr == null || chapterArr.length() == 0) {
            // 单篇章源兜底：脚本没给章节时，用「作品 id + 自身 id」合成唯一一话，
            // 这样推荐页点进去至少能看到封面、标题和可读的图（hitomi / jcomic 都属于这种）。
            return listOf(
                OnlineChapter(
                    uuid = encodeUuid(comic.pathWord, comic.pathWord),
                    name = "全一话",
                    comicPathWord = comic.pathWord
                )
            )
        }
        val chapters = chapterArr
        val list = ArrayList<OnlineChapter>(chapters.length())
        for (i in 0 until chapters.length()) {
            val c = chapters.optJSONObject(i) ?: continue
            val cid = c.optString("id")
            if (cid.isBlank()) continue
            list.add(
                OnlineChapter(
                    // uuid 里同时带上漫画 id 与章节 id：Venera 脚本的 loadEp 需要这两个参数
                    uuid = encodeUuid(comic.pathWord, cid),
                    name = c.optString("name").ifBlank { "第 ${i + 1} 话" },
                    comicPathWord = comic.pathWord
                )
            )
        }
        return list
    }

    override suspend fun pages(chapter: OnlineChapter): ChapterPages {
        val (comicId, epId) = decodeUuid(chapter.uuid, chapter.comicPathWord)
        val data = invoke(
            "pages",
            JSONObject().put("comicId", comicId).put("epId", epId).put("chapterId", epId)
        )
        val arr = data.optJSONArray("images") ?: JSONArray()
        val urls = ArrayList<String>(arr.length())
        for (i in 0 until arr.length()) {
            val u = absImage(arr.optString(i))
            if (u.isNotBlank()) urls.add(u)
        }
        if (urls.isEmpty()) {
            return ChapterPages(
                urls = emptyList(),
                locked = true,
                message = data.optString("message").ifBlank { "脚本没有返回该章节的图片" }
            )
        }
        return ChapterPages(urls = urls)
    }

    private fun encodeUuid(comicId: String, epId: String): String = "$comicId\u0001$epId"

    private fun decodeUuid(uuid: String, fallbackComicId: String): Pair<String, String> {
        val parts = uuid.split('\u0001')
        return if (parts.size == 2) parts[0] to parts[1] else fallbackComicId to uuid
    }

    private suspend fun detailData(pathWord: String): JSONObject {
        detailCache[pathWord]?.let { return it }
        val data = invoke("detail", JSONObject().put("id", pathWord))
        rememberDetail(pathWord, data)
        return data
    }

    private fun rememberDetail(key: String, data: JSONObject) {
        if (detailCache.size > 24) {
            detailCache.keys.take(detailCache.size - 24).forEach { detailCache.remove(it) }
        }
        detailCache[key] = data
    }

    private fun groupArray(data: JSONObject): JSONArray = data.optJSONArray("chapters") ?: JSONArray()

    // ------------------------------------------------------------------ 推荐 / 分类

    override suspend fun recommendSections(): List<RecommendSection> {
        val data = invoke("explore", JSONObject().put("page", 1))
        val sections = data.optJSONArray("sections") ?: return emptyList()
        val out = ArrayList<RecommendSection>(sections.length())
        for (i in 0 until sections.length()) {
            val s = sections.optJSONObject(i) ?: continue
            val comics = s.optJSONArray("comics") ?: continue
            val items = ArrayList<RecommendItem>(comics.length())
            for (j in 0 until comics.length()) {
                val c = comics.optJSONObject(j) ?: continue
                val cid = c.optString("id")
                val title = c.optString("title")
                if (cid.isBlank() || title.isBlank()) continue
                items.add(
                    RecommendItem(
                        id = cid,
                        title = title,
                        subtitle = subTitleOf(c),
                        cover = c.optString("cover").let { absImage(it) }
                    )
                )
            }
            if (items.isEmpty()) continue
            out.add(
                RecommendSection(
                    id = out.size,
                    title = s.optString("title").ifBlank { "推荐" },
                    items = items
                )
            )
        }
        return out
    }

    override suspend fun filterGroups(): List<FilterGroup> = buildFilterGroups()

    override suspend fun filterList(query: FilterQuery, page: Int, size: Int): FilterPage =
        loadCategoryComics(query, page, size)

    override fun filterValueOf(groupId: Int, query: FilterQuery): Int = categoryValue(groupId, query)

    /** 脚本一次只接受一个 category，因此这里做成单选：点某组标签即清空其它组 */
    override fun filterTagOf(groupId: Int, tagId: Int, query: FilterQuery): FilterQuery =
        withCategoryValue(groupId, tagId, FilterQuery())

    private fun categoryValue(groupId: Int, query: FilterQuery): Int = when (groupId) {
        0 -> query.theme
        1 -> query.zone
        2 -> query.status
        3 -> query.cate
        else -> query.extra
    }

    private fun withCategoryValue(groupId: Int, value: Int, query: FilterQuery): FilterQuery =
        when (groupId) {
            0 -> query.copy(theme = value)
            1 -> query.copy(zone = value)
            2 -> query.copy(status = value)
            3 -> query.copy(cate = value)
            else -> query.copy(extra = value)
        }

    /**
     * 分类维度：读取脚本 `category.parts`（Venera 的分类定义）。
     * 每个 part 一组维度，组内 tags 即该 part 的 `categories`；
     * 脚本没有 `category` 定义时返回空列表，界面显示「该源暂无分类」，不伪造数据。
     */
    private suspend fun buildFilterGroups(): List<FilterGroup> {
        val data = runCatching { categoriesMeta() }.getOrElse { return emptyList() }
        val parts = data.optJSONArray("parts") ?: return emptyList()
        categoryPartIndex.clear()
        categoryTagIndex.clear()
        val groups = ArrayList<FilterGroup>()
        for (i in 0 until parts.length()) {
            if (groups.size >= MAX_FILTER_GROUPS) break
            val p = parts.optJSONObject(i) ?: continue
            val arr = p.optJSONArray("categories") ?: continue
            val indexes = ArrayList<Int>()
            val tags = ArrayList<FilterTag>()
            for (j in 0 until arr.length()) {
                val nm = arr.optString(j).trim()
                if (nm.isEmpty()) continue
                // 首项通常是脚本自带的「全部 / All」，界面已有「全部」按钮，去掉避免重复
                if (tags.isEmpty() && isAllLabel(nm)) continue
                tags.add(FilterTag(tags.size + 1, nm))
                indexes.add(j)
            }
            if (tags.isEmpty()) continue
            val gid = groups.size
            categoryPartIndex[gid] = i
            categoryTagIndex[gid] = indexes
            groups.add(
                FilterGroup(
                    id = gid,
                    title = p.optString("name").ifBlank { "分类" },
                    tags = tags
                )
            )
        }
        return groups
    }

    /** 按选中的 category + param 调脚本 `categoryComics.load` 分页；itemType=search 的 part 走站内搜索 */
    private suspend fun loadCategoryComics(query: FilterQuery, page: Int, size: Int): FilterPage {
        val data = categoriesMeta()
        val parts = data.optJSONArray("parts") ?: JSONArray()
        var groupId = -1
        var tagId = 0
        for (g in 0 until MAX_FILTER_GROUPS) {
            val v = categoryValue(g, query)
            if (v > 0) {
                groupId = g
                tagId = v
                break
            }
        }
        val partIdx = (if (groupId >= 0) categoryPartIndex[groupId] else 0) ?: 0
        val part = parts.optJSONObject(partIdx) ?: parts.optJSONObject(0)
            ?: throw SourceException("「$name」脚本未提供分类接口")
        val cats = part.optJSONArray("categories") ?: JSONArray()
        if (cats.length() == 0) throw SourceException("「$name」的分类列表为空")
        val indexes = if (groupId >= 0) categoryTagIndex[groupId] else null
        val rawIdx = if (tagId > 0 && indexes != null && tagId - 1 < indexes.size) indexes[tagId - 1] else 0
        val idx = rawIdx.coerceIn(0, cats.length() - 1)
        val categoryName = cats.optString(idx)
        val params = part.optJSONArray("categoryParams") ?: JSONArray()
        val param = if (idx < params.length()) params.optString(idx) else categoryName
        val args = JSONObject()
            .put("category", categoryName)
            .put("param", part.optString("groupParam").ifBlank { param })
            .put("itemType", part.optString("itemType").ifBlank { "category" })
            .put("page", page.coerceAtLeast(1))
            // 部分脚本会读 options[0] / options[1] 当排序、状态参数，给空串让它走站点默认
            .put("options", JSONArray().put("").put(""))
        val res = invoke("categoryComics", args)
        val arr = res.optJSONArray("comics") ?: JSONArray()
        val comics = ArrayList<OnlineComic>(arr.length())
        for (i in 0 until arr.length()) {
            val c = arr.optJSONObject(i) ?: continue
            val pathWord = c.optString("id")
            if (pathWord.isBlank()) continue
            comics.add(
                OnlineComic(
                    sourceId = id,
                    pathWord = pathWord,
                    title = c.optString("title").ifBlank { "未命名" },
                    author = subTitleOf(c),
                    cover = c.optString("cover").let { absImage(it) },
                    theme = tagsOf(c),
                    brief = c.optString("description")
                )
            )
        }
        // 脚本多返回 maxPage；据此估算总数，让分类页的「加载更多」判断有依据
        val maxPage = res.optInt("maxPage", 0)
        val total = if (maxPage > 0) maxPage * size.coerceAtLeast(1) else 0
        return FilterPage(comics, total)
    }

    private fun isAllLabel(name: String): Boolean {
        val n = name.trim().lowercase()
        return n == "全部" || n == "全部作品" || n == "all" || n == "すべて"
    }

    private suspend fun categoriesMeta(): JSONObject = withContext(Dispatchers.IO) {
        categoryMeta[id] ?: invoke("categories", JSONObject()).also { categoryMeta[id] = it }
    }

    // ------------------------------------------------------------------ 图片请求头

    override val imageHeaders: Map<String, String>
        get() {
            val origin = originOf(siteUrl) ?: return emptyMap()
            return mapOf("Referer" to "$origin/", "User-Agent" to Http.MOBILE_UA)
        }

    override fun matchesImageHost(url: String): Boolean {
        val siteHost = hostOf(siteUrl) ?: return false
        val imgHost = hostOf(url) ?: return false
        if (imgHost == siteHost) return true
        val a = baseDomain(siteHost)
        val b = baseDomain(imgHost)
        return a.isNotBlank() && (a == b || b.endsWith(".$a"))
    }

    private fun hostOf(url: String): String? = runCatching {
        val u = java.net.URI(url)
        u.host?.lowercase()
    }.getOrNull()

    private fun originOf(url: String): String? = runCatching {
        val u = java.net.URI(url)
        if (u.scheme == null || u.host == null) null else "${u.scheme}://${u.host}"
    }.getOrNull()

    /** 取注册域名（xxx.com / xxx.com.cn 这类两级后缀保留三段） */
    private fun baseDomain(host: String): String {
        val parts = host.split('.')
        if (parts.size <= 2) return host
        val last = parts.last()
        val second = parts[parts.size - 2]
        val twoLevelSuffix = last.length == 2 && second in setOf("com", "net", "org", "gov", "edu", "co")
        val keep = if (twoLevelSuffix) 3 else 2
        return parts.takeLast(keep).joinToString(".")
    }

    companion object {
        /** 用户自定义脚本的存放目录 */
        fun customDir(context: Context): File = File(context.filesDir, "venera_sources")

        /**
         * 照 Venera「自行添加图源」的方式导入一份脚本：
         * 首行 `// {"name":"...","key":"...","url":"..."}` 为元数据，文件名按 key 生成，
         * 落盘到 files/venera_sources/<key>.js 后即与内置源同权使用。
         */
        fun importScript(context: Context, text: String, fallbackName: String = ""): Result<VeneraComicSource> = runCatching {
            val body = text.trim().replace("\r\n", "\n")
            require(body.length > 20) { "脚本内容过短，可能不是有效的 Venera 图源脚本" }
            val dir = customDir(context)
            if (!dir.isDirectory && !dir.mkdirs()) error("无法创建脚本目录")
            val metaLine = body.lineSequence().firstOrNull().orEmpty().trim().removePrefix("//").trim()
            val meta = runCatching { JSONObject(metaLine) }.getOrElse { JSONObject() }
            val rawKey = meta.optString("key").ifBlank {
                meta.optString("name").ifBlank { fallbackName.ifBlank { "custom" } }
            }
            val key = rawKey
                .filter { it.isLetterOrDigit() || it == '_' || it == '-' }
                .ifBlank { "custom" }
            val target = File(dir, "$key.js")
            target.writeText(body)
            // 图源清单变了：让按站点地址生成的登录配置重新登记一次，新脚本才有登录入口
            com.gcomic.app.data.online.SourceLogin.invalidateDynamic()
            VeneraComicSource(
                id = "venera_" + target.nameWithoutExtension,
                name = meta.optString("name").ifBlank { target.nameWithoutExtension },
                scriptKey = meta.optString("key").ifBlank { target.nameWithoutExtension },
                version = meta.optString("version"),
                siteUrl = VeneraSources.pickSiteUrl(meta.optString("url"), body),
                scriptText = body,
                custom = true
            )
        }

        /** 删除用户导入的脚本文件 */
        fun deleteCustom(context: Context, source: VeneraComicSource): Boolean {
            val dir = customDir(context)
            val names = listOf(source.scriptKey, source.id.removePrefix("venera_")).filter { it.isNotBlank() }
            names.forEach { name ->
                val f = File(dir, "$name.js")
                if (f.isFile) {
                    val deleted = f.delete()
                    if (deleted) com.gcomic.app.data.online.SourceLogin.invalidateDynamic()
                    return deleted
                }
            }
            return false
        }

        fun listCustom(context: Context): List<VeneraComicSource> {
            val dir = customDir(context)
            if (!dir.isDirectory) return emptyList()
            return dir.listFiles { f -> f.isFile && f.name.endsWith(".js") }
                ?.sortedBy { it.name }
                ?.mapNotNull { file ->
                    runCatching {
                        val meta = readMeta(file)
                        VeneraComicSource(
                            id = "venera_" + file.nameWithoutExtension,
                            name = meta.optString("name").ifBlank { file.nameWithoutExtension },
                            scriptKey = meta.optString("key").ifBlank { file.nameWithoutExtension },
                            version = meta.optString("version"),
                            siteUrl = VeneraSources.pickSiteUrl(meta.optString("url"), file.readText()),
                            scriptText = file.readText(),
                            custom = true
                        )
                    }.getOrNull()
                } ?: emptyList()
        }

        /** 脚本第一行的元数据注释（Venera 脚本约定：首行 // {"name":...}） */
        fun readMeta(file: File): JSONObject {
            val first = runCatching { file.bufferedReader().use { it.readLine() } }.getOrNull().orEmpty()
            val json = first.trim().removePrefix("//").trim()
            return runCatching { JSONObject(json) }.getOrElse { JSONObject() }
        }
    }
}
