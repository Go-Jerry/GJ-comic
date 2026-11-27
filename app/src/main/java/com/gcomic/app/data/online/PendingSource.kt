package com.gcomic.app.data.online

/**
 * 经联网实测后确认「暂不可用」的图源条目。
 *
 * 与 [RepoExtensionSource] 同样只做「列表可见 + 可勾选（默认不勾选）+ 明确报错」，
 * 绝不返回伪造数据：搜索 / 详情 / 章节 / 图片全部抛出包含实测结论的 [SourceException]。
 * [reason] 与 [verified] 均为本次实测得到的真实结论，不得凭猜测填写。
 */
class PendingSource(
    override val id: String,
    override val name: String,
    /** 实测结论：不可用的具体原因 */
    private val reason: String,
    /** 实测可行的部分（可选），用于说明该站点当前能拿到什么 */
    private val verified: String = "",
    /**
     * 站点官网入口（可选）。填了就在图源条目里显示「打开官网」，
     * 用 App 内的网页视图浏览站点本身（不清洗、不代理、不逆向接口），
     * 让该图源至少有真实可达的使用路径；留空表示站点本身不可达。
     */
    val webUrl: String = ""
) : ComicSource {

    /** 界面展示名：明确标注「待实现」，避免被误认为可用图源 */
    override val displayName: String get() = "$name（待实现）"

    /** 列表副标题：实测结论 */
    val subtitle: String
        get() = buildString {
            append("待实现：$reason")
            if (verified.isNotBlank()) append("；实测可用部分：$verified")
        }

    override suspend fun search(keyword: String, offset: Int): List<OnlineComic> = throw unavailable()

    override suspend fun detail(pathWord: String): OnlineComicDetail = throw unavailable()

    override suspend fun chapters(comic: OnlineComic, group: OnlineGroup): List<OnlineChapter> =
        throw unavailable()

    override suspend fun pages(chapter: OnlineChapter): ChapterPages = throw unavailable()

    private fun unavailable() = SourceException(
        buildString {
            append("「").append(name).append("」暂不可用（").append(id).append("）：").append(reason).append("。")
            if (verified.isNotBlank()) append("实测可用部分：").append(verified).append("。")
        }
    )
}
