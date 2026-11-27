package com.gcomic.app.data.online

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject

/**
 * 「图源管理 → 添加」的仓库存储（对齐 Mihon / TachiyomiSY 的「添加仓库」方式）。
 *
 * - 用户填写仓库网址（要求以 `index.min.json` 结尾），GJ comic 拉取该索引文件；
 * - 解析索引里的仓库名（name）与扩展条目列表（extensions[]，含 pkg / version / lang / apk）；
 * - 仓库与其条目持久化到本地：仓库可整体删除（删除时一并移除其条目登记）；
 * - 条目默认**不勾选**（新增时写入「未勾选」集合），需要用户到图源列表里显式勾选。
 *
 * ⚠️ 能力边界：仓库里的扩展是独立 .apk 插件，GJ comic 无法加载运行，条目只是登记展示，
 * 搜索 / 阅读会返回明确提示（见 [RepoExtensionSource]），界面与注释均标注「待实现」。
 */
object RepoStore {

    private const val PREF = "online_repo_store"
    private const val KEY_REPOS = "repos"

    /** 仓库索引文件名（Mihon / TachiyomiSY 约定） */
    const val INDEX_FILE = "index.min.json"

    private const val UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/120 Safari/537.36"

    /** 仓库中的一个扩展条目（对应 index.min.json 的 extensions[] 元素） */
    data class Entry(
        val pkg: String,
        val name: String,
        val version: String = "",
        val lang: String = "",
        val apkUrl: String? = null,
        /** 该扩展内部包含的站点数量（index.min.json 的 sources 数组长度，可能为 0） */
        val sourceCount: Int = 0
    )

    /** 一个已添加的仓库 */
    data class Repo(
        val id: String,
        val name: String,
        val url: String,
        val entries: List<Entry>
    )

    /** 添加结果 */
    data class Result(val success: Boolean, val message: String)

    /** 变更版本号：仓库添加 / 删除后自增，供界面观察并立即刷新 */
    var revision by mutableIntStateOf(0)
        private set

    @Volatile
    private var loaded = false

    private var repos: MutableList<Repo> = mutableListOf()

    /** 由仓库条目实例化出的图源对象（外部扩展，登记展示但暂不可用） */
    @Volatile
    private var sources: List<ComicSource> = emptyList()

    fun ensureLoaded(context: Context) {
        if (loaded) return
        repos = parseRepos(prefs(context).getString(KEY_REPOS, null)).toMutableList()
        rebuild()
        loaded = true
    }

    /** 已添加的仓库列表 */
    fun repos(context: Context): List<Repo> {
        ensureLoaded(context)
        return repos.toList()
    }

    /** 仓库条目实例化出的图源列表（外部扩展，id 即扩展包名 pkg） */
    fun sources(context: Context): List<ComicSource> {
        ensureLoaded(context)
        return sources
    }

    /** 全部仓库条目的 id 集合（用于把删除请求路由到仓库存储） */
    fun entryIds(context: Context): Set<String> {
        ensureLoaded(context)
        return repos.flatMap { repo -> repo.entries.map { entryId(it.pkg) } }.toSet()
    }

    /** 添加仓库：拉取并解析 index.min.json，成功后登记仓库与条目（条目默认不勾选） */
    suspend fun addRepo(context: Context, rawUrl: String): Result {
        ensureLoaded(context)
        val url = rawUrl.trim()
        if (url.isEmpty()) return Result(false, "请输入仓库网址")
        if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) {
            return Result(false, "网址需以 http:// 或 https:// 开头")
        }
        if (!url.trimEnd('/').endsWith(INDEX_FILE)) {
            return Result(false, "输入的网址结尾应为 $INDEX_FILE")
        }
        if (repos.any { it.url.equals(url, ignoreCase = true) }) {
            return Result(false, "该仓库已添加：${repos.first { it.url.equals(url, true) }.name}")
        }

        val text = runCatching { Http.getText(url, mapOf("User-Agent" to UA)) }
            .getOrElse { e -> return Result(false, "拉取失败：${e.message ?: "网络异常"}") }

        val root = runCatching { JSONObject(text.trim()) }.getOrNull()
            ?: return Result(false, "该网址返回的不是仓库索引（需要 $INDEX_FILE）")
        val extensions = root.optJSONArray("extensions")
            ?: return Result(false, "仓库索引缺少 extensions 字段")
        val name = root.optString("name").trim().ifEmpty { hostOf(url) }

        val entries = parseExtensions(extensions)
        repos.add(Repo(id = url, name = name, url = url, entries = entries))
        persist(context)
        rebuild()
        // 新条目默认不勾选：写入「未勾选」集合并刷新界面；仓库没有任何条目时也要刷新
        SourceStore.markUnchecked(context, entries.map { entryId(it.pkg) })
        SourceStore.bumpRevision()
        revision++

