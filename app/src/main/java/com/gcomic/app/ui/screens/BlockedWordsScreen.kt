package com.gcomic.app.ui.screens

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gcomic.app.data.ReaderSettingsStore
import com.gcomic.app.ui.components.Rdw
import com.gcomic.app.ui.components.SetPageTitle
import com.gcomic.app.ui.components.SetPageTopBar

/**
 * 屏蔽词管理页：
 * - 顶部输入框支持一次录入多个词（逗号 / 顿号 / 空格 / 换行分隔）
 * - 列表支持单条勾选、全选 / 取消全选、删除所选、清空全部
 * - 命中屏蔽词的在线漫画在搜索 / 推荐 / 分类 / 书架列表中隐藏
 */
@Composable
fun BlockedWordsScreen(onBack: () -> Unit = {}) {
    val context = LocalContext.current
    // 直接读内存态，增删后自动重组
    val words = ReaderSettingsStore.blockedWords
    val selected = remember { mutableStateListOf<String>() }
    var input by remember { mutableStateOf("") }
    var confirmClear by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    // 词条被删掉后，从勾选集里剔除失效项
    LaunchedEffect(words) { selected.retainAll { it in words } }

    fun commitInput() {
        val tokens = input.split(',', '，', '、', ' ', '\n', '\t')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return
        val added = ReaderSettingsStore.addBlockedWords(context, tokens)
        Toast.makeText(
            context,
            if (added > 0) "已添加 $added 个屏蔽词" else "这些词已在列表中",
            Toast.LENGTH_SHORT
        ).show()
        input = ""
    }

    Scaffold(
        topBar = { SetPageTopBar(onBack = onBack) }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp)
        ) {
            SetPageTitle("屏蔽词管理")

            // ---- 录入区 ----
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    placeholder = { Text("输入屏蔽词，多个用逗号分隔", fontSize = 13.sp, color = Rdw.Gray) },
                    textStyle = TextStyle(fontSize = 14.sp, color = Rdw.Ink),
                    shape = RoundedCornerShape(10.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { commitInput() })
                )
                Spacer(Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .height(46.dp)
                        .background(Rdw.Green, RoundedCornerShape(10.dp))
                        .clickable { commitInput() }
                        .padding(horizontal = 16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("添加", color = Color.White, fontSize = 14.sp)
                }
            }

            Spacer(Modifier.height(10.dp))

            // ---- 操作条：全选 / 删除所选 / 清空 ----
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val allSelected = words.isNotEmpty() && selected.size == words.size
                Text(
                    text = if (allSelected) "取消全选" else "全选",
                    fontSize = 14.sp,
                    color = Rdw.Green,
                    modifier = Modifier
                        .clickable {
                            if (allSelected) {
                                selected.clear()
                            } else {
                                selected.clear()
                                selected.addAll(words)
                            }
                        }
                        .padding(vertical = 8.dp, horizontal = 4.dp)
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    text = "删除所选${if (selected.isNotEmpty()) "(${selected.size})" else ""}",
                    fontSize = 14.sp,
                    color = if (selected.isEmpty()) Rdw.LGray else Rdw.Green,
                    modifier = Modifier
                        .clickable(enabled = selected.isNotEmpty()) { confirmDelete = true }
                        .padding(vertical = 8.dp, horizontal = 4.dp)
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = "共 ${words.size} 个",
                    fontSize = 13.sp,
                    color = Rdw.Gray
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = "清空",
                    fontSize = 14.sp,
                    color = if (words.isEmpty()) Rdw.LGray else Rdw.Green,
                    modifier = Modifier
                        .clickable(enabled = words.isNotEmpty()) { confirmClear = true }
                        .padding(vertical = 8.dp, horizontal = 4.dp)
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(Rdw.LGray.copy(alpha = 0.35f))
            )

            // ---- 词条列表 ----
            if (words.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                    Text(
                        text = "还没有屏蔽词\n命中屏蔽词的漫画会在搜索、推荐、分类与书架中隐藏\n简体 / 繁体自动互通：输入简体也能命中繁体书名，反之亦然",
                        fontSize = 13.sp,
                        color = Rdw.Gray,
                        lineHeight = 20.sp,
                        modifier = Modifier.padding(top = 40.dp)
                    )
                }
            } else {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    items(words, key = { it }) { word ->
                        val checked = word in selected
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .clickable {
                                    if (checked) selected.remove(word) else selected.add(word)
                                },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = {
                                    if (checked) selected.remove(word) else selected.add(word)
                                },
                                colors = CheckboxDefaults.colors(
                                    checkedColor = Rdw.Green,
                                    uncheckedColor = Rdw.LGray
                                )
                            )
                            Text(
                                text = word,
                                fontSize = 15.sp,
                                color = Rdw.Ink,
                                maxLines = 1,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(1.dp)
                                .background(Rdw.LGray.copy(alpha = 0.25f))
                        )
                    }
                    item { Spacer(Modifier.height(60.dp)) }
                }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("删除所选屏蔽词", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Rdw.Ink) },
            text = {
                Text(
                    "将删除 ${selected.size} 个屏蔽词，被屏蔽的漫画会重新出现在列表中。",
                    fontSize = 13.sp,
                    color = Rdw.Gray
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val removed = ReaderSettingsStore.removeBlockedWords(context, selected.toList())
                    selected.clear()
                    confirmDelete = false
                    Toast.makeText(context, "已删除 $removed 个屏蔽词", Toast.LENGTH_SHORT).show()
                }) { Text("删除", color = Rdw.Green) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("取消", color = Rdw.Gray) }
            },
            shape = RoundedCornerShape(16.dp),
            containerColor = Rdw.Bg
        )
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("清空屏蔽词", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Rdw.Ink) },
            text = { Text("将清空全部 ${words.size} 个屏蔽词。", fontSize = 13.sp, color = Rdw.Gray) },
            confirmButton = {
                TextButton(onClick = {
                    ReaderSettingsStore.clearBlockedWords(context)
                    selected.clear()
                    confirmClear = false
                    Toast.makeText(context, "已清空屏蔽词", Toast.LENGTH_SHORT).show()
                }) { Text("清空", color = Rdw.Green) }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text("取消", color = Rdw.Gray) }
            },
            shape = RoundedCornerShape(16.dp),
            containerColor = Rdw.Bg
        )
    }
}
