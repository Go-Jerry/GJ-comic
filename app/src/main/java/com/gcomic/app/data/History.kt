package com.gcomic.app.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.mutableStateListOf
import org.json.JSONArray
import org.json.JSONObject

/** 一条阅读历史（同一本漫画只保留最近阅读的一章） */
data class HistoryItem(
    /** 唯一键：本地为 comic.id，在线为 "sourceId:pathWord" */
    val key: String,
    /** "local" 或图源 id */
    val sourceId: String,
    /** 本地 comic.id；在线 pathWord */
    val comicId: String,
    val title: String,
    val cover: String,
    val chapterTitle: String,
    /** 本地章节下标，-1 表示在线章节 */
    val chapterIndex: Int,
    /** 在线章节 uuid，本地为空 */
    val chapterUuid: String,
    val updatedAt: Long
) {
    val isLocal: Boolean get() = sourceId == LOCAL_SOURCE

    companion object {
        const val LOCAL_SOURCE = "local"
    }
}

/** 阅读历史：SharedPreferences 持久化 + Compose 可观察列表（最近阅读在前） */
object History {

    private const val PREF_NAME = "gcomic_history"
    private const val KEY_ITEMS = "items"

    private var prefs: SharedPreferences? = null
    private val _items = mutableStateListOf<HistoryItem>()

    val items: List<HistoryItem> get() = _items

    fun ensureLoaded(context: Context) {
        if (prefs != null) return
        val sp = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        prefs = sp
        _items.clear()
        _items.addAll(decode(sp.getString(KEY_ITEMS, null)))
    }

    /** 记录一次阅读：同一本漫画的旧记录会被最新一章替换并置顶 */
    fun record(context: Context, item: HistoryItem) {
        ensureLoaded(context)
        ReaderSettingsStore.ensureLoaded(context)
        val sameChapter = _items.indexOfFirst {
            it.key == item.key && it.chapterUuid == item.chapterUuid && it.chapterIndex == item.chapterIndex
        }
        if (sameChapter >= 0) {
            _items.removeAt(sameChapter)
        } else {
            _items.filter { it.key == item.key }.forEach { _items.remove(it) }
        }
        _items.add(0, item)
        // 留存条数由「阅读设置 - 历史记录条数」决定（5-50）
        val max = ReaderSettingsStore.historyLimit
        while (_items.size > max) {
            _items.removeAt(_items.size - 1)
        }
        persist()
    }

    /** 用户下调留存条数后，立即裁掉超出的旧记录 */
    fun trimTo(context: Context, limit: Int) {
        ensureLoaded(context)
        val max = limit.coerceAtLeast(1)
        var changed = false
        while (_items.size > max) {
            _items.removeAt(_items.size - 1)
            changed = true
        }
        if (changed) persist()
    }

    fun recordLocal(context: Context, comic: Comic, chapterIndex: Int) {
        val chapter = comic.chapters.getOrNull(chapterIndex) ?: return
        record(
            context,
            HistoryItem(
                key = comic.id,
                sourceId = HistoryItem.LOCAL_SOURCE,
                comicId = comic.id,
                title = comic.title,
                cover = comic.coverPath.orEmpty(),
                chapterTitle = chapter.title,
                chapterIndex = chapterIndex,
                chapterUuid = "",
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    fun recordOnline(
        context: Context,
        sourceId: String,
        pathWord: String,
        title: String,
        cover: String,
        chapterUuid: String,
        chapterTitle: String
    ) {
        record(
            context,
            HistoryItem(
                key = "$sourceId:$pathWord",
                sourceId = sourceId,
                comicId = pathWord,
                title = title,
                cover = cover,
                chapterTitle = chapterTitle,
                chapterIndex = -1,
                chapterUuid = chapterUuid,
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    /** 按 key 批量删除 */
    fun remove(keys: Collection<String>) {
        val targets = _items.filter { it.key in keys }
        targets.forEach { _items.remove(it) }
        persist()
    }

    fun clear() {
        _items.clear()
        persist()
    }

    private fun persist() {
        val array = JSONArray()
        _items.forEach { item ->
            array.put(
                JSONObject().apply {
                    put("key", item.key)
                    put("sourceId", item.sourceId)
                    put("comicId", item.comicId)
                    put("title", item.title)
                    put("cover", item.cover)
                    put("chapterTitle", item.chapterTitle)
                    put("chapterIndex", item.chapterIndex)
                    put("chapterUuid", item.chapterUuid)
                    put("updatedAt", item.updatedAt)
                }
            )
        }
        prefs?.edit()?.putString(KEY_ITEMS, array.toString())?.apply()
    }

    private fun decode(raw: String?): List<HistoryItem> {
        if (raw.isNullOrEmpty()) return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { i ->
                val o = array.optJSONObject(i) ?: return@mapNotNull null
                val key = o.optString("key", "")
                if (key.isEmpty()) return@mapNotNull null
                HistoryItem(
                    key = key,
                    sourceId = o.optString("sourceId", HistoryItem.LOCAL_SOURCE),
                    comicId = o.optString("comicId", ""),
                    title = o.optString("title", ""),
                    cover = o.optString("cover", ""),
                    chapterTitle = o.optString("chapterTitle", ""),
                    chapterIndex = o.optInt("chapterIndex", -1),
                    chapterUuid = o.optString("chapterUuid", ""),
                    updatedAt = o.optLong("updatedAt", 0L)
                )
            }
        }.getOrDefault(emptyList())
    }
}
