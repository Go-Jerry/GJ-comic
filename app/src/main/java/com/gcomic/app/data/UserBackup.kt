package com.gcomic.app.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.gcomic.app.data.online.script.SourceConfigBackup
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 用户信息备份：把「收藏列表 + 阅读进度 + 收藏分组 + 用户设置」打包成一个 JSON 文件，
 * 由用户选择目录保存；也可读取用户选中的备份文件并按指定方式导入。
 *
 * 备份文件内容（gcomic_backup_yyyyMMdd_HHmmss.json）：
 * {
 *   "app": "GJ comic",
 *   "type": "user_backup",
 *   "version": 3,
 *   "exportedAt": 1710000000000,
 *   "favorites": [ ... ],   // 与 Favorites 内部存储结构一致
 *   "progress":  [ ... ],   // 与 ReadingProgress 内部存储结构一致
 *   "groups": { "defaultName": "...", "groups": [ ... ], "assign": { ... }, "collapsed": [ ... ] },
 *   "settings": { ... }     // 阅读设置等全部 SharedPreferences 键值（随备份一并导出）
 * }
 */
object UserBackup {

    /** 4 = 新增 sourceSettings（图源脚本设置项，不含登录态）；3 = 新增 settings（用户设置）；2 = 新增 groups；1 = 只有收藏与进度 */
    private const val VERSION = 4

    /** 导入方式：决定收藏、阅读进度与收藏分组如何处理当前本地数据 */
    enum class ImportMode(
        val title: String,
        val desc: String,
        /** true = 清空当前收藏，完全由文件取代；false = 与当前收藏合并 */
        val replaceFavorites: Boolean,
        /** true = 同一本书以文件进度覆盖；false = 保留当前进度，只补写缺失的书 */
        val overwriteProgress: Boolean
    ) {
        REPLACE("替换当前数据", "收藏、进度与分组都换成文件内容", true, true),
        MERGE_OVERWRITE("合并收藏·覆盖进度", "收藏与分组合并，进度用文件", false, true),
        MERGE_KEEP("合并收藏·保留进度", "收藏与分组合并，现有进度保留", false, false)
    }

    /** 导入结果统计，用于回执提示；settings 为写入的设置项数量（未导入设置时为 0） */
    data class Stats(
        val favorites: Int,
        val progress: Int,
        val groups: Int = 0,
        val settings: Int = 0,
        /** 写入的图源脚本设置项数量（未导入图源配置时为 0） */
        val sources: Int = 0
    )

    /** 备份文件解析结果 */
    class Backup(
        val favoritesJson: String,
        val progressJson: String,
        val exportedAt: Long,
        /** 分组信息；旧版本备份文件没有该字段时为 null */
        val groupsJson: String? = null,
        /** 用户设置（JSON 字符串）；v2 及更早的备份文件没有该字段时为 null */
        val settingsJson: String? = null,
        /** 图源脚本设置项（JSON 字符串）；v3 及更早的备份文件没有该字段时为 null */
        val sourceSettingsJson: String? = null
    )

    /** 备份文件名：gcomic_backup_20261018_153000.json */
    fun fileName(): String {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
        return "gcomic_backup_$stamp.json"
    }

    /** 当前本地数据量：收藏项数 / 有阅读进度的书籍数 / 分组数 */
    fun counts(context: Context): Stats {
        Favorites.ensureLoaded(context)
        ReadingProgress.ensureLoaded(context)
        GroupStore.ensureLoaded(context)
        return Stats(Favorites.items.size, ReadingProgress.count(context), GroupStore.groups.size)
    }

    /** 组装备份内容（需保证 Favorites / ReadingProgress / GroupStore 已加载） */
    fun build(context: Context): String {
        Favorites.ensureLoaded(context)
        ReadingProgress.ensureLoaded(context)
        GroupStore.ensureLoaded(context)
        return JSONObject().apply {
            put("app", "GJ comic")
            put("type", "user_backup")
            put("version", VERSION)
            put("exportedAt", System.currentTimeMillis())
            put("favorites", JSONArray(Favorites.exportJson()))
            put("progress", JSONArray(ReadingProgress.exportJson()))
            GroupStore.exportJson()?.let { put("groups", JSONObject(it)) }
            // 用户设置随收藏 / 阅读记录一次导出，不弹任何选项
            put("settings", JSONObject(ReaderSettingsStore.exportJson(context)))
            // 图源配置：只导出脚本设置项（服务器地址、渠道等），不带任何登录态，也不弹选项
            put("sourceSettings", SourceConfigBackup.export(context))
        }.toString()
    }

