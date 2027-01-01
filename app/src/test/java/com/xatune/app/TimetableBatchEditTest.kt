package com.xatune.app

import com.xatune.app.model.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TimetableBatchEditTest {

    private fun sampleTable(): Timetable {
        val semester = Semester("s1", "2026-2027-1", "2026-08-31")
        val courses = listOf(
            // Math on Monday 1-2 (weeks 1, 2, 3) in A101
            Course("MATH", "高等数学", "张老师", "A101", day = 1, period = 1, weeks = listOf(1, 2, 3)),
            Course("MATH", "高等数学", "张老师", "A101", day = 1, period = 2, weeks = listOf(1, 2, 3)),
            // Math on Wednesday 3-4 (weeks 2, 3, 4) in A102
            Course("MATH", "高等数学", "张老师", "A102", day = 3, period = 3, weeks = listOf(2, 3, 4)),
            Course("MATH", "高等数学", "张老师", "A102", day = 3, period = 4, weeks = listOf(2, 3, 4)),
            // Physics on Wednesday 5-6 (week 3)
            Course("PHYS", "大学物理", "李老师", "B201", day = 3, period = 5, weeks = listOf(3)),
            Course("PHYS", "大学物理", "李老师", "B201", day = 3, period = 6, weeks = listOf(3)),
            // Fallback name match course with empty key
            Course("", "创新实践", "王老师", "C301", day = 2, period = 1, weeks = listOf(1, 2)),
            Course("", "创新实践", "王老师", "C302", day = 4, period = 3, weeks = listOf(1, 2))
        )
        return Timetable("acc", semester, TableKind.STUDENT, monday = "2026-08-31", courses = courses, unitCount = 12, fetchedAt = 1L)
    }

    @Test
    fun sameCourseSlots_matchesByKeyAndFallsBackToNameSorted() {
        val table = sampleTable()
        val mondayMath = blocksFor(table.courses, 1).first { it.key == "MATH" }
        val mathSlots = sameCourseSlots(table, mondayMath)
        assertEquals(2, mathSlots.size)
        assertEquals(listOf(1, 3), mathSlots.map { it.day })
        assertEquals(listOf(1, 2, 3), mathSlots[0].weeks)
        assertEquals(listOf(2, 3, 4), mathSlots[1].weeks)

        val tuesdayPractice = blocksFor(table.courses, 1).first { it.name == "创新实践" }
        val practiceSlots = sameCourseSlots(table, tuesdayPractice)
        assertEquals(2, practiceSlots.size)
        assertEquals(listOf(2, 4), practiceSlots.map { it.day })
    }

    @Test
    fun buildBatchMoveEdits_keepsOriginalRoomWhenNullAndSkipsUnchanged() {
        val table = sampleTable()
        val mondayMath = blocksFor(table.courses, 1).first { it.key == "MATH" }
        val slots = sameCourseSlots(table, mondayMath)

        val unchanged = buildBatchMoveEdits(
            table = table,
            slots = slots,
            selectedWeeks = setOf(1, 2),
            targetDay = null,
            targetStart = null,
            roomInput = null,
            weekOffset = 0
        )
        assertTrue(unchanged.isEmpty())

        val moved = buildBatchMoveEdits(
            table = table,
            slots = slots,
            selectedWeeks = setOf(1, 2),
            targetDay = null,
            targetStart = null,
            roomInput = null,
            weekOffset = 1
        )
        assertEquals(2, moved.size)
        assertEquals("A101", moved[0].destination?.room)
        assertEquals("A102", moved[1].destination?.room)
        assertEquals(listOf(1, 2), moved[0].source?.anchors?.mapNotNull { it.week })
        assertEquals(listOf(2), moved[1].source?.anchors?.mapNotNull { it.week })

        val after = editTimetable(table, moved)
        assertTrue(after.pending.isEmpty())
    }

    @Test
    fun buildBatchRemoveEdits_intersectsWeeksPerSlotIndependently() {
        val table = sampleTable()
        val mondayMath = blocksFor(table.courses, 1).first { it.key == "MATH" }
        val slots = sameCourseSlots(table, mondayMath)

        val removals = buildBatchRemoveEdits(table, slots, setOf(1, 4))
        assertEquals(2, removals.size)
        assertEquals(listOf(1), removals[0].source?.anchors?.mapNotNull { it.week })
        assertEquals(listOf(4), removals[1].source?.anchors?.mapNotNull { it.week })

        val after = editTimetable(table, removals)
        assertTrue(after.pending.isEmpty())
        assertTrue(blocksFor(after.table.courses, 1).none { it.key == "MATH" })
        assertTrue(blocksFor(after.table.courses, 4).none { it.key == "MATH" })
        assertEquals(2, blocksFor(after.table.courses, 2).count { it.key == "MATH" })
    }

    @Test
    fun timetableConflicts_batchDetectsExternalConflictWithoutSelfConflict() {
        val table = sampleTable()
        val mondayMath = blocksFor(table.courses, 1).first { it.key == "MATH" }
        val slots = sameCourseSlots(table, mondayMath)

        // Move both slots to start at period 5 on week 3: Wed slot collides with PHYS on Wed 5-6 week 3
        val edits = buildBatchMoveEdits(
            table = table,
            slots = slots,
            selectedWeeks = setOf(3),
            targetDay = null,
            targetStart = 5,
            roomInput = "D401",
            weekOffset = 0
        )
        val after = editTimetable(table, edits)
        assertTrue(after.pending.isEmpty())

        val conflicts = timetableConflicts(after.table, edits)
        assertEquals(1, conflicts.size)
        assertEquals("大学物理", conflicts[0].name)
        assertEquals(listOf(3), conflicts[0].weeks)
    }
}
