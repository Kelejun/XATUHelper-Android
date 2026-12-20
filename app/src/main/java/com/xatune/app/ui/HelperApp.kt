package com.xatune.app.ui

import android.graphics.BitmapFactory
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.NavigateBefore
import androidx.compose.material.icons.automirrored.filled.NavigateNext
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.xatune.app.BuildConfig
import com.xatune.app.data.GraduateLoginSession
import com.xatune.app.data.SchedulePreferences
import com.xatune.app.data.UpdateChannel
import com.xatune.app.data.pushChannel
import com.xatune.app.data.shortCommitHash
import com.xatune.app.data.updateNotesForDisplay
import com.xatune.app.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.withContext

@Composable fun HelperApp(model: HelperViewModel, announcements: AnnouncementViewModel? = null) {
    val state by model.state.collectAsStateWithLifecycle()
    val update by model.updateState.collectAsStateWithLifecycle()
    var relogin by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(state.table?.fetchedAt) { if (state.table != null && !state.needsLogin) relogin = false }
    val screen = when {
        state.starting -> "starting"
        state.showWebLogin -> "webLogin"
        state.isStandalone && !relogin -> "main"
        state.account.isEmpty() || state.table == null && state.selectedSemester.isEmpty() || relogin -> "login"
        else -> "main"
    }
    ScreenTransition(screen) { destination -> when (destination) {
        "starting" -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        "webLogin" -> WebLogin(state.webAccount, model::closeWeb, model::finishWeb, model::webError, state.webLoginNotice)
        "login" -> LoginScreen(
            state = state,
            onLogin = model::login,
            onStandalone = model::enterStandaloneMode,
            onDemo = if (BuildConfig.DEMO_ENABLED) model::demo else null,
            onBack = if (!state.isStandalone && state.table != null) ({ relogin = false }) else null,
            announcements = announcements?.takeIf { state.notice == null && update.offer == null },
            onPrepareGraduateLogin = model::prepareGraduateLoginSession,
            onGraduateLogin = model::loginGraduate
        )
        else -> MainShell(state, model, { if (state.isGraduate) model.openGraduateRelogin() else relogin = true }, announcements)
    }
    }
    if (state.showGraduateRelogin && state.isGraduate) {
        GraduateReloginSheet(
            studentId = state.account,
            busy = state.busy,
            error = state.error,
            onPrepareSession = model::prepareGraduateLoginSession,
            onSubmit = model::reloginGraduate,
            onDismiss = model::dismissGraduateRelogin,
            onLogout = model::logout
        )
    }
    if (state.showGraduateCasBind && state.isGraduate) {
        GraduateCASBindSheet(
            studentId = state.account,
            isBound = state.graduateCasBound,
            onSubmit = model::bindGraduateCas,
            onUnbind = model::unbindGraduateCas,
            onDismiss = model::dismissGraduateCasBind
        )
    }
    UpdateNotification(update, model::dismissUpdate)
}

@Composable internal fun UpdateNotification(update: UpdateUi, onDismiss: () -> Unit) {
    val release = update.offer ?: return
    val notes = remember(release.notes) { updateNotesForDisplay(release.notes) }
    var linkError by remember(release.version, release.versionCode, release.url, release.apiUrl, release.channel, release.commit) {
        mutableStateOf(false)
    }
    val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current
    val apiUrl = release.apiUrl
    val titleText = when {
        release.channel == UpdateChannel.PRERELEASE -> {
            val shortCommit = shortCommitHash(release.commit)
            if (shortCommit != null) "发现新开发版 ${release.version} ($shortCommit)"
            else "发现新开发版 ${release.version}"
        }
        UpdateChannel.fromPushChannel(pushChannel) == UpdateChannel.PRERELEASE -> "发现正式版 ${release.version}"
        else -> "发现新版本 ${release.version}"
    }
    fun openLink(target: String) {
        runCatching { uriHandler.openUri(target) }.onSuccess { onDismiss() }.onFailure { linkError = true }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(titleText) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    if (apiUrl != null) "确认后将在浏览器中打开对应下载链接，由你完成安装。"
                    else "确认后将在浏览器中打开 GitHub Release 页面，由你下载并安装新版本。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (notes.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth().testTag("updateChangelog")
                    ) {
                        Column(
                            Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                "更新日志",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 240.dp)
                                    .verticalScroll(rememberScrollState())
                            ) {
                                Text(
                                    notes,
                                    style = MaterialTheme.typography.bodySmall,
                                    lineHeight = 20.sp
                                )
                            }
                        }
                    }
                }
                if (linkError) {
                    Text(
                        "没有可打开下载链接的浏览器，请安装浏览器后重试。",
                        color = MaterialTheme.colorScheme.error
                    )
                }
                if (apiUrl != null) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { openLink(release.url) },
                            modifier = Modifier.fillMaxWidth().testTag("updateDownloadGithub")
                        ) { Text("前往 GitHub 下载") }
                        OutlinedButton(
                            onClick = { openLink(apiUrl) },
                            modifier = Modifier.fillMaxWidth().testTag("updateDownloadApi")
                        ) { Text("国内服务器下载") }
                    }
                }
            }
        },
        confirmButton = {
            if (apiUrl == null) {
                TextButton(onClick = { openLink(release.url) }) { Text("前往 GitHub 下载") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("稍后") } }
    )
}

