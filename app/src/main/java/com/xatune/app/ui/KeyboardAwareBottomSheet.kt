package com.xatune.app.ui

import android.graphics.Color as AndroidColor
import android.os.Build
import android.view.WindowManager
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardHide
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowInsetsControllerCompat
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.window.WindowBottomSheet

@Composable
internal fun SyncSheetSystemBars(darkIcons: Boolean = !isSystemInDarkTheme()) {
    val view = LocalView.current
    DisposableEffect(view, darkIcons) {
        val window = (view.parent as? DialogWindowProvider)?.window
        if (window != null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                window.isNavigationBarContrastEnforced = false
            }
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                @Suppress("DEPRECATION")
                window.statusBarColor = AndroidColor.TRANSPARENT
                @Suppress("DEPRECATION")
                window.navigationBarColor = AndroidColor.TRANSPARENT
            }
            @Suppress("DEPRECATION")
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            val controller = WindowInsetsControllerCompat(window, view)
            if (controller.isAppearanceLightStatusBars != darkIcons) {
                controller.isAppearanceLightStatusBars = darkIcons
            }
            if (controller.isAppearanceLightNavigationBars != darkIcons) {
                controller.isAppearanceLightNavigationBars = darkIcons
            }
        }
        onDispose {}
    }
}

class KeyboardAwareBottomSheetScope(
    val imeVisible: Boolean,
    val hideKeyboard: () -> Unit,
    val dismiss: () -> Unit
)

@Composable
fun KeyboardAwareBottomSheet(
    title: String,
    onDismissRequest: () -> Unit,
    dismissEnabled: Boolean = true,
    skipPartiallyExpanded: Boolean = true,
    expandTrigger: Any? = null,
    sheetTestTag: String? = null,
    containerColor: Color = MiuixTheme.colorScheme.surface,
    headerActions: @Composable RowScope.(KeyboardAwareBottomSheetScope) -> Unit = {},
    footer: (@Composable ColumnScope.(KeyboardAwareBottomSheetScope) -> Unit)? = null,
    content: @Composable ColumnScope.(KeyboardAwareBottomSheetScope) -> Unit
) {
    var showSheet by remember { mutableStateOf(true) }
    var dismissed by remember { mutableStateOf(false) }
    val fireDismissOnce: () -> Unit = {
        if (!dismissed) {
            dismissed = true
            onDismissRequest()
        }
    }

    val focusManagerRef = remember { arrayOfNulls<androidx.compose.ui.focus.FocusManager>(1) }
    val keyboardRef = remember { arrayOfNulls<androidx.compose.ui.platform.SoftwareKeyboardController>(1) }
    val hideKeyboard: () -> Unit = {
        focusManagerRef[0]?.clearFocus(force = true)
        keyboardRef[0]?.hide()
    }

    val requestDismiss: () -> Unit = {
        if (dismissEnabled && !dismissed) {
            hideKeyboard()
            showSheet = false
        }
    }

    WindowBottomSheet(
        show = showSheet,
        backgroundColor = containerColor,
        cornerRadius = 28.dp,
        outsideMargin = DpSize(0.dp, 0.dp),
        insideMargin = DpSize(0.dp, 0.dp),
        defaultWindowInsetsPadding = false,
        allowDismiss = dismissEnabled,
        onDismissRequest = {
            if (dismissEnabled) {
                hideKeyboard()
                showSheet = false
            }
        },
        onDismissFinished = fireDismissOnce
    ) {
        SyncSheetSystemBars()

        val focusManager = LocalFocusManager.current
        val keyboardController = LocalSoftwareKeyboardController.current
        SideEffect {
            focusManagerRef[0] = focusManager
            keyboardRef[0] = keyboardController
        }
        val density = LocalDensity.current
        val imeVisible = WindowInsets.ime.getBottom(density) > 0

        val sheetScope = remember(imeVisible, hideKeyboard, requestDismiss) {
            KeyboardAwareBottomSheetScope(
                imeVisible = imeVisible,
                hideKeyboard = hideKeyboard,
                dismiss = requestDismiss
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (sheetTestTag != null) Modifier.testTag(sheetTestTag) else Modifier)
                .navigationBarsPadding()
                .imePadding()
                .pointerInput(Unit) {
                    detectTapGestures(onTap = { hideKeyboard() })
                }
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 12.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    style = MiuixTheme.textStyles.title3,
                    fontWeight = FontWeight.SemiBold,
                    color = MiuixTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                if (imeVisible) {
                    IconButton(
                        onClick = hideKeyboard,
                        modifier = Modifier.testTag("sheetHideKeyboard")
                    ) {
                        Icon(
                            Icons.Default.KeyboardHide,
                            contentDescription = "收起键盘",
                            tint = MiuixTheme.colorScheme.onSurface
                        )
                    }
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    headerActions(sheetScope)
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(top = 4.dp, bottom = if (footer == null) 24.dp else 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                content(sheetScope)
            }

            if (footer != null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .padding(top = 4.dp, bottom = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    footer(sheetScope)
                }
            }
        }
    }
}

@Composable
fun AppModalBottomSheet(
    onDismissRequest: () -> Unit,
    skipPartiallyExpanded: Boolean = false,
    dismissEnabled: Boolean = true,
    containerColor: Color = MiuixTheme.colorScheme.surface,
    content: @Composable ColumnScope.(dismiss: () -> Unit) -> Unit
) {
    var showSheet by remember { mutableStateOf(true) }
    var dismissed by remember { mutableStateOf(false) }
    val fireDismissOnce: () -> Unit = {
        if (!dismissed) {
            dismissed = true
            onDismissRequest()
        }
    }
    val requestDismiss: () -> Unit = {
        if (dismissEnabled && !dismissed) {
            showSheet = false
        }
    }
    WindowBottomSheet(
        show = showSheet,
        backgroundColor = containerColor,
        cornerRadius = 28.dp,
        outsideMargin = DpSize(0.dp, 0.dp),
        insideMargin = DpSize(0.dp, 0.dp),
        defaultWindowInsetsPadding = false,
        allowDismiss = dismissEnabled,
        onDismissRequest = {
            if (dismissEnabled) showSheet = false
        },
        onDismissFinished = fireDismissOnce
    ) {
        SyncSheetSystemBars()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
        ) {
            content(requestDismiss)
        }
    }
}
