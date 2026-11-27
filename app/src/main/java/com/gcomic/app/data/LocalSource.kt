package com.gcomic.app.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import java.io.BufferedInputStream
import java.io.File
import java.util.zip.ZipInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 本地漫画源：扫描 手机存储/GJ comic 目录 + 用户通过系统文件选择器导入的目录 / 压缩包 */
object LocalSource {

    private const val ROOT_DIR = "/storage/emulated/0/GJ comic"
    /** 旧版目录名：改名后仍兼容扫描，避免老用户的本地漫画被隐藏 */
    private const val LEGACY_ROOT_DIR = "/storage/emulated/0/G漫画"
    private const val PREF_NAME = "local_import_roots"
    private const val KEY_ROOTS = "roots"

    // ---------- 导入的压缩包 ----------

    private const val PREF_ZIP = "local_import_zips"
    private const val KEY_ZIPS = "zips"
    private const val ZIP_DIR = "zip_import"
    private const val ZIP_ITEM_SEP = "\u0001"
    private const val MAX_ZIP_ENTRIES = 20000

    private val IMAGE_EXTS = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp")

    // ---------- 导入目录（系统文件选择器，权限持久化） ----------

    /** 已导入目录（content:// 树 URI） */
    fun importedRoots(context: Context): List<String> {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        return prefs.getStringSet(KEY_ROOTS, emptySet())?.sorted().orEmpty()
    }

    /** 记录一个导入目录；已存在返回 false */
    fun addImportedRoot(context: Context, uri: Uri): Boolean {
        val roots = importedRoots(context).toMutableSet()
        if (!roots.add(uri.toString())) return false
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().putStringSet(KEY_ROOTS, roots).apply()
        invalidateCache()
        return true
    }

    fun removeImportedRoot(context: Context, uri: String) {
        val roots = importedRoots(context).toMutableSet()
        if (roots.remove(uri)) {
            context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .edit().putStringSet(KEY_ROOTS, roots).apply()
            invalidateCache()
        }
    }

    // ---------- 导入压缩包（zip / cbz） ----------

