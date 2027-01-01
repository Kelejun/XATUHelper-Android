package com.xatune.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.xatune.app.data.XgYjService
import com.xatune.app.model.*
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

private enum class XgYjTab(val label: String) {
    HOME("首页"),
    SCORE("二课成绩"),
    ACTIVITIES("活动"),
    MINE("我的"),
    WAIT_SIGN("待签到")
}

private data class XgYjWebDest(val title: String, val url: String, val seed: Map<String, String>? = null)
private data class XgYjActivityDest(val id: String, val title: String)

private data class XgYjQuickModule(
    val title: String,
    val icon: ImageVector,
    val color: Color,
    val tab: XgYjTab? = null,
    val route: String? = null
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun XgYjScreen(
    service: XgYjService,
    defaultAccount: String,
    onBack: () -> Unit
) {
    val auth by service.authState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    var selectedTab by rememberSaveable { mutableStateOf(XgYjTab.HOME) }
    var searchText by rememberSaveable { mutableStateOf("") }

    var summary by remember { mutableStateOf<XgYjAchievementSummary?>(null) }
    var transcript by remember { mutableStateOf<List<XgYjTranscriptItem>>(emptyList()) }
    var activities by remember { mutableStateOf<List<XgYjActivityItem>>(emptyList()) }
    var myActivities by remember { mutableStateOf<List<XgYjActivityItem>>(emptyList()) }
    var waitSigns by remember { mutableStateOf<List<XgYjSignItem>>(emptyList()) }

    var isLoading by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }

    var webDest by remember { mutableStateOf<XgYjWebDest?>(null) }
    var activityDest by remember { mutableStateOf<XgYjActivityDest?>(null) }
    var showOverflow by remember { mutableStateOf(false) }

    suspend fun loadHome() {
        isLoading = true
        errorText = null
        runCatching {
            coroutineScope {
                val acts = async { service.fetchActivities(search = "") }
                val signs = async { service.fetchWaitSign() }
                acts.await().list to signs.await().list
            }
        }.onSuccess { (acts, signs) ->
            activities = acts
            waitSigns = signs
        }.onFailure {
            errorText = it.message ?: "加载失败"
        }
        isLoading = false
    }

    suspend fun loadScores() {
        isLoading = true
        errorText = null
        runCatching {
            coroutineScope {
                val s = async { service.fetchAchievement() }
                val t = async { service.fetchTranscript() }
                s.await() to t.await().list
            }
        }.onSuccess { (s, t) ->
            summary = s
            transcript = t
        }.onFailure {
            errorText = it.message ?: "加载二课成绩失败"
        }
        isLoading = false
    }

    suspend fun loadActivities(query: String = searchText) {
        isLoading = true
        errorText = null
        runCatching { service.fetchActivities(search = query).list }
            .onSuccess { activities = it }
            .onFailure { errorText = it.message ?: "加载活动失败" }
        isLoading = false
    }

    suspend fun loadMyActivities() {
        isLoading = true
        errorText = null
        runCatching { service.fetchMyActivities().list }
            .onSuccess { myActivities = it }
            .onFailure { errorText = it.message ?: "加载我的活动失败" }
        isLoading = false
    }

    suspend fun loadWaitSign() {
        isLoading = true
        errorText = null
        runCatching { service.fetchWaitSign().list }
            .onSuccess { waitSigns = it }
            .onFailure { errorText = it.message ?: "加载待签到失败" }
        isLoading = false
    }

    suspend fun refreshCurrentTab(force: Boolean) {
        if (!auth.isConfigured) return
        when (selectedTab) {
            XgYjTab.HOME -> if (force || activities.isEmpty()) loadHome()
            XgYjTab.SCORE -> if (force || (summary == null && transcript.isEmpty())) loadScores()
            XgYjTab.ACTIVITIES -> if (force || activities.isEmpty()) loadActivities()
            XgYjTab.MINE -> if (force || myActivities.isEmpty()) loadMyActivities()
            XgYjTab.WAIT_SIGN -> if (force || waitSigns.isEmpty()) loadWaitSign()
        }
    }

    fun logoutXgYj() {
        service.clearSession(clearWebStorage = true)
        summary = null
        transcript = emptyList()
        activities = emptyList()
        myActivities = emptyList()
        waitSigns = emptyList()
        errorText = null
        selectedTab = XgYjTab.HOME
    }

    // Sub-routes
    val currentWeb = webDest
    if (currentWeb != null) {
        BackHandler { webDest = null }
        XgYjWebScreen(
            title = currentWeb.title,
            url = currentWeb.url,
            localStorageSeed = currentWeb.seed ?: service.localStorageSeed(),
            onClose = { webDest = null }
        )
        return
    }

    val currentActivity = activityDest
    if (currentActivity != null) {
        BackHandler { activityDest = null }
        XgYjActivityDetailScreen(
            service = service,
            activityId = currentActivity.id,
            initialTitle = currentActivity.title,
            onBack = { activityDest = null },
            onOpenWeb = { title, url ->
                webDest = XgYjWebDest(title = title, url = url)
            }
        )
        return
    }

    LaunchedEffect(auth.isConfigured, selectedTab) {
        if (auth.isConfigured) {
            refreshCurrentTab(force = false)
        }
    }

    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(
                title = { Text("西工印迹", fontWeight = FontWeight.SemiBold) },
                scrollBehavior = scrollBehavior,
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
                    }
                },
                actions = {
                    if (auth.isConfigured) {
                        TextButton(onClick = {
                            webDest = XgYjWebDest("西工印迹", XgYjConstants.HOME_URL)
                        }) {
                            Text("原网页")
                        }
                        Box {
                            IconButton(onClick = { showOverflow = true }) {
                                Icon(Icons.Default.MoreVert, "更多选项")
                            }
                            DropdownMenu(expanded = showOverflow, onDismissRequest = { showOverflow = false }) {
                                DropdownMenuItem(
                                    text = { Text("刷新当前页") },
                                    leadingIcon = { Icon(Icons.Default.Refresh, null) },
                                    onClick = {
                                        showOverflow = false
                                        scope.launch { refreshCurrentTab(force = true) }
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("网页签到页") },
                                    leadingIcon = { Icon(Icons.Default.QrCodeScanner, null) },
                                    onClick = {
                                        showOverflow = false
                                        webDest = XgYjWebDest("待签到", "https://win.9xueqi.com/#/waitSign")
                                    }
                                )
                                HorizontalDivider()
                                DropdownMenuItem(
                                    text = { Text("退出西工印迹账号", color = MaterialTheme.colorScheme.error) },
                                    leadingIcon = {
                                        Icon(Icons.AutoMirrored.Filled.Logout, null, tint = MaterialTheme.colorScheme.error)
                                    },
                                    onClick = {
                                        showOverflow = false
                                        logoutXgYj()
                                    }
                                )
                            }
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
            if (!auth.isConfigured) {
                XgYjLoginView(
                    service = service,
                    defaultAccount = defaultAccount,
                    onSuccess = {
                        scope.launch { refreshCurrentTab(force = true) }
                    },
                    onOpenWebLogin = {
                        webDest = XgYjWebDest(
                            title = "西工印迹",
                            url = XgYjConstants.LOGIN_URL,
                            seed = mapOf(
                                "schoolId" to XgYjConstants.SCHOOL_ID,
                                "schoolName" to XgYjConstants.SCHOOL_NAME,
                                "schoologo" to XgYjConstants.SCHOOL_LOGO,
                                "appWebsiteNavTitle" to "第二课堂",
                                "systemName" to ""
                            )
                        )
                    }
                )
            } else {
                Column(Modifier.fillMaxSize()) {
                    PrimaryScrollableTabRow(
                        selectedTabIndex = selectedTab.ordinal,
                        edgePadding = 16.dp
                    ) {
                        XgYjTab.entries.forEach { tab ->
                            Tab(
                                selected = selectedTab == tab,
                                onClick = { selectedTab = tab },
                                text = { Text(tab.label, maxLines = 1) }
                            )
                        }
                    }

                    val hourUnit = auth.userInfo?.effectiveHourUnit ?: "学时"
                    ExpressiveTabContent(targetState = selectedTab, modifier = Modifier.weight(1f).fillMaxWidth(), label = "xgyjTab") { activeTab ->
                    when (activeTab) {
                        XgYjTab.HOME -> XgYjHomeTab(
                            auth = auth,
                            waitSigns = waitSigns,
                            activities = activities,
                            isLoading = isLoading,
                            errorText = errorText,
                            hourUnit = hourUnit,
                            onRefresh = { scope.launch { loadHome() } },
                            onRetry = { scope.launch { refreshCurrentTab(force = true) } },
                            onSelectTab = { selectedTab = it },
                            onOpenWeb = { title, route -> webDest = XgYjWebDest(title, route) },
                            onOpenActivity = { id, title -> activityDest = XgYjActivityDest(id, title) }
                        )
                        XgYjTab.SCORE -> XgYjScoreTab(
                            auth = auth,
                            summary = summary,
                            transcript = transcript,
                            isLoading = isLoading,
                            errorText = errorText,
                            hourUnit = hourUnit,
                            onRefresh = { scope.launch { loadScores() } },
                            onRetry = { scope.launch { refreshCurrentTab(force = true) } },
                            onOpenWebReport = {
                                webDest = XgYjWebDest("二课成绩单", "https://win.9xueqi.com/#/scoreReport")
                            }
                        )
                        XgYjTab.ACTIVITIES -> XgYjActivitiesTab(
                            activities = activities,
                            searchText = searchText,
                            onSearchChange = { next ->
                                searchText = next
                                if (next.isEmpty()) {
                                    scope.launch { loadActivities("") }
                                }
                            },
                            onSearchSubmit = { scope.launch { loadActivities(searchText) } },
                            isLoading = isLoading,
                            errorText = errorText,
                            hourUnit = hourUnit,
                            onRefresh = { scope.launch { loadActivities(searchText) } },
                            onRetry = { scope.launch { refreshCurrentTab(force = true) } },
                            onOpenActivity = { id, title -> activityDest = XgYjActivityDest(id, title) }
                        )
                        XgYjTab.MINE -> XgYjMyActivitiesTab(
                            myActivities = myActivities,
                            isLoading = isLoading,
                            errorText = errorText,
                            hourUnit = hourUnit,
                            onRefresh = { scope.launch { loadMyActivities() } },
                            onRetry = { scope.launch { refreshCurrentTab(force = true) } },
                            onOpenActivity = { id, title -> activityDest = XgYjActivityDest(id, title) }
                        )
                        XgYjTab.WAIT_SIGN -> XgYjWaitSignTab(
                            waitSigns = waitSigns,
                            isLoading = isLoading,
                            errorText = errorText,
                            onRefresh = { scope.launch { loadWaitSign() } },
                            onRetry = { scope.launch { refreshCurrentTab(force = true) } },
                            onOpenActivity = { id, title -> activityDest = XgYjActivityDest(id, title) }
                        )
                    }
                    }
                }
            }
        }
    }
}

