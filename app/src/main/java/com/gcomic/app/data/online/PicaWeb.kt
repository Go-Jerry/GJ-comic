package com.gcomic.app.data.online

import android.annotation.SuppressLint
import android.content.Context
import android.util.Log
import android.view.View
import android.webkit.CookieManager
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.ByteArrayInputStream
import kotlin.coroutines.resume

/**
 * 哔咔网页版（PicaWeb）离屏取数引擎。
 *
 * 背景：哔咔的接口（`picaapi.*`）要求请求头里带网页端现场生成的签名，按本软件「不逆向第三方鉴权体系」
 * 的约定，客户端不实现该签名。但网页版自己会签名——所以这里换一条**不逆向、也不显示网页**的路：
 *
 * 1. 在后台创建一个不可见的 WebView，加载网页版的检索页 / 详情页 / 阅读页；
 * 2. 在页面主文档的 `<head>` 里注入一段很小的 hook，把网页自己发出的 fetch / XHR **响应**抄一份
 *    （只读响应，不改请求、不填表单、不碰凭据）；
 * 3. 等页面自己把数据拉回来后，从 hook 里取出那几份 JSON，或从 DOM 里取出渲染出来的图片地址；
 * 4. 销毁 WebView，把结构化数据交回图源。
 *
 * 换句话说：签名、登录态、风控全部由网页自己在页内完成，客户端只“读网页读到的内容”，
 * 与用户在浏览器里打开同一页看到的东西一致。登录态与「图源 → 哔咔漫画」的网页登录共用同一份
 * WebView 存储（localStorage 的 token），所以登录一次后这套通道直接可用。
 */
object PicaWeb {

    /** 默认线路（2026-11-09 实测可直连；官方主域 picacomic.com 被 DNS 污染） */
    const val DEFAULT_HOST = "picawang.com"

    private const val PREF = "pica_web"
    private const val KEY_HOST = "host"

    /** 最近一次主文档注入的结果（诊断用：区分「自取成功并注入了 hook」与「退回系统加载」） */
    @Volatile
    var lastInjectInfo: String = ""

    private const val TAG = "GJ_PICA"

    /**
     * 原生兜底抄包：JS hook 有竞态（页面 bundle 可能在注入前就抓住了 fetch 引用），
     * 真机上会出现「同一分类点三次、只有一次拿到响应」。这里在 WebView 的请求层再抄一份：
     * 命中 [keys] 的 XHR 请求，用同一套请求头（含站点自己算的签名与 Cookie）重发一次，
     * 正文存进这个袋子，作为 [Snap.hits] 的补充来源。
     */
    private val nativeHits = java.util.concurrent.ConcurrentHashMap<String, String>()

    /**
     * 渲染进程已经崩溃的 WebView 集合。
     *
     * 后台 WebView 的渲染进程会被系统回收（低内存 / 模拟器软件渲染时尤其常见）。Chromium 的默认行为是：
     * 若**没有任何** WebViewClient 接管 `onRenderProcessGone`，就把整个宿主进程一起带走 ——
     * 表现就是「点一下切换图源，应用直接退出」。这里接管掉这个回调，把出事的 WebView 记进来，
     * 让当前这一轮抓取立刻收尾，由上层按「加载失败」提示，不再牵连整个应用。
     */
    private val deadViews: MutableSet<WebView> = java.util.Collections.newSetFromMap(
        java.util.concurrent.ConcurrentHashMap<WebView, Boolean>()
    )

    /** 本轮 WebView 发出的请求清单（排障用，只留最近 60 条） */
    private val recentReq = java.util.Collections.synchronizedList(mutableListOf<String>())

    /** 图片/静态资源不抄，避免白跑一遍流量 */
    private fun isAssetUrl(url: String): Boolean {
        val path = url.substringBefore('?').lowercase()
        return path.endsWith(".jpg") || path.endsWith(".jpeg") || path.endsWith(".png") ||
            path.endsWith(".webp") || path.endsWith(".gif") || path.endsWith(".svg") ||
            path.endsWith(".css") || path.endsWith(".js") || path.endsWith(".mp4") ||
            path.contains("/static/")
    }

