package com.gcomic.app.ui.screens

import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gcomic.app.data.AppInfo
import com.gcomic.app.data.Favorites
import com.gcomic.app.data.DownloadManager
import com.gcomic.app.data.UserBackup
import com.gcomic.app.data.online.SourceStore

/** 卡片底色（浅灰）与圆形动作块底色 */
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import com.gcomic.app.ui.components.Rdw
import com.gcomic.app.ui.components.RdwBrandMark
import com.gcomic.app.ui.components.RdwTopBar
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Sync

/** 作者邮箱：关于对话框内展示与反馈入口（与关于页保持一致） */
private const val AUTHOR_EMAIL = "goth_jerry@aliyun.com"

/** 支付宝收款账号（仅赞助转账使用）；若被清空则点击赞助只提示、不跳转 */
private const val ALIPAY_ACCOUNT = "13980914464"

/** v2.5.37：赞助入口临时隐藏开关；改回 true 即可恢复「我的」页赞助卡片与档位弹窗 */
private const val SHOW_SPONSOR = false

/** 赞助档位（元）：仅用于避免误捐大额，不含兑换码、功能解锁或任何特权回报 */
private val SPONSOR_TIERS = listOf(3, 6, 18, 30, 50)

/** 浅灰卡片底（稿件 CARD #F7F9F8） */
private val CardGray = Rdw.Card

/** 圆形动作块底：与卡片底同色阶，避免出现第三种灰 */
private val ActionGray = Rdw.Card

/** 我的页统一绿：图标底与字标高亮都用主色，浅绿底只做 8% 透明铺色 */
private val BrandGreen = Rdw.Green
private val TintGreen = Rdw.Green.copy(alpha = 0.10f)

/** 图标底配色：低饱和六彩，不用高饱和色 */
private val GridOrange = Rdw.SixOrange
private val GridBlue = Rdw.SixBlue
private val GridPurple = Rdw.SixPurple
private val GridRed = Rdw.SixRed

private data class ProfileItem(
    val icon: ImageVector,
    val tint: Color,
    val title: String,
    val desc: String
)

/**
 * 「我的」页（按 w4.png 定稿重做）：
 * 顶栏 GJ COMIC 字标 + 右侧三图标（同步统计 / 关于 / 更多设置）
 * → 浅灰身份卡（GJ COMIC + 绿点 ⓘ，整卡点击弹出关于对话框）
 * → 导出 / 导入阅读记录两个圆形动作块（真实读写收藏记录 + 阅读进度）
 * → 2×2 宫格（阅读设置 / 下载管理 / 图源 / 缓存管理）。
 */
