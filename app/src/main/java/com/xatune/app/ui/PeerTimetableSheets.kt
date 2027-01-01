@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package com.xatune.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.EventAvailable
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.xatune.app.model.CommonFreeSlot
import com.xatune.app.model.CourseBlock
import com.xatune.app.model.GroupGridRun
import com.xatune.app.model.MultiTimetablePlanner
import com.xatune.app.model.PeerTimetable
import com.xatune.app.model.PeriodScheduleConfig
import com.xatune.app.model.Periods
import com.xatune.app.model.SchoolZone
import com.xatune.app.model.TableKind
import com.xatune.app.model.TimetableMemberID
import com.xatune.app.model.TimetableParticipant
import com.xatune.app.model.TimetableShareCodec
import com.xatune.app.model.courseBlocksFrom
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.format.DateTimeFormatter

private val FreeAccentGreen = Color(0xFF1F8F57)
private val PeerImportDateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("M/d")

/** 点击 weekBar 右侧胶囊或菜单「多人课表」弹出的成员选择与管理 Sheet */
@Composable
fun PeerSelectorSheet(
    week: Int,
    semesterName: String,
    kind: TableKind,
    unitCount: Int,
    showWeekend: Boolean,
    localSchoolName: String? = null,
    peers: List<PeerTimetable>,
    selectedParticipantIds: List<String>,
    participants: List<TimetableParticipant>,
    onToggleParticipant: (String) -> Unit,
    onEditPeer: (PeerTimetable) -> Unit,
    onDeletePeer: (PeerTimetable) -> Unit,
    onOpenShare: () -> Unit,
    onOpenScanner: (PeerTimetable?) -> Unit,
    onOpenManualCreate: () -> Unit,
    onOpenManualManage: (PeerTimetable) -> Unit,
    onOpenCommonFree: () -> Unit,
    onDismiss: () -> Unit
) {
    var pendingDeletePeer by remember { mutableStateOf<PeerTimetable?>(null) }

    val modeSummary = when (participants.size) {
        0, 1 -> {
            val only = participants.firstOrNull()
            if (only != null && !only.isSelf) "当前查看 ${only.name} 的课表" else "单人课表"
        }
        2 -> "双人同屏对比"
        else -> "多人查空课 · 已选 ${participants.size} 人"
    }

    val commonFreeCount = remember(participants, showWeekend, unitCount) {
        if (participants.size < 3) 0
        else {
            val periodCount = maxOf(
                participants.flatMap { it.blocks }.maxOfOrNull { it.end } ?: 0,
                unitCount.coerceIn(PeriodScheduleConfig.MIN_PERIOD_COUNT, PeriodScheduleConfig.MAX_PERIOD_COUNT)
            )
            MultiTimetablePlanner.commonFreeSlots(participants, if (showWeekend) 7 else 5, periodCount).size
        }
    }

    AppModalBottomSheet(onDismissRequest = onDismiss, skipPartiallyExpanded = false) { dismiss ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("多人课表", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    Text(modeSummary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(onClick = dismiss) { Text("完成") }
            }

            // 成员列表
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column {
                    MemberCheckRow(
                        name = "我",
                        subtitle = if (kind == TableKind.STUDENT) "我的课表" else "我的个人课表",
                        colorIndex = PeerPalette.SELF_COLOR_INDEX,
                        selected = TimetableMemberID.SELF_ID in selectedParticipantIds,
                        onClick = { onToggleParticipant(TimetableMemberID.SELF_ID) }
                    )

                    peers.forEach { peer ->
                        HorizontalDivider(
                            modifier = Modifier.padding(start = 42.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                        )
                        var menuOpen by remember(peer.id) { mutableStateOf(false) }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            MemberCheckRow(
                                name = peer.nickname,
                                subtitle = peerSubtitle(peer, localSchoolName),
                                colorIndex = peer.colorIndex,
                                selected = peer.id in selectedParticipantIds,
                                onClick = { onToggleParticipant(peer.id) },
                                modifier = Modifier.weight(1f)
                            )
                            Box {
                                IconButton(onClick = { menuOpen = true }) {
                                    Icon(
                                        Icons.Default.MoreHoriz,
                                        contentDescription = "更多操作",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                    if (peer.isManualPeer) {
                                        DropdownMenuItem(
                                            text = { Text("管理课程") },
                                            leadingIcon = { Icon(Icons.Default.CalendarMonth, null, Modifier.size(20.dp)) },
                                            onClick = { menuOpen = false; onDismiss(); onOpenManualManage(peer) }
                                        )
                                    }
                                    DropdownMenuItem(
                                        text = { Text("扫码更新课表") },
                                        leadingIcon = { Icon(Icons.Default.QrCodeScanner, null, Modifier.size(20.dp)) },
                                        onClick = { menuOpen = false; onDismiss(); onOpenScanner(peer) }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("备注与配色") },
                                        leadingIcon = { Icon(Icons.Default.Palette, null, Modifier.size(20.dp)) },
                                        onClick = { menuOpen = false; onEditPeer(peer) }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("移除课表", color = MaterialTheme.colorScheme.error) },
                                        leadingIcon = {
                                            Icon(Icons.Default.Delete, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.error)
                                        },
                                        onClick = { menuOpen = false; pendingDeletePeer = peer }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Text(
                text = if (peers.isEmpty()) {
                    "当前学期（$semesterName）还没有好友课表。扫描好友的二维码即可加入，按学期自动归档。"
                } else {
                    "勾选 1 人看单人课表，勾选 2 人进入双人同屏对比，勾选 3 人及以上自动切换多人查空课。"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp)
            )

            // 共同空课入口（≥ 3 人）
            if (participants.size >= 3) {
                Surface(
                    onClick = { onDismiss(); onOpenCommonFree() },
                    shape = RoundedCornerShape(16.dp),
                    color = FreeAccentGreen.copy(alpha = 0.12f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Default.EventAvailable, null, tint = FreeAccentGreen)
                        Text(
                            text = "查看第 $week 周共同空课",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium,
                            color = FreeAccentGreen,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = "$commonFreeCount 个时段",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // 添加与共享操作
            Text(
                text = "添加与共享",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column {
                    PeerActionRow(Icons.Default.QrCodeScanner, "扫一扫 / 相册导入好友课表") {
                        onDismiss(); onOpenScanner(null)
                    }
                    HorizontalDivider(
                        modifier = Modifier.padding(start = 52.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                    )
                    PeerActionRow(Icons.Default.PersonAdd, "手动添加外校课表") {
                        onDismiss(); onOpenManualCreate()
                    }
                    HorizontalDivider(
                        modifier = Modifier.padding(start = 52.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                    )
                    PeerActionRow(Icons.Default.QrCode2, "展示我的课表二维码") {
                        onDismiss(); onOpenShare()
                    }
                }
            }
            Text(
                text = "外校同学也可下载 XATune 使用单课表功能，直接通过二维码导入课表。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }
    }

    // 移除成员二次确认
    pendingDeletePeer?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDeletePeer = null },
            title = { Text("移除「${target.nickname}」的课表？") },
            text = {
                Text(
                    if (target.isManualPeer) "移除后该成员手动录入的所有课程将被删除，且无法恢复。"
                    else "移除后可随时重新扫码导入。"
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeletePeer(target)
                        pendingDeletePeer = null
                    }
                ) {
                    Text("确认移除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeletePeer = null }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun MemberCheckRow(
    name: String,
    subtitle: String,
    colorIndex: Int,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val dotColor = PeerPalette.color(colorIndex)
    Row(
        modifier = modifier
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(12.dp)
                .clip(CircleShape)
                .background(dotColor)
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(
            imageVector = if (selected) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
            contentDescription = if (selected) "已选中" else "未选中",
            tint = if (selected) dotColor else MaterialTheme.colorScheme.outline
        )
    }
}

@Composable
private fun PeerActionRow(icon: ImageVector, title: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
        Text(title, style = MaterialTheme.typography.bodyLarge)
    }
}

private fun peerSubtitle(peer: PeerTimetable, localSchoolName: String? = null): String {
    if (peer.isManualPeer) {
        val parts = buildList {
            add(peer.trimmedSchoolName.ifEmpty { "外校课表" })
            add("${peer.allCourseBlocks.size} 项课程")
            if (peer.effectiveWeekOffset != 0) {
                add(PeerTimetable.weekOffsetLabel(peer.effectiveWeekOffset))
            }
        }
        return parts.joinToString(" · ")
    }
    val date = Instant.ofEpochMilli(peer.importedAt).atZone(SchoolZone).format(PeerImportDateFormatter)
    val parts = buildList {
        val peerSchool = peer.trimmedSchoolName
        val normalizedLocal = localSchoolName.orEmpty().trim()
        if (peerSchool.isNotEmpty() && peerSchool != normalizedLocal) {
            add(peerSchool)
        }
        add(peer.contentSummaryLabel)
        if (peer.effectiveWeekOffset != 0) {
            add(PeerTimetable.weekOffsetLabel(peer.effectiveWeekOffset))
        }
        add("${date}导入")
    }
    return parts.joinToString(" · ")
}

/** 扫码/相册识别成功后的导入确认对话框 */
@Composable
fun PeerImportConfirmDialog(
    payload: TimetableShareCodec.Payload,
    activeSemesterId: String,
    activeSemesterName: String,
    hasMatchingLocalSemester: Boolean,
    localWeekOneMonday: String?,
    existingPeer: PeerTimetable?,
    replacingPeer: PeerTimetable?,
    suggestedColorIndex: Int,
    onDismiss: () -> Unit,
    onSave: (PeerTimetable, String?, Boolean) -> Unit
) {
    val isExternalSemester = remember(activeSemesterId, payload.semesterId, hasMatchingLocalSemester) {
        activeSemesterId.isNotEmpty() && payload.semesterId != activeSemesterId && !hasMatchingLocalSemester
    }
    val targetSemesterId = if (isExternalSemester) activeSemesterId else payload.semesterId
    val targetSemesterName = if (isExternalSemester) activeSemesterName else payload.semesterName
    val targetExisting = remember(replacingPeer, existingPeer, targetSemesterId) {
        if (replacingPeer != null && replacingPeer.semesterId == targetSemesterId) replacingPeer else existingPeer
    }
    val preferred = replacingPeer ?: existingPeer
    val autoAlignedOffset = remember(localWeekOneMonday, payload.weekOneMonday) {
        PeerTimetable.alignedWeekOffset(localWeekOneMonday, payload.weekOneMonday)
    }
    var nickname by remember(payload) { mutableStateOf(preferred?.nickname ?: payload.nickname) }
    var schoolName by remember(payload) { mutableStateOf(payload.schoolName ?: preferred?.trimmedSchoolName.orEmpty()) }
    var colorIndex by remember(payload) { mutableIntStateOf(preferred?.colorIndex ?: suggestedColorIndex) }
    var weekOffset by remember(payload, autoAlignedOffset) {
        mutableIntStateOf((autoAlignedOffset ?: preferred?.effectiveWeekOffset ?: 0).coerceIn(-6, 6))
    }
    var offsetMenuOpen by remember { mutableStateOf(false) }

    val isDifferentLocalSemester = activeSemesterId.isNotEmpty() && targetSemesterId != activeSemesterId
    val blockCount = remember(payload) { courseBlocksFrom(payload.courses).size }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        ApplyDialogTransition()
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(if (targetExisting == null) "导入好友课表" else "更新好友课表") },
                    navigationIcon = {
                        IconButton(onClick = onDismiss) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "取消") }
                    },
                    actions = {
                        TextButton(
                            onClick = {
                                val cleanName = nickname.trim().ifEmpty { payload.nickname }
                                val cleanSchool = schoolName.trim().ifEmpty { null }
                                val clampedOffset = weekOffset.coerceIn(-6, 6).takeIf { it != 0 }
                                val peer = PeerTimetable(
                                    id = payload.memberId,
                                    nickname = cleanName,
                                    semesterId = targetSemesterId,
                                    semesterName = targetSemesterName,
                                    mode = payload.mode,
                                    colorIndex = colorIndex,
                                    importedAt = System.currentTimeMillis(),
                                    courses = payload.courses,
                                    isManual = targetExisting?.isManual,
                                    schoolName = cleanSchool,
                                    weekOffset = clampedOffset,
                                    weekOneMonday = payload.weekOneMonday,
                                    periodSchedule = payload.periodSchedule
                                )
                                onSave(peer, targetExisting?.id, isDifferentLocalSemester)
                                onDismiss()
                            }
                        ) {
                            Text(if (targetExisting == null) "保存" else "更新")
                        }
                    }
                )
            }
        ) { padding ->
            Column(
                modifier = Modifier
                    .padding(padding)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                if (targetExisting != null) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.Sync, null, tint = MaterialTheme.colorScheme.primary)
                            Text("将更新「${targetExisting.nickname}」当前学期的课表。", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }

                if (isExternalSemester) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.Info, null, tint = MaterialTheme.colorScheme.primary)
                            Text(
                                "已归入当前学期「$activeSemesterName」，可直接同屏对比或查空课。",
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                } else if (isDifferentLocalSemester) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = Color(0xFFE6851F).copy(alpha = 0.14f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.Warning, null, tint = Color(0xFFE6851F))
                            Text(
                                "该课表属于「${payload.semesterName}」，保存后将按学期归档到对应学期。",
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                }

                Text("课表信息", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        val trimmedSchool = schoolName.trim()
                        if (trimmedSchool.isNotEmpty()) {
                            LabeledInfoRow("学校", trimmedSchool)
                        }
                        LabeledInfoRow("学期", payload.semesterName)
                        payload.weekOneMonday?.let { monday ->
                            LabeledInfoRow("第 1 周周一", monday)
                        }
                        payload.periodSchedule?.let { schedule ->
                            val first = schedule.slots.firstOrNull()
                            val last = schedule.slots.lastOrNull()
                            if (first != null && last != null) {
                                LabeledInfoRow("作息时间", "${schedule.periodCount} 节（${first.start}–${last.end}）")
                            }
                        }
                        LabeledInfoRow("内容", PeerTimetable.describeContent(payload.mode, payload.courses))
                        LabeledInfoRow("课时块", "$blockCount 项")
                    }
                }

                Text("本地备注与配色", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(
                    value = nickname,
                    onValueChange = { nickname = if (it.length > 20) it.take(20) else it },
                    label = { Text("昵称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (isExternalSemester || schoolName.trim().isNotEmpty()) {
                    OutlinedTextField(
                        value = schoolName,
                        onValueChange = { schoolName = if (it.length > 24) it.take(24) else it },
                        label = { Text("学校名称（选填）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                PeerColorPickerRow(colorIndex = colorIndex, onSelect = { colorIndex = it })

                if (isExternalSemester || payload.weekOneMonday != null || weekOffset != 0) {
                    Spacer(Modifier.height(4.dp))
                    Text("开学周次", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Box {
                        OutlinedButton(onClick = { offsetMenuOpen = true }, modifier = Modifier.fillMaxWidth()) {
                            Text("周次对齐：${PeerTimetable.weekOffsetLabel(weekOffset)}")
                        }
                        DropdownMenu(expanded = offsetMenuOpen, onDismissRequest = { offsetMenuOpen = false }) {
                            (-6..6).forEach { offset ->
                                DropdownMenuItem(
                                    text = { Text(PeerTimetable.weekOffsetLabel(offset)) },
                                    onClick = { offsetMenuOpen = false; weekOffset = offset }
                                )
                            }
                        }
                    }
                    val footerText = when {
                        payload.weekOneMonday != null && localWeekOneMonday != null && autoAlignedOffset != null ->
                            "已根据双方第 1 周周一（本机 $localWeekOneMonday / 对方 ${payload.weekOneMonday}）自动对齐，如有差异可手动微调。"
                        payload.weekOneMonday != null ->
                            "对方第 1 周周一为 ${payload.weekOneMonday}，与本机差距较大或无法自动计算，请按实际开学差手动调整。"
                        else ->
                            "该二维码未包含第 1 周周一日期（旧版生成），若双方开学时间不同可在此手动调整。"
                    }
                    Text(
                        text = footerText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

/** 编辑已有好友的本地备注名、颜色、学校与周次对齐 */
@Composable
fun PeerEditDialog(
    peer: PeerTimetable,
    onDismiss: () -> Unit,
    onSave: (nickname: String, colorIndex: Int, schoolName: String?, weekOffset: Int?) -> Unit
) {
    var nickname by remember(peer) { mutableStateOf(peer.nickname) }
    var schoolName by remember(peer) { mutableStateOf(peer.trimmedSchoolName) }
    var colorIndex by remember(peer) { mutableIntStateOf(peer.colorIndex) }
    var weekOffset by remember(peer) { mutableIntStateOf(peer.effectiveWeekOffset.coerceIn(-6, 6)) }
    var offsetMenuOpen by remember { mutableStateOf(false) }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        ApplyDialogTransition()
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text("编辑成员") },
                    navigationIcon = {
                        IconButton(onClick = onDismiss) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "取消") }
                    },
                    actions = {
                        TextButton(
                            onClick = {
                                val clean = nickname.trim().ifEmpty { peer.nickname }
                                onSave(
                                    clean,
                                    colorIndex,
                                    schoolName,
                                    weekOffset
                                )
                                onDismiss()
                            }
                        ) { Text("保存") }
                    }
                )
            }
        ) { padding ->
            Column(
                modifier = Modifier
                    .padding(padding)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                OutlinedTextField(
                    value = nickname,
                    onValueChange = { nickname = if (it.length > 20) it.take(20) else it },
                    label = { Text("昵称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = schoolName,
                    onValueChange = { schoolName = if (it.length > 24) it.take(24) else it },
                    label = { Text("学校名称（选填）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                PeerColorPickerRow(colorIndex = colorIndex, onSelect = { colorIndex = it })

                Spacer(Modifier.height(4.dp))
                Text("开学周次", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Box {
                    OutlinedButton(onClick = { offsetMenuOpen = true }, modifier = Modifier.fillMaxWidth()) {
                        Text("周次对齐：${PeerTimetable.weekOffsetLabel(weekOffset)}")
                    }
                    DropdownMenu(expanded = offsetMenuOpen, onDismissRequest = { offsetMenuOpen = false }) {
                        (-6..6).forEach { offset ->
                            DropdownMenuItem(
                                text = { Text(PeerTimetable.weekOffsetLabel(offset)) },
                                onClick = { offsetMenuOpen = false; weekOffset = offset }
                            )
                        }
                    }
                }
                val mondayHint = peer.weekOneMonday?.let { "对方第 1 周周一：$it。" }.orEmpty()
                Text(
                    text = "${mondayHint}查看本机教学周时，将自动按此偏移展示对方的对应周次课程。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/** 双人同屏对比：点击某时段弹出双方课程详情 */
@Composable
fun DualSlotDetailSheet(
    selection: DualSlotSelection,
    onDismiss: () -> Unit
) {
    AppModalBottomSheet(onDismissRequest = onDismiss, skipPartiallyExpanded = false) { dismiss ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "周${selection.weekdayLabel} ${selection.periodText}",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold
                )
                TextButton(onClick = dismiss) { Text("完成") }
            }

            DualParticipantDetailSection(selection.first, selection.firstBlocks)
            DualParticipantDetailSection(selection.second, selection.secondBlocks)
        }
    }
}

@Composable
private fun DualParticipantDetailSection(participant: TimetableParticipant, blocks: List<CourseBlock>) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(PeerPalette.color(participant.colorIndex))
            )
            Text(participant.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        }
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth()
        ) {
            if (blocks.isEmpty()) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Default.CheckCircle, null, tint = FreeAccentGreen, modifier = Modifier.size(18.dp))
                    Text("此时段无课", color = FreeAccentGreen, style = MaterialTheme.typography.bodyMedium)
                }
            } else {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    blocks.forEachIndexed { index, block ->
                        if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(block.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text(
                                "周${block.weekdayLabel} ${block.periodText} · ${block.weeksText}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (block.room.isNotEmpty() || block.teacher.isNotEmpty()) {
                                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                    if (block.room.isNotEmpty()) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Icon(Icons.Default.LocationOn, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                            Text(block.room, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                    if (block.teacher.isNotEmpty()) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Icon(Icons.Default.Person, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                            Text(block.teacher, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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

/** 多人查空课：点击网格块弹出空闲与有课明细 */
@Composable
fun GroupSlotDetailSheet(
    run: GroupGridRun,
    onDismiss: () -> Unit
) {
    AppModalBottomSheet(onDismissRequest = onDismiss, skipPartiallyExpanded = false) { dismiss ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "周${run.weekdayLabel} ${run.periodText}",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold
                )
                TextButton(onClick = dismiss) { Text("完成") }
            }

            if (run.freeParticipants.isNotEmpty()) {
                Text("此时空闲（${run.freeParticipants.size} 人）", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        run.freeParticipants.forEach { participant ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(PeerPalette.color(participant.colorIndex))
                                )
                                Text(participant.name, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                                Text("空闲", style = MaterialTheme.typography.labelMedium, color = FreeAccentGreen)
                            }
                        }
                    }
                }
            }

            if (run.busyEntries.isNotEmpty()) {
                Text("此时有课（${run.busyEntries.size} 人）", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        run.busyEntries.forEachIndexed { index, entry ->
                            if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Box(
                                        modifier = Modifier
                                            .size(10.dp)
                                            .clip(CircleShape)
                                            .background(PeerPalette.color(entry.participant.colorIndex))
                                    )
                                    Text(entry.participant.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                }
                                entry.blocks.forEach { block ->
                                    Column(Modifier.padding(start = 18.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(block.name, style = MaterialTheme.typography.bodyMedium)
                                        val details = listOf(block.periodText, block.room, block.teacher)
                                            .filter { it.isNotEmpty() }
                                            .joinToString(" · ")
                                        if (details.isNotEmpty()) {
                                            Text(details, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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

/** 本周共同空课汇总 Sheet（支持一键复制文本） */
@Composable
fun CommonFreeSlotsSheet(
    week: Int,
    semesterName: String,
    participants: List<TimetableParticipant>,
    slots: List<CommonFreeSlot>,
    periodSchedule: PeriodScheduleConfig = Periods.current,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var copied by remember { mutableStateOf(false) }

    val groupedByDay = remember(slots) {
        slots.groupBy { it.day }.entries.sortedBy { it.key }
    }

    AppModalBottomSheet(onDismissRequest = onDismiss, skipPartiallyExpanded = false) { _ ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("第 $week 周共同空课", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(
                        enabled = slots.isNotEmpty(),
                        onClick = {
                            val summary = MultiTimetablePlanner.formatCommonFreeSummary(
                                week = week,
                                semesterName = semesterName,
                                participantNames = participants.map { it.name },
                                slots = slots
                            )
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("共同空课", summary))
                            Toast.makeText(context, "已复制共同空课文本", Toast.LENGTH_SHORT).show()
                            copied = true
                            scope.launch {
                                delay(1600)
                                copied = false
                            }
                        }
                    ) {
                        Icon(if (copied) Icons.Default.Check else Icons.Default.ContentCopy, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (copied) "已复制" else "复制")
                    }
                    TextButton(onClick = onDismiss) { Text("完成") }
                }
            }

            // 参与成员胶囊
            Text("参与成员（${participants.size} 人）", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                participants.forEach { participant ->
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(PeerPalette.color(participant.colorIndex))
                        )
                        Text(participant.name, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium)
                    }
                }
            }

            if (groupedByDay.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("暂无全员共同空课", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
                        Text(
                            "第 $week 周内暂无所有成员同时无课的节次",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                groupedByDay.forEach { (_, daySlots) ->
                    val weekday = daySlots.first().weekdayLabel
                    Text("周$weekday", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            daySlots.forEachIndexed { idx, slot ->
                                if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(slot.periodText, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                                    val span = Periods.range(slot.startPeriod, slot.endPeriod, periodSchedule)
                                    if (span.isNotEmpty()) {
                                        Text(span, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
private fun LabeledInfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
    }
}
