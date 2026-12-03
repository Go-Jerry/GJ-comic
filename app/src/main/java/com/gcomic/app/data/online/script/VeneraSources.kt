package com.gcomic.app.data.online.script

import android.content.Context
import com.gcomic.app.data.online.ComicSource
import com.gcomic.app.data.online.Http
import org.json.JSONArray

/**
 * Venera 内置脚本图源的注册器。
 *
 * 图源脚本随 APK 打包在 `assets/venera/sources/`，`index.json` 是清单（脚本 key / 展示名 / 版本 / 文件名）。
 * 新增一个 Venera 内置源，只要把脚本丢进该目录、在 index.json 补一行即可，无需改动任何 Kotlin 代码，
 * 这就是 Venera「内置图源」的组织方式。
 *
 * 需要自建服务的源（Kavita / Komga / Lanraragi）在脚本里没有默认服务器地址，这里同样登记，
 * 但在图源管理里默认不勾选，用户配好自己的服务地址后再启用，不会因为没配置而在搜索时报错。
 */
object VeneraSources {

    private const val ASSET_DIR = "venera/sources"
    private const val INDEX_FILE = "$ASSET_DIR/index.json"

    /** 需要用户自建服务器地址、默认不勾选的源 */
    val needsServerKeys = setOf("kavita", "komga", "lanraragi")

    @Volatile
    private var cache: List<ComicSource>? = null

    /** 全部 Venera 内置脚本图源 */
    fun builtIn(context: Context? = Http.appContextOrNull()): List<ComicSource> {
        cache?.let { return it }
        val ctx = context ?: return emptyList()
        val list = runCatching { load(ctx) }.getOrElse { emptyList() }
        cache = list
        return list
    }

    /** 需要在创建后默认取消勾选的源 id */
    fun defaultUncheckedIds(context: Context? = Http.appContextOrNull()): List<String> {
        val ctx = context ?: return emptyList()
        return builtIn(ctx).filterIsInstance<VeneraComicSource>()
            .filter { it.scriptKey in needsServerKeys }
            .map { it.id }
    }

    /**
     * 用户自己添加的脚本源（照 Venera「自行添加图源」的方式：放一个 js 到应用私有目录即可）。
     * 目录 `files/venera_sources`，脚本第一行按 Venera 约定写 `// {"name":...,"key":...}`。
     */
    fun custom(context: Context? = Http.appContextOrNull()): List<ComicSource> {
        val ctx = context ?: return emptyList()
        return runCatching { VeneraComicSource.listCustom(ctx) }.getOrElse { emptyList() }
    }

