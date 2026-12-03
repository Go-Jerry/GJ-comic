package com.gcomic.app.ui.screens

import android.annotation.SuppressLint
import com.gcomic.app.data.online.NativeLogin
import com.gcomic.app.data.online.SourceCredential
import com.gcomic.app.data.online.SourceReauth
import android.os.Message
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.gcomic.app.data.online.SourceLogin
import com.gcomic.app.data.online.SourceStore
import com.gcomic.app.ui.components.InfoDot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONObject
import kotlin.coroutines.resume

/**
 * 图源登录窗口（GJ comic 风格的原生登录页）。
 *
 * 交互与布局：
 * - 顶部栏：圆形关闭按钮 + 图源名 + 右上「完成」；
 * - 主卡片：登录方式标签（由 [SourceLogin.Spec.methodLabel] 决定，不同图源不同条目标签）
 *   ＋ 站点登录区（WebView 直接打开该图源的登录地址，不额外放任何功能说明文字）
 *   ＋ 底部「完成登录」按钮；
 * - 登录完成后点「完成登录」把站点 Cookie 存到本地（[SourceLogin]），此后该图源请求自动携带。
 *
 * 说明：本页只搬运站点自身的登录流程，不代填账号密码、不绕过任何验证码；
 * 账号密码 / 验证码一律在站点页面里由用户自行输入与完成。
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun SourceLoginScreen(sourceId: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val spec = remember(sourceId) { SourceLogin.specFor(context, sourceId) }

    if (spec == null) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text("该图源不需要登录", fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(12.dp))
            Button(onClick = onBack) { Text("返回") }
        }
        return
    }

    // 可切换的登录入口（主入口 + 备用入口）：某个入口 404 / 无登录按钮时点「换入口」切换
    val baseEntries = remember(spec.id) { SourceLogin.entries(spec) }
    var entries by remember(spec.id) { mutableStateOf(baseEntries) }
    var entryIndex by remember(spec.id) { mutableIntStateOf(0) }
    var diverting by remember(spec.id) { mutableStateOf(false) }
    val currentEntry = entries.getOrElse(entryIndex) { spec.loginUrl }
    // 打开窗口时的 Cookie 快照：点「完成」时用于判断是否真的产生了登录态
    val baseline = remember(spec.id) { readCookies(spec) }
    var askConfirm by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var reloadKey by remember { mutableIntStateOf(0) }
    // 渲染进程崩溃次数：崩溃后自动重建登录页 WebView，但连续崩溃（站点太吃内存）时
    // 最多自动重建 2 次，之后只提示，避免无限重建打转
    var webCrashes by remember(spec.id) { mutableIntStateOf(0) }
    var loggedIn by remember(spec.id) { mutableStateOf(SourceLogin.isLoggedIn(context, spec.id)) }
    // 「导入登录态」原生通道：完全不打开站点登录网页，直接把 Cookie 串写进本地登录记录
    // （腾讯这类把 WebView 账号密码登录判成「登录异常」的站点，这是唯一零网页、零二维码的路）
    var showImport by remember(spec.id) { mutableStateOf(false) }
    var importText by remember(spec.id) { mutableStateOf("") }
    // 保存后正在等站点自检结果（用于按钮转圈，避免用户连点）
    var authVerifying by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    // ---------------------------------------------- 原生授权登录（腾讯动漫这类只给扫码的站点）
    // 不把站点网页直接摆给用户：先用 GJ 自己的按钮选「微信 / QQ / 手机号」，
    // 真正的授权仍在官方页面里跑（只是藏在后台、高度 1dp），页面里找不到入口时才退回网页登录。
    val nativeAuth = spec.appTargets.isNotEmpty()
    // 带站内引导脚本的图源（腾讯动漫扫码、哔咔网页版）直接在窗口里给网页：
    // 扫码 / 表单都必须在网页里完成，先摆一排「唤起微信 / 唤起 QQ」按钮只会让人点了没反应
    var showWeb by remember(spec.id) {
        // 界面规范：任何图源都不默认把站点网页摆给用户。网页区域一律先收起（1dp 后台加载），
        // 只在用户主动点「打开站点登录页 / 改用网页登录」时才撑开，并始终带软件自己的外壳。
        mutableStateOf(false)
    }
    // ---------------------------------------- 原生账号密码表单（哔咔网页版这类「登录藏在弹窗里」的站点）
    // 站点把登录做成首页弹窗 + 线路选择，直接把网页摆给用户等于让人在乱页里找输入框；
    // 这里只给一个 GJ comic 风格的表单，真正的提交仍在后台网页里由站点自己完成（不碰它的签名）。
    val picNative = spec.nativePassword
    var picaAccount by remember(spec.id) { mutableStateOf("") }
    var picaPassword by remember(spec.id) { mutableStateOf("") }
    var picaPwdVisible by remember(spec.id) { mutableStateOf(false) }
    var picaBusy by remember(spec.id) { mutableStateOf(false) }
    var picaTip by remember(spec.id) { mutableStateOf<String?>(null) }
    var picaSubmitSeq by remember(spec.id) { mutableIntStateOf(0) }
    // -------------------------- App 内直连登录（调站点账号接口，全程不出现网页）
    // 只对接口可确认的图源启用（见 NativeLogin.providers）；其余图源继续走下面的网页兜底。
    val natProvider = NativeLogin.providerFor(spec.id)
    // 「记住账号密码」：勾上后登录态过期（站点回 401）会用本地凭据自动重登。
    // 默认沿用上次的选择（本地已存凭据即为勾选状态），用户不勾就不保存任何密码。
    var rememberCred by remember(spec.id) { mutableStateOf(SourceCredential.has(context, spec.id)) }
    var natBusy by remember(spec.id) { mutableStateOf(false) }
    var natTip by remember(spec.id) { mutableStateOf<String?>(null) }
    var natSubmitSeq by remember(spec.id) { mutableIntStateOf(0) }
    var authTip by remember(spec.id) { mutableStateOf<String?>(null) }
    // ------------------------------------------------------ 二维码原生卡片（不显示网页画面）
    // 只把后台页面 DOM 里的二维码图片取出来单独显示；腾讯页面元素一个都不渲染给用户看
    val qrOnly = spec.qrOnly
    var qrUrl by remember(spec.id) { mutableStateOf<String?>(null) }
    // 默认不给用户看二维码图：只有微信没装 / 存相册失败时才退回显示（qrFallback = true）
    var qrFallback by remember(spec.id) { mutableStateOf(false) }
    var qrBusy by remember(spec.id) { mutableStateOf(false) }
    // 二维码已存进相册（此时界面给的是「去微信相册里识别」的步骤，而不是二维码本身）
    var qrSaved by remember(spec.id) { mutableStateOf(false) }
    // 上一次提示过的登录信号（账号 + 票据键），避免轮询每 1.2 秒重复弹同一条提示
    var lastSignal by remember(spec.id) { mutableStateOf<String?>(null) }
    // WebView 引用（用于返回键回退与销毁；用普通数组持有，避免在布局阶段写 Compose 状态）
    val holder = remember(spec.id) { arrayOfNulls<WebView>(1) }

    // 分流（线路发现）：哔咔漫画这类主域不可达的站点，先解析出当前可用线路再打开登录页
    LaunchedEffect(spec.id) {
        val divert = spec.divertUrl?.takeIf { it.isNotBlank() } ?: return@LaunchedEffect
        diverting = true
        loading = true
        val live = SourceLogin.resolveDivert(divert)
        diverting = false
        if (!live.isNullOrBlank() && live !in entries) {
            entries = listOf(live) + entries
            entryIndex = 0
            loading = true
            reloadKey++
        }
    }

    // 授权在微信 / QQ 里完成后，官方页面会把票据写回 Cookie：
    // 这里轮询登录信号，命中后**不再自动保存退出**——只在顶部提示「检测到的账号与票据」，
    // 由用户核对确实是自己的账号，再点右上角「完成」落库。
    // （旧实现一见 uin= / luin= 字样就判定登录，而腾讯页面未登录时也会写 luin=0，
    //   字符串包含判断会让「luin=0」命中「uin=」，于是仅打开首页就被误判成已登录。）
    LaunchedEffect(spec.id) {
        // 二维码卡片模式自己有一套「检到票据就直接保存」的轮询，这里不再重复提示
        if (!nativeAuth || spec.qrOnly) return@LaunchedEffect
        while (true) {
            delay(1200L)
            val current = readCookies(spec) ?: continue
            if (current == baseline) continue
            val signal = detectLoginSignal(current) ?: continue
            val tag = "${signal.key}:${signal.account}"
            if (tag == lastSignal) continue
            lastSignal = tag
            authTip = if (signal.strong) {
                "已检测到登录票据「${signal.key}」，账号 ${signal.account}；核对无误后点右上角「完成」保存"
            } else {
                "站点 Cookie 已变化（新增「${signal.key}」），可能已完成登录；核对后点右上角「完成」保存"
            }
        }
    }

    // ---------------------------------------- 二维码卡片：只把页面里的二维码取出来显示
    // 后台页面（已隐到 1dp）加载微信扫码页后，DOM 里会有 `<img src="/connect/qrcode/xxx">`；
    // 这里轮询读它的 src 拼成绝对地址，交给原生 Image 显示，页面本身一像素都不露。
    LaunchedEffect(spec.id, qrOnly, reloadKey, entryIndex) {
        if (!qrOnly) return@LaunchedEffect
        repeat(90) {
            delay(700L)
            if (loggedIn || qrUrl != null) return@LaunchedEffect
            val view = holder[0] ?: return@repeat
            runCatching {
                view.evaluateJavascript(QR_GRAB_JS) { raw ->
                    val url = jsStringResult(raw)
                    if (url.isNotBlank() && qrUrl == null) qrUrl = url
                }
            }
        }
    }

    // ---------------------------------------------- 扫码确认后：自动落库，不用再点「完成」
    // 微信里确认 → 官方页 302 回 ac.qq.com 并写入 uin / skey 等票据 → 这里检测到强信号就直接保存。
    LaunchedEffect(spec.id, qrOnly) {
        if (!qrOnly) return@LaunchedEffect
        repeat(300) {
            delay(1500L)
            if (loggedIn) return@LaunchedEffect
            val current = readCookies(spec) ?: return@repeat
            if (current == baseline) return@repeat
            val signal = detectLoginSignal(current) ?: return@repeat
            if (!signal.strong) return@repeat
            SourceLogin.save(
                context = context,
                id = spec.id,
                cookie = current,
                account = signal.account.takeIf { it != "未知账号" }.orEmpty(),
                verified = true
            )
            loggedIn = true
            Toast.makeText(
                context,
                "已自动完成${spec.name}登录（账号 ${signal.account}）",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    // 原生账号密码模式：后台网页自己过 gate（选线路 → 弹登录窗）
    // 站点是 SPA，首次打开必须先点「网页版」再选线路，登录弹窗才会出现；onPageFinished 之外
    // 再按节拍补注入几次，线路测速层被关掉或页面重载后还能重试（脚本自带幂等标记）
    LaunchedEffect(spec.id, picNative, reloadKey, entryIndex) {
        if (!picNative) return@LaunchedEffect
        val script = spec.leadScript ?: return@LaunchedEffect
        repeat(45) {
            delay(900L)
            if (loggedIn) return@LaunchedEffect
            val view = holder[0] ?: return@repeat
            runCatching { view.evaluateJavascript(script, null) }
        }
    }

    // 原生表单点「登录」：把账号密码填进后台站点的登录窗并提交，直到站点写下 token 或明确报错。
    // 凭据只在本机 WebView 里交给站点自己的前端，不落盘、不上传、不参与签名计算。
    LaunchedEffect(picaSubmitSeq) {
        if (!picNative || picaSubmitSeq == 0) return@LaunchedEffect
        picaBusy = true
        picaTip = "正在连接${spec.name}登录通道…"
        var submitted = false
        var waited = 0L
        // 20 秒内站点仍没把登录窗开出来就明确报错：哔咔这类站点的网页版线路常测不通，
        // 干等 20 秒只会让人以为「点了登录卡死」
        while (waited < 20_000L) {
            delay(1_000L)
            waited += 1_000L
            val view = holder[0]
            if (view == null) {
                picaTip = "登录通道还没准备好，请稍后再点"
                picaBusy = false
                return@LaunchedEffect
            }
            // evalAwait 自身没有超时，渲染进程卡住时会挂死整条登录流程；这里统一 4 秒上限
            val fill = jsStringResult(
                runCatching {
                    kotlinx.coroutines.withTimeoutOrNull(4_000L) {
                        view.evalAwait(SourceLogin.picaFillSubmitJs(picaAccount, picaPassword))
                    }
                }.getOrNull()
            )
            when (fill) {
                "nouser" -> {
                    picaTip = "没认出站点的登录输入框，可改用下方「网页登录」"
                    picaBusy = false
                    return@LaunchedEffect
                }
                "ok" -> if (!submitted) {
                    submitted = true
                    picaTip = "已提交，正在等站点返回结果…"
                }
                else -> {
                    picaTip = "正在等站点登录窗口就绪…"
                    continue
                }
            }
            delay(1_200L)
            waited += 1_200L
            val rawState = runCatching {
                kotlinx.coroutines.withTimeoutOrNull(4_000L) {
                    view.evalAwait(SourceLogin.picaLoginStateJs())
                }
            }.getOrNull()
            val state = runCatching { JSONObject(jsStringResult(rawState)) }.getOrNull() ?: continue
            val siteErr = state.optString("err")
            if (siteErr.isNotBlank()) {
                picaTip = "登录失败：$siteErr"
                picaBusy = false
                return@LaunchedEffect
            }
            if (state.optBoolean("token")) {
                // 站点自己写下了登录票：走与网页登录完全相同的保存路径，账号标识由图源的探针读出
                val probe = spec.loginProbe
                val account = if (probe != null) {
                    jsStringResult(runCatching { view.evalAwait(probe) }.getOrNull())
                } else {
                    ""
                }
                SourceLogin.save(
                    context = context,
                    id = spec.id,
                    cookie = readCookies(spec).orEmpty(),
                    account = account,
                    verified = true
                )
                loggedIn = true
                picaBusy = false
                picaTip = "登录成功"
                picaPassword = ""
                Toast.makeText(
                    context,
                    if (account.isBlank()) "已登录${spec.name}" else "已登录${spec.name}（账号 $account）",
                    Toast.LENGTH_LONG
                ).show()
                onBack()
                return@LaunchedEffect
            }
            picaTip = "站点还没返回登录结果，继续等待…（${waited / 1000}s）"
        }
        picaBusy = false
        // 超时几乎都不是「网速慢」，而是网页版那条线路没测通、或被站点防护拦在半路，
        // 于是登录窗一直没开出来。提示要讲清下一步能做什么，而不是只说「超时」。
        picaTip = "登录失败：等了 20 秒${spec.name}仍没把登录窗开出来，多半是网页版的线路没测通，或被站点防护拦住。" +
            "该源需网页登录，可以：① 点顶部「换入口」换一条线路后重试；② 点下方「改用网页登录」自己选线路并在网页里登录一次；" +
            "③ 用顶部「导入登录态」粘贴浏览器里已登录的 Cookie。"

    }

    // App 内直连登录：调站点账号接口，成功后票据已落库，直接返回
    LaunchedEffect(natSubmitSeq) {
        android.util.Log.d("GJLogin", "effect natSubmitSeq=$natSubmitSeq provider=${natProvider?.sourceId}")
        if (natProvider == null || natSubmitSeq == 0) return@LaunchedEffect
        natBusy = true
        natTip = "正在向 ${spec.name} 提交登录…"
        // 直连接口一律加总超时：站点被墙 / TLS 握手被重置时，不能让「登录中…」无限转下去
        // （此前 KOMIIC 这类被墙站点一提交就长时间卡在登录中，界面没有任何结论）
        val r = try {
            kotlinx.coroutines.withTimeoutOrNull(25_000L) {
                NativeLogin.login(context, spec.id, picaAccount, picaPassword)
            }
        } catch (e: Throwable) {
            android.util.Log.w("GJLogin", "native-throw ${e.javaClass.simpleName}: ${e.message}")
            null
        }
        // 无论成功失败超时，busy 必须复位，否则按钮永远停在「登录中…」
        natBusy = false
        android.util.Log.d("GJLogin", "native-result ok=${r?.ok} msg=${r?.message}")
        when {
            r == null -> natTip = "登录失败：连接 ${spec.name} 接口超时（25 秒）或请求被中断。" +
                "该源需网页登录：可点下方「改用网页登录」，或用顶部「导入登录态」粘贴浏览器 Cookie。"
            r.ok -> {
                loggedIn = true
                // 手动登录成功，清掉自动重登的失败冷却，让下一次 401 能立刻再试
                SourceReauth.resetCooldown(spec.id)
                // 勾了「记住账号密码」才保存（加密落盘）；取消勾选会清掉之前存下的凭据
                val saved = if (rememberCred) {
                    SourceCredential.save(context, spec.id, picaAccount, picaPassword)
                } else {
                    SourceCredential.clear(context, spec.id)
                    false
                }
                picaPassword = ""
                natTip = if (saved) "登录成功，已记住账号密码（过期自动重登）" else "登录成功"
                Toast.makeText(
                    context,
                    if (r.account.isBlank()) "已登录${spec.name}" else "已登录${spec.name}（${r.account}）",
                    Toast.LENGTH_LONG
                ).show()
                onBack()
            }
            else -> natTip = "登录失败：${r.message}"
        }
    }

    // 加载看门狗：站点 20 秒还没加载完，多半是被网络阻断 / 被站点防护拦住，
    // 或登录入口在首页弹窗里点了没反应。主动给可操作的提示，别让用户对着转圈干等。
    var slowTip by remember(spec.id) { mutableStateOf<String?>(null) }
    LaunchedEffect(loading, diverting, reloadKey) {
        slowTip = null
        if (!loading && !diverting) return@LaunchedEffect
        delay(20_000L)
        if (loading || diverting) {
            slowTip = "已等 20 秒仍未加载完成：${spec.name} 可能被网络阻断，或被站点防护拦在门外。" +
                "可点顶部「换入口」重试，或改用「导入登录态」。"
        }
    }

    fun complete() {
        // 登录态记在站点网页 localStorage 的图源（哔咔网页版把 token 存在 localStorage）：
        // 以网页里真实存在的登录态为准，不看 Cookie 是否变化（这类站点登录后 Cookie 可能完全不变）
        val probe = spec.loginProbe
        if (probe != null) {
            val view = holder[0]
            if (view == null) {
                Toast.makeText(context, "登录页还没准备好，请稍后再点", Toast.LENGTH_SHORT).show()
                return
            }
            authVerifying = true
            view.evaluateJavascript(probe) { raw ->
                authVerifying = false
                val account = jsStringResult(raw)
                if (account.isEmpty()) {
                    Toast.makeText(
                        context,
                        "还没检测到网页版登录态，请先在登录区完成登录",
                        Toast.LENGTH_LONG
                    ).show()
                } else {
                    SourceLogin.save(
                        context = context,
                        id = spec.id,
                        cookie = readCookies(spec).orEmpty(),
                        account = account,
                        verified = true
                    )
                    Toast.makeText(
                        context,
                        "已记录「" + spec.name + "」网页版登录态（" + account + "）",
                        Toast.LENGTH_LONG
                    ).show()
                    onBack()
                }
            }
            return
        }
        val current = readCookies(spec)
        when {
            current.isNullOrBlank() -> Toast.makeText(
                context,
                "还没有拿到站点登录信息，请先在登录区完成登录",
                Toast.LENGTH_LONG
            ).show()

            current == baseline && loggedIn -> onBack()
            current == baseline -> askConfirm = true
            else -> {
                // 账号标识一并落库：图源管理页会显示「登录账号」，方便核对登录是否真的生效
                val signal = detectLoginSignal(current)
                val account = signal?.account?.takeIf { it != "未知账号" }.orEmpty()
                SourceLogin.save(context, spec.id, current, account)
                // 保存时把核验结果一并告知：拿到真实票据的说明到账账号，没拿到的明确提示可能未生效
                val baseTip = when {
                    signal == null || !signal.strong ->
                        "已保存「${spec.name}」登录信息，但未检测到明确登录票据，若站点内仍提示未登录请重新登录"
                    signal.account == "未知账号" -> "已保存「${spec.name}」登录票据（${signal.key}）"
                    else -> "已保存「${spec.name}」登录信息（账号 ${signal.account}）"
                }
                // 站点自检：用刚保存的 Cookie 打站点自己的用户信息接口，由站点回答「到底登录没登录」，
                // 避免「本地看到 uin 就当已登录」这种自说自话（腾讯未登录页面也会下发 luin=0）。
                val source = SourceStore.visible(context).firstOrNull { it.id == spec.id }
                    ?: SourceStore.enabled(context).firstOrNull { it.id == spec.id }
                if (source == null) {
                    Toast.makeText(context, baseTip, Toast.LENGTH_LONG).show()
                    onBack()
                    return
                }
                authVerifying = true
                scope.launch {
                    val verdict = runCatching { source.verifyLogin() }
                    authVerifying = false
                    verdict.fold(
                        onSuccess = { name ->
                            val tip = if (name.isNullOrBlank()) baseTip
                            else "已登录，并通过站点校验（$name）"
                            Toast.makeText(context, tip, Toast.LENGTH_LONG).show()
                            onBack()
                        },
                        onFailure = { e ->
                            // 站点否认这次登录：把刚存的票据撤掉，页面不退出，让用户重新登录
                            SourceLogin.logoutAndClearSite(context, spec.id)
                            loggedIn = false
                            lastSignal = null
                            val msg = e.message?.trim().orEmpty().ifEmpty { "站点未返回可识别的登录态" }
                            authTip = "站点不认可这次登录：$msg（请重新登录，或改用另一种登录方式）"
                            Toast.makeText(context, "站点不认可这次登录：$msg", Toast.LENGTH_LONG).show()
                        }
                    )
                }
            }
        }
    }

    BackHandler {
        val view = holder[0]
        if (view != null && view.canGoBack()) view.goBack() else onBack()
    }

    DisposableEffect(spec.id) {
        onDispose { holder[0]?.destroy() }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 16.dp)
    ) {
        // ----------------------------------------------------------- 顶部栏
        Row(verticalAlignment = Alignment.CenterVertically) {
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceVariant) {
                IconButton(onClick = onBack, modifier = Modifier.size(32.dp)) {
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = "关闭",
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Text(
                text = "登录${spec.name}",
                modifier = Modifier.weight(1f),
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (authVerifying) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(6.dp))
                    Text("校验中", fontSize = 13.sp)
                }
            } else {
                TextButton(onClick = { complete() }) { Text("完成") }
            }
        }

        // ------------------------------------------------- 导入登录态（原生对话框，不用任何网页）
        if (showImport) {
            AlertDialog(
                onDismissRequest = { showImport = false },
                shape = RoundedCornerShape(18.dp),
                containerColor = MaterialTheme.colorScheme.surface,
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("导入登录态", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.width(6.dp))
                        InfoDot(
                            "在电脑浏览器里登录${spec.name}网页版，按 F12 → Network，随便点一个已登录的请求，" +
                                "把请求头里 Cookie 后面那一整串复制过来粘贴。本机只存这串票据，不存账号密码。"
                        )
                    }
                },
                text = {
                    Column {
                        OutlinedTextField(
                            value = importText,
                            onValueChange = { importText = it },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 110.dp, max = 220.dp),
                            placeholder = {
                                Text("ptui_loginuin=123456; pac_uid=...; skey=...", fontSize = 11.sp)
                            },
                            textStyle = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp)
                        )
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            val raw = importText.trim()
                            if (raw.length < 8 || !raw.contains('=')) {
                                Toast.makeText(context, "看着不像 Cookie，检查一下再粘", Toast.LENGTH_SHORT).show()
                            } else {
                                SourceLogin.save(context, spec.id, raw, verified = true)
                                loggedIn = true
                                showImport = false
                                importText = ""
                                Toast.makeText(context, "登录态已导入", Toast.LENGTH_SHORT).show()
                            }
                        }
                    ) {
                        Text("导入")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showImport = false }) { Text("取消") }
                }
            )
        }

        Spacer(Modifier.height(12.dp))

        // ----------------------------------------------------------- 登录卡片
        Surface(
            modifier = Modifier.fillMaxSize(),
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
            border = BorderStroke(
                1.dp,
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
            )
        ) {
            Column(modifier = Modifier.fillMaxSize().padding(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // 登录方式标签：随图源变化（账号密码 / 手机验证码 / 扫码 / 授权登录）
                    Spacer(Modifier.weight(1f))
                    // 导入登录态：不打开任何站点网页、不出二维码的原生登录通道
                    // 落库后由 SourceCookieJar 自动把 Cookie 附加到该图源的所有网络请求
                    TextButton(
                        onClick = {
                            importText = ""
                            showImport = true
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        modifier = Modifier.height(28.dp)
                    ) {
                        Text("导入登录态", fontSize = 12.sp)
                    }
                    // 站外授权登录已改为下方的原生按钮区（微信 / QQ / 手机号）
                    // 二维码卡片模式（腾讯动漫）：只留「刷新二维码」，点开登录 / 换入口都走网页，一律不给
                    if (spec.qrOnly) {
                        TextButton(
                            onClick = {
                                qrUrl = null
                                qrSaved = false
                                reloadKey++
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            modifier = Modifier.height(28.dp)
                        ) {
                            Text("刷新二维码", fontSize = 12.sp)
                        }
                    }
                    // 点开登录：站内登录入口藏在首页里时，重新跑一次站内引导脚本 / 找「登录」按钮点开
                    if (!spec.qrOnly && (spec.autoOpenLogin || spec.leadScript != null)) {
                        TextButton(
                            onClick = {
                                val view = holder[0]
                                if (view == null) {
                                    Toast.makeText(context, "登录页还没准备好，请稍等", Toast.LENGTH_SHORT).show()
                                } else {
                                    val script = spec.leadScript
                                    if (script != null) {
                                        // 站内引导脚本自带幂等标记，重试前先清掉，脚本才会重新打开登录弹窗
                                        runCatching {
                                            view.evaluateJavascript(RESET_LEAD_SCRIPT) { _ ->
                                                runCatching { view.evaluateJavascript(script, null) }
                                                Toast.makeText(context, "已重新打开登录入口", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    } else {
                                        runCatching {
                                            view.evaluateJavascript(LoginTapScript.JS) { result ->
                                                if ("true" in result.orEmpty()) {
                                                    Toast.makeText(context, "已点开登录入口", Toast.LENGTH_SHORT).show()
                                                } else {
                                                    Toast.makeText(
                                                        context,
                                                        "没找到登录按钮，可点「换入口」换线路",
                                                        Toast.LENGTH_LONG
                                                    ).show()
                                                }
                                            }
                                        }
                                    }
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            modifier = Modifier.height(28.dp)
                        ) {
                            Text("点开登录", fontSize = 12.sp)
                        }
                    }
                    // 换入口：主入口打不开 / 页面里没有登录按钮时切换备用入口
                    // 二维码卡片模式不给换入口：备用入口（ac.qq.com 首页 / QQ 互联）只能靠网页操作
                    if (!spec.qrOnly && entries.size > 1) {
                        TextButton(
                            onClick = {
                                entryIndex = (entryIndex + 1) % entries.size
                                loading = true
                                loadError = null
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            modifier = Modifier.height(28.dp)
                        ) {
                            Text("换入口 ${entryIndex + 1}/${entries.size}", fontSize = 12.sp)
                        }
                    }
                    if (loggedIn) {
                        Text(
                            text = "已登录",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                Spacer(Modifier.height(8.dp))

                // ------------------------------------------- 通用原生卡片（无站内引导脚本的图源）
                // 界面规范：默认不把站点网页摆给用户。只给一张 GJ comic 风格的卡片，
                // 站点登录页必须由用户主动点开，点开后带软件自己的外壳（见下方「站点登录页」标题行）。
                // 互斥显示：下方每个图源各有自己的专属卡片（原生表单 / 扫码 / 授权 / MYCOMIC 说明），
                // 通用引导卡只在「确实没有其它卡片」时出现，同一屏永远只渲染一块登录卡
                if (!nativeAuth && !qrOnly && !picNative && natProvider == null &&
                    spec.id != "venera_mycomic" && !showWeb
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.surface)
                            .padding(horizontal = 18.dp, vertical = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        if (loggedIn) {
                            Icon(
                                Icons.Filled.Check,
                                contentDescription = "已登录",
                                modifier = Modifier.size(56.dp),
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.height(14.dp))
                            Text("已登录，可以直接返回", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        } else {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "用 ${spec.name} 账号登录",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Spacer(Modifier.width(6.dp))
                                InfoDot(
                                    "登录在站点页内由你自己完成，本软件不代填账号密码、不绕过验证码；" +
                                        "登录后检索、详情、评论与阅读才能取到数据。"
                                )
                            }
                            Spacer(Modifier.height(12.dp))
                            // 明确告知登录方式：该源没有 App 内可直连的账号接口，只能在网页里登录，
                            // 避免用户以为是软件故障（过去的表现是点了登录弹出空白网页，找不到登录框）
                            Text(
                                text = "该源需网页登录：站点只提供网页内的登录入口，App 内没有可直接调用的账号接口。",
                                fontSize = 12.sp,
                                lineHeight = 18.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                            )
                            Spacer(Modifier.height(16.dp))
                            Button(
                                onClick = { showWeb = true },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("打开站点登录页") }
                            Spacer(Modifier.height(6.dp))
                            TextButton(onClick = { showImport = true }) {
                                Text("导入登录态", fontSize = 12.sp)
                            }
                        }
                    }
                }

                // --------------------------------------------- 原生授权选择区
                // 只给按钮，不给网页：点了之后由隐藏的官方页面去跑授权流程。
                if (nativeAuth && !showWeb) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surface)
                            .padding(14.dp)
                    ) {
                        Text("选择登录方式", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        Spacer(Modifier.height(10.dp))
                        val choose: (String, String) -> Unit = { keyword, label ->
                            val wv = holder[0]
                            if (wv == null) {
                                authTip = "登录页还在准备，稍等一下再点"
                            } else {
                                fun tapJs(kw: String, onResult: (Boolean) -> Unit) {
                                    runCatching {
                                        wv.evaluateJavascript(tapByKeywordJs(kw)) { r ->
                                            onResult("true" in r.orEmpty())
                                        }
                                    }.onFailure { onResult(false) }
                                }
                                fun attempt(round: Int) {
                                    tapJs(keyword) { ok ->
                                        if (ok) {
                                            authTip = "已发起${label}登录，请回到本页等待自动完成"
                                        } else if (round > 0) {
                                            // 首页可能没有渠道按钮：先点开登录弹窗，再点渠道
                                            tapJs("登录") { opened ->
                                                if (opened) {
                                                    wv.postDelayed({ attempt(round - 1) }, 1000L)
                                                } else {
                                                    authTip = null
                                                    showWeb = true
                                                    Toast.makeText(
                                                        context,
                                                        "页面里没找到登录入口，已打开网页登录",
                                                        Toast.LENGTH_LONG
                                                    ).show()
                                                }
                                            }
                                        } else {
                                            authTip = null
                                            showWeb = true
                                            Toast.makeText(
                                                context,
                                                "页面里没找到${label}入口，已打开网页登录",
                                                Toast.LENGTH_LONG
                                            ).show()
                                        }
                                    }
                                }
                                attempt(1)
                            }
                        }
                        Button(
                            onClick = { choose("微信", "微信") },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("微信登录") }
                        Spacer(Modifier.height(8.dp))
                        Button(
                            onClick = { choose("QQ", "QQ") },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("QQ 登录") }
                        Spacer(Modifier.height(8.dp))
                        Button(
                            onClick = { choose("手机", "手机号") },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("手机号登录") }
                        authTip?.let {
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = it,
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        TextButton(
                            onClick = { showWeb = true },
                            modifier = Modifier.align(Alignment.End)
                        ) { Text("改用网页登录", fontSize = 12.sp) }
                    }
                }

                // ------------------------------- 微信确认卡片（既不给网页画面，也不给二维码图片）
                // 后台页面只用来取「二维码地址」，取到后直接在图库里存一张，再把微信扫一扫拉起来：
                // 用户在微信「相册」里选最近一张即可识别并点「确认登录」，软件界面全程不出现二维码。
                if (qrOnly) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.surface)
                            .padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        if (loggedIn) {
                            Icon(
                                Icons.Filled.Check,
                                contentDescription = "已登录",
                                modifier = Modifier.size(56.dp),
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.height(14.dp))
                            Text("已登录，可以直接返回", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        } else if (qrFallback) {
                            // 兜底：微信没装上 / 存相册失败时，才退回显示这张二维码图
                            Box(
                                modifier = Modifier
                                    .size(232.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color.White),
                                contentAlignment = Alignment.Center
                            ) {
                                val url = qrUrl
                                if (url == null) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(22.dp),
                                        strokeWidth = 2.dp
                                    )
                                } else {
                                    QrImage(url = url, modifier = Modifier.fillMaxSize())
                                }
                            }
                            Spacer(Modifier.height(14.dp))
                            Text(
                                text = if (qrUrl == null) "正在后台连接腾讯，稍等几秒"
                                else "微信扫一扫上面的二维码，手机上点确认即可自动登录",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium
                            )
                        } else {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = if (qrUrl == null) "正在后台准备登录…" else "已就绪",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium
                                )
                                Spacer(Modifier.width(6.dp))
                                InfoDot(
                                    "本页不显示腾讯网页，也不显示二维码图片；点下面的按钮，直接在微信里点一下" +
                                        "「确认登录」即可。\n\n1. 微信右上角「+」→ 扫一扫\n2. 右下角「相册」→ " +
                                        "选刚存的那张（相册里最新一张）\n3. 点「确认登录」，回到本页会自动完成登录\n\n" +
                                        "二维码约 5 分钟失效，过期点顶部「刷新二维码」重新准备。",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(Modifier.height(18.dp))
                            Button(
                                onClick = {
                                    val url = qrUrl
                                    if (url == null) {
                                        Toast.makeText(
                                            context,
                                            "还在等腾讯返回登录票据，稍等几秒再点",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                        return@Button
                                    }
                                    qrBusy = true
                                    scope.launch {
                                        // 二维码只往系统相册里放，界面不渲染它：
                                        // 微信「扫一扫 → 相册」能直接识别相册里最新的这张图
                                        val saved = withContext(Dispatchers.IO) {
                                            saveQrToGallery(context, url)
                                        }
                                        qrBusy = false
                                        if (saved) {
                                            qrSaved = true
                                            bringWeixinToFront(context)
                                            Toast.makeText(
                                                context,
                                                "登录码已存进相册，去微信扫一扫的相册里选它确认即可",
                                                Toast.LENGTH_LONG
                                            ).show()
                                        } else {
                                            qrFallback = true
                                            Toast.makeText(
                                                context,
                                                "存相册失败，已改为直接显示二维码",
                                                Toast.LENGTH_LONG
                                            ).show()
                                        }
                                    }
                                },
                                enabled = !qrBusy && !loggedIn
                            ) {
                                Text(
                                    if (qrBusy) "正在准备…" else if (qrSaved) "再存一次并打开微信" else "一键去微信确认登录",
                                    fontSize = 14.sp
                                )
                            }
                            if (qrSaved) {
                                Spacer(Modifier.height(14.dp))
                            }
                            Spacer(Modifier.height(10.dp))
                            TextButton(onClick = { qrFallback = true }) {
                                Text("改为直接显示二维码", fontSize = 12.sp)
                            }
                        }
                        if (!loggedIn) {
                            Spacer(Modifier.height(10.dp))
                            TextButton(onClick = { showImport = true }) {
                                Text("改用导入登录态（不出二维码）", fontSize = 12.sp)
                            }
                        }
                    }
                }

                // ------------------------- 原生账号密码卡片（哔咔网页版这类登录藏在弹窗里的站点）
                // 站点页面是「选择访问方式 → 线路测速 → 首页弹窗登录」，直接把网页摆给用户等于让人在
                // 一堆弹窗里找输入框。这里只给 GJ comic 风格的表单：账号密码在本机提交，页面留在后台。
                // --------------------------- MYCOMIC 专属说明卡（站点根本没有账号登录框）
                // 用户反馈「点登录弹出的官方网页里没有登录入口」：不是页面没加载出来，
                // 而是 MYCOMIC 没有账号体系，它的「登录」本质是过 Cloudflare 人机验证拿 cf_clearance。
                // 与其把网页丢给用户自己找入口，不如在这里讲清楚，并直接给两条可走的路。
                if (spec.id == "venera_mycomic" && !showWeb) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.surface)
                            .padding(horizontal = 18.dp, vertical = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        if (loggedIn) {
                            Icon(
                                Icons.Filled.Check,
                                contentDescription = "已登录",
                                modifier = Modifier.size(56.dp),
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.height(14.dp))
                            Text("登录态已就绪，可以直接返回", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        } else {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "MYCOMIC 没有账号登录框",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Spacer(Modifier.width(6.dp))
                                InfoDot(
                                    "该站点不提供注册 / 登录入口，能否访问取决于 Cloudflare 验证是否通过。" +
                                        "所以过去的「登录页」里找不到任何登录按钮，这是站点本身如此，不是软件故障。"
                                )
                            }
                            Spacer(Modifier.height(12.dp))
                            Text(
                                text = "两条路任选其一：\n" +
                                    "① 有电脑：在电脑浏览器打开 mycomic.com，通过验证后按 F12 → Network，" +
                                    "复制任意请求头里 Cookie 那一整串，粘到下面对话框（最快、最稳）\n" +
                                    "② 只有手机：打开网页，在页面里勾选「Verify you are human / 验证您是人类」，" +
                                    "验证通过后回本页点「完成登录」",
                                fontSize = 12.sp,
                                lineHeight = 19.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(16.dp))
                            Button(
                                onClick = { showImport = true },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("粘贴浏览器 Cookie（推荐）", fontSize = 14.sp) }
                            Spacer(Modifier.height(8.dp))
                            TextButton(onClick = { showWeb = true }) {
                                Text("打开网页做 Cloudflare 验证", fontSize = 12.sp)
                            }
                        }
                    }
                }

                if ((picNative || natProvider != null) && !showWeb) {
                    val formBusy = picaBusy || natBusy
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.surface)
                            // 表单 + 状态提示一起滚动：失败原因文字较长时不会被居中裁掉
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 18.dp, vertical = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Top
                    ) {
                        if (loggedIn) {
                            Icon(
                                Icons.Filled.Check,
                                contentDescription = "已登录",
                                modifier = Modifier.size(56.dp),
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.height(14.dp))
                            Text("已登录，可以直接返回", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        } else {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "用 ${spec.name} 账号登录",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Spacer(Modifier.width(6.dp))
                                InfoDot(
                                    natProvider?.notice
                                        ?: ("登录后检索、详情、评论与阅读才能取到数据。\n" +
                                            "账号密码只在本机提交给 ${spec.name}，不上传到任何第三方；勾选「记住账号密码」才会加密保存在本机。")
                                )
                            }
                            // 状态提示放在标题下方（滚动区内最显眼的位置）：登录失败时页面必须能直接
                            // 读到失败原因，不能只弹一个会消失的 Toast
                            val formTip = if (natProvider != null) natTip else picaTip
                            if (formTip != null) {
                                val failed = formTip.startsWith("登录失败") || formTip.contains("超时") ||
                                    formTip.contains("连不上") || formTip.contains("没认出")
                                Spacer(Modifier.height(12.dp))
                                Text(
                                    text = formTip,
                                    fontSize = 12.sp,
                                    lineHeight = 18.sp,
                                    color = if (failed) MaterialTheme.colorScheme.error
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(
                                            if (failed) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f)
                                            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                                        )
                                        .padding(horizontal = 10.dp, vertical = 8.dp)
                                )
                            }
                            Spacer(Modifier.height(16.dp))
                            OutlinedTextField(
                                value = picaAccount,
                                onValueChange = { picaAccount = it },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                enabled = !formBusy,
                                shape = RoundedCornerShape(12.dp),
                                label = { Text(natProvider?.accountLabel ?: "用户名 / 邮箱", fontSize = 12.sp) }
                            )
                            Spacer(Modifier.height(10.dp))
                            OutlinedTextField(
                                value = picaPassword,
                                onValueChange = { picaPassword = it },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                enabled = !formBusy,
                                shape = RoundedCornerShape(12.dp),
                                label = { Text(natProvider?.passwordLabel ?: "密码", fontSize = 12.sp) },
                                visualTransformation = if (picaPwdVisible) {
                                    VisualTransformation.None
                                } else {
                                    PasswordVisualTransformation()
                                },
                                trailingIcon = {
                                    TextButton(onClick = { picaPwdVisible = !picaPwdVisible }) {
                                        Text(if (picaPwdVisible) "隐藏" else "显示", fontSize = 11.sp)
                                    }
                                }
                            )
                            if (natProvider != null) {
                                // 自动重登的前提是本地能拿到账号密码：只对有直连接口的图源显示这一项
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Checkbox(
                                        checked = rememberCred,
                                        onCheckedChange = { rememberCred = it },
                                        enabled = !formBusy
                                    )
                                    Text(
                                        "记住账号密码（过期自动重登）",
                                        fontSize = 12.sp,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                Text(
                                    "密码加密保存在本机，只在登录态过期时用于重登；不勾选则过期后需手动登录",
                                    fontSize = 10.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(Modifier.height(16.dp))
                            Button(
                                onClick = {
                                    android.util.Log.d("GJLogin", "tap-submit nat=${natProvider != null} spec=${spec.id} picNative=$picNative acct=${picaAccount.length} pwd=${picaPassword.length}")
                                    if (natProvider != null) natSubmitSeq++ else picaSubmitSeq++
                                },
                                modifier = Modifier.fillMaxWidth(),
                                enabled = !formBusy && picaAccount.isNotBlank() && picaPassword.isNotBlank()
                            ) {
                                if (formBusy) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(15.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onPrimary
                                    )
                                    Spacer(Modifier.width(8.dp))
                                }
                                Text(if (formBusy) "登录中…" else "登录", fontSize = 14.sp)
                            }
                            Spacer(Modifier.height(8.dp))
                            TextButton(onClick = { showWeb = true }) {
                                Text("改用网页登录", fontSize = 12.sp)
                            }
                        }
                    }
                }

                // ------------------------------------------- 网页区标题行（软件外壳）
                // 网页撑开时必须带这层外壳：告诉用户这是站点页，并给一个收起入口回原生卡片
                if (showWeb) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "站点登录页",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.width(6.dp))
                        InfoDot("以下区域是 ${spec.name} 自己的登录页，登录在页内完成。收起后回到本软件的卡片。")
                        Spacer(Modifier.weight(1f))
                        TextButton(
                            onClick = { showWeb = false },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            modifier = Modifier.height(26.dp)
                        ) { Text("收起", fontSize = 12.sp) }
                    }
                }

                // ------------------------------------------------- 站内登录区
                Box(
                    modifier = (
                        if (showWeb) Modifier.fillMaxWidth().weight(1f)
                        else Modifier.fillMaxWidth().height(1.dp)
                        )
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surface)
                ) {
                    // 站内引导脚本：除 onPageFinished 注入外，这里再按节拍补注入几次。
                    // WebView 有时在 about:blank 阶段就回调 onPageFinished，等真正的站点页面加载完就没机会再注入；
                    // 脚本本身可重入（重复注入只保留最后一个轮询），补注入无副作用。
                    if (showWeb && spec.leadScript != null) {
                        LaunchedEffect(reloadKey, entryIndex, showWeb, spec.id) {
                            repeat(40) {
                                delay(900)
                                val v = holder[0] ?: return@repeat
                                runCatching { v.evaluateJavascript(spec.leadScript, null) }
                            }
                        }
                    }

                    key(reloadKey, entryIndex) {
                        AndroidView(
                            // 二维码卡片模式 / 原生账号密码模式：WebView 仍按正常视口加载（太小会被站点当成异常视口），
                            // 但整块 alpha=0 且父容器裁剪 —— 网页元素一个像素都露不出来
                            // 关键：把这块不可见的 WebView 挪到屏幕外。
                            // alpha(0f) 只是不画，AndroidView 仍然占着 360x640dp 的触摸区，
                            // 会把它下方「账号 / 密码 / 登录」全部吞掉——用户点登录纹丝不动，
                            // 表现就像「点了没反应 / 登录超时」。offset 移出屏外后触摸区一并移走。
                            modifier = if (spec.qrOnly || spec.nativePassword || natProvider != null) {
                                Modifier
                                    .requiredSize(360.dp, 640.dp)
                                    .offset(x = (-2000).dp, y = 0.dp)
                                    .alpha(0f)
                            } else {
                                Modifier.fillMaxSize()
                            },
                            factory = { ctx ->
                                WebView(ctx).apply {
                                    // 不可见时不允许抢焦点 / 抢点击，避免把下方原生表单的触摸吃掉
                                    if (spec.qrOnly || spec.nativePassword || natProvider != null) {
                                        isClickable = false
                                        isFocusable = false
                                        isFocusableInTouchMode = false
                                    }
                                    // 允许通过 chrome://inspect 调试登录页（仅用于排查站点脚本行为，不收集账号信息）
                                    // 调试包才开远程调试（正式包开着等于把网页上下文暴露给 adb）
                                    val debuggable = (ctx.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
                                    if (debuggable) WebView.setWebContentsDebuggingEnabled(true)
                                    settings.javaScriptEnabled = true
                                    settings.domStorageEnabled = true
                                    settings.useWideViewPort = true
                                    settings.loadWithOverviewMode = true
                                    settings.setSupportZoom(true)
                                    settings.builtInZoomControls = true
                                    settings.displayZoomControls = false
                                    // 站点常按 User-Agent 决定给移动页还是桌面页：
                                    // WebView 默认 UA 带 "; wv" 标记会被部分站点判定为不支持的浏览器（返回 404 页），
                                    // 因此统一改成标准 Chrome UA；桌面站才提供登录按钮的图源用桌面 UA。
                                    settings.userAgentString = if (spec.desktopUa) DESKTOP_UA else MOBILE_UA
                                    // 微信 / QQ 授权页常用 window.open 弹出新窗口，WebView 默认直接丢弃该请求
                                    // （表现为「点了登录没反应」），这里开启多窗口支持并复用本 WebView 打开，
                                    // 保证登录流程与 Cookie 留在同一个会话里。
                                    settings.setSupportMultipleWindows(true)
                                    settings.javaScriptCanOpenWindowsAutomatically = true
                                    webChromeClient = object : WebChromeClient() {
                                        /** 把网页里的 console 输出转到 logcat（tag=GJLogin），便于排查站点脚本行为 */
                                        override fun onConsoleMessage(msg: android.webkit.ConsoleMessage?): Boolean {
                                            msg?.let {
                                                android.util.Log.d("GJLogin", it.message() + " @" + it.lineNumber())
                                            }
                                            return true
                                        }

                                        /**
                                         * 页面主体渲染到 70% / 90% 时各补注入一次引导脚本。
                                         * WebView 的 onPageFinished 有时早于站点脚本就绪（尤其桌面版首页资源很重），
                                         * 只靠 onPageFinished + 定时补注入仍可能踩空，进度回调是最贴近“DOM 可用”的时机。
                                         */
                                        override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                            super.onProgressChanged(view, newProgress)
                                            // 二维码卡片模式不跑站内引导脚本：目标是纯扫码页，脚本只会点开腾讯登录弹窗
                                            val script = spec.leadScript?.takeIf { !spec.qrOnly } ?: return
                                            val v = view ?: return
                                            if (newProgress == 70 || newProgress == 90) {
                                                runCatching { v.evaluateJavascript(script, null) }
                                            }
                                        }

                                        override fun onCreateWindow(
                                            view: WebView,
                                            isDialog: Boolean,
                                            isUserGesture: Boolean,
                                            resultMsg: Message
                                        ): Boolean {
                                            // 能拿到目标地址（用户点击的链接）时直接在本窗口加载
                                            val target = view.hitTestResult?.extra
                                            if (!target.isNullOrBlank()) {
                                                if (handOffToSystem(context, target)) return true
                                                view.loadUrl(target)
                                                return true
                                            }
                                            // 拿不到地址（脚本先开空窗口再写入）时不接管，避免白屏窗口
                                            return false
                                        }
                                    }
                                    webViewClient = object : WebViewClient() {
                                        override fun onPageStarted(
                                            view: WebView?,
                                            url: String?,
                                            favicon: android.graphics.Bitmap?
                                        ) {
                                            android.util.Log.d("GJLogin", "page-start " + url)
                                            super.onPageStarted(view, url, favicon)
                                        }

                                        override fun onPageFinished(view: WebView?, url: String?) {
                                            android.util.Log.d("GJLogin", "page-finish " + url)
                                            loading = false
                                            // 站点把真实登录入口藏在引导页 / 弹窗后面时（哔咔网页版：
                                            // 「选择访问方式」引导页 → 线路测速弹窗 → 登录卡片），
                                            // 页面加载完成后自动按文案点开，只点击、不填写不提交
                                            spec.leadScript?.takeIf { !spec.qrOnly }?.let { script ->
                                                view?.let { v ->
                                                    // 站点首页脚本加载有先后（腾讯首页 600ms 时 jQuery 常没就绪），
                                                    // 注入两次；脚本自身带幂等标记，重复执行无副作用
                                                    listOf(600L, 2500L).forEach { delay ->
                                                        v.postDelayed({
                                                            runCatching { v.evaluateJavascript(script, null) }
                                                        }, delay)
                                                    }
                                                }
                                            }
                                            // 登录入口藏在首页里的站点（包子 / 再漫画 / 知音漫客）：自动点开一次登录框。
                                            // 已有站内引导脚本的图源（腾讯 / 哔咔）由脚本自己打开入口，不再走通用文字匹配
                                            if (spec.autoOpenLogin && spec.leadScript == null) {
                                                view?.let { v ->
                                                    v.postDelayed({
                                                        runCatching {
                                                            v.evaluateJavascript(LoginTapScript.JS) { result ->
                                                                if ("true" !in result.orEmpty()) {
                                                                    Toast.makeText(
                                                                        context,
                                                                        "没找到登录入口，可点顶部「点开登录」重试",
                                                                        Toast.LENGTH_SHORT
                                                                    ).show()
                                                                }
                                                            }
                                                        }
                                                    }, 1200L)
                                                }
                                            }
                                        }

                                        override fun onReceivedError(
                                            view: WebView?,
                                            request: android.webkit.WebResourceRequest?,
                                            error: android.webkit.WebResourceError?
                                        ) {
                                            // 只提示主文档加载失败，子资源失败不打断登录
                                            if (request?.isForMainFrame != true) return
                                            android.util.Log.d(
                                                "GJLogin",
                                                "main-frame-error " + request.url + " : " + error?.description
                                            )
                                            loading = false
                                            loadError = "登录页加载失败，请检查网络后重试"
                                        }

                                        /**
                                         * 站内登录按钮常通过自定义协议唤起本机客户端
                                         * （微信 `weixin://`、QQ `mqqapi://` / `wtloginmqq://`、安卓 `intent://`）。
                                         * WebView 默认不处理这些协议，这里接管并交给系统打开，
                                         * 这样 QQ 互联 / 微信授权页里的「QQ登录」「微信登录」才真正可用。
                                         */
                                        override fun shouldOverrideUrlLoading(
                                            view: WebView?,
                                            request: android.webkit.WebResourceRequest?
                                        ): Boolean {
                                            val url = request?.url?.toString() ?: return false
                                            return handOffToSystem(context, url)
                                        }

                                        @Deprecated("兼容旧 WebView")
                                        override fun shouldOverrideUrlLoading(
                                            view: WebView?,
                                            url: String?
                                        ): Boolean {
                                            val target = url ?: return false
                                            return handOffToSystem(context, target)
                                        }

                                        /**
                                         * 渲染进程崩溃兜底（切换图源即闪退的根因）。
                                         *
                                         * 站点页面（尤其腾讯 / 哔咔这类重资源登录页）的渲染进程被系统回收时，
                                         * 如果**没有任何** WebViewClient 接管 onRenderProcessGone，Chromium 会判定
                                         * 无人处理并直接杀掉宿主进程，logcat 表现为：
                                         *   "Render process kill wasn't handed by all associated webviews, killing application"
                                         * 用户看到的就是「点一下图源登录就退出」。
                                         *
                                         * 这里返回 true 接管掉：销毁这个已经失效的 WebView、复位状态并给出可读提示，
                                         * 让用户点重试即可重开登录页，而不是整个应用被带走。
                                         * VeneraEngine / PicaWeb / WebPageScreen 三处 WebView 已同样接管。
                                         */
                                        override fun onRenderProcessGone(
                                            view: WebView?,
                                            detail: android.webkit.RenderProcessGoneDetail?
                                        ): Boolean {
                                            android.util.Log.w(
                                                "GJLogin",
                                                "renderer gone (didCrash=" + (detail?.didCrash() ?: false) +
                                                    ") -> 销毁登录页 WebView 并保活应用"
                                            )
                                            loading = false
                                            diverting = false
                                            runCatching { view?.destroy() }
                                            if (holder[0] === view) holder[0] = null
                                            webCrashes += 1
                                            if (webCrashes <= 2) {
                                                // key(reloadKey) 变化会重建一个全新 WebView（factory 内自动重新 loadUrl），
                                                // 崩溃后登录页可以自愈，用户无需手动重试
                                                loadError = null
                                                loading = true
                                                reloadKey++
                                                Toast.makeText(
                                                    context,
                                                    "登录页渲染进程被系统回收，已自动重新加载",
                                                    Toast.LENGTH_SHORT
                                                ).show()
                                            } else {
                                                loadError = "登录页反复被系统回收（多为内存不足），请清理后台后重试"
                                            }
                                            // true = 已接管，别让 Chromium 顺手杀掉整个应用
                                            return true
                                        }
                                    }
                                    runCatching {
                                        val manager = CookieManager.getInstance()
                                        manager.setAcceptCookie(true)
                                        manager.setAcceptThirdPartyCookies(this, true)
                                    }
                                    android.util.Log.d("GJLogin", "load " + currentEntry)
                                    loadUrl(currentEntry)
                                    holder[0] = this
                                }
                            }
                        )
                    }

                    if ((loading || diverting) && loadError == null) {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                                if (diverting) {
                                    Spacer(Modifier.height(10.dp))
                                    Text(
                                        text = "正在解析可用线路…",
                                        fontSize = 12.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                slowTip?.let { tip ->
                                    Spacer(Modifier.height(14.dp))
                                    Text(
                                        text = tip,
                                        fontSize = 12.sp,
                                        lineHeight = 18.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 24.dp),
                                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                                    )
                                    Spacer(Modifier.height(10.dp))
                                    TextButton(onClick = {
                                        slowTip = null
                                        loading = true
                                        reloadKey++
                                    }) { Text("重试", fontSize = 12.sp) }
                                }
                            }
                        }
                    }

                    loadError?.let { message ->
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(MaterialTheme.colorScheme.surface)
                                .padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Text(
                                text = message,
                                fontSize = 13.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(12.dp))
                            Button(onClick = {
                                loadError = null
                                loading = true
                                reloadKey++
                            }) { Text("重试") }
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))

                // ------------------------------------------------- 底部操作
                Button(
                    onClick = { complete() },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("完成登录")
                }
            }
        }
    }

    if (askConfirm) {
        AlertDialog(
            onDismissRequest = { askConfirm = false },
            title = { Text("未检测到新的登录信息") },
            text = {
                Text(
                    "当前站点 Cookie 与打开本窗口时一致，可能还没有完成登录。\n\n" +
                        "仍要把当前 Cookie 记为「已登录」吗？",
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    askConfirm = false
                    SourceLogin.save(context, spec.id, readCookies(spec).orEmpty())
                    Toast.makeText(context, "已保存「${spec.name}」登录信息", Toast.LENGTH_SHORT).show()
                    onBack()
                }) { Text("仍标记为已登录") }
            },
            dismissButton = {
                TextButton(onClick = { askConfirm = false }) { Text("返回继续登录") }
            }
        )
    }
}

