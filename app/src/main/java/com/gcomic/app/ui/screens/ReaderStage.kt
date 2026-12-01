package com.gcomic.app.ui.screens

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.view.View
import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.BatteryFull
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.gcomic.app.data.FoldableLayout
import com.gcomic.app.data.PageSpread
import com.gcomic.app.data.PageTurnMode
import com.gcomic.app.data.ReaderLayout
import com.gcomic.app.data.ReaderLayoutElement
import com.gcomic.app.data.ReaderKeyBus
import com.gcomic.app.data.ReaderSettingsStore
import com.gcomic.app.data.SpreadPlan
import com.gcomic.app.data.SpreadStep
import com.gcomic.app.data.TapTurnSide
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.positionChanged
import kotlinx.coroutines.withTimeoutOrNull
import com.gcomic.app.ui.components.LocalReaderPinchHandledByParent
import com.gcomic.app.ui.components.LocalReaderZoomed
import com.gcomic.app.ui.components.ReaderLayoutOverlay

/** 底部状态栏中章节名最多显示的字数 */
private const val BOTTOM_TITLE_MAX = 10

/** 控制栏章节名换行宽度（字） */
private const val BAR_TITLE_WRAP = 15

/** 屏幕正上方时间显示的刷新周期（1 分钟，对齐分钟边界） */
private const val CLOCK_TICK_MS = 60_000L

/** 过渡页触发切章所需的最小划动距离 */
private const val TRANSITION_SWIPE_DP = 56

/**
 * 点击翻页逻辑基准（turnAnchor）的最大允许偏离（页）。
 * 基准与实际画面相差超过该值即视为过期（用户滑动、跳页、切章后残留），直接丢弃。
 */
private const val ANCHOR_MAX_DRIFT = 6

/** 顶部时间显示的半透明底色（深浅背景均可读） */
private val CLOCK_BG = Color.Black.copy(alpha = 0.42f)

