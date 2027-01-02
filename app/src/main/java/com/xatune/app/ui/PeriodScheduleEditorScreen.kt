package com.xatune.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.xatune.app.model.PeriodScheduleConfig
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme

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

    val scrollBehavior = MiuixScrollBehavior()

    Scaffold(
        topBar = {
            TopAppBar(
                title = "作息时间",
                navigationIcon = { AppBackIconButton(onClick = onBack) },
                actions = {
                    AppTextActionButton(
                        enabled = draft.hasValidRanges,
                        modifier = Modifier.testTag("savePeriodSchedule"),
                        onClick = {
                            onSave(draft.copy(allowsJiaoSanEarly = false).normalized())
                            onBack()
                        }
                    ) {
                        Text(
                            "保存",
                            fontWeight = FontWeight.SemiBold,
                            color = if (draft.hasValidRanges) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.disabledOnSurface
                        )
                    }
                },
                scrollBehavior = scrollBehavior
            )
        }
    ) { padding ->
        ResponsiveWidthBox(modifier = Modifier.padding(padding).fillMaxSize()) {
            LazyColumn(
                modifier = Modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection).testTag("periodScheduleEditor"),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                item {
                    GroupedSection(
                        title = "每天总节数",
                        footer = "支持 6 至 16 节，修改后课表时间轴、小组件、提醒与系统日历会自动对齐。"
                    ) {
                        item { shape ->
                            Surface(shape = shape, color = Color.Transparent, modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        "共 ${draft.periodCount} 节",
                                        style = MiuixTheme.textStyles.headline1,
                                        fontWeight = FontWeight.Medium,
                                        color = MiuixTheme.colorScheme.onSurface
                                    )
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        AppTonalIconButton(
                                            enabled = draft.periodCount > PeriodScheduleConfig.MIN_PERIOD_COUNT,
                                            onClick = { draft = draft.resized(draft.periodCount - 1) }
                                        ) {
                                            Icon(Icons.Default.Remove, "减少一节", tint = MiuixTheme.colorScheme.onSecondaryVariant)
                                        }
                                        AppTonalIconButton(
                                            enabled = draft.periodCount < PeriodScheduleConfig.MAX_PERIOD_COUNT,
                                            onClick = { draft = draft.resized(draft.periodCount + 1) }
                                        ) {
                                            Icon(Icons.Default.Add, "增加一节", tint = MiuixTheme.colorScheme.onSecondaryVariant)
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
                            Surface(shape = shape, color = Color.Transparent, modifier = Modifier.fillMaxWidth()) {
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
                                        Text("按每节时长批量生成", style = MiuixTheme.textStyles.headline1, color = MiuixTheme.colorScheme.onSurface)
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
                                            HorizontalDivider(color = MiuixTheme.colorScheme.dividerLine)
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
                                            AppSecondaryButton(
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
                                                Text("按此规则生成 ${draft.periodCount} 节作息", color = MiuixTheme.colorScheme.onSecondaryVariant)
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
                                Surface(shape = shape, color = Color.Transparent, modifier = Modifier.fillMaxWidth()) {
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
                                                style = MiuixTheme.textStyles.headline1,
                                                fontWeight = FontWeight.Medium,
                                                color = MiuixTheme.colorScheme.onSurface,
                                                modifier = Modifier.width(68.dp)
                                            )
                                            Spacer(Modifier.weight(1f))
                                            AppOutlinedButton(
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
                                                Text(slot.start, color = MiuixTheme.colorScheme.onSurface)
                                            }
                                            Text("—", color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                                            AppOutlinedButton(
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
                                                Text(slot.end, color = MiuixTheme.colorScheme.onSurface)
                                            }
                                        }
                                        if (invalid) {
                                            Text(
                                                "结束时间需晚于开始时间",
                                                style = MiuixTheme.textStyles.footnote1,
                                                color = MiuixTheme.colorScheme.error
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
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.error,
                            modifier = Modifier.padding(horizontal = 12.dp)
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
        AppTimePickerDialog(
            initialHour = (target.initialMinutes / 60).coerceIn(0, 23),
            initialMinute = (target.initialMinutes % 60).coerceIn(0, 59),
            title = target.title,
            onDismissRequest = { pickingTimeTarget = null },
            onConfirm = { hour, minute ->
                target.onConfirm(hour * 60 + minute)
                pickingTimeTarget = null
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
        Text(label, style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.onSurface)
        AppOutlinedButton(
            onClick = onClick,
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
        ) {
            Text(PeriodScheduleConfig.formatMinutes(minutes), color = MiuixTheme.colorScheme.onSurface)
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
        Text("$label：$valueText", style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.onSurface)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            AppTonalIconButton(
                enabled = canDecrease,
                onClick = onDecrease,
                size = 36.dp
            ) {
                Icon(Icons.Default.Remove, "减少", Modifier.size(16.dp), tint = MiuixTheme.colorScheme.onSecondaryVariant)
            }
            AppTonalIconButton(
                enabled = canIncrease,
                onClick = onIncrease,
                size = 36.dp
            ) {
                Icon(Icons.Default.Add, "增加", Modifier.size(16.dp), tint = MiuixTheme.colorScheme.onSecondaryVariant)
            }
        }
    }
}
