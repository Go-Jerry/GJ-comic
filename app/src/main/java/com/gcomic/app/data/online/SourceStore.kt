package com.gcomic.app.data.online

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject

/**
 * 「图源管理」存储：
 * - 保存导入的图源（复用内置解析器模板 + 自定义线路域名）；
 * - 保存「从列表移除」「取消勾选」两个用户偏好集合；
 * - 仓库（Mihon / TachiyomiSY 扩展条目）的登记与删除由 [RepoStore] 维护，本类只负责其勾选偏好；
 * - 只维护图源登记关系，不涉及任何漫画文件。
 */
object SourceStore {

    private const val PREF = "online_source_store"
    private const val KEY_REMOVED = "removed_ids"
    private const val KEY_UNCHECKED = "unchecked_ids"
    private const val KEY_IMPORTED = "imported_sources"
    private const val KEY_DEFAULT_UNCHECKED_DONE = "default_unchecked_done"
    private const val KEY_PAGE_SWITCH_ENABLED_DONE = "page_switch_enabled_done"
    private const val KEY_PAGE_SWITCH_V3_DONE = "page_switch_v3_done"
    private const val KEY_PICA_CHECKED_DONE = "picacomic_checked_done"
    private const val KEY_BAOZIMH_CHECKED_DONE = "baozimh_checked_done"
    private const val KEY_BROWSE_ONLY_CHECKED_DONE = "browse_only_checked_done"
    private const val KEY_ORDER = "source_order_ids"

    /**
     * 新增内置图源：首次随版本出现时默认不勾选，需用户在「我的 → 图源」中手动启用。
     * 已处理的 id 记入 [KEY_DEFAULT_UNCHECKED_DONE]，后续版本不再重复写入，避免覆盖用户已有的勾选操作。
     */
    private val NEW_BUILTIN_IDS = listOf(
        "maomi", "baozimh", "didimh",
        "gzhman", "rumanhua",
        "zymk", "mangabz",
        "tencent", "bilibili"
    )

    /**
     * 「推荐 / 分类」页页内切换可选的图源（与 [PageSourcePref.ids] 对应）。
     * 这两页的切换控件只列已勾选的源，故这些源需要处于可用状态；
     * 仅做一次性补齐（记入 [KEY_PAGE_SWITCH_ENABLED_DONE]），之后完全尊重用户在「我的 → 图源」里的勾选与移除。
     *
     * 2.4.8 起追加 4 个 Kotlin 源（maomi / didimh / zymk / rumanhua）与全部 Venera 内置脚本源，
     * 清单直接引用 [PageSourcePref.addedIds]，避免两处硬编码顺序不一致。老用户由
     * [applyPageSwitchV3Checked] 单独补一次勾选（旧的一次性标记已置位，不会重复执行上面的补齐）。
     */
    private val PAGE_SWITCH_IDS =
        listOf("copymanga", "manhuaren", "manhua100", "dumanwu") + PageSourcePref.addedIds

    /** 支持的解析器模板：导入的图源复用这些内置实现，仅替换线路域名 */
    private val TEMPLATES = listOf("copymanga", "manhuaren", "zaimanhua")

    /** 导入的图源配置 */
    data class Spec(val id: String, val name: String, val template: String, val baseUrl: String?)

    /** 导入结果 */
    data class ImportResult(val added: Int, val skipped: Int, val message: String)

    /** 变更版本号：勾选 / 移除 / 导入后自增，供界面观察并立即刷新 */
    var revision by mutableIntStateOf(0)
        private set

    @Volatile
    private var loaded = false
    private var removedIds: MutableSet<String> = mutableSetOf()
    private var uncheckedIds: MutableSet<String> = mutableSetOf()
    private var specs: MutableList<Spec> = mutableListOf()
    private var importedSources: List<ComicSource> = emptyList()

    /** 用户在图源管理页拖动排序后的 id 顺序；未记录在内的图源按默认顺序排在其后 */
    private var orderIds: MutableList<String> = mutableListOf()

