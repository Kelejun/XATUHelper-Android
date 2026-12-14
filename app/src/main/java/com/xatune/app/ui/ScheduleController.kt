package com.xatune.app.ui

import android.content.SharedPreferences
import com.xatune.app.data.ScheduleStorage
import com.xatune.app.model.AcademicKind
import com.xatune.app.model.AppMode
import com.xatune.app.model.CampusIdentity
import com.xatune.app.model.PeriodScheduleConfig
import com.xatune.app.model.ScheduleDisplaySettings
import com.xatune.app.model.ScheduleItem
import com.xatune.app.model.ScheduleItemKind
import com.xatune.app.model.SchoolZone
import com.xatune.app.model.Timetable
import com.xatune.app.model.Exam
import com.xatune.app.model.parsedMonday
import com.xatune.app.model.schoolToday
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate

enum class ScheduleDisplayMode(val label: String) {
    DAY("日程"),
    DEADLINES("DDL");

    companion object {
        @JvmStatic
        fun fromWire(raw: String?): ScheduleDisplayMode =
            entries.firstOrNull { it.name.equals(raw, true) } ?: DAY
    }
}

enum class ScheduleTab {
    TIMELINE,
    DDL,
    EXAMS,
    COURSES
}

data class ScheduleEditorRequest(
    val item: ScheduleItem? = null,
    val initialKind: ScheduleItemKind = ScheduleItemKind.EVENT,
    val initialDate: LocalDate = schoolToday(),
    val initialCourseName: String = ""
)

/**
 * 日程页面的展示快照。数据来源：HelperViewModel 的校园/课表状态 + ScheduleStore 的本地条目。
 */
data class ScheduleUiState(
    val items: List<ScheduleItem> = emptyList(),
    val selectedDate: LocalDate = schoolToday(),
    val today: LocalDate = schoolToday(),
    val now: Long = System.currentTimeMillis(),
    val displayMode: ScheduleDisplayMode = ScheduleDisplayMode.DAY,
    val tab: ScheduleTab = ScheduleTab.TIMELINE,
    val deadlineFilter: ScheduleItemKind? = null,
    val showCompletedDeadlines: Boolean = false,
    val includeOnlineExamInNextExam: Boolean = false,
    val hideRemoteCourses: Boolean = true,
    val editor: ScheduleEditorRequest? = null,
    val timetable: Timetable? = null,
    val periodSchedule: PeriodScheduleConfig = PeriodScheduleConfig.xatuDefault,
    val officialExams: List<Exam> = emptyList(),
    val examLoading: Boolean = false,
    val examError: String? = null,
    val semester: String = "",
    val appMode: AppMode = AppMode.UNAUTHENTICATED,
    val campusIdentity: CampusIdentity = CampusIdentity.UNDERGRADUATE,
    val isDemo: Boolean = false,
    val suggestedCourseNames: List<String> = emptyList(),
    val includeOfficialExams: Boolean = false,
    val accountKey: String = ""
) {
    val isStandalone: Boolean get() = appMode == AppMode.STANDALONE
    val isCampus: Boolean get() = appMode == AppMode.CAMPUS
    val isGraduate: Boolean get() = isCampus && campusIdentity == CampusIdentity.GRADUATE
    val isUndergraduate: Boolean get() = isCampus && campusIdentity == CampusIdentity.UNDERGRADUATE
    val hasHomeTimetable: Boolean get() = timetable != null
}

private data class LocalScheduleState(
    val items: List<ScheduleItem> = emptyList(),
    val accountKey: String = "",
    val selectedDate: LocalDate = schoolToday(),
    val displayMode: ScheduleDisplayMode = ScheduleDisplayMode.DAY,
    val tab: ScheduleTab = ScheduleTab.TIMELINE,
    val deadlineFilter: ScheduleItemKind? = null,
    val showCompletedDeadlines: Boolean = false,
    val includeOnlineExam: Boolean = false,
    val editor: ScheduleEditorRequest? = null
)

/**
 * 日程页面控制器：围绕 HelperViewModel 的现有状态与接口工作，拥有独立的本地 UI 状态。
 *
 * 接线方式（在 HelperViewModel / Application 中创建，使用 viewModelScope 或应用级 Scope）：
 *   val schedule = ScheduleController(this, ScheduleStore(app), scope,
 *       prefs = app.getSharedPreferences("schedule_prefs", 0),
 *       onOpenTimetable = { ... },
 *       onImportTimetable = { ... })
 */
