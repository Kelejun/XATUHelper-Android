package com.xatune.app.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.webkit.*
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun LibraryWebScreen(
    title: String,
    url: String,
    onClose: () -> Unit
) {
    var web by remember { mutableStateOf<WebView?>(null) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var canGoBack by remember { mutableStateOf(false) }

    BackHandler(enabled = canGoBack) { web?.goBack() }

    DisposableEffect(Unit) {
        onDispose {
            web?.stopLoading()
            web?.destroy()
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
                            imageVector = if (canGoBack) Icons.AutoMirrored.Filled.ArrowBack else Icons.Default.Close,
                            contentDescription = if (canGoBack) "返回上一页" else "关闭网页",
                            tint = MiuixTheme.colorScheme.onSurface
                        )
                    }
                },
                actions = {
                    if (canGoBack) {
                        IconButton(onClick = onClose) {
                            Icon(
                                Icons.Default.Close,
                                contentDescription = "关闭网页",
                                tint = MiuixTheme.colorScheme.onSurface
                            )
                        }
                    }
                    IconButton(onClick = {
                        error = null
                        loading = true
                        web?.reload()
                    }) {
                        Icon(
                            Icons.Default.Refresh,
                            contentDescription = "刷新",
                            tint = MiuixTheme.colorScheme.onSurface
                        )
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .consumeWindowInsets(padding)
                .imePadding()
                .fillMaxSize()
        ) {
            if (loading) {
                LinearProgressIndicator(
                    progress = null,
                    modifier = Modifier.fillMaxWidth(),
                    height = 4.dp
                )
            }
            if (error != null) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(error ?: "加载失败", color = MiuixTheme.colorScheme.error)
                        Spacer(modifier = Modifier.height(12.dp))
                        AppPrimaryButton(onClick = {
                            error = null
                            loading = true
                            web?.loadUrl(url)
                        }) {
                            Text("重试", color = MiuixTheme.colorScheme.onPrimary)
                        }
                    }
                }
            } else {
                AndroidView(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clipToBounds(),
                    factory = { ctx ->
                        WebView(ctx).apply {
                            CookieManager.getInstance().setAcceptCookie(true)
                            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                            com.xatune.app.platform.configureCampusWebView(this)
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                                    val target = request?.url ?: return false
                                    if (target.scheme in setOf("http", "https")) return false
                                    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, target)) }
                                    return true
                                }

                                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                    loading = true
                                    error = null
                                    canGoBack = view?.canGoBack() == true
                                }

                                override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                                    canGoBack = view?.canGoBack() == true
                                }

                                override fun onPageFinished(view: WebView?, url: String?) {
                                    loading = false
                                    canGoBack = view?.canGoBack() == true
                                    runCatching { CookieManager.getInstance().flush() }
                                    val currentUrl = url.orEmpty()
                                    if (view != null && currentUrl.contains("/reader/eCard", ignoreCase = true)) {
                                        val fixECardJs = """
                                            (function() {
                                                function adjust() {
                                                    var body = document.body;
                                                    var docEl = document.documentElement;
                                                    if (!body || !docEl) return;
                                                    docEl.style.height = 'auto';
                                                    body.style.height = 'auto';
                                                    body.style.minHeight = '100%';
                                                    body.style.overflowY = 'auto';
                                                    window.scrollTo(0, 0);
                                                    var targets = document.querySelectorAll('canvas, img');
                                                    var minTop = Infinity;
                                                    for (var i = 0; i < targets.length; i++) {
                                                        var r = targets[i].getBoundingClientRect();
                                                        if (r.width >= 90 && r.height >= 90) {
                                                            if (r.top < minTop) minTop = r.top;
                                                        }
                                                    }
                                                    if (minTop < 24) {
                                                        var curPad = parseFloat(getComputedStyle(body).paddingTop) || 0;
                                                        body.style.paddingTop = (curPad + (24 - minTop)) + 'px';
                                                        window.scrollTo(0, 0);
                                                    }
                                                }
                                                adjust();
                                                setTimeout(adjust, 300);
                                                setTimeout(adjust, 800);
                                            })();
                                        """.trimIndent()
                                        view.evaluateJavascript(fixECardJs, null)
                                    }
                                }

                                override fun onReceivedError(
                                    view: WebView?,
                                    request: WebResourceRequest?,
                                    err: WebResourceError?
                                ) {
                                    if (request?.isForMainFrame == true) {
                                        loading = false
                                        error = err?.description?.toString() ?: "页面加载失败"
                                    }
                                }
                            }
                            web = this
                            loadUrl(url)
                        }
                    }
                )
            }
        }
    }
}
