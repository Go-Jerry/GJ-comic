package com.gcomic.app.data.online

import android.content.Context
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.security.MessageDigest

/**
 * 原生账号密码登录：在 App 内直接调站点的登录接口，全程不打开网页。
 *
 * 背景：过去所有需要登录的图源都靠 WebView 摆出站点登录页让用户手动操作，站点一改版、
 * 加 Cloudflare 防护或登录入口藏进弹窗，用户看到的就是「点了登录一直转圈 / 弹出的网页里
 * 根本没有登录框」。对**接口可确认**的站点，改成 App 内表单 + 直连接口：
 * 账号密码 → 请求登录接口 → 拿到 token / Cookie 落库 → 图源请求自动带上。
 *
 * 收录原则（2026-11-25 联网实测）：
 * - 只收录能确认「接口地址、请求字段、成功与失败响应语义」的站点；
 * - 失败响应必须能读出人话（如再漫画 `{"errno":2,"errmsg":"用户不存在"}`）才收录，
 *   否则用户遇到失败时只会看到「登录失败」，不如退回 WebView；
 * - 需要人机验证（部分站点的腾讯验证码）、扫码（G站 Turnstile、哔哩哔哩）、
 *   或站点把登录做成 SPA 内部弹窗且接口不可确认（哔咔网页版、MYCOMIC 的 Cloudflare）
 *   的站点不收录，继续走 WebView 兜底。
 *
 * 凭据处理：密码明文只存在于本次方法调用的内存里，提交后即丢弃；再漫画接口要求
 * MD5 口令，是在本机做一次 MD5 再发出去，不落盘、不写日志。
 */
object NativeLogin {

    /** 一个图源在 App 内登录所需的表单元信息 */
    data class Provider(
        /** 图源 id（与 [SourceLogin.spec] 的 id 一致） */
        val sourceId: String,
        /** 账号输入框标题 */
        val accountLabel: String,
        /** 密码输入框标题 */
        val passwordLabel: String,
        /** 卡片上给用户看的说明（登录走哪个接口、会不会打开网页） */
        val notice: String,
        /** 界面标签：登录方式 */
        val methodLabel: String,
    )

    /** 登录结果。[ok]=false 时 [message] 直接展示给用户 */
    data class Result(
        val ok: Boolean,
        val message: String,
        val account: String = "",
    )

    private const val UA_DESKTOP =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    /** 再漫画账号接口（与站点网页版相同的域） */
    private const val ZAIMANHUA_LOGIN = "https://account-api.zaimanhua.com/v1/login/passwd"

    /** KOMIIC 账号接口（venera 脚本 komiic.js 里用的同一个端点） */
    private const val KOMIIC_LOGIN = "https://komiic.com/api/login"

    /** 哔咔账号接口（venera 脚本 picacg.js 里的同一个端点，需要 api-key 与签名头） */
    private const val PICA_LOGIN = "https://picaapi.picacomic.com/auth/sign-in"
    private const val PICA_API_KEY = "C69BAF41DA5ABD1FFEDC6D2FEA56B"
    private const val PICA_SECRET =
        "~d}\$Q7\$eIni=V)9\\RK/P.RM4;9[7|@/CA}b~OW!3?EV`:<>M7pddUBL5n|0/*Cn"

