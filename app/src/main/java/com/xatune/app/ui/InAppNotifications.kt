package com.xatune.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import com.xatune.app.model.AcademicNotice
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Surface
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Floating Miuix notification banner anchored at the top edge. */
@Composable
internal fun InAppNoticeBanner(
    title: String,
    message: String? = null,
    action: String,
    onAction: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = MiuixTheme.colorScheme
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { visible = true }

    Popup(alignment = Alignment.TopCenter) {
        AnimatedVisibility(
            visible = visible,
            enter = slideInVertically(
                animationSpec = androidx.compose.animation.core.spring(dampingRatio = 0.88f, stiffness = 380f),
                initialOffsetY = { -it }
            ) + fadeIn(AppMotion.DefaultEffectsFloat),
            exit = slideOutVertically(
                animationSpec = androidx.compose.animation.core.spring(dampingRatio = 0.9f, stiffness = 500f),
                targetOffsetY = { -it }
            ) + fadeOut(AppMotion.FastEffectsFloat)
        ) {
            Surface(
                modifier = Modifier
                    .safeDrawingPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .widthIn(max = 560.dp)
                    .fillMaxWidth()
                    .pointerInput(Unit) {
                        var accumulated = 0f
                        detectVerticalDragGestures(
                            onDragEnd = { accumulated = 0f },
                            onVerticalDrag = { _, dragAmount ->
                                accumulated += dragAmount
                                if (accumulated < -36f) onDismiss()
                            }
                        )
                    }
                    .testTag("inAppNotice"),
                shape = RoundedCornerShape(20.dp),
                color = colors.surfaceContainer,
                shadowElevation = 6.dp,
                border = BorderStroke(0.5.dp, colors.outline.copy(alpha = 0.45f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onAction)
                        .padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    SemanticIconBadge(
                        icon = Icons.Default.NotificationsActive,
                        tint = colors.primary,
                        size = 40.dp,
                        iconSize = 20.dp,
                        cornerRadius = 12.dp
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = title,
                            style = MiuixTheme.textStyles.subtitle,
                            color = colors.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        message?.let {
                            Text(
                                text = it,
                                style = MiuixTheme.textStyles.footnote1,
                                color = colors.onSurfaceVariantSummary,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    AppTextActionButton(onClick = onAction) {
                        Text(action, color = colors.primary, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                    IconButton(onClick = onDismiss, minWidth = 36.dp, minHeight = 36.dp) {
                        Icon(
                            Icons.Default.Close,
                            contentDescription = "关闭通知",
                            tint = colors.onSurfaceVariantSummary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun AcademicNotification(notice: AcademicNotice, onOpen: () -> Unit, onDismiss: () -> Unit) {
    LaunchedEffect(notice.id) { delay(6000); onDismiss() }
    InAppNoticeBanner(notice.title, notice.message, "查看", onOpen, onDismiss)
}
