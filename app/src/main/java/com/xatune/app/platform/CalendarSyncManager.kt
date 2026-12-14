package com.xatune.app.platform

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.CalendarContract
import android.util.Log
import androidx.core.content.ContextCompat
import com.xatune.app.HelperApplication
import com.xatune.app.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.LocalDate

data class CalendarSyncState(
    val enabled: Boolean = false,
    val layout: CalendarSyncLayout = CalendarSyncLayout.COMBINED,
    val includeCourses: Boolean = true,
    val includeExams: Boolean = true,
    val includeScheduleItems: Boolean = true,
    val syncing: Boolean = false,
    val lastSyncedAt: Long? = null,
    val lastError: String? = null
)

sealed class CalendarSyncOutcome {
    data class Synced(
        val created: Int,
        val updated: Int,
        val deleted: Int,
        val total: Int,
        val syncedAt: Long
    ) : CalendarSyncOutcome()
    data object PermissionDenied : CalendarSyncOutcome()
    data object Skipped : CalendarSyncOutcome()
    data class Failed(val message: String) : CalendarSyncOutcome()
}

object CalendarSyncManager {
    private const val TAG = "CalendarSyncManager"
    private const val PREFS_NAME = "calendar_sync"
    private const val ACCOUNT_NAME = "XATune"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_LAYOUT = "layout"
    private const val KEY_INCLUDE_COURSES = "include_courses"
    private const val KEY_INCLUDE_EXAMS = "include_exams"
    private const val KEY_INCLUDE_SCHEDULE_ITEMS = "include_schedule_items"
    private const val KEY_LAST_SYNCED_AT = "last_synced_at"
    private const val KEY_LAST_ERROR = "last_error"
    private const val KEY_CALENDAR_ID_PREFIX = "calendar_id_"

    private val mutex = Mutex()
    private val mutableState = MutableStateFlow(CalendarSyncState())
    val state: StateFlow<CalendarSyncState> = mutableState.asStateFlow()

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun refreshState(context: Context): CalendarSyncState {
        val p = prefs(context)
        val syncedAt = p.getLong(KEY_LAST_SYNCED_AT, -1L).takeIf { it > 0L }
        val loaded = CalendarSyncState(
            enabled = p.getBoolean(KEY_ENABLED, false),
            layout = CalendarSyncLayout.fromName(p.getString(KEY_LAYOUT, null)),
            includeCourses = p.getBoolean(KEY_INCLUDE_COURSES, true),
            includeExams = p.getBoolean(KEY_INCLUDE_EXAMS, true),
            includeScheduleItems = p.getBoolean(KEY_INCLUDE_SCHEDULE_ITEMS, true),
            syncing = mutableState.value.syncing,
            lastSyncedAt = syncedAt,
            lastError = p.getString(KEY_LAST_ERROR, null)
        )
        mutableState.value = loaded
        return loaded
    }

