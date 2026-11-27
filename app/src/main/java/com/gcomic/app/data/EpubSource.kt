package com.gcomic.app.data

import android.content.Context
import android.net.Uri
import java.io.BufferedInputStream
import java.io.File
import java.nio.charset.Charset
import java.util.zip.ZipInputStream
import org.json.JSONArray
import org.json.JSONObject

/**
 * epub 电子书源：把用户选中的 .epub 解包到应用私有目录，按 epub 规范（container.xml -> OPF -> spine）
 * 解析出书名、作者、封面与章节，正文在导入时提取为纯文本，阅读器按「文本漫画」渲染。
 *
 * 解析出的每本书都会以 [Comic] 的形式并入书架（`isText = true`，每个章节一页），
 * 因此详情页 / 阅读进度 / 历史记录等既有逻辑无需改动即可复用。
 */
object EpubSource {

    private const val PREF_NAME = "local_import_epubs"
    private const val KEY_EPUBS = "epubs"
    private const val ITEM_SEP = "\u0001"
    private const val EPUB_DIR = "epub_import"
    private const val BOOK_JSON = "book.json"
    private const val TEXT_DIR = "text"
    private const val MAX_ENTRIES = 8000
    private const val MAX_TEXT_CHARS = 200_000
    private const val ID_PREFIX = "epub:"

    private val TEXT_EXTS = setOf("xhtml", "html", "htm")

    /** 是否为 epub 文件名 */
    fun isEpubName(name: String): Boolean = name.lowercase().endsWith(".epub")

    /** 已导入的电子书：解包目录 -> 原始文件显示名 */
    fun importedEpubs(context: Context): List<Pair<String, String>> =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getStringSet(KEY_EPUBS, emptySet())
            .orEmpty()
            .mapNotNull { raw ->
                val index = raw.indexOf(ITEM_SEP)
                if (index <= 0) null else raw.substring(0, index) to raw.substring(index + 1)
            }
            .sortedBy { it.second }

    /** 导入结果：书名 + 章节数（用于提示） */
    data class ImportResult(val title: String, val chapterCount: Int)

    /**
     * 导入 epub：解包 -> 解析 OPF -> 提取每章正文 -> 写入 book.json 与记录。
     * 解析不出章节时抛异常（调用方负责提示）。
     */
    fun importEpub(context: Context, uri: Uri, displayName: String): ImportResult {
        val fallbackTitle = displayName.substringBeforeLast('.').ifBlank { "导入的电子书" }
        val rootDir = File(context.filesDir, EPUB_DIR)
        if (!rootDir.exists() && !rootDir.mkdirs()) throw IllegalStateException("无法创建解包目录")
        val folder = displayName.replace(Regex("[\\\\/:*?\"<>|]"), "_").take(60)
            .ifBlank { "epub_${System.currentTimeMillis()}" }
        val dest = File(rootDir, folder)
        // 同名电子书重复导入时覆盖旧解包结果（该目录由本应用生成）
        if (dest.exists()) dest.deleteRecursively()
        if (!dest.mkdirs()) throw IllegalStateException("无法创建解包目录")

        extractAll(context, uri, dest)

        val parsed = runCatching { parseBook(dest) }.getOrElse { error ->
            dest.deleteRecursively()
            throw IllegalStateException(error.message ?: "无法解析该 epub 文件")
        }
        if (parsed.chapters.isEmpty()) {
            dest.deleteRecursively()
            throw IllegalStateException("未能从该 epub 中解析出章节内容")
        }

        val textDir = File(dest, TEXT_DIR)
        if (!textDir.exists() && !textDir.mkdirs()) {
            dest.deleteRecursively()
            throw IllegalStateException("无法创建正文目录")
        }
        val chapterEntries = JSONArray()
        parsed.chapters.forEachIndexed { i, chapter ->
            val rel = "$TEXT_DIR/${(i + 1).toString().padStart(4, '0')}.txt"
            File(dest, rel).writeText(chapter.text, Charsets.UTF_8)
            chapterEntries.put(JSONObject().put("title", chapter.title).put("file", rel))
        }

        val cover = parsed.cover?.let { rel -> File(dest, rel).takeIf { it.isFile } }
        val title = parsed.title.ifBlank { fallbackTitle }
        val book = JSONObject()
            .put("title", title)
            .put("author", parsed.author)
            .put("cover", cover?.absolutePath.orEmpty())
            .put("chapters", chapterEntries)
        File(dest, BOOK_JSON).writeText(book.toString(), Charsets.UTF_8)

        val records = importedEpubs(context)
            .filterNot { it.first == dest.absolutePath }
            .map { (path, name) -> path + ITEM_SEP + name }
            .toMutableSet()
        records.add(dest.absolutePath + ITEM_SEP + displayName)
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().putStringSet(KEY_EPUBS, records).apply()
        LocalSource.invalidateCache()
        return ImportResult(title, parsed.chapters.size)
    }

