package com.xatune.app.ui

import android.content.Context
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.xatune.app.data.AppColorSource
import com.xatune.app.data.AppPaletteStyle
import com.xatune.app.data.AppThemeConfig
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.Colors
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeColorSpec
import top.yukonga.miuix.kmp.theme.ThemeController
import top.yukonga.miuix.kmp.theme.ThemePaletteStyle

val LocalUnifiedPrimaryStyle = compositionLocalOf { false }
val LocalBroadUnifiedStyle = compositionLocalOf { false }
val LocalSingleLayerIcons = compositionLocalOf { false }

internal fun AppPaletteStyle.toMiuixPaletteStyle(): ThemePaletteStyle = when (this) {
    AppPaletteStyle.TONAL_SPOT -> ThemePaletteStyle.TonalSpot
    AppPaletteStyle.VIBRANT -> ThemePaletteStyle.Vibrant
    AppPaletteStyle.EXPRESSIVE -> ThemePaletteStyle.Expressive
    AppPaletteStyle.NEUTRAL -> ThemePaletteStyle.Neutral
}

@Composable
fun HelperTheme(
    darkTheme: Boolean? = null,
    themeConfig: AppThemeConfig = AppThemeConfig.defaultForSdk(),
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val dark = darkTheme ?: isSystemInDarkTheme()
    val supportsSystemDynamic = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val effective = remember(themeConfig, supportsSystemDynamic) {
        themeConfig.normalized(supportsSystemDynamic)
    }
    val miuixStyle = effective.paletteStyle.toMiuixPaletteStyle()
    val seedColor = remember(context, configuration, effective, supportsSystemDynamic) {
        if (supportsSystemDynamic && effective.source == AppColorSource.SYSTEM) {
            systemColorOrNull(context, android.R.color.system_accent1_500) ?: Color(effective.seedArgb)
        } else {
            Color(effective.seedArgb)
        }
    }
    val controller = remember(dark, seedColor, miuixStyle) {
        ThemeController(
            colorSchemeMode = if (dark) ColorSchemeMode.MonetDark else ColorSchemeMode.MonetLight,
            keyColor = seedColor,
            colorSpec = ThemeColorSpec.Spec2021,
            paletteStyle = miuixStyle
        )
    }
    val template = controller.currentColors()
    val tintedBackground = if (dark) effective.tintedDarkBackground else effective.tintedLightBackground
    val tintedPanels = if (dark) effective.tintedDarkPanels else effective.tintedLightPanels
    val colors = remember(context, configuration, dark, effective, template) {
        if (supportsSystemDynamic &&
            effective.source == AppColorSource.SYSTEM &&
            effective.paletteStyle == AppPaletteStyle.TONAL_SPOT
        ) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                applyAndroid34SystemColors(context, template, dark, tintedBackground, tintedPanels)
            } else {
                applyAndroid31SystemColors(context, template, dark, tintedBackground, tintedPanels)
            }
        } else {
            harmonizeMonetSurfaceHierarchy(
                template,
                dark,
                tintedBackground = tintedBackground,
                tintedPanels = tintedPanels
            )
        }
    }
    CompositionLocalProvider(
        LocalUnifiedPrimaryStyle provides effective.unifiedPrimaryStyle,
        LocalBroadUnifiedStyle provides (effective.unifiedPrimaryStyle && effective.broadUnifiedStyle),
        LocalSingleLayerIcons provides effective.singleLayerIcons
    ) {
        MiuixTheme(colors = colors, content = content)
    }
}

/**
 * Aligns Miuix surface slots with Material 3 Monet layering:
 * - Light mode: page canvas (`surface`/`background`) uses the softly tinted container tone (~94)
 *   so wallpaper/seed color is clearly visible instead of pure white, while cards (`surfaceContainer`)
 *   lift to a brighter clean surface (~98–99).
 * - Dark mode: page canvas stays a deep tinted dark tone (~6–8) with elevated tinted cards (~13–16).
 */
