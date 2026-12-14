package com.xatune.app.model

import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.time.DayOfWeek

val SchoolZone: ZoneId = ZoneId.of("Asia/Shanghai")
fun schoolToday(): LocalDate = LocalDate.now(SchoolZone)
fun mondayOf(date: LocalDate): LocalDate = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
fun mondayForWeek(week: Int, today: LocalDate = schoolToday()): LocalDate = mondayOf(today).minusWeeks((week.coerceIn(1, 30) - 1).toLong())
fun weekOf(start: LocalDate, date: LocalDate): Int = (Math.floorDiv(ChronoUnit.DAYS.between(start, date), 7).toInt() + 1).coerceIn(1, 30)

data class Semester(val id: String, val name: String, val startDate: String? = null, val endDate: String? = null)

object SemesterMatcher {
    private val academicYearRegex = Regex("""(\d{4}\s*[-–]\s*\d{4})""")

    fun parseDate(raw: String?): LocalDate? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val datePart = trimmed.take(10).replace('/', '-')
        return runCatching { LocalDate.parse(datePart) }.getOrNull()
    }

    private fun extractAcademicYearAndTerm(semester: Semester): Quadruple? {
        val match = academicYearRegex.find(semester.name) ?: return null
        val normalized = match.value.replace(" ", "").replace("–", "-")
        val startYear = normalized.substringBefore('-').toIntOrNull() ?: return null
        val endYear = normalized.substringAfter('-').toIntOrNull() ?: return null
        val tail = semester.name.replace(match.value, "").trim()
        val isAutumn = "秋" in tail || "第一" in tail || "1" in tail
        val isSpring = "春" in tail || "第二" in tail || "2" in tail
        if (isAutumn == isSpring) return null
        return Quadruple(startYear, endYear, isAutumn, isSpring)
    }

    private data class Quadruple(val startYear: Int, val endYear: Int, val isAutumn: Boolean, val isSpring: Boolean)

    fun inferMonday(
        semester: Semester,
        calendarSpans: List<SemesterSpan> = emptyList(),
        today: LocalDate = schoolToday()
    ): LocalDate? {
        parseDate(semester.startDate)?.let { return mondayOf(it) }
        val parsed = extractAcademicYearAndTerm(semester) ?: return null
        for (span in calendarSpans) {
            val spanStart = parseDate(span.start) ?: continue
            if (parsed.isAutumn && spanStart.year == parsed.startYear && spanStart.monthValue in 8..10) {
                return mondayOf(spanStart)
            }
            if (parsed.isSpring && spanStart.year == parsed.endYear && spanStart.monthValue in 2..4) {
                return mondayOf(spanStart)
            }
        }
        return when {
            parsed.isAutumn -> LocalDate.of(parsed.startYear, 9, 1).with(TemporalAdjusters.nextOrSame(DayOfWeek.MONDAY))
            parsed.isSpring -> mondayOf(LocalDate.of(parsed.endYear, 3, 1))
            else -> null
        }
    }

    fun inferRange(
        semester: Semester,
        nextStart: LocalDate? = null,
        calendarSpans: List<SemesterSpan> = emptyList(),
        today: LocalDate = schoolToday()
    ): Pair<LocalDate, LocalDate>? {
        val explicitStart = parseDate(semester.startDate)
        val start = explicitStart ?: inferMonday(semester, calendarSpans, today) ?: return null
        var end: LocalDate? = parseDate(semester.endDate)?.takeIf { !it.isBefore(start) }
        if (end == null) {
            for (span in calendarSpans) {
                val spanStart = parseDate(span.start) ?: continue
                val spanEnd = parseDate(span.end) ?: continue
                if (spanEnd.isBefore(start)) continue
                if (kotlin.math.abs(ChronoUnit.DAYS.between(spanStart, start)) <= 35L) {
                    end = spanEnd
                    break
                }
            }
        }
        if (end == null && explicitStart == null) {
            val parsed = extractAcademicYearAndTerm(semester)
            if (parsed != null) {
                end = when {
                    parsed.isAutumn -> LocalDate.of(parsed.endYear, 1, 31).takeIf { !it.isBefore(start) }
                    parsed.isSpring -> LocalDate.of(parsed.endYear, 7, 31).takeIf { !it.isBefore(start) }
                    else -> null
                }
            }
        }
        var resolvedEnd = end ?: start.plusDays(153)
        if (nextStart != null && !resolvedEnd.isBefore(nextStart)) {
            val dayBeforeNext = nextStart.minusDays(1)
            resolvedEnd = if (dayBeforeNext.isBefore(start)) start else minOf(resolvedEnd, dayBeforeNext)
        }
        if (resolvedEnd.isBefore(start)) resolvedEnd = start
        return start to resolvedEnd
    }

    fun resolveCurrentSemesterId(
        semesters: List<Semester>,
        serverSemesterId: String?,
        calendarSpans: List<SemesterSpan> = emptyList(),
        today: LocalDate = schoolToday()
    ): String {
        val trimmedServer = serverSemesterId?.trim().orEmpty()
        if (semesters.isEmpty()) return trimmedServer

        data class StartEntry(val index: Int, val semester: Semester, val start: LocalDate)
        val sortedStarts = semesters.mapIndexedNotNull { idx, sem ->
            val start = parseDate(sem.startDate) ?: inferMonday(sem, calendarSpans, today) ?: return@mapIndexedNotNull null
            StartEntry(idx, sem, start)
        }.sortedWith(compareBy<StartEntry> { it.start }.thenBy { it.index })

        data class RangedSemester(val index: Int, val semester: Semester, val start: LocalDate, val end: LocalDate)
        val ranged = mutableListOf<RangedSemester>()
        for (pos in sortedStarts.indices) {
            val entry = sortedStarts[pos]
            val nextStart = sortedStarts.drop(pos + 1).firstOrNull { it.start.isAfter(entry.start) }?.start
            val range = inferRange(entry.semester, nextStart, calendarSpans, today) ?: continue
            ranged.add(RangedSemester(entry.index, entry.semester, range.first, range.second))
        }

        if (ranged.isEmpty()) {
            if (trimmedServer.isNotEmpty() && semesters.any { it.id == trimmedServer }) {
                return trimmedServer
            }
            return semesters.first().id
        }

        val active = ranged.filter { !today.isBefore(it.start) && !today.isAfter(it.end) }
        if (active.isNotEmpty()) {
            val best = active.maxWithOrNull(
                compareBy<RangedSemester> { it.start }
                    .thenBy { it.semester.id == trimmedServer }
                    .thenByDescending { it.index }
            )
            if (best != null) return best.semester.id
        }

        val latestPast = ranged.filter { !it.start.isAfter(today) }
            .maxWithOrNull(compareBy<RangedSemester> { it.start }.thenByDescending { it.index })
        val earliestFuture = ranged.filter { it.start.isAfter(today) }
            .minWithOrNull(compareBy<RangedSemester> { it.start }.thenBy { it.index })

        if (earliestFuture != null) {
            val daysUntilStart = ChronoUnit.DAYS.between(today, earliestFuture.start)
            if (daysUntilStart <= 21L) {
                return earliestFuture.semester.id
            }
        }

        if (trimmedServer.isNotEmpty() && (trimmedServer == latestPast?.semester?.id || trimmedServer == earliestFuture?.semester?.id)) {
            return trimmedServer
        }

        return latestPast?.semester?.id ?: earliestFuture?.semester?.id ?: semesters.first().id
    }
}
enum class TableKind(val wire: String, val title: String) { STUDENT("std", "学生课表"), CLASS("class", "班级课表") }
data class Shell(val studentId: String, val classId: String?, val semesterId: String, val tagId: String, val projectId: String)
data class Course(
    val key: String,
    val name: String,
    val teacher: String,
    val room: String,
    val day: Int,
    val period: Int,
    val weeks: List<Int>,
    val localId: String? = null,
    val fixedDates: Boolean = false,
    val isRemote: Boolean = false,
    val isPlaceholder: Boolean = false
) {
    fun shouldDisplay(hideRemoteCourses: Boolean): Boolean = !hideRemoteCourses || (!isRemote && !isPlaceholder)
}
data class CourseBlock(
    val key: String,
    val name: String,
    val teacher: String,
    val room: String,
    val day: Int,
    val start: Int,
    val end: Int,
    val weeks: List<Int>,
    val isRemote: Boolean = false,
    val isPlaceholder: Boolean = false,
    val occurrenceIds: List<String> = emptyList()
) {
    val id: String get() = "$key|$day|$start|$room|$teacher"
    val periodText: String get() = if (start == end) "第 $start 节" else "第 $start–$end 节"
    val weekdayLabel: String get() = weekdayLabelFor(day)
    val shortRoom: String get() = formatShortRoom(room)
    val weeksText: String get() = formatWeeksText(weeks)
    val span: Int get() = maxOf(1, end - start + 1)
    fun shouldDisplay(hideRemoteCourses: Boolean): Boolean = !hideRemoteCourses || (!isRemote && !isPlaceholder)
}

