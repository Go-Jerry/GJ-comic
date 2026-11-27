package com.gcomic.app.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.gcomic.app.data.online.OnlineChapter
import com.gcomic.app.data.online.OnlineComic
import com.gcomic.app.data.online.Sources
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * 在线收藏更新检查：每天首次打开软件时自动检查一次。
 *
 * - 有更新的收藏记入 [updatedKeys]（书架据此显示红框 + 「更新」角标），
 *   并写入 [ShelfOrder.onlinePinned] 落盘置顶，进入详情页清除更新状态后位置不回弹；
 * - 扫描时同时缓存「最新章节名」（[latestChapters]）与「发现更新时间」（[updateTimes]），
 *   供书架卡片与「最近更新」标签页使用。
 */
object UpdateChecker {

    private const val PREF_NAME = "gcomic_update_check"
    private const val KEY_DATE = "last_check_date"
    private const val KEY_KEYS = "updated_keys"
    private const val KEY_SNAPSHOT = "snapshot"
    private const val KEY_LATEST = "latest_chapters"
    private const val KEY_TIMES = "update_times"

    /** 每批并发检查的收藏数量 */
    private const val BATCH = 4

    /** 缓存的章节名最长保留多少字符，避免异常长的标题撑爆偏好文件 */
    private const val MAX_CHAPTER_NAME = 60

    private var prefs: SharedPreferences? = null

    /** 扫描互斥：启动页与书架可能同时触发每日检查，串行化避免重复请求同一批图源 */
    private val scanLock = Mutex()

    /** 有更新的收藏 key（OnlineComic.key），Compose 可观察 */
    var updatedKeys by mutableStateOf<Set<String>>(emptySet())
        private set

    /** key -> 最近一次检查到的「最新章节名」（空串 = 未知），Compose 可观察 */
    var latestChapters by mutableStateOf<Map<String, String>>(emptyMap())
        private set

    /** key -> 最近一次「发现更新」的时间戳（毫秒），「最近更新」标签页按此倒序 */
    var updateTimes by mutableStateOf<Map<String, Long>>(emptyMap())
        private set

    /** key -> 上次检查时看到的「最新章节」标识 */
    private var snapshot: MutableMap<String, String> = mutableMapOf()

    fun ensureLoaded(context: Context) {
        if (prefs != null) return
        val sp = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        updatedKeys = decodeKeys(sp.getString(KEY_KEYS, null))
        snapshot = decodeSnapshot(sp.getString(KEY_SNAPSHOT, null)).toMutableMap()
        latestChapters = decodeSnapshot(sp.getString(KEY_LATEST, null))
        updateTimes = decodeTimes(sp.getString(KEY_TIMES, null))
        prefs = sp
    }

    /** 今天是否已经检查过 */
    fun checkedToday(context: Context): Boolean {
        ensureLoaded(context)
        return prefs?.getString(KEY_DATE, null) == today()
    }

    /**
     * 用户已看过该书（进入详情）后清掉「有更新」状态。
     *
     * 只清更新状态与最近更新时间，不动 [ShelfOrder.onlinePinned]：
     * 因更新置顶的位置保持不变，返回书架不会回弹。
     */
    fun markSeen(context: Context, key: String) {
        ensureLoaded(context)
        if (key !in updatedKeys) return
        updatedKeys = updatedKeys - key
        persist()
        // 「刚刚取消有更新状态」也是书架第二层的一类操作：打点记录时间，使该书按时间排在其余收藏中
        ShelfOrder.markOp(context, key)
    }

    /**
     * 「清除更新状态」：一次性清掉所有收藏的「有更新」标记与「最近更新」时间线。
     *
     * 只清状态，不动收藏、章节缓存与因更新置顶的位置；返回被清除的书籍数量。
     */
    fun clearAllUpdates(context: Context): Int {
        ensureLoaded(context)
        val count = updatedKeys.size
        updatedKeys = emptySet()
        updateTimes = emptyMap()
        persist()
        return count
    }

    /**
     * 按书籍清掉「有更新」标记与「最近更新」时间线（用于书架最近更新页的多选删除）。
     *
     * 只清更新状态，不动收藏、章节缓存与置顶位置，删除后书籍仍留在收藏列表里。
     * 返回被清除的书籍数量。
     */
    fun clearUpdateMarks(context: Context, keys: Collection<String>): Int {
        ensureLoaded(context)
        if (keys.isEmpty()) return 0
        val drop = keys.toSet()
        val hit = drop.count { it in updatedKeys || it in updateTimes }
        if (hit == 0) return 0
        updatedKeys = updatedKeys - drop
        updateTimes = updateTimes.filterKeys { it !in drop }
        persist()
        return hit
    }

