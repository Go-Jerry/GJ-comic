package com.gcomic.app.ui.screens

import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gcomic.app.data.AppInfo
import com.gcomic.app.data.Favorites
import com.gcomic.app.data.FoldableMode
import com.gcomic.app.data.PageTurnMode
import com.gcomic.app.data.ReaderBackground
import com.gcomic.app.data.ReaderSettingsStore
import com.gcomic.app.data.StartPage
import com.gcomic.app.data.TapTurnSide
import com.gcomic.app.data.UserBackup
import com.gcomic.app.data.update.AppUpdater
import com.gcomic.app.data.update.UpdatePrefs
import com.gcomic.app.data.update.UpdateState
import com.gcomic.app.ui.components.*
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** 阅读设置页（从「我的」进入） */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderSettingsScreen(
    onBack: () -> Unit,
    onOpenBlockedWords: () -> Unit = {},
    onOpenLayoutEditor: () -> Unit = {}
) {
    val context = LocalContext.current
    ReaderSettingsStore.ensureLoaded(context)

    Scaffold(
        topBar = { SetPageTopBar(onBack = onBack) }
    ) { innerPadding ->
        // v2.0.27：页面标题移出滚动容器，固定在屏幕顶部；仅下方内容随滚动
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp)
        ) {
            SetPageTitle("阅读设置")
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
            ) {
                UserDataGroup(context)
                StartPageGroup(context)
                ReaderSettingsContent(
                context,
                onOpenBlockedWords = onOpenBlockedWords,
                onOpenLayoutEditor = onOpenLayoutEditor
            )
                UpdateGroup(context)
                Spacer(Modifier.height(28.dp))
            }
        }
    }
}

/** 启动页面设置：仅独立的「阅读设置」页展示（阅读器内快捷面板不显示） */
@Composable
private fun StartPageGroup(context: Context) {
    SettingsGroup(title = "启动页面") {
        // 五个选项并排一行，使用紧凑按钮，避免换行、减小占用
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            StartPage.values().toList().forEach { page ->
                RdwChip(
                    text = page.label,
                    selected = ReaderSettingsStore.startPage == page,
                    onClick = { ReaderSettingsStore.setStartPage(context, page) },
                    modifier = Modifier.weight(1f),
                    chipHeight = 34.dp
                )
            }
        }
    }
}

