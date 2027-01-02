package com.xatune.app.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.xatune.app.data.CampusNoticeService
import com.xatune.app.model.CampusNoticeBlock
import com.xatune.app.model.CampusNoticeDetail
import com.xatune.app.model.CampusNoticeItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.Locale
import java.util.concurrent.TimeUnit

private val noticeImageClient by lazy {
    OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()
}

@Composable
fun CampusNoticeDetailScreen(
    service: CampusNoticeService,
    item: CampusNoticeItem,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var detail by remember(item.id) { mutableStateOf<CampusNoticeDetail?>(null) }
    var isLoading by remember(item.id) { mutableStateOf(true) }
    var errorMessage by remember(item.id) { mutableStateOf<String?>(null) }
    var showsOriginalWeb by remember(item.id) { mutableStateOf(false) }

    fun load(forceRefresh: Boolean = false) {
        scope.launch {
            isLoading = true
            errorMessage = null
            runCatching { service.loadDetail(item, forceRefresh = forceRefresh) }
                .onSuccess { detail = it }
                .onFailure { err ->
                    errorMessage = "正文解析失败（${err.message ?: "网络异常"}），可直接查看原文。"
                }
            isLoading = false
        }
    }

    if (showsOriginalWeb) {
        CampusNoticeWebScreen(
            title = item.sourceShortName,
            url = item.urlString,
            onClose = { showsOriginalWeb = false }
        )
        return
    }

    BackHandler { onBack() }

    LaunchedEffect(item.id) {
        service.markRead(item.id)
        load()
    }

    Scaffold(
        topBar = {
            SmallTopAppBar(
                title = item.sourceShortName,
                navigationIcon = {
                    AppBackIconButton(onClick = onBack)
                },
                actions = {
                    IconButton(onClick = {
                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_SUBJECT, item.title)
                            putExtra(Intent.EXTRA_TEXT, "${item.title}\n${item.urlString}")
                        }
                        runCatching {
                            context.startActivity(Intent.createChooser(shareIntent, "分享通知"))
                        }
                    }) {
                        Icon(
                            Icons.Default.Share,
                            contentDescription = "分享",
                            tint = MiuixTheme.colorScheme.onSurface
                        )
                    }
                    AppTextActionButton(onClick = { showsOriginalWeb = true }) {
                        Text("原文", color = MiuixTheme.colorScheme.primary)
                    }
                }
            )
        }
    ) { padding ->
        ResponsiveWidthBox(
            modifier = Modifier
                .padding(padding)
                .consumeWindowInsets(padding)
                .fillMaxSize()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                NoticeDetailHeader(item)

                HorizontalDivider(color = MiuixTheme.colorScheme.dividerLine.copy(alpha = 0.6f))

                when {
                    isLoading -> {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 36.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CircularProgressIndicator(size = 20.dp, strokeWidth = 2.dp)
                            Text(
                                text = "正在解析正文…",
                                style = MiuixTheme.textStyles.body2,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                            )
                        }
                    }

                    errorMessage != null -> {
                        NoticeFallbackCard(
                            message = errorMessage.orEmpty(),
                            onRetry = { load(forceRefresh = true) },
                            onOpenOriginal = { showsOriginalWeb = true }
                        )
                    }

                    detail?.isAccessRestricted == true -> {
                        NoticeFallbackCard(
                            title = "暂时无法查看此页面",
                            message = "该通知可能需要连接校园网后才能查看；如果您当前已连接校园网，则说明该页面确实无访问权限。",
                            onRetry = { load(forceRefresh = true) },
                            onOpenOriginal = { showsOriginalWeb = true }
                        )
                    }

                    detail != null && detail!!.blocks.isEmpty() -> {
                        NoticeFallbackCard(
                            message = "这篇通知暂无可提取的纯文本内容，可以直接查看原文。",
                            onOpenOriginal = { showsOriginalWeb = true }
                        )
                    }

                    detail != null -> {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            detail!!.blocks.forEach { block ->
                                NoticeBlockView(
                                    block = block,
                                    onOpenAttachment = { url ->
                                        runCatching {
                                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                        }
                                    }
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun NoticeDetailHeader(item: CampusNoticeItem) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SelectionContainer {
            Text(
                text = item.title,
                style = MiuixTheme.textStyles.title4,
                fontWeight = FontWeight.Bold,
                color = MiuixTheme.colorScheme.onSurface
            )
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            StatusPill(
                text = item.sourceName,
                color = rememberHarmonizedSemantic(CampusSemanticColors.notices(isSystemInDarkTheme()))
            )
            Text(
                text = item.publishedDate,
                style = MiuixTheme.textStyles.footnote1,
                fontFamily = FontFamily.Monospace,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
            )
        }
    }
}

@Composable
private fun NoticeBlockView(
    block: CampusNoticeBlock,
    onOpenAttachment: (String) -> Unit
) {
    when (block) {
        is CampusNoticeBlock.Paragraph -> {
            SelectionContainer {
                Text(
                    text = block.text,
                    style = MiuixTheme.textStyles.body1,
                    lineHeight = 26.sp,
                    color = MiuixTheme.colorScheme.onSurface,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        is CampusNoticeBlock.Image -> {
            NoticeRemoteImage(urlString = block.urlString, alt = block.alt)
        }

        is CampusNoticeBlock.Table -> {
            NoticeTableView(rows = block.rows)
        }

        is CampusNoticeBlock.Attachment -> {
            NoticeAttachmentCard(
                title = block.title,
                fileExtension = block.fileExtension,
                onClick = { onOpenAttachment(block.urlString) }
            )
        }
    }
}

@Composable
private fun NoticeRemoteImage(urlString: String, alt: String?) {
    var bitmap by remember(urlString) { mutableStateOf<ImageBitmap?>(null) }
    var loading by remember(urlString) { mutableStateOf(true) }

    LaunchedEffect(urlString) {
        loading = true
        bitmap = withContext(Dispatchers.IO) {
            runCatching {
                noticeImageClient.newCall(Request.Builder().url(urlString).build()).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val bytes = resp.body?.bytes() ?: return@use null
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                }
            }.getOrNull()
        }
        loading = false
    }

    when {
        loading -> {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 20.dp),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(size = 22.dp, strokeWidth = 2.dp)
            }
        }

        bitmap != null -> {
            val img = bitmap!!
            val aspectRatio = (img.width.toFloat() / img.height.coerceAtLeast(1).toFloat())
                .coerceIn(0.3f, 4.0f)
            Image(
                bitmap = img,
                contentDescription = alt,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(aspectRatio)
                    .clip(RoundedCornerShape(12.dp))
            )
        }
    }
}

@Composable
private fun NoticeTableView(rows: List<List<String>>) {
    val colCount = rows.maxOfOrNull { it.size } ?: 1
    val colWidths = remember(rows, colCount) { computeTableColumnWidths(rows, colCount) }
    val borderColor = MiuixTheme.colorScheme.dividerLine.copy(alpha = 0.6f)
    val headerBg = MiuixTheme.colorScheme.surfaceContainerHighest
    val bodyBg = MiuixTheme.colorScheme.surfaceContainer

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
    ) {
        Column(
            modifier = Modifier
                .clip(RoundedCornerShape(12.dp))
                .border(0.5.dp, borderColor, RoundedCornerShape(12.dp))
        ) {
            rows.forEachIndexed { rowIndex, row ->
                Row(
                    modifier = Modifier
                        .height(IntrinsicSize.Min)
                        .background(if (rowIndex == 0) headerBg else bodyBg)
                ) {
                    for (colIndex in 0 until colCount) {
                        val cellText = row.getOrElse(colIndex) { "" }
                        Box(
                            modifier = Modifier
                                .width(colWidths[colIndex])
                                .fillMaxHeight()
                                .border(0.5.dp, borderColor.copy(alpha = 0.5f))
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            contentAlignment = Alignment.TopStart
                        ) {
                            SelectionContainer {
                                Text(
                                    text = cellText,
                                    style = MiuixTheme.textStyles.footnote1,
                                    fontWeight = if (rowIndex == 0) FontWeight.SemiBold else FontWeight.Normal,
                                    color = MiuixTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun computeTableColumnWidths(rows: List<List<String>>, colCount: Int): List<Dp> =
    List(colCount) { colIndex ->
        var maxWidthDp = 64f
        for (row in rows) {
            val text = row.getOrElse(colIndex) { "" }
            val longestLine = text.lineSequence().maxOfOrNull { estimateTextWidthDp(it) } ?: 0f
            val candidate = longestLine + 24f
            if (candidate > maxWidthDp) {
                maxWidthDp = candidate
            }
        }
        maxWidthDp.coerceIn(64f, 220f).dp
    }

private fun estimateTextWidthDp(text: String): Float {
    var width = 0f
    for (ch in text) {
        width += if (ch.code > 0x7F) 13.5f else 7.8f
    }
    return width
}

@Composable
private fun NoticeAttachmentCard(
    title: String,
    fileExtension: String?,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(12.dp)
    Surface(
        shape = shape,
        color = MiuixTheme.colorScheme.surfaceContainer,
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val noticeTint = rememberHarmonizedSemantic(CampusSemanticColors.notices(isSystemInDarkTheme()))
            SemanticIconBadge(
                icon = attachmentIcon(fileExtension),
                tint = noticeTint,
                size = 36.dp,
                iconSize = 20.dp,
                cornerRadius = 8.dp,
                harmonize = false
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = title,
                    style = MiuixTheme.textStyles.body2,
                    fontWeight = FontWeight.Medium,
                    color = MiuixTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = fileExtension?.let { "${it.uppercase(Locale.ROOT)} 附件 · 点击打开或下载" }
                        ?: "附件 · 点击打开或下载",
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                )
            }
            Icon(
                imageVector = Icons.Default.Download,
                contentDescription = "下载",
                tint = MiuixTheme.colorScheme.onSurfaceVariantSummary
            )
        }
    }
}

private fun attachmentIcon(ext: String?): ImageVector = when (ext?.lowercase(Locale.ROOT)) {
    "pdf" -> Icons.Default.PictureAsPdf
    "xls", "xlsx", "csv" -> Icons.Default.TableChart
    "zip", "rar", "7z" -> Icons.Default.FolderZip
    else -> Icons.Default.AttachFile
}

@Composable
private fun NoticeFallbackCard(
    message: String,
    title: String? = null,
    onRetry: (() -> Unit)? = null,
    onOpenOriginal: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MiuixTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (!title.isNullOrBlank()) {
                Text(
                    text = title,
                    style = MiuixTheme.textStyles.subtitle,
                    fontWeight = FontWeight.SemiBold,
                    color = MiuixTheme.colorScheme.onSurface
                )
            }
            Text(
                text = message,
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (onRetry != null) {
                    AppOutlinedButton(
                        onClick = onRetry,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("重试", color = MiuixTheme.colorScheme.onSurface)
                    }
                }
                AppPrimaryButton(
                    onClick = onOpenOriginal,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        Icons.Default.Language,
                        contentDescription = null,
                        tint = MiuixTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("查看原文", color = MiuixTheme.colorScheme.onPrimary)
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun CampusNoticeWebScreen(
    title: String,
    url: String,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    var web by remember { mutableStateOf<WebView?>(null) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var canGoBack by remember { mutableStateOf(false) }

    BackHandler {
        if (canGoBack) web?.goBack() else onClose()
    }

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
                    IconButton(onClick = { if (canGoBack) web?.goBack() else onClose() }) {
                        Icon(
                            imageVector = if (canGoBack) Icons.AutoMirrored.Filled.ArrowBack else Icons.Default.Close,
                            contentDescription = "关闭",
                            tint = MiuixTheme.colorScheme.onSurface
                        )
                    }
                },
                actions = {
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
                    IconButton(onClick = {
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(web?.url ?: url)))
                        }
                    }) {
                        Icon(
                            Icons.Default.OpenInBrowser,
                            contentDescription = "在浏览器打开",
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
                .fillMaxSize()
        ) {
            if (loading) {
                LinearProgressIndicator(progress = null, modifier = Modifier.fillMaxWidth())
            }
            if (error != null) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(error.orEmpty(), color = MiuixTheme.colorScheme.error)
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
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.useWideViewPort = true
                            settings.loadWithOverviewMode = true
                            settings.builtInZoomControls = true
                            settings.displayZoomControls = false
                            settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                            setDownloadListener { downloadUrl, _, _, _, _ ->
                                runCatching {
                                    ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(downloadUrl)))
                                }
                            }
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(
                                    view: WebView?,
                                    request: WebResourceRequest?
                                ): Boolean {
                                    val target = request?.url ?: return false
                                    if (target.scheme in setOf("http", "https")) return false
                                    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, target)) }
                                    return true
                                }

                                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                    loading = true
                                    error = null
                                }

                                override fun onPageFinished(view: WebView?, url: String?) {
                                    loading = false
                                    canGoBack = view?.canGoBack() == true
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
