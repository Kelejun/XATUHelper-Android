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
import androidx.compose.material.icons.filled.CalendarToday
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
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Surface
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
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
        val freeGreen = rememberHarmonizedSemantic(CampusSemanticColors.success(androidx.compose.foundation.isSystemInDarkTheme()))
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
                    Text("多人课表", style = MiuixTheme.textStyles.title4, fontWeight = FontWeight.SemiBold, color = MiuixTheme.colorScheme.onSurface)
                    Text(modeSummary, style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                }
                AppCloseIconButton(onClick = dismiss, contentDescription = "完成")
            }

            // 成员列表
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MiuixTheme.colorScheme.surfaceContainer,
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
                            color = MiuixTheme.colorScheme.dividerLine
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
                                        tint = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                    )
                                }
                                AppDropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                    if (peer.isManualPeer) {
                                        AppDropdownMenuItem(
                                            text = "管理课程",
                                            leadingIcon = { Icon(Icons.Default.CalendarMonth, null, Modifier.size(20.dp), tint = MiuixTheme.colorScheme.onSurface) },
                                            onClick = { menuOpen = false; dismiss(); onOpenManualManage(peer) }
                                        )
                                    }
                                    AppDropdownMenuItem(
                                        text = "扫码更新课表",
                                        leadingIcon = { Icon(Icons.Default.QrCodeScanner, null, Modifier.size(20.dp), tint = MiuixTheme.colorScheme.onSurface) },
                                        onClick = { menuOpen = false; dismiss(); onOpenScanner(peer) }
                                    )
                                    AppDropdownMenuItem(
                                        text = "备注与配色",
                                        leadingIcon = { Icon(Icons.Default.Palette, null, Modifier.size(20.dp), tint = MiuixTheme.colorScheme.onSurface) },
                                        onClick = { menuOpen = false; onEditPeer(peer) }
                                    )
                                    AppDropdownMenuItem(
                                        text = "移除课表",
                                        textColor = MiuixTheme.colorScheme.error,
                                        leadingIcon = {
                                            Icon(Icons.Default.Delete, null, Modifier.size(20.dp), tint = MiuixTheme.colorScheme.error)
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
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(horizontal = 4.dp)
            )

            // 共同空课入口（≥ 3 人）
            if (participants.size >= 3) {
                Surface(
                    onClick = { dismiss(); onOpenCommonFree() },
                    shape = RoundedCornerShape(16.dp),
                    color = freeGreen.copy(alpha = 0.14f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Default.EventAvailable, null, tint = freeGreen)
                        Text(
                            text = "查看第 $week 周共同空课",
                            style = MiuixTheme.textStyles.body1,
                            fontWeight = FontWeight.Medium,
                            color = freeGreen,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = "$commonFreeCount 个时段",
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                        )
                    }
                }
            }

            // 添加与共享操作
            Text(
                text = "添加与共享",
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MiuixTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column {
                    PeerActionRow(Icons.Default.QrCodeScanner, "扫一扫 / 相册导入好友课表") {
                        dismiss(); onOpenScanner(null)
                    }
                    HorizontalDivider(
                        modifier = Modifier.padding(start = 52.dp),
                        color = MiuixTheme.colorScheme.dividerLine
                    )
                    PeerActionRow(Icons.Default.PersonAdd, "手动添加外校课表") {
                        dismiss(); onOpenManualCreate()
                    }
                    HorizontalDivider(
                        modifier = Modifier.padding(start = 52.dp),
                        color = MiuixTheme.colorScheme.dividerLine
                    )
                    PeerActionRow(Icons.Default.QrCode2, "展示我的课表二维码") {
                        dismiss(); onOpenShare()
                    }
                }
            }
            Text(
                text = "外校同学也可下载 XATune 使用单课表功能，直接通过二维码导入课表。",
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }
    }

    // 移除成员二次确认
    pendingDeletePeer?.let { target ->
        AppAlertDialog(
            onDismissRequest = { pendingDeletePeer = null },
            title = "移除「${target.nickname}」的课表？",
            summary = if (target.isManualPeer) "移除后该成员手动录入的所有课程将被删除，且无法恢复。" else "移除后可随时重新扫码导入。",
            confirmText = "确认移除",
            confirmDestructive = true,
            onConfirm = {
                onDeletePeer(target)
                pendingDeletePeer = null
            },
            dismissText = "取消"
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
            Text(name, style = MiuixTheme.textStyles.body1, fontWeight = FontWeight.Medium, color = MiuixTheme.colorScheme.onSurface)
            Text(subtitle, style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
        Icon(
            imageVector = if (selected) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
            contentDescription = if (selected) "已选中" else "未选中",
            tint = if (selected) dotColor else MiuixTheme.colorScheme.outline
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
        Icon(icon, null, tint = MiuixTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
        Text(title, style = MiuixTheme.textStyles.body1, color = MiuixTheme.colorScheme.onSurface)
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

    KeyboardAwareBottomSheet(
        title = if (targetExisting == null) "导入好友课表" else "更新好友课表",
        onDismissRequest = onDismiss,
        skipPartiallyExpanded = true,
        headerActions = { sheet ->
            AppCloseIconButton(onClick = sheet.dismiss, contentDescription = "取消")
            AppConfirmIconButton(
                contentDescription = if (targetExisting == null) "保存" else "更新",
                onClick = {
                    sheet.hideKeyboard()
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
                    sheet.dismiss()
                }
            )
        }
    ) { _ ->
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
                if (targetExisting != null) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MiuixTheme.colorScheme.tertiaryContainer.copy(alpha = 0.65f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.Sync, null, tint = MiuixTheme.colorScheme.primary)
                            Text("将更新「${targetExisting.nickname}」当前学期的课表。", style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.onTertiaryContainer)
                        }
                    }
                }

                if (isExternalSemester) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MiuixTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.Info, null, tint = MiuixTheme.colorScheme.primary)
                            Text(
                                "已归入当前学期「$activeSemesterName」，可直接同屏对比或查空课。",
                                style = MiuixTheme.textStyles.body2,
                                color = MiuixTheme.colorScheme.onTertiaryContainer
                            )
                        }
                    }
                } else if (isDifferentLocalSemester) {
                    val warnTint = rememberHarmonizedSemantic(CampusSemanticColors.warning(androidx.compose.foundation.isSystemInDarkTheme()))
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = warnTint.copy(alpha = 0.14f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.Warning, null, tint = warnTint)
                            Text(
                                "该课表属于「${payload.semesterName}」，保存后将按学期归档到对应学期。",
                                style = MiuixTheme.textStyles.body2,
                                color = MiuixTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                Text("课表信息", style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MiuixTheme.colorScheme.surfaceContainer,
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

                Text("本地备注与配色", style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                AppTextField(
                    value = nickname,
                    onValueChange = { nickname = if (it.length > 20) it.take(20) else it },
                    label = "昵称",
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (isExternalSemester || schoolName.trim().isNotEmpty()) {
                    AppTextField(
                        value = schoolName,
                        onValueChange = { schoolName = if (it.length > 24) it.take(24) else it },
                        label = "学校名称（选填）",
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                PeerColorPickerRow(colorIndex = colorIndex, onSelect = { colorIndex = it })

                if (isExternalSemester || payload.weekOneMonday != null || weekOffset != 0) {
                    Spacer(Modifier.height(4.dp))
                    Text("开学周次", style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    Box {
                        AppOutlinedButton(onClick = { offsetMenuOpen = true }, modifier = Modifier.fillMaxWidth()) {
                            Text("周次对齐：${PeerTimetable.weekOffsetLabel(weekOffset)}", color = MiuixTheme.colorScheme.onSurface)
                        }
                        AppDropdownMenu(expanded = offsetMenuOpen, onDismissRequest = { offsetMenuOpen = false }) {
                            (-6..6).forEach { offset ->
                                AppDropdownMenuItem(
                                    text = PeerTimetable.weekOffsetLabel(offset),
                                    selected = offset == weekOffset,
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
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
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

    KeyboardAwareBottomSheet(
        title = "编辑成员",
        onDismissRequest = onDismiss,
        skipPartiallyExpanded = true,
        headerActions = { sheet ->
            AppCloseIconButton(onClick = sheet.dismiss, contentDescription = "取消")
            AppConfirmIconButton(
                contentDescription = "保存",
                onClick = {
                    sheet.hideKeyboard()
                    val clean = nickname.trim().ifEmpty { peer.nickname }
                    onSave(
                        clean,
                        colorIndex,
                        schoolName,
                        weekOffset
                    )
                    sheet.dismiss()
                }
            )
        }
    ) { _ ->
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            ContentCard(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    CardHeader(
                        title = "成员信息",
                        icon = Icons.Default.Person,
                        tint = MiuixTheme.colorScheme.primary
                    )
                    AppTextField(
                        value = nickname,
                        onValueChange = { nickname = if (it.length > 20) it.take(20) else it },
                        label = "昵称",
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    AppTextField(
                        value = schoolName,
                        onValueChange = { schoolName = if (it.length > 24) it.take(24) else it },
                        label = "学校名称（选填）",
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    PeerColorPickerRow(colorIndex = colorIndex, onSelect = { colorIndex = it })
                }
            }

            ContentCard(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    CardHeader(
                        title = "开学周次",
                        icon = Icons.Default.CalendarToday,
                        tint = MiuixTheme.colorScheme.primary
                    )
                    Box {
                        AppOutlinedButton(onClick = { offsetMenuOpen = true }, modifier = Modifier.fillMaxWidth()) {
                            Text("周次对齐：${PeerTimetable.weekOffsetLabel(weekOffset)}", color = MiuixTheme.colorScheme.onSurface)
                        }
                        AppDropdownMenu(expanded = offsetMenuOpen, onDismissRequest = { offsetMenuOpen = false }) {
                            (-6..6).forEach { offset ->
                                AppDropdownMenuItem(
                                    text = PeerTimetable.weekOffsetLabel(offset),
                                    selected = offset == weekOffset,
                                    onClick = { offsetMenuOpen = false; weekOffset = offset }
                                )
                            }
                        }
                    }
                    val mondayHint = peer.weekOneMonday?.let { "对方第 1 周周一：$it。" }.orEmpty()
                    Text(
                        text = "${mondayHint}查看本机教学周时，将自动按此偏移展示对方的对应周次课程。",
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                }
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
        val freeGreen = rememberHarmonizedSemantic(CampusSemanticColors.success(androidx.compose.foundation.isSystemInDarkTheme()))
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
                    style = MiuixTheme.textStyles.title4,
                    fontWeight = FontWeight.SemiBold,
                    color = MiuixTheme.colorScheme.onSurface
                )
                AppCloseIconButton(onClick = dismiss, contentDescription = "完成")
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
            Text(participant.name, style = MiuixTheme.textStyles.subtitle, fontWeight = FontWeight.SemiBold, color = MiuixTheme.colorScheme.onSurface)
        }
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MiuixTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth()
        ) {
            if (blocks.isEmpty()) {
                val freeGreen = rememberHarmonizedSemantic(CampusSemanticColors.success(androidx.compose.foundation.isSystemInDarkTheme()))
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Default.CheckCircle, null, tint = freeGreen, modifier = Modifier.size(18.dp))
                    Text("此时段无课", color = freeGreen, style = MiuixTheme.textStyles.body2)
                }
            } else {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    blocks.forEachIndexed { index, block ->
                        if (index > 0) HorizontalDivider(color = MiuixTheme.colorScheme.dividerLine)
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(block.name, style = MiuixTheme.textStyles.headline1, fontWeight = FontWeight.SemiBold, color = MiuixTheme.colorScheme.onSurface)
                            Text(
                                "周${block.weekdayLabel} ${block.periodText} · ${block.weeksText}",
                                style = MiuixTheme.textStyles.footnote1,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                            )
                            if (block.room.isNotEmpty() || block.teacher.isNotEmpty()) {
                                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                    if (block.room.isNotEmpty()) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Icon(Icons.Default.LocationOn, null, Modifier.size(14.dp), tint = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                                            Text(block.room, style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                                        }
                                    }
                                    if (block.teacher.isNotEmpty()) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Icon(Icons.Default.Person, null, Modifier.size(14.dp), tint = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                                            Text(block.teacher, style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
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
        val freeGreen = rememberHarmonizedSemantic(CampusSemanticColors.success(androidx.compose.foundation.isSystemInDarkTheme()))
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
                    style = MiuixTheme.textStyles.title4,
                    fontWeight = FontWeight.SemiBold,
                    color = MiuixTheme.colorScheme.onSurface
                )
                AppCloseIconButton(onClick = dismiss, contentDescription = "完成")
            }

            if (run.freeParticipants.isNotEmpty()) {
                val freeGreen = rememberHarmonizedSemantic(CampusSemanticColors.success(androidx.compose.foundation.isSystemInDarkTheme()))
                Text("此时空闲（${run.freeParticipants.size} 人）", style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MiuixTheme.colorScheme.surfaceContainer,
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
                                Text(participant.name, modifier = Modifier.weight(1f), style = MiuixTheme.textStyles.body1, color = MiuixTheme.colorScheme.onSurface)
                                Text("空闲", style = MiuixTheme.textStyles.footnote1, color = freeGreen)
                            }
                        }
                    }
                }
            }

            if (run.busyEntries.isNotEmpty()) {
                Text("此时有课（${run.busyEntries.size} 人）", style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MiuixTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        run.busyEntries.forEachIndexed { index, entry ->
                            if (index > 0) HorizontalDivider(color = MiuixTheme.colorScheme.dividerLine)
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Box(
                                        modifier = Modifier
                                            .size(10.dp)
                                            .clip(CircleShape)
                                            .background(PeerPalette.color(entry.participant.colorIndex))
                                    )
                                    Text(entry.participant.name, style = MiuixTheme.textStyles.subtitle, fontWeight = FontWeight.SemiBold, color = MiuixTheme.colorScheme.onSurface)
                                }
                                entry.blocks.forEach { block ->
                                    Column(Modifier.padding(start = 18.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(block.name, style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.onSurface)
                                        val details = listOf(block.periodText, block.room, block.teacher)
                                            .filter { it.isNotEmpty() }
                                            .joinToString(" · ")
                                        if (details.isNotEmpty()) {
                                            Text(details, style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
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
                Text("第 $week 周共同空课", style = MiuixTheme.textStyles.title4, fontWeight = FontWeight.SemiBold, color = MiuixTheme.colorScheme.onSurface)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    AppTextActionButton(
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
                        val copyTint = if (slots.isNotEmpty()) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.disabledOnSurface
                        Icon(if (copied) Icons.Default.Check else Icons.Default.ContentCopy, null, Modifier.size(16.dp), tint = copyTint)
                        Spacer(Modifier.width(4.dp))
                        Text(if (copied) "已复制" else "复制")
                    }
                    AppCloseIconButton(onClick = dismiss, contentDescription = "完成")
                }
            }

            // 参与成员胶囊
            Text("参与成员（${participants.size} 人）", style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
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
                            .background(MiuixTheme.colorScheme.surfaceContainerHighest)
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
                        Text(participant.name, style = MiuixTheme.textStyles.footnote1, fontWeight = FontWeight.Medium, color = MiuixTheme.colorScheme.onSurface)
                    }
                }
            }

            if (groupedByDay.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MiuixTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("暂无全员共同空课", style = MiuixTheme.textStyles.headline1, fontWeight = FontWeight.Medium, color = MiuixTheme.colorScheme.onSurface)
                        Text(
                            "第 $week 周内暂无所有成员同时无课的节次",
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                        )
                    }
                }
            } else {
                groupedByDay.forEach { (_, daySlots) ->
                    val weekday = daySlots.first().weekdayLabel
                    Text("周$weekday", style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MiuixTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            daySlots.forEachIndexed { idx, slot ->
                                if (idx > 0) HorizontalDivider(color = MiuixTheme.colorScheme.dividerLine)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(slot.periodText, style = MiuixTheme.textStyles.body1, fontWeight = FontWeight.Medium, color = MiuixTheme.colorScheme.onSurface)
                                    val span = Periods.range(slot.startPeriod, slot.endPeriod, periodSchedule)
                                    if (span.isNotEmpty()) {
                                        Text(span, style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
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
        Text(label, style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        Text(value, style = MiuixTheme.textStyles.body2, fontWeight = FontWeight.Medium, color = MiuixTheme.colorScheme.onSurface)
    }
}