    /** 图源 id → 原生登录能力；没有列出的图源请走 WebView 兜底 */
    val providers: List<Provider> = listOf(
        Provider(
            sourceId = "copymanga",
            accountLabel = "拷贝漫画账号",
            passwordLabel = "密码",
            methodLabel = "App 内账号密码直连",
            notice = "用拷贝漫画自己的账号接口（/api/v3/login）在 App 内直接登录，不打开网页。" +
                "密码按站点规则做一次 base64(密码-1729) 编码后提交，明文只在本次请求的内存里，不落盘、不写日志。" +
                "登录拿到的 token 会自动加到该图源所有接口请求的 authorization 头，登录后详情 / 章节接口不再被站方风控（code=210）拦截。" +
                "账号需先在拷贝漫画官方 App 或官网注册。"
        ),
        Provider(
            sourceId = "zaimanhua",
            accountLabel = "手机号 / 用户名",
            passwordLabel = "密码",
            methodLabel = "App 内账号密码直连",
            notice = "用再漫画自己的账号接口（account-api.zaimanhua.com/v1/login/passwd）在 App 内直接登录，" +
                "不打开网页。密码只在本机做一次 MD5 后提交；勾选「记住账号密码」时会加密保存在本机，仅用于登录态过期后自动重登。"
        ),
        Provider(
            sourceId = "venera_komiic",
            accountLabel = "注册邮箱",
            passwordLabel = "密码",
            methodLabel = "App 内账号密码直连",
            notice = "用 KOMIIC 自己的登录接口（komiic.com/api/login）在 App 内直接登录，不打开网页。" +
                "拿到的 token 直接写进脚本源存储，KOMIIC 脚本后续请求会自动带上。" +
                "若提示连不上，说明本机网络到 komiic.com 不通（需要代理）。"
        ),
        Provider(
            sourceId = "venera_picacg",
            accountLabel = "账号 / 邮箱",
            passwordLabel = "密码",
            methodLabel = "App 内账号密码直连",
            notice = "用哔咔自己的账号接口（picaapi.picacomic.com/auth/sign-in）在 App 内直接登录，不打开网页。" +
                "拿到的 token 直接写进脚本源存储，Picacg 脚本后续请求会自动带上。" +
                "该接口域在本机会被解析到不可达地址，App 已自动切到可用节点，不需要额外设置。"
        )
    )

    fun providerFor(sourceId: String): Provider? = providers.firstOrNull { it.sourceId == sourceId }

    /** 该图源是否支持 App 内直连登录 */
    fun supports(sourceId: String): Boolean = providerFor(sourceId) != null

    /**
     * 执行原生登录：成功后把票据写进登录态（[SourceLogin] 或脚本源存储），
     * 返回结果供界面提示。所有异常都转成可读文案，不向上抛。
     */
    suspend fun login(
        context: Context,
        sourceId: String,
        account: String,
        password: String
    ): Result {
        val acc = account.trim()
        if (acc.isEmpty() || password.isEmpty()) return Result(false, "账号和密码都要填")
        return when (sourceId) {
            "zaimanhua" -> loginZaimanhua(context, acc, password)
            "venera_komiic" -> loginKomiic(context, acc, password)
            "venera_picacg" -> loginPicacg(context, acc, password)
            "copymanga" -> loginCopymanga(context, acc, password)
            else -> Result(false, "该图源没有可用的直连接口，请改用网页登录")
        }
    }

