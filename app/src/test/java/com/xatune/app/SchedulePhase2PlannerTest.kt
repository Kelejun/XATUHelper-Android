package com.xatune.app

import com.xatune.app.model.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset

class SchedulePhase2PlannerTest {
    private fun sh(
        year: Int,
        month: Int,
        day: Int,
        hour: Int = 0,
        minute: Int = 0
    ): Long = LocalDateTime.of(year, month, day, hour, minute)
        .atZone(SchoolZone).toInstant().toEpochMilli()

    private fun utc(
        year: Int,
        month: Int,
        day: Int,
        hour: Int = 0,
        minute: Int = 0
    ): Long = LocalDateTime.of(year, month, day, hour, minute)
        .toInstant(ZoneOffset.UTC).toEpochMilli()

    private fun sampleTable(): Timetable = Timetable(
        account = "20230001",
        semester = Semester("s1", "2026秋"),
        kind = TableKind.STUDENT,
        courses = listOf(
            Course("CS101", "计算机网络", "张老师", "教3-201", day = 1, period = 3, weeks = listOf(1)),
            Course("CS101", "计算机网络", "张老师", "教3-201", day = 1, period = 4, weeks = listOf(1))
        ),
        unitCount = 12,
        monday = LocalDate.of(2026, 12, 14).toString(),
        fetchedAt = 1_000L,
        includesHiddenCourses = true
    )

    private fun sampleExams(): List<Exam> = listOf(
        Exam("off-1", "计算机网络", "CS101", "期末考试", "2026-12-15 14:00-16:00", "教3-102", "18", "")
    )

    // ---------------------------------------------------------------
    // 通知排期
    // ---------------------------------------------------------------

    private fun notificationItems(): List<ScheduleItem> = listOf(
        ScheduleItem(
            id = "notify-ddl-1",
            kind = ScheduleItemKind.HOMEWORK,
            title = "操作系统实验",
            courseName = "操作系统",
            deadline = sh(2026, 12, 15, 23, 59),
            location = "学习通"
        ),
        ScheduleItem(
            id = "notify-ddl-done",
            kind = ScheduleItemKind.HOMEWORK,
            title = "已完成作业",
            deadline = sh(2026, 12, 15, 20, 0),
            isCompleted = true
        ),
        ScheduleItem(
            id = "notify-ev-1",
            kind = ScheduleItemKind.EVENT,
            title = "组会",
            startDate = sh(2026, 12, 15, 14, 0),
            endDate = sh(2026, 12, 15, 15, 0),
            location = "工科楼"
        ),
        ScheduleItem(
            id = "notify-ev-2",
            kind = ScheduleItemKind.EVENT,
            title = "校庆日",
            startDate = sh(2026, 12, 16, 0, 0),
            isAllDay = true
        ),
        ScheduleItem(
            id = "notify-study-1",
            kind = ScheduleItemKind.ONLINE_STUDY,
            title = "第 4 章视频学习",
            courseName = "形势与政策",
            deadline = sh(2026, 12, 16, 23, 59),
            remainingTaskCount = 7
        )
    )

    @Test
    fun notificationPlannerPortsAllBranches() {
        val now = sh(2026, 12, 14, 10, 0)
        val reminders = ScheduleNotificationPlanner.plan(
            items = notificationItems(),
            includeDDLs = true,
            ddlLeadMinutes = 120,
            includeDDLMorning = true,
            ddlMorningMinutes = 9 * 60,
            includeEvents = true,
            eventLeadMinutes = 15,
            now = now
        )

        val ddlLead = reminders.single { it.id == "ddl-notify-ddl-1-lead" }
        assertEquals(sh(2026, 12, 15, 21, 59), ddlLead.fireAt)
        assertEquals("作业即将截止：操作系统实验", ddlLead.title)
        assertEquals("操作系统 · 2 小时后截止 · 学习通", ddlLead.body)
        assertTrue(ddlLead.timeSensitive)

        val ddlMorning = reminders.single { it.id == "ddl-notify-ddl-1-morning" }
        assertEquals(sh(2026, 12, 15, 9, 0), ddlMorning.fireAt)
        assertEquals("今日截止：操作系统实验", ddlMorning.title)
        assertEquals("操作系统 · 23:59 截止", ddlMorning.body)
        assertFalse(ddlMorning.timeSensitive)

        assertFalse(reminders.any { it.id.contains("notify-ddl-done") })
        assertTrue(reminders.any { it.id.contains("notify-study-1-morning") })

        val eventLead = reminders.single { it.id == "event-notify-ev-1-lead" }
        assertEquals(sh(2026, 12, 15, 13, 45), eventLead.fireAt)
        assertEquals("即将开始：组会", eventLead.title)
        assertEquals("14:00 开始 · 工科楼", eventLead.body)
        assertTrue(eventLead.timeSensitive)

        val eventAllDay = reminders.single { it.id == "event-notify-ev-2-allday" }
        assertEquals(sh(2026, 12, 16, 8, 30), eventAllDay.fireAt)
        assertEquals("今日日程：校庆日", eventAllDay.title)
        assertEquals("全天日程", eventAllDay.body)
        assertFalse(eventAllDay.timeSensitive)

        val studyLead = reminders.single { it.id == "ddl-notify-study-1-lead" }
        assertEquals(sh(2026, 12, 16, 21, 59), studyLead.fireAt)
        assertEquals("线上课即将截止：第 4 章视频学习", studyLead.title)
        assertEquals("形势与政策 · 2 小时后截止 · 剩余 7 个任务点", studyLead.body)
        assertTrue(studyLead.timeSensitive)

        val studyMorning = reminders.single { it.id == "ddl-notify-study-1-morning" }
        assertEquals(sh(2026, 12, 16, 9, 0), studyMorning.fireAt)
        assertEquals("形势与政策 · 23:59 截止 · 剩余 7 个任务点", studyMorning.body)

        // 按 fireAt 再按 id 排序
        val sorted = reminders.sortedWith(compareBy<PlannedScheduleReminder>({ it.fireAt }, { it.id }))
        assertEquals(sorted, reminders)
    }

