package com.xatune.app

import androidx.compose.ui.graphics.Color
import com.xatune.app.data.AppColorSource
import com.xatune.app.data.AppPaletteStyle
import com.xatune.app.data.AppThemeConfig
import com.xatune.app.data.AppThemePresets
import com.xatune.app.data.parseHexColorArgb
import com.xatune.app.ui.harmonizeMonetSurfaceHierarchy
import com.xatune.app.ui.resolveSemanticColor
import com.xatune.app.ui.toMiuixPaletteStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import top.yukonga.miuix.kmp.theme.ThemePaletteStyle
import top.yukonga.miuix.kmp.theme.darkColorScheme
import top.yukonga.miuix.kmp.theme.lightColorScheme

class ThemeColorTest {
    @Test
    fun defaultConfigRespectsSdkVersion() {
        val api31 = AppThemeConfig.defaultForSdk(31)
        assertEquals(AppColorSource.SYSTEM, api31.source)
        assertEquals(AppPaletteStyle.TONAL_SPOT, api31.paletteStyle)
        assertFalse(api31.unifiedPrimaryStyle)
        assertFalse(api31.broadUnifiedStyle)
        assertFalse(api31.singleLayerIcons)
        assertTrue(api31.tintedLightBackground)
        assertTrue(api31.tintedLightPanels)
        assertTrue(api31.tintedDarkBackground)
        assertTrue(api31.tintedDarkPanels)

        val api28 = AppThemeConfig.defaultForSdk(28)
        assertEquals(AppColorSource.PRESET, api28.source)
        assertEquals(AppPaletteStyle.TONAL_SPOT, api28.paletteStyle)
        assertFalse(api28.unifiedPrimaryStyle)
        assertFalse(api28.broadUnifiedStyle)
        assertFalse(api28.singleLayerIcons)
        assertTrue(api28.tintedLightBackground)
        assertTrue(api28.tintedLightPanels)
        assertTrue(api28.tintedDarkBackground)
        assertTrue(api28.tintedDarkPanels)
    }

    @Test
    fun normalizationFallsBackOnOlderSdk() {
        val raw = AppThemeConfig(
            source = AppColorSource.SYSTEM,
            seedArgb = 0x00315DA8,
            paletteStyle = AppPaletteStyle.VIBRANT,
            unifiedPrimaryStyle = true
        )
        val normalized = raw.normalized(supportsSystemDynamic = false)
        assertEquals(AppColorSource.PRESET, normalized.source)
        assertEquals(0xFF315DA8.toInt(), normalized.seedArgb)
        assertEquals(AppPaletteStyle.VIBRANT, normalized.paletteStyle)
        assertTrue(normalized.unifiedPrimaryStyle)
    }

    @Test
    fun unifiedPrimaryStyleResolvesSemanticColorToPrimary() {
        val primary = Color(0xFF315DA8)
        val semantic = Color(0xFFD97706)
        assertEquals(primary, resolveSemanticColor(semantic, primary, unifiedPrimaryStyle = true))
        val harmonized = resolveSemanticColor(semantic, primary, unifiedPrimaryStyle = false)
        assertNotEquals(primary, harmonized)
        assertNotEquals(semantic, harmonized)
    }

    @Test
    fun wireParsingHandlesUnknownAndLegacyValues() {
        assertEquals(AppColorSource.SYSTEM, AppColorSource.fromWire("unknown", supportsSystemDynamic = true))
        assertEquals(AppColorSource.PRESET, AppColorSource.fromWire("system", supportsSystemDynamic = false))
        assertEquals(AppColorSource.CUSTOM, AppColorSource.fromWire("custom", supportsSystemDynamic = false))
        assertEquals(AppPaletteStyle.TONAL_SPOT, AppPaletteStyle.fromWire("invalid"))
        assertEquals(AppPaletteStyle.EXPRESSIVE, AppPaletteStyle.fromWire("expressive"))
        assertEquals(ThemePaletteStyle.TonalSpot, AppPaletteStyle.TONAL_SPOT.toMiuixPaletteStyle())
        assertEquals(ThemePaletteStyle.Vibrant, AppPaletteStyle.VIBRANT.toMiuixPaletteStyle())
    }