/**
 * 在 WebView 里执行一段 JS 并等它返回（协程版 [android.webkit.WebView.evaluateJavascript]）。
 * 必须在主线程调用；脚本抛错时返回空串，由调用方按「没有结果」处理。
 */
@SuppressLint("SetJavaScriptEnabled")
private suspend fun WebView.evalAwait(js: String): String = suspendCancellableCoroutine { cont ->
    try {
        evaluateJavascript(js) { raw -> if (cont.isActive) cont.resume(raw ?: "") }
    } catch (e: Throwable) {
        if (cont.isActive) cont.resume("")
    }
}

/**
 * 解析 [android.webkit.WebView.evaluateJavascript] 的返回值：脚本 return 的字符串会被包成
 * JSON 字面量（带引号、换行被转义），null / 空串统一按「没有结果」处理。
 */
private fun jsStringResult(raw: String?): String {
    val text = (raw ?: "").trim()
    if (text.isEmpty() || text == "null") return ""
    val unquoted = if (text.length >= 2 && text.startsWith("\"") && text.endsWith("\"")) {
        text.substring(1, text.length - 1)
    } else {
        text
    }
    return unquoted.replace("\\\"", "\"").trim()
}

/** 标准移动版 Chrome UA（去掉 WebView 自带的 "; wv" 标记，避免站点把它当成不支持的浏览器） */
internal const val MOBILE_UA =
    "Mozilla/5.0 (Linux; Android 13; Pixel 5) AppleWebKit/537.36 (KHTML, like Gecko) " +
        "Chrome/120.0.0.0 Mobile Safari/537.36"

