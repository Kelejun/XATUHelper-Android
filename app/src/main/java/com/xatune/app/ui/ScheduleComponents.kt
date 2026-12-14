package com.xatune.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Assignment
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.xatune.app.model.CourseBlock
import com.xatune.app.model.Exam
import com.xatune.app.model.ScheduleItem
import com.xatune.app.model.ScheduleItemKind
import com.xatune.app.model.ScheduleItemSource
import com.xatune.app.model.SchoolZone
import com.xatune.app.model.Timetable
import com.xatune.app.model.millisToZoned
import com.xatune.app.model.startOfDay
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

internal val scheduleWeekdayLabels = listOf("一", "二", "三", "四", "五", "六", "日")

private val scheduleTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
private val scheduleDayTitleFormatter = DateTimeFormatter.ofPattern("M月d日 EEE", Locale.CHINA)
private val scheduleDateTimeFormatter = DateTimeFormatter.ofPattern("M月d日 EEE HH:mm", Locale.CHINA)
private val scheduleMonthDayFormatter = DateTimeFormatter.ofPattern("M月d日", Locale.CHINA)

internal fun scheduleHmText(millis: Long): String = millisToZoned(millis).format(scheduleTimeFormatter)

internal fun scheduleDateTimeText(millis: Long): String = millisToZoned(millis).format(scheduleDateTimeFormatter)

internal fun scheduleDayTitle(date: LocalDate): String = date.format(scheduleDayTitleFormatter)

internal fun scheduleMonthDay(date: LocalDate): String = date.format(scheduleMonthDayFormatter)

internal fun scheduleMonthLabel(date: LocalDate): String = "${date.year}年${date.monthValue}月"

internal fun scheduleMondayOf(date: LocalDate): LocalDate = date.minusDays((date.dayOfWeek.value - 1).toLong())

internal fun scheduleMinuteOfDay(millis: Long): Int {
    val time = millisToZoned(millis)
    return time.hour * 60 + time.minute
}

internal fun scheduleMilliesAt(date: LocalDate, hour: Int, minute: Int): Long =
    date.atTime(hour, minute).atZone(SchoolZone).toInstant().toEpochMilli()

internal fun scheduleStartOfDayMillis(date: LocalDate): Long =
    date.atStartOfDay(SchoolZone).toInstant().toEpochMilli()

internal fun scheduleRelativeDayTag(date: LocalDate, today: LocalDate): String? =
    when (ChronoUnit.DAYS.between(today, date)) {
        0L -> "今天"
        1L -> "明天"
        -1L -> "昨天"
        else -> null
    }

internal enum class ScheduleTone { OVERDUE, WARNING, NORMAL }

internal data class ScheduleCountdown(val text: String, val tone: ScheduleTone)

internal fun scheduleCountdown(deadline: Long, now: Long): ScheduleCountdown {
    val diff = deadline - now
    return when {
        diff < 0 -> {
            val hours = maxOf(1L, -diff / 3_600_000L)
            ScheduleCountdown(
                if (hours >= 24) "已逾期 ${hours / 24} 天" else "已逾期 $hours 小时",
                ScheduleTone.OVERDUE
            )
        }
        diff < 3_600_000L -> {
            val minutes = maxOf(1L, diff / 60_000L)
            ScheduleCountdown("还剩 $minutes 分钟", ScheduleTone.WARNING)
        }
        diff < 24 * 3_600_000L -> {
            val hours = maxOf(1L, diff / 3_600_000L)
            ScheduleCountdown("还剩 $hours 小时", ScheduleTone.WARNING)
        }
        else -> {
            val days = ChronoUnit.DAYS.between(startOfDay(now), startOfDay(deadline))
            ScheduleCountdown(
                when {
                    days <= 1 -> "明天截止"
                    else -> "还剩 $days 天"
                },
                if (days <= 3) ScheduleTone.WARNING else ScheduleTone.NORMAL
            )
        }
    }
}

internal fun scheduleRemainingTaskText(item: ScheduleItem): String? =
    item.remainingTaskCount?.takeIf { it > 0 }?.let { "剩余 $it 个任务点" }

