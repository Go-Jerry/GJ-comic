package com.gcomic.app.data.online.js

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/**
 * 脚本图源的设置项读写。
 *
 * 脚本在自身里用 `settings = { key: {title, type, default, options} }` 声明可配置项，
 * 运行时的 `loadSetting(key)` 会问宿主取值。宿主侧统一存在
 * `venera_src_<scriptKey>` 这个 SharedPreferences 的 `s_<key>` 上（键名与 [VeneraHost] 一致），
 * 用户没设置过时不写入，脚本自然回落到自己声明的默认值。
 *
 * 值一律按 JSON 字面量存取：字符串带引号（`"xx"`），数字 / 布尔原样，
 * 这样 `loadSetting()` 返回给脚本的类型与脚本默认值保持一致。
 */
object VeneraSourceSettings {

    /** 单个设置项声明 */
    data class Def(
        val key: String,
        val label: String,
        /** 脚本声明的类型：input / select / switch 等，宿主未识别的类型按文本输入处理 */
        val type: String,
        /** 默认值的 JSON 字面量，`null` 表示脚本没给默认值 */
        val defaultJson: String,
        val options: List<Option>
    )

    data class Option(val value: String, val text: String)

    private const val PREF_PREFIX = "venera_src_"
    private const val KEY_PREFIX = "s_"

    /** 解析脚本上报的设置项结构（[VeneraEngine.SourceMeta.settingsJson]） */
    fun defs(settingsJson: String?): List<Def> {
        if (settingsJson.isNullOrBlank() || settingsJson == "[]") return emptyList()
        val arr = runCatching { JSONArray(settingsJson) }.getOrNull() ?: return emptyList()
        val out = ArrayList<Def>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val key = o.optString("key")
            if (key.isBlank()) continue
            val opts = ArrayList<Option>()
            o.optJSONArray("options")?.let { list ->
                for (j in 0 until list.length()) {
                    val item = list.optJSONObject(j) ?: continue
                    val value = item.optString("value")
                    opts.add(Option(value, item.optString("text").ifBlank { value }))
                }
            }
            out.add(
                Def(
                    key = key,
                    label = o.optString("label").ifBlank { key },
                    type = o.optString("type").ifBlank { "input" }.lowercase(),
                    defaultJson = jsonify(o.opt("default")),
                    options = opts
                )
            )
        }
        return out
    }

    private fun prefs(context: Context, scriptKey: String): SharedPreferences =
        context.getSharedPreferences(PREF_PREFIX + scriptKey.ifBlank { "unknown" }, Context.MODE_PRIVATE)

    /** 用户已保存的值；没设置过返回 null（对应脚本回落默认值） */
    fun savedJson(context: Context, scriptKey: String, key: String): String? =
        prefs(context, scriptKey).getString(KEY_PREFIX + key, null)

    /** 当前生效值：用户设置优先，其次脚本默认值，都没有给 "null" */
    fun currentJson(context: Context, scriptKey: String, def: Def): String =
        savedJson(context, scriptKey, def.key) ?: def.defaultJson

    /** 写入设置值；传 null 表示清除、回到脚本默认值 */
    fun setValue(context: Context, scriptKey: String, key: String, json: String?) {
        val edit = prefs(context, scriptKey).edit()
        if (json == null || json == "null") edit.remove(KEY_PREFIX + key) else edit.putString(KEY_PREFIX + key, json)
        edit.apply()
    }

    /** 有用户保存值的设置项数量（用于界面上标注「已修改」） */
    fun modifiedCount(context: Context, scriptKey: String, defs: List<Def>): Int =
        defs.count { savedJson(context, scriptKey, it.key) != null }

    // ------------------------------------------------------------------ 值的文本化

    /** 值 -> 纯文本（去引号），用于输入框初值 */
    fun plainText(json: String): String = when {
        json == "null" -> ""
        json.length >= 2 && json.startsWith("\"") && json.endsWith("\"") ->
            runCatching { JSONArray("[$json]").optString(0) }.getOrElse { json.trim('"') }
        else -> json
    }

    /** 纯文本 -> JSON 字面量：select / switch 之外的文本项一律按字符串存 */
    fun quoteText(text: String): String = JSONObject.quote(text)

    fun isTrue(json: String): Boolean = json == "true"

    /** 界面上显示的值：select 显示选项文案，开关显示开 / 关，其余直接显示 */
    fun displayText(def: Def, json: String): String = when (def.type) {
        "switch" -> if (isTrue(json)) "开" else "关"
        "select" -> def.options.firstOrNull { it.value == plainText(json) }?.text ?: plainText(json)
        else -> plainText(json).ifBlank { "未设置" }
    }

    private fun jsonify(value: Any?): String = when (value) {
        null, JSONObject.NULL -> "null"
        is String -> JSONObject.quote(value)
        is Boolean, is Number -> value.toString()
        else -> runCatching { JSONObject.quote(value.toString()) }.getOrDefault("null")
    }
}