internal fun harmonizeMonetSurfaceHierarchy(
    base: Colors,
    dark: Boolean,
    tintedBackground: Boolean = true,
    tintedPanels: Boolean = true,
    lightCanvasOverride: Color? = null,
    lightCardOverride: Color? = null,
    lightHighOverride: Color? = null,
    lightHighestOverride: Color? = null,
    darkCanvasOverride: Color? = null,
    darkCardOverride: Color? = null,
    darkHighOverride: Color? = null,
    darkHighestOverride: Color? = null
): Colors {
    return if (!dark) {
        val tintedSeed = lerp(base.primary, base.primaryContainer, 0.55f)
        val rawCanvas = lightCanvasOverride ?: base.surfaceContainer
        val canvas = if (tintedBackground) {
            if (tintedPanels) {
                if (rawCanvas.luminanceApprox() > 0.93f) {
                    lerp(base.surfaceContainerHigh, tintedSeed, 0.12f)
                } else {
                    lerp(rawCanvas, tintedSeed, 0.06f)
                }
            } else {
                if (rawCanvas.luminanceApprox() > 0.94f) {
                    lerp(base.surfaceContainerHigh, lerp(base.primary, base.secondaryContainer, 0.55f), 0.08f)
                } else {
                    rawCanvas
                }
            }
        } else {
            Color(0xFFF3F4F6)
        }
        val card = if (tintedPanels) {
            val softTint = lerp(base.primaryContainer, Color.White, 0.56f)
            val baseCard = lightCardOverride ?: Color.White
            val blended = lerp(baseCard, softTint, 0.52f)
            if (blended.luminanceApprox() <= canvas.luminanceApprox() + 0.025f) {
                lerp(Color.White, softTint, 0.48f)
            } else {
                blended
            }
        } else {
            Color.White
        }
        val high = if (tintedPanels) (lightHighOverride ?: base.surfaceContainerHigh) else Color(0xFFEBECEF)
        val highest = if (tintedPanels) (lightHighestOverride ?: base.surfaceContainerHighest) else Color(0xFFE2E4E8)
        val secVariant = lerp(high, base.secondaryContainer, if (tintedPanels) 0.42f else 0.18f)
        val secContainer = if (base.secondaryContainer.isNearlyNeutralSameAs(base.surfaceContainer)) {
            lerp(base.primaryContainer, base.surfaceContainerHigh, 0.32f)
        } else {
            base.secondaryContainer
        }
        val softAccentContainer = lerp(base.primaryContainer, Color.White, 0.22f)
        base.copy(
            background = canvas,
            surface = canvas,
            surfaceVariant = canvas,
            surfaceContainer = card,
            surfaceContainerHigh = high,
            surfaceContainerHighest = highest,
            secondaryContainer = secContainer,
            secondaryContainerVariant = lerp(secContainer, high, 0.35f),
            secondaryVariant = secVariant,
            disabledSecondaryVariant = secVariant.copy(alpha = 0.55f),
            tertiaryContainer = softAccentContainer,
            onTertiaryContainer = base.onPrimaryContainer,
            tertiaryContainerVariant = base.primaryContainer,
            primaryVariant = base.primary
        )
    } else {
        val canvas = if (tintedBackground) (darkCanvasOverride ?: base.background) else Color(0xFF0B0C0E)
        val card = if (tintedPanels) {
            darkCardOverride ?: lerp(base.surfaceContainer, base.surfaceContainerHigh, 0.18f)
        } else {
            Color(0xFF1B1C1F)
        }
        val high = if (tintedPanels) (darkHighOverride ?: base.surfaceContainerHigh) else Color(0xFF25262A)
        val highest = if (tintedPanels) (darkHighestOverride ?: base.surfaceContainerHighest) else Color(0xFF303237)
        val secVariant = lerp(high, base.secondaryContainer, if (tintedPanels) 0.36f else 0.16f)
        val secContainer = if (base.secondaryContainer.isNearlyNeutralSameAs(base.surfaceContainer)) {
            lerp(base.primaryContainer, base.surfaceContainerHigh, 0.40f)
        } else {
            base.secondaryContainer
        }
        val darkAccentContainer = lerp(base.primaryContainer, high, 0.22f)
        base.copy(
            background = canvas,
            surface = canvas,
            surfaceVariant = canvas,
            surfaceContainer = card,
            surfaceContainerHigh = high,
            surfaceContainerHighest = highest,
            secondaryContainer = secContainer,
            secondaryContainerVariant = lerp(secContainer, high, 0.30f),
            secondaryVariant = secVariant,
            disabledSecondaryVariant = secVariant.copy(alpha = 0.5f),
            tertiaryContainer = darkAccentContainer,
            onTertiaryContainer = base.onPrimaryContainer,
            tertiaryContainerVariant = base.primaryContainer,
            primaryVariant = base.primary
        )
    }
}