    // ------------------------------------------------------------------ 再漫画
    /**
     * POST account-api.zaimanhua.com/v1/login/passwd
     * 表单 `username=<手机号或用户名>&passwd=<MD5(密码)>`
     * 成功 `{"errno":0,"data":{"user":{"token":"...","nickname":"..."}}}`
     * 失败 `{"errno":2,"errmsg":"用户不存在"}` / `{"errno":1,"errmsg":"参数错误"}`
     */
    private suspend fun loginZaimanhua(context: Context, account: String, password: String): Result {
        val headers = mapOf(
            "User-Agent" to UA_DESKTOP,
            "Referer" to "https://www.zaimanhua.com/",
            "Origin" to "https://www.zaimanhua.com",
            "Accept" to "application/json, text/plain, */*"
        )
        val body = runCatching {
            Http.postForm(
                ZAIMANHUA_LOGIN,
                mapOf("username" to account, "passwd" to md5(password)),
                headers
            )
        }.getOrElse { e ->
            return Result(false, "连不上再漫画登录接口：${e.message ?: "网络错误"}")
        }
        val json = runCatching { JSONObject(body) }.getOrNull()
            ?: return Result(false, "站点返回的不是可解析的登录结果，可能被网络拦截")
        val errno = json.optInt("errno", -1)
        if (errno != 0) {
            val msg = json.optString("errmsg").trim()
            // 2026-11-26 核对账号接口仍可用（用不存在账号探过，返回 errno=2「用户不存在」），
            // 因此失败原因按站点 errno 直接摊给用户，避免只看到一句「登录失败」猜不出来
            val hint = when (errno) {
                2 -> "（该手机号 / 用户名在再漫画没有注册账号，或号码填错了）"
                1 -> "（账号或密码格式不对：账号填手机号或用户名，密码区分大小写）"
                else -> ""
            }
            return Result(false, msg.ifEmpty { "站点拒绝了这次登录（errno=$errno）" } + hint)
        }
        val user = json.optJSONObject("data")?.optJSONObject("user")
        val token = user?.optString("token").orEmpty().trim()
        if (token.isEmpty()) return Result(false, "站点没有返回登录票据，请稍后重试")
        // 再漫画的常规接口走 Cookie，评论接口走 `Authorization: Bearer <Cookie 里的 token>`：
        // 把 token 以 Cookie 名 token 落库，两条链路都能用上，不需要图源代码各改一遍。
        val nickname = user?.optString("nickname").orEmpty().trim()
            .ifEmpty { user?.optString("username").orEmpty().trim() }
        SourceLogin.save(
            context = context,
            id = "zaimanhua",
            cookie = "token=$token",
            account = nickname,
            verified = true
        )
        return Result(true, "登录成功", account = nickname)
    }

    // ------------------------------------------------------------------ KOMIIC
    /**
     * POST komiic.com/api/login（JSON `{"email":..,"password":..}`）
     * 成功返回 `{"token":"..."}`；komiic.js 把这串 token 存在 `d_token` 里，
     * 之后每次请求带 `Authorization: Bearer <token>`。
     */
    private suspend fun loginKomiic(context: Context, account: String, password: String): Result {
        val headers = mapOf(
            "User-Agent" to UA_DESKTOP,
            "Referer" to "https://komiic.com/",
            "Origin" to "https://komiic.com",
            "Accept" to "application/json, text/plain, */*"
        )
        val payload = JSONObject().put("email", account).put("password", password).toString()
        val body = runCatching {
            Http.postJson(KOMIIC_LOGIN, payload, headers)
        }.getOrElse { e ->
            return Result(false, "连不上 komiic.com：${e.message ?: "网络错误"}（该站点在国内常被阻断，需代理）")
        }
        val json = runCatching { JSONObject(body) }.getOrNull()
            ?: return Result(false, "站点返回的不是可解析的登录结果，可能被网络拦截")
        val token = json.optString("token").trim()
            .ifEmpty { json.optJSONObject("data")?.optString("token").orEmpty().trim() }
        if (token.isEmpty()) {
            val msg = json.optString("message").trim()
                .ifEmpty { json.optString("error").trim() }
                .ifEmpty { json.optString("errmsg").trim() }
            return Result(false, msg.ifEmpty { "站点没有返回 token（账号或密码可能不对）" })
        }
        // 脚本里 ComicSource.key = "Komiic"，宿主按 `venera_src_<key>` + `d_<dataKey>` 存取
        val prefs = context.getSharedPreferences("venera_src_Komiic", Context.MODE_PRIVATE)
        prefs.edit().putString("d_token", JSONObject.quote(token)).apply()
        SourceLogin.save(
            context = context,
            id = "venera_komiic",
            cookie = "",
            account = account,
            verified = true
        )
        return Result(true, "登录成功", account = account)
    }

