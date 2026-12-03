package com.gcomic.app.data.online

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Cache
import okhttp3.CacheControl
import okhttp3.CookieJar
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.net.URLEncoder
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager

/** 图源访问异常（网络失败、接口返回异常码、章节锁定等） */
class SourceException(message: String) : Exception(message)

/**
 * 统一网络层：OkHttp 单例 + 简单限速。
 * 限速用于降低触发图源站点风控的概率（每秒最多 5 个请求）。
 *
 * 提供的能力（各图源统一走这里，避免各自手写连接）：
 * - GET：[getText] / [getBytes]，可携带自定义请求头（Referer / User-Agent 等）；
 * - POST：[postForm] / [postText] / [postJson] / [postBytes]，支持请求体（表单 / JSON / 原始字节）与自定义请求头；
 * - 请求头组装：[headers]（Referer + UA + 站点特有 Header）。
 */
object Http {

    private const val MAX_REQUESTS_PER_SECOND = 5

    /** 图片请求独立配额：图片量大（详情页封面、阅读器），与接口分开计数，避免互相排队 */
    private const val MAX_IMAGE_REQUESTS_PER_SECOND = 12
    private const val TIME_WINDOW_MS = 1000L

    /** POST 表单默认 Content-Type */
    private const val FORM_CONTENT_TYPE = "application/x-www-form-urlencoded; charset=UTF-8"

    /** POST JSON 默认 Content-Type */
    private const val JSON_CONTENT_TYPE = "application/json; charset=UTF-8"

    /** 桌面浏览器 UA（桌面版站点用） */
    const val DESKTOP_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

    /** 移动浏览器 UA（移动版站点与图片接口用） */
    const val MOBILE_UA =
        "Mozilla/5.0 (Linux; Android 13; Pixel 5) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

    /** 网络响应缓存目录名与容量 */
    private const val HTTP_CACHE_DIR = "http_cache"
    private const val HTTP_CACHE_BYTES = 80L * 1024 * 1024

    private var client: OkHttpClient? = null

    /** 应用上下文：由 [init] 记下，供需要 Context 的图源（如需要离屏网页取数的哔咔）使用 */
    @Volatile
    private var appContext: Context? = null

    /** 取应用上下文（未初始化时返回 null） */
    fun appContextOrNull(): Context? = appContext


    private val rateMutex = Mutex()
    private val stamps = ArrayDeque<Long>()

    /** 图片请求单独一个时间窗，不与接口请求争抢配额 */
    private val imageStamps = ArrayDeque<Long>()

    /** 可走磁盘缓存的图片后缀（封面 / 章节图），其余请求一律回源校验 */
    private val imageExtensions = listOf(".jpg", ".jpeg", ".png", ".webp", ".gif", ".avif", ".bmp")

    private fun isImageRequest(url: String): Boolean {
        val path = url.substringBefore('?').substringBefore('#').lowercase()
        return imageExtensions.any { path.endsWith(it) }
    }

    /**
     * 应用级拦截器：非图片请求统一改写为 `Cache-Control: no-cache`。
     *
     * OkHttp 的磁盘缓存会把站点返回的 HTML / JSON 存下来，同一 URL 再次请求时直接命中缓存，
     * 用户看到的现象就是「点了刷新，数据还是旧的」。这里强制每次回源校验：服务端有新内容就返回
     * 新内容，内容没变时走 304（不额外消耗流量）。图片请求保持默认可缓存，避免封面反复下载。
     */
    private val revalidateInterceptor = Interceptor { chain ->
        val request = chain.request()
        if (isImageRequest(request.url.toString())) {
            chain.proceed(request)
        } else {
            chain.proceed(
                request.newBuilder()
                    .cacheControl(CacheControl.Builder().noCache().build())
                    .build()
            )
        }
    }

    /** 由 Activity 启动时调用，启用磁盘缓存 */
    fun init(context: Context) {
        appContext = context.applicationContext
        if (client != null) return
        client = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            // 携带图源登录 Cookie：登录过的图源，其请求自动带上站点登录态
            .cookieJar(SourceCookieJar)
            .addInterceptor(revalidateInterceptor)
            .cache(Cache(File(context.cacheDir, HTTP_CACHE_DIR), HTTP_CACHE_BYTES))
            .appliedLooseTls()
            // 哔咔官方域在本机会解析到不可达地址，这里只对 picacomic.com 做解析兜底
            .dns(PicaDns)
            .build()
    }

