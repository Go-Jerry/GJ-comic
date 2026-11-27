package com.gcomic.app.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.mutableStateListOf
import com.gcomic.app.data.online.OnlineComic
import org.json.JSONArray
import org.json.JSONObject

/**
 * 在线漫画收藏：SharedPreferences 持久化 + Compose 可观察列表。
 */
object Favorites {

    private const val PREF_NAME = "gcomic_favorites"
    private const val KEY_ITEMS = "items"

    private var prefs: SharedPreferences? = null
    private val _items = mutableStateListOf<OnlineComic>()

    /** 收藏列表（最近收藏在前） */
    val items: List<OnlineComic> get() = _items

    fun ensureLoaded(context: Context) {
        if (prefs != null) return
        val sp = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        prefs = sp
        _items.clear()
        _items.addAll(decode(sp.getString(KEY_ITEMS, null)))
    }

    fun isFavorite(context: Context, key: String): Boolean {
        ensureLoaded(context)
        return _items.any { it.key == key }
    }

    /** 切换收藏状态；返回 true 表示已收藏，false 表示已取消收藏 */
    fun toggle(context: Context, comic: OnlineComic): Boolean {
        ensureLoaded(context)
        val index = _items.indexOfFirst { it.key == comic.key }
        val added = if (index >= 0) {
            _items.removeAt(index)
            // 取消收藏时同步剔除「因更新置顶」与「最后一次操作时间」记录，
            // 避免重新收藏后又跳进置顶块，或带着旧时间戳插到第二层前面
            ShelfOrder.unpinOnline(context, listOf(comic.key))
            ShelfOrder.clearOps(context, listOf(comic.key))
            false
        } else {
            _items.add(0, comic)
            // 「最近收藏」是书架第二层的一类操作：打点记录时间，使新收藏按时间参与第二层排序
            ShelfOrder.markOp(context, comic.key)
            true
        }
        persist()
        return added
    }

    /** 批量移除收藏（多选删除用），keys 为 OnlineComic.key */
    fun removeAll(context: Context, keys: Collection<String>) {
        ensureLoaded(context)
        val targets = _items.filter { it.key in keys }
        if (targets.isEmpty()) return
        targets.forEach { _items.remove(it) }
        val targetKeys = targets.map { it.key }
        ShelfOrder.unpinOnline(context, targetKeys)
        ShelfOrder.clearOps(context, targetKeys)
        persist()
    }

    private fun persist() {
        prefs?.edit()?.putString(KEY_ITEMS, exportJson())?.apply()
    }

    /** 收藏项转 JSON（持久化与导出共用） */
    private fun encode(comic: OnlineComic): JSONObject = JSONObject().apply {
        put("sourceId", comic.sourceId)
        put("pathWord", comic.pathWord)
        put("title", comic.title)
        put("author", comic.author)
        put("cover", comic.cover)
        put("theme", comic.theme)
        put("brief", comic.brief)
        put("status", comic.status)
        put("updated", comic.updated)
    }

    /** 导出全部收藏：JSON 数组字符串，供「保存用户信息」写入备份文件 */
    fun exportJson(): String {
        val array = JSONArray()
        _items.forEach { array.put(encode(it)) }
        return array.toString()
    }

    /**
     * 从备份文件导入收藏。
     * @param merge true = 与现有收藏合并（已存在的跳过）；false = 先清空现有收藏，再由文件写入
     * @return 实际写入的收藏数量
     */
    fun importJson(raw: String, merge: Boolean): Int {
        val incoming = decode(raw)
        if (incoming.isEmpty()) return 0
        if (!merge) _items.clear()
        var added = 0
        incoming.forEach { comic ->
            if (_items.none { it.key == comic.key }) {
                _items.add(comic)
                added++
            }
        }
        persist()
        return added
    }

    private fun decode(raw: String?): List<OnlineComic> {
        if (raw.isNullOrEmpty()) return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { i ->
                val o = array.optJSONObject(i) ?: return@mapNotNull null
                val pathWord = o.optString("pathWord", "")
                if (pathWord.isEmpty()) return@mapNotNull null
                OnlineComic(
                    sourceId = o.optString("sourceId", com.gcomic.app.data.online.Sources.default.id),
                    pathWord = pathWord,
                    title = o.optString("title", ""),
                    author = o.optString("author", ""),
                    cover = o.optString("cover", ""),
                    theme = o.optString("theme", ""),
                    brief = o.optString("brief", ""),
                    status = o.optString("status", ""),
                    updated = o.optString("updated", "")
                )
            }
        }.getOrDefault(emptyList())
    }

}
