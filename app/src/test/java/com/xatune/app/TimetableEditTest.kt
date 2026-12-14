package com.xatune.app

import com.xatune.app.model.*
import com.google.gson.Gson
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class TimetableEditTest {
    private val monday = LocalDate.of(2026, 9, 7)
    private fun lesson(period: Int, weeks: List<Int> = listOf(2, 3), room: String = "教1") = Course("EN", "英语", "教师", room, 3, period, weeks)
    private fun table(courses: List<Course>) = Timetable("a", Semester("s", "学期"), TableKind.STUDENT, courses, 12, monday.toString(), 1)
    @Test fun dateRangesFollowCalendarWhileTeachingWeeksStayFixed() {
        val base = table(emptyList())
        val dated = TimetableEdit(kind = EditKind.ADD, added = ManualCourse("实验", "", "", listOf(1,3,5), 3, 4,
            firstDate = "2026-09-15", lastDate = "2026-09-23"))
        val weeks = TimetableEdit(kind = EditKind.ADD, added = ManualCourse("选修", "", "", listOf(3), 4, 4, 2, 3))
        val result = editTimetable(base, listOf(dated, weeks)).table
        assertEquals(listOf(3), result.courses.first { it.day == 1 }.weeks)
        assertEquals(listOf(2,3), result.courses.first { it.day == 3 && it.key == "local-${dated.id}" }.weeks)
        assertEquals(listOf(2), result.courses.first { it.day == 5 }.weeks)
        val shifted = editTimetable(base.copy(monday = monday.plusWeeks(1).toString()), listOf(dated, weeks)).table
        assertEquals(listOf(1,2), shifted.courses.first { it.day == 3 && it.key == "local-${dated.id}" }.weeks)
        assertEquals(listOf(2,3), shifted.courses.first { it.key == "local-${weeks.id}" }.weeks)
    }
    @Test fun movesAndRemovalsAreScopedAndSurviveSerializationAndRefresh() {
        val base = table(listOf(lesson(3), lesson(4)))
        val block = blocksFor(base.courses, 3).single()
        val move = TimetableEdit(kind = EditKind.MOVE, source = sourceFor(base, block, listOf(3)), destination = EditDestination(4,5,"教3-201"))
        val encoded = Gson().toJson(listOf(move))
        val saved = Gson().fromJson(encoded, Array<TimetableEdit>::class.java).toList()
        val refreshed = base.copy(courses = base.courses + Course("MATH", "数学", "", "", 4, 5, listOf(3)))
        val result = editTimetable(refreshed, saved)
        assertTrue(result.pending.isEmpty())
        assertEquals(listOf(2), result.table.courses.first { it.localId == null && it.period == 3 }.weeks)
        val moved = blocksFor(result.table.courses,3).first { it.key == "EN" }
        assertEquals(4, moved.day); assertEquals(5, moved.start); assertEquals(6, moved.end); assertEquals("教3-201", moved.room)
        assertEquals(listOf(3), timetableConflicts(result.table, move).single().weeks)
        val remove = TimetableEdit(kind = EditKind.REMOVE, source = sourceFor(result.table, moved, listOf(3)))
        assertFalse(editTimetable(base, saved + remove).table.courses.any { 3 in it.weeks })
        assertEquals(base, editTimetable(base, emptyList()).table)
        assertEquals(base.copy(kind = TableKind.CLASS), editTimetable(base.copy(kind = TableKind.CLASS), saved).table)
    }
    @Test fun changedSourcesWaitForConfirmationAndCanBeReapplied() {
        val base = table(listOf(lesson(3), lesson(4)))
        val move = TimetableEdit(kind = EditKind.MOVE, source = sourceFor(base, blocksFor(base.courses,3).single(), listOf(3)), destination = EditDestination(4,5,""))
        val changed = table(listOf(lesson(3, room = "教2"), lesson(4, room = "教2")))
        val result = editTimetable(changed, listOf(move))
        assertEquals(listOf(3), result.pending[move.id]); assertEquals(changed, result.table)
        val replacement = sourceFor(changed, blocksFor(changed.courses,3).single(), listOf(3)).ids
        val repaired = move.copy(source = move.source!!.copy(replacements = mapOf(0 to replacement)))
        assertTrue(editTimetable(changed, listOf(repaired)).pending.isEmpty())
        val partial = editTimetable(base.copy(courses = listOf(lesson(3))), listOf(move))
        assertEquals(listOf(3), partial.pending[move.id])
        assertEquals(listOf(2,3), partial.table.courses.single().weeks)
    }
    @Test fun shortenedSchoolDayLeavesAddedCoursePendingWithoutBreakingRefresh() {
        val base = table(emptyList())
        val add = TimetableEdit(kind = EditKind.ADD, added = ManualCourse("晚课", "", "", listOf(1), 11, 12, 1, 3))
        val result = editTimetable(base.copy(unitCount = 10), listOf(add))
        assertTrue(result.table.courses.isEmpty())
        assertEquals(listOf(1,2,3), result.pending[add.id])
    }
    @Test fun fixedDateRemovalFollowsCalibrationAndAlternatingPeriodsStaySeparate() {
        val base = table(emptyList())
        val add = TimetableEdit(kind = EditKind.ADD, added = ManualCourse("实验", "", "", listOf(3), 3,4, firstDate = "2026-09-16", lastDate = "2026-09-23"))
        val added = editTimetable(base, listOf(add)).table
        val remove = TimetableEdit(kind = EditKind.REMOVE, source = sourceFor(added, blocksFor(added.courses,2).single(), listOf(2)))
        val shifted = editTimetable(base.copy(monday = monday.plusWeeks(1).toString()), listOf(add, remove)).table
        assertEquals(listOf(2), shifted.courses.first().weeks)
        val alternating = table(listOf(lesson(3), lesson(4, listOf(3))))
        assertThrows(IllegalArgumentException::class.java) { sourceFor(alternating, blocksFor(alternating.courses,3).single(), listOf(2,3)) }
    }
    @Test fun crossWeekMoveSupportsSingleMultiWeekConflictsAndLegacyJson() {
        val base = table(listOf(lesson(3, weeks = listOf(2, 3, 4)), lesson(4, weeks = listOf(2, 3, 4)), Course("MATH", "数学", "", "", 5, 3, listOf(4))))
        val block = blocksFor(base.courses, 3).first { it.key == "EN" }
        val move = TimetableEdit(kind = EditKind.MOVE, source = sourceFor(base, block, listOf(3)), destination = EditDestination(5, 3, "教3-201", weekOffset = 1))
        val encoded = Gson().toJson(listOf(move))
        val decoded = Gson().fromJson(encoded, Array<TimetableEdit>::class.java).toList()
        val result = editTimetable(base, decoded)
        assertTrue(result.pending.isEmpty())
        assertEquals(listOf(2, 4), result.table.courses.first { it.localId == null && it.key == "EN" && it.period == 3 }.weeks)
        val moved = blocksFor(result.table.courses, 4).first { it.key == "EN" && it.day == 5 }
        assertEquals(3, moved.start); assertEquals(4, moved.end); assertEquals("教3-201", moved.room)
        assertEquals(listOf(4), timetableConflicts(result.table, move).single().weeks)

        val multiBase = table(listOf(lesson(3, weeks = listOf(3, 4)), lesson(4, weeks = listOf(3, 4))))
        val multiBlock = blocksFor(multiBase.courses, 3).single()
        val shiftForward = TimetableEdit(kind = EditKind.MOVE, source = sourceFor(multiBase, multiBlock, listOf(3, 4)), destination = EditDestination(3, 3, "教1", weekOffset = 1))
        val shifted = editTimetable(multiBase, listOf(shiftForward))
        assertTrue(shifted.pending.isEmpty())
        assertEquals(listOf(4, 5), shifted.table.courses.first { it.period == 3 }.weeks)
        assertTrue(timetableConflicts(shifted.table, shiftForward).isEmpty())

        val shiftBack = TimetableEdit(kind = EditKind.MOVE, source = sourceFor(multiBase, multiBlock, listOf(3, 4)), destination = EditDestination(3, 3, "教1", weekOffset = -1))
        val shiftedBack = editTimetable(multiBase, listOf(shiftBack))
        assertTrue(shiftedBack.pending.isEmpty())
        assertEquals(listOf(2, 3), shiftedBack.table.courses.first { it.period == 3 }.weeks)

        val outOfRangeBase = table(listOf(lesson(3, weeks = listOf(1, 30))))
        val lateMove = TimetableEdit(kind = EditKind.MOVE, source = sourceFor(outOfRangeBase, blocksFor(outOfRangeBase.courses, 30).single(), listOf(30)), destination = EditDestination(3, 3, "教1", weekOffset = 1))
        val lateResult = editTimetable(outOfRangeBase, listOf(lateMove))
        assertEquals(listOf(30), lateResult.pending[lateMove.id])
        assertEquals(listOf(1, 30), lateResult.table.courses.single().weeks)

        val legacyDest = Gson().fromJson("""{"day":4,"start":5,"room":"教3-201"}""", EditDestination::class.java)
        assertEquals(0, legacyDest.weekOffset)
    }

    @Test fun undatedTimetableSupportsWeekEditsWithoutCrashing() {
        val undated = Timetable("a", Semester("100", "历史学期"), TableKind.STUDENT, listOf(lesson(3, listOf(2, 3)), lesson(4, listOf(2, 3))), 12, "", 1L)
        val addWeeks = TimetableEdit(kind = EditKind.ADD, added = ManualCourse("自习", "", "图书馆", listOf(2), 5, 6, firstWeek = 3, lastWeek = 4))
        val move = TimetableEdit(kind = EditKind.MOVE, source = sourceFor(undated, blocksFor(undated.courses, 3).single(), listOf(3)), destination = EditDestination(5, 1, "教2-101"))
        val edited = editTimetable(undated, listOf(addWeeks, move))
        assertTrue(edited.pending.isEmpty())
        assertTrue(blocksFor(edited.table.courses, 3).any { it.name == "自习" && it.day == 2 })
        assertTrue(blocksFor(edited.table.courses, 3).any { it.key == "EN" && it.day == 5 && it.room == "教2-101" })

        val remove = TimetableEdit(kind = EditKind.REMOVE, source = sourceFor(edited.table, blocksFor(edited.table.courses, 3).first { it.key == "EN" }, listOf(3)))
        assertFalse(blocksFor(editTimetable(undated, listOf(addWeeks, move, remove)).table.courses, 3).any { it.key == "EN" })

        val fixedDated = TimetableEdit(kind = EditKind.ADD, added = ManualCourse("按日期", "", "", listOf(1), 1, 2, firstDate = "2026-09-07", lastDate = "2026-09-14"))
        val safeResult = editTimetable(undated, listOf(fixedDated))
        assertFalse(safeResult.table.courses.any { it.name == "按日期" })
    }
}