/**
 * 阅读舞台：本地 / 在线阅读器共用的翻页与控件内核。
 *
 * - 翻页：左右（或上下）滑动、点击屏幕左右两侧（点击方向由「点击翻页」设置决定）
 * - 跨章衔接：真实页前后各插入一张整页黑底白字的「过渡页」，
 *   第一行显示本章节名、第二行显示上一/下一章节名；过渡页**不再自动切章**，
 *   需在过渡页上点击前进方向或按前进方向划动才会进入相邻章；
 *   若当前已是第一章 / 最后一章则自动回弹
 * - 控制栏：点击屏幕中间显示 / 隐藏。显示时底部为可拖动的章节进度条，
 *   左上角为返回键 + 章节名（不限字数，每 15 字换行），右上角为设置按钮
 * - 控制栏隐藏时：屏幕右上角显示当前章节名（半透明底，最多 10 字），
 *   底部左侧显示当前时间（HH:mm，每分钟刷新）、中间页码、右侧电量
 * - 折叠屏展开时：顶栏提供「双页 / 翻一页 / 单页」按钮，可在
 *   「一次翻两页」「前后移动一页（相邻两屏共享一页）」「整屏显示一页」间即时切换
 * - 上下滚动模式为「连续滚动」：不再整屏吸附按页展示，每页按屏幕宽度等比铺满，
 *   上下滑动可连续浏览本章全部内容；本章首尾分别给出上一章 / 下一章入口
 * - 阅读期间隐藏系统状态栏，退出时恢复
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderStage(
    pages: List<String>,
    initialPage: Int,
    chapterTitle: String,
    /** 上一章 / 下一章章节名：过渡页第二行展示用，为空时按「未知章节」显示 */
    prevChapterTitle: String? = null,
    nextChapterTitle: String? = null,
    hasPrevChapter: Boolean,
    hasNextChapter: Boolean,
    onPrevChapter: () -> Unit,
    onNextChapter: () -> Unit,
    onPageChanged: (Int) -> Unit,
    onBack: () -> Unit,
    /** 本书章节名列表：用于控制栏「目录」入口；为空时不显示目录按钮 */
    chapters: List<String> = emptyList(),
    /** 当前章节下标（目录高亮与初始定位用） */
    currentChapterIndex: Int = 0,
    /** 目录中点选其他章节时回调 */
    onSelectChapter: (Int) -> Unit = {},
    /**
     * 单页内容：参数为「页下标、正文色、是否按屏宽等比铺满（连续滚动模式）」，
     * 以及「图片解码完成后回传宽高」的回调（参数为页下标、宽、高）。
     * 宽高回调是横向页面自动识别的唯一数据来源，未回调的页一律按纵向排版。
     */
    pageContent: @Composable (Int, Color, Boolean, (Int, Int, Int) -> Unit) -> Unit,
    /**
     * v2.5.24：章节标识。跨章切换时只有该 key 之下的内容层被重建，
     * 窗口与沉浸式容器（ReaderImmersiveBars / AndroidComposeView）保持不动，
     * 避免整棵阅读页卸载重建期间系统重新显示状态栏造成闪烁。
     */
    chapterKey: Any? = null
) {
    key(chapterKey) {
        ReaderStageBody(
            pages = pages,
            initialPage = initialPage,
            chapterTitle = chapterTitle,
            prevChapterTitle = prevChapterTitle,
            nextChapterTitle = nextChapterTitle,
            hasPrevChapter = hasPrevChapter,
            hasNextChapter = hasNextChapter,
            onPrevChapter = onPrevChapter,
            onNextChapter = onNextChapter,
            onPageChanged = onPageChanged,
            onBack = onBack,
            chapters = chapters,
            currentChapterIndex = currentChapterIndex,
            onSelectChapter = onSelectChapter,
            pageContent = pageContent
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReaderStageBody(
    pages: List<String>,
    initialPage: Int,
    chapterTitle: String,
    prevChapterTitle: String? = null,
    nextChapterTitle: String? = null,
    hasPrevChapter: Boolean,
    hasNextChapter: Boolean,
    onPrevChapter: () -> Unit,
    onNextChapter: () -> Unit,
    onPageChanged: (Int) -> Unit,
    onBack: () -> Unit,
    chapters: List<String> = emptyList(),
    currentChapterIndex: Int = 0,
    onSelectChapter: (Int) -> Unit = {},
    pageContent: @Composable (Int, Color, Boolean, (Int, Int, Int) -> Unit) -> Unit
) {
    val context = LocalContext.current
    ReaderSettingsStore.ensureLoaded(context)

    val mode = ReaderSettingsStore.pageTurnMode
    val foldableMode = ReaderSettingsStore.foldableMode
    val spreadStep = ReaderSettingsStore.spreadStep
    val tapSide = ReaderSettingsStore.tapTurnSide
    val background = ReaderSettingsStore.background
    val showPageNumber = ReaderSettingsStore.showPageNumber
    val showReaderTime = ReaderSettingsStore.showReaderTime
    val showReaderBattery = ReaderSettingsStore.showReaderBattery
    val showReaderTitle = ReaderSettingsStore.showReaderTitle
    val keepScreenOn = ReaderSettingsStore.keepScreenOn
    val followSystemBrightness = ReaderSettingsStore.followSystemBrightness
    val brightness = ReaderSettingsStore.brightness
    val contentColor = if (background.isLight) Color(0xFF2B2B2B) else Color.White

    val activity = remember(context) { context.findReaderActivity() }
    var barsVisible by remember { mutableStateOf(false) }
    var sheetVisible by remember { mutableStateOf(false) }
    var catalogVisible by remember { mutableStateOf(false) }

    // 隐藏系统状态栏（保留底部信息）。
    // v2.5.24：状态栏的恢复（show）不再放在这里，改由阅读页容器 ReaderImmersiveBars() 承担。
    // 跨章切换时 ReaderScreen / OnlineReaderScreen 会用 key(章节) 重建本组件，旧实例 onDispose
    // 若先 show、新实例下一帧再 hide，真机上就是「跨章瞬间顶部状态栏闪一下」。
    val view = LocalView.current
    DisposableEffect(Unit) {
        val window = activity?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        controller?.hide(WindowInsetsCompat.Type.statusBars())
        controller?.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        // 只隐藏不恢复：跨章重建期间状态栏始终保持隐藏，不会闪出
        onDispose { }
    }

    // 阅读亮度 / 屏幕常亮
    // v2.5.24：这两个副作用直接改写 window 属性（screenBrightness 的 setAttributes、KEEP_SCREEN_ON 的
    // add/clearFlags），每次执行 WindowManager 都会重新布局窗口，系统借此重新评估系统栏可见性。
    // 它们若留在本组件内，跨章重建时新实例会再执行一遍，真机上就是「跨章瞬间状态栏闪一帧再淡出」。
    // 因此统一上提到章节 key 之外的稳定容器 ReaderImmersiveBars()，跨章期间不再触碰 window 属性。

    if (pages.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(background.color),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("本章没有可阅读的内容", color = contentColor.copy(alpha = 0.75f))
                Spacer(Modifier.height(10.dp))
                Text(
                    "点击返回",
                    color = Color(0xFF0E9A4C),
                    fontSize = 13.sp,
                    modifier = Modifier.clickable { onBack() }
                )
            }
        }
        return
    }

    val pageCount = pages.size
    val continuous = mode == PageTurnMode.VERTICAL
    // 折叠屏：三态设置 + 当前窗口尺寸共同决定是否双页（上下滚动保持单列连续滚动）；
    // 「整屏显示一页」优先级最高，展开态下也强制单页并排
    val configuration = LocalConfiguration.current
    val dualPage = !continuous && spreadStep != SpreadStep.SINGLE_PAGE &&
        FoldableLayout.shouldUseDualPage(
            mode = foldableMode,
            widthDp = configuration.screenWidthDp,
            heightDp = configuration.screenHeightDp
        )
    // 横向页面识别结果：图片解码后回填「该页是否横图（宽 > 高）」。未回填的页按纵向处理，
    // 所以解码未完成时的排版与 v2.1.15 完全一致，解码完成后才按「横图独占一屏」重排。
    val landscapePages = remember(currentChapterIndex, chapterTitle, pageCount) {
        mutableStateMapOf<Int, Boolean>()
    }
    // 一屏并排的页数上限：双页模式 2、整屏单页 1（只有横图起页会再退化为单页）
    val spreadColumns = FoldableLayout.columns(spreadStep, dualPage)
    // 每翻一屏推进的页数：「一次翻两页」的双页排版为 2（点击 / 滑动 / 底栏上一页下一页一次翻两页），
    // 整屏单页排版为 1。v2.1.15 起恢复该口径，只有侧边翻页按钮改走 stepSinglePage 单页步进。
    val stepPages = FoldableLayout.stepPages(spreadStep, dualPage)
    // 槽位规划：纵向页与紧跟其后的横图同屏并排（横图按列宽显示），该横图随后再独占一屏完整重复展示；
    // 只有横图起页才单页独占屏。每屏起页 / 页数一律由规划给出，不再用 page / stepPages 直接推导
    val plan = PageSpread.plan(pageCount, spreadColumns, stepPages) { page ->
        landscapePages[page] == true
    }
    val totalSlots = plan.screenCount + 2
    val startPageIndex = resolveStartPageIndex(initialPage, pageCount)
    val startScreen = plan.screenOf(startPageIndex)
    // initialPage < 0 表示「上一章的最后一页」：落点即末尾内容槽位
    val startSlot = startScreen + 1
    var currentPage by remember(pageCount) { mutableIntStateOf(startPageIndex) }
    // 当前屏实际并排的页数（横图起页独立成屏为 1；纵向页与其后横图并排为 2），页码据此显示「起-止 / 总」
    val visiblePageCount = plan.sizeFrom(currentPage).coerceAtLeast(1)
    // 粘性单页偏移：双页「一次翻两页」排版下整屏槽位只落在规划给出的起页（1-2、3-4…），
    // 侧边按钮「前移一页 / 后移一页」要推进 1 页时无法换槽位，改为让画面整体后移 0..columns-1 页。
    // v2.5.0 起偏移是**粘性**的：对所有屏幕统一生效，一次单页步进后左右顺位整体翻转
    //（左奇右偶 → 左偶右奇）并保持不变，点击 / 滑动 / 底栏整屏翻页也沿用该顺位。
    // 布局规划变化（横图识别结果、单双页切换、页数变化）时偏移归零，避免落到规划外的起页。
    var spreadOffset by remember(pageCount, dualPage, stepPages, plan.signature()) {
        mutableIntStateOf(0)
    }
    // v2.5.21：点击翻页的「逻辑基准页」。
    // 翻页器 / 列表的位置在动画进行中是滞后的（currentPage、firstVisibleItemIndex 仍停在旧屏），
    // 连点时若每次都读当前位置，第二次之后的点击会算出与上一次相同的目标页并被去重，
    // 表现为「连点几次只翻一两次」。这里记住上一次点击已确定的逻辑页作为下一次的基准，
    // 落定值与基准不一致（用户手势滑动、切章、跳转）时立即丢弃，避免沿用过期基准。
    var turnAnchor by remember(pageCount, dualPage, stepPages) { mutableStateOf<Int?>(null) }
    // v2.5.24：退化为「只显示一页」的槽位（-1 表示无）。
    // 侧边按钮「后移一页」把画面起页平移一页后（1-2 → 2-3）再点「上一页」，目标页回到该屏起页；
    // 若仍按并排渲染会把当前屏刚显示过的相邻页再并排一次（又变回 1-2），
    // 所以该屏只渲染目标页一幅，另一侧留黑。
    var soloScreen by remember(pageCount, dualPage, stepPages, plan.signature()) {
        mutableIntStateOf(-1)
    }
    // v2.5.24：当前屏已退化为「只显示一页」时，页码等文案也按该屏实际渲染的一页显示（1 而不是 1-2）
    val soloScreenActive = soloScreen >= 0 && soloScreen == plan.screenOf(currentPage)
    val shownPageCount = if (soloScreenActive) 1 else visiblePageCount
    // 页图解码完成后回传宽高（页下标、宽、高）：宽 > 高即横图，回填后由槽位规划让该页独占一屏。
    // 回填是异步的（首页可能先按纵向并排出现一帧），但页码 / 进度始终以规划后的起页为准。
    val pageSizeReporter: (Int, Int, Int) -> Unit = remember(pageCount, landscapePages) {
        { page, width, height ->
            if (page in 0 until pageCount) {
                landscapePages[page] = PageSpread.isLandscape(width, height)
            }
        }
    }
    // 单页内容包装：把宽高回调固定绑到当前章，调用方无需关心横向页面识别
    val renderPage: @Composable (Int, Color, Boolean) -> Unit = { page, color, fill ->
        pageContent(page, color, fill, pageSizeReporter)
    }

    // 起始位置只在「本章页数确定」时应用一次。
    // 章节切换瞬间 pages 可能还是上一章的列表（在线阅读器换章、页列表晚一帧就绪），
    // 此时按旧页数算出的槽位会被 pager / LazyList 固化下来，导致回到上一章后停不在最后一页。
    // 因此翻页器与列表状态以 pageCount 为 key，页数一变即按新页数重建并重新应用起始落点。
    // 单双页切换（折叠屏展开 / 折叠、手动开关）同样重建，但落点改为当前阅读页，避免跳回章节开头。
    var pagerLandingApplied by remember { mutableStateOf(false) }
    // 槽位规划变化（页数、单双页、翻页步进、横图识别结果）同样重建，落点仍锚定当前阅读页
    val pagerState = key(pageCount, dualPage, stepPages, plan.signature()) {
        val anchorScreen = plan.screenOf(currentPage)
        val landing = if (pagerLandingApplied) anchorScreen + 1 else startSlot
        SideEffect { pagerLandingApplied = true }
        rememberPagerState(
            initialPage = landing.coerceIn(0, totalSlots - 1),
            pageCount = { totalSlots }
        )
    }
    val scope = rememberCoroutineScope()
    val onPageChangedState by rememberUpdatedState(onPageChanged)

    // 上下滚动为连续滚动：LazyColumn 按页堆叠，每页按屏宽等比铺满，不再整屏吸附
    val headerCount = if (continuous && hasPrevChapter) 1 else 0
    val listState = key(pageCount) {
        rememberLazyListState(initialFirstVisibleItemIndex = startPageIndex + headerCount)
    }

    // 连续滚动模式下「最后一页」无法靠 initialFirstVisibleItemIndex 定位：页图异步测量，首帧内容高度
    // 往往还没有撑满，LazyList 会把落点夹到倒数第二页附近。这里在图片测量完成后持续把列表校正到章末，
    // 直到高度稳定（或用户自己开始滚动为止），保证最后一页贴底完整呈现。
    var landingPending by remember(pageCount) { mutableStateOf(continuous && initialPage < 0) }

    // 用户一旦自己滑动/点按滚动区域，立即停止自动校正，避免和用户抢位置
    LaunchedEffect(listState, landingPending) {
        if (!landingPending) return@LaunchedEffect
        listState.interactionSource.interactions.collect { interaction ->
            if (interaction is DragInteraction.Start || interaction is PressInteraction.Press) {
                landingPending = false
            }
        }
    }

    LaunchedEffect(listState, pageCount, headerCount, landingPending) {
        if (!continuous || initialPage >= 0 || !landingPending) return@LaunchedEffect
        snapshotFlow { listState.layoutInfo.totalItemsCount }.first { it > 0 }
        var idleRounds = 0
        while (idleRounds < 30) {
            if (listState.canScrollForward) {
                // 末尾的「下一章 / 本章结束」条是列表最后一项，滚到它即为章末
                listState.scrollToItem(headerCount + pageCount)
                idleRounds = 0
            } else {
                idleRounds++
            }
            if (!landingPending) return@LaunchedEffect // 用户已接手滚动，立即收手
            delay(100)
        }
        // 落点稳定后结束本次校正，避免后续（如切换翻页方式）重新组合时又被拉回章末
        landingPending = false
        // 校正到章末后显式把进度钉在最后一页：底部夹住时首个可见项未必等于末页，避免写入偏小的页码
        if (pageCount > 0 && currentPage != pageCount - 1) {
            currentPage = pageCount - 1
            onPageChangedState(pageCount - 1)
        }
    }

    // 首次进入本页即回传进度（保证只读一页也能被记住）
    LaunchedEffect(startSlot, pageCount) {
        onPageChangedState(startPageIndex.coerceIn(0, pageCount - 1))
    }

    if (continuous) {
        // 连续滚动：以首个可见页作为当前页，滚动即记录进度
        LaunchedEffect(listState, pageCount, headerCount) {
            snapshotFlow {
                Triple(
                    listState.firstVisibleItemIndex,
                    listState.canScrollForward,
                    listState.isScrollInProgress
                )
            }.collectLatest { (first, canScrollForward, scrolling) ->
                // 停在章末时列表被夹到底部，首个可见项未必是最后一页，此时按最后一页记
                val page = if (!canScrollForward && first > headerCount) {
                    pageCount - 1
                } else {
                    (first - headerCount).coerceIn(0, pageCount - 1)
                }
                if (page != currentPage) {
                    currentPage = page
                    onPageChangedState(page)
                }
                // 滚动停下且落点与点击基准不一致：说明画面被手势滑动或跳转改过，
                // 立即丢弃基准，避免下一次点击从过期位置起算
                val pendingAnchor = turnAnchor
                if (!scrolling && pendingAnchor != null && pendingAnchor != page) {
                    turnAnchor = null
                }
            }
        }
    } else {
        // 翻页落定：过渡页仅停留展示章节信息，不再自动切章（需用户点击或划动）；真实页记录进度
        LaunchedEffect(pagerState, pageCount, hasPrevChapter, hasNextChapter) {
            snapshotFlow { pagerState.settledPage }.collectLatest { settled ->
                when {
                    // 已到首章 / 末章，过渡页无相邻章可去：自动回弹到真实页
                    settled <= 0 -> {
                        if (!hasPrevChapter) scope.launch { pagerState.animateScrollToPage(1) }
                    }

                    settled >= totalSlots - 1 -> {
                        if (!hasNextChapter) scope.launch {
                            pagerState.animateScrollToPage(totalSlots - 2)
                        }
                    }

                    else -> {
                        val screen = settled - 1
                        // v2.5.24：落到别的槽位（手势滑动 / 整屏翻页）后，单页屏退化状态失效
                        if (soloScreen >= 0 && soloScreen != screen) soloScreen = -1
                        // 当前阅读页 = 该屏起页 + 单页步进偏移（侧边按钮单页平移后的起页）；
                        // 偏移只属于它记录的槽位，滑到别的槽位时一律按该槽起页落位，
                        // 否则相邻两屏的起页都会被推后一页，出现同一张页面在两侧重复
                        val slotOffset = plan.stickyOffset(screen, spreadOffset)
                        val landed = (plan.startOf(screen) + slotOffset)
                            .coerceIn(0, pageCount - 1)
                        currentPage = landed
                        onPageChangedState(landed)
                        // 落定即收尾：动画已把画面带到实际位置，基准使命完成；
                        // 若落定页与基准不一致，说明这一次是手势滑动 / 跳转 / 切章，
                        // 基准同样作废，避免下一次点击从过期位置起算
                        if (turnAnchor != null) turnAnchor = null
                    }
                }
            }
        }
    }

    // 跳到指定页（翻页 / 连续滚动两种模式统一入口）
    val goToPage: (Int) -> Unit = { page ->
        val target = page.coerceIn(0, pageCount - 1)
        if (continuous) {
            scope.launch { listState.animateScrollToItem(target + headerCount) }
        } else {
            // 定位到目标页所在屏：先清掉单页偏移，保证跳转后该页正好是屏首页。
            // 槽位规划保证每页只落一个槽位（横图恒独占整屏），所以这里落点唯一，
            // 不会落在「并排屏 / 独占屏」两个含同一页的槽位之间
            val screen = plan.screenOf(target)
            spreadOffset = 0
            // 跳转（目录 / 进度）后按该屏完整排版显示，取消之前的单页屏退化
            soloScreen = -1
            scope.launch { pagerState.animateScrollToPage(screen + 1) }
        }
    }

    // 单页翻页（左右两个侧边按钮专用）：每次只前进 / 后退 1 页。
    // 双页「一次翻两页」排版下，先在同屏内平移画面起页（2-3 → 3-4），跨屏时才移动整屏槽位；
    // 连续滚动本身按页推进；到章首 / 章末越界时进入相邻章节。
    val stepSinglePage: (Int) -> Unit = { delta ->
        if (continuous) {
            // 连续滚动按页推进，基准同样优先取上一次步进确定的逻辑页
            val base = turnAnchor?.takeIf { abs(it - currentPage) <= ANCHOR_MAX_DRIFT } ?: currentPage
            val target = base + delta
            when {
                target in 0 until pageCount -> {
                    turnAnchor = target
                    goToPage(target)
                }
                delta > 0 && hasNextChapter -> onNextChapter()
                delta < 0 && hasPrevChapter -> onPrevChapter()
            }
        } else {
            val slot = pagerState.currentPage
            // 当前槽位下标（过渡页夹到首 / 末槽）
            val currentScreen = (slot - 1).coerceIn(0, (plan.screenCount - 1).coerceAtLeast(0))
            // 当前画面起页 = 该槽位规划起页 + 粘性单页偏移；
            // 连点侧边按钮 / 音量键时 pager 位置滞后，基准改取上一次步进已确定的逻辑页
            val shift = plan.stickyOffset(currentScreen, spreadOffset)
            val physicalStart = (plan.startOf(currentScreen) + shift)
                .coerceIn(0, (pageCount - 1).coerceAtLeast(0))
            val currentStart = turnAnchor?.takeIf { abs(it - physicalStart) <= ANCHOR_MAX_DRIFT }
                ?: physicalStart
            // v2.5.20：单页步进改为「真实页 ±1」再换算槽位与偏移。
            // 旧实现在屏首点上一页时目标页落到上一屏，命中「超出 0..columns-1」分支被静默忽略，
            // 表现为「上一页偶尔点了没反应」；现在越屏时直接接续到目标页所属槽位并带上对应偏移，
            // 保证每次点击都确实移动一页。
            val targetPage = currentStart + delta
            when {
                targetPage < 0 -> if (hasPrevChapter) onPrevChapter() else Unit
                targetPage >= pageCount -> if (hasNextChapter) onNextChapter() else Unit
                targetPage == currentStart -> Unit
                else -> {
                    val targetScreen = plan.screenOf(targetPage)
                        .coerceIn(0, (plan.screenCount - 1).coerceAtLeast(0))
                    val screenStart = plan.startOf(targetScreen)
                    val rawShift = targetPage - screenStart
                    // 独占屏（横图 / 整屏单页排版）没有左右顺位，偏移固定 0
                    val targetShift = if (plan.sizeFrom(screenStart) <= 1) 0
                    else rawShift.coerceIn(0, (plan.columns - 1).coerceAtLeast(0))
                    // v2.5.24：从偏移态（本屏起页已被后移一页）往回退到该屏起页时，本屏退化为单页屏，
                    // 只显示目标页一幅、另一侧留黑，不再把当前屏刚显示过的相邻页硬并排出来
                    soloScreen = if (plan.shouldSoloAfterStep(
                            columns = plan.columns,
                            currentShift = shift,
                            delta = delta,
                            targetShift = targetShift,
                            targetIsLandscape = plan.isLandscapePage(targetPage)
                        )
                    ) {
                        targetScreen
                    } else {
                        -1
                    }
                    spreadOffset = targetShift
                    turnAnchor = targetPage
                    currentPage = targetPage
                    onPageChangedState(targetPage)
                    val targetSlot = targetScreen + 1
                    if (targetSlot != pagerState.currentPage) {
                        scope.launch { pagerState.animateScrollToPage(targetSlot) }
                    }
                }
            }
        }
    }

    // 音量键翻页：设置开启时把翻页动作登记到总线，Activity 收到音量键后交给这里消费；
    // 离开阅读页或关闭开关时注销，音量键随即恢复系统调音
    val volumeKeyTurn = ReaderSettingsStore.volumeKeyTurn
    val stepPageState by rememberUpdatedState(stepSinglePage)
    DisposableEffect(volumeKeyTurn) {
        if (volumeKeyTurn) {
            ReaderKeyBus.turnHandler = { forward -> stepPageState(if (forward) 1 else -1) }
        } else {
            ReaderKeyBus.turnHandler = null
        }
        onDispose { ReaderKeyBus.turnHandler = null }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(background.color)
    ) {
        // 阅读区整体放大（长按放大）：长按后整屏内容（双页作为整体）等比放大，
        // 放大态下单指拖动平移、单击还原；未放大时单击仍按左右 1/3 翻页、中间 1/3 开关控制栏
        var readerZoom by remember { mutableFloatStateOf(1f) }
        var readerZoomOffset by remember { mutableStateOf(Offset.Zero) }
        val readerZoomed = readerZoom > READER_ZOOM_RESET
        LaunchedEffect(pageCount, dualPage, spreadStep) {
            readerZoom = 1f
            readerZoomOffset = Offset.Zero
        }

        // 双页模式下捏合由本容器统一处理（见下方手势代码），并排两页作为整体一起缩放，
        // 与长按放大共用同一套 readerZoom / readerZoomOffset；页内不再自行处理手势

        // 自定义布局：开关、节点与版本号（编辑器保存后版本自增，触发手势闭包重建）
        val customLayout = ReaderSettingsStore.customLayoutEnabled
        val layoutNodes = ReaderSettingsStore.layoutNodes
        val layoutVersion = ReaderSettingsStore.layoutVersion

        // 翻页动作（自定义布局的区域点击与默认左右点击区共用）
        val turnPage: (Boolean) -> Unit = { forward ->
            if (continuous) {
                // 连续滚动：按页跳转，越界时进入相邻章。
                // 基准优先取「上一次点击已确定的逻辑页」：滚动位置在动画中滞后，
                // 连点时直接读它会把「上一页」反复算成同一页，看起来像点了没反应
                val visible = listState.firstVisibleItemIndex - headerCount
                val physical = if (visible in 0 until pageCount) visible else currentPage
                val base = turnAnchor?.takeIf { abs(it - physical) <= ANCHOR_MAX_DRIFT } ?: physical
                val target = base + if (forward) 1 else -1
                when {
                    target in 0 until pageCount -> {
                        turnAnchor = target
                        goToPage(target)
                    }
                    forward && hasNextChapter -> onNextChapter()
                    !forward && hasPrevChapter -> onPrevChapter()
                }
            } else {
                val curSlot = pagerState.currentPage.coerceIn(0, (totalSlots - 1).coerceAtLeast(0))
                val curScreen = (curSlot - 1).coerceIn(0, (plan.screenCount - 1).coerceAtLeast(0))
                val shift = plan.stickyOffset(curScreen, spreadOffset)
                val physicalStart = (plan.startOf(curScreen) + shift)
                    .coerceIn(0, (pageCount - 1).coerceAtLeast(0))
                // v2.5.21：连点时 pagerState.currentPage 仍停在旧槽，基准改取上一次点击
                // 已确定的逻辑页，逐次累加才不会丢点；偏离过大（滑动 / 切章）则丢弃
                val base = turnAnchor?.takeIf { abs(it - physicalStart) <= ANCHOR_MAX_DRIFT }
                    ?: physicalStart
                // v2.5.20：整屏翻页以「真实起页」为准——上一页必定落到起页更小的最近一屏，
                // 下一页必定落到起页更大的最近一屏。旧实现只把槽位 ±1，双页幅面下相邻槽位的
                // 起页可能与当前起页相同（画面停在原地），这就是「上一页点了没反应」的来源
                // v2.5.23：翻整屏时沿用当前屏内偏移（前移/后移一页调整过的奇偶），
                // 按「当前起页 ± 本屏并排页数」推进再换算回目标屏内偏移，前后方向都不把偏移清零，
                // 调整后的左右奇偶关系因此保持不变（例如 2-3 后点下一页得 4-5，再点上一页回到 2-3）
                // v2.5.24：退化单页屏（本屏只渲染一页）实际只前进/后退 1 页，
                // 不能按规划的两页推进，否则「只含第 1 页」的屏再点下一页会跳过第 2 页直接到 3-4
                val soloHere = soloScreen == curScreen
                val stepNow = if (soloHere) 1
                else plan.sizeFromSlot(curScreen, spreadOffset)
                    .coerceIn(1, plan.columns.coerceAtLeast(1))
                var stepTarget = base + if (forward) stepNow else -stepNow
                if (!forward && stepTarget < 0 && base > 0) stepTarget = 0
                if (forward && stepTarget >= pageCount && base < pageCount - 1) stepTarget = pageCount - 1
                val stepScreen = if (stepTarget in 0 until pageCount) plan.screenOf(stepTarget) else -1
                val stepScreenStart = if (stepScreen >= 0) plan.startOf(stepScreen) else -1
                // v2.5.24：单页屏的下一个目标页仍属于本屏时（只含第 1 页 → 第 2 页），
                // 允许在原屏内用屏内偏移渲染出 2-3 并排，而不是跳到下一屏漏掉第 2 页
                val staySameScreen = soloHere && stepTarget in 0 until pageCount
                if (stepScreen >= 0 && (stepScreenStart != plan.startOf(curScreen) || staySameScreen)) {
                    // 目标屏是真屏：偏移按目标起页换算，单页屏（横图独占 / 末页落单）没有左右顺位，
                    // 末屏后移会越过页尾时 stickyOffset 同样归一为 0，保证记录页与渲染页一致
                    val desiredShift = (stepTarget - stepScreenStart)
                        .coerceIn(0, (plan.columns - 1).coerceAtLeast(0))
                    val targetShift = plan.stickyOffset(stepScreen, desiredShift)
                    val targetPage = (stepScreenStart + targetShift)
                        .coerceIn(0, (pageCount - 1).coerceAtLeast(0))
                    // v2.5.24：与侧边按钮 / 音量键同一规则——从偏移态（本屏起页被后移一页）往回退到
                    // 该屏起页时，本屏退化为单页屏，只渲染目标页一幅、另一侧留黑
                    soloScreen = if (plan.shouldSoloAfterStep(
                            columns = plan.columns,
                            currentShift = shift,
                            delta = if (forward) 1 else -1,
                            targetShift = targetShift,
                            targetIsLandscape = plan.isLandscapePage(targetPage)
                        )
                    ) {
                        stepScreen
                    } else {
                        -1
                    }
                    spreadOffset = targetShift
                    turnAnchor = targetPage
                    currentPage = targetPage
                    onPageChangedState(targetPage)
                    val targetSlot = stepScreen + 1
                    if (targetSlot != curSlot) scope.launch { pagerState.animateScrollToPage(targetSlot) }
                } else {
                    // 边界回退（章首/章末夹取后仍停在同一屏）：改按起页找相邻屏，
                    // 偏移依旧沿用当前顺位；若沿用后起页没有前移则退回该屏对齐起页
                    val fallbackScreen = if (forward) {
                        (0 until plan.screenCount).firstOrNull { plan.startOf(it) > base }
                    } else {
                        ((plan.screenCount - 1) downTo 0).firstOrNull { plan.startOf(it) < base }
                    }
                    if (fallbackScreen != null) {
                        val fbStart = plan.startOf(fallbackScreen)
                        val fbShift = plan.stickyOffset(fallbackScreen, shift)
                        val candidate = (fbStart + fbShift).coerceIn(0, (pageCount - 1).coerceAtLeast(0))
                        // 沿用顺位后起页没有前移（仍停在当前页）：退回该屏对齐起页，保证一次点击必推进
                        val fbPage = if (candidate == base) fbStart else candidate
                        val fbApplied = if (fbPage == fbStart) 0 else fbShift
                        // v2.5.24：同上，整屏翻回偏移屏起页时退化为单页屏（只显示一方）
                        soloScreen = if (plan.shouldSoloAfterStep(
                                columns = plan.columns,
                                currentShift = shift,
                                delta = if (forward) 1 else -1,
                                targetShift = fbApplied,
                                targetIsLandscape = plan.isLandscapePage(fbPage)
                            )
                        ) {
                            fallbackScreen
                        } else {
                            -1
                        }
                        spreadOffset = fbApplied
                        turnAnchor = fbPage
                        currentPage = fbPage
                        onPageChangedState(fbPage)
                        val targetSlot = fallbackScreen + 1
                        if (targetSlot != curSlot) scope.launch { pagerState.animateScrollToPage(targetSlot) }
                    } else if (forward && hasNextChapter) {
                        onNextChapter()
                    } else if (!forward && hasPrevChapter) {
                        onPrevChapter()
                    }
                }
            }
        }

        // 供最外层手势闭包读取最新翻页逻辑，避免 pointerInput 闭包读到陈旧状态
        val turnPageRef = rememberUpdatedState(turnPage)

        // 手势闭包读取最新状态的快照：pointerInput 的 key 只保留翻页结构相关的量，
        // 避免长按放大触发重组时重启手势协程（重启会丢掉当前按下的手指，导致放大后拖不动）
        val customLayoutState = rememberUpdatedState(customLayout)
        val layoutNodesState = rememberUpdatedState(layoutNodes)
        val tapSideState = rememberUpdatedState(tapSide)

        // 双页（并排两页）模式：捏合手势在阅读容器层统一处理。两页是两个独立可组合项，
        // 双指分别落在左右两页时各自只能拿到一根手指，页内捏合判定永远不成立，
        // 因此把判定提到父节点，两页作为整体一起缩放（与长按放大共用 readerZoom）。
        val pinchEnabled = plan.columns >= 2
        val pinchEnabledState = rememberUpdatedState(pinchEnabled)
        // 捏合放大是持久的（区别于长按「按住放大、松手还原」）：
        // 抬手后保持放大，单指可继续平移，点一下或捏回原始倍率才退出
        var zoomHeldByPinch by remember { mutableStateOf(false) }

        val readerModifier = Modifier
            .fillMaxSize()
            .pointerInput(pageCount, continuous, pinchEnabled) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val canvas = Size(size.width.toFloat(), size.height.toFloat())

                    // 以双指中心为锚点把倍率推进到新倍率，并立即锁定两页的整体变换
                    fun applyPinchZoom(event: PointerEvent) {
                        val zoomChange = event.calculateZoom()
                        if (zoomChange.isNaN() || zoomChange <= 0f) return
                        val current = readerZoom
                        val next = (current * zoomChange).coerceIn(1f, READER_MAX_ZOOM)
                        if (kotlin.math.abs(next - current) < 1e-4f) return
                        val centroid = event.calculateCentroid(useCurrent = true)
                        val center = Offset(canvas.width / 2f, canvas.height / 2f)
                        val moved = readerZoomOffset + (centroid - center) * (1f - next / current)
                        if (next <= READER_ZOOM_RESET) {
                            readerZoom = 1f
                            readerZoomOffset = Offset.Zero
                            zoomHeldByPinch = false
                        } else {
                            readerZoom = next
                            readerZoomOffset = clampReaderZoomOffset(
                                moved,
                                next,
                                canvas.width,
                                canvas.height
                            )
                            zoomHeldByPinch = true
                        }
                        event.changes.forEach { if (it.positionChanged()) it.consume() }
                    }

                    // ① 已在放大态：单指拖动可任意方向（含上下）平移；双指可继续微调倍率
                    if (readerZoom > READER_ZOOM_RESET) {
                        var pinched = false
                        var travelled = 0f
                        var last = down.position
                        while (true) {
                            val event = awaitPointerEvent()
                            val pressed = event.changes.count { it.pressed }
                            if (pressed == 0) break
                            if (pressed >= 2 && pinchEnabledState.value) {
                                applyPinchZoom(event)
                                pinched = true
                                continue
                            }
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (change.changedToUpIgnoreConsumed()) break
                            val delta = change.position - last
                            last = change.position
                            travelled += delta.getDistance()
                            change.consume()
                            readerZoomOffset = clampReaderZoomOffset(
                                readerZoomOffset + delta,
                                readerZoom,
                                canvas.width,
                                canvas.height
                            )
                        }
                        if (pinched) return@awaitEachGesture
                        if (zoomHeldByPinch) {
                            // 捏合产生的放大保持住，只有「点一下」才退出放大
                            if (travelled <= viewConfiguration.touchSlop) {
                                readerZoom = 1f
                                readerZoomOffset = Offset.Zero
                                zoomHeldByPinch = false
                            }
                            return@awaitEachGesture
                        }
                        readerZoom = 1f
                        readerZoomOffset = Offset.Zero
                        return@awaitEachGesture
                    }

                    // ② 单指手势分流：双页模式先判定捏合（双指可能分别落在左右两页，
                    // 只有容器层能同时看到两指）；单页模式只看单指长按。
                    // 两条路径共用同一段事件循环，保证都能拿到真实的抬手事件——
                    // 单页（折叠屏合起后的副屏、窄窗口）此前走 awaitLongPressOrCancellation，
                    // 抬手事件不会被回传，普通点击因此整段被丢弃，表现为副屏点击翻页无响应。
                    var longPressAnchor: Offset? = null
                    val deadline = down.uptimeMillis + viewConfiguration.longPressTimeoutMillis
                    var outcome = 0 // 1 = 捏合，2 = 长按，3 = 抬手 / 滑走
                    var event = currentEvent
                    while (outcome == 0) {
                        val pressed = event.changes.count { it.pressed }
                        val downChange = event.changes.firstOrNull { it.id == down.id }
                        when {
                            pinchEnabledState.value && pressed >= 2 -> outcome = 1
                            downChange == null || !downChange.pressed -> outcome = 3
                            (downChange.position - down.position).getDistance() >
                                viewConfiguration.touchSlop -> outcome = 3
                            downChange.uptimeMillis >= deadline -> outcome = 2
                            else -> {
                                // 静止单指：要么等到长按超时，要么等来新事件（第二指 / 抬手）
                                val remain = (deadline - downChange.uptimeMillis).coerceAtLeast(1L)
                                val next = withTimeoutOrNull(remain) { awaitPointerEvent() }
                                if (next == null) outcome = 2 else event = next
                            }
                        }
                    }
                    val tappedUp = event.changes.firstOrNull { it.id == down.id }?.position
                    if (outcome == 1) {
                        // 捏合：两页作为整体一起缩放，手指全部抬起后结束（倍率保留）
                        applyPinchZoom(event)
                        while (true) {
                            val pinchEvent = awaitPointerEvent()
                            val pressed = pinchEvent.changes.count { it.pressed }
                            if (pressed == 0) break
                            if (pressed >= 2) {
                                applyPinchZoom(pinchEvent)
                            } else {
                                // 松开一指后剩余单指可直接平移
                                val pan = pinchEvent.calculatePan()
                                if (pan != Offset.Zero) {
                                    readerZoomOffset = clampReaderZoomOffset(
                                        readerZoomOffset + pan,
                                        readerZoom,
                                        canvas.width,
                                        canvas.height
                                    )
                                    pinchEvent.changes.forEach {
                                        if (it.positionChanged()) it.consume()
                                    }
                                }
                            }
                        }
                        return@awaitEachGesture
                    }
                    if (outcome == 2) longPressAnchor = tappedUp ?: down.position

                    // ③ 长按放大：以按下点为锚缩放，按住期间上下左右皆可平移，松手立刻还原
                    val anchor = longPressAnchor
                    if (anchor != null) {
                        val scale = READER_LONG_PRESS_ZOOM
                        readerZoom = scale
                        zoomHeldByPinch = false
                        readerZoomOffset = clampReaderZoomOffset(
                            Offset(
                                (anchor.x - canvas.width / 2f) * (1f - scale),
                                (anchor.y - canvas.height / 2f) * (1f - scale)
                            ),
                            scale,
                            canvas.width,
                            canvas.height
                        )
                        var last: Offset = anchor
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (change.changedToUpIgnoreConsumed()) {
                                // 长按结束（松手）：恢复原始大小，不再保持放大态
                                readerZoom = 1f
                                readerZoomOffset = Offset.Zero
                                break
                            }
                            val delta = change.position - last
                            last = change.position
                            change.consume()
                            readerZoomOffset = clampReaderZoomOffset(
                                readerZoomOffset + delta,
                                scale,
                                canvas.width,
                                canvas.height
                            )
                        }
                        return@awaitEachGesture
                    }

                    // ④ 普通点击：抬手且位移未超过阈值才响应
                    if (outcome != 3) return@awaitEachGesture
                    val tap = tappedUp ?: return@awaitEachGesture
                    if ((tap - down.position).getDistance() > viewConfiguration.touchSlop) {
                        return@awaitEachGesture
                    }
                    // 判定画布取手势结束时的实际可用尺寸：折叠 / 展开、窗口缩放、Activity 重建后
                    // 都会重新读取，pointerInput 的 key 不含尺寸，沿用开场快照会落到旧宽度分区
                    val tapCanvas = if (size.width > 0 && size.height > 0) {
                        Size(size.width.toFloat(), size.height.toFloat())
                    } else {
                        canvas
                    }
                    if (customLayoutState.value) {
                        // 自定义布局：按用户定义的区域执行；「上一页 / 下一页」区域的含义随
                        // 设置里的「点击翻页」方向一起翻转（左侧下一页 / 右侧下一页）
                        val hits = ReaderLayout.hitAll(layoutNodesState.value, tap, tapCanvas)
                        val area = hits.firstOrNull { it.isArea }
                        val leftIsNext = tapSideState.value == TapTurnSide.LEFT_NEXT
                        when (area) {
                            ReaderLayoutElement.MENU -> barsVisible = !barsVisible
                            ReaderLayoutElement.PREV -> turnPageRef.value(leftIsNext)
                            ReaderLayoutElement.NEXT -> turnPageRef.value(!leftIsNext)
                            else -> Unit
                        }
                    } else {
                        // 三分区按实际可用宽度等比划分（左区上一页 / 中区呼出控制栏 / 右区下一页）
                        val third = tapCanvas.width / 3f
                        val forward = when {
                            tap.x < third -> tapSideState.value == TapTurnSide.LEFT_NEXT
                            tap.x > tapCanvas.width - third -> tapSideState.value == TapTurnSide.RIGHT_NEXT
                            else -> null
                        }
                        if (forward == null) {
                            barsVisible = !barsVisible
                        } else {
                            turnPageRef.value(forward)
                        }
                    }
                }
            }
            .graphicsLayer {
                clip = true
                scaleX = readerZoom
                scaleY = readerZoom
                translationX = readerZoomOffset.x
                translationY = readerZoomOffset.y
            }

        CompositionLocalProvider(
            LocalReaderZoomed provides readerZoomed,
            LocalReaderPinchHandledByParent provides pinchEnabled
        ) {
        if (continuous) {
                LazyColumn(
                    state = listState,
                    modifier = readerModifier,
                    // 放大态锁住滚动：否则上下拖动会被列表当成滚动消费，画面无法整体平移
                    userScrollEnabled = !readerZoomed
                ) {
                if (hasPrevChapter) {
                    item(key = "chapter-prev") {
                        ChapterJumpBar(
                            text = "上一章：${prevChapterTitle?.takeIf { it.isNotBlank() } ?: "未知章节"}",
                            upward = true,
                            contentColor = contentColor,
                            onClick = onPrevChapter
                        )
                    }
                }
                items(pageCount) { page ->
                    Box(modifier = Modifier.fillMaxWidth()) {
                        renderPage(page, contentColor, true)
                    }
                }
                item(key = "chapter-next") {
                    if (hasNextChapter) {
                        ChapterJumpBar(
                            text = "下一章：${nextChapterTitle?.takeIf { it.isNotBlank() } ?: "未知章节"}",
                            upward = false,
                            contentColor = contentColor,
                            onClick = onNextChapter
                        )
                    } else {
                        ChapterEndBar(contentColor = contentColor)
                    }
                }
            }
        } else {
            HorizontalPager(
                state = pagerState,
                modifier = readerModifier,
                // 放大态锁住翻页滑动：否则左右拖动会翻页而不是平移画面
                userScrollEnabled = !readerZoomed,
                reverseLayout = mode == PageTurnMode.RTL
            ) { slot ->
                SlotContent(
                    slot = slot,
                    totalSlots = totalSlots,
                    pageCount = pageCount,
                    plan = plan,
                    spreadOffset = spreadOffset,
                    soloScreen = soloScreen,
                    rightToLeft = mode == PageTurnMode.RTL,
                    hasPrevChapter = hasPrevChapter,
                    hasNextChapter = hasNextChapter,
                    chapterTitle = chapterTitle,
                    prevChapterTitle = prevChapterTitle,
                    nextChapterTitle = nextChapterTitle,
                    contentColor = contentColor,
                    modifier = Modifier.transitionSwipe(
                        vertical = false,
                        reverse = mode == PageTurnMode.RTL,
                        enabled = (slot == 0 && hasPrevChapter) ||
                            (slot == totalSlots - 1 && hasNextChapter)
                    ) { if (slot == 0) onPrevChapter() else onNextChapter() },
                    pageContent = renderPage,
                )
            }
        }
        }

        // 控制栏隐藏时：底部保留时间（左下）、页码（中）、电量（右下）
        // 启用自定义布局时改由 ReaderLayoutOverlay 按用户摆放的位置绘制
        AnimatedVisibility(
            visible = !barsVisible && !customLayout,
            enter = slideInVertically(initialOffsetY = { it }),
            exit = slideOutVertically(targetOffsetY = { it }),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            ReaderStatusRow(
                page = currentPage + 1,
                pageCount = pageCount,
                pagesPerScreen = shownPageCount,
                showPageNumber = showPageNumber,
                showTime = showReaderTime,
                showBattery = showReaderBattery,
                contentColor = contentColor
            )
        }

        // 屏幕右上角章节名：控制栏隐藏（阅读中）时常驻，控制栏展开时让位给顶栏
        AnimatedVisibility(
            visible = !barsVisible && showReaderTitle && !customLayout,
            enter = slideInVertically(initialOffsetY = { -it }),
            exit = slideOutVertically(targetOffsetY = { -it }),
            modifier = Modifier.align(Alignment.TopEnd)
        ) {
            ReaderTitleBadge(title = chapterTitle)
        }

        // 自定义布局：电量 / 本话标题 / 阅读进度 / 时间 / 设置图标按用户摆放的位置与尺寸渲染
        if (customLayout) {
            ReaderLayoutOverlay(
                nodes = layoutNodes,
                page = currentPage + 1,
                pageCount = pageCount,
                pagesPerScreen = shownPageCount,
                chapterTitle = chapterTitle,
                contentColor = contentColor,
                showPageNumber = showPageNumber,
                showTime = showReaderTime,
                showBattery = showReaderBattery,
                showTitle = showReaderTitle,
                onSettingsClick = { sheetVisible = true }
            )
        }

        // 顶部控制栏：返回键 + 章节名（不限字数，每 15 字换行）+ 设置
        AnimatedVisibility(
            visible = barsVisible,
            enter = slideInVertically(initialOffsetY = { -it }),
            exit = slideOutVertically(targetOffsetY = { -it }),
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Surface(color = Color.Black.copy(alpha = 0.72f)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "返回",
                            tint = Color.White
                        )
                    }
                    // 目录入口：弹出本书章节列表并可跳转
                    if (chapters.isNotEmpty()) {
                        TextButton(onClick = { catalogVisible = true }) {
                            Icon(
                                Icons.AutoMirrored.Filled.List,
                                contentDescription = "目录",
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(2.dp))
                            Text("目录", color = Color.White, fontSize = 13.sp)
                        }
                    }
                    Text(
                        text = wrapTitle(chapterTitle),
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = { sheetVisible = true }) {
                        Icon(
                            Icons.Filled.Settings,
                            contentDescription = "阅读设置",
                            tint = Color.White
                        )
                    }
                }
            }
        }

        // 控制栏显示时：屏幕左右两侧各常驻一个翻页按钮（左侧上一页 / 右侧下一页），
        // 这两个按钮只按「单页」推进（双页排版下为 2-3 → 3-4 的单页平移），
        // 到章首 / 章末时自动进入相邻章节
        AnimatedVisibility(
            visible = barsVisible,
            enter = slideInHorizontally(initialOffsetX = { -it }),
            exit = slideOutHorizontally(targetOffsetX = { -it }),
            modifier = Modifier.align(Alignment.CenterStart)
        ) {
            SideTurnButton(forward = false, onClick = { stepSinglePage(-1) })
        }
        AnimatedVisibility(
            visible = barsVisible,
            enter = slideInHorizontally(initialOffsetX = { it }),
            exit = slideOutHorizontally(targetOffsetX = { it }),
            modifier = Modifier.align(Alignment.CenterEnd)
        ) {
            SideTurnButton(forward = true, onClick = { stepSinglePage(1) })
        }

        // 底部控制栏：可拖动的章节进度条
        AnimatedVisibility(
            visible = barsVisible,
            enter = slideInVertically(initialOffsetY = { it }),
            exit = slideOutVertically(targetOffsetY = { it }),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Surface(color = Color.Black.copy(alpha = 0.72f)) {
                Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = pageLabel(currentPage + 1, pageCount, shownPageCount),
                            color = Color.White,
                            fontSize = 12.sp
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = chapterTitle,
                            color = Color.White.copy(alpha = 0.7f),
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        // v2.1.19：底部「上一页 / 下一页」按钮已移除（与侧边按钮功能重复、且贴屏幕底部
                        // 手势区易误触）。翻页入口只保留屏幕左右两侧的常驻按钮，以及「点击翻页」的左右点击区
                    }
                    // 进度条：单页模式一次一页，双页模式一次一屏（两页）
                    Slider(
                        value = (currentPage + 1).toFloat(),
                        onValueChange = { value ->
                            // 用户直接拖进度条跳页：作废点击基准，避免下一次点击从旧位置起算
                            turnAnchor = null
                            goToPage(value.roundToInt() - 1)
                        },
                        valueRange = 1f..pageCount.toFloat(),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp)
                    )
                }
            }
        }

        // 目录：本书章节列表弹层，点选跳转章节
        if (catalogVisible) {
            val catalogSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            val catalogListState = rememberLazyListState(
                initialFirstVisibleItemIndex = currentChapterIndex.coerceAtLeast(0)
            )
            ModalBottomSheet(
                onDismissRequest = { catalogVisible = false },
                sheetState = catalogSheetState
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 24.dp)
                ) {
                    Text(
                        text = "目录（共 ${chapters.size} 章）",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(6.dp))
                    LazyColumn(
                        state = catalogListState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 420.dp)
                    ) {
                        itemsIndexed(chapters) { index, title ->
                            val isCurrent = index == currentChapterIndex
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        catalogVisible = false
                                        if (!isCurrent) onSelectChapter(index)
                                    }
                                    .padding(vertical = 12.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${index + 1}",
                                    fontSize = 12.sp,
                                    color = if (isCurrent) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.width(34.dp)
                                )
                                Text(
                                    text = title.ifBlank { "第 ${index + 1} 章" },
                                    fontSize = 14.sp,
                                    fontWeight = if (isCurrent) FontWeight.Medium else FontWeight.Normal,
                                    color = if (isCurrent) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                if (isCurrent) {
                                    Text(
                                        text = "当前",
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 阅读器内快捷设置面板
        if (sheetVisible) {
            val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            ModalBottomSheet(
                onDismissRequest = { sheetVisible = false },
                sheetState = sheetState
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 28.dp)
                ) {
                    Text(
                        "阅读设置",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                    ReaderSettingsContent(context)
                }
            }
        }
    }
}

/** 阅读页整体放大的倍率范围与长按放大倍率 */
private const val READER_MAX_ZOOM = 4f
private const val READER_LONG_PRESS_ZOOM = 2f
private const val READER_ZOOM_RESET = 1.01f

/** 阅读页整体放大的平移边界：放大后画面边缘不脱离屏幕 */
private fun clampReaderZoomOffset(offset: Offset, scale: Float, width: Float, height: Float): Offset {
    if (scale <= READER_ZOOM_RESET) return Offset.Zero
    val maxX = (width * (scale - 1f) / 2f).coerceAtLeast(0f)
    val maxY = (height * (scale - 1f) / 2f).coerceAtLeast(0f)
    return Offset(offset.x.coerceIn(-maxX, maxX), offset.y.coerceIn(-maxY, maxY))
}

/** 单页槽位：0 与末尾为跨章哨兵页 */
@Composable
private fun SlotContent(
    slot: Int,
    totalSlots: Int,
    pageCount: Int,
    /** 槽位规划：给出每屏起页与页数（横图独占一屏、纵向图并排两页） */
    plan: SpreadPlan,
    /** 粘性单页偏移：侧边按钮单页平移后所有槽位统一后移的页数（0..columns-1） */
    spreadOffset: Int,
    /** 退化为单页屏的槽位（-1 表示无）：该槽位只渲染起页一幅，另一侧留黑 */
    soloScreen: Int,
    rightToLeft: Boolean,
    hasPrevChapter: Boolean,
    hasNextChapter: Boolean,
    chapterTitle: String,
    prevChapterTitle: String?,
    nextChapterTitle: String?,
    contentColor: Color,
    modifier: Modifier = Modifier,
    pageContent: @Composable (Int, Color, Boolean) -> Unit
) {
    when (slot) {
        0 -> ChapterTransitionPage(
            currentChapterTitle = chapterTitle,
            neighborChapterTitle = prevChapterTitle,
            hasChapter = hasPrevChapter,
            isNext = false,
            modifier = modifier
        )

        totalSlots - 1 -> ChapterTransitionPage(
            currentChapterTitle = chapterTitle,
            neighborChapterTitle = nextChapterTitle,
            hasChapter = hasNextChapter,
            isNext = true,
            modifier = modifier
        )

        else -> {
            // 该屏起页 = 规划给出的槽位起页 + 粘性单页偏移：偏移对每一屏统一生效，
            // 单页平移后左右顺位整体翻转并保持（左奇右偶 → 左偶右奇），不会在下一屏退回原顺位
            // v2.5.24：单页屏退化槽位不接受单页偏移，固定按 1 页渲染
            val soloHere = soloScreen == (slot - 1)
            val slotOffset = if (soloHere) 0 else plan.stickyOffset(slot - 1, spreadOffset)
            val startPage = (plan.startOf(slot - 1) + slotOffset).coerceIn(0, (pageCount - 1).coerceAtLeast(0))
            // 本屏并排页数：横图起页 / 整屏单页排版为 1；两张纵向页并排为 2
            val columns = if (soloHere) 1 else plan.sizeFromSlot(slot - 1, slotOffset)
            if (columns <= 1) {
                // v2.5.23：单页屏按图向区分渲染。
                // - 横向图（宽 > 高）：独占一屏时按整屏铺开显示，横向图在半屏里会被压得太小；
                // - 竖向图单独成屏：仍只占半屏（按并排屏里单独一页的宽高显示，另一半留黑），
                //   落位按页序奇偶（从右往左阅读时偶数页在左半、奇数页在右半），
                //   与并排屏的摆放一致，前后翻页时同一页不会左右跳位。
                // 整屏单页排版（非双页）本身一页就是一屏，走下面的铺满分支。
                if (plan.columns >= 2 && !plan.isLandscapePage(startPage)) {
                    // v2.5.24：退化单页屏（soloHere）固定靠左显示、另一侧留空。
                    // 该类屏只由「偏移态后退 + 整屏翻回」产生，此时该页已是本屏唯一页，
                    // 若再按奇偶落位会与并排屏的左右顺位错开，观感上像半屏画歪。
                    val pageOnRight = if (soloHere) false
                    else if (rightToLeft) startPage % 2 == 0 else startPage % 2 == 1
                    Row(modifier = modifier.fillMaxSize()) {
                        Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                            if (!pageOnRight) pageContent(startPage, contentColor, false)
                        }
                        Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                            if (pageOnRight) pageContent(startPage, contentColor, false)
                        }
                    }
                } else {
                    // 整屏单页排版（非双页）：一页就是一屏，照旧铺满
                    pageContent(startPage, contentColor, false)
                }
            } else {
                // 双页：一屏并排两页，两页之间用细分割线隔开；从右往左阅读时先读页排在右侧。
                // 页序统一由 plan.pagesOfSlot 计算（同一 page 只会出现一次，两栏不可能重复同一页）
                val pages = plan.pagesOfSticky(
                    screen = slot - 1,
                    offset = spreadOffset,
                    rightToLeft = rightToLeft
                )
                Row(modifier = modifier.fillMaxSize()) {
                    pages.forEachIndexed { index, page ->
                        if (index > 0) {
                            Box(
                                modifier = Modifier
                                    .width(1.dp)
                                    .fillMaxHeight()
                                    .background(contentColor.copy(alpha = 0.16f))
                            )
                        }
                        Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                            pageContent(page, contentColor, false)
                        }
                    }
                }
            }
        }
    }
}

