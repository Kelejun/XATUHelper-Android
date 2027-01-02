package com.xatune.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

@Composable
fun HelperTheme(
    darkTheme: Boolean? = null,
    content: @Composable () -> Unit
) {
    val controller = remember(darkTheme) {
        ThemeController(
            colorSchemeMode = when (darkTheme) {
                true -> ColorSchemeMode.Dark
                false -> ColorSchemeMode.Light
                null -> ColorSchemeMode.System
            }
        )
    }
    MiuixTheme(controller = controller, content = content)
}