@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
private fun applyAndroid34SystemColors(
    context: Context,
    template: Colors,
    dark: Boolean,
    tintedBackground: Boolean,
    tintedPanels: Boolean
): Colors {
    fun sys(resId: Int, fallback: Color): Color = systemColorOrNull(context, resId) ?: fallback
    val primary = sys(if (dark) android.R.color.system_primary_dark else android.R.color.system_primary_light, template.primary)
    val onPrimary = sys(if (dark) android.R.color.system_on_primary_dark else android.R.color.system_on_primary_light, template.onPrimary)
    val primaryContainer = sys(if (dark) android.R.color.system_primary_container_dark else android.R.color.system_primary_container_light, template.primaryContainer)
    val onPrimaryContainer = sys(if (dark) android.R.color.system_on_primary_container_dark else android.R.color.system_on_primary_container_light, template.onPrimaryContainer)
    val secondary = sys(if (dark) android.R.color.system_secondary_dark else android.R.color.system_secondary_light, template.secondary)
    val onSecondary = sys(if (dark) android.R.color.system_on_secondary_dark else android.R.color.system_on_secondary_light, template.onSecondary)
    val secondaryContainer = sys(if (dark) android.R.color.system_secondary_container_dark else android.R.color.system_secondary_container_light, template.secondaryContainer)
    val onSecondaryContainer = sys(if (dark) android.R.color.system_on_secondary_container_dark else android.R.color.system_on_secondary_container_light, template.onSecondaryContainer)
    val tertiaryContainer = sys(if (dark) android.R.color.system_tertiary_container_dark else android.R.color.system_tertiary_container_light, template.tertiaryContainer)
    val onTertiaryContainer = sys(if (dark) android.R.color.system_on_tertiary_container_dark else android.R.color.system_on_tertiary_container_light, template.onTertiaryContainer)
    val onSurface = sys(if (dark) android.R.color.system_on_surface_dark else android.R.color.system_on_surface_light, template.onSurface)
    val onSurfaceVariant = sys(if (dark) android.R.color.system_on_surface_variant_dark else android.R.color.system_on_surface_variant_light, template.onSurfaceVariantSummary)
    val outline = sys(if (dark) android.R.color.system_outline_dark else android.R.color.system_outline_light, template.outline)
    val outlineVariant = sys(if (dark) android.R.color.system_outline_variant_dark else android.R.color.system_outline_variant_light, template.dividerLine)

    val sysSurface = sys(if (dark) android.R.color.system_surface_dark else android.R.color.system_surface_light, template.surface)
    val sysLowest = sys(if (dark) android.R.color.system_surface_container_lowest_dark else android.R.color.system_surface_container_lowest_light, template.surfaceContainer)
    val sysContainer = sys(if (dark) android.R.color.system_surface_container_dark else android.R.color.system_surface_container_light, template.surfaceContainer)
    val sysHigh = sys(if (dark) android.R.color.system_surface_container_high_dark else android.R.color.system_surface_container_high_light, template.surfaceContainerHigh)
    val sysHighest = sys(if (dark) android.R.color.system_surface_container_highest_dark else android.R.color.system_surface_container_highest_light, template.surfaceContainerHighest)

    val merged = template.copy(
        primary = primary,
        onPrimary = onPrimary,
        primaryVariant = primary,
        onPrimaryVariant = onPrimary,
        primaryContainer = primaryContainer,
        onPrimaryContainer = onPrimaryContainer,
        secondary = secondary,
        onSecondary = onSecondary,
        secondaryContainer = secondaryContainer,
        onSecondaryContainer = onSecondaryContainer,
        tertiaryContainer = tertiaryContainer,
        onTertiaryContainer = onTertiaryContainer,
        onBackground = onSurface,
        onBackgroundVariant = onSurfaceVariant,
        onSurface = onSurface,
        onSurfaceSecondary = onSurfaceVariant,
        onSurfaceVariantSummary = onSurfaceVariant,
        onSurfaceVariantActions = onSurfaceVariant,
        disabledOnSurface = onSurface.copy(alpha = 0.38f),
        onSurfaceContainer = onSurface,
        onSurfaceContainerVariant = onSurfaceVariant,
        onSurfaceContainerHigh = onSurface,
        onSurfaceContainerHighest = onSurface,
        outline = outline,
        dividerLine = outlineVariant
    )
    return harmonizeMonetSurfaceHierarchy(
        base = merged,
        dark = dark,
        tintedBackground = tintedBackground,
        tintedPanels = tintedPanels,
        lightCanvasOverride = sysContainer,
        lightCardOverride = sysLowest,
        lightHighOverride = sysHigh,
        lightHighestOverride = sysHighest,
        darkCanvasOverride = sysSurface,
        darkCardOverride = sysContainer,
        darkHighOverride = sysHigh,
        darkHighestOverride = sysHighest
    )
}

