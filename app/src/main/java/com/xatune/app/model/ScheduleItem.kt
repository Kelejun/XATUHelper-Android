package com.xatune.app.model

import com.google.gson.annotations.SerializedName
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.UUID

enum class ScheduleItemKind(
    val wireName: String,
    val label: String,
    val shortLabel: String,
    val isDeadlineBased: Boolean,
    val isExamKind: Boolean,
    val supportsCompletion: Boolean
) {
    @SerializedName("event")
    EVENT("event", "日程", "日程", isDeadlineBased = false, isExamKind = false, supportsCompletion = false),

    @SerializedName("homework")
    HOMEWORK("homework", "作业", "作业", isDeadlineBased = true, isExamKind = false, supportsCompletion = true),

    @SerializedName("customExam")
    CUSTOM_EXAM("customExam", "自定义考试", "考试", isDeadlineBased = false, isExamKind = true, supportsCompletion = false),

    @SerializedName("onlineExam")
    ONLINE_EXAM("onlineExam", "线上考试", "线上考", isDeadlineBased = true, isExamKind = true, supportsCompletion = true),

    @SerializedName("onlineStudy")
    ONLINE_STUDY("onlineStudy", "线上学习", "线上课", isDeadlineBased = true, isExamKind = false, supportsCompletion = true);

    companion object {
        fun fromWire(raw: String?): ScheduleItemKind =
            entries.firstOrNull { it.wireName.equals(raw?.trim(), ignoreCase = true) || it.name.equals(raw?.trim(), ignoreCase = true) }
                ?: EVENT
    }
}

enum class ScheduleItemSource(val wireName: String) {
    @SerializedName("manual")
    MANUAL("manual"),

    @SerializedName("chaoxing")
    CHAOXING("chaoxing");

    companion object {
        fun fromWire(raw: String?): ScheduleItemSource =
            entries.firstOrNull { it.wireName.equals(raw?.trim(), ignoreCase = true) || it.name.equals(raw?.trim(), ignoreCase = true) }
                ?: MANUAL
    }
}

enum class ScheduleDisplayMode(val wireName: String, val label: String) {
    DAY("day", "日程"),
    DEADLINES("deadlines", "待办");

    companion object {
        fun fromWire(raw: String?): ScheduleDisplayMode =
            entries.firstOrNull { it.wireName.equals(raw?.trim(), ignoreCase = true) || it.name.equals(raw?.trim(), ignoreCase = true) }
                ?: DAY
    }
}

data class ScheduleTimelineMoment(
    val sortMillis: Long,
    val endMillis: Long?,
    val secondaryLabel: String?
)

