package com.xatune.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.NavigateNext
import androidx.compose.material.icons.filled.*
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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
import java.util.Locale
import kotlin.math.ceil

private data class FocusCourseInfo(
    val entry: ScheduleDayEntry.CourseEntry,
    val isActive: Boolean
)

@Composable
internal fun HomeScreen(
    state: UiState,
    model: HelperViewModel,
    isActive: Boolean = true,
    onTable: () -> Unit,
    onOpenTimetableTab: () -> Unit,
    onOpenSchedule: (ScheduleDisplayMode) -> Unit,
    onCourse: (CourseBlock) -> Unit,
    onAcademic: (String) -> Unit,
    campus: CampusState,
    onAddCourse: (() -> Unit)? = null,
    onOpenTimetableSettings: (() -> Unit)? = null,
    onImportTimetable: (() -> Unit)? = null,
    onEditScheduleItem: ((ScheduleItem?, ScheduleItemKind) -> Unit)? = null,
    orderRaw: String = HomeCardLayoutConfig.defaultOrderRaw,
    hiddenRaw: String = "",
    onOpenHomeCardSettings: (() -> Unit)? = null
) {
    val dark = isSystemInDarkTheme()
    var now by remember { mutableStateOf(ZonedDateTime.now(SchoolZone)) }
    LaunchedEffect(isActive) {
        if (!isActive) return@LaunchedEffect
        while (true) {
            now = ZonedDateTime.now(SchoolZone)
            delay(30_000)
        }
    }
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
    val courseColorIndices = remember(scheduleTable?.courses) {
        CoursePalette.regularIndices(scheduleTable?.courses.orEmpty())
    }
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

    val orderedCards = remember(orderRaw) { HomeCardLayoutConfig.resolvedOrder(orderRaw) }
    val hiddenCards = remember(hiddenRaw) { HomeCardLayoutConfig.resolvedHidden(hiddenRaw) }
    val showsFocusCard = HomeCardKind.FOCUS_COURSE !in hiddenCards
    val hero = remember(showsFocusCard, showingTomorrow, displayedTimeline, nowMillis) {
        if (!showsFocusCard || showingTomorrow) {
            null
        } else {
            val active = displayedTimeline
                .filterIsInstance<ScheduleDayEntry.CourseEntry>()
                .firstOrNull { nowMillis in it.startMillis until it.endMillis }
            if (active != null) {
                FocusCourseInfo(active, isActive = true)
            } else {
                displayedTimeline
                    .filterIsInstance<ScheduleDayEntry.CourseEntry>()
                    .firstOrNull { it.startMillis > nowMillis }
                    ?.let { FocusCourseInfo(it, isActive = false) }
            }
        }
    }
    val remainingTimeline = remember(hero, displayedTimeline) {
        if (hero == null) displayedTimeline else displayedTimeline.filterNot { it.id == hero.entry.id }
    }
    val hasRemainingSchedule = displayedPinned.isNotEmpty() || remainingTimeline.isNotEmpty()
    val onlyCoursesRemaining = displayedPinned.isEmpty() && remainingTimeline.all { it is ScheduleDayEntry.CourseEntry }
    val scheduleCardTitle = when {
        hero != null -> if (onlyCoursesRemaining) "今天还有这些课" else "今日其余安排"
        showingTomorrow -> when {
            displayedPinned.isEmpty() && remainingTimeline.isEmpty() -> "明天没有日程，好好休息下吧"
            onlyCoursesRemaining -> "明天要上这些课"
            else -> "明天有这些安排"
        }
        onlyCoursesRemaining -> schedule.title.trimEnd('：', ':')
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
    val needsCas = state.isGraduate && !state.graduateCasBound
    val isStandaloneEmpty = state.isStandalone && !hasCourses && state.scheduleItems.isEmpty()

    val visibleCards = remember(orderedCards, hiddenCards, state.isStandalone, state.isGraduate, hero, hasRemainingSchedule, upcomingDeadlines, holiday, nextExam) {
        orderedCards.filter { kind ->
            if (!kind.isAvailable(state.isStandalone) || kind in hiddenCards) {
                false
            } else when (kind) {
                HomeCardKind.FOCUS_COURSE -> hero != null
                HomeCardKind.TODAY_SCHEDULE -> hero == null || hasRemainingSchedule
                HomeCardKind.UPCOMING_DEADLINES -> upcomingDeadlines.isNotEmpty()
                HomeCardKind.ELECTRICITY -> true
                HomeCardKind.HOLIDAY -> holiday != null
                HomeCardKind.NEXT_EXAM -> !state.isGraduate || nextExam != null
            }
        }
    }
    val primaryCards = remember(visibleCards) { visibleCards.filter { it.isPrimaryColumn } }
    val secondaryCards = remember(visibleCards) { visibleCards.filter { !it.isPrimaryColumn } }

    @Composable
    fun renderCard(kind: HomeCardKind, modifier: Modifier = Modifier) {
        when (kind) {
            HomeCardKind.FOCUS_COURSE -> hero?.let { focus ->
                HomeFocusCourseCard(
                    focus = focus,
                    nowMillis = nowMillis,
                    courseColorIndices = courseColorIndices,
                    dark = dark,
                    modifier = modifier,
                    onClick = { onCourse(focus.entry.block) }
                )
            }

            HomeCardKind.TODAY_SCHEDULE -> HomeTodayScheduleCard(
                title = scheduleCardTitle,
                shownDate = shownDate,
                showingTomorrow = showingTomorrow,
                pinnedItems = displayedPinned,
                timelineEntries = remainingTimeline,
                activeCourseId = if (!showingTomorrow) schedule.active else null,
                nextCourseId = if (!showingTomorrow) schedule.next else null,
                pendingToggleIds = pendingToggleIds,
                nowMillis = nowMillis,
                periodSchedule = state.periodSchedule,
                courseColorIndices = courseColorIndices,
                dark = dark,
                modifier = modifier,
                onOpenTimetable = onOpenTimetableTab,
                onCourse = onCourse,
                onAcademic = onAcademic,
                onEditScheduleItem = onEditScheduleItem,
                onOpenSchedule = onOpenSchedule,
                onToggleCheck = ::toggleHomeDdl
            )

            HomeCardKind.UPCOMING_DEADLINES -> HomeUpcomingDeadlinesCard(
                deadlines = upcomingDeadlines,
                overdueCount = overdueDdlCount,
                urgentCount = urgentDdlCount,
                pendingToggleIds = pendingToggleIds,
                now = now,
                nowMillis = nowMillis,
                dark = dark,
                modifier = modifier,
                onOpenDeadlines = { onOpenSchedule(ScheduleDisplayMode.DEADLINES) },
                onEditScheduleItem = onEditScheduleItem,
                onAddCourse = onAddCourse,
                onToggleCheck = ::toggleHomeDdl
            )

            HomeCardKind.ELECTRICITY -> HomeElectricityCard(
                campus = campus,
                needsCasBind = needsCas,
                dark = dark,
                modifier = modifier,
                onClick = { onAcademic("electricity") }
            )

            HomeCardKind.HOLIDAY -> holiday?.let { event ->
                HomeHolidayCard(
                    event = event,
                    today = todayDate,
                    dark = dark,
                    modifier = modifier,
                    onClick = { onAcademic("calendar") }
                )
            }

            HomeCardKind.NEXT_EXAM -> HomeExamOverviewCard(
                nextExam = nextExam,
                examDays = examDays,
                isStandalone = state.isStandalone,
                dark = dark,
                modifier = modifier,
                onClick = { onAcademic("exams") }
            )
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val horizontalPadding = if (maxWidth >= 600.dp) 28.dp else 16.dp
        val fontScale = LocalDensity.current.fontScale
        val wide = maxWidth >= 740.dp &&
            primaryCards.isNotEmpty() &&
            secondaryCards.isNotEmpty() &&
            fontScale <= 1.15f
        val canPairCompact = maxWidth >= 320.dp && fontScale <= 1.15f
        val contentMaxWidth = if (wide) 1120.dp else 840.dp

        ResponsiveWidthBox(maxWidth = contentMaxWidth, modifier = Modifier.fillMaxSize()) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("home"),
                contentPadding = PaddingValues(
                    start = horizontalPadding,
                    end = horizontalPadding,
                    top = 24.dp,
                    bottom = 28.dp + LocalMainBottomBarPadding.current
                ),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item(key = "header") {
                    Column(
                        modifier = Modifier.padding(bottom = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = now.format(DateTimeFormatter.ofPattern("M月d日 EEEE", Locale.CHINA)),
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                        )
                        Text(
                            text = campusGreeting(now.toLocalTime()),
                            style = MiuixTheme.textStyles.title1,
                            fontWeight = FontWeight.Bold,
                            color = MiuixTheme.colorScheme.onSurface,
                            modifier = Modifier.testTag("homeGreeting")
                        )
                        if (status.isNotBlank()) {
                            Text(
                                text = status,
                                style = MiuixTheme.textStyles.body2,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                            )
                        }
                    }
                }

                if (isStandaloneEmpty) {
                    item(key = "standaloneEmpty") {
                        HomeStandaloneEmptyCard(
                            onImportTimetable = onImportTimetable,
                            onAddCourse = onAddCourse,
                            onOpenTimetableSettings = onOpenTimetableSettings,
                            onEditScheduleItem = onEditScheduleItem
                        )
                    }
                    if (HomeCardKind.NEXT_EXAM !in hiddenCards) {
                        item(key = "standaloneExam") {
                            HomeExamOverviewCard(
                                nextExam = nextExam,
                                examDays = examDays,
                                isStandalone = true,
                                dark = dark,
                                modifier = Modifier.fillMaxWidth(),
                                onClick = { onAcademic("exams") }
                            )
                        }
                    }
                } else if (visibleCards.isEmpty()) {
                    item(key = "allHidden") {
                        ContentCard(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(20.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CardHeader(
                                    title = "已隐藏所有首页卡片",
                                    icon = Icons.Default.DashboardCustomize,
                                    tint = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                )
                                Text(
                                    text = "可在「设置 → 首页卡片」中重新开启并调整顺序。",
                                    style = MiuixTheme.textStyles.body2,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                )
                                onOpenHomeCardSettings?.let { openSettings ->
                                    Spacer(Modifier.height(2.dp))
                                    AppSecondaryButton(onClick = openSettings) {
                                        Text("打开首页卡片设置", color = MiuixTheme.colorScheme.onSecondaryVariant, fontWeight = FontWeight.Medium)
                                    }
                                }
                            }
                        }
                    }
                } else if (wide) {
                    item(key = "wideColumns") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Column(
                                modifier = Modifier.weight(1.25f),
                                verticalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                primaryCards.forEach { card ->
                                    renderCard(card, Modifier.fillMaxWidth())
                                }
                            }
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                secondaryCards.forEach { card ->
                                    renderCard(card, Modifier.fillMaxWidth())
                                }
                            }
                        }
                    }
                } else {
                    val groups = HomeCardLayoutConfig.groupForCompactLayout(visibleCards, canPairCompact)
                    groups.forEach { group ->
                        item(key = group.joinToString("-") { it.wireId }) {
                            if (group.size == 2) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(IntrinsicSize.Min),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    renderCard(group[0], Modifier.weight(1f).fillMaxHeight())
                                    renderCard(group[1], Modifier.weight(1f).fillMaxHeight())
                                }
                            } else {
                                renderCard(group[0], Modifier.fillMaxWidth())
                            }
                        }
                    }
                }

                table?.takeIf { it.fetchedAt > 0L }?.let { currentTable ->
                    item(key = "fetchedAt") {
                        val time = Instant.ofEpochMilli(currentTable.fetchedAt)
                            .atZone(SchoolZone)
                            .format(DateTimeFormatter.ofPattern("MM-dd HH:mm"))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(start = 4.dp, top = 2.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                                tint = MiuixTheme.colorScheme.onSurfaceVariantSummary
                            )
                            Text(
                                text = "课表更新于 $time",
                                style = MiuixTheme.textStyles.footnote2,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeStandaloneEmptyCard(
    onImportTimetable: (() -> Unit)?,
    onAddCourse: (() -> Unit)?,
    onOpenTimetableSettings: (() -> Unit)?,
    onEditScheduleItem: ((ScheduleItem?, ScheduleItemKind) -> Unit)?
) {
    ContentCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            SemanticIconBadge(
                icon = Icons.Default.CalendarMonth,
                tint = CampusSemanticColors.course(isSystemInDarkTheme()),
                size = 48.dp,
                iconSize = 24.dp,
                cornerRadius = 16.dp
            )
            Text(
                text = "当前学期还没有课程",
                style = MiuixTheme.textStyles.headline1,
                fontWeight = FontWeight.SemiBold,
                color = MiuixTheme.colorScheme.onSurface
            )
            Text(
                text = "支持从教务系统导入课表，或手动添加课程、日程与考试。",
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                textAlign = TextAlign.Center
            )
            onImportTimetable?.let { importAction ->
                AppPrimaryButton(onClick = importAction, modifier = Modifier.fillMaxWidth()) {
                    Text("从教务系统导入", color = MiuixTheme.colorScheme.onPrimary, fontWeight = FontWeight.Medium)
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                onAddCourse?.let { add ->
                    AppOutlinedButton(onClick = add, modifier = Modifier.weight(1f)) {
                        Text("手动添加课程", color = MiuixTheme.colorScheme.onSurface, fontWeight = FontWeight.Medium)
                    }
                }
                onOpenTimetableSettings?.let { openSettings ->
                    AppOutlinedButton(onClick = openSettings, modifier = Modifier.weight(1f)) {
                        Text("作息与学期", color = MiuixTheme.colorScheme.onSurface, fontWeight = FontWeight.Medium)
                    }
                }
            }
            onEditScheduleItem?.let { editSchedule ->
                AppOutlinedButton(
                    onClick = { editSchedule(null, ScheduleItemKind.EVENT) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("添加日程 / 待办", color = MiuixTheme.colorScheme.onSurface, fontWeight = FontWeight.Medium)
                }
            }
        }
    }
}

@Composable
private fun HomeFocusCourseCard(
    focus: FocusCourseInfo,
    nowMillis: Long,
    courseColorIndices: Map<String, Int>,
    dark: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val block = focus.entry.block
    val courseColors = CoursePalette.colorFor(block, courseColorIndices, dark)
    val startMillis = focus.entry.startMillis
    val endMillis = focus.entry.endMillis
    val total = (endMillis - startMillis).coerceAtLeast(1L)
    val progress = if (focus.isActive) {
        ((nowMillis - startMillis).toFloat() / total.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val relativeText = if (focus.isActive) {
        val remainingMinutes = ceil((endMillis - nowMillis) / 60_000.0).toInt().coerceAtLeast(1)
        "还剩 $remainingMinutes 分钟"
    } else {
        val waitMinutes = ceil((startMillis - nowMillis) / 60_000.0).toInt().coerceAtLeast(1)
        if (waitMinutes >= 60) {
            val hours = waitMinutes / 60
            val mins = waitMinutes % 60
            if (mins == 0) "$hours 小时后" else "$hours 小时 $mins 分钟后"
        } else {
            "$waitMinutes 分钟后"
        }
    }
    val fmt = remember { DateTimeFormatter.ofPattern("HH:mm") }
    val startLabel = Instant.ofEpochMilli(startMillis).atZone(SchoolZone).format(fmt)
    val endLabel = Instant.ofEpochMilli(endMillis).atZone(SchoolZone).format(fmt)
    val meta = listOfNotNull(
        "$startLabel – $endLabel",
        block.room.takeIf { it.isNotBlank() },
        block.teacher.takeIf { it.isNotBlank() }
    ).joinToString(" · ")

    ContentCard(
        modifier = modifier,
        tint = courseColors.accent,
        cornerRadius = 20.dp,
        onClick = onClick
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = if (focus.isActive) Icons.AutoMirrored.Filled.MenuBook else Icons.Default.Schedule,
                    contentDescription = null,
                    tint = courseColors.accent,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = if (focus.isActive) "正在上课" else "下一节课",
                    style = MiuixTheme.textStyles.subtitle,
                    fontWeight = FontWeight.SemiBold,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = relativeText,
                    style = MiuixTheme.textStyles.subtitle,
                    fontWeight = FontWeight.SemiBold,
                    color = courseColors.accent,
                    maxLines = 1
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = block.name,
                    style = MiuixTheme.textStyles.title3,
                    fontWeight = FontWeight.Bold,
                    color = MiuixTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = meta,
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (focus.isActive) {
                ExpressiveLinearProgress(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth(),
                    color = courseColors.accent,
                    trackColor = courseColors.accent.copy(alpha = 0.18f)
                )
            }
        }
    }
}

@Composable
private fun HomeTodayScheduleCard(
    title: String,
    shownDate: LocalDate,
    showingTomorrow: Boolean,
    pinnedItems: List<ScheduleItem>,
    timelineEntries: List<ScheduleDayEntry>,
    activeCourseId: String?,
    nextCourseId: String?,
    pendingToggleIds: List<String>,
    nowMillis: Long,
    periodSchedule: PeriodScheduleConfig,
    courseColorIndices: Map<String, Int>,
    dark: Boolean,
    modifier: Modifier = Modifier,
    onOpenTimetable: () -> Unit,
    onCourse: (CourseBlock) -> Unit,
    onAcademic: (String) -> Unit,
    onEditScheduleItem: ((ScheduleItem?, ScheduleItemKind) -> Unit)?,
    onOpenSchedule: (ScheduleDisplayMode) -> Unit,
    onToggleCheck: (ScheduleItem) -> Unit
) {
    val fmt = remember { DateTimeFormatter.ofPattern("HH:mm") }
    ContentCard(modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            CardHeader(
                title = title,
                icon = Icons.Default.CalendarToday,
                tint = CampusSemanticColors.course(dark),
                trailingText = "周${weekdayLabelFor(shownDate.dayOfWeek.value)}",
                showChevron = true,
                onClick = onOpenTimetable
            )

            if (pinnedItems.isEmpty() && timelineEntries.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable(onClick = onOpenTimetable)
                        .padding(vertical = 18.dp, horizontal = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    SemanticIconBadge(
                        icon = Icons.Default.WbSunny,
                        tint = CampusSemanticColors.holiday(dark),
                        size = 48.dp,
                        iconSize = 24.dp,
                        cornerRadius = 16.dp
                    )
                    Text(
                        text = "明天没有日程安排",
                        style = MiuixTheme.textStyles.headline1,
                        fontWeight = FontWeight.SemiBold,
                        color = MiuixTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "点击查看日程或添加作业、考试安排",
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        textAlign = TextAlign.Center
                    )
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    pinnedItems.forEach { item ->
                        val isOptimistic = item.id in pendingToggleIds
                        HomeScheduleItemRow(
                            timeTop = if (item.isAllDay) "全天" else "待办",
                            timeBottom = item.resolvedDeadlineMillis?.let {
                                Instant.ofEpochMilli(it).atZone(SchoolZone).format(fmt)
                            },
                            title = item.title,
                            meta = listOfNotNull(
                                item.courseName.takeIf { it.isNotBlank() && it != item.title },
                                item.remainingTaskLabel,
                                item.location.takeIf { it.isNotBlank() }
                            ).joinToString(" · "),
                            badge = item.displayShortTypeLabel,
                            accent = scheduleKindAccent(item.kind),
                            isActive = false,
                            dark = dark,
                            supportsCheck = item.kind.supportsCompletion,
                            checked = item.isCompleted || isOptimistic,
                            onToggleCheck = { onToggleCheck(item) },
                            onClick = { onEditScheduleItem?.invoke(item, item.kind) ?: onOpenSchedule(ScheduleDisplayMode.DAY) }
                        )
                    }

                    if (pinnedItems.isNotEmpty() && timelineEntries.isNotEmpty()) {
                        HorizontalDivider(
                            modifier = Modifier.padding(vertical = 2.dp),
                            color = MiuixTheme.colorScheme.dividerLine
                        )
                    }

                    timelineEntries.forEach { entry ->
                        when (entry) {
                            is ScheduleDayEntry.CourseEntry -> {
                                val courseColors = CoursePalette.colorFor(entry.block, courseColorIndices, dark)
                                val badge = when {
                                    !showingTomorrow && entry.block.id == activeCourseId -> "正在上"
                                    !showingTomorrow && entry.block.id == nextCourseId -> "下一节"
                                    else -> null
                                }
                                HomeCourseRow(
                                    block = entry.block,
                                    accent = courseColors.accent,
                                    badge = badge,
                                    dark = dark,
                                    periodSchedule = periodSchedule,
                                    onClick = { onCourse(entry.block) }
                                )
                            }

                            is ScheduleDayEntry.OfficialExamEntry -> {
                                val isActive = !showingTomorrow && nowMillis in entry.startMillis until entry.endMillis
                                val examAccent = CampusSemanticColors.exam(dark)
                                HomeScheduleItemRow(
                                    timeTop = Instant.ofEpochMilli(entry.startMillis).atZone(SchoolZone).format(fmt),
                                    timeBottom = Instant.ofEpochMilli(entry.endMillis).atZone(SchoolZone).format(fmt),
                                    title = entry.exam.course.ifBlank { entry.exam.name },
                                    meta = listOf(
                                        entry.exam.room,
                                        entry.exam.seat.takeIf { it.isNotBlank() }?.let { "座位 $it" }.orEmpty()
                                    ).filter { it.isNotBlank() }.joinToString(" · "),
                                    badge = if (isActive) "正在考" else "考试",
                                    accent = examAccent,
                                    isActive = isActive,
                                    dark = dark,
                                    supportsCheck = false,
                                    checked = false,
                                    onToggleCheck = {},
                                    onClick = { onAcademic("exams") }
                                )
                            }

                            is ScheduleDayEntry.ItemEntry -> {
                                val isActive = !showingTomorrow &&
                                    entry.endMillis != null &&
                                    entry.endMillis > entry.sortMillis &&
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
                                    dark = dark,
                                    supportsCheck = entry.item.kind.supportsCompletion,
                                    checked = entry.item.isCompleted || isOptimistic,
                                    onToggleCheck = { onToggleCheck(entry.item) },
                                    onClick = { onEditScheduleItem?.invoke(entry.item, entry.item.kind) ?: onOpenSchedule(ScheduleDisplayMode.DAY) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeUpcomingDeadlinesCard(
    deadlines: List<ScheduleItem>,
    overdueCount: Int,
    urgentCount: Int,
    pendingToggleIds: List<String>,
    now: ZonedDateTime,
    nowMillis: Long,
    dark: Boolean,
    modifier: Modifier = Modifier,
    onOpenDeadlines: () -> Unit,
    onEditScheduleItem: ((ScheduleItem?, ScheduleItemKind) -> Unit)?,
    onAddCourse: (() -> Unit)?,
    onToggleCheck: (ScheduleItem) -> Unit
) {
    val hasOverdue = overdueCount > 0
    val headerTint = if (hasOverdue) CampusSemanticColors.overdue(dark) else CampusSemanticColors.deadline(dark)
    val totalUrgent = overdueCount + urgentCount
    var showAddMenu by remember { mutableStateOf(false) }
    val showQuickAdd = onEditScheduleItem != null || onAddCourse != null

    ContentCard(
        modifier = modifier,
        tint = if (hasOverdue) CampusSemanticColors.overdue(dark) else null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            CardHeader(
                title = "近期待办",
                icon = Icons.Default.Checklist,
                tint = headerTint,
                badgeText = if (totalUrgent > 0) totalUrgent.toString() else null,
                badgeColor = headerTint,
                onClick = onOpenDeadlines,
                trailingContent = if (showQuickAdd) {
                    {
                        Box {
                            Surface(
                                onClick = { showAddMenu = true },
                                shape = CircleShape,
                                color = MiuixTheme.colorScheme.primary.copy(alpha = 0.12f),
                                modifier = Modifier.size(28.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Default.Add,
                                        contentDescription = "快捷添加",
                                        tint = MiuixTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            AppDropdownMenu(
                                expanded = showAddMenu,
                                onDismissRequest = { showAddMenu = false }
                            ) {
                                onEditScheduleItem?.let { editSchedule ->
                                    AppDropdownMenuItem(
                                        text = "添加作业 / 待办",
                                        leadingIcon = { Icon(Icons.Default.Checklist, null, Modifier.size(18.dp), tint = MiuixTheme.colorScheme.onSurface) },
                                        onClick = {
                                            showAddMenu = false
                                            editSchedule(null, ScheduleItemKind.HOMEWORK)
                                        }
                                    )
                                    AppDropdownMenuItem(
                                        text = "添加日程",
                                        leadingIcon = { Icon(Icons.Default.CalendarToday, null, Modifier.size(18.dp), tint = MiuixTheme.colorScheme.onSurface) },
                                        onClick = {
                                            showAddMenu = false
                                            editSchedule(null, ScheduleItemKind.EVENT)
                                        }
                                    )
                                    AppDropdownMenuItem(
                                        text = "添加自定义考试",
                                        leadingIcon = { Icon(Icons.Default.Description, null, Modifier.size(18.dp), tint = MiuixTheme.colorScheme.onSurface) },
                                        onClick = {
                                            showAddMenu = false
                                            editSchedule(null, ScheduleItemKind.CUSTOM_EXAM)
                                        }
                                    )
                                }
                                onAddCourse?.let { addCourse ->
                                    if (onEditScheduleItem != null) HorizontalDivider(color = MiuixTheme.colorScheme.dividerLine)
                                    AppDropdownMenuItem(
                                        text = "手动添加课程",
                                        leadingIcon = { Icon(Icons.Default.School, null, Modifier.size(18.dp), tint = MiuixTheme.colorScheme.onSurface) },
                                        onClick = {
                                            showAddMenu = false
                                            addCourse()
                                        }
                                    )
                                }
                            }
                        }
                    }
                } else {
                    null
                }
            )

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                deadlines.forEachIndexed { idx, item ->
                    val ddl = item.resolvedDeadlineMillis ?: return@forEachIndexed
                    val isOverdue = ddl < nowMillis
                    val isOptimistic = item.id in pendingToggleIds
                    val checked = item.isCompleted || isOptimistic
                    val accent = scheduleKindAccent(item.kind)
                    Surface(
                        onClick = { onEditScheduleItem?.invoke(item, item.kind) ?: onOpenDeadlines() },
                        shape = groupedItemShape(idx, deadlines.size),
                        color = MiuixTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = item.title,
                                    style = MiuixTheme.textStyles.body2,
                                    fontWeight = FontWeight.Medium,
                                    color = if (checked) MiuixTheme.colorScheme.onSurfaceVariantSummary else MiuixTheme.colorScheme.onSurface,
                                    textDecoration = if (checked) TextDecoration.LineThrough else TextDecoration.None,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val sub = listOfNotNull(
                                    item.courseName.takeIf { it.isNotBlank() && it != item.title },
                                    item.remainingTaskLabel
                                ).joinToString(" · ")
                                if (sub.isNotBlank()) {
                                    Text(
                                        text = sub,
                                        style = MiuixTheme.textStyles.footnote1,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Text(
                                text = formatDeadlineRelative(ddl, now),
                                style = MiuixTheme.textStyles.footnote1,
                                color = if (isOverdue) CampusSemanticColors.overdue(dark) else MiuixTheme.colorScheme.onSurfaceVariantSummary
                            )
                            DeadlineCheckCircle(
                                checked = checked,
                                accent = accent,
                                uncheckedTint = accent.copy(alpha = 0.8f),
                                onToggle = { onToggleCheck(item) }
                            )
                        }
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
    dark: Boolean,
    supportsCheck: Boolean,
    checked: Boolean,
    onToggleCheck: () -> Unit,
    onClick: () -> Unit
) {
    val bgColor = if (isActive) {
        accent.copy(alpha = if (dark) 0.16f else 0.09f)
    } else {
        Color.Transparent
    }
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = bgColor
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 9.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.width(48.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = timeTop,
                    style = MiuixTheme.textStyles.subtitle,
                    fontWeight = FontWeight.SemiBold,
                    color = MiuixTheme.colorScheme.onSurface,
                    maxLines = 1
                )
                if (!timeBottom.isNullOrBlank()) {
                    Text(
                        text = timeBottom,
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        maxLines = 1
                    )
                }
            }
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(28.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(accent)
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = title,
                    style = MiuixTheme.textStyles.subtitle,
                    fontWeight = FontWeight.SemiBold,
                    color = if (checked) MiuixTheme.colorScheme.onSurfaceVariantSummary else MiuixTheme.colorScheme.onSurface,
                    textDecoration = if (checked) TextDecoration.LineThrough else TextDecoration.None,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (meta.isNotBlank()) {
                    Text(
                        text = meta,
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            badge?.let { StatusPill(text = it, color = accent) }
            if (supportsCheck) {
                DeadlineCheckCircle(
                    checked = checked,
                    accent = accent,
                    uncheckedTint = accent.copy(alpha = 0.8f),
                    onToggle = onToggleCheck
                )
            }
        }
    }
}

@Composable
private fun HomeCourseRow(
    block: CourseBlock,
    accent: Color,
    badge: String?,
    dark: Boolean,
    periodSchedule: PeriodScheduleConfig = Periods.current,
    onClick: () -> Unit
) {
    val range = Periods.range(block, periodSchedule)
    val highlighted = badge != null
    val bgColor = if (highlighted) {
        accent.copy(alpha = if (dark) 0.16f else 0.09f)
    } else {
        Color.Transparent
    }
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = bgColor
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 9.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.width(48.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = range.substringBefore('–'),
                    style = MiuixTheme.textStyles.subtitle,
                    fontWeight = FontWeight.SemiBold,
                    color = MiuixTheme.colorScheme.onSurface,
                    maxLines = 1
                )
                Text(
                    text = range.substringAfter('–'),
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    maxLines = 1
                )
            }
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(28.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(accent)
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = block.name,
                    style = MiuixTheme.textStyles.subtitle,
                    fontWeight = FontWeight.SemiBold,
                    color = MiuixTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                val meta = listOf(block.room, block.teacher)
                    .filter(String::isNotBlank)
                    .joinToString(" · ")
                if (meta.isNotBlank()) {
                    Text(
                        text = meta,
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            badge?.let { StatusPill(text = it, color = accent) }
        }
    }
}

@Composable
private fun HomeExamOverviewCard(
    nextExam: ExamDisplayItem?,
    examDays: Long?,
    isStandalone: Boolean,
    dark: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val tint = CampusSemanticColors.exam(dark)
    val harmonizedTint = rememberHarmonizedSemantic(tint)
    ContentCard(
        modifier = modifier,
        tint = tint,
        onClick = onClick
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            CardHeader(
                title = if (nextExam == null) "考试安排" else "下一场考试",
                icon = Icons.Default.Description,
                tint = tint,
                badgeText = if (nextExam?.isOnline == true) "线上" else null,
                badgeColor = rememberHarmonizedSemantic(CampusSemanticColors.onlineStudy(dark)),
                showChevron = true
            )
            if (nextExam != null) {
                val exam = nextExam.exam
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = exam.course.ifBlank { exam.name },
                            style = MiuixTheme.textStyles.title4,
                            fontWeight = FontWeight.SemiBold,
                            color = MiuixTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (exam.time.isNotBlank()) {
                            Text(
                                text = exam.time,
                                style = MiuixTheme.textStyles.footnote1,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                            )
                        }
                        val place = listOf(
                            exam.room,
                            if (!nextExam.isOnline) exam.seat.takeIf { it.isNotBlank() }?.let { "座位 $it" }.orEmpty() else ""
                        ).filter(String::isNotBlank).joinToString(" · ")
                        if (place.isNotBlank()) {
                            Text(
                                text = place,
                                style = MiuixTheme.textStyles.footnote1,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                            )
                        }
                    }

                    examDays?.let { days ->
                        if (days <= 0L) {
                            Text(
                                text = "今天",
                                style = MiuixTheme.textStyles.title2,
                                fontWeight = FontWeight.Bold,
                                color = harmonizedTint
                            )
                        } else {
                            Row(verticalAlignment = Alignment.Bottom) {
                                Text(
                                    text = "$days",
                                    style = MiuixTheme.textStyles.title2,
                                    fontWeight = FontWeight.Bold,
                                    color = harmonizedTint
                                )
                                Spacer(Modifier.width(2.dp))
                                Text(
                                    text = "天后",
                                    style = MiuixTheme.textStyles.body2,
                                    fontWeight = FontWeight.SemiBold,
                                    color = harmonizedTint.copy(alpha = 0.85f),
                                    modifier = Modifier.padding(bottom = 3.dp)
                                )
                            }
                        }
                    }
                }
            } else {
                Text(
                    text = if (isStandalone) "暂无待考科目 · 查看或添加考试" else "暂无待考科目",
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                )
            }
        }
    }
}

@Composable
private fun HomeElectricityCard(
    campus: CampusState,
    needsCasBind: Boolean,
    dark: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val low = !needsCasBind && campus.electric?.balance?.toBigDecimalOrNull()?.let { it < 10.toBigDecimal() } == true
    val tint = if (low) CampusSemanticColors.overdue(dark) else CampusSemanticColors.electricity(dark)
    val harmonizedTint = rememberHarmonizedSemantic(tint)
    val balanceLabel = campus.dorm?.balanceLabel ?: "剩余电量"
    val unit = campus.dorm?.balanceUnit ?: "度"

    ContentCard(
        modifier = modifier,
        tint = tint,
        onClick = onClick
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            CardHeader(
                title = balanceLabel,
                icon = Icons.Default.Bolt,
                tint = tint,
                showChevron = true
            )
            Spacer(Modifier.weight(1f, fill = true))
            val electric = campus.electric
            when {
                needsCasBind -> Text(
                    text = "绑定统一身份认证后查看",
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                )
                electric != null -> Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            text = electric.balance,
                            style = MiuixTheme.textStyles.title2,
                            fontWeight = FontWeight.Bold,
                            color = if (low) harmonizedTint else MiuixTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.width(3.dp))
                        Text(
                            text = unit,
                            style = MiuixTheme.textStyles.subtitle,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.padding(bottom = 3.dp)
                        )
                    }
                    val checked = Instant.ofEpochMilli(electric.checkedAt)
                        .atZone(SchoolZone)
                        .format(DateTimeFormatter.ofPattern("HH:mm"))
                    val caption = listOfNotNull(
                        campus.dorm?.building?.name?.takeIf { it.isNotBlank() },
                        checked
                    ).joinToString(" · ")
                    Text(
                        text = caption,
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                else -> Text(
                    text = when {
                        campus.dorm == null -> "还没选宿舍"
                        campus.error == null -> "还没查到"
                        else -> "查询失败"
                    },
                    style = MiuixTheme.textStyles.footnote1,
                    color = if (campus.error != null) CampusSemanticColors.overdue(dark) else MiuixTheme.colorScheme.onSurfaceVariantSummary
                )
            }
        }
    }
}

@Composable
private fun HomeHolidayCard(
    event: CampusEvent,
    today: LocalDate,
    dark: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val tint = CampusSemanticColors.holiday(dark)
    val days = ChronoUnit.DAYS.between(today, event.date)

    ContentCard(
        modifier = modifier,
        tint = tint,
        onClick = onClick
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            CardHeader(
                title = "${event.title}还有",
                icon = Icons.Default.EventAvailable,
                tint = tint,
                showChevron = true
            )
            Spacer(Modifier.weight(1f, fill = true))
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (days <= 0L) {
                    Text(
                        text = "今天",
                        style = MiuixTheme.textStyles.title2,
                        fontWeight = FontWeight.Bold,
                        color = MiuixTheme.colorScheme.onSurface
                    )
                } else {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            text = "$days",
                            style = MiuixTheme.textStyles.title2,
                            fontWeight = FontWeight.Bold,
                            color = MiuixTheme.colorScheme.onSurface
                        )
                        Spacer(Modifier.width(3.dp))
                        Text(
                            text = "天",
                            style = MiuixTheme.textStyles.subtitle,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.padding(bottom = 3.dp)
                        )
                    }
                }
                Text(
                    text = "${event.date.monthValue}月${event.date.dayOfMonth}日",
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                )
            }
        }
    }
}