/** 标准桌面版 Chrome UA：部分站点只在桌面版页面里提供登录入口 */
internal const val DESKTOP_UA =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
        "Chrome/120.0.0.0 Safari/537.36"

/**
 * 清掉站内引导脚本的幂等标记，「点开登录」重试时脚本才会重新打开站点登录弹窗。
 * 只清标记，不改动页面数据。
 */
private const val RESET_LEAD_SCRIPT = """
(function(){
  try {
    window.__gjTencentStarted = 0;
    window.__gjPicaChannelStarted = 0;
    return 'ok';
  } catch (e) { return 'err'; }
})();
"""

/**
 * 在页面里找一个可见的「登录」入口并点开（只在登录窗口内运行，不提交任何表单）。
 *
 * 站点登录入口常见三种写法：文字为「登录」「登录/注册」「立即登录」的按钮 / 链接，
 * 或者带 login 类名 / 头像图标的元素。脚本按“文字最匹配且最内层”优先点击，返回 true 表示已点。
 */
private const val TAP_LOGIN_JS = """
(function(){
  try {
    function visible(el){
      if(!el) return false;
      var r = el.getBoundingClientRect();
      if(r.width < 6 || r.height < 6) return false;
      var s = getComputedStyle(el);
      return s.visibility !== 'hidden' && s.display !== 'none' && s.opacity !== '0';
    }
    var words = ['登录','登入','立即登录','登录/注册','登录 / 注册','Sign in','Log in','LOGIN'];
    var all = document.querySelectorAll('a,button,div,span,li,p,img');
    var exact = null, loose = null;
    for (var i=0;i<all.length;i++){
      var el = all[i];
      if(!visible(el)) continue;
      var t = (el.innerText || el.textContent || '').trim();
      if (!t || t.length > 12) continue;
      var hitExact = words.indexOf(t) >= 0;
      var hitLoose = (!hitExact) && ((t.indexOf('登录') >= 0) || (t.indexOf('登入') >= 0) || (t.toLowerCase().indexOf('sign in') >= 0));
      if (hitExact && !exact) exact = el;
      if (hitLoose && !loose) loose = el;
    }
    var target = exact || loose;
    if (!target) {
      var cand = document.querySelector('.login,.login-btn,.header-login,.user-login,[class*=login]');
      if (cand && visible(cand)) target = cand;
    }
    if (!target) return 'false';
    try { target.click(); } catch(e) {
      var ev = document.createEvent('MouseEvents');
      ev.initEvent('click', true, true);
      target.dispatchEvent(ev);
    }
    return 'true';
  } catch(e) { return 'false'; }
})();
"""

