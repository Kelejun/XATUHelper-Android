package com.xatune.app.model

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.UUID

object TimetableMemberID {
    const val SELF_ID = "__self__"
}

enum class PeerShareMode(val rawValue: Int, val title: String) {
    FULL(0, "完整课表"),
    BUSY_ONLY(1, "仅忙闲");

    companion object {
        fun fromRaw(raw: Int): PeerShareMode? = entries.firstOrNull { it.rawValue == raw }
    }
}

/**
 * 已导入的好友课表快照，按账号与学期独立归档，不参与本人提醒、日历和小组件。
 */
data class PeerTimetable(
    val id: String,
    val nickname: String,
    val semesterId: String,
    val semesterName: String,
    val mode: PeerShareMode = PeerShareMode.FULL,
    val colorIndex: Int = 1,
    val importedAt: Long = System.currentTimeMillis(),
    val courses: List<Course> = emptyList(),
    val isManual: Boolean? = null,
    val schoolName: String? = null,
    val weekOffset: Int? = null,
    val weekOneMonday: String? = null,
    val periodSchedule: PeriodScheduleConfig? = null
) {
    val isManualPeer: Boolean get() = isManual == true
    val effectiveWeekOffset: Int get() = weekOffset ?: 0
    val trimmedSchoolName: String get() = schoolName.orEmpty().trim()

    val badgeText: String
        get() {
            val trimmed = nickname.trim()
            return if (trimmed.isEmpty()) "友" else trimmed.substring(0, trimmed.offsetByCodePoints(0, 1))
        }

    val contentSummaryLabel: String
        get() = describeContent(mode, courses)

    val allCourseBlocks: List<CourseBlock>
        get() = courseBlocksFrom(courses)

    fun coursesInWeek(week: Int): List<Course> {
        val targetWeek = week + effectiveWeekOffset
        if (targetWeek !in 1..30) return emptyList()
        return courses.filter { targetWeek in it.weeks }
    }

    fun blocksInWeek(week: Int): List<CourseBlock> {
        val targetWeek = week + effectiveWeekOffset
        if (targetWeek !in 1..30) return emptyList()
        return blocksFor(courses, targetWeek, hideRemoteCourses = false)
    }

    fun conflictingBlocks(
        day: Int,
        startPeriod: Int,
        endPeriod: Int,
        weeks: List<Int>,
        excludingOccurrenceIds: Set<String> = emptySet()
    ): List<CourseBlock> {
        val targetWeeks = weeks.filter { it in 1..30 }.toSet()
        if (targetWeeks.isEmpty()) return emptyList()
        val remaining = courses.filter { it.occurrenceId() !in excludingOccurrenceIds }
        return courseBlocksFrom(remaining).filter { block ->
            block.day == day &&
                block.start <= endPeriod &&
                block.end >= startPeriod &&
                block.weeks.any { it in targetWeeks }
        }
    }

    fun withAddedManualCourse(
        name: String,
        teacher: String,
        room: String,
        day: Int,
        startPeriod: Int,
        endPeriod: Int,
        weeks: List<Int>
    ): PeerTimetable {
        val cleanName = name.trim()
        val cleanTeacher = teacher.trim()
        val cleanRoom = room.trim()
        val validWeeks = weeks.filter { it in 1..30 }.distinct().sorted()
        if (cleanName.isEmpty() || day !in 1..7 || startPeriod !in 1..PeriodScheduleConfig.MAX_PERIOD_COUNT || endPeriod !in startPeriod..PeriodScheduleConfig.MAX_PERIOD_COUNT || validWeeks.isEmpty()) {
            return this
        }
        val existingKey = courses.firstOrNull { it.name == cleanName }?.key
        val courseKey = existingKey ?: "ext-$id-${UUID.randomUUID().toString().take(8).lowercase()}"
        val seriesId = "local-${UUID.randomUUID().toString().take(8).lowercase()}"
        val added = (startPeriod..endPeriod).map { period ->
            Course(
                key = courseKey,
                name = cleanName,
                teacher = cleanTeacher,
                room = cleanRoom,
                day = day,
                period = period,
                weeks = validWeeks,
                localId = "$seriesId|$day-$period",
                isRemote = false,
                isPlaceholder = false
            )
        }
        return copy(courses = courses + added, importedAt = System.currentTimeMillis())
    }

    fun withUpdatedManualCourse(
        replacingOccurrenceIds: List<String>,
        name: String,
        teacher: String,
        room: String,
        day: Int,
        startPeriod: Int,
        endPeriod: Int,
        weeks: List<Int>
    ): PeerTimetable {
        val idSet = replacingOccurrenceIds.toSet()
        val trimmed = copy(courses = courses.filter { it.occurrenceId() !in idSet })
        return trimmed.withAddedManualCourse(name, teacher, room, day, startPeriod, endPeriod, weeks)
    }

    fun withRemovedManualCourse(occurrenceIds: List<String>): PeerTimetable {
        val idSet = occurrenceIds.toSet()
        return copy(
            courses = courses.filter { it.occurrenceId() !in idSet },
            importedAt = System.currentTimeMillis()
        )
    }

    companion object {
        fun weekOffsetLabel(offset: Int): String = when {
            offset == 0 -> "与本校同步"
            offset > 0 -> "比本校早 $offset 周"
            else -> "比本校晚 ${-offset} 周"
        }

        fun normalizeWeekOneMonday(raw: String?): String? {
            val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            val parsed = runCatching { LocalDate.parse(trimmed) }.getOrNull() ?: return null
            return mondayOf(parsed).toString()
        }

        fun formatWeekOneMonday(date: LocalDate): String = mondayOf(date).toString()

        fun alignedWeekOffset(localWeekOneMonday: String?, peerWeekOneMonday: String?): Int? {
            val localKey = normalizeWeekOneMonday(localWeekOneMonday) ?: return null
            val peerKey = normalizeWeekOneMonday(peerWeekOneMonday) ?: return null
            val localDate = LocalDate.parse(localKey)
            val peerDate = LocalDate.parse(peerKey)
            val days = ChronoUnit.DAYS.between(peerDate, localDate)
            val weeks = (days / 7L).toInt()
            return if (weeks in -6..6) weeks else null
        }

        fun describeContent(mode: PeerShareMode, courses: List<Course>): String {
            if (mode == PeerShareMode.BUSY_ONLY) return "仅忙闲"
            val hasName = courses.any { it.name.isNotEmpty() && it.name != "有课" }
            val hasRoom = courses.any { it.room.isNotEmpty() }
            val hasTeacher = courses.any { it.teacher.isNotEmpty() }
            if (!hasName && !hasRoom && !hasTeacher) return "仅忙闲"
            if (hasName && hasRoom && hasTeacher) return "完整课表"
            val parts = buildList {
                if (hasName) add("课程名")
                if (hasRoom) add("教室")
                if (hasTeacher) add("教师")
            }
            return "含" + parts.joinToString("·")
        }
    }
}

