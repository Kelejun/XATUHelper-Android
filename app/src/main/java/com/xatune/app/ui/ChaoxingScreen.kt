package com.xatune.app.ui

import android.webkit.CookieManager
import android.webkit.JsResult
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.xatune.app.data.ChaoxingClient
import com.xatune.app.data.ChaoxingCookieHelper
import com.xatune.app.model.ChaoxingCourseProgress
import com.xatune.app.model.ChaoxingURLs
import com.xatune.app.model.ScheduleItem
import com.xatune.app.model.ScheduleItemKind
import com.xatune.app.model.ScheduleItemSource
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** 学习通内置浏览器目的地（课程首页、作业/考试详情等）。 */
data class ChaoxingWebDest(val title: String, val url: String)

/** 学习通同步页路由名，供 HelperApp 接线使用。 */
object ChaoxingRoutes {
    const val SYNC = "chaoxingSync"
}

private fun formatSyncTime(ms: Long?): String {
    if (ms == null) return "尚未同步"
    return SimpleDateFormat("M月d日 HH:mm", Locale.CHINA).format(Date(ms))
}

private fun formatDeadline(item: ScheduleItem): String {
    val deadline = item.resolvedDeadline ?: return "无截止时间"
    return "截止 " + SimpleDateFormat("M月d日 HH:mm", Locale.CHINA).format(Date(deadline))
}