    @Test
    fun notificationLeadTextAndTimeSensitiveVariants() {
        val now = sh(2026, 12, 14, 10, 0)
        val item = ScheduleItem(
            id = "hw-text",
            kind = ScheduleItemKind.HOMEWORK,
            title = "作业",
            deadline = sh(2026, 12, 14, 14, 0)
        )

        fun bodyFor(lead: Int): String = ScheduleNotificationPlanner.plan(
            items = listOf(item),
            includeDDLs = true,
            ddlLeadMinutes = lead,
            includeDDLMorning = false,
            ddlMorningMinutes = 0,
            includeEvents = false,
            eventLeadMinutes = 0,
            now = now
        ).single().body

        assertEquals("2 小时后截止", bodyFor(120))
        assertEquals("1 小时后截止", bodyFor(60))
        assertEquals("90 分钟后截止", bodyFor(90))
        assertEquals("30 分钟后截止", bodyFor(30))
        assertEquals("已到截止时间", bodyFor(0))

        val lead0 = ScheduleNotificationPlanner.plan(
            items = listOf(item),
            includeDDLs = true,
            ddlLeadMinutes = 0,
            includeDDLMorning = false,
            ddlMorningMinutes = 0,
            includeEvents = false,
            eventLeadMinutes = 0,
            now = now
        ).single()
        assertEquals(sh(2026, 12, 14, 14, 0), lead0.fireAt)
        assertEquals("作业即将截止：作业", lead0.title)
        assertTrue(lead0.timeSensitive)

        val lead121 = ScheduleNotificationPlanner.plan(
            items = listOf(item),
            includeDDLs = true,
            ddlLeadMinutes = 121,
            includeDDLMorning = false,
            ddlMorningMinutes = 0,
            includeEvents = false,
            eventLeadMinutes = 0,
            now = now
        ).single()
        assertEquals("121 分钟后截止", lead121.body)
        assertFalse(lead121.timeSensitive)
    }

    @Test
    fun notificationMorningSuppressedWhenCloseToLead() {
        val now = sh(2026, 12, 14, 8, 0)
        val close = ScheduleItem(
            id = "close",
            kind = ScheduleItemKind.HOMEWORK,
            title = "临近",
            deadline = sh(2026, 12, 15, 9, 20)
        )
        val closeReminders = ScheduleNotificationPlanner.plan(
            items = listOf(close),
            includeDDLs = true,
            ddlLeadMinutes = 30,
            includeDDLMorning = true,
            ddlMorningMinutes = 9 * 60,
            includeEvents = false,
            eventLeadMinutes = 0,
            now = now
        )
        assertTrue(closeReminders.any { it.id == "ddl-close-lead" && it.fireAt == sh(2026, 12, 15, 8, 50) })
        assertFalse(closeReminders.any { it.id == "ddl-close-morning" })

        // 相差恰好 30 分钟不视为重复，两条都保留
        val boundary = ScheduleItem(
            id = "boundary",
            kind = ScheduleItemKind.HOMEWORK,
            title = "边界",
            deadline = sh(2026, 12, 15, 9, 30)
        )
        val boundaryReminders = ScheduleNotificationPlanner.plan(
            items = listOf(boundary),
            includeDDLs = true,
            ddlLeadMinutes = 60,
            includeDDLMorning = true,
            ddlMorningMinutes = 9 * 60,
            includeEvents = false,
            eventLeadMinutes = 0,
            now = now
        )
        assertTrue(boundaryReminders.any { it.id == "ddl-boundary-lead" && it.fireAt == sh(2026, 12, 15, 8, 30) })
        assertTrue(boundaryReminders.any { it.id == "ddl-boundary-morning" && it.fireAt == sh(2026, 12, 15, 9, 0) })

        // 早晨提醒不晚于截止时间，否则不生成
        val beforeMorning = ScheduleItem(
            id = "early-ddl",
            kind = ScheduleItemKind.HOMEWORK,
            title = "清晨截止",
            deadline = sh(2026, 12, 15, 8, 0)
        )
        val earlyReminders = ScheduleNotificationPlanner.plan(
            items = listOf(beforeMorning),
            includeDDLs = true,
            ddlLeadMinutes = 30,
            includeDDLMorning = true,
            ddlMorningMinutes = 9 * 60,
            includeEvents = false,
            eventLeadMinutes = 0,
            now = now
        )
        assertFalse(earlyReminders.any { it.id == "ddl-early-ddl-morning" })
        assertEquals(sh(2026, 12, 15, 7, 30), earlyReminders.single().fireAt)
    }

