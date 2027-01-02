package com.xatune.app.ui

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Colorize
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.EventAvailable
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Wallpaper
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xatune.app.data.AppColorSource
import com.xatune.app.data.AppPaletteStyle
import com.xatune.app.data.AppThemeConfig
import com.xatune.app.data.AppThemePresets
import com.xatune.app.data.parseHexColorArgb
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun ThemeSettingsScreen(
    config: AppThemeConfig,
    onUpdateConfig: (AppThemeConfig) -> Unit,
    onBack: () -> Unit
) {
    val supportsSystemDynamic = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val dark = isSystemInDarkTheme()
    val scrollBehavior = MiuixScrollBehavior()
    var showCustomPicker by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = "外观配色",
                navigationIcon = { AppBackIconButton(onClick = onBack) },
                scrollBehavior = scrollBehavior
            )
        }
    ) { padding ->
        ResponsiveWidthBox(modifier = Modifier.padding(padding).fillMaxSize()) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .nestedScroll(scrollBehavior.nestedScrollConnection)
                    .testTag("themeSettings"),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                item {
                    ThemePreviewCard(config = config, dark = dark)
                }

                item {
                    GroupedSection(
                        title = "配色来源",
                        footer = if (supportsSystemDynamic) {
                            "选择「跟随壁纸」可自动提取系统壁纸色彩；也可以随时切换为精选配色或自定义颜色。"
                        } else {
                            "当前系统版本可直接选择精选配色或自定义颜色，生成完整的协调界面色板。"
                        }
                    ) {
                        if (supportsSystemDynamic) {
                            item { shape ->
                                val selected = config.source == AppColorSource.SYSTEM
                                ThemeChoiceRow(
                                    shape = shape,
                                    title = AppColorSource.SYSTEM.label,
                                    subtitle = "自动提取系统壁纸色彩",
                                    selected = selected,
                                    leading = {
                                        SemanticIconBadge(
                                            icon = Icons.Default.Wallpaper,
                                            tint = MiuixTheme.colorScheme.primary,
                                            size = 34.dp,
                                            iconSize = 18.dp,
                                            cornerRadius = 10.dp
                                        )
                                    },
                                    onClick = {
                                        onUpdateConfig(config.copy(source = AppColorSource.SYSTEM))
                                    }
                                )
                            }
                        }

                        item { shape ->
                            Surface(
                                shape = shape,
                                color = MiuixTheme.colorScheme.surfaceContainer,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 14.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        SemanticIconBadge(
                                            icon = Icons.Default.Palette,
                                            tint = MiuixTheme.colorScheme.primary,
                                            size = 34.dp,
                                            iconSize = 18.dp,
                                            cornerRadius = 10.dp
                                        )
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                "精选配色",
                                                style = MiuixTheme.textStyles.headline1,
                                                fontWeight = FontWeight.Medium,
                                                color = MiuixTheme.colorScheme.onSurface
                                            )
                                            Text(
                                                "内置多组柔和主题色",
                                                style = MiuixTheme.textStyles.footnote1,
                                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                            )
                                        }
                                    }
                                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                        AppThemePresets.all.chunked(4).forEach { rowPresets ->
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                rowPresets.forEach { preset ->
                                                    val isSelected = config.source == AppColorSource.PRESET &&
                                                        (config.seedArgb and 0x00FFFFFF) == (preset.argb and 0x00FFFFFF)
                                                    val swatchColor = Color(preset.argb)
                                                    Column(
                                                        modifier = Modifier
                                                            .weight(1f)
                                                            .clip(RoundedCornerShape(12.dp))
                                                            .clickable(role = Role.Button) {
                                                                onUpdateConfig(
                                                                    config.copy(
                                                                        source = AppColorSource.PRESET,
                                                                        seedArgb = preset.argb
                                                                    )
                                                                )
                                                            }
                                                            .padding(vertical = 4.dp)
                                                            .semantics { contentDescription = preset.name },
                                                        horizontalAlignment = Alignment.CenterHorizontally,
                                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                                    ) {
                                                        Box(
                                                            modifier = Modifier
                                                                .size(40.dp)
                                                                .then(
                                                                    if (isSelected) {
                                                                        Modifier
                                                                            .border(2.dp, MiuixTheme.colorScheme.primary, CircleShape)
                                                                            .padding(3.dp)
                                                                    } else {
                                                                        Modifier
                                                                    }
                                                                )
                                                                .clip(CircleShape)
                                                                .background(swatchColor),
                                                            contentAlignment = Alignment.Center
                                                        ) {
                                                            if (isSelected) {
                                                                Icon(
                                                                    Icons.Default.Check,
                                                                    contentDescription = null,
                                                                    tint = swatchColor.contrastOnColor(),
                                                                    modifier = Modifier.size(18.dp)
                                                                )
                                                            }
                                                        }
                                                        Text(
                                                            text = preset.name,
                                                            style = MiuixTheme.textStyles.footnote1,
                                                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                                            color = if (isSelected) MiuixTheme.colorScheme.onSurface else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                            textAlign = TextAlign.Center
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        item { shape ->
                            val isCustom = config.source == AppColorSource.CUSTOM
                            val hexLabel = "#%06X".format(config.seedArgb and 0x00FFFFFF)
                            ThemeChoiceRow(
                                shape = shape,
                                title = AppColorSource.CUSTOM.label,
                                subtitle = if (isCustom) "当前色值 $hexLabel" else "自由调节色相、饱和度与明度",
                                selected = isCustom,
                                leading = {
                                    if (LocalBroadUnifiedStyle.current || (LocalSingleLayerIcons.current && !isCustom)) {
                                        SemanticIconBadge(
                                            icon = Icons.Default.Colorize,
                                            tint = if (isCustom) Color(config.seedArgb) else MiuixTheme.colorScheme.onSurface,
                                            size = 34.dp,
                                            iconSize = 18.dp,
                                            cornerRadius = 10.dp,
                                            neutral = !isCustom
                                        )
                                    } else if (LocalSingleLayerIcons.current && isCustom) {
                                        SemanticIconBadge(
                                            icon = Icons.Default.Colorize,
                                            tint = Color(config.seedArgb),
                                            size = 34.dp,
                                            iconSize = 18.dp,
                                            cornerRadius = 10.dp
                                        )
                                    } else {
                                        Box(
                                            modifier = Modifier
                                                .size(34.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(
                                                    if (isCustom) Color(config.seedArgb)
                                                    else MiuixTheme.colorScheme.secondaryVariant
                                                )
                                                .border(
                                                    width = 0.5.dp,
                                                    color = MiuixTheme.colorScheme.outline.copy(alpha = 0.4f),
                                                    shape = RoundedCornerShape(10.dp)
                                                ),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                Icons.Default.Colorize,
                                                contentDescription = null,
                                                tint = if (isCustom) Color(config.seedArgb).contrastOnColor()
                                                else MiuixTheme.colorScheme.onSurface,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                },
                                onClick = { showCustomPicker = true }
                            )
                        }
                    }
                }

                item {
                    GroupedSection(
                        title = "色彩风格",
                        footer = "「标准」与系统默认配色规则一致；切换风格后，画布、卡片与按钮会同步调整。"
                    ) {
                        AppPaletteStyle.entries.forEach { style ->
                            item { shape ->
                                val selected = config.paletteStyle == style
                                ThemeChoiceRow(
                                    shape = shape,
                                    title = if (style == AppPaletteStyle.TONAL_SPOT) "${style.label}（默认）" else style.label,
                                    subtitle = style.summary,
                                    selected = selected,
                                    onClick = { onUpdateConfig(config.copy(paletteStyle = style)) }
                                )
                            }
                        }
                    }
                }

                item {
                    GroupedSection(title = "界面细节") {
                        item { shape ->
                            Column(modifier = Modifier.fillMaxWidth()) {
                                GroupedToggleRow(
                                    shape = shape,
                                    title = "统一主题色",
                                    subtitle = "将界面色彩统一为主色",
                                    checked = config.unifiedPrimaryStyle,
                                    onCheckedChange = { enabled ->
                                        onUpdateConfig(config.copy(unifiedPrimaryStyle = enabled))
                                    },
                                    icon = Icons.Default.Palette,
                                    iconTintColor = MiuixTheme.colorScheme.primary,
                                    switchModifier = Modifier.testTag("unifiedPrimaryStyleToggle")
                                )
                                AnimatedVisibility(
                                    visible = config.unifiedPrimaryStyle,
                                    enter = expandVertically() + fadeIn(),
                                    exit = shrinkVertically() + fadeOut()
                                ) {
                                    Column(modifier = Modifier.fillMaxWidth()) {
                                        HorizontalDivider(
                                            modifier = Modifier.padding(start = 64.dp, end = 16.dp),
                                            thickness = 0.5.dp,
                                            color = MiuixTheme.colorScheme.dividerLine
                                        )
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("broadUnifiedStyleToggle")
                                                .clickable {
                                                    onUpdateConfig(config.copy(broadUnifiedStyle = !config.broadUnifiedStyle))
                                                }
                                                .padding(start = 28.dp, end = 16.dp, top = 12.dp, bottom = 12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .width(3.dp)
                                                    .height(28.dp)
                                                    .clip(RoundedCornerShape(2.dp))
                                                    .background(MiuixTheme.colorScheme.primary.copy(alpha = 0.45f))
                                            )
                                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                Text(
                                                    "更广泛的统一",
                                                    style = MiuixTheme.textStyles.body1,
                                                    fontWeight = FontWeight.Medium,
                                                    color = MiuixTheme.colorScheme.onSurface
                                                )
                                                Text(
                                                    "将原本为白色的图标也统一为主色",
                                                    style = MiuixTheme.textStyles.footnote1,
                                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                                )
                                            }
                                            Switch(
                                                checked = config.broadUnifiedStyle,
                                                onCheckedChange = null
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        item { shape ->
                            GroupedToggleRow(
                                shape = shape,
                                title = "单层图标",
                                subtitle = "移除图标圆角背景底色",
                                checked = config.singleLayerIcons,
                                onCheckedChange = { enabled ->
                                    onUpdateConfig(config.copy(singleLayerIcons = enabled))
                                },
                                icon = Icons.Default.Layers,
                                iconTintColor = MiuixTheme.colorScheme.primary,
                                switchModifier = Modifier.testTag("singleLayerIconsToggle")
                            )
                        }
                    }
                }

                item {
                    GroupedSection(
                        title = "主题色应用范围",
                        footer = "按浅色与深色模式分别控制页面背景和内容面板是否叠加主题色层次。"
                    ) {
                        item { _ ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    ThemeScopeTile(
                                        modeLabel = "应用到浅色模式",
                                        targetLabel = "背景",
                                        icon = Icons.Default.LightMode,
                                        selected = config.tintedLightBackground,
                                        onClick = {
                                            onUpdateConfig(config.copy(tintedLightBackground = !config.tintedLightBackground))
                                        },
                                        modifier = Modifier.weight(1f).testTag("tintedLightBackgroundToggle")
                                    )
                                    ThemeScopeTile(
                                        modeLabel = "应用到浅色模式",
                                        targetLabel = "面板",
                                        icon = Icons.Default.LightMode,
                                        selected = config.tintedLightPanels,
                                        onClick = {
                                            onUpdateConfig(config.copy(tintedLightPanels = !config.tintedLightPanels))
                                        },
                                        modifier = Modifier.weight(1f).testTag("tintedLightPanelsToggle")
                                    )
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    ThemeScopeTile(
                                        modeLabel = "应用到深色模式",
                                        targetLabel = "背景",
                                        icon = Icons.Default.DarkMode,
                                        selected = config.tintedDarkBackground,
                                        onClick = {
                                            onUpdateConfig(config.copy(tintedDarkBackground = !config.tintedDarkBackground))
                                        },
                                        modifier = Modifier.weight(1f).testTag("tintedDarkBackgroundToggle")
                                    )
                                    ThemeScopeTile(
                                        modeLabel = "应用到深色模式",
                                        targetLabel = "面板",
                                        icon = Icons.Default.DarkMode,
                                        selected = config.tintedDarkPanels,
                                        onClick = {
                                            onUpdateConfig(config.copy(tintedDarkPanels = !config.tintedDarkPanels))
                                        },
                                        modifier = Modifier.weight(1f).testTag("tintedDarkPanelsToggle")
                                    )
                                }
                            }
                        }
                    }
                }

                item { Spacer(Modifier.height(16.dp)) }
            }
        }
    }

    if (showCustomPicker) {
        var draftColor by remember(config.seedArgb) { mutableStateOf(Color(config.seedArgb)) }
        var hexInput by remember(config.seedArgb) {
            mutableStateOf("#%06X".format(config.seedArgb and 0x00FFFFFF))
        }
        var isHexInvalid by remember(config.seedArgb) { mutableStateOf(false) }
        var pickerSyncToken by remember(config.seedArgb) { mutableIntStateOf(0) }
        val hexText = "#%06X".format(draftColor.toArgb() and 0x00FFFFFF)
        KeyboardAwareBottomSheet(
            title = "自定义颜色",
            onDismissRequest = { showCustomPicker = false },
            skipPartiallyExpanded = true,
            headerActions = { sheet ->
                AppCloseIconButton(onClick = sheet.dismiss, contentDescription = "取消")
                AppConfirmIconButton(
                    onClick = {
                        onUpdateConfig(
                            config.copy(
                                source = AppColorSource.CUSTOM,
                                seedArgb = draftColor.toArgb() or 0xFF000000.toInt()
                            )
                        )
                        sheet.dismiss()
                    },
                    contentDescription = "应用颜色",
                    modifier = Modifier.testTag("applyCustomThemeColor")
                )
            }
        ) {
            ContentCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(draftColor)
                                .border(0.5.dp, MiuixTheme.colorScheme.outline.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                        )
                        Column(Modifier.weight(1f)) {
                            Text(
                                "已选主色",
                                style = MiuixTheme.textStyles.body2,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                            )
                            Text(
                                hexText,
                                style = MiuixTheme.textStyles.headline1.copy(fontFamily = FontFamily.Monospace),
                                fontWeight = FontWeight.SemiBold,
                                color = MiuixTheme.colorScheme.onSurface
                            )
                        }
                    }
                    AppTextField(
                        value = hexInput,
                        onValueChange = { raw ->
                            val filtered = raw.uppercase()
                            hexInput = filtered
                            val parsed = parseHexColorArgb(filtered)
                            if (parsed != null) {
                                draftColor = Color(parsed)
                                isHexInvalid = false
                                pickerSyncToken += 1
                            } else {
                                isHexInvalid = filtered.isNotBlank()
                            }
                        },
                        placeholder = "#315DA8",
                        singleLine = true,
                        isError = isHexInvalid,
                        supportingText = if (isHexInvalid) "请输入 6 位十六进制色值，如 #315DA8" else null,
                        modifier = Modifier.testTag("customThemeHexInput")
                    )
                    key(pickerSyncToken) {
                        HsvColorPicker(
                            color = draftColor,
                            onColorChanged = { picked ->
                                val opaque = picked.copy(alpha = 1f)
                                draftColor = opaque
                                hexInput = "#%06X".format(opaque.toArgb() and 0x00FFFFFF)
                                isHexInvalid = false
                            },
                            modifier = Modifier.fillMaxWidth(),
                            showPreview = false
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ThemePreviewCard(
    config: AppThemeConfig,
    dark: Boolean
) {
    ContentCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            CardHeader(
                title = "实时预览 · ${config.summaryLabel()}",
                icon = Icons.Default.Palette,
                tint = MiuixTheme.colorScheme.primary
            )
            // Outer simulated canvas background
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(MiuixTheme.colorScheme.surface)
                    .border(0.5.dp, MiuixTheme.colorScheme.dividerLine, RoundedCornerShape(16.dp))
                    .padding(12.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MiuixTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            SemanticIconBadge(
                                icon = Icons.Default.EventAvailable,
                                tint = CampusSemanticColors.exam(dark),
                                size = 32.dp,
                                iconSize = 18.dp,
                                cornerRadius = 10.dp
                            )
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    "高等数学",
                                    style = MiuixTheme.textStyles.body1,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MiuixTheme.colorScheme.onSurface
                                )
                                Text(
                                    "教 3-201 · 08:00–09:40",
                                    style = MiuixTheme.textStyles.footnote1,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                )
                            }
                            StatusPill(text = "进行中", color = MiuixTheme.colorScheme.primary)
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(34.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(MiuixTheme.colorScheme.primary),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                "主要按钮",
                                style = MiuixTheme.textStyles.footnote1,
                                fontWeight = FontWeight.SemiBold,
                                color = MiuixTheme.colorScheme.onPrimary
                            )
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(34.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(MiuixTheme.colorScheme.secondaryContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                "次级标签",
                                style = MiuixTheme.textStyles.footnote1,
                                fontWeight = FontWeight.Medium,
                                color = MiuixTheme.colorScheme.onSecondaryContainer
                            )
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(34.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(MiuixTheme.colorScheme.tertiaryContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                if (dark) "深色层次" else "浅色层次",
                                style = MiuixTheme.textStyles.footnote1,
                                fontWeight = FontWeight.Medium,
                                color = MiuixTheme.colorScheme.onTertiaryContainer
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ThemeChoiceRow(
    shape: androidx.compose.ui.graphics.Shape,
    title: String,
    subtitle: String? = null,
    selected: Boolean,
    leading: (@Composable () -> Unit)? = null,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = shape,
        color = MiuixTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            leading?.invoke()
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MiuixTheme.textStyles.headline1,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = MiuixTheme.colorScheme.onSurface
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                }
            }
            if (selected) {
                Icon(
                    Icons.Default.Check,
                    contentDescription = "已选中",
                    tint = MiuixTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
private fun ThemeScopeTile(
    modeLabel: String,
    targetLabel: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val dark = isSystemInDarkTheme()
    val containerColor = if (selected) {
        MiuixTheme.colorScheme.primary.copy(alpha = if (dark) 0.16f else 0.10f)
    } else {
        MiuixTheme.colorScheme.surfaceContainerHigh
    }
    val borderColor = if (selected) {
        MiuixTheme.colorScheme.primary.copy(alpha = if (dark) 0.48f else 0.36f)
    } else {
        MiuixTheme.colorScheme.dividerLine
    }
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = containerColor,
        border = BorderStroke(if (selected) 1.dp else 0.5.dp, borderColor),
        modifier = modifier.semantics { contentDescription = "$modeLabel$targetLabel" }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (selected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.size(16.dp)
                )
                Icon(
                    imageVector = if (selected) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                    contentDescription = null,
                    tint = if (selected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.5f),
                    modifier = Modifier.size(18.dp)
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = modeLabel,
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = targetLabel,
                    style = MiuixTheme.textStyles.body1,
                    fontWeight = FontWeight.SemiBold,
                    color = MiuixTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
