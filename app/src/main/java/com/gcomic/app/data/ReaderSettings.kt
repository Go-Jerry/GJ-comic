package com.gcomic.app.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import org.json.JSONArray
import org.json.JSONObject

/** 翻页方式 */
enum class PageTurnMode(val label: String) {
    LTR("从左往右"),
    RTL("从右往左"),
    VERTICAL("上下滚动")
}

/** 点击屏幕时的翻页方向（与翻页方式并存，互不影响） */
enum class TapTurnSide(val label: String) {
    LEFT_NEXT("点击左侧下一页"),
    RIGHT_NEXT("点击右侧下一页")
}

/** 打开软件时显示的页面（底部导航的五个主页面，顺序与导航栏一致） */
enum class StartPage(val label: String, val route: String) {
    RECOMMEND("推荐", "recommend"),
    CATEGORY("分类", "category"),
    SEARCH("搜索", "search"),
    BOOKSHELF("书架", "bookshelf"),
    PROFILE("我的", "profile")
}

/** 阅读背景 */
enum class ReaderBackground(val label: String, val argb: Int) {
    BLACK("纯黑", 0xFF000000.toInt()),
    DARK("深灰", 0xFF1C1C1E.toInt()),
    SEPIA("护眼米色", 0xFFF5EAD6.toInt()),
    WHITE("纯白", 0xFFFFFFFF.toInt());

    val color: Color get() = Color(argb)

    /** 浅色背景需要配深色文字 */
    val isLight: Boolean get() = this == SEPIA || this == WHITE
}

/**
 * 阅读设置：全局单例 + SharedPreferences 持久化。
 * 设置值使用 Compose State，修改后设置页与阅读器同进程内实时生效。
 */
object ReaderSettingsStore {

    const val MIN_BRIGHTNESS = 0.1f

    /** 历史记录留存条数范围 */
    const val MIN_HISTORY_LIMIT = 5
    const val MAX_HISTORY_LIMIT = 50
    const val DEFAULT_HISTORY_LIMIT = 20

    /** 缓存空间警告容量范围（MB）与步长 */
    const val MIN_CACHE_WARN_MB = 128

    /** 警告容量上限 10 GB：只统计书籍内容页缓存 */
    const val MAX_CACHE_WARN_MB = 10240
    const val CACHE_WARN_STEP_MB = 128
    const val DEFAULT_CACHE_WARN_MB = 512

    /** 自动清理旧阅读缓存的保留天数范围与默认值 */
    const val MIN_CACHE_KEEP_DAYS = 1
    const val MAX_CACHE_KEEP_DAYS = 30
    const val DEFAULT_CACHE_KEEP_DAYS = 7

    /** 预加载章节数量范围（前后各 N 章）与默认值 */
    const val MIN_PRELOAD_COUNT = 0
    const val MAX_PRELOAD_COUNT = 5
    const val DEFAULT_PRELOAD_COUNT = 2

    /** 封面网格每行展示数量的可选范围（单屏 / 双页 / 双页分屏三种形态各自独立设置） */
    const val MIN_GRID_COLUMNS = 2
    const val MAX_GRID_COLUMNS = 8

    /** 单屏模式默认每行展示 3 本封面 */
    const val DEFAULT_GRID_COLUMNS_SINGLE = 3

    /** 双页（折叠屏展开）模式默认每行展示 4 本封面 */
    const val DEFAULT_GRID_COLUMNS_DUAL = 4

    /** 双页分屏（左列表 + 右详情）模式默认每行展示 2 本封面 */
    const val DEFAULT_GRID_COLUMNS_SPLIT = 2

