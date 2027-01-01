package com.xatune.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.xatune.app.data.ChaoxingUiState
import com.xatune.app.model.*
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private fun number(value: Double): String = String.format(Locale.CHINA, "%.2f", value).trimEnd('0').trimEnd('.')
private fun updated(at: Long): String = java.time.Instant.ofEpochMilli(at).atZone(SchoolZone).format(DateTimeFormatter.ofPattern("MM-dd HH:mm"))

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AcademicScreen(
    kind: AcademicKind,
    state: UiState,
    model: HelperViewModel,
    onBack: () -> Unit,
    onRelogin: () -> Unit,
    onWeb: () -> Unit,
    initialScope: String? = null,
    onEditExam: ((ScheduleItem?) -> Unit)? = null,
    onOpenChaoxingSync: (() -> Unit)? = null
) {
    var selectedSemester by rememberSaveable(kind, initialScope) { mutableStateOf(initialScope?.takeUnless { it == "all" }.orEmpty()) }
    val isGraduateGrades = kind == AcademicKind.GRADES && state.isGraduate
    val isExams = kind == AcademicKind.EXAMS
    val supportsOfficialExams = !isExams || state.isUndergraduate
    val chaoxing by model.chaoxingState.collectAsStateWithLifecycle()
    val semester = selectedSemester.ifEmpty { state.currentSemester.ifEmpty { state.selectedSemester } }
    val allGrades = state.allGrades
    var semesterMenu by remember { mutableStateOf(false) }
    val scope = when {
        isGraduateGrades -> "graduate"
        kind == AcademicKind.PLAN || kind == AcademicKind.GRADES && allGrades -> "all"
        else -> semester
    }
    val reading = if (supportsOfficialExams) state.academic[academicKey(kind, scope)] ?: AcademicUi(loading = true) else AcademicUi(loading = false)
    val selectionLoading = reading.loading || kind == AcademicKind.GRADES && state.academic.any { (key, value) -> key.startsWith("GRADES:") && value.loading }
    val semesterName = state.semesters.firstOrNull { it.id == semester }?.name ?: "当前学期"
    val canPickSemester = supportsOfficialExams && !isGraduateGrades && kind != AcademicKind.PLAN && state.semesters.isNotEmpty() && (!allGrades || isExams)
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    LaunchedEffect(kind, scope, supportsOfficialExams, chaoxing.isConnected) {
        if (supportsOfficialExams) {
            model.loadAcademic(kind, scope)
        } else if (isExams && !state.demo && chaoxing.isConnected) {
            model.syncChaoxing(force = false)
        }
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(
                title = { Text(kind.title, fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回") }
                },
                actions = {
                    if (supportsOfficialExams && kind != AcademicKind.PLAN && !isGraduateGrades) {
                        Box {
                            TextButton(
                                onClick = { semesterMenu = true },
                                enabled = !selectionLoading && canPickSemester
                            ) {
                                Text(
                                    if (kind == AcademicKind.GRADES && allGrades) "全部学期" else semesterName,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (canPickSemester) Icon(Icons.Default.ArrowDropDown, "切换学期", Modifier.size(18.dp))
                            }
                            SemesterSplitMenu(
                                expanded = semesterMenu,
                                onDismiss = { semesterMenu = false },
                                semesters = state.semesters,
                                selectedId = semester,
                                enabled = !selectionLoading,
                                onSelect = { term ->
                                    if (!selectionLoading && term.id != semester && (kind != AcademicKind.GRADES || model.gradeSemesterChanged())) {
                                        selectedSemester = term.id
                                    }
                                }
                            )
                        }
                    }
                    if (isExams && !supportsOfficialExams && !state.demo && onOpenChaoxingSync != null) {
                        ChaoxingToolbarButton(chaoxing = chaoxing, onClick = onOpenChaoxingSync)
                    }
                    if (isExams && onEditExam != null) {
                        IconButton(
                            onClick = { onEditExam(null) },
                            modifier = Modifier.testTag("addExamButton")
                        ) {
                            Icon(Icons.Default.Add, "添加考试")
                        }
                    }
                    if (supportsOfficialExams) {
                        IconButton(onClick = { model.loadAcademic(kind, scope, true) }, enabled = !reading.loading) {
                            Icon(Icons.Default.Refresh, "刷新${kind.title}")
                        }
                    }
                },
                scrollBehavior = scrollBehavior
            )
        }
    ) { padding ->
        val isRefreshing = if (supportsOfficialExams) reading.loading else (isExams && chaoxing.isSyncing)
        androidx.compose.material3.pulltorefresh.PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = {
                if (supportsOfficialExams) model.loadAcademic(kind, scope, true)
                else if (isExams && !state.demo && chaoxing.isConnected) model.syncChaoxing(force = true)
            },
            modifier = Modifier.padding(padding).fillMaxSize().testTag("academicRefresh")
        ) {
            ResponsiveWidthBox(modifier = Modifier.fillMaxSize()) {
                Column(Modifier.fillMaxSize()) {
                    LoadingProgress(isRefreshing)
                    if (state.demo) {
                        Text(
                            "示例数据 · 未连接学校账号",
                            Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (kind == AcademicKind.GRADES && !isGraduateGrades) {
                        SingleChoiceSegmentedButtonRow(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)
                        ) {
                            SegmentedButton(
                                selected = !allGrades,
                                onClick = { if (!selectionLoading && allGrades) model.gradeScope(false) },
                                enabled = !selectionLoading,
                                shape = SegmentedButtonDefaults.itemShape(0, 2),
                                label = { Text("学期成绩") }
                            )
                            SegmentedButton(
                                selected = allGrades,
                                onClick = { if (!selectionLoading && !allGrades) model.gradeScope(true) },
                                enabled = !selectionLoading,
                                shape = SegmentedButtonDefaults.itemShape(1, 2),
                                modifier = Modifier.testTag("allGradesScope"),
                                label = { Text("所有学期") }
                            )
                        }
                    }
                    if (isExams && !supportsOfficialExams && !state.demo && onOpenChaoxingSync != null) {
                        val bannerMsg = when {
                            chaoxing.authExpired -> "学习通登录态已失效，点击重新登录后继续同步线上考试与待办"
                            !chaoxing.error.isNullOrBlank() -> "学习通同步失败：${chaoxing.error}"
                            else -> null
                        }
                        bannerMsg?.let { msg ->
                            Surface(
                                onClick = onOpenChaoxingSync,
                                shape = RoundedCornerShape(16.dp),
                                color = if (chaoxing.authExpired) Color(0xFFEA580C).copy(alpha = 0.14f) else MaterialTheme.colorScheme.secondaryContainer,
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)
                            ) {
                                Row(
                                    Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        if (chaoxing.authExpired) Icons.Default.Warning else Icons.Default.Info,
                                        null,
                                        tint = if (chaoxing.authExpired) Color(0xFFEA580C) else MaterialTheme.colorScheme.primary
                                    )
                                    Text(msg, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                                    Text("查看", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                    }
                    reading.error?.let { message ->
                        Card(
                            Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                            shape = RoundedCornerShape(20.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
                        ) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(message, color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodyMedium)
                                if (reading.data != null) Text("正在显示上次保存的数据。", style = MaterialTheme.typography.bodySmall)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (reading.needsLogin) TextButton(onClick = onRelogin) { Text("重新登录") }
                                    else TextButton(onClick = { model.loadAcademic(kind, scope, true) }, enabled = !reading.loading) { Text("重试") }
                                    if (!state.isGraduate) {
                                        TextButton(onClick = onWeb) { Text("在教务网页中查看") }
                                    }
                                }
                            }
                        }
                    }
                    if (supportsOfficialExams && state.showDiagnostics) {
                        Box(Modifier.padding(horizontal = 20.dp)) {
                            DiagnosticExport(kind.title) { diagnosticSummary(state) }
                        }
                    }
                    val data = reading.data
                    if (isExams) {
                        val includesCustom = !supportsOfficialExams || state.currentSemester.isBlank() || semester == state.currentSemester
                        val customItems = if (includesCustom) state.scheduleItems else emptyList()
                        ExamList(
                            officialExams = if (supportsOfficialExams) data?.exams.orEmpty() else emptyList(),
                            scheduleItems = customItems,
                            includeOnlineExams = state.includeOnlineExamInNextExam,
                            supportsOfficialExams = supportsOfficialExams,
                            demo = state.demo,
                            chaoxing = chaoxing,
                            semester = state.semesters.firstOrNull { it.id == semester },
                            fetchedAt = data?.fetchedAt ?: 0L,
                            serverErrorBatches = if (supportsOfficialExams) data?.serverErrorBatches.orEmpty() else emptyList(),
                            onShowOnlineExams = { model.setIncludeOnlineExamInNextExam(true) },
                            onEditExam = { onEditExam?.invoke(it) },
                            onToggleOnlineCompleted = model::toggleScheduleItemCompleted,
                            onOpenChaoxingSync = { onOpenChaoxingSync?.invoke() }
                        )
                    } else if (data == null) {
                        if (!reading.loading && reading.error == null) {
                            Box(Modifier.padding(20.dp)) {
                                EmptyMessage("尚无本地数据", "下拉或点击右上角刷新获取最新内容。")
                            }
                        }
                    } else {
                        when (kind) {
                            AcademicKind.EXAMS -> Unit
                            AcademicKind.GRADES -> data.grades?.let { GradeList(it, "$scope:${state.gradeRevision}", data.fetchedAt, isGraduate = state.isGraduate) }
                            AcademicKind.PLAN -> data.plan?.let { PlanList(it, data.catalog, data.catalogWarning, data.fetchedAt) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ExamList(
    officialExams: List<Exam>,
    scheduleItems: List<ScheduleItem>,
    includeOnlineExams: Boolean,
    supportsOfficialExams: Boolean,
    demo: Boolean,
    chaoxing: ChaoxingUiState,
    semester: Semester?,
    fetchedAt: Long,
    serverErrorBatches: List<String> = emptyList(),
    onShowOnlineExams: () -> Unit,
    onEditExam: (ScheduleItem?) -> Unit,
    onToggleOnlineCompleted: (String) -> Unit,
    onOpenChaoxingSync: () -> Unit
) {
    val dark = isSystemInDarkTheme()
    val examTint = CampusSemanticColors.exam(dark)
    val anchor = runCatching { LocalDate.parse(semester?.startDate?.take(10)) }.getOrNull() ?: schoolToday()
    var now by remember { mutableStateOf(java.time.ZonedDateTime.now(SchoolZone)) }
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_RESUME) { now = java.time.ZonedDateTime.now(SchoolZone) }
    LaunchedEffect(Unit) { while (true) { now = java.time.ZonedDateTime.now(SchoolZone); kotlinx.coroutines.delay(30_000) } }
    val nowMillis = now.toInstant().toEpochMilli()

    val allMerged = remember(officialExams, scheduleItems) {
        ScheduleAggregator.mergedExamItems(officialExams, scheduleItems)
    }
    val hiddenOnlineExamCount = remember(allMerged, includeOnlineExams) {
        if (includeOnlineExams) 0 else allMerged.count { it.isOnline }
    }
    val visibleItems = remember(allMerged, includeOnlineExams) {
        allMerged.filter { includeOnlineExams || !it.isOnline }
    }

    val upcoming = remember(visibleItems, anchor, nowMillis) {
        visibleItems
            .filter { !it.isEnded(nowMillis, anchor) && it.exam.date(anchor) != null }
            .sortedWith(compareBy<ExamDisplayItem>({ it.startMillis(anchor) ?: Long.MAX_VALUE }, { it.exam.time }, { it.exam.course }))
    }
    val nextExam = upcoming.firstOrNull()
    val laterByDate = remember(upcoming, nextExam, anchor) {
        upcoming.drop(if (nextExam != null) 1 else 0).groupBy { it.exam.date(anchor) }
    }
    val pendingExams = remember(visibleItems, anchor) {
        visibleItems.filter { it.exam.date(anchor) == null && !it.isCompleted }
    }
    val completedExams = remember(visibleItems, anchor, nowMillis) {
        visibleItems.filter {
            it.isEnded(nowMillis, anchor) || (it.isCompleted && it.exam.date(anchor) == null)
        }.sortedWith(compareByDescending<ExamDisplayItem> { it.startMillis(anchor) ?: 0L }.thenBy { it.exam.course })
    }
    var showCompleted by rememberSaveable { mutableStateOf(false) }

    LazyColumn(
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxSize().testTag("examsList")
    ) {
        if (serverErrorBatches.isNotEmpty()) {
            item(key = "serverErrorBatches") {
                val warnTint = CampusSemanticColors.electricity(dark)
                ContentCard(modifier = Modifier.fillMaxWidth(), tint = warnTint) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        CardHeader(
                            title = "学校服务器内部错误（${serverErrorBatches.joinToString("、")}）",
                            icon = Icons.Default.WarningAmber,
                            tint = warnTint
                        )
                        Text(
                            text = "该批次暂未排定或教务模板异常，其余批次与已保存缓存不受影响。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
        if (visibleItems.isEmpty()) {
            item {
                if (hiddenOnlineExamCount > 0) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        EmptyMessage(
                            "有 $hiddenOnlineExamCount 场线上考试未在此显示",
                            "当前未开启「考试安排显示线上考试」，仅在日程与待办中展示。"
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(onClick = onShowOnlineExams) { Text("显示线上考试") }
                            OutlinedButton(onClick = { onEditExam(null) }) { Text("添加考试") }
                        }
                    }
                } else {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        EmptyMessage(
                            "还没有考试安排",
                            if (supportsOfficialExams) {
                                "学校排考后会出现在这里，也可点击右上角 + 添加四六级或线上考试。"
                            } else {
                                "可点击右上角 + 手动添加考试，或同步学习通自动获取线上考试。"
                            }
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(onClick = { onEditExam(null) }) { Text("添加考试") }
                            if (!supportsOfficialExams && !demo && !chaoxing.isConnected) {
                                OutlinedButton(onClick = onOpenChaoxingSync) { Text("同步学习通线上考试") }
                            }
                        }
                    }
                }
            }
        } else {
            nextExam?.let { item ->
                val exam = item.exam
                item(key = "next:${item.id}") {
                    ContentCard(
                        onClick = item.scheduleItem?.let { s -> ({ onEditExam(s) }) },
                        modifier = Modifier.fillMaxWidth(),
                        tint = examTint
                    ) {
                        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Icon(Icons.Default.Description, null, tint = examTint, modifier = Modifier.size(16.dp))
                                    Text("下一场考试", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    if (item.isCustom) {
                                        ExamTypeBadge(isOnline = item.isOnline)
                                    }
                                }
                                val remaining = exam.remainingText(anchor, now)
                                if (remaining.isNotEmpty()) {
                                    StatusPill(
                                        text = remaining,
                                        color = examTint,
                                        modifier = Modifier.testTag("examCountdown:${exam.id}")
                                    )
                                }
                            }
                            Text(exam.course.ifBlank { exam.name.ifBlank { "考试" } }, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                            Text(exam.time.ifEmpty { "考试时间待公布" }, style = MaterialTheme.typography.bodyMedium)
                            val placePrefix = if (item.isOnline) "平台：" else "考场："
                            val seatSuffix = if (!item.isOnline && exam.seat.isNotBlank()) " · 座位 ${exam.seat}" else ""
                            Text(
                                "$placePrefix${exam.room.ifEmpty { "待公布" }}$seatSuffix",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (exam.name.isNotBlank()) Text(exam.name, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (exam.note.isNotBlank()) Text(exam.note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }

            laterByDate.forEach { (date, list) ->
                item(key = "date:$date") {
                    GroupedSection(title = "$date · ${list.size} 场") {
                        list.forEach { item ->
                            item { shape ->
                                ExamRow(
                                    item = item,
                                    anchor = anchor,
                                    now = now,
                                    shape = shape,
                                    onClick = item.scheduleItem?.let { s -> ({ onEditExam(s) }) },
                                    onToggleOnlineCompleted = item.scheduleItem?.takeIf { item.isOnline }?.let { s -> ({ onToggleOnlineCompleted(s.id) }) }
                                )
                            }
                        }
                    }
                }
            }

            if (pendingExams.isNotEmpty()) {
                item(key = "pending") {
                    GroupedSection(title = "时间待定 · ${pendingExams.size} 场") {
                        pendingExams.forEach { item ->
                            item { shape ->
                                ExamRow(
                                    item = item,
                                    anchor = anchor,
                                    now = now,
                                    shape = shape,
                                    onClick = item.scheduleItem?.let { s -> ({ onEditExam(s) }) },
                                    onToggleOnlineCompleted = item.scheduleItem?.takeIf { item.isOnline }?.let { s -> ({ onToggleOnlineCompleted(s.id) }) }
                                )
                            }
                        }
                    }
                }
            }

            if (completedExams.isNotEmpty()) {
                item(key = "completed") {
                    GroupedSection {
                        item { shape ->
                            Surface(
                                shape = shape,
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth().clip(shape).clickable { showCompleted = !showCompleted }
                            ) {
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("已结束 (${completedExams.size} 场)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
                                    Icon(if (showCompleted) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null)
                                }
                            }
                        }
                        if (showCompleted) {
                            completedExams.forEach { item ->
                                item { shape ->
                                    ExamRow(
                                        item = item,
                                        anchor = anchor,
                                        now = now,
                                        shape = shape,
                                        muted = true,
                                        onClick = item.scheduleItem?.let { s -> ({ onEditExam(s) }) },
                                        onToggleOnlineCompleted = item.scheduleItem?.takeIf { item.isOnline }?.let { s -> ({ onToggleOnlineCompleted(s.id) }) }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        if (supportsOfficialExams && fetchedAt > 0L) {
            item {
                Text(
                    "更新于 ${updated(fetchedAt)} · 可离线查看",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 4.dp, bottom = 8.dp)
                )
            }
        }
    }
}

@Composable
private fun ExamTypeBadge(isOnline: Boolean) {
    val color = if (isOnline) Color(0xFF0D9488) else Color(0xFF5B65DC)
    Surface(shape = RoundedCornerShape(999.dp), color = color.copy(alpha = 0.14f)) {
        Text(
            if (isOnline) "线上" else "自定义",
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelSmall,
            color = color
        )
    }
}

@Composable
private fun ExamRow(
    item: ExamDisplayItem,
    anchor: LocalDate,
    now: java.time.ZonedDateTime,
    shape: androidx.compose.ui.graphics.Shape,
    muted: Boolean = false,
    onClick: (() -> Unit)? = null,
    onToggleOnlineCompleted: (() -> Unit)? = null
) {
    val exam = item.exam
    Surface(
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clip(shape).clickable(onClick = onClick) else Modifier)
    ) {
        Row(
            Modifier.fillMaxWidth().padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        exam.course.ifBlank { exam.name.ifBlank { "考试" } },
                        Modifier.weight(1f, fill = false),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Medium,
                        textDecoration = if (item.isCompleted) TextDecoration.LineThrough else TextDecoration.None,
                        color = if (muted) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
                    )
                    if (item.isCustom) {
                        ExamTypeBadge(isOnline = item.isOnline)
                    }
                    Spacer(Modifier.weight(1f))
                    val remaining = exam.remainingText(anchor, now)
                    if (remaining.isNotEmpty() && !item.isCompleted) {
                        Text(
                            remaining,
                            modifier = Modifier.testTag("examCountdown:${exam.id}"),
                            style = MaterialTheme.typography.labelMedium,
                            color = if (muted) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary
                        )
                    }
                }
                Text(exam.time.ifEmpty { "考试时间待公布" }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                val placePrefix = if (item.isOnline) "平台：" else "考场："
                val seatSuffix = if (!item.isOnline && exam.seat.isNotBlank()) " · 座位 ${exam.seat}" else ""
                Text(
                    "$placePrefix${exam.room.ifEmpty { "待公布" }}$seatSuffix",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (exam.name.isNotBlank()) Text(exam.name, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (exam.note.isNotBlank()) Text(exam.note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (onToggleOnlineCompleted != null) {
                DeadlineCheckCircle(
                    checked = item.isCompleted,
                    accent = Color(0xFF0D9488),
                    onToggle = onToggleOnlineCompleted
                )
            }
        }
    }
}

@Composable
private fun GradeList(page: GradePage, scope: String, fetchedAt: Long, isGraduate: Boolean = false) {
    var search by rememberSaveable { mutableStateOf("") }
    val filtered = remember(page.grades, search) { page.grades.filter { search.isBlank() || matchesCourse(it.course, it.code, search) } }
    val weighted = page.grades.mapNotNull { g ->
        val credit = g.credit.toDoubleOrNull()
        val point = g.gpa.toDoubleOrNull()
        if (credit != null && credit > 0 && point != null) credit to point else null
    }
    val gpa = page.summary.gpa ?: weighted.takeIf { it.isNotEmpty() }?.let { entries -> entries.sumOf { it.first * it.second } / entries.sumOf { it.first } }

    val dark = isSystemInDarkTheme()
    val gradeTint = CampusSemanticColors.grade(dark)
    LazyColumn(
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxSize().testTag("gradesList")
    ) {
        if (search.isBlank()) {
            item {
                ContentCard(
                    modifier = Modifier.fillMaxWidth(),
                    tint = gradeTint
                ) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        CardHeader(
                            title = if (isGraduate) "已修学分" else "成绩概览",
                            icon = Icons.Default.Assessment,
                            tint = gradeTint
                        )
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Bottom
                        ) {
                            if (isGraduate) {
                                val totalCredits = page.summary.credits ?: page.grades.sumOf { it.credit.toDoubleOrNull() ?: 0.0 }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(number(totalCredits), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
                                    Text("数据取自研究生管理信息系统", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text("${page.summary.count ?: page.grades.size} 门", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                                    Text("已出成绩课程", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            } else {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(gpa?.let(::number) ?: "—", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
                                    Text(
                                        if (page.summary.gpa != null) "来自教务系统汇总" else "按学分加权计算",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text("${page.summary.count ?: page.grades.size} 门", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        "${number(page.summary.credits ?: page.grades.sumOf { it.credit.toDoubleOrNull() ?: 0.0 })} 学分",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        item {
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                singleLine = true,
                shape = CircleShape,
                placeholder = { Text("搜索课程或课程号") },
                leadingIcon = { Icon(Icons.Default.Search, null) },
                trailingIcon = if (search.isNotBlank()) ({ IconButton(onClick = { search = "" }) { Icon(Icons.Default.Close, "清除") } }) else null,
                modifier = Modifier.fillMaxWidth().testTag("gradeSearch")
            )
        }
        if (filtered.isEmpty()) {
            item { EmptyMessage(if (page.grades.isEmpty()) "当前范围暂无成绩" else "没有匹配的课程", "可切换学期或调整搜索内容。") }
        } else {
            item {
                GroupedSection(title = if (search.isBlank()) "课程成绩 · ${filtered.size} 门" else "搜索结果 · ${filtered.size} 门") {
                    filtered.forEach { grade ->
                        item { shape ->
                            var expanded by rememberSaveable(scope, grade.id) { mutableStateOf(false) }
                            val clickableMod = if (grade.parts.isNotEmpty()) Modifier.clip(shape).clickable { expanded = !expanded } else Modifier
                            Surface(
                                shape = shape,
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth().then(clickableMod)
                            ) {
                                Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                            Text(grade.course, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
                                            val meta = if (isGraduate) {
                                                listOf(
                                                    grade.term,
                                                    grade.code,
                                                    grade.credit.takeIf { it.isNotBlank() }?.let { "$it 学分" }.orEmpty()
                                                ).filter(String::isNotBlank).joinToString(" · ")
                                            } else {
                                                listOf(
                                                    grade.term,
                                                    grade.credit.takeIf { it.isNotBlank() }?.let { "$it 学分" }.orEmpty(),
                                                    grade.code
                                                ).filter(String::isNotBlank).joinToString(" · ")
                                            }
                                            if (meta.isNotBlank()) {
                                                Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                        }
                                        Column(horizontalAlignment = Alignment.End) {
                                            Text(
                                                grade.score.ifEmpty { "未公布" },
                                                style = MaterialTheme.typography.titleLarge,
                                                color = MaterialTheme.colorScheme.primary,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            if (grade.gpa.isNotBlank()) {
                                                Text("绩点 ${grade.gpa}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                        }
                                    }
                                    if (grade.parts.isNotEmpty()) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Text(
                                                if (expanded) "收起分项成绩" else "分项成绩",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                            Icon(
                                                if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                                null,
                                                Modifier.size(16.dp),
                                                tint = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                        Reveal(expanded) {
                                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                grade.parts.forEach { part ->
                                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                                        Text(part.name, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                        Text(part.score, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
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
        item {
            Text(
                "更新于 ${updated(fetchedAt)} · 可离线查看",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp, bottom = 8.dp)
            )
        }
    }
}

@Composable
private fun PlanList(plan: StudyPlan, catalog: List<CourseInfo>, warning: String?, fetchedAt: Long) {
    var query by rememberSaveable { mutableStateOf("") }
    var term by rememberSaveable { mutableStateOf("") }
    var termMenu by remember { mutableStateOf(false) }
    val terms = remember(catalog) { catalog.map { it.term }.filter(String::isNotBlank).distinct().sortedWith(compareBy({ it.toIntOrNull() ?: Int.MAX_VALUE }, { it })) }
    val byCode = remember(catalog) { catalog.filter { it.code.isNotBlank() }.associateBy { it.code } }
    val byName = remember(catalog) { catalog.associateBy { it.name } }
    fun info(course: PlanCourse) = byCode[course.code] ?: byName[course.name]
    fun matches(course: PlanCourse): Boolean = (query.isBlank() || matchesCourse(course.name, course.code, query)) && (term.isBlank() || info(course)?.term == term)
    val rows = remember(plan, query, term, catalog) { plan.sections.flatMap { it.allCourses() }.filter(::matches) }

    val dark = isSystemInDarkTheme()
    val planTint = CampusSemanticColors.plan(dark)
    val harmonizedPlan = rememberHarmonizedSemantic(planTint)
    LazyColumn(
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxSize().testTag("planList")
    ) {
        item {
            ContentCard(
                modifier = Modifier.fillMaxWidth(),
                tint = planTint
            ) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    CardHeader(
                        title = "毕业学分",
                        icon = Icons.Default.School,
                        tint = planTint
                    )
                    Text("${number(plan.earned)} / ${number(plan.required)}", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
                    ExpressiveLinearProgress(
                        progress = { if (plan.required > 0) (plan.earned / plan.required).toFloat().coerceIn(0f, 1f) else 0f },
                        modifier = Modifier.fillMaxWidth(),
                        color = harmonizedPlan,
                        trackColor = harmonizedPlan.copy(alpha = 0.18f)
                    )
                    Text(
                        "还差 ${number((plan.required - plan.earned).coerceAtLeast(0.0))} 学分${if (plan.gpa.isNotBlank()) " · GPA ${plan.gpa}" else ""}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (plan.major.isNotBlank()) Text(plan.major, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (warning != null) item { InfoPanel(warning) }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    shape = CircleShape,
                    placeholder = { Text("搜索计划课程") },
                    leadingIcon = { Icon(Icons.Default.Search, null) },
                    singleLine = true,
                    modifier = Modifier.weight(1f).testTag("planSearch")
                )
                Box {
                    FilterChip(
                        selected = term.isNotBlank(),
                        onClick = { termMenu = true },
                        label = { Text(if (term.isBlank()) "学期" else "第${term}学期") },
                        trailingIcon = { Icon(Icons.Default.ArrowDropDown, null, Modifier.size(18.dp)) }
                    )
                    DropdownMenu(termMenu, { termMenu = false }) {
                        DropdownMenuItem(text = { Text("全部开课学期") }, onClick = { term = ""; termMenu = false })
                        terms.forEach { value -> DropdownMenuItem(text = { Text("开课学期 $value") }, onClick = { term = value; termMenu = false }) }
                    }
                }
            }
        }
        if (query.isNotBlank() || term.isNotBlank()) {
            item {
                GroupedSection(title = "找到 ${rows.size} 门课程") {
                    rows.forEach { course ->
                        item { shape -> PlanCourseRow(course, info(course), shape) }
                    }
                }
            }
        } else {
            items(plan.sections, key = { it.id }) { section -> PlanModule(section, byCode, byName) }
        }
        item {
            Text(
                "更新于 ${updated(fetchedAt)} · 可离线查看",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp, bottom = 8.dp)
            )
        }
    }
}

@Composable
private fun PlanModule(section: PlanSection, byCode: Map<String, CourseInfo>, byName: Map<String, CourseInfo>) {
    var expanded by rememberSaveable(section.id) { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        ContentCard(onClick = { expanded = !expanded }, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(section.title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
                    Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text("${number(section.earned)} / ${number(section.required)} 学分 · ${section.allCourses().size} 门课程", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                LinearProgressIndicator(
                    progress = { if (section.required > 0) (section.earned / section.required).toFloat().coerceIn(0f, 1f) else 0f },
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(999.dp))
                )
            }
        }
        Reveal(expanded) {
            Column(Modifier.padding(start = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (section.courses.isNotEmpty()) {
                    GroupedSection {
                        section.courses.forEach { course ->
                            item { shape -> PlanCourseRow(course, byCode[course.code] ?: byName[course.name], shape) }
                        }
                    }
                }
                section.children.forEach { child -> PlanModule(child, byCode, byName) }
            }
        }
    }
}

@Composable
private fun PlanCourseRow(course: PlanCourse, info: CourseInfo?, shape: androidx.compose.ui.graphics.Shape) {
    Surface(shape = shape, color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(course.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                val meta = listOf(
                    info?.nature.orEmpty(),
                    info?.hours?.takeIf(String::isNotBlank)?.let { "$it 学时" }.orEmpty(),
                    info?.term?.takeIf(String::isNotBlank)?.let { "第${it}学期" }.orEmpty(),
                    course.code
                ).filter(String::isNotBlank).joinToString(" · ")
                if (meta.isNotBlank()) Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    if (course.score.isNotBlank()) course.score else if (course.passed) "已通过" else "未完成",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = if (course.passed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text("${number(course.earned)}/${number(course.required)} 学分", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun EmptyMessage(title: String, detail: String) {
    EmptyState(title, detail, Icons.Default.School)
}