    private fun load(context: Context): List<ComicSource> {
        val raw = context.assets.open(INDEX_FILE).bufferedReader().use { it.readText() }
        val arr = JSONArray(raw)
        val usedNames = HashSet<String>()
        val out = ArrayList<ComicSource>(arr.length())
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val file = item.optString("file")
            if (file.isBlank()) continue
            val key = item.optString("key").ifBlank { file.removeSuffix(".js") }
            val name = item.optString("name").ifBlank { key }
            val shown = if (usedNames.add(name)) name else "$name（脚本版）"
            out.add(
                VeneraComicSource(
                    id = "venera_$key",
                    name = shown,
                    scriptKey = key,
                    version = item.optString("version"),
                    siteUrl = sniffSiteUrl(context, "$ASSET_DIR/$file"),
                    builtInFile = "$ASSET_DIR/$file"
                )
            )
        }
        return out
    }

    /**
     * 取脚本对应的站点地址（给图片补 Referer、判断是否同站）。
     *
     * 脚本元数据里的 `url` 字段在上游配置里填的是**脚本分发地址**（cdn.jsdelivr.net/...），
     * 直接拿来当站点地址会让 Referer 落在 CDN 上、图床防盗链全拒 —— 用户看到的现象就是
     * 「推荐页能开、封面全空、章节里也没有图」。所以这里先校验声明地址，像分发地址就改为从脚本文本里嗅探。
     */
    fun pickSiteUrl(declared: String, scriptText: String): String {
        val ignored = listOf(
            "cdn.jsdelivr.net", "jsdelivr.net", "raw.githubusercontent.com", "github.com", "gitee.com",
            "gitcode.com", "gitlab.com", "unpkg.com", "cdnjs.cloudflare.com", "npmjs.com",
            "apps.apple.com", "itunes.apple.com", "play.google.com", "addons.mozilla.org"
        )
        fun usable(u: String): Boolean {
            val t = u.trim()
            if (!t.startsWith("http")) return false
            val host = runCatching { java.net.URI(t).host.orEmpty().lowercase() }.getOrNull().orEmpty()
            if (host.isBlank()) return false
            return ignored.none { host == it || host.endsWith(".$it") }
        }
        if (usable(declared)) return declared.trim()
        val urlRe = Regex("https?://[A-Za-z0-9._~:/?#\\[\\]@!$&'()*+,;=%-]+")
        var fallback = ""
        for (line in scriptText.lineSequence()) {
            if (line.length > 400) continue
            val low = line.lowercase()
            for (m in urlRe.findAll(line)) {
                val u = m.value
                if (!usable(u)) continue
                if (fallback.isEmpty()) fallback = u
                if (low.contains("domain") || low.contains("siteurl") || low.contains("site_url")) return u
            }
        }
        return fallback
    }

    /**
     * 从脚本里嗅探站点地址，用于给图片补 Referer（脚本未声明时为空）
     *
     * 关键点：脚本开头往往先写脚本分发地址（cdn.jsdelivr.net / github / gitee 等），
     * 旧实现只取「url 之后第一个链接」，于是站点地址被误判成分发地址，
     * 图片 Referer 与 host 匹配全部落到 CDN 上 —— 表现为推荐页能打开、封面全空、阅读无图。
     * 这里按优先级取：domain 声明 → 站点相关字段（url/api/base/host/site）→ 全文首个非分发地址。
     */
    private fun sniffSiteUrl(context: Context, assetPath: String): String = runCatching {
        // 脚本分发 / 工具 / 文档地址，不是站点本身
        val ignored = listOf(
            "cdn.jsdelivr.net", "jsdelivr.net", "raw.githubusercontent.com", "github.com", "gitee.com",
            "gitcode.com", "gitlab.com", "unpkg.com", "cdnjs.cloudflare.com", "npmjs.com",
            "apps.apple.com", "itunes.apple.com", "play.google.com", "addons.mozilla.org",
            "w3.org", "schema.org", "example.com", "json-schema.org", "localhost", "127.0.0.1"
        )
        val urlRe = Regex("https?://[A-Za-z0-9._~:/?#\\[\\]@!$&'()*+,;=%-]+")
        val lines = context.assets.open(assetPath).bufferedReader().useLines { it.toList() }
        fun ok(url: String): Boolean {
            val host = runCatching { java.net.URI(url).host.orEmpty().lowercase() }.getOrNull().orEmpty()
            if (host.isBlank()) return false
            // 域名形状校验：脚本普遍用模板串拼域名（`https://${host}/...`），上面的正则会把
            // `https://www.$`、`https://'`、`https://b.$` 这类残片当链接截出来。host 非空但不是站点，
            // 一旦被当作 siteUrl，图片 Referer 落到垃圾域名、登录页也打不开站点。
            if (!plausibleHost(host)) return false
            return ignored.none { host == it || host.endsWith(".$it") }
        }
        val candidates = ArrayList<Pair<String, String>>(8) // key 行文本 to url
        for (line in lines) {
            if (line.length > 400) continue
            val low = line.lowercase()
            val keyHit = listOf("domain", "siteurl", "site_url", "api", "base", "host", "url")
                .any { low.contains(it) }
            if (!keyHit) continue
            urlRe.findAll(line).forEach { m -> candidates.add(line.trim() to m.value) }
        }
        val preferred = candidates.firstOrNull { (line, url) ->
            val low = line.lowercase()
            (low.contains("domain") || low.contains("siteurl") || low.contains("site_url")) && ok(url)
        }?.second
        if (preferred != null) return@runCatching preferred
        val plain = candidates.firstOrNull { (_, url) -> ok(url) }?.second
        if (plain != null) return@runCatching plain
        // 兜底：全文任意一个非分发地址
        lines.asSequence()
            .flatMap { line -> urlRe.findAll(line).map { it.value } }
            .firstOrNull { ok(it) }
            ?: fallbackSiteUrl(assetPath)
    }.getOrElse { fallbackSiteUrl(assetPath) }

    /**
     * 域名形状是否可信：至少两段、只含字母数字与连字符、顶级域含字母；IPv4 单独放行。
     *
     * 脚本里的站点地址大多是模板串拼出来的，正则截取会得到 `www.$`、`'`、`b.$` 这类残片。
     * 这类残片既不能当图片 Referer，也不能当登录页地址，统一在入口处挡掉。
     * 登录配置推导 Cookie 归属域名时复用同一套判定，保证「能登录」与「能请求」口径一致。
     */
    fun plausibleHost(host: String): Boolean {
        val h = host.trim().lowercase()
        if (h.length < 4 || h.length > 253) return false
        if (Regex("^\\d{1,3}(\\.\\d{1,3}){3}$").matches(h)) return true
        if (!Regex("^[a-z0-9]([a-z0-9-]*[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)+$").matches(h)) return false
        val tld = h.substringAfterLast('.')
        return tld.length >= 2 && tld.any { it.isLetter() }
    }

    /** 脚本里完全没有站点 URL（域名是拼出来的）时，按脚本名兜底，保证 Referer 能用 */
    private fun fallbackSiteUrl(assetPath: String): String {
        val key = assetPath.substringAfterLast('/').removeSuffix(".js").lowercase()
        return when (key) {
            "hitomi" -> "https://hitomi.la"
            "jcomic" -> "https://jcomic.net"
            "nhentai" -> "https://nhentai.net"
            "ehentai" -> "https://e-hentai.org"
            else -> ""
        }
    }
}
