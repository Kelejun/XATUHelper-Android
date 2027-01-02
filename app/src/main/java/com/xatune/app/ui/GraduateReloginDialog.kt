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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.xatune.app.data.GraduateLoginSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme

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

    KeyboardAwareBottomSheet(
        title = "会话续期",
        onDismissRequest = onDismiss,
        dismissEnabled = !busy,
        skipPartiallyExpanded = true,
        headerActions = { sheet ->
            AppTextActionButton(onClick = sheet.dismiss, enabled = !busy) {
                Text(
                    "取消",
                    color = if (!busy) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.disabledOnSurface
                )
            }
        },
        footer = { sheet ->
            AppPrimaryButton(
                onClick = {
                    sheet.hideKeyboard()
                    submit()
                },
                enabled = !busy && session != null && captcha.trim().isNotEmpty(),
                cornerRadius = 999.dp,
                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("graduateReloginSubmit")
            ) {
                if (busy) {
                    CircularProgressIndicator(
                        size = 20.dp,
                        strokeWidth = 2.dp,
                        colors = ProgressIndicatorDefaults.progressIndicatorColors(foregroundColor = MiuixTheme.colorScheme.onPrimary)
                    )
                } else {
                    Text("验证并继续", color = MiuixTheme.colorScheme.onPrimary)
                }
            }
            AppOutlinedButton(
                onClick = {
                    sheet.hideKeyboard()
                    onDismiss()
                    onLogout()
                },
                enabled = !busy,
                cornerRadius = 999.dp,
                borderColor = MiuixTheme.colorScheme.error.copy(alpha = 0.6f),
                contentColor = MiuixTheme.colorScheme.error,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("退出并重新登录", color = MiuixTheme.colorScheme.error)
            }
        }
    ) { sheet ->
        LaunchedEffect(Unit) {
            reloadCaptcha()
            runCatching { focusRequester.requestFocus() }
        }
        Text(
            "研究生系统登录已过期，请输入图片验证码继续同步课表和成绩，点击图片可刷新。",
            style = MiuixTheme.textStyles.footnote1,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
        )
        ContentCard(modifier = Modifier.fillMaxWidth(), cornerRadius = 16.dp) {
            Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                DetailInfoRow(label = "学号", value = studentId.ifBlank { "—" })
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(modifier = Modifier.weight(1f)) {
                AppTextField(
                    value = captcha,
                    onValueChange = { captcha = it },
                    label = "图形验证码",
                    leadingIcon = {
                        Icon(
                            Icons.Default.Security,
                            null,
                            tint = MiuixTheme.colorScheme.onSurfaceVariantSummary
                        )
                    },
                    singleLine = true,
                    enabled = !busy,
                    cornerRadius = 14.dp,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Ascii,
                        autoCorrectEnabled = false,
                        imeAction = ImeAction.Go
                    ),
                    keyboardActions = KeyboardActions(onGo = {
                        sheet.hideKeyboard()
                        submit()
                    }),
                    modifier = Modifier
                        .focusRequester(focusRequester)
                        .testTag("graduateReloginCaptcha")
                )
            }
            Box(
                modifier = Modifier
                    .size(width = 96.dp, height = 46.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MiuixTheme.colorScheme.surfaceContainerHighest)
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
                    loadingCaptcha -> CircularProgressIndicator(size = 18.dp, strokeWidth = 2.dp)
                    else -> Text(
                        if (captchaFailed) "点击重试" else "加载中",
                        style = MiuixTheme.textStyles.footnote2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                }
            }
        }
        if (!error.isNullOrBlank()) {
            ErrorCard(error)
        }
    }
}