    private const val PREF_NAME = "gcomic_reader_settings"
    private const val KEY_MODE = "page_turn_mode"
    private const val KEY_TAP_SIDE = "tap_turn_side"
    private const val KEY_BACKGROUND = "reader_background"
    private const val KEY_BRIGHTNESS = "reader_brightness"
    private const val KEY_FOLLOW_SYSTEM = "follow_system_brightness"
    private const val KEY_KEEP_SCREEN_ON = "keep_screen_on"
    private const val KEY_SHOW_PAGE_NUMBER = "show_page_number"
    private const val KEY_HISTORY_LIMIT = "history_limit"
    private const val KEY_CACHE_WARN_MB = "cache_warn_mb"
    private const val KEY_AUTO_CLEAN_CACHE = "auto_clean_cache"
    private const val KEY_CACHE_KEEP_DAYS = "cache_keep_days"
    private const val KEY_START_PAGE = "start_page"
    private const val KEY_SHOW_READER_TIME = "show_reader_time"
    private const val KEY_SHOW_READER_BATTERY = "show_reader_battery"
    private const val KEY_SHOW_READER_TITLE = "show_reader_title"
    private const val KEY_FOLDABLE_MODE = "foldable_mode"
    private const val KEY_SPREAD_STEP = "foldable_spread_step"
    private const val KEY_CHAPTER_ORDER_DESC = "chapter_order_descending"
    private const val KEY_PRELOAD_COUNT = "preload_count"
    private const val KEY_VOLUME_KEY_TURN = "volume_key_turn"
    private const val KEY_BLOCKED_WORDS = "blocked_words"
    private const val KEY_CUSTOM_LAYOUT = "custom_layout_enabled"
    private const val KEY_LAYOUT_NODES = "custom_layout_nodes"
    private const val KEY_LAYOUT_REMOVED = "custom_layout_removed"
private const val KEY_GRID_COLUMNS_SINGLE = "grid_columns_single"
private const val KEY_GRID_COLUMNS_DUAL = "grid_columns_dual"
private const val KEY_GRID_COLUMNS_SPLIT = "grid_columns_split"

    private var prefs: SharedPreferences? = null

    var pageTurnMode by mutableStateOf(PageTurnMode.LTR)
        private set

    /** 点击左/右区域时哪一侧为「下一页」 */
    var tapTurnSide by mutableStateOf(TapTurnSide.RIGHT_NEXT)
        private set

    var background by mutableStateOf(ReaderBackground.BLACK)
        private set

    var brightness by mutableStateOf(0.8f)
        private set

    var followSystemBrightness by mutableStateOf(true)
        private set

    var keepScreenOn by mutableStateOf(true)
        private set

    var showPageNumber by mutableStateOf(true)
        private set

    /** 阅读时屏幕左下角显示时间 */
    var showReaderTime by mutableStateOf(true)
        private set

    /** 阅读时屏幕右下角显示电量 */
    var showReaderBattery by mutableStateOf(true)
        private set

    /** 阅读时屏幕正上方显示章节名（标题） */
    var showReaderTitle by mutableStateOf(true)
        private set

    /** 折叠屏模式：自动识别 / 始终开启双页 / 始终关闭 */
    var foldableMode by mutableStateOf(FoldableMode.AUTO)
        private set

    /** 展开态每屏展示方式：一次两页 / 前后移动一页 / 整屏一页 */
    var spreadStep by mutableStateOf(SpreadStep.TWO_PAGES)
        private set

    /**
     * 章节列表默认排序：false = 正序（第 1 话在前），true = 倒序（最新话在前）。
     * 详情页进入时按此值初始化「正序 / 倒序」开关，用户仍可在列表头临时切换。
     */
    var chapterOrderDescending by mutableStateOf(false)
        private set

    /** 历史记录最多留存多少条（5-50） */
    var historyLimit by mutableStateOf(DEFAULT_HISTORY_LIMIT)
        private set

    /** 缓存空间警告容量（128-1024 MB） */
    var cacheWarnMb by mutableStateOf(DEFAULT_CACHE_WARN_MB)
        private set

    /** 每行展示的图片数量：单屏模式（书架封面网格）独立设置，2-8 */
    var gridColumnsSingle by mutableStateOf(DEFAULT_GRID_COLUMNS_SINGLE)
        private set

