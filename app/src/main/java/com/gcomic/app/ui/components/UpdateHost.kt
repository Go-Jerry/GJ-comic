package com.gcomic.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gcomic.app.data.AppInfo
import com.gcomic.app.data.update.AppUpdater
import com.gcomic.app.data.update.UpdateState

/**
 * 全局更新宿主：放在根布局里，负责
 * 1) 启动时触发一次静默检查（受开关与 6 小时间隔控制）；
 * 2) 把 [AppUpdater.state] 渲染成发现新版本 / 下载进度 / 安装提示 / 失败提示的对话框。
 *
 * 之所以放全局而不是「关于」页内部：自动检查要在任何页面都能弹，
 * 且切页/退出页面时下载进度不能丢。
 */
@Composable
fun AppUpdateHost() {
    val context = LocalContext.current

    LaunchedEffect(Unit) {
        AppUpdater.autoCheckOnLaunch(context)
    }

    when (val state = AppUpdater.state) {
        is UpdateState.Available -> AvailableDialog(
            state = state,
            onConfirm = { AppUpdater.startDownload(context) },
            onDismiss = { AppUpdater.postpone(context, state.info) }
        )

        is UpdateState.Downloading -> DownloadingDialog(state)

        is UpdateState.Ready -> ReadyDialog(
            state = state,
            onInstall = { AppUpdater.install(context) },
            onDismiss = { AppUpdater.dismiss() }
        )

        is UpdateState.Failed -> FailedDialog(
            state = state,
            onRetry = {
                AppUpdater.dismiss()
                AppUpdater.checkManually(context)
            },
            onDismiss = { AppUpdater.dismiss() }
        )

        UpdateState.Idle, UpdateState.Checking -> Unit
    }
}

@Composable
private fun AvailableDialog(
    state: UpdateState.Available,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val info = state.info
    val current = AppInfo.version(context)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("发现新版本 v${info.versionName}", fontWeight = FontWeight.Bold) },
        text = {
            Column {
                Text(
                    text = "当前版本 v$current → 最新版本 v${info.versionName}",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "更新内容",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(6.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 240.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(
                        text = info.notes.ifBlank { "该版本未提供更新说明。" },
                        fontSize = 13.sp
                    )
                }
                val size = info.asset?.size ?: 0L
                if (size > 0L) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "安装包大小 ${formatBytes(size)}",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = info.hasApk) {
                Text(if (info.hasApk) "立即更新" else "暂无安装包")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("稍后再说") }
        }
    )
}

@Composable
private fun DownloadingDialog(state: UpdateState.Downloading) {
    val context = LocalContext.current
    val fraction = when (val percent = state.percent) {
        -1 -> 0f
        else -> percent / 100f
    }
    AlertDialog(
        onDismissRequest = { /* 下载中不允许点外部关闭，避免误以为已取消 */ },
        title = { Text("正在下载 v${state.info.versionName}", fontWeight = FontWeight.Bold) },
        text = {
            Column {
                ProgressBar(fraction)
                Spacer(Modifier.height(10.dp))
                val percentText = if (state.percent >= 0) "${state.percent}%" else "下载中"
                val sizeText = if (state.total > 0L) {
                    "${formatBytes(state.downloaded)} / ${formatBytes(state.total)}"
                } else {
                    formatBytes(state.downloaded)
                }
                Text(
                    text = "$percentText · $sizeText",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "支持断点续传：中断后再点更新会接着下。",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { AppUpdater.cancelDownload(context) }) { Text("取消下载") }
        }
    )
}

@Composable
private fun ReadyDialog(
    state: UpdateState.Ready,
    onInstall: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("安装包已下载", fontWeight = FontWeight.Bold) },
        text = {
            Text(
                text = "v${state.info.versionName} 已下载完成（${formatBytes(state.file.length())}）。" +
                    "点击「立即安装」调起系统安装器；若提示不允许安装，请在系统设置里允许" +
                    "「${AppInfo.NAME}」安装未知来源应用后返回重试。",
                fontSize = 13.sp
            )
        },
        confirmButton = {
            TextButton(onClick = onInstall) { Text("立即安装") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("稍后") }
        }
    )
}

@Composable
private fun FailedDialog(
    state: UpdateState.Failed,
    onRetry: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("更新失败", fontWeight = FontWeight.Bold) },
        text = { Text(state.message, fontSize = 13.sp) },
        confirmButton = {
            TextButton(onClick = onRetry) { Text("重试") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        }
    )
}

@Composable
private fun ProgressBar(fraction: Float) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(6.dp)
            .clip(RoundedCornerShape(3.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(fraction.coerceIn(0f, 1f))
                .fillMaxHeight()
                .background(MaterialTheme.colorScheme.primary)
        )
    }
}

private fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val kb = 1024.0
    val mb = kb * 1024
    return when {
        bytes >= mb -> String.format("%.1f MB", bytes / mb)
        bytes >= kb -> String.format("%.1f KB", bytes / kb)
        else -> "$bytes B"
    }
}