/**
 * 跨章过渡页：实打实一整页黑底白字。
 * 第一行「本章节为 XX」，第二行「上一章节为 XX」/「下一章节为 XX」（文案不显示「第 / 话」）；
 * 已到边界时第二行提示「已经是开头 / 结尾」。
 * 过渡页不再自动切章，由用户在页面上点击前进方向或按前进方向划动触发（[transitionSwipe]）。
 */
@Composable
private fun ChapterTransitionPage(
    currentChapterTitle: String,
    neighborChapterTitle: String?,
    hasChapter: Boolean,
    isNext: Boolean,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = transitionLine("本章节", currentChapterTitle),
                color = Color.White,
                fontSize = 17.sp,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = when {
                    !hasChapter -> if (isNext) "已经是结尾" else "已经是开头"
                    else -> transitionLine(
                        if (isNext) "下一章节" else "上一章节",
                        neighborChapterTitle
                    )
                },
                color = Color.White.copy(alpha = 0.85f),
                fontSize = 15.sp,
                textAlign = TextAlign.Center
            )
        }
    }
}

/**
 * 连续滚动模式下的跨章入口：本章开头 / 结尾各一条，
 * 上滑到底或滑到顶即可看到并点击切换相邻章节（连续滚动不再插入整屏过渡页）。
 */