    /** 每行展示的图片数量：双页模式独立设置，2-8 */
    var gridColumnsDual by mutableStateOf(DEFAULT_GRID_COLUMNS_DUAL)
        private set

    /** 每行展示的图片数量：双页分屏模式独立设置，2-8 */
    var gridColumnsSplit by mutableStateOf(DEFAULT_GRID_COLUMNS_SPLIT)
        private set

    /** 是否自动按时间顺序删除旧阅读缓存（封面等缓存不受影响） */
    var autoCleanCache by mutableStateOf(false)
        private set

    /** 旧阅读缓存的保留天数（1-30 天） */
    var cacheKeepDays by mutableStateOf(DEFAULT_CACHE_KEEP_DAYS)
        private set

    /** 打开软件时显示的页面（默认书架） */
    var startPage by mutableStateOf(StartPage.BOOKSHELF)
        private set

    /** 在线阅读时前后各预加载多少章（0-5，0 表示不预加载） */
    var preloadCount by mutableStateOf(DEFAULT_PRELOAD_COUNT)
        private set

    /** 是否允许用音量键上下翻页 */
    var volumeKeyTurn by mutableStateOf(false)
        private set

    /** 关键词屏蔽列表：命中的在线漫画在搜索 / 推荐 / 分类 / 书架列表中隐藏 */
    var blockedWords by mutableStateOf<List<String>>(emptyList())
        private set

    /** 阅读页是否启用「自定义布局」（覆盖默认的状态栏 / 点击区域） */
    var customLayoutEnabled by mutableStateOf(false)
        private set

    /** 自定义布局节点（屏幕比例坐标） */
    var layoutNodes by mutableStateOf(ReaderLayout.defaults())
        private set

    /** 在编辑器里被显式删除的元素 id，读取时不再自动补回 */
    var layoutRemoved by mutableStateOf<Set<String>>(emptySet())
        private set

    /** 布局版本号：编辑器保存后自增，用于让阅读页手势闭包重建 */
    var layoutVersion by mutableStateOf(0)
        private set

