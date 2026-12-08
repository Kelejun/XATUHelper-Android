package com.xatune.app.ui

import com.xatune.app.data.*
import com.xatune.app.model.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.time.Instant

data class CampusState(
    val account: String = "", val busy: Boolean = false, val error: String? = null,
    val dorm: Dorm? = null, val electric: Electricity? = null, val history: List<DailyBalance> = emptyList(),
    val projects: List<CampusOption> = emptyList(), val areas: List<CampusOption> = emptyList(), val buildings: List<CampusOption> = emptyList(), val rooms: List<CampusOption> = emptyList(),
    val project: CampusOption? = null, val area: CampusOption? = null, val building: CampusOption? = null, val room: CampusOption? = null,
    val promptedClasses: Boolean = true, val promptedExams: Boolean = true,
    val selecting: Boolean = false, val calendar: SchoolCalendar? = null, val reminders: ReminderSettings = ReminderSettings(), val autoElectric: Boolean = true
)

internal interface CampusGateway {
    suspend fun appMode(): AppMode?
    suspend fun campusIdentity(): CampusIdentity
    suspend fun account(): String
    fun isGraduateCasBound(account: String): Boolean
    suspend fun selectedDorm(account: String): Dorm?
    suspend fun electricity(account: String): Electricity?
    suspend fun autoElectricity(account: String): Boolean
    suspend fun reminders(account: String): ReminderSettings
    suspend fun history(account: String, dormKey: String): List<DailyBalance>
    suspend fun calendar(): SchoolCalendar?
    suspend fun originalCalendar(): SchoolCalendar?
    suspend fun applyCorrection(raw: SchoolCalendar): SchoolCalendar
    suspend fun saveCalendarCorrection(imageUrl: String, draft: CalendarCorrection): SchoolCalendar
    suspend fun shouldRefreshCalendar(): Boolean
    suspend fun refreshCalendar(): SchoolCalendar
    suspend fun automaticCalendar(): SchoolCalendar?
    suspend fun projects(account: String): List<CampusOption>
    suspend fun areas(account: String, project: String): List<CampusOption>
    suspend fun buildings(account: String, project: String, area: String, factoryCode: String? = null): List<CampusOption>
    suspend fun rooms(account: String, project: String, area: String, building: String, factoryCode: String? = null): List<CampusOption>
    suspend fun saveDorm(account: String, dorm: Dorm)
    suspend fun clearDorm(account: String)
    suspend fun refreshElectricity(account: String): Electricity
    suspend fun recordElectricity(account: String, value: Electricity)
    suspend fun <T> extra(key: String, type: Class<T>): T?
    suspend fun setExtra(key: String, value: Any?)
}