    fun hasUpdate(key: String): Boolean = key in updatedKeys

    /**
     * 某本收藏应显示的「最新章节名」：优先用扫描缓存，其次用收藏项自带的 updated 字段
     * （仅当它看起来像章节名时才算数）；都取不到返回空串，由界面显示「未知」。
     */
    fun latestChapterOf(comic: OnlineComic): String {
        latestChapters[comic.key]?.takeIf { it.isNotBlank() }?.let { return it }
        val raw = comic.updated.trim()
        return raw.takeIf { looksLikeChapter(it) }.orEmpty()
    }

    /**
     * 每天首次打开软件 / 打开书架时执行一次更新检查；返回本次发现有更新的收藏数量。
     * 「今天是否已检查」在锁内二次判定，启动页与书架同时调用也只会真正扫描一次。
     * 首次检查（无历史快照）只记录基线，不产生红点，避免误报。
     */
    suspend fun checkDaily(context: Context): Int = withContext(Dispatchers.IO) {
        ensureLoaded(context)
        Favorites.ensureLoaded(context)
        scanLock.withLock {
            if (checkedToday(context)) 0 else runScan(context)
        }
    }

    /**
     * 手动检查所有在线收藏的更新状态（书架刷新按钮，不受「每天一次」限制）；
     * 返回本次发现有更新的收藏数量。
     */
    suspend fun checkAll(context: Context): Int = withContext(Dispatchers.IO) {
        ensureLoaded(context)
        Favorites.ensureLoaded(context)
        scanLock.withLock { runScan(context) }
    }

    private suspend fun runScan(context: Context): Int {
        val favorites = Favorites.items.toList()
        val favoriteKeys = favorites.mapTo(mutableSetOf()) { it.key }
        if (favorites.isEmpty()) {
            prefs?.edit()?.putString(KEY_DATE, today())?.apply()
            if (updatedKeys.isNotEmpty()) updatedKeys = emptySet()
            if (latestChapters.isNotEmpty()) latestChapters = emptyMap()
            if (updateTimes.isNotEmpty()) updateTimes = emptyMap()
            persist()
            return 0
        }
        val found = linkedSetOf<String>()
        val scanned = linkedMapOf<String, Latest>()
        favorites.chunked(BATCH).forEach { chunk ->
            val results = coroutineScope {
                chunk.map { comic -> async { comic.key to probe(comic) } }.awaitAll()
            }
            results.forEach { (key, latest) ->
                scanned[key] = latest
                val marker = latest.marker
                if (marker.isEmpty()) return@forEach
                val previous = snapshot[key]
                if (previous != null && previous != marker) found.add(key)
                snapshot[key] = marker
            }
        }
        // ① 更新状态只增不减：已在集合里的收藏即使本次检查无新变化也保留，
        //    只能由 markSeen（进入详情页）清除；重复的自动 / 手动检查不会清掉已有状态。
        val merged = (updatedKeys + found).filterTo(linkedSetOf()) { it in favoriteKeys }
        updatedKeys = merged
        // ② 最新章节名缓存：本次扫描到的结果覆盖旧值，已取消收藏的条目清掉
        val chapters = latestChapters.toMutableMap()
        scanned.forEach { (key, latest) ->
            if (key !in favoriteKeys) return@forEach
            val name = latest.chapterName.take(MAX_CHAPTER_NAME)
            if (name.isEmpty()) chapters.remove(key) else chapters[key] = name
        }
        chapters.keys.retainAll(favoriteKeys)
        latestChapters = chapters
        // ③ 记录「发现更新」的时间（「最近更新」标签页排序依据）
        val now = System.currentTimeMillis()
        val times = updateTimes.toMutableMap()
        found.forEach { times[it] = now }
        times.keys.retainAll(favoriteKeys)
        updateTimes = times
        prefs?.edit()?.putString(KEY_DATE, today())?.apply()
        persist()
        // ④ 有更新的收藏落入「因更新置顶」列表并落盘：进入详情页清除更新状态后，
        //    条目仍停在置顶位置，不会回弹到原手动排序位置。
        if (merged.isNotEmpty()) {
            ShelfOrder.pinOnline(context, (found.toList() + merged.toList()).distinct())
        }
        return found.size
    }

