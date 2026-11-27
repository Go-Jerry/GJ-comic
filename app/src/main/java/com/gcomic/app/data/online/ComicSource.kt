package com.gcomic.app.data.online

import com.gcomic.app.data.online.script.VeneraSources

/**
 * 在线图源接口。
 * 每个站点实现一份，界面层只依赖该接口，后续新增图源只需实现并注册到 [Sources.all]。
 */
interface ComicSource {

    /** 图源标识，用于收藏与路由 */
    val id: String

    /** 图源显示名 */
    val name: String

    /** 关键词搜索，offset 为起始偏移（分页） */
    suspend fun search(keyword: String, offset: Int): List<OnlineComic>

    /** 漫画详情（含章节分组） */
    suspend fun detail(pathWord: String): OnlineComicDetail

    /** 指定分组下的章节列表 */
    suspend fun chapters(comic: OnlineComic, group: OnlineGroup): List<OnlineChapter>

    /** 章节图片地址列表 */
    suspend fun pages(chapter: OnlineChapter): ChapterPages

    /**
     * 「推荐」页数据：图源官方 App 推荐页的分区列表（分区标题 + 分区条目）。
     * 默认返回空列表，表示该图源未提供原生推荐页数据。
     */
    suspend fun recommendSections(): List<RecommendSection> = emptyList()

    /**
     * 「推荐」页单个分区的「换一批」：只换这一个分区的内容，取数必须是站点真实数据
     * （翻页 / 换排序等），[batch] 从 1 开始表示第几次换批。
     * 返回 null 表示该分区已没有更多内容（界面据此给出可感知提示，不伪造内容）。
     * 默认返回 null，表示该图源的分区不支持换一批。
     *
     * 界面只会对 [RecommendSection.swappable] 为 true 的分区显示「换一批」按钮，
     * 因此实现方需在构造分区时把支持换批的分区标记出来（当前仅再漫画「近期必看」）。
     */
    suspend fun recommendSectionNext(section: RecommendSection, batch: Int): RecommendSection? = null

    /**
     * 「分类」页筛选维度（题材 / 读者群 / 进度 / 地域等）。
     * 默认返回空列表，表示该图源未提供原生分类筛选数据。
     */
    suspend fun filterGroups(): List<FilterGroup> = emptyList()

    /**
     * 「分类」页顶部的分类入口图块（带封面的大分类）。
     * 默认返回空列表，表示该图源未提供分类入口数据。
     */
    suspend fun categoryEntries(): List<CategoryEntry> = emptyList()

    /**
     * 「分类」页结果列表：按筛选条件分页拉取，[page] 从 1 开始。
     * 默认返回空结果，表示该图源未提供原生分类列表数据。
     */
    suspend fun filterList(query: FilterQuery, page: Int, size: Int): FilterPage = FilterPage()

    /** 「分类」页数据来源说明：筛选维度有限或总数未知时如实说明，空串表示无需说明 */
    val categoryNotice: String get() = ""

    /**
     * 「分类」页是否用「分类图块宫格 → 单维分类列表」的版式（哔咔类站点：
     * 先给一组带封面的分类图块，点进去只看这一个分类，配排序切换）。
     *
     * 默认 false，即再漫画那套「多维筛选面板 + 结果网格」；为 true 的图源
     * 不再使用 [filterGroups] 的筛选标签，改用 [categoryEntries] + [categorySortOptions]。
     */
    val categoryTileStyle: Boolean get() = false

    /** 分类图块版式下可选的排序方式（下标即为 [FilterQuery.extra] 的取值）；空表示该源不支持排序 */
    val categorySortOptions: List<String> get() = emptyList()

    /** 分类图块版式下当前选中的排序下标 */
    fun categorySortOf(query: FilterQuery): Int = query.extra.coerceAtLeast(0)

    /** 分类图块版式下切换排序后生成新的条件 */
    fun categorySortTagOf(index: Int, query: FilterQuery): FilterQuery = query.copy(extra = index)

