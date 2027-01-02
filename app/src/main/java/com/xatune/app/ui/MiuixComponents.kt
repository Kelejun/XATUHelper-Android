package com.xatune.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.window.WindowDialog
import top.yukonga.miuix.kmp.window.WindowListPopup
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset

/**
 * Extra bottom clearance reserved for the floating [GlassNavigationBar] on the main tabs.
 */
val LocalMainBottomBarPadding = compositionLocalOf { 0.dp }

private class SolidColorBackdrop(private val color: Color) : Backdrop {
    override val isCoordinatesDependent: Boolean = false
    override fun DrawScope.drawBackdrop(
        density: Density,
        coordinates: LayoutCoordinates?,
        layerBlock: (GraphicsLayerScope.() -> Unit)?,
        blurPadding: Float
    ) {
        drawRect(color)
    }
}

/**
 * Lightweight solid-color [Backdrop] that avoids recording a full-screen offscreen layer
 * when a glass control sits over a static opaque background.
 */
@Composable
fun rememberSolidColorBackdrop(color: Color): Backdrop = remember(color) { SolidColorBackdrop(color) }

/**
 * Miuix replacement for Material 3 AlertDialog using WindowDialog.
 */
@Composable
fun AppAlertDialog(
    onDismissRequest: () -> Unit,
    title: String? = null,
    summary: String? = null,
    confirmText: String? = null,
    onConfirm: (() -> Unit)? = null,
    confirmEnabled: Boolean = true,
    confirmDestructive: Boolean = false,
    dismissText: String? = null,
    onDismissButton: (() -> Unit)? = onDismissRequest,
    dismissEnabled: Boolean = true,
    modifier: Modifier = Modifier,
    enableDismissOutside: Boolean = true,
    content: (@Composable ColumnScope.() -> Unit)? = null
) {
    WindowDialog(
        show = true,
        title = title,
        summary = summary,
        modifier = modifier,
        onDismissRequest = if (enableDismissOutside) onDismissRequest else null
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (content != null) {
                content()
            }
            if (confirmText != null || dismissText != null) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (dismissText != null) {
                        TextButton(
                            text = dismissText,
                            onClick = { (onDismissButton ?: onDismissRequest)() },
                            enabled = dismissEnabled,
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.textButtonColors()
                        )
                    }
                    if (confirmText != null && onConfirm != null) {
                        TextButton(
                            text = confirmText,
                            onClick = onConfirm,
                            enabled = confirmEnabled,
                            modifier = Modifier.weight(1f),
                            colors = if (confirmDestructive) {
                                ButtonDefaults.textButtonColors(
                                    color = MiuixTheme.colorScheme.error,
                                    disabledColor = MiuixTheme.colorScheme.error.copy(alpha = 0.35f),
                                    textColor = MiuixTheme.colorScheme.onError,
                                    disabledTextColor = MiuixTheme.colorScheme.onError.copy(alpha = 0.6f)
                                )
                            } else {
                                ButtonDefaults.textButtonColorsPrimary()
                            }
                        )
                    }
                }
            }
        }
    }
}

/**
 * Miuix replacement for Material 3 DropdownMenu using WindowListPopup.
 */
@Composable
fun AppDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    alignment: PopupPositionProvider.Align = PopupPositionProvider.Align.End,
    maxHeight: Dp? = 360.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    var everOpened by remember { mutableStateOf(expanded) }
    if (expanded) everOpened = true
    if (!everOpened) return
    WindowListPopup(
        show = expanded,
        popupModifier = modifier,
        alignment = alignment,
        maxHeight = maxHeight,
        onDismissRequest = onDismissRequest
    ) {
        ListPopupColumn {
            Column(content = content)
        }
    }
}

/**
 * Miuix replacement for Material 3 DropdownMenuItem rendered inside [AppDropdownMenu].
 */
@Composable
fun AppDropdownMenuItem(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    enabled: Boolean = true,
    selected: Boolean = false,
    textColor: Color? = null,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null
) {
    val resolvedColor = when {
        !enabled -> MiuixTheme.colorScheme.disabledOnSurface
        textColor != null -> textColor
        selected -> MiuixTheme.colorScheme.primary
        else -> MiuixTheme.colorScheme.onSurfaceContainer
    }
    val rowBg = if (selected) {
        MiuixTheme.colorScheme.tertiaryContainer.copy(alpha = 0.65f)
    } else {
        Color.Transparent
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(rowBg)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        leadingIcon?.invoke()
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = text,
                style = MiuixTheme.textStyles.body1,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = resolvedColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        trailingIcon?.invoke()
    }
}

