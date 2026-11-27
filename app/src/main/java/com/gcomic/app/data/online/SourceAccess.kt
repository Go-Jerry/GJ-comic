package com.gcomic.app.data.online

/**
 * 图源访问门槛（登录 / 网络）提示。
 *
 * 推荐页、分类页、搜索页加载失败时，如果该图源属于「要登录」或「要翻墙」的站点，
 * 就在「加载失败」下方补一行说明文字，并给出可点的登录入口，避免用户对着
 * 一句「加载失败」不知道下一步该做什么。
 *
 * 判定依据只有两条，不做猜测：
 * - [loginKeys]：脚本 / 图源本身提供登录能力、且站点把内容放在登录之后；
 * - [proxyKeys]：本机实测直连超时、连接被重置或返回 403 的站点。
 */
data class AccessHint(
    /** 站点要求先登录 */
    val needsLogin: Boolean = false,
    /** 站点当前网络下打不开，需要代理 */
    val needsProxy: Boolean = false,
    /** 额外说明（可选） */
    val note: String = ""
)

object SourceAccess {

    /** 站点把内容放在登录之后，需要先登录再浏览 */
    private val loginKeys: Set<String> = setOf(
        "baihehui",   // 百合会：未登录只能看版块列表，图源阅读需登录态
        "komiic",     // komiic：登录后才能看完整章节
        "mycomic",    // MYCOMIC：登录后才出内容，且登录页有人机验证
        "ehentai",    // e-hentai：表站可看，里站 / 部分画廊需登录
        "ccc"         // CCC追漫台：阅读需登录
    )

    /** 本机实测直连超时 / 连接被重置 / 403 的站点，正常需要代理才能打开 */
    private val proxyKeys: Set<String> = setOf(
        "hitomi",
        "jcomic",
        "komiic",
        "mxs",
        "wnacg",
        "jm",
        "hcomic",
        "nhentai",
        "manhuagui",
        "manwaba",
        "hot_manga",
        "ehentai",
        "ccc",
        "goda",
        "mh1234",
        "ykmh",
        "mycomic"
    )

    private const val LOGIN_NOTE = "该图源需要登录：点下方「登录」在站点页面登录一次，登录态保存后返回本页重试。"
    private const val PROXY_NOTE = "该站点在当前网络下打不开（连接超时 / 被重置 / 403），需要开启代理（翻墙）后再打开。"
    private const val NETWORK_NOTE = "连接失败：该站点在当前网络下打不开，若已登录可尝试开启代理（翻墙）后重试。"

    /** 去掉 webview / 脚本源前缀，统一按脚本 key 判定 */
    private fun normalize(sourceId: String): String =
        sourceId.removePrefix("venera_").removePrefix("custom_")

    fun hintOf(sourceId: String): AccessHint {
        val key = normalize(sourceId)
        return AccessHint(
            needsLogin = key in loginKeys,
            needsProxy = key in proxyKeys
        )
    }

    /** 错误文本看起来是网络层失败（超时 / 重置 / DNS / 403 / 5xx） */
    fun isNetworkFailure(message: String?): Boolean {
        if (message.isNullOrBlank()) return false
        val m = message.lowercase()
        val words = listOf(
            "超时", "timeout", "timed out", "unable to resolve", "unknownhost", "nodename nor servname",
            "connection reset", "reset by peer", "连接重置", "已被对方重置",
            "failed to connect", "connect failed", "connection refused", "连接被拒绝",
            "network is unreachable", "no route to host", "broken pipe", "eof",
            "sslhandshake", "handshake failed", "certpathvalidator",
            "403", "429", "502", "503", "504", "520", "521", "522",
            "请求失败", "网络异常", "无法连接"
        )
        return words.any { m.contains(it) }
    }

    /**
     * 失败页要补在「加载失败」下方的说明文字。
     *
     * @param sourceId 图源 id
     * @param error 图源抛出的错误文本
     */
    fun failureNote(sourceId: String, error: String?): String? {
        val hint = hintOf(sourceId)
        val parts = ArrayList<String>(2)
        if (hint.needsLogin) parts.add(LOGIN_NOTE)
        if (hint.needsProxy) parts.add(PROXY_NOTE)
        if (parts.isEmpty() && isNetworkFailure(error)) parts.add(NETWORK_NOTE)
        if (hint.note.isNotBlank()) parts.add(hint.note)
        return if (parts.isEmpty()) null else parts.joinToString("\n")
    }

    /** 失败页是否给登录入口：站点要求登录，或该图源本身提供了登录方式 */
    fun shouldOfferLogin(sourceId: String, loginable: Boolean): Boolean =
        hintOf(sourceId).needsLogin || loginable
}
