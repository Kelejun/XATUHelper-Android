package com.xatune.app.ui

import android.content.Context
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.EventNote
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.DashboardCustomize
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.ViewWeek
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
        private val Blue = CampusSemanticColors.course(false)
        private val Orange = CampusSemanticColors.warning(false)
        private val Teal = CampusSemanticColors.onlineStudy(false)
        private val Indigo = CampusSemanticColors.exam(false)
        private val Purple = CampusSemanticColors.xgyj(false)
        private val Green = CampusSemanticColors.success(false)

        val Current = WhatsNewRelease(
            version = "1.2.3",
            title = "XATune 1.2.3 新功能",
            highlights = listOf(
                WhatsNewHighlight(
                    id = "m3-expressive",
                    icon = Icons.Default.AutoAwesome,
                    color = Blue,
                    title = "Material 3 Expressive 全新视觉",
                    detail = "统一扁平 tonal 卡片、语义色徽章、波浪进度条与弹簧按压和 Tab 切换动效。"
                ),
                WhatsNewHighlight(
                    id = "home-cards",
                    icon = Icons.Default.DashboardCustomize,
                    color = Indigo,
                    title = "首页焦点卡与自定义排序",
                    detail = "新增正在上/下一节课焦点卡，支持直达详情并在设置中开关和拖拽排序 6 类首页卡片。"
                ),
                WhatsNewHighlight(
                    id = "campus-redesign",
                    icon = Icons.Default.School,
                    color = Teal,
                    title = "校园页常用置顶与搜索",
                    detail = "支持最多 4 项常用卡片拖拽排序、独立语义色图标、关键词搜索与常用网站胶囊。"
                ),
                WhatsNewHighlight(
                    id = "batch-edit",
                    icon = Icons.Default.ViewWeek,
                    color = Purple,
                    title = "同周多时段批量调课",
                    detail = "修改或移除课程时可勾选同一门课的多个时段，一次批量调课、改教室或移除。"
                ),
                WhatsNewHighlight(
                    id = "exam-guards",
                    icon = Icons.Default.Shield,
                    color = Orange,
                    title = "教务考试稳定性修复",
                    detail = "补设学期 Cookie、3 秒同路径节流与限频退避，学校模板 HTTP 500 时保留已有缓存。"
                )
            ),
            changelogSections = listOf(
                WhatsNewChangelogSection(
                    id = "added",
                    category = "新增",
                    color = Blue,
                    items = listOf(
                        "升级 Material 3 Expressive 主题与全局动效（ExpressiveTabContent、波浪进度条、按压微缩）。",
                        "首页新增焦点课程卡，并在「设置 → 通用 → 首页卡片」支持 6 类卡片开关与拖拽排序。",
                        "校园页新增可拖拽排序的「常用」快捷卡片、关键词搜索与常用网站胶囊。",
                        "课表编辑支持同周多时段批量调课、改教室与移除。"
                    )
                ),
                WhatsNewChangelogSection(
                    id = "improved",
                    category = "优化",
                    color = Green,
                    items = listOf(
                        "翻新首页、校园页、日程待办看板、考试/成绩/学业计划、校历、电费、设置、图书馆与西工印迹等页面。",
                        "校历页「查看校历原图」入口始终可见，本地未缓存时提供刷新与浏览器打开兜底。",
                        "首页卡片设置采用紧凑两行布局，完整显示说明文字不截断。"
                    )
                ),
                WhatsNewChangelogSection(
                    id = "fixed",
                    category = "修复",
                    color = Orange,
                    items = listOf(
                        "教务课表、考试与学期成绩请求补设 semester.id Cookie，并增加同路径 3 秒节流与限频退避重试。",
                        "修复 9 列考试表解析并识别学校 examTable.ftl HTTP 500 模板异常，避免清空已有缓存。"
                    )
                )
            ),
            recentUpdatesTitle = "近期更新（1.2.1 – 1.2.0）",
            recentUpdateSections = listOf(
                WhatsNewChangelogSection(
                    id = "1.2.1-added",
                    category = "1.2.1 新增",
                    color = Blue,
                    items = listOf(
                        "每日日程时间轴与待办看板，支持日程写入系统日历与通知提醒/小组件。",
                        "超星学习通同步（作业、考试、任务点、分组任务与讨论）。"
                    )
                ),
                WhatsNewChangelogSection(
                    id = "1.2.0-added",
                    category = "1.2.0 新增",
                    color = Teal,
                    items = listOf(
                        "支持研究生登录及外校课表导入（280+ 高校与 AI 识别）。",
                        "上线通知公告、图书馆、西工印迹与空教室。"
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

    AppModalBottomSheet(
        onDismissRequest = onContinue,
        skipPartiallyExpanded = true,
        containerColor = MaterialTheme.colorScheme.surface
    ) { dismiss ->
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.88f)
                .testTag("whatsNewDialog")
        ) {
            ExpressiveTabContent(
                targetState = showFullChangelog,
                modifier = Modifier.fillMaxSize(),
                label = "whatsNewPage"
            ) { fullChangelog ->
                if (fullChangelog) {
                    WhatsNewFullChangelogContent(
                        release = release,
                        onBack = { showFullChangelog = false }
                    )
                } else {
                    WhatsNewOverviewContent(
                        release = release,
                        onShowChangelog = { showFullChangelog = true },
                        onOpenSupport = {
                            dismiss()
                            onOpenSupport()
                        },
                        onContinue = dismiss
                    )
                }
            }
        }
    }
}

@Composable
private fun whatsNewAdaptiveColor(base: Color): Color {
    val dark = isSystemInDarkTheme()
    val raw = when (base) {
        CampusSemanticColors.course(false) -> CampusSemanticColors.course(dark)
        CampusSemanticColors.warning(false) -> CampusSemanticColors.warning(dark)
        CampusSemanticColors.onlineStudy(false) -> CampusSemanticColors.onlineStudy(dark)
        CampusSemanticColors.exam(false) -> CampusSemanticColors.exam(dark)
        CampusSemanticColors.xgyj(false) -> CampusSemanticColors.xgyj(dark)
        CampusSemanticColors.success(false) -> CampusSemanticColors.success(dark)
        else -> base
    }
    return rememberHarmonizedSemantic(raw)
}

@Composable
private fun WhatsNewOverviewContent(
    release: WhatsNewRelease,
    onShowChangelog: () -> Unit,
    onOpenSupport: () -> Unit,
    onContinue: () -> Unit
) {
    val heartColor = rememberHarmonizedSemantic(CampusSemanticColors.supportHeart(isSystemInDarkTheme()))
    Column(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(24.dp))
            Text(
                text = release.title,
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(24.dp))

            ContentCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp)
                ) {
                    release.highlights.forEach { item ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            SemanticIconBadge(
                                icon = item.icon,
                                tint = whatsNewAdaptiveColor(item.color),
                                size = 40.dp,
                                iconSize = 22.dp,
                                cornerRadius = 12.dp,
                                harmonize = false,
                                modifier = Modifier.padding(top = 2.dp)
                            )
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
            }
            Spacer(Modifier.height(24.dp))
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                FilledTonalButton(
                    onClick = onShowChangelog,
                    shape = CircleShape,
                    modifier = Modifier.weight(1f).height(46.dp).testTag("whatsNewFullChangelog")
                ) {
                    Icon(Icons.Default.Description, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("完整日志", maxLines = 1)
                }

                FilledTonalButton(
                    onClick = onOpenSupport,
                    shape = CircleShape,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = heartColor.copy(alpha = if (isSystemInDarkTheme()) 0.20f else 0.13f),
                        contentColor = heartColor
                    ),
                    modifier = Modifier.weight(1f).height(46.dp).testTag("whatsNewSupport")
                ) {
                    Icon(Icons.Default.Favorite, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("赞助支持", maxLines = 1)
                }
            }

            Button(
                onClick = onContinue,
                shape = CircleShape,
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
            windowInsets = WindowInsets(0, 0, 0, 0),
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
    val categoryColor = whatsNewAdaptiveColor(entry.color)
    Text(
        text = buildAnnotatedString {
            withStyle(SpanStyle(color = categoryColor, fontWeight = FontWeight.SemiBold)) {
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