    fun ensureLoaded(context: Context) {
        if (loaded) return
        val prefs = prefs(context)
        removedIds = prefs.getStringSet(KEY_REMOVED, emptySet()).orEmpty().toMutableSet()
        uncheckedIds = prefs.getStringSet(KEY_UNCHECKED, emptySet()).orEmpty().toMutableSet()
        specs = parseSpecs(prefs.getString(KEY_IMPORTED, null)).toMutableList()
        orderIds = prefs.getString(KEY_ORDER, null)
            ?.split(',')
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.toMutableList()
            ?: mutableListOf()
        rebuildImported()
        loaded = true
        applyDefaultUnchecked(prefs)
        applyPageSwitchChecked(prefs)
        applyPageSwitchV3Checked(prefs)
        applyPicacomicChecked(prefs)
        applyBaozimhChecked(prefs)
        applyBrowseOnlyChecked(prefs)
    }

    /**
     * 新增内置图源首次随版本出现时写入「未勾选」集合，保证它们在「我的 → 图源」里默认不勾选，
     * 需要用户手动启用。处理过的 id 记入 [KEY_DEFAULT_UNCHECKED_DONE]，不会覆盖用户后续的勾选操作。
     */
    private fun applyDefaultUnchecked(prefs: android.content.SharedPreferences) {
        val done = prefs.getStringSet(KEY_DEFAULT_UNCHECKED_DONE, emptySet()).orEmpty().toMutableSet()
        val pending = NEW_BUILTIN_IDS.filter { it !in done }
        if (pending.isEmpty()) return
        uncheckedIds.addAll(pending)
        done.addAll(pending)
        prefs.edit()
            .putStringSet(KEY_UNCHECKED, uncheckedIds.toSet())
            .putStringSet(KEY_DEFAULT_UNCHECKED_DONE, done)
            .apply()
    }

    /**
     * 一次性把「推荐 / 分类」页页内切换所需的图源（[PAGE_SWITCH_IDS]）补齐为已勾选，
     * 保证这两页开箱即可切换；只执行一次，之后不再干预用户在「我的 → 图源」里的勾选 / 移除操作。
     */
    private fun applyPageSwitchChecked(prefs: android.content.SharedPreferences) {
        if (prefs.getBoolean(KEY_PAGE_SWITCH_ENABLED_DONE, false)) return
        val missing = PAGE_SWITCH_IDS.filter { it in uncheckedIds }
        if (missing.isNotEmpty()) {
            uncheckedIds.removeAll(missing.toSet())
            prefs.edit().putStringSet(KEY_UNCHECKED, uncheckedIds.toSet()).apply()
        }
        prefs.edit().putBoolean(KEY_PAGE_SWITCH_ENABLED_DONE, true).apply()
    }

    /**
     * 2.4.8 的一次性迁移：把本次新并入「推荐 / 分类」页切换控件的图源（4 个 Kotlin 源 + 全部 Venera
     * 内置脚本源）补成已勾选，让升级后打开这两页就能在控件里看到它们。
     *
     * 老用户机器上旧的一次性标记 [KEY_PAGE_SWITCH_ENABLED_DONE] 已置位，只能靠新标记再补一次；
     * 只做这一次，之后完全尊重用户在「我的 → 图源」里的勾选与移除（被移除的源不在勾选集合内，不会复活）。
     */
    private fun applyPageSwitchV3Checked(prefs: android.content.SharedPreferences) {
        if (prefs.getBoolean(KEY_PAGE_SWITCH_V3_DONE, false)) return
        val missing = PageSourcePref.addedIds.filter { it in uncheckedIds }
        if (missing.isNotEmpty()) {
            uncheckedIds.removeAll(missing.toSet())
            prefs.edit().putStringSet(KEY_UNCHECKED, uncheckedIds.toSet()).apply()
        }
        prefs.edit().putBoolean(KEY_PAGE_SWITCH_V3_DONE, true).apply()
    }