    fun isEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_ENABLED, false)

    fun hasCalendarPermissions(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CALENDAR) == PackageManager.PERMISSION_GRANTED

    fun updateSettings(
        context: Context,
        enabled: Boolean? = null,
        layout: CalendarSyncLayout? = null,
        includeCourses: Boolean? = null,
        includeExams: Boolean? = null,
        includeScheduleItems: Boolean? = null
    ): CalendarSyncState {
        val current = refreshState(context)
        val next = current.copy(
            enabled = enabled ?: current.enabled,
            layout = layout ?: current.layout,
            includeCourses = includeCourses ?: current.includeCourses,
            includeExams = includeExams ?: current.includeExams,
            includeScheduleItems = includeScheduleItems ?: current.includeScheduleItems
        )
        prefs(context).edit()
            .putBoolean(KEY_ENABLED, next.enabled)
            .putString(KEY_LAYOUT, next.layout.name)
            .putBoolean(KEY_INCLUDE_COURSES, next.includeCourses)
            .putBoolean(KEY_INCLUDE_EXAMS, next.includeExams)
            .putBoolean(KEY_INCLUDE_SCHEDULE_ITEMS, next.includeScheduleItems)
            .apply()
        mutableState.value = next
        return next
    }

    suspend fun hasManagedCalendars(context: Context): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (!hasCalendarPermissions(context)) return@withLock false
            CalendarSyncSlot.entries.any { findExistingCalendarId(context, it) != null } ||
                findExistingScheduleCalendarId(context) != null
        }
    }

    suspend fun syncCurrentAccount(context: Context, manual: Boolean = false): CalendarSyncOutcome {
        val app = context.applicationContext as HelperApplication
        val mode = app.store.appMode()
        if (mode == AppMode.STANDALONE) {
            val workspace = (app.standaloneStore.load() ?: StandaloneWorkspace.initial()).normalized()
            val base = workspace.currentSemester().toBaseTimetable(workspace.periodSchedule.periodCount)
            val table = editTimetable(base, app.store.edits(STANDALONE_ACCOUNT_ID, base.semester.id)).table
            val anchor = runCatching { LocalDate.parse(table.monday) }.getOrNull() ?: schoolToday()
            return syncIfEnabled(
                context = context,
                table = table,
                exams = emptyList(),
                examAnchor = anchor,
                manual = manual,
                periodSchedule = workspace.periodSchedule,
                coursesOnly = true
            )
        }
        if (mode == AppMode.UNAUTHENTICATED) return CalendarSyncOutcome.Skipped
        val account = app.store.account()
        if (account.isBlank()) return CalendarSyncOutcome.Skipped
        val isGraduate = mode == AppMode.CAMPUS && app.store.campusIdentity() == CampusIdentity.GRADUATE
        val semester = app.store.currentSemester(account)
        val table = app.store.table(account, semester, TableKind.STUDENT)
        val examSnapshot = if (isGraduate) null else app.store.academic(account, AcademicKind.EXAMS, semester)
        val exams = examSnapshot?.exams.orEmpty()
        val anchor = table?.monday?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: schoolToday()
        return syncIfEnabled(context, table, exams, anchor, manual = manual, periodSchedule = PeriodScheduleConfig.xatuDefault, coursesOnly = isGraduate)
    }

    suspend fun syncIfEnabled(
        context: Context,
        table: Timetable?,
        exams: List<Exam>,
        examAnchor: LocalDate = table?.monday?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: schoolToday(),
        manual: Boolean = false,
        periodSchedule: PeriodScheduleConfig = Periods.current,
        coursesOnly: Boolean = false
    ): CalendarSyncOutcome = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = refreshState(context)
            if (!current.enabled) return@withLock CalendarSyncOutcome.Skipped
            if (!hasCalendarPermissions(context)) {
                recordError(context, null)
                return@withLock CalendarSyncOutcome.PermissionDenied
            }
            // Avoid wiping managed calendars during cold start before any timetable/exam data is loaded.
            val app = context.applicationContext as HelperApplication
            val scheduleAccount = when {
                app.store.appMode() == AppMode.STANDALONE -> STANDALONE_ACCOUNT_ID
                app.store.appMode() == AppMode.UNAUTHENTICATED -> ""
                else -> app.store.account()
            }
            val scheduleItems = if (scheduleAccount.isNotBlank()) app.scheduleStore.items(scheduleAccount) else emptyList()
            if (!manual && table == null && exams.isEmpty() && scheduleItems.isEmpty()) {
                return@withLock CalendarSyncOutcome.Skipped
            }
            val layout = if (coursesOnly) CalendarSyncLayout.COMBINED else current.layout
            val includeOnlineExams = app.store.extra(
                ScheduleDisplaySettings.INCLUDE_ONLINE_EXAM_IN_NEXT_EXAM_KEY,
                Boolean::class.javaObjectType
            ) ?: false
            mutableState.update { it.copy(syncing = true) }
            try {
                val plan = ScheduleCalendarPlanner.makePlan(
                    table = table,
                    exams = exams,
                    items = scheduleItems,
                    layout = layout,
                    includeCourses = current.includeCourses,
                    includeExams = current.includeExams,
                    includeScheduleItems = current.includeScheduleItems,
                    includeOnlineExams = includeOnlineExams,
                    manageScheduleSlot = true,
                    examAnchor = examAnchor,
                    periodSchedule = periodSchedule
                )

                var totalCreated = 0
                var totalUpdated = 0
                var totalDeleted = 0
                var totalPlanned = 0

                for (slot in plan.basePlan.obsoleteSlots) {
                    removeManagedCalendar(context, slot)
                }
                if (plan.obsoleteScheduleSlot) {
                    removeScheduleManagedCalendar(context)
                }

                for (bucket in plan.basePlan.activeBuckets) {
                    val calendarId = resolveOrCreateCalendar(context, bucket.slot)
                    val existing = queryExistingEvents(context, calendarId)
                    val diff = CalendarSyncPlanner.diff(existing, bucket.events)
                    totalPlanned += bucket.events.size
                    if (!diff.hasChanges) continue

                    val resolver = context.contentResolver
                    val eventsUri = asSyncAdapter(CalendarContract.Events.CONTENT_URI)

                    for (deleteId in diff.deletes) {
                        val uri = asSyncAdapter(ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, deleteId))
                        resolver.delete(uri, null, null)
                        totalDeleted++
                    }

                    for (update in diff.updates) {
                        val uri = asSyncAdapter(ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, update.eventId))
                        resolver.update(uri, buildEventValues(calendarId, update.event), null, null)
                        clearEventReminders(context, update.eventId)
                        totalUpdated++
                    }

                    for (create in diff.creates) {
                        val inserted = resolver.insert(eventsUri, buildEventValues(calendarId, create))
                        val insertedId = inserted?.let { runCatching { ContentUris.parseId(it) }.getOrNull() }
                        if (insertedId != null && insertedId > 0L) {
                            clearEventReminders(context, insertedId)
                        }
                        totalCreated++
                    }
                }

                plan.scheduleBucket?.let { bucket ->
                    val calendarId = resolveOrCreateScheduleCalendar(context)
                    val existing = queryExistingEvents(context, calendarId)
                    val diff = CalendarSyncPlanner.diff(existing, bucket.events)
                    totalPlanned += bucket.events.size
                    if (diff.hasChanges) {
                        val resolver = context.contentResolver
                        val eventsUri = asSyncAdapter(CalendarContract.Events.CONTENT_URI)
                        for (deleteId in diff.deletes) {
                            resolver.delete(asSyncAdapter(ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, deleteId)), null, null)
                            totalDeleted++
                        }
                        for (update in diff.updates) {
                            resolver.update(asSyncAdapter(ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, update.eventId)), buildEventValues(calendarId, update.event), null, null)
                            clearEventReminders(context, update.eventId)
                            totalUpdated++
                        }
                        for (create in diff.creates) {
                            val inserted = resolver.insert(eventsUri, buildEventValues(calendarId, create))
                            val insertedId = inserted?.let { runCatching { ContentUris.parseId(it) }.getOrNull() }
                            if (insertedId != null && insertedId > 0L) clearEventReminders(context, insertedId)
                            totalCreated++
                        }
                    }
                }

                val now = System.currentTimeMillis()
                prefs(context).edit()
                    .putLong(KEY_LAST_SYNCED_AT, now)
                    .remove(KEY_LAST_ERROR)
                    .apply()
                mutableState.update { it.copy(syncing = false, lastSyncedAt = now, lastError = null) }
                CalendarSyncOutcome.Synced(totalCreated, totalUpdated, totalDeleted, totalPlanned, now)
            } catch (e: Throwable) {
                Log.w(TAG, "Calendar sync failed", e)
                val message = e.message?.takeIf { it.isNotBlank() } ?: "写入系统日历失败，请检查系统日历权限或稍后重试。"
                recordError(context, message)
                CalendarSyncOutcome.Failed(message)
            } finally {
                mutableState.update { it.copy(syncing = false) }
            }
        }
    }

    suspend fun removeManagedCalendars(context: Context): String? = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (!hasCalendarPermissions(context)) {
                CalendarSyncSlot.entries.forEach { saveCalendarId(context, it, null) }
                return@withLock null
            }
            mutableState.update { it.copy(syncing = true) }
            try {
                for (slot in CalendarSyncSlot.entries) {
                    removeManagedCalendar(context, slot)
                }
                removeScheduleManagedCalendar(context)
                prefs(context).edit().remove(KEY_LAST_ERROR).apply()
                mutableState.update { it.copy(lastError = null) }
                null
            } catch (e: Throwable) {
                Log.w(TAG, "Failed to remove managed calendars", e)
                e.message?.takeIf { it.isNotBlank() } ?: "移除日历失败，请在系统日历中手动管理。"
            } finally {
                mutableState.update { it.copy(syncing = false) }
            }
        }
    }

    private fun recordError(context: Context, message: String?) {
        prefs(context).edit().apply {
            if (message.isNullOrBlank()) remove(KEY_LAST_ERROR) else putString(KEY_LAST_ERROR, message)
        }.apply()
        mutableState.update { it.copy(lastError = message) }
    }

    private fun savedCalendarId(context: Context, slot: CalendarSyncSlot): Long? =
        prefs(context).getLong(KEY_CALENDAR_ID_PREFIX + slot.name, -1L).takeIf { it > 0L }

    private fun saveCalendarId(context: Context, slot: CalendarSyncSlot, id: Long?) {
        prefs(context).edit().apply {
            val key = KEY_CALENDAR_ID_PREFIX + slot.name
            if (id != null && id > 0L) putLong(key, id) else remove(key)
        }.apply()
    }

    private fun asSyncAdapter(uri: Uri): Uri = uri.buildUpon()
        .appendQueryParameter(CalendarContract.CALLER_IS_SYNCADAPTER, "true")
        .appendQueryParameter(CalendarContract.Calendars.ACCOUNT_NAME, ACCOUNT_NAME)
        .appendQueryParameter(CalendarContract.Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL)
        .build()

    private fun findExistingCalendarId(context: Context, slot: CalendarSyncSlot): Long? {
        val resolver = context.contentResolver
        val saved = savedCalendarId(context, slot)
        if (saved != null) {
            resolver.query(
                CalendarContract.Calendars.CONTENT_URI,
                arrayOf(CalendarContract.Calendars._ID),
                "${CalendarContract.Calendars._ID} = ? AND ${CalendarContract.Calendars.ACCOUNT_TYPE} = ? AND ${CalendarContract.Calendars.ACCOUNT_NAME} = ?",
                arrayOf(saved.toString(), CalendarContract.ACCOUNT_TYPE_LOCAL, ACCOUNT_NAME),
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) return cursor.getLong(0)
            }
        }

        resolver.query(
            CalendarContract.Calendars.CONTENT_URI,
            arrayOf(CalendarContract.Calendars._ID),
            "${CalendarContract.Calendars.ACCOUNT_TYPE} = ? AND ${CalendarContract.Calendars.ACCOUNT_NAME} = ? AND (${CalendarContract.Calendars.NAME} = ? OR ${CalendarContract.Calendars.CALENDAR_DISPLAY_NAME} = ?)",
            arrayOf(CalendarContract.ACCOUNT_TYPE_LOCAL, ACCOUNT_NAME, slot.internalName, slot.calendarTitle),
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val found = cursor.getLong(0)
                saveCalendarId(context, slot, found)
                return found
            }
        }
        return null
    }

    private fun resolveOrCreateCalendar(context: Context, slot: CalendarSyncSlot): Long {
        val existing = findExistingCalendarId(context, slot)
        if (existing != null) {
            val updateValues = ContentValues().apply {
                put(CalendarContract.Calendars.CALENDAR_DISPLAY_NAME, slot.calendarTitle)
                put(CalendarContract.Calendars.CALENDAR_COLOR, slot.colorArgb)
                put(CalendarContract.Calendars.VISIBLE, 1)
                put(CalendarContract.Calendars.SYNC_EVENTS, 1)
            }
            val uri = asSyncAdapter(ContentUris.withAppendedId(CalendarContract.Calendars.CONTENT_URI, existing))
            runCatching { context.contentResolver.update(uri, updateValues, null, null) }
            return existing
        }

        val values = ContentValues().apply {
            put(CalendarContract.Calendars.ACCOUNT_NAME, ACCOUNT_NAME)
            put(CalendarContract.Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL)
            put(CalendarContract.Calendars.NAME, slot.internalName)
            put(CalendarContract.Calendars.CALENDAR_DISPLAY_NAME, slot.calendarTitle)
            put(CalendarContract.Calendars.CALENDAR_COLOR, slot.colorArgb)
            put(CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL, CalendarContract.Calendars.CAL_ACCESS_OWNER)
            put(CalendarContract.Calendars.OWNER_ACCOUNT, ACCOUNT_NAME)
            put(CalendarContract.Calendars.VISIBLE, 1)
            put(CalendarContract.Calendars.SYNC_EVENTS, 1)
            put(CalendarContract.Calendars.CALENDAR_TIME_ZONE, SchoolZone.id)
        }
        val inserted = context.contentResolver.insert(asSyncAdapter(CalendarContract.Calendars.CONTENT_URI), values)
            ?: throw IllegalStateException("无法创建系统日历「${slot.calendarTitle}」，请检查系统日历服务是否可用。")
        val newId = ContentUris.parseId(inserted)
        if (newId <= 0L) {
            throw IllegalStateException("创建系统日历「${slot.calendarTitle}」返回无效 ID。")
        }
        saveCalendarId(context, slot, newId)
        return newId
    }

    private fun removeManagedCalendar(context: Context, slot: CalendarSyncSlot) {
        val calendarId = findExistingCalendarId(context, slot)
        if (calendarId == null) {
            saveCalendarId(context, slot, null)
            return
        }
        val resolver = context.contentResolver
        val deleted = runCatching {
            val uri = asSyncAdapter(ContentUris.withAppendedId(CalendarContract.Calendars.CONTENT_URI, calendarId))
            resolver.delete(uri, null, null)
        }.getOrDefault(0)
        if (deleted <= 0) {
            // Fallback: clear all events in this managed calendar if the device provider refuses calendar deletion.
            resolver.delete(
                asSyncAdapter(CalendarContract.Events.CONTENT_URI),
                "${CalendarContract.Events.CALENDAR_ID} = ?",
                arrayOf(calendarId.toString())
            )
        }
        saveCalendarId(context, slot, null)
    }

    private fun scheduleSlot() = ScheduleCalendarPlanner.scheduleSlot()
    private fun scheduleCalKey() = KEY_CALENDAR_ID_PREFIX + "SCHEDULE_ITEMS"

    private fun savedScheduleCalendarId(context: Context): Long? =
        prefs(context).getLong(scheduleCalKey(), -1L).takeIf { it > 0L }

    private fun saveScheduleCalendarId(context: Context, id: Long?) {
        prefs(context).edit().apply {
            if (id != null && id > 0L) putLong(scheduleCalKey(), id) else remove(scheduleCalKey())
        }.apply()
    }

    private fun findExistingScheduleCalendarId(context: Context): Long? {
        val slot = scheduleSlot()
        val resolver = context.contentResolver
        val saved = savedScheduleCalendarId(context)
        if (saved != null) {
            resolver.query(
                CalendarContract.Calendars.CONTENT_URI,
                arrayOf(CalendarContract.Calendars._ID),
                "${CalendarContract.Calendars._ID} = ? AND ${CalendarContract.Calendars.ACCOUNT_TYPE} = ? AND ${CalendarContract.Calendars.ACCOUNT_NAME} = ?",
                arrayOf(saved.toString(), CalendarContract.ACCOUNT_TYPE_LOCAL, ACCOUNT_NAME),
                null
            )?.use { cursor -> if (cursor.moveToFirst()) return cursor.getLong(0) }
        }
        resolver.query(
            CalendarContract.Calendars.CONTENT_URI,
            arrayOf(CalendarContract.Calendars._ID),
            "${CalendarContract.Calendars.ACCOUNT_TYPE} = ? AND ${CalendarContract.Calendars.ACCOUNT_NAME} = ? AND (${CalendarContract.Calendars.NAME} = ? OR ${CalendarContract.Calendars.CALENDAR_DISPLAY_NAME} = ?)",
            arrayOf(CalendarContract.ACCOUNT_TYPE_LOCAL, ACCOUNT_NAME, slot.internalName, slot.calendarTitle),
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val found = cursor.getLong(0)
                saveScheduleCalendarId(context, found)
                return found
            }
        }
        return null
    }

    private fun resolveOrCreateScheduleCalendar(context: Context): Long {
        val slot = scheduleSlot()
        val existing = findExistingScheduleCalendarId(context)
        if (existing != null) {
            val updateValues = ContentValues().apply {
                put(CalendarContract.Calendars.CALENDAR_DISPLAY_NAME, slot.calendarTitle)
                put(CalendarContract.Calendars.CALENDAR_COLOR, slot.colorArgb)
                put(CalendarContract.Calendars.VISIBLE, 1)
                put(CalendarContract.Calendars.SYNC_EVENTS, 1)
            }
            runCatching { context.contentResolver.update(asSyncAdapter(ContentUris.withAppendedId(CalendarContract.Calendars.CONTENT_URI, existing)), updateValues, null, null) }
            return existing
        }
        val values = ContentValues().apply {
            put(CalendarContract.Calendars.ACCOUNT_NAME, ACCOUNT_NAME)
            put(CalendarContract.Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL)
            put(CalendarContract.Calendars.NAME, slot.internalName)
            put(CalendarContract.Calendars.CALENDAR_DISPLAY_NAME, slot.calendarTitle)
            put(CalendarContract.Calendars.CALENDAR_COLOR, slot.colorArgb)
            put(CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL, CalendarContract.Calendars.CAL_ACCESS_OWNER)
            put(CalendarContract.Calendars.OWNER_ACCOUNT, ACCOUNT_NAME)
            put(CalendarContract.Calendars.VISIBLE, 1)
            put(CalendarContract.Calendars.SYNC_EVENTS, 1)
            put(CalendarContract.Calendars.CALENDAR_TIME_ZONE, SchoolZone.id)
        }
        val inserted = context.contentResolver.insert(asSyncAdapter(CalendarContract.Calendars.CONTENT_URI), values)
            ?: throw IllegalStateException("无法创建系统日历「${slot.calendarTitle}」，请检查系统日历服务是否可用。")
        val newId = ContentUris.parseId(inserted)
        if (newId <= 0L) throw IllegalStateException("创建系统日历「${slot.calendarTitle}」返回无效 ID。")
        saveScheduleCalendarId(context, newId)
        return newId
    }

    private fun removeScheduleManagedCalendar(context: Context) {
        val calendarId = findExistingScheduleCalendarId(context)
        if (calendarId == null) {
            saveScheduleCalendarId(context, null)
            return
        }
        val resolver = context.contentResolver
        val deleted = runCatching {
            resolver.delete(asSyncAdapter(ContentUris.withAppendedId(CalendarContract.Calendars.CONTENT_URI, calendarId)), null, null)
        }.getOrDefault(0)
        if (deleted <= 0) {
            resolver.delete(asSyncAdapter(CalendarContract.Events.CONTENT_URI), "${CalendarContract.Events.CALENDAR_ID} = ?", arrayOf(calendarId.toString()))
        }
        saveScheduleCalendarId(context, null)
    }

    private fun queryExistingEvents(context: Context, calendarId: Long): List<ExistingCalendarEvent> {
        val projection = arrayOf(
            CalendarContract.Events._ID,
            CalendarContract.Events.SYNC_DATA1,
            CalendarContract.Events.CUSTOM_APP_URI,
            CalendarContract.Events.TITLE,
            CalendarContract.Events.EVENT_LOCATION,
            CalendarContract.Events.DESCRIPTION,
            CalendarContract.Events.DTSTART,
            CalendarContract.Events.DTEND,
            CalendarContract.Events.ALL_DAY
        )
        val result = mutableListOf<ExistingCalendarEvent>()
        context.contentResolver.query(
            CalendarContract.Events.CONTENT_URI,
            projection,
            "${CalendarContract.Events.CALENDAR_ID} = ? AND (${CalendarContract.Events.DELETED} IS NULL OR ${CalendarContract.Events.DELETED} = 0)",
            arrayOf(calendarId.toString()),
            null
        )?.use { cursor ->
            while (cursor.moveToNext()) {
                val id = cursor.getLong(0)
                val syncData1 = cursor.getString(1)
                val customUri = cursor.getString(2)
                val title = cursor.getString(3).orEmpty()
                val location = cursor.getString(4)
                val notes = cursor.getString(5).orEmpty()
                val startMillis = cursor.getLong(6)
                val endMillis = cursor.getLong(7)
                val isAllDay = cursor.getInt(8) != 0
                result += ExistingCalendarEvent(
                    eventId = id,
                    syncKey = CalendarSyncPlanner.parseSyncKey(syncData1, customUri),
                    title = title,
                    location = location,
                    notes = notes,
                    startMillis = startMillis,
                    endMillis = endMillis,
                    isAllDay = isAllDay
                )
            }
        }
        return result
    }

    private fun buildEventValues(calendarId: Long, event: PlannedCalendarEvent): ContentValues = ContentValues().apply {
        put(CalendarContract.Events.CALENDAR_ID, calendarId)
        put(CalendarContract.Events.TITLE, event.title)
        put(CalendarContract.Events.EVENT_LOCATION, event.location.orEmpty())
        put(CalendarContract.Events.DESCRIPTION, event.notes)
        put(CalendarContract.Events.DTSTART, event.startMillis)
        put(CalendarContract.Events.DTEND, event.endMillis)
        put(CalendarContract.Events.ALL_DAY, if (event.isAllDay) 1 else 0)
        put(CalendarContract.Events.EVENT_TIMEZONE, if (event.isAllDay) "UTC" else SchoolZone.id)
        put(CalendarContract.Events.HAS_ALARM, 0)
        put(CalendarContract.Events.STATUS, CalendarContract.Events.STATUS_CONFIRMED)
        put(CalendarContract.Events.SYNC_DATA1, event.syncKey)
        put(CalendarContract.Events.CUSTOM_APP_URI, CalendarSyncPlanner.syncUriFor(event.syncKey))
    }

    private fun clearEventReminders(context: Context, eventId: Long) {
        runCatching {
            context.contentResolver.delete(
                CalendarContract.Reminders.CONTENT_URI,
                "${CalendarContract.Reminders.EVENT_ID} = ?",
                arrayOf(eventId.toString())
            )
        }
    }
}