@Composable
private fun ChapterJumpBar(
    text: String,
    upward: Boolean,
    contentColor: Color,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 30.dp, horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = if (upward) "↑ $text" else "$text ↓",
            color = contentColor.copy(alpha = 0.9f),
            fontSize = 14.sp,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "点击切换章节",
            color = contentColor.copy(alpha = 0.55f),
            fontSize = 12.sp
        )
    }
}

/** 连续滚动模式下最后一章的收尾提示 */
@Composable
private fun ChapterEndBar(contentColor: Color) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 40.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = "已经是最后一章",
            color = contentColor.copy(alpha = 0.6f),
            fontSize = 13.sp
        )
    }
}

/** 过渡页文案：`本章节为 XX`（不显示「第 / 话」，且「为」后留一个空格） */
private fun transitionLine(prefix: String, rawTitle: String?): String {
    val cleaned = rawTitle?.trim().orEmpty()
        .replace("第", "")
        .replace("话", "")
        .trim()
    if (cleaned.isEmpty()) return "${prefix}为 未知"
    return "${prefix}为 $cleaned"
}

/**
 * 跨章过渡页的「划动切章」：按前进方向划动超过 [TRANSITION_SWIPE_DP] 即触发 [onTrigger]。
 *
 * 过渡页是翻页器的边界页，pager 无法再滚动，因此这里直接接管拖动手势；
 * 中间点击仍由外层的点击翻页逻辑处理（本手势不消费点击）。
 */
