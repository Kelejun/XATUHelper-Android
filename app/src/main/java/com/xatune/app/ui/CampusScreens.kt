package com.xatune.app.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Assignment
import androidx.compose.material.icons.automirrored.filled.EventNote
import androidx.compose.material.icons.filled.*
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.xatune.app.model.*
import com.xatune.app.platform.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.*
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

private fun moneyTime(at: Long) = Instant.ofEpochMilli(at).atZone(SchoolZone).format(DateTimeFormatter.ofPattern("MM-dd HH:mm"))

@Composable
private fun CampusFrame(
    title: String,
    state: CampusState,
    onBack: () -> Unit,
    onRefresh: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit
) {
    val scrollBehavior = MiuixScrollBehavior()
    Scaffold(
        topBar = {
            TopAppBar(
                title = title,
                navigationIcon = {
                    AppBackIconButton(onClick = onBack)
                },
                actions = {
                    if (onRefresh != null) {
                        IconButton(onClick = onRefresh, enabled = !state.busy) {
                            Icon(
                                Icons.Default.Refresh,
                                "刷新$title",
                                tint = if (!state.busy) MiuixTheme.colorScheme.onSurface else MiuixTheme.colorScheme.disabledOnSurface
                            )
                        }
                    }
                    actions()
                },
                scrollBehavior = scrollBehavior
            )
        }
    ) { padding ->
        ResponsiveWidthBox(
            modifier = Modifier
                .padding(padding)
                .consumeWindowInsets(padding)
                .imePadding()
                .fillMaxSize()
                .nestedScroll(scrollBehavior.nestedScrollConnection)
        ) {
            Column(Modifier.fillMaxSize()) {
                LoadingProgress(state.busy)
                Reveal(state.error != null) {
                    state.error?.let {
                        Surface(
                            color = MiuixTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)
                        ) {
                            Text(it, Modifier.padding(14.dp), color = MiuixTheme.colorScheme.onErrorContainer, style = MiuixTheme.textStyles.footnote1)
                        }
                    }
                }
                content()
            }
        }
    }
}

