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
import androidx.compose.ui.layout.Layout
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.*
import top.yukonga.miuix.kmp.theme.MiuixTheme
import com.xatune.app.BuildConfig
import com.xatune.app.data.GraduateLoginSession
import com.xatune.app.data.SchedulePreferences
import com.xatune.app.data.ThemePreferences
import com.xatune.app.data.AppThemeConfig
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

@Composable fun HelperApp(
    model: HelperViewModel,
    announcements: AnnouncementViewModel? = null,
    themePreferences: ThemePreferences? = null
) {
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
        else -> MainShell(state, model, { if (state.isGraduate) model.openGraduateRelogin() else relogin = true }, announcements, themePreferences)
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
    AppAlertDialog(
        onDismissRequest = onDismiss,
        title = titleText,
        summary = if (apiUrl != null) "确认后将在浏览器中打开对应下载链接，由你完成安装。"
        else "确认后将在浏览器中打开 GitHub Release 页面，由你下载并安装新版本。",
        confirmText = if (apiUrl == null) "前往 GitHub 下载" else null,
        onConfirm = if (apiUrl == null) ({ openLink(release.url) }) else null,
        dismissText = "稍后",
        onDismissButton = onDismiss
    ) {
        if (notes.isNotBlank()) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MiuixTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.55f),
                modifier = Modifier.fillMaxWidth().testTag("updateChangelog")
            ) {
                Column(
                    Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        "更新日志",
                        style = MiuixTheme.textStyles.footnote1,
                        fontWeight = FontWeight.SemiBold,
                        color = MiuixTheme.colorScheme.primary
                    )
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(max = 240.dp)
                            .verticalScroll(rememberScrollState())
                    ) {
                        Text(
                            notes,
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.onSurface,
                            lineHeight = 20.sp
                        )
                    }
                }
            }
        }
        if (linkError) {
            Text(
                "没有可打开下载链接的浏览器，请安装浏览器后重试。",
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.error
            )
        }
        if (apiUrl != null) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AppPrimaryButton(
                    onClick = { openLink(release.url) },
                    modifier = Modifier.fillMaxWidth().testTag("updateDownloadGithub")
                ) { Text("前往 GitHub 下载", color = MiuixTheme.colorScheme.onPrimary) }
                AppOutlinedButton(
                    onClick = { openLink(apiUrl) },
                    modifier = Modifier.fillMaxWidth().testTag("updateDownloadApi")
                ) { Text("国内服务器下载", color = MiuixTheme.colorScheme.onSurface) }
            }
        }
    }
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
    val dark = isSystemInDarkTheme()
    Surface(Modifier.fillMaxSize().then(backModifier)) {
        ResponsiveWidthBox(maxWidth = 480.dp, modifier = Modifier.fillMaxSize()) {
            Column(
                Modifier
                    .safeDrawingPadding()
                    .imePadding()
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 28.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Spacer(Modifier.height(10.dp))
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MiuixTheme.colorScheme.tertiaryContainer,
                        modifier = Modifier.size(64.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                androidx.compose.ui.res.painterResource(com.xatune.app.R.drawable.ic_xatune_mark),
                                null,
                                Modifier.size(34.dp),
                                tint = MiuixTheme.colorScheme.onTertiaryContainer
                            )
                        }
                    }
                    Text("XATune", style = MiuixTheme.textStyles.title1, fontWeight = FontWeight.Bold, color = MiuixTheme.colorScheme.onSurface)
                    Text(
                        if (selectedIdentity == CampusIdentity.GRADUATE) "使用研究生管理信息系统登录" else "使用校园统一身份认证登录",
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                }
                Spacer(Modifier.height(2.dp))
                AppSegmentedBar(
                    options = CampusIdentity.entries.map { it.title },
                    selectedIndex = CampusIdentity.entries.indexOf(selectedIdentity).coerceAtLeast(0),
                    onSelect = { idx ->
                        if (!state.busy) selectedIdentity = CampusIdentity.entries[idx]
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                ContentCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        AppTextField(
                            value = account,
                            onValueChange = { account = it.trim() },
                            label = "学号",
                            leadingIcon = { Icon(Icons.Default.Person, null, Modifier.padding(start = 12.dp).size(20.dp), tint = MiuixTheme.colorScheme.onSurfaceVariantSummary) },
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
                        AppTextField(
                            value = password,
                            onValueChange = { password = it },
                            label = if (selectedIdentity == CampusIdentity.GRADUATE) "研究生系统密码" else "统一认证密码",
                            leadingIcon = { Icon(Icons.Default.Lock, null, Modifier.padding(start = 12.dp).size(20.dp), tint = MiuixTheme.colorScheme.onSurfaceVariantSummary) },
                            singleLine = true,
                            enabled = !state.busy,
                            visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { visible = !visible }, minWidth = 40.dp, minHeight = 40.dp) {
                                    Icon(
                                        if (visible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                        if (visible) "隐藏密码" else "显示密码",
                                        tint = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                    )
                                }
                            },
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
                                Box(Modifier.weight(1f)) {
                                    AppTextField(
                                        value = captcha,
                                        onValueChange = { captcha = it },
                                        label = "验证码",
                                        leadingIcon = { Icon(Icons.Default.Security, null, Modifier.padding(start = 12.dp).size(20.dp), tint = MiuixTheme.colorScheme.onSurfaceVariantSummary) },
                                        singleLine = true,
                                        enabled = !state.busy,
                                        keyboardOptions = KeyboardOptions(
                                            keyboardType = KeyboardType.Ascii,
                                            autoCorrectEnabled = false,
                                            imeAction = ImeAction.Go
                                        ),
                                        keyboardActions = KeyboardActions(onGo = { submitLogin() }),
                                        modifier = Modifier.fillMaxWidth().focusRequester(captchaFocus).testTag("graduateCaptcha")
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .size(width = 96.dp, height = 46.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(MiuixTheme.colorScheme.surfaceContainerHighest)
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
                                        captchaLoading -> CircularProgressIndicator(size = 18.dp, strokeWidth = 2.dp)
                                        else -> Text(
                                            if (captchaFailed) "点击重试" else "加载中",
                                            style = MiuixTheme.textStyles.footnote2,
                                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                        )
                                    }
                                }
                            }
                        }
                        Reveal(state.error != null) { state.error?.let { ErrorCard(it) } }
                        val canSubmit = !state.busy && account.trim().isNotEmpty() && password.isNotEmpty() &&
                            (selectedIdentity != CampusIdentity.GRADUATE || (graduateSession != null && captcha.trim().isNotEmpty()))
                        AppPrimaryButton(
                            onClick = ::submitLogin,
                            enabled = canSubmit,
                            cornerRadius = 16.dp,
                            modifier = Modifier.fillMaxWidth().height(52.dp).testTag("login")
                        ) {
                            if (state.busy) CircularProgressIndicator(
                                size = 22.dp,
                                strokeWidth = 2.dp,
                                colors = ProgressIndicatorDefaults.progressIndicatorColors(foregroundColor = MiuixTheme.colorScheme.onPrimary)
                            ) else Text("登录", color = MiuixTheme.colorScheme.onPrimary, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                InfoPanel("凭据仅加密保存在此设备，直接连接学校服务器。", Icons.Default.Lock)
                ContentCard(
                    modifier = Modifier.fillMaxWidth().testTag("enterStandalone"),
                    tint = CampusSemanticColors.course(dark),
                    onClick = if (!state.busy) ({ onStandalone() }) else null
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        SemanticIconBadge(
                            icon = Icons.Default.CalendarMonth,
                            tint = CampusSemanticColors.course(dark),
                            size = 36.dp,
                            iconSize = 20.dp,
                            cornerRadius = 10.dp
                        )
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("其他高校 · 仅用课表", style = MiuixTheme.textStyles.headline1, fontWeight = FontWeight.SemiBold, color = MiuixTheme.colorScheme.onSurface)
                            Text("免登录，支持自定义作息与本地排课", style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                        }
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MiuixTheme.colorScheme.onSurfaceVariantActions)
                    }
                }
                if (BuildConfig.DEMO_ENABLED) onDemo?.let { demo ->
                    ContentCard(
                        modifier = Modifier.fillMaxWidth().testTag("demo"),
                        onClick = if (!state.busy) demo else null
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            SemanticIconBadge(
                                icon = Icons.Default.School,
                                tint = MiuixTheme.colorScheme.primary,
                                size = 36.dp,
                                iconSize = 20.dp,
                                cornerRadius = 10.dp
                            )
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("体验校园助手 · 调试版", style = MiuixTheme.textStyles.headline1, fontWeight = FontWeight.SemiBold, color = MiuixTheme.colorScheme.onSurface)
                                Text("使用模拟数据预览全部界面与功能", style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                            }
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MiuixTheme.colorScheme.onSurfaceVariantActions)
                        }
                    }
                }
                var openSourceLicenses by remember { mutableStateOf(false) }
                if (openSourceLicenses) {
                    androidx.compose.ui.window.Dialog(
                        onDismissRequest = { openSourceLicenses = false },
                        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
                    ) {
                        ApplyDialogTransition()
                        OpenSourceLicensesScreen(onBack = { openSourceLicenses = false })
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    AppTextActionButton(onClick = { privacy = true }) { Text("隐私政策", color = MiuixTheme.colorScheme.primary) }
                    AppTextActionButton(onClick = { openSourceLicenses = true }) { Text("开源许可与致谢", color = MiuixTheme.colorScheme.primary) }
                }
                onBack?.let { AppTextActionButton(onClick = it, modifier = Modifier.fillMaxWidth()) { Text("返回离线课表", color = MiuixTheme.colorScheme.primary) } }
            }
        }
    }
}

