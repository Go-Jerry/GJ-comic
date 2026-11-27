package com.gcomic.app.data.online

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 拷贝漫画线路探测判据 / network2 节点解析 / 图床域名匹配测试（2.2.1）。
 *
 * 用例报文全部取自 2026-11-24 本机实测响应，覆盖「图源不可用」的根因：
 * - api.copy202602.com：code=200 但 results.total=0、list 为空（空库线路）→ 不得判为可用；
 * - api.copy202601.com / api.copy5000.com：列表有数据，但详情 /comic2 返回 results=null；
 * - api.copy4000.com：code=210 要求升级客户端；
 * - mapi.fgjfghkk.club：返回纯文本 error；
 * - api.manga2026.xyz：列表 + 详情均返回真实数据（唯一全通线路）。
 *
 * 方法名保持纯 ASCII：JUnit 生成的 XML 报告对非 ASCII 方法名处理不稳。
 */
class CopymangaSourceTest {

    /** 实测：api.manga2026.xyz 列表接口（total 约 12.4 万，首条带 path_word） */
    private fun listPayloadWithData() = """
        {"code":200,"message":"请求成功","results":{"total":124085,"list":[
          {"name":"魔都精兵的奴隸","path_word":"modujingbingdenuli","cover":"https://sm.mangafunb.fun/c/x.jpg"},
          {"name":"其它","path_word":"other","cover":"https://sm.mangafunb.fun/c/y.jpg"}
        ],"limit":1,"offset":0}}
    """.trimIndent()

    /** 实测：api.copy202602.com 列表接口（空库） */
    private fun listPayloadEmptyLibrary() =
        """{"code":200,"message":"请求成功","results":{"total":0,"list":[],"limit":1,"offset":0}}"""

    /** 实测：api.copy4000.com 详情接口（旧协议被拒） */
    private fun needUpgradePayload() =
        """{"code": 210, "message": "請升級到最新的APP(3.0.0)進行使用(官網地址 https://www.copy4000.com/download)!", "results": null}"""

    @Test
    fun listPayloadWithDataIsAvailable() {
        val check = copymangaCheckListPayload(listPayloadWithData())
        assertEquals(CopymangaLineState.AVAILABLE, check.state)
        assertEquals("modujingbingdenuli", check.probePathWord)
    }

    @Test
    fun emptyLibraryPayloadIsNotAvailable() {
        val check = copymangaCheckListPayload(listPayloadEmptyLibrary())
        assertEquals(CopymangaLineState.EMPTY_DATA, check.state)
        assertTrue(check.reason.contains("没有漫画数据"))
    }

    @Test
    fun code210MeansNeedUpgrade() {
        val check = copymangaCheckListPayload(needUpgradePayload())
        assertEquals(CopymangaLineState.NEED_UPGRADE, check.state)
        assertTrue(check.reason.contains("210"))
    }

    @Test
    fun plainErrorTextIsNotDataPage() {
        val check = copymangaCheckListPayload("error")
        assertEquals(CopymangaLineState.NOT_DATA, check.state)
    }

    @Test
    fun maintenanceHtmlIsMaintenance() {
        val check = copymangaCheckListPayload("<!DOCTYPE html><html><body>服務器升級中</body></html>")
        assertEquals(CopymangaLineState.MAINTENANCE, check.state)
        assertTrue(copymangaLooksLikeMaintenance("站点维护：搬遷伺服器"))
    }

    @Test
    fun non200CodeIsBadCode() {
        val check = copymangaCheckListPayload("""{"code":500,"message":"error","results":null}""")
        assertEquals(CopymangaLineState.BAD_CODE, check.state)
        assertTrue(check.reason.contains("500"))
    }

    @Test
    fun detailWithoutResultsIsUnusable() {
        // 实测：api.copy202601.com / api.copy5000.com / mapi.hotmangasg.com 均返回该形态
        assertFalse(copymangaDetailUsable("""{"code":200,"message":"请求成功","results":null}"""))
        assertFalse(copymangaDetailUsable(needUpgradePayload()))
        assertFalse(copymangaDetailUsable("error"))
    }

