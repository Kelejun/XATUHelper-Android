package com.xatune.app.model

import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit

/** 截止时间紧急程度分组标题。 */
enum class DeadlineUrgency(val title: String) {
    OVERDUE("已逾期"),
    TODAY("今天截止"),
    WITHIN_THREE_DAYS("3 天内"),
    WITHIN_SEVEN_DAYS("7 天内"),
    LATER("更晚"),
    NO_DEADLINE("未设截止时间")
}

/** 日视图时间线条目：课程块、教务考试、自建/导入日程条目。 */
sealed class DayEntry {
    abstract val id: String
    abstract val sortDate: Long
    abstract val endDate: Long?

    data class Course(val block: CourseBlock, val startMillis: Long, val endMillis: Long) : DayEntry() {
        override val id: String get() = "course-${block.id}-${startMillis / 1000}"
        override val sortDate: Long get() = startMillis
        override val endDate: Long? get() = endMillis
    }

    data class OfficialExam(val exam: Exam, val startMillis: Long, val endMillis: Long?) : DayEntry() {
        override val id: String get() = "exam-${exam.id}"
        override val sortDate: Long get() = startMillis
        override val endDate: Long? get() = endMillis
    }

    data class Item(val item: ScheduleItem) : DayEntry() {
        override val id: String get() = "item-${item.id}"
        override val sortDate: Long get() = item.startDate ?: item.resolvedDeadline ?: Long.MAX_VALUE
        override val endDate: Long? get() = item.endDate ?: item.resolvedDeadline
    }

    fun sortDateOn(day: LocalDate): Long = when (this) {
        is Course -> startMillis
        is OfficialExam -> startMillis
        is Item -> item.timelineMoment(day)?.sortDate ?: sortDate
    }

    fun endDateOn(day: LocalDate): Long? = when (this) {
        is Course -> endMillis
        is OfficialExam -> endMillis
        is Item -> item.timelineMoment(day)?.endDate ?: endDate
    }
}

data class DaySchedule(
    val date: LocalDate,
    val pinnedItems: List<ScheduleItem>,
    val timelineEntries: List<DayEntry>
) {
    val isEmpty: Boolean get() = pinnedItems.isEmpty() && timelineEntries.isEmpty()
}

data class DeadlineBucket(val urgency: DeadlineUrgency, val items: List<ScheduleItem>)

data class DeadlinePreset(val label: String, val dateTimeMillis: Long)

/** 「考试安排」页面与首页「下一场考试」的统一投影条目。 */
data class ExamDisplayItem(
    val exam: Exam,
    val scheduleItem: ScheduleItem?,
    val startMillis: Long?,
    val endMillis: Long?,
    val isCompleted: Boolean = false
) {
    val id: String get() = exam.id
    val isCustom: Boolean get() = scheduleItem != null
    val isOnline: Boolean get() = scheduleItem?.kind == ScheduleItemKind.ONLINE_EXAM

    fun isEnded(now: Long): Boolean {
        if (isCompleted) return true
        val item = scheduleItem
        if (item != null) return item.isEnded(now)
        return exam.isEnded(millisToZoned(now), startOfDay(now))
    }

    fun daysUntil(today: LocalDate, anchor: LocalDate = today): Int? {
        val targetDay = startMillis?.let { startOfDay(it) } ?: exam.date(anchor) ?: return null
        return ChronoUnit.DAYS.between(today, targetDay).toInt()
    }
}

/** 纯函数日程与 DDL 聚合引擎（移植自 iOS ScheduleAggregator）。 */
object ScheduleAggregator {
    private const val LAST_WEEK = 30

    /** 1...7（周一 = 1 ... 周日 = 7） */
    fun isoWeekday(date: LocalDate): Int = date.dayOfWeek.value

    fun weekIndex(date: LocalDate, monday: LocalDate): Int {
        val days = ChronoUnit.DAYS.between(monday, date)
        return Math.floorDiv(days, 7L).toInt() + 1
    }

