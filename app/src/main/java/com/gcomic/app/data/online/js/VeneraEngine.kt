package com.gcomic.app.data.online.js

import android.annotation.SuppressLint
import android.content.Context
import android.util.Base64
import android.util.Log
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import com.gcomic.app.data.online.Http
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Venera 脚本图源运行引擎。
 *
 * Venera 的图源是「一个 .js 文件 + 一套宿主 API」，源脚本通过 `sendMessage` 让宿主完成
 * HTTP、Cookie、HTML 解析等重活。GJ comic 用系统 WebView 的 JS 引擎来跑这些脚本，
 * 宿主能力由 [VeneraHost] 实现，两边约定完全沿用 Venera 的脚本接口，
 * 因此 Venera 官方仓库里的源脚本可以原样加载。
 *
 * 引擎是进程级单例：一个隐藏 WebView 常驻，脚本按 key 注册后长期驻留，
 * 避免每次搜索都重新解析脚本。
 */
object VeneraEngine {

    private const val TAG = "VeneraEngine"
    private const val BASE_URL = "https://gjcomic.venera.local/"
    private const val CALL_TIMEOUT_MS = 90_000L

    private val main = Dispatchers.Main.immediate
    private val lock = Mutex()
    private val callSeq = AtomicLong(1L)
    private val pending = ConcurrentHashMap<String, CompletableDeferred<String>>()

    @Volatile
    private var webView: WebView? = null

    private var readySignal = CompletableDeferred<Boolean>()
    private var runtimeCode: String? = null

    /** 已加载脚本的图源 key */
    private val loaded = ConcurrentHashMap<String, SourceMeta>()

    data class SourceMeta(
        val key: String,
        val name: String,
        val version: String,
        val url: String,
        val minAppVersion: String,
        /** 脚本声明的设置项结构（JSON 数组，见 __GJ_settingsOf），没有设置项时为空数组 */
        val settingsJson: String = "[]"
    )

    // ------------------------------------------------------------------ 初始化

