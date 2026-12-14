package com.xatune.app.model

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/** 日程与考试展示开关设置键。 */
object ScheduleDisplaySettings {
    const val INCLUDE_ONLINE_EXAM_IN_NEXT_EXAM_KEY = "scheduleIncludeOnlineExamInNextExam"
}

/** 日程与待办条目的类型。 */
enum class ScheduleItemKind(val label: String, val shortLabel: String) {
    EVENT("日程", "日程"),
    HOMEWORK("作业", "作业"),
    CUSTOM_EXAM("自定义考试", "考试"),
    ONLINE_EXAM("线上考试", "线上考"),
    ONLINE_STUDY("线上学习", "线上课");

    /** 是否属于以截止时间（DDL）为核心的待办类条目。 */
    val isDeadlineBased: Boolean
        get() = this == HOMEWORK || this == ONLINE_EXAM || this == ONLINE_STUDY

    /** 是否会在「考试安排」与首页「下一场考试」中展示。 */
    val isExamKind: Boolean
        get() = this == CUSTOM_EXAM || this == ONLINE_EXAM

    /** 是否支持勾选完成。 */
    val supportsCompletion: Boolean
        get() = isDeadlineBased

    companion object {
        /** Gson 反序列化容错：未知值回退为 EVENT。 */
        @JvmStatic
        fun fromWire(raw: String?): ScheduleItemKind = entries.firstOrNull { it.name.equals(raw, true) } ?: EVENT
    }
}

/** 日程来源：一期仅 manual，二期学习通同步使用 chaoxing。 */
enum class ScheduleItemSource {
    MANUAL, CHAOXING;

    companion object {
        @JvmStatic
        fun fromWire(raw: String?): ScheduleItemSource = entries.firstOrNull { it.name.equals(raw, true) } ?: MANUAL
    }
}

/**
 * 用户自建或外部平台导入的日程 / 作业 / 考试 / 线上学习条目。
 * 时间字段统一使用 epoch millis（Asia/Shanghai 展示），与 iOS 字段语义一一对应。
 */