private fun Modifier.transitionSwipe(
    vertical: Boolean,
    reverse: Boolean,
    enabled: Boolean,
    onTrigger: () -> Unit
): Modifier = if (!enabled) {
    this
} else {
    this.pointerInput(vertical, reverse, enabled) {
        val threshold = TRANSITION_SWIPE_DP.dp.toPx()
        // 前进方向：竖向为上划；横向沿用翻页方式（右→左翻页时反向）
        val forward = if (vertical || !reverse) -1f else 1f
        var total = 0f
        var triggered = false
        detectDragGestures(
            onDragStart = {
                total = 0f
                triggered = false
            },
            onDragEnd = {
                total = 0f
                triggered = false
            },
            onDragCancel = {
                total = 0f
                triggered = false
            },
            onDrag = { _, dragAmount ->
                if (triggered) return@detectDragGestures
                total += (if (vertical) dragAmount.y else dragAmount.x) * forward
                if (total >= threshold) {
                    triggered = true
                    onTrigger()
                }
            }
        )
    }
}

/**
 * 控制栏显示时贴在屏幕左右两侧的翻页按钮。
 * 左侧为上一页（[forward] = false）、右侧为下一页（[forward] = true），
 * 半透明深色底保证深浅背景下都清晰可辨，点击即翻页（越界时进入相邻章节）。
 */