data class ScheduleItem(
    val id: String = UUID.randomUUID().toString(),
    val kind: ScheduleItemKind = ScheduleItemKind.EVENT,
    val title: String = "",
    val courseName: String = "",
    val startMillis: Long? = null,
    val endMillis: Long? = null,
    val deadlineMillis: Long? = null,
    val deadlineAnchorMillis: Long? = null,
    val remainingSecondsAtSync: Double? = null,
    val remoteStatusText: String? = null,
    val isAllDay: Boolean = false,
    val location: String = "",
    val seat: String = "",
    val durationMinutes: Int? = null,
    val remainingTaskCount: Int? = null,
    val note: String = "",
    val isCompleted: Boolean = false,
    val completedAtMillis: Long? = null,
    val manualCompleted: Boolean = false,
    val manualDeadline: Boolean = false,
    val source: ScheduleItemSource = ScheduleItemSource.MANUAL,
    val externalId: String? = null,
    val sourceUrl: String? = null,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis()
) {
    /** Guard against Gson bypassing Kotlin constructor defaults on legacy or partial JSON. */
    @Suppress("USELESS_ELVIS")
    fun normalized(): ScheduleItem {
        val safeId = (id as String?)?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
        val safeKind = (kind as ScheduleItemKind?) ?: ScheduleItemKind.EVENT
        val safeSource = (source as ScheduleItemSource?) ?: ScheduleItemSource.MANUAL
        val now = System.currentTimeMillis()
        return copy(
            id = safeId,
            kind = safeKind,
            title = (title as String?) ?: "",
            courseName = (courseName as String?) ?: "",
            location = (location as String?) ?: "",
            seat = (seat as String?) ?: "",
            note = (note as String?) ?: "",
            source = safeSource,
            createdAtMillis = if (createdAtMillis > 0L) createdAtMillis else now,
            updatedAtMillis = if (updatedAtMillis > 0L) updatedAtMillis else now
        )
    }

    val syncedChaoxingDeadlineMillis: Long?
        get() {
            if (kind == ScheduleItemKind.ONLINE_STUDY) return null
            val anchor = deadlineAnchorMillis ?: return null
            val remaining = remainingSecondsAtSync ?: return null
            return anchor + (remaining * 1000.0).toLong()
        }

    val resolvedDeadlineMillis: Long?
        get() {
            if (manualDeadline) return deadlineMillis
            deadlineMillis?.let { return it }
            return syncedChaoxingDeadlineMillis
        }

    val displayTypeLabel: String
        get() {
            val extId = externalId
            if (extId != null) {
                if (extId.startsWith("group:")) return "分组任务"
                if (extId.startsWith("discuss:")) return "主题讨论"
            }
            return kind.label
        }

    val displayShortTypeLabel: String
        get() {
            val extId = externalId
            if (extId != null) {
                if (extId.startsWith("group:")) return "分组任务"
                if (extId.startsWith("discuss:")) return "主题讨论"
            }
            return kind.shortLabel
        }

    val effectiveDeadlineMillis: Long?
        get() = resolvedDeadlineMillis ?: endMillis ?: startMillis

    val remainingTaskLabel: String?
        get() {
            if (kind != ScheduleItemKind.ONLINE_STUDY) return null
            val count = remainingTaskCount ?: return null
            return if (count >= 0) "剩余 $count 个任务点" else null
        }

    fun isEnded(nowMillis: Long = System.currentTimeMillis()): Boolean {
        if (kind.supportsCompletion && isCompleted) return true
        if (isAllDay && startMillis != null) {
            val startDay = Instant.ofEpochMilli(startMillis).atZone(SchoolZone).toLocalDate()
            val endDayExclusive = startDay.plusDays(1).atStartOfDay(SchoolZone).toInstant().toEpochMilli()
            return nowMillis >= endDayExclusive
        }
        val end = endMillis ?: resolvedDeadlineMillis ?: startMillis ?: return false
        return nowMillis >= end
    }

    fun occursOn(day: LocalDate): Boolean {
        val dayStart = day.atStartOfDay(SchoolZone).toInstant().toEpochMilli()
        val nextDayStart = day.plusDays(1).atStartOfDay(SchoolZone).toInstant().toEpochMilli()
        if (kind.isDeadlineBased) {
            val ddl = resolvedDeadlineMillis
            if (ddl != null && ddl in dayStart until nextDayStart) return true
            if (kind == ScheduleItemKind.ONLINE_EXAM) {
                val open = startMillis
                if (open != null && open in dayStart until nextDayStart) return true
            }
            return false
        }
        val start = startMillis ?: return endMillis?.let { it in dayStart until nextDayStart } ?: false
        if (isAllDay) {
            val startDay = Instant.ofEpochMilli(start).atZone(SchoolZone).toLocalDate()
            val endDayRaw = endMillis?.let { Instant.ofEpochMilli(it).atZone(SchoolZone).toLocalDate() } ?: startDay
            val endDay = if (endDayRaw.isBefore(startDay)) startDay else endDayRaw
            return !day.isBefore(startDay) && !day.isAfter(endDay)
        }
        val end = maxOf(start, endMillis ?: start)
        return if (end == start) {
            start in dayStart until nextDayStart
        } else {
            start < nextDayStart && end > dayStart
        }
    }

    fun timelineMoment(day: LocalDate): ScheduleTimelineMoment? {
        val dayStart = day.atStartOfDay(SchoolZone).toInstant().toEpochMilli()
        val nextDayStart = day.plusDays(1).atStartOfDay(SchoolZone).toInstant().toEpochMilli()
        if (kind.isDeadlineBased) {
            val ddl = resolvedDeadlineMillis
            val open = startMillis
            if (kind == ScheduleItemKind.ONLINE_EXAM &&
                open != null && ddl != null &&
                open in dayStart until nextDayStart &&
                ddl in dayStart until nextDayStart &&
                ddl > open
            ) {
                return ScheduleTimelineMoment(sortMillis = open, endMillis = ddl, secondaryLabel = null)
            }
            if (ddl != null && ddl in dayStart until nextDayStart) {
                return ScheduleTimelineMoment(sortMillis = ddl, endMillis = ddl, secondaryLabel = "截止")
            }
            if (kind == ScheduleItemKind.ONLINE_EXAM && open != null && open in dayStart until nextDayStart) {
                return ScheduleTimelineMoment(sortMillis = open, endMillis = open, secondaryLabel = "开放")
            }
            return null
        }
        if (isAllDay) return null
        val start = startMillis ?: return null
        val end = endMillis?.coerceAtLeast(start)
        return ScheduleTimelineMoment(sortMillis = start, endMillis = end, secondaryLabel = null)
    }

    fun formattedExamTime(): String {
        val dateFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd")
        val dateTimeFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
        val timeFmt = DateTimeFormatter.ofPattern("HH:mm")
        fun zoned(millis: Long): ZonedDateTime = Instant.ofEpochMilli(millis).atZone(SchoolZone)

        if (kind == ScheduleItemKind.CUSTOM_EXAM) {
            val start = startMillis ?: return ""
            val sz = zoned(start)
            if (isAllDay) return sz.format(dateFmt)
            val end = endMillis
            if (end != null && end > start) {
                val ez = zoned(end)
                if (sz.toLocalDate() == ez.toLocalDate()) {
                    return "${sz.format(dateTimeFmt)}-${ez.format(timeFmt)}"
                }
            }
            return sz.format(dateTimeFmt)
        }

        val ddl = resolvedDeadlineMillis
        if (ddl != null) {
            val dz = zoned(ddl)
            val start = startMillis
            if (start != null && ddl > start) {
                val sz = zoned(start)
                if (sz.toLocalDate() == dz.toLocalDate()) {
                    return "${sz.format(dateTimeFmt)}-${dz.format(timeFmt)}"
                }
            }
            return "${dz.format(dateTimeFmt)} 截止"
        }
        val start = startMillis ?: return ""
        return zoned(start).format(dateTimeFmt)
    }

    fun toExamRecord(): Exam? {
        if (!kind.isExamKind) return null
        val trimmedTitle = title.trim()
        val trimmedCourse = courseName.trim()
        val subtitleCourse = if (trimmedCourse.isNotEmpty() && trimmedCourse != trimmedTitle) trimmedCourse else ""
        val noteParts = mutableListOf<String>()
        durationMinutes?.takeIf { it > 0 }?.let { noteParts += "限时 $it 分钟" }
        if (kind == ScheduleItemKind.ONLINE_EXAM) {
            resolvedDeadlineMillis?.let { ddl ->
                val ddlText = Instant.ofEpochMilli(ddl).atZone(SchoolZone)
                    .format(DateTimeFormatter.ofPattern("M月d日 HH:mm"))
                noteParts += "$ddlText 截止"
            }
        }
        note.trim().takeIf { it.isNotEmpty() }?.let { noteParts += it }
        return Exam(
            id = "schedule-$id",
            course = trimmedTitle,
            code = if (kind == ScheduleItemKind.ONLINE_EXAM) "线上考试" else "自定义",
            name = subtitleCourse,
            time = formattedExamTime(),
            room = location.trim(),
            seat = if (kind == ScheduleItemKind.CUSTOM_EXAM) seat.trim() else "",
            note = noteParts.joinToString(" · ")
        )
    }
}

