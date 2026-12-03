package com.gcomic.app.ui.components

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.gcomic.app.data.online.js.VeneraEngine
import com.gcomic.app.data.online.js.VeneraSourceSettings

/**
 * 脚本图源的设置面板。
 *
 * 设置项结构来自脚本自身声明的 `settings`（[VeneraSourceSettings.defs]），宿主只负责画控件和存值：
 * - `switch` 画开关，`select` 画下拉，其余类型（input 等）一律画单行输入框；
 * - 保存写进 `venera_src_<scriptKey>` 的 `s_<key>`，随后让引擎丢掉该脚本的加载缓存，
 *   使脚本重新 init() 时能读到新值（不少脚本只在 init 里读一次 base_url 之类的设置）。
 *
 * 不提供「重置全部」：设置项本身就是覆盖脚本默认值，删掉即回落，用户改回原值即可。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VeneraSourceSettingsDialog(
    sourceName: String,
    scriptKey: String,
    settingsJson: String,
    onDismiss: () -> Unit,
    onSaved: () -> Unit = {}
) {
    val context = LocalContext.current
    val defs = remember(settingsJson) { VeneraSourceSettings.defs(settingsJson) }

    // key -> 编辑中的值。select 存选项 value，switch 存 "true"/"false"，输入类存原文
    val drafts = remember(defs, scriptKey) {
        mutableStateMapOf<String, String>().apply {
            defs.forEach { d ->
                val saved = VeneraSourceSettings.currentJson(context, scriptKey, d)
                put(
                    d.key,
                    if (d.type == "switch") {
                        if (VeneraSourceSettings.isTrue(saved)) "true" else "false"
                    } else {
                        VeneraSourceSettings.plainText(saved)
                    }
                )
            }
        }
    }

    fun save() {
        defs.forEach { d ->
            val raw = drafts[d.key] ?: return@forEach
            val text = raw.trim()
            // 文本类留空 = 清除覆盖，回到脚本默认值
            val json: String? = when (d.type) {
                "switch" -> if (raw == "true") "true" else "false"
                "select" -> if (text.isEmpty()) null else VeneraSourceSettings.quoteText(raw)
                else -> when {
                    text.isEmpty() -> null
                    // 脚本默认值是数字时保持数字类型，避免把 "3" 当字符串塞回去
                    isPlainNumber(d.defaultJson) && text.matches(Regex("-?\\d+(\\.\\d+)?")) -> text
                    else -> VeneraSourceSettings.quoteText(text)
                }
            }
            val saved = VeneraSourceSettings.savedJson(context, scriptKey, d.key)
            val effective = VeneraSourceSettings.currentJson(context, scriptKey, d)
            when {
                // 留空：只清理已有的覆盖项
                json == null -> if (saved != null) VeneraSourceSettings.setValue(context, scriptKey, d.key, null)
                // 没改过又等于脚本默认值：不写入，避免把默认值固化成「已修改」
                saved == null && json == effective -> Unit
                json == saved -> Unit
                // 改回脚本默认值：顺手清掉覆盖，界面回到「未修改」
                json == d.defaultJson -> VeneraSourceSettings.setValue(context, scriptKey, d.key, null)
                else -> VeneraSourceSettings.setValue(context, scriptKey, d.key, json)
            }
        }
        // 设置项可能被脚本 init() 读取，这里丢弃加载缓存，下一次取数时脚本会重新初始化
        VeneraEngine.invalidate(scriptKey)
        Toast.makeText(context, "设置已保存", Toast.LENGTH_SHORT).show()
        onSaved()
        onDismiss()
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(14.dp), color = Rdw.Bg) {
            Column(Modifier.widthIn(min = 280.dp, max = 420.dp).padding(horizontal = 18.dp, vertical = 16.dp)) {
                Text(
                    text = "$sourceName · 设置",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    color = Rdw.Ink
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "修改后立即对本图源生效，留空表示按脚本默认值。",
                    fontSize = 11.sp,
                    color = Rdw.Gray
                )
                Spacer(Modifier.height(10.dp))
                HorizontalDivider(color = Rdw.Line)
                LazyColumn(Modifier.heightIn(max = 400.dp)) {
                    items(defs, key = { it.key }) { d ->
                        SettingRow(
                            label = d.label,
                            type = d.type,
                            options = d.options,
                            value = drafts[d.key].orEmpty(),
                            onValueChange = { drafts[d.key] = it }
                        )
                        HorizontalDivider(color = Rdw.Line)
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onDismiss) { Text("取消", fontSize = 13.sp) }
                    TextButton(onClick = { save() }) { Text("保存", fontSize = 13.sp, color = Rdw.Green) }
                }
            }
        }
    }
}

/** 单个设置项的控件：开关 / 下拉 / 文本输入 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingRow(
    label: String,
    type: String,
    options: List<VeneraSourceSettings.Option>,
    value: String,
    onValueChange: (String) -> Unit
) {
    when {
        type == "switch" -> {
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(label, fontSize = 13.sp, color = Rdw.Ink, modifier = Modifier.weight(1f))
                Switch(
                    checked = value == "true",
                    onCheckedChange = { onValueChange(if (it) "true" else "false") },
                    colors = SwitchDefaults.colors(checkedTrackColor = Rdw.Green)
                )
            }
        }
        type == "select" && options.isNotEmpty() -> {
            var expanded by remember { mutableStateOf(false) }
            val shown = options.firstOrNull { it.value == value }?.text ?: value.ifBlank { "脚本默认" }
            Box {
                Row(
                    modifier = Modifier.fillMaxWidth().clickable { expanded = true }.padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(label, fontSize = 13.sp, color = Rdw.Ink, modifier = Modifier.weight(1f))
                    Text(
                        text = shown,
                        fontSize = 13.sp,
                        color = Rdw.Green,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    DropdownMenuItem(
                        text = { Text("脚本默认", fontSize = 13.sp) },
                        onClick = {
                            onValueChange("")
                            expanded = false
                        }
                    )
                    options.forEach { opt ->
                        DropdownMenuItem(
                            text = { Text(opt.text, fontSize = 13.sp) },
                            onClick = {
                                onValueChange(opt.value)
                                expanded = false
                            }
                        )
                    }
                }
            }
        }
        else -> {
            OutlinedTextField(
                value = value,
                onValueChange = onValueChange,
                label = { Text(label, fontSize = 12.sp) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)
            )
        }
    }
}

/** 脚本默认值是否为裸数字（用来决定输入内容要不要保持数字类型） */
private fun isPlainNumber(json: String): Boolean =
    json != "null" && json.isNotBlank() && json.matches(Regex("-?\\d+(\\.\\d+)?"))