    /** 根据传入作息配置计算某天课程块的具体起止时刻（epoch millis）。 */
    fun courseInterval(
        block: CourseBlock,
        date: LocalDate,
        periodSchedule: PeriodScheduleConfig = PeriodScheduleConfig.xatuDefault
    ): Pair<Long, Long> {
        val isJiaoSanEarly = periodSchedule.allowsJiaoSanEarly &&
            block.start == 3 && block.end == 4 && block.room.contains("教3")
        val startText: String
        val endText: String
        if (isJiaoSanEarly) {
            startText = "10:10"
            endText = "11:40"
        } else {
            val slots = periodSchedule.slots
            val startIdx = (block.start - 1).coerceIn(0, (slots.size - 1).coerceAtLeast(0))
            val endIdx = (block.end - 1).coerceIn(startIdx, (slots.size - 1).coerceAtLeast(0))
            startText = if (slots.isEmpty()) PeriodScheduleConfig.xatuDefault.slots.getOrNull(block.start - 1)?.start.orEmpty() else slots[startIdx].start
            endText = if (slots.isEmpty()) PeriodScheduleConfig.xatuDefault.slots.getOrNull(block.end - 1)?.end.orEmpty() else slots[endIdx].end
        }
        val startMinutes = PeriodScheduleConfig.parseMinutes(startText) ?: (8 * 60)
        val endMinutes = maxOf(startMinutes + 1, PeriodScheduleConfig.parseMinutes(endText) ?: (startMinutes + 45))
        val dayStart = date.atStartOfDay(SchoolZone).toInstant().toEpochMilli()
        val start = dayStart + startMinutes * 60_000L
        val end = dayStart + endMinutes * 60_000L
        return start to end
    }

    /** 聚合某一天的完整日程（课程 + 教务考试 + 自建/导入日程与当天截止 DDL）。 */
    fun daySchedule(
        table: Timetable?,
        exams: List<Exam>,
        scheduleItems: List<ScheduleItem>,
        date: LocalDate,
        now: Long,
        periodSchedule: PeriodScheduleConfig = PeriodScheduleConfig.xatuDefault,
        hideRemoteCourses: Boolean = true
    ): DaySchedule {
        val anchor = startOfDay(now)
        val weekday = isoWeekday(date)
        val monday = table?.parsedMonday()
        val week = monday?.let { weekIndex(date, it) } ?: 0

        val timeline = mutableListOf<DayEntry>()

        if (table != null && week in 1..LAST_WEEK) {
            val dayBlocks = blocksFor(table.courses, week, hideRemoteCourses).filter { it.day == weekday }
            for (block in dayBlocks) {
                val (start, end) = courseInterval(block, date, periodSchedule)
                timeline.add(DayEntry.Course(block, start, end))
            }
        }

        for (exam in exams) {
            val examDay = exam.date(anchor) ?: continue
            if (examDay != date) continue
            val start = exam.startAt(anchor)?.toInstant()?.toEpochMilli() ?: continue
            val end = exam.endAt(anchor)?.toInstant()?.toEpochMilli()
            timeline.add(DayEntry.OfficialExam(exam, start, end))
        }

        val pinned = mutableListOf<ScheduleItem>()
        for (item in scheduleItems) {
            if (!item.occursOn(date)) continue
            if (item.timelineMoment(date) != null) {
                timeline.add(DayEntry.Item(item))
            } else {
                pinned.add(item)
            }
        }

        val sortedPinned = pinned.sortedWith(Comparator { lhs, rhs ->
            if (lhs.isCompleted != rhs.isCompleted) return@Comparator if (!lhs.isCompleted) -1 else 1
            val leftTime = lhs.effectiveDeadline ?: Long.MAX_VALUE
            val rightTime = rhs.effectiveDeadline ?: Long.MAX_VALUE
            if (leftTime != rightTime) return@Comparator leftTime.compareTo(rightTime)
            lhs.title.compareTo(rhs.title)
        })

        val sortedTimeline = timeline.sortedWith(compareBy<DayEntry> { it.sortDateOn(date) }.thenBy { it.id })

        return DaySchedule(date = date, pinnedItems = sortedPinned, timelineEntries = sortedTimeline)
    }

