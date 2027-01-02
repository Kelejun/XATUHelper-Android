package com.xatune.app.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.ui.draw.scale
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Assignment
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.automirrored.filled.Notes
import androidx.compose.material.icons.filled.*
import androidx.compose.runtime.*
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.xatune.app.model.*
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlin.math.abs

@Composable
fun scheduleKindAccent(kind: ScheduleItemKind): Color {
    val dark = isSystemInDarkTheme()
    val base = when (kind) {
        ScheduleItemKind.EVENT -> CampusSemanticColors.course(dark)
        ScheduleItemKind.HOMEWORK -> CampusSemanticColors.deadline(dark)
        ScheduleItemKind.CUSTOM_EXAM, ScheduleItemKind.ONLINE_EXAM -> CampusSemanticColors.exam(dark)
        ScheduleItemKind.ONLINE_STUDY -> CampusSemanticColors.onlineStudy(dark)
    }
    return rememberHarmonizedSemantic(base)
}

@Composable
fun DeadlineCheckCircle(
    checked: Boolean,
    accent: Color = MiuixTheme.colorScheme.primary,
    uncheckedTint: Color = accent.copy(alpha = 0.72f),
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    contentDescription: String = if (checked) "标记为未完成" else "标记为已完成"
) {
    val bgColor by animateColorAsState(
        targetValue = if (checked) accent else Color.Transparent,
        animationSpec = tween(180),
        label = "checkCircleBg"
    )
    val borderColor by animateColorAsState(
        targetValue = if (checked) accent else uncheckedTint,
        animationSpec = tween(180),
        label = "checkCircleBorder"
    )
    val scale by animateFloatAsState(
        targetValue = if (checked) 1.0f else 0.94f,
        animationSpec = spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessMedium),
        label = "checkCircleScale"
    )
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    Box(
        modifier = modifier
            .size(36.dp)
            .clip(CircleShape)
            .clickable(role = Role.Checkbox) {
                haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                onToggle()
            },
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = CircleShape,
            color = bgColor,
            border = BorderStroke(1.8.dp, borderColor),
            modifier = Modifier
                .size(24.dp)
                .scale(scale)
        ) {
            androidx.compose.animation.AnimatedVisibility(
                visible = checked,
                enter = androidx.compose.animation.scaleIn(spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMedium)) + fadeIn(tween(120)),
                exit = androidx.compose.animation.scaleOut(tween(100)) + fadeOut(tween(100))
            ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                    Icon(
                        Icons.Default.Check,
                        contentDescription = contentDescription,
                        tint = accent.contrastOnColor(),
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
        }
    }
}

internal fun scheduleKindIcon(kind: ScheduleItemKind): ImageVector = when (kind) {
    ScheduleItemKind.EVENT -> Icons.Default.Event
    ScheduleItemKind.HOMEWORK -> Icons.AutoMirrored.Filled.Assignment
    ScheduleItemKind.CUSTOM_EXAM, ScheduleItemKind.ONLINE_EXAM -> Icons.Default.Quiz
    ScheduleItemKind.ONLINE_STUDY -> Icons.Default.PlayCircleOutline
}

fun formatScheduleDateTime(millis: Long, allDay: Boolean = false): String {
    val z = Instant.ofEpochMilli(millis).atZone(SchoolZone)
    return if (allDay) {
        z.format(DateTimeFormatter.ofPattern("yyyy-MM-dd"))
    } else {
        z.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
    }
}

private fun defaultStartMillis(initialDate: LocalDate, nowMillis: Long): Long {
    val today = Instant.ofEpochMilli(nowMillis).atZone(SchoolZone).toLocalDate()
    return if (initialDate == today) {
        val nowTime = Instant.ofEpochMilli(nowMillis).atZone(SchoolZone).toLocalTime()
        val nextHour = (nowTime.hour + 1).coerceAtMost(22)
        initialDate.atTime(nextHour, 0).atZone(SchoolZone).toInstant().toEpochMilli()
    } else {
        initialDate.atTime(9, 0).atZone(SchoolZone).toInstant().toEpochMilli()
    }
}

