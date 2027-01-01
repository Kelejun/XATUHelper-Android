@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package com.xatune.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.xatune.app.model.*
import java.time.LocalDate
import java.time.format.DateTimeParseException

data class CourseEditRequest(val kind: EditKind, val block: CourseBlock? = null)

@Composable
private fun NumberChoice(label: String, value: Int, values: IntRange, onChange: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(
            onClick = { open = true },
            modifier = Modifier
                .fillMaxWidth()
                .testTag(label)
        ) {
            Text("$label：$value")
        }
        DropdownMenu(open, { open = false }) {
            values.forEach { number ->
                DropdownMenuItem(
                    text = { Text(number.toString()) },
                    onClick = { open = false; onChange(number) }
                )
            }
        }
    }
}

private fun weekOffsetLabel(offset: Int): String = when {
    offset == 0 -> "不跨周"
    offset > 0 -> "延后 $offset 周"
    else -> "提前 ${-offset} 周"
}

@Composable
private fun WeekOffsetChoice(value: Int, values: IntRange, onChange: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(
            onClick = { open = true },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("周次调整")
        ) {
            Text("周次调整：${weekOffsetLabel(value)}")
        }
        DropdownMenu(open, { open = false }) {
            values.forEach { offset ->
                DropdownMenuItem(
                    text = { Text(weekOffsetLabel(offset)) },
                    onClick = { open = false; onChange(offset) }
                )
            }
        }
    }
}