    fun hasActivity(
        date: LocalDate,
        table: Timetable?,
        exams: List<Exam>,
        scheduleItems: List<ScheduleItem>,
        now: Long,
        periodSchedule: PeriodScheduleConfig = PeriodScheduleConfig.xatuDefault,
        hideRemoteCourses: Boolean = true
    ): Boolean {
        val anchor = startOfDay(now)
        val weekday = isoWeekday(date)
        val monday = table?.parsedMonday()
        val week = monday?.let { weekIndex(date, it) } ?: 0

        if (table != null && week in 1..LAST_WEEK) {
            if (blocksFor(table.courses, week, hideRemoteCourses).any { it.day == weekday }) return true
        }
        if (exams.any { exam ->
                val examDay = exam.date(anchor) ?: return@any false
                examDay == date && exam.startAt(anchor) != null
            }
        ) return true
        return scheduleItems.any { it.occursOn(date) }
    }

    /** 跨天 DDL 分组：已逾期 → 今天截止 → 3 天内 → 7 天内 → 更晚 → 未设截止时间。 */
    fun deadlineBuckets(
        items: List<ScheduleItem>,
        kind: ScheduleItemKind? = null,
        now: LocalDate = schoolToday(),
        nowMillis: Long = now.atStartOfDay(SchoolZone).toInstant().toEpochMilli(),
        includeCompleted: Boolean = false
    ): List<DeadlineBucket> {
        val filtered = items.filter { item ->
            if (!item.kind.isDeadlineBased) return@filter false
            if (kind != null && item.kind != kind) return@filter false
            if (!includeCompleted && item.isCompleted) return@filter false
            !item.isCompleted
        }

        val todayStart = now.atStartOfDay(SchoolZone).toInstant().toEpochMilli()
        val tomorrowStart = now.plusDays(1).atStartOfDay(SchoolZone).toInstant().toEpochMilli()
        val threeDayEnd = now.plusDays(4).atStartOfDay(SchoolZone).toInstant().toEpochMilli()
        val sevenDayEnd = now.plusDays(8).atStartOfDay(SchoolZone).toInstant().toEpochMilli()

        val grouped = linkedMapOf<DeadlineUrgency, MutableList<ScheduleItem>>()
        for (item in filtered) {
            val ddl = item.resolvedDeadline
            val bucket = if (ddl == null) {
                DeadlineUrgency.NO_DEADLINE
            } else if (ddl < nowMillis) {
                DeadlineUrgency.OVERDUE
            } else if (ddl < tomorrowStart) {
                DeadlineUrgency.TODAY
            } else if (ddl < threeDayEnd) {
                DeadlineUrgency.WITHIN_THREE_DAYS
            } else if (ddl < sevenDayEnd) {
                DeadlineUrgency.WITHIN_SEVEN_DAYS
            } else {
                DeadlineUrgency.LATER
            }
            grouped.getOrPut(bucket) { mutableListOf() }.add(item)
        }

        return DeadlineUrgency.entries.mapNotNull { urgency ->
            val list = grouped[urgency] ?: return@mapNotNull null
            if (list.isEmpty()) return@mapNotNull null
            val sorted = if (urgency == DeadlineUrgency.NO_DEADLINE) {
                list.sortedWith(Comparator { lhs, rhs ->
                    val lTasks = lhs.remainingTaskCount ?: -1
                    val rTasks = rhs.remainingTaskCount ?: -1
                    if (lTasks != rTasks) return@Comparator rTasks.compareTo(lTasks)
                    if (lhs.courseName != rhs.courseName) return@Comparator lhs.courseName.compareTo(rhs.courseName)
                    lhs.title.compareTo(rhs.title)
                })
            } else {
                list.sortedWith(Comparator { lhs, rhs ->
                    val l = lhs.resolvedDeadline ?: Long.MAX_VALUE
                    val r = rhs.resolvedDeadline ?: Long.MAX_VALUE
                    if (l == r) lhs.title.compareTo(rhs.title) else l.compareTo(r)
                })
            }
            DeadlineBucket(urgency, sorted)
        }
    }

