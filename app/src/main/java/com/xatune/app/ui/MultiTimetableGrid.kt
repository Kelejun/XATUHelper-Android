package com.xatune.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Surface
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xatune.app.model.CourseBlock
import com.xatune.app.model.DualGridItem
import com.xatune.app.model.GroupGridRun
import com.xatune.app.model.MultiTimetablePlanner
import com.xatune.app.model.PeriodScheduleConfig
import com.xatune.app.model.Periods
import com.xatune.app.model.TimetableParticipant
import com.xatune.app.model.schoolToday
import com.xatune.app.model.weekdayLabelFor
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.ceil

data class DualSlotSelection(
    val day: Int,
    val startPeriod: Int,
    val endPeriod: Int,
    val first: TimetableParticipant,
    val second: TimetableParticipant,
    val firstBlocks: List<CourseBlock>,
    val secondBlocks: List<CourseBlock>
) {
    val weekdayLabel: String get() = weekdayLabelFor(day)
    val periodText: String get() = if (startPeriod == endPeriod) "第 $startPeriod 节" else "第 $startPeriod-$endPeriod 节"
}

/**
 * 双人同屏对比周网格：
 * 与 WeekGrid 保持完全一致的时间轴与日期表头；
 * 仅一人有课时独占整列，双方时段有交叠时自动左右 50% 分栏。
 */
@Composable
fun DualWeekGrid(
    first: TimetableParticipant,
    second: TimetableParticipant,
    units: Int,
    monday: LocalDate?,
    weekend: Boolean,
    periodSchedule: PeriodScheduleConfig = Periods.current,
    onSelect: (DualSlotSelection) -> Unit
) {
    val days = if (weekend) 7 else 5
    val items = remember(first, second, days) {
        MultiTimetablePlanner.dualLayoutItems(first, second, days)
    }
    val periods = remember(items) {
        maxOf(items.maxOfOrNull { it.endPeriod } ?: 0, 4)
    }

    MultiWeekGridScaffold(
        days = days,
        periods = periods,
        units = units,
        monday = monday,
        periodSchedule = periodSchedule
    ) { gutter, dayWidth, row ->
        items.forEach { item ->
            val horizontalInset = 1.5.dp
            val innerGap = 1.5.dp
            val totalWidth = (dayWidth - horizontalInset * 2).coerceAtLeast(4.dp)
            val width = if (item.columnCount == 2) ((totalWidth - innerGap) / 2f).coerceAtLeast(4.dp) else totalWidth
            val xOffset = gutter + dayWidth * (item.day - 1) + horizontalInset +
                if (item.columnCount == 2 && item.columnIndex == 1) width + innerGap else 0.dp
            val yOffset = row * (item.startPeriod - 1) + 1.5.dp
            val height = (row * item.span - 3.dp).coerceAtLeast(20.dp)

            DualItemCard(
                item = item,
                width = width,
                height = height,
                modifier = Modifier.offset(x = xOffset, y = yOffset),
                onClick = {
                    val firstOverlap = first.blocks.filter {
                        it.day == item.day && it.start <= item.endPeriod && it.end >= item.startPeriod
                    }
                    val secondOverlap = second.blocks.filter {
                        it.day == item.day && it.start <= item.endPeriod && it.end >= item.startPeriod
                    }
                    onSelect(
                        DualSlotSelection(
                            day = item.day,
                            startPeriod = item.startPeriod,
                            endPeriod = item.endPeriod,
                            first = first,
                            second = second,
                            firstBlocks = firstOverlap,
                            secondBlocks = secondOverlap
                        )
                    )
                }
            )
        }

        if (items.isEmpty()) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 64.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MiuixTheme.colorScheme.surface.copy(alpha = 0.95f))
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                Text(
                    text = "${first.name}和${second.name}在本周暂无课程安排",
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                )
            }
        }
    }
}

