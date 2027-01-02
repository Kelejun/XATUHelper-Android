package com.xatune.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.TopAppBar

@Composable
fun ScheduleSettingsScreen(
    state: UiState,
    onBack: () -> Unit,
    onToggleIncludeOnlineExam: (Boolean) -> Unit,
    onOpenReminders: (() -> Unit)? = null
) {
    val scrollBehavior = MiuixScrollBehavior()
    Scaffold(
        topBar = {
            TopAppBar(
                title = "日程与待办",
                navigationIcon = { AppBackIconButton(onClick = onBack) },
                scrollBehavior = scrollBehavior
            )
        }
    ) { padding ->
        ResponsiveWidthBox(modifier = Modifier.padding(padding).fillMaxSize()) {
            LazyColumn(
                modifier = Modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection).testTag("scheduleSettings"),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                item {
                    GroupedSection(
                        title = "显示",
                        footer = "开启后，线上考试会同时出现在考试安排页、首页「下一场考试」以及考试小组件与日历中；关闭时仅在日程与待办中展示。"
                    ) {
                        item { shape ->
                            GroupedToggleRow(
                                shape = shape,
                                title = "考试安排显示线上考试",
                                checked = state.includeOnlineExamInNextExam,
                                onCheckedChange = onToggleIncludeOnlineExam,
                                switchModifier = Modifier.testTag("includeOnlineExamSwitch")
                            )
                        }
                    }
                }
                if (!state.demo) {
                    item {
                        CalendarSyncSection(mode = CalendarSyncSectionMode.SCHEDULE)
                    }
                }
                if (!state.demo && onOpenReminders != null) {
                    item {
                        GroupedSection(title = "通知") {
                            item { shape ->
                                GroupedNavigationRow(
                                    shape = shape,
                                    title = "提醒",
                                    subtitle = "课程、考试、待办与日程提醒",
                                    icon = Icons.Default.Notifications,
                                    onClick = onOpenReminders
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