/**
 * Miuix replacement for Material 3 DatePickerDialog using 3-column NumberPicker wheels.
 */
@Composable
fun AppDatePickerDialog(
    initialDate: LocalDate,
    onDismissRequest: () -> Unit,
    onConfirm: (LocalDate) -> Unit,
    title: String = "选择日期",
    yearRange: IntRange = 2018..2035
) {
    var year by remember(initialDate) { mutableIntStateOf(initialDate.year.coerceIn(yearRange)) }
    var month by remember(initialDate) { mutableIntStateOf(initialDate.monthValue) }
    val maxDay = remember(year, month) { YearMonth.of(year, month).lengthOfMonth() }
    var day by remember(initialDate) { mutableIntStateOf(initialDate.dayOfMonth) }
    LaunchedEffect(maxDay) {
        if (day > maxDay) day = maxDay
    }
    val selectedDate = remember(year, month, day) {
        LocalDate.of(year, month, day.coerceIn(1, YearMonth.of(year, month).lengthOfMonth()))
    }
    AppAlertDialog(
        onDismissRequest = onDismissRequest,
        title = title,
        summary = "${selectedDate.year}年${selectedDate.monthValue}月${selectedDate.dayOfMonth}日",
        dismissText = "取消",
        confirmText = "确定",
        onConfirm = { onConfirm(selectedDate) }
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            NumberPicker(
                value = year,
                onValueChange = { year = it },
                range = yearRange,
                label = { "${it}年" },
                modifier = Modifier.weight(1.25f),
                visibleItemCount = 5,
                textStyle = MiuixTheme.textStyles.title4
            )
            NumberPicker(
                value = month,
                onValueChange = { month = it },
                range = 1..12,
                label = { "${it}月" },
                modifier = Modifier.weight(1f),
                wrapAround = true,
                visibleItemCount = 5,
                textStyle = MiuixTheme.textStyles.title4
            )
            NumberPicker(
                value = day.coerceIn(1, maxDay),
                onValueChange = { day = it },
                range = 1..maxDay,
                label = { "${it}日" },
                modifier = Modifier.weight(1f),
                wrapAround = true,
                visibleItemCount = 5,
                textStyle = MiuixTheme.textStyles.title4
            )
        }
    }
}

/**
 * Helper to convert UTC epoch millis (matching old Material 3 DatePicker convention) to LocalDate.
 */
internal fun utcMillisToLocalDate(millis: Long): LocalDate =
    Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()

/**
 * Miuix replacement for Material 3 TimePicker dialog using 2-column NumberPicker wheels.
 */
@Composable
fun AppTimePickerDialog(
    initialHour: Int,
    initialMinute: Int,
    onDismissRequest: () -> Unit,
    onConfirm: (hour: Int, minute: Int) -> Unit,
    title: String = "选择时间"
) {
    var hour by remember(initialHour) { mutableIntStateOf(initialHour.coerceIn(0, 23)) }
    var minute by remember(initialMinute) { mutableIntStateOf(initialMinute.coerceIn(0, 59)) }
    AppAlertDialog(
        onDismissRequest = onDismissRequest,
        title = title,
        summary = "%02d:%02d".format(hour, minute),
        dismissText = "取消",
        confirmText = "确定",
        onConfirm = { onConfirm(hour, minute) }
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            NumberPicker(
                value = hour,
                onValueChange = { hour = it },
                range = 0..23,
                label = { "%02d".format(it) },
                modifier = Modifier.weight(1f),
                wrapAround = true,
                visibleItemCount = 5,
                textStyle = MiuixTheme.textStyles.title2
            )
            Text(
                ":",
                style = MiuixTheme.textStyles.title2,
                fontWeight = FontWeight.SemiBold,
                color = MiuixTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = 8.dp)
            )
            NumberPicker(
                value = minute,
                onValueChange = { minute = it },
                range = 0..59,
                label = { "%02d".format(it) },
                modifier = Modifier.weight(1f),
                wrapAround = true,
                visibleItemCount = 5,
                textStyle = MiuixTheme.textStyles.title2
            )
        }
    }
}

/**
 * Miuix replacement for Material 3 OutlinedTextField.
 * Keeps [modifier] attached directly to the underlying [TextField] so focusRequesters and testTags work.
 */
