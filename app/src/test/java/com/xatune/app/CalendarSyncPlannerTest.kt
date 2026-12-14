package com.xatune.app

import com.xatune.app.model.*
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset

class CalendarSyncPlannerTest {
    private val monday = LocalDate.of(2026, 9, 7)

    private fun sampleTable(): Timetable = Timetable(
        account = "20230001",
        semester = Semester("s1", "2026秋"),
        kind = TableKind.STUDENT,
        courses = listOf(
            // Regular consecutive block in 教3 periods 3-4 -> special 10:10-11:40 schedule
            Course("CS101", "计算机网络", "张老师", "教3-201", day = 1, period = 3, weeks = listOf(1, 2)),
            Course("CS101", "计算机网络", "张老师", "教3-201", day = 1, period = 4, weeks = listOf(1, 2)),
            // Local manual course (should omit local- course key in notes)
            Course("local-abc", "小组讨论", "", "图书馆", day = 2, period = 1, weeks = listOf(1), localId = "local-abc|2|1"),
            // Remote and placeholder courses must always be excluded from system calendar
            Course("ON201", "创业基础", "李老师", "线上教室", day = 3, period = 1, weeks = listOf(1), isRemote = true),
            Course("PR301", "课程设计", "王老师", "实践环节选课", day = 4, period = 1, weeks = listOf(1), isPlaceholder = true)
        ),
        unitCount = 12,
        monday = monday.toString(),
        fetchedAt = 1_000L,
        includesHiddenCourses = true
    )

    private fun sampleExams(): List<Exam> = listOf(
        // Exact start and end time
        Exam("e1", "计算机网络", "CS101", "期末考试", "2026-12-20 09:00-11:00", "教1-101", "18", "带学生证"),
        // Only start time -> defaults to 2 hours
        Exam("e2", "高等数学", "MATH01", "期末考试", "2026-12-22 14:30", "教2-202", "", ""),
        // Date only -> all-day UTC midnight event
        Exam("e3", "体育测试", "PE01", "体测", "2026-12-25", "操场", "", ""),
        // No date -> skipped
        Exam("e4", "英语口试", "EN01", "口试", "待定", "", "", "")
    )

    @Test
    fun planCoursesMergesBlocksAppliesBuilding3ScheduleAndFiltersRemoteOrPlaceholder() {
        val events = CalendarSyncPlanner.planCourses(sampleTable())
        // 2 weeks of CS101 + 1 week of local-abc = 3 events (ON201 and PR301 excluded)
        assertEquals(3, events.size)

        val week1Cs = events.first { it.title == "计算机网络" && it.notes.startsWith("第 1 周") }
        assertEquals("教3-201", week1Cs.location)
        assertFalse(week1Cs.isAllDay)
        assertEquals(
            monday.atTime(LocalTime.of(10, 10)).atZone(SchoolZone).toInstant().toEpochMilli(),
            week1Cs.startMillis
        )
        assertEquals(
            monday.atTime(LocalTime.of(11, 40)).atZone(SchoolZone).toInstant().toEpochMilli(),
            week1Cs.endMillis
        )
        assertTrue(week1Cs.notes.contains("第 1 周 · 第 3–4 节"))
        assertTrue(week1Cs.notes.contains("教师：张老师"))
        assertTrue(week1Cs.notes.contains("课程号：CS101"))

        val localEvent = events.single { it.title == "小组讨论" }
        assertEquals("图书馆", localEvent.location)
        assertFalse(localEvent.notes.contains("课程号："))
    }

