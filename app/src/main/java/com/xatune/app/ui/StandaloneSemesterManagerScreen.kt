@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package com.xatune.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.xatune.app.model.StandaloneSemester
import com.xatune.app.model.StandaloneWorkspace
import com.xatune.app.model.mondayOf
import com.xatune.app.model.schoolToday
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

@Composable
fun StandaloneSemesterManagerScreen(
    semesters: List<StandaloneSemester>,
    selectedSemesterId: String,
    onBack: () -> Unit,
    onSelect: (String) -> Unit,
    onAdd: (name: String, monday: LocalDate) -> Unit,
    onUpdate: (id: String, name: String, monday: LocalDate) -> Unit,
    onDelete: (String) -> Unit
) {
    var creating by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<StandaloneSemester?>(null) }
    var pendingDelete by remember { mutableStateOf<StandaloneSemester?>(null) }

    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(
                title = { Text("学期管理", fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
                    }
                },
                scrollBehavior = scrollBehavior
            )
        }
    ) { padding ->
        ResponsiveWidthBox(modifier = Modifier.padding(padding).fillMaxSize()) {
            LazyColumn(
                modifier = Modifier.fillMaxSize().testTag("standaloneSemesterManager"),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                item {
                    GroupedSection(
                        title = "本地学期",
                        footer = "点击切换当前学期；至少保留一个本地学期。"
                    ) {
                        semesters.forEach { semester ->
                            val isSelected = semester.id == selectedSemesterId
                            item { shape ->
                                Surface(
                                    shape = shape,
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(shape)
                                            .clickable { onSelect(semester.id) }
                                            .padding(start = 16.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (isSelected) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                                            contentDescription = if (isSelected) "当前学期" else "未选中",
                                            tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                                        )
                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(2.dp)
                                        ) {
                                            Text(
                                                text = semester.name,
                                                style = MaterialTheme.typography.bodyLarge,
                                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                                            )
                                            Text(
                                                text = "第 1 周周一 ${semester.weekOneMonday} · ${semester.courses.size} 条课程",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        IconButton(onClick = { editing = semester }) {
                                            Icon(Icons.Default.Edit, contentDescription = "编辑 ${semester.name}")
                                        }
                                        if (semesters.size > 1) {
                                            IconButton(onClick = { pendingDelete = semester }) {
                                                Icon(
                                                    Icons.Default.Delete,
                                                    contentDescription = "删除 ${semester.name}",
                                                    tint = MaterialTheme.colorScheme.error.copy(alpha = 0.85f)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                item {
                    GroupedSection {
                        item { shape ->
                            GroupedNavigationRow(
                                shape = shape,
                                title = "新建学期",
                                subtitle = "添加一个新的本地学期与开学日期",
                                icon = Icons.Default.Add,
                                iconContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                iconTint = MaterialTheme.colorScheme.onPrimaryContainer,
                                onClick = { creating = true }
                            )
                        }
                    }
                }
            }
        }
    }

    if (creating) {
        StandaloneSemesterEditorDialog(
            editing = null,
            onDismiss = { creating = false },
            onSave = { name, monday ->
                onAdd(name, monday)
                creating = false
            }
        )
    }

    editing?.let { target ->
        StandaloneSemesterEditorDialog(
            editing = target,
            onDismiss = { editing = null },
            onSave = { name, monday ->
                onUpdate(target.id, name, monday)
                editing = null
            }
        )
    }

    pendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除学期「${target.name}」？") },
            text = { Text("删除后该学期内的本地课程记录将被清除。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDelete(target.id)
                        pendingDelete = null
                    }
                ) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun StandaloneSemesterEditorDialog(
    editing: StandaloneSemester?,
    onDismiss: () -> Unit,
    onSave: (name: String, monday: LocalDate) -> Unit
) {
    val initialDate = remember(editing) {
        editing?.weekOneMonday?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            ?: mondayOf(schoolToday())
    }
    var name by remember(editing) {
        mutableStateOf(editing?.name ?: StandaloneWorkspace.defaultSemesterName())
    }
    var pickedDate by remember(editing) { mutableStateOf(initialDate) }
    var showDatePicker by remember { mutableStateOf(false) }

    val alignedMonday = remember(pickedDate) { mondayOf(pickedDate) }
    val canSave = name.trim().isNotEmpty()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (editing == null) "新建学期" else "编辑学期") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = if (it.length > 40) it.take(40) else it },
                    label = { Text("学期名称") },
                    placeholder = { Text("如 2026-2027学年 第1学期") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedButton(
                    onClick = { showDatePicker = true },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("第 1 周日期：$pickedDate")
                }
                Text(
                    "将自动对齐到所在周的周一（$alignedMonday）作为第 1 周起点。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = canSave,
                onClick = { onSave(name.trim(), alignedMonday) }
            ) { Text("保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )

    if (showDatePicker) {
        val initialMillis = remember(pickedDate) {
            pickedDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        }
        val datePickerState = rememberDatePickerState(initialSelectedDateMillis = initialMillis)
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        datePickerState.selectedDateMillis?.let { millis ->
                            pickedDate = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()
                        }
                        showDatePicker = false
                    }
                ) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) { Text("取消") }
            }
        ) {
            DatePicker(state = datePickerState)
        }
    }
}