/**
 * 把非网页协议交给系统处理（唤起微信 / QQ 等已安装客户端）。
 * 返回 true 表示已接管，WebView 不再自己加载该地址。
 */
private fun handOffToSystem(context: android.content.Context, url: String): Boolean {
    val lower = url.lowercase()
    // 只接管非 http(s) 协议，普通网页仍在窗口内打开
    val scheme = lower.substringBefore(":", "")
    if (lower.startsWith("http://") || lower.startsWith("https://")) return false
    if (scheme.isEmpty()) return false
    val intent = runCatching {
        if (lower.startsWith("intent:")) {
            android.content.Intent.parseUri(url, android.content.Intent.URI_INTENT_SCHEME)
        } else {
            android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))
        }
    }.getOrNull() ?: return false
    intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
    val opened = runCatching { context.startActivity(intent) }.isSuccess
    if (!opened) {
        Toast.makeText(context, "本机没有可处理该链接的应用", Toast.LENGTH_SHORT).show()
    }
    return true
}

/**
 * 读取该图源登录相关域名的 Cookie 并合并去重（须在主线程调用）。
 *
 * 授权登录常把 Cookie 分散在多个域（如腾讯动漫：qq.com 的登录票据 + ac.qq.com 的站点票据），
 * 因此按 [SourceLogin.cookieUrls] 逐个域名采集，同名 Cookie 以后读取到的为准。
 */
