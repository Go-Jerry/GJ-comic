package com.gcomic.app.data.online

/** 在线漫画条目（来自图源） */
data class OnlineComic(
    val sourceId: String,
    val pathWord: String,
    val title: String,
    val author: String = "",
    val cover: String = "",
    val theme: String = "",
    val brief: String = "",
    val status: String = "",
    val updated: String = ""
) {
    /** 全局唯一键：图源 + 详情标识 */
    val key: String get() = "$sourceId:$pathWord"

    /**
     * 连载状态归一化：界面只展示「连载中」/「已完结」两种取值。
     * 图源字段为空或无法识别时按「连载中」处理。
     */
    val statusLabel: String
        get() {
            val raw = status.trim()
            return if (raw.contains("完") || raw == "1") "已完结" else "连载中"
        }
}

/** 在线章节 */
data class OnlineChapter(
    val uuid: String,
    val name: String,
    val comicPathWord: String
)

/** 章节分组（多组章节的漫画） */
data class OnlineGroup(
    val name: String,
    val pathWord: String,
    val count: Int = 0
)

/**
 * 漫画详情 + 分组信息
 *
 * [notice] 非空表示站点对该作品有额外限制说明（如「仅限 App 内阅读」、需登录等），
 * 详情页会在章节区顶部原样展示，不做任何改写。
 */
data class OnlineComicDetail(
    val comic: OnlineComic,
    val groups: List<OnlineGroup>,
    val notice: String = ""
)

/** 章节图片列表；locked 为 true 表示当前无法读取（需登录/付费/风控） */
data class ChapterPages(
    val urls: List<String>,
    val locked: Boolean = false,
    val message: String = ""
)

// ------------------------------------------------------------------ 原生「推荐 / 分类」页数据

/**
 * 推荐分区的展示样式（取自图源接口的真实数据形态，不是界面臆测）。
 *
 * [VERTICAL] 竖版封面卡（3:4），常规分区用；
 * [BANNER] 官方主页「精选推荐」的横幅大图（约 2:1），图上叠运营文案；
 * [STRIP] 官方主页「专题」的横条小图（200×80），图上叠专题标题。
 */
enum class RecommendStyle {
    VERTICAL,
    BANNER,
    STRIP
}

/**
 * 推荐页的一个分区（如「大图推荐」「近期必看」）。
 *
 * [banner] 为分区自带的小图标（接口 pic 字段），[wide] 为 true 表示该分区封面是横幅大图，
 * 界面按宽卡展示（这是图源接口数据本身决定的，不是界面臆测）。
 *
 * [style] 为分区的展示形态，默认 [RecommendStyle.VERTICAL]（兼容既有图源与旧单测）。
 *
 * [swappable] 为 true 表示该分区支持「换一批」（界面据此显示按钮，其余分区不显示）。
 * 只有图源确有该分区下一批真实数据时才置 true —— 换的是站点真实数据，不是本地打乱列表。
 */
data class RecommendSection(
    val id: Int,
    val title: String,
    val banner: String = "",
    val wide: Boolean = false,
    val swappable: Boolean = false,
    val style: RecommendStyle = RecommendStyle.VERTICAL,
    val items: List<RecommendItem> = emptyList()
)

/**
 * 推荐页条目。
 *
 * [id] 为图源接口给的原始编号（再漫画为数字 obj_id），点击后需经
 * [ComicSource.resolvePathWord] 换算成详情页标识（再漫画为 comic_py），
 * 以保证与搜索 / 收藏使用同一身份。
 *
 * [clickable] 为 false 表示该条目没有对应的本软件落地页（如拷贝漫画的「专题」，
 * 本软件没有专题页）。这类条目界面不绑点击、无点击波纹、点击不弹报错，避免伪造跳转。
 */
data class RecommendItem(
    val id: String,
    val title: String,
    val subtitle: String = "",
    val cover: String = "",
    val clickable: Boolean = true
)

/** 分类页的一个筛选维度（题材 / 读者群 / 进度 / 地域），tags 内 id 为 0 表示「全部」 */
data class FilterGroup(
    val id: Int,
    val title: String,
    val tags: List<FilterTag> = emptyList()
)

/** 筛选维度里的单个标签 */
data class FilterTag(
    val id: Int,
    val name: String
)

/** 分类页顶部的分类入口图块（带封面的大分类） */
data class CategoryEntry(
    val tagGroup: Int,
    val tagId: Int,
    val title: String,
    val cover: String = ""
)

/**
 * 分类页筛选条件（各维度 0 表示不限）。
 *
 * [theme] / [zone] / [status] / [cate] 沿用再漫画分类页的四个维度；
 * [extra] 供没有这四个维度、但有其它排序类维度的图源使用（拷贝漫画、漫画人的「排序」维度占该位）。
 */
data class FilterQuery(
    val theme: Int = 0,
    val zone: Int = 0,
    val status: Int = 0,
    val cate: Int = 0,
    val extra: Int = 0
) {
    val isEmpty: Boolean
        get() = theme == 0 && zone == 0 && status == 0 && cate == 0 && extra == 0
}

/** 分类页列表结果 */
data class FilterPage(
    val comics: List<OnlineComic> = emptyList(),
    val total: Int = 0
)

// ------------------------------------------------------------------ 评论

/**
 * 一条在线评论（字段取自图源评论接口真实返回，不做臆测填充）。
 *
 * [replyCount] 为该评论下的回复条数；[likeCount] 为点赞数；
 * [timeSeconds] 为站点返回的秒级时间戳。
 */
data class OnlineComment(
    val id: Long,
    val nickname: String,
    val avatar: String = "",
    val content: String = "",
    val likeCount: Int = 0,
    val replyCount: Int = 0,
    val timeSeconds: Long = 0L,
    val replyToNickname: String = ""
)

/** 评论列表一页的结果 */
data class CommentPage(
    val comments: List<OnlineComment> = emptyList(),
    val total: Int = 0
) {
    /** 是否还有下一页：已取到的条数少于总数时继续（站点 total 为整本书的评论总数） */
    fun hasMore(loaded: Int): Boolean = comments.isNotEmpty() && loaded < total
}
