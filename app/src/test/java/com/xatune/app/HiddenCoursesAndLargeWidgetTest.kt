package com.xatune.app

import com.google.gson.Gson
import com.xatune.app.data.TimetableParser
import com.xatune.app.model.*
import com.xatune.app.ui.CoursePalette
import com.xatune.app.ui.homeSchedule
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime

class HiddenCoursesAndLargeWidgetTest {
    private fun sampleHtml(): String = """
        var unitCount = 12;
        var actTeachers = [{id:1,name:"张老师"}];
        activity = new TaskActivity("1","张老师","CS101","数据结构(CS101)","1","教1-101","01100");
        index = 0*unitCount+0;
        index = 0*unitCount+1;
        var actTeachers = [{id:2,name:"李老师"}];
        activity = new TaskActivity("2","李老师","ON201","创业基础(ON201)","2","线上教学","01100");
        index = 0*unitCount+2;
        var actTeachers = [{id:3,name:"王老师"}];
        activity = new TaskActivity("3","王老师","PR301","课程设计(PR301)","3","实践环节选课（供选课参考）","01100");
        index = 0*unitCount+3;
    """.trimIndent()

    @Test
    fun parserRetainsRemoteAndPlaceholderFlagsAndDefaultDisplayHidesThem() {
        val parsed = TimetableParser.parse(sampleHtml())
        assertEquals(3, parsed.rawCount)
        assertEquals(4, parsed.courses.size)

        val regular = parsed.courses.filter { !it.isRemote && !it.isPlaceholder }
        val remote = parsed.courses.single { it.isRemote }
        val placeholder = parsed.courses.single { it.isPlaceholder }
        assertEquals(2, regular.size)
        assertEquals("ON201", remote.key)
        assertEquals("PR301", placeholder.key)

        val hiddenBlocks = blocksFor(parsed.courses, 1, hideRemoteCourses = true)
        assertEquals(listOf("CS101"), hiddenBlocks.map { it.key })

        val visibleBlocks = blocksFor(parsed.courses, 1, hideRemoteCourses = false)
        assertEquals(listOf("CS101", "ON201", "PR301"), visibleBlocks.map { it.key })
    }

    @Test
    fun paletteRemindersConflictsAndHomeRespectHiddenCourseRules() {
        val parsed = TimetableParser.parse(sampleHtml())
        val monday = LocalDate.of(2026, 9, 7)
        val table = Timetable(
            account = "20230001",
            semester = Semester("s1", "2026秋"),
            kind = TableKind.STUDENT,
            courses = parsed.courses,
            unitCount = 12,
            monday = monday.toString(),
            fetchedAt = 1_000L,
            includesHiddenCourses = true
        )

        // Regular palette order is unaffected by remote/placeholder courses
        val regularOnly = CoursePalette.regularIndices(table.courses.filter { !it.isRemote && !it.isPlaceholder })
        val withHidden = CoursePalette.regularIndices(table.courses)
        assertEquals(regularOnly, withHidden)
        assertEquals(
            CoursePalette.remoteLight,
            CoursePalette.colorFor(blocksFor(table.courses, 1, false).first { it.isRemote }, withHidden, dark = false)
        )
        assertEquals(
            CoursePalette.placeholderDark,
            CoursePalette.colorFor(blocksFor(table.courses, 1, false).first { it.isPlaceholder }, withHidden, dark = true)
        )

        // Home schedule switches with hideRemoteCourses
        val hiddenHome = homeSchedule(table, true, monday, LocalTime.of(8, 0), hideRemoteCourses = true)
        val shownHome = homeSchedule(table, true, monday, LocalTime.of(8, 0), hideRemoteCourses = false)
        assertEquals(1, hiddenHome.courses.size)
        assertEquals(3, shownHome.courses.size)

        // Class reminders always filter remote and placeholder courses
        val reminders = ReminderPlanner.plan(
            table = table,
            exams = emptyList(),
            options = ReminderSettings(classes = true, classLead = 15, exams = false),
            now = ZonedDateTime.of(monday, LocalTime.of(7, 0), SchoolZone)
        )
        assertEquals(1, reminders.size)
        assertTrue(reminders.single().title.contains("数据结构"))

        // Local edit conflict detection only checks currently visible courses
        val addAtRemoteSlot = TimetableEdit(
            kind = EditKind.ADD,
            added = ManualCourse("自习", "", "图书馆", listOf(1), start = 3, end = 3, firstWeek = 1, lastWeek = 1)
        )
        val edited = editTimetable(table, listOf(addAtRemoteSlot)).table
        assertTrue(timetableConflicts(edited, addAtRemoteSlot, hideRemoteCourses = true).isEmpty())
        assertEquals(listOf("创业基础"), timetableConflicts(edited, addAtRemoteSlot, hideRemoteCourses = false).map { it.name })

        // Legacy timetable JSON without includesHiddenCourses decodes as null
        val legacyJson = """{"account":"20230001","semester":{"id":"s1","name":"2026秋"},"kind":"STUDENT","courses":[],"unitCount":12,"monday":"2026-09-07","fetchedAt":1000}"""
        val decoded = Gson().fromJson(legacyJson, Timetable::class.java)
        assertNull(decoded.includesHiddenCourses)
    }