private fun readCookies(spec: SourceLogin.Spec): String? {
    val merged = LinkedHashMap<String, String>()
    SourceLogin.cookieUrls(spec).forEach { url ->
        val raw = runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull() ?: return@forEach
        raw.split(";").forEach { pair ->
            val name = pair.substringBefore("=").trim()
            if (name.isNotEmpty()) merged[name] = pair.trim()
        }
    }
    return merged.values.joinToString("; ").takeIf { it.isNotBlank() }
}

/** 本机是否安装了该应用（微信 / QQ 授权登录按钮的显示条件） */
private fun isInstalled(context: android.content.Context, pkg: String): Boolean =
    runCatching {
        context.packageManager.getLaunchIntentForPackage(pkg) != null
    }.getOrDefault(false)

/** 唤起本机已安装的客户端（只做启动，不注入任何凭据、不做自动登录） */
private fun openApp(context: android.content.Context, pkg: String, label: String) {
    val intent = runCatching { context.packageManager.getLaunchIntentForPackage(pkg) }.getOrNull()
    if (intent == null) {
        Toast.makeText(context, "未安装$label，无法唤起", Toast.LENGTH_SHORT).show()
        return
    }
    intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
        .onFailure { Toast.makeText(context, "无法打开$label", Toast.LENGTH_SHORT).show() }
}

