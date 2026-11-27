package com.gcomic.app.data.online

/**
 * Mihon / TachiyomiSY 仓库中的扩展条目（「图源管理 → 添加」填入的 index.min.json 里的 extensions[]）。
 *
 * ⚠️ 能力边界（如实说明，不伪装）：
 * 仓库里的扩展是**独立的 .apk 插件**，它由 Mihon / TachiyomiSY 的插件加载器动态装载后运行自己的 Kotlin 代码。
 * GJ comic 没有插件加载器，也无法执行这些扩展 apk 里的代码，所以：
 * - 这里只做「登记 + 展示 + 勾选」（默认不勾选），条目在列表中会标注「待实现」；
 * - 搜索 / 详情 / 章节 / 图片全部抛出明确的 [SourceException] 提示，不会返回任何假数据；
 * - 真正可用需要后续实现「扩展 apk 加载 + 扩展 API 桥接」，功能待实现。
 */
class RepoExtensionSource(
    /** 条目 id（即扩展包名 pkg），同时作为列表副标题与偏好键 */
    override val id: String,
    /** 扩展名（已去掉「Tachiyomi: 」等前缀） */
    override val name: String,
    /** 所属仓库标识（仓库网址） */
    val repoId: String,
    /** 所属仓库名称 */
    val repoName: String,
    /** 扩展包名 */
    val pkg: String,
    /** 扩展版本号（来自仓库索引，可能为空） */
    val version: String = "",
    /** 扩展语言（来自仓库索引，可能为空） */
    val lang: String = "",
    /** 扩展 apk 下载地址（来自仓库索引，仅登记展示，暂不下载安装） */
    val apkUrl: String? = null
) : ComicSource {

    /** 外部仓库扩展：登记可见，但暂不可用 */
    override val external: Boolean = true

    /** 列表副标题：所属仓库 + 扩展信息，方便用户判断来源 */
    val subtitle: String
        get() = buildString {
            append("仓库：$repoName")
            if (version.isNotBlank()) append(" · v$version")
            if (lang.isNotBlank()) append(" · $lang")
            append(" · 外部扩展（.apk），待实现")
        }

    override suspend fun search(keyword: String, offset: Int): List<OnlineComic> = throw unavailable()

    override suspend fun detail(pathWord: String): OnlineComicDetail = throw unavailable()

    override suspend fun chapters(comic: OnlineComic, group: OnlineGroup): List<OnlineChapter> = throw unavailable()

    override suspend fun pages(chapter: OnlineChapter): ChapterPages = throw unavailable()

    private fun unavailable() = SourceException(
        "「$name」是 Mihon / TachiyomiSY 仓库「$repoName」里的扩展插件（$pkg），" +
            "需要插件加载器才能运行，GJ comic 暂不支持加载外部扩展，该条目功能待实现。"
    )
}
