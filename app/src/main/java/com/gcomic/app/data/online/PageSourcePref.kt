package com.gcomic.app.data.online

import android.content.Context
import androidx.compose.runtime.mutableStateOf

/**
 * 「推荐 / 分类 / 搜索」三页共用的图源选择（跨启动记忆）。
 *
 * 三页的可选范围统一取「我的 → 图源」里已启用的源（[SourceStore.enabled]，顺序即管理页排序），
 * 默认选中项统一回落到该列表第一个，并且三页共用同一份选择：任一处切源，另外两处同步跟随，
 * 不再出现「某处已启用、另一处看不到或未选中」的情况。
 *
 * 2026-11-11：腾讯动漫、哔哩哔哩漫画已补齐推荐页与分类页，两页都能切到（登录入口已取消，
 * 仅匿名可用的浏览能力）。
 *
 * 这里只记录「这几页看哪个源」，不改动「我的 → 图源」里的勾选 / 移除偏好，
 * 也不影响其它页面（详情、阅读）的图源逻辑。
 */
object PageSourcePref {

    /**
     * 前 9 个为 2.4.7 及更早版本已在切换控件里的图源，顺序保持不变（已记住的选择不会跳位）。
     * 其后为 2.4.8 追加：4 个已实现推荐 / 分类扩展点的 Kotlin 源 + Venera 内置脚本源。
     */
    private val BASE_IDS: List<String> =
        listOf(
            "zaimanhua", "picacomic", "copymanga", "manhuaren", "manhua100", "dumanwu", "baozimh",
            "tencent", "bilibili"
        )

    /** 2.4.8 追加的 Kotlin 原生源（均重写了 recommendSections / filterGroups / filterList） */
    private val KOTLIN_ADDED_IDS: List<String> = listOf("maomi", "didimh", "zymk", "rumanhua")

    /**
     * 2.4.8 追加的 Venera 内置脚本源，顺序与 `assets/venera/sources/index.json` 一致。
     * 排除 Kavita / Komga / Lanraragi：它们需要在脚本里配自建服务器地址，未配置时无法出数据。
     */
    private val SCRIPT_ADDED_IDS: List<String> =
        listOf(
            "venera_baihehui", "venera_ccc", "venera_comic_walker", "venera_comick",
            "venera_ehentai", "venera_goda", "venera_hcomic", "venera_hitomi",
            "venera_hot_manga", "venera_ikmmh", "venera_jcomic", "venera_jm", "venera_komiic",
            "venera_manga_dex", "venera_manhuagui", "venera_manwaba", "venera_mh1234",
            "venera_mh18", "venera_mxs", "venera_mycomic", "venera_nhentai",
            "venera_shonen_jump_plus", "venera_wnacg", "venera_ykmh",
            "venera_gzhman", "venera_manhuaba"
        )

    /**
     * 推荐页 / 分类页 / 搜索页三处共用的当前图源。
     *
     * 三页的可选范围都是「我的 → 图源」里已启用的源（[SourceStore.enabled]，顺序即管理页的排序），
     * 默认选中项统一回落到该列表的第一个；在这里切换后三页一起变，不再出现
     * 「某页已启用、另一页看不到或未选中」的情况。
     */
    val ids: List<String> = BASE_IDS + KOTLIN_ADDED_IDS + SCRIPT_ADDED_IDS

    /**
     * 2.4.8 相对上一版新并入切换控件的图源（[SourceStore] 升级时按这份清单做一次性勾选迁移）。
     */
    val addedIds: List<String> = KOTLIN_ADDED_IDS + SCRIPT_ADDED_IDS

    /**
     * 分类页可切换的图源。哔咔排在第二位：它的分类页是站点自己的分类图块宫格，
     * 与再漫画的多维筛选是两套版式，都由 [ComicSource.categoryTileStyle] 区分。
     * 顺序与 [ids] 相同，两页切换控件的排列一致。
     */
    val categoryIds: List<String> = BASE_IDS + KOTLIN_ADDED_IDS + SCRIPT_ADDED_IDS

    /** 兜底图源：可用列表为空或历史偏好已失效时使用（正常情况一律取「图源管理」第一个已启用源） */
    private const val FALLBACK_ID = "zaimanhua"

    private const val PREF = "recommend_category_source"
    private const val KEY_ID = "page_source_id"
    private const val KEY_CATEGORY_ID = "category_page_source_id"

    /** 本地记住的选择（读一次后缓存，纯数据、不改 Compose 状态） */
    @Volatile
    private var stored: String? = null

    @Volatile
    private var storedCategory: String? = null

    /** 本次运行内的切换；未切换过时为 null，[current] 回落到本地记住的值 */
    private val runtime = mutableStateOf<String?>(null)
    private val runtimeCategory = mutableStateOf<String?>(null)

    /** 当前选中的图源（推荐 / 分类 / 搜索共用）；界面直接读该值即为最新选择 */
    val current: String get() = runtime.value ?: stored ?: FALLBACK_ID

    /** 分类页当前选中的图源：与 [current] 是同一份选择，保证两页永远一致 */
    val currentCategory: String get() = runtimeCategory.value ?: storedCategory ?: current

    /** 「图源管理」里当前已启用的图源 id（顺序即管理页排序），三页的可选范围都以它为准 */
    private fun availableIds(context: Context): List<String> =
        SourceStore.enabled(context).map { it.id }

    /**
     * 首次进入页面时同步取出本地记住的选择（幂等：只读偏好，不写状态，可在组合期安全调用）。
     * 偏好已不在可用列表里（图源被取消勾选或删除）时，统一回落到「图源管理」第一个已启用源，
     * 使三页的默认选中项保持一致。
     */
    private fun initialInternal(context: Context): String {
        val available = availableIds(context)
        val prefs = prefs(context)
        val saved = prefs.getString(KEY_ID, "").orEmpty().trim()
            .ifEmpty { prefs.getString(KEY_CATEGORY_ID, "").orEmpty().trim() }
        val value = if (saved.isNotEmpty() && saved in available) {
            saved
        } else {
            available.firstOrNull() ?: FALLBACK_ID
        }
        stored = value
        storedCategory = value
        return value
    }

    /** 推荐页 / 搜索页共用：同步本地记住的选择 */
    fun initial(context: Context): String = initialInternal(context)

    /** 分类页版本的 [initial]：与推荐页共用同一份选择 */
    fun initialCategory(context: Context): String = initialInternal(context)

    /** 切换图源：立即生效（三页同步）并落盘，下次进入沿用 */
    fun set(context: Context, id: String) {
        val target = id.trim()
        if (target.isEmpty() || target == current) return
        runtime.value = target
        runtimeCategory.value = target
        stored = target
        storedCategory = target
        prefs(context).edit()
            .putString(KEY_ID, target)
            .putString(KEY_CATEGORY_ID, target)
            .apply()
    }

    /** 分类页切换图源：与推荐页是同一份选择 */
    fun setCategory(context: Context, id: String) = set(context, id)

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)
}
