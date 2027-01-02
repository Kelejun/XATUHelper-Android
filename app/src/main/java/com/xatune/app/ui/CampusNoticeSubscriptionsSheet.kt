package com.xatune.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Search
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.xatune.app.data.CampusNoticeService
import com.xatune.app.model.CampusNoticeCategory
import com.xatune.app.model.CampusNoticeSource

@Composable
fun CampusNoticeSubscriptionsScreen(
    service: CampusNoticeService,
    isOnboarding: Boolean,
    onDone: () -> Unit
) {
    val sources by service.sources.collectAsStateWithLifecycle()
    val subscribedIDs by service.subscribedSourceIDs.collectAsStateWithLifecycle()
    var searchText by remember { mutableStateOf("") }

    fun finish() {
        service.completeSubscriptionOnboarding()
        onDone()
    }

    BackHandler { finish() }

    val query = searchText.trim()
    val grouped = remember(sources, query) {
        CampusNoticeCategory.entries.mapNotNull { category ->
            val items = sources.filter { source ->
                source.category == category && (
                    query.isEmpty() ||
                        source.name.contains(query, ignoreCase = true) ||
                        source.shortName.contains(query, ignoreCase = true)
                    )
            }
            if (items.isEmpty()) null else category to items
        }
    }

    val scrollBehavior = MiuixScrollBehavior()
    Scaffold(
        topBar = {
            TopAppBar(
                title = if (isOnboarding) "选择订阅通知源" else "订阅管理",
                navigationIcon = {
                    if (!isOnboarding) {
                        AppBackIconButton(onClick = { finish() })
                    }
                },
                actions = {
                    AppTextActionButton(onClick = { finish() }) {
                        Text(
                            "完成",
                            fontWeight = FontWeight.SemiBold,
                            color = MiuixTheme.colorScheme.primary
                        )
                    }
                },
                scrollBehavior = scrollBehavior
            )
        }
    ) { padding ->
        ResponsiveWidthBox(
            modifier = Modifier
                .padding(padding)
                .consumeWindowInsets(padding)
                .imePadding()
                .fillMaxSize()
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                SearchCapsuleBar(
                    value = searchText,
                    onValueChange = { searchText = it },
                    placeholder = "搜索学院或部门",
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                )

                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .nestedScroll(scrollBehavior.nestedScrollConnection),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    grouped.forEach { (category, groupSources) ->
                        item(key = "header_${category.rawValue}") {
                            Text(
                                text = category.title,
                                style = MiuixTheme.textStyles.subtitle,
                                fontWeight = FontWeight.SemiBold,
                                color = MiuixTheme.colorScheme.primary,
                                modifier = Modifier.padding(start = 6.dp, top = 12.dp, bottom = 6.dp)
                            )
                        }
                        itemsIndexed(
                            items = groupSources,
                            key = { _, source -> source.id }
                        ) { index, source ->
                            SubscriptionSourceRow(
                                source = source,
                                isSubscribed = source.id in subscribedIDs,
                                shape = groupedItemShape(index, groupSources.size),
                                onToggle = { service.toggleSubscription(source.id) }
                            )
                        }
                    }
                    item(key = "bottom_spacer") {
                        Spacer(Modifier.height(24.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun SubscriptionSourceRow(
    source: CampusNoticeSource,
    isSubscribed: Boolean,
    shape: androidx.compose.ui.graphics.Shape,
    onToggle: () -> Unit
) {
    Surface(
        shape = shape,
        color = MiuixTheme.colorScheme.surfaceContainer,
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .clickable(onClick = onToggle)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = source.name,
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            Icon(
                imageVector = if (isSubscribed) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                contentDescription = if (isSubscribed) "已订阅" else "未订阅",
                tint = if (isSubscribed) {
                    MiuixTheme.colorScheme.primary
                } else {
                    MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.5f)
                }
            )
        }
    }
}