    @Test
    fun planExamsHandlesExactRangeDefaultDurationAllDayAndPrefixing() {
        val combinedExams = CalendarSyncPlanner.planExams(sampleExams(), monday, prefixTitle = true)
        assertEquals(3, combinedExams.size)

        val e1 = combinedExams[0]
        assertEquals("考试：计算机网络", e1.title)
        assertEquals("教1-101 · 座位 18", e1.location)
        assertFalse(e1.isAllDay)
        assertEquals(
            LocalDate.of(2026, 12, 20).atTime(9, 0).atZone(SchoolZone).toInstant().toEpochMilli(),
            e1.startMillis
        )
        assertEquals(
            LocalDate.of(2026, 12, 20).atTime(11, 0).atZone(SchoolZone).toInstant().toEpochMilli(),
            e1.endMillis
        )
        assertTrue(e1.notes.contains("期末考试"))
        assertTrue(e1.notes.contains("座位号：18"))
        assertTrue(e1.notes.contains("备注：带学生证"))
        assertTrue(e1.notes.contains("课程序号：CS101"))

        val e2 = combinedExams[1]
        assertEquals("考试：高等数学", e2.title)
        assertEquals("教2-202", e2.location)
        assertFalse(e2.isAllDay)
        assertEquals(
            LocalDate.of(2026, 12, 22).atTime(14, 30).atZone(SchoolZone).toInstant().toEpochMilli(),
            e2.startMillis
        )
        assertEquals(
            LocalDate.of(2026, 12, 22).atTime(16, 30).atZone(SchoolZone).toInstant().toEpochMilli(),
            e2.endMillis
        )

        val e3 = combinedExams[2]
        assertEquals("考试：体育测试", e3.title)
        assertTrue(e3.isAllDay)
        assertEquals(
            LocalDate.of(2026, 12, 25).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
            e3.startMillis
        )
        assertEquals(
            LocalDate.of(2026, 12, 26).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
            e3.endMillis
        )

        val separateExams = CalendarSyncPlanner.planExams(sampleExams(), monday, prefixTitle = false)
        assertEquals(listOf("计算机网络", "高等数学", "体育测试"), separateExams.map { it.title })
    }

    @Test
    fun makePlanRoutesBucketsAndObsoleteSlotsAcrossLayoutsAndToggles() {
        val combined = CalendarSyncPlanner.makePlan(
            table = sampleTable(),
            exams = sampleExams(),
            layout = CalendarSyncLayout.COMBINED,
            includeCourses = true,
            includeExams = true,
            examAnchor = monday
        )
        assertEquals(listOf(CalendarSyncSlot.COMBINED), combined.activeBuckets.map { it.slot })
        assertEquals(listOf(CalendarSyncSlot.COURSES, CalendarSyncSlot.EXAMS), combined.obsoleteSlots)
        assertEquals(6, combined.activeBuckets.single().events.size)

        val separate = CalendarSyncPlanner.makePlan(
            table = sampleTable(),
            exams = sampleExams(),
            layout = CalendarSyncLayout.SEPARATE,
            includeCourses = true,
            includeExams = true,
            examAnchor = monday
        )
        assertEquals(listOf(CalendarSyncSlot.COURSES, CalendarSyncSlot.EXAMS), separate.activeBuckets.map { it.slot })
        assertEquals(listOf(CalendarSyncSlot.COMBINED), separate.obsoleteSlots)
        assertEquals(3, separate.activeBuckets[0].events.size)
        assertEquals(3, separate.activeBuckets[1].events.size)

        val coursesOnly = CalendarSyncPlanner.makePlan(
            table = sampleTable(),
            exams = sampleExams(),
            layout = CalendarSyncLayout.SEPARATE,
            includeCourses = true,
            includeExams = false,
            examAnchor = monday
        )
        assertEquals(listOf(CalendarSyncSlot.COURSES), coursesOnly.activeBuckets.map { it.slot })
        assertEquals(listOf(CalendarSyncSlot.COMBINED, CalendarSyncSlot.EXAMS), coursesOnly.obsoleteSlots)
    }

    @Test
    fun diffDetectsNoOpUpdatesCreatesDeletesAndFallbackMatching() {
        val planned = CalendarSyncPlanner.planCourses(sampleTable())
        val initial = CalendarSyncPlanner.diff(emptyList(), planned)
        assertEquals(3, initial.creates.size)
        assertTrue(initial.updates.isEmpty())
        assertTrue(initial.deletes.isEmpty())
        assertTrue(initial.hasChanges)

        val existing = planned.mapIndexed { idx, ev ->
            ExistingCalendarEvent(
                eventId = idx + 10L,
                syncKey = ev.syncKey,
                title = ev.title,
                location = ev.location,
                notes = ev.notes,
                startMillis = ev.startMillis,
                endMillis = ev.endMillis,
                isAllDay = ev.isAllDay
            )
        }
        val noOp = CalendarSyncPlanner.diff(existing, planned)
        assertFalse(noOp.hasChanges)
        assertEquals(3, noOp.unchangedCount)

        // Modify room on event 0, remove event 2, add a brand new event, and clear syncKey on event 1 to test fallback match
        val modifiedExisting = listOf(
            existing[0].copy(location = "旧教室"),
            existing[1].copy(syncKey = null),
            existing[2],
            ExistingCalendarEvent(99L, "stale-key", "已删除课程", null, "", Instant.now().toEpochMilli(), Instant.now().toEpochMilli() + 3600_000L, false)
        )
        val extraEvent = planned[0].copy(syncKey = "brandnew00000001", title = "新增实验")
        val nextPlanned = listOf(planned[0], planned[1], extraEvent)
        val delta = CalendarSyncPlanner.diff(modifiedExisting, nextPlanned)

        assertTrue(delta.hasChanges)
        assertEquals(listOf(extraEvent), delta.creates)
        // existing[0] changed location -> update; existing[1] had null syncKey -> update to persist syncKey
        assertEquals(listOf(10L, 11L), delta.updates.map { it.eventId })
        assertEquals(listOf(12L, 99L), delta.deletes)
        assertEquals(0, delta.unchangedCount)
    }