enum class DeadlineUrgency(val title: String) {
    OVERDUE("已逾期"),
    TODAY("今天截止"),
    WITHIN_THREE_DAYS("3 天内"),
    WITHIN_SEVEN_DAYS("7 天内"),
    LATER("更晚"),
    NO_DEADLINE("未设截止时间")
}

data class DeadlineBucket(
    val urgency: DeadlineUrgency,
    val items: List<ScheduleItem>
)

sealed interface ScheduleDayEntry {
    val id: String
    val sortMillis: Long

    data class CourseEntry(
        val block: CourseBlock,
        val startMillis: Long,
        val endMillis: Long
    ) : ScheduleDayEntry {
        override val id: String get() = "course-${block.id}-${startMillis / 1000L}"
        override val sortMillis: Long get() = startMillis
    }

    data class OfficialExamEntry(
        val exam: Exam,
        val startMillis: Long,
        val endMillis: Long
    ) : ScheduleDayEntry {
        override val id: String get() = "exam-${exam.id}"
        override val sortMillis: Long get() = startMillis
    }

    data class ItemEntry(
        val item: ScheduleItem,
        override val sortMillis: Long,
        val endMillis: Long?,
        val secondaryLabel: String?
    ) : ScheduleDayEntry {
        override val id: String get() = "item-${item.id}"
    }
}

