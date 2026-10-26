package com.github.tvbox.osc.mobile.ui.node

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Message
import android.util.Log
import android.webkit.CookieManager
import android.webkit.JsResult
import android.webkit.JsPromptResult
import android.webkit.ValueCallback
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebViewDatabase
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import com.github.tvbox.osc.mobile.node.NodeWebAssets

private data class PendingJsDialog(val message: String, val result: JsResult, val confirm: Boolean, val defaultValue: String? = null)

/**
 * 内置浏览器：node 源的配置中心（/website、/homepage、/catpaw-config）在这里打开。
 * 只做浏览器该做的事，不注入壳专用 JS；页面自己调 node 的配置中心接口。
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun NodeWebviewScreen(
    url: String,
    title: String?,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val activity = remember(context) { context.findActivity() }

    var webView by remember { mutableStateOf<WebView?>(null) }
    var webViewKey by remember { mutableIntStateOf(0) }
    var pageTitle by remember { mutableStateOf(title ?: "") }
    var currentUrl by remember { mutableStateOf(url) }
    var progress by remember { mutableIntStateOf(0) }
    var canGoBack by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var blankPage by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var showConsole by remember { mutableStateOf(false) }
    val consoleLines = remember { mutableStateListOf<String>() }
    var webViewVersion by remember { mutableStateOf("") }
    var jsDialog by remember { mutableStateOf<PendingJsDialog?>(null) }
    var promptValue by remember { mutableStateOf("") }
    var fileCallback by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        fileCallback?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(result.resultCode, result.data))
        fileCallback = null
    }

    val openExternal: (String) -> Unit = { target ->
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(target))) }
            .onFailure { Toast.makeText(context, "没有可用的浏览器", Toast.LENGTH_SHORT).show() }
    }

    fun reload() {
        errorMessage = null
        blankPage = false
        webView?.reload()
    }

    // 页面内 openInternalWebview / /homepage/open 会产生新的 url，直接原地跳转
    LaunchedEffect(url, webView) {
        val view = webView ?: return@LaunchedEffect
        if (url != currentUrl) {
            errorMessage = null
            blankPage = false
            progress = 0
            view.loadUrl(url)
        }
    }

    // 空白页兜底：CDN 挂掉 / 老 WebView 语法不支持时提示换浏览器
    LaunchedEffect(webView, currentUrl) {
        val view = webView ?: return@LaunchedEffect
        blankPage = false
        repeat(3) { attempt ->
            delay(if (attempt == 0) 2400 else 2600)
            if (errorMessage != null) return@LaunchedEffect
            val visible = runCatching { visibleContentLength(view) }.getOrDefault(0)
            if (visible > 0) {
                blankPage = false
                return@LaunchedEffect
            }
            if (attempt == 2) {
                blankPage = true
                Log.w("NodeWebview", "blank page: $currentUrl")
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            jsDialog?.result?.cancel()
            fileCallback?.onReceiveValue(null)
            fileCallback = null
            runCatching { CookieManager.getInstance().flush() }
        }
    }

    BackHandler {
        val view = webView
        if (view != null && view.canGoBack()) view.goBack() else onBack()
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(scheme.background)
            .statusBarsPadding(),
    ) {
        Surface(color = scheme.surface, tonalElevation = 2.dp) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = {
                    val view = webView
                    if (view != null && view.canGoBack()) view.goBack() else onBack()
                }) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回", tint = scheme.onSurface)
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        text = pageTitle.ifBlank { "配置中心" },
                        style = MaterialTheme.typography.titleMedium,
                        color = scheme.onSurface,
                        maxLines = 1,
                    )
                    Text(
                        text = currentUrl,
                        fontSize = 11.sp,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
                IconButton(onClick = { reload() }) {
                    Icon(Icons.Rounded.Refresh, "刷新", tint = scheme.onSurface)
                }
                IconButton(onClick = { menuOpen = !menuOpen }) {
                    Icon(
                        if (menuOpen) Icons.Rounded.Close else Icons.Rounded.OpenInBrowser,
                        "菜单",
                        tint = scheme.onSurface,
                    )
                }
            }
        }
        if (progress in 1..99) {
            LinearProgressIndicator(
                progress = { progress / 100f },
                modifier = Modifier.fillMaxWidth().height(2.dp),
                color = scheme.primary,
            )
        }

        if (blankPage) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(scheme.errorContainer.copy(alpha = 0.55f))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "页面没有渲染出内容（老 WebView 或 CDN 不可用）",
                    fontSize = 12.sp,
                    color = scheme.onErrorContainer,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { openExternal(currentUrl) }) { Text("浏览器打开", fontSize = 12.sp) }
            }
        }

        Box(Modifier.fillMaxSize().weight(1f)) {
            key(webViewKey) {
                AndroidView(
                    factory = { ctx ->
                        WebView(ctx).apply {
                            settings.apply {
                                javaScriptEnabled = true
                                domStorageEnabled = true
                                databaseEnabled = true
                                mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                                useWideViewPort = true
                                loadWithOverviewMode = true
                                setSupportZoom(true)
                                builtInZoomControls = true
                                displayZoomControls = false
                                textZoom = 100
                                cacheMode = WebSettings.LOAD_DEFAULT
                                javaScriptCanOpenWindowsAutomatically = true
                                setSupportMultipleWindows(true)
                                mediaPlaybackRequiresUserGesture = false
                                allowFileAccess = false
                                allowContentAccess = true
                                userAgentString = userAgentString + " Koreplay"
                            }
                            CookieManager.getInstance().setAcceptCookie(true)
                            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                            try {
                                if (com.github.tvbox.osc.mobile.BuildConfig.DEBUG) {
                                    WebView.setWebContentsDebuggingEnabled(true)
                                }
                            } catch (_: Throwable) {
                            }
                            webViewVersion = parseWebViewVersion(settings.userAgentString)
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(
                                    view: WebView,
                                    request: WebResourceRequest,
                                ): Boolean {
                                    val target = request.url
                                    val schemeName = target.scheme?.lowercase().orEmpty()
                                    if (schemeName in setOf("http", "https", "file", "content", "about", "data", "blob")) {
                                        return false
                                    }
                                    return try {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, target))
                                        true
                                    } catch (_: ActivityNotFoundException) {
                                        true
                                    }
                                }

                                override fun onPageStarted(view: WebView, u: String?, favicon: Bitmap?) {
                                    currentUrl = u ?: currentUrl
                                    errorMessage = null
                                    blankPage = false
                                }

                                override fun onPageFinished(view: WebView, u: String?) {
                                    pageTitle = view.title?.takeIf { it.isNotBlank() } ?: pageTitle
                                    currentUrl = u ?: currentUrl
                                    canGoBack = view.canGoBack()
                                    progress = 100
                                }

                                override fun doUpdateVisitedHistory(view: WebView, u: String?, isReload: Boolean) {
                                    currentUrl = u ?: currentUrl
                                    canGoBack = view.canGoBack()
                                }

                                override fun onReceivedError(
                                    view: WebView,
                                    request: WebResourceRequest,
                                    error: WebResourceError,
                                ) {
                                    if (!request.isForMainFrame) return
                                    errorMessage = buildString {
                                        append("加载失败")
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                                            append("（").append(error.errorCode).append("）")
                                            append("\n").append(error.description)
                                        }
                                        append("\n").append(request.url)
                                    }
                                }

                                override fun onReceivedHttpError(
                                    view: WebView,
                                    request: WebResourceRequest,
                                    errorResponse: WebResourceResponse,
                                ) {
                                    if (!request.isForMainFrame) return
                                    errorMessage = "HTTP ${errorResponse.statusCode} ${errorResponse.reasonPhrase}\n${request.url}"
                                }

                                override fun onReceivedSslError(
                                    view: WebView,
                                    handler: SslErrorHandler,
                                    error: android.net.http.SslError,
                                ) {
                                    val host = runCatching { Uri.parse(error.url).host }.getOrNull().orEmpty()
                                    if (host == "127.0.0.1" || host == "localhost") handler.proceed() else handler.cancel()
                                }

                                override fun onRenderProcessGone(
                                    view: WebView,
                                    detail: RenderProcessGoneDetail,
                                ): Boolean {
                                    errorMessage = "WebView 进程异常退出，已重置"
                                    webView = null
                                    webViewKey++
                                    return true
                                }

                                override fun shouldInterceptRequest(
                                    view: WebView,
                                    request: WebResourceRequest,
                                ): WebResourceResponse? = NodeWebAssets.intercept(context, request.url)
                            }
                            webChromeClient = object : WebChromeClient() {
                                override fun onJsAlert(view: WebView?, url: String?, message: String?, result: JsResult): Boolean {
                                    jsDialog?.result?.cancel()
                                    jsDialog = PendingJsDialog(message.orEmpty(), result, false)
                                    return true
                                }

                                override fun onJsConfirm(view: WebView?, url: String?, message: String?, result: JsResult): Boolean {
                                    jsDialog?.result?.cancel()
                                    jsDialog = PendingJsDialog(message.orEmpty(), result, true)
                                    return true
                                }

                                override fun onJsPrompt(view: WebView?, url: String?, message: String?, defaultValue: String?, result: JsPromptResult): Boolean {
                                    jsDialog?.result?.cancel()
                                    promptValue = defaultValue.orEmpty()
                                    jsDialog = PendingJsDialog(message.orEmpty(), result, true, defaultValue.orEmpty())
                                    return true
                                }

                                override fun onShowFileChooser(view: WebView?, callback: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
                                    fileCallback?.onReceiveValue(null)
                                    fileCallback = callback
                                    runCatching { filePicker.launch(params.createIntent()) }.onFailure {
                                        fileCallback?.onReceiveValue(null)
                                        fileCallback = null
                                        Toast.makeText(context, "无法打开文件选择器", Toast.LENGTH_SHORT).show()
                                    }
                                    return true
                                }

                                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                    progress = newProgress
                                }

                                override fun onReceivedTitle(view: WebView?, t: String?) {
                                    t?.takeIf { it.isNotBlank() }?.let { pageTitle = it }
                                }

                                override fun onConsoleMessage(message: android.webkit.ConsoleMessage): Boolean {
                                    val line = "${message.message()} (${message.sourceId()}:${message.lineNumber()})"
                                    Log.i("NodeWebview", line)
                                    consoleLines.add(line)
                                    while (consoleLines.size > 60) consoleLines.removeAt(0)
                                    return true
                                }

                                override fun onCreateWindow(
                                    view: WebView?,
                                    isDialog: Boolean,
                                    isUserGesture: Boolean,
                                    resultMsg: Message?,
                                ): Boolean {
                                    val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
                                    val parent = view ?: return false
                                    val popup = WebView(parent.context)
                                    popup.webViewClient = object : WebViewClient() {
                                        override fun onPageStarted(child: WebView, target: String?, favicon: Bitmap?) {
                                            if (target.isNullOrBlank() || target == "about:blank") return
                                            val parsed = Uri.parse(target)
                                            if (parsed.scheme == "http" || parsed.scheme == "https") parent.loadUrl(target)
                                            else openExternal(target)
                                            child.stopLoading()
                                            child.post { child.destroy() }
                                        }
                                    }
                                    transport.webView = popup
                                    resultMsg.sendToTarget()
                                    return true
                                }
                            }
                            setDownloadListener { downloadUrl, _, _, _, _ ->
                                openExternal(downloadUrl)
                            }
                            loadUrl(currentUrl)
                        }
                    },
                    onRelease = { view ->
                        CookieManager.getInstance().flush()
                        runCatching { view.stopLoading() }
                        runCatching { view.destroy() }
                        if (webView === view) webView = null
                    },
                    update = { view -> webView = view },
                    modifier = Modifier.fillMaxSize(),
                )
            }

            if (errorMessage != null) {
                Column(
                    Modifier
                        .align(Alignment.Center)
                        .padding(24.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(scheme.surface.copy(alpha = 0.96f))
                        .padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("页面加载失败", style = MaterialTheme.typography.titleMedium, color = scheme.onSurface)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        errorMessage.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { reload() }) { Text("重试") }
                        OutlinedButton(onClick = { openExternal(currentUrl) }) { Text("浏览器打开") }
                        OutlinedButton(onClick = {
                            clipboard.setText(AnnotatedString(currentUrl))
                            Toast.makeText(context, "已复制", Toast.LENGTH_SHORT).show()
                        }) { Text("复制地址") }
                    }
                }
            }

            if (menuOpen) {
                Card(
                    modifier = Modifier.align(Alignment.TopEnd).padding(end = 12.dp, top = 4.dp),
                    colors = CardDefaults.cardColors(containerColor = scheme.surfaceContainerHigh),
                ) {
                    Column(Modifier.width(210.dp)) {
                        MenuRow("复制链接", Icons.Rounded.ContentCopy) {
                            clipboard.setText(AnnotatedString(currentUrl))
                            Toast.makeText(context, "已复制", Toast.LENGTH_SHORT).show()
                            menuOpen = false
                        }
                        MenuRow("在浏览器打开", Icons.Rounded.OpenInBrowser) {
                            openExternal(currentUrl)
                            menuOpen = false
                        }
                        MenuRow("查看诊断日志", Icons.Rounded.BugReport) {
                            showConsole = true
                            menuOpen = false
                        }
                        MenuRow("清除站点数据", Icons.Rounded.DeleteSweep) {
                            CookieManager.getInstance().removeAllCookies(null)
                            CookieManager.getInstance().flush()
                            WebStorage.getInstance().deleteAllData()
                            WebViewDatabase.getInstance(context).clearHttpAuthUsernamePassword()
                            webView?.clearCache(true)
                            webView?.clearHistory()
                            Toast.makeText(context, "已清除", Toast.LENGTH_SHORT).show()
                            reload()
                            menuOpen = false
                        }
                    }
                }
            }
        }
    }

    jsDialog?.let { dialog ->
        AlertDialog(
            onDismissRequest = { dialog.result.cancel(); jsDialog = null },
            title = { Text("网页提示") },
            text = {
                Column {
                    Text(dialog.message)
                    if (dialog.defaultValue != null) {
                        Spacer(Modifier.height(12.dp))
                        OutlinedTextField(value = promptValue, onValueChange = { promptValue = it })
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val result = dialog.result
                    if (result is JsPromptResult) result.confirm(promptValue) else result.confirm()
                    jsDialog = null
                }) { Text("确定") }
            },
            dismissButton = {
                if (dialog.confirm) TextButton(onClick = { dialog.result.cancel(); jsDialog = null }) { Text("取消") }
            },
        )
    }

    if (showConsole) {
        AlertDialog(
            onDismissRequest = { showConsole = false },
            containerColor = scheme.surface,
            title = { Text("诊断信息", color = scheme.onSurface) },
            text = {
                Column(
                    Modifier
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    Text("WebView：$webViewVersion", fontSize = 12.sp, color = scheme.onSurfaceVariant)
                    Text("URL：$currentUrl", fontSize = 12.sp, color = scheme.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    if (consoleLines.isEmpty()) {
                        Text("暂无控制台输出", fontSize = 12.sp, color = scheme.onSurfaceVariant)
                    } else {
                        consoleLines.forEach { line ->
                            Text(line, fontSize = 11.sp, color = scheme.onSurfaceVariant)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showConsole = false }) { Text("关闭") }
            },
            dismissButton = {
                TextButton(onClick = {
                    val text = consoleLines.joinToString("\n")
                    clipboard.setText(AnnotatedString("$webViewVersion\n$currentUrl\n$text"))
                    Toast.makeText(context, "已复制", Toast.LENGTH_SHORT).show()
                }) { Text("复制") }
            },
        )
    }
}

@Composable
private fun MenuRow(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(10.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurface)
    }
}

private fun parseWebViewVersion(userAgent: String?): String {
    val ua = userAgent.orEmpty()
    val chrome = Regex("Chrome/(\\d+)").find(ua)?.groupValues?.getOrNull(1)?.toIntOrNull()
    return when {
        chrome == null -> "未知（可能过旧）"
        chrome < 80 -> "Chrome $chrome（过旧，配置中心可能无法渲染）"
        else -> "Chrome $chrome"
    }
}

private suspend fun visibleContentLength(view: WebView): Int =
    suspendCancellableCoroutine { cont ->
        val js = "(function(){try{var b=document.body;if(!b)return 0;" +
            "var t=(b.innerText||'').trim();return t.length+b.querySelectorAll('img,canvas,input,textarea,button,iframe').length}" +
            "catch(e){return 0}})()"
        view.evaluateJavascript(js) { value ->
            val length = value?.trim('"')?.toIntOrNull() ?: 0
            if (cont.isActive) cont.resume(length)
        }
    }

private fun Context.findActivity(): Activity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return current as? Activity
}