internal fun scheduleItemMetadata(item: ScheduleItem): String {
    val parts = mutableListOf<String>()
    if (item.courseName.isNotBlank()) parts.add(item.courseName)
    if (item.location.isNotBlank()) parts.add(item.location)
    if (item.kind == ScheduleItemKind.CUSTOM_EXAM && item.seat.isNotBlank()) parts.add("座位 ${item.seat}")
    val duration = item.durationMinutes
    if (duration != null && duration > 0) parts.add("限时 $duration 分钟")
    if (item.kind == ScheduleItemKind.ONLINE_EXAM && item.startDate != null) {
        item.resolvedDeadline?.let { parts.add("${scheduleHmText(it)} 截止") }
    }
    if (item.note.isNotBlank()) parts.add(item.note)
    return parts.joinToString(" · ")
}

internal fun scheduleKindLabel(item: ScheduleItem): String = when (item.kind) {
    ScheduleItemKind.ONLINE_EXAM -> "线上考试"
    ScheduleItemKind.CUSTOM_EXAM -> "自定义"
    ScheduleItemKind.HOMEWORK -> "作业"
    ScheduleItemKind.ONLINE_STUDY -> "线上学习"
    ScheduleItemKind.EVENT -> "日程"
}

@Composable
internal fun scheduleKindColor(kind: ScheduleItemKind): Color = when (kind) {
    ScheduleItemKind.EVENT -> MaterialTheme.colorScheme.primary
    ScheduleItemKind.HOMEWORK -> Color(0xFFD97706)
    ScheduleItemKind.CUSTOM_EXAM, ScheduleItemKind.ONLINE_EXAM -> Color(0xFFD0456B)
    ScheduleItemKind.ONLINE_STUDY -> Color(0xFF0F8B8B)
}

@Composable
internal fun scheduleKindContainer(kind: ScheduleItemKind): Color =
    scheduleKindColor(kind).copy(alpha = 0.14f)

internal fun scheduleKindIcon(kind: ScheduleItemKind): ImageVector = when (kind) {
    ScheduleItemKind.EVENT -> Icons.Default.DateRange
    ScheduleItemKind.HOMEWORK -> Icons.Default.Assignment
    ScheduleItemKind.CUSTOM_EXAM, ScheduleItemKind.ONLINE_EXAM -> Icons.Default.School
    ScheduleItemKind.ONLINE_STUDY -> Icons.Default.Assignment
}

@Composable
internal fun ScheduleBadgePill(text: String, tint: Color, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        color = tint.copy(alpha = 0.13f),
        contentColor = tint,
        shape = RoundedCornerShape(50)
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

@Composable
internal fun DeadlineCheckButton(
    checked: Boolean,
    tint: Color = MaterialTheme.colorScheme.primary,
    uncheckedTint: Color? = null,
    size: Dp = 24.dp,
    description: String? = null,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scale by animateFloatAsState(if (checked) 1.06f else 1f, label = "scheduleCheckScale")
    val iconTint by animateColorAsState(
        if (checked) tint else (uncheckedTint ?: MaterialTheme.colorScheme.onSurfaceVariant),
        label = "scheduleCheckTint"
    )
    val label = description ?: if (checked) "标记为未完成" else "标记为已完成"
    Box(
        modifier = modifier
            .size(40.dp)
            .clip(CircleShape)
            .clickable(role = Role.Checkbox, onClick = onToggle)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = if (checked) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(size).scale(scale)
        )
    }
}

@Composable
internal fun ScheduleKindIcon(
    kind: ScheduleItemKind,
    modifier: Modifier = Modifier,
    size: Dp = 34.dp
) {
    val tint = scheduleKindColor(kind)
    Surface(
        modifier = modifier.size(size),
        shape = RoundedCornerShape(10.dp),
        color = scheduleKindContainer(kind),
        contentColor = tint
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(scheduleKindIcon(kind), contentDescription = null, modifier = Modifier.size(size * 0.5f))
        }
    }
}

