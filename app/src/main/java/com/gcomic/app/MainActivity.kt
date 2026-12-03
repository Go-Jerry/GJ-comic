package com.gcomic.app

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.zIndex
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.ImportContacts
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Recommend
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.gcomic.app.data.CacheManager
import com.gcomic.app.ui.NavBarState
import com.gcomic.app.ui.screens.BlockedWordsScreen
import com.gcomic.app.ui.screens.CustomLayoutEditorScreen
import com.gcomic.app.data.DownloadManager
import com.gcomic.app.data.HistoryItem
import com.gcomic.app.data.ReaderKeyBus
import com.gcomic.app.data.ReaderSettingsStore
import com.gcomic.app.data.SearchRequest
import com.gcomic.app.data.UpdateChecker
import com.gcomic.app.data.online.Http
import com.gcomic.app.data.online.RepoStore
import com.gcomic.app.data.online.SourceLogin
import com.gcomic.app.data.online.SourceStore
import com.gcomic.app.ui.components.AppNoticeHost
import com.gcomic.app.ui.components.AppUpdateHost
import com.gcomic.app.ui.screens.AboutScreen
import com.gcomic.app.ui.screens.BookshelfScreen
import com.gcomic.app.ui.screens.CacheSettingsScreen
import com.gcomic.app.ui.screens.CategoryScreen
import com.gcomic.app.ui.screens.DetailScreen
import com.gcomic.app.ui.screens.DiscoverScreen
import com.gcomic.app.ui.screens.SearchBackState
import com.gcomic.app.ui.screens.DownloadScreen
import com.gcomic.app.ui.screens.OnlineCommentsScreen
import com.gcomic.app.ui.screens.OnlineDetailScreen
import com.gcomic.app.ui.screens.OnlineReaderScreen
import com.gcomic.app.ui.screens.ProfileScreen
import com.gcomic.app.ui.screens.ReaderScreen
import com.gcomic.app.ui.screens.ReaderSettingsScreen
import com.gcomic.app.ui.screens.RecommendScreen
import com.gcomic.app.ui.screens.SourceLoginScreen
import com.gcomic.app.ui.screens.SourceManagerScreen
import com.gcomic.app.ui.screens.SplitDetailScaffold
import com.gcomic.app.ui.screens.SplitListPane
import com.gcomic.app.ui.screens.SplitOrigin
import com.gcomic.app.ui.screens.SplitTarget
import com.gcomic.app.ui.screens.WebPageScreen
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import com.gcomic.app.ui.components.LocalCoverGridColumns
import com.gcomic.app.ui.components.rememberCoverGridColumns
import com.gcomic.app.ui.screens.SPLIT_LIST_WEIGHT
import com.gcomic.app.ui.screens.rememberSplitLayoutEnabled
import com.gcomic.app.ui.theme.GComicTheme
import kotlinx.coroutines.launch
import com.gcomic.app.ui.components.Rdw
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.ImportContacts
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Search
import com.gcomic.app.ui.ReaderWindowBars

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 允许）
        // App 内嵌 WebView 做本地调试（只有通过 adb ）?devtools 端口转发到本机才能访问，
        // 用于排查「站点页面白）
        // 加载失败」，不涉及账号数据外传）
        // 只在调试包打弢）
        // WebView 远程调试，正式包不开（开启等于把网页上下文暴露给 adb）
        val debuggable = (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
        if (debuggable) android.webkit.WebView.setWebContentsDebuggingEnabled(true)
        // v2.5.25: bind the window-level immersion state machine before any content is set
        ReaderWindowBars.bind(this)
        Http.init(applicationContext)
        CacheManager.init(applicationContext)
        // 提前读取本地设置：启动缓存检查需要用到。）
        // 缓存空间警告容量））?
        ReaderSettingsStore.ensureLoaded(applicationContext)
        // 读取图源管理偏好（勾）
        // / 移除 / 导入）并刷新图源注册）?
        SourceStore.ensureLoaded(applicationContext)
        SourceLogin.ensureLoaded(applicationContext)
        // 读取「添加仓库。）
        // 登记的 Mihon / TachiyomiSY 仓库及其扩展条目（登记可见，暂不可运行）
        RepoStore.ensureLoaded(applicationContext)
        // 读取已下载章节记录，供下载管理页与离线阅读使用（下载不计入缓存空间）
        DownloadManager.ensureLoaded(applicationContext)
        setContent {
            GComicTheme {
                AppRoot()
            }
        }
    }

    /**
     * 音量键翻页：弢）
      * 启该设置且当前有阅读器登记了翻页动作时，音量）?下键转为上一）?下一页，
     * 并吞掉按键事件避免顺带改系统音量；其余情况（未开启。）
      * 不在阅读页）照常交还系统））?
      */
    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (event?.repeatCount == 0 && ReaderSettingsStore.volumeKeyTurn) {
            when (keyCode) {
                KeyEvent.KEYCODE_VOLUME_UP ->
                    if (ReaderKeyBus.requestTurn(forward = true)) return true
                KeyEvent.KEYCODE_VOLUME_DOWN ->
                    if (ReaderKeyBus.requestTurn(forward = false)) return true
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onResume() {
        super.onResume()
        // Return to foreground: the system re-shows the bars, restore immersion immediately.
        ReaderWindowBars.reinforce()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // Window refocused (navigation transition, unlock, activity switch): the frame where the
        // status bar is most likely to come back. Reinforce here, before it can be drawn.
        if (hasFocus) ReaderWindowBars.reinforce()
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        val handled = super.dispatchTouchEvent(ev)
        // A swipe can pull the bars out temporarily; put them back as soon as the finger lifts.
        when (ev.actionMasked) {
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> ReaderWindowBars.reinforce()
        }
        return handled
    }
}

private data class TabItem(val route: String, val label: String, val icon: ImageVector)

// 底部导航顺序：推荐、分类、搜索、书架、我的（应用启动停留在「阅读设置」里配置的启动页面，默认书架）
private val tabs = listOf(
    TabItem("recommend", "推荐", Icons.Outlined.Explore),
    TabItem("category", "分类", Icons.Outlined.Category),
    TabItem("search", "搜索", Icons.Outlined.Search),
    TabItem("bookshelf", "书架", Icons.Outlined.ImportContacts),
    TabItem("profile", "我的", Icons.Outlined.Person)
)

private val tabRoutes = tabs.map { it.route }

/**
 * 在线详情路由。`split` 为分栏来源（推荐 / 分类 / 搜索 / 书架），为空表示整屏详情）
  * * 折叠屏展弢）态下详情页会据此把屏幕分成））左列表 + 右详情））两栏））? * `shelfTab` 为点击时书架扢）在的页签）? 历史 / 1 收藏 / 2 朢）近更新，-1 表示不带），
 * 供分屏左栏重建时还原到原页签，避免点完历史或朢）
  * 近更新就跳回收藏页））?
  */
private fun onlineDetailRoute(
    sourceId: String,
    pathWord: String,
    split: String = "",
    shelfTab: Int = -1
): String {
    val base = "online_detail/$sourceId/${Uri.encode(pathWord)}"
    if (split.isEmpty()) return base
    return if (shelfTab < 0) "$base?split=$split" else "$base?split=$split&tab=$shelfTab"
}

/** 本地详情路由，[split] 语义同上（书）
 * / 历史里的本地收藏书籍）?
 */
private fun localDetailRoute(comicId: String, split: String = "", shelfTab: Int = -1): String {
    val base = "detail/${Uri.encode(comicId)}"
    if (split.isEmpty()) return base
    return if (shelfTab < 0) "$base?split=$split" else "$base?split=$split&tab=$shelfTab"
}

/**
 * 底导收起时纯下滑的距离（不做任何缩放）。
 * 导航条高 56dp、距屏幕底 30dp，合计 86dp；条内每项为「20dp 图标 + 6dp 间隙 + 16dp 文字行高（14sp）」，
 * 内容合计 42dp，居中排布后上下留白各 7dp：图标位于条内 7~27dp、文字位于 33~49dp。
 * 下沉 56dp 后条内 0~30dp 仍在屏内：图标整行完整可见（下方还留 3dp），文字已落到屏幕外（并在收起时淡出）。
 * 系统导航栏占位（navBarBottomInset）另外叠加，否则有手势条/导航栏的设备图标会重新被遮住。
 */
private val NAV_BAR_COLLAPSE_SHIFT = 56.dp

/** 从当）
 * Context 向上找到宿主 Activity（用于在启动页再按返回时逢）出软件）
 */
private fun Context.findActivity(): Activity? {
    var ctx: Context? = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

@Composable
fun AppRoot() {
    val navController = rememberNavController()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route

    // 启动页面：进）
    // App 时停留在设置页，本次会话内保持不变（改了设置下次启动生效）?
        val startRoute = remember { ReaderSettingsStore.startPage.route }

    // 当前详情页携带的分栏来源：分栏内再跳转（如。）
    // 在其它图源找这部漫画）））时沿用，
    // 分栏内的跳转不写回上次所在位置：带 split 参数的路由只用于当场渲染，
    // 避免点一次分栏内的跳转就把「上次所在页」记成整屏详情
    val currentSplitOrigin = backStackEntry?.arguments?.getString("split").orEmpty()

    // 底导显隐口径：路由去掉 query 参数后再比对，带参路由（online_detail/...?split=bookshelf）
    // 不会被误判成「非 Tab 页」
    val currentRouteBase = currentRoute?.substringBefore("?")
    // 沉浸式全屏页（阅读 / EPUB）：状态栏灰条、底部导航、分栏右栏都要让位，
    // 否则双页分屏态点阅读会进不去全屏阅读页（阅读页被塞进收窄的左栏、底导还压在阅读页上）
    val immersiveRoute = currentRoute.orEmpty().let {
        it.startsWith("online_reader") || it.startsWith("reader") || it.startsWith("epub")
    }

    // v2.5.25: immersion is driven by the route, not by the reader page's own composition, so the
    // status bar is already hidden before the reader appears and comes back only after leaving it.
    // SideEffect aligns the window state before the first frame (deep link / process recreation),
    // so the reader route never even gets one frame with the status bar showing.
    SideEffect {
        if (immersiveRoute && !ReaderWindowBars.immersive) ReaderWindowBars.enterImmersive()
    }
    LaunchedEffect(immersiveRoute) {
        if (immersiveRoute) ReaderWindowBars.enterImmersive() else ReaderWindowBars.exitImmersive()
    }

    val inTabRoute = currentRouteBase != null && currentRouteBase in tabRoutes
    // 分栏来源本身就是 Tab 列表页（推荐/分类/搜索/书架）：此时左栏就是这张 Tab 的内容，
    // 底导必须照常显示，否则展开态分栏会看不到底部导航栏
    // rememberSplitLayoutEnabled 与真正的分栏判定同口径：折叠态即便带 split 参数
    // 也仍是整屏详情（底导照旧隐藏）
    val splitLayoutActive = rememberSplitLayoutEnabled(currentSplitOrigin)
    val splitTabOrigin = currentSplitOrigin.takeIf { splitLayoutActive && it in tabRoutes }
    val showTabBar = (inTabRoute || splitTabOrigin != null) && !immersiveRoute

    // 分栏能力探测：只看折叠屏展开态（与具体来源无关，取任一已知来源即可）。
    // 展开态下「点漫画进详情」不再跳转到详情路由，而是在当前 Tab 之上浮出右栏，
    // 这样左栏就是底下那张仍在使用的 Tab 页面本身——不重建，滚动位置/分类筛选/搜索结果
    // 全都原地保留，不会刷新也不会回到顶部。
    val splitCapable = rememberSplitLayoutEnabled(SplitOrigin.RECOMMEND)
    // 浮出的右栏当前展示的书籍；为空表示没有展开分栏
    var splitOverlayTarget by remember { mutableStateOf<SplitTarget?>(null) }
    // 右栏（双页分屏浮层）真正占屏的条件：有分栏能力且当前有浮层目标，并且当前不是沉浸式全屏页。
    // 阅读页必须让右栏整块退出——否则 NavHost 仍被收窄到左侧 44%，阅读页就会被塞进左侧小窗外框
    val splitPaneVisible = splitCapable && splitOverlayTarget != null && !immersiveRoute
    // 底层 Tab 页在分栏时按「双页分屏」的每行封面数排布（只露出左侧 44%）
    val fullWidthGridColumns = rememberCoverGridColumns()

    // 在线详情内容：整屏详情与分栏右栏共用同一份，跨源跳转沿用当前分栏来源
    val onlineDetailContent: @Composable (String, String) -> Unit = { sourceId, pathWord ->
        OnlineDetailScreen(
            sourceId = sourceId,
            pathWord = pathWord,
            onBack = { ReaderWindowBars.exitImmersive(); navController.popBackStack() },
            onRead = { comic, chapter, groupName, page ->
                // v2.5.25: hide the status bar BEFORE the reader route is pushed
                ReaderWindowBars.enterImmersive()
                navController.navigate(
                    "online_reader/${comic.sourceId}/${Uri.encode(comic.pathWord)}/${chapter.uuid}" +
                        "?title=${Uri.encode(chapter.name)}" +
                        "&group=${Uri.encode(groupName)}" +
                        "&page=$page"
                )
            },
            onSearch = { searchSourceId, keyword ->
                SearchRequest.set(searchSourceId, keyword)
                navController.navigate("search")
            },
            onOpenComments = { comic ->
                navController.navigate(
                    "online_comments/${comic.sourceId}/${Uri.encode(comic.pathWord)}" +
                        "?title=${Uri.encode(comic.title)}"
                )
            },
            onOpenComic = { otherSourceId, otherPathWord ->
                navController.navigate(
                    onlineDetailRoute(otherSourceId, otherPathWord, currentSplitOrigin)
                )
            }
        )
    }

    // 本地详情内容（书）
    // / 历史里的本地收藏、已下载书籍）：整屏详情与分栏右栏共）?
val localDetailContent: @Composable (String) -> Unit = { comicId ->
        DetailScreen(
            comicId = comicId,
            onBack = { ReaderWindowBars.exitImmersive(); navController.popBackStack() },
            onRead = { comic, index, page ->
                // v2.5.25: hide the status bar BEFORE the reader route is pushed
                ReaderWindowBars.enterImmersive()
                navController.navigate("reader/${Uri.encode(comic.id)}/$index?page=$page")
            },
            onSearch = { searchSourceId, keyword ->
                SearchRequest.set(searchSourceId, keyword)
                navController.navigate("search")
            }
        )
    }

    // 打开漫画详情：折叠屏展开态下浮出右栏（左栏保持原样），否则照旧跳整屏详情页
    fun openComicDetail(origin: String, target: SplitTarget, shelfTab: Int = -1) {
        if (splitCapable) {
            splitOverlayTarget = target
            return
        }
        when (target) {
            is SplitTarget.Online ->
                navController.navigate(onlineDetailRoute(target.sourceId, target.pathWord, origin, shelfTab))

            is SplitTarget.Local ->
                navController.navigate(localDetailRoute(target.comicId, origin, shelfTab))
        }
    }

    // 返回键：搜索页有结果时先回空白搜索页，空白搜索页再返回回到设定的启动页；
    // 其余主页面内连按两次返回逢）
    // 出软件；详情等子页面返回上一层，朢）终回到主页面
    var lastBackAt by remember { mutableStateOf(0L) }
    BackHandler(enabled = inTabRoute) {
        if (currentRoute == "search" && SearchBackState.showingResults) {
            // 第一步：清空回空白搜索页（留在搜索页）
            // SearchBackState.requestReset()
            return@BackHandler
        }
        if (currentRoute == "search" && startRoute != "search") {
            // 第二步：空白搜索页再返回）
            // 回到设置的启动页
            navController.navigate(startRoute) {
                popUpTo(startRoute) { saveState = true }
                launchSingleTop = true
                restoreState = true
            }
            return@BackHandler
        }
        val now = System.currentTimeMillis()
        val gap = now - lastBackAt
        if (gap in 1L..2000L) {
            context.findActivity()?.finish()
        } else {
            lastBackAt = now
            Toast.makeText(context, "再按一次返回键退出软件", Toast.LENGTH_SHORT).show()
        }
    }

    // 每次打开软件棢）
    // 查一次缓存占用：只有书籍内容页（阅读）缓存参与警告容量判）?
    var overflowCacheBytes by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(Unit) {
        val used = CacheManager.readerBytes(context)
        val limit = ReaderSettingsStore.cacheWarnMb.toLong() * 1024L * 1024L
        if (used > limit) overflowCacheBytes = used

        // 自动清理旧阅读缓存：弢）
        // 启后按保留天数由旧到新删除过期阅读图片，封面等缓存不受影）?
if (ReaderSettingsStore.autoCleanCache) {
            CacheManager.clearOldPageImages(context, ReaderSettingsStore.cacheKeepDays)
        }

        // 每天首次打开软件：检查书架在线收藏是否有更新（驱动封面红点与置顶排序）
        // UpdateChecker.ensureLoaded(context)
        if (!UpdateChecker.checkedToday(context)) {
            UpdateChecker.checkDaily(context)
        }
    }

    // 底部导航栏高度压缩：容器高度在上一版基础上由 62dp 再收窄到 56dp，
    // 图标与文字间距同时由 12dp 减半到 6dp（图标 20dp、文字行高 16sp 不变，上下留白各 7dp，文字不会被裁）；
    // 系统导航栏的底部占位单独叠加在压缩后的高度之外，避免压缩后与系统栏重叠。
        val navBarBottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    // 底导随滚动收放：内容还能继续滚动时才收起；收起后不整条消失，
    // 收起后屏幕底端留一条能露出整行导航图标的小白条（整体只下沉 NAV_BAR_COLLAPSE_SHIFT）
    var navBarCollapsed by remember { mutableStateOf(false) }

    // 切换 Tab（路由进入任丢）
    // 主页面，含分栏详情）时强制展弢）底导，滚动收起的状））不跨页面残）?
    LaunchedEffect(currentRoute, showTabBar) {
        if (showTabBar) navBarCollapsed = false
    }

    // 承载页面判定自身内容不可滚动时（空。）
    // 页、条目不足一屏）请求展开底导
    LaunchedEffect(NavBarState.expandRequest) {
        if (NavBarState.expandRequest > 0) navBarCollapsed = false
    }

    // 收起目标位移 = 标定）
    // + 系统导航栏占位：保证只有图标那一排留在屏幕内
    val navBarCollapseTarget = NAV_BAR_COLLAPSE_SHIFT + navBarBottomInset
    val navBarCollapseShift = animateDpAsState(
        targetValue = if (navBarCollapsed) navBarCollapseTarget else 0.dp,
        animationSpec = tween(durationMillis = 220),
        label = "navBarCollapse"
    )
    val navScrollConnection = remember {
        object : NestedScrollConnection {
            // 只在「内容真的被滚动消费」时收放；页面不能滚动时 consumed 恒为 0，底导不）
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset {
                if (consumed.y < -4f) {
                    // 向上滑。）
                    // 内容继续前）?）?收起
                    navBarCollapsed = true
                } else if (consumed.y > 4f) {
                    // 向下滑。）
                    // 内容回逢） ）?恢复
                    navBarCollapsed = false
                } else if (available.y != 0f) {
                    // 有滑动量却没被内容消费：不可滚动页面或已到列表首）
                    // ）?底导必须出现在屏幕上
                    navBarCollapsed = false
                }
                return Offset.Zero
            }
        }
    }

    // 顶栏贴顶：Scaffold 会按系统栏给内容留出顶部空白（状态栏/挖孔区），这块空白此前
    // 露出窗口默认深色背景，折叠屏展开、折叠或直板机上都会显示成顶栏上方多出一条深色带。
    // 这里在同一区域补一条与顶栏同色的灰条，让灰条从屏幕最顶端连续铺到顶栏下沿；
    // 高度直接取系统栏 inset，展开/折叠切换、横竖屏变化时会自动重新测量。
    // v2.4.2：灰条改用 zIndex 置于所有页面之上——各页 Scaffold 自带白色 containerColor，
    // 会把根布局的灰条盖住（此前只有「我的」页内容区带内边距，所以只有它露出灰条）。
    // 覆盖层只在状态栏 inset 高度内绘制，页面内容按 inset 下移，不会遮挡顶栏；
    // 阅读页为沉浸式全屏（状态栏隐藏、inset 归零），这里直接跳过，避免切页时闪一条灰边。
    Box(modifier = Modifier.fillMaxSize()) {
        // 应用更新：启动静默检查 + 发现新版本/下载进度/安装提示的全局对话框
        AppUpdateHost()
        AppNoticeHost()
        if (!immersiveRoute) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsTopHeight(WindowInsets.statusBars)
                    .background(Rdw.TopBar)
                    .zIndex(1f)
            )
        }
        Scaffold(
            containerColor = Color.Transparent,
        ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = innerPadding.calculateTopPadding())
                .nestedScroll(navScrollConnection)
        ) {
            // 分栏浮出右栏时，底层 Tab 页按「双页分屏」每行封面数排布：
            // 左栏只露出 44% 宽，按整屏列数排会让封面被裁成一条边
            CompositionLocalProvider(
                LocalCoverGridColumns provides
                    if (splitPaneVisible) ReaderSettingsStore.gridColumnsSplit else fullWidthGridColumns
            ) {
            NavHost(
                navController = navController,
                startDestination = startRoute,
                // 底导为浮层：内容贯穿到屏幕底部，胶囊外可透视下层内容
                // 分栏浮出右栏时收窄到左栏宽度：列表页本身不重建，滚动位置 / 分类 / 搜索原样保留
                // 阅读页这类沉浸全屏页出现时右栏让位，这里恢复整屏（否则阅读页会被塞进左栏小窗）
                modifier = if (splitPaneVisible) {
                    Modifier.fillMaxHeight().fillMaxWidth(SPLIT_LIST_WEIGHT)
                } else {
                    Modifier.fillMaxSize()
                }
            ) {
            composable("recommend") {
                RecommendScreen(
                    onOpenLogin = { sourceId -> navController.navigate("source_login/$sourceId") },
                    onOpenComic = { source, pathWord ->
                    // 站内页面点漫画：带正确的图源与漫画标识跳本软件详情页）
                    // // 折叠屏展弢）
                    // 态带上来源，详情页改为））左列表 + 右详情））分）?
openComicDetail(
                        SplitOrigin.RECOMMEND, SplitTarget.Online(source.id, pathWord)
                    )
                })
            }
            composable("category") {
                CategoryScreen(
                    onOpenLogin = { sourceId -> navController.navigate("source_login/$sourceId") },
                    onOpenComic = { source, pathWord ->
                    openComicDetail(
                        SplitOrigin.CATEGORY, SplitTarget.Online(source.id, pathWord)
                    )
                })
            }
            composable("bookshelf") {
                // 记住用户当前扢）
                // 在页签（历史 / 收藏 / 朢）近更新），带进详情路由，
                // 折叠屏分屏时左栏据此还原到同丢）
                // 页，不会跳回收藏）?
var shelfTabState by rememberSaveable { mutableStateOf(1) }
                BookshelfScreen(
                    onComicClick = { comic ->
                        openComicDetail(
                            SplitOrigin.BOOKSHELF, SplitTarget.Local(comic.id), shelfTabState
                        )
                    },
                    onOnlineComicClick = { comic ->
                        openComicDetail(
                            SplitOrigin.BOOKSHELF,
                            SplitTarget.Online(comic.sourceId, comic.pathWord),
                            shelfTabState
                        )
                    },
                    onHistoryClick = { item: HistoryItem ->
                        if (item.isLocal) {
                            openComicDetail(
                                SplitOrigin.BOOKSHELF, SplitTarget.Local(item.comicId), shelfTabState
                            )
                        } else {
                            openComicDetail(
                                SplitOrigin.BOOKSHELF,
                                SplitTarget.Online(item.sourceId, item.comicId),
                                shelfTabState
                            )
                        }
                    },
                    initialTab = shelfTabState,
                    onTabChange = { shelfTabState = it }
                )
            }
            composable("search") {
                DiscoverScreen(
                    onOpenLogin = { sourceId -> navController.navigate("source_login/$sourceId") },
                    onOpenComic = { comic ->
                        openComicDetail(
                            SplitOrigin.SEARCH, SplitTarget.Online(comic.sourceId, comic.pathWord)
                        )
                    },
                    onOpenWeb = { url, title ->
                        navController.navigate("web?url=${Uri.encode(url)}&title=${Uri.encode(title)}")
                    }
                )
            }
            composable("profile") {
                ProfileScreen(
                    onOpenReaderSettings = { navController.navigate("reader_settings") },
                    onOpenDownloads = { navController.navigate("downloads") },
                    onOpenSources = { navController.navigate("sources") },
                    onOpenCache = { navController.navigate("cache") }
                )
            }
            composable("sources") {
                SourceManagerScreen(
                    onBack = { ReaderWindowBars.exitImmersive(); navController.popBackStack() },
                    onOpenLogin = { sourceId -> navController.navigate("source_login/$sourceId") },
                    onOpenWeb = { url, title ->
                        navController.navigate("web?url=${Uri.encode(url)}&title=${Uri.encode(title)}")
                    }
                )
            }
            composable("web?url={url}&title={title}") { entry ->
                val pageUrl = entry.arguments?.getString("url").orEmpty()
                WebPageScreen(
                    url = pageUrl,
                    title = entry.arguments?.getString("title").orEmpty(),
                    // 哔咔这类「先过引导页 / 线路弹窗才有内容」的站点：按域名注入通道脚本）
                    // // 由页面内只做点击（点网页版。。。）
                    // 线路））关过期提示），不填表不提交
                    script = SourceLogin.webChannelScript(pageUrl).orEmpty(),
                    onBack = { ReaderWindowBars.exitImmersive(); navController.popBackStack() }
                )
            }
            composable("source_login/{sourceId}") { entry ->
                SourceLoginScreen(
                    sourceId = entry.arguments?.getString("sourceId").orEmpty(),
                    onBack = { ReaderWindowBars.exitImmersive(); navController.popBackStack() }
                )
            }
            composable("about") {
                AboutScreen(onBack = { ReaderWindowBars.exitImmersive(); navController.popBackStack() })
            }
            composable("reader_settings") {
                ReaderSettingsScreen(
                    onBack = { ReaderWindowBars.exitImmersive(); navController.popBackStack() },
                    onOpenBlockedWords = { navController.navigate("blocked_words") },
                    onOpenLayoutEditor = { navController.navigate("reader_layout") }
                )
            }

            composable("reader_layout") {
                CustomLayoutEditorScreen(onBack = { ReaderWindowBars.exitImmersive(); navController.popBackStack() })
            }

            composable("blocked_words") {
                BlockedWordsScreen(onBack = { ReaderWindowBars.exitImmersive(); navController.popBackStack() })
            }

            composable("cache") {
                CacheSettingsScreen(onBack = { ReaderWindowBars.exitImmersive(); navController.popBackStack() })
            }
            composable("downloads") {
                DownloadScreen(
                    onBack = { ReaderWindowBars.exitImmersive(); navController.popBackStack() },
                    onRead = { sourceId, pathWord, _, groupName, uuid, chapterName ->
                        // v2.5.25: hide the status bar BEFORE the reader route is pushed
                        ReaderWindowBars.enterImmersive()
                        navController.navigate(
                            "online_reader/$sourceId/${Uri.encode(pathWord)}/$uuid" +
                                "?title=${Uri.encode(chapterName)}" +
                                "&group=${Uri.encode(groupName)}" +
                                "&page=0"
                        )
                    }
                )
            }
            composable(
                route = "online_detail/{sourceId}/{pathWord}?split={split}&tab={tab}",
                arguments = listOf(
                    navArgument("sourceId") { type = NavType.StringType },
                    navArgument("pathWord") { type = NavType.StringType },
                    navArgument("split") {
                        type = NavType.StringType
                        defaultValue = ""
                    },
                    navArgument("tab") {
                        type = NavType.IntType
                        defaultValue = -1
                    }
                )
            ) { entry ->
                val detailSourceId = entry.arguments?.getString("sourceId") ?: ""
                val detailPathWord = Uri.decode(entry.arguments?.getString("pathWord") ?: "")
                val splitOrigin = entry.arguments?.getString("split").orEmpty()
                val splitShelfTab = entry.arguments?.getInt("tab") ?: -1

                if (rememberSplitLayoutEnabled(splitOrigin)) {
                    // 折叠屏展弢）
                    // ：左栏保留刚才点击的列表页（窄栏 2 本一行），右栏显示被点书）?
var splitTarget by remember(entry) {
                        mutableStateOf<SplitTarget>(
                            SplitTarget.Online(detailSourceId, detailPathWord)
                        )
                    }
                    SplitDetailScaffold(
                        listPane = {
                            SplitListPane(
                                origin = splitOrigin,
                                initialTab = splitShelfTab,
                                onOpenOnline = { sourceId, pathWord ->
                                    splitTarget = SplitTarget.Online(sourceId, pathWord)
                                },
                                onOpenLocal = { comicId ->
                                    splitTarget = SplitTarget.Local(comicId)
                                },
                                onOpenWeb = { url, title ->
                                    navController.navigate(
                                        "web?url=${Uri.encode(url)}&title=${Uri.encode(title)}"
                                    )
                                }
                            )
                        },
                        detailPane = {
                            when (val target = splitTarget) {
                                is SplitTarget.Online ->
                                    onlineDetailContent(target.sourceId, target.pathWord)

                                is SplitTarget.Local -> localDetailContent(target.comicId)
                            }
                        }
                    )
                } else {
                    // 折叠（非展开）状态：维持原有整屏详情
                    onlineDetailContent(detailSourceId, detailPathWord)
                }
            }
            composable(
                route = "online_comments/{sourceId}/{pathWord}?title={title}",
                arguments = listOf(
                    navArgument("sourceId") { type = NavType.StringType },
                    navArgument("pathWord") { type = NavType.StringType },
                    navArgument("title") {
                        type = NavType.StringType
                        defaultValue = ""
                    }
                )
            ) { entry ->
                OnlineCommentsScreen(
                    sourceId = entry.arguments?.getString("sourceId") ?: "",
                    pathWord = Uri.decode(entry.arguments?.getString("pathWord") ?: ""),
                    comicTitle = Uri.decode(entry.arguments?.getString("title") ?: ""),
                    onBack = { ReaderWindowBars.exitImmersive(); navController.popBackStack() },
                    onOpenLogin = { commentSourceId ->
                        // 复用已有的网页登录页；返回本页后 ON_RESUME 自动刷新登录）
                        // navController.navigate("source_login/$commentSourceId")
                    },
                    onOpenWeb = { url, title ->
                        // 该评论来源没有可读的评论接口时，用内嵌浏览器打开站点自己的同名漫画页
                        navController.navigate("web?url=${Uri.encode(url)}&title=${Uri.encode(title)}")
                    }
                )
            }
            composable(
                route = "online_reader/{sourceId}/{pathWord}/{chapterUuid}" +
                    "?title={title}&group={group}&page={page}",
                arguments = listOf(
                    navArgument("sourceId") { type = NavType.StringType },
                    navArgument("pathWord") { type = NavType.StringType },
                    navArgument("chapterUuid") { type = NavType.StringType },
                    navArgument("title") {
                        type = NavType.StringType
                        defaultValue = ""
                    },
                    navArgument("group") {
                        type = NavType.StringType
                        defaultValue = ""
                    },
                    navArgument("page") {
                        type = NavType.IntType
                        defaultValue = 0
                    }
                )
            ) { entry ->
                OnlineReaderScreen(
                    sourceId = entry.arguments?.getString("sourceId") ?: "",
                    pathWord = Uri.decode(entry.arguments?.getString("pathWord") ?: ""),
                    chapterUuid = entry.arguments?.getString("chapterUuid") ?: "",
                    chapterTitle = entry.arguments?.getString("title") ?: "",
                    groupName = Uri.decode(entry.arguments?.getString("group") ?: ""),
                    initialPage = entry.arguments?.getInt("page") ?: 0,
                    onBack = { ReaderWindowBars.exitImmersive(); navController.popBackStack() }
                )
            }
            composable(
                route = "detail/{comicId}?split={split}&tab={tab}",
                arguments = listOf(
                    navArgument("comicId") { type = NavType.StringType },
                    navArgument("split") {
                        type = NavType.StringType
                        defaultValue = ""
                    },
                    navArgument("tab") {
                        type = NavType.IntType
                        defaultValue = -1
                    }
                )
            ) { entry ->
                val comicId = Uri.decode(entry.arguments?.getString("comicId") ?: "")
                val splitOrigin = entry.arguments?.getString("split").orEmpty()
                val splitShelfTab = entry.arguments?.getInt("tab") ?: -1

                if (rememberSplitLayoutEnabled(splitOrigin)) {
                    // 折叠屏展弢）
                    // ：左栏保留书架（或历史）页，右栏显示本地书籍详情
                    var splitTarget by remember(entry) {
                        mutableStateOf<SplitTarget>(SplitTarget.Local(comicId))
                    }
                    SplitDetailScaffold(
                        listPane = {
                            SplitListPane(
                                origin = splitOrigin,
                                initialTab = splitShelfTab,
                                onOpenOnline = { sourceId, pathWord ->
                                    splitTarget = SplitTarget.Online(sourceId, pathWord)
                                },
                                onOpenLocal = { id ->
                                    splitTarget = SplitTarget.Local(id)
                                },
                                onOpenWeb = { url, title ->
                                    navController.navigate(
                                        "web?url=${Uri.encode(url)}&title=${Uri.encode(title)}"
                                    )
                                }
                            )
                        },
                        detailPane = {
                            when (val target = splitTarget) {
                                is SplitTarget.Online ->
                                    onlineDetailContent(target.sourceId, target.pathWord)

                                is SplitTarget.Local -> localDetailContent(target.comicId)
                            }
                        }
                    )
                } else {
                    // 折叠（非展开）状态：维持原有整屏详情
                    localDetailContent(comicId)
                }
            }
            composable(
                route = "reader/{comicId}/{chapterIndex}?page={page}",
                arguments = listOf(
                    navArgument("comicId") { type = NavType.StringType },
                    navArgument("chapterIndex") { type = NavType.IntType },
                    navArgument("page") {
                        type = NavType.IntType
                        defaultValue = 0
                    }
                )
            ) { entry ->
                val comicId = Uri.decode(entry.arguments?.getString("comicId") ?: "")
                val chapterIndex = entry.arguments?.getInt("chapterIndex") ?: 0
                ReaderScreen(
                    comicId = comicId,
                    chapterIndex = chapterIndex,
                    initialPage = entry.arguments?.getInt("page") ?: 0,
                    onBack = { ReaderWindowBars.exitImmersive(); navController.popBackStack() }
                )
            }
            }
            }

            // ------------------------------------------------ 分栏右侧详情（浮层）
            // 左栏留空，底下就是仍在使用中的那张 Tab 页面本身：不重建，滚动位置、
            // 分类筛选、搜索结果全部原地保留，点封面进详情也不会刷新、更不会回到顶部。
            // 右侧只盖住 56% 宽，淡入淡出不改布局；切换底部导航时状态被清空，
            // 新页面不会带出上一次的右侧详情。
            val overlayTarget = splitOverlayTarget
            // 阅读页等沉浸全屏页占屏时右栏整块退出（不是淡出后仍占位），阅读页由此获得整屏宽度
            if (splitPaneVisible && overlayTarget != null) {
                BackHandler { splitOverlayTarget = null }
                Row(modifier = Modifier.fillMaxSize()) {
                    // 左侧让给下面的 Tab 页（它自己已收窄到 44%），这里只占位不消费触摸
                    Spacer(
                        modifier = Modifier
                            .fillMaxWidth(SPLIT_LIST_WEIGHT)
                            .fillMaxHeight()
                    )
                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .fillMaxHeight()
                            .background(Rdw.Line)
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .background(Color.White)
                            // 底部给悬浮导航胶囊留出空间（条高 56dp + 距底 30dp + 8dp 余量）
                            .padding(bottom = 94.dp + navBarBottomInset)
                    ) {
                        val closePane: () -> Unit = { splitOverlayTarget = null }
                        when (overlayTarget) {
                            is SplitTarget.Online -> OnlineDetailScreen(
                                sourceId = overlayTarget.sourceId,
                                pathWord = overlayTarget.pathWord,
                                onBack = closePane,
                                onRead = { comic, chapter, groupName, page ->
                                    // v2.5.25: hide the status bar BEFORE the reader route is pushed
                                    ReaderWindowBars.enterImmersive()
                                    navController.navigate(
                                        "online_reader/${comic.sourceId}/${Uri.encode(comic.pathWord)}/${chapter.uuid}" +
                                            "?title=${Uri.encode(chapter.name)}" +
                                            "&group=${Uri.encode(groupName)}" +
                                            "&page=$page"
                                    )
                                },
                                onSearch = { searchSourceId, keyword ->
                                    // 从右栏跳到搜索页：先收起分栏，否则搜索页会被右栏盖住
                                    splitOverlayTarget = null
                                    SearchRequest.set(searchSourceId, keyword)
                                    navController.navigate("search")
                                },
                                onOpenComments = { comic ->
                                    navController.navigate(
                                        "online_comments/${comic.sourceId}/${Uri.encode(comic.pathWord)}" +
                                            "?title=${Uri.encode(comic.title)}"
                                    )
                                },
                                onOpenComic = { otherSourceId, otherPathWord ->
                                    // 右栏内跨源跳转：仍然换右栏，左栏纹丝不动
                                    splitOverlayTarget =
                                        SplitTarget.Online(otherSourceId, otherPathWord)
                                }
                            )

                            is SplitTarget.Local -> DetailScreen(
                                comicId = overlayTarget.comicId,
                                onBack = closePane,
                                onRead = { comic, index, page ->
                                    // v2.5.25: hide the status bar BEFORE the reader route is pushed
                                    ReaderWindowBars.enterImmersive()
                                    navController.navigate("reader/${Uri.encode(comic.id)}/$index?page=$page")
                                },
                                onSearch = { searchSourceId, keyword ->
                                    splitOverlayTarget = null
                                    SearchRequest.set(searchSourceId, keyword)
                                    navController.navigate("search")
                                }
                            )
                        }
                    }
                }
            }

                if (showTabBar) {
                    // 稿件：悬浮白底圆角导航块（左）
                    // 20dp），高度 40dp）?                    // 向下滚动时整体纯下滑（只）
                    // offset y，不做任何缩放），向上滚动恢复，动画 220ms
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(
                                start = Rdw.PageMargin,
                                end = Rdw.PageMargin,
                                bottom = 30.dp + navBarBottomInset
                            )
                            .offset(y = navBarCollapseShift.value)
                            // 收起时只做位移、不做淡出与缩放：屏幕底端留一条白条，整行图标留在屏幕内
                            .height(56.dp)
                            .shadow(8.dp, RoundedCornerShape(20.dp), clip = false)
                            .clip(RoundedCornerShape(20.dp))
                            .background(Color.White)
                            .border(1.dp, Rdw.Line, RoundedCornerShape(20.dp))
                    ) {
                        // 导航项为「图标 + 文字」上下排布；选中项绿色、未选中灰色，图标在文字上方
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(56.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            tabs.forEach { tab ->
                                // 分栏详情下，高亮左栏对应的那）
                                // Tab（左栏正是该 Tab 的列表）
                                val isSelected = currentRouteBase == tab.route ||
                                    splitTabOrigin == tab.route
                                // 收起时文字淡出，避免小条上残留半截文字
                                val navBarLabelAlpha by animateFloatAsState(
                                    targetValue = if (navBarCollapsed) 0f else 1f,
                                    animationSpec = tween(220),
                                    label = "navBarLabelAlpha"
                                )
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                        .clickable {
                                            // 切分页即收起分栏：新页面不应残留上一次的右侧详情
                                            splitOverlayTarget = null
                                            navController.navigate(tab.route) {
                                                popUpTo(startRoute) { saveState = true }
                                                launchSingleTop = true
                                                restoreState = true
                                            }
                                        },
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    // 标记改用该导航项自身的图标（原 3dp 绿点）：选中绿色、未选中灰色
                                    Icon(
                                        imageVector = tab.icon,
                                        contentDescription = tab.label,
                                        tint = if (isSelected) Rdw.Green else Rdw.Gray,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    // 图标与文字间距：12dp 收窄到 6dp（约减半）
                                    Spacer(Modifier.height(6.dp))
                                    // 收起时文字淡出：条内只留一行图标完整露在屏幕内
                                    Text(
                                        text = tab.label,
                                        fontSize = 14.sp,
                                        lineHeight = 16.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                        color = if (isSelected) Rdw.Green else Rdw.Gray,
                                        modifier = Modifier.alpha(navBarLabelAlpha)
                                    )
                                }
                            }
                        }
                    }
                }
        }
    }
    }

    // 缓存占用超出警告容量：本次启动提示一次，可清理或取消
    overflowCacheBytes?.let { used ->
        AlertDialog(
            onDismissRequest = { overflowCacheBytes = null },
            title = { Text("缓存空间不足") },
            text = {
                Text(
                    "阅读缓存已占用 ${used / (1024L * 1024L)} MB，已超过警告容量 " +
                        "${ReaderSettingsStore.cacheWarnMb} MB。清理后再次阅读霢）要重新下载图片；" +
                        "封面与网页缓存不受影响，可在「缓存管理」中单独清理。"
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    overflowCacheBytes = null
                    scope.launch {
                        val freed = CacheManager.clearReader(context)
                        Toast.makeText(
                            context,
                            "已清理 ${freed / (1024L * 1024L)} MB 缓存",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }) { Text("清理缓存") }
            },
            dismissButton = {
                TextButton(onClick = { overflowCacheBytes = null }) { Text("取消") }
            }
        )
    }
}
