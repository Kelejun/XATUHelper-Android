package com.xatune.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.EventNote
import androidx.compose.material.icons.filled.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.xatune.app.BuildConfig
import com.xatune.app.HelperApplication
import com.xatune.app.R
import com.xatune.app.data.AppThemeConfig
import com.xatune.app.data.ReceivedAnnouncement
import com.xatune.app.data.UpdateChannel
import com.xatune.app.data.UpdateServer
import com.xatune.app.model.*
import com.xatune.app.platform.CheckinLocationPreferences
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale

private val settingsQqGroupNumber = "934935585"
private val settingsQqGroupJoinUrl = "https://qm.qq.com/q/k1mGynJlrW"

private fun settingsTime(at: Long): String =
    Instant.ofEpochMilli(at).atZone(SchoolZone).format(DateTimeFormatter.ofPattern("MM-dd HH:mm"))

@Composable
fun SettingsScreen(
    state: UiState,
    onBack: () -> Unit,
    onCalibrate: () -> Unit,
    onRelogin: () -> Unit,
    onLogout: () -> Unit,
    onReminders: () -> Unit = {},
    onWidgets: () -> Unit = {},
    onWeekend: (Boolean) -> Unit = {},
    onDiagnostics: (Boolean) -> Unit = {},
    campus: CampusState = CampusState(),
    onAutoElectric: (Boolean) -> Unit = {},
    update: UpdateUi = UpdateUi(),
    onCheckUpdates: () -> Unit = {},
    onCheckinLocation: () -> Unit = {},
    onUpdateChannel: (UpdateChannel) -> Unit = {},
    onUpdateServer: (UpdateServer) -> Unit = {},
    onUpdateRepository: (String) -> Unit = {},
    onAutomaticUpdates: (Boolean) -> Unit = {},
    announcements: AnnouncementViewModel? = null,
    onOpenAnnouncement: (ReceivedAnnouncement) -> Unit = {},
    onAnnouncementHistory: () -> Unit = {},
    onReducedInformationUpdates: (Boolean) -> Unit = {},
    onTimetableSettings: (() -> Unit)? = null,
    onInformationUpdates: (() -> Unit)? = null,
    onAppUpdates: (() -> Unit)? = null,
    onSupport: (() -> Unit)? = null,
    onLoadProfile: (() -> Unit)? = null,
    showBack: Boolean = true,
    onSwitchToCampusLogin: () -> Unit = {},
    onOpenSourceLicenses: (() -> Unit)? = null,
    onManageGraduateCas: (() -> Unit)? = null,
    onScheduleSettings: (() -> Unit)? = null,
    onHomeCardSettings: (() -> Unit)? = null,
    onChaoxingSync: (() -> Unit)? = null,
    chaoxingStatusText: String? = null,
    onWhatsNew: (() -> Unit)? = null,
    themeConfig: AppThemeConfig = AppThemeConfig.defaultForSdk(),
    onThemeSettings: (() -> Unit)? = null
) {
    var confirmLogout by remember { mutableStateOf(false) }
    var privacy by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val location by rememberCheckinLocationSettings()
    val locationPreferences = remember(context) { CheckinLocationPreferences(context) }
    val statistics = remember(context) { (context.applicationContext as HelperApplication).statistics }
    var statisticsEnabled by remember { mutableStateOf(statistics.enabled) }
    var versionTaps by remember { mutableIntStateOf(0) }
    val dark = isSystemInDarkTheme()
    val scrollBehavior = MiuixScrollBehavior()
    val studentName = state.academic[academicKey(AcademicKind.PLAN, "all")]?.data?.plan?.studentName?.trim().orEmpty()

    LaunchedEffect(state.account, studentName, state.isStandalone, state.isGraduate) {
        if (!state.isStandalone && !state.isGraduate && studentName.isEmpty() && state.account.isNotBlank() && !state.demo) {
            onLoadProfile?.invoke()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = "设置",
                navigationIcon = {
                    if (showBack) {
                        AppBackIconButton(onClick = onBack)
                    }
                },
                scrollBehavior = scrollBehavior
            )
        }
    ) { padding ->
        ResponsiveWidthBox(modifier = Modifier.padding(padding).fillMaxSize()) {
            LazyColumn(
                state = rememberPersistedLazyListState("settings:${if (showBack) "page" else "tab"}"),
                modifier = Modifier
                    .fillMaxSize()
                    .nestedScroll(scrollBehavior.nestedScrollConnection)
                    .testTag("settings"),
                contentPadding = PaddingValues(
                    start = 20.dp,
                    end = 20.dp,
                    top = 12.dp,
                    bottom = 12.dp + if (!showBack) LocalMainBottomBarPadding.current else 0.dp
                ),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                item {
                    ContentCard(
                        modifier = Modifier.fillMaxWidth(),
                        tint = MiuixTheme.colorScheme.primary
                    ) {
                        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                SemanticIconBadge(
                                    icon = Icons.Default.AccountCircle,
                                    tint = MiuixTheme.colorScheme.primary,
                                    size = 48.dp,
                                    iconSize = 30.dp,
                                    cornerRadius = 16.dp
                                )
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        when {
                                            state.isStandalone -> state.standaloneSchoolName?.takeIf { it.isNotBlank() } ?: "通用课表模式"
                                            state.demo -> "示例同学"
                                            state.isGraduate -> "研究生账号"
                                            else -> studentName.ifEmpty { "未获取姓名" }
                                        },
                                        style = MiuixTheme.textStyles.title4,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MiuixTheme.colorScheme.onSurface
                                    )
                                    if (state.isStandalone) {
                                        Text(
                                            "免登录单课表模式 · 本地数据独立保存",
                                            style = MiuixTheme.textStyles.body2,
                                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                        )
                                    } else {
                                        SelectionContainer {
                                            Text(
                                                "学号：${if (state.demo) "—" else state.account.ifEmpty { "—" }}",
                                                style = MiuixTheme.textStyles.body2,
                                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                            )
                                        }
                                    }
                                }
                            }
                            HorizontalDivider(color = MiuixTheme.colorScheme.dividerLine.copy(alpha = 0.65f))
                            if (state.isStandalone) {
                                AppOutlinedButton(
                                    onClick = onSwitchToCampusLogin,
                                    enabled = !state.busy,
                                    modifier = Modifier.fillMaxWidth().testTag("switchToCampusLogin")
                                ) {
                                    Text(
                                        "切换到西安工大登录",
                                        color = if (!state.busy) MiuixTheme.colorScheme.onSurface else MiuixTheme.colorScheme.disabledOnSurface
                                    )
                                }
                            } else {
                                if (state.isGraduate && onManageGraduateCas != null) {
                                    Surface(
                                        onClick = onManageGraduateCas,
                                        enabled = !state.busy,
                                        shape = RoundedCornerShape(12.dp),
                                        color = MiuixTheme.colorScheme.surface.copy(alpha = 0.72f),
                                        modifier = Modifier.fillMaxWidth().testTag("graduateCasBindEntry")
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                "统一身份认证",
                                                style = MiuixTheme.textStyles.body2,
                                                fontWeight = FontWeight.Medium,
                                                color = MiuixTheme.colorScheme.onSurface
                                            )
                                            Text(
                                                if (state.graduateCasBound) "已绑定" else "未绑定",
                                                style = MiuixTheme.textStyles.body2,
                                                color = if (state.graduateCasBound) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantSummary
                                            )
                                        }
                                    }
                                }
                                AppOutlinedButton(
                                    onClick = { confirmLogout = true },
                                    enabled = !state.busy,
                                    borderColor = MiuixTheme.colorScheme.error.copy(alpha = 0.6f),
                                    contentColor = MiuixTheme.colorScheme.error,
                                    modifier = Modifier.fillMaxWidth().testTag("logout")
                                ) {
                                    Text("退出登录", color = MiuixTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                }

                announcements?.let { center ->
                    item { AnnouncementSettingsGroup(center, onOpenAnnouncement, onAnnouncementHistory) }
                }

                item {
                    GroupedSection(title = "外观与页面") {
                        if (onThemeSettings != null) {
                            item { shape ->
                                GroupedNavigationRow(
                                    shape = shape,
                                    title = "外观配色",
                                    subtitle = themeConfig.summaryLabel(),
                                    icon = Icons.Default.Palette,
                                    iconTintColor = MiuixTheme.colorScheme.primary,
                                    modifier = Modifier.testTag("themeSettingsEntry"),
                                    onClick = onThemeSettings
                                )
                            }
                        }
                        if (onHomeCardSettings != null) {
                            item { shape ->
                                GroupedNavigationRow(
                                    shape = shape,
                                    title = "首页卡片",
                                    subtitle = "自定义首页显示内容与顺序",
                                    icon = Icons.Default.DashboardCustomize,
                                    iconTintColor = CampusSemanticColors.course(dark),
                                    onClick = onHomeCardSettings
                                )
                            }
                        }
                        if (onTimetableSettings != null) {
                            item { shape ->
                                GroupedNavigationRow(
                                    shape = shape,
                                    title = "课程表",
                                    subtitle = if (state.showWeekend) "显示周末 · 校准周次" else "隐藏周末 · 校准周次",
                                    icon = Icons.Default.CalendarMonth,
                                    iconTintColor = CampusSemanticColors.course(dark),
                                    onClick = onTimetableSettings
                                )
                            }
                        } else {
                            item { shape ->
                                GroupedNavigationRow(
                                    shape = shape,
                                    title = "校准第一周日期",
                                    subtitle = "按当前教学周修正本地课表",
                                    icon = Icons.Default.EditCalendar,
                                    iconTintColor = CampusSemanticColors.course(dark),
                                    onClick = onCalibrate
                                )
                            }
                            item { shape ->
                                GroupedToggleRow(
                                    shape = shape,
                                    title = "显示周末",
                                    subtitle = "在周视图中显示周六和周日",
                                    checked = state.showWeekend,
                                    onCheckedChange = onWeekend,
                                    switchModifier = Modifier.testTag("weekendSetting")
                                )
                            }
                        }
                        if (onScheduleSettings != null) {
                            item { shape ->
                                GroupedNavigationRow(
                                    shape = shape,
                                    title = "日程与待办",
                                    subtitle = "线上考试展示、日历写入与提醒",
                                    icon = Icons.AutoMirrored.Filled.EventNote,
                                    iconTintColor = CampusSemanticColors.deadline(dark),
                                    onClick = onScheduleSettings
                                )
                            }
                        }
                    }
                }

                item {
                    GroupedSection(title = "提醒与系统") {
                        if (!state.demo) {
                            item { shape ->
                                GroupedNavigationRow(
                                    shape = shape,
                                    title = "提醒",
                                    subtitle = if (state.isStandalone || state.isGraduate) "上课提醒、系统日历与通知权限" else "上课、考试与系统通知权限",
                                    icon = Icons.Default.Notifications,
                                    iconTintColor = CampusSemanticColors.notices(dark),
                                    onClick = onReminders
                                )
                            }
                        }
                        item { shape ->
                            GroupedNavigationRow(
                                shape = shape,
                                title = "桌面小组件",
                                subtitle = when {
                                    state.isStandalone -> "在桌面查看课程、待办与考试"
                                    else -> "在桌面查看课程、待办、考试与假期"
                                },
                                icon = Icons.Default.Widgets,
                                iconTintColor = CampusSemanticColors.plan(dark),
                                onClick = onWidgets
                            )
                        }
                    }
                }

                if (!state.demo && (onChaoxingSync != null || !state.isStandalone)) {
                    item {
                        GroupedSection(title = "数据与同步") {
                            if (onChaoxingSync != null) {
                                item { shape ->
                                    GroupedNavigationRow(
                                        shape = shape,
                                        title = "学习通同步",
                                        subtitle = "同步作业、分组任务、主题讨论、线上考试与课程任务点",
                                        value = chaoxingStatusText,
                                        icon = Icons.Default.CloudSync,
                                        iconTintColor = CampusSemanticColors.onlineStudy(dark),
                                        onClick = onChaoxingSync
                                    )
                                }
                            }
                            if (!state.isStandalone) {
                                if (onInformationUpdates != null) {
                                    item { shape ->
                                        GroupedNavigationRow(
                                            shape = shape,
                                            title = "信息更新",
                                            subtitle = "电费自动刷新与教务更新频率",
                                            icon = Icons.Default.Sync,
                                            iconTintColor = CampusSemanticColors.holiday(dark),
                                            onClick = onInformationUpdates
                                        )
                                    }
                                } else {
                                    item { shape ->
                                        GroupedToggleRow(
                                            shape = shape,
                                            title = "每日自动刷新电费余额",
                                            subtitle = "根据已绑定宿舍更新本机记录",
                                            checked = campus.autoElectric,
                                            onCheckedChange = onAutoElectric,
                                            enabled = !campus.busy
                                        )
                                    }
                                    item { shape ->
                                        GroupedToggleRow(
                                            shape = shape,
                                            title = "降低教务信息更新频率",
                                            checked = state.reducedInformationUpdates,
                                            onCheckedChange = onReducedInformationUpdates,
                                            switchModifier = Modifier.testTag("reduceInformationUpdates")
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                item {
                    GroupedSection(title = "支持与交流") {
                        if (onSupport != null) {
                            item { shape ->
                                GroupedNavigationRow(
                                    shape = shape,
                                    title = "赞助支持",
                                    icon = Icons.Default.Favorite,
                                    iconTintColor = CampusSemanticColors.supportHeart(dark),
                                    modifier = Modifier.testTag("supportEntry"),
                                    onClick = onSupport
                                )
                            }
                        }
                        item { shape ->
                            GroupedNavigationRow(
                                shape = shape,
                                title = "QQ 讨论群",
                                subtitle = "群号：$settingsQqGroupNumber",
                                icon = ImageVector.vectorResource(R.drawable.ic_qq_outline),
                                iconTintColor = CampusSemanticColors.netfee(dark),
                                modifier = Modifier.testTag("qqDiscussionGroup"),
                                selectableDetail = true,
                                onClick = { uriHandler.openUri(settingsQqGroupJoinUrl) }
                            )
                        }
                        item { shape ->
                            GroupedNavigationRow(
                                shape = shape,
                                title = "GitHub 仓库",
                                subtitle = "Kelejun/XATUHelper-Android",
                                icon = Icons.Default.Code,
                                iconTintColor = CampusSemanticColors.exam(dark),
                                modifier = Modifier.testTag("githubRepository"),
                                onClick = { uriHandler.openUri("https://github.com/Kelejun/XATUHelper-Android") }
                            )
                        }
                    }
                }

                item {
                    GroupedSection(title = "关于") {
                        if (onAppUpdates != null) {
                            item { shape ->
                                GroupedNavigationRow(
                                    shape = shape,
                                    title = "应用更新",
                                    subtitle = update.settings.channel.label,
                                    value = if (update.offer != null) "有新版本" else null,
                                    icon = Icons.Default.SystemUpdate,
                                    iconTintColor = CampusSemanticColors.course(dark),
                                    onClick = onAppUpdates
                                )
                            }
                        }
                        item { shape ->
                            GroupedValueRow(
                                shape = shape,
                                title = "版本",
                                value = "${BuildConfig.VERSION_NAME} (${BuildConfig.GIT_COMMIT})",
                                icon = Icons.Default.Info,
                                iconTintColor = CampusSemanticColors.notices(dark),
                                modifier = Modifier.testTag("appVersion"),
                                onClick = {
                                    versionTaps++
                                    if (versionTaps >= 5) {
                                        locationPreferences.toggleRevealed()
                                        versionTaps = 0
                                    }
                                }
                            )
                        }
                        if (onWhatsNew != null) {
                            item { shape ->
                                GroupedNavigationRow(
                                    shape = shape,
                                    title = "更新日志",
                                    icon = Icons.Default.AutoAwesome,
                                    iconTintColor = CampusSemanticColors.grade(dark),
                                    modifier = Modifier.testTag("whatsNewEntry"),
                                    onClick = onWhatsNew
                                )
                            }
                        }
                        item { shape ->
                            GroupedToggleRow(
                                shape = shape,
                                title = "参与使用统计",
                                checked = statisticsEnabled,
                                onCheckedChange = {
                                    statistics.enabled = it
                                    statisticsEnabled = it
                                },
                                icon = Icons.Default.BarChart,
                                iconTintColor = CampusSemanticColors.onlineStudy(dark),
                                switchModifier = Modifier.testTag("dailyStatisticsSetting")
                            )
                        }
                        item { shape ->
                            GroupedNavigationRow(
                                shape = shape,
                                title = "隐私政策",
                                icon = Icons.Default.PrivacyTip,
                                iconTintColor = CampusSemanticColors.library(dark),
                                onClick = { privacy = true }
                            )
                        }
                        if (onOpenSourceLicenses != null) {
                            item { shape ->
                                GroupedNavigationRow(
                                    shape = shape,
                                    title = "开源许可与致谢",
                                    icon = Icons.Default.Description,
                                    iconTintColor = CampusSemanticColors.remoteCourse(dark),
                                    onClick = onOpenSourceLicenses
                                )
                            }
                        }
                        item { shape ->
                            GroupedValueRow(
                                shape = shape,
                                title = "备案号",
                                value = "粤ICP备2026181989号-1A",
                                icon = Icons.Default.VerifiedUser,
                                iconTintColor = CampusSemanticColors.plan(dark)
                            )
                        }
                    }
                }

                if (onAppUpdates == null) {
                    item {
                        ContentCard(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(20.dp)) {
                                UpdateSettingsPanel(update, onUpdateChannel, onUpdateServer, onUpdateRepository, onAutomaticUpdates, onCheckUpdates)
                            }
                        }
                    }
                }

                if (!state.isStandalone) {
                    item {
                        GroupedSection(
                            title = "诊断",
                            footer = "出现解析异常时，可开启并导出诊断数据给开发者排查。"
                        ) {
                            if (BuildConfig.WEB_DIAGNOSTICS) {
                                item { shape ->
                                    Surface(shape = shape, color = MiuixTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
                                        Box(Modifier.padding(14.dp)) { WebDiagnosticExport() }
                                    }
                                }
                            }
                            item { shape ->
                                GroupedToggleRow(
                                    shape = shape,
                                    title = "显示诊断数据",
                                    subtitle = "查看本机缓存状态与版本信息",
                                    checked = state.showDiagnostics,
                                    onCheckedChange = onDiagnostics,
                                    icon = Icons.Default.BugReport,
                                    iconTintColor = CampusSemanticColors.warning(dark),
                                    switchModifier = Modifier.testTag("diagnosticsSetting")
                                )
                            }
                            if (state.showDiagnostics) {
                                item { shape ->
                                    Surface(shape = shape, color = MiuixTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
                                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                            Text(
                                                diagnosticSummary(state),
                                                style = MiuixTheme.textStyles.footnote1,
                                                color = MiuixTheme.colorScheme.onSurface,
                                                modifier = Modifier.testTag("diagnostics")
                                            )
                                            DiagnosticExport("设置") { diagnosticSummary(state) }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (location.revealed && !state.isGraduate) {
                        item {
                            GroupedSection(
                                title = "签到测试",
                                footer = "先选择位置，再开启传入定位。所选坐标保存在本机，仅用于签到网页。"
                            ) {
                                item { shape ->
                                    GroupedToggleRow(
                                        shape = shape,
                                        title = "传入定位",
                                        subtitle = "开启后签到网页使用所选坐标，关闭恢复实际定位",
                                        checked = location.enabled,
                                        onCheckedChange = locationPreferences::enable,
                                        enabled = location.coordinate != null || location.enabled,
                                        switchModifier = Modifier.testTag("checkinLocationEnabled")
                                    )
                                }
                                item { shape ->
                                    GroupedNavigationRow(
                                        shape = shape,
                                        title = "选择位置",
                                        subtitle = location.coordinate?.let {
                                            "%.6f, %.6f".format(Locale.ROOT, it.latitude, it.longitude)
                                        } ?: "未选择",
                                        icon = Icons.Default.LocationOn,
                                        iconTintColor = CampusSemanticColors.checkin(dark),
                                        modifier = Modifier.testTag("checkinLocationPicker"),
                                        onClick = onCheckinLocation
                                    )
                                }
                            }
                        }
                    }
                }

                item { Spacer(Modifier.height(16.dp)) }
            }
        }
    }

    if (privacy) PrivacyPolicyDialog { privacy = false }
    if (confirmLogout) {
        AppAlertDialog(
            onDismissRequest = { confirmLogout = false },
            title = "退出登录？",
            summary = "将清除此设备上的账号、登录状态、课表和教务缓存。",
            confirmText = "确认退出",
            confirmDestructive = true,
            onConfirm = { confirmLogout = false; onLogout() },
            dismissText = "取消",
            onDismissButton = { confirmLogout = false }
        )
    }
}

@Composable
private fun AnnouncementSettingsGroup(
    center: AnnouncementViewModel,
    onOpen: (ReceivedAnnouncement) -> Unit,
    onHistory: () -> Unit
) {
    val records by center.history.collectAsStateWithLifecycle()
    val latest = records.maxByOrNull { it.announcement.publishedAt }
    GroupedSection(title = "公告") {
        item { shape ->
            Surface(
                shape = shape,
                color = MiuixTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth().clickable(enabled = latest != null) { latest?.let(onOpen) }
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    if (LocalBroadUnifiedStyle.current || LocalSingleLayerIcons.current) {
                        SemanticIconBadge(
                            icon = Icons.Default.Campaign,
                            tint = MiuixTheme.colorScheme.onSecondaryVariant,
                            size = 34.dp,
                            iconSize = 19.dp,
                            cornerRadius = 10.dp,
                            neutral = true
                        )
                    } else {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MiuixTheme.colorScheme.secondaryVariant,
                            contentColor = MiuixTheme.colorScheme.onSecondaryVariant
                        ) {
                            Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) {
                                Icon(Icons.Default.Campaign, null, Modifier.size(20.dp), tint = MiuixTheme.colorScheme.onSecondaryVariant)
                            }
                        }
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            "最新公告",
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                        )
                        Text(
                            latest?.announcement?.title ?: "暂无公告",
                            style = MiuixTheme.textStyles.body1,
                            color = MiuixTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }
        item { shape ->
            GroupedNavigationRow(
                shape = shape,
                title = "历史公告",
                value = "${records.size} 条",
                icon = Icons.Default.History,
                onClick = onHistory
            )
        }
    }
}

@Composable
fun TimetableSettingsScreen(
    state: UiState,
    onBack: () -> Unit,
    onWeekend: (Boolean) -> Unit,
    onHideRemoteCourses: (Boolean) -> Unit = {},
    onCalibrate: () -> Unit,
    onReminders: (() -> Unit)? = null,
    onPeriodSchedule: (() -> Unit)? = null,
    onManageSemesters: (() -> Unit)? = null
) {
    val dark = isSystemInDarkTheme()
    val scrollBehavior = MiuixScrollBehavior()
    Scaffold(
        topBar = {
            TopAppBar(
                title = "课程表设置",
                navigationIcon = { AppBackIconButton(onClick = onBack) },
                scrollBehavior = scrollBehavior
            )
        }
    ) { padding ->
        ResponsiveWidthBox(modifier = Modifier.padding(padding).fillMaxSize()) {
            LazyColumn(
                state = rememberPersistedLazyListState("timetableSettings"),
                modifier = Modifier
                    .fillMaxSize()
                    .nestedScroll(scrollBehavior.nestedScrollConnection)
                    .testTag("timetableSettings"),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                item {
                    GroupedSection(title = "显示") {
                        item { shape ->
                            GroupedToggleRow(
                                shape = shape,
                                title = "显示周末",
                                subtitle = "在周视图中显示周六和周日",
                                checked = state.showWeekend,
                                onCheckedChange = onWeekend,
                                icon = Icons.Default.ViewWeek,
                                iconTintColor = CampusSemanticColors.course(dark),
                                switchModifier = Modifier.testTag("weekendSetting")
                            )
                        }
                        item { shape ->
                            GroupedToggleRow(
                                shape = shape,
                                title = "隐藏线上等课程",
                                subtitle = "隐藏线上教室、平台修读及实践占位课",
                                checked = state.hideRemoteCourses,
                                onCheckedChange = onHideRemoteCourses,
                                icon = Icons.Default.VisibilityOff,
                                iconTintColor = CampusSemanticColors.onlineStudy(dark),
                                switchModifier = Modifier.testTag("hideRemoteCoursesSetting")
                            )
                        }
                        state.table?.takeIf { it.fetchedAt > 0L }?.let { table ->
                            item { shape ->
                                GroupedValueRow(
                                    shape = shape,
                                    title = "上次更新",
                                    value = settingsTime(table.fetchedAt),
                                    icon = Icons.Default.Update,
                                    iconTintColor = CampusSemanticColors.holiday(dark)
                                )
                            }
                        }
                    }
                }
                if (state.isStandalone && (onPeriodSchedule != null || onManageSemesters != null)) {
                    item {
                        GroupedSection(title = "作息与学期") {
                            if (onPeriodSchedule != null) {
                                item { shape ->
                                    GroupedNavigationRow(
                                        shape = shape,
                                        title = "作息时间",
                                        subtitle = "支持 6 至 16 节与自定义每节起止时间",
                                        value = "${state.periodSchedule.periodCount} 节",
                                        icon = Icons.Default.Schedule,
                                        iconTintColor = CampusSemanticColors.deadline(dark),
                                        onClick = onPeriodSchedule
                                    )
                                }
                            }
                            if (onManageSemesters != null) {
                                item { shape ->
                                    GroupedNavigationRow(
                                        shape = shape,
                                        title = "学期管理",
                                        subtitle = "新增、重命名或删除本地学期",
                                        value = "${state.standaloneSemesters.size} 个学期",
                                        icon = Icons.Default.CalendarMonth,
                                        iconTintColor = CampusSemanticColors.course(dark),
                                        onClick = onManageSemesters
                                    )
                                }
                            }
                        }
                    }
                }
                if (!state.demo) {
                    item {
                        CalendarSyncSection(mode = CalendarSyncSectionMode.TIMETABLE)
                    }
                }
                if (!state.demo && onReminders != null) {
                    item {
                        GroupedSection(title = "通知") {
                            item { shape ->
                                GroupedNavigationRow(
                                    shape = shape,
                                    title = "提醒",
                                    subtitle = if (state.isStandalone || state.isGraduate) "设置上课前通知" else "设置上课与考试前通知",
                                    icon = Icons.Default.Notifications,
                                    iconTintColor = CampusSemanticColors.notices(dark),
                                    onClick = onReminders
                                )
                            }
                        }
                    }
                }
                item {
                    GroupedSection(
                        title = "周次校正",
                        footer = "学校校历如果和默认的不一致，可在此修正本地第一周日期。"
                    ) {
                        item { shape ->
                            GroupedNavigationRow(
                                shape = shape,
                                title = "校准第一周日期",
                                subtitle = state.table?.let { table ->
                                    table.parsedMonday()?.let { "当前第一周周一：$it" } ?: "当前学期未设置开学日期"
                                } ?: "按当前教学周修正本地课表",
                                icon = Icons.Default.EditCalendar,
                                iconTintColor = CampusSemanticColors.exam(dark),
                                onClick = onCalibrate
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun InformationUpdatesScreen(
    state: UiState,
    campus: CampusState,
    onBack: () -> Unit,
    onAutoElectric: (Boolean) -> Unit,
    onReducedInformationUpdates: (Boolean) -> Unit
) {
    val dark = isSystemInDarkTheme()
    val scrollBehavior = MiuixScrollBehavior()
    Scaffold(
        topBar = {
            TopAppBar(
                title = "信息更新",
                navigationIcon = { AppBackIconButton(onClick = onBack) },
                scrollBehavior = scrollBehavior
            )
        }
    ) { padding ->
        ResponsiveWidthBox(modifier = Modifier.padding(padding).fillMaxSize()) {
            LazyColumn(
                state = rememberPersistedLazyListState("informationUpdates"),
                modifier = Modifier
                    .fillMaxSize()
                    .nestedScroll(scrollBehavior.nestedScrollConnection)
                    .testTag("informationUpdates"),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                item {
                    GroupedSection(title = "电费") {
                        item { shape ->
                            GroupedToggleRow(
                                shape = shape,
                                title = "每日自动刷新电费余额",
                                subtitle = "根据已绑定宿舍更新本机记录",
                                checked = campus.autoElectric,
                                onCheckedChange = onAutoElectric,
                                icon = Icons.Default.Bolt,
                                iconTintColor = CampusSemanticColors.electricity(dark),
                                enabled = !campus.busy
                            )
                        }
                    }
                }
                item {
                    GroupedSection(
                        title = "教务信息",
                        footer = if (state.isGraduate) "开启后降低课表和成绩的后台自动刷新频率。" else "开启后降低课表、成绩、考试和培养方案的后台自动刷新频率。"
                    ) {
                        item { shape ->
                            GroupedToggleRow(
                                shape = shape,
                                title = "降低教务信息更新频率",
                                checked = state.reducedInformationUpdates,
                                onCheckedChange = onReducedInformationUpdates,
                                icon = Icons.Default.School,
                                iconTintColor = CampusSemanticColors.course(dark),
                                switchModifier = Modifier.testTag("reduceInformationUpdates")
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AppUpdatesScreen(
    update: UpdateUi,
    onBack: () -> Unit,
    onUpdateChannel: (UpdateChannel) -> Unit,
    onUpdateServer: (UpdateServer) -> Unit,
    onUpdateRepository: (String) -> Unit,
    onAutomaticUpdates: (Boolean) -> Unit,
    onCheckUpdates: () -> Unit
) {
    val scrollBehavior = MiuixScrollBehavior()
    Scaffold(
        topBar = {
            TopAppBar(
                title = "应用更新",
                navigationIcon = { AppBackIconButton(onClick = onBack) },
                scrollBehavior = scrollBehavior
            )
        }
    ) { padding ->
        ResponsiveWidthBox(modifier = Modifier.padding(padding).fillMaxSize()) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .nestedScroll(scrollBehavior.nestedScrollConnection)
                    .testTag("appUpdates"),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                item {
                    ContentCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                SemanticIconBadge(
                                    icon = Icons.Default.SystemUpdate,
                                    tint = MiuixTheme.colorScheme.primary,
                                    size = 48.dp,
                                    iconSize = 24.dp,
                                    cornerRadius = 16.dp
                                )
                                Column {
                                    Text(
                                        "XATune ${BuildConfig.VERSION_NAME} (${BuildConfig.GIT_COMMIT})",
                                        style = MiuixTheme.textStyles.headline1,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MiuixTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        "西安工业大学校园助手 · Android",
                                        style = MiuixTheme.textStyles.footnote1,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                    )
                                }
                            }
                            HorizontalDivider(color = MiuixTheme.colorScheme.dividerLine)
                            UpdateSettingsPanel(
                                update = update,
                                onChannel = onUpdateChannel,
                                onServer = onUpdateServer,
                                onRepository = onUpdateRepository,
                                onAutomatic = onAutomaticUpdates,
                                onCheck = onCheckUpdates
                            )
                        }
                    }
                }
            }
        }
    }
}