    /**
     * 哔咔漫画只用「网页检索」通道（接口要网页端签名，不做原生检索），入口就在搜索页的图源切换里，
     * 默认不勾选会让用户找不到它。这里一次性把它补成已勾选，之后仍尊重用户在图源管理里的勾选 / 移除。
     */
    private fun applyPicacomicChecked(prefs: android.content.SharedPreferences) {
        if (prefs.getBoolean(KEY_PICA_CHECKED_DONE, false)) return
        if (uncheckedIds.remove("picacomic")) {
            prefs.edit().putStringSet(KEY_UNCHECKED, uncheckedIds.toSet()).apply()
        }
        prefs.edit().putBoolean(KEY_PICA_CHECKED_DONE, true).apply()
    }

    /**
     * 2.4.9：包子漫画（baozimh）已实现推荐页 / 分类页，且已登记在 [PageSourcePref.ids] 与
     * [PageSourcePref.categoryIds] 中，但它是更早版本的「新增内置图源」，被 [NEW_BUILTIN_IDS] 的
     * 默认不勾选机制挡在切换控件外。这里一次性把它补成已勾选，之后仍完全尊重用户在图源管理里的
     * 勾选 / 移除，也不触碰其它图源的勾选状态。
     */
    private fun applyBaozimhChecked(prefs: android.content.SharedPreferences) {
        if (prefs.getBoolean(KEY_BAOZIMH_CHECKED_DONE, false)) return
        if (uncheckedIds.remove("baozimh")) {
            prefs.edit().putStringSet(KEY_UNCHECKED, uncheckedIds.toSet()).apply()
        }
        prefs.edit().putBoolean(KEY_BAOZIMH_CHECKED_DONE, true).apply()
    }

    /**
     * 腾讯动漫、哔哩哔哩漫画已完成「推荐页 + 分类页」，登录入口已取消，只剩匿名可用的浏览能力。
     * 它们此前作为新增内置图源默认不勾选，导致这两页的切换控件里看不到；这里一次性补成已勾选，
     * 之后仍完全尊重用户在图源管理里的勾选 / 移除。
     */
    private fun applyBrowseOnlyChecked(prefs: android.content.SharedPreferences) {
        if (prefs.getBoolean(KEY_BROWSE_ONLY_CHECKED_DONE, false)) return
        val targets = listOf("tencent", "bilibili").filter { it in uncheckedIds }
        if (targets.isNotEmpty()) {
            uncheckedIds.removeAll(targets.toSet())
            prefs.edit().putStringSet(KEY_UNCHECKED, uncheckedIds.toSet()).apply()
        }
        prefs.edit().putBoolean(KEY_BROWSE_ONLY_CHECKED_DONE, true).apply()
    }

    /**
     * 图源列表页展示的全部图源（含被取消勾选的），默认顺序：内置（未移除）+ 导入 + 仓库扩展条目；
     * 用户在图源管理页拖动排序过之后，整体按其保存的顺序排列。
     */
    fun visible(context: Context): List<ComicSource> {
        ensureLoaded(context)
        val raw = Sources.builtIn.filter { it.id !in removedIds } +
            importedSources +
            RepoStore.sources(context)
        return applyOrder(raw)
    }

    /** 按用户拖动排序结果重排；未记录顺序的图源保持原有相对次序排在最后（稳定排序） */
    private fun applyOrder(list: List<ComicSource>): List<ComicSource> {
        if (orderIds.isEmpty() || list.size < 2) return list
        val index = HashMap<String, Int>(orderIds.size * 2)
        orderIds.forEachIndexed { i, id -> index[id] = i }
        return list.sortedBy { index[it.id] ?: Int.MAX_VALUE }
    }

    /** 当前用户自定义的图源顺序（id 列表）；从未拖动排序过时为空 */
    fun order(context: Context): List<String> {
        ensureLoaded(context)
        return orderIds.toList()
    }

    /** 保存图源排序结果：由「图源管理」页拖动松手后调用，写入后自增 revision 触发各页刷新 */
    fun saveOrder(context: Context, ids: List<String>) {
        ensureLoaded(context)
        orderIds = ids.toMutableList()
        prefs(context).edit().putString(KEY_ORDER, ids.joinToString(",")).apply()
        revision++
    }

