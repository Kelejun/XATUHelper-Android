package com.xatune.app.model

import java.security.MessageDigest
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * 日程专用系统日历槽位。
 * Android 现有 CalendarSyncSlot 未包含日程槽位（且不能修改既有文件），
 * 因此在此单独声明；标题/内部名/颜色与 iOS 的 schedule 槽位对齐（青绿色 systemTeal）。
 */
enum class ScheduleCalendarSlot(
    val calendarTitle: String,
    val internalName: String,
    val colorArgb: Int
) {
    SCHEDULE("XATune 日程", "xatune_schedule", 0xFF0D9488.toInt())
}

data class ScheduleCalendarBucketPlan(
    val slot: ScheduleCalendarSlot,
    val events: List<PlannedCalendarEvent>
)

/**
 * 含日程的日历同步计划。
 * - [basePlan] 承载既有 COURSES / EXAMS / COMBINED 槽位（合并模式下日程事件已并入 COMBINED 桶）。
 * - [scheduleBucket] 仅分开模式且开启日程同步时出现。
 * - [obsoleteScheduleSlot] 为 true 时需要清理旧的「XATune 日程」日历。
 */
data class ScheduleCalendarPlan(
    val basePlan: CalendarSyncPlan,
    val scheduleBucket: ScheduleCalendarBucketPlan?,
    val obsoleteScheduleSlot: Boolean
) {
    val hasChanges: Boolean
        get() = basePlan.activeBuckets.any { it.events.isNotEmpty() } ||
            scheduleBucket?.events?.isNotEmpty() == true ||
            basePlan.obsoleteSlots.isNotEmpty() ||
            obsoleteScheduleSlot
}

/**
 * 日程 / 自定义考试 / 线上考试 / DDL 写入系统日历的规划器。
 * 映射规则逐分支移植自 iOS CalendarSchedulePlanner.planScheduleItems 与 makePlan。
 * 全天的起止沿用 Android 现有 CalendarSyncPlanner 约定：UTC 零点边界、结束为次日零点（右开区间）。
 */
object ScheduleCalendarPlanner {
    const val EVENT_RAW_KEY_PREFIX = "schedule|"
    const val DDL_RAW_KEY_PREFIX = "ddl|"
    const val DEFAULT_EVENT_DURATION_MINUTES = 60L
    const val ZERO_END_DURATION_MINUTES = 30L
    const val DDL_EVENT_WINDOW_MINUTES = 30L

    private const val MINUTE_MS = 60_000L
    // 既有 CalendarEventCategory 未定义 SCHEDULE 且不可修改既有文件，暂用 EXAM 占位，接入时可整体替换。
    private val SCHEDULE_EVENT_CATEGORY = CalendarEventCategory.EXAM

    fun scheduleSlot(): ScheduleCalendarSlot = ScheduleCalendarSlot.SCHEDULE

    /** 用于按条目生成稳定 syncKey 的原始键（事件走 schedule|，DDL 类走 ddl|）。 */
    fun rawSyncKeyFor(item: ScheduleItem): String =
        if (item.kind == ScheduleItemKind.EVENT) {
            "$EVENT_RAW_KEY_PREFIX${item.id}"
        } else {
            "$DDL_RAW_KEY_PREFIX${item.id}"
        }

    fun syncKeyForItem(item: ScheduleItem): String = uniqueSyncKey(rawSyncKeyFor(item), mutableMapOf())

    fun syncKeyForEvent(id: String): String = uniqueSyncKey("$EVENT_RAW_KEY_PREFIX$id", mutableMapOf())

    fun syncKeyForDDL(id: String): String = uniqueSyncKey("$DDL_RAW_KEY_PREFIX$id", mutableMapOf())

