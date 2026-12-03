package com.gcomic.app.data.online.script

import android.content.Context
import com.gcomic.app.data.online.ComicSource
import org.json.JSONObject

/**
 * 脚本图源的「设置项」备份：只搬运脚本声明过的设置值（prefs 里 s_ 前缀的键），
 * 不碰登录态（d_token / cookie 等），符合既定边界「导出不带登录状态」。
 *
 * 存储格式与 VeneraHost 的 save_setting / load_setting 完全一致：偏好文件名 venera_src_<脚本key>，键名 s_<设置key>，
 * 值为 JSON 字面量（字符串带引号、布尔为 true/false）。
 */
object SourceConfigBackup {

    private const val PREF_PREFIX = "venera_src_"
    private const val KEY_PREFIX = "s_"

    /** 当前已安装脚本源的 key 列表；读不到时返回空列表，不影响其余备份内容 */
    private fun scriptKeys(context: Context): List<String> = runCatching {
        val sources = ArrayList<ComicSource>()
        VeneraSources.builtIn(context).forEach { sources.add(it) }
        runCatching { VeneraSources.custom(context) }.getOrDefault(emptyList<ComicSource>())
            .forEach { sources.add(it) }
        val keys = LinkedHashSet<String>()
        sources.forEach { source ->
            val key = (source as? VeneraComicSource)?.scriptKey
            if (!key.isNullOrBlank()) keys.add(key)
        }
        keys.toList()
    }.getOrDefault(emptyList())

    /** 备份结构：{ "nhentai": { "s_base_url": "\"...\"", "s_switch": "true" }, ... } */
    fun export(context: Context): JSONObject = JSONObject().apply {
        for (key in scriptKeys(context)) {
            val stored = runCatching {
                context.getSharedPreferences(PREF_PREFIX + key, Context.MODE_PRIVATE).all
            }.getOrNull() ?: continue
            val per = JSONObject()
            for ((k, v) in stored) {
                if (k.startsWith(KEY_PREFIX) && v is String) per.put(k, v)
            }
            if (per.length() > 0) put(key, per)
        }
    }

    /** 备份文件里包含多少个已改动的设置项，用于导出/导入回执 */
    fun count(json: JSONObject?): Int {
        if (json == null) return 0
        var total = 0
        val keys = json.keys()
        while (keys.hasNext()) {
            total += json.optJSONObject(keys.next())?.length() ?: 0
        }
        return total
    }

    /** 把备份里的设置项写回本机；只覆盖备份中出现的键，其余设置保持本机现状 */
    fun apply(context: Context, json: String?): Int {
        if (json.isNullOrBlank()) return 0
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return 0
        var written = 0
        val keys = root.keys()
        while (keys.hasNext()) {
            val scriptKey = keys.next()
            val per = root.optJSONObject(scriptKey) ?: continue
            val edit = context.getSharedPreferences(PREF_PREFIX + scriptKey, Context.MODE_PRIVATE).edit()
            val fields = per.keys()
            while (fields.hasNext()) {
                val name = fields.next()
                if (!name.startsWith(KEY_PREFIX)) continue
                when (val value = per.opt(name)) {
                    null, JSONObject.NULL -> edit.remove(name)
                    is String -> edit.putString(name, value)
                    else -> edit.putString(name, value.toString())
                }
                written++
            }
            edit.apply()
        }
        return written
    }
}
