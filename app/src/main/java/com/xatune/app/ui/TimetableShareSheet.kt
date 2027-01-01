@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package com.xatune.app.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.xatune.app.model.Course
import com.xatune.app.model.PeriodScheduleConfig
import com.xatune.app.model.TimetableShareCodec
import com.xatune.app.platform.SaveRewardQrResult
import com.xatune.app.platform.TimetableQRCodeService
import kotlinx.coroutines.launch

@Composable
fun TimetableShareDialog(
    memberId: String,
    initialNickname: String,
    semesterId: String,
    semesterName: String,
    courses: List<Course>,
    weekOneMonday: String? = null,
    schoolName: String? = null,
    periodSchedule: PeriodScheduleConfig? = null,
    onNicknameChange: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var nickname by remember { mutableStateOf(initialNickname) }
    var includeCourseName by remember { mutableStateOf(true) }
    var includeRoom by remember { mutableStateOf(true) }
    var includeTeacher by remember { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }

    // 临时提亮屏幕以便好友扫码，关闭后自动恢复
    DisposableEffect(context) {
        val window = context.findActivity()?.window
        val previous = window?.attributes?.screenBrightness ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        if (window != null && (previous < 0f || previous < 0.72f)) {
            val lp = window.attributes
            lp.screenBrightness = 0.82f
            window.attributes = lp
        }
        onDispose {
            onNicknameChange(nickname)
            if (window != null) {
                val lp = window.attributes
                lp.screenBrightness = previous
                window.attributes = lp
            }
        }
    }

    val options = TimetableShareCodec.ShareContentOptions(
        includeCourseName = includeCourseName,
        includeRoom = includeRoom,
        includeTeacher = includeTeacher
    )

    val encodedResult = remember(memberId, nickname, semesterId, semesterName, courses, weekOneMonday, schoolName, periodSchedule, options) {
        runCatching {
            TimetableShareCodec.encode(
                memberId = memberId,
                nickname = nickname.trim().ifEmpty { "同学" },
                semesterId = semesterId,
                semesterName = semesterName,
                courses = courses,
                options = options,
                excludeHiddenCourses = true,
                weekOneMonday = weekOneMonday,
                schoolName = schoolName,
                periodSchedule = periodSchedule
            )
        }
    }

    val qrBitmap: Bitmap? = remember(encodedResult) {
        encodedResult.getOrNull()?.let { TimetableQRCodeService.generateQrBitmap(it.text, 840) }
    }

    fun renderCard(): Bitmap? {
        val qr = qrBitmap ?: return null
        return TimetableQRCodeService.renderShareCard(qr, nickname, semesterName, options.summaryLabel)
    }

    fun saveCardToGallery() {
        val card = renderCard() ?: return
        saving = true
        scope.launch {
            try {
                when (TimetableQRCodeService.saveQrCardToGallery(context, card)) {
                    SaveRewardQrResult.SAVED -> Toast.makeText(context, "课表二维码已保存到相册", Toast.LENGTH_SHORT).show()
                    SaveRewardQrResult.NEEDS_PERMISSION -> Toast.makeText(context, "需要存储权限才能保存到相册", Toast.LENGTH_SHORT).show()
                    SaveRewardQrResult.FAILED -> Toast.makeText(context, "保存失败，请重试", Toast.LENGTH_SHORT).show()
                }
            } finally {
                if (!card.isRecycled) card.recycle()
                saving = false
            }
        }
    }

    val legacyStoragePermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) saveCardToGallery()
        else Toast.makeText(context, "未获得存储权限，无法保存到相册", Toast.LENGTH_SHORT).show()
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        ApplyDialogTransition()
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text("分享我的课表") },
                    navigationIcon = {
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
                        }
                    },
                    actions = {
                        TextButton(onClick = onDismiss) { Text("完成") }
                    }
                )
            }
        ) { padding ->
            Column(
                modifier = Modifier
                    .padding(padding)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // 二维码卡片区
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            val displayName = nickname.trim()
                            Text(
                                text = if (displayName.isEmpty()) "我的课表" else "${displayName}的课表",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "$semesterName · ${options.summaryLabel}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        val encoded = encodedResult.getOrNull()
                        if (encoded != null && qrBitmap != null) {
                            Box(
                                modifier = Modifier
                                    .widthIn(max = 268.dp)
                                    .fillMaxWidth()
                                    .aspectRatio(1f)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(Color.White)
                                    .padding(12.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Image(
                                    bitmap = qrBitmap.asImageBitmap(),
                                    contentDescription = "我的课表二维码",
                                    filterQuality = FilterQuality.None,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }

                            if (encoded.isDenseForQR && !options.isBusyOnly) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        Icons.Default.Info,
                                        null,
                                        tint = Color(0xFFE6851F),
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = "当前二维码较密集，可关闭部分共享项提高扫码速度",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color(0xFFE6851F)
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Button(
                                    onClick = {
                                        val card = renderCard() ?: return@Button
                                        val previewName = nickname.trim()
                                        val title = if (previewName.isEmpty()) "我的课表二维码" else "${previewName}的课表二维码"
                                        scope.launch {
                                            try {
                                                val ok = TimetableQRCodeService.shareQrCard(context, card, title)
                                                if (!ok) Toast.makeText(context, "无法打开系统分享", Toast.LENGTH_SHORT).show()
                                            } finally {
                                                if (!card.isRecycled) card.recycle()
                                            }
                                        }
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Default.Share, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("分享图片")
                                }

                                OutlinedButton(
                                    enabled = !saving,
                                    onClick = {
                                        if (com.xatune.app.platform.SupportActions.needsLegacyStoragePermission(context)) {
                                            legacyStoragePermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                                        } else {
                                            saveCardToGallery()
                                        }
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Default.Download, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (saving) "保存中…" else "存到相册")
                                }
                            }

                            Text(
                                text = "对方需更新至 App 1.2.0 或以上才能扫码导入此课表",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                        } else {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 32.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    Icons.Default.QrCode2,
                                    null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(44.dp)
                                )
                                Text(
                                    text = encodedResult.exceptionOrNull()?.message ?: "暂无可分享的课程",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }

                // 显示昵称
                OutlinedTextField(
                    value = nickname,
                    onValueChange = { next ->
                        nickname = if (next.length > 20) next.take(20) else next
                        onNicknameChange(nickname)
                    },
                    label = { Text("显示昵称") },
                    placeholder = { Text("对方看到的称呼") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                // 共享内容开关
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "共享内容",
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
                            ShareOptionSwitchRow("课程名称", includeCourseName) { includeCourseName = it }
                            HorizontalDivider(
                                modifier = Modifier.padding(start = 16.dp),
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                            )
                            ShareOptionSwitchRow("教室地点", includeRoom) { includeRoom = it }
                            HorizontalDivider(
                                modifier = Modifier.padding(start = 16.dp),
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                            )
                            ShareOptionSwitchRow("任课教师", includeTeacher) { includeTeacher = it }
                        }
                    }
                    Text(
                        text = if (options.isBusyOnly) "已关闭全部详情，对方仅可见有课与空闲时段。" else "关闭全部选项时仅共享有课与空闲时段。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }

                // 隐私保护提示
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            Icons.Default.Lock,
                            null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 2.dp).size(18.dp)
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "隐私保护提示",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "二维码在本机离线生成，不经过服务器，不包含学号、密码或教务凭据。请仅将课表二维码分享给信任的朋友，避免在公开场合发布含教室信息的完整课表。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

@Composable
private fun ShareOptionSwitchRow(title: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
