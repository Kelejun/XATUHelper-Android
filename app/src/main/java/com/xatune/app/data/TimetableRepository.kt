package com.xatune.app.data

import com.xatune.app.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate

class TimetableRepository(
    val store: LocalStore,
    private val vault: SecretVault,
    private val cookies: SchoolCookies,
    private val network: SchoolNetwork,
    private val graduate: GraduateService = GraduateService(cookies, clearCookiesAction = { cookies.clearGraduateCookies() })
) {
    private val sessionMutex = Mutex()
    private val epoch = SessionEpoch()
    fun sessionVersion(): Long = epoch.capture()
    fun invalidateSession() { epoch.invalidate() }
    suspend fun checkSession(version: Long) { kotlinx.coroutines.currentCoroutineContext().ensureActive(); epoch.check(version) }
    private suspend fun <T> guarded(newSession: Boolean = false, block: suspend (Long) -> T): T {
        val version = if (newSession) epoch.invalidate() else epoch.capture()
        return withContext(Dispatchers.IO) { sessionMutex.withLock {
            checkSession(version)
            val context = kotlinx.coroutines.currentCoroutineContext()
            val check: () -> Unit = { context.ensureActive(); epoch.check(version) }
            network.sessionCheck = check
            graduate.sessionCheck = check
            try { block(version).also { checkSession(version) } }
            catch (e: Exception) { checkSession(version); throw e }
            finally {
                network.sessionCheck = {}
                graduate.sessionCheck = {}
            }
        } }
    }
    private var shell: Shell? = null
    private val attempts = ArrayDeque<Long>()
    suspend fun saveBrowserCookies(version: Long = sessionVersion(), observedRecovery: Long = recoveryVersion()) = guarded {
        checkSession(version)
        if (observedRecovery == recoveryRevision.get()) cookies.persist()
    }
    suspend fun initialize() = guarded { cookies.restore() }
    private suspend fun <T> authenticated(version: Long, operation: suspend () -> T): T {
        checkSession(version)
        try { return operation().also { checkSession(version) } } catch (expired: SessionExpired) {
            checkSession(version)
            recover(version)
            return operation()
        }
    }
    private val recoveryRevision = java.util.concurrent.atomic.AtomicLong()
    fun recoveryVersion(): Long = recoveryRevision.get()
    private suspend fun recover(version: Long) {
        val now = System.currentTimeMillis()
        while (attempts.isNotEmpty() && now - attempts.first() > 3_600_000) attempts.removeFirst()
        if (attempts.size >= 3 || (attempts.lastOrNull()?.let { now - it < 60_000 } == true)) throw SessionExpired()
        attempts.addLast(now)
        if (store.campusIdentity() == CampusIdentity.GRADUATE) {
            if (!network.renewCasService().also { checkSession(version) }) {
                val saved = vault.load().casCredentials ?: throw SessionExpired()
                if (saved.account != store.account() || saved.password.isEmpty()) throw SessionExpired()
                cookies.clearCasCookies()
                network.loginCasService(saved.account, saved.password)
                checkSession(version)
            }
            recoveryRevision.incrementAndGet()
            return
        }
        // Try existing CAS SSO first; password submission is only a bounded fallback.
        if (!network.renew().also { checkSession(version) }) {
            val saved = vault.load().credentials ?: throw SessionExpired()
            if (saved.account != store.account()) throw SessionExpired()
            network.login(saved.account, saved.password)
            checkSession(version)
        }
        shell = null
        checkSession(version)
        recoveryRevision.incrementAndGet()
    }
    fun isGraduateCasBound(account: String): Boolean {
        if (account.isBlank()) return false
        val saved = vault.load().casCredentials ?: return false
        return saved.account == account && saved.password.isNotEmpty()
    }
    suspend fun bindGraduateCas(account: String, casPassword: String) = guarded { version ->
        if (store.account() != account || account.isBlank()) throw SessionExpired()
        cookies.clearCasCookies()
        network.loginCasService(account, casPassword)
        checkSession(version)
        cookies.persist(casCredentials = Credentials(account, casPassword))
    }
    suspend fun unbindGraduateCas() = guarded { version ->
        cookies.clearCasCookies()
        checkSession(version)
        cookies.persist(casCredentials = null)
    }
    suspend fun recoverWebSession(account: String, version: Long, observedRecovery: Long): Long = guarded {
        checkSession(version)
        if (store.account() != account || account.isBlank()) throw SessionExpired()
        if (recoveryRevision.get() == observedRecovery) recover(version)
        checkSession(version)
        cookies.persist()
        recoveryRevision.get()
    }
    suspend fun <T> withSession(account: String, operation: () -> T): T = guarded { version ->
        if (store.account() != account || account.isBlank()) throw SessionExpired()
        authenticated(version) { operation() }.also { checkSession(version); cookies.persist() }
    }
    suspend fun <T> withSuspendSession(account: String, operation: suspend () -> T): T = guarded { version ->
        if (store.account() != account || account.isBlank()) throw SessionExpired()
        authenticated(version) { operation() }.also { checkSession(version); cookies.persist() }
    }
    suspend fun beginWebLogin() = guarded(newSession = true) { shell = null; attempts.clear(); cookies.clear() }
    suspend fun login(account: String, password: String, firstMonday: LocalDate? = null): Timetable = guarded(newSession = true) { version ->
        cookies.clear(); shell = null; attempts.clear()
        network.login(account, password)
        checkSession(version)
        if (store.account() != account) store.clear()
        store.setCampusIdentity(CampusIdentity.UNDERGRADUATE)
        val result = try {
            fetch(account, "", TableKind.STUDENT, firstMonday, version)
        } catch (e: ParseFailure) {
            throw PostAuthParseFailure(e.message ?: "教务页面结构发生变化，未覆盖本地课表。请稍后重试。")
        }
        checkSession(version)
        cookies.persist(Credentials(account, password), casCredentials = null)
        result
    }
    suspend fun completeWebLogin(account: String, firstMonday: LocalDate? = null): Timetable = guarded(newSession = true) { version ->
        shell = null
        if (store.account() != account) store.clear()
        store.setCampusIdentity(CampusIdentity.UNDERGRADUATE)
        val result = fetch(account, "", TableKind.STUDENT, firstMonday, version)
        checkSession(version)
        // A user may change the identity in the browser. Never retain an unverified typed password.
        cookies.persist(credentials = null, casCredentials = null)
        result
    }
    suspend fun prepareGraduateLoginSession(): GraduateLoginSession = withContext(Dispatchers.IO) {
        graduate.prepareLoginSession()
    }
    suspend fun loginGraduate(
        account: String,
        password: String,
        captcha: String,
        session: GraduateLoginSession,
        firstMonday: LocalDate? = null
    ): Timetable = guarded(newSession = true) { version ->
        shell = null; attempts.clear()
        graduate.login(account, password, captcha, session)
        checkSession(version)
        val accountChanged = store.account() != account
        if (accountChanged) store.clear()
        store.setCampusIdentity(CampusIdentity.GRADUATE)
        val result = try {
            fetchGraduate(account, "", firstMonday, version)
        } catch (e: ParseFailure) {
            throw PostAuthParseFailure(e.message ?: "研究生页面结构发生变化，未覆盖本地课表。请稍后重试。")
        }
        checkSession(version)
        val preservedCas = if (accountChanged) null else vault.load().casCredentials?.takeIf { it.account == account }
        cookies.persist(Credentials(account, password), casCredentials = preservedCas)
        result
    }
    suspend fun reloginGraduate(
        account: String,
        captcha: String,
        session: GraduateLoginSession,
        semesterId: String = ""
    ): Timetable = guarded { version ->
        if (store.account() != account || account.isBlank()) throw SessionExpired()
        val saved = vault.load().credentials?.takeIf { it.account == account && it.password.isNotEmpty() }
            ?: throw GraduateCredentialsMissing()
        graduate.login(saved.account, saved.password, captcha, session)
        checkSession(version)
        val result = fetchGraduate(account, semesterId, version = version)
        checkSession(version)
        cookies.persist(saved)
        result
    }
    suspend fun refresh(account: String, semester: String, kind: TableKind): Timetable = guarded { version ->
        if (store.account() != account || account.isBlank()) throw SessionExpired()
        if (store.campusIdentity() == CampusIdentity.GRADUATE) {
            return@guarded fetchGraduate(account, semester, version = version).also {
                checkSession(version)
                cookies.persist()
            }
        }
        authenticated(version) { fetch(account, semester, kind, version = version) }.also { checkSession(version); cookies.persist() }
    }
    suspend fun refreshAcademic(account: String, kind: AcademicKind, scope: String, forceCatalog: Boolean = false): AcademicSnapshot = guarded { version ->
        if (store.account() != account) throw SessionExpired()
        if (store.campusIdentity() == CampusIdentity.GRADUATE) {
            if (kind != AcademicKind.GRADES) throw IllegalStateException("研究生端暂不支持${kind.title}")
            val gradePage = graduate.fetchGrades(account)
            checkSession(version)
            val resolvedScope = "graduate"
            val snapshot = AcademicSnapshot(grades = gradePage, account = account, scope = resolvedScope)
            store.saveAcademic(account, AcademicKind.GRADES, resolvedScope, snapshot)
            checkSession(version)
            cookies.persist()
            return@guarded snapshot
        }
        val snapshot = when (kind) {
            AcademicKind.EXAMS -> {
                val result = authenticated(version) { network.examsResult(scope) }
                if (result.exams.isEmpty() && result.serverErrorBatches.isNotEmpty()) {
                    val previous = store.academic(account, AcademicKind.EXAMS, scope)
                    AcademicSnapshot(
                        exams = previous?.exams.orEmpty(),
                        examServerErrorBatches = result.serverErrorBatches
                    )
                } else {
                    AcademicSnapshot(
                        exams = result.exams,
                        examServerErrorBatches = result.serverErrorBatches.takeIf { it.isNotEmpty() }
                    )
                }
            }
            AcademicKind.GRADES -> AcademicSnapshot(grades = authenticated(version) { network.grades(scope, scope == "all") })
            AcademicKind.PLAN -> {
                // Entering this screen must not burn CAS password attempts automatically.
                val plan = network.plan()
                checkSession(version)
                val previous = store.academic(account, kind, "all")
                var warning: String? = null
                val catalog = previous?.catalog?.takeIf { it.isNotEmpty() && !forceCatalog } ?: try { network.catalog() } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    warning = "教学计划暂未读取成功，学期筛选可能不完整。"
                    previous?.catalog.orEmpty()
                }
                AcademicSnapshot(plan = plan, catalog = catalog, catalogWarning = warning)
            }
        }
        checkSession(version)
        val owned = snapshot.copy(account = account, scope = scope)
        if (kind == AcademicKind.GRADES) {
            val fingerprint = gradeFingerprint(snapshot.grades?.grades.orEmpty())
            val previous = store.extra("academic.gradeFingerprint:$account:$scope", String::class.java)
            if (previous?.let { it != fingerprint } ?: snapshot.grades?.grades.orEmpty().isNotEmpty()) store.extra("academic.pendingPlan:$account", true)
            store.extra("academic.gradeFingerprint:$account:$scope", fingerprint)
        }
        if (kind == AcademicKind.PLAN && snapshot.plan?.sections?.isNotEmpty() == true) store.extra("academic.pendingPlan:$account", null)
        checkSession(version)
        store.saveAcademic(account, kind, scope, snapshot)
        checkSession(version)
        cookies.persist()
        owned
    }
    private suspend fun cachedCalendarSpans(): List<SemesterSpan> = buildList {
        store.extra("schoolCalendar", SchoolCalendar::class.java)?.semesters?.let(::addAll)
        store.extra("schoolCalendar.history", Array<SchoolCalendar>::class.java)?.forEach { addAll(it.semesters) }
    }

    suspend fun refreshCurrentStudent(account: String, updateSelection: Boolean = false): Timetable = guarded { version ->
        if (store.account() != account || account.isBlank()) throw SessionExpired()
        if (store.campusIdentity() == CampusIdentity.GRADUATE) {
            return@guarded fetchGraduate(account, "", version = version, updateSelection = updateSelection).also {
                checkSession(version)
                cookies.persist()
            }
        }
        authenticated(version) {
            fetch(account, "", TableKind.STUDENT, version = version, updateSelection = updateSelection)
        }.also { checkSession(version); cookies.persist() }
    }

    private suspend fun fetch(
        account: String,
        semesterId: String,
        kind: TableKind,
        firstMonday: LocalDate? = null,
        version: Long,
        updateSelection: Boolean = true
    ): Timetable {
        val info = network.shell().also { shell = it }
        checkSession(version)
        val semesters = network.semesters(info).ifEmpty { listOf(Semester(info.semesterId, "当前学期")) }
        val resolvedCurrentId = SemesterMatcher.resolveCurrentSemesterId(
            semesters = semesters,
            serverSemesterId = info.semesterId,
            calendarSpans = cachedCalendarSpans(),
            today = schoolToday()
        )
        val target = semesterId.ifEmpty { resolvedCurrentId }
        val semester = semesters.firstOrNull { it.id == target } ?: Semester(target, "学期 $target")
        checkSession(version)
        val parsed = network.table(info, target, kind)
        checkSession(version)
        val cached = store.table(account, target, kind)
        val start: LocalDate? = firstMonday?.let(::mondayOf)
            ?: store.monday(account, target)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }?.let(::mondayOf)
            ?: runCatching { LocalDate.parse(semester.startDate?.take(10)) }.getOrNull()?.let(::mondayOf)
            ?: cached?.parsedMonday()?.let(::mondayOf)
            ?: if (target == resolvedCurrentId) {
                runCatching { network.officialWeek() }.getOrNull()?.let { mondayOf(schoolToday()).minusWeeks((it - 1).toLong()) }
                    ?: throw ParseFailure("未取得学期开学日期。请先校准第一周周一，再刷新课表。")
            } else {
                null
            }
        checkSession(version)
        if (firstMonday != null) store.monday(account, target, mondayOf(firstMonday).toString())
        val table = Timetable(account, semester, kind, parsed.courses, parsed.unitCount, start?.toString().orEmpty(), System.currentTimeMillis(), includesHiddenCourses = true)
        checkSession(version)
        store.save(table)
        checkSession(version)
        store.extra("current:$account", resolvedCurrentId)
        store.semesters(semesters)
        if (updateSelection) {
            store.select(account, target, kind)
        }
        return table
    }
    private suspend fun fetchGraduate(
        account: String,
        semesterId: String,
        firstMonday: LocalDate? = null,
        version: Long,
        updateSelection: Boolean = true
    ): Timetable {
        var fetched = graduate.fetchTimetable(account, semesterId.ifEmpty { null })
        checkSession(version)
        val semesters = fetched.semesters
        val calendars = buildList {
            store.extra("schoolCalendar", SchoolCalendar::class.java)?.let(::add)
            store.extra("schoolCalendar.history", Array<SchoolCalendar>::class.java)?.let { addAll(it) }
        }
        val calendarSpans = calendars.flatMap { it.semesters }
        val resolvedCurrentId = SemesterMatcher.resolveCurrentSemesterId(
            semesters = semesters,
            serverSemesterId = fetched.currentSemesterId,
            calendarSpans = calendarSpans,
            today = schoolToday()
        )
        if (semesterId.isEmpty() && resolvedCurrentId.isNotEmpty() && resolvedCurrentId != fetched.currentSemesterId) {
            fetched = graduate.fetchTimetable(account, resolvedCurrentId)
            checkSession(version)
        }
        val target = semesterId.ifEmpty { resolvedCurrentId }.ifEmpty { fetched.currentSemesterId }.ifEmpty { semesters.firstOrNull()?.id.orEmpty() }
        val semester = semesters.firstOrNull { it.id == target } ?: Semester(target.ifEmpty { "current" }, "当前学期")
        val cached = store.table(account, semester.id, TableKind.STUDENT)
        val start = firstMonday?.let(::mondayOf)
            ?: store.monday(account, semester.id)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            ?: cached?.parsedMonday()
            ?: GraduateParser.inferGraduateSemesterMonday(semester.name, calendars)
        checkSession(version)
        if (firstMonday != null) store.monday(account, semester.id, mondayOf(firstMonday).toString())
        val table = Timetable(account, semester, TableKind.STUDENT, fetched.courses, 12, start.toString(), System.currentTimeMillis(), includesHiddenCourses = true)
        checkSession(version)
        store.save(table)
        checkSession(version)
        store.extra("current:$account", resolvedCurrentId.ifEmpty { semester.id })
        store.semesters(semesters)
        if (updateSelection) {
            store.select(account, semester.id, TableKind.STUDENT)
        }
        return table
    }
    suspend fun setMonday(account: String, semester: String, date: LocalDate) { store.monday(account, semester, mondayOf(date).toString()) }
    suspend fun calibrate(table: Timetable, monday: LocalDate): Timetable = withContext(Dispatchers.IO) {
        val base = store.baseTable(table.account, table.semester.id, table.kind) ?: table
        base.copy(monday = mondayOf(monday).toString()).also { store.save(it) }
    }
    suspend fun logout(onCleared: suspend () -> Unit = {}) {
        val version = epoch.invalidate()
        withContext(Dispatchers.IO) {
            store.clear()
            checkSession(version)
            onCleared()
            sessionMutex.withLock {
                checkSession(version)
                shell = null; attempts.clear(); cookies.clear()
            }
        }
    }
}