    @Test
    fun largeCourseWidgetLayoutHandlesUpcomingOverflowAndTomorrowPreview() {
        val monday = LocalDate.of(2026, 9, 7)
        fun lesson(key: String, name: String, day: Int, period: Int) =
            Course(key, name, "", "教1-10$period", day, period, listOf(1))

        // Day 1 has 6 distinct blocks (1 featured + 5 upcoming -> shows 4 + overflow 1)
        val busyTable = Timetable(
            account = "20230001",
            semester = Semester("s1", "2026秋"),
            kind = TableKind.STUDENT,
            courses = listOf(
                lesson("c1", "高数", 1, 1),
                lesson("c2", "英语", 1, 3),
                lesson("c3", "物理", 1, 5),
                lesson("c4", "历史", 1, 7),
                lesson("c5", "体育", 1, 9),
                lesson("c6", "音乐", 1, 11),
                lesson("t1", "明天高数", 2, 1)
            ),
            unitCount = 12,
            monday = monday.toString(),
            fetchedAt = 1000L,
            includesHiddenCourses = true
        )
        val busySnap = widgetSnapshot("20230001", busyTable, monday, hideRemoteCourses = true)
        val busyCard = formatCourseWidget(busySnap, ZonedDateTime.of(monday, LocalTime.of(8, 0), SchoolZone), autoTomorrow = false)
        val busyLarge = buildLargeCourseLayout(busyCard)
        assertEquals("高数", busyCard.featured!!.name)
        assertEquals("下一节", busyCard.largeHeroStatus)
        assertEquals("接下来", busyLarge.primarySection!!.title)
        assertEquals(4, busyLarge.primarySection!!.items.size)
        assertEquals(1, busyLarge.primarySection!!.overflowCount)
        assertNull(busyLarge.secondarySection)

        // When today has 2 remaining (1 featured + 1 upcoming) and tomorrow has 3 courses -> inline tomorrow preview (2 + overflow 1)
        val lightTable = busyTable.copy(
            courses = listOf(
                lesson("c1", "高数", 1, 1),
                lesson("c2", "英语", 1, 3),
                lesson("t1", "明早1", 2, 1),
                lesson("t2", "明早2", 2, 3),
                lesson("t3", "明早3", 2, 5)
            )
        )
        val lightSnap = widgetSnapshot("20230001", lightTable, monday, hideRemoteCourses = true)
        val lightCard = formatCourseWidget(lightSnap, ZonedDateTime.of(monday, LocalTime.of(8, 30), SchoolZone), autoTomorrow = false)
        val lightLarge = buildLargeCourseLayout(lightCard)
        assertEquals("正在上课", lightCard.largeHeroStatus)
        assertEquals(1, lightLarge.primarySection!!.items.size)
        assertEquals("明日预告 · 周二", lightLarge.secondarySection!!.title)
        assertEquals(2, lightLarge.secondarySection!!.items.size)
        assertEquals(1, lightLarge.secondarySection!!.overflowCount)

        // When today is finished (no remaining) and autoTomorrow is off -> shows tomorrow preview directly
        val doneCard = formatCourseWidget(lightSnap, ZonedDateTime.of(monday, LocalTime.of(22, 0), SchoolZone), autoTomorrow = false)
        val doneLarge = buildLargeCourseLayout(doneCard)
        assertNull(doneCard.featured)
        assertEquals("今天的课上完了", doneCard.emptyTitle)
        assertEquals("明日预告 · 周二", doneLarge.primarySection!!.title)
        assertEquals(3, doneLarge.primarySection!!.items.size)
        assertEquals(0, doneLarge.primarySection!!.overflowCount)
    }
}
