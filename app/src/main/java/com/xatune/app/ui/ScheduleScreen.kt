package com.xatune.app.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.School
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.xatune.app.model.CourseBlock
import com.xatune.app.model.parsedMonday
import com.xatune.app.model.DayEntry
import com.xatune.app.model.DaySchedule
import com.xatune.app.model.DeadlineUrgency
import com.xatune.app.model.ScheduleAggregator
import com.xatune.app.model.ScheduleDataIndex
import com.xatune.app.model.ScheduleItem
import com.xatune.app.model.ScheduleItemKind
import kotlinx.coroutines.flow.distinctUntilChanged
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * 日程页面（日程时间线 + DDL 看板 + 考试安排路由）。
 * 使用现有 HelperViewModel 与 Theme；不修改任何既有页面。
 */
@Composable
fun ScheduleScreen(
    controller: ScheduleController,
    modifier: Modifier = Modifier,
    showBack: Boolean = false,
    onBack: (() -> Unit)? = null,
    onOpenCourse: ((CourseBlock) -> Unit)? = null,
    onAddManualCourse: (() -> Unit)? = null,
    onSyncOnline: (() -> Unit)? = null
) {
    val ui by controller.ui.collectAsStateWithLifecycle()

    if (ui.tab == ScheduleTab.EXAMS) {
        ScheduleExamScreen(
            controller = controller,
            ui = ui,
            modifier = modifier,
            showBack = true,
            onBack = { controller.closeExams() },
            onSyncOnline = onSyncOnline
        )
        return
    }

    var showAddMenu by remember { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<ScheduleItem?>(null) }

    Scaffold(
        modifier = modifier,
        topBar = {
            ScheduleTopBar(
                title = "日程",
                showBack = showBack,
                onBack = onBack,
                showRefresh = !ui.isDemo,
                onRefresh = { controller.refresh() },
                addExpanded = showAddMenu,
                onAddExpandedChange = { showAddMenu = it },
                onAdd = { kind ->
                    controller.openEditor(
                        item = null,
                        initialKind = kind,
                        initialDate = ui.selectedDate
                    )
                },
                onAddManualCourse = { onAddManualCourse?.invoke() ?: controller.openCourses() },
                onImportTimetable = { controller.importTimetable() }
            )
        }
    ) { padding ->
        ResponsiveWidthBox(modifier = Modifier.padding(padding).fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                ScheduleModeBar(
                    mode = ui.displayMode,
                    onSelect = { mode ->
                        if (mode == ScheduleDisplayMode.DEADLINES) controller.openDdl() else controller.openTimeline()
                    }
                )
                when (ui.displayMode) {
                    ScheduleDisplayMode.DAY -> ScheduleDayTimeline(
                        ui = ui,
                        controller = controller,
                        onOpenCourse = onOpenCourse,
                        onRequestDelete = { deleteTarget = it }
                    )
                    ScheduleDisplayMode.DEADLINES -> ScheduleDeadlineBoard(
                        ui = ui,
                        controller = controller,
                        onRequestDelete = { deleteTarget = it }
                    )
                }
            }
        }
    }

    deleteTarget?.let { item ->
        ScheduleDeleteDialog(
            title = "删除「${item.title}」？",
            detail = "删除后无法恢复。",
            onConfirm = { controller.deleteItem(item.id) },
            onDismiss = { deleteTarget = null }
        )
    }

    ui.editor?.let { request ->
        ScheduleItemEditorSheet(
            request = request,
            ui = ui,
            onSave = { controller.saveItem(it) },
            onDelete = { item -> controller.deleteItem(item.id) },
            onDismiss = { controller.closeEditor() }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ScheduleTopBar(
    title: String,
    showBack: Boolean,
    onBack: (() -> Unit)?,
    showRefresh: Boolean,
    onRefresh: () -> Unit,
    addExpanded: Boolean,
    onAddExpandedChange: (Boolean) -> Unit,
    onAdd: (ScheduleItemKind) -> Unit,
    onAddManualCourse: () -> Unit,
    onImportTimetable: () -> Unit
) {
    TopAppBar(
        title = { Text(title, fontWeight = FontWeight.SemiBold) },
        navigationIcon = {
            if (showBack) {
                IconButton(onClick = { onBack?.invoke() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                }
            }
        },
        actions = {
            if (showRefresh) {
                IconButton(onClick = onRefresh) {
                    Icon(Icons.Default.Refresh, contentDescription = "刷新")
                }
            }
            Box {
                IconButton(onClick = { onAddExpandedChange(true) }) {
                    Icon(Icons.Default.Add, contentDescription = "添加")
                }
                DropdownMenu(
                    expanded = addExpanded,
                    onDismissRequest = { onAddExpandedChange(false) }
                ) {
                    ScheduleAddMenuItem("新建日程", ScheduleItemKind.EVENT) { kind ->
                        onAddExpandedChange(false)
                        onAdd(kind)
                    }
                    ScheduleAddMenuItem("新建作业", ScheduleItemKind.HOMEWORK) { kind ->
                        onAddExpandedChange(false)
                        onAdd(kind)
                    }
                    ScheduleAddMenuItem("新建考试", ScheduleItemKind.CUSTOM_EXAM) { kind ->
                        onAddExpandedChange(false)
                        onAdd(kind)
                    }
                    ScheduleAddMenuItem("线上考试", ScheduleItemKind.ONLINE_EXAM) { kind ->
                        onAddExpandedChange(false)
                        onAdd(kind)
                    }
                    ScheduleAddMenuItem("线上学习", ScheduleItemKind.ONLINE_STUDY) { kind ->
                        onAddExpandedChange(false)
                        onAdd(kind)
                    }
                    HorizontalDivider(Modifier.padding(vertical = 6.dp))
                    DropdownMenuItem(
                        text = { Text("手动添加课程") },
                        onClick = {
                            onAddExpandedChange(false)
                            onAddManualCourse()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("导入课表") },
                        onClick = {
                            onAddExpandedChange(false)
                            onImportTimetable()
                        }
                    )
                }
            }
        }
    )
}

@Composable
private fun ScheduleAddMenuItem(
    label: String,
    kind: ScheduleItemKind,
    onClick: (ScheduleItemKind) -> Unit
) {
    DropdownMenuItem(
        text = { Text(label) },
        leadingIcon = {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(scheduleKindColor(kind))
            )
        },
        onClick = { onClick(kind) }
    )
}

@Composable
private fun ScheduleModeBar(
    mode: ScheduleDisplayMode,
    onSelect: (ScheduleDisplayMode) -> Unit
) {
    val modes = ScheduleDisplayMode.entries
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.Center
    ) {
        SingleChoiceSegmentedButtonRow(Modifier.widthIn(max = 320.dp).fillMaxWidth()) {
            modes.forEachIndexed { index, item ->
                SegmentedButton(
                    selected = item == mode,
                    onClick = { onSelect(item) },
                    shape = SegmentedButtonDefaults.itemShape(index, modes.size),
                    label = { Text(item.label) }
                )
            }
        }
    }
}

// --- 日视图：周历条 + 连续多日时间线 ---

@Composable
private fun ScheduleDayTimeline(
    ui: ScheduleUiState,
    controller: ScheduleController,
    onOpenCourse: ((CourseBlock) -> Unit)?,
    onRequestDelete: (ScheduleItem) -> Unit
) {
    val weekOneMonday = remember(ui.timetable, ui.today) {
        ui.timetable?.parsedMonday() ?: scheduleMondayOf(ui.today)
    }
    val index = remember(
        ui.timetable, weekOneMonday, ui.periodSchedule, ui.hideRemoteCourses,
        ui.officialExams, ui.items, ui.today
    ) {
        ScheduleDataIndex(
            timetable = ui.timetable,
            weekOneMonday = weekOneMonday,
            periodSchedule = ui.periodSchedule,
            hideRemoteCourses = ui.hideRemoteCourses,
            officialExams = ui.officialExams,
            items = ui.items,
            anchor = ui.today
        )
    }
    val days = index.activeDays
    val listState = rememberLazyListState()

    LaunchedEffect(ui.selectedDate, days) {
        val exact = index.exactRowIndex(ui.selectedDate)
        if (exact != null && listState.firstVisibleItemIndex != exact) {
            listState.animateScrollToItem(exact)
        }
    }
    LaunchedEffect(listState, days) {
        snapshotFlow { listState.firstVisibleItemIndex }
            .distinctUntilChanged()
            .collect { rowIndex ->
                val date = days.getOrNull(rowIndex) ?: return@collect
                if (date != controller.ui.value.selectedDate) controller.selectDate(date)
            }
    }

    Column(Modifier.fillMaxSize()) {
        ScheduleWeekStrip(ui = ui, index = index, weekOneMonday = weekOneMonday, controller = controller)
        HorizontalDivider()
        if (days.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(16.dp)) {
                ScheduleEmptyPanel(
                    title = "暂无日程安排",
                    detail = "有课、考试、日程或截止任务时会自动展示在这里",
                    icon = Icons.Default.School,
                    actions = {
                        Button(onClick = { controller.addEventOn(ui.selectedDate) }) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("添加日程")
                        }
                    }
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                items(days, key = { it.toEpochDay() }) { date ->
                    val schedule = remember(index, date) { index.daySchedule(date) }
                    ScheduleDaySection(
                        date = date,
                        schedule = schedule,
                        today = ui.today,
                        now = ui.now,
                        weekNumber = scheduleTimetableWeek(ui.timetable, weekOneMonday, date),
                        onOpenCourse = onOpenCourse,
                        onEditItem = { controller.openEditor(item = it) },
                        onAddHomeworkForCourse = { controller.addHomeworkFor(it) },
                        onToggleCompleted = { controller.toggleCompleted(it.id) },
                        onPostpone = { controller.postponeDeadline(it.id, 1) },
                        onRequestDelete = onRequestDelete,
                        onAddEvent = { controller.addEventOn(date) }
                    )
                }
            }
        }
    }
}

