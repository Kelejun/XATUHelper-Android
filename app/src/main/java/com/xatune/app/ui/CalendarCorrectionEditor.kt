package com.xatune.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.xatune.app.model.*

@Composable
fun CalendarCorrectionEditor(
    current: SchoolCalendar,
    original: SchoolCalendar,
    busy: Boolean,
    close: () -> Unit,
    save: (CalendarCorrection) -> Unit
) {
    var spans by remember { mutableStateOf(current.semesters) }
    var notes by remember { mutableStateOf(current.notes.orEmpty().joinToString("\n")) }
    val draft = CalendarCorrection(spans, notes.lines())
    val error = draft.error()

    KeyboardAwareBottomSheet(
        title = "手动校正",
        onDismissRequest = close,
        dismissEnabled = !busy,
        skipPartiallyExpanded = true,
        sheetTestTag = "calendarEditor",
        headerActions = { sheet ->
            TextButton(onClick = sheet.dismiss, enabled = !busy) { Text("取消") }
            TextButton(
                onClick = {
                    sheet.hideKeyboard()
                    save(draft)
                },
                enabled = error == null && !busy,
                modifier = Modifier.testTag("saveCalendar")
            ) {
                Text("保存")
            }
        }
    ) { _ ->
        spans.forEachIndexed { index, span ->
            fun update(value: SemesterSpan) {
                spans = spans.toMutableList().also { it[index] = value }
            }
            ContentCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CardHeader(
                        title = span.label.ifBlank { "学期 ${index + 1}" },
                        icon = Icons.Default.CalendarMonth,
                        tint = CampusSemanticColors.holiday(androidx.compose.foundation.isSystemInDarkTheme()),
                        trailingContent = {
                            IconButton(
                                onClick = { spans = spans.filterIndexed { i, _ -> i != index } },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    Icons.Default.Delete,
                                    contentDescription = "删除学期",
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    )
                    OutlinedTextField(
                        span.label,
                        { update(span.copy(label = it)) },
                        label = { Text("学期名称") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().testTag("calendarLabel$index")
                    )
                    OutlinedTextField(
                        span.start,
                        { update(span.copy(start = it)) },
                        label = { Text("开学日期（yyyy-MM-dd）") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().testTag("calendarStart$index")
                    )
                    OutlinedTextField(
                        span.end,
                        { update(span.copy(end = it)) },
                        label = { Text("结课日期（yyyy-MM-dd）") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().testTag("calendarEnd$index")
                    )
                }
            }
        }
        FilledTonalButton(
            onClick = { spans = spans + SemesterSpan("", "", "") },
            shape = CircleShape,
            modifier = Modifier.fillMaxWidth().testTag("addCalendarSemester")
        ) {
            Icon(Icons.Default.Add, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("新增学期")
        }
        ContentCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    notes,
                    { notes = it },
                    label = { Text("备注") },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().testTag("calendarNotes")
                )
                TextButton(
                    onClick = {
                        spans = original.semesters
                        notes = original.notes.orEmpty().joinToString("\n")
                    },
                    modifier = Modifier.testTag("restoreCalendar")
                ) {
                    Icon(Icons.Default.Restore, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("恢复识别结果")
                }
            }
        }
        error?.let {
            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("calendarError"))
        }
    }
}