data class ScheduleDaySummary(
    val date: LocalDate,
    val pinnedItems: List<ScheduleItem>,
    val timelineEntries: List<ScheduleDayEntry>
) {
    val isEmpty: Boolean get() = pinnedItems.isEmpty() && timelineEntries.isEmpty()
}

data class ExamDisplayItem(
    val exam: Exam,
    val scheduleItem: ScheduleItem? = null
) {
    val id: String get() = exam.id
    val isCustom: Boolean get() = scheduleItem != null
    val isOnline: Boolean get() = scheduleItem?.kind == ScheduleItemKind.ONLINE_EXAM
    val isCompleted: Boolean get() = scheduleItem?.isCompleted == true

    fun startMillis(anchor: LocalDate): Long? {
        scheduleItem?.let { item ->
            if (item.kind == ScheduleItemKind.ONLINE_EXAM) {
                return item.resolvedDeadlineMillis ?: item.startMillis
            }
            return item.startMillis
        }
        return exam.startAt(anchor)?.toInstant()?.toEpochMilli()
    }

    fun endMillis(anchor: LocalDate): Long? {
        scheduleItem?.let { item ->
            if (item.kind == ScheduleItemKind.ONLINE_EXAM) {
                return item.resolvedDeadlineMillis ?: item.endMillis ?: item.startMillis
            }
            if (item.isAllDay && item.startMillis != null) {
                val day = Instant.ofEpochMilli(item.startMillis).atZone(SchoolZone).toLocalDate()
                return day.plusDays(1).atStartOfDay(SchoolZone).toInstant().toEpochMilli()
            }
            return item.endMillis ?: item.startMillis?.let { it + 2 * 3600_000L }
        }
        return exam.endAt(anchor)?.toInstant()?.toEpochMilli()
    }

    fun isEnded(nowMillis: Long, anchor: LocalDate): Boolean {
        scheduleItem?.let { return it.isEnded(nowMillis) }
        return exam.isEnded(Instant.ofEpochMilli(nowMillis).atZone(SchoolZone), anchor)
    }
}

data class DeadlinePreset(
    val label: String,
    val millis: Long
)

object ScheduleAggregator {
    private const val MAX_MULTI_DAY_SPAN = 365L

    fun courseInterval(
        day: LocalDate,
        block: CourseBlock,
        periodSchedule: PeriodScheduleConfig = Periods.current
    ): Pair<Long, Long>? {
        val range = Periods.range(block, periodSchedule)
        val start = runCatching { LocalTime.parse(range.substringBefore('–')) }.getOrNull() ?: return null
        val end = runCatching { LocalTime.parse(range.substringAfter('–')) }.getOrNull() ?: return null
        if (!end.isAfter(start)) return null
        val startMillis = day.atTime(start).atZone(SchoolZone).toInstant().toEpochMilli()
        val endMillis = day.atTime(end).atZone(SchoolZone).toInstant().toEpochMilli()
        return startMillis to endMillis
    }

