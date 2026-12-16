package com.xatune.app.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Message
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.xatune.app.data.ChaoxingCookieHelper
import com.xatune.app.data.ChaoxingUiState
import com.xatune.app.model.ChaoxingCourseProgress
import com.xatune.app.model.ChaoxingURLs
import com.xatune.app.model.SchoolZone
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.format.DateTimeFormatter

private fun formatChaoxingSyncTime(millis: Long): String =
    Instant.ofEpochMilli(millis).atZone(SchoolZone).format(DateTimeFormatter.ofPattern("M月d日 HH:mm"))

private fun upgradeChaoxingHttpUrl(url: String): String? {
    if (!url.startsWith("http://", ignoreCase = true)) return null
    val host = runCatching { Uri.parse(url).host?.lowercase() }.getOrNull() ?: return null
    if (host == "chaoxing.com" || host.endsWith(".chaoxing.com")) {
        return "https://" + url.substring("http://".length)
    }
    return null
}

private fun clearChaoxingCookiesFromManager() {
    val manager = CookieManager.getInstance()
    val targets = ChaoxingCookieHelper.cookieProbeUrls
    val expiredSuffix = "Expires=Thu, 01 Jan 1970 00:00:00 GMT; Path=/"
    for (url in targets) {
        val raw = manager.getCookie(url).orEmpty()
        if (raw.isBlank()) continue
        for (part in raw.split(';')) {
            val name = part.trim().substringBefore('=').trim()
            if (name.isEmpty()) continue
            manager.setCookie(url, "$name=; $expiredSuffix")
            manager.setCookie("https://chaoxing.com/", "$name=; Domain=.chaoxing.com; $expiredSuffix")
        }
    }
    manager.flush()
}