@Composable
private fun SideTurnButton(forward: Boolean, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .padding(horizontal = 8.dp)
            .size(width = 52.dp, height = 68.dp)
            .background(Color.Black.copy(alpha = 0.42f), RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = if (forward) Icons.AutoMirrored.Filled.ArrowForward
            else Icons.AutoMirrored.Filled.ArrowBack,
            contentDescription = if (forward) "后移一页" else "前移一页",
            tint = Color.White,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = if (forward) "后移一页" else "前移一页",
            color = Color.White,
            fontSize = 11.sp,
            maxLines = 1
        )
    }
}

/** 屏幕右上角章节名：半透明底保证深浅背景下都可读，超长截断 */
@Composable
private fun ReaderTitleBadge(title: String) {
    Surface(
        color = CLOCK_BG,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.padding(top = 6.dp, end = 12.dp)
    ) {
        Text(
            text = shortTitle(title),
            color = Color.White,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
        )
    }
}

/** 当前时间（HH:mm），对齐分钟边界刷新 */
@Composable
private fun rememberClockText(): String {
    var text by remember { mutableStateOf(formatClock(System.currentTimeMillis())) }
    LaunchedEffect(Unit) {
        while (true) {
            val now = System.currentTimeMillis()
            text = formatClock(now)
            delay(CLOCK_TICK_MS - now % CLOCK_TICK_MS)
        }
    }
    return text
}