        val message = if (entries.isEmpty()) {
            "仓库「$name」已添加，但索引里没有扩展条目"
        } else {
            "仓库「$name」已添加，登记 ${entries.size} 个条目（默认不勾选；这些外部扩展暂不能搜索/阅读，待实现）"
        }
        return Result(true, message)
    }

    /** 删除仓库：一并移除其全部条目登记与勾选偏好 */
    fun removeRepo(context: Context, repoId: String) {
        ensureLoaded(context)
        val target = repos.firstOrNull { it.id == repoId } ?: return
        repos.remove(target)
        persist(context)
        rebuild()
        SourceStore.forgetChecked(context, target.entries.map { entryId(it.pkg) })
        SourceStore.bumpRevision()
        revision++
    }

    /** 删除指定条目：从所属仓库中移除（仓库本身保留） */
    fun removeEntries(context: Context, ids: Collection<String>) {
        ensureLoaded(context)
        if (ids.isEmpty()) return
        val targets = ids.toSet()
        var changed = false
        repos.forEachIndexed { index, repo ->
            val kept = repo.entries.filterNot { entryId(it.pkg) in targets }
            if (kept.size != repo.entries.size) {
                repos[index] = repo.copy(entries = kept)
                changed = true
            }
        }
        if (!changed) return
        persist(context)
        SourceStore.forgetChecked(context, targets)
        SourceStore.bumpRevision()
        rebuild()
        revision++
    }

    // ------------------------------------------------------------ 内部实现

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    /** 条目 id 直接用扩展包名 pkg：全局唯一，且便于在图源列表中排查来源 */
    private fun entryId(pkg: String): String = pkg

    private fun hostOf(url: String): String =
        url.substringAfter("//").substringBefore("/").ifEmpty { url }

    private fun parseExtensions(array: JSONArray): List<Entry> {
        val result = mutableListOf<Entry>()
        val seen = mutableSetOf<String>()
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val pkg = item.optString("pkg").trim()
            if (pkg.isEmpty() || !seen.add(pkg)) continue
            result.add(
                Entry(
                    pkg = pkg,
                    name = cleanName(item.optString("name").trim().ifEmpty { pkg }),
                    version = item.optString("version").trim(),
                    lang = item.optString("lang").trim(),
                    apkUrl = item.optString("apk").trim().takeIf { it.isNotEmpty() },
                    sourceCount = item.optJSONArray("sources")?.length() ?: 0
                )
            )
        }
        return result
    }

    /** 去掉 Mihon / TachiyomiSY 扩展名里的「Tachiyomi: 」「TachiyomiSY: 」「Mihon: 」前缀 */
    private fun cleanName(raw: String): String =
        raw.replace(Regex("^(?i)(tachiyomi[a-z]*|mihon)\\s*[:：]\\s*"), "").trim().ifEmpty { raw }

    private fun persist(context: Context) {
        val array = JSONArray()
        repos.forEach { repo ->
            array.put(JSONObject().apply {
                put("id", repo.id)
                put("name", repo.name)
                put("url", repo.url)
                put("entries", JSONArray().apply {
                    repo.entries.forEach { entry ->
                        put(JSONObject().apply {
                            put("pkg", entry.pkg)
                            put("name", entry.name)
                            put("version", entry.version)
                            put("lang", entry.lang)
                            entry.apkUrl?.let { put("apk", it) }
                            put("sourceCount", entry.sourceCount)
                        })
                    }
                })
            })
        }
        prefs(context).edit().putString(KEY_REPOS, array.toString()).apply()
    }

    private fun parseRepos(raw: String?): List<Repo> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { i ->
                val item = array.optJSONObject(i) ?: return@mapNotNull null
                val url = item.optString("url").trim()
                if (url.isEmpty()) return@mapNotNull null
                val entryArray = item.optJSONArray("entries") ?: JSONArray()
                Repo(
                    id = item.optString("id").trim().ifEmpty { url },
                    name = item.optString("name").trim().ifEmpty { hostOf(url) },
                    url = url,
                    entries = parseExtensions(entryArray)
                )
            }
        }.getOrDefault(emptyList())
    }

    /** 依据已登记的仓库条目重建图源对象，并刷新图源注册表 */
    private fun rebuild() {
        val taken = Sources.builtIn.map { it.id }.toSet()
        val seen = mutableSetOf<String>()
        val list = mutableListOf<ComicSource>()
        for (repo in repos) {
            for (entry in repo.entries) {
                val id = entryId(entry.pkg)
                if (id in taken || !seen.add(id)) continue
                list.add(
                    RepoExtensionSource(
                        id = id,
                        name = entry.name,
                        repoId = repo.id,
                        repoName = repo.name,
                        pkg = entry.pkg,
                        version = entry.version,
                        lang = entry.lang,
                        apkUrl = entry.apkUrl
                    )
                )
            }
        }
        sources = list
        Sources.registerExternal(list)
    }
}
