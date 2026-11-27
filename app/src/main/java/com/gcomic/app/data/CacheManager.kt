package com.gcomic.app.data

import android.content.Context
import com.gcomic.app.data.online.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

/**
 * 缓存管理：磁盘缓存按用途分桶统计与清理，供「我的 → 缓存管理」使用。
 *
 * 缓存位置为应用私有缓存目录（随应用卸载自动清除）：
 * - image_cache：书籍内容页（阅读图片），沿用旧目录，历史阅读缓存继续有效
 * - cover_cache：书籍封面（书架 / 历史 / 详情 / 下载页）
 * - browse_cache：推荐 / 分类 / 搜索页面的封面
 * - http_cache：网页响应缓存（见 [Http]）
 *
 * 只有「书籍内容页」参与缓存空间警告容量；封面与网页缓存只做占用提示。
 */
object CacheManager {

    /** 缓存分类：写入目录、统计口径与清理范围都按此分桶 */
    enum class Bucket { READER, COVER, BROWSE }

    /** 四类磁盘缓存占用（字节） */
    data class Usage(val reader: Long, val cover: Long, val browse: Long, val web: Long) {
        val all: Long get() = reader + cover + browse + web
    }

    private const val DIR_READER = "image_cache"
    private const val DIR_COVER = "cover_cache"
    private const val DIR_BROWSE = "browse_cache"

    /** 阅读缓存硬上限相对「警告容量」的冗余：警告容量先触发，超出冗余后才强制淘汰最旧文件 */
    private const val TRIM_SLACK_BYTES = 512L * 1024 * 1024

    /** 读不到设置时的兜底硬上限 */
    private const val FALLBACK_BUDGET_BYTES = 2L * 1024 * 1024 * 1024

    /** 封面与推荐搜索封面不设警告容量，仅做静默容量保护，避免无限增长 */
    private const val COVER_BUDGET_BYTES = 256L * 1024 * 1024
    private const val BROWSE_BUDGET_BYTES = 128L * 1024 * 1024

    @Volatile
    private var dirs: Map<Bucket, File> = emptyMap()

    /** 由应用启动时调用，准备各类缓存目录 */
    fun init(context: Context) {
        if (dirs.isNotEmpty()) return
        val root = context.applicationContext.cacheDir
        dirs = Bucket.values().associateWith { bucket ->
            val dir = File(root, dirName(bucket))
            if (!dir.exists()) dir.mkdirs()
            dir
        }
    }

    private fun dirName(bucket: Bucket): String = when (bucket) {
        Bucket.READER -> DIR_READER
        Bucket.COVER -> DIR_COVER
        Bucket.BROWSE -> DIR_BROWSE
    }

    private fun dir(context: Context, bucket: Bucket): File {
        init(context)
        return dirs[bucket] ?: File(context.applicationContext.cacheDir, dirName(bucket))
    }