fun weekdayLabelFor(day: Int): String = "一二三四五六日"[day.coerceIn(1, 7) - 1].toString()

fun formatShortRoom(room: String): String =
    room.trim().replace(Regex("""[（(][^()（）]*[）)]$"""), "").trim()

fun formatWeeksText(weeks: List<Int>): String {
    val values = weeks.filter { it in 1..30 }.distinct().sorted()
    if (values.isEmpty()) return ""
    var start = values.first()
    var end = start
    val parts = mutableListOf<String>()
    for (index in 1 until values.size) {
        val value = values[index]
        if (value == end + 1) {
            end = value
            continue
        }
        parts.add(if (start == end) "$start" else "$start-$end")
        start = value
        end = value
    }
    parts.add(if (start == end) "$start" else "$start-$end")
    return "第${parts.joinToString(",")}周"
}

/** Merge contiguous periods per week across an entire course list, preserving occurrenceIds. */
fun courseBlocksFrom(courses: List<Course>): List<CourseBlock> {
    data class GroupKey(val day: Int, val key: String, val room: String, val teacher: String, val localSeries: String?)
    val groups = courses.groupBy { item ->
        val localSeries = item.localId?.takeIf { it.startsWith("local-") }?.substringBefore('|')
        GroupKey(item.day, item.key, item.room, item.teacher, localSeries)
    }
    val merged = linkedMapOf<List<String>, CourseBlock>()
    groups.values.forEach { items ->
        val ordered = items.sortedWith(compareBy({ it.period }, { it.occurrenceId() }))
        val allWeeks = items.flatMap { it.weeks }.filter { it in 1..30 }.distinct().sorted()
        allWeeks.forEach { week ->
            val runs = mutableListOf<MutableList<Course>>()
            ordered.filter { week in it.weeks }.forEach { item ->
                val last = runs.lastOrNull()?.lastOrNull()
                if (last != null && item.period == last.period + 1) {
                    runs.last().add(item)
                } else {
                    runs.add(mutableListOf(item))
                }
            }
            runs.forEach { run ->
                val first = run.first()
                val last = run.last()
                val ids = run.map { it.occurrenceId() }
                val existing = merged[ids]
                if (existing != null) {
                    merged[ids] = existing.copy(weeks = (existing.weeks + week).distinct().sorted())
                } else {
                    merged[ids] = CourseBlock(
                        key = first.key,
                        name = first.name,
                        teacher = first.teacher,
                        room = first.room,
                        day = first.day,
                        start = first.period,
                        end = last.period,
                        weeks = listOf(week),
                        isRemote = run.any { it.isRemote },
                        isPlaceholder = run.any { it.isPlaceholder },
                        occurrenceIds = ids
                    )
                }
            }
        }
    }
    return merged.values.sortedWith(compareBy({ it.day }, { it.start }, { it.key }, { it.occurrenceIds.firstOrNull().orEmpty() }))
}
data class Timetable(
    val account: String,
    val semester: Semester,
    val kind: TableKind,
    val courses: List<Course>,
    val unitCount: Int,
    val monday: String,
    val fetchedAt: Long,
    val includesHiddenCourses: Boolean? = null
)

