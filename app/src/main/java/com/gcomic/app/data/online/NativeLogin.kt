package com.gcomic.app.data.online

import android.content.Context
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

    /** 图源 id → 原生登录能力；没有列出的图源请走 WebView 兜底 */
    val providers: List<Provider> = listOf(
        Provider(
            sourceId = "zaimanhua",
            accountLabel = "手机号 / 用户名",
            passwordLabel = "密码",
            methodLabel = "App 内账号密码直连",
            notice = "用再漫画自己的账号接口（account-api.zaimanhua.com/v1/login/passwd）在 App 内直接登录，" +
                "不打开网页。密码只在本机做一次 MD5 后提交，不保存、不上传。"
        ),
        Provider(
            sourceId = "venera_komiic",
            accountLabel = "注册邮箱",
            passwordLabel = "密码",
            methodLabel = "App 内账号密码直连",
            notice = "用 KOMIIC 自己的登录接口（komiic.com/api/login）在 App 内直接登录，不打开网页。" +
                "拿到的 token 直接写进脚本源存储，KOMIIC 脚本后续请求会自动带上。" +
                "若提示连不上，说明本机网络到 komiic.com 不通（需要代理）。"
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