    private fun client(): OkHttpClient {
        client?.let { return it }
        val created = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .cookieJar(SourceCookieJar)
            .addInterceptor(revalidateInterceptor)
            .appliedLooseTls()
            .dns(PicaDns)
            .build()
        client = created
        return created
    }

    private var scriptClient: OkHttpClient? = null

    /**
     * 脚本图源专用客户端：与主客户端同配置，但 Cookie 换成可写容器，
     * 脚本可以用 cookie('set', ...) 自行写入站点 Cookie（Venera 脚本的常见做法）。
     */
    fun scriptClient(jar: CookieJar): OkHttpClient = synchronized(this) {
        scriptClient ?: client().newBuilder().cookieJar(jar).build().also { scriptClient = it }
    }

    private suspend fun awaitSlot(image: Boolean = false) {
        val queue = if (image) imageStamps else stamps
        val limit = if (image) MAX_IMAGE_REQUESTS_PER_SECOND else MAX_REQUESTS_PER_SECOND
        while (true) {
            var waitMs = 0L
            rateMutex.withLock {
                val now = System.currentTimeMillis()
                while (queue.isNotEmpty() && now - queue.first() >= TIME_WINDOW_MS) queue.removeFirst()
                if (queue.size >= limit) {
                    waitMs = TIME_WINDOW_MS - (now - queue.first()) + 30L
                } else {
                    queue.addLast(now)
                    return
                }
            }
            if (waitMs > 0) delay(waitMs.coerceAtLeast(50L))
        }
    }

    suspend fun getText(
        url: String,
        headers: Map<String, String> = emptyMap(),
        timeoutMs: Long = 0L
    ): String = String(getBytes(url, headers, timeoutMs), Charsets.UTF_8)

    /**
     * GET 取字节。[timeoutMs] > 0 时本次调用额外受 `callTimeout` 约束（含 DNS、连接、读取全过程），
     * 供线路探测这类「宁可早失败也别拖住界面」的场景使用；默认 0 走客户端默认超时。
     */
    suspend fun getBytes(
        url: String,
        headers: Map<String, String> = emptyMap(),
        timeoutMs: Long = 0L
    ): ByteArray =
        withContext(Dispatchers.IO) {
            awaitSlot(isImageRequest(url))
            val builder = Request.Builder().url(url)
            headers.forEach { (k, v) -> builder.header(k, v) }
            execute(builder.build(), timeoutMs)
        }

    // ------------------------------------------------------------ POST（部分站点检索/接口只接受 POST 表单）

    /**
     * POST 表单请求：参数按 `application/x-www-form-urlencoded` 编码后作为请求体提交。
     * 用于只接受 POST 表单的站点检索（如实漫画 `POST /s`，参数 `k`）。
     */
    suspend fun postForm(
        url: String,
        params: Map<String, String>,
        headers: Map<String, String> = emptyMap()
    ): String = postText(url, encodeForm(params), headers)

    /** POST 文本请求体（默认表单类型，可自定义 Content-Type），返回 UTF-8 文本 */
    suspend fun postText(
        url: String,
        body: String,
        headers: Map<String, String> = emptyMap(),
        contentType: String = FORM_CONTENT_TYPE
    ): String = String(
        postBytes(url, body.toByteArray(Charsets.UTF_8), headers, contentType),
        Charsets.UTF_8
    )

    /**
     * POST JSON 请求：请求体为 JSON 文本（`application/json; charset=UTF-8`），返回 UTF-8 文本。
     * 用于只接受 JSON 体的接口（与 [postForm] 并列，供图源按接口要求选用）。
     */
    suspend fun postJson(
        url: String,
        json: String,
        headers: Map<String, String> = emptyMap()
    ): String = postText(url, json, headers, JSON_CONTENT_TYPE)

    /** POST 原始字节请求体（默认表单类型，可自定义 Content-Type） */
    suspend fun postBytes(
        url: String,
        body: ByteArray,
        headers: Map<String, String> = emptyMap(),
        contentType: String = FORM_CONTENT_TYPE
    ): ByteArray = withContext(Dispatchers.IO) {
        awaitSlot()
        val builder = Request.Builder()
            .url(url)
            .post(body.toRequestBody(contentType.toMediaTypeOrNull()))
        headers.forEach { (k, v) -> builder.header(k, v) }
        execute(builder.build())
    }

