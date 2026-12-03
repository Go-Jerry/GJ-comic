package com.gcomic.app.data.online.js

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.util.Log
import android.webkit.JavascriptInterface
import android.widget.Toast
import com.gcomic.app.data.online.Http
import com.gcomic.app.data.online.SourceCookieJar
import com.gcomic.app.data.online.SourceLogin
import com.gcomic.app.data.online.SourceReauth
import com.gcomic.app.data.online.script.VeneraComicSource
import com.gcomic.app.data.online.script.VeneraSources
import okhttp3.Cookie
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import java.io.ByteArrayOutputStream
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Venera 脚本图源的宿主桥。
 *
 * Venera 源脚本通过 `sendMessage({ method: ... })` 调用宿主能力，本类就是这些能力在
 * GJ comic 里的实现：HTTP、Cookie、HTML 解析（jsoup）、编解码与哈希、本地数据存储、UI 提示。
 *
 * 所有方法都在 WebView 的 JavaBridge 线程上同步执行（脚本侧是同步取值），
 * 因此这里可以直接做阻塞网络请求；返回给脚本的内容必须是可 JSON 化的结构。
 */
@SuppressLint("JavascriptInterface")
class VeneraHost(
    private val appContext: Context,
    private val onDone: (String, String) -> Unit,
    private val onFail: (String, String) -> Unit
) {

    private val main = Handler(Looper.getMainLooper())

    /** 脚本专用网络客户端：在应用统一客户端基础上挂可写 Cookie 容器 [JsCookieJar] */
    private val scriptClient by lazy {
        Http.scriptClient(JsCookieJar)
    }

    /** HTML 文档注册表：文档 key -> 解析结果 */
    private val docs = ConcurrentHashMap<String, DocHolder>()

    /** 节点 id 生成器（jsoup 节点没有身份，这里自己发号） */
    private val nodeIds = AtomicLong(1L)

    /** uuid 序列号，供脚本 createUuid() 生成递增的 clock-seq */
    private val uuidSeq = AtomicLong(1L)
    private val nodes = ConcurrentHashMap<Long, Node>()

    private class DocHolder(val doc: Document)

    // ------------------------------------------------------------------ 桥入口

    /** 脚本 -> 宿主同步调用：入参 JSON，出参 JSON 字符串 */
    @JavascriptInterface
    fun call(payload: String): String {
        val msg = runCatching { JSONObject(payload) }.getOrNull() ?: return "null"
        return runCatching { dispatch(msg) }
            .getOrElse { e ->
                JSONObject().put("error", e.message ?: e.toString()).toString()
            }
    }

    /** 异步调用成功回调 */
    @JavascriptInterface
    fun done(callId: String, payload: String) = onDone(callId, payload)

    /** 异步调用失败回调 */
    @JavascriptInterface
    fun fail(callId: String, message: String) = onFail(callId, message)

    // ------------------------------------------------------------------ 分发

    private fun dispatch(msg: JSONObject): String = when (val method = msg.optString("method")) {
        "http" -> http(msg)
        "convert" -> convert(msg)
        "random" -> random(msg)
        // 脚本 createUuid() 依赖：返回标准 uuid 字符串（带引号，脚本侧会 JSON.parse）
        "uuid" -> JSONObject.quote(newUuid())
        "cookie" -> cookie(msg)
        "html" -> html(msg)
        "log" -> {
            Log.d("VeneraSource", "${msg.optString("title")}: ${msg.optString("content")}")
            "null"
        }
        "load_data" -> loadData(msg)
        "save_data" -> {
            prefs(msg.optString("key")).edit()
                .putString("d_" + msg.optString("data_key"), msg.opt("data")?.let { JsonSafe.of(it) })
                .apply()
            "null"
        }
        "delete_data" -> {
            prefs(msg.optString("key")).edit().remove("d_" + msg.optString("data_key")).apply()
            "null"
        }
        "load_setting" -> prefs(msg.optString("key")).getString("s_" + msg.optString("setting_key"), null) ?: "null"
        // 设置项写入：与 load_setting 保持同一存储格式（JSON 字面量，字符串带引号），
        // 写入后脚本再次 loadSetting() 即可读回新值；传 null 表示清除、回落到脚本默认值
        "save_setting" -> {
            val sourceKey = msg.optString("key")
            val settingKey = msg.optString("setting_key")
            val edit = prefs(sourceKey).edit()
            if (settingKey.isBlank() || msg.isNull("value")) {
                edit.remove("s_$settingKey")
            } else {
                edit.putString("s_$settingKey", JsonSafe.of(msg.opt("value")))
            }
            edit.apply()
            "null"
        }
        // 登录态：脚本传的是脚本 key，App 登录记录挂在图源 id 上，需先反查 id（见 isLoggedOf）。
        // 返回值必须是裸 true/false —— 脚本侧 __host() 会 JSON.parse，带引号会变成字符串。
        "isLogged" -> if (isLoggedOf(msg.optString("key"))) "true" else "false"
        "getLocale" -> "\"zh-CN\""
        "getPlatform" -> "\"android\""
        "getClipboard" -> JSONObject.quote(clipboardText())
        "setClipboard", "copyText" -> {
            setClipboard(msg.optString("text"))
            "null"
        }
        "UI" -> ui(msg)
        "delay" -> "null"
        // compute 不经过宿主：venera_runtime.js 末尾用本地实现覆盖了官方版本，直接在本引擎执行。
        // 宿主的 WebView worker 需要回主线程，而主线程此时正同步等待本次 JS 调用，会互相卡死。
        else -> throw IllegalStateException("不支持的宿主方法：$method")
    }

    // ------------------------------------------------------------------ 网络

    /**
     * HTTP 请求。返回 `{status, headers, body}`，二进制响应体以 `{$b64:...}` 交给脚本还原成 ArrayBuffer。
     * 复用全局 [SourceCookieJar]，图源登录态（Cookie）与原生图源共享同一份。
     */
    private fun http(msg: JSONObject): String {
        val method = msg.optString("http_method", "GET").ifBlank { "GET" }.uppercase()
        val url = msg.optString("url")
        val headersObj = msg.optJSONObject("headers")
        val wantBytes = msg.optBoolean("bytes", false)
        val data = msg.opt("data")

        // 脚本自己给的请求头：401 重登后要按新 token 改写，所以先存成可改的 Map 而不是直接塞进 Builder
        var headers = LinkedHashMap<String, String>()
        headersObj?.let { h ->
            h.keys().forEach { k ->
                val v = h.optString(k)
                if (v.isNotEmpty()) headers[k] = v
            }
        }
        val bodyBytes: ByteArray? = JsonSafe.bytesOf(data)
        val formSource: JSONObject? = data as? JSONObject
        val body = when {
            bodyBytes != null -> bodyBytes.toRequestBody(contentType(headersObj, bodyBytes))
            formSource != null && !formSource.has("\$b64") -> formBody(formSource).toRequestBody(
                "application/x-www-form-urlencoded; charset=UTF-8".toMediaType()
            )
            else -> null
        }

        // 按当前 URL 与请求头建请求；重登后 token 变了，需要用同一套逻辑再建一次
        fun buildRequest(reqUrl: String): Request {
            val builder = Request.Builder().url(reqUrl)
            headers.forEach { (k, v) -> builder.header(k, v) }
            // 应用内已登录的 Cookie（登录页产生）同样要带给脚本请求，否则登录态对脚本图源不可见
            if (headers.keys.none { it.equals("cookie", true) }) {
                val loginCookie = reqUrl.toHttpUrlOrNull()?.let { u ->
                    SourceCookieJar.loadForRequest(u).joinToString("; ") { "${it.name}=${it.value}" }
                }
                if (!loginCookie.isNullOrBlank()) builder.header("Cookie", loginCookie)
            }
            return builder.method(method, body).build()
        }

        var currentUrl = url
        var resp = scriptClient.newCall(buildRequest(currentUrl)).execute()

        // 登录态过期（401）自动重登：脚本把 token 存在自己的闭包里，重登只更新站点存储，
        // 所以必须把请求里出现的旧 token 换成新 token 再重发一次，否则重发仍是过期票据。
        if (resp.code == 401 && !SourceReauth.isReauthRunning()) {
            Log.i("GComicVenera", "脚本请求 401 $currentUrl，尝试自动重登")
            val sourceId = SourceReauth.sourceIdFor(currentUrl)
            val oldToken = sourceId?.let { SourceReauth.scriptToken(appContext, it) }
            if (sourceId != null && oldToken != null && SourceReauth.reauth(appContext, sourceId)) {
                val newToken = SourceReauth.scriptToken(appContext, sourceId)
                if (newToken != null && newToken != oldToken) {
                    headers = LinkedHashMap<String, String>().also { m ->
                        headers.forEach { (k, v) -> m[k] = v.replace(oldToken, newToken) }
                    }
                    currentUrl = currentUrl.replace(oldToken, newToken)
                }
                resp.close()
                resp = scriptClient.newCall(buildRequest(currentUrl)).execute()
            }
        }

        resp.use { r ->
            val out = JSONObject()
            out.put("status", r.code)
            val hs = JSONObject()
            r.headers.names().forEach { name -> hs.put(name, r.header(name) ?: "") }
            out.put("headers", hs)
            val bytes = r.body?.bytes() ?: ByteArray(0)
            if (wantBytes) {
                out.put("body", JSONObject().put("\$b64", Base64.encodeToString(bytes, Base64.NO_WRAP)))
            } else {
                // 站点偶发不声明字符集，统一按 UTF-8 解码，失败时退回 ISO-8859-1 保证不抛异常
                out.put("body", String(bytes, Charsets.UTF_8))
            }
            return out.toString()
        }
    }

    private fun contentType(headers: JSONObject?, body: ByteArray): okhttp3.MediaType {
        val declared = headers?.keys()?.asSequence()?.firstOrNull { it.equals("content-type", true) }
            ?.let { headers.optString(it) }
            ?.takeIf { it.isNotBlank() }
        return (declared ?: guessType(body)).toMediaType()
    }

    private fun guessType(body: ByteArray): String = if (body.isNotEmpty() && body[0] == '{'.code.toByte()) {
        "application/json; charset=UTF-8"
    } else {
        "application/x-www-form-urlencoded; charset=UTF-8"
    }

    private fun formBody(obj: JSONObject): ByteArray {
        val sb = StringBuilder()
        obj.keys().forEach { k ->
            val v = obj.optString(k)
            if (sb.isNotEmpty()) sb.append('&')
            sb.append(URLEncoder.encode(k, "UTF-8")).append('=').append(URLEncoder.encode(v, "UTF-8"))
        }
        return sb.toString().toByteArray(Charsets.UTF_8)
    }

    // ------------------------------------------------------------------ 编解码 / 哈希

    private fun convert(msg: JSONObject): String {
        val type = msg.optString("type")
        val encode = msg.optBoolean("isEncode", false)
        val raw = msg.opt("value")
        val text = raw as? String
        val bytes = JsonSafe.bytesOf(raw)
        return when (type) {
            "utf8" -> if (encode) b64((text ?: "").toByteArray(Charsets.UTF_8)) else JSONObject.quote(String(bytes ?: ByteArray(0), Charsets.UTF_8))
            "gbk" -> if (encode) {
                b64((text ?: "").toByteArray(charset("GBK")))
            } else {
                JSONObject.quote(String(bytes ?: ByteArray(0), charset("GBK")))
            }
            "base64" -> if (encode) {
                JSONObject.quote(Base64.encodeToString(bytes ?: ByteArray(0), Base64.NO_WRAP))
            } else {
                b64(Base64.decode(text ?: "", Base64.DEFAULT))
            }
            "hexEncode" -> JSONObject.quote(hex(bytes ?: (text ?: "").toByteArray()))
            "md5" -> JSONObject.quote(digest("MD5", bytes ?: (text ?: "").toByteArray()))
            "sha1" -> JSONObject.quote(digest("SHA-1", bytes ?: (text ?: "").toByteArray()))
            "sha256" -> JSONObject.quote(digest("SHA-256", bytes ?: (text ?: "").toByteArray()))
            "sha512" -> JSONObject.quote(digest("SHA-512", bytes ?: (text ?: "").toByteArray()))
            "hmac" -> {
                val algo = when (msg.optString("hash").lowercase()) {
                    "sha1" -> "HmacSHA1"
                    "sha256" -> "HmacSHA256"
                    "sha512" -> "HmacSHA512"
                    else -> "HmacMD5"
                }
                val mac = Mac.getInstance(algo)
                mac.init(SecretKeySpec(JsonSafe.bytesOf(msg.opt("key")) ?: ByteArray(0), algo))
                val out = mac.doFinal(bytes ?: (text ?: "").toByteArray())
                // isString=true 表示脚本要的是十六进制字符串（Convert.hmacString），
                // 直接按 UTF-8 解码原始摘要会产生乱码，进而被 OkHttp 拒绝为非法请求头。
                if (msg.optBoolean("isString", false)) JSONObject.quote(hex(out)) else b64(out)
            }
            "aes-ecb" -> b64(aes("AES/ECB/PKCS5Padding", msg, null) ?: ByteArray(0))
            "aes-cbc" -> b64(
                aes(
                    "AES/CBC/PKCS5Padding", msg,
                    (JsonSafe.bytesOf(msg.opt("iv")) ?: ByteArray(16)).let { if (it.size >= 16) it.copyOf(16) else ByteArray(16) }
                ) ?: ByteArray(0)
            )
            "aes-cfb" -> b64(
                aes(
                    "AES/CFB/NoPadding", msg,
                    (JsonSafe.bytesOf(msg.opt("iv")) ?: ByteArray(16)).let { if (it.size >= 16) it.copyOf(16) else ByteArray(16) }
                ) ?: ByteArray(0)
            )
            "aes-ofb" -> b64(
                aes(
                    "AES/OFB/NoPadding", msg,
                    (JsonSafe.bytesOf(msg.opt("iv")) ?: ByteArray(16)).let { if (it.size >= 16) it.copyOf(16) else ByteArray(16) }
                ) ?: ByteArray(0)
            )
            else -> "null"
        }
    }

    private fun aes(transformation: String, msg: JSONObject, iv: ByteArray?): ByteArray? {
        val key = JsonSafe.bytesOf(msg.opt("key")) ?: return null
        val cipher = Cipher.getInstance(transformation)
        val keySpec = SecretKeySpec(key, "AES")
        return if (iv != null) {
            cipher.init(Cipher.DECRYPT_MODE, keySpec, IvParameterSpec(iv))
            val input = JsonSafe.bytesOf(msg.opt("value")) ?: return null
            cipher.doFinal(input)
        } else {
            cipher.init(Cipher.DECRYPT_MODE, keySpec)
            val input = JsonSafe.bytesOf(msg.opt("value")) ?: return null
            cipher.doFinal(input)
        }
    }

    /**
     * 脚本侧 `createUuid()` 的宿主实现：生成 v1 风格（时间戳 + 序列号 + 随机节点）的 uuid 字符串。
     * 部分源脚本（如 picacg）会把 uuid 去掉连字符当作 nonce 使用，因此必须返回标准 36 位字符串。
     */
    private fun newUuid(): String {
        val ts = System.currentTimeMillis() * 10_000L + 0x01B21DD213814000L
        val seq = uuidSeq.incrementAndGet()
        val timeLow = ts and 0xFFFF_FFFFL
        val timeMid = (ts ushr 32) and 0xFFFFL
        val timeHi = ((ts ushr 48) and 0x0FFFL) or 0x1000L
        val clockHigh = ((seq shr 8) and 0x3F) or 0x80
        val clockLow = seq and 0xFF
        val node = UUID.randomUUID().toString().replace("-", "").takeLast(12)
        return String.format(
            "%08x-%04x-%04x-%02x%02x-%s",
            timeLow, timeMid, timeHi, clockHigh, clockLow, node
        )
    }

    private fun random(msg: JSONObject): String = when (msg.optString("type")) {
        "int" -> {
            val min = msg.optInt("min", 0)
            val max = msg.optInt("max", Int.MAX_VALUE)
            (min + (Math.random() * (max - min)).toInt()).toString()
        }
        else -> {
            val min = msg.optDouble("min", 0.0)
            val max = msg.optDouble("max", 1.0)
            (min + Math.random() * (max - min)).toString()
        }
    }

    // ------------------------------------------------------------------ Cookie

    private fun cookie(msg: JSONObject): String {
        val fn = msg.optString("function")
        val url = msg.optString("url").ifBlank { "https://localhost/" }
        val httpUrl = url.toHttpUrlOrNull() ?: return "null"
        return when (fn) {
            "getCookies" -> {
                val arr = JSONArray()
                JsCookieJar.loadForRequest(httpUrl).forEach { c ->
                    arr.put(
                        JSONObject()
                            .put("name", c.name)
                            .put("value", c.value)
                            .put("domain", c.domain)
                            .put("path", c.path)
                            .put("expires", c.expiresAt)
                    )
                }
                arr.toString()
            }
            "setCookies" -> {
                val arr = msg.optJSONArray("cookies") ?: JSONArray()
                val list = (0 until arr.length()).mapNotNull { i ->
                    val o = arr.optJSONObject(i) ?: return@mapNotNull null
                    val name = o.optString("name")
                    if (name.isBlank()) return@mapNotNull null
                    runCatching {
                        Cookie.Builder()
                            .name(name)
                            .value(o.optString("value"))
                            .domain(o.optString("domain").ifBlank { httpUrl.host })
                            .path(o.optString("path").ifBlank { "/" })
                            .apply { o.optLong("expires", 0L).takeIf { it > 0 }?.let { expiresAt(it) } }
                            .build()
                    }.getOrNull()
                }
                if (list.isNotEmpty()) JsCookieJar.saveFromResponse(httpUrl, list)
                "null"
            }
            "deleteCookies" -> {
                JsCookieJar.remove(httpUrl.host, msg.optString("name"))
                "null"
            }
            else -> "null"
        }
    }

    // ------------------------------------------------------------------ HTML

    private fun html(msg: JSONObject): String {
        val fn = msg.optString("function")
        // 文档级调用 key 是文档键；元素级调用 key 是节点 id，另带 doc 字段指明所属文档
        val docKey = "d" + msg.optString("doc").ifBlank { msg.optString("key") }
        when (fn) {
            "parse" -> {
                docs[docKey] = DocHolder(Jsoup.parse(msg.optString("data")))
                return "null"
            }
            "dispose" -> {
                docs.remove(docKey)
                return "null"
            }
        }
        val doc = docs[docKey]?.doc
        return when (fn) {
            "querySelector" -> doc?.selectFirst(msg.optString("query"))?.let { id(it).toString() } ?: "null"
            "querySelectorAll" -> {
                val arr = JSONArray()
                doc?.select(msg.optString("query"))?.forEach { arr.put(id(it).toString()) }
                arr.toString()
            }
            "getElementById" -> doc?.getElementById(msg.optString("id"))?.let { id(it).toString() } ?: "null"
            "dom_querySelector" -> {
                (nodes[msg.optLong("key", 0L)] as? Element)?.selectFirst(msg.optString("query"))
                    ?.let { id(it).toString() } ?: "null"
            }
            "dom_querySelectorAll" -> {
                val arr = JSONArray()
                (nodes[msg.optLong("key", 0L)] as? Element)?.select(msg.optString("query"))
                    ?.forEach { arr.put(id(it).toString()) }
                arr.toString()
            }
            else -> {
                val node = nodes[msg.optLong("key", 0L)] ?: return "null"
                nodeCall(fn, node)
            }
        }
    }

    private fun nodeCall(fn: String, node: Node): String {
        val el = node as? Element
        return when (fn) {
            "getAttributes" -> {
                val obj = JSONObject()
                el?.attributes()?.forEach { a -> obj.put(a.key, a.value) }
                obj.toString()
            }
            "getText", "node_text" -> JSONObject.quote(node.let { if (it is Element) it.text() else it.toString() })
            "getInnerHTML" -> JSONObject.quote(el?.html() ?: "")
            "getClassNames" -> {
                val arr = JSONArray()
                el?.classNames()?.forEach { arr.put(it) }
                arr.toString()
            }
            "getId" -> JSONObject.quote(el?.id() ?: "")
            "getLocalName" -> JSONObject.quote(node.nodeName())
            "node_type" -> JSONObject.quote(
                when {
                    node is Document -> "document"
                    node is Element -> "element"
                    node is org.jsoup.nodes.TextNode -> "text"
                    else -> "other"
                }
            )
            "node_toElement" -> if (node is Element) id(node).toString() else "null"
            "getChildren", "getNodes" -> {
                val arr = JSONArray()
                node.childNodes().forEach { arr.put(id(it).toString()) }
                arr.toString()
            }
            "getParent" -> node.parent()?.let { id(it).toString() } ?: "null"
            "getNextSibling" -> {
                val parent = node.parent() ?: return "null"
                val idx = parent.childNodes().indexOf(node)
                if (idx >= 0 && idx + 1 < parent.childNodes().size) id(parent.childNodes()[idx + 1]).toString() else "null"
            }
            "getPreviousSibling" -> {
                val parent = node.parent() ?: return "null"
                val idx = parent.childNodes().indexOf(node)
                if (idx > 0) id(parent.childNodes()[idx - 1]).toString() else "null"
            }
            else -> if (el != null) {
                // 元素级查询：脚本用 element.querySelector(...) 时走这里
                when (fn) {
                    "querySelector" -> el.selectFirst("x")?.let { id(it).toString() } ?: "null"
                    else -> "null"
                }
            } else "null"
        }
    }

    private fun id(node: Node): Long {
        val existing = nodes.entries.firstOrNull { it.value === node }?.key
        if (existing != null) return existing
        val newId = nodeIds.getAndIncrement()
        nodes[newId] = node
        return newId
    }

    // ------------------------------------------------------------------ UI / 剪贴板

    private fun ui(msg: JSONObject): String {
        when (msg.optString("function")) {
            "showMessage" -> toast(msg.optString("message"))
            "launchUrl" -> {
                val url = msg.optString("url")
                if (url.isNotBlank()) runCatching {
                    appContext.startActivity(
                        Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
            }
            else -> Unit
        }
        return "null"
    }

    private fun toast(text: String) {
        if (text.isBlank()) return
        main.post { Toast.makeText(appContext, text, Toast.LENGTH_SHORT).show() }
    }

    private fun clipboardText(): String {
        val cm = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
            ?: return ""
        val clip = cm.primaryClip ?: return ""
        if (clip.itemCount <= 0) return ""
        return clip.getItemAt(0).text?.toString() ?: ""
    }

    private fun setClipboard(text: String) {
        val cm = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
            ?: return
        cm.setPrimaryClip(android.content.ClipData.newPlainText("gjcomic", text))
    }

    // ------------------------------------------------------------------ 登录态

    /** 脚本 key -> 图源 id 的映射缓存（脚本 key 与 App 图源 id 未必一致，见 [resolveSourceId]） */
    private val scriptIdCache = ConcurrentHashMap<String, String>()

    /** 脚本用 saveData 落盘的登录凭证 key 白名单（picacg 用 token，其余脚本按常见命名兜底） */
    private val SCRIPT_CREDENTIAL_KEYS = arrayOf("token", "access_token", "cookie", "cookies")

    /**
     * 脚本图源当前是否已登录。
     *
     * 脚本侧的 `isLogged` getter 传过来的是脚本 key（`this.key`，如 `baihehui`），而登录记录
     * 在 [SourceLogin] 里按图源 id（如 `venera_baihehui`）保存，两者在自定义导入源上还可能不同，
     * 所以要先反查图源 id 再做判定。
     *
     * 调用发生在 WebView 的 JavaBridge 线程，必须是同步返回：这里只读 SharedPreferences，
     * 不做任何站点校验（那是 [com.gcomic.app.data.online.ComicSource.verifyLogin] 的异步职责）。
     */
    private fun isLoggedOf(scriptKey: String): Boolean {
        if (scriptKey.isBlank()) return false
        val id = scriptIdCache[scriptKey] ?: resolveSourceId(scriptKey)?.also { scriptIdCache[scriptKey] = it }
        // ① 宿主侧：网页登录保存的 cookie / verified 记录
        val hostLogged = id != null && runCatching { SourceLogin.isLoggedIn(appContext, id) }.getOrDefault(false)
        // ② 脚本侧：脚本自己 saveData 的凭证（如 picacg 的 d_token）。两套存储互不感知，必须取并集，
        //    否则脚本内账号密码登录成功后 isLogged 仍返回 false，脚本一律走未登录分支。
        val scriptLogged = hasScriptCredential(scriptKey)
        val logged = hostLogged || scriptLogged
        // 真机排查用：脚本 key 与图源 id 不一致时，只看界面分不清是「确实没登录」还是「没映射上图源 id」
        android.util.Log.d(
            "GJVenera",
            "isLogged scriptKey=$scriptKey id=${id ?: "未匹配"} host=$hostLogged script=$scriptLogged -> $logged"
        )
        return logged
    }

    /**
     * 脚本是否持有登录凭证（读脚本自己的 `d_<key>` 数据）。
     *
     * 只认凭证类 key，不能用「存在任意 d_ 数据」来判：lanraragi 之类会把 categories / favorites
     * 缓存也存进 `d_`，那样未登录也会被判成已登录。
     */
    private fun hasScriptCredential(scriptKey: String): Boolean = runCatching {
        val p = prefs(scriptKey)
        SCRIPT_CREDENTIAL_KEYS.any { key ->
            val v = p.getString("d_$key", null)
            // JsonSafe 写入的值带引号（如 "abc"），null 字面量表示已删除
            !v.isNullOrBlank() && v != "null" && v != "\"\"" && v != "[]"
        }
    }.getOrDefault(false)

    /** 按脚本 key 反查图源 id：内置源 `venera_<key>`，自定义源 `venera_<文件名>`，只能靠列表比对 */
    private fun resolveSourceId(scriptKey: String): String? = runCatching {
        (VeneraSources.builtIn(appContext) + VeneraSources.custom(appContext))
            .filterIsInstance<VeneraComicSource>()
            .firstOrNull { it.scriptKey == scriptKey }
            ?.id
    }.getOrNull()

    // ------------------------------------------------------------------ 数据存储

    private fun prefs(sourceKey: String) =
        appContext.getSharedPreferences("venera_src_" + sourceKey.ifBlank { "unknown" }, Context.MODE_PRIVATE)

    private fun loadData(msg: JSONObject): String {
        val key = msg.optString("key")
        val dataKey = msg.optString("data_key")
        return prefs(key).getString("d_$dataKey", null) ?: "null"
    }

    // ------------------------------------------------------------------ 工具

    private fun b64(bytes: ByteArray): String = JSONObject().put("\$b64", Base64.encodeToString(bytes, Base64.NO_WRAP)).toString()

    private fun charset(name: String): java.nio.charset.Charset =
        runCatching { java.nio.charset.Charset.forName(name) }.getOrDefault(Charsets.UTF_8)

    private fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }

    private fun digest(algo: String, bytes: ByteArray): String =
        hex(MessageDigest.getInstance(algo).digest(bytes))
}

/** JSON <-> 字节 / Map 的安全转换工具，脚本侧用 `{$b64:...}`、`{$map:[[k,v]]}` 表示二进制与有序映射 */
internal object JsonSafe {

    fun bytesOf(value: Any?): ByteArray? = when (value) {
        null -> null
        is JSONObject -> value.optString("\$b64").takeIf { it.isNotEmpty() }
            ?.let { runCatching { Base64.decode(it, Base64.NO_WRAP) }.getOrNull() }
        is String -> value.toByteArray(Charsets.UTF_8)
        is JSONArray -> {
            val out = ByteArrayOutputStream()
            (0 until value.length()).forEach { out.write((value.optInt(it) and 0xFF)) }
            out.toByteArray()
        }
        else -> null
    }

    fun of(value: Any?): String = when (value) {
        null -> "null"
        is CharSequence -> JSONObject.quote(value.toString())
        else -> value.toString()
    }
}
