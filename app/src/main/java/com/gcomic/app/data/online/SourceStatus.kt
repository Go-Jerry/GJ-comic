package com.gcomic.app.data.online

/**
 * 图源连通性状态表（静态维护，仅用于 UI 提示）
 *
 * 依据：2026-11-27 对工程内 19 个在线图源做的本机网络复测结论
 *       （区分「真下线 / 域名污染 / 站点风控」三类，逐个记录可访问性）
 * 用途：只在「图源管理」页给用户一个「暂时不能连接」的轻提示，
 *       不参与任何请求逻辑，不影响条目开关、点击与拖动。
 *
 * 维护约定：
 * 1. key 为脚本 key（不带 venera_ / custom_ 前缀），与 SourceAccess 的归一化规则一致；
 * 2. 站点恢复、或改走代理 / 登录后可正常访问时，请同步修改本表，并在对应行右侧注释新的复测日期；
 * 3. 不在本表中的图源视为「暂无异常结论」，不显示任何标记；
 *    mxs、wnacg 已于 2026-11-26 修正默认域名 / 自定义域名并实测在线，故刻意不标记。
 */
object SourceStatus {

    /** 三类状态：需代理（网络受限）、需登录或站点风控、待复核 */
    enum class State { PROXY, LOGIN, REVIEW }

    // 需代理 / 当前网络直连受限：域名可解析但连接超时、被重置或返回 403，翻墙后可访问
    // 复测日期：2026-11-27
    private val proxyKeys: Set<String> = setOf(
        "mangabz",
        "ccc",
        "ehentai",
        "hitomi",
        "jcomic",
        "manhuagui",
        "manwaba",
        "nhentai",
        "hcomic",
        "hot_manga",
        "komiic"
    )

    // 需登录或站点风控：域名在线，但匿名请求被要求登录 / 返回风控或限制页
    // 复测日期：2026-11-27
    private val loginKeys: Set<String> = setOf(
        "comic_walker",
        "mycomic",
        "ykmh"
    )

    // 待复核：复测时通时不通，尚不能判断是站点问题还是本地线路问题，需要再测几轮
    // 复测日期：2026-11-27
    private val reviewKeys: Set<String> = setOf(
        "mh18",
        "kavita"
    )

    /** 返回图源状态；未收录的图源返回 null（不显示标记） */
    fun of(sourceId: String): State? {
        val key = normalize(sourceId)
        return when {
            key in proxyKeys -> State.PROXY
            key in loginKeys -> State.LOGIN
            key in reviewKeys -> State.REVIEW
            else -> null
        }
    }

    /** 标签文案中的类别后缀 */
    fun category(state: State): String = when (state) {
        State.PROXY -> "需代理"
        State.LOGIN -> "需登录"
        State.REVIEW -> "待复核"
    }

    /** 去掉 webview / 脚本源前缀，统一按脚本 key 判定 */
    private fun normalize(sourceId: String): String =
        sourceId.removePrefix("venera_").removePrefix("custom_")
}
