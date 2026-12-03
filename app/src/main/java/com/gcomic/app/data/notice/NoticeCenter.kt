package com.gcomic.app.data.notice

import android.content.Context
import android.util.Base64
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.gcomic.app.data.AppInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** 远端公告（由仓库 notice.json 下发） */
data class Notice(
    /** 公告唯一标识：id 变化即视为新公告；同 id 且 once=true 只弹一次 */
    val id: String,
    val title: String,
    val body: String,
    /** 可选跳转链接（如新版本发布页） */
    val linkUrl: String? = null,
    val linkLabel: String? = null,
    /** true=同一 id 只弹一次；false=每次启动都弹（重要通知） */
    val once: Boolean = true,
)

/**
 * 公告中心：启动时从仓库固定文件拉取 notice.json，改文件即等同「发公告」，无需发版本。
 *
 * 设计要点：
 * - 优先走 GitHub contents 接口（实时，无 CDN 缓存），失败再回退 raw / jsDelivr 静态直链；
 * - 任何异常都静默吞掉（公告失败绝不能影响启动体验）；
 * - 版本区间过滤：可选只对某段 versionCode 的客户端推送；
 * - once 机制：同一 id 只弹一次，避免每次都打扰。
 */
object NoticeCenter {

    private const val TAG = "NoticeCenter"

    private const val PREF = "gj_notice"
    private const val KEY_SEEN_ID = "seen_id"

    /** 仓库内固定文件路径（随代码一起托管，改它即发公告） */
    private const val FILE_PATH = "Go-Jerry/GJ-comic@main/notice.json"

    /** GitHub contents 接口：实时读取，不做 CDN 缓存 */
    private const val API_CONTENTS =
        "https://api.github.com/repos/Go-Jerry/GJ-comic/contents/notice.json?ref=main"

    /**
     * 静态直链兜底源，按顺序尝试。
     * raw.githubusercontent 缓存几分钟；jsDelivr 国内更稳但分支引用缓存较久。
     */
    private val SOURCES = listOf(
        "https://raw.githubusercontent.com/Go-Jerry/GJ-comic/main/notice.json",
        "https://cdn.jsdelivr.net/gh/$FILE_PATH"
    )

    private const val TIMEOUT_SECONDS = 8L

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .callTimeout(TIMEOUT_SECONDS + 2, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    /** 当前待展示的公告；null 表示无 */
    var current by mutableStateOf<Notice?>(null)
        private set

    /** 是否已完成本次启动的检查（避免重复请求） */
    private var checked = false

    /** 启动时调用：拉取并决定是否要弹。异常全部静默。 */
    suspend fun checkOnLaunch(context: Context) {
        if (checked) return
        checked = true

        val app = context.applicationContext
        val versionCode = AppInfo.versionCode(app)

        val json = fetchFirstAvailable() ?: return
        val notice = runCatching { parse(json, versionCode) }
            .onFailure { Log.w(TAG, "parse failed: ${it.message}") }
            .getOrNull() ?: return

        if (notice.once && seenId(app) == notice.id) return
        current = notice
    }

    /** 用户关闭公告：同 id 记入已读（once=false 的公告不记） */
    fun dismiss(context: Context) {
        val notice = current ?: return
        if (notice.once) {
            runCatching {
                context.applicationContext
                    .getSharedPreferences(PREF, Context.MODE_PRIVATE)
                    .edit()
                    .putString(KEY_SEEN_ID, notice.id)
                    .apply()
            }
        }
        current = null
    }

    /** 供「关于」页/手动刷新使用：重新检查一次 */
    suspend fun checkManually(context: Context) {
        checked = false
        checkOnLaunch(context)
    }

    private fun seenId(context: Context): String? = runCatching {
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY_SEEN_ID, null)
    }.getOrNull()

    private suspend fun fetchFirstAvailable(): String? = withContext(Dispatchers.IO) {
        // 1) GitHub contents 接口：不做 CDN 缓存，改完公告立即可见
        fetchViaApi()?.let { return@withContext it }

        // 2) 静态直链兜底
        val ts = System.currentTimeMillis()
        for (base in SOURCES) {
            val url = if (base.contains('?')) "$base&ts=$ts" else "$base?ts=$ts"
            val body = runCatching {
                val request = Request.Builder()
                    .url(url)
                    .header("Cache-Control", "no-cache")
                    .build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        Log.w(TAG, "source failed ${response.code}: $url")
                        null
                    } else {
                        response.body?.string()
                    }
                }
            }.onFailure { Log.w(TAG, "request failed: ${it.message}") }.getOrNull()

            if (!body.isNullOrBlank()) return@withContext body
        }
        null
    }

    /** GitHub contents 接口：正文是 base64 包装的字符串 */
    private fun fetchViaApi(): String? = runCatching {
        val request = Request.Builder()
            .url(API_CONTENTS)
            .header("Accept", "application/vnd.github+json")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                Log.w(TAG, "api failed ${response.code}")
                return null
            }
            val text = response.body?.string().orEmpty()
            val root = JSONObject(text)
            if (!root.optString("encoding").equals("base64", ignoreCase = true)) return null
            val encoded = root.optString("content")
                .replace("\n", "")
                .replace("\r", "")
            if (encoded.isEmpty()) return null
            String(Base64.decode(encoded, Base64.DEFAULT), Charsets.UTF_8)
        }
    }.onFailure { Log.w(TAG, "api request failed: ${it.message}") }.getOrNull()

    /**
     * 解析 notice.json：
     * {
     *   "enabled": true,
     *   "id": "2026-12-03-1",
     *   "title": "标题",
     *   "body": "正文，支持换行符",
     *   "linkLabel": "去看看",
     *   "linkUrl": "https://...",
     *   "once": true,
     *   "minVersionCode": 0,
     *   "maxVersionCode": 0
     * }
     * min/maxVersionCode 为 0 表示不限制。
     */
    private fun parse(json: String, versionCode: Int): Notice? {
        val root = JSONObject(json)
        if (!root.optBoolean("enabled", false)) return null

        val id = root.optString("id").trim()
        val title = root.optString("title").trim()
        val body = root.optString("body").trim()
        if (id.isEmpty() || (title.isEmpty() && body.isEmpty())) return null

        val min = root.optInt("minVersionCode", 0)
        val max = root.optInt("maxVersionCode", 0)
        if (min > 0 && versionCode < min) return null
        if (max > 0 && versionCode > max) return null

        val linkUrl = root.optString("linkUrl").trim().takeIf { it.startsWith("http") }

        return Notice(
            id = id,
            title = title.ifEmpty { "公告" },
            body = body,
            linkUrl = linkUrl,
            linkLabel = root.optString("linkLabel").trim().takeIf { it.isNotEmpty() },
            once = root.optBoolean("once", true)
        )
    }
}
