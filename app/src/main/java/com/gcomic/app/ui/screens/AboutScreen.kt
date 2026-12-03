package com.gcomic.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Email
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gcomic.app.data.AppInfo
import com.gcomic.app.data.update.AppUpdater
import com.gcomic.app.data.update.UpdatePrefs
import com.gcomic.app.data.update.UpdateState
import com.gcomic.app.data.online.SourceStore

/** 关于页：应用信息、功能说明与数据存储说明 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    // 更新偏好是一次性读 SP 的，进页面确保已载入，避免开关显示默认值
    LaunchedEffect(Unit) { UpdatePrefs.ensureLoaded(context) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("关于", color = MaterialTheme.colorScheme.primary) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                // Scaffold 已按状态栏处理顶部 inset，TopAppBar 再补一次会多出一段空白
                windowInsets = WindowInsets(0, 0, 0, 0),
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(18.dp))
            Box(
                Modifier
                    .size(72.dp)
                    .background(
                        Brush.linearGradient(listOf(Color(0xFF0E9A4C), Color(0xFF0A7A3C))),
                        CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text("G", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(12.dp))
            Text(AppInfo.NAME, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Text(
                text = "版本 v${AppInfo.version(context)}",
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(20.dp))

            AboutCard(title = "更新") {
                // 手动检查：点击即请求 GitHub Releases，结果由全局 AppUpdateHost 弹窗呈现
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { AppUpdater.checkManually(context) }
                        .padding(vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("检查更新", fontSize = 13.sp, modifier = Modifier.weight(1f))
                    Text(
                        text = when (val state = AppUpdater.state) {
                            is UpdateState.Checking -> "检查中…"
                            is UpdateState.Available -> "发现 v${state.info.versionName}"
                            is UpdateState.Downloading ->
                                if (state.percent >= 0) "下载中 ${state.percent}%" else "下载中"
                            is UpdateState.Ready -> "待安装"
                            else -> "v${AppInfo.version(context)}"
                        },
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.width(4.dp))
                    Icon(
                        Icons.Filled.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                }
                // 自动检查：启动时静默请求，受 6 小时间隔与「稍后再说」24 小时忽略控制
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("自动检查更新", fontSize = 13.sp)
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "自动检查频率在「阅读设置 → 应用更新」中调整（每天 / 每周 / 不检查）",
                            fontSize = 11.sp,
                            lineHeight = 16.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = UpdatePrefs.autoCheckInterval.label,
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(Modifier.height(12.dp))

            AboutCard(title = "简介") {
                Text(
                    text = "GJ comic是一个自用的漫画阅读器：可扫描手机本地漫画目录直接阅读，" +
                        "也可通过在线图源搜索漫画、收藏并在线阅读。",
                    fontSize = 13.sp,
                    lineHeight = 21.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(12.dp))

            AboutCard(title = "功能") {
                listOf(
                    "本地漫画目录扫描与阅读",
                    "在线图源搜索、详情与章节阅读",
                    "收藏、分组与阅读历史管理",
                    "翻页方式、背景、亮度等阅读设置"
                ).forEach { line ->
                    Row(modifier = Modifier.padding(vertical = 3.dp)) {
                        Text("·", fontSize = 13.sp, color = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(8.dp))
                        Text(line, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))

            AboutCard(title = "应用信息") {
                InfoRow("应用名称", AppInfo.NAME)
                InfoRow("版本号", AppInfo.version(context))
                InfoRow("包名", AppInfo.packageName(context))
                InfoRow("在线图源", SourceStore.enabled(context).joinToString("、") { it.name }.ifEmpty { "未启用" })
                InfoRow("数据存储", "全部数据保存在本机，不收集、不上传个人信息")
            }
            Spacer(Modifier.height(12.dp))

            AboutCard(title = "联系作者") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { sendMail(context) }
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Filled.Email,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = AUTHOR_EMAIL,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f)
                    )
                    Text("点击发邮件", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "使用中遇到问题、想反馈图源失效或提出建议，都可以发邮件给作者。" +
                        "反馈时附上「关于」里的版本号，以及出问题的图源名称，便于定位。",
                    fontSize = 12.sp,
                    lineHeight = 19.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(28.dp))
        }
    }
}

/** 作者联系邮箱（关于页展示与反馈入口） */
private const val AUTHOR_EMAIL = "goth_jerry@aliyun.com"

/** 打开系统邮件客户端给作者发信；没有邮件客户端时提示邮箱地址，便于手动复制 */
private fun sendMail(context: android.content.Context) {
    val intent = android.content.Intent(
        android.content.Intent.ACTION_SENDTO,
        android.net.Uri.parse("mailto:$AUTHOR_EMAIL")
    ).apply {
        putExtra(android.content.Intent.EXTRA_SUBJECT, "${AppInfo.NAME} 反馈")
        putExtra(
            android.content.Intent.EXTRA_TEXT,
            "\n\n——\n版本：v${AppInfo.version(context)}\n"
        )
    }
    runCatching { context.startActivity(intent) }.onFailure {
        android.widget.Toast.makeText(
            context,
            "未找到邮件应用，作者邮箱：$AUTHOR_EMAIL",
            android.widget.Toast.LENGTH_LONG
        ).show()
    }
}

@Composable
private fun AboutCard(title: String, content: @Composable () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            content()
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            fontSize = 13.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(76.dp)
        )
        Text(value, fontSize = 13.sp, modifier = Modifier.weight(1f))
    }
}