    /** 单次抓取得到的页面快照 */
    data class Snap(
        /** 页面最终地址（跟随 SPA 路由后的 location.href） */
        val url: String,
        /** hook 抄到的响应：请求地址 → 响应正文 */
        val hits: List<Pair<String, String>>,
        /** 页面 DOM 里出现的图片绝对地址（阅读页章节图兜底来源） */
        val images: List<String>,
        /** 页面可见文本前 300 字（失败时用于说明原因，如「会话已过期」） */
        val text: String,
        /** 网页版是否已登录（localStorage 里有 token）：未登录时所有接口 401，抓取必然空手而归 */
        val loggedIn: Boolean = true,
        /** 页面上是否已经出现登录表单（站点把登录做成弹窗，未登录时整页就是这个弹窗） */
        val loginForm: Boolean = false
    ) {
        /** 取请求地址里含 [contains] 的最后一份响应正文 */
        fun bodyOf(contains: String): String? =
            hits.lastOrNull { it.first.contains(contains, ignoreCase = true) }?.second
    }

    // ------------------------------------------------------------------ 线路

    /** 当前使用的网页版线路域名（可由页面实际地址回写，避免硬编码单一镜像） */
    fun host(context: Context): String =
        runCatching { prefs(context).getString(KEY_HOST, null) }
            .getOrNull()
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: DEFAULT_HOST

    /** 记下实测可用的线路域名 */
    fun rememberHost(context: Context, pageUrl: String) {
        val host = runCatching { java.net.URI(pageUrl).host.orEmpty() }.getOrNull().orEmpty().lowercase()
        if (host.isBlank() || isWebHost(host).not()) return
        runCatching { prefs(context).edit().putString(KEY_HOST, host).apply() }
    }

    /** 是否是哔咔网页版的域名（用于判断页面/图片归属）；go2778 / picom 是站点即时下发的接口与图床镜像 */
    fun isWebHost(host: String): Boolean {
        val h = host.lowercase()
        return h.contains("picawang") || h.contains("bikawebapp") || h.contains("fanjugou") ||
            h.contains("picacomic") || h.contains("lbp2025") || h.contains("go2778") || h.contains("picom")
    }

    /** 取主文档的域名，作为「白名单之外也算本站」的兜底判据（站点换镜像时不必改代码） */
    private fun hostOf(url: String): String =
        runCatching { java.net.URI(url).host.orEmpty() }.getOrNull().orEmpty().lowercase()

    private fun prefs(context: Context): android.content.SharedPreferences =
        context.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    /** 应用上下文（WebView 只能在有 Context 时创建；由 MainActivity 启动时的 Http.init 记下） */
    fun appContext(): Context = Http.appContextOrNull()
        ?: throw SourceException("初始化未完成，请重新打开应用后再试")

    fun searchPageUrl(context: Context, keyword: String): String =
        "https://${host(context)}/comics/search?keyword=" +
            java.net.URLEncoder.encode(keyword.trim(), "UTF-8")

    fun detailPageUrl(context: Context, comicId: String): String =
        "https://${host(context)}/comic/$comicId"

    /**
     * 阅读页地址。网页版路由为 `/comic/reader/:comicId/:order/:page?`，
     * 第三个参数是「打开时定位到第几页」——阅读器会据此把缺的图片接口页补拉回来
     * （该话图片按 40 张一页下发，见 [PicacomicSource.pages]）。[pageIndex] ≤ 0 时不带页码。
     */
    fun readerPageUrl(context: Context, comicId: String, order: Int, pageIndex: Int = 0): String =
        if (pageIndex > 0) "https://${host(context)}/comic/reader/$comicId/$order/$pageIndex"
        else "https://${host(context)}/comic/reader/$comicId/$order"

    /** 分类总览页：网页版按网格列出全部单维分类（与 APP 的分类宫格一致） */
    fun categoriesPageUrl(context: Context): String =
        "https://${host(context)}/categories"

    /** 单个分类的作品列表页；[sort] 取站点排序值（dd / da / ld / vd） */
    fun categoryPageUrl(context: Context, category: String, sort: String): String =
        "https://${host(context)}/comics/category/" +
            java.net.URLEncoder.encode(category.trim(), "UTF-8") + "?s=" + sort

    /** 作品评论页（网页版渲染评论列表与发表框） */
    fun commentsPageUrl(context: Context, comicId: String): String =
        "https://${host(context)}/comic/$comicId/comments"

