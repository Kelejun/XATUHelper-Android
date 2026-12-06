package com.xatune.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.xatune.app.BuildConfig
import com.xatune.app.data.*
import com.xatune.app.model.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.time.LocalDate

private const val LOGIN_FAILURE_WEB_NOTICE = "登录失败：可能是因为密码错误、触发验证码等原因"
private const val LOCAL_DEFAULT_SEMESTER_ID = "local-default"

data class AcademicUi(val data: AcademicSnapshot? = null, val loading: Boolean = false, val error: String? = null, val needsLogin: Boolean = false)
fun academicKey(kind: AcademicKind, scope: String) = "${kind.name}:$scope"

data class UiState(
    val academic: Map<String, AcademicUi> = emptyMap(), val notice: AcademicNotice? = null, val allGrades: Boolean = false,
    val reducedInformationUpdates: Boolean = false, val gradeRevision: Int = 0, val showWeekend: Boolean = true, val hideRemoteCourses: Boolean = true, val showDiagnostics: Boolean = false, val currentSemester: String = "",
    val edits: List<TimetableEdit> = emptyList(), val pendingEdits: Map<String, List<Int>> = emptyMap(), val baseTable: Timetable? = null,
    val currentTable: Timetable? = null, val starting: Boolean = true, val account: String = "", val table: Timetable? = null,
    val semesters: List<Semester> = emptyList(), val selectedSemester: String = "", val kind: TableKind = TableKind.STUDENT,
    val week: Int = 1, val busy: Boolean = false, val error: String? = null,
    val webAccount: String = "", val needsLogin: Boolean = false, val showWebLogin: Boolean = false, val webLoginNotice: String? = null, val demo: Boolean = false,
    val peerTimetables: List<PeerTimetable> = emptyList(),
    val selectedParticipantIds: List<String> = listOf(TimetableMemberID.SELF_ID),
    val appMode: AppMode = AppMode.UNAUTHENTICATED,
    val academicSupportStatus: AcademicSupportStatus = AcademicSupportStatus.UNKNOWN,
    val probingAcademic: Boolean = false,
    val academicUnsupportedBanner: String? = null,
    val periodSchedule: PeriodScheduleConfig = PeriodScheduleConfig.xatuDefault,
    val standaloneSchoolName: String? = null,
    val standaloneSemesters: List<StandaloneSemester> = emptyList(),
    val lastImportedSchoolId: String? = null
) {
    val isStandalone: Boolean get() = appMode == AppMode.STANDALONE
    val isAcademicUnsupported: Boolean get() = appMode == AppMode.CAMPUS && !demo && academicSupportStatus == AcademicSupportStatus.UNSUPPORTED
    val canUseLocalTimetableImport: Boolean get() = isStandalone || isAcademicUnsupported
    val hasOfficialAcademicData: Boolean
        get() = semesters.any { !it.id.startsWith("local-") } || (selectedSemester.isNotBlank() && !selectedSemester.startsWith("local-"))
}

typealias UpdateUi = AppUpdateState