    /** 从本地读取一次已保存的设置（幂等，可重复调用） */
    fun ensureLoaded(context: Context) {
        if (prefs != null) return
        val sp = getPrefs(context)
        pageTurnMode = enumOrDefault(sp.getString(KEY_MODE, null), PageTurnMode.LTR)
        tapTurnSide = enumOrDefault(sp.getString(KEY_TAP_SIDE, null), TapTurnSide.RIGHT_NEXT)
        background = enumOrDefault(sp.getString(KEY_BACKGROUND, null), ReaderBackground.BLACK)
        brightness = sp.getFloat(KEY_BRIGHTNESS, 0.8f).coerceIn(MIN_BRIGHTNESS, 1f)
        followSystemBrightness = sp.getBoolean(KEY_FOLLOW_SYSTEM, true)
        keepScreenOn = sp.getBoolean(KEY_KEEP_SCREEN_ON, true)
        showPageNumber = sp.getBoolean(KEY_SHOW_PAGE_NUMBER, true)
        showReaderTime = sp.getBoolean(KEY_SHOW_READER_TIME, true)
        showReaderBattery = sp.getBoolean(KEY_SHOW_READER_BATTERY, true)
        showReaderTitle = sp.getBoolean(KEY_SHOW_READER_TITLE, true)
        foldableMode = enumOrDefault(sp.getString(KEY_FOLDABLE_MODE, null), FoldableMode.AUTO)
        spreadStep = enumOrDefault(sp.getString(KEY_SPREAD_STEP, null), SpreadStep.TWO_PAGES)
        chapterOrderDescending = sp.getBoolean(KEY_CHAPTER_ORDER_DESC, false)
        historyLimit = sp.getInt(KEY_HISTORY_LIMIT, DEFAULT_HISTORY_LIMIT)
            .coerceIn(MIN_HISTORY_LIMIT, MAX_HISTORY_LIMIT)
        cacheWarnMb = sp.getInt(KEY_CACHE_WARN_MB, DEFAULT_CACHE_WARN_MB)
            .coerceIn(MIN_CACHE_WARN_MB, MAX_CACHE_WARN_MB)
        startPage = enumOrDefault(sp.getString(KEY_START_PAGE, null), StartPage.BOOKSHELF)
        autoCleanCache = sp.getBoolean(KEY_AUTO_CLEAN_CACHE, false)
        cacheKeepDays = sp.getInt(KEY_CACHE_KEEP_DAYS, DEFAULT_CACHE_KEEP_DAYS)
            .coerceIn(MIN_CACHE_KEEP_DAYS, MAX_CACHE_KEEP_DAYS)
        preloadCount = sp.getInt(KEY_PRELOAD_COUNT, DEFAULT_PRELOAD_COUNT)
            .coerceIn(MIN_PRELOAD_COUNT, MAX_PRELOAD_COUNT)
        volumeKeyTurn = sp.getBoolean(KEY_VOLUME_KEY_TURN, false)
        gridColumnsSingle = sp.getInt(KEY_GRID_COLUMNS_SINGLE, DEFAULT_GRID_COLUMNS_SINGLE)
            .coerceIn(MIN_GRID_COLUMNS, MAX_GRID_COLUMNS)
        gridColumnsDual = sp.getInt(KEY_GRID_COLUMNS_DUAL, DEFAULT_GRID_COLUMNS_DUAL)
            .coerceIn(MIN_GRID_COLUMNS, MAX_GRID_COLUMNS)
        gridColumnsSplit = sp.getInt(KEY_GRID_COLUMNS_SPLIT, DEFAULT_GRID_COLUMNS_SPLIT)
            .coerceIn(MIN_GRID_COLUMNS, MAX_GRID_COLUMNS)
        blockedWords = decodeBlockedWords(sp.getString(KEY_BLOCKED_WORDS, null))
        customLayoutEnabled = sp.getBoolean(KEY_CUSTOM_LAYOUT, false)
        layoutRemoved = sp.getString(KEY_LAYOUT_REMOVED, null)
            ?.split(',')
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.toSet()
            ?: emptySet()
        layoutNodes = ReaderLayout.migrate(
            ReaderLayout.decode(sp.getString(KEY_LAYOUT_NODES, null), layoutRemoved)
        )
        prefs = sp
    }

    /**
     * 取设置用的 SharedPreferences（不触发 [ensureLoaded] 全量读取）。
     * 自动清缓存等后台流程可能早于界面初始化，直接用它可避免重入。
     */
    private fun getPrefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun setPageTurnMode(context: Context, value: PageTurnMode) {
        pageTurnMode = value
        save(context, KEY_MODE, value.name)
    }

    fun setTapTurnSide(context: Context, value: TapTurnSide) {
        tapTurnSide = value
        save(context, KEY_TAP_SIDE, value.name)
    }

    fun setBackground(context: Context, value: ReaderBackground) {
        background = value
        save(context, KEY_BACKGROUND, value.name)
    }

    fun setBrightness(context: Context, value: Float) {
        val v = value.coerceIn(MIN_BRIGHTNESS, 1f)
        brightness = v
        write(context) { it.putFloat(KEY_BRIGHTNESS, v) }
    }

    fun setFollowSystemBrightness(context: Context, value: Boolean) {
        followSystemBrightness = value
        write(context) { it.putBoolean(KEY_FOLLOW_SYSTEM, value) }
    }

    fun setKeepScreenOn(context: Context, value: Boolean) {
        keepScreenOn = value
        write(context) { it.putBoolean(KEY_KEEP_SCREEN_ON, value) }
    }

    fun setShowPageNumber(context: Context, value: Boolean) {
        showPageNumber = value
        write(context) { it.putBoolean(KEY_SHOW_PAGE_NUMBER, value) }
    }

    fun setShowReaderTime(context: Context, value: Boolean) {
        showReaderTime = value
        write(context) { it.putBoolean(KEY_SHOW_READER_TIME, value) }
    }