    /** 近期未完成 DDL（供首页紧凑卡片使用，包含已逾期未完成项）。 */
    fun upcomingDeadlines(
        items: List<ScheduleItem>,
        limit: Int = 4,
        now: LocalDate = schoolToday()
    ): List<ScheduleItem> {
        val candidates = items
            .filter { it.kind.isDeadlineBased && !it.isCompleted && it.resolvedDeadline != null }
            .sortedWith(Comparator { lhs, rhs ->
                val l = lhs.resolvedDeadline ?: Long.MAX_VALUE
                val r = rhs.resolvedDeadline ?: Long.MAX_VALUE
                if (l == r) lhs.title.compareTo(rhs.title) else l.compareTo(r)
            })
        return candidates.take(maxOf(0, limit))
    }

    /** 汇总近期（如 7 天内或已逾期）未完成 DDL 数量，返回 (overdue, urgent)。 */
    fun urgentDeadlineCount(
        items: List<ScheduleItem>,
        now: Long = System.currentTimeMillis(),
        withinDays: Int = 7
    ): Pair<Int, Int> {
        val today = startOfDay(now)
        val cutoff = today.plusDays((withinDays + 1).toLong()).atStartOfDay(SchoolZone).toInstant().toEpochMilli()
        var overdue = 0
        var urgent = 0
        for (item in items) {
            if (!item.kind.isDeadlineBased || item.isCompleted) continue
            val ddl = item.resolvedDeadline ?: continue
            if (ddl < now) overdue += 1 else if (ddl < cutoff) urgent += 1
        }
        return overdue to urgent
    }

    /** 合并教务考试（只读）与自建自定义考试 / 线上考试。 */
    fun mergedExamItems(
        officialExams: List<Exam>,
        scheduleItems: List<ScheduleItem>,
        includeOnlineExams: Boolean = true,
        anchor: LocalDate = schoolToday()
    ): List<ExamDisplayItem> {
        val result = mutableListOf<ExamDisplayItem>()
        for (exam in officialExams) {
            result.add(
                ExamDisplayItem(
                    exam = exam,
                    scheduleItem = null,
                    startMillis = exam.startAt(anchor)?.toInstant()?.toEpochMilli(),
                    endMillis = exam.endAt(anchor)?.toInstant()?.toEpochMilli(),
                    isCompleted = false
                )
            )
        }
        for (item in scheduleItems) {
            if (!item.kind.isExamKind) continue
            if (!includeOnlineExams && item.kind == ScheduleItemKind.ONLINE_EXAM) continue
            val projected = item.toExamRecord()
            val start = item.startDate ?: item.resolvedDeadline
            val end = item.endDate ?: item.resolvedDeadline ?: start
            result.add(
                ExamDisplayItem(
                    exam = projected,
                    scheduleItem = item,
                    startMillis = start,
                    endMillis = end,
                    isCompleted = item.isCompleted
                )
            )
        }
        return result
    }

    /** 快捷截止时间预设：今晚 23:59、明晚 23:59、3天后、本周日、下周。 */
    fun deadlinePresets(now: Long = System.currentTimeMillis()): List<DeadlinePreset> {
        val today = startOfDay(now)
        val weekday = isoWeekday(today)
        val thisSundayOffset = 7 - weekday
        val specs = listOf(
            "今晚 23:59" to 0,
            "明晚 23:59" to 1,
            "3天后" to 3,
            "本周日" to thisSundayOffset,
            "下周" to 7
        )
        return specs.map { (title, dayOffset) ->
            val targetDay = today.plusDays(dayOffset.toLong())
            DeadlinePreset(
                label = title,
                dateTimeMillis = targetDay.atTime(LocalTime.of(23, 59)).atZone(SchoolZone).toInstant().toEpochMilli()
            )
        }
    }

