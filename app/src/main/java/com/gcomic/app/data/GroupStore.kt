package com.gcomic.app.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import org.json.JSONArray
import org.json.JSONObject

/**
 * 在线收藏的分组：分组名列表 + 收藏项到分组的映射，均持久化到 SharedPreferences。
 * 未分配或分组被删除的条目自动落回「默认分组」。
 */
object GroupStore {

    /** 默认分组的初始名（首次安装时的名字，之后允许用户改名，名字状态见 [defaultGroup]） */
    const val DEFAULT_GROUP = "默认分组"

    private const val PREF_NAME = "gcomic_groups"
    private const val KEY_GROUPS = "groups"
    private const val KEY_ASSIGN = "assign"
    private const val KEY_COLLAPSED = "collapsed"
    private const val KEY_DEFAULT_NAME = "defaultName"

    private var prefs: SharedPreferences? = null
    private val _groups = mutableStateListOf(DEFAULT_GROUP)
    /** 默认分组当前的名字：身份由「落在默认分组」这一事实决定，名字可改 */
    private var _defaultName: String = DEFAULT_GROUP

    /** 默认分组当前名（可被用户改名为任意名字，但不允许与其它分组重名） */
    val defaultGroup: String get() = _defaultName
    private val _assign = mutableStateMapOf<String, String>()
    /** 书架上被折叠的分组名集合（只有值 true 才折叠，默认展开） */
    private val _collapsed = mutableStateMapOf<String, Boolean>()

    /** 分组列表，首项恒为默认分组 */
    val groups: List<String> get() = _groups

    /**
     * 是否在书架上按分组展示：至少两个分组（含默认分组）才分组。
     * 只有一个分组时不分组建标题，在线收藏平铺展示。
     */
    val shouldShowGroups: Boolean get() = _groups.size >= 2