@Composable
private fun XgYjLoginView(
    service: XgYjService,
    defaultAccount: String,
    onSuccess: () -> Unit,
    onOpenWebLogin: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var account by rememberSaveable { mutableStateOf(defaultAccount) }
    var password by rememberSaveable { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var isSubmitting by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }

    fun submit() {
        if (isSubmitting || account.isBlank() || password.isEmpty()) return
        scope.launch {
            isSubmitting = true
            errorText = null
            runCatching { service.login(account, password) }
                .onSuccess { onSuccess() }
                .onFailure { errorText = it.message ?: "登录失败" }
            isSubmitting = false
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            ContentCard(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("登录西工印迹（第二课堂）", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        "西工印迹采用与统一身份验证不同的账号密码，请重新登录",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        item {
            ContentCard(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = account,
                        onValueChange = { account = it },
                        label = { Text("学号 / 账号") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("第二课堂密码") },
                        singleLine = true,
                        visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            imeAction = ImeAction.Done
                        ),
                        keyboardActions = KeyboardActions(onDone = { submit() }),
                        trailingIcon = {
                            IconButton(onClick = { showPassword = !showPassword }) {
                                Icon(
                                    if (showPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    if (showPassword) "隐藏密码" else "显示密码"
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )

                    errorText?.let { msg ->
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                msg,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }

                    Button(
                        onClick = { submit() },
                        enabled = !isSubmitting && account.isNotBlank() && password.isNotEmpty(),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (isSubmitting) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                        } else {
                            Text("登录")
                        }
                    }
                }
            }
        }

        item {
            OutlinedButton(
                onClick = onOpenWebLogin,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("直接打开网页版西工印迹")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun XgYjHomeTab(
    auth: com.xatune.app.data.XgYjAuthState,
    waitSigns: List<XgYjSignItem>,
    activities: List<XgYjActivityItem>,
    isLoading: Boolean,
    errorText: String?,
    hourUnit: String,
    onRefresh: () -> Unit,
    onRetry: () -> Unit,
    onSelectTab: (XgYjTab) -> Unit,
    onOpenWeb: (String, String) -> Unit,
    onOpenActivity: (String, String) -> Unit
) {
    val modules = remember {
        listOf(
            XgYjQuickModule("二课成绩", Icons.Default.Assessment, Color(0xFF00897B), tab = XgYjTab.SCORE),
            XgYjQuickModule("活动广场", Icons.Default.AutoAwesome, Color(0xFF1E88E5), tab = XgYjTab.ACTIVITIES),
            XgYjQuickModule("我的活动", Icons.Default.AssignmentInd, Color(0xFF5E35B1), tab = XgYjTab.MINE),
            XgYjQuickModule("待签到", Icons.Default.Verified, Color(0xFFFB8C00), tab = XgYjTab.WAIT_SIGN),
            XgYjQuickModule("奖项申报", Icons.Default.EmojiEvents, Color(0xFFD81B60), route = "https://win.9xueqi.com/#/service/declare"),
            XgYjQuickModule("学生组织", Icons.Default.Groups, Color(0xFF8E24AA), route = "https://win.9xueqi.com/#/service/organize"),
            XgYjQuickModule("打卡", Icons.Default.EventAvailable, Color(0xFF43A047), route = "https://win.9xueqi.com/#/service/clock"),
            XgYjQuickModule("问卷调查", Icons.Default.Quiz, Color(0xFF00ACC1), route = "https://win.9xueqi.com/#/questionList"),
            XgYjQuickModule("学分置换", Icons.Default.SwapHoriz, Color(0xFF26A69A), route = "https://win.9xueqi.com/#/hourunitDisplaces"),
            XgYjQuickModule("诚信分", Icons.Default.Shield, Color(0xFF6D4C41), route = "https://win.9xueqi.com/#/honestValue"),
            XgYjQuickModule("共建活动", Icons.Default.Apartment, Color(0xFF1E88E5), route = "https://win.9xueqi.com/#/service/community")
        )
    }

    PullToRefreshBox(isRefreshing = isLoading, onRefresh = onRefresh, modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            errorText?.let { msg ->
                item { XgYjErrorBanner(msg, onRetry) }
            }

            auth.userInfo?.let { info ->
                item { XgYjUserCard(info = info, fallbackAccount = auth.account) }
            }

            if (waitSigns.isNotEmpty()) {
                item {
                    ContentCard(modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("待签到提醒", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                            waitSigns.take(3).forEachIndexed { idx, item ->
                                if (idx > 0) HorizontalDivider()
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            val aid = item.activityId.ifEmpty { item.id }
                                            onOpenActivity(aid, item.name)
                                        }
                                        .padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(item.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        if (item.startTime.isNotEmpty()) {
                                            Text(item.startTime, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                    Text(item.signStatusText, style = MaterialTheme.typography.labelMedium, color = Color(0xFFFB8C00))
                                }
                            }
                        }
                    }
                }
            }

            item {
                ContentCard(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("常用功能", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                        modules.chunked(4).forEach { row ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                row.forEach { mod ->
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(12.dp))
                                            .clickable {
                                                if (mod.tab != null) onSelectTab(mod.tab)
                                                else if (mod.route != null) onOpenWeb(mod.title, mod.route)
                                            }
                                            .padding(vertical = 6.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(42.dp)
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(mod.color.copy(alpha = 0.12f)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(mod.icon, contentDescription = null, tint = mod.color, modifier = Modifier.size(22.dp))
                                        }
                                        Text(mod.title, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                                repeat(4 - row.size) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }

            item {
                ContentCard(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("近期活动", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                        if (activities.isEmpty()) {
                            Text(
                                if (isLoading) "正在加载近期活动…" else "暂无近期活动",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            activities.take(5).forEachIndexed { idx, item ->
                                if (idx > 0) HorizontalDivider()
                                XgYjActivityRow(item = item, hourUnit = hourUnit) {
                                    onOpenActivity(item.id, item.name)
                                }
                            }
                            HorizontalDivider()
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onSelectTab(XgYjTab.ACTIVITIES) }
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("查看全部活动", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
                                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun XgYjScoreTab(
    auth: com.xatune.app.data.XgYjAuthState,
    summary: XgYjAchievementSummary?,
    transcript: List<XgYjTranscriptItem>,
    isLoading: Boolean,
    errorText: String?,
    hourUnit: String,
    onRefresh: () -> Unit,
    onRetry: () -> Unit,
    onOpenWebReport: () -> Unit
) {
    PullToRefreshBox(isRefreshing = isLoading, onRefresh = onRefresh, modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            errorText?.let { msg ->
                item { XgYjErrorBanner(msg, onRetry) }
            }

            item {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                    shape = MaterialTheme.shapes.large
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(Icons.Default.Info, null, tint = MaterialTheme.colorScheme.primary)
                        Text(
                            "毕业必修要求的是教务系统的「第二课堂（创新创业）学分」，而非西工印迹里的学分/学时。「西工印迹」是校团委用于记录二课活动、生成第二课堂成绩单及统计综测分的平台。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }
            }

            auth.userInfo?.let { info ->
                item { XgYjUserCard(info = info, fallbackAccount = auth.account) }
            }

            if (summary != null) {
                item {
                    ContentCard(modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text("学分概览", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                                Column(Modifier.weight(1f)) {
                                    Text("已获总$hourUnit", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(summary.totalScore, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                }
                                if (summary.requiredScore.isNotEmpty()) {
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text("各分类累计最低", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Text(summary.requiredScore, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }

                            if (transcript.isNotEmpty()) {
                                transcript.forEach { item ->
                                    HorizontalDivider()
                                    ScoreProgressRow(
                                        name = item.classifyName,
                                        statusText = item.statusText,
                                        isQualified = item.isQualified,
                                        earned = item.earned,
                                        target = item.target,
                                        valueText = if (item.targetText.isEmpty()) item.earnedText else "${item.earnedText} / ${item.targetText}"
                                    )
                                }
                            } else {
                                summary.modules.forEach { module ->
                                    HorizontalDivider()
                                    ScoreProgressRow(
                                        name = module.name,
                                        statusText = "",
                                        isQualified = module.target > 0 && module.earned >= module.target,
                                        earned = module.earned,
                                        target = module.target,
                                        valueText = if (module.targetText.isEmpty()) module.earnedText else "${module.earnedText} / ${module.targetText}"
                                    )
                                }
                            }
                        }
                    }
                }
            } else if (isLoading) {
                item {
                    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
            }

            item {
                ContentCard(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onOpenWebReport
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Language, null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(12.dp))
                        Text("在网页中查看完整成绩单", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun ScoreProgressRow(
    name: String,
    statusText: String,
    isQualified: Boolean,
    earned: Double,
    target: Double,
    valueText: String
) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            if (statusText.isNotEmpty()) {
                Text(
                    statusText,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isQualified) Color(0xFF2E7D32) else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(end = 8.dp)
                )
            }
            Text(valueText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (target > 0) {
            val progress = (earned / target).toFloat().coerceIn(0f, 1f)
            LinearProgressIndicator(
                progress = { progress },
                color = if (isQualified) Color(0xFF2E7D32) else MaterialTheme.colorScheme.primary,
                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp))
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun XgYjActivitiesTab(
    activities: List<XgYjActivityItem>,
    searchText: String,
    onSearchChange: (String) -> Unit,
    onSearchSubmit: () -> Unit,
    isLoading: Boolean,
    errorText: String?,
    hourUnit: String,
    onRefresh: () -> Unit,
    onRetry: () -> Unit,
    onOpenActivity: (String, String) -> Unit
) {
    val focusManager = LocalFocusManager.current
    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = searchText,
            onValueChange = onSearchChange,
            placeholder = { Text("搜索二课活动") },
            leadingIcon = { Icon(Icons.Default.Search, null) },
            trailingIcon = {
                if (searchText.isNotEmpty()) {
                    IconButton(onClick = { onSearchChange("") }) {
                        Icon(Icons.Default.Clear, "清空")
                    }
                }
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = {
                focusManager.clearFocus()
                onSearchSubmit()
            }),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp)
        )

        PullToRefreshBox(isRefreshing = isLoading, onRefresh = onRefresh, modifier = Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                errorText?.let { msg ->
                    item { XgYjErrorBanner(msg, onRetry) }
                }
                if (activities.isEmpty() && !isLoading) {
                    item {
                        Box(Modifier.fillMaxWidth().padding(vertical = 48.dp), contentAlignment = Alignment.Center) {
                            Text("暂无活动", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                } else {
                    items(activities, key = { it.id }) { item ->
                        ContentCard(modifier = Modifier.fillMaxWidth()) {
                            Box(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                                XgYjActivityRow(item = item, hourUnit = hourUnit) {
                                    onOpenActivity(item.id, item.name)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun XgYjMyActivitiesTab(
    myActivities: List<XgYjActivityItem>,
    isLoading: Boolean,
    errorText: String?,
    hourUnit: String,
    onRefresh: () -> Unit,
    onRetry: () -> Unit,
    onOpenActivity: (String, String) -> Unit
) {
    PullToRefreshBox(isRefreshing = isLoading, onRefresh = onRefresh, modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            errorText?.let { msg ->
                item { XgYjErrorBanner(msg, onRetry) }
            }
            if (myActivities.isEmpty() && !isLoading) {
                item {
                    Box(Modifier.fillMaxWidth().padding(vertical = 48.dp), contentAlignment = Alignment.Center) {
                        Text("还没有报名活动", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            } else {
                items(myActivities, key = { it.id }) { item ->
                    ContentCard(modifier = Modifier.fillMaxWidth()) {
                        Box(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                            XgYjActivityRow(item = item, hourUnit = hourUnit) {
                                onOpenActivity(item.id, item.name)
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun XgYjWaitSignTab(
    waitSigns: List<XgYjSignItem>,
    isLoading: Boolean,
    errorText: String?,
    onRefresh: () -> Unit,
    onRetry: () -> Unit,
    onOpenActivity: (String, String) -> Unit
) {
    PullToRefreshBox(isRefreshing = isLoading, onRefresh = onRefresh, modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            errorText?.let { msg ->
                item { XgYjErrorBanner(msg, onRetry) }
            }
            if (waitSigns.isEmpty() && !isLoading) {
                item {
                    Box(Modifier.fillMaxWidth().padding(vertical = 48.dp), contentAlignment = Alignment.Center) {
                        Text("暂无待签到活动", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            } else {
                items(waitSigns, key = { it.id }) { item ->
                    ContentCard(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            val aid = item.activityId.ifEmpty { item.id }
                            onOpenActivity(aid, item.name)
                        }
                    ) {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(item.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Spacer(Modifier.width(8.dp))
                                Text(item.signStatusText, style = MaterialTheme.typography.labelMedium, color = Color(0xFFFB8C00))
                            }
                            if (item.startTime.isNotEmpty()) {
                                Text(item.startTime, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (item.address.isNotEmpty()) {
                                Text(item.address, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun XgYjUserCard(info: XgYjUserInfo, fallbackAccount: String?) {
    ContentCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.Person, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(info.name.ifEmpty { fallbackAccount ?: "同学" }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                val detail = listOf(info.collegeName, info.majorName, info.grade).filter { it.isNotEmpty() }.joinToString(" · ")
                if (detail.isNotEmpty()) {
                    Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun XgYjActivityRow(
    item: XgYjActivityItem,
    hourUnit: String,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                item.name,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (item.statusLabel.isNotEmpty()) {
                val badgeColor = if (item.statusCode == 4) Color(0xFF2E7D32) else MaterialTheme.colorScheme.onSurfaceVariant
                XgYjBadge(item.statusLabel, badgeColor)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (item.classifyName.isNotEmpty()) {
                Text(item.classifyName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (item.hoursText.isNotEmpty()) {
                Text("${item.hoursText} $hourUnit", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
            if (item.organizerName.isNotEmpty()) {
                Text(item.organizerName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        val extra = listOf(item.startTime, item.address).filter { it.isNotEmpty() }.joinToString(" · ")
        if (extra.isNotEmpty()) {
            Text(extra, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun XgYjErrorBanner(message: String, onRetry: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.weight(1f))
            TextButton(onClick = onRetry) { Text("重试") }
        }
    }
}