    @Test
    fun lightSurfaceIsNotPureWhiteAndDiffersFromCards() {
        val raw = lightColorScheme(
            primary = Color(AppThemePresets.defaultSeedArgb),
            secondaryContainer = Color(0xFFDDE5F7),
            surface = Color(0xFFFDFDFF),
            surfaceContainer = Color(0xFFF7F7FA),
            surfaceContainerHigh = Color(0xFFECEFF6),
            surfaceContainerHighest = Color(0xFFE3E7F1)
        )
        val mapped = harmonizeMonetSurfaceHierarchy(raw, dark = false)

        val surfaceDistFromWhite = colorDistance(mapped.surface, Color.White)
        assertTrue("Light canvas surface should be tinted, not pure white (dist=$surfaceDistFromWhite)", surfaceDistFromWhite > 0.08f)
        assertTrue("Cards should be brighter than canvas surface", luminance(mapped.surfaceContainer) > luminance(mapped.surface))
        assertEquals(mapped.surface, mapped.background)
    }

    @Test
    fun darkSurfaceAndCardsPreserveHierarchy() {
        val raw = darkColorScheme(
            primary = Color(0xFFACC7FF),
            secondaryContainer = Color(0xFF3D4758),
            background = Color(0xFF101318),
            surface = Color(0xFF101318),
            surfaceContainer = Color(0xFF1B1F27),
            surfaceContainerHigh = Color(0xFF262A33),
            surfaceContainerHighest = Color(0xFF313640)
        )
        val mapped = harmonizeMonetSurfaceHierarchy(raw, dark = true)
        assertTrue("Dark cards should be lighter than dark canvas", luminance(mapped.surfaceContainer) > luminance(mapped.surface))
        assertEquals(mapped.surface, mapped.background)
    }

    @Test
    fun secondaryContainerIsNotCollapsedToNeutralCardColor() {
        val raw = lightColorScheme(
            primary = Color(0xFFD85C8A),
            primaryContainer = Color(0xFFFFD8E4),
            secondaryContainer = Color(0xFFF0EDF0),
            surfaceContainer = Color(0xFFF0EDF0),
            surfaceContainerHigh = Color(0xFFE8E2E6)
        )
        val mapped = harmonizeMonetSurfaceHierarchy(raw, dark = false)
        assertNotEquals(mapped.surfaceContainer, mapped.secondaryContainer)
        assertTrue(colorDistance(mapped.secondaryContainer, mapped.surfaceContainer) > 0.04f)
    }

    @Test
    fun lightTertiaryContainerStaysInPrimaryHueFamilyInsteadOfPink() {
        val raw = lightColorScheme(
            primary = Color(AppThemePresets.defaultSeedArgb),
            primaryContainer = Color(0xFFD9E5FF),
            onPrimaryContainer = Color(0xFF12315F),
            tertiaryContainer = Color(0xFFFFD8EE),
            onTertiaryContainer = Color(0xFF3B1128),
            surfaceContainer = Color(0xFFF1F3F8),
            surfaceContainerHigh = Color(0xFFE9ECF3)
        )
        val mapped = harmonizeMonetSurfaceHierarchy(raw, dark = false)
        assertTrue(
            "Default blue light tertiaryContainer should stay sky-blue rather than pink: ${mapped.tertiaryContainer}",
            mapped.tertiaryContainer.blue > mapped.tertiaryContainer.red
        )
        assertEquals(raw.onPrimaryContainer, mapped.onTertiaryContainer)
        assertEquals(raw.primaryContainer, mapped.tertiaryContainerVariant)
    }

