package com.xatune.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xatune.app.data.SessionExpired
import com.xatune.app.data.WebLoginRequired
import com.xatune.app.model.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private enum class FreeClassroomSortOrder(val title: String) {
    NAME_ASC("按名称排序"),
    CAPACITY_DESC("容量从大到小"),
    CAPACITY_ASC("容量从小到大")
}

private enum class FreeClassroomPeriodPreset(
    val title: String,
    val start: Int?,
    val end: Int?
) {
    CURRENT("当前", null, null),
    P1_2("1-2", 1, 2),
    P3_4("3-4", 3, 4),
    P5_6("5-6", 5, 6),
    P7_8("7-8", 7, 8),
    P9_10("9-10", 9, 10),
    P11_12("11-12", 11, 12),
    ALL_DAY("全天", 1, 12)
}

private enum class FreeTimePickerTarget {
    START,
    END
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FreeClassroomScreen(
    state: UiState,
    model: HelperViewModel,
    onBack: () -> Unit,
    onRelogin: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current

    var options by remember { mutableStateOf(FreeClassroomOptions.fallback) }
    var selectedCampusId by remember { mutableStateOf("4") }
    var selectedDate by remember { mutableStateOf(schoolToday()) }
    var queryMode by remember { mutableStateOf(FreeClassroomQueryMode.PERIOD) }
    var startPeriod by remember { mutableIntStateOf(1) }
    var endPeriod by remember { mutableIntStateOf(2) }
    var startTimeMinutes by remember { mutableIntStateOf(8 * 60 + 20) }
    var endTimeMinutes by remember { mutableIntStateOf(10 * 60) }
    var showsCustomTimeEditor by remember { mutableStateOf(false) }

    var selectedBuilding by remember { mutableStateOf("") }
    var selectedType by remember { mutableStateOf("") }
    var minSeats by remember { mutableIntStateOf(0) }
    var sortOrder by remember { mutableStateOf(FreeClassroomSortOrder.NAME_ASC) }
    var searchText by remember { mutableStateOf("") }

    var result by remember { mutableStateOf<FreeClassroomSearchResult?>(null) }
    var isLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var needsLogin by remember { mutableStateOf(false) }

    var showFilterSheet by remember { mutableStateOf(false) }
    var showDatePicker by remember { mutableStateOf(false) }
    var timePickerTarget by remember { mutableStateOf<FreeTimePickerTarget?>(null) }

    var searchGeneration by remember { mutableIntStateOf(0) }
    var searchJob by remember { mutableStateOf<Job?>(null) }

    suspend fun performSearch() {
        searchGeneration += 1
        val generation = searchGeneration
        isLoading = true
        errorMessage = null
        needsLogin = false

        val query = FreeClassroomQuery(
            date = selectedDate,
            mode = queryMode,
            startPeriod = startPeriod,
            endPeriod = endPeriod,
            startTime = PeriodScheduleConfig.formatMinutes(startTimeMinutes),
            endTime = PeriodScheduleConfig.formatMinutes(endTimeMinutes),
            campusId = selectedCampusId
        )

        try {
            val fetched = model.searchFreeClassrooms(query)
            if (generation != searchGeneration) return
            result = fetched
            if (selectedBuilding.isNotEmpty() && fetched.items.none { it.building == selectedBuilding }) {
                selectedBuilding = ""
            }
            if (selectedType.isNotEmpty() && fetched.items.none { it.type == selectedType }) {
                selectedType = ""
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (generation != searchGeneration) return
            needsLogin = e is SessionExpired || e is WebLoginRequired
            errorMessage = model.formatFreeClassroomError(e)
        } finally {
            if (generation == searchGeneration) {
                isLoading = false
            }
        }
    }

    fun triggerSearch() {
        searchJob?.cancel()
        searchJob = scope.launch { performSearch() }
    }

    fun applyDefaultSelection(trigger: Boolean) {
        val def = FreeClassroomScheduleHelper.defaultSelection(schedule = state.periodSchedule)
        selectedDate = def.date
        startPeriod = def.startPeriod
        endPeriod = def.endPeriod
        queryMode = FreeClassroomQueryMode.PERIOD
        if (trigger) triggerSearch()
    }

    LaunchedEffect(Unit) {
        val savedCampusId = model.lastFreeClassroomCampusId()
        selectedCampusId = savedCampusId
        applyDefaultSelection(trigger = false)
        val fetchedOptions = try {
            model.fetchFreeClassroomOptions()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        if (fetchedOptions != null) {
            options = fetchedOptions
            if (selectedCampusId.isNotEmpty() && fetchedOptions.campuses.none { it.id == selectedCampusId }) {
                selectedCampusId = fetchedOptions.campuses.firstOrNull()?.id.orEmpty()
                model.saveFreeClassroomCampusId(selectedCampusId)
            }
        }
        performSearch()
    }

    BackHandler(onBack = onBack)

    val availableBuildings = remember(result) {
        result?.items.orEmpty()
            .map { it.building }
            .filter { it.isNotEmpty() }
            .distinct()
            .sortedBy { FreeClassroomScheduleHelper.buildingSortRank(it) }
    }

    val availableTypes = remember(result) {
        result?.items.orEmpty()
            .map { it.type }
            .filter { it.isNotEmpty() }
            .distinct()
            .sorted()
    }

    val filteredItems = remember(result, selectedBuilding, selectedType, minSeats, searchText, sortOrder) {
        val raw = result?.items.orEmpty()
        val query = searchText.trim()
        val filtered = raw.filter { item ->
            if (selectedBuilding.isNotEmpty() && item.building != selectedBuilding) return@filter false
            if (selectedType.isNotEmpty() && item.type != selectedType) return@filter false
            if (minSeats > 0 && item.capacity < minSeats) return@filter false
            if (query.isNotEmpty()) {
                val matches = item.name.contains(query, ignoreCase = true) ||
                    item.building.contains(query, ignoreCase = true) ||
                    item.type.contains(query, ignoreCase = true)
                if (!matches) return@filter false
            }
            true
        }
        when (sortOrder) {
            FreeClassroomSortOrder.NAME_ASC -> filtered.sortedWith { a, b ->
                val rankCmp = FreeClassroomScheduleHelper.buildingSortRank(a.building)
                    .compareTo(FreeClassroomScheduleHelper.buildingSortRank(b.building))
                if (rankCmp != 0) rankCmp else FreeClassroomScheduleHelper.compareNatural(a.name, b.name)
            }
            FreeClassroomSortOrder.CAPACITY_DESC -> filtered.sortedWith { a, b ->
                val capCmp = b.capacity.compareTo(a.capacity)
                if (capCmp != 0) capCmp else FreeClassroomScheduleHelper.compareNatural(a.name, b.name)
            }
            FreeClassroomSortOrder.CAPACITY_ASC -> filtered.sortedWith { a, b ->
                val capCmp = a.capacity.compareTo(b.capacity)
                if (capCmp != 0) capCmp else FreeClassroomScheduleHelper.compareNatural(a.name, b.name)
            }
        }
    }

    val groupedByBuilding = remember(filteredItems) {
        filteredItems
            .groupBy { it.building.ifEmpty { "其他" } }
            .entries
            .map { it.key to it.value }
            .sortedBy { FreeClassroomScheduleHelper.buildingSortRank(it.first) }
    }

    val hasLocalFilters = selectedBuilding.isNotEmpty() ||
        selectedType.isNotEmpty() ||
        minSeats > 0 ||
        searchText.trim().isNotEmpty()

    val hasActiveMenuFilter = minSeats > 0 ||
        selectedType.isNotEmpty() ||
        sortOrder != FreeClassroomSortOrder.NAME_ASC

    val currentDef = FreeClassroomScheduleHelper.defaultSelection(schedule = state.periodSchedule)
    val today = schoolToday()
    val tomorrow = today.plusDays(1)
    val isCustomDate = selectedDate != today && selectedDate != tomorrow

    val activeTimeSummary = remember(selectedDate, queryMode, startPeriod, endPeriod, startTimeMinutes, endTimeMinutes, state.periodSchedule) {
        val dateText = shortDateLabel(selectedDate, today, tomorrow)
        when (queryMode) {
            FreeClassroomQueryMode.PERIOD -> {
                val periodText = if (startPeriod == endPeriod) "第${startPeriod}节" else "第${startPeriod}-${endPeriod}节"
                val clock = Periods.range(startPeriod, endPeriod, state.periodSchedule)
                if (clock.isEmpty()) "$dateText · $periodText" else "$dateText · $periodText ($clock)"
            }
            FreeClassroomQueryMode.TIME -> {
                val startStr = PeriodScheduleConfig.formatMinutes(startTimeMinutes)
                val endStr = PeriodScheduleConfig.formatMinutes(endTimeMinutes)
                "$dateText · $startStr-$endStr"
            }
        }
    }

    val scrollBehavior = MiuixScrollBehavior()
    Scaffold(
        topBar = {
            TopAppBar(
                title = "空教室",
                navigationIcon = {
                    AppBackIconButton(onClick = onBack)
                },
                actions = {
                    IconButton(onClick = { showFilterSheet = true }) {
                        Icon(
                            imageVector = Icons.Default.Tune,
                            contentDescription = "排序与筛选",
                            tint = if (hasActiveMenuFilter) {
                                MiuixTheme.colorScheme.primary
                            } else {
                                MiuixTheme.colorScheme.onSurface
                            }
                        )
                    }
                    IconButton(
                        onClick = { triggerSearch() },
                        enabled = !isLoading
                    ) {
                        if (isLoading) {
                            CircularProgressIndicator(
                                size = 20.dp,
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                Icons.Default.Refresh,
                                contentDescription = "刷新",
                                tint = MiuixTheme.colorScheme.onSurface
                            )
                        }
                    }
                },
                scrollBehavior = scrollBehavior
            )
        }
    ) { padding ->
        ResponsiveWidthBox(
            modifier = Modifier
                .padding(padding)
                .consumeWindowInsets(padding)
                .fillMaxSize()
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                SearchCapsuleBar(
                    value = searchText,
                    onValueChange = { searchText = it },
                    placeholder = "筛选教室名称、教学楼或设备配置",
                    onSearch = { focusManager.clearFocus() },
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)
                )

                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    items(options.campuses, key = { "campus_${it.id}" }) { campus ->
                        FreeClassroomChip(
                            title = campus.name,
                            selected = selectedCampusId == campus.id,
                            onClick = {
                                selectedCampusId = campus.id
                                model.saveFreeClassroomCampusId(campus.id)
                                selectedBuilding = ""
                                triggerSearch()
                            }
                        )
                    }
                    item(key = "campus_all") {
                        FreeClassroomChip(
                            title = "全部校区",
                            selected = selectedCampusId.isEmpty(),
                            onClick = {
                                selectedCampusId = ""
                                model.saveFreeClassroomCampusId("")
                                selectedBuilding = ""
                                triggerSearch()
                            }
                        )
                    }
                    item(key = "campus_date_divider") {
                        Box(
                            modifier = Modifier
                                .padding(horizontal = 2.dp)
                                .width(1.dp)
                                .height(18.dp)
                                .background(MiuixTheme.colorScheme.dividerLine)
                        )
                    }
                    item(key = "date_today") {
                        FreeClassroomChip(
                            title = "今天",
                            selected = selectedDate == today,
                            onClick = {
                                selectedDate = today
                                triggerSearch()
                            }
                        )
                    }
                    item(key = "date_tomorrow") {
                        FreeClassroomChip(
                            title = "明天",
                            selected = selectedDate == tomorrow,
                            onClick = {
                                selectedDate = tomorrow
                                triggerSearch()
                            }
                        )
                    }
                    item(key = "date_picker") {
                        FreeClassroomChip(
                            title = if (isCustomDate) shortDateLabel(selectedDate, today, tomorrow) else "选日",
                            selected = isCustomDate,
                            leadingIcon = Icons.Default.CalendarToday,
                            onClick = { showDatePicker = true }
                        )
                    }
                }

                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    item(key = "preset_current") {
                        val selected = queryMode == FreeClassroomQueryMode.PERIOD &&
                            selectedDate == currentDef.date &&
                            startPeriod == currentDef.startPeriod &&
                            endPeriod == currentDef.endPeriod
                        FreeClassroomChip(
                            title = FreeClassroomPeriodPreset.CURRENT.title,
                            selected = selected,
                            onClick = { applyDefaultSelection(trigger = true) }
                        )
                    }
                    item(key = "preset_custom") {
                        val customLabel = when {
                            showsCustomTimeEditor -> "收起自选"
                            queryMode == FreeClassroomQueryMode.TIME -> "自选时间"
                            else -> "自选节次"
                        }
                        FreeClassroomChip(
                            title = customLabel,
                            selected = showsCustomTimeEditor || queryMode == FreeClassroomQueryMode.TIME,
                            onClick = { showsCustomTimeEditor = !showsCustomTimeEditor }
                        )
                    }
                    items(
                        items = FreeClassroomPeriodPreset.entries.filter { it != FreeClassroomPeriodPreset.CURRENT },
                        key = { "preset_${it.name}" }
                    ) { preset ->
                        val selected = queryMode == FreeClassroomQueryMode.PERIOD &&
                            startPeriod == preset.start &&
                            endPeriod == preset.end
                        FreeClassroomChip(
                            title = preset.title,
                            selected = selected,
                            onClick = {
                                queryMode = FreeClassroomQueryMode.PERIOD
                                startPeriod = preset.start ?: 1
                                endPeriod = preset.end ?: 2
                                triggerSearch()
                            }
                        )
                    }
                }

                AnimatedVisibility(visible = showsCustomTimeEditor) {
                    CustomTimePanel(
                        queryMode = queryMode,
                        startPeriod = startPeriod,
                        endPeriod = endPeriod,
                        startTimeMinutes = startTimeMinutes,
                        endTimeMinutes = endTimeMinutes,
                        periodSchedule = state.periodSchedule,
                        onSelectMode = { newMode ->
                            if (newMode != queryMode) {
                                queryMode = newMode
                                triggerSearch()
                            }
                        },
                        onSelectStartPeriod = { p ->
                            startPeriod = p
                            if (endPeriod < p) endPeriod = p
                            triggerSearch()
                        },
                        onSelectEndPeriod = { p ->
                            endPeriod = p
                            triggerSearch()
                        },
                        onPickStartTime = { timePickerTarget = FreeTimePickerTarget.START },
                        onPickEndTime = { timePickerTarget = FreeTimePickerTarget.END },
                        onSearchByTime = {
                            if (endTimeMinutes <= startTimeMinutes) {
                                endTimeMinutes = minOf(startTimeMinutes + 45, 23 * 60 + 59)
                            }
                            triggerSearch()
                        }
                    )
                }

                if (availableBuildings.isNotEmpty()) {
                    LazyRow(
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        item(key = "building_all") {
                            FreeClassroomChip(
                                title = "全部楼栋",
                                selected = selectedBuilding.isEmpty(),
                                onClick = { selectedBuilding = "" }
                            )
                        }
                        items(availableBuildings, key = { "building_$it" }) { building ->
                            FreeClassroomChip(
                                title = building,
                                selected = selectedBuilding == building,
                                onClick = {
                                    selectedBuilding = if (selectedBuilding == building) "" else building
                                }
                            )
                        }
                    }
                }

                AppPullToRefresh(
                    isRefreshing = isLoading && result != null,
                    onRefresh = { triggerSearch() },
                    topAppBarScrollBehavior = scrollBehavior,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    val currentResult = result
                    when {
                        isLoading && currentResult == null -> {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    CircularProgressIndicator()
                                    Text(
                                        text = "正在查询空教室…",
                                        style = MiuixTheme.textStyles.body2,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                    )
                                }
                            }
                        }

                        !isLoading && errorMessage == null && filteredItems.isEmpty() && currentResult != null -> {
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .nestedScroll(scrollBehavior.nestedScrollConnection),
                                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                item(key = "summary_empty") {
                                    FreeClassroomSummaryCard(
                                        filteredCount = 0,
                                        totalCount = currentResult.totalCount,
                                        itemCount = currentResult.items.size,
                                        activeTimeSummary = activeTimeSummary,
                                        buildingCount = 0,
                                        fetchedAtMillis = currentResult.fetchedAtMillis,
                                        selectedBuilding = selectedBuilding,
                                        selectedType = selectedType,
                                        minSeats = minSeats,
                                        hasLocalFilters = hasLocalFilters,
                                        onClearBuilding = { selectedBuilding = "" },
                                        onClearType = { selectedType = "" },
                                        onClearMinSeats = { minSeats = 0 }
                                    )
                                }
                                item(key = "empty_state") {
                                    EmptyState(
                                        title = if (hasLocalFilters) "没有符合筛选条件的空教室" else "当前时段暂无空闲教室",
                                        detail = if (hasLocalFilters) "可以放宽楼栋、类型或座位数筛选。" else "试试切换其他节次、日期或校区。",
                                        icon = Icons.Default.MeetingRoom,
                                        tint = CampusSemanticColors.freeClassroom(isSystemInDarkTheme()),
                                        primaryActionLabel = if (hasLocalFilters) "清除筛选" else null,
                                        onPrimaryAction = if (hasLocalFilters) ({
                                            selectedBuilding = ""
                                            selectedType = ""
                                            minSeats = 0
                                            searchText = ""
                                        }) else null,
                                        modifier = Modifier.padding(top = 12.dp)
                                    )
                                }
                            }
                        }

                        else -> {
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .nestedScroll(scrollBehavior.nestedScrollConnection),
                                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                errorMessage?.let { error ->
                                    item(key = "error_banner") {
                                        FreeClassroomErrorBanner(
                                            message = error,
                                            needsLogin = needsLogin,
                                            onRetry = { triggerSearch() },
                                            onRelogin = onRelogin,
                                            modifier = Modifier.padding(bottom = 10.dp)
                                        )
                                    }
                                }

                                if (currentResult != null) {
                                    item(key = "summary_banner") {
                                        FreeClassroomSummaryCard(
                                            filteredCount = filteredItems.size,
                                            totalCount = currentResult.totalCount,
                                            itemCount = currentResult.items.size,
                                            activeTimeSummary = activeTimeSummary,
                                            buildingCount = groupedByBuilding.size,
                                            fetchedAtMillis = currentResult.fetchedAtMillis,
                                            selectedBuilding = selectedBuilding,
                                            selectedType = selectedType,
                                            minSeats = minSeats,
                                            hasLocalFilters = hasLocalFilters,
                                            onClearBuilding = { selectedBuilding = "" },
                                            onClearType = { selectedType = "" },
                                            onClearMinSeats = { minSeats = 0 },
                                            modifier = Modifier.padding(bottom = 6.dp)
                                        )
                                    }

                                    if (selectedBuilding.isEmpty()) {
                                        groupedByBuilding.forEach { (building, rooms) ->
                                            item(key = "header_$building") {
                                                BuildingSectionHeader(
                                                    building = building,
                                                    count = rooms.size
                                                )
                                            }
                                            itemsIndexed(
                                                items = rooms,
                                                key = { _, room -> room.id }
                                            ) { index, room ->
                                                FreeClassroomRow(
                                                    room = room,
                                                    showCampus = selectedCampusId.isEmpty(),
                                                    shape = groupedItemShape(index, rooms.size)
                                                )
                                            }
                                        }
                                    } else if (filteredItems.isNotEmpty()) {
                                        item(key = "header_selected_$selectedBuilding") {
                                            BuildingSectionHeader(
                                                building = selectedBuilding,
                                                count = filteredItems.size
                                            )
                                        }
                                        itemsIndexed(
                                            items = filteredItems,
                                            key = { _, room -> room.id }
                                        ) { index, room ->
                                            FreeClassroomRow(
                                                room = room,
                                                showCampus = selectedCampusId.isEmpty(),
                                                shape = groupedItemShape(index, filteredItems.size)
                                            )
                                        }
                                    }
                                }

                                item(key = "bottom_spacer") {
                                    Spacer(Modifier.height(24.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showFilterSheet) {
        AppModalBottomSheet(onDismissRequest = { showFilterSheet = false }, skipPartiallyExpanded = false) { _ ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text(
                    text = "排序与筛选",
                    style = MiuixTheme.textStyles.headline1,
                    fontWeight = FontWeight.SemiBold
                )

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "排序方式",
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.primary
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FreeClassroomSortOrder.entries.forEach { order ->
                            AppFilterChip(
                                selected = sortOrder == order,
                                onClick = { sortOrder = order },
                                label = order.title
                            )
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "最少座位数",
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.primary
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(
                            0 to "不限",
                            30 to "至少 30 座",
                            60 to "至少 60 座",
                            100 to "至少 100 座",
                            150 to "至少 150 座"
                        ).forEach { (seats, label) ->
                            AppFilterChip(
                                selected = minSeats == seats,
                                onClick = { minSeats = seats },
                                label = label
                            )
                        }
                    }
                }

                if (availableTypes.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "教室类型",
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.primary
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            AppFilterChip(
                                selected = selectedType.isEmpty(),
                                onClick = { selectedType = "" },
                                label = "全部类型"
                            )
                            availableTypes.forEach { typeName ->
                                AppFilterChip(
                                    selected = selectedType == typeName,
                                    onClick = { selectedType = typeName },
                                    label = typeName
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showDatePicker) {
        AppDatePickerDialog(
            initialDate = selectedDate,
            onDismissRequest = { showDatePicker = false },
            onConfirm = { picked ->
                selectedDate = picked
                triggerSearch()
                showDatePicker = false
            }
        )
    }

    timePickerTarget?.let { target ->
        val initialMinutes = if (target == FreeTimePickerTarget.START) startTimeMinutes else endTimeMinutes
        AppTimePickerDialog(
            initialHour = (initialMinutes / 60).coerceIn(0, 23),
            initialMinute = (initialMinutes % 60).coerceIn(0, 59),
            title = if (target == FreeTimePickerTarget.START) "开始时间" else "结束时间",
            onDismissRequest = { timePickerTarget = null },
            onConfirm = { hour, minute ->
                val minutes = hour * 60 + minute
                if (target == FreeTimePickerTarget.START) {
                    startTimeMinutes = minutes
                } else {
                    endTimeMinutes = minutes
                }
                timePickerTarget = null
            }
        )
    }
}

@Composable
private fun FreeClassroomChip(
    title: String,
    selected: Boolean,
    leadingIcon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    onClick: () -> Unit
) {
    val dark = isSystemInDarkTheme()
    val tint = if (title == "全部楼栋") MiuixTheme.colorScheme.primary else CampusSemanticColors.freeClassroom(dark)
    SemanticFilterPill(
        label = title,
        selected = selected,
        tint = tint,
        leadingIcon = leadingIcon,
        onClick = onClick
    )
}

@Composable
private fun CustomTimePanel(
    queryMode: FreeClassroomQueryMode,
    startPeriod: Int,
    endPeriod: Int,
    startTimeMinutes: Int,
    endTimeMinutes: Int,
    periodSchedule: PeriodScheduleConfig,
    onSelectMode: (FreeClassroomQueryMode) -> Unit,
    onSelectStartPeriod: (Int) -> Unit,
    onSelectEndPeriod: (Int) -> Unit,
    onPickStartTime: () -> Unit,
    onPickEndTime: () -> Unit,
    onSearchByTime: () -> Unit
) {
    var showStartMenu by remember { mutableStateOf(false) }
    var showEndMenu by remember { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MiuixTheme.colorScheme.surfaceContainer,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 6.dp)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            AppSegmentedBar(
                options = FreeClassroomQueryMode.entries.map { it.title },
                selectedIndex = FreeClassroomQueryMode.entries.indexOf(queryMode),
                onSelect = { onSelectMode(FreeClassroomQueryMode.entries[it]) },
                modifier = Modifier.fillMaxWidth()
            )

            if (queryMode == FreeClassroomQueryMode.PERIOD) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box {
                        PeriodDropdownChip(
                            text = "第${startPeriod}节",
                            onClick = { showStartMenu = true }
                        )
                        AppDropdownMenu(
                            expanded = showStartMenu,
                            onDismissRequest = { showStartMenu = false }
                        ) {
                            (1..12).forEach { period ->
                                AppDropdownMenuItem(
                                    text = "第${period}节",
                                    selected = startPeriod == period,
                                    trailingIcon = {
                                        if (startPeriod == period) {
                                            Icon(Icons.Default.Check, contentDescription = null, tint = MiuixTheme.colorScheme.primary)
                                        }
                                    },
                                    onClick = {
                                        showStartMenu = false
                                        onSelectStartPeriod(period)
                                    }
                                )
                            }
                        }
                    }

                    Text(
                        text = "至",
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )

                    Box {
                        PeriodDropdownChip(
                            text = "第${endPeriod}节",
                            onClick = { showEndMenu = true }
                        )
                        AppDropdownMenu(
                            expanded = showEndMenu,
                            onDismissRequest = { showEndMenu = false }
                        ) {
                            (startPeriod..12).forEach { period ->
                                AppDropdownMenuItem(
                                    text = "第${period}节",
                                    selected = endPeriod == period,
                                    trailingIcon = {
                                        if (endPeriod == period) {
                                            Icon(Icons.Default.Check, contentDescription = null, tint = MiuixTheme.colorScheme.primary)
                                        }
                                    },
                                    onClick = {
                                        showEndMenu = false
                                        onSelectEndPeriod(period)
                                    }
                                )
                            }
                        }
                    }

                    Spacer(Modifier.weight(1f))

                    Text(
                        text = Periods.range(startPeriod, endPeriod, periodSchedule),
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PeriodDropdownChip(
                        text = PeriodScheduleConfig.formatMinutes(startTimeMinutes),
                        onClick = onPickStartTime
                    )
                    Text(
                        text = "至",
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                    PeriodDropdownChip(
                        text = PeriodScheduleConfig.formatMinutes(endTimeMinutes),
                        onClick = onPickEndTime
                    )
                    Spacer(Modifier.weight(1f))
                    AppPrimaryButton(
                        onClick = onSearchByTime,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                    ) {
                        Text("查询", color = MiuixTheme.colorScheme.onPrimary)
                    }
                }
            }
        }
    }
}

@Composable
private fun PeriodDropdownChip(
    text: String,
    onClick: () -> Unit
) {
    val freeTint = rememberHarmonizedSemantic(CampusSemanticColors.freeClassroom(isSystemInDarkTheme()))
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = freeTint.copy(alpha = 0.14f),
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = text,
                style = MiuixTheme.textStyles.body2,
                fontWeight = FontWeight.Medium,
                color = freeTint
            )
            Icon(
                imageVector = Icons.Default.UnfoldMore,
                contentDescription = null,
                tint = freeTint,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

@Composable
private fun FreeClassroomErrorBanner(
    message: String,
    needsLogin: Boolean,
    onRetry: () -> Unit,
    onRelogin: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MiuixTheme.colorScheme.errorContainer,
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Warning,
                contentDescription = null,
                tint = MiuixTheme.colorScheme.onErrorContainer,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = message,
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onErrorContainer,
                modifier = Modifier.weight(1f)
            )
            val btnColor = MiuixTheme.colorScheme.onErrorContainer
            if (needsLogin) {
                AppTextActionButton(onClick = onRelogin, contentColor = btnColor) {
                    Text("重新登录", color = btnColor)
                }
            } else {
                AppTextActionButton(onClick = onRetry, contentColor = btnColor) {
                    Text("重试", color = btnColor)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FreeClassroomSummaryCard(
    filteredCount: Int,
    totalCount: Int,
    itemCount: Int,
    activeTimeSummary: String,
    buildingCount: Int,
    fetchedAtMillis: Long,
    selectedBuilding: String,
    selectedType: String,
    minSeats: Int,
    hasLocalFilters: Boolean,
    onClearBuilding: () -> Unit,
    onClearType: () -> Unit,
    onClearMinSeats: () -> Unit,
    modifier: Modifier = Modifier
) {
    val dark = isSystemInDarkTheme()
    val freeTint = CampusSemanticColors.freeClassroom(dark)
    ContentCard(
        modifier = modifier.fillMaxWidth(),
        tint = freeTint
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            CardHeader(
                title = "$filteredCount 间空闲教室",
                icon = Icons.Default.MeetingRoom,
                tint = freeTint,
                trailingText = if (totalCount > itemCount) "全量 $totalCount 间" else null
            )
            Text(
                text = activeTimeSummary,
                style = MiuixTheme.textStyles.footnote2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            if (hasLocalFilters) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (selectedBuilding.isNotEmpty()) {
                        ActiveFilterPill(title = selectedBuilding, onClear = onClearBuilding)
                    }
                    if (selectedType.isNotEmpty()) {
                        ActiveFilterPill(title = selectedType, onClear = onClearType)
                    }
                    if (minSeats > 0) {
                        ActiveFilterPill(title = "≥ $minSeats 座", onClear = onClearMinSeats)
                    }
                }
            } else {
                Text(
                    text = "共涉及 $buildingCount 栋楼 · 更新于 ${formatBeijingTime(fetchedAtMillis)}",
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                )
            }
        }
    }
}

@Composable
private fun ActiveFilterPill(
    title: String,
    onClear: () -> Unit
) {
    val freeTint = rememberHarmonizedSemantic(CampusSemanticColors.freeClassroom(isSystemInDarkTheme()))
    val shape = CircleShape
    Surface(
        shape = shape,
        color = freeTint.copy(alpha = if (isSystemInDarkTheme()) 0.22f else 0.14f),
        modifier = Modifier
            .clip(shape)
            .clickable(onClick = onClear)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = title,
                style = MiuixTheme.textStyles.footnote2,
                fontWeight = FontWeight.Medium,
                color = freeTint
            )
            Icon(
                imageVector = Icons.Default.Close,
                contentDescription = "移除筛选",
                tint = freeTint,
                modifier = Modifier.size(12.dp)
            )
        }
    }
}

@Composable
private fun BuildingSectionHeader(
    building: String,
    count: Int
) {
    val freeTint = rememberHarmonizedSemantic(CampusSemanticColors.freeClassroom(isSystemInDarkTheme()))
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 6.dp, end = 6.dp, top = 12.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = building,
            style = MiuixTheme.textStyles.subtitle,
            fontWeight = FontWeight.SemiBold,
            color = freeTint,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = "$count 间",
            style = MiuixTheme.textStyles.footnote2,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
        )
    }
}

@Composable
private fun FreeClassroomRow(
    room: FreeClassroom,
    showCampus: Boolean,
    shape: Shape
) {
    Surface(
        shape = shape,
        color = MiuixTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = room.name,
                    style = MiuixTheme.textStyles.body1,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val details = buildList {
                    if (room.type.isNotEmpty()) add(room.type)
                    if (showCampus && room.campus.isNotEmpty()) add(room.campus)
                }
                if (details.isNotEmpty()) {
                    Text(
                        text = details.joinToString(" · "),
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (room.capacity > 0) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MiuixTheme.colorScheme.surfaceContainerHighest
                ) {
                    Text(
                        text = "${room.capacity} 座",
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }
        }
    }
}

private fun shortDateLabel(date: LocalDate, today: LocalDate, tomorrow: LocalDate): String = when (date) {
    today -> "今天"
    tomorrow -> "明天"
    else -> {
        val weekday = "一二三四五六日"[date.dayOfWeek.value - 1]
        String.format(Locale.US, "%d/%d 周%s", date.monthValue, date.dayOfMonth, weekday)
    }
}

private fun formatBeijingTime(millis: Long): String {
    val time = ZonedDateTime.ofInstant(Instant.ofEpochMilli(millis), SchoolZone)
    return time.format(DateTimeFormatter.ofPattern("HH:mm", Locale.US))
}
