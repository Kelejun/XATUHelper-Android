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
    val campusIdentity: CampusIdentity = CampusIdentity.UNDERGRADUATE,
    val showGraduateRelogin: Boolean = false,
    val graduateCasBound: Boolean = false,
    val showGraduateCasBind: Boolean = false,
    val periodSchedule: PeriodScheduleConfig = PeriodScheduleConfig.xatuDefault,
    val standaloneSchoolName: String? = null,
    val standaloneSemesters: List<StandaloneSemester> = emptyList(),
    val lastImportedSchoolId: String? = null,
    val scheduleItems: List<ScheduleItem> = emptyList(),
    val includeOnlineExamInNextExam: Boolean = false
) {
    val isStandalone: Boolean get() = appMode == AppMode.STANDALONE
    val isCampus: Boolean get() = appMode == AppMode.CAMPUS
    val isGraduate: Boolean get() = isCampus && campusIdentity == CampusIdentity.GRADUATE
    val isUndergraduate: Boolean get() = isCampus && campusIdentity == CampusIdentity.UNDERGRADUATE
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
    private val onCasUnbindCleanup: () -> Unit = {},
    private val freeClassroomService: FreeClassroomService? = null,
    private val scheduleStore: ScheduleStorage = InMemoryScheduleStore(),
    private val schedulePreferences: SchedulePreferencesStorage = InMemorySchedulePreferences(),
    private val chaoxingController: ChaoxingController? = null,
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
    private val mutable = MutableStateFlow(UiState(includeOnlineExamInNextExam = schedulePreferences.includeOnlineExamInNextExam))
    val state = mutable.asStateFlow()
    val chaoxingState: StateFlow<ChaoxingUiState> =
        chaoxingController?.state ?: MutableStateFlow(ChaoxingUiState()).asStateFlow()
    val hubSegmentFlow: StateFlow<String> = schedulePreferences.hubSegmentFlow
    val scheduleDisplayModeFlow: StateFlow<ScheduleDisplayMode> = schedulePreferences.displayModeFlow
    val homeCardOrderFlow: StateFlow<String> = schedulePreferences.homeCardOrderFlow
    val homeCardHiddenFlow: StateFlow<String> = schedulePreferences.homeCardHiddenFlow
    val campusPinnedFlow: StateFlow<String> = schedulePreferences.campusPinnedFlow
    val campus = campusRepository?.let { CampusController(it, viewModelScope, syncSystems) }
    val destination = MutableStateFlow<String?>(null)
    fun webSessionExpired() { mutable.update { it.copy(needsLogin = true) } }
    fun browserClosed() { viewModelScope.launch { repository.saveBrowserCookies(); campus?.load(); runCatching { syncSystems() } } }
    fun openDestination(page: String?) { if (page != null) destination.value = page }
    fun consumeDestination() { destination.value = null }
    fun resume() {
        automaticForeground = true
        val s = state.value
        mutable.update { it.copy(includeOnlineExamInNextExam = schedulePreferences.includeOnlineExamInNextExam) }
        if (s.isStandalone) {
            if (s.starting) return
            viewModelScope.launch {
                campus?.load()
                runCatching { syncSystems() }
                if (!s.demo && chaoxingState.value.isConnected) {
                    syncChaoxing(force = false)
                }
            }
            return
        }
        campus?.resumeAutomaticUpdates()
        if (s.starting) return
        viewModelScope.launch {
            campus?.load()
            runCatching { syncSystems() }
            startAutomaticUpdates()
            if (!s.demo && s.appMode != AppMode.UNAUTHENTICATED && chaoxingState.value.isConnected) {
                syncChaoxing(force = false)
            }
        }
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
                val account = s.account
                val term = s.currentSemester.ifBlank { repository.store.currentSemester(account) }
                if (s.isGraduate) {
                    val timetableAt = repository.store.baseTable(account, term, TableKind.STUDENT)?.fetchedAt
                    if (informationStale(InformationKind.TIMETABLE, timetableAt) || state.value.currentTable == null) {
                        InformationRefreshGate.waitForSlot()
                        if (state.value.account != account || state.value.demo) return@launch
                        val latestAt = repository.store.baseTable(account, term, TableKind.STUDENT)?.fetchedAt
                        if ((informationStale(InformationKind.TIMETABLE, latestAt) || state.value.currentTable == null) && !state.value.busy) {
                            try {
                                val before = state.value
                                val wasViewingCurrent = before.selectedSemester == before.currentSemester && before.kind == TableKind.STUDENT
                                val table = repository.refreshCurrentStudent(account, updateSelection = wasViewingCurrent)
                                if (state.value.account != account) return@launch
                                if (wasViewingCurrent) accept(table, CampusIdentity.GRADUATE)
                                else {
                                    val currentSemId = table.semester.id
                                    val editedCurrent = editTimetable(table, repository.store.edits(account, currentSemId)).table
                                    mutable.update {
                                        it.copy(
                                            currentSemester = currentSemId,
                                            currentTable = editedCurrent,
                                            semesters = repository.store.semesters()
                                        )
                                    }
                                    syncSystems()
                                }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                            }
                        }
                    }
                    ensureActive()
                    if (state.value.account != account || state.value.demo) return@launch
                    val gradeAt = repository.store.academic(account, AcademicKind.GRADES, "graduate")?.fetchedAt
                    if (informationStale(InformationKind.GRADES, gradeAt)) {
                        loadAcademic(AcademicKind.GRADES, "graduate")
                        academicJobs[academicKey(AcademicKind.GRADES, "graduate")]?.join()
                    }
                    if (!state.value.reducedInformationUpdates && campusRepository.shouldRefreshCalendar()) {
                        InformationRefreshGate.waitForSlot()
                        runCatching { campusRepository.automaticCalendar() }.onFailure { if (it is CancellationException) throw it }
                        campus?.load(); syncSystems()
                    }
                    return@launch
                }
                val gradeScope = if (s.allGrades) "all" else term
                suspend fun at(kind: InformationKind): Long? = when (kind) {
                    InformationKind.TIMETABLE -> repository.store.baseTable(account, term, TableKind.STUDENT)?.fetchedAt
                    else -> repository.store.academic(account, AcademicKind.valueOf(kind.name), if (kind == InformationKind.PLAN) "all" else if (kind == InformationKind.GRADES) gradeScope else term)?.takeUnless { kind == InformationKind.PLAN && it.plan?.sections.isNullOrEmpty() }?.fetchedAt
                }
                val kinds = if (s.reducedInformationUpdates) {
                    InformationKind.entries.filter { informationStale(it, at(it)) || (it == InformationKind.TIMETABLE && state.value.currentTable == null) }.maxByOrNull { kind -> at(kind)?.let { (System.currentTimeMillis() - it).toDouble() / (kind.hours * 3_600_000) } ?: Double.MAX_VALUE }?.let(::listOf).orEmpty()
                } else listOf(InformationKind.TIMETABLE, InformationKind.GRADES, InformationKind.EXAMS, InformationKind.PLAN)
                for (kind in kinds) {
                    ensureActive()
                    if (state.value.account != account || state.value.demo) return@launch
                    if (!informationStale(kind, at(kind)) && !(kind == InformationKind.TIMETABLE && state.value.currentTable == null)) continue
                    if (kind == InformationKind.TIMETABLE) {
                        InformationRefreshGate.waitForSlot()
                        if ((!informationStale(kind, at(kind)) && state.value.currentTable != null) || state.value.busy) continue
                        try {
                            val before = state.value
                            val wasViewingCurrentStudent = before.selectedSemester == before.currentSemester && before.kind == TableKind.STUDENT
                            val table = repository.refreshCurrentStudent(account, updateSelection = wasViewingCurrentStudent)
                            if (state.value.account != account) return@launch
                            if (wasViewingCurrentStudent) accept(table)
                            else {
                                val currentSemId = table.semester.id
                                val editedCurrent = editTimetable(table, repository.store.edits(account, currentSemId)).table
                                mutable.update {
                                    it.copy(
                                        currentSemester = currentSemId,
                                        currentTable = editedCurrent,
                                        semesters = repository.store.semesters()
                                    )
                                }
                                syncSystems()
                            }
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
        if (!automaticForeground || s.isStandalone || s.isGraduate || s.demo || s.reducedInformationUpdates || planAttemptedInFlow || repository.store.extra("academic.pendingPlan:${s.account}", Boolean::class.javaObjectType) != true) return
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
    private fun resetSessionWork() {
        uiEpoch++
        repository.invalidateSession()
        request?.cancel()
        cancelAcademic()
        mutable.update { it.copy(busy = false, notice = null) }
    }
    private var request: Job? = null
    private val academicJobs = mutableMapOf<String, Job>()
    private val automaticAcademicKeys = mutableSetOf<String>()
    init {
        request = viewModelScope.launch {
            try {
                val savedMode = repository.store.appMode()
                val savedIdentity = repository.store.campusIdentity()
                val showWeekend = repository.store.extra("showWeekend", Boolean::class.javaObjectType) ?: true
                val hideRemoteCourses = repository.store.extra("hideRemoteCourses", Boolean::class.javaObjectType) ?: true
                val showDiagnostics = repository.store.extra("showDiagnostics", Boolean::class.javaObjectType) ?: false
                val reducedUpdates = repository.store.extra("reduceAcademicRefreshFrequency", Boolean::class.javaObjectType) ?: false
                val lastSchoolId = repository.store.extra("universal.lastImportedSchoolId", String::class.java)

                if (savedMode == AppMode.STANDALONE) {
                    val workspace = loadOrCreateStandaloneWorkspace()
                    publishStandaloneWorkspace(
                        workspace = workspace,
                        campusIdentity = savedIdentity,
                        showWeekend = showWeekend,
                        hideRemoteCourses = hideRemoteCourses,
                        showDiagnostics = showDiagnostics,
                        reducedInformationUpdates = reducedUpdates,
                        lastImportedSchoolId = lastSchoolId
                    )
                    reloadScheduleAndChaoxing(STANDALONE_ACCOUNT_ID)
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
                        campusIdentity = savedIdentity,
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
                val (semester, kind) = repository.store.selection()
                val base = repository.store.baseTable(account, semester, kind)
                val edits = if (kind == TableKind.STUDENT) repository.store.edits(account, semester) else emptyList()
                val edited = base?.let { editTimetable(it, edits) }
                val table = edited?.table
                val demo = account == "__demo__" && BuildConfig.DEMO_ENABLED
                val resolvedMode = if (account.isNotBlank() && (table != null || semester.isNotBlank())) AppMode.CAMPUS else AppMode.UNAUTHENTICATED
                if (resolvedMode == AppMode.CAMPUS && savedMode == null) {
                    repository.store.setAppMode(AppMode.CAMPUS)
                }
                val peers = if (demo || account.isBlank() || semester.isBlank()) emptyList() else withContext(Dispatchers.IO) { peerStore.peers(account, semester) }
                val savedSemesters = repository.store.semesters()
                val savedCurrent = repository.store.currentSemester(account)
                val calendarSpans = buildList {
                    repository.store.extra("schoolCalendar", SchoolCalendar::class.java)?.semesters?.let(::addAll)
                    repository.store.extra("schoolCalendar.history", Array<SchoolCalendar>::class.java)?.forEach { addAll(it.semesters) }
                }
                val resolvedCurrent = if (savedSemesters.isEmpty()) {
                    savedCurrent
                } else {
                    SemesterMatcher.resolveCurrentSemesterId(savedSemesters, savedCurrent, calendarSpans, schoolToday())
                }
                if (account.isNotBlank() && resolvedCurrent.isNotBlank() && resolvedCurrent != savedCurrent) {
                    repository.store.extra("current:$account", resolvedCurrent)
                }
                val initialCurrentTable = if (account.isNotBlank() && resolvedCurrent.isNotBlank()) {
                    repository.store.table(account, resolvedCurrent, TableKind.STUDENT)
                } else {
                    null
                }
                mutable.value = UiState(
                    starting = false,
                    account = account,
                    currentTable = initialCurrentTable,
                    table = table,
                    baseTable = base,
                    edits = edits,
                    pendingEdits = edited?.pending.orEmpty(),
                    semesters = savedSemesters,
                    selectedSemester = semester,
                    kind = kind,
                    week = defaultWeekFor(table, resolvedCurrent, hideRemoteCourses),
                    demo = demo,
                    currentSemester = resolvedCurrent,
                    reducedInformationUpdates = reducedUpdates,
                    showWeekend = showWeekend,
                    hideRemoteCourses = hideRemoteCourses,
                    showDiagnostics = showDiagnostics,
                    peerTimetables = peers,
                    selectedParticipantIds = listOf(TimetableMemberID.SELF_ID),
                    appMode = resolvedMode,
                    campusIdentity = savedIdentity,
                    graduateCasBound = savedIdentity == CampusIdentity.GRADUATE && repository.isGraduateCasBound(account),
                    periodSchedule = PeriodScheduleConfig.xatuDefault,
                    lastImportedSchoolId = lastSchoolId,
                    includeOnlineExamInNextExam = schedulePreferences.includeOnlineExamInNextExam
                )
                reloadScheduleAndChaoxing(account)
                warmCurrentTable()
                if (savedIdentity != CampusIdentity.GRADUATE) {
                    warmExams()
                    warmPlan()
                }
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
            catch (e: WebLoginRequired) { if (uiEpoch == version) mutable.update { it.copy(showWebLogin = true, webLoginNotice = null, webAccount = it.webAccount.ifBlank { it.account }) } }
            catch (e: SessionExpired) {
                if (uiEpoch == version) mutable.update {
                    if (it.isGraduate) it.copy(needsLogin = true, showGraduateRelogin = true, error = null)
                    else it.copy(needsLogin = true, error = message(e))
                }
            }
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
    suspend fun prepareGraduateLoginSession(): GraduateLoginSession = repository.prepareGraduateLoginSession()

    suspend fun loginGraduate(
        account: String,
        password: String,
        captcha: String,
        session: GraduateLoginSession
    ): Boolean {
        val trimmed = account.trim()
        val trimmedCaptcha = captcha.trim()
        if (trimmed.isEmpty() || password.isEmpty()) {
            mutable.update { it.copy(error = "请填写学号和密码") }
            return false
        }
        if (trimmedCaptcha.isEmpty()) {
            mutable.update { it.copy(error = "请输入验证码") }
            return false
        }
        resetSessionWork()
        mutable.update { it.copy(webAccount = trimmed, webLoginNotice = null, busy = true, error = null) }
        val version = uiEpoch
        val deferred = viewModelScope.async {
            try {
                val table = repository.loginGraduate(trimmed, password, trimmedCaptcha, session)
                accept(table, CampusIdentity.GRADUATE)
                true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (uiEpoch == version) {
                    mutable.update { it.copy(error = message(e)) }
                }
                false
            } finally {
                if (uiEpoch == version) mutable.update { it.copy(busy = false) }
            }
        }
        request = deferred
        return deferred.await()
    }

    suspend fun reloginGraduate(
        captcha: String,
        session: GraduateLoginSession
    ): Boolean {
        val current = state.value
        if (current.demo || !current.isGraduate) return false
        val trimmedCaptcha = captcha.trim()
        if (trimmedCaptcha.isEmpty()) {
            mutable.update { it.copy(error = "请输入验证码") }
            return false
        }
        val account = current.account.ifBlank { repository.store.account() }
        if (account.isBlank()) {
            dismissGraduateRelogin()
            logout()
            return false
        }
        mutable.update { it.copy(busy = true, error = null) }
        val version = uiEpoch
        val deferred = viewModelScope.async {
            try {
                val table = repository.reloginGraduate(
                    account = account,
                    captcha = trimmedCaptcha,
                    session = session,
                    semesterId = current.selectedSemester
                )
                accept(table, CampusIdentity.GRADUATE)
                true
            } catch (e: CancellationException) {
                throw e
            } catch (_: GraduateCredentialsMissing) {
                if (uiEpoch == version) {
                    dismissGraduateRelogin()
                    logout()
                }
                false
            } catch (e: Exception) {
                if (uiEpoch == version) {
                    mutable.update { it.copy(error = message(e)) }
                }
                false
            } finally {
                if (uiEpoch == version) mutable.update { it.copy(busy = false) }
            }
        }
        request = deferred
        return deferred.await()
    }

    fun openGraduateRelogin() {
        if (state.value.isGraduate && !state.value.demo) {
            mutable.update { it.copy(showGraduateRelogin = true, error = null) }
        }
    }

    fun dismissGraduateRelogin() {
        mutable.update { it.copy(showGraduateRelogin = false) }
    }

    fun openGraduateCasBind() {
        if (state.value.isGraduate && !state.value.demo) {
            mutable.update { it.copy(showGraduateCasBind = true) }
        }
    }

    fun dismissGraduateCasBind() {
        mutable.update { it.copy(showGraduateCasBind = false) }
    }

    suspend fun bindGraduateCas(password: String): String? {
        val current = state.value
        if (!current.isGraduate || current.demo) return "当前状态不支持绑定"
        val account = current.account.ifBlank { repository.store.account() }
        if (account.isBlank()) return "请先登录研究生账号"
        if (password.isEmpty()) return "请输入统一身份认证密码"
        val version = uiEpoch
        val deferred = viewModelScope.async {
            try {
                repository.bindGraduateCas(account, password)
                if (uiEpoch == version) {
                    campus?.load()
                    mutable.update { it.copy(graduateCasBound = true, showGraduateCasBind = false) }
                    runCatching { syncSystems() }
                }
                null
            } catch (e: CancellationException) {
                throw e
            } catch (_: WebLoginRequired) {
                "当前统一身份认证需要验证码或动态码验证，请稍后再试或先在网页完成验证。"
            } catch (e: Exception) {
                message(e)
            }
        }
        return deferred.await()
    }

    fun unbindGraduateCas() {
        val current = state.value
        if (!current.isGraduate) return
        val version = uiEpoch
        viewModelScope.launch {
            onCasUnbindCleanup()
            runCatching { repository.unbindGraduateCas() }
            if (uiEpoch == version) {
                mutable.update { it.copy(graduateCasBound = false, showGraduateCasBind = false) }
            }
            campus?.load()
            runCatching { syncSystems() }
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
                accept(repository.login(trimmed, password))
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
    private fun defaultWeekFor(table: Timetable?, currentSemester: String, hideRemoteCourses: Boolean): Int {
        if (table == null) return 1
        val isCurrent = currentSemester.isBlank() || table.semester.id == currentSemester
        return if (isCurrent) {
            table.parsedMonday()?.let { weekOf(it, schoolToday()) } ?: table.firstWeekWithCourses(hideRemoteCourses)
        } else {
            table.firstWeekWithCourses(hideRemoteCourses)
        }
    }
    fun finishWeb() {
        if (mutable.value.busy) return
        val account = mutable.value.webAccount
        mutable.update { it.copy(showWebLogin = false, webLoginNotice = null, busy = true, error = null) }
        val version = uiEpoch
        request = viewModelScope.launch {
            try {
                accept(repository.completeWebLogin(account))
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
        campusIdentity: CampusIdentity = state.value.campusIdentity,
        showWeekend: Boolean = state.value.showWeekend,
        hideRemoteCourses: Boolean = state.value.hideRemoteCourses,
        showDiagnostics: Boolean = state.value.showDiagnostics,
        reducedInformationUpdates: Boolean = state.value.reducedInformationUpdates,
        lastImportedSchoolId: String? = state.value.lastImportedSchoolId,
        preserveWeek: Int? = null
    ) {
        val normalized = workspace.normalized()
        Periods.current = normalized.periodSchedule
        val selected = normalized.selectedSemester
        val currentSem = normalized.currentSemester()
        val base = selected.toBaseTimetable(normalized.periodSchedule.periodCount)
        val edits = repository.store.edits(STANDALONE_ACCOUNT_ID, base.semester.id)
        val edited = editTimetable(base, edits)
        val table = edited.table
        val currentEdited = if (currentSem.id == selected.id) {
            edited
        } else {
            val currentBase = currentSem.toBaseTimetable(normalized.periodSchedule.periodCount)
            editTimetable(currentBase, repository.store.edits(STANDALONE_ACCOUNT_ID, currentBase.semester.id))
        }
        val peers = withContext(Dispatchers.IO) { peerStore.peers(STANDALONE_ACCOUNT_ID, base.semester.id) }
        val resolvedWeek = preserveWeek?.coerceIn(1, 30)
            ?: defaultWeekFor(table, currentSem.id, hideRemoteCourses)
        mutable.update { prev ->
            val sameSemester = prev.isStandalone && prev.selectedSemester == base.semester.id
            val nextSelected = normalizeParticipants(
                peers,
                if (sameSemester) prev.selectedParticipantIds else listOf(TimetableMemberID.SELF_ID)
            )
            prev.copy(
                starting = false,
                appMode = AppMode.STANDALONE,
                campusIdentity = campusIdentity,
                showGraduateRelogin = false,
                account = STANDALONE_ACCOUNT_ID,
                webAccount = "",
                demo = false,
                needsLogin = false,
                showWebLogin = false,
                webLoginNotice = null,
                error = null,
                notice = null,
                academic = emptyMap(),
                currentTable = currentEdited.table,
                table = table,
                baseTable = base,
                edits = edits,
                pendingEdits = edited.pending,
                semesters = normalized.semesters.map { it.asSemester() },
                selectedSemester = base.semester.id,
                currentSemester = currentSem.id,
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
            reloadScheduleAndChaoxing(STANDALONE_ACCOUNT_ID)
            campus?.load()
            runCatching { syncSystems() }
        }
    }

    fun leaveStandaloneMode() {
        resetSessionWork()
        chaoxingController?.clearMemory()
        Periods.current = PeriodScheduleConfig.xatuDefault
        val showWeekend = state.value.showWeekend
        val hideRemoteCourses = state.value.hideRemoteCourses
        val showDiagnostics = state.value.showDiagnostics
        val reducedUpdates = state.value.reducedInformationUpdates
        val lastSchoolId = state.value.lastImportedSchoolId
        val preservedIdentity = state.value.campusIdentity
        mutable.value = UiState(
            starting = false,
            appMode = AppMode.UNAUTHENTICATED,
            campusIdentity = preservedIdentity,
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
            val storedIdentity = repository.store.campusIdentity()
            mutable.update { it.copy(campusIdentity = storedIdentity) }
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
        if (!state.value.isStandalone) return
        action {
            val cleanSchoolId = schoolId?.trim()?.ifEmpty { null }
            if (cleanSchoolId != null) {
                repository.store.extra("universal.lastImportedSchoolId", cleanSchoolId)
            }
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
        }
    }

    private suspend fun accept(incoming: Timetable, identityOverride: CampusIdentity? = null) {
        currentCoroutineContext().ensureActive()
        repository.store.setAppMode(AppMode.CAMPUS)
        val resolvedIdentity = identityOverride ?: repository.store.campusIdentity()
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
            val resolvedCurrentTable = if (table.semester.id == currentSemester && table.kind == TableKind.STUDENT) {
                table
            } else {
                it.currentTable?.takeIf { ct -> ct.account == table.account && ct.semester.id == currentSemester && ct.kind == TableKind.STUDENT }
            }
            it.copy(
                currentTable = resolvedCurrentTable,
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
                showGraduateRelogin = false,
                webLoginNotice = null,
                demo = isDemo,
                week = defaultWeekFor(table, currentSemester, it.hideRemoteCourses),
                peerTimetables = nextPeers,
                selectedParticipantIds = nextSelected,
                appMode = AppMode.CAMPUS,
                campusIdentity = resolvedIdentity,
                graduateCasBound = resolvedIdentity == CampusIdentity.GRADUATE && repository.isGraduateCasBound(table.account),
                periodSchedule = PeriodScheduleConfig.xatuDefault,
                standaloneSchoolName = null,
                standaloneSemesters = emptyList()
            )
        }
        warmCurrentTable()
        if (resolvedIdentity != CampusIdentity.GRADUATE) {
            warmExams()
            warmPlan()
        }
        reloadScheduleAndChaoxing(table.account)
        campus?.load()
        runCatching { syncSystems() }
        startAutomaticUpdates()
    }
    fun returnToCurrentStudent() {
        val s = state.value
        if (s.isStandalone) {
            val target = s.currentSemester.ifBlank { s.selectedSemester }
            if (target.isNotBlank() && target != s.selectedSemester) {
                selectStandaloneSemester(target)
            } else {
                s.table?.parsedMonday()?.let { changeWeek(weekOf(it, schoolToday())) }
            }
            return
        }
        val targetSemester = s.currentSemester.ifBlank { s.selectedSemester }
        val targetKind = TableKind.STUDENT
        if (targetSemester.isBlank()) return
        if (targetSemester != s.selectedSemester || (!s.isGraduate && s.kind != targetKind)) {
            select(targetSemester, targetKind)
        } else {
            s.table?.parsedMonday()?.let { changeWeek(weekOf(it, schoolToday())) }
        }
    }
    fun select(semester: String, kind: TableKind) {
        if (state.value.isStandalone) {
            selectStandaloneSemester(semester)
            return
        }
        val effectiveKind = if (state.value.isGraduate) TableKind.STUDENT else kind
        if (state.value.busy || (semester == state.value.selectedSemester && effectiveKind == state.value.kind)) return
        action {
            val cached = repository.store.table(state.value.account, semester, effectiveKind)
            val peers = if (state.value.demo) emptyList() else withContext(Dispatchers.IO) { peerStore.peers(state.value.account, semester) }
            val sameSemester = semester == state.value.selectedSemester
            mutable.update {
                it.copy(
                    selectedSemester = semester,
                    kind = effectiveKind,
                    table = cached,
                    peerTimetables = peers,
                    selectedParticipantIds = if (sameSemester) normalizeParticipants(peers, it.selectedParticipantIds) else listOf(TimetableMemberID.SELF_ID)
                )
            }
            if (cached != null) { accept(cached); repository.store.select(cached.account, semester, effectiveKind) }
            if (!state.value.demo) accept(repository.refresh(state.value.account, semester, effectiveKind))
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
        if (state.value.demo || state.value.isStandalone) return
        action { val s = state.value; accept(repository.refresh(s.account, s.selectedSemester, s.kind)) }
    }
    fun refreshHome() {
        if (state.value.demo || state.value.isStandalone) return
        action {
            val s = state.value
            val wasViewingCurrentStudent = s.selectedSemester == s.currentSemester && s.kind == TableKind.STUDENT
            val table = repository.refreshCurrentStudent(s.account, updateSelection = wasViewingCurrentStudent)
            if (wasViewingCurrentStudent) {
                accept(table)
            } else {
                val currentSemId = table.semester.id
                val editedCurrent = editTimetable(table, repository.store.edits(s.account, currentSemId)).table
                mutable.update {
                    it.copy(
                        currentSemester = currentSemId,
                        currentTable = editedCurrent,
                        semesters = repository.store.semesters()
                    )
                }
                campus?.load()
                runCatching { syncSystems() }
            }
        }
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
            val needsBackfill = !value && !current.isStandalone && !current.demo && current.account.isNotBlank() &&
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
        if (s.selectedSemester == s.currentSemester && s.kind != TableKind.STUDENT) {
            repository.store.baseTable(s.account, s.currentSemester, TableKind.STUDENT)?.let { studentBase ->
                repository.calibrate(studentBase, start)
            }
        }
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
        chaoxingController?.clearMemory()
        Periods.current = PeriodScheduleConfig.xatuDefault
        val preservedIdentity = state.value.campusIdentity
        mutable.value = UiState(
            starting = false,
            appMode = AppMode.UNAUTHENTICATED,
            campusIdentity = preservedIdentity,
            periodSchedule = PeriodScheduleConfig.xatuDefault,
            includeOnlineExamInNextExam = schedulePreferences.includeOnlineExamInNextExam
        )
        action {
            repository.logout { campus?.load(); runCatching { syncSystems() } }
        }
    }
    fun dismissNotice() { mutable.update { it.copy(notice = null) } }
    private suspend fun warmCurrentTable() {
        val s = state.value
        if (s.isStandalone) return
        val current = repository.store.table(s.account, s.currentSemester, TableKind.STUDENT)
            ?.takeIf { it.kind == TableKind.STUDENT && it.semester.id == s.currentSemester }
        currentCoroutineContext().ensureActive()
        mutable.update { if (it.account == s.account && it.currentSemester == s.currentSemester) it.copy(currentTable = current) else it }
    }
    private suspend fun warmExams() {
        val s = state.value
        if (s.isStandalone || s.isGraduate) return
        repository.store.academic(s.account, AcademicKind.EXAMS, s.currentSemester)?.let { snapshot ->
            currentCoroutineContext().ensureActive()
            mutable.update { if (it.account == s.account && it.currentSemester == s.currentSemester) it.copy(academic = it.academic + (academicKey(AcademicKind.EXAMS, s.currentSemester) to AcademicUi(snapshot))) else it }
        }
    }
    private suspend fun warmPlan() {
        val s = state.value
        if (s.isStandalone || s.isGraduate || s.account.isBlank()) return
        val snapshot = if (s.demo) demoAcademic(AcademicKind.PLAN) else repository.store.academic(s.account, AcademicKind.PLAN, "all")
        snapshot?.let { data ->
            currentCoroutineContext().ensureActive()
            mutable.update { if (it.account == s.account) it.copy(academic = it.academic + (academicKey(AcademicKind.PLAN, "all") to AcademicUi(data))) else it }
        }
    }
    fun loadAcademic(kind: AcademicKind, scope: String, force: Boolean = false, forceCatalog: Boolean = force) {
        val currentState = state.value
        if (currentState.isStandalone) return
        if (currentState.isGraduate && kind != AcademicKind.GRADES) return
        val effectiveScope = if (currentState.isGraduate) "graduate" else scope
        val account = currentState.account
        val version = uiEpoch
        val key = academicKey(kind, effectiveScope)
        if (account.isBlank() || academicJobs[key]?.isActive == true) return
        val changedRange = kind == AcademicKind.GRADES && gradeRefreshPending
        if (!force && !changedRange) automaticAcademicKeys.add(key)
        if (!force && !changedRange && !automaticForeground) { automaticAcademicKeys.remove(key); return }
        if (kind == AcademicKind.GRADES) gradeRefreshPending = false
        academicJobs[key] = viewModelScope.launch {
            fun publish(reading: AcademicUi) { mutable.update { if (it.account == account && uiEpoch == version) it.copy(academic = it.academic + (key to reading)) else it } }
            val cached = try {
                if (changedRange && !state.value.demo) null
                else state.value.academic[key]?.data?.takeIf { it.account == account && it.scope == effectiveScope || state.value.demo }
                    ?: if (state.value.demo && kind == AcademicKind.GRADES) state.value.academic.values.firstNotNullOfOrNull { it.data?.takeIf { snapshot -> snapshot.grades != null } } ?: demoAcademic(kind)
                    else repository.store.academic(account, kind, effectiveScope)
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
                val snapshot = if (state.value.demo) demoAcademic(kind) else repository.refreshAcademic(account, kind, effectiveScope, forceCatalog = forceCatalog)
                if (state.value.demo) repository.store.saveAcademic(account, kind, effectiveScope, snapshot)
                ensureActive()
                if (uiEpoch != version) return@launch
                val notice = academicNotice(kind, effectiveScope, cached, snapshot)
                publish(AcademicUi(snapshot))
                if (kind == AcademicKind.GRADES && !state.value.demo && !state.value.isGraduate) planAfterGrades()
                runCatching { syncSystems() }
                if (notice != null && state.value.account == account && uiEpoch == version) mutable.update { it.copy(notice = notice) }
            } catch (e: CancellationException) { publish(AcademicUi(cached)); throw e }
            catch (e: Exception) {
                if (state.value.isGraduate && e is SessionExpired) {
                    if (!force && automaticFlow) {
                        publish(AcademicUi(cached))
                    } else {
                        publish(AcademicUi(cached, error = "登录已过期，请验证后继续", needsLogin = true))
                        if (uiEpoch == version) mutable.update { it.copy(showGraduateRelogin = true) }
                    }
                } else {
                    publish(AcademicUi(cached, error = message(e), needsLogin = e is SessionExpired || e is WebLoginRequired))
                }
            }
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

    suspend fun lastFreeClassroomCampusId(): String =
        repository.store.extra("freeClassroom.lastCampusId", String::class.java) ?: "4"

    fun saveFreeClassroomCampusId(campusId: String) {
        viewModelScope.launch { repository.store.extra("freeClassroom.lastCampusId", campusId) }
    }

    suspend fun fetchFreeClassroomOptions(): FreeClassroomOptions {
        val current = state.value
        val service = freeClassroomService
        if (current.demo || current.isStandalone || current.isGraduate || current.account.isBlank() || service == null) {
            return FreeClassroomOptions.fallback
        }
        val semesterId = current.currentSemester.ifBlank { repository.store.currentSemester(current.account) }
        return repository.withSuspendSession(current.account) { service.fetchOptions(semesterId) }
    }

    suspend fun searchFreeClassrooms(query: FreeClassroomQuery): FreeClassroomSearchResult {
        val current = state.value
        if (current.demo) {
            val targetCampus = when (query.campusId) {
                "4" -> "未央"
                "1" -> "金花"
                "22" -> "XJCL试读"
                else -> null
            }
            val demoItems = if (targetCampus == null) {
                demoFreeClassrooms
            } else {
                demoFreeClassrooms.filter { it.campus == targetCampus }
            }
            return FreeClassroomSearchResult(
                items = demoItems,
                totalCount = demoItems.size,
                fetchedAtMillis = System.currentTimeMillis()
            )
        }
        val service = freeClassroomService
        if (current.isStandalone || current.isGraduate || current.account.isBlank() || service == null) {
            return FreeClassroomSearchResult(
                items = emptyList(),
                totalCount = 0,
                fetchedAtMillis = System.currentTimeMillis()
            )
        }
        val semesterId = current.currentSemester.ifBlank { repository.store.currentSemester(current.account) }
        return repository.withSuspendSession(current.account) { service.search(query, semesterId) }
    }

    fun formatFreeClassroomError(error: Exception): String = message(error)

    private val demoFreeClassrooms = listOf(
        FreeClassroom("demo-1", "教2-101", "教2楼", "未央", "多媒体", 120),
        FreeClassroom("demo-2", "教2-204", "教2楼", "未央", "多媒体", 90),
        FreeClassroom("demo-3", "教3-305", "教3楼", "未央", "普通", 60),
        FreeClassroom("demo-4", "教6-402", "教6楼", "未央", "多媒体", 150),
        FreeClassroom("demo-5", "工4-210", "工4楼", "未央", "实验室", 45),
        FreeClassroom("demo-6", "教二楼-201", "教二楼", "金花", "多媒体", 100),
        FreeClassroom("demo-7", "教三楼-308", "教三楼", "金花", "普通", 70)
    )

    fun scheduleAccountKey(s: UiState = state.value): String = when {
        s.isStandalone -> STANDALONE_ACCOUNT_ID
        s.appMode == AppMode.UNAUTHENTICATED -> ""
        else -> s.account
    }

    private suspend fun reloadScheduleAndChaoxing(accountKey: String) {
        val loaded = if (accountKey.isBlank()) emptyList() else withContext(Dispatchers.IO) { scheduleStore.load(accountKey) }
        mutable.update {
            it.copy(
                scheduleItems = loaded,
                includeOnlineExamInNextExam = schedulePreferences.includeOnlineExamInNextExam
            )
        }
        chaoxingController?.reload(accountKey)
    }

    fun setTimetableHubSegment(segment: String) {
        schedulePreferences.timetableHubSegment = segment
    }

    fun setScheduleDisplayMode(mode: ScheduleDisplayMode) {
        schedulePreferences.scheduleDisplayMode = mode
    }

    fun setIncludeOnlineExamInNextExam(enabled: Boolean) {
        schedulePreferences.includeOnlineExamInNextExam = enabled
        mutable.update { it.copy(includeOnlineExamInNextExam = enabled) }
        viewModelScope.launch { runCatching { syncSystems() } }
    }

    fun setHomeCardOrder(order: List<HomeCardKind>) {
        schedulePreferences.homeCardOrderRaw = HomeCardLayoutConfig.encodeOrder(order)
    }

    fun setHomeCardHidden(hidden: Set<HomeCardKind>) {
        schedulePreferences.homeCardHiddenRaw = HomeCardLayoutConfig.encodeHidden(hidden)
    }

    fun resetHomeCardSettings() {
        schedulePreferences.homeCardOrderRaw = HomeCardLayoutConfig.defaultOrderRaw
        schedulePreferences.homeCardHiddenRaw = ""
    }

    fun setCampusPinnedKeys(keys: List<String>) {
        schedulePreferences.campusPinnedRaw = CampusPinnedConfig.encodePinned(keys)
    }

    fun upsertScheduleItem(item: ScheduleItem) {
        val account = scheduleAccountKey()
        if (account.isBlank()) return
        viewModelScope.launch {
            val updated = withContext(Dispatchers.IO) { scheduleStore.upsert(account, item) }
            mutable.update { it.copy(scheduleItems = updated) }
            runCatching { syncSystems() }
        }
    }

    fun deleteScheduleItem(id: String) {
        val account = scheduleAccountKey()
        if (account.isBlank()) return
        viewModelScope.launch {
            val updated = withContext(Dispatchers.IO) { scheduleStore.delete(account, id) }
            mutable.update { it.copy(scheduleItems = updated) }
            runCatching { syncSystems() }
        }
    }

    fun toggleScheduleItemCompleted(id: String) {
        val account = scheduleAccountKey()
        if (account.isBlank()) return
        viewModelScope.launch {
            val updated = withContext(Dispatchers.IO) { scheduleStore.toggleCompleted(account, id) }
            mutable.update { it.copy(scheduleItems = updated) }
            runCatching { syncSystems() }
        }
    }

    fun postponeScheduleItemDeadline(id: String, days: Int = 1) {
        val account = scheduleAccountKey()
        if (account.isBlank()) return
        viewModelScope.launch {
            val updated = withContext(Dispatchers.IO) { scheduleStore.postponeDeadline(account, id, days) }
            mutable.update { it.copy(scheduleItems = updated) }
            runCatching { syncSystems() }
        }
    }

    fun currentSemesterTimetableCourseNames(s: UiState = state.value): List<String> {
        val currentTable = s.currentTable ?: s.table?.takeIf {
            it.kind == TableKind.STUDENT && (s.currentSemester.isBlank() || it.semester.id == s.currentSemester)
        }
        return currentTable?.courses.orEmpty()
            .filter { !it.isPlaceholder }
            .map { it.name.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
    }

    fun syncChaoxing(force: Boolean = false, includeAllActive: Boolean = false) {
        val s = state.value
        val account = scheduleAccountKey(s)
        val controller = chaoxingController ?: return
        if (s.demo || account.isBlank()) return
        val timetableNames = currentSemesterTimetableCourseNames(s)
        viewModelScope.launch {
            val updated = controller.sync(
                accountKey = account,
                force = force,
                timetableCourseNames = timetableNames,
                includeAllActive = includeAllActive
            )
            if (updated != null) {
                mutable.update { it.copy(scheduleItems = updated) }
                runCatching { syncSystems() }
            }
        }
    }

    fun syncChaoxingTasksOnly() {
        val s = state.value
        val account = scheduleAccountKey(s)
        val controller = chaoxingController ?: return
        if (s.demo || account.isBlank()) return
        viewModelScope.launch {
            val updated = controller.syncTasksOnly(account)
            if (updated != null) {
                mutable.update { it.copy(scheduleItems = updated) }
                runCatching { syncSystems() }
            }
        }
    }

    fun chaoxingCourseSyncReasons(s: UiState = state.value): Map<String, ChaoxingCourseSyncReason> {
        val controller = chaoxingController ?: return emptyMap()
        return controller.courseSyncReasons(currentSemesterTimetableCourseNames(s))
    }

    fun setChaoxingCourseSyncEnabled(courseKey: String, enabled: Boolean) {
        val account = scheduleAccountKey()
        if (account.isBlank()) return
        chaoxingController?.setCourseSyncEnabled(account, courseKey, enabled)
    }

    fun resetChaoxingCourseSelection() {
        val account = scheduleAccountKey()
        if (account.isBlank()) return
        chaoxingController?.resetCourseSelection(account)
    }

    suspend fun verifyChaoxingCookie(cookieHeader: String): Boolean {
        return chaoxingController?.verifySession(cookieHeader) ?: false
    }

    fun chaoxingCookie(): String? {
        val account = scheduleAccountKey()
        return if (account.isBlank()) null else chaoxingController?.cookieFor(account)
    }

    suspend fun completeChaoxingLogin(cookieHeader: String, uidHint: String?) {
        val s = state.value
        val account = scheduleAccountKey(s)
        val controller = chaoxingController ?: return
        if (s.demo || account.isBlank()) return
        val updated = controller.completeLogin(
            accountKey = account,
            cookieHeader = cookieHeader,
            uidHint = uidHint,
            timetableCourseNames = currentSemesterTimetableCourseNames(s)
        )
        if (updated != null) {
            mutable.update { it.copy(scheduleItems = updated) }
            runCatching { syncSystems() }
        }
    }

    fun disconnectChaoxing(removeSyncedItems: Boolean) {
        val account = scheduleAccountKey()
        val controller = chaoxingController ?: return
        if (account.isBlank()) return
        viewModelScope.launch {
            val updated = controller.disconnect(account, removeSyncedItems)
            if (updated != null) {
                mutable.update { it.copy(scheduleItems = updated) }
                runCatching { syncSystems() }
            }
        }
    }

    fun suggestedCourseNames(s: UiState = state.value): List<String> {
        val tableCourses = (s.currentTable ?: s.table)?.courses.orEmpty()
            .filter { !it.isPlaceholder }
            .map { it.name.trim() }
        val chaoxingCourses = chaoxingState.value.snapshot.courses.map { it.courseName.trim() }
        return (tableCourses + chaoxingCourses)
            .filter { it.isNotEmpty() }
            .distinct()
            .sorted()
    }

    fun activeOfficialExams(s: UiState = state.value): List<Exam> = when {
        s.demo -> demoAcademic(AcademicKind.EXAMS).exams
        s.isUndergraduate -> s.academic[academicKey(AcademicKind.EXAMS, s.currentSemester)]?.data?.exams.orEmpty()
        else -> emptyList()
    }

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
            repository.store.setCampusIdentity(CampusIdentity.UNDERGRADUATE)
            repository.store.save(table); repository.store.semesters(listOf(semester)); repository.store.select(table.account, semester.id, table.kind)
            accept(table, CampusIdentity.UNDERGRADUATE)
        }
    }
}