internal data class CourseDetailTarget(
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

internal fun participantsForWeek(state: UiState, week: Int): List<TimetableParticipant> {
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

@Composable private fun MainShell(
    state: UiState,
    model: HelperViewModel,
    onRelogin: () -> Unit,
    announcements: AnnouncementViewModel?,
    themePreferences: ThemePreferences?
) {
    val scrollPositionStore = remember(state.isStandalone, state.account) { ScrollPositionStore() }
    val defaultThemeConfig = remember { AppThemeConfig.defaultForSdk() }
    val themeConfig by (themePreferences?.configFlow?.collectAsStateWithLifecycle()
        ?: remember { mutableStateOf(defaultThemeConfig) })
    var selectedAnnouncement by remember { mutableStateOf<com.xatune.app.data.ReceivedAnnouncement?>(null) }
    val whatsNewContext = LocalContext.current
    var showsWhatsNew by remember { mutableStateOf(false) }
    var whatsNewResolved by remember { mutableStateOf(!WhatsNewStore.shouldPresent(whatsNewContext)) }
    val whatsNewBlocking = !state.demo && !whatsNewResolved
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var page by rememberSaveable { mutableStateOf<String?>(null) }
    var timetableSettingsReturn by rememberSaveable { mutableStateOf<String?>("settings") }
    var remindersReturn by rememberSaveable { mutableStateOf<String?>("settings") }
    var scheduleSettingsReturn by rememberSaveable { mutableStateOf<String?>("settings") }
    var homeCardSettingsReturn by rememberSaveable { mutableStateOf<String?>("settings") }
    var chaoxingReturn by rememberSaveable { mutableStateOf<String?>("settings") }
    var academicScope by rememberSaveable { mutableStateOf<String?>(null) }
    var showCalibration by remember { mutableStateOf(false) }
    var courseDetail by remember { mutableStateOf<CourseDetailTarget?>(null) }
    var dualSelection by remember { mutableStateOf<DualSlotSelection?>(null) }
    var groupSelection by remember { mutableStateOf<GroupGridRun?>(null) }
    var editRequest by remember { mutableStateOf<CourseEditRequest?>(null) }
    var scheduleEditor by remember { mutableStateOf<ScheduleEditorRequest?>(null) }
    var history by remember { mutableStateOf(false) }
    var timetableTitleMenu by remember { mutableStateOf(false) }
    var timetableAddMenu by remember { mutableStateOf(false) }
    var scheduleAddMenu by remember { mutableStateOf(false) }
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
    var universalImportStartAI by remember { mutableStateOf(false) }
    var showCampusAIImport by remember { mutableStateOf(false) }
    var pendingGraduateCasRoute by rememberSaveable { mutableStateOf<String?>(null) }
    val chaoxingState by model.chaoxingState.collectAsStateWithLifecycle()
    val hubSegment by model.hubSegmentFlow.collectAsStateWithLifecycle()
    val scheduleDisplayMode by model.scheduleDisplayModeFlow.collectAsStateWithLifecycle()
    val homeCardOrderRaw by model.homeCardOrderFlow.collectAsStateWithLifecycle()
    val homeCardHiddenRaw by model.homeCardHiddenFlow.collectAsStateWithLifecycle()
    val campusPinnedRaw by model.campusPinnedFlow.collectAsStateWithLifecycle()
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
    val titles = remember(state.isStandalone) {
        if (state.isStandalone) listOf("首页", "课程表", "设置") else listOf("首页", "课程表", "校园")
    }
    val icons = remember(state.isStandalone) {
        if (state.isStandalone) {
            listOf(Icons.Default.Home, Icons.Default.CalendarMonth, Icons.Default.Settings)
        } else {
            listOf(Icons.Default.Home, Icons.Default.CalendarMonth, Icons.Default.AccountBalance)
        }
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
    SideEffect {
        val popped = previousPage != null && (page == null || navigateBack(previousPage) == page)
        if (popped) {
            when (val closed = previousPage) {
                "exams", "grades", "plan" -> scrollPositionStore.clearPrefix("academic:")
                "settings" -> scrollPositionStore.clear("settings:page")
                else -> if (closed != null) scrollPositionStore.clear(closed)
            }
        }
        previousPage = page
    }

    CompositionLocalProvider(LocalScrollPositionStore provides scrollPositionStore) {
        val showRoot = page == null
        Layout(
            modifier = backModifier.fillMaxSize(),
            content = {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .then(if (!showRoot) Modifier.clearAndSetSemantics { } else Modifier)
                ) {
                    val tabBackdrop = rememberLayerBackdrop(backgroundColor = MiuixTheme.colorScheme.surface)
                    val navItems = remember(titles, icons) {
                        titles.mapIndexed { index, title ->
                            GlassNavigationItem(icon = icons[index], label = title)
                        }
                    }
                    Scaffold(
                        contentWindowInsets = WindowInsets(0, 0, 0, 0),
                        bottomBar = {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 24.dp),
                                contentAlignment = Alignment.BottomCenter
                            ) {
                                GlassNavigationBar(
                                    items = navItems,
                                    selectedIndex = tab,
                                    onSelect = { tab = it },
                                    backdrop = tabBackdrop,
                                    capsuleMaxWidth = GlassNavigationBarDefaults.maxWidth(navItems.size),
                                    selectedColor = MiuixTheme.colorScheme.primary,
                                    unselectedColor = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                )
                            }
                        }
                    ) { padding ->
                        CompositionLocalProvider(LocalMainBottomBarPadding provides padding.calculateBottomPadding()) {
                            CachedTabHost(
                                targetState = tab,
                                resetKey = state.isStandalone to state.account,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .layerBackdrop(tabBackdrop)
                            ) { activeTab, isTabActive ->
                                when (activeTab) {
                                    0 -> Column(Modifier.fillMaxSize().statusBarsPadding()) {
                                        LoadingProgress(state.busy)
                                        if (state.demo) Text(
                                            "示例数据 · 未连接学校账号",
                                            Modifier.fillMaxWidth().background(MiuixTheme.colorScheme.secondaryVariant).padding(horizontal = 20.dp, vertical = 6.dp),
                                            style = MiuixTheme.textStyles.footnote1,
                                            color = MiuixTheme.colorScheme.onSecondaryVariant
                                        )
                                        Reveal(state.error != null) { state.error?.let { error ->
                                            Surface(
                                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                                                shape = RoundedCornerShape(16.dp),
                                                color = MiuixTheme.colorScheme.errorContainer
                                            ) {
                                                Column(Modifier.padding(14.dp)) {
                                                    Text(error, color = MiuixTheme.colorScheme.onErrorContainer, style = MiuixTheme.textStyles.footnote1)
                                                    Row {
                                                        if (state.needsLogin) AppTextActionButton(onClick = onRelogin, contentColor = MiuixTheme.colorScheme.onErrorContainer) { Text("重新登录") }
                                                        else if (!state.isStandalone) AppTextActionButton(onClick = model::refresh, enabled = !state.busy, contentColor = MiuixTheme.colorScheme.onErrorContainer) { Text("重试") }
                                                        AppTextActionButton(onClick = model::clearError, contentColor = MiuixTheme.colorScheme.onErrorContainer) { Text("收起") }
                                                    }
                                                }
                                            }
                                        } }
                                        if (state.isStandalone) {
                                            Box(Modifier.weight(1f).fillMaxWidth()) {
                                                HomeScreen(
                                                    state = state,
                                                    model = model,
                                                    isActive = isTabActive && page == null,
                                                    onTable = { model.setTimetableHubSegment(SchedulePreferences.SEGMENT_TIMETABLE); tab = 1 },
                                                    onOpenTimetableTab = { tab = 1 },
                                                    onOpenSchedule = ::openSchedule,
                                                    onCourse = { courseDetail = CourseDetailTarget(it) },
                                                    onAcademic = { model.campus?.dismissError(); page = it },
                                                    campus = campusState,
                                                    onAddCourse = { editRequest = CourseEditRequest(EditKind.ADD) },
                                                    onAIImportCourses = {
                                                        universalImportStartAI = true
                                                        showUniversalImport = true
                                                    },
                                                    onOpenTimetableSettings = {
                                                        timetableSettingsReturn = null
                                                        page = "timetableSettings"
                                                    },
                                                    onImportTimetable = {
                                                        universalImportStartAI = false
                                                        showUniversalImport = true
                                                    },
                                                    onEditScheduleItem = { item, kind ->
                                                        scheduleEditor = ScheduleEditorRequest(editingItem = item, initialKind = kind)
                                                    },
                                                    orderRaw = homeCardOrderRaw,
                                                    hiddenRaw = homeCardHiddenRaw,
                                                    onOpenHomeCardSettings = { homeCardSettingsReturn = null; page = "homeCardSettings" }
                                                )
                                            }
                                        } else {
                                            AppPullToRefresh(
                                                isRefreshing = state.busy,
                                                onRefresh = model::refreshHome,
                                                modifier = Modifier.weight(1f).fillMaxWidth()
                                            ) {
                                                HomeScreen(
                                                    state = state,
                                                    model = model,
                                                    isActive = isTabActive && page == null,
                                                    onTable = { model.setTimetableHubSegment(SchedulePreferences.SEGMENT_TIMETABLE); tab = 1 },
                                                    onOpenTimetableTab = { tab = 1 },
                                                    onOpenSchedule = ::openSchedule,
                                                    onCourse = { courseDetail = CourseDetailTarget(it) },
                                                    onAcademic = { openCampusRoute(it) },
                                                    campus = campusState,
                                                    onAddCourse = if (canEdit) ({ editRequest = CourseEditRequest(EditKind.ADD) }) else null,
                                                    onAIImportCourses = if (canEdit) ({ showCampusAIImport = true }) else null,
                                                    onEditScheduleItem = { item, kind ->
                                                        scheduleEditor = ScheduleEditorRequest(editingItem = item, initialKind = kind)
                                                    },
                                                    orderRaw = homeCardOrderRaw,
                                                    hiddenRaw = homeCardHiddenRaw,
                                                    onOpenHomeCardSettings = { homeCardSettingsReturn = null; page = "homeCardSettings" }
                                                )
                                            }
                                        }
                                    }
                                    1 -> {
                                        val topBarBackdrop = rememberSolidColorBackdrop(MiuixTheme.colorScheme.surface)
                                        Box(Modifier.fillMaxSize()) {
                                            Column(Modifier.fillMaxSize()) {
                                                Spacer(Modifier.statusBarsPadding().height(56.dp))
                                                CachedTabHost(
                                                    targetState = hubSegment,
                                                    resetKey = state.isStandalone to state.account,
                                                    modifier = Modifier.weight(1f).fillMaxWidth()
                                                ) { segment, isSegmentActive ->
                                                    if (segment == SchedulePreferences.SEGMENT_SCHEDULE) {
                                                        Box(Modifier.fillMaxSize()) {
                                                            ScheduleScreen(
                                                                state = state,
                                                                model = model,
                                                                isActive = isTabActive && isSegmentActive && page == null,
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
                                                        Column(Modifier.fillMaxSize()) {
                                                            LoadingProgress(state.busy)
                                                            if (state.demo) Text(
                                                                "示例数据 · 未连接学校账号",
                                                                Modifier.fillMaxWidth().background(MiuixTheme.colorScheme.secondaryVariant).padding(horizontal = 20.dp, vertical = 6.dp),
                                                                style = MiuixTheme.textStyles.footnote1,
                                                                color = MiuixTheme.colorScheme.onSecondaryVariant
                                                            )
                                                            Reveal(state.error != null) { state.error?.let { error ->
                                                                Surface(
                                                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                                                                    shape = RoundedCornerShape(16.dp),
                                                                    color = MiuixTheme.colorScheme.errorContainer
                                                                ) {
                                                                    Column(Modifier.padding(14.dp)) {
                                                                        Text(error, color = MiuixTheme.colorScheme.onErrorContainer, style = MiuixTheme.textStyles.footnote1)
                                                                        Row {
                                                                            if (state.needsLogin) AppTextActionButton(onClick = onRelogin, contentColor = MiuixTheme.colorScheme.onErrorContainer) { Text("重新登录") }
                                                                            else if (!state.isStandalone) AppTextActionButton(onClick = model::refresh, enabled = !state.busy, contentColor = MiuixTheme.colorScheme.onErrorContainer) { Text("重试") }
                                                                            AppTextActionButton(onClick = model::clearError, contentColor = MiuixTheme.colorScheme.onErrorContainer) { Text("收起") }
                                                                        }
                                                                    }
                                                                }
                                                            } }
                                                            if (state.isStandalone) {
                                                                Box(Modifier.weight(1f).fillMaxWidth()) {
                                                                    TimetableScreen(
                                                                        state = state,
                                                                        model = model,
                                                                        isActive = isTabActive && isSegmentActive && page == null,
                                                                        onCourse = { courseDetail = it },
                                                                        onDualSelect = { dualSelection = it },
                                                                        onGroupSelect = { groupSelection = it },
                                                                        onOpenPeerSelector = { showPeerSelector = true },
                                                                        onOpenCommonFree = { showCommonFree = true },
                                                                        onImportTimetable = {
                                                                            universalImportStartAI = false
                                                                            showUniversalImport = true
                                                                        },
                                                                        onAddCourse = { editRequest = CourseEditRequest(EditKind.ADD) }
                                                                    )
                                                                }
                                                            } else {
                                                                AppPullToRefresh(
                                                                    isRefreshing = state.busy,
                                                                    onRefresh = model::refresh,
                                                                    modifier = Modifier.weight(1f).fillMaxWidth()
                                                                ) {
                                                                    TimetableScreen(
                                                                        state = state,
                                                                        model = model,
                                                                        isActive = isTabActive && isSegmentActive && page == null,
                                                                        onCourse = { courseDetail = it },
                                                                        onDualSelect = { dualSelection = it },
                                                                        onGroupSelect = { groupSelection = it },
                                                                        onOpenPeerSelector = { showPeerSelector = true },
                                                                        onOpenCommonFree = { showCommonFree = true },
                                                                        onImportTimetable = {
                                                                            universalImportStartAI = false
                                                                            showUniversalImport = true
                                                                        },
                                                                        onAddCourse = { editRequest = CourseEditRequest(EditKind.ADD) }
                                                                    )
                                                                }
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                            val hubFontScale = LocalDensity.current.fontScale.coerceIn(1f, 1.25f)
                                            Layout(
                                                modifier = Modifier
                                                    .align(Alignment.TopCenter)
                                                    .fillMaxWidth()
                                                    .background(GlassTopAppBarDefaults.bandBrush(MiuixTheme.colorScheme.surface))
                                                    .statusBarsPadding()
                                                    .height(56.dp)
                                                    .padding(horizontal = 12.dp),
                                                content = {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    if (hubSegment == SchedulePreferences.SEGMENT_TIMETABLE) {
                                                        val isNonDefaultSemester = !state.isStandalone && !state.demo &&
                                                            (state.selectedSemester != state.currentSemester || (!state.isGraduate && state.kind != TableKind.STUDENT))
                                                        val hasPendingEdits = canEdit && state.pendingEdits.isNotEmpty()
                                                        Box {
                                                            GlassIconButton(
                                                                onClick = { timetableTitleMenu = true },
                                                                size = 38.dp
                                                            ) {
                                                                AppBadgeDot(visible = isNonDefaultSemester || hasPendingEdits) {
                                                                    Icon(
                                                                        Icons.Default.Menu,
                                                                        "课表菜单",
                                                                        tint = MiuixTheme.colorScheme.onSurface
                                                                    )
                                                                }
                                                            }
                                                            SemesterSplitMenu(
                                                                expanded = timetableTitleMenu,
                                                                onDismiss = { timetableTitleMenu = false },
                                                                semesters = state.semesters,
                                                                selectedId = state.selectedSemester,
                                                                enabled = !state.busy,
                                                                onSelect = { semester ->
                                                                    if (state.isStandalone) {
                                                                        model.selectStandaloneSemester(semester.id)
                                                                    } else {
                                                                        model.select(semester.id, state.kind)
                                                                    }
                                                                },
                                                                selectedKind = if (!state.isStandalone && !state.demo && !state.isGraduate) state.kind else null,
                                                                showReturnCurrent = !state.isStandalone && !state.demo && (state.selectedSemester != state.currentSemester || (!state.isGraduate && state.kind != TableKind.STUDENT)),
                                                                onReturnCurrent = { model.returnToCurrentStudent() },
                                                                onSelectKind = if (state.isStandalone || state.isGraduate) null else ({ kind -> model.select(state.selectedSemester, kind) }),
                                                                standaloneMode = state.isStandalone,
                                                                standaloneActions = if (state.isStandalone) ({
                                                                    AppDropdownMenuItem(
                                                                        text = "管理学期…",
                                                                        leadingIcon = { Icon(Icons.Default.EditCalendar, null, Modifier.size(18.dp), tint = MiuixTheme.colorScheme.onSurface) },
                                                                        onClick = {
                                                                            timetableTitleMenu = false
                                                                            timetableSettingsReturn = null
                                                                            page = "standaloneSemesters"
                                                                        }
                                                                    )
                                                                    AppDropdownMenuItem(
                                                                        text = "从教务系统导入",
                                                                        leadingIcon = { Icon(Icons.Default.Download, null, Modifier.size(18.dp), tint = MiuixTheme.colorScheme.onSurface) },
                                                                        onClick = {
                                                                            timetableTitleMenu = false
                                                                            universalImportStartAI = false
                                                                            showUniversalImport = true
                                                                        }
                                                                    )
                                                                }) else null,
                                                                extraContent = {
                                                                    AppDropdownMenuItem(
                                                                        text = "多人课表",
                                                                        leadingIcon = { Icon(Icons.Default.Groups, null, Modifier.size(18.dp), tint = MiuixTheme.colorScheme.onSurface) },
                                                                        onClick = { timetableTitleMenu = false; showPeerSelector = true }
                                                                    )
                                                                    if (canEdit) {
                                                                        AppDropdownMenuItem(
                                                                            text = if (state.pendingEdits.isEmpty()) "我的课表修改" else "我的课表修改 (${state.pendingEdits.size})",
                                                                            leadingIcon = { Icon(Icons.Default.History, null, Modifier.size(18.dp), tint = MiuixTheme.colorScheme.onSurface) },
                                                                            onClick = { timetableTitleMenu = false; history = true }
                                                                        )
                                                                    }
                                                                    AppDropdownMenuItem(
                                                                        text = "课程表设置",
                                                                        leadingIcon = { Icon(Icons.Default.Settings, null, Modifier.size(18.dp), tint = MiuixTheme.colorScheme.onSurface) },
                                                                        onClick = {
                                                                            timetableTitleMenu = false
                                                                            timetableSettingsReturn = null
                                                                            page = "timetableSettings"
                                                                        }
                                                                    )
                                                                }
                                                            )
                                                        }
                                                    }
                                                }
                                                Box {
                                                    GlassSegmentedTabRow(
                                                        tabs = listOf("课表", "日程"),
                                                        selectedIndex = if (hubSegment == SchedulePreferences.SEGMENT_SCHEDULE) 1 else 0,
                                                        onSelect = { idx ->
                                                            val key = if (idx == 1) SchedulePreferences.SEGMENT_SCHEDULE else SchedulePreferences.SEGMENT_TIMETABLE
                                                            model.setTimetableHubSegment(key)
                                                        },
                                                        backdrop = topBarBackdrop,
                                                        height = 38.dp,
                                                        modifier = Modifier.fillMaxWidth()
                                                    )
                                                }
                                                Row(
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    if (hubSegment == SchedulePreferences.SEGMENT_SCHEDULE) {
                                                        if (!state.demo) {
                                                            ChaoxingToolbarButton(
                                                                chaoxing = chaoxingState,
                                                                onClick = { openChaoxingSyncPage(null) }
                                                            )
                                                        }
                                                        Box {
                                                            GlassIconButton(
                                                                onClick = { scheduleAddMenu = true },
                                                                size = 38.dp,
                                                                modifier = Modifier.testTag("scheduleAddButton")
                                                            ) {
                                                                Icon(Icons.Default.Add, "添加", tint = MiuixTheme.colorScheme.onSurface)
                                                            }
                                                            CampusQuickAddMenu(
                                                                expanded = scheduleAddMenu,
                                                                onDismiss = { scheduleAddMenu = false },
                                                                canEditTimetable = canEdit,
                                                                onAddHomework = {
                                                                    scheduleEditor = ScheduleEditorRequest(
                                                                        editingItem = null,
                                                                        initialKind = ScheduleItemKind.HOMEWORK,
                                                                        initialDate = schoolToday()
                                                                    )
                                                                },
                                                                onAddEvent = {
                                                                    scheduleEditor = ScheduleEditorRequest(
                                                                        editingItem = null,
                                                                        initialKind = ScheduleItemKind.EVENT,
                                                                        initialDate = schoolToday()
                                                                    )
                                                                },
                                                                onAddManualCourse = if (canEdit) ({ editRequest = CourseEditRequest(EditKind.ADD) }) else null,
                                                                onAIImportCourses = if (canEdit) ({
                                                                    if (state.isStandalone) {
                                                                        universalImportStartAI = true
                                                                        showUniversalImport = true
                                                                    } else {
                                                                        showCampusAIImport = true
                                                                    }
                                                                }) else null
                                                            )
                                                        }
                                                    } else {
                                                        if (state.isStandalone && isViewingOnlySelf) {
                                                            GlassIconButton(
                                                                onClick = {
                                                                    universalImportStartAI = false
                                                                    showUniversalImport = true
                                                                },
                                                                size = 38.dp
                                                            ) {
                                                                Icon(Icons.Default.Download, "导入课表", tint = MiuixTheme.colorScheme.onSurface)
                                                            }
                                                        }
                                                        if (!state.demo && !state.isStandalone && TimetableMemberID.SELF_ID in state.selectedParticipantIds) {
                                                            GlassIconButton(
                                                                onClick = { if (!state.busy) model.refresh() },
                                                                size = 38.dp,
                                                                modifier = Modifier.testTag("timetableRefreshButton")
                                                            ) {
                                                                if (state.busy) {
                                                                    CircularProgressIndicator(size = 18.dp, strokeWidth = 2.dp)
                                                                } else {
                                                                    Icon(Icons.Default.Refresh, "刷新课表", tint = MiuixTheme.colorScheme.onSurface)
                                                                }
                                                            }
                                                        }
                                                        if (isViewingOnlySelf && canEdit) {
                                                            Box {
                                                                GlassIconButton(
                                                                    onClick = { timetableAddMenu = true },
                                                                    size = 38.dp,
                                                                    modifier = Modifier.testTag("timetableAddButton")
                                                                ) {
                                                                    Icon(Icons.Default.Add, "添加", tint = MiuixTheme.colorScheme.onSurface)
                                                                }
                                                                CampusQuickAddMenu(
                                                                    expanded = timetableAddMenu,
                                                                    onDismiss = { timetableAddMenu = false },
                                                                    canEditTimetable = canEdit,
                                                                    onAddHomework = {
                                                                        scheduleEditor = ScheduleEditorRequest(
                                                                            editingItem = null,
                                                                            initialKind = ScheduleItemKind.HOMEWORK,
                                                                            initialDate = schoolToday()
                                                                        )
                                                                    },
                                                                    onAddEvent = {
                                                                        scheduleEditor = ScheduleEditorRequest(
                                                                            editingItem = null,
                                                                            initialKind = ScheduleItemKind.EVENT,
                                                                            initialDate = schoolToday()
                                                                        )
                                                                    },
                                                                    onAddManualCourse = { editRequest = CourseEditRequest(EditKind.ADD) },
                                                                    onAIImportCourses = {
                                                                        if (state.isStandalone) {
                                                                            universalImportStartAI = true
                                                                            showUniversalImport = true
                                                                        } else {
                                                                            showCampusAIImport = true
                                                                        }
                                                                    }
                                                                )
                                                            }
                                                        } else if (soleSelectedManualPeer != null) {
                                                            GlassIconButton(
                                                                onClick = { addingManualCoursePeerId = soleSelectedManualPeer.id },
                                                                size = 38.dp
                                                            ) {
                                                                Icon(Icons.Default.Add, "添加课程", tint = MiuixTheme.colorScheme.onSurface)
                                                            }
                                                        }
                                                    }
                                                }
                                                }
                                            ) { measurables, constraints ->
                                                val totalWidth = constraints.maxWidth
                                                val totalHeight = constraints.maxHeight
                                                val gapPx = 8.dp.roundToPx()
                                                val loose = constraints.copy(minWidth = 0, minHeight = 0)
                                                val leftPlaceable = measurables[0].measure(loose)
                                                val rightPlaceable = measurables[2].measure(loose)
                                                val desiredCenterPx = (160.dp * hubFontScale).roundToPx()
                                                val minCenterPx = 148.dp.roundToPx()
                                                val availablePx = (totalWidth - leftPlaceable.width - rightPlaceable.width - gapPx * 2)
                                                    .coerceAtLeast(minCenterPx)
                                                val centerWidth = desiredCenterPx.coerceAtMost(availablePx)
                                                val centerPlaceable = measurables[1].measure(
                                                    loose.copy(minWidth = centerWidth, maxWidth = centerWidth)
                                                )
                                                val idealX = (totalWidth - centerPlaceable.width) / 2
                                                val minX = leftPlaceable.width + gapPx
                                                val maxX = totalWidth - rightPlaceable.width - gapPx - centerPlaceable.width
                                                val centerX = if (minX <= maxX) {
                                                    idealX.coerceIn(minX, maxX)
                                                } else {
                                                    minX.coerceAtMost(maxX)
                                                }
                                                layout(totalWidth, totalHeight) {
                                                    leftPlaceable.placeRelative(0, (totalHeight - leftPlaceable.height) / 2)
                                                    centerPlaceable.placeRelative(centerX, (totalHeight - centerPlaceable.height) / 2)
                                                    rightPlaceable.placeRelative(
                                                        totalWidth - rightPlaceable.width,
                                                        (totalHeight - rightPlaceable.height) / 2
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
                                                onHomeCardSettings = { homeCardSettingsReturn = null; page = "homeCardSettings" },
                                                onChaoxingSync = { openChaoxingSyncPage(null) },
                                                chaoxingStatusText = chaoxingStatusText,
                                                onWhatsNew = { showsWhatsNew = true },
                                                themeConfig = themeConfig,
                                                onThemeSettings = if (themePreferences != null) ({ page = "themeSettings" }) else null
                                            )
                                        } else {
                                            CampusScreen(
                                                campus = campusState,
                                                isGraduate = state.isGraduate,
                                                graduateCasBound = state.graduateCasBound,
                                                pinnedRaw = campusPinnedRaw,
                                                onSavePinnedKeys = model::setCampusPinnedKeys,
                                                onSettings = { page = "settings" },
                                                onOpen = { openCampusRoute(it) }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                if (page != null) {
                    ScreenTransition(page, direction = direction) { destination ->
                        when (destination) {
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
                                onHomeCardSettings = { homeCardSettingsReturn = "settings"; page = "homeCardSettings" },
                                onChaoxingSync = { openChaoxingSyncPage("settings") },
                                chaoxingStatusText = chaoxingStatusText,
                                onWhatsNew = { showsWhatsNew = true },
                                themeConfig = themeConfig,
                                onThemeSettings = if (themePreferences != null) ({ page = "themeSettings" }) else null
                            )
                            "themeSettings" -> ThemeSettingsScreen(
                                config = themeConfig,
                                onUpdateConfig = { next -> themePreferences?.config = next },
                                onBack = { page = if (state.isStandalone) null else "settings" }
                            )
                            "homeCardSettings" -> HomeCardSettingsScreen(
                                isStandalone = state.isStandalone,
                                orderRaw = homeCardOrderRaw,
                                hiddenRaw = homeCardHiddenRaw,
                                onSaveOrder = model::setHomeCardOrder,
                                onSaveHidden = model::setHomeCardHidden,
                                onReset = model::resetHomeCardSettings,
                                onBack = { page = homeCardSettingsReturn }
                            )
                            "scheduleSettings" -> ScheduleSettingsScreen(
                                state = state,
                                onBack = { page = scheduleSettingsReturn },
                                onToggleIncludeOnlineExam = model::setIncludeOnlineExamInNextExam,
                                onOpenReminders = if (!state.demo) ({ remindersReturn = "scheduleSettings"; page = "notifications" }) else null
                            )
                            "chaoxingSync" -> ChaoxingSyncScreen(
                                model = model,
                                onBack = { page = chaoxingReturn }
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
                        }
                    }
                }
            }
        ) { measurables, constraints ->
            val childConstraints = constraints.copy(minWidth = constraints.maxWidth, minHeight = constraints.maxHeight)
            val rootPlaceable = if (showRoot && measurables.isNotEmpty()) measurables[0].measure(childConstraints) else null
            val overlayPlaceable = if (!showRoot && measurables.size > 1) measurables[1].measure(childConstraints) else null
            layout(constraints.maxWidth, constraints.maxHeight) {
                rootPlaceable?.placeRelative(0, 0)
                overlayPlaceable?.placeRelative(0, 0)
            }
        }
    }

    val reminderPermission = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { _ -> model.resume() }
    val reminderContext = androidx.compose.ui.platform.LocalContext.current
    val offerClasses = page == null && tab == 1 && !campusState.promptedClasses
    val offerExams = page == "exams" && !campusState.promptedExams && !state.isGraduate
    if (!state.demo && !state.isStandalone && campusState.account == state.account && !campusState.busy && (offerClasses || offerExams)) {
        var draft by remember(campusState.account, offerClasses, offerExams) { mutableStateOf(campusState.reminders) }
        var leadMenu by remember(campusState.account, offerClasses, offerExams) { mutableStateOf(false) }
        val leadOptions = listOf(5, 10, 15, 20, 30, 45, 60)
        AppAlertDialog(
            onDismissRequest = { model.campus?.acknowledgeReminders(offerClasses, enable = false) },
            title = if (offerClasses) "上课提醒" else "考试提醒",
            confirmText = "开启提醒",
            onConfirm = {
                model.campus?.acknowledgeReminders(offerClasses, enable = true, draft = draft)
                if (android.os.Build.VERSION.SDK_INT >= 33 && !com.xatune.app.platform.SystemCoordinator.notificationsAllowed(reminderContext))
                    reminderPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            },
            dismissText = "先不用",
            onDismissButton = { model.campus?.acknowledgeReminders(offerClasses, enable = false) }
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (offerClasses) {
                    Text("使用当前学期的学生课表缓存安排课前通知，可在提醒设置中随时调整。", style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    Box {
                        AppOutlinedButton(onClick = { leadMenu = true }) { Text("上课前 ${draft.classLead} 分钟", color = MiuixTheme.colorScheme.onSurface) }
                        AppDropdownMenu(expanded = leadMenu, onDismissRequest = { leadMenu = false }, alignment = PopupPositionProvider.Align.Start) {
                            leadOptions.forEach { minutes ->
                                AppDropdownMenuItem(text = "$minutes 分钟", selected = minutes == draft.classLead, onClick = {
                                    leadMenu = false
                                    draft = draft.copy(classLead = minutes)
                                })
                            }
                        }
                    }
                } else {
                    Text("根据当前学期的考试安排发送考前通知，可在提醒设置中随时调整。", style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    GroupedSection {
                        item { shape ->
                            GroupedToggleRow(shape, "前一天提醒", "${"%02d:%02d".format(draft.eveMinutes / 60, draft.eveMinutes % 60)}", draft.eve, { draft = draft.copy(eve = it) })
                        }
                        item { shape ->
                            GroupedToggleRow(shape, "当天早晨提醒", "${"%02d:%02d".format(draft.morningMinutes / 60, draft.morningMinutes % 60)}", draft.morning, { draft = draft.copy(morning = it) })
                        }
                        item { shape ->
                            GroupedToggleRow(shape, "考前提醒", "开考前 ${draft.examLead} 分钟", draft.before, { draft = draft.copy(before = it) })
                        }
                    }
                    if (draft.before) Box {
                        AppOutlinedButton(onClick = { leadMenu = true }) { Text("开考前 ${draft.examLead} 分钟", color = MiuixTheme.colorScheme.onSurface) }
                        AppDropdownMenu(expanded = leadMenu, onDismissRequest = { leadMenu = false }, alignment = PopupPositionProvider.Align.Start) {
                            leadOptions.forEach { minutes ->
                                AppDropdownMenuItem(text = "$minutes 分钟", selected = minutes == draft.examLead, onClick = {
                                    leadMenu = false
                                    draft = draft.copy(examLead = minutes)
                                })
                            }
                        }
                    }
                }
            }
        }
    }
    LaunchedEffect(
        whatsNewBlocking,
        showsWhatsNew,
        page,
        courseDetail,
        dualSelection,
        groupSelection,
        editRequest,
        history,
        showCalibration,
        showPeerSelector,
        showShareQr,
        showScanner,
        pendingImport,
        showCommonFree,
        selectedAnnouncement,
        state.notice,
        update.offer
    ) {
        if (whatsNewBlocking && !showsWhatsNew &&
            page == null && courseDetail == null && dualSelection == null && groupSelection == null &&
            editRequest == null && !history && !showCalibration && !showPeerSelector && !showShareQr &&
            !showScanner && pendingImport == null && !showCommonFree && selectedAnnouncement == null &&
            state.notice == null && update.offer == null
        ) {
            showsWhatsNew = true
        }
    }
    if (showsWhatsNew) {
        WhatsNewDialog(
            onContinue = {
                WhatsNewStore.markSeen(whatsNewContext)
                whatsNewResolved = true
                showsWhatsNew = false
            },
            onOpenSupport = {
                WhatsNewStore.markSeen(whatsNewContext)
                whatsNewResolved = true
                showsWhatsNew = false
                page = "support"
            }
        )
    }
    selectedAnnouncement?.let { record ->
        announcements?.let { center -> AnnouncementDetail(record.announcement, record.receivedAt, center) { center.acknowledge(record); selectedAnnouncement = null } }
    }
    if (!whatsNewBlocking && !showsWhatsNew && page == null && courseDetail == null && dualSelection == null && groupSelection == null && editRequest == null && !history && !showCalibration && !showPeerSelector && !showShareQr && !showScanner && pendingImport == null && !showCommonFree && selectedAnnouncement == null &&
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
        AppModalBottomSheet(onDismissRequest = { courseDetail = null }, skipPartiallyExpanded = false) { dismiss ->
            val dark = isSystemInDarkTheme()

            @Composable
            fun CourseBlockDetailContent(selected: CourseBlock, isConflictItem: Boolean) {
                val courseTint = rememberHarmonizedSemantic(
                    if (selected.isRemote) CampusSemanticColors.remoteCourse(dark) else CampusSemanticColors.course(dark)
                )
                val ownerTint = manualPeer?.let { PeerPalette.color(it.colorIndex) }
                    ?: detail.ownerName?.let { name -> state.peerTimetables.firstOrNull { it.nickname == name }?.let { PeerPalette.color(it.colorIndex) } }
                    ?: MiuixTheme.colorScheme.onSurfaceVariantSummary
                ContentCard(
                    modifier = Modifier.fillMaxWidth(),
                    tint = courseTint
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        @OptIn(ExperimentalLayoutApi::class)
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            StatusPill(
                                text = when {
                                    selected.isRemote -> "网课"
                                    selected.key.startsWith("local-") -> "自定义课程"
                                    else -> "课程"
                                },
                                color = courseTint
                            )
                            detail.ownerName?.let { owner ->
                                StatusPill(text = owner, color = ownerTint)
                            }
                            if (selected.weeksText.isNotBlank()) {
                                StatusPill(text = selected.weeksText, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                            }
                        }
                        Text(
                            selected.name,
                            style = if (isConflictItem) MiuixTheme.textStyles.title4 else MiuixTheme.textStyles.title3,
                            fontWeight = FontWeight.Bold,
                            color = MiuixTheme.colorScheme.onSurface
                        )
                        Text(
                            "周${weekdayLabelFor(selected.day)} · ${Periods.range(selected, state.periodSchedule)} · ${selected.room.ifEmpty { "未提供教室" }}",
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                        )
                        if (!detail.readOnly) {
                            Button(
                                onClick = {
                                    dismiss()
                                    scheduleEditor = ScheduleEditorRequest(
                                        initialKind = ScheduleItemKind.HOMEWORK,
                                        initialCourseName = selected.name
                                    )
                                },
                                cornerRadius = 24.dp,
                                minHeight = 44.dp,
                                insideMargin = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                                colors = ButtonDefaults.buttonColors(
                                    color = courseTint.copy(alpha = if (dark) 0.22f else 0.14f),
                                    contentColor = courseTint
                                ),
                                modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp).testTag("courseAddHomeworkButton")
                            ) {
                                Icon(Icons.Default.Checklist, null, Modifier.size(18.dp), tint = courseTint)
                                Spacer(Modifier.width(8.dp))
                                Text("为此课程添加作业 / 待办", style = MiuixTheme.textStyles.body1, fontWeight = FontWeight.SemiBold, color = courseTint)
                            }
                        }
                    }
                }
                ContentCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CardHeader(title = "详细信息", icon = Icons.Default.Info, tint = courseTint)
                        HorizontalDivider(color = MiuixTheme.colorScheme.dividerLine)
                        detail.ownerName?.let { owner ->
                            DetailInfoRow(label = "成员", value = owner, icon = Icons.Default.People)
                        }
                        DetailInfoRow(
                            label = "时间",
                            value = "周${weekdayLabelFor(selected.day)} · ${selected.periodText} · ${Periods.range(selected, state.periodSchedule)}",
                            icon = Icons.Default.Schedule
                        )
                        DetailInfoRow(
                            label = "周次",
                            value = selected.weeksText.ifEmpty { selected.weeks.joinToString("、") },
                            icon = Icons.Default.DateRange
                        )
                        DetailInfoRow(
                            label = "教室",
                            value = selected.room.ifEmpty { "未提供教室" },
                            icon = Icons.Default.LocationOn
                        )
                        DetailInfoRow(
                            label = "教师",
                            value = selected.teacher.ifEmpty { "未提供教师" },
                            icon = Icons.Default.Person
                        )
                        if (!detail.readOnly && !selected.key.startsWith("local-") && !selected.key.startsWith("ext-") && selected.key.isNotEmpty()) {
                            DetailInfoRow(label = "课程号", value = selected.key, selectable = true)
                        }
                    }
                }
                if (!detail.readOnly && canEdit) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        AppSecondaryButton(
                            onClick = {
                                editRequest = CourseEditRequest(EditKind.MOVE, selected)
                                dismiss()
                            },
                            cornerRadius = 24.dp,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("修改课程", color = MiuixTheme.colorScheme.onSecondaryVariant)
                        }
                        Button(
                            onClick = {
                                editRequest = CourseEditRequest(EditKind.REMOVE, selected)
                                dismiss()
                            },
                            cornerRadius = 24.dp,
                            minHeight = 44.dp,
                            insideMargin = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                            colors = ButtonDefaults.buttonColors(
                                color = MiuixTheme.colorScheme.errorContainer,
                                contentColor = MiuixTheme.colorScheme.error
                            ),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("移除课程", color = MiuixTheme.colorScheme.error)
                        }
                    }
                } else if (detail.readOnly && manualPeer != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        AppSecondaryButton(
                            onClick = {
                                editingManualCourse = manualPeer.id to selected
                                dismiss()
                            },
                            cornerRadius = 24.dp,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("编辑课程", color = MiuixTheme.colorScheme.onSecondaryVariant)
                        }
                        Button(
                            onClick = {
                                model.removeManualPeerCourse(manualPeer.id, selected.occurrenceIds)
                                dismiss()
                            },
                            cornerRadius = 24.dp,
                            minHeight = 44.dp,
                            insideMargin = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                            colors = ButtonDefaults.buttonColors(
                                color = MiuixTheme.colorScheme.errorContainer,
                                contentColor = MiuixTheme.colorScheme.error
                            ),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("删除课程", color = MiuixTheme.colorScheme.error)
                        }
                    }
                }
            }

            if (resolvedBlocks.size <= 1) {
                resolvedBlocks.firstOrNull()?.let { selected ->
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 20.dp)
                            .padding(bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CourseBlockDetailContent(selected, isConflictItem = false)
                    }
                }
            } else {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp)
                        .padding(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("课程冲突", style = MiuixTheme.textStyles.title3, fontWeight = FontWeight.SemiBold, color = MiuixTheme.colorScheme.onSurface)
                        StatusPill(text = "共 ${resolvedBlocks.size} 门重叠", color = rememberHarmonizedSemantic(CampusSemanticColors.warning(dark)))
                    }
                    resolvedBlocks.forEach { selected ->
                        CourseBlockDetailContent(selected, isConflictItem = true)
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
        AppAlertDialog(
            onDismissRequest = { crossSemesterSavedPeer = null },
            title = "已归档到对应学期",
            summary = "「${savedPeer.nickname}」的课表属于 ${savedPeer.semesterName}，已自动归档到该学期。",
            confirmText = "切换查看",
            onConfirm = {
                crossSemesterSavedPeer = null
                model.selectSemesterAndPeer(savedPeer.semesterId, savedPeer.id)
            },
            dismissText = "稍后",
            onDismissButton = { crossSemesterSavedPeer = null }
        )
    }

    if (showUniversalImport) {
        UniversalImportDialog(
            state = state,
            startWithAIImport = universalImportStartAI,
            onRememberSchool = model::saveLastImportedSchoolId,
            onConfirmImport = model::applyStandaloneImport,
            onGoAppLogin = {
                showUniversalImport = false
                universalImportStartAI = false
                model.leaveStandaloneMode()
            },
            onDismiss = {
                showUniversalImport = false
                universalImportStartAI = false
            }
        )
    }

    if (showCampusAIImport) {
        CampusAIImportDialog(
            state = state,
            onSaveEdits = model::saveEdits,
            onDismiss = { showCampusAIImport = false }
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
            onRequestChaoxingTaskRefresh = model::syncChaoxingTasksOnly,
            onToggleComplete = model::toggleScheduleItemCompleted,
            onPostpone = { id -> model.postponeScheduleItemDeadline(id, 1) },
            onSave = model::upsertScheduleItem,
            onDelete = model::deleteScheduleItem,
            onDismiss = { scheduleEditor = null }
        )
    }

    if (showCalibration) {
        var date by remember { mutableStateOf(state.table?.parsedMonday()?.toString().orEmpty()) }
        var actualWeek by remember { mutableIntStateOf(state.table?.parsedMonday()?.let { weekOf(it, schoolToday()) } ?: state.week.coerceIn(1, 30)) }
        var weekMenu by remember { mutableStateOf(false) }
        KeyboardAwareBottomSheet(
            title = "校准周次",
            onDismissRequest = { showCalibration = false },
            skipPartiallyExpanded = true,
            headerActions = { sheet ->
                AppCloseIconButton(onClick = sheet.dismiss, contentDescription = "取消")
                AppConfirmIconButton(
                    onClick = {
                        sheet.hideKeyboard()
                        model.calibrate(date)
                        sheet.dismiss()
                    },
                    contentDescription = "保存日期"
                )
            }
        ) { sheet ->
            ContentCard(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    CardHeader(
                        title = "按当前周次校准",
                        icon = Icons.Default.EditCalendar,
                        tint = MiuixTheme.colorScheme.primary
                    )
                    Box {
                        AppOutlinedButton(onClick = { weekMenu = true }, cornerRadius = 24.dp, modifier = Modifier.fillMaxWidth().testTag("actualWeek")) {
                            Text("现在实际是第 $actualWeek 周", color = MiuixTheme.colorScheme.onSurface)
                            Spacer(Modifier.width(4.dp))
                            Icon(Icons.Default.ArrowDropDown, null, tint = MiuixTheme.colorScheme.onSurface)
                        }
                        AppDropdownMenu(weekMenu, { weekMenu = false }, alignment = PopupPositionProvider.Align.Start) {
                            (1..30).forEach { value ->
                                AppDropdownMenuItem(
                                    text = "第 $value 周",
                                    selected = value == actualWeek,
                                    onClick = {
                                        actualWeek = value
                                        date = mondayForWeek(value).toString()
                                        weekMenu = false
                                    }
                                )
                            }
                        }
                    }
                    AppSecondaryButton(
                        onClick = {
                            model.calibrateWeek(actualWeek)
                            sheet.dismiss()
                        },
                        cornerRadius = 24.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("按这个周次校正", color = MiuixTheme.colorScheme.onSecondaryVariant) }
                }
            }
            ContentCard(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    CardHeader(
                        title = "手动指定开学日期",
                        icon = Icons.Default.CalendarToday,
                        tint = MiuixTheme.colorScheme.primary
                    )
                    AppTextField(
                        value = date,
                        onValueChange = { date = it },
                        label = "第一周周一",
                        supportingText = "日期格式 yyyy-MM-dd；仅修改本地周次。",
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

@Composable
internal fun ErrorCard(message: String) {
    Surface(modifier = Modifier.fillMaxWidth(), color = MiuixTheme.colorScheme.errorContainer, shape = RoundedCornerShape(12.dp)) {
        Text(message, Modifier.padding(14.dp), style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.onErrorContainer)
    }
}
