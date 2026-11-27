package com.gcomic.app.ui.screens

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gcomic.app.data.CacheManager
import com.gcomic.app.data.ReaderSettingsStore
import com.gcomic.app.ui.components.InfoDot
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import com.gcomic.app.ui.components.*

/**
 * 缓存管理页（1.6.0 起从「阅读设置」迁移过来）：
 * - 缓存空间警告容量：只统计书籍内容页（阅读）缓存，上限 10 GB
 * - 封面缓存与网页缓存只提示占用，不参与警告容量
 * - 清除缓存：按分类勾选后清理（推荐及搜索 / 书籍封面 / 阅读缓存 / 网页数据）
 * - 自动清理旧缓存：只清理阅读缓存
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CacheSettingsScreen(onBack: () -> Unit = {}) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var usage by remember { mutableStateOf<CacheManager.Usage?>(null) }
    var refreshKey by remember { mutableIntStateOf(0) }

    // 勾选状态：默认只勾「阅读缓存」，避免误删其他分类
    var pickRecommend by remember { mutableStateOf(false) }
    var pickCover by remember { mutableStateOf(false) }
    var pickReader by remember { mutableStateOf(true) }
    var pickWeb by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }

    LaunchedEffect(refreshKey) {
        usage = CacheManager.usage(context)
    }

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
            SetPageTitle("缓存管理")
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
            ) {
            // ---- 警告容量：只按书籍内容页缓存 ----
            CacheGroup(title = "缓存空间警告容量") {
                SetRow(
                    title = "超出后提醒清理",
                    value = formatMb(ReaderSettingsStore.cacheWarnMb.toLong())
                )
                SetSlider(
                    value = ReaderSettingsStore.cacheWarnMb.toFloat(),
                    onValueChange = {
                        ReaderSettingsStore.setCacheWarnMb(context, it.roundToInt())
                    },
                    valueRange = ReaderSettingsStore.MIN_CACHE_WARN_MB.toFloat()..
                        ReaderSettingsStore.MAX_CACHE_WARN_MB.toFloat(),
                    // 每 128 MB 一档
                    steps = (ReaderSettingsStore.MAX_CACHE_WARN_MB -
                        ReaderSettingsStore.MIN_CACHE_WARN_MB) /
                        ReaderSettingsStore.CACHE_WARN_STEP_MB - 1
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        formatMb(ReaderSettingsStore.MIN_CACHE_WARN_MB.toLong()),
                        fontSize = 11.sp,
                        color = Rdw.Gray
                    )
                    Text(
                        formatMb(ReaderSettingsStore.MAX_CACHE_WARN_MB.toLong()),
                        fontSize = 11.sp,
                        color = Rdw.Gray
                    )
                }
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("阅读缓存占用", fontSize = 14.sp, modifier = Modifier.weight(1f))
                    Text(
                        usage?.let { formatSize(it.reader) } ?: "统计中…",
                        fontSize = 14.sp,
                        color = Rdw.Gray
                    )
                }
            }

            // ---- 其他缓存：只提示占用，不设警告容量 ----
            CacheGroup(title = "其他缓存") {
                CacheUsageRow("书籍封面", usage?.cover)
                SetDivider()
                CacheUsageRow("推荐及搜索封面", usage?.browse)
                SetDivider()
                CacheUsageRow("网页数据", usage?.web)
                Spacer(Modifier.height(8.dp))
            }

            // ---- 清除缓存：按分类勾选 ----
            CacheGroup(title = "清除缓存") {
                CachePickRow("推荐及搜索", usage?.browse, pickRecommend) { pickRecommend = it }
                CachePickRow("书籍封面", usage?.cover, pickCover) { pickCover = it }
                CachePickRow("阅读缓存", usage?.reader, pickReader) { pickReader = it }
                CachePickRow("网页数据", usage?.web, pickWeb) { pickWeb = it }
                Spacer(Modifier.height(10.dp))
                TextButton(
                    onClick = { confirmClear = true },
                    enabled = pickRecommend || pickCover || pickReader || pickWeb
                ) { Text("清除所选缓存") }
            }

            // ---- 自动清理：只清阅读缓存 ----
            CacheGroup(title = "自动清理旧缓存") {
                SetSwitchRow(
                    title = "自动清理旧阅读缓存",
                    checked = ReaderSettingsStore.autoCleanCache,
                    onCheckedChange = { ReaderSettingsStore.setAutoCleanCache(context, it) }
                )
                if (ReaderSettingsStore.autoCleanCache) {
                    val keepDays = ReaderSettingsStore.cacheKeepDays
                    var oldBytes by remember { mutableStateOf(-1L) }
                    var oldCount by remember { mutableStateOf(-1) }
                    LaunchedEffect(keepDays, refreshKey) {
                        oldBytes = CacheManager.oldPageImagesBytes(context, keepDays)
                        oldCount = CacheManager.oldPageImagesCount(context, keepDays)
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("只保留最近", fontSize = 14.sp, modifier = Modifier.weight(1f))
                        Text(
                            "$keepDays 天",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = Rdw.Green
                        )
                    }
                    SetSlider(
                        value = keepDays.toFloat(),
                        onValueChange = {
                            ReaderSettingsStore.setCacheKeepDays(context, it.roundToInt())
                        },
                        valueRange = ReaderSettingsStore.MIN_CACHE_KEEP_DAYS.toFloat()..
                            ReaderSettingsStore.MAX_CACHE_KEEP_DAYS.toFloat(),
                        steps = ReaderSettingsStore.MAX_CACHE_KEEP_DAYS -
                            ReaderSettingsStore.MIN_CACHE_KEEP_DAYS - 1
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            "${ReaderSettingsStore.MIN_CACHE_KEEP_DAYS} 天",
                            fontSize = 11.sp,
                            color = Rdw.Gray
                        )
                        Text(
                            "${ReaderSettingsStore.MAX_CACHE_KEEP_DAYS} 天",
                            fontSize = 11.sp,
                            color = Rdw.Gray
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    if (oldBytes < 0) {
                                        "正在统计可清理内容…"
                                    } else {
                                        "可清理 ${formatSize(oldBytes)}" +
                                            if (oldCount > 0) "（$oldCount 个文件）" else ""
                                    },
                                    fontSize = 13.sp,
                                    color = Rdw.Gray
                                )
                                Spacer(Modifier.width(6.dp))
                                InfoDot("每次打开软件自动执行，只清理阅读缓存")
                            }
                        }
                        TextButton(
                            enabled = oldBytes > 0,
                            onClick = {
                                scope.launch {
                                    val freed = CacheManager.clearOldPageImages(context, keepDays)
                                    Toast.makeText(
                                        context,
                                        "已清理 ${formatSize(freed)}",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                    refreshKey++
                                }
                            }
                        ) { Text("立即清理") }
                    }
                }
            }

            Spacer(Modifier.height(28.dp))
            }
        }
    }

    if (confirmClear) {
        val names = buildList {
            if (pickRecommend) add("推荐及搜索封面")
            if (pickCover) add("书籍封面")
            if (pickReader) add("阅读缓存")
            if (pickWeb) add("网页数据")
        }
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("清除缓存") },
            text = {
                Text(
                    "将清除：${names.joinToString("、")}。清除后再次使用需要重新下载或加载。确定清除吗？"
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    scope.launch {
                        var freed = 0L
                        if (pickRecommend) freed += CacheManager.clearBrowse(context)
                        if (pickCover) freed += CacheManager.clearCover(context)
                        if (pickReader) freed += CacheManager.clearReader(context)
                        if (pickWeb) freed += CacheManager.clearWeb(context)
                        refreshKey++
                        Toast.makeText(
                            context,
                            "已清除 ${formatSize(freed)}",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }) { Text("清除") }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text("取消") }
            }
        )
    }
}

/** 缓存管理页分组容器（样式与阅读设置页一致） */
@Composable
private fun CacheGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    SetGroup(title = title, content = content)
}

/** 占用行：名称 + 大小（只读展示，不参与警告容量） */
@Composable
private fun CacheUsageRow(name: String, bytes: Long?) {
    SetRow(title = name, value = bytes?.let { formatSize(it) } ?: "统计中…")
}

/** 勾选行：名称 + 占用 + 复选框，整行可点 */
@Composable
private fun CachePickRow(name: String, bytes: Long?, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    SetCheckRow(
        title = name,
        value = bytes?.let { formatSize(it) } ?: "统计中…",
        checked = checked,
        onCheckedChange = onCheckedChange
    )
}

/** 容量文本：不足 1 MB 显示 KB，超过 1 GB 显示 GB */
private fun formatSize(bytes: Long): String {
    if (bytes < 1024L * 1024L) return "${(bytes / 1024).coerceAtLeast(0)} KB"
    val mb = bytes / (1024L * 1024L)
    return if (mb >= 1024) String.format("%.1f GB", mb / 1024f) else "$mb MB"
}

/** 容量设置文本：整数 MB 向上展示为 GB */
private fun formatMb(mb: Long): String =
    if (mb >= 1024) String.format("%.1f GB", mb / 1024f) else "$mb MB"
