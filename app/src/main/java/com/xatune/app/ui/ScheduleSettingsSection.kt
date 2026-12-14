package com.xatune.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * 设置页「通用 → 日程」入口行（放入现有 GroupedSection 内使用）。
 */
@Composable
internal fun ScheduleSettingsEntryRow(
    shape: Shape,
    onClick: () -> Unit,
    subtitle: String = "线上考试、已完成 DDL、远程课程"
) {
    GroupedNavigationRow(
        shape = shape,
        title = "日程",
        subtitle = subtitle,
        icon = Icons.Default.DateRange,
        onClick = onClick
    )
}

/**
 * 供设置页直接嵌入的日程分组（标题 + 三个开关）。
 *
 * 用法：
 * ```
 * ScheduleSettingsSection(controller = scheduleController)
 * ```
 */
@Composable
internal fun ScheduleSettingsSection(
    controller: ScheduleController,
    modifier: Modifier = Modifier,
    title: String? = "日程",
    footer: String? = "「显示已完成的 DDL」只影响 DDL 看板；已完成项仍保留在日程数据中。"
) {
    val ui by controller.ui.collectAsState()
    ScheduleSettingsContent(
        ui = ui,
        onIncludeOnlineExamChange = controller::setIncludeOnlineExamInNextExam,
        onShowCompletedChange = controller::setShowCompletedDeadlines,
        onHideRemoteChange = controller::setHideRemoteCourses,
        modifier = modifier,
        title = title,
        footer = footer
    )
}

@Composable
private fun ScheduleSettingsContent(
    ui: ScheduleUiState,
    onIncludeOnlineExamChange: (Boolean) -> Unit,
    onShowCompletedChange: (Boolean) -> Unit,
    onHideRemoteChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    title: String? = "日程",
    footer: String? = null
) {
    GroupedSection(
        title = title,
        footer = footer,
        modifier = modifier
    ) {
        item { shape ->
            GroupedToggleRow(
                shape = shape,
                title = "考试安排显示线上考试",
                subtitle = if (ui.isGraduate) {
                    "当前为研究生模式，不提供本科考试安排"
                } else {
                    "开启后，线上考试也会出现在下一场考试与考试列表中"
                },
                checked = ui.includeOnlineExamInNextExam,
                onCheckedChange = onIncludeOnlineExamChange,
                enabled = !ui.isGraduate
            )
        }
        item { shape ->
            GroupedToggleRow(
                shape = shape,
                title = "显示已完成的 DDL",
                subtitle = "在 DDL 看板中显示已勾选完成或手动完成的项目",
                checked = ui.showCompletedDeadlines,
                onCheckedChange = onShowCompletedChange
            )
        }
        item { shape ->
            GroupedToggleRow(
                shape = shape,
                title = "隐藏远程课程",
                subtitle = "隐藏学习通等平台的远程课程，避免与课表课程重复",
                checked = ui.hideRemoteCourses,
                onCheckedChange = onHideRemoteChange
            )
        }
    }
}

/**
 * 独立的「日程设置」子页（设置 → 通用 → 日程）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ScheduleSettingsScreen(
    controller: ScheduleController,
    modifier: Modifier = Modifier,
    showBack: Boolean = true,
    onBack: (() -> Unit)? = null
) {
    val ui by controller.ui.collectAsState()
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "日程设置",
                        fontWeight = FontWeight.SemiBold
                    )
                },
                navigationIcon = {
                    if (showBack) {
                        IconButton(onClick = { onBack?.invoke() }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                        }
                    }
                }
            )
        }
    ) { padding ->
        ResponsiveWidthBox(
            modifier = Modifier.padding(padding)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(PaddingValues(horizontal = 16.dp, vertical = 12.dp)),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                ScheduleSettingsContent(
                    ui = ui,
                    onIncludeOnlineExamChange = controller::setIncludeOnlineExamInNextExam,
                    onShowCompletedChange = controller::setShowCompletedDeadlines,
                    onHideRemoteChange = controller::setHideRemoteCourses,
                    title = "显示设置",
                    footer = "「显示已完成的 DDL」只影响 DDL 看板；已完成项仍保留在日程数据中。"
                )

                GroupedSection(
                    title = "数据",
                    footer = "日程数据保存在本机，学习通导入的课程、作业与考试按账号隔离。"
                ) {
                    item { shape ->
                        GroupedNavigationRow(
                            shape = shape,
                            title = "重新加载日程数据",
                            subtitle = "共 ${ui.items.size} 条手动日程 / 导入项",
                            value = if (ui.isStandalone) "独立模式" else if (ui.isGraduate) "研究生" else "本科",
                            icon = Icons.Default.Refresh,
                            onClick = { controller.refresh() }
                        )
                    }
                }

                InfoPanel(
                    text = when {
                        ui.isStandalone ->
                            "独立模式：课表、学习通作业/考试均需手动导入或添加；课表课程可视为远程课程并支持隐藏。"
                        ui.isGraduate ->
                            "研究生模式：不提供本科考试安排与学习通导入，可手动添加作业、考试与 DDL。"
                        else ->
                            "本科模式：支持导入学习通课表、作业与考试安排，也可手动添加日程、作业、考试与 DDL。"
                    }
                )
            }
        }
    }
}