    /** 获取最近一场未结束、未完成的考试（教务考试 + 自建/可选线上考试）。 */
    fun nextUpcomingExam(
        officialExams: List<Exam>,
        scheduleItems: List<ScheduleItem>,
        includeOnlineExams: Boolean = false,
        now: Long = System.currentTimeMillis(),
        anchor: LocalDate = startOfDay(now)
    ): ExamDisplayItem? {
        return mergedExamItems(officialExams, scheduleItems, includeOnlineExams = true, anchor = anchor)
            .filter { item ->
                if (item.isEnded(now)) return@filter false
                if (!includeOnlineExams && item.isOnline) return@filter false
                item.startMillis != null || item.exam.date(anchor) != null
            }
            .sortedWith(Comparator { lhs, rhs ->
                val lDate = lhs.startMillis
                    ?: lhs.exam.startAt(anchor)?.toInstant()?.toEpochMilli()
                    ?: Long.MAX_VALUE
                val rDate = rhs.startMillis
                    ?: rhs.exam.startAt(anchor)?.toInstant()?.toEpochMilli()
                    ?: Long.MAX_VALUE
                if (lDate != rDate) return@Comparator lDate.compareTo(rDate)
                lhs.exam.course.compareTo(rhs.exam.course)
            })
            .firstOrNull()
    }
}

/** 预计算的日历活动索引，供周历分页条 O(1) 查询课程与教务考试红点。 */
class ScheduleActivityIndex(
    val courseWeekdaysByWeek: Map<Int, Set<Int>>,
    val examDays: Set<LocalDate>
) {
    constructor(
        table: Timetable?,
        hideRemoteCourses: Boolean,
        officialExams: List<Exam>,
        anchor: LocalDate = schoolToday()
    ) : this(
        courseWeekdaysByWeek = buildCourseWeekdays(table, hideRemoteCourses),
        examDays = buildExamDays(officialExams, anchor)
    )

    fun hasActivity(
        date: LocalDate,
        weekOneMonday: LocalDate,
        items: List<ScheduleItem>
    ): Boolean {
        val weekday = ScheduleAggregator.isoWeekday(date)
        val week = ScheduleAggregator.weekIndex(date, weekOneMonday)
        if (week in 1..30 && courseWeekdaysByWeek[week]?.contains(weekday) == true) return true
        if (date in examDays) return true
        return items.any { it.occursOn(date) }
    }

    companion object {
        private fun buildCourseWeekdays(table: Timetable?, hideRemoteCourses: Boolean): Map<Int, Set<Int>> {
            if (table == null) return emptyMap()
            val weekMap = mutableMapOf<Int, MutableSet<Int>>()
            val weeks = table.courses.asSequence()
                .filter { it.shouldDisplay(hideRemoteCourses) }
                .flatMap { it.weeks.asSequence() }
                .filter { it in 1..30 }
                .toSet()
            for (week in weeks) {
                for (block in blocksFor(table.courses, week, hideRemoteCourses)) {
                    if (block.weeks.contains(week)) {
                        weekMap.getOrPut(week) { mutableSetOf() }.add(block.day)
                    }
                }
            }
            return weekMap
        }

        private fun buildExamDays(exams: List<Exam>, anchor: LocalDate): Set<LocalDate> {
            val days = mutableSetOf<LocalDate>()
            for (exam in exams) {
                val examDay = exam.date(anchor) ?: continue
                if (exam.startAt(anchor) != null) days.add(examDay)
            }
            return days
        }
    }
}

