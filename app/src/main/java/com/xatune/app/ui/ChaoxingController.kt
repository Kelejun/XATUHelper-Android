package com.xatune.app.ui

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.xatune.app.R
import com.xatune.app.data.ChaoxingCookieHelper
import com.xatune.app.data.ChaoxingCredentialVault
import com.xatune.app.data.ChaoxingService
import com.xatune.app.data.ChaoxingStore
import com.xatune.app.data.ChaoxingSyncEngine
import com.xatune.app.data.ScheduleStorage
import com.xatune.app.data.ScheduleStore
import com.xatune.app.data.SecretVault
import com.xatune.app.data.VaultChaoxingCredentials
import com.xatune.app.model.ChaoxingCourseProgress
import com.xatune.app.model.ChaoxingError
import com.xatune.app.model.ChaoxingURLs
import com.xatune.app.model.ScheduleItem
import com.xatune.app.model.ScheduleItemKind
import com.xatune.app.model.ScheduleItemSource
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 学习通设置项快照。 */
data class ChaoxingSettingsState(
    val homeCardEnabled: Boolean = true,
    val taskUpdateNotificationsEnabled: Boolean = true
)

/** 任务列表筛选条件。 */
enum class ChaoxingTaskFilter(val label: String) {
    ALL("全部"),
    UNFINISHED("未完成")
}

/**
 * 学习通（超星）UI 状态。
 * 以账号为维度保存连接状态、课程进度、已同步日程条目、同步进度与错误信息。
 */
data class ChaoxingState(
    val account: String = "",
    val connected: Boolean = false,
    val accountHint: String? = null,
    val syncedAt: Long? = null,
    val syncing: Boolean = false,
    val syncProgress: String? = null,
    val error: String? = null,
    val warnings: List<String> = emptyList(),
    val authExpired: Boolean = false,
    val courses: List<ChaoxingCourseProgress> = emptyList(),
    val scheduleItems: List<ScheduleItem> = emptyList(),
    val settings: ChaoxingSettingsState = ChaoxingSettingsState(),
    val school: String = "",
    val loginBusy: Boolean = false,
    val loginError: String? = null
) {
    /** 未完成任务点总数。 */
    val pendingTaskPoints: Int
        get() = courses.sumOf { it.pendingTaskPoints }

    /** 有未完成任务点的课程，按任务点数量降序、课程名升序。 */
    val pendingCourses: List<ChaoxingCourseProgress>
        get() = courses.filter { it.pendingTaskPoints > 0 }
            .sortedWith(compareByDescending<ChaoxingCourseProgress> { it.pendingTaskPoints }.thenBy { it.courseName })

    /** 已清零任务点的课程。 */
    val completedCourses: List<ChaoxingCourseProgress>
        get() = courses.filter { it.pendingTaskPoints <= 0 }.sortedBy { it.courseName }

    /** 学习通来源的日程/作业/考试/任务点条目，按截止时间排序。 */
    val chaoxingItems: List<ScheduleItem>
        get() = scheduleItems.filter { it.source == ScheduleItemSource.CHAOXING }

    /** 未完成且有明确截止时间的条目（用于首页“即将截止”）。 */
    fun upcomingDeadlines(limit: Int = 3, now: Long = System.currentTimeMillis()): List<ScheduleItem> =
        chaoxingItems.filter {
            !it.isCompleted && it.kind.isDeadlineBased && (it.resolvedDeadline ?: 0L) >= now
        }.sortedBy { it.resolvedDeadline }.take(limit)

    /** 最近一条错误或状态摘要。 */
    val statusSummary: String
        get() = when {
            authExpired -> "已失效"
            connected -> "已连接"
            else -> "未连接"
        }
}