    fun daySchedule(
        date: LocalDate,
        table: Timetable?,
        officialExams: List<Exam>,
        scheduleItems: List<ScheduleItem>,
        hideRemoteCourses: Boolean = true,
        periodSchedule: PeriodScheduleConfig = Periods.current,
        examAnchor: LocalDate = table?.parsedMonday() ?: date
    ): ScheduleDaySummary {
        val pinned = mutableListOf<ScheduleItem>()
        val entries = mutableListOf<ScheduleDayEntry>()

        coursesOn(table, date, hideRemoteCourses).forEach { block ->
            val interval = courseInterval(date, block, periodSchedule) ?: return@forEach
            entries += ScheduleDayEntry.CourseEntry(block, interval.first, interval.second)
        }

        officialExams.forEach { exam ->
            val examDate = exam.date(examAnchor) ?: return@forEach
            if (examDate != date) return@forEach
            val start = exam.startAt(examAnchor)?.toInstant()?.toEpochMilli() ?: return@forEach
            val end = exam.endAt(examAnchor)?.toInstant()?.toEpochMilli() ?: (start + 2 * 3600_000L)
            entries += ScheduleDayEntry.OfficialExamEntry(exam, start, end)
        }

        scheduleItems.forEach { raw ->
            val item = raw.normalized()
            if (!item.occursOn(date)) return@forEach
            val moment = item.timelineMoment(date)
            if (moment != null) {
                entries += ScheduleDayEntry.ItemEntry(item, moment.sortMillis, moment.endMillis, moment.secondaryLabel)
            } else {
                pinned += item
            }
        }

        val sortedPinned = pinned.sortedWith(
            compareBy<ScheduleItem> { it.isCompleted }
                .thenBy { it.effectiveDeadlineMillis ?: Long.MAX_VALUE }
                .thenBy { it.title }
                .thenBy { it.id }
        )
        val sortedEntries = entries.sortedWith(
            compareBy<ScheduleDayEntry> { it.sortMillis }
                .thenBy { it.id }
        )
        return ScheduleDaySummary(date, sortedPinned, sortedEntries)
    }

    fun hasActivity(
        date: LocalDate,
        table: Timetable?,
        officialExams: List<Exam>,
        scheduleItems: List<ScheduleItem>,
        hideRemoteCourses: Boolean = true,
        examAnchor: LocalDate = table?.parsedMonday() ?: date
    ): Boolean {
        if (coursesOn(table, date, hideRemoteCourses).isNotEmpty()) return true
        if (officialExams.any { it.date(examAnchor) == date }) return true
        return scheduleItems.any { it.normalized().occursOn(date) }
    }

    fun deadlineBuckets(
        items: List<ScheduleItem>,
        filter: ScheduleItemKind? = null,
        nowMillis: Long = System.currentTimeMillis()
    ): List<DeadlineBucket> {
        val nowZoned = Instant.ofEpochMilli(nowMillis).atZone(SchoolZone)
        val todayStart = nowZoned.toLocalDate().atStartOfDay(SchoolZone).toInstant().toEpochMilli()
        val tomorrowStart = nowZoned.toLocalDate().plusDays(1).atStartOfDay(SchoolZone).toInstant().toEpochMilli()
        val threeDaysEnd = nowZoned.toLocalDate().plusDays(4).atStartOfDay(SchoolZone).toInstant().toEpochMilli()
        val sevenDaysEnd = nowZoned.toLocalDate().plusDays(8).atStartOfDay(SchoolZone).toInstant().toEpochMilli()

        val grouped = linkedMapOf<DeadlineUrgency, MutableList<ScheduleItem>>()
        DeadlineUrgency.entries.forEach { grouped[it] = mutableListOf() }

        items.asSequence()
            .map { it.normalized() }
            .filter { it.kind.isDeadlineBased && !it.isCompleted && (filter == null || it.kind == filter) }
            .forEach { item ->
                val ddl = item.resolvedDeadlineMillis
                val urgency = when {
                    ddl == null -> DeadlineUrgency.NO_DEADLINE
                    ddl < nowMillis -> DeadlineUrgency.OVERDUE
                    ddl < tomorrowStart -> DeadlineUrgency.TODAY
                    ddl < threeDaysEnd -> DeadlineUrgency.WITHIN_THREE_DAYS
                    ddl < sevenDaysEnd -> DeadlineUrgency.WITHIN_SEVEN_DAYS
                    else -> DeadlineUrgency.LATER
                }
                if (ddl == null || ddl >= todayStart || urgency == DeadlineUrgency.OVERDUE) {
                    grouped[urgency]?.add(item)
                }
            }

        return DeadlineUrgency.entries.mapNotNull { urgency ->
            val list = grouped[urgency].orEmpty()
            if (list.isEmpty()) null
            else {
                val sorted = if (urgency == DeadlineUrgency.NO_DEADLINE) {
                    list.sortedWith(
                        compareByDescending<ScheduleItem> { it.remainingTaskCount ?: -1 }
                            .thenBy { it.courseName }
                            .thenBy { it.title }
                            .thenBy { it.id }
                    )
                } else {
                    list.sortedWith(
                        compareBy<ScheduleItem> { it.resolvedDeadlineMillis ?: Long.MAX_VALUE }
                            .thenBy { it.title }
                            .thenBy { it.id }
                    )
                }
                DeadlineBucket(urgency, sorted)
            }
        }
    }

