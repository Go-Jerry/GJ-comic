package com.gcomic.app.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.mutableStateMapOf
import org.json.JSONArray
import org.json.JSONObject

/**
 * 一本书的阅读进度：精确到「章节 + 页码」。
 * 每次翻页即写入 SharedPreferences，因此退出阅读页、关闭应用甚至异常退出后都能续读。
 */
data class ReadingProgressItem(
    /** 唯一键：本地为 comic.id，在线为 "sourceId:pathWord" */
    val key: String,
    /** "local" 或图源 id */
    val sourceId: String,
    /** 本地 comic.id；在线 pathWord */
    val comicId: String,
    val title: String,
    val cover: String,
    /** 本地章节下标；在线为 -1 */
    val chapterIndex: Int,
    /** 在线章节 uuid；本地为空 */
    val chapterUuid: String,
    val chapterTitle: String,
    /** 页码（0 起） */
    val page: Int,
    val updatedAt: Long,
    /**
     * 本书已读过的章节标识：本地为章节下标的字符串，在线为章节 uuid。
     * 详情页章节列表用它把已读章节名置灰。
     */
    val readChapters: Set<String> = emptySet()
) {
    val isLocal: Boolean get() = sourceId == HistoryItem.LOCAL_SOURCE
}

/** 阅读进度存储：SharedPreferences 持久化 + Compose 可观察 */
object ReadingProgress {

    private const val PREF_NAME = "gcomic_reading_progress"
    private const val KEY_ITEMS = "items"
    private const val MAX_ITEMS = 300

    /** 单本书保留的「已读章节」上限，防止超长连载把进度记录撑爆 */
    private const val MAX_READ_CHAPTERS = 2000

    private var prefs: SharedPreferences? = null
    private val _items = mutableStateMapOf<String, ReadingProgressItem>()

    fun ensureLoaded(context: Context) {
        if (prefs != null) return
        val sp = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        prefs = sp
        _items.clear()
        decode(sp.getString(KEY_ITEMS, null)).forEach { _items[it.key] = it }
    }

    /** 读取某本书的进度；没有则返回 null（此时入口显示「开始阅读」） */
    fun get(context: Context, key: String): ReadingProgressItem? {
        ensureLoaded(context)
        return _items[key]
    }

    fun has(context: Context, key: String): Boolean = get(context, key) != null

    /** 已记录进度的书籍数量（备份提示用） */
    fun count(context: Context): Int {
        ensureLoaded(context)
        return _items.size
    }

    /**
     * 某本书已读过的章节标识集合（本地为章节下标字符串，在线为章节 uuid）。
     * 详情页据此把已读章节名称置灰。
     */
    fun readKeys(context: Context, key: String): Set<String> {
        ensureLoaded(context)
        return _items[key]?.readChapters.orEmpty()
    }

    /** 把「已读章节」并入既有集合（同一章节只保留一条，超出上限时丢弃最早的记录） */
    private fun withRead(previous: ReadingProgressItem?, chapter: String): Set<String> {
        if (chapter.isEmpty()) return previous?.readChapters.orEmpty()
        val merged = LinkedHashSet<String>(previous?.readChapters.orEmpty())
        merged.remove(chapter)
        merged.add(chapter)
        if (merged.size <= MAX_READ_CHAPTERS) return merged
        return LinkedHashSet(merged.toList().takeLast(MAX_READ_CHAPTERS))
    }

    /** 记录 / 更新进度 */
    fun save(context: Context, item: ReadingProgressItem) {
        ensureLoaded(context)
        _items[item.key] = item
        if (_items.size > MAX_ITEMS) {
            runCatching {
                _items.entries.sortedBy { it.value.updatedAt }
                    .take(_items.size - MAX_ITEMS)
                    .forEach { _items.remove(it.key) }
            }
        }
        persist()
    }

    fun saveLocal(context: Context, comic: Comic, chapterIndex: Int, page: Int) {
        val chapter = comic.chapters.getOrNull(chapterIndex) ?: return
        ensureLoaded(context)
        save(
            context,
            ReadingProgressItem(
                key = comic.id,
                sourceId = HistoryItem.LOCAL_SOURCE,
                comicId = comic.id,
                title = comic.title,
                cover = comic.coverPath.orEmpty(),
                chapterIndex = chapterIndex,
                chapterUuid = "",
                chapterTitle = chapter.title,
                page = page.coerceAtLeast(0),
                updatedAt = System.currentTimeMillis(),
                readChapters = withRead(_items[comic.id], chapterIndex.toString())
            )
        )
    }

