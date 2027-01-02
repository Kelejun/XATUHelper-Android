package com.xatune.app.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.EventNote
import androidx.compose.material.icons.filled.*
import androidx.compose.runtime.*
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.xatune.app.data.ChaoxingUiState
import com.xatune.app.model.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

private const val WEEK_PAGER_CENTER = 300
private const val WEEK_PAGER_COUNT = 601

@Composable
fun ScheduleScreen(
    state: UiState,
    model: HelperViewModel,
    isActive: Boolean = true,
    showModeHeader: Boolean = true,
    showToolbarActions: Boolean = true,
    onCourse: (CourseBlock) -> Unit,
    onOpenChaoxingSync: () -> Unit,
    onEditItem: (ScheduleItem?, ScheduleItemKind, LocalDate) -> Unit
) {
    val dark = isSystemInDarkTheme()
    val overdueColor = rememberHarmonizedSemantic(CampusSemanticColors.overdue(dark))
    val deadlineColor = rememberHarmonizedSemantic(CampusSemanticColors.deadline(dark))

    val chaoxing by model.chaoxingState.collectAsStateWithLifecycle()
    val displayMode by model.scheduleDisplayModeFlow.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(isActive) {
        if (!isActive) return@LaunchedEffect
        while (true) {
            nowMillis = System.currentTimeMillis()
            delay(30_000)
        }
    }

    LaunchedEffect(isActive, chaoxing.isConnected, state.demo) {
        if (isActive && !state.demo && chaoxing.isConnected) {
            model.syncChaoxing(force = false)
        }
    }

    val pendingToggleJobs = remember { mutableStateMapOf<String, Job>() }
    val pendingToggleIds = remember { mutableStateListOf<String>() }

    fun handleToggleCheck(item: ScheduleItem) {
        val existingJob = pendingToggleJobs.remove(item.id)
        if (existingJob != null) {
            existingJob.cancel()
            pendingToggleIds.remove(item.id)
            return
        }
        if (item.isCompleted) {
            model.toggleScheduleItemCompleted(item.id)
            return
        }
        pendingToggleIds.add(item.id)
        pendingToggleJobs[item.id] = scope.launch {
            delay(320)
            pendingToggleJobs.remove(item.id)
            pendingToggleIds.remove(item.id)
            model.toggleScheduleItemCompleted(item.id)
        }
    }

    val table = state.currentTable?.takeIf {
        it.kind == TableKind.STUDENT && (state.currentSemester.isBlank() || it.semester.id == state.currentSemester)
    } ?: state.table?.takeIf {
        it.kind == TableKind.STUDENT && (state.currentSemester.isBlank() || it.semester.id == state.currentSemester)
    }
    val officialExams = remember(state.academic, state.currentSemester, state.isUndergraduate, state.demo) {
        model.activeOfficialExams(state)
    }
    val examAnchorDate = remember(state.semesters, state.currentSemester, table) {
        table?.parsedMonday() ?: examAnchor(state)
    }
    val dataIndex = remember(
        table,
        officialExams,
        state.scheduleItems,
        state.hideRemoteCourses,
        state.periodSchedule,
        examAnchorDate
    ) {
        ScheduleDataIndex(
            table = table,
            officialExams = officialExams,
            scheduleItems = state.scheduleItems,
            hideRemoteCourses = state.hideRemoteCourses,
            periodSchedule = state.periodSchedule,
            examAnchor = examAnchorDate
        )
    }

    val today = Instant.ofEpochMilli(nowMillis).atZone(SchoolZone).toLocalDate()
    val anchorMonday = remember(today) { mondayOf(today) }
    var selectedDate by remember { mutableStateOf(today) }
    val pagerState = rememberPagerState(initialPage = WEEK_PAGER_CENTER, pageCount = { WEEK_PAGER_COUNT })
    val dayListState = rememberLazyListState()
    var programmaticScroll by remember { mutableStateOf(false) }

    val displayedWeekStart = remember(pagerState.currentPage, anchorMonday) {
        anchorMonday.plusWeeks((pagerState.currentPage - WEEK_PAGER_CENTER).toLong())
    }
    val tableMonday = table?.parsedMonday()
    val headerWeek = remember(tableMonday, displayedWeekStart) {
        tableMonday?.let {
            val w = Math.floorDiv(ChronoUnit.DAYS.between(it, displayedWeekStart), 7).toInt() + 1
            w.takeIf { wk -> wk in 1..30 }
        }
    }
    val headerMonthText = remember(selectedDate) {
        selectedDate.format(DateTimeFormatter.ofPattern("yyyy年M月", Locale.CHINA))
    }

    fun jumpToDate(day: LocalDate) {
        selectedDate = day
        val weekDiff = Math.floorDiv(ChronoUnit.DAYS.between(anchorMonday, mondayOf(day)), 7).toInt()
        val targetPage = (WEEK_PAGER_CENTER + weekDiff).coerceIn(0, WEEK_PAGER_COUNT - 1)
        scope.launch {
            if (targetPage != pagerState.currentPage) {
                pagerState.animateScrollToPage(targetPage)
            }
            dataIndex.targetRowIndex(day)?.let { idx ->
                programmaticScroll = true
                dayListState.animateScrollToItem(idx)
                programmaticScroll = false
            }
        }
    }

    val urgentSummary = remember(state.scheduleItems, nowMillis) {
        var overdue = 0
        var urgent = 0
        var total = 0
        state.scheduleItems.forEach { raw ->
            val item = raw.normalized()
            if (!item.kind.isDeadlineBased || item.isCompleted) return@forEach
            total++
            val ddl = item.resolvedDeadlineMillis ?: return@forEach
            val diffSec = (ddl - nowMillis) / 1000L
            when {
                diffSec < 0L -> overdue++
                diffSec < 86_400L -> urgent++
            }
        }
        Triple(overdue, urgent, total)
    }

    Column(Modifier.fillMaxSize().testTag("scheduleScreen")) {
        if (showModeHeader) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                if (displayMode == ScheduleDisplayMode.DAY) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            Text(
                                headerMonthText,
                                style = MiuixTheme.textStyles.title4,
                                fontWeight = FontWeight.Bold,
                                color = MiuixTheme.colorScheme.onSurface,
                                maxLines = 1
                            )
                            headerWeek?.let { wk ->
                                Text(
                                    "第 $wk 周",
                                    style = MiuixTheme.textStyles.footnote2,
                                    fontWeight = FontWeight.Medium,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                )
                            }
                        }
                        AnimatedVisibility(
                            visible = selectedDate != today,
                            enter = fadeIn(tween(180)) + androidx.compose.animation.scaleIn(initialScale = 0.92f),
                            exit = fadeOut(tween(140)) + androidx.compose.animation.scaleOut(targetScale = 0.92f)
                        ) {
                            Surface(
                                onClick = { jumpToDate(today) },
                                shape = CircleShape,
                                color = MiuixTheme.colorScheme.primary.copy(alpha = 0.12f)
                            ) {
                                Text(
                                    "今天",
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                    style = MiuixTheme.textStyles.footnote2,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MiuixTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                } else {
                    val (overdue, _, total) = urgentSummary
                    Column(verticalArrangement = Arrangement.spacedBy(1.dp), modifier = Modifier.weight(1f)) {
                        Text(
                            "待办",
                            style = MiuixTheme.textStyles.title4,
                            fontWeight = FontWeight.Bold,
                            color = MiuixTheme.colorScheme.onSurface
                        )
                        val subtitle = when {
                            overdue > 0 -> "已逾期 $overdue 项 · 共 $total 项"
                            total > 0 -> "共 $total 项待完成"
                            else -> "暂无待办"
                        }
                        Text(
                            subtitle,
                            style = MiuixTheme.textStyles.footnote2,
                            fontWeight = FontWeight.Medium,
                            color = if (overdue > 0) overdueColor else MiuixTheme.colorScheme.onSurfaceVariantSummary
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val dotColor = when {
                        displayMode != ScheduleDisplayMode.DAY -> null
                        urgentSummary.first > 0 -> overdueColor
                        urgentSummary.second > 0 -> deadlineColor
                        else -> null
                    }
                    SlidingSegmentedToggle(
                        options = ScheduleDisplayMode.entries.map { mode ->
                            SegmentedToggleOption(
                                key = mode.wireName,
                                label = if (mode == ScheduleDisplayMode.DAY) "时间线" else "待办",
                                testTag = "scheduleMode_${mode.wireName}",
                                dotColor = if (mode == ScheduleDisplayMode.DEADLINES) dotColor else null
                            )
                        },
                        selectedIndex = ScheduleDisplayMode.entries.indexOf(displayMode).coerceAtLeast(0),
                        onSelect = { idx ->
                            val next = ScheduleDisplayMode.entries.getOrNull(idx) ?: return@SlidingSegmentedToggle
                            if (next != displayMode) model.setScheduleDisplayMode(next)
                        },
                        itemWidth = 64.dp,
                        height = 34.dp
                    )
                    if (showToolbarActions) {
                        if (!state.demo) {
                            ChaoxingToolbarButton(chaoxing = chaoxing, onClick = onOpenChaoxingSync)
                        }
                        AppTonalIconButton(
                            onClick = {
                                val kind = if (displayMode == ScheduleDisplayMode.DEADLINES) ScheduleItemKind.HOMEWORK else ScheduleItemKind.EVENT
                                onEditItem(null, kind, schoolToday())
                            },
                            modifier = Modifier.testTag("scheduleAddButton")
                        ) {
                            Icon(Icons.Default.Add, "新建", tint = MiuixTheme.colorScheme.onSecondaryVariant)
                        }
                    }
                }
            }
        }

        ChaoxingStatusBanner(chaoxing = chaoxing, onClick = onOpenChaoxingSync)

        AnimatedContent(
            targetState = displayMode,
            transitionSpec = {
                val forward = targetState == ScheduleDisplayMode.DEADLINES
                val slideIn = slideInHorizontally(
                    animationSpec = spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessMediumLow)
                ) { width -> if (forward) width / 8 else -width / 8 }
                val slideOut = slideOutHorizontally(
                    animationSpec = spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessMediumLow)
                ) { width -> if (forward) -width / 8 else width / 8 }
                (slideIn + fadeIn(tween(180))) togetherWith (slideOut + fadeOut(tween(140)))
            },
            label = "scheduleDisplayMode",
            modifier = Modifier.weight(1f).fillMaxWidth()
        ) { mode ->
            if (mode == ScheduleDisplayMode.DAY) {
                ScheduleDayModeContent(
                    dataIndex = dataIndex,
                    courseColorIndices = remember(table?.courses) { CoursePalette.regularIndices(table?.courses.orEmpty()) },
                    tableMonday = tableMonday,
                    nowMillis = nowMillis,
                    today = today,
                    anchorMonday = anchorMonday,
                    selectedDate = selectedDate,
                    onSelectDate = { selectedDate = it },
                    pagerState = pagerState,
                    listState = dayListState,
                    programmaticScroll = programmaticScroll,
                    onProgrammaticScrollChange = { programmaticScroll = it },
                    onJumpToDate = ::jumpToDate,
                    pendingToggleIds = pendingToggleIds,
                    isRefreshing = chaoxing.isSyncing,
                    canRefresh = !state.demo && chaoxing.isConnected,
                    onRefresh = { model.syncChaoxing(force = true) },
                    onCourse = onCourse,
                    onToggleCheck = ::handleToggleCheck,
                    onEditItem = onEditItem,
                    onPostpone = { model.postponeScheduleItemDeadline(it, 1) },
                    onDelete = model::deleteScheduleItem
                )
            } else {
                ScheduleDeadlineBoardContent(
                    items = state.scheduleItems,
                    nowMillis = nowMillis,
                    demo = state.demo,
                    chaoxing = chaoxing,
                    pendingToggleIds = pendingToggleIds,
                    isRefreshing = chaoxing.isSyncing,
                    canRefresh = !state.demo && chaoxing.isConnected,
                    onRefresh = { model.syncChaoxing(force = true) },
                    onToggleCheck = ::handleToggleCheck,
                    onEditItem = { item -> onEditItem(item, item?.kind ?: ScheduleItemKind.HOMEWORK, schoolToday()) },
                    onAddDdl = { onEditItem(null, ScheduleItemKind.HOMEWORK, schoolToday()) },
                    onPostpone = { model.postponeScheduleItemDeadline(it, 1) },
                    onDelete = model::deleteScheduleItem,
                    onOpenChaoxingSync = onOpenChaoxingSync
                )
            }
        }
    }
}

