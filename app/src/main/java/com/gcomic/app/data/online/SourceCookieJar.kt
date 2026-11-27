package com.gcomic.app.data.online

import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.Headers
import okhttp3.HttpUrl
import java.util.concurrent.ConcurrentHashMap

/**
 * 把内置 WebView 登录保存的站点 Cookie 接到统一网络层 [Http] 上：
 * 每次请求按域名（含子域名）取出 [SourceLogin] 里保存的 Cookie 拼成 Cookie 头，
 * 于是「登录一次，之后该图源的所有请求自动携带登录态」（搜索 / 详情 / 章节 / 图片一并生效）。
 *
 * 另外提供 [putExtra] 登记「图源自己拿到的补充 Cookie」（如哔哩哔哩漫画风控必需的
 * buvid3 / buvid4，由站点 finger/spi 接口下发）。这些补充值同样按域名（含子域名）匹配，
 * 与登录 Cookie 合并后一次性发出，避免两处都写 Cookie 头互相覆盖。
 *
 * 只读不回写：登录态仅由登录页（WebView）产生，避免 OkHttp 拿到的匿名响应 Cookie
 * 反向覆盖用户登录态。
 */
object SourceCookieJar : CookieJar {

    /** 域名后缀 → 补充 Cookie 串（如 `bilibili.com` → `buvid3=…; buvid4=…`） */
    private val extra: MutableMap<String, String> = ConcurrentHashMap()

    /** 登记某域名（含子域名）要额外携带的 Cookie */
    fun putExtra(host: String, cookie: String) {
        val key = host.lowercase().trim()
        if (key.isEmpty() || cookie.isBlank()) return
        extra[key] = cookie.trim()
    }

    /** 取该主机命中的全部补充 Cookie（按域名后缀匹配：`manga.bilibili.com` 命中 `bilibili.com`） */
    private fun extraFor(host: String): String {
        val target = host.lowercase()
        return extra.entries
            .filter { (domain, _) -> target == domain || target.endsWith(".$domain") }
            .map { it.value }
            .joinToString("; ")
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val merged = merge(SourceLogin.cookieHeaderFor(url.host), extraFor(url.host))
        if (merged.isEmpty()) return emptyList()
        return runCatching {
            Cookie.parseAll(url, Headers.Builder().add("Cookie", merged).build())
        }.getOrDefault(emptyList())
    }

    /** 合并登录 Cookie 与补充 Cookie，按 cookie 名去重（登录态在前，先到先得） */
    private fun merge(loginCookie: String?, extraCookie: String): String {
        val pairs = LinkedHashMap<String, String>()
        listOf(loginCookie.orEmpty(), extraCookie).forEach { raw ->
            if (raw.isBlank()) return@forEach
            raw.split(";").forEach { item ->
                val name = item.substringBefore("=").trim()
                val value = item.substringAfter("=", "").trim()
                if (name.isNotEmpty() && !pairs.containsKey(name)) pairs[name] = value
            }
        }
        return pairs.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) = Unit
}
