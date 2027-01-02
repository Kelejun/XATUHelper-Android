package com.xatune.app.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.webkit.*
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.google.gson.Gson
import com.xatune.app.model.XgYjConstants
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun XgYjWebScreen(
    title: String,
    url: String,
    localStorageSeed: Map<String, String>?,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    var web by remember { mutableStateOf<WebView?>(null) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var canGoBack by remember { mutableStateOf(false) }
    var scriptHandler by remember { mutableStateOf<ScriptHandler?>(null) }
    var fileCallback by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
    var pendingGeo by remember { mutableStateOf<Pair<String, GeolocationPermissions.Callback>?>(null) }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        fileCallback?.onReceiveValue(if (uris.isEmpty()) null else uris.toTypedArray())
        fileCallback = null
    }
    val geoPermissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        val pending = pendingGeo ?: return@rememberLauncherForActivityResult
        pendingGeo = null
        val allowed = granted.values.any { it } && isXgYjOrigin(pending.first)
        pending.second.invoke(pending.first, allowed, false)
    }

    val seedScript = remember(localStorageSeed) {
        buildLocalStorageSeedScript(localStorageSeed, url)
    }

    BackHandler(enabled = canGoBack) {
        web?.goBack()
    }

    DisposableEffect(Unit) {
        onDispose {
            fileCallback?.onReceiveValue(null)
            fileCallback = null
            pendingGeo?.let { it.second.invoke(it.first, false, false) }
            pendingGeo = null
            if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                runCatching { scriptHandler?.remove() }
            }
            scriptHandler = null
            web?.apply {
                stopLoading()
                webChromeClient = null
                webViewClient = WebViewClient()
                removeAllViews()
                destroy()
            }
            web = null
        }
    }

    Scaffold(
        topBar = {
            SmallTopAppBar(
                title = title,
                navigationIcon = {
                    IconButton(onClick = {
                        if (canGoBack) web?.goBack() else onClose()
                    }) {
                        Icon(
                            if (canGoBack) Icons.AutoMirrored.Filled.ArrowBack else Icons.Default.Close,
                            if (canGoBack) "上一页" else "关闭网页",
                            tint = MiuixTheme.colorScheme.onSurface
                        )
                    }
                },
                actions = {
                    if (canGoBack) {
                        IconButton(onClick = onClose) {
                            Icon(Icons.Default.Close, "关闭网页", tint = MiuixTheme.colorScheme.onSurface)
                        }
                    }
                    IconButton(onClick = {
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(web?.url ?: url)))
                        }.onFailure { error = "没有可打开网页的浏览器" }
                    }) {
                        Icon(Icons.AutoMirrored.Filled.OpenInNew, "在浏览器中打开", tint = MiuixTheme.colorScheme.onSurface)
                    }
                    IconButton(onClick = {
                        error = null
                        web?.reload()
                    }) {
                        Icon(Icons.Default.Refresh, "刷新网页", tint = MiuixTheme.colorScheme.onSurface)
                    }
                }
            )
        }
    ) { padding ->
        Column(Modifier.padding(padding).consumeWindowInsets(padding).imePadding().fillMaxSize()) {
            LoadingProgress(loading)
            error?.let { msg ->
                Surface(
                    color = MiuixTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(msg, modifier = Modifier.weight(1f), color = MiuixTheme.colorScheme.onErrorContainer)
                        AppTextActionButton(
                            onClick = { error = null; web?.reload() },
                            contentColor = MiuixTheme.colorScheme.onErrorContainer
                        ) {
                            Text("重试", color = MiuixTheme.colorScheme.onErrorContainer)
                        }
                    }
                }
            }
            AndroidView(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        web = this
                        com.xatune.app.platform.configureCampusWebView(this)
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.allowFileAccess = false
                        settings.allowContentAccess = true
                        settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        settings.setGeolocationEnabled(true)

                        val supportsDocStart = WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
                        if (supportsDocStart && seedScript != null) {
                            scriptHandler = WebViewCompat.addDocumentStartJavaScript(
                                this,
                                seedScript,
                                setOf(XgYjConstants.WEB_ORIGIN)
                            )
                        }

                        webChromeClient = object : WebChromeClient() {
                            override fun onGeolocationPermissionsShowPrompt(
                                origin: String,
                                callback: GeolocationPermissions.Callback
                            ) {
                                if (!isXgYjOrigin(origin)) {
                                    callback.invoke(origin, false, false)
                                    return
                                }
                                if (ContextCompat.checkSelfPermission(
                                        ctx,
                                        Manifest.permission.ACCESS_COARSE_LOCATION
                                    ) == PackageManager.PERMISSION_GRANTED
                                ) {
                                    callback.invoke(origin, true, false)
                                } else {
                                    pendingGeo?.let { it.second.invoke(it.first, false, false) }
                                    pendingGeo = origin to callback
                                    geoPermissions.launch(
                                        arrayOf(
                                            Manifest.permission.ACCESS_COARSE_LOCATION,
                                            Manifest.permission.ACCESS_FINE_LOCATION
                                        )
                                    )
                                }
                            }

                            override fun onShowFileChooser(
                                view: WebView,
                                callback: ValueCallback<Array<Uri>>,
                                params: FileChooserParams
                            ): Boolean {
                                fileCallback?.onReceiveValue(null)
                                fileCallback = callback
                                val mimeTypes = params.acceptTypes
                                    .flatMap { it.split(",") }
                                    .map { it.trim() }
                                    .filter { it.isNotBlank() }
                                    .toTypedArray()
                                    .ifEmpty { arrayOf("*/*") }
                                filePicker.launch(mimeTypes)
                                return true
                            }
                        }

                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                val target = request.url.toString()
                                if (request.url.toString().toHttpUrlOrNull() != null || target.substringBefore('#') == "about:blank") {
                                    return false
                                }
                                val scheme = request.url.scheme?.lowercase()
                                if (request.hasGesture() && scheme in setOf("tel", "mailto")) {
                                    runCatching {
                                        ctx.startActivity(Intent(Intent.ACTION_VIEW, request.url))
                                    }
                                }
                                return true
                            }

                            override fun onPageStarted(view: WebView, pageUrl: String, icon: Bitmap?) {
                                loading = true
                                error = null
                                canGoBack = view.canGoBack()
                                if (!supportsDocStart && seedScript != null && pageUrl.startsWith(XgYjConstants.WEB_ORIGIN)) {
                                    view.evaluateJavascript(seedScript, null)
                                }
                            }

                            override fun onPageFinished(view: WebView, pageUrl: String) {
                                loading = false
                                canGoBack = view.canGoBack()
                            }

                            override fun doUpdateVisitedHistory(view: WebView, pageUrl: String?, isReload: Boolean) {
                                canGoBack = view.canGoBack()
                            }

                            override fun onReceivedError(
                                view: WebView,
                                request: WebResourceRequest,
                                err: WebResourceError
                            ) {
                                if (request.isForMainFrame) {
                                    loading = false
                                    error = "网页加载失败，请检查网络后重试"
                                }
                            }

                            override fun onReceivedSslError(
                                view: WebView,
                                handler: SslErrorHandler,
                                sslError: android.net.http.SslError
                            ) {
                                handler.cancel()
                                loading = false
                                error = "网页安全连接校验失败"
                            }
                        }

                        loadUrl(url)
                    }
                }
            )
        }
    }
}

private fun isXgYjOrigin(origin: String): Boolean {
    val parsed = origin.toHttpUrlOrNull() ?: return false
    return parsed.scheme == "https" && parsed.host == "win.9xueqi.com" && parsed.port == 443
}

private fun buildLocalStorageSeedScript(seed: Map<String, String>?, targetUrl: String): String? {
    if (seed.isNullOrEmpty()) return null
    val parsed = targetUrl.toHttpUrlOrNull() ?: return null
    val portPart = if ((parsed.scheme == "https" && parsed.port == 443) || (parsed.scheme == "http" && parsed.port == 80)) {
        ""
    } else {
        ":${parsed.port}"
    }
    val origin = "${parsed.scheme}://${parsed.host}$portPart"
    val json = Gson().toJson(seed)
    return """
        (function() {
            try {
                if (location.origin !== ${JSONObject.quote(origin)}) return;
                if (sessionStorage.getItem("__xatu_seeded")) return;
                var data = $json;
                Object.keys(data).forEach(function(k) {
                    localStorage.setItem(k, data[k]);
                });
                sessionStorage.setItem("__xatu_seeded", "1");
            } catch (e) {}
        })();
    """.trimIndent()
}