    fun setShowReaderBattery(context: Context, value: Boolean) {
        showReaderBattery = value
        write(context) { it.putBoolean(KEY_SHOW_READER_BATTERY, value) }
    }

    fun setShowReaderTitle(context: Context, value: Boolean) {
        showReaderTitle = value
        write(context) { it.putBoolean(KEY_SHOW_READER_TITLE, value) }
    }

    /** 开启 / 关闭阅读页自定义布局 */
    fun setCustomLayoutEnabled(context: Context, value: Boolean) {
        customLayoutEnabled = value
        write(context) { it.putBoolean(KEY_CUSTOM_LAYOUT, value) }
    }

    /** 保存自定义布局（编辑器保存时调用，默认同时开启自定义布局） */
    fun saveLayoutNodes(
        context: Context,
        nodes: List<ReaderLayoutNode>,
        removed: Set<String> = emptySet(),
        enable: Boolean = true
    ) {
        layoutNodes = nodes.map { ReaderLayout.normalize(it) }
        layoutRemoved = removed
        layoutVersion += 1
        if (enable) customLayoutEnabled = true
        val encoded = ReaderLayout.encode(layoutNodes)
        val removedEncoded = removed.joinToString(",")
        write(context) {
            it.putString(KEY_LAYOUT_NODES, encoded)
            it.putString(KEY_LAYOUT_REMOVED, removedEncoded)
            if (enable) it.putBoolean(KEY_CUSTOM_LAYOUT, true)
        }
    }

    /** 恢复默认布局 */
    fun resetLayoutNodes(context: Context) {
        saveLayoutNodes(context, ReaderLayout.defaults(), removed = emptySet())
    }

    /** 设置折叠屏模式（自动识别 / 始终开启 / 始终关闭），设置页与阅读器内即时生效 */
    fun setFoldableMode(context: Context, value: FoldableMode) {
        foldableMode = value
        save(context, KEY_FOLDABLE_MODE, value.name)
    }

    /**
     * 设置展开态每屏展示方式（阅读器内按钮即时生效并持久化）。
     * 若此前被设为「始终关闭」双页，选回双页类模式时一并解除关闭，
     * 否则按钮点了没有视觉反馈。
     */
    fun setSpreadStep(context: Context, value: SpreadStep) {
        spreadStep = value
        save(context, KEY_SPREAD_STEP, value.name)
        if (value != SpreadStep.SINGLE_PAGE && foldableMode == FoldableMode.FORCE_OFF) {
            foldableMode = FoldableMode.AUTO
            save(context, KEY_FOLDABLE_MODE, FoldableMode.AUTO.name)
        }
    }

    /** 章节列表默认排序：true = 倒序（最新话在前）。详情页进入时按此值初始化排序开关 */
    fun setChapterOrderDescending(context: Context, value: Boolean) {
        chapterOrderDescending = value
        write(context) { it.putBoolean(KEY_CHAPTER_ORDER_DESC, value) }
    }

    /** 调整历史记录留存条数，并立即裁剪已超出的旧记录 */
    fun setHistoryLimit(context: Context, value: Int) {
        val v = value.coerceIn(MIN_HISTORY_LIMIT, MAX_HISTORY_LIMIT)
        historyLimit = v
        write(context) { it.putInt(KEY_HISTORY_LIMIT, v) }
        History.trimTo(context, v)
    }

    /** 调整缓存空间警告容量（128-1024 MB，按 128MB 一档吸附） */
    fun setCacheWarnMb(context: Context, value: Int) {
        val clamped = value.coerceIn(MIN_CACHE_WARN_MB, MAX_CACHE_WARN_MB)
        val snapped = ((clamped + CACHE_WARN_STEP_MB / 2) / CACHE_WARN_STEP_MB) * CACHE_WARN_STEP_MB
        val v = snapped.coerceIn(MIN_CACHE_WARN_MB, MAX_CACHE_WARN_MB)
        cacheWarnMb = v
        write(context) { it.putInt(KEY_CACHE_WARN_MB, v) }
    }

