package com.gcomic.app.ui.components

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gcomic.app.data.DownloadManager
import com.gcomic.app.data.DownloadState
import com.gcomic.app.data.ReadingProgress
import com.gcomic.app.data.online.OnlineChapter
import com.gcomic.app.data.online.OnlineComic

/**
 * 下载章节选择弹窗：勾选要离线保存的章节，确认后加入下载队列。
 * 已下载 / 排队中 / 下载中的章节不可重复勾选，失败项可以重新下载。
 */
@Composable
fun DownloadDialog(
    comic: OnlineComic,
    chapters: List<OnlineChapter>,
    groupName: String,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    // 可观察的下载记录：进度变化会实时反映到弹窗里的状态文案
    val records = DownloadManager.chapters
    val recordByUuid = records.filter { it.comicKey == comic.key }.associateBy { it.chapterUuid }
    val selectable = chapters.filter {
        val state = recordByUuid[it.uuid]?.state
        state == null || state == DownloadState.FAILED
    }
    val selected = remember { mutableStateMapOf<String, Boolean>() }
    val selectedCount = selectable.count { selected[it.uuid] == true }
    // 已读章节 uuid：供「下载未读章节」一键勾选当前分组的未读章节
    val readKeys = remember(comic.key) { ReadingProgress.readKeys(context, comic.key) }
    val unread = selectable.filter { it.uuid !in readKeys }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("下载章节", fontWeight = FontWeight.SemiBold) },
        text = {
            Column {
                Text(
                    text = comic.title,
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = buildString {
                        append("共 ${chapters.size} 话")
                        if (groupName.isNotBlank()) append(" · $groupName")
                        append(" · 已选 $selectedCount 话")
                    },
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.height(6.dp))
                Row(modifier = Modifier.fillMaxWidth()) {
                    TextButton(
                        onClick = {
                            if (unread.isEmpty()) {
                                Toast.makeText(context, "当前没有未读章节", Toast.LENGTH_SHORT).show()
                            } else {
                                selected.clear()
                                unread.forEach { selected[it.uuid] = true }
                            }
                        },
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text("下载未读章节（${unread.size}）", fontSize = 12.sp)
                    }
                    TextButton(
                        onClick = { selectable.forEach { selected[it.uuid] = true } },
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text("全选未下载", fontSize = 12.sp)
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(
                        onClick = { selected.clear() },
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text("清空", fontSize = 12.sp)
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                    items(chapters, key = { it.uuid }) { chapter ->
                        val record = recordByUuid[chapter.uuid]
                        // 已暂停/失败的章节允许重新入队继续下载，只有未完成或已完成但占用中的才拦截
            val locked = record != null && record.state != DownloadState.FAILED &&
                record.state != DownloadState.PAUSED
                        val checked = !locked && selected[chapter.uuid] == true
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = !locked) {
                                    selected[chapter.uuid] = !checked
                                }
                                .padding(end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { value ->
                                    if (!locked) selected[chapter.uuid] = value
                                },
                                enabled = !locked
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = chapter.name,
                                    fontSize = 14.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (record != null) {
                                    Text(
                                        text = stateLabel(record.state, record.percent, record.error),
                                        fontSize = 11.sp,
                                        color = if (record.state == DownloadState.FAILED) {
                                            MaterialTheme.colorScheme.error
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = selectedCount > 0,
                onClick = {
                    val picked = chapters.filter { selected[it.uuid] == true }
                    picked.forEach { DownloadManager.enqueue(context, comic, it, groupName) }
                    Toast.makeText(context, "已加入下载队列：${picked.size} 话", Toast.LENGTH_SHORT).show()
                    onDismiss()
                }
            ) { Text(if (selectedCount > 0) "开始下载（$selectedCount）" else "开始下载") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

/** 章节下载状态文案 */
fun stateLabel(state: DownloadState, percent: Int, error: String): String = when (state) {
    DownloadState.QUEUED -> "排队中"
    DownloadState.RUNNING -> "下载中 $percent%"
    DownloadState.DONE -> "已下载"
    DownloadState.FAILED -> error.ifBlank { "下载失败" }
    // v2.4.2：用户手动暂停（与下载失败区分，不会自动重排）
    DownloadState.PAUSED -> "已暂停"
}