    private fun encodeForm(params: Map<String, String>): String = params.entries.joinToString("&") { (k, v) ->
        "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
    }

    /**
     * 组装请求头（Referer / User-Agent / 自定义 Header），供各图源复用，避免每个图源各写一份。
     *
     * @param referer 站点来源页，多数站点图片与检索接口需要
     * @param userAgent 浏览器 UA，默认 [DESKTOP_UA]；移动端站点可传 [MOBILE_UA]
     * @param extra 站点特有的额外请求头（如 Accept-Language、X-Requested-With）
     */
    fun headers(
        referer: String? = null,
        userAgent: String = DESKTOP_UA,
        extra: Map<String, String> = emptyMap()
    ): Map<String, String> = buildMap {
        put("User-Agent", userAgent)
        referer?.takeIf { it.isNotBlank() }?.let { put("Referer", it) }
        putAll(extra)
    }

    /**
     * 各请求统一出口：限速后执行、非 2xx 抛 [SourceException]；[callTimeoutMs] > 0 时整体兜底超时。
     *
     * 401 处理：登录态过期时，若该站点有 App 内直连凭据（见 [SourceReauth]），先用本地账号密码重登一次，
     * 再重发同一条请求。原生图源把票据放在 Cookie 里、由 [SourceCookieJar] 自动注入，
     * 所以重发即可带上新票据；[allowReauth] = false 时不再重试，避免「重登成功但仍被拒」时无限循环。
     */
    private fun execute(request: Request, callTimeoutMs: Long = 0L, allowReauth: Boolean = true): ByteArray {
        val http = if (callTimeoutMs > 0L) {
            client().newBuilder().callTimeout(callTimeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS).build()
        } else {
            client()
        }
        return http.newCall(request).execute().use { resp ->
            if (resp.code == 401 && allowReauth && !SourceReauth.isReauthRunning()) {
                android.util.Log.i("GComicHttp", "401 ${request.url}，尝试自动重登")
                if (SourceReauth.onUnauthorized(appContext, request.url.toString())) {
                    android.util.Log.i("GComicHttp", "重登成功，重发原请求")
                    return execute(request, callTimeoutMs, allowReauth = false)
                }
            }
            if (!resp.isSuccessful) {
                android.util.Log.w("GComicHttp", "http ${resp.code} ${request.url}")
                throw SourceException("请求失败：HTTP ${resp.code}")
            }
            resp.body?.bytes() ?: throw SourceException("响应内容为空")
        }
    }

    /** 网络响应缓存的占用（字节） */
    fun diskCacheBytes(context: Context): Long = runCatching {
        File(context.applicationContext.cacheDir, HTTP_CACHE_DIR)
            .walkTopDown()
            .filter { it.isFile }
            .sumOf { it.length() }
    }.getOrDefault(0L)

    /** 清空网络响应缓存，返回释放的字节数 */
    fun clearDiskCache(context: Context): Long {
        val before = diskCacheBytes(context)
        runCatching { client?.cache?.evictAll() }
        val dir = File(context.applicationContext.cacheDir, HTTP_CACHE_DIR)
        if (dir.listFiles()?.isNotEmpty() == true) {
            runCatching { dir.listFiles()?.forEach { it.delete() } }
        }
        return (before - diskCacheBytes(context)).coerceAtLeast(0L)
    }
}

/**
 * 图源站点常见「证书与域名不匹配」（例如 maomimh.com 返回的是 sisimanhua.com 的证书）
 * 或自签证书，系统默认校验会直接握手失败，导致整源取不到数据。
 * 这里对图源请求放宽证书链与主机名校验：只承载公开漫画页面与图片，不涉及账号密码以外的敏感数据。
 */
private fun OkHttpClient.Builder.appliedLooseTls(): OkHttpClient.Builder {
    val trustAll = object : X509TrustManager {
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }
    val context = SSLContext.getInstance("TLS")
    context.init(null, arrayOf(trustAll), SecureRandom())
    sslSocketFactory(context.socketFactory, trustAll)
    hostnameVerifier { _, _ -> true }
    return this
}
