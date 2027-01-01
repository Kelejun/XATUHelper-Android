package com.xatune.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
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

@OptIn(ExperimentalMaterial3Api::class)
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

    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(
                title = {
                    Text(
                        if (isOnboarding) "选择订阅通知源" else "订阅管理",
                        fontWeight = FontWeight.SemiBold
                    )
                },
                actions = {
                    TextButton(onClick = { finish() }) {
                        Text("完成", fontWeight = FontWeight.SemiBold)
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
                OutlinedTextField(
                    value = searchText,
                    onValueChange = { searchText = it },
                    placeholder = { Text("搜索学院或部门") },
                    singleLine = true,
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    trailingIcon = {
                        if (searchText.isNotEmpty()) {
                            IconButton(onClick = { searchText = "" }) {
                                Icon(Icons.Default.Close, contentDescription = "清除")
                            }
                        }
                    },
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                )

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    grouped.forEach { (category, groupSources) ->
                        item(key = "header_${category.rawValue}") {
                            Text(
                                text = category.title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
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
        color = MaterialTheme.colorScheme.surfaceContainerLow,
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
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            Icon(
                imageVector = if (isSubscribed) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                contentDescription = if (isSubscribed) "已订阅" else "未订阅",
                tint = if (isSubscribed) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                }
            )
        }
    }
}