@Composable
fun ProfileScreen(
    onOpenReaderSettings: () -> Unit = {},
    onOpenDownloads: () -> Unit = {},
    onOpenSources: () -> Unit = {},
    onOpenCache: () -> Unit = {}
) {
    val context = LocalContext.current
    // 收藏数量：与书架页共用同一数据源（Favorites 的可观察列表），进入页面即加载，收藏增删后自动刷新
    Favorites.ensureLoaded(context)
    val favoriteCount = Favorites.items.size
    var showAbout by remember { mutableStateOf(false) }
    var pendingBackup by remember { mutableStateOf<UserBackup.Backup?>(null) }
    // 赞助：是否展示档位选择弹窗（点档位直接拉起支付宝）
    var showSponsor by remember { mutableStateOf(false) }

    // v2.4.2：按要求去掉下载管理卡片右侧的「已下载 N 话」提示小字，宫格统一为纯标题
    val items = listOf(
        ProfileItem(Icons.Filled.Settings, GridOrange, "阅读设置", ""),
        ProfileItem(Icons.Filled.Download, GridBlue, "下载管理", ""),
        ProfileItem(Icons.Filled.GridView, GridPurple, "图源", ""),
        ProfileItem(Icons.Filled.CleaningServices, GridRed, "缓存管理", "")
    )

    // 导出：把收藏记录与阅读进度写成 JSON，由用户通过系统文件选择器指定保存目录
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) {
            val content = runCatching { UserBackup.build(context) }.getOrNull()
            val saved = content?.let { UserBackup.writeToDirectory(context, treeUri, it) }
            if (saved == null) {
                toast(context, "导出失败，请换一个目录再试")
            } else {
                val stats = UserBackup.counts(context)
                // Toast 在 Android 12+ 最多显示两行，长文案会被截断，这里主动分行并压缩字数
                toast(
                    context,
                    "已导出：收藏 ${stats.favorites} · 进度 ${stats.progress} · 分组 ${stats.groups}\n" +
                        "含用户设置与图源配置（不含登录态）"
                )
            }
        }
    }

    // 导入第一步：选择备份文件；解析成功后弹出覆盖/合并与范围的二次确认
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { fileUri ->
        if (fileUri != null) {
            val backup = UserBackup.read(context, fileUri)
            if (backup == null) {
                toast(context, "不是可用的阅读记录备份文件")
            } else {
                pendingBackup = backup
            }
        }
    }

    // v2.5.17：底导为透明浮层（条高 56dp + 距底 30dp + 系统导航栏占位），
    // 页尾固定版本号与内容留白都需叠加该占位，避免有手势条/虚拟导航栏的设备上再次被压住
    val navBarBottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    Box(modifier = Modifier.fillMaxSize().background(Rdw.Bg)) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
    ) {
        // 顶栏：稿件 y=60–140px，左品牌字标
        // v2.0.27：已收藏数量从顶栏移除，改到下方身份卡「GJ · COMIC」标识后同行显示，避免两处重复
        RdwTopBar(trailing = {})

        Column(modifier = Modifier.padding(horizontal = Rdw.PageMargin)) {
            Spacer(Modifier.height(12.dp))

            // 身份卡：稿件 268–452px，CARD 底、整卡可点，点击弹出关于信息
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(62.dp)
                    .clickable { showAbout = true },
                shape = RoundedCornerShape(14.dp),
                color = CardGray
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // 身份卡字标改用与顶栏不同的写法：小号分段式（绿色 GJ + 灰隔点 + 字距拉开的 COMIC），
                    // 避免与顶栏 RdwBrandMark 出现两处同样式的 GJ COMIC
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "GJ",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = BrandGreen
                        )
                        Text(
                            text = " · ",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = Rdw.LGray
                        )
                        Text(
                            text = "COMIC",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            letterSpacing = 3.sp,
                            color = Rdw.Gray
                        )
                        // v2.0.27：已收藏数量紧接在「GJ · COMIC」标识右侧同行显示：
                        // 12sp / Normal（不加粗）/ 中性灰 / 无底块无图标
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "已收藏 $favoriteCount",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Normal,
                            color = Rdw.Gray,
                            maxLines = 1
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    // 右侧入口：绿色圆角胶囊底（加长），内含「关于」文字（字间距拉大）+ 右侧白色箭头
                    Box(
                        modifier = Modifier
                            .height(31.dp)
                            .width(96.dp)
                            .background(BrandGreen, RoundedCornerShape(12.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Text(
                                text = "关于",
                                color = Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                // 两字之间明显拉开（末字后的间距会被箭头前的小 Spacer 吞掉，不会顶边）
                                letterSpacing = 6.sp
                            )
                            Spacer(Modifier.width(2.dp))
                            Icon(
                                imageVector = Icons.Filled.ChevronRight,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }

            // 阅读记录导出 / 导入：位于身份卡下方、2×2 宫格上方，两个圆形动作块水平居中
            Spacer(Modifier.height(20.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(26.dp, Alignment.CenterHorizontally)
            ) {
                ProfileAction(
                    icon = Icons.Filled.Upload,
                    label = "导出阅读记录",
                    onClick = { exportLauncher.launch(null) }
                )
                ProfileAction(
                    icon = Icons.Filled.Download,
                    label = "导入阅读记录",
                    onClick = {
                        importLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                    }
                )
            }
            Spacer(Modifier.height(20.dp))

            // 2×2 宫格：稿件 465×331px/块（155×110dp），列间 27px（9dp）、行间 69px（23dp）
            for (rowIndex in 0 until 2) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(9.dp)
                ) {
                    for (colIndex in 0 until 2) {
                        val item = items[rowIndex * 2 + colIndex]
                        ProfileGridItem(
                            item = item,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                when (item.title) {
                                    "阅读设置" -> onOpenReaderSettings()
                                    "下载管理" -> onOpenDownloads()
                                    "图源" -> onOpenSources()
                                    "缓存管理" -> onOpenCache()
                                }
                            }
                        )
                    }
                }
                if (rowIndex == 0) Spacer(Modifier.height(23.dp))
            }
            Spacer(Modifier.height(26.dp))

            // 赞助卡片：位于 2×2 宫格下方、页尾固定版本号上方。
            // 纯赞助：无兑换码、无任何特权回报，档位仅用于避免误捐大额。
            // v2.5.37：SHOW_SPONSOR=false 时整张卡片不渲染（代码保留，便于随时恢复）
            if (SHOW_SPONSOR) {
                SponsorCard(onClick = { showSponsor = true })
                Spacer(Modifier.height(26.dp))
            }
            // 底导为透明浮层，页尾留白保证最后一行不被遮挡
            // v2.5.17：底导顶部 30dp + 56dp = 86dp，再叠加底部固定版本号占位（约 16dp）与 18dp 余量
            Spacer(Modifier.height(120.dp + navBarBottomInset))
        }

        val backup = pendingBackup
        if (backup != null) {
            ImportDialog(
                context = context,
                onDismiss = { pendingBackup = null },
                onConfirm = { options ->
                    val stats = runCatching {
                        UserBackup.apply(context, backup, options)
                    }.getOrNull()
                    if (stats == null) {
                        toast(context, "导入失败，请确认备份文件是否完整")
                    } else {
                        // 合并模式下统计的是「新增」条数（+N 表示新写入），并保证每行不超过 Toast 单行宽度
                        toast(
                            context,
                            "导入完成：收藏+${stats.favorites} · 进度+${stats.progress} · 分组 ${stats.groups}\n" +
                                "设置 ${stats.settings} 项 · 图源配置 ${stats.sources} 项"
                        )
                    }
                    pendingBackup = null
                }
            )
        }

        if (showAbout) {
            AboutDialog(context = context, onDismiss = { showAbout = false })
        }

        // 赞助档位选择：点档位直接拉起支付宝；账号未配置时只提示、不跳转。
        // v2.5.37：入口隐藏后弹窗同样不触发
        if (SHOW_SPONSOR && showSponsor) {
            SponsorDialog(
                onDismiss = { showSponsor = false },
                onPick = { amount ->
                    if (ALIPAY_ACCOUNT.isBlank()) {
                        toast(context, "赞助收款账号尚未配置，暂不可跳转支付宝")
                    } else if (!launchAlipayTransfer(context, ALIPAY_ACCOUNT, amount)) {
                        toast(context, "未检测到支付宝，请在支付宝内手动转账")
                    }
                }
            )
        }
    }
    // 页尾版本号：稿件为页面最底部灰色小字（无解释文案），色 #9A9A9A、11sp、水平居中，固定不随滚动
    // v2.5.17：底导顶部位于 30dp + 56dp = 86dp（未计系统导航栏），版本号底边由原来的 92dp 上移到 106dp，
    // 与底导之间留出约 20dp 呼吸间距，避免贴死或被透明浮层压住
    Text(
        text = "v${AppInfo.version(context)}",
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .padding(bottom = 106.dp + navBarBottomInset),
        fontSize = 11.sp,
        color = Color(0xFF9A9A9A),
        textAlign = TextAlign.Center
    )
    }
}

