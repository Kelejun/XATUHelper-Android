package com.xatune.app.data

import android.content.Context
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class AppColorSource(val wireName: String, val label: String) {
    SYSTEM("system", "跟随壁纸"),
    PRESET("preset", "精选配色"),
    CUSTOM("custom", "自定义颜色");

    companion object {
        fun fromWire(raw: String?, supportsSystemDynamic: Boolean): AppColorSource {
            val parsed = entries.firstOrNull { it.wireName == raw }
            return when {
                parsed == null -> if (supportsSystemDynamic) SYSTEM else PRESET
                parsed == SYSTEM && !supportsSystemDynamic -> PRESET
                else -> parsed
            }
        }
    }
}

enum class AppPaletteStyle(val wireName: String, val label: String, val summary: String) {
    TONAL_SPOT("tonal_spot", "标准", "均衡柔和，贴近系统默认风格"),
    VIBRANT("vibrant", "鲜艳", "更饱满的强调色与氛围感"),
    EXPRESSIVE("expressive", "表现力", "更丰富的色相搭配"),
    NEUTRAL("neutral", "素雅", "克制低饱和度，适合长时间阅读");

    companion object {
        fun fromWire(raw: String?): AppPaletteStyle =
            entries.firstOrNull { it.wireName == raw } ?: TONAL_SPOT
    }
}

data class AppThemePreset(
    val id: String,
    val name: String,
    val argb: Int
)

object AppThemePresets {
    val defaultSeedArgb: Int = 0xFF315DA8.toInt()

    val all: List<AppThemePreset> = listOf(
        AppThemePreset("xatu_blue", "晴空蓝", 0xFF315DA8.toInt()),
        AppThemePreset("celadon", "青瓷", 0xFF0F7A82.toInt()),
        AppThemePreset("sage", "鼠尾草", 0xFF3E7B5E.toInt()),
        AppThemePreset("amber", "琥珀橙", 0xFFC86D28.toInt()),
        AppThemePreset("sakura", "樱粉", 0xFFD85C8A.toInt()),
        AppThemePreset("crimson", "绯红", 0xFFB83B4A.toInt()),
        AppThemePreset("iris", "鸢尾紫", 0xFF6B54B8.toInt()),
        AppThemePreset("slate", "石墨灰", 0xFF546072.toInt())
    )

    fun byArgb(argb: Int): AppThemePreset? =
        all.firstOrNull { (it.argb and 0x00FFFFFF) == (argb and 0x00FFFFFF) }
}

data class AppThemeConfig(
    val source: AppColorSource,
    val seedArgb: Int = AppThemePresets.defaultSeedArgb,
    val paletteStyle: AppPaletteStyle = AppPaletteStyle.TONAL_SPOT,
    val unifiedPrimaryStyle: Boolean = false,
    val broadUnifiedStyle: Boolean = false,
    val singleLayerIcons: Boolean = false,
    val tintedLightBackground: Boolean = true,
    val tintedLightPanels: Boolean = true,
    val tintedDarkBackground: Boolean = true,
    val tintedDarkPanels: Boolean = true
) {
    fun normalized(supportsSystemDynamic: Boolean): AppThemeConfig {
        val safeSource = if (source == AppColorSource.SYSTEM && !supportsSystemDynamic) {
            AppColorSource.PRESET
        } else {
            source
        }
        val opaqueSeed = seedArgb or 0xFF000000.toInt()
        return copy(source = safeSource, seedArgb = opaqueSeed)
    }

    fun summaryLabel(): String {
        val sourceLabel = when (source) {
            AppColorSource.SYSTEM -> AppColorSource.SYSTEM.label
            AppColorSource.PRESET -> AppThemePresets.byArgb(seedArgb)?.name ?: AppColorSource.PRESET.label
            AppColorSource.CUSTOM -> AppColorSource.CUSTOM.label
        }
        val parts = mutableListOf(sourceLabel, paletteStyle.label)
        if (unifiedPrimaryStyle) parts.add("统一主色")
        if (singleLayerIcons) parts.add("单层图标")
        return parts.joinToString(" · ")
    }

    companion object {
        fun defaultForSdk(sdkInt: Int = Build.VERSION.SDK_INT): AppThemeConfig =
            AppThemeConfig(
                source = if (sdkInt >= Build.VERSION_CODES.S) AppColorSource.SYSTEM else AppColorSource.PRESET,
                seedArgb = AppThemePresets.defaultSeedArgb,
                paletteStyle = AppPaletteStyle.TONAL_SPOT,
                unifiedPrimaryStyle = false,
                broadUnifiedStyle = false,
                singleLayerIcons = false,
                tintedLightBackground = true,
                tintedLightPanels = true,
                tintedDarkBackground = true,
                tintedDarkPanels = true
            )
    }
}

fun parseHexColorArgb(raw: String): Int? {
    val cleaned = raw.trim().removePrefix("#")
    if (cleaned.length != 6) return null
    val rgb = cleaned.toIntOrNull(16) ?: return null
    return 0xFF000000.toInt() or (rgb and 0x00FFFFFF)
}

interface ThemePreferencesStorage {
    val configFlow: StateFlow<AppThemeConfig>
    var config: AppThemeConfig
}