@Composable
private fun DualItemCard(
    item: DualGridItem,
    width: Dp,
    height: Dp,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val tint = PeerPalette.color(item.participant.colorIndex)
    val isSplit = item.columnCount == 2
    val primary = item.blocks.firstOrNull()
    val compactText = remember { PlatformTextStyle(includeFontPadding = false) }

    if (isSplit) {
        Surface(
            onClick = onClick,
            shape = RoundedCornerShape(6.dp),
            color = tint.copy(alpha = 0.17f),
            border = BorderStroke(0.6.dp, tint.copy(alpha = 0.34f)),
            modifier = modifier
                .width(width)
                .height(height)
                .semantics {
                    contentDescription = "${item.participant.name}，${primary?.name ?: "有课"}，第 ${item.startPeriod} 到 ${item.endPeriod} 节"
                }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 2.5.dp, vertical = 3.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(14.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(tint),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = item.participant.badge,
                        style = TextStyle(fontSize = 8.5.sp, fontWeight = FontWeight.Bold, color = Color.White, platformStyle = compactText),
                        maxLines = 1
                    )
                }

                if (item.blocks.size > 1) {
                    Text(
                        text = "${item.blocks.size}门",
                        style = TextStyle(fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold, color = tint, platformStyle = compactText),
                        maxLines = 2
                    )
                } else if (primary != null) {
                    Text(
                        text = primary.name,
                        style = TextStyle(
                            fontSize = if (width >= 46.dp) 10.sp else 9.sp,
                            lineHeight = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = tint,
                            platformStyle = compactText
                        ),
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (item.span >= 2 && primary.shortRoom.isNotEmpty()) {
                        Spacer(Modifier.weight(1f))
                        Text(
                            text = primary.shortRoom,
                            style = TextStyle(fontSize = 8.sp, lineHeight = 10.sp, color = tint.copy(alpha = 0.85f), platformStyle = compactText),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    } else {
        Surface(
            onClick = onClick,
            shape = RoundedCornerShape(8.dp),
            color = tint.copy(alpha = 0.16f),
            modifier = modifier
                .width(width)
                .height(height)
                .semantics {
                    contentDescription = "${item.participant.name}，${primary?.name ?: "有课"}，第 ${item.startPeriod} 到 ${item.endPeriod} 节"
                }
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = 3.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Box(
                    modifier = Modifier
                        .width(2.5.dp)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(1.5.dp))
                        .background(tint)
                )
                Column(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top
                    ) {
                        Text(
                            text = if (item.blocks.size > 1) "${item.blocks.size} 门课冲突" else (primary?.name ?: "有课"),
                            style = TextStyle(
                                fontSize = if (width >= 90.dp) 12.sp else 10.5.sp,
                                lineHeight = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = tint,
                                platformStyle = compactText
                            ),
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(end = 2.dp)
                        )
                        Box(
                            modifier = Modifier
                                .size(15.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(tint),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = item.participant.badge,
                                style = TextStyle(fontSize = 9.sp, fontWeight = FontWeight.Bold, color = Color.White, platformStyle = compactText),
                                maxLines = 1
                            )
                        }
                    }

                    if (item.blocks.size == 1 && primary != null) {
                        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            if (primary.teacher.isNotEmpty() && item.span >= 2) {
                                Text(
                                    text = primary.teacher,
                                    style = TextStyle(fontSize = 8.5.sp, lineHeight = 10.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, platformStyle = compactText),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (item.span >= 2 && primary.shortRoom.isNotEmpty()) {
                                Text(
                                    text = primary.shortRoom,
                                    style = TextStyle(fontSize = 9.sp, lineHeight = 11.sp, color = tint, platformStyle = compactText),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 多人（≥3 人）查空课网格：
 * 连续同状态合并成块：全员空闲呈柔和绿块，有人有课显示有课人数与成员色点。
 */
@Composable
fun GroupWeekGrid(
    participants: List<TimetableParticipant>,
    units: Int,
    monday: LocalDate?,
    weekend: Boolean,
    periodSchedule: PeriodScheduleConfig = Periods.current,
    onSelect: (GroupGridRun) -> Unit
) {
    val days = if (weekend) 7 else 5
    val periods = remember(participants, units) {
        val latest = participants.flatMap { it.blocks }.maxOfOrNull { it.end } ?: 0
        maxOf(latest, units.coerceIn(PeriodScheduleConfig.MIN_PERIOD_COUNT, PeriodScheduleConfig.MAX_PERIOD_COUNT))
    }
    val runs = remember(participants, days, periods) {
        MultiTimetablePlanner.groupGridRuns(participants, days, periods)
    }
    val compactText = remember { PlatformTextStyle(includeFontPadding = false) }
    val freeGreen = rememberHarmonizedSemantic(CampusSemanticColors.success(androidx.compose.foundation.isSystemInDarkTheme()))

    MultiWeekGridScaffold(
        days = days,
        periods = periods,
        units = units,
        monday = monday,
        periodSchedule = periodSchedule
    ) { gutter, dayWidth, row ->
        runs.forEach { run ->
            val width = (dayWidth - 4.dp).coerceAtLeast(4.dp)
            val height = (row * run.span - 3.dp).coerceAtLeast(20.dp)
            val xOffset = gutter + dayWidth * (run.day - 1) + 2.dp
            val yOffset = row * (run.startPeriod - 1) + 1.5.dp

            if (run.isAllFree) {
                Surface(
                    onClick = { onSelect(run) },
                    shape = RoundedCornerShape(7.dp),
                    color = freeGreen.copy(alpha = 0.09f),
                    modifier = Modifier
                        .offset(x = xOffset, y = yOffset)
                        .width(width)
                        .height(height)
                        .semantics { contentDescription = "周${run.weekdayLabel} ${run.periodText} 全员空闲" }
                ) {
                    Box(Modifier.fillMaxSize())
                }
            } else {
                val allBusy = run.freeParticipants.isEmpty()
                Surface(
                    onClick = { onSelect(run) },
                    shape = RoundedCornerShape(7.dp),
                    color = MiuixTheme.colorScheme.surfaceContainerHighest.copy(alpha = if (allBusy) 0.92f else 0.65f),
                    modifier = Modifier
                        .offset(x = xOffset, y = yOffset)
                        .width(width)
                        .height(height)
                        .semantics {
                            contentDescription = "周${run.weekdayLabel} ${run.periodText}，${run.busyEntries.size} 人有课"
                        }
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 3.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically)
                    ) {
                        Text(
                            text = if (allBusy) "全员有课" else "${run.busyEntries.size}/${run.totalCount} 忙",
                            style = TextStyle(
                                fontSize = if (width >= 60.dp) 10.sp else 9.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (allBusy) MiuixTheme.colorScheme.onSurfaceVariantSummary else MiuixTheme.colorScheme.onSurface.copy(alpha = 0.85f),
                                platformStyle = compactText
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            run.busyEntries.take(5).forEach { entry ->
                                Box(
                                    modifier = Modifier
                                        .size(6.5.dp)
                                        .clip(CircleShape)
                                        .background(PeerPalette.color(entry.participant.colorIndex))
                                )
                            }
                            if (run.busyEntries.size > 5) {
                                Text(
                                    text = "+${run.busyEntries.size - 5}",
                                    style = TextStyle(
                                        fontSize = 8.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                        platformStyle = compactText
                                    )
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MultiWeekGridScaffold(
    days: Int,
    periods: Int,
    units: Int,
    monday: LocalDate?,
    periodSchedule: PeriodScheduleConfig = Periods.current,
    content: @Composable androidx.compose.foundation.layout.BoxScope.(gutter: Dp, dayWidth: Dp, row: Dp) -> Unit
) {
    val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val header = (40 * fontScale).dp
    val gutter = 30.dp
    val lineColor = MiuixTheme.colorScheme.dividerLine.copy(alpha = .55f)
    val todayTint = MiuixTheme.colorScheme.primary.copy(alpha = 0.045f)
    val weekendTint = MiuixTheme.colorScheme.surfaceContainer.copy(alpha = 0.45f)
    val axisBg = MiuixTheme.colorScheme.surfaceContainer.copy(alpha = 0.55f)
    val compactText = remember { PlatformTextStyle(includeFontPadding = false) }
    val todayDate = remember(monday) { schoolToday() }
    val todayColumnIndex = remember(monday, days, todayDate) {
        if (monday == null) -1 else {
            val diff = ChronoUnit.DAYS.between(monday, todayDate).toInt()
            if (diff in 0 until days) diff else -1
        }
    }
    val monthNumStyle = remember(compactText) { TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold, platformStyle = compactText) }
    val monthUnitStyle = remember(compactText) { TextStyle(fontSize = 9.5.sp, fontWeight = FontWeight.Normal, platformStyle = compactText) }
    val weekdayNormalStyle = remember(compactText) { TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Normal, platformStyle = compactText) }
    val weekdayTodayStyle = remember(compactText) { TextStyle(fontSize = 11.sp, fontWeight = FontWeight.SemiBold, platformStyle = compactText) }
    val dateNormalStyle = remember(compactText) { TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Normal, platformStyle = compactText) }
    val dateCrossMonthStyle = remember(compactText) { TextStyle(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, platformStyle = compactText) }
    val dateTodayStyle = remember(compactText) { TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Bold, platformStyle = compactText) }
    val periodNumStyle = remember(compactText) { TextStyle(fontSize = 11.5.sp, fontWeight = FontWeight.Medium, platformStyle = compactText) }
    val periodTimeStyle = remember(compactText) { TextStyle(fontSize = 7.5.sp, lineHeight = 9.sp, platformStyle = compactText) }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val dayWidth = (maxWidth - gutter) / days
        val available = (maxHeight - header).coerceAtLeast(0.dp)
        val minRow = (52 * fontScale).dp
        val maxRow = 84.dp
        val fitted = available / periods
        val row = fitted.coerceIn(minRow, maxRow)
        val gridHeight = maxOf(row * periods, available)
        val drawnPeriods = ceil(gridHeight.value / row.value).toInt().coerceAtLeast(periods)
        val labeledPeriods = drawnPeriods.coerceAtMost(maxOf(periods, units))

        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().height(header),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.width(gutter).fillMaxHeight(), contentAlignment = Alignment.Center) {
                    if (monday != null) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                            modifier = Modifier.semantics { contentDescription = "${monday.monthValue}月" }
                        ) {
                            Text(
                                "${monday.monthValue}",
                                style = monthNumStyle,
                                color = MiuixTheme.colorScheme.onSurface
                            )
                            Text(
                                "月",
                                style = monthUnitStyle,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                            )
                        }
                    }
                }
                val mondayMonth = monday?.monthValue
                repeat(days) { day ->
                    val date = monday?.plusDays(day.toLong())
                    val today = day == todayColumnIndex
                    val isCrossMonthFirstDay = date != null && date.dayOfMonth == 1 && date.monthValue != mondayMonth
                    Column(
                        Modifier.width(dayWidth).fillMaxHeight(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(
                            "一二三四五六日"[day].toString(),
                            style = if (today) weekdayTodayStyle else weekdayNormalStyle,
                            color = if (today) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantSummary
                        )
                        if (date != null) {
                            Spacer(Modifier.height(1.dp))
                            Text(
                                if (isCrossMonthFirstDay) "${date.monthValue}月" else "${date.dayOfMonth}",
                                style = when {
                                    today -> dateTodayStyle
                                    isCrossMonthFirstDay -> dateCrossMonthStyle
                                    else -> dateNormalStyle
                                },
                                maxLines = 1,
                                softWrap = false,
                                color = if (today) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
            HorizontalDivider(color = lineColor)

            val bottomBarPadding = LocalMainBottomBarPadding.current
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                Column(Modifier.fillMaxWidth()) {
                Box(Modifier.fillMaxWidth().height(gridHeight)) {
                    Canvas(Modifier.matchParentSize()) {
                        val g = gutter.toPx(); val step = row.toPx(); val dayW = dayWidth.toPx()
                        drawRect(color = axisBg, topLeft = Offset.Zero, size = Size(g, size.height))
                        for (d in 0 until days) {
                            val isToday = d == todayColumnIndex
                            val fill = when {
                                isToday -> todayTint
                                d >= 5 -> weekendTint
                                else -> null
                            }
                            if (fill != null) {
                                drawRect(color = fill, topLeft = Offset(g + d * dayW, 0f), size = Size(dayW, size.height))
                            }
                        }
                        for (i in 0..drawnPeriods) {
                            drawLine(lineColor, Offset(g, i * step), Offset(size.width, i * step), 1f)
                        }
                        for (i in 0..days) {
                            drawLine(lineColor, Offset(g + i * dayW, 0f), Offset(g + i * dayW, size.height), 1f)
                        }
                    }

                    repeat(labeledPeriods) { index ->
                        val startLabel = Periods.gridStartLabel(index + 1, periodSchedule)
                        Column(
                            Modifier.offset(y = row * index).width(gutter).height(row).padding(top = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text("${index + 1}", style = periodNumStyle, color = MiuixTheme.colorScheme.onSurface)
                            Text(
                                startLabel.replace("/", "/\n"),
                                style = periodTimeStyle,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }

                    content(gutter, dayWidth, row)
                }
                if (bottomBarPadding > 0.dp) Spacer(Modifier.height(bottomBarPadding + 12.dp))
                }
            }
        }
    }
}
