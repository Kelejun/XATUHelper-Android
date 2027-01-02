package com.xatune.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Restore
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.xatune.app.model.*
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme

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
            TextButton(text = "取消", onClick = sheet.dismiss, enabled = !busy)
            TextButton(
                text = "保存",
                onClick = {
                    sheet.hideKeyboard()
                    save(draft)
                },
                enabled = error == null && !busy,
                colors = ButtonDefaults.textButtonColorsPrimary(),
                modifier = Modifier.testTag("saveCalendar")
            )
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
                        tint = CampusSemanticColors.holiday(isSystemInDarkTheme()),
                        trailingContent = {
                            IconButton(
                                onClick = { spans = spans.filterIndexed { i, _ -> i != index } },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    Icons.Default.Delete,
                                    contentDescription = "删除学期",
                                    tint = MiuixTheme.colorScheme.error,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    )
                    AppTextField(
                        value = span.label,
                        onValueChange = { update(span.copy(label = it)) },
                        label = "学期名称",
                        singleLine = true,
                        cornerRadius = 12.dp,
                        modifier = Modifier.fillMaxWidth().testTag("calendarLabel$index")
                    )
                    AppTextField(
                        value = span.start,
                        onValueChange = { update(span.copy(start = it)) },
                        label = "开学日期（yyyy-MM-dd）",
                        singleLine = true,
                        cornerRadius = 12.dp,
                        modifier = Modifier.fillMaxWidth().testTag("calendarStart$index")
                    )
                    AppTextField(
                        value = span.end,
                        onValueChange = { update(span.copy(end = it)) },
                        label = "结课日期（yyyy-MM-dd）",
                        singleLine = true,
                        cornerRadius = 12.dp,
                        modifier = Modifier.fillMaxWidth().testTag("calendarEnd$index")
                    )
                }
            }
        }
        AppSecondaryButton(
            onClick = { spans = spans + SemesterSpan("", "", "") },
            cornerRadius = 999.dp,
            modifier = Modifier.fillMaxWidth().testTag("addCalendarSemester")
        ) {
            Icon(Icons.Default.Add, null, Modifier.size(18.dp), tint = MiuixTheme.colorScheme.onSecondaryVariant)
            Spacer(Modifier.width(6.dp))
            Text("新增学期", color = MiuixTheme.colorScheme.onSecondaryVariant)
        }
        ContentCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                AppTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = "备注",
                    singleLine = false,
                    cornerRadius = 12.dp,
                    modifier = Modifier.fillMaxWidth().testTag("calendarNotes")
                )
                AppTextActionButton(
                    onClick = {
                        spans = original.semesters
                        notes = original.notes.orEmpty().joinToString("\n")
                    },
                    modifier = Modifier.testTag("restoreCalendar")
                ) {
                    Icon(Icons.Default.Restore, null, Modifier.size(18.dp), tint = MiuixTheme.colorScheme.primary)
                    Spacer(Modifier.width(6.dp))
                    Text("恢复识别结果", color = MiuixTheme.colorScheme.primary)
                }
            }
        }
        error?.let {
            Text(
                it,
                color = MiuixTheme.colorScheme.error,
                style = MiuixTheme.textStyles.footnote1,
                modifier = Modifier.testTag("calendarError")
            )
        }
    }
}
