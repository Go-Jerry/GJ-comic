package com.gcomic.app.data

import android.content.Context
import androidx.compose.runtime.mutableStateListOf
import com.gcomic.app.data.online.Http
import com.gcomic.app.data.online.OnlineChapter
import com.gcomic.app.data.online.OnlineComic
import com.gcomic.app.data.online.Sources
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/** 单章下载状态 */
// v2.4.2：新增 PAUSED（用户手动暂停），与 FAILED 区分——暂停项不自动重排，只有用户点开始才继续
enum class DownloadState { QUEUED, RUNNING, DONE, FAILED, PAUSED }

/**
 * 一条章节下载记录（同时是「下载管理」页的展示数据）。
 * [comicTitle] / [comicCover] 落库保存，离线时也能在下载管理页正常显示。
 */
data class DownloadChapter(
    val sourceId: String,
    val comicPathWord: String,
    val comicTitle: String,
    val comicCover: String,
    val chapterUuid: String,
    val chapterName: String,
    /** 章节所属分组名（部分图源有「连载 / 汉化版」等多组章节），离线阅读时用于还原 */
    val groupName: String = "",
    val total: Int = 0,
    val done: Int = 0,
    val bytes: Long = 0L,
    val state: DownloadState = DownloadState.QUEUED,
    val error: String = ""
) {
    val key: String get() = "$sourceId:$comicPathWord:$chapterUuid"
    val comicKey: String get() = "$sourceId:$comicPathWord"

    /** 下载进度百分比（0~100） */
    val percent: Int get() = if (total <= 0) 0 else (done * 100 / total).coerceIn(0, 100)
}

/** 离线阅读包：由已下载章节还原出的漫画信息、章节列表与分组名 */
data class OfflinePack(
    val comic: OnlineComic,
    val chapters: List<OnlineChapter>,
    val groupName: String
)

/** 下载管理页按漫画聚合后的分组 */
data class DownloadGroup(
    val sourceId: String,
    val pathWord: String,
    val title: String,
    val cover: String,
    val chapters: List<DownloadChapter>,
    val bytes: Long,
    val doneCount: Int,
    val activeCount: Int,
    val failedCount: Int,
    val pausedCount: Int = 0
)

/**
 * 离线下载管理。
 *
 * 设计要点：
 * - 下载的图片落在应用私有**文件目录** filesDir/downloads（不是 cacheDir），
 *   因此不进入 [CacheManager] 的占用统计，也就不会触发「缓存空间不足」警告；
 * - 每个章节一个目录，页面按序号命名，重复执行时已存在的文件直接复用（断点续传）；
 * - 章节下载完成后，阅读器优先读取本地文件，实现离线阅读；
 * - 队列在应用启动时自动恢复（上次未完成的章节重新排队）。
 */
object DownloadManager {

    private const val PREF = "download_store"
    private const val KEY_RECORDS = "records"

    /** 下载根目录名（位于 filesDir 下） */
    private const val DIR_DOWNLOADS = "downloads"

    /** 单页失败后的重试次数 */
    private const val PAGE_RETRY = 1

    /** 同时下载的章节数：一次最多 5 话并发下载（单话内部仍逐页串行取图） */
    private const val MAX_CONCURRENT_TASKS = 5

    /** 全部下载记录（排队 / 下载中 / 已完成 / 失败），Compose 可观察，界面实时刷新 */
    val chapters = mutableStateListOf<DownloadChapter>()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val pumpLock = Mutex()
    private val cancelled = mutableSetOf<String>()

    /** 用户手动暂停的章节 key：调度会跳过，下载循环检测到后停下但保留已下图片（可续传） */
    private val pausedKeys = mutableSetOf<String>()

    /** 保护 [chapters] / [cancelled] 的并发读写：5 话同时下载时会多线程修改状态列表 */
    private val stateLock = Any()
    private var loaded = false

    @Volatile
    private var pumping = false

    @Volatile
    private var appContext: Context? = null

    // ------------------------------------------------------------------ 读取与持久化