/** 用户信息：把「收藏列表 + 阅读进度」备份到手机本地，或从备份文件导入 */
@Composable
private fun UserDataGroup(context: Context) {
    var pendingBackup by remember { mutableStateOf<UserBackup.Backup?>(null) }

    // 保存：由用户通过系统文件选择器指定存储目录
    val saveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) {
            val content = UserBackup.build(context)
            val saved = UserBackup.writeToDirectory(context, treeUri, content)
            if (saved == null) {
                Toast.makeText(context, "保存失败，请换一个目录再试", Toast.LENGTH_SHORT).show()
            } else {
                val stats = UserBackup.counts(context)
                Toast.makeText(
                    context,
                    "已保存：收藏 ${stats.favorites} 项 · 进度 ${stats.progress} 本 · 分组 ${stats.groups} 个",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    // 导入：由用户选择本地备份文件，再选择导入方式
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { fileUri ->
        if (fileUri != null) {
            val backup = UserBackup.read(context, fileUri)
            if (backup == null) {
                Toast.makeText(context, "不是可用的用户信息备份文件", Toast.LENGTH_SHORT).show()
            } else {
                pendingBackup = backup
            }
        }
    }


    val backup = pendingBackup
    if (backup != null) {
        AlertDialog(
            onDismissRequest = { pendingBackup = null },
            title = { Text("导入用户信息") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "选择导入方式：",
                        fontSize = 13.sp,
                        color = Rdw.Gray
                    )
                    UserBackup.ImportMode.values().forEach { mode ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(Rdw.Card)
                                .clickable {
                                    val stats = UserBackup.apply(context, backup, mode)
                                    Toast.makeText(
                                        context,
                                        "导入完成：收藏 ${stats.favorites} 项 · 进度 ${stats.progress} 本 · 分组 ${stats.groups} 个",
                                        Toast.LENGTH_LONG
                                    ).show()
                                    pendingBackup = null
                                }
                                .padding(10.dp)
                        ) {
                            Text(
                                mode.title,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                color = Rdw.Green
                            )
                            Text(
                                mode.desc,
                                fontSize = 12.sp,
                                color = Rdw.Gray
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { pendingBackup = null }) { Text("取消") }
            }
        )
    }
}

/** 阅读设置的具体控件：设置页与阅读器内快捷面板共用 */
@Composable
fun ReaderSettingsContent(
    context: Context,
    modifier: Modifier = Modifier,
    onOpenBlockedWords: (() -> Unit)? = null,
    onOpenLayoutEditor: (() -> Unit)? = null
) {
    Column(modifier.fillMaxWidth()) {

        // 翻页方式
        SettingsGroup(title = "翻页方式") {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PageTurnMode.values().forEach { mode ->
                    RdwChip(
                        text = mode.label,
                        selected = ReaderSettingsStore.pageTurnMode == mode,
                        onClick = { ReaderSettingsStore.setPageTurnMode(context, mode) }
                    )
                }
            }
        }

        // 点击翻页（与翻页方式并存：滑动按翻页方式，点击按这里的设置）
        SettingsGroup(title = "点击翻页") {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TapTurnSide.values().forEach { side ->
                    RdwChip(
                        text = side.label,
                        selected = ReaderSettingsStore.tapTurnSide == side,
                        onClick = { ReaderSettingsStore.setTapTurnSide(context, side) }
                    )
                }
            }
            Text(
                text = "开启自定义布局后，编辑器里的「上一页 / 下一页」点击区域会按这里的方向自动对应。",
                fontSize = 11.sp,
                color = Rdw.Gray,
                lineHeight = 16.sp,
                modifier = Modifier.padding(top = 8.dp)
            )
        }

        // 双页模式：自动识别展开状态并双页展示，也可手动强制开关
        SettingsGroup(title = "双页模式") {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FoldableMode.values().forEach { mode ->
                    RdwChip(
                        text = mode.label,
                        selected = ReaderSettingsStore.foldableMode == mode,
                        onClick = { ReaderSettingsStore.setFoldableMode(context, mode) }
                    )
                }
            }
        }

        // 章节列表默认顺序：详情页进入时据此初始化「正序 / 倒序」开关
        SettingsGroup(title = "章节列表默认顺序") {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                RdwChip(
                    text = "正序",
                    selected = !ReaderSettingsStore.chapterOrderDescending,
                    onClick = { ReaderSettingsStore.setChapterOrderDescending(context, false) }
                )
                RdwChip(
                    text = "倒序",
                    selected = ReaderSettingsStore.chapterOrderDescending,
                    onClick = { ReaderSettingsStore.setChapterOrderDescending(context, true) }
                )
            }
            Text(text = "详情页章节列表进入时的默认排列：正序为第 1 话在前，倒序为最新话在前；进入后仍可在列表头临时切换。",
                fontSize = 11.sp, color = Rdw.Gray, lineHeight = 16.sp, modifier = Modifier.padding(top = 8.dp))
        }

        // 封面每行展示数量：单屏 / 双页 / 双页分屏三种形态各配一套，封面随数量自动缩放
        SettingsGroup(title = "每行展示图片数量") {
            GridColumnsRow(
                title = "单屏模式",
                value = ReaderSettingsStore.gridColumnsSingle,
                onChange = { ReaderSettingsStore.setGridColumnsSingle(context, it) }
            )
            SetDivider()
            GridColumnsRow(
                title = "双页模式",
                value = ReaderSettingsStore.gridColumnsDual,
                onChange = { ReaderSettingsStore.setGridColumnsDual(context, it) }
            )
            SetDivider()
            GridColumnsRow(
                title = "双页分屏",
                value = ReaderSettingsStore.gridColumnsSplit,
                onChange = { ReaderSettingsStore.setGridColumnsSplit(context, it) }
            )
            Text(
                text = "指书架 / 推荐 / 分类 / 搜索列表里每行展示的书籍数量（" +
                    "${ReaderSettingsStore.MIN_GRID_COLUMNS}-${ReaderSettingsStore.MAX_GRID_COLUMNS} 本），" +
                    "封面大小会随数量自动适配。",
                fontSize = 11.sp,
                color = Rdw.Gray,
                lineHeight = 16.sp,
                modifier = Modifier.padding(top = 8.dp)
            )
        }

        // 阅读背景
        SettingsGroup(title = "阅读背景") {
            Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                ReaderBackground.values().forEach { bg ->
                    val selected = ReaderSettingsStore.background == bg
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(bg.color)
                                .border(
                                    width = if (selected) 3.dp else 1.dp,
                                    color = if (selected) Rdw.Green
                                    else Rdw.Line,
                                    shape = CircleShape
                                )
                                .clickable { ReaderSettingsStore.setBackground(context, bg) }
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            bg.label,
                            fontSize = 12.sp,
                            color = if (selected) Rdw.Green
                            else Rdw.Gray
                        )
                    }
                }
            }
        }

        // 屏幕亮度
        SettingsGroup(title = "屏幕亮度") {
            SwitchRow(
                title = "跟随系统亮度",
                checked = ReaderSettingsStore.followSystemBrightness,
                onCheckedChange = { ReaderSettingsStore.setFollowSystemBrightness(context, it) }
            )
            if (!ReaderSettingsStore.followSystemBrightness) {
                Spacer(Modifier.height(4.dp))
                SetDivider()
                SetSlider(
                    value = ReaderSettingsStore.brightness,
                    onValueChange = { ReaderSettingsStore.setBrightness(context, it) },
                    valueRange = ReaderSettingsStore.MIN_BRIGHTNESS..1f
                )
                Text(
                    "${(ReaderSettingsStore.brightness * 100).toInt()}%",
                    fontSize = 12.sp,
                    color = Rdw.Gray,
                    modifier = Modifier.align(Alignment.End)
                )
            }
        }

        // 阅读界面布局：开启后按编辑器里摆放的位置显示电量 / 标题 / 页码 / 时间，并接管点击翻页区域
        SettingsGroup(title = "阅读界面布局") {
            SwitchRow(
                title = "自定义布局",
                checked = ReaderSettingsStore.customLayoutEnabled,
                onCheckedChange = { ReaderSettingsStore.setCustomLayoutEnabled(context, it) }
            )
            if (onOpenLayoutEditor != null) {
                Spacer(Modifier.height(8.dp))
                SetDivider()
                SetRow(
                    title = "编辑布局",
                    info = "在模拟阅读页上拖动、缩放、删除各项，可放置上一页 / 下一页 / 菜单区域、本话标题、电量、页码、时间、设置图标；保存后立即生效。",
                    onClick = onOpenLayoutEditor
                )
            }
        }

        // 阅读辅助
        SettingsGroup(title = "阅读辅助") {
            SwitchRow(
                title = "屏幕常亮",
                checked = ReaderSettingsStore.keepScreenOn,
                onCheckedChange = { ReaderSettingsStore.setKeepScreenOn(context, it) }
            )
            Spacer(Modifier.height(8.dp))
            SetDivider()
            SwitchRow(
                title = "显示页码",
                checked = ReaderSettingsStore.showPageNumber,
                onCheckedChange = { ReaderSettingsStore.setShowPageNumber(context, it) }
            )
            Spacer(Modifier.height(8.dp))
            SetDivider()
            SwitchRow(
                title = "显示时间",
                checked = ReaderSettingsStore.showReaderTime,
                onCheckedChange = { ReaderSettingsStore.setShowReaderTime(context, it) }
            )
            Spacer(Modifier.height(8.dp))
            SetDivider()
            SwitchRow(
                title = "显示电量",
                checked = ReaderSettingsStore.showReaderBattery,
                onCheckedChange = { ReaderSettingsStore.setShowReaderBattery(context, it) }
            )
            Spacer(Modifier.height(8.dp))
            SetDivider()
            SwitchRow(
                title = "显示章节标题",
                checked = ReaderSettingsStore.showReaderTitle,
                onCheckedChange = { ReaderSettingsStore.setShowReaderTitle(context, it) }
            )
        }

        // 历史记录留存条数
        SettingsGroup(title = "历史记录") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("历史记录条数", fontSize = 15.sp)
                }
                Text(
                    "${ReaderSettingsStore.historyLimit} 条",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = Rdw.Green
                )
            }
            SetDivider()
            SetSlider(
                value = ReaderSettingsStore.historyLimit.toFloat(),
                onValueChange = {
                    ReaderSettingsStore.setHistoryLimit(context, it.roundToInt())
                },
                valueRange = ReaderSettingsStore.MIN_HISTORY_LIMIT.toFloat()..
                    ReaderSettingsStore.MAX_HISTORY_LIMIT.toFloat(),
                steps = ReaderSettingsStore.MAX_HISTORY_LIMIT -
                    ReaderSettingsStore.MIN_HISTORY_LIMIT - 1
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    "${ReaderSettingsStore.MIN_HISTORY_LIMIT} 条",
                    fontSize = 11.sp,
                    color = Rdw.Gray
                )
                Text(
                    "${ReaderSettingsStore.MAX_HISTORY_LIMIT} 条",
                    fontSize = 11.sp,
                    color = Rdw.Gray
                )
            }
        }

        // 在线阅读：预加载数量 + 音量键翻页（v2.2.0 新增）
        SettingsGroup(title = "在线阅读") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("预加载数量", fontSize = 15.sp)
                }
                Text(
                    "前后各 ${ReaderSettingsStore.preloadCount} 章",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = Rdw.Green
                )
            }
            SetDivider()
            SetSlider(
                value = ReaderSettingsStore.preloadCount.toFloat(),
                onValueChange = {
                    ReaderSettingsStore.setPreloadCount(context, it.roundToInt())
                },
                valueRange = ReaderSettingsStore.MIN_PRELOAD_COUNT.toFloat()..
                    ReaderSettingsStore.MAX_PRELOAD_COUNT.toFloat(),
                steps = ReaderSettingsStore.MAX_PRELOAD_COUNT -
                    ReaderSettingsStore.MIN_PRELOAD_COUNT - 1
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    "${ReaderSettingsStore.MIN_PRELOAD_COUNT} 章",
                    fontSize = 11.sp,
                    color = Rdw.Gray
                )
                Text(
                    "${ReaderSettingsStore.MAX_PRELOAD_COUNT} 章",
                    fontSize = 11.sp,
                    color = Rdw.Gray
                )
            }
            SetDivider()
            SwitchRow(
                title = "音量键翻页",
                desc = "音量上键下一页，音量下键上一页（不调整系统音量）",
                checked = ReaderSettingsStore.volumeKeyTurn,
                onCheckedChange = { ReaderSettingsStore.setVolumeKeyTurn(context, it) }
            )
        }

        // 关键词屏蔽：命中屏蔽词的在线漫画在搜索 / 推荐 / 分类 / 书架列表中隐藏
        if (onOpenBlockedWords != null) {
            SettingsGroup(title = "关键词屏蔽") {
                SetRow(
                    title = "屏蔽词管理",
                    value = "${ReaderSettingsStore.blockedWords.size} 个",
                    showArrow = true,
                    // ⓘ 紧挨标题，不再占第二行的解释文字
                    info = "命中屏蔽词（书名 / 作者 / 题材）的在线漫画将在搜索、推荐、分类与书架列表中隐藏。",
                    onClick = onOpenBlockedWords
                )
            }
        }

    }
}