data class TimetableParticipant(
    val id: String,
    val name: String,
    val badge: String,
    val colorIndex: Int,
    val isSelf: Boolean,
    val mode: PeerShareMode,
    val blocks: List<CourseBlock>
)

data class DualGridItem(
    val id: String,
    val participant: TimetableParticipant,
    val blocks: List<CourseBlock>,
    val day: Int,
    val startPeriod: Int,
    val endPeriod: Int,
    val columnIndex: Int,
    val columnCount: Int
) {
    val span: Int get() = maxOf(1, endPeriod - startPeriod + 1)
}

data class GroupBusyEntry(
    val participant: TimetableParticipant,
    val blocks: List<CourseBlock>
) {
    val id: String get() = participant.id
}

data class GroupCellSummary(
    val day: Int,
    val period: Int,
    val busyEntries: List<GroupBusyEntry>,
    val freeParticipants: List<TimetableParticipant>
) {
    val id: String get() = "$day-$period"
    val isAllFree: Boolean get() = busyEntries.isEmpty()
    val totalCount: Int get() = busyEntries.size + freeParticipants.size
}

data class GroupGridRun(
    val day: Int,
    val startPeriod: Int,
    val endPeriod: Int,
    val busyEntries: List<GroupBusyEntry>,
    val freeParticipants: List<TimetableParticipant>
) {
    val id: String get() = "$day-$startPeriod-$endPeriod"
    val span: Int get() = maxOf(1, endPeriod - startPeriod + 1)
    val isAllFree: Boolean get() = busyEntries.isEmpty()
    val totalCount: Int get() = busyEntries.size + freeParticipants.size
    val weekdayLabel: String get() = weekdayLabelFor(day)
    val periodText: String get() = if (startPeriod == endPeriod) "第 $startPeriod 节" else "第 $startPeriod-$endPeriod 节"
}