private fun formatClock(millis: Long): String =
    SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(millis))

/** 页码文案：双页模式下一屏两页，显示为「首-末 / 总数」 */
private fun pageLabel(page: Int, pageCount: Int, pagesPerScreen: Int): String {
    if (pagesPerScreen <= 1) return "$page / $pageCount"
    val end = (page + pagesPerScreen - 1).coerceAtMost(pageCount)
    return "$page-$end / $pageCount"
}

/** 底部常驻信息：时间（左下）、页码（居中）、电量（右下） */
@Composable
private fun ReaderStatusRow(
    page: Int,
    pageCount: Int,
    pagesPerScreen: Int,
    showPageNumber: Boolean,
    showTime: Boolean = true,
    showBattery: Boolean = true,
    contentColor: Color
) {
    val battery = rememberBatteryLevel()
    val clock = rememberClockText()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (showTime) {
            Text(
                text = clock,
                color = contentColor.copy(alpha = 0.85f),
                fontSize = 11.sp,
                maxLines = 1,
                modifier = Modifier.weight(1f)
            )
        } else {
            Spacer(Modifier.weight(1f))
        }
        if (showPageNumber) {
            Text(
                text = pageLabel(page, pageCount, pagesPerScreen),
                color = contentColor.copy(alpha = 0.85f),
                fontSize = 12.sp
            )
        }
        Row(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (showBattery) {
                Icon(
                    Icons.Filled.BatteryFull,
                    contentDescription = "电量",
                    tint = contentColor.copy(alpha = 0.85f),
                    modifier = Modifier.size(13.dp)
                )
                Spacer(Modifier.width(3.dp))
                Text(
                    text = if (battery >= 0) "$battery%" else "--",
                    color = contentColor.copy(alpha = 0.85f),
                    fontSize = 11.sp
                )
            }
        }
    }
}