    /**
     * 「分类」页每页条数。图源接口页长固定时（如漫画人列表页固定 21 条）以其为准，
     * 界面据此判断是否还有下一页；默认与再漫画分类接口一致。
     */
    val categoryPageSize: Int get() = 30

    /**
     * 分类页某个筛选维度在当前条件里的取值（0 表示不限）。
     * 默认沿用再漫画的维度映射：1 题材 / 4 地域 / 5 进度 / 6 读者群；图源维度不同时覆盖。
     */
    fun filterValueOf(groupId: Int, query: FilterQuery): Int = when (groupId) {
        1 -> query.theme
        4 -> query.zone
        5 -> query.status
        6 -> query.cate
        else -> 0
    }

    /** 点击分类页某个筛选标签后生成新的筛选条件（默认沿用再漫画的维度映射） */
    fun filterTagOf(groupId: Int, tagId: Int, query: FilterQuery): FilterQuery = when (groupId) {
        1 -> query.copy(theme = tagId)
        4 -> query.copy(zone = tagId)
        5 -> query.copy(status = tagId)
        6 -> query.copy(cate = tagId)
        else -> query
    }

    /**
     * 把图源给的原始编号换算成本软件的详情标识（pathWord）。
     *
     * 推荐页条目只带图源自有编号（再漫画为数字 obj_id），点进详情前必须换算成
     * 与搜索 / 收藏一致的标识（再漫画为 comic_py），否则同一部漫画会出现两套身份。
     * 默认实现把入参原样返回（编号即标识的图源无需换算）。
     */
    suspend fun resolvePathWord(rawId: String): String? = rawId.trim().takeIf { it.isNotEmpty() }

    /**
     * 站点网页版的搜索地址：接口被站点风控拒绝（如哔哩哔哩漫画接口 code=99）时，
     * 用内置浏览器打开官方网页检索，属于「不逆向站点」的官方兜底通道。
     * 返回 null 表示该图源不提供网页兜底。
     */
    fun webSearchUrl(keyword: String): String? = null

    /**
     * 该图源是否**只支持网页检索**（本站接口要求私有签名，不逆向、也不拼凑假结果）。
     *
     * 为 true 时搜索页不再发起原生请求，输入关键词点搜索会直接用内置浏览器打开
     * [webSearchUrl]（站内检索页），让站点自己在页内完成鉴权与检索。
     */
    val webOnly: Boolean get() = false

    /**
     * 登录态自检：用**当前已保存的 Cookie** 打一个「只有登录后才成立」的站点接口，
     * 由站点自己回答「到底登录没登录」，而不是靠本地猜 Cookie 里有没有 uin。
     *
     * 约定：返回账号/昵称等可展示的字符串表示站点认可该登录态；抛出 [SourceException]
     * 表示站点明确否认（如腾讯动漫 `/Ajax/getUserInfo` 返回 status=-99）；
     * 返回 null 表示该图源暂无自检通道（调用方只做本地票据判断）。
     */
    suspend fun verifyLogin(): String? = null

    /** 本站图片所需的请求头（Referer / UA 等），由图片加载器按域名取用 */
    val imageHeaders: Map<String, String> get() = emptyMap()

    /** 该图片地址是否属于本站（用于挑选对应的请求头） */
    fun matchesImageHost(url: String): Boolean = false

    /** 搜索接口是否支持分页；不支持时界面只展示一页结果 */
    val paginated: Boolean get() = true

    /** 单页搜索结果条数 */
    val pageSize: Int get() = 30

    /**
     * 是否为「外部仓库扩展」条目：即 Mihon / TachiyomiSY 仓库 index.min.json 中登记的扩展（独立 .apk 插件）。
     * 这类扩展需要插件加载器才能运行，GJ comic 目前无法调用其代码，因此它们只是「已登记但不可用」的条目，
     * 搜索 / 阅读会明确报错提示，界面也会标注「待实现」，不会伪装成可用图源。
     */
    val external: Boolean get() = false