    @Test
    fun notificationHorizonAndToggles() {
        val now = sh(2026, 12, 14, 10, 0)
        val farEvent = ScheduleItem(
            id = "far",
            kind = ScheduleItemKind.EVENT,
            title = "远期",
            startDate = sh(2026, 12, 28, 10, 20)
        )
        assertTrue(
            ScheduleNotificationPlanner.plan(
                items = listOf(farEvent),
                includeDDLs = true,
                ddlLeadMinutes = 30,
                includeDDLMorning = false,
                ddlMorningMinutes = 0,
                includeEvents = true,
                eventLeadMinutes = 15,
                now = now
            ).isEmpty()
        )

        val edgeEvent = ScheduleItem(
            id = "edge",
            kind = ScheduleItemKind.EVENT,
            title = "边界",
            startDate = sh(2026, 12, 28, 10, 0)
        )
        val edge = ScheduleNotificationPlanner.plan(
            items = listOf(edgeEvent),
            includeDDLs = true,
            ddlLeadMinutes = 30,
            includeDDLMorning = false,
            ddlMorningMinutes = 0,
            includeEvents = true,
            eventLeadMinutes = 0,
            now = now
        ).single()
        assertEquals(sh(2026, 12, 28, 10, 0), edge.fireAt)
        assertEquals("日程开始：边界", edge.title)
        assertTrue(edge.timeSensitive)

        val farDdl = ScheduleItem(
            id = "far-ddl",
            kind = ScheduleItemKind.HOMEWORK,
            title = "远期作业",
            deadline = sh(2026, 12, 29, 10, 0)
        )
        assertTrue(
            ScheduleNotificationPlanner.plan(
                items = listOf(farDdl),
                includeDDLs = true,
                ddlLeadMinutes = 30,
                includeDDLMorning = true,
                ddlMorningMinutes = 540,
                includeEvents = true,
                eventLeadMinutes = 15,
                now = now
            ).isEmpty()
        )

        val items = notificationItems()
        val ddlOnly = ScheduleNotificationPlanner.plan(
            items = items,
            includeDDLs = true,
            ddlLeadMinutes = 120,
            includeDDLMorning = true,
            ddlMorningMinutes = 540,
            includeEvents = false,
            eventLeadMinutes = 15,
            now = now
        )
        assertTrue(ddlOnly.all { it.id.startsWith("ddl-") })

        val eventsOnly = ScheduleNotificationPlanner.plan(
            items = items,
            includeDDLs = false,
            ddlLeadMinutes = 120,
            includeDDLMorning = true,
            ddlMorningMinutes = 540,
            includeEvents = true,
            eventLeadMinutes = 15,
            now = now
        )
        assertTrue(eventsOnly.all { it.id.startsWith("event-") })

        assertTrue(
            ScheduleNotificationPlanner.plan(
                items = items,
                includeDDLs = false,
                ddlLeadMinutes = 120,
                includeDDLMorning = true,
                ddlMorningMinutes = 540,
                includeEvents = false,
                eventLeadMinutes = 15,
                now = now
            ).isEmpty()
        )

        val allDayWithDetail = ScheduleItem(
            id = "all-detail",
            kind = ScheduleItemKind.EVENT,
            title = "开放日",
            startDate = sh(2026, 12, 16, 13, 0),
            isAllDay = true,
            location = "体育馆",
            note = "带水"
        )
        val allDay = ScheduleNotificationPlanner.plan(
            items = listOf(allDayWithDetail),
            includeDDLs = true,
            ddlLeadMinutes = 30,
            includeDDLMorning = false,
            ddlMorningMinutes = 0,
            includeEvents = true,
            eventLeadMinutes = 16,
            now = now
        ).single()
        assertEquals(sh(2026, 12, 16, 8, 30), allDay.fireAt)
        assertEquals("体育馆 · 带水", allDay.body)
        assertFalse(allDay.timeSensitive)

        val lateLeadEvent = ScheduleItem(
            id = "late-lead",
            kind = ScheduleItemKind.EVENT,
            title = "晚会",
            startDate = sh(2026, 12, 15, 20, 0)
        )
        val late = ScheduleNotificationPlanner.plan(
            items = listOf(lateLeadEvent),
            includeDDLs = true,
            ddlLeadMinutes = 30,
            includeDDLMorning = false,
            ddlMorningMinutes = 0,
            includeEvents = true,
            eventLeadMinutes = 16,
            now = now
        ).single()
        assertEquals(sh(2026, 12, 15, 19, 44), late.fireAt)
        assertEquals("即将开始：晚会", late.title)
        assertEquals("20:00 开始", late.body)
        assertFalse(late.timeSensitive)
    }