@Composable
private fun SettingsGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    SetGroup(title = title, content = content)
}

@Composable
private fun SwitchRow(
    title: String,
    checked: Boolean,
    desc: String? = null,
    onCheckedChange: (Boolean) -> Unit
) {
    SetSwitchRow(
        title = title,
        checked = checked,
        onCheckedChange = onCheckedChange,
        info = desc
    )
}

/**
 * 每行展示图片数量的一行设置：标题 + 当前值 + 2-8 的整数滑杆。
 * 单屏 / 双页 / 双页分屏各用一条，互不影响。
 */
@Composable
private fun GridColumnsRow(
    title: String,
    value: Int,
    onChange: (Int) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(title, fontSize = 15.sp)
            Spacer(Modifier.weight(1f))
            Text(
                "$value 本/行",
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = Rdw.Green
            )
        }
        SetSlider(
            value = value.toFloat(),
            onValueChange = { onChange(it.roundToInt()) },
            valueRange = ReaderSettingsStore.MIN_GRID_COLUMNS.toFloat()..
                ReaderSettingsStore.MAX_GRID_COLUMNS.toFloat(),
            steps = ReaderSettingsStore.MAX_GRID_COLUMNS - ReaderSettingsStore.MIN_GRID_COLUMNS - 1
        )
    }
}