    private fun keyOf(url: String): String =
        MessageDigest.getInstance("SHA-1")
            .digest(url.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    /** 读取已缓存的图片字节（三个图片桶任意命中即可）；命中时刷新访问时间供淘汰使用 */
    fun cachedImage(context: Context, url: String): ByteArray? = runCatching {
        val key = keyOf(url)
        Bucket.values().forEach { bucket ->
            val file = File(dir(context, bucket), key)
            if (file.isFile && file.length() > 0L) {
                file.setLastModified(System.currentTimeMillis())
                return@runCatching file.readBytes()
            }
        }
        null
    }.getOrNull()

    /** 写入图片字节到指定分桶并触发该分桶的容量裁剪 */
    fun putImage(
        context: Context,
        url: String,
        bytes: ByteArray,
        bucket: Bucket = Bucket.READER
    ) {
        if (bytes.isEmpty()) return
        runCatching {
            File(dir(context, bucket), keyOf(url)).writeBytes(bytes)
            trim(context, bucket)
        }
    }

    /** 某一分桶超过其上限时，按最后访问时间由旧到新淘汰 */
    private fun trim(context: Context, bucket: Bucket) {
        val budget = when (bucket) {
            Bucket.READER -> readerBudgetBytes(context)
            Bucket.COVER -> COVER_BUDGET_BYTES
            Bucket.BROWSE -> BROWSE_BUDGET_BYTES
        }
        val files = dir(context, bucket).listFiles()?.filter { it.isFile } ?: return
        var total = files.sumOf { it.length() }
        if (total <= budget) return
        files.sortedBy { it.lastModified() }.forEach { file ->
            if (total <= budget) return@forEach
            val length = file.length()
            if (file.delete()) total -= length
        }
    }

    /** 阅读缓存的硬上限：跟随「警告容量」设置加一段冗余 */
    private fun readerBudgetBytes(context: Context): Long {
        val warnMb = runCatching {
            ReaderSettingsStore.ensureLoaded(context)
            ReaderSettingsStore.cacheWarnMb
        }.getOrDefault(0)
        return if (warnMb > 0) {
            warnMb.toLong() * 1024L * 1024L + TRIM_SLACK_BYTES
        } else {
            FALLBACK_BUDGET_BYTES
        }
    }

    private fun bytesOf(context: Context, bucket: Bucket): Long =
        dir(context, bucket).listFiles()?.filter { it.isFile }?.sumOf { it.length() } ?: 0L

    /** 四类缓存占用：阅读缓存 / 书籍封面 / 推荐搜索封面 / 网页缓存 */
    suspend fun usage(context: Context): Usage = withContext(Dispatchers.IO) {
        Usage(
            reader = bytesOf(context, Bucket.READER),
            cover = bytesOf(context, Bucket.COVER),
            browse = bytesOf(context, Bucket.BROWSE),
            web = Http.diskCacheBytes(context)
        )
    }

    /** 书籍内容页缓存占用（缓存空间警告容量只按这一项计算） */
    suspend fun readerBytes(context: Context): Long = withContext(Dispatchers.IO) {
        bytesOf(context, Bucket.READER)
    }

    /** 全部缓存合计（含封面与网页缓存） */
    suspend fun totalBytes(context: Context): Long = usage(context).all

    suspend fun clearReader(context: Context): Long = clearBuckets(context, Bucket.READER)

    suspend fun clearCover(context: Context): Long = clearBuckets(context, Bucket.COVER)

    suspend fun clearBrowse(context: Context): Long = clearBuckets(context, Bucket.BROWSE)

    /** 清空网页响应缓存 */
    suspend fun clearWeb(context: Context): Long = withContext(Dispatchers.IO) {
        Http.clearDiskCache(context)
    }

    /** 清空全部缓存（阅读 + 封面 + 推荐搜索 + 网页） */
    suspend fun clearAll(context: Context): Long = withContext(Dispatchers.IO) {
        var freed = 0L
        Bucket.values().forEach { bucket ->
            dir(context, bucket).listFiles()?.filter { it.isFile }?.forEach { file ->
                val length = file.length()
                if (file.delete()) freed += length
            }
        }
        freed += Http.clearDiskCache(context)
        ImageLoader.clearMemoryCache()
        freed.coerceAtLeast(0L)
    }

    private suspend fun clearBuckets(context: Context, vararg buckets: Bucket): Long =
        withContext(Dispatchers.IO) {
            var freed = 0L
            buckets.forEach { bucket ->
                dir(context, bucket).listFiles()?.filter { it.isFile }?.forEach { file ->
                    val length = file.length()
                    if (file.delete()) freed += length
                }
            }
            if (freed > 0L) ImageLoader.clearMemoryCache()
            freed.coerceAtLeast(0L)
        }

    // ---- 封面保护：历史版本把封面也写在阅读缓存目录里，自动清理时仍要跳过这些文件 ----

    private const val PREF_GUARD = "cache_guard"
    private const val KEY_COVERS = "cover_keys"

    /** 封面 key 最多保留的条数，超出后丢弃最早登记的 */
    private const val MAX_GUARDED_COVERS = 800

    /** 登记一张封面缓存文件名，自动清理旧阅读缓存时跳过 */
    fun markCover(context: Context, url: String?) {
        val cover = url?.trim().orEmpty()
        if (cover.isEmpty()) return
        runCatching {
            val prefs = context.applicationContext
                .getSharedPreferences(PREF_GUARD, Context.MODE_PRIVATE)
            val key = keyOf(cover)
            val current = prefs.getStringSet(KEY_COVERS, emptySet()).orEmpty()
            if (key in current) return
            val ordered = LinkedHashSet(current)
            ordered.add(key)
            while (ordered.size > MAX_GUARDED_COVERS) {
                val first = ordered.firstOrNull() ?: break
                ordered.remove(first)
            }
            prefs.edit().putStringSet(KEY_COVERS, ordered).apply()
        }
    }

    /** 已登记的封面缓存文件名 */
    private fun coverKeys(context: Context): Set<String> = runCatching {
        context.applicationContext.getSharedPreferences(PREF_GUARD, Context.MODE_PRIVATE)
            .getStringSet(KEY_COVERS, emptySet())
            .orEmpty()
            .toSet()
    }.getOrDefault(emptySet())

    /** 某张图片是否已登记为封面缓存 */
    fun isCover(context: Context, url: String): Boolean = keyOf(url) in coverKeys(context)

    /**
     * 自动清理旧阅读缓存：按最后访问时间由旧到新，删除超过 [keepDays] 天未访问的书籍内容页缓存。
     *
     * - 只处理阅读缓存（image_cache），不触碰封面缓存、推荐搜索缓存与网页缓存
     * - 阅读时命中缓存会刷新访问时间，因此「按时间」实际是「按最后阅读时间」
     *
     * @return 释放的字节数
     */
    suspend fun clearOldPageImages(context: Context, keepDays: Int): Long =
        withContext(Dispatchers.IO) {
            var freed = 0L
            oldPageImageFiles(context, keepDays).forEach { file ->
                val length = file.length()
                if (file.delete()) freed += length
            }
            if (freed > 0L) ImageLoader.clearMemoryCache()
            freed
        }

    /** 统计超过 [keepDays] 天未访问的阅读缓存文件（不含历史封面），供自动清理与预览共用 */
    private fun oldPageImageFiles(context: Context, keepDays: Int): List<File> {
        val days = keepDays.coerceAtLeast(1)
        val cutoff = System.currentTimeMillis() - days * 24L * 60L * 60L * 1000L
        val covers = coverKeys(context)
        return dir(context, Bucket.READER).listFiles()
            ?.filter { it.isFile && it.lastModified() < cutoff && it.name !in covers }
            ?.sortedBy { it.lastModified() }
            .orEmpty()
    }

    /** 统计超过 [keepDays] 天未访问的阅读缓存占用（不含历史封面），供缓存管理页预览 */
    suspend fun oldPageImagesBytes(context: Context, keepDays: Int): Long =
        withContext(Dispatchers.IO) {
            oldPageImageFiles(context, keepDays).sumOf { it.length() }
        }

    /** 统计超过 [keepDays] 天未访问的阅读缓存文件个数，供缓存管理页核对自动清理范围 */
    suspend fun oldPageImagesCount(context: Context, keepDays: Int): Int =
        withContext(Dispatchers.IO) {
            oldPageImageFiles(context, keepDays).size
        }
}
