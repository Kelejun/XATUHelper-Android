package com.xatune.app.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.xatune.app.data.GraduateLoginSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GraduateReloginSheet(
    studentId: String,
    busy: Boolean,
    error: String?,
    onPrepareSession: suspend () -> GraduateLoginSession,
    onSubmit: suspend (captcha: String, session: GraduateLoginSession) -> Boolean,
    onDismiss: () -> Unit,
    onLogout: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val focusRequester = remember { FocusRequester() }
    var captcha by remember { mutableStateOf("") }
    var session by remember { mutableStateOf<GraduateLoginSession?>(null) }
    var loadingCaptcha by remember { mutableStateOf(false) }
    var captchaFailed by remember { mutableStateOf(false) }

    val captchaBitmap = remember(session?.captchaBytes) {
        session?.captchaBytes?.let { bytes ->
            runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }.getOrNull()
        }
    }

    suspend fun reloadCaptcha() {
        if (loadingCaptcha) return
        loadingCaptcha = true
        captchaFailed = false
        try {
            session = withContext(Dispatchers.IO) { onPrepareSession() }
        } catch (_: Throwable) {
            session = null
            captchaFailed = true
        } finally {
            loadingCaptcha = false
        }
    }

    fun submit() {
        val currentSession = session ?: return
        val code = captcha.trim()
        if (busy || code.isEmpty()) return
        scope.launch {
            val ok = onSubmit(code, currentSession)
            if (!ok) {
                captcha = ""
                reloadCaptcha()
            }
        }
    }

    LaunchedEffect(Unit) {
        reloadCaptcha()
        runCatching { focusRequester.requestFocus() }
    }

    ModalBottomSheet(onDismissRequest = { if (!busy) onDismiss() }) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .padding(horizontal = 24.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("会话续期", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                TextButton(onClick = onDismiss, enabled = !busy) { Text("取消") }
            }
            Text(
                "研究生系统登录已过期，请输入图片验证码继续同步课表和成绩，点击图片可刷新。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("学号", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(studentId.ifBlank { "—" }, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = captcha,
                    onValueChange = { captcha = it },
                    label = { Text("图形验证码") },
                    leadingIcon = { Icon(Icons.Default.Security, null) },
                    singleLine = true,
                    enabled = !busy,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Ascii,
                        autoCorrectEnabled = false,
                        imeAction = ImeAction.Go
                    ),
                    keyboardActions = KeyboardActions(onGo = { submit() }),
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(focusRequester)
                        .testTag("graduateReloginCaptcha")
                )
                Box(
                    modifier = Modifier
                        .size(width = 96.dp, height = 44.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                        .clickable(enabled = !loadingCaptcha && !busy) {
                            scope.launch { reloadCaptcha() }
                        }
                        .testTag("graduateReloginCaptchaImage"),
                    contentAlignment = Alignment.Center
                ) {
                    when {
                        captchaBitmap != null -> Image(
                            bitmap = captchaBitmap,
                            contentDescription = "刷新验证码",
                            contentScale = ContentScale.Fit,
                            filterQuality = FilterQuality.None,
                            modifier = Modifier.fillMaxSize().padding(4.dp)
                        )
                        loadingCaptcha -> CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        else -> Text(
                            if (captchaFailed) "点击重试" else "加载中",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            if (!error.isNullOrBlank()) {
                ErrorCard(error)
            }
            Button(
                onClick = ::submit,
                enabled = !busy && session != null && captcha.trim().isNotEmpty(),
                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("graduateReloginSubmit")
            ) {
                if (busy) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                } else {
                    Text("验证并继续")
                }
            }
            OutlinedButton(
                onClick = {
                    onDismiss()
                    onLogout()
                },
                enabled = !busy,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("退出并重新登录")
            }
        }
    }
}
