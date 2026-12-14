package com.xatune.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.School
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xatune.app.model.Exam
import com.xatune.app.model.ExamDisplayItem
import com.xatune.app.model.ScheduleItemKind
import com.xatune.app.model.ScheduleAggregator
import com.xatune.app.model.SchoolZone
import com.xatune.app.model.startOfDay
import java.time.Instant
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScheduleExamScreen(
    controller: ScheduleController,
    ui: ScheduleUiState,
    modifier: Modifier = Modifier,
    showBack: Boolean = true,
    onBack: (() -> Unit)? = null,
    onSyncOnline: (() -> Unit)? = null
) {
    var addExpanded by remember { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<ExamDisplayItem?>(null) }
    var showEnded by remember { mutableStateOf(false) }

    val merged = remember(
        ui.officialExams, ui.items, ui.includeOnlineExamInNextExam, ui.today
    ) {
        ScheduleAggregator.mergedExamItems(
            officialExams = ui.officialExams,
            scheduleItems = ui.items,
            includeOnlineExams = ui.includeOnlineExamInNextExam,
            anchor = ui.today
        )
    }
    val upcoming = remember(merged, ui.now) {
        merged.filter { !it.isEnded(ui.now) }
            .sortedWith(compareBy({ it.startMillis ?: Long.MAX_VALUE }, { it.id }))
    }
    val ended = remember(merged, ui.now) {
        merged.filter { it.isEnded(ui.now) }
            .sortedByDescending { it.startMillis ?: Long.MIN_VALUE }
    }
    val next = upcoming.firstOrNull()
    val remaining = upcoming.drop(if (next != null) 1 else 0)
    val grouped = remember(remaining, ui.today) {
        val map = linkedMapOf<LocalDate?, MutableList<ExamDisplayItem>>()
        remaining.forEach { item ->
            val day = item.startMillis?.let { startOfDay(it) } ?: item.exam.date(ui.today)
            map.getOrPut(day) { mutableListOf() }.add(item)
        }
        map.entries.sortedWith(compareBy<Map.Entry<LocalDate?, MutableList<ExamDisplayItem>>> { it.key == null }.thenBy { it.key ?: LocalDate.MAX })
    }
    val hiddenOnline = remember(merged, ui.includeOnlineExamInNextExam) {
        if (ui.includeOnlineExamInNextExam) 0
        else ui.items.count { it.kind == ScheduleItemKind.ONLINE_EXAM }
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text("考试安排", fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    if (showBack) {
                        IconButton(onClick = { onBack?.invoke() }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                        }
                    }
                },
                actions = {
                    if (!ui.isDemo) {
                        IconButton(onClick = { controller.refreshExams(force = true) }) {
                            Icon(Icons.Default.Refresh, contentDescription = "刷新考试")
                        }
                    }
                    if (onSyncOnline != null) {
                        TextButton(onClick = onSyncOnline) { Text("同步学习通") }
                    }
                    Box {
                        IconButton(onClick = { addExpanded = true }) {
                            Icon(Icons.Default.Add, contentDescription = "添加考试")
                        }
                        DropdownMenu(
                            expanded = addExpanded,
                            onDismissRequest = { addExpanded = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("新建自定义考试") },
                                onClick = {
                                    addExpanded = false
                                    controller.openEditor(
                                        item = null,
                                        initialKind = ScheduleItemKind.CUSTOM_EXAM,
                                        initialDate = ui.selectedDate
                                    )
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("新建线上考试") },
                                onClick = {
                                    addExpanded = false
                                    controller.openEditor(
                                        item = null,
                                        initialKind = ScheduleItemKind.ONLINE_EXAM,
                                        initialDate = ui.selectedDate
                                    )
                                }
                            )
                        }
                    }
                }
            )
        }
    ) { padding ->
        ResponsiveWidthBox(modifier = Modifier.padding(padding).fillMaxSize()) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (ui.isUndergraduate && ui.examLoading && merged.isEmpty()) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                            horizontalArrangement = Arrangement.Center
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                        }
                    }
                }
                ui.examError?.takeIf { it.isNotBlank() }?.let { error ->
                    item {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer
                        ) {
                            Text(
                                text = error,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                            )
                        }
                    }
                }

                if (next != null) {
                    item(key = "next-exam") {
                        ScheduleNextExamCard(
                            item = next,
                            today = ui.today,
                            onEditSchedule = {
                                next.scheduleItem?.let { controller.openEditor(item = it) }
                            }
                        )
                    }
                }

                if (upcoming.isEmpty() && ended.isEmpty()) {
                    item {
                        ScheduleEmptyPanel(
                            title = "暂无考试安排",
                            detail = if (ui.isUndergraduate) {
                                "教务考试与自建、线上考试会展示在这里"
                            } else {
                                "点击右上角 + 添加自定义考试或线上考试"
                            },
                            icon = Icons.Default.School,
                            actions = {
                                if (ui.isUndergraduate && !ui.isDemo) {
                                    OutlinedButton(onClick = { controller.refreshExams(force = true) }) {
                                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("刷新考试")
                                    }
                                }
                                if (hiddenOnline > 0) {
                                    TextButton(onClick = { controller.setIncludeOnlineExamInNextExam(true) }) {
                                        Text("显示 $hiddenOnline 场线上考试")
                                    }
                                }
                            }
                        )
                    }
                }

                if (grouped.isNotEmpty()) {
                    item {
                        SectionHeading("后续考试")
                    }
                    grouped.forEach { (day, list) ->
                        item(key = "date-${day ?: "unknown"}") {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = day?.let { scheduleDayTitle(it) } ?: "时间待定",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Spacer(Modifier.width(8.dp))
                                if (day != null) {
                                    val days = java.time.temporal.ChronoUnit.DAYS.between(ui.today, day)
                                    if (days > 0) {
                                        Text(
                                            text = "还有 $days 天",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                Spacer(Modifier.weight(1f))
                                Text(
                                    text = list.size.toString(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        item(key = "group-${day ?: "unknown"}") {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(18.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow
                            ) {
                                Column(Modifier.fillMaxWidth()) {
                                    list.forEachIndexed { index, item ->
                                        if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                                        ScheduleExamRow(
                                            item = item,
                                            now = ui.now,
                                            today = ui.today,
                                            onEdit = {
                                                item.scheduleItem?.let { controller.openEditor(item = it) }
                                            },
                                            onToggleCompleted = {
                                                item.scheduleItem?.let { controller.toggleCompleted(it.id) }
                                            },
                                            onDelete = { deleteTarget = item }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (ended.isNotEmpty()) {
                    item(key = "ended-toggle") {
                        Surface(
                            onClick = { showEnded = !showEnded },
                            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "已结束",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = ended.size.toString(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(Modifier.weight(1f))
                                Icon(
                                    if (showEnded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                    contentDescription = if (showEnded) "收起已结束" else "展开已结束",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    if (showEnded) {
                        item(key = "ended-list") {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(18.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow
                            ) {
                                Column(Modifier.fillMaxWidth()) {
                                    ended.forEachIndexed { index, item ->
                                        if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                                        ScheduleExamRow(
                                            item = item,
                                            now = ui.now,
                                            today = ui.today,
                                            onEdit = {
                                                item.scheduleItem?.let { controller.openEditor(item = it) }
                                            },
                                            onToggleCompleted = {
                                                item.scheduleItem?.let { controller.toggleCompleted(it.id) }
                                            },
                                            onDelete = { deleteTarget = item }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (upcoming.isNotEmpty() && ui.isUndergraduate && !ui.isDemo) {
                    item(key = "footer-hint") {
                        Text(
                            text = "已合并教务考试与自建/线上考试",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
                        )
                    }
                }
            }
        }
    }

    deleteTarget?.let { target ->
        val scheduleItem = target.scheduleItem
        if (scheduleItem != null) {
            ScheduleDeleteDialog(
                title = "删除「${scheduleItem.title}」？",
                detail = "删除后无法恢复。",
                onConfirm = { controller.deleteItem(scheduleItem.id) },
                onDismiss = { deleteTarget = null }
            )
        }
    }

    if (ui.editor != null && ui.editor.initialKind.isExamKind) {
        ScheduleItemEditorSheet(
            request = ui.editor,
            ui = ui,
            onSave = { controller.saveItem(it) },
            onDelete = { item -> controller.deleteItem(item.id) },
            onDismiss = { controller.closeEditor() }
        )
    }
}

@Composable
private fun ScheduleNextExamCard(
    item: ExamDisplayItem,
    today: LocalDate,
    onEditSchedule: () -> Unit
) {
    val exam = item.exam
    val days = item.daysUntil(today)
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "下一场考试",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.weight(1f))
                if (item.isOnline) ScheduleBadgePill("线上", MaterialTheme.colorScheme.primary)
                if (item.isCustom) {
                    Text(
                        text = "编辑",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .clickable(onClick = onEditSchedule)
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }
            Text(
                text = exam.course,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (exam.name.isNotBlank() && exam.name != exam.course) {
                Text(
                    text = exam.name,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = exam.time,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )
            val location = listOfNotNull(
                exam.room.takeIf { it.isNotBlank() },
                exam.seat.takeIf { it.isNotBlank() }?.let { "座位 $it" }
            ).joinToString(" · ")
            if (location.isNotBlank()) {
                Text(
                    text = location,
                    style = MaterialTheme.typography.bodySmall
                )
            }
            if (days != null) {
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary)
                        .padding(horizontal = 12.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = when {
                            days > 0 -> "还有 $days 天"
                            days == 0 -> "今天考试"
                            else -> "已结束"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                }
            }
        }
    }
}

@Composable
private fun ScheduleExamRow(
    item: ExamDisplayItem,
    now: Long,
    today: LocalDate,
    onEdit: () -> Unit,
    onToggleCompleted: () -> Unit,
    onDelete: () -> Unit
) {
    val exam = item.exam
    val scheduleItem = item.scheduleItem
    var menuOpen by remember { mutableStateOf(false) }
    val ended = item.isEnded(now)
    val toggleable = scheduleItem?.kind?.supportsCompletion == true

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (scheduleItem != null) Modifier.clickable(onClick = onEdit) else Modifier
            )
            .padding(start = 16.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Column(
            modifier = Modifier.weight(1f).alpha(if (ended) 0.6f else 1f),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = exam.course,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (item.isOnline) ScheduleBadgePill("线上", MaterialTheme.colorScheme.primary)
                if (item.isCustom && !item.isOnline) ScheduleBadgePill("自定义", scheduleKindColor(ScheduleItemKind.CUSTOM_EXAM))
                if (!item.isCustom) ScheduleBadgePill("教务", MaterialTheme.colorScheme.secondary)
            }
            if (exam.name.isNotBlank() && exam.name != exam.course) {
                Text(
                    text = exam.name,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = exam.time,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            val meta = listOfNotNull(
                exam.room.takeIf { it.isNotBlank() },
                exam.seat.takeIf { it.isNotBlank() }?.let { "座位 $it" },
                exam.note.takeIf { it.isNotBlank() }
            ).joinToString(" · ")
            if (meta.isNotBlank()) {
                Text(
                    text = meta,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (!ended) {
                val days = item.daysUntil(today)
                if (days != null && days >= 0) {
                    Text(
                        text = if (days == 0) "今天" else "还有 $days 天",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (days <= 3) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
        if (toggleable && scheduleItem != null) {
            DeadlineCheckButton(
                checked = scheduleItem.isCompleted,
                tint = MaterialTheme.colorScheme.primary,
                uncheckedTint = scheduleKindColor(scheduleItem.kind),
                size = 22.dp,
                onToggle = onToggleCompleted
            )
        }
        if (scheduleItem != null) {
            Box {
                IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(34.dp)) {
                    Icon(
                        Icons.Default.MoreVert,
                        contentDescription = "更多操作",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    if (toggleable) {
                        DropdownMenuItem(
                            text = { Text(if (scheduleItem.isCompleted) "标记为未完成" else "标记为已完成") },
                            onClick = {
                                menuOpen = false
                                onToggleCompleted()
                            }
                        )
                    }
                    DropdownMenuItem(
                        text = { Text("编辑") },
                        leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null) },
                        onClick = {
                            menuOpen = false
                            onEdit()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("删除", color = MaterialTheme.colorScheme.error) },
                        leadingIcon = {
                            Icon(Icons.Default.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                        },
                        onClick = {
                            menuOpen = false
                            onDelete()
                        }
                    )
                }
            }
        }
    }
}
