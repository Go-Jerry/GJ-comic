package com.gcomic.app.data.online

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 图源登录登记表的结构性单测（不依赖 Android Context，也不联网）：
 * 保证 [SourceLogin.specs] 的入口配置、备用入口、桌面 UA、唤起客户端与分流接口
 * 这些「登录链路能不能跑起来」的前提条件始终成立。
 */
class SourceLoginTest {

    @Test
    fun specs_idsAreUnique() {
        val ids = SourceLogin.specs.map { it.id }
        assertEquals(ids.size, ids.distinct().size)
    }

    @Test
    fun specs_allHaveLoginUrlAndMethodLabel() {
        SourceLogin.specs.forEach { spec ->
            assertTrue("${spec.id} 缺少登录地址", spec.loginUrl.startsWith("https://"))
            assertTrue("${spec.id} 缺少登录方式标签", spec.methodLabel.isNotBlank())
            assertTrue("${spec.id} 缺少 Cookie 域名", spec.cookieHosts.isNotEmpty())
        }
    }

    @Test
    fun entries_primaryFirstAndDistinct() {
        SourceLogin.specs.forEach { spec ->
            val entries = SourceLogin.entries(spec)
            assertTrue("${spec.id} 入口列表为空", entries.isNotEmpty())
            assertEquals("${spec.id} 主入口不在首位", spec.loginUrl.trim(), entries.first())
            assertEquals("${spec.id} 入口有重复", entries.size, entries.distinct().size)
        }
    }

    @Test
    fun desktopSources_haveFallbackEntry() {
        SourceLogin.specs.filter { it.desktopUa }.forEach { spec ->
            assertTrue("${spec.id} 用桌面 UA 却没有备用入口", spec.altUrls.isNotEmpty())
        }
    }

    @Test
    fun autoOpenLoginSources_areRegistered() {
        assertNotNull(SourceLogin.spec("baozimh"))
        assertNotNull(SourceLogin.spec("zaimanhua"))
        assertTrue(SourceLogin.spec("baozimh")!!.desktopUa)
    }

    @Test
    fun removedSources_haveNoLoginSpec() {
        // 2.5.5 起快看 / SF / 咪咕三个图源整体下线，登录入口配置必须一并移除，
        // 否则「图源管理」里仍会残留这三个源的登录卡片。
        assertNull(SourceLogin.spec("kuaikan"))
        assertNull(SourceLogin.spec("sfacg"))
        assertNull(SourceLogin.spec("migu"))
    }

    @Test
    fun picacomic_usesReachableEntryAndKnownLines() {
        val spec = SourceLogin.spec("picacomic")!!
        // 2026-11-09 实测：主域 picacomic.com 与镜像 pica.fanjugou17.top（CF 520）均不可用，
        // 主入口必须指向可直连的 picawang.com，并保留至少 2 条备用线路。
        assertTrue("哔咔主入口应为实测可用的 picawang.com", spec.loginUrl.contains("picawang.com"))
        assertTrue("哔咔需要备用线路", spec.altUrls.size >= 2)
        assertTrue("哔咔 Cookie 域名应包含 picawang.com", spec.cookieHosts.contains("picawang.com"))
    }

    @Test
    fun specs_matchDocumentedLoginSources() {
        // 现状（2026-11-27 移出快看 / SF 后核对 SourceLogin.specs）：App 内网页登录入口共登记 11 个来源（7 个原生 + 4 个脚本源）。
        // 腾讯动漫（ac.qq.com 图片地址为站点私有编码，阅读环节只能换源）不在本表内，
        // 登录页对未登记图源直接显示「该图源不需要登录」。新增 / 移除登录入口时须同步本集合与文档登录入口表。
        assertEquals(
            setOf(
                "baozimh", "picacomic", "gzhman", "zymk", "manhuaren", "zaimanhua",
                "bilibili", "venera_baihehui", "venera_manhuagui", "venera_mycomic", "venera_komiic"
            ),
            SourceLogin.specs.map { it.id }.toSet()
        )
    }

    @Test
    fun sourcesWithoutWebLoginEntry_resolveToNull() {
        // 腾讯动漫未登记登录规格：spec() 必须返回 null（登录页据此判定无需登录），
        // 不得抛异常，也不得回退成其它图源的登录配置。
        // 哔哩哔哩漫画自 v2.1.20 起已登记网页登录入口（通行证登录页），所以这里不再要求 null。
        assertNull(SourceLogin.spec("tencent"))
    }

    @Test
    fun cookieUrls_coversEveryLoginHost() {
        SourceLogin.specs.forEach { spec ->
            val urls = SourceLogin.cookieUrls(spec)
            spec.cookieHosts.filter { !it.endsWith("qq.com") }.forEach { host ->
                assertTrue("${spec.id} 缺少 $host 的 Cookie 读取地址", urls.any { it.contains(host) })
            }
        }
    }

    @Test
    fun formatLoginTime_isShortText() {
        val text = SourceLogin.formatLoginTime(1_700_000_000_000L)
        assertTrue("登录时间文案格式异常：$text", Regex("""\d{2}-\d{2} \d{2}:\d{2}""").matches(text))
    }
}
