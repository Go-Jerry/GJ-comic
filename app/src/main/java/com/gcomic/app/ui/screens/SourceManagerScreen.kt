package com.gcomic.app.ui.screens

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gcomic.app.data.Favorites
import com.gcomic.app.data.online.PendingSource
import com.gcomic.app.data.online.RepoExtensionSource
import com.gcomic.app.data.online.RepoStore
import com.gcomic.app.data.online.SourceLogin
import com.gcomic.app.data.online.SourceStatus
import com.gcomic.app.data.online.SourceStore
import com.gcomic.app.data.online.script.VeneraComicSource
import com.gcomic.app.data.online.js.VeneraSourceSettings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import com.gcomic.app.ui.components.*
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.zIndex

/**
 * 图源管理页：
 * - 列表分两段：「仓库」列出已添加的 Mihon / TachiyomiSY 仓库（可整体删除，删除时一并移除其条目），
 *   以及仓库登记的扩展条目；「图源」列出内置图源 + 本地 JSON 导入的图源 + 仓库条目，每行右侧勾选框控制启用；
 * - 右上角依次为「删除」「添加」「全选」：「添加」弹文本输入框填写仓库网址（提示结尾应为 index.min.json），
 *   提交后拉取该 index.min.json 解析并持久化仓库及其条目，条目默认不勾选；
 * - 需要登录的图源（包子漫画 / 哔咔 / G站 / 哔哩哔哩）在条目下方显示「已登录 / 未登录」，
 *   并提供「登录」（内置 WebView 打开站点登录页，见 [SourceLoginScreen]）与「退出登录」（清除已保存 Cookie）；
 * - 仅维护图源登记关系与启用偏好，不涉及本地漫画文件。
 *
 * ⚠️ 能力边界（如实标注）：仓库里的扩展是独立的 .apk 插件，GJ comic 没有插件加载器，
 * 因此这些条目只做登记展示，列表中标注「待实现」，搜索 / 阅读会返回明确提示，不会伪装成可用图源。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SourceManagerScreen(
    onBack: () -> Unit,
    onOpenLogin: (String) -> Unit,
    /** 打开图源的官网页面（App 内网页视图）：用于接口不可解析但站点可访问的图源 */
    onOpenWeb: (url: String, title: String) -> Unit = { _, _ -> }
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val revision = SourceStore.revision
    val repoRevision = RepoStore.revision
    val loginRevision = SourceLogin.revision
    val sources = remember(revision, repoRevision) { SourceStore.visible(context) }

    // ---------------------------------------------------------------- 图源拖动排序
    // 拖动期间用本地可变列表即时交换相邻两项，松手时把最终顺序写入 SourceStore 持久化
    val listState = rememberLazyListState()
    val sourceItems = remember { SourceStore.visible(context).toMutableStateList() }
    var draggingId by remember { mutableStateOf<String?>(null) }
    var dragOffset by remember { mutableStateOf(0f) }
    // v2.5.30：拖动项中心的视口坐标（滚出屏幕时的兜底基准）与边缘自动滚动协程
    var dragFingerY by remember { mutableStateOf(0f) }
    // 手指累计位移（不参与滚动补偿），用来锁定拖动方向，避免滚动补偿让方向判断来回翻转
    var dragPointerY by remember { mutableStateOf(0f) }
    var dragScrollJob by remember { mutableStateOf<Job?>(null) }

    // 图源增删 / 勾选 / 仓库变化后同步本地顺序；拖动进行中不同步，避免打断手势
    LaunchedEffect(revision, repoRevision) {
        if (draggingId != null) return@LaunchedEffect
        val fresh = SourceStore.visible(context)
        if (fresh.map { it.id } != sourceItems.map { it.id }) {
            sourceItems.clear()
            sourceItems.addAll(fresh)
        }
    }

    /** 松手落位：把当前顺序写入偏好并自增 revision，推荐 / 分类 / 搜索页下拉随即同步 */
    fun finishDrag() {
        val order = sourceItems.map { it.id }
        dragScrollJob?.cancel()
        dragScrollJob = null
        draggingId = null
        dragOffset = 0f
        dragPointerY = 0f
        SourceStore.saveOrder(context, order)
    }

    /**
     * 与相邻图源行比较中线：拖动项中心越过邻居中线即交换，做到跟手不跳。
     * 交换后把 [dragOffset] 反向补上邻居行高，使条目视觉位置不突变。
     */
    fun reorderStep() {
        val id = draggingId ?: return
        var index = sourceItems.indexOfFirst { it.id == id }
        if (index < 0) return
        var guard = 0
        while (guard++ < 8) {
            val info = listState.layoutInfo
            val me = info.visibleItemsInfo.firstOrNull { it.key == id } ?: break
            val centerY = me.offset + me.size / 2f + dragOffset
            val step = if (dragPointerY < 0f) -1 else 1
            val neighbourId = sourceItems.getOrNull(index + step)?.id ?: break
            val neighbour = info.visibleItemsInfo.firstOrNull { it.key == neighbourId } ?: break
            val crossed =
                if (step > 0) centerY > neighbour.offset + neighbour.size / 2f
                else centerY < neighbour.offset + neighbour.size / 2f
            if (!crossed) break
            val moved = sourceItems[index]
            sourceItems[index] = sourceItems[index + step]
            sourceItems[index + step] = moved
            dragOffset += if (step > 0) -neighbour.size.toFloat() else neighbour.size.toFloat()
            index += step
        }
    }

    /**
     * v2.5.30：拖动期间持续检测拖动项是否贴住列表上下边缘，贴边就以与越界距离成正比的速度滚动列表，
     * 从而把条目拖到当前屏幕之外（跨页）。用手指停止移动时也持续滚动，不再依赖手势事件驱动。
     */
    fun startEdgeAutoScroll() {
        dragScrollJob?.cancel()
        dragScrollJob = scope.launch {
            while (isActive) {
                delay(16)
                val id = draggingId ?: break
                // 先用上一帧的最新布局校正顺序，再决定是否滚动
                reorderStep()
                val info = listState.layoutInfo
                // 直接用手指的视口坐标判定贴边：条目中心相对手指有偏差，用它判定会明显滞后
                val centerY = dragFingerY
                // 边缘感应区按视口高度取比例：手指拖到屏幕上下沿附近就算贴边，不必精确压到列表端点
                val viewport = (info.viewportEndOffset - info.viewportStartOffset).toFloat()
                // 上边缘感应区放宽一些：列表顶部到状态栏之间还有标题/按钮区，手指贴到最上沿时
                // 拖动项的视口坐标仍离顶端较远，感应区太小会拖不动
                val topEdge = info.viewportStartOffset + (viewport * 0.26f).coerceIn(120f, 420f)
                val bottomEdge = info.viewportEndOffset - (viewport * 0.18f).coerceIn(80f, 280f)
                // 越界越深滚得越快，单帧最多 44px（约 2700px/s，一秒多滚一屏半），够跨页又不至于甩飞
                val delta = when {
                    centerY < topEdge -> -(((topEdge - centerY) * 0.45f).coerceIn(8f, 44f))
                    centerY > bottomEdge -> ((centerY - bottomEdge) * 0.45f).coerceIn(8f, 44f)
                    else -> 0f
                }
                if (delta == 0f) continue
                val consumed = listState.scrollBy(delta)

                // 列表滚动会让拖动项跟着位移，这里反向补回，保证它始终贴在手指上
                if (consumed != 0f) dragOffset += consumed
            }
        }
    }

    val repos = remember(repoRevision) { RepoStore.repos(context) }
    val removedBuiltIn = remember(revision) { SourceStore.removedBuiltInCount(context) }
    val checkedIds = remember(revision, repoRevision) {
        sources.filter { SourceStore.isChecked(context, it.id) }.map { it.id }.toSet()
    }

    // v2.0.27：各图源下的收藏数量。数据取自 Favorites 的可观察列表（OnlineComic.sourceId 为图源标识），
    // 收藏增删后该列表变化会自动触发重组，统计值随之刷新；某图源没有收藏时计为 0。
    Favorites.ensureLoaded(context)
    val favoriteCountBySource = Favorites.items
        .groupingBy { it.sourceId }
        .eachCount()

    var deleteMode by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<Set<String>>(emptySet()) }
    var confirmDelete by remember { mutableStateOf(false) }
    var showAddRepo by remember { mutableStateOf(false) }
    var repoToDelete by remember { mutableStateOf<RepoStore.Repo?>(null) }
    var logoutTarget by remember { mutableStateOf<String?>(null) }
    // 脚本图源设置面板：点「设置」时把图源与其设置项结构一起带出来，弹窗按结构生成控件
    var settingsTarget by remember { mutableStateOf<Pair<VeneraComicSource, String>?>(null) }

    // 脚本图源导入（照 Venera「自行添加图源」：粘贴脚本或选 .js 文件，落盘即可用）
    var showScriptImport by remember { mutableStateOf(false) }
    var scriptDraft by remember { mutableStateOf("") }
    var scriptError by remember { mutableStateOf("") }
    val pickScript = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty()
            }.onSuccess { txt ->
                if (txt.isBlank()) scriptError = "选中的文件内容为空" else {
                    scriptDraft = txt
                    scriptError = ""
                }
            }.onFailure { scriptError = "读取文件失败：${it.message ?: "未知错误"}" }
        }
    }

    fun exitDeleteMode() {
        deleteMode = false
        pendingDelete = emptySet()
    }

    Scaffold(
        topBar = {
            SetPageTopBar(
                onBack = { if (deleteMode) exitDeleteMode() else onBack() },
                trailing = {
                    // 「删除 / 添加 / 全选」进一步收紧：
                    // 去掉 Material 默认的 48dp 最小触摸区（LocalMinimumInteractiveComponentSize），
                    // 内边距压到 2dp，勾选框 24dp，三个选项基本贴在一起
                    val actionPadding = PaddingValues(horizontal = 2.dp)
                    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
                        if (deleteMode) {
                            TextButton(
                                onClick = { confirmDelete = true },
                                enabled = pendingDelete.isNotEmpty(),
                                contentPadding = actionPadding
                            ) {
                                Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(1.dp))
                                Text("删除(${pendingDelete.size})", fontSize = 14.sp)
                            }
                            TextButton(
                                onClick = { exitDeleteMode() },
                                contentPadding = actionPadding
                            ) {
                                Text("取消", fontSize = 14.sp)
                            }
                        } else {
                            TextButton(
                                onClick = { deleteMode = true; pendingDelete = emptySet() },
                                contentPadding = actionPadding
                            ) {
                                Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(1.dp))
                                Text("删除", fontSize = 14.sp)
                            }
                            TextButton(
                                onClick = { showAddRepo = true },
                                contentPadding = actionPadding
                            ) {
                                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(1.dp))
                                Text("添加", fontSize = 14.sp)
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                // 勾选框收窄到 24dp，避免默认触摸区把「添加」与「全选」拉得太开
                                Checkbox(
                                    checked = sources.isNotEmpty() && checkedIds.size == sources.size,
                                    onCheckedChange = { SourceStore.setAllChecked(context, it) },
                                    modifier = Modifier.size(24.dp), colors = CheckboxDefaults.colors(checkedColor = Rdw.Green, checkmarkColor = Color.White, uncheckedColor = Rdw.LGray))
                                Text("全选", fontSize = 14.sp)
                            }
                        }
                    }
                
                }
            )
        }
    ) { padding ->
        // v2.0.27：页面标题移出滚动容器，固定在屏幕顶部；仅下方列表随滚动
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            Column(Modifier.padding(horizontal = 16.dp)) {
                SetPageTitle(if (deleteMode) "选择要删除的图源" else "图源管理")
                Spacer(Modifier.height(4.dp))
            }
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
            if (!deleteMode) {
                item(key = "venera_script_entry") {
                    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("脚本图源", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = Rdw.Ink)
                                Text(
                                    "导入 .js 图源脚本后与内置图源同权使用",
                                    fontSize = 12.sp,
                                    color = Rdw.Gray
                                )
                            }
                            TextButton(
                                onClick = {
                                    scriptError = ""
                                    showScriptImport = true
                                },
                                contentPadding = PaddingValues(horizontal = 2.dp)
                            ) {
                                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(1.dp))
                                Text("导入", fontSize = 14.sp)
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        HorizontalDivider(color = Rdw.LGray)
                    }
                }
            }
            if (removedBuiltIn > 0 && !deleteMode) {
                item(key = "restore_builtin") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "已从列表移除 $removedBuiltIn 个内置图源",
                            fontSize = 12.sp,
                            color = Rdw.Gray,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { SourceStore.restoreBuiltIn(context) }) {
                            Text("恢复", fontSize = 13.sp)
                        }
                    }
                }
            }

            if (repos.isNotEmpty()) {
                item(key = "repo_title") { SectionTitle("仓库（${repos.size}）") }
                items(repos, key = { "repo:${it.id}" }) { repo ->
                    RepoRow(
                        repo = repo,
                        deletable = !deleteMode,
                        onDelete = { repoToDelete = repo }
                    )
                }
            }

            item(key = "source_title") { SectionTitle("图源（${sources.size}）") }

            if (sources.isEmpty()) {
                item(key = "empty") {
                    Text(
                        text = "暂无图源，点右上角「添加」填写仓库网址，或恢复已移除的内置图源。",
                        fontSize = 13.sp,
                        color = Rdw.Gray,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 24.dp)
                    )
                }
            } else {
                items(sourceItems, key = { it.id }) { source ->
                    val checked = if (deleteMode) source.id in pendingDelete else source.id in checkedIds
                    val external = source as? RepoExtensionSource
                    val isDragging = draggingId == source.id
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .zIndex(if (isDragging) 1f else 0f)
                            .graphicsLayer {
                                // 拖动项只做竖直偏移跟随手指，阴影抬升表示「拿起来了」
                                translationY = if (isDragging) dragOffset else 0f
                                shadowElevation = if (isDragging) 8.dp.toPx() else 0f
                            }
                            .background(
                                if (isDragging) {
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)
                                } else {
                                    Color.Transparent
                                }
                            )
                            .clickable {
                                if (deleteMode) {
                                    pendingDelete = if (checked) {
                                        pendingDelete - source.id
                                    } else {
                                        pendingDelete + source.id
                                    }
                                } else {
                                    SourceStore.setChecked(context, source.id, !checked)
                                }
                            }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = source.name,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium,
                                    // 名字过长时省略，把右侧空间让给状态标记
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                // v2.5.7：按复测结论标注「暂时不能连接」（需代理 / 需登录 / 待复核），纯展示不拦截操作
                                val sourceState = SourceStatus.of(source.id)
                                if (sourceState != null) {
                                    Spacer(Modifier.width(6.dp))
                                    SourceStatusTag(sourceState)
                                }
                                if (external != null) {
                                    Spacer(Modifier.width(6.dp))
                                    PendingTag()
                                }
                            }
                            // v2.0.27：图源名下新增一行「收藏 N」，次级灰字、字号小于图源名（11sp < 15sp）
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = "收藏 ${favoriteCountBySource[source.id] ?: 0}",
                                fontSize = 11.sp,
                                color = Rdw.Gray
                            )
                            Spacer(Modifier.height(2.dp))
                            val pending = source as? PendingSource
                            // 接口不可解析但站点本身可访问的图源：提供 App 内网页浏览入口
                            if (pending != null && pending.webUrl.isNotBlank() && !deleteMode) {
                                Spacer(Modifier.height(4.dp))
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = "官网可访问",
                                        fontSize = 11.sp,
                                        color = Rdw.Gray
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    TextButton(
                                        onClick = { onOpenWeb(pending.webUrl, pending.name) },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                        modifier = Modifier.height(30.dp)
                                    ) { Text("打开官网", fontSize = 12.sp) }
                                }
                            }
                            // 需要登录的图源：显示登录状态 + 登录 / 退出登录入口（删除模式下只做勾选，隐藏登录操作）
                            // 脚本源的登录配置按站点地址动态生成，这里必须用 specFor（含动态兜底）：
                            // 用静态 spec 时只有四个写死配置的脚本源能看到登录入口，其余源登录态永远补不上
                            val loginSpec = SourceLogin.specFor(context, source.id)
                            if (loginSpec != null && !deleteMode) {
                                // 以 loginRevision 作为缓存键：登录 / 退出登录后（SourceLogin 自增版本号）
                                // 这里必然重算，界面立即在「已登录」与「未登录」之间切换
                                val loggedIn = remember(source.id, loginRevision) {
                                    SourceLogin.isLoggedIn(context, source.id)
                                }
                                val loginTime = remember(source.id, loginRevision) {
                                    SourceLogin.loginTime(context, source.id)
                                }
                                // 登录时识别到的站点账号：直接展示出来，用户一眼就能核对是不是自己的账号
                                val loginAccount = remember(source.id, loginRevision) {
                                    SourceLogin.accountFor(context, source.id)
                                }
                                Spacer(Modifier.height(4.dp))
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = if (loggedIn) "已登录" else "未登录",
                                        fontSize = 11.sp,
                                        color = if (loggedIn) {
                                            Rdw.Green
                                        } else {
                                            Rdw.Gray
                                        }
                                    )
                                    if (loggedIn) {
                                        loginAccount?.let { account ->
                                            Text(
                                                text = " · $account",
                                                fontSize = 11.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                color = Rdw.Gray
                                            )
                                        }
                                        loginTime?.let { time ->
                                            Text(
                                                text = " · ${SourceLogin.formatLoginTime(time)}",
                                                fontSize = 11.sp,
                                                color = Rdw.Gray
                                            )
                                        }
                                    }
                                    Spacer(Modifier.width(10.dp))
                                    TextButton(
                                        onClick = {
                                            if (loggedIn) logoutTarget = source.id else onOpenLogin(source.id)
                                        },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                        modifier = Modifier.height(30.dp)
                                    ) {
                                        Text(if (loggedIn) "退出登录" else "登录", fontSize = 12.sp)
                                    }
                                }
                            }
                            // 脚本图源：脚本在自身声明了 settings 时，给出「设置」入口
                            // （base_url / 图片质量 / 分流 / 收藏排序等，值存 s_<key>，见 VeneraSourceSettings）
                            val scriptSource = source as? VeneraComicSource
                            if (scriptSource != null && !deleteMode) {
                                // 设置项结构要跑一次脚本才拿得到，这里异步取；取不到就当作该源没有设置项
                                var settingsJson by remember(scriptSource.id) { mutableStateOf<String?>(null) }
                                LaunchedEffect(scriptSource.id, settingsTarget) {
                                    settingsJson = scriptSource.sourceMeta()?.settingsJson
                                }
                                val settingDefs = remember(settingsJson) {
                                    VeneraSourceSettings.defs(settingsJson)
                                }
                                if (settingDefs.isNotEmpty()) {
                                    val modified = remember(scriptSource.id, settingsTarget, settingDefs) {
                                        VeneraSourceSettings.modifiedCount(
                                            context,
                                            scriptSource.scriptKey,
                                            settingDefs
                                        )
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = if (modified > 0) {
                                                "已改 $modified 项"
                                            } else {
                                                "使用脚本默认设置"
                                            },
                                            fontSize = 11.sp,
                                            color = if (modified > 0) Rdw.Green else Rdw.Gray
                                        )
                                        Spacer(Modifier.width(10.dp))
                                        TextButton(
                                            onClick = {
                                                settingsJson?.let { settingsTarget = scriptSource to it }
                                            },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                            modifier = Modifier.height(30.dp)
                                        ) { Text("设置", fontSize = 12.sp) }
                                    }
                                }
                            }
                        }
                        Checkbox(
                            checked = checked,
                            onCheckedChange = { value ->
                                if (deleteMode) {
                                    pendingDelete = if (value) {
                                        pendingDelete + source.id
                                    } else {
                                        pendingDelete - source.id
                                    }
                                } else {
                                    SourceStore.setChecked(context, source.id, value)
                                }
                            }, colors = CheckboxDefaults.colors(checkedColor = Rdw.Green, checkmarkColor = Color.White, uncheckedColor = Rdw.LGray))
                        // v2.4.5：查看 / 勾选之外的排序入口——按住手柄上下拖动即可调整图源顺序，松手落位并持久化
                        Box(
                            modifier = Modifier
                                .padding(start = 2.dp)
                                .size(40.dp)
                                .pointerInput(source.id) {
                                    detectDragGesturesAfterLongPress(
                                        onDragStart = {
                                            draggingId = source.id
                                            dragOffset = 0f
                                            dragPointerY = 0f
                                            dragFingerY = listState.layoutInfo.visibleItemsInfo
                                                .firstOrNull { it.key == source.id }
                                                ?.let { it.offset + it.size / 2f } ?: 0f
                                            // 拖动期间常驻一个滚动循环：手指停在边缘不动也能持续滚
                                            startEdgeAutoScroll()
                                        },
                                        onDragEnd = { finishDrag() },
                                        onDragCancel = { finishDrag() },
                                        onDrag = { change, amount ->
                                            change.consume()
                                            dragOffset += amount.y
                                            dragPointerY += amount.y
                                            dragFingerY += amount.y
                                            reorderStep()
                                        }
                                    )
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.DragHandle,
                                contentDescription = "拖动排序",
                                tint = if (isDragging) MaterialTheme.colorScheme.primary else Rdw.LGray,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    SetDivider()
                }
            }
            }
        }
    }

    // 脚本图源设置面板：控件按脚本声明的 settings 动态生成，保存后引擎会丢弃该脚本缓存
    settingsTarget?.let { (src, json) ->
        VeneraSourceSettingsDialog(
            sourceName = src.name,
            scriptKey = src.scriptKey,
            settingsJson = json,
            onDismiss = { settingsTarget = null }
        )
    }

    if (showAddRepo) {
        var url by remember { mutableStateOf("") }
        var error by remember { mutableStateOf<String?>(null) }
        var loading by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { if (!loading) showAddRepo = false },
            title = { Text("添加仓库") },
            text = {
                Column {
                    OutlinedTextField(
                        value = url,
                        onValueChange = { url = it; error = null },
                        modifier = Modifier.fillMaxWidth(),
                        // 长网址自动换行增高，最多 3 行，超过后框内滚动（不再单行横向滚动）
                        minLines = 1,
                        maxLines = 3,
                        enabled = !loading,
                        isError = error != null,
                        placeholder = { Text("https://example.com/repo/index.min.json", fontSize = 13.sp) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        supportingText = {
                            Text(
                                text = error ?: "输入的网址结尾应为 ${RepoStore.INDEX_FILE}",
                                fontSize = 12.sp,
                                color = if (error != null) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    Rdw.Gray
                                }
                            )
                        }
                    )
                    if (loading) {
                        Spacer(Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "正在读取仓库索引…",
                                fontSize = 12.sp,
                                color = Rdw.Gray
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !loading,
                    onClick = {
                        val trimmed = url.trim()
                        when {
                            trimmed.isEmpty() -> error = "请输入仓库网址"
                            !trimmed.trimEnd('/').endsWith(RepoStore.INDEX_FILE) ->
                                error = "输入的网址结尾应为 ${RepoStore.INDEX_FILE}"
                            else -> {
                                loading = true
                                scope.launch {
                                    val result = RepoStore.addRepo(context, trimmed)
                                    loading = false
                                    if (result.success) {
                                        showAddRepo = false
                                    } else {
                                        error = result.message
                                    }
                                    Toast.makeText(context, result.message, Toast.LENGTH_LONG).show()
                                }
                            }
                        }
                    }
                ) { Text("添加") }
            },
            dismissButton = {
                TextButton(enabled = !loading, onClick = { showAddRepo = false }) { Text("取消") }
            }
        )
    }

    repoToDelete?.let { repo ->
        AlertDialog(
            onDismissRequest = { repoToDelete = null },
            title = { Text("删除仓库") },
            text = {
                Text(
                    "将删除仓库「${repo.name}」及其 ${repo.entries.size} 个扩展条目登记：\n${repo.url}\n\n" +
                        "这些扩展是外部 .apk 插件，GJ comic 本来也无法运行，删除不影响已收藏的漫画。",
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    RepoStore.removeRepo(context, repo.id)
                    repoToDelete = null
                    Toast.makeText(context, "已删除仓库「${repo.name}」", Toast.LENGTH_SHORT).show()
                }) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { repoToDelete = null }) { Text("取消") }
            }
        )
    }

    logoutTarget?.let { sourceId ->
        val spec = SourceLogin.specFor(context, sourceId)
        AlertDialog(
            onDismissRequest = { logoutTarget = null },
            title = { Text("退出登录") },
            text = {
                Text(
                    "将清除本地保存的「${spec?.name ?: sourceId}」登录信息（站点 Cookie）。\n\n" +
                        "清除后该图源的请求不再携带登录信息，需要时可在条目里重新「登录」。",
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    // 带 localStorage 登录态的图源（哔咔）要连网页里的 token 一起清，否则退出后仍是登录状态
                    scope.launch {
                        SourceLogin.logoutAndClearSite(context, sourceId)
                        logoutTarget = null
                        Toast.makeText(context, "已退出「${spec?.name ?: sourceId}」登录", Toast.LENGTH_SHORT).show()
                    }
                }) { Text("退出登录") }
            },
            dismissButton = {
                TextButton(onClick = { logoutTarget = null }) { Text("取消") }
            }
        )
    }

    if (confirmDelete) {
        val names = pendingDelete.mapNotNull { id -> sources.firstOrNull { it.id == id }?.name }
        val hasExternal = pendingDelete.any { id -> sources.firstOrNull { it.id == id } is RepoExtensionSource }
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("删除图源") },
            text = {
                Text(
                    "将删除以下 ${names.size} 个图源：\n${names.joinToString("、")}\n\n" +
                        "内置图源仅从列表移除，可在「图源管理」中恢复；" +
                        (if (hasExternal) "仓库扩展条目会从所属仓库中移除；" else "") +
                        "已收藏的漫画不受影响。",
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    SourceStore.remove(context, pendingDelete)
                    confirmDelete = false
                    exitDeleteMode()
                    Toast.makeText(context, "已删除 ${names.size} 个图源", Toast.LENGTH_SHORT).show()
                }) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("取消") }
            }
        )
    }

    if (showScriptImport) {
        AlertDialog(
            onDismissRequest = { showScriptImport = false },
            title = { Text("导入图源脚本") },
            text = {
                Column {
                    OutlinedTextField(
                        value = scriptDraft,
                        onValueChange = {
                            scriptDraft = it
                            scriptError = ""
                        },
                        label = { Text("脚本内容") },
                        placeholder = { Text("// {\"name\":\"...\",\"key\":\"...\"}\n...") },
                        modifier = Modifier.fillMaxWidth().height(150.dp)
                    )
                    if (scriptError.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(scriptError, fontSize = 12.sp, color = Color(0xFFD32F2F))
                    }
                    Spacer(Modifier.height(6.dp))
                    TextButton(
                        onClick = {
                            pickScript.launch(arrayOf("text/plain", "application/javascript", "*/*"))
                        },
                        contentPadding = PaddingValues(horizontal = 4.dp)
                    ) { Text("从文件选择脚本", fontSize = 13.sp) }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    VeneraComicSource.importScript(context, scriptDraft)
                        .onSuccess { src ->
                            SourceStore.bumpRevision()
                            showScriptImport = false
                            scriptDraft = ""
                            Toast.makeText(context, "已导入：${src.name}", Toast.LENGTH_SHORT).show()
                        }
                        .onFailure { scriptError = it.message ?: "导入失败" }
                }) { Text("导入") }
            },
            dismissButton = {
                TextButton(onClick = { showScriptImport = false }) { Text("取消") }
            }
        )
    }
}