/**
 * 应用更新设置（阅读设置页唯一入口）：
 * - 「检查更新」行：右侧显示当前版本号 / 检查中 / 发现版本 / 下载进度 / 待安装，点击复用 [AppUpdater.checkManually]；
 * - 「自动检查更新」行：每天 / 每周 / 不检查三选一，替代旧版布尔开关与 6 小时固定间隔。
 */
@Composable
private fun UpdateGroup(context: Context) {
    UpdatePrefs.ensureLoaded(context)
    var showFrequencyDialog by remember { mutableStateOf(false) }
    val state = AppUpdater.state

    SettingsGroup(title = "应用更新") {
        SetRow(
            title = "检查更新",
            value = when (state) {
                is UpdateState.Checking -> "检查中…"
                is UpdateState.Available -> "发现 v${state.info.versionName}"
                is UpdateState.Downloading ->
                    if (state.percent >= 0) "下载中 ${state.percent}%" else "下载中"
                is UpdateState.Ready -> "待安装"
                is UpdateState.Failed -> "失败，点此重试"
                else -> "v${AppInfo.version(context)}"
            },
            showArrow = true,
            titleColor = if (state is UpdateState.Checking) Rdw.Gray else Rdw.Ink,
            onClick = { AppUpdater.checkManually(context) }
        )
        SetDivider()
        SetRow(
            title = "自动检查更新",
            value = UpdatePrefs.autoCheckInterval.label,
            showArrow = true,
            onClick = { showFrequencyDialog = true }
        )
    }

    if (showFrequencyDialog) {
        AlertDialog(
            onDismissRequest = { showFrequencyDialog = false },
            title = { Text("自动检查更新频率") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    UpdatePrefs.AutoCheckInterval.values().forEach { interval ->
                        val selected = interval == UpdatePrefs.autoCheckInterval
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    if (selected) Rdw.Green.copy(alpha = 0.12f) else Rdw.Card
                                )
                                .clickable {
                                    UpdatePrefs.setAutoCheckInterval(context, interval)
                                    showFrequencyDialog = false
                                }
                                .padding(10.dp)
                        ) {
                            Text(
                                if (selected) "${interval.label}（当前）" else interval.label,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                color = if (selected) Rdw.Green else Rdw.Ink
                            )
                            Text(
                                interval.desc,
                                fontSize = 12.sp,
                                color = Rdw.Gray
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showFrequencyDialog = false }) { Text("取消") }
            }
        )
    }
}
