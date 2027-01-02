package com.xatune.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Search
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.xatune.app.model.Semester
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.PressFeedbackType

private val GroupOuterRadius = 16.dp
private val GroupInnerRadius = 4.dp

internal fun groupedItemShape(index: Int, count: Int): Shape = when {
    count <= 1 -> RoundedCornerShape(14.dp)
    index == 0 -> RoundedCornerShape(
        topStart = 14.dp, topEnd = 14.dp,
        bottomStart = GroupInnerRadius, bottomEnd = GroupInnerRadius
    )
    index == count - 1 -> RoundedCornerShape(
        topStart = GroupInnerRadius, topEnd = GroupInnerRadius,
        bottomStart = 14.dp, bottomEnd = 14.dp
    )
    else -> RoundedCornerShape(GroupInnerRadius)
}

internal class GroupedSectionScope {
    internal val rows = mutableListOf<@Composable (Shape) -> Unit>()
    fun item(content: @Composable (Shape) -> Unit) {
        rows.add(content)
    }
}

@Composable
internal fun GroupedSection(
    title: String? = null,
    footer: String? = null,
    modifier: Modifier = Modifier,
    content: GroupedSectionScope.() -> Unit
) {
    val scope = GroupedSectionScope().apply(content)
    if (scope.rows.isEmpty()) return
    Column(modifier = modifier.fillMaxWidth()) {
        title?.let {
            SmallTitle(
                text = it,
                insideMargin = PaddingValues(start = 12.dp, top = 8.dp, bottom = 6.dp, end = 12.dp)
            )
        }
        Card(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = GroupOuterRadius,
            insideMargin = PaddingValues(0.dp)
        ) {
            scope.rows.forEachIndexed { index, row ->
                row(RoundedCornerShape(0.dp))
                if (index < scope.rows.lastIndex) {
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        thickness = 0.5.dp,
                        color = MiuixTheme.colorScheme.dividerLine
                    )
                }
            }
        }
        footer?.let {
            Text(
                text = it,
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(start = 12.dp, top = 6.dp, end = 12.dp)
            )
        }
    }
}

