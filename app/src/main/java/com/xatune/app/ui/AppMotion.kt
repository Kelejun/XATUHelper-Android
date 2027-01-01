package com.xatune.app.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp

/** Finite Compose animations inherit Android's animator duration scale, including zero. */
object AppMotion {
    const val EnterMillis = 280
    const val ExitMillis = 140
    val Easing = CubicBezierEasing(.2f, 0f, 0f, 1f)
}

/**
 * Animate only the entering page. The previous page is disposed immediately, so WebViews,
 * location/file callbacks and back handlers are never duplicated during navigation.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable internal fun <T> ScreenTransition(target: T, modifier: Modifier = Modifier, direction: Int = 1, content: @Composable (T) -> Unit) {
    key(target) {
        val progress = remember { Animatable(0f) }
        val spatialSpec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
        LaunchedEffect(Unit) { progress.animateTo(1f, spatialSpec) }
        Box(modifier.fillMaxSize().graphicsLayer {
            alpha = progress.value.coerceIn(0f, 1f)
            translationX = direction * 20.dp.toPx() * (1f - progress.value)
        }) { content(target) }
    }
}

/**
 * Material 3 Expressive fade-through transition for primary tabs and in-screen segmented tabs.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable internal fun <T> ExpressiveTabContent(
    targetState: T,
    modifier: Modifier = Modifier,
    label: String = "expressiveTabContent",
    content: @Composable (T) -> Unit
) {
    val enterFade = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    val enterScale = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
    val exitFade = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    AnimatedContent(
        targetState = targetState,
        modifier = modifier,
        transitionSpec = {
            (fadeIn(enterFade) + scaleIn(initialScale = 0.985f, animationSpec = enterScale)) togetherWith
                fadeOut(exitFade)
        },
        label = label
    ) { state ->
        content(state)
    }
}

/**
 * Smooth vertical lift + fade entrance wrapper for full-screen or custom Compose Dialogs.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable internal fun ExpressiveDialogContainer(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val progress = remember { Animatable(0f) }
    val spatialSpec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    LaunchedEffect(Unit) { progress.animateTo(1f, spatialSpec) }
    Box(
        modifier = modifier.graphicsLayer {
            alpha = progress.value.coerceIn(0f, 1f)
            translationY = 20.dp.toPx() * (1f - progress.value)
        },
        content = content
    )
}

/** Used inside finite-height columns; outgoing progress/content collapses smoothly. */
@Composable internal fun Reveal(visible: Boolean, content: @Composable () -> Unit) {
    AnimatedVisibility(visible,
        enter = fadeIn(tween(AppMotion.EnterMillis)) + expandVertically(tween(AppMotion.EnterMillis, easing = AppMotion.Easing)),
        exit = fadeOut(tween(AppMotion.ExitMillis)) + shrinkVertically(tween(AppMotion.EnterMillis, easing = AppMotion.Easing))) {
        Column { content() }
    }
}

@Composable internal fun LoadingProgress(visible: Boolean) {
    Reveal(visible) { LinearProgressIndicator(Modifier.fillMaxWidth()) }
}

/**
 * Subtle spring press-scale feedback using Material 3 Expressive fast spatial motion.
 * Intended to complement standard Material ripples rather than replace them.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
internal fun Modifier.expressivePressScale(
    interactionSource: MutableInteractionSource,
    enabled: Boolean = true,
    pressedScale: Float = 0.985f
): Modifier = composed {
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (enabled && pressed) pressedScale else 1f,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "expressivePressScale"
    )
    this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/**
 * Expressive wavy determinate linear progress bar (e.g. for active focus course cards).
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ExpressiveLinearProgress(
    progress: () -> Float,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    trackColor: Color = color.copy(alpha = 0.16f)
) {
    LinearWavyProgressIndicator(
        progress = progress,
        modifier = modifier,
        color = color,
        trackColor = trackColor
    )
}