private fun defaultDeadlineMillis(initialDate: LocalDate): Long =
    initialDate.atTime(23, 59).atZone(SchoolZone).toInstant().toEpochMilli()

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ScheduleItemEditorSheet(
    editingItem: ScheduleItem? = null,
    initialKind: ScheduleItemKind = ScheduleItemKind.EVENT,
    initialDate: LocalDate = schoolToday(),
    initialCourseName: String = "",
    allowedKinds: List<ScheduleItemKind> = ScheduleItemKind.entries,
    suggestedCourses: List<String> = emptyList(),
    chaoxingCourses: List<ChaoxingCourseProgress> = emptyList(),
    onRequestChaoxingTaskRefresh: (() -> Unit)? = null,
    onToggleComplete: ((String) -> Unit)? = null,
    onPostpone: ((String) -> Unit)? = null,
    onSave: (ScheduleItem) -> Unit,
    onDelete: ((String) -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val nowMillis = remember { System.currentTimeMillis() }
    val normalizedEditing = remember(editingItem) { editingItem?.normalized() }
    var isEditing by remember(normalizedEditing?.id) { mutableStateOf(normalizedEditing == null) }
    val resolvedInitialKind = remember(normalizedEditing, initialKind, allowedKinds) {
        val candidate = normalizedEditing?.kind ?: initialKind
        if (candidate in allowedKinds) candidate else allowedKinds.firstOrNull() ?: ScheduleItemKind.EVENT
    }
    val orderedKindOptions = remember(allowedKinds, resolvedInitialKind) {
        listOf(resolvedInitialKind) + allowedKinds.filter { it != resolvedInitialKind }
    }

    var kind by remember { mutableStateOf(resolvedInitialKind) }
    var title by remember { mutableStateOf(normalizedEditing?.title.orEmpty()) }
    var courseName by remember { mutableStateOf(normalizedEditing?.courseName?.ifBlank { initialCourseName } ?: initialCourseName) }
    var isAllDay by remember { mutableStateOf(normalizedEditing?.isAllDay ?: false) }

    val initialStart = remember(normalizedEditing, initialDate) {
        normalizedEditing?.startMillis ?: defaultStartMillis(initialDate, nowMillis)
    }
    var startMillis by remember { mutableLongStateOf(initialStart) }
    var endMillis by remember {
        mutableLongStateOf(
            normalizedEditing?.endMillis
                ?: if (resolvedInitialKind == ScheduleItemKind.CUSTOM_EXAM) initialStart + 2 * 3_600_000L
                else initialStart + 3_600_000L
        )
    }
    var hasOpenTime by remember {
        mutableStateOf(normalizedEditing?.kind == ScheduleItemKind.ONLINE_EXAM && normalizedEditing.startMillis != null)
    }

    val initialResolvedDeadline = remember(normalizedEditing) { normalizedEditing?.resolvedDeadlineMillis }
    var hasDeadline by remember {
        mutableStateOf(
            if (normalizedEditing != null) initialResolvedDeadline != null
            else resolvedInitialKind.isDeadlineBased
        )
    }
    var deadlineMillis by remember {
        mutableLongStateOf(initialResolvedDeadline ?: defaultDeadlineMillis(initialDate))
    }
    var resetManualDeadline by remember { mutableStateOf(false) }

    var location by remember { mutableStateOf(normalizedEditing?.location.orEmpty()) }
    var seat by remember { mutableStateOf(normalizedEditing?.seat.orEmpty()) }
    var hasDuration by remember { mutableStateOf((normalizedEditing?.durationMinutes ?: 0) > 0) }
    var durationMinutes by remember { mutableIntStateOf(normalizedEditing?.durationMinutes?.takeIf { it > 0 } ?: 90) }
    var hasTaskCount by remember {
        mutableStateOf(
            if (normalizedEditing != null) normalizedEditing.remainingTaskCount != null
            else resolvedInitialKind == ScheduleItemKind.ONLINE_STUDY
        )
    }
    var remainingTaskCount by remember { mutableIntStateOf(normalizedEditing?.remainingTaskCount ?: 3) }
    var note by remember { mutableStateOf(normalizedEditing?.note.orEmpty()) }

    var showCoursePicker by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showChapters by remember { mutableStateOf(false) }
    var pickingTarget by remember { mutableStateOf<String?>(null) }
    var pickingDateMillis by remember { mutableLongStateOf(nowMillis) }

    val matchingChaoxingCourse = remember(normalizedEditing, chaoxingCourses) {
        val extId = normalizedEditing?.externalId
        if (normalizedEditing?.source == ScheduleItemSource.CHAOXING && extId != null && extId.startsWith("course:")) {
            val idPart = extId.removePrefix("course:")
            chaoxingCourses.firstOrNull { it.id == idPart }
        } else null
    }

    val rankedCourses = remember(suggestedCourses, courseName, title) {
        ScheduleCourseMatcher.ranked(suggestedCourses, courseName, title)
    }

    val canSave = title.trim().isNotEmpty() || (kind == ScheduleItemKind.ONLINE_STUDY && courseName.trim().isNotEmpty())

    fun syncFormFromItem(item: ScheduleItem) {
        kind = if (item.kind in allowedKinds) item.kind else allowedKinds.firstOrNull() ?: ScheduleItemKind.EVENT
        title = item.title
        courseName = item.courseName.ifBlank { initialCourseName }
        isAllDay = item.isAllDay
        val s = item.startMillis ?: defaultStartMillis(initialDate, nowMillis)
        startMillis = s
        endMillis = item.endMillis ?: if (kind == ScheduleItemKind.CUSTOM_EXAM) s + 2 * 3_600_000L else s + 3_600_000L
        hasOpenTime = item.kind == ScheduleItemKind.ONLINE_EXAM && item.startMillis != null
        val resolvedDdl = item.resolvedDeadlineMillis
        hasDeadline = resolvedDdl != null
        deadlineMillis = resolvedDdl ?: defaultDeadlineMillis(initialDate)
        resetManualDeadline = false
        location = item.location
        seat = item.seat
        hasDuration = (item.durationMinutes ?: 0) > 0
        durationMinutes = item.durationMinutes?.takeIf { it > 0 } ?: 90
        hasTaskCount = item.remainingTaskCount != null
        remainingTaskCount = item.remainingTaskCount ?: 3
        note = item.note
    }

    val sheetTitle = when {
        normalizedEditing == null -> "新建${kind.shortLabel}"
        !isEditing -> "${normalizedEditing.displayShortTypeLabel}详情"
        else -> "编辑${kind.shortLabel}"
    }

    KeyboardAwareBottomSheet(
        title = sheetTitle,
        onDismissRequest = onDismiss,
        skipPartiallyExpanded = normalizedEditing == null || isEditing,
        expandTrigger = isEditing,
        sheetTestTag = "scheduleEditorSheet",
        headerActions = { scope ->
            if (normalizedEditing != null && !isEditing) {
                IconButton(
                    onClick = {
                        syncFormFromItem(normalizedEditing)
                        isEditing = true
                    },
                    modifier = Modifier.testTag("scheduleEditorEdit")
                ) {
                    Icon(Icons.Default.Edit, "编辑", tint = MiuixTheme.colorScheme.onSurface)
                }
            } else {
                if (normalizedEditing != null && isEditing) {
                    AppCloseIconButton(
                        onClick = {
                            scope.hideKeyboard()
                            isEditing = false
                        },
                        contentDescription = "取消"
                    )
                }
                AppConfirmIconButton(
                    enabled = canSave,
                    contentDescription = "保存",
                    onClick = {
                        scope.hideKeyboard()
                        val now = System.currentTimeMillis()
                        val effectiveTitle = title.trim().ifEmpty { courseName.trim() }
                        val isDeadlineKind = kind.isDeadlineBased
                        val finalStart: Long? = when {
                            kind == ScheduleItemKind.EVENT -> startMillis
                            kind == ScheduleItemKind.CUSTOM_EXAM -> startMillis
                            kind == ScheduleItemKind.ONLINE_EXAM && hasOpenTime -> startMillis
                            else -> null
                        }
                        val finalEnd: Long? = when {
                            kind == ScheduleItemKind.EVENT -> maxOf(startMillis, endMillis)
                            kind == ScheduleItemKind.CUSTOM_EXAM -> maxOf(startMillis, endMillis)
                            else -> null
                        }

                        val finalDeadline: Long?
                        val finalAnchor: Long?
                        val finalRemaining: Double?
                        val finalManualDeadline: Boolean
                        var needsChaoxingTaskRefresh = false

                        if (!isDeadlineKind) {
                            finalDeadline = null
                            finalAnchor = null
                            finalRemaining = null
                            finalManualDeadline = false
                        } else if (resetManualDeadline) {
                            val syncedDeadline = normalizedEditing?.syncedChaoxingDeadlineMillis
                            if (kind == ScheduleItemKind.ONLINE_STUDY) {
                                finalDeadline = null
                                finalAnchor = null
                                finalRemaining = null
                                finalManualDeadline = false
                            } else if (syncedDeadline != null) {
                                finalDeadline = syncedDeadline
                                finalAnchor = normalizedEditing.deadlineAnchorMillis
                                finalRemaining = normalizedEditing.remainingSecondsAtSync
                                finalManualDeadline = false
                            } else {
                                finalDeadline = if (hasDeadline) deadlineMillis else null
                                finalAnchor = null
                                finalRemaining = null
                                finalManualDeadline = false
                                needsChaoxingTaskRefresh = normalizedEditing?.source == ScheduleItemSource.CHAOXING
                            }
                        } else if (!hasDeadline) {
                            finalDeadline = null
                            finalAnchor = normalizedEditing?.deadlineAnchorMillis
                            finalRemaining = normalizedEditing?.remainingSecondsAtSync
                            finalManualDeadline = (normalizedEditing?.manualDeadline == true) || (initialResolvedDeadline != null)
                        } else {
                            val changed = initialResolvedDeadline == null || abs(deadlineMillis - initialResolvedDeadline) >= 1_000L
                            finalDeadline = deadlineMillis
                            finalAnchor = normalizedEditing?.deadlineAnchorMillis
                            finalRemaining = normalizedEditing?.remainingSecondsAtSync
                            finalManualDeadline = if (normalizedEditing?.source == ScheduleItemSource.CHAOXING && changed) {
                                true
                            } else {
                                normalizedEditing?.manualDeadline == true
                            }
                        }

                        val item = ScheduleItem(
                            id = normalizedEditing?.id ?: java.util.UUID.randomUUID().toString(),
                            kind = kind,
                            title = effectiveTitle,
                            courseName = if (isDeadlineKind) courseName.trim() else "",
                            startMillis = finalStart,
                            endMillis = finalEnd,
                            deadlineMillis = finalDeadline,
                            deadlineAnchorMillis = finalAnchor,
                            remainingSecondsAtSync = finalRemaining,
                            remoteStatusText = normalizedEditing?.remoteStatusText,
                            isAllDay = if (kind == ScheduleItemKind.EVENT) isAllDay else false,
                            location = location.trim(),
                            seat = if (kind == ScheduleItemKind.CUSTOM_EXAM) seat.trim() else "",
                            durationMinutes = if (kind == ScheduleItemKind.ONLINE_EXAM && hasDuration) durationMinutes else null,
                            remainingTaskCount = if (kind == ScheduleItemKind.ONLINE_STUDY && hasTaskCount) remainingTaskCount else null,
                            note = note.trim(),
                            isCompleted = if (kind.supportsCompletion) (normalizedEditing?.isCompleted ?: false) else false,
                            completedAtMillis = if (kind.supportsCompletion) normalizedEditing?.completedAtMillis else null,
                            manualCompleted = if (kind.supportsCompletion) (normalizedEditing?.manualCompleted ?: false) else false,
                            manualDeadline = finalManualDeadline,
                            source = normalizedEditing?.source ?: ScheduleItemSource.MANUAL,
                            externalId = normalizedEditing?.externalId,
                            sourceUrl = normalizedEditing?.sourceUrl,
                            createdAtMillis = normalizedEditing?.createdAtMillis ?: now,
                            updatedAtMillis = now
                        )
                        onSave(item)
                        if (needsChaoxingTaskRefresh) {
                            onRequestChaoxingTaskRefresh?.invoke()
                        }
                        if (normalizedEditing != null) {
                            isEditing = false
                        } else {
                            onDismiss()
                        }
                    },
                    modifier = Modifier.testTag("scheduleEditorSave")
                )
            }
        }
    ) { _ ->
        AnimatedContent(
            targetState = (normalizedEditing != null && !isEditing),
            transitionSpec = {
                val toEdit = !targetState
                val slideIn = slideInHorizontally(spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessMediumLow)) { w -> if (toEdit) w / 6 else -w / 6 }
                val slideOut = slideOutHorizontally(spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessMediumLow)) { w -> if (toEdit) -w / 6 else w / 6 }
                (slideIn + fadeIn(tween(180))) togetherWith (slideOut + fadeOut(tween(140)))
            },
            label = "scheduleSheetMode"
        ) { showDetail ->
            Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                if (showDetail && normalizedEditing != null) {
                    ScheduleItemDetailContent(
                        item = normalizedEditing,
                        nowMillis = nowMillis,
                        matchingChaoxingCourse = matchingChaoxingCourse,
                        showChapters = showChapters,
                        onToggleChapters = { showChapters = !showChapters },
                        onToggleComplete = onToggleComplete?.let { fn -> { fn(normalizedEditing.id) } },
                        onPostpone = onPostpone?.let { fn -> { fn(normalizedEditing.id) } },
                        onDelete = onDelete?.let { { showDeleteConfirm = true } }
                    )
                    return@Column
                }

        if (normalizedEditing?.source == ScheduleItemSource.CHAOXING) {
            val dark = isSystemInDarkTheme()
            val onlineAccent = rememberHarmonizedSemantic(CampusSemanticColors.onlineStudy(dark))
            ContentCard(
                tint = onlineAccent,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("数据来源：学习通自动同步", style = MiuixTheme.textStyles.body2, fontWeight = FontWeight.Medium, color = MiuixTheme.colorScheme.onSurface)
                    normalizedEditing.remoteStatusText?.takeIf { it.isNotBlank() }?.let { st ->
                        val stColor = if (st == "待批阅") rememberHarmonizedSemantic(CampusSemanticColors.awaitingReview(dark)) else onlineAccent
                        StatusPill(text = st, color = stColor)
                    }
                }
            }
        }

        ContentCard(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                CardHeader(
                    title = "基本信息",
                    icon = scheduleKindIcon(kind),
                    tint = scheduleKindAccent(kind)
                )
                if (orderedKindOptions.size > 1) {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        items(orderedKindOptions, key = { it.name }) { option ->
                            SemanticFilterPill(
                                label = option.label,
                                selected = kind == option,
                                tint = scheduleKindAccent(option),
                                harmonize = false,
                                leadingIcon = scheduleKindIcon(option),
                                onClick = {
                                    if (kind != option) {
                                        val oldWasExam = kind == ScheduleItemKind.CUSTOM_EXAM
                                        kind = option
                                        if (option == ScheduleItemKind.CUSTOM_EXAM && !oldWasExam && normalizedEditing == null) {
                                            endMillis = startMillis + 2 * 3_600_000L
                                        }
                                        if (option.isDeadlineBased && normalizedEditing == null && !hasDeadline) {
                                            hasDeadline = true
                                        }
                                        if (option == ScheduleItemKind.ONLINE_STUDY && normalizedEditing == null) {
                                            hasTaskCount = true
                                        }
                                    }
                                }
                            )
                        }
                    }
                }

                AppTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = if (kind == ScheduleItemKind.CUSTOM_EXAM || kind == ScheduleItemKind.ONLINE_EXAM) "考试名称" else "标题",
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("scheduleTitleInput")
                )

                if (kind.isDeadlineBased) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        AppTextField(
                            value = courseName,
                            onValueChange = { courseName = it },
                            label = "关联课程（可选）",
                            singleLine = true,
                            trailingIcon = {
                                if (rankedCourses.isNotEmpty()) {
                                    IconButton(onClick = { showCoursePicker = true }) {
                                        Icon(
                                            Icons.AutoMirrored.Filled.FormatListBulleted,
                                            "选择课程",
                                            tint = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                        )
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth().testTag("scheduleCourseInput")
                        )
                        if (rankedCourses.isNotEmpty()) {
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                items(rankedCourses.take(6), key = { it }) { candidate ->
                                    AppFilterChip(
                                        selected = courseName.trim().equals(candidate, ignoreCase = true),
                                        onClick = {
                                            courseName = if (courseName.trim().equals(candidate, ignoreCase = true)) "" else candidate
                                        },
                                        label = candidate
                                    )
                                }
                                item(key = "__all__") {
                                    AppFilterChip(
                                        selected = false,
                                        onClick = { showCoursePicker = true },
                                        label = "全部 (${rankedCourses.size})"
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        ContentCard(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                CardHeader(
                    title = "时间安排",
                    icon = Icons.Default.Schedule,
                    tint = scheduleKindAccent(kind)
                )
                when (kind) {
                    ScheduleItemKind.EVENT -> {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("全天", style = MiuixTheme.textStyles.body1, color = MiuixTheme.colorScheme.onSurface)
                            Switch(checked = isAllDay, onCheckedChange = { isAllDay = it })
                        }
                        HorizontalDivider(color = MiuixTheme.colorScheme.dividerLine)
                        DateTimePickerRow(
                            label = "开始时间",
                            value = formatScheduleDateTime(startMillis, isAllDay),
                            onClick = { pickingDateMillis = startMillis; pickingTarget = "start" }
                        )
                        DateTimePickerRow(
                            label = "结束时间",
                            value = formatScheduleDateTime(endMillis, isAllDay),
                            onClick = { pickingDateMillis = endMillis; pickingTarget = "end" }
                        )
                    }
                    ScheduleItemKind.CUSTOM_EXAM -> {
                        DateTimePickerRow(
                            label = "开考时间",
                            value = formatScheduleDateTime(startMillis, false),
                            onClick = { pickingDateMillis = startMillis; pickingTarget = "start" }
                        )
                        HorizontalDivider(color = MiuixTheme.colorScheme.dividerLine)
                        DateTimePickerRow(
                            label = "结束时间",
                            value = formatScheduleDateTime(endMillis, false),
                            onClick = { pickingDateMillis = endMillis; pickingTarget = "end" }
                        )
                    }
                    ScheduleItemKind.HOMEWORK, ScheduleItemKind.ONLINE_EXAM, ScheduleItemKind.ONLINE_STUDY -> {
                        if (kind == ScheduleItemKind.ONLINE_EXAM) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("填写开放时间", style = MiuixTheme.textStyles.body1, color = MiuixTheme.colorScheme.onSurface)
                                Switch(checked = hasOpenTime, onCheckedChange = { hasOpenTime = it })
                            }
                            if (hasOpenTime) {
                                DateTimePickerRow(
                                    label = "开放时间",
                                    value = formatScheduleDateTime(startMillis, false),
                                    onClick = { pickingDateMillis = startMillis; pickingTarget = "start" }
                                )
                            }
                            HorizontalDivider(color = MiuixTheme.colorScheme.dividerLine)
                        }

                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("设置截止时间", style = MiuixTheme.textStyles.body1, color = MiuixTheme.colorScheme.onSurface)
                            Switch(checked = hasDeadline, onCheckedChange = { hasDeadline = it; resetManualDeadline = false })
                        }
                        if (hasDeadline) {
                            DateTimePickerRow(
                                label = "截止时间",
                                value = formatScheduleDateTime(deadlineMillis, false),
                                onClick = { pickingDateMillis = deadlineMillis; pickingTarget = "deadline" }
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                val kindAccent = scheduleKindAccent(kind)
                                ScheduleAggregator.deadlinePresets(nowMillis).forEach { preset ->
                                    val isSelected = abs(deadlineMillis - preset.millis) < 60_000L
                                    Surface(
                                        onClick = {
                                            resetManualDeadline = false
                                            deadlineMillis = if (kind == ScheduleItemKind.ONLINE_EXAM && hasOpenTime && preset.millis < startMillis) {
                                                startMillis + 2 * 3_600_000L
                                            } else {
                                                preset.millis
                                            }
                                        },
                                        shape = RoundedCornerShape(999.dp),
                                        color = if (isSelected) kindAccent else MiuixTheme.colorScheme.surfaceContainerHighest
                                    ) {
                                        Text(
                                            preset.label,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                            style = MiuixTheme.textStyles.footnote1,
                                            color = if (isSelected) kindAccent.contrastOnColor() else MiuixTheme.colorScheme.onSurfaceVariantSummary
                                        )
                                    }
                                }
                            }
                        }

                        if (normalizedEditing?.source == ScheduleItemSource.CHAOXING &&
                            normalizedEditing.manualDeadline &&
                            !resetManualDeadline
                        ) {
                            AppTextActionButton(
                                onClick = {
                                    resetManualDeadline = true
                                    if (kind == ScheduleItemKind.ONLINE_STUDY) {
                                        hasDeadline = false
                                    } else {
                                        normalizedEditing.syncedChaoxingDeadlineMillis?.let { synced ->
                                            hasDeadline = true
                                            deadlineMillis = synced
                                        }
                                    }
                                },
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp)
                            ) {
                                Icon(Icons.Default.Restore, null, Modifier.size(16.dp), tint = MiuixTheme.colorScheme.primary)
                                Spacer(Modifier.width(6.dp))
                                Text("恢复学习通同步时间", color = MiuixTheme.colorScheme.primary)
                            }
                        }

                        if (kind == ScheduleItemKind.ONLINE_EXAM) {
                            HorizontalDivider(color = MiuixTheme.colorScheme.dividerLine)
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("设置答题限时", style = MiuixTheme.textStyles.body1, color = MiuixTheme.colorScheme.onSurface)
                                Switch(checked = hasDuration, onCheckedChange = { hasDuration = it })
                            }
                            if (hasDuration) {
                                StepperRow(
                                    label = "答题限时",
                                    valueText = "$durationMinutes 分钟",
                                    onDecrement = { durationMinutes = (durationMinutes - 10).coerceAtLeast(10) },
                                    onIncrement = { durationMinutes = (durationMinutes + 10).coerceAtMost(360) }
                                )
                            }
                        }

                        if (kind == ScheduleItemKind.ONLINE_STUDY) {
                            HorizontalDivider(color = MiuixTheme.colorScheme.dividerLine)
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("记录剩余任务点数", style = MiuixTheme.textStyles.body1, color = MiuixTheme.colorScheme.onSurface)
                                Switch(checked = hasTaskCount, onCheckedChange = { hasTaskCount = it })
                            }
                            if (hasTaskCount) {
                                StepperRow(
                                    label = "剩余任务点",
                                    valueText = "$remainingTaskCount 个",
                                    onDecrement = { remainingTaskCount = (remainingTaskCount - 1).coerceAtLeast(0) },
                                    onIncrement = { remainingTaskCount = (remainingTaskCount + 1).coerceAtMost(500) }
                                )
                            }
                        }
                    }
                }
            }
        }

        if (kind == ScheduleItemKind.EVENT || kind == ScheduleItemKind.CUSTOM_EXAM ||
            kind == ScheduleItemKind.ONLINE_EXAM || kind == ScheduleItemKind.ONLINE_STUDY
        ) {
            AppTextField(
                value = location,
                onValueChange = { location = it },
                label = when (kind) {
                    ScheduleItemKind.CUSTOM_EXAM -> "考场（可选）"
                    ScheduleItemKind.ONLINE_EXAM, ScheduleItemKind.ONLINE_STUDY -> "平台（可选）"
                    else -> "地点（可选）"
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }

        if (kind == ScheduleItemKind.CUSTOM_EXAM) {
            AppTextField(
                value = seat,
                onValueChange = { seat = it },
                label = "座位号（可选）",
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }

        if (matchingChaoxingCourse != null && matchingChaoxingCourse.pendingLeaves.isNotEmpty()) {
            val onlineAccent = rememberHarmonizedSemantic(CampusSemanticColors.onlineStudy(isSystemInDarkTheme()))
            ContentCard(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showChapters = !showChapters }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            "待完成章节明细 (${matchingChaoxingCourse.pendingLeaves.size} 节)",
                            style = MiuixTheme.textStyles.body2,
                            fontWeight = FontWeight.Medium,
                            color = MiuixTheme.colorScheme.onSurface
                        )
                        ExpressiveChevron(expanded = showChapters)
                    }
                    ExpressiveExpandVisibility(visible = showChapters) {
                        Column(
                            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            HorizontalDivider(color = MiuixTheme.colorScheme.dividerLine)
                            matchingChaoxingCourse.pendingLeaves.forEach { leaf ->
                                val label = listOf(leaf.chapterNumber, leaf.name).filter { it.isNotBlank() }.joinToString(" ").ifEmpty { "未命名章节" }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(label, modifier = Modifier.weight(1f).padding(end = 8.dp), style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurface)
                                    Text("${leaf.pendingCount} 个", style = MiuixTheme.textStyles.footnote2, fontWeight = FontWeight.SemiBold, color = onlineAccent)
                                }
                            }
                        }
                    }
                }
            }
        }

        AppTextField(
            value = note,
            onValueChange = { note = it },
            label = "备注（可选）",
            singleLine = false,
            minLines = 2,
            maxLines = 4,
            modifier = Modifier.fillMaxWidth()
        )
            }
        }
    }

    if (showCoursePicker) {
        ScheduleCoursePickerDialog(
            courses = rankedCourses,
            selected = courseName.trim(),
            onSelect = { chosen ->
                courseName = chosen
                showCoursePicker = false
            },
            onDismiss = { showCoursePicker = false }
        )
    }

    if (showDeleteConfirm && normalizedEditing != null && onDelete != null) {
        AppAlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = "删除${normalizedEditing.displayShortTypeLabel}",
            summary = "确定要删除「${normalizedEditing.title}」吗？",
            confirmText = "删除",
            confirmDestructive = true,
            onConfirm = {
                showDeleteConfirm = false
                onDelete(normalizedEditing.id)
                onDismiss()
            },
            dismissText = "取消"
        )
    }

    val target = pickingTarget
    if (target != null) {
        val currentZoned = Instant.ofEpochMilli(pickingDateMillis).atZone(SchoolZone)
        var stepTime by remember(target) { mutableStateOf(false) }

        if (!stepTime) {
            AppDatePickerDialog(
                initialDate = currentZoned.toLocalDate(),
                onDismissRequest = { pickingTarget = null },
                onConfirm = { pickedDate ->
                    if (kind == ScheduleItemKind.EVENT && isAllDay) {
                        val updatedMillis = pickedDate.atStartOfDay(SchoolZone).toInstant().toEpochMilli()
                        when (target) {
                            "start" -> {
                                startMillis = updatedMillis
                                if (endMillis < startMillis) endMillis = startMillis
                            }
                            "end" -> endMillis = maxOf(startMillis, updatedMillis)
                        }
                        pickingTarget = null
                    } else {
                        pickingDateMillis = pickedDate.atTime(currentZoned.toLocalTime()).atZone(SchoolZone).toInstant().toEpochMilli()
                        stepTime = true
                    }
                }
            )
        } else {
            AppTimePickerDialog(
                initialHour = currentZoned.hour,
                initialMinute = currentZoned.minute,
                onDismissRequest = { pickingTarget = null },
                onConfirm = { hour, minute ->
                    val pickedDate = Instant.ofEpochMilli(pickingDateMillis).atZone(SchoolZone).toLocalDate()
                    val updatedMillis = pickedDate.atTime(LocalTime.of(hour, minute))
                        .atZone(SchoolZone).toInstant().toEpochMilli()
                    when (target) {
                        "start" -> {
                            startMillis = updatedMillis
                            if (endMillis < startMillis) {
                                endMillis = startMillis + if (kind == ScheduleItemKind.CUSTOM_EXAM) 2 * 3_600_000L else 3_600_000L
                            }
                            if (kind == ScheduleItemKind.ONLINE_EXAM && hasDeadline && deadlineMillis < startMillis) {
                                deadlineMillis = startMillis + 2 * 3_600_000L
                            }
                        }
                        "end" -> endMillis = maxOf(startMillis, updatedMillis)
                        "deadline" -> {
                            resetManualDeadline = false
                            deadlineMillis = if (kind == ScheduleItemKind.ONLINE_EXAM && hasOpenTime && updatedMillis < startMillis) {
                                startMillis + 2 * 3_600_000L
                            } else {
                                updatedMillis
                            }
                        }
                    }
                    pickingTarget = null
                }
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ScheduleItemDetailContent(
    item: ScheduleItem,
    nowMillis: Long,
    matchingChaoxingCourse: ChaoxingCourseProgress?,
    showChapters: Boolean,
    onToggleChapters: () -> Unit,
    onToggleComplete: (() -> Unit)?,
    onPostpone: (() -> Unit)?,
    onDelete: (() -> Unit)?
) {
    val dark = isSystemInDarkTheme()
    val accent = scheduleKindAccent(item.kind)
    val onlineStudyTint = rememberHarmonizedSemantic(CampusSemanticColors.onlineStudy(dark))
    val awaitingTint = rememberHarmonizedSemantic(CampusSemanticColors.awaitingReview(dark))
    val successTint = rememberHarmonizedSemantic(CampusSemanticColors.success(dark))
    val overdueTint = rememberHarmonizedSemantic(CampusSemanticColors.overdue(dark))
    val deadlineTint = rememberHarmonizedSemantic(CampusSemanticColors.deadline(dark))

    val statusBadge: Pair<String, Color>? = when {
        item.kind.supportsCompletion && item.isCompleted -> "已完成" to successTint
        item.resolvedDeadlineMillis != null -> {
            val diffSec = (item.resolvedDeadlineMillis!! - nowMillis) / 1000L
            when {
                diffSec < 0L -> "已逾期" to overdueTint
                diffSec < 86_400L -> "即将截止" to deadlineTint
                else -> null
            }
        }
        item.startMillis != null && item.endMillis != null && nowMillis in item.startMillis!! until item.endMillis!! ->
            "进行中" to accent
        else -> null
    }

    // 头部摘要 Hero 卡片
    ContentCard(
        tint = accent,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Surface(shape = CircleShape, color = accent.copy(alpha = if (dark) 0.20f else 0.13f)) {
                    Row(
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(scheduleKindIcon(item.kind), null, tint = accent, modifier = Modifier.size(13.dp))
                        Text(item.displayShortTypeLabel, style = MiuixTheme.textStyles.footnote2, fontWeight = FontWeight.SemiBold, color = accent)
                    }
                }
                if (item.source == ScheduleItemSource.CHAOXING) {
                    val remoteStatus = item.remoteStatusText?.takeIf { it.isNotBlank() }
                    val label = remoteStatus ?: "学习通"
                    val tint = if (remoteStatus == "待批阅") awaitingTint else MiuixTheme.colorScheme.onSurfaceVariantSummary
                    val bg = if (remoteStatus == "待批阅") tint.copy(alpha = if (dark) 0.20f else 0.13f) else MiuixTheme.colorScheme.surfaceContainerHighest
                    Surface(shape = CircleShape, color = bg) {
                        Text(label, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp), style = MiuixTheme.textStyles.footnote2, fontWeight = FontWeight.Medium, color = tint)
                    }
                }
                statusBadge?.let { (text, tint) ->
                    StatusPill(text = text, color = tint)
                }
            }
            SelectionContainer {
                Text(
                    item.title,
                    style = MiuixTheme.textStyles.title3,
                    fontWeight = FontWeight.Bold,
                    textDecoration = if (item.isCompleted && item.kind.supportsCompletion) TextDecoration.LineThrough else TextDecoration.None,
                    color = if (item.isCompleted && item.kind.supportsCompletion) MiuixTheme.colorScheme.onSurfaceVariantSummary else MiuixTheme.colorScheme.onSurface
                )
            }
            if (item.courseName.isNotBlank()) {
                SelectionContainer {
                    Text(item.courseName, style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                }
            }

            if (item.kind.supportsCompletion && onToggleComplete != null) {
                if (item.isCompleted) {
                    AppOutlinedButton(
                        onClick = onToggleComplete,
                        cornerRadius = 999.dp,
                        borderColor = accent,
                        contentColor = accent,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp)
                    ) {
                        Icon(Icons.Default.CheckCircle, null, tint = accent, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("已完成", fontWeight = FontWeight.SemiBold, color = accent)
                    }
                } else {
                    Surface(
                        onClick = onToggleComplete,
                        shape = CircleShape,
                        color = accent,
                        contentColor = accent.contrastOnColor(),
                        modifier = Modifier.fillMaxWidth().height(44.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxSize(),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.CheckCircleOutline, null, tint = accent.contrastOnColor(), modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("标记已完成", fontWeight = FontWeight.SemiBold, color = accent.contrastOnColor())
                        }
                    }
                }
            }
        }
    }

    // 核心信息卡片（有值才显示）
    val trimmedLocation = item.location.trim().takeUnless {
        it.isEmpty() || (item.source == ScheduleItemSource.CHAOXING && it == "学习通")
    }
    val hasTimeInfo = item.startMillis != null || item.endMillis != null || item.resolvedDeadlineMillis != null
    val hasCoreInfo = hasTimeInfo ||
        (item.durationMinutes ?: 0) > 0 ||
        item.remainingTaskLabel != null ||
        trimmedLocation != null ||
        (item.kind == ScheduleItemKind.CUSTOM_EXAM && item.seat.isNotBlank()) ||
        item.note.isNotBlank()

    if (hasCoreInfo) {
        ContentCard(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (item.kind == ScheduleItemKind.EVENT || item.kind == ScheduleItemKind.CUSTOM_EXAM) {
                    item.startMillis?.let {
                        DetailInfoRow(
                            icon = Icons.Default.Schedule,
                            label = if (item.kind == ScheduleItemKind.CUSTOM_EXAM) "开考时间" else "开始时间",
                            value = formatScheduleDateTime(it, item.isAllDay),
                            selectable = true
                        )
                    }
                    item.endMillis?.let {
                        DetailInfoRow(
                            icon = Icons.Default.Schedule,
                            label = "结束时间",
                            value = formatScheduleDateTime(it, item.isAllDay),
                            selectable = true
                        )
                    }
                } else {
                    if (item.kind == ScheduleItemKind.ONLINE_EXAM) {
                        item.startMillis?.let {
                            DetailInfoRow(
                                icon = Icons.Default.PlayArrow,
                                label = "开放时间",
                                value = formatScheduleDateTime(it, false),
                                selectable = true
                            )
                        }
                    }
                    item.resolvedDeadlineMillis?.let {
                        DetailInfoRow(
                            icon = Icons.Default.Alarm,
                            label = "截止时间",
                            value = formatScheduleDateTime(it, false),
                            selectable = true
                        )
                    }
                }
                item.durationMinutes?.takeIf { it > 0 }?.let { mins ->
                    DetailInfoRow(icon = Icons.Default.Timer, label = "答题限时", value = "$mins 分钟")
                }
                item.remainingTaskLabel?.let { taskLabel ->
                    DetailInfoRow(
                        icon = Icons.Default.Checklist,
                        label = "任务进度",
                        value = taskLabel,
                        valueColor = onlineStudyTint
                    )
                }
                trimmedLocation?.let { loc ->
                    DetailInfoRow(
                        icon = Icons.Default.Place,
                        label = if (item.kind == ScheduleItemKind.CUSTOM_EXAM) "考场" else "地点",
                        value = loc,
                        selectable = true
                    )
                }
                if (item.kind == ScheduleItemKind.CUSTOM_EXAM && item.seat.isNotBlank()) {
                    DetailInfoRow(icon = Icons.Default.EventSeat, label = "座位号", value = item.seat, selectable = true)
                }
                if (item.note.isNotBlank()) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.AutoMirrored.Filled.Notes, null, modifier = Modifier.size(16.dp), tint = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                            Text("备注", style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                        }
                        SelectionContainer {
                            Text(item.note, style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.onSurface)
                        }
                    }
                }
            }
        }
    }

    // 学习通课程章节明细
    if (matchingChaoxingCourse != null && matchingChaoxingCourse.pendingLeaves.isNotEmpty()) {
        ContentCard(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onToggleChapters)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        "待完成章节明细 (${matchingChaoxingCourse.pendingLeaves.size} 节)",
                        style = MiuixTheme.textStyles.body2,
                        fontWeight = FontWeight.Medium,
                        color = MiuixTheme.colorScheme.onSurface
                    )
                    ExpressiveChevron(expanded = showChapters)
                }
                ExpressiveExpandVisibility(visible = showChapters) {
                    Column(
                        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        HorizontalDivider(color = MiuixTheme.colorScheme.dividerLine)
                        matchingChaoxingCourse.pendingLeaves.forEach { leaf ->
                            val label = listOf(leaf.chapterNumber, leaf.name).filter { it.isNotBlank() }.joinToString(" ").ifEmpty { "未命名章节" }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(label, modifier = Modifier.weight(1f).padding(end = 8.dp), style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurface)
                                Text("${leaf.pendingCount} 个", style = MiuixTheme.textStyles.footnote2, fontWeight = FontWeight.SemiBold, color = onlineStudyTint)
                            }
                        }
                    }
                }
            }
        }
    }

    // 次要操作
    val showPostpone = item.kind.isDeadlineBased && !item.isCompleted && item.resolvedDeadlineMillis != null && onPostpone != null
    if (showPostpone || onDelete != null) {
        ContentCard(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth()) {
                if (showPostpone) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = { onPostpone?.invoke() })
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Default.Update, null, tint = MiuixTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                        Text("推迟 1 天", style = MiuixTheme.textStyles.body1, color = MiuixTheme.colorScheme.primary)
                    }
                    if (onDelete != null) {
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), color = MiuixTheme.colorScheme.dividerLine)
                    }
                }
                if (onDelete != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onDelete)
                            .padding(horizontal = 16.dp, vertical = 14.dp)
                            .testTag("scheduleEditorDelete"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Default.DeleteOutline, null, tint = MiuixTheme.colorScheme.error, modifier = Modifier.size(20.dp))
                        Text("删除${item.displayShortTypeLabel}", style = MiuixTheme.textStyles.body1, color = MiuixTheme.colorScheme.error)
                    }
                }
            }
        }
    }
}