@Composable
fun AppTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String = "",
    placeholder: String = "",
    supportingText: String? = null,
    isError: Boolean = false,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    singleLine: Boolean = true,
    minLines: Int = 1,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    cornerRadius: Dp = 14.dp,
    backgroundColor: Color = MiuixTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.65f),
    interactionSource: MutableInteractionSource? = null
) {
    val resolvedLabel = label.ifEmpty { placeholder }
    val usePlaceholderMode = label.isEmpty() && placeholder.isNotEmpty()
    val borderColor = if (isError) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.primary
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        TextField(
            value = value,
            onValueChange = onValueChange,
            modifier = modifier.fillMaxWidth(),
            insideMargin = DpSize(14.dp, 12.dp),
            cornerRadius = cornerRadius,
            label = resolvedLabel,
            colors = TextFieldDefaults.textFieldColors(
                backgroundColor = backgroundColor,
                labelColor = if (isError) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                borderColor = borderColor
            ),
            useLabelAsPlaceholder = usePlaceholderMode,
            enabled = enabled,
            readOnly = readOnly,
            textStyle = MiuixTheme.textStyles.body1.copy(color = MiuixTheme.colorScheme.onSurface),
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            leadingIcon = leadingIcon,
            trailingIcon = trailingIcon,
            singleLine = singleLine,
            minLines = minLines,
            maxLines = maxLines,
            visualTransformation = visualTransformation,
            interactionSource = interactionSource,
            cursorBrush = SolidColor(borderColor)
        )
        if (!supportingText.isNullOrBlank()) {
            Text(
                text = supportingText,
                style = MiuixTheme.textStyles.footnote1,
                color = if (isError) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(start = 6.dp, end = 6.dp)
            )
        }
    }
}

/**
 * Primary filled action button styled with Miuix primary color.
 */
@Composable
fun AppPrimaryButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    cornerRadius: Dp = ButtonDefaults.CornerRadius,
    minHeight: Dp = 44.dp,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
    content: @Composable RowScope.() -> Unit
) {
    Button(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        cornerRadius = cornerRadius,
        minHeight = minHeight,
        colors = ButtonDefaults.buttonColorsPrimary(),
        insideMargin = contentPadding,
        content = content
    )
}

/**
 * Secondary tonal action button styled with Miuix secondaryVariant surface.
 */
@Composable
fun AppSecondaryButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    cornerRadius: Dp = ButtonDefaults.CornerRadius,
    minHeight: Dp = 44.dp,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
    content: @Composable RowScope.() -> Unit
) {
    Button(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        cornerRadius = cornerRadius,
        minHeight = minHeight,
        colors = ButtonDefaults.buttonColors(),
        insideMargin = contentPadding,
        content = content
    )
}

/**
 * Outlined action button using Miuix Surface + outline border.
 */
@Composable
fun AppOutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    cornerRadius: Dp = 14.dp,
    borderColor: Color = MiuixTheme.colorScheme.outline,
    contentColor: Color = MiuixTheme.colorScheme.onSurface,
    contentPadding: PaddingValues = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
    content: @Composable RowScope.() -> Unit
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
        shape = RoundedCornerShape(cornerRadius),
        color = Color.Transparent,
        contentColor = if (enabled) contentColor else MiuixTheme.colorScheme.disabledOnSurface,
        border = BorderStroke(1.dp, if (enabled) borderColor else borderColor.copy(alpha = 0.4f))
    ) {
        Row(
            modifier = Modifier.defaultMinSize(minHeight = 38.dp).padding(contentPadding),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
            content = content
        )
    }
}

/**
 * Compact borderless text action button (replacement for Material 3 TextButton with custom content).
 */
@Composable
fun AppTextActionButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentColor: Color = MiuixTheme.colorScheme.primary,
    contentPadding: PaddingValues = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
    content: @Composable RowScope.() -> Unit
) {
    val fg = if (enabled) contentColor else MiuixTheme.colorScheme.disabledOnSurface
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .defaultMinSize(minHeight = 36.dp)
            .padding(contentPadding),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        CompositionLocalProvider(top.yukonga.miuix.kmp.theme.LocalContentColor provides fg) {
            content()
        }
    }
}

/**
 * Circular tonal icon button (replacement for Material 3 FilledTonalIconButton).
 */
@Composable
fun AppTonalIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    containerColor: Color = MiuixTheme.colorScheme.secondaryVariant,
    size: Dp = 40.dp,
    content: @Composable () -> Unit
) {
    IconButton(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        backgroundColor = if (enabled) containerColor else containerColor.copy(alpha = 0.5f),
        cornerRadius = size,
        minWidth = size,
        minHeight = size,
        content = content
    )
}

/**
 * Miuix replacement for Material 3 FilterChip / AssistChip.
 */