data class SegmentedToggleOption(
    val key: String,
    val label: String,
    val testTag: String? = null,
    val dotColor: Color? = null
)

@Composable
fun SlidingSegmentedToggle(
    options: List<SegmentedToggleOption>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    itemWidth: androidx.compose.ui.unit.Dp = 64.dp,
    height: androidx.compose.ui.unit.Dp = 34.dp
) {
    if (options.isEmpty()) return
    val haptic = LocalHapticFeedback.current
    val safeIndex = selectedIndex.coerceIn(0, options.lastIndex)
    val thumbOffset by animateDpAsState(
        targetValue = itemWidth * safeIndex,
        animationSpec = spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow),
        label = "segmentedThumbOffset"
    )
    val totalWidth = itemWidth * options.size + 6.dp
    Box(
        modifier = modifier
            .width(totalWidth)
            .height(height)
            .clip(CircleShape)
            .background(MiuixTheme.colorScheme.surfaceContainerHighest)
            .padding(3.dp)
    ) {
        Box(
            modifier = Modifier
                .offset(x = thumbOffset)
                .width(itemWidth)
                .fillMaxHeight()
                .clip(CircleShape)
                .background(MiuixTheme.colorScheme.surface)
        )
        Row(modifier = Modifier.fillMaxSize()) {
            options.forEachIndexed { idx, option ->
                val isSelected = idx == safeIndex
                val textColor by animateColorAsState(
                    targetValue = if (isSelected) MiuixTheme.colorScheme.onSurface else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    animationSpec = tween(160),
                    label = "segmentedLabelColor"
                )
                val interactionSource = remember { MutableInteractionSource() }
                Box(
                    modifier = Modifier
                        .width(itemWidth)
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .then(if (option.testTag != null) Modifier.testTag(option.testTag) else Modifier)
                        .clickable(
                            interactionSource = interactionSource,
                            indication = null
                        ) {
                            if (idx != safeIndex) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelect(idx)
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = option.label,
                            style = MiuixTheme.textStyles.body2,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                            color = textColor,
                            maxLines = 1
                        )
                        option.dotColor?.let { dot ->
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(dot)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ChaoxingToolbarButton(
    chaoxing: ChaoxingUiState,
    onClick: () -> Unit
) {
    val dark = isSystemInDarkTheme()
    val warningColor = rememberHarmonizedSemantic(CampusSemanticColors.warning(dark))
    val connectedColor = rememberHarmonizedSemantic(CampusSemanticColors.onlineStudy(dark))
    IconButton(onClick = onClick, modifier = Modifier.testTag("chaoxingToolbarButton")) {
        when {
            chaoxing.isSyncing -> CircularProgressIndicator(
                size = 20.dp,
                strokeWidth = 2.dp
            )
            chaoxing.authExpired -> Icon(
                Icons.Default.CloudOff,
                contentDescription = "学习通登录已失效",
                tint = warningColor
            )
            chaoxing.isConnected -> Icon(
                Icons.Default.CloudDone,
                contentDescription = "学习通已连接",
                tint = connectedColor
            )
            else -> Icon(
                Icons.Default.CloudQueue,
                contentDescription = "连接学习通",
                tint = MiuixTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun ChaoxingStatusBanner(
    chaoxing: ChaoxingUiState,
    onClick: () -> Unit
) {
    val bannerText = when {
        chaoxing.authExpired -> "学习通登录态已失效，点击重新登录"
        !chaoxing.error.isNullOrBlank() -> "学习通同步提示：${chaoxing.error}"
        else -> null
    } ?: return

    val dark = isSystemInDarkTheme()
    val isExpired = chaoxing.authExpired
    val bannerTint = rememberHarmonizedSemantic(
        if (isExpired) CampusSemanticColors.warning(dark) else CampusSemanticColors.onlineStudy(dark)
    )
    ContentCard(
        onClick = onClick,
        tint = bannerTint,
        cornerRadius = 16.dp,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 4.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                if (isExpired) Icons.Default.Warning else Icons.Default.Info,
                contentDescription = null,
                tint = bannerTint,
                modifier = Modifier.size(18.dp)
            )
            Text(
                bannerText,
                modifier = Modifier.weight(1f),
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text("查看", style = MiuixTheme.textStyles.footnote1, fontWeight = FontWeight.SemiBold, color = bannerTint)
        }
    }
}

@Composable
private fun ScheduleDayModeContent(
    dataIndex: ScheduleDataIndex,
    courseColorIndices: Map<String, Int>,
    tableMonday: LocalDate?,
    nowMillis: Long,
    today: LocalDate,
    anchorMonday: LocalDate,
    selectedDate: LocalDate,
    onSelectDate: (LocalDate) -> Unit,
    pagerState: androidx.compose.foundation.pager.PagerState,
    listState: androidx.compose.foundation.lazy.LazyListState,
    programmaticScroll: Boolean,
    onProgrammaticScrollChange: (Boolean) -> Unit,
    onJumpToDate: (LocalDate) -> Unit,
    pendingToggleIds: List<String>,
    isRefreshing: Boolean,
    canRefresh: Boolean,
    onRefresh: () -> Unit,
    onCourse: (CourseBlock) -> Unit,
    onToggleCheck: (ScheduleItem) -> Unit,
    onEditItem: (ScheduleItem?, ScheduleItemKind, LocalDate) -> Unit,
    onPostpone: (String) -> Unit,
    onDelete: (String) -> Unit
) {
    LaunchedEffect(dataIndex.activeDays) {
        dataIndex.targetRowIndex(selectedDate)?.let { idx ->
            onProgrammaticScrollChange(true)
            listState.scrollToItem(idx)
            onProgrammaticScrollChange(false)
        }
    }

    LaunchedEffect(listState.firstVisibleItemIndex, dataIndex.activeDays) {
        if (programmaticScroll) return@LaunchedEffect
        val day = dataIndex.activeDays.getOrNull(listState.firstVisibleItemIndex) ?: return@LaunchedEffect
        if (day != selectedDate) {
            onSelectDate(day)
            val weekDiff = Math.floorDiv(ChronoUnit.DAYS.between(anchorMonday, mondayOf(day)), 7).toInt()
            val targetPage = (WEEK_PAGER_CENTER + weekDiff).coerceIn(0, WEEK_PAGER_COUNT - 1)
            if (targetPage != pagerState.currentPage) {
                pagerState.animateScrollToPage(targetPage)
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
        ) { page ->
            val weekStart = anchorMonday.plusWeeks((page - WEEK_PAGER_CENTER).toLong())
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                for (offset in 0L..6L) {
                    val day = weekStart.plusDays(offset)
                    val isSelected = day == selectedDate
                    val isToday = day == today
                    val hasActivity = dataIndex.hasActivity(day)
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { onJumpToDate(day) }
                            .padding(vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            weekdayLabelFor(day.dayOfWeek.value),
                            style = MiuixTheme.textStyles.footnote2,
                            color = if (isToday) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantSummary
                        )
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        isSelected -> MiuixTheme.colorScheme.primary
                                        isToday -> MiuixTheme.colorScheme.tertiaryContainer
                                        else -> Color.Transparent
                                    }
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                day.dayOfMonth.toString(),
                                style = MiuixTheme.textStyles.body2,
                                fontWeight = if (isSelected || isToday) FontWeight.SemiBold else FontWeight.Normal,
                                color = when {
                                    isSelected -> MiuixTheme.colorScheme.onPrimary
                                    isToday -> MiuixTheme.colorScheme.onTertiaryContainer
                                    else -> MiuixTheme.colorScheme.onSurface
                                }
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(5.dp)
                                .clip(CircleShape)
                                .background(
                                    if (hasActivity) {
                                        if (isSelected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.primary.copy(alpha = 0.5f)
                                    } else Color.Transparent
                                )
                        )
                    }
                }
            }
        }

        HorizontalDivider(color = MiuixTheme.colorScheme.dividerLine.copy(alpha = 0.5f))

        AppPullToRefresh(
            isRefreshing = isRefreshing,
            onRefresh = { if (canRefresh) onRefresh() },
            modifier = Modifier.weight(1f).fillMaxWidth()
        ) {
            if (dataIndex.activeDays.isEmpty()) {
                Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    EmptyState("暂无日程安排", "点击右上角 + 添加日程、作业或考试。", Icons.AutoMirrored.Filled.EventNote)
                }
            } else {
                ResponsiveWidthBox(modifier = Modifier.fillMaxSize()) {
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(
                            start = 20.dp,
                            end = 20.dp,
                            top = 14.dp,
                            bottom = 14.dp + LocalMainBottomBarPadding.current
                        ),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                        modifier = Modifier.fillMaxSize().testTag("scheduleDayList")
                    ) {
                        items(dataIndex.activeDays, key = { it.toString() }) { day ->
                            val summary = remember(day, dataIndex) { dataIndex.daySchedule(day) }
                            val dayWeek = tableMonday?.let {
                                val w = Math.floorDiv(ChronoUnit.DAYS.between(it, day), 7).toInt() + 1
                                w.takeIf { wk -> wk in 1..30 }
                            }
                            ScheduleDayCard(
                                summary = summary,
                                courseColorIndices = courseColorIndices,
                                today = today,
                                weekNumber = dayWeek,
                                nowMillis = nowMillis,
                                periodSchedule = dataIndex.periodSchedule,
                                pendingToggleIds = pendingToggleIds,
                                onAddForDay = { onEditItem(null, ScheduleItemKind.EVENT, day) },
                                onCourse = onCourse,
                                onToggleCheck = onToggleCheck,
                                onEditItem = { item -> onEditItem(item, item.kind, day) },
                                onPostpone = onPostpone,
                                onDelete = onDelete
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ScheduleDayCard(
    summary: ScheduleDaySummary,
    courseColorIndices: Map<String, Int>,
    today: LocalDate,
    weekNumber: Int?,
    nowMillis: Long,
    periodSchedule: PeriodScheduleConfig,
    pendingToggleIds: List<String>,
    onAddForDay: () -> Unit,
    onCourse: (CourseBlock) -> Unit,
    onToggleCheck: (ScheduleItem) -> Unit,
    onEditItem: (ScheduleItem) -> Unit,
    onPostpone: (String) -> Unit,
    onDelete: (String) -> Unit
) {
    val dark = isSystemInDarkTheme()
    val examAccent = rememberHarmonizedSemantic(CampusSemanticColors.exam(dark))
    val relLabel = when (ChronoUnit.DAYS.between(today, summary.date)) {
        0L -> "今天"
        1L -> "明天"
        -1L -> "昨天"
        else -> null
    }
    val dateHeader = "${summary.date.monthValue}月${summary.date.dayOfMonth}日"
    val weekdayText = "周${weekdayLabelFor(summary.date.dayOfWeek.value)}"
    val fullDateHeader = "$dateHeader $weekdayText"

    ContentCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    if (relLabel != null) {
                        Text(
                            relLabel,
                            style = MiuixTheme.textStyles.title4,
                            fontWeight = FontWeight.Bold,
                            color = if (relLabel == "今天") MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface
                        )
                        Text(
                            fullDateHeader,
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            maxLines = 1,
                            modifier = Modifier.padding(bottom = 2.dp)
                        )
                    } else {
                        Text(
                            dateHeader,
                            style = MiuixTheme.textStyles.title4,
                            fontWeight = FontWeight.Bold,
                            color = MiuixTheme.colorScheme.onSurface
                        )
                        Text(
                            weekdayText,
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            maxLines = 1,
                            modifier = Modifier.padding(bottom = 2.dp)
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    weekNumber?.let {
                        Text("第 $it 周", style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    }
                    Surface(
                        onClick = onAddForDay,
                        shape = CircleShape,
                        color = MiuixTheme.colorScheme.primary.copy(alpha = 0.12f),
                        modifier = Modifier.size(28.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Default.Add,
                                "在该日添加日程",
                                tint = MiuixTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            if (summary.pinnedItems.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    summary.pinnedItems.forEach { item ->
                        ScheduleItemTimelineRow(
                            timeTop = if (item.isAllDay) "全天" else "待办",
                            timeBottom = null,
                            accent = scheduleKindAccent(item.kind),
                            item = item,
                            badgeText = null,
                            isActive = false,
                            isMuted = item.isEnded(nowMillis),
                            isOptimisticChecked = item.id in pendingToggleIds,
                            onClick = { onEditItem(item) },
                            onToggleCheck = { onToggleCheck(item) },
                            onPostpone = { onPostpone(item.id) },
                            onDelete = { onDelete(item.id) }
                        )
                    }
                }
                if (summary.timelineEntries.isNotEmpty()) {
                    HorizontalDivider(color = MiuixTheme.colorScheme.dividerLine.copy(alpha = 0.4f))
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                summary.timelineEntries.forEach { entry ->
                    when (entry) {
                        is ScheduleDayEntry.CourseEntry -> {
                            val range = Periods.range(entry.block, periodSchedule)
                            val startStr = range.substringBefore('–')
                            val endStr = range.substringAfter('–', "")
                            val isActive = nowMillis in entry.startMillis until entry.endMillis
                            val isMuted = nowMillis >= entry.endMillis
                            val courseColors = CoursePalette.colorFor(entry.block, courseColorIndices, dark)
                            TimelineBasicRow(
                                timeTop = startStr,
                                timeBottom = endStr.ifEmpty { null },
                                accent = courseColors.accent,
                                title = entry.block.name,
                                subtitle = buildAnnotatedString {
                                    append(listOf(entry.block.room, entry.block.teacher).filter { it.isNotBlank() }.joinToString(" · "))
                                },
                                pillText = if (isActive) "进行中" else null,
                                isActive = isActive,
                                isMuted = isMuted,
                                onClick = { onCourse(entry.block) }
                            )
                        }
                        is ScheduleDayEntry.OfficialExamEntry -> {
                            val fmt = DateTimeFormatter.ofPattern("HH:mm")
                            val startStr = Instant.ofEpochMilli(entry.startMillis).atZone(SchoolZone).format(fmt)
                            val endStr = Instant.ofEpochMilli(entry.endMillis).atZone(SchoolZone).format(fmt)
                            val isActive = nowMillis in entry.startMillis until entry.endMillis
                            val isMuted = nowMillis >= entry.endMillis
                            val loc = listOf(entry.exam.room, entry.exam.seat.takeIf { it.isNotBlank() }?.let { "座位 $it" }.orEmpty())
                                .filter { it.isNotBlank() }.joinToString(" · ")
                            TimelineBasicRow(
                                timeTop = startStr,
                                timeBottom = endStr,
                                accent = examAccent,
                                title = entry.exam.course.ifBlank { entry.exam.name },
                                subtitle = buildAnnotatedString {
                                    withStyle(SpanStyle(color = if (isMuted) MiuixTheme.colorScheme.onSurfaceVariantSummary else examAccent, fontWeight = FontWeight.Medium)) {
                                        append("考试")
                                    }
                                    if (loc.isNotBlank()) {
                                        append(" · $loc")
                                    }
                                },
                                pillText = if (isActive) "进行中" else null,
                                isActive = isActive,
                                isMuted = isMuted,
                                onClick = {}
                            )
                        }
                        is ScheduleDayEntry.ItemEntry -> {
                            val fmt = DateTimeFormatter.ofPattern("HH:mm")
                            val startStr = Instant.ofEpochMilli(entry.sortMillis).atZone(SchoolZone).format(fmt)
                            val endStr = entry.secondaryLabel ?: entry.endMillis?.takeIf { it > entry.sortMillis }?.let {
                                Instant.ofEpochMilli(it).atZone(SchoolZone).format(fmt)
                            }
                            val isActive = entry.endMillis != null && entry.endMillis > entry.sortMillis &&
                                nowMillis in entry.sortMillis until entry.endMillis && !entry.item.isCompleted
                            ScheduleItemTimelineRow(
                                timeTop = startStr,
                                timeBottom = endStr,
                                accent = scheduleKindAccent(entry.item.kind),
                                item = entry.item,
                                badgeText = if (isActive) "进行中" else null,
                                isActive = isActive,
                                isMuted = entry.item.isEnded(nowMillis),
                                isOptimisticChecked = entry.item.id in pendingToggleIds,
                                onClick = { onEditItem(entry.item) },
                                onToggleCheck = { onToggleCheck(entry.item) },
                                onPostpone = { onPostpone(entry.item.id) },
                                onDelete = { onDelete(entry.item.id) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TimelineBasicRow(
    timeTop: String,
    timeBottom: String?,
    accent: Color,
    title: String,
    subtitle: androidx.compose.ui.text.AnnotatedString,
    pillText: String?,
    isActive: Boolean,
    isMuted: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = if (isActive) accent.copy(alpha = 0.08f) else Color.Transparent,
        modifier = Modifier.fillMaxWidth().alpha(if (isMuted) 0.56f else 1f)
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(Modifier.width(48.dp), horizontalAlignment = Alignment.Start) {
                Text(
                    timeTop,
                    style = MiuixTheme.textStyles.body2,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    color = if (isMuted) MiuixTheme.colorScheme.onSurfaceVariantSummary else MiuixTheme.colorScheme.onSurface
                )
                timeBottom?.let {
                    Text(
                        it,
                        style = MiuixTheme.textStyles.footnote2,
                        maxLines = 1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                }
            }
            TimelineMarker(
                color = if (isActive) accent else accent.copy(alpha = 0.78f),
                modifier = Modifier.padding(top = 4.dp)
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        title,
                        style = MiuixTheme.textStyles.body2,
                        fontWeight = FontWeight.SemiBold,
                        color = MiuixTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    pillText?.let {
                        StatusPill(text = it, color = accent)
                    }
                }
                if (subtitle.text.isNotBlank()) {
                    Text(subtitle, style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

private fun filteredItemLocation(item: ScheduleItem): String? {
    val trimmed = item.location.trim()
    if (trimmed.isEmpty()) return null
    if (item.source == ScheduleItemSource.CHAOXING && trimmed == "学习通") return null
    return trimmed
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun ScheduleItemTimelineRow(
    timeTop: String,
    timeBottom: String?,
    accent: Color,
    item: ScheduleItem,
    badgeText: String?,
    isActive: Boolean,
    isMuted: Boolean,
    isOptimisticChecked: Boolean,
    onClick: () -> Unit,
    onToggleCheck: () -> Unit,
    onPostpone: () -> Unit,
    onDelete: () -> Unit
) {
    val dark = isSystemInDarkTheme()
    val awaitingColor = rememberHarmonizedSemantic(CampusSemanticColors.awaitingReview(dark))
    val onlineStudyColor = rememberHarmonizedSemantic(CampusSemanticColors.onlineStudy(dark))
    var menuOpen by remember { mutableStateOf(false) }
    val showChecked = item.isCompleted || isOptimisticChecked
    val mutedColor = MiuixTheme.colorScheme.onSurfaceVariantSummary
    val isAwaitingReview = item.remoteStatusText == "待批阅"
    val extraMeta = listOfNotNull(
        item.courseName.takeIf { it.isNotBlank() && it != item.title },
        filteredItemLocation(item),
        if (item.kind == ScheduleItemKind.CUSTOM_EXAM && item.seat.isNotBlank()) "座位 ${item.seat}" else null,
        item.durationMinutes?.takeIf { it > 0 }?.let { "限时 $it 分钟" }
    )
    val metaLine = buildAnnotatedString {
        withStyle(SpanStyle(color = if (isMuted) mutedColor else accent, fontWeight = FontWeight.Medium)) {
            append(item.displayShortTypeLabel)
        }
        if (isAwaitingReview) {
            append(" · ")
            withStyle(SpanStyle(color = if (isMuted) mutedColor else awaitingColor, fontWeight = FontWeight.Medium)) {
                append("待批阅")
            }
        } else if (item.source == ScheduleItemSource.CHAOXING) {
            append(" · 学习通")
        }
        extraMeta.forEach { part ->
            append(" · $part")
        }
        item.remainingTaskLabel?.let { task ->
            append(" · ")
            withStyle(SpanStyle(color = if (isMuted) mutedColor else onlineStudyColor)) {
                append(task)
            }
        }
    }
    Box {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = if (isActive) accent.copy(alpha = 0.08f) else Color.Transparent,
            modifier = Modifier
                .fillMaxWidth()
                .alpha(if (isMuted || isOptimisticChecked) 0.56f else 1f)
                .clip(RoundedCornerShape(12.dp))
                .combinedClickable(onClick = onClick, onLongClick = { menuOpen = true })
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Column(Modifier.width(48.dp), horizontalAlignment = Alignment.Start) {
                    Text(
                        timeTop,
                        style = MiuixTheme.textStyles.body2,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        color = if (isMuted) mutedColor else MiuixTheme.colorScheme.onSurface
                    )
                    timeBottom?.let {
                        Text(
                            it,
                            style = MiuixTheme.textStyles.footnote2,
                            maxLines = 1,
                            color = mutedColor
                        )
                    }
                }
                TimelineMarker(
                    color = if (isActive) accent else accent.copy(alpha = 0.78f),
                    modifier = Modifier.padding(top = 4.dp)
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            item.title,
                            style = MiuixTheme.textStyles.body2,
                            fontWeight = FontWeight.SemiBold,
                            color = MiuixTheme.colorScheme.onSurface,
                            textDecoration = if (showChecked) TextDecoration.LineThrough else TextDecoration.None,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        badgeText?.let {
                            StatusPill(text = it, color = accent)
                        }
                    }
                    Text(metaLine, style = MiuixTheme.textStyles.footnote1, color = mutedColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (item.kind.supportsCompletion) {
                    DeadlineCheckCircle(
                        checked = showChecked,
                        accent = accent,
                        uncheckedTint = accent.copy(alpha = 0.8f),
                        onToggle = onToggleCheck
                    )
                }
            }
        }
        ScheduleItemContextMenu(
            expanded = menuOpen,
            item = item,
            onDismiss = { menuOpen = false },
            onToggleCheck = { menuOpen = false; onToggleCheck() },
            onPostpone = { menuOpen = false; onPostpone() },
            onEdit = { menuOpen = false; onClick() },
            onDelete = { menuOpen = false; onDelete() }
        )
    }
}

@Composable
private fun ScheduleItemContextMenu(
    expanded: Boolean,
    item: ScheduleItem,
    onDismiss: () -> Unit,
    onToggleCheck: () -> Unit,
    onPostpone: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    AppDropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        if (item.kind.supportsCompletion) {
            AppDropdownMenuItem(
                text = if (item.isCompleted) "标记为未完成" else "标记为已完成",
                onClick = onToggleCheck
            )
        }
        if (item.kind.isDeadlineBased && !item.isCompleted) {
            AppDropdownMenuItem(
                text = "截止时间推迟 1 天",
                onClick = onPostpone
            )
        }
        AppDropdownMenuItem(text = "编辑", onClick = onEdit)
        AppDropdownMenuItem(
            text = "删除",
            textColor = MiuixTheme.colorScheme.error,
            onClick = onDelete
        )
    }
}

@Composable
private fun ScheduleDeadlineBoardContent(
    items: List<ScheduleItem>,
    nowMillis: Long,
    demo: Boolean,
    chaoxing: ChaoxingUiState,
    pendingToggleIds: List<String>,
    isRefreshing: Boolean,
    canRefresh: Boolean,
    onRefresh: () -> Unit,
    onToggleCheck: (ScheduleItem) -> Unit,
    onEditItem: (ScheduleItem?) -> Unit,
    onAddDdl: () -> Unit,
    onPostpone: (String) -> Unit,
    onDelete: (String) -> Unit,
    onOpenChaoxingSync: () -> Unit
) {
    var filter by rememberSaveable { mutableStateOf<ScheduleItemKind?>(null) }
    var showCompleted by rememberSaveable { mutableStateOf(false) }

    val buckets = remember(items, filter, nowMillis) {
        ScheduleAggregator.deadlineBuckets(items, filter = filter, nowMillis = nowMillis)
    }
    val completed = remember(items, filter) {
        ScheduleAggregator.completedDeadlines(items, filter = filter)
    }
    val filterOptions = listOf<ScheduleItemKind?>(
        null,
        ScheduleItemKind.HOMEWORK,
        ScheduleItemKind.ONLINE_EXAM,
        ScheduleItemKind.ONLINE_STUDY
    )

    val dark = isSystemInDarkTheme()
    Column(Modifier.fillMaxSize()) {
        LazyRow(
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            items(filterOptions, key = { it?.name ?: "ALL" }) { option ->
                val count = remember(items, option) {
                    items.count {
                        val n = it.normalized()
                        n.kind.isDeadlineBased && !n.isCompleted && (option == null || n.kind == option)
                    }
                }
                val pillTint = if (option == null) MiuixTheme.colorScheme.primary else scheduleKindAccent(option)
                SemanticFilterPill(
                    label = option?.label ?: "全部",
                    selected = filter == option,
                    tint = pillTint,
                    harmonize = option == null,
                    count = count.takeIf { it > 0 },
                    leadingIcon = option?.let { scheduleKindIcon(it) },
                    onClick = { filter = option }
                )
            }
        }

        AppPullToRefresh(
            isRefreshing = isRefreshing,
            onRefresh = { if (canRefresh) onRefresh() },
            modifier = Modifier.weight(1f).fillMaxWidth()
        ) {
            if (buckets.isEmpty() && completed.isEmpty()) {
                Box(Modifier.fillMaxSize().padding(20.dp), contentAlignment = Alignment.Center) {
                    EmptyState(
                        title = "暂无待办",
                        detail = "记录作业、线上考试与线上学习任务，不再错过截止时间。",
                        icon = Icons.Default.Checklist,
                        tint = CampusSemanticColors.deadline(dark),
                        primaryActionLabel = "添加待办",
                        onPrimaryAction = onAddDdl,
                        secondaryActionLabel = if (!demo && !chaoxing.isConnected) "连接学习通同步" else null,
                        onSecondaryAction = onOpenChaoxingSync
                    )
                }
            } else {
                ResponsiveWidthBox(modifier = Modifier.fillMaxSize()) {
                    LazyColumn(
                        contentPadding = PaddingValues(
                            start = 20.dp,
                            end = 20.dp,
                            top = 12.dp,
                            bottom = 12.dp + LocalMainBottomBarPadding.current
                        ),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        modifier = Modifier.fillMaxSize().testTag("ddlBoardList")
                    ) {
                        buckets.forEach { bucket ->
                            item(key = "bucket:${bucket.urgency.name}") {
                                Box(Modifier.animateItem()) {
                                    GroupedSection(title = "${bucket.urgency.title} · ${bucket.items.size}") {
                                    bucket.items.forEach { ddlItem ->
                                        item { shape ->
                                            DdlBoardRow(
                                                item = ddlItem,
                                                shape = shape,
                                                nowMillis = nowMillis,
                                                isOptimisticChecked = ddlItem.id in pendingToggleIds,
                                                onClick = { onEditItem(ddlItem) },
                                                onToggleCheck = { onToggleCheck(ddlItem) },
                                                onPostpone = { onPostpone(ddlItem.id) },
                                                onDelete = { onDelete(ddlItem.id) }
                                            )
                                        }
                                    }
                                    }
                                }
                            }
                        }

                        if (completed.isNotEmpty()) {
                            item(key = "completed_header") {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.animateItem()) {
                                    ContentCard(
                                        onClick = { showCompleted = !showCompleted },
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text("已完成（${completed.size}）", style = MiuixTheme.textStyles.subtitle, fontWeight = FontWeight.SemiBold, color = MiuixTheme.colorScheme.onSurface)
                                            ExpressiveChevron(expanded = showCompleted)
                                        }
                                    }
                                    ExpressiveExpandVisibility(visible = showCompleted) {
                                        GroupedSection {
                                            completed.forEach { doneItem ->
                                                item { shape ->
                                                    DdlBoardRow(
                                                        item = doneItem,
                                                        shape = shape,
                                                        nowMillis = nowMillis,
                                                        isOptimisticChecked = false,
                                                        onClick = { onEditItem(doneItem) },
                                                        onToggleCheck = { onToggleCheck(doneItem) },
                                                        onPostpone = { onPostpone(doneItem.id) },
                                                        onDelete = { onDelete(doneItem.id) }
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
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun DdlBoardRow(
    item: ScheduleItem,
    shape: androidx.compose.ui.graphics.Shape,
    nowMillis: Long,
    isOptimisticChecked: Boolean,
    onClick: () -> Unit,
    onToggleCheck: () -> Unit,
    onPostpone: () -> Unit,
    onDelete: () -> Unit
) {
    val dark = isSystemInDarkTheme()
    val awaitingColor = rememberHarmonizedSemantic(CampusSemanticColors.awaitingReview(dark))
    val onlineStudyColor = rememberHarmonizedSemantic(CampusSemanticColors.onlineStudy(dark))
    var menuOpen by remember { mutableStateOf(false) }
    val showChecked = item.isCompleted || isOptimisticChecked
    val accent = scheduleKindAccent(item.kind)
    val countdown = formatDdlCountdownBadge(item.resolvedDeadlineMillis, nowMillis, dark)

    Box {
        Surface(
            shape = shape,
            color = MiuixTheme.colorScheme.surfaceContainer,
            modifier = Modifier
                .fillMaxWidth()
                .alpha(if (showChecked) 0.6f else 1f)
                .clip(shape)
                .combinedClickable(onClick = onClick, onLongClick = { menuOpen = true })
        ) {
            Row(
                Modifier.fillMaxWidth().padding(start = 10.dp, end = 16.dp, top = 12.dp, bottom = 12.dp),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                DeadlineCheckCircle(
                    checked = showChecked,
                    accent = accent,
                    uncheckedTint = accent.copy(alpha = 0.8f),
                    onToggle = onToggleCheck
                )
                Column(Modifier.weight(1f).padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            item.title,
                            style = MiuixTheme.textStyles.body1,
                            fontWeight = FontWeight.Medium,
                            color = MiuixTheme.colorScheme.onSurface,
                            textDecoration = if (showChecked) TextDecoration.LineThrough else TextDecoration.None,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (!showChecked && item.resolvedDeadlineMillis != null) {
                            val badgeColor = countdown.second?.let { rememberHarmonizedSemantic(it) } ?: MiuixTheme.colorScheme.onSurfaceVariantSummary
                            StatusPill(text = countdown.first, color = badgeColor)
                        }
                    }
                    val mutedColor = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    val isAwaitingReview = item.remoteStatusText == "待批阅"
                    val meta = buildAnnotatedString {
                        withStyle(SpanStyle(color = if (showChecked) mutedColor else accent, fontWeight = FontWeight.Medium)) {
                            append(item.displayShortTypeLabel)
                        }
                        if (isAwaitingReview) {
                            append(" · ")
                            withStyle(SpanStyle(color = if (showChecked) mutedColor else awaitingColor, fontWeight = FontWeight.Medium)) {
                                append("待批阅")
                            }
                        } else if (item.source == ScheduleItemSource.CHAOXING) {
                            append(" · 学习通")
                        }
                        item.courseName.takeIf { it.isNotBlank() && it != item.title }?.let { append(" · $it") }
                        item.remainingTaskLabel?.let { task ->
                            append(" · ")
                            withStyle(SpanStyle(color = if (showChecked) mutedColor else onlineStudyColor)) {
                                append(task)
                            }
                        }
                    }
                    Text(meta, style = MiuixTheme.textStyles.footnote1, color = mutedColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val deadlineText = item.resolvedDeadlineMillis?.let { ddl ->
                        val dateText = Instant.ofEpochMilli(ddl).atZone(SchoolZone)
                            .format(DateTimeFormatter.ofPattern("M/d HH:mm"))
                        "$dateText 截止"
                    } ?: "未设截止时间"
                    Text(deadlineText, style = MiuixTheme.textStyles.footnote1, color = mutedColor)
                }
            }
        }
        ScheduleItemContextMenu(
            expanded = menuOpen,
            item = item,
            onDismiss = { menuOpen = false },
            onToggleCheck = { menuOpen = false; onToggleCheck() },
            onPostpone = { menuOpen = false; onPostpone() },
            onEdit = { menuOpen = false; onClick() },
            onDelete = { menuOpen = false; onDelete() }
        )
    }
}

private fun formatDdlCountdownBadge(ddlMillis: Long?, nowMillis: Long, dark: Boolean): Pair<String, Color?> {
    if (ddlMillis == null) return "未设截止时间" to null
    val overdue = CampusSemanticColors.overdue(dark)
    val deadline = CampusSemanticColors.deadline(dark)
    val diffSec = (ddlMillis - nowMillis) / 1000L
    if (diffSec < 0L) {
        val overSec = -diffSec
        val text = if (overSec >= 86_400L) "已逾期 ${overSec / 86_400L} 天"
        else "已逾期 ${maxOf(1L, overSec / 3_600L)} 小时"
        return text to overdue
    }
    if (diffSec < 3_600L) {
        return "还剩 ${maxOf(1L, diffSec / 60L)} 分钟" to deadline
    }
    if (diffSec < 86_400L) {
        return "还剩 ${maxOf(1L, diffSec / 3_600L)} 小时" to deadline
    }
    val days = diffSec / 86_400L
    return if (days == 1L) "明天截止" to deadline
    else "还剩 $days 天" to if (days <= 3L) deadline else null
}
