package com.xatune.app.platform

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.net.http.SslError
import android.os.Build
import android.os.Bundle
import android.os.Message
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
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
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.runtime.*
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.gson.Gson
import com.google.gson.JsonParser
import com.xatune.app.HelperApplication
import com.xatune.app.data.UniversalImportCatalog
import com.xatune.app.model.ImportedTermOption
import com.xatune.app.model.TimetableEngineID
import com.xatune.app.model.UniversalEngineBundle
import com.xatune.app.model.UniversalImportMode
import com.xatune.app.model.UniversalImportResult
import com.xatune.app.model.UniversalImportStatus
import com.xatune.app.ui.AppAlertDialog
import com.xatune.app.ui.AppDropdownMenu
import com.xatune.app.ui.AppDropdownMenuItem
import com.xatune.app.ui.AppModalBottomSheet
import com.xatune.app.ui.AppPrimaryButton
import com.xatune.app.ui.AppTextField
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
        const val EXTRA_SOURCE_PATH = "source_path"
        const val EXTRA_HAS_DEDICATED_SCRIPT = "has_dedicated_script"
        const val EXTRA_MAINTAINER = "maintainer"
        const val EXTRA_RESULT_JSON = "result_json"
        const val EXTRA_RESULT_FILE = "result_file"
        const val EXTRA_EFFECTIVE_ENGINE = "effective_engine"

        private const val BRIDGE_INTERFACE_NAME = "__XATUNE_ANDROID_UI__"
        private const val DESKTOP_USER_AGENT =
            "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.6 Safari/605.1.15"

        internal suspend fun pollExtractionResult(
            maxAttempts: Int = 150,
            pollDelayMs: Long = 120L,
            isPaused: () -> Boolean = { false },
            poll: suspend () -> String?
        ): String {
            var attempts = 0
            while (attempts < maxAttempts) {
                if (pollDelayMs > 0L) delay(pollDelayMs)
                val polled = poll()
                if (polled != null && polled != "PENDING" && polled != "MISSING") {
                    return polled
                }
                if (polled == "MISSING") {
                    throw IllegalStateException("页面已跳转或刷新，请重新点击导入。")
                }
                if (!isPaused()) {
                    attempts++
                }
            }
            throw IllegalStateException("课表识别超时，请确认已打开课表页后重试。")
        }
    }

    private data class BridgeAlertRequest(
        val requestId: String,
        val title: String,
        val content: String,
        val confirmText: String
    )

    private data class BridgeSelectionRequest(
        val requestId: String,
        val title: String,
        val items: List<String>,
        val defaultIndex: Int
    )

    private data class BridgePromptRequest(
        val requestId: String,
        val title: String,
        val tip: String,
        val defaultText: String,
        val validatorFnName: String
    )

    private class XatuneUiBridge(
        private val onMessage: (requestId: String, payloadJson: String) -> Unit
    ) {
        @JavascriptInterface
        fun postMessage(requestId: String, payloadJson: String) {
            onMessage(requestId, payloadJson)
        }
    }

    private var webView: WebView? = null
    private val gson = Gson()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
            window.decorView.isForceDarkAllowed = false
        }

        val initialUrl = UniversalImportCatalog.normalizePortalUrl(intent.getStringExtra(EXTRA_URL).orEmpty())
        if (initialUrl == null) {
            finish()
            return
        }
        val displayTitle = intent.getStringExtra(EXTRA_DISPLAY_TITLE).orEmpty().ifBlank { "教务系统导入" }
        val initialEngine = TimetableEngineID.fromWire(intent.getStringExtra(EXTRA_ENGINE))
        val sourcePath = intent.getStringExtra(EXTRA_SOURCE_PATH).orEmpty()
        val hasDedicatedScript = intent.getBooleanExtra(EXTRA_HAS_DEDICATED_SCRIPT, false) && sourcePath.isNotBlank()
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

        val themePreferences = (application as HelperApplication).themePreferences
        setContent {
            val themeConfig by themePreferences.configFlow.collectAsStateWithLifecycle()
            HelperTheme(themeConfig = themeConfig) {
                UniversalImportWebScreen(
                    initialUrl = initialUrl,
                    displayTitle = displayTitle,
                    initialEngine = initialEngine,
                    sourcePath = sourcePath,
                    hasDedicatedScript = hasDedicatedScript,
                    maintainer = maintainer,
                    bundle = bundle,
                    onBindWebView = { webView = it },
                    onClose = { finish() },
                    onCompleted = { resultJson, effectiveEngine ->
                        val data = Intent()
                        effectiveEngine?.let { data.putExtra(EXTRA_EFFECTIVE_ENGINE, it.wireId) }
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
            removeJavascriptInterface(BRIDGE_INTERFACE_NAME)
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

    private fun resolveNativeBridge(target: WebView?, requestId: String, valueJsLiteral: String) {
        val idJson = gson.toJson(requestId)
        target?.evaluateJavascript(
            "window.__XATUNE_NATIVE_RESOLVE__ && window.__XATUNE_NATIVE_RESOLVE__($idJson, $valueJsLiteral);",
            null
        )
    }

    private suspend fun validatePromptInput(target: WebView, text: String, validatorFnName: String): String? {
        val cleanFn = validatorFnName.trim()
        if (cleanFn.isEmpty()) return null
        val fnJson = gson.toJson(cleanFn)
        val textJson = gson.toJson(text)
        val script = """
            (function() {
                try {
                    const fn = (window.__xatuneValidators && window.__xatuneValidators[$fnJson]) || window[$fnJson];
                    if (typeof fn !== 'function') return '';
                    const res = fn($textJson);
                    return (typeof res === 'string' && res.trim().length > 0) ? res : '';
                } catch (_) {
                    return '';
                }
            })();
        """.trimIndent()
        return evaluateJs(target, script)?.trim()?.takeIf { it.isNotEmpty() }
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

    private suspend fun extractDedicatedFromPage(
        target: WebView,
        bundle: UniversalEngineBundle,
        sourcePath: String,
        isDialogOpen: () -> Boolean
    ): Pair<String, UniversalImportResult> {
        val scriptsBundle = UniversalImportCatalog.loadBundledScripts(this)
        val schoolScript = scriptsBundle.scripts[sourcePath]
            ?: throw IllegalStateException("未找到该校的专属适配脚本，可在右上角菜单切换通用引擎重试。")
        val token = UUID.randomUUID().toString()
        val startScript = UniversalImportCatalog.buildDedicatedAsyncExtractionScript(
            bundle = bundle,
            schoolScript = schoolScript,
            token = token
        ) ?: throw IllegalStateException("未找到专属脚本兼容垫片，请尝试切换通用引擎。")

        val started = evaluateJs(target, startScript)
        if (started != "started") {
            throw IllegalStateException("专属脚本启动失败，请确认网页已加载完成。")
        }

        val pollScript = UniversalImportCatalog.buildPollResultScript(token)
        val jsonText = pollExtractionResult(
            maxAttempts = 400,
            pollDelayMs = 120L,
            isPaused = isDialogOpen
        ) { evaluateJs(target, pollScript) }
        val parsed = gson.fromJson(jsonText, UniversalImportResult::class.java)
            ?: throw IllegalStateException("未能读取网页解析结果，请确认已打开个人课表页。")
        return jsonText to parsed
    }

    @Composable
    private fun UniversalImportWebScreen(
        initialUrl: String,
        displayTitle: String,
        initialEngine: TimetableEngineID?,
        sourcePath: String,
        hasDedicatedScript: Boolean,
        maintainer: String,
        bundle: UniversalEngineBundle?,
        onBindWebView: (WebView) -> Unit,
        onClose: () -> Unit,
        onCompleted: (String, TimetableEngineID?) -> Unit
    ) {
        val scope = rememberCoroutineScope()
        var currentUrl by remember { mutableStateOf(initialUrl) }
        var isLoading by remember { mutableStateOf(true) }
        var canGoBack by remember { mutableStateOf(false) }
        var canGoForward by remember { mutableStateOf(false) }
        var loadError by remember { mutableStateOf<String?>(null) }
        var prefersDesktopUa by remember { mutableStateOf(false) }
        var defaultUa by remember { mutableStateOf<String?>(null) }
        var activeMode by remember {
            mutableStateOf<UniversalImportMode>(
                if (hasDedicatedScript && sourcePath.isNotBlank()) {
                    UniversalImportMode.Dedicated(sourcePath)
                } else {
                    UniversalImportMode.Universal(initialEngine ?: TimetableEngineID.ZF_NEW)
                }
            )
        }

        var isExtracting by remember { mutableStateOf(false) }
        var liveToastMessage by remember { mutableStateOf<String?>(null) }
        var statusMessage by remember { mutableStateOf<String?>(null) }
        var statusIsError by remember { mutableStateOf(false) }
        var pendingTerms by remember { mutableStateOf<List<ImportedTermOption>?>(null) }
        var pendingAlert by remember { mutableStateOf<BridgeAlertRequest?>(null) }
        var pendingSelection by remember { mutableStateOf<BridgeSelectionRequest?>(null) }
        var pendingPrompt by remember { mutableStateOf<BridgePromptRequest?>(null) }

        var menuOpen by remember { mutableStateOf(false) }
        var showEngineDialog by remember { mutableStateOf(false) }
        var showUrlDialog by remember { mutableStateOf(false) }
        var editedUrlText by remember { mutableStateOf(initialUrl) }
        var localWebView by remember { mutableStateOf<WebView?>(null) }

        val hostTitle = remember(currentUrl, displayTitle) {
            runCatching { Uri.parse(currentUrl).host?.takeIf { it.isNotBlank() } }.getOrNull() ?: displayTitle
        }

        val hintText = when {
            isExtracting && !liveToastMessage.isNullOrBlank() -> liveToastMessage!!
            !statusMessage.isNullOrBlank() -> statusMessage!!
            !loadError.isNullOrBlank() -> "页面加载异常：$loadError"
            else -> "登录教务系统并打开个人课表页后点击导入"
        }

        fun handleBridgeMessage(requestId: String, payloadJson: String) {
            runOnUiThread {
                val obj = runCatching { JsonParser.parseString(payloadJson).asJsonObject }.getOrNull()
                val type = obj?.get("type")?.asString.orEmpty()
                when (type) {
                    "toast" -> {
                        val msg = obj?.get("message")?.asString.orEmpty().trim()
                        if (msg.isNotEmpty()) liveToastMessage = msg
                    }
                    "alert" -> {
                        val title = obj?.get("title")?.asString?.takeIf { it.isNotBlank() } ?: "提示"
                        val content = obj?.get("content")?.asString.orEmpty()
                        val confirmText = obj?.get("confirmText")?.asString?.takeIf { it.isNotBlank() } ?: "确定"
                        pendingAlert = BridgeAlertRequest(requestId, title, content, confirmText)
                    }
                    "singleSelection" -> {
                        val title = obj?.get("title")?.asString?.takeIf { it.isNotBlank() } ?: "请选择"
                        val items = obj?.getAsJsonArray("items")?.map { it.asString }.orEmpty()
                        val defaultIndex = obj?.get("defaultIndex")?.asInt ?: 0
                        pendingSelection = BridgeSelectionRequest(requestId, title, items, defaultIndex)
                    }
                    "prompt" -> {
                        val title = obj?.get("title")?.asString?.takeIf { it.isNotBlank() } ?: "请输入"
                        val tip = obj?.get("tip")?.asString.orEmpty()
                        val defaultText = obj?.get("defaultText")?.asString.orEmpty()
                        val validatorFnName = obj?.get("validatorFnName")?.asString.orEmpty()
                        pendingPrompt = BridgePromptRequest(requestId, title, tip, defaultText, validatorFnName)
                    }
                    else -> resolveNativeBridge(localWebView, requestId, "null")
                }
            }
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
            liveToastMessage = null
            statusMessage = "正在识别课表…"
            statusIsError = false
            scope.launch {
                try {
                    val (jsonText, parsed) = when (val mode = activeMode) {
                        is UniversalImportMode.Dedicated -> extractDedicatedFromPage(
                            target = view,
                            bundle = bundle,
                            sourcePath = mode.sourcePath,
                            isDialogOpen = { pendingAlert != null || pendingSelection != null || pendingPrompt != null }
                        )
                        is UniversalImportMode.Universal -> extractFromPage(view, bundle, mode.engine, termId)
                    }
                    when (parsed.status) {
                        UniversalImportStatus.OK -> {
                            if (parsed.toCourses().isEmpty()) {
                                statusMessage = "识别到空课表，请确认已切换到有排课的学期或列表页。"
                                statusIsError = true
                            } else {
                                statusMessage = null
                                statusIsError = false
                                val effectiveEngine = (activeMode as? UniversalImportMode.Universal)?.engine ?: initialEngine
                                onCompleted(jsonText, effectiveEngine)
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
                                "暂未识别到课表，请确认已在个人课表页或在右上角菜单切换解析方式。"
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

        val scrollBehavior = MiuixScrollBehavior()
        Scaffold(
            topBar = {
                SmallTopAppBar(
                    title = "$hostTitle · ${activeMode.displayName}",
                    navigationIcon = {
                        IconButton(onClick = onClose) {
                            Icon(Icons.Default.Close, contentDescription = "关闭", tint = MiuixTheme.colorScheme.onSurface)
                        }
                    },
                    actions = {
                        if (isLoading) {
                            Box(modifier = Modifier.padding(end = 4.dp)) {
                                CircularProgressIndicator(
                                    size = 20.dp,
                                    strokeWidth = 2.dp
                                )
                            }
                        }
                        Box {
                            IconButton(onClick = { menuOpen = true }) {
                                Icon(Icons.Default.MoreVert, contentDescription = "网页工具菜单", tint = MiuixTheme.colorScheme.onSurface)
                            }
                            AppDropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                if (canGoBack) {
                                    AppDropdownMenuItem(
                                        text = "后退",
                                        leadingIcon = {
                                            Icon(
                                                Icons.AutoMirrored.Filled.ArrowBack,
                                                null,
                                                modifier = Modifier.size(18.dp),
                                                tint = MiuixTheme.colorScheme.onSurfaceContainer
                                            )
                                        },
                                        onClick = { menuOpen = false; localWebView?.goBack() }
                                    )
                                }
                                if (canGoForward) {
                                    AppDropdownMenuItem(
                                        text = "前进",
                                        leadingIcon = {
                                            Icon(
                                                Icons.AutoMirrored.Filled.ArrowForward,
                                                null,
                                                modifier = Modifier.size(18.dp),
                                                tint = MiuixTheme.colorScheme.onSurfaceContainer
                                            )
                                        },
                                        onClick = { menuOpen = false; localWebView?.goForward() }
                                    )
                                }
                                AppDropdownMenuItem(
                                    text = "刷新页面",
                                    leadingIcon = {
                                        Icon(
                                            Icons.Default.Refresh,
                                            null,
                                            modifier = Modifier.size(18.dp),
                                            tint = MiuixTheme.colorScheme.onSurfaceContainer
                                        )
                                    },
                                    onClick = {
                                        menuOpen = false
                                        loadError = null
                                        val view = localWebView
                                        if (view != null) {
                                            if (view.url != null) view.reload() else view.loadUrl(currentUrl)
                                        }
                                    }
                                )
                                AppDropdownMenuItem(
                                    text = if (prefersDesktopUa) "切换手机版网页" else "切换电脑版网页",
                                    leadingIcon = {
                                        Icon(
                                            if (prefersDesktopUa) Icons.Default.PhoneAndroid else Icons.Default.Computer,
                                            null,
                                            modifier = Modifier.size(18.dp),
                                            tint = MiuixTheme.colorScheme.onSurfaceContainer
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
                                AppDropdownMenuItem(
                                    text = "修改网址…",
                                    leadingIcon = {
                                        Icon(
                                            Icons.Default.Edit,
                                            null,
                                            modifier = Modifier.size(18.dp),
                                            tint = MiuixTheme.colorScheme.onSurfaceContainer
                                        )
                                    },
                                    onClick = {
                                        menuOpen = false
                                        editedUrlText = localWebView?.url ?: currentUrl
                                        showUrlDialog = true
                                    }
                                )
                                AppDropdownMenuItem(
                                    text = "解析方式：${activeMode.shortName}",
                                    leadingIcon = {
                                        Icon(
                                            Icons.Default.Tune,
                                            null,
                                            modifier = Modifier.size(18.dp),
                                            tint = MiuixTheme.colorScheme.onSurfaceContainer
                                        )
                                    },
                                    onClick = {
                                        menuOpen = false
                                        showEngineDialog = true
                                    }
                                )
                                HorizontalDivider(color = MiuixTheme.colorScheme.dividerLine)
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        "方式：${activeMode.displayName}",
                                        style = MiuixTheme.textStyles.footnote1,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                    )
                                    if (maintainer.isNotBlank()) {
                                        Text(
                                            "贡献者：$maintainer",
                                            style = MiuixTheme.textStyles.footnote1,
                                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                        )
                                    }
                                }
                            }
                        }
                    },
                    scrollBehavior = scrollBehavior
                )
            },
            bottomBar = {
                Surface(color = MiuixTheme.colorScheme.surface) {
                    Column(Modifier.navigationBarsPadding()) {
                        HorizontalDivider(color = MiuixTheme.colorScheme.dividerLine.copy(alpha = 0.5f))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = activeMode.displayName,
                                    style = MiuixTheme.textStyles.footnote2,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                )
                                Text(
                                    text = hintText,
                                    style = MiuixTheme.textStyles.footnote1,
                                    color = if (statusIsError) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            AppPrimaryButton(
                                onClick = { runExtraction(termId = null) },
                                enabled = !isExtracting
                            ) {
                                if (isExtracting) {
                                    CircularProgressIndicator(
                                        size = 16.dp,
                                        strokeWidth = 2.dp,
                                        colors = ProgressIndicatorDefaults.progressIndicatorColors(
                                            foregroundColor = MiuixTheme.colorScheme.onPrimary
                                        )
                                    )
                                } else {
                                    Text("导入当前课表", color = MiuixTheme.colorScheme.onPrimary, fontWeight = FontWeight.SemiBold)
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
                            addJavascriptInterface(
                                XatuneUiBridge(::handleBridgeMessage),
                                BRIDGE_INTERFACE_NAME
                            )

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
            AppAlertDialog(
                onDismissRequest = { showUrlDialog = false },
                title = "修改教务网址",
                confirmText = "前往",
                onConfirm = {
                    UniversalImportCatalog.normalizePortalUrl(editedUrlText)?.let { normalized ->
                        loadError = null
                        currentUrl = normalized
                        localWebView?.loadUrl(normalized)
                    }
                    showUrlDialog = false
                },
                dismissText = "取消"
            ) {
                AppTextField(
                    value = editedUrlText,
                    onValueChange = { editedUrlText = it },
                    label = "网址",
                    placeholder = "https://...",
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        if (showEngineDialog) {
            AppAlertDialog(
                onDismissRequest = { showEngineDialog = false },
                title = "切换解析方式",
                dismissText = "关闭",
                onDismissButton = { showEngineDialog = false }
            ) {
                LazyColumn(modifier = Modifier.heightIn(max = 380.dp)) {
                    if (hasDedicatedScript && sourcePath.isNotBlank()) {
                        item {
                            val dedicatedMode = UniversalImportMode.Dedicated(sourcePath)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        activeMode = dedicatedMode
                                        showEngineDialog = false
                                    }
                                    .padding(horizontal = 4.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Text(
                                    "本校专属适配（推荐）",
                                    style = MiuixTheme.textStyles.body1,
                                    color = if (activeMode == dedicatedMode) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface,
                                    fontWeight = if (activeMode == dedicatedMode) FontWeight.SemiBold else FontWeight.Normal,
                                    modifier = Modifier.weight(1f)
                                )
                                if (activeMode == dedicatedMode) {
                                    Icon(Icons.Default.Check, null, tint = MiuixTheme.colorScheme.primary)
                                }
                            }
                            HorizontalDivider(color = MiuixTheme.colorScheme.dividerLine)
                        }
                    }
                    items(TimetableEngineID.entries) { engine ->
                        val universalMode = UniversalImportMode.Universal(engine)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    activeMode = universalMode
                                    showEngineDialog = false
                                }
                                .padding(horizontal = 4.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                engine.displayName,
                                style = MiuixTheme.textStyles.body1,
                                color = if (activeMode == universalMode) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface,
                                fontWeight = if (activeMode == universalMode) FontWeight.SemiBold else FontWeight.Normal,
                                modifier = Modifier.weight(1f)
                            )
                            if (activeMode == universalMode) {
                                Icon(Icons.Default.Check, null, tint = MiuixTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }
        }

        pendingAlert?.let { req ->
            AppAlertDialog(
                onDismissRequest = {
                    pendingAlert = null
                    resolveNativeBridge(localWebView, req.requestId, "false")
                },
                title = req.title,
                summary = req.content,
                confirmText = req.confirmText,
                onConfirm = {
                    pendingAlert = null
                    resolveNativeBridge(localWebView, req.requestId, "true")
                },
                dismissText = "取消",
                onDismissButton = {
                    pendingAlert = null
                    resolveNativeBridge(localWebView, req.requestId, "false")
                }
            )
        }

        pendingSelection?.let { req ->
            AppModalBottomSheet(
                onDismissRequest = {
                    pendingSelection = null
                    resolveNativeBridge(localWebView, req.requestId, "null")
                }
            ) { dismiss ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .padding(bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(req.title, style = MiuixTheme.textStyles.title4, fontWeight = FontWeight.SemiBold, color = MiuixTheme.colorScheme.onSurface)
                    LazyColumn(modifier = Modifier.heightIn(max = 360.dp)) {
                        itemsIndexed(req.items) { index, item ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        pendingSelection = null
                                        dismiss()
                                        resolveNativeBridge(localWebView, req.requestId, index.toString())
                                    }
                                    .padding(horizontal = 4.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Text(
                                    item,
                                    style = MiuixTheme.textStyles.body1,
                                    color = if (index == req.defaultIndex) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface,
                                    fontWeight = if (index == req.defaultIndex) FontWeight.SemiBold else FontWeight.Normal,
                                    modifier = Modifier.weight(1f)
                                )
                                if (index == req.defaultIndex) {
                                    Icon(Icons.Default.Check, null, tint = MiuixTheme.colorScheme.primary)
                                }
                            }
                        }
                    }
                }
            }
        }

        pendingPrompt?.let { req ->
            var inputText by remember(req.requestId) { mutableStateOf(req.defaultText) }
            var promptError by remember(req.requestId) { mutableStateOf<String?>(null) }
            var validating by remember(req.requestId) { mutableStateOf(false) }

            AppAlertDialog(
                onDismissRequest = {
                    pendingPrompt = null
                    resolveNativeBridge(localWebView, req.requestId, "null")
                },
                title = req.title,
                summary = req.tip.takeIf { it.isNotBlank() },
                confirmText = "确定",
                confirmEnabled = !validating,
                onConfirm = {
                    val view = localWebView
                    val candidate = inputText
                    if (view == null || req.validatorFnName.isBlank()) {
                        pendingPrompt = null
                        resolveNativeBridge(view, req.requestId, gson.toJson(candidate))
                    } else {
                        validating = true
                        scope.launch {
                            val err = validatePromptInput(view, candidate, req.validatorFnName)
                            validating = false
                            if (err != null) {
                                promptError = err
                            } else {
                                pendingPrompt = null
                                resolveNativeBridge(view, req.requestId, gson.toJson(candidate))
                            }
                        }
                    }
                },
                dismissText = "取消",
                onDismissButton = {
                    pendingPrompt = null
                    resolveNativeBridge(localWebView, req.requestId, "null")
                }
            ) {
                AppTextField(
                    value = inputText,
                    onValueChange = {
                        inputText = it
                        promptError = null
                    },
                    supportingText = promptError,
                    singleLine = true,
                    isError = !promptError.isNullOrBlank(),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        pendingTerms?.let { terms ->
            AppModalBottomSheet(onDismissRequest = { pendingTerms = null }) { dismiss ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .padding(bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("选择要导入的学期", style = MiuixTheme.textStyles.title4, fontWeight = FontWeight.SemiBold, color = MiuixTheme.colorScheme.onSurface)
                    LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                        items(terms, key = { it.id }) { term ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        pendingTerms = null
                                        dismiss()
                                        runExtraction(termId = term.id)
                                    }
                                    .padding(horizontal = 4.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Text(
                                    term.name,
                                    style = MiuixTheme.textStyles.body1,
                                    color = if (term.isCurrent == true) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface,
                                    fontWeight = if (term.isCurrent == true) FontWeight.SemiBold else FontWeight.Normal,
                                    modifier = Modifier.weight(1f)
                                )
                                if (term.isCurrent == true) {
                                    Text("当前", color = MiuixTheme.colorScheme.primary, style = MiuixTheme.textStyles.footnote1)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
