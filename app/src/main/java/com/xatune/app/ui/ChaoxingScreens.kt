package com.xatune.app.ui

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.Uri
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.xatune.app.data.ChaoxingCookieHelper
import com.xatune.app.model.ChaoxingCourseProgress
import com.xatune.app.model.ChaoxingURLs
import com.xatune.app.model.SchoolZone
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme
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

@Composable
fun ChaoxingSyncScreen(
    model: HelperViewModel,
    onBack: () -> Unit
) {
    val chaoxing by model.chaoxingState.collectAsStateWithLifecycle()
    val snapshot = chaoxing.snapshot
    var showLoginSheet by rememberSaveable { mutableStateOf(false) }
    var showCourseSelection by rememberSaveable { mutableStateOf(false) }
    var showDisconnectConfirm by remember { mutableStateOf(false) }
    var showClearedCourses by rememberSaveable { mutableStateOf(false) }
    val expandedCourseIds = remember { mutableStateMapOf<String, Boolean>() }
    val scrollBehavior = MiuixScrollBehavior()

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
        topBar = {
            TopAppBar(
                title = "学习通同步",
                navigationIcon = { AppBackIconButton(onClick = onBack) },
                scrollBehavior = scrollBehavior
            )
        }
    ) { padding ->
        ResponsiveWidthBox(modifier = Modifier.padding(padding).fillMaxSize()) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .nestedScroll(scrollBehavior.nestedScrollConnection)
                    .testTag("chaoxingSyncScreen"),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                item {
                    val dark = isSystemInDarkTheme()
                    val statusTint = when {
                        chaoxing.authExpired -> rememberHarmonizedSemantic(CampusSemanticColors.warning(dark))
                        chaoxing.isConnected -> rememberHarmonizedSemantic(CampusSemanticColors.onlineStudy(dark))
                        else -> MiuixTheme.colorScheme.primary
                    }
                    ContentCard(
                        modifier = Modifier.fillMaxWidth(),
                        tint = if (chaoxing.authExpired || chaoxing.isConnected) statusTint else null
                    ) {
                        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                SemanticIconBadge(
                                    icon = when {
                                        chaoxing.authExpired -> Icons.Default.CloudOff
                                        chaoxing.isConnected -> Icons.Default.CloudDone
                                        else -> Icons.Default.CloudQueue
                                    },
                                    tint = statusTint,
                                    size = 44.dp,
                                    iconSize = 24.dp,
                                    cornerRadius = 16.dp,
                                    harmonize = false
                                )
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        when {
                                            chaoxing.authExpired -> "学习通登录态已失效"
                                            chaoxing.isConnected -> "已连接学习通"
                                            else -> "未连接学习通"
                                        },
                                        style = MiuixTheme.textStyles.headline1,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MiuixTheme.colorScheme.onSurface
                                    )
                                    val subtitle = buildList {
                                        snapshot.accountHint?.takeIf { it.isNotBlank() }?.let { add("UID $it") }
                                        snapshot.syncedAtMillis?.let { add("上次同步 ${formatChaoxingSyncTime(it)}") }
                                    }.joinToString(" · ").ifEmpty {
                                        if (chaoxing.isConnected) "登录成功后将自动同步作业、分组任务、主题讨论、线上考试与课程任务点"
                                        else "登录学习通后自动抓取作业、分组任务、主题讨论、线上考试与未完成任务点"
                                    }
                                    Text(
                                        subtitle,
                                        style = MiuixTheme.textStyles.footnote1,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                    )
                                }
                            }
                            if (chaoxing.isSyncing) {
                                ExpressiveLinearProgress(
                                    progress = { 0.6f },
                                    modifier = Modifier.fillMaxWidth(),
                                    color = statusTint
                                )
                                chaoxing.progressText?.let { msg ->
                                    Text(
                                        msg,
                                        style = MiuixTheme.textStyles.footnote1,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                if (chaoxing.isConnected) {
                                    AppPrimaryButton(
                                        onClick = { model.syncChaoxing(force = true) },
                                        enabled = !chaoxing.isSyncing,
                                        modifier = Modifier.weight(1f).testTag("chaoxingSyncNow")
                                    ) {
                                        Text(
                                            "立即同步",
                                            color = if (!chaoxing.isSyncing) MiuixTheme.colorScheme.onPrimary else MiuixTheme.colorScheme.disabledOnSurface
                                        )
                                    }
                                    AppOutlinedButton(
                                        onClick = { showLoginSheet = true },
                                        enabled = !chaoxing.isSyncing
                                    ) {
                                        Text(
                                            "重新登录",
                                            color = if (!chaoxing.isSyncing) MiuixTheme.colorScheme.onSurface else MiuixTheme.colorScheme.disabledOnSurface
                                        )
                                    }
                                } else {
                                    AppPrimaryButton(
                                        onClick = { showLoginSheet = true },
                                        enabled = !chaoxing.isSyncing,
                                        modifier = Modifier.fillMaxWidth().testTag("chaoxingLoginButton")
                                    ) {
                                        Text(
                                            if (chaoxing.authExpired) "重新登录学习通" else "登录学习通",
                                            color = if (!chaoxing.isSyncing) MiuixTheme.colorScheme.onPrimary else MiuixTheme.colorScheme.disabledOnSurface
                                        )
                                    }
                                }
                            }
                            if (chaoxing.isConnected) {
                                AppTextActionButton(
                                    onClick = { showDisconnectConfirm = true },
                                    enabled = !chaoxing.isSyncing,
                                    contentColor = MiuixTheme.colorScheme.error,
                                    modifier = Modifier.align(Alignment.End)
                                ) {
                                    Text(
                                        "退出学习通",
                                        color = if (!chaoxing.isSyncing) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.disabledOnSurface
                                    )
                                }
                            }
                        }
                    }
                }

                chaoxing.error?.takeIf { it.isNotBlank() }?.let { err ->
                    item {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(20.dp),
                            color = MiuixTheme.colorScheme.errorContainer
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(16.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.Warning, null, tint = MiuixTheme.colorScheme.onErrorContainer)
                                Text(err, style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onErrorContainer)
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
                                    color = MiuixTheme.colorScheme.surfaceContainer,
                                    modifier = Modifier.fillMaxWidth().testTag("chaoxingManageCourses")
                                ) {
                                    Row(
                                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(
                                                "管理同步课程",
                                                style = MiuixTheme.textStyles.body1,
                                                fontWeight = FontWeight.Medium,
                                                color = MiuixTheme.colorScheme.onSurface
                                            )
                                            Text(
                                                "已开启 $enabledCount / ${snapshot.courses.size} 门 · 默认仅同步本学期及活跃课程",
                                                style = MiuixTheme.textStyles.footnote1,
                                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                            )
                                        }
                                        Icon(
                                            Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                            contentDescription = null,
                                            tint = MiuixTheme.colorScheme.onSurfaceVariantSummary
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
                                    Surface(shape = shape, color = MiuixTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
                                        Text(
                                            warning,
                                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                                            style = MiuixTheme.textStyles.footnote1,
                                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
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
                                        color = MiuixTheme.colorScheme.surfaceContainer,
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
                                                    Text(
                                                        course.courseName,
                                                        style = MiuixTheme.textStyles.body1,
                                                        fontWeight = FontWeight.Medium,
                                                        color = MiuixTheme.colorScheme.onSurface
                                                    )
                                                    Text(
                                                        "待完成 ${course.pendingTaskPoints} 个任务点 · ${course.pendingLeaves.size} 节",
                                                        style = MiuixTheme.textStyles.footnote1,
                                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                                    )
                                                }
                                                if (course.isRetired) {
                                                    Surface(
                                                        shape = RoundedCornerShape(999.dp),
                                                        color = MiuixTheme.colorScheme.surfaceContainerHighest
                                                    ) {
                                                        Text(
                                                            "已结课",
                                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                                            style = MiuixTheme.textStyles.footnote2,
                                                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                                        )
                                                    }
                                                }
                                                ExpressiveChevron(expanded = expanded)
                                            }
                                            ExpressiveExpandVisibility(visible = expanded) {
                                                val onlineAccent = rememberHarmonizedSemantic(CampusSemanticColors.onlineStudy(isSystemInDarkTheme()))
                                                Column(
                                                    Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
                                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                                ) {
                                                    HorizontalDivider(color = MiuixTheme.colorScheme.dividerLine)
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
                                                                style = MiuixTheme.textStyles.footnote1,
                                                                color = MiuixTheme.colorScheme.onSurface,
                                                                maxLines = 2,
                                                                overflow = TextOverflow.Ellipsis
                                                            )
                                                            Text(
                                                                "${leaf.pendingCount} 个",
                                                                style = MiuixTheme.textStyles.footnote1,
                                                                fontWeight = FontWeight.SemiBold,
                                                                color = onlineAccent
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
                                    color = MiuixTheme.colorScheme.surfaceContainer,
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
                                                style = MiuixTheme.textStyles.body2,
                                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                            )
                                            ExpressiveChevron(expanded = showClearedCourses)
                                        }
                                        ExpressiveExpandVisibility(visible = showClearedCourses) {
                                            Column(
                                                Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                                                verticalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                HorizontalDivider(color = MiuixTheme.colorScheme.dividerLine)
                                                clearedCourses.forEach { course ->
                                                    Row(
                                                        Modifier.fillMaxWidth().padding(vertical = 2.dp),
                                                        verticalAlignment = Alignment.CenterVertically
                                                    ) {
                                                        Text(
                                                            course.courseName,
                                                            modifier = Modifier.fillMaxWidth(),
                                                            style = MiuixTheme.textStyles.footnote1,
                                                            color = MiuixTheme.colorScheme.onSurface,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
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
        AppAlertDialog(
            onDismissRequest = { showDisconnectConfirm = false },
            title = "退出学习通",
            summary = "手动添加的日程、作业与考试不会受到影响。",
            dismissText = "取消",
            onDismissButton = { showDisconnectConfirm = false }
        ) {
            Surface(
                onClick = {
                    showDisconnectConfirm = false
                    model.disconnectChaoxing(removeSyncedItems = true)
                },
                shape = RoundedCornerShape(14.dp),
                color = MiuixTheme.colorScheme.error,
                contentColor = MiuixTheme.colorScheme.onError,
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "退出并清除已同步条目",
                        color = MiuixTheme.colorScheme.onError,
                        style = MiuixTheme.textStyles.body2,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
            AppOutlinedButton(
                onClick = {
                    showDisconnectConfirm = false
                    model.disconnectChaoxing(removeSyncedItems = false)
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("仅断开连接（保留已同步条目）", color = MiuixTheme.colorScheme.onSurface)
            }
        }
    }
}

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

    KeyboardAwareBottomSheet(
        title = "管理同步课程",
        onDismissRequest = onDismiss,
        skipPartiallyExpanded = true,
        headerActions = { sheet ->
            AppTextActionButton(onClick = sheet.dismiss) {
                Text("完成", color = MiuixTheme.colorScheme.primary, fontWeight = FontWeight.Medium)
            }
        }
    ) { _ ->
        if (chaoxing.isSyncing) {
            LinearProgressIndicator(
                progress = null,
                modifier = Modifier.fillMaxWidth(),
                height = 4.dp
            )
        }
        SearchCapsuleBar(
            value = query,
            onValueChange = { query = it },
            placeholder = "搜索课程或班级名称"
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            AppSecondaryButton(
                onClick = { model.syncChaoxing(force = true, includeAllActive = true) },
                enabled = !chaoxing.isSyncing,
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    "扫描全部未结课",
                    color = if (!chaoxing.isSyncing) MiuixTheme.colorScheme.onSecondaryVariant else MiuixTheme.colorScheme.disabledOnSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            AppOutlinedButton(
                onClick = { model.resetChaoxingCourseSelection() },
                enabled = !chaoxing.isSyncing,
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    "恢复智能默认",
                    color = if (!chaoxing.isSyncing) MiuixTheme.colorScheme.onSurface else MiuixTheme.colorScheme.disabledOnSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Text(
            "已开启 $enabledCount / ${snapshot.courses.size} 门 · 开启的课程将同步任务点、分组任务与主题讨论",
            style = MiuixTheme.textStyles.footnote1,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
        )
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            sortedCourses.forEachIndexed { index, course ->
                val reason = reasons[course.id]
                val enabled = reason?.shouldFetch == true
                val shape = groupedItemShape(index, sortedCourses.size)
                Surface(
                    shape = shape,
                    color = MiuixTheme.colorScheme.surfaceContainer,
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
                                    style = MiuixTheme.textStyles.body1,
                                    fontWeight = FontWeight.Medium,
                                    color = MiuixTheme.colorScheme.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                if (course.isRetired) {
                                    Surface(
                                        shape = RoundedCornerShape(999.dp),
                                        color = MiuixTheme.colorScheme.surfaceContainerHighest
                                    ) {
                                        Text(
                                            "已结课",
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                            style = MiuixTheme.textStyles.footnote2,
                                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                        )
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
                                    style = MiuixTheme.textStyles.footnote1,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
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
        ApplyDialogTransition()
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            topBar = {
                SmallTopAppBar(
                    title = "登录学习通",
                    navigationIcon = {
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Default.Close, "关闭", tint = MiuixTheme.colorScheme.onSurface)
                        }
                    },
                    actions = {
                        IconButton(onClick = { web?.reload() }) {
                            Icon(Icons.Default.Refresh, "刷新", tint = MiuixTheme.colorScheme.onSurface)
                        }
                        Box {
                            IconButton(onClick = { overflowOpen = true }) {
                                Icon(Icons.Default.MoreVert, "更多", tint = MiuixTheme.colorScheme.onSurface)
                            }
                            AppDropdownMenu(expanded = overflowOpen, onDismissRequest = { overflowOpen = false }) {
                                AppDropdownMenuItem(
                                    text = "粘贴 Cookie 登录",
                                    leadingIcon = { Icon(Icons.Default.Key, null, tint = MiuixTheme.colorScheme.onSurface) },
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
        AppAlertDialog(
            onDismissRequest = { if (!verifying) showPasteCookie = false },
            title = "粘贴 Cookie 登录",
            summary = "支持从桌面浏览器开发者工具复制的 Cookie 字符串（需包含 _uid）。",
            confirmText = if (verifying) "验证中…" else "确认登录",
            confirmEnabled = !verifying && pastedCookie.isNotBlank(),
            onConfirm = {
                val parsed = ChaoxingCookieHelper.parsePastedCookieHeader(pastedCookie)
                if (parsed == null) {
                    pasteError = "未检测到有效的 _uid 字段，请检查粘贴内容。"
                } else {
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
            },
            dismissText = "取消",
            dismissEnabled = !verifying,
            onDismissButton = { showPasteCookie = false }
        ) {
            TextField(
                value = pastedCookie,
                onValueChange = { pastedCookie = it; pasteError = null },
                modifier = Modifier.fillMaxWidth(),
                insideMargin = DpSize(14.dp, 12.dp),
                cornerRadius = 14.dp,
                label = "_uid=...; fid=...; JSESSIONID=...",
                colors = TextFieldDefaults.textFieldColors(
                    backgroundColor = MiuixTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.65f),
                    labelColor = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    borderColor = if (pasteError != null) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.primary
                ),
                useLabelAsPlaceholder = true,
                textStyle = MiuixTheme.textStyles.body2.copy(
                    fontFamily = FontFamily.Monospace,
                    color = MiuixTheme.colorScheme.onSurface
                ),
                singleLine = false,
                minLines = 3,
                maxLines = 6,
                cursorBrush = SolidColor(if (pasteError != null) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.primary)
            )
            pasteError?.let {
                Text(it, color = MiuixTheme.colorScheme.error, style = MiuixTheme.textStyles.footnote1)
            }
        }
    }
}
