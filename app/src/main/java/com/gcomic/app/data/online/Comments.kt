package com.gcomic.app.data.online

import android.content.Context
import java.net.URLEncoder

/**
 * 评论来源。
 *
 * - [available] = true：该站点有可直接读取 / 发表的公开评论接口，能作为真实评论源；
 * - [available] = false：该站点没有可匿名访问的评论接口，界面保留入口但不可选，
 *   并把 [note] 里的实测原因显示给用户（不做伪造数据）。
 */
data class CommentSource(
    val id: String,
    val name: String,
    val available: Boolean,
    /** 状态说明：可用时写接口情况，不可用时写实测原因 */
    val note: String = "",
    /**
     * 原站评论入口模板：站点自带的搜索页地址，`%s` 为 URL 编码后的书名。
     * 该来源没有可读的评论接口时，界面用它提供「在原站查看」——打开站点搜索同名漫画，
     * 由站点自己渲染评论，避免伪造任何评论数据。为空表示站点没有可用的网页搜索页。
     */
    val webSearch: String = "",
    /**
     * 评论列表是否支持排序切换。站点接口没有排序参数时置 false，
     * 界面不再显示「最新 / 最热」开关（点了也不会变），改为一行说明按站点默认顺序展示。
     */
    val sortable: Boolean = true
) {
    /** 书名 → 原站搜索页地址；没有网页搜索页时返回 null */
    fun webUrl(title: String): String? {
        val tpl = webSearch.trim()
        if (tpl.isEmpty()) return null
        val kw = URLEncoder.encode(title.trim(), "UTF-8")
        return tpl.replace("%s", kw)
    }
}

/** 评论目标：评论统一落到评论来源站点（再漫画）里的同一部漫画上 */
data class CommentTarget(
    val pathWord: String,
    val title: String,
    /** true = 与详情页书名完全同名；false = 取搜索首条近似结果 */
    val sameTitle: Boolean
)

/** 评论排序方式（取值为站点接口的 sortBy 真实取值：1=最新、2=最热） */
enum class CommentSort(val label: String, val apiValue: Int) {
    LATEST("最新", 1),
    HOTTEST("最热", 2)
}

/**
 * 评论数据入口：按「评论来源」分发到各图源实现，并统一登录态 / 登录提示文案。
 *
 * 设计约定：
 * - 评论列表是公开数据，未登录也能读取；
 * - 发送评论需要该来源站点的登录态，未登录时界面显示「点击登录发送评论」并跳该来源的网页登录页；
 * - 登录态复用 [SourceLogin]（与图源请求同一份 Cookie），不额外维护账号密码。
 */
object Comments {

    /** 默认评论来源（再漫画） */
    const val DEFAULT_SOURCE = "zaimanhua"

    /** 未登录时底部输入区展示的提示文案（点击进入该来源登录页） */
    const val LOGIN_HINT = "点击登录发送评论"

    /**
     * 可切换的评论来源列表。
     *
     * 现状（均为按站点接口实测得到的结论，不做占位式伪造）：
     * - 再漫画：`v4api/m/comment/list` 与发表接口可直接用 Cookie 中的 token 调用，是唯一可读写来源；
     * - 拷贝漫画：`/api/v3/roasts` 返回 404，站点已下线公开评论接口；
     * - 漫画人：详情页由 dm5 壳页渲染，无评论数据接口；
     * - 腾讯动漫：评论走 QQ / 微信登录态接口，匿名请求拿不到评论体；
     * - 哔哩哔哩漫画：评论接口需登录，匿名请求返回 code=99；
     * - 滴滴漫画：详情页评论区为 mccms 登录框占位（评论数为 0），`/index/ajax/comment` 实测 404，无公开列表接口。
     *
     * 不可用来源都带 [CommentSource.webSearch]：界面给出「在原站查看」，用站点自己的搜索页
     * 打开同名漫画由站点渲染评论，既满足看评论的诉求，又不编造数据。
     */
    val sources: List<CommentSource> = listOf(
        CommentSource(
            id = "zaimanhua",
            name = "再漫画",
            available = true,
            note = "公开评论接口，可查看与发表"
        ),
        CommentSource(
            id = "picacomic",
            name = "哔咔漫画",
            available = true,
            note = "网页版评论接口，未登录可读；发表走哔咔网页版登录态",
            // 哔咔网页版评论列表接口不接受排序参数，只能按站点默认顺序（最新在前）
            sortable = false
        ),
        CommentSource(
            id = "copymanga",
            name = "拷贝漫画",
            available = false,
            note = "站点已下线公开评论接口（/api/v3/roasts 404）",
            webSearch = "https://www.copymanga.site/search?q=%s"
        ),
        CommentSource(
            id = "manhuaren",
            name = "漫画人",
            available = false,
            note = "详情页无评论数据接口",
            webSearch = "https://www.manhuaren.com/search/?keywords=%s"
        ),
        CommentSource(
            id = "tencent",
            name = "腾讯动漫",
            available = true,
            note = "站点讨论区评论，未登录可读；发表需 QQ / 微信登录"
        ),
        CommentSource(
            id = "bilibili",
            name = "哔哩哔哩漫画",
            available = true,
            note = "漫画分区评论接口（type=22），未登录可读热门；翻页与发表需登录"
        ),
        CommentSource(
            id = "didimh",
            name = "滴滴漫画",
            available = false,
            note = "详情页评论区只有登录框占位（评论数恒为 0），评论接口实测 404",
            webSearch = "https://www.didimh.com/d4c?searchkey=%s"
        ),
        CommentSource(
            id = "baozimh",
            name = "包子漫画",
            available = false,
            note = "站点无独立评论接口，评论区由前端脚本渲染，需登录态",
            webSearch = "https://cn.webmota.com/search?q=%s"
        )
    )

