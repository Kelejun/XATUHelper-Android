@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package com.xatune.app.platform

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.net.http.SslError
import android.os.Bundle
import android.os.Message
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.google.gson.Gson
import com.xatune.app.data.UniversalImportCatalog
import com.xatune.app.model.ImportedTermOption
import com.xatune.app.model.TimetableEngineID
import com.xatune.app.model.UniversalEngineBundle
import com.xatune.app.model.UniversalImportResult
import com.xatune.app.model.UniversalImportStatus
import com.xatune.app.ui.HelperTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import java.util.UUID
import kotlin.coroutines.resume

class UniversalImportWebActivity : ComponentActivity() {
    companion object {
        const val EXTRA_URL = "url"
        const val EXTRA_DISPLAY_TITLE = "display_title"
        const val EXTRA_ENGINE = "engine"
        const val EXTRA_MAINTAINER = "maintainer"
        const val EXTRA_RESULT_JSON = "result_json"
        const val EXTRA_RESULT_FILE = "result_file"
        const val EXTRA_EFFECTIVE_ENGINE = "effective_engine"

        private const val DESKTOP_USER_AGENT =
            "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.6 Safari/605.1.15"

        internal suspend fun pollExtractionResult(
            maxAttempts: Int = 150,
            pollDelayMs: Long = 120L,
            poll: suspend () -> String?
        ): String {
            for (attempt in 0 until maxAttempts) {
                if (pollDelayMs > 0L) delay(pollDelayMs)
                val polled = poll()
                if (polled != null && polled != "PENDING" && polled != "MISSING") {
                    return polled
                }
                if (polled == "MISSING") {
                    throw IllegalStateException("页面已跳转或刷新，请重新点击导入。")
                }
            }
            throw IllegalStateException("课表识别超时，请确认已打开课表页后重试。")
        }
    }

    private var webView: WebView? = null
    private val gson = Gson()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (android.os.Build.VERSION.SDK_INT >= 29) window.decorView.isForceDarkAllowed = false