/** 预计算的日历与时间线索引：课程按 (周, 星期) 预合并、考试与日程按天分桶，供滑动期间 O(1) 查询。 */
class ScheduleDataIndex(
    val timetable: Timetable?,
    weekOneMonday: LocalDate,
    val periodSchedule: PeriodScheduleConfig,
    hideRemoteCourses: Boolean,
    officialExams: List<Exam>,
    items: List<ScheduleItem>,
    anchor: LocalDate = schoolToday()
) {
    data class IndexedOfficialExam(val exam: Exam, val start: Long, val end: Long?)

    val blocksByWeekAndDay: Map<Int, Map<Int, List<CourseBlock>>>
    val officialExamsByDay: Map<LocalDate, List<IndexedOfficialExam>>
    val itemsByDay: Map<LocalDate, List<ScheduleItem>>
    val multiDayItems: List<ScheduleItem>
    val activeDays: List<LocalDate>
    val weekOneMonday: LocalDate

    init {
        this.weekOneMonday = weekOneMonday
        val tables = timetable

        val weekMap = mutableMapOf<Int, Map<Int, List<CourseBlock>>>()
        if (tables != null) {
            val weeks = tables.courses.asSequence()
                .filter { it.shouldDisplay(hideRemoteCourses) }
                .flatMap { it.weeks.asSequence() }
                .filter { it in 1..30 }
                .toSet()
            for (week in weeks) {
                val blocks = blocksFor(tables.courses, week, hideRemoteCourses).filter { week in it.weeks }
                if (blocks.isNotEmpty()) {
                    weekMap[week] = blocks.groupBy { it.day }
                }
            }
        }
        this.blocksByWeekAndDay = weekMap

        val examMap = mutableMapOf<LocalDate, MutableList<IndexedOfficialExam>>()
        for (exam in officialExams) {
            val examDay = exam.date(anchor) ?: continue
            val start = exam.startAt(anchor)?.toInstant()?.toEpochMilli() ?: continue
            val end = exam.endAt(anchor)?.toInstant()?.toEpochMilli()
            examMap.getOrPut(examDay) { mutableListOf() }.add(IndexedOfficialExam(exam, start, end))
        }
        this.officialExamsByDay = examMap

        val dayItemsMap = mutableMapOf<LocalDate, MutableList<ScheduleItem>>()
        val multiDay = mutableListOf<ScheduleItem>()

        for (item in items) {
            if (item.kind.isDeadlineBased) {
                var ddlDay: LocalDate? = null
                val ddl = item.resolvedDeadline
                if (ddl != null) {
                    val day = startOfDay(ddl)
                    ddlDay = day
                    dayItemsMap.getOrPut(day) { mutableListOf() }.add(item)
                }
                if (item.kind == ScheduleItemKind.ONLINE_EXAM) {
                    val start = item.startDate
                    if (start != null) {
                        val startDay = startOfDay(start)
                        if (startDay != ddlDay) {
                            dayItemsMap.getOrPut(startDay) { mutableListOf() }.add(item)
                        }
                    }
                }
                continue
            }

            val start = item.startDate
            if (start == null) {
                val end = item.endDate
                if (end != null) {
                    dayItemsMap.getOrPut(startOfDay(end)) { mutableListOf() }.add(item)
                }
                continue
            }

            if (item.isAllDay) {
                val startDay = startOfDay(start)
                val endDay = startOfDay(maxOf(start, item.endDate ?: start))
                if (startDay == endDay) {
                    dayItemsMap.getOrPut(startDay) { mutableListOf() }.add(item)
                } else {
                    multiDay.add(item)
                }
                continue
            }

            val end = maxOf(start, item.endDate ?: start)
            val startDay = startOfDay(start)
            if (end == start) {
                dayItemsMap.getOrPut(startDay) { mutableListOf() }.add(item)
            } else {
                val nextDayStart = startDay.plusDays(1).atStartOfDay(SchoolZone).toInstant().toEpochMilli()
                if (end <= nextDayStart) {
                    dayItemsMap.getOrPut(startDay) { mutableListOf() }.add(item)
                } else {
                    multiDay.add(item)
                }
            }
        }

        this.itemsByDay = dayItemsMap
        this.multiDayItems = multiDay

        val activeDaySet = mutableSetOf<LocalDate>()
        for ((week, dayMap) in weekMap) {
            if (week !in 1..30) continue
            for ((weekday, blocks) in dayMap) {
                if (blocks.isEmpty()) continue
                val offsetDays = (week - 1) * 7 + (weekday - 1)
                activeDaySet.add(weekOneMonday.plusDays(offsetDays.toLong()))
            }
        }
        for ((day, exams) in examMap) {
            if (exams.isNotEmpty()) activeDaySet.add(day)
        }
        for ((day, dayItems) in dayItemsMap) {
            if (dayItems.isNotEmpty()) activeDaySet.add(day)
        }
        for (item in multiDay) {
            val start = item.startDate ?: continue
            val startDay = startOfDay(start)
            val rawEnd = maxOf(start, item.endDate ?: start)
            val endDay = startOfDay(rawEnd)
            val spanDays = ChronoUnit.DAYS.between(startDay, endDay).toInt().coerceIn(0, 365)
            for (offset in 0..spanDays) {
                val day = startDay.plusDays(offset.toLong())
                if (item.occursOn(day)) activeDaySet.add(day)
            }
        }
        this.activeDays = activeDaySet.sorted()
    }

    fun exactRowIndex(date: LocalDate): Int? {
        if (activeDays.isEmpty()) return null
        var low = 0
        var high = activeDays.size - 1
        while (low <= high) {
            val mid = (low + high) / 2
            val midDay = activeDays[mid]
            when {
                midDay == date -> return mid
                midDay < date -> low = mid + 1
                else -> high = mid - 1
            }
        }
        return null
    }

    fun targetRowIndex(date: LocalDate): Int? {
        if (activeDays.isEmpty()) return null
        var low = 0
        var high = activeDays.size
        while (low < high) {
            val mid = (low + high) / 2
            if (activeDays[mid] < date) low = mid + 1 else high = mid
        }
        return if (low < activeDays.size) low else activeDays.size - 1
    }

    fun hasActivity(date: LocalDate): Boolean {
        val weekday = ScheduleAggregator.isoWeekday(date)
        val week = ScheduleAggregator.weekIndex(date, weekOneMonday)
        if (week in 1..30) {
            val dayBlocks = blocksByWeekAndDay[week]?.get(weekday)
            if (!dayBlocks.isNullOrEmpty()) return true
        }
        if (!officialExamsByDay[date].isNullOrEmpty()) return true
        if (!itemsByDay[date].isNullOrEmpty()) return true
        return multiDayItems.any { it.occursOn(date) }
    }

    fun daySchedule(date: LocalDate): DaySchedule {
        val weekday = ScheduleAggregator.isoWeekday(date)
        val week = ScheduleAggregator.weekIndex(date, weekOneMonday)

        val timeline = mutableListOf<DayEntry>()

        if (week in 1..30) {
            val dayBlocks = blocksByWeekAndDay[week]?.get(weekday)
            if (dayBlocks != null) {
                for (block in dayBlocks) {
                    val (start, end) = ScheduleAggregator.courseInterval(block, date, periodSchedule)
                    timeline.add(DayEntry.Course(block, start, end))
                }
            }
        }

        officialExamsByDay[date]?.forEach { entry ->
            timeline.add(DayEntry.OfficialExam(entry.exam, entry.start, entry.end))
        }

        val pinned = mutableListOf<ScheduleItem>()

        fun appendItem(item: ScheduleItem) {
            if (item.timelineMoment(date) != null) {
                timeline.add(DayEntry.Item(item))
            } else {
                pinned.add(item)
            }
        }

        itemsByDay[date]?.forEach { appendItem(it) }
        for (item in multiDayItems) {
            if (item.occursOn(date)) appendItem(item)
        }

        val sortedPinned = if (pinned.size > 1) {
            pinned.sortedWith(Comparator { lhs, rhs ->
                if (lhs.isCompleted != rhs.isCompleted) return@Comparator if (!lhs.isCompleted) -1 else 1
                val leftTime = lhs.effectiveDeadline ?: Long.MAX_VALUE
                val rightTime = rhs.effectiveDeadline ?: Long.MAX_VALUE
                if (leftTime != rightTime) return@Comparator leftTime.compareTo(rightTime)
                lhs.title.compareTo(rhs.title)
            })
        } else pinned

        val sortedTimeline = if (timeline.size > 1) {
            timeline.sortedWith(compareBy<DayEntry> { it.sortDateOn(date) }.thenBy { it.id })
        } else timeline

        return DaySchedule(date = date, pinnedItems = sortedPinned, timelineEntries = sortedTimeline)
    }

    fun estimatedRowHeight(date: LocalDate): Int {
        val weekday = ScheduleAggregator.isoWeekday(date)
        val week = ScheduleAggregator.weekIndex(date, weekOneMonday)

        var timelineCount = 0
        var pinnedCount = 0

        if (week in 1..30) {
            val dayBlocks = blocksByWeekAndDay[week]?.get(weekday)
            if (dayBlocks != null) timelineCount += dayBlocks.size
        }
        officialExamsByDay[date]?.let { timelineCount += it.size }
        itemsByDay[date]?.forEach { item ->
            if (item.timelineMoment(date) != null) timelineCount += 1 else pinnedCount += 1
        }
        for (item in multiDayItems) {
            if (item.occursOn(date)) {
                if (item.timelineMoment(date) != null) timelineCount += 1 else pinnedCount += 1
            }
        }

        if (pinnedCount == 0 && timelineCount == 0) return 72
        return 52 + pinnedCount * 66 + timelineCount * 71
    }

    companion object {
        fun empty(): ScheduleDataIndex = ScheduleDataIndex(
            timetable = null,
            weekOneMonday = schoolToday(),
            periodSchedule = PeriodScheduleConfig.xatuDefault,
            hideRemoteCourses = true,
            officialExams = emptyList(),
            items = emptyList()
        )
    }
}

