package com.xatune.app.ui

import android.graphics.Color as AndroidColor
import android.os.Build
import android.view.WindowManager
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
import top.yukonga.miuix.kmp.basic.ProgressIndicatorDefaults
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Finite Compose animations inherit Android's animator duration scale, including zero. */
object AppMotion {
    const val EnterMillis = 260
    const val ExitMillis = 140
    val Easing = CubicBezierEasing(.2f, 0f, 0f, 1f)
    val FastSpatialFloat: FiniteAnimationSpec<Float> = spring(dampingRatio = 0.86f, stiffness = 520f)
    val DefaultSpatialFloat: FiniteAnimationSpec<Float> = spring(dampingRatio = 0.88f, stiffness = 380f)
    val DefaultSpatialIntSize: FiniteAnimationSpec<IntSize> = spring(dampingRatio = 0.9f, stiffness = 380f)
    val DefaultSpatialIntOffset: FiniteAnimationSpec<IntOffset> = spring(dampingRatio = 0.9f, stiffness = 380f)
    val DefaultEffectsFloat: FiniteAnimationSpec<Float> = tween(180, easing = Easing)
    val FastEffectsFloat: FiniteAnimationSpec<Float> = tween(120, easing = Easing)
}

/**
 * Retains scroll positions across secondary page navigation so returning to a parent page
 * restores its prior scroll offset while popping a child page clears the child's entry.
 */
class ScrollPositionStore {
    private val lazyPositions = mutableMapOf<String, Pair<Int, Int>>()
    private val scrollValues = mutableMapOf<String, Int>()

    fun getLazy(key: String): Pair<Int, Int> = lazyPositions[key] ?: (0 to 0)
    fun saveLazy(key: String, index: Int, offset: Int) {
        lazyPositions[key] = index to offset
    }

    fun getScroll(key: String): Int = scrollValues[key] ?: 0
    fun saveScroll(key: String, value: Int) {
        scrollValues[key] = value
    }

    fun clear(key: String) {
        lazyPositions.remove(key)
        scrollValues.remove(key)
    }

    fun clearPrefix(prefix: String) {
        lazyPositions.keys.removeAll { it.startsWith(prefix) }
        scrollValues.keys.removeAll { it.startsWith(prefix) }
    }
}

val LocalScrollPositionStore = staticCompositionLocalOf { ScrollPositionStore() }

@Composable
internal fun rememberPersistedLazyListState(key: String): LazyListState {
    val store = LocalScrollPositionStore.current
    val initial = remember(store, key) { store.getLazy(key) }
    val state = remember(store, key) {
        LazyListState(
            firstVisibleItemIndex = initial.first,
            firstVisibleItemScrollOffset = initial.second
        )
    }
    DisposableEffect(store, key, state) {
        onDispose {
            store.saveLazy(key, state.firstVisibleItemIndex, state.firstVisibleItemScrollOffset)
        }
    }
    return state
}

@Composable
internal fun rememberPersistedScrollState(key: String): ScrollState {
    val store = LocalScrollPositionStore.current
    val initial = remember(store, key) { store.getScroll(key) }
    val state = remember(store, key) { ScrollState(initial = initial) }
    DisposableEffect(store, key, state) {
        onDispose {
            store.saveScroll(key, state.value)
        }
    }
    return state
}

/**
 * Animate only the entering page. The previous page is disposed immediately, so WebViews,
 * location/file callbacks and back handlers are never duplicated during navigation.
 */
@Composable
internal fun <T> ScreenTransition(
    target: T,
    modifier: Modifier = Modifier,
    direction: Int = 1,
    content: @Composable (T) -> Unit
) {
    key(target) {
        val slideProgress = remember { Animatable(0f) }
        val alphaProgress = remember { Animatable(0f) }
        LaunchedEffect(Unit) {
            withFrameNanos { }
            slideProgress.animateTo(1f, AppMotion.DefaultSpatialFloat)
        }
        LaunchedEffect(Unit) {
            withFrameNanos { }
            alphaProgress.animateTo(1f, AppMotion.DefaultEffectsFloat)
        }
        Box(
            modifier.fillMaxSize().graphicsLayer {
                alpha = alphaProgress.value.coerceIn(0f, 1f)
                translationX = direction * 24.dp.toPx() * (1f - slideProgress.value)
            }
        ) { content(target) }
    }
}

/**
 * Smooth fade-through transition for primary tabs and in-screen segmented tabs.
 */