        val initialUrl = UniversalImportCatalog.normalizePortalUrl(intent.getStringExtra(EXTRA_URL).orEmpty())
        if (initialUrl == null) {
            finish()
            return
        }
        val displayTitle = intent.getStringExtra(EXTRA_DISPLAY_TITLE).orEmpty().ifBlank { "教务系统导入" }
        val initialEngine = TimetableEngineID.fromWire(intent.getStringExtra(EXTRA_ENGINE)) ?: TimetableEngineID.ZF_NEW
        val maintainer = intent.getStringExtra(EXTRA_MAINTAINER).orEmpty()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val view = webView
                if (view != null && view.canGoBack()) {
                    view.goBack()
                } else {
                    finish()
                }
            }
        })

        val bundle = runCatching { UniversalImportCatalog.loadBundledEngines(this) }.getOrNull()

        setContent {
            HelperTheme {
                UniversalImportWebScreen(
                    initialUrl = initialUrl,
                    displayTitle = displayTitle,
                    initialEngine = initialEngine,
                    maintainer = maintainer,
                    bundle = bundle,
                    onBindWebView = { webView = it },
                    onClose = { finish() },
                    onCompleted = { resultJson, effectiveEngine ->
                        val data = Intent().putExtra(EXTRA_EFFECTIVE_ENGINE, effectiveEngine.wireId)
                        if (resultJson.length > 100_000) {
                            val file = File(cacheDir, "universal-import-${UUID.randomUUID()}.json")
                            file.writeText(resultJson, Charsets.UTF_8)
                            data.putExtra(EXTRA_RESULT_FILE, file.absolutePath)
                        } else {
                            data.putExtra(EXTRA_RESULT_JSON, resultJson)
                        }
                        setResult(RESULT_OK, data)
                        finish()
                    }
                )
            }
        }
    }

    override fun onDestroy() {
        clearEphemeralWebData(webView)
        webView?.apply {
            stopLoading()
            webViewClient = WebViewClient()
            webChromeClient = null
            destroy()
        }
        webView = null
        super.onDestroy()
    }

    private fun clearEphemeralWebData(target: WebView?) {
        runCatching {
            CookieManager.getInstance().apply {
                removeAllCookies(null)
                flush()
            }
            WebStorage.getInstance().deleteAllData()
            target?.clearCache(true)
            target?.clearFormData()
            target?.clearHistory()
        }
    }

    private suspend fun evaluateJs(target: WebView, script: String): String? =
        suspendCancellableCoroutine { cont ->
            target.evaluateJavascript(script) { raw ->
                if (!cont.isActive) return@evaluateJavascript
                if (raw == null || raw == "null") {
                    cont.resume(null)
                } else {
                    val unquoted = runCatching { gson.fromJson(raw, String::class.java) }.getOrNull() ?: raw
                    cont.resume(unquoted)
                }
            }
        }

    private suspend fun extractFromPage(
        target: WebView,
        bundle: UniversalEngineBundle,
        engine: TimetableEngineID,
        termId: String?
    ): Pair<String, UniversalImportResult> {
        val token = UUID.randomUUID().toString()
        val startScript = UniversalImportCatalog.buildAsyncExtractionScript(
            bundle = bundle,
            engine = engine,
            token = token,
            termId = termId
        ) ?: throw IllegalStateException("未找到对应的教务解析引擎。")

        val started = evaluateJs(target, startScript)
        if (started != "started") {
            throw IllegalStateException("脚本启动失败，请确认网页已加载完成。")
        }

        val pollScript = UniversalImportCatalog.buildPollResultScript(token)
        val jsonText = pollExtractionResult { evaluateJs(target, pollScript) }
        val parsed = gson.fromJson(jsonText, UniversalImportResult::class.java)
            ?: throw IllegalStateException("未能读取网页解析结果，请确认已打开个人课表页。")
        return jsonText to parsed
    }

    @Composable
    private fun UniversalImportWebScreen(
        initialUrl: String,
        displayTitle: String,
        initialEngine: TimetableEngineID,
        maintainer: String,
        bundle: UniversalEngineBundle?,
        onBindWebView: (WebView) -> Unit,
        onClose: () -> Unit,
        onCompleted: (String, TimetableEngineID) -> Unit
    ) {
        val scope = rememberCoroutineScope()
        var currentUrl by remember { mutableStateOf(initialUrl) }
        var isLoading by remember { mutableStateOf(true) }
        var canGoBack by remember { mutableStateOf(false) }
        var canGoForward by remember { mutableStateOf(false) }
        var loadError by remember { mutableStateOf<String?>(null) }
        var prefersDesktopUa by remember { mutableStateOf(false) }
        var defaultUa by remember { mutableStateOf<String?>(null) }
        var activeEngine by remember { mutableStateOf(initialEngine) }

        var isExtracting by remember { mutableStateOf(false) }
        var statusMessage by remember { mutableStateOf<String?>(null) }
        var statusIsError by remember { mutableStateOf(false) }
        var pendingTerms by remember { mutableStateOf<List<ImportedTermOption>?>(null) }

        var menuOpen by remember { mutableStateOf(false) }
        var showEngineDialog by remember { mutableStateOf(false) }
        var showUrlDialog by remember { mutableStateOf(false) }
        var editedUrlText by remember { mutableStateOf(initialUrl) }
        var localWebView by remember { mutableStateOf<WebView?>(null) }

        val hostTitle = remember(currentUrl, displayTitle) {
            runCatching { Uri.parse(currentUrl).host?.takeIf { it.isNotBlank() } }.getOrNull() ?: displayTitle
        }

        val hintText = when {
            !statusMessage.isNullOrBlank() -> statusMessage!!
            !loadError.isNullOrBlank() -> "页面加载异常：$loadError"
            else -> "登录教务系统并打开个人课表页后点击导入"
        }

        fun runExtraction(termId: String?) {
            val view = localWebView
            if (view == null) {
                statusMessage = "网页尚未加载完成，请稍后再试。"
                statusIsError = true
                return
            }
            if (bundle == null) {
                statusMessage = "未找到内置教务解析引擎资源。"
                statusIsError = true
                return
            }
            if (isExtracting) return
            isExtracting = true
            statusMessage = "正在识别课表…"
            statusIsError = false
            scope.launch {
                try {
                    val (jsonText, parsed) = extractFromPage(view, bundle, activeEngine, termId)
                    when (parsed.status) {
                        UniversalImportStatus.OK -> {
                            if (parsed.toCourses().isEmpty()) {
                                statusMessage = "识别到空课表，请确认已切换到有排课的学期或列表页。"
                                statusIsError = true
                            } else {
                                statusMessage = null
                                statusIsError = false
                                onCompleted(jsonText, activeEngine)
                            }
                        }
                        UniversalImportStatus.NEED_TERM -> {
                            if (parsed.terms.isEmpty()) {
                                statusMessage = parsed.message.ifBlank { "请选择学期后重试。" }
                                statusIsError = true
                            } else {
                                statusMessage = "请选择要导入的学期"
                                statusIsError = false
                                pendingTerms = parsed.terms
                            }
                        }
                        UniversalImportStatus.ERROR -> {
                            statusMessage = parsed.message.ifBlank {
                                "暂未识别到课表，请确认已在个人课表页或切换教务类型。"
                            }
                            statusIsError = true
                        }
                    }
                } catch (e: Exception) {
                    statusMessage = "解析失败：${e.message ?: "请重试"}"
                    statusIsError = true
                } finally {
                    isExtracting = false
                }
            }
        }

        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text(
                                text = hostTitle,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = activeEngine.displayName,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = onClose) {
                            Icon(Icons.Default.Close, contentDescription = "关闭")
                        }
                    },
                    actions = {
                        if (isLoading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp).padding(end = 4.dp),
                                strokeWidth = 2.dp
                            )
                        }
                        Box {
                            IconButton(onClick = { menuOpen = true }) {
                                Icon(Icons.Default.MoreVert, contentDescription = "网页工具菜单")
                            }
                            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                if (canGoBack) {
                                    DropdownMenuItem(
                                        text = { Text("后退") },
                                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.ArrowBack, null) },
                                        onClick = { menuOpen = false; localWebView?.goBack() }
                                    )
                                }
                                if (canGoForward) {
                                    DropdownMenuItem(
                                        text = { Text("前进") },
                                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.ArrowForward, null) },
                                        onClick = { menuOpen = false; localWebView?.goForward() }
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text("刷新页面") },
                                    leadingIcon = { Icon(Icons.Default.Refresh, null) },
                                    onClick = {
                                        menuOpen = false
                                        loadError = null
                                        val view = localWebView
                                        if (view != null) {
                                            if (view.url != null) view.reload() else view.loadUrl(currentUrl)
                                        }
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text(if (prefersDesktopUa) "切换手机版网页" else "切换电脑版网页") },
                                    leadingIcon = {
                                        Icon(
                                            if (prefersDesktopUa) Icons.Default.PhoneAndroid else Icons.Default.Computer,
                                            null
                                        )
                                    },
                                    onClick = {
                                        menuOpen = false
                                        prefersDesktopUa = !prefersDesktopUa
                                        localWebView?.let { view ->
                                            view.settings.userAgentString = if (prefersDesktopUa) DESKTOP_USER_AGENT else defaultUa
                                            view.loadUrl(view.url ?: currentUrl)
                                        }
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("修改网址…") },
                                    leadingIcon = { Icon(Icons.Default.Edit, null) },
                                    onClick = {
                                        menuOpen = false
                                        editedUrlText = localWebView?.url ?: currentUrl
                                        showUrlDialog = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("教务类型：${activeEngine.shortName}") },
                                    leadingIcon = { Icon(Icons.Default.Tune, null) },
                                    onClick = {
                                        menuOpen = false
                                        showEngineDialog = true
                                    }
                                )
                                HorizontalDivider()
                                DropdownMenuItem(
                                    text = {
                                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(
                                                "引擎：${activeEngine.displayName}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            if (maintainer.isNotBlank()) {
                                                Text(
                                                    "贡献者：$maintainer",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    },
                                    enabled = false,
                                    onClick = {}
                                )
                            }
                        }
                    }
                )
            },
            bottomBar = {
                Surface(tonalElevation = 3.dp) {
                    Column(Modifier.navigationBarsPadding()) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = activeEngine.displayName,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = hintText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (statusIsError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Button(
                                onClick = { runExtraction(termId = null) },
                                enabled = !isExtracting
                            ) {
                                if (isExtracting) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onPrimary
                                    )
                                } else {
                                    Text("导入当前课表")
                                }
                            }
                        }
                    }
                }
            }
        ) { padding ->
            Box(Modifier.padding(padding).fillMaxSize()) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { context ->
                        @SuppressLint("SetJavaScriptEnabled")
                        val view = WebView(context).apply {
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                            defaultUa = settings.userAgentString
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.allowFileAccess = false
                            settings.allowContentAccess = false
                            settings.useWideViewPort = true
                            settings.loadWithOverviewMode = true
                            settings.builtInZoomControls = true
                            settings.displayZoomControls = false
                            settings.setSupportMultipleWindows(true)
                            settings.javaScriptCanOpenWindowsAutomatically = true
                            settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                            settings.cacheMode = WebSettings.LOAD_NO_CACHE

                            webChromeClient = object : WebChromeClient() {
                                override fun onCreateWindow(
                                    view: WebView,
                                    isDialog: Boolean,
                                    isUserGesture: Boolean,
                                    resultMsg: Message?
                                ): Boolean {
                                    val transport = resultMsg?.obj as? WebView.WebViewTransport
                                    val temp = WebView(view.context).apply {
                                        webViewClient = object : WebViewClient() {
                                            override fun shouldOverrideUrlLoading(
                                                child: WebView,
                                                request: WebResourceRequest
                                            ): Boolean {
                                                val target = request.url.toString()
                                                if (target.startsWith("http://") || target.startsWith("https://")) {
                                                    view.loadUrl(target)
                                                }
                                                runCatching { child.destroy() }
                                                return true
                                            }
                                        }
                                    }
                                    transport?.webView = temp
                                    resultMsg?.sendToTarget()
                                    return true
                                }

                                override fun onJsAlert(
                                    view: WebView?,
                                    url: String?,
                                    message: String?,
                                    result: JsResult?
                                ): Boolean {
                                    result?.confirm()
                                    return true
                                }

                                override fun onJsConfirm(
                                    view: WebView?,
                                    url: String?,
                                    message: String?,
                                    result: JsResult?
                                ): Boolean {
                                    result?.confirm()
                                    return true
                                }

                                override fun onJsPrompt(
                                    view: WebView?,
                                    url: String?,
                                    message: String?,
                                    defaultValue: String?,
                                    result: JsPromptResult?
                                ): Boolean {
                                    result?.confirm(defaultValue)
                                    return true
                                }
                            }

                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(
                                    view: WebView,
                                    request: WebResourceRequest
                                ): Boolean {
                                    val scheme = request.url?.scheme?.lowercase()
                                    return scheme != "http" && scheme != "https"
                                }

                                override fun onPageStarted(
                                    view: WebView,
                                    url: String,
                                    favicon: android.graphics.Bitmap?
                                ) {
                                    isLoading = true
                                    loadError = null
                                    currentUrl = url
                                    canGoBack = view.canGoBack()
                                    canGoForward = view.canGoForward()
                                }

                                override fun onPageFinished(view: WebView, url: String) {
                                    isLoading = false
                                    currentUrl = view.url ?: url
                                    canGoBack = view.canGoBack()
                                    canGoForward = view.canGoForward()
                                }

                                override fun onReceivedError(
                                    view: WebView,
                                    request: WebResourceRequest,
                                    error: WebResourceError
                                ) {
                                    if (request.isForMainFrame) {
                                        isLoading = false
                                        loadError = error.description?.toString()?.takeIf { it.isNotBlank() } ?: "网页加载失败"
                                        canGoBack = view.canGoBack()
                                        canGoForward = view.canGoForward()
                                    }
                                }

                                override fun onReceivedSslError(
                                    view: WebView,
                                    handler: SslErrorHandler,
                                    error: SslError
                                ) {
                                    handler.cancel()
                                    isLoading = false
                                    loadError = "网站安全证书校验失败"
                                }
                            }
                        }
                        localWebView = view
                        onBindWebView(view)
                        CookieManager.getInstance().apply {
                            setAcceptCookie(true)
                            removeAllCookies {
                                WebStorage.getInstance().deleteAllData()
                                view.loadUrl(initialUrl)
                            }
                        }
                        view
                    }
                )
            }
        }

        if (showUrlDialog) {
            AlertDialog(
                onDismissRequest = { showUrlDialog = false },
                title = { Text("修改教务网址") },
                text = {
                    OutlinedTextField(
                        value = editedUrlText,
                        onValueChange = { editedUrlText = it },
                        label = { Text("网址") },
                        placeholder = { Text("https://...") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            UniversalImportCatalog.normalizePortalUrl(editedUrlText)?.let { normalized ->
                                loadError = null
                                currentUrl = normalized
                                localWebView?.loadUrl(normalized)
                            }
                            showUrlDialog = false
                        }
                    ) { Text("前往") }
                },
                dismissButton = {
                    TextButton(onClick = { showUrlDialog = false }) { Text("取消") }
                }
            )
        }

        if (showEngineDialog) {
            AlertDialog(
                onDismissRequest = { showEngineDialog = false },
                title = { Text("切换教务类型") },
                text = {
                    LazyColumn(modifier = Modifier.heightIn(max = 360.dp)) {
                        items(TimetableEngineID.entries) { engine ->
                            ListItem(
                                headlineContent = { Text(engine.displayName) },
                                trailingContent = if (engine == activeEngine) {
                                    { Icon(Icons.Default.Check, null, tint = MaterialTheme.colorScheme.primary) }
                                } else null,
                                modifier = Modifier.clickable {
                                    activeEngine = engine
                                    showEngineDialog = false
                                }
                            )
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showEngineDialog = false }) { Text("关闭") }
                }
            )
        }

        pendingTerms?.let { terms ->
            ModalBottomSheet(onDismissRequest = { pendingTerms = null }) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .padding(bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("选择要导入的学期", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                        items(terms, key = { it.id }) { term ->
                            ListItem(
                                headlineContent = { Text(term.name) },
                                trailingContent = if (term.isCurrent == true) {
                                    { Text("当前", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium) }
                                } else null,
                                modifier = Modifier.clickable {
                                    pendingTerms = null
                                    runExtraction(termId = term.id)
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}