    // ---------------------------------------------------------------
    // 系统日历映射
    // ---------------------------------------------------------------

    @Test
    fun calendarScheduleEventsMapsEventAndDdlBranches() {
        val items = listOf(
            ScheduleItem(
                id = "ev-1",
                kind = ScheduleItemKind.EVENT,
                title = " 项目评审 ",
                startDate = sh(2026, 12, 15, 14, 0),
                endDate = sh(2026, 12, 15, 15, 30),
                location = " 教2-102 "
            ),
            ScheduleItem(
                id = "ev-no-end",
                kind = ScheduleItemKind.EVENT,
                title = "无结束",
                startDate = sh(2026, 12, 15, 16, 0)
            ),
            ScheduleItem(
                id = "ev-zero",
                kind = ScheduleItemKind.EVENT,
                title = "零时长",
                startDate = sh(2026, 12, 15, 17, 0),
                endDate = sh(2026, 12, 15, 17, 0)
            ),
            ScheduleItem(
                id = "ev-all",
                kind = ScheduleItemKind.EVENT,
                title = "校园开放日",
                startDate = sh(2026, 12, 16, 13, 0),
                endDate = sh(2026, 12, 16, 23, 0),
                isAllDay = true,
                note = "全天备注"
            ),
            ScheduleItem(
                id = "ev-multi",
                kind = ScheduleItemKind.EVENT,
                title = "校运会",
                startDate = sh(2026, 12, 16, 0, 0),
                endDate = sh(2026, 12, 18, 0, 0),
                isAllDay = true
            ),
            ScheduleItem(id = "ev-blank", kind = ScheduleItemKind.EVENT, title = "  "),
            ScheduleItem(id = "ev-no-start", kind = ScheduleItemKind.EVENT, title = "无开始"),
            ScheduleItem(
                id = "hw-1",
                kind = ScheduleItemKind.HOMEWORK,
                title = "算法作业",
                courseName = "算法设计与分析",
                deadline = sh(2026, 12, 16, 23, 59),
                location = "学习通"
            ),
            ScheduleItem(
                id = "hw-done",
                kind = ScheduleItemKind.HOMEWORK,
                title = "已完成作业",
                deadline = sh(2026, 12, 16, 20, 0),
                isCompleted = true
            ),
            ScheduleItem(
                id = "study-1",
                kind = ScheduleItemKind.ONLINE_STUDY,
                title = "网课",
                deadline = sh(2026, 12, 17, 20, 0),
                remainingTaskCount = 5,
                note = "看完视频"
            ),
            ScheduleItem(
                id = "oexam-1",
                kind = ScheduleItemKind.ONLINE_EXAM,
                title = "随堂测",
                courseName = "数据库",
                startDate = sh(2026, 12, 17, 10, 0),
                deadline = sh(2026, 12, 17, 11, 30),
                durationMinutes = 45
            ),
            ScheduleItem(
                id = "oexam-2",
                kind = ScheduleItemKind.ONLINE_EXAM,
                title = "无开放时间",
                startDate = sh(2026, 12, 17, 12, 0),
                deadline = sh(2026, 12, 17, 11, 0)
            ),
            ScheduleItem(
                id = "cex-1",
                kind = ScheduleItemKind.CUSTOM_EXAM,
                title = "大学英语六级",
                startDate = sh(2026, 12, 19, 15, 0),
                endDate = sh(2026, 12, 19, 17, 25)
            )
        )

        val events = ScheduleCalendarPlanner.planScheduleEvents(items)
        val byTitle = events.associateBy { it.title }

        val ev = byTitle.getValue("项目评审")
        assertEquals("教2-102", ev.location)
        assertEquals(sh(2026, 12, 15, 14, 0), ev.startMillis)
        assertEquals(sh(2026, 12, 15, 15, 30), ev.endMillis)
        assertFalse(ev.isAllDay)
        assertEquals("", ev.notes)

        val noEnd = byTitle.getValue("无结束")
        assertEquals(sh(2026, 12, 15, 17, 0), noEnd.endMillis)
        assertNull(noEnd.location)

        val zero = byTitle.getValue("零时长")
        assertEquals(sh(2026, 12, 15, 17, 30), zero.endMillis)

        val allDay = byTitle.getValue("校园开放日")
        assertTrue(allDay.isAllDay)
        assertEquals(utc(2026, 12, 16), allDay.startMillis)
        assertEquals(utc(2026, 12, 17), allDay.endMillis)
        assertEquals("全天备注", allDay.notes)

        val multiDay = byTitle.getValue("校运会")
        assertTrue(multiDay.isAllDay)
        assertEquals(utc(2026, 12, 16), multiDay.startMillis)
        assertEquals(utc(2026, 12, 19), multiDay.endMillis)

        val hw = byTitle.getValue("作业截止：算法作业")
        assertEquals(sh(2026, 12, 16, 23, 29), hw.startMillis)
        assertEquals(sh(2026, 12, 16, 23, 59), hw.endMillis)
        assertEquals("学习通", hw.location)
        assertEquals("课程：算法设计与分析", hw.notes)
        assertFalse(hw.isAllDay)

        val study = byTitle.getValue("线上课截止：网课")
        assertEquals(sh(2026, 12, 17, 19, 30), study.startMillis)
        assertEquals(sh(2026, 12, 17, 20, 0), study.endMillis)
        assertEquals("剩余 5 个任务点\n看完视频", study.notes)

        val onlineExam = byTitle.getValue("线上考：随堂测")
        assertEquals(sh(2026, 12, 17, 10, 0), onlineExam.startMillis)
        assertEquals(sh(2026, 12, 17, 11, 30), onlineExam.endMillis)
        assertEquals("课程：数据库\n限时 45 分钟", onlineExam.notes)

        val onlineExamFallback = byTitle.getValue("线上考截止：无开放时间")
        assertEquals(sh(2026, 12, 17, 10, 30), onlineExamFallback.startMillis)
        assertEquals(sh(2026, 12, 17, 11, 0), onlineExamFallback.endMillis)

        assertFalse(events.any { it.title.contains("已完成") })
        assertFalse(events.any { it.title.contains("大学英语六级") })
        assertFalse(events.any { it.title.contains("无开始") })
        assertFalse(events.any { it.title.isBlank() })

        // 9 个有效事件：3 个时段日程 + 2 个全天 + 4 个 DDL 类（其中 2 个线上考）= 9
        assertEquals(9, events.size)
        assertEquals(
            events.sortedWith(compareBy<PlannedCalendarEvent>({ it.startMillis }, { it.endMillis }, { it.title }, { it.syncKey })),
            events
        )

        // 跳过已由考试槽位处理的线上考试
        val skipped = ScheduleCalendarPlanner.planScheduleEvents(items, skipOnlineExamsHandledAsExams = true)
        assertFalse(skipped.any { it.title.startsWith("线上考") })
        assertEquals(7, skipped.size)
    }

