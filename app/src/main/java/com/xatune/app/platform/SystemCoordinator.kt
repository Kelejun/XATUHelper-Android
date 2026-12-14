package com.xatune.app.platform

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.*
import com.xatune.app.*
import com.xatune.app.R
import com.xatune.app.model.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.TimeUnit

object SystemCoordinator {
    private val mutex = Mutex()
    fun exactAllowed(context: Context) = Build.VERSION.SDK_INT < 31 || context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()
    fun notificationsAllowed(context: Context) = (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) && NotificationManagerCompat.from(context).areNotificationsEnabled()
    fun alarmIntent(context: Context, id: String, reminder: Reminder? = null, account: String = ""): PendingIntent {
        val intent = Intent(context, ReminderReceiver::class.java).setAction("com.xatune.app.REMINDER").setData(Uri.parse("xatu://reminder/${Uri.encode(id)}"))
        if (reminder != null) {
            intent.putExtra("title", reminder.title).putExtra("body", reminder.body).putExtra("page", reminder.page).putExtra("account", account).putExtra("id", id)
            reminder.expiresAt?.let { intent.putExtra(ClassNotificationExpiry.EXTRA_ENDS_AT, it) }
        }
        return PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }
    fun clearExpiredClassNotifications(context: Context, nowMillis: Long = System.currentTimeMillis()) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        runCatching { manager.activeNotifications }.getOrDefault(emptyArray()).forEach { active ->
            val extras = active.notification?.extras
            val explicit = if (extras?.containsKey(ClassNotificationExpiry.EXTRA_ENDS_AT) == true) {
                extras.getLong(ClassNotificationExpiry.EXTRA_ENDS_AT, -1L)
            } else {
                null
            }
            val body = extras?.getCharSequence(Notification.EXTRA_BIG_TEXT)
                ?: extras?.getCharSequence(Notification.EXTRA_TEXT)
            if (ClassNotificationExpiry.isExpired(active.tag, explicit, body, nowMillis)) {
                manager.cancel(active.tag, active.id)
            }
        }
    }
    suspend fun synchronize(context: Context) = withContext(Dispatchers.IO) { mutex.withLock {
        val app = context.applicationContext as HelperApplication
        val store = app.store
        val appMode = store.appMode()
        val isStandalone = appMode == AppMode.STANDALONE
        val isGraduate = appMode == AppMode.CAMPUS && store.campusIdentity() == CampusIdentity.GRADUATE
        val workspace = if (isStandalone) (app.standaloneStore.load() ?: StandaloneWorkspace.initial()).normalized() else null
        val periodSchedule = workspace?.periodSchedule ?: PeriodScheduleConfig.xatuDefault
        Periods.current = periodSchedule
        val account = when {
            isStandalone -> STANDALONE_ACCOUNT_ID
            appMode == AppMode.UNAUTHENTICATED -> ""
            else -> store.account()
        }
        val semester = when {
            isStandalone && workspace != null -> workspace.currentSemester().id
            account.isNotBlank() -> store.currentSemester(account)
            else -> ""
        }
        val table = when {
            isStandalone && workspace != null -> {
                val base = workspace.currentSemester().toBaseTimetable(periodSchedule.periodCount)
                editTimetable(base, store.edits(STANDALONE_ACCOUNT_ID, base.semester.id)).table
            }
            account.isNotBlank() -> store.table(account, semester, TableKind.STUDENT)
            else -> null
        }
        val examSnapshot = if (!isStandalone && !isGraduate && account.isNotBlank()) store.academic(account, AcademicKind.EXAMS, semester) else null
        val exams = if (isStandalone || isGraduate) emptyList() else examSnapshot?.exams.orEmpty()
        try {
            val prefs = context.getSharedPreferences("system_schedule", Context.MODE_PRIVATE)
            val manager = context.getSystemService(AlarmManager::class.java)
            prefs.getStringSet("ids", emptySet()).orEmpty().forEach { manager.cancel(alarmIntent(context, it)) }
            val rawSettings = if (account.isNotBlank()) app.campusRepository.reminders(account) else ReminderSettings()
            val settings = if (isStandalone || isGraduate) rawSettings.copy(exams = false) else rawSettings
            val basePlanned = if (account.isNotBlank() && notificationsAllowed(context)) ReminderPlanner.plan(table, exams, settings, periodSchedule = periodSchedule) else emptyList()
            val scheduleItems = if (account.isNotBlank()) app.scheduleStore.items(account) else emptyList()
            val scheduleSettings = ScheduleNotificationSettingsStore.load(context)
            val plannedSchedule = if (account.isNotBlank() && notificationsAllowed(context) && scheduleItems.isNotEmpty()) {
                ScheduleNotificationPlanner.plan(
                    items = scheduleItems,
                    includeDDLs = scheduleSettings.ddlEnabled,
                    ddlLeadMinutes = scheduleSettings.ddlLeadMinutes,
                    includeDDLMorning = scheduleSettings.ddlMorning,
                    ddlMorningMinutes = scheduleSettings.ddlMorningMinutes,
                    includeEvents = scheduleSettings.eventEnabled,
                    eventLeadMinutes = scheduleSettings.eventLeadMinutes,
                    now = System.currentTimeMillis()
                ).map { r ->
                    Reminder(
                        id = r.id,
                        at = r.fireAt,
                        title = r.title,
                        body = r.body,
                        page = if (r.id.startsWith("ddl-")) "schedule?mode=deadlines" else "schedule"
                    )
                }
            } else emptyList()
            val planned = basePlanned + plannedSchedule
            // Ledger is committed before arming alarms so immediate receivers can validate their identity.
            prefs.edit().putStringSet("ids", planned.map { it.id }.toSet()).putInt("count", planned.size).commit()
            planned.forEach { reminder ->
                val pending = alarmIntent(context, reminder.id, reminder, account)
                try {
                    if (exactAllowed(context)) manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, reminder.at, pending)
                    else manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, reminder.at, pending)
                } catch (_: SecurityException) { manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, reminder.at, pending) }
            }
            if (account.isBlank()) NotificationManagerCompat.from(context).cancelAll()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            android.util.Log.w("SystemCoordinator", "Failed to synchronize reminders", e)
        }
        CampusWidgets.publish(
            context = context,
            account = account,
            table = table,
            semesterId = semester,
            exams = examSnapshot,
            isStandalone = isStandalone,
            isGraduate = isGraduate,
            periodSchedule = periodSchedule,
            scheduleItems = if (account.isNotBlank()) app.scheduleStore.items(account) else emptyList()
        )
        if (account.isNotBlank() && CalendarSyncManager.isEnabled(context)) {
            try {
                val anchor = table?.monday?.let { runCatching { java.time.LocalDate.parse(it) }.getOrNull() } ?: schoolToday()
                CalendarSyncManager.syncIfEnabled(
                    context = context,
                    table = table,
                    exams = exams,
                    examAnchor = anchor,
                    periodSchedule = periodSchedule,
                    coursesOnly = isStandalone || isGraduate
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                android.util.Log.w("SystemCoordinator", "Failed to synchronize system calendar", e)
            }
        }
    } }
    fun maintain(context: Context) {
        WorkManager.getInstance(context).enqueueUniquePeriodicWork("campus-maintenance", ExistingPeriodicWorkPolicy.KEEP, PeriodicWorkRequestBuilder<MaintenanceWorker>(12, TimeUnit.HOURS).build())
    }
    fun refreshElectricity(context: Context) {
        WorkManager.getInstance(context).enqueueUniqueWork("widget-electricity", ExistingWorkPolicy.KEEP, OneTimeWorkRequestBuilder<ElectricityWidgetWorker>().build())
    }
    fun launchIntent(context: Context, page: String): Intent = Intent(context, MainActivity::class.java).putExtra("open_page", page).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val app = context.applicationContext as HelperApplication
                val id = intent.getStringExtra("id").orEmpty()
                val registered = context.getSharedPreferences("system_schedule", Context.MODE_PRIVATE).getStringSet("ids", emptySet()).orEmpty()
                val activeAccount = when (app.store.appMode()) {
                    AppMode.STANDALONE -> STANDALONE_ACCOUNT_ID
                    AppMode.UNAUTHENTICATED -> ""
                    else -> app.store.account()
                }
                if (intent.getStringExtra("account") != activeAccount || id !in registered || !SystemCoordinator.notificationsAllowed(context)) return@launch
                val manager = context.getSystemService(NotificationManager::class.java)
                val channel = when {
                    id.startsWith("class|") -> "classes"
                    id.startsWith("ddl-") -> "deadlines"
                    id.startsWith("event-") -> "schedule"
                    else -> "exams"
                }
                val channelName = when (channel) {
                    "classes" -> "上课提醒"
                    "deadlines" -> "DDL 提醒"
                    "schedule" -> "日程提醒"
                    else -> "考试提醒"
                }
                manager.createNotificationChannel(NotificationChannel(channel, channelName, NotificationManager.IMPORTANCE_HIGH))
                val launch = PendingIntent.getActivity(context, id.hashCode(), SystemCoordinator.launchIntent(context, intent.getStringExtra("page") ?: "timetable").setData(Uri.parse("xatu://notice/${Uri.encode(id)}")), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                val endsAt = intent.getLongExtra(ClassNotificationExpiry.EXTRA_ENDS_AT, -1L)
                val builder = NotificationCompat.Builder(context, channel).setSmallIcon(R.drawable.ic_notification).setContentTitle(intent.getStringExtra("title")).setContentText(intent.getStringExtra("body")).setStyle(NotificationCompat.BigTextStyle().bigText(intent.getStringExtra("body"))).setContentIntent(launch).setAutoCancel(true).setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                if (endsAt > 0L) builder.addExtras(Bundle().apply { putLong(ClassNotificationExpiry.EXTRA_ENDS_AT, endsAt) })
                val notification = builder.build()
                try { manager.notify(id, id.hashCode(), notification) } catch (_: SecurityException) { }
            } finally { pending.finish() }
        }
    }
}
class RestoreReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in setOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED,
                Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED, AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED)) return
        val result = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                SystemCoordinator.synchronize(context)
                SystemCoordinator.maintain(context)
                UpdateScheduler.synchronize(context)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                android.util.Log.w("RestoreReceiver", "Failed to restore schedules", e)
            } finally {
                result.finish()
            }
        }
    }
}
class MaintenanceWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as HelperApplication
        SystemCoordinator.synchronize(applicationContext)
        val appMode = app.store.appMode()
        if (appMode == AppMode.STANDALONE || appMode == AppMode.UNAUTHENTICATED) return Result.success()
        val account = app.store.account()
        val isGraduate = app.store.campusIdentity() == CampusIdentity.GRADUATE
        if (isGraduate && !app.repository.isGraduateCasBound(account)) return Result.success()
        val campus = app.campusRepository
        if (account.isNotBlank() && campus.selectedDorm(account) != null && campus.autoElectricity(account)) {
            val date = campus.electricity(account)?.checkedAt?.let { java.time.Instant.ofEpochMilli(it).atZone(SchoolZone).toLocalDate() }
            if (date != schoolToday()) runCatching { app.repository.initialize(); campus.refreshElectricity(account) }.onSuccess { SystemCoordinator.synchronize(applicationContext) }
        }
        return Result.success()
    }
}
class ElectricityWidgetWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as HelperApplication
        val appMode = app.store.appMode()
        val account = app.store.account()
        val isGraduate = app.store.campusIdentity() == CampusIdentity.GRADUATE
        if (appMode == AppMode.STANDALONE || appMode == AppMode.UNAUTHENTICATED || (isGraduate && !app.repository.isGraduateCasBound(account))) {
            SystemCoordinator.synchronize(applicationContext)
            return Result.success()
        }
        try {
            app.repository.initialize()
            if (account.isNotBlank()) app.campusRepository.refreshElectricity(account)
            applicationContext.getSharedPreferences("widget_options", Context.MODE_PRIVATE).edit().remove("electricError").apply()
        } catch (_: Exception) {
            applicationContext.getSharedPreferences("widget_options", Context.MODE_PRIVATE).edit().putString("electricError", "刷新未成功，请打开 App 重试").apply()
        }
        SystemCoordinator.synchronize(applicationContext)
        return Result.success()
    }
}