    // ------------------------------------------------------------------ 哔咔（Picacg）
    /**
     * POST picaapi.picacomic.com/auth/sign-in
     * JSON `{"email":..,"password":..}`，另需官方要求的 api-key / time / nonce / signature 头
     * 成功 `{"code":200,"message":"success","data":{"token":"..."}}`
     *
     * 该接口域在本机会被解析到不可达地址（TCP 443 超时），连通性由 [PicaDns] 兜底。
     * 拿到 token 后写进脚本源存储的 `d_token`，picacg.js 的 `this.isLogged` 与后续请求都会用上。
     */
    private suspend fun loginPicacg(context: Context, account: String, password: String): Result {
        val path = "auth/sign-in"
        val nonce = java.util.UUID.randomUUID().toString().replace("-", "")
        val time = (System.currentTimeMillis() / 1000).toString()
        val headers = mapOf(
            "api-key" to PICA_API_KEY,
            "accept" to "application/vnd.picacomic.com.v1+json",
            "app-channel" to "3",
            "authorization" to "",
            "time" to time,
            "nonce" to nonce,
            "app-version" to "2.2.1.3.3.4",
            "app-uuid" to "defaultUuid",
            "image-quality" to "original",
            "app-platform" to "android",
            "app-build-version" to "45",
            "Content-Type" to "application/json; charset=UTF-8",
            "user-agent" to "okhttp/3.8.1",
            "version" to "v1.5.4",
            "signature" to picaSignature(path, nonce, time, "POST"),
            "http_client" to "dart:io"
        )
        val payload = JSONObject().put("email", account).put("password", password).toString()
        val body = runCatching {
            Http.postJson(PICA_LOGIN, payload, headers)
        }.getOrElse { e ->
            val msg = e.message.orEmpty()
            return if (msg.contains("HTTP 4")) {
                Result(false, "账号或密码不对（哔咔接口返回 ${msg.replace("请求失败：", "")}）")
            } else {
                Result(false, "连不上哔咔登录接口：${msg.ifEmpty { "网络错误" }}")
            }
        }
        val json = runCatching { JSONObject(body) }.getOrNull()
            ?: return Result(false, "站点返回的不是可解析的登录结果，可能被网络拦截")
        val token = json.optJSONObject("data")?.optString("token").orEmpty().trim()
        if (token.isEmpty()) {
            val msg = json.optString("message").trim()
            return Result(false, msg.ifEmpty { "站点没有返回 token（账号或密码可能不对）" })
        }
        // 脚本里 ComicsSource.key = "picacg"，宿主按 `venera_src_<key>` + `d_<dataKey>` 存取；
        // 只落 token，不落明文密码
        context.getSharedPreferences("venera_src_picacg", Context.MODE_PRIVATE)
            .edit().putString("d_token", JSONObject.quote(token)).apply()
        SourceLogin.save(
            context = context,
            id = "venera_picacg",
            cookie = "",
            account = account,
            verified = true
        )
        return Result(true, "登录成功", account = account)
    }

