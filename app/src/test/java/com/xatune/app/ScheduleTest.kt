package com.xatune.app

import com.xatune.app.data.ScheduleStore
import com.xatune.app.model.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

class ScheduleTest {
    private fun millis(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
        LocalDateTime.of(year, month, day, hour, minute)
            .atZone(SchoolZone)
            .toInstant()
            .toEpochMilli()

    private fun millis(date: LocalDate): Long =
        date.atStartOfDay(SchoolZone).toInstant().toEpochMilli()

    private val monday = LocalDate.of(2026, 12, 14)
    private val targetTuesday = LocalDate.of(2026, 12, 15)

    private fun table(courses: List<Course>) = Timetable(
        account = "a",
        semester = Semester("s", "学期"),
        kind = TableKind.STUDENT,
        courses = courses,
        unitCount = 12,
        monday = monday.toString(),
        fetchedAt = 1
    )

    private val courses = listOf(
        Course("K1", "数据结构", "陈老师", "教2-201", 2, 1, listOf(1)),
        Course("K1", "数据结构", "陈老师", "教2-201", 2, 2, listOf(1)),
        Course("K2", "线上选修", "李老师", "学习通", 2, 3, listOf(1), isRemote = true),
        Course("K3", "单周实验", "王老师", "实101", 2, 5, listOf(2))
    )
    private val timetable = table(courses)

    private val officialExam = Exam(
        id = "off-1", course = "计算机网络", code = "CN101", name = "期末考试",
        time = "2026-12-15 14:00-16:00", room = "教3-102", seat = "18", note = ""
    )
    private val cetExam = ScheduleItem(
        id = "cet-1", kind = ScheduleItemKind.CUSTOM_EXAM, title = "大学英语六级",
        startDate = millis(2026, 12, 15, 19, 0),
        endDate = millis(2026, 12, 15, 21, 10),
        location = "教1-305", seat = "07"
    )
    private val allDayEvent = ScheduleItem(
        id = "ev-all", kind = ScheduleItemKind.EVENT, title = "校园开放日",
        startDate = millis(targetTuesday), endDate = millis(targetTuesday), isAllDay = true
    )
    private val timedEvent = ScheduleItem(
        id = "ev-timed", kind = ScheduleItemKind.EVENT, title = "班会",
        startDate = millis(2026, 12, 15, 12, 30),
        endDate = millis(2026, 12, 15, 13, 15),
        location = "工2-101"
    )
    private val todayDDL = ScheduleItem(
        id = "ddl-tue", kind = ScheduleItemKind.HOMEWORK, title = "实验报告",
        courseName = "数据结构", deadline = millis(2026, 12, 15, 23, 59)
    )
    private val middayDDL = ScheduleItem(
        id = "ddl-midday", kind = ScheduleItemKind.HOMEWORK, title = "课堂小测",
        courseName = "数据结构", deadline = millis(2026, 12, 15, 11, 0)
    )

    @Test
    fun occursOnAndTimelineMoment() {
        val ddl = millis(2026, 12, 15, 23, 59)
        val hw = ScheduleItem(id = "h", kind = ScheduleItemKind.HOMEWORK, title = "作业", deadline = ddl)
        assertTrue(hw.occursOn(targetTuesday))
        assertFalse(hw.occursOn(monday))
        val moment = hw.timelineMoment(targetTuesday)
        assertEquals(ddl, moment?.sortDate)
        assertEquals(ddl, moment?.endDate)
        assertEquals("截止", moment?.secondaryLabel)

        assertTrue(allDayEvent.occursOn(targetTuesday))
        assertNull(allDayEvent.timelineMoment(targetTuesday))

        val online = ScheduleItem(
            id = "on", kind = ScheduleItemKind.ONLINE_EXAM, title = "线上",
            startDate = millis(2026, 12, 18, 9, 0),
            deadline = millis(2026, 12, 19, 21, 0)
        )
        assertEquals("开放", online.timelineMoment(LocalDate.of(2026, 12, 18))?.secondaryLabel)
        assertEquals("截止", online.timelineMoment(LocalDate.of(2026, 12, 19))?.secondaryLabel)
    }

    @Test
    fun dayScheduleOrderingAndPinned() {
        val day = ScheduleAggregator.daySchedule(
            table = timetable,
            exams = listOf(officialExam),
            scheduleItems = listOf(cetExam, allDayEvent, timedEvent, todayDDL, middayDDL),
            date = targetTuesday,
            now = millis(2026, 12, 14, 18, 0),
            periodSchedule = PeriodScheduleConfig.xatuDefault,
            hideRemoteCourses = true
        )
        assertEquals(listOf("ev-all"), day.pinnedItems.map { it.id })
        assertEquals(6, day.timelineEntries.size)

        val first = day.timelineEntries[0] as DayEntry.Course
        assertEquals("数据结构", first.block.name)
        assertEquals(1, first.block.start)
        assertEquals(2, first.block.end)
        assertEquals(millis(2026, 12, 15, 8, 20), first.startMillis)
        assertEquals(millis(2026, 12, 15, 10, 0), first.endMillis)

        assertEquals("ddl-midday", (day.timelineEntries[1] as DayEntry.Item).item.id)
        assertEquals("ev-timed", (day.timelineEntries[2] as DayEntry.Item).item.id)
        assertEquals("off-1", (day.timelineEntries[3] as DayEntry.OfficialExam).exam.id)
        assertEquals("cet-1", (day.timelineEntries[4] as DayEntry.Item).item.id)
        assertEquals("ddl-tue", (day.timelineEntries[5] as DayEntry.Item).item.id)

        // 隐藏线上课程 + 非本周过滤
        val noHide = ScheduleAggregator.daySchedule(
            timetable, emptyList(), emptyList(), targetTuesday,
            millis(2026, 12, 14, 18, 0), PeriodScheduleConfig.xatuDefault, hideRemoteCourses = false
        )
        assertEquals(2, noHide.timelineEntries.size)
        val week2Tuesday = LocalDate.of(2026, 12, 22)
        val secondWeek = ScheduleAggregator.daySchedule(
            timetable, emptyList(), emptyList(), week2Tuesday,
            millis(2026, 12, 14, 18, 0), PeriodScheduleConfig.xatuDefault, hideRemoteCourses = true
        )
        assertEquals(1, secondWeek.timelineEntries.size)
        assertEquals("单周实验", (secondWeek.timelineEntries[0] as DayEntry.Course).block.name)
    }

    @Test
    fun deadlineBucketsGroupingAndFiltering() {
        val now = LocalDate.of(2026, 12, 14)
        val nowMillis = millis(2026, 12, 14, 18, 0)
        val overdueHW = ScheduleItem(id = "d-over", kind = ScheduleItemKind.HOMEWORK, title = "逾期", deadline = millis(2026, 12, 14, 12, 0))
        val todayHW = ScheduleItem(id = "d-today", kind = ScheduleItemKind.HOMEWORK, title = "今晚", deadline = millis(2026, 12, 14, 23, 0))
        val day3Exam = ScheduleItem(id = "d-3", kind = ScheduleItemKind.ONLINE_EXAM, title = "线上测验", deadline = millis(2026, 12, 16, 20, 0))
        val day6Study = ScheduleItem(id = "d-6", kind = ScheduleItemKind.ONLINE_STUDY, title = "网课", deadline = millis(2026, 12, 20, 20, 0), remainingTaskCount = 5)
        val day10HW = ScheduleItem(id = "d-10", kind = ScheduleItemKind.HOMEWORK, title = "更晚", deadline = millis(2026, 12, 26, 20, 0))
        val doneHW = ScheduleItem(id = "d-done", kind = ScheduleItemKind.HOMEWORK, title = "已完成", deadline = millis(2026, 12, 14, 21, 0), isCompleted = true)
        val noDeadline = ScheduleItem(id = "d-none", kind = ScheduleItemKind.HOMEWORK, title = "无截止")

        val buckets = ScheduleAggregator.deadlineBuckets(
            items = listOf(overdueHW, todayHW, day3Exam, day6Study, day10HW, doneHW, allDayEvent, noDeadline),
            now = now,
            nowMillis = nowMillis
        )
        assertEquals(
            listOf(
                DeadlineUrgency.OVERDUE, DeadlineUrgency.TODAY, DeadlineUrgency.WITHIN_THREE_DAYS,
                DeadlineUrgency.WITHIN_SEVEN_DAYS, DeadlineUrgency.LATER, DeadlineUrgency.NO_DEADLINE
            ),
            buckets.map { it.urgency }
        )
        assertTrue(buckets.flatMap { it.items }.none { it.id == "d-done" || it.id == "ev-all" })
        assertEquals(listOf("d-over"), buckets.first { it.urgency == DeadlineUrgency.OVERDUE }.items.map { it.id })

        val filteredStudy = ScheduleAggregator.deadlineBuckets(
            items = listOf(overdueHW, todayHW, day3Exam, day6Study),
            kind = ScheduleItemKind.ONLINE_STUDY,
            now = now,
            nowMillis = nowMillis
        )
        assertEquals(1, filteredStudy.size)
        assertEquals(listOf("d-6"), filteredStudy[0].items.map { it.id })
    }

    @Test
    fun upcomingDeadlinesAndUrgentCounts() {
        val now = millis(2026, 12, 14, 18, 0)
        val items = listOf(
            ScheduleItem(id = "a", kind = ScheduleItemKind.HOMEWORK, title = "逾期", deadline = millis(2026, 12, 14, 12, 0)),
            ScheduleItem(id = "b", kind = ScheduleItemKind.HOMEWORK, title = "今天", deadline = millis(2026, 12, 14, 23, 0)),
            ScheduleItem(id = "c", kind = ScheduleItemKind.ONLINE_EXAM, title = "三天", deadline = millis(2026, 12, 16, 20, 0)),
            ScheduleItem(id = "d", kind = ScheduleItemKind.HOMEWORK, title = "七天", deadline = millis(2026, 12, 20, 20, 0)),
            ScheduleItem(id = "e", kind = ScheduleItemKind.HOMEWORK, title = "之后", deadline = millis(2026, 12, 23, 20, 0)),
            ScheduleItem(id = "f", kind = ScheduleItemKind.HOMEWORK, title = "无截止"),
            ScheduleItem(id = "g", kind = ScheduleItemKind.HOMEWORK, title = "完成", deadline = millis(2026, 12, 15, 20, 0), isCompleted = true)
        )
        val upcoming = ScheduleAggregator.upcomingDeadlines(items, limit = 2, now = LocalDate.of(2026, 12, 14))
        assertEquals(listOf("a", "b"), upcoming.map { it.id })
        val counts = ScheduleAggregator.urgentDeadlineCount(items, now = now, withinDays = 7)
        // 截止 Dec22 00:00 前：b、c、d 为 urgent；a 为 overdue
        assertEquals(1, counts.first)
        assertEquals(3, counts.second)
    }

    @Test
    fun mergedExamItemsAndNextUpcomingExam() {
        val now = millis(2026, 12, 14, 18, 0)
        val earlyOnlineExam = ScheduleItem(
            id = "on-early", kind = ScheduleItemKind.ONLINE_EXAM, title = "马原线上测试",
            deadline = millis(2026, 12, 14, 21, 0), location = "学习通"
        )
        val nextDefault = ScheduleAggregator.nextUpcomingExam(
            officialExams = listOf(officialExam),
            scheduleItems = listOf(earlyOnlineExam, cetExam),
            now = now
        )
        assertEquals("off-1", nextDefault?.exam?.id)
        assertNull(nextDefault?.scheduleItem)
        assertFalse(nextDefault!!.isCustom)

        val next1 = ScheduleAggregator.nextUpcomingExam(
            officialExams = listOf(officialExam),
            scheduleItems = listOf(earlyOnlineExam, cetExam),
            includeOnlineExams = true,
            now = now
        )
        assertEquals("on-early", next1?.scheduleItem?.id)
        assertTrue(next1!!.isOnline)

        val completedOnline = earlyOnlineExam.copy(isCompleted = true)
        val next2 = ScheduleAggregator.nextUpcomingExam(
            officialExams = listOf(officialExam),
            scheduleItems = listOf(completedOnline, cetExam),
            includeOnlineExams = true,
            now = now
        )
        assertEquals("off-1", next2?.exam?.id)

        val merged = ScheduleAggregator.mergedExamItems(
            officialExams = listOf(officialExam),
            scheduleItems = listOf(cetExam, earlyOnlineExam, todayDDL),
            anchor = LocalDate.of(2026, 12, 14)
        )
        assertEquals(3, merged.size)
        assertTrue(merged.any { it.isCustom && it.scheduleItem?.id == "cet-1" })
        assertTrue(merged.any { it.isOnline })
        assertEquals("自定义", merged.first { it.scheduleItem?.id == "cet-1" }.exam.code)
    }

    @Test
    fun deadlinePresetsIncludeThisSunday() {
        val mondayPresets = ScheduleAggregator.deadlinePresets(millis(2026, 12, 14, 10, 0))
        assertEquals(listOf("今晚 23:59", "明晚 23:59", "3天后", "本周日", "下周"), mondayPresets.map { it.label })
        assertEquals(
            millis(2026, 12, 20, 23, 59),
            mondayPresets.first { it.label == "本周日" }.dateTimeMillis
        )
        val saturdayPresets = ScheduleAggregator.deadlinePresets(millis(2026, 12, 19, 15, 0))
        assertEquals(
            millis(2026, 12, 20, 23, 59),
            saturdayPresets.first { it.label == "本周日" }.dateTimeMillis
        )
    }

    @Test
    fun hasActivityMatchesActivityIndex() {
        val now = millis(2026, 12, 14, 18, 0)
        val activityIndex = ScheduleActivityIndex(
            table = timetable,
            hideRemoteCourses = true,
            officialExams = listOf(officialExam),
            anchor = LocalDate.of(2026, 12, 14)
        )
        val items = listOf(cetExam, allDayEvent, timedEvent, todayDDL)
        for (dayShift in -2L..5L) {
            val probeDay = monday.plusDays(dayShift)
            val dayResult = ScheduleAggregator.daySchedule(
                timetable, listOf(officialExam), items, probeDay, now,
                PeriodScheduleConfig.xatuDefault, hideRemoteCourses = true
            )
            val shortCircuit = ScheduleAggregator.hasActivity(
                probeDay, timetable, listOf(officialExam), items, now,
                PeriodScheduleConfig.xatuDefault, hideRemoteCourses = true
            )
            val indexed = activityIndex.hasActivity(probeDay, monday, items)
            assertEquals("shortCircuit dayShift=$dayShift", !dayResult.isEmpty, shortCircuit)
            assertEquals("index dayShift=$dayShift", !dayResult.isEmpty, indexed)
        }
    }

    @Test
    fun courseMatcherRanking() {
        val candidates = listOf("大学英语", "数据结构与算法", "信号与系统(2026秋)", "数据结构", "离散数学")
        val exactFirst = ScheduleCourseMatcher.ranked(candidates, courseName = "数据结构")
        assertEquals("数据结构", exactFirst.first())
        assertEquals("数据结构与算法", exactFirst[1])

        val containsFirst = ScheduleCourseMatcher.ranked(candidates, courseName = "信号与系统")
        assertEquals("信号与系统(2026秋)", containsFirst.first())

        val titleAssisted = ScheduleCourseMatcher.ranked(candidates, courseName = "", title = "离散数学第三章作业")
        assertEquals("离散数学", titleAssisted.first())
    }

    @Test
    fun dataIndexMatchesAggregator() {
        val now = millis(2026, 12, 14, 18, 0)
        val multiDayAllDay = ScheduleItem(
            id = "ev-multi-allday", kind = ScheduleItemKind.EVENT, title = "校运会",
            startDate = millis(2026, 12, 16, 0, 0),
            endDate = millis(2026, 12, 18, 0, 0),
            isAllDay = true
        )
        val sameDayOnlineExam = ScheduleItem(
            id = "on-same-day", kind = ScheduleItemKind.ONLINE_EXAM, title = "数据库随堂测",
            startDate = millis(2026, 12, 17, 10, 0),
            deadline = millis(2026, 12, 17, 11, 30)
        )
        val crossDayOnlineExam = ScheduleItem(
            id = "on-cross-day", kind = ScheduleItemKind.ONLINE_EXAM, title = "跨天线上期末",
            startDate = millis(2026, 12, 18, 9, 0),
            deadline = millis(2026, 12, 19, 21, 0)
        )
        val comprehensiveItems = listOf(
            cetExam, allDayEvent, timedEvent, todayDDL, middayDDL,
            multiDayAllDay, sameDayOnlineExam, crossDayOnlineExam
        )
        val dataIndex = ScheduleDataIndex(
            timetable = timetable,
            weekOneMonday = monday,
            periodSchedule = PeriodScheduleConfig.xatuDefault,
            hideRemoteCourses = true,
            officialExams = listOf(officialExam),
            items = comprehensiveItems,
            anchor = LocalDate.of(2026, 12, 14)
        )
        for (dayShift in -3L..12L) {
            val probeDay = monday.plusDays(dayShift)
            val expected = ScheduleAggregator.daySchedule(
                timetable, listOf(officialExam), comprehensiveItems, probeDay, now,
                PeriodScheduleConfig.xatuDefault, hideRemoteCourses = true
            )
            val actual = dataIndex.daySchedule(probeDay)
            assertEquals("daySchedule dayShift=$dayShift", expected, actual)
            assertEquals("hasActivity dayShift=$dayShift", !expected.isEmpty, dataIndex.hasActivity(probeDay))
        }

        val expectedActiveDays = listOf(
            LocalDate.of(2026, 12, 15),
            LocalDate.of(2026, 12, 16),
            LocalDate.of(2026, 12, 17),
            LocalDate.of(2026, 12, 18),
            LocalDate.of(2026, 12, 19),
            LocalDate.of(2026, 12, 22)
        )
        assertEquals(expectedActiveDays, dataIndex.activeDays)
        assertNull(dataIndex.exactRowIndex(LocalDate.of(2026, 12, 14)))
        assertEquals(3, dataIndex.exactRowIndex(LocalDate.of(2026, 12, 18)))
        assertEquals(0, dataIndex.targetRowIndex(LocalDate.of(2026, 12, 14)))
        assertEquals(5, dataIndex.targetRowIndex(LocalDate.of(2026, 12, 20)))
        assertEquals(5, dataIndex.targetRowIndex(LocalDate.of(2026, 12, 30)))

        val openDay = dataIndex.daySchedule(LocalDate.of(2026, 12, 18))
        assertTrue(openDay.timelineEntries.any { it is DayEntry.Item && it.item.id == "on-cross-day" })
        assertEquals("开放", crossDayOnlineExam.timelineMoment(LocalDate.of(2026, 12, 18))?.secondaryLabel)
        assertEquals("截止", crossDayOnlineExam.timelineMoment(LocalDate.of(2026, 12, 19))?.secondaryLabel)

        // estimatedRowHeight 与 daySchedule 条目数一致
        val emptyHeight = dataIndex.estimatedRowHeight(LocalDate.of(2026, 12, 14))
        assertEquals(72, emptyHeight)
        val busy = dataIndex.daySchedule(LocalDate.of(2026, 12, 15))
        assertEquals(
            52 + busy.pinnedItems.size * 66 + busy.timelineEntries.size * 71,
            dataIndex.estimatedRowHeight(LocalDate.of(2026, 12, 15))
        )
    }

    @Test
    fun storeJsonRoundTripAndOperations() {
        val dir = Files.createTempDirectory("xatune-schedule-test").toFile()
        try {
            val file = File(dir, "schedule-items.json")
            val store = ScheduleStore(file)
            val hw = ScheduleItem(
                id = "hw-1", kind = ScheduleItemKind.HOMEWORK, title = "高数习题",
                courseName = "高等数学", deadline = millis(2026, 12, 15, 22, 0),
                createdAt = millis(2026, 12, 14, 10, 0),
                updatedAt = millis(2026, 12, 14, 10, 0)
            )
            val otherAccountItem = ScheduleItem(
                id = "ev-other", kind = ScheduleItemKind.EVENT, title = "研究生组会",
                startDate = millis(2026, 12, 15, 15, 0),
                endDate = millis(2026, 12, 15, 16, 30)
            )
            assertEquals(1, store.upsert("2024001", hw, now = millis(2026, 12, 14, 11, 0)).size)
            store.upsert("2024002", otherAccountItem, now = millis(2026, 12, 14, 11, 0))
            assertEquals(1, store.items("2024001").size)
            assertEquals(1, store.items("2024002").size)

            // 重新创建实例验证文件中往返
            val reopened = ScheduleStore(file)
            val loaded = reopened.items("2024001").single()
            assertEquals(hw.id, loaded.id)
            assertEquals(ScheduleItemKind.HOMEWORK, loaded.kind)
            assertEquals(hw.deadline, loaded.deadline)
            assertEquals(millis(2026, 12, 14, 11, 0), loaded.updatedAt)
            assertFalse(loaded.manualDeadline)

            val toggled = reopened.toggleCompleted("2024001", "hw-1", now = millis(2026, 12, 14, 19, 0))
            assertTrue(toggled.first().isCompleted)
            assertTrue(toggled.first().manualCompleted)
            assertEquals(millis(2026, 12, 14, 19, 0), toggled.first().completedAt)

            val afterDelete = reopened.delete("2024001", "hw-1")
            assertTrue(afterDelete.isEmpty())
            assertEquals(1, reopened.items("2024002").size)

            // 空列表移除 account key
            reopened.replaceItems("2024002", emptyList())
            assertTrue(reopened.items("2024002").isEmpty())

            // 旧版 JSON（缺字段）反序列化默认值
            val legacy = """{
              "id": "legacy-hw-1",
              "kind": "homework",
              "title": "旧版作业",
              "courseName": "高等数学",
              "source": "chaoxing"
            }"""
            file.writeText("""{"2024003":[$legacy]}""", Charsets.UTF_8)
            val legacyLoaded = ScheduleStore(file).items("2024003").single()
            assertEquals("legacy-hw-1", legacyLoaded.id)
            assertEquals("旧版作业", legacyLoaded.title)
            assertEquals(ScheduleItemSource.CHAOXING, legacyLoaded.source)
            assertFalse(legacyLoaded.manualDeadline)
            assertFalse(legacyLoaded.isCompleted)
            assertEquals("", legacyLoaded.location)

            // 含全部字段的条目往返（含 manualDeadline、onlineStudy）
            val study = ScheduleItem(
                id = "cx-study-1", kind = ScheduleItemKind.ONLINE_STUDY,
                title = "第 4 章视频学习", courseName = "形势与政策",
                deadline = millis(2026, 12, 16, 23, 59),
                remainingTaskCount = 7, manualCompleted = true,
                manualDeadline = true, source = ScheduleItemSource.CHAOXING,
                externalID = "mooc-99182", sourceURL = "https://mooc1.chaoxing.com/course/1"
            )
            store.replaceItems("2024004", listOf(study))
            val store2 = ScheduleStore(file)
            val reloaded = store2.items("2024004").single()
            assertEquals(study, reloaded)
            assertEquals("剩余 7 个任务点", reloaded.remainingTaskLabel)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun inMemoryStorageMatchesStoreBehavior() {
        val storage = com.xatune.app.data.InMemoryScheduleStorage()
        val item = ScheduleItem(id = "h1", kind = ScheduleItemKind.HOMEWORK, title = "作业", deadline = millis(2026, 12, 14, 20, 0))
        assertTrue(storage.upsert("", item, 1).isEmpty())
        assertTrue(storage.items("").isEmpty())
        assertEquals(1, storage.upsert("acc", item, now = 5).size)
        assertEquals(5, storage.items("acc").single().updatedAt)
        assertTrue(storage.toggleCompleted("acc", "h1", now = 6).single().isCompleted)
        assertTrue(storage.delete("acc", "h1").isEmpty())
        assertTrue(storage.items("acc").isEmpty())
    }

    @Test
    fun courseIntervalRespectsJiaoSanEarlyAndSchedule() {
        val block = CourseBlock("K", "高数", "张", "教3-101", 2, 3, 4, listOf(1))
        val jiaosan = PeriodScheduleConfig.xatuDefault
        val (start, end) = ScheduleAggregator.courseInterval(block, targetTuesday, jiaosan)
        assertEquals(millis(2026, 12, 15, 10, 10), start)
        assertEquals(millis(2026, 12, 15, 11, 40), end)

        val normalRoom = block.copy(room = "教2-101")
        val (s2, e2) = ScheduleAggregator.courseInterval(normalRoom, targetTuesday, jiaosan)
        assertEquals(millis(2026, 12, 15, 10, 20), s2)
        assertEquals(millis(2026, 12, 15, 12, 0), e2)

        val noEarly = PeriodScheduleConfig.xatuDefault.copy(allowsJiaoSanEarly = false)
        val (s3, _) = ScheduleAggregator.courseInterval(block, targetTuesday, noEarly)
        assertEquals(millis(2026, 12, 15, 10, 20), s3)
    }
}
