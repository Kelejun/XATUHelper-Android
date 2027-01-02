package com.xatune.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Language
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.xatune.app.data.LibraryService
import com.xatune.app.model.LibraryBookDetail
import com.xatune.app.model.LibraryConstants
import com.xatune.app.model.LibraryHoldingItem
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun LibraryBookDetailScreen(
    bibId: String,
    initialTitle: String,
    service: LibraryService,
    onBack: () -> Unit,
    onOpenWeb: (String, String) -> Unit
) {
    val scope = rememberCoroutineScope()
    val dark = isSystemInDarkTheme()
    val libraryTint = rememberHarmonizedSemantic(CampusSemanticColors.library(dark))
    val successTint = rememberHarmonizedSemantic(CampusSemanticColors.success(dark))
    val scrollBehavior = MiuixScrollBehavior()
    var detail by remember { mutableStateOf<LibraryBookDetail?>(null) }
    var holdings by remember { mutableStateOf<List<LibraryHoldingItem>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var errorText by remember { mutableStateOf<String?>(null) }

    fun load() {
        scope.launch {
            isLoading = true
            errorText = null
            runCatching {
                val d = async { service.fetchBookDetail(bibId) }
                val h = async { service.fetchBookHoldings(bibId) }
                d.await() to h.await()
            }.onSuccess { (d, h) ->
                detail = d
                holdings = h
            }.onFailure { err ->
                errorText = err.message ?: "加载失败"
            }
            isLoading = false
        }
    }

    LaunchedEffect(bibId) { load() }

    Scaffold(
        topBar = {
            SmallTopAppBar(
                title = detail?.title ?: initialTitle,
                navigationIcon = { AppBackIconButton(onClick = onBack) },
                actions = {
                    AppTextActionButton(onClick = {
                        scope.launch {
                            runCatching { service.ensureSession() }
                            onOpenWeb(
                                detail?.title ?: initialTitle,
                                LibraryConstants.webUrl("/searchDetailLocal/$bibId")
                            )
                        }
                    }) {
                        Icon(
                            Icons.Default.Language,
                            contentDescription = null,
                            tint = MiuixTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            "网页版",
                            color = MiuixTheme.colorScheme.primary,
                            style = MiuixTheme.textStyles.body2,
                            fontWeight = FontWeight.Medium
                        )
                    }
                },
                scrollBehavior = scrollBehavior
            )
        }
    ) { padding ->
        when {
            isLoading && detail == null -> {
                Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
            errorText != null && detail == null -> {
                Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(errorText ?: "加载失败", color = MiuixTheme.colorScheme.error)
                        Spacer(Modifier.height(12.dp))
                        AppPrimaryButton(onClick = { load() }) {
                            Text("重试", color = MiuixTheme.colorScheme.onPrimary)
                        }
                    }
                }
            }
            else -> {
                val d = detail
                val availableCount = holdings.count { it.isAvailable }
                ResponsiveWidthBox(modifier = Modifier.fillMaxSize().padding(padding)) {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        if (d != null) {
                            item {
                                ContentCard(modifier = Modifier.fillMaxWidth(), tint = libraryTint) {
                                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text(
                                            d.title,
                                            style = MiuixTheme.textStyles.title4,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MiuixTheme.colorScheme.onSurface
                                        )
                                        if (d.author.isNotEmpty()) {
                                            Text(
                                                d.author,
                                                style = MiuixTheme.textStyles.body2,
                                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                            )
                                        }
                                        val pub = listOf(d.publisher, d.pubYear).filter { it.isNotEmpty() }.joinToString(" · ")
                                        if (pub.isNotEmpty()) {
                                            Text(
                                                pub,
                                                style = MiuixTheme.textStyles.footnote1,
                                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                            )
                                        }
                                        HorizontalDivider(color = MiuixTheme.colorScheme.dividerLine)
                                        Row(
                                            Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(Modifier.weight(1f)) {
                                                if (d.callNo.isNotEmpty()) {
                                                    Text(
                                                        "索书号：${d.callNo}",
                                                        style = MiuixTheme.textStyles.footnote1.copy(fontFamily = FontFamily.Monospace),
                                                        color = MiuixTheme.colorScheme.onSurface
                                                    )
                                                }
                                                if (d.isbn.isNotEmpty()) {
                                                    Text(
                                                        "ISBN：${d.isbn}",
                                                        style = MiuixTheme.textStyles.footnote1.copy(fontFamily = FontFamily.Monospace),
                                                        color = MiuixTheme.colorScheme.onSurface
                                                    )
                                                }
                                            }
                                            StatusPill(
                                                text = "可借 $availableCount / ${holdings.size}",
                                                color = if (availableCount > 0) successTint else MiuixTheme.colorScheme.onSurfaceVariantSummary
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        item {
                            Text(
                                "馆藏分布（${holdings.size}）",
                                style = MiuixTheme.textStyles.headline1,
                                fontWeight = FontWeight.SemiBold,
                                color = MiuixTheme.colorScheme.onSurface
                            )
                        }

                        if (holdings.isEmpty()) {
                            item {
                                ContentCard(modifier = Modifier.fillMaxWidth(), cornerRadius = 16.dp) {
                                    Box(Modifier.fillMaxWidth().padding(20.dp), contentAlignment = Alignment.Center) {
                                        Text("暂无馆藏复本信息", color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                                    }
                                }
                            }
                        } else {
                            items(holdings, key = { it.itemId.ifBlank { it.barCode } }) { item ->
                                ContentCard(modifier = Modifier.fillMaxWidth(), cornerRadius = 16.dp) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                            Text(
                                                item.locationName.ifBlank { item.library },
                                                style = MiuixTheme.textStyles.body2,
                                                fontWeight = FontWeight.Medium,
                                                color = MiuixTheme.colorScheme.onSurface
                                            )
                                            Text(
                                                listOfNotNull(
                                                    item.callNo.takeIf { it.isNotEmpty() }?.let { "索书号：$it" },
                                                    item.barCode.takeIf { it.isNotEmpty() }?.let { "条码：$it" }
                                                ).joinToString(" · "),
                                                style = MiuixTheme.textStyles.footnote1,
                                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                            )
                                            if (item.vol.isNotEmpty()) {
                                                Text(
                                                    "卷期：${item.vol}",
                                                    style = MiuixTheme.textStyles.footnote2,
                                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                                )
                                            }
                                        }
                                        Spacer(Modifier.width(8.dp))
                                        val statusText = item.status.ifBlank { if (item.isAvailable) "可借" else "不可借" }
                                        StatusPill(
                                            text = statusText,
                                            color = if (item.isAvailable) successTint else MiuixTheme.colorScheme.onSurfaceVariantSummary
                                        )
                                    }
                                }
                            }
                        }

                        if (d != null && d.detailEntries.isNotEmpty()) {
                            item {
                                Text(
                                    "编目详情",
                                    style = MiuixTheme.textStyles.headline1,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MiuixTheme.colorScheme.onSurface
                                )
                            }
                            item {
                                ContentCard(modifier = Modifier.fillMaxWidth(), cornerRadius = 16.dp) {
                                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                        d.detailEntries.forEachIndexed { idx, (k, v) ->
                                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                Text(
                                                    k,
                                                    style = MiuixTheme.textStyles.footnote2,
                                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                                )
                                                Text(
                                                    v,
                                                    style = MiuixTheme.textStyles.footnote1,
                                                    color = MiuixTheme.colorScheme.onSurface
                                                )
                                            }
                                            if (idx < d.detailEntries.lastIndex) {
                                                HorizontalDivider(color = MiuixTheme.colorScheme.dividerLine)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