data class CommonFreeSlot(
    val day: Int,
    val startPeriod: Int,
    val endPeriod: Int
) {
    val id: String get() = "$day-$startPeriod-$endPeriod"
    val weekdayLabel: String get() = weekdayLabelFor(day)
    val periodText: String get() = if (startPeriod == endPeriod) "第 $startPeriod 节" else "第 $startPeriod-$endPeriod 节"
}

object MultiTimetablePlanner {
    private data class OwnerSlotGroup(
        val ownerIndex: Int,
        val participant: TimetableParticipant,
        val day: Int,
        val start: Int,
        var end: Int,
        val blocks: MutableList<CourseBlock>
    )

    fun dualLayoutItems(
        first: TimetableParticipant,
        second: TimetableParticipant,
        dayCount: Int
    ): List<DualGridItem> {
        val firstGroups = groupedSlots(first, ownerIndex = 0, dayCount = dayCount)
        val secondGroups = groupedSlots(second, ownerIndex = 1, dayCount = dayCount)
        val byDay = (firstGroups + secondGroups).groupBy { it.day }

        val output = mutableListOf<DualGridItem>()
        for (day in 1..maxOf(1, dayCount)) {
            val sorted = byDay[day].orEmpty().sortedWith(
                compareBy({ it.start }, { it.end }, { it.ownerIndex })
            )
            if (sorted.isEmpty()) continue

            val clusters = mutableListOf<MutableList<OwnerSlotGroup>>()
            var clusterMaxEnd = 0
            for (group in sorted) {
                if (clusters.isNotEmpty() && group.start <= clusterMaxEnd) {
                    clusters.last().add(group)
                    clusterMaxEnd = maxOf(clusterMaxEnd, group.end)
                } else {
                    clusters.add(mutableListOf(group))
                    clusterMaxEnd = group.end
                }
            }

            for (cluster in clusters) {
                val split = cluster.map { it.ownerIndex }.toSet().size > 1
                for (item in cluster) {
                    val blockIds = item.blocks.joinToString(",") { it.id }
                    output.add(
                        DualGridItem(
                            id = "${item.participant.id}|${item.day}|${item.start}-${item.end}|$blockIds",
                            participant = item.participant,
                            blocks = item.blocks.toList(),
                            day = item.day,
                            startPeriod = item.start,
                            endPeriod = item.end,
                            columnIndex = if (split) item.ownerIndex else 0,
                            columnCount = if (split) 2 else 1
                        )
                    )
                }
            }
        }

        return output.sortedWith(compareBy({ it.day }, { it.startPeriod }, { it.columnIndex }, { it.id }))
    }

    private fun groupedSlots(
        participant: TimetableParticipant,
        ownerIndex: Int,
        dayCount: Int
    ): List<OwnerSlotGroup> {
        val groups = mutableListOf<OwnerSlotGroup>()
        val sorted = participant.blocks
            .filter { it.day in 1..dayCount }
            .sortedWith(compareBy({ it.day }, { it.start }, { it.end }, { it.id }))

        for (block in sorted) {
            val last = groups.lastOrNull()
            if (last != null && last.day == block.day && block.start <= last.end) {
                last.blocks.add(block)
                last.end = maxOf(last.end, block.end)
            } else {
                groups.add(
                    OwnerSlotGroup(
                        ownerIndex = ownerIndex,
                        participant = participant,
                        day = block.day,
                        start = block.start,
                        end = block.end,
                        blocks = mutableListOf(block)
                    )
                )
            }
        }
        return groups
    }

