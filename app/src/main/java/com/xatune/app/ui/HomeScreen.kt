package com.xatune.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.NavigateNext
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xatune.app.model.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

@Composable internal fun HomeScreen(
    state: UiState,
    model: HelperViewModel,
    onTable: () -> Unit,
    onOpenTimetableTab: () -> Unit,
    onOpenSchedule: (ScheduleDisplayMode) -> Unit,
    onCourse: (CourseBlock) -> Unit,
    onAcademic: (String) -> Unit,
    campus: CampusState,
    onAddCourse: (() -> Unit)? = null,
    onOpenTimetableSettings: (() -> Unit)? = null,
    onImportTimetable: (() -> Unit)? = null,
    onEditScheduleItem: ((ScheduleItem?, ScheduleItemKind) -> Unit)? = null
) {
    var now by remember { mutableStateOf(ZonedDateTime.now(SchoolZone)) }
    LaunchedEffect(Unit) { while (true) { now = ZonedDateTime.now(SchoolZone); delay(30_000) } }
    val scope = rememberCoroutineScope()
    val nowMillis = now.toInstant().toEpochMilli()
    val todayDate = now.toLocalDate()
    val table = state.currentTable?.takeIf {
        it.kind == TableKind.STUDENT && (state.currentSemester.isBlank() || it.semester.id == state.currentSemester)
    } ?: state.table?.takeIf {
        it.kind == TableKind.STUDENT && (state.currentSemester.isBlank() || it.semester.id == state.currentSemester)
    }
    val week = table?.parsedMonday()?.let { weekOf(it, todayDate) } ?: 0
    val current = table != null && (state.currentSemester.isBlank() || table.semester.id == state.currentSemester)
    val schedule = homeSchedule(table, current, todayDate, now.toLocalTime(), state.hideRemoteCourses, state.periodSchedule)
    val anchor = examAnchor(state)
    val officialExams = remember(state.academic, state.currentSemester, state.isUndergraduate, state.demo) {
        model.activeOfficialExams(state)
    }
    val nextExam = remember(officialExams, state.scheduleItems, anchor, state.includeOnlineExamInNextExam, nowMillis) {
        ScheduleAggregator.nextUpcomingExam(
            officialExams = officialExams,
            scheduleItems = state.scheduleItems,
            anchor = anchor,
            includeOnlineExams = state.includeOnlineExamInNextExam,
            nowMillis = nowMillis
        )
    }
    val examDays = nextExam?.exam?.date(anchor)?.let { ChronoUnit.DAYS.between(todayDate, it) }
    val (overdueDdlCount, urgentDdlCount) = remember(state.scheduleItems, nowMillis) {
        ScheduleAggregator.urgentDeadlineCount(state.scheduleItems, withinDays = 7, nowMillis = nowMillis)
    }
    val upcomingDeadlines = remember(state.scheduleItems, nowMillis) {
        ScheduleAggregator.upcomingDeadlines(state.scheduleItems, limit = 3, nowMillis = nowMillis)
    }

    val pendingToggleJobs = remember { mutableStateMapOf<String, Job>() }
    val pendingToggleIds = remember { mutableStateListOf<String>() }
    fun toggleHomeDdl(item: ScheduleItem) {
        val existingJob = pendingToggleJobs.remove(item.id)
        if (existingJob != null) {
            existingJob.cancel()
            pendingToggleIds.remove(item.id)
            return
        }
        if (item.isCompleted) {
            model.toggleScheduleItemCompleted(item.id)
            return
        }
        pendingToggleIds.add(item.id)
        pendingToggleJobs[item.id] = scope.launch {
            delay(320)
            pendingToggleJobs.remove(item.id)
            pendingToggleIds.remove(item.id)
            model.toggleScheduleItemCompleted(item.id)
        }
    }

    val scheduleTable = if (current) table else null
    val todaySummary = remember(scheduleTable, officialExams, state.scheduleItems, todayDate, state.hideRemoteCourses, state.periodSchedule, anchor) {
        ScheduleAggregator.daySchedule(
            date = todayDate,
            table = scheduleTable,
            officialExams = officialExams,
            scheduleItems = state.scheduleItems,
            hideRemoteCourses = state.hideRemoteCourses,
            periodSchedule = state.periodSchedule,
            examAnchor = anchor
        )
    }
    val todayPinned = remember(todaySummary) { todaySummary.pinnedItems.filter { !it.isCompleted } }
    val todayTimeline = remember(todaySummary, nowMillis) {
        todaySummary.timelineEntries.filter { entry ->
            when (entry) {
                is ScheduleDayEntry.CourseEntry -> entry.endMillis > nowMillis
                is ScheduleDayEntry.OfficialExamEntry -> entry.endMillis > nowMillis
                is ScheduleDayEntry.ItemEntry -> !entry.item.isEnded(nowMillis)
            }
        }
    }
    val showingTomorrow = todayPinned.isEmpty() && todayTimeline.isEmpty()
    val shownDate = if (showingTomorrow) todayDate.plusDays(1) else todayDate
    val tomorrowSummary = remember(showingTomorrow, scheduleTable, officialExams, state.scheduleItems, shownDate, state.hideRemoteCourses, state.periodSchedule, anchor) {
        if (!showingTomorrow) null
        else ScheduleAggregator.daySchedule(
            date = shownDate,
            table = scheduleTable,
            officialExams = officialExams,
            scheduleItems = state.scheduleItems,
            hideRemoteCourses = state.hideRemoteCourses,
            periodSchedule = state.periodSchedule,
            examAnchor = anchor
        )
    }
    val displayedPinned = if (showingTomorrow) {
        tomorrowSummary?.pinnedItems.orEmpty().filter { !it.isCompleted }
    } else {
        todayPinned
    }
    val displayedTimeline = if (showingTomorrow) {
        tomorrowSummary?.timelineEntries.orEmpty().filter { it !is ScheduleDayEntry.ItemEntry || !it.item.isCompleted }
    } else {
        todayTimeline
    }
    val onlyCoursesDisplayed = displayedPinned.isEmpty() && displayedTimeline.all { it is ScheduleDayEntry.CourseEntry }
    val scheduleCardTitle = when {
        showingTomorrow -> when {
            displayedPinned.isEmpty() && displayedTimeline.isEmpty() -> "明天没有日程，好好休息下吧"
            onlyCoursesDisplayed -> "明天要上这些课："
            else -> "明天有这些安排："
        }
        onlyCoursesDisplayed -> schedule.title
        else -> "今日日程"
    }

    val hasCourses = table?.courses?.isNotEmpty() == true
    val status = buildList {
        if (current && week > 0) add("第 $week 周")
        if (state.isStandalone && !hasCourses) {
            add("暂无课程")
        } else {
            add(if (schedule.remaining == 0) "今天没课了" else "今天还有 ${schedule.remaining} 节课")
        }
        if (overdueDdlCount > 0) add("$overdueDdlCount 项待办已逾期")
        else if (urgentDdlCount > 0) add("$urgentDdlCount 项待办临近")
        examDays?.let { add(if (it <= 0L) "今天有考试" else "下次考试还有 $it 天") }
    }.joinToString(" · ")
    val holiday = if (state.isStandalone) null else nextCampusEvent(campus.calendar, todayDate)
    ResponsiveWidthBox(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize().testTag("home"),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 28.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                Column(Modifier.padding(bottom = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(now.format(DateTimeFormatter.ofPattern("M月d日 EEEE", java.util.Locale.CHINA)), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(campusGreeting(now.toLocalTime()), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold, modifier = Modifier.testTag("homeGreeting"))
                    Text(status, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (state.isStandalone && !hasCourses && state.scheduleItems.isEmpty()) {
                item {
                    ContentCard(Modifier.fillMaxWidth()) {
                        Column(
                            Modifier.fillMaxWidth().padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            IconTile(Icons.Default.CalendarMonth, prominent = true)
                            Text("当前学期还没有课程", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text(
                                "支持从教务系统导入课表，或手动添加课程与自定义作息。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                            )
                            onImportTimetable?.let { importAction ->
                                Button(onClick = importAction, modifier = Modifier.fillMaxWidth()) {
                                    Text("从教务系统导入")
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                onAddCourse?.let { add ->
                                    OutlinedButton(onClick = add, modifier = Modifier.weight(1f)) {
                                        Text("手动添加课程")
                                    }
                                }
                                onOpenTimetableSettings?.let { openSettings ->
                                    OutlinedButton(onClick = openSettings, modifier = Modifier.weight(1f)) {
                                        Text("作息与学期")
                                    }
                                }
                            }
                            onEditScheduleItem?.let { editSchedule ->
                                OutlinedButton(
                                    onClick = { editSchedule(null, ScheduleItemKind.EVENT) },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("添加日程 / 待办")
                                }
                            }
                        }
                    }
                }
            } else {
                item {
                    ContentCard(
                        Modifier.fillMaxWidth(),
                        onClick = onOpenTimetableTab
                    ) {
                        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(scheduleCardTitle, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                Text("周${weekdayLabelFor(shownDate.dayOfWeek.value)}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (displayedPinned.isEmpty() && displayedTimeline.isEmpty()) {
                                Column(Modifier.fillMaxWidth().padding(vertical = 18.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    IconTile(Icons.Default.WbSunny)
                                    Text("明天没有日程安排", style = MaterialTheme.typography.titleMedium)
                                    Text("点击查看日程或添加作业、考试安排", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            } else {
                                val totalRows = displayedPinned.size + displayedTimeline.size
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    displayedPinned.forEachIndexed { idx, item ->
                                        val isOptimistic = item.id in pendingToggleIds
                                        HomeScheduleItemRow(
                                            timeTop = if (item.isAllDay) "全天" else "待办",
                                            timeBottom = item.resolvedDeadlineMillis?.let {
                                                Instant.ofEpochMilli(it).atZone(SchoolZone).format(DateTimeFormatter.ofPattern("HH:mm"))
                                            },
                                            title = item.title,
                                            meta = listOfNotNull(
                                                item.courseName.takeIf { it.isNotBlank() && it != item.title },
                                                item.location.takeIf { it.isNotBlank() }
                                            ).joinToString(" · "),
                                            badge = item.displayShortTypeLabel,
                                            accent = scheduleKindAccent(item.kind),
                                            isActive = false,
                                            shape = groupedItemShape(idx, totalRows),
                                            supportsCheck = item.kind.supportsCompletion,
                                            checked = item.isCompleted || isOptimistic,
                                            onToggleCheck = { toggleHomeDdl(item) },
                                            onClick = { onEditScheduleItem?.invoke(item, item.kind) ?: onOpenSchedule(ScheduleDisplayMode.DAY) }
                                        )
                                    }
                                    displayedTimeline.forEachIndexed { idx, entry ->
                                        val shape = groupedItemShape(displayedPinned.size + idx, totalRows)
                                        when (entry) {
                                            is ScheduleDayEntry.CourseEntry -> {
                                                val badge = when {
                                                    !showingTomorrow && entry.block.id == schedule.active -> "正在上"
                                                    !showingTomorrow && entry.block.id == schedule.next -> "下一节"
                                                    !onlyCoursesDisplayed -> "课程"
                                                    else -> null
                                                }
                                                HomeCourseRow(
                                                    block = entry.block,
                                                    badge = badge,
                                                    shape = shape,
                                                    periodSchedule = state.periodSchedule,
                                                    onClick = { onCourse(entry.block) }
                                                )
                                            }
                                            is ScheduleDayEntry.OfficialExamEntry -> {
                                                val fmt = DateTimeFormatter.ofPattern("HH:mm")
                                                val isActive = !showingTomorrow && nowMillis in entry.startMillis until entry.endMillis
                                                HomeScheduleItemRow(
                                                    timeTop = Instant.ofEpochMilli(entry.startMillis).atZone(SchoolZone).format(fmt),
                                                    timeBottom = Instant.ofEpochMilli(entry.endMillis).atZone(SchoolZone).format(fmt),
                                                    title = entry.exam.course.ifBlank { entry.exam.name },
                                                    meta = listOf(entry.exam.room, entry.exam.seat.takeIf { it.isNotBlank() }?.let { "座位 $it" }.orEmpty())
                                                        .filter { it.isNotBlank() }.joinToString(" · "),
                                                    badge = if (isActive) "正在考" else "考试",
                                                    accent = Color(0xFF5B65DC),
                                                    isActive = isActive,
                                                    shape = shape,
                                                    supportsCheck = false,
                                                    checked = false,
                                                    onToggleCheck = {},
                                                    onClick = { onAcademic("exams") }
                                                )
                                            }
                                            is ScheduleDayEntry.ItemEntry -> {
                                                val fmt = DateTimeFormatter.ofPattern("HH:mm")
                                                val isActive = !showingTomorrow && entry.endMillis != null && entry.endMillis > entry.sortMillis &&
                                                    nowMillis in entry.sortMillis until entry.endMillis
                                                val isOptimistic = entry.item.id in pendingToggleIds
                                                HomeScheduleItemRow(
                                                    timeTop = Instant.ofEpochMilli(entry.sortMillis).atZone(SchoolZone).format(fmt),
                                                    timeBottom = entry.secondaryLabel ?: entry.endMillis?.takeIf { it > entry.sortMillis }?.let {
                                                        Instant.ofEpochMilli(it).atZone(SchoolZone).format(fmt)
                                                    },
                                                    title = entry.item.title,
                                                    meta = listOfNotNull(
                                                        entry.item.courseName.takeIf { it.isNotBlank() && it != entry.item.title },
                                                        entry.item.remainingTaskLabel,
                                                        entry.item.location.takeIf { it.isNotBlank() }
                                                    ).joinToString(" · "),
                                                    badge = if (isActive) "进行中" else entry.item.displayShortTypeLabel,
                                                    accent = scheduleKindAccent(entry.item.kind),
                                                    isActive = isActive,
                                                    shape = shape,
                                                    supportsCheck = entry.item.kind.supportsCompletion,
                                                    checked = entry.item.isCompleted || isOptimistic,
                                                    onToggleCheck = { toggleHomeDdl(entry.item) },
                                                    onClick = { onEditScheduleItem?.invoke(entry.item, entry.item.kind) ?: onOpenSchedule(ScheduleDisplayMode.DAY) }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            TextButton(onClick = onTable, modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 4.dp)) {
                                Text("查看完整课表", Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Start)
                                Icon(Icons.AutoMirrored.Filled.NavigateNext, null)
                            }
                        }
                    }
                }
            }

            if (upcomingDeadlines.isNotEmpty()) {
                item {
                    ContentCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable { onOpenSchedule(ScheduleDisplayMode.DEADLINES) }
                                        .padding(vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text("近期待办", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                    val totalUrgent = overdueDdlCount + urgentDdlCount
                                    if (totalUrgent > 0) {
                                        val pillColor = if (overdueDdlCount > 0) Color(0xFFDC2626) else Color(0xFFEA580C)
                                        Surface(shape = RoundedCornerShape(999.dp), color = pillColor.copy(alpha = 0.14f)) {
                                            Text(
                                                totalUrgent.toString(),
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = pillColor,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }
                                }
                                onEditScheduleItem?.let { editSchedule ->
                                    IconButton(
                                        onClick = { editSchedule(null, ScheduleItemKind.HOMEWORK) },
                                        modifier = Modifier.size(30.dp)
                                    ) {
                                        Icon(Icons.Default.AddCircleOutline, "添加待办", Modifier.size(20.dp))
                                    }
                                }
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                upcomingDeadlines.forEachIndexed { idx, item ->
                                    val ddl = item.resolvedDeadlineMillis ?: return@forEachIndexed
                                    val isOverdue = ddl < nowMillis
                                    val isOptimistic = item.id in pendingToggleIds
                                    val checked = item.isCompleted || isOptimistic
                                    val accent = scheduleKindAccent(item.kind)
                                    Surface(
                                        onClick = { onEditScheduleItem?.invoke(item, item.kind) ?: onOpenSchedule(ScheduleDisplayMode.DEADLINES) },
                                        shape = groupedItemShape(idx, upcomingDeadlines.size),
                                        color = MaterialTheme.colorScheme.surfaceContainer,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                Text(
                                                    item.title,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    fontWeight = FontWeight.Medium,
                                                    textDecoration = if (checked) TextDecoration.LineThrough else TextDecoration.None,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                val sub = listOfNotNull(
                                                    item.courseName.takeIf { it.isNotBlank() && it != item.title },
                                                    item.remainingTaskLabel
                                                ).joinToString(" · ")
                                                if (sub.isNotBlank()) {
                                                    Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                }
                                            }
                                            Text(
                                                formatDeadlineRelative(ddl, now),
                                                style = MaterialTheme.typography.labelMedium,
                                                color = if (isOverdue) Color(0xFFDC2626) else MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            DeadlineCheckCircle(
                                                checked = checked,
                                                accent = accent,
                                                onToggle = { toggleHomeDdl(item) }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (!state.isStandalone) {
                item {
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val sideBySide = maxWidth >= 320.dp && LocalDensity.current.fontScale <= 1.15f && holiday != null
                        val needsCas = state.isGraduate && !state.graduateCasBound
                        if (sideBySide) {
                            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                HomeElectricityCard(campus, needsCas, Modifier.weight(1f).fillMaxHeight()) { onAcademic("electricity") }
                                holiday?.let { HomeHolidayCard(it, todayDate, Modifier.weight(1f).fillMaxHeight()) { onAcademic("calendar") } }
                            }
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                HomeElectricityCard(campus, needsCas, Modifier.fillMaxWidth()) { onAcademic("electricity") }
                                holiday?.let { HomeHolidayCard(it, todayDate, Modifier.fillMaxWidth()) { onAcademic("calendar") } }
                            }
                        }
                    }
                }
            }

            if (!state.isGraduate || nextExam != null) {
                item {
                    HomeExamOverviewCard(
                        nextExam = nextExam,
                        examDays = examDays,
                        isStandalone = state.isStandalone,
                        onClick = { onAcademic("exams") }
                    )
                }
            }

            item {
                table?.takeIf { it.fetchedAt > 0L }?.let {
                    val time = java.time.Instant.ofEpochMilli(it.fetchedAt).atZone(SchoolZone).format(DateTimeFormatter.ofPattern("MM-dd HH:mm"))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(start = 4.dp, top = 2.dp)) {
                        Icon(Icons.Default.Refresh, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("课表更新于 $time", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeScheduleItemRow(
    timeTop: String,
    timeBottom: String?,
    title: String,
    meta: String,
    badge: String?,
    accent: Color,
    isActive: Boolean,
    shape: androidx.compose.ui.graphics.Shape,
    supportsCheck: Boolean,
    checked: Boolean,
    onToggleCheck: () -> Unit,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = shape,
        color = if (isActive) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.width(50.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(timeTop, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                if (!timeBottom.isNullOrBlank()) {
                    Text(timeBottom, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Medium,
                    textDecoration = if (checked) TextDecoration.LineThrough else TextDecoration.None,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (meta.isNotBlank()) {
                    Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            badge?.let {
                Surface(shape = RoundedCornerShape(999.dp), color = accent.copy(alpha = 0.14f)) {
                    Text(it, style = MaterialTheme.typography.labelSmall, color = accent, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
                }
            }
            if (supportsCheck) {
                DeadlineCheckCircle(checked = checked, accent = accent, onToggle = onToggleCheck)
            }
        }
    }
}

@Composable
private fun HomeExamOverviewCard(
    nextExam: ExamDisplayItem?,
    examDays: Long?,
    isStandalone: Boolean,
    onClick: () -> Unit
) {
    ContentCard(Modifier.fillMaxWidth(), onClick = onClick) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (nextExam == null) "考试安排" else "下一场考试", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    if (nextExam?.isOnline == true) {
                        Surface(shape = RoundedCornerShape(999.dp), color = Color(0xFF0D9488).copy(alpha = 0.14f)) {
                            Text("线上", modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp), style = MaterialTheme.typography.labelSmall, color = Color(0xFF0D9488))
                        }
                    }
                }
                examDays?.let {
                    Surface(shape = RoundedCornerShape(999.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                        Text(
                            if (it <= 0L) "今天" else "还有 $it 天",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }
            if (nextExam != null) {
                val exam = nextExam.exam
                Text(exam.course.ifBlank { exam.name }, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Medium)
                if (exam.time.isNotBlank()) Text(exam.time, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                val place = listOf(exam.room, if (!nextExam.isOnline) exam.seat.takeIf { it.isNotBlank() }?.let { "座位 $it" }.orEmpty() else "")
                    .filter(String::isNotBlank).joinToString(" · ")
                if (place.isNotBlank()) Text(place, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                Text(
                    if (isStandalone) "暂无待考科目 · 查看或添加考试" else "暂无待考科目",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable private fun HomeCourseRow(
    block: CourseBlock,
    badge: String?,
    shape: androidx.compose.ui.graphics.Shape,
    periodSchedule: PeriodScheduleConfig = Periods.current,
    onClick: () -> Unit
) {
    val range = Periods.range(block, periodSchedule)
    Surface(
        onClick = onClick,
        shape = shape,
        color = if (badge == null) MaterialTheme.colorScheme.surfaceContainer else MaterialTheme.colorScheme.secondaryContainer
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.width(50.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(range.substringBefore('–'), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(range.substringAfter('–'), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(block.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val meta = listOf(block.room, block.teacher).filter(String::isNotBlank).joinToString(" · ")
                if (meta.isNotBlank()) Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            badge?.let {
                Surface(shape = RoundedCornerShape(999.dp), color = MaterialTheme.colorScheme.primary) {
                    Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
                }
            }
        }
    }
}

@Composable private fun HomeElectricityCard(campus: CampusState, needsCasBind: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val low = !needsCasBind && campus.electric?.balance?.toBigDecimalOrNull()?.let { it < 10.toBigDecimal() } == true
    val balanceLabel = campus.dorm?.balanceLabel ?: "剩余电量"
    val unit = campus.dorm?.balanceUnit ?: "度"
    Card(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = if (low) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer)
    ) {
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Default.Bolt, null, Modifier.size(20.dp))
            Text(balanceLabel, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
            val electric = campus.electric
            if (needsCasBind) {
                Text("绑定统一身份认证后查看", style = MaterialTheme.typography.bodyMedium)
            } else if (electric != null) {
                Text("${electric.balance} $unit", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val checked = java.time.Instant.ofEpochMilli(electric.checkedAt).atZone(SchoolZone).format(DateTimeFormatter.ofPattern("HH:mm"))
                Text("${campus.dorm?.building?.name.orEmpty()} · $checked", style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            } else {
                Text(if (campus.dorm == null) "还没选宿舍" else if (campus.error == null) "还没查到" else "查询失败", style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable private fun HomeHolidayCard(event: CampusEvent, today: LocalDate, modifier: Modifier, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)
    ) {
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Default.EventAvailable, null, Modifier.size(20.dp))
            Text("${event.title}还有", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val days = java.time.temporal.ChronoUnit.DAYS.between(today, event.date)
            Text(if (days == 0L) "今天" else "$days 天", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text("${event.date.monthValue}月${event.date.dayOfMonth}日", style = MaterialTheme.typography.bodySmall)
        }
    }
}

