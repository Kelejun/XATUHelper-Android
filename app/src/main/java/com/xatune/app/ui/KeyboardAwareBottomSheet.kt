package com.xatune.app.ui

import android.graphics.Color as AndroidColor
import android.os.Build
import android.view.WindowManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardHide
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

class KeyboardAwareBottomSheetScope(
    val imeVisible: Boolean,
    val hideKeyboard: () -> Unit,
    val dismiss: () -> Unit
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KeyboardAwareBottomSheet(
    title: String,
    onDismissRequest: () -> Unit,
    dismissEnabled: Boolean = true,
    sheetTestTag: String? = null,
    headerActions: @Composable RowScope.(KeyboardAwareBottomSheetScope) -> Unit = {},
    footer: (@Composable ColumnScope.(KeyboardAwareBottomSheetScope) -> Unit)? = null,
    content: @Composable ColumnScope.(KeyboardAwareBottomSheetScope) -> Unit
) {
    Dialog(
        onDismissRequest = { if (dismissEnabled) onDismissRequest() },
        properties = DialogProperties(
            dismissOnBackPress = dismissEnabled,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        val view = LocalView.current
        SideEffect {
            val window = (view.parent as? DialogWindowProvider)?.window ?: return@SideEffect
            WindowCompat.setDecorFitsSystemWindows(window, false)
            window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            window.setDimAmount(0f)
            window.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                @Suppress("DEPRECATION")
                window.statusBarColor = AndroidColor.TRANSPARENT
                @Suppress("DEPRECATION")
                window.navigationBarColor = AndroidColor.TRANSPARENT
            }
        }

        val focusManager = LocalFocusManager.current
        val keyboardController = LocalSoftwareKeyboardController.current
        val density = LocalDensity.current
        val scope = rememberCoroutineScope()

        val imeVisible = WindowInsets.ime.getBottom(density) > 0
        val hideKeyboard: () -> Unit = {
            focusManager.clearFocus(force = true)
            keyboardController?.hide()
        }
        val dismiss: () -> Unit = {
            if (dismissEnabled) {
                hideKeyboard()
                onDismissRequest()
            }
        }
        val sheetScope = remember(imeVisible, hideKeyboard, dismiss) {
            KeyboardAwareBottomSheetScope(
                imeVisible = imeVisible,
                hideKeyboard = hideKeyboard,
                dismiss = dismiss
            )
        }

        val dragOffsetPx = remember { Animatable(0f) }
        val dismissThresholdPx = with(density) { 72.dp.toPx() }
        val dismissVelocityPx = with(density) { 600.dp.toPx() }
        val dismissProgress = (dragOffsetPx.value / dismissThresholdPx).coerceIn(0f, 1f)
        val scrimColor = BottomSheetDefaults.ScrimColor.let {
            it.copy(alpha = it.alpha * (1f - dismissProgress))
        }

        Box(Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(scrimColor)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        enabled = dismissEnabled,
                        onClickLabel = "关闭",
                        onClick = dismiss
                    )
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                    .imePadding(),
                contentAlignment = Alignment.BottomCenter
            ) {
                Surface(
                    shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                    color = BottomSheetDefaults.ContainerColor,
                    tonalElevation = 0.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = BottomSheetDefaults.SheetMaxWidth)
                        .then(if (sheetTestTag != null) Modifier.testTag(sheetTestTag) else Modifier)
                        .offset { IntOffset(0, dragOffsetPx.value.roundToInt().coerceAtLeast(0)) }
                        .pointerInput(Unit) {
                            detectTapGestures(onTap = { hideKeyboard() })
                        }
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .draggable(
                                    orientation = Orientation.Vertical,
                                    enabled = dismissEnabled,
                                    state = rememberDraggableState { delta ->
                                        scope.launch {
                                            val next = (dragOffsetPx.value + delta).coerceAtLeast(0f)
                                            dragOffsetPx.snapTo(next)
                                        }
                                    },
                                    onDragStopped = { velocity ->
                                        if (dragOffsetPx.value > dismissThresholdPx || velocity > dismissVelocityPx) {
                                            dismiss()
                                        } else {
                                            scope.launch {
                                                dragOffsetPx.animateTo(
                                                    0f,
                                                    animationSpec = spring(stiffness = Spring.StiffnessMediumLow)
                                                )
                                            }
                                        }
                                    }
                                )
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 12.dp, bottom = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(36.dp)
                                        .height(4.dp)
                                        .clip(RoundedCornerShape(2.dp))
                                        .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f))
                                )
                            }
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
                        }

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f, fill = false)
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 24.dp)
                                .padding(top = 4.dp, bottom = if (footer == null) 24.dp else 12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            content(sheetScope)
                        }

                        if (footer != null) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 24.dp)
                                    .padding(top = 4.dp, bottom = 20.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                footer(sheetScope)
                            }
                        }
                    }
                }
            }
        }
    }
}