    fun completedDeadlines(
        items: List<ScheduleItem>,
        filter: ScheduleItemKind? = null
    ): List<ScheduleItem> = items.asSequence()
        .map { it.normalized() }
        .filter { it.kind.isDeadlineBased && it.isCompleted && (filter == null || it.kind == filter) }
        .sortedWith(compareByDescending<ScheduleItem> { it.completedAtMillis ?: it.updatedAtMillis }.thenBy { it.title })
        .toList()

    fun upcomingDeadlines(
        items: List<ScheduleItem>,
        limit: Int = 4,
        nowMillis: Long = System.currentTimeMillis()
    ): List<ScheduleItem> {
        val _ignored = nowMillis
        return items.asSequence()
            .map { it.normalized() }
            .filter { it.kind.isDeadlineBased && !it.isCompleted && it.resolvedDeadlineMillis != null }
            .sortedWith(compareBy<ScheduleItem> { it.resolvedDeadlineMillis ?: Long.MAX_VALUE }.thenBy { it.title }.thenBy { it.id })
            .take(limit.coerceAtLeast(0))
            .toList()
    }

    fun urgentDeadlineCount(
        items: List<ScheduleItem>,
        withinDays: Int = 7,
        nowMillis: Long = System.currentTimeMillis()
    ): Pair<Int, Int> {
        val today = Instant.ofEpochMilli(nowMillis).atZone(SchoolZone).toLocalDate()
        val horizon = today.plusDays((withinDays + 1).toLong()).atStartOfDay(SchoolZone).toInstant().toEpochMilli()
        var overdue = 0
        var urgent = 0
        items.asSequence()
            .map { it.normalized() }
            .filter { it.kind.isDeadlineBased && !it.isCompleted }
            .forEach { item ->
                val ddl = item.resolvedDeadlineMillis ?: return@forEach
                if (ddl < nowMillis) overdue++
                else if (ddl < horizon) urgent++
            }
        return overdue to urgent
    }

    fun mergedExamItems(
        officialExams: List<Exam>,
        scheduleItems: List<ScheduleItem>
    ): List<ExamDisplayItem> {
        val official = officialExams.map { ExamDisplayItem(it, null) }
        val custom = scheduleItems.asSequence()
            .map { it.normalized() }
            .filter { it.kind.isExamKind }
            .mapNotNull { item -> item.toExamRecord()?.let { ExamDisplayItem(it, item) } }
            .toList()
        return official + custom
    }

    fun nextUpcomingExam(
        officialExams: List<Exam>,
        scheduleItems: List<ScheduleItem>,
        anchor: LocalDate,
        includeOnlineExams: Boolean = false,
        nowMillis: Long = System.currentTimeMillis()
    ): ExamDisplayItem? {
        return mergedExamItems(officialExams, scheduleItems)
            .asSequence()
            .filter { includeOnlineExams || !it.isOnline }
            .filter { !it.isEnded(nowMillis, anchor) }
            .filter { it.startMillis(anchor) != null || it.exam.date(anchor) != null }
            .sortedWith(
                compareBy<ExamDisplayItem> { it.startMillis(anchor) ?: Long.MAX_VALUE }
                    .thenBy { it.exam.course }
                    .thenBy { it.id }
            )
            .firstOrNull()
    }

    fun deadlinePresets(nowMillis: Long = System.currentTimeMillis()): List<DeadlinePreset> {
        val today = Instant.ofEpochMilli(nowMillis).atZone(SchoolZone).toLocalDate()
        fun endOfDay(date: LocalDate): Long =
            date.atTime(23, 59).atZone(SchoolZone).toInstant().toEpochMilli()
        val daysToSunday = (7 - today.dayOfWeek.value).toLong()
        return listOf(
            DeadlinePreset("今晚 23:59", endOfDay(today)),
            DeadlinePreset("明晚 23:59", endOfDay(today.plusDays(1))),
            DeadlinePreset("3天后", endOfDay(today.plusDays(3))),
            DeadlinePreset("本周日", endOfDay(today.plusDays(daysToSunday))),
            DeadlinePreset("下周", endOfDay(today.plusDays(7)))
        )
    }

