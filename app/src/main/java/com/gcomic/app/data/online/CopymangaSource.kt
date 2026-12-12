package com.gcomic.app.data.online

import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

/** 官方客户端下发的签名密钥（ASCII，HMAC-SHA256 的 key） */
private const val AUTH_SECRET = "3af08590311032efe0660550a0563a53"

/** 官方客户端固定上报的 umstring */
private const val AUTH_UMSTRING = "b4c89ca4104ea9a97750314d791520ac"

/**
 * 生成 `x-auth-signature`：`hex(HMAC-SHA256(key = AUTH_SECRET, msg = 秒级时间戳))`。
 * 与官方客户端 / venera 的 copy_manga.js 完全一致，时间戳随请求刷新。
 */
internal fun copymangaSign(timestamp: String): String {
    val mac = javax.crypto.Mac.getInstance("HmacSHA256")
    mac.init(javax.crypto.spec.SecretKeySpec(AUTH_SECRET.toByteArray(Charsets.UTF_8), "HmacSHA256"))
    val digest = mac.doFinal(timestamp.toByteArray(Charsets.UTF_8))
    val sb = StringBuilder(digest.size * 2)
    for (b in digest) sb.append(String.format(java.util.Locale.US, "%02x", b))
    return sb.toString()
}

/**
 * 设备指纹：站方会校验这几个字段的格式（`deviceinfo` = `NNNNNNNV-NNNN`、`device` = `XXN.XXXXXX.XXX`、
 * `pseudoid` = 16 位字母数字）。生成一次后本进程内复用，保持同一设备身份。
 */
private object CopymangaDevice {
    private val rnd = java.util.Random()

    val deviceInfo: String by lazy {
        String.format(java.util.Locale.US, "%07dV-%04d", rnd.nextInt(9_000_000) + 1_000_000, rnd.nextInt(9_000) + 1_000)
    }

    val device: String by lazy {
        fun alpha() = ('A' + rnd.nextInt(26))
        fun digit() = ('0' + rnd.nextInt(10))
        "${alpha()}${alpha()}${digit()}${alpha()}.${digit()}${digit()}${digit()}${digit()}${digit()}${digit()}.${digit()}${digit()}${digit()}"
    }

    val pseudoid: String by lazy {
        val chars = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
        (1..16).map { chars[rnd.nextInt(chars.length)] }.joinToString("")
    }
}

/**
 * 单条线路的探测结论。抽成独立的顶层纯逻辑，方便用站方真实报文做单测覆盖。
 */
internal enum class CopymangaLineState {
    /** 列表接口有漫画数据，且详情接口能返回 comic */
    AVAILABLE,

    /** 站方维护页 / 搬迁公告 */
    MAINTENANCE,

    /** 接口连通但没有漫画数据（空库线路，进页面必然空白） */
    EMPTY_DATA,

    /** 站方要求升级客户端（code=210），旧协议被拒 */
    NEED_UPGRADE,

    /** 其它 code 异常 */
    BAD_CODE,

    /** 返回的不是 JSON 数据页 */
    NOT_DATA
}

internal data class CopymangaLineCheck(
    val state: CopymangaLineState,
    val reason: String = "",
    val probePathWord: String = ""
)

/** 维护页 / 错误页判定：站方搬迁服务器期间返回「服務器升級中」静态页 */
internal fun copymangaLooksLikeMaintenance(text: String): Boolean {
    val lower = text.lowercase()
    return lower.contains("升級中") || lower.contains("升级中") ||
        lower.contains("維護") || lower.contains("维护") ||
        lower.contains("搬遷") || lower.contains("搬迁") ||
        lower.startsWith("<!doctype") || lower.startsWith("<html")
}

/**
 * 列表接口探测判据。
 *
 * 只认 `code == 200` 是不够的：2026-11-24 实测 `api.copy202602.com` 返回 200 但 `results.total = 0`、
 * `list` 为空，`api.copy202601.com` / `api.copy5000.com` 列表有数据但详情 `results = null`。
 * 这类线路会被「线路可用」误判后抢走 activeBase，造成推荐页空白、详情解析失败，即表现为「图源不可用」。
 */
internal fun copymangaCheckListPayload(text: String): CopymangaLineCheck {
    val trimmed = text.trimStart()
    if (!trimmed.startsWith("{")) {
        return if (copymangaLooksLikeMaintenance(trimmed)) {
            CopymangaLineCheck(CopymangaLineState.MAINTENANCE, "站点维护中")
        } else {
            CopymangaLineCheck(CopymangaLineState.NOT_DATA, "线路返回非数据页面")
        }
    }
    val json = runCatching { JSONObject(trimmed) }.getOrNull()
        ?: return CopymangaLineCheck(CopymangaLineState.NOT_DATA, "线路返回非数据页面")
    val code = json.optInt("code", -1)
    if (code == 210) return CopymangaLineCheck(CopymangaLineState.NEED_UPGRADE, "线路要求升级客户端（code=210）")
    if (code != 200) return CopymangaLineCheck(CopymangaLineState.BAD_CODE, "接口返回异常 code=$code")
    val list = json.optJSONObject("results")?.optJSONArray("list")
    val pathWord = list?.optJSONObject(0)?.optString("path_word", "").orEmpty()
    if (pathWord.isEmpty()) return CopymangaLineCheck(CopymangaLineState.EMPTY_DATA, "线路没有漫画数据")
    return CopymangaLineCheck(CopymangaLineState.AVAILABLE, probePathWord = pathWord)
}

