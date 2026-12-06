package com.xatune.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xatune.app.data.LibraryService
import com.xatune.app.model.*
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

private enum class LibraryTab(val title: String) {
    HOME("首页"),
    SEARCH("检索"),
    LOANS("借阅"),
    HISTORY("历史")
}

private data class LibraryWebDest(val title: String, val url: String)
private data class LibraryBookRoute(val bibId: String, val title: String)

@OptIn(ExperimentalMaterial3Api::class)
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
        AlertDialog(
            onDismissRequest = { actionAlert = null },
            title = { Text("提示") },
            text = { Text(actionAlert ?: "") },
            confirmButton = {
                TextButton(onClick = { actionAlert = null }) { Text("好") }
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("图书馆", fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    TextButton(onClick = { openWeb("图书馆", "/index") }) {
                        Text("完整版")
                    }
                    Box {
                        IconButton(onClick = { menuExpanded = true }) {
                            Icon(Icons.Default.MoreVert, contentDescription = "更多")
                        }
                        DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                            DropdownMenuItem(
                                text = { Text("刷新当前页") },
                                onClick = {
                                    menuExpanded = false
                                    refreshCurrentTab(true)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("电子借书证") },
                                onClick = {
                                    menuExpanded = false
                                    openWeb("电子借书证", "/reader/eCard")
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("证件信息") },
                                onClick = {
                                    menuExpanded = false
                                    openWeb("证件信息", "/reader/certificateInfo")
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("读者挂失") },
                                onClick = {
                                    menuExpanded = false
                                    openWeb("读者挂失", "/reader/reportLoss")
                                }
                            )
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text("重新同步 CAS 会话") },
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
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            PrimaryTabRow(selectedTabIndex = selectedTab.ordinal) {
                LibraryTab.entries.forEach { tab ->
                    Tab(
                        selected = selectedTab == tab,
                        onClick = { selectedTab = tab },
                        text = { Text(tab.title, maxLines = 1) }
                    )
                }
            }

            if (errorText != null) {
                Surface(color = Color(0xFFFF9800).copy(alpha = 0.14f), modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Warning, contentDescription = null, tint = Color(0xFFF57C00), modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(errorText ?: "", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f), maxLines = 2)
                        TextButton(onClick = { openWeb("图书馆", "/index") }) { Text("网页版") }
                    }
                }
            }

            when (selectedTab) {
                LibraryTab.HOME -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        item {
                            Card(shape = RoundedCornerShape(16.dp)) {
                                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Default.LocalLibrary, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(36.dp))
                                        Spacer(Modifier.width(12.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                userInfo?.displayName?.ifBlank { defaultAccount } ?: defaultAccount.ifBlank { "西安工大读者" },
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            val sub = listOfNotNull(
                                                userInfo?.userId?.takeIf { it.isNotEmpty() },
                                                userInfo?.userGroupDesc?.takeIf { it.isNotEmpty() }
                                            ).joinToString(" · ")
                                            if (sub.isNotEmpty()) {
                                                Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                            userInfo?.dept?.takeIf { it.isNotEmpty() }?.let {
                                                Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                        }
                                        if (isLoading) CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                                    }
                                    if (!quotaText.isNullOrBlank()) {
                                        Text(
                                            listOfNotNull(
                                                "借阅额度：$quotaText",
                                                userInfo?.credit?.takeIf { it.isNotEmpty() }?.let { "积分：$it" },
                                                userInfo?.idStatusDesc?.takeIf { it.isNotEmpty() }
                                            ).joinToString("   "),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }

                        item {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                LibraryStatCard("当前借阅", stats?.loanCount ?: loans.size, Modifier.weight(1f)) {
                                    selectedTab = LibraryTab.LOANS
                                }
                                LibraryStatCard("即将到期", stats?.expireCount ?: 0, Modifier.weight(1f)) {
                                    openWeb("即将到期", "/reader/expiring")
                                }
                                LibraryStatCard("违章记录", stats?.unprocessedCount ?: 0, Modifier.weight(1f)) {
                                    openWeb("滞纳金与违章", "/reader/violation")
                                }
                                LibraryStatCard("预约", stats?.requestCount ?: 0, Modifier.weight(1f)) {
                                    openWeb("我的预约", "/reader/request")
                                }
                            }
                        }

                        item {
                            Text("常用功能", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        }

                        item {
                            Card(shape = RoundedCornerShape(16.dp)) {
                                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                                        LibraryQuickItem("馆藏检索", Icons.Default.Search, Modifier.weight(1f)) { selectedTab = LibraryTab.SEARCH }
                                        LibraryQuickItem("当前借阅", Icons.AutoMirrored.Filled.MenuBook, Modifier.weight(1f)) { selectedTab = LibraryTab.LOANS }
                                        LibraryQuickItem("借阅历史", Icons.Default.History, Modifier.weight(1f)) { selectedTab = LibraryTab.HISTORY }
                                        LibraryQuickItem("电子借书证", Icons.Default.QrCode, Modifier.weight(1f)) { openWeb("电子借书证", "/reader/eCard") }
                                    }
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                                        LibraryQuickItem("新书速递", Icons.Default.AutoAwesome, Modifier.weight(1f)) { openWeb("新书速递", "/newBook") }
                                        LibraryQuickItem("推荐书单", Icons.Default.Bookmarks, Modifier.weight(1f)) { openWeb("推荐书单", "/booklist") }
                                        LibraryQuickItem("图书荐购", Icons.Default.AddComment, Modifier.weight(1f)) { openWeb("图书荐购", "/suggestPurchase") }
                                        LibraryQuickItem("违章/滞纳金", Icons.Default.ErrorOutline, Modifier.weight(1f)) { openWeb("滞纳金与违章", "/reader/violation") }
                                    }
                                }
                            }
                        }

                        if (loans.isNotEmpty()) {
                            item {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text("在借图书", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                    TextButton(onClick = { selectedTab = LibraryTab.LOANS }) { Text("全部") }
                                }
                            }
                            items(loans.take(3), key = { it.loanId.ifBlank { it.barCode } }) { loan ->
                                Card(
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth().clickable {
                                        if (loan.bibId.isNotEmpty()) bookRoute = LibraryBookRoute(loan.bibId, loan.title)
                                    }
                                ) {
                                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Text(loan.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text("应还：${loan.dueDate}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                    }
                }

                LibraryTab.SEARCH -> {
                    Column(Modifier.fillMaxSize()) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box {
                                OutlinedButton(onClick = { fieldMenuExpanded = true }) {
                                    Text(searchField.label, maxLines = 1)
                                }
                                DropdownMenu(expanded = fieldMenuExpanded, onDismissRequest = { fieldMenuExpanded = false }) {
                                    LibrarySearchField.entries.forEach { field ->
                                        DropdownMenuItem(
                                            text = { Text(field.label) },
                                            onClick = {
                                                searchField = field
                                                fieldMenuExpanded = false
                                            }
                                        )
                                    }
                                }
                            }

                            OutlinedTextField(
                                value = searchText,
                                onValueChange = { searchText = it },
                                modifier = Modifier.weight(1f),
                                placeholder = { Text("书名、作者或关键词") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(onSearch = { performSearch(true) })
                            )

                            Button(
                                onClick = { performSearch(true) },
                                enabled = searchText.isNotBlank() && !isSearching
                            ) {
                                Text("搜索")
                            }
                        }

                        when {
                            isSearching && searchResults.isEmpty() -> {
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                            }
                            !hasSearched -> {
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    Text("支持按关键词、题名、责任者、主题或 ISBN 检索馆藏", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            searchResults.isEmpty() -> {
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    Text("未找到相关书目", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            else -> {
                                LazyColumn(
                                    modifier = Modifier.fillMaxSize(),
                                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    item {
                                        Text("共找到 $searchTotal 条结果", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    items(searchResults, key = { it.bibId }) { book ->
                                        Card(
                                            shape = RoundedCornerShape(12.dp),
                                            modifier = Modifier.fillMaxWidth().clickable {
                                                bookRoute = LibraryBookRoute(book.bibId, book.title)
                                            }
                                        ) {
                                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                Text(book.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                                val meta = listOf(book.author, book.publisher, book.pubYear).filter { it.isNotEmpty() }.joinToString(" · ")
                                                if (meta.isNotEmpty()) {
                                                    Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                }
                                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                                    Text(book.callNo, style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                    Text(
                                                        "可借 ${book.circCount}/${book.itemCount}",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = if (book.circCount > 0) Color(0xFF16A34A) else MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    if (searchResults.size < searchTotal) {
                                        item {
                                            TextButton(
                                                onClick = { performSearch(false) },
                                                modifier = Modifier.fillMaxWidth(),
                                                enabled = !isSearching
                                            ) {
                                                Text(if (isSearching) "加载中…" else "加载更多（${searchResults.size}/$searchTotal）")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                LibraryTab.LOANS -> {
                    when {
                        isLoading && loans.isEmpty() -> {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                        }
                        loans.isEmpty() -> {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text("当前没有在借图书", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        else -> {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                item {
                                    Card(shape = RoundedCornerShape(12.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text("借阅额度：${quotaText ?: loansTotal}", style = MaterialTheme.typography.bodyMedium)
                                            TextButton(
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
                                            ) { Text("全部续借") }
                                        }
                                    }
                                }
                                items(loans, key = { it.loanId.ifBlank { it.barCode } }) { loan ->
                                    Card(
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.fillMaxWidth().clickable {
                                            if (loan.bibId.isNotEmpty()) bookRoute = LibraryBookRoute(loan.bibId, loan.title)
                                        }
                                    ) {
                                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                            Text(loan.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                                            if (loan.author.isNotEmpty()) {
                                                Text(loan.author, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                                Column {
                                                    Text("借阅：${loan.loanDate}  应还：${loan.dueDate}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                    Text("条码：${loan.barCode}  已续借 ${loan.renewTimes} 次", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                }
                                                if (loan.canRenewTimes > 0) {
                                                    OutlinedButton(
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
                                                    ) { Text("续借") }
                                                } else {
                                                    Text("不可续借", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                    when {
                        isLoading && historyItems.isEmpty() -> {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                        }
                        historyItems.isEmpty() -> {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text("暂无借阅历史", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        else -> {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                item {
                                    Text("累计借阅 $historyTotal 本", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                items(historyItems, key = { "${it.bibId}_${it.barCode}_${it.loanDate}" }) { item ->
                                    Card(
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.fillMaxWidth().clickable {
                                            if (item.bibId.isNotEmpty()) bookRoute = LibraryBookRoute(item.bibId, item.title)
                                        }
                                    ) {
                                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                            Text(item.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                            if (item.location.isNotEmpty()) {
                                                Text("馆藏地：${item.location}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                            Text("借阅：${item.loanDate} · 归还：${item.returnDate}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                }
                                if (historyItems.size < historyTotal) {
                                    item {
                                        TextButton(
                                            onClick = { loadHistory(false) },
                                            modifier = Modifier.fillMaxWidth(),
                                            enabled = !isLoading
                                        ) {
                                            Text(if (isLoading) "加载中…" else "加载更多（${historyItems.size}/$historyTotal）")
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
private fun LibraryStatCard(
    title: String,
    count: Int,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(12.dp),
        modifier = modifier.clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                "$count",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (count > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
            )
            Text(title, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun LibraryQuickItem(
    title: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Column(
        modifier = modifier.clickable(onClick = onClick).padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, contentDescription = title, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
        Spacer(Modifier.height(4.dp))
        Text(title, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
