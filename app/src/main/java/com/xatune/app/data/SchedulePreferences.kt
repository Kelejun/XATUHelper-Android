package com.xatune.app.data

import android.content.Context
import com.xatune.app.model.ScheduleDisplayMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

interface SchedulePreferencesStorage {
    var includeOnlineExamInNextExam: Boolean
    var timetableHubSegment: String
    var scheduleDisplayMode: ScheduleDisplayMode
    val includeOnlineExamFlow: StateFlow<Boolean>
    val hubSegmentFlow: StateFlow<String>
    val displayModeFlow: StateFlow<ScheduleDisplayMode>
}

class SchedulePreferences(context: Context) : SchedulePreferencesStorage {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val mutableIncludeOnlineExam = MutableStateFlow(
        prefs.getBoolean(KEY_INCLUDE_ONLINE_EXAM, false)
    )
    private val mutableHubSegment = MutableStateFlow(
        normalizeSegment(prefs.getString(KEY_TIMETABLE_HUB_SEGMENT, SEGMENT_TIMETABLE))
    )
    private val mutableDisplayMode = MutableStateFlow(
        ScheduleDisplayMode.fromWire(prefs.getString(KEY_SCHEDULE_DISPLAY_MODE, ScheduleDisplayMode.DAY.wireName))
    )

    override val includeOnlineExamFlow: StateFlow<Boolean> = mutableIncludeOnlineExam.asStateFlow()
    override val hubSegmentFlow: StateFlow<String> = mutableHubSegment.asStateFlow()
    override val displayModeFlow: StateFlow<ScheduleDisplayMode> = mutableDisplayMode.asStateFlow()

    override var includeOnlineExamInNextExam: Boolean
        get() = prefs.getBoolean(KEY_INCLUDE_ONLINE_EXAM, false)
        set(value) {
            prefs.edit().putBoolean(KEY_INCLUDE_ONLINE_EXAM, value).apply()
            mutableIncludeOnlineExam.value = value
        }

    override var timetableHubSegment: String
        get() = normalizeSegment(prefs.getString(KEY_TIMETABLE_HUB_SEGMENT, SEGMENT_TIMETABLE))
        set(value) {
            val normalized = normalizeSegment(value)
            prefs.edit().putString(KEY_TIMETABLE_HUB_SEGMENT, normalized).apply()
            mutableHubSegment.value = normalized
        }

    override var scheduleDisplayMode: ScheduleDisplayMode
        get() = ScheduleDisplayMode.fromWire(prefs.getString(KEY_SCHEDULE_DISPLAY_MODE, ScheduleDisplayMode.DAY.wireName))
        set(value) {
            prefs.edit().putString(KEY_SCHEDULE_DISPLAY_MODE, value.wireName).apply()
            mutableDisplayMode.value = value
        }

    private fun normalizeSegment(raw: String?): String =
        if (raw == SEGMENT_SCHEDULE) SEGMENT_SCHEDULE else SEGMENT_TIMETABLE

    companion object {
        private const val PREFS_NAME = "schedule_prefs"
        private const val KEY_INCLUDE_ONLINE_EXAM = "scheduleIncludeOnlineExamInNextExam"
        private const val KEY_TIMETABLE_HUB_SEGMENT = "timetableHubSegment"
        private const val KEY_SCHEDULE_DISPLAY_MODE = "scheduleHubDisplayMode"
        const val SEGMENT_TIMETABLE = "timetable"
        const val SEGMENT_SCHEDULE = "schedule"
    }
}

class InMemorySchedulePreferences(
    includeOnlineExam: Boolean = false,
    hubSegment: String = SchedulePreferences.SEGMENT_TIMETABLE,
    displayMode: ScheduleDisplayMode = ScheduleDisplayMode.DAY
) : SchedulePreferencesStorage {
    private val mutableIncludeOnlineExam = MutableStateFlow(includeOnlineExam)
    private val mutableHubSegment = MutableStateFlow(hubSegment)
    private val mutableDisplayMode = MutableStateFlow(displayMode)

    override val includeOnlineExamFlow: StateFlow<Boolean> = mutableIncludeOnlineExam.asStateFlow()
    override val hubSegmentFlow: StateFlow<String> = mutableHubSegment.asStateFlow()
    override val displayModeFlow: StateFlow<ScheduleDisplayMode> = mutableDisplayMode.asStateFlow()

    override var includeOnlineExamInNextExam: Boolean
        get() = mutableIncludeOnlineExam.value
        set(value) { mutableIncludeOnlineExam.value = value }

    override var timetableHubSegment: String
        get() = mutableHubSegment.value
        set(value) { mutableHubSegment.value = value }

    override var scheduleDisplayMode: ScheduleDisplayMode
        get() = mutableDisplayMode.value
        set(value) { mutableDisplayMode.value = value }
}