@Composable
internal fun <T> ExpressiveTabContent(
    targetState: T,
    modifier: Modifier = Modifier,
    label: String = "expressiveTabContent",
    content: @Composable (T) -> Unit
) {
    AnimatedContent(
        targetState = targetState,
        modifier = modifier,
        transitionSpec = {
            (fadeIn(AppMotion.DefaultEffectsFloat) + scaleIn(initialScale = 0.985f, animationSpec = AppMotion.FastSpatialFloat)) togetherWith
                fadeOut(AppMotion.FastEffectsFloat)
        },
        label = label
    ) { state ->
        content(state)
    }
}

/**
 * Lazy-mounts each tab on first visit and keeps visited tabs alive in composition across
 * switches. Inactive settled tabs are neither measured nor placed (zero draw, touch, or
 * semantics overhead), while transitions use a lightweight GPU-only cross-fade without
 * rescaling offscreen backdrop layers.
 */
@Composable
internal fun <T> CachedTabHost(
    targetState: T,
    resetKey: Any? = Unit,
    modifier: Modifier = Modifier,
    backgroundColor: Color = MiuixTheme.colorScheme.surface,
    content: @Composable (state: T, isActive: Boolean) -> Unit
) {
    val visited = remember(resetKey) { mutableStateListOf(targetState) }
    if (targetState !in visited) {
        visited.add(targetState)
    }

    var settledState by remember(resetKey) { mutableStateOf(targetState) }
    var outgoingState by remember(resetKey) { mutableStateOf<T?>(null) }
    val enterAlpha = remember(resetKey) { Animatable(1f) }

    LaunchedEffect(resetKey, targetState) {
        if (settledState != targetState) {
            outgoingState = settledState
            enterAlpha.snapTo(0f)
            settledState = targetState
            enterAlpha.animateTo(1f, tween(130, easing = AppMotion.Easing))
            outgoingState = null
        }
    }

    // While targetState just changed and LaunchedEffect has not started yet,
    // keep settledState visible underneath and hold targetState at alpha 0f to prevent a 1-frame flash.
    val activeOutgoing = outgoingState ?: settledState.takeIf { it != targetState }
    val orderedVisited = visited.toList()

    Layout(
        modifier = modifier,
        content = {
            orderedVisited.forEach { tabKey ->
                key(tabKey) {
                    val isActive = tabKey == targetState
                    val isFadingIn = isActive && activeOutgoing != null
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .then(
                                if (isFadingIn) {
                                    Modifier
                                        .background(backgroundColor)
                                        .graphicsLayer {
                                            alpha = if (settledState == targetState) enterAlpha.value else 0f
                                        }
                                } else {
                                    Modifier
                                }
                            )
                            .then(if (!isActive) Modifier.clearAndSetSemantics { } else Modifier)
                    ) {
                        content(tabKey, isActive)
                    }
                }
            }
        }
    ) { measurables, constraints ->
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val childConstraints = constraints.copy(minWidth = width, minHeight = height)
        var outgoingPlaceable: Placeable? = null
        var activePlaceable: Placeable? = null

        orderedVisited.forEachIndexed { index, tabKey ->
            if (index >= measurables.size) return@forEachIndexed
            when (tabKey) {
                targetState -> activePlaceable = measurables[index].measure(childConstraints)
                activeOutgoing -> outgoingPlaceable = measurables[index].measure(childConstraints)
                // Inactive & settled tabs: skip measure & place completely.
            }
        }

        layout(width, height) {
            outgoingPlaceable?.placeRelative(0, 0)
            activePlaceable?.placeRelative(0, 0)
        }
    }
}

/**
 * Binds hardware-accelerated Android Window enter/exit animations (RenderThread) to a Dialog
 * and synchronizes edge-to-edge transparent system bars and icon polarity so the status bar
 * never flickers when full-screen dialogs open or close.
 */
@Composable
internal fun ApplyDialogTransition(darkSystemIcons: Boolean? = null) {
    val view = LocalView.current
    val resolvedDarkIcons = darkSystemIcons ?: !isSystemInDarkTheme()
    SideEffect {
        val window = (view.parent as? DialogWindowProvider)?.window ?: return@SideEffect
        window.setWindowAnimations(com.xatune.app.R.style.XatuneDialogAnimation)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        @Suppress("DEPRECATION")
        window.clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            @Suppress("DEPRECATION")
            window.statusBarColor = AndroidColor.TRANSPARENT
            @Suppress("DEPRECATION")
            window.navigationBarColor = AndroidColor.TRANSPARENT
        }
        val controller = WindowInsetsControllerCompat(window, view)
        controller.isAppearanceLightStatusBars = resolvedDarkIcons
        controller.isAppearanceLightNavigationBars = resolvedDarkIcons
    }
}

