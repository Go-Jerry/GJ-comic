package com.gcomic.app.data.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 限流提示与本地缓存的纯逻辑测试。
 *
 * 这两块直接决定「用户点了检查更新会看到什么」：
 * - 限流文案必须带上「多久后能再试」，否则用户只会反复点；
 * - 缓存必须真的能过期，否则 30 分钟内的新版本会被旧缓存挡掉。
 */
class UpdateRateLimitTest {

    private val now = 1_700_000_000_000L // 固定时间点，避免依赖真实时钟

    @Test
    fun exhaustedLimitMentionsRecoveryTime() {
        // remaining=0，reset 在 10 分钟后
        val resetSeconds = (now + 10 * 60_000L) / 1000L
        val msg = rateLimitMessage(
            remaining = "0",
            resetEpochSeconds = resetSeconds.toString(),
            retryAfterSeconds = null,
            nowMillis = now
        )
        assertTrue(msg.contains("已用完"))
        assertTrue(msg.contains("10 分钟"))
    }

    @Test
    fun retryAfterTakesPrecedenceOverReset() {
        val resetSeconds = (now + 50 * 60_000L) / 1000L
        val msg = rateLimitMessage(
            remaining = "12",
            resetEpochSeconds = resetSeconds.toString(),
            retryAfterSeconds = "120", // 2 分钟
            nowMillis = now
        )
        assertTrue(msg.contains("过于频繁"))
        assertTrue(msg.contains("2 分钟"))
    }

    @Test
    fun missingHeadersFallsBackToGenericMessage() {
        val msg = rateLimitMessage(
            remaining = null,
            resetEpochSeconds = null,
            retryAfterSeconds = null,
            nowMillis = now
        )
        assertEquals("请求过于频繁（GitHub 限流），请稍后再试", msg)
    }

    @Test
    fun resetInThePastIsTreatedAsUnknown() {
        // reset 已经过去（时钟差/服务端提前重置），不应给出「负数分钟」
        val resetSeconds = (now - 5 * 60_000L) / 1000L
        val msg = rateLimitMessage(
            remaining = "0",
            resetEpochSeconds = resetSeconds.toString(),
            retryAfterSeconds = null,
            nowMillis = now
        )
        assertEquals("请求过于频繁（GitHub 限流），请稍后再试", msg)
    }

    @Test
    fun cacheFreshOnlyInsideTtl() {
        val ttl = LatestCache.TTL_MS
        assertFalse(isCacheFresh(0L, now, ttl))
        assertTrue(isCacheFresh(now - 1_000L, now, ttl))
        assertTrue(isCacheFresh(now - (ttl - 1_000L), now, ttl))
        // 刚好到期即视为过期，保证「30 分钟内不重复请求」边界清晰
        assertFalse(isCacheFresh(now - ttl, now, ttl))
        assertFalse(isCacheFresh(now - ttl - 1_000L, now, ttl))
    }

    @Test
    fun clockRollbackInvalidatesCache() {
        // 系统时间被调回过去，缓存时间比 now 还大，不能当成新鲜
        assertFalse(isCacheFresh(now + 60_000L, now, LatestCache.TTL_MS))
    }

    @Test
    fun cacheAgeTextIsHumanReadable() {
        assertEquals("本地无缓存", cacheAgeText(0L, now))
        assertEquals("刚刚检查过", cacheAgeText(now - 30_000L, now))
        assertEquals("5 分钟前检查过", cacheAgeText(now - 5 * 60_000L, now))
        assertEquals("2 小时前检查过", cacheAgeText(now - 2 * 60 * 60_000L, now))
    }

    @Test
    fun ttlIsThirtyMinutes() {
        assertEquals(30 * 60 * 1000L, LatestCache.TTL_MS)
    }
}
