package com.xatune.app.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.Delete
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.xatune.app.data.ReceivedAnnouncement
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
internal fun AnnouncementNotification(model: AnnouncementViewModel) {
    val pending by model.pending.collectAsStateWithLifecycle()
    val notice = pending.firstOrNull() ?: return
    key(notice.id) { AnnouncementDetail(notice, null, model) { model.dismiss(notice.id) } }
}

private fun announcementDate(time: Long): String = Instant.ofEpochMilli(time).atZone(ZoneId.of("Asia/Shanghai")).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))

@Composable
internal fun AnnouncementDetail(announcement: Announcement, receivedAt: Long?, model: AnnouncementViewModel, onConfirm: () -> Unit) {
    AppModalBottomSheet(onDismissRequest = onConfirm, skipPartiallyExpanded = true) { dismiss ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.88f)
                .testTag("announcementDetail")
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                ContentCard(
                    modifier = Modifier.fillMaxWidth(),
                    tint = MiuixTheme.colorScheme.primary
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            SemanticIconBadge(
                                icon = Icons.Default.Campaign,
                                tint = MiuixTheme.colorScheme.primary,
                                size = 42.dp,
                                iconSize = 22.dp,
                                cornerRadius = 12.dp
                            )
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    announcement.title,
                                    style = MiuixTheme.textStyles.title4,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MiuixTheme.colorScheme.onSurface
                                )
                                val dateMeta = buildString {
                                    append("发布于 ")
                                    append(announcementDate(announcement.publishedAt))
                                    receivedAt?.let {
                                        append(" · 接收于 ")
                                        append(announcementDate(it))
                                    }
                                }
                                Text(
                                    dateMeta,
                                    style = MiuixTheme.textStyles.footnote1,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                )
                            }
                        }
                    }
                }
                announcement.imageUrl?.let { url ->
                    ContentCard(modifier = Modifier.fillMaxWidth()) {
                        AnnouncementCover(url, model)
                    }
                }
                ContentCard(modifier = Modifier.fillMaxWidth()) {
                    Box(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                        AnnouncementMarkdown(announcement.body)
                    }
                }
                Spacer(Modifier.height(4.dp))
            }
            AppPrimaryButton(
                onClick = dismiss,
                cornerRadius = 24.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 16.dp)
                    .height(48.dp)
                    .testTag("announcementConfirm")
            ) {
                Text("确认", color = MiuixTheme.colorScheme.onPrimary, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun AnnouncementCover(url: String, model: AnnouncementViewModel) {
    val revision by model.imageRevision.collectAsStateWithLifecycle()
    val bitmap by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, url, revision) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val file = model.cachedImage(url) ?: return@withContext null
                val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.path, options)
                var sample = 1
                while (maxOf(options.outWidth, options.outHeight) / sample > 2048) sample *= 2
                BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
            }.getOrNull()
        }
    }
    bitmap?.let {
        Image(
            it,
            "公告封面",
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)),
            contentScale = ContentScale.FillWidth
        )
    }
}

@Composable
internal fun AnnouncementHistoryScreen(model: AnnouncementViewModel, onBack: () -> Unit, onOpen: (ReceivedAnnouncement) -> Unit) {
    val records by model.history.collectAsStateWithLifecycle()
    var confirmClear by remember { mutableStateOf(false) }
    val scrollBehavior = MiuixScrollBehavior()
    Scaffold(
        topBar = {
            TopAppBar(
                title = "历史公告",
                navigationIcon = { AppBackIconButton(onClick = onBack) },
                scrollBehavior = scrollBehavior
            )
        }
    ) { padding ->
        ResponsiveWidthBox(modifier = Modifier.fillMaxSize().padding(padding)) {
            LazyColumn(
                Modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection).testTag("announcementHistory"),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (records.isEmpty()) {
                    item {
                        EmptyState(
                            title = "暂无历史公告",
                            detail = "接收过的系统公告会保存在这里，方便随时回看。",
                            icon = Icons.Default.Campaign,
                            tint = MiuixTheme.colorScheme.primary
                        )
                    }
                } else {
                    item {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            cornerRadius = 16.dp,
                            insideMargin = PaddingValues(0.dp)
                        ) {
                            records.forEachIndexed { index, record ->
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .testTag("announcementHistoryRow:" + record.announcement.id)
                                        .clickable { onOpen(record) }
                                        .padding(horizontal = 16.dp, vertical = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    SemanticIconBadge(
                                        icon = Icons.Default.Campaign,
                                        tint = MiuixTheme.colorScheme.primary,
                                        size = 36.dp,
                                        iconSize = 20.dp,
                                        cornerRadius = 10.dp
                                    )
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Text(
                                            record.announcement.title,
                                            style = MiuixTheme.textStyles.headline1,
                                            fontWeight = FontWeight.Medium,
                                            color = MiuixTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            "接收于 " + announcementDate(record.receivedAt),
                                            style = MiuixTheme.textStyles.footnote1,
                                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                        )
                                    }
                                    IconButton(onClick = { model.delete(record) }) {
                                        Icon(Icons.Default.Delete, "删除公告", tint = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                                    }
                                }
                                if (index < records.lastIndex) {
                                    HorizontalDivider(
                                        modifier = Modifier.padding(horizontal = 16.dp),
                                        thickness = 0.5.dp,
                                        color = MiuixTheme.colorScheme.dividerLine
                                    )
                                }
                            }
                        }
                    }
                    item {
                        Spacer(Modifier.height(6.dp))
                        Button(
                            onClick = { confirmClear = true },
                            cornerRadius = 24.dp,
                            colors = ButtonDefaults.buttonColors(
                                color = MiuixTheme.colorScheme.errorContainer,
                                contentColor = MiuixTheme.colorScheme.error
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("清除本地所有公告", color = MiuixTheme.colorScheme.error, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
        }
    }
    if (confirmClear) {
        AppAlertDialog(
            onDismissRequest = { confirmClear = false },
            title = "清空公告记录？",
            summary = "将清除本机的 ${records.size} 条公告记录及其已保存封面。",
            confirmText = "清除",
            confirmDestructive = true,
            onConfirm = { confirmClear = false; model.clearHistory() },
            dismissText = "暂不清除",
            onDismissButton = { confirmClear = false }
        )
    }
}