/**
 * 一次「登录信号」：从 Cookie 里解析出的账号标识与票据键名。
 * [strong] 为 true 表示拿到的是站点真正签发的登录票据；false 表示只是 Cookie 有变化。
 */
private data class LoginSignal(val account: String, val key: String, val strong: Boolean)

/** 把 `a=1; b=2` 形式的 Cookie 头拆成键值表（值里允许再出现 `=`） */
private fun parseCookiePairs(cookie: String): Map<String, String> {
    val map = LinkedHashMap<String, String>()
    cookie.split(";").forEach { pair ->
        val idx = pair.indexOf('=')
        if (idx <= 0) return@forEach
        val name = pair.substring(0, idx).trim()
        val value = pair.substring(idx + 1).trim()
        if (name.isNotEmpty()) map[name] = value
    }
    return map
}

/**
 * 判定「真的登录了」——按键名精确匹配，不用子串包含。
 *
 * 旧实现用 `cookie.contains("uin=")` 之类的子串判断，而腾讯页面未登录时也会下发
 * `luin=0`：字符串 "luin=0" 包含 "uin="，于是只打开首页就被判成已登录（用户反馈
 * 「点登录后没有确认键就直接变已登录」就是这条）。现改为：
 * - 腾讯 / QQ 互联：必须同时存在票据键（p_skey / skey / pt4_token 之一）**且**
 *   账号标识（uin / luin / p_uin）是有效值（非空、非 0、非 o0）；
 * - 哔哩哔哩：必须存在 SESSDATA；
 * - 其它站点：只识别少量通用 token 键，键值长度不足 8 位不算；
 * - 都没有时退一步：若 Cookie 里出现了长度 ≥ 16 的新值（典型是站点自定义会话票据），
 *   作为 weak 信号提示用户自行确认，不据此自动判定登录。
 */
