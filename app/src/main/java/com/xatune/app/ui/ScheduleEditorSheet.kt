package com.xatune.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xatune.app.model.DeadlinePreset
import com.xatune.app.model.ScheduleAggregator
import com.xatune.app.model.ScheduleItem
import com.xatune.app.model.ScheduleItemKind
import com.xatune.app.model.ScheduleItemSource
import com.xatune.app.model.SchoolZone
import com.xatune.app.model.millisToZoned
import com.xatune.app.model.startOfDay
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

private val editorTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

/**
 * 日程课程匹配器（移植自 iOS ScheduleCourseMatcher）：按关联课程与标题把候选课程置顶排序。
 */
internal object ScheduleCourseMatcher {
    fun ranked(candidates: List<String>, courseName: String, title: String = ""): List<String> {
        val unique = candidates.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val queryCourse = courseName.trim()
        val queryTitle = title.trim()
        return unique.sortedWith(
            Comparator { lhs, rhs ->
                val l = matchRank(lhs, queryCourse, queryTitle)
                val r = matchRank(rhs, queryCourse, queryTitle)
                if (l != r) l.compareTo(r) else lhs.compareTo(rhs, ignoreCase = true)
            }
        )
    }

    private fun matchRank(candidate: String, queryCourse: String, queryTitle: String): Int {
        val lowCandidate = candidate.lowercase()
        val lowCourse = queryCourse.lowercase()
        if (lowCourse.isNotEmpty()) {
            if (lowCandidate == lowCourse) return 0
            if (lowCandidate.startsWith(lowCourse) || lowCourse.startsWith(lowCandidate)) return 1
            if (lowCandidate.contains(lowCourse) || lowCourse.contains(lowCandidate)) return 2
        }
        val lowTitle = queryTitle.lowercase()
        if (lowTitle.isNotEmpty()) {
            if (lowTitle.contains(lowCandidate) || (lowCandidate.length >= 2 && lowCandidate.contains(lowTitle))) {
                return 3
            }
        }
        return 4
    }
}

private fun defaultStartMillis(date: LocalDate, now: Long): Long {
    val nowZoned = millisToZoned(now)
    val hour = if (date == startOfDay(now)) minOf(22, nowZoned.hour + 1) else 9
    return date.atTime(hour, 0).atZone(SchoolZone).toInstant().toEpochMilli()
}

private fun defaultDeadlineMillis(date: LocalDate): Long =
    date.atTime(LocalTime.of(23, 59)).atZone(SchoolZone).toInstant().toEpochMilli()

private fun titlePlaceholder(kind: ScheduleItemKind): String = when (kind) {
    ScheduleItemKind.EVENT -> "日程标题（如 班会 / 社团例会）"
    ScheduleItemKind.HOMEWORK -> "作业或任务标题"
    ScheduleItemKind.CUSTOM_EXAM -> "考试名称（如 大学英语六级）"
    ScheduleItemKind.ONLINE_EXAM -> "线上考试名称"
    ScheduleItemKind.ONLINE_STUDY -> "学习内容（如 章节任务点 / 线上课程）"
}

