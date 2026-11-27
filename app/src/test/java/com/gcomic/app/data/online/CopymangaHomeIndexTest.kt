package com.gcomic.app.data.online

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 拷贝漫画官方主页（homeIndex）解析规则测试（1.5.0）。
 *
 * 覆盖：横幅只取 type==1、5 个分区标题与顺序、专题不可点击、动画（cartoon）与广告位分区被跳过、
 * 空 / 异常响应返回空列表（供上层回退列表接口方案）。
 *
 * 方法名保持纯 ASCII：JUnit 生成的 XML 报告对非 ASCII 方法名处理不稳，会导致报告乱码。
 */
class CopymangaHomeIndexTest {

    private fun comicJson(name: String, pathWord: String, author: String = "") = """
        {
          "name": "$name",
          "path_word": "$pathWord",
          "cover": "https://sn.mangafunb.fun/c/$pathWord.jpg.328x422.jpg",
          "author": [{"name": "$author", "path_word": "a"}],
          "theme": []
        }
    """.trimIndent()

    /** 官方主页实测结构（精简版）：含外链 / 动画横幅与 cartoon 分区，验证过滤规则 */
    private fun homeIndexJson() = """
        {
          "code": 200,
          "results": {
            "banners": [
              {"type": 3, "cover": "https://s3.mangafunb.fun/recommend/ad.jpg", "brief": "下载新版APP", "comic": null},
              {"type": 1, "cover": "https://s3.mangafunb.fun/recommend/b.jpg", "brief": "横幅文案一", "comic": ${comicJson("横幅漫画一", "bannerone")}},
              {"type": 5, "cover": "https://s3.mangafunb.fun/recommend/c.jpg", "brief": "动画横幅", "comic": ${comicJson("动画", "cartoon1")}},
              {"type": 1, "cover": "https://s3.mangafunb.fun/recommend/d.jpg", "brief": "横幅文案二", "comic": ${comicJson("横幅漫画二", "bannertwo")}}
            ],
            "topics": {
              "list": [
                {"title": "专题一", "cover": "https://s3.mangafunb.fun/topic/a.jpg.200x80.jpg", "type": 1, "path_word": "topic1"},
                {"title": "专题二", "cover": "https://s3.mangafunb.fun/topic/b.jpg.200x80.jpg", "type": 1, "path_word": "topic2"}
              ],
              "total": 2, "limit": 4, "offset": 0
            },
            "recComics": {
              "list": [
                {"type": 1, "comic": ${comicJson("推荐漫画", "reccomic", "作者甲")}}
              ],
              "total": 1816, "limit": 6, "offset": 0
            },
            "recCartoons": {
              "list": [{"type": 1, "comic": ${comicJson("推荐动画", "reccartoon")}}],
              "total": 9, "limit": 6, "offset": 0
            },
            "rankWeeklyFreeComics": {
              "list": [
                {"sort": 1, "comic": ${comicJson("排行第一", "rankone", "作者乙")}},
                {"sort": 2, "comic": ${comicJson("排行第二", "ranktwo")}}
              ],
              "total": 60, "limit": 6, "offset": 0
            },
            "rankWeeklyChargeComics": {
              "list": [{"sort": 1, "comic": ${comicJson("收费排行", "rankcharge")}}],
              "total": 60, "limit": 6, "offset": 0
            },
            "updateWeeklyFreeComics": {
              "list": [
                {"name": "第57话", "datetime_created": "2026-11-05 16:16:07", "comic": ${comicJson("更新漫画", "updateone")}}
              ],
              "total": 60, "limit": 6, "offset": 0
            },
            "updateWeeklyChargeCartoons": {
              "list": [{"name": "动画更新", "comic": ${comicJson("收费动画", "updatecartoon")}}],
              "total": 60, "limit": 6, "offset": 0
            },
            "openOrders": [{"title": "活动位"}]
          }
        }
    """.trimIndent()