    /**
     * 排行榜页：网页版路由为 `/comics/leaderboard/:timeframe/:category`。
     * [timeframe] 取站点值 H24 / D7 / D30，[category] 站点当前只有 VC（按观看数）。
     */
    fun leaderboardPageUrl(context: Context, timeframe: String, category: String): String =
        "https://${host(context)}/comics/leaderboard/" +
            java.net.URLEncoder.encode(timeframe.trim(), "UTF-8") + "/" +
            java.net.URLEncoder.encode(category.trim(), "UTF-8")

    /** 随机本子页（网页版路由 `/comics/random`）：每次进入都向站点重新要一批随机作品 */
    fun randomPageUrl(context: Context): String = "https://${host(context)}/comics/random"

    // ------------------------------------------------------------------ 抓取

    /**
     * 离屏打开 [pageUrl]，等页面自己把数据拉回来，再把快照交回。
     *
     * @param keys 关心哪些请求（按 URL 子串匹配，空表示全部）；命中后会在 [Snap.hits] 里给出正文
     * @param timeoutMs 最长等待时间
     * @param ready 判定“已经拿到需要的东西”，返回 true 后短暂等待即结束
     * @param scrollTimes 需要向下滚动几次以触发懒加载（阅读页用）
     * @param actionWhen 需要在页面里执行一段脚本时，用它判定「可以执行了」；返回 true 后只执行一次
     * @param actionScript 与 [actionWhen] 配套的脚本，只在单轮里执行（带脚本时不做整轮重试，避免重复提交）
     */
    suspend fun scrape(
        context: Context,
        pageUrl: String,
        keys: List<String> = emptyList(),
        timeoutMs: Long = 30_000L,
        ready: (Snap) -> Boolean,
        scrollTimes: Int = 0,
        actionWhen: ((Snap) -> Boolean)? = null,
        actionScript: String = ""
    ): Snap = withContext(Dispatchers.Main) {
        val app = context.applicationContext
        // 带动作脚本（发表评论等有副作用的操作）时只能跑一轮，重试会导致重复提交
        if (actionScript.isNotBlank()) {
            val one = scrapeOnce(app, pageUrl, keys, timeoutMs, ready, scrollTimes, actionWhen, actionScript)
            if (one.url.isNotBlank()) rememberHost(app, one.url)
            return@withContext one
        }
        // 实测：后台 WebView 的渲染进程偶尔会被系统回收（日志里是 aw_browser_terminator 崩溃），
        // 那一轮取数会整轮拿不到东西。所以按「两轮」跑：第一轮拿不到就用新的 WebView 重来一次。
        val half = (timeoutMs / 2).coerceAtLeast(10_000L)
        var snap = scrapeOnce(app, pageUrl, keys, half, ready, scrollTimes)
        if (!ready(snap)) {
            delay(600L)
            val second = scrapeOnce(app, pageUrl, keys, timeoutMs - half + 2_000L, ready, scrollTimes)
            if (ready(second) || second.hits.isNotEmpty() || second.images.isNotEmpty()) snap = second
        }
        if (snap.url.isNotBlank()) rememberHost(app, snap.url)
        snap
    }

