package com.xatune.app.ui

import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.NavigateBefore
import androidx.compose.material.icons.automirrored.filled.NavigateNext
import androidx.compose.material.icons.filled.*
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xatune.app.model.*
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

private val CourseCardShape = RoundedCornerShape(12.dp)

@Composable internal fun TimetableScreen(
    state: UiState,
    model: HelperViewModel,
    isActive: Boolean = true,
    onCourse: (CourseDetailTarget) -> Unit,
    onDualSelect: (DualSlotSelection) -> Unit,
    onGroupSelect: (GroupGridRun) -> Unit,
    onOpenPeerSelector: () -> Unit,
    onOpenCommonFree: () -> Unit,
    onImportTimetable: (() -> Unit)? = null,
    onAddCourse: (() -> Unit)? = null
) {
    val showWeekend = state.showWeekend
    var weeksOpen by remember { mutableStateOf(false) }
    val pager = rememberPagerState(initialPage = state.week - 1, pageCount = { 30 })
    LaunchedEffect(state.week, isActive) {
        val target = (state.week - 1).coerceIn(0, 29)
        if (pager.currentPage != target) {
            if (isActive) {
                pager.animateScrollToPage(target, animationSpec = tween(AppMotion.EnterMillis, easing = AppMotion.Easing))
            } else {
                pager.scrollToPage(target)
            }
        }
    }
    LaunchedEffect(pager) { snapshotFlow { pager.settledPage }.distinctUntilChanged().collect { model.changeWeek(it + 1) } }
    val isCurrentSemester = state.selectedSemester == state.currentSemester
    val currentWeekNumber = state.table?.parsedMonday()?.let { weekOf(it, schoolToday()) }
    val isCurrentStudent = isCurrentSemester && (state.isStandalone || state.isGraduate || state.kind == TableKind.STUDENT)
    val currentParticipants = remember(state.selectedParticipantIds, state.peerTimetables, state.table, state.week, state.hideRemoteCourses) {
        participantsForWeek(state, state.week)
    }
    val peerButtonTitle = when (currentParticipants.size) {
        0, 1 -> currentParticipants.firstOrNull()?.name ?: "我"
        2 -> "${currentParticipants[0].badge}·${currentParticipants[1].badge}"
        else -> "${currentParticipants.size}人"
    }
    val peerButtonColorIndices = currentParticipants.take(3).map { it.colorIndex }
    val freeGreen = rememberHarmonizedSemantic(CampusSemanticColors.success(isSystemInDarkTheme()))

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().height(46.dp).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = CircleShape,
                color = MiuixTheme.colorScheme.surfaceContainer,
                border = androidx.compose.foundation.BorderStroke(0.5.dp, MiuixTheme.colorScheme.dividerLine)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = { model.changeWeek(state.week - 1) },
                        enabled = state.week > 1,
                        minWidth = 34.dp,
                        minHeight = 34.dp,
                        modifier = Modifier.size(34.dp).testTag("previousWeek")
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.NavigateBefore,
                            "上一周",
                            Modifier.size(18.dp),
                            tint = if (state.week > 1) MiuixTheme.colorScheme.onSurface else MiuixTheme.colorScheme.disabledOnSurface
                        )
                    }
                    Box {
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable { weeksOpen = true }
                                .padding(horizontal = 6.dp, vertical = 6.dp)
                                .testTag("week"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("第 ${state.week} 周", style = MiuixTheme.textStyles.body2, fontWeight = FontWeight.SemiBold, color = MiuixTheme.colorScheme.onSurface)
                            Icon(Icons.Default.ArrowDropDown, "选择周次", Modifier.size(16.dp), tint = MiuixTheme.colorScheme.onSurface)
                        }
                        AppDropdownMenu(expanded = weeksOpen, onDismissRequest = { weeksOpen = false }, alignment = PopupPositionProvider.Align.Start) {
                            (1..30).forEach { week ->
                                AppDropdownMenuItem(
                                    text = if (isCurrentSemester && week == currentWeekNumber) "第 $week 周 · 本周" else "第 $week 周",
                                    selected = week == state.week,
                                    trailingIcon = if (week == state.week) ({ Icon(Icons.Default.Check, null, Modifier.size(18.dp), tint = MiuixTheme.colorScheme.primary) }) else null,
                                    onClick = { weeksOpen = false; model.changeWeek(week) }
                                )
                            }
                        }
                    }
                    IconButton(
                        onClick = { model.changeWeek(state.week + 1) },
                        enabled = state.week < 30,
                        minWidth = 34.dp,
                        minHeight = 34.dp,
                        modifier = Modifier.size(34.dp).testTag("nextWeek")
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.NavigateNext,
                            "下一周",
                            Modifier.size(18.dp),
                            tint = if (state.week < 30) MiuixTheme.colorScheme.onSurface else MiuixTheme.colorScheme.disabledOnSurface
                        )
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            if (isCurrentStudent && currentWeekNumber != null && state.week != currentWeekNumber) {
                AppTextActionButton(
                    onClick = { model.changeWeek(currentWeekNumber) },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier.height(32.dp)
                ) {
                    Text(if (state.peerTimetables.isEmpty()) "回到本周" else "本周", style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.primary, fontWeight = FontWeight.Medium)
                }
            } else if (!isCurrentStudent && (state.currentSemester.isNotBlank() || (!state.isStandalone && !state.isGraduate && state.kind != TableKind.STUDENT))) {
                AppTextActionButton(
                    onClick = { model.returnToCurrentStudent() },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier.height(32.dp)
                ) {
                    Text(if (state.peerTimetables.isEmpty()) "回到现在" else "现在", style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.primary, fontWeight = FontWeight.Medium)
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (state.selectedParticipantIds.size >= 3) {
                    Box(
                        modifier = Modifier
                            .height(34.dp)
                            .clip(CircleShape)
                            .background(freeGreen.copy(alpha = 0.14f))
                            .clickable(onClick = onOpenCommonFree)
                            .padding(horizontal = 10.dp)
                            .semantics { contentDescription = "查看本周共同空课" },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.EventAvailable, null, tint = freeGreen, modifier = Modifier.size(18.dp))
                    }
                }

                if (state.peerTimetables.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .size(width = 36.dp, height = 34.dp)
                            .clip(CircleShape)
                            .background(MiuixTheme.colorScheme.surfaceContainerHighest)
                            .clickable(onClick = onOpenPeerSelector)
                            .testTag("peerSelector")
                            .semantics { contentDescription = "多人课表" },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Default.Groups,
                            null,
                            tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .height(34.dp)
                            .clip(CircleShape)
                            .background(MiuixTheme.colorScheme.surfaceContainerHighest)
                            .clickable(onClick = onOpenPeerSelector)
                            .padding(horizontal = 10.dp)
                            .testTag("peerSelector")
                            .semantics { contentDescription = "多人课表" },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy((-3).dp)) {
                            peerButtonColorIndices.forEach { colorIdx ->
                                Box(
                                    modifier = Modifier
                                        .size(9.dp)
                                        .clip(CircleShape)
                                        .background(MiuixTheme.colorScheme.surface)
                                        .padding(1.dp)
                                        .clip(CircleShape)
                                        .background(PeerPalette.color(colorIdx))
                                )
                            }
                        }
                        Text(
                            text = peerButtonTitle,
                            style = MiuixTheme.textStyles.footnote1,
                            fontWeight = FontWeight.SemiBold,
                            color = MiuixTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Icon(
                            Icons.Default.ArrowDropDown,
                            null,
                            tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
            }
        }
        HorizontalDivider(color = MiuixTheme.colorScheme.dividerLine)
        val isViewingOnlySelf = state.selectedParticipantIds.size == 1 && state.selectedParticipantIds.first() == TimetableMemberID.SELF_ID
        if (state.table == null && state.peerTimetables.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(if (state.busy) "正在获取课表…" else "此学期尚无离线课表，请刷新或校准周次。", Modifier.padding(24.dp), color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            }
        } else if (state.isStandalone && isViewingOnlySelf && state.table?.courses.isNullOrEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                ContentCard(Modifier.fillMaxWidth()) {
                    Column(
                        Modifier.fillMaxWidth().padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        SemanticIconBadge(
                            icon = Icons.Default.CalendarMonth,
                            tint = CampusSemanticColors.course(isSystemInDarkTheme()),
                            size = 48.dp,
                            iconSize = 24.dp,
                            cornerRadius = 16.dp
                        )
                        Text("当前学期还没有课程", style = MiuixTheme.textStyles.headline1, fontWeight = FontWeight.SemiBold, color = MiuixTheme.colorScheme.onSurface)
                        Text(
                            "可从学校教务网页直接导入课表，或手动添加课程。",
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                        onImportTimetable?.let { importAction ->
                            AppPrimaryButton(onClick = importAction, modifier = Modifier.fillMaxWidth()) {
                                Text("从教务系统导入", color = MiuixTheme.colorScheme.onPrimary, fontWeight = FontWeight.Medium)
                            }
                        }
                        onAddCourse?.let { addAction ->
                            AppOutlinedButton(onClick = addAction, modifier = Modifier.fillMaxWidth()) {
                                Text("手动添加课程", color = MiuixTheme.colorScheme.onSurface, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                }
            }
        } else {
            val baseMonday = state.table?.parsedMonday()
            val unitCount = if (state.isStandalone) state.periodSchedule.periodCount else (state.table?.unitCount ?: state.periodSchedule.periodCount)
            val selfCourseColors = remember(state.table?.courses) {
                CoursePalette.regularIndices(state.table?.courses.orEmpty())
            }
            val peerColorMaps = remember(state.peerTimetables) {
                state.peerTimetables.associate { peer ->
                    peer.id to CoursePalette.indices(peer.courses.map { it.key })
                }
            }
            HorizontalPager(state = pager, modifier = Modifier.weight(1f).testTag("weekPager"), key = { it }) { page ->
                val targetWeek = page + 1
                val monday = baseMonday?.plusWeeks(page.toLong())
                val active = if (targetWeek == state.week) {
                    currentParticipants
                } else {
                    remember(state.selectedParticipantIds, state.peerTimetables, state.table, targetWeek, state.hideRemoteCourses) {
                        participantsForWeek(state, targetWeek)
                    }
                }
                Box(Modifier.fillMaxSize().then(if (page == pager.currentPage) Modifier else Modifier.clearAndSetSemantics { })) {
                    when {
                        active.size >= 3 -> GroupWeekGrid(
                            participants = active,
                            units = unitCount,
                            monday = monday,
                            weekend = showWeekend,
                            periodSchedule = state.periodSchedule,
                            onSelect = onGroupSelect
                        )
                        active.size == 2 -> DualWeekGrid(
                            first = active[0],
                            second = active[1],
                            units = unitCount,
                            monday = monday,
                            weekend = showWeekend,
                            periodSchedule = state.periodSchedule,
                            onSelect = onDualSelect
                        )
                        else -> {
                            val single = active[0]
                            val manualPeer = if (single.isSelf) null else state.peerTimetables.firstOrNull { it.id == single.id && it.isManualPeer }
                            val colors = if (single.isSelf) selfCourseColors else peerColorMaps[single.id].orEmpty()
                            val emptyMessage = when {
                                single.isSelf -> "本周没有课程安排"
                                manualPeer != null -> "${single.name}这一周没有课，点右上角 + 可添加课程"
                                else -> "${single.name}这一周没有课"
                            }
                            WeekGrid(
                                blocks = single.blocks,
                                courseColors = colors,
                                units = unitCount,
                                monday = monday,
                                weekend = showWeekend,
                                periodSchedule = state.periodSchedule,
                                emptyMessage = emptyMessage,
                                onCourses = { blocks ->
                                    onCourse(
                                        CourseDetailTarget(
                                            blocks = blocks,
                                            readOnly = !single.isSelf,
                                            ownerName = if (single.isSelf) null else single.name,
                                            manualPeerId = manualPeer?.id
                                        )
                                    )
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable private fun WeekGrid(
    blocks: List<CourseBlock>,
    courseColors: Map<String, Int>,
    units: Int,
    monday: LocalDate?,
    weekend: Boolean,
    periodSchedule: PeriodScheduleConfig = Periods.current,
    emptyMessage: String = "本周没有课程安排",
    onCourses: (List<CourseBlock>) -> Unit
) {
    val days = if (weekend) 7 else 5
    val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val header = (40 * fontScale).dp
    val gutter = 30.dp
    val lineColor = MiuixTheme.colorScheme.dividerLine.copy(alpha = .55f)
    val todayTint = MiuixTheme.colorScheme.primary.copy(alpha = 0.045f)
    val weekendTint = MiuixTheme.colorScheme.surfaceContainer.copy(alpha = 0.45f)
    val axisBg = MiuixTheme.colorScheme.surfaceContainer.copy(alpha = 0.55f)
    val dark = isSystemInDarkTheme()
    val visibleBlocks = remember(blocks, days) { blocks.filter { it.day <= days } }
    val blockGroups = remember(visibleBlocks) { groupOverlappingBlocks(visibleBlocks) }
    val periods = remember(visibleBlocks) { maxOf(visibleBlocks.maxOfOrNull { it.end } ?: 0, 4) }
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
        val drawnPeriods = kotlin.math.ceil(gridHeight.value / row.value).toInt().coerceAtLeast(periods)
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
                        drawRect(color = axisBg, topLeft = androidx.compose.ui.geometry.Offset.Zero, size = androidx.compose.ui.geometry.Size(g, size.height))
                        for (d in 0 until days) {
                            val isToday = d == todayColumnIndex
                            val fill = when {
                                isToday -> todayTint
                                d >= 5 -> weekendTint
                                else -> null
                            }
                            if (fill != null) {
                                drawRect(
                                    color = fill,
                                    topLeft = androidx.compose.ui.geometry.Offset(g + d * dayW, 0f),
                                    size = androidx.compose.ui.geometry.Size(dayW, size.height)
                                )
                            }
                        }
                        for (i in 0..drawnPeriods) {
                            drawLine(lineColor, androidx.compose.ui.geometry.Offset(g, i * step), androidx.compose.ui.geometry.Offset(size.width, i * step), 1f)
                        }
                        for (i in 0..days) {
                            drawLine(lineColor, androidx.compose.ui.geometry.Offset(g + i * dayW, 0f), androidx.compose.ui.geometry.Offset(g + i * dayW, size.height), 1f)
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
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                modifier = Modifier.fillMaxWidth().testTag("periodStart${index + 1}").semantics { contentDescription = startLabel }
                            )
                        }
                    }
                    blockGroups.forEach { group ->
                        if (group.isConflict) {
                            val warnTint = rememberHarmonizedSemantic(CampusSemanticColors.warning(dark))
                            val conflictBg = warnTint.copy(alpha = if (dark) 0.24f else 0.16f)
                            val conflictAccent = warnTint
                            val conflictContent = MiuixTheme.colorScheme.onSurface
                            Box(
                                modifier = Modifier
                                    .offset(x = gutter + dayWidth * (group.day - 1) + 2.dp, y = row * (group.start - 1) + 2.dp)
                                    .width(dayWidth - 4.dp)
                                    .height(row * (group.end - group.start + 1) - 4.dp)
                                    .clip(CourseCardShape)
                                    .background(conflictBg)
                                    .clickable { onCourses(group.blocks) }
                                    .semantics { contentDescription = "${group.blocks.size} 门课冲突，周${weekdayLabelFor(group.day)} 第 ${group.start}–${group.end} 节" }
                            ) {
                                Column(
                                    Modifier.fillMaxSize().padding(horizontal = 3.dp, vertical = 4.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    Icon(
                                        Icons.Default.Warning,
                                        contentDescription = null,
                                        tint = conflictAccent,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.height(3.dp))
                                    Text(
                                        "${group.blocks.size} 门课冲突",
                                        color = conflictContent,
                                        fontSize = 10.5.sp,
                                        lineHeight = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        } else {
                            val block = group.blocks.first()
                            val color = CoursePalette.colorFor(block, courseColors, dark)
                            val shortRoom = block.room.substringBefore('(').substringBefore('（')
                            Box(
                                modifier = Modifier
                                    .offset(x = gutter + dayWidth * (block.day - 1) + 2.dp, y = row * (block.start - 1) + 2.dp)
                                    .width(dayWidth - 4.dp)
                                    .height(row * (block.end - block.start + 1) - 4.dp)
                                    .clip(CourseCardShape)
                                    .background(color.background)
                                    .clickable { onCourses(listOf(block)) }
                                    .semantics { contentDescription = "${block.name}，${block.room}，${block.periodText}" }
                            ) {
                                Box(Modifier.fillMaxHeight().width(3.dp).background(color.accent))
                                Column(
                                    Modifier.fillMaxSize().padding(start = 7.dp, end = 4.dp, top = 7.dp, bottom = 7.dp),
                                    verticalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        block.name,
                                        color = color.content,
                                        fontSize = 11.sp,
                                        lineHeight = 14.sp,
                                        fontWeight = FontWeight.Medium,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false).padding(bottom = 4.dp)
                                    )
                                    if (shortRoom.isNotBlank()) {
                                        Text(
                                            shortRoom,
                                            color = color.content,
                                            fontSize = 9.sp,
                                            lineHeight = 12.sp,
                                            maxLines = 3,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                    if (visibleBlocks.isEmpty()) {
                        Text(
                            emptyMessage,
                            Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = 64.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MiuixTheme.colorScheme.surface.copy(alpha = .95f))
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                        )
                    }
                }
                if (bottomBarPadding > 0.dp) Spacer(Modifier.height(bottomBarPadding + 12.dp))
                }
            }
        }
    }
}