/** 圆形图标动作块：稿件圆形浅灰底 + 图标，下方一行说明 */
@Composable
private fun ProfileAction(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .background(ActionGray, CircleShape)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = Rdw.Ink,
                modifier = Modifier.size(16.dp)
            )
        }
        Spacer(Modifier.height(7.dp))
        Text(
            text = label,
            fontSize = Rdw.SubSize,
            color = Rdw.Gray
        )
    }
}

/** 宫格卡片（新版）：白底 + 1dp 灰描边 + 16dp 圆角，左上浅绿圆角图标、右上灰色箭头，说明小字跟在名称右侧 */
@Composable
private fun ProfileGridItem(
    item: ProfileItem,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        modifier = modifier
            .height(104.dp)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = Color.White,
        border = BorderStroke(1.dp, Rdw.Line)
    ) {
        Box {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 13.dp)) {
                Box(
                    modifier = Modifier
                        .size(31.dp)
                        .background(TintGreen, RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        item.icon,
                        contentDescription = null,
                        tint = BrandGreen,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(Modifier.height(11.dp))
                // 名称与说明同行：说明小字紧跟在名称右侧，不再压到名称下方（下方会顶到卡片底部而看不清）
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = item.title,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = Rdw.Ink
                    )
                    if (item.desc.isNotEmpty()) {
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = item.desc,
                            fontSize = Rdw.SubSize,
                            color = Rdw.Gray,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                    }
                }
            }
            Icon(
                Icons.Filled.ChevronRight,
                contentDescription = null,
                tint = Rdw.LGray,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 13.dp, end = 10.dp)
                    .size(16.dp)
            )
        }
    }
}