fun Timetable.parsedMonday(): LocalDate? =
    monday.takeIf { it.isNotBlank() }?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

fun Timetable.firstWeekWithCourses(hideRemoteCourses: Boolean = true): Int =
    courses.asSequence()
        .filter { it.shouldDisplay(hideRemoteCourses) }
        .flatMap { it.weeks.asSequence() }
        .filter { it in 1..30 }
        .minOrNull() ?: 1
data class ParsedTable(val courses: List<Course>, val unitCount: Int, val rawCount: Int)

// Filter by week BEFORE merging periods; otherwise alternating weeks create phantom lessons.
fun blocksFor(courses: List<Course>, week: Int, hideRemoteCourses: Boolean = false): List<CourseBlock> = courses
    .filter { week in it.weeks && it.shouldDisplay(hideRemoteCourses) }
    .groupBy {
        val localSeries = it.localId?.takeIf { id -> id.startsWith("local-") }?.substringBefore('|')
        listOf(it.key, it.day, it.room, it.teacher, localSeries)
    }.values.flatMap { entries ->
        val runs = mutableListOf<MutableList<Course>>()
        entries.distinctBy { it.period }.sortedBy { it.period }.forEach { course ->
            if (runs.lastOrNull()?.last()?.period?.plus(1) == course.period) runs.last().add(course)
            else runs.add(mutableListOf(course))
        }
        runs.map { run ->
            val first = run.first()
            CourseBlock(
                first.key,
                first.name,
                first.teacher,
                first.room,
                first.day,
                first.period,
                run.last().period,
                run.flatMap { it.weeks }.distinct().sorted(),
                isRemote = run.any { it.isRemote },
                isPlaceholder = run.any { it.isPlaceholder },
                occurrenceIds = run.map { it.occurrenceId() }
            )
        }
    }.sortedWith(compareBy({ it.day }, { it.start }, { it.key }))