@Composable
fun TimetableEditDialog(
    state: UiState,
    request: CourseEditRequest,
    onDismiss: () -> Unit,
    onSave: (Timetable, List<TimetableEdit>) -> Unit
) {
    val dark = isSystemInDarkTheme()
    val scope = remember { requireNotNull(state.baseTable) }
    val table = remember { requireNotNull(state.table) }
    val edits = remember { state.edits }
    val block = request.block
    val kind = request.kind
    val title = when (kind) {
        EditKind.ADD -> "添加课程"
        EditKind.MOVE -> "修改课程"
        EditKind.REMOVE -> "移除课程"
    }

    val candidateSlots = remember(table, block, state.hideRemoteCourses) {
        if (block == null) emptyList() else sameCourseSlots(table, block, state.hideRemoteCourses)
    }
    val initialSlotId = remember(candidateSlots, block) {
        candidateSlots.firstOrNull {
            block != null &&
                it.day == block.day &&
                it.start == block.start &&
                it.end == block.end &&
                it.room == block.room &&
                it.teacher == block.teacher
        }?.id ?: block?.id.orEmpty()
    }
    var selectedSlotIds by remember(initialSlotId) {
        mutableStateOf(if (initialSlotId.isNotEmpty()) setOf(initialSlotId) else emptySet())
    }
    val selectedSlots = remember(candidateSlots, selectedSlotIds) {
        candidateSlots.filter { it.id in selectedSlotIds }.ifEmpty {
            candidateSlots.firstOrNull { it.id == initialSlotId }?.let { listOf(it) }.orEmpty()
        }
    }
    val isBatchMode = kind != EditKind.ADD && selectedSlots.size > 1
    val allSameSpan = remember(selectedSlots) {
        selectedSlots.map { it.end - it.start }.distinct().size == 1
    }
    var keepOriginalPeriod by remember { mutableStateOf(false) }

    var name by remember { mutableStateOf(block?.name.orEmpty()) }
    var teacher by remember { mutableStateOf(block?.teacher.orEmpty()) }
    var room by remember { mutableStateOf(block?.room.orEmpty()) }
    var days by remember { mutableStateOf(setOf(block?.day ?: 1)) }
    var start by remember { mutableIntStateOf(block?.start ?: 1) }
    var end by remember { mutableIntStateOf(block?.end ?: 2.coerceAtMost(table.unitCount)) }
    var mode by remember { mutableIntStateOf(0) }
    var first by remember { mutableIntStateOf(state.week) }
    var addSelectedWeeks by remember { mutableStateOf(setOf(state.week.coerceIn(1, 30))) }
    val monday = table.parsedMonday()
    val canUseDates = monday != null
    var firstDate by remember {
        mutableStateOf((monday?.plusWeeks((state.week - 1).toLong()) ?: schoolToday()).toString())
    }
    var lastDate by remember { mutableStateOf(firstDate) }

    val available = remember(selectedSlots, block) {
        if (block == null) emptyList()
        else selectedSlots.flatMap { it.weeks }.filter { it in 1..30 }.distinct().sorted()
    }
    var selected by remember {
        val initialWeeks = if (block == null) emptyList() else {
            val slot = candidateSlots.firstOrNull { it.id == initialSlotId } ?: block
            slot.weeks.filter { it in 1..30 }.distinct().sorted()
        }
        mutableStateOf(
            setOf(state.week).intersect(initialWeeks.toSet()).ifEmpty { initialWeeks.take(1).toSet() }
        )
    }
    var weekOffset by remember { mutableIntStateOf(0) }
    val minOffset = if (selected.isEmpty()) 0 else 1 - selected.min()
    val maxOffset = if (selected.isEmpty()) 0 else 30 - selected.max()
    val effectiveWeekOffset = weekOffset.coerceIn(minOffset, maxOffset)

    LaunchedEffect(selected) {
        weekOffset = weekOffset.coerceIn(minOffset, maxOffset)
    }

    fun applySlotSelection(nextIds: Set<String>) {
        if (nextIds.isEmpty()) return
        val nextSlots = candidateSlots.filter { it.id in nextIds }
        if (nextSlots.isEmpty()) return
        selectedSlotIds = nextSlots.map { it.id }.toSet()
        val unionWeeks = nextSlots.flatMap { it.weeks }.filter { it in 1..30 }.distinct().sorted()
        val trimmed = selected.intersect(unionWeeks.toSet())
        selected = when {
            trimmed.isNotEmpty() -> trimmed
            state.week in unionWeeks -> setOf(state.week)
            else -> unionWeeks.take(1).toSet()
        }
        if (nextSlots.size == 1) {
            val single = nextSlots.single()
            days = setOf(single.day)
            start = single.start
            room = single.room
            keepOriginalPeriod = false
        } else {
            val distinctRooms = nextSlots.map { it.room.trim() }.distinct()
            room = if (distinctRooms.size == 1) distinctRooms.single() else ""
            keepOriginalPeriod = true
        }
    }

    var error by remember { mutableStateOf<String?>(null) }
    var proposedEdits by remember { mutableStateOf<List<TimetableEdit>?>(null) }
    var conflicts by remember { mutableStateOf(emptyList<TimetableConflict>()) }
    val singleAddId = remember { java.util.UUID.randomUUID().toString() }

    fun save() {
        try {
            require(
                state.account == scope.account &&
                    state.selectedSemester == scope.semester.id &&
                    state.kind == scope.kind &&
                    state.edits == edits &&
                    state.baseTable == scope
            ) { "课表已变化，请关闭后重新编辑。" }

            val newEdits: List<TimetableEdit> = if (kind == EditKind.ADD) {
                require(name.isNotBlank()) { "请填写课程名。" }
                require(days.isNotEmpty()) { "请选择上课日。" }
                if (mode == 2) {
                    val baseMonday = requireNotNull(monday) { "当前学期未设置开学日期，请改用按教学周添加。" }
                    val from = LocalDate.parse(firstDate)
                    val to = LocalDate.parse(lastDate)
                    require(from <= to && from >= baseMonday && to <= baseMonday.plusDays(209)) {
                        "日期应在本学期 30 周内，且结束日期不早于开始日期。"
                    }
                }
                val added = when (mode) {
                    0 -> ManualCourse(name.trim(), teacher.trim(), room.trim(), days.sorted(), start, end, firstWeek = first, lastWeek = first)
                    1 -> {
                        val sortedWeeks = addSelectedWeeks.filter { it in 1..30 }.sorted()
                        require(sortedWeeks.isNotEmpty()) { "请选择上课周次。" }
                        val isContiguous = sortedWeeks.size == sortedWeeks.last() - sortedWeeks.first() + 1
                        ManualCourse(
                            name = name.trim(),
                            teacher = teacher.trim(),
                            room = room.trim(),
                            days = days.sorted(),
                            start = start,
                            end = end,
                            firstWeek = sortedWeeks.first(),
                            lastWeek = sortedWeeks.last(),
                            weekList = if (isContiguous) null else sortedWeeks
                        )
                    }
                    else -> ManualCourse(name.trim(), teacher.trim(), room.trim(), days.sorted(), start, end, firstDate = firstDate, lastDate = lastDate)
                }
                require(days.any { added.weeks(it, monday).isNotEmpty() }) { "所选范围内没有上课日期。" }
                listOf(TimetableEdit(singleAddId, kind, added = added))
            } else {
                require(selected.isNotEmpty()) { "请选择影响周次。" }
                val built = if (kind == EditKind.MOVE) {
                    buildBatchMoveEdits(
                        table = table,
                        slots = selectedSlots,
                        selectedWeeks = selected,
                        targetDay = if (isBatchMode) null else days.single(),
                        targetStart = if (isBatchMode && (!allSameSpan || keepOriginalPeriod)) null else start,
                        roomInput = if (isBatchMode && room.isBlank()) null else room.trim(),
                        weekOffset = effectiveWeekOffset
                    )
                } else {
                    buildBatchRemoveEdits(
                        table = table,
                        slots = selectedSlots,
                        selectedWeeks = selected
                    )
                }
                require(built.isNotEmpty()) { "没有可保存的变更，请调整时间、教室或周次。" }
                built
            }

            val after = editTimetable(scope, edits + newEdits)
            require(newEdits.all { after.pending[it.id].isNullOrEmpty() }) { "课程安排已变化，请重新选择课程。" }
            val found = timetableConflicts(after.table, newEdits, state.hideRemoteCourses)
            if (found.isNotEmpty()) {
                proposedEdits = newEdits
                conflicts = found
            } else {
                onSave(scope, edits + newEdits)
                onDismiss()
            }
        } catch (e: Exception) {
            error = if (e is DateTimeParseException) "日期格式应为 yyyy-MM-dd。" else e.message
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        ExpressiveDialogContainer(Modifier.fillMaxSize()) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(title) },
                    navigationIcon = {
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, "取消编辑")
                        }
                    },
                    actions = {
                        TextButton(
                            onClick = ::save,
                            enabled = !state.busy,
                            modifier = Modifier.testTag("saveCourseEdit")
                        ) {
                            Text(if (kind == EditKind.REMOVE) "确认移除" else "保存")
                        }
                    }
                )
            }
        ) { padding ->
            ResponsiveWidthBox(
                maxWidth = 720.dp,
                modifier = Modifier
                    .padding(padding)
                    .fillMaxSize()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 14.dp)
                        .testTag("courseEditor"),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    if (kind == EditKind.ADD) {
                        ContentCard(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier.padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                CardHeader(
                                    title = "课程信息",
                                    icon = Icons.Default.School,
                                    tint = CampusSemanticColors.course(dark)
                                )
                                OutlinedTextField(
                                    value = name,
                                    onValueChange = { name = it },
                                    label = { Text("课程名") },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("courseName"),
                                    singleLine = true
                                )
                                OutlinedTextField(
                                    value = teacher,
                                    onValueChange = { teacher = it },
                                    label = { Text("教师（选填）") },
                                    modifier = Modifier.fillMaxWidth(),
                                    singleLine = true
                                )
                            }
                        }
                    } else {
                        ContentCard(
                            modifier = Modifier.fillMaxWidth(),
                            tint = if (kind == EditKind.REMOVE) CampusSemanticColors.overdue(dark) else CampusSemanticColors.course(dark)
                        ) {
                            Column(
                                modifier = Modifier.padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                CardHeader(
                                    title = if (kind == EditKind.REMOVE) "将移除课程" else "将修改课程",
                                    icon = if (kind == EditKind.REMOVE) Icons.Default.DeleteOutline else Icons.Default.EditCalendar,
                                    tint = if (kind == EditKind.REMOVE) CampusSemanticColors.overdue(dark) else CampusSemanticColors.course(dark),
                                    badgeText = if (isBatchMode) "批量 ${selectedSlots.size} 个时段" else null
                                )
                                Text(
                                    text = requireNotNull(block).name,
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }

                    if (kind != EditKind.ADD && candidateSlots.size > 1) {
                        ContentCard(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier.padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CardHeader(
                                    title = "影响时段",
                                    icon = Icons.Default.ViewWeek,
                                    tint = CampusSemanticColors.course(dark),
                                    trailingText = "已选 ${selectedSlots.size}/${candidateSlots.size}"
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FilterChip(
                                        selected = selectedSlotIds == setOf(initialSlotId),
                                        onClick = { applySlotSelection(setOf(initialSlotId)) },
                                        label = { Text("仅当前时段") }
                                    )
                                    FilterChip(
                                        selected = selectedSlots.size == candidateSlots.size,
                                        onClick = { applySlotSelection(candidateSlots.map { it.id }.toSet()) },
                                        label = { Text("全选本门课") }
                                    )
                                }
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    candidateSlots.forEach { slot ->
                                        val isSelected = slot.id in selectedSlotIds
                                        Surface(
                                            onClick = {
                                                val next = if (isSelected) {
                                                    if (selectedSlotIds.size > 1) selectedSlotIds - slot.id else selectedSlotIds
                                                } else {
                                                    selectedSlotIds + slot.id
                                                }
                                                applySlotSelection(next)
                                            },
                                            shape = RoundedCornerShape(12.dp),
                                            color = if (isSelected) {
                                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                                            } else {
                                                MaterialTheme.colorScheme.surfaceContainer
                                            },
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                                            ) {
                                                Icon(
                                                    imageVector = if (isSelected) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                                                    contentDescription = null,
                                                    tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = "周${weekdayLabelFor(slot.day)} · ${slot.periodText}",
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        fontWeight = FontWeight.Medium
                                                    )
                                                    val meta = listOfNotNull(
                                                        slot.room.takeIf { it.isNotBlank() },
                                                        slot.weeksText.takeIf { it.isNotBlank() }
                                                    ).joinToString(" · ")
                                                    if (meta.isNotBlank()) {
                                                        Text(
                                                            text = meta,
                                                            style = MaterialTheme.typography.bodySmall,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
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

                    if (kind != EditKind.REMOVE) {
                        ContentCard(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier.padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                CardHeader(
                                    title = "时间与地点",
                                    icon = Icons.Default.Schedule,
                                    tint = CampusSemanticColors.course(dark)
                                )
                                if (kind == EditKind.MOVE) {
                                    if (selected.size == 1) {
                                        val sourceWeek = selected.single()
                                        val targetWeek = (sourceWeek + effectiveWeekOffset).coerceIn(1, 30)
                                        NumberChoice("目标周次", targetWeek, 1..30) { weekOffset = it - sourceWeek }
                                    } else if (selected.size > 1) {
                                        WeekOffsetChoice(effectiveWeekOffset, minOffset..maxOffset) { weekOffset = it }
                                        if (effectiveWeekOffset != 0) {
                                            Text(
                                                text = "调至周次：第 ${selected.sorted().joinToString("、") { (it + effectiveWeekOffset).toString() }} 周",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                                OutlinedTextField(
                                    value = room,
                                    onValueChange = { room = it },
                                    label = { Text(if (isBatchMode) "统一教室（留空保持各时段原教室）" else "教室（选填）") },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("courseRoom"),
                                    singleLine = true
                                )
                                if (!isBatchMode) {
                                    val span = if (block == null) 0 else selectedSlots.firstOrNull()?.let { it.end - it.start } ?: (block.end - block.start)
                                    val maximum = if (block == null) table.unitCount else (table.unitCount - span).coerceAtLeast(1)
                                    NumberChoice("起始节次", start.coerceIn(1, maximum), 1..maximum) {
                                        start = it
                                        end = maxOf(end, it)
                                    }
                                    if (block == null) {
                                        NumberChoice("结束节次", end, start..table.unitCount) { end = it }
                                    } else {
                                        Text(
                                            text = "结束节次：${start + span}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Text("上课日", style = MaterialTheme.typography.titleSmall)
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        (1..7).forEach { day ->
                                            FilterChip(
                                                selected = day in days,
                                                onClick = {
                                                    days = if (kind != EditKind.ADD || mode == 0) setOf(day)
                                                    else if (day in days) days - day else days + day
                                                },
                                                label = { Text("周${"一二三四五六日"[day - 1]}") }
                                            )
                                        }
                                    }
                                } else {
                                    Text(
                                        text = "批量修改时保留各时段原有星期。",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    if (allSameSpan) {
                                        val span = selectedSlots.first().let { it.end - it.start }
                                        val maximum = (table.unitCount - span).coerceAtLeast(1)
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            FilterChip(
                                                selected = keepOriginalPeriod,
                                                onClick = { keepOriginalPeriod = true },
                                                label = { Text("保持原节次") }
                                            )
                                            FilterChip(
                                                selected = !keepOriginalPeriod,
                                                onClick = { keepOriginalPeriod = false },
                                                label = { Text("统一调整节次") }
                                            )
                                        }
                                        if (!keepOriginalPeriod) {
                                            NumberChoice("起始节次", start.coerceIn(1, maximum), 1..maximum) { start = it }
                                            Text(
                                                text = "结束节次：${start + span}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    ContentCard(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            if (kind == EditKind.ADD) {
                                CardHeader(
                                    title = "上课周次",
                                    icon = Icons.Default.DateRange,
                                    tint = CampusSemanticColors.course(dark),
                                    trailingText = if (mode == 1 && addSelectedWeeks.isNotEmpty()) "已选 ${addSelectedWeeks.size} 周" else null
                                )
                                val modes = if (canUseDates) listOf("只上一次", "按教学周", "按日期") else listOf("只上一次", "按教学周")
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    modes.forEachIndexed { index, label ->
                                        FilterChip(
                                            selected = mode == index,
                                            onClick = {
                                                mode = index
                                                if (index == 0) days = setOf(days.firstOrNull() ?: 1)
                                            },
                                            label = { Text(label) }
                                        )
                                    }
                                }
                                when (mode) {
                                    0 -> NumberChoice("上课周次", first, 1..30) { first = it }
                                    1 -> WeekGridSelector(
                                        selectedWeeks = addSelectedWeeks,
                                        onSelectionChange = { addSelectedWeeks = it },
                                        referenceWeek = first
                                    )
                                    else -> {
                                        OutlinedTextField(firstDate, { firstDate = it }, label = { Text("开始日期 yyyy-MM-dd") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                                        OutlinedTextField(lastDate, { lastDate = it }, label = { Text("结束日期 yyyy-MM-dd") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                                    }
                                }
                            } else {
                                CardHeader(
                                    title = "影响周次",
                                    icon = Icons.Default.DateRange,
                                    tint = if (kind == EditKind.REMOVE) CampusSemanticColors.overdue(dark) else CampusSemanticColors.course(dark),
                                    trailingText = if (selected.isNotEmpty()) "已选 ${selected.size} 周" else null
                                )
                                WeekGridSelector(
                                    selectedWeeks = selected,
                                    onSelectionChange = { selected = it },
                                    availableWeeks = available,
                                    referenceWeek = state.week
                                )
                            }
                        }
                    }

                    error?.let { ErrorCard(it) }
                }
            }
        }
        }
    }

    proposedEdits?.let { pendingEdits ->
        AlertDialog(
            onDismissRequest = { proposedEdits = null },
            title = { Text("时间冲突") },
            text = {
                Text(conflicts.joinToString("\n") { "${it.name} · 第 ${it.weeks.joinToString("、")} 周" })
            },
            confirmButton = {
                TextButton(onClick = { onSave(scope, edits + pendingEdits); onDismiss() }) {
                    Text("仍然保存")
                }
            },
            dismissButton = {
                TextButton(onClick = { proposedEdits = null }) {
                    Text("返回调整")
                }
            }
        )
    }
}

@Composable
fun TimetableHistoryDialog(
    state: UiState,
    onDismiss: () -> Unit,
    onSave: (Timetable, List<TimetableEdit>) -> Unit
) {
    val dark = isSystemInDarkTheme()
    val base = state.baseTable ?: return
    var undo by remember { mutableStateOf<TimetableEdit?>(null) }
    var repair by remember { mutableStateOf<Pair<TimetableEdit, List<TimetableConflict>>?>(null) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        ExpressiveDialogContainer(Modifier.fillMaxSize()) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text("我的课表修改") },
                    navigationIcon = {
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, "关闭修改记录")
                        }
                    }
                )
            }
        ) { padding ->
            ResponsiveWidthBox(
                maxWidth = 720.dp,
                modifier = Modifier
                    .padding(padding)
                    .fillMaxSize()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (state.edits.isEmpty()) {
                        EmptyState(
                            title = "暂无课表修改",
                            detail = "你在课表中添加、调整或移除的课程记录会显示在这里。",
                            icon = Icons.Default.History
                        )
                    }
                    state.edits.lastOrNull()?.let { last ->
                        OutlinedButton(onClick = { undo = last }, enabled = !state.busy) {
                            Icon(Icons.AutoMirrored.Filled.Undo, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("撤销上一次修改")
                        }
                    }
                    state.edits.asReversed().forEach { edit ->
                        val isPending = !state.pendingEdits[edit.id].isNullOrEmpty()
                        val tint = when {
                            isPending -> CampusSemanticColors.overdue(dark)
                            edit.kind == EditKind.REMOVE -> CampusSemanticColors.overdue(dark)
                            edit.kind == EditKind.ADD -> CampusSemanticColors.plan(dark)
                            else -> CampusSemanticColors.course(dark)
                        }
                        ContentCard(
                            modifier = Modifier.fillMaxWidth(),
                            tint = if (isPending) tint else null
                        ) {
                            Column(
                                modifier = Modifier.padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                CardHeader(
                                    title = when (edit.kind) {
                                        EditKind.ADD -> "添加课程"
                                        EditKind.MOVE -> "修改课程"
                                        EditKind.REMOVE -> "移除课程"
                                    },
                                    icon = when (edit.kind) {
                                        EditKind.ADD -> Icons.Default.AddCircleOutline
                                        EditKind.MOVE -> Icons.Default.EditCalendar
                                        EditKind.REMOVE -> Icons.Default.RemoveCircleOutline
                                    },
                                    tint = tint,
                                    badgeText = if (isPending) "待确认" else null,
                                    badgeColor = CampusSemanticColors.overdue(dark)
                                )
                                Text(
                                    text = edit.added?.name ?: edit.source?.name.orEmpty(),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                edit.added?.let { added ->
                                    Text(
                                        text = "周${added.days.sorted().joinToString("、") { "一二三四五六日"[it - 1].toString() }} · 第 ${added.start}–${added.end} 节",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = when {
                                            added.firstDate != null -> "${added.firstDate} – ${added.lastDate}"
                                            !added.weekList.isNullOrEmpty() -> formatWeeksText(added.weekList)
                                            added.firstWeek == added.lastWeek -> "第 ${added.firstWeek} 周"
                                            else -> "第 ${added.firstWeek}–${added.lastWeek} 周"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    if (added.room.isNotBlank()) {
                                        Text(
                                            text = added.room,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                val baseMonday = base.parsedMonday()
                                edit.source?.let { source ->
                                    val weeks = source.anchors.mapNotNull { it.resolve(baseMonday) }
                                    Text(
                                        text = "影响周次：${weeks.joinToString("、")}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    edit.destination?.takeIf { it.weekOffset != 0 }?.let { dest ->
                                        Text(
                                            text = "调至周次：${weeks.map { it + dest.weekOffset }.joinToString("、")}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                state.pendingEdits[edit.id]?.let { weeks ->
                                    Text(
                                        text = "待确认 · 第 ${weeks.joinToString("、")} 周",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                    if (edit.source == null) {
                                        Text("课程节次已超出当前课表范围，可撤销后重新添加。", style = MaterialTheme.typography.bodySmall)
                                    }
                                    val source = edit.source
                                    if (source != null) {
                                        val earlier = state.edits.takeWhile { it.id != edit.id }
                                        val previous = editTimetable(base, earlier).table
                                        weeks.forEach { week ->
                                            val candidates = blocksFor(previous.courses, week).filter {
                                                it.key == source.key && it.end - it.start + 1 == source.ids.size
                                            }
                                            if (candidates.isEmpty()) {
                                                Text("第 $week 周没有可重新应用的安排。", style = MaterialTheme.typography.bodySmall)
                                            }
                                            candidates.forEach { candidate ->
                                                TextButton(
                                                    onClick = {
                                                        val index = source.anchors.indexOfFirst { it.resolve(baseMonday) == week }
                                                        if (index < 0) return@TextButton
                                                        val ids = sourceFor(previous, candidate, listOf(week)).ids
                                                        val updated = edit.copy(source = source.copy(replacements = source.replacements + (index to ids)))
                                                        val after = editTimetable(base, earlier + updated).table
                                                        repair = updated to timetableConflicts(after, updated, state.hideRemoteCourses)
                                                    },
                                                    enabled = !state.busy
                                                ) {
                                                    Text("重新应用：第 $week 周 · 周${"一二三四五六日"[candidate.day - 1]} · ${candidate.periodText} · ${candidate.room}")
                                                }
                                            }
                                        }
                                    }
                                }
                                TextButton(onClick = { undo = edit }, enabled = !state.busy) {
                                    Text(if (edit.source?.key?.startsWith("local-") == false) "恢复教务安排" else "撤销这项修改")
                                }
                            }
                        }
                    }
                }
            }
        }
        }
    }
    undo?.let { edit ->
        AlertDialog(
            onDismissRequest = { undo = null },
            title = { Text("撤销这项修改？") },
            text = { Text("后续针对同一次课程的修改可能需要重新确认。") },
            confirmButton = {
                TextButton(onClick = { onSave(base, state.edits.filter { it.id != edit.id }); undo = null }) {
                    Text("撤销修改")
                }
            },
            dismissButton = {
                TextButton(onClick = { undo = null }) { Text("取消") }
            }
        )
    }
    repair?.let { (edit, conflicts) ->
        AlertDialog(
            onDismissRequest = { repair = null },
            title = { Text(if (conflicts.isEmpty()) "重新应用修改？" else "重新应用后有课程冲突") },
            text = {
                Text(if (conflicts.isEmpty()) edit.title else conflicts.joinToString("\n") { "${it.name} · 第 ${it.weeks.joinToString("、")} 周" })
            },
            confirmButton = {
                TextButton(onClick = {
                    onSave(base, state.edits.map { if (it.id == edit.id) edit else it })
                    repair = null
                }) {
                    Text(if (conflicts.isEmpty()) "重新应用" else "仍然保存")
                }
            },
            dismissButton = {
                TextButton(onClick = { repair = null }) { Text("取消") }
            }
        )
    }
}