class ScheduleController(
    private val vm: HelperViewModel,
    private val storage: ScheduleStorage,
    private val scope: CoroutineScope,
    private val prefs: SharedPreferences? = null,
    private val onOpenTimetable: () -> Unit = {},
    private val onImportTimetable: () -> Unit = {},
    private val onDataChanged: () -> Unit = {}
) {
    companion object {
        const val INCLUDE_ONLINE_EXAM_KEY = ScheduleDisplaySettings.INCLUDE_ONLINE_EXAM_IN_NEXT_EXAM_KEY
        const val SHOW_COMPLETED_KEY = "scheduleShowCompletedDeadlines"
        const val HUB_MODE_KEY = "scheduleHubDisplayMode"
        const val STANDALONE_ACCOUNT_KEY = "__standalone__"
    }

    private val initialIncludeOnlineExam: Boolean =
        prefs?.getBoolean(INCLUDE_ONLINE_EXAM_KEY, false) ?: false
    private val initialShowCompleted: Boolean =
        prefs?.getBoolean(SHOW_COMPLETED_KEY, false) ?: false
    private val initialDisplayMode: ScheduleDisplayMode =
        ScheduleDisplayMode.fromWire(prefs?.getString(HUB_MODE_KEY, null))

    private val local = MutableStateFlow(
        initialLocalState()
    )

    private fun currentAccountKey(state: UiState = vm.state.value): String = when {
        state.isStandalone -> STANDALONE_ACCOUNT_KEY
        state.demo -> "__demo__"
        state.account.isNotBlank() -> state.account
        else -> ""
    }

    private fun initialLocalState(): LocalScheduleState {
        val key = currentAccountKey()
        val selected = schoolToday()
        return LocalScheduleState(
            items = if (key.isEmpty()) emptyList() else storage.items(key),
            accountKey = key,
            selectedDate = selected,
            displayMode = initialDisplayMode,
            showCompletedDeadlines = initialShowCompleted,
            includeOnlineExam = initialIncludeOnlineExam
        )
    }

    private fun suggestedCourseNames(state: UiState): List<String> {
        val names = state.table?.courses.orEmpty().map { it.name.trim() }.filter { it.isNotEmpty() }
        return names.distinct()
    }

    private fun snapshot(state: UiState, localState: LocalScheduleState): ScheduleUiState {
        val undergrad = state.isUndergraduate
        val academic = state.academic[academicKey(AcademicKind.EXAMS, state.currentSemester)]
        return ScheduleUiState(
            items = localState.items,
            selectedDate = localState.selectedDate,
            today = schoolToday(),
            now = System.currentTimeMillis(),
            displayMode = localState.displayMode,
            tab = localState.tab,
            deadlineFilter = localState.deadlineFilter,
            showCompletedDeadlines = localState.showCompletedDeadlines,
            includeOnlineExamInNextExam = localState.includeOnlineExam,
            hideRemoteCourses = state.hideRemoteCourses,
            editor = localState.editor,
            timetable = state.table,
            periodSchedule = state.periodSchedule,
            officialExams = if (undergrad) academic?.data?.exams.orEmpty() else emptyList(),
            examLoading = academic?.loading == true,
            examError = academic?.error,
            semester = state.currentSemester,
            appMode = state.appMode,
            campusIdentity = state.campusIdentity,
            isDemo = state.demo,
            suggestedCourseNames = suggestedCourseNames(state),
            includeOfficialExams = undergrad,
            accountKey = localState.accountKey
        )
    }

    val ui: StateFlow<ScheduleUiState> = combine(vm.state, local) { state, localState ->
        snapshot(state, localState)
    }.stateIn(scope, SharingStarted.Eagerly, snapshot(vm.state.value, local.value))

    init {
        scope.launch {
            vm.state
                .map { currentAccountKey(it) }
                .distinctUntilChanged()
                .collect { key ->
                    if (key != local.value.accountKey) {
                        local.value = local.value.copy(
                            accountKey = key,
                            items = if (key.isEmpty()) emptyList() else storage.items(key),
                            editor = null
                        )
                    }
                }
        }
    }

    // --- 数据加载 / 刷新 ---

    fun loadItems() {
        val key = currentAccountKey()
        local.value = local.value.copy(
            accountKey = key,
            items = if (key.isEmpty()) emptyList() else storage.items(key)
        )
    }

    fun refresh() {
        loadItems()
        vm.refresh()
        refreshExams(force = true)
    }

    /** 仅刷新本科教务考试（standalone / 研究生不请求本科教务接口）。 */
    fun refreshExams(force: Boolean = false) {
        val state = vm.state.value
        if (!state.isUndergraduate || state.currentSemester.isBlank()) return
        vm.loadAcademic(AcademicKind.EXAMS, state.currentSemester, force)
    }

    fun importTimetable() {
        onImportTimetable()
    }

    fun importExams() {
        refreshExams(force = true)
    }

    // --- 日期与周切换 ---

    fun selectDate(date: LocalDate) {
        local.value = local.value.copy(selectedDate = date)
    }

    fun shiftWeek(weeks: Int) {
        local.value = local.value.copy(selectedDate = local.value.selectedDate.plusWeeks(weeks.toLong()))
    }

    fun jumpToToday() {
        local.value = local.value.copy(selectedDate = schoolToday())
    }

    // --- 页面模式与导航 ---

    fun setDisplayMode(mode: ScheduleDisplayMode) {
        prefs?.edit()?.putString(HUB_MODE_KEY, mode.name)?.apply()
        local.value = local.value.copy(
            displayMode = mode,
            tab = ScheduleTab.TIMELINE,
            editor = null
        )
    }

    fun openTimeline() {
        setDisplayMode(ScheduleDisplayMode.DAY)
    }

    fun openDdl() {
        setDisplayMode(ScheduleDisplayMode.DEADLINES)
    }

    fun openExams() {
        local.value = local.value.copy(tab = ScheduleTab.EXAMS)
    }

    fun closeExams() {
        local.value = local.value.copy(tab = ScheduleTab.TIMELINE)
    }

    fun openCourses() {
        onOpenTimetable()
    }

    fun openTab(tab: ScheduleTab) {
        when (tab) {
            ScheduleTab.TIMELINE -> openTimeline()
            ScheduleTab.DDL -> openDdl()
            ScheduleTab.EXAMS -> openExams()
            ScheduleTab.COURSES -> openCourses()
        }
    }

    // --- 过滤与显示设置 ---

    fun setDeadlineFilter(kind: ScheduleItemKind?) {
        local.value = local.value.copy(deadlineFilter = kind)
    }

    fun toggleShowCompletedDeadlines() {
        setShowCompletedDeadlines(!local.value.showCompletedDeadlines)
    }

    fun setShowCompletedDeadlines(value: Boolean) {
        prefs?.edit()?.putBoolean(SHOW_COMPLETED_KEY, value)?.apply()
        local.value = local.value.copy(showCompletedDeadlines = value)
    }

    fun setIncludeOnlineExamInNextExam(value: Boolean) {
        prefs?.edit()?.putBoolean(INCLUDE_ONLINE_EXAM_KEY, value)?.apply()
        local.value = local.value.copy(includeOnlineExam = value)
    }

    fun setHideRemoteCourses(value: Boolean) {
        vm.hideRemoteCourses(value)
    }

    // --- 编辑 ---

    fun openEditor(
        item: ScheduleItem? = null,
        initialKind: ScheduleItemKind = if (item != null) item.kind else ScheduleItemKind.EVENT,
        initialDate: LocalDate = local.value.selectedDate,
        initialCourseName: String = ""
    ) {
        local.value = local.value.copy(
            editor = ScheduleEditorRequest(
                item = item,
                initialKind = initialKind,
                initialDate = initialDate,
                initialCourseName = initialCourseName
            )
        )
    }

    fun addEventOn(date: LocalDate) {
        openEditor(item = null, initialKind = ScheduleItemKind.EVENT, initialDate = date)
    }

    fun addHomeworkFor(courseName: String) {
        openEditor(
            item = null,
            initialKind = ScheduleItemKind.HOMEWORK,
            initialDate = local.value.selectedDate,
            initialCourseName = courseName
        )
    }

    fun closeEditor() {
        local.value = local.value.copy(editor = null)
    }

    fun saveItem(item: ScheduleItem) {
        val key = currentAccountKey()
        if (key.isEmpty()) {
            local.value = local.value.copy(editor = null)
            return
        }
        val updated = storage.upsert(key, item)
        local.value = local.value.copy(items = updated, editor = null)
        onDataChanged()
    }

    fun deleteItem(id: String) {
        val key = currentAccountKey()
        if (key.isEmpty()) return
        val updated = storage.delete(key, id)
        val editor = local.value.editor
        local.value = local.value.copy(
            items = updated,
            editor = if (editor?.item?.id == id) null else editor
        )
        onDataChanged()
    }

    fun toggleCompleted(id: String) {
        val key = currentAccountKey()
        if (key.isEmpty()) return
        val updated = storage.toggleCompleted(key, id)
        local.value = local.value.copy(items = updated)
        onDataChanged()
    }

    fun postponeDeadline(id: String, byDays: Int = 1) {
        val key = currentAccountKey()
        if (key.isEmpty()) return
        val item = local.value.items.firstOrNull { it.id == id } ?: return
        val base = item.resolvedDeadline ?: item.endDate ?: item.startDate ?: System.currentTimeMillis()
        val next = base + byDays * 24L * 60L * 60L * 1000L
        var updatedItem = item.copy(
            deadline = next,
            deadlineAnchor = null,
            remainingSecondsAtSync = null,
            manualDeadline = true
        )
        if (item.kind == ScheduleItemKind.ONLINE_EXAM && item.startDate != null && item.startDate >= next) {
            updatedItem = updatedItem.copy(startDate = next - 60L * 60L * 1000L)
        }
        val updated = storage.upsert(key, updatedItem)
        local.value = local.value.copy(items = updated)
        onDataChanged()
    }

    // --- 供设置页与首页卡片使用的便捷查询 ---

    /**
     * 首页「下一场考试」可用候选：教务考试 + 未完成/未结束的考试类条目（线上考试按开关过滤）。
     * 本科生展示教务考试；非本科生仅展示自定义/线上考试。
     */
    fun nextExamItem(now: Long = System.currentTimeMillis()): Exam? {
        val uiState = snapshot(vm.state.value, local.value)
        val anchor = schoolToday()
        val official = if (uiState.includeOfficialExams) {
            uiState.officialExams.filter { !it.isEnded() }
        } else emptyList()
        val manual = uiState.items
            .filter { it.kind.isExamKind && !it.isEnded(now) }
            .filter { uiState.includeOnlineExamInNextExam || it.kind != ScheduleItemKind.ONLINE_EXAM }
            .map { it.toExamRecord() }
        return (official + manual)
            .sortedBy { it.startAt(anchor)?.toInstant()?.toEpochMilli() ?: Long.MAX_VALUE }
            .firstOrNull()
    }

    /** 手动条目与教务考试合并后的考试列表，按是否线上过滤。 */
    fun visibleExams(now: Long = System.currentTimeMillis(), includeHiddenOnline: Boolean = local.value.includeOnlineExam): List<Exam> {
        val state = vm.state.value
        val uiState = snapshot(state, local.value)
        return buildList {
            if (uiState.includeOfficialExams) addAll(uiState.officialExams)
            uiState.items.filter { it.kind.isExamKind }.forEach { item ->
                if (includeHiddenOnline || item.kind != ScheduleItemKind.ONLINE_EXAM) add(item.toExamRecord())
            }
        }
    }

    /** 是否有被开关隐藏的线上考试。 */
    fun hiddenOnlineExamCount(): Int {
        val state = vm.state.value
        val uiState = snapshot(state, local.value)
        if (local.value.includeOnlineExam) return 0
        return uiState.items.count { it.kind == ScheduleItemKind.ONLINE_EXAM }
    }

    /** 按范围获取日视图数据索引（供日程页与首页卡片复用）。 */
    fun dataIndex(timetable: Timetable? = vm.state.value.table): com.xatune.app.model.ScheduleDataIndex {
        val state = vm.state.value
        val uiState = snapshot(state, local.value)
        val weekOneMonday = timetable?.parsedMonday() ?: scheduleMondayOf(schoolToday())
        return com.xatune.app.model.ScheduleDataIndex(
            timetable = timetable,
            weekOneMonday = weekOneMonday,
            periodSchedule = uiState.periodSchedule,
            hideRemoteCourses = uiState.hideRemoteCourses,
            officialExams = uiState.officialExams,
            items = uiState.items
        )
    }
}
