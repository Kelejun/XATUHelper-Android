package com.xatune.app.ui

import android.graphics.Color as AndroidColor
import android.os.Build
import android.view.WindowManager
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat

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
        val slideProgress = remember { Animatable(0f) }
        val alphaProgress = remember { Animatable(0f) }
        val spatialSpec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
        val effectsSpec = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
        LaunchedEffect(Unit) {
            withFrameNanos { }
            slideProgress.animateTo(1f, spatialSpec)
        }
        LaunchedEffect(Unit) {
            withFrameNanos { }
            alphaProgress.animateTo(1f, effectsSpec)
        }
        Box(modifier.fillMaxSize().graphicsLayer {
            alpha = alphaProgress.value.coerceIn(0f, 1f)
            translationX = direction * 24.dp.toPx() * (1f - slideProgress.value)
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
 * Binds hardware-accelerated Android Window enter/exit animations (RenderThread) to a Dialog
 * and synchronizes edge-to-edge transparent system bars and icon polarity so the status bar
 * never flickers when full-screen dialogs open or close.
 */
@Composable internal fun ApplyDialogTransition(darkSystemIcons: Boolean? = null) {
    val view = LocalView.current
    val resolvedDarkIcons = darkSystemIcons ?: !isSystemInDarkTheme()
    SideEffect {
        val window = (view.parent as? DialogWindowProvider)?.window ?: return@SideEffect
        window.setWindowAnimations(com.xatune.app.R.style.XatuneDialogAnimation)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        @Suppress("DEPRECATION")
        window.clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS)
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
@Composable internal fun Reveal(visible: Boolean, content: @Composable () -> Unit) {
    AnimatedVisibility(visible,
        enter = fadeIn(tween(AppMotion.EnterMillis)) + expandVertically(tween(AppMotion.EnterMillis, easing = AppMotion.Easing)),
        exit = fadeOut(tween(AppMotion.ExitMillis)) + shrinkVertically(tween(AppMotion.EnterMillis, easing = AppMotion.Easing))) {
        Column { content() }
    }
}

/** MD3E spatial expand/collapse transition for inline detail sections. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable internal fun ExpressiveExpandVisibility(
    visible: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable AnimatedVisibilityScope.() -> Unit
) {
    val spatial = MaterialTheme.motionScheme.defaultSpatialSpec<IntSize>()
    val effects = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    val fastEffects = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = expandVertically(animationSpec = spatial) + fadeIn(animationSpec = effects),
        exit = shrinkVertically(animationSpec = spatial) + fadeOut(animationSpec = fastEffects),
        content = content
    )
}

/** Rotating disclosure chevron driven by MD3E fast spatial spring. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable internal fun ExpressiveChevron(
    expanded: Boolean,
    modifier: Modifier = Modifier,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant
) {
    val rotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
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
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable internal fun ExpressiveCheckCircle(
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
        animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "checkCircleBg"
    )
    val borderColor by animateColorAsState(
        targetValue = if (checked) resolvedTint else resolvedTint.copy(alpha = 0.65f),
        animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "checkCircleBorder"
    )
    val scale by animateFloatAsState(
        targetValue = if (checked) 1.0f else 0.94f,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "checkCircleScale"
    )
    val checkAlpha by animateFloatAsState(
        targetValue = if (checked) 1f else 0f,
        animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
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
