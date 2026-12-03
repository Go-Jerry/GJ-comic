package com.gcomic.app.ui.components

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gcomic.app.data.notice.Notice
import com.gcomic.app.data.notice.NoticeCenter
import com.gcomic.app.data.update.AppUpdater
import com.gcomic.app.data.update.UpdateState

/**
 * 全局公告宿主：挂在根布局，启动时拉一次远端 notice.json 并弹窗。
 *
 * 与 [AppUpdateHost] 共用启动时机，但两者互斥显示：
 * 有新版本弹窗时先让更新走完，更新状态回到 Idle 后公告才会出现，避免叠加两层对话框。
 */
@Composable
fun AppNoticeHost() {
    val context = LocalContext.current

    LaunchedEffect(Unit) {
        NoticeCenter.checkOnLaunch(context)
    }

    val notice = NoticeCenter.current ?: return
    if (AppUpdater.state !is UpdateState.Idle) return

    NoticeDialog(
        notice = notice,
        onLink = { url ->
            runCatching {
                context.startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse(url))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        },
        onDismiss = { NoticeCenter.dismiss(context) }
    )
}

@Composable
private fun NoticeDialog(
    notice: Notice,
    onLink: (String) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = notice.title,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column {
                Text(
                    text = notice.body,
                    fontSize = 13.sp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState())
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("知道了")
            }
        },
        dismissButton = dismissButton@{
            val url = notice.linkUrl ?: return@dismissButton
            TextButton(onClick = { onLink(url) }) {
                Text(notice.linkLabel ?: "查看详情")
            }
        }
    )
}