    /**
     * 探测单本收藏：详情接口的 updated 字段 + （必要时）首个分组的最新章节名。
     *
     * 「更新至」优先用 chapters 里编号最大的章节名（各图源章节列表排序方向不一致，
     * 按编号取最大值比取首/末更可靠）；chapters 取不到时才退回 updated 字段。
     */
    private suspend fun probe(comic: OnlineComic): Latest {
        val source = Sources.byId(comic.sourceId) ?: return Latest("", "")
        val detail = runCatching { source.detail(comic.pathWord) }.getOrNull()
            ?: return Latest("", "")
        val updated = detail.comic.updated.trim()
        val group = detail.groups.firstOrNull()
        val chapterName = if (group != null) {
            runCatching { latestChapterName(source.chapters(detail.comic, group)) }
                .getOrDefault("")
        } else {
            ""
        }
        val display = chapterName.ifEmpty { updated.takeIf { looksLikeChapter(it) }.orEmpty() }
        // 「变化标识」仍以 updated 字段为准（与既有快照口径一致，升级后不会把全部收藏误判为有更新）；
        // updated 为空时才退回章节名，两者都为空则不参与比较
        val marker = updated.ifEmpty { chapterName }
        return Latest(marker, display)
    }

    /** 从章节列表中取最新章节名：按标题里的数字取最大，全部无数值时取列表末位 */
    private fun latestChapterName(chapters: List<OnlineChapter>): String {
        if (chapters.isEmpty()) return ""
        val numbered = chapters.mapNotNull { chapter ->
            chapterNumberOf(chapter.name)?.let { it to chapter.name.trim() }
        }
        if (numbered.isNotEmpty()) {
            return numbered.maxByOrNull { it.first }?.second.orEmpty()
        }
        return chapters.last().name.trim()
    }

    /** 章节名里的编号：「第 81 话」→ 81.0；「81.5」→ 81.5；无编号返回 null */
    private fun chapterNumberOf(name: String): Double? =
        CHAPTER_NUMBER.find(name)?.groupValues?.getOrNull(1)?.toDoubleOrNull()

    /** updated 字段是否像章节名（含「第 81 话」「更新至 81 话」「81 章」等形态） */
    private fun looksLikeChapter(text: String): Boolean {
        if (text.isBlank()) return false
        if (CHAPTER_WORD.containsMatchIn(text)) return true
        return chapterNumberOf(text) != null
    }

    private fun persist() {
        val editor = prefs?.edit() ?: return
        editor.putString(KEY_KEYS, JSONArray(updatedKeys.toList()).toString())
        editor.putString(KEY_SNAPSHOT, encodeMap(snapshot))
        editor.putString(KEY_LATEST, encodeMap(latestChapters))
        val times = JSONObject()
        updateTimes.forEach { (key, value) -> runCatching { times.put(key, value) } }
        editor.putString(KEY_TIMES, times.toString())
        editor.apply()
    }

    private fun encodeMap(map: Map<String, String>): String {
        val obj = JSONObject()
        map.forEach { (key, value) -> runCatching { obj.put(key, value) } }
        return obj.toString()
    }

    private fun today(): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())

    private fun decodeKeys(raw: String?): Set<String> {
        if (raw.isNullOrEmpty()) return emptySet()
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { array.optString(it).takeIf { s -> s.isNotEmpty() } }
                .toSet()
        }.getOrDefault(emptySet())
    }

    private fun decodeSnapshot(raw: String?): Map<String, String> {
        if (raw.isNullOrEmpty()) return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            obj.keys().asSequence()
                .mapNotNull { key -> obj.optString(key).takeIf { it.isNotEmpty() }?.let { key to it } }
                .toMap()
        }.getOrDefault(emptyMap())
    }

    private fun decodeTimes(raw: String?): Map<String, Long> {
        if (raw.isNullOrEmpty()) return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            obj.keys().asSequence()
                .mapNotNull { key ->
                    val value = obj.optLong(key, 0L)
                    if (value > 0L) key to value else null
                }
                .toMap()
        }.getOrDefault(emptyMap())
    }

    /** 单本收藏的探测结果：[marker] 用于判断是否出现新章节，[chapterName] 用于界面展示 */
    private data class Latest(val marker: String, val chapterName: String)
}

/** 章节编号：取标题里的第一段数字（支持小数，如 81.5） */
private val CHAPTER_NUMBER = Regex("(\\d+(?:\\.\\d+)?)")

/** 章节量词：出现这些字样的字符串视为「像章节名」 */
private val CHAPTER_WORD = Regex("[话話章回卷集期]\\s*\\d|\\d+\\s*[话話章回卷集期]|第\\s*\\d+")