    /** 开启 / 关闭「自动按时间顺序删除旧阅读缓存」 */
    fun setAutoCleanCache(context: Context, value: Boolean) {
        autoCleanCache = value
        write(context) { it.putBoolean(KEY_AUTO_CLEAN_CACHE, value) }
    }

    /** 调整旧阅读缓存的保留天数（1-30 天） */
    fun setCacheKeepDays(context: Context, value: Int) {
        val v = value.coerceIn(MIN_CACHE_KEEP_DAYS, MAX_CACHE_KEEP_DAYS)
        cacheKeepDays = v
        write(context) { it.putInt(KEY_CACHE_KEEP_DAYS, v) }
    }

    /** 设置「打开软件时显示的页面」（下次启动生效） */
    fun setStartPage(context: Context, value: StartPage) {
        startPage = value
        save(context, KEY_START_PAGE, value.name)
    }

    /** 调整在线阅读预加载章节数量（0-5，前后各 N 章） */
    fun setPreloadCount(context: Context, value: Int) {
        val v = value.coerceIn(MIN_PRELOAD_COUNT, MAX_PRELOAD_COUNT)
        preloadCount = v
        write(context) { it.putInt(KEY_PRELOAD_COUNT, v) }
    }

    /** 开启 / 关闭音量键翻页 */
    fun setVolumeKeyTurn(context: Context, value: Boolean) {
        volumeKeyTurn = value
        write(context) { it.putBoolean(KEY_VOLUME_KEY_TURN, value) }
    }

    /** 设置单屏模式下每行展示的封面数量（2-8） */
    fun setGridColumnsSingle(context: Context, value: Int) {
        val v = value.coerceIn(MIN_GRID_COLUMNS, MAX_GRID_COLUMNS)
        gridColumnsSingle = v
        write(context) { it.putInt(KEY_GRID_COLUMNS_SINGLE, v) }
    }

    /** 设置双页模式下每行展示的封面数量（2-8） */
    fun setGridColumnsDual(context: Context, value: Int) {
        val v = value.coerceIn(MIN_GRID_COLUMNS, MAX_GRID_COLUMNS)
        gridColumnsDual = v
        write(context) { it.putInt(KEY_GRID_COLUMNS_DUAL, v) }
    }

    /** 设置双页分屏模式下每行展示的封面数量（2-8） */
    fun setGridColumnsSplit(context: Context, value: Int) {
        val v = value.coerceIn(MIN_GRID_COLUMNS, MAX_GRID_COLUMNS)
        gridColumnsSplit = v
        write(context) { it.putInt(KEY_GRID_COLUMNS_SPLIT, v) }
    }

    /**
     * 当前设备形态下每行应展示的封面数量。
     * 封面宽度由行数均分得到，因此数量变化时封面会自动等比缩放（自适应）。
     */
    fun gridColumns(context: Context): Int {
        ensureLoaded(context)
        val metrics = context.applicationContext.resources.displayMetrics
        val widthDp = (metrics.widthPixels / metrics.density).toInt()
        val heightDp = (metrics.heightPixels / metrics.density).toInt()
        return FoldableLayout.gridColumnsFor(
            widthDp = widthDp,
            heightDp = heightDp,
            singleColumns = gridColumnsSingle,
            dualColumns = gridColumnsDual,
            splitColumns = gridColumnsSplit
        ).coerceIn(MIN_GRID_COLUMNS, MAX_GRID_COLUMNS)
    }

    /**
     * 备份还原后重新从本地读一遍全部设置。
     * 设置对象持有首读缓存，导入的 SharedPreferences 内容必须靠它刷新到界面。
     */
    fun reload(context: Context) {
        prefs = null
        ensureLoaded(context)
    }