    fun indexedSpanDays(startMillis: Long, endMillis: Long?): List<LocalDate> {
        val startDay = Instant.ofEpochMilli(startMillis).atZone(SchoolZone).toLocalDate()
        val rawEnd = endMillis?.let { Instant.ofEpochMilli(it).atZone(SchoolZone).toLocalDate() } ?: startDay
        val endDay = if (rawEnd.isBefore(startDay)) startDay else rawEnd
        val span = ChronoUnit.DAYS.between(startDay, endDay).coerceIn(0L, MAX_MULTI_DAY_SPAN)
        return (0L..span).map { startDay.plusDays(it) }
    }
}

class ScheduleDataIndex(
    val table: Timetable?,
    val officialExams: List<Exam>,
    val scheduleItems: List<ScheduleItem>,
    val hideRemoteCourses: Boolean = true,
    val periodSchedule: PeriodScheduleConfig = Periods.current,
    val examAnchor: LocalDate = table?.parsedMonday() ?: schoolToday()
) {
    private val monday: LocalDate? = table?.parsedMonday()
    private val blocksByWeekAndDay: Map<Int, Map<Int, List<CourseBlock>>>
    private val officialExamsByDay: Map<LocalDate, List<Exam>>
    private val itemsByDay: Map<LocalDate, List<ScheduleItem>>
    private val activeDaySet: Set<LocalDate>
    val activeDays: List<LocalDate>

    init {
        val weekDayMap = mutableMapOf<Int, MutableMap<Int, MutableList<CourseBlock>>>()
        val daySet = linkedSetOf<LocalDate>()

        if (table != null && monday != null) {
            val usedWeeks = table.courses.asSequence()
                .filter { it.shouldDisplay(hideRemoteCourses) }
                .flatMap { it.weeks.asSequence() }
                .filter { it in 1..30 }
                .distinct()
                .sorted()
                .toList()
            for (week in usedWeeks) {
                val blocks = blocksFor(table.courses, week, hideRemoteCourses)
                if (blocks.isEmpty()) continue
                val perDay = weekDayMap.getOrPut(week) { mutableMapOf() }
                for (block in blocks) {
                    perDay.getOrPut(block.day) { mutableListOf() }.add(block)
                    val date = monday.plusDays(((week - 1) * 7 + (block.day - 1)).toLong())
                    daySet += date
                }
            }
        }
        blocksByWeekAndDay = weekDayMap

        val examMap = mutableMapOf<LocalDate, MutableList<Exam>>()
        for (exam in officialExams) {
            val d = exam.date(examAnchor) ?: continue
            examMap.getOrPut(d) { mutableListOf() }.add(exam)
            daySet += d
        }
        officialExamsByDay = examMap

        val itemMap = mutableMapOf<LocalDate, MutableList<ScheduleItem>>()
        for (raw in scheduleItems) {
            val item = raw.normalized()
            val targetDays = linkedSetOf<LocalDate>()
            if (item.kind.isDeadlineBased) {
                item.resolvedDeadlineMillis?.let {
                    targetDays += Instant.ofEpochMilli(it).atZone(SchoolZone).toLocalDate()
                }
                if (item.kind == ScheduleItemKind.ONLINE_EXAM) {
                    item.startMillis?.let {
                        targetDays += Instant.ofEpochMilli(it).atZone(SchoolZone).toLocalDate()
                    }
                }
            } else {
                val start = item.startMillis
                if (start != null) {
                    if (item.isAllDay) {
                        targetDays += ScheduleAggregator.indexedSpanDays(start, item.endMillis)
                    } else {
                        val end = maxOf(start, item.endMillis ?: start)
                        val startDay = Instant.ofEpochMilli(start).atZone(SchoolZone).toLocalDate()
                        val endInstant = Instant.ofEpochMilli(end)
                        val endDay = endInstant.atZone(SchoolZone).toLocalDate()
                        val effectiveEndDay = if (end > start && endInstant.atZone(SchoolZone).toLocalTime() == LocalTime.MIDNIGHT) {
                            endDay.minusDays(1)
                        } else {
                            endDay
                        }
                        val span = ChronoUnit.DAYS.between(startDay, maxOf(startDay, effectiveEndDay)).coerceIn(0L, 365L)
                        for (offset in 0L..span) {
                            targetDays += startDay.plusDays(offset)
                        }
                    }
                } else {
                    item.endMillis?.let {
                        targetDays += Instant.ofEpochMilli(it).atZone(SchoolZone).toLocalDate()
                    }
                }
            }
            for (day in targetDays) {
                if (item.occursOn(day)) {
                    itemMap.getOrPut(day) { mutableListOf() }.add(item)
                    daySet += day
                }
            }
        }
        itemsByDay = itemMap
        activeDays = daySet.sorted()
        activeDaySet = activeDays.toHashSet()
    }

    fun hasActivity(day: LocalDate): Boolean = day in activeDaySet

    fun exactRowIndex(day: LocalDate): Int? {
        val idx = activeDays.binarySearch(day)
        return if (idx >= 0) idx else null
    }

    fun targetRowIndex(day: LocalDate): Int? {
        if (activeDays.isEmpty()) return null
        val idx = activeDays.binarySearch(day)
        if (idx >= 0) return idx
        val insertion = -idx - 1
        return insertion.coerceAtMost(activeDays.lastIndex)
    }

    fun daySchedule(date: LocalDate): ScheduleDaySummary {
        val week = monday?.let { Math.floorDiv(ChronoUnit.DAYS.between(it, date), 7).toInt() + 1 }
        val blocks = if (week != null && week in 1..30) {
            blocksByWeekAndDay[week]?.get(date.dayOfWeek.value).orEmpty()
        } else {
            emptyList()
        }
        val exams = officialExamsByDay[date].orEmpty()
        val items = itemsByDay[date].orEmpty()

        val pinned = mutableListOf<ScheduleItem>()
        val entries = mutableListOf<ScheduleDayEntry>()

        for (block in blocks) {
            val interval = ScheduleAggregator.courseInterval(date, block, periodSchedule) ?: continue
            entries += ScheduleDayEntry.CourseEntry(block, interval.first, interval.second)
        }
        for (exam in exams) {
            val start = exam.startAt(examAnchor)?.toInstant()?.toEpochMilli() ?: continue
            val end = exam.endAt(examAnchor)?.toInstant()?.toEpochMilli() ?: (start + 2 * 3600_000L)
            entries += ScheduleDayEntry.OfficialExamEntry(exam, start, end)
        }
        for (item in items) {
            val moment = item.timelineMoment(date)
            if (moment != null) {
                entries += ScheduleDayEntry.ItemEntry(item, moment.sortMillis, moment.endMillis, moment.secondaryLabel)
            } else {
                pinned += item
            }
        }

        val sortedPinned = pinned.sortedWith(
            compareBy<ScheduleItem> { it.isCompleted }
                .thenBy { it.effectiveDeadlineMillis ?: Long.MAX_VALUE }
                .thenBy { it.title }
                .thenBy { it.id }
        )
        val sortedEntries = entries.sortedWith(
            compareBy<ScheduleDayEntry> { it.sortMillis }
                .thenBy { it.id }
        )
        return ScheduleDaySummary(date, sortedPinned, sortedEntries)
    }
}

object ScheduleCourseMatcher {
    fun ranked(
        candidates: List<String>,
        courseName: String,
        title: String
    ): List<String> {
        val unique = linkedSetOf<String>()
        for (raw in candidates) {
            val trimmed = raw.trim()
            if (trimmed.isNotEmpty()) unique += trimmed
        }
        val normCourse = courseName.trim().lowercase()
        val normTitle = title.trim().lowercase()

        fun rank(candidate: String): Int {
            val c = candidate.lowercase()
            if (normCourse.isNotEmpty()) {
                if (c == normCourse) return 0
                if (c.startsWith(normCourse) || normCourse.startsWith(c)) return 1
                if (normCourse in c || c in normCourse) return 2
            }
            if (normTitle.isNotEmpty()) {
                if (c in normTitle || (c.length >= 2 && normTitle in c)) return 3
            }
            return 4
        }

        return unique.sortedWith(compareBy<String>({ rank(it) }, { it }))
    }
}
