package com.xatune.app.ui

import android.os.Build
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
    val supportsMonet = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val controller = remember(darkTheme, supportsMonet) {
        ThemeController(
            colorSchemeMode = when (darkTheme) {
                true -> if (supportsMonet) ColorSchemeMode.MonetDark else ColorSchemeMode.Dark
                false -> if (supportsMonet) ColorSchemeMode.MonetLight else ColorSchemeMode.Light
                null -> if (supportsMonet) ColorSchemeMode.MonetSystem else ColorSchemeMode.System
            }
        )
    }
    MiuixTheme(controller = controller, content = content)
}
