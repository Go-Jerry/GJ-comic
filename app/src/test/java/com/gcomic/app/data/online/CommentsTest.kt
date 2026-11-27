package com.gcomic.app.data.online

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * 评论模块的纯 JVM 单元测试（不依赖 Android 运行时与联网）。
 *
 * 覆盖三块：
 * 1. 评论来源表：默认来源是再漫画且已接入，其余来源为占位（不可选）；
 * 2. 排序取值：与站点接口 `sortBy` 的真实取值一一对应（1=最新、2=最热）；
 * 3. 评论列表响应解析：id 列表决定顺序、回复链键取主评论、空内容丢弃、errno 非 0 抛错。
 */
class CommentsTest {

    private val source = ZaimanhuaSource()

    @Test
    fun defaultSourceIsZaimanhuaAndAvailable() {
        assertEquals("zaimanhua", Comments.DEFAULT_SOURCE)
        assertTrue(Comments.isAvailable(Comments.DEFAULT_SOURCE))
        assertEquals("再漫画", Comments.source(Comments.DEFAULT_SOURCE).name)
    }

    @Test
    fun loginHintTextIsAsSpecified() {
        assertEquals("点击登录发送评论", Comments.LOGIN_HINT)
    }

    @Test
    fun placeholderSourcesAreNotAvailable() {
        // 已接入的评论源：再漫画 / 哔咔漫画（网页版评论接口）/ 腾讯动漫 / 哔哩哔哩漫画；其余都是占位项，不可选
        val wired = setOf(Comments.DEFAULT_SOURCE, "picacomic", "tencent", "bilibili")
        val placeholders = Comments.sources.filter { it.id !in wired }
        assertTrue(placeholders.isNotEmpty())
        placeholders.forEach { assertFalse(it.name + " 不应被标记为已接入", it.available) }
        wired.forEach { assertTrue(it + " 应标记为已接入", Comments.isAvailable(it)) }
    }

    @Test
    fun unknownSourceFallsBackToDefault() {
        // 未知来源一律回退到默认来源，避免界面因脏参数崩溃
        assertEquals(Comments.DEFAULT_SOURCE, Comments.source("not-exist").id)
        // 未知来源没有真实评论接口，必须判为不可用
        assertFalse(Comments.isAvailable("not-exist"))
        assertTrue(Comments.isAvailable(Comments.DEFAULT_SOURCE))
    }

    @Test
    fun sortValuesMatchSiteApi() {
        assertEquals(1, CommentSort.LATEST.apiValue)
        assertEquals(2, CommentSort.HOTTEST.apiValue)
        assertEquals("最新", CommentSort.LATEST.label)
        assertEquals("最热", CommentSort.HOTTEST.label)
    }

    @Test
    fun parseCommentsKeepsServerOrder() {
        val raw = """
            {"errno":0,"data":{"total":2,
              "commentIdList":["22","11"],
              "commentList":{
                "11":{"id":11,"nickname":"甲","photo":"","content":"第一条","like_amount":3,
                      "reply_amount":1,"create_time":1700000000},
                "22":{"id":22,"nickname":" ","photo":"https://a/b.png","content":"第二条",
                      "like_amount":0,"reply_amount":0,"create_time":1700000100}}}}
        """.trimIndent()

        val page = source.parseCommentPage(raw)
        assertEquals(2, page.total)
        assertEquals(2, page.comments.size)
        assertEquals(22L, page.comments[0].id)
        assertEquals(11L, page.comments[1].id)
        // 昵称为空时兜底「匿名用户」
        assertEquals("匿名用户", page.comments[0].nickname)
        assertEquals("甲", page.comments[1].nickname)
        assertEquals(3, page.comments[1].likeCount)
    }

    @Test
    fun parseCommentsUsesHeadOfReplyChainKey() {
        // 子评论以「父id,子id」形式挂在 commentIdList 里，页面只展示主评论
        val raw = """
            {"errno":0,"data":{"total":1,
              "commentIdList":["7,8,9"],
              "commentList":{"7":{"id":7,"nickname":"乙","content":"主楼","reply_amount":2}}}}
        """.trimIndent()

        val page = source.parseCommentPage(raw)
        assertEquals(1, page.comments.size)
        assertEquals(7L, page.comments[0].id)
        assertEquals("主楼", page.comments[0].content)
    }

    @Test
    fun parseCommentsSkipsBlankContentAndMissingNode() {
        val raw = """
            {"errno":0,"data":{"total":3,
              "commentIdList":["1","2","3"],
              "commentList":{
                "1":{"id":1,"content":"   "},
                "3":{"id":3,"content":"有内容"}}}}
        """.trimIndent()

        val page = source.parseCommentPage(raw)
        assertEquals(1, page.comments.size)
        assertEquals(3L, page.comments[0].id)
    }

    @Test
    fun parseCommentsReturnsEmptyWhenDataMissing() {
        val page = source.parseCommentPage("""{"errno":0}""")
        assertEquals(0, page.total)
        assertTrue(page.comments.isEmpty())
        assertFalse(page.hasMore(0))
    }

    @Test
    fun parseCommentsThrowsOnSiteError() {
        try {
            source.parseCommentPage("""{"errno":99,"errmsg":"请先登录"}""")
            fail("errno 非 0 时应抛出可读异常")
        } catch (e: SourceException) {
            assertTrue(e.message.orEmpty().contains("99"))
        }
    }

    // ------------------------------------------------ 评论目标映射：书名归一化（跨图源读同名漫画评论）

    @Test
    fun normalizeTitleRemovesSpaces() {
        assertEquals("海贼王", Comments.normalizeTitle(" 海 贼 王 "))
        assertEquals("onepunchman", Comments.normalizeTitle("one punch man"))
    }

    @Test
    fun normalizeTitleDropsBracketSuffix() {
        assertEquals("sololeveling", Comments.normalizeTitle("Solo Leveling（我独自升级）"))
        assertEquals("海贼王", Comments.normalizeTitle("海贼王【连载】"))
        assertEquals("海贼王", Comments.normalizeTitle("海贼王(日漫)"))
    }

    @Test
    fun normalizeTitleHandlesFullWidthSpaceAndCase() {
        assertEquals("arcana", Comments.normalizeTitle("Arcana\u3000"))
    }

    @Test
    fun normalizeTitleKeepsDifferentTitlesApart() {
        assertFalse(
            Comments.normalizeTitle("海贼王") == Comments.normalizeTitle("海贼王外传")
        )
    }
}