    fun source(sourceId: String): CommentSource =
        sources.firstOrNull { it.id == sourceId } ?: sources.first()

    /** 该来源是否已接入（未在列表里的图源一律视为未接入，不再兜底成再漫画的可用状态） */
    fun isAvailable(sourceId: String): Boolean =
        sources.firstOrNull { it.id == sourceId }?.available == true

    /** 未接入来源的统一异常（带上列表里的实测原因，便于界面直接展示） */
    private fun unsupported(sourceId: String): SourceException {
        val s = sources.firstOrNull { it.id == sourceId }
        val name = s?.name ?: Sources.byId(sourceId)?.name ?: "该图源"
        return SourceException(
            when {
                s == null || s.note.isBlank() -> "「$name」的评论暂未接入"
                else -> "「${s.name}」的评论暂未接入：${s.note}"
            }
        )
    }

    // ------------------------------------------------------------------ 登录态

    /**
     * 该评论来源当前是否可发送评论。
     *
     * 判定标准：站点 Cookie 已保存（[SourceLogin.isLoggedIn]）**且** 能从 Cookie 中解析出
     * 发送评论接口要求的 `token`。只有 Cookie 没有 token 时，发送必然被站点拒绝
     * （接口返回 `errno=99 请先登录`），因此这里一并判为未登录，避免用户点了发送才报错。
     */
    fun canSend(context: Context, sourceId: String): Boolean {
        if (!isAvailable(sourceId)) return false
        return when (sourceId) {
            // 哔咔漫画：登录态在网页版 WebView 的本地存储里，这里读不到，先放开输入；
            // 真未登录时网页评论页只有登录框，发送会被拦下并提示先去网页版登录
            "picacomic" -> true
            // 哔哩哔哩漫画：发表接口要求 csrf（取自 Cookie 里的 bili_jct）
            "bilibili" -> !cookieValue(context, sourceId, "bili_jct").isNullOrBlank()
            // 腾讯动漫：发表走 QQ / 微信授权登录态（uin / p_skey 之类由站点下发）
            "tencent" -> !cookieValue(context, sourceId, "uin").isNullOrBlank() ||
                !cookieValue(context, sourceId, "p_skey").isNullOrBlank() ||
                !cookieValue(context, sourceId, "skey").isNullOrBlank() ||
                !cookieValue(context, sourceId, "wxuin").isNullOrBlank()
            else -> !token(context, sourceId).isNullOrBlank()
        }
    }

    private fun cookies(context: Context, sourceId: String): String? =
        runCatching { SourceLogin.cookieFor(context, sourceId) }.getOrNull()

    /** 发送评论所需的 Bearer token（取自站点 Cookie，已去掉可能存在的 `Bearer ` 前缀后统一补回） */
    fun token(context: Context, sourceId: String): String? {
        val raw = cookieValue(context, sourceId, "token") ?: return null
        val trimmed = raw.removePrefix("Bearer ").removePrefix("bearer ").trim()
        return trimmed.ifBlank { null }
    }

    /** 站点登录后下发的客户端标识（无则返回空串，接口允许留空） */
    fun clientId(context: Context, sourceId: String): String =
        cookieValue(context, sourceId, "clientId")
            ?: cookieValue(context, sourceId, "client_id")
            ?: ""

    /** 从 Cookie 串里取某个键的值（Cookie 串形如 `a=1; b=2`） */
    private fun cookieValue(context: Context, sourceId: String, key: String): String? {
        val cookie = cookies(context, sourceId) ?: return null
        val hit = cookie.split(';')
            .map { it.trim() }
            .firstOrNull { it.startsWith("$key=") }
            ?: return null
        return hit.substringAfter('=').trim().takeIf { it.isNotEmpty() }
    }

