package com.xatune.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xatune.app.data.LibraryService
import com.xatune.app.model.*
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme

private enum class LibraryTab(val title: String) {
    HOME("首页"),
    SEARCH("检索"),
    LOANS("借阅"),
    HISTORY("历史")
}

private data class LibraryWebDest(val title: String, val url: String)
private data class LibraryBookRoute(val bibId: String, val title: String)
private data class LibraryQuickModule(
    val title: String,
    val icon: ImageVector,
    val color: Color,
    val onClick: () -> Unit
)

@Composable
fun LibraryScreen(
    service: LibraryService,
    defaultAccount: String,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val userInfo by service.userInfo.collectAsState()
    val stats by service.stats.collectAsState()
    val quotaText by service.loanQuotaText.collectAsState()

    var selectedTab by remember { mutableStateOf(LibraryTab.HOME) }
    var webDest by remember { mutableStateOf<LibraryWebDest?>(null) }
    var bookRoute by remember { mutableStateOf<LibraryBookRoute?>(null) }

    var searchText by remember { mutableStateOf("") }
    var searchField by remember { mutableStateOf(LibrarySearchField.ALL) }
    var fieldMenuExpanded by remember { mutableStateOf(false) }
    var searchResults by remember { mutableStateOf<List<LibrarySearchItem>>(emptyList()) }
    var searchTotal by remember { mutableIntStateOf(0) }
    var searchPage by remember { mutableIntStateOf(1) }
    var isSearching by remember { mutableStateOf(false) }
    var hasSearched by remember { mutableStateOf(false) }

    var loans by remember { mutableStateOf<List<LibraryLoanItem>>(emptyList()) }
    var loansTotal by remember { mutableIntStateOf(0) }
    var historyItems by remember { mutableStateOf<List<LibraryHistoryItem>>(emptyList()) }
    var historyTotal by remember { mutableIntStateOf(0) }
    var historyPage by remember { mutableIntStateOf(1) }

    var isLoading by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var actionAlert by remember { mutableStateOf<String?>(null) }
    var menuExpanded by remember { mutableStateOf(false) }

    fun openWeb(title: String, hashPath: String) {
        scope.launch {
            runCatching { service.ensureSession() }
            webDest = LibraryWebDest(title, LibraryConstants.webUrl(hashPath))
        }
    }

    fun refreshHome(force: Boolean = false) {
        scope.launch {
            isLoading = true
            errorText = null
            runCatching {
                service.ensureSession(forceRefresh = force)
                val info = async { service.fetchUserInfo() }
                val st = async { service.fetchUserStats() }
                val quota = async { service.fetchLoanQuota() }
                val l = async { service.fetchLoans(page = 1, pageSize = 5) }
                info.await()
                st.await()
                quota.await()
                l.await()
            }.onSuccess { loanPage ->
                loans = loanPage.items
                loansTotal = loanPage.total
            }.onFailure { err ->
                errorText = err.message ?: "加载失败"
            }
            isLoading = false
        }
    }

    fun performSearch(reset: Boolean) {
        val kw = searchText.trim()
        if (kw.isEmpty()) return
        val nextPage = if (reset) 1 else searchPage + 1
        scope.launch {
            isSearching = true
            errorText = null
            hasSearched = true
            runCatching {
                service.searchBooks(kw, searchField, nextPage, 20)
            }.onSuccess { res ->
                searchPage = nextPage
                searchResults = if (reset) res.items else searchResults + res.items
                searchTotal = res.total
            }.onFailure { err ->
                errorText = err.message ?: "检索失败"
            }
            isSearching = false
        }
    }

    fun loadLoans() {
        scope.launch {
            isLoading = true
            errorText = null
            runCatching {
                runCatching { service.fetchLoanQuota() }
                service.fetchLoans(page = 1, pageSize = 50)
            }.onSuccess { res ->
                loans = res.items
                loansTotal = res.total
            }.onFailure { err ->
                errorText = err.message ?: "加载当前借阅失败"
            }
            isLoading = false
        }
    }

    fun loadHistory(reset: Boolean) {
        val nextPage = if (reset) 1 else historyPage + 1
        scope.launch {
            isLoading = true
            errorText = null
            runCatching {
                service.fetchLoanHistory(page = nextPage, pageSize = 20)
            }.onSuccess { res ->
                historyPage = nextPage
                historyItems = if (reset) res.items else historyItems + res.items
                historyTotal = res.total
            }.onFailure { err ->
                errorText = err.message ?: "加载借阅历史失败"
            }
            isLoading = false
        }
    }

    fun refreshCurrentTab(force: Boolean) {
        when (selectedTab) {
            LibraryTab.HOME -> if (force || stats == null) refreshHome(force)
            LibraryTab.SEARCH -> Unit
            LibraryTab.LOANS -> if (force || loans.isEmpty()) loadLoans()
            LibraryTab.HISTORY -> if (force || historyItems.isEmpty()) loadHistory(true)
        }
    }

    if (webDest != null) {
        LibraryWebScreen(
            title = webDest!!.title,
            url = webDest!!.url,
            onClose = { webDest = null }
        )
        return
    }

    if (bookRoute != null) {
        LibraryBookDetailScreen(
            bibId = bookRoute!!.bibId,
            initialTitle = bookRoute!!.title,
            service = service,
            onBack = { bookRoute = null },
            onOpenWeb = { title, url ->
                bookRoute = null
                webDest = LibraryWebDest(title, url)
            }
        )
        return
    }

    LaunchedEffect(selectedTab) {
        refreshCurrentTab(false)
    }

    if (actionAlert != null) {
        AppAlertDialog(
            onDismissRequest = { actionAlert = null },
            title = "提示",
            summary = actionAlert ?: "",
            confirmText = "好",
            onConfirm = { actionAlert = null },
            dismissText = null
        )
    }

    val scrollBehavior = MiuixScrollBehavior()
    Scaffold(
        topBar = {
            TopAppBar(
                title = "图书馆",
                scrollBehavior = scrollBehavior,
                navigationIcon = { AppBackIconButton(onClick = onBack) },
                actions = {
                    AppTextActionButton(onClick = { openWeb("图书馆", "/index") }) {
                        Text(
                            "原网页",
                            color = MiuixTheme.colorScheme.primary,
                            style = MiuixTheme.textStyles.body2,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    Box {
                        IconButton(onClick = { menuExpanded = true }) {
                            Icon(
                                Icons.Default.MoreVert,
                                contentDescription = "更多",
                                tint = MiuixTheme.colorScheme.onSurface
                            )
                        }
                        AppDropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                            AppDropdownMenuItem(
                                text = "刷新当前页",
                                leadingIcon = { Icon(Icons.Default.Refresh, null, tint = MiuixTheme.colorScheme.onSurface) },
                                onClick = {
                                    menuExpanded = false
                                    refreshCurrentTab(true)
                                }
                            )
                            AppDropdownMenuItem(
                                text = "电子借书证",
                                leadingIcon = { Icon(Icons.Default.QrCode, null, tint = MiuixTheme.colorScheme.onSurface) },
                                onClick = {
                                    menuExpanded = false
                                    openWeb("电子借书证", "/reader/eCard")
                                }
                            )
                            AppDropdownMenuItem(
                                text = "证件信息",
                                leadingIcon = { Icon(Icons.Default.Badge, null, tint = MiuixTheme.colorScheme.onSurface) },
                                onClick = {
                                    menuExpanded = false
                                    openWeb("证件信息", "/reader/certificateInfo")
                                }
                            )
                            AppDropdownMenuItem(
                                text = "读者挂失",
                                leadingIcon = { Icon(Icons.Default.ReportProblem, null, tint = MiuixTheme.colorScheme.onSurface) },
                                onClick = {
                                    menuExpanded = false
                                    openWeb("读者挂失", "/reader/reportLoss")
                                }
                            )
                            HorizontalDivider(color = MiuixTheme.colorScheme.dividerLine)
                            AppDropdownMenuItem(
                                text = "重新同步 CAS 会话",
                                leadingIcon = { Icon(Icons.Default.Sync, null, tint = MiuixTheme.colorScheme.onSurface) },
                                onClick = {
                                    menuExpanded = false
                                    refreshHome(true)
                                }
                            )
                        }
                    }
                }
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
                AppSegmentedBar(
                    options = LibraryTab.entries.map { it.title },
                    selectedIndex = selectedTab.ordinal,
                    onSelect = { selectedTab = LibraryTab.entries[it] },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)
                )

                if (errorText != null && selectedTab != LibraryTab.HOME) {
                    Surface(
                        color = MiuixTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                errorText ?: "",
                                style = MiuixTheme.textStyles.footnote1,
                                color = MiuixTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.weight(1f),
                                maxLines = 2
                            )
                            AppTextActionButton(
                                onClick = { refreshCurrentTab(true) },
                                contentColor = MiuixTheme.colorScheme.onErrorContainer
                            ) {
                                Text("重试", color = MiuixTheme.colorScheme.onErrorContainer)
                            }
                        }
                    }
                }

                ExpressiveTabContent(
                    targetState = selectedTab,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    label = "libraryTab"
                ) { activeTab ->
                    when (activeTab) {
                        LibraryTab.HOME -> {
                            val dark = isSystemInDarkTheme()
                            val quickModules = listOf(
                                LibraryQuickModule("馆藏检索", Icons.Default.Search, rememberHarmonizedSemantic(CampusSemanticColors.library(dark))) { selectedTab = LibraryTab.SEARCH },
                                LibraryQuickModule("当前借阅", Icons.AutoMirrored.Filled.MenuBook, rememberHarmonizedSemantic(CampusSemanticColors.exam(dark))) { selectedTab = LibraryTab.LOANS },
                                LibraryQuickModule("借阅历史", Icons.Default.History, rememberHarmonizedSemantic(CampusSemanticColors.onlineStudy(dark))) { selectedTab = LibraryTab.HISTORY },
                                LibraryQuickModule("电子借书证", Icons.Default.QrCode, rememberHarmonizedSemantic(CampusSemanticColors.electricity(dark))) { openWeb("电子借书证", "/reader/eCard") },
                                LibraryQuickModule("新书速递", Icons.Default.AutoAwesome, rememberHarmonizedSemantic(CampusSemanticColors.checkin(dark))) { openWeb("新书速递", "/newBook") },
                                LibraryQuickModule("推荐书单", Icons.Default.Bookmarks, rememberHarmonizedSemantic(CampusSemanticColors.xgyj(dark))) { openWeb("推荐书单", "/booklist") },
                                LibraryQuickModule("图书荐购", Icons.Default.AddComment, rememberHarmonizedSemantic(CampusSemanticColors.plan(dark))) { openWeb("图书荐购", "/suggestPurchase") },
                                LibraryQuickModule("违章/滞纳金", Icons.Default.ErrorOutline, rememberHarmonizedSemantic(CampusSemanticColors.overdue(dark))) { openWeb("滞纳金与违章", "/reader/violation") }
                            )
                            AppPullToRefresh(
                                isRefreshing = isLoading,
                                onRefresh = { refreshHome(true) },
                                topAppBarScrollBehavior = scrollBehavior,
                                modifier = Modifier.fillMaxSize()
                            ) {
                                LazyColumn(
                                    state = rememberPersistedLazyListState("library:home"),
                                    modifier = Modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
                                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
                                    verticalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    errorText?.let { msg ->
                                        item {
                                            Surface(
                                                color = MiuixTheme.colorScheme.errorContainer,
                                                shape = RoundedCornerShape(12.dp),
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Row(
                                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Text(
                                                        msg,
                                                        style = MiuixTheme.textStyles.footnote1,
                                                        color = MiuixTheme.colorScheme.onErrorContainer,
                                                        modifier = Modifier.weight(1f),
                                                        maxLines = 2
                                                    )
                                                    AppTextActionButton(
                                                        onClick = { refreshHome(true) },
                                                        contentColor = MiuixTheme.colorScheme.onErrorContainer
                                                    ) {
                                                        Text("重试", color = MiuixTheme.colorScheme.onErrorContainer)
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    item {
                                        ContentCard(modifier = Modifier.fillMaxWidth()) {
                                            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                                ) {
                                                    if (LocalUnifiedPrimaryStyle.current || LocalSingleLayerIcons.current) {
                                                        SemanticIconBadge(
                                                            icon = Icons.Default.Person,
                                                            tint = if (LocalUnifiedPrimaryStyle.current) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onTertiaryContainer,
                                                            size = 44.dp,
                                                            iconSize = 24.dp,
                                                            cornerRadius = 22.dp
                                                        )
                                                    } else {
                                                        Box(
                                                            modifier = Modifier
                                                                .size(44.dp)
                                                                .clip(CircleShape)
                                                                .background(MiuixTheme.colorScheme.tertiaryContainer),
                                                            contentAlignment = Alignment.Center
                                                        ) {
                                                            Icon(
                                                                Icons.Default.Person,
                                                                contentDescription = null,
                                                                tint = MiuixTheme.colorScheme.onTertiaryContainer
                                                            )
                                                        }
                                                    }
                                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                        Text(
                                                            userInfo?.displayName?.ifBlank { defaultAccount } ?: defaultAccount.ifBlank { "西安工大读者" },
                                                            style = MiuixTheme.textStyles.headline1,
                                                            fontWeight = FontWeight.SemiBold,
                                                            color = MiuixTheme.colorScheme.onSurface
                                                        )
                                                        val detail = listOfNotNull(
                                                            userInfo?.userId?.takeIf { it.isNotEmpty() },
                                                            userInfo?.userGroupDesc?.takeIf { it.isNotEmpty() },
                                                            userInfo?.dept?.takeIf { it.isNotEmpty() }
                                                        ).joinToString(" · ")
                                                        if (detail.isNotEmpty()) {
                                                            Text(
                                                                detail,
                                                                style = MiuixTheme.textStyles.footnote1,
                                                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                                            )
                                                        }
                                                    }
                                                }
                                                if (!quotaText.isNullOrBlank()) {
                                                    Text(
                                                        listOfNotNull(
                                                            "借阅额度：$quotaText",
                                                            userInfo?.credit?.takeIf { it.isNotEmpty() }?.let { "积分：$it" },
                                                            userInfo?.idStatusDesc?.takeIf { it.isNotEmpty() }
                                                        ).joinToString(" · "),
                                                        style = MiuixTheme.textStyles.footnote1,
                                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    item {
                                        ContentCard(modifier = Modifier.fillMaxWidth()) {
                                            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                                Text("借阅概览", style = MiuixTheme.textStyles.subtitle, color = MiuixTheme.colorScheme.primary)
                                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                    LibraryStatItem("当前借阅", stats?.loanCount ?: loans.size, Modifier.weight(1f)) {
                                                        selectedTab = LibraryTab.LOANS
                                                    }
                                                    LibraryStatItem("即将到期", stats?.expireCount ?: 0, Modifier.weight(1f)) {
                                                        openWeb("即将到期", "/reader/expiring")
                                                    }
                                                    LibraryStatItem("违章记录", stats?.unprocessedCount ?: 0, Modifier.weight(1f)) {
                                                        openWeb("滞纳金与违章", "/reader/violation")
                                                    }
                                                    LibraryStatItem("预约", stats?.requestCount ?: 0, Modifier.weight(1f)) {
                                                        openWeb("我的预约", "/reader/request")
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    item {
                                        ContentCard(modifier = Modifier.fillMaxWidth()) {
                                            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                                Text("常用功能", style = MiuixTheme.textStyles.subtitle, color = MiuixTheme.colorScheme.primary)
                                                quickModules.chunked(4).forEach { row ->
                                                    Row(
                                                        modifier = Modifier.fillMaxWidth(),
                                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                    ) {
                                                        row.forEach { mod ->
                                                            Column(
                                                                modifier = Modifier
                                                                    .weight(1f)
                                                                    .clip(RoundedCornerShape(12.dp))
                                                                    .clickable(onClick = mod.onClick)
                                                                    .padding(vertical = 6.dp),
                                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                                verticalArrangement = Arrangement.spacedBy(6.dp)
                                                            ) {
                                                                SemanticIconBadge(
                                                                    icon = mod.icon,
                                                                    tint = mod.color,
                                                                    size = 42.dp,
                                                                    iconSize = 22.dp,
                                                                    cornerRadius = 12.dp,
                                                                    harmonize = false
                                                                )
                                                                Text(
                                                                    mod.title,
                                                                    style = MiuixTheme.textStyles.footnote2,
                                                                    color = MiuixTheme.colorScheme.onSurface,
                                                                    maxLines = 1,
                                                                    overflow = TextOverflow.Ellipsis
                                                                )
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    item {
                                        ContentCard(modifier = Modifier.fillMaxWidth()) {
                                            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                                Text("在借图书", style = MiuixTheme.textStyles.subtitle, color = MiuixTheme.colorScheme.primary)
                                                if (loans.isEmpty()) {
                                                    Text(
                                                        if (isLoading) "正在加载在借图书…" else "当前暂无在借图书",
                                                        style = MiuixTheme.textStyles.body2,
                                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                                    )
                                                } else {
                                                    loans.take(3).forEachIndexed { idx, loan ->
                                                        if (idx > 0) HorizontalDivider(color = MiuixTheme.colorScheme.dividerLine)
                                                        Column(
                                                            modifier = Modifier
                                                                .fillMaxWidth()
                                                                .clickable {
                                                                    if (loan.bibId.isNotEmpty()) bookRoute = LibraryBookRoute(loan.bibId, loan.title)
                                                                }
                                                                .padding(vertical = 4.dp),
                                                            verticalArrangement = Arrangement.spacedBy(2.dp)
                                                        ) {
                                                            Text(
                                                                loan.title,
                                                                style = MiuixTheme.textStyles.body2,
                                                                fontWeight = FontWeight.Medium,
                                                                color = MiuixTheme.colorScheme.onSurface,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis
                                                            )
                                                            Text(
                                                                "应还：${loan.dueDate}",
                                                                style = MiuixTheme.textStyles.footnote1,
                                                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                                            )
                                                        }
                                                    }
                                                    HorizontalDivider(color = MiuixTheme.colorScheme.dividerLine)
                                                    Row(
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .clickable { selectedTab = LibraryTab.LOANS }
                                                            .padding(vertical = 6.dp),
                                                        verticalAlignment = Alignment.CenterVertically
                                                    ) {
                                                        Text(
                                                            "查看全部借阅",
                                                            style = MiuixTheme.textStyles.body2,
                                                            color = MiuixTheme.colorScheme.primary,
                                                            modifier = Modifier.weight(1f)
                                                        )
                                                        Icon(
                                                            Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                                            contentDescription = null,
                                                            tint = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        LibraryTab.SEARCH -> {
                            val dark = isSystemInDarkTheme()
                            val libraryTint = rememberHarmonizedSemantic(CampusSemanticColors.library(dark))
                            val successTint = rememberHarmonizedSemantic(CampusSemanticColors.success(dark))
                            Column(Modifier.fillMaxSize()) {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    SearchCapsuleBar(
                                        value = searchText,
                                        onValueChange = { searchText = it },
                                        placeholder = "书名、作者或关键词",
                                        onSearch = { if (searchText.isNotBlank() && !isSearching) performSearch(true) }
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Box {
                                            SemanticFilterPill(
                                                label = searchField.label,
                                                selected = true,
                                                tint = libraryTint,
                                                harmonize = false,
                                                leadingIcon = Icons.Default.ArrowDropDown,
                                                onClick = { fieldMenuExpanded = true }
                                            )
                                            AppDropdownMenu(expanded = fieldMenuExpanded, onDismissRequest = { fieldMenuExpanded = false }) {
                                                LibrarySearchField.entries.forEach { field ->
                                                    AppDropdownMenuItem(
                                                        text = field.label,
                                                        selected = field == searchField,
                                                        onClick = {
                                                            searchField = field
                                                            fieldMenuExpanded = false
                                                        }
                                                    )
                                                }
                                            }
                                        }
                                        Spacer(Modifier.weight(1f))
                                        val canSearch = searchText.isNotBlank() && !isSearching
                                        AppPrimaryButton(
                                            onClick = { performSearch(true) },
                                            cornerRadius = 999.dp,
                                            enabled = canSearch
                                        ) {
                                            Text(
                                                "搜索",
                                                color = if (canSearch) MiuixTheme.colorScheme.onPrimary else MiuixTheme.colorScheme.disabledOnSurface
                                            )
                                        }
                                    }
                                }

                                when {
                                    isSearching && searchResults.isEmpty() -> {
                                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                                    }
                                    !hasSearched -> {
                                        Box(Modifier.fillMaxSize().padding(20.dp), contentAlignment = Alignment.Center) {
                                            EmptyState(
                                                title = "检索馆藏图书",
                                                detail = "支持按关键词、题名、责任者、主题或 ISBN 检索馆藏。",
                                                icon = Icons.Default.Search,
                                                tint = CampusSemanticColors.library(dark)
                                            )
                                        }
                                    }
                                    searchResults.isEmpty() -> {
                                        Box(Modifier.fillMaxSize().padding(20.dp), contentAlignment = Alignment.Center) {
                                            EmptyState(
                                                title = "未找到相关书目",
                                                detail = "试试更换关键词或检索字段。",
                                                icon = Icons.Default.SearchOff,
                                                tint = CampusSemanticColors.library(dark)
                                            )
                                        }
                                    }
                                    else -> {
                                        LazyColumn(
                                            state = rememberPersistedLazyListState("library:search"),
                                            modifier = Modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
                                            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                                            verticalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            item {
                                                Text(
                                                    "共找到 $searchTotal 条结果",
                                                    style = MiuixTheme.textStyles.footnote1,
                                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                                )
                                            }
                                            items(searchResults, key = { it.bibId }) { book ->
                                                ContentCard(
                                                    cornerRadius = 16.dp,
                                                    modifier = Modifier.fillMaxWidth(),
                                                    onClick = {
                                                        bookRoute = LibraryBookRoute(book.bibId, book.title)
                                                    }
                                                ) {
                                                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                        Text(
                                                            book.title,
                                                            style = MiuixTheme.textStyles.body1,
                                                            fontWeight = FontWeight.Medium,
                                                            color = MiuixTheme.colorScheme.onSurface,
                                                            maxLines = 2,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                        val meta = listOf(book.author, book.publisher, book.pubYear).filter { it.isNotEmpty() }.joinToString(" · ")
                                                        if (meta.isNotEmpty()) {
                                                            Text(
                                                                meta,
                                                                style = MiuixTheme.textStyles.footnote1,
                                                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis
                                                            )
                                                        }
                                                        Row(
                                                            Modifier.fillMaxWidth(),
                                                            horizontalArrangement = Arrangement.SpaceBetween,
                                                            verticalAlignment = Alignment.CenterVertically
                                                        ) {
                                                            Text(
                                                                book.callNo,
                                                                style = MiuixTheme.textStyles.footnote2.copy(fontFamily = FontFamily.Monospace),
                                                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                                            )
                                                            StatusPill(
                                                                text = "可借 ${book.circCount}/${book.itemCount}",
                                                                color = if (book.circCount > 0) successTint else MiuixTheme.colorScheme.onSurfaceVariantSummary
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                            if (searchResults.size < searchTotal) {
                                                item {
                                                    AppTextActionButton(
                                                        onClick = { performSearch(false) },
                                                        modifier = Modifier.fillMaxWidth(),
                                                        enabled = !isSearching
                                                    ) {
                                                        Text(
                                                            if (isSearching) "加载中…" else "加载更多（${searchResults.size}/$searchTotal）",
                                                            color = if (!isSearching) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.disabledOnSurface
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        LibraryTab.LOANS -> {
                            val dark = isSystemInDarkTheme()
                            when {
                                isLoading && loans.isEmpty() -> {
                                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                                }
                                loans.isEmpty() -> {
                                    Box(Modifier.fillMaxSize().padding(20.dp), contentAlignment = Alignment.Center) {
                                        EmptyState(
                                            title = "当前没有在借图书",
                                            detail = "借阅中的图书与应还日期会显示在这里。",
                                            icon = Icons.AutoMirrored.Filled.MenuBook,
                                            tint = CampusSemanticColors.library(dark)
                                        )
                                    }
                                }
                                else -> {
                                    LazyColumn(
                                        state = rememberPersistedLazyListState("library:loans"),
                                        modifier = Modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
                                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        item {
                                            ContentCard(modifier = Modifier.fillMaxWidth(), cornerRadius = 16.dp) {
                                                Row(
                                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Text(
                                                        "借阅额度：${quotaText ?: loansTotal}",
                                                        style = MiuixTheme.textStyles.body2,
                                                        color = MiuixTheme.colorScheme.onSurface
                                                    )
                                                    AppTextActionButton(
                                                        enabled = !isLoading,
                                                        onClick = {
                                                            scope.launch {
                                                                isLoading = true
                                                                runCatching { service.renewAllBooks() }
                                                                    .onSuccess { res ->
                                                                        actionAlert = "续借完成：成功 ${res.successCount} 本，失败 ${res.failureCount} 本"
                                                                        loadLoans()
                                                                    }
                                                                    .onFailure { err -> actionAlert = err.message ?: "全部续借失败" }
                                                                isLoading = false
                                                            }
                                                        }
                                                    ) {
                                                        Text(
                                                            "全部续借",
                                                            color = if (!isLoading) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.disabledOnSurface
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                        items(loans, key = { it.loanId.ifBlank { it.barCode } }) { loan ->
                                            ContentCard(
                                                cornerRadius = 16.dp,
                                                modifier = Modifier.fillMaxWidth(),
                                                onClick = {
                                                    if (loan.bibId.isNotEmpty()) bookRoute = LibraryBookRoute(loan.bibId, loan.title)
                                                }
                                            ) {
                                                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                                    Text(
                                                        loan.title,
                                                        style = MiuixTheme.textStyles.body1,
                                                        fontWeight = FontWeight.Medium,
                                                        color = MiuixTheme.colorScheme.onSurface
                                                    )
                                                    if (loan.author.isNotEmpty()) {
                                                        Text(
                                                            loan.author,
                                                            style = MiuixTheme.textStyles.footnote1,
                                                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                                        )
                                                    }
                                                    Row(
                                                        Modifier.fillMaxWidth(),
                                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                                        verticalAlignment = Alignment.CenterVertically
                                                    ) {
                                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                            Text(
                                                                "借阅：${loan.loanDate} · 应还：${loan.dueDate}",
                                                                style = MiuixTheme.textStyles.footnote1,
                                                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                                            )
                                                            Text(
                                                                "条码：${loan.barCode} · 已续借 ${loan.renewTimes} 次",
                                                                style = MiuixTheme.textStyles.footnote2,
                                                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                                            )
                                                        }
                                                        if (loan.canRenewTimes > 0) {
                                                            AppOutlinedButton(
                                                                enabled = !isLoading,
                                                                onClick = {
                                                                    scope.launch {
                                                                        isLoading = true
                                                                        runCatching { service.renewBook(loan.loanId) }
                                                                            .onSuccess { newDue ->
                                                                                actionAlert = "《${loan.title}》续借成功"
                                                                                loans = loans.map {
                                                                                    if (it.loanId == loan.loanId) {
                                                                                        it.copy(
                                                                                            dueDate = newDue.ifBlank { it.dueDate },
                                                                                            renewTimes = it.renewTimes + 1,
                                                                                            canRenewTimes = (it.canRenewTimes - 1).coerceAtLeast(0)
                                                                                        )
                                                                                    } else it
                                                                                }
                                                                            }
                                                                            .onFailure { err -> actionAlert = err.message ?: "续借失败" }
                                                                        isLoading = false
                                                                    }
                                                                }
                                                            ) {
                                                                Text(
                                                                    "续借",
                                                                    color = if (!isLoading) MiuixTheme.colorScheme.onSurface else MiuixTheme.colorScheme.disabledOnSurface
                                                                )
                                                            }
                                                        } else {
                                                            Text(
                                                                "不可续借",
                                                                style = MiuixTheme.textStyles.footnote2,
                                                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        LibraryTab.HISTORY -> {
                            val dark = isSystemInDarkTheme()
                            when {
                                isLoading && historyItems.isEmpty() -> {
                                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                                }
                                historyItems.isEmpty() -> {
                                    Box(Modifier.fillMaxSize().padding(20.dp), contentAlignment = Alignment.Center) {
                                        EmptyState(
                                            title = "暂无借阅历史",
                                            detail = "已归还的图书记录会展示在这里。",
                                            icon = Icons.Default.History,
                                            tint = CampusSemanticColors.library(dark)
                                        )
                                    }
                                }
                                else -> {
                                    LazyColumn(
                                        state = rememberPersistedLazyListState("library:loans"),
                                        modifier = Modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
                                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        item {
                                            Text(
                                                "累计借阅 $historyTotal 本",
                                                style = MiuixTheme.textStyles.footnote1,
                                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                            )
                                        }
                                        items(historyItems, key = { "${it.bibId}_${it.barCode}_${it.loanDate}" }) { item ->
                                            ContentCard(
                                                cornerRadius = 16.dp,
                                                modifier = Modifier.fillMaxWidth(),
                                                onClick = {
                                                    if (item.bibId.isNotEmpty()) bookRoute = LibraryBookRoute(item.bibId, item.title)
                                                }
                                            ) {
                                                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                                    Text(
                                                        item.title,
                                                        style = MiuixTheme.textStyles.body2,
                                                        fontWeight = FontWeight.Medium,
                                                        color = MiuixTheme.colorScheme.onSurface
                                                    )
                                                    if (item.location.isNotEmpty()) {
                                                        Text(
                                                            "馆藏地：${item.location}",
                                                            style = MiuixTheme.textStyles.footnote1,
                                                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                                        )
                                                    }
                                                    Text(
                                                        "借阅：${item.loanDate} · 归还：${item.returnDate}",
                                                        style = MiuixTheme.textStyles.footnote1,
                                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                                    )
                                                }
                                            }
                                        }
                                        if (historyItems.size < historyTotal) {
                                            item {
                                                AppTextActionButton(
                                                    onClick = { loadHistory(false) },
                                                    modifier = Modifier.fillMaxWidth(),
                                                    enabled = !isLoading
                                                ) {
                                                    Text(
                                                        if (isLoading) "加载中…" else "加载更多（${historyItems.size}/$historyTotal）",
                                                        color = if (!isLoading) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.disabledOnSurface
                                                    )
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
}

@Composable
private fun LibraryStatItem(
    title: String,
    count: Int,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            "$count",
            style = MiuixTheme.textStyles.headline1,
            fontWeight = FontWeight.SemiBold,
            color = if (count > 0) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface
        )
        Text(title, style = MiuixTheme.textStyles.footnote2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
    }
}
