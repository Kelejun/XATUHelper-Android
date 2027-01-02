@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package com.xatune.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.xatune.app.model.CourseBlock
import com.xatune.app.model.PeerTimetable
import com.xatune.app.model.PeriodScheduleConfig
import com.xatune.app.model.Periods
import com.xatune.app.model.weekdayLabelFor

/** 复用的 8 色成员配色选择器 */
@Composable
fun PeerColorPickerRow(
    colorIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text("颜色", style = MaterialTheme.typography.bodyLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PeerPalette.colors.indices.forEach { index ->
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(PeerPalette.color(index))
                        .clickable { onSelect(index) },
                    contentAlignment = Alignment.Center
                ) {
                    if (colorIndex == index) {
                        Icon(
                            Icons.Default.Check,
                            contentDescription = "已选颜色",
                            tint = Color.White,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }
        }
    }
}

/** 新建手动外校课表对话框 */
@Composable
fun ManualPeerCreateDialog(
    suggestedColorIndex: Int,
    onDismiss: () -> Unit,
    onCreate: (nickname: String, schoolName: String, colorIndex: Int, weekOffset: Int) -> Unit
) {
    var nickname by remember { mutableStateOf("") }
    var schoolName by remember { mutableStateOf("") }
    var colorIndex by remember { mutableIntStateOf(suggestedColorIndex) }
    var weekOffset by remember { mutableIntStateOf(0) }
    var offsetMenuOpen by remember { mutableStateOf(false) }

    KeyboardAwareBottomSheet(
        title = "添加外校课表",
        onDismissRequest = onDismiss,
        skipPartiallyExpanded = true,
        headerActions = { sheet ->
            TextButton(onClick = sheet.dismiss) { Text("取消") }
            TextButton(
                enabled = nickname.trim().isNotEmpty(),
                onClick = {
                    sheet.hideKeyboard()
                    onCreate(nickname, schoolName, colorIndex, weekOffset)
                    sheet.dismiss()
                }
            ) { Text("创建") }
        }
    ) { _ ->
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
                Text("成员信息", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(
                    value = nickname,
                    onValueChange = { nickname = if (it.length > 20) it.take(20) else it },
                    label = { Text("昵称（必填）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = schoolName,
                    onValueChange = { schoolName = if (it.length > 24) it.take(24) else it },
                    label = { Text("学校名称（选填）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                PeerColorPickerRow(colorIndex = colorIndex, onSelect = { colorIndex = it })

                Spacer(Modifier.height(4.dp))
                Text("开学周次", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Box {
                    OutlinedButton(onClick = { offsetMenuOpen = true }, modifier = Modifier.fillMaxWidth()) {
                        Text("周次对齐：${PeerTimetable.weekOffsetLabel(weekOffset)}")
                    }
                    DropdownMenu(expanded = offsetMenuOpen, onDismissRequest = { offsetMenuOpen = false }) {
                        (-6..6).forEach { offset ->
                            DropdownMenuItem(
                                text = { Text(PeerTimetable.weekOffsetLabel(offset)) },
                                onClick = { offsetMenuOpen = false; weekOffset = offset }
                            )
                        }
                    }
                }
                Text(
                    text = "若对方学校开学周次与本校不同，可在此调整偏移，查看本校课表时会自动换算对应教学周。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
        }
    }
}

/** 手动外校课表的课程管理列表：支持连续录入、点击编辑、删除与扫码更新 */
@Composable
fun ManualPeerCourseManagerDialog(
    peer: PeerTimetable?,
    defaultWeek: Int,
    periodSchedule: PeriodScheduleConfig = Periods.current,
    onDismiss: () -> Unit,
    onEditMeta: (PeerTimetable) -> Unit,
    onRequestQRUpdate: (PeerTimetable) -> Unit,
    onAddCourse: (name: String, teacher: String, room: String, day: Int, start: Int, end: Int, weeks: List<Int>) -> Unit,
    onUpdateCourse: (oldIds: List<String>, name: String, teacher: String, room: String, day: Int, start: Int, end: Int, weeks: List<Int>) -> Unit,
    onRemoveCourse: (occurrenceIds: List<String>) -> Unit
) {
    var showAddCourse by remember { mutableStateOf(false) }
    var editingBlock by remember { mutableStateOf<CourseBlock?>(null) }

    val groupedByDay = remember(peer) {
        peer?.allCourseBlocks?.groupBy { it.day }?.entries?.sortedBy { it.key }?.map { (day, items) ->
            day to items.sortedWith(compareBy({ it.start }, { it.end }, { it.name }))
        }.orEmpty()
    }

    AppModalBottomSheet(onDismissRequest = onDismiss, skipPartiallyExpanded = true) { dismiss ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.86f)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    if (peer != null) "${peer.nickname}的课程" else "课程管理",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                if (peer != null) {
                    IconButton(onClick = { showAddCourse = true }) {
                        Icon(Icons.Default.Add, "添加课程")
                    }
                }
                TextButton(onClick = dismiss) { Text("完成") }
            }
            if (peer == null) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text("成员不存在", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // 成员信息摘要卡
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(12.dp)
                                    .clip(CircleShape)
                                    .background(PeerPalette.color(peer.colorIndex))
                            )
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(peer.nickname, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                val details = listOf(
                                    peer.trimmedSchoolName.ifEmpty { "外校课表" },
                                    PeerTimetable.weekOffsetLabel(peer.effectiveWeekOffset)
                                ).joinToString(" · ")
                                Text(details, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            TextButton(
                                onClick = { onDismiss(); onRequestQRUpdate(peer) },
                                contentPadding = PaddingValues(horizontal = 8.dp)
                            ) { Text("扫码更新") }
                            TextButton(
                                onClick = { onEditMeta(peer) },
                                contentPadding = PaddingValues(horizontal = 8.dp)
                            ) { Text("资料") }
                        }
                    }

                    if (groupedByDay.isEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 24.dp, vertical = 28.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(Icons.Default.CalendarMonth, null, Modifier.size(36.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text("还没有添加课程", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
                                Text(
                                    "录入后即可在课表页单人查看、双人对比或多人查空课。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                                Button(onClick = { showAddCourse = true }, modifier = Modifier.padding(top = 4.dp)) {
                                    Icon(Icons.Default.Add, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("添加课程")
                                }
                            }
                        }
                    } else {
                        groupedByDay.forEach { (day, blocks) ->
                            Text(
                                "周${weekdayLabelFor(day)}",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 4.dp)
                            )
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column {
                                    blocks.forEachIndexed { idx, block ->
                                        if (idx > 0) {
                                            HorizontalDivider(
                                                modifier = Modifier.padding(start = 16.dp),
                                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                                            )
                                        }
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable { editingBlock = block }
                                                .padding(start = 16.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Text(
                                                        block.name,
                                                        style = MaterialTheme.typography.bodyLarge,
                                                        fontWeight = FontWeight.Medium,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier.weight(1f)
                                                    )
                                                    Text(
                                                        block.periodText,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                                val meta = listOf(block.weeksText, block.room, block.teacher)
                                                    .filter { it.isNotEmpty() }
                                                    .joinToString(" · ")
                                                if (meta.isNotEmpty()) {
                                                    Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                }
                                            }
                                            IconButton(onClick = { onRemoveCourse(block.occurrenceIds) }) {
                                                Icon(
                                                    Icons.Default.Delete,
                                                    contentDescription = "删除课程",
                                                    tint = MaterialTheme.colorScheme.error.copy(alpha = 0.85f),
                                                    modifier = Modifier.size(20.dp)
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

    if (showAddCourse && peer != null) {
        ManualPeerCourseEditorDialog(
            peer = peer,
            editingBlock = null,
            defaultWeek = defaultWeek,
            periodSchedule = periodSchedule,
            onDismiss = { showAddCourse = false },
            onSave = { name, teacher, room, day, start, end, weeks ->
                onAddCourse(name, teacher, room, day, start, end, weeks)
            },
            onDelete = null
        )
    }

    editingBlock?.let { block ->
        if (peer != null) {
            ManualPeerCourseEditorDialog(
                peer = peer,
                editingBlock = block,
                defaultWeek = defaultWeek,
                periodSchedule = periodSchedule,
                onDismiss = { editingBlock = null },
                onSave = { name, teacher, room, day, start, end, weeks ->
                    onUpdateCourse(block.occurrenceIds, name, teacher, room, day, start, end, weeks)
                },
                onDelete = {
                    onRemoveCourse(block.occurrenceIds)
                }
            )
        }
    }
}

/** 添加或编辑外校好友的单门课程 */
@Composable
fun ManualPeerCourseEditorDialog(
    peer: PeerTimetable,
    editingBlock: CourseBlock?,
    defaultWeek: Int,
    periodSchedule: PeriodScheduleConfig = Periods.current,
    onDismiss: () -> Unit,
    onSave: (name: String, teacher: String, room: String, day: Int, start: Int, end: Int, weeks: List<Int>) -> Unit,
    onDelete: (() -> Unit)?
) {
    val maxPeriod = periodSchedule.periodCount.coerceIn(PeriodScheduleConfig.MIN_PERIOD_COUNT, PeriodScheduleConfig.MAX_PERIOD_COUNT)
    var name by remember(editingBlock) { mutableStateOf(editingBlock?.name.orEmpty()) }
    var room by remember(editingBlock) { mutableStateOf(editingBlock?.room.orEmpty()) }
    var teacher by remember(editingBlock) { mutableStateOf(editingBlock?.teacher.orEmpty()) }
    var day by remember(editingBlock) { mutableIntStateOf(editingBlock?.day ?: 1) }
    var startPeriod by remember(editingBlock) { mutableIntStateOf((editingBlock?.start ?: 1).coerceIn(1, maxPeriod)) }
    var endPeriod by remember(editingBlock) { mutableIntStateOf((editingBlock?.end ?: minOf(2, maxPeriod)).coerceIn(startPeriod, maxPeriod)) }
    var selectedWeeks by remember(editingBlock) {
        mutableStateOf(editingBlock?.weeks?.toSet() ?: (1..16).toSet())
    }
    var startMenuOpen by remember { mutableStateOf(false) }
    var endMenuOpen by remember { mutableStateOf(false) }

    val canSave = name.trim().isNotEmpty() && startPeriod <= endPeriod && selectedWeeks.isNotEmpty()
    val conflicts = remember(peer, day, startPeriod, endPeriod, selectedWeeks, editingBlock) {
        peer.conflictingBlocks(
            day = day,
            startPeriod = startPeriod,
            endPeriod = endPeriod,
            weeks = selectedWeeks.toList(),
            excludingOccurrenceIds = editingBlock?.occurrenceIds?.toSet().orEmpty()
        )
    }
    val clampedDefaultWeek = (defaultWeek + peer.effectiveWeekOffset).coerceIn(1, 30)

    KeyboardAwareBottomSheet(
        title = if (editingBlock == null) "添加外校课程" else "编辑外校课程",
        onDismissRequest = onDismiss,
        skipPartiallyExpanded = true,
        headerActions = { sheet ->
            TextButton(onClick = sheet.dismiss) { Text("取消") }
            TextButton(
                enabled = canSave,
                onClick = {
                    sheet.hideKeyboard()
                    onSave(name, teacher, room, day, startPeriod, endPeriod, selectedWeeks.sorted())
                    sheet.dismiss()
                }
            ) { Text("保存") }
        }
    ) { _ ->
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
                Text("课程信息", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = if (it.length > 40) it.take(40) else it },
                    label = { Text("课程名称（必填）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = room,
                    onValueChange = { room = if (it.length > 24) it.take(24) else it },
                    label = { Text("教室地点（选填）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = teacher,
                    onValueChange = { teacher = if (it.length > 20) it.take(20) else it },
                    label = { Text("任课教师（选填）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Text("上课时间", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    (1..7).forEach { d ->
                        FilterChip(
                            selected = day == d,
                            onClick = { day = d },
                            label = { Text("周${weekdayLabelFor(d)}") }
                        )
                    }
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.weight(1f)) {
                        OutlinedButton(onClick = { startMenuOpen = true }, modifier = Modifier.fillMaxWidth()) {
                            Text("开始：第 $startPeriod 节")
                        }
                        DropdownMenu(expanded = startMenuOpen, onDismissRequest = { startMenuOpen = false }) {
                            (1..maxPeriod).forEach { p ->
                                DropdownMenuItem(
                                    text = { Text("第 $p 节 (${Periods.startTime(p, periodSchedule)})") },
                                    onClick = {
                                        startMenuOpen = false
                                        startPeriod = p
                                        if (endPeriod < p) endPeriod = p
                                    }
                                )
                            }
                        }
                    }
                    Box(Modifier.weight(1f)) {
                        OutlinedButton(onClick = { endMenuOpen = true }, modifier = Modifier.fillMaxWidth()) {
                            Text("结束：第 $endPeriod 节")
                        }
                        DropdownMenu(expanded = endMenuOpen, onDismissRequest = { endMenuOpen = false }) {
                            (startPeriod..maxPeriod).forEach { p ->
                                DropdownMenuItem(
                                    text = { Text("第 $p 节 (${Periods.endTime(p, periodSchedule)})") },
                                    onClick = { endMenuOpen = false; endPeriod = p }
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("上课周次", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (selectedWeeks.isNotEmpty()) {
                        Text(
                            "已选 ${selectedWeeks.size} 周",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                WeekGridSelector(
                    selectedWeeks = selectedWeeks,
                    onSelectionChange = { selectedWeeks = it },
                    referenceWeek = clampedDefaultWeek
                )

                if (conflicts.isNotEmpty()) {
                    val warnTint = rememberHarmonizedSemantic(CampusSemanticColors.warning(androidx.compose.foundation.isSystemInDarkTheme()))
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = warnTint.copy(alpha = 0.14f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.Warning, null, tint = warnTint, modifier = Modifier.size(18.dp))
                            Text(
                                text = "与「${conflicts.joinToString("、") { it.name }}」存在时段重叠，仍可保存。",
                                style = MaterialTheme.typography.bodySmall,
                                color = warnTint
                            )
                        }
                    }
                }

                if (editingBlock != null && onDelete != null) {
                    Spacer(Modifier.height(4.dp))
                    OutlinedButton(
                        onClick = {
                            onDelete()
                            onDismiss()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("删除这门课程", color = MaterialTheme.colorScheme.error)
                    }
                }
        }
    }
}
