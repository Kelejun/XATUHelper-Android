package com.xatune.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Public
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.xatune.app.data.UniversalImportCatalog
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun OpenSourceLicensesScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current

    val index = remember(context) {
        runCatching { UniversalImportCatalog.loadBundledIndex(context) }.getOrNull()
    }
    val licenseText = remember(context) {
        runCatching { UniversalImportCatalog.loadBundledUpstreamLicense(context) }.getOrDefault("")
    }
    val contributors = remember(index) {
        index?.let { UniversalImportCatalog.aggregatedContributors(it) }.orEmpty()
    }

    var query by remember { mutableStateOf("") }
    var showLicenseDetail by remember { mutableStateOf(false) }

    val filteredContributors = remember(contributors, query) {
        val needle = query.trim().lowercase()
        if (needle.isEmpty()) contributors
        else contributors.filter { item ->
            needle in item.name.lowercase() ||
                item.schools.any { needle in it.lowercase() }
        }
    }

    if (showLicenseDetail) {
        UpstreamLicenseDetailScreen(
            licenseText = licenseText,
            onBack = { showLicenseDetail = false }
        )
        return
    }

    val scrollBehavior = MiuixScrollBehavior()

    Scaffold(
        topBar = {
            TopAppBar(
                title = "开源许可与致谢",
                navigationIcon = { AppBackIconButton(onClick = onBack) },
                scrollBehavior = scrollBehavior
            )
        }
    ) { padding ->
        ResponsiveWidthBox(modifier = Modifier.padding(padding).fillMaxSize()) {
            LazyColumn(
                modifier = Modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection).testTag("openSourceLicenses"),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                item {
                    GroupedSection(title = "开源项目与许可") {
                        item { shape ->
                            GroupedNavigationRow(
                                shape = shape,
                                title = "compose-miuix-ui/miuix",
                                subtitle = "HyperOS 风格 Compose 组件库",
                                value = "Apache-2.0",
                                icon = Icons.Default.Palette,
                                onClick = {
                                    uriHandler.openUri("https://github.com/compose-miuix-ui/miuix")
                                }
                            )
                        }
                        item { shape ->
                            GroupedNavigationRow(
                                shape = shape,
                                title = "ShiGuangSchedule/shiguang_warehouse",
                                subtitle = "高校教务入口索引与通用适配参考",
                                value = "MIT",
                                icon = Icons.Default.Public,
                                onClick = {
                                    uriHandler.openUri("https://github.com/ShiGuangSchedule/shiguang_warehouse")
                                }
                            )
                        }
                        index?.metadata?.let { meta ->
                            item { shape ->
                                GroupedValueRow(
                                    shape = shape,
                                    title = "索引范围",
                                    value = "${meta.schoolCount} 所高校 · ${meta.adapterCount} 个入口",
                                    icon = Icons.Default.Code
                                )
                            }
                            item { shape ->
                                GroupedValueRow(
                                    shape = shape,
                                    title = "参考版本",
                                    value = meta.sourceCommit.take(7)
                                )
                            }
                        }
                        item { shape ->
                            GroupedNavigationRow(
                                shape = shape,
                                title = "查看 MIT 许可证原文",
                                icon = Icons.Default.Description,
                                onClick = { showLicenseDetail = true }
                            )
                        }
                    }
                }

                item {
                    SearchCapsuleBar(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = "搜索贡献者或学校"
                    )
                }

                item {
                    GroupedSection(title = "高校适配贡献者（${filteredContributors.size}）") {
                        if (filteredContributors.isEmpty()) {
                            item { shape ->
                                Surface(
                                    shape = shape,
                                    color = Color.Transparent,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        "没有匹配的贡献者记录",
                                        modifier = Modifier.padding(20.dp),
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                    )
                                }
                            }
                        } else {
                            filteredContributors.forEach { contributor ->
                                item { shape ->
                                    Surface(
                                        shape = shape,
                                        color = Color.Transparent,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(
                                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    contributor.name,
                                                    style = MiuixTheme.textStyles.headline1,
                                                    fontWeight = FontWeight.Medium,
                                                    color = MiuixTheme.colorScheme.onSurface
                                                )
                                                Text(
                                                    "${contributor.adapterCount} 项",
                                                    style = MiuixTheme.textStyles.footnote1,
                                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                                )
                                            }
                                            Text(
                                                contributor.schools.joinToString("、"),
                                                style = MiuixTheme.textStyles.footnote1,
                                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                item {
                    Text(
                        "名单由内置高校索引自动聚合生成，感谢所有为高校教务适配做出贡献的开发者。",
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun UpstreamLicenseDetailScreen(
    licenseText: String,
    onBack: () -> Unit
) {
    Scaffold(
        topBar = {
            SmallTopAppBar(
                title = "MIT 许可证",
                navigationIcon = { AppBackIconButton(onClick = onBack) }
            )
        }
    ) { padding ->
        ResponsiveWidthBox(modifier = Modifier.padding(padding).fillMaxSize()) {
            SelectionContainer {
                Text(
                    text = licenseText.ifBlank { "暂时无法读取许可证内容。" },
                    style = MiuixTheme.textStyles.footnote1.copy(fontFamily = FontFamily.Monospace),
                    color = MiuixTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(20.dp)
                )
            }
        }
    }
}