/** 详情接口判据：`results` 为 null 的线路（列表有数据）不能算可用 */
internal fun copymangaDetailUsable(text: String): Boolean {
    val trimmed = text.trimStart()
    if (!trimmed.startsWith("{")) return false
    val json = runCatching { JSONObject(trimmed) }.getOrNull() ?: return false
    if (json.optInt("code", -1) != 200) return false
    return json.optJSONObject("results")?.optJSONObject("comic") != null
}

/** 站方风控拦截：`code=210` + 提示升级/异常访问。线路连通但被限流，不代表线路失效 */
internal fun copymangaIsRiskBlocked(text: String): Boolean {
    val trimmed = text.trimStart()
    if (!trimmed.startsWith("{")) return false
    val json = runCatching { JSONObject(trimmed) }.getOrNull() ?: return false
    return json.optInt("code", -1) == 210
}

/**
 * 解析 `/api/v3/system/network2` 下发的 API 节点。
 *
 * 实测报文：`results.api = [["mapi.hotmangasg.com","mapi.hotmangasd.com","mapi.hotmangasf.com"],
 * ["mapi.elfgjfghkk.club", ...]]` —— 二维「线路池」，只有展开池内全部域名才能拿到可用节点。
 * 同时兼容 `/api/v3/system/network` 的一维数组，以及元素为对象（host / domain / url）的形态。
 */
internal fun copymangaParseNodeDomains(text: String): List<String> {
    val trimmed = text.trimStart()
    if (!trimmed.startsWith("{")) return emptyList()
    val json = runCatching { JSONObject(trimmed) }.getOrNull() ?: return emptyList()
    if (json.optInt("code", -1) != 200) return emptyList()
    val api = json.optJSONObject("results")?.optJSONArray("api") ?: return emptyList()
    val domains = LinkedHashSet<String>()

    fun addNode(raw: String?) {
        val node = raw?.trim().orEmpty()
        if (node.isEmpty()) return
        domains.add(if (node.startsWith("http")) node.trimEnd('/') else "https://${node.trimEnd('/')}")
    }

    fun addElement(el: Any?) {
        when (el) {
            is JSONArray -> for (i in 0 until el.length()) addElement(el.opt(i))
            is JSONObject -> addNode(el.optString("host", el.optString("domain", el.optString("url", ""))))
            is String -> addNode(el)
            else -> Unit
        }
    }
    for (i in 0 until api.length()) addElement(api.opt(i))
    return domains.toList()
}

/**
 * 拷贝漫画（copymanga）图源。
 * 接口规范参照社区维护的扩展（liulifox233/copymanga、LittleSurvival/copymanga-copy20）。
 * 站点域名与接口路径会不定期更换，故内置多线路探测。
 */