private class RepositoryCampusGateway(private val repository: CampusRepository) : CampusGateway {
    override suspend fun appMode(): AppMode? = repository.store.appMode()
    override suspend fun campusIdentity(): CampusIdentity = repository.store.campusIdentity()
    override suspend fun account(): String = repository.store.account()
    override fun isGraduateCasBound(account: String): Boolean = repository.isGraduateCasBound(account)
    override suspend fun selectedDorm(account: String): Dorm? = repository.selectedDorm(account)
    override suspend fun electricity(account: String): Electricity? = repository.electricity(account)
    override suspend fun autoElectricity(account: String): Boolean = repository.autoElectricity(account)
    override suspend fun reminders(account: String): ReminderSettings = repository.reminders(account)
    override suspend fun history(account: String, dormKey: String): List<DailyBalance> = repository.store.history(account, dormKey)
    override suspend fun calendar(): SchoolCalendar? = repository.calendar()
    override suspend fun originalCalendar(): SchoolCalendar? = repository.originalCalendar()
    override suspend fun applyCorrection(raw: SchoolCalendar): SchoolCalendar = repository.applyCorrection(raw)
    override suspend fun saveCalendarCorrection(imageUrl: String, draft: CalendarCorrection): SchoolCalendar = repository.saveCalendarCorrection(imageUrl, draft)
    override suspend fun shouldRefreshCalendar(): Boolean = repository.shouldRefreshCalendar()
    override suspend fun refreshCalendar(): SchoolCalendar = repository.refreshCalendar()
    override suspend fun automaticCalendar(): SchoolCalendar? = repository.automaticCalendar()
    override suspend fun projects(account: String): List<CampusOption> = repository.projects(account)
    override suspend fun areas(account: String, project: String): List<CampusOption> = repository.areas(account, project)
    override suspend fun buildings(account: String, project: String, area: String, factoryCode: String?): List<CampusOption> = repository.buildings(account, project, area, factoryCode)
    override suspend fun rooms(account: String, project: String, area: String, building: String, factoryCode: String?): List<CampusOption> = repository.rooms(account, project, area, building, factoryCode)
    override suspend fun saveDorm(account: String, dorm: Dorm) = repository.saveDorm(account, dorm)
    override suspend fun clearDorm(account: String) = repository.clearDorm(account)
    override suspend fun refreshElectricity(account: String): Electricity = repository.refreshElectricity(account)
    override suspend fun recordElectricity(account: String, value: Electricity) = repository.store.record(account, value)
    override suspend fun <T> extra(key: String, type: Class<T>): T? = repository.store.extra(key, type)
    override suspend fun setExtra(key: String, value: Any?) = repository.store.extra(key, value)
}