    fun groupCells(
        participants: List<TimetableParticipant>,
        dayCount: Int,
        periodCount: Int
    ): List<GroupCellSummary> {
        if (participants.isEmpty() || dayCount <= 0 || periodCount <= 0) return emptyList()
        val cells = ArrayList<GroupCellSummary>(dayCount * periodCount)
        for (day in 1..dayCount) {
            for (period in 1..periodCount) {
                val busy = mutableListOf<GroupBusyEntry>()
                val free = mutableListOf<TimetableParticipant>()
                for (participant in participants) {
                    val matched = participant.blocks.filter { it.day == day && it.start <= period && period <= it.end }
                    if (matched.isEmpty()) free.add(participant)
                    else busy.add(GroupBusyEntry(participant, matched))
                }
                cells.add(GroupCellSummary(day, period, busy, free))
            }
        }
        return cells
    }

    fun groupGridRuns(
        participants: List<TimetableParticipant>,
        dayCount: Int,
        periodCount: Int
    ): List<GroupGridRun> {
        val cells = groupCells(participants, dayCount, periodCount)
        val byDay = cells.groupBy { it.day }
        val runs = mutableListOf<GroupGridRun>()

        for (day in 1..maxOf(1, dayCount)) {
            val dayCells = byDay[day].orEmpty().sortedBy { it.period }
            for (cell in dayCells) {
                val last = runs.lastOrNull()
                if (last != null &&
                    last.day == day &&
                    last.endPeriod + 1 == cell.period &&
                    sameSlotComposition(last.busyEntries, cell.busyEntries)
                ) {
                    runs[runs.lastIndex] = last.copy(endPeriod = cell.period)
                } else {
                    runs.add(
                        GroupGridRun(
                            day = day,
                            startPeriod = cell.period,
                            endPeriod = cell.period,
                            busyEntries = cell.busyEntries,
                            freeParticipants = cell.freeParticipants
                        )
                    )
                }
            }
        }
        return runs
    }

    private fun sameSlotComposition(lhs: List<GroupBusyEntry>, rhs: List<GroupBusyEntry>): Boolean {
        if (lhs.size != rhs.size) return false
        for (index in lhs.indices) {
            if (lhs[index].participant.id != rhs[index].participant.id) return false
            if (lhs[index].blocks.map { it.id } != rhs[index].blocks.map { it.id }) return false
        }
        return true
    }

    fun commonFreeSlots(
        participants: List<TimetableParticipant>,
        dayCount: Int,
        periodCount: Int
    ): List<CommonFreeSlot> {
        val cells = groupCells(participants, dayCount, periodCount)
        val byDay = cells.groupBy { it.day }
        val slots = mutableListOf<CommonFreeSlot>()

        for (day in 1..maxOf(1, dayCount)) {
            val freePeriods = byDay[day].orEmpty().filter { it.isAllFree }.map { it.period }.sorted()
            if (freePeriods.isEmpty()) continue
            var start = freePeriods.first()
            var end = start
            for (index in 1 until freePeriods.size) {
                val period = freePeriods[index]
                if (period == end + 1) {
                    end = period
                } else {
                    slots.add(CommonFreeSlot(day, start, end))
                    start = period
                    end = period
                }
            }
            slots.add(CommonFreeSlot(day, start, end))
        }
        return slots
    }

    fun formatCommonFreeSummary(
        week: Int,
        semesterName: String,
        participantNames: List<String>,
        slots: List<CommonFreeSlot>
    ): String {
        val lines = mutableListOf<String>()
        val header = if (semesterName.isEmpty()) "第 $week 周共同空课" else "$semesterName 第 $week 周共同空课"
        lines.add(header)
        lines.add("成员：${participantNames.joinToString("、")}")
        if (slots.isEmpty()) {
            lines.add("本周暂无全员共同空闲时段")
            return lines.joinToString("\n")
        }
        val grouped = slots.groupBy { it.day }
        for (day in grouped.keys.sorted()) {
            val daySlots = grouped[day].orEmpty()
            val first = daySlots.firstOrNull() ?: continue
            val joined = daySlots.joinToString("、") { it.periodText }
            lines.add("周${first.weekdayLabel}：$joined")
        }
        return lines.joinToString("\n")
    }
}
