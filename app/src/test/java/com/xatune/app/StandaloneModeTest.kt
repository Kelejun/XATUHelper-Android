package com.xatune.app

import com.xatune.app.data.InMemoryPeerTimetableStore
import com.xatune.app.data.InMemoryStandaloneTimetableStore
import com.xatune.app.data.StandaloneTimetableStore
import com.xatune.app.model.*
import com.xatune.app.ui.homeSchedule
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime

class StandaloneModeTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun periodScheduleSupportsSixToSixteenPeriodsAndBatchGeneration() {
        val generated = PeriodScheduleConfig.generated(
            count = 16,
            firstStartMinutes = 8 * 60,
            classDuration = 45,
            breakDuration = 10,
            lunchAfter = 4,
            lunchStartMinutes = 14 * 60,
            eveningAfter = 8,
            eveningStartMinutes = 19 * 60,
            allowsJiaoSanEarly = false
        )
        assertEquals(16, generated.periodCount)
        assertFalse(generated.allowsJiaoSanEarly)
        assertTrue(generated.hasValidRanges)
        assertEquals("08:00", generated.slots.first().start)
        assertEquals("08:45", generated.slots.first().end)
        assertEquals("14:00", generated.slots[4].start)
        assertEquals("19:00", generated.slots[8].start)

        val shrunk = generated.resized(6)
        assertEquals(6, shrunk.periodCount)
        val belowMin = shrunk.resized(3)
        assertEquals(PeriodScheduleConfig.MIN_PERIOD_COUNT, belowMin.periodCount)
        val aboveMax = generated.resized(20)
        assertEquals(PeriodScheduleConfig.MAX_PERIOD_COUNT, aboveMax.periodCount)

