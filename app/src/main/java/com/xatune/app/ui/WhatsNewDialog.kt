package com.xatune.app.ui

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.EventNote
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.xatune.app.BuildConfig

data class WhatsNewHighlight(
    val id: String,
    val icon: ImageVector,
    val color: Color,
    val title: String,
    val detail: String
)

data class WhatsNewChangelogSection(
    val id: String,
    val category: String,
    val color: Color,
    val items: List<String>
)

data class WhatsNewRelease(
    val version: String,
    val title: String,
    val highlights: List<WhatsNewHighlight>,
    val changelogSections: List<WhatsNewChangelogSection>,
    val recentUpdatesTitle: String,
    val recentUpdateSections: List<WhatsNewChangelogSection>
) {
    companion object {
        private val Blue = Color(0xFF007AFF)
        private val Orange = Color(0xFFFF9500)
        private val Teal = Color(0xFF00897B)
        private val Indigo = Color(0xFF5856D6)
        private val Purple = Color(0xFFAF52DE)
        private val Green = Color(0xFF2E7D32)

        val Current = WhatsNewRelease(
            version = "1.2.1",
            title = "XATune 1.2.1 新功能",
            highlights = listOf(
                WhatsNewHighlight(
                    id = "schedule-todo",
                    icon = Icons.Default.EventNote,
                    color = Blue,
                    title = "每日日程与待办看板",
                    detail = "新增每日日程时间轴与待办看板，并支持日程写入系统日历。"
                ),
                WhatsNewHighlight(
                    id = "reminders-widgets",
                    icon = Icons.Default.NotificationsActive,
                    color = Orange,
                    title = "通知提醒与桌面小组件",
                    detail = "新增日程/待办通知提醒与待办桌面小组件，重要安排不再遗漏。"
                ),
                WhatsNewHighlight(
                    id = "chaoxing-sync",
                    icon = Icons.Default.Sync,
                    color = Teal,
                    title = "超星学习通同步",
                    detail = "支持同步学习通作业、考试、任务点、分组任务及讨论，并自动整合至日程/待办。"
                ),
                WhatsNewHighlight(
                    id = "external-schools",
                    icon = Icons.Default.AccountBalance,
                    color = Indigo,
                    title = "外校课表导入",
                    detail = "无需 XATU 账号即可使用课表，支持 280+ 高校教务导入及 AI 识别导入。"
                ),
                WhatsNewHighlight(
                    id = "graduate-support",
                    icon = Icons.Default.School,
                    color = Purple,
                    title = "研究生支持",
                    detail = "现已支持研究生登录并适配相关功能，同时上线通知公告、图书馆、西工印迹与空教室。"
                )
            ),
            changelogSections = listOf(
                WhatsNewChangelogSection(
                    id = "added",
                    category = "新增",
                    color = Blue,
                    items = listOf(
                        "每日日程时间轴与待办看板，并支持日程写入系统日历。",
                        "日程/待办通知提醒与待办桌面小组件。",
                        "超星学习通同步，支持同步学习通作业、考试、任务点、分组任务及讨论，并自动整合至日程/待办。"
                    )
                ),
                WhatsNewChangelogSection(
                    id = "improved",
                    category = "优化",
                    color = Green,
                    items = listOf(
                        "线上/手动考试管理：支持添加自定义考试与线上考试，并在考试页切换显示线上考试。",
                        "向独立课表（非本校）用户开放日程、待办及线上/手动考试功能。",
                        "在校园网页浏览页工具栏关闭按钮旁新增返回按钮。",
                        "重设计多个页面布局。"
                    )
                ),
                WhatsNewChangelogSection(
                    id = "fixed",
                    category = "修复",
                    color = Orange,
                    items = listOf(
                        "学期隔离与课表显示：首页课表隔离到当前登录学生学期并优化匹配逻辑；“回到现在”自动切回当前学期学生课表。",
                        "隐藏无日期学期的日期显示。",
                        "支持将重叠课程合并显示为冲突卡片。"
                    )
                )
            ),
            recentUpdatesTitle = "近期更新（1.2.0）",
            recentUpdateSections = listOf(
                WhatsNewChangelogSection(
                    id = "1.2.0-added",
                    category = "新增",
                    color = Blue,
                    items = listOf(
                        "现已支持研究生登录，并已适配相关功能，部分功能受限于本科生系统已隐藏。",
                        "外校学生无需 XATU 账号也能使用课表功能，支持通过各校教务系统登录页导入课表，已适配280+高校，未适配的高校亦支持 AI 识别导入。（教务适配基于 shiguang_warehouse 项目改进）",
                        "「通知公告」，聚合校内各学院与部门官网通知。",
                        "「图书馆」，可管理图书借阅情况，查图书信息等功能。",
                        "「西工印迹」，可快速查看二课项目、成绩。",
                        "「空教室」，可快速查询空闲教室。"
                    )
                ),
                WhatsNewChangelogSection(
                    id = "1.2.0-improved",
                    category = "优化",
                    color = Green,
                    items = listOf(
                        "课表现在能显示月份。",
                        "课表二维码的分享逻辑。"
                    )
                )
            )
        )
    }
}