@RequiresApi(Build.VERSION_CODES.S)
private fun applyAndroid31SystemColors(
    context: Context,
    template: Colors,
    dark: Boolean,
    tintedBackground: Boolean,
    tintedPanels: Boolean
): Colors {
    fun sys(resId: Int, fallback: Color): Color = systemColorOrNull(context, resId) ?: fallback
    val a1 = { shade: Int, fb: Color -> sys(shade, fb) }

    val primary = if (dark) a1(android.R.color.system_accent1_200, template.primary) else a1(android.R.color.system_accent1_600, template.primary)
    val onPrimary = if (dark) a1(android.R.color.system_accent1_800, template.onPrimary) else a1(android.R.color.system_accent1_0, template.onPrimary)
    val primaryContainer = if (dark) a1(android.R.color.system_accent1_700, template.primaryContainer) else a1(android.R.color.system_accent1_100, template.primaryContainer)
    val onPrimaryContainer = if (dark) a1(android.R.color.system_accent1_100, template.onPrimaryContainer) else a1(android.R.color.system_accent1_900, template.onPrimaryContainer)

    val secondary = if (dark) a1(android.R.color.system_accent2_200, template.secondary) else a1(android.R.color.system_accent2_600, template.secondary)
    val onSecondary = if (dark) a1(android.R.color.system_accent2_800, template.onSecondary) else a1(android.R.color.system_accent2_0, template.onSecondary)
    val secondaryContainer = if (dark) a1(android.R.color.system_accent2_700, template.secondaryContainer) else a1(android.R.color.system_accent2_100, template.secondaryContainer)
    val onSecondaryContainer = if (dark) a1(android.R.color.system_accent2_100, template.onSecondaryContainer) else a1(android.R.color.system_accent2_900, template.onSecondaryContainer)

    val tertiaryContainer = if (dark) a1(android.R.color.system_accent3_700, template.tertiaryContainer) else a1(android.R.color.system_accent3_100, template.tertiaryContainer)
    val onTertiaryContainer = if (dark) a1(android.R.color.system_accent3_100, template.onTertiaryContainer) else a1(android.R.color.system_accent3_900, template.onTertiaryContainer)

    val n1_0 = sys(android.R.color.system_neutral1_0, Color.White)
    val n1_50 = sys(android.R.color.system_neutral1_50, template.surface)
    val n1_100 = sys(android.R.color.system_neutral1_100, template.surfaceContainerHigh)
    val n1_200 = sys(android.R.color.system_neutral1_200, template.surfaceContainerHighest)
    val n1_800 = sys(android.R.color.system_neutral1_800, template.surfaceContainerHighest)
    val n1_900 = sys(android.R.color.system_neutral1_900, template.surface)
    val n1_1000 = sys(android.R.color.system_neutral1_1000, Color.Black)

    val n2_100 = sys(android.R.color.system_neutral2_100, template.dividerLine)
    val n2_300 = sys(android.R.color.system_neutral2_300, template.onSurfaceVariantSummary)
    val n2_500 = sys(android.R.color.system_neutral2_500, template.outline)
    val n2_700 = sys(android.R.color.system_neutral2_700, template.onSurfaceVariantSummary)

    val onSurface = if (dark) n1_100 else n1_900
    val onSurfaceVariant = if (dark) n2_300 else n2_700
    val outline = if (dark) n2_500 else n2_500
    val divider = if (dark) n2_700.copy(alpha = 0.6f) else n2_100

    val lightCanvas = lerp(n1_50, n1_100, 0.55f)
    val lightCard = lerp(n1_0, n1_50, 0.25f)
    val darkCanvas = lerp(n1_1000, n1_900, 0.55f)
    val darkCard = lerp(n1_900, n1_800, 0.35f)

    val merged = template.copy(
        primary = primary,
        onPrimary = onPrimary,
        primaryVariant = primary,
        onPrimaryVariant = onPrimary,
        primaryContainer = primaryContainer,
        onPrimaryContainer = onPrimaryContainer,
        secondary = secondary,
        onSecondary = onSecondary,
        secondaryContainer = secondaryContainer,
        onSecondaryContainer = onSecondaryContainer,
        tertiaryContainer = tertiaryContainer,
        onTertiaryContainer = onTertiaryContainer,
        onBackground = onSurface,
        onBackgroundVariant = onSurfaceVariant,
        onSurface = onSurface,
        onSurfaceSecondary = onSurfaceVariant,
        onSurfaceVariantSummary = onSurfaceVariant,
        onSurfaceVariantActions = onSurfaceVariant,
        disabledOnSurface = onSurface.copy(alpha = 0.38f),
        onSurfaceContainer = onSurface,
        onSurfaceContainerVariant = onSurfaceVariant,
        onSurfaceContainerHigh = onSurface,
        onSurfaceContainerHighest = onSurface,
        outline = outline,
        dividerLine = divider
    )
    return harmonizeMonetSurfaceHierarchy(
        base = merged,
        dark = dark,
        tintedBackground = tintedBackground,
        tintedPanels = tintedPanels,
        lightCanvasOverride = lightCanvas,
        lightCardOverride = lightCard,
        lightHighOverride = n1_100,
        lightHighestOverride = lerp(n1_100, n1_200, 0.5f),
        darkCanvasOverride = darkCanvas,
        darkCardOverride = darkCard,
        darkHighOverride = n1_800,
        darkHighestOverride = lerp(n1_800, n2_700, 0.25f)
    )
}

private fun systemColorOrNull(context: Context, resId: Int): Color? =
    runCatching { Color(ContextCompat.getColor(context, resId)) }.getOrNull()

private fun Color.luminanceApprox(): Float =
    0.2126f * red + 0.7152f * green + 0.0722f * blue

private fun Color.isNearlyNeutralSameAs(other: Color): Boolean =
    kotlin.math.abs(red - other.red) +
        kotlin.math.abs(green - other.green) +
        kotlin.math.abs(blue - other.blue) < 0.025f
