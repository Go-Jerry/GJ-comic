package com.gcomic.app.data.online

import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/**
 * 图源注册表（[Sources]）与图源契约的纯 JVM 单元测试。
 *
 * 覆盖范围仅限不依赖 Android 运行时与联网的逻辑：条目唯一性、id 路由、
 * 图片请求头按域名分发、「待实现」条目绝不返回伪造数据等。
 * 真机回归、联网实测不在本测试范围内（见未完成工作项清单 C3 / C2）。
 */
class SourcesRegistryTest {

    /** 仅用于验证注册表路由的测试替身（带独立图片域名与请求头） */
    private class FakeSource(
        override val id: String,
        override val name: String,
        private val host: String
    ) : ComicSource {
        override val imageHeaders: Map<String, String> = mapOf("Referer" to "https://$host/")

        override fun matchesImageHost(url: String): Boolean = url.contains(host, true)

        override suspend fun search(keyword: String, offset: Int): List<OnlineComic> = emptyList()

        override suspend fun detail(pathWord: String): OnlineComicDetail =
            OnlineComicDetail(OnlineComic(id, pathWord, ""), emptyList())

        override suspend fun chapters(comic: OnlineComic, group: OnlineGroup): List<OnlineChapter> =
            emptyList()

        override suspend fun pages(chapter: OnlineChapter): ChapterPages = ChapterPages(emptyList())
    }

    @Before
    fun setUp() {
        // 注册表是全局单例，用例前后都清空导入 / 扩展条目，避免用例间串味
        Sources.registerImported(emptyList())
        Sources.registerExternal(emptyList())
    }

    @After
    fun tearDown() {
        Sources.registerImported(emptyList())
        Sources.registerExternal(emptyList())
    }

    @Test
    fun builtIn_idsAreUniqueAndNameNotBlank() {
        val ids = Sources.builtIn.map { it.id }
        assertTrue("内置图源不应为空", ids.isNotEmpty())
        assertTrue("内置图源 id 不应为空串", ids.none { it.isBlank() })
        assertEquals("内置图源 id 必须唯一", ids.size, ids.toSet().size)
        assertTrue("内置图源显示名不应为空串", Sources.builtIn.none { it.name.isBlank() })
    }

    @Test
    fun byId_resolvesEveryBuiltInSource() {
        Sources.builtIn.forEach { src ->
            assertEquals("byId 应能取回同 id 的图源", src.id, Sources.byId(src.id)?.id)
        }
    }

    @Test
    fun byId_returnsNullForUnknownId() {
        assertNull("不存在的 id 必须返回 null，不得臆造条目", Sources.byId("no_such_source_id"))
    }

    @Test
    fun defaultSource_isFirstBuiltInWhenNothingImported() {
        assertEquals(Sources.builtIn.first().id, Sources.default.id)
    }

    @Test
    fun registerImported_isVisibleInAllAndResolvable() {
        val imported = FakeSource("unit_imported", "测试导入源", "unit-test-cdn.example")
        Sources.registerImported(listOf(imported))

        assertEquals("导入源应进入 all", 1, Sources.all.count { it.id == imported.id })
        assertEquals("导入源应可按 id 解析", imported.id, Sources.byId(imported.id)?.id)
    }

    @Test
    fun registerExternal_isVisibleInAllAndMarkedPending() {
        val ext = RepoExtensionSource(
            id = "eu.kanade.tachiyomi.extension.zh.test",
            name = "测试扩展",
            repoId = "https://example.com/index.min.json",
            repoName = "测试仓库",
            pkg = "eu.kanade.tachiyomi.extension.zh.test"
        )
        Sources.registerExternal(listOf(ext))

        assertTrue("扩展条目应进入 all", Sources.all.any { it.id == ext.id })
        assertTrue("扩展条目必须标记 external", ext.external)
        assertTrue("扩展条目显示名必须标注「待实现」", ext.displayName.endsWith("（待实现）"))
    }

    @Test
    fun imageHeadersFor_returnsEmptyForUnmatchedHost() {
        assertEquals(
            "无图源认领的域名必须返回空请求头",
            emptyMap<String, String>(),
            Sources.imageHeadersFor("https://no-such-host.invalid/chapter/01.jpg")
        )
    }

    @Test
    fun imageHeadersFor_routesByMatchingHost() {
        val headers = Sources.imageHeadersFor("https://cdndm5.com/chapter/01.jpg")
        assertTrue("漫画人图床应由漫画人源认领并带 Referer", headers.containsKey("Referer"))
    }

    @Test
    fun imageHeadersFor_prefersImportedSourceOverBuiltIn() {
        val imported = FakeSource("unit_imported2", "测试导入源2", "unit-test-cdn2.example")
        Sources.registerImported(listOf(imported))

        assertEquals(
            mapOf("Referer" to "https://unit-test-cdn2.example/"),
            Sources.imageHeadersFor("https://unit-test-cdn2.example/a/1.jpg")
        )
    }

    @Test
    fun pageSwitchSources_areAllRegistered() {
        // 1.2.0 红线：推荐 / 分类页支持 5 源页内切换（再漫画为默认源）
        listOf("zaimanhua", "copymanga", "manhuaren", "manhua100", "dumanwu").forEach { id ->
            assertTrue("页内切换图源 $id 必须仍在内置图源中", Sources.byId(id) != null)
        }
    }

    @Test
    fun nonPaginatedSources_matchDocumentedSet() {
        // 哔咔漫画（picacomic）经离屏网页取数，网页检索页一次给出一批结果，不做原生分页，故计入本集合。
        assertEquals(
            "不支持分页的图源集合须与文档口径一致（新增/移除需同步文档）",
            setOf("manhuaren", "didimh", "dumanwu", "manhua100", "baozimh", "rumanhua", "tencent", "picacomic"),
            Sources.builtIn.filter { !it.paginated }.map { it.id }.toSet()
        )
    }

    @Test
    fun pendingSource_throwsInsteadOfReturningFakeData() {
        val pending = Sources.byId("mangabz")
        assertTrue("mangabz 当前登记为待实现条目", pending is PendingSource)
        try {
            runBlocking { pending!!.search("测试关键词", 0) }
            fail("待实现图源的搜索必须抛 SourceException，不得返回伪造数据")
        } catch (e: SourceException) {
            assertTrue("异常信息应含实测结论", e.message.orEmpty().contains("暂不可用"))
        }
    }

    @Test
    fun removedSources_areGoneFromRegistry() {
        // 2.5.5 起快看 / SF / 咪咕三个图源整体下线：注册表、图源管理与搜索都必须彻底看不到，
        // byId 一律返回 null（避免残留「待实现」占位条目继续出现在列表里）。
        listOf("kuaikan", "sfacg", "migu").forEach { id ->
            assertNull("图源 $id 应已从注册表移除", Sources.byId(id))
        }
    }
}