private fun detectLoginSignal(cookie: String): LoginSignal? {
    val map = parseCookiePairs(cookie)
    fun value(name: String): String? = map[name]?.takeIf { v ->
        v.isNotBlank() && v != "0" && v != "o0" && !v.equals("null", true) && !v.equals("undefined", true)
    }

    // 1) 腾讯动漫 / QQ 互联：票据键 + 有效账号标识，二者缺一不算登录
    val qqTicket = listOf("p_skey", "skey", "pt4_token").firstOrNull { value(it) != null }
    val qqAccount = listOf("uin", "luin", "p_uin", "ptui_loginuin")
        .mapNotNull { name -> value(name)?.removePrefix("o") }
        .firstOrNull { digits -> digits.isNotEmpty() && digits.all { it.isDigit() } }
    if (qqTicket != null && qqAccount != null) return LoginSignal(qqAccount, qqTicket, true)

    // 2) 哔哩哔哩
    value("SESSDATA")?.let { return LoginSignal(value("DedeUserID") ?: "未知账号", "SESSDATA", true) }
    value("sessdata")?.let { return LoginSignal("未知账号", "sessdata", true) }

    // 3) 其它站点常见 token（只认明确的令牌键，会话类 cookie 不算）
    listOf("token", "access_token", "auth_token", "user_token", "c_mf_auth")
        .firstOrNull { name -> (value(name)?.length ?: 0) >= 8 }
        ?.let { return LoginSignal("未知账号", it, true) }

    // 4) 兜底：出现较长的新 cookie 值 → 仅提示，不自动判定
    map.entries.firstOrNull { it.value.length >= 16 }?.let {
        return LoginSignal("未知账号", it.key, false)
    }
    return null
}