/** Used inside finite-height columns; outgoing progress/content collapses smoothly. */
@Composable
internal fun Reveal(visible: Boolean, content: @Composable () -> Unit) {
    AnimatedVisibility(
        visible,
        enter = fadeIn(tween(AppMotion.EnterMillis)) + expandVertically(tween(AppMotion.EnterMillis, easing = AppMotion.Easing)),
        exit = fadeOut(tween(AppMotion.ExitMillis)) + shrinkVertically(tween(AppMotion.EnterMillis, easing = AppMotion.Easing))
    ) {
        Column { content() }
    }
}

/** Spatial expand/collapse transition for inline detail sections. */
@Composable
internal fun ExpressiveExpandVisibility(
    visible: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable AnimatedVisibilityScope.() -> Unit
) {
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = expandVertically(animationSpec = AppMotion.DefaultSpatialIntSize) + fadeIn(animationSpec = AppMotion.DefaultEffectsFloat),
        exit = shrinkVertically(animationSpec = AppMotion.DefaultSpatialIntSize) + fadeOut(animationSpec = AppMotion.FastEffectsFloat),
        content = content
    )
}

/** Rotating disclosure chevron driven by spring motion. */
@Composable
internal fun ExpressiveChevron(
    expanded: Boolean,
    modifier: Modifier = Modifier,
    tint: Color = MiuixTheme.colorScheme.onSurfaceVariantSummary
) {
    val rotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = AppMotion.FastSpatialFloat,
        label = "expressiveChevronRotation"
    )
    Icon(
        imageVector = Icons.Default.KeyboardArrowDown,
        contentDescription = if (expanded) "收起" else "展开",
        tint = tint,
        modifier = modifier
            .size(20.dp)
            .graphicsLayer { rotationZ = rotation }
    )
}

/**
 * Circular completion control with spring bounce and subtle haptic feedback.
 * Visual circle is 24dp inside a 36dp minimum touch target.
 */
@Composable
internal fun ExpressiveCheckCircle(
    checked: Boolean,
    tint: Color,
    onToggle: () -> Unit,
    contentDescription: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val haptic = LocalHapticFeedback.current
    val resolvedTint = rememberHarmonizedSemantic(tint)
    val bgColor by animateColorAsState(
        targetValue = if (checked) resolvedTint else Color.Transparent,
        animationSpec = tween(140, easing = AppMotion.Easing),
        label = "checkCircleBg"
    )
    val borderColor by animateColorAsState(
        targetValue = if (checked) resolvedTint else resolvedTint.copy(alpha = 0.65f),
        animationSpec = tween(140, easing = AppMotion.Easing),
        label = "checkCircleBorder"
    )
    val scale by animateFloatAsState(
        targetValue = if (checked) 1.0f else 0.94f,
        animationSpec = AppMotion.FastSpatialFloat,
        label = "checkCircleScale"
    )
    val checkAlpha by animateFloatAsState(
        targetValue = if (checked) 1f else 0f,
        animationSpec = AppMotion.FastEffectsFloat,
        label = "checkIconAlpha"
    )
    Box(
        modifier = modifier
            .size(36.dp)
            .clip(CircleShape)
            .clickable(
                enabled = enabled,
                role = Role.Checkbox,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onToggle()
                }
            )
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(24.dp)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .clip(CircleShape)
                .background(bgColor)
                .border(width = 1.8.dp, color = borderColor, shape = CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.Check,
                contentDescription = null,
                tint = resolvedTint.contrastOnColor(),
                modifier = Modifier
                    .size(15.dp)
                    .graphicsLayer { alpha = checkAlpha }
            )
        }
    }
}

@Composable
internal fun LoadingProgress(visible: Boolean) {
    Reveal(visible) {
        LinearProgressIndicator(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
            height = 4.dp
        )
    }
}

/**
 * Subtle spring press-scale feedback for interactive cards and pills.
 */
internal fun Modifier.expressivePressScale(
    interactionSource: MutableInteractionSource,
    enabled: Boolean = true,
    pressedScale: Float = 0.985f
): Modifier = composed {
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (enabled && pressed) pressedScale else 1f,
        animationSpec = AppMotion.FastSpatialFloat,
        label = "expressivePressScale"
    )
    this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/**
 * Miuix determinate linear progress bar.
 */
@Composable
internal fun ExpressiveLinearProgress(
    progress: () -> Float,
    modifier: Modifier = Modifier,
    color: Color = MiuixTheme.colorScheme.primary,
    trackColor: Color = color.copy(alpha = 0.16f)
) {
    LinearProgressIndicator(
        progress = progress().coerceIn(0f, 1f),
        modifier = modifier,
        colors = ProgressIndicatorDefaults.progressIndicatorColors(
            foregroundColor = color,
            backgroundColor = trackColor
        ),
        height = 4.dp
    )
}