    @Test
    fun syncKeyUriRoundTripAndFallbackParsing() {
        val uri = CalendarSyncPlanner.syncUriFor("abcdef0123456789")
        assertEquals("xatune://calendar?k=abcdef0123456789", uri)
        assertEquals("abcdef0123456789", CalendarSyncPlanner.parseSyncKey("abcdef0123456789", null))
        assertEquals("abcdef0123456789", CalendarSyncPlanner.parseSyncKey(null, uri))
        assertNull(CalendarSyncPlanner.parseSyncKey("", "https://example.com"))
    }

    @Test
    fun makePlanIncludesScheduleSlotCustomExamsAndDdlDedup() {
        val scheduleItems = listOf(
            ScheduleItem(
                id = "ev-all",
                kind = ScheduleItemKind.EVENT,
                title = "校园马拉松",
                startMillis = LocalDate.of(2026, 12, 21).atStartOfDay(SchoolZone).toInstant().toEpochMilli(),
                isAllDay = true
            ),
            ScheduleItem(
                id = "hw-1",
                kind = ScheduleItemKind.HOMEWORK,
                title = "编译原理作业",
                courseName = "编译原理",
                deadlineMillis = LocalDate.of(2026, 12, 22).atTime(23, 59).atZone(SchoolZone).toInstant().toEpochMilli()
            ),
            ScheduleItem(
                id = "hw-done",
                kind = ScheduleItemKind.HOMEWORK,
                title = "已完成作业",
                deadlineMillis = LocalDate.of(2026, 12, 22).atTime(20, 0).atZone(SchoolZone).toInstant().toEpochMilli(),
                isCompleted = true
            ),
            ScheduleItem(
                id = "oe-1",
                kind = ScheduleItemKind.ONLINE_EXAM,
                title = "线性代数线上考",
                deadlineMillis = LocalDate.of(2026, 12, 23).atTime(18, 0).atZone(SchoolZone).toInstant().toEpochMilli()
            ),
            ScheduleItem(
                id = "ce-1",
                kind = ScheduleItemKind.CUSTOM_EXAM,
                title = "英语六级",
                startMillis = LocalDate.of(2026, 12, 19).atTime(15, 0).atZone(SchoolZone).toInstant().toEpochMilli(),
                endMillis = LocalDate.of(2026, 12, 19).atTime(17, 25).atZone(SchoolZone).toInstant().toEpochMilli()
            )
        )

        val separateWithOnlineInExams = CalendarSyncPlanner.makePlan(
            table = sampleTable(),
            exams = sampleExams(),
            layout = CalendarSyncLayout.SEPARATE,
            includeCourses = true,
            includeExams = true,
            examAnchor = monday,
            scheduleItems = scheduleItems,
            includeScheduleItems = true,
            includeOnlineExams = true,
            manageScheduleSlot = true
        )
        assertEquals(
            listOf(CalendarSyncSlot.COURSES, CalendarSyncSlot.EXAMS, CalendarSyncSlot.SCHEDULE),
            separateWithOnlineInExams.activeBuckets.map { it.slot }
        )
        assertEquals("XATune 日程", CalendarSyncSlot.SCHEDULE.calendarTitle)

        val examTitles = separateWithOnlineInExams.activeBuckets[1].events.map { it.title }
        assertTrue("英语六级" in examTitles)
        assertTrue("线性代数线上考" in examTitles)

        val scheduleTitles = separateWithOnlineInExams.activeBuckets[2].events.map { it.title }
        assertEquals(listOf("校园马拉松", "作业截止：编译原理作业"), scheduleTitles)
        val marathon = separateWithOnlineInExams.activeBuckets[2].events.first { it.title == "校园马拉松" }
        assertTrue(marathon.isAllDay)
        assertEquals(LocalDate.of(2026, 12, 21).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(), marathon.startMillis)
    }
}
