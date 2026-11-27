package com.gcomic.app.data.online.js

import android.content.Context
import android.content.SharedPreferences
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import java.util.concurrent.ConcurrentHashMap

/**
 * 脚本图源专用的可写 Cookie 容器。
 *
 * Venera 源脚本大量依赖「自己算出来的 Cookie」（如 hitomi 的 country 校验、禁漫的 avs 校验、
 * 各站点搜索时下发的一次性 token），因此必须可读可写；而应用内原生图源用的
 * [com.gcomic.app.data.online.SourceCookieJar] 是只读的（登录态只由登录页产生）。
 *
 * 这里按域名分开保存并落盘到 SharedPreferences，进程重启后脚本仍能拿到上次的 Cookie。
 */
object JsCookieJar : CookieJar {

    private const val PREFS = "venera_cookies"

    private val store = ConcurrentHashMap<String, MutableList<Cookie>>()
    private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        if (prefs != null) return
        synchronized(this) {
            if (prefs != null) return
            val p = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            prefs = p
            p.all.forEach { (host, raw) ->
                if (raw is String) {
                    val list = mutableListOf<Cookie>()
                    raw.split("\n").forEach { line ->
                        parse(line)?.let { list.add(it) }
                    }
                    if (list.isNotEmpty()) store[host] = list
                }
            }
        }
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val now = System.currentTimeMillis()
        val result = mutableListOf<Cookie>()
        store.forEach { (_, list) ->
            synchronized(list) {
                list.removeAll { it.expiresAt < now }
                list.filterTo(result) { it.matches(url) }
            }
        }
        // 登录态回落：脚本图源的登录态来自「网页登录 / 导入登录态」，那串票据存在
        // SourceLogin 里，本容器并不知情。若本容器没有该域名的 Cookie，就把登录态解析出来
        // 交给脚本——否则像 MYCOMIC 这种「登录 = 拿 cf_clearance」的图源，用户明明登录/导入过了，
        // 脚本里 Network.getCookies 仍读不到，于是永远报「需要登录」。
        if (result.isEmpty()) {
            val header = com.gcomic.app.data.online.SourceLogin.cookieHeaderFor(url.host)
            if (!header.isNullOrBlank()) {
                result += runCatching {
                    Cookie.parseAll(url, okhttp3.Headers.Builder().add("Cookie", header).build())
                }.getOrDefault(emptyList())
            }
        }
        return result
    }

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        if (cookies.isEmpty()) return
        val hostKey = url.host.lowercase()
        val list = store.getOrPut(hostKey) { mutableListOf() }
        synchronized(list) {
            cookies.forEach { c ->
                list.removeAll { it.name == c.name && it.domain == c.domain && it.path == c.path }
                list.add(c)
            }
        }
        persist(hostKey)
    }

    /** 删除某个域名下的全部（或指定名字的）Cookie */
    fun remove(host: String, name: String? = null) {
        val hostKey = host.lowercase()
        if (name.isNullOrBlank()) {
            store.remove(hostKey)
        } else {
            store[hostKey]?.let { list -> synchronized(list) { list.removeAll { it.name == name } } }
        }
        persist(hostKey)
    }

    fun clear() {
        store.clear()
        prefs?.edit()?.clear()?.apply()
    }

    private fun persist(host: String) {
        val list = store[host] ?: return
        val p = prefs ?: return
        val text = synchronized(list) { list.joinToString("\n") { serialize(it) } }
        p.edit().putString(host, text).apply()
    }

    private fun serialize(c: Cookie): String =
        listOf(
            c.name.replace("\t", " ").replace("\n", " "),
            c.value.replace("\t", " ").replace("\n", " "),
            c.domain,
            c.path,
            c.expiresAt.toString()
        ).joinToString("\t")

    private fun parse(line: String): Cookie? {
        val parts = line.split("\t")
        if (parts.size < 5) return null
        return runCatching {
            Cookie.Builder()
                .name(parts[0])
                .value(parts[1])
                .domain(parts[2])
                .path(parts[3])
                .expiresAt(parts[4].toLong())
                .build()
        }.getOrNull()
    }
}