private fun locationPlaceholder(kind: ScheduleItemKind): String = when (kind) {
    ScheduleItemKind.EVENT -> "地点（可选）"
    ScheduleItemKind.HOMEWORK -> "提交平台（可选，如 学习通）"
    ScheduleItemKind.CUSTOM_EXAM -> "考场 / 地点（可选）"
    ScheduleItemKind.ONLINE_EXAM -> "考试平台（可选，如 学习通 / 雨课堂）"
    ScheduleItemKind.ONLINE_STUDY -> "学习平台（可选，如 学习通 / 智慧树）"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ScheduleItemEditorSheet(
    request: ScheduleEditorRequest,
    ui: ScheduleUiState,
    onSave: (ScheduleItem) -> Unit,
    onDelete: (ScheduleItem) -> Unit,
    onDismiss: () -> Unit
) {
    val editingItem = request.item
    val now = remember { System.currentTimeMillis() }
    val baseStart = remember(request) { defaultStartMillis(request.initialDate, now) }
    val baseDeadline = remember(request) { defaultDeadlineMillis(request.initialDate) }
    val resolvedInitialKind = remember(request) {
        val initial = editingItem?.kind ?: request.initialKind
        if (initial in ScheduleItemKind.entries) initial else ScheduleItemKind.EVENT
    }
    val initialOrderedKinds = remember(request) {
        listOf(resolvedInitialKind) + ScheduleItemKind.entries.filter { it != resolvedInitialKind }
    }
    val initialResolvedDeadline = remember(request) { editingItem?.resolvedDeadline }

    var kind by remember(request) { mutableStateOf(resolvedInitialKind) }
    var title by remember(request) { mutableStateOf(editingItem?.title ?: "") }
    var courseName by remember(request) { mutableStateOf(editingItem?.courseName ?: request.initialCourseName) }
    var location by remember(request) { mutableStateOf(editingItem?.location ?: "") }
    var seat by remember(request) { mutableStateOf(editingItem?.seat ?: "") }
    var note by remember(request) { mutableStateOf(editingItem?.note ?: "") }
    var isAllDay by remember(request) { mutableStateOf(editingItem?.isAllDay ?: false) }
    val initialStart = editingItem?.startDate ?: baseStart
    var startDate by remember(request) { mutableStateOf(initialStart) }
    var endDate by remember(request) {
        mutableStateOf(
            editingItem?.endDate ?: (initialStart + if (resolvedInitialKind == ScheduleItemKind.CUSTOM_EXAM) 7_200_000L else 3_600_000L)
        )
    }
    var hasDeadline by remember(request) {
        mutableStateOf(editingItem?.let { it.resolvedDeadline != null || it.source == ScheduleItemSource.MANUAL } ?: true)
    }
    var deadlineMillis by remember(request) {
        mutableStateOf(editingItem?.resolvedDeadline ?: baseDeadline)
    }
    var hasOpenWindow by remember(request) {
        mutableStateOf(editingItem?.kind == ScheduleItemKind.ONLINE_EXAM && editingItem.startDate != null)
    }
    var hasDurationLimit by remember(request) { mutableStateOf((editingItem?.durationMinutes ?: 0) > 0) }
    var durationMinutes by remember(request) { mutableStateOf(maxOf(15, editingItem?.durationMinutes ?: 90)) }
    var hasRemainingTasks by remember(request) {
        mutableStateOf(editingItem?.remainingTaskCount != null || (editingItem == null && resolvedInitialKind == ScheduleItemKind.ONLINE_STUDY))
    }
    var remainingTaskCount by remember(request) { mutableStateOf(maxOf(0, editingItem?.remainingTaskCount ?: 3)) }
    var resetManualDeadline by remember(request) { mutableStateOf(false) }
    var showCoursePicker by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    val trimmedTitle = title.trim()
    val trimmedCourse = courseName.trim()
    val canSave = trimmedTitle.isNotEmpty() || (kind == ScheduleItemKind.ONLINE_STUDY && trimmedCourse.isNotEmpty())

    val rankedCourses = remember(ui.suggestedCourseNames, courseName, title) {
        ScheduleCourseMatcher.ranked(ui.suggestedCourseNames, courseName, title)
    }
    val presets = remember { ScheduleAggregator.deadlinePresets(now) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    fun switchKind(next: ScheduleItemKind) {
        val old = kind
        kind = next
        if (old != ScheduleItemKind.CUSTOM_EXAM && next == ScheduleItemKind.CUSTOM_EXAM && endDate <= startDate) {
            endDate = startDate + 7_200_000L
        }
        if (next == ScheduleItemKind.ONLINE_STUDY && !hasRemainingTasks && editingItem == null) {
            hasRemainingTasks = true
        }
    }

    fun applyDeadlineEdits(base: ScheduleItem): ScheduleItem {
        if (resetManualDeadline) return base.copy(manualDeadline = false)
        if (!hasDeadline) {
            val manual = if (initialResolvedDeadline != null) true else base.manualDeadline
            return base.copy(
                deadline = null,
                deadlineAnchor = null,
                remainingSecondsAtSync = null,
                manualDeadline = manual
            )
        }
        val initial = initialResolvedDeadline
        if (initial != null && kotlin.math.abs(deadlineMillis - initial) < 1000L) return base
        return base.copy(
            deadline = deadlineMillis,
            deadlineAnchor = null,
            remainingSecondsAtSync = null,
            manualDeadline = true
        )
    }

    fun save() {
        if (!canSave) return
        val finalTitle = trimmedTitle.ifEmpty { trimmedCourse }
        var item = (editingItem ?: ScheduleItem(kind = kind, title = finalTitle)).copy(
            kind = kind,
            title = finalTitle,
            courseName = if (kind.isDeadlineBased) trimmedCourse else "",
            location = location.trim(),
            seat = if (kind == ScheduleItemKind.CUSTOM_EXAM) seat.trim() else "",
            note = note.trim(),
            updatedAt = System.currentTimeMillis()
        )
        item = when (kind) {
            ScheduleItemKind.EVENT -> item.copy(
                isAllDay = isAllDay,
                startDate = startDate,
                endDate = if (isAllDay) startDate else maxOf(startDate, endDate),
                deadline = null,
                deadlineAnchor = null,
                remainingSecondsAtSync = null,
                durationMinutes = null,
                remainingTaskCount = null,
                isCompleted = false,
                completedAt = null,
                manualCompleted = false
            )
            ScheduleItemKind.CUSTOM_EXAM -> item.copy(
                isAllDay = false,
                startDate = startDate,
                endDate = maxOf(startDate, endDate),
                deadline = null,
                deadlineAnchor = null,
                remainingSecondsAtSync = null,
                durationMinutes = null,
                remainingTaskCount = null,
                isCompleted = false,
                completedAt = null,
                manualCompleted = false
            )
            ScheduleItemKind.HOMEWORK -> applyDeadlineEdits(
                item.copy(
                    isAllDay = false,
                    startDate = null,
                    endDate = null,
                    durationMinutes = null,
                    remainingTaskCount = null
                )
            )
            ScheduleItemKind.ONLINE_EXAM -> applyDeadlineEdits(
                item.copy(
                    isAllDay = false,
                    startDate = if (hasOpenWindow) startDate else null,
                    endDate = null,
                    durationMinutes = if (hasDurationLimit) durationMinutes else null,
                    remainingTaskCount = null
                )
            )
            ScheduleItemKind.ONLINE_STUDY -> applyDeadlineEdits(
                item.copy(
                    isAllDay = false,
                    startDate = null,
                    endDate = null,
                    durationMinutes = null,
                    remainingTaskCount = if (hasRemainingTasks) remainingTaskCount else null
                )
            )
        }
        onSave(item)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.92f)
                .imePadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 8.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (editingItem == null) "添加${kind.label}" else "编辑${kind.label}",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                if (editingItem != null) {
                    IconButton(onClick = { showDeleteConfirm = true }) {
                        Icon(
                            Icons.Default.Delete,
                            contentDescription = "删除",
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }

            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                if (editingItem != null && editingItem.source == ScheduleItemSource.CHAOXING) {
                    item(key = "source") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            ScheduleFormSectionTitle("学习通来源")
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(18.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    ScheduleFormInfoRow("数据来源", "学习通自动同步")
                                    editingItem.remoteStatusText?.takeIf { it.isNotBlank() }?.let {
                                        ScheduleFormInfoRow("远端状态", it)
                                    }
                                    editingItem.sourceURL?.takeIf { it.isNotBlank() }?.let {
                                        Text(
                                            text = it,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                item(key = "kind") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        ScheduleFormSectionTitle("类型")
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            initialOrderedKinds.forEach { option ->
                                val selected = option == kind
                                Surface(
                                    onClick = { switchKind(option) },
                                    shape = CircleShape,
                                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
                                    contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Icon(
                                            scheduleKindIcon(option),
                                            contentDescription = null,
                                            modifier = Modifier.size(15.dp)
                                        )
                                        Text(
                                            text = option.label,
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                item(key = "basic") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        ScheduleFormSectionTitle("基本信息")
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                OutlinedTextField(
                                    value = title,
                                    onValueChange = { title = it },
                                    modifier = Modifier.fillMaxWidth(),
                                    placeholder = { Text(titlePlaceholder(kind)) },
                                    singleLine = true,
                                    shape = RoundedCornerShape(14.dp),
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done)
                                )
                                if (kind.isDeadlineBased) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        OutlinedTextField(
                                            value = courseName,
                                            onValueChange = { courseName = it },
                                            modifier = Modifier.weight(1f),
                                            placeholder = { Text("关联课程（可选）") },
                                            singleLine = true,
                                            shape = RoundedCornerShape(14.dp),
                                            trailingIcon = if (courseName.isNotEmpty()) {
                                                {
                                                    IconButton(onClick = { courseName = "" }) {
                                                        Icon(
                                                            Icons.Default.Close,
                                                            contentDescription = "清除课程",
                                                            modifier = Modifier.size(18.dp)
                                                        )
                                                    }
                                                }
                                            } else null
                                        )
                                        TextButton(onClick = { showCoursePicker = true }) { Text("选择") }
                                    }
                                    if (rankedCourses.isNotEmpty()) {
                                        LazyRow(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            items(rankedCourses) { course ->
                                                val active = trimmedCourse == course
                                                FilterChip(
                                                    selected = active,
                                                    onClick = { courseName = if (active) "" else course },
                                                    label = {
                                                        Text(
                                                            course,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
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

                item(key = "time") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        ScheduleFormSectionTitle("时间")
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                when (kind) {
                                    ScheduleItemKind.EVENT -> {
                                        ScheduleFormToggle("全天", isAllDay) { isAllDay = it }
                                        ScheduleDateTimeField(
                                            label = "开始",
                                            millis = startDate,
                                            onChange = { next ->
                                                startDate = next
                                                if (endDate < next) endDate = next + 3_600_000L
                                            }
                                        )
                                        if (!isAllDay) {
                                            ScheduleDateTimeField(
                                                label = "结束",
                                                millis = endDate,
                                                onChange = { next -> endDate = maxOf(startDate, next) }
                                            )
                                        }
                                    }
                                    ScheduleItemKind.CUSTOM_EXAM -> {
                                        ScheduleDateTimeField(
                                            label = "开考时间",
                                            millis = startDate,
                                            onChange = { next ->
                                                startDate = next
                                                if (endDate <= next) endDate = next + 7_200_000L
                                            }
                                        )
                                        ScheduleDateTimeField(
                                            label = "结束时间",
                                            millis = endDate,
                                            onChange = { next -> endDate = maxOf(startDate, next) }
                                        )
                                    }
                                    ScheduleItemKind.HOMEWORK -> {
                                        ScheduleFormToggle("设置截止时间", hasDeadline) { hasDeadline = it }
                                        if (hasDeadline) {
                                            ScheduleDateTimeField(
                                                label = "截止时间",
                                                millis = deadlineMillis,
                                                onChange = {
                                                    deadlineMillis = it
                                                    resetManualDeadline = false
                                                }
                                            )
                                            ScheduleDeadlinePresetRow(
                                                presets = presets,
                                                selectedMillis = deadlineMillis,
                                                minimum = null,
                                                onPick = {
                                                    deadlineMillis = it
                                                    resetManualDeadline = false
                                                }
                                            )
                                        }
                                        ChaoxingDeadlineRestoreRow(
                                            editingItem = editingItem,
                                            resetManualDeadline = resetManualDeadline,
                                            onRestore = {
                                                resetManualDeadline = true
                                                editingItem?.resolvedDeadline?.let { deadlineMillis = it }
                                                hasDeadline = true
                                            }
                                        )
                                    }
                                    ScheduleItemKind.ONLINE_EXAM -> {
                                        ScheduleFormToggle("填写开放时间", hasOpenWindow) { hasOpenWindow = it }
                                        if (hasOpenWindow) {
                                            ScheduleDateTimeField(
                                                label = "开放时间",
                                                millis = startDate,
                                                onChange = { next ->
                                                    startDate = next
                                                    if (deadlineMillis < next) deadlineMillis = next + 7_200_000L
                                                }
                                            )
                                        }
                                        ScheduleFormToggle("设置截止时间", hasDeadline) { hasDeadline = it }
                                        if (hasDeadline) {
                                            val minimum = if (hasOpenWindow) startDate else null
                                            ScheduleDateTimeField(
                                                label = "截止时间",
                                                millis = if (minimum != null) maxOf(deadlineMillis, minimum) else deadlineMillis,
                                                onChange = {
                                                    deadlineMillis = if (minimum != null) maxOf(it, minimum) else it
                                                    resetManualDeadline = false
                                                }
                                            )
                                            ScheduleDeadlinePresetRow(
                                                presets = presets,
                                                selectedMillis = deadlineMillis,
                                                minimum = minimum,
                                                onPick = {
                                                    deadlineMillis = it
                                                    resetManualDeadline = false
                                                }
                                            )
                                        }
                                        ChaoxingDeadlineRestoreRow(
                                            editingItem = editingItem,
                                            resetManualDeadline = resetManualDeadline,
                                            onRestore = {
                                                resetManualDeadline = true
                                                editingItem?.resolvedDeadline?.let { deadlineMillis = it }
                                                hasDeadline = true
                                            }
                                        )
                                        ScheduleFormToggle("设置答题限时", hasDurationLimit) { hasDurationLimit = it }
                                        if (hasDurationLimit) {
                                            ScheduleNumberStepper(
                                                label = "限时 $durationMinutes 分钟",
                                                value = durationMinutes,
                                                range = 10..360,
                                                step = 10,
                                                onChange = { durationMinutes = it }
                                            )
                                        }
                                    }
                                    ScheduleItemKind.ONLINE_STUDY -> {
                                        ScheduleFormToggle("设置截止时间", hasDeadline) { hasDeadline = it }
                                        if (hasDeadline) {
                                            ScheduleDateTimeField(
                                                label = "截止时间",
                                                millis = deadlineMillis,
                                                onChange = {
                                                    deadlineMillis = it
                                                    resetManualDeadline = false
                                                }
                                            )
                                            ScheduleDeadlinePresetRow(
                                                presets = presets,
                                                selectedMillis = deadlineMillis,
                                                minimum = null,
                                                onPick = {
                                                    deadlineMillis = it
                                                    resetManualDeadline = false
                                                }
                                            )
                                        }
                                        ChaoxingDeadlineRestoreRow(
                                            editingItem = editingItem,
                                            resetManualDeadline = resetManualDeadline,
                                            onRestore = {
                                                resetManualDeadline = true
                                                editingItem?.resolvedDeadline?.let { deadlineMillis = it }
                                                hasDeadline = true
                                            }
                                        )
                                        ScheduleFormToggle("记录剩余任务点数", hasRemainingTasks) { hasRemainingTasks = it }
                                        if (hasRemainingTasks) {
                                            ScheduleNumberStepper(
                                                label = "剩余 $remainingTaskCount 个任务点",
                                                value = remainingTaskCount,
                                                range = 0..500,
                                                step = 1,
                                                onChange = { remainingTaskCount = it }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                item(key = "extra") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        ScheduleFormSectionTitle("补充信息")
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                OutlinedTextField(
                                    value = location,
                                    onValueChange = { location = it },
                                    modifier = Modifier.fillMaxWidth(),
                                    placeholder = { Text(locationPlaceholder(kind)) },
                                    singleLine = true,
                                    shape = RoundedCornerShape(14.dp)
                                )
                                if (kind == ScheduleItemKind.CUSTOM_EXAM) {
                                    OutlinedTextField(
                                        value = seat,
                                        onValueChange = { seat = it },
                                        modifier = Modifier.fillMaxWidth(),
                                        placeholder = { Text("座位号（可选）") },
                                        singleLine = true,
                                        shape = RoundedCornerShape(14.dp)
                                    )
                                }
                                OutlinedTextField(
                                    value = note,
                                    onValueChange = { note = it },
                                    modifier = Modifier.fillMaxWidth(),
                                    placeholder = { Text("备注（可选）") },
                                    minLines = 2,
                                    maxLines = 4,
                                    shape = RoundedCornerShape(14.dp)
                                )
                            }
                        }
                    }
                }

                item(key = "bottom-space") { Spacer(Modifier.height(4.dp)) }
            }

            HorizontalDivider()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f)
                ) { Text("取消") }
                Button(
                    onClick = { save() },
                    enabled = canSave,
                    modifier = Modifier.weight(1f)
                ) { Text(if (editingItem == null) "添加" else "保存") }
            }
        }
    }

    if (showCoursePicker) {
        ScheduleCoursePickerDialog(
            courses = rankedCourses,
            selectedCourse = courseName,
            onSelect = { picked ->
                courseName = picked
                showCoursePicker = false
            },
            onDismiss = { showCoursePicker = false }
        )
    }

    if (showDeleteConfirm && editingItem != null) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("确定删除这条${kind.label}吗？") },
            text = { Text("删除后无法恢复。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteConfirm = false
                        onDelete(editingItem)
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun ScheduleFormSectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(horizontal = 4.dp)
    )
}

@Composable
private fun ScheduleFormInfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(76.dp)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
private fun ScheduleFormToggle(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f)
        )
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun ScheduleNumberStepper(
    label: String,
    value: Int,
    range: IntRange,
    step: Int,
    onChange: (Int) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f)
        )
        IconButton(
            onClick = { onChange((value - step).coerceIn(range.first, range.last)) },
            enabled = value > range.first,
            modifier = Modifier.size(36.dp)
        ) {
            Icon(Icons.Default.Remove, contentDescription = "减少")
        }
        Text(
            text = value.toString(),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 6.dp)
        )
        IconButton(
            onClick = { onChange((value + step).coerceIn(range.first, range.last)) },
            enabled = value < range.last,
            modifier = Modifier.size(36.dp)
        ) {
            Icon(Icons.Default.Add, contentDescription = "增加")
        }
    }
}

@Composable
private fun ChaoxingDeadlineRestoreRow(
    editingItem: ScheduleItem?,
    resetManualDeadline: Boolean,
    onRestore: () -> Unit
) {
    if (editingItem != null &&
        editingItem.source == ScheduleItemSource.CHAOXING &&
        editingItem.manualDeadline &&
        !resetManualDeadline
    ) {
        TextButton(onClick = onRestore) {
            Text("恢复学习通同步时间")
        }
    }
}

@Composable
private fun ScheduleDeadlinePresetRow(
    presets: List<DeadlinePreset>,
    selectedMillis: Long,
    minimum: Long?,
    onPick: (Long) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        presets.forEach { preset ->
            val selected = kotlin.math.abs(selectedMillis - preset.dateTimeMillis) < 60_000L
            Surface(
                onClick = {
                    val target = if (minimum != null && preset.dateTimeMillis < minimum) {
                        minimum + 7_200_000L
                    } else {
                        preset.dateTimeMillis
                    }
                    onPick(target)
                },
                shape = CircleShape,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
            ) {
                Text(
                    text = preset.label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ScheduleDateTimeField(
    label: String,
    millis: Long,
    modifier: Modifier = Modifier,
    onChange: (Long) -> Unit
) {
    var showDate by remember { mutableStateOf(false) }
    var showTime by remember { mutableStateOf(false) }
    val zoned = millisToZoned(millis)

    Surface(
        onClick = { showDate = true },
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "${scheduleDayTitle(zoned.toLocalDate())} ${zoned.format(editorTimeFormatter)}",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium
                )
            }
            TextButton(onClick = { showTime = true }) { Text("改时间") }
        }
    }

    if (showDate) {
        val datePickerState = rememberDatePickerState(
            initialSelectedDateMillis = scheduleStartOfDayMillis(zoned.toLocalDate())
        )
        DatePickerDialog(
            onDismissRequest = { showDate = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        val picked = datePickerState.selectedDateMillis
                        if (picked != null) {
                            val localDate = Instant.ofEpochMilli(picked).atZone(ZoneOffset.UTC).toLocalDate()
                            val next = localDate.atTime(zoned.toLocalTime())
                                .atZone(SchoolZone).toInstant().toEpochMilli()
                            onChange(next)
                        }
                        showDate = false
                    }
                ) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = { showDate = false }) { Text("取消") }
            }
        ) {
            DatePicker(state = datePickerState)
        }
    }

    if (showTime) {
        val timePickerState = rememberTimePickerState(
            initialHour = zoned.hour,
            initialMinute = zoned.minute,
            is24Hour = true
        )
        AlertDialog(
            onDismissRequest = { showTime = false },
            title = { Text("$label 时间") },
            text = { TimeInput(state = timePickerState) },
            confirmButton = {
                TextButton(
                    onClick = {
                        val next = zoned.toLocalDate()
                            .atTime(timePickerState.hour, timePickerState.minute)
                            .atZone(SchoolZone).toInstant().toEpochMilli()
                        onChange(next)
                        showTime = false
                    }
                ) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = { showTime = false }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun ScheduleCoursePickerDialog(
    courses: List<String>,
    selectedCourse: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(courses, query) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) courses else courses.filter { it.contains(trimmed, ignoreCase = true) }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("选择关联课程") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("搜索课程") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp)
                )
                if (filtered.isEmpty()) {
                    Text(
                        text = "没有匹配的课程，可直接输入课程名",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 12.dp)
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().heightIn(max = 340.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        items(filtered) { course ->
                            val active = course == selectedCourse.trim()
                            Surface(
                                onClick = { onSelect(course) },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp),
                                color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = course,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (active) {
                                        Text(
                                            text = "已选",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSelect("") }) { Text("不使用课程") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}