/** 章节名截断到 10 字 */
private fun shortTitle(title: String): String {
    val t = title.trim()
    return if (t.length <= BOTTOM_TITLE_MAX) t else t.take(BOTTOM_TITLE_MAX) + "…"
}

/** 章节名每 15 字换行，不限总字数 */
private fun wrapTitle(title: String): String {
    val t = title.trim()
    if (t.isEmpty()) return "阅读中"
    return t.chunked(BAR_TITLE_WRAP).joinToString("\n")
}

@Composable
private fun rememberBatteryLevel(): Int {
    val context = LocalContext.current
    var level by remember { mutableStateOf(-1) }
    DisposableEffect(Unit) {
        fun update(intent: Intent?) {
            val lvl = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
            if (lvl >= 0 && scale > 0) level = (lvl * 100 / scale).coerceIn(0, 100)
        }

        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, intent: Intent?) = update(intent)
        }
        val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        val sticky = runCatching {
            ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        }.getOrNull()
        update(sticky)
        onDispose { runCatching { context.unregisterReceiver(receiver) } }
    }
    return level
}

private fun applyStageBrightness(activity: Activity?, followSystem: Boolean, value: Float) {
    val window = activity?.window ?: return
    val attrs = window.attributes
    attrs.screenBrightness = if (followSystem) {
        WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
    } else {
        value
    }
    window.attributes = attrs
}

private fun Context.findReaderActivity(): Activity? {
    var ctx: Context? = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

/**
 * v2.5.24：阅读页「沉浸式状态栏」容器。
 *
 * 阅读器跨章（读上一章 / 下一章）会在 ReaderScreen / OnlineReaderScreen 中用 key(章节) 重建 ReaderStage，
 * 旧实例 onDispose 里恢复状态栏、新实例下一帧再隐藏，真机上就会出现「跨章瞬间顶部状态栏闪一下」。
 * 把状态栏的隐藏/恢复上提到章节 key 之外的这个稳定容器后，跨章重建期间状态栏始终保持隐藏，
 * 只有真正退出阅读页时才恢复。
 */
@Composable
fun ReaderImmersiveBars(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val view = LocalView.current
    val activity = remember(context) { context.findReaderActivity() }
    // v2.5.24：亮度与屏幕常亮由本容器统一维护（容器在章节 key 之外，跨章不会重建、不会重复改写 window 属性）
    val followSystemBrightness = ReaderSettingsStore.followSystemBrightness
    val brightness = ReaderSettingsStore.brightness
    val keepScreenOn = ReaderSettingsStore.keepScreenOn
    DisposableEffect(activity, view, followSystemBrightness, brightness, keepScreenOn) {
        val window = activity?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        // v2.5.24：除 InsetsController 外，再补一层窗口级 legacy 全屏标志（挂在 decorView 上）。
        // InsetsController.hide 是视图层的一次性请求，跨章时整棵 ReaderStage 被 key 卸载重建，
        // 重建窗口期内窗口内容被清空，ViewRootImpl 重新布局时会把系统栏可见性重新评估，
        // 真机上表现为状态栏出现并按约 0.3s 淡出。decorView 的 systemUiVisibility 不随子组件重建丢失，
        // 并且在每次 layout 后重新应用一次，可覆盖跨章重建的窗口期。
        val decor = window?.decorView
        val appliedFlags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
            View.SYSTEM_UI_FLAG_FULLSCREEN
        val layoutListener = View.OnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
            if (v.systemUiVisibility != appliedFlags) v.systemUiVisibility = appliedFlags
        }
        decor?.let {
            it.systemUiVisibility = appliedFlags
            it.addOnLayoutChangeListener(layoutListener)
        }
        // 亮度与常亮也在这里统一应用：它们会改写 window 属性，留在 ReaderStage 里会随跨章重建重复执行
        if (keepScreenOn) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        applyStageBrightness(activity, followSystemBrightness, brightness)
        controller?.hide(WindowInsetsCompat.Type.statusBars())
        controller?.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        onDispose {
            // 只有退出阅读页时才恢复状态栏；跨章重建不会走到这里
            decor?.removeOnLayoutChangeListener(layoutListener)
            decor?.systemUiVisibility = View.SYSTEM_UI_FLAG_VISIBLE
            controller?.show(WindowInsetsCompat.Type.statusBars())
            // 亮度与屏幕常亮同样在这里才恢复，避免跨章重建时改写 window 属性触发状态栏重新显示
            applyStageBrightness(activity, true, 1f)
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }
    ReaderStatusBarGuard {
        content()
    }
}

/**
 * v2.5.24：阅读页根容器，任何触摸（点击翻页 / 滑动翻页）后立即再次隐藏状态栏。
 *
 * 真机上系统会在每次触摸后重新显示一次状态栏并以约 0.3s 淡出，阅读页里表现为「翻页瞬间顶部闪一下」，
 * 跨章切换（由触摸触发）时最明显。这里在指针事件的 Initial 阶段旁路监听（不消费事件，不影响翻页手势），
 * 在系统绘制之前再次请求隐藏，避免状态栏被画出来。
 */
@Composable
private fun ReaderStatusBarGuard(content: @Composable () -> Unit) {
    val view = LocalView.current
    val context = LocalContext.current
    val activity = remember(context) { context.findReaderActivity() }
    val window = activity?.window
    val controller = remember(window, view) { window?.let { WindowCompat.getInsetsController(it, view) } }
    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(controller) {
                val c = controller ?: return@pointerInput
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent(PointerEventPass.Initial)
                        c.hide(WindowInsetsCompat.Type.statusBars())
                    }
                }
            }
    ) {
        content()
    }
}
