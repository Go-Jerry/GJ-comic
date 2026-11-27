package com.gcomic.app.data.update

import android.content.Context

/**
 * releases/latest 结果的本地缓存。
 *
 * 目的：GitHub 未认证请求只有 60 次/小时，而「关于」页被反复点开、重进 App 都可能触发检查，
 * 30 分钟内若已有结果就直接复用，不重复打网络。手动检查会强制绕过缓存（forceRefresh），
 * 用户主动要看最新版本时不该被缓存挡住。
 *
 * 只缓存「成功拿到的原始 JSON」，失败不缓存，避免把一次网络抖动固化 30 分钟。
 */
internal object LatestCache {

    private const val PREF = "gj_update_cache"
    private const val KEY_BODY = "latest_body"
    private const val KEY_AT = "latest_at"

    /** 缓存有效期：30 分钟 */
    const val TTL_MS = 30 * 60 * 1000L

    private fun sp(context: Context) =
        context.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    /** 上次成功拉取的时间戳（0 表示没有缓存） */
    fun cachedAt(context: Context): Long = sp(context).getLong(KEY_AT, 0L)

    /** 取缓存 body；过期/缺失返回 null */
    fun freshBody(context: Context, now: Long = System.currentTimeMillis()): String? {
        val p = sp(context)
        val at = p.getLong(KEY_AT, 0L)
        if (!isCacheFresh(at, now, TTL_MS)) return null
        val body = p.getString(KEY_BODY, "").orEmpty()
        return body.ifBlank { null }
    }

    fun write(context: Context, body: String, at: Long = System.currentTimeMillis()) {
        if (body.isBlank()) return
        sp(context).edit()
            .putString(KEY_BODY, body)
            .putLong(KEY_AT, at)
            .apply()
    }

    fun clear(context: Context) {
        sp(context).edit().remove(KEY_BODY).remove(KEY_AT).apply()
    }
}