@Composable internal fun LoginScreen(
    state: UiState,
    onLogin: (String, String) -> Unit,
    onStandalone: () -> Unit,
    onDemo: (() -> Unit)?,
    onBack: (() -> Unit)?,
    announcements: AnnouncementViewModel? = null,
    onPrepareGraduateLogin: (suspend () -> GraduateLoginSession)? = null,
    onGraduateLogin: (suspend (String, String, String, GraduateLoginSession) -> Boolean)? = null
) {
    var privacy by remember { mutableStateOf(false) }
    if (privacy) PrivacyPolicyDialog { privacy = false }
    if (!privacy && !state.busy) announcements?.let { AnnouncementNotification(it) }
    var selectedIdentity by rememberSaveable(state.campusIdentity) { mutableStateOf(state.campusIdentity) }
    var account by rememberSaveable { mutableStateOf(state.account.takeUnless { it == "__demo__" || it == STANDALONE_ACCOUNT_ID }.orEmpty()) }
    var password by remember { mutableStateOf("") }
    var captcha by remember { mutableStateOf("") }
    var graduateSession by remember { mutableStateOf<GraduateLoginSession?>(null) }
    var captchaLoading by remember { mutableStateOf(false) }
    var captchaFailed by remember { mutableStateOf(false) }
    var visible by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val passwordFocus = remember { FocusRequester() }
    val captchaFocus = remember { FocusRequester() }
    val captchaBitmap = remember(graduateSession?.captchaBytes) {
        graduateSession?.captchaBytes?.let { bytes ->
            runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }.getOrNull()
        }
    }
    suspend fun reloadCaptcha() {
        val prepare = onPrepareGraduateLogin ?: return
        if (captchaLoading) return
        captchaLoading = true
        captchaFailed = false
        try {
            graduateSession = withContext(Dispatchers.IO) { prepare() }
        } catch (_: Throwable) {
            graduateSession = null
            captchaFailed = true
        } finally {
            captchaLoading = false
        }
    }
    fun submitLogin() {
        if (state.busy) return
        val cleanAccount = account.trim()
        if (selectedIdentity == CampusIdentity.GRADUATE && onGraduateLogin != null) {
            val session = graduateSession ?: return
            val code = captcha
            scope.launch {
                val ok = onGraduateLogin(cleanAccount, password, code, session)
                if (!ok) {
                    captcha = ""
                    reloadCaptcha()
                }
            }
        } else {
            onLogin(cleanAccount, password)
        }
    }
    LaunchedEffect(selectedIdentity) {
        if (selectedIdentity == CampusIdentity.GRADUATE) {
            captcha = ""
            if (graduateSession == null) reloadCaptcha()
        }
    }
    val backModifier = Modifier.predictiveBack(enabled = onBack != null) { onBack?.invoke() }
    Surface(Modifier.fillMaxSize().then(backModifier)) {
        ResponsiveWidthBox(maxWidth = 520.dp, modifier = Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding().imePadding().fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 28.dp, vertical = 32.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Spacer(Modifier.height(8.dp))
                Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.size(80.dp)) {
                    Box(contentAlignment = Alignment.Center) { Icon(androidx.compose.ui.res.painterResource(com.xatune.app.R.drawable.ic_xatune_mark), null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer) }
                }
                Text("XATune", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                Text(
                    if (selectedIdentity == CampusIdentity.GRADUATE) "使用研究生管理信息系统登录" else "使用校园统一身份认证登录",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(4.dp))
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    CampusIdentity.entries.forEachIndexed { index, identity ->
                        SegmentedButton(
                            selected = selectedIdentity == identity,
                            onClick = { if (!state.busy) selectedIdentity = identity },
                            enabled = !state.busy,
                            shape = SegmentedButtonDefaults.itemShape(index, CampusIdentity.entries.size),
                            modifier = Modifier.testTag(if (identity == CampusIdentity.GRADUATE) "identityGraduate" else "identityUndergraduate"),
                            label = { Text(identity.title) }
                        )
                    }
                }
                OutlinedTextField(
                    value = account,
                    onValueChange = { account = it.trim() },
                    label = { Text("学号") },
                    leadingIcon = { Icon(Icons.Default.Person, null) },
                    singleLine = true,
                    enabled = !state.busy,
                    modifier = Modifier.fillMaxWidth().testTag("account"),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Ascii,
                        capitalization = if (selectedIdentity == CampusIdentity.GRADUATE) KeyboardCapitalization.Characters else KeyboardCapitalization.None,
                        autoCorrectEnabled = false,
                        imeAction = ImeAction.Next
                    ),
                    keyboardActions = KeyboardActions(onNext = { runCatching { passwordFocus.requestFocus() } })
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text(if (selectedIdentity == CampusIdentity.GRADUATE) "研究生系统密码" else "统一认证密码") },
                    leadingIcon = { Icon(Icons.Default.Lock, null) },
                    singleLine = true,
                    enabled = !state.busy,
                    visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = { IconButton(onClick = { visible = !visible }) { Icon(if (visible) Icons.Default.VisibilityOff else Icons.Default.Visibility, if (visible) "隐藏密码" else "显示密码") } },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = if (selectedIdentity == CampusIdentity.GRADUATE) ImeAction.Next else ImeAction.Go
                    ),
                    keyboardActions = KeyboardActions(
                        onNext = { runCatching { captchaFocus.requestFocus() } },
                        onGo = { submitLogin() }
                    ),
                    modifier = Modifier.fillMaxWidth().focusRequester(passwordFocus).testTag("password")
                )
                if (selectedIdentity == CampusIdentity.GRADUATE) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedTextField(
                            value = captcha,
                            onValueChange = { captcha = it },
                            label = { Text("验证码") },
                            leadingIcon = { Icon(Icons.Default.Security, null) },
                            singleLine = true,
                            enabled = !state.busy,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Ascii,
                                autoCorrectEnabled = false,
                                imeAction = ImeAction.Go
                            ),
                            keyboardActions = KeyboardActions(onGo = { submitLogin() }),
                            modifier = Modifier.weight(1f).focusRequester(captchaFocus).testTag("graduateCaptcha")
                        )
                        Box(
                            modifier = Modifier
                                .size(width = 96.dp, height = 44.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                                .clickable(enabled = !captchaLoading && !state.busy) {
                                    scope.launch { reloadCaptcha() }
                                }
                                .testTag("graduateCaptchaImage"),
                            contentAlignment = Alignment.Center
                        ) {
                            when {
                                captchaBitmap != null -> Image(
                                    bitmap = captchaBitmap,
                                    contentDescription = "刷新验证码",
                                    contentScale = ContentScale.Fit,
                                    filterQuality = FilterQuality.None,
                                    modifier = Modifier.fillMaxSize().padding(4.dp)
                                )
                                captchaLoading -> CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                                else -> Text(
                                    if (captchaFailed) "点击重试" else "加载中",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
                Reveal(state.error != null) { state.error?.let { ErrorCard(it) } }
                val canSubmit = !state.busy && account.trim().isNotEmpty() && password.isNotEmpty() &&
                    (selectedIdentity != CampusIdentity.GRADUATE || (graduateSession != null && captcha.trim().isNotEmpty()))
                Button(
                    onClick = ::submitLogin,
                    enabled = canSubmit,
                    modifier = Modifier.fillMaxWidth().height(52.dp).testTag("login")
                ) {
                    if (state.busy) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary) else Text("登录")
                }
                InfoPanel("凭据仅加密保存在此设备，直接连接学校服务器。", Icons.Default.Lock)
                Surface(
                    onClick = { if (!state.busy) onStandalone() },
                    enabled = !state.busy,
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f),
                    modifier = Modifier.fillMaxWidth().testTag("enterStandalone")
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                            contentColor = MaterialTheme.colorScheme.primary
                        ) {
                            Box(Modifier.size(38.dp), contentAlignment = Alignment.Center) {
                                Icon(Icons.Default.CalendarMonth, null, Modifier.size(20.dp))
                            }
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("其他高校 · 仅用课表", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text("免登录，支持自定义作息与本地排课", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (BuildConfig.DEMO_ENABLED) onDemo?.let { demo -> TextButton(onClick = demo, enabled = !state.busy, modifier = Modifier.fillMaxWidth().testTag("demo")) { Text("体验校园助手 · 调试版") } }
                var openSourceLicenses by remember { mutableStateOf(false) }
                if (openSourceLicenses) {
                    androidx.compose.ui.window.Dialog(
                        onDismissRequest = { openSourceLicenses = false },
                        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
                    ) {
                        OpenSourceLicensesScreen(onBack = { openSourceLicenses = false })
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    TextButton(onClick = { privacy = true }) { Text("隐私政策") }
                    TextButton(onClick = { openSourceLicenses = true }) { Text("开源许可与致谢") }
                }
                onBack?.let { TextButton(onClick = it, modifier = Modifier.fillMaxWidth()) { Text("返回离线课表") } }
            }
        }
    }
}

private data class CourseDetailTarget(
    val blocks: List<CourseBlock>,
    val readOnly: Boolean = false,
    val ownerName: String? = null,
    val manualPeerId: String? = null
) {
    constructor(
        block: CourseBlock,
        readOnly: Boolean = false,
        ownerName: String? = null,
        manualPeerId: String? = null
    ) : this(listOf(block), readOnly, ownerName, manualPeerId)
}

private data class DecodedPeerImport(
    val payload: TimetableShareCodec.Payload,
    val replacingPeer: PeerTimetable? = null
)

private fun participantsForWeek(state: UiState, week: Int): List<TimetableParticipant> {
    val selfBlocks = state.table?.let { blocksFor(it.courses, week, state.hideRemoteCourses) }.orEmpty()
    val result = mutableListOf<TimetableParticipant>()
    state.selectedParticipantIds.forEach { id ->
        if (id == TimetableMemberID.SELF_ID) {
            result.add(
                TimetableParticipant(
                    id = TimetableMemberID.SELF_ID,
                    name = "我",
                    badge = "我",
                    colorIndex = PeerPalette.SELF_COLOR_INDEX,
                    isSelf = true,
                    mode = PeerShareMode.FULL,
                    blocks = selfBlocks
                )
            )
        } else {
            state.peerTimetables.firstOrNull { it.id == id }?.let { peer ->
                result.add(
                    TimetableParticipant(
                        id = peer.id,
                        name = peer.nickname,
                        badge = peer.badgeText,
                        colorIndex = peer.colorIndex,
                        isSelf = false,
                        mode = peer.mode,
                        blocks = peer.blocksInWeek(week)
                    )
                )
            }
        }
    }
    if (result.isEmpty()) {
        result.add(
            TimetableParticipant(
                id = TimetableMemberID.SELF_ID,
                name = "我",
                badge = "我",
                colorIndex = PeerPalette.SELF_COLOR_INDEX,
                isSelf = true,
                mode = PeerShareMode.FULL,
                blocks = selfBlocks
            )
        )
    }
    return result
}

private data class ScheduleEditorRequest(
    val editingItem: ScheduleItem? = null,
    val initialKind: ScheduleItemKind = ScheduleItemKind.EVENT,
    val initialDate: LocalDate = schoolToday(),
    val initialCourseName: String = "",
    val allowedKinds: List<ScheduleItemKind> = ScheduleItemKind.entries
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun MainShell(state: UiState, model: HelperViewModel, onRelogin: () -> Unit, announcements: AnnouncementViewModel?) {
    var selectedAnnouncement by remember { mutableStateOf<com.xatune.app.data.ReceivedAnnouncement?>(null) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var page by rememberSaveable { mutableStateOf<String?>(null) }
    var timetableSettingsReturn by rememberSaveable { mutableStateOf<String?>("settings") }
    var remindersReturn by rememberSaveable { mutableStateOf<String?>("settings") }
    var scheduleSettingsReturn by rememberSaveable { mutableStateOf<String?>("settings") }
    var chaoxingReturn by rememberSaveable { mutableStateOf<String?>("settings") }
    var academicScope by rememberSaveable { mutableStateOf<String?>(null) }
    var showCalibration by remember { mutableStateOf(false) }
    var courseDetail by remember { mutableStateOf<CourseDetailTarget?>(null) }
    var dualSelection by remember { mutableStateOf<DualSlotSelection?>(null) }
    var groupSelection by remember { mutableStateOf<GroupGridRun?>(null) }
    var editRequest by remember { mutableStateOf<CourseEditRequest?>(null) }
    var scheduleEditor by remember { mutableStateOf<ScheduleEditorRequest?>(null) }
    var chaoxingWebTarget by remember { mutableStateOf<Pair<String, String>?>(null) }
    var history by remember { mutableStateOf(false) }
    var timetableTitleMenu by remember { mutableStateOf(false) }
    var timetableOverflow by remember { mutableStateOf(false) }
    var showPeerSelector by remember { mutableStateOf(false) }
    var showShareQr by remember { mutableStateOf(false) }
    var showScanner by remember { mutableStateOf(false) }
    var scannerUpdatingPeer by remember { mutableStateOf<PeerTimetable?>(null) }
    var pendingImport by remember { mutableStateOf<DecodedPeerImport?>(null) }
    var editingPeerMeta by remember { mutableStateOf<PeerTimetable?>(null) }
    var showManualPeerCreate by remember { mutableStateOf(false) }
    var managingManualPeerId by remember { mutableStateOf<String?>(null) }
    var addingManualCoursePeerId by remember { mutableStateOf<String?>(null) }
    var editingManualCourse by remember { mutableStateOf<Pair<String, CourseBlock>?>(null) }
    var showCommonFree by remember { mutableStateOf(false) }
    var crossSemesterSavedPeer by remember { mutableStateOf<PeerTimetable?>(null) }
    var showUniversalImport by remember { mutableStateOf(false) }
    var pendingGraduateCasRoute by rememberSaveable { mutableStateOf<String?>(null) }
    val chaoxingState by model.chaoxingState.collectAsStateWithLifecycle()
    val hubSegment by model.hubSegmentFlow.collectAsStateWithLifecycle()
    val scheduleDisplayMode by model.scheduleDisplayModeFlow.collectAsStateWithLifecycle()
    val chaoxingStatusText = when {
        chaoxingState.authExpired -> "已失效"
        chaoxingState.isConnected -> "已连接"
        else -> "未连接"
    }
    fun openSchedule(mode: ScheduleDisplayMode) {
        model.setScheduleDisplayMode(mode)
        model.setTimetableHubSegment(SchedulePreferences.SEGMENT_SCHEDULE)
        tab = 1
        page = null
    }
    fun openChaoxingSyncPage(returnTo: String?) {
        chaoxingReturn = returnTo
        page = "chaoxingSync"
    }
    val casProtectedRoutes = remember {
        setOf("electricity", "electricityHistory", "charge", "netfee", "leave", "library", "ehall")
    }
    fun openCampusRoute(target: String, fromExternal: Boolean = false) {
        if (state.isGraduate && !state.graduateCasBound && target in casProtectedRoutes) {
            pendingGraduateCasRoute = target
            model.openGraduateCasBind()
            return
        }
        model.campus?.dismissError()
        if (fromExternal) tab = 2
        page = target
    }
    LaunchedEffect(state.graduateCasBound, state.showGraduateCasBind) {
        val pending = pendingGraduateCasRoute ?: return@LaunchedEffect
        if (state.graduateCasBound) {
            pendingGraduateCasRoute = null
            model.campus?.dismissError()
            tab = 2
            page = pending
        } else if (!state.showGraduateCasBind) {
            pendingGraduateCasRoute = null
        }
    }
    val canEdit = state.table != null && state.kind == TableKind.STUDENT && !state.busy
    val isViewingOnlySelf = state.selectedParticipantIds.size == 1 && state.selectedParticipantIds.first() == TimetableMemberID.SELF_ID
    val soleSelectedManualPeer = remember(state.selectedParticipantIds, state.peerTimetables) {
        if (state.selectedParticipantIds.size == 1 && state.selectedParticipantIds.first() != TimetableMemberID.SELF_ID) {
            state.peerTimetables.firstOrNull { it.id == state.selectedParticipantIds.first() && it.isManualPeer }
        } else null
    }
    LaunchedEffect(state.account, state.selectedSemester, state.kind) {
        courseDetail = null; dualSelection = null; groupSelection = null; editRequest = null; history = false
    }
    val requestedPage by model.destination.collectAsStateWithLifecycle()
    LaunchedEffect(requestedPage, state.isStandalone, state.isGraduate) {
        val request = requestedPage
        if (request != null) {
            val targetPage = request.substringBefore(':')
            val param = request.substringAfter(':', "")
            if (targetPage == "timetable") {
                model.setTimetableHubSegment(SchedulePreferences.SEGMENT_TIMETABLE)
                tab = 1
                page = null
            } else if (targetPage == "schedule") {
                openSchedule(ScheduleDisplayMode.fromWire(param.ifEmpty { "day" }))
            } else if (state.isStandalone) {
                when (targetPage) {
                    "exams" -> { tab = 0; page = "exams" }
                    "notifications", "widgets", "timetableSettings", "scheduleSettings", "chaoxingSync",
                    "appUpdates", "support", "announcementHistory", "periodScheduleEditor", "standaloneSemesters" -> {
                        tab = 2; page = targetPage
                    }
                    else -> { tab = 1; page = null }
                }
            } else if (state.isGraduate) {
                academicScope = param.ifEmpty { null }
                when (targetPage) {
                    "exams", "grades", "calendar", "campusNotices", "settings", "notifications", "widgets",
                    "timetableSettings", "scheduleSettings", "chaoxingSync",
                    "informationUpdates", "appUpdates", "support",
                    "announcementHistory", "openSourceLicenses",
                    "electricity", "electricityHistory", "charge", "netfee", "leave", "library", "ehall", "yjsy" -> {
                        if (!state.graduateCasBound && targetPage in casProtectedRoutes) {
                            openCampusRoute(targetPage, fromExternal = true)
                        } else {
                            tab = 2; page = targetPage
                        }
                    }
                    else -> { tab = 0; page = null }
                }
            } else {
                academicScope = param.ifEmpty { null }
                tab = 2; page = targetPage
            }
            model.consumeDestination()
        }
    }
    LaunchedEffect(state.isStandalone, state.isGraduate) {
        if (state.isStandalone && tab !in 0..2) tab = 0
        if (state.isStandalone && page in setOf("electricity", "electricityHistory", "charge", "calendar", "grades", "plan", "planWeb", "informationUpdates", "checkinLocation", "eams", "ehall", "checkin", "leave", "netfee")) {
            page = null
        }
        if (state.isGraduate && page in setOf("plan", "planWeb", "checkinLocation", "eams", "checkin", "xgyj", "freeClassroom")) {
            page = null
        }
    }
    val update by model.updateState.collectAsStateWithLifecycle()
    LaunchedEffect(page) { if (page != "exams" && page != "grades") academicScope = null }
    val campusState = model.campus?.state?.collectAsStateWithLifecycle()?.value ?: CampusState()
    val titles = if (state.isStandalone) listOf("首页", "课程表", "设置") else listOf("首页", "课程表", "校园")
    val icons = if (state.isStandalone) {
        listOf(Icons.Default.Home, Icons.Default.CalendarMonth, Icons.Default.Settings)
    } else {
        listOf(Icons.Default.Home, Icons.Default.CalendarMonth, Icons.Default.AccountBalance)
    }

    fun navigateBack(current: String?): String? = when (current) {
        "timetableSettings" -> timetableSettingsReturn
        "scheduleSettings" -> scheduleSettingsReturn
        "chaoxingSync" -> chaoxingReturn
        "notifications" -> remindersReturn
        "settings" -> if (state.isStandalone) null else parentPage(current)
        else -> parentPage(current)?.let { parent ->
            if (state.isStandalone && parent == "settings") null else parent
        }
    }

    val backModifier = Modifier.predictiveBack(enabled = page != null || tab != 0) {
        if (page != null) page = navigateBack(page) else tab = 0
    }
    var previousPage by remember { mutableStateOf(page) }
    val direction = remember(page) { if (page == null || navigateBack(previousPage) == page) -1 else 1 }
    SideEffect { previousPage = page }

    ScreenTransition(page, modifier = backModifier, direction = direction) { destination -> when (destination) {
        "settings" -> SettingsScreen(
            state = state,
            onBack = { page = null },
            onCalibrate = { showCalibration = true },
            onRelogin = onRelogin,
            onLogout = model::logout,
            onReminders = { remindersReturn = "settings"; page = "notifications" },
            onWidgets = { page = "widgets" },
            onWeekend = model::showWeekend,
            onDiagnostics = model::showDiagnostics,
            campus = campusState,
            onAutoElectric = { model.campus?.autoElectric(it) },
            update = update,
            onCheckUpdates = { model.checkUpdates(manual = true) },
            onCheckinLocation = { page = "checkinLocation" },
            onUpdateChannel = model::updateChannel,
            onUpdateServer = model::updateServer,
            onUpdateRepository = model::updateRepositoryUrl,
            onAutomaticUpdates = model::automaticUpdates,
            announcements = announcements,
            onOpenAnnouncement = { selectedAnnouncement = it },
            onAnnouncementHistory = { page = "announcementHistory" },
            onReducedInformationUpdates = model::reducedInformationUpdates,
            onTimetableSettings = { timetableSettingsReturn = if (state.isStandalone) null else "settings"; page = "timetableSettings" },
            onInformationUpdates = { page = "informationUpdates" },
            onAppUpdates = { page = "appUpdates" },
            onSupport = { page = "support" },
            onLoadProfile = { model.loadAcademic(AcademicKind.PLAN, "all") },
            showBack = !state.isStandalone,
            onSwitchToCampusLogin = model::leaveStandaloneMode,
            onOpenSourceLicenses = { page = "openSourceLicenses" },
            onManageGraduateCas = if (state.isGraduate && !state.demo) model::openGraduateCasBind else null,
            onScheduleSettings = { scheduleSettingsReturn = "settings"; page = "scheduleSettings" },
            onChaoxingSync = { openChaoxingSyncPage("settings") },
            chaoxingStatusText = chaoxingStatusText
        )
        "scheduleSettings" -> ScheduleSettingsScreen(
            state = state,
            onBack = { page = scheduleSettingsReturn },
            onToggleIncludeOnlineExam = model::setIncludeOnlineExamInNextExam,
            onOpenReminders = if (!state.demo) ({ remindersReturn = "scheduleSettings"; page = "notifications" }) else null
        )
        "chaoxingSync" -> ChaoxingSyncScreen(
            model = model,
            onBack = { page = chaoxingReturn },
            onOpenWebUrl = { title, url -> chaoxingWebTarget = title to url }
        )
        "openSourceLicenses" -> OpenSourceLicensesScreen(
            onBack = { page = if (state.isStandalone) null else "settings" }
        )
        "timetableSettings" -> TimetableSettingsScreen(
            state = state,
            onBack = { page = timetableSettingsReturn },
            onWeekend = model::showWeekend,
            onHideRemoteCourses = model::hideRemoteCourses,
            onCalibrate = { showCalibration = true },
            onReminders = { remindersReturn = "timetableSettings"; page = "notifications" },
            onPeriodSchedule = if (state.isStandalone) ({ page = "periodScheduleEditor" }) else null,
            onManageSemesters = if (state.isStandalone) ({ page = "standaloneSemesters" }) else null
        )
        "periodScheduleEditor" -> PeriodScheduleEditorScreen(
            initialSchedule = state.periodSchedule,
            onBack = { page = "timetableSettings" },
            onSave = model::updateStandalonePeriodSchedule
        )
        "standaloneSemesters" -> StandaloneSemesterManagerScreen(
            semesters = state.standaloneSemesters,
            selectedSemesterId = state.selectedSemester,
            onBack = { page = "timetableSettings" },
            onSelect = model::selectStandaloneSemester,
            onAdd = model::addStandaloneSemester,
            onUpdate = model::updateStandaloneSemester,
            onDelete = model::deleteStandaloneSemester
        )
        "informationUpdates" -> InformationUpdatesScreen(
            state = state,
            campus = campusState,
            onBack = { page = "settings" },
            onAutoElectric = { model.campus?.autoElectric(it) },
            onReducedInformationUpdates = model::reducedInformationUpdates
        )
        "appUpdates" -> AppUpdatesScreen(
            update = update,
            onBack = { page = if (state.isStandalone) null else "settings" },
            onUpdateChannel = model::updateChannel,
            onUpdateServer = model::updateServer,
            onUpdateRepository = model::updateRepositoryUrl,
            onAutomaticUpdates = model::automaticUpdates,
            onCheckUpdates = { model.checkUpdates(manual = true) }
        )
        "support" -> SupportScreen(onBack = { page = if (state.isStandalone) null else "settings" })
        "announcementHistory" -> announcements?.let { AnnouncementHistoryScreen(it, { page = if (state.isStandalone) null else "settings" }, { selectedAnnouncement = it }) }
        "electricity" -> model.campus?.let {
            ElectricityScreen(it, { page = null }, { page = "charge" }, onHistory = { page = "electricityHistory" }, showDiagnostics = state.showDiagnostics)
        }
        "electricityHistory" -> model.campus?.let {
            ElectricityHistoryScreen(it) { page = "electricity" }
        }
        "calendar" -> model.campus?.let { CalendarScreen(it, { page = null }, showDiagnostics = state.showDiagnostics) }
        "notifications" -> model.campus?.let { ReminderScreen(it, { page = remindersReturn }, isStandalone = state.isStandalone, isGraduate = state.isGraduate) }
        "checkinLocation" -> CheckinLocationPicker { page = "settings" }
        "widgets" -> WidgetSettings({ page = if (state.isStandalone) null else "settings" }, campusState, isStandalone = state.isStandalone, isGraduate = state.isGraduate)
        "xgyj" -> {
            val xgYjService = (LocalContext.current.applicationContext as com.xatune.app.HelperApplication).xgYjService
            val prefill = state.account.takeIf { it.isNotBlank() && it != "__demo__" && it != STANDALONE_ACCOUNT_ID }.orEmpty()
            XgYjScreen(
                service = xgYjService,
                defaultAccount = prefill,
                onBack = { page = null }
            )
        }
        "library" -> {
            val libraryService = (LocalContext.current.applicationContext as com.xatune.app.HelperApplication).libraryService
            val prefill = state.account.takeIf { it.isNotBlank() && it != "__demo__" && it != STANDALONE_ACCOUNT_ID }.orEmpty()
            LibraryScreen(
                service = libraryService,
                defaultAccount = prefill,
                onBack = { page = null }
            )
        }
        "campusNotices" -> {
            val noticeService = (LocalContext.current.applicationContext as com.xatune.app.HelperApplication).campusNoticeService
            CampusNoticesScreen(
                service = noticeService,
                onBack = { page = null }
            )
        }
        "freeClassroom" -> FreeClassroomScreen(
            state = state,
            model = model,
            onBack = { page = null },
            onRelogin = onRelogin
        )
        in CampusLinks.pages.keys -> CampusWeb(destination!!, { model.browserClosed(); page = parentPage(destination) }, onSessionExpired = model::webSessionExpired)
        "exams", "grades", "plan" -> AcademicScreen(
            kind = when (destination) { "exams" -> AcademicKind.EXAMS; "grades" -> AcademicKind.GRADES; else -> AcademicKind.PLAN },
            state = state,
            model = model,
            onBack = { page = null },
            onRelogin = onRelogin,
            onWeb = { page = if (destination == "plan") "planWeb" else "eams" },
            initialScope = academicScope,
            onEditExam = { existing ->
                scheduleEditor = ScheduleEditorRequest(
                    editingItem = existing,
                    initialKind = existing?.kind ?: ScheduleItemKind.CUSTOM_EXAM,
                    allowedKinds = listOf(ScheduleItemKind.CUSTOM_EXAM, ScheduleItemKind.ONLINE_EXAM)
                )
            },
            onOpenChaoxingSync = { openChaoxingSyncPage("exams") }
        )
        else -> {
            val selectedSemesterName = state.semesters.firstOrNull { it.id == state.selectedSemester }?.name ?: "课程表"
            Scaffold(
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                bottomBar = {
                    NavigationBar {
                        titles.forEachIndexed { index, title ->
                            NavigationBarItem(
                                selected = tab == index,
                                onClick = { tab = index },
                                icon = { Icon(icons[index], null) },
                                label = { Text(title) },
                                modifier = Modifier.testTag("tab$index")
                            )
                        }
                    }
                }
            ) { padding ->
                Crossfade(
                    targetState = tab,
                    animationSpec = tween(160),
                    modifier = Modifier.padding(padding).fillMaxSize(),
                    label = "mainTabs"
                ) { activeTab ->
                    when (activeTab) {
                        0 -> Column(Modifier.fillMaxSize().statusBarsPadding()) {
                            LoadingProgress(state.busy)
                            if (state.demo) Text("示例数据 · 未连接学校账号", Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.secondaryContainer).padding(horizontal = 16.dp, vertical = 6.dp), style = MaterialTheme.typography.labelMedium)
                            Reveal(state.error != null) { state.error?.let { error ->
                                ElevatedCard(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                                    Column(Modifier.padding(12.dp)) {
                                        Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                                        Row {
                                            if (state.needsLogin) TextButton(onClick = onRelogin) { Text("重新登录") }
                                            else if (!state.isStandalone) TextButton(onClick = model::refresh, enabled = !state.busy) { Text("重试") }
                                            TextButton(onClick = model::clearError) { Text("收起") }
                                        }
                                    }
                                }
                            } }
                            if (state.isStandalone) {
                                Box(Modifier.weight(1f).fillMaxWidth()) {
                                    HomeScreen(
                                        state = state,
                                        model = model,
                                        onTable = { model.setTimetableHubSegment(SchedulePreferences.SEGMENT_TIMETABLE); tab = 1 },
                                        onOpenTimetableTab = { tab = 1 },
                                        onOpenSchedule = ::openSchedule,
                                        onCourse = { courseDetail = CourseDetailTarget(it) },
                                        onAcademic = { model.campus?.dismissError(); page = it },
                                        campus = campusState,
                                        onAddCourse = { editRequest = CourseEditRequest(EditKind.ADD) },
                                        onOpenTimetableSettings = {
                                            timetableSettingsReturn = null
                                            page = "timetableSettings"
                                        },
                                        onImportTimetable = { showUniversalImport = true },
                                        onEditScheduleItem = { item, kind ->
                                            scheduleEditor = ScheduleEditorRequest(editingItem = item, initialKind = kind)
                                        }
                                    )
                                }
                            } else {
                                androidx.compose.material3.pulltorefresh.PullToRefreshBox(
                                    isRefreshing = state.busy,
                                    onRefresh = model::refreshHome,
                                    modifier = Modifier.weight(1f).fillMaxWidth()
                                ) {
                                    HomeScreen(
                                        state = state,
                                        model = model,
                                        onTable = { model.setTimetableHubSegment(SchedulePreferences.SEGMENT_TIMETABLE); tab = 1 },
                                        onOpenTimetableTab = { tab = 1 },
                                        onOpenSchedule = ::openSchedule,
                                        onCourse = { courseDetail = CourseDetailTarget(it) },
                                        onAcademic = { openCampusRoute(it) },
                                        campus = campusState,
                                        onEditScheduleItem = { item, kind ->
                                            scheduleEditor = ScheduleEditorRequest(editingItem = item, initialKind = kind)
                                        }
                                    )
                                }
                            }
                        }
                        1 -> Column(Modifier.fillMaxSize()) {
                            CenterAlignedTopAppBar(
                                title = {
                                    Surface(
                                        shape = RoundedCornerShape(18.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        modifier = Modifier.height(36.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxHeight().padding(3.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            listOf(
                                                Triple(SchedulePreferences.SEGMENT_TIMETABLE, "课表", "hubSegmentTimetable"),
                                                Triple(SchedulePreferences.SEGMENT_SCHEDULE, "日程", "hubSegmentSchedule")
                                            ).forEach { (segmentKey, labelText, tag) ->
                                                val selected = hubSegment == segmentKey
                                                Surface(
                                                    shape = RoundedCornerShape(15.dp),
                                                    color = if (selected) MaterialTheme.colorScheme.surface else Color.Transparent,
                                                    shadowElevation = if (selected) 1.dp else 0.dp,
                                                    modifier = Modifier
                                                        .fillMaxHeight()
                                                        .clip(RoundedCornerShape(15.dp))
                                                        .clickable { model.setTimetableHubSegment(segmentKey) }
                                                        .testTag(tag)
                                                ) {
                                                    Box(
                                                        modifier = Modifier.fillMaxHeight().padding(horizontal = 16.dp),
                                                        contentAlignment = Alignment.Center
                                                    ) {
                                                        Text(
                                                            text = labelText,
                                                            style = MaterialTheme.typography.labelLarge,
                                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                                            color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                                                            maxLines = 1
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                },
                                navigationIcon = {
                                    if (hubSegment == SchedulePreferences.SEGMENT_TIMETABLE) {
                                        val isNonDefaultSemester = !state.isStandalone && !state.demo &&
                                            (state.selectedSemester != state.currentSemester || (!state.isGraduate && state.kind != TableKind.STUDENT))
                                        Box {
                                            IconButton(
                                                onClick = { timetableTitleMenu = true },
                                                enabled = !state.busy && (state.semesters.isNotEmpty() || !state.demo)
                                            ) {
                                                BadgedBox(badge = { if (isNonDefaultSemester) Badge() }) {
                                                    Icon(Icons.Default.DateRange, "切换学期")
                                                }
                                            }
                                            if (state.isStandalone) {
                                                DropdownMenu(
                                                    expanded = timetableTitleMenu,
                                                    onDismissRequest = { timetableTitleMenu = false }
                                                ) {
                                                    state.semesters.forEach { semester ->
                                                        DropdownMenuItem(
                                                            text = { Text(semester.name) },
                                                            enabled = !state.busy,
                                                            trailingIcon = if (semester.id == state.selectedSemester) ({ Icon(Icons.Default.Check, null, Modifier.size(18.dp)) }) else null,
                                                            onClick = {
                                                                timetableTitleMenu = false
                                                                model.selectStandaloneSemester(semester.id)
                                                            }
                                                        )
                                                    }
                                                    HorizontalDivider()
                                                    DropdownMenuItem(
                                                        text = { Text("从教务系统导入") },
                                                        leadingIcon = { Icon(Icons.Default.Download, null, Modifier.size(20.dp)) },
                                                        onClick = {
                                                            timetableTitleMenu = false
                                                            showUniversalImport = true
                                                        }
                                                    )
                                                    DropdownMenuItem(
                                                        text = { Text("管理学期…") },
                                                        leadingIcon = { Icon(Icons.Default.EditCalendar, null, Modifier.size(20.dp)) },
                                                        onClick = {
                                                            timetableTitleMenu = false
                                                            timetableSettingsReturn = null
                                                            page = "standaloneSemesters"
                                                        }
                                                    )
                                                }
                                            } else {
                                                SemesterSplitMenu(
                                                    expanded = timetableTitleMenu,
                                                    onDismiss = { timetableTitleMenu = false },
                                                    semesters = state.semesters,
                                                    selectedId = state.selectedSemester,
                                                    enabled = !state.busy,
                                                    onSelect = { semester -> model.select(semester.id, state.kind) },
                                                    selectedKind = if (!state.demo && !state.isGraduate) state.kind else null,
                                                    showReturnCurrent = !state.demo && (state.selectedSemester != state.currentSemester || (!state.isGraduate && state.kind != TableKind.STUDENT)),
                                                    onReturnCurrent = { model.returnToCurrentStudent() },
                                                    onSelectKind = if (state.isGraduate) null else ({ kind -> model.select(state.selectedSemester, kind) })
                                                )
                                            }
                                        }
                                    }
                                },
                                actions = {
                                    if (hubSegment == SchedulePreferences.SEGMENT_SCHEDULE) {
                                        if (!state.demo) {
                                            ChaoxingToolbarButton(
                                                chaoxing = chaoxingState,
                                                onClick = { openChaoxingSyncPage(null) }
                                            )
                                        }
                                        IconButton(
                                            onClick = {
                                                val kind = if (scheduleDisplayMode == ScheduleDisplayMode.DEADLINES) {
                                                    ScheduleItemKind.HOMEWORK
                                                } else {
                                                    ScheduleItemKind.EVENT
                                                }
                                                scheduleEditor = ScheduleEditorRequest(
                                                    editingItem = null,
                                                    initialKind = kind,
                                                    initialDate = schoolToday()
                                                )
                                            },
                                            modifier = Modifier.testTag("scheduleAddButton")
                                        ) {
                                            Icon(Icons.Default.Add, "新建")
                                        }
                                    } else {
                                        if (state.isStandalone && isViewingOnlySelf) {
                                            IconButton(onClick = { showUniversalImport = true }) {
                                                Icon(Icons.Default.Download, "从教务系统导入")
                                            }
                                        }
                                        if (isViewingOnlySelf && canEdit) {
                                            IconButton(onClick = { editRequest = CourseEditRequest(EditKind.ADD) }) {
                                                Icon(Icons.Default.Add, "添加课程")
                                            }
                                        } else if (soleSelectedManualPeer != null) {
                                            IconButton(onClick = { addingManualCoursePeerId = soleSelectedManualPeer.id }) {
                                                Icon(Icons.Default.Add, "添加课程")
                                            }
                                        }
                                        Box {
                                            IconButton(onClick = { timetableOverflow = true }) {
                                                BadgedBox(badge = { if (canEdit && state.pendingEdits.isNotEmpty()) Badge() }) {
                                                    Icon(Icons.Default.MoreVert, "更多选项")
                                                }
                                            }
                                            DropdownMenu(expanded = timetableOverflow, onDismissRequest = { timetableOverflow = false }) {
                                                DropdownMenuItem(
                                                    text = { Text("多人课表") },
                                                    leadingIcon = { Icon(Icons.Default.Groups, null, Modifier.size(20.dp)) },
                                                    onClick = { timetableOverflow = false; showPeerSelector = true }
                                                )
                                                if (canEdit) {
                                                    DropdownMenuItem(
                                                        text = {
                                                            Text(if (state.pendingEdits.isEmpty()) "我的课表修改" else "我的课表修改 (${state.pendingEdits.size})")
                                                        },
                                                        leadingIcon = { Icon(Icons.Default.History, null, Modifier.size(20.dp)) },
                                                        onClick = { timetableOverflow = false; history = true }
                                                    )
                                                }
                                                if (!state.demo && !state.isStandalone && TimetableMemberID.SELF_ID in state.selectedParticipantIds) {
                                                    DropdownMenuItem(
                                                        text = { Text("刷新课表") },
                                                        leadingIcon = { Icon(Icons.Default.Refresh, null, Modifier.size(20.dp)) },
                                                        enabled = !state.busy,
                                                        onClick = { timetableOverflow = false; model.refresh() }
                                                    )
                                                }
                                                DropdownMenuItem(
                                                    text = { Text("课程表设置") },
                                                    leadingIcon = { Icon(Icons.Default.Settings, null, Modifier.size(20.dp)) },
                                                    onClick = {
                                                        timetableOverflow = false
                                                        timetableSettingsReturn = null
                                                        page = "timetableSettings"
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                            )
                            if (hubSegment == SchedulePreferences.SEGMENT_SCHEDULE) {
                                Box(Modifier.weight(1f).fillMaxWidth()) {
                                    ScheduleScreen(
                                        state = state,
                                        model = model,
                                        isActive = tab == 1 && page == null,
                                        showToolbarActions = false,
                                        onCourse = { courseDetail = CourseDetailTarget(it) },
                                        onOpenChaoxingSync = { openChaoxingSyncPage(null) },
                                        onEditItem = { item, kind, day ->
                                            scheduleEditor = ScheduleEditorRequest(
                                                editingItem = item,
                                                initialKind = kind,
                                                initialDate = day
                                            )
                                        }
                                    )
                                }
                            } else {
                            LoadingProgress(state.busy)
                            if (state.demo) Text("示例数据 · 未连接学校账号", Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.secondaryContainer).padding(horizontal = 16.dp, vertical = 6.dp), style = MaterialTheme.typography.labelMedium)
                            Reveal(state.error != null) { state.error?.let { error ->
                                ElevatedCard(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                                    Column(Modifier.padding(12.dp)) {
                                        Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                                        Row {
                                            if (state.needsLogin) TextButton(onClick = onRelogin) { Text("重新登录") }
                                            else if (!state.isStandalone) TextButton(onClick = model::refresh, enabled = !state.busy) { Text("重试") }
                                            TextButton(onClick = model::clearError) { Text("收起") }
                                        }
                                    }
                                }
                            } }
                            if (state.isStandalone) {
                                Box(Modifier.weight(1f).fillMaxWidth()) {
                                    TimetableScreen(
                                        state = state,
                                        model = model,
                                        onCourse = { courseDetail = it },
                                        onDualSelect = { dualSelection = it },
                                        onGroupSelect = { groupSelection = it },
                                        onOpenPeerSelector = { showPeerSelector = true },
                                        onOpenCommonFree = { showCommonFree = true },
                                        onImportTimetable = { showUniversalImport = true },
                                        onAddCourse = { editRequest = CourseEditRequest(EditKind.ADD) }
                                    )
                                }
                            } else {
                                androidx.compose.material3.pulltorefresh.PullToRefreshBox(
                                    isRefreshing = state.busy,
                                    onRefresh = model::refresh,
                                    modifier = Modifier.weight(1f).fillMaxWidth()
                                ) {
                                    TimetableScreen(
                                        state = state,
                                        model = model,
                                        onCourse = { courseDetail = it },
                                        onDualSelect = { dualSelection = it },
                                        onGroupSelect = { groupSelection = it },
                                        onOpenPeerSelector = { showPeerSelector = true },
                                        onOpenCommonFree = { showCommonFree = true },
                                        onImportTimetable = { showUniversalImport = true },
                                        onAddCourse = { editRequest = CourseEditRequest(EditKind.ADD) }
                                    )
                                }
                            }
                            }
                        }
                        else -> {
                            if (state.isStandalone) {
                                SettingsScreen(
                                    state = state,
                                    onBack = { page = null },
                                    onCalibrate = { showCalibration = true },
                                    onRelogin = onRelogin,
                                    onLogout = model::logout,
                                    onReminders = { remindersReturn = null; page = "notifications" },
                                    onWidgets = { page = "widgets" },
                                    onWeekend = model::showWeekend,
                                    onDiagnostics = model::showDiagnostics,
                                    campus = campusState,
                                    onAutoElectric = { model.campus?.autoElectric(it) },
                                    update = update,
                                    onCheckUpdates = { model.checkUpdates(manual = true) },
                                    onCheckinLocation = { page = "checkinLocation" },
                                    onUpdateChannel = model::updateChannel,
                                    onUpdateServer = model::updateServer,
                                    onUpdateRepository = model::updateRepositoryUrl,
                                    onAutomaticUpdates = model::automaticUpdates,
                                    announcements = announcements,
                                    onOpenAnnouncement = { selectedAnnouncement = it },
                                    onAnnouncementHistory = { page = "announcementHistory" },
                                    onReducedInformationUpdates = model::reducedInformationUpdates,
                                    onTimetableSettings = { timetableSettingsReturn = null; page = "timetableSettings" },
                                    onInformationUpdates = { page = "informationUpdates" },
                                    onAppUpdates = { page = "appUpdates" },
                                    onSupport = { page = "support" },
                                    onLoadProfile = null,
                                    showBack = false,
                                    onSwitchToCampusLogin = model::leaveStandaloneMode,
                                    onOpenSourceLicenses = { page = "openSourceLicenses" },
                                    onScheduleSettings = { scheduleSettingsReturn = null; page = "scheduleSettings" },
                                    onChaoxingSync = { openChaoxingSyncPage(null) },
                                    chaoxingStatusText = chaoxingStatusText
                                )
                            } else {
                                CampusScreen(
                                    campus = campusState,
                                    isGraduate = state.isGraduate,
                                    graduateCasBound = state.graduateCasBound,
                                    onSettings = { page = "settings" },
                                    onOpen = { openCampusRoute(it) }
                                )
                            }
                        }
                    }
                }
            }
        }
    } }

    val reminderPermission = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { _ -> model.resume() }
    val reminderContext = androidx.compose.ui.platform.LocalContext.current
    val offerClasses = page == null && tab == 1 && !campusState.promptedClasses
    val offerExams = page == "exams" && !campusState.promptedExams && !state.isGraduate
    if (!state.demo && !state.isStandalone && campusState.account == state.account && !campusState.busy && (offerClasses || offerExams)) {
        var draft by remember(campusState.account, offerClasses, offerExams) { mutableStateOf(campusState.reminders) }
        var leadMenu by remember(campusState.account, offerClasses, offerExams) { mutableStateOf(false) }
        val leadOptions = listOf(5, 10, 15, 20, 30, 45, 60)
        AlertDialog(
            onDismissRequest = { model.campus?.acknowledgeReminders(offerClasses, enable = false) },
            title = { Text(if (offerClasses) "上课提醒" else "考试提醒") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (offerClasses) {
                        Text("使用当前学期的学生课表缓存安排课前通知，可在提醒设置中随时调整。")
                        Box {
                            OutlinedButton(onClick = { leadMenu = true }) { Text("上课前 ${draft.classLead} 分钟") }
                            DropdownMenu(expanded = leadMenu, onDismissRequest = { leadMenu = false }) {
                                leadOptions.forEach { minutes ->
                                    DropdownMenuItem(text = { Text("$minutes 分钟") }, onClick = {
                                        leadMenu = false
                                        draft = draft.copy(classLead = minutes)
                                    })
                                }
                            }
                        }
                    } else {
                        Text("根据当前学期的考试安排发送考前通知，可在提醒设置中随时调整。")
                        ToggleRow("前一天提醒", "${"%02d:%02d".format(draft.eveMinutes / 60, draft.eveMinutes % 60)}", draft.eve, { draft = draft.copy(eve = it) })
                        ToggleRow("当天早晨提醒", "${"%02d:%02d".format(draft.morningMinutes / 60, draft.morningMinutes % 60)}", draft.morning, { draft = draft.copy(morning = it) })
                        ToggleRow("考前提醒", "开考前 ${draft.examLead} 分钟", draft.before, { draft = draft.copy(before = it) })
                        if (draft.before) Box {
                            OutlinedButton(onClick = { leadMenu = true }) { Text("开考前 ${draft.examLead} 分钟") }
                            DropdownMenu(expanded = leadMenu, onDismissRequest = { leadMenu = false }) {
                                leadOptions.forEach { minutes ->
                                    DropdownMenuItem(text = { Text("$minutes 分钟") }, onClick = {
                                        leadMenu = false
                                        draft = draft.copy(examLead = minutes)
                                    })
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = {
                model.campus?.acknowledgeReminders(offerClasses, enable = true, draft = draft)
                if (android.os.Build.VERSION.SDK_INT >= 33 && !com.xatune.app.platform.SystemCoordinator.notificationsAllowed(reminderContext))
                    reminderPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            }) { Text("开启提醒") } },
            dismissButton = { TextButton(onClick = { model.campus?.acknowledgeReminders(offerClasses, enable = false) }) { Text("先不用") } }
        )
    }
    selectedAnnouncement?.let { record ->
        announcements?.let { center -> AnnouncementDetail(record.announcement, record.receivedAt, center) { center.acknowledge(record); selectedAnnouncement = null } }
    }
    if (page == null && courseDetail == null && dualSelection == null && groupSelection == null && editRequest == null && !history && !showCalibration && !showPeerSelector && !showShareQr && !showScanner && pendingImport == null && !showCommonFree && selectedAnnouncement == null &&
        state.notice == null && update.offer == null && (state.demo || campusState.promptedClasses || tab != 1)) {
        announcements?.let { AnnouncementNotification(it) }
    }
    // Display one banner at a time; academic notices retain their full lifetime after update dismissal.
    if (update.offer == null) state.notice?.let { notice ->
        AcademicNotification(notice, onOpen = {
            if (notice.kind == AcademicKind.GRADES) model.gradeScope(notice.scope == "all")
            model.openDestination("${if (notice.kind == AcademicKind.EXAMS) "exams" else "grades"}:${notice.scope}")
            model.dismissNotice()
        }, onDismiss = model::dismissNotice)
    }
    courseDetail?.let { detail ->
        val manualPeer = detail.manualPeerId?.let { id -> state.peerTimetables.firstOrNull { it.id == id } }
        val resolvedBlocks = remember(detail, manualPeer) {
            detail.blocks.map { block ->
                if (manualPeer != null && block.occurrenceIds.isNotEmpty()) {
                    manualPeer.allCourseBlocks.firstOrNull { it.occurrenceIds == block.occurrenceIds } ?: block
                } else {
                    block
                }
            }
        }
        ModalBottomSheet(onDismissRequest = { courseDetail = null }) {
            @Composable
            fun CourseBlockDetailContent(selected: CourseBlock, isConflictItem: Boolean) {
                Text(
                    selected.name,
                    style = if (isConflictItem) MaterialTheme.typography.titleMedium else MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold
                )
                detail.ownerName?.let { owner ->
                    DetailRow(Icons.Default.Groups, "成员：$owner")
                }
                DetailRow(Icons.Default.Schedule, "周${weekdayLabelFor(selected.day)} · ${selected.periodText} · ${Periods.range(selected, state.periodSchedule)}")
                DetailRow(Icons.Default.LocationOn, selected.room.ifEmpty { "未提供教室" })
                DetailRow(Icons.Default.Person, selected.teacher.ifEmpty { "未提供教师" })
                DetailRow(Icons.Default.DateRange, "上课周次：${selected.weeksText.ifEmpty { selected.weeks.joinToString("、") }}")
                if (!detail.readOnly && !selected.key.startsWith("local-") && !selected.key.startsWith("ext-") && selected.key.isNotEmpty()) {
                    Text("课程号 ${selected.key}", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                }
                if (!detail.readOnly) {
                    HorizontalDivider(modifier = Modifier.padding(top = 4.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(
                            onClick = {
                                courseDetail = null
                                scheduleEditor = ScheduleEditorRequest(
                                    initialKind = ScheduleItemKind.HOMEWORK,
                                    initialCourseName = selected.name
                                )
                            },
                            modifier = Modifier.fillMaxWidth().testTag("courseAddHomeworkButton")
                        ) {
                            Icon(Icons.Default.Checklist, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("为此课程添加作业 / 待办")
                        }
                        if (canEdit) {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                FilledTonalButton(onClick = { editRequest = CourseEditRequest(EditKind.MOVE, selected); courseDetail = null }) { Text("修改课程") }
                                OutlinedButton(
                                    onClick = { editRequest = CourseEditRequest(EditKind.REMOVE, selected); courseDetail = null },
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
                                ) { Text("移除课程") }
                            }
                        }
                    }
                } else if (manualPeer != null) {
                    HorizontalDivider(modifier = Modifier.padding(top = 4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        FilledTonalButton(onClick = { editingManualCourse = manualPeer.id to selected; courseDetail = null }) { Text("编辑课程") }
                        OutlinedButton(
                            onClick = {
                                model.removeManualPeerCourse(manualPeer.id, selected.occurrenceIds)
                                courseDetail = null
                            },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
                        ) { Text("删除课程") }
                    }
                }
            }

            if (resolvedBlocks.size <= 1) {
                resolvedBlocks.firstOrNull()?.let { selected ->
                    Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        CourseBlockDetailContent(selected, isConflictItem = false)
                    }
                }
            } else {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 24.dp)
                        .padding(bottom = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("课程冲突", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                    Text(
                        "共 ${resolvedBlocks.size} 门课程在此时段重叠",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    resolvedBlocks.forEach { selected ->
                        OutlinedCard(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                CourseBlockDetailContent(selected, isConflictItem = true)
                            }
                        }
                    }
                }
            }
        }
    }

    dualSelection?.let { sel ->
        DualSlotDetailSheet(selection = sel, onDismiss = { dualSelection = null })
    }

    groupSelection?.let { run ->
        GroupSlotDetailSheet(run = run, onDismiss = { groupSelection = null })
    }

    if (showPeerSelector) {
        val activeSemesterName = state.semesters.firstOrNull { it.id == state.selectedSemester }?.name
            ?: state.table?.semester?.name
            ?: "当前学期"
        val localSchoolName = if (state.isStandalone) {
            state.standaloneSchoolName?.trim()?.ifEmpty { null }
        } else {
            "西安工业大学"
        }
        val currentParticipants = participantsForWeek(state, state.week)
        PeerSelectorSheet(
            week = state.week,
            semesterName = activeSemesterName,
            kind = state.kind,
            unitCount = state.periodSchedule.periodCount,
            showWeekend = state.showWeekend,
            localSchoolName = localSchoolName,
            peers = state.peerTimetables,
            selectedParticipantIds = state.selectedParticipantIds,
            participants = currentParticipants,
            onToggleParticipant = model::toggleParticipant,
            onEditPeer = { editingPeerMeta = it },
            onDeletePeer = { model.deletePeerTimetable(it.id) },
            onOpenShare = { showShareQr = true },
            onOpenScanner = { target -> scannerUpdatingPeer = target; showScanner = true },
            onOpenManualCreate = { showManualPeerCreate = true },
            onOpenManualManage = { managingManualPeerId = it.id },
            onOpenCommonFree = { showCommonFree = true },
            onDismiss = { showPeerSelector = false }
        )
    }

    if (showCommonFree) {
        val activeSemesterName = state.semesters.firstOrNull { it.id == state.selectedSemester }?.name
            ?: state.table?.semester?.name
            ?: ""
        val currentParticipants = participantsForWeek(state, state.week)
        val periodCount = maxOf(
            currentParticipants.flatMap { it.blocks }.maxOfOrNull { it.end } ?: 0,
            state.periodSchedule.periodCount.coerceIn(PeriodScheduleConfig.MIN_PERIOD_COUNT, PeriodScheduleConfig.MAX_PERIOD_COUNT)
        )
        val slots = MultiTimetablePlanner.commonFreeSlots(
            participants = currentParticipants,
            dayCount = if (state.showWeekend) 7 else 5,
            periodCount = periodCount
        )
        CommonFreeSlotsSheet(
            week = state.week,
            semesterName = activeSemesterName,
            participants = currentParticipants,
            slots = slots,
            periodSchedule = state.periodSchedule,
            onDismiss = { showCommonFree = false }
        )
    }

    if (showShareQr) {
        val activeSemesterId = state.selectedSemester.ifBlank { state.table?.semester?.id.orEmpty() }
        val activeSemesterName = state.semesters.firstOrNull { it.id == activeSemesterId }?.name
            ?: state.table?.semester?.name
            ?: activeSemesterId
        val localWeekOneMonday = state.table?.monday?.let(PeerTimetable::normalizeWeekOneMonday)
        val shareSchoolName = if (state.isStandalone) {
            state.standaloneSchoolName?.trim()?.ifEmpty { null }
        } else {
            "西安工业大学"
        }
        TimetableShareDialog(
            memberId = model.selfShareMemberId(),
            initialNickname = model.selfShareNickname(),
            semesterId = activeSemesterId,
            semesterName = activeSemesterName,
            courses = model.shareableSelfCourses(),
            weekOneMonday = localWeekOneMonday,
            schoolName = shareSchoolName,
            periodSchedule = state.periodSchedule,
            onNicknameChange = model::saveSelfShareNickname,
            onDismiss = { showShareQr = false }
        )
    }

    if (showScanner) {
        val targetPeer = scannerUpdatingPeer
        TimetableQRScannerDialog(
            updatingPeerName = targetPeer?.nickname,
            onDismiss = {
                showScanner = false
                scannerUpdatingPeer = null
            },
            onDecoded = { payload ->
                showScanner = false
                scannerUpdatingPeer = null
                pendingImport = DecodedPeerImport(payload, replacingPeer = targetPeer)
            }
        )
    }

    pendingImport?.let { decoded ->
        val activeSemesterId = state.selectedSemester.ifBlank { state.table?.semester?.id.orEmpty() }
        val activeSemesterName = state.semesters.firstOrNull { it.id == activeSemesterId }?.name
            ?: state.table?.semester?.name
            ?: activeSemesterId
        val hasMatchingLocalSemester = state.semesters.any { it.id == decoded.payload.semesterId }
        val targetSemesterId = if (
            activeSemesterId.isNotEmpty() &&
            decoded.payload.semesterId != activeSemesterId &&
            !hasMatchingLocalSemester
        ) {
            activeSemesterId
        } else {
            decoded.payload.semesterId
        }
        val localWeekOneMonday = state.table?.monday?.let(PeerTimetable::normalizeWeekOneMonday)
        PeerImportConfirmDialog(
            payload = decoded.payload,
            activeSemesterId = activeSemesterId,
            activeSemesterName = activeSemesterName,
            hasMatchingLocalSemester = hasMatchingLocalSemester,
            localWeekOneMonday = localWeekOneMonday,
            existingPeer = model.existingPeer(decoded.payload.memberId, targetSemesterId),
            replacingPeer = decoded.replacingPeer,
            suggestedColorIndex = model.suggestedPeerColorIndex(targetSemesterId),
            onDismiss = { pendingImport = null },
            onSave = { peer, replacingId, isDifferentLocalSemester ->
                model.savePeerTimetable(peer, replacingPeerId = replacingId)
                if (isDifferentLocalSemester && state.semesters.any { it.id == peer.semesterId }) {
                    crossSemesterSavedPeer = peer
                }
            }
        )
    }

    editingPeerMeta?.let { target ->
        PeerEditDialog(
            peer = target,
            onDismiss = { editingPeerMeta = null },
            onSave = { nick, colorIdx, school, offset ->
                model.updatePeerMetadata(target.id, nick, colorIdx, school, offset)
            }
        )
    }

    if (showManualPeerCreate) {
        val activeSemesterId = state.selectedSemester.ifBlank { state.table?.semester?.id.orEmpty() }
        ManualPeerCreateDialog(
            suggestedColorIndex = model.suggestedPeerColorIndex(activeSemesterId),
            onDismiss = { showManualPeerCreate = false },
            onCreate = { nick, school, colorIdx, offset ->
                val created = model.createManualPeer(nick, school, colorIdx, offset)
                managingManualPeerId = created.id
            }
        )
    }

    managingManualPeerId?.let { peerId ->
        val peer = state.peerTimetables.firstOrNull { it.id == peerId }
        ManualPeerCourseManagerDialog(
            peer = peer,
            defaultWeek = state.week,
            periodSchedule = state.periodSchedule,
            onDismiss = { managingManualPeerId = null },
            onEditMeta = { editingPeerMeta = it },
            onRequestQRUpdate = { target ->
                scannerUpdatingPeer = target
                showScanner = true
            },
            onAddCourse = { name, teacher, room, day, start, end, weeks ->
                model.addManualPeerCourse(peerId, name, teacher, room, day, start, end, weeks)
            },
            onUpdateCourse = { oldIds, name, teacher, room, day, start, end, weeks ->
                model.updateManualPeerCourse(peerId, oldIds, name, teacher, room, day, start, end, weeks)
            },
            onRemoveCourse = { ids ->
                model.removeManualPeerCourse(peerId, ids)
            }
        )
    }

    addingManualCoursePeerId?.let { peerId ->
        val peer = state.peerTimetables.firstOrNull { it.id == peerId }
        if (peer != null) {
            ManualPeerCourseEditorDialog(
                peer = peer,
                editingBlock = null,
                defaultWeek = state.week,
                periodSchedule = state.periodSchedule,
                onDismiss = { addingManualCoursePeerId = null },
                onSave = { name, teacher, room, day, start, end, weeks ->
                    model.addManualPeerCourse(peerId, name, teacher, room, day, start, end, weeks)
                },
                onDelete = null
            )
        } else {
            addingManualCoursePeerId = null
        }
    }

    editingManualCourse?.let { (peerId, block) ->
        val peer = state.peerTimetables.firstOrNull { it.id == peerId }
        if (peer != null) {
            ManualPeerCourseEditorDialog(
                peer = peer,
                editingBlock = block,
                defaultWeek = state.week,
                periodSchedule = state.periodSchedule,
                onDismiss = { editingManualCourse = null },
                onSave = { name, teacher, room, day, start, end, weeks ->
                    model.updateManualPeerCourse(peerId, block.occurrenceIds, name, teacher, room, day, start, end, weeks)
                },
                onDelete = {
                    model.removeManualPeerCourse(peerId, block.occurrenceIds)
                }
            )
        } else {
            editingManualCourse = null
        }
    }

    crossSemesterSavedPeer?.let { savedPeer ->
        AlertDialog(
            onDismissRequest = { crossSemesterSavedPeer = null },
            title = { Text("已归档到对应学期") },
            text = { Text("「${savedPeer.nickname}」的课表属于 ${savedPeer.semesterName}，已自动归档到该学期。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        crossSemesterSavedPeer = null
                        model.selectSemesterAndPeer(savedPeer.semesterId, savedPeer.id)
                    }
                ) { Text("切换查看") }
            },
            dismissButton = {
                TextButton(onClick = { crossSemesterSavedPeer = null }) { Text("稍后") }
            }
        )
    }

    if (showUniversalImport) {
        UniversalImportDialog(
            state = state,
            onRememberSchool = model::saveLastImportedSchoolId,
            onConfirmImport = model::applyStandaloneImport,
            onGoAppLogin = {
                showUniversalImport = false
                model.leaveStandaloneMode()
            },
            onDismiss = { showUniversalImport = false }
        )
    }

    editRequest?.let { request -> if (state.table != null) TimetableEditDialog(state, request, { editRequest = null }, model::saveEdits) }
    if (history) TimetableHistoryDialog(state, { history = false }, model::saveEdits)

    scheduleEditor?.let { req ->
        val latestItem = remember(req.editingItem, state.scheduleItems) {
            req.editingItem?.let { editing ->
                state.scheduleItems.firstOrNull { it.id == editing.id } ?: editing
            }
        }
        ScheduleItemEditorSheet(
            editingItem = latestItem,
            initialKind = req.initialKind,
            initialDate = req.initialDate,
            initialCourseName = req.initialCourseName,
            allowedKinds = req.allowedKinds,
            suggestedCourses = remember(state.currentTable, state.table, chaoxingState.snapshot.courses) {
                model.suggestedCourseNames(state)
            },
            chaoxingCourses = chaoxingState.snapshot.courses,
            onOpenChaoxingUrl = { title, url -> chaoxingWebTarget = title to url },
            onRequestChaoxingTaskRefresh = model::syncChaoxingTasksOnly,
            onToggleComplete = model::toggleScheduleItemCompleted,
            onPostpone = { id -> model.postponeScheduleItemDeadline(id, 1) },
            onSave = model::upsertScheduleItem,
            onDelete = model::deleteScheduleItem,
            onDismiss = { scheduleEditor = null }
        )
    }

    chaoxingWebTarget?.let { (webTitle, webUrl) ->
        Dialog(
            onDismissRequest = { chaoxingWebTarget = null },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            ChaoxingWebViewScreen(
                title = webTitle,
                url = webUrl,
                cookieHeader = model.chaoxingCookie(),
                onClose = { chaoxingWebTarget = null }
            )
        }
    }

    if (showCalibration) {
        var date by remember { mutableStateOf(state.table?.parsedMonday()?.toString().orEmpty()) }
        var actualWeek by remember { mutableIntStateOf(state.table?.parsedMonday()?.let { weekOf(it, schoolToday()) } ?: state.week.coerceIn(1, 30)) }
        var weekMenu by remember { mutableStateOf(false) }
        ModalBottomSheet(onDismissRequest = { showCalibration = false }) {
            Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("校准周次", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                Box {
                    OutlinedButton(onClick = { weekMenu = true }, modifier = Modifier.fillMaxWidth().testTag("actualWeek")) {
                        Text("现在实际是第 $actualWeek 周")
                        Spacer(Modifier.width(4.dp))
                        Icon(Icons.Default.ArrowDropDown, null)
                    }
                    DropdownMenu(weekMenu, { weekMenu = false }) {
                        (1..30).forEach { value ->
                            DropdownMenuItem(text = { Text("第 $value 周") }, onClick = {
                                actualWeek = value
                                date = mondayForWeek(value).toString()
                                weekMenu = false
                            })
                        }
                    }
                }
                FilledTonalButton(
                    onClick = { showCalibration = false; model.calibrateWeek(actualWeek) },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("按这个周次校正") }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                OutlinedTextField(
                    value = date,
                    onValueChange = { date = it },
                    label = { Text("第一周周一") },
                    supportingText = { Text("日期格式 yyyy-MM-dd；仅修改本地周次。") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = { showCalibration = false }, modifier = Modifier.weight(1f)) { Text("取消") }
                    Button(onClick = { showCalibration = false; model.calibrate(date) }, modifier = Modifier.weight(1f)) { Text("保存日期") }
                }
            }
        }
    }
}

@Composable private fun HomeScreen(
    state: UiState,
    model: HelperViewModel,
    onTable: () -> Unit,
    onOpenTimetableTab: () -> Unit,
    onOpenSchedule: (ScheduleDisplayMode) -> Unit,
    onCourse: (CourseBlock) -> Unit,
    onAcademic: (String) -> Unit,
    campus: CampusState,
    onAddCourse: (() -> Unit)? = null,
    onOpenTimetableSettings: (() -> Unit)? = null,
    onImportTimetable: (() -> Unit)? = null,
    onEditScheduleItem: ((ScheduleItem?, ScheduleItemKind) -> Unit)? = null
) {
    var now by remember { mutableStateOf(ZonedDateTime.now(SchoolZone)) }
    LaunchedEffect(Unit) { while (true) { now = ZonedDateTime.now(SchoolZone); delay(30_000) } }
    val scope = rememberCoroutineScope()
    val nowMillis = now.toInstant().toEpochMilli()
    val todayDate = now.toLocalDate()
    val table = state.currentTable?.takeIf {
        it.kind == TableKind.STUDENT && (state.currentSemester.isBlank() || it.semester.id == state.currentSemester)
    } ?: state.table?.takeIf {
        it.kind == TableKind.STUDENT && (state.currentSemester.isBlank() || it.semester.id == state.currentSemester)
    }
    val week = table?.parsedMonday()?.let { weekOf(it, todayDate) } ?: 0
    val current = table != null && (state.currentSemester.isBlank() || table.semester.id == state.currentSemester)
    val schedule = homeSchedule(table, current, todayDate, now.toLocalTime(), state.hideRemoteCourses, state.periodSchedule)
    val anchor = examAnchor(state)
    val officialExams = remember(state.academic, state.currentSemester, state.isUndergraduate, state.demo) {
        model.activeOfficialExams(state)
    }
    val nextExam = remember(officialExams, state.scheduleItems, anchor, state.includeOnlineExamInNextExam, nowMillis) {
        ScheduleAggregator.nextUpcomingExam(
            officialExams = officialExams,
            scheduleItems = state.scheduleItems,
            anchor = anchor,
            includeOnlineExams = state.includeOnlineExamInNextExam,
            nowMillis = nowMillis
        )
    }
    val examDays = nextExam?.exam?.date(anchor)?.let { ChronoUnit.DAYS.between(todayDate, it) }
    val (overdueDdlCount, urgentDdlCount) = remember(state.scheduleItems, nowMillis) {
        ScheduleAggregator.urgentDeadlineCount(state.scheduleItems, withinDays = 7, nowMillis = nowMillis)
    }
    val upcomingDeadlines = remember(state.scheduleItems, nowMillis) {
        ScheduleAggregator.upcomingDeadlines(state.scheduleItems, limit = 3, nowMillis = nowMillis)
    }

    val pendingToggleJobs = remember { mutableStateMapOf<String, Job>() }
    val pendingToggleIds = remember { mutableStateListOf<String>() }
    fun toggleHomeDdl(item: ScheduleItem) {
        val existingJob = pendingToggleJobs.remove(item.id)
        if (existingJob != null) {
            existingJob.cancel()
            pendingToggleIds.remove(item.id)
            return
        }
        if (item.isCompleted) {
            model.toggleScheduleItemCompleted(item.id)
            return
        }
        pendingToggleIds.add(item.id)
        pendingToggleJobs[item.id] = scope.launch {
            delay(320)
            pendingToggleJobs.remove(item.id)
            pendingToggleIds.remove(item.id)
            model.toggleScheduleItemCompleted(item.id)
        }
    }

    val scheduleTable = if (current) table else null
    val todaySummary = remember(scheduleTable, officialExams, state.scheduleItems, todayDate, state.hideRemoteCourses, state.periodSchedule, anchor) {
        ScheduleAggregator.daySchedule(
            date = todayDate,
            table = scheduleTable,
            officialExams = officialExams,
            scheduleItems = state.scheduleItems,
            hideRemoteCourses = state.hideRemoteCourses,
            periodSchedule = state.periodSchedule,
            examAnchor = anchor
        )
    }
    val todayPinned = remember(todaySummary) { todaySummary.pinnedItems.filter { !it.isCompleted } }
    val todayTimeline = remember(todaySummary, nowMillis) {
        todaySummary.timelineEntries.filter { entry ->
            when (entry) {
                is ScheduleDayEntry.CourseEntry -> entry.endMillis > nowMillis
                is ScheduleDayEntry.OfficialExamEntry -> entry.endMillis > nowMillis
                is ScheduleDayEntry.ItemEntry -> !entry.item.isEnded(nowMillis)
            }
        }
    }
    val showingTomorrow = todayPinned.isEmpty() && todayTimeline.isEmpty()
    val shownDate = if (showingTomorrow) todayDate.plusDays(1) else todayDate
    val tomorrowSummary = remember(showingTomorrow, scheduleTable, officialExams, state.scheduleItems, shownDate, state.hideRemoteCourses, state.periodSchedule, anchor) {
        if (!showingTomorrow) null
        else ScheduleAggregator.daySchedule(
            date = shownDate,
            table = scheduleTable,
            officialExams = officialExams,
            scheduleItems = state.scheduleItems,
            hideRemoteCourses = state.hideRemoteCourses,
            periodSchedule = state.periodSchedule,
            examAnchor = anchor
        )
    }
    val displayedPinned = if (showingTomorrow) {
        tomorrowSummary?.pinnedItems.orEmpty().filter { !it.isCompleted }
    } else {
        todayPinned
    }
    val displayedTimeline = if (showingTomorrow) {
        tomorrowSummary?.timelineEntries.orEmpty().filter { it !is ScheduleDayEntry.ItemEntry || !it.item.isCompleted }
    } else {
        todayTimeline
    }
    val onlyCoursesDisplayed = displayedPinned.isEmpty() && displayedTimeline.all { it is ScheduleDayEntry.CourseEntry }
    val scheduleCardTitle = when {
        showingTomorrow -> when {
            displayedPinned.isEmpty() && displayedTimeline.isEmpty() -> "明天没有日程，好好休息下吧"
            onlyCoursesDisplayed -> "明天要上这些课："
            else -> "明天有这些安排："
        }
        onlyCoursesDisplayed -> schedule.title
        else -> "今日日程"
    }

    val hasCourses = table?.courses?.isNotEmpty() == true
    val status = buildList {
        if (current && week > 0) add("第 $week 周")
        if (state.isStandalone && !hasCourses) {
            add("暂无课程")
        } else {
            add(if (schedule.remaining == 0) "今天没课了" else "今天还有 ${schedule.remaining} 节课")
        }
        if (overdueDdlCount > 0) add("$overdueDdlCount 项待办已逾期")
        else if (urgentDdlCount > 0) add("$urgentDdlCount 项待办临近")
        examDays?.let { add(if (it <= 0L) "今天有考试" else "下次考试还有 $it 天") }
    }.joinToString(" · ")
    val holiday = if (state.isStandalone) null else nextCampusEvent(campus.calendar, todayDate)
    ResponsiveWidthBox(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize().testTag("home"),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 28.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                Column(Modifier.padding(bottom = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(now.format(DateTimeFormatter.ofPattern("M月d日 EEEE", java.util.Locale.CHINA)), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(campusGreeting(now.toLocalTime()), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold, modifier = Modifier.testTag("homeGreeting"))
                    Text(status, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (state.isStandalone && !hasCourses && state.scheduleItems.isEmpty()) {
                item {
                    ContentCard(Modifier.fillMaxWidth()) {
                        Column(
                            Modifier.fillMaxWidth().padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            IconTile(Icons.Default.CalendarMonth, prominent = true)
                            Text("当前学期还没有课程", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text(
                                "支持从教务系统导入课表，或手动添加课程与自定义作息。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                            )
                            onImportTimetable?.let { importAction ->
                                Button(onClick = importAction, modifier = Modifier.fillMaxWidth()) {
                                    Text("从教务系统导入")
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                onAddCourse?.let { add ->
                                    OutlinedButton(onClick = add, modifier = Modifier.weight(1f)) {
                                        Text("手动添加课程")
                                    }
                                }
                                onOpenTimetableSettings?.let { openSettings ->
                                    OutlinedButton(onClick = openSettings, modifier = Modifier.weight(1f)) {
                                        Text("作息与学期")
                                    }
                                }
                            }
                            onEditScheduleItem?.let { editSchedule ->
                                OutlinedButton(
                                    onClick = { editSchedule(null, ScheduleItemKind.EVENT) },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("添加日程 / 待办")
                                }
                            }
                        }
                    }
                }
            } else {
                item {
                    ContentCard(
                        Modifier.fillMaxWidth(),
                        onClick = onOpenTimetableTab
                    ) {
                        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(scheduleCardTitle, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                Text("周${weekdayLabelFor(shownDate.dayOfWeek.value)}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (displayedPinned.isEmpty() && displayedTimeline.isEmpty()) {
                                Column(Modifier.fillMaxWidth().padding(vertical = 18.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    IconTile(Icons.Default.WbSunny)
                                    Text("明天没有日程安排", style = MaterialTheme.typography.titleMedium)
                                    Text("点击查看日程或添加作业、考试安排", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            } else {
                                val totalRows = displayedPinned.size + displayedTimeline.size
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    displayedPinned.forEachIndexed { idx, item ->
                                        val isOptimistic = item.id in pendingToggleIds
                                        HomeScheduleItemRow(
                                            timeTop = if (item.isAllDay) "全天" else "待办",
                                            timeBottom = item.resolvedDeadlineMillis?.let {
                                                Instant.ofEpochMilli(it).atZone(SchoolZone).format(DateTimeFormatter.ofPattern("HH:mm"))
                                            },
                                            title = item.title,
                                            meta = listOfNotNull(
                                                item.courseName.takeIf { it.isNotBlank() && it != item.title },
                                                item.location.takeIf { it.isNotBlank() }
                                            ).joinToString(" · "),
                                            badge = item.displayShortTypeLabel,
                                            accent = scheduleKindAccent(item.kind),
                                            isActive = false,
                                            shape = groupedItemShape(idx, totalRows),
                                            supportsCheck = item.kind.supportsCompletion,
                                            checked = item.isCompleted || isOptimistic,
                                            onToggleCheck = { toggleHomeDdl(item) },
                                            onClick = { onEditScheduleItem?.invoke(item, item.kind) ?: onOpenSchedule(ScheduleDisplayMode.DAY) }
                                        )
                                    }
                                    displayedTimeline.forEachIndexed { idx, entry ->
                                        val shape = groupedItemShape(displayedPinned.size + idx, totalRows)
                                        when (entry) {
                                            is ScheduleDayEntry.CourseEntry -> {
                                                val badge = when {
                                                    !showingTomorrow && entry.block.id == schedule.active -> "正在上"
                                                    !showingTomorrow && entry.block.id == schedule.next -> "下一节"
                                                    !onlyCoursesDisplayed -> "课程"
                                                    else -> null
                                                }
                                                HomeCourseRow(
                                                    block = entry.block,
                                                    badge = badge,
                                                    shape = shape,
                                                    periodSchedule = state.periodSchedule,
                                                    onClick = { onCourse(entry.block) }
                                                )
                                            }
                                            is ScheduleDayEntry.OfficialExamEntry -> {
                                                val fmt = DateTimeFormatter.ofPattern("HH:mm")
                                                val isActive = !showingTomorrow && nowMillis in entry.startMillis until entry.endMillis
                                                HomeScheduleItemRow(
                                                    timeTop = Instant.ofEpochMilli(entry.startMillis).atZone(SchoolZone).format(fmt),
                                                    timeBottom = Instant.ofEpochMilli(entry.endMillis).atZone(SchoolZone).format(fmt),
                                                    title = entry.exam.course.ifBlank { entry.exam.name },
                                                    meta = listOf(entry.exam.room, entry.exam.seat.takeIf { it.isNotBlank() }?.let { "座位 $it" }.orEmpty())
                                                        .filter { it.isNotBlank() }.joinToString(" · "),
                                                    badge = if (isActive) "正在考" else "考试",
                                                    accent = Color(0xFF5B65DC),
                                                    isActive = isActive,
                                                    shape = shape,
                                                    supportsCheck = false,
                                                    checked = false,
                                                    onToggleCheck = {},
                                                    onClick = { onAcademic("exams") }
                                                )
                                            }
                                            is ScheduleDayEntry.ItemEntry -> {
                                                val fmt = DateTimeFormatter.ofPattern("HH:mm")
                                                val isActive = !showingTomorrow && entry.endMillis != null && entry.endMillis > entry.sortMillis &&
                                                    nowMillis in entry.sortMillis until entry.endMillis
                                                val isOptimistic = entry.item.id in pendingToggleIds
                                                HomeScheduleItemRow(
                                                    timeTop = Instant.ofEpochMilli(entry.sortMillis).atZone(SchoolZone).format(fmt),
                                                    timeBottom = entry.secondaryLabel ?: entry.endMillis?.takeIf { it > entry.sortMillis }?.let {
                                                        Instant.ofEpochMilli(it).atZone(SchoolZone).format(fmt)
                                                    },
                                                    title = entry.item.title,
                                                    meta = listOfNotNull(
                                                        entry.item.courseName.takeIf { it.isNotBlank() && it != entry.item.title },
                                                        entry.item.remainingTaskLabel,
                                                        entry.item.location.takeIf { it.isNotBlank() }
                                                    ).joinToString(" · "),
                                                    badge = if (isActive) "进行中" else entry.item.displayShortTypeLabel,
                                                    accent = scheduleKindAccent(entry.item.kind),
                                                    isActive = isActive,
                                                    shape = shape,
                                                    supportsCheck = entry.item.kind.supportsCompletion,
                                                    checked = entry.item.isCompleted || isOptimistic,
                                                    onToggleCheck = { toggleHomeDdl(entry.item) },
                                                    onClick = { onEditScheduleItem?.invoke(entry.item, entry.item.kind) ?: onOpenSchedule(ScheduleDisplayMode.DAY) }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            TextButton(onClick = onTable, modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 4.dp)) {
                                Text("查看完整课表", Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Start)
                                Icon(Icons.AutoMirrored.Filled.NavigateNext, null)
                            }
                        }
                    }
                }
            }

            if (upcomingDeadlines.isNotEmpty()) {
                item {
                    ContentCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable { onOpenSchedule(ScheduleDisplayMode.DEADLINES) }
                                        .padding(vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text("近期待办", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                    val totalUrgent = overdueDdlCount + urgentDdlCount
                                    if (totalUrgent > 0) {
                                        val pillColor = if (overdueDdlCount > 0) Color(0xFFDC2626) else Color(0xFFEA580C)
                                        Surface(shape = RoundedCornerShape(999.dp), color = pillColor.copy(alpha = 0.14f)) {
                                            Text(
                                                totalUrgent.toString(),
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = pillColor,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }
                                }
                                onEditScheduleItem?.let { editSchedule ->
                                    IconButton(
                                        onClick = { editSchedule(null, ScheduleItemKind.HOMEWORK) },
                                        modifier = Modifier.size(30.dp)
                                    ) {
                                        Icon(Icons.Default.AddCircleOutline, "添加待办", Modifier.size(20.dp))
                                    }
                                }
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                upcomingDeadlines.forEachIndexed { idx, item ->
                                    val ddl = item.resolvedDeadlineMillis ?: return@forEachIndexed
                                    val isOverdue = ddl < nowMillis
                                    val isOptimistic = item.id in pendingToggleIds
                                    val checked = item.isCompleted || isOptimistic
                                    val accent = scheduleKindAccent(item.kind)
                                    Surface(
                                        onClick = { onEditScheduleItem?.invoke(item, item.kind) ?: onOpenSchedule(ScheduleDisplayMode.DEADLINES) },
                                        shape = groupedItemShape(idx, upcomingDeadlines.size),
                                        color = MaterialTheme.colorScheme.surfaceContainer,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                Text(
                                                    item.title,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    fontWeight = FontWeight.Medium,
                                                    textDecoration = if (checked) TextDecoration.LineThrough else TextDecoration.None,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                val sub = listOfNotNull(
                                                    item.courseName.takeIf { it.isNotBlank() && it != item.title },
                                                    item.remainingTaskLabel
                                                ).joinToString(" · ")
                                                if (sub.isNotBlank()) {
                                                    Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                }
                                            }
                                            Text(
                                                formatDeadlineRelative(ddl, now),
                                                style = MaterialTheme.typography.labelMedium,
                                                color = if (isOverdue) Color(0xFFDC2626) else MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            DeadlineCheckCircle(
                                                checked = checked,
                                                accent = accent,
                                                onToggle = { toggleHomeDdl(item) }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (!state.isStandalone) {
                item {
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val sideBySide = maxWidth >= 320.dp && LocalDensity.current.fontScale <= 1.15f && holiday != null
                        val needsCas = state.isGraduate && !state.graduateCasBound
                        if (sideBySide) {
                            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                HomeElectricityCard(campus, needsCas, Modifier.weight(1f).fillMaxHeight()) { onAcademic("electricity") }
                                holiday?.let { HomeHolidayCard(it, todayDate, Modifier.weight(1f).fillMaxHeight()) { onAcademic("calendar") } }
                            }
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                HomeElectricityCard(campus, needsCas, Modifier.fillMaxWidth()) { onAcademic("electricity") }
                                holiday?.let { HomeHolidayCard(it, todayDate, Modifier.fillMaxWidth()) { onAcademic("calendar") } }
                            }
                        }
                    }
                }
            }

            if (!state.isGraduate || nextExam != null) {
                item {
                    HomeExamOverviewCard(
                        nextExam = nextExam,
                        examDays = examDays,
                        isStandalone = state.isStandalone,
                        onClick = { onAcademic("exams") }
                    )
                }
            }

            item {
                table?.takeIf { it.fetchedAt > 0L }?.let {
                    val time = java.time.Instant.ofEpochMilli(it.fetchedAt).atZone(SchoolZone).format(DateTimeFormatter.ofPattern("MM-dd HH:mm"))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(start = 4.dp, top = 2.dp)) {
                        Icon(Icons.Default.Refresh, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("课表更新于 $time", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeScheduleItemRow(
    timeTop: String,
    timeBottom: String?,
    title: String,
    meta: String,
    badge: String?,
    accent: Color,
    isActive: Boolean,
    shape: androidx.compose.ui.graphics.Shape,
    supportsCheck: Boolean,
    checked: Boolean,
    onToggleCheck: () -> Unit,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = shape,
        color = if (isActive) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.width(50.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(timeTop, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                if (!timeBottom.isNullOrBlank()) {
                    Text(timeBottom, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Medium,
                    textDecoration = if (checked) TextDecoration.LineThrough else TextDecoration.None,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (meta.isNotBlank()) {
                    Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            badge?.let {
                Surface(shape = RoundedCornerShape(999.dp), color = accent.copy(alpha = 0.14f)) {
                    Text(it, style = MaterialTheme.typography.labelSmall, color = accent, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
                }
            }
            if (supportsCheck) {
                DeadlineCheckCircle(checked = checked, accent = accent, onToggle = onToggleCheck)
            }
        }
    }
}

@Composable
private fun HomeExamOverviewCard(
    nextExam: ExamDisplayItem?,
    examDays: Long?,
    isStandalone: Boolean,
    onClick: () -> Unit
) {
    ContentCard(Modifier.fillMaxWidth(), onClick = onClick) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (nextExam == null) "考试安排" else "下一场考试", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    if (nextExam?.isOnline == true) {
                        Surface(shape = RoundedCornerShape(999.dp), color = Color(0xFF0D9488).copy(alpha = 0.14f)) {
                            Text("线上", modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp), style = MaterialTheme.typography.labelSmall, color = Color(0xFF0D9488))
                        }
                    }
                }
                examDays?.let {
                    Surface(shape = RoundedCornerShape(999.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                        Text(
                            if (it <= 0L) "今天" else "还有 $it 天",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }
            if (nextExam != null) {
                val exam = nextExam.exam
                Text(exam.course.ifBlank { exam.name }, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Medium)
                if (exam.time.isNotBlank()) Text(exam.time, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                val place = listOf(exam.room, if (!nextExam.isOnline) exam.seat.takeIf { it.isNotBlank() }?.let { "座位 $it" }.orEmpty() else "")
                    .filter(String::isNotBlank).joinToString(" · ")
                if (place.isNotBlank()) Text(place, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                Text(
                    if (isStandalone) "暂无待考科目 · 查看或添加考试" else "暂无待考科目",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable private fun HomeCourseRow(
    block: CourseBlock,
    badge: String?,
    shape: androidx.compose.ui.graphics.Shape,
    periodSchedule: PeriodScheduleConfig = Periods.current,
    onClick: () -> Unit
) {
    val range = Periods.range(block, periodSchedule)
    Surface(
        onClick = onClick,
        shape = shape,
        color = if (badge == null) MaterialTheme.colorScheme.surfaceContainer else MaterialTheme.colorScheme.secondaryContainer
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.width(50.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(range.substringBefore('–'), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(range.substringAfter('–'), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(block.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val meta = listOf(block.room, block.teacher).filter(String::isNotBlank).joinToString(" · ")
                if (meta.isNotBlank()) Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            badge?.let {
                Surface(shape = RoundedCornerShape(999.dp), color = MaterialTheme.colorScheme.primary) {
                    Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
                }
            }
        }
    }
}

@Composable private fun HomeElectricityCard(campus: CampusState, needsCasBind: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val low = !needsCasBind && campus.electric?.balance?.toBigDecimalOrNull()?.let { it < 10.toBigDecimal() } == true
    val balanceLabel = campus.dorm?.balanceLabel ?: "剩余电量"
    val unit = campus.dorm?.balanceUnit ?: "度"
    Card(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = if (low) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer)
    ) {
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Default.Bolt, null, Modifier.size(20.dp))
            Text(balanceLabel, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
            val electric = campus.electric
            if (needsCasBind) {
                Text("绑定统一身份认证后查看", style = MaterialTheme.typography.bodyMedium)
            } else if (electric != null) {
                Text("${electric.balance} $unit", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val checked = java.time.Instant.ofEpochMilli(electric.checkedAt).atZone(SchoolZone).format(DateTimeFormatter.ofPattern("HH:mm"))
                Text("${campus.dorm?.building?.name.orEmpty()} · $checked", style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            } else {
                Text(if (campus.dorm == null) "还没选宿舍" else if (campus.error == null) "还没查到" else "查询失败", style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable private fun HomeHolidayCard(event: CampusEvent, today: LocalDate, modifier: Modifier, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)
    ) {
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Default.EventAvailable, null, Modifier.size(20.dp))
            Text("${event.title}还有", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val days = java.time.temporal.ChronoUnit.DAYS.between(today, event.date)
            Text(if (days == 0L) "今天" else "$days 天", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text("${event.date.monthValue}月${event.date.dayOfMonth}日", style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable private fun TimetableScreen(
    state: UiState,
    model: HelperViewModel,
    onCourse: (CourseDetailTarget) -> Unit,
    onDualSelect: (DualSlotSelection) -> Unit,
    onGroupSelect: (GroupGridRun) -> Unit,
    onOpenPeerSelector: () -> Unit,
    onOpenCommonFree: () -> Unit,
    onImportTimetable: (() -> Unit)? = null,
    onAddCourse: (() -> Unit)? = null
) {
    val showWeekend = state.showWeekend
    var weeksOpen by remember { mutableStateOf(false) }
    val pager = rememberPagerState(initialPage = state.week - 1, pageCount = { 30 })
    LaunchedEffect(state.week) { if (pager.currentPage != state.week - 1) pager.animateScrollToPage(state.week - 1, animationSpec = tween(AppMotion.EnterMillis, easing = AppMotion.Easing)) }
    LaunchedEffect(pager) { snapshotFlow { pager.settledPage }.distinctUntilChanged().collect { model.changeWeek(it + 1) } }
    val isCurrentSemester = state.selectedSemester == state.currentSemester
    val currentWeekNumber = state.table?.parsedMonday()?.let { weekOf(it, schoolToday()) }
    val isCurrentStudent = isCurrentSemester && (state.isStandalone || state.isGraduate || state.kind == TableKind.STUDENT)
    val currentParticipants = remember(state.selectedParticipantIds, state.peerTimetables, state.table, state.week, state.hideRemoteCourses) {
        participantsForWeek(state, state.week)
    }
    val peerButtonTitle = when (currentParticipants.size) {
        0, 1 -> currentParticipants.firstOrNull()?.name ?: "我"
        2 -> "${currentParticipants[0].badge}·${currentParticipants[1].badge}"
        else -> "${currentParticipants.size}人"
    }
    val peerButtonColorIndices = currentParticipants.take(3).map { it.colorIndex }
    val freeGreen = Color(0xFF1F8F57)

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().height(40.dp).padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = { model.changeWeek(state.week - 1) },
                enabled = state.week > 1,
                modifier = Modifier.size(36.dp).testTag("previousWeek")
            ) {
                Icon(Icons.AutoMirrored.Filled.NavigateBefore, "上一周", Modifier.size(20.dp))
            }
            Box {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { weeksOpen = true }
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                        .testTag("week"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("第 ${state.week} 周", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Icon(Icons.Default.ArrowDropDown, "选择周次", Modifier.size(18.dp))
                }
                DropdownMenu(weeksOpen, { weeksOpen = false }) {
                    (1..30).forEach { week ->
                        DropdownMenuItem(
                            text = { Text(if (isCurrentSemester && week == currentWeekNumber) "第 $week 周 · 本周" else "第 $week 周") },
                            trailingIcon = if (week == state.week) ({ Icon(Icons.Default.Check, null, Modifier.size(18.dp)) }) else null,
                            onClick = { weeksOpen = false; model.changeWeek(week) }
                        )
                    }
                }
            }
            IconButton(
                onClick = { model.changeWeek(state.week + 1) },
                enabled = state.week < 30,
                modifier = Modifier.size(36.dp).testTag("nextWeek")
            ) {
                Icon(Icons.AutoMirrored.Filled.NavigateNext, "下一周", Modifier.size(20.dp))
            }
            Spacer(Modifier.weight(1f))
            if (isCurrentStudent && currentWeekNumber != null && state.week != currentWeekNumber) {
                TextButton(
                    onClick = { model.changeWeek(currentWeekNumber) },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier.height(32.dp)
                ) {
                    Text(if (state.peerTimetables.isEmpty()) "回到本周" else "本周", style = MaterialTheme.typography.labelLarge)
                }
            } else if (!isCurrentStudent && (state.currentSemester.isNotBlank() || (!state.isStandalone && !state.isGraduate && state.kind != TableKind.STUDENT))) {
                TextButton(
                    onClick = { model.returnToCurrentStudent() },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier.height(32.dp)
                ) {
                    Text(if (state.peerTimetables.isEmpty()) "回到现在" else "现在", style = MaterialTheme.typography.labelLarge)
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(end = 6.dp)
            ) {
                if (state.selectedParticipantIds.size >= 3) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(freeGreen.copy(alpha = 0.14f))
                            .clickable(onClick = onOpenCommonFree)
                            .padding(horizontal = 8.dp, vertical = 5.dp)
                            .semantics { contentDescription = "查看本周共同空课" },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.EventAvailable, null, tint = freeGreen, modifier = Modifier.size(18.dp))
                    }
                }

                if (state.peerTimetables.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .size(width = 34.dp, height = 30.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                            .clickable(onClick = onOpenPeerSelector)
                            .testTag("peerSelector")
                            .semantics { contentDescription = "多人课表" },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Default.Groups,
                            null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                            .clickable(onClick = onOpenPeerSelector)
                            .padding(horizontal = 9.dp, vertical = 5.dp)
                            .testTag("peerSelector")
                            .semantics { contentDescription = "多人课表" },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy((-3).dp)) {
                            peerButtonColorIndices.forEach { colorIdx ->
                                Box(
                                    modifier = Modifier
                                        .size(9.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.surface)
                                        .padding(1.dp)
                                        .clip(CircleShape)
                                        .background(PeerPalette.color(colorIdx))
                                )
                            }
                        }
                        Text(
                            text = peerButtonTitle,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Icon(
                            Icons.Default.ArrowDropDown,
                            null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        val isViewingOnlySelf = state.selectedParticipantIds.size == 1 && state.selectedParticipantIds.first() == TimetableMemberID.SELF_ID
        if (state.table == null && state.peerTimetables.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(if (state.busy) "正在获取课表…" else "此学期尚无离线课表，请刷新或校准周次。", Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else if (state.isStandalone && isViewingOnlySelf && state.table?.courses.isNullOrEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                ContentCard(Modifier.fillMaxWidth()) {
                    Column(
                        Modifier.fillMaxWidth().padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        IconTile(Icons.Default.CalendarMonth, prominent = true)
                        Text("当前学期还没有课程", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text(
                            "可从学校教务网页直接导入课表，或手动添加课程。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                        onImportTimetable?.let { importAction ->
                            Button(onClick = importAction, modifier = Modifier.fillMaxWidth()) {
                                Text("从教务系统导入")
                            }
                        }
                        onAddCourse?.let { addAction ->
                            OutlinedButton(onClick = addAction, modifier = Modifier.fillMaxWidth()) {
                                Text("手动添加课程")
                            }
                        }
                    }
                }
            }
        } else {
            val baseMonday = state.table?.parsedMonday()
            val unitCount = if (state.isStandalone) state.periodSchedule.periodCount else (state.table?.unitCount ?: state.periodSchedule.periodCount)
            val selfCourseColors = remember(state.table?.courses) {
                CoursePalette.regularIndices(state.table?.courses.orEmpty())
            }
            val peerColorMaps = remember(state.peerTimetables) {
                state.peerTimetables.associate { peer ->
                    peer.id to CoursePalette.indices(peer.courses.map { it.key })
                }
            }
            HorizontalPager(state = pager, modifier = Modifier.weight(1f).testTag("weekPager"), key = { it }) { page ->
                val targetWeek = page + 1
                val monday = baseMonday?.plusWeeks(page.toLong())
                val active = remember(state.selectedParticipantIds, state.peerTimetables, state.table, targetWeek, state.hideRemoteCourses) {
                    participantsForWeek(state, targetWeek)
                }
                Box(Modifier.fillMaxSize().then(if (page == pager.currentPage) Modifier else Modifier.clearAndSetSemantics { })) {
                    when {
                        active.size >= 3 -> GroupWeekGrid(
                            participants = active,
                            units = unitCount,
                            monday = monday,
                            weekend = showWeekend,
                            periodSchedule = state.periodSchedule,
                            onSelect = onGroupSelect
                        )
                        active.size == 2 -> DualWeekGrid(
                            first = active[0],
                            second = active[1],
                            units = unitCount,
                            monday = monday,
                            weekend = showWeekend,
                            periodSchedule = state.periodSchedule,
                            onSelect = onDualSelect
                        )
                        else -> {
                            val single = active[0]
                            val manualPeer = if (single.isSelf) null else state.peerTimetables.firstOrNull { it.id == single.id && it.isManualPeer }
                            val colors = if (single.isSelf) selfCourseColors else peerColorMaps[single.id].orEmpty()
                            val emptyMessage = when {
                                single.isSelf -> "本周没有课程安排"
                                manualPeer != null -> "${single.name}这一周没有课，点右上角 + 可添加课程"
                                else -> "${single.name}这一周没有课"
                            }
                            WeekGrid(
                                blocks = single.blocks,
                                courseColors = colors,
                                units = unitCount,
                                monday = monday,
                                weekend = showWeekend,
                                periodSchedule = state.periodSchedule,
                                emptyMessage = emptyMessage,
                                onCourses = { blocks ->
                                    onCourse(
                                        CourseDetailTarget(
                                            blocks = blocks,
                                            readOnly = !single.isSelf,
                                            ownerName = if (single.isSelf) null else single.name,
                                            manualPeerId = manualPeer?.id
                                        )
                                    )
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable private fun WeekGrid(
    blocks: List<CourseBlock>,
    courseColors: Map<String, Int>,
    units: Int,
    monday: LocalDate?,
    weekend: Boolean,
    periodSchedule: PeriodScheduleConfig = Periods.current,
    emptyMessage: String = "本周没有课程安排",
    onCourses: (List<CourseBlock>) -> Unit
) {
    val days = if (weekend) 7 else 5
    val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val header = (40 * fontScale).dp
    val gutter = 30.dp
    val lineColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .45f)
    val todayTint = MaterialTheme.colorScheme.primary.copy(alpha = 0.045f)
    val weekendTint = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.45f)
    val axisBg = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.55f)
    val dark = isSystemInDarkTheme()
    val visibleBlocks = remember(blocks, days) { blocks.filter { it.day <= days } }
    val blockGroups = remember(visibleBlocks) { groupOverlappingBlocks(visibleBlocks) }
    val periods = remember(visibleBlocks) { maxOf(visibleBlocks.maxOfOrNull { it.end } ?: 0, 4) }
    val compactText = remember { PlatformTextStyle(includeFontPadding = false) }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val dayWidth = (maxWidth - gutter) / days
        val available = (maxHeight - header).coerceAtLeast(0.dp)
        val minRow = (52 * fontScale).dp
        val maxRow = 84.dp
        val fitted = available / periods
        val row = fitted.coerceIn(minRow, maxRow)
        val gridHeight = maxOf(row * periods, available)
        val drawnPeriods = kotlin.math.ceil(gridHeight.value / row.value).toInt().coerceAtLeast(periods)
        val labeledPeriods = drawnPeriods.coerceAtMost(maxOf(periods, units))

        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().height(header),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.width(gutter).fillMaxHeight(), contentAlignment = Alignment.Center) {
                    if (monday != null) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                            modifier = Modifier.semantics { contentDescription = "${monday.monthValue}月" }
                        ) {
                            Text(
                                "${monday.monthValue}",
                                style = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold, platformStyle = compactText),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                "月",
                                style = TextStyle(fontSize = 9.5.sp, fontWeight = FontWeight.Normal, platformStyle = compactText),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                repeat(days) { day ->
                    val mondayMonth = monday?.monthValue
                    val date = monday?.plusDays(day.toLong())
                    val today = date == schoolToday()
                    val isCrossMonthFirstDay = date != null && date.dayOfMonth == 1 && date.monthValue != mondayMonth
                    Column(
                        Modifier.width(dayWidth).fillMaxHeight(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(
                            "一二三四五六日"[day].toString(),
                            style = TextStyle(fontSize = 11.sp, fontWeight = if (today) FontWeight.SemiBold else FontWeight.Normal, platformStyle = compactText),
                            color = if (today) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (date != null) {
                            Spacer(Modifier.height(1.dp))
                            Text(
                                if (isCrossMonthFirstDay) "${date.monthValue}月" else "${date.dayOfMonth}",
                                style = TextStyle(
                                    fontSize = if (isCrossMonthFirstDay) 11.5.sp else 14.sp,
                                    fontWeight = when {
                                        today -> FontWeight.Bold
                                        isCrossMonthFirstDay -> FontWeight.SemiBold
                                        else -> FontWeight.Normal
                                    },
                                    platformStyle = compactText
                                ),
                                maxLines = 1,
                                softWrap = false,
                                color = if (today) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
            HorizontalDivider(color = lineColor)

            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                Box(Modifier.fillMaxWidth().height(gridHeight)) {
                    Canvas(Modifier.matchParentSize()) {
                        val g = gutter.toPx(); val step = row.toPx(); val dayW = dayWidth.toPx()
                        drawRect(color = axisBg, topLeft = androidx.compose.ui.geometry.Offset.Zero, size = androidx.compose.ui.geometry.Size(g, size.height))
                        for (d in 0 until days) {
                            val isToday = monday?.plusDays(d.toLong()) == schoolToday()
                            val fill = when {
                                isToday -> todayTint
                                d >= 5 -> weekendTint
                                else -> null
                            }
                            if (fill != null) {
                                drawRect(
                                    color = fill,
                                    topLeft = androidx.compose.ui.geometry.Offset(g + d * dayW, 0f),
                                    size = androidx.compose.ui.geometry.Size(dayW, size.height)
                                )
                            }
                        }
                        for (i in 0..drawnPeriods) {
                            drawLine(lineColor, androidx.compose.ui.geometry.Offset(g, i * step), androidx.compose.ui.geometry.Offset(size.width, i * step), 1f)
                        }
                        for (i in 0..days) {
                            drawLine(lineColor, androidx.compose.ui.geometry.Offset(g + i * dayW, 0f), androidx.compose.ui.geometry.Offset(g + i * dayW, size.height), 1f)
                        }
                    }
                    repeat(labeledPeriods) { index ->
                        val startLabel = Periods.gridStartLabel(index + 1, periodSchedule)
                        Column(
                            Modifier.offset(y = row * index).width(gutter).height(row).padding(top = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text("${index + 1}", style = TextStyle(fontSize = 11.5.sp, fontWeight = FontWeight.Medium, platformStyle = compactText))
                            Text(
                                startLabel.replace("/", "/\n"),
                                style = TextStyle(fontSize = 7.5.sp, lineHeight = 9.sp, platformStyle = compactText),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                modifier = Modifier.fillMaxWidth().testTag("periodStart${index + 1}").semantics { contentDescription = startLabel }
                            )
                        }
                    }
                    blockGroups.forEach { group ->
                        if (group.isConflict) {
                            val conflictBg = if (dark) Color(0xFFFF9800).copy(alpha = 0.26f) else Color(0xFFF57C00).copy(alpha = 0.20f)
                            val conflictAccent = if (dark) Color(0xFFFFB74D) else Color(0xFFE65100)
                            val conflictContent = if (dark) Color(0xFFFFE0B2) else Color(0xFF4E2600)
                            Surface(
                                onClick = { onCourses(group.blocks) },
                                shape = RoundedCornerShape(12.dp),
                                color = conflictBg,
                                contentColor = conflictContent,
                                modifier = Modifier
                                    .offset(x = gutter + dayWidth * (group.day - 1) + 2.dp, y = row * (group.start - 1) + 2.dp)
                                    .width(dayWidth - 4.dp)
                                    .height(row * (group.end - group.start + 1) - 4.dp)
                                    .semantics { contentDescription = "${group.blocks.size} 门课冲突，周${weekdayLabelFor(group.day)} 第 ${group.start}–${group.end} 节" }
                            ) {
                                Column(
                                    Modifier.fillMaxSize().padding(horizontal = 3.dp, vertical = 4.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    Icon(
                                        Icons.Default.Warning,
                                        contentDescription = null,
                                        tint = conflictAccent,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.height(3.dp))
                                    Text(
                                        "${group.blocks.size} 门课冲突",
                                        fontSize = 10.5.sp,
                                        lineHeight = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        } else {
                            val block = group.blocks.first()
                            val color = CoursePalette.colorFor(block, courseColors, dark)
                            val shortRoom = block.room.substringBefore('(').substringBefore('（')
                            Surface(
                                onClick = { onCourses(listOf(block)) },
                                shape = RoundedCornerShape(12.dp),
                                color = color.background,
                                contentColor = color.content,
                                modifier = Modifier
                                    .offset(x = gutter + dayWidth * (block.day - 1) + 2.dp, y = row * (block.start - 1) + 2.dp)
                                    .width(dayWidth - 4.dp)
                                    .height(row * (block.end - block.start + 1) - 4.dp)
                                    .semantics { contentDescription = "${block.name}，${block.room}，${block.periodText}" }
                            ) {
                                Box(Modifier.fillMaxSize()) {
                                    Box(Modifier.fillMaxHeight().width(3.dp).background(color.accent))
                                    Column(
                                        Modifier.fillMaxSize().padding(start = 7.dp, end = 4.dp, top = 7.dp, bottom = 7.dp),
                                        verticalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            block.name,
                                            fontSize = 11.sp,
                                            lineHeight = 14.sp,
                                            fontWeight = FontWeight.Medium,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false).padding(bottom = 4.dp)
                                        )
                                        if (shortRoom.isNotBlank()) {
                                            Text(
                                                shortRoom,
                                                fontSize = 9.sp,
                                                lineHeight = 12.sp,
                                                maxLines = 3,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (visibleBlocks.isEmpty()) {
                        Text(
                            emptyMessage,
                            Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = 64.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surface.copy(alpha = .95f))
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

private data class CampusEntry(
    val key: String,
    val title: String,
    val subtitle: String,
    val icon: ImageVector
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun CampusScreen(campus: CampusState, isGraduate: Boolean = false, graduateCasBound: Boolean = true, onSettings: () -> Unit, onOpen: (String) -> Unit) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val electricSubtitle = when {
        isGraduate && !graduateCasBound -> "绑定统一身份认证后查看"
        campus.electric != null -> "剩 ${campus.electric.balance} ${campus.dorm?.balanceUnit ?: "度"}"
        else -> "宿舍还剩多少电费"
    }
    val groups = if (isGraduate) {
        listOf(
            Triple("教务", 0, listOf(
                CampusEntry("exams", "考试安排", "自定义考试与线上考试", Icons.Default.Assignment),
                CampusEntry("grades", "成绩", "全部课程成绩与已修学分", Icons.Default.Assessment),
                CampusEntry("calendar", "校历", "什么时候放假？", Icons.Default.EventAvailable)
            )),
            Triple("生活", 1, listOf(
                CampusEntry("electricity", "电费", electricSubtitle, Icons.Default.Bolt),
                CampusEntry("netfee", "校园网充值", "续费、查套餐", Icons.Default.Wifi),
                CampusEntry("leave", "请销假", "请假、销假都在这里", Icons.Default.Description)
            )),
            Triple("课外", 2, listOf(
                CampusEntry("library", "图书馆", "馆藏检索、借阅与续借", Icons.Default.LocalLibrary),
                CampusEntry("campusNotices", "通知公告", "研究生院、各学院公告聚合", Icons.Default.Newspaper)
            )),
            Triple("杂项", 3, listOf(
                CampusEntry("ehall", "一网通办", "更多校园线上服务", Icons.Default.Apps),
                CampusEntry("yjsy", "研究生系统", "进入研究生管理信息系统", Icons.Default.Language)
            ))
        )
    } else {
        listOf(
            Triple("教务", 0, listOf(
                CampusEntry("exams", "考试安排", "时间、考场、座位号", Icons.Default.Assignment),
                CampusEntry("grades", "成绩", "每学期的课程成绩", Icons.Default.Assessment),
                CampusEntry("plan", "学业完成情况", "毕业要修多少学分", Icons.Default.School),
                CampusEntry("calendar", "校历", "什么时候放假？", Icons.Default.EventAvailable)
            )),
            Triple("生活", 1, listOf(
                CampusEntry("electricity", "电费", electricSubtitle, Icons.Default.Bolt),
                CampusEntry("netfee", "校园网充值", "续费、查套餐", Icons.Default.Wifi),
                CampusEntry("checkin", "签到", "按时点一下，别断签", Icons.Default.Verified),
                CampusEntry("leave", "请销假", "请假、销假都在这里", Icons.Default.Description)
            )),
            Triple("课外", 2, listOf(
                CampusEntry("campusNotices", "通知公告", "教务处、各学院公告聚合", Icons.Default.Newspaper),
                CampusEntry("library", "图书馆", "馆藏检索、借阅与续借", Icons.Default.LocalLibrary),
                CampusEntry("xgyj", "西工印迹", "第二课堂、活动与学分", Icons.Default.EmojiEvents),
                CampusEntry("freeClassroom", "空教室", "实时查询空闲自习教室", Icons.Default.MeetingRoom)
            )),
            Triple("杂项", 3, listOf(
                CampusEntry("ehall", "一网通办", "更多校园线上服务", Icons.Default.Apps),
                CampusEntry("eams", "教务系统", "进入学校教务网页", Icons.Default.Language)
            ))
        )
    }
    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            LargeTopAppBar(
                title = { Text("校园", fontWeight = FontWeight.SemiBold) },
                actions = {
                    IconButton(onClick = onSettings) {
                        Icon(Icons.Default.Settings, "设置")
                    }
                },
                scrollBehavior = scrollBehavior
            )
        }
    ) { innerPadding ->
        ResponsiveWidthBox(modifier = Modifier.padding(innerPadding).fillMaxSize()) {
            LazyColumn(
                Modifier.fillMaxSize().testTag("campus"),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                groups.forEach { (title, tone, entries) ->
                    item(key = title) {
                        val iconBg = when (tone) {
                            0 -> MaterialTheme.colorScheme.primaryContainer
                            1 -> MaterialTheme.colorScheme.secondaryContainer
                            2 -> MaterialTheme.colorScheme.tertiaryContainer
                            else -> MaterialTheme.colorScheme.surfaceVariant
                        }
                        val iconFg = when (tone) {
                            0 -> MaterialTheme.colorScheme.onPrimaryContainer
                            1 -> MaterialTheme.colorScheme.onSecondaryContainer
                            2 -> MaterialTheme.colorScheme.onTertiaryContainer
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                        GroupedSection(title = title) {
                            entries.forEach { entry ->
                                item { shape ->
                                    GroupedNavigationRow(
                                        shape = shape,
                                        title = entry.title,
                                        subtitle = entry.subtitle,
                                        icon = entry.icon,
                                        iconContainerColor = iconBg,
                                        iconTint = iconFg,
                                        onClick = { onOpen(entry.key) }
                                    )
                                }
                            }
                        }
                    }
                }
                item { Spacer(Modifier.height(8.dp)) }
            }
        }
    }
}

@Composable internal fun ErrorCard(message: String) { Surface(color = MaterialTheme.colorScheme.errorContainer, shape = MaterialTheme.shapes.medium) { Text(message, Modifier.padding(14.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onErrorContainer) } }
@Composable private fun DetailRow(icon: ImageVector, text: String) { Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { Icon(icon, null, tint = MaterialTheme.colorScheme.primary); Text(text) } }