    /** 横幅只保留 type==1（外链、动画横幅不进精选位） */
    @Test
    fun bannerKeepsOnlyComicType() {
        val banner = CopymangaHomeIndex.parse(JSONObject(homeIndexJson())).first()
        assertEquals("精选推荐", banner.title)
        assertEquals(RecommendStyle.BANNER, banner.style)
        assertEquals(listOf("bannerone", "bannertwo"), banner.items.map { it.id })
        assertEquals(listOf("横幅漫画一", "横幅漫画二"), banner.items.map { it.title })
        // 文案取官方运营 brief
        assertEquals("横幅文案一", banner.items.first().subtitle)
    }

    /** 5 个分区的标题、顺序与展示样式与官方主页一致 */
    @Test
    fun sectionsFollowOfficialOrder() {
        val sections = CopymangaHomeIndex.parse(JSONObject(homeIndexJson()))
        assertEquals(5, sections.size)
        assertEquals(listOf("精选推荐", "专题", "漫画推荐", "本周排行", "最近更新"), sections.map { it.title })
        assertEquals(
            listOf(
                RecommendStyle.BANNER,
                RecommendStyle.STRIP,
                RecommendStyle.VERTICAL,
                RecommendStyle.VERTICAL,
                RecommendStyle.VERTICAL
            ),
            sections.map { it.style }
        )
        // 官方主页运营位分区都不支持「换一批」
        assertTrue(sections.none { it.swappable })
    }

    /** 专题无落地页：条目标记不可点击；其余分区条目可点击 */
    @Test
    fun topicItemsAreNotClickable() {
        val sections = CopymangaHomeIndex.parse(JSONObject(homeIndexJson()))
        val topic = sections.first { it.title == "专题" }
        assertTrue(topic.items.isNotEmpty())
        assertTrue(topic.items.none { it.clickable })
        val others = sections.filter { it.title != "专题" }
        assertTrue(others.all { section -> section.items.all { it.clickable } })
    }

    /** 动画（cartoon）分区与活动广告位一律跳过，不生成无落地页的分区 */
    @Test
    fun cartoonAndOrderSectionsSkipped() {
        val sections = CopymangaHomeIndex.parse(JSONObject(homeIndexJson()))
        val ids = sections.flatMap { section -> section.items.map { it.id } }
        assertFalse(ids.contains("reccartoon"))
        assertFalse(ids.contains("rankcharge"))
        assertFalse(ids.contains("updatecartoon"))
        assertFalse(ids.contains("cartoon1"))
        assertFalse(sections.any { it.title.contains("动画") })
    }

    /** 副标题取官方真实字段：推荐取作者、排行带位次、更新取章节名 */
    @Test
    fun subtitlesUseOfficialFields() {
        val sections = CopymangaHomeIndex.parse(JSONObject(homeIndexJson())).associateBy { it.title }
        assertEquals("作者甲", sections.getValue("漫画推荐").items.first().subtitle)
        assertEquals("TOP1 · 作者乙", sections.getValue("本周排行").items.first().subtitle)
        // 无作者时只留位次，不拼接空串
        assertEquals("TOP2", sections.getValue("本周排行").items[1].subtitle)
        assertEquals("第57话", sections.getValue("最近更新").items.first().subtitle)
    }

    /** 空对象 / 只有 code / null 一律返回空列表，由上层回退列表接口方案 */
    @Test
    fun brokenJsonReturnsEmptyList() {
        assertTrue(CopymangaHomeIndex.parse(null).isEmpty())
        assertTrue(CopymangaHomeIndex.parse(JSONObject("{}")).isEmpty())
        assertTrue(CopymangaHomeIndex.parse(JSONObject("""{"code":200}""")).isEmpty())
        assertTrue(CopymangaHomeIndex.parse(JSONObject("""{"code":200,"results":{}}""")).isEmpty())
    }
}
