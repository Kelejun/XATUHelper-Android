@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package com.xatune.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.xatune.app.data.UniversalImportCatalog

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

    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(
                title = { Text("开源许可与致谢", fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
                    }
                },
                scrollBehavior = scrollBehavior
            )
        }
    ) { padding ->
        ResponsiveWidthBox(modifier = Modifier.padding(padding).fillMaxSize()) {
            LazyColumn(
                modifier = Modifier.fillMaxSize().testTag("openSourceLicenses"),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                item {
                    GroupedSection(title = "开源项目与许可") {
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
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        "没有匹配的贡献者记录",
                                        modifier = Modifier.padding(20.dp),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        } else {
                            filteredContributors.forEach { contributor ->
                                item { shape ->
                                    Surface(
                                        shape = shape,
                                        color = MaterialTheme.colorScheme.surfaceContainerLow,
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
                                                    style = MaterialTheme.typography.bodyLarge,
                                                    fontWeight = FontWeight.Medium
                                                )
                                                Text(
                                                    "${contributor.adapterCount} 项",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            Text(
                                                contributor.schools.joinToString("、"),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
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
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)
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
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            TopAppBar(
                title = { Text("MIT 许可证", fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
                    }
                },
                scrollBehavior = scrollBehavior
            )
        }
    ) { padding ->
        ResponsiveWidthBox(modifier = Modifier.padding(padding).fillMaxSize()) {
            SelectionContainer {
                Text(
                    text = licenseText.ifBlank { "暂时无法读取许可证内容。" },
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(20.dp)
                )
            }
        }
    }
}