    @Test
    fun parseHexColorValidatesInput() {
        assertEquals(0xFF315DA8.toInt(), parseHexColorArgb("#315DA8"))
        assertEquals(0xFF0F7A82.toInt(), parseHexColorArgb("0f7a82"))
        assertEquals(null, parseHexColorArgb("#12345"))
        assertEquals(null, parseHexColorArgb("ZZZZZZ"))
    }

    @Test
    fun tintedPanelsAndBackgroundsRespectLightAndDarkSwitches() {
        val rawLight = lightColorScheme(
            primary = Color(AppThemePresets.defaultSeedArgb),
            primaryContainer = Color(0xFFD9E5FF),
            secondaryContainer = Color(0xFFDDE5F7),
            surface = Color(0xFFFDFDFF),
            surfaceContainer = Color(0xFFF7F7FA),
            surfaceContainerHigh = Color(0xFFECEFF6),
            surfaceContainerHighest = Color(0xFFE3E7F1)
        )
        val tintedLight = harmonizeMonetSurfaceHierarchy(rawLight, dark = false, tintedBackground = true, tintedPanels = true)
        val untintedLightPanels = harmonizeMonetSurfaceHierarchy(rawLight, dark = false, tintedBackground = true, tintedPanels = false)
        val untintedLightBg = harmonizeMonetSurfaceHierarchy(rawLight, dark = false, tintedBackground = false, tintedPanels = true)

        val tintedCardDist = colorDistance(tintedLight.surfaceContainer, Color.White)
        val untintedCardDist = colorDistance(untintedLightPanels.surfaceContainer, Color.White)
        assertTrue("Tinted light panel should visibly differ from white (dist=$tintedCardDist)", tintedCardDist > 0.035f)
        assertTrue("Tinted light panel should be more tinted than untinted ($tintedCardDist vs $untintedCardDist)", tintedCardDist > untintedCardDist)
        assertTrue("Tinted light panel should remain brighter than canvas", luminance(tintedLight.surfaceContainer) > luminance(tintedLight.surface))
        assertEquals(Color(0xFFF3F4F6), untintedLightBg.surface)
        assertEquals(Color.White, untintedLightPanels.surfaceContainer)

        val rawDark = darkColorScheme(
            primary = Color(0xFFACC7FF),
            secondaryContainer = Color(0xFF3D4758),
            background = Color(0xFF101318),
            surface = Color(0xFF101318),
            surfaceContainer = Color(0xFF1B1F27),
            surfaceContainerHigh = Color(0xFF262A33),
            surfaceContainerHighest = Color(0xFF313640)
        )
        val untintedDark = harmonizeMonetSurfaceHierarchy(rawDark, dark = true, tintedBackground = false, tintedPanels = false)
        assertEquals(Color(0xFF0B0C0E), untintedDark.surface)
        assertEquals(Color(0xFF1B1C1F), untintedDark.surfaceContainer)
        assertTrue("Untinted dark panel must stay lighter than canvas", luminance(untintedDark.surfaceContainer) > luminance(untintedDark.surface))
    }

    @Test
    fun presetSummaryLabelNeverContainsMonetKeyword() {
        for (source in AppColorSource.entries) {
            for (style in AppPaletteStyle.entries) {
                for (unified in listOf(false, true)) {
                    for (singleLayer in listOf(false, true)) {
                        val label = AppThemeConfig(
                            source = source,
                            seedArgb = AppThemePresets.defaultSeedArgb,
                            paletteStyle = style,
                            unifiedPrimaryStyle = unified,
                            singleLayerIcons = singleLayer
                        ).summaryLabel()
                        assertTrue("Label should not mention Monet: $label", !label.contains("莫奈") && !label.contains("monet", ignoreCase = true))
                    }
                }
            }
        }
    }

    private fun luminance(c: Color): Float = 0.2126f * c.red + 0.7152f * c.green + 0.0722f * c.blue
    private fun colorDistance(a: Color, b: Color): Float =
        kotlin.math.abs(a.red - b.red) + kotlin.math.abs(a.green - b.green) + kotlin.math.abs(a.blue - b.blue)
}