@Composable
private fun ScheduleWeekStrip(
    ui: ScheduleUiState,
    index: ScheduleDataIndex,
    weekOneMonday: LocalDate,
    controller: ScheduleController
) {
    val selectedWeekMonday = remember(ui.selectedDate) { scheduleMondayOf(ui.selectedDate) }
    val baseMonday = remember { scheduleMondayOf(ui.selectedDate) }
    val pageCount = 201
    val centerPage = pageCount / 2
    val pagerState = rememberPagerState(initialPage = centerPage, pageCount = { pageCount })

    LaunchedEffect(selectedWeekMonday) {
        val offset = ChronoUnit.WEEKS.between(baseMonday, selectedWeekMonday).toInt()
        val target = (centerPage + offset).coerceIn(0, pageCount - 1)
        if (pagerState.currentPage != target) pagerState.scrollToPage(target)
    }
    LaunchedEffect(pagerState, baseMonday) {
        snapshotFlow { pagerState.settledPage }
            .distinctUntilChanged()
            .collect { page ->
                val monday = baseMonday.plusWeeks((page - centerPage).toLong())
                val weekdayOffset = (controller.ui.value.selectedDate.dayOfWeek.value - 1).toLong()
                val target = monday.plusDays(weekdayOffset)
                if (target != controller.ui.value.selectedDate) controller.selectDate(target)
            }
    }

    val weekNumber = scheduleTimetableWeek(ui.timetable, weekOneMonday, ui.selectedDate)
    val title = if (weekNumber != null) {
        "${scheduleMonthLabel(ui.selectedDate)} · 第 $weekNumber 周"
    } else {
        scheduleMonthLabel(ui.selectedDate)
    }
    val isTodaySelected = ui.selectedDate == ui.today

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 2.dp, bottom = 8.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { controller.shiftWeek(-1) }) {
                Icon(Icons.Default.KeyboardArrowLeft, contentDescription = "上一周")
            }
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!isTodaySelected) {
                    Spacer(Modifier.width(8.dp))
                    Surface(
                        onClick = { controller.jumpToToday() },
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                        contentColor = MaterialTheme.colorScheme.primary
                    ) {
                        Text(
                            text = "今天",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }
            IconButton(onClick = { controller.shiftWeek(1) }) {
                Icon(Icons.Default.KeyboardArrowRight, contentDescription = "下一周")
            }
        }
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxWidth().height(62.dp),
            pageSpacing = 8.dp
        ) { page ->
            val monday = baseMonday.plusWeeks((page - centerPage).toLong())
            Row(
                modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                for (offset in 0 until 7) {
                    val date = monday.plusDays(offset.toLong())
                    ScheduleWeekDayCell(
                        date = date,
                        selected = date == ui.selectedDate,
                        today = date == ui.today,
                        hasActivity = index.hasActivity(date),
                        modifier = Modifier.weight(1f),
                        onClick = { controller.selectDate(date) }
                    )
                }
            }
        }
    }
}