    /**
     * 将日程类条目映射为系统日历事件（不含 customExam；customExam 走考试槽位）。
     * 处理 event（全天/时段）、homework / onlineExam / onlineStudy（未完成且能解析出截止时间）。
     */
    fun planScheduleEvents(
        items: List<ScheduleItem>,
        skipOnlineExamsHandledAsExams: Boolean = false
    ): List<PlannedCalendarEvent> {
        val events = mutableListOf<PlannedCalendarEvent>()
        val usedKeys = mutableMapOf<String, Int>()

        for (item in items) {
            val trimmedTitle = item.title.trim()
            if (trimmedTitle.isEmpty()) continue
            val loc = item.location.trim()
            val course = item.courseName.trim()
            val note = item.note.trim()

            when (item.kind) {
                ScheduleItemKind.CUSTOM_EXAM -> continue

                ScheduleItemKind.EVENT -> {
                    val start = item.startDate ?: continue
                    val startMillis: Long
                    val endMillis: Long
                    if (item.isAllDay) {
                        val sDay = startOfDay(start)
                        val eDay = startOfDay(maxOf(start, item.endDate ?: start))
                        startMillis = sDay.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
                        endMillis = eDay.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
                    } else {
                        startMillis = start
                        val rawEnd = item.endDate ?: (start + DEFAULT_EVENT_DURATION_MINUTES * MINUTE_MS)
                        endMillis = if (rawEnd > start) rawEnd else start + ZERO_END_DURATION_MINUTES * MINUTE_MS
                    }
                    val rawKey = "$EVENT_RAW_KEY_PREFIX${item.id}"
                    val syncKey = uniqueSyncKey(rawKey, usedKeys)
                    events += PlannedCalendarEvent(
                        syncKey = syncKey,
                        category = SCHEDULE_EVENT_CATEGORY,
                        title = trimmedTitle,
                        location = loc.ifEmpty { null },
                        notes = note,
                        startMillis = startMillis,
                        endMillis = endMillis,
                        isAllDay = item.isAllDay
                    )
                }

                ScheduleItemKind.HOMEWORK,
                ScheduleItemKind.ONLINE_EXAM,
                ScheduleItemKind.ONLINE_STUDY -> {
                    if (item.kind == ScheduleItemKind.ONLINE_EXAM && skipOnlineExamsHandledAsExams) continue
                    if (item.isCompleted) continue
                    val ddl = item.resolvedDeadline ?: continue

                    val openStart = item.startDate
                    val title: String
                    val startMillis: Long
                    val endMillis: Long
                    if (item.kind == ScheduleItemKind.ONLINE_EXAM && openStart != null && ddl > openStart) {
                        startMillis = openStart
                        endMillis = ddl
                        title = "线上考：$trimmedTitle"
                    } else {
                        startMillis = ddl - DDL_EVENT_WINDOW_MINUTES * MINUTE_MS
                        endMillis = ddl
                        title = "${item.kind.shortLabel}截止：$trimmedTitle"
                    }

                    val noteLines = mutableListOf<String>()
                    if (course.isNotEmpty()) noteLines += "课程：$course"
                    item.remainingTaskLabel?.let { noteLines += it }
                    val mins = item.durationMinutes
                    if (mins != null && mins > 0 && item.kind == ScheduleItemKind.ONLINE_EXAM) {
                        noteLines += "限时 $mins 分钟"
                    }
                    if (note.isNotEmpty()) noteLines += note

                    val rawKey = "$DDL_RAW_KEY_PREFIX${item.id}"
                    val syncKey = uniqueSyncKey(rawKey, usedKeys)
                    events += PlannedCalendarEvent(
                        syncKey = syncKey,
                        category = SCHEDULE_EVENT_CATEGORY,
                        title = title,
                        location = loc.ifEmpty { null },
                        notes = noteLines.joinToString("\n"),
                        startMillis = startMillis,
                        endMillis = endMillis,
                        isAllDay = false
                    )
                }
            }
        }

        return events.sortedWith(
            compareBy<PlannedCalendarEvent>({ it.startMillis }, { it.endMillis }, { it.title }, { it.syncKey })
        )
    }

    /**
     * 生成并入考试槽位的自定义/线上考试记录。
     * customExam 始终纳入；onlineExam 仅在 includeOnlineExams 为 true 且未完成时纳入。
     */
    fun customExamRecords(items: List<ScheduleItem>, includeOnlineExams: Boolean): List<Exam> =
        items.mapNotNull { item ->
            val included = when (item.kind) {
                ScheduleItemKind.CUSTOM_EXAM -> true
                ScheduleItemKind.ONLINE_EXAM -> includeOnlineExams && !item.isCompleted
                else -> false
            }
            if (included) item.toExamRecord() else null
        }