    @Test
    fun calendarScheduleEventsResolveDeadlineFromAnchorAndRemainingSeconds() {
        val item = ScheduleItem(
            id = "study-anchor",
            kind = ScheduleItemKind.ONLINE_STUDY,
            title = "推算截止",
            deadline = null,
            deadlineAnchor = sh(2026, 12, 15, 10, 0),
            remainingSecondsAtSync = 3600L,
            remainingTaskCount = 2
        )
        val events = ScheduleCalendarPlanner.planScheduleEvents(listOf(item))
        val event = events.single()
        assertEquals("线上课截止：推算截止", event.title)
        assertEquals(sh(2026, 12, 15, 10, 30), event.startMillis)
        assertEquals(sh(2026, 12, 15, 11, 0), event.endMillis)
        assertEquals("剩余 2 个任务点", event.notes)

        // 没有可解析截止时间的 DDL 条目被跳过
        val noDeadline = ScheduleItem(
            id = "no-deadline",
            kind = ScheduleItemKind.HOMEWORK,
            title = "无截止"
        )
        assertTrue(ScheduleCalendarPlanner.planScheduleEvents(listOf(noDeadline)).isEmpty())
    }

    @Test
    fun syncKeysAreDeterministicDistinctAndCollisionSuffixed() {
        val event = ScheduleItem(
            id = "same-id",
            kind = ScheduleItemKind.EVENT,
            title = "日程A",
            startDate = sh(2026, 12, 15, 10, 0)
        )
        val hw = ScheduleItem(
            id = "same-id",
            kind = ScheduleItemKind.HOMEWORK,
            title = "作业A",
            deadline = sh(2026, 12, 15, 12, 0)
        )
        val eventKey = ScheduleCalendarPlanner.syncKeyForItem(event)
        val hwKey = ScheduleCalendarPlanner.syncKeyForItem(hw)
        assertTrue(Regex("[0-9a-f]{16}").matches(eventKey))
        assertTrue(Regex("[0-9a-f]{16}").matches(hwKey))
        assertEquals(eventKey, ScheduleCalendarPlanner.syncKeyForEvent("same-id"))
        assertEquals(hwKey, ScheduleCalendarPlanner.syncKeyForDDL("same-id"))
        assertNotEquals(eventKey, hwKey)
        assertEquals(eventKey, ScheduleCalendarPlanner.planScheduleEvents(listOf(event)).single().syncKey)
        assertEquals(hwKey, ScheduleCalendarPlanner.planScheduleEvents(listOf(hw)).single().syncKey)

        // 同一 id 的重复条目在计划内去重：第二个条目加 #2 后缀生成不同 key
        val duplicate = event.copy(title = "日程B")
        val keys = ScheduleCalendarPlanner.planScheduleEvents(listOf(event, duplicate)).map { it.syncKey }
        assertEquals(2, keys.distinct().size)
        assertEquals(eventKey, keys.first())
    }

