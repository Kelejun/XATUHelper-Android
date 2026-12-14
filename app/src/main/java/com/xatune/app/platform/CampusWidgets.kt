package com.xatune.app.platform

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.util.SizeF
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.ContextCompat
import com.xatune.app.HelperApplication
import com.xatune.app.R
import com.xatune.app.model.*
import com.xatune.app.ui.CoursePalette
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZonedDateTime

object CampusWidgets {
    private const val TAG = "CampusWidgets"
    private const val WIDE_THRESHOLD_DP = 240
    private const val LARGE_HEIGHT_THRESHOLD_DP = 220

    suspend fun publish(
        context: Context,
        account: String,
        table: Timetable?,
        now: ZonedDateTime = ZonedDateTime.now(SchoolZone),
        scheduleRefresh: Boolean = true,
        semesterId: String = "",
        exams: AcademicSnapshot? = null,
        isStandalone: Boolean = false,
        isGraduate: Boolean = false,
        periodSchedule: PeriodScheduleConfig = PeriodScheduleConfig.xatuDefault,
        scheduleItems: List<ScheduleItem> = emptyList(),
        includeOnlineExamInNextExam: Boolean = false
    ) {
        val app = context.applicationContext as HelperApplication
        val manager = AppWidgetManager.getInstance(context)
        val options = context.getSharedPreferences("widget_options", Context.MODE_PRIVATE)
        val hideRemoteCourses = app.store.extra("hideRemoteCourses", Boolean::class.javaObjectType) ?: true
        val normalizedSchedule = periodSchedule.normalized()
        val previous = app.store.extra("widget.courseSnapshot", WidgetCourseSnapshot::class.java)
        val expectedSource = widgetSource(table, hideRemoteCourses, normalizedSchedule)
        val snapshot = if (previous?.account == account && previous.source == expectedSource && previous.hasCompleteCache() && previous.periodSchedule == normalizedSchedule) {
            previous
        } else {
            widgetSnapshot(account, table, now.toLocalDate(), hideRemoteCourses, normalizedSchedule).also { app.store.extra("widget.courseSnapshot", it) }
        }
        val anchor = table?.monday?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: now.toLocalDate()
        val previousExams = app.store.extra("widget.examSnapshot", WidgetExamSnapshot::class.java)
        val customExamRecords = scheduleItems.asSequence()
            .map { it.normalized() }
            .filter {
                it.kind == ScheduleItemKind.CUSTOM_EXAM ||
                    (includeOnlineExamInNextExam && it.kind == ScheduleItemKind.ONLINE_EXAM && !it.isCompleted)
            }
            .mapNotNull { it.toExamRecord() }
            .toList()
        val examSnapshot = if (account.isBlank()) {
            widgetExamSnapshot("", "", 0L, emptyList(), anchor).also { app.store.extra("widget.examSnapshot", it) }
        } else if (isStandalone || isGraduate) {
            widgetExamSnapshot(
                account = account,
                semesterId = semesterId,
                fetchedAt = now.toInstant().toEpochMilli(),
                exams = customExamRecords,
                anchor = anchor
            ).also { app.store.extra("widget.examSnapshot", it) }
        } else if (exams != null) {
            widgetExamSnapshot(
                account = account,
                semesterId = semesterId,
                fetchedAt = exams.fetchedAt,
                exams = exams.exams + customExamRecords,
                anchor = anchor
            ).also { app.store.extra("widget.examSnapshot", it) }
        } else if (previousExams != null && previousExams.account == account && (semesterId.isBlank() || previousExams.semesterId == semesterId)) {
            if (customExamRecords.isEmpty()) previousExams
            else {
                val baseEntries = previousExams.safeExams().filterNot { it.id.startsWith("schedule-") }
                val customSnap = widgetExamSnapshot(account, semesterId, previousExams.fetchedAt, customExamRecords, anchor)
                val merged = (baseEntries + customSnap.safeExams()).sortedWith(
                    compareBy<WidgetExamEntry>({ it.date }, { it.startTime ?: "99:99" }, { it.course })
                )
                previousExams.copy(exams = merged).also { app.store.extra("widget.examSnapshot", it) }
            }
        } else {
            widgetExamSnapshot(
                account = account,
                semesterId = semesterId,
                fetchedAt = if (customExamRecords.isNotEmpty()) now.toInstant().toEpochMilli() else 0L,
                exams = customExamRecords,
                anchor = anchor
            ).also { app.store.extra("widget.examSnapshot", it) }
        }
        val deadlineSnapshot = widgetDeadlineSnapshot(account, scheduleItems, now)
            .also { app.store.extra("widget.deadlineSnapshot", it) }

        val dark = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val providers = listOf(
            "course" to CourseWidget::class.java,
            "electricity" to ElectricityWidget::class.java,
            "holiday" to HolidayWidget::class.java,
            "exam" to ExamWidget::class.java,
            "deadline" to DeadlineWidget::class.java
        )
        for ((type, provider) in providers) {
            val page = when (type) {
                "course" -> "timetable"
                "electricity" -> "electricity"
                "exam" -> "exams"
                "deadline" -> "schedule:deadlines"
                else -> "calendar"
            }
            val backgroundRes = when (type) {
                "course" -> R.drawable.widget_bg_course
                "electricity" -> R.drawable.widget_bg_electricity
                "exam" -> R.drawable.widget_bg_exam
                "deadline" -> R.drawable.widget_bg_deadline
                else -> R.drawable.widget_bg_holiday
            }
            val widgetIds = try {
                manager.getAppWidgetIds(ComponentName(context, provider))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Log.w(TAG, "Failed to query widget ids for $type", e)
                continue
            }
            for (id in widgetIds) {
                try {
                    val open = PendingIntent.getActivity(
                        context,
                        id,
                        SystemCoordinator.launchIntent(context, page).setData(Uri.parse("xatu://widget/$id")),
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                    if (account.isBlank()) {
                        val loggedOut = RemoteViews(context.packageName, R.layout.widget_logged_out).apply {
                            setInt(R.id.widget_root, "setBackgroundResource", backgroundRes)
                            setOnClickPendingIntent(R.id.widget_root, open)
                        }
                        manager.updateAppWidget(id, loggedOut)
                        continue
                    }
                    if (isStandalone && (type == "electricity" || type == "holiday")) {
                        val openTimetable = PendingIntent.getActivity(
                            context,
                            id,
                            SystemCoordinator.launchIntent(context, "timetable").setData(Uri.parse("xatu://widget/$id")),
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                        )
                        manager.updateAppWidget(
                            id,
                            buildUnsupported(
                                context = context,
                                type = type,
                                backgroundRes = backgroundRes,
                                footer = "仅限西安工大",
                                open = openTimetable
                            )
                        )
                        continue
                    }
                    val widgetOptions = manager.getAppWidgetOptions(id)
                    val minWidth = widgetOptions.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0)
                    val minHeight = widgetOptions.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0)
                    val views = when (type) {
                        "course" -> {
                            val auto = options.getBoolean("autoTomorrow", false)
                            val card = formatCourseWidget(snapshot, now, auto)
                            val small = buildCourseSmall(context, card, dark, open)
                            val wide = buildCourseWide(context, card, dark, open)
                            val large = buildCourseLarge(context, card, dark, open)
                            responsiveCourseViews(small, wide, large, minWidth, minHeight)
                        }
                        "electricity" -> {
                            val canUseCas = !isStandalone && (!isGraduate || app.repository.isGraduateCasBound(account))
                            val card = if (!canUseCas) {
                                formatElectricityWidget(electric = null, dorm = null, now = now, error = if (isGraduate) "请先绑定统一身份认证" else null)
                            } else {
                                formatElectricityWidget(
                                    electric = app.campusRepository.electricity(account),
                                    dorm = app.campusRepository.selectedDorm(account),
                                    now = now,
                                    error = options.getString("electricError", null)
                                )
                            }
                            val refresh = PendingIntent.getBroadcast(
                                context,
                                id,
                                Intent(context, provider).setAction("com.xatune.app.REFRESH_ELECTRICITY")
                                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id),
                                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                            )
                            buildElectricity(context, card, open, refresh)
                        }
                        "holiday" -> {
                            val card = formatHolidayWidget(if (isStandalone) null else app.campusRepository.calendar(), now.toLocalDate())
                            buildHoliday(context, card, open)
                        }
                        "deadline" -> {
                            val card = formatDeadlineWidgetCard(deadlineSnapshot, now)
                            val small = buildDeadlineSmall(context, card, open)
                            val wide = buildDeadlineWide(context, card, open)
                            responsiveViews(small, wide, minWidth)
                        }
                        else -> {
                            val card = formatExamWidgetCard(examSnapshot, now)
                            val small = buildExamSmall(context, card, open)
                            val wide = buildExamWide(context, card, open)
                            responsiveViews(small, wide, minWidth)
                        }
                    }
                    manager.updateAppWidget(id, views)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    Log.w(TAG, "Failed to update $type widget $id", e)
                }
            }
        }
        if (scheduleRefresh) {
            runCatching { schedule(context, snapshot, examSnapshot, deadlineSnapshot, now) }
                .onFailure { Log.w(TAG, "Failed to schedule widget refresh alarm", it) }
        }
    }

    private fun buildUnsupported(
        context: Context,
        type: String,
        backgroundRes: Int,
        footer: String,
        open: PendingIntent
    ): RemoteViews {
        val (iconRes, title) = when (type) {
            "electricity" -> R.drawable.ic_widget_bolt to "宿舍电费"
            "exam" -> R.drawable.ic_widget_exam to "考试倒计时"
            else -> R.drawable.ic_widget_holiday to "假期倒计时"
        }
        return RemoteViews(context.packageName, R.layout.widget_unsupported).apply {
            setInt(R.id.widget_root, "setBackgroundResource", backgroundRes)
            setImageViewResource(R.id.widget_header_icon, iconRes)
            setTextViewText(R.id.widget_header, title)
            setTextViewText(R.id.widget_body, "暂不支持")
            setTextViewText(R.id.widget_footer, footer)
            setOnClickPendingIntent(R.id.widget_root, open)
        }
    }

    private fun responsiveViews(small: RemoteViews, wide: RemoteViews, minWidthDp: Int): RemoteViews {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            RemoteViews(
                mapOf(
                    SizeF(100f, 100f) to small,
                    SizeF(WIDE_THRESHOLD_DP.toFloat(), 100f) to wide
                )
            )
        } else {
            if (minWidthDp >= WIDE_THRESHOLD_DP) wide else small
        }
    }

    private fun responsiveCourseViews(
        small: RemoteViews,
        wide: RemoteViews,
        large: RemoteViews,
        minWidthDp: Int,
        minHeightDp: Int
    ): RemoteViews {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            RemoteViews(
                mapOf(
                    SizeF(100f, 100f) to small,
                    SizeF(WIDE_THRESHOLD_DP.toFloat(), 100f) to wide,
                    SizeF(WIDE_THRESHOLD_DP.toFloat(), LARGE_HEIGHT_THRESHOLD_DP.toFloat()) to large
                )
            )
        } else {
            when {
                minWidthDp >= WIDE_THRESHOLD_DP && minHeightDp >= LARGE_HEIGHT_THRESHOLD_DP -> large
                minWidthDp >= WIDE_THRESHOLD_DP -> wide
                else -> small
            }
        }
    }

    private fun courseAccentColor(item: WidgetCourseItem, dark: Boolean): Int {
        if (item.isRemote) return (if (dark) CoursePalette.remoteDark else CoursePalette.remoteLight).accent.toArgb()
        if (item.isPlaceholder) return (if (dark) CoursePalette.placeholderDark else CoursePalette.placeholderLight).accent.toArgb()
        val palette = if (dark) CoursePalette.dark else CoursePalette.light
        return palette[Math.floorMod(item.colorIndex, palette.size)].accent.toArgb()
    }

    private fun buildCourseSmall(
        context: Context,
        card: WidgetCourseCard,
        dark: Boolean,
        open: PendingIntent
    ): RemoteViews = RemoteViews(context.packageName, R.layout.widget_course_small).apply {
        setOnClickPendingIntent(R.id.widget_root, open)
        setTextViewText(R.id.widget_header, card.header)
        val featured = card.featured
        if (featured != null) {
            val accent = courseAccentColor(featured, dark)
            setViewVisibility(R.id.widget_content_group, View.VISIBLE)
            setViewVisibility(R.id.widget_empty_group, View.GONE)
            setViewVisibility(R.id.widget_footer_row, View.VISIBLE)

            setTextViewText(R.id.widget_course_time, featured.startTime)
            setTextColor(R.id.widget_course_time, accent)
            setTextViewText(R.id.widget_body, featured.name)
            if (featured.room.isNotEmpty()) {
                setViewVisibility(R.id.widget_room_row, View.VISIBLE)
                setTextViewText(R.id.widget_course_room, featured.room)
            } else {
                setViewVisibility(R.id.widget_room_row, View.GONE)
            }
            setInt(R.id.widget_status_dot, "setColorFilter", accent)
            setTextViewText(R.id.widget_status_text, card.statusCompact)
            if (card.remainingCount > 1) {
                setViewVisibility(R.id.widget_more_count, View.VISIBLE)
                setTextViewText(R.id.widget_more_count, "另有 ${card.remainingCount - 1} 节")
            } else {
                setViewVisibility(R.id.widget_more_count, View.GONE)
            }
        } else {
            setViewVisibility(R.id.widget_content_group, View.GONE)
            setViewVisibility(R.id.widget_empty_group, View.VISIBLE)
            setViewVisibility(R.id.widget_footer_row, View.GONE)
            setTextViewText(R.id.widget_body, card.emptyTitle)
            setTextViewText(R.id.widget_empty_title, card.emptyTitle)
            setTextViewText(R.id.widget_empty_subtitle, card.emptySubtitle)
        }
    }

    private fun buildCourseWide(
        context: Context,
        card: WidgetCourseCard,
        dark: Boolean,
        open: PendingIntent
    ): RemoteViews = RemoteViews(context.packageName, R.layout.widget_course_wide).apply {
        setOnClickPendingIntent(R.id.widget_root, open)
        setTextViewText(R.id.widget_header, card.header)
        setTextViewText(R.id.widget_header_trailing, card.modeLabel)
        val featured = card.featured
        if (featured != null) {
            val accent = courseAccentColor(featured, dark)
            setViewVisibility(R.id.widget_content_group, View.VISIBLE)
            setViewVisibility(R.id.widget_empty_group, View.GONE)

            setTextViewText(R.id.widget_course_time, featured.startTime)
            setTextColor(R.id.widget_course_time, accent)
            setTextViewText(R.id.widget_body, featured.name)
            if (featured.room.isNotEmpty()) {
                setViewVisibility(R.id.widget_room_row, View.VISIBLE)
                setTextViewText(R.id.widget_course_room, featured.room)
            } else {
                setViewVisibility(R.id.widget_room_row, View.GONE)
            }
            setTextViewText(R.id.widget_status_text, card.statusWide)
            setTextColor(R.id.widget_status_text, accent)

            val firstNext = card.upcoming.getOrNull(0)
            val secondNext = card.upcoming.getOrNull(1)
            if (firstNext != null) {
                setViewVisibility(R.id.widget_no_more, View.GONE)
                setViewVisibility(R.id.widget_next_1, View.VISIBLE)
                val c1 = courseAccentColor(firstNext, dark)
                setInt(R.id.widget_next_1_bar, "setColorFilter", c1)
                setTextViewText(R.id.widget_next_1_time, firstNext.startTime)
                setTextColor(R.id.widget_next_1_time, c1)
                setTextViewText(R.id.widget_next_1_room, firstNext.room)
                setTextViewText(R.id.widget_next_1_name, firstNext.name)
            } else {
                setViewVisibility(R.id.widget_next_1, View.GONE)
                setViewVisibility(R.id.widget_no_more, View.VISIBLE)
            }
            if (secondNext != null) {
                setViewVisibility(R.id.widget_next_2, View.VISIBLE)
                val c2 = courseAccentColor(secondNext, dark)
                setInt(R.id.widget_next_2_bar, "setColorFilter", c2)
                setTextViewText(R.id.widget_next_2_time, secondNext.startTime)
                setTextColor(R.id.widget_next_2_time, c2)
                setTextViewText(R.id.widget_next_2_room, secondNext.room)
                setTextViewText(R.id.widget_next_2_name, secondNext.name)
            } else {
                setViewVisibility(R.id.widget_next_2, View.GONE)
            }
            if (card.remainingCount > 3) {
                setViewVisibility(R.id.widget_more_count, View.VISIBLE)
                setTextViewText(R.id.widget_more_count, "还有 ${card.remainingCount - 3} 节课")
            } else {
                setViewVisibility(R.id.widget_more_count, View.GONE)
            }
        } else {
            setViewVisibility(R.id.widget_content_group, View.GONE)
            setViewVisibility(R.id.widget_empty_group, View.VISIBLE)
            setTextViewText(R.id.widget_body, card.emptyTitle)
            setTextViewText(R.id.widget_empty_title, card.emptyTitle)
            setTextViewText(R.id.widget_empty_subtitle, card.emptySubtitle)
        }
    }

    private fun buildCourseLarge(
        context: Context,
        card: WidgetCourseCard,
        dark: Boolean,
        open: PendingIntent
    ): RemoteViews = RemoteViews(context.packageName, R.layout.widget_course_large).apply {
        setOnClickPendingIntent(R.id.widget_root, open)
        setTextViewText(R.id.widget_header, card.header)
        setTextViewText(R.id.widget_header_trailing, card.modeLabel)

        val featured = card.featured
        if (featured != null) {
            val accent = courseAccentColor(featured, dark)
            setViewVisibility(R.id.widget_content_group, View.VISIBLE)
            setViewVisibility(R.id.widget_empty_group, View.GONE)

            setTextViewText(R.id.widget_course_time, featured.startTime)
            setTextColor(R.id.widget_course_time, accent)
            setTextViewText(R.id.widget_course_end_time, "–${featured.endTime}")
            setTextViewText(R.id.widget_status_text, card.largeHeroStatus)
            setTextColor(R.id.widget_status_text, accent)
            setTextViewText(R.id.widget_body, featured.name)
            if (featured.room.isNotEmpty()) {
                setViewVisibility(R.id.widget_room_row, View.VISIBLE)
                setTextViewText(R.id.widget_course_room, featured.room)
            } else {
                setViewVisibility(R.id.widget_room_row, View.GONE)
            }
        } else {
            setViewVisibility(R.id.widget_content_group, View.GONE)
            setViewVisibility(R.id.widget_empty_group, View.VISIBLE)
            setTextViewText(R.id.widget_body, card.emptyTitle)
            setTextViewText(R.id.widget_empty_title, card.emptyTitle)
            setTextViewText(R.id.widget_empty_subtitle, card.emptySubtitle)
        }

        val layout = buildLargeCourseLayout(card)
        val primaryRows = listOf(
            intArrayOf(R.id.widget_large_row_1, R.id.widget_large_row_1_bar, R.id.widget_large_row_1_name, R.id.widget_large_row_1_time, R.id.widget_large_row_1_room),
            intArrayOf(R.id.widget_large_row_2, R.id.widget_large_row_2_bar, R.id.widget_large_row_2_name, R.id.widget_large_row_2_time, R.id.widget_large_row_2_room),
            intArrayOf(R.id.widget_large_row_3, R.id.widget_large_row_3_bar, R.id.widget_large_row_3_name, R.id.widget_large_row_3_time, R.id.widget_large_row_3_room),
            intArrayOf(R.id.widget_large_row_4, R.id.widget_large_row_4_bar, R.id.widget_large_row_4_name, R.id.widget_large_row_4_time, R.id.widget_large_row_4_room)
        )
        val previewRows = listOf(
            intArrayOf(R.id.widget_preview_row_1, R.id.widget_preview_row_1_bar, R.id.widget_preview_row_1_name, R.id.widget_preview_row_1_time, R.id.widget_preview_row_1_room),
            intArrayOf(R.id.widget_preview_row_2, R.id.widget_preview_row_2_bar, R.id.widget_preview_row_2_name, R.id.widget_preview_row_2_time, R.id.widget_preview_row_2_room)
        )

        fun bindRow(ids: IntArray, item: WidgetCourseItem?) {
            if (item == null) {
                setViewVisibility(ids[0], View.GONE)
                return
            }
            val color = courseAccentColor(item, dark)
            setViewVisibility(ids[0], View.VISIBLE)
            setInt(ids[1], "setColorFilter", color)
            setTextViewText(ids[2], item.name)
            setTextViewText(ids[3], "${item.startTime}–${item.endTime}")
            setTextColor(ids[3], color)
            setTextViewText(ids[4], item.room)
        }

        val primary = layout.primarySection
        if (primary != null) {
            setViewVisibility(R.id.widget_large_primary_section, View.VISIBLE)
            setViewVisibility(R.id.widget_no_more, View.GONE)
            setTextViewText(R.id.widget_section_title, primary.title)
            primaryRows.forEachIndexed { index, ids -> bindRow(ids, primary.items.getOrNull(index)) }
            if (primary.overflowCount > 0) {
                setViewVisibility(R.id.widget_more_count, View.VISIBLE)
                setTextViewText(R.id.widget_more_count, "还有 ${primary.overflowCount} 节")
            } else {
                setViewVisibility(R.id.widget_more_count, View.GONE)
            }
            val secondary = layout.secondarySection
            if (secondary != null) {
                setViewVisibility(R.id.widget_secondary_section, View.VISIBLE)
                setTextViewText(R.id.widget_secondary_title, secondary.title)
                previewRows.forEachIndexed { index, ids -> bindRow(ids, secondary.items.getOrNull(index)) }
                if (secondary.overflowCount > 0) {
                    setViewVisibility(R.id.widget_secondary_more, View.VISIBLE)
                    setTextViewText(R.id.widget_secondary_more, "还有 ${secondary.overflowCount} 节")
                } else {
                    setViewVisibility(R.id.widget_secondary_more, View.GONE)
                }
            } else {
                setViewVisibility(R.id.widget_secondary_section, View.GONE)
            }
        } else {
            setViewVisibility(R.id.widget_large_primary_section, View.GONE)
            setViewVisibility(R.id.widget_secondary_section, View.GONE)
            setViewVisibility(R.id.widget_no_more, if (layout.showNoMore) View.VISIBLE else View.GONE)
        }
    }

    private fun buildHoliday(context: Context, card: WidgetHolidayCard, open: PendingIntent): RemoteViews =
        RemoteViews(context.packageName, R.layout.widget_holiday).apply {
            setOnClickPendingIntent(R.id.widget_root, open)
            if (!card.isEmpty && card.daysValue != null) {
                setViewVisibility(R.id.widget_content_group, View.VISIBLE)
                setViewVisibility(R.id.widget_empty_group, View.GONE)
                setTextViewText(R.id.widget_days_value, card.daysValue)
                setTextViewTextSize(
                    R.id.widget_days_value,
                    TypedValue.COMPLEX_UNIT_SP,
                    if (card.showDaysUnit) 42f else 30f
                )
                setViewVisibility(R.id.widget_days_unit, if (card.showDaysUnit) View.VISIBLE else View.GONE)
                setTextViewText(R.id.widget_body, card.title)
            } else {
                setViewVisibility(R.id.widget_content_group, View.GONE)
                setViewVisibility(R.id.widget_empty_group, View.VISIBLE)
                setTextViewText(R.id.widget_body, card.title)
                setTextViewText(R.id.widget_empty_title, card.title)
            }
            setTextViewText(R.id.widget_footer, card.footer)
        }

    private fun buildElectricity(
        context: Context,
        card: WidgetElectricityCard,
        open: PendingIntent,
        refresh: PendingIntent
    ): RemoteViews = RemoteViews(context.packageName, R.layout.widget_electricity).apply {
        setOnClickPendingIntent(R.id.widget_root, open)
        setOnClickPendingIntent(R.id.widget_action, refresh)
        setTextViewText(R.id.widget_header, card.headerTitle)
        setTextViewText(R.id.widget_body, card.balanceText)
        setTextViewTextSize(
            R.id.widget_body,
            TypedValue.COMPLEX_UNIT_SP,
            when {
                !card.hasBalance -> 26f
                card.balanceText.length >= 7 -> 24f
                else -> 30f
            }
        )
        setTextColor(
            R.id.widget_body,
            ContextCompat.getColor(
                context,
                if (card.isLow) R.color.widget_accent_electricity else R.color.widget_text
            )
        )
        if (card.hasBalance) {
            setViewVisibility(R.id.widget_balance_unit, View.VISIBLE)
            setTextViewText(R.id.widget_balance_unit, card.unit)
        } else {
            setViewVisibility(R.id.widget_balance_unit, View.GONE)
        }
        setTextViewText(R.id.widget_balance_caption, card.caption)
        setTextColor(
            R.id.widget_balance_caption,
            ContextCompat.getColor(
                context,
                if (card.isLow) R.color.widget_accent_electricity else R.color.widget_text_secondary
            )
        )
        if (!card.roomName.isNullOrBlank()) {
            setViewVisibility(R.id.widget_dorm_row, View.VISIBLE)
            setTextViewText(R.id.widget_dorm_name, card.roomName)
        } else {
            setViewVisibility(R.id.widget_dorm_row, View.GONE)
        }
        setTextViewText(R.id.widget_updated_at, card.updatedText)
    }

    private fun buildExamSmall(context: Context, card: WidgetExamCard, open: PendingIntent): RemoteViews =
        RemoteViews(context.packageName, R.layout.widget_exam_small).apply {
            setOnClickPendingIntent(R.id.widget_root, open)
            bindExamPrimaryColumn(this, card, showVenue = true)
        }

    private fun buildExamWide(context: Context, card: WidgetExamCard, open: PendingIntent): RemoteViews =
        RemoteViews(context.packageName, R.layout.widget_exam_wide).apply {
            setOnClickPendingIntent(R.id.widget_root, open)
            val primary = card.primary
            val hasFollowing = card.following.isNotEmpty()
            bindExamPrimaryColumn(this, card, showVenue = hasFollowing)
            if (primary == null) {
                setViewVisibility(R.id.widget_exam_divider, View.GONE)
                setViewVisibility(R.id.widget_exam_side, View.GONE)
            } else {
                setViewVisibility(R.id.widget_exam_divider, View.VISIBLE)
                setViewVisibility(R.id.widget_exam_side, View.VISIBLE)
                if (hasFollowing) {
                    setTextViewText(R.id.widget_side_title, "后续考试")
                    setViewVisibility(R.id.widget_single_exam_venue, View.GONE)
                    val first = card.following.getOrNull(0)
                    val second = card.following.getOrNull(1)
                    if (first != null) {
                        setViewVisibility(R.id.widget_next_exam_1, View.VISIBLE)
                        setTextViewText(R.id.widget_next_exam_1_time, first.displayDateTime)
                        setTextViewText(R.id.widget_next_exam_1_name, first.course)
                    } else {
                        setViewVisibility(R.id.widget_next_exam_1, View.GONE)
                    }
                    if (second != null) {
                        setViewVisibility(R.id.widget_next_exam_2, View.VISIBLE)
                        setTextViewText(R.id.widget_next_exam_2_time, second.displayDateTime)
                        setTextViewText(R.id.widget_next_exam_2_name, second.course)
                    } else {
                        setViewVisibility(R.id.widget_next_exam_2, View.GONE)
                    }
                } else {
                    setTextViewText(R.id.widget_side_title, "本场考试")
                    setViewVisibility(R.id.widget_next_exam_1, View.GONE)
                    setViewVisibility(R.id.widget_next_exam_2, View.GONE)
                    setViewVisibility(R.id.widget_single_exam_venue, View.VISIBLE)
                    setTextViewText(R.id.widget_single_room, primary.displayRoom)
                    val seat = primary.displaySeat
                    if (seat != null) {
                        setViewVisibility(R.id.widget_single_seat, View.VISIBLE)
                        setTextViewText(R.id.widget_single_seat, seat)
                    } else {
                        setViewVisibility(R.id.widget_single_seat, View.GONE)
                    }
                }
            }
        }

    private fun bindExamPrimaryColumn(views: RemoteViews, card: WidgetExamCard, showVenue: Boolean) {
        val primary = card.primary
        if (primary != null && card.daysValue != null) {
            views.setViewVisibility(R.id.widget_content_group, View.VISIBLE)
            views.setViewVisibility(R.id.widget_empty_group, View.GONE)
            views.setTextViewText(R.id.widget_days_value, card.daysValue)
            views.setTextViewTextSize(
                R.id.widget_days_value,
                TypedValue.COMPLEX_UNIT_SP,
                if (card.showDaysUnit) 36f else 30f
            )
            views.setViewVisibility(R.id.widget_days_unit, if (card.showDaysUnit) View.VISIBLE else View.GONE)
            views.setTextViewText(R.id.widget_body, primary.course)
            views.setTextViewText(R.id.widget_exam_time, primary.displayDateTime)
            if (showVenue) {
                views.setViewVisibility(R.id.widget_exam_venue, View.VISIBLE)
                views.setTextViewText(R.id.widget_exam_venue, primary.displayVenue)
            } else {
                views.setViewVisibility(R.id.widget_exam_venue, View.GONE)
            }
        } else {
            views.setViewVisibility(R.id.widget_content_group, View.GONE)
            views.setViewVisibility(R.id.widget_empty_group, View.VISIBLE)
            views.setTextViewText(R.id.widget_body, card.emptyTitle)
            views.setTextViewText(R.id.widget_empty_title, card.emptyTitle)
            views.setTextViewText(R.id.widget_exam_time, card.emptySubtitle)
            views.setViewVisibility(R.id.widget_exam_venue, View.GONE)
        }
    }

    private fun buildDeadlineSmall(context: Context, card: WidgetDeadlineCard, open: PendingIntent): RemoteViews =
        RemoteViews(context.packageName, R.layout.widget_deadline_small).apply {
            setOnClickPendingIntent(R.id.widget_root, open)
            val primary = card.primary
            if (primary != null) {
                val accentColor = ContextCompat.getColor(
                    context,
                    if (card.overdueCount > 0) R.color.widget_accent_overdue else R.color.widget_accent_deadline
                )
                setViewVisibility(R.id.widget_content_group, View.VISIBLE)
                setViewVisibility(R.id.widget_empty_group, View.GONE)
                setTextViewText(R.id.widget_days_value, card.totalCount.toString())
                setTextColor(R.id.widget_days_value, accentColor)
                setTextViewText(R.id.widget_summary_label, card.summaryLabel)
                setTextViewText(R.id.widget_body, primary.title)
                val detail = listOf(primary.courseName, primary.relativeText)
                    .filter { it.isNotEmpty() }
                    .joinToString(" · ")
                setTextViewText(R.id.widget_deadline_detail, detail)
                setTextColor(
                    R.id.widget_deadline_detail,
                    ContextCompat.getColor(
                        context,
                        if (primary.isOverdue) R.color.widget_accent_overdue else R.color.widget_text_secondary
                    )
                )
            } else {
                setViewVisibility(R.id.widget_content_group, View.GONE)
                setViewVisibility(R.id.widget_empty_group, View.VISIBLE)
                setTextViewText(R.id.widget_empty_title, card.emptyTitle)
                setTextViewText(R.id.widget_deadline_detail, card.emptySubtitle)
                setTextColor(
                    R.id.widget_deadline_detail,
                    ContextCompat.getColor(context, R.color.widget_text_secondary)
                )
            }
        }

    private fun buildDeadlineWide(context: Context, card: WidgetDeadlineCard, open: PendingIntent): RemoteViews =
        RemoteViews(context.packageName, R.layout.widget_deadline_wide).apply {
            setOnClickPendingIntent(R.id.widget_root, open)
            val rows = listOf(
                intArrayOf(R.id.widget_ddl_row_1, R.id.widget_ddl_row_1_bar, R.id.widget_ddl_row_1_title, R.id.widget_ddl_row_1_course, R.id.widget_ddl_row_1_time),
                intArrayOf(R.id.widget_ddl_row_2, R.id.widget_ddl_row_2_bar, R.id.widget_ddl_row_2_title, R.id.widget_ddl_row_2_course, R.id.widget_ddl_row_2_time),
                intArrayOf(R.id.widget_ddl_row_3, R.id.widget_ddl_row_3_bar, R.id.widget_ddl_row_3_title, R.id.widget_ddl_row_3_course, R.id.widget_ddl_row_3_time)
            )
            if (card.items.isNotEmpty()) {
                val accentColor = ContextCompat.getColor(
                    context,
                    if (card.overdueCount > 0) R.color.widget_accent_overdue else R.color.widget_accent_deadline
                )
                setViewVisibility(R.id.widget_content_group, View.VISIBLE)
                setViewVisibility(R.id.widget_empty_group, View.GONE)
                setViewVisibility(R.id.widget_deadline_divider, View.VISIBLE)
                setViewVisibility(R.id.widget_deadline_side, View.VISIBLE)
                setTextViewText(R.id.widget_days_value, card.totalCount.toString())
                setTextColor(R.id.widget_days_value, accentColor)
                setTextViewText(R.id.widget_summary_label, "项待办")
                setTextViewText(R.id.widget_deadline_badge, card.badgeText.orEmpty())
                setTextColor(R.id.widget_deadline_badge, accentColor)
                setTextViewText(R.id.widget_deadline_detail, "点击查看 DDL 看板")

                rows.forEachIndexed { idx, ids ->
                    val entry = card.items.getOrNull(idx)
                    if (entry == null) {
                        setViewVisibility(ids[0], View.GONE)
                    } else {
                        val rowAccent = ContextCompat.getColor(
                            context,
                            if (entry.isOverdue) R.color.widget_accent_overdue else R.color.widget_accent_deadline
                        )
                        setViewVisibility(ids[0], View.VISIBLE)
                        setInt(ids[1], "setColorFilter", rowAccent)
                        setTextViewText(ids[2], entry.title)
                        if (entry.courseName.isNotEmpty()) {
                            setViewVisibility(ids[3], View.VISIBLE)
                            setTextViewText(ids[3], entry.courseName)
                        } else {
                            setViewVisibility(ids[3], View.GONE)
                        }
                        setTextViewText(ids[4], entry.relativeText)
                        setTextColor(
                            ids[4],
                            if (entry.isOverdue) rowAccent else ContextCompat.getColor(context, R.color.widget_text_secondary)
                        )
                    }
                }
            } else {
                setViewVisibility(R.id.widget_content_group, View.GONE)
                setViewVisibility(R.id.widget_empty_group, View.VISIBLE)
                setViewVisibility(R.id.widget_deadline_divider, View.GONE)
                setViewVisibility(R.id.widget_deadline_side, View.GONE)
                setTextViewText(R.id.widget_empty_title, card.emptyTitle)
                setTextViewText(R.id.widget_deadline_detail, "可以在 App 内添加作业或同步学习通任务")
                rows.forEach { setViewVisibility(it[0], View.GONE) }
            }
        }

    private fun schedule(
        context: Context,
        snapshot: WidgetCourseSnapshot,
        examSnapshot: WidgetExamSnapshot?,
        deadlineSnapshot: WidgetDeadlineSnapshot?,
        now: ZonedDateTime
    ) {
        val alarm = context.getSystemService(AlarmManager::class.java)
        val pending = PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, WidgetRefreshReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val at = nextWidgetRefresh(snapshot, now, examSnapshot, deadlineSnapshot)
        try {
            if (SystemCoordinator.exactAllowed(context)) alarm.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
            else alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
        } catch (_: SecurityException) {
            alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
        }
    }
}

class WidgetRefreshReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val result = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                SystemCoordinator.synchronize(context)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Log.w("WidgetRefreshReceiver", "Failed to synchronize widgets", e)
            } finally {
                result.finish()
            }
        }
    }
}

open class CampusWidgetProvider : AppWidgetProvider() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == WidgetPinning.PINNED) {
            context.getSharedPreferences("widget_options", Context.MODE_PRIVATE).edit()
                .putLong(WidgetPinning.CONFIRMED, System.currentTimeMillis()).apply()
            update(context)
            return
        }
        if (intent.action == "com.xatune.app.REFRESH_ELECTRICITY") {
            SystemCoordinator.refreshElectricity(context)
            return
        }
        super.onReceive(context, intent)
    }

    private fun update(context: Context) {
        val result = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                SystemCoordinator.synchronize(context)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Log.w("CampusWidgetProvider", "Failed to update widgets", e)
            } finally {
                result.finish()
            }
        }
    }

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) { update(context) }
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) { update(context) }
    override fun onRestored(context: Context, oldWidgetIds: IntArray?, newWidgetIds: IntArray?) { update(context) }
}

class CourseWidget : CampusWidgetProvider()
class ElectricityWidget : CampusWidgetProvider()
class HolidayWidget : CampusWidgetProvider()
class ExamWidget : CampusWidgetProvider()
class DeadlineWidget : CampusWidgetProvider()