class CampusController internal constructor(
    private val gateway: CampusGateway,
    private val scope: CoroutineScope,
    private val sync: suspend () -> Unit
) {
    constructor(repository: CampusRepository, scope: CoroutineScope, sync: suspend () -> Unit) :
        this(RepositoryCampusGateway(repository), scope, sync)

    private val mutable = MutableStateFlow(CampusState())
    val state = mutable.asStateFlow()
    private var job: Job? = null
    private var automaticForeground = true
    private var automaticCalendar = false
    fun resumeAutomaticUpdates() { automaticForeground = true }
    fun pauseAutomaticUpdates() { automaticForeground = false; if (automaticCalendar) job?.cancel() }
    suspend fun load() {
        val mode = gateway.appMode()
        val isGraduate = mode == AppMode.CAMPUS && gateway.campusIdentity() == CampusIdentity.GRADUATE
        if (mode == AppMode.STANDALONE) {
            if (state.value.account != STANDALONE_ACCOUNT_ID) job?.cancel()
            val reminders = gateway.reminders(STANDALONE_ACCOUNT_ID)
            val promptedClasses = gateway.extra("promptedClasses:$STANDALONE_ACCOUNT_ID", Boolean::class.javaObjectType) ?: false
            mutable.value = CampusState(
                account = STANDALONE_ACCOUNT_ID,
                reminders = reminders,
                promptedClasses = promptedClasses,
                promptedExams = true
            )
            return
        }
        val account = gateway.account()
        val canUseCas = !isGraduate || gateway.isGraduateCasBound(account)
        if (account != state.value.account) job?.cancel()
        else if (state.value.busy) return
        val dorm = if (canUseCas) gateway.selectedDorm(account) else null
        val value = CampusState(
            account = account,
            dorm = dorm,
            electric = if (canUseCas) gateway.electricity(account) else null,
            history = if (canUseCas) dorm?.let { gateway.history(account, it.key) }.orEmpty() else emptyList(),
            calendar = gateway.calendar(),
            reminders = gateway.reminders(account),
            autoElectric = if (canUseCas) gateway.autoElectricity(account) else false,
            promptedClasses = gateway.extra("promptedClasses:$account", Boolean::class.javaObjectType) ?: false,
            promptedExams = if (isGraduate) true else (gateway.extra("promptedExams:$account", Boolean::class.javaObjectType) ?: false)
        )
        mutable.value = value
        if (canUseCas && account.isNotBlank() && account != "__demo__" && value.autoElectric && dorm != null && value.electric?.checkedAt?.let { Instant.ofEpochMilli(it).atZone(SchoolZone).toLocalDate() } != schoolToday()) refreshElectricity()
    }
    private fun action(block: suspend (String) -> Unit) {
        if (state.value.busy) return
        mutable.update { it.copy(busy = true, error = null) }
        job = scope.launch {
            var account = state.value.account
            try {
                if (account.isBlank()) {
                    val resolved = if (gateway.appMode() == AppMode.STANDALONE) {
                        STANDALONE_ACCOUNT_ID
                    } else {
                        gateway.account()
                    }
                    if (resolved.isBlank()) return@launch
                    account = resolved
                    mutable.update { it.copy(account = resolved) }
                }
                block(account)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (account.isBlank() || state.value.account == account) {
                    mutable.update {
                        it.copy(
                            error = when (e) {
                                is SessionExpired -> "校园服务登录已过期，请到设置重新登录"
                                else -> e.message?.take(160) ?: "操作失败，请重试"
                            }
                        )
                    }
                }
            } finally {
                if (account.isBlank() || state.value.account == account) {
                    mutable.update { it.copy(busy = false) }
                }
            }
        }
    }
    fun acknowledgeReminders(classes: Boolean, enable: Boolean = false, draft: ReminderSettings? = null) = action { account ->
        val kind = if (classes) ReminderPromptKind.CLASSES else ReminderPromptKind.EXAMS
        if (classes) gateway.setExtra("promptedClasses:$account", true)
        else gateway.setExtra("promptedExams:$account", true)
        val settings = ReminderPrompt.apply(state.value.reminders, kind, enable, draft ?: state.value.reminders)
        if (enable) gateway.setExtra("reminders:$account", settings)
        mutable.update {
            it.copy(
                promptedClasses = it.promptedClasses || classes,
                promptedExams = it.promptedExams || !classes,
                reminders = settings
            )
        }
        if (enable) sync()
    }
    fun dismissError() { mutable.update { it.copy(error = null) } }
    private suspend fun canUseCas(account: String): Boolean =
        gateway.campusIdentity() != CampusIdentity.GRADUATE || gateway.isGraduateCasBound(account)

    fun selectDorm() = action { account ->
        if (!canUseCas(account)) throw IllegalStateException("请先绑定统一身份认证")
        val projects = if (account == "__demo__") listOf(CampusOption("p", "示例电费")) else gateway.projects(account)
        if (projects.isEmpty()) throw IllegalStateException("缴费平台未提供电费项目")
        mutable.update { it.copy(selecting = true, projects = projects, areas = emptyList(), buildings = emptyList(), rooms = emptyList(), project = null, area = null, building = null, room = null) }
    }
    fun project(value: CampusOption) = action { account ->
        mutable.update { it.copy(project = value, area = null, building = null, room = null, areas = emptyList(), buildings = emptyList(), rooms = emptyList()) }
        val list = if (account == "__demo__") listOf(CampusOption("a", "示例校区")) else gateway.areas(account, value.id)
        if (list.size == 1) {
            val onlyArea = list.first()
            mutable.update { it.copy(areas = list, area = onlyArea) }
            val buildings = if (account == "__demo__") listOf(CampusOption("b", "9号楼")) else gateway.buildings(account, value.id, onlyArea.id, value.factoryCode)
            mutable.update { it.copy(buildings = buildings) }
        } else {
            mutable.update { it.copy(areas = list) }
        }
    }
    fun area(value: CampusOption) = action { account ->
        val project = state.value.project ?: return@action
        mutable.update { it.copy(area = value, building = null, room = null, buildings = emptyList(), rooms = emptyList()) }
        val list = if (account == "__demo__") listOf(CampusOption("b", "9号楼")) else gateway.buildings(account, project.id, value.id, project.factoryCode)
        mutable.update { it.copy(buildings = list) }
    }
    fun building(value: CampusOption) = action { account ->
        val s = state.value
        val project = s.project ?: return@action
        val area = s.area ?: return@action
        mutable.update { it.copy(building = value, room = null, rooms = emptyList()) }
        val list = if (account == "__demo__") listOf(CampusOption("r", "328")) else gateway.rooms(account, project.id, area.id, value.id, project.factoryCode)
        mutable.update { it.copy(rooms = list) }
    }
    fun room(value: CampusOption) { mutable.update { it.copy(room = value) } }
    fun closeSelector() { if (!state.value.busy) mutable.update { it.copy(selecting = false) } }
    fun bindDorm() = action { account ->
        if (!canUseCas(account)) return@action
        val s = state.value
        val dorm = Dorm(s.project ?: return@action, s.area ?: return@action, s.building ?: return@action, s.room ?: return@action)
        gateway.saveDorm(account, dorm)
        mutable.update { it.copy(dorm = dorm, electric = null, selecting = false, history = gateway.history(account, dorm.key)) }
        sync()
        refreshNow(account)
    }
    private suspend fun refreshNow(account: String) {
        if (!canUseCas(account)) return
        val dorm = gateway.selectedDorm(account) ?: return
        val value = if (account == "__demo__") Electricity(dorm, "68.50", System.currentTimeMillis()).also { gateway.setExtra("electric:$account", it); gateway.recordElectricity(account, it) } else gateway.refreshElectricity(account)
        val history = gateway.history(account, dorm.key)
        currentCoroutineContext().ensureActive()
        if (state.value.account == account && state.value.dorm == dorm) mutable.update { it.copy(electric = value, history = history) }
        sync()
    }
    fun refreshElectricity() = action(::refreshNow)
    fun unbind() = action { account -> gateway.clearDorm(account); mutable.update { it.copy(dorm = null, electric = null, history = emptyList()) }; sync() }
    fun autoElectric(enabled: Boolean) = action { account -> gateway.setExtra("autoElectric:$account", enabled); mutable.update { it.copy(autoElectric = enabled) } }
    fun saveReminders(settings: ReminderSettings) = action { account ->
        gateway.setExtra("reminders:$account", settings)
        mutable.update { it.copy(reminders = settings) }
        sync()
    }
    suspend fun originalCalendar() = gateway.originalCalendar()
    fun saveCalendarCorrection(url: String, draft: CalendarCorrection, saved: () -> Unit) = action {
        val result = gateway.saveCalendarCorrection(url, draft)
        mutable.update { it.copy(calendar = result) }
        sync()
        saved()
    }
    fun calendar(force: Boolean = false) = action { account ->
        if (!force && !automaticForeground) return@action
        val cached = state.value.calendar
        val reduced = gateway.extra("reduceAcademicRefreshFrequency", Boolean::class.javaObjectType) == true
        if (!force && reduced && cached != null && System.currentTimeMillis() - cached.fetchedAt < 7L * 86_400_000) return@action
        if (!force && !reduced && account != "__demo__" && !gateway.shouldRefreshCalendar()) return@action
        val result = if (account == "__demo__") {
            val year = schoolToday().year
            SchoolCalendar("示例校历", CalendarParser.index, "demo://calendar", "", "示例数据，仅用于预览。", listOf(SemesterSpan("第一学期", "$year-09-01", "${year + 1}-01-20"), SemesterSpan("第二学期", "${year + 1}-02-20", "${year + 1}-07-10")), System.currentTimeMillis(), "${year + 1}-08-29").also { gateway.setExtra("schoolCalendar", it) }.let { gateway.applyCorrection(it) }
        } else if (force || reduced) gateway.refreshCalendar() else {
            automaticCalendar = true
            try {
                InformationRefreshGate.waitForSlot()
                if (!automaticForeground) return@action
                gateway.automaticCalendar() ?: return@action
            } finally { automaticCalendar = false }
        }
        mutable.update { it.copy(calendar = result) }; sync()
    }
}