/**
 * 赞助卡片：沿用宫格卡片规范（白底 + 1dp 灰描边 + 16dp 圆角 + 浅绿圆角图标底），
 * 右侧为绿色圆角胶囊入口；文案明确「纯赞助 / 无特权回报 / 自愿」。
 */
@Composable
private fun SponsorCard(onClick: () -> Unit) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = Color.White,
        border = BorderStroke(1.dp, Rdw.Line)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(31.dp)
                    .background(TintGreen, RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Filled.Favorite,
                    contentDescription = null,
                    tint = BrandGreen,
                    modifier = Modifier.size(18.dp)
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "赞助 GJ comic",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = Rdw.Ink
                )
            }
            Spacer(Modifier.width(10.dp))
            Box(
                modifier = Modifier
                    .height(28.dp)
                    .width(74.dp)
                    .background(BrandGreen, RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "支持",
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 2.sp
                    )
                    Spacer(Modifier.width(1.dp))
                    Icon(
                        Icons.Filled.ChevronRight,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }
    }
}

/** 赞助档位选择：3 / 6 / 18 / 30 / 50 元，仅用于避免大额捐赠，点档位直接跳转支付宝 */
@Composable
private fun SponsorDialog(
    onDismiss: () -> Unit,
    onPick: (Int) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(20.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text("赞助 GJ comic", fontSize = 17.sp, fontWeight = FontWeight.Bold) },
        text = {
            // 五档在小屏 / 大字体下可能超高，加垂直滚动保证末尾档位不被裁切
            Column(Modifier.verticalScroll(rememberScrollState())) {
                SPONSOR_TIERS.forEach { amount ->
                    SponsorTierRow(amount = amount, onClick = { onPick(amount) })
                    Spacer(Modifier.height(8.dp))
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
private fun SponsorTierRow(amount: Int, onClick: () -> Unit) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = Color.White,
        border = BorderStroke(1.dp, Rdw.Line)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "$amount 元",
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = BrandGreen
            )
            Spacer(Modifier.weight(1f))
            Text(text = "去支付宝", fontSize = Rdw.SubSize, color = Rdw.Gray)
            Icon(
                Icons.Filled.ChevronRight,
                contentDescription = null,
                tint = Rdw.LGray,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

/**
 * 拉起支付宝转账页：
 * alipays://platformapi/startapp?appId=20000116&actionType=toAccount&account=<账号>&amount=<金额>
 * 实测支付宝 12.x 账号通常可带入、金额是否带入与风控/登录态有关，也可能只停在首页；
 * 故弹窗内提示用户核对或手动填写金额，并提供账号复制兜底。
 * 返回 false 表示未安装支付宝或拉起异常，由调用方提示手动转账。
 */
private fun launchAlipayTransfer(context: Context, account: String, amount: Int): Boolean {
    val uri = android.net.Uri.parse(
        "alipays://platformapi/startapp?appId=20000116&actionType=toAccount" +
            "&account=$account&amount=$amount"
    )
    return runCatching {
        context.startActivity(
            android.content.Intent(android.content.Intent.ACTION_VIEW, uri).apply {
                addCategory(android.content.Intent.CATEGORY_BROWSABLE)
                setPackage("com.eg.android.AlipayGphone")
                addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        )
        true
    }.getOrDefault(false)
}

/** 导入二次确认：覆盖 / 合并二选一 + 导入收藏记录 / 阅读进度两个可勾选项 */
@Composable
private fun ImportDialog(
    context: Context,
    onDismiss: () -> Unit,
    onConfirm: (UserBackup.Options) -> Unit
) {
    var replace by remember { mutableStateOf(false) }
    var importFavorites by remember { mutableStateOf(true) }
    var importProgress by remember { mutableStateOf(true) }
    // 用户设置默认不导入：不勾选时本机设置保持原样
    var importSettings by remember { mutableStateOf(false) }
    // 图源配置默认不导入：不勾选时本机脚本设置项保持原样
    var importSources by remember { mutableStateOf(false) }

    val nothingSelected = !importFavorites && !importProgress && !importSettings && !importSources

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(20.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text("导入阅读记录", fontSize = 17.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    text = "导入方式",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(4.dp))
                ImportModeRow(
                    selected = !replace,
                    title = "合并",
                    desc = "与本机数据合并，重复的收藏自动去重，分组只补缺失项，已有阅读进度保留",
                    onClick = { replace = false }
                )
                ImportModeRow(
                    selected = replace,
                    title = "覆盖",
                    desc = "先清空本机收藏、分组与阅读进度，全部换成文件内容",
                    onClick = { replace = true }
                )
                if (replace) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "覆盖会清空本机对应数据（含收藏分组）且无法撤销，请确认后再导入。",
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        color = GridRed
                    )
                }

                Spacer(Modifier.height(10.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Spacer(Modifier.height(6.dp))
                CheckRow(
                    checked = importFavorites,
                    label = "导入收藏记录（含分组）",
                    onToggle = { importFavorites = !importFavorites }
                )
                CheckRow(
                    checked = importProgress,
                    label = "导入阅读进度",
                    onToggle = { importProgress = !importProgress }
                )
                CheckRow(
                    checked = importSettings,
                    label = "同时导入用户设置",
                    onToggle = { importSettings = !importSettings }
                )
                CheckRow(
                    checked = importSources,
                    label = "导入图源配置（脚本设置项，不含登录态）",
                    onToggle = { importSources = !importSources }
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = !nothingSelected,
                onClick = {
                    onConfirm(
                        UserBackup.Options(
                            replace = replace,
                            favorites = importFavorites,
                            progress = importProgress,
                            settings = importSettings,
                            sources = importSources
                        )
                    )
                    onDismiss()
                }
            ) { Text("确认导入") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
private fun ImportModeRow(
    selected: Boolean,
    title: String,
    desc: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 14.sp,
                fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal
            )
            Text(
                text = desc,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun CheckRow(checked: Boolean, label: String, onToggle: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(checked = checked, onCheckedChange = { onToggle() })
        Text(label, fontSize = 14.sp)
    }
}

/** 关于信息对话框：原「关于」入口删除后，信息并入身份卡的 ⓘ */
@Composable
private fun AboutDialog(context: Context, onDismiss: () -> Unit) {
    val sources = runCatching {
        SourceStore.enabled(context).joinToString("、") { it.name }.ifEmpty { "未启用" }
    }.getOrDefault("未启用")

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(20.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                text = "关于 ${AppInfo.NAME}",
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                AboutRow("版本", "v${AppInfo.version(context)}")
                AboutRow("包名", AppInfo.packageName(context))
                AboutRow("在线图源", sources)
                AboutRow("数据存储", "全部数据保存在本机，不收集、不上传个人信息")
                Spacer(Modifier.height(10.dp))
                // 作者邮箱：标签与地址同一行（左侧标签对齐上面的 AboutRow 标签列）
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "作者邮箱",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.width(72.dp)
                    )
                    Text(
                        text = AUTHOR_EMAIL,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .weight(1f)
                            .clickable {
                                runCatching {
                                    context.startActivity(
                                        android.content.Intent(
                                            android.content.Intent.ACTION_SENDTO,
                                            android.net.Uri.parse("mailto:$AUTHOR_EMAIL")
                                        )
                                    )
                                }.onFailure {
                                    toast(context, "未找到邮件应用，作者邮箱：$AUTHOR_EMAIL")
                                }
                            }
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("知道了") }
        }
    )
}

@Composable
private fun AboutRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            fontSize = 13.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(72.dp)
        )
        Text(value, fontSize = 13.sp, modifier = Modifier.weight(1f))
    }
}

private fun toast(context: Context, message: String) {
    Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
}