class CopymangaSource(
    override val id: String = "copymanga",
    override val name: String = "拷贝漫画",
    customBase: String? = null
) : ComicSource {

    /** 站点域名经常更换：按顺序探测可用线路并缓存；导入图源提供的自定义线路优先 */
    private val BASE_CANDIDATES = listOfNotNull(
        customBase?.trim()?.trimEnd('/')?.takeIf { it.isNotEmpty() }
    ) + listOf(
        // 2026-11-24 实测（列表 /comics + 详情 /comic2 + 章节 + 图床四项全通才算可用）：
        // - api.manga2026.xyz：唯一全通线路，列表 total≈12.4 万、详情与章节正常、图床 sm.mangafunb.fun 可取图
        // - api.copy202601.com / api.copy5000.com：列表有数据（total≈5.6 万），但详情 /comic2 返回 results=null
        // - api.copy4000.com / mapi.copy4000.com：详情要求升级客户端（code=210），仅 network2 节点配置可用
        // - api.copy202602.com：列表 total=0（空库），mapi.copy202602.com 与 mapi.copy-manga.com 直接 404
        // - mapi.hotmangasg.com / mapi.hotmangasd.com / mapi.hotmangasf.com：连接或 TLS 握手超时
        // 因此可达且有数据的线路排在前面，其余保留作节点发现来源，探测时会被判据自动淘汰。
        // 2026-12-12 手机实测（同机同网络）：api.manga2026.xyz 在移动网络下 TLS 握手失败（curl 000），
        // 但站方 network2 下发的 mapi 节点全链路可用（列表 total≈12.4 万、中文搜索、详情 results.comic、
        // 章节 list 均正常），故把 mapi 节点提到最前，manga2026 保留给桌面/其它网络环境。
        "https://mapi.fgjfghkk.club",
        "https://mapi.elfgjfghkk.club",
        "https://api.manga2026.xyz",
        "https://api.copy202601.com",
        "https://api.copy5000.com",
        "https://api.copy4000.com",
        "https://api.copy202602.com",
        "https://mapi.hotmangasg.com"
    )

    /** 站点搬迁服务器期间的统一提示（站方公告原文：近几日会间歇出现部分功能停止或访问中断） */
    private val MAINTENANCE_MESSAGE =
        "拷贝漫画正在搬迁服务器，站方公告近几日会间歇出现功能停止或访问中断，请稍后重试，或在详情页切换其它图源"

    /** 单轮线路探测的总时间预算：并行探测，最多等这么久就给出结论，避免整页长时间空转 */
    private val PROBE_BUDGET_MS = 7_000L
    /** 单次探测请求的整体超时（DNS+连接+读取），保证协程结构能真正按时收尾 */
    private val PROBE_CALL_TIMEOUT_MS = 6_000L
    /** 探测被时间预算截断时的原因标记 */
    private val TIMEOUT_REASON = "线路探测超时"
    /** 单次节点发现请求的整体超时 */
    private val DISCOVER_CALL_TIMEOUT_MS = 4_000L
    /** 动态节点发现（network2）的总时间预算 */
    private val DISCOVER_BUDGET_MS = 4_000L
    /** 失败结论的复用时长：这段时间内重复进入页面直接复用上次错误，不再空等一轮探测 */
    private val FAILURE_TTL_MS = 20_000L

    @Volatile
    private var activeBase: String? = null
    private val baseMutex = Mutex()

    @Volatile
    private var recentFailure: Pair<Long, String>? = null

    /** 协议基线对齐官方 3.1.1（versionCode 83，platform=3）；旧 2.2.5 / platform=$PLATFORM 已不被站方认可 */
    private val APP_VERSION = "3.1.1"
    private val APP_VERSION_CODE = "83"
    private val PLATFORM = "3"
    private val UA = "COPY/$APP_VERSION"

    /**
     * 站方 2026-12 起对内容接口加了 `x-auth-signature` 校验（HMAC-SHA256，密钥随客户端下发）。
     * 只带静态头时：列表接口照常返回数据，但详情接口会静默返回 `results=null`、
     * 章节接口直接回纯文本 `error` —— 表现为「所有线路都探测不通」。
     * 这里按官方客户端算法现算时间戳签名，并把设备指纹类字段补齐。
     */
    private val apiHeaders: Map<String, String>
        get() = buildHeaders(CopymangaAuth.authorization())

    /**
     * 登录接口请求头：只按官方客户端最简一组字段（UA / 版本 / 平台 / webp / region）发。
     * 登录接口对签名头、设备指纹头和旧票据都很敏感，多带反而会被站点 WAF 直接 403；
     * 未登录时列表接口能正常 200，说明最简头部足以通过网关。
     */
    internal fun loginHeaders(): Map<String, String> = mapOf(
        "User-Agent" to UA,
        "Accept" to "application/json",
        "version" to APP_VERSION,
        "platform" to PLATFORM,
        "webp" to "1",
        "region" to "1",
        "Content-Type" to "application/x-www-form-urlencoded"
    )

    /** 线路候选池：App 内原生登录也要按同一顺序找可用线路 */
    internal fun apiHosts(): List<String> = BASE_CANDIDATES

    private fun buildHeaders(authorization: String): Map<String, String> {
        val now = java.util.Calendar.getInstance()
        val dt = String.format(
            java.util.Locale.US,
            "%04d.%02d.%02d",
            now.get(java.util.Calendar.YEAR),
            now.get(java.util.Calendar.MONTH) + 1,
            now.get(java.util.Calendar.DAY_OF_MONTH)
        )
        val ts = (System.currentTimeMillis() / 1000L).toString()
        val device = CopymangaDevice
        return mapOf(
            "User-Agent" to UA,
            "Accept" to "application/json",
            "source" to "copyApp",
            "platform" to PLATFORM,
            "version" to APP_VERSION,
            "versionCode" to APP_VERSION_CODE,
            "webp" to "1",
            "Referer" to "com.copymanga.app-$APP_VERSION",
            "region" to "1",
            "deviceinfo" to device.deviceInfo,
            "device" to device.device,
            "pseudoid" to device.pseudoid,
            "dt" to dt,
            "authorization" to authorization,
            "umstring" to AUTH_UMSTRING,
            "x-auth-timestamp" to ts,
            "x-auth-signature" to copymangaSign(ts)
        )
        }

    /** 图片请求头，供图片加载器复用 */
    override val imageHeaders = mapOf(
        "User-Agent" to UA,
        "Accept" to "image/avif,image/webp,image/apng,image/*,*/*;q=0.8",
        "Referer" to "com.copymanga.app-$APP_VERSION"
    )

    /**
     * 图床域名匹配：命中后图片加载器才会带上拷贝漫画的 UA / Referer，否则图床会拒绝出图。
     * 2026-11-24 实测章节图片实际落在 `sm.mangafunb.fun`（network2 下发的 static 为 `s3.mangafunb.fun`），
     * 故除历史域名外补齐 mangafunb 家族与搬迁后的 copy40xx / copy50xx 家族。
     */
    override fun matchesImageHost(url: String): Boolean =
        url.contains("mangacopy", true) ||
            url.contains("copymanga", true) ||
            url.contains("mangafun", true) ||
            url.contains("copy-manga", true) ||
            url.contains("manga2026", true) ||
            url.contains("2026copy", true) ||
            url.contains("2025copy", true) ||
            url.contains("copy20", true) ||
            url.contains("copy40", true) ||
            url.contains("copy50", true) ||
            url.contains("zaimanhua", true)

    // ---------------------------------------------------------------- 推荐 / 分类页

    /** 分类页说明：维度取自站点筛选页，结果为站点列表接口的真实数据 */
    override val categoryNotice: String =
        "分类维度（题材 / 地区 / 排序）取自站点筛选页，结果为站点列表接口的真实数据"

    /** 站点列表接口每页 21 条（与站点筛选页一致） */
    override val categoryPageSize: Int = 21

    /** 推荐分区每区条数 */
    private val recommendSectionSize = 12

    /** 推荐页的一个分区计划：[ordering] 为站点排序参数，[theme] 为题材 slug（null 表示不限） */
    private data class SectionPlan(
        val id: Int,
        val title: String,
        val ordering: String,
        val theme: String? = null
    )

    /**
     * 列表接口兜底分区：官方主页接口不可用时，用站点 `/api/v3/comics` 按不同排序 / 题材
     * 取真实数据撑起页面（各分区内容均为站点真实列表，不是本地拼凑）。
     */
    private fun sectionPlans(): List<SectionPlan> = listOf(
        SectionPlan(SECTION_RECOMMEND, "漫画推荐", "-popular"),
        SectionPlan(SECTION_HOT_UPDATE, "热门更新", "-datetime_updated"),
        SectionPlan(SECTION_HOT_THEME, "热血精选", "-popular", "rexue")
    )

    /**
     * 推荐页分区：优先复刻官方 App 主页（`/api/v3/h5/homeIndex?platform=$PLATFORM`，5 个运营位分区），
     * 接口失败或返回没有任何可用分区时，退回列表接口三分区方案，保证页面不空白。
     */
    override suspend fun recommendSections(): List<RecommendSection> {
        var homeError: Throwable? = null
        val home = runCatching { homeIndexSections() }
            .onFailure { homeError = it }
            .getOrNull()
        if (!home.isNullOrEmpty()) return home
        val fallback = fallbackSections()
        if (fallback.isNotEmpty()) return fallback
        // 主页与兜底分区都拿不到内容：把主页的真实失败原因抛给界面，避免只显示含糊的「没有返回内容」
        val e = homeError
        if (e is SourceException) throw e
        throw SourceException(e?.message ?: "拷贝漫画没有返回可展示的内容，请稍后重试")
    }

    /** 官方 App 主页数据 → 推荐分区（解析规则见 [CopymangaHomeIndex]） */
    private suspend fun homeIndexSections(): List<RecommendSection> {
        val json = getJson("/api/v3/h5/homeIndex?platform=$PLATFORM")
        ensureOk(json)
        return CopymangaHomeIndex.parse(json)
    }

    /** 兜底方案：站点列表接口按排序 / 题材取数，取不到内容的分区不展示 */
    private suspend fun fallbackSections(): List<RecommendSection> {
        val sections = mutableListOf<RecommendSection>()
        for (plan in sectionPlans()) {
            val comics = runCatching {
                listComics(
                    theme = plan.theme,
                    region = 0,
                    ordering = plan.ordering,
                    offset = 0,
                    limit = recommendSectionSize
                ).first
            }.getOrNull().orEmpty()
            if (comics.isEmpty()) continue
            sections.add(
                RecommendSection(
                    id = plan.id,
                    title = plan.title,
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

    /**
     * 推荐页单个分区「换一批」：仅兜底分区（列表接口方案）支持，按同一排序 / 题材向后翻一批
     * （站点真实分页）；官方主页运营位分区一律不支持换批（分区 swappable=false，界面不显示按钮），
     * 故这里对主页分区 id 返回 null，不本地打乱列表伪造「换一批」。
     */
    override suspend fun recommendSectionNext(section: RecommendSection, batch: Int): RecommendSection? {
        val plan = sectionPlans().firstOrNull { it.id == section.id } ?: return null
        val size = section.items.size.coerceIn(6, recommendSectionSize)
        val offset = batch.coerceAtLeast(1) * size
        val comics = runCatching {
            listComics(
                theme = plan.theme,
                region = 0,
                ordering = plan.ordering,
                offset = offset,
                limit = size
            ).first
        }.getOrNull().orEmpty()
        if (comics.isEmpty()) return null
        return section.copy(
            items = comics.map {
                RecommendItem(
                    id = it.pathWord,
                    title = it.title,
                    subtitle = it.author.ifBlank { it.updated },
                    cover = it.cover
                )
            }
        )
    }

    /** 分类页筛选维度：题材（站点筛选页的题材表）/ 地区 / 排序 */
    override suspend fun filterGroups(): List<FilterGroup> = listOf(
        FilterGroup(
            id = GROUP_THEME,
            title = "题材",
            tags = THEMES.mapIndexed { index, entry -> FilterTag(index + 1, entry.second) }
        ),
        FilterGroup(
            id = GROUP_ZONE,
            title = "地区",
            tags = listOf(FilterTag(REGION_KOREA, "韩国"), FilterTag(REGION_WEST, "欧美"))
        ),
        FilterGroup(
            id = GROUP_SORT,
            title = "排序",
            tags = listOf(
                FilterTag(SORT_UPDATED, "更新时间"),
                FilterTag(SORT_POPULAR, "人气"),
                FilterTag(SORT_OLDEST, "最早更新")
            )
        )
    )

    override fun filterValueOf(groupId: Int, query: FilterQuery): Int = when (groupId) {
        GROUP_THEME -> query.theme
        GROUP_ZONE -> query.zone
        GROUP_SORT -> query.extra
        else -> 0
    }

    override fun filterTagOf(groupId: Int, tagId: Int, query: FilterQuery): FilterQuery = when (groupId) {
        GROUP_THEME -> query.copy(theme = tagId)
        GROUP_ZONE -> query.copy(zone = tagId)
        GROUP_SORT -> query.copy(extra = tagId)
        else -> query
    }

    /** 分类页结果：站点列表接口分页拉取，各维度可组合 */
    override suspend fun filterList(query: FilterQuery, page: Int, size: Int): FilterPage {
        val theme = THEMES.getOrNull(query.theme - 1)?.first
        val (comics, total) = listComics(
            theme = theme,
            region = query.zone,
            ordering = orderingOf(query.extra),
            offset = (page.coerceAtLeast(1) - 1) * size.coerceAtLeast(1),
            limit = size.coerceAtLeast(1)
        )
        return FilterPage(comics, total)
    }

    /** 排序标签 → 站点 ordering 参数 */
    private fun orderingOf(tag: Int): String = when (tag) {
        SORT_POPULAR -> "-popular"
        SORT_OLDEST -> "datetime_updated"
        else -> "-datetime_updated"
    }

    /**
     * 站点列表接口：`/api/v3/comics`，返回 (漫画列表, 总数)。
     * [theme] 为题材 slug；[region] 为 1（韩国）/ 2（欧美），0 表示不限；[ordering] 为站点排序参数。
     */
    private suspend fun listComics(
        theme: String?,
        region: Int,
        ordering: String,
        offset: Int,
        limit: Int
    ): Pair<List<OnlineComic>, Int> {
        val url = StringBuilder("/api/v3/comics")
            .append("?limit=").append(limit.coerceIn(1, 60))
            .append("&offset=").append(offset.coerceAtLeast(0))
            .append("&ordering=").append(ordering)
            .append("&platform=$PLATFORM")
        theme?.takeIf { it.isNotBlank() }?.let {
            url.append("&theme=").append(URLEncoder.encode(it, "UTF-8"))
        }
        if (region > 0) url.append("&region=").append(region)

        val json = getJson(url.toString())
        ensureOk(json)
        val results = json.optJSONObject("results") ?: return emptyList<OnlineComic>() to 0
        val arr = results.optJSONArray("list") ?: JSONArray()
        val comics = (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            if (o.optString("path_word", "").isBlank()) null else parseComic(o)
        }
        return comics to results.optInt("total", 0)
    }

    private companion object {

        const val SECTION_RECOMMEND = 1
        const val SECTION_HOT_UPDATE = 2
        const val SECTION_HOT_THEME = 3

        const val GROUP_THEME = 1
        const val GROUP_ZONE = 4
        const val GROUP_SORT = 6

        const val REGION_KOREA = 1
        const val REGION_WEST = 2

        const val SORT_UPDATED = 1
        const val SORT_POPULAR = 2
        const val SORT_OLDEST = 3

        /**
         * 站点筛选页（`/comics`）实测得到的题材表：FilterTag.id 为下标 + 1，对应站点 theme 参数。
         * 站点题材为字符串 slug，本软件筛选维度用整型 id，故在源内做一次映射。
         */
        val THEMES: List<Pair<String, String>> = listOf(
            "aiqing" to "愛情",
            "huanlexiang" to "歡樂向",
            "maoxian" to "冒險",
            "qihuan" to "奇幻",
            "baihe" to "百合",
            "xiaoyuan" to "校园",
            "kehuan" to "科幻",
            "dongfang" to "東方",
            "danmei" to "耽美",
            "gedou" to "格鬥",
            "teenslove" to "TL",
            "shenghuo" to "生活",
            "qingxiaoshuo" to "轻小说",
            "qita" to "其他",
            "xuanyi" to "悬疑",
            "mengxi" to "萌系",
            "shengui" to "神鬼",
            "zhichang" to "职场",
            "zhiyu" to "治愈",
            "jiecao" to "节操",
            "sige" to "四格",
            "gaoxiao" to "搞笑",
            "changtiao" to "長條",
            "jingji" to "竞技",
            "mohuan" to "魔幻",
            "jianniang" to "舰娘",
            "weiniang" to "伪娘",
            "rexue" to "热血",
            "jingsong" to "惊悚",
            "meishi" to "美食",
            "xingzhuanhuan" to "性转换",
            "lizhi" to "励志",
            "hougong" to "後宮",
            "yinyuewudao" to "音乐舞蹈",
            "zhentan" to "侦探",
            "COLOR" to "彩色",
            "aa" to "AA",
            "yishijie" to "异世界",
            "lishi" to "历史",
            "chuanyue" to "穿越",
            "jizhan" to "机战",
            "zhanzheng" to "战争",
            "dushi" to "都市",
            "chongsheng" to "重生",
            "kongbu" to "恐怖",
            "shengcun" to "生存",
            "wuxia" to "武侠",
            "zhaixi" to "宅系",
            "zhuansheng" to "转生",
            "C98" to "C98",
            "fate" to "FATE",
            "Uncensored" to "無修正",
            "xianxia" to "仙侠",
            "loveLive" to "LoveLive",
            "zazhifuzengxiezhenji" to "雜誌附贈寫真集"
        )
    }

    override suspend fun search(keyword: String, offset: Int): List<OnlineComic> {
        val q = URLEncoder.encode(keyword, "UTF-8")
        val json = getJson("/api/v3/search/comic?q=$q&limit=30&offset=$offset&platform=$PLATFORM")
        ensureOk(json)
        val list = json.optJSONObject("results")?.optJSONArray("list") ?: return emptyList()
        return (0 until list.length()).mapNotNull { i ->
            list.optJSONObject(i)?.let { parseComic(it) }
        }
    }

    override suspend fun detail(pathWord: String): OnlineComicDetail {
        val json = getJson("/api/v3/comic2/$pathWord?platform=$PLATFORM")
        ensureOk(json)
        val results = json.optJSONObject("results") ?: throw noDataOnLine()
        val comicObj = results.optJSONObject("comic") ?: throw noDataOnLine()
        val comic = parseComic(comicObj)

        val groups = mutableListOf<OnlineGroup>()
        results.optJSONObject("groups")?.let { groupsObj ->
            val keys = groupsObj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val item = groupsObj.optJSONObject(key) ?: continue
                groups.add(
                    OnlineGroup(
                        name = item.optString("name", "默认"),
                        pathWord = item.optString("path_word", key),
                        count = item.optInt("comics_count", 0)
                    )
                )
            }
        }
        if (groups.isEmpty()) groups.add(OnlineGroup("默认", "default"))
        return OnlineComicDetail(comic, groups)
    }

    override suspend fun chapters(comic: OnlineComic, group: OnlineGroup): List<OnlineChapter> {
        val json = getJson(
            "/api/v3/comic/${comic.pathWord}/group/${group.pathWord}/chapters?platform=$PLATFORM&limit=500&offset=0"
        )
        ensureOk(json)
        val chapterResults = json.optJSONObject("results") ?: throw noDataOnLine()
        val list = chapterResults.optJSONArray("list") ?: return emptyList()

        val raw = (0 until list.length()).mapNotNull { i ->
            val o = list.optJSONObject(i) ?: return@mapNotNull null
            val uuid = o.optString("uuid", "")
            if (uuid.isEmpty()) return@mapNotNull null
            RawChapter(uuid, o.optString("name", "未命名"), o.optInt("index", -1))
        }
        // 接口返回即为「第 1 话在前」：有 index 时按 index 升序（第 1 话在前），否则保持原序
        val sorted = if (raw.isNotEmpty() && raw.all { it.index >= 0 }) {
            raw.sortedBy { it.index }
        } else {
            raw
        }
        return sorted.map { OnlineChapter(it.uuid, it.name, comic.pathWord) }
    }

    override suspend fun pages(chapter: OnlineChapter): ChapterPages {
        val json = getJson(
            "/api/v3/comic/${chapter.comicPathWord}/chapter/${chapter.uuid}?platform=$PLATFORM"
        )
        ensureOk(json)
        val results = json.optJSONObject("results") ?: throw noDataOnLine()

        val urls = mutableListOf<String>()
        results.optJSONObject("chapter")?.optJSONArray("contents")?.let { contents ->
            for (i in 0 until contents.length()) {
                val url = when (val el = contents.opt(i)) {
                    is JSONObject -> el.optString("url", "")
                    is String -> el
                    else -> ""
                }
                if (url.isNotEmpty()) urls.add(transformUrl(url))
            }
        }

        if (urls.isEmpty()) {
            val message = when {
                results.optBoolean("is_lock") -> "该章节已锁定，需要在拷贝漫画 App 内解锁"
                results.optBoolean("is_login") -> "该章节需要登录拷贝漫画账号"
                results.optBoolean("is_vip") -> "该章节为会员章节"
                results.optBoolean("is_banned") -> "该章节已被下架"
                else -> "未获取到图片（可能触发站点风控，稍后再试）"
            }
            return ChapterPages(emptyList(), locked = true, message = message)
        }
        return ChapterPages(urls)
    }

    /**
     * 取当前可用线路；未探测时逐条探测并缓存。
     *
     * 站点域名更换 + 服务器搬迁期会同时出现「源站宕机（CF 521）」与「内容接口返回维护页」两种失败，
     * 因此探测分两轮：
     * 1) 静态候选线路逐一探测；
     * 2) 若全部失败，向能连通的线路请求 `/api/v3/system/network2` 拉取站方最新节点域名
     *    （维护期该配置接口仍正常返回），把新域名并入候选再试一轮，实现域名变更自愈。
     */
    private suspend fun base(): String {
        activeBase?.let { return it }
        return baseMutex.withLock {
            activeBase?.let { return@withLock it }
            // 刚刚整轮探测失败过：短时间内直接复用结论，避免每次进页面 / 重试都空等一轮探测
            recentFailure?.let { (at, message) ->
                if (System.currentTimeMillis() - at < FAILURE_TTL_MS) throw SourceException(message)
            }
            val tried = LinkedHashSet<String>()
            val candidates = ArrayList(BASE_CANDIDATES)
            var maintenanceHost: String? = null
            var lastError: String? = null
            for (round in 0 until 2) {
                val batch = candidates.toList().filter { tried.add(it) }
                for ((candidate, result) in probeAll(batch)) {
                    when (result) {
                        is ProbeResult.Available -> {
                            activeBase = candidate
                            recentFailure = null
                            return@withLock candidate
                        }
                        is ProbeResult.Maintenance -> {
                            maintenanceHost = maintenanceHost ?: candidate
                            lastError = "站点维护中"
                        }
                        is ProbeResult.Unavailable -> {
                            // 只保留「最有说明力」的失败原因：DNS 解析失败 / 探测超时属于个别域名的噪声，
                            // 不能盖掉「详情接口无数据」「code=210」这类真正指向站方接口变化的原因，
                            // 否则用户看到的是误导性的「线路域名无法解析」。
                            if (reasonRank(result.reason) > reasonRank(lastError)) lastError = result.reason
                        }
                    }
                }
                if (round == 0) {
                    val hosts = if (maintenanceHost != null) {
                        listOf(maintenanceHost!!) + candidates
                    } else {
                        candidates.toList()
                    }
                    discoverNodes(hosts).forEach { node ->
                        if (node !in tried) candidates.add(node)
                    }
                }
            }
            val message = failureMessage(maintenanceHost, lastError)
            recentFailure = System.currentTimeMillis() to message
            throw SourceException(message)
        }
    }

    /**
     * 并行探测同一批线路：整体受 [PROBE_BUDGET_MS] 约束。
     * 逐条串行探测时，几个域名各自 15 秒连接超时叠加起来会让推荐页空转好几分钟，是「一直转圈 / 空白」的主因。
     */
    private suspend fun probeAll(candidates: List<String>): List<Pair<String, ProbeResult>> {
        if (candidates.isEmpty()) return emptyList()
        return coroutineScope {
            val deadline = System.currentTimeMillis() + PROBE_BUDGET_MS
            val jobs = candidates.map { candidate -> candidate to async { probe(candidate) } }
            val results = ArrayList<Pair<String, ProbeResult>>(jobs.size)
            for ((candidate, job) in jobs) {
                // 总预算按截止时间递减：并行探测的最坏耗时等于预算本身，而不是「预算 × 线路数」
                val remain = (deadline - System.currentTimeMillis()).coerceAtLeast(1L)
                val result = withTimeoutOrNull(remain) { job.await() }
                    ?: ProbeResult.Unavailable(TIMEOUT_REASON)
                results.add(candidate to result)
            }
            jobs.forEach { (_, job) -> job.cancel() }
            results
        }
    }

    /** 全部线路失败时的话术：区分「站点维护」与「线路异常」，让用户知道是站方问题而非本机网络 */
    private fun failureMessage(maintenanceHost: String?, lastError: String?): String {
        if (maintenanceHost != null) return MAINTENANCE_MESSAGE
        val reason = lastError.orEmpty()
        val httpCode = Regex("HTTP (\\d{3})").find(reason)?.groupValues?.get(1)
        if (reason.contains("详情接口无数据")) {
            return "拷贝漫画接口校验未通过（详情返回空数据），站点可能更新了客户端协议，请稍后重试，或在详情页切换其它图源"
        }
        return if (httpCode != null) {
            "拷贝漫画站方接口暂时不可用（HTTP $httpCode），站点可能正在迁移域名或维护，请稍后重试，或在详情页切换其它图源"
        } else {
            "拷贝漫画连不上（${classifyReason(reason)}），请稍后重试或在详情页切换其它图源"
        }
    }

    /**
     * 失败原因的「信息量」排序：数值越大越能说明问题。
     * DNS 解析失败往往只发生在个别旧域名上（如已停用的 mapi.hotmangasg.com），
     * 若让它盖掉「详情接口无数据」这类真正原因，用户会收到完全误导的提示。
     */
    private fun reasonRank(reason: String?): Int = when {
        reason.isNullOrBlank() -> 0
        reason == TIMEOUT_REASON -> 1
        reason.contains("Unable to resolve host", ignoreCase = true) -> 2
        reason.contains("timeout", ignoreCase = true) -> 2
        reason.contains("Failed to connect", ignoreCase = true) -> 2
        else -> 3
    }

    /** 把底层异常串归一成中文短句：既不让英文报错直接暴露给用户，也避免被通用错误映射二次改写 */
    private fun classifyReason(reason: String): String = when {
        reason.isBlank() -> "所有线路均无响应"
        reason == TIMEOUT_REASON -> "所有线路均无响应"
        reason.contains("Unable to resolve host", ignoreCase = true) -> "线路域名无法解析"
        reason.contains("timeout", ignoreCase = true) -> "线路连接超时"
        reason.contains("Failed to connect", ignoreCase = true) -> "无法建立连接"
        reason.contains("Connection reset", ignoreCase = true) -> "连接被站点重置"
        reason.contains("非数据页面") -> "线路返回站点公告页面"
        else -> reason
    }

    /**
     * 单线路探测：区分「可用 / 维护中 / 不可用」三种结果，便于给出准确提示。
     *
     * 判据分两段（只测列表接口会把「空库 / 详情坏掉」的线路误判为可用）：
     * 1) 列表接口要有真实漫画数据，并取回一个 path_word；
     * 2) 用该 path_word 打一次详情接口，`results.comic` 存在才算真正可用。
     */
    private suspend fun probe(candidate: String): ProbeResult = try {
        val listText = Http.getText(
            "$candidate/api/v3/comics?limit=1&offset=0&ordering=-popular&platform=$PLATFORM",
            apiHeaders,
            PROBE_CALL_TIMEOUT_MS
        )
        val check = copymangaCheckListPayload(listText)
        when (check.state) {
            CopymangaLineState.AVAILABLE -> {
                val detailText = Http.getText(
                    "$candidate/api/v3/comic2/${check.probePathWord}?platform=$PLATFORM",
                    apiHeaders,
                    PROBE_CALL_TIMEOUT_MS
                )
                when {
                    copymangaDetailUsable(detailText) -> ProbeResult.Available
                    // code=210 是站方对「详情 / 代码库」接口的风控：线路本身通、搜索也正常，但详情拿不到数据。
                    // 这类线路不能算可用（否则会被选中成为 activeBase，导致详情恒报 210），
                    // 也不能整个淘汰掉——只跳过本轮，留给别的请求（如搜索）使用。
                    copymangaIsRiskBlocked(detailText) -> ProbeResult.Unavailable("站点风控 code=210（详情接口被限制）")
                    else -> ProbeResult.Unavailable("详情接口无数据")
                }
            }
            CopymangaLineState.MAINTENANCE -> ProbeResult.Maintenance
            else -> ProbeResult.Unavailable(check.reason)
        }
    } catch (e: Exception) {
        ProbeResult.Unavailable(e.message ?: e.javaClass.simpleName)
    }

    /**
     * 动态节点发现：站方在 `/api/v3/system/network2` 下发当前 API 节点（`results.api` 为域名数组），
     * 站点换域名后无需发版即可自动跟随。维护期该接口一般仍返回 200。
     */
    private suspend fun discoverNodes(hosts: List<String>): List<String> {
        if (hosts.isEmpty()) return emptyList()
        return coroutineScope {
            val deadline = System.currentTimeMillis() + DISCOVER_BUDGET_MS
            val jobs = hosts.map { host -> async { fetchNodes(host) } }
            var found: List<String> = emptyList()
            for (job in jobs) {
                val remain = (deadline - System.currentTimeMillis()).coerceAtLeast(1L)
                val nodes = withTimeoutOrNull(remain) { job.await() }.orEmpty()
                if (nodes.isNotEmpty() && found.isEmpty()) found = nodes
            }
            jobs.forEach { it.cancel() }
            found
        }
    }

    /**
     * 向单个线路要一次节点配置；解析失败按「没有」处理，不打断整轮探测。
     * 节点解析规则见 [copymangaParseNodeDomains]（二维线路池需全部展开）。
     */
    private suspend fun fetchNodes(host: String): List<String> = runCatching {
        val text = Http.getText("$host/api/v3/system/network2?platform=$PLATFORM", apiHeaders, DISCOVER_CALL_TIMEOUT_MS)
        copymangaParseNodeDomains(text)
    }.getOrDefault(emptyList()).distinct()

    /** 维护页 / 错误页判定（规则见 [copymangaLooksLikeMaintenance]） */
    private fun looksLikeMaintenance(text: String): Boolean = copymangaLooksLikeMaintenance(text)

    private sealed interface ProbeResult {
        object Available : ProbeResult
        object Maintenance : ProbeResult
        data class Unavailable(val reason: String) : ProbeResult
    }

    /** 线路失效时清空缓存，下一个请求会重新探测 */
    private fun invalidateBase() {
        activeBase = null
    }

    /**
     * 线路返回 code=200 但 `results` 为空（实测 copy202601 / copy5000 即如此）：
     * 不把这个空响应当成「数据解析失败」抛给用户，而是清掉当前线路缓存，
     * 下一个请求会自动改走其它候选线路。
     */
    private fun noDataOnLine(): SourceException {
        invalidateBase()
        return SourceException("当前线路没有返回数据，已切换线路，请重试")
    }

    /** 带一次线路重试的接口请求；返回维护页 / 非数据页面时给出明确提示，不再抛 JSON 解析异常 */
    private suspend fun getJson(path: String): JSONObject = try {
        val t1 = Http.getText(base() + path, apiHeaders)
        android.util.Log.d("CopymangaDbg", "GET $path -> ${t1.take(500)}")
        parseJson(t1)
    } catch (e: Exception) {
        if (e is SourceException) {
            android.util.Log.d("CopymangaDbg", "ERR $path -> ${e.message}")
            throw e
        }
        invalidateBase()
        val t2 = Http.getText(base() + path, apiHeaders)
        android.util.Log.d("CopymangaDbg", "GET-retry $path -> ${t2.take(500)}")
        parseJson(t2)
    }

    private fun parseJson(text: String): JSONObject {
        val trimmed = text.trimStart()
        if (!trimmed.startsWith("{")) {
            throw SourceException(
                if (looksLikeMaintenance(trimmed)) MAINTENANCE_MESSAGE else "接口返回异常：不是有效数据"
            )
        }
        return JSONObject(trimmed)
    }

    private data class RawChapter(val uuid: String, val name: String, val index: Int)

    private fun parseComic(o: JSONObject): OnlineComic {
        val authors = mutableListOf<String>()
        o.optJSONArray("author")?.let { arr ->
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.optString("name", "")?.takeIf { it.isNotEmpty() }?.let { authors.add(it) }
            }
        }
        val themes = mutableListOf<String>()
        o.optJSONArray("theme")?.let { arr ->
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.optString("name", "")?.takeIf { it.isNotEmpty() }?.let { themes.add(it) }
            }
        }
        return OnlineComic(
            sourceId = id,
            pathWord = o.optString("path_word", ""),
            title = o.optString("name", ""),
            author = authors.joinToString(" / "),
            cover = o.optString("cover", ""),
            theme = themes.joinToString("·"),
            brief = o.optString("brief", ""),
            status = o.optString("status", ""),
            updated = o.optString("last_update_chapter_name", o.optString("datetime_updated", ""))
        )
    }

    /** 将缩略图地址换成高清图地址（.c800x.webp / .h800x.webp -> 1500 宽大图） */
    private fun transformUrl(raw: String): String {
        val url = raw.trim()
        val match = Regex("\\.([ch])\\d+x\\.([A-Za-z0-9]+)$", RegexOption.IGNORE_CASE).find(url) ?: return url
        val size = match.groupValues[1]
        val ext = match.groupValues[2]
        return url.replaceRange(match.range, ".${size}1500x.$ext")
    }

    private fun ensureOk(json: JSONObject) {
        val code = json.optInt("code", -1)
        if (code != 200) {
            val msg = when (code) {
                210 -> {
                    // 当前线路的详情 / 代码库接口被站方风控：清掉缓存，让下一次请求改走其它线路
                    invalidateBase()
                    "当前线路被拷贝漫画站点限制（code=210），已切换其它线路，请重试"
                }
                -1 -> "接口返回格式异常"
                else -> "接口错误（code=$code）"
            }
            throw SourceException(msg)
        }
    }
}
