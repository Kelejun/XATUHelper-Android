package com.xatune.app

import com.google.gson.Gson
import com.xatune.app.data.InMemoryScheduleStore
import com.xatune.app.data.ScheduleStore
import com.xatune.app.model.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.Instant
import java.time.LocalDate
import java.time.ZonedDateTime

class ScheduleTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun zonedMillis(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
        ZonedDateTime.of(year, month, day, hour, minute, 0, 0, SchoolZone).toInstant().toEpochMilli()

    @Test
    fun gsonRoundTripPreservesOnlineStudyAndChaoxingFields() {
        val ddl = zonedMillis(2026, 12, 20, 23, 59)
        val item = ScheduleItem(
            id = "cx-course-100-200",
            kind = ScheduleItemKind.ONLINE_STUDY,
            title = "高等数学 任务点",
            courseName = "高等数学",
            deadlineMillis = ddl,
            location = "学习通",
            remainingTaskCount = 7,
            isCompleted = true,
            completedAtMillis = zonedMillis(2026, 12, 18, 12, 0),
            manualCompleted = true,
            manualDeadline = true,
            source = ScheduleItemSource.CHAOXING,
            externalId = "course:100-200",
            sourceUrl = "https://mooc1-2.chaoxing.com/visit/stucoursemiddle?courseid=100&clazzid=200&vc=1&cpi=300"
        )
        assertEquals("剩余 7 个任务点", item.remainingTaskLabel)

        val gson = Gson()
        val decoded = gson.fromJson(gson.toJson(item), ScheduleItem::class.java).normalized()
        assertEquals(item.id, decoded.id)
        assertEquals(ScheduleItemKind.ONLINE_STUDY, decoded.kind)
        assertEquals("高等数学 任务点", decoded.title)
        assertEquals("高等数学", decoded.courseName)
        assertEquals(ddl, decoded.resolvedDeadlineMillis)
        assertEquals(7, decoded.remainingTaskCount)
        assertEquals("剩余 7 个任务点", decoded.remainingTaskLabel)
        assertTrue(decoded.isCompleted)
        assertTrue(decoded.manualCompleted)
        assertTrue(decoded.manualDeadline)
        assertEquals(ScheduleItemSource.CHAOXING, decoded.source)
        assertEquals("course:100-200", decoded.externalId)
        assertEquals(item.sourceUrl, decoded.sourceUrl)
    }

    @Test
    fun legacyJsonWithoutManualDeadlineDecodesSafely() {
        val legacyJson = """{"id":"legacy-1","kind":"homework","title":"旧作业","courseName":"高数"}"""
        val decoded = Gson().fromJson(legacyJson, ScheduleItem::class.java).normalized()
        assertEquals("legacy-1", decoded.id)
        assertEquals(ScheduleItemKind.HOMEWORK, decoded.kind)
        assertFalse(decoded.manualDeadline)
        assertFalse(decoded.manualCompleted)
        assertEquals(ScheduleItemSource.MANUAL, decoded.source)

        val updated = decoded.copy(manualDeadline = true)
        val roundTripped = Gson().fromJson(Gson().toJson(updated), ScheduleItem::class.java).normalized()
        assertTrue(roundTripped.manualDeadline)
    }

    @Test
    fun scheduleStoreCrudAndMultiAccountIsolation() {
        val file = tempFolder.newFile("schedule-items.json")
        val store = ScheduleStore(file)

        val itemA = ScheduleItem(id = "a1", kind = ScheduleItemKind.HOMEWORK, title = "A作业")
        val itemB = ScheduleItem(id = "b1", kind = ScheduleItemKind.EVENT, title = "B日程")
        store.upsert("acc1", itemA)
        store.upsert("acc2", itemB)

        assertEquals(listOf("a1"), store.load("acc1").map { it.id })
        assertEquals(listOf("b1"), store.load("acc2").map { it.id })

        val toggled = store.toggleCompleted("acc1", "a1", nowMillis = 123456L)
        assertTrue(toggled.single().isCompleted)
        assertTrue(toggled.single().manualCompleted)
        assertEquals(123456L, toggled.single().completedAtMillis)

        store.delete("acc1", "a1")
        assertTrue(store.load("acc1").isEmpty())
        assertEquals(listOf("b1"), store.load("acc2").map { it.id })
    }

    @Test
    fun dayScheduleAggregatesAndSortsCoursesExamsPinnedAndTimelineEntries() {
        val monday = LocalDate.of(2026, 12, 14)
        val tuesday = monday.plusDays(1) // day = 2
        val table = Timetable(
            account = "u1",
            semester = Semester("s1", "2026秋", monday.toString()),
            kind = TableKind.STUDENT,
            courses = listOf(
                Course("C1", "数据结构", "王老师", "教1-101", day = 2, period = 1, weeks = listOf(1)),
                Course("C1", "数据结构", "王老师", "教1-101", day = 2, period = 2, weeks = listOf(1)),
                Course("R1", "线上慕课", "李老师", "线上教室", day = 2, period = 3, weeks = listOf(1), isRemote = true),
                Course("C2", "下周课程", "张老师", "教2-202", day = 2, period = 3, weeks = listOf(2))
            ),
            unitCount = 12,
            monday = monday.toString(),
            fetchedAt = 1L
        )
        val officialExams = listOf(
            Exam("ex1", "大学英语", "EN1", "期末", "2026-12-15 14:00-16:00", "教2-105", "12", "")
        )
        val items = listOf(
            ScheduleItem(id = "ev-all", kind = ScheduleItemKind.EVENT, title = "全天会议", startMillis = zonedMillis(2026, 12, 15, 0, 0), isAllDay = true),
            ScheduleItem(id = "hw-11", kind = ScheduleItemKind.HOMEWORK, title = "上午DDL", deadlineMillis = zonedMillis(2026, 12, 15, 11, 0)),
            ScheduleItem(id = "ev-13", kind = ScheduleItemKind.EVENT, title = "午间讨论", startMillis = zonedMillis(2026, 12, 15, 13, 0), endMillis = zonedMillis(2026, 12, 15, 13, 45)),
            ScheduleItem(id = "ce-18", kind = ScheduleItemKind.CUSTOM_EXAM, title = "六级模拟", startMillis = zonedMillis(2026, 12, 15, 18, 0), endMillis = zonedMillis(2026, 12, 15, 20, 0)),
            ScheduleItem(id = "hw-23", kind = ScheduleItemKind.HOMEWORK, title = "晚间DDL", deadlineMillis = zonedMillis(2026, 12, 15, 23, 59))
        )

        val summary = ScheduleAggregator.daySchedule(
            date = tuesday,
            table = table,
            officialExams = officialExams,
            scheduleItems = items,
            hideRemoteCourses = true,
            examAnchor = monday
        )

        assertEquals(listOf("ev-all"), summary.pinnedItems.map { it.id })
        assertEquals(
            listOf(
                "course-C1|2|1|教1-101|王老师-${zonedMillis(2026, 12, 15, 8, 20) / 1000}",
                "item-hw-11",
                "item-ev-13",
                "exam-ex1",
                "item-ce-18",
                "item-hw-23"
            ),
            summary.timelineEntries.map { it.id }
        )
    }

    @Test
    fun deadlineBucketsGroupByUrgencyAndSupportKindFilter() {
        val now = zonedMillis(2026, 12, 14, 10, 0)
        val items = listOf(
            ScheduleItem(id = "d-over", kind = ScheduleItemKind.HOMEWORK, title = "已逾期", deadlineMillis = zonedMillis(2026, 12, 13, 23, 59)),
            ScheduleItem(id = "d-today", kind = ScheduleItemKind.HOMEWORK, title = "今天", deadlineMillis = zonedMillis(2026, 12, 14, 23, 59)),
            ScheduleItem(id = "d-3d", kind = ScheduleItemKind.ONLINE_STUDY, title = "三天内", deadlineMillis = zonedMillis(2026, 12, 16, 20, 0)),
            ScheduleItem(id = "d-7d", kind = ScheduleItemKind.ONLINE_EXAM, title = "七天内", deadlineMillis = zonedMillis(2026, 12, 20, 12, 0)),
            ScheduleItem(id = "d-later", kind = ScheduleItemKind.HOMEWORK, title = "更晚", deadlineMillis = zonedMillis(2026, 12, 30, 12, 0)),
            ScheduleItem(id = "d-noddl", kind = ScheduleItemKind.ONLINE_STUDY, title = "无DDL", remainingTaskCount = 4),
            ScheduleItem(id = "d-done", kind = ScheduleItemKind.HOMEWORK, title = "已完成", deadlineMillis = zonedMillis(2026, 12, 14, 20, 0), isCompleted = true),
            ScheduleItem(id = "ev", kind = ScheduleItemKind.EVENT, title = "日程", startMillis = zonedMillis(2026, 12, 14, 15, 0))
        )

        val allBuckets = ScheduleAggregator.deadlineBuckets(items, filter = null, nowMillis = now)
        assertEquals(
            listOf(
                DeadlineUrgency.OVERDUE,
                DeadlineUrgency.TODAY,
                DeadlineUrgency.WITHIN_THREE_DAYS,
                DeadlineUrgency.WITHIN_SEVEN_DAYS,
                DeadlineUrgency.LATER,
                DeadlineUrgency.NO_DEADLINE
            ),
            allBuckets.map { it.urgency }
        )
        assertFalse(allBuckets.flatMap { it.items }.any { it.id == "d-done" || it.id == "ev" })

        val studyOnly = ScheduleAggregator.deadlineBuckets(items, filter = ScheduleItemKind.ONLINE_STUDY, nowMillis = now)
        assertEquals(listOf("d-3d", "d-noddl"), studyOnly.flatMap { it.items }.map { it.id })
    }

    @Test
    fun mergedExamItemsAndNextUpcomingExamRespectIncludeOnlineToggle() {
        val now = zonedMillis(2026, 12, 14, 10, 0)
        val anchor = LocalDate.of(2026, 12, 14)
        val items = listOf(
            ScheduleItem(
                id = "oe-done",
                kind = ScheduleItemKind.ONLINE_EXAM,
                title = "已完成线上考",
                deadlineMillis = zonedMillis(2026, 12, 15, 18, 0),
                isCompleted = true
            ),
            ScheduleItem(
                id = "oe-next",
                kind = ScheduleItemKind.ONLINE_EXAM,
                title = "数据结构线上考",
                deadlineMillis = zonedMillis(2026, 12, 16, 18, 0)
            ),
            ScheduleItem(
                id = "ce-later",
                kind = ScheduleItemKind.CUSTOM_EXAM,
                title = "英语六级",
                startMillis = zonedMillis(2026, 12, 19, 9, 0),
                endMillis = zonedMillis(2026, 12, 19, 11, 20)
            )
        )

        val nextDefault = ScheduleAggregator.nextUpcomingExam(emptyList(), items, anchor, includeOnlineExams = false, nowMillis = now)
        assertEquals("英语六级", nextDefault?.exam?.course)

        val nextWithOnline = ScheduleAggregator.nextUpcomingExam(emptyList(), items, anchor, includeOnlineExams = true, nowMillis = now)
        assertEquals("数据结构线上考", nextWithOnline?.exam?.course)
    }

    @Test
    fun scheduleCourseMatcherRanksExactPrefixContainsAndTitleMatch() {
        val candidates = listOf("大学物理", "信号与系统(2026秋)", "数据结构与算法", "数据结构", "离散数学")
        val ranked1 = ScheduleCourseMatcher.ranked(candidates, courseName = "数据结构", title = "")
        assertEquals("数据结构", ranked1[0])
        assertEquals("数据结构与算法", ranked1[1])

        val ranked2 = ScheduleCourseMatcher.ranked(candidates, courseName = "信号与系统", title = "")
        assertEquals("信号与系统(2026秋)", ranked2[0])

        val ranked3 = ScheduleCourseMatcher.ranked(candidates, courseName = "", title = "离散数学第三章作业")
        assertEquals("离散数学", ranked3[0])
    }

    @Test
    fun dataIndexMatchesHasActivityActiveDaysBinarySearchAndCrossDayOnlineExam() {
        val monday = LocalDate.of(2026, 12, 14)
        val table = Timetable(
            account = "u1",
            semester = Semester("s1", "2026秋", monday.toString()),
            kind = TableKind.STUDENT,
            courses = listOf(Course("C1", "高数", "", "教1", day = 1, period = 1, weeks = listOf(1))),
            unitCount = 12,
            monday = monday.toString(),
            fetchedAt = 1L
        )
        val items = listOf(
            ScheduleItem(
                id = "multi",
                kind = ScheduleItemKind.EVENT,
                title = "科技周",
                startMillis = zonedMillis(2026, 12, 16, 0, 0),
                endMillis = zonedMillis(2026, 12, 17, 0, 0),
                isAllDay = true
            ),
            ScheduleItem(
                id = "same-oe",
                kind = ScheduleItemKind.ONLINE_EXAM,
                title = "当日线上考",
                startMillis = zonedMillis(2026, 12, 15, 9, 0),
                deadlineMillis = zonedMillis(2026, 12, 15, 11, 0)
            ),
            ScheduleItem(
                id = "cross-oe",
                kind = ScheduleItemKind.ONLINE_EXAM,
                title = "跨天线上考",
                startMillis = zonedMillis(2026, 12, 18, 10, 0),
                deadlineMillis = zonedMillis(2026, 12, 19, 22, 0)
            )
        )
        val index = ScheduleDataIndex(table, emptyList(), items, hideRemoteCourses = true, examAnchor = monday)

        for (offset in -3L..12L) {
            val d = monday.plusDays(offset)
            val direct = ScheduleAggregator.daySchedule(d, table, emptyList(), items, true, examAnchor = monday)
            val hasAct = ScheduleAggregator.hasActivity(d, table, emptyList(), items, true, examAnchor = monday)
            assertEquals(hasAct, !direct.isEmpty)
            assertEquals(hasAct, index.hasActivity(d))
            assertEquals(direct, index.daySchedule(d))
        }

        val expectedDays = listOf(
            LocalDate.of(2026, 12, 14),
            LocalDate.of(2026, 12, 15),
            LocalDate.of(2026, 12, 16),
            LocalDate.of(2026, 12, 17),
            LocalDate.of(2026, 12, 18),
            LocalDate.of(2026, 12, 19)
        )
        assertEquals(expectedDays, index.activeDays)
        assertNull(index.exactRowIndex(LocalDate.of(2026, 12, 13)))
        assertEquals(0, index.exactRowIndex(LocalDate.of(2026, 12, 14)))
        assertEquals(0, index.targetRowIndex(LocalDate.of(2026, 12, 10)))
        assertEquals(5, index.targetRowIndex(LocalDate.of(2026, 12, 25)))

        val crossItem = items[2]
        assertEquals("开放", crossItem.timelineMoment(LocalDate.of(2026, 12, 18))?.secondaryLabel)
        assertEquals("截止", crossItem.timelineMoment(LocalDate.of(2026, 12, 19))?.secondaryLabel)
    }

    @Test
    fun deadlinePresetsResolveSundayCorrectly() {
        val monPresets = ScheduleAggregator.deadlinePresets(zonedMillis(2026, 12, 14, 10, 0))
        assertEquals(listOf("今晚 23:59", "明晚 23:59", "3天后", "本周日", "下周"), monPresets.map { it.label })
        assertEquals(zonedMillis(2026, 12, 20, 23, 59), monPresets[3].millis)

        val satPresets = ScheduleAggregator.deadlinePresets(zonedMillis(2026, 12, 19, 15, 0))
        assertEquals(zonedMillis(2026, 12, 20, 23, 59), satPresets[3].millis)
    }
}