    /** 实际启用的图源；一个都没勾选时回退为整个列表，列表为空时回退为内置首个，保证界面始终可用 */
    fun enabled(context: Context): List<ComicSource> {
        val list = visible(context)
        if (list.isEmpty()) return Sources.builtIn.take(1)
        val checked = list.filter { it.id !in uncheckedIds }
        if (checked.isNotEmpty()) return checked
        // 全部取消勾选时的兜底：优先非外部图源，避免把「待实现」的仓库条目当成可搜索图源
        return list.filterNot { it.external }.ifEmpty { list }
    }

    fun isChecked(context: Context, id: String): Boolean {
        ensureLoaded(context)
        return id !in uncheckedIds
    }

    fun setChecked(context: Context, id: String, checked: Boolean) {
        ensureLoaded(context)
        if (checked) uncheckedIds.remove(id) else uncheckedIds.add(id)
        persistFlags(context)
    }

    fun allChecked(context: Context): Boolean {
        val list = visible(context)
        return list.isNotEmpty() && list.all { it.id !in uncheckedIds }
    }

    fun setAllChecked(context: Context, checked: Boolean) {
        ensureLoaded(context)
        visible(context).forEach { source ->
            if (checked) uncheckedIds.remove(source.id) else uncheckedIds.add(source.id)
        }
        persistFlags(context)
    }

    /** 新增图源默认不勾选：把给定 id 写入「未勾选」集合 */
    fun markUnchecked(context: Context, ids: Collection<String>) {
        ensureLoaded(context)
        if (ids.isEmpty()) return
        ids.forEach { uncheckedIds.add(it) }
        persistFlags(context)
    }

    /** 图源（含仓库条目）被删除时清理其勾选偏好，恢复「默认勾选」语义 */
    fun forgetChecked(context: Context, ids: Collection<String>) {
        ensureLoaded(context)
        if (ids.isEmpty()) return
        var changed = false
        ids.forEach { if (uncheckedIds.remove(it)) changed = true }
        if (changed) persistFlags(context)
    }

    /** 仓库（外部条目）增删后通知界面刷新：仓库存储自身不写图源偏好 */
    fun bumpRevision() {
        revision++
    }

    /** 被移除的内置图源数量（用于提供「恢复」入口） */
    fun removedBuiltInCount(context: Context): Int {
        ensureLoaded(context)
        return Sources.builtIn.count { it.id in removedIds }
    }

    /** 恢复被移除的内置图源（重新回到列表，勾选偏好不变） */
    fun restoreBuiltIn(context: Context) {
        ensureLoaded(context)
        if (removedIds.isEmpty()) return
        removedIds.clear()
        persistFlags(context)
    }

    /**
     * 移除图源：
     * - 内置图源仅从列表隐藏（重新导入同模板配置即可恢复）；
     * - 本地 JSON 导入的图源直接删除登记；
     * - 仓库扩展条目转交 [RepoStore] 删除（从所属仓库中移除该条目）。
     */
    fun remove(context: Context, ids: Collection<String>) {
        ensureLoaded(context)
        if (ids.isEmpty()) return
        val builtInIds = Sources.builtIn.map { it.id }.toSet()
        val repoEntryIds = RepoStore.entryIds(context)
        val pendingRepoEntries = ids.filter { it in repoEntryIds }
        ids.forEach { id ->
            val customSource = Sources.builtIn
                .filterIsInstance<com.gcomic.app.data.online.script.VeneraComicSource>()
                .firstOrNull { it.id == id && it.custom }
            when {
                // 用户导入的脚本源直接删文件，不留「已移除内置源」的痕迹
                customSource != null -> {
                    com.gcomic.app.data.online.script.VeneraComicSource.deleteCustom(context, customSource)
                    removedIds.remove(id)
                }
                id in builtInIds -> removedIds.add(id)
                id in repoEntryIds -> Unit
                else -> specs.removeAll { it.id == id }
            }
        }
        uncheckedIds.removeAll(ids.toSet())
        persistFlags(context)
        rebuildImported()
        persistSpecs(context)
        if (pendingRepoEntries.isNotEmpty()) RepoStore.removeEntries(context, pendingRepoEntries)
    }