@Composable
internal fun ScheduleDeleteDialog(
    title: String,
    confirmText: String = "删除",
    detail: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(detail) },
        confirmButton = {
            TextButton(
                onClick = {
                    onConfirm()
                    onDismiss()
                },
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
            ) { Text(confirmText) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

@Composable
internal fun ScheduleEmptyPanel(
    title: String,
    detail: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    actions: @Composable ColumnScope.() -> Unit = {}
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer
            ) {
                Box(Modifier.size(52.dp), contentAlignment = Alignment.Center) {
                    Icon(icon, contentDescription = null, modifier = Modifier.size(26.dp))
                }
            }
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
            Spacer(Modifier.height(4.dp))
            actions()
        }
    }
}

/** 条目行右侧「更多」菜单（编辑 / 完成切换 / 推迟 1 天 / 删除）。 */
@Composable
internal fun ScheduleItemActionsMenu(
    expanded: Boolean,
    item: ScheduleItem,
    displayCompleted: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onToggleCompleted: () -> Unit,
    onPostpone: (() -> Unit)?,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    DropdownMenu(expanded = expanded, onDismissRequest = { onExpandedChange(false) }) {
        if (item.kind.supportsCompletion) {
            DropdownMenuItem(
                text = { Text(if (displayCompleted) "标记为未完成" else "标记为已完成") },
                leadingIcon = { Icon(Icons.Default.CheckCircle, contentDescription = null) },
                onClick = {
                    onExpandedChange(false)
                    onToggleCompleted()
                }
            )
            if (!displayCompleted && onPostpone != null) {
                DropdownMenuItem(
                    text = { Text("截止时间推迟 1 天") },
                    leadingIcon = { Icon(Icons.Default.DateRange, contentDescription = null) },
                    onClick = {
                        onExpandedChange(false)
                        onPostpone()
                    }
                )
            }
        }
        DropdownMenuItem(
            text = { Text("编辑") },
            leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null) },
            onClick = {
                onExpandedChange(false)
                onEdit()
            }
        )
        DropdownMenuItem(
            text = { Text("删除", color = MaterialTheme.colorScheme.error) },
            leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
            onClick = {
                onExpandedChange(false)
                onDelete()
            }
        )
    }
}

@Composable
internal fun ScheduleRemoteBadge(item: ScheduleItem) {
    if (item.source == ScheduleItemSource.CHAOXING) {
        ScheduleBadgePill(
            text = if (item.remoteStatusText == "待批阅") "待批阅" else "学习通",
            tint = Color(0xFF5B5BD6)
        )
    }
}

@Composable
internal fun ScheduleStatusBadge(item: ScheduleItem, now: Long) {
    val deadline = item.resolvedDeadline
    if (item.kind.supportsCompletion && !item.isCompleted && deadline != null) {
        val countdown = scheduleCountdown(deadline, now)
        val tint = when (countdown.tone) {
            ScheduleTone.OVERDUE -> MaterialTheme.colorScheme.error
            ScheduleTone.WARNING -> Color(0xFFD97706)
            ScheduleTone.NORMAL -> MaterialTheme.colorScheme.onSurfaceVariant
        }
        Text(
            text = countdown.text,
            style = MaterialTheme.typography.labelSmall,
            color = tint,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

/** 单行课程 / 条目标题行通用样式。 */
@Composable
internal fun ScheduleEventTitle(
    title: String,
    completed: Boolean,
    modifier: Modifier = Modifier,
    maxLines: Int = 2
) {
    Text(
        text = title,
        modifier = modifier,
        style = MaterialTheme.typography.bodyLarge,
        fontWeight = FontWeight.Medium,
        color = if (completed) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
        textDecoration = if (completed) TextDecoration.LineThrough else TextDecoration.None,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis
    )
}

/** 简易日程课程条（时间线网格行内使用）。 */
internal data class ScheduleCourseEntry(val block: CourseBlock, val start: Long, val end: Long)

internal fun scheduleTimetableWeek(timetable: Timetable?, weekOneMonday: LocalDate, selected: LocalDate): Int? {
    if (timetable == null) return null
    val week = com.xatune.app.model.ScheduleAggregator.weekIndex(selected, weekOneMonday)
    return week.takeIf { it in 1..30 }
}

internal fun scheduleExamStartMillis(exam: Exam, anchor: LocalDate): Long? =
    exam.startAt(anchor)?.toInstant()?.toEpochMilli()

internal fun scheduleNowMillis(): Long = Instant.now().toEpochMilli()
