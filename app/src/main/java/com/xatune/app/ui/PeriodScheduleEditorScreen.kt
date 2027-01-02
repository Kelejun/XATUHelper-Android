@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package com.xatune.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.xatune.app.model.PeriodScheduleConfig

@Composable
fun PeriodScheduleEditorScreen(
    initialSchedule: PeriodScheduleConfig,
    onBack: () -> Unit,
    onSave: (PeriodScheduleConfig) -> Unit
) {
    var draft by remember(initialSchedule) {
        mutableStateOf(initialSchedule.copy(allowsJiaoSanEarly = false).normalized())
    }
    var generatorExpanded by remember { mutableStateOf(false) }
    var firstStartMinutes by remember { mutableIntStateOf(8 * 60) }
    var classDuration by remember { mutableIntStateOf(45) }
    var breakDuration by remember { mutableIntStateOf(10) }
    var afternoonStartMinutes by remember { mutableIntStateOf(14 * 60) }
    var eveningStartMinutes by remember { mutableIntStateOf(19 * 60) }
    var pickingTimeTarget by remember { mutableStateOf<TimeEditTarget?>(null) }

    val invalidPeriods = remember(draft) {
        draft.slots.mapNotNull { slot ->
            val startMin = PeriodScheduleConfig.parseMinutes(slot.start)
            val endMin = PeriodScheduleConfig.parseMinutes(slot.end)
            if (startMin == null || endMin == null || endMin <= startMin) slot.period else null
        }.toSet()
    }

    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(
                title = { Text("作息时间", fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
                    }
                },
                actions = {
                    TextButton(
                        enabled = draft.hasValidRanges,
                        modifier = Modifier.testTag("savePeriodSchedule"),
                        onClick = {
                            onSave(draft.copy(allowsJiaoSanEarly = false).normalized())
                            onBack()
                        }
                    ) {
                        Text("保存")
                    }
                },
                scrollBehavior = scrollBehavior
            )
        }
    ) { padding ->
        ResponsiveWidthBox(modifier = Modifier.padding(padding).fillMaxSize()) {
            LazyColumn(
                modifier = Modifier.fillMaxSize().testTag("periodScheduleEditor"),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                item {
                    GroupedSection(
                        title = "每天总节数",
                        footer = "支持 6 至 16 节，修改后课表时间轴、小组件、提醒与系统日历会自动对齐。"
                    ) {
                        item { shape ->
                            Surface(
                                shape = shape,
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        "共 ${draft.periodCount} 节",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        FilledTonalIconButton(
                                            enabled = draft.periodCount > PeriodScheduleConfig.MIN_PERIOD_COUNT,
                                            onClick = { draft = draft.resized(draft.periodCount - 1) }
                                        ) {
                                            Icon(Icons.Default.Remove, "减少一节")
                                        }
                                        FilledTonalIconButton(
                                            enabled = draft.periodCount < PeriodScheduleConfig.MAX_PERIOD_COUNT,
                                            onClick = { draft = draft.resized(draft.periodCount + 1) }
                                        ) {
                                            Icon(Icons.Default.Add, "增加一节")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                item {
                    GroupedSection(title = "快速生成") {
                        item { shape ->
                            Surface(
                                shape = shape,
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(shape)
                                            .clickable { generatorExpanded = !generatorExpanded }
                                            .padding(horizontal = 16.dp, vertical = 14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text("按每节时长批量生成", style = MaterialTheme.typography.bodyLarge)
                                        ExpressiveChevron(expanded = generatorExpanded)
                                    }
                                    ExpressiveExpandVisibility(visible = generatorExpanded) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 16.dp)
                                                .padding(bottom = 16.dp),
                                            verticalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                                            GeneratorTimeRow(
                                                label = "第 1 节开始",
                                                minutes = firstStartMinutes,
                                                onClick = {
                                                    pickingTimeTarget = TimeEditTarget.Generator(
                                                        title = "第 1 节开始时间",
                                                        initialMinutes = firstStartMinutes
                                                    ) { firstStartMinutes = it }
                                                }
                                            )
                                            GeneratorStepperRow(
                                                label = "每节时长",
                                                valueText = "$classDuration 分钟",
                                                canDecrease = classDuration > 30,
                                                canIncrease = classDuration < 60,
                                                onDecrease = { classDuration = (classDuration - 5).coerceAtLeast(30) },
                                                onIncrease = { classDuration = (classDuration + 5).coerceAtMost(60) }
                                            )
                                            GeneratorStepperRow(
                                                label = "课间休息",
                                                valueText = "$breakDuration 分钟",
                                                canDecrease = breakDuration > 5,
                                                canIncrease = breakDuration < 30,
                                                onDecrease = { breakDuration = (breakDuration - 5).coerceAtLeast(5) },
                                                onIncrease = { breakDuration = (breakDuration + 5).coerceAtMost(30) }
                                            )
                                            GeneratorTimeRow(
                                                label = "下午第 5 节起",
                                                minutes = afternoonStartMinutes,
                                                onClick = {
                                                    pickingTimeTarget = TimeEditTarget.Generator(
                                                        title = "下午第 5 节开始时间",
                                                        initialMinutes = afternoonStartMinutes
                                                    ) { afternoonStartMinutes = it }
                                                }
                                            )
                                            GeneratorTimeRow(
                                                label = "晚上第 9 节起",
                                                minutes = eveningStartMinutes,
                                                onClick = {
                                                    pickingTimeTarget = TimeEditTarget.Generator(
                                                        title = "晚上第 9 节开始时间",
                                                        initialMinutes = eveningStartMinutes
                                                    ) { eveningStartMinutes = it }
                                                }
                                            )
                                            FilledTonalButton(
                                                onClick = {
                                                    draft = PeriodScheduleConfig.generated(
                                                        count = draft.periodCount,
                                                        firstStartMinutes = firstStartMinutes,
                                                        classDuration = classDuration,
                                                        breakDuration = breakDuration,
                                                        lunchAfter = 4,
                                                        lunchStartMinutes = afternoonStartMinutes,
                                                        eveningAfter = 8,
                                                        eveningStartMinutes = eveningStartMinutes,
                                                        allowsJiaoSanEarly = false
                                                    )
                                                },
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Text("按此规则生成 ${draft.periodCount} 节作息")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                item {
                    GroupedSection(title = "每节时间") {
                        draft.slots.forEachIndexed { index, slot ->
                            item { shape ->
                                val invalid = slot.period in invalidPeriods
                                Surface(
                                    shape = shape,
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 10.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Text(
                                                "第 ${slot.period} 节",
                                                style = MaterialTheme.typography.bodyLarge,
                                                fontWeight = FontWeight.Medium,
                                                modifier = Modifier.width(68.dp)
                                            )
                                            Spacer(Modifier.weight(1f))
                                            OutlinedButton(
                                                onClick = {
                                                    val mins = PeriodScheduleConfig.parseMinutes(slot.start) ?: 8 * 60
                                                    pickingTimeTarget = TimeEditTarget.Slot(
                                                        title = "第 ${slot.period} 节开始时间",
                                                        initialMinutes = mins
                                                    ) { newMin ->
                                                        val updated = draft.slots.toMutableList()
                                                        updated[index] = updated[index].copy(
                                                            start = PeriodScheduleConfig.formatMinutes(newMin)
                                                        )
                                                        draft = draft.copy(slots = updated)
                                                    }
                                                },
                                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                            ) {
                                                Text(slot.start)
                                            }
                                            Text("—", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            OutlinedButton(
                                                onClick = {
                                                    val mins = PeriodScheduleConfig.parseMinutes(slot.end) ?: (8 * 60 + 45)
                                                    pickingTimeTarget = TimeEditTarget.Slot(
                                                        title = "第 ${slot.period} 节结束时间",
                                                        initialMinutes = mins
                                                    ) { newMin ->
                                                        val updated = draft.slots.toMutableList()
                                                        updated[index] = updated[index].copy(
                                                            end = PeriodScheduleConfig.formatMinutes(newMin)
                                                        )
                                                        draft = draft.copy(slots = updated)
                                                    }
                                                },
                                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                            ) {
                                                Text(slot.end)
                                            }
                                        }
                                        if (invalid) {
                                            Text(
                                                "结束时间需晚于开始时间",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.error
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                if (invalidPeriods.isNotEmpty()) {
                    item {
                        Text(
                            "第 ${invalidPeriods.sorted().joinToString("、")} 节的时间范围无效，请调整后再保存。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(horizontal = 6.dp)
                        )
                    }
                }

                item {
                    GroupedSection {
                        item { shape ->
                            GroupedNavigationRow(
                                shape = shape,
                                title = "恢复默认作息",
                                subtitle = "恢复通用 12 节作息（08:00–22:30）",
                                icon = Icons.Default.RestartAlt,
                                onClick = { draft = PeriodScheduleConfig.standaloneDefault }
                            )
                        }
                    }
                }

                item { Spacer(Modifier.height(16.dp)) }
            }
        }
    }

    pickingTimeTarget?.let { target ->
        val pickerState = rememberTimePickerState(
            initialHour = (target.initialMinutes / 60).coerceIn(0, 23),
            initialMinute = (target.initialMinutes % 60).coerceIn(0, 59),
            is24Hour = true
        )
        AlertDialog(
            onDismissRequest = { pickingTimeTarget = null },
            title = { Text(target.title) },
            text = { TimeInput(state = pickerState) },
            confirmButton = {
                TextButton(
                    onClick = {
                        target.onConfirm(pickerState.hour * 60 + pickerState.minute)
                        pickingTimeTarget = null
                    }
                ) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = { pickingTimeTarget = null }) { Text("取消") }
            }
        )
    }
}

private sealed class TimeEditTarget(
    val title: String,
    val initialMinutes: Int,
    val onConfirm: (Int) -> Unit
) {
    class Generator(title: String, initialMinutes: Int, onConfirm: (Int) -> Unit) :
        TimeEditTarget(title, initialMinutes, onConfirm)

    class Slot(title: String, initialMinutes: Int, onConfirm: (Int) -> Unit) :
        TimeEditTarget(title, initialMinutes, onConfirm)
}

@Composable
private fun GeneratorTimeRow(label: String, minutes: Int, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        OutlinedButton(
            onClick = onClick,
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
        ) {
            Text(PeriodScheduleConfig.formatMinutes(minutes))
        }
    }
}

@Composable
private fun GeneratorStepperRow(
    label: String,
    valueText: String,
    canDecrease: Boolean,
    canIncrease: Boolean,
    onDecrease: () -> Unit,
    onIncrease: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text("$label：$valueText", style = MaterialTheme.typography.bodyMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            FilledTonalIconButton(
                enabled = canDecrease,
                onClick = onDecrease,
                modifier = Modifier.size(36.dp)
            ) {
                Icon(Icons.Default.Remove, "减少", Modifier.size(16.dp))
            }
            FilledTonalIconButton(
                enabled = canIncrease,
                onClick = onIncrease,
                modifier = Modifier.size(36.dp)
            ) {
                Icon(Icons.Default.Add, "增加", Modifier.size(16.dp))
            }
        }
    }
}