/** 学习通设置项存储（SharedPreferences）。 */
class ChaoxingPreferences(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("xatu_chaoxing_prefs", Context.MODE_PRIVATE)

    var homeCardEnabled: Boolean
        get() = prefs.getBoolean(KEY_HOME_CARD, true)
        set(value) { prefs.edit().putBoolean(KEY_HOME_CARD, value).apply() }

    var taskUpdateNotificationsEnabled: Boolean
        get() = prefs.getBoolean(KEY_TASK_NOTIFICATIONS, true)
        set(value) { prefs.edit().putBoolean(KEY_TASK_NOTIFICATIONS, value).apply() }

    fun school(account: String): String = prefs.getString(schoolKey(account), "").orEmpty()

    fun saveSchool(account: String, school: String) {
        val clean = school.trim()
        prefs.edit().putString(schoolKey(account), clean).apply()
        if (clean.isNotEmpty()) {
            val saved = savedSchools().toMutableList()
            if (clean !in saved) {
                saved.add(0, clean)
                prefs.edit().putStringSet(KEY_SCHOOLS, saved.take(20).toSet()).apply()
            }
        }
    }

    fun savedSchools(): List<String> = prefs.getStringSet(KEY_SCHOOLS, emptySet()).orEmpty().toList()

    private fun schoolKey(account: String): String = "school_$account"

    private companion object {
        const val KEY_HOME_CARD = "chaoxing_home_card_enabled"
        const val KEY_TASK_NOTIFICATIONS = "chaoxing_task_update_notifications"
        const val KEY_SCHOOLS = "chaoxing_saved_schools"
    }
}

/**
 * 学习通（超星）业务控制器：登录凭证、同步、课程任务点、日程导入与设置项。
 *
 * 交给 HelperApp/HelperViewModel 接线时只需持有单例：
 * `ChaoxingController(application, viewModelScope, { state.value.account }, app.scheduleStore, app.chaoxingStore)`，
 * 账号切换时调用 `reload()`。
 */