/** 课程建议匹配排序器：精确/前缀/包含匹配课程名及标题命中课程置顶。 */
object ScheduleCourseMatcher {
    fun ranked(candidates: List<String>, courseName: String, title: String = ""): List<String> {
        val seen = mutableSetOf<String>()
        val unique = candidates
            .map { it.trim() }
            .filter { it.isNotEmpty() && seen.add(it) }

        val queryCourse = courseName.trim()
        val queryTitle = title.trim()

        return unique.sortedWith(Comparator { lhs, rhs ->
            val lRank = matchRank(lhs, queryCourse, queryTitle)
            val rRank = matchRank(rhs, queryCourse, queryTitle)
            if (lRank != rRank) return@Comparator lRank.compareTo(rRank)
            lhs.compareTo(rhs, ignoreCase = true)
        })
    }

    private fun matchRank(candidate: String, queryCourse: String, queryTitle: String): Int {
        val lowCandidate = candidate.lowercase()
        val lowCourse = queryCourse.lowercase()
        if (lowCourse.isNotEmpty()) {
            if (lowCandidate == lowCourse) return 0
            if (lowCandidate.startsWith(lowCourse) || lowCourse.startsWith(lowCandidate)) return 1
            if (lowCandidate.contains(lowCourse) || lowCourse.contains(lowCandidate)) return 2
        }
        val lowTitle = queryTitle.lowercase()
        if (lowTitle.isNotEmpty()) {
            if (lowTitle.contains(lowCandidate) || (lowCandidate.length >= 2 && lowCandidate.contains(lowTitle))) {
                return 3
            }
        }
        return 4
    }
}