    /** 应用启动时调用：读取历史下载记录，并把未完成的章节重新排队 */
    fun ensureLoaded(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        if (loaded) return
        loaded = true

        val raw = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY_RECORDS, null)
        if (!raw.isNullOrBlank()) {
            val array = runCatching { JSONArray(raw) }.getOrNull()
            if (array != null) {
                for (i in 0 until array.length()) {
                    val o = array.optJSONObject(i) ?: continue
                    val record = DownloadChapter(
                        sourceId = o.optString("sourceId"),
                        comicPathWord = o.optString("pathWord"),
                        comicTitle = o.optString("title"),
                        comicCover = o.optString("cover"),
                        chapterUuid = o.optString("uuid"),
                        chapterName = o.optString("name"),
                        groupName = o.optString("group"),
                        total = o.optInt("total"),
                        done = o.optInt("done"),
                        bytes = o.optLong("bytes"),
                        state = runCatching { DownloadState.valueOf(o.optString("state")) }
                            .getOrDefault(DownloadState.QUEUED),
                        error = o.optString("error")
                    )
                    if (record.sourceId.isBlank() || record.chapterUuid.isBlank()) continue
                    // 上次退出时正在下载的章节：重新排队，启动后自动继续
                    chapters.add(
                        if (record.state == DownloadState.RUNNING) {
                            record.copy(state = DownloadState.QUEUED)
                        } else {
                            record
                        }
                    )
                }
            }
        }
        if (chapters.any { it.state == DownloadState.QUEUED }) startPump()
    }

    private fun persist(context: Context) {
        val array = JSONArray()
        // 并发下载时多线程会同时改状态列表，先取一份快照再序列化
        val snapshot = synchronized(stateLock) { chapters.toList() }
        snapshot.forEach { record ->
            array.put(JSONObject().apply {
                put("sourceId", record.sourceId)
                put("pathWord", record.comicPathWord)
                put("title", record.comicTitle)
                put("cover", record.comicCover)
                put("uuid", record.chapterUuid)
                put("name", record.chapterName)
                put("group", record.groupName)
                put("total", record.total)
                put("done", record.done)
                put("bytes", record.bytes)
                put("state", record.state.name)
                put("error", record.error)
            })
        }
        context.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_RECORDS, array.toString())
            .apply()
    }

    // ------------------------------------------------------------------ 查询

    /** 章节是否已完整下载到本地 */
    fun isDownloaded(context: Context, sourceId: String, pathWord: String, uuid: String): Boolean =
        find(context, sourceId, pathWord, uuid)?.state == DownloadState.DONE

    /** 章节下载状态；没有记录时返回 null */
    fun stateOf(context: Context, sourceId: String, pathWord: String, uuid: String): DownloadState? =
        find(context, sourceId, pathWord, uuid)?.state

    private fun find(context: Context, sourceId: String, pathWord: String, uuid: String): DownloadChapter? {
        ensureLoaded(context)
        return chapters.firstOrNull {
            it.sourceId == sourceId && it.comicPathWord == pathWord && it.chapterUuid == uuid
        }
    }

    /**
     * 已下载完成的章节图片本地地址（按页码升序）。
     * 未下载或文件缺失时返回 null，调用方回退到在线加载。
     */
    fun localPages(context: Context, sourceId: String, pathWord: String, uuid: String): List<String>? {
        val record = find(context, sourceId, pathWord, uuid) ?: return null
        if (record.state != DownloadState.DONE) return null
        val files = dirFor(context, sourceId, pathWord, uuid).listFiles() ?: return null
        val pages = files.filter { it.isFile && it.length() > 0L }
            .sortedBy { it.name }
            .map { it.absolutePath }
        return pages.takeIf { it.isNotEmpty() }
    }

    /** 下载管理页的聚合数据：按漫画分组，每部漫画内按加入顺序排列章节 */
    fun groups(): List<DownloadGroup> =
        chapters.groupBy { it.comicKey }.values.map { list ->
            DownloadGroup(
                sourceId = list.first().sourceId,
                pathWord = list.first().comicPathWord,
                title = list.first().comicTitle,
                cover = list.first().comicCover,
                chapters = list,
                bytes = list.sumOf { it.bytes },
                doneCount = list.count { it.state == DownloadState.DONE },
                activeCount = list.count { it.state == DownloadState.QUEUED || it.state == DownloadState.RUNNING },
                failedCount = list.count { it.state == DownloadState.FAILED },
                pausedCount = list.count { it.state == DownloadState.PAUSED }
            )
        }

    /** 下载文件总占用（用于下载管理页展示，不计入缓存统计） */
    fun totalBytes(context: Context): Long {
        val root = rootDir(context)
        return root.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    // ------------------------------------------------------------------ 队列

    /** 加入下载队列；已下载或已在队列中的章节会被忽略，失败项可重新下载 */
    fun enqueue(context: Context, comic: OnlineComic, chapter: OnlineChapter, groupName: String = "") {
        ensureLoaded(context)
        val keyOfChapter = "${comic.sourceId}:${comic.pathWord}:${chapter.uuid}"
        val added = synchronized(stateLock) {
            val existing = chapters.firstOrNull { it.key == keyOfChapter }
            if (existing != null && existing.state != DownloadState.FAILED && existing.state != DownloadState.PAUSED) {
                false
            } else {
                if (existing != null) chapters.remove(existing)
                cancelled.remove(keyOfChapter)
                chapters.add(
                    DownloadChapter(
                        sourceId = comic.sourceId,
                        comicPathWord = comic.pathWord,
                        comicTitle = comic.title,
                        comicCover = comic.cover,
                        chapterUuid = chapter.uuid,
                        chapterName = chapter.name,
                        groupName = groupName
                    )
                )
                true
            }
        }
        if (!added) return
        persist(context)
        startPump()
    }

    /**
     * 已下载完成的章节记录（按加入顺序）。
     * 供下载管理页展示「离线阅读」入口，以及阅读器在无网络时兜底构造章节列表。
     */
    fun downloadedChapters(context: Context, sourceId: String, pathWord: String): List<DownloadChapter> {
        ensureLoaded(context)
        return chapters.filter {
            it.sourceId == sourceId && it.comicPathWord == pathWord && it.state == DownloadState.DONE
        }
    }

    /**
     * 离线阅读包：用已下载章节还原出「漫画 + 章节列表」，供断网时直接打开阅读器。
     * 没有任何已下载章节时返回 null。
     */
    fun offlinePack(context: Context, sourceId: String, pathWord: String): OfflinePack? {
        val records = downloadedChapters(context, sourceId, pathWord)
        if (records.isEmpty()) return null
        val first = records.first()
        return OfflinePack(
            comic = OnlineComic(
                sourceId = first.sourceId,
                pathWord = first.comicPathWord,
                title = first.comicTitle,
                cover = first.comicCover
            ),
            chapters = records.map { OnlineChapter(it.chapterUuid, it.chapterName, it.comicPathWord) },
            groupName = first.groupName
        )
    }

    /** 删除单个章节的下载记录与文件 */
    fun deleteChapter(context: Context, key: String) {
        ensureLoaded(context)
        val record = synchronized(stateLock) {
            val found = chapters.firstOrNull { it.key == key }
            cancelled.add(key)
            pausedKeys.remove(key)
            chapters.removeAll { it.key == key }
            found
        }
        if (record != null) {
            val dir = dirFor(context, record.sourceId, record.comicPathWord, record.chapterUuid)
            dir.deleteRecursively()
            dir.parentFile?.takeIf { it.listFiles()?.isEmpty() == true }?.delete()
        }
        persist(context)
    }

    /** 删除某部漫画的全部下载（含队列中的章节） */
    fun deleteComic(context: Context, sourceId: String, pathWord: String) {
        ensureLoaded(context)
        val comicKey = "$sourceId:$pathWord"
        synchronized(stateLock) {
            chapters.filter { it.comicKey == comicKey }.forEach {
                cancelled.add(it.key)
                pausedKeys.remove(it.key)
            }
            chapters.removeAll { it.comicKey == comicKey }
        }
        dirForComic(context, sourceId, pathWord).deleteRecursively()
        persist(context)
    }

    /** 清空全部下载 */
    fun clearAll(context: Context) {
        ensureLoaded(context)
        synchronized(stateLock) {
            cancelled.addAll(chapters.map { it.key })
            pausedKeys.clear()
            chapters.clear()
        }
        rootDir(context).deleteRecursively()
        persist(context)
    }

    // ------------------------------------------------------- 开始 / 暂停（三级：全局、整部、单话）

    /** 暂停指定章节：排队中/下载中的转为 PAUSED，下载循环检测到后停下并保留已下图片（可续传） */
    private fun pauseKeys(keys: Collection<String>) {
        if (keys.isEmpty()) return
        synchronized(stateLock) {
            keys.forEach { key ->
                val index = chapters.indexOfFirst { it.key == key }
                if (index < 0) return@forEach
                val record = chapters[index]
                if (record.state == DownloadState.QUEUED || record.state == DownloadState.RUNNING) {
                    pausedKeys.add(key)
                    chapters[index] = record.copy(state = DownloadState.PAUSED)
                }
            }
        }
        appContext?.let { persist(it) }
    }

    /** 恢复指定章节：PAUSED / FAILED 重新排队并启动调度 */
    private fun resumeKeys(context: Context, keys: Collection<String>) {
        if (keys.isEmpty()) return
        val changed = synchronized(stateLock) {
            var any = false
            keys.forEach { key ->
                pausedKeys.remove(key)
                cancelled.remove(key)
                val index = chapters.indexOfFirst { it.key == key }
                if (index < 0) return@forEach
                val record = chapters[index]
                if (record.state == DownloadState.PAUSED || record.state == DownloadState.FAILED) {
                    chapters[index] = record.copy(state = DownloadState.QUEUED, error = "")
                    any = true
                }
            }
            any
        }
        if (!changed) return
        persist(context)
        startPump()
    }

    /** 全局「全部开始」 */
    fun resumeAll(context: Context) {
        ensureLoaded(context)
        resumeKeys(context, synchronized(stateLock) { chapters.map { it.key } })
    }

    /** 全局「全部暂停」 */
    fun pauseAll(context: Context) {
        ensureLoaded(context)
        pauseKeys(synchronized(stateLock) { chapters.map { it.key } })
    }

    /** 单部漫画「全部开始」 */
    fun resumeComic(context: Context, comicKey: String) {
        ensureLoaded(context)
        resumeKeys(context, synchronized(stateLock) {
            chapters.filter { it.comicKey == comicKey }.map { it.key }
        })
    }

    /** 单部漫画「全部暂停」 */
    fun pauseComic(context: Context, comicKey: String) {
        ensureLoaded(context)
        pauseKeys(synchronized(stateLock) {
            chapters.filter { it.comicKey == comicKey }.map { it.key }
        })
    }

    /** 单话「开始」 */
    fun resumeChapter(context: Context, key: String) {
        ensureLoaded(context)
        resumeKeys(context, listOf(key))
    }

    /** 单话「暂停」 */
    fun pauseChapter(context: Context, key: String) {
        ensureLoaded(context)
        pauseKeys(listOf(key))
    }

    /**
     * 下载调度：每次取最多 [MAX_CONCURRENT_TASKS] 个排队章节同时下载，一批下完再取下一批，
     * 直到队列清空（单话内部仍是逐页串行，避免同一话的图片并发抢占带宽）。
     */
    private fun startPump() {
        if (pumping) return
        pumping = true
        scope.launch {
            try {
                pumpLock.withLock {
                    while (true) {
                        val batch = synchronized(stateLock) {
                            val waiting = chapters
                                .filter { it.state == DownloadState.QUEUED }
                                .take(MAX_CONCURRENT_TASKS)
                            // 先落 RUNNING，避免下一轮把同一章节重复取出来
                            waiting.forEach { task ->
                                val index = chapters.indexOfFirst { it.key == task.key }
                                if (index >= 0) {
                                    chapters[index] = chapters[index].copy(state = DownloadState.RUNNING)
                                }
                            }
                            waiting
                        }
                        if (batch.isEmpty()) break
                        coroutineScope {
                            batch.forEach { task ->
                                launch {
                                    try {
                                        runTask(task)
                                    } catch (e: Exception) {
                                        update(task.key) {
                                            it.copy(
                                                state = DownloadState.FAILED,
                                                error = e.message.orEmpty().ifBlank { "下载失败" }
                                            )
                                        }
                                        appContext?.let { ctx -> persist(ctx) }
                                    }
                                }
                            }
                        }
                    }
                }
            } finally {
                pumping = false
                // 循环退出与新增任务之间存在竞态时补一次调度
                if (synchronized(stateLock) { chapters.any { it.state == DownloadState.QUEUED } }) {
                    startPump()
                }
            }
        }
    }

    private suspend fun runTask(task: DownloadChapter) {
        val context = appContext ?: return
        val dropped = synchronized(stateLock) {
            cancelled.remove(task.key) || chapters.none { it.key == task.key }
        }
        if (dropped) return
        // 取出后立刻被用户暂停：不再发起请求，直接落 PAUSED
        if (synchronized(stateLock) { pausedKeys.contains(task.key) }) {
            update(task.key) { it.copy(state = DownloadState.PAUSED) }
            persist(context)
            return
        }
        update(task.key) { it.copy(state = DownloadState.RUNNING, error = "") }

        val source = Sources.byId(task.sourceId)
        if (source == null) {
            update(task.key) { it.copy(state = DownloadState.FAILED, error = "图源不存在或已被移除") }
            persist(context)
            return
        }

        val result = runCatching {
            source.pages(OnlineChapter(task.chapterUuid, task.chapterName, task.comicPathWord))
        }
        val pages = result.getOrNull()
        if (pages == null || pages.urls.isEmpty()) {
            val message = result.exceptionOrNull()?.let { it.message.orEmpty().ifBlank { "章节获取失败" } }
                ?.takeIf { it.isNotBlank() }
                ?: pages?.message?.takeIf { it.isNotBlank() }
                ?: "没有获取到章节图片"
            update(task.key) { it.copy(state = DownloadState.FAILED, error = message) }
            persist(context)
            return
        }
        if (pages.locked) {
            update(task.key) { it.copy(state = DownloadState.FAILED, error = pages.message.ifBlank { "该章节需要付费或登录后阅读" }) }
            persist(context)
            return
        }

        val dir = dirFor(context, task.sourceId, task.comicPathWord, task.chapterUuid)
        if (!dir.exists() && !dir.mkdirs()) {
            update(task.key) { it.copy(state = DownloadState.FAILED, error = "无法创建下载目录") }
            persist(context)
            return
        }
        val headers = source.imageHeaders
        var done = 0
        var bytes = 0L
        var failure: String? = null

        pages.urls.forEachIndexed { index, url ->
            val stopped = synchronized(stateLock) {
                cancelled.remove(task.key) || chapters.none { it.key == task.key }
            }
            if (stopped) {
                dir.deleteRecursively()
                return
            }
            // 用户暂停：保留已下好的图片与进度，可随时继续
            val pausedNow = synchronized(stateLock) { pausedKeys.contains(task.key) }
            if (pausedNow) {
                update(task.key) { it.copy(state = DownloadState.PAUSED, done = done, bytes = bytes) }
                appContext?.let { ctx -> persist(ctx) }
                return
            }
            val file = File(dir, pageFileName(index, url))
            val existing = file.takeIf { it.isFile && it.length() > 0L }
            if (existing != null) {
                done++
                bytes += existing.length()
            } else {
                val data = fetchPage(url, headers)
                if (data == null) {
                    if (failure == null) failure = "第 ${index + 1} 张图片下载失败"
                } else if (runCatching { file.writeBytes(data) }.isSuccess) {
                    done++
                    bytes += data.size.toLong()
                } else if (failure == null) {
                    failure = "第 ${index + 1} 张图片写入失败"
                }
            }
            update(task.key) { it.copy(total = pages.urls.size, done = done, bytes = bytes) }
        }

        update(task.key) {
            it.copy(
                total = pages.urls.size,
                done = done,
                bytes = bytes,
                state = if (failure == null && done == pages.urls.size) DownloadState.DONE else DownloadState.FAILED,
                error = failure.orEmpty()
            )
        }
        persist(context)
    }

    private suspend fun fetchPage(url: String, headers: Map<String, String>): ByteArray? {
        repeat(PAGE_RETRY + 1) {
            val data = runCatching { Http.getBytes(url, headers) }.getOrNull()
            if (data != null && data.isNotEmpty()) return data
        }
        return null
    }

    private fun update(key: String, transform: (DownloadChapter) -> DownloadChapter) {
        synchronized(stateLock) {
            val index = chapters.indexOfFirst { it.key == key }
            if (index >= 0) chapters[index] = transform(chapters[index])
        }
    }

    // ------------------------------------------------------------------ 文件路径

    private fun rootDir(context: Context): File =
        File(context.applicationContext.filesDir, DIR_DOWNLOADS)

    private fun dirForComic(context: Context, sourceId: String, pathWord: String): File =
        File(rootDir(context), safeName("$sourceId:$pathWord"))

    private fun dirFor(context: Context, sourceId: String, pathWord: String, uuid: String): File =
        File(dirForComic(context, sourceId, pathWord), safeName(uuid))

    /** 目录名只保留安全字符并附加短哈希，避免非法字符与归一化后的重名 */
    private fun safeName(raw: String): String {
        val cleaned = raw.map { if (it.isLetterOrDigit() || it == '-' || it == '_') it else '_' }
            .joinToString("")
            .take(40)
        val hash = MessageDigest.getInstance("SHA-1")
            .digest(raw.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
            .take(8)
        return "${cleaned}_$hash"
    }

    private fun pageFileName(index: Int, url: String): String =
        "%04d.%s".format(index, extensionOf(url))

    private fun extensionOf(url: String): String {
        val name = url.substringBefore('?').substringBefore('#').substringAfterLast('/')
        val ext = name.substringAfterLast('.', "").lowercase()
        return if (ext in setOf("jpg", "jpeg", "png", "webp", "gif", "bmp")) ext else "jpg"
    }
}