/** 分区标题 */
@Composable
private fun SectionTitle(text: String) {
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 8.dp)) {
        Text(text = text, fontSize = Rdw.NameSize, fontWeight = FontWeight.Bold, color = Rdw.Ink)
        Spacer(Modifier.height(6.dp))
        RdwFluidDecorBar(fraction = 0.7f)
    }
}

/** 「待实现」标注：外部仓库扩展条目暂不可用，明确标出避免被当成可用图源 */
@Composable
private fun PendingTag() {
    Text(
        text = "待实现",
        fontSize = 10.sp,
        color = Rdw.Gray,
        modifier = Modifier
            .background(Rdw.Card, RoundedCornerShape(4.dp))
            .padding(horizontal = 5.dp, vertical = 1.dp)
    )
}

/**
 * 「暂时不能连接」标注：按复测结论提示该图源当前不可用及原因类别。
 * 纯展示，不拦截点击 / 开关，也不改变条目高度与交互范围。
 */
@Composable
private fun SourceStatusTag(state: SourceStatus.State) {
    Text(
        text = "暂时不能连接 · ${SourceStatus.category(state)}",
        fontSize = 10.sp,
        color = Rdw.Gray,
        maxLines = 1,
        modifier = Modifier
            .background(Rdw.Card, RoundedCornerShape(4.dp))
            .padding(horizontal = 5.dp, vertical = 1.dp)
    )
}

/** 仓库行：仓库名 + 条目数 + 网址，右侧删除按钮（删除仓库会一并移除其条目登记） */
@Composable
private fun RepoRow(repo: RepoStore.Repo, deletable: Boolean, onDelete: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(repo.name, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(2.dp))
            Text(
                text = "${repo.entries.size} 个扩展条目 · ${repo.url}",
                fontSize = 12.sp,
                color = Rdw.Gray,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (deletable) {
            IconButton(onClick = onDelete) {
                Icon(
                    Icons.Filled.Delete,
                    contentDescription = "删除仓库",
                    modifier = Modifier.size(18.dp),
                    tint = Rdw.Gray
                )
            }
        }
    }
}