@Composable
fun ElectricityScreen(
    controller: CampusController,
    onBack: () -> Unit,
    onWeb: () -> Unit,
    onHistory: (() -> Unit)? = null,
    showDiagnostics: Boolean = false
) {
    val state by controller.state.collectAsStateWithLifecycle()
    val listState = rememberPersistedLazyListState("electricity")
    LaunchedEffect(state.electric?.checkedAt) { if (state.electric != null) listState.animateScrollToItem(0) }
    var confirmUnbind by remember { mutableStateOf(false) }
    var usageChart by rememberSaveable { mutableStateOf(true) }
    var roomSearch by rememberSaveable { mutableStateOf("") }
    var overflow by remember { mutableStateOf(false) }
    val isAmount = state.dorm?.isAmountBalance == true
    val unit = state.dorm?.balanceUnit ?: "度"
    val balanceLabel = state.dorm?.balanceLabel ?: "剩余电量"
    val low = state.electric?.balance?.toBigDecimalOrNull()?.let { it < 10.toBigDecimal() } == true
    LaunchedEffect(state.building?.id) { roomSearch = "" }

    CampusFrame(
        title = "电费",
        state = state,
        onBack = onBack,
        actions = {
            if (state.dorm != null) {
                Box {
                    IconButton(onClick = { overflow = true }) {
                        Icon(Icons.Default.MoreVert, "更多选项", tint = MiuixTheme.colorScheme.onSurface)
                    }
                    AppDropdownMenu(expanded = overflow, onDismissRequest = { overflow = false }) {
                        AppDropdownMenuItem(
                            text = "更换宿舍",
                            leadingIcon = { Icon(Icons.Default.SwapHoriz, null, Modifier.size(20.dp), tint = MiuixTheme.colorScheme.onSurface) },
                            enabled = !state.busy,
                            onClick = { overflow = false; roomSearch = ""; controller.selectDorm() }
                        )
                        AppDropdownMenuItem(
                            text = "解除宿舍绑定",
                            textColor = MiuixTheme.colorScheme.error,
                            leadingIcon = { Icon(Icons.Default.LinkOff, null, Modifier.size(20.dp), tint = MiuixTheme.colorScheme.error) },
                            enabled = !state.busy,
                            onClick = { overflow = false; confirmUnbind = true }
                        )
                    }
                }
            }
        }
    ) {
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.fillMaxSize().testTag("electricity")
        ) {
            if (state.dorm == null) {
                item {
                    EmptyState(
                        title = "选择宿舍",
                        detail = "绑定楼栋和房间后，即可查看宿舍电费余额与每日用量趋势。",
                        icon = Icons.Default.Bolt,
                        tint = CampusSemanticColors.electricity(isSystemInDarkTheme()),
                        primaryActionLabel = "选择宿舍",
                        onPrimaryAction = { if (!state.busy) { roomSearch = ""; controller.selectDorm() } },
                        secondaryActionLabel = "电费充值",
                        onSecondaryAction = onWeb
                    )
                }
            } else {
                item {
                    val dark = isSystemInDarkTheme()
                    val electricTint = if (low) CampusSemanticColors.overdue(dark) else CampusSemanticColors.electricity(dark)
                    ContentCard(
                        modifier = Modifier.fillMaxWidth(),
                        tint = electricTint
                    ) {
                        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            CardHeader(
                                title = balanceLabel,
                                icon = Icons.Default.Bolt,
                                tint = electricTint
                            )
                            Text(
                                state.dorm?.label.orEmpty(),
                                style = MiuixTheme.textStyles.headline1,
                                fontWeight = FontWeight.SemiBold
                            )
                            AnimatedContent(state.electric?.let { "${it.balance} $unit" } ?: "—", label = "electricBalance") { balance ->
                                Text(
                                    balance,
                                    style = MiuixTheme.textStyles.title1,
                                    fontWeight = FontWeight.Bold,
                                    color = if (low) rememberHarmonizedSemantic(electricTint) else MiuixTheme.colorScheme.onSurface,
                                    modifier = Modifier.testTag("electricBalance")
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    state.electric?.let { "更新于 ${moneyTime(it.checkedAt)}" } ?: "暂未查询",
                                    style = MiuixTheme.textStyles.footnote1,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    AppSecondaryButton(onClick = onWeb) {
                                        Text("电费充值", color = MiuixTheme.colorScheme.onSecondaryVariant)
                                    }
                                    AppTonalIconButton(onClick = controller::refreshElectricity, enabled = !state.busy) {
                                        Icon(
                                            Icons.Default.Refresh,
                                            "刷新电费",
                                            tint = if (!state.busy) MiuixTheme.colorScheme.onSecondaryVariant else MiuixTheme.colorScheme.disabledOnSurface
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                item {
                    GroupedSection(
                        title = if (usageChart) (if (isAmount) "近30天消费" else "近30天用量") else "近7天余额",
                        footer = "每天查询余额后自动记录；含充值区间使用非充值日均值估算。"
                    ) {
                        item { shape ->
                            Surface(shape = shape, color = MiuixTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    AppSegmentedBar(
                                        options = listOf(if (isAmount) "30天消费" else "30天用电", "余额趋势"),
                                        selectedIndex = if (usageChart) 0 else 1,
                                        onSelect = { usageChart = it == 0 },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    if (usageChart) {
                                        ElectricUsageChart(electricUsage(state.history), isAmount = isAmount)
                                    } else {
                                        BalanceChart(
                                            state.history.filter { runCatching { LocalDate.parse(it.day) in schoolToday().minusDays(6)..schoolToday() }.getOrDefault(false) },
                                            false,
                                            unit = unit
                                        )
                                    }
                                }
                            }
                        }
                        if (onHistory != null) {
                            item { shape ->
                                GroupedNavigationRow(
                                    shape = shape,
                                    title = "历史余额",
                                    value = "${state.history.size} 条",
                                    icon = Icons.Default.History,
                                    onClick = onHistory
                                )
                            }
                        }
                    }
                }

                item {
                    val dorm = state.dorm
                    GroupedSection(title = "宿舍") {
                        item { shape ->
                            GroupedValueRow(shape = shape, title = "房间", value = dorm?.label.orEmpty(), icon = Icons.Default.MeetingRoom)
                        }
                        if (dorm != null && dorm.area.name.isNotBlank() && dorm.area.name != dorm.building.name) {
                            item { shape ->
                                GroupedValueRow(shape = shape, title = "校区", value = dorm.area.name, icon = Icons.Default.LocationCity)
                            }
                        }
                        item { shape ->
                            GroupedNavigationRow(
                                shape = shape,
                                title = "更换宿舍",
                                icon = Icons.Default.SwapHoriz,
                                enabled = !state.busy,
                                onClick = { roomSearch = ""; controller.selectDorm() }
                            )
                        }
                    }
                }
            }

            if (showDiagnostics) {
                item {
                    DiagnosticExport("电费") {
                        "电费诊断\n有宿舍：${state.dorm != null}\n有余额缓存：${state.electric != null}\n更新毫秒：${state.electric?.checkedAt ?: 0}\n历史记录：${state.history.size}\n加载中：${state.busy}\n失败：${state.error != null}"
                    }
                }
            }
        }
    }

    if (state.selecting) {
        KeyboardAwareBottomSheet(
            title = "选择宿舍",
            onDismissRequest = { controller.closeSelector() },
            dismissEnabled = !state.busy,
            sheetTestTag = "dormSelectorSheet",
            headerActions = { sheet ->
                IconButton(
                    onClick = sheet.dismiss,
                    enabled = !state.busy,
                    modifier = Modifier.testTag("dormSelectorClose")
                ) {
                    Icon(Icons.Default.Close, contentDescription = "关闭", tint = MiuixTheme.colorScheme.onSurface)
                }
            },
            footer = { sheet ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    AppOutlinedButton(
                        onClick = sheet.dismiss,
                        enabled = !state.busy,
                        modifier = Modifier.weight(1f)
                    ) { Text("取消", color = if (!state.busy) MiuixTheme.colorScheme.onSurface else MiuixTheme.colorScheme.disabledOnSurface) }
                    AppPrimaryButton(
                        onClick = {
                            sheet.hideKeyboard()
                            controller.bindDorm()
                        },
                        enabled = !state.busy && state.room != null,
                        modifier = Modifier.weight(1f)
                    ) { Text("保存并查询", color = if (!state.busy && state.room != null) MiuixTheme.colorScheme.onPrimary else MiuixTheme.colorScheme.disabledOnSurface) }
                }
            }
        ) { sheet ->
            OptionPicker("电费项目", state.projects, state.project, state.busy, controller::project)
            OptionPicker("校区", state.areas, state.area, state.busy || state.project == null, controller::area)
            OptionPicker("楼栋", state.buildings, state.building, state.busy || state.area == null, controller::building)
            if (state.building != null) {
                AppTextField(
                    value = roomSearch,
                    onValueChange = { roomSearch = it },
                    label = "筛选房间",
                    supportingText = "输入房间号缩小选项，最多显示 100 项",
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { sheet.hideKeyboard() }),
                    modifier = Modifier.fillMaxWidth().testTag("roomSearch")
                )
            }
            OptionPicker("房间", state.rooms.filter { roomSearch.isBlank() || roomSearch in it.name }, state.room, state.busy || state.building == null, controller::room)
        }
    }

    if (confirmUnbind) {
        AppAlertDialog(
            onDismissRequest = { confirmUnbind = false },
            title = "解除绑定？",
            summary = "历史仍按原宿舍保存，重新绑定后可查看。",
            confirmText = "解除绑定",
            confirmDestructive = true,
            onConfirm = { confirmUnbind = false; controller.unbind() },
            dismissText = "取消"
        )
    }
}

@Composable
fun ElectricityHistoryScreen(controller: CampusController, onBack: () -> Unit) {
    val state by controller.state.collectAsStateWithLifecycle()
    val isAmount = state.dorm?.isAmountBalance == true
    val unit = state.dorm?.balanceUnit ?: "度"
    val grouped = remember(state.history) {
        state.history.asReversed().groupBy { it.day.take(7) }
    }
    CampusFrame("历史余额", state, onBack) {
        LazyColumn(
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.fillMaxSize().testTag("electricityHistory")
        ) {
            if (state.history.isEmpty()) {
                item { EmptyState("暂无历史记录", "每次查询宿舍电费后，系统会自动按天保存一条余额记录。", Icons.Default.History) }
            } else {
                grouped.forEach { (month, records) ->
                    item(key = month) {
                        GroupedSection(title = month) {
                            records.forEach { record ->
                                val index = state.history.indexOf(record)
                                val used = dailyDeduction(state.history.getOrNull(index - 1), record)
                                item { shape ->
                                    GroupedValueRow(
                                        shape = shape,
                                        title = record.day,
                                        subtitle = used?.let { "较昨日${if (isAmount) "消费" else "用电"}约 ${it.toPlainString()} $unit" } ?: "充值或缺少相邻日记录",
                                        value = "${record.balance} $unit"
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable private fun OptionPicker(title: String, options: List<CampusOption>, selected: CampusOption?, disabled: Boolean, onPick: (CampusOption) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val enabled = !disabled && options.isNotEmpty()
    val fgColor = if (enabled) MiuixTheme.colorScheme.onSurface else MiuixTheme.colorScheme.disabledOnSurface
    Box {
        AppOutlinedButton(
            onClick = {
                focusManager.clearFocus(force = true)
                keyboardController?.hide()
                expanded = true
            },
            enabled = enabled,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("$title：${selected?.name ?: if (options.isEmpty()) "暂无选项" else "请选择"}", Modifier.weight(1f), color = fgColor)
            Icon(Icons.Default.ArrowDropDown, null, tint = fgColor)
        }
        AppDropdownMenu(expanded, { expanded = false }) {
            options.take(100).forEach { option ->
                AppDropdownMenuItem(
                    text = option.name,
                    selected = option.id == selected?.id,
                    onClick = { expanded = false; onPick(option) }
                )
            }
        }
    }
}

@Composable private fun BalanceChart(records: List<DailyBalance>, usage: Boolean, unit: String = "度") {
    val points = records.mapNotNull { r -> r.balance.toFloatOrNull()?.let { r.day to it } }
    val color = rememberHarmonizedSemantic(CampusSemanticColors.electricity(isSystemInDarkTheme()))
    if (points.isEmpty()) { InfoPanel("累计查询两天后显示趋势"); return }
    Text(points.joinToString("；") { "${it.first.takeLast(5)} ${it.second} $unit" }, style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
    Canvas(Modifier.fillMaxWidth().height(120.dp).padding(12.dp).semantics { contentDescription = if (usage) "每日用电估算图" else "每日余额趋势图" }) {
        val min = points.minOf { it.second }; val max = points.maxOf { it.second }; val range = (max - min).coerceAtLeast(1f)
        val first = LocalDate.parse(points.first().first)
        val days = ChronoUnit.DAYS.between(first, LocalDate.parse(points.last().first)).toFloat().coerceAtLeast(1f)
        val offsets = points.map { androidx.compose.ui.geometry.Offset(if (points.size == 1) size.width / 2 else ChronoUnit.DAYS.between(first, LocalDate.parse(it.first)).toFloat() / days * size.width, size.height - (it.second - min) / range * size.height) }
        if (usage) points.forEachIndexed { index, point ->
            val height = (point.second / max.coerceAtLeast(1f) * size.height).coerceAtLeast(2f)
            val width = (size.width / 10).coerceAtMost(36.dp.toPx())
            val x = offsets[index].x.coerceIn(width / 2, size.width - width / 2)
            drawRect(color, androidx.compose.ui.geometry.Offset(x - width / 2, size.height - height), androidx.compose.ui.geometry.Size(width, height))
        } else {
            offsets.zipWithNext().forEach { (a, b) -> drawLine(color, a, b, 5f) }
            offsets.forEach { drawCircle(color, 6f, it) }
        }
    }
}

@Composable
fun CalendarScreen(controller: CampusController, onBack: () -> Unit, showDiagnostics: Boolean = false) {
    val state by controller.state.collectAsStateWithLifecycle()
    var image by remember { mutableStateOf(false) }
    var raw by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var original by remember { mutableStateOf<SchoolCalendar?>(null) }
    var overflow by remember { mutableStateOf(false) }
    val editScope = rememberCoroutineScope()
    LaunchedEffect(Unit) { controller.calendar() }
    val calendar = state.calendar
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    val hasLocalImage = remember(calendar?.imagePath) {
        calendar?.imagePath?.let { it.isNotBlank() && java.io.File(it).isFile } == true
    }

    CampusFrame(
        title = "校历",
        state = state,
        onBack = onBack,
        onRefresh = { controller.calendar(true) },
        actions = {
            if (calendar != null) {
                Box {
                    IconButton(onClick = { overflow = true }) { Icon(Icons.Default.MoreVert, "更多选项", tint = MiuixTheme.colorScheme.onSurface) }
                    AppDropdownMenu(expanded = overflow, onDismissRequest = { overflow = false }) {
                        AppDropdownMenuItem(
                            text = "手动校正",
                            leadingIcon = { Icon(Icons.Default.EditCalendar, null, Modifier.size(20.dp), tint = MiuixTheme.colorScheme.onSurface) },
                            enabled = !state.busy,
                            onClick = {
                                overflow = false
                                editScope.launch {
                                    original = controller.originalCalendar()
                                    editing = original != null
                                }
                            }
                        )
                        AppDropdownMenuItem(
                            text = if (raw) "收起识别文字" else "查看识别文字",
                            leadingIcon = { Icon(Icons.Default.Description, null, Modifier.size(20.dp), tint = MiuixTheme.colorScheme.onSurface) },
                            onClick = { overflow = false; raw = !raw }
                        )
                    }
                }
            }
        }
    ) {
        LazyColumn(
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.fillMaxSize().testTag("schoolCalendar")
        ) {
            if (calendar == null) {
                item {
                    EmptyState(
                        title = if (state.busy) "正在获取官方校历…" else "暂无校历缓存",
                        detail = "连接校园网后获取校历；已保存的校历可离线查看。",
                        icon = Icons.Default.EventAvailable
                    )
                }
            } else {
                val isDemoCalendar = calendar.imageUrl.startsWith("demo://")
                val hasWebUrl = calendar.pageUrl.startsWith("http://") || calendar.pageUrl.startsWith("https://")
                item {
                    ContentCard(
                        modifier = Modifier.fillMaxWidth(),
                        tint = CampusSemanticColors.holiday(dark)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CardHeader(
                                title = "官方校历",
                                icon = Icons.Default.EventAvailable,
                                tint = CampusSemanticColors.holiday(dark),
                                trailingText = "识别于 ${moneyTime(calendar.fetchedAt)}"
                            )
                            Text(
                                text = calendar.title,
                                style = MiuixTheme.textStyles.title4,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }

                item {
                    val imageSubtitle = when {
                        hasLocalImage -> "点击查看可缩放高清原图"
                        isDemoCalendar -> "示例模式暂无原图，点击查看说明"
                        else -> "本地未缓存，点击查看或重新获取"
                    }
                    GroupedSection(title = "原图与校正") {
                        item { shape ->
                            GroupedNavigationRow(
                                shape = shape,
                                title = "查看校历原图",
                                subtitle = imageSubtitle,
                                icon = Icons.Default.Image,
                                iconTintColor = CampusSemanticColors.holiday(dark),
                                onClick = { image = true }
                            )
                        }
                        item { shape ->
                            GroupedNavigationRow(
                                shape = shape,
                                title = "手动校正",
                                subtitle = "修正识别偏差的学期起止日期或备注",
                                icon = Icons.Default.EditCalendar,
                                iconTintColor = CampusSemanticColors.holiday(dark),
                                enabled = !state.busy,
                                onClick = {
                                    editScope.launch {
                                        original = controller.originalCalendar()
                                        editing = original != null
                                    }
                                }
                            )
                        }
                    }
                }

                if (calendar.semesters.isNotEmpty()) {
                    item {
                        GroupedSection(title = "学期安排", footer = "日期由本机识别，仅供参考，请以官方原图为准。") {
                            calendar.semesters.forEach { span ->
                                item { shape ->
                                    GroupedValueRow(
                                        shape = shape,
                                        title = span.label,
                                        value = "${span.start} — ${span.end}"
                                    )
                                }
                            }
                        }
                    }
                } else {
                    item { InfoPanel("尚未识别到完整学期日期，请查看原图。") }
                }

                val breaks = schoolBreaks(calendar)
                if (breaks.isNotEmpty()) {
                    item {
                        GroupedSection(title = "假期") {
                            breaks.forEach { holiday ->
                                item { shape ->
                                    GroupedValueRow(
                                        shape = shape,
                                        title = holiday.title,
                                        value = "${holiday.start} — ${holiday.end?.toString() ?: "待识别"}"
                                    )
                                }
                            }
                        }
                    }
                }

                val notes = calendar.notes.orEmpty().filter(String::isNotBlank)
                if (notes.isNotEmpty()) {
                    item {
                        GroupedSection(title = "备注") {
                            notes.forEach { note ->
                                item { shape ->
                                    Surface(shape = shape, color = MiuixTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
                                        Text(note, Modifier.padding(16.dp), style = MiuixTheme.textStyles.body2)
                                    }
                                }
                            }
                        }
                    }
                }

                if (raw) {
                    item {
                        GroupedSection(title = "识别文字") {
                            item { shape ->
                                Surface(shape = shape, color = MiuixTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
                                    Text(
                                        calendar.rawText.ifBlank { "没有识别到文字，请查看原图。" },
                                        Modifier.padding(16.dp),
                                        style = MiuixTheme.textStyles.footnote1
                                    )
                                }
                            }
                        }
                    }
                }

                if (showDiagnostics) {
                    item {
                        DiagnosticExport("校历识别") { calendar.rawText }
                    }
                }
            }
        }
    }

    if (editing) original?.let { source ->
        CalendarCorrectionEditor(state.calendar ?: source, source, state.busy, { editing = false }) { draft ->
            controller.saveCalendarCorrection(source.imageUrl, draft) { editing = false }
        }
    }

    if (image) Dialog(onDismissRequest = { image = false }, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        ApplyDialogTransition()
        val pageUrl = state.calendar?.pageUrl.orEmpty()
        val canOpenBrowser = pageUrl.startsWith("http://") || pageUrl.startsWith("https://")
        val isDemoCalendar = state.calendar?.imageUrl?.startsWith("demo://") == true
        Surface(Modifier.fillMaxSize(), color = MiuixTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AppCloseIconButton(onClick = { image = false }, contentDescription = "关闭")
                    Text(
                        text = "官方校历原图",
                        style = MiuixTheme.textStyles.headline1,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    if (canOpenBrowser) {
                        AppTonalIconButton(
                            onClick = {
                                runCatching {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(pageUrl)))
                                }
                            },
                            size = 36.dp
                        ) {
                            Icon(
                                Icons.Default.OpenInNew,
                                contentDescription = "浏览器打开",
                                tint = MiuixTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
                HorizontalDivider(color = MiuixTheme.colorScheme.dividerLine.copy(alpha = 0.5f))
                var loadingImage by remember(state.calendar?.imagePath) { mutableStateOf(hasLocalImage) }
                val bitmap by produceState<android.graphics.Bitmap?>(null, state.calendar?.imagePath) {
                    val path = state.calendar?.imagePath
                    if (path.isNullOrBlank() || !java.io.File(path).isFile) {
                        loadingImage = false
                        value = null
                        return@produceState
                    }
                    loadingImage = true
                    value = withContext(Dispatchers.IO) {
                        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        android.graphics.BitmapFactory.decodeFile(path, bounds)
                        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                            null
                        } else {
                            var sample = 1
                            while (bounds.outWidth / sample > 4096 || bounds.outHeight / sample > 4096 || bounds.outWidth.toLong() * bounds.outHeight / sample / sample > 12_000_000) sample *= 2
                            android.graphics.BitmapFactory.decodeFile(path, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample })
                        }
                    }
                    loadingImage = false
                }
                var scale by remember { mutableFloatStateOf(1f) }
                var offset by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
                val loaded = bitmap
                when {
                    loaded != null -> {
                        Image(
                            loaded.asImageBitmap(),
                            "官方校历原图",
                            Modifier.fillMaxSize().pointerInput(Unit) {
                                detectTransformGestures { _, pan, zoom, _ ->
                                    scale = (scale * zoom).coerceIn(1f, 6f)
                                    offset = if (scale == 1f) androidx.compose.ui.geometry.Offset.Zero else offset + pan
                                }
                            }.graphicsLayer { scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y }
                        )
                    }
                    loadingImage -> {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    }
                    else -> {
                        Box(
                            modifier = Modifier.fillMaxSize().padding(24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            ContentCard(modifier = Modifier.fillMaxWidth()) {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    SemanticIconBadge(
                                        icon = Icons.Default.Image,
                                        tint = CampusSemanticColors.course(dark),
                                        size = 48.dp,
                                        iconSize = 24.dp,
                                        cornerRadius = 16.dp
                                    )
                                    Text(
                                        text = if (isDemoCalendar) "示例模式暂无原图" else "本地暂未缓存校历原图",
                                        style = MiuixTheme.textStyles.headline1,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = if (isDemoCalendar) {
                                            "登录学校账号并连接校园网后，可自动下载并查看可缩放的官方校历原图。"
                                        } else {
                                            "请在连接校园网后重新获取校历，或在浏览器中打开教务处原页面。"
                                        },
                                        style = MiuixTheme.textStyles.footnote1,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                    )
                                    if (!isDemoCalendar) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                            AppPrimaryButton(onClick = { image = false; controller.calendar(true) }) {
                                                Text("重新获取校历", color = MiuixTheme.colorScheme.onPrimary)
                                            }
                                            if (canOpenBrowser) {
                                                AppOutlinedButton(onClick = {
                                                    runCatching {
                                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(pageUrl)))
                                                    }
                                                }) {
                                                    Text("浏览器打开", color = MiuixTheme.colorScheme.onSurface)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

enum class CalendarSyncSectionMode { TIMETABLE, SCHEDULE }

@Composable
fun CalendarSyncSection(
    mode: CalendarSyncSectionMode,
    permissionEpoch: Int = 0
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val syncState by CalendarSyncManager.state.collectAsStateWithLifecycle()
    var resumeEpoch by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { resumeEpoch++ }
    var hasPermission by remember { mutableStateOf(CalendarSyncManager.hasCalendarPermissions(context)) }
    var busy by remember { mutableStateOf(false) }
    var layoutMenuOpen by remember { mutableStateOf(false) }
    var showPermissionDialog by remember { mutableStateOf(false) }
    var showDisableDialog by remember { mutableStateOf(false) }
    var removalError by remember { mutableStateOf<String?>(null) }

    val isTimetableMode = mode == CalendarSyncSectionMode.TIMETABLE
    val isSectionEnabled = if (isTimetableMode) {
        syncState.enabled && (syncState.includeCourses || syncState.includeExams)
    } else {
        syncState.enabled && syncState.includeScheduleItems
    }

    LaunchedEffect(Unit) {
        CalendarSyncManager.refreshState(context)
        hasPermission = CalendarSyncManager.hasCalendarPermissions(context)
    }

    LaunchedEffect(permissionEpoch, resumeEpoch) {
        if (permissionEpoch == 0 && resumeEpoch == 0) return@LaunchedEffect
        val previous = hasPermission
        val current = CalendarSyncManager.hasCalendarPermissions(context)
        hasPermission = current
        val loaded = CalendarSyncManager.refreshState(context)
        if (!previous && current && loaded.enabled) {
            CalendarSyncManager.syncCurrentAccount(context, manual = true)
        }
    }

    fun openAppSettings() {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
            )
        }
    }

    fun enableAfterGrant() {
        val current = CalendarSyncManager.refreshState(context)
        if (isTimetableMode) {
            val ensureBoth = !current.includeCourses && !current.includeExams
            CalendarSyncManager.updateSettings(
                context = context,
                enabled = true,
                includeCourses = if (ensureBoth) true else current.includeCourses,
                includeExams = if (ensureBoth) true else current.includeExams,
                includeScheduleItems = if (!current.enabled) false else current.includeScheduleItems
            )
        } else {
            CalendarSyncManager.updateSettings(
                context = context,
                enabled = true,
                includeCourses = if (!current.enabled) false else current.includeCourses,
                includeExams = if (!current.enabled) false else current.includeExams,
                includeScheduleItems = true
            )
        }
        scope.launch {
            CalendarSyncManager.syncCurrentAccount(context, manual = true)
        }
    }

    val calendarPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val granted = results[Manifest.permission.READ_CALENDAR] == true &&
            results[Manifest.permission.WRITE_CALENDAR] == true
        hasPermission = granted || CalendarSyncManager.hasCalendarPermissions(context)
        if (hasPermission) {
            enableAfterGrant()
        } else {
            showPermissionDialog = true
        }
    }

    fun requestDisable() {
        if (busy) return
        if (isTimetableMode && syncState.enabled && syncState.includeScheduleItems) {
            CalendarSyncManager.updateSettings(context, includeCourses = false, includeExams = false)
            scope.launch { CalendarSyncManager.syncCurrentAccount(context, manual = true) }
            return
        }
        if (!isTimetableMode && syncState.enabled && (syncState.includeCourses || syncState.includeExams)) {
            CalendarSyncManager.updateSettings(context, includeScheduleItems = false)
            scope.launch { CalendarSyncManager.syncCurrentAccount(context, manual = true) }
            return
        }
        scope.launch {
            busy = true
            val hasManaged = CalendarSyncManager.hasManagedCalendars(context)
            busy = false
            if (hasManaged) {
                showDisableDialog = true
            } else {
                CalendarSyncManager.updateSettings(context, enabled = false)
            }
        }
    }

    fun disableSync(removeCalendars: Boolean) {
        CalendarSyncManager.updateSettings(context, enabled = false)
        if (!removeCalendars) return
        scope.launch {
            busy = true
            val error = CalendarSyncManager.removeManagedCalendars(context)
            busy = false
            if (!error.isNullOrBlank()) removalError = error
        }
    }

    val footer = if (!isSectionEnabled) {
        if (isTimetableMode) {
            "将当前学期课程与考试写入系统日历专属分组，不添加系统日历提醒闹钟，退出登录不删除已写入日程。"
        } else {
            "将日程与待办写入系统日历专属分组，不添加系统日历提醒闹钟。"
        }
    } else {
        when {
            !hasPermission -> "未获得系统日历读写权限，开启后才会同步。"
            !syncState.lastError.isNullOrBlank() -> syncState.lastError
            syncState.lastSyncedAt != null -> "上次更新：${moneyTime(syncState.lastSyncedAt!!)}"
            else -> if (isTimetableMode) "已开启自动更新，课表或考试更新时自动同步。" else "已开启自动更新，日程与待办更新时自动同步。"
        }
    }

    GroupedSection(title = "写入日历日程", footer = footer) {
        item { shape ->
            GroupedToggleRow(
                shape = shape,
                title = if (isTimetableMode) "写入日历日程" else "写入日程",
                subtitle = if (isTimetableMode) "自动同步当前学期课程与考试到系统日历" else "自动同步日程与待办到系统日历",
                checked = isSectionEnabled,
                onCheckedChange = { target ->
                    if (busy || target == isSectionEnabled) return@GroupedToggleRow
                    if (target) {
                        if (CalendarSyncManager.hasCalendarPermissions(context)) {
                            hasPermission = true
                            enableAfterGrant()
                        } else {
                            calendarPermissionLauncher.launch(
                                arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)
                            )
                        }
                    } else {
                        requestDisable()
                    }
                },
                icon = Icons.Default.Event,
                enabled = !busy,
                switchModifier = Modifier.testTag(if (isTimetableMode) "calendarSyncEnabled" else "calendarSyncSchedule")
            )
        }

        if (isSectionEnabled) {
            if (isTimetableMode) {
                item { shape ->
                    Box {
                        GroupedNavigationRow(
                            shape = shape,
                            title = "日历方式",
                            value = syncState.layout.label,
                            enabled = !busy && !syncState.syncing,
                            modifier = Modifier.testTag("calendarSyncLayout"),
                            onClick = { layoutMenuOpen = true }
                        )
                        AppDropdownMenu(layoutMenuOpen, { layoutMenuOpen = false }) {
                            CalendarSyncLayout.entries.forEach { option ->
                                AppDropdownMenuItem(
                                    text = option.label,
                                    selected = option == syncState.layout,
                                    onClick = {
                                        layoutMenuOpen = false
                                        if (option != syncState.layout) {
                                            CalendarSyncManager.updateSettings(context, layout = option)
                                            scope.launch { CalendarSyncManager.syncCurrentAccount(context, manual = true) }
                                        }
                                    }
                                )
                            }
                        }
                    }
                }

                item { shape ->
                    GroupedToggleRow(
                        shape = shape,
                        title = "写入课程",
                        checked = syncState.includeCourses,
                        onCheckedChange = { target ->
                            if (busy || syncState.syncing || target == syncState.includeCourses) return@GroupedToggleRow
                            if (!target && !syncState.includeExams) {
                                requestDisable()
                            } else {
                                CalendarSyncManager.updateSettings(context, includeCourses = target)
                                scope.launch { CalendarSyncManager.syncCurrentAccount(context, manual = true) }
                            }
                        },
                        enabled = !busy && !syncState.syncing,
                        switchModifier = Modifier.testTag("calendarSyncCourses")
                    )
                }

                item { shape ->
                    GroupedToggleRow(
                        shape = shape,
                        title = "写入考试",
                        checked = syncState.includeExams,
                        onCheckedChange = { target ->
                            if (busy || syncState.syncing || target == syncState.includeExams) return@GroupedToggleRow
                            if (!target && !syncState.includeCourses) {
                                requestDisable()
                            } else {
                                CalendarSyncManager.updateSettings(context, includeExams = target)
                                scope.launch { CalendarSyncManager.syncCurrentAccount(context, manual = true) }
                            }
                        },
                        enabled = !busy && !syncState.syncing,
                        switchModifier = Modifier.testTag("calendarSyncExams")
                    )
                }
            }

            if (!hasPermission) {
                item { shape ->
                    GroupedNavigationRow(
                        shape = shape,
                        title = "前往系统设置开启日历权限",
                        subtitle = "需要读写日历权限才能创建并更新专属日历",
                        icon = Icons.Default.LockOpen,
                        onClick = ::openAppSettings
                    )
                }
            } else {
                item { shape ->
                    GroupedNavigationRow(
                        shape = shape,
                        title = "立即更新日历",
                        value = if (syncState.syncing) "更新中…" else null,
                        icon = Icons.Default.Sync,
                        enabled = !busy && !syncState.syncing,
                        modifier = Modifier.testTag("calendarSyncNow"),
                        onClick = {
                            scope.launch { CalendarSyncManager.syncCurrentAccount(context, manual = true) }
                        }
                    )
                }
            }
        }
    }

    if (showPermissionDialog) {
        AppAlertDialog(
            onDismissRequest = { showPermissionDialog = false },
            title = "需要系统日历权限",
            summary = "请在系统设置中允许 XATune 读写日历，以便写入和自动更新课程与考试日程。",
            confirmText = "前往设置",
            onConfirm = { showPermissionDialog = false; openAppSettings() },
            dismissText = "取消"
        )
    }

    if (showDisableDialog) {
        AppAlertDialog(
            onDismissRequest = { showDisableDialog = false },
            title = "关闭写入日历日程",
            summary = "是否同时移除 XATune 创建的日历和日程？"
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TextButton(
                    text = "移除并关闭",
                    onClick = { showDisableDialog = false; disableSync(removeCalendars = true) },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.textButtonColors(
                        color = MiuixTheme.colorScheme.error,
                        textColor = MiuixTheme.colorScheme.onError
                    )
                )
                TextButton(
                    text = "仅关闭",
                    onClick = { showDisableDialog = false; disableSync(removeCalendars = false) },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.textButtonColorsPrimary()
                )
                TextButton(
                    text = "取消",
                    onClick = { showDisableDialog = false },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.textButtonColors()
                )
            }
        }
    }

    removalError?.let { message ->
        AppAlertDialog(
            onDismissRequest = { removalError = null },
            title = "移除日历失败",
            summary = message,
            confirmText = "好",
            onConfirm = { removalError = null }
        )
    }
}

@Composable
fun ReminderScreen(
    controller: CampusController,
    onBack: () -> Unit,
    isStandalone: Boolean = false,
    isGraduate: Boolean = false
) {
    val coursesOnly = isStandalone || isGraduate
    val state by controller.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var permissionEpoch by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { permissionEpoch++ }
    val notificationsAllowed = remember(permissionEpoch) { SystemCoordinator.notificationsAllowed(context) }
    val exactAllowed = remember(permissionEpoch) { SystemCoordinator.exactAllowed(context) }
    var pending by remember { mutableStateOf<ReminderSettings?>(null) }
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        permissionEpoch++
        if (granted) pending?.let(controller::saveReminders)
        pending = null
    }
    fun update(settings: ReminderSettings) {
        if ((settings.classes || settings.exams || settings.ddlEnabled || settings.eventEnabled) &&
            Build.VERSION.SDK_INT >= 33 && !SystemCoordinator.notificationsAllowed(context)
        ) {
            pending = settings
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else controller.saveReminders(settings)
    }
    fun formatLeadLabel(minutes: Int): String = when {
        minutes == 0 -> "准时"
        minutes >= 60 && minutes % 60 == 0 -> "${minutes / 60} 小时"
        else -> "$minutes 分钟"
    }
    var editingTime by remember { mutableStateOf<String?>(null) }
    var leadMenu by remember { mutableStateOf<String?>(null) }
    val options = state.reminders
    val scheduledCount = context.getSharedPreferences("system_schedule", android.content.Context.MODE_PRIVATE).getInt("count", 0)

    CampusFrame("提醒", state, onBack) {
        LazyColumn(
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.fillMaxSize().testTag("reminders")
        ) {
            item {
                GroupedSection(
                    title = "课程提醒",
                    footer = "使用当前学期的学生课表缓存滚动安排未来七天通知。"
                ) {
                    item { shape ->
                        GroupedToggleRow(
                            shape = shape,
                            title = "上课提醒",
                            subtitle = "按课表安排课前通知",
                            checked = options.classes,
                            onCheckedChange = { update(options.copy(classes = it)) },
                            icon = Icons.Default.NotificationsActive,
                            enabled = !state.busy
                        )
                    }
                    item { shape ->
                        Box {
                            GroupedNavigationRow(
                                shape = shape,
                                title = "提前时间",
                                value = "上课前 ${options.classLead} 分钟",
                                enabled = !state.busy && options.classes,
                                onClick = { leadMenu = "class" }
                            )
                            AppDropdownMenu(leadMenu == "class", { leadMenu = null }) {
                                listOf(5, 10, 15, 20, 30, 45, 60).forEach { minutes ->
                                    AppDropdownMenuItem(
                                        text = "$minutes 分钟",
                                        selected = options.classLead == minutes,
                                        onClick = { leadMenu = null; update(options.copy(classLead = minutes)) }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item {
                GroupedSection(title = "考试提醒") {
                    item { shape ->
                        GroupedToggleRow(
                            shape = shape,
                            title = "考试提醒",
                            subtitle = if (coursesOnly) "根据手动添加的考试安排发送通知" else "根据当前学期考试与手动考试安排发送通知",
                            checked = options.exams,
                            onCheckedChange = { update(options.copy(exams = it)) },
                            icon = Icons.AutoMirrored.Filled.Assignment,
                            enabled = !state.busy
                        )
                    }
                    if (options.exams) {
                        item { shape ->
                            GroupedToggleRow(
                                shape = shape,
                                title = "前一天提醒",
                                subtitle = "考前一天 ${"%02d:%02d".format(options.eveMinutes / 60, options.eveMinutes % 60)}",
                                checked = options.eve,
                                onCheckedChange = { update(options.copy(eve = it)) },
                                enabled = !state.busy
                            )
                        }
                        if (options.eve) {
                            item { shape ->
                                GroupedNavigationRow(
                                    shape = shape,
                                    title = "前一天提醒时间",
                                    value = "%02d:%02d".format(options.eveMinutes / 60, options.eveMinutes % 60),
                                    onClick = { editingTime = "eve" }
                                )
                            }
                        }
                        item { shape ->
                            GroupedToggleRow(
                                shape = shape,
                                title = "当天早间提醒",
                                subtitle = "考试当天 ${"%02d:%02d".format(options.morningMinutes / 60, options.morningMinutes % 60)}",
                                checked = options.morning,
                                onCheckedChange = { update(options.copy(morning = it)) },
                                enabled = !state.busy
                            )
                        }
                        if (options.morning) {
                            item { shape ->
                                GroupedNavigationRow(
                                    shape = shape,
                                    title = "当天早间时间",
                                    value = "%02d:%02d".format(options.morningMinutes / 60, options.morningMinutes % 60),
                                    onClick = { editingTime = "morning" }
                                )
                            }
                        }
                        item { shape ->
                            GroupedToggleRow(
                                shape = shape,
                                title = "开考前提醒",
                                subtitle = "开考前 ${options.examLead} 分钟再次提醒",
                                checked = options.before,
                                onCheckedChange = { update(options.copy(before = it)) },
                                enabled = !state.busy
                            )
                        }
                        if (options.before) {
                            item { shape ->
                                Box {
                                    GroupedNavigationRow(
                                        shape = shape,
                                        title = "开考前提前时间",
                                        value = "${options.examLead} 分钟",
                                        onClick = { leadMenu = "exam" }
                                    )
                                    AppDropdownMenu(leadMenu == "exam", { leadMenu = null }) {
                                        listOf(10, 15, 20, 30, 45, 60).forEach { minutes ->
                                            AppDropdownMenuItem(
                                                text = "$minutes 分钟",
                                                selected = options.examLead == minutes,
                                                onClick = { leadMenu = null; update(options.copy(examLead = minutes)) }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item {
                GroupedSection(
                    title = "待办提醒",
                    footer = "对未完成的作业、线上考试和线上学习按截止时间排期提醒。"
                ) {
                    item { shape ->
                        GroupedToggleRow(
                            shape = shape,
                            title = "待办截止提醒",
                            subtitle = "未来 14 天未完成待办提前及当天提醒",
                            checked = options.ddlEnabled,
                            onCheckedChange = { update(options.copy(ddlEnabled = it)) },
                            icon = Icons.Default.Checklist,
                            enabled = !state.busy
                        )
                    }
                    if (options.ddlEnabled) {
                        item { shape ->
                            Box {
                                GroupedNavigationRow(
                                    shape = shape,
                                    title = "提前提醒",
                                    value = "截止前 ${formatLeadLabel(options.effectiveDdlLead)}",
                                    onClick = { leadMenu = "ddl" }
                                )
                                AppDropdownMenu(leadMenu == "ddl", { leadMenu = null }) {
                                    listOf(30, 60, 120, 360, 720, 1440).forEach { minutes ->
                                        AppDropdownMenuItem(
                                            text = formatLeadLabel(minutes),
                                            selected = options.effectiveDdlLead == minutes,
                                            onClick = { leadMenu = null; update(options.copy(ddlLead = minutes)) }
                                        )
                                    }
                                }
                            }
                        }
                        item { shape ->
                            GroupedToggleRow(
                                shape = shape,
                                title = "当天早间提醒",
                                subtitle = "截止当天 ${"%02d:%02d".format(options.effectiveDdlMorningMinutes / 60, options.effectiveDdlMorningMinutes % 60)}",
                                checked = options.effectiveDdlMorning,
                                onCheckedChange = { update(options.copy(ddlMorning = it)) },
                                enabled = !state.busy
                            )
                        }
                        if (options.effectiveDdlMorning) {
                            item { shape ->
                                GroupedNavigationRow(
                                    shape = shape,
                                    title = "早间提醒时间",
                                    value = "%02d:%02d".format(options.effectiveDdlMorningMinutes / 60, options.effectiveDdlMorningMinutes % 60),
                                    onClick = { editingTime = "ddlMorning" }
                                )
                            }
                        }
                    }
                }
            }

            item {
                GroupedSection(
                    title = "日程提醒",
                    footer = "全天日程会在当天 08:30 提醒。"
                ) {
                    item { shape ->
                        GroupedToggleRow(
                            shape = shape,
                            title = "日程提醒",
                            subtitle = "未来 14 天自建日程开始前提醒",
                            checked = options.eventEnabled,
                            onCheckedChange = { update(options.copy(eventEnabled = it)) },
                            icon = Icons.AutoMirrored.Filled.EventNote,
                            enabled = !state.busy
                        )
                    }
                    if (options.eventEnabled) {
                        item { shape ->
                            Box {
                                GroupedNavigationRow(
                                    shape = shape,
                                    title = "提前提醒",
                                    value = if (options.effectiveEventLead == 0) "准时" else "开始前 ${formatLeadLabel(options.effectiveEventLead)}",
                                    onClick = { leadMenu = "event" }
                                )
                                AppDropdownMenu(leadMenu == "event", { leadMenu = null }) {
                                    listOf(0, 10, 15, 30, 60).forEach { minutes ->
                                        AppDropdownMenuItem(
                                            text = formatLeadLabel(minutes),
                                            selected = options.effectiveEventLead == minutes,
                                            onClick = { leadMenu = null; update(options.copy(eventLead = minutes)) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item {
                GroupedSection(
                    title = "系统权限与状态",
                    footer = "已安排 $scheduledCount 条提醒。设备省电策略可能延后提醒；强行停止 App 后需重新打开恢复。"
                ) {
                    item { shape ->
                        GroupedNavigationRow(
                            shape = shape,
                            title = "系统通知权限",
                            subtitle = if (notificationsAllowed) "已允许发送通知" else "未允许，点击前往系统设置开启",
                            value = if (notificationsAllowed) "已开启" else "去开启",
                            icon = if (notificationsAllowed) Icons.Default.CheckCircle else Icons.Default.NotificationsOff,
                            onClick = {
                                context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                            }
                        )
                    }
                    item { shape ->
                        if (Build.VERSION.SDK_INT >= 31 && !exactAllowed) {
                            GroupedNavigationRow(
                                shape = shape,
                                title = "准时提醒权限",
                                subtitle = "未允许时系统可能延后通知",
                                value = "去开启",
                                icon = Icons.Default.Schedule,
                                onClick = {
                                    context.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${context.packageName}")))
                                }
                            )
                        } else {
                            GroupedValueRow(
                                shape = shape,
                                title = "准时提醒权限",
                                value = if (exactAllowed) "已开启" else "受限",
                                icon = Icons.Default.Schedule
                            )
                        }
                    }
                }
            }
        }
    }

    editingTime?.let { kind ->
        val minutes = when (kind) {
            "eve" -> options.eveMinutes
            "ddlMorning" -> options.effectiveDdlMorningMinutes
            else -> options.morningMinutes
        }
        AppTimePickerDialog(
            initialHour = minutes / 60,
            initialMinute = minutes % 60,
            title = "设置提醒时间",
            onDismissRequest = { editingTime = null },
            onConfirm = { hour, minute ->
                val value = hour * 60 + minute
                editingTime = null
                update(
                    when (kind) {
                        "eve" -> options.copy(eveMinutes = value)
                        "ddlMorning" -> options.copy(ddlMorningMinutes = value)
                        else -> options.copy(morningMinutes = value)
                    }
                )
            }
        )
    }
}

@Composable
fun WidgetSettings(onBack: () -> Unit, state: CampusState, isStandalone: Boolean = false, isGraduate: Boolean = false) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val preferences = remember(context) { context.getSharedPreferences("widget_options", android.content.Context.MODE_PRIVATE) }
    var autoTomorrow by remember { mutableStateOf(preferences.getBoolean("autoTomorrow", false)) }
    var message by remember { mutableStateOf<String?>(null) }
    var pending by remember { mutableStateOf<Class<out CampusWidgetProvider>?>(null) }
    DisposableEffect(preferences) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            when (key) {
                WidgetPinning.CONFIRMED -> message = "小组件已添加到桌面。"
                "autoTomorrow" -> autoTomorrow = preferences.getBoolean("autoTomorrow", false)
            }
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        onDispose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    fun openPermissions() {
        if (!WidgetPinning.openPermissionSettings(context)) message = "无法打开设置，请手动进入系统设置 → 应用 → XATune → 权限。"
    }
    val widgets = when {
        isStandalone -> listOf(
            Triple("课程", "今日课程安排，上完后自动切换明天", CourseWidget::class.java),
            Triple("待办", "即将截止的作业、线上考试和学习任务", DeadlineWidget::class.java),
            Triple("考试倒计时", "自建考试与线上考试倒计时", ExamWidget::class.java)
        )
        isGraduate -> listOf(
            Triple("课程", "今日课程安排，上完后自动切换明天", CourseWidget::class.java),
            Triple("待办", "即将截止的作业、线上考试和学习任务", DeadlineWidget::class.java),
            Triple("考试倒计时", "自建考试与线上考试倒计时", ExamWidget::class.java),
            Triple("宿舍电费", "电费余额一眼可见，支持手动刷新", ElectricityWidget::class.java),
            Triple("假期倒计时", "查看距离下一个校园假期还有几天", HolidayWidget::class.java)
        )
        else -> listOf(
            Triple("课程", "今日课程安排，上完后自动切换明天", CourseWidget::class.java),
            Triple("待办", "即将截止的作业、线上考试和学习任务", DeadlineWidget::class.java),
            Triple("考试倒计时", "最近一场考试倒计时、考场与后续场次", ExamWidget::class.java),
            Triple("宿舍电费", "电费余额一眼可见，支持手动刷新", ElectricityWidget::class.java),
            Triple("假期倒计时", "查看距离下一个校园假期还有几天", HolidayWidget::class.java)
        )
    }
    CampusFrame("桌面小组件", state, onBack) {
        LazyColumn(
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            item {
                val dark = isSystemInDarkTheme()
                GroupedSection(
                    title = "可添加的小组件",
                    footer = "数据来自本机缓存，Android 12+ 跟随系统壁纸配色与深浅模式。"
                ) {
                    widgets.forEach { (label, detail, cls) ->
                        item { shape ->
                            val widgetTint = when (label) {
                                "课程" -> CampusSemanticColors.course(dark)
                                "待办" -> CampusSemanticColors.deadline(dark)
                                "考试倒计时" -> CampusSemanticColors.exam(dark)
                                "宿舍电费" -> CampusSemanticColors.electricity(dark)
                                else -> CampusSemanticColors.holiday(dark)
                            }
                            GroupedNavigationRow(
                                shape = shape,
                                title = label,
                                subtitle = detail,
                                value = "添加",
                                icon = when (label) {
                                    "课程" -> Icons.Default.CalendarMonth
                                    "待办" -> Icons.Default.Checklist
                                    "考试倒计时" -> Icons.Default.School
                                    "宿舍电费" -> Icons.Default.Bolt
                                    else -> Icons.Default.EventAvailable
                                },
                                iconTintColor = widgetTint,
                                onClick = { pending = cls }
                            )
                        }
                    }
                }
            }
            item {
                GroupedSection(title = "课程小组件设置") {
                    item { shape ->
                        GroupedToggleRow(
                            shape = shape,
                            title = "自动切换明日课程",
                            subtitle = "今天剩余课程上完后，自动展示明天的课程安排",
                            checked = autoTomorrow,
                            onCheckedChange = { checked ->
                                autoTomorrow = checked
                                preferences.edit().putBoolean("autoTomorrow", checked).apply()
                                scope.launch(Dispatchers.IO) {
                                    SystemCoordinator.synchronize(context)
                                }
                            },
                            icon = Icons.Default.EventRepeat,
                            switchModifier = Modifier.testTag("widgetAutoTomorrowSetting")
                        )
                    }
                }
            }
            item {
                GroupedSection(title = "桌面权限", footer = WidgetPinning.PERMISSION_HELP) {
                    item { shape ->
                        GroupedNavigationRow(
                            shape = shape,
                            title = "桌面添加权限设置",
                            subtitle = "如无法直接添加小组件，请检查系统快捷方式权限",
                            icon = Icons.Default.Security,
                            onClick = { openPermissions() }
                        )
                    }
                }
            }
            message?.let { text ->
                item { InfoPanel(text) }
            }
        }
    }
    pending?.let { provider ->
        AppAlertDialog(
            onDismissRequest = { pending = null },
            title = "申请添加桌面小组件",
            summary = WidgetPinning.PERMISSION_HELP,
            confirmText = "申请添加",
            onConfirm = { pending = null; message = WidgetPinning.request(context, provider) },
            dismissText = "先开启权限",
            onDismissButton = { openPermissions() }
        )
    }
}