@Composable
fun AppFilterChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    leadingIcon: (@Composable () -> Unit)? = null,
    selectedContainerColor: Color = MiuixTheme.colorScheme.tertiaryContainer,
    selectedContentColor: Color = MiuixTheme.colorScheme.onTertiaryContainer,
    containerColor: Color = MiuixTheme.colorScheme.surfaceContainer,
    contentColor: Color = MiuixTheme.colorScheme.onSurface
) {
    val bg = when {
        !enabled -> MiuixTheme.colorScheme.disabledSecondaryVariant
        selected -> selectedContainerColor
        else -> containerColor
    }
    val fg = when {
        !enabled -> MiuixTheme.colorScheme.disabledOnSurface
        selected -> selectedContentColor
        else -> contentColor
    }
    val border = if (selected) null else BorderStroke(0.5.dp, MiuixTheme.colorScheme.outline.copy(alpha = 0.7f))
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = bg,
        contentColor = fg,
        border = border
    ) {
        Row(
            modifier = Modifier.heightIn(min = 34.dp).padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            leadingIcon?.invoke()
            Text(
                text = label,
                style = MiuixTheme.textStyles.footnote1,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Miuix replacement for Material 3 SingleChoiceSegmentedButtonRow using TabRowWithContour.
 */
@Composable
fun AppSegmentedBar(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 40.dp
) {
    TabRowWithContour(
        tabs = options,
        selectedTabIndex = selectedIndex.coerceIn(0, (options.size - 1).coerceAtLeast(0)),
        onTabSelected = onSelect,
        modifier = modifier,
        height = height,
        colors = TabRowDefaults.tabRowColors(
            backgroundColor = MiuixTheme.colorScheme.secondaryVariant,
            selectedBackgroundColor = MiuixTheme.colorScheme.surfaceContainer,
            contentColor = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            selectedContentColor = MiuixTheme.colorScheme.onSurface
        )
    )
}

/**
 * Chinese-localized wrapper around Miuix [PullToRefresh].
 */
@Composable
fun AppPullToRefresh(
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    topAppBarScrollBehavior: ScrollBehavior? = null,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    content: @Composable () -> Unit
) {
    PullToRefresh(
        isRefreshing = isRefreshing,
        onRefresh = onRefresh,
        modifier = modifier,
        topAppBarScrollBehavior = topAppBarScrollBehavior,
        contentPadding = contentPadding,
        refreshTexts = listOf("下拉刷新", "松开刷新", "正在刷新...", "刷新完成"),
        content = content
    )
}

/**
 * Lightweight 7dp error dot badge (replacement for Material 3 BadgedBox + Badge).
 */
@Composable
fun AppBadgeDot(
    visible: Boolean,
    modifier: Modifier = Modifier,
    color: Color = MiuixTheme.colorScheme.error,
    content: @Composable () -> Unit
) {
    Box(modifier = modifier) {
        content()
        if (visible) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 2.dp, y = (-2).dp)
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(color)
            )
        }
    }
}

/**
 * Standard Miuix back navigation button for TopAppBar / SmallTopAppBar.
 */
@Composable
fun AppBackIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = MiuixTheme.colorScheme.onSurface
) {
    IconButton(onClick = onClick, modifier = modifier) {
        Icon(
            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
            contentDescription = "返回",
            tint = tint,
            modifier = Modifier.size(22.dp)
        )
    }
}

/**
 * Compact circular close/dismiss icon button for dialogs, sheets, and full-screen overlays.
 */
@Composable
fun AppCloseIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentDescription: String = "关闭"
) {
    AppTonalIconButton(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        size = 36.dp,
        containerColor = MiuixTheme.colorScheme.secondaryVariant
    ) {
        Icon(
            imageVector = Icons.Default.Close,
            contentDescription = contentDescription,
            tint = if (enabled) MiuixTheme.colorScheme.onSurface else MiuixTheme.colorScheme.disabledOnSurface,
            modifier = Modifier.size(18.dp)
        )
    }
}

/**
 * Compact circular confirm/save icon button for editors, sheets, and top app bars.
 */
@Composable
fun AppConfirmIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    destructive: Boolean = false,
    icon: ImageVector = if (destructive) Icons.Default.DeleteOutline else Icons.Default.Check,
    contentDescription: String = if (destructive) "确认删除" else "保存"
) {
    val accent = if (destructive) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.primary
    AppTonalIconButton(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        size = 36.dp,
        containerColor = if (enabled) accent.copy(alpha = 0.14f) else MiuixTheme.colorScheme.secondaryVariant.copy(alpha = 0.6f)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (enabled) accent else MiuixTheme.colorScheme.disabledOnSurface,
            modifier = Modifier.size(18.dp)
        )
    }
}
