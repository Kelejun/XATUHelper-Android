package com.xatune.app.ui

import androidx.compose.foundation.background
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
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme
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
    val scrollBehavior = MiuixScrollBehavior()

    LaunchedEffect(kind, scope, supportsOfficialExams, chaoxing.isConnected) {
        if (supportsOfficialExams) {
            model.loadAcademic(kind, scope)
        } else if (isExams && !state.demo && chaoxing.isConnected) {
            model.syncChaoxing(force = false)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = kind.title,
                navigationIcon = {
                    AppBackIconButton(onClick = onBack)
                },
                actions = {
                    if (supportsOfficialExams && kind != AcademicKind.PLAN && !isGraduateGrades) {
                        Box {
                            val pickerEnabled = !selectionLoading && canPickSemester
                            val pickerColor = if (pickerEnabled) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.disabledOnSurface
                            AppTextActionButton(
                                onClick = { semesterMenu = true },
                                enabled = pickerEnabled
                            ) {
                                Text(
                                    if (kind == AcademicKind.GRADES && allGrades) "全部学期" else semesterName,
                                    color = pickerColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (canPickSemester) Icon(Icons.Default.ArrowDropDown, "切换学期", Modifier.size(18.dp), tint = pickerColor)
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
                            Icon(Icons.Default.Add, "添加考试", tint = MiuixTheme.colorScheme.onSurface)
                        }
                    }
                    if (supportsOfficialExams) {
                        IconButton(onClick = { model.loadAcademic(kind, scope, true) }, enabled = !reading.loading) {
                            Icon(
                                Icons.Default.Refresh,
                                "刷新${kind.title}",
                                tint = if (!reading.loading) MiuixTheme.colorScheme.onSurface else MiuixTheme.colorScheme.disabledOnSurface
                            )
                        }
                    }
                },
                scrollBehavior = scrollBehavior
            )
        }
    ) { padding ->
        val isRefreshing = if (supportsOfficialExams) reading.loading else (isExams && chaoxing.isSyncing)
        AppPullToRefresh(
            isRefreshing = isRefreshing,
            onRefresh = {
                if (supportsOfficialExams) model.loadAcademic(kind, scope, true)
                else if (isExams && !state.demo && chaoxing.isConnected) model.syncChaoxing(force = true)
            },
            topAppBarScrollBehavior = scrollBehavior,
            modifier = Modifier.padding(padding).fillMaxSize().testTag("academicRefresh")
        ) {
            ResponsiveWidthBox(
                modifier = Modifier
                    .fillMaxSize()
                    .nestedScroll(scrollBehavior.nestedScrollConnection)
            ) {
                Column(Modifier.fillMaxSize()) {
                    LoadingProgress(isRefreshing)
                    if (state.demo) {
                        Text(
                            "示例数据 · 未连接学校账号",
                            Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                        )
                    }
                    if (kind == AcademicKind.GRADES && !isGraduateGrades) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 8.dp)
                                .height(40.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MiuixTheme.colorScheme.secondaryVariant)
                                .padding(4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            val termSelected = !allGrades
                            Surface(
                                onClick = { if (!selectionLoading && allGrades) model.gradeScope(false) },
                                enabled = !selectionLoading,
                                shape = RoundedCornerShape(9.dp),
                                color = if (termSelected) MiuixTheme.colorScheme.surfaceContainer else Color.Transparent,
                                modifier = Modifier.weight(1f).fillMaxHeight()
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        "学期成绩",
                                        style = MiuixTheme.textStyles.body2,
                                        fontWeight = if (termSelected) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (termSelected) MiuixTheme.colorScheme.onSurface else MiuixTheme.colorScheme.onSurfaceVariantSummary
                                    )
                                }
                            }
                            Surface(
                                onClick = { if (!selectionLoading && !allGrades) model.gradeScope(true) },
                                enabled = !selectionLoading,
                                shape = RoundedCornerShape(9.dp),
                                color = if (allGrades) MiuixTheme.colorScheme.surfaceContainer else Color.Transparent,
                                modifier = Modifier.weight(1f).fillMaxHeight().testTag("allGradesScope")
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        "所有学期",
                                        style = MiuixTheme.textStyles.body2,
                                        fontWeight = if (allGrades) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (allGrades) MiuixTheme.colorScheme.onSurface else MiuixTheme.colorScheme.onSurfaceVariantSummary
                                    )
                                }
                            }
                        }
                    }
                    if (isExams && !supportsOfficialExams && !state.demo && onOpenChaoxingSync != null) {
                        val bannerMsg = when {
                            chaoxing.authExpired -> "学习通登录态已失效，点击重新登录后继续同步线上考试与待办"
                            !chaoxing.error.isNullOrBlank() -> "学习通同步失败：${chaoxing.error}"
                            else -> null
                        }
                        bannerMsg?.let { msg ->
                            val dark = isSystemInDarkTheme()
                            val bannerTint = rememberHarmonizedSemantic(
                                if (chaoxing.authExpired) CampusSemanticColors.warning(dark)
                                else CampusSemanticColors.onlineStudy(dark)
                            )
                            ContentCard(
                                onClick = onOpenChaoxingSync,
                                tint = bannerTint,
                                cornerRadius = 16.dp,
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
                                        tint = bannerTint
                                    )
                                    Text(msg, modifier = Modifier.weight(1f), style = MiuixTheme.textStyles.footnote1)
                                    Text("查看", style = MiuixTheme.textStyles.footnote1, fontWeight = FontWeight.SemiBold, color = bannerTint)
                                }
                            }
                        }
                    }
                    reading.error?.let { message ->
                        Surface(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                            shape = RoundedCornerShape(20.dp),
                            color = MiuixTheme.colorScheme.errorContainer
                        ) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(message, color = MiuixTheme.colorScheme.onErrorContainer, style = MiuixTheme.textStyles.body2)
                                if (reading.data != null) Text("正在显示上次保存的数据。", style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onErrorContainer.copy(alpha = 0.85f))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    val btnColor = MiuixTheme.colorScheme.onErrorContainer
                                    if (reading.needsLogin) AppTextActionButton(onClick = onRelogin, contentColor = btnColor) { Text("重新登录", color = btnColor) }
                                    else AppTextActionButton(onClick = { model.loadAcademic(kind, scope, true) }, enabled = !reading.loading, contentColor = btnColor) { Text("重试", color = if (!reading.loading) btnColor else btnColor.copy(alpha = 0.45f)) }
                                    if (!state.isGraduate) {
                                        AppTextActionButton(onClick = onWeb, contentColor = btnColor) { Text("在教务网页中查看", color = btnColor) }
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
    val examTint = rememberHarmonizedSemantic(CampusSemanticColors.exam(dark))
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
        state = rememberPersistedLazyListState("academic:exams"),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxSize().testTag("examsList")
    ) {
        if (serverErrorBatches.isNotEmpty()) {
            item(key = "serverErrorBatches") {
                val warnTint = rememberHarmonizedSemantic(CampusSemanticColors.electricity(dark))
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
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                        )
                    }
                }
            }
        }
        if (visibleItems.isEmpty()) {
            item {
                if (hiddenOnlineExamCount > 0) {
                    EmptyState(
                        title = "有 $hiddenOnlineExamCount 场线上考试未在此显示",
                        detail = "当前未开启「考试安排显示线上考试」，仅在日程与待办中展示。",
                        icon = Icons.Default.Description,
                        tint = examTint,
                        primaryActionLabel = "显示线上考试",
                        onPrimaryAction = onShowOnlineExams,
                        secondaryActionLabel = "添加考试",
                        onSecondaryAction = { onEditExam(null) }
                    )
                } else {
                    EmptyState(
                        title = "还没有考试安排",
                        detail = if (supportsOfficialExams) {
                            "学校排考后会出现在这里，也可点击右上角 + 添加四六级或线上考试。"
                        } else {
                            "可点击右上角 + 手动添加考试，或同步学习通自动获取线上考试。"
                        },
                        icon = Icons.Default.Description,
                        tint = examTint,
                        primaryActionLabel = "添加考试",
                        onPrimaryAction = { onEditExam(null) },
                        secondaryActionLabel = if (!supportsOfficialExams && !demo && !chaoxing.isConnected) "同步学习通线上考试" else null,
                        onSecondaryAction = onOpenChaoxingSync
                    )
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
                                    Text("下一场考试", style = MiuixTheme.textStyles.subtitle, fontWeight = FontWeight.SemiBold, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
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
                            Text(exam.course.ifBlank { exam.name.ifBlank { "考试" } }, style = MiuixTheme.textStyles.title3, fontWeight = FontWeight.SemiBold)
                            Text(exam.time.ifEmpty { "考试时间待公布" }, style = MiuixTheme.textStyles.body2)
                            val placePrefix = if (item.isOnline) "平台：" else "考场："
                            val seatSuffix = if (!item.isOnline && exam.seat.isNotBlank()) " · 座位 ${exam.seat}" else ""
                            Text(
                                "$placePrefix${exam.room.ifEmpty { "待公布" }}$seatSuffix",
                                style = MiuixTheme.textStyles.body2,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                            )
                            if (exam.name.isNotBlank()) Text(exam.name, style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                            if (exam.note.isNotBlank()) Text(exam.note, style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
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
                                color = MiuixTheme.colorScheme.surfaceContainer,
                                modifier = Modifier.fillMaxWidth().clip(shape).clickable { showCompleted = !showCompleted }
                            ) {
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("已结束 (${completedExams.size} 场)", style = MiuixTheme.textStyles.subtitle, fontWeight = FontWeight.Medium)
                                    ExpressiveChevron(expanded = showCompleted)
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
                    style = MiuixTheme.textStyles.footnote2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(start = 4.dp, bottom = 8.dp)
                )
            }
        }
    }
}

@Composable
private fun ExamTypeBadge(isOnline: Boolean) {
    val dark = isSystemInDarkTheme()
    val color = rememberHarmonizedSemantic(
        if (isOnline) CampusSemanticColors.onlineStudy(dark) else CampusSemanticColors.exam(dark)
    )
    StatusPill(text = if (isOnline) "线上" else "自定义", color = color)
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
    val dark = isSystemInDarkTheme()
    val examTint = rememberHarmonizedSemantic(CampusSemanticColors.exam(dark))
    val onlineStudyTint = rememberHarmonizedSemantic(CampusSemanticColors.onlineStudy(dark))
    val exam = item.exam
    Surface(
        shape = shape,
        color = MiuixTheme.colorScheme.surfaceContainer,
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
                        style = MiuixTheme.textStyles.headline1,
                        fontWeight = FontWeight.Medium,
                        textDecoration = if (item.isCompleted) TextDecoration.LineThrough else TextDecoration.None,
                        color = if (muted) MiuixTheme.colorScheme.onSurfaceVariantSummary else MiuixTheme.colorScheme.onSurface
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
                            style = MiuixTheme.textStyles.footnote1,
                            fontWeight = FontWeight.SemiBold,
                            color = if (muted) MiuixTheme.colorScheme.onSurfaceVariantSummary else examTint
                        )
                    }
                }
                Text(exam.time.ifEmpty { "考试时间待公布" }, style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                val placePrefix = if (item.isOnline) "平台：" else "考场："
                val seatSuffix = if (!item.isOnline && exam.seat.isNotBlank()) " · 座位 ${exam.seat}" else ""
                Text(
                    "$placePrefix${exam.room.ifEmpty { "待公布" }}$seatSuffix",
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                )
                if (exam.name.isNotBlank()) Text(exam.name, style = MiuixTheme.textStyles.footnote2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                if (exam.note.isNotBlank()) Text(exam.note, style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            }
            if (onToggleOnlineCompleted != null) {
                DeadlineCheckCircle(
                    checked = item.isCompleted,
                    accent = onlineStudyTint,
                    uncheckedTint = onlineStudyTint.copy(alpha = 0.8f),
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
    val gradeTint = rememberHarmonizedSemantic(CampusSemanticColors.grade(dark))
    LazyColumn(
        state = rememberPersistedLazyListState("academic:grades"),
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
                                    Text(number(totalCredits), style = MiuixTheme.textStyles.title1, fontWeight = FontWeight.Bold)
                                    Text("数据取自研究生管理信息系统", style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                                }
                                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text("${page.summary.count ?: page.grades.size} 门", style = MiuixTheme.textStyles.title4, fontWeight = FontWeight.SemiBold)
                                    Text("已出成绩课程", style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                                }
                            } else {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(gpa?.let(::number) ?: "—", style = MiuixTheme.textStyles.title1, fontWeight = FontWeight.Bold)
                                    Text(
                                        if (page.summary.gpa != null) "来自教务系统汇总" else "按学分加权计算",
                                        style = MiuixTheme.textStyles.footnote1,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                    )
                                }
                                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text("${page.summary.count ?: page.grades.size} 门", style = MiuixTheme.textStyles.title4, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        "${number(page.summary.credits ?: page.grades.sumOf { it.credit.toDoubleOrNull() ?: 0.0 })} 学分",
                                        style = MiuixTheme.textStyles.footnote1,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        item {
            SearchCapsuleBar(
                value = search,
                onValueChange = { search = it },
                placeholder = "搜索课程或课程号",
                modifier = Modifier.testTag("gradeSearch")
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
                                color = MiuixTheme.colorScheme.surfaceContainer,
                                modifier = Modifier.fillMaxWidth().then(clickableMod)
                            ) {
                                Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                            Text(grade.course, style = MiuixTheme.textStyles.headline1, fontWeight = FontWeight.Medium)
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
                                                Text(meta, style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                                            }
                                        }
                                        Column(horizontalAlignment = Alignment.End) {
                                            Text(
                                                grade.score.ifEmpty { "未公布" },
                                                style = MiuixTheme.textStyles.title4,
                                                color = rememberHarmonizedSemantic(gradeTint),
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            if (grade.gpa.isNotBlank()) {
                                                Text("绩点 ${grade.gpa}", style = MiuixTheme.textStyles.footnote2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                                            }
                                        }
                                    }
                                    if (grade.parts.isNotEmpty()) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(
                                                if (expanded) "收起分项成绩" else "分项成绩",
                                                style = MiuixTheme.textStyles.footnote1,
                                                color = rememberHarmonizedSemantic(gradeTint)
                                            )
                                            ExpressiveChevron(
                                                expanded = expanded,
                                                tint = rememberHarmonizedSemantic(gradeTint),
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                        ExpressiveExpandVisibility(expanded) {
                                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                grade.parts.forEach { part ->
                                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                                        Text(part.name, style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                                                        Text(part.score, style = MiuixTheme.textStyles.footnote1, fontWeight = FontWeight.Medium)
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
                style = MiuixTheme.textStyles.footnote2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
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
        state = rememberPersistedLazyListState("academic:plan"),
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
                    Text("${number(plan.earned)} / ${number(plan.required)}", style = MiuixTheme.textStyles.title1, fontWeight = FontWeight.Bold)
                    ExpressiveLinearProgress(
                        progress = { if (plan.required > 0) (plan.earned / plan.required).toFloat().coerceIn(0f, 1f) else 0f },
                        modifier = Modifier.fillMaxWidth(),
                        color = harmonizedPlan,
                        trackColor = harmonizedPlan.copy(alpha = 0.18f)
                    )
                    Text(
                        "还差 ${number((plan.required - plan.earned).coerceAtLeast(0.0))} 学分${if (plan.gpa.isNotBlank()) " · GPA ${plan.gpa}" else ""}",
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                    if (plan.major.isNotBlank()) Text(plan.major, style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                }
            }
        }
        if (warning != null) item { InfoPanel(warning) }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                SearchCapsuleBar(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = "搜索计划课程",
                    modifier = Modifier.weight(1f).testTag("planSearch")
                )
                Box {
                    SemanticFilterPill(
                        label = if (term.isBlank()) "学期" else "第${term}学期",
                        selected = term.isNotBlank(),
                        tint = planTint,
                        leadingIcon = Icons.Default.ArrowDropDown,
                        onClick = { termMenu = true }
                    )
                    AppDropdownMenu(termMenu, { termMenu = false }) {
                        AppDropdownMenuItem(text = "全部开课学期", selected = term.isBlank(), onClick = { term = ""; termMenu = false })
                        terms.forEach { value -> AppDropdownMenuItem(text = "开课学期 $value", selected = term == value, onClick = { term = value; termMenu = false }) }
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
                style = MiuixTheme.textStyles.footnote2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(start = 4.dp, bottom = 8.dp)
            )
        }
    }
}

@Composable
private fun PlanModule(section: PlanSection, byCode: Map<String, CourseInfo>, byName: Map<String, CourseInfo>) {
    val dark = isSystemInDarkTheme()
    val harmonizedPlan = rememberHarmonizedSemantic(CampusSemanticColors.plan(dark))
    var expanded by rememberSaveable(section.id) { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        ContentCard(onClick = { expanded = !expanded }, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(section.title, Modifier.weight(1f), style = MiuixTheme.textStyles.headline1, fontWeight = FontWeight.Medium)
                    ExpressiveChevron(expanded = expanded)
                }
                Text("${number(section.earned)} / ${number(section.required)} 学分 · ${section.allCourses().size} 门课程", style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                ExpressiveLinearProgress(
                    progress = { if (section.required > 0) (section.earned / section.required).toFloat().coerceIn(0f, 1f) else 0f },
                    modifier = Modifier.fillMaxWidth(),
                    color = harmonizedPlan,
                    trackColor = harmonizedPlan.copy(alpha = 0.16f)
                )
            }
        }
        ExpressiveExpandVisibility(expanded) {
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
    val dark = isSystemInDarkTheme()
    val harmonizedPlan = rememberHarmonizedSemantic(CampusSemanticColors.plan(dark))
    Surface(shape = shape, color = MiuixTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(course.name, style = MiuixTheme.textStyles.body1, fontWeight = FontWeight.Medium)
                val meta = listOf(
                    info?.nature.orEmpty(),
                    info?.hours?.takeIf(String::isNotBlank)?.let { "$it 学时" }.orEmpty(),
                    info?.term?.takeIf(String::isNotBlank)?.let { "第${it}学期" }.orEmpty(),
                    course.code
                ).filter(String::isNotBlank).joinToString(" · ")
                if (meta.isNotBlank()) Text(meta, style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    if (course.score.isNotBlank()) course.score else if (course.passed) "已通过" else "未完成",
                    style = MiuixTheme.textStyles.subtitle,
                    fontWeight = FontWeight.SemiBold,
                    color = if (course.passed) harmonizedPlan else MiuixTheme.colorScheme.onSurfaceVariantSummary
                )
                Text("${number(course.earned)}/${number(course.required)} 学分", style = MiuixTheme.textStyles.footnote2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            }
        }
    }
}

@Composable
private fun EmptyMessage(title: String, detail: String) {
    EmptyState(title, detail, Icons.Default.School)
}