private fun injectChaoxingCookiesIntoManager(cookieHeader: String) {
    val manager = CookieManager.getInstance()
    manager.setAcceptCookie(true)
    val entries = ChaoxingCookieHelper.cookieEntriesForWebView(cookieHeader)
    for (entry in entries) {
        manager.setCookie("https://chaoxing.com/", entry)
        manager.setCookie(ChaoxingURLs.REFERER_API, entry)
        manager.setCookie(ChaoxingURLs.REFERER_COURSE, entry)
        manager.setCookie(ChaoxingURLs.REFERER_MOBILE, entry)
    }
    manager.flush()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChaoxingSyncScreen(
    model: HelperViewModel,
    onBack: () -> Unit,
    onOpenWebUrl: (String, String) -> Unit
) {
    val chaoxing by model.chaoxingState.collectAsStateWithLifecycle()
    val snapshot = chaoxing.snapshot
    var showLoginSheet by rememberSaveable { mutableStateOf(false) }
    var showCourseSelection by rememberSaveable { mutableStateOf(false) }
    var showDisconnectConfirm by remember { mutableStateOf(false) }
    var showClearedCourses by rememberSaveable { mutableStateOf(false) }
    val expandedCourseIds = remember { mutableStateMapOf<String, Boolean>() }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    val pendingCourses = remember(snapshot.courses) {
        snapshot.courses.filter { it.pendingTaskPoints > 0 }
            .sortedWith(compareByDescending<ChaoxingCourseProgress> { it.pendingTaskPoints }.thenBy { it.courseName })
    }
    val clearedCourses = remember(snapshot.courses) {
        snapshot.courses.filter { it.pendingTaskPoints <= 0 }
            .sortedBy { it.courseName }
    }
    val totalPendingPoints = remember(pendingCourses) { pendingCourses.sumOf { it.pendingTaskPoints } }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(
                title = { Text("学习通同步", fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
                    }
                },
                scrollBehavior = scrollBehavior
            )
        }
    ) { padding ->
        ResponsiveWidthBox(modifier = Modifier.padding(padding).fillMaxSize()) {
            LazyColumn(
                modifier = Modifier.fillMaxSize().testTag("chaoxingSyncScreen"),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                item {
                    val statusColor = when {
                        chaoxing.authExpired -> MaterialTheme.colorScheme.errorContainer
                        chaoxing.isConnected -> MaterialTheme.colorScheme.primaryContainer
                        else -> MaterialTheme.colorScheme.surfaceContainerHigh
                    }
                    val onStatusColor = when {
                        chaoxing.authExpired -> MaterialTheme.colorScheme.onErrorContainer
                        chaoxing.isConnected -> MaterialTheme.colorScheme.onPrimaryContainer
                        else -> MaterialTheme.colorScheme.onSurface
                    }
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(24.dp),
                        colors = CardDefaults.cardColors(containerColor = statusColor, contentColor = onStatusColor)
                    ) {
                        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Icon(
                                    imageVector = when {
                                        chaoxing.authExpired -> Icons.Default.CloudOff
                                        chaoxing.isConnected -> Icons.Default.CloudDone
                                        else -> Icons.Default.CloudQueue
                                    },
                                    contentDescription = null,
                                    modifier = Modifier.size(28.dp)
                                )
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        when {
                                            chaoxing.authExpired -> "学习通登录态已失效"
                                            chaoxing.isConnected -> "已连接学习通"
                                            else -> "未连接学习通"
                                        },
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    val subtitle = buildList {
                                        snapshot.accountHint?.takeIf { it.isNotBlank() }?.let { add("UID $it") }
                                        snapshot.syncedAtMillis?.let { add("上次同步 ${formatChaoxingSyncTime(it)}") }
                                    }.joinToString(" · ").ifEmpty {
                                        if (chaoxing.isConnected) "登录成功后将自动同步作业、分组任务、主题讨论、线上考试与课程任务点"
                                        else "登录学习通后自动抓取作业、分组任务、主题讨论、线上考试与未完成任务点"
                                    }
                                    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = onStatusColor.copy(alpha = 0.85f))
                                }
                            }
                            if (chaoxing.isSyncing) {
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                chaoxing.progressText?.let { msg ->
                                    Text(msg, style = MaterialTheme.typography.labelMedium)
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                if (chaoxing.isConnected) {
                                    Button(
                                        onClick = { model.syncChaoxing(force = true) },
                                        enabled = !chaoxing.isSyncing,
                                        modifier = Modifier.weight(1f).testTag("chaoxingSyncNow")
                                    ) {
                                        Text("立即同步")
                                    }
                                    OutlinedButton(
                                        onClick = { showLoginSheet = true },
                                        enabled = !chaoxing.isSyncing
                                    ) {
                                        Text("重新登录")
                                    }
                                } else {
                                    Button(
                                        onClick = { showLoginSheet = true },
                                        enabled = !chaoxing.isSyncing,
                                        modifier = Modifier.fillMaxWidth().testTag("chaoxingLoginButton")
                                    ) {
                                        Text(if (chaoxing.authExpired) "重新登录学习通" else "登录学习通")
                                    }
                                }
                            }
                            if (chaoxing.isConnected) {
                                TextButton(
                                    onClick = { showDisconnectConfirm = true },
                                    enabled = !chaoxing.isSyncing,
                                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                    modifier = Modifier.align(Alignment.End)
                                ) {
                                    Text("退出学习通")
                                }
                            }
                        }
                    }
                }

                chaoxing.error?.takeIf { it.isNotBlank() }?.let { err ->
                    item {
                        Card(
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(14.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.Warning, null, tint = MaterialTheme.colorScheme.error)
                                Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer)
                            }
                        }
                    }
                }

                if (chaoxing.isConnected && snapshot.courses.isNotEmpty()) {
                    item {
                        val reasons = remember(snapshot) { model.chaoxingCourseSyncReasons() }
                        val enabledCount = remember(reasons) { reasons.values.count { it.shouldFetch } }
                        GroupedSection(title = "同步课程范围") {
                            item { shape ->
                                Surface(
                                    onClick = { showCourseSelection = true },
                                    shape = shape,
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    modifier = Modifier.fillMaxWidth().testTag("chaoxingManageCourses")
                                ) {
                                    Row(
                                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text("管理同步课程", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                                            Text(
                                                "已开启 $enabledCount / ${snapshot.courses.size} 门 · 默认仅同步本学期及活跃课程",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Icon(
                                            Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (snapshot.warnings.isNotEmpty()) {
                    item {
                        GroupedSection(title = "部分课程同步提示") {
                            snapshot.warnings.forEach { warning ->
                                item { shape ->
                                    Surface(shape = shape, color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
                                        Text(
                                            warning,
                                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (pendingCourses.isNotEmpty()) {
                    item {
                        GroupedSection(title = "待完成任务点 · 共 $totalPendingPoints 个") {
                            pendingCourses.forEach { course ->
                                item { shape ->
                                    val expanded = expandedCourseIds[course.id] == true
                                    Surface(
                                        shape = shape,
                                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(Modifier.fillMaxWidth()) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clickable { expandedCourseIds[course.id] = !expanded }
                                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                                            ) {
                                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                    Text(course.courseName, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                                                    Text(
                                                        "待完成 ${course.pendingTaskPoints} 个任务点 · ${course.pendingLeaves.size} 节",
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                                if (course.isRetired) {
                                                    Surface(shape = RoundedCornerShape(999.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                                                        Text("已结课", modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp), style = MaterialTheme.typography.labelSmall)
                                                    }
                                                }
                                                Icon(
                                                    if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            AnimatedVisibility(visible = expanded) {
                                                Column(
                                                    Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
                                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                                ) {
                                                    HorizontalDivider()
                                                    course.coursePageUrl?.let { url ->
                                                        TextButton(
                                                            onClick = { onOpenWebUrl(course.courseName, url) },
                                                            contentPadding = PaddingValues(horizontal = 4.dp)
                                                        ) {
                                                            Icon(Icons.AutoMirrored.Filled.OpenInNew, null, Modifier.size(16.dp))
                                                            Spacer(Modifier.width(6.dp))
                                                            Text("打开课程首页")
                                                        }
                                                    }
                                                    course.pendingLeaves.forEach { leaf ->
                                                        val label = listOf(leaf.chapterNumber, leaf.name)
                                                            .filter { it.isNotBlank() }
                                                            .joinToString(" ")
                                                            .ifEmpty { "未命名章节" }
                                                        Row(
                                                            Modifier.fillMaxWidth(),
                                                            horizontalArrangement = Arrangement.SpaceBetween,
                                                            verticalAlignment = Alignment.CenterVertically
                                                        ) {
                                                            Text(
                                                                label,
                                                                modifier = Modifier.weight(1f).padding(end = 12.dp),
                                                                style = MaterialTheme.typography.bodySmall,
                                                                maxLines = 2,
                                                                overflow = TextOverflow.Ellipsis
                                                            )
                                                            Text(
                                                                "${leaf.pendingCount} 个",
                                                                style = MaterialTheme.typography.labelMedium,
                                                                color = MaterialTheme.colorScheme.primary
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                if (clearedCourses.isNotEmpty()) {
                    item {
                        GroupedSection(title = "已清零任务点课程（${clearedCourses.size} 门）") {
                            item { shape ->
                                Surface(
                                    shape = shape,
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(Modifier.fillMaxWidth()) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable { showClearedCourses = !showClearedCourses }
                                                .padding(horizontal = 16.dp, vertical = 14.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                if (showClearedCourses) "收起已清零课程" else "展开查看 ${clearedCourses.size} 门已清零课程",
                                                modifier = Modifier.weight(1f),
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            Icon(
                                                if (showClearedCourses) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        AnimatedVisibility(visible = showClearedCourses) {
                                            Column(
                                                Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                                                verticalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                HorizontalDivider()
                                                clearedCourses.forEach { course ->
                                                    Row(
                                                        Modifier.fillMaxWidth(),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.SpaceBetween
                                                    ) {
                                                        Text(
                                                            course.courseName,
                                                            modifier = Modifier.weight(1f).padding(end = 8.dp),
                                                            style = MaterialTheme.typography.bodySmall,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                        course.coursePageUrl?.let { url ->
                                                            TextButton(onClick = { onOpenWebUrl(course.courseName, url) }) {
                                                                Text("打开")
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showLoginSheet) {
        ChaoxingLoginDialog(
            model = model,
            onDismiss = { showLoginSheet = false }
        )
    }

    if (showCourseSelection) {
        ChaoxingCourseSelectionDialog(
            model = model,
            onDismiss = { showCourseSelection = false }
        )
    }

    if (showDisconnectConfirm) {
        AlertDialog(
            onDismissRequest = { showDisconnectConfirm = false },
            title = { Text("退出学习通") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("手动添加的日程、作业与考试不会受到影响。")
                    Button(
                        onClick = {
                            showDisconnectConfirm = false
                            model.disconnectChaoxing(removeSyncedItems = true)
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("退出并清除已同步条目") }
                    OutlinedButton(
                        onClick = {
                            showDisconnectConfirm = false
                            model.disconnectChaoxing(removeSyncedItems = false)
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("仅断开连接（保留已同步条目）") }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showDisconnectConfirm = false }) { Text("取消") }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChaoxingCourseSelectionDialog(
    model: HelperViewModel,
    onDismiss: () -> Unit
) {
    val chaoxing by model.chaoxingState.collectAsStateWithLifecycle()
    val snapshot = chaoxing.snapshot
    val reasons = remember(snapshot) { model.chaoxingCourseSyncReasons() }
    var query by remember { mutableStateOf("") }

    val sortedCourses = remember(snapshot.courses, reasons, query) {
        val trimmed = query.trim()
        val filtered = if (trimmed.isEmpty()) {
            snapshot.courses
        } else {
            snapshot.courses.filter {
                it.courseName.contains(trimmed, ignoreCase = true) ||
                    it.clazzName.contains(trimmed, ignoreCase = true)
            }
        }
        filtered.sortedWith(
            compareByDescending<ChaoxingCourseProgress> { reasons[it.id]?.shouldFetch == true }
                .thenBy { it.isRetired }
                .thenByDescending { it.pendingTaskPoints }
                .thenBy { it.courseName }
        )
    }
    val enabledCount = remember(reasons) { reasons.values.count { it.shouldFetch } }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            topBar = {
                TopAppBar(
                    title = { Text("管理同步课程") },
                    navigationIcon = {
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Default.Close, "关闭")
                        }
                    }
                )
            }
        ) { padding ->
            ResponsiveWidthBox(modifier = Modifier.padding(padding).fillMaxSize()) {
                Column(Modifier.fillMaxSize()) {
                    if (chaoxing.isSyncing) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = { Text("搜索课程或班级名称") },
                        leadingIcon = { Icon(Icons.Default.Search, null) },
                        trailingIcon = if (query.isNotEmpty()) ({
                            IconButton(onClick = { query = "" }) { Icon(Icons.Default.Clear, "清除") }
                        }) else null,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = { model.syncChaoxing(force = true, includeAllActive = true) },
                            enabled = !chaoxing.isSyncing,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("扫描全部未结课", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        OutlinedButton(
                            onClick = { model.resetChaoxingCourseSelection() },
                            enabled = !chaoxing.isSyncing,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("恢复智能默认", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    Text(
                        "已开启 $enabledCount / ${snapshot.courses.size} 门 · 开启的课程将同步任务点、分组任务与主题讨论",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)
                    )
                    LazyColumn(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(sortedCourses, key = { it.id }) { course ->
                            val reason = reasons[course.id]
                            val enabled = reason?.shouldFetch == true
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Text(
                                                course.courseName,
                                                style = MaterialTheme.typography.bodyLarge,
                                                fontWeight = FontWeight.Medium,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f, fill = false)
                                            )
                                            if (course.isRetired) {
                                                Surface(shape = RoundedCornerShape(999.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                                                    Text("已结课", modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp), style = MaterialTheme.typography.labelSmall)
                                                }
                                            }
                                        }
                                        val sub = buildList {
                                            course.clazzName.takeIf { it.isNotBlank() }?.let { add(it) }
                                            reason?.label?.let { add(it) }
                                            if (course.pendingTaskPoints > 0) add("剩余 ${course.pendingTaskPoints} 任务点")
                                        }.joinToString(" · ")
                                        if (sub.isNotBlank()) {
                                            Text(
                                                sub,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    Switch(
                                        checked = enabled,
                                        onCheckedChange = { checked ->
                                            model.setChaoxingCourseSyncEnabled(course.id, checked)
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun ChaoxingLoginDialog(
    model: HelperViewModel,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var web by remember { mutableStateOf<WebView?>(null) }
    var loading by remember { mutableStateOf(true) }
    var currentUrl by remember { mutableStateOf(ChaoxingURLs.LOGIN_URL) }
    var injectedFlip by remember { mutableStateOf(false) }
    var completed by remember { mutableStateOf(false) }
    var overflowOpen by remember { mutableStateOf(false) }
    var showPasteCookie by remember { mutableStateOf(false) }
    var pastedCookie by remember { mutableStateOf("") }
    var pasteError by remember { mutableStateOf<String?>(null) }
    var verifying by remember { mutableStateOf(false) }

    suspend fun finishLogin(cookieHeader: String, uid: String) {
        if (completed) return
        completed = true
        model.completeChaoxingLogin(cookieHeader, uid)
        onDismiss()
    }

    suspend fun checkWebViewSession(verifyRemotely: Boolean) {
        if (completed) return
        val manager = CookieManager.getInstance()
        val cookieMap = ChaoxingCookieHelper.cookieProbeUrls.associateWith { manager.getCookie(it) }
        val extracted = ChaoxingCookieHelper.extractFromWebViewCookies(cookieMap) ?: return
        val url = currentUrl
        val lower = url.lowercase()
        val onLoginPage = url.isBlank() || ("passport2.chaoxing.com" in lower && "login" in lower)
        if (!onLoginPage) {
            finishLogin(extracted.first, extracted.second)
        } else if (verifyRemotely && model.verifyChaoxingCookie(extracted.first)) {
            finishLogin(extracted.first, extracted.second)
        }
    }

    LaunchedEffect(Unit) {
        clearChaoxingCookiesFromManager()
        while (!completed) {
            delay(1200)
            checkWebViewSession(verifyRemotely = true)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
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

    BackHandler(enabled = web?.canGoBack() == true) {
        web?.goBack()
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Scaffold(modifier = Modifier.fillMaxSize(),
            topBar = {
                TopAppBar(
                    title = { Text("登录学习通") },
                    navigationIcon = {
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Default.Close, "关闭")
                        }
                    },
                    actions = {
                        IconButton(onClick = { web?.reload() }) {
                            Icon(Icons.Default.Refresh, "刷新")
                        }
                        Box {
                            IconButton(onClick = { overflowOpen = true }) {
                                Icon(Icons.Default.MoreVert, "更多")
                            }
                            DropdownMenu(expanded = overflowOpen, onDismissRequest = { overflowOpen = false }) {
                                DropdownMenuItem(
                                    text = { Text("粘贴 Cookie 登录") },
                                    leadingIcon = { Icon(Icons.Default.Key, null) },
                                    onClick = {
                                        overflowOpen = false
                                        pasteError = null
                                        showPasteCookie = true
                                    }
                                )
                            }
                        }
                    }
                )
            }
        ) { padding ->
            Column(Modifier.padding(padding).imePadding().fillMaxSize()) {
                LoadingProgress(loading || verifying)
                AndroidView(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    factory = { ctx ->
                        WebView(ctx).apply {
                            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.useWideViewPort = true
                            settings.loadWithOverviewMode = true
                            settings.builtInZoomControls = true
                            settings.displayZoomControls = false
                            settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                            webChromeClient = WebChromeClient()
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                    val target = request.url?.toString().orEmpty()
                                    if (target.isNotBlank()) currentUrl = target
                                    CookieManager.getInstance().flush()
                                    val lower = target.lowercase()
                                    val onLoginPage = target.isBlank() || ("passport2.chaoxing.com" in lower && "login" in lower)
                                    if (!onLoginPage && !completed) {
                                        val manager = CookieManager.getInstance()
                                        val cookieMap = ChaoxingCookieHelper.cookieProbeUrls.associateWith { manager.getCookie(it) }
                                        val extracted = ChaoxingCookieHelper.extractFromWebViewCookies(cookieMap)
                                        if (extracted != null) {
                                            scope.launch { finishLogin(extracted.first, extracted.second) }
                                            return true
                                        }
                                    }
                                    val upgraded = upgradeChaoxingHttpUrl(target)
                                    if (upgraded != null) {
                                        currentUrl = upgraded
                                        view.loadUrl(upgraded)
                                        return true
                                    }
                                    return false
                                }

                                override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                                    loading = true
                                    if (!url.isNullOrBlank()) currentUrl = url
                                }

                                override fun onPageFinished(view: WebView, url: String?) {
                                    loading = false
                                    if (!url.isNullOrBlank()) currentUrl = url
                                    CookieManager.getInstance().flush()
                                    if (url != null && "passport2.chaoxing.com" in url && !injectedFlip) {
                                        injectedFlip = true
                                        view.evaluateJavascript(
                                            """
                                            (() => {
                                              const qr = document.querySelector('.qrCodeBox, #qrCodeLogin');
                                              const btn = document.querySelector('.changeImg');
                                              if (btn && (!qr || qr.offsetParent !== null)) { btn.click(); }
                                            })();
                                            """.trimIndent(),
                                            null
                                        )
                                    }
                                    scope.launch { checkWebViewSession(verifyRemotely = false) }
                                }

                                override fun onReceivedError(
                                    view: WebView,
                                    request: WebResourceRequest,
                                    error: WebResourceError
                                ) {
                                    if (!request.isForMainFrame) return
                                    val failingUrl = request.url?.toString().orEmpty()
                                    if (failingUrl.isNotBlank()) currentUrl = failingUrl
                                    CookieManager.getInstance().flush()
                                    val lower = failingUrl.lowercase()
                                    val onLoginPage = failingUrl.isBlank() || ("passport2.chaoxing.com" in lower && "login" in lower)
                                    if (!onLoginPage && !completed) {
                                        val manager = CookieManager.getInstance()
                                        val cookieMap = ChaoxingCookieHelper.cookieProbeUrls.associateWith { manager.getCookie(it) }
                                        val extracted = ChaoxingCookieHelper.extractFromWebViewCookies(cookieMap)
                                        if (extracted != null) {
                                            scope.launch { finishLogin(extracted.first, extracted.second) }
                                            return
                                        }
                                    }
                                    val upgraded = upgradeChaoxingHttpUrl(failingUrl)
                                    if (upgraded != null && !completed) {
                                        currentUrl = upgraded
                                        view.loadUrl(upgraded)
                                    }
                                }
                            }
                            clearChaoxingCookiesFromManager()
                            loadUrl(ChaoxingURLs.LOGIN_URL)
                            web = this
                        }
                    }
                )
            }
        }
    }

    if (showPasteCookie) {
        AlertDialog(
            onDismissRequest = { if (!verifying) showPasteCookie = false },
            title = { Text("粘贴 Cookie 登录") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "支持从桌面浏览器开发者工具复制的 Cookie 字符串（需包含 _uid）。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = pastedCookie,
                        onValueChange = { pastedCookie = it; pasteError = null },
                        placeholder = { Text("_uid=...; fid=...; JSESSIONID=...") },
                        textStyle = LocalTextStyle.current.copy(fontFamily = FontFamily.Monospace),
                        minLines = 3,
                        maxLines = 6,
                        modifier = Modifier.fillMaxWidth()
                    )
                    pasteError?.let {
                        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !verifying && pastedCookie.isNotBlank(),
                    onClick = {
                        val parsed = ChaoxingCookieHelper.parsePastedCookieHeader(pastedCookie)
                        if (parsed == null) {
                            pasteError = "未检测到有效的 _uid 字段，请检查粘贴内容。"
                            return@TextButton
                        }
                        verifying = true
                        scope.launch {
                            val ok = model.verifyChaoxingCookie(parsed.first)
                            verifying = false
                            if (ok) {
                                showPasteCookie = false
                                finishLogin(parsed.first, parsed.second)
                            } else {
                                pasteError = "Cookie 校验未通过或已失效，请重新获取。"
                            }
                        }
                    }
                ) { Text(if (verifying) "验证中…" else "确认登录") }
            },
            dismissButton = {
                TextButton(enabled = !verifying, onClick = { showPasteCookie = false }) { Text("取消") }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun ChaoxingWebViewScreen(
    title: String,
    url: String,
    cookieHeader: String?,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    var web by remember { mutableStateOf<WebView?>(null) }
    var loading by remember { mutableStateOf(true) }
    var canGoBack by remember { mutableStateOf(false) }
    var currentUrl by remember { mutableStateOf(url) }
    val relayViews = remember { mutableListOf<WebView>() }

    var jsAlert by remember { mutableStateOf<Pair<String, JsResult>?>(null) }
    var jsConfirm by remember { mutableStateOf<Pair<String, JsResult>?>(null) }
    var jsPrompt by remember { mutableStateOf<Triple<String, String, JsPromptResult>?>(null) }
    var jsPromptText by remember { mutableStateOf("") }

    BackHandler(enabled = canGoBack) {
        web?.goBack()
    }

    DisposableEffect(Unit) {
        onDispose {
            jsAlert?.second?.cancel()
            jsConfirm?.second?.cancel()
            jsPrompt?.third?.cancel()
            relayViews.forEach { r ->
                r.stopLoading()
                r.webViewClient = WebViewClient()
                r.removeAllViews()
                r.destroy()
            }
            relayViews.clear()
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
        modifier = Modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text(title.ifBlank { "学习通" }, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = { if (canGoBack) web?.goBack() else onClose() }) {
                        Icon(
                            if (canGoBack) Icons.AutoMirrored.Filled.ArrowBack else Icons.Default.Close,
                            if (canGoBack) "上一页" else "关闭"
                        )
                    }
                },
                actions = {
                    if (canGoBack) {
                        IconButton(onClick = onClose) {
                            Icon(Icons.Default.Close, "关闭")
                        }
                    }
                    IconButton(onClick = {
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(currentUrl.ifBlank { url })))
                        }
                    }) {
                        Icon(Icons.AutoMirrored.Filled.OpenInNew, "在浏览器中打开")
                    }
                    IconButton(onClick = { web?.reload() }) {
                        Icon(Icons.Default.Refresh, "刷新")
                    }
                }
            )
        }
    ) { padding ->
        Column(Modifier.padding(padding).imePadding().fillMaxSize()) {
            LoadingProgress(loading)
            AndroidView(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                factory = { ctx ->
                    if (!cookieHeader.isNullOrBlank()) {
                        injectChaoxingCookiesIntoManager(cookieHeader)
                    }
                    WebView(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.userAgentString = ChaoxingURLs.DESKTOP_USER_AGENT
                        settings.useWideViewPort = true
                        settings.loadWithOverviewMode = true
                        settings.builtInZoomControls = true
                        settings.displayZoomControls = false
                        settings.javaScriptCanOpenWindowsAutomatically = true
                        settings.setSupportMultipleWindows(true)
                        settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                        val mainWeb = this
                        webViewClient = object : WebViewClient() {
                            override fun onPageStarted(view: WebView, u: String?, favicon: Bitmap?) {
                                loading = true
                                if (!u.isNullOrBlank()) currentUrl = u
                                canGoBack = view.canGoBack()
                            }

                            override fun onPageFinished(view: WebView, u: String?) {
                                loading = false
                                if (!u.isNullOrBlank()) currentUrl = u
                                canGoBack = view.canGoBack()
                            }

                            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                val target = request.url?.toString().orEmpty()
                                val upgraded = upgradeChaoxingHttpUrl(target)
                                if (upgraded != null) {
                                    currentUrl = upgraded
                                    view.loadUrl(upgraded)
                                    return true
                                }
                                if (target.startsWith("http://") || target.startsWith("https://")) {
                                    return false
                                }
                                return runCatching {
                                    ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(target)))
                                    true
                                }.getOrDefault(false)
                            }
                        }
                        webChromeClient = object : WebChromeClient() {
                            override fun onCreateWindow(
                                view: WebView?,
                                isDialog: Boolean,
                                isUserGesture: Boolean,
                                resultMsg: Message?
                            ): Boolean {
                                val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
                                val relay = WebView(ctx).apply {
                                    settings.javaScriptEnabled = true
                                    settings.userAgentString = ChaoxingURLs.DESKTOP_USER_AGENT
                                    webViewClient = object : WebViewClient() {
                                        override fun shouldOverrideUrlLoading(
                                            relayView: WebView,
                                            request: WebResourceRequest
                                        ): Boolean {
                                            val target = request.url?.toString().orEmpty()
                                            if (target.isNotBlank() && target != "about:blank") {
                                                mainWeb.post {
                                                    val safeTarget = upgradeChaoxingHttpUrl(target) ?: target
                                                    if (safeTarget.startsWith("http://") || safeTarget.startsWith("https://")) {
                                                        mainWeb.loadUrl(safeTarget)
                                                    } else {
                                                        runCatching {
                                                            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(target)))
                                                        }
                                                    }
                                                }
                                            }
                                            relayViews.remove(relayView)
                                            relayView.post {
                                                relayView.stopLoading()
                                                relayView.destroy()
                                            }
                                            return true
                                        }
                                    }
                                }
                                relayViews += relay
                                transport.webView = relay
                                resultMsg.sendToTarget()
                                return true
                            }

                            override fun onJsAlert(view: WebView?, u: String?, message: String?, result: JsResult): Boolean {
                                jsAlert = (message.orEmpty() to result)
                                return true
                            }

                            override fun onJsConfirm(view: WebView?, u: String?, message: String?, result: JsResult): Boolean {
                                jsConfirm = (message.orEmpty() to result)
                                return true
                            }

                            override fun onJsPrompt(
                                view: WebView?,
                                u: String?,
                                message: String?,
                                defaultValue: String?,
                                result: JsPromptResult
                            ): Boolean {
                                jsPromptText = defaultValue.orEmpty()
                                jsPrompt = Triple(message.orEmpty(), defaultValue.orEmpty(), result)
                                return true
                            }
                        }
                        loadUrl(upgradeChaoxingHttpUrl(url) ?: url)
                        web = this
                    }
                }
            )
        }
    }

    jsAlert?.let { (message, result) ->
        AlertDialog(
            onDismissRequest = { result.cancel(); jsAlert = null },
            text = { Text(message) },
            confirmButton = {
                TextButton(onClick = { result.confirm(); jsAlert = null }) { Text("好") }
            }
        )
    }

    jsConfirm?.let { (message, result) ->
        AlertDialog(
            onDismissRequest = { result.cancel(); jsConfirm = null },
            text = { Text(message) },
            confirmButton = {
                TextButton(onClick = { result.confirm(); jsConfirm = null }) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = { result.cancel(); jsConfirm = null }) { Text("取消") }
            }
        )
    }

    jsPrompt?.let { (message, _, result) ->
        AlertDialog(
            onDismissRequest = { result.cancel(); jsPrompt = null },
            title = if (message.isNotBlank()) ({ Text(message) }) else null,
            text = {
                OutlinedTextField(
                    value = jsPromptText,
                    onValueChange = { jsPromptText = it },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = { result.confirm(jsPromptText); jsPrompt = null }) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = { result.cancel(); jsPrompt = null }) { Text("取消") }
            }
        )
    }
}