    // ------------------------------------------------------------------ 数据读取 / 发送

    /**
     * 把当前详情页的漫画映射到「评论来源」里的同一部作品。
     *
     * - 评论来源就是本页图源（如哔咔漫画看哔咔评论、再漫画看再漫画评论）→ 直接用原 [pathWord]；
     * - 评论来源为再漫画、本页是别的图源 → 用书名到再漫画搜索，优先**完全同名**
     *   （比较时忽略空白、大小写与书名里的括号补充说明），没有完全同名则取首条近似结果；
     * - 评论来源为哔咔漫画、本页是别的图源 → 同样按书名到哔咔搜索同名作品；
     * - 搜不到任何结果 → 抛异常，由界面提示「暂无评论」，不做伪造数据。
     */
    suspend fun resolveTarget(
        sourceId: String,
        pathWord: String,
        title: String,
        commentSourceId: String = DEFAULT_SOURCE
    ): CommentTarget {
        // 评论就在本站（图源与评论源同一个）：落点与详情页是同一部作品，无需跨站匹配
        if (commentSourceId == sourceId) return CommentTarget(pathWord, title, true)
        val keyword = title.trim()
        if (keyword.isEmpty()) throw SourceException("这本书没有书名，无法匹配评论")
        val siteName = source(commentSourceId).name
        val hits = when (commentSourceId) {
            DEFAULT_SOURCE -> (Sources.byId(DEFAULT_SOURCE) as? ZaimanhuaSource
                ?: throw SourceException("评论来源不可用")).search(keyword, 0)

            "picacomic" -> (Sources.byId("picacomic") as? PicacomicSource
                ?: throw SourceException("评论来源不可用")).search(keyword, 0)

            else -> throw SourceException("「$siteName」暂不支持跨图源匹配评论")
        }
        if (hits.isEmpty()) throw SourceException("$siteName 暂未收录《$keyword》，暂无评论")
        val key = normalizeTitle(keyword)
        val exact = hits.firstOrNull { normalizeTitle(it.title) == key }
        val picked = exact ?: hits.first()
        return CommentTarget(picked.pathWord, picked.title, exact != null)
    }

    /** 书名归一化：去空白 / 全角空格、去书名里的括号补充说明、统一小写，用于同名比对 */
    internal fun normalizeTitle(raw: String): String = raw
        .replace(Regex("[\\s\\u3000]+"), "")
        .replace(Regex("[（(【\\[][^）)】\\]]*[）)】\\]]"), "")
        .lowercase()

    /**
     * 拉取评论列表。
     *
     * @param pathWord 漫画详情标识（与详情页一致）；内部换算成站点数字 id 再请求评论接口
     * @param page 从 1 开始
     */
    suspend fun list(
        sourceId: String,
        pathWord: String,
        page: Int,
        size: Int,
        sort: CommentSort
    ): CommentPage {
        val src = Sources.byId(sourceId)
            ?: throw SourceException("评论来源不可用")
        return when (src) {
            is ZaimanhuaSource -> src.commentList(pathWord, page, size, sort.apiValue)
            is PicacomicSource -> src.commentList(pathWord, page, size, sort.apiValue)
            is TencentComicSource -> src.commentList(pathWord, page, size, sort.apiValue)
            is BilibiliComicSource -> src.commentList(pathWord, page, size, sort.apiValue)
            else -> throw unsupported(sourceId)
        }
    }

    /** 发送评论；未登录或站点拒绝时抛 [SourceException]（message 已是可读文案） */
    suspend fun send(
        context: Context,
        sourceId: String,
        pathWord: String,
        content: String,
        title: String = "",
        toCommentId: Long = 0L
    ) {
        val text = content.trim()
        if (text.isEmpty()) throw SourceException("评论内容不能为空")
        if (!isAvailable(sourceId)) throw unsupported(sourceId)
        when (val src = Sources.byId(sourceId) ?: throw SourceException("评论来源不可用")) {
            is PicacomicSource -> src.postComment(pathWord, text)
            is TencentComicSource -> src.postComment(pathWord, text, title)
            is BilibiliComicSource -> {
                val csrf = cookieValue(context, sourceId, "bili_jct")
                    ?: throw SourceException("哔哩哔哩漫画发表评论需要账号登录态，本图源已不提供登录入口")
                src.postComment(pathWord, text, csrf)
            }
            is ZaimanhuaSource -> {
                val token = token(context, sourceId) ?: throw SourceException("请先登录再发表评论")
                src.postComment(
                    pathWord = pathWord,
                    content = text,
                    token = token,
                    clientId = clientId(context, sourceId),
                    toCommentId = toCommentId
                )
            }
            else -> throw unsupported(sourceId)
        }
    }
}