    /** 一轮取数：建一个离屏 WebView，加载 [pageUrl]，边等边读，超时或就绪即收 */
    private suspend fun scrapeOnce(
        app: Context,
        pageUrl: String,
        keys: List<String>,
        timeoutMs: Long,
        ready: (Snap) -> Boolean,
        scrollTimes: Int,
        actionWhen: ((Snap) -> Boolean)? = null,
        actionScript: String = ""
    ): Snap {
        nativeHits.clear()
        recentReq.clear()
        val web = createWebView(app, keys, hostOf(pageUrl))
        deadViews.remove(web)
        try {
            runCatching { web.loadUrl(pageUrl) }
            val start = System.currentTimeMillis()
            var last = Snap(pageUrl, emptyList(), emptyList(), "")
            var readyAt = 0L
            var scrolled = 0
            var acted = false
            var lastGateAt = 0L
            while (true) {
                val elapsed = System.currentTimeMillis() - start
                if (elapsed > timeoutMs) break
                // 渲染进程已崩溃：继续在这个 WebView 上 eval 只会空转到超时，立刻收尾
                if (web in deadViews) break
                delay(200L)
                // 站点是 SPA：没过「选择访问方式 → 选线路」这一段，接口域名算不出来，页面只会显示
                // 「页面加载失败 / 会话已过期」，图源表现就是「收不到信息」。登录窗口里有引导脚本，
                // 离屏抓取这条链路以前没有，换设备或清了 WebView 存储后就一直空手而归，这里补上。
                // 脚本自带幂等标记（重复注入只保留一份轮询），传 null 目标表示不做任何跳转。
                if (elapsed > 1_200L && elapsed - lastGateAt > 1_500L && scrollTimes == 0) {
                    lastGateAt = elapsed
                    runCatching { web.evalSafe(SourceLogin.picaWebScript(null), 3_000L) }
                }
                if (scrollTimes > 0 && scrolled < scrollTimes && elapsed > 700L + 600L * scrolled) {
                    runCatching { web.evalSafe(SCROLL_JS, 3_000L) }
                    scrolled++
                }
                val snap = readSnap(web, pageUrl, keys)
                if (snap.hits.isNotEmpty() || snap.images.isNotEmpty() || snap.text.isNotBlank()) last = snap
                // 站点把登录做成整页弹窗：没有 localStorage token 时接口全 401，再等也是空等，
                // 直接结束这一轮，把「需要重新登录」如实交给上层提示。
                if (!snap.loggedIn && snap.loginForm && elapsed > 3_000L) break
                if (!acted && actionScript.isNotBlank() && elapsed > 2_000L &&
                    (actionWhen?.invoke(snap) == true)
                ) {
                    acted = true
                    runCatching { web.evalSafe(actionScript, 3_000L) }
                }
                if (ready(snap)) {
                    if (readyAt == 0L) readyAt = System.currentTimeMillis()
                    // 数据已就绪就只留一小段稳定窗口，不再为「等滚动次数走完」额外白等几秒
                    if (System.currentTimeMillis() - readyAt >= 250L) break
                }
            }
            // 排障用：把这一轮到底发生了什么都打到 logcat（tag GJ_PICA），
            // 真机「收不到信息」时可据此判断是没注入成功、没过 gate、还是站点回了登录/风控。
            runCatching {
                Log.d(
                    TAG,
                    "scrape dt=${System.currentTimeMillis() - start}ms url=${pageUrl.take(90)} " +
                        "inject=$lastInjectInfo hits=${last.hits.size} imgs=${last.images.size} " +
                        "loggedIn=${last.loggedIn} loginForm=${last.loginForm} " +
                        "finalUrl=${last.url.take(90)} " +
                        "hit0=${last.hits.firstOrNull()?.let { it.first.take(60) + " -> " + it.second.take(260) }} " +
                        "txt=${last.text.replace('\n', ' ').take(120)} " +
                        "reqs=" + recentReq.joinToString(",") + " " +
                        "allCap=" + runCatching {
                            val allRaw = web.evalSafe(dumpScript(emptyList()))
                            val arr = JSONObject(allRaw).optJSONArray("hits")
                            (0 until (arr?.length() ?: 0)).mapNotNull { arr?.optJSONObject(it)?.optString("u")?.take(70) }
                                .joinToString(",")
                        }.getOrDefault("")
                )
            }
            return last
        } finally {
            deadViews.remove(web)
            runCatching { web.destroy() }
        }
    }

