package com.gcomic.app.ui.screens

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.viewinterop.AndroidView
import com.gcomic.app.ui.components.InfoDot

/**
 * 通用网页浏览页（App 内嵌浏览器视图）。
 *
 * 用途：给「暂无法通过接口解析」的图源一个真实可达的浏览入口——直接打开站点页面本身，
 * 不做接口逆向、不代理内容、不伪造数据。页面内的登录、搜索、阅读全部由站点自己完成。
 */
@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebPageScreen(
    url: String,
    title: String = "",
    /**
     * 页面通道脚本：每次页面加载完成后注入一次（脚本自身需带防重入保护）。
     * 用于站点把内容藏在引导页 / 线路测速弹窗后面的情况（如哔咔网页版），
     * 只做点击与关闭弹窗，不填写、不提交任何表单。
     */
    script: String = "",
    onBack: () -> Unit
) {
    val holder = remember(url) { arrayOfNulls<WebView>(1) }
    var progress by remember(url) { mutableIntStateOf(0) }
    var error by remember(url) { mutableStateOf<String?>(null) }
    var reloadKey by remember(url) { mutableIntStateOf(0) }
    // 白屏诊断：SPA 站点（如哔咔）脚本没跑起来时整页全白，给出可操作的原因与出口
    var blank by remember(url) { mutableStateOf(false) }
    var consoleTail by remember(url) { mutableStateOf<String?>(null) }
    val context = LocalContext.current

    fun openInSystemBrowser() {
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(url))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    BackHandler {
        val view = holder[0]
        if (view != null && view.canGoBack()) view.goBack() else onBack()
    }

    DisposableEffect(url) {
        onDispose { holder[0]?.destroy() }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = title.ifBlank { url },
                            modifier = Modifier.weight(1f, fill = false),
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.size(6.dp))
                        InfoDot("当前地址：\n$url")
                    }
                },
                navigationIcon = {
                    IconButton(onClick = {
                        val view = holder[0]
                        if (view != null && view.canGoBack()) view.goBack() else onBack()
                    }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    // 常驻出口：内嵌 WebView 打不开（白屏/风控）时，直接交给系统浏览器，
                    // 不依赖任何 ADB/真机调试也能看到站点真实表现
                    IconButton(onClick = { openInSystemBrowser() }) {
                        Icon(Icons.Filled.OpenInBrowser, contentDescription = "用系统浏览器打开")
                    }
                    IconButton(onClick = {
                        error = null
                        progress = 0
                        reloadKey++
                    }) {
                        Icon(Icons.Filled.Refresh, contentDescription = "重新加载")
                    }
                },
                // Scaffold 已按状态栏处理顶部 inset，TopAppBar 再补一次会多出一段空白
                windowInsets = WindowInsets(0, 0, 0, 0)
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
        ) {
            if (progress in 1..99) {
                LinearProgressIndicator(
                    progress = { progress / 100f },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp)
                )
            }
            Box(modifier = Modifier.fillMaxSize()) {
                key(reloadKey) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            WebView(ctx).apply {
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                // 站点常把 https 页面里的资源写成 http（如哔咔这类 SPA），
                                // 混合内容被拦会导致脚本不执行、页面白屏，这里全部放行。
                                settings.mixedContentMode =
                                    android.webkit.WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                                settings.useWideViewPort = true
                                settings.loadWithOverviewMode = true
                                settings.builtInZoomControls = true
                                settings.displayZoomControls = false
                                // 去掉 WebView 默认 UA 里的 "; wv" 标记：部分站点据此返回降级页
                                settings.userAgentString = MOBILE_UA
                                // 允许站点用 window.open 打开授权/播放窗口
                                settings.setSupportMultipleWindows(true)
                                settings.javaScriptCanOpenWindowsAutomatically = true
                                runCatching {
                                    val manager = CookieManager.getInstance()
                                    manager.setAcceptCookie(true)
                                    manager.setAcceptThirdPartyCookies(this, true)
                                }
                                webChromeClient = object : WebChromeClient() {
                                    override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                        progress = newProgress
                                    }

                                    /** 记录前端 error 级日志：白屏时用来定位是哪一句脚本挂掉 */
                                    override fun onConsoleMessage(msg: android.webkit.ConsoleMessage?): Boolean {
                                        if (msg != null &&
                                            msg.messageLevel() == android.webkit.ConsoleMessage.MessageLevel.ERROR
                                        ) {
                                            consoleTail = msg.message().take(160)
                                        }
                                        return true
                                    }
                                }
                                webViewClient = object : WebViewClient() {
                                    /**
                                     * 渲染进程崩溃兜底：不接管的话 Chromium 会把宿主应用一起带崩（表现为应用直接退出）。
                                     * 这里接管并提示重载，页面本身保持可用。
                                     */
                                    override fun onRenderProcessGone(
                                        view: WebView?,
                                        detail: android.webkit.RenderProcessGoneDetail?
                                    ): Boolean {
                                        runCatching { view?.destroy() }
                                        error = "网页渲染进程已退出，点下方按钮重载"
                                        return true
                                    }

                                    override fun onPageFinished(view: WebView?, loadedUrl: String?) {
                                        super.onPageFinished(view, loadedUrl)
                                        // 站点把入口藏在引导页 / 线路弹窗后：加载完成后注入通道脚本，
                                        // 由脚本在页面内点开入口（只点击，不填表、不提交）
                                        if (script.isNotBlank()) {
                                            view?.evaluateJavascript(script, null)
                                        }
                                        // 加载完成后探测页面是否真有可见内容，全白则提示
                                        view?.postDelayed({
                                            blank = false
                                            view.evaluateJavascript(BLANK_PROBE_JS) { raw ->
                                                val parts = raw?.trim('"')?.split('|')
                                                val textLen = parts?.getOrNull(0)?.toIntOrNull() ?: 0
                                                val mediaCount = parts?.getOrNull(1)?.toIntOrNull() ?: 0
                                                blank = textLen < 5 && mediaCount == 0
                                            }
                                        }, 1500)
                                    }

                                    override fun onReceivedError(
                                        view: WebView?,
                                        request: android.webkit.WebResourceRequest?,
                                        err: android.webkit.WebResourceError?
                                    ) {
                                        if (request?.isForMainFrame != true) return
                                        error = "页面加载失败，请检查网络后重试"
                                    }
                                }
                                loadUrl(url)
                                holder[0] = this
                            }
                        }
                    )
                }

                error?.let { message ->
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.background)
                            .padding(24.dp),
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
                            error = null
                            reloadKey++
                        }) { Text("重试") }
                    }
                }

                // 白屏提示条：站点是单页应用时，脚本被内核/风控拦掉就只剩一片空白，
                // 与其让用户对着白屏，不如直接给出原因与两条出口。
                if (blank && error == null) {
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "页面内容为空（白屏）",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.size(6.dp))
                            InfoDot(
                                consoleTail?.let { "前端报错：$it" }
                                    ?: "可能是站点脚本被拦、内核过旧，或当前网络根本连不上该站点（这类情况换浏览器也一样打不开）。"
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { openInSystemBrowser() }) {
                                Text("用系统浏览器打开", fontSize = 12.sp)
                            }
                            TextButton(onClick = {
                                blank = false
                                progress = 0
                                reloadKey++
                            }) { Text("重试", fontSize = 12.sp) }
                            TextButton(onClick = { blank = false }) {
                                Text("关闭提示", fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 白屏探测脚本：返回「可见文本长度|图片等媒体节点数」。
 * 两者都为 0 基本可以判定页面没渲染出来（而不是内容真的为空）。
 */
private val BLANK_PROBE_JS = """
(function () {
  try {
    var text = (document.body && document.body.innerText || '').replace(/\s+/g, '');
    var media = document.querySelectorAll('img,canvas,svg,video').length;
    return text.length + '|' + media;
  } catch (e) {
    return '0|0';
  }
})();
""".trimIndent()