    fun ensureLoaded(context: Context) {
        if (prefs != null) return
        val sp = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        prefs = sp
        // 默认分组名字：老版本没有该键，按初始名「默认分组」读，用户改过名就沿用改后的名字
        _defaultName = sp.getString(KEY_DEFAULT_NAME, null)?.trim().orEmpty()
            .ifEmpty { DEFAULT_GROUP }
        _groups.clear()
        runCatching {
            val raw = sp.getString(KEY_GROUPS, null)
            if (!raw.isNullOrEmpty()) {
                val array = JSONArray(raw)
                for (i in 0 until array.length()) {
                    val name = array.optString(i, "").trim()
                    // 顺序即书架展示顺序，默认分组也参与排序，因此这里不再把它排除在外
                    if (name.isNotEmpty() && name !in _groups) {
                        _groups.add(name)
                    }
                }
            }
        }
        // 旧版本数据（或首次安装）里没有默认分组：补在最前面，之后由用户自行上下移动
        if (_defaultName !in _groups) _groups.add(0, _defaultName)
        _assign.clear()
        runCatching {
            val raw = sp.getString(KEY_ASSIGN, null)
            if (!raw.isNullOrEmpty()) {
                val obj = JSONObject(raw)
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val group = obj.optString(key, "")
                    if (group.isNotEmpty()) _assign[key] = group
                }
            }
        }
        _collapsed.clear()
        runCatching {
            val raw = sp.getString(KEY_COLLAPSED, null)
            if (!raw.isNullOrEmpty()) {
                val array = JSONArray(raw)
                for (i in 0 until array.length()) {
                    val name = array.optString(i, "").trim()
                    if (name.isNotEmpty()) _collapsed[name] = true
                }
            }
        }
    }

    /** 分组是否折叠 */
    fun isCollapsed(name: String): Boolean = _collapsed[name] == true

    /** 折叠 / 展开单个分组（持久化，重启后保持） */
    fun toggleCollapsed(name: String) {
        if (_collapsed[name] == true) _collapsed.remove(name) else _collapsed[name] = true
        persist()
    }

    /** 一次性展开全部分组 */
    fun expandAll() {
        if (_collapsed.isEmpty()) return
        _collapsed.clear()
        persist()
    }

    /** 条目所属分组（分组不存在时回到默认分组） */
    fun groupOf(itemKey: String): String {
        val group = _assign[itemKey]
        return if (group != null && group in _groups) group else _defaultName
    }

    fun assign(itemKeys: Collection<String>, group: String) {
        itemKeys.forEach { key ->
            if (group == _defaultName) _assign.remove(key) else _assign[key] = group
        }
        persist()
    }

    /** 条目被删除时清理分组映射 */
    fun forget(itemKeys: Collection<String>) {
        itemKeys.forEach { _assign.remove(it) }
        persist()
    }

    /** 新建分组，返回 null 表示成功，否则返回错误提示 */
    fun addGroup(rawName: String): String? {
        val name = rawName.trim()
        if (name.isEmpty()) return "请输入分组名"
        if (name.length > 12) return "分组名最多 12 个字"
        if (name == _defaultName) return "该分组名已存在"
        if (name in _groups) return "该分组名已存在"
        _groups.add(name)
        persist()
        return null
    }

    /**
     * 重命名分组，返回 null 表示成功。
     *
     * 默认分组同样允许改名：它的身份是「未分配条目默认落到的那个分组」，名字只是展示用，
     * 因此改名时同步改 [_defaultName]，收藏归属不会被清空。
     */
    fun renameGroup(oldName: String, rawNewName: String): String? {
        if (oldName !in _groups) return "分组不存在"
        val name = rawNewName.trim()
        if (name.isEmpty()) return "请输入分组名"
        if (name.length > 12) return "分组名最多 12 个字"
        if (name == oldName) return null
        if (name in _groups) return "该分组名已存在"
        val index = _groups.indexOf(oldName)
        _groups[index] = name
        if (oldName == _defaultName) _defaultName = name
        _assign.keys.toList().forEach { key ->
            if (_assign[key] == oldName) _assign[key] = name
        }
        if (_collapsed.remove(oldName) != null) _collapsed[name] = true
        persist()
        return null
    }

    /**
     * 分组上移 / 下移一位：书架里的分组顺序即书架上的展示顺序。
     *
     * 默认分组与普通分组一样可以上下移动、改名（只是不能被删除）。
     *
     * @param name 目标分组；@param offset -1 上移、+1 下移
     * @return 是否真的发生了移动（已在首/末位或分组不存在时返回 false）
     */
    fun moveGroup(name: String, offset: Int): Boolean {
        val from = _groups.indexOf(name)
        if (from < 0) return false
        val to = from + offset
        if (to < 0 || to >= _groups.size) return false
        val moved = _groups.removeAt(from)
        _groups.add(to, moved)
        persist()
        return true
    }

    /** 删除分组，组内收藏自动回到默认分组 */
    fun removeGroup(name: String): Boolean {
        if (name == _defaultName) return false
        if (!_groups.remove(name)) return false
        _assign.keys.toList().forEach { key ->
            if (_assign[key] == name) _assign.remove(key)
        }
        _collapsed.remove(name)
        persist()
        return true
    }

    /**
     * 导出分组数据（分组列表 / 归属映射 / 折叠态 / 默认分组名），供「保存用户信息」写入备份文件。
     * 尚未加载时返回 null，避免把空分组写进备份覆盖用户真实数据。
     */
    fun exportJson(): String? {
        if (prefs == null) return null
        val groupsArray = JSONArray()
        _groups.forEach { groupsArray.put(it) }
        val assignObject = JSONObject()
        _assign.forEach { (key, group) -> assignObject.put(key, group) }
        val collapsedArray = JSONArray()
        _collapsed.keys.forEach { collapsedArray.put(it) }
        return JSONObject().apply {
            put("version", 1)
            put("defaultName", _defaultName)
            put("groups", groupsArray)
            put("assign", assignObject)
            put("collapsed", collapsedArray)
        }.toString()
    }

    /**
     * 从备份文件恢复分组信息。
     * @param merge true = 合并：保留本机现有分组与归属，只追加文件里缺失的分组名与归属
     *              false = 替换：先清空本机分组，完全按文件内容重建
     * @return 恢复后的分组数量（含默认分组）；文件不含分组信息时返回 0 且不改动本机数据
     */
    fun importJson(context: Context, raw: String?, merge: Boolean): Int {
        if (raw.isNullOrEmpty()) return 0
        ensureLoaded(context)
        val root = runCatching { JSONObject(raw) }.getOrNull() ?: return 0

        val incomingGroups = mutableListOf<String>()
        root.optJSONArray("groups")?.let { array ->
            for (i in 0 until array.length()) {
                val name = array.optString(i, "").trim()
                if (name.isNotEmpty()) incomingGroups.add(name)
            }
        }
        val incomingAssign = mutableMapOf<String, String>()
        root.optJSONObject("assign")?.let { obj ->
            val keys = obj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val group = obj.optString(key, "").trim()
                if (key.isNotEmpty() && group.isNotEmpty()) incomingAssign[key] = group
            }
        }
        val incomingCollapsed = mutableListOf<String>()
        root.optJSONArray("collapsed")?.let { array ->
            for (i in 0 until array.length()) {
                val name = array.optString(i, "").trim()
                if (name.isNotEmpty()) incomingCollapsed.add(name)
            }
        }
        // 文件里记录的默认分组名：合并模式下归属到它的条目应落回本机默认分组
        val fileDefault = root.optString("defaultName", "").trim()

        if (!merge) {
            _groups.clear()
            _assign.clear()
            _collapsed.clear()
            _defaultName = fileDefault.ifEmpty { DEFAULT_GROUP }
        }
        incomingGroups.forEach { name -> if (name !in _groups) _groups.add(name) }
        if (_defaultName !in _groups) _groups.add(0, _defaultName)

        incomingAssign.forEach { (key, group) ->
            if (merge && _assign.containsKey(key)) return@forEach
            when {
                group == fileDefault || group == _defaultName -> _assign.remove(key)
                group in _groups -> _assign[key] = group
            }
        }
        incomingCollapsed.forEach { name -> if (name in _groups) _collapsed[name] = true }
        persist()
        return _groups.size
    }

    private fun persist() {
        val groupsArray = JSONArray()
        _groups.forEach { groupsArray.put(it) }
        val assignObject = JSONObject()
        _assign.forEach { (key, group) -> assignObject.put(key, group) }
        val collapsedArray = JSONArray()
        _collapsed.keys.forEach { collapsedArray.put(it) }
        prefs?.edit()
            ?.putString(KEY_GROUPS, groupsArray.toString())
            ?.putString(KEY_ASSIGN, assignObject.toString())
            ?.putString(KEY_COLLAPSED, collapsedArray.toString())
            ?.putString(KEY_DEFAULT_NAME, _defaultName)
            ?.apply()
    }
}
