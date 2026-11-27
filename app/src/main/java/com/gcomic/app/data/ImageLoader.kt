package com.gcomic.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import com.gcomic.app.data.online.Http
import com.gcomic.app.data.online.Sources
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 图片加载：支持 asset:// 、本地绝对路径与网络地址（内存 + 磁盘两级缓存） */
object ImageLoader {

    private val memory: LruCache<String, Bitmap> by lazy {
        val maxKb = (Runtime.getRuntime().maxMemory() / 1024L / 8L).toInt().coerceAtLeast(8 * 1024)
        object : LruCache<String, Bitmap>(maxKb) {
            override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
        }
    }

    /** 同步读取已缓存图片（列表首帧直接命中，避免占位图闪烁） */
    fun peek(path: String, maxWidth: Int = 0): Bitmap? {
        if (path.isBlank()) return null
        return memory.get(cacheKey(path, maxWidth))
    }

    /**
     * 加载图片（本地资源 + 网络地址），网络与解码在 IO 线程执行。
     * 网络图片优先读取磁盘缓存，未命中才请求并落盘。
     * maxWidth > 0 时按采样解码（列表封面用，降低解码与内存开销）；阅读器传 0 保持原图。
     * [bucket] 决定网络图落盘到哪个缓存分桶（阅读内容页 / 书籍封面 / 推荐搜索封面），影响清理口径。
     */
    suspend fun loadAsync(
        context: Context,
        path: String,
        maxWidth: Int = 0,
        bucket: CacheManager.Bucket = CacheManager.Bucket.READER
    ): Bitmap? {
        if (path.isBlank()) return null
        val key = cacheKey(path, maxWidth)
        memory.get(key)?.let { return it }
        val bitmap = withContext(Dispatchers.IO) {
            runCatching {
                when {
                    path.startsWith("asset://") -> {
                        val assetPath = path.removePrefix("asset://")
                        context.assets.open(assetPath).use { decodeSampled(it.readBytes(), maxWidth) }
                    }
                    path.startsWith("http://") || path.startsWith("https://") -> {
                        val cached = CacheManager.cachedImage(context, path)
                        val bytes = cached ?: Http.getBytes(path, headersFor(path)).also {
                            CacheManager.putImage(context, path, it, bucket)
                        }
                        decodeSampled(bytes, maxWidth)
                    }
                    // 通过系统文件选择器导入的目录：content:// 文档 URI
                    path.startsWith("content://") -> {
                        val bytes = context.contentResolver
                            .openInputStream(android.net.Uri.parse(path))
                            ?.use { it.readBytes() }
                        if (bytes == null) null else decodeSampled(bytes, maxWidth)
                    }
                    else -> decodeFileSampled(path, maxWidth)
                }
            }.onFailure { android.util.Log.w("GComicImg", "load fail url=$path err=$it") }.getOrNull()
        }
        if (bitmap != null) memory.put(key, bitmap)
        return bitmap
    }

    /**
     * 预取网络图片到磁盘缓存（内存已有或磁盘已缓存时直接跳过）。
     * 供阅读器「当前章 → 下一章 → 上一章」的缓存策略调用，返回本次是否真正下载了图片。
     */
    suspend fun prefetch(context: Context, path: String): Boolean {
        if (path.isBlank()) return false
        if (!path.startsWith("http://") && !path.startsWith("https://")) return false
        if (memory.get(cacheKey(path, 0)) != null) return false
        return withContext(Dispatchers.IO) {
            if (CacheManager.cachedImage(context, path) != null) return@withContext false
            runCatching {
                val bytes = Http.getBytes(path, headersFor(path))
                CacheManager.putImage(context, path, bytes)
                true
            }.getOrDefault(false)
        }
    }

    private fun cacheKey(path: String, maxWidth: Int): String =
        if (maxWidth > 0) "$path@$maxWidth" else path

    private fun decodeSampled(bytes: ByteArray, maxWidth: Int): Bitmap? {
        if (maxWidth <= 0) return BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize(bounds.outWidth, maxWidth)
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    }

    private fun decodeFileSampled(path: String, maxWidth: Int): Bitmap? {
        if (maxWidth <= 0) return BitmapFactory.decodeFile(path)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize(bounds.outWidth, maxWidth)
        }
        return BitmapFactory.decodeFile(path, options)
    }

    /** 采样系数取 2 的幂：解码后宽度不小于 maxWidth 且尽量接近 */
    private fun sampleSize(width: Int, maxWidth: Int): Int {
        if (width <= 0 || maxWidth <= 0) return 1
        var sample = 1
        while (width / (sample * 2) >= maxWidth) sample *= 2
        return sample
    }

    /** 图源图片需要携带站点要求的请求头（按域名匹配各图源） */
    private fun headersFor(url: String): Map<String, String> = Sources.imageHeadersFor(url)

    /** 仅清空内存缓存 */
    fun clearMemoryCache() {
        memory.evictAll()
    }

    fun clearCache() {
        memory.evictAll()
    }
}