class ThemePreferences(
    context: Context,
    private val supportsSystemDynamic: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
) : ThemePreferencesStorage {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val mutableConfig = MutableStateFlow(readConfig())
    override val configFlow: StateFlow<AppThemeConfig> = mutableConfig.asStateFlow()

    override var config: AppThemeConfig
        get() = mutableConfig.value
        set(value) {
            val normalized = value.normalized(supportsSystemDynamic)
            prefs.edit()
                .putString(KEY_SOURCE, normalized.source.wireName)
                .putInt(KEY_SEED_ARGB, normalized.seedArgb)
                .putString(KEY_PALETTE_STYLE, normalized.paletteStyle.wireName)
                .putBoolean(KEY_UNIFIED_PRIMARY_STYLE, normalized.unifiedPrimaryStyle)
                .putBoolean(KEY_BROAD_UNIFIED_STYLE, normalized.broadUnifiedStyle)
                .putBoolean(KEY_SINGLE_LAYER_ICONS, normalized.singleLayerIcons)
                .putBoolean(KEY_TINTED_LIGHT_BACKGROUND, normalized.tintedLightBackground)
                .putBoolean(KEY_TINTED_LIGHT_PANELS, normalized.tintedLightPanels)
                .putBoolean(KEY_TINTED_DARK_BACKGROUND, normalized.tintedDarkBackground)
                .putBoolean(KEY_TINTED_DARK_PANELS, normalized.tintedDarkPanels)
                .apply()
            mutableConfig.value = normalized
        }

    private fun readConfig(): AppThemeConfig {
        val source = AppColorSource.fromWire(prefs.getString(KEY_SOURCE, null), supportsSystemDynamic)
        val seedArgb = if (prefs.contains(KEY_SEED_ARGB)) {
            prefs.getInt(KEY_SEED_ARGB, AppThemePresets.defaultSeedArgb)
        } else {
            AppThemePresets.defaultSeedArgb
        }
        val style = AppPaletteStyle.fromWire(prefs.getString(KEY_PALETTE_STYLE, null))
        val unifiedPrimaryStyle = prefs.getBoolean(KEY_UNIFIED_PRIMARY_STYLE, false)
        val broadUnifiedStyle = prefs.getBoolean(KEY_BROAD_UNIFIED_STYLE, false)
        val singleLayerIcons = if (prefs.contains(KEY_SINGLE_LAYER_ICONS)) {
            prefs.getBoolean(KEY_SINGLE_LAYER_ICONS, false)
        } else {
            unifiedPrimaryStyle
        }
        val tintedLightBackground = if (prefs.contains(KEY_TINTED_LIGHT_BACKGROUND)) {
            prefs.getBoolean(KEY_TINTED_LIGHT_BACKGROUND, true)
        } else {
            true
        }
        val tintedLightPanels = when {
            prefs.contains(KEY_TINTED_LIGHT_PANELS) -> prefs.getBoolean(KEY_TINTED_LIGHT_PANELS, true)
            prefs.contains(KEY_LEGACY_TINTED_LIGHT_CARDS) -> prefs.getBoolean(KEY_LEGACY_TINTED_LIGHT_CARDS, true)
            else -> true
        }
        val tintedDarkBackground = if (prefs.contains(KEY_TINTED_DARK_BACKGROUND)) {
            prefs.getBoolean(KEY_TINTED_DARK_BACKGROUND, true)
        } else {
            true
        }
        val tintedDarkPanels = if (prefs.contains(KEY_TINTED_DARK_PANELS)) {
            prefs.getBoolean(KEY_TINTED_DARK_PANELS, true)
        } else {
            true
        }
        return AppThemeConfig(
            source = source,
            seedArgb = seedArgb,
            paletteStyle = style,
            unifiedPrimaryStyle = unifiedPrimaryStyle,
            broadUnifiedStyle = broadUnifiedStyle,
            singleLayerIcons = singleLayerIcons,
            tintedLightBackground = tintedLightBackground,
            tintedLightPanels = tintedLightPanels,
            tintedDarkBackground = tintedDarkBackground,
            tintedDarkPanels = tintedDarkPanels
        ).normalized(supportsSystemDynamic)
    }

    companion object {
        private const val PREFS_NAME = "theme_prefs"
        private const val KEY_SOURCE = "themeColorSource"
        private const val KEY_SEED_ARGB = "themeSeedArgb"
        private const val KEY_PALETTE_STYLE = "themePaletteStyle"
        private const val KEY_UNIFIED_PRIMARY_STYLE = "themeUnifiedPrimaryStyle"
        private const val KEY_BROAD_UNIFIED_STYLE = "themeBroadUnifiedStyle"
        private const val KEY_SINGLE_LAYER_ICONS = "themeSingleLayerIcons"
        private const val KEY_LEGACY_TINTED_LIGHT_CARDS = "themeTintedLightCards"
        private const val KEY_TINTED_LIGHT_BACKGROUND = "themeTintedLightBackground"
        private const val KEY_TINTED_LIGHT_PANELS = "themeTintedLightPanels"
        private const val KEY_TINTED_DARK_BACKGROUND = "themeTintedDarkBackground"
        private const val KEY_TINTED_DARK_PANELS = "themeTintedDarkPanels"
    }
}