/**
 * 在登录页里按文案找登录入口并点击（微信 / QQ / 手机号）。
 * 返回 'true' 表示已点到，'false' 表示页面里没有该入口（调用方退回到网页登录）。
 */
private fun tapByKeywordJs(keyword: String): String = """
(function(){
  try {
    var kw = '${keyword.replace("'", "")}';
    var nodes = document.querySelectorAll('a,button,div,span,li,p');
    for (var i = 0; i < nodes.length; i++) {
      var el = nodes[i];
      var t = (el.innerText || '').replace(/\\s/g, '');
      if (!t || t.length > 10) continue;
      if (t.indexOf(kw) < 0) continue;
      var r = el.getBoundingClientRect();
      if (r.width < 12 || r.height < 12) continue;
      el.scrollIntoView({block: 'center'});
      var ev = document.createEvent('MouseEvents');
      ev.initEvent('click', true, true);
      el.dispatchEvent(ev);
      return 'true';
    }
    return 'false';
  } catch (e) { return 'false'; }
})();
"""


/**
 * 从微信扫码页 DOM 里取二维码图片地址（腾讯动漫扫码登录用）。
 *
 * 页面结构（2026-11 实测 open.weixin.qq.com/connect/qrconnect）：
 * ```
 * <img class="qrcode lightBorder js_qrcode_img" src="/connect/qrcode/011jJQ...">
 * <img class="js_qrcode_img web_qrcode_img" src="/connect/qrcode/011jJQ...">
 * ```
 * 两处 src 同源，取第一个带 `/connect/qrcode/` 的即可；没有则返回空串，调用方继续轮询。
 * 只读页面里已经渲染出来的图片地址，不伪造、不代替用户扫码。
 */
private const val QR_GRAB_JS = """
(function(){
  try {
    var nodes = document.querySelectorAll('img.js_qrcode_img, img.qrcode, img[src*="/connect/qrcode/"]');
    for (var i = 0; i < nodes.length; i++) {
      var s = nodes[i].getAttribute('src');
      if (!s || s.indexOf('/connect/qrcode/') < 0) continue;
      if (s.indexOf('//') === 0) return 'https:' + s;
      if (s.charAt(0) === '/') return 'https://open.weixin.qq.com' + s;
      return s;
    }
    return '';
  } catch (e) { return ''; }
})();
"""

/**
 * 把微信登录二维码存进系统相册（Pictures/GJcomic）。
 *
 * 为什么要进相册：微信「扫一扫 → 相册」只能读系统图库里的图，软件界面因此可以完全不出现二维码。
 * 只写这一张图，不申请存储权限、不动其它照片；文件名带时间戳，方便用户按「最近一张」挑选。
 */
private fun saveQrToGallery(context: android.content.Context, url: String): Boolean {
    val bmp = runCatching {
        val conn = java.net.URL(url).openConnection() as java.net.HttpURLConnection
        conn.connectTimeout = 8000
        conn.readTimeout = 8000
        conn.setRequestProperty("User-Agent", MOBILE_UA)
        conn.setRequestProperty("Referer", "https://open.weixin.qq.com/")
        conn.inputStream.use { android.graphics.BitmapFactory.decodeStream(it) }
    }.getOrNull() ?: return false
    return runCatching {
        val values = android.content.ContentValues().apply {
            put(
                android.provider.MediaStore.Images.Media.DISPLAY_NAME,
                "gj_wechat_login_" + System.currentTimeMillis() + ".png"
            )
            put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/png")
            if (android.os.Build.VERSION.SDK_INT >= 29) {
                put(
                    android.provider.MediaStore.Images.Media.RELATIVE_PATH,
                    "Pictures/GJcomic"
                )
            }
        }
        val uri = context.contentResolver.insert(
            android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            values
        ) ?: return false
        context.contentResolver.openOutputStream(uri)?.use { os ->
            bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, os)
        } ?: return false
        bmp.recycle()
        dropOldQrImages(context, uri)
        true
    }.getOrDefault(false)
}

/**
 * 删掉本 App 上一轮存进相册的登录码，只留最新一张。
 *
 * 只按文件名前缀 gj_wechat_login 且只删本 App 自己写入的相册条目（系统允许删除自己创建的媒体），
 * 用户自己的照片一张都不碰；失败就静静跳过，不影响本次登录。
 */
private fun dropOldQrImages(context: android.content.Context, keep: android.net.Uri) {
    runCatching {
        val collection = android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val selection = android.provider.MediaStore.Images.Media.DISPLAY_NAME + " LIKE ?"
        context.contentResolver.query(
            collection,
            arrayOf(android.provider.MediaStore.Images.Media._ID),
            selection,
            arrayOf("gj_wechat_login%"),
            null
        )?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(android.provider.MediaStore.Images.Media._ID)
            while (cursor.moveToNext()) {
                val uri = android.content.ContentUris.withAppendedId(collection, cursor.getLong(idCol))
                if (uri != keep) {
                    runCatching { context.contentResolver.delete(uri, null, null) }
                }
            }
        }
    }
}

/**
 * 拉起微信「扫一扫」。
 *
 * 只发 weixin://scanqrcode 且限定包名 com.tencent.mm：微信没装时直接抛异常返回 false，
 * 由调用方退回「直接显示二维码」，不会跳到应用商店或别的 App。
 */
private fun bringWeixinToFront(context: android.content.Context): Boolean = runCatching {
    // 只把微信带到前台（不传参数、不代点任何按钮）；当前微信版本已不再响应 weixin://scanqrcode，
    // 硬发这个 scheme 会退回到上一次的网页页，反而挡住扫一扫入口
    val launch = context.packageManager.getLaunchIntentForPackage("com.tencent.mm")
        ?: return false
    launch.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
    context.startActivity(launch)
    true
}.getOrDefault(false)

/**
 * 二维码卡片里的二维码图片。
 *
 * 直接用页面给出的图片地址下载后由原生 Image 渲染——WebView 给的只是那一张图的 URL，
 * 腾讯登录页的任何文字、按钮、弹窗都不会出现在界面上。
 */
@Composable
private fun QrImage(url: String, modifier: Modifier = Modifier) {
    var bitmap by remember(url) { mutableStateOf<android.graphics.Bitmap?>(null) }
    LaunchedEffect(url) {
        bitmap = withContext(Dispatchers.IO) {
            runCatching {
                val conn = java.net.URL(url).openConnection() as java.net.HttpURLConnection
                conn.connectTimeout = 8000
                conn.readTimeout = 8000
                conn.setRequestProperty("User-Agent", MOBILE_UA)
                conn.setRequestProperty("Referer", "https://open.weixin.qq.com/")
                conn.inputStream.use { android.graphics.BitmapFactory.decodeStream(it) }
            }.getOrNull()
        }
    }
    val bmp = bitmap
    if (bmp != null) {
        Image(
            bitmap = bmp.asImageBitmap(),
            contentDescription = "微信登录二维码",
            modifier = modifier.padding(8.dp),
            contentScale = ContentScale.Fit
        )
    } else {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
        }
    }
}