    /** 界面展示名：外部仓库扩展条目追加「待实现」标注，避免被误认为可用图源 */
    val displayName: String get() = if (external) "$name（待实现）" else name
}

/** 图源注册表：内置图源 + 「图源管理」导入的图源 */
object Sources {

    /**
     * 内置图源（可实例化，便于导入图源复用同一解析器、替换线路域名）。
     *
     * [PendingSource] 为经联网实测确认「暂无法匿名访问」的站点：条目在「我的 → 图源」中可见、
     * 默认不勾选，勾选后搜索 / 阅读会给出实测结论，不会返回任何伪造数据。
     * 新增内置图源的默认不勾选由 [SourceStore] 首次注册时写入偏好实现。
     */
    val builtIn: List<ComicSource> get() = staticBuiltIn + VeneraSources.builtIn() + VeneraSources.custom()

    private val staticBuiltIn: List<ComicSource> = listOf(
        CopymangaSource(),
        ManhuarenSource(),
        ZaimanhuaSource(),
        MaomiSource(),
        DidimhSource(),
        Manhua100Source(),
        DumanwuSource(),
        ZymkSource(),
        // 如漫画：沿用站点检索 POST 表单 + 章节图密文解密的实测实现（原为 PendingSource 占位）
        RumanhuaSource(),
        // 包子漫画：走可直连镜像（原主域 cn/www.baozimh.com 被重置），搜索/详情/章节/图片全链路匿名可用（原为 PendingSource 占位）
        BaozimhSource(),
        // 腾讯动漫：搜索 / 详情 / 章节列表匿名可用（HTML 解析）；章节图地址为站点私有混淆编码，不做逆向
        TencentComicSource(),
        // 哔哩哔哩漫画：带站点下发的 buvid 风控 Cookie 后搜索 / 详情 / 推荐 / 评论匿名可用，章节与图片需登录
        BilibiliComicSource(),
        // 哔咔漫画：接口需网页端私有签名（不逆向），改为后台离屏取数（PicaWeb）——由网页自己在页内
        // 完成签名与鉴权，客户端只读网页读到的数据，界面仍是原生搜索结果 / 详情 / 阅读器
        PicacomicSource(),
        PendingSource(
            id = "gzhman",
            name = "G站漫画",
            reason = "章节图片为前端 JS 异步解密后动态拼接的地址，纯 Kotlin 客户端在匿名条件下无法取得图片列表",
            verified = "站点主域可匿名打开，漫画详情页 / 章节页 HTML 可获取"
        ),
        PendingSource(
            id = "mangabz",
            name = "mangabz",
            reason = "站点不可达：mangabz.com 及 www.mangabz.com 实测 TCP 连接超时（WinError 10060），无法确认任何匿名接口或页面结构",
            verified = ""
        )
    )

    /** 由「图源管理」导入的图源 */
    @Volatile
    private var imported: List<ComicSource> = emptyList()

    /** 由「添加仓库」登记的 Mihon / TachiyomiSY 扩展条目（外部插件，登记可见但暂不可用） */
    @Volatile
    private var external: List<ComicSource> = emptyList()

    /** 全部图源：内置 + 导入 + 仓库扩展条目（用户维度的启用/移除偏好由 SourceStore 维护） */
    val all: List<ComicSource> get() = builtIn + imported + external

    /** 导入图源变化时刷新注册表 */
    fun registerImported(list: List<ComicSource>) {
        imported = list
    }

    /** 仓库扩展条目变化时刷新注册表 */
    fun registerExternal(list: List<ComicSource>) {
        external = list
    }

    fun byId(id: String): ComicSource? = all.firstOrNull { it.id == id }

    val default: ComicSource get() = all.firstOrNull() ?: builtIn.first()

    /** 按图片域名选择要携带的请求头 */
    fun imageHeadersFor(url: String): Map<String, String> =
        all.firstOrNull { it.matchesImageHost(url) }?.imageHeaders ?: emptyMap()
}
