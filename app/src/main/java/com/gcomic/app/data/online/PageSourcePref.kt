package com.gcomic.app.data.online

import android.content.Context
import androidx.compose.runtime.mutableStateOf

/**
 * 「推荐 / 分类」两页的图源选择（跨启动记忆）。
 *
 * 两页的选择各存一份：推荐页按站点推荐分区展示，分类页按分类页版式展示，
 * 两页能用的源不一定相同（例如哔哩哔哩分类页只给首屏 15 部、哔咔两边版式不同），
 * 因此分开记忆，各自回落各自的默认源，避免在一页切源后另一页变空白。
 *
 * 2026-11-11：腾讯动漫、哔哩哔哩漫画已补齐推荐页与分类页，两页都能切到（登录入口已取消，
 * 仅匿名可用的浏览能力）。
 *
 * 这里只记录「这两页看哪个源」，不改动「我的 → 图源」里的勾选 / 移除偏好，
 * 也不影响其它页面（搜索、详情、阅读）的图源逻辑。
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

    /** 推荐页可切换的图源，顺序即切换控件里的显示顺序；首个为默认图源 */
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

    /** 推荐页默认图源：再漫画（与改造前这两页的行为一致） */
    val default: String get() = ids.first()

    /** 分类页默认图源：同样是再漫画，保证首次进入的行为不变 */
    val categoryDefault: String get() = categoryIds.first()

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

    /** 推荐页当前选中的图源；界面直接读该值即为最新选择 */
    val current: String get() = runtime.value ?: stored ?: default

    /** 分类页当前选中的图源 */
    val currentCategory: String get() = runtimeCategory.value ?: storedCategory ?: categoryDefault

    /**
     * 首次进入页面时同步取出本地记住的选择（幂等：只读偏好，不写状态，可在组合期安全调用）。
     * 本地值不是可切换项之一时按默认图源处理，避免偏好残留导致页面无源可用。
     */
    fun initial(context: Context): String {
        val saved = prefs(context).getString(KEY_ID, "").orEmpty().trim()
        val value = if (saved in ids) saved else default
        stored = value
        return value
    }

    /** 分类页版本的 [initial] */
    fun initialCategory(context: Context): String {
        val saved = prefs(context).getString(KEY_CATEGORY_ID, "").orEmpty().trim()
        val value = if (saved in categoryIds) saved else categoryDefault
        storedCategory = value
        return value
    }

    /** 推荐页切换图源：立即生效并落盘，下次进入沿用 */
    fun set(context: Context, id: String) {
        val target = id.trim()
        if (target.isEmpty() || target == current) return
        runtime.value = target
        stored = target
        prefs(context).edit().putString(KEY_ID, target).apply()
    }

    /** 分类页切换图源：立即生效并落盘，下次进入沿用 */
    fun setCategory(context: Context, id: String) {
        val target = id.trim()
        if (target.isEmpty() || target == currentCategory) return
        runtimeCategory.value = target
        storedCategory = target
        prefs(context).edit().putString(KEY_CATEGORY_ID, target).apply()
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)
}