    fun saveOnline(
        context: Context,
        sourceId: String,
        pathWord: String,
        title: String,
        cover: String,
        chapterUuid: String,
        chapterTitle: String,
        page: Int
    ) {
        ensureLoaded(context)
        val key = "$sourceId:$pathWord"
        save(
            context,
            ReadingProgressItem(
                key = key,
                sourceId = sourceId,
                comicId = pathWord,
                title = title,
                cover = cover,
                chapterIndex = -1,
                chapterUuid = chapterUuid,
                chapterTitle = chapterTitle,
                page = page.coerceAtLeast(0),
                updatedAt = System.currentTimeMillis(),
                readChapters = withRead(_items[key], chapterUuid)
            )
        )
    }

    /** 清理某本书的进度（例如章节已不存在） */
    fun remove(context: Context, key: String) {
        ensureLoaded(context)
        if (_items.remove(key) != null) persist()
    }

    /** 批量清理进度（「清空阅读记录」多选场景使用），有变化才落盘 */
    fun removeAll(context: Context, keys: Collection<String>) {
        ensureLoaded(context)
        var changed = false
        keys.forEach { if (_items.remove(it) != null) changed = true }
        if (changed) persist()
    }

    /** 全部阅读进度（按最近阅读时间倒序），供「导出已阅读章节记录」逐本整理 */
    fun items(context: Context): List<ReadingProgressItem> {
        ensureLoaded(context)
        return _items.values.sortedByDescending { it.updatedAt }
    }

    /**
     * 每本书的最后阅读时间（key -> updatedAt）。
     * 书架据此把最近读过的书排到最前；Compose 读取该方法即可观察到进度变化。
     */
    fun readTimes(context: Context): Map<String, Long> {
        ensureLoaded(context)
        return _items.mapValues { it.value.updatedAt }
    }

    private fun persist() {
        prefs?.edit()?.putString(KEY_ITEMS, exportJson())?.apply()
    }

    /** 进度项转 JSON（持久化与导出共用） */
    private fun encode(item: ReadingProgressItem): JSONObject = JSONObject().apply {
        put("key", item.key)
        put("sourceId", item.sourceId)
        put("comicId", item.comicId)
        put("title", item.title)
        put("cover", item.cover)
        put("chapterIndex", item.chapterIndex)
        put("chapterUuid", item.chapterUuid)
        put("chapterTitle", item.chapterTitle)
        put("page", item.page)
        put("updatedAt", item.updatedAt)
        put("readChapters", JSONArray().apply { item.readChapters.forEach { put(it) } })
    }

    /** 导出全部阅读进度：JSON 数组字符串，供「保存用户信息」写入备份文件 */
    fun exportJson(): String {
        val array = JSONArray()
        _items.values.sortedByDescending { it.updatedAt }.forEach { array.put(encode(it)) }
        return array.toString()
    }

    /**
     * 从备份文件导入阅读进度。
     * @param clearExisting true = 先清空现有进度，再由文件写入（文件取代当前数据）
     * @param overwrite true = 同一本书以文件进度为准覆盖；false = 保留现有进度，仅补写缺失的书
     * @return 实际写入的进度数量
     */
    fun importJson(raw: String, clearExisting: Boolean, overwrite: Boolean): Int {
        if (prefs == null) return 0
        val incoming = decode(raw)
        if (incoming.isEmpty()) return 0
        if (clearExisting) _items.clear()
        var written = 0
        incoming.forEach { item ->
            if (_items.containsKey(item.key) && !overwrite) return@forEach
            _items[item.key] = item
            written++
        }
        persist()
        return written
    }

    private fun decode(raw: String?): List<ReadingProgressItem> {
        if (raw.isNullOrEmpty()) return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { i ->
                val o = array.optJSONObject(i) ?: return@mapNotNull null
                val key = o.optString("key", "")
                if (key.isEmpty()) return@mapNotNull null
                ReadingProgressItem(
                    key = key,
                    sourceId = o.optString("sourceId", HistoryItem.LOCAL_SOURCE),
                    comicId = o.optString("comicId", ""),
                    title = o.optString("title", ""),
                    cover = o.optString("cover", ""),
                    chapterIndex = o.optInt("chapterIndex", -1),
                    chapterUuid = o.optString("chapterUuid", ""),
                    chapterTitle = o.optString("chapterTitle", ""),
                    page = o.optInt("page", 0),
                    updatedAt = o.optLong("updatedAt", 0L),
                    readChapters = o.optJSONArray("readChapters")?.let { arr ->
                        (0 until arr.length()).mapNotNull { i ->
                            arr.optString(i, "").takeIf { it.isNotEmpty() }
                        }.toSet()
                    }.orEmpty()
                )
            }
        }.getOrDefault(emptyList())
    }
}