/** 首页学习通卡片：未登录/已登录/同步中/错误/即将截止，支持快捷刷新。 */
@Composable
fun ChaoxingHomeCard(
    controller: ChaoxingController,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by controller.state.collectAsStateWithLifecycle()
    if (!state.settings.homeCardEnabled) return

    LaunchedEffect(state.connected) {
        if (state.connected) controller.sync(force = false)
    }

    ContentCard(modifier = modifier, onClick = onOpen) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                IconTile(Icons.Default.School, prominent = state.connected)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("学习通", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        when {
                            !state.connected -> "登录后同步作业、考试与任务点"
                            state.authExpired -> "登录已失效，点击重新登录"
                            else -> "上次同步 ${formatSyncTime(state.syncedAt)}"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (state.connected) {
                    IconButton(onClick = { controller.sync(force = true) }, enabled = !state.syncing) {
                        if (state.syncing) {
                            CircularProgressIndicator(Modifier.width(20.dp).height(20.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Default.Refresh, "刷新学习通")
                        }
                    }
                }
            }

            if (state.syncing) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                state.syncProgress?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else if (state.error != null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.ErrorOutline, null, tint = MaterialTheme.colorScheme.error)
                    Text(
                        state.error ?: "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
            } else if (state.connected) {
                Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column {
                        Text("待完成任务点", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            "${state.pendingTaskPoints} 个 · ${state.pendingCourses.size} 门课",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    if (state.chaoxingItems.isNotEmpty()) {
                        Column {
                            Text("学习通任务", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                "${state.chaoxingItems.count { !it.isCompleted }} 项未完成",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
                val upcoming = state.upcomingDeadlines()
                if (upcoming.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("即将截止", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        upcoming.forEach { item ->
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("·", color = MaterialTheme.colorScheme.primary)
                                Text(
                                    item.title,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    formatDeadline(item).removePrefix("截止 "),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                } else if (state.pendingTaskPoints == 0 && state.chaoxingItems.isEmpty()) {
                    Text("暂无学习通任务", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** 设置页中的学习通设置分组：首页卡片开关、学习通同步入口、任务更新通知开关。 */
@Composable
fun ChaoxingSettingsSection(
    controller: ChaoxingController,
    onOpenSync: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by controller.state.collectAsStateWithLifecycle()
    val summary = buildString {
        append(state.statusSummary)
        if (state.connected && !state.accountHint.isNullOrBlank()) {
            append(" · ").append(state.accountHint)
        }
        if (state.syncedAt != null) {
            append(" · 上次同步 ").append(formatSyncTime(state.syncedAt))
        }
    }
    GroupedSection(title = "学习通", modifier = modifier) {
        item { shape ->
            GroupedToggleRow(
                shape = shape,
                title = "首页学习通卡片",
                subtitle = "在首页展示学习通课程任务点与即将截止的作业/考试",
                checked = state.settings.homeCardEnabled,
                onCheckedChange = controller::setHomeCardEnabled,
                icon = Icons.Default.School
            )
        }
        item { shape ->
            GroupedNavigationRow(
                shape = shape,
                title = "学习通同步",
                subtitle = summary,
                icon = Icons.Default.Sync,
                onClick = onOpenSync
            )
        }
        item { shape ->
            GroupedToggleRow(
                shape = shape,
                title = "任务更新通知",
                subtitle = "学习通作业、考试与任务点状态变化时提醒",
                checked = state.settings.taskUpdateNotificationsEnabled,
                onCheckedChange = controller::setTaskUpdateNotificationsEnabled,
                icon = Icons.Default.Warning
            )
        }
    }
}

/** 学习通同步完整页面。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChaoxingScreen(
    controller: ChaoxingController,
    onBack: () -> Unit
) {
    val state by controller.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var showLogin by rememberSaveable { mutableStateOf(false) }
    var webDest by remember { mutableStateOf<ChaoxingWebDest?>(null) }
    var showLogoutDialog by rememberSaveable { mutableStateOf(false) }
    var filter by rememberSaveable { mutableStateOf(ChaoxingTaskFilter.ALL) }
    var expandedCourseIds by remember { mutableStateOf(setOf<String>()) }
    var expandedTasks by rememberSaveable { mutableStateOf(false) }
    var completedExpanded by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        controller.reload()
        if (controller.state.value.connected) controller.sync(force = false)
    }

    BackHandler(enabled = webDest != null) { webDest = null }
    if (webDest != null) {
        ChaoxingWebScreen(
            title = webDest!!.title,
            url = webDest!!.url,
            controller = controller,
            onBack = { webDest = null }
        )
        return
    }
    if (showLogin) {
        ChaoxingLoginScreen(
            controller = controller,
            onDone = { showLogin = false },
            onDismiss = { showLogin = false }
        )
        return
    }

    if (showLogoutDialog) {
        AlertDialog(
            onDismissRequest = { showLogoutDialog = false },
            title = { Text("退出学习通登录") },
            text = { Text("仅断开在当前设备保留已同步的学习通日程，或同时清除这些条目（手动日程不受影响）。") },
            confirmButton = {
                TextButton(onClick = {
                    showLogoutDialog = false
                    controller.logout(removeSyncedItems = true)
                }) { Text("退出并清除条目") }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = {
                        showLogoutDialog = false
                        controller.logout(removeSyncedItems = false)
                    }) { Text("仅断开") }
                    TextButton(onClick = { showLogoutDialog = false }) { Text("取消") }
                }
            }
        )
    }

    val tasks = remember(state.scheduleItems, filter) {
        state.scheduleItems
            .filter { it.source == ScheduleItemSource.CHAOXING }
            .filter { it.kind == ScheduleItemKind.HOMEWORK || it.kind == ScheduleItemKind.ONLINE_EXAM || it.kind == ScheduleItemKind.ONLINE_STUDY }
            .filter { filter == ChaoxingTaskFilter.ALL || !it.isCompleted }
            .sortedWith(compareBy<ScheduleItem> { it.isCompleted }.thenBy { it.resolvedDeadline ?: Long.MAX_VALUE }.thenBy { it.title })
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("学习通同步") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
                    }
                },
                actions = {
                    if (state.connected) {
                        IconButton(onClick = { controller.sync(force = true) }, enabled = !state.syncing) {
                            Icon(Icons.Default.Refresh, "立即同步")
                        }
                    }
                }
            )
        }
    ) { padding ->
        ResponsiveWidthBox(modifier = Modifier.fillMaxSize().padding(padding)) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    ContentCard(modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                IconTile(
                                    if (state.connected) Icons.Default.CheckCircle else Icons.Default.School,
                                    prominent = state.connected
                                )
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        when {
                                            state.authExpired -> "学习通登录已失效"
                                            state.connected -> "已连接学习通"
                                            else -> "未登录学习通"
                                        },
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        when {
                                            state.syncing -> state.syncProgress ?: "正在同步…"
                                            state.connected -> buildString {
                                                state.accountHint?.takeIf { it.isNotBlank() }?.let { append("账号 ").append(it).append(" · ") }
                                                append("上次同步 ").append(formatSyncTime(state.syncedAt))
                                            }
                                            else -> "登录后同步作业、考试、课程任务点并加入日程"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            if (state.syncing) {
                                LinearProgressIndicator(Modifier.fillMaxWidth())
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (state.connected) {
                                    Button(
                                        onClick = { controller.sync(force = true) },
                                        enabled = !state.syncing
                                    ) { Text("立即同步") }
                                    OutlinedButton(onClick = { showLogin = true }) { Text("重新登录") }
                                } else {
                                    Button(onClick = { showLogin = true }) { Text("登录学习通") }
                                }
                            }
                            if (state.connected) {
                                TextButton(onClick = { showLogoutDialog = true }) { Text("退出登录") }
                            }
                        }
                    }
                }

                state.error?.let { error ->
                    item {
                        Surface(
                            shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                Modifier.padding(14.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.ErrorOutline, null)
                                Text(error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                                TextButton(onClick = controller::clearError) { Text("知道了") }
                            }
                        }
                    }
                }

                if (state.warnings.isNotEmpty()) {
                    item {
                        Surface(
                            shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.tertiaryContainer,
                            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("部分课程同步提示", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                state.warnings.forEach { warning ->
                                    Text("· $warning", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }

                if (state.connected) {
                    item {
                        SectionHeading(
                            title = "待完成任务点",
                            detail = "共 ${state.pendingTaskPoints} 个 · ${state.pendingCourses.size} 门课程"
                        )
                    }
                    if (state.pendingCourses.isEmpty()) {
                        item {
                            EmptyState(
                                title = "所有课程任务点已清零",
                                detail = "学习通当前没有待完成的任务点。",
                                icon = Icons.Default.CheckCircle
                            )
                        }
                    } else {
                        items(state.pendingCourses, key = { it.id }) { course ->
                            CourseProgressCard(
                                course = course,
                                expanded = course.id in expandedCourseIds,
                                onToggleExpand = {
                                    expandedCourseIds = if (course.id in expandedCourseIds) expandedCourseIds - course.id else expandedCourseIds + course.id
                                },
                                onOpenCourse = {
                                    course.coursePageURL?.let { url ->
                                        webDest = ChaoxingWebDest(course.courseName.ifBlank { "学习通课程" }, url)
                                    }
                                }
                            )
                        }
                    }

                    item {
                        SectionHeading(title = "作业 / 考试 / 学习任务", detail = "来自学习通同步，已合并入日程")
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ChaoxingTaskFilter.entries.forEach { option ->
                                FilterChip(
                                    selected = filter == option,
                                    onClick = { filter = option },
                                    label = { Text(option.label) }
                                )
                            }
                        }
                    }
                    if (tasks.isEmpty()) {
                        item {
                            EmptyState(
                                title = if (filter == ChaoxingTaskFilter.UNFINISHED) "没有未完成的学习通任务" else "暂无学习通任务",
                                detail = "同步学习通后，作业与线上考试会展示在这里。",
                                icon = Icons.Default.MenuBook
                            )
                        }
                    } else {
                        items(tasks, key = { it.id }) { item ->
                            ChaoxingTaskRow(
                                item = item,
                                onToggle = { controller.toggleCompleted(item) },
                                onImport = { controller.importToSchedule(item) },
                                onOpen = { item.sourceURL?.takeIf { it.isNotBlank() }?.let { url -> webDest = ChaoxingWebDest(item.title.ifBlank { "学习通" }, url) } }
                            )
                        }
                    }

                    if (state.completedCourses.isNotEmpty()) {
                        item {
                            Surface(
                                shape = MaterialTheme.shapes.large,
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(Modifier.padding(14.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            "已清零任务点课程 ${state.completedCourses.size} 门",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.weight(1f)
                                        )
                                        IconButton(onClick = { completedExpanded = !completedExpanded }) {
                                            Icon(
                                                if (completedExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                                if (completedExpanded) "收起" else "展开"
                                            )
                                        }
                                    }
                                    if (completedExpanded) {
                                        state.completedCourses.forEach { course ->
                                            Row(
                                                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Text(
                                                    course.courseName,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    modifier = Modifier.weight(1f),
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                if (course.coursePageURL != null) {
                                                    TextButton(onClick = {
                                                        course.coursePageURL?.let { url ->
                                                            webDest = ChaoxingWebDest(course.courseName.ifBlank { "学习通课程" }, url)
                                                        }
                                                    }) { Text("打开") }
                                                } else {
                                                    Text("已完成", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    item {
                        EmptyState(
                            title = "登录学习通后开始同步",
                            detail = "支持网页登录（学号密码/扫码）与粘贴 Cookie 登录；登录后可查看课程任务点并同步作业、考试与 DDL。",
                            icon = Icons.Default.School
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CourseProgressCard(
    course: ChaoxingCourseProgress,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onOpenCourse: () -> Unit
) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        course.courseName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!course.clazzName.isNullOrBlank()) {
                        Text(
                            course.clazzName,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Text(
                    "${course.pendingTaskPoints} 个",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (course.coursePageURL != null) {
                    OutlinedButton(onClick = onOpenCourse) {
                        Icon(Icons.Default.OpenInNew, null, Modifier.width(16.dp).height(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("打开课程")
                    }
                }
                if (course.leaves.isNotEmpty()) {
                    TextButton(onClick = onToggleExpand) {
                        Text(if (expanded) "收起任务点" else "查看任务点（${course.leaves.size}）")
                        Icon(
                            if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            null,
                            Modifier.width(18.dp).height(18.dp)
                        )
                    }
                }
            }
            if (expanded) {
                course.leaves.forEach { leaf ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Text(
                            "·",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            listOf(leaf.chapterNumber, leaf.name).filter { it.isNotBlank() }.joinToString(" "),
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            "${leaf.pendingCount} 个",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ChaoxingTaskRow(
    item: ScheduleItem,
    onToggle: () -> Unit,
    onImport: () -> Unit,
    onOpen: () -> Unit
) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Checkbox(checked = item.isCompleted, onCheckedChange = { onToggle() })
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        item.title,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    val meta = buildList {
                        if (item.courseName.isNotBlank()) add(item.courseName)
                        add(item.kind.label)
                        if (!item.remoteStatusText.isNullOrBlank()) add(item.remoteStatusText!!)
                        item.remainingTaskCount?.let { add("$it 个任务点") }
                    }.joinToString(" · ")
                    Text(
                        meta,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (item.kind.isDeadlineBased) {
                            Text(
                                formatDeadline(item),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (item.isCompleted) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary
                            )
                        }
                        Text(
                            if (item.isCompleted) "已完成" else "未完成",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (item.isCompleted) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.tertiary
                        )
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (!item.sourceURL.isNullOrBlank()) {
                    TextButton(onClick = onOpen) { Text("打开") }
                }
                TextButton(onClick = onImport) { Text("加入日程") }
            }
        }
    }
}

// ---------- 登录页 ----------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChaoxingLoginScreen(
    controller: ChaoxingController,
    onDone: () -> Unit,
    onDismiss: () -> Unit
) {
    val state by controller.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tab by rememberSaveable { mutableStateOf(0) }
    var schoolQuery by rememberSaveable { mutableStateOf(state.school) }
    var account by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var cookieText by rememberSaveable { mutableStateOf("") }
    var reloadKey by rememberSaveable { mutableStateOf(0) }
    var prefillRequested by remember { mutableStateOf(false) }
    var prefillApplied by remember { mutableStateOf(false) }
    var capturing by remember { mutableStateOf(false) }
    val webRef = remember { mutableStateOf<WebView?>(null) }
    val flipInjected = remember { mutableStateOf(false) }
    val credentialsRef = remember { mutableStateOf("" to "") }
    credentialsRef.value = account to password
    var cookieSubmitted by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        controller.clearLoginError()
    }
    LaunchedEffect(state.connected, state.loginBusy, state.loginError) {
        if (cookieSubmitted && state.connected && !state.loginBusy && state.loginError == null) {
            cookieSubmitted = false
            onDone()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            webRef.value?.stopLoading()
            webRef.value?.destroy()
            webRef.value = null
        }
    }

    LaunchedEffect(tab, reloadKey) {
        if (tab != 0) return@LaunchedEffect
        while (isActive) {
            delay(1200)
            if (capturing || state.loginBusy) continue
            val webView = webRef.value ?: continue
            val currentUrl = webView.url.orEmpty()
            val cookieManager = CookieManager.getInstance()
            val urls = listOf(
                ChaoxingURLs.COURSE_LIST_URL,
                "https://i.chaoxing.com",
                "https://mooc1-2.chaoxing.com",
                currentUrl.takeIf { it.startsWith("https://") } ?: ""
            ).filter { it.isNotBlank() }.distinct()
            val cookies = urls.flatMap { url ->
                ChaoxingCookieHelper.fromCookieManager(cookieManager, url, ".chaoxing.com")
            }
            val session = ChaoxingCookieHelper.extractSession(cookies) ?: continue
            val leftLogin = currentUrl.isNotEmpty() && !currentUrl.contains("passport2.chaoxing.com/login")
            if (!leftLogin) continue
            if (controller.verifySession(session.cookieHeader)) {
                capturing = true
                scope.launch {
                    controller.completeLogin(session.cookieHeader, session.uid)
                    capturing = false
                    onDone()
                }
                break
            }
        }
    }

    BackHandler(onBack = onDismiss)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("登录学习通") },
                navigationIcon = {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
                    }
                },
                actions = {
                    if (tab == 0) {
                        IconButton(onClick = { reloadKey += 1 }) {
                            Icon(Icons.Default.Refresh, "刷新登录页")
                        }
                    }
                }
            )
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            TabRow(selectedTabIndex = tab) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("网页登录") })
                Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Cookie 登录") })
            }
            if (tab == 0) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedTextField(
                        value = schoolQuery,
                        onValueChange = { schoolQuery = it },
                        label = { Text("学校（选填，可搜索）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    val suggestions = if (schoolQuery.isNotBlank()) controller.searchSchools(schoolQuery).take(4) else emptyList()
                    if (suggestions.isNotEmpty()) {
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            suggestions.forEach { school ->
                                AssistChip(
                                    onClick = {
                                        schoolQuery = school
                                        controller.selectSchool(school)
                                    },
                                    label = { Text(school) }
                                )
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = account,
                            onValueChange = { account = it },
                            label = { Text("学号/手机号") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = password,
                            onValueChange = { password = it },
                            label = { Text("密码") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                prefillRequested = true
                                prefillApplied = false
                                webRef.value?.evaluateJavascript(
                                    controller.passwordPrefillScript(account, password),
                                    null
                                )
                                prefillApplied = true
                            },
                            enabled = account.isNotBlank() && password.isNotBlank() && webRef.value != null
                        ) { Text("填入账号密码") }
                        Text(
                            "在下方网页切换为账号登录后可自动填入",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (state.loginError != null) {
                        Text(
                            state.loginError ?: "",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    Box(Modifier.weight(1f).fillMaxWidth().padding(top = 4.dp)) {
                        AndroidView(
                            modifier = Modifier.fillMaxSize(),
                            factory = { ctx ->
                                val webView = WebView(ctx).apply {
                                    settings.javaScriptEnabled = true
                                    settings.domStorageEnabled = true
                                    settings.javaScriptCanOpenWindowsAutomatically = true
                                    settings.setSupportMultipleWindows(false)
                                    settings.userAgentString = ChaoxingClient.DESKTOP_USER_AGENT
                                    webViewClient = object : WebViewClient() {
                                        override fun onPageFinished(view: WebView?, url: String?) {
                                            super.onPageFinished(view, url)
                                            if (url?.contains("passport2.chaoxing.com") != true) return
                                            if (!flipInjected.value) {
                                                flipInjected.value = true
                                                view?.evaluateJavascript(FLIP_TO_ACCOUNT_SCRIPT, null)
                                            }
                                            val (latestAccount, latestPassword) = credentialsRef.value
                                            if (prefillRequested && !prefillApplied && latestAccount.isNotBlank() && latestPassword.isNotBlank()) {
                                                view?.evaluateJavascript(controller.passwordPrefillScript(latestAccount, latestPassword), null)
                                                prefillApplied = true
                                            }
                                        }
                                    }
                                    webChromeClient = object : WebChromeClient() {}
                                    clearChaoxingWebCookies(CookieManager.getInstance())
                                    loadUrl(controller.loginUrl())
                                    webRef.value = this
                                }
                                webView
                            }
                        )
                        if (capturing || state.loginBusy) {
                            Box(
                                modifier = Modifier.fillMaxSize()
                                    .padding(16.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Surface(
                                    shape = MaterialTheme.shapes.large,
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    tonalElevation = 4.dp
                                ) {
                                    Row(
                                        Modifier.padding(18.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        CircularProgressIndicator(Modifier.width(22.dp).height(22.dp), strokeWidth = 2.dp)
                                        Text("正在验证并同步学习通数据…", style = MaterialTheme.typography.bodyMedium)
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxSize().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = cookieText,
                        onValueChange = { cookieText = it },
                        label = { Text("学习通 Cookie") },
                        minLines = 6,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        "支持从浏览器开发者工具复制完整 Cookie 请求头（须包含 _uid）。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    state.loginError?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                    Button(
                        onClick = {
                            cookieSubmitted = true
                            controller.loginWithCookie(cookieText)
                        },
                        enabled = cookieText.isNotBlank() && !state.loginBusy,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (state.loginBusy) {
                            CircularProgressIndicator(Modifier.width(18.dp).height(18.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                        }
                        Text("验证并登录")
                    }
                }
            }
        }
    }
}

// ---------- 内置学习通网页 ----------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChaoxingWebScreen(
    title: String,
    url: String,
    controller: ChaoxingController,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
                    }
                }
            )
        }
    ) { padding ->
        AndroidView(
            modifier = Modifier.fillMaxSize().padding(padding),
            factory = { ctx ->
                val cookieManager = CookieManager.getInstance()
                cookieManager.setAcceptCookie(true)
                controller.cookieHeader()?.let { header ->
                    ChaoxingCookieHelper.makeHTTPCookies(header).forEach { cookie ->
                        val domain = cookie.domain.trim().removePrefix(".")
                        val encoded = "${cookie.name}=${cookie.value}; Domain=${cookie.domain}; Path=${cookie.path}"
                        runCatching { cookieManager.setCookie("https://$domain", encoded) }
                    }
                    cookieManager.flush()
                }
                WebView(ctx).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.javaScriptCanOpenWindowsAutomatically = true
                    settings.setSupportMultipleWindows(false)
                    settings.userAgentString = ChaoxingClient.DESKTOP_USER_AGENT
                    webChromeClient = object : WebChromeClient() {
                        override fun onJsAlert(view: WebView?, url: String?, message: String?, result: JsResult?): Boolean {
                            android.app.AlertDialog.Builder(ctx)
                                .setMessage(message)
                                .setPositiveButton(android.R.string.ok) { _, _ -> result?.confirm() }
                                .setOnCancelListener { result?.cancel() }
                                .show()
                            return true
                        }

                        override fun onJsConfirm(view: WebView?, url: String?, message: String?, result: JsResult?): Boolean {
                            android.app.AlertDialog.Builder(ctx)
                                .setMessage(message)
                                .setPositiveButton(android.R.string.ok) { _, _ -> result?.confirm() }
                                .setNegativeButton(android.R.string.cancel) { _, _ -> result?.cancel() }
                                .setOnCancelListener { result?.cancel() }
                                .show()
                            return true
                        }
                    }
                    loadUrl(url)
                }
            }
        )
    }
}

private const val FLIP_TO_ACCOUNT_SCRIPT = """
(() => {
  const qr = document.querySelector('.qrCodeBox, #qrCodeLogin');
  const btn = document.querySelector('.changeImg');
  if (btn && (!qr || qr.offsetParent !== null)) {
    btn.click();
  }
})();
"""

/** 清理 WebView 中所有学习通域名的旧 Cookie，避免残留登录态导致无法切换账号。 */
private fun clearChaoxingWebCookies(cookieManager: CookieManager) {
    val urls = listOf(
        "https://i.chaoxing.com",
        "https://passport2.chaoxing.com",
        "https://mooc1-api.chaoxing.com",
        "https://mooc1-2.chaoxing.com",
        "https://mooc1.chaoxing.com"
    )
    val names = mutableSetOf<String>()
    urls.forEach { url ->
        val raw = cookieManager.getCookie(url).orEmpty()
        raw.split(';').forEach { part ->
            val name = part.substringBefore('=').trim()
            if (name.isNotEmpty()) names.add(name)
        }
    }
    val expired = "Thu, 01 Jan 1970 00:00:00 GMT"
    urls.forEach { url ->
        names.forEach { name ->
            runCatching {
                cookieManager.setCookie(url, "$name=; Expires=$expired; Domain=.chaoxing.com; Path=/")
                cookieManager.setCookie(url, "$name=; Expires=$expired; Path=/")
            }
        }
    }
    cookieManager.flush()
}
