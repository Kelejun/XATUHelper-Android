package com.xatune.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

private data class CampusEntry(
    val key: String,
    val title: String,
    val subtitle: String,
    val icon: ImageVector
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun CampusScreen(campus: CampusState, isGraduate: Boolean = false, graduateCasBound: Boolean = true, onSettings: () -> Unit, onOpen: (String) -> Unit) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val electricSubtitle = when {
        isGraduate && !graduateCasBound -> "绑定统一身份认证后查看"
        campus.electric != null -> "剩 ${campus.electric.balance} ${campus.dorm?.balanceUnit ?: "度"}"
        else -> "宿舍还剩多少电费"
    }
    val groups = if (isGraduate) {
        listOf(
            Triple("教务", 0, listOf(
                CampusEntry("exams", "考试安排", "自定义考试与线上考试", Icons.Default.Assignment),
                CampusEntry("grades", "成绩", "全部课程成绩与已修学分", Icons.Default.Assessment),
                CampusEntry("calendar", "校历", "什么时候放假？", Icons.Default.EventAvailable)
            )),
            Triple("生活", 1, listOf(
                CampusEntry("electricity", "电费", electricSubtitle, Icons.Default.Bolt),
                CampusEntry("netfee", "校园网充值", "续费、查套餐", Icons.Default.Wifi),
                CampusEntry("leave", "请销假", "请假、销假都在这里", Icons.Default.Description)
            )),
            Triple("课外", 2, listOf(
                CampusEntry("library", "图书馆", "馆藏检索、借阅与续借", Icons.Default.LocalLibrary),
                CampusEntry("campusNotices", "通知公告", "研究生院、各学院公告聚合", Icons.Default.Newspaper)
            )),
            Triple("杂项", 3, listOf(
                CampusEntry("ehall", "一网通办", "更多校园线上服务", Icons.Default.Apps),
                CampusEntry("yjsy", "研究生系统", "进入研究生管理信息系统", Icons.Default.Language)
            ))
        )
    } else {
        listOf(
            Triple("教务", 0, listOf(
                CampusEntry("exams", "考试安排", "时间、考场、座位号", Icons.Default.Assignment),
                CampusEntry("grades", "成绩", "每学期的课程成绩", Icons.Default.Assessment),
                CampusEntry("plan", "学业完成情况", "毕业要修多少学分", Icons.Default.School),
                CampusEntry("calendar", "校历", "什么时候放假？", Icons.Default.EventAvailable)
            )),
            Triple("生活", 1, listOf(
                CampusEntry("electricity", "电费", electricSubtitle, Icons.Default.Bolt),
                CampusEntry("netfee", "校园网充值", "续费、查套餐", Icons.Default.Wifi),
                CampusEntry("checkin", "签到", "按时点一下，别断签", Icons.Default.Verified),
                CampusEntry("leave", "请销假", "请假、销假都在这里", Icons.Default.Description)
            )),
            Triple("课外", 2, listOf(
                CampusEntry("campusNotices", "通知公告", "教务处、各学院公告聚合", Icons.Default.Newspaper),
                CampusEntry("library", "图书馆", "馆藏检索、借阅与续借", Icons.Default.LocalLibrary),
                CampusEntry("xgyj", "西工印迹", "第二课堂、活动与学分", Icons.Default.EmojiEvents),
                CampusEntry("freeClassroom", "空教室", "实时查询空闲自习教室", Icons.Default.MeetingRoom)
            )),
            Triple("杂项", 3, listOf(
                CampusEntry("ehall", "一网通办", "更多校园线上服务", Icons.Default.Apps),
                CampusEntry("eams", "教务系统", "进入学校教务网页", Icons.Default.Language)
            ))
        )
    }
    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            LargeTopAppBar(
                title = { Text("校园", fontWeight = FontWeight.SemiBold) },
                actions = {
                    IconButton(onClick = onSettings) {
                        Icon(Icons.Default.Settings, "设置")
                    }
                },
                scrollBehavior = scrollBehavior
            )
        }
    ) { innerPadding ->
        ResponsiveWidthBox(modifier = Modifier.padding(innerPadding).fillMaxSize()) {
            LazyColumn(
                Modifier.fillMaxSize().testTag("campus"),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                groups.forEach { (title, tone, entries) ->
                    item(key = title) {
                        val iconBg = when (tone) {
                            0 -> MaterialTheme.colorScheme.primaryContainer
                            1 -> MaterialTheme.colorScheme.secondaryContainer
                            2 -> MaterialTheme.colorScheme.tertiaryContainer
                            else -> MaterialTheme.colorScheme.surfaceVariant
                        }
                        val iconFg = when (tone) {
                            0 -> MaterialTheme.colorScheme.onPrimaryContainer
                            1 -> MaterialTheme.colorScheme.onSecondaryContainer
                            2 -> MaterialTheme.colorScheme.onTertiaryContainer
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                        GroupedSection(title = title) {
                            entries.forEach { entry ->
                                item { shape ->
                                    GroupedNavigationRow(
                                        shape = shape,
                                        title = entry.title,
                                        subtitle = entry.subtitle,
                                        icon = entry.icon,
                                        iconContainerColor = iconBg,
                                        iconTint = iconFg,
                                        onClick = { onOpen(entry.key) }
                                    )
                                }
                            }
                        }
                    }
                }
                item { Spacer(Modifier.height(8.dp)) }
            }
        }
    }
}

