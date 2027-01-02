package com.xatune.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme
import com.xatune.app.model.HomeCardKind
import com.xatune.app.model.HomeCardLayoutConfig
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

@Composable
internal fun HomeCardSettingsScreen(
    isStandalone: Boolean,
    orderRaw: String,
    hiddenRaw: String,
    onSaveOrder: (List<HomeCardKind>) -> Unit,
    onSaveHidden: (Set<HomeCardKind>) -> Unit,
    onReset: () -> Unit,
    onBack: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val dark = isSystemInDarkTheme()
    val hiddenSet = remember(hiddenRaw) { HomeCardLayoutConfig.resolvedHidden(hiddenRaw) }
    val defaultVisible = remember(isStandalone) {
        HomeCardKind.entries.filter { it.isAvailable(isStandalone) }
    }

    var visibleCards by remember(orderRaw, isStandalone) {
        mutableStateOf(
            HomeCardLayoutConfig.resolvedOrder(orderRaw)
                .filter { it.isAvailable(isStandalone) }
        )
    }

    fun persistVisibleOrder(nextVisible: List<HomeCardKind>) {
        val fullOrder = HomeCardLayoutConfig.resolvedOrder(orderRaw)
        val merged = HomeCardLayoutConfig.mergeVisibleOrder(
            fullOrder = fullOrder,
            visibleOrder = nextVisible,
            standaloneMode = isStandalone
        )
        onSaveOrder(merged)
    }

    fun moveCard(fromIndex: Int, toIndex: Int) {
        if (fromIndex == toIndex || fromIndex !in visibleCards.indices || toIndex !in visibleCards.indices) return
        val next = visibleCards.toMutableList().apply {
            add(toIndex, removeAt(fromIndex))
        }
        visibleCards = next
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        persistVisibleOrder(next)
    }

    val isCustomized = visibleCards != defaultVisible || defaultVisible.any { it in hiddenSet }
    val lazyListState = rememberLazyListState()
    val reorderableState = rememberReorderableLazyListState(lazyListState) { from, to ->
        val fromKey = from.key as? String ?: return@rememberReorderableLazyListState
        val toKey = to.key as? String ?: return@rememberReorderableLazyListState
        val fromIndex = visibleCards.indexOfFirst { it.wireId == fromKey }
        val toIndex = visibleCards.indexOfFirst { it.wireId == toKey }
        if (fromIndex != -1 && toIndex != -1 && fromIndex != toIndex) {
            val next = visibleCards.toMutableList().apply {
                add(toIndex, removeAt(fromIndex))
            }
            visibleCards = next
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }

    val scrollBehavior = MiuixScrollBehavior()
    Scaffold(
        topBar = {
            TopAppBar(
                title = "首页卡片",
                navigationIcon = { AppBackIconButton(onClick = onBack) },
                scrollBehavior = scrollBehavior
            )
        }
    ) { innerPadding ->
        ResponsiveWidthBox(
            maxWidth = 840.dp,
            modifier = Modifier
                .padding(innerPadding)
                .fillMaxSize()
        ) {
            LazyColumn(
                state = lazyListState,
                modifier = Modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item(key = "header") {
                    SmallTitle(
                        text = "显示与排序",
                        insideMargin = PaddingValues(start = 12.dp, top = 4.dp, bottom = 4.dp)
                    )
                }

                itemsIndexed(visibleCards, key = { _, card -> card.wireId }) { index, card ->
                    ReorderableItem(reorderableState, key = card.wireId) { isDragging ->
                        val isEnabled = card !in hiddenSet
                        val bgColor by animateColorAsState(
                            targetValue = if (isDragging) {
                                MiuixTheme.colorScheme.surfaceContainerHighest
                            } else {
                                MiuixTheme.colorScheme.surfaceContainer
                            },
                            label = "homeCardRowBg"
                        )
                        val scale by animateFloatAsState(
                            targetValue = if (isDragging) 1.015f else 1f,
                            label = "homeCardRowScale"
                        )

                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .graphicsLayer {
                                    scaleX = scale
                                    scaleY = scale
                                },
                            shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
                            color = bgColor
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .draggableHandle(
                                            onDragStarted = {
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            },
                                            onDragStopped = {
                                                persistVisibleOrder(visibleCards)
                                            }
                                        )
                                        .semantics {
                                            contentDescription = "拖动调整 ${card.title} 顺序"
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.DragHandle,
                                        contentDescription = null,
                                        tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }

                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        SemanticIconBadge(
                                            icon = homeCardIcon(card),
                                            tint = homeCardTint(card, dark),
                                            size = 36.dp,
                                            iconSize = 20.dp,
                                            cornerRadius = 10.dp,
                                            modifier = Modifier.graphicsLayer { alpha = if (isEnabled) 1f else 0.45f }
                                        )
                                        Text(
                                            text = card.title,
                                            style = MiuixTheme.textStyles.headline1,
                                            fontWeight = FontWeight.Medium,
                                            color = if (isEnabled) {
                                                MiuixTheme.colorScheme.onSurface
                                            } else {
                                                MiuixTheme.colorScheme.onSurfaceVariantSummary
                                            },
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Switch(
                                            checked = isEnabled,
                                            onCheckedChange = { checked ->
                                                val nextHidden = hiddenSet.toMutableSet()
                                                if (checked) nextHidden.remove(card) else nextHidden.add(card)
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                onSaveHidden(nextHidden)
                                            }
                                        )
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = card.subtitle,
                                            style = MiuixTheme.textStyles.footnote1,
                                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(0.dp)
                                        ) {
                                            val canUp = index > 0
                                            val canDown = index < visibleCards.lastIndex
                                            Box(
                                                modifier = Modifier
                                                    .size(36.dp)
                                                    .clip(CircleShape)
                                                    .clickable(
                                                        enabled = canUp,
                                                        role = Role.Button,
                                                        onClick = { moveCard(index, index - 1) }
                                                    )
                                                    .semantics { contentDescription = "上移 ${card.title}" },
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.KeyboardArrowUp,
                                                    contentDescription = null,
                                                    tint = MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = if (canUp) 1f else 0.32f),
                                                    modifier = Modifier.size(20.dp)
                                                )
                                            }
                                            Box(
                                                modifier = Modifier
                                                    .size(36.dp)
                                                    .clip(CircleShape)
                                                    .clickable(
                                                        enabled = canDown,
                                                        role = Role.Button,
                                                        onClick = { moveCard(index, index + 1) }
                                                    )
                                                    .semantics { contentDescription = "下移 ${card.title}" },
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.KeyboardArrowDown,
                                                    contentDescription = null,
                                                    tint = MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = if (canDown) 1f else 0.32f),
                                                    modifier = Modifier.size(20.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                item(key = "footer") {
                    Text(
                        text = "可拖动把手或使用上下箭头调整顺序，关闭后对应内容将从首页隐藏。关闭「当前 / 下一节课」时，对应课程仍会在日程卡片中显示。",
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 4.dp)
                    )
                }

                if (isCustomized) {
                    item(key = "reset") {
                        Spacer(Modifier.height(10.dp))
                        ContentCard(
                            modifier = Modifier.fillMaxWidth(),
                            tint = MiuixTheme.colorScheme.primary,
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onReset()
                            }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp, vertical = 14.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.RestartAlt,
                                    contentDescription = null,
                                    tint = MiuixTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "恢复默认",
                                    style = MiuixTheme.textStyles.body2,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MiuixTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun homeCardIcon(kind: HomeCardKind): ImageVector = when (kind) {
    HomeCardKind.FOCUS_COURSE -> Icons.Default.Schedule
    HomeCardKind.TODAY_SCHEDULE -> Icons.Default.CalendarToday
    HomeCardKind.UPCOMING_DEADLINES -> Icons.Default.Checklist
    HomeCardKind.ELECTRICITY -> Icons.Default.Bolt
    HomeCardKind.HOLIDAY -> Icons.Default.WbSunny
    HomeCardKind.NEXT_EXAM -> Icons.Default.Description
}

private fun homeCardTint(kind: HomeCardKind, dark: Boolean): Color = when (kind) {
    HomeCardKind.FOCUS_COURSE -> CampusSemanticColors.course(dark)
    HomeCardKind.TODAY_SCHEDULE -> CampusSemanticColors.course(dark)
    HomeCardKind.UPCOMING_DEADLINES -> CampusSemanticColors.deadline(dark)
    HomeCardKind.ELECTRICITY -> CampusSemanticColors.electricity(dark)
    HomeCardKind.HOLIDAY -> CampusSemanticColors.holiday(dark)
    HomeCardKind.NEXT_EXAM -> CampusSemanticColors.exam(dark)
}
