package com.xatune.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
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
import java.time.ZoneOffset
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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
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

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("空教室", fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    IconButton(onClick = { showFilterSheet = true }) {
                        Icon(
                            imageVector = Icons.Default.Tune,
                            contentDescription = "排序与筛选",
                            tint = if (hasActiveMenuFilter) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                LocalContentColor.current
                            }
                        )
                    }
                    IconButton(
                        onClick = { triggerSearch() },
                        enabled = !isLoading
                    ) {
                        if (isLoading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(Icons.Default.Refresh, contentDescription = "刷新")
                        }
                    }
                }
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
                OutlinedTextField(
                    value = searchText,
                    onValueChange = { searchText = it },
                    placeholder = { Text("筛选教室名称、教学楼或设备配置") },
                    singleLine = true,
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    trailingIcon = {
                        if (searchText.isNotEmpty()) {
                            IconButton(onClick = { searchText = "" }) {
                                Icon(Icons.Default.Close, contentDescription = "清除")
                            }
                        }
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                )

                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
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
                        VerticalDivider(
                            modifier = Modifier
                                .height(18.dp)
                                .padding(horizontal = 2.dp)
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
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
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
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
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

                PullToRefreshBox(
                    isRefreshing = isLoading && result != null,
                    onRefresh = { triggerSearch() },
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
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        !isLoading && errorMessage == null && filteredItems.isEmpty() && currentResult != null -> {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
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
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 48.dp, horizontal = 16.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.MeetingRoom,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(40.dp)
                                            )
                                            Text(
                                                text = if (hasLocalFilters) "没有符合筛选条件的空教室" else "当前时段暂无空闲教室",
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            Text(
                                                text = if (hasLocalFilters) "可以放宽楼栋、类型或座位数筛选。" else "试试切换其他节次、日期或校区。",
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            if (hasLocalFilters) {
                                                Spacer(Modifier.height(4.dp))
                                                Button(
                                                    onClick = {
                                                        selectedBuilding = ""
                                                        selectedType = ""
                                                        minSeats = 0
                                                        searchText = ""
                                                    }
                                                ) {
                                                    Text("清除筛选")
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        else -> {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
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
        ModalBottomSheet(onDismissRequest = { showFilterSheet = false }) {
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
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "排序方式",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FreeClassroomSortOrder.entries.forEach { order ->
                            FilterChip(
                                selected = sortOrder == order,
                                onClick = { sortOrder = order },
                                label = { Text(order.title) }
                            )
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "最少座位数",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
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
                            FilterChip(
                                selected = minSeats == seats,
                                onClick = { minSeats = seats },
                                label = { Text(label) }
                            )
                        }
                    }
                }

                if (availableTypes.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "教室类型",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilterChip(
                                selected = selectedType.isEmpty(),
                                onClick = { selectedType = "" },
                                label = { Text("全部类型") }
                            )
                            availableTypes.forEach { typeName ->
                                FilterChip(
                                    selected = selectedType == typeName,
                                    onClick = { selectedType = typeName },
                                    label = { Text(typeName) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showDatePicker) {
        val initialMillis = remember(selectedDate) {
            selectedDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        }
        val datePickerState = rememberDatePickerState(initialSelectedDateMillis = initialMillis)
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        datePickerState.selectedDateMillis?.let { millis ->
                            selectedDate = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()
                            triggerSearch()
                        }
                        showDatePicker = false
                    }
                ) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) { Text("取消") }
            }
        ) {
            DatePicker(state = datePickerState)
        }
    }

    timePickerTarget?.let { target ->
        val initialMinutes = if (target == FreeTimePickerTarget.START) startTimeMinutes else endTimeMinutes
        val pickerState = rememberTimePickerState(
            initialHour = (initialMinutes / 60).coerceIn(0, 23),
            initialMinute = (initialMinutes % 60).coerceIn(0, 59),
            is24Hour = true
        )
        AlertDialog(
            onDismissRequest = { timePickerTarget = null },
            title = { Text(if (target == FreeTimePickerTarget.START) "开始时间" else "结束时间") },
            text = { TimeInput(state = pickerState) },
            confirmButton = {
                TextButton(
                    onClick = {
                        val minutes = pickerState.hour * 60 + pickerState.minute
                        if (target == FreeTimePickerTarget.START) {
                            startTimeMinutes = minutes
                        } else {
                            endTimeMinutes = minutes
                        }
                        timePickerTarget = null
                    }
                ) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = { timePickerTarget = null }) { Text("取消") }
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
    val shape = RoundedCornerShape(999.dp)
    Surface(
        shape = shape,
        color = if (selected) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        modifier = Modifier
            .clip(shape)
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            leadingIcon?.let { icon ->
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (selected) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.size(14.dp)
                )
            }
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (selected) {
                    MaterialTheme.colorScheme.onPrimary
                } else {
                    MaterialTheme.colorScheme.onSurface
                }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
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
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                FreeClassroomQueryMode.entries.forEachIndexed { index, mode ->
                    SegmentedButton(
                        selected = queryMode == mode,
                        onClick = { onSelectMode(mode) },
                        shape = SegmentedButtonDefaults.itemShape(
                            index = index,
                            count = FreeClassroomQueryMode.entries.size
                        )
                    ) {
                        Text(mode.title)
                    }
                }
            }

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
                        DropdownMenu(
                            expanded = showStartMenu,
                            onDismissRequest = { showStartMenu = false }
                        ) {
                            (1..12).forEach { period ->
                                DropdownMenuItem(
                                    text = { Text("第${period}节") },
                                    trailingIcon = {
                                        if (startPeriod == period) {
                                            Icon(Icons.Default.Check, contentDescription = null)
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
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Box {
                        PeriodDropdownChip(
                            text = "第${endPeriod}节",
                            onClick = { showEndMenu = true }
                        )
                        DropdownMenu(
                            expanded = showEndMenu,
                            onDismissRequest = { showEndMenu = false }
                        ) {
                            (startPeriod..12).forEach { period ->
                                DropdownMenuItem(
                                    text = { Text("第${period}节") },
                                    trailingIcon = {
                                        if (endPeriod == period) {
                                            Icon(Icons.Default.Check, contentDescription = null)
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
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    PeriodDropdownChip(
                        text = PeriodScheduleConfig.formatMinutes(endTimeMinutes),
                        onClick = onPickEndTime
                    )
                    Spacer(Modifier.weight(1f))
                    Button(
                        onClick = onSearchByTime,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                    ) {
                        Text("查询")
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
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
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
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.primary
            )
            Icon(
                imageVector = Icons.Default.UnfoldMore,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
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
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.errorContainer,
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
                tint = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.weight(1f)
            )
            if (needsLogin) {
                TextButton(onClick = onRelogin) {
                    Text("重新登录")
                }
            } else {
                TextButton(onClick = onRetry) {
                    Text("重试")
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
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "$filteredCount 间空闲教室",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                if (totalCount > itemCount) {
                    Text(
                        text = "（全量 $totalCount 间）",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.weight(1f))
                Text(
                    text = activeTimeSummary,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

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
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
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
    val shape = RoundedCornerShape(999.dp)
    Surface(
        shape = shape,
        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
        modifier = Modifier
            .clip(shape)
            .clickable(onClick = onClear)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
            Icon(
                imageVector = Icons.Default.Close,
                contentDescription = "移除筛选",
                tint = MaterialTheme.colorScheme.primary,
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
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 6.dp, end = 6.dp, top = 12.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = building,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = "$count 间",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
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
        color = MaterialTheme.colorScheme.surfaceContainerLow,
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
                    style = MaterialTheme.typography.bodyLarge,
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
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (room.capacity > 0) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHighest
                ) {
                    Text(
                        text = "${room.capacity} 座",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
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
