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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardHide
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.launch

private val AppSheetShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)

@Composable
internal fun SyncSheetSystemBars(darkIcons: Boolean = !isSystemInDarkTheme()) {
    val view = LocalView.current
    DisposableEffect(view, darkIcons) {
        val window = (view.parent as? DialogWindowProvider)?.window
        if (window != null) {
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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun KeyboardAwareBottomSheet(
    title: String,
    onDismissRequest: () -> Unit,
    dismissEnabled: Boolean = true,
    skipPartiallyExpanded: Boolean = true,
    expandTrigger: Any? = null,
    sheetTestTag: String? = null,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    headerActions: @Composable RowScope.(KeyboardAwareBottomSheetScope) -> Unit = {},
    footer: (@Composable ColumnScope.(KeyboardAwareBottomSheetScope) -> Unit)? = null,
    content: @Composable ColumnScope.(KeyboardAwareBottomSheetScope) -> Unit
) {
    val scope = rememberCoroutineScope()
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

    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = skipPartiallyExpanded,
        confirmValueChange = { target -> dismissEnabled || target != SheetValue.Hidden }
    )

    val requestDismiss: () -> Unit = {
        if (dismissEnabled && !dismissed) {
            hideKeyboard()
            scope.launch {
                try {
                    sheetState.hide()
                } finally {
                    fireDismissOnce()
                }
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = {
            if (dismissEnabled) {
                hideKeyboard()
                fireDismissOnce()
            }
        },
        sheetState = sheetState,
        shape = AppSheetShape,
        containerColor = containerColor,
        tonalElevation = 0.dp,
        dragHandle = { BottomSheetDefaults.DragHandle() },
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
        properties = ModalBottomSheetProperties(
            shouldDismissOnBackPress = dismissEnabled
        )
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

        LaunchedEffect(imeVisible) {
            if (imeVisible && sheetState.currentValue == SheetValue.PartiallyExpanded) {
                sheetState.expand()
            }
        }
        LaunchedEffect(expandTrigger) {
            if (expandTrigger != null && sheetState.currentValue == SheetValue.PartiallyExpanded) {
                sheetState.expand()
            }
        }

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
                    .padding(start = 24.dp, end = 12.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                if (imeVisible) {
                    IconButton(
                        onClick = hideKeyboard,
                        modifier = Modifier.testTag("sheetHideKeyboard")
                    ) {
                        Icon(
                            Icons.Default.KeyboardHide,
                            contentDescription = "收起键盘"
                        )
                    }
                }
                headerActions(sheetScope)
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppModalBottomSheet(
    onDismissRequest: () -> Unit,
    skipPartiallyExpanded: Boolean = false,
    dismissEnabled: Boolean = true,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    content: @Composable ColumnScope.(dismiss: () -> Unit) -> Unit
) {
    val scope = rememberCoroutineScope()
    var dismissed by remember { mutableStateOf(false) }
    val fireDismissOnce: () -> Unit = {
        if (!dismissed) {
            dismissed = true
            onDismissRequest()
        }
    }
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = skipPartiallyExpanded,
        confirmValueChange = { target -> dismissEnabled || target != SheetValue.Hidden }
    )
    val requestDismiss: () -> Unit = {
        if (dismissEnabled && !dismissed) {
            scope.launch {
                try {
                    sheetState.hide()
                } finally {
                    fireDismissOnce()
                }
            }
        }
    }
    ModalBottomSheet(
        onDismissRequest = {
            if (dismissEnabled) fireDismissOnce()
        },
        sheetState = sheetState,
        shape = AppSheetShape,
        containerColor = containerColor,
        tonalElevation = 0.dp,
        dragHandle = { BottomSheetDefaults.DragHandle() },
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
        properties = ModalBottomSheetProperties(
            shouldDismissOnBackPress = dismissEnabled
        )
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