data class ScheduleItem(
    val id: String = java.util.UUID.randomUUID().toString(),
    val kind: ScheduleItemKind = ScheduleItemKind.EVENT,
    val title: String = "",
    val courseName: String = "",
    val startDate: Long? = null,
    val endDate: Long? = null,
    val deadline: Long? = null,
    val deadlineAnchor: Long? = null,
    val remainingSecondsAtSync: Long? = null,
    val remoteStatusText: String? = null,
    val isAllDay: Boolean = false,
    val location: String = "",
    val seat: String = "",
    val durationMinutes: Int? = null,
    val remainingTaskCount: Int? = null,
    val note: String = "",
    val isCompleted: Boolean = false,
    val completedAt: Long? = null,
    val manualCompleted: Boolean = false,
    val manualDeadline: Boolean = false,
    val source: ScheduleItemSource = ScheduleItemSource.MANUAL,
    val externalID: String? = null,
    val sourceURL: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
) {
    /** 实际生效的截止时间：优先显式截止时间，其次由“基准时刻 + 同步时相对剩余时间”推算。 */
    val resolvedDeadline: Long?
        get() {
            deadline?.let { return it }
            val anchor = deadlineAnchor ?: return null
            val remaining = remainingSecondsAtSync ?: return null
            return anchor + remaining * 1000L
        }

    /** 统一提取用于倒计时或归档的截止时间。 */
    val effectiveDeadline: Long?
        get() = resolvedDeadline ?: endDate ?: startDate

    /** 当前条目是否已结束（已完成或超过结束/截止时间）。 */
    fun isEnded(now: Long = System.currentTimeMillis()): Boolean {
        if (kind.supportsCompletion && isCompleted) return true
        if (isAllDay && startDate != null) {
            val dayStart = startOfDay(startDate)
            val nextDay = dayStart.plusDays(1).atStartOfDay(SchoolZone).toInstant().toEpochMilli()
            return now >= nextDay
        }
        val end = endDate ?: resolvedDeadline ?: startDate ?: return false
        return now >= end
    }

    /** 判断某条日程是否应当出现在指定日期的日视图中。 */
    fun occursOn(day: LocalDate): Boolean {
        val dayStart = day.atStartOfDay(SchoolZone).toInstant().toEpochMilli()
        val nextDayStart = day.plusDays(1).atStartOfDay(SchoolZone).toInstant().toEpochMilli()
        if (kind.isDeadlineBased) {
            val ddl = resolvedDeadline
            if (ddl != null && dayStart <= ddl && ddl < nextDayStart) return true
            val start = startDate
            if (kind == ScheduleItemKind.ONLINE_EXAM && start != null && dayStart <= start && start < nextDayStart) return true
            return false
        }
        val start = startDate
        if (start == null) {
            val end = endDate ?: return false
            return dayStart <= end && end < nextDayStart
        }
        if (isAllDay) {
            return !startOfDay(start).isAfter(day) && !day.isAfter(startOfDay(maxOf(start, endDate ?: start)))
        }
        val end = maxOf(start, endDate ?: start)
        if (end == start) return dayStart <= start && start < nextDayStart
        return start < nextDayStart && end > dayStart
    }

    /** 计算在指定日期上的时间线起止时刻；返回排序时刻/结束时刻/附加标签，全天或无时间基准返回 null。 */
    fun timelineMoment(day: LocalDate): TimelineMoment? {
        val dayStart = day.atStartOfDay(SchoolZone).toInstant().toEpochMilli()
        val nextDayStart = day.plusDays(1).atStartOfDay(SchoolZone).toInstant().toEpochMilli()
        if (kind.isDeadlineBased) {
            val start = startDate
            val ddl = resolvedDeadline
            if (kind == ScheduleItemKind.ONLINE_EXAM && start != null && ddl != null &&
                dayStart <= start && start < nextDayStart && dayStart <= ddl && ddl < nextDayStart && ddl > start
            ) {
                return TimelineMoment(start, ddl, null)
            }
            if (ddl != null && dayStart <= ddl && ddl < nextDayStart) return TimelineMoment(ddl, ddl, "截止")
            if (kind == ScheduleItemKind.ONLINE_EXAM && start != null && dayStart <= start && start < nextDayStart) {
                return TimelineMoment(start, start, "开放")
            }
            return null
        }
        if (isAllDay) return null
        val start = startDate ?: return null
        val end = endDate?.let { maxOf(start, it) }
        return TimelineMoment(start, end, null)
    }

    /** 线上学习任务点提示文案。 */
    val remainingTaskLabel: String?
        get() {
            if (kind != ScheduleItemKind.ONLINE_STUDY) return null
            val count = remainingTaskCount ?: return null
            return if (count >= 0) "剩余 $count 个任务点" else null
        }

    /** 转换为考试安排展示条目。 */
    fun toExamRecord(): Exam {
        val code = if (kind == ScheduleItemKind.ONLINE_EXAM) "线上考试" else "自定义"
        val name = if (courseName.isNotBlank() && courseName != title) courseName else ""
        return Exam(
            id = "schedule-${id}",
            course = title,
            code = code,
            name = name,
            time = examTimeText(),
            room = location,
            seat = if (kind == ScheduleItemKind.CUSTOM_EXAM) seat else "",
            note = examNoteText()
        )
    }

    private fun examTimeText(): String {
        val fmt = DateTimeFormatter.ofPattern("M月d日 HH:mm")
        val startText = startDate?.let { "yyyy-MM-dd HH:mm".let { _ -> fullTime(it) } }
        val ddl = resolvedDeadline
        if (kind == ScheduleItemKind.CUSTOM_EXAM) {
            val start = startDate ?: return ""
            val end = endDate
            if (end != null && end > start) {
                val endDay = millisToZoned(end).toLocalDate()
                val startDay = millisToZoned(start).toLocalDate()
                return if (endDay == startDay) "${fullTime(start)}-${millisToZoned(end).format(DateTimeFormatter.ofPattern("HH:mm"))}"
                else "${fullTime(start)}-${millisToZoned(end).format(DateTimeFormatter.ofPattern("MM-dd HH:mm"))}"
            }
            return fullTime(start)
        }
        if (ddl != null) {
            val ddlText = "${fullTime(ddl)} 截止"
            if (startText != null && kind == ScheduleItemKind.ONLINE_EXAM && !isSameDay(startDate, ddl)) {
                return "$startText 至 $ddlText"
            }
            return ddlText
        }
        return startText.orEmpty()
    }

    private fun examNoteText(): String {
        val parts = mutableListOf<String>()
        if (kind == ScheduleItemKind.ONLINE_EXAM) {
            val duration = durationMinutes
            if (duration != null && duration > 0) parts.add("限时 $duration 分钟")
        }
        if (note.isNotBlank()) parts.add(note)
        return parts.joinToString(" · ")
    }

    fun millisToZoned(millis: Long): ZonedDateTime = Instant.ofEpochMilli(millis).atZone(SchoolZone)
    private fun fullTime(millis: Long): String = millisToZoned(millis).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
    private fun isSameDay(a: Long?, b: Long): Boolean = a != null && millisToZoned(a).toLocalDate() == millisToZoned(b).toLocalDate()
}

data class TimelineMoment(val sortDate: Long, val endDate: Long?, val secondaryLabel: String?)

fun startOfDay(millis: Long): LocalDate = Instant.ofEpochMilli(millis).atZone(SchoolZone).toLocalDate()
fun startOfDay(date: LocalDate): LocalDateTime = date.atStartOfDay()
fun millisToZoned(millis: Long): ZonedDateTime = Instant.ofEpochMilli(millis).atZone(SchoolZone)
fun zonedToMillis(value: ZonedDateTime): Long = value.toInstant().toEpochMilli()
