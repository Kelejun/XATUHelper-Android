package com.xatune.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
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
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme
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

    val scrollBehavior = MiuixScrollBehavior()
    Scaffold(
        topBar = {
            TopAppBar(
                title = "通知公告",
                navigationIcon = {
                    AppBackIconButton(onClick = onBack)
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
                                contentDescription = if (showSearchBar) "关闭搜索" else "搜索",
                                tint = MiuixTheme.colorScheme.onSurface
                            )
                        }
                    }
                    IconButton(onClick = { openSubscriptions() }) {
                        Icon(
                            Icons.Default.Tune,
                            contentDescription = "订阅管理",
                            tint = MiuixTheme.colorScheme.onSurface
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
                .fillMaxSize()
        ) {
            if (subscribedIDs.isEmpty()) {
                NoticeEmptySubscriptionsView(onSelectSubscriptions = { openSubscriptions() })
            } else {
                Column(modifier = Modifier.fillMaxSize()) {
                    if (showSearchBar) {
                        SearchCapsuleBar(
                            value = searchText,
                            onValueChange = { searchText = it },
                            placeholder = "搜索标题或发布单位",
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)
                        )
                    }

                    LazyRow(
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        item(key = "filter_all") {
                            NoticeFilterChip(
                                title = "全部",
                                selected = selectedFilter == NoticeFilter.All,
                                isNeutralAll = true,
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

                    AppPullToRefresh(
                        isRefreshing = isRefreshing,
                        onRefresh = { scope.launch { service.refresh() } },
                        topAppBarScrollBehavior = scrollBehavior,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    ) {
                        if (filteredItems.isEmpty() && !isRefreshing) {
                            Column(modifier = Modifier.fillMaxSize()) {
                                if (failures.isNotEmpty()) {
                                    NoticeFailureBanner(
                                        failures = failures,
                                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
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
                                state = rememberPersistedLazyListState("campusNotices"),
                                modifier = Modifier
                                    .fillMaxSize()
                                    .nestedScroll(scrollBehavior.nestedScrollConnection),
                                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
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
    isNeutralAll: Boolean = false,
    onClick: () -> Unit
) {
    val dark = isSystemInDarkTheme()
    val tint = if (isNeutralAll) MiuixTheme.colorScheme.primary else rememberHarmonizedSemantic(CampusSemanticColors.notices(dark))
    SemanticFilterPill(
        label = title,
        selected = selected,
        tint = tint,
        onClick = onClick
    )
}

@Composable
private fun NoticeFailureBanner(
    failures: List<CampusNoticeSourceFailure>,
    modifier: Modifier = Modifier
) {
    val warnTint = rememberHarmonizedSemantic(CampusSemanticColors.warning(isSystemInDarkTheme()))
    ContentCard(
        tint = warnTint,
        cornerRadius = 16.dp,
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
                tint = warnTint,
                modifier = Modifier
                    .padding(top = 1.dp)
                    .size(18.dp)
            )
            Text(
                text = "部分源本次未获取到最新内容：" + failures.joinToString("、") {
                    "${it.sourceName}(${it.message})"
                },
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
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
        color = MiuixTheme.colorScheme.surfaceContainer,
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
                    style = MiuixTheme.textStyles.body2,
                    fontWeight = if (isRead) FontWeight.Normal else FontWeight.Medium,
                    color = if (isRead) {
                        MiuixTheme.colorScheme.onSurfaceVariantSummary
                    } else {
                        MiuixTheme.colorScheme.onSurface
                    },
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    StatusPill(
                        text = item.sourceShortName,
                        color = rememberHarmonizedSemantic(CampusSemanticColors.notices(isSystemInDarkTheme()))
                    )

                    Text(
                        text = item.publishedDate,
                        style = MiuixTheme.textStyles.footnote2,
                        fontFamily = FontFamily.Monospace,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                }
            }

            if (isRead) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = "已读",
                    tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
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
        shape = RoundedCornerShape(16.dp),
        color = MiuixTheme.colorScheme.surfaceContainer,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 10.dp)
            .clip(RoundedCornerShape(16.dp))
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
                CircularProgressIndicator(size = 16.dp, strokeWidth = 2.dp)
                Text(
                    text = "正在加载更早通知…",
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                )
            } else {
                Text(
                    text = "加载更早通知",
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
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
            .padding(20.dp),
        contentAlignment = Alignment.Center
    ) {
        EmptyState(
            title = "还没有订阅通知源",
            detail = "选择你关注的学院或校级部门，通知会按时间聚合在这里。",
            icon = Icons.Default.Newspaper,
            tint = CampusSemanticColors.notices(isSystemInDarkTheme()),
            primaryActionLabel = "选择订阅",
            onPrimaryAction = onSelectSubscriptions
        )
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
            .padding(20.dp),
        contentAlignment = Alignment.Center
    ) {
        EmptyState(
            title = if (isSearching) "没有匹配的通知" else "暂无通知",
            detail = if (isSearching) "换个关键词试试。" else "下拉刷新试试，或调整筛选条件。",
            icon = Icons.Default.Inbox,
            tint = CampusSemanticColors.notices(isSystemInDarkTheme()),
            primaryActionLabel = if (isFiltered) "查看全部" else "刷新",
            onPrimaryAction = if (isFiltered) onShowAll else onRefresh
        )
    }
}
