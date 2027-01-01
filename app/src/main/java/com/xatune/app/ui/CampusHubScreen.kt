package com.xatune.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Assignment
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xatune.app.model.CampusPinnedConfig
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyGridState

private data class CampusServiceEntry(
    val key: String,
    val title: String,
    val shortTitle: String,
    val subtitle: String,
    val compactSubtitle: String,
    val searchKeywords: String,
    val icon: ImageVector,
    val tint: Color,
    val isWeb: Boolean = false
)

@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalLayoutApi::class,
    ExperimentalFoundationApi::class
)
@Composable
internal fun CampusScreen(
    campus: CampusState,
    isGraduate: Boolean = false,
    graduateCasBound: Boolean = true,
    pinnedRaw: String = "",
    onSavePinnedKeys: (List<String>) -> Unit = {},
    onSettings: () -> Unit,
    onOpen: (String) -> Unit
) {
    val dark = isSystemInDarkTheme()
    val haptic = LocalHapticFeedback.current
    val focusManager = LocalFocusManager.current
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    var searchQuery by remember { mutableStateOf("") }
    var isEditingPins by remember { mutableStateOf(false) }

    val electricSubtitle = when {
        isGraduate && !graduateCasBound -> "绑定统一身份认证后查看"
        campus.electric != null -> "剩 ${campus.electric.balance} ${campus.dorm?.balanceUnit ?: "度"}"
        else -> "宿舍还剩多少电费"
    }
    val electricCompactSubtitle = when {
        isGraduate && !graduateCasBound -> "待绑定认证"
        campus.electric != null -> "剩 ${campus.electric.balance} ${campus.dorm?.balanceUnit ?: "度"}"
        else -> "查余额"
    }

    val academicEntries = remember(isGraduate, dark) {
        if (isGraduate) {
            listOf(
                CampusServiceEntry(
                    key = "exams",
                    title = "考试安排",
                    shortTitle = "考试安排",
                    subtitle = "自定义考试与线上考试",
                    compactSubtitle = "考试倒计时",
                    searchKeywords = "考场 座位 四级 六级 考试时间",
                    icon = Icons.AutoMirrored.Filled.Assignment,
                    tint = CampusSemanticColors.exam(dark)
                ),
                CampusServiceEntry(
                    key = "grades",
                    title = "成绩",
                    shortTitle = "成绩",
                    subtitle = "全部课程成绩与已修学分",
                    compactSubtitle = "成绩与学分",
                    searchKeywords = "绩点 gpa 分数 挂科 课程成绩",
                    icon = Icons.Default.Assessment,
                    tint = CampusSemanticColors.grade(dark)
                ),
                CampusServiceEntry(
                    key = "calendar",
                    title = "校历",
                    shortTitle = "校历",
                    subtitle = "什么时候放假？",
                    compactSubtitle = "假期与教学周",
                    searchKeywords = "寒假 暑假 放假 节假日 校历",
                    icon = Icons.Default.EventAvailable,
                    tint = CampusSemanticColors.course(dark)
                )
            )
        } else {
            listOf(
                CampusServiceEntry(
                    key = "exams",
                    title = "考试安排",
                    shortTitle = "考试安排",
                    subtitle = "时间、考场、座位号",
                    compactSubtitle = "考场与座位",
                    searchKeywords = "考场 座位 四级 六级 考试时间",
                    icon = Icons.AutoMirrored.Filled.Assignment,
                    tint = CampusSemanticColors.exam(dark)
                ),
                CampusServiceEntry(
                    key = "grades",
                    title = "成绩",
                    shortTitle = "成绩",
                    subtitle = "每学期的课程成绩",
                    compactSubtitle = "成绩与学分",
                    searchKeywords = "绩点 gpa 分数 挂科 课程成绩",
                    icon = Icons.Default.Assessment,
                    tint = CampusSemanticColors.grade(dark)
                ),
                CampusServiceEntry(
                    key = "plan",
                    title = "学业完成情况",
                    shortTitle = "学业进度",
                    subtitle = "毕业要修多少学分",
                    compactSubtitle = "毕业学分",
                    searchKeywords = "学分 毕业 培养方案 必修 选修",
                    icon = Icons.Default.School,
                    tint = CampusSemanticColors.plan(dark)
                ),
                CampusServiceEntry(
                    key = "calendar",
                    title = "校历",
                    shortTitle = "校历",
                    subtitle = "什么时候放假？",
                    compactSubtitle = "假期与教学周",
                    searchKeywords = "寒假 暑假 放假 节假日 校历",
                    icon = Icons.Default.EventAvailable,
                    tint = CampusSemanticColors.course(dark)
                )
            )
        }
    }

    val lifeEntries = remember(isGraduate, dark, electricSubtitle, electricCompactSubtitle) {
        if (isGraduate) {
            listOf(
                CampusServiceEntry(
                    key = "electricity",
                    title = "电费",
                    shortTitle = "电费",
                    subtitle = electricSubtitle,
                    compactSubtitle = electricCompactSubtitle,
                    searchKeywords = "电 宿舍 余额 缴费 用电",
                    icon = Icons.Default.Bolt,
                    tint = CampusSemanticColors.electricity(dark)
                ),
                CampusServiceEntry(
                    key = "netfee",
                    title = "校园网充值",
                    shortTitle = "校园网",
                    subtitle = "续费、查套餐",
                    compactSubtitle = "续费与套餐",
                    searchKeywords = "网费 wifi 流量 套餐 上网 宽带",
                    icon = Icons.Default.Wifi,
                    tint = CampusSemanticColors.netfee(dark)
                ),
                CampusServiceEntry(
                    key = "leave",
                    title = "请销假",
                    shortTitle = "请销假",
                    subtitle = "请假、销假都在这里",
                    compactSubtitle = "请假审批",
                    searchKeywords = "假条 审批 外出 请假 销假",
                    icon = Icons.Default.Description,
                    tint = CampusSemanticColors.leave(dark)
                )
            )
        } else {
            listOf(
                CampusServiceEntry(
                    key = "electricity",
                    title = "电费",
                    shortTitle = "电费",
                    subtitle = electricSubtitle,
                    compactSubtitle = electricCompactSubtitle,
                    searchKeywords = "电 宿舍 余额 缴费 用电",
                    icon = Icons.Default.Bolt,
                    tint = CampusSemanticColors.electricity(dark)
                ),
                CampusServiceEntry(
                    key = "netfee",
                    title = "校园网充值",
                    shortTitle = "校园网",
                    subtitle = "续费、查套餐",
                    compactSubtitle = "续费与套餐",
                    searchKeywords = "网费 wifi 流量 套餐 上网 宽带",
                    icon = Icons.Default.Wifi,
                    tint = CampusSemanticColors.netfee(dark)
                ),
                CampusServiceEntry(
                    key = "checkin",
                    title = "签到",
                    shortTitle = "签到",
                    subtitle = "按时点一下，别断签",
                    compactSubtitle = "今日签到",
                    searchKeywords = "打卡 查寝 签到",
                    icon = Icons.Default.Verified,
                    tint = CampusSemanticColors.checkin(dark)
                ),
                CampusServiceEntry(
                    key = "leave",
                    title = "请销假",
                    shortTitle = "请销假",
                    subtitle = "请假、销假都在这里",
                    compactSubtitle = "请假审批",
                    searchKeywords = "假条 审批 外出 请假 销假",
                    icon = Icons.Default.Description,
                    tint = CampusSemanticColors.leave(dark)
                )
            )
        }
    }

    val campusEntries = remember(isGraduate, dark) {
        if (isGraduate) {
            listOf(
                CampusServiceEntry(
                    key = "library",
                    title = "图书馆",
                    shortTitle = "图书馆",
                    subtitle = "馆藏检索、借阅与续借",
                    compactSubtitle = "馆藏与借阅",
                    searchKeywords = "借书 馆藏 续借 检索 图书",
                    icon = Icons.Default.LocalLibrary,
                    tint = CampusSemanticColors.library(dark)
                ),
                CampusServiceEntry(
                    key = "campusNotices",
                    title = "通知公告",
                    shortTitle = "通知公告",
                    subtitle = "研究生院、各学院公告聚合",
                    compactSubtitle = "学院公告",
                    searchKeywords = "公告 新闻 文件 研究生院 学院",
                    icon = Icons.Default.Newspaper,
                    tint = CampusSemanticColors.notices(dark)
                )
            )
        } else {
            listOf(
                CampusServiceEntry(
                    key = "library",
                    title = "图书馆",
                    shortTitle = "图书馆",
                    subtitle = "馆藏检索、借阅与续借",
                    compactSubtitle = "馆藏与借阅",
                    searchKeywords = "借书 馆藏 续借 检索 图书",
                    icon = Icons.Default.LocalLibrary,
                    tint = CampusSemanticColors.library(dark)
                ),
                CampusServiceEntry(
                    key = "xgyj",
                    title = "西工印迹",
                    shortTitle = "西工印迹",
                    subtitle = "第二课堂、活动与学分",
                    compactSubtitle = "第二课堂",
                    searchKeywords = "二课 第二课堂 活动 讲座 学分",
                    icon = Icons.Default.EmojiEvents,
                    tint = CampusSemanticColors.xgyj(dark)
                ),
                CampusServiceEntry(
                    key = "campusNotices",
                    title = "通知公告",
                    shortTitle = "通知公告",
                    subtitle = "教务处、各学院公告聚合",
                    compactSubtitle = "学院公告",
                    searchKeywords = "公告 新闻 文件 教务处 学院",
                    icon = Icons.Default.Newspaper,
                    tint = CampusSemanticColors.notices(dark)
                ),
                CampusServiceEntry(
                    key = "freeClassroom",
                    title = "空教室",
                    shortTitle = "空教室",
                    subtitle = "实时查询空闲自习教室",
                    compactSubtitle = "自习室查询",
                    searchKeywords = "自习 空闲 学习 教室 教二 教三",
                    icon = Icons.Default.MeetingRoom,
                    tint = CampusSemanticColors.freeClassroom(dark)
                )
            )
        }
    }

    val webEntries = remember(isGraduate, dark) {
        if (isGraduate) {
            listOf(
                CampusServiceEntry(
                    key = "ehall",
                    title = "一网通办",
                    shortTitle = "一网通办",
                    subtitle = "更多校园线上服务",
                    compactSubtitle = "校园门户",
                    searchKeywords = "办事 大厅 网页 服务大厅 ehall",
                    icon = Icons.Default.Apps,
                    tint = CampusSemanticColors.notices(dark),
                    isWeb = true
                ),
                CampusServiceEntry(
                    key = "yjsy",
                    title = "研究生系统",
                    shortTitle = "研究生系统",
                    subtitle = "进入研究生管理信息系统",
                    compactSubtitle = "研究生门户",
                    searchKeywords = "研究生 yjsy 网页 门户",
                    icon = Icons.Default.Language,
                    tint = CampusSemanticColors.freeClassroom(dark),
                    isWeb = true
                )
            )
        } else {
            listOf(
                CampusServiceEntry(
                    key = "ehall",
                    title = "一网通办",
                    shortTitle = "一网通办",
                    subtitle = "更多校园线上服务",
                    compactSubtitle = "校园门户",
                    searchKeywords = "办事 大厅 网页 服务大厅 ehall",
                    icon = Icons.Default.Apps,
                    tint = CampusSemanticColors.notices(dark),
                    isWeb = true
                ),
                CampusServiceEntry(
                    key = "eams",
                    title = "教务系统",
                    shortTitle = "教务系统",
                    subtitle = "进入学校教务网页",
                    compactSubtitle = "教务门户",
                    searchKeywords = "教务 jwgl eams 网页 门户 本科",
                    icon = Icons.Default.Language,
                    tint = CampusSemanticColors.freeClassroom(dark),
                    isWeb = true
                )
            )
        }
    }

    val allEntries = remember(academicEntries, lifeEntries, campusEntries, webEntries) {
        academicEntries + lifeEntries + campusEntries + webEntries
    }
    val entriesByKey = remember(allEntries) { allEntries.associateBy { it.key } }
    val availableKeys = remember(allEntries) { allEntries.map { it.key } }

    var pinnedKeys by remember(pinnedRaw, isGraduate, availableKeys) {
        mutableStateOf(CampusPinnedConfig.resolvePinned(pinnedRaw, availableKeys, isGraduate))
    }
    val pinnedEntries = remember(pinnedKeys, entriesByKey) {
        pinnedKeys.mapNotNull { entriesByKey[it] }
    }

    fun togglePin(key: String) {
        val next = CampusPinnedConfig.togglePinned(pinnedKeys, key)
        if (next != pinnedKeys) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            pinnedKeys = next
            onSavePinnedKeys(next)
        }
    }

    fun moveToFront(key: String) {
        val next = CampusPinnedConfig.movePinnedToFront(pinnedKeys, key)
        if (next != pinnedKeys) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            pinnedKeys = next
            onSavePinnedKeys(next)
        }
    }

    val trimmedQuery = searchQuery.trim()
    val isSearching = trimmedQuery.isNotEmpty()
    LaunchedEffect(isSearching) {
        if (isSearching && isEditingPins) {
            isEditingPins = false
        }
    }
    val filteredEntries = remember(allEntries, trimmedQuery) {
        if (trimmedQuery.isEmpty()) {
            emptyList()
        } else {
            allEntries.filter { entry ->
                CampusPinnedConfig.matchesSearch(
                    query = trimmedQuery,
                    title = entry.title,
                    shortTitle = entry.shortTitle,
                    subtitle = entry.subtitle,
                    keywords = entry.searchKeywords
                )
            }
        }
    }

    val gridState = rememberLazyGridState()
    val reorderableGridState = rememberReorderableLazyGridState(gridState) { from, to ->
        val fromKey = (from.key as? String)?.takeIf { it.startsWith("pin-") }?.removePrefix("pin-")
            ?: return@rememberReorderableLazyGridState
        val toKey = (to.key as? String)?.takeIf { it.startsWith("pin-") }?.removePrefix("pin-")
            ?: return@rememberReorderableLazyGridState
        val fromIndex = pinnedKeys.indexOf(fromKey)
        val toIndex = pinnedKeys.indexOf(toKey)
        if (fromIndex != -1 && toIndex != -1 && fromIndex != toIndex) {
            pinnedKeys = pinnedKeys.toMutableList().apply {
                add(toIndex, removeAt(fromIndex))
            }
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            LargeTopAppBar(
                title = { Text("校园", fontWeight = FontWeight.SemiBold) },
                actions = {
                    IconButton(onClick = onSettings) {
                        Icon(Icons.Default.Settings, contentDescription = "设置")
                    }
                },
                scrollBehavior = scrollBehavior
            )
        }
    ) { innerPadding ->
        BoxWithConstraints(
            modifier = Modifier
                .padding(innerPadding)
                .fillMaxSize()
        ) {
            val fontScale = LocalDensity.current.fontScale
            val horizontalPadding = if (maxWidth >= 600.dp) 28.dp else 20.dp
            val pinnedColumnCount = when {
                fontScale > 1.3f -> 1
                maxWidth >= 700.dp -> 4
                else -> 2
            }

            ResponsiveWidthBox(maxWidth = 1080.dp, modifier = Modifier.fillMaxSize()) {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(pinnedColumnCount),
                    state = gridState,
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("campus"),
                    contentPadding = PaddingValues(
                        start = horizontalPadding,
                        end = horizontalPadding,
                        top = 6.dp,
                        bottom = 28.dp
                    ),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item(key = "searchBar", span = { GridItemSpan(maxLineSpan) }) {
                        CampusSearchBar(
                            query = searchQuery,
                            onQueryChange = { searchQuery = it },
                            onSearch = { focusManager.clearFocus() }
                        )
                    }

                    if (isSearching) {
                        item(key = "searchResults", span = { GridItemSpan(maxLineSpan) }) {
                            if (filteredEntries.isEmpty()) {
                                ContentCard(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 8.dp)
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 24.dp, vertical = 32.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.SearchOff,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(32.dp)
                                        )
                                        Text(
                                            text = "未找到「$trimmedQuery」相关服务",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Medium,
                                            textAlign = TextAlign.Center
                                        )
                                        Text(
                                            text = "试试搜索考试、成绩、电费、空教室或图书馆",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            textAlign = TextAlign.Center
                                        )
                                    }
                                }
                            } else {
                                GroupedSection(title = "搜索结果") {
                                    filteredEntries.forEach { entry ->
                                        item { shape ->
                                            CampusServiceRow(
                                                entry = entry,
                                                shape = shape,
                                                isEditingPins = false,
                                                isPinned = entry.key in pinnedKeys,
                                                canAddMore = false,
                                                onClick = { onOpen(entry.key) },
                                                onTogglePin = {}
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        if (pinnedEntries.isNotEmpty() || isEditingPins) {
                            item(key = "pinnedHeader", span = { GridItemSpan(maxLineSpan) }) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 6.dp, top = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "常用",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Spacer(Modifier.weight(1f))
                                    TextButton(
                                        onClick = { isEditingPins = !isEditingPins },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                                    ) {
                                        Text(if (isEditingPins) "完成" else "管理")
                                    }
                                }
                            }

                            if (pinnedEntries.isEmpty()) {
                                item(key = "pinnedEmpty", span = { GridItemSpan(maxLineSpan) }) {
                                    ContentCard(modifier = Modifier.fillMaxWidth()) {
                                        Text(
                                            text = "点击下方条目右侧加号添加到常用（最多 ${CampusPinnedConfig.MAX_PINNED_COUNT} 项）",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            textAlign = TextAlign.Center,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 16.dp, vertical = 18.dp)
                                        )
                                    }
                                }
                            } else {
                                items(pinnedEntries, key = { "pin-${it.key}" }) { entry ->
                                    ReorderableItem(reorderableGridState, key = "pin-${entry.key}") { isDragging ->
                                        val dragHandleModifier = if (isEditingPins) {
                                            Modifier.draggableHandle(
                                                onDragStarted = {
                                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                },
                                                onDragStopped = {
                                                    onSavePinnedKeys(pinnedKeys)
                                                }
                                            )
                                        } else {
                                            Modifier
                                        }
                                        CampusPinnedCard(
                                            entry = entry,
                                            isEditing = isEditingPins,
                                            isDragging = isDragging,
                                            canMoveToFront = pinnedKeys.indexOf(entry.key) > 0,
                                            dragModifier = dragHandleModifier,
                                            onOpen = { onOpen(entry.key) },
                                            onRemove = { togglePin(entry.key) },
                                            onMoveToFront = { moveToFront(entry.key) },
                                            onStartManage = { isEditingPins = true }
                                        )
                                    }
                                }

                                if (isEditingPins) {
                                    item(key = "pinnedHint", span = { GridItemSpan(maxLineSpan) }) {
                                        Text(
                                            text = "拖动常用卡片可排序，点击下方条目可增减（最多 ${CampusPinnedConfig.MAX_PINNED_COUNT} 项）",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(start = 6.dp)
                                        )
                                    }
                                }
                            }
                        }

                        val groups = listOf(
                            "教务" to academicEntries,
                            "生活" to lifeEntries,
                            "课外" to campusEntries
                        )
                        groups.forEach { (title, entries) ->
                            item(key = "group-$title", span = { GridItemSpan(maxLineSpan) }) {
                                val canAddMore = pinnedKeys.size < CampusPinnedConfig.MAX_PINNED_COUNT
                                GroupedSection(title = title) {
                                    entries.forEach { entry ->
                                        val pinned = entry.key in pinnedKeys
                                        item { shape ->
                                            CampusServiceRow(
                                                entry = entry,
                                                shape = shape,
                                                isEditingPins = isEditingPins,
                                                isPinned = pinned,
                                                canAddMore = canAddMore,
                                                onClick = { onOpen(entry.key) },
                                                onTogglePin = { togglePin(entry.key) }
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        item(key = "webLinks", span = { GridItemSpan(maxLineSpan) }) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 2.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "常用网站",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Spacer(Modifier.weight(1f))
                                    if (pinnedEntries.isEmpty() && !isEditingPins) {
                                        TextButton(
                                            onClick = { isEditingPins = true },
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                                        ) {
                                            Text("管理常用")
                                        }
                                    }
                                }
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    val canAddMore = pinnedKeys.size < CampusPinnedConfig.MAX_PINNED_COUNT
                                    webEntries.forEach { entry ->
                                        val pinned = entry.key in pinnedKeys
                                        val harmonized = rememberHarmonizedSemantic(entry.tint)
                                        WebLinkCapsule(
                                            title = entry.title,
                                            icon = if (isEditingPins) {
                                                if (pinned) Icons.Default.RemoveCircle else Icons.Default.AddCircle
                                            } else {
                                                entry.icon
                                            },
                                            tint = if (isEditingPins) {
                                                when {
                                                    pinned -> MaterialTheme.colorScheme.error
                                                    canAddMore -> MaterialTheme.colorScheme.primary
                                                    else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                                                }
                                            } else {
                                                harmonized
                                            },
                                            onClick = {
                                                if (isEditingPins) {
                                                    if (pinned || canAddMore) togglePin(entry.key)
                                                } else {
                                                    onOpen(entry.key)
                                                }
                                            }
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
}

@Composable
private fun CampusSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .height(46.dp),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Search,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart
            ) {
                if (query.isEmpty()) {
                    Text(
                        text = "搜索校园服务",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        color = MaterialTheme.colorScheme.onSurface
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onSearch() }),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            if (query.isNotEmpty()) {
                IconButton(
                    onClick = { onQueryChange("") },
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "清除搜索",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CampusPinnedCard(
    entry: CampusServiceEntry,
    isEditing: Boolean,
    isDragging: Boolean,
    canMoveToFront: Boolean,
    dragModifier: Modifier,
    onOpen: () -> Unit,
    onRemove: () -> Unit,
    onMoveToFront: () -> Unit,
    onStartManage: () -> Unit
) {
    var showMenu by remember { mutableStateOf(false) }
    val bgColor by animateColorAsState(
        targetValue = if (isDragging) {
            MaterialTheme.colorScheme.surfaceContainerHigh
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        label = "pinnedCardBg"
    )
    val scale by animateFloatAsState(
        targetValue = if (isDragging) 1.03f else 1f,
        label = "pinnedCardScale"
    )
    val interactionSource = remember { MutableInteractionSource() }
    val cardModifier = Modifier
        .fillMaxWidth()
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .then(if (!isEditing) Modifier.expressivePressScale(interactionSource, pressedScale = 0.97f) else Modifier)
        .then(dragModifier)

    Box(modifier = Modifier.fillMaxWidth()) {
        Surface(
            modifier = cardModifier
                .clip(RoundedCornerShape(20.dp))
                .combinedClickable(
                    interactionSource = interactionSource,
                    indication = LocalIndication.current,
                    enabled = !isEditing,
                    onClick = onOpen,
                    onLongClick = { showMenu = true }
                ),
            shape = RoundedCornerShape(20.dp),
            color = bgColor
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(11.dp)
            ) {
                SemanticIconBadge(
                    icon = entry.icon,
                    tint = entry.tint,
                    size = 36.dp,
                    iconSize = 19.dp,
                    cornerRadius = 11.dp
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = entry.shortTitle,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (entry.compactSubtitle.isNotBlank()) {
                        Text(
                            text = entry.compactSubtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (isEditing) {
                    Icon(
                        imageVector = Icons.Default.DragIndicator,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        if (isEditing) {
            IconButton(
                onClick = onRemove,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 4.dp, y = (-4).dp)
                    .size(28.dp)
                    .semantics { contentDescription = "移出常用 ${entry.title}" }
            ) {
                Icon(
                    imageVector = Icons.Default.RemoveCircle,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        DropdownMenu(
            expanded = showMenu,
            onDismissRequest = { showMenu = false }
        ) {
            if (canMoveToFront) {
                DropdownMenuItem(
                    text = { Text("移到最前") },
                    leadingIcon = { Icon(Icons.Default.VerticalAlignTop, null, Modifier.size(18.dp)) },
                    onClick = {
                        showMenu = false
                        onMoveToFront()
                    }
                )
            }
            DropdownMenuItem(
                text = { Text("管理常用与排序") },
                leadingIcon = { Icon(Icons.Default.SwapVert, null, Modifier.size(18.dp)) },
                onClick = {
                    showMenu = false
                    onStartManage()
                }
            )
            DropdownMenuItem(
                text = { Text("移出常用", color = MaterialTheme.colorScheme.error) },
                leadingIcon = {
                    Icon(
                        Icons.Default.RemoveCircleOutline,
                        null,
                        Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.error
                    )
                },
                onClick = {
                    showMenu = false
                    onRemove()
                }
            )
        }
    }
}

@Composable
private fun CampusServiceRow(
    entry: CampusServiceEntry,
    shape: Shape,
    isEditingPins: Boolean,
    isPinned: Boolean,
    canAddMore: Boolean,
    onClick: () -> Unit,
    onTogglePin: () -> Unit
) {
    val canToggle = isPinned || canAddMore
    val interactionSource = remember { MutableInteractionSource() }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape),
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        onClick = {
            if (isEditingPins) {
                if (canToggle) onTogglePin()
            } else {
                onClick()
            }
        },
        enabled = !isEditingPins || canToggle,
        interactionSource = interactionSource
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            SemanticIconBadge(
                icon = entry.icon,
                tint = entry.tint,
                size = 36.dp,
                iconSize = 20.dp,
                cornerRadius = 12.dp,
                modifier = Modifier.graphicsLayer {
                    alpha = if (isEditingPins && !isPinned && !canAddMore) 0.45f else 1f
                }
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = entry.title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (entry.subtitle.isNotBlank()) {
                    Text(
                        text = entry.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (isEditingPins) {
                Icon(
                    imageVector = if (isPinned) Icons.Default.RemoveCircle else Icons.Default.AddCircle,
                    contentDescription = if (isPinned) "移出常用 ${entry.title}" else "加入常用 ${entry.title}",
                    tint = when {
                        isPinned -> MaterialTheme.colorScheme.error
                        canAddMore -> MaterialTheme.colorScheme.primary
                        else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                    },
                    modifier = Modifier.size(22.dp)
                )
            } else {
                Icon(
                    imageVector = if (entry.isWeb) {
                        Icons.AutoMirrored.Filled.OpenInNew
                    } else {
                        Icons.AutoMirrored.Filled.KeyboardArrowRight
                    },
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(if (entry.isWeb) 18.dp else 20.dp)
                )
            }
        }
    }
}