    /** 导出全部设置项为 JSON 字符串（随用户备份文件一起写入，不需要用户勾选） */
    fun exportJson(context: Context): String {
        ensureLoaded(context)
        val all = prefs?.all.orEmpty()
        return JSONObject().apply {
            for ((key, value) in all) {
                when (value) {
                    is Boolean -> put(key, value)
                    is Int -> put(key, value)
                    is Long -> put(key, value)
                    is Float -> put(key, value)
                    is String -> put(key, value)
                    is Set<*> -> put(key, JSONArray(value.toList()))
                }
            }
        }.toString()
    }

    /**
     * 批量添加屏蔽词：去首尾空白、去重、忽略已存在的词；返回实际新增数量。
     */
    fun addBlockedWords(context: Context, words: Collection<String>): Int {
        ensureLoaded(context)
        val exist = blockedWords.toMutableList()
        var added = 0
        words.forEach { raw ->
            val word = raw.trim()
            if (word.isNotEmpty() && exist.none { it.equals(word, ignoreCase = true) }) {
                exist.add(word)
                added++
            }
        }
        if (added > 0) setBlockedWords(context, exist)
        return added
    }

    /** 批量删除屏蔽词（大小写不敏感）；返回实际删除数量 */
    fun removeBlockedWords(context: Context, words: Collection<String>): Int {
        ensureLoaded(context)
        val drop = words.map { it.trim().lowercase() }.toSet()
        val left = blockedWords.filterNot { it.trim().lowercase() in drop }
        val removed = blockedWords.size - left.size
        if (removed > 0) setBlockedWords(context, left)
        return removed
    }

    /** 清空全部屏蔽词 */
    fun clearBlockedWords(context: Context) {
        ensureLoaded(context)
        if (blockedWords.isNotEmpty()) setBlockedWords(context, emptyList())
    }

    private fun setBlockedWords(context: Context, words: List<String>) {
        val clean = words.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        blockedWords = clean
        save(context, KEY_BLOCKED_WORDS, encodeBlockedWords(clean))
    }

    /**
     * 用备份文件里的设置 JSON 覆盖本机同名设置项（未出现在文件里的键保持本机值），
     * 落盘后立即重新加载到内存，界面即时生效。
     *
     * @return 实际写入的设置项数量，0 表示没有可用内容
     */
    fun importJson(context: Context, raw: String?): Int {
        if (raw.isNullOrBlank()) return 0
        val root = runCatching { JSONObject(raw) }.getOrNull() ?: return 0
        if (root.length() == 0) return 0
        ensureLoaded(context)
        val editor = getPrefs(context).edit()
        var count = 0
        val keys = root.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val value = root.opt(key)
            when (value) {
                is Boolean -> {
                    editor.putBoolean(key, value)
                    count++
                }
                is Int -> {
                    editor.putInt(key, value)
                    count++
                }
                is Long -> {
                    editor.putLong(key, value)
                    count++
                }
                is Double -> {
                    editor.putFloat(key, value.toFloat())
                    count++
                }
                is String -> {
                    editor.putString(key, value)
                    count++
                }
                is JSONArray -> {
                    val set = buildSet {
                        for (i in 0 until value.length()) {
                            val item = value.optString(i)
                            if (item.isNotEmpty()) add(item)
                        }
                    }
                    editor.putStringSet(key, set)
                    count++
                }
            }
        }
        editor.apply()
        reload(context)
        return count
    }

    private fun encodeBlockedWords(words: List<String>): String = words.joinToString("\n")

    private fun decodeBlockedWords(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.split("\n")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
    }

    private fun save(context: Context, key: String, value: String) {
        write(context) { it.putString(key, value) }
    }

    private fun write(context: Context, block: (SharedPreferences.Editor) -> Unit) {
        ensureLoaded(context)
        val editor = prefs?.edit() ?: return
        block(editor)
        editor.apply()
    }

    private inline fun <reified T : Enum<T>> enumOrDefault(raw: String?, default: T): T =
        if (raw == null) default else runCatching { enumValueOf<T>(raw) }.getOrDefault(default)
}
