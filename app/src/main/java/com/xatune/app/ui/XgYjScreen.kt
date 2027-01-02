package com.xatune.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.xatune.app.data.XgYjService
import com.xatune.app.model.*
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme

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

    val scrollBehavior = MiuixScrollBehavior()
    Scaffold(
        topBar = {
            TopAppBar(
                title = "西工印迹",
                scrollBehavior = scrollBehavior,
                navigationIcon = { AppBackIconButton(onClick = onBack) },
                actions = {
                    if (auth.isConfigured) {
                        AppTextActionButton(onClick = {
                            webDest = XgYjWebDest("西工印迹", XgYjConstants.HOME_URL)
                        }) {
                            Text(
                                "原网页",
                                color = MiuixTheme.colorScheme.primary,
                                style = MiuixTheme.textStyles.body2,
                                fontWeight = FontWeight.Medium
                            )
                        }
                        Box {
                            IconButton(onClick = { showOverflow = true }) {
                                Icon(Icons.Default.MoreVert, "更多选项", tint = MiuixTheme.colorScheme.onSurface)
                            }
                            AppDropdownMenu(expanded = showOverflow, onDismissRequest = { showOverflow = false }) {
                                AppDropdownMenuItem(
                                    text = "刷新当前页",
                                    leadingIcon = { Icon(Icons.Default.Refresh, null, tint = MiuixTheme.colorScheme.onSurface) },
                                    onClick = {
                                        showOverflow = false
                                        scope.launch { refreshCurrentTab(force = true) }
                                    }
                                )
                                AppDropdownMenuItem(
                                    text = "网页签到页",
                                    leadingIcon = { Icon(Icons.Default.QrCodeScanner, null, tint = MiuixTheme.colorScheme.onSurface) },
                                    onClick = {
                                        showOverflow = false
                                        webDest = XgYjWebDest("待签到", "https://win.9xueqi.com/#/waitSign")
                                    }
                                )
                                HorizontalDivider(color = MiuixTheme.colorScheme.dividerLine)
                                AppDropdownMenuItem(
                                    text = "退出西工印迹账号",
                                    textColor = MiuixTheme.colorScheme.error,
                                    leadingIcon = {
                                        Icon(Icons.AutoMirrored.Filled.Logout, null, tint = MiuixTheme.colorScheme.error)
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
                    scrollBehavior = scrollBehavior,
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
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 20.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        XgYjTab.entries.forEach { tab ->
                            AppFilterChip(
                                selected = selectedTab == tab,
                                onClick = { selectedTab = tab },
                                label = tab.label
                            )
                        }
                    }

                    val hourUnit = auth.userInfo?.effectiveHourUnit ?: "学时"
                    ExpressiveTabContent(
                        targetState = selectedTab,
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        label = "xgyjTab"
                    ) { activeTab ->
                        when (activeTab) {
                            XgYjTab.HOME -> XgYjHomeTab(
                                auth = auth,
                                waitSigns = waitSigns,
                                activities = activities,
                                isLoading = isLoading,
                                errorText = errorText,
                                hourUnit = hourUnit,
                                scrollBehavior = scrollBehavior,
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
                                scrollBehavior = scrollBehavior,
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
                                scrollBehavior = scrollBehavior,
                                onRefresh = { scope.launch { loadActivities(searchText) } },
                                onRetry = { scope.launch { refreshCurrentTab(force = true) } },
                                onOpenActivity = { id, title -> activityDest = XgYjActivityDest(id, title) }
                            )
                            XgYjTab.MINE -> XgYjMyActivitiesTab(
                                myActivities = myActivities,
                                isLoading = isLoading,
                                errorText = errorText,
                                hourUnit = hourUnit,
                                scrollBehavior = scrollBehavior,
                                onRefresh = { scope.launch { loadMyActivities() } },
                                onRetry = { scope.launch { refreshCurrentTab(force = true) } },
                                onOpenActivity = { id, title -> activityDest = XgYjActivityDest(id, title) }
                            )
                            XgYjTab.WAIT_SIGN -> XgYjWaitSignTab(
                                waitSigns = waitSigns,
                                isLoading = isLoading,
                                errorText = errorText,
                                scrollBehavior = scrollBehavior,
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
    scrollBehavior: ScrollBehavior,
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
        state = rememberPersistedLazyListState("xgyj:login"),
        modifier = Modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            ContentCard(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "登录西工印迹（第二课堂）",
                        style = MiuixTheme.textStyles.headline1,
                        fontWeight = FontWeight.SemiBold,
                        color = MiuixTheme.colorScheme.onSurface
                    )
                    Text(
                        "西工印迹采用与统一身份验证不同的账号密码，请重新登录",
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                }
            }
        }

        item {
            ContentCard(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    AppTextField(
                        value = account,
                        onValueChange = { account = it },
                        label = "学号 / 账号",
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next)
                    )
                    AppTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = "第二课堂密码",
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
                                    if (showPassword) "隐藏密码" else "显示密码",
                                    tint = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                )
                            }
                        }
                    )

                    errorText?.let { msg ->
                        Surface(
                            color = MiuixTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                msg,
                                color = MiuixTheme.colorScheme.onErrorContainer,
                                style = MiuixTheme.textStyles.footnote1,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }

                    val canSubmit = !isSubmitting && account.isNotBlank() && password.isNotEmpty()
                    AppPrimaryButton(
                        onClick = { submit() },
                        enabled = canSubmit,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (isSubmitting) {
                            CircularProgressIndicator(
                                size = 18.dp,
                                strokeWidth = 2.dp,
                                colors = ProgressIndicatorDefaults.progressIndicatorColors(foregroundColor = MiuixTheme.colorScheme.onPrimary)
                            )
                        } else {
                            Text(
                                "登录",
                                color = if (canSubmit) MiuixTheme.colorScheme.onPrimary else MiuixTheme.colorScheme.disabledOnSurface
                            )
                        }
                    }
                }
            }
        }

        item {
            AppOutlinedButton(
                onClick = onOpenWebLogin,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("直接打开网页版西工印迹", color = MiuixTheme.colorScheme.onSurface)
            }
        }
    }
}

@Composable
private fun XgYjHomeTab(
    auth: com.xatune.app.data.XgYjAuthState,
    waitSigns: List<XgYjSignItem>,
    activities: List<XgYjActivityItem>,
    isLoading: Boolean,
    errorText: String?,
    hourUnit: String,
    scrollBehavior: ScrollBehavior,
    onRefresh: () -> Unit,
    onRetry: () -> Unit,
    onSelectTab: (XgYjTab) -> Unit,
    onOpenWeb: (String, String) -> Unit,
    onOpenActivity: (String, String) -> Unit
) {
    val dark = isSystemInDarkTheme()
    val xgyjTint = rememberHarmonizedSemantic(CampusSemanticColors.xgyj(dark))
    val warnTint = rememberHarmonizedSemantic(CampusSemanticColors.warning(dark))
    val modules = listOf(
        XgYjQuickModule("二课成绩", Icons.Default.Assessment, rememberHarmonizedSemantic(CampusSemanticColors.onlineStudy(dark)), tab = XgYjTab.SCORE),
        XgYjQuickModule("活动广场", Icons.Default.AutoAwesome, rememberHarmonizedSemantic(CampusSemanticColors.course(dark)), tab = XgYjTab.ACTIVITIES),
        XgYjQuickModule("我的活动", Icons.Default.AssignmentInd, rememberHarmonizedSemantic(CampusSemanticColors.exam(dark)), tab = XgYjTab.MINE),
        XgYjQuickModule("待签到", Icons.Default.Verified, warnTint, tab = XgYjTab.WAIT_SIGN),
        XgYjQuickModule("奖项申报", Icons.Default.EmojiEvents, rememberHarmonizedSemantic(CampusSemanticColors.checkin(dark)), route = "https://win.9xueqi.com/#/service/declare"),
        XgYjQuickModule("学生组织", Icons.Default.Groups, xgyjTint, route = "https://win.9xueqi.com/#/service/organize"),
        XgYjQuickModule("打卡", Icons.Default.EventAvailable, rememberHarmonizedSemantic(CampusSemanticColors.plan(dark)), route = "https://win.9xueqi.com/#/service/clock"),
        XgYjQuickModule("问卷调查", Icons.Default.Quiz, rememberHarmonizedSemantic(CampusSemanticColors.netfee(dark)), route = "https://win.9xueqi.com/#/questionList"),
        XgYjQuickModule("学分置换", Icons.Default.SwapHoriz, rememberHarmonizedSemantic(CampusSemanticColors.freeClassroom(dark)), route = "https://win.9xueqi.com/#/hourunitDisplaces"),
        XgYjQuickModule("诚信分", Icons.Default.Shield, rememberHarmonizedSemantic(CampusSemanticColors.leave(dark)), route = "https://win.9xueqi.com/#/honestValue"),
        XgYjQuickModule("共建活动", Icons.Default.Apartment, rememberHarmonizedSemantic(CampusSemanticColors.library(dark)), route = "https://win.9xueqi.com/#/service/community")
    )

    AppPullToRefresh(
        isRefreshing = isLoading,
        onRefresh = onRefresh,
        topAppBarScrollBehavior = scrollBehavior,
        modifier = Modifier.fillMaxSize()
    ) {
        LazyColumn(
            state = rememberPersistedLazyListState("xgyj:overview"),
            modifier = Modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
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
                            Text("待签到提醒", style = MiuixTheme.textStyles.subtitle, color = MiuixTheme.colorScheme.primary)
                            waitSigns.take(3).forEachIndexed { idx, item ->
                                if (idx > 0) HorizontalDivider(color = MiuixTheme.colorScheme.dividerLine)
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
                                        Text(
                                            item.name,
                                            style = MiuixTheme.textStyles.body2,
                                            fontWeight = FontWeight.Medium,
                                            color = MiuixTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (item.startTime.isNotEmpty()) {
                                            Text(
                                                item.startTime,
                                                style = MiuixTheme.textStyles.footnote1,
                                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                            )
                                        }
                                    }
                                    Text(item.signStatusText, style = MiuixTheme.textStyles.footnote1, color = warnTint)
                                }
                            }
                        }
                    }
                }
            }

            item {
                ContentCard(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("常用功能", style = MiuixTheme.textStyles.subtitle, color = MiuixTheme.colorScheme.primary)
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
                                        Text(
                                            mod.title,
                                            style = MiuixTheme.textStyles.footnote2,
                                            color = MiuixTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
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
                        Text("近期活动", style = MiuixTheme.textStyles.subtitle, color = MiuixTheme.colorScheme.primary)
                        if (activities.isEmpty()) {
                            Text(
                                if (isLoading) "正在加载近期活动…" else "暂无近期活动",
                                style = MiuixTheme.textStyles.body2,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                            )
                        } else {
                            activities.take(5).forEachIndexed { idx, item ->
                                if (idx > 0) HorizontalDivider(color = MiuixTheme.colorScheme.dividerLine)
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable { onOpenActivity(item.id, item.name) }
                                        .padding(vertical = 4.dp)
                                ) {
                                    XgYjActivityRow(item = item, hourUnit = hourUnit)
                                }
                            }
                            HorizontalDivider(color = MiuixTheme.colorScheme.dividerLine)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onSelectTab(XgYjTab.ACTIVITIES) }
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "查看全部活动",
                                    style = MiuixTheme.textStyles.body2,
                                    color = MiuixTheme.colorScheme.primary,
                                    modifier = Modifier.weight(1f)
                                )
                                Icon(
                                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    null,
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

@Composable
private fun XgYjScoreTab(
    auth: com.xatune.app.data.XgYjAuthState,
    summary: XgYjAchievementSummary?,
    transcript: List<XgYjTranscriptItem>,
    isLoading: Boolean,
    errorText: String?,
    hourUnit: String,
    scrollBehavior: ScrollBehavior,
    onRefresh: () -> Unit,
    onRetry: () -> Unit,
    onOpenWebReport: () -> Unit
) {
    AppPullToRefresh(
        isRefreshing = isLoading,
        onRefresh = onRefresh,
        topAppBarScrollBehavior = scrollBehavior,
        modifier = Modifier.fillMaxSize()
    ) {
        LazyColumn(
            state = rememberPersistedLazyListState("xgyj:overview"),
            modifier = Modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            errorText?.let { msg ->
                item { XgYjErrorBanner(msg, onRetry) }
            }

            item {
                InfoPanel("毕业必修要求的是教务系统的「第二课堂（创新创业）学分」，而非西工印迹里的学分/学时。「西工印迹」是校团委用于记录二课活动、生成第二课堂成绩单及统计综测分的平台。")
            }

            auth.userInfo?.let { info ->
                item { XgYjUserCard(info = info, fallbackAccount = auth.account) }
            }

            if (summary != null) {
                item {
                    val xgyjTint = rememberHarmonizedSemantic(CampusSemanticColors.xgyj(isSystemInDarkTheme()))
                    ContentCard(modifier = Modifier.fillMaxWidth(), tint = xgyjTint) {
                        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text("学分概览", style = MiuixTheme.textStyles.subtitle, color = xgyjTint)
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        "已获总$hourUnit",
                                        style = MiuixTheme.textStyles.footnote1,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                    )
                                    Text(
                                        summary.totalScore,
                                        style = MiuixTheme.textStyles.title2,
                                        fontWeight = FontWeight.Bold,
                                        color = xgyjTint
                                    )
                                }
                                if (summary.requiredScore.isNotEmpty()) {
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text(
                                            "各分类累计最低",
                                            style = MiuixTheme.textStyles.footnote1,
                                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                        )
                                        Text(
                                            summary.requiredScore,
                                            style = MiuixTheme.textStyles.headline1,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MiuixTheme.colorScheme.onSurface
                                        )
                                    }
                                }
                            }

                            if (transcript.isNotEmpty()) {
                                transcript.forEach { item ->
                                    HorizontalDivider(color = MiuixTheme.colorScheme.dividerLine)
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
                                    HorizontalDivider(color = MiuixTheme.colorScheme.dividerLine)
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
                        Icon(Icons.Default.Language, null, tint = MiuixTheme.colorScheme.primary)
                        Spacer(Modifier.width(12.dp))
                        Text(
                            "在网页中查看完整成绩单",
                            style = MiuixTheme.textStyles.body1,
                            color = MiuixTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(
                            Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            null,
                            tint = MiuixTheme.colorScheme.onSurfaceVariantSummary
                        )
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
    val dark = isSystemInDarkTheme()
    val successTint = rememberHarmonizedSemantic(CampusSemanticColors.success(dark))
    val xgyjTint = rememberHarmonizedSemantic(CampusSemanticColors.xgyj(dark))
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                name,
                style = MiuixTheme.textStyles.body2,
                fontWeight = FontWeight.Medium,
                color = MiuixTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            if (statusText.isNotEmpty()) {
                Text(
                    statusText,
                    style = MiuixTheme.textStyles.footnote2,
                    color = if (isQualified) successTint else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(end = 8.dp)
                )
            }
            Text(
                valueText,
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
            )
        }
        if (target > 0) {
            val progress = (earned / target).toFloat().coerceIn(0f, 1f)
            ExpressiveLinearProgress(
                progress = { progress },
                color = if (isQualified) successTint else xgyjTint,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun XgYjActivitiesTab(
    activities: List<XgYjActivityItem>,
    searchText: String,
    onSearchChange: (String) -> Unit,
    onSearchSubmit: () -> Unit,
    isLoading: Boolean,
    errorText: String?,
    hourUnit: String,
    scrollBehavior: ScrollBehavior,
    onRefresh: () -> Unit,
    onRetry: () -> Unit,
    onOpenActivity: (String, String) -> Unit
) {
    val focusManager = LocalFocusManager.current
    val dark = isSystemInDarkTheme()
    Column(Modifier.fillMaxSize()) {
        SearchCapsuleBar(
            value = searchText,
            onValueChange = onSearchChange,
            placeholder = "搜索二课活动",
            onSearch = {
                focusManager.clearFocus()
                onSearchSubmit()
            },
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
        )

        AppPullToRefresh(
            isRefreshing = isLoading,
            onRefresh = onRefresh,
            topAppBarScrollBehavior = scrollBehavior,
            modifier = Modifier.weight(1f).fillMaxWidth()
        ) {
            LazyColumn(
                state = rememberPersistedLazyListState("xgyj:activities"),
                modifier = Modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                errorText?.let { msg ->
                    item { XgYjErrorBanner(msg, onRetry) }
                }
                if (activities.isEmpty() && !isLoading) {
                    item {
                        EmptyState(
                            title = "暂无活动",
                            detail = "试试切换关键词或稍后下拉刷新。",
                            icon = Icons.Default.AutoAwesome,
                            tint = CampusSemanticColors.xgyj(dark)
                        )
                    }
                } else {
                    items(activities, key = { it.id }) { item ->
                        ContentCard(
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { onOpenActivity(item.id, item.name) }
                        ) {
                            Box(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                                XgYjActivityRow(item = item, hourUnit = hourUnit)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun XgYjMyActivitiesTab(
    myActivities: List<XgYjActivityItem>,
    isLoading: Boolean,
    errorText: String?,
    hourUnit: String,
    scrollBehavior: ScrollBehavior,
    onRefresh: () -> Unit,
    onRetry: () -> Unit,
    onOpenActivity: (String, String) -> Unit
) {
    AppPullToRefresh(
        isRefreshing = isLoading,
        onRefresh = onRefresh,
        topAppBarScrollBehavior = scrollBehavior,
        modifier = Modifier.fillMaxSize()
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            errorText?.let { msg ->
                item { XgYjErrorBanner(msg, onRetry) }
            }
            if (myActivities.isEmpty() && !isLoading) {
                item {
                    EmptyState(
                        title = "还没有报名活动",
                        detail = "去活动广场看看近期可报名的第二课堂活动。",
                        icon = Icons.Default.AssignmentInd,
                        tint = CampusSemanticColors.xgyj(isSystemInDarkTheme())
                    )
                }
            } else {
                items(myActivities, key = { it.id }) { item ->
                    ContentCard(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { onOpenActivity(item.id, item.name) }
                    ) {
                        Box(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                            XgYjActivityRow(item = item, hourUnit = hourUnit)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun XgYjWaitSignTab(
    waitSigns: List<XgYjSignItem>,
    isLoading: Boolean,
    errorText: String?,
    scrollBehavior: ScrollBehavior,
    onRefresh: () -> Unit,
    onRetry: () -> Unit,
    onOpenActivity: (String, String) -> Unit
) {
    AppPullToRefresh(
        isRefreshing = isLoading,
        onRefresh = onRefresh,
        topAppBarScrollBehavior = scrollBehavior,
        modifier = Modifier.fillMaxSize()
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            errorText?.let { msg ->
                item { XgYjErrorBanner(msg, onRetry) }
            }
            if (waitSigns.isEmpty() && !isLoading) {
                item {
                    EmptyState(
                        title = "暂无待签到活动",
                        detail = "需要签到的已报名活动会出现在这里。",
                        icon = Icons.Default.Verified,
                        tint = CampusSemanticColors.xgyj(isSystemInDarkTheme())
                    )
                }
            } else {
                items(waitSigns, key = { it.id }) { item ->
                    val warnTint = rememberHarmonizedSemantic(CampusSemanticColors.warning(isSystemInDarkTheme()))
                    ContentCard(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            val aid = item.activityId.ifEmpty { item.id }
                            onOpenActivity(aid, item.name)
                        }
                    ) {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    item.name,
                                    style = MiuixTheme.textStyles.body1,
                                    fontWeight = FontWeight.Medium,
                                    color = MiuixTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.width(8.dp))
                                StatusPill(text = item.signStatusText, color = warnTint)
                            }
                            if (item.startTime.isNotEmpty()) {
                                Text(
                                    item.startTime,
                                    style = MiuixTheme.textStyles.footnote1,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                )
                            }
                            if (item.address.isNotEmpty()) {
                                Text(
                                    item.address,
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
}

@Composable
private fun XgYjUserCard(info: XgYjUserInfo, fallbackAccount: String?) {
    val xgyjTint = CampusSemanticColors.xgyj(isSystemInDarkTheme())
    ContentCard(modifier = Modifier.fillMaxWidth(), tint = xgyjTint) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            SemanticIconBadge(
                icon = Icons.Default.Person,
                tint = xgyjTint,
                size = 44.dp,
                iconSize = 24.dp,
                cornerRadius = 16.dp
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    info.name.ifEmpty { fallbackAccount ?: "同学" },
                    style = MiuixTheme.textStyles.headline1,
                    fontWeight = FontWeight.SemiBold,
                    color = MiuixTheme.colorScheme.onSurface
                )
                val detail = listOf(info.collegeName, info.majorName, info.grade).filter { it.isNotEmpty() }.joinToString(" · ")
                if (detail.isNotEmpty()) {
                    Text(
                        detail,
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                }
            }
        }
    }
}

@Composable
private fun XgYjActivityRow(
    item: XgYjActivityItem,
    hourUnit: String
) {
    val dark = isSystemInDarkTheme()
    val successTint = rememberHarmonizedSemantic(CampusSemanticColors.success(dark))
    val xgyjTint = rememberHarmonizedSemantic(CampusSemanticColors.xgyj(dark))
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                item.name,
                style = MiuixTheme.textStyles.body1,
                fontWeight = FontWeight.Medium,
                color = MiuixTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (item.statusLabel.isNotEmpty()) {
                val badgeColor = if (item.statusCode == 4) successTint else MiuixTheme.colorScheme.onSurfaceVariantSummary
                XgYjBadge(item.statusLabel, badgeColor)
            }
        }
        val metaLine = buildAnnotatedString {
            var hasAny = false
            if (item.classifyName.isNotEmpty()) {
                append(item.classifyName)
                hasAny = true
            }
            if (item.hoursText.isNotEmpty()) {
                if (hasAny) append(" · ")
                withStyle(SpanStyle(color = xgyjTint, fontWeight = FontWeight.Medium)) {
                    append("${item.hoursText} $hourUnit")
                }
                hasAny = true
            }
            if (item.organizerName.isNotEmpty()) {
                if (hasAny) append(" · ")
                append(item.organizerName)
            }
        }
        if (metaLine.isNotEmpty()) {
            Text(
                metaLine,
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        val extra = listOf(item.startTime, item.address).filter { it.isNotEmpty() }.joinToString(" · ")
        if (extra.isNotEmpty()) {
            Text(
                extra,
                style = MiuixTheme.textStyles.footnote2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun XgYjErrorBanner(message: String, onRetry: () -> Unit) {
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
                message,
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onErrorContainer,
                modifier = Modifier.weight(1f)
            )
            AppTextActionButton(
                onClick = onRetry,
                contentColor = MiuixTheme.colorScheme.onErrorContainer
            ) {
                Text("重试", color = MiuixTheme.colorScheme.onErrorContainer)
            }
        }
    }
}