class ChaoxingController(
    context: Context,
    private val scope: CoroutineScope,
    private val accountProvider: () -> String,
    private val scheduleStore: ScheduleStorage = ScheduleStore(context.applicationContext),
    private val chaoxingStore: ChaoxingStore = ChaoxingStore(context.applicationContext),
    private val credentials: ChaoxingCredentialVault =
        VaultChaoxingCredentials(SecretVault(context.applicationContext)),
    private val service: ChaoxingService = ChaoxingService(),
    private val onDataChanged: () -> Unit = {}
) {
    private val appContext = context.applicationContext
    private val preferences = ChaoxingPreferences(appContext)

    private val _state = MutableStateFlow(ChaoxingState())
    val state: StateFlow<ChaoxingState> = _state.asStateFlow()

    private var syncJob: Job? = null
    private var lastAccount: String = ""

    init {
        reload()
    }

    /** 重新读取当前账号的 Cookie、快照与已同步日程。账号切换后必须调用。 */
    fun reload() {
        val account = accountProvider()
        lastAccount = account
        val snapshot = if (account.isBlank()) null else runCatching { chaoxingStore.snapshot(account) }.getOrNull()
        val cookie = if (account.isBlank()) null else runCatching { credentials.cookie(account) }.getOrNull()
        val items = if (account.isBlank()) emptyList() else runCatching { scheduleStore.items(account) }.getOrDefault(emptyList())
        _state.value = ChaoxingState(
            account = account,
            connected = !cookie.isNullOrBlank(),
            accountHint = snapshot?.accountHint,
            syncedAt = snapshot?.syncedAt,
            courses = snapshot?.courses.orEmpty(),
            warnings = snapshot?.warnings.orEmpty(),
            scheduleItems = items,
            settings = currentSettings(),
            school = preferences.school(account),
            error = null,
            authExpired = false,
            syncing = false,
            syncProgress = null,
            loginBusy = false,
            loginError = null
        )
    }

    /** 当前账号的 Cookie 头，供内置 WebView 使用。 */
    fun cookieHeader(): String? = runCatching { credentials.cookie(accountProvider()) }.getOrNull()

    private fun currentSettings() = ChaoxingSettingsState(
        homeCardEnabled = preferences.homeCardEnabled,
        taskUpdateNotificationsEnabled = preferences.taskUpdateNotificationsEnabled
    )

    // ---------- 登录 ----------

    /** 学校搜索：已保存学校 + 内置建议 + 用户输入。 */
    fun searchSchools(query: String): List<String> {
        val needle = query.trim()
        val source = (preferences.savedSchools() + DEFAULT_SCHOOLS).distinct()
        val matched = if (needle.isEmpty()) source else source.filter { it.contains(needle, ignoreCase = true) }
        val result = matched.toMutableList()
        if (needle.isNotEmpty() && needle !in result) result.add(needle)
        return result
    }

    /** 选择/保存学校（仅作为登录页提示与账号标记，学习通使用统一登录页）。 */
    fun selectSchool(school: String) {
        val account = accountProvider()
        preferences.saveSchool(account, school)
        _state.update { it.copy(school = school.trim()) }
    }

    /** 学习通网页登录地址。 */
    fun loginUrl(): String = ChaoxingURLs.LOGIN_URL

    /**
     * 在网页登录页自动填充学号与密码的脚本（仅在用户点击“用学号密码登录”后注入）。
     * 不保存也不会持久化密码。
     */
    fun passwordPrefillScript(account: String, password: String): String {
        val safeAccount = account.replace("\\", "\\\\").replace("'", "\\'")
        val safePassword = password.replace("\\", "\\\\").replace("'", "\\'")
        return """
            (() => {
              const setValue = (el, value) => {
                if (!el) return;
                const proto = el instanceof HTMLTextAreaElement ? HTMLTextAreaElement.prototype : HTMLInputElement.prototype;
                const setter = Object.getOwnPropertyDescriptor(proto, 'value')?.set;
                setter ? setter.call(el, value) : (el.value = value);
                el.dispatchEvent(new Event('input', { bubbles: true }));
                el.dispatchEvent(new Event('change', { bubbles: true }));
              };
              const user = document.querySelector('input[name="uname"], #uname, input[placeholder*="学号"], input[placeholder*="手机号"]');
              const pass = document.querySelector('input[name="password"], #password, input[type="password"]');
              setValue(user, '$safeAccount');
              setValue(pass, '$safePassword');
            })();
        """.trimIndent()
    }

    /** 从登录页退出后捕获到的 Cookie 是否可用。 */
    suspend fun verifySession(cookieHeader: String): Boolean = withContext(Dispatchers.IO) {
        try {
            service.verifySession(cookieHeader)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
    }

    /** 网页登录完成：保存 Cookie 并立即同步。 */
    suspend fun completeLogin(cookieHeader: String, uidHint: String?) {
        val account = accountProvider()
        if (account.isBlank()) return
        val header = cookieHeader.trim()
        if (header.isEmpty()) {
            _state.update { it.copy(loginBusy = false, loginError = "未获取到有效的学习通 Cookie") }
            return
        }
        credentials.saveCookie(account, header)
        val hint = uidHint?.trim()?.takeIf { it.isNotEmpty() }
        val resolvedHint = hint ?: _state.value.accountHint
        if (hint != null) {
            val snapshot = runCatching { chaoxingStore.snapshot(account) }.getOrNull()
                ?: com.xatune.app.model.ChaoxingAccountSnapshot()
            chaoxingStore.save(account, snapshot.copy(accountHint = hint))
        }
        _state.update {
            it.copy(
                connected = true,
                authExpired = false,
                error = null,
                loginBusy = false,
                loginError = null,
                accountHint = resolvedHint
            )
        }
        sync(force = true)
    }

    /** 粘贴 Cookie 登录：解析 `_uid` 并远程校验后保存同步。 */
    fun loginWithCookie(raw: String) {
        val account = accountProvider()
        if (account.isBlank()) return
        _state.update { it.copy(loginBusy = true, loginError = null, error = null) }
        scope.launch {
            val parsed = ChaoxingCookieHelper.parsePastedCookieHeader(raw)
            if (parsed == null) {
                _state.update {
                    it.copy(loginBusy = false, loginError = "未识别到有效的 _uid Cookie，请确认已复制完整请求头。")
                }
                return@launch
            }
            val valid = verifySession(parsed.cookieHeader)
            if (accountProvider() != account) return@launch
            if (!valid) {
                _state.update {
                    it.copy(loginBusy = false, loginError = "Cookie 无法通过学习通接口校验，请重新获取。")
                }
                return@launch
            }
            completeLogin(parsed.cookieHeader, parsed.uid)
        }
    }

    /** 退出学习通登录。`removeSyncedItems` 为 true 时同时清除已同步的学习通日程。 */
    fun logout(removeSyncedItems: Boolean) {
        val account = accountProvider()
        if (account.isBlank()) return
        syncJob?.cancel()
        syncJob = null
        runCatching { credentials.clearCookie(account) }
        runCatching { chaoxingStore.clear(account) }
        if (removeSyncedItems) {
            runCatching {
                val remaining = scheduleStore.items(account).filterNot { it.source == ScheduleItemSource.CHAOXING }
                scheduleStore.replaceItems(account, remaining)
            }
        }
        val items = runCatching { scheduleStore.items(account) }.getOrDefault(emptyList())
        _state.value = ChaoxingState(
            account = account,
            scheduleItems = items,
            settings = _state.value.settings,
            school = _state.value.school,
            connected = false,
            authExpired = false
        )
    }

    // ---------- 同步 ----------

    /**
     * 同步学习通作业、考试、课程与任务点，并合并进本地日程。
     * `force=false` 时遵循每小时最多自动同步一次的限制。
     */
    fun sync(force: Boolean = true) {
        val account = accountProvider()
        if (account.isBlank()) return
        val current = _state.value
        if (current.syncing) return
        val cookie = runCatching { credentials.cookie(account) }.getOrNull()
        if (cookie.isNullOrBlank()) {
            _state.update {
                it.copy(connected = false, error = ChaoxingError.NotLoggedIn.userMessage, authExpired = false)
            }
            return
        }
        if (!force && !ChaoxingSyncEngine.shouldAutoSync(current.syncedAt)) return

        syncJob?.cancel()
        _state.update {
            it.copy(
                connected = true,
                syncing = true,
                syncProgress = "正在连接学习通…",
                error = null,
                authExpired = false
            )
        }
        syncJob = scope.launch {
            try {
                val existing = scheduleStore.items(account)
                val outcome = withContext(Dispatchers.IO) {
                    ChaoxingSyncEngine.syncAll(
                        cookie = cookie,
                        now = System.currentTimeMillis(),
                        existingItems = existing,
                        previousCourses = current.courses,
                        onProgress = { message -> _state.update { it.copy(syncProgress = message) } },
                        service = service
                    )
                }
                if (accountProvider() != account) return@launch

                val snapshot = outcome.snapshot.copy(
                    accountHint = outcome.snapshot.accountHint ?: _state.value.accountHint
                )
                val merged = scheduleStore.replaceItems(account, outcome.items)
                chaoxingStore.save(account, snapshot)

                val oldById = existing.filter { it.source == ScheduleItemSource.CHAOXING }.associateBy { it.id }
                val changed = merged.count { item ->
                    if (item.source != ScheduleItemSource.CHAOXING || item.isCompleted) return@count false
                    val old = oldById[item.id]
                    old == null || old.deadline != item.deadline ||
                        old.remoteStatusText != item.remoteStatusText ||
                        old.remainingTaskCount != item.remainingTaskCount
                }
                _state.update {
                    it.copy(
                        connected = true,
                        accountHint = snapshot.accountHint,
                        syncedAt = snapshot.syncedAt,
                        courses = snapshot.courses,
                        warnings = snapshot.warnings,
                        syncing = false,
                        syncProgress = null,
                        error = null,
                        authExpired = false,
                        scheduleItems = merged
                    )
                }
                onDataChanged()
                if (changed > 0 && _state.value.settings.taskUpdateNotificationsEnabled) {
                    notifyTaskUpdates(changed)
                }
            } catch (e: CancellationException) {
                _state.update { it.copy(syncing = false, syncProgress = null) }
                throw e
            } catch (e: ChaoxingError.AuthExpired) {
                runCatching { credentials.clearCookie(account) }
                if (accountProvider() != account) return@launch
                _state.update {
                    it.copy(
                        connected = false,
                        authExpired = true,
                        syncing = false,
                        syncProgress = null,
                        error = e.userMessage
                    )
                }
            } catch (e: Exception) {
                if (accountProvider() != account) return@launch
                _state.update {
                    it.copy(
                        syncing = false,
                        syncProgress = null,
                        error = (e as? ChaoxingError)?.userMessage ?: e.message ?: "学习通同步失败"
                    )
                }
            }
        }
    }

    fun clearError() {
        _state.update { it.copy(error = null) }
    }

    /** 清除登录错误提示（重新打开登录页时使用）。 */
    fun clearLoginError() {
        _state.update { it.copy(loginError = null) }
    }

    // ---------- 任务与日程导入 ----------

    /** 刷新已同步日程条目（例如手动修改后）。 */
    fun refreshSchedule() {
        val account = accountProvider()
        if (account.isBlank()) return
        val items = runCatching { scheduleStore.items(account) }.getOrDefault(emptyList())
        _state.update { it.copy(scheduleItems = items) }
    }

    /** 将一条任务/任务点导入（或重新加入）本地日程。手动条目的备注与手动状态由合并引擎保留。 */
    fun importToSchedule(item: ScheduleItem) {
        val account = accountProvider()
        if (account.isBlank()) return
        val now = System.currentTimeMillis()
        val normalized = item.copy(
            source = ScheduleItemSource.CHAOXING,
            updatedAt = now
        )
        val items = runCatching { scheduleStore.upsert(account, normalized, now) }.getOrNull() ?: return
        _state.update { it.copy(scheduleItems = items) }
        onDataChanged()
    }

    /** 将课程未完成任务点汇总加入日程（线上学习条目）。 */
    fun addCourseToSchedule(course: ChaoxingCourseProgress) {
        val now = System.currentTimeMillis()
        val item = ScheduleItem(
            id = "cx-course-${course.courseID}-${course.clazzID}",
            kind = ScheduleItemKind.ONLINE_STUDY,
            title = "${course.courseName} 任务点",
            courseName = course.courseName,
            deadline = null,
            deadlineAnchor = null,
            remainingSecondsAtSync = null,
            remoteStatusText = if (course.pendingTaskPoints > 0) "待完成任务点" else "已完成",
            isAllDay = false,
            location = "学习通",
            remainingTaskCount = course.pendingTaskPoints,
            isCompleted = course.pendingTaskPoints <= 0,
            completedAt = if (course.pendingTaskPoints <= 0) now else null,
            source = ScheduleItemSource.CHAOXING,
            externalID = "course:${course.courseID}-${course.clazzID}",
            sourceURL = course.coursePageURL,
            createdAt = now,
            updatedAt = now
        )
        importToSchedule(item)
    }

    /** 切换任务的本地完成状态。 */
    fun toggleCompleted(item: ScheduleItem) {
        val account = accountProvider()
        if (account.isBlank()) return
        val now = System.currentTimeMillis()
        val items = runCatching { scheduleStore.toggleCompleted(account, item.id, now) }.getOrNull() ?: return
        _state.update { it.copy(scheduleItems = items) }
        onDataChanged()
    }

    // ---------- 设置 ----------

    fun setHomeCardEnabled(enabled: Boolean) {
        preferences.homeCardEnabled = enabled
        _state.update { it.copy(settings = it.settings.copy(homeCardEnabled = enabled)) }
    }

    fun setTaskUpdateNotificationsEnabled(enabled: Boolean) {
        preferences.taskUpdateNotificationsEnabled = enabled
        _state.update { it.copy(settings = it.settings.copy(taskUpdateNotificationsEnabled = enabled)) }
    }

    // ---------- 任务更新通知 ----------

    private fun canNotify(): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) return false
        return NotificationManagerCompat.from(appContext).areNotificationsEnabled()
    }

    @android.annotation.SuppressLint("MissingPermission")
    private fun notifyTaskUpdates(count: Int) {
        if (!canNotify()) return
        runCatching {
            val manager = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            if (Build.VERSION.SDK_INT >= 26) {
                manager?.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_ID,
                        "学习通任务提醒",
                        NotificationManager.IMPORTANCE_DEFAULT
                    ).apply { description = "学习通作业、考试与任务点有更新时提醒" }
                )
            }
            val notification = NotificationCompat.Builder(appContext, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("学习通任务有更新")
                .setContentText("有 $count 项作业/考试/任务点状态或截止时间发生变化")
                .setStyle(NotificationCompat.BigTextStyle().bigText("有 $count 项作业/考试/任务点状态或截止时间发生变化，点击进入学习通同步查看。"))
                .setAutoCancel(true)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .build()
            NotificationManagerCompat.from(appContext).notify(NOTIFICATION_ID, notification)
        }
    }

    private companion object {
        val DEFAULT_SCHOOLS = listOf("重庆交通大学")
        const val CHANNEL_ID = "chaoxing_task_updates"
        const val NOTIFICATION_ID = 0x4348
    }
}