/** Keep calendar consumers outside the teaching range empty; weekOf is for the bounded UI selector. */
fun coursesOn(table: Timetable?, date: LocalDate, hideRemoteCourses: Boolean = false): List<CourseBlock> {
    val monday = table?.parsedMonday() ?: return emptyList()
    val week = Math.floorDiv(ChronoUnit.DAYS.between(monday, date), 7).toInt() + 1
    return if (week in 1..30) blocksFor(table.courses, week, hideRemoteCourses).filter { it.day == date.dayOfWeek.value } else emptyList()
}

object Periods {
    @Volatile
    private var currentConfig: PeriodScheduleConfig = PeriodScheduleConfig.xatuDefault

    var current: PeriodScheduleConfig
        get() = currentConfig
        set(value) {
            synchronized(this) {
                currentConfig = value.normalized()
            }
        }

    val starts: List<String> get() = currentConfig.slots.map { it.start }
    val ends: List<String> get() = currentConfig.slots.map { it.end }
    val periodCount: Int get() = currentConfig.periodCount

    fun startTime(period: Int, config: PeriodScheduleConfig = currentConfig): String =
        config.slots.getOrNull(period - 1)?.start.orEmpty()

    fun endTime(period: Int, config: PeriodScheduleConfig = currentConfig): String =
        config.slots.getOrNull(period - 1)?.end.orEmpty()

    fun isJiaoSanEarly(block: CourseBlock, config: PeriodScheduleConfig = currentConfig): Boolean =
        config.allowsJiaoSanEarly && block.start == 3 && block.end == 4 && "教3" in block.room

    // Display-only hint: actual ranges and reminders retain the building-specific schedule.
    fun gridStartLabel(period: Int, config: PeriodScheduleConfig = currentConfig): String =
        if (config.allowsJiaoSanEarly && period == 3) "10:10/10:20" else startTime(period, config)

    fun range(block: CourseBlock, config: PeriodScheduleConfig = currentConfig): String =
        if (isJiaoSanEarly(block, config)) "10:10–11:40" else range(block.start, block.end, config)

    fun range(start: Int, end: Int, config: PeriodScheduleConfig = currentConfig): String {
        val s = startTime(start, config)
        val e = endTime(end, config)
        if (s.isEmpty() || e.isEmpty()) return ""
        return "$s–$e"
    }
}
