package com.xatune.app.model

import java.security.MessageDigest
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import kotlin.math.abs

enum class CalendarSyncLayout(val label: String) {
    COMBINED("合并为一个日历"),
    SEPARATE("课程与考试分开");

    companion object {
        fun fromName(raw: String?): CalendarSyncLayout =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: COMBINED
    }
}

enum class CalendarSyncSlot(
    val calendarTitle: String,
    val internalName: String,
    val colorArgb: Int
) {
    COMBINED("XATune", "xatune_combined", 0xFF2563EB.toInt()),
    COURSES("XATune 课程", "xatune_courses", 0xFF2563EB.toInt()),
    EXAMS("XATune 考试", "xatune_exams", 0xFF5B65DC.toInt())
}

enum class CalendarEventCategory {
    COURSE,
    EXAM
}

data class PlannedCalendarEvent(
    val syncKey: String,
    val category: CalendarEventCategory,
    val title: String,
    val location: String?,
    val notes: String,
    val startMillis: Long,
    val endMillis: Long,
    val isAllDay: Boolean
)

data class ExistingCalendarEvent(
    val eventId: Long,
    val syncKey: String?,
    val title: String,
    val location: String?,
    val notes: String,
    val startMillis: Long,
    val endMillis: Long,
    val isAllDay: Boolean
)

data class CalendarSyncBucketPlan(
    val slot: CalendarSyncSlot,
    val events: List<PlannedCalendarEvent>
)

data class CalendarSyncPlan(
    val activeBuckets: List<CalendarSyncBucketPlan>,
    val obsoleteSlots: List<CalendarSyncSlot>
)

data class CalendarDiffUpdate(
    val eventId: Long,
    val event: PlannedCalendarEvent
)

data class CalendarDiffResult(
    val creates: List<PlannedCalendarEvent>,
    val updates: List<CalendarDiffUpdate>,
    val deletes: List<Long>,
    val unchangedCount: Int
) {
    val hasChanges: Boolean
        get() = creates.isNotEmpty() || updates.isNotEmpty() || deletes.isNotEmpty()
}

object CalendarSyncPlanner {
    const val DEFAULT_EXAM_DURATION_MINUTES = 120L
    private const val SYNC_URI_PREFIX = "xatune://calendar?k="

    fun syncUriFor(syncKey: String): String = "$SYNC_URI_PREFIX$syncKey"

    fun parseSyncKey(syncData: String?, customAppUri: String?): String? {
        syncData?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        val uri = customAppUri?.trim() ?: return null
        if (uri.startsWith(SYNC_URI_PREFIX)) {
            return uri.removePrefix(SYNC_URI_PREFIX).substringBefore('&').trim().takeIf { it.isNotEmpty() }
        }
        return null
    }