object WhatsNewStore {
    private const val PREFS_NAME = "xatune_whats_new"
    const val LAST_SEEN_COMMIT_KEY = "whatsNew.lastSeenCommit"

    val currentBuildIdentifier: String
        get() {
            val commit = BuildConfig.GIT_COMMIT.trim()
            return if (commit.isNotEmpty() && commit != "dev") commit else BuildConfig.VERSION_NAME
        }

    fun shouldPresent(
        context: Context,
        currentVersion: String = BuildConfig.VERSION_NAME,
        currentIdentifier: String = currentBuildIdentifier,
        release: WhatsNewRelease = WhatsNewRelease.Current
    ): Boolean {
        if (currentVersion != release.version) return false
        val lastSeen = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(LAST_SEEN_COMMIT_KEY, null)
        return lastSeen != currentIdentifier
    }

    fun markSeen(
        context: Context,
        identifier: String = currentBuildIdentifier
    ) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(LAST_SEEN_COMMIT_KEY, identifier)
            .apply()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WhatsNewDialog(
    release: WhatsNewRelease = WhatsNewRelease.Current,
    onContinue: () -> Unit,
    onOpenSupport: () -> Unit
) {
    var showFullChangelog by remember { mutableStateOf(false) }

    Dialog(
        onDismissRequest = {
            if (showFullChangelog) {
                showFullChangelog = false
            } else {
                onContinue()
            }
        },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp,
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 520.dp)
                .fillMaxHeight(0.90f)
                .padding(horizontal = 12.dp, vertical = 16.dp)
                .testTag("whatsNewDialog")
        ) {
            if (showFullChangelog) {
                WhatsNewFullChangelogContent(
                    release = release,
                    onBack = { showFullChangelog = false }
                )
            } else {
                WhatsNewOverviewContent(
                    release = release,
                    onShowChangelog = { showFullChangelog = true },
                    onOpenSupport = onOpenSupport,
                    onContinue = onContinue
                )
            }
        }
    }
}

@Composable
private fun WhatsNewOverviewContent(
    release: WhatsNewRelease,
    onShowChangelog: () -> Unit,
    onOpenSupport: () -> Unit,
    onContinue: () -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(34.dp))
            Text(
                text = release.title,
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(28.dp))

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(22.dp)
            ) {
                release.highlights.forEach { item ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Box(
                            modifier = Modifier.size(40.dp).padding(top = 2.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = item.icon,
                                contentDescription = null,
                                tint = item.color,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(
                                text = item.title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = item.detail,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                lineHeight = 20.sp
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    onClick = onShowChangelog,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f).height(46.dp).testTag("whatsNewFullChangelog")
                ) {
                    Icon(Icons.Default.Description, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("完整日志", maxLines = 1)
                }

                OutlinedButton(
                    onClick = onOpenSupport,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = SupportHeartColor),
                    modifier = Modifier.weight(1f).height(46.dp).testTag("whatsNewSupport")
                ) {
                    Icon(Icons.Default.Favorite, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("赞助支持", maxLines = 1)
                }
            }

            Button(
                onClick = onContinue,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().height(50.dp).testTag("whatsNewContinue")
            ) {
                Text(
                    text = "继续",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

private data class FlatChangelogEntry(
    val id: String,
    val category: String,
    val color: Color,
    val text: String
)

private fun List<WhatsNewChangelogSection>.flattenEntries(): List<FlatChangelogEntry> =
    flatMap { section ->
        section.items.mapIndexed { index, item ->
            FlatChangelogEntry(
                id = "${section.id}-$index",
                category = section.category,
                color = section.color,
                text = item
            )
        }
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WhatsNewFullChangelogContent(
    release: WhatsNewRelease,
    onBack: () -> Unit
) {
    val currentEntries = remember(release) { release.changelogSections.flattenEntries() }
    val recentEntries = remember(release) { release.recentUpdateSections.flattenEntries() }

    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text("完整日志", fontWeight = FontWeight.SemiBold) },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.surface
            )
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize().testTag("whatsNewChangelogList"),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Text(
                    text = release.version,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
                )
            }
            item {
                ContentCard(Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                        currentEntries.forEachIndexed { index, entry ->
                            WhatsNewChangelogRow(entry)
                            if (index < currentEntries.lastIndex) {
                                HorizontalDivider(
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                                )
                            }
                        }
                    }
                }
            }

            if (recentEntries.isNotEmpty()) {
                item {
                    Text(
                        text = release.recentUpdatesTitle,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 8.dp, bottom = 4.dp)
                    )
                }
                item {
                    ContentCard(Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                            recentEntries.forEachIndexed { index, entry ->
                                WhatsNewChangelogRow(entry)
                                if (index < recentEntries.lastIndex) {
                                    HorizontalDivider(
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(12.dp)) }
        }
    }
}

@Composable
private fun WhatsNewChangelogRow(entry: FlatChangelogEntry) {
    Text(
        text = buildAnnotatedString {
            withStyle(SpanStyle(color = entry.color, fontWeight = FontWeight.SemiBold)) {
                append("${entry.category}：")
            }
            append(entry.text)
        },
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurface,
        lineHeight = 22.sp,
        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp)
    )
}
