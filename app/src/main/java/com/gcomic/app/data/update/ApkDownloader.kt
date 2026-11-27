package com.gcomic.app.data.update

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * APK 下载器（支持断点续传）。
 *
 * 断点续传做法：
 * - 下到一半的文件留在 `filesDir/update/<名字>.apk.part`，进程被杀/用户取消都不会丢；
 * - 续传时用 `Range: bytes=<已有长度>-` 请求，返回 206 则追加写，返回 200 说明服务端
 *   不支持断点（或文件已被替换），此时从头重下，避免半截文件拼出坏包；
 * - 下载完成后校验长度（GitHub 的 asset.size 可用时），通过才改名成正式 apk。
 */
object ApkDownloader {

    private const val BUFFER_SIZE = 64 * 1024

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)
            .build()
    }

    fun dir(context: Context): File = File(context.filesDir, "update").apply { mkdirs() }

    fun apkFile(context: Context, versionName: String): File =
        File(dir(context), "GJ comic_v$versionName.apk")

    fun partFile(context: Context, versionName: String): File =
        File(dir(context), "GJ comic_v$versionName.apk.part")

    /** 是否已经存在完整的安装包 */
    fun hasFinished(context: Context, info: UpdateInfo): Boolean {
        val file = apkFile(context, info.versionName)
        if (!file.exists() || file.length() <= 0L) return false
        val expect = info.asset?.size ?: 0L
        return expect <= 0L || file.length() == expect
    }

    /** 已下载字节数（含未完成的 .part），用于进入页面时恢复进度显示 */
    fun downloadedBytes(context: Context, info: UpdateInfo): Long {
        val done = apkFile(context, info.versionName)
        if (hasFinished(context, info)) return done.length()
        val part = partFile(context, info.versionName)
        return if (part.exists()) part.length() else 0L
    }

    /**
     * 开始/继续下载。
     * @param onProgress (已下载字节, 总字节；总字节未知时 <= 0)
     * @return 下载完成的 apk 文件
     */
    suspend fun download(
        context: Context,
        info: UpdateInfo,
        onProgress: (Long, Long) -> Unit
    ): File = withContext(Dispatchers.IO) {
        val asset = info.asset ?: throw IOException("该版本未提供 APK 下载地址")
        val target = apkFile(context, info.versionName)
        val part = partFile(context, info.versionName)

        if (hasFinished(context, info)) {
            onProgress(target.length(), target.length())
            return@withContext target
        }

        val expected = asset.size.coerceAtLeast(0L)
        var start = if (part.exists()) part.length() else 0L
        if (start > 0L && expected > 0L && start > expected) {
            part.delete()
            start = 0L
        }

        val builder = Request.Builder()
            .url(asset.url)
            .header("User-Agent", "GJ-comic-Updater")
            .header("Accept", "application/octet-stream")
        if (start > 0L) builder.header("Range", "bytes=$start-")

        val request = builder.get().build()
        var total = expected

        try {
            client.newCall(request).execute().use { response ->
                currentCoroutineContext().ensureActive()
                if (!response.isSuccessful) {
                    throw IOException("下载失败（HTTP ${response.code}）")
                }

                val body = response.body ?: throw IOException("下载失败（响应为空）")
                val append = response.code == 206
                var written = start
                if (!append) {
                    // 服务端忽略了 Range：老老实实从头写
                    part.delete()
                    written = 0L
                }
                val bodyLength = body.contentLength()
                if (total <= 0L && bodyLength > 0L) total = written + bodyLength
                onProgress(written, total)

                body.byteStream().use { input ->
                    FileOutputStream(part, append).use { output ->
                        val buffer = ByteArray(BUFFER_SIZE)
                        var lastReport = 0L
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            written += read
                            val now = System.currentTimeMillis()
                            // 进度回调按 120ms 节流，避免高频重组拖慢下载
                            if (now - lastReport > 120L) {
                                lastReport = now
                                onProgress(written, total)
                            }
                        }
                        output.flush()
                    }
                }
                onProgress(written, total)

                if (expected > 0L && part.length() != expected) {
                    throw IOException("安装包不完整（${part.length()}/$expected 字节），请重试")
                }
            }
        } catch (e: IOException) {
            throw e
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            throw IOException("下载中断：${e.message ?: "未知错误"}")
        }

        if (target.exists()) target.delete()
        if (!part.renameTo(target)) {
            // 极少数机型上 renameTo 失败，退化为复制
            part.copyTo(target, overwrite = true)
            part.delete()
        }
        target
    }

    /** 清掉某版本残留的临时文件 */
    fun clearPartial(context: Context, versionName: String) {
        runCatching { partFile(context, versionName).delete() }
    }

    /** 安装完成后清理旧安装包，避免 filesDir 里堆一串 apk */
    fun clearAll(context: Context) {
        runCatching {
            dir(context).listFiles()?.forEach { file ->
                if (file.name.endsWith(".apk", ignoreCase = true) ||
                    file.name.endsWith(".part", ignoreCase = true)
                ) {
                    file.delete()
                }
            }
        }
    }
}
