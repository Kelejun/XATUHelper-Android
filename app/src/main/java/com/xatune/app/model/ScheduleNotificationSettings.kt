package com.xatune.app.model

import android.content.Context

/** 日程 / DDL 本地通知设置（与 iOS NotificationService 的 notify.* 键语义一致）。 */
data class ScheduleNotificationSettings(
    val ddlEnabled: Boolean = false,
    val ddlLeadMinutes: Int = 120,
    val ddlMorning: Boolean = true,
    val ddlMorningMinutes: Int = 540,
    val eventEnabled: Boolean = false,
    val eventLeadMinutes: Int = 15
) {
    companion object {
        val DDL_LEAD_OPTIONS = listOf(30, 60, 120, 360, 720, 1440)
        val EVENT_LEAD_OPTIONS = listOf(0, 10, 15, 30, 60)
    }
}

object ScheduleNotificationSettingsStore {
    private const val PREFS = "schedule_notifications"
    private const val KEY_DDL_ENABLED = "ddl_enabled"
    private const val KEY_DDL_LEAD = "ddl_lead"
    private const val KEY_DDL_MORNING = "ddl_morning"
    private const val KEY_DDL_MORNING_MINUTES = "ddl_morning_minutes"
    private const val KEY_EVENT_ENABLED = "event_enabled"
    private const val KEY_EVENT_LEAD = "event_lead"

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun load(context: Context): ScheduleNotificationSettings {
        val p = prefs(context)
        return ScheduleNotificationSettings(
            ddlEnabled = p.getBoolean(KEY_DDL_ENABLED, false),
            ddlLeadMinutes = p.getInt(KEY_DDL_LEAD, 120),
            ddlMorning = p.getBoolean(KEY_DDL_MORNING, true),
            ddlMorningMinutes = p.getInt(KEY_DDL_MORNING_MINUTES, 540),
            eventEnabled = p.getBoolean(KEY_EVENT_ENABLED, false),
            eventLeadMinutes = p.getInt(KEY_EVENT_LEAD, 15)
        )
    }

    fun save(context: Context, settings: ScheduleNotificationSettings): ScheduleNotificationSettings {
        val normalized = settings.copy(
            ddlLeadMinutes = settings.ddlLeadMinutes.coerceIn(0, 1439),
            ddlMorningMinutes = settings.ddlMorningMinutes.coerceIn(0, 1439),
            eventLeadMinutes = settings.eventLeadMinutes.coerceIn(0, 1439)
        )
        prefs(context).edit()
            .putBoolean(KEY_DDL_ENABLED, normalized.ddlEnabled)
            .putInt(KEY_DDL_LEAD, normalized.ddlLeadMinutes)
            .putBoolean(KEY_DDL_MORNING, normalized.ddlMorning)
            .putInt(KEY_DDL_MORNING_MINUTES, normalized.ddlMorningMinutes)
            .putBoolean(KEY_EVENT_ENABLED, normalized.eventEnabled)
            .putInt(KEY_EVENT_LEAD, normalized.eventLeadMinutes)
            .apply()
        return normalized
    }
}
