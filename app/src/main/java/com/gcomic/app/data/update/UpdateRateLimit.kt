package com.gcomic.app.data.update

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * GitHub 限流与本地缓存的纯逻辑（不依赖 Android / 网络，便于单元测试）。
 *
 * GitHub REST API 限流约定：
 * - 未认证请求 60 次/小时，带 token 5000 次/小时；
 * - 超限返回 403（老接口也偶见 429），响应头给出
 *   `X-RateLimit-Remaining`（剩余次数）与 `X-RateLimit-Reset`（重置时间，UTC 秒级时间戳）；
 * - 部分场景会给 `Retry-After`（秒）。
 *
 * 这里把这些头翻译成用户能看懂的提示，避免只弹一句「请求过于频繁」让用户无从下手。
 */
internal fun rateLimitMessage(
    remaining: String?,
    resetEpochSeconds: String?,
    retryAfterSeconds: String?,
    nowMillis: Long
): String {
    val resetAtMillis = resetEpochSeconds?.trim()?.toLongOrNull()?.takeIf { it > 0L }?.times(1000L)
    val retryAfterMillis = retryAfterSeconds?.trim()?.toLongOrNull()?.takeIf { it > 0L }?.times(1000L)

    // 等到什么时候可以再试：优先 Retry-After，其次 X-RateLimit-Reset
    val waitUntilMillis = retryAfterMillis?.let { nowMillis + it } ?: resetAtMillis
    val waitMs = waitUntilMillis?.minus(nowMillis)?.takeIf { it > 0L }

    val exhausted = remaining?.trim()?.toIntOrNull()?.let { it <= 0 } ?: (resetAtMillis != null)

    if (waitMs == null) {
        return "请求过于频繁（GitHub 限流），请稍后再试"
    }

    val minutes = ((waitMs + 59_999L) / 60_000L).coerceAtLeast(1L)
    val clock = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(nowMillis + waitMs))

    return if (exhausted) {
        "GitHub API 调用次数已用完（未登录 60 次/小时，配置 Token 后 5000 次/小时），" +
            "约 $minutes 分钟后的 $clock 恢复，请稍后再试"
    } else {
        "请求过于频繁（GitHub 限流），约 $minutes 分钟后的 $clock 可重试"
    }
}

/** 缓存是否仍在有效期内；缓存时间非法（<=0）或系统时间回拨一律视为过期 */
internal fun isCacheFresh(cachedAtMillis: Long, nowMillis: Long, ttlMillis: Long): Boolean {
    if (cachedAtMillis <= 0L) return false
    val age = nowMillis - cachedAtMillis
    return age >= 0L && age < ttlMillis
}

/** 把剩余有效时间转成「X 分钟前」这类可读文案，用于「关于」页展示缓存新鲜度 */
internal fun cacheAgeText(cachedAtMillis: Long, nowMillis: Long): String {
    if (cachedAtMillis <= 0L) return "本地无缓存"
    val ageMs = (nowMillis - cachedAtMillis).coerceAtLeast(0L)
    val minutes = ageMs / 60_000L
    return when {
        minutes < 1L -> "刚刚检查过"
        minutes < 60L -> "$minutes 分钟前检查过"
        else -> "${minutes / 60L} 小时前检查过"
    }
}