@Composable
private fun DateTimePickerRow(
    label: String,
    value: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MiuixTheme.textStyles.body1, color = MiuixTheme.colorScheme.onSurface)
        Text(value, style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.primary)
    }
}

@Composable
private fun StepperRow(
    label: String,
    valueText: String,
    onDecrement: () -> Unit,
    onIncrement: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MiuixTheme.textStyles.body1, color = MiuixTheme.colorScheme.onSurface)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppTonalIconButton(onClick = onDecrement, size = 32.dp) {
                Icon(Icons.Default.Remove, "减少", Modifier.size(16.dp), tint = MiuixTheme.colorScheme.onSecondaryVariant)
            }
            Text(valueText, style = MiuixTheme.textStyles.body2, fontWeight = FontWeight.Medium, color = MiuixTheme.colorScheme.onSurface)
            AppTonalIconButton(onClick = onIncrement, size = 32.dp) {
                Icon(Icons.Default.Add, "增加", Modifier.size(16.dp), tint = MiuixTheme.colorScheme.onSecondaryVariant)
            }
        }
    }
}

@Composable
private fun ScheduleCoursePickerDialog(
    courses: List<String>,
    selected: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(courses, query) {
        val q = query.trim()
        if (q.isEmpty()) courses else courses.filter { it.contains(q, ignoreCase = true) }
    }
    KeyboardAwareBottomSheet(
        title = "选择关联课程",
        onDismissRequest = onDismiss,
        skipPartiallyExpanded = false,
        headerActions = { sheet ->
            TextButton(text = "取消", onClick = sheet.dismiss)
        }
    ) { sheet ->
        SearchCapsuleBar(
            value = query,
            onValueChange = { query = it },
            placeholder = "搜索课程名"
        )
        if (filtered.isEmpty()) {
            EmptyState(
                title = "没有匹配的课程",
                detail = "试试换一个关键词搜索。",
                icon = Icons.Default.Search
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                filtered.forEachIndexed { index, name ->
                    val isSelected = name.equals(selected, ignoreCase = true)
                    val shape = groupedItemShape(index, filtered.size)
                    Surface(
                        onClick = {
                            onSelect(name)
                            sheet.dismiss()
                        },
                        shape = shape,
                        color = if (isSelected) MiuixTheme.colorScheme.tertiaryContainer else MiuixTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                name,
                                color = if (isSelected) MiuixTheme.colorScheme.onTertiaryContainer else MiuixTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (isSelected) Icon(Icons.Default.Check, null, tint = MiuixTheme.colorScheme.primary)
                        }
                    }
                }
            }
        }
    }
}