    /** 哔咔签名：HMAC-SHA256(key=站点内置密钥, data=小写的 path+time+nonce+method+apiKey) */
    private fun picaSignature(path: String, nonce: String, time: String, method: String): String {
        val data = (path + time + nonce + method.uppercase() + PICA_API_KEY).lowercase()
        val mac = javax.crypto.Mac.getInstance("HmacSHA256")
        mac.init(javax.crypto.spec.SecretKeySpec(PICA_SECRET.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        val raw = mac.doFinal(data.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(raw.size * 2)
        for (b in raw) {
            val v = b.toInt() and 0xFF
            if (v < 0x10) sb.append('0')
            sb.append(Integer.toHexString(v))
        }
        return sb.toString()
    }

    // ------------------------------------------------------------------ 拷贝漫画
    /** 站方登录盐值：密码按 `base64(密码-1729)` 提交（与官方客户端一致） */
    private const val COPYMANGA_LOGIN_SALT = "1729"
    private const val COPYMANGA_LOGIN_TIMEOUT_MS = 15_000L
    private const val COPYMANGA_RISK_MESSAGE =
        "拷贝漫画站点风控（code=210）：该线路拒绝了这次登录，请稍后重试或换一条线路"

    /**
     * POST /api/v3/login（表单 `username=<账号>&password=<base64(密码-1729)>&salt=1729`）
     * 成功 `{"code":200,"results":{"token":"..."}}`；账号 / 风控异常时 `code` 非 200（风控为 210）。
     *
     * 拷贝漫画的接口域经常更换，这里按图源内置线路候选池逐个尝试：
     * 连不上或请求超时换下一条线路；能连上但被风控则记下原因继续找。
     * 成功拿到 token 后交给 [CopymangaAuth] 落库，图源的 authorization 头随即生效。
     */
    private suspend fun loginCopymanga(context: Context, account: String, password: String): Result {
        val source = CopymangaSource()
        val headers = source.loginHeaders()
        val encoded = base64("$password-$COPYMANGA_LOGIN_SALT")
        val form = mapOf(
            "username" to account,
            "password" to encoded,
            "salt" to COPYMANGA_LOGIN_SALT
        )
        var lastError = ""
        for (host in source.apiHosts()) {
            val text: String? = try {
                withTimeoutOrNull(COPYMANGA_LOGIN_TIMEOUT_MS) {
                    Http.postForm("$host/api/v3/login", form, headers)
                }
            } catch (e: Exception) {
                val msg = e.message.orEmpty()
                lastError = when {
                    msg.contains("HTTP 210") -> COPYMANGA_RISK_MESSAGE
                    msg.contains("HTTP 403") -> "拷贝漫画登录接口拒绝了本次请求（HTTP 403）：多为站点风控 / 限流，请换网络（切流量或换 IP）后重试"
                    msg.contains("HTTP 4") -> "站点拒绝了这次登录（${msg.replace("请求失败：", "")}）"
                    else -> "连不上拷贝漫画登录接口：${msg.ifEmpty { "网络错误" }}"
                }
                null
            }
            if (text.isNullOrBlank()) {
                if (lastError.isBlank()) lastError = "拷贝漫画登录接口超时"
                continue
            }
            val json = runCatching { JSONObject(text) }.getOrNull()
            if (json == null) {
                lastError = "站点返回的不是可解析的登录结果，可能被网络拦截"
                continue
            }
            val code = json.optInt("code", -1)
            android.util.Log.d("CopymangaDbg", "login host=$host code=$code")
            if (code == 210) {
                lastError = COPYMANGA_RISK_MESSAGE
                continue
            }
            if (code != 200) {
                val msg = json.optString("message").trim()
                    .ifEmpty { json.optString("msg").trim() }
                    .ifEmpty { "站点拒绝了这次登录（code=$code）" }
                return Result(false, "$msg（拷贝漫画账号需先在官方 App 或官网注册）")
            }
            val results = json.optJSONObject("results")
            val token = results?.optString("token").orEmpty().trim()
            if (token.isEmpty()) return Result(false, "站点没有返回登录票据，请稍后重试")
            CopymangaAuth.save(context, token, account)
            val nickname = results?.optJSONObject("user")?.optString("nickname").orEmpty().trim()
            val shown = nickname.ifEmpty { account }
            SourceLogin.save(context, id = "copymanga", cookie = "", account = shown, verified = true)
            return Result(true, "登录成功，接口鉴权头已自动生效", account = shown)
        }
        return Result(false, lastError.ifBlank { "拷贝漫画所有线路都连不上，请检查网络后重试" })
    }

    /** 标准 base64（无换行），拷贝漫画密码编码用 */
    private fun base64(text: String): String =
        android.util.Base64.encodeToString(text.toByteArray(Charsets.UTF_8), android.util.Base64.NO_WRAP)

    private fun md5(text: String): String {
        val digest = MessageDigest.getInstance("MD5").digest(text.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(digest.size * 2)
        for (b in digest) {
            val v = b.toInt() and 0xFF
            if (v < 0x10) sb.append('0')
            sb.append(Integer.toHexString(v))
        }
        return sb.toString()
    }
}