    /**
     * 导入图源配置（备用通道，当前界面未提供入口；「图源管理 → 添加」走的是 [RepoStore] 的仓库方式）。
     * 支持两种格式：
     * - {"sources":[{"id":"拷贝线路2","name":"拷贝漫画（线路2）","template":"copymanga","baseUrl":"https://..."}]}
     * - [{"id":"...","name":"...","template":"copymanga","baseUrl":"https://..."}]
     */
    fun importJson(context: Context, text: String): ImportResult {
        ensureLoaded(context)
        val array = runCatching {
            val trimmed = text.trim()
            if (trimmed.startsWith("[")) JSONArray(trimmed) else JSONObject(trimmed).optJSONArray("sources")
        }.getOrNull() ?: return ImportResult(0, 0, "格式不正确：需要 {\"sources\":[...]} 或 [...]")

        val builtInIds = Sources.builtIn.map { it.id }.toSet()
        var added = 0
        var skipped = 0
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i)
            if (item == null) {
                skipped++
                continue
            }
            val id = item.optString("id", "").trim()
            val template = item.optString("template", "").trim().lowercase()
            val baseUrl = item.optString("baseUrl", "").trim().takeIf { it.isNotEmpty() }
            val valid = id.isNotEmpty() &&
                id !in builtInIds &&
                specs.none { it.id == id } &&
                template in TEMPLATES
            if (!valid) {
                skipped++
                continue
            }
            val name = item.optString("name", "").trim().ifEmpty { id }
            specs.add(Spec(id, name, template, baseUrl))
            added++
        }

        if (added > 0) {
            rebuildImported()
            persistSpecs(context)
            revision++
        }
        val message = buildString {
            append("成功导入 $added 个图源")
            if (skipped > 0) append("，跳过 $skipped 个（id 为空/重复或 template 不是 copymanga、manhuaren、zaimanhua）")
        }
        return ImportResult(added, skipped, message)
    }

    // ------------------------------------------------------------ 内部实现

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    private fun persistFlags(context: Context) {
        prefs(context).edit()
            .putStringSet(KEY_REMOVED, removedIds.toSet())
            .putStringSet(KEY_UNCHECKED, uncheckedIds.toSet())
            .apply()
        revision++
    }

    private fun persistSpecs(context: Context) {
        val array = JSONArray()
        specs.forEach { spec ->
            array.put(JSONObject().apply {
                put("id", spec.id)
                put("name", spec.name)
                put("template", spec.template)
                spec.baseUrl?.let { put("baseUrl", it) }
            })
        }
        prefs(context).edit().putString(KEY_IMPORTED, array.toString()).apply()
    }

    private fun parseSpecs(raw: String?): List<Spec> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { i ->
                val item = array.optJSONObject(i) ?: return@mapNotNull null
                val id = item.optString("id", "").trim()
                if (id.isEmpty()) {
                    null
                } else {
                    Spec(
                        id = id,
                        name = item.optString("name", "").trim().ifEmpty { id },
                        template = item.optString("template", "").trim().lowercase(),
                        baseUrl = item.optString("baseUrl", "").trim().takeIf { it.isNotEmpty() }
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun rebuildImported() {
        importedSources = specs.mapNotNull { instantiate(it) }
        Sources.registerImported(importedSources)
    }

    private fun instantiate(spec: Spec): ComicSource? = when (spec.template) {
        "copymanga" -> CopymangaSource(spec.id, spec.name, spec.baseUrl)
        "manhuaren" -> ManhuarenSource(spec.id, spec.name, spec.baseUrl)
        "zaimanhua" -> ZaimanhuaSource(spec.id, spec.name, spec.baseUrl)
        else -> null
    }
}
