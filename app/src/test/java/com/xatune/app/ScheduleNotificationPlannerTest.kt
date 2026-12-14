package com.xatune.app

import com.xatune.app.model.*
import org.junit.Assert.*
import org.junit.Test
import java.time.ZonedDateTime

class ScheduleNotificationPlannerTest {
    private fun at(year: Int, month: Int, day: Int, hour: Int, minute: Int): ZonedDateTime =
        ZonedDateTime.of(year, month, day, hour, minute, 0, 0, SchoolZone)

    @Test
    fun plansDdlLeadAndMorningWith30MinDedupAndWindowFilter() {
        val now = at(2026, 12, 14, 7, 0)
        val items = listOf(
            // DDL today at 11:00 -> lead 120m = 09:00, morning = 09:00 -> gap 0 < 30m -> dedup morning!
            ScheduleItem(
                id = "dedup",
                kind = ScheduleItemKind.HOMEWORK,
                title = "高数作业",
                courseName = "高等数学",
                deadlineMillis = at(2026, 12, 14, 11, 0).toInstant().toEpochMilli()
            ),
            // DDL tomorrow at 23:59 -> morning 09:00 + lead 21:59 -> both scheduled
            ScheduleItem(
                id = "both",
                kind = ScheduleItemKind.ONLINE_STUDY,
                title = "离散任务点",
                courseName = "离散数学",
                remainingTaskCount = 5,
                deadlineMillis = at(2026, 12, 15, 23, 59).toInstant().toEpochMilli()
            ),
            // Completed -> skipped
            ScheduleItem(
                id = "done",
                kind = ScheduleItemKind.HOMEWORK,
                title = "已完成",
                deadlineMillis = at(2026, 12, 15, 20, 0).toInstant().toEpochMilli(),
                isCompleted = true
            ),
            // Beyond 14 days -> skipped
            ScheduleItem(
                id = "far",
                kind = ScheduleItemKind.HOMEWORK,
                title = "很晚的作业",
                deadlineMillis = at(2027, 1, 10, 20, 0).toInstant().toEpochMilli()
            )
        )

        val options = ReminderSettings(
            ddlEnabled = true,
            ddlLead = 120,
            ddlMorning = true,
            ddlMorningMinutes = 540
        )
        val reminders = ScheduleNotificationPlanner.plan(items, options, now = now)
        assertEquals(listOf("ddl-dedup-lead", "ddl-both-morning", "ddl-both-lead"), reminders.map { it.id })
        assertEquals("作业即将截止：高数作业", reminders[0].title)
        assertEquals("schedule:deadlines", reminders[0].page)
        assertTrue(reminders[1].body.contains("剩余 5 个任务点"))
    }

    @Test
    fun plansAllDayAndTimedEventsAndCustomExamsViaExamPlanner() {
        val now = at(2026, 12, 14, 7, 0)
        val items = listOf(
            ScheduleItem(
                id = "allday",
                kind = ScheduleItemKind.EVENT,
                title = "社团开放日",
                startMillis = at(2026, 12, 14, 0, 0).toInstant().toEpochMilli(),
                isAllDay = true,
                location = "大学生活动中心"
            ),
            ScheduleItem(
                id = "meeting",
                kind = ScheduleItemKind.EVENT,
                title = "组会",
                startMillis = at(2026, 12, 14, 14, 0).toInstant().toEpochMilli(),
                location = "教2-301"
            ),
            ScheduleItem(
                id = "cet6",
                kind = ScheduleItemKind.CUSTOM_EXAM,
                title = "英语六级",
                startMillis = at(2026, 12, 19, 15, 0).toInstant().toEpochMilli(),
                endMillis = at(2026, 12, 19, 17, 25).toInstant().toEpochMilli(),
                location = "教1-202",
                seat = "19"
            )
        )

        val options = ReminderSettings(exams = true, eve = true, morning = true, before = true, eventEnabled = true, eventLead = 15)
        val eventReminders = ScheduleNotificationPlanner.plan(items, options, now = now)
        assertEquals(listOf("event-allday-allday", "event-meeting-lead"), eventReminders.map { it.id })
        assertEquals(at(2026, 12, 14, 8, 30).toInstant().toEpochMilli(), eventReminders[0].at)
        assertEquals(at(2026, 12, 14, 13, 45).toInstant().toEpochMilli(), eventReminders[1].at)

        val customExams = items.filter { it.kind == ScheduleItemKind.CUSTOM_EXAM }.mapNotNull { it.toExamRecord() }
        val examReminders = ReminderPlanner.plan(null, customExams, options, now = now)
        assertEquals(
            listOf("schedule-cet6|eve", "schedule-cet6|morning", "schedule-cet6|before"),
            examReminders.map { it.id }
        )
    }
}