    @Test
    fun customExamRecordsFollowIncludeOnlineExamsAndCompletion() {
        val custom = ScheduleItem(
            id = "cex-1",
            kind = ScheduleItemKind.CUSTOM_EXAM,
            title = "大学英语六级",
            startDate = sh(2026, 12, 19, 15, 0),
            endDate = sh(2026, 12, 19, 17, 25),
            seat = "18"
        )
        val online = ScheduleItem(
            id = "on-1",
            kind = ScheduleItemKind.ONLINE_EXAM,
            title = "线上测验",
            deadline = sh(2026, 12, 18, 20, 0)
        )
        val onlineDone = online.copy(id = "on-done", title = "已完成线上测验", isCompleted = true)
        val hw = ScheduleItem(
            id = "hw-1",
            kind = ScheduleItemKind.HOMEWORK,
            title = "作业",
            deadline = sh(2026, 12, 18, 20, 0)
        )

        val withoutOnline = ScheduleCalendarPlanner.customExamRecords(listOf(custom, online, onlineDone, hw), includeOnlineExams = false)
        assertEquals(1, withoutOnline.size)
        assertEquals("schedule-cex-1", withoutOnline.single().id)

        val withOnline = ScheduleCalendarPlanner.customExamRecords(listOf(custom, online, onlineDone, hw), includeOnlineExams = true)
        assertEquals(setOf("schedule-cex-1", "schedule-on-1"), withOnline.map { it.id }.toSet())
    }

    @Test
    fun combinedPlanMergesScheduleEventsIntoSingleCalendar() {
        val items = listOf(
            ScheduleItem(
                id = "ev-1",
                kind = ScheduleItemKind.EVENT,
                title = "项目评审",
                startDate = sh(2026, 12, 15, 14, 0),
                endDate = sh(2026, 12, 15, 15, 30),
                location = "教2-102"
            ),
            ScheduleItem(
                id = "cex-1",
                kind = ScheduleItemKind.CUSTOM_EXAM,
                title = "大学英语六级",
                startDate = sh(2026, 12, 19, 15, 0),
                endDate = sh(2026, 12, 19, 17, 25)
            ),
            ScheduleItem(
                id = "hw-1",
                kind = ScheduleItemKind.HOMEWORK,
                title = "算法作业",
                deadline = sh(2026, 12, 16, 23, 59)
            )
        )
        val anchor = LocalDate.of(2026, 12, 14)
        val plan = ScheduleCalendarPlanner.makePlan(
            table = sampleTable(),
            exams = sampleExams(),
            items = items,
            layout = CalendarSyncLayout.COMBINED,
            includeCourses = true,
            includeExams = true,
            includeScheduleItems = true,
            includeOnlineExams = false,
            manageScheduleSlot = true,
            examAnchor = anchor
        )

        assertNull(plan.scheduleBucket)
        assertTrue(plan.obsoleteScheduleSlot)
        assertEquals(listOf(CalendarSyncBucketPlan::class.java), plan.basePlan.activeBuckets.map { it::class.java }.distinct())
        assertEquals(1, plan.basePlan.activeBuckets.size)
        val bucket = plan.basePlan.activeBuckets.single()
        assertEquals(CalendarSyncSlot.COMBINED, bucket.slot)
        assertEquals(listOf(CalendarSyncSlot.COURSES, CalendarSyncSlot.EXAMS), plan.basePlan.obsoleteSlots)
        val titles = bucket.events.map { it.title }
        // 1 个课程块（1 周，3-4 节合并）+ 官方考试 + 自定义考试 + 日程 + DDL
        assertTrue(titles.contains("计算机网络"))
        assertTrue(titles.contains("考试：计算机网络"))
        assertTrue(titles.contains("考试：大学英语六级"))
        assertTrue(titles.contains("项目评审"))
        assertTrue(titles.contains("作业截止：算法作业"))
        assertEquals(5, bucket.events.size)

        val noManage = ScheduleCalendarPlanner.makePlan(
            table = sampleTable(),
            exams = sampleExams(),
            items = items,
            layout = CalendarSyncLayout.COMBINED,
            includeCourses = true,
            includeExams = true,
            includeScheduleItems = true,
            manageScheduleSlot = false,
            examAnchor = anchor
        )
        assertFalse(noManage.obsoleteScheduleSlot)

        // 合并模式关闭日程同步时不包含日程/DDL 事件
        val noSchedule = ScheduleCalendarPlanner.makePlan(
            table = sampleTable(),
            exams = sampleExams(),
            items = items,
            layout = CalendarSyncLayout.COMBINED,
            includeCourses = true,
            includeExams = true,
            includeScheduleItems = false,
            examAnchor = anchor
        )
        val noScheduleTitles = noSchedule.basePlan.activeBuckets.single().events.map { it.title }
        assertFalse(noScheduleTitles.contains("项目评审"))
        assertFalse(noScheduleTitles.contains("作业截止：算法作业"))
        assertTrue(noScheduleTitles.contains("考试：大学英语六级"))
        assertEquals(3, noSchedule.basePlan.activeBuckets.single().events.size)

        // 全部关闭时所有槽位待清理
        val empty = ScheduleCalendarPlanner.makePlan(
            table = null,
            exams = emptyList(),
            items = emptyList(),
            layout = CalendarSyncLayout.COMBINED,
            includeCourses = false,
            includeExams = false,
            includeScheduleItems = false,
            manageScheduleSlot = true,
            examAnchor = anchor
        )
        assertTrue(empty.basePlan.activeBuckets.isEmpty())
        assertEquals(CalendarSyncSlot.entries.toList(), empty.basePlan.obsoleteSlots)
        assertTrue(empty.obsoleteScheduleSlot)
        assertTrue(empty.hasChanges)
    }