    /**
     * 完整日历同步计划（课程 + 官方考试 + 自定义/线上考试 + 日程条目）。
     * 合并模式：全部事件并入 XATune（COMBINED）日历，旧日程日历在 manageScheduleSlot 时清理。
     * 分开模式：课程/考试沿用既有槽位，日程使用「XATune 日程」槽位。
     */
    fun makePlan(
        table: Timetable?,
        exams: List<Exam>,
        items: List<ScheduleItem>,
        layout: CalendarSyncLayout,
        includeCourses: Boolean,
        includeExams: Boolean,
        includeScheduleItems: Boolean,
        includeOnlineExams: Boolean = false,
        manageScheduleSlot: Boolean = false,
        examAnchor: LocalDate = table?.monday?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: schoolToday(),
        periodSchedule: PeriodScheduleConfig = Periods.current
    ): ScheduleCalendarPlan {
        val courseEvents = if (includeCourses) {
            CalendarSyncPlanner.planCourses(table, periodSchedule)
        } else {
            emptyList()
        }
        val customRecords = customExamRecords(items, includeOnlineExams)
        val examEvents = if (includeExams) {
            CalendarSyncPlanner.planExams(
                exams = exams + customRecords,
                anchor = examAnchor,
                prefixTitle = layout == CalendarSyncLayout.COMBINED
            )
        } else {
            emptyList()
        }
        val scheduleEvents = if (includeScheduleItems) {
            planScheduleEvents(items, skipOnlineExamsHandledAsExams = includeExams && includeOnlineExams)
        } else {
            emptyList()
        }

        return when (layout) {
            CalendarSyncLayout.COMBINED -> {
                if (includeCourses || includeExams || includeScheduleItems) {
                    val merged = (courseEvents + examEvents + scheduleEvents).sortedWith(
                        compareBy<PlannedCalendarEvent>({ it.startMillis }, { it.endMillis }, { it.title }, { it.syncKey })
                    )
                    ScheduleCalendarPlan(
                        basePlan = CalendarSyncPlan(
                            activeBuckets = listOf(CalendarSyncBucketPlan(CalendarSyncSlot.COMBINED, merged)),
                            obsoleteSlots = listOf(CalendarSyncSlot.COURSES, CalendarSyncSlot.EXAMS)
                        ),
                        scheduleBucket = null,
                        obsoleteScheduleSlot = manageScheduleSlot
                    )
                } else {
                    ScheduleCalendarPlan(
                        basePlan = CalendarSyncPlan(
                            activeBuckets = emptyList(),
                            obsoleteSlots = CalendarSyncSlot.entries.toList()
                        ),
                        scheduleBucket = null,
                        obsoleteScheduleSlot = manageScheduleSlot
                    )
                }
            }

            CalendarSyncLayout.SEPARATE -> {
                val active = mutableListOf<CalendarSyncBucketPlan>()
                val obsolete = mutableListOf(CalendarSyncSlot.COMBINED)
                if (includeCourses) {
                    active += CalendarSyncBucketPlan(CalendarSyncSlot.COURSES, courseEvents)
                } else {
                    obsolete += CalendarSyncSlot.COURSES
                }
                if (includeExams) {
                    active += CalendarSyncBucketPlan(CalendarSyncSlot.EXAMS, examEvents)
                } else {
                    obsolete += CalendarSyncSlot.EXAMS
                }
                ScheduleCalendarPlan(
                    basePlan = CalendarSyncPlan(activeBuckets = active, obsoleteSlots = obsolete),
                    scheduleBucket = if (includeScheduleItems) {
                        ScheduleCalendarBucketPlan(ScheduleCalendarSlot.SCHEDULE, scheduleEvents)
                    } else {
                        null
                    },
                    obsoleteScheduleSlot = !includeScheduleItems && manageScheduleSlot
                )
            }
        }
    }

    private fun uniqueSyncKey(raw: String, usedKeys: MutableMap<String, Int>): String {
        val count = (usedKeys[raw] ?: 0) + 1
        usedKeys[raw] = count
        val source = if (count == 1) raw else "$raw#$count"
        val digest = MessageDigest.getInstance("SHA-256").digest(source.toByteArray(Charsets.UTF_8))
        return buildString(16) {
            for (i in 0 until 8) {
                append("%02x".format(digest[i]))
            }
        }
    }
}
