package com.gcomic.app.data

import com.gcomic.app.data.online.FilterQuery
import com.gcomic.app.data.online.OnlineComic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 在线数据模型的纯 JVM 单元测试（收藏去重键、连载状态归一化、筛选条件判空） */
class OnlineModelsTest {

    @Test
    fun key_isSourceIdPlusPathWord() {
        val comic = OnlineComic(sourceId = "zaimanhua", pathWord = "comic_py_abc", title = "标题")
        assertEquals("zaimanhua:comic_py_abc", comic.key)
    }

    @Test
    fun key_differsAcrossSourcesWithSamePathWord() {
        val a = OnlineComic(sourceId = "zaimanhua", pathWord = "abc", title = "标题")
        val b = OnlineComic(sourceId = "copymanga", pathWord = "abc", title = "标题")
        assertFalse("同一 pathWord 在不同图源下必须是两个身份", a.key == b.key)
    }

    @Test
    fun statusLabel_normalizesToTwoValues() {
        assertEquals("已完结", comic("已完结").statusLabel)
        assertEquals("已完结", comic("完结").statusLabel)
        assertEquals("已完结", comic("1").statusLabel)
        assertEquals("连载中", comic("连载中").statusLabel)
        assertEquals("连载中", comic("连载").statusLabel)
        assertEquals("连载中", comic("2").statusLabel)
        assertEquals("连载中", comic("").statusLabel)
        assertEquals("连载中", comic("   ").statusLabel)
        assertEquals("已完结", comic(" 已完结 ").statusLabel)
    }

    @Test
    fun filterQuery_isEmptyOnlyWhenAllDimensionsUnset() {
        assertTrue(FilterQuery().isEmpty)
        assertFalse(FilterQuery(theme = 1).isEmpty)
        assertFalse(FilterQuery(zone = 2).isEmpty)
        assertFalse(FilterQuery(status = 1).isEmpty)
        assertFalse(FilterQuery(cate = 3).isEmpty)
        assertFalse(FilterQuery(extra = 1).isEmpty)
    }

    private fun comic(status: String) =
        OnlineComic(sourceId = "zaimanhua", pathWord = "abc", title = "标题", status = status)
}
