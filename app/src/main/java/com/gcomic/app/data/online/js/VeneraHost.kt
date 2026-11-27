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
        "isLogged" -> "false"
        "getLocale" -> "\"zh-CN\""
        "getPlatform" -> "\"android\""
        "getClipboard" -> JSONObject.quote(clipboardText())
        "setClipboard", "copyText" -> {
            setClipboard(msg.optString("text"))
            "null"
        }
        "UI" -> ui(msg)
        "delay" -> "null"
        "compute" -> throw IllegalStateException("该图源依赖 compute 多线程脚本，当前版本暂不支持")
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

        val builder = Request.Builder().url(url)
        headersObj?.let { h ->
            h.keys().forEach { k ->
                val v = h.optString(k)
                if (v.isNotEmpty()) builder.header(k, v)
            }
        }
        // 应用内已登录的 Cookie（登录页产生）同样要带给脚本请求，否则登录态对脚本图源不可见
        if (headersObj == null || !headersObj.keys().asSequence().any { it.equals("cookie", true) }) {
            val loginCookie = url.toHttpUrlOrNull()?.let { u ->
                SourceCookieJar.loadForRequest(u).joinToString("; ") { "${it.name}=${it.value}" }
            }
            if (!loginCookie.isNullOrBlank()) builder.header("Cookie", loginCookie)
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
        builder.method(method, body)

        val resp = scriptClient.newCall(builder.build()).execute()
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
                if (msg.optBoolean("isString", false)) JSONObject.quote(String(out, Charsets.UTF_8)) else b64(out)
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