    /** 读取一次页面状态：hook 里的响应 + DOM 图片 + 可见文本 */
    private suspend fun readSnap(web: WebView, pageUrl: String, keys: List<String>): Snap {
        if (web in deadViews) return Snap(pageUrl, emptyList(), emptyList(), "")
        val raw = web.evalSafe(dumpScript(keys))
        if (raw.isBlank()) return Snap(pageUrl, emptyList(), emptyList(), "")
        val obj = runCatching { JSONObject(raw) }.getOrNull()
            ?: return Snap(pageUrl, emptyList(), emptyList(), "")
        val hits = mutableListOf<Pair<String, String>>()
        obj.optJSONArray("hits")?.let { arr ->
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val u = item.optString("u")
                val b = item.optString("b")
                if (u.isNotBlank() && b.isNotBlank()) hits.add(u to b)
            }
        }
        val images = mutableListOf<String>()
        obj.optJSONArray("imgs")?.let { arr ->
            for (i in 0 until arr.length()) {
                arr.optString(i).takeIf { it.isNotBlank() }?.let { if (!images.contains(it)) images.add(it) }
            }
        }
        // JS hook 没抄到的接口正文，用原生兜底袋子补上（只补 keys 关心的）
        for ((u, b) in nativeHits) {
            if (keys.isNotEmpty() && keys.none { u.contains(it, true) }) continue
            if (hits.none { it.first == u }) hits.add(u to b)
        }
        return Snap(
            url = obj.optString("u", pageUrl).ifBlank { pageUrl },
            hits = hits,
            images = images,
            text = obj.optString("txt", ""),
            loggedIn = obj.optBoolean("tk", true),
            loginForm = obj.optBoolean("lf", false)
        )
    }

    // ------------------------------------------------------------------ WebView 装配

    @SuppressLint("SetJavaScriptEnabled")
    private fun createWebView(context: Context, keys: List<String>, targetHost: String = ""): WebView {
        // 站点可能把主文档跳到白名单之外的镜像域名，这里以「本次要打开的站」为准放宽判定
        fun hostOk(h: String): Boolean = h.isNotBlank() && (isWebHost(h) || h.equals(targetHost, true))
        val web = WebView(context)
        runCatching {
            web.settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                databaseEnabled = true
                useWideViewPort = true
                loadWithOverviewMode = true
                cacheMode = WebSettings.LOAD_DEFAULT
                userAgentString = Http.MOBILE_UA
            }
        }
        runCatching { CookieManager.getInstance().setAcceptCookie(true) }
        // 后台（未 attach 到窗口）的 WebView 走硬件渲染时，部分机型会杀掉渲染进程；改软件渲染更稳
        runCatching { web.setLayerType(View.LAYER_TYPE_SOFTWARE, null) }
        // 不 attach 到窗口时为 0x0，手动给一个手机尺寸，保证页面按移动版布局计算
        runCatching {
            val w = View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY)
            val h = View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY)
            web.measure(w, h)
            web.layout(0, 0, 1080, 1920)
        }
        // 页面可能弹 alert / confirm，未 attach 的 WebView 会卡在弹窗上，这里一律放行
        web.webChromeClient = object : WebChromeClient() {
            override fun onJsAlert(view: WebView?, url: String?, message: String?, result: JsResult?): Boolean {
                result?.confirm(); return true
            }

            override fun onJsConfirm(view: WebView?, url: String?, message: String?, result: JsResult?): Boolean {
                result?.confirm(); return true
            }

            override fun onJsPrompt(
                view: WebView?,
                url: String?,
                message: String?,
                defaultValue: String?,
                result: JsPromptResult?
            ): Boolean {
                result?.confirm(""); return true
            }
        }

        var injected = false
        web.webViewClient = object : WebViewClient() {
            // 兜底注入：主文档自取失败（风控 / 取不到 HTML）时，页面会走系统网络加载，
            // 此时 hook 由这里补上——SPA 的数据请求发生在 hydration 之后，晚注入仍能抄到。
            override fun onPageFinished(view: WebView, url: String?) {
                super.onPageFinished(view, url)
                val h = hostOf(url.orEmpty())
                if (!hostOk(h)) return
                runCatching { view.evaluateJavascript(HOOK_JS, null) }
            }

            // 页面刚开始加载就注入 hook：SPA 的首次数据请求发生在 hydration 前后，
            // 等 onPageFinished 再注入会整轮抄不到响应（只能拿到 DOM 兜底）。
            override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                super.onPageStarted(view, url, favicon)
                if (view == null) return
                // 只注入一次会输给页面的首屏请求（真机上时好时坏），这里在头 2.5 秒内反复补注入，
                // HOOK_JS 自身幂等，重复执行不会重复挂载。
                runCatching { view.evaluateJavascript(HOOK_JS, null) }
                for (d in longArrayOf(60L, 150L, 300L, 500L, 800L, 1200L, 1800L, 2500L)) {
                    view.postDelayed({ runCatching { view.evaluateJavascript(HOOK_JS, null) } }, d)
                }
            }

            override fun onRenderProcessGone(view: WebView?, detail: android.webkit.RenderProcessGoneDetail?): Boolean {
                // 返回 true = 已自行处理：Chromium 不再把宿主应用一起崩掉
                if (view != null) deadViews.add(view)
                Log.w(TAG, "renderer gone didCrash=${detail?.didCrash() ?: false} -> abort this round")
                runCatching { view?.destroy() }
                nativeHits.clear()
                return true
            }

            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                val url = request.url?.toString() ?: return null
                runCatching {
                    Log.d(TAG, "intercept main=${request.isForMainFrame} m=${request.method} url=${url.take(90)}")
                    if (recentReq.size < 60) recentReq.add("${if (request.isForMainFrame) "M" else "-"}${request.method}:${url.take(80)}")
                }
                // 原生兜底：GET 的接口请求用原样请求头重发一次，把正文抄进袋子（异步，不挡页面自己的请求）
                if (!request.isForMainFrame && request.method == "GET" &&
                    url.startsWith("http") && !isAssetUrl(url) &&
                    (keys.isEmpty() || keys.any { url.contains(it, true) })
                ) {
                    // OkHttp 不接受 Host / Content-Length 这类由它自己算的头，过滤掉再重发
                    val banned = setOf(
                        "host", "content-length", "connection", "accept-encoding",
                        "transfer-encoding", "upgrade", "keep-alive", "te", "trailer"
                    )
                    val hdrs = runCatching {
                        request.requestHeaders.orEmpty()
                            .filterKeys { !it.startsWith(":") && it.lowercase() !in banned }
                    }.getOrDefault(emptyMap())
                    Thread {
                        runCatching {
                            val body = runBlocking { Http.getText(url, hdrs) }
                            if (body.isNotBlank() && body.trimStart().startsWith("{")) nativeHits[url] = body
                        }
                    }.apply { isDaemon = true }.start()
                }
                if (!request.isForMainFrame || request.method != "GET" || injected) {
                    if (request.isForMainFrame && !injected) lastInjectInfo = "skip:${request.method}"
                    return null
                }
                val host = runCatching { request.url.host }.getOrNull().orEmpty()
                if (!hostOk(host)) {
                    lastInjectInfo = "hostdeny:$host/$targetHost"
                    return null
                }
                injected = true
                // 主文档由客户端自己取一遍，好在 <head> 里插入 hook（hook 必须早于站点的 JS 执行）
                val headers = request.requestHeaders.orEmpty().filterKeys { key ->
                    key.equals("User-Agent", true) || key.equals("Cookie", true) ||
                        key.equals("Accept", true) || key.equals("Accept-Language", true)
                }
                val html = runCatching {
                    runBlocking { Http.getText(url, headers) }
                }.getOrElse {
                    lastInjectInfo = "fetchErr:" + (it.message ?: it.javaClass.simpleName).take(40)
                    return null
                }
                if (html.isBlank()) {
                    lastInjectInfo = "blank"
                    return null
                }
                lastInjectInfo = "ok:" + html.length + ":head=" + html.contains("<head>", true)
                val patched = injectHook(html)
                return WebResourceResponse(
                    "text/html",
                    "utf-8",
                    200,
                    "OK",
                    mapOf("Cache-Control" to "no-store"),
                    ByteArrayInputStream(patched.toByteArray(Charsets.UTF_8))
                )
            }
        }
        return web
    }

    /** 把 hook 插到 `<head>` 之后（越早越好），没有 head 就直接放最前面 */
    private fun injectHook(html: String): String {
        val tag = "<script>" + HOOK_JS + "</script>"
        val idx = html.indexOf("<head>", ignoreCase = true)
        return if (idx >= 0) {
            val at = idx + "<head>".length
            html.substring(0, at) + tag + html.substring(at)
        } else {
            tag + html
        }
    }

    /** 组装读取脚本：带上关心的请求关键词 */
    private fun dumpScript(keys: List<String>): String {
        val arr = if (keys.isEmpty()) {
            "[]"
        } else {
            keys.joinToString(prefix = "[", postfix = "]") { "\"" + it.replace("\\", "\\\\").replace("\"", "\\\"") + "\"" }
        }
        return "(function(){try{return window.__gjDump?window.__gjDump($arr):" +
            "__gjFallback();}catch(e){return '';}})()"
    }

    /**
     * 滚到底部（不点击、不输入，只改滚动位置）。
     *
     * 只做 `window.scrollTo` 不够：哔咔阅读页是 react-virtuoso 虚拟列表，真正的滚动容器是它自建的
     * 一个 `overflow-y:auto` 的 div，`window` 根本不滚。所以这里先找出页面上「可滚动且内容最长」的
     * 那个容器，把它的 scrollTop 拉到底，并补发一次 scroll 事件让站点自己的监听器收到。
     */
    private const val SCROLL_JS = """
(function(){
  try{
    var best = null, bestScore = 0;
    var all = document.querySelectorAll('div,section,main,article,ul');
    for(var i = 0; i < all.length; i++){
      var el = all[i];
      var sh = el.scrollHeight || 0, ch = el.clientHeight || 0;
      if(sh - ch < 100) continue;
      var oy = '';
      try{ oy = (window.getComputedStyle(el).overflowY || '').toLowerCase(); }catch(e){}
      if(oy !== 'auto' && oy !== 'scroll' && oy !== 'overlay') continue;
      if(sh - ch > bestScore){ bestScore = sh - ch; best = el; }
    }
    if(best){
      best.scrollTop = best.scrollHeight;
      try{ best.dispatchEvent(new Event('scroll', {bubbles:true})); }catch(e){}
    }
    try{ window.scrollTo(0, (document.body ? document.body.scrollHeight : 0)); }catch(e){}
    return best ? 1 : 0;
  }catch(e){ return -1; }
})()
    """

    /** 执行 JS 并取回字符串结果（WebView 的返回值本身是 JSON 编码过的，这里解一次） */
    private suspend fun WebView.eval(script: String): String = suspendCancellableCoroutine { cont ->
        runCatching {
            evaluateJavascript(script) { value ->
                if (cont.isActive) cont.resume(decodeJsValue(value))
            }
        }.onFailure {
            if (cont.isActive) cont.resume("")
        }
    }

    /**
     * 带超时的 [eval]。
     *
     * 渲染进程崩溃（被系统回收 / 模拟器软件渲染崩掉）后，`evaluateJavascript` 的回调永远不会回来，
     * 裸用 [eval] 会把整轮抓取无限挂住 —— 界面就一直停在加载中的样子。这里加一道超时兜底，
     * 到点按「这一轮没读到东西」处理，让上层照常给出加载失败提示。
     */
    private suspend fun WebView.evalSafe(script: String, timeoutMs: Long = 6_000L): String =
        kotlinx.coroutines.withTimeoutOrNull(timeoutMs) { eval(script) } ?: ""

    private fun decodeJsValue(value: String?): String {
        if (value.isNullOrBlank() || value == "null") return ""
        return runCatching { (JSONTokener(value).nextValue() as? String).orEmpty() }.getOrDefault("")
    }

    // ------------------------------------------------------------------ 注入脚本

    /**
     * 页面内 hook：只读网页自己发出的请求响应。
     *
     * 严格只做三件事：抄一份 fetch / XHR 的响应正文、提供 `__gjDump` 读取接口、
     * 收集 DOM 里的图片地址。不改请求头、不改响应、不填写/提交任何表单、不读凭据。
     */
    private const val HOOK_JS = """
(function(){
  if(window.__gjDump) return;
  window.__gjCap = [];
  function push(url, text){
    try{
      if(typeof text !== 'string' || text.length < 8) return;
      var c = text.charAt(0);
      if(c !== '{' && c !== '[') return;
      window.__gjCap.push({u:String(url||''), b:text.slice(0, 400000)});
      if(window.__gjCap.length > 80) window.__gjCap.shift();
    }catch(e){}
  }
  try{
    var of = window.fetch;
    if(of){
      window.fetch = function(input, init){
        var url = '';
        try{ url = (typeof input === 'string') ? input : ((input && input.url) ? input.url : String(input)); }catch(e){}
        var p = of.apply(this, arguments);
        try{
          p.then(function(res){
            try{
              if(!res || !res.clone) return;
              res.clone().text().then(function(t){ push(url, t); }).catch(function(){});
            }catch(e){}
          }).catch(function(){});
        }catch(e){}
        return p;
      };
    }
  }catch(e){}
  try{
    if(window.XMLHttpRequest && XMLHttpRequest.prototype){
      var oo = XMLHttpRequest.prototype.open;
      var os = XMLHttpRequest.prototype.send;
      XMLHttpRequest.prototype.open = function(m, u){ try{ this.__gjU = u; }catch(e){} return oo.apply(this, arguments); };
      XMLHttpRequest.prototype.send = function(){
        var x = this;
        try{ x.addEventListener('load', function(){ try{ push(x.__gjU, x.responseText); }catch(e){} }); }catch(e){}
        return os.apply(this, arguments);
      };
    }
  }catch(e){}
  window.__gjDump = function(keys){
    try{
      var caps = window.__gjCap || [];
      var hits = [];
      keys = keys || [];
      for(var i = caps.length - 1; i >= 0 && hits.length < 40; i--){
        var u = caps[i].u || '';
        var ok = keys.length === 0;
        for(var k = 0; k < keys.length; k++){ if(u.indexOf(keys[k]) >= 0){ ok = true; break; } }
        if(ok) hits.push({u: u, b: caps[i].b || ''});
      }
      var imgs = [];
      try{
        var all = document.querySelectorAll('img');
        for(var j = 0; j < all.length; j++){
          var s = all[j].currentSrc || all[j].src || all[j].getAttribute('data-src') || all[j].getAttribute('data-original') || '';
          if(s && s.indexOf('http') === 0 && imgs.indexOf(s) < 0) imgs.push(s);
        }
      }catch(e){}
      var tx = '';
      try{ tx = (document.body && document.body.innerText) ? document.body.innerText.slice(0, 300) : ''; }catch(e){}
      var tk = true, lf = false;
      try{ tk = !!(localStorage.getItem('token') || localStorage.getItem('refreshToken')); }catch(e){ tk = true; }
      try{ lf = !!document.querySelector('input[type=password]'); }catch(e){}
      return JSON.stringify({u: location.href, hits: hits, imgs: imgs.slice(0, 120), txt: tx, tk: tk, lf: lf});
    }catch(e){ return ''; }
  };
  // 兜底读取：hook 尚未注入时（主文档被风控、由系统网络加载）至少把页面现状交回，
  // 便于上层区分「没注上 hook」与「页面本身就报错」。只读 DOM，不发任何请求。
  window.__gjFallback = function(){
    try{
      var imgs = [];
      try{
        var all = document.querySelectorAll('img');
        for(var j = 0; j < all.length; j++){
          var s = all[j].currentSrc || all[j].src || all[j].getAttribute('data-src') || '';
          if(s && s.indexOf('http') === 0 && imgs.indexOf(s) < 0) imgs.push(s);
        }
      }catch(e){}
      var tx = '';
      try{ tx = (document.body && document.body.innerText) ? document.body.innerText.slice(0, 300) : ''; }catch(e){}
      var tk = true, lf = false;
      try{ tk = !!(localStorage.getItem('token') || localStorage.getItem('refreshToken')); }catch(e){ tk = true; }
      try{ lf = !!document.querySelector('input[type=password]'); }catch(e){}
      return JSON.stringify({u: location.href, hits: [], imgs: imgs.slice(0, 120), txt: tx, tk: tk, lf: lf});
    }catch(e){ return ''; }
  };
})();
    """

    // ------------------------------------------------------------------ 数据解析helper

    /**
     * 哔咔图片地址拼接：`fileServer + "/static/" + path`（网页版自身的规则，见页面里封面地址的生成方式）。
     * 传入对象既可以是 `{fileServer, path}`，也可以是包了一层的 `{media: {...}}`。
     */
    fun mediaUrl(obj: JSONObject?): String? {
        val node = obj?.optJSONObject("media") ?: obj ?: return null
        val server = normalizeMediaServer(node.optString("fileServer", ""))
        val path = node.optString("path", "").trim().trimStart('/')
        if (server.isEmpty() || path.isEmpty()) return null
        return "$server/static/$path"
    }

    /**
     * 图床域名归一：网页版下发的 fileServer 会被混淆成 `storage-b.picom.com`（该域名不存在，DNS 直接解析失败），
     * 实际可用的同类图床是 `storage-b.go2778.com`（前缀一致，path 规则相同）。
     */
    private fun normalizeMediaServer(raw: String): String {
        val server = raw.trim().trimEnd('/')
        if (server.isEmpty()) return server
        if (server.contains("picom.com")) return server.replace("picom.com", "go2778.com").trimEnd('.')
        if (server.contains("picacomic.com")) return server.replace("picacomic.com", "go2778.com")
        return server
    }

    /** 从 JSON 里取数组：兼容 `xxx.docs` 与直接是数组两种形态 */
    fun docsOf(node: Any?): JSONArray? = when (node) {
        is JSONArray -> node
        is JSONObject -> node.optJSONArray("docs") ?: node.optJSONArray("list")
        else -> null
    }
}