class HelperViewModel(
    private val repository: TimetableRepository,
    private val campusRepository: CampusRepository? = null,
    private val updates: AppUpdateRepository? = null,
    private val peerStore: PeerTimetableStorage = InMemoryPeerTimetableStore(),
    private val updateSchedule: suspend () -> Unit = {},
    private val standaloneStore: StandaloneTimetableStorage = InMemoryStandaloneTimetableStore(),
    private val onLogoutCleanup: () -> Unit = {},
    private val syncSystems: suspend () -> Unit = {}
) : ViewModel() {
    val updateState = updates?.state ?: MutableStateFlow(UpdateUi()).asStateFlow()
    private var updateJob: Job? = null
    init { viewModelScope.launch { updates?.initialize() } }
    fun dismissUpdate() { updates?.dismissOffer() }
    fun checkUpdates(manual: Boolean = false) {
        val updater = updates ?: return
        if (updateJob?.isActive == true) return
        updateJob = viewModelScope.launch { updater.check(manual) }
    }
    private fun updateSettings(change: (UpdateSettings) -> UpdateSettings) {
        viewModelScope.launch { updates?.configure(change) }
    }
    fun updateChannel(channel: UpdateChannel) = updateSettings {
        val server = if (channel == UpdateChannel.PRERELEASE && it.server == UpdateServer.API) UpdateServer.GITHUB else it.server
        it.copy(channel = channel, server = server)
    }
    fun updateServer(server: UpdateServer) = updateSettings { it.copy(server = server) }
    fun updateRepositoryUrl(url: String) = updateSettings { it.copy(repositoryUrl = url) }
    fun automaticUpdates(enabled: Boolean) {
        viewModelScope.launch { updates?.configure { it.copy(automatic = enabled) }; updateSchedule() }
    }
    private val mutable = MutableStateFlow(UiState())
    val state = mutable.asStateFlow()
    val campus = campusRepository?.let { CampusController(it, viewModelScope, syncSystems) }
    val destination = MutableStateFlow<String?>(null)
    fun webSessionExpired() { mutable.update { it.copy(needsLogin = true) } }
    fun browserClosed() { viewModelScope.launch { repository.saveBrowserCookies(); campus?.load(); runCatching { syncSystems() } } }
    fun openDestination(page: String?) { if (page != null) destination.value = page }
    fun consumeDestination() { destination.value = null }
    fun resume() {
        automaticForeground = true
        if (state.value.isStandalone) {
            if (state.value.starting) return
            viewModelScope.launch { campus?.load(); runCatching { syncSystems() } }
            return
        }
        campus?.resumeAutomaticUpdates()
        if (state.value.starting) return
        viewModelScope.launch { campus?.load(); runCatching { syncSystems() }; startAutomaticUpdates() }
    }
    fun pauseAutomaticUpdates() { automaticForeground = false; campus?.pauseAutomaticUpdates(); automaticJob?.cancel(); planSyncJob?.cancel(); automaticAcademicKeys.toList().forEach { academicJobs[it]?.cancel() } }
    private var automaticForeground = true
    private var automaticJob: Job? = null
    private var planSyncJob: Job? = null
    private var automaticFlow = false
    private var planAttemptedInFlow = false
    fun reducedInformationUpdates(enabled: Boolean) {
        mutable.update { it.copy(reducedInformationUpdates = enabled) }
        viewModelScope.launch { repository.store.extra("reduceAcademicRefreshFrequency", enabled); automaticJob?.cancelAndJoin(); startAutomaticUpdates() }
    }
    private suspend fun refreshTerms(): List<RefreshTerm> {
        val s = state.value
        val current = repository.store.baseTable(s.account, s.currentSemester, TableKind.STUDENT)
        return InformationRefreshPolicy.terms(campusRepository?.scheduleCalendars().orEmpty(), repository.store.semesters(), current?.monday ?: repository.store.monday(s.account, s.currentSemester))
    }
    private suspend fun informationStale(kind: InformationKind, at: Long?) = InformationRefreshPolicy.stale(kind, if (kind == InformationKind.PLAN && state.value.academic[academicKey(AcademicKind.PLAN, "all")]?.data?.plan?.sections?.isEmpty() == true) null else at, state.value.reducedInformationUpdates, refreshTerms())
    private fun startAutomaticUpdates() {
        val s = state.value
        if (!automaticForeground || campusRepository == null || s.isStandalone || s.account.isBlank() || s.demo || automaticJob?.isActive == true) return
        automaticJob = viewModelScope.launch {
            automaticFlow = true; planAttemptedInFlow = false
            try {
                if (state.value.isAcademicUnsupported) {
                    if (!state.value.reducedInformationUpdates && campusRepository.shouldRefreshCalendar()) {
                        InformationRefreshGate.waitForSlot()
                        runCatching { campusRepository.automaticCalendar() }.onFailure { if (it is CancellationException) throw it }
                        campus?.load(); syncSystems()
                    }
                    return@launch
                }
                if (state.value.academicSupportStatus == AcademicSupportStatus.UNKNOWN && state.value.table == null && !state.value.probingAcademic) {
                    probeAcademicNow(s.account, uiEpoch, notifyIfUnsupported = true)
                    if (state.value.isAcademicUnsupported) {
                        if (!state.value.reducedInformationUpdates && campusRepository.shouldRefreshCalendar()) {
                            InformationRefreshGate.waitForSlot()
                            runCatching { campusRepository.automaticCalendar() }.onFailure { if (it is CancellationException) throw it }
                            campus?.load(); syncSystems()
                        }
                        return@launch
                    }
                }
                val account = s.account
                val term = s.currentSemester.ifBlank { repository.store.currentSemester(account) }
                val gradeScope = if (s.allGrades) "all" else term
                suspend fun at(kind: InformationKind): Long? = when (kind) {
                    InformationKind.TIMETABLE -> repository.store.baseTable(account, term, TableKind.STUDENT)?.fetchedAt
                    else -> repository.store.academic(account, AcademicKind.valueOf(kind.name), if (kind == InformationKind.PLAN) "all" else if (kind == InformationKind.GRADES) gradeScope else term)?.takeUnless { kind == InformationKind.PLAN && it.plan?.sections.isNullOrEmpty() }?.fetchedAt
                }
                val kinds = if (s.reducedInformationUpdates) {
                    InformationKind.entries.filter { informationStale(it, at(it)) }.maxByOrNull { kind -> at(kind)?.let { (System.currentTimeMillis() - it).toDouble() / (kind.hours * 3_600_000) } ?: Double.MAX_VALUE }?.let(::listOf).orEmpty()
                } else listOf(InformationKind.TIMETABLE, InformationKind.GRADES, InformationKind.EXAMS, InformationKind.PLAN)
                for (kind in kinds) {
                    ensureActive()
                    if (state.value.account != account || state.value.demo) return@launch
                    if (!informationStale(kind, at(kind))) continue
                    if (kind == InformationKind.TIMETABLE) {
                        InformationRefreshGate.waitForSlot()
                        if (!informationStale(kind, at(kind)) || state.value.busy) continue
                        try {
                            val before = state.value
                            val table = repository.refresh(account, term, TableKind.STUDENT)
                            if (state.value.account != account) return@launch
                            if (before.selectedSemester == term && before.kind == TableKind.STUDENT) accept(table)
                            else { warmCurrentTable(); repository.store.select(account, before.selectedSemester, before.kind); mutable.update { it.copy(semesters = repository.store.semesters()) }; syncSystems() }
                        } catch (e: CancellationException) { throw e } catch (_: Exception) { }
                    } else {
                        val academicKind = AcademicKind.valueOf(kind.name)
                        val scope = if (kind == InformationKind.PLAN) "all" else if (kind == InformationKind.GRADES) gradeScope else term
                        if (kind == InformationKind.PLAN) planAttemptedInFlow = true
                        loadAcademic(academicKind, scope)
                        academicJobs[academicKey(academicKind, scope)]?.join()
                    }
                }
                syncPendingPlan()
                if (!state.value.reducedInformationUpdates && campusRepository.shouldRefreshCalendar()) {
                    InformationRefreshGate.waitForSlot()
                    runCatching { campusRepository.automaticCalendar() }.onFailure { if (it is CancellationException) throw it }
                    campus?.load(); syncSystems()
                }
            } finally { automaticFlow = false }
        }
    }
    private suspend fun syncPendingPlan() {
        val s = state.value
        if (!automaticForeground || s.isStandalone || s.isAcademicUnsupported || s.demo || s.reducedInformationUpdates || planAttemptedInFlow || repository.store.extra("academic.pendingPlan:${s.account}", Boolean::class.javaObjectType) != true) return
        planAttemptedInFlow = true
        InformationRefreshGate.waitForSlot()
        if (!automaticForeground || state.value.account != s.account || state.value.reducedInformationUpdates) return
        loadAcademic(AcademicKind.PLAN, "all", true, forceCatalog = false)
        automaticAcademicKeys.add(academicKey(AcademicKind.PLAN, "all"))
        academicJobs[academicKey(AcademicKind.PLAN, "all")]?.join()
    }
    private fun planAfterGrades() {
        if (automaticFlow || planSyncJob?.isActive == true) return
        planSyncJob = viewModelScope.launch { syncPendingPlan() }
    }
    private var uiEpoch = 0L
    private var academicProbeJob: Job? = null
    private fun resetSessionWork() {
        uiEpoch++
        repository.invalidateSession()
        request?.cancel()
        academicProbeJob?.cancel()
        academicProbeJob = null
        cancelAcademic()
        mutable.update { it.copy(busy = false, probingAcademic = false, notice = null, academicUnsupportedBanner = null) }
    }
    private var request: Job? = null
    private val academicJobs = mutableMapOf<String, Job>()
    private val automaticAcademicKeys = mutableSetOf<String>()
    init {
        request = viewModelScope.launch {
            try {
                val savedMode = repository.store.appMode()
                val showWeekend = repository.store.extra("showWeekend", Boolean::class.javaObjectType) ?: true
                val hideRemoteCourses = repository.store.extra("hideRemoteCourses", Boolean::class.javaObjectType) ?: true
                val showDiagnostics = repository.store.extra("showDiagnostics", Boolean::class.javaObjectType) ?: false
                val reducedUpdates = repository.store.extra("reduceAcademicRefreshFrequency", Boolean::class.javaObjectType) ?: false
                val lastSchoolId = repository.store.extra("universal.lastImportedSchoolId", String::class.java)

                if (savedMode == AppMode.STANDALONE) {
                    val workspace = loadOrCreateStandaloneWorkspace()
                    publishStandaloneWorkspace(
                        workspace = workspace,
                        showWeekend = showWeekend,
                        hideRemoteCourses = hideRemoteCourses,
                        showDiagnostics = showDiagnostics,
                        reducedInformationUpdates = reducedUpdates,
                        lastImportedSchoolId = lastSchoolId
                    )
                    campus?.load()
                    runCatching { syncSystems() }
                    return@launch
                }

                Periods.current = PeriodScheduleConfig.xatuDefault
                repository.initialize()
                // Production updates must not reopen a sample account saved by an older debug build.
                if (!BuildConfig.DEMO_ENABLED && repository.store.account() == "__demo__") repository.logout()
                if (savedMode == AppMode.UNAUTHENTICATED) {
                    mutable.value = UiState(
                        starting = false,
                        appMode = AppMode.UNAUTHENTICATED,
                        periodSchedule = PeriodScheduleConfig.xatuDefault,
                        showWeekend = showWeekend,
                        hideRemoteCourses = hideRemoteCourses,
                        showDiagnostics = showDiagnostics,
                        reducedInformationUpdates = reducedUpdates,
                        lastImportedSchoolId = lastSchoolId
                    )
                    return@launch
                }

                val account = repository.store.account()
                val savedAcademicStatus = repository.store.academicSupportStatus()
                val (semester, kind) = repository.store.selection()
                val storedSemesters = repository.store.semesters()
                val hasOfficialTable = storedSemesters.any { !it.id.startsWith("local-") } || (semester.isNotBlank() && !semester.startsWith("local-"))
                var resolvedAcademicStatus = if (hasOfficialTable && savedAcademicStatus != AcademicSupportStatus.SUPPORTED) {
                    repository.store.setAcademicSupportStatus(AcademicSupportStatus.SUPPORTED)
                    AcademicSupportStatus.SUPPORTED
                } else {
                    savedAcademicStatus
                }
                var effectiveSemester = semester
                var effectiveSemesters = storedSemesters
                var base = repository.store.baseTable(account, effectiveSemester, kind)
                val demo = account == "__demo__" && BuildConfig.DEMO_ENABLED
                val hasCampusSession = account.isNotBlank() && (
                    base != null ||
                        effectiveSemester.isNotBlank() ||
                        (savedMode == AppMode.CAMPUS && (repository.hasSavedSession(account) || resolvedAcademicStatus == AcademicSupportStatus.UNSUPPORTED))
                    )
                val resolvedMode = if (hasCampusSession) AppMode.CAMPUS else AppMode.UNAUTHENTICATED
                if (resolvedMode == AppMode.CAMPUS && savedMode == null) {
                    repository.store.setAppMode(AppMode.CAMPUS)
                }
                if (resolvedMode == AppMode.CAMPUS && resolvedAcademicStatus == AcademicSupportStatus.UNSUPPORTED && base == null) {
                    val localTable = ensureLocalDefaultTimetable(account)
                    base = localTable
                    effectiveSemester = localTable.semester.id
                    effectiveSemesters = repository.store.semesters()
                }
                val edits = if (kind == TableKind.STUDENT && effectiveSemester.isNotBlank()) repository.store.edits(account, effectiveSemester) else emptyList()
                val edited = base?.let { editTimetable(it, edits) }
                val table = edited?.table
                val peers = if (demo || account.isBlank() || effectiveSemester.isBlank()) emptyList() else withContext(Dispatchers.IO) { peerStore.peers(account, effectiveSemester) }
                mutable.value = UiState(
                    starting = false,
                    account = account,
                    table = table,
                    baseTable = base,
                    edits = edits,
                    pendingEdits = edited?.pending.orEmpty(),
                    semesters = effectiveSemesters,
                    selectedSemester = effectiveSemester,
                    kind = kind,
                    week = table?.let { weekOf(LocalDate.parse(it.monday), schoolToday()) } ?: 1,
                    demo = demo,
                    currentSemester = repository.store.currentSemester(account).ifBlank { effectiveSemester },
                    reducedInformationUpdates = reducedUpdates,
                    showWeekend = showWeekend,
                    hideRemoteCourses = hideRemoteCourses,
                    showDiagnostics = showDiagnostics,
                    peerTimetables = peers,
                    selectedParticipantIds = listOf(TimetableMemberID.SELF_ID),
                    appMode = resolvedMode,
                    academicSupportStatus = resolvedAcademicStatus,
                    periodSchedule = PeriodScheduleConfig.xatuDefault,
                    lastImportedSchoolId = lastSchoolId
                )
                warmCurrentTable()
                warmExams()
                warmPlan()
                campus?.load()
                runCatching { syncSystems() }
                // Cache first. Avoid login requests on every screen or process restart.
                startAutomaticUpdates()
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { mutable.update { it.copy(starting = false, error = message(e)) } }
        }
    }
    private fun message(e: Exception) = when (e) {
        is java.net.UnknownHostException -> "无法连接学校服务器，请检查网络；已保存的课表仍可离线查看。"
        is java.net.SocketTimeoutException -> "学校服务器响应超时，请稍后重试。"
        is javax.net.ssl.SSLException -> "无法验证学校服务器的安全连接，请稍后重试或使用网页登录。"
        else -> e.message?.take(200) ?: "操作失败，请重试"
    }
    private fun action(block: suspend () -> Unit) {
        if (mutable.value.busy) return
        mutable.update { it.copy(busy = true, error = null) }
        val version = uiEpoch
        request = viewModelScope.launch {
            try { block() } catch (e: CancellationException) { throw e }
            catch (e: AcademicUnsupported) {
                if (uiEpoch == version) handleAcademicUnsupportedError(mutable.value.account, notify = true)
            }
            catch (e: WebLoginRequired) { if (uiEpoch == version) mutable.update { it.copy(showWebLogin = true, webLoginNotice = null, webAccount = it.webAccount.ifBlank { it.account }) } }
            catch (e: SessionExpired) { if (uiEpoch == version) mutable.update { it.copy(needsLogin = true, error = message(e)) } }
            catch (e: Exception) { if (uiEpoch == version) mutable.update { it.copy(error = message(e)) } }
            finally { if (uiEpoch == version) mutable.update { it.copy(busy = false) } }
        }
    }
    private fun cancelAcademic() {
        val foreground = automaticForeground
        pauseAutomaticUpdates()
        automaticForeground = foreground
        if (foreground) campus?.resumeAutomaticUpdates()
        gradeRefreshPending = false
        academicJobs.values.forEach { it.cancel() }
        academicJobs.clear()
    }
    private suspend fun openWebAfterLoginFailure(account: String, version: Long) {
        runCatching { repository.beginWebLogin() }
        if (uiEpoch == version) {
            mutable.update {
                it.copy(
                    showWebLogin = true,
                    webAccount = account.ifBlank { it.webAccount.ifBlank { it.account } },
                    webLoginNotice = LOGIN_FAILURE_WEB_NOTICE,
                    error = null
                )
            }
        }
    }
    fun login(account: String, password: String) {
        if (account.isBlank() || password.isEmpty()) { mutable.update { it.copy(error = "请填写学号和密码") }; return }
        resetSessionWork()
        val trimmed = account.trim()
        mutable.update { it.copy(webAccount = trimmed, webLoginNotice = null, busy = true, error = null) }
        val version = uiEpoch
        request = viewModelScope.launch {
            try {
                repository.login(trimmed, password)
                if (uiEpoch != version) return@launch
                enterCampusAfterCasLogin(trimmed, version)
            } catch (e: CancellationException) {
                throw e
            } catch (e: PostAuthParseFailure) {
                if (uiEpoch == version) mutable.update { it.copy(showWebLogin = false, webLoginNotice = null, error = message(e)) }
            } catch (e: Exception) {
                openWebAfterLoginFailure(trimmed, version)
            } finally {
                if (uiEpoch == version) mutable.update { it.copy(busy = false) }
            }
        }
    }
    private fun parseMonday(text: String): LocalDate? = if (text.isBlank()) null else runCatching { LocalDate.parse(text) }.getOrElse { throw IllegalArgumentException("日期格式应为 yyyy-MM-dd，例如 2026-09-07") }
    fun finishWeb() {
        if (mutable.value.busy) return
        val account = mutable.value.webAccount.trim().ifBlank { mutable.value.account }
        mutable.update { it.copy(showWebLogin = false, webLoginNotice = null, busy = true, error = null) }
        val version = uiEpoch
        request = viewModelScope.launch {
            try {
                repository.completeWebLogin(account)
                if (uiEpoch != version) return@launch
                val resolvedAccount = account.ifBlank { repository.store.account() }
                enterCampusAfterCasLogin(resolvedAccount, version)
            } catch (e: CancellationException) {
                throw e
            } catch (e: ParseFailure) {
                if (uiEpoch == version) mutable.update { it.copy(showWebLogin = false, webLoginNotice = null, error = message(e)) }
            } catch (e: Exception) {
                openWebAfterLoginFailure(account, version)
            } finally {
                if (uiEpoch == version) mutable.update { it.copy(busy = false) }
            }
        }
    }

    private suspend fun enterCampusAfterCasLogin(account: String, version: Long) {
        currentCoroutineContext().ensureActive()
        Periods.current = PeriodScheduleConfig.xatuDefault
        val (semester, kind) = repository.store.selection()
        val base = if (semester.isNotBlank()) repository.store.baseTable(account, semester, kind) else null
        val edits = if (kind == TableKind.STUDENT && semester.isNotBlank()) repository.store.edits(account, semester) else emptyList()
        val edited = base?.let { editTimetable(it, edits) }
        val table = edited?.table
        val semesters = repository.store.semesters()
        val currentSemester = repository.store.currentSemester(account).ifBlank { semester }
        val peers = if (account.isBlank() || semester.isBlank()) emptyList() else withContext(Dispatchers.IO) { peerStore.peers(account, semester) }
        mutable.update { prev ->
            val sameAccount = prev.account == account
            prev.copy(
                starting = false,
                appMode = AppMode.CAMPUS,
                academicSupportStatus = AcademicSupportStatus.UNKNOWN,
                probingAcademic = false,
                academicUnsupportedBanner = null,
                account = account,
                webAccount = account,
                table = table,
                baseTable = base,
                currentTable = if (sameAccount) prev.currentTable else table,
                edits = edits,
                pendingEdits = edited?.pending.orEmpty(),
                semesters = semesters,
                selectedSemester = semester,
                currentSemester = currentSemester,
                kind = kind,
                week = table?.let { weekOf(LocalDate.parse(it.monday), schoolToday()) } ?: 1,
                needsLogin = false,
                showWebLogin = false,
                webLoginNotice = null,
                error = null,
                demo = false,
                academic = if (sameAccount) prev.academic else emptyMap(),
                allGrades = if (sameAccount) prev.allGrades else false,
                peerTimetables = peers,
                selectedParticipantIds = listOf(TimetableMemberID.SELF_ID),
                periodSchedule = PeriodScheduleConfig.xatuDefault,
                standaloneSchoolName = null,
                standaloneSemesters = emptyList()
            )
        }
        campus?.load()
        runCatching { syncSystems() }
        startAcademicProbe(account, version, notifyIfUnsupported = true)
    }

    private fun startAcademicProbe(account: String, version: Long, notifyIfUnsupported: Boolean) {
        academicProbeJob?.cancel()
        academicProbeJob = viewModelScope.launch {
            probeAcademicNow(account, version, notifyIfUnsupported)
        }
    }

    fun retryAcademicDetection() {
        val s = state.value
        if (s.demo || s.isStandalone || s.account.isBlank() || s.probingAcademic) return
        val version = uiEpoch
        val account = s.account
        mutable.update { it.copy(academicSupportStatus = AcademicSupportStatus.UNKNOWN, academicUnsupportedBanner = null, error = null) }
        viewModelScope.launch {
            repository.store.setAcademicSupportStatus(AcademicSupportStatus.UNKNOWN)
            probeAcademicNow(account, version, notifyIfUnsupported = true)
        }
    }

    private suspend fun probeAcademicNow(account: String, version: Long, notifyIfUnsupported: Boolean) {
        if (account.isBlank() || uiEpoch != version || state.value.probingAcademic) return
        mutable.update { it.copy(probingAcademic = true, error = null) }
        try {
            val table = repository.probeAcademic(account)
            if (uiEpoch != version || state.value.account != account) return
            accept(table, academicStatus = AcademicSupportStatus.SUPPORTED)
        } catch (e: CancellationException) {
            throw e
        } catch (e: AcademicUnsupported) {
            if (uiEpoch != version || state.value.account != account) return
            handleAcademicUnsupportedError(account, notify = notifyIfUnsupported)
        } catch (e: ParseFailure) {
            if (uiEpoch != version || state.value.account != account) return
            if (state.value.hasOfficialAcademicData) {
                mutable.update { it.copy(error = message(e)) }
            } else {
                handleAcademicUnsupportedError(account, notify = notifyIfUnsupported)
            }
        } catch (e: Exception) {
            if (uiEpoch != version || state.value.account != account) return
            if (!state.value.isAcademicUnsupported) {
                mutable.update { it.copy(error = message(e)) }
            }
        } finally {
            if (uiEpoch == version) mutable.update { it.copy(probingAcademic = false) }
        }
    }

    private suspend fun handleAcademicUnsupportedError(account: String, notify: Boolean) {
        if (state.value.hasOfficialAcademicData) {
            mutable.update { it.copy(error = "本科教务暂时无法访问，请稍后重试") }
            return
        }
        val wasUnsupported = state.value.academicSupportStatus == AcademicSupportStatus.UNSUPPORTED
        repository.store.setAcademicSupportStatus(AcademicSupportStatus.UNSUPPORTED)
        val localTable = ensureLocalDefaultTimetable(account)
        val edits = repository.store.edits(account, localTable.semester.id)
        val edited = editTimetable(localTable, edits)
        val semesters = repository.store.semesters()
        val peers = withContext(Dispatchers.IO) { peerStore.peers(account, localTable.semester.id) }
        mutable.update { prev ->
            prev.copy(
                academicSupportStatus = AcademicSupportStatus.UNSUPPORTED,
                academicUnsupportedBanner = if (notify && !wasUnsupported) {
                    "课表、考试和成绩暂未适配研究生教务，电费、图书馆等功能可正常使用"
                } else prev.academicUnsupportedBanner,
                error = null,
                table = edited.table,
                baseTable = localTable,
                currentTable = edited.table,
                edits = edits,
                pendingEdits = edited.pending,
                semesters = semesters,
                selectedSemester = localTable.semester.id,
                currentSemester = localTable.semester.id,
                kind = TableKind.STUDENT,
                week = weekOf(LocalDate.parse(edited.table.monday), schoolToday()),
                peerTimetables = peers,
                selectedParticipantIds = normalizeParticipants(peers, prev.selectedParticipantIds)
            )
        }
        runCatching { syncSystems() }
    }

    private suspend fun ensureLocalDefaultTimetable(account: String): Timetable {
        val (selectedId, _) = repository.store.selection()
        val targetId = selectedId.ifBlank { LOCAL_DEFAULT_SEMESTER_ID }
        repository.store.baseTable(account, targetId, TableKind.STUDENT)?.let { existing ->
            if (repository.store.semesters().isEmpty()) {
                repository.store.semesters(listOf(existing.semester))
            }
            return existing
        }
        val semester = Semester(targetId, "当前学期")
        val monday = mondayOf(schoolToday()).toString()
        val table = Timetable(
            account = account,
            semester = semester,
            kind = TableKind.STUDENT,
            courses = emptyList(),
            unitCount = PeriodScheduleConfig.xatuDefault.periodCount,
            monday = monday,
            fetchedAt = System.currentTimeMillis(),
            includesHiddenCourses = true
        )
        repository.store.save(table)
        repository.store.extra("current:$account", semester.id)
        if (repository.store.semesters().isEmpty()) {
            repository.store.semesters(listOf(semester))
        }
        repository.store.select(account, semester.id, TableKind.STUDENT)
        return table
    }

    fun dismissAcademicUnsupportedBanner() {
        mutable.update { it.copy(academicUnsupportedBanner = null) }
    }
    fun closeWeb() { mutable.update { it.copy(showWebLogin = false, webLoginNotice = null) } }
    fun webError(message: String) { mutable.update { it.copy(error = message) } }
    private suspend fun loadOrCreateStandaloneWorkspace(): StandaloneWorkspace = withContext(Dispatchers.IO) {
        val loaded = standaloneStore.load()
        val normalized = (loaded ?: StandaloneWorkspace.initial()).normalized()
        if (loaded == null || loaded != normalized) {
            standaloneStore.save(normalized)
        }
        normalized
    }

    private suspend fun publishStandaloneWorkspace(
        workspace: StandaloneWorkspace,
        showWeekend: Boolean = state.value.showWeekend,
        hideRemoteCourses: Boolean = state.value.hideRemoteCourses,
        showDiagnostics: Boolean = state.value.showDiagnostics,
        reducedInformationUpdates: Boolean = state.value.reducedInformationUpdates,
        lastImportedSchoolId: String? = state.value.lastImportedSchoolId,
        preserveWeek: Int? = null
    ) {
        val normalized = workspace.normalized()
        Periods.current = normalized.periodSchedule
        val current = normalized.selectedSemester
        val base = current.toBaseTimetable(normalized.periodSchedule.periodCount)
        val edits = repository.store.edits(STANDALONE_ACCOUNT_ID, base.semester.id)
        val edited = editTimetable(base, edits)
        val table = edited.table
        val peers = withContext(Dispatchers.IO) { peerStore.peers(STANDALONE_ACCOUNT_ID, base.semester.id) }
        val resolvedWeek = preserveWeek?.coerceIn(1, 30)
            ?: weekOf(LocalDate.parse(table.monday), schoolToday())
        mutable.update { prev ->
            val sameSemester = prev.isStandalone && prev.selectedSemester == base.semester.id
            val nextSelected = normalizeParticipants(
                peers,
                if (sameSemester) prev.selectedParticipantIds else listOf(TimetableMemberID.SELF_ID)
            )
            prev.copy(
                starting = false,
                appMode = AppMode.STANDALONE,
                account = STANDALONE_ACCOUNT_ID,
                webAccount = "",
                demo = false,
                needsLogin = false,
                showWebLogin = false,
                webLoginNotice = null,
                error = null,
                notice = null,
                academic = emptyMap(),
                currentTable = table,
                table = table,
                baseTable = base,
                edits = edits,
                pendingEdits = edited.pending,
                semesters = normalized.semesters.map { it.asSemester() },
                selectedSemester = base.semester.id,
                currentSemester = base.semester.id,
                kind = TableKind.STUDENT,
                week = resolvedWeek,
                peerTimetables = peers,
                selectedParticipantIds = nextSelected,
                periodSchedule = normalized.periodSchedule,
                standaloneSchoolName = normalized.schoolName,
                standaloneSemesters = normalized.semesters,
                showWeekend = showWeekend,
                hideRemoteCourses = hideRemoteCourses,
                showDiagnostics = showDiagnostics,
                reducedInformationUpdates = reducedInformationUpdates,
                lastImportedSchoolId = lastImportedSchoolId
            )
        }
    }

    fun enterStandaloneMode() {
        if (state.value.busy) return
        resetSessionWork()
        action {
            repository.store.setAppMode(AppMode.STANDALONE)
            val workspace = loadOrCreateStandaloneWorkspace()
            val lastSchoolId = state.value.lastImportedSchoolId
                ?: repository.store.extra("universal.lastImportedSchoolId", String::class.java)
            publishStandaloneWorkspace(workspace = workspace, lastImportedSchoolId = lastSchoolId)
            campus?.load()
            runCatching { syncSystems() }
        }
    }

    fun leaveStandaloneMode() {
        resetSessionWork()
        Periods.current = PeriodScheduleConfig.xatuDefault
        val showWeekend = state.value.showWeekend
        val hideRemoteCourses = state.value.hideRemoteCourses
        val showDiagnostics = state.value.showDiagnostics
        val reducedUpdates = state.value.reducedInformationUpdates
        val lastSchoolId = state.value.lastImportedSchoolId
        mutable.value = UiState(
            starting = false,
            appMode = AppMode.UNAUTHENTICATED,
            account = "",
            webAccount = "",
            periodSchedule = PeriodScheduleConfig.xatuDefault,
            showWeekend = showWeekend,
            hideRemoteCourses = hideRemoteCourses,
            showDiagnostics = showDiagnostics,
            reducedInformationUpdates = reducedUpdates,
            lastImportedSchoolId = lastSchoolId
        )
        viewModelScope.launch {
            repository.store.setAppMode(AppMode.UNAUTHENTICATED)
            campus?.load()
            runCatching { syncSystems() }
        }
    }

    fun selectStandaloneSemester(semesterId: String) {
        if (!state.value.isStandalone || state.value.busy) return
        action {
            val current = loadOrCreateStandaloneWorkspace()
            val next = current.withSelectedSemester(semesterId).normalized()
            withContext(Dispatchers.IO) { standaloneStore.save(next) }
            publishStandaloneWorkspace(next)
            runCatching { syncSystems() }
        }
    }

    fun addStandaloneSemester(name: String, weekOneMonday: LocalDate) {
        if (!state.value.isStandalone || state.value.busy) return
        action {
            val current = loadOrCreateStandaloneWorkspace()
            val (next, _) = current.withAddedSemester(name, weekOneMonday)
            val normalized = next.normalized()
            withContext(Dispatchers.IO) { standaloneStore.save(normalized) }
            publishStandaloneWorkspace(normalized)
            runCatching { syncSystems() }
        }
    }

    fun updateStandaloneSemester(id: String, name: String, weekOneMonday: LocalDate) {
        if (!state.value.isStandalone || state.value.busy) return
        action {
            val current = loadOrCreateStandaloneWorkspace()
            val next = current.withUpdatedSemester(id, name, weekOneMonday).normalized()
            withContext(Dispatchers.IO) { standaloneStore.save(next) }
            publishStandaloneWorkspace(next)
            runCatching { syncSystems() }
        }
    }

    fun deleteStandaloneSemester(id: String) {
        if (!state.value.isStandalone || state.value.busy) return
        action {
            val current = loadOrCreateStandaloneWorkspace()
            val next = current.withDeletedSemester(id)?.normalized() ?: return@action
            withContext(Dispatchers.IO) { standaloneStore.save(next) }
            publishStandaloneWorkspace(next)
            runCatching { syncSystems() }
        }
    }

    fun updateStandalonePeriodSchedule(config: PeriodScheduleConfig) {
        if (!state.value.isStandalone || state.value.busy) return
        action {
            val current = loadOrCreateStandaloneWorkspace()
            val next = current.withPeriodSchedule(config).normalized()
            withContext(Dispatchers.IO) { standaloneStore.save(next) }
            publishStandaloneWorkspace(next, preserveWeek = state.value.week)
            runCatching { syncSystems() }
        }
    }

    fun saveLastImportedSchoolId(schoolId: String) {
        val clean = schoolId.trim().ifEmpty { return }
        mutable.update { it.copy(lastImportedSchoolId = clean) }
        viewModelScope.launch { repository.store.extra("universal.lastImportedSchoolId", clean) }
    }

    fun applyStandaloneImport(
        schoolName: String?,
        semesterName: String,
        mode: StandaloneImportMode,
        weekOneMonday: LocalDate,
        courses: List<Course>,
        periodSchedule: PeriodScheduleConfig?,
        schoolId: String? = null
    ) {
        if (!state.value.canUseLocalTimetableImport) return
        action {
            val cleanSchoolId = schoolId?.trim()?.ifEmpty { null }
            if (cleanSchoolId != null) {
                repository.store.extra("universal.lastImportedSchoolId", cleanSchoolId)
            }
            if (state.value.isStandalone) {
                val current = loadOrCreateStandaloneWorkspace()
                val (imported, targetSemesterId) = current.withImport(
                    schoolName = schoolName,
                    semesterName = semesterName,
                    mode = mode,
                    weekOneMonday = weekOneMonday,
                    courses = courses,
                    periodSchedule = periodSchedule
                )
                if (mode == StandaloneImportMode.OVERWRITE_CURRENT) {
                    repository.store.edits(STANDALONE_ACCOUNT_ID, targetSemesterId, emptyList())
                }
                val normalized = imported.normalized()
                withContext(Dispatchers.IO) { standaloneStore.save(normalized) }
                publishStandaloneWorkspace(
                    workspace = normalized,
                    lastImportedSchoolId = cleanSchoolId ?: state.value.lastImportedSchoolId
                )
                runCatching { syncSystems() }
                return@action
            }

            // 未适配教务的校园账号（如研究生）：覆盖当前本地课表，保持 UNSUPPORTED 状态
            val account = state.value.account
            val targetId = state.value.selectedSemester.ifBlank { LOCAL_DEFAULT_SEMESTER_ID }
            val displayName = semesterName.trim().ifBlank { "当前学期" }
            val semester = Semester(targetId, displayName)
            val monday = mondayOf(weekOneMonday).toString()
            val maxPeriod = courses.maxOfOrNull { it.period } ?: 0
            val table = Timetable(
                account = account,
                semester = semester,
                kind = TableKind.STUDENT,
                courses = courses,
                unitCount = maxOf(PeriodScheduleConfig.xatuDefault.periodCount, maxPeriod),
                monday = monday,
                fetchedAt = System.currentTimeMillis(),
                includesHiddenCourses = true
            )
            repository.store.edits(account, targetId, emptyList())
            repository.store.save(table)
            repository.store.extra("current:$account", targetId)
            repository.store.semesters(listOf(semester))
            repository.store.select(account, targetId, TableKind.STUDENT)
            accept(table, academicStatus = AcademicSupportStatus.UNSUPPORTED)
        }
    }

    private suspend fun accept(incoming: Timetable, academicStatus: AcademicSupportStatus? = null) {
        currentCoroutineContext().ensureActive()
        repository.store.setAppMode(AppMode.CAMPUS)
        val resolvedStatus = academicStatus
            ?: if (!incoming.semester.id.startsWith("local-")) AcademicSupportStatus.SUPPORTED else state.value.academicSupportStatus
        if (resolvedStatus != AcademicSupportStatus.UNKNOWN) {
            repository.store.setAcademicSupportStatus(resolvedStatus)
        }
        Periods.current = PeriodScheduleConfig.xatuDefault
        val base = repository.store.baseTable(incoming.account, incoming.semester.id, incoming.kind) ?: incoming
        val edits = if (base.kind == TableKind.STUDENT) repository.store.edits(base.account, base.semester.id) else emptyList()
        val edited = editTimetable(base, edits)
        val table = edited.table
        val semesters = repository.store.semesters()
        val currentSemester = repository.store.currentSemester(table.account)
        val isDemo = BuildConfig.DEMO_ENABLED && table.account == "__demo__"
        val loadedPeers = if (isDemo) null else withContext(Dispatchers.IO) { peerStore.peers(table.account, table.semester.id) }
        currentCoroutineContext().ensureActive()
        mutable.update {
            val sameScope = it.account == table.account && it.selectedSemester == table.semester.id
            val nextPeers = loadedPeers ?: if (sameScope) it.peerTimetables else emptyList()
            val nextSelected = normalizeParticipants(
                nextPeers,
                if (sameScope) it.selectedParticipantIds else listOf(TimetableMemberID.SELF_ID)
            )
            it.copy(
                currentTable = if (it.account == table.account && it.currentSemester == currentSemester) it.currentTable else null,
                allGrades = if (it.account == table.account) it.allGrades else false,
                academic = if (it.account == table.account) it.academic else emptyMap(),
                account = table.account,
                currentSemester = currentSemester,
                webAccount = table.account,
                table = table,
                baseTable = base,
                edits = edits,
                pendingEdits = edited.pending,
                semesters = semesters,
                selectedSemester = table.semester.id,
                kind = table.kind,
                needsLogin = false,
                showWebLogin = false,
                webLoginNotice = null,
                demo = isDemo,
                week = weekOf(LocalDate.parse(table.monday), schoolToday()),
                peerTimetables = nextPeers,
                selectedParticipantIds = nextSelected,
                appMode = AppMode.CAMPUS,
                academicSupportStatus = resolvedStatus,
                periodSchedule = PeriodScheduleConfig.xatuDefault,
                standaloneSchoolName = null,
                standaloneSemesters = emptyList()
            )
        }
        warmCurrentTable()
        warmExams()
        warmPlan()
        campus?.load()
        runCatching { syncSystems() }
        startAutomaticUpdates()
    }
    fun select(semester: String, kind: TableKind) {
        if (state.value.isStandalone) {
            selectStandaloneSemester(semester)
            return
        }
        if (state.value.busy || (semester == state.value.selectedSemester && kind == state.value.kind)) return
        action {
            val cached = repository.store.table(state.value.account, semester, kind)
            val peers = if (state.value.demo) emptyList() else withContext(Dispatchers.IO) { peerStore.peers(state.value.account, semester) }
            val sameSemester = semester == state.value.selectedSemester
            mutable.update {
                it.copy(
                    selectedSemester = semester,
                    kind = kind,
                    table = cached,
                    peerTimetables = peers,
                    selectedParticipantIds = if (sameSemester) normalizeParticipants(peers, it.selectedParticipantIds) else listOf(TimetableMemberID.SELF_ID)
                )
            }
            if (cached != null) { accept(cached); repository.store.select(cached.account, semester, kind) }
            if (!state.value.demo) accept(repository.refresh(state.value.account, semester, kind))
        }
    }
    fun selectSemesterAndPeer(semester: String, peerId: String) {
        if (state.value.busy) return
        if (semester == state.value.selectedSemester) {
            selectPeerInCurrentSemester(peerId, includeSelf = true)
            return
        }
        if (state.value.isStandalone) {
            action {
                val current = loadOrCreateStandaloneWorkspace()
                val next = current.withSelectedSemester(semester).normalized()
                withContext(Dispatchers.IO) { standaloneStore.save(next) }
                publishStandaloneWorkspace(next)
                selectPeerInCurrentSemester(peerId, includeSelf = true)
                runCatching { syncSystems() }
            }
            return
        }
        action {
            val cached = repository.store.table(state.value.account, semester, state.value.kind)
            val peers = if (state.value.demo) emptyList() else withContext(Dispatchers.IO) { peerStore.peers(state.value.account, semester) }
            val desired = normalizeParticipants(peers, listOf(TimetableMemberID.SELF_ID, peerId))
            mutable.update {
                it.copy(
                    selectedSemester = semester,
                    table = cached,
                    peerTimetables = peers,
                    selectedParticipantIds = desired
                )
            }
            if (cached != null) { accept(cached); repository.store.select(cached.account, semester, state.value.kind) }
            if (!state.value.demo) accept(repository.refresh(state.value.account, semester, state.value.kind))
            selectPeerInCurrentSemester(peerId, includeSelf = true)
        }
    }

    // MARK: - 多人课表管理

    private fun activeSemesterId(s: UiState = state.value): String =
        s.selectedSemester.ifBlank { s.table?.semester?.id.orEmpty() }

    private fun activeSemesterName(s: UiState = state.value): String =
        s.semesters.firstOrNull { it.id == activeSemesterId(s) }?.name
            ?: s.table?.semester?.name
            ?: activeSemesterId(s)

    private fun normalizeParticipants(peers: List<PeerTimetable>, selected: List<String>): List<String> {
        val validPeerIds = peers.map { it.id }.toSet()
        val filtered = selected.filter { it == TimetableMemberID.SELF_ID || it in validPeerIds }
        if (filtered.isEmpty()) return listOf(TimetableMemberID.SELF_ID)
        val set = filtered.toSet()
        val ordered = mutableListOf<String>()
        if (TimetableMemberID.SELF_ID in set) ordered.add(TimetableMemberID.SELF_ID)
        peers.forEach { if (it.id in set) ordered.add(it.id) }
        return ordered.ifEmpty { listOf(TimetableMemberID.SELF_ID) }
    }

    fun toggleParticipant(id: String) {
        mutable.update { s ->
            val current = s.selectedParticipantIds
            val next = if (id in current) {
                if (current.size <= 1) return@update s
                current - id
            } else {
                normalizeParticipants(s.peerTimetables, current + id)
            }
            s.copy(selectedParticipantIds = next)
        }
    }

    fun selectPeerInCurrentSemester(peerId: String, includeSelf: Boolean = true) {
        mutable.update { s ->
            if (s.peerTimetables.none { it.id == peerId }) return@update s
            val desired = buildList {
                if (includeSelf) add(TimetableMemberID.SELF_ID)
                add(peerId)
            }
            s.copy(selectedParticipantIds = normalizeParticipants(s.peerTimetables, desired))
        }
    }

    fun existingPeer(id: String, semesterId: String): PeerTimetable? {
        val s = state.value
        if (s.demo) return s.peerTimetables.firstOrNull { it.id == id && it.semesterId == semesterId }
        return peerStore.peers(s.account, semesterId).firstOrNull { it.id == id }
    }

    fun suggestedPeerColorIndex(semesterId: String): Int {
        val s = state.value
        val existing = if (s.demo) s.peerTimetables.filter { it.semesterId == semesterId }
        else peerStore.peers(s.account, semesterId)
        return PeerPalette.suggestedColorIndex(existing.map { it.colorIndex }.toSet())
    }

    fun savePeerTimetable(peer: PeerTimetable, replacingPeerId: String? = null) {
        val s = state.value
        val activeSem = activeSemesterId(s)
        val shouldReplaceOld = replacingPeerId != null && replacingPeerId != peer.id
        val updatedForSemester = if (s.demo) {
            val list = s.peerTimetables.toMutableList()
            if (shouldReplaceOld) list.removeAll { it.id == replacingPeerId && it.semesterId == peer.semesterId }
            val idx = list.indexOfFirst { it.id == peer.id && it.semesterId == peer.semesterId }
            if (idx >= 0) list[idx] = peer else list.add(peer)
            list.toList()
        } else {
            if (shouldReplaceOld) peerStore.delete(replacingPeerId!!, s.account, peer.semesterId)
            peerStore.upsert(peer, s.account)
        }
        if (peer.semesterId == activeSem) {
            mutable.update { current ->
                var nextSel = current.selectedParticipantIds
                if (shouldReplaceOld) nextSel = nextSel.filterNot { it == replacingPeerId }
                if (peer.id !in nextSel) nextSel = nextSel + peer.id
                current.copy(
                    peerTimetables = updatedForSemester,
                    selectedParticipantIds = normalizeParticipants(updatedForSemester, nextSel)
                )
            }
        }
    }

    fun updatePeerMetadata(
        id: String,
        nickname: String,
        colorIndex: Int,
        schoolName: String? = null,
        weekOffset: Int? = null
    ) {
        val target = state.value.peerTimetables.firstOrNull { it.id == id } ?: return
        val updated = target.copy(
            nickname = nickname.trim().ifEmpty { target.nickname },
            colorIndex = colorIndex,
            schoolName = if (schoolName != null) schoolName.trim().ifEmpty { null } else target.schoolName,
            weekOffset = if (weekOffset != null) weekOffset.coerceIn(-6, 6).takeIf { it != 0 } else target.weekOffset
        )
        persistUpdatedPeer(updated)
    }

    fun createManualPeer(
        nickname: String,
        schoolName: String,
        colorIndex: Int,
        weekOffset: Int
    ): PeerTimetable {
        val s = state.value
        val cleanName = nickname.trim().ifEmpty { "外校好友" }
        val cleanSchool = schoolName.trim().ifEmpty { null }
        val clampedOffset = weekOffset.coerceIn(-6, 6).takeIf { it != 0 }
        val peer = PeerTimetable(
            id = "manual-" + java.util.UUID.randomUUID().toString().replace("-", "").take(8).lowercase(),
            nickname = cleanName,
            semesterId = activeSemesterId(s),
            semesterName = activeSemesterName(s),
            mode = PeerShareMode.FULL,
            colorIndex = colorIndex,
            importedAt = System.currentTimeMillis(),
            courses = emptyList(),
            isManual = true,
            schoolName = cleanSchool,
            weekOffset = clampedOffset
        )
        savePeerTimetable(peer)
        return peer
    }

    fun addManualPeerCourse(
        peerId: String,
        name: String,
        teacher: String,
        room: String,
        day: Int,
        startPeriod: Int,
        endPeriod: Int,
        weeks: List<Int>
    ) {
        val target = state.value.peerTimetables.firstOrNull { it.id == peerId && it.isManualPeer } ?: return
        persistUpdatedPeer(target.withAddedManualCourse(name, teacher, room, day, startPeriod, endPeriod, weeks))
    }

    fun updateManualPeerCourse(
        peerId: String,
        replacingOccurrenceIds: List<String>,
        name: String,
        teacher: String,
        room: String,
        day: Int,
        startPeriod: Int,
        endPeriod: Int,
        weeks: List<Int>
    ) {
        val target = state.value.peerTimetables.firstOrNull { it.id == peerId && it.isManualPeer } ?: return
        persistUpdatedPeer(target.withUpdatedManualCourse(replacingOccurrenceIds, name, teacher, room, day, startPeriod, endPeriod, weeks))
    }

    fun removeManualPeerCourse(peerId: String, occurrenceIds: List<String>) {
        val target = state.value.peerTimetables.firstOrNull { it.id == peerId && it.isManualPeer } ?: return
        persistUpdatedPeer(target.withRemovedManualCourse(occurrenceIds))
    }

    private fun persistUpdatedPeer(peer: PeerTimetable) {
        val s = state.value
        val updatedList = if (s.demo) {
            s.peerTimetables.map { if (it.id == peer.id) peer else it }
        } else {
            peerStore.upsert(peer, s.account)
        }
        mutable.update { it.copy(peerTimetables = updatedList) }
    }

    fun deletePeerTimetable(id: String) {
        val s = state.value
        val updatedList = if (s.demo) {
            s.peerTimetables.filterNot { it.id == id }
        } else {
            peerStore.delete(id, s.account, activeSemesterId(s))
        }
        mutable.update { current ->
            val nextSel = normalizeParticipants(updatedList, current.selectedParticipantIds.filterNot { it == id })
            current.copy(peerTimetables = updatedList, selectedParticipantIds = nextSel)
        }
    }

    fun selfShareMemberId(): String = peerStore.memberId(state.value.account)
    fun selfShareNickname(): String = peerStore.nickname(state.value.account)
    fun saveSelfShareNickname(nickname: String) = peerStore.saveNickname(state.value.account, nickname)

    fun shareableSelfCourses(): List<Course> {
        val s = state.value
        if (s.kind == TableKind.STUDENT) return s.table?.courses.orEmpty()
        if (s.selectedSemester == s.currentSemester && s.currentTable != null) return s.currentTable.courses
        return s.table?.courses.orEmpty()
    }
    fun refresh() {
        if (state.value.demo || state.value.isStandalone || state.value.isAcademicUnsupported) return
        action { val s = state.value; accept(repository.refresh(s.account, s.selectedSemester, s.kind)) }
    }
    fun showWeekend(value: Boolean) {
        mutable.update { it.copy(showWeekend = value) }
        viewModelScope.launch { repository.store.extra("showWeekend", value) }
    }
    fun hideRemoteCourses(value: Boolean) {
        mutable.update { it.copy(hideRemoteCourses = value) }
        viewModelScope.launch {
            repository.store.extra("hideRemoteCourses", value)
            runCatching { syncSystems() }
            val current = state.value
            val needsBackfill = !value && !current.isStandalone && !current.isAcademicUnsupported && !current.demo && current.account.isNotBlank() &&
                current.selectedSemester.isNotBlank() && current.baseTable?.includesHiddenCourses != true
            if (needsBackfill) refresh()
        }
    }
    fun showDiagnostics(value: Boolean) {
        mutable.update { it.copy(showDiagnostics = value) }
        viewModelScope.launch { repository.store.extra("showDiagnostics", value) }
    }
    private var gradeRefreshPending = false
    fun gradesLoading() = state.value.academic.any { (key, value) -> key.startsWith("GRADES:") && value.loading } || academicJobs.any { (key, job) -> key.startsWith("GRADES:") && job.isActive }
    fun gradeSemesterChanged(): Boolean {
        if (gradesLoading()) return false
        gradeRefreshPending = true
        mutable.update { it.copy(gradeRevision = it.gradeRevision + 1, academic = if (it.demo) it.academic else it.academic.filterKeys { key -> !key.startsWith("GRADES:") }) }
        return true
    }
    fun gradeScope(all: Boolean) {
        if (all == state.value.allGrades || !gradeSemesterChanged()) return
        mutable.update { it.copy(allGrades = all) }
    }
    fun calibrateWeek(week: Int) = calibrate(mondayForWeek(week).toString())
    fun changeWeek(value: Int) { mutable.update { it.copy(week = value.coerceIn(1, 30)) } }
    fun calibrate(date: String) { action {
        val start = parseMonday(date) ?: throw IllegalArgumentException("请填写第一周周一的日期")
        val s = state.value
        if (s.isStandalone) {
            val current = loadOrCreateStandaloneWorkspace()
            val next = current.withWeekOneMonday(s.selectedSemester, start).normalized()
            withContext(Dispatchers.IO) { standaloneStore.save(next) }
            publishStandaloneWorkspace(next)
            runCatching { syncSystems() }
            return@action
        }
        repository.setMonday(s.account, s.selectedSemester, start)
        s.table?.let { accept(repository.calibrate(it, start)) } ?: accept(repository.refresh(s.account, s.selectedSemester, s.kind))
    } }
    fun saveEdits(scope: Timetable, edits: List<TimetableEdit>) { action {
        val s = state.value
        require(s.account == scope.account && s.selectedSemester == scope.semester.id && s.kind == TableKind.STUDENT) { "当前课表已切换，请重新编辑。" }
        if (s.isStandalone) {
            val current = loadOrCreateStandaloneWorkspace()
            val targetBase = current.semesters.firstOrNull { it.id == s.selectedSemester }
                ?.toBaseTimetable(current.periodSchedule.periodCount)
                ?: error("当前课表无法修改。")
            require(targetBase == scope) { "课表已变化，请关闭后重新编辑。" }
            editTimetable(targetBase, edits)
            repository.store.edits(STANDALONE_ACCOUNT_ID, s.selectedSemester, edits)
            publishStandaloneWorkspace(current, preserveWeek = s.week)
            runCatching { syncSystems() }
            return@action
        }
        val base = repository.store.baseTable(s.account, s.selectedSemester, s.kind) ?: error("当前课表无法修改。")
        require(base == scope) { "课表已变化，请关闭后重新编辑。" }
        editTimetable(base, edits)
        repository.store.edits(s.account, s.selectedSemester, edits)
        accept(base)
        mutable.update { it.copy(week = s.week) }
    } }
    fun logout() {
        resetSessionWork()
        onLogoutCleanup()
        Periods.current = PeriodScheduleConfig.xatuDefault
        mutable.value = UiState(starting = false, appMode = AppMode.UNAUTHENTICATED, periodSchedule = PeriodScheduleConfig.xatuDefault)
        action {
            repository.logout { campus?.load(); runCatching { syncSystems() } }
        }
    }
    fun dismissNotice() { mutable.update { it.copy(notice = null) } }
    private suspend fun warmCurrentTable() {
        val s = state.value
        if (s.isStandalone) return
        val current = repository.store.table(s.account, s.currentSemester, TableKind.STUDENT)
        currentCoroutineContext().ensureActive()
        mutable.update { if (it.account == s.account && it.currentSemester == s.currentSemester) it.copy(currentTable = current) else it }
    }
    private suspend fun warmExams() {
        val s = state.value
        if (s.isStandalone) return
        repository.store.academic(s.account, AcademicKind.EXAMS, s.currentSemester)?.let { snapshot ->
            currentCoroutineContext().ensureActive()
            mutable.update { if (it.account == s.account && it.currentSemester == s.currentSemester) it.copy(academic = it.academic + (academicKey(AcademicKind.EXAMS, s.currentSemester) to AcademicUi(snapshot))) else it }
        }
    }
    private suspend fun warmPlan() {
        val s = state.value
        if (s.isStandalone || s.account.isBlank()) return
        val snapshot = if (s.demo) demoAcademic(AcademicKind.PLAN) else repository.store.academic(s.account, AcademicKind.PLAN, "all")
        snapshot?.let { data ->
            currentCoroutineContext().ensureActive()
            mutable.update { if (it.account == s.account) it.copy(academic = it.academic + (academicKey(AcademicKind.PLAN, "all") to AcademicUi(data))) else it }
        }
    }
    fun loadAcademic(kind: AcademicKind, scope: String, force: Boolean = false, forceCatalog: Boolean = force) {
        if (state.value.isStandalone || state.value.isAcademicUnsupported) return
        val account = state.value.account
        val version = uiEpoch
        val key = academicKey(kind, scope)
        if (account.isBlank() || academicJobs[key]?.isActive == true) return
        val changedRange = kind == AcademicKind.GRADES && gradeRefreshPending
        if (!force && !changedRange) automaticAcademicKeys.add(key)
        if (!force && !changedRange && !automaticForeground) { automaticAcademicKeys.remove(key); return }
        if (kind == AcademicKind.GRADES) gradeRefreshPending = false
        academicJobs[key] = viewModelScope.launch {
            fun publish(reading: AcademicUi) { mutable.update { if (it.account == account && uiEpoch == version) it.copy(academic = it.academic + (key to reading)) else it } }
            val cached = try {
                if (changedRange && !state.value.demo) null
                else state.value.academic[key]?.data?.takeIf { it.account == account && it.scope == scope || state.value.demo }
                    ?: if (state.value.demo && kind == AcademicKind.GRADES) state.value.academic.values.firstNotNullOfOrNull { it.data?.takeIf { snapshot -> snapshot.grades != null } } ?: demoAcademic(kind)
                    else repository.store.academic(account, kind, scope)
            }
                catch (e: CancellationException) { throw e }
                catch (e: Exception) { publish(AcademicUi(error = message(e))); return@launch }
            publish(AcademicUi(cached))
            if (!force && !changedRange && !state.value.demo && !informationStale(InformationKind.valueOf(kind.name), cached?.takeUnless { kind == AcademicKind.PLAN && it.plan?.sections.isNullOrEmpty() }?.fetchedAt)) return@launch
            if (state.value.demo && cached != null) return@launch
            publish(AcademicUi(cached, loading = true))
            try {
                if (!force && !changedRange && !state.value.demo) {
                    InformationRefreshGate.waitForSlot()
                    if (state.value.account != account || !informationStale(InformationKind.valueOf(kind.name), cached?.takeUnless { kind == AcademicKind.PLAN && it.plan?.sections.isNullOrEmpty() }?.fetchedAt)) { publish(AcademicUi(cached)); return@launch }
                }
                val snapshot = if (state.value.demo) demoAcademic(kind) else repository.refreshAcademic(account, kind, scope, forceCatalog = forceCatalog)
                if (state.value.demo) repository.store.saveAcademic(account, kind, scope, snapshot)
                ensureActive()
                if (uiEpoch != version) return@launch
                val notice = academicNotice(kind, scope, cached, snapshot)
                publish(AcademicUi(snapshot))
                if (kind == AcademicKind.GRADES && !state.value.demo) planAfterGrades()
                runCatching { syncSystems() }
                if (notice != null && state.value.account == account && uiEpoch == version) mutable.update { it.copy(notice = notice) }
            } catch (e: CancellationException) { publish(AcademicUi(cached)); throw e }
            catch (e: AcademicUnsupported) {
                publish(AcademicUi(cached))
                if (state.value.account == account && uiEpoch == version) {
                    handleAcademicUnsupportedError(account, notify = true)
                }
            }
            catch (e: Exception) { publish(AcademicUi(cached, error = message(e), needsLogin = e is SessionExpired || e is WebLoginRequired)) }
            finally { automaticAcademicKeys.remove(key) }
        }
        academicJobs[key]?.invokeOnCompletion { automaticAcademicKeys.remove(key) }
    }
    private fun demoAcademic(kind: AcademicKind): AcademicSnapshot {
        val courses = listOf(
            PlanCourse("d1", "MATH01", "高等数学", 5.0, 5.0, "88", true),
            PlanCourse("d2", "CS01", "程序设计", 4.0, 4.0, "92", true),
            PlanCourse("d3", "PHYS01", "大学物理", 4.0, 0.0, "", false)
        )
        return when (kind) {
            AcademicKind.EXAMS -> AcademicSnapshot(exams = listOf(Exam("e1", "高等数学", "MATH01", "期末考试", "${schoolToday().plusDays(14)} 09:00–11:00", "教1-101", "12", "携带学生证")))
            AcademicKind.GRADES -> AcademicSnapshot(grades = GradePage(listOf(Grade("g1", "高等数学", "MATH01", "5", "88", "3.8", "示例学期", listOf(GradePart("平时成绩", "90"), GradePart("期末成绩", "87"))), Grade("g2", "程序设计", "CS01", "4", "92", "4.2", "示例学期", emptyList())), GradeSummary(2, 9.0, 3.98)))
            AcademicKind.PLAN -> AcademicSnapshot(plan = StudyPlan("示例同学", "示例专业", "3.98", 160.0, 96.0, listOf(PlanSection("module1", "学科基础", 13.0, 9.0, courses, emptyList()))), catalog = listOf(CourseInfo("MATH01", "高等数学", "必修", "5", "80", "1"), CourseInfo("CS01", "程序设计", "必修", "4", "64", "2"), CourseInfo("PHYS01", "大学物理", "必修", "4", "64", "2")))
        }
    }
    fun clearError() { mutable.update { it.copy(error = null) } }
    fun demo() {
        if (!BuildConfig.DEMO_ENABLED) return
        cancelAcademic()
        action {
            val start = mondayOf(schoolToday()).minusWeeks(7)
            val semester = Semester("demo", "示例学期", start.toString())
            val courses = listOf(
                Triple("高等数学", 1, 1), Triple("大学英语", 2, 3), Triple("程序设计", 3, 5),
                Triple("大学物理", 4, 1), Triple("线性代数", 5, 3), Triple("体育", 2, 7), Triple("实验课程", 5, 9), Triple("课程讨论", 7, 5)
            ).flatMapIndexed { index, (name, day, period) -> (period..period + 1).map { Course("DEMO$index", name, "示例教师", "教${index % 3 + 1}-${100 + index}", day, it, (1..18).toList()) } }
            val table = Timetable("__demo__", semester, TableKind.STUDENT, courses, 12, start.toString(), System.currentTimeMillis())
            repository.store.extra("current:${table.account}", semester.id)
            repository.store.save(table); repository.store.semesters(listOf(semester)); repository.store.select(table.account, semester.id, table.kind)
            accept(table)
        }
    }
}