    /** 移除导入的电子书：解除记录并删除本应用解包/提取出的文件 */
    fun removeImportedEpub(context: Context, rootPath: String) {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val kept = prefs.getStringSet(KEY_EPUBS, emptySet()).orEmpty()
            .filterNot { it.substringBefore(ITEM_SEP) == rootPath }
            .toSet()
        prefs.edit().putStringSet(KEY_EPUBS, kept).apply()
        runCatching { File(rootPath).deleteRecursively() }
        LocalSource.invalidateCache()
    }

    /** 把已导入的电子书还原成书架条目（每章一页，页面内容为其正文文本文件的绝对路径） */
    fun loadEpubComics(context: Context): List<Comic> =
        importedEpubs(context).mapNotNull { (path, displayName) ->
            runCatching { buildComic(File(path), displayName) }.getOrNull()
        }

    /** 读取某章正文（文本页内容） */
    fun readChapterText(path: String): String {
        if (path.isBlank()) return ""
        val file = File(path)
        if (!file.isFile) return ""
        return runCatching { file.readText(Charsets.UTF_8) }.getOrDefault("")
    }

    // ---------- 书架条目 ----------

    private fun buildComic(dir: File, displayName: String): Comic? {
        if (!dir.isDirectory) return null
        val bookFile = File(dir, BOOK_JSON)
        if (!bookFile.isFile) return null
        val book = runCatching { JSONObject(bookFile.readText(Charsets.UTF_8)) }.getOrNull() ?: return null
        val array = book.optJSONArray("chapters") ?: return null
        val chapters = mutableListOf<Chapter>()
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val rel = item.optString("file")
            if (rel.isBlank()) continue
            val textFile = File(dir, rel)
            if (!textFile.isFile) continue
            val chapterTitle = item.optString("title").ifBlank { "第 ${i + 1} 章" }
            chapters.add(Chapter(chapterTitle, listOf(textFile.absolutePath)))
        }
        if (chapters.isEmpty()) return null
        val cover = book.optString("cover").takeIf { it.isNotBlank() && File(it).isFile }
        val title = book.optString("title")
            .ifBlank { displayName.substringBeforeLast('.').ifBlank { dir.name } }
        return Comic(
            id = ID_PREFIX + dir.absolutePath,
            title = title,
            author = book.optString("author").ifBlank { "电子书" },
            description = "来自导入的 epub 电子书「$title」，共 ${chapters.size} 章。",
            coverPath = cover,
            chapters = chapters,
            isText = true
        )
    }

    // ---------- 解包 ----------

    private fun extractAll(context: Context, uri: Uri, dest: File) {
        val input = context.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("无法读取所选文件")
        var count = 0
        input.use { raw ->
            ZipInputStream(BufferedInputStream(raw)).use { zip ->
                var entry = zip.nextEntry
                while (entry != null && count < MAX_ENTRIES) {
                    if (!entry.isDirectory) {
                        val rel = safeEntryPath(entry.name.orEmpty())
                        if (rel != null) {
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
        if (count == 0) throw IllegalStateException("该 epub 文件内容为空或格式不受支持")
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

    // ---------- epub 解析 ----------

    private data class ParsedChapter(val title: String, val text: String)

    private data class ParsedBook(
        val title: String,
        val author: String,
        val cover: String?,
        val chapters: List<ParsedChapter>
    )

    private fun parseBook(dest: File): ParsedBook {
        val opfRel = findOpfRel(dest)
        if (opfRel == null) {
            // 没有 OPF：退化为「把包内所有 html/xhtml 当章节」
            val docs = allFiles(dest).filter { it.extension.lowercase() in TEXT_EXTS }
                .sortedBy { it.absolutePath }
            return ParsedBook("", "", null, buildChapters(docs))
        }
        val opf = decode(File(dest, opfRel).readBytes())
        val opfDir = opfRel.substringBeforeLast('/', "")
        val title = tagText(opf, "dc:title") ?: tagText(opf, "title") ?: ""
        val author = tagText(opf, "dc:creator") ?: ""

        // manifest：id -> (href, media-type)
        val manifest = LinkedHashMap<String, Pair<String, String>>()
        Regex("(?is)<item\\b[^>]*>").findAll(opf).forEach { match ->
            val tag = match.value
            val id = attr(tag, "id") ?: return@forEach
            val href = attr(tag, "href") ?: return@forEach
            manifest[id] = href to attr(tag, "media-type").orEmpty()
        }

        // spine：阅读顺序
        val docs = mutableListOf<File>()
        Regex("(?is)<itemref\\b[^>]*>").findAll(opf).forEach { match ->
            val id = attr(match.value, "idref") ?: return@forEach
            val item = manifest[id] ?: return@forEach
            val file = resolve(dest, opfDir, item.first) ?: return@forEach
            if (file.isFile && (item.second.contains("html") || file.extension.lowercase() in TEXT_EXTS)) {
                if (file.name != BOOK_JSON) docs.add(file)
            }
        }
        if (docs.isEmpty()) {
            manifest.values.filter { it.second.contains("html") }.forEach { item ->
                resolve(dest, opfDir, item.first)?.takeIf { it.isFile }?.let { docs.add(it) }
            }
        }

        // 封面：<meta name="cover"> -> guide reference -> 第一张图片
        var coverRel: String? = null
        Regex("(?is)<meta\\b[^>]*name\\s*=\\s*[\"']cover[\"'][^>]*>").find(opf)?.value
            ?.let { attr(it, "content") }
            ?.let { id -> manifest[id]?.first?.let { coverRel = normalizeRel(opfDir, it) } }
        if (coverRel == null) {
            Regex("(?is)<reference\\b[^>]*type\\s*=\\s*[\"']cover[\"'][^>]*>").find(opf)?.value
                ?.let { attr(it, "href") }
                ?.let { coverRel = normalizeRel(opfDir, it) }
        }
        if (coverRel == null) {
            manifest.values.firstOrNull { it.second.startsWith("image/") }
                ?.let { coverRel = normalizeRel(opfDir, it.first) }
        }

        return ParsedBook(title, author, coverRel, buildChapters(docs))
    }

    private fun buildChapters(docs: List<File>): List<ParsedChapter> {
        val out = mutableListOf<ParsedChapter>()
        docs.forEach { file ->
            val html = decode(file.readBytes())
            val rawTitle = Regex("(?is)<title[^>]*>(.*?)</title>").find(html)?.groupValues?.get(1)
                ?: Regex("(?is)<h[1-6][^>]*>(.*?)</h[1-6]>").find(html)?.groupValues?.get(1)
                ?: ""
            val title = decodeEntities(rawTitle.replace(Regex("(?is)<[^>]+>"), " ")).trim()
            var text = htmlToText(html)
            if (text.isBlank()) return@forEach
            if (text.length > MAX_TEXT_CHARS) text = text.substring(0, MAX_TEXT_CHARS)
            out.add(ParsedChapter(title.ifBlank { "第 ${out.size + 1} 章" }.take(60), text))
        }
        return out
    }

    private fun findOpfRel(dest: File): String? {
        val container = File(dest, "META-INF/container.xml")
        if (container.isFile) {
            val xml = decode(container.readBytes())
            Regex("(?is)<rootfile\\b[^>]*full-path\\s*=\\s*[\"']([^\"']+)[\"']")
                .find(xml)?.groupValues?.get(1)
                ?.let { full -> normalizePath(full)?.let { rel -> if (File(dest, rel).isFile) return rel } }
        }
        return allFiles(dest).firstOrNull { it.extension.equals("opf", ignoreCase = true) }?.let { relative(dest, it) }
    }

    private fun allFiles(dest: File): List<File> = dest.walkTopDown().filter { it.isFile }.toList()

    private fun relative(dest: File, file: File): String =
        file.absolutePath.removePrefix(dest.absolutePath).trimStart('\\', '/').replace('\\', '/')

    private fun resolve(dest: File, opfDir: String, href: String): File? {
        val candidates = listOfNotNull(normalizeRel(opfDir, href), normalizeRel(opfDir, percentDecode(href)))
        candidates.forEach { rel -> File(dest, rel).takeIf { it.isFile }?.let { return it } }
        return null
    }

    /** OPF 内的相对 href -> 解包目录下的相对路径（去 fragment / 归一化 .. 与分隔符） */
    private fun normalizeRel(opfDir: String, href: String): String? {
        val clean = href.substringBefore('#').substringBefore('?')
        if (clean.isBlank()) return null
        return normalizePath(if (opfDir.isBlank()) clean else "$opfDir/$clean")
    }

    private fun normalizePath(path: String): String? {
        val stack = mutableListOf<String>()
        path.replace('\\', '/').split('/').forEach { part ->
            when {
                part.isEmpty() || part == "." -> Unit
                part == ".." -> if (stack.isEmpty()) return null else stack.removeAt(stack.size - 1)
                else -> stack.add(part)
            }
        }
        return if (stack.isEmpty()) null else stack.joinToString("/")
    }

    private fun percentDecode(text: String): String =
        Regex("%([0-9A-Fa-f]{2})").replace(text) { match ->
            match.groupValues[1].toInt(16).toChar().toString()
        }

    // ---------- 文本处理 ----------

    /** 解码字节流（按 xml/html 声明的编码，缺省 UTF-8），并去掉 BOM */
    private fun decode(bytes: ByteArray): String {
        val head = String(bytes, 0, minOf(bytes.size, 400), Charsets.ISO_8859_1)
        // html 用 charset=，xml 声明用 encoding=，两者都要认（不少中文 epub 的 opf/xhtml 是 encoding="gbk"）
        val declared = Regex("(?:charset|encoding)\\s*=\\s*[\"']?([A-Za-z0-9_\\-]+)", RegexOption.IGNORE_CASE)
            .find(head)?.groupValues?.get(1)
        val text = if (declared != null && !declared.equals("utf-8", true)) {
            runCatching { String(bytes, Charset.forName(declared)) }.getOrElse { String(bytes, Charsets.UTF_8) }
        } else {
            String(bytes, Charsets.UTF_8)
        }
        return text.removePrefix("\uFEFF")
    }

    /** XHTML -> 纯文本（保留段落换行） */
    private fun htmlToText(html: String): String {
        var text = html
        text = Regex("(?is)<!--.*?-->").replace(text, " ")
        text = Regex("(?is)<(script|style|head|svg)\\b.*?</\\1\\s*>").replace(text, " ")
        text = Regex("(?is)<\\s*br\\s*/?\\s*>").replace(text, "\n")
        text = Regex("(?is)</\\s*(p|div|h[1-6]|li|tr|section|article|blockquote|figcaption)\\s*>")
            .replace(text, "\n")
        text = Regex("(?is)<[^>]+>").replace(text, "")
        text = decodeEntities(text)
        val lines = text.split('\n').map { line ->
            line.replace(Regex("[ \\t\\u00A0\\u3000]+"), " ").trim()
        }
        val out = StringBuilder()
        var blanks = 0
        lines.forEach { line ->
            if (line.isEmpty()) {
                blanks++
                if (blanks == 1 && out.isNotEmpty()) out.append('\n')
            } else {
                blanks = 0
                out.append(line).append('\n')
            }
        }
        return out.toString().trim()
    }

    private val NAMED_ENTITIES = mapOf(
        "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ",
        "mdash" to "—", "ndash" to "–", "hellip" to "…", "ldquo" to "“", "rdquo" to "”",
        "lsquo" to "‘", "rsquo" to "’", "middot" to "·", "laquo" to "«", "raquo" to "»",
        "copy" to "©", "times" to "×", "bull" to "•", "deg" to "°", "sbquo" to "‚"
    )

    private fun decodeEntities(text: String): String {
        if (!text.contains('&')) return text
        var out = Regex("&#[xX]([0-9A-Fa-f]+);").replace(text) { match ->
            runCatching { String(Character.toChars(match.groupValues[1].toInt(16))) }.getOrDefault("")
        }
        out = Regex("&#(\\d+);").replace(out) { match ->
            runCatching { String(Character.toChars(match.groupValues[1].toInt())) }.getOrDefault("")
        }
        out = Regex("&([A-Za-z][A-Za-z0-9]*);").replace(out) { match ->
            NAMED_ENTITIES[match.groupValues[1]] ?: match.value
        }
        return out
    }

    private fun tagText(xml: String, tag: String): String? =
        Regex("(?is)<$tag\\b[^>]*>(.*?)</$tag\\s*>").find(xml)?.groupValues?.get(1)
            ?.replace(Regex("(?is)<!\\[CDATA\\[(.*?)\\]\\]>"), "$1")
            ?.replace(Regex("(?is)<[^>]+>"), " ")
            ?.let { decodeEntities(it).trim() }
            ?.takeIf { it.isNotBlank() }

    private fun attr(tag: String, name: String): String? =
        Regex("(?is)\\b$name\\s*=\\s*\"([^\"]*)\"").find(tag)?.groupValues?.get(1)
            ?: Regex("(?is)\\b$name\\s*=\\s*'([^']*)'").find(tag)?.groupValues?.get(1)
}