    /** 所选文件的显示名（兼容各类文档提供者） */
    fun displayNameOf(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
    }.getOrNull()
        ?: runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null, null, null
            )?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
        }.getOrNull()

    /** 已导入压缩包：解压目录 -> 压缩包显示名 */
    fun importedZips(context: Context): List<Pair<String, String>> =
        context.getSharedPreferences(PREF_ZIP, Context.MODE_PRIVATE)
            .getStringSet(KEY_ZIPS, emptySet())
            .orEmpty()
            .mapNotNull { raw ->
                val index = raw.indexOf(ZIP_ITEM_SEP)
                if (index <= 0) null else raw.substring(0, index) to raw.substring(index + 1)
            }
            .sortedBy { it.second }

    /** 压缩包是否为支持的格式（zip / cbz） */
    fun isZipName(name: String): Boolean =
        name.lowercase().let { it.endsWith(".zip") || it.endsWith(".cbz") }

    /**
     * 导入压缩包：把包内图片解压到应用私有目录，再按目录结构识别漫画。
     * 返回本次识别出的漫画本数；无法识别时抛异常（调用方负责提示）。
     */
    fun importZip(context: Context, uri: Uri, displayName: String): Int {
        val zipTitle = displayName.substringBeforeLast('.').ifBlank { "导入的压缩包" }
        val rootDir = File(context.filesDir, ZIP_DIR)
        if (!rootDir.exists() && !rootDir.mkdirs()) throw IllegalStateException("无法创建解压目录")
        val folder = displayName.replace(Regex("[\\\\/:*?\"<>|]"), "_").take(60)
            .ifBlank { "zip_${System.currentTimeMillis()}" }
        val dest = File(rootDir, folder)
        // 同一压缩包重复导入时覆盖旧解压结果（该目录由本应用生成，仅存放解压出的图片）
        if (dest.exists()) dest.deleteRecursively()
        if (!dest.mkdirs()) throw IllegalStateException("无法创建解压目录")

        val pages = extractZipImages(context, uri, dest)
        if (pages == 0) {
            dest.deleteRecursively()
            throw IllegalStateException("压缩包里没有可用的图片")
        }
        val comics = buildZipComics(dest, zipTitle)
        if (comics.isEmpty()) {
            dest.deleteRecursively()
            throw IllegalStateException("无法识别压缩包内的漫画结构")
        }
        val zips = importedZips(context)
            .filterNot { it.first == dest.absolutePath }
            .map { it.first + ZIP_ITEM_SEP + it.second }
            .toMutableSet()
        zips.add(dest.absolutePath + ZIP_ITEM_SEP + displayName)
        context.getSharedPreferences(PREF_ZIP, Context.MODE_PRIVATE)
            .edit().putStringSet(KEY_ZIPS, zips).apply()
        invalidateCache()
        return comics.size
    }

    /** 移除导入的压缩包：清掉记录并删除本应用解压出来的图片 */
    fun removeImportedZip(context: Context, rootPath: String) {
        val prefs = context.getSharedPreferences(PREF_ZIP, Context.MODE_PRIVATE)
        val kept = prefs.getStringSet(KEY_ZIPS, emptySet()).orEmpty()
            .filterNot { it.substringBefore(ZIP_ITEM_SEP) == rootPath }
            .toSet()
        prefs.edit().putStringSet(KEY_ZIPS, kept).apply()
        runCatching { File(rootPath).deleteRecursively() }
        invalidateCache()
    }

    /** 解压包内图片（只写图片文件，跳过隐藏项与 macOS 资源分支，防御 zip 路径穿越） */
    private fun extractZipImages(context: Context, uri: Uri, dest: File): Int {
        var count = 0
        val input = context.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("无法读取所选文件")
        input.use { raw ->
            ZipInputStream(BufferedInputStream(raw)).use { zip ->
                var entry = zip.nextEntry
                var visited = 0
                while (entry != null && visited < MAX_ZIP_ENTRIES) {
                    visited++
                    val name = entry.name.orEmpty()
                    if (!entry.isDirectory) {
                        val ext = name.substringAfterLast('.', "").lowercase()
                        val rel = safeEntryPath(name)
                        if (rel != null && ext in IMAGE_EXTS) {
                            val target = File(dest, rel)
                            target.parentFile?.mkdirs()
                            target.outputStream().use { out -> zip.copyTo(out) }
                            count++
                        }
                    }
                    zip.closeEntry()
                    entry = zip.nextEntry
                }
            }
        }
        return count
    }

    /** 压缩包条目 -> 安全的相对路径；返回 null 表示该条目应跳过 */
    private fun safeEntryPath(name: String): String? {
        val parts = name.replace('\\', '/').split('/').filter { it.isNotEmpty() && it != "." }
        if (parts.isEmpty()) return null
        if (parts.any { it == ".." }) return null
        if (parts.any { it.startsWith(".") }) return null
        if (parts.first().equals("__MACOSX", ignoreCase = true)) return null
        return parts.joinToString("/")
    }

    /**
     * 把解压目录识别成漫画：
     * - 根目录直接是图片 → 整包一本「全一话」；
     * - 一级子目录内只有图片 → 整包一本，一级子目录各为一话；
     * - 一级子目录内还有子目录 → 每个一级子目录各为一本漫画（其子目录为话）。
     */
    private fun buildZipComics(root: File, zipTitle: String): List<Comic> {
        if (!root.exists() || !root.isDirectory) return emptyList()
        val level1 = root.listFiles()?.filter { it.isDirectory }
            ?.sortedBy { fileNameSortKey(it.name) }.orEmpty()
        val rootPages = imagesIn(root).sortedBy { fileNameSortKey(it) }
        if (level1.isEmpty()) {
            if (rootPages.isEmpty()) return emptyList()
            return listOf(zipComic(root, zipTitle, listOf(Chapter("全一话", rootPages))))
        }
        val nested = level1.any { dir -> dir.listFiles()?.any { it.isDirectory } == true }
        if (!nested) {
            val chapters = level1.mapNotNull { dir ->
                val pages = imagesIn(dir).sortedBy { fileNameSortKey(it) }
                if (pages.isEmpty()) null else Chapter(dir.name, pages)
            }.toMutableList()
            if (rootPages.isNotEmpty()) chapters.add(0, Chapter("卷首图", rootPages))
            if (chapters.isEmpty()) return emptyList()
            return listOf(zipComic(root, zipTitle, chapters))
        }
        return level1.mapNotNull { dir ->
            val chapters = buildChapters(dir)
            if (chapters.isEmpty()) null else zipComic(dir, dir.name, chapters)
        }
    }

    private fun zipComic(dir: File, title: String, chapters: List<Chapter>): Comic = Comic(
        id = importedComicId("zip:${dir.absolutePath}"),
        title = title,
        author = "导入的漫画",
        description = "来自导入压缩包的漫画「$title」，共 ${chapters.size} 话。",
        coverPath = chapters.first().pages.firstOrNull(),
        chapters = chapters
    )

    /** 最近一次扫描结果（未扫描过时为 null） */
    @Volatile
    private var cached: List<Comic>? = null

    /** 已缓存的书架数据：可先渲染旧结果，再后台刷新 */
    fun cachedComics(): List<Comic>? = cached

    fun invalidateCache() {
        cached = null
    }

    /** 扫描本地漫画（手机存储/GJ comic + 已导入目录），带缓存 */
    fun loadComics(context: Context): List<Comic> {
        cached?.let { return it }
        val result = scan(context)
        cached = result
        return result
    }

    /** 后台线程扫描：避免在主线程做文件 IO 造成页面切换掉帧 */
    suspend fun loadComicsAsync(context: Context, force: Boolean = false): List<Comic> =
        withContext(Dispatchers.IO) {
            if (!force) cached?.let { return@withContext it }
            val result = scan(context)
            cached = result
            result
        }

    private fun scan(context: Context): List<Comic> {
        val result = mutableListOf<Comic>()
        scanLocalRoot(result)
        importedRoots(context).forEach { root ->
            runCatching { scanImportedRoot(context, Uri.parse(root), result) }
        }
        importedZips(context).forEach { (path, displayName) ->
            runCatching {
                buildZipComics(File(path), displayName.substringBeforeLast('.').ifBlank { "导入的压缩包" })
            }.getOrDefault(emptyList()).let { result.addAll(it) }
        }
        // 导入的 epub 电子书（每章一页的文本漫画）
        runCatching { EpubSource.loadEpubComics(context) }.getOrDefault(emptyList())
            .let { result.addAll(it) }
        return result
    }

    /** 手机存储/GJ comic（兼容旧目录 G漫画）：每个子文件夹 = 一本漫画 */
    private fun scanLocalRoot(result: MutableList<Comic>) {
        val seenIds = HashSet<String>()
        listOf(ROOT_DIR, LEGACY_ROOT_DIR).forEach rootLoop@{ rootPath ->
            val root = File(rootPath)
            if (!root.exists() || !root.isDirectory) return@rootLoop
            root.listFiles()?.filter { it.isDirectory }?.forEach dirLoop@{ dir ->
                val chapters = buildChapters(dir)
                if (chapters.isEmpty()) return@dirLoop
                val id = "local:${dir.absolutePath}"
                if (!seenIds.add(id)) return@dirLoop
                result.add(
                    Comic(
                        id = id,
                        title = dir.name,
                        author = "本地漫画",
                        description = "来自本地文件夹「${dir.name}」的漫画，共 ${chapters.size} 话。",
                        coverPath = chapters.first().pages.firstOrNull(),
                        chapters = chapters
                    )
                )
            }
        }
    }

    /**
     * 导入目录（系统文件选择器）：目录内每个子文件夹 = 一本漫画；
     * 若子文件夹内还有子文件夹，则其每个子文件夹为一话，否则整本为「全一话」；
     * 若所选目录内没有子文件夹，则把该目录本身当作一本「全一话」漫画。
     */
    private fun scanImportedRoot(context: Context, treeUri: Uri, result: MutableList<Comic>) {
        val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
        val rootName = queryDisplayName(context, treeUri, rootDocId) ?: "导入的漫画"
        val children = queryChildren(context, treeUri, rootDocId)
        val subDirs = children.filter { it.isDirectory }.sortedBy { fileNameSortKey(it.name) }
        if (subDirs.isEmpty()) {
            val pages = children.filter { it.isImage() }
                .sortedBy { fileNameSortKey(it.name) }
                .map { it.uri.toString() }
            if (pages.isEmpty()) return
            result.add(
                Comic(
                    id = importedComicId(treeUri.toString()),
                    title = rootName,
                    author = "导入的漫画",
                    description = "来自导入文件夹「$rootName」的漫画，共 1 话。",
                    coverPath = pages.firstOrNull(),
                    chapters = listOf(Chapter("全一话", pages))
                )
            )
            return
        }
        subDirs.forEach { dir ->
            val inner = queryChildren(context, treeUri, dir.docId)
            val innerDirs = inner.filter { it.isDirectory }.sortedBy { fileNameSortKey(it.name) }
            val chapters = if (innerDirs.isNotEmpty()) {
                innerDirs.mapNotNull { ch ->
                    val pages = queryChildren(context, treeUri, ch.docId)
                        .filter { it.isImage() }
                        .sortedBy { fileNameSortKey(it.name) }
                        .map { it.uri.toString() }
                    if (pages.isEmpty()) null else Chapter(ch.name, pages)
                }
            } else {
                val pages = inner.filter { it.isImage() }
                    .sortedBy { fileNameSortKey(it.name) }
                    .map { it.uri.toString() }
                if (pages.isEmpty()) emptyList() else listOf(Chapter("全一话", pages))
            }
            if (chapters.isEmpty()) return@forEach
            result.add(
                Comic(
                    id = importedComicId(dir.uri.toString()),
                    title = dir.name,
                    author = "导入的漫画",
                    description = "来自导入文件夹「${dir.name}」的漫画，共 ${chapters.size} 话。",
                    coverPath = chapters.first().pages.firstOrNull(),
                    chapters = chapters
                )
            )
        }
    }

    /** SAF 目录树中的一个条目 */
    private data class DocEntry(
        val docId: String,
        val name: String,
        val isDirectory: Boolean,
        val uri: Uri
    )

    private fun DocEntry.isImage(): Boolean =
        !isDirectory && name.substringAfterLast('.', "").lowercase() in IMAGE_EXTS

    private fun queryChildren(context: Context, treeUri: Uri, parentDocId: String): List<DocEntry> {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val out = mutableListOf<DocEntry>()
        runCatching {
            context.contentResolver.query(
                childrenUri,
                arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE
                ),
                null, null, null
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val docId = cursor.getString(0) ?: continue
                    val name = cursor.getString(1) ?: continue
                    val mime = cursor.getString(2).orEmpty()
                    out.add(
                        DocEntry(
                            docId = docId,
                            name = name,
                            isDirectory = mime == DocumentsContract.Document.MIME_TYPE_DIR,
                            uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                        )
                    )
                }
            }
        }
        return out
    }

    private fun queryDisplayName(context: Context, treeUri: Uri, docId: String): String? {
        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
        return runCatching {
            context.contentResolver.query(
                docUri,
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null, null, null
            )?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
        }.getOrNull()
    }

    /** 导入漫画的稳定 id（基于 content URI 哈希，不含路径分隔符） */
    private fun importedComicId(key: String): String =
        "import:" + key.hashCode().toUInt().toString(16)

    private fun buildChapters(dir: File): List<Chapter> {
        val subDirs = dir.listFiles()?.filter { it.isDirectory }
            ?.sortedBy { fileNameSortKey(it.name) }
            ?: emptyList()
        if (subDirs.isNotEmpty()) {
            // 每个子文件夹为一话（按名称排序，保证与「下一章」方向一致）
            return subDirs.mapNotNull { sub ->
                val pages = imagesIn(sub).sortedBy { fileNameSortKey(it) }
                if (pages.isEmpty()) null else Chapter(sub.name, pages)
            }
        }
        // 文件夹内图片直接为一话
        val pages = imagesIn(dir).sortedBy { fileNameSortKey(it) }
        return if (pages.isEmpty()) emptyList() else listOf(Chapter("全一话", pages))
    }

    private fun imagesIn(dir: File): List<String> =
        dir.listFiles()?.filter { it.isFile && it.extension.lowercase() in IMAGE_EXTS }
            ?.map { it.absolutePath } ?: emptyList()

    /** 文件名排序键：数字部分按数值、其余按字典序 */
    private fun fileNameSortKey(path: String): String {
        val name = path.substringAfterLast('/').substringBeforeLast('.')
        val digits = Regex("\\d+").findAll(name).map { it.value }.toList()
        return if (digits.isNotEmpty()) {
            digits.joinToString("") { it.padStart(8, '0') } + name
        } else {
            name
        }
    }

    fun getComic(context: Context, id: String): Comic? =
        loadComics(context).firstOrNull { it.id == id }
}