@Composable
internal fun GroupedNavigationRow(
    shape: Shape,
    title: String,
    subtitle: String? = null,
    value: String? = null,
    icon: ImageVector? = null,
    iconContainerColor: Color = MiuixTheme.colorScheme.tertiaryContainer,
    iconTint: Color = MiuixTheme.colorScheme.onTertiaryContainer,
    iconTintColor: Color? = null,
    modifier: Modifier = Modifier,
    selectableDetail: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Surface(
        modifier = modifier.fillMaxWidth().clip(shape).clickable(enabled = enabled, onClick = onClick),
        shape = shape,
        color = Color.Transparent
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            icon?.let {
                if (iconTintColor != null) {
                    SemanticIconBadge(
                        icon = it,
                        tint = iconTintColor,
                        size = 34.dp,
                        iconSize = 19.dp,
                        cornerRadius = 10.dp
                    )
                } else if (LocalBroadUnifiedStyle.current || LocalSingleLayerIcons.current) {
                    SemanticIconBadge(
                        icon = it,
                        tint = MiuixTheme.colorScheme.onSecondaryVariant,
                        size = 34.dp,
                        iconSize = 19.dp,
                        cornerRadius = 10.dp,
                        neutral = true
                    )
                } else {
                    Surface(shape = RoundedCornerShape(10.dp), color = MiuixTheme.colorScheme.secondaryVariant, contentColor = MiuixTheme.colorScheme.onSecondaryVariant) {
                        Box(Modifier.size(34.dp), contentAlignment = Alignment.Center) {
                            Icon(it, null, Modifier.size(19.dp), tint = MiuixTheme.colorScheme.onSecondaryVariant)
                        }
                    }
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    title,
                    style = MiuixTheme.textStyles.headline1,
                    fontWeight = FontWeight.Medium,
                    color = if (enabled) MiuixTheme.colorScheme.onSurface else MiuixTheme.colorScheme.disabledOnSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (!subtitle.isNullOrBlank()) {
                    if (selectableDetail) {
                        SelectionContainer {
                            Text(subtitle, style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                        }
                    } else {
                        Text(
                            subtitle,
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            if (!value.isNullOrBlank()) {
                Text(
                    value,
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                null,
                tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
internal fun GroupedValueRow(
    shape: Shape,
    title: String,
    value: String,
    subtitle: String? = null,
    icon: ImageVector? = null,
    iconTintColor: Color? = null,
    modifier: Modifier = Modifier,
    selectableValue: Boolean = false,
    onClick: (() -> Unit)? = null
) {
    val clickMod = if (onClick != null) Modifier.clip(shape).clickable(onClick = onClick) else Modifier
    Surface(
        modifier = modifier.fillMaxWidth().then(clickMod),
        shape = shape,
        color = Color.Transparent
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            icon?.let {
                if (iconTintColor != null) {
                    SemanticIconBadge(
                        icon = it,
                        tint = iconTintColor,
                        size = 34.dp,
                        iconSize = 19.dp,
                        cornerRadius = 10.dp
                    )
                } else if (LocalBroadUnifiedStyle.current || LocalSingleLayerIcons.current) {
                    SemanticIconBadge(
                        icon = it,
                        tint = MiuixTheme.colorScheme.onSecondaryVariant,
                        size = 34.dp,
                        iconSize = 19.dp,
                        cornerRadius = 10.dp,
                        neutral = true
                    )
                } else {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MiuixTheme.colorScheme.secondaryVariant,
                        contentColor = MiuixTheme.colorScheme.onSecondaryVariant
                    ) {
                        Box(Modifier.size(34.dp), contentAlignment = Alignment.Center) {
                            Icon(it, null, Modifier.size(19.dp), tint = MiuixTheme.colorScheme.onSecondaryVariant)
                        }
                    }
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MiuixTheme.textStyles.headline1, fontWeight = FontWeight.Medium, color = MiuixTheme.colorScheme.onSurface)
                if (!subtitle.isNullOrBlank()) {
                    Text(subtitle, style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                }
            }
            if (selectableValue) {
                SelectionContainer {
                    Text(value, style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                }
            } else {
                Text(value, style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            }
        }
    }
}

@Composable
internal fun GroupedToggleRow(
    shape: Shape,
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    icon: ImageVector? = null,
    iconTintColor: Color? = null,
    modifier: Modifier = Modifier,
    switchModifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = shape,
        color = Color.Transparent
    ) {
        Row(
            modifier = Modifier
                .then(switchModifier)
                .clip(shape)
                .toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            icon?.let {
                if (iconTintColor != null) {
                    SemanticIconBadge(
                        icon = it,
                        tint = iconTintColor,
                        size = 34.dp,
                        iconSize = 19.dp,
                        cornerRadius = 10.dp
                    )
                } else if (LocalBroadUnifiedStyle.current || LocalSingleLayerIcons.current) {
                    SemanticIconBadge(
                        icon = it,
                        tint = MiuixTheme.colorScheme.onSecondaryVariant,
                        size = 34.dp,
                        iconSize = 19.dp,
                        cornerRadius = 10.dp,
                        neutral = true
                    )
                } else {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MiuixTheme.colorScheme.secondaryVariant,
                        contentColor = MiuixTheme.colorScheme.onSecondaryVariant
                    ) {
                        Box(Modifier.size(34.dp), contentAlignment = Alignment.Center) {
                            Icon(it, null, Modifier.size(19.dp), tint = MiuixTheme.colorScheme.onSecondaryVariant)
                        }
                    }
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    title,
                    style = MiuixTheme.textStyles.headline1,
                    fontWeight = FontWeight.Medium,
                    color = if (enabled) MiuixTheme.colorScheme.onSurface else MiuixTheme.colorScheme.disabledOnSurface
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(subtitle, style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                }
            }
            Switch(checked = checked, onCheckedChange = null, enabled = enabled)
        }
    }
}

@Composable
internal fun ResponsiveWidthBox(
    maxWidth: Dp = 840.dp,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    Box(modifier = modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        Box(modifier = Modifier.widthIn(max = maxWidth).fillMaxWidth(), content = content)
    }
}

@Composable
internal fun ServiceRow(
    title: String,
    detail: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    selectableDetail: Boolean = false,
    onClick: () -> Unit
) {
    Card(modifier = modifier.fillMaxWidth(), cornerRadius = GroupOuterRadius, insideMargin = PaddingValues(0.dp)) {
        GroupedNavigationRow(
            shape = RoundedCornerShape(GroupOuterRadius),
            title = title,
            subtitle = detail,
            icon = icon,
            selectableDetail = selectableDetail,
            onClick = onClick
        )
    }
}

@Composable
internal fun InfoPanel(text: String, icon: ImageVector = Icons.Default.Info) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MiuixTheme.colorScheme.tertiaryContainer.copy(alpha = 0.6f)
    ) {
        Row(
            Modifier.fillMaxWidth().padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top
        ) {
            Icon(icon, null, Modifier.size(18.dp).padding(top = 1.dp), tint = MiuixTheme.colorScheme.primary)
            Text(text, style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceSecondary)
        }
    }
}

@Composable
internal fun EmptyState(
    title: String,
    detail: String,
    icon: ImageVector = Icons.Default.Info,
    tint: Color = MiuixTheme.colorScheme.primary,
    centered: Boolean = true,
    primaryActionLabel: String? = null,
    onPrimaryAction: (() -> Unit)? = null,
    secondaryActionLabel: String? = null,
    onSecondaryAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        cornerRadius = 18.dp,
        insideMargin = PaddingValues(24.dp)
    ) {
        Column(
            Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start
        ) {
            SemanticIconBadge(
                icon = icon,
                tint = tint,
                size = 52.dp,
                iconSize = 26.dp,
                cornerRadius = 14.dp
            )
            Text(
                title,
                style = MiuixTheme.textStyles.title4,
                fontWeight = FontWeight.SemiBold,
                color = MiuixTheme.colorScheme.onSurface,
                textAlign = if (centered) TextAlign.Center else TextAlign.Start
            )
            Text(
                detail,
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                textAlign = if (centered) TextAlign.Center else TextAlign.Start
            )
            if (!primaryActionLabel.isNullOrBlank() && onPrimaryAction != null) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(top = 4.dp)
                ) {
                    AppPrimaryButton(onClick = onPrimaryAction, cornerRadius = 24.dp) {
                        Text(primaryActionLabel, color = MiuixTheme.colorScheme.onPrimary)
                    }
                    if (!secondaryActionLabel.isNullOrBlank() && onSecondaryAction != null) {
                        AppSecondaryButton(onClick = onSecondaryAction, cornerRadius = 24.dp) {
                            Text(secondaryActionLabel, color = MiuixTheme.colorScheme.onSecondaryVariant)
                        }
                    }
                }
            }
        }
    }
}

/**
 * Capsule search bar styled natively for Miuix.
 */
@Composable
internal fun SearchCapsuleBar(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    containerColor: Color = MiuixTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.72f),
    onSearch: (() -> Unit)? = null
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = CircleShape,
        color = containerColor
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 42.dp)
                .padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Search,
                contentDescription = null,
                tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.size(18.dp)
            )
            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    singleLine = true,
                    textStyle = MiuixTheme.textStyles.body2.copy(
                        color = MiuixTheme.colorScheme.onSurface
                    ),
                    cursorBrush = SolidColor(MiuixTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(
                        imeAction = if (onSearch != null) ImeAction.Search else ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(
                        onSearch = { onSearch?.invoke() }
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            AnimatedVisibility(
                visible = value.isNotEmpty(),
                enter = fadeIn(AppMotion.FastEffectsFloat),
                exit = fadeOut(AppMotion.FastEffectsFloat)
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .clickable { onValueChange("") },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "清除",
                        tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

/**
 * Capsule filter pill with harmonized semantic selected fill and spring press feedback.
 */
@Composable
internal fun SemanticFilterPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = MiuixTheme.colorScheme.primary,
    harmonize: Boolean = true,
    count: Int? = null,
    leadingIcon: ImageVector? = null
) {
    val unified = LocalUnifiedPrimaryStyle.current
    val resolvedTint = when {
        unified -> MiuixTheme.colorScheme.primary
        harmonize -> rememberHarmonizedSemantic(tint)
        else -> tint
    }
    val selectedFg = resolvedTint.contrastOnColor()
    val bgColor by animateColorAsState(
        targetValue = if (selected) resolvedTint else MiuixTheme.colorScheme.surfaceContainer,
        animationSpec = tween(120, easing = AppMotion.Easing),
        label = "filterPillBg"
    )
    val fgColor by animateColorAsState(
        targetValue = if (selected) selectedFg else MiuixTheme.colorScheme.onSurface,
        animationSpec = tween(120, easing = AppMotion.Easing),
        label = "filterPillFg"
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) Color.Transparent else MiuixTheme.colorScheme.outline.copy(alpha = 0.45f),
        animationSpec = tween(120, easing = AppMotion.Easing),
        label = "filterPillBorder"
    )
    val interactionSource = remember { MutableInteractionSource() }
    Surface(
        onClick = onClick,
        modifier = modifier.expressivePressScale(interactionSource, pressedScale = 0.96f),
        shape = CircleShape,
        color = bgColor,
        border = BorderStroke(0.5.dp, borderColor),
        interactionSource = interactionSource
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            if (leadingIcon != null) {
                Icon(leadingIcon, contentDescription = null, tint = fgColor, modifier = Modifier.size(14.dp))
            }
            Text(
                text = label,
                style = MiuixTheme.textStyles.body2,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = fgColor,
                maxLines = 1
            )
            if (count != null) {
                Text(
                    text = "$count",
                    style = MiuixTheme.textStyles.footnote2,
                    fontWeight = FontWeight.SemiBold,
                    color = if (selected) fgColor.copy(alpha = 0.86f) else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    maxLines = 1
                )
            }
        }
    }
}

/**
 * Shared key-value row for detail sheets and cards.
 */
@Composable
internal fun DetailInfoRow(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    valueColor: Color = MiuixTheme.colorScheme.onSurface,
    selectable: Boolean = false
) {
    Row(
        modifier = modifier.fillMaxWidth().padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.size(16.dp)
            )
        }
        Text(
            text = label,
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            modifier = Modifier.widthIn(min = 52.dp)
        )
        Spacer(Modifier.weight(1f))
        if (selectable) {
            SelectionContainer {
                Text(
                    text = value,
                    style = MiuixTheme.textStyles.body2,
                    fontWeight = FontWeight.Medium,
                    color = valueColor,
                    textAlign = TextAlign.End
                )
            }
        } else {
            Text(
                text = value,
                style = MiuixTheme.textStyles.body2,
                fontWeight = FontWeight.Medium,
                color = valueColor,
                textAlign = TextAlign.End
            )
        }
    }
}

/**
 * Vertical rounded accent bar for timeline and schedule rows.
 */
@Composable
internal fun TimelineMarker(
    color: Color,
    modifier: Modifier = Modifier,
    height: Dp = 28.dp,
    width: Dp = 3.dp
) {
    Box(
        modifier = modifier
            .width(width)
            .height(height)
            .clip(RoundedCornerShape(2.dp))
            .background(color)
    )
}

@Composable
internal fun ContentCard(
    modifier: Modifier = Modifier,
    tint: Color? = null,
    cornerRadius: Dp = GroupOuterRadius,
    pressScale: Boolean = true,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val containerColor = tonalCardContainerColor(tint)
    val colors = CardDefaults.defaultColors(color = containerColor)
    Card(
        modifier = modifier,
        cornerRadius = cornerRadius,
        insideMargin = PaddingValues(0.dp),
        colors = colors,
        pressFeedbackType = if (onClick != null && pressScale) PressFeedbackType.Sink else PressFeedbackType.None,
        showIndication = onClick != null,
        onClick = onClick,
        content = content
    )
}

/**
 * Compact card header: small semantic icon + muted title + optional count/status pill + trailing action.
 */
@Composable
internal fun CardHeader(
    title: String,
    icon: ImageVector,
    tint: Color,
    modifier: Modifier = Modifier,
    badgeText: String? = null,
    badgeColor: Color = tint,
    trailingText: String? = null,
    showChevron: Boolean = false,
    trailingContent: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null
) {
    val harmonizedTint = rememberHarmonizedSemantic(tint)
    val harmonizedBadgeColor = rememberHarmonizedSemantic(badgeColor)
    val rowModifier = if (onClick != null) {
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 2.dp)
    } else {
        modifier.fillMaxWidth()
    }
    Row(
        modifier = rowModifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = harmonizedTint,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = title,
                style = MiuixTheme.textStyles.footnote1,
                fontWeight = FontWeight.SemiBold,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            if (!badgeText.isNullOrBlank()) {
                StatusPill(text = badgeText, color = harmonizedBadgeColor)
            }
        }
        if (!trailingText.isNullOrBlank()) {
            Text(
                text = trailingText,
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        trailingContent?.invoke()
        if (showChevron) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

/**
 * Rounded square semantic icon badge with soft tinted background.
 */
@Composable
internal fun SemanticIconBadge(
    icon: ImageVector,
    tint: Color,
    modifier: Modifier = Modifier,
    size: Dp = 36.dp,
    iconSize: Dp = 20.dp,
    cornerRadius: Dp = 10.dp,
    harmonize: Boolean = true,
    neutral: Boolean = false
) {
    val unified = LocalUnifiedPrimaryStyle.current
    val broadUnified = LocalBroadUnifiedStyle.current
    val singleLayer = LocalSingleLayerIcons.current
    val resolvedTint = when {
        neutral -> if (broadUnified) MiuixTheme.colorScheme.primary else tint
        unified -> MiuixTheme.colorScheme.primary
        harmonize -> rememberHarmonizedSemantic(tint)
        else -> tint
    }
    if (singleLayer) {
        val plainIconSize = (iconSize + 4.dp).coerceAtMost(size)
        Box(
            modifier = modifier.size(plainIconSize),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(plainIconSize),
                tint = resolvedTint
            )
        }
        return
    }
    val bgAlpha = if (isSystemInDarkTheme()) 0.22f else 0.13f
    Surface(
        modifier = modifier.size(size),
        shape = RoundedCornerShape(cornerRadius),
        color = resolvedTint.copy(alpha = bgAlpha),
        contentColor = resolvedTint
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(iconSize), tint = resolvedTint)
        }
    }
}

/**
 * Capsule status badge used for urgent counts, tags, and course/exam states.
 */
@Composable
internal fun StatusPill(
    text: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    val bgAlpha = if (isSystemInDarkTheme()) 0.22f else 0.13f
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = color.copy(alpha = bgAlpha)
    ) {
        Text(
            text = text,
            style = MiuixTheme.textStyles.footnote2,
            fontWeight = FontWeight.SemiBold,
            color = color,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

/**
 * Compact capsule button for external campus web links.
 */
@Composable
internal fun WebLinkCapsule(
    title: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = MiuixTheme.colorScheme.primary
) {
    val interactionSource = remember { MutableInteractionSource() }
    Surface(
        onClick = onClick,
        modifier = modifier.expressivePressScale(interactionSource, pressedScale = 0.97f),
        shape = CircleShape,
        color = MiuixTheme.colorScheme.surfaceContainer,
        border = BorderStroke(0.5.dp, MiuixTheme.colorScheme.outline.copy(alpha = 0.6f)),
        interactionSource = interactionSource
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = title,
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

// --- School Year / Term hierarchical menu helpers ---

internal data class SemesterParts(val year: String, val term: String)

private val yearPattern = Regex("""(\d{4}\s*[-–]\s*\d{4})""")

internal fun parseSemesterParts(name: String): SemesterParts? {
    val match = yearPattern.find(name) ?: return null
    val year = match.groupValues[1].replace(" ", "").replace("–", "-")
    val remainder = name.removeRange(match.range)
        .replace("学年", "")
        .trim(' ', '-', '–', '·', '(', ')', '（', '）')
    if (remainder.isBlank()) return null
    return SemesterParts(year = year, term = remainder)
}

internal class SemesterHierarchy(val semesters: List<Semester>, val selectedId: String) {
    private val parsed: List<Pair<Semester, SemesterParts?>> = semesters.map { it to parseSemesterParts(it.name) }
    val selected: Semester? = semesters.firstOrNull { it.id == selectedId }
    val selectedParts: SemesterParts? = selected?.let { parseSemesterParts(it.name) }
    val selectedYear: String = selectedParts?.year.orEmpty()
    val selectedTerm: String = selectedParts?.term.orEmpty()
    val years: List<String> = parsed.mapNotNull { it.second?.year }.distinct().sortedDescending()
    val canSplit: Boolean = years.isNotEmpty() && parsed.all { it.second != null }

    fun termsFor(year: String): List<String> {
        val names = parsed.filter { it.second?.year == year }.mapNotNull { it.second?.term }.distinct()
        val preferred = listOf("1学期", "2学期", "第一学期", "第二学期", "秋学期", "春学期").filter { it in names }
        return preferred + names.filterNot { it in preferred }.sorted()
    }

    fun pickYear(year: String): Semester? {
        val candidates = parsed.filter { it.second?.year == year }.map { it.first }
        if (candidates.isEmpty()) return null
        return candidates.firstOrNull { parseSemesterParts(it.name)?.term == selectedTerm }
            ?: candidates.minByOrNull { it.id }
    }

    fun pickTerm(term: String): Semester? {
        return parsed.firstOrNull { it.second?.year == selectedYear && it.second?.term == term }?.first
            ?: parsed.firstOrNull { it.second?.term == term }?.first
    }
}

internal enum class SemesterMenuLevel { ROOT, YEAR, TERM, KIND, STANDALONE }

@Composable
internal fun CampusQuickAddMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    canEditTimetable: Boolean,
    onAddHomework: () -> Unit,
    onAddEvent: () -> Unit,
    onAddManualCourse: (() -> Unit)? = null,
    onAIImportCourses: (() -> Unit)? = null
) {
    AppDropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        AppDropdownMenuItem(
            text = "添加作业 / 待办",
            leadingIcon = {
                Icon(
                    Icons.Default.Checklist,
                    null,
                    Modifier.size(18.dp),
                    tint = MiuixTheme.colorScheme.onSurface
                )
            },
            onClick = {
                onDismiss()
                onAddHomework()
            }
        )
        AppDropdownMenuItem(
            text = "添加日程",
            leadingIcon = {
                Icon(
                    Icons.Default.Event,
                    null,
                    Modifier.size(18.dp),
                    tint = MiuixTheme.colorScheme.onSurface
                )
            },
            onClick = {
                onDismiss()
                onAddEvent()
            }
        )
        if (canEditTimetable && (onAddManualCourse != null || onAIImportCourses != null)) {
            HorizontalDivider(color = MiuixTheme.colorScheme.dividerLine)
            onAddManualCourse?.let { addCourse ->
                AppDropdownMenuItem(
                    text = "手动添加课程",
                    leadingIcon = {
                        Icon(
                            Icons.Default.MenuBook,
                            null,
                            Modifier.size(18.dp),
                            tint = MiuixTheme.colorScheme.onSurface
                        )
                    },
                    onClick = {
                        onDismiss()
                        addCourse()
                    }
                )
            }
            onAIImportCourses?.let { aiImport ->
                AppDropdownMenuItem(
                    text = "AI 批量导入课程",
                    leadingIcon = {
                        Icon(
                            Icons.Default.AutoAwesome,
                            null,
                            Modifier.size(18.dp),
                            tint = MiuixTheme.colorScheme.onSurface
                        )
                    },
                    onClick = {
                        onDismiss()
                        aiImport()
                    }
                )
            }
        }
    }
}

@Composable
internal fun SemesterSplitMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    semesters: List<Semester>,
    selectedId: String,
    enabled: Boolean = true,
    onSelect: (Semester) -> Unit,
    selectedKind: com.xatune.app.model.TableKind? = null,
    showReturnCurrent: Boolean = false,
    onReturnCurrent: (() -> Unit)? = null,
    onSelectKind: ((com.xatune.app.model.TableKind) -> Unit)? = null,
    standaloneMode: Boolean = false,
    standaloneActions: (@Composable ColumnScope.() -> Unit)? = null,
    extraContent: (@Composable ColumnScope.() -> Unit)? = null
) {
    val hierarchy = remember(semesters, selectedId) { SemesterHierarchy(semesters, selectedId) }
    var activeSubmenu by remember { mutableStateOf<SemesterMenuLevel?>(null) }
    var renderedSubmenu by remember { mutableStateOf<SemesterMenuLevel?>(null) }

    LaunchedEffect(expanded) {
        if (!expanded) activeSubmenu = null
    }
    if (activeSubmenu != null) {
        renderedSubmenu = activeSubmenu
    }

    val closeAll: () -> Unit = {
        activeSubmenu = null
        onDismiss()
    }

    AppDropdownMenu(
        expanded = expanded && activeSubmenu == null,
        onDismissRequest = closeAll,
        alignment = PopupPositionProvider.Align.Start,
        maxHeight = 460.dp
    ) {
        if (standaloneMode) {
            val selectedName = hierarchy.selected?.name ?: "选择学期"
            AppDropdownMenuItem(
                text = "学期",
                subtitle = selectedName,
                enabled = enabled && semesters.isNotEmpty(),
                trailingIcon = {
                    Icon(
                        Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        null,
                        Modifier.size(18.dp),
                        tint = MiuixTheme.colorScheme.onSurfaceVariantActions
                    )
                },
                onClick = { activeSubmenu = SemesterMenuLevel.STANDALONE }
            )
            standaloneActions?.invoke(this)
        } else {
            if (hierarchy.canSplit) {
                val years = hierarchy.years
                val terms = hierarchy.termsFor(hierarchy.selectedYear)
                AppDropdownMenuItem(
                    text = "学年",
                    subtitle = hierarchy.selectedYear.takeIf { it.isNotBlank() }?.let { "${it}学年" },
                    enabled = enabled && years.isNotEmpty(),
                    trailingIcon = {
                        Icon(
                            Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            null,
                            Modifier.size(18.dp),
                            tint = MiuixTheme.colorScheme.onSurfaceVariantActions
                        )
                    },
                    onClick = { activeSubmenu = SemesterMenuLevel.YEAR }
                )
                AppDropdownMenuItem(
                    text = "学期",
                    subtitle = hierarchy.selectedTerm.takeIf { it.isNotBlank() },
                    enabled = enabled && terms.isNotEmpty(),
                    trailingIcon = {
                        Icon(
                            Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            null,
                            Modifier.size(18.dp),
                            tint = MiuixTheme.colorScheme.onSurfaceVariantActions
                        )
                    },
                    onClick = { activeSubmenu = SemesterMenuLevel.TERM }
                )
            } else {
                semesters.forEach { term ->
                    val isSelected = term.id == selectedId
                    AppDropdownMenuItem(
                        text = term.name,
                        enabled = enabled,
                        selected = isSelected,
                        trailingIcon = if (isSelected) ({
                            Icon(Icons.Default.Check, null, Modifier.size(18.dp), tint = MiuixTheme.colorScheme.primary)
                        }) else null,
                        onClick = { closeAll(); onSelect(term) }
                    )
                }
            }

            if (selectedKind != null && onSelectKind != null) {
                if (semesters.isNotEmpty()) HorizontalDivider(color = MiuixTheme.colorScheme.dividerLine)
                AppDropdownMenuItem(
                    text = "课表类型",
                    subtitle = selectedKind.title,
                    enabled = enabled,
                    trailingIcon = {
                        Icon(
                            Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            null,
                            Modifier.size(18.dp),
                            tint = MiuixTheme.colorScheme.onSurfaceVariantActions
                        )
                    },
                    onClick = { activeSubmenu = SemesterMenuLevel.KIND }
                )
            }

            if (showReturnCurrent && onReturnCurrent != null) {
                HorizontalDivider(color = MiuixTheme.colorScheme.dividerLine)
                AppDropdownMenuItem(
                    text = "返回当前学生课表",
                    textColor = MiuixTheme.colorScheme.primary,
                    enabled = enabled,
                    onClick = { closeAll(); onReturnCurrent() }
                )
            }
        }

        if (extraContent != null) {
            HorizontalDivider(color = MiuixTheme.colorScheme.dividerLine)
            extraContent(this)
        }
    }

    AppDropdownMenu(
        expanded = expanded && activeSubmenu != null,
        onDismissRequest = closeAll,
        alignment = PopupPositionProvider.Align.Start,
        maxHeight = 420.dp
    ) {
        when (renderedSubmenu) {
            SemesterMenuLevel.STANDALONE -> {
                AppDropdownMenuItem(
                    text = "学期",
                    leadingIcon = {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            "返回",
                            Modifier.size(18.dp),
                            tint = MiuixTheme.colorScheme.onSurface
                        )
                    },
                    onClick = { activeSubmenu = null }
                )
                HorizontalDivider(color = MiuixTheme.colorScheme.dividerLine)
                semesters.forEach { semester ->
                    val isSelected = semester.id == selectedId
                    AppDropdownMenuItem(
                        text = semester.name,
                        enabled = enabled,
                        selected = isSelected,
                        trailingIcon = if (isSelected) ({
                            Icon(Icons.Default.Check, null, Modifier.size(18.dp), tint = MiuixTheme.colorScheme.primary)
                        }) else null,
                        onClick = {
                            closeAll()
                            onSelect(semester)
                        }
                    )
                }
            }
            SemesterMenuLevel.YEAR -> {
                AppDropdownMenuItem(
                    text = "学年",
                    leadingIcon = {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            "返回",
                            Modifier.size(18.dp),
                            tint = MiuixTheme.colorScheme.onSurface
                        )
                    },
                    onClick = { activeSubmenu = null }
                )
                HorizontalDivider(color = MiuixTheme.colorScheme.dividerLine)
                hierarchy.years.forEach { year ->
                    val isSelected = year == hierarchy.selectedYear
                    AppDropdownMenuItem(
                        text = "${year}学年",
                        enabled = enabled,
                        selected = isSelected,
                        trailingIcon = if (isSelected) ({
                            Icon(Icons.Default.Check, null, Modifier.size(18.dp), tint = MiuixTheme.colorScheme.primary)
                        }) else null,
                        onClick = {
                            closeAll()
                            hierarchy.pickYear(year)?.let(onSelect)
                        }
                    )
                }
            }
            SemesterMenuLevel.TERM -> {
                AppDropdownMenuItem(
                    text = "学期",
                    leadingIcon = {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            "返回",
                            Modifier.size(18.dp),
                            tint = MiuixTheme.colorScheme.onSurface
                        )
                    },
                    onClick = { activeSubmenu = null }
                )
                HorizontalDivider(color = MiuixTheme.colorScheme.dividerLine)
                hierarchy.termsFor(hierarchy.selectedYear).forEach { term ->
                    val isSelected = term == hierarchy.selectedTerm
                    AppDropdownMenuItem(
                        text = term,
                        enabled = enabled,
                        selected = isSelected,
                        trailingIcon = if (isSelected) ({
                            Icon(Icons.Default.Check, null, Modifier.size(18.dp), tint = MiuixTheme.colorScheme.primary)
                        }) else null,
                        onClick = {
                            closeAll()
                            hierarchy.pickTerm(term)?.let(onSelect)
                        }
                    )
                }
            }
            SemesterMenuLevel.KIND -> {
                AppDropdownMenuItem(
                    text = "课表类型",
                    leadingIcon = {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            "返回",
                            Modifier.size(18.dp),
                            tint = MiuixTheme.colorScheme.onSurface
                        )
                    },
                    onClick = { activeSubmenu = null }
                )
                HorizontalDivider(color = MiuixTheme.colorScheme.dividerLine)
                com.xatune.app.model.TableKind.entries.forEach { kind ->
                    val isSelected = kind == selectedKind
                    AppDropdownMenuItem(
                        text = kind.title,
                        enabled = enabled,
                        selected = isSelected,
                        trailingIcon = if (isSelected) ({
                            Icon(Icons.Default.Check, null, Modifier.size(18.dp), tint = MiuixTheme.colorScheme.primary)
                        }) else null,
                        onClick = {
                            closeAll()
                            onSelectKind?.invoke(kind)
                        }
                    )
                }
            }
            else -> Unit
        }
    }
}