    @Test
    fun detailWithComicIsUsable() {
        val text = """
            {"code":200,"message":"请求成功","results":{"is_lock":false,"is_login":false,
             "comic":{"uuid":"155edbf2-10a4-11e9-828f-00163e0ca5bd","name":"魔都精兵的奴隸","path_word":"modujingbingdenuli"}}}
        """.trimIndent()
        assertTrue(copymangaDetailUsable(text))
    }

    @Test
    fun network2NodePoolsAreFullyExpanded() {
        // 实测报文：results.api 为二维「线路池」，组内全部域名都要取出（旧实现只取每组第一个）
        val text = """
            {"code":200,"message":"请求成功","results":{"static":"s3.mangafunb.fun","image":"",
             "share":["www.manga2026.xyz"],"api":[
               ["mapi.hotmangasg.com","mapi.hotmangasd.com","mapi.hotmangasf.com"],
               ["mapi.elfgjfghkk.club","mapi.fgjfghkkcenter.club","mapi.fgjfghkk.club"]]}}
        """.trimIndent()
        val nodes = copymangaParseNodeDomains(text)
        assertEquals(6, nodes.size)
        assertEquals("https://mapi.hotmangasg.com", nodes[0])
        assertEquals("https://mapi.hotmangasf.com", nodes[2])
        assertEquals("https://mapi.fgjfghkk.club", nodes[5])
    }

    @Test
    fun networkFlatNodeArrayIsSupported() {
        // 实测 /api/v3/system/network 为一维数组
        val text = """{"code":200,"results":{"api":["mapi.mangafuna.online","mapi.mangafuna.site","mapi.fgjfghkk.club"]}}"""
        val nodes = copymangaParseNodeDomains(text)
        assertEquals(listOf(
            "https://mapi.mangafuna.online",
            "https://mapi.mangafuna.site",
            "https://mapi.fgjfghkk.club"
        ), nodes)
    }

    @Test
    fun networkNodesAreNormalizedAndDeduplicated() {
        val text = """{"code":200,"results":{"api":[["https://api.copy202601.com/","api.copy202601.com"],[{"host":"api.copy5000.com"}]]}}"""
        val nodes = copymangaParseNodeDomains(text)
        assertEquals(listOf("https://api.copy202601.com", "https://api.copy5000.com"), nodes)
    }

    @Test
    fun networkInvalidPayloadReturnsEmpty() {
        assertEquals(emptyList<String>(), copymangaParseNodeDomains("error"))
        assertEquals(emptyList<String>(), copymangaParseNodeDomains("""{"code":210,"results":null}"""))
        assertEquals(emptyList<String>(), copymangaParseNodeDomains("""{"code":200,"results":{}}"""))
    }

    @Test
    fun chapterImageHostsAreMatched() {
        val source = CopymangaSource()
        // 实测章节图床：sm.mangafunb.fun；network2 下发的 static：s3.mangafunb.fun
        assertTrue(source.matchesImageHost("https://sm.mangafunb.fun/m/modujingbingdenuli/05be9/1647393477720001.jpg.h1500x.webp"))
        assertTrue(source.matchesImageHost("https://sn.mangafunb.fun/c/x.jpg.328x422.jpg"))
        assertTrue(source.matchesImageHost("https://s3.mangafunb.fun/m/x.jpg"))
        // 搬迁后新家族域名同样要带拷贝的 UA / Referer
        assertTrue(source.matchesImageHost("https://www.copy5000.com/c/x.jpg"))
        assertTrue(source.matchesImageHost("https://api.copy202601.com/c/x.jpg"))
        // 无关图床不得命中，避免把拷贝的 Referer 发给第三方
        assertFalse(source.matchesImageHost("https://cdn.example.com/a.jpg"))
        assertFalse(source.matchesImageHost("https://i0.hdslb.com/bfs/x.jpg"))
    }
}