    fun makePlan(
        table: Timetable?,
        exams: List<Exam>,
        layout: CalendarSyncLayout,
        includeCourses: Boolean,
        includeExams: Boolean,
        examAnchor: LocalDate = table?.monday?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: schoolToday(),
        periodSchedule: PeriodScheduleConfig = Periods.current
    ): CalendarSyncPlan {
        val courseEvents = if (includeCourses) planCourses(table, periodSchedule) else emptyList()
        val examEvents = if (includeExams) {
            planExams(exams = exams, anchor = examAnchor, prefixTitle = layout == CalendarSyncLayout.COMBINED)
        } else {
            emptyList()
        }

        return when (layout) {
            CalendarSyncLayout.COMBINED -> {
                if (includeCourses || includeExams) {
                    val merged = (courseEvents + examEvents).sortedWith(
                        compareBy<PlannedCalendarEvent>({ it.startMillis }, { it.endMillis }, { it.title }, { it.syncKey })
                    )
                    CalendarSyncPlan(
                        activeBuckets = listOf(CalendarSyncBucketPlan(CalendarSyncSlot.COMBINED, merged)),
                        obsoleteSlots = listOf(CalendarSyncSlot.COURSES, CalendarSyncSlot.EXAMS)
                    )
                } else {
                    CalendarSyncPlan(
                        activeBuckets = emptyList(),
                        obsoleteSlots = CalendarSyncSlot.entries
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
                CalendarSyncPlan(activeBuckets = active, obsoleteSlots = obsolete)
            }
        }
    }

    fun planCourses(table: Timetable?, periodSchedule: PeriodScheduleConfig = Periods.current): List<PlannedCalendarEvent> {
        if (table == null || table.kind != TableKind.STUDENT) return emptyList()
        val monday = runCatching { LocalDate.parse(table.monday) }.getOrNull() ?: return emptyList()
        val weeks = table.courses.flatMap { it.weeks }.filter { it in 1..60 }.distinct().sorted()
        val events = mutableListOf<PlannedCalendarEvent>()
        val usedKeys = mutableMapOf<String, Int>()

        for (week in weeks) {
            val blocks = blocksFor(table.courses, week, hideRemoteCourses = true)
            for (block in blocks) {
                if (block.day !in 1..7) continue
                val range = Periods.range(block, periodSchedule)
                val startTime = runCatching { LocalTime.parse(range.substringBefore('–')) }.getOrNull() ?: continue
                val endTime = runCatching { LocalTime.parse(range.substringAfter('–')) }.getOrNull() ?: continue
                if (!endTime.isAfter(startTime)) continue

                val day = monday.plusDays(((week - 1) * 7 + (block.day - 1)).toLong())
                val startMillis = day.atTime(startTime).atZone(SchoolZone).toInstant().toEpochMilli()
                val endMillis = day.atTime(endTime).atZone(SchoolZone).toInstant().toEpochMilli()

                val noteLines = mutableListOf("第 $week 周 · ${block.periodText}")
                val teacher = block.teacher.trim()
                if (teacher.isNotEmpty()) noteLines += "教师：$teacher"
                val courseKey = block.key.trim()
                if (courseKey.isNotEmpty() && !courseKey.startsWith("local-")) {
                    noteLines += "课程号：$courseKey"
                }

                val room = block.room.trim()
                val rawKey = "course|w$week|d${block.day}|p${block.start}-${block.end}|${block.id}"
                val syncKey = uniqueSyncKey(rawKey, usedKeys)

                events += PlannedCalendarEvent(
                    syncKey = syncKey,
                    category = CalendarEventCategory.COURSE,
                    title = block.name.trim(),
                    location = room.ifEmpty { null },
                    notes = noteLines.joinToString("\n"),
                    startMillis = startMillis,
                    endMillis = endMillis,
                    isAllDay = false
                )
            }
        }

        return events.sortedWith(
            compareBy<PlannedCalendarEvent>({ it.startMillis }, { it.endMillis }, { it.title }, { it.syncKey })
        )
    }

    fun planExams(
        exams: List<Exam>,
        anchor: LocalDate,
        prefixTitle: Boolean
    ): List<PlannedCalendarEvent> {
        val events = mutableListOf<PlannedCalendarEvent>()
        val usedKeys = mutableMapOf<String, Int>()

        for (exam in exams) {
            val day = exam.date(anchor) ?: continue
            val startTime = exam.startTime()
            val endTime = exam.endTime()

            val startMillis: Long
            val endMillis: Long
            val isAllDay: Boolean
            if (startTime != null) {
                val startZoned = day.atTime(startTime).atZone(SchoolZone)
                val endZoned = if (endTime != null && endTime.isAfter(startTime)) {
                    day.atTime(endTime).atZone(SchoolZone)
                } else {
                    startZoned.plusMinutes(DEFAULT_EXAM_DURATION_MINUTES)
                }
                startMillis = startZoned.toInstant().toEpochMilli()
                endMillis = endZoned.toInstant().toEpochMilli()
                isAllDay = false
            } else {
                // Android CalendarContract all-day events must use UTC midnight boundaries.
                startMillis = day.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
                endMillis = day.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
                isAllDay = true
            }

            val courseName = exam.course.trim()
            val examName = exam.name.trim()
            val baseTitle = courseName.ifEmpty { examName.ifEmpty { "考试" } }
            val title = if (prefixTitle) "考试：$baseTitle" else baseTitle

            val room = exam.room.trim()
            val seat = exam.seat.trim()
            val location = listOfNotNull(
                room.takeIf { it.isNotEmpty() },
                seat.takeIf { it.isNotEmpty() }?.let { "座位 $it" }
            ).joinToString(" · ").ifEmpty { null }

            val noteLines = mutableListOf<String>()
            if (examName.isNotEmpty() && examName != baseTitle) noteLines += examName
            val rawTime = exam.time.trim()
            if (rawTime.isNotEmpty()) noteLines += "时间：$rawTime"
            if (room.isNotEmpty()) noteLines += "考场：$room"
            if (seat.isNotEmpty()) noteLines += "座位号：$seat"
            val note = exam.note.trim()
            if (note.isNotEmpty()) noteLines += "备注：$note"
            val code = exam.code.trim()
            if (code.isNotEmpty()) noteLines += "课程序号：$code"

            val rawKey = "exam|${exam.id}"
            val syncKey = uniqueSyncKey(rawKey, usedKeys)

            events += PlannedCalendarEvent(
                syncKey = syncKey,
                category = CalendarEventCategory.EXAM,
                title = title,
                location = location,
                notes = noteLines.joinToString("\n"),
                startMillis = startMillis,
                endMillis = endMillis,
                isAllDay = isAllDay
            )
        }

        return events.sortedWith(
            compareBy<PlannedCalendarEvent>({ it.startMillis }, { it.endMillis }, { it.title }, { it.syncKey })
        )
    }

    fun diff(
        existing: List<ExistingCalendarEvent>,
        planned: List<PlannedCalendarEvent>
    ): CalendarDiffResult {
        val byKey = mutableMapOf<String, ArrayDeque<ExistingCalendarEvent>>()
        for (item in existing) {
            val key = item.syncKey?.takeIf { it.isNotEmpty() } ?: continue
            byKey.getOrPut(key) { ArrayDeque() }.addLast(item)
        }

        val matchedIds = mutableSetOf<Long>()
        val unmatchedPlanned = mutableListOf<PlannedCalendarEvent>()
        val updates = mutableListOf<CalendarDiffUpdate>()
        var unchangedCount = 0

        for (item in planned) {
            val queue = byKey[item.syncKey]
            val chosen = if (queue != null && queue.isNotEmpty()) queue.removeFirst() else null
            if (chosen != null) {
                matchedIds += chosen.eventId
                if (matches(chosen, item)) {
                    unchangedCount++
                } else {
                    updates += CalendarDiffUpdate(chosen.eventId, item)
                }
            } else {
                unmatchedPlanned += item
            }
        }

        val fallbackPool = existing.filterTo(mutableListOf()) { it.eventId !in matchedIds }
        val creates = mutableListOf<PlannedCalendarEvent>()

        for (item in unmatchedPlanned) {
            val index = fallbackPool.indexOfFirst { fallbackMatches(it, item) }
            if (index >= 0) {
                val chosen = fallbackPool.removeAt(index)
                matchedIds += chosen.eventId
                if (matches(chosen, item)) {
                    unchangedCount++
                } else {
                    updates += CalendarDiffUpdate(chosen.eventId, item)
                }
            } else {
                creates += item
            }
        }

        val deletes = existing.filter { it.eventId !in matchedIds }.map { it.eventId }

        return CalendarDiffResult(
            creates = creates,
            updates = updates,
            deletes = deletes,
            unchangedCount = unchangedCount
        )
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

    private fun normalizedText(text: String?): String = text?.trim().orEmpty()

    private fun matches(existing: ExistingCalendarEvent, planned: PlannedCalendarEvent): Boolean {
        if (existing.syncKey != planned.syncKey) return false
        if (existing.isAllDay != planned.isAllDay) return false
        if (normalizedText(existing.title) != normalizedText(planned.title)) return false
        if (normalizedText(existing.location) != normalizedText(planned.location)) return false
        if (normalizedText(existing.notes) != normalizedText(planned.notes)) return false
        return timesMatch(existing, planned)
    }

    private fun fallbackMatches(existing: ExistingCalendarEvent, planned: PlannedCalendarEvent): Boolean {
        if (existing.isAllDay != planned.isAllDay) return false
        if (normalizedText(existing.title) != normalizedText(planned.title)) return false
        return timesMatch(existing, planned)
    }

    private fun timesMatch(existing: ExistingCalendarEvent, planned: PlannedCalendarEvent): Boolean {
        return abs(existing.startMillis - planned.startMillis) < 1_000L &&
            abs(existing.endMillis - planned.endMillis) < 1_000L
    }
}
