package com.xatune.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.xatune.app.data.CampusNoticeService
import com.xatune.app.model.CampusNoticeItem
import com.xatune.app.model.CampusNoticeSourceFailure
import kotlinx.coroutines.launch

private sealed interface NoticeFilter {
    data object All : NoticeFilter
    data object Unread : NoticeFilter
    data class Source(val sourceID: String) : NoticeFilter
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CampusNoticesScreen(
    service: CampusNoticeService,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val sources by service.sources.collectAsStateWithLifecycle()
    val subscribedIDs by service.subscribedSourceIDs.collectAsStateWithLifecycle()
    val items by service.items.collectAsStateWithLifecycle()
    val readIDs by service.readIDs.collectAsStateWithLifecycle()
    val failures by service.failures.collectAsStateWithLifecycle()
    val isRefreshing by service.isRefreshing.collectAsStateWithLifecycle()
    val isLoadingMore by service.isLoadingMore.collectAsStateWithLifecycle()
    val needsOnboarding by service.needsSubscriptionOnboarding.collectAsStateWithLifecycle()
    val nextPageMap by service.nextPageURLBySource.collectAsStateWithLifecycle()

    var selectedFilter by remember { mutableStateOf<NoticeFilter>(NoticeFilter.All) }
    var searchText by remember { mutableStateOf("") }
    var showSearchBar by remember { mutableStateOf(false) }
    var showSubscriptions by remember { mutableStateOf(false) }
    var initialSubscriptionsSnapshot by remember { mutableStateOf<Set<String>>(emptySet()) }
    var selectedDetail by remember { mutableStateOf<CampusNoticeItem?>(null) }

    fun openSubscriptions() {
        initialSubscriptionsSnapshot = subscribedIDs
        showSubscriptions = true
    }

    LaunchedEffect(Unit) {
        if (service.needsSubscriptionOnboarding.value) {
            openSubscriptions()
        } else {
            service.refreshIfNeeded()
        }
    }

    selectedDetail?.let { detailItem ->
        CampusNoticeDetailScreen(
            service = service,
            item = detailItem,
            onBack = { selectedDetail = null }
        )
        return
    }

    if (showSubscriptions) {
        CampusNoticeSubscriptionsScreen(
            service = service,
            isOnboarding = needsOnboarding,
            onDone = {
                showSubscriptions = false
                service.completeSubscriptionOnboarding()
                val currentSubs = service.subscribedSourceIDs.value
                if (currentSubs != initialSubscriptionsSnapshot) {
                    val activeFilter = selectedFilter
                    if (activeFilter is NoticeFilter.Source && activeFilter.sourceID !in currentSubs) {
                        selectedFilter = NoticeFilter.All
                    }
                    scope.launch { service.refresh() }
                }
            }
        )
        return
    }

    BackHandler {
        if (showSearchBar) {
            showSearchBar = false
            searchText = ""
        } else {
            onBack()
        }
    }

    val subscribedSources = remember(sources, subscribedIDs) {
        sources.filter { it.id in subscribedIDs }
    }
    val unreadCount = remember(items, readIDs) {
        items.count { it.id !in readIDs }
    }
    val activeSourceID = (selectedFilter as? NoticeFilter.Source)?.sourceID
    val canLoadMore = remember(nextPageMap, subscribedIDs, activeSourceID) {
        if (activeSourceID != null) {
            nextPageMap[activeSourceID] != null
        } else {
            subscribedIDs.any { nextPageMap[it] != null }
        }
    }

    val query = searchText.trim()
    val filteredItems = remember(items, selectedFilter, readIDs, query) {
        items.filter { item ->
            val matchesFilter = when (val f = selectedFilter) {
                NoticeFilter.All -> true
                NoticeFilter.Unread -> item.id !in readIDs
                is NoticeFilter.Source -> item.sourceID == f.sourceID
            }
            if (!matchesFilter) return@filter false
            if (query.isEmpty()) return@filter true
            item.title.contains(query, ignoreCase = true) ||
                item.sourceName.contains(query, ignoreCase = true) ||
                item.sourceShortName.contains(query, ignoreCase = true)
        }
    }

    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(
                title = { Text("通知公告", fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    if (subscribedIDs.isNotEmpty()) {
                        IconButton(onClick = {
                            if (showSearchBar) {
                                showSearchBar = false
                                searchText = ""
                            } else {
                                showSearchBar = true
                            }
                        }) {
                            Icon(
                                imageVector = if (showSearchBar) Icons.Default.Close else Icons.Default.Search,
                                contentDescription = if (showSearchBar) "关闭搜索" else "搜索"
                            )
                        }
                    }
                    IconButton(onClick = { openSubscriptions() }) {
                        Icon(Icons.Default.Tune, contentDescription = "订阅管理")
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
                .fillMaxSize()
        ) {
            if (subscribedIDs.isEmpty()) {
                NoticeEmptySubscriptionsView(onSelectSubscriptions = { openSubscriptions() })
            } else {
                Column(modifier = Modifier.fillMaxSize()) {
                    if (showSearchBar) {
                        OutlinedTextField(
                            value = searchText,
                            onValueChange = { searchText = it },
                            placeholder = { Text("搜索标题或发布单位") },
                            singleLine = true,
                            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                            trailingIcon = {
                                if (searchText.isNotEmpty()) {
                                    IconButton(onClick = { searchText = "" }) {
                                        Icon(Icons.Default.Close, contentDescription = "清除")
                                    }
                                }
                            },
                            shape = CircleShape,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 6.dp)
                        )
                    }

                    LazyRow(
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        item(key = "filter_all") {
                            NoticeFilterChip(
                                title = "全部",
                                selected = selectedFilter == NoticeFilter.All,
                                onClick = { selectedFilter = NoticeFilter.All }
                            )
                        }
                        item(key = "filter_unread") {
                            NoticeFilterChip(
                                title = if (unreadCount > 0) "未读 $unreadCount" else "未读",
                                selected = selectedFilter == NoticeFilter.Unread,
                                onClick = { selectedFilter = NoticeFilter.Unread }
                            )
                        }
                        items(subscribedSources, key = { "filter_${it.id}" }) { source ->
                            NoticeFilterChip(
                                title = source.shortName,
                                selected = selectedFilter == NoticeFilter.Source(source.id),
                                onClick = { selectedFilter = NoticeFilter.Source(source.id) }
                            )
                        }
                    }

                    PullToRefreshBox(
                        isRefreshing = isRefreshing,
                        onRefresh = { scope.launch { service.refresh() } },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    ) {
                        if (filteredItems.isEmpty() && !isRefreshing) {
                            Column(modifier = Modifier.fillMaxSize()) {
                                if (failures.isNotEmpty()) {
                                    NoticeFailureBanner(
                                        failures = failures,
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                                    )
                                }
                                NoticeEmptyListView(
                                    isSearching = query.isNotEmpty(),
                                    isFiltered = selectedFilter != NoticeFilter.All,
                                    onShowAll = { selectedFilter = NoticeFilter.All },
                                    onRefresh = { scope.launch { service.refresh() } }
                                )
                            }
                        } else {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                if (failures.isNotEmpty()) {
                                    item(key = "failure_banner") {
                                        NoticeFailureBanner(
                                            failures = failures,
                                            modifier = Modifier.padding(bottom = 10.dp)
                                        )
                                    }
                                }

                                itemsIndexed(
                                    items = filteredItems,
                                    key = { _, item -> item.id }
                                ) { index, item ->
                                    NoticeListItemRow(
                                        item = item,
                                        isRead = item.id in readIDs,
                                        shape = groupedItemShape(index, filteredItems.size),
                                        onClick = { selectedDetail = item }
                                    )
                                }

                                if (query.isEmpty() && selectedFilter != NoticeFilter.Unread && canLoadMore) {
                                    item(key = "load_more") {
                                        NoticeLoadMoreFooter(
                                            isLoadingMore = isLoadingMore,
                                            isRefreshing = isRefreshing,
                                            onLoadMore = {
                                                scope.launch { service.loadMore(activeSourceID) }
                                            }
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
        }
    }
}

@Composable
private fun NoticeFilterChip(
    title: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(999.dp)
    Surface(
        shape = shape,
        color = if (selected) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        modifier = Modifier
            .clip(shape)
            .clickable(onClick = onClick)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) {
                MaterialTheme.colorScheme.onPrimary
            } else {
                MaterialTheme.colorScheme.onSurface
            },
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
        )
    }
}

@Composable
private fun NoticeFailureBanner(
    failures: List<CampusNoticeSourceFailure>,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Default.WifiOff,
                contentDescription = null,
                tint = Color(0xFFE67E22),
                modifier = Modifier
                    .padding(top = 1.dp)
                    .size(18.dp)
            )
            Text(
                text = "部分源本次未获取到最新内容：" + failures.joinToString("、") {
                    "${it.sourceName}(${it.message})"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun NoticeListItemRow(
    item: CampusNoticeItem,
    isRead: Boolean,
    shape: Shape,
    onClick: () -> Unit
) {
    Surface(
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (isRead) FontWeight.Normal else FontWeight.Medium,
                    color = if (isRead) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                        shape = RoundedCornerShape(999.dp)
                    ) {
                        Text(
                            text = item.sourceShortName,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                        )
                    }

                    Text(
                        text = item.publishedDate,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (isRead) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = "已读",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun NoticeLoadMoreFooter(
    isLoadingMore: Boolean,
    isRefreshing: Boolean,
    onLoadMore: () -> Unit
) {
    LaunchedEffect(Unit) {
        if (!isLoadingMore && !isRefreshing) {
            onLoadMore()
        }
    }
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 10.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(enabled = !isLoadingMore && !isRefreshing, onClick = onLoadMore)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isLoadingMore) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                Text(
                    text = "正在加载更早通知…",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Text(
                    text = "加载更早通知",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun NoticeEmptySubscriptionsView(onSelectSubscriptions: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Newspaper,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(48.dp)
            )
            Text(
                text = "还没有订阅通知源",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "选择你关注的学院或校级部门，通知会按时间聚合在这里。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(4.dp))
            Button(onClick = onSelectSubscriptions) {
                Text("选择订阅")
            }
        }
    }
}

@Composable
private fun NoticeEmptyListView(
    isSearching: Boolean,
    isFiltered: Boolean,
    onShowAll: () -> Unit,
    onRefresh: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Inbox,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(44.dp)
            )
            Text(
                text = if (isSearching) "没有匹配的通知" else "暂无通知",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = if (isSearching) "换个关键词试试。" else "下拉刷新试试，或调整筛选条件。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (isFiltered) {
                OutlinedButton(onClick = onShowAll) {
                    Text("查看全部")
                }
            } else {
                OutlinedButton(onClick = onRefresh) {
                    Text("刷新")
                }
            }
        }
    }
}