    @Test
    fun separatePlanAddsScheduleSlotAndCustomExamsToExamBucket() {
        val items = listOf(
            ScheduleItem(
                id = "ev-1",
                kind = ScheduleItemKind.EVENT,
                title = "项目评审",
                startDate = sh(2026, 12, 15, 14, 0),
                endDate = sh(2026, 12, 15, 15, 30),
                location = "教2-102"
            ),
            ScheduleItem(
                id = "hw-1",
                kind = ScheduleItemKind.HOMEWORK,
                title = "算法作业",
                courseName = "算法设计与分析",
                deadline = sh(2026, 12, 16, 23, 59),
                location = "学习通"
            ),
            ScheduleItem(
                id = "hw-done",
                kind = ScheduleItemKind.HOMEWORK,
                title = "已完成作业",
                deadline = sh(2026, 12, 16, 20, 0),
                isCompleted = true
            ),
            ScheduleItem(
                id = "cex-1",
                kind = ScheduleItemKind.CUSTOM_EXAM,
                title = "大学英语六级",
                startDate = sh(2026, 12, 19, 15, 0),
                endDate = sh(2026, 12, 19, 17, 25),
                location = "教3-201",
                seat = "18"
            ),
            ScheduleItem(
                id = "on-1",
                kind = ScheduleItemKind.ONLINE_EXAM,
                title = "线上测验",
                courseName = "数据库",
                deadline = sh(2026, 12, 18, 20, 0)
            )
        )
        val anchor = LocalDate.of(2026, 12, 14)

        val plan = ScheduleCalendarPlanner.makePlan(
            table = sampleTable(),
            exams = sampleExams(),
            items = items,
            layout = CalendarSyncLayout.SEPARATE,
            includeCourses = true,
            includeExams = true,
            includeScheduleItems = true,
            includeOnlineExams = false,
            manageScheduleSlot = true,
            examAnchor = anchor
        )

        assertEquals(listOf(CalendarSyncSlot.COURSES, CalendarSyncSlot.EXAMS), plan.basePlan.activeBuckets.map { it.slot })
        assertEquals(listOf(CalendarSyncSlot.COMBINED), plan.basePlan.obsoleteSlots)
        assertFalse(plan.obsoleteScheduleSlot)

        val examBucket = plan.basePlan.activeBuckets.first { it.slot == CalendarSyncSlot.EXAMS }
        // 官方考试 1 + 自定义考试 1；includeOnlineExams=false 时线上考试不进考试槽位
        assertEquals(2, examBucket.events.size)
        assertTrue(examBucket.events.any { it.title == "大学英语六级" && it.category == CalendarEventCategory.EXAM })
        assertFalse(examBucket.events.any { it.title == "线上测验" })
        assertEquals(CalendarSyncSlot.EXAMS, examBucket.slot)

        val scheduleBucket = plan.scheduleBucket
        assertNotNull(scheduleBucket)
        assertEquals(ScheduleCalendarSlot.SCHEDULE, scheduleBucket!!.slot)
        assertEquals("XATune 日程", scheduleBucket.slot.calendarTitle)
        assertEquals("xatune_schedule", scheduleBucket.slot.internalName)
        assertEquals(0xFF0D9488.toInt(), scheduleBucket.slot.colorArgb)
        assertEquals(3, scheduleBucket.events.size) // ev-1 + hw-1 + on-1（未跳过时线上考试进日程槽位）
        assertTrue(scheduleBucket.events.any { it.title == "作业截止：算法作业" })
        assertTrue(scheduleBucket.events.any { it.title == "线上考截止：线上测验" })
        assertFalse(scheduleBucket.events.any { it.title.contains("已完成") })
        assertFalse(scheduleBucket.events.any { it.title.contains("大学英语六级") })

        // includeOnlineExams=true 且开启考试同步：线上考试进考试槽位，日程槽位跳过它
        val withOnline = ScheduleCalendarPlanner.makePlan(
            table = sampleTable(),
            exams = sampleExams(),
            items = items,
            layout = CalendarSyncLayout.SEPARATE,
            includeCourses = true,
            includeExams = true,
            includeScheduleItems = true,
            includeOnlineExams = true,
            manageScheduleSlot = true,
            examAnchor = anchor
        )
        val withOnlineExamBucket = withOnline.basePlan.activeBuckets.first { it.slot == CalendarSyncSlot.EXAMS }
        // 官方 1 + 自定义 1 + 线上 1
        assertEquals(3, withOnlineExamBucket.events.size)
        assertTrue(withOnlineExamBucket.events.any { it.title == "线上测验" })
        val withOnlineScheduleBucket = withOnline.scheduleBucket!!
        assertEquals(2, withOnlineScheduleBucket.events.size)
        assertFalse(withOnlineScheduleBucket.events.any { it.title.contains("线上考") })

        // 分开模式关闭日程同步：保留既有槽位，日程槽位待清理
        val noSchedule = ScheduleCalendarPlanner.makePlan(
            table = sampleTable(),
            exams = sampleExams(),
            items = items,
            layout = CalendarSyncLayout.SEPARATE,
            includeCourses = true,
            includeExams = true,
            includeScheduleItems = false,
            manageScheduleSlot = true,
            examAnchor = anchor
        )
        assertNull(noSchedule.scheduleBucket)
        assertTrue(noSchedule.obsoleteScheduleSlot)
        assertEquals(2, noSchedule.basePlan.activeBuckets.size)

        // 关闭日程同步但未启用日程槽位管理：不清理
        val noScheduleUnmanaged = ScheduleCalendarPlanner.makePlan(
            table = sampleTable(),
            exams = sampleExams(),
            items = items,
            layout = CalendarSyncLayout.SEPARATE,
            includeCourses = true,
            includeExams = true,
            includeScheduleItems = false,
            manageScheduleSlot = false,
            examAnchor = anchor
        )
        assertFalse(noScheduleUnmanaged.obsoleteScheduleSlot)

        // 研究生/独立版场景：官方考试为空、仅保留考试槽位（含 customExam）
        val graduate = ScheduleCalendarPlanner.makePlan(
            table = null,
            exams = emptyList(),
            items = items,
            layout = CalendarSyncLayout.SEPARATE,
            includeCourses = false,
            includeExams = true,
            includeScheduleItems = true,
            includeOnlineExams = false,
            manageScheduleSlot = true,
            examAnchor = anchor
        )
        assertEquals(listOf(CalendarSyncSlot.EXAMS), graduate.basePlan.activeBuckets.map { it.slot })
        assertEquals(listOf(CalendarSyncSlot.COMBINED, CalendarSyncSlot.COURSES), graduate.basePlan.obsoleteSlots)
        val gradExamEvents = graduate.basePlan.activeBuckets.single().events
        assertTrue(gradExamEvents.any { it.title == "大学英语六级" })
        assertNotNull(graduate.scheduleBucket)

        // 独立版 coursesOnly=true 时 includeExams=false：不建考试槽位，线上考试回落到日程槽位
        val standalone = ScheduleCalendarPlanner.makePlan(
            table = sampleTable(),
            exams = emptyList(),
            items = items,
            layout = CalendarSyncLayout.COMBINED,
            includeCourses = true,
            includeExams = false,
            includeScheduleItems = true,
            includeOnlineExams = true,
            manageScheduleSlot = true,
            examAnchor = anchor
        )
        assertTrue(standalone.basePlan.activeBuckets.single().events.any { it.title == "线上考截止：线上测验" })
        assertTrue(standalone.basePlan.activeBuckets.single().events.any { it.title == "大学英语六级" }.not())
    }

    @Test
    fun scheduleEventsWorkWithExistingCalendarDiff() {
        val items = listOf(
            ScheduleItem(
                id = "ev-diff",
                kind = ScheduleItemKind.EVENT,
                title = "全天活动",
                startDate = sh(2026, 12, 16, 0, 0),
                isAllDay = true
            ),
            ScheduleItem(
                id = "hw-diff",
                kind = ScheduleItemKind.HOMEWORK,
                title = "作业",
                deadline = sh(2026, 12, 16, 23, 59)
            )
        )
        val planned = ScheduleCalendarPlanner.planScheduleEvents(items)
        val existing = planned.mapIndexed { index, event ->
            ExistingCalendarEvent(
                eventId = index.toLong() + 1,
                syncKey = event.syncKey,
                title = event.title,
                location = event.location,
                notes = event.notes,
                startMillis = event.startMillis,
                endMillis = event.endMillis,
                isAllDay = event.isAllDay
            )
        }
        val diff = CalendarSyncPlanner.diff(existing, planned)
        assertFalse(diff.hasChanges)
        assertEquals(2, diff.unchangedCount)
    }
}
