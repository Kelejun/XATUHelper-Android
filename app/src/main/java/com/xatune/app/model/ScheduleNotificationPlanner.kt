package com.xatune.app.model

import java.time.Instant
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.max

/** 本地通知排期结果（纯数据，便于测试，不依赖 Android 通知框架）。 */
data class PlannedScheduleReminder(
    val id: String,
    val fireAt: Long,
    val title: String,
    val body: String,
    val timeSensitive: Boolean
)

/**
 * 日程与 DDL 本地通知排期规划器，逐分支移植自 iOS ScheduleNotificationPlanner。
 * 所有时间均为 epoch millis，日期/时间文本按 Asia/Shanghai（SchoolZone）计算。
 */
object ScheduleNotificationPlanner {
    const val DAYS_AHEAD = 14

    private const val MINUTE_MS = 60_000L
    private const val DEDUPE_WINDOW_MS = 30 * MINUTE_MS
    private const val ALL_DAY_REMINDER_MINUTES = 8 * 60 + 30
    private val hmFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

    fun plan(
        items: List<ScheduleItem>,
        includeDDLs: Boolean,
        ddlLeadMinutes: Int,
        includeDDLMorning: Boolean,
        ddlMorningMinutes: Int,
        includeEvents: Boolean,
        eventLeadMinutes: Int,
        now: Long
    ): List<PlannedScheduleReminder> {
        if (!includeDDLs && !includeEvents) return emptyList()
        val horizon = Instant.ofEpochMilli(now).atZone(SchoolZone).plusDays(DAYS_AHEAD.toLong())
            .toInstant().toEpochMilli()
        val planned = mutableListOf<PlannedScheduleReminder>()

        for (item in items) {
            if (item.kind.isDeadlineBased) {
                if (!includeDDLs || item.isCompleted) continue
                val ddl = item.resolvedDeadline ?: continue
                if (ddl <= now) continue

                val leadFire = ddl - max(0, ddlLeadMinutes) * MINUTE_MS
                if (leadFire > now && leadFire <= horizon) {
                    val leadText = when {
                        ddlLeadMinutes >= 60 && ddlLeadMinutes % 60 == 0 ->
                            "${ddlLeadMinutes / 60} 小时后截止"
                        ddlLeadMinutes > 0 -> "$ddlLeadMinutes 分钟后截止"
                        else -> "已到截止时间"
                    }
                    val bodyParts = listOfNotNull(
                        item.courseName.takeIf { it.isNotEmpty() },
                        leadText,
                        item.remainingTaskLabel,
                        item.location.takeIf { it.isNotEmpty() }
                    )
                    planned += PlannedScheduleReminder(
                        id = "ddl-${item.id}-lead",
                        fireAt = leadFire,
                        title = "${item.kind.shortLabel}即将截止：${item.title}",
                        body = bodyParts.joinToString(" · "),
                        timeSensitive = ddlLeadMinutes <= 120
                    )
                }

                if (includeDDLMorning) {
                    val morningFire = startOfDay(ddl).atStartOfDay(SchoolZone)
                        .plusMinutes(ddlMorningMinutes.toLong())
                        .toInstant().toEpochMilli()
                    if (morningFire > now && morningFire < ddl && morningFire <= horizon) {
                        val tooCloseToLead = leadFire > now && abs(morningFire - leadFire) < DEDUPE_WINDOW_MS
                        if (!tooCloseToLead) {
                            val bodyParts = listOfNotNull(
                                item.courseName.takeIf { it.isNotEmpty() },
                                "${hmText(ddl)} 截止",
                                item.remainingTaskLabel
                            )
                            planned += PlannedScheduleReminder(
                                id = "ddl-${item.id}-morning",
                                fireAt = morningFire,
                                title = "今日截止：${item.title}",
                                body = bodyParts.joinToString(" · "),
                                timeSensitive = false
                            )
                        }
                    }
                }
            } else if (item.kind == ScheduleItemKind.EVENT && includeEvents) {
                val start = item.startDate ?: continue
                if (item.isAllDay) {
                    val morningFire = startOfDay(start).atStartOfDay(SchoolZone)
                        .plusMinutes(ALL_DAY_REMINDER_MINUTES.toLong())
                        .toInstant().toEpochMilli()
                    if (morningFire > now && morningFire <= horizon) {
                        val detail = listOfNotNull(
                            item.location.takeIf { it.isNotEmpty() },
                            item.note.takeIf { it.isNotEmpty() }
                        ).joinToString(" · ")
                        planned += PlannedScheduleReminder(
                            id = "event-${item.id}-allday",
                            fireAt = morningFire,
                            title = "今日日程：${item.title}",
                            body = detail.ifEmpty { "全天日程" },
                            timeSensitive = false
                        )
                    }
                } else {
                    val leadFire = start - max(0, eventLeadMinutes) * MINUTE_MS
                    if (leadFire > now && leadFire <= horizon) {
                        val bodyParts = listOfNotNull(
                            "${hmText(start)} 开始",
                            item.location.takeIf { it.isNotEmpty() }
                        )
                        planned += PlannedScheduleReminder(
                            id = "event-${item.id}-lead",
                            fireAt = leadFire,
                            title = if (eventLeadMinutes == 0) "日程开始：${item.title}" else "即将开始：${item.title}",
                            body = bodyParts.joinToString(" · "),
                            timeSensitive = eventLeadMinutes <= 15
                        )
                    }
                }
            }
        }

        return planned.sortedWith(compareBy<PlannedScheduleReminder>({ it.fireAt }, { it.id }))
    }

    private fun hmText(millis: Long): String = millisToZoned(millis).format(hmFormatter)
}