    private suspend fun ensureReady(): WebView = withContext(main) {
        webView?.takeIf { readySignal.isCompleted && readySignal.getCompleted() }?.let { return@withContext it }
        lock.withLock {
            webView?.takeIf { readySignal.isCompleted && readySignal.getCompleted() }?.let { return@withContext it }
            val context = Http.appContextOrNull()
                ?: throw IllegalStateException("脚本引擎尚未初始化（网络层未就绪）")
            JsCookieJar.init(context)
            readySignal = CompletableDeferred()
            val view = createWebView(context)
            webView = view
            loadPage(view)
            val ok = try {
                withTimeout(30_000) { readySignal.await() }
            } catch (e: Exception) {
                false
            }
            if (!ok) throw IllegalStateException("脚本引擎初始化失败")
            view
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createWebView(context: Context): WebView {
        val view = WebView(context.applicationContext)
        view.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            databaseEnabled = true
            cacheMode = WebSettings.LOAD_DEFAULT
            userAgentString = Http.MOBILE_UA
            blockNetworkImage = true
        }
        view.setBackgroundColor(0)
        val host = VeneraHost(
            appContext = context.applicationContext,
            onDone = { id, payload ->
                pending.remove(id)?.complete(payload)
            },
            onFail = { id, message ->
                pending.remove(id)?.completeExceptionally(IllegalStateException(message))
            }
        )
        view.addJavascriptInterface(host, "GJBridge")
        // 把脚本侧 console 输出转到 logcat，源脚本内部异常被吞掉时便于定位
        view.webChromeClient = object : android.webkit.WebChromeClient() {
            override fun onConsoleMessage(msg: android.webkit.ConsoleMessage): Boolean {
                Log.i(TAG, "console ${msg.message()} (${msg.lineNumber()})")
                return true
            }
        }
        return view
    }

    private fun loadPage(view: WebView) {
        view.webViewClient = object : WebViewClient() {
            /**
             * 渲染进程崩溃兜底。
             *
             * 这个 WebView 是常驻的隐藏视图，脚本源（venera_*）的取数全在它身上跑。渲染进程一旦被系统
             * 回收（模拟器 / 低内存机尤其常见），若不接管这个回调，Chromium 会把宿主应用一起崩掉 ——
             * 用户看到的就是「切换图源时应用直接退出」。这里返回 true 接管掉，清空引擎状态，下次用时重建。
             */
            override fun onRenderProcessGone(
                view: WebView?,
                detail: android.webkit.RenderProcessGoneDetail?
            ): Boolean {
                Log.w(TAG, "渲染进程崩溃 didCrash=${detail?.didCrash() ?: false}，丢弃引擎等待重建")
                runCatching { readySignal.complete(false) }
                pending.values.forEach {
                    runCatching { it.completeExceptionally(IllegalStateException("脚本引擎渲染进程已退出，请重试")) }
                }
                pending.clear()
                loaded.clear()
                if (webView === view) webView = null
                runCatching { view?.destroy() }
                return true
            }

            override fun onPageFinished(v: WebView?, url: String?) {
                super.onPageFinished(v, url)
                val code = runtimeCode ?: loadRuntime(v?.context)
                if (code == null) {
                    readySignal.complete(false)
                    return
                }
                v?.evaluateJavascript(code) {
                    readySignal.complete(true)
                }
            }
        }
        val html = "<!DOCTYPE html><html><head><meta charset=\"utf-8\"></head><body></body></html>"
        view.loadDataWithBaseURL(BASE_URL, html, "text/html", "utf-8", null)
    }

    private fun loadRuntime(context: Context?): String? {
        runtimeCode?.let { return it }
        val ctx = context ?: Http.appContextOrNull() ?: return null
        val text = runCatching {
            ctx.assets.open("venera/venera_runtime.js").bufferedReader().use { it.readText() }
        }.getOrElse {
            Log.e(TAG, "读取运行时库失败: ${it.message}")
            return null
        }
        runtimeCode = text
        return text
    }

    // ------------------------------------------------------------------ 脚本加载

    /** 加载（或复用）一个源脚本，返回脚本自报的源信息 */
    suspend fun ensureSource(key: String, script: String): SourceMeta {
        loaded[key]?.let { return it }
        ensureReady()
        val b64 = Base64.encodeToString(script.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        val raw = evaluate("window.__GJ_loadB64(\"$b64\")")
        val meta = parseLoadResult(raw) ?: throw IllegalStateException("脚本加载失败：$key")
        loaded[key] = meta
        return meta
    }

    /**
     * 在引擎页面上求值一段 JS，返回 JS 值的序列化结果。
     *
     * 带超时：渲染进程崩掉后 `evaluateJavascript` 的回调不会回来，裸等会让调用方永久挂住。
     */
    private suspend fun evaluate(js: String): String = withTimeoutOrNull(20_000L) {
        withContext(main) {
            val view = webView ?: return@withContext ""
            kotlinx.coroutines.suspendCancellableCoroutine { cont ->
                view.evaluateJavascript(js) { ret ->
                    if (cont.isActive) cont.resumeWith(Result.success(ret ?: "null"))
                }
            }
        }
    } ?: "null"

    /** 一次加载多个脚本时先批量登记，后续按 key 直接取用 */
    fun cached(key: String): SourceMeta? = loaded[key]

    /**
     * 丢弃某个脚本的加载缓存，下次调用时重新执行脚本。
     * 设置项变更后需要调用：脚本在 init() 阶段读到的设置值只有重跑脚本才会刷新。
     */
    fun invalidate(key: String) {
        loaded.remove(key)
    }

    private fun parseLoadResult(raw: String): SourceMeta? {
        val unescaped = runCatching {
            // evaluateJavascript 返回的是 JS 值序列化结果：字符串会被再包一层引号
            JSONObject("{\"v\":$raw}").optString("v")
        }.getOrElse { raw }
        val obj = runCatching { JSONObject(unescaped) }.getOrNull() ?: return null
        if (!obj.optBoolean("ok", false)) {
            Log.w(TAG, "脚本执行报错: ${obj.optString("error")}")
        }
        val list = obj.optJSONArray("sources") ?: JSONArray()
        if (list.length() == 0) {
            val err = obj.optString("error")
            throw IllegalStateException(if (err.isBlank()) "脚本没有登记任何图源" else "脚本报错：$err")
        }
        val first = list.optJSONObject(0) ?: return null
        return SourceMeta(
            key = first.optString("key"),
            name = first.optString("name"),
            version = first.optString("version"),
            url = first.optString("url"),
            minAppVersion = first.optString("minAppVersion"),
            settingsJson = first.optJSONArray("settings")?.toString() ?: "[]"
        )
    }

    // ------------------------------------------------------------------ 调用

    /** 调用图源的某个动作，返回脚本给出的 JSON 字符串 */
    suspend fun call(key: String, action: String, args: JSONObject): String {
        val view = ensureReady()
        val id = "c" + callSeq.getAndIncrement()
        val deferred = CompletableDeferred<String>()
        pending[id] = deferred
        val argsB64 = Base64.encodeToString(args.toString().toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        withContext(main) {
            view.evaluateJavascript(
                "window.__GJ_callB64(\"$id\", ${JSONObject.quote(key)}, ${JSONObject.quote(action)}, \"$argsB64\")",
                null
            )
        }
        return try {
            withTimeout(CALL_TIMEOUT_MS) { deferred.await() }
        } finally {
            pending.remove(id)
        }
    }
}
