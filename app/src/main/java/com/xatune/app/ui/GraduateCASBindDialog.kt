package com.xatune.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun GraduateCASBindSheet(
    studentId: String,
    isBound: Boolean,
    onSubmit: suspend (password: String) -> String?,
    onUnbind: () -> Unit,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val focusRequester = remember { FocusRequester() }
    var password by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var submitting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun submit() {
        if (submitting || password.isEmpty()) return
        val input = password
        submitting = true
        error = null
        scope.launch {
            val resultError = onSubmit(input)
            if (resultError != null) {
                error = resultError
            }
            submitting = false
        }
    }

    KeyboardAwareBottomSheet(
        title = if (isBound) "统一身份认证" else "绑定统一身份认证",
        onDismissRequest = onDismiss,
        dismissEnabled = !submitting,
        sheetTestTag = "graduateCasBindSheet",
        headerActions = { sheet ->
            AppTextActionButton(onClick = sheet.dismiss, enabled = !submitting) {
                Text(
                    "取消",
                    color = if (!submitting) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.disabledOnSurface
                )
            }
        },
        footer = { sheet ->
            AppPrimaryButton(
                onClick = {
                    sheet.hideKeyboard()
                    submit()
                },
                enabled = !submitting && password.isNotEmpty(),
                cornerRadius = 999.dp,
                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("graduateCasSubmit")
            ) {
                if (submitting) {
                    CircularProgressIndicator(
                        size = 20.dp,
                        strokeWidth = 2.dp,
                        colors = ProgressIndicatorDefaults.progressIndicatorColors(foregroundColor = MiuixTheme.colorScheme.onPrimary)
                    )
                } else {
                    Text(if (isBound) "验证并更新" else "验证并绑定", color = MiuixTheme.colorScheme.onPrimary)
                }
            }
            if (isBound) {
                AppOutlinedButton(
                    onClick = {
                        sheet.hideKeyboard()
                        onUnbind()
                    },
                    enabled = !submitting,
                    borderColor = MiuixTheme.colorScheme.error.copy(alpha = 0.6f),
                    contentColor = MiuixTheme.colorScheme.error,
                    modifier = Modifier.fillMaxWidth().testTag("graduateCasUnbind")
                ) {
                    Text("解除绑定", color = MiuixTheme.colorScheme.error)
                }
            }
        }
    ) { sheet ->
        LaunchedEffect(Unit) {
            runCatching { focusRequester.requestFocus() }
        }
        Text(
            "电费、图书馆、请销假、校园网充值与一网通办使用统一身份认证，密码与研究生系统独立。",
            style = MiuixTheme.textStyles.footnote1,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
        )
        ContentCard(modifier = Modifier.fillMaxWidth(), cornerRadius = 16.dp) {
            Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                DetailInfoRow(label = "学号", value = studentId.ifBlank { "—" })
            }
        }
        AppTextField(
            value = password,
            onValueChange = { password = it },
            label = if (isBound) "输入新的统一身份认证密码" else "统一身份认证密码",
            cornerRadius = 14.dp,
            leadingIcon = {
                Icon(
                    Icons.Default.Lock,
                    null,
                    tint = MiuixTheme.colorScheme.onSurfaceVariantSummary
                )
            },
            trailingIcon = {
                IconButton(onClick = { passwordVisible = !passwordVisible }) {
                    Icon(
                        if (passwordVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                        contentDescription = if (passwordVisible) "隐藏密码" else "显示密码",
                        tint = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                }
            },
            visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
            singleLine = true,
            enabled = !submitting,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Password,
                autoCorrectEnabled = false,
                imeAction = ImeAction.Go
            ),
            keyboardActions = KeyboardActions(onGo = {
                sheet.hideKeyboard()
                submit()
            }),
            modifier = Modifier
                .focusRequester(focusRequester)
                .testTag("graduateCasPassword")
        )
        if (!error.isNullOrBlank()) {
            ErrorCard(error!!)
        }
    }
}