    /** 写入用户通过 SAF 选定的目录，成功返回文件 Uri，失败返回 null */
    fun writeToDirectory(context: Context, treeUri: Uri, content: String): Uri? = runCatching {
        val docId = DocumentsContract.getTreeDocumentId(treeUri)
        val dirUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
        val fileUri = DocumentsContract.createDocument(
            context.contentResolver, dirUri, "application/json", fileName()
        ) ?: return null
        context.contentResolver.openOutputStream(fileUri)?.use { out ->
            out.write(content.toByteArray(Charsets.UTF_8))
            out.flush()
        }
        fileUri
    }.getOrNull()

    /** 读取用户选定的备份文件；不是本软件的备份文件时返回 null */
    fun read(context: Context, uri: Uri): Backup? = runCatching {
        val text = context.contentResolver.openInputStream(uri)?.use {
            it.readBytes().toString(Charsets.UTF_8)
        } ?: return null
        val root = JSONObject(text)
        if (root.optString("type") != "user_backup") return null
        val favorites = root.optJSONArray("favorites") ?: JSONArray()
        val progress = root.optJSONArray("progress") ?: JSONArray()
        val groups = root.optJSONObject("groups")
        val settings = root.optJSONObject("settings")
        val sourceSettings = root.optJSONObject("sourceSettings")
        Backup(
            favoritesJson = favorites.toString(),
            progressJson = progress.toString(),
            exportedAt = root.optLong("exportedAt", 0L),
            groupsJson = groups?.toString(),
            settingsJson = settings?.toString(),
            sourceSettingsJson = sourceSettings?.toString()
        )
    }.getOrNull()

    /** 按选定方式导入备份（分组随收藏一起处理；importSettings 为 true 时一并还原用户设置） */
    fun apply(
        context: Context,
        backup: Backup,
        mode: ImportMode,
        importSettings: Boolean = false
    ): Stats {
        Favorites.ensureLoaded(context)
        ReadingProgress.ensureLoaded(context)
        GroupStore.ensureLoaded(context)
        val favorites = Favorites.importJson(backup.favoritesJson, merge = !mode.replaceFavorites)
        val progress = ReadingProgress.importJson(
            backup.progressJson,
            clearExisting = mode.replaceFavorites,
            overwrite = mode.overwriteProgress
        )
        val groups = GroupStore.importJson(context, backup.groupsJson, merge = !mode.replaceFavorites)
        val settings = if (importSettings) {
            ReaderSettingsStore.importJson(context, backup.settingsJson)
        } else {
            0
        }
        return Stats(favorites, progress, groups, settings)
    }

    /**
     * 「我的」页导入弹窗用的选项：覆盖 / 合并 二选一 + 导入范围（收藏记录（含分组）/ 阅读进度 / 用户设置）。
     *
     * replace=true 属破坏性操作：先清空本机对应数据，再由文件内容取代；
     * replace=false 为合并：收藏按唯一键去重合并，阅读进度只补写本机缺失的书。
     * settings=true 时用文件里的设置覆盖本机同名设置项，不勾选则本机设置保持原样。
     */
    data class Options(
        val replace: Boolean,
        val favorites: Boolean,
        val progress: Boolean,
        val settings: Boolean = false,
        /** 是否导入图源配置（脚本设置项）；备份文件里没有该段时导入为空操作 */
        val sources: Boolean = false
    )

    /** 按勾选范围与覆盖/合并方式导入；未勾选的类别保持本机数据不变（分组随收藏一起导入） */
    fun apply(context: Context, backup: Backup, options: Options): Stats {
        Favorites.ensureLoaded(context)
        ReadingProgress.ensureLoaded(context)
        GroupStore.ensureLoaded(context)
        val favorites = if (options.favorites) {
            Favorites.importJson(backup.favoritesJson, merge = !options.replace)
        } else {
            0
        }
        val progress = if (options.progress) {
            ReadingProgress.importJson(
                backup.progressJson,
                clearExisting = options.replace,
                overwrite = options.replace
            )
        } else {
            0
        }
        val groups = if (options.favorites) {
            GroupStore.importJson(context, backup.groupsJson, merge = !options.replace)
        } else {
            0
        }
        val settings = if (options.settings) {
            ReaderSettingsStore.importJson(context, backup.settingsJson)
        } else {
            0
        }
        val sources = if (options.sources) {
            SourceConfigBackup.apply(context, backup.sourceSettingsJson)
        } else {
            0
        }
        return Stats(favorites, progress, groups, settings, sources)
    }
}
