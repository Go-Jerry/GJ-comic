package com.gcomic.app.data.online

import android.content.Context

/**
 * 拷贝漫画账号登录态（token）的本地存储。
 *
 * 拷贝漫画的接口鉴权不在 Cookie 里，而在请求头 `authorization: Token <token>`
 * （未登录时官方客户端发的是占位值 `Token`）。因此登录票据单独落一份，
 * 由 [CopymangaSource.buildHeaders] 每次请求动态读取：登录 / 退出登录后无需重启应用即可生效。
 *
 * 只落 token 与账号名，不落明文密码。
 */
object CopymangaAuth {
    private const val PREFS = "copymanga_auth"
    private const val KEY_TOKEN = "token"
    private const val KEY_ACCOUNT = "account"
    private const val KEY_TIME = "time"

    /** 进程内缓存，避免每个接口请求都读一次 SharedPreferences */
    @Volatile private var cachedToken: String = ""
    @Volatile private var cachedAccount: String = ""
    @Volatile private var loaded: Boolean = false

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** 当前登录票据；未登录返回空串 */
    fun token(): String {
        if (loaded) return cachedToken
        val context = Http.appContextOrNull() ?: return cachedToken
        val p = prefs(context)
        cachedToken = runCatching { p.getString(KEY_TOKEN, "").orEmpty() }.getOrDefault("")
        cachedAccount = runCatching { p.getString(KEY_ACCOUNT, "").orEmpty() }.getOrDefault("")
        loaded = true
        return cachedToken
    }

    fun hasToken(): Boolean = token().isNotBlank()

    /** 登录账号名（昵称或用户填的账号），仅用于界面展示 */
    fun account(): String {
        token()
        return cachedAccount
    }

    /** authorization 头的值：有票据时为 `Token <token>`，无票据时沿用官方客户端的占位值 */
    fun authorization(): String {
        val value = token().trim()
        return if (value.isEmpty()) "Token" else "Token $value"
    }

    /** 保存登录票据（不落明文密码）；token 为空视为无效，直接忽略 */
    fun save(context: Context, token: String, account: String = "") {
        val value = token.trim()
        if (value.isEmpty()) return
        val name = account.trim()
        prefs(context).edit()
            .putString(KEY_TOKEN, value)
            .putString(KEY_ACCOUNT, name)
            .putLong(KEY_TIME, System.currentTimeMillis())
            .apply()
        cachedToken = value
        cachedAccount = name
        loaded = true
        android.util.Log.d("CopymangaDbg", "token saved, len=${value.length}")
    }

    /** 退出登录：清掉本地票据，之后接口回到未登录状态 */
    fun clear(context: Context?) {
        cachedToken = ""
        cachedAccount = ""
        loaded = true
        val ctx = context ?: Http.appContextOrNull() ?: return
        runCatching { prefs(ctx).edit().clear().apply() }
        android.util.Log.d("CopymangaDbg", "token cleared")
    }
}