@Composable
private fun ScheduleWeekDayCell(
    date: LocalDate,
    selected: Boolean,
    today: Boolean,
    hasActivity: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val dayColor = when {
        selected -> MaterialTheme.colorScheme.primary
        today -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurface
    }
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Text(
            text = scheduleWeekdayLabels[date.dayOfWeek.value - 1],
            style = MaterialTheme.typography.labelSmall,
            color = if (selected || today) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
        )
        Box(
            modifier = Modifier
                .size(30.dp)
                .clip(CircleShape)
                .background(
                    when {
                        selected -> MaterialTheme.colorScheme.primary
                        today -> MaterialTheme.colorScheme.primaryContainer
                        else -> Color.Transparent
                    }
                ),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = date.dayOfMonth.toString(),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (selected || today) FontWeight.Bold else FontWeight.Normal,
                color = when {
                    selected -> MaterialTheme.colorScheme.onPrimary
                    today -> MaterialTheme.colorScheme.onPrimaryContainer
                    else -> dayColor
                }
            )
        }
        Box(
            modifier = Modifier
                .size(5.dp)
                .clip(CircleShape)
                .background(
                    if (hasActivity) (if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary)
                    else Color.Transparent
                )
        )
    }
}

@Composable
private fun ScheduleDaySection(
    date: LocalDate,
    schedule: DaySchedule,
    today: LocalDate,
    now: Long,
    weekNumber: Int?,
    onOpenCourse: ((CourseBlock) -> Unit)?,
    onEditItem: (ScheduleItem) -> Unit,
    onAddHomeworkForCourse: (String) -> Unit,
    onToggleCompleted: (ScheduleItem) -> Unit,
    onPostpone: (ScheduleItem) -> Unit,
    onRequestDelete: (ScheduleItem) -> Unit,
    onAddEvent: () -> Unit
) {
    val isToday = date == today
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = scheduleDayTitle(date),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = if (isToday) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
            )
            scheduleRelativeDayTag(date, today)?.let { tag ->
                Surface(
                    shape = CircleShape,
                    color = if (isToday) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = if (isToday) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                ) {
                    Text(
                        text = tag,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            if (weekNumber != null) {
                Text(
                    text = "第${weekNumber}周",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = onAddEvent, modifier = Modifier.size(30.dp)) {
                Icon(
                    Icons.Default.Add,
                    contentDescription = "添加日程",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow
        ) {
            Column(Modifier.fillMaxWidth()) {
                schedule.pinnedItems.forEachIndexed { i, item ->
                    if (i > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                    SchedulePinnedRow(
                        item = item,
                        now = now,
                        onEdit = { onEditItem(item) },
                        onToggleCompleted = { onToggleCompleted(item) },
                        onPostpone = { onPostpone(item) },
                        onRequestDelete = { onRequestDelete(item) }
                    )
                }
                if (schedule.pinnedItems.isNotEmpty() && schedule.timelineEntries.isNotEmpty()) {
                    HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                }
                schedule.timelineEntries.forEachIndexed { i, entry ->
                    if (i > 0) HorizontalDivider(Modifier.padding(start = 72.dp, end = 16.dp))
                    when (entry) {
                        is DayEntry.Course -> ScheduleCourseTimelineRow(
                            block = entry.block,
                            start = entry.startMillis,
                            end = entry.endMillis,
                            onClick = { onOpenCourse?.invoke(entry.block) },
                            onAddHomework = { onAddHomeworkForCourse(entry.block.name) }
                        )
                        is DayEntry.OfficialExam -> ScheduleOfficialExamTimelineRow(
                            exam = entry.exam,
                            start = entry.startMillis,
                            end = entry.endMillis
                        )
                        is DayEntry.Item -> {
                            val moment = entry.item.timelineMoment(date)
                            ScheduleItemTimelineRow(
                                item = entry.item,
                                start = moment?.sortDate ?: entry.item.effectiveDeadline,
                                end = moment?.endDate,
                                secondaryLabel = moment?.secondaryLabel,
                                now = now,
                                onEdit = { onEditItem(entry.item) },
                                onToggleCompleted = { onToggleCompleted(entry.item) },
                                onPostpone = { onPostpone(entry.item) },
                                onRequestDelete = { onRequestDelete(entry.item) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ScheduleCourseTimelineRow(
    block: CourseBlock,
    start: Long,
    end: Long,
    onClick: () -> Unit,
    onAddHomework: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Column(Modifier.width(48.dp)) {
            Text(
                scheduleHmText(start),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                scheduleHmText(end),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(40.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(MaterialTheme.colorScheme.primary)
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = block.name,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            val meta = buildList {
                add("第 ${block.start}–${block.end} 节")
                if (block.teacher.isNotBlank()) add(block.teacher)
                if (block.room.isNotBlank()) add(block.room)
            }.joinToString(" · ")
            Text(
                text = meta,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        IconButton(onClick = onAddHomework, modifier = Modifier.size(36.dp)) {
            Icon(
                Icons.Default.Add,
                contentDescription = "为此课程添加作业",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun ScheduleOfficialExamTimelineRow(
    exam: com.xatune.app.model.Exam,
    start: Long,
    end: Long?
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Column(Modifier.width(48.dp)) {
            Text(
                scheduleHmText(start),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold
            )
            end?.let {
                Text(
                    scheduleHmText(it),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(40.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(scheduleKindColor(ScheduleItemKind.CUSTOM_EXAM))
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = exam.course,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                ScheduleBadgePill("教务", scheduleKindColor(ScheduleItemKind.CUSTOM_EXAM))
            }
            val meta = buildList {
                if (exam.name.isNotBlank() && exam.name != exam.course) add(exam.name)
                if (exam.room.isNotBlank()) add(exam.room)
                if (exam.seat.isNotBlank()) add("座位 ${exam.seat}")
            }.joinToString(" · ")
            if (meta.isNotBlank()) {
                Text(
                    text = meta,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SchedulePinnedRow(
    item: ScheduleItem,
    now: Long,
    onEdit: () -> Unit,
    onToggleCompleted: () -> Unit,
    onPostpone: () -> Unit,
    onRequestDelete: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }
    val completed = item.isCompleted
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onEdit, onLongClick = { menuOpen = true })
            .padding(start = 16.dp, end = 6.dp, top = 11.dp, bottom = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        ScheduleKindIcon(item.kind)
        Column(
            modifier = Modifier.weight(1f).alpha(if (completed) 0.6f else 1f),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            ScheduleItemTitleLine(item = item, completed = completed)
            val meta = scheduleItemMetadata(item)
            if (meta.isNotBlank()) {
                Text(
                    text = meta,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (item.kind.supportsCompletion && !completed) {
                ScheduleStatusBadge(item = item, now = now)
            }
        }
        if (item.kind.supportsCompletion) {
            DeadlineCheckButton(
                checked = completed,
                tint = MaterialTheme.colorScheme.primary,
                uncheckedTint = scheduleKindColor(item.kind),
                size = 22.dp,
                onToggle = onToggleCompleted
            )
        }
        Box {
            IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(34.dp)) {
                Icon(
                    Icons.Default.MoreVert,
                    contentDescription = "更多操作",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
            ScheduleItemActionsMenu(
                expanded = menuOpen,
                item = item,
                displayCompleted = completed,
                onExpandedChange = { menuOpen = it },
                onToggleCompleted = onToggleCompleted,
                onPostpone = onPostpone,
                onEdit = onEdit,
                onDelete = onRequestDelete
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ScheduleItemTimelineRow(
    item: ScheduleItem,
    start: Long?,
    end: Long?,
    secondaryLabel: String?,
    now: Long,
    onEdit: () -> Unit,
    onToggleCompleted: () -> Unit,
    onPostpone: () -> Unit,
    onRequestDelete: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }
    val completed = item.isCompleted
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onEdit, onLongClick = { menuOpen = true })
            .padding(start = 16.dp, end = 6.dp, top = 11.dp, bottom = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Column(Modifier.width(48.dp)) {
            if (start != null) {
                Text(
                    scheduleHmText(start),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }
            if (end != null && end != start) {
                Text(
                    scheduleHmText(end),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            secondaryLabel?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Column(
            modifier = Modifier.weight(1f).alpha(if (completed) 0.6f else 1f),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            ScheduleItemTitleLine(item = item, completed = completed)
            val meta = scheduleItemMetadata(item)
            if (meta.isNotBlank()) {
                Text(
                    text = meta,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (item.kind.supportsCompletion && !completed) {
                ScheduleStatusBadge(item = item, now = now)
            }
        }
        if (item.kind.supportsCompletion) {
            DeadlineCheckButton(
                checked = completed,
                tint = MaterialTheme.colorScheme.primary,
                uncheckedTint = scheduleKindColor(item.kind),
                size = 22.dp,
                onToggle = onToggleCompleted
            )
        }
        Box {
            IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(34.dp)) {
                Icon(
                    Icons.Default.MoreVert,
                    contentDescription = "更多操作",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
            ScheduleItemActionsMenu(
                expanded = menuOpen,
                item = item,
                displayCompleted = completed,
                onExpandedChange = { menuOpen = it },
                onToggleCompleted = onToggleCompleted,
                onPostpone = onPostpone,
                onEdit = onEdit,
                onDelete = onRequestDelete
            )
        }
    }
}

@Composable
private fun ScheduleItemTitleLine(item: ScheduleItem, completed: Boolean) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        ScheduleEventTitle(
            title = item.title,
            completed = completed,
            modifier = Modifier.weight(1f, fill = false)
        )
        ScheduleRemoteBadge(item)
        ScheduleBadgePill(scheduleKindLabel(item), scheduleKindColor(item.kind))
    }
}

// --- DDL 看板 ---

@Composable
private fun ScheduleDeadlineBoard(
    ui: ScheduleUiState,
    controller: ScheduleController,
    onRequestDelete: (ScheduleItem) -> Unit
) {
    val filter = ui.deadlineFilter
    val buckets = remember(ui.items, filter, ui.today, ui.now) {
        ScheduleAggregator.deadlineBuckets(
            items = ui.items,
            kind = filter,
            now = ui.today,
            nowMillis = ui.now,
            includeCompleted = false
        )
    }
    val completed = remember(ui.items, filter) {
        ui.items
            .filter { item ->
                item.kind.isDeadlineBased && item.isCompleted &&
                    (filter == null || item.kind == filter)
            }
            .sortedByDescending { it.completedAt ?: it.updatedAt }
    }
    val filterOptions: List<Pair<String, ScheduleItemKind?>> = listOf(
        "全部" to null,
        "作业" to ScheduleItemKind.HOMEWORK,
        "线上考试" to ScheduleItemKind.ONLINE_EXAM,
        "线上学习" to ScheduleItemKind.ONLINE_STUDY
    )

    Column(Modifier.fillMaxSize()) {
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(filterOptions) { option ->
                val selected = filter == option.second
                val count = remember(ui.items, option.second) {
                    ui.items.count {
                        it.kind.isDeadlineBased && !it.isCompleted &&
                            (option.second == null || it.kind == option.second)
                    }
                }
                FilterChip(
                    selected = selected,
                    onClick = { controller.setDeadlineFilter(option.second) },
                    label = { Text(if (count > 0) "${option.first} $count" else option.first) }
                )
            }
        }

        if (buckets.isEmpty() && completed.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(16.dp)) {
                ScheduleEmptyPanel(
                    title = "暂无待办 DDL",
                    detail = "点击右上角 + 添加作业、线上考试或线上学习截止提醒",
                    icon = Icons.Default.Check,
                    actions = {
                        Button(onClick = {
                            controller.openEditor(
                                item = null,
                                initialKind = ScheduleItemKind.HOMEWORK,
                                initialDate = ui.selectedDate
                            )
                        }) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("添加 DDL")
                        }
                    }
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                buckets.forEach { bucket ->
                    item(key = "header-${bucket.urgency.name}") {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = bucket.urgency.title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = when (bucket.urgency) {
                                    DeadlineUrgency.OVERDUE -> MaterialTheme.colorScheme.error
                                    DeadlineUrgency.TODAY -> Color(0xFFD97706)
                                    else -> MaterialTheme.colorScheme.primary
                                }
                            )
                            Spacer(Modifier.weight(1f))
                            Text(
                                text = bucket.items.size.toString(),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    item(key = "bucket-${bucket.urgency.name}") {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow
                        ) {
                            Column(Modifier.fillMaxWidth()) {
                                bucket.items.forEachIndexed { index, item ->
                                    if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                                    ScheduleDeadlineRow(
                                        item = item,
                                        now = ui.now,
                                        displayCompleted = item.isCompleted,
                                        onEdit = { controller.openEditor(item = item) },
                                        onToggleCompleted = { controller.toggleCompleted(item.id) },
                                        onPostpone = { controller.postponeDeadline(item.id, 1) },
                                        onRequestDelete = { onRequestDelete(item) }
                                    )
                                }
                            }
                        }
                    }
                }

                if (completed.isNotEmpty()) {
                    item(key = "completed-header") {
                        Surface(
                            onClick = { controller.toggleShowCompletedDeadlines() },
                            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "已完成",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = completed.size.toString(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(Modifier.weight(1f))
                                Icon(
                                    if (ui.showCompletedDeadlines) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                    contentDescription = if (ui.showCompletedDeadlines) "收起已完成" else "展开已完成",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    if (ui.showCompletedDeadlines) {
                        item(key = "completed-list") {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(18.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow
                            ) {
                                Column(Modifier.fillMaxWidth()) {
                                    completed.forEachIndexed { index, item ->
                                        if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                                        ScheduleDeadlineRow(
                                            item = item,
                                            now = ui.now,
                                            displayCompleted = item.isCompleted,
                                            onEdit = { controller.openEditor(item = item) },
                                            onToggleCompleted = { controller.toggleCompleted(item.id) },
                                            onPostpone = {},
                                            onRequestDelete = { onRequestDelete(item) }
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ScheduleDeadlineRow(
    item: ScheduleItem,
    now: Long,
    displayCompleted: Boolean,
    onEdit: () -> Unit,
    onToggleCompleted: () -> Unit,
    onPostpone: () -> Unit,
    onRequestDelete: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onEdit, onLongClick = { menuOpen = true })
            .padding(start = 14.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Column(
            modifier = Modifier.weight(1f).alpha(if (displayCompleted) 0.65f else 1f),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ScheduleEventTitle(
                    title = item.title,
                    completed = displayCompleted,
                    modifier = Modifier.weight(1f, fill = false)
                )
                ScheduleRemoteBadge(item)
                ScheduleBadgePill(scheduleKindLabel(item), scheduleKindColor(item.kind))
            }
            val remaining = scheduleRemainingTaskText(item)
            if (item.courseName.isNotBlank() || remaining != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (item.courseName.isNotBlank()) {
                        Text(
                            text = item.courseName,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                    if (remaining != null) {
                        ScheduleBadgePill(remaining, Color(0xFF0F8B8B))
                    }
                }
            }
            val deadline = item.resolvedDeadline
            if (deadline != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = scheduleDateTimeText(deadline),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    if (!displayCompleted) {
                        ScheduleStatusBadge(item = item, now = now)
                    }
                }
            } else {
                Text(
                    text = "未设截止时间",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        DeadlineCheckButton(
            checked = displayCompleted,
            tint = MaterialTheme.colorScheme.primary,
            uncheckedTint = scheduleKindColor(item.kind),
            size = 22.dp,
            onToggle = onToggleCompleted
        )
        Box {
            IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(32.dp)) {
                Icon(
                    Icons.Default.MoreVert,
                    contentDescription = "更多操作",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
            ScheduleItemActionsMenu(
                expanded = menuOpen,
                item = item,
                displayCompleted = displayCompleted,
                onExpandedChange = { menuOpen = it },
                onToggleCompleted = onToggleCompleted,
                onPostpone = if (displayCompleted) null else onPostpone,
                onEdit = onEdit,
                onDelete = onRequestDelete
            )
        }
    }
}