        val block = CourseBlock("c1", "高等数学", "", "教3-101", 1, 3, 4, listOf(1))
        assertEquals("10:00–11:40", Periods.range(block, PeriodScheduleConfig.standaloneDefault))
        assertEquals("10:00", Periods.gridStartLabel(3, PeriodScheduleConfig.standaloneDefault))
        assertEquals("10:10–11:40", Periods.range(block, PeriodScheduleConfig.xatuDefault))
        assertEquals("10:10/10:20", Periods.gridStartLabel(3, PeriodScheduleConfig.xatuDefault))
    }

    @Test
    fun standaloneWorkspaceManagesSemestersAndResizesImportedPeriods() {
        val today = LocalDate.of(2026, 9, 9) // Wednesday
        var workspace = StandaloneWorkspace.initial(today)
        assertEquals(1, workspace.semesters.size)
        assertEquals("2026-09-07", workspace.selectedSemester.weekOneMonday)
        assertFalse(workspace.periodSchedule.allowsJiaoSanEarly)

        val (addedWorkspace, second) = workspace.withAddedSemester("2026-2027学年 第2学期", LocalDate.of(2027, 2, 24))
        workspace = addedWorkspace
        assertEquals(2, workspace.semesters.size)
        assertEquals(second.id, workspace.selectedSemesterId)
        assertEquals("2027-02-22", workspace.selectedSemester.weekOneMonday)

        val importedCourses = listOf(
            Course("imp-1", "晚间实验", "张老师", "实验楼302", 2, 14, listOf(1, 2, 3))
        )
        val (afterImport, importedId) = workspace.withImport(
            schoolName = "某外校",
            semesterName = "2026秋",
            mode = StandaloneImportMode.OVERWRITE_CURRENT,
            weekOneMonday = LocalDate.of(2026, 9, 2),
            courses = importedCourses,
            periodSchedule = null
        )
        assertEquals(second.id, importedId)
        assertEquals("某外校", afterImport.schoolName)
        assertEquals(14, afterImport.periodSchedule.periodCount)
        assertEquals("2026-08-31", afterImport.selectedSemester.weekOneMonday)

        val afterDelete = afterImport.withDeletedSemester(second.id)
        assertNotNull(afterDelete)
        assertEquals(1, afterDelete!!.semesters.size)
        assertNull(afterDelete.withDeletedSemester(afterDelete.selectedSemesterId))
    }

    @Test
    fun standaloneStoreRoundTripsJsonAndIsolatesPeerStorePartition() {
        val file = tempFolder.newFile("standalone-timetable.json")
        val store = StandaloneTimetableStore(file)
        val initial = StandaloneWorkspace.initial(LocalDate.of(2026, 9, 7))
            .withPeriodSchedule(PeriodScheduleConfig.generated(14, 8 * 60, 45, 10))
        store.save(initial)
        val reloaded = store.load()?.normalized()
        assertNotNull(reloaded)
        assertEquals(14, reloaded!!.periodSchedule.periodCount)
        assertFalse(reloaded.periodSchedule.allowsJiaoSanEarly)

        val peerStore = InMemoryPeerTimetableStore()
        val peer = PeerTimetable(
            id = "p1",
            nickname = "朋友",
            semesterId = initial.selectedSemesterId,
            semesterName = initial.selectedSemester.name
        )
        peerStore.upsert(peer, STANDALONE_ACCOUNT_ID)
        assertEquals(1, peerStore.peers(STANDALONE_ACCOUNT_ID, initial.selectedSemesterId).size)
        assertEquals(0, peerStore.peers("20240101", initial.selectedSemesterId).size)
    }

    @Test
    fun remindersCalendarWidgetHomeAndShareCodecSupportSixteenPeriods() {
        val schedule = PeriodScheduleConfig.generated(
            count = 16,
            firstStartMinutes = 8 * 60,
            classDuration = 45,
            breakDuration = 10,
            lunchAfter = 4,
            lunchStartMinutes = 14 * 60,
            eveningAfter = 8,
            eveningStartMinutes = 19 * 60,
            allowsJiaoSanEarly = false
        )
        val monday = LocalDate.of(2026, 11, 2)
        val course = Course("c15", "深夜研讨", "李教授", "教3-201", 1, 15, listOf(1))
        val table = Timetable(STANDALONE_ACCOUNT_ID, Semester("term-1", "测试学期", monday.toString()), TableKind.STUDENT, listOf(course), 16, monday.toString(), 1L)

        val home = homeSchedule(table, true, monday, LocalTime.of(20, 0), true, schedule)
        assertEquals(1, home.courses.size)
        assertFalse(home.tomorrow)

        val now = ZonedDateTime.of(monday, LocalTime.of(8, 0), SchoolZone)
        val reminders = ReminderPlanner.plan(table, emptyList(), ReminderSettings(classes = true, classLead = 30), now, schedule)
        assertEquals(1, reminders.size)
        assertTrue(reminders.first().body.contains(Periods.range(15, 15, schedule)))

        val calendarPlan = CalendarSyncPlanner.makePlan(
            table = table,
            exams = emptyList(),
            layout = CalendarSyncLayout.COMBINED,
            includeCourses = true,
            includeExams = false,
            periodSchedule = schedule
        )
        assertEquals(1, calendarPlan.activeBuckets.single().events.size)

        val snapshot = widgetSnapshot(STANDALONE_ACCOUNT_ID, table, monday, true, schedule)
        val card = formatCourseWidget(snapshot, now, false)
        assertEquals(Periods.startTime(15, schedule), card.featured?.startTime)

        val encoded = TimetableShareCodec.encode("m1", "外校同学", "term-1", "测试学期", listOf(course))
        val decoded = TimetableShareCodec.decode(encoded.text)
        assertEquals(15, decoded.courses.single().period)
    }

    @Test
    fun standaloneWorkspaceDecouplesCurrentSemesterFromSelectedHistoricalSemester() {
        val autumnMonday = LocalDate.of(2026, 9, 7)
        val springMonday = LocalDate.of(2026, 3, 2)
        val initial = StandaloneWorkspace.initial(autumnMonday)
        val (multi, pastTerm) = initial.withAddedSemester("2025-2026学年 第2学期", springMonday, select = true)
        assertEquals(pastTerm.id, multi.selectedSemester.id)
        assertEquals(initial.selectedSemesterId, multi.currentSemester(LocalDate.of(2026, 10, 15)).id)
    }
}
