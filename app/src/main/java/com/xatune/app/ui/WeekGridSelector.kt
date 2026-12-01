package com.xatune.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * 通用的 5 列点选式教学周网格选择器，供个人课表添加/修改/移除与外校手动课表共用。
 */
@Composable
fun WeekGridSelector(
    selectedWeeks: Set<Int>,
    onSelectionChange: (Set<Int>) -> Unit,
    modifier: Modifier = Modifier,
    availableWeeks: List<Int>? = null,
    referenceWeek: Int = 1
) {
    var showExtendedWeeks by remember { mutableStateOf(false) }
    val clampedRef = referenceWeek.coerceIn(1, 30)

    val displayedWeeks = remember(availableWeeks, showExtendedWeeks, selectedWeeks) {
        if (availableWeeks != null) {
            availableWeeks.filter { it in 1..30 }.distinct().sorted()
        } else {
            val maxWeek = if (showExtendedWeeks || (selectedWeeks.maxOrNull() ?: 0) > 20) 30 else 20
            (1..maxWeek).toList()
        }
    }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // 快捷预设栏
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (availableWeeks != null) {
                val sorted = remember(availableWeeks) { availableWeeks.filter { it in 1..30 }.distinct().sorted() }
                val upcoming = remember(sorted, clampedRef) { sorted.filter { it >= clampedRef } }
                if (clampedRef in sorted) {
                    WeekPresetChip("仅第${clampedRef}周") { onSelectionChange(setOf(clampedRef)) }
                }
                if (upcoming.size > 1) {
                    WeekPresetChip("本周及后续") { onSelectionChange(upcoming.toSet()) }
                }
                if (sorted.size > 1) {
                    WeekPresetChip("全部上课周") { onSelectionChange(sorted.toSet()) }
                    val odd = sorted.filter { it % 2 == 1 }.toSet()
                    if (odd.isNotEmpty()) WeekPresetChip("单周") { onSelectionChange(odd) }
                    val even = sorted.filter { it % 2 == 0 }.toSet()
                    if (even.isNotEmpty()) WeekPresetChip("双周") { onSelectionChange(even) }
                }
                if (selectedWeeks.isNotEmpty()) {
                    WeekPresetChip("清空") { onSelectionChange(emptySet()) }
                }
            } else {
                WeekPresetChip("1-16周") { onSelectionChange((1..16).toSet()) }
                WeekPresetChip("1-18周") { onSelectionChange((1..18).toSet()) }
                WeekPresetChip("单周") { onSelectionChange((1..16 step 2).toSet()) }
                WeekPresetChip("双周") { onSelectionChange((2..16 step 2).toSet()) }
                WeekPresetChip("仅第${clampedRef}周") { onSelectionChange(setOf(clampedRef)) }
                if (selectedWeeks.isNotEmpty()) {
                    WeekPresetChip("清空") { onSelectionChange(emptySet()) }
                }
            }
        }

        // 5 列点选式教学周网格
        val rows = remember(displayedWeeks) { displayedWeeks.chunked(5) }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            rows.forEach { rowWeeks ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    rowWeeks.forEach { week ->
                        val on = week in selectedWeeks
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(
                                    if (on) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.surfaceContainerHighest
                                )
                                .clickable {
                                    onSelectionChange(if (on) selectedWeeks - week else selectedWeeks + week)
                                }
                                .padding(vertical = 8.dp)
                                .semantics {
                                    contentDescription = "第 $week 周"
                                    selected = on
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "$week",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                    repeat(5 - rowWeeks.size) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }

        if (availableWeeks == null && !showExtendedWeeks && (selectedWeeks.maxOrNull() ?: 0) <= 20) {
            TextButton(onClick = { showExtendedWeeks = true }) {
                Text("展开至第 30 周")
            }
        }
    }
}

@Composable
private fun WeekPresetChip(title: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
