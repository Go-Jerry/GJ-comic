package com.gcomic.app.data.update

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/** 更新检查失败的可读异常（网络、限流、无 release 等） */
class UpdateException(message: String) : IOException(message)

/**
 * GitHub Releases 访问。
 *
 * 只取 latest 一个接口：
 * - 版本号：release.tag_name
 * - 更新日志：release.body
 * - 下载地址：assets 里 apk 的 browser_download_url
 *
 * 独立 OkHttpClient：图源那套网络层带限速 + Cookie，更新请求不该排队等图源配额，
 * 也不该带任何站点 Cookie 出去。
 */
object GithubReleases {

    const val OWNER = "Go-Jerry"
    const val REPO = "GJ-comic"

    /** 仓库主页，供「关于」页展示/兜底跳转 */
    const val REPO_URL = "https://github.com/$OWNER/$REPO"

    private const val API_LATEST = "https://api.github.com/repos/$OWNER/$REPO/releases/latest"

    private const val TAG = "GithubReleases"

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .callTimeout(45, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)
            .build()
    }

    internal fun httpClient(): OkHttpClient = client

    private fun requestBuilder(url: String): Request.Builder =
        Request.Builder()
            .url(url)
            .header("User-Agent", "GJ-comic-Updater")
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            // 有 token 才带 Authorization，没有就按未认证请求走（限额较低但功能不受影响）
            .also { GithubAuth.attach(it) }

    /**
     * 拉取最新 release；失败抛 [UpdateException]。
     *
     * @param forceRefresh true 表示手动检查：跳过本地缓存，一定真的请求一次 GitHub。
     */
    suspend fun fetchLatest(context: Context, forceRefresh: Boolean = false): UpdateInfo =
        withContext(Dispatchers.IO) {
            val app = context.applicationContext

            // 30 分钟内的成功结果直接复用，避免反复进「关于」页把未认证限额（60 次/小时）耗光
            if (!forceRefresh) {
                LatestCache.freshBody(app)?.let { cached ->
                    runCatching { parseRelease(cached) }.getOrNull()?.let { info ->
                        // 命中缓存不打网络：日志里带上缓存时间，便于排查「为什么没看到新版本」
                        Log.d(
                            TAG,
                            "命中 latest 缓存（${cacheAgeText(LatestCache.cachedAt(app), System.currentTimeMillis())}），跳过网络请求"
                        )
                        return@withContext info
                    }
                }
            }

            val body = requestLatestBody()
            // 只缓存成功结果；失败不写缓存，免得一次抖动被固化 30 分钟
            LatestCache.write(app, body)
            parseRelease(body)
        }

    /** 真正打网络：只有这里会发出请求，缓存命中时完全不碰网络 */
    private fun requestLatestBody(): String = try {
        client.newCall(requestBuilder(API_LATEST).get().build()).execute().use { response ->
            when {
                response.isSuccessful -> {
                    val body = response.body?.string().orEmpty()
                    if (body.isBlank()) throw UpdateException("检查更新失败（返回内容为空）")
                    body
                }
                response.code == 404 -> throw UpdateException("仓库暂无 Release 版本")
                // token 过期或无权限时 GitHub 返回 401，提示要能指回配置位置
                response.code == 401 -> throw UpdateException(
                    "GitHub Token 无效或已过期，请检查 local.properties 中的 GITHUB_TOKEN"
                )
                // 403/429 是限流：按 GitHub 建议读 X-RateLimit-Remaining / X-RateLimit-Reset，
                // 换算成「约 X 分钟后恢复」的可读提示
                response.code == 403 || response.code == 429 -> throw UpdateException(
                    rateLimitMessage(
                        remaining = response.header("X-RateLimit-Remaining"),
                        resetEpochSeconds = response.header("X-RateLimit-Reset"),
                        retryAfterSeconds = response.header("Retry-After"),
                        nowMillis = System.currentTimeMillis()
                    )
                )
                else -> throw UpdateException("检查更新失败（HTTP ${response.code}）")
            }
        }
    } catch (e: UpdateException) {
        throw e
    } catch (e: Exception) {
        throw UpdateException("网络连接失败，请检查网络后重试")
    }

    private fun parseRelease(body: String): UpdateInfo {
        val json = try {
            JSONObject(body)
        } catch (e: Exception) {
            throw UpdateException("检查更新失败（返回格式异常）")
        }

        val tag = json.optString("tag_name").orEmpty()
        if (tag.isBlank()) throw UpdateException("检查更新失败（未获取到版本号）")
        val versionName = VersionNumbers.normalize(tag)

        val notes = json.optString("body").orEmpty().trim()
        val title = json.optString("name").orEmpty().ifBlank { tag }
        val publishedAt = json.optString("published_at").orEmpty()

        val assets = json.optJSONArray("assets")
        var best: UpdateAsset? = null
        if (assets != null) {
            for (i in 0 until assets.length()) {
                val item = assets.optJSONObject(i) ?: continue
                val name = item.optString("name").orEmpty()
                val url = item.optString("browser_download_url").orEmpty()
                if (!name.endsWith(".apk", ignoreCase = true) || url.isBlank()) continue
                val size = item.optLong("size", 0L)
                // 命名里带版本号的优先，其次是第一个 apk
                val candidate = UpdateAsset(name = name, url = url, size = size)
                if (best == null || name.contains(versionName, ignoreCase = true)) best = candidate
            }
        }

        return UpdateInfo(
            tag = tag,
            versionName = versionName,
            notes = notes,
            title = title,
            asset = best,
            publishedAt = publishedAt
        )
    }
}
