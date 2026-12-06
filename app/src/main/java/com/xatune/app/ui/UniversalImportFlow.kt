@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package com.xatune.app.ui

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.google.gson.Gson
import com.xatune.app.data.UniversalImportCatalog
import com.xatune.app.model.*
import com.xatune.app.platform.UniversalImportWebActivity
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

private sealed interface ImportRoute {
    data object SchoolPicker : ImportRoute
    data class AdapterPicker(val school: SchoolEntry) : ImportRoute
    data object CustomPortal : ImportRoute
    data object AIImport : ImportRoute
    data class Preview(val target: UniversalImportTarget, val result: UniversalImportResult) : ImportRoute
    data object Licenses : ImportRoute
}

private fun SchoolEntry.isSelfSchool(): Boolean = id.equals("XATU", ignoreCase = true)

@Composable
fun UniversalImportDialog(
    state: UiState,
    onRememberSchool: (String) -> Unit,
    onConfirmImport: (
        schoolName: String?,
        semesterName: String,
        mode: StandaloneImportMode,
        weekOneMonday: LocalDate,
        courses: List<Course>,
        periodSchedule: PeriodScheduleConfig?,
        schoolId: String?
    ) -> Unit,
    onGoAppLogin: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val gson = remember { Gson() }
    val indexDocument = remember(context) {
        runCatching { UniversalImportCatalog.loadBundledIndex(context) }.getOrNull()
    }
    val schools = remember(indexDocument, state.isStandalone) {
        val all = indexDocument?.schools.orEmpty()
        if (state.isStandalone) all else all.filterNot { it.isSelfSchool() }
    }
    val genericTemplates = remember(indexDocument) { indexDocument?.genericTemplates.orEmpty() }

    val backStack = remember { mutableStateListOf<ImportRoute>(ImportRoute.SchoolPicker) }
    var activeWebTarget by remember { mutableStateOf<UniversalImportTarget?>(null) }

    val webLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { activityResult ->
        val currentTarget = activeWebTarget
        activeWebTarget = null
        if (activityResult.resultCode != Activity.RESULT_OK || currentTarget == null) return@rememberLauncherForActivityResult
        val data = activityResult.data ?: return@rememberLauncherForActivityResult
        val filePath = data.getStringExtra(UniversalImportWebActivity.EXTRA_RESULT_FILE)
        val rawJson = if (!filePath.isNullOrBlank()) {
            val file = File(filePath)
            val text = runCatching { file.readText(Charsets.UTF_8) }.getOrNull()
            runCatching { file.delete() }
            text
        } else {
            data.getStringExtra(UniversalImportWebActivity.EXTRA_RESULT_JSON)
        }
        val parsed = rawJson?.let { runCatching { gson.fromJson(it, UniversalImportResult::class.java) }.getOrNull() }
            ?: return@rememberLauncherForActivityResult
        val effectiveEngine = TimetableEngineID.fromWire(
            data.getStringExtra(UniversalImportWebActivity.EXTRA_EFFECTIVE_ENGINE)
        ) ?: currentTarget.engine
        val updatedTarget = currentTarget.copy(engine = effectiveEngine)
        backStack.add(ImportRoute.Preview(updatedTarget, parsed))
    }

    fun launchPortal(target: UniversalImportTarget) {
        activeWebTarget = target
        val intent = Intent(context, UniversalImportWebActivity::class.java)
            .putExtra(UniversalImportWebActivity.EXTRA_URL, target.urlString)
            .putExtra(UniversalImportWebActivity.EXTRA_DISPLAY_TITLE, target.displayTitle)
            .putExtra(UniversalImportWebActivity.EXTRA_ENGINE, target.engine?.wireId.orEmpty())
            .putExtra(UniversalImportWebActivity.EXTRA_SOURCE_PATH, target.sourcePath.orEmpty())
            .putExtra(UniversalImportWebActivity.EXTRA_HAS_DEDICATED_SCRIPT, target.hasDedicatedScript)
            .putExtra(UniversalImportWebActivity.EXTRA_MAINTAINER, target.maintainer.orEmpty())
        webLauncher.launch(intent)
    }

    fun popOrDismiss() {
        if (backStack.size > 1) {
            backStack.removeAt(backStack.lastIndex)
        } else {
            onDismiss()
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        BackHandler { popOrDismiss() }
        Surface(Modifier.fillMaxSize()) {
            when (val route = backStack.last()) {
                ImportRoute.SchoolPicker -> SchoolPickerStep(
                    schools = schools,
                    lastSchoolId = state.lastImportedSchoolId,
                    fallbackSchoolName = state.standaloneSchoolName,
                    onClose = onDismiss,
                    onOpenCustomPortal = { backStack.add(ImportRoute.CustomPortal) },
                    onOpenAIImport = { backStack.add(ImportRoute.AIImport) },
                    onOpenLicenses = { backStack.add(ImportRoute.Licenses) },
                    onSelectSchool = { school ->
                        if (school.isSelfSchool()) {
                            onGoAppLogin?.invoke() ?: onDismiss()
                            return@SchoolPickerStep
                        }
                        onRememberSchool(school.id)
                        if (school.adapters.size == 1) {
                            launchPortal(makeTarget(school, school.adapters.first()))
                        } else {
                            backStack.add(ImportRoute.AdapterPicker(school))
                        }
                    }
                )
                is ImportRoute.AdapterPicker -> SchoolAdapterPickerStep(
                    school = route.school,
                    onBack = ::popOrDismiss,
                    onSelect = { target -> launchPortal(target) }
                )
                ImportRoute.CustomPortal -> CustomPortalSetupStep(
                    genericTemplates = genericTemplates,
                    onBack = ::popOrDismiss,
                    onOpen = { target -> launchPortal(target) },
                    onOpenAIImport = { backStack.add(ImportRoute.AIImport) }
                )
                ImportRoute.AIImport -> AIImportSetupStep(
                    onBack = ::popOrDismiss,
                    onParsed = { target, result ->
                        backStack.add(ImportRoute.Preview(target, result))
                    }
                )
                is ImportRoute.Preview -> UniversalImportPreviewStep(
                    target = route.target,
                    result = route.result,
                    currentSemesterHasCourses = state.table?.courses?.isNotEmpty() == true,
                    allowNewSemester = state.isStandalone,
                    onBack = ::popOrDismiss,
                    onTryAIImport = if (route.target.id == "ai-import") null else {
                        { backStack.add(ImportRoute.AIImport) }
                    },
                    onConfirm = { semesterName, mode, monday, courses, detectedSchedule ->
                        route.target.schoolId?.let(onRememberSchool)
                        onConfirmImport(
                            route.target.schoolName,
                            semesterName,
                            mode,
                            monday,
                            courses,
                            detectedSchedule,
                            route.target.schoolId
                        )
                        onDismiss()
                    }
                )
                ImportRoute.Licenses -> OpenSourceLicensesScreen(onBack = ::popOrDismiss)
            }
        }
    }
}

private fun makeTarget(school: SchoolEntry, adapter: SchoolAdapterEntry): UniversalImportTarget =
    UniversalImportTarget(
        id = adapter.adapterId,
        schoolId = school.id,
        schoolName = school.name,
        displayTitle = school.name,
        adapterName = adapter.name,
        urlString = adapter.url,
        engine = adapter.engine,
        hasDedicatedScript = adapter.hasDedicatedAdapter,
        maintainer = adapter.maintainer,
        sourcePath = adapter.sourcePath
    )

@Composable
private fun SchoolPickerStep(
    schools: List<SchoolEntry>,
    lastSchoolId: String?,
    fallbackSchoolName: String?,
    onClose: () -> Unit,
    onOpenCustomPortal: () -> Unit,
    onOpenAIImport: () -> Unit,
    onOpenLicenses: () -> Unit,
    onSelectSchool: (SchoolEntry) -> Unit
) {
    var query by remember { mutableStateOf("") }
    val trimmedQuery = query.trim()

    val filtered = remember(schools, query) {
        UniversalImportCatalog.searchSchools(schools, query)
    }
    val grouped = remember(schools) {
        schools.groupBy { it.initial }.entries.sortedBy { it.key }.map { it.key to it.value }
    }
    val lastUsed = remember(schools, lastSchoolId, fallbackSchoolName) {
        UniversalImportCatalog.resolveLastUsedSchool(schools, lastSchoolId, fallbackSchoolName)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("导入课表", fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(Icons.Default.Close, "关闭")
                    }
                }
            )
        }
    ) { padding ->
        ResponsiveWidthBox(modifier = Modifier.padding(padding).fillMaxSize()) {
            LazyColumn(
                modifier = Modifier.fillMaxSize().testTag("universalSchoolPicker"),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = { Text("搜索学校名、拼音或首字母") },
                        leadingIcon = { Icon(Icons.Default.Search, null) },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth().testTag("schoolSearchField")
                    )
                }

                if (trimmedQuery.isEmpty() && lastUsed != null) {
                    item {
                        GroupedSection(title = "上次使用") {
                            item { shape ->
                                SchoolRow(shape = shape, school = lastUsed, onClick = { onSelectSchool(lastUsed) })
                            }
                        }
                    }
                }

                item {
                    GroupedSection {
                        item { shape ->
                            GroupedNavigationRow(
                                shape = shape,
                                title = "未找到学校？按教务类型输入网址",
                                subtitle = "支持新旧正方、强智、金智、树维、联奕、URP、青果、超星",
                                icon = Icons.Default.Language,
                                iconContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                iconTint = MaterialTheme.colorScheme.onPrimaryContainer,
                                onClick = onOpenCustomPortal
                            )
                        }
                        item { shape ->
                            GroupedNavigationRow(
                                shape = shape,
                                title = "AI 识图导入课表",
                                subtitle = "教务未适配时，截图课表交给任意 AI 后粘贴导入",
                                icon = Icons.Default.AutoAwesome,
                                iconContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                                iconTint = MaterialTheme.colorScheme.onSecondaryContainer,
                                onClick = onOpenAIImport
                            )
                        }
                    }
                }

                if (trimmedQuery.isEmpty()) {
                    grouped.forEach { (initial, items) ->
                        item(key = "header-$initial") {
                            Text(
                                text = initial,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(start = 6.dp, top = 6.dp)
                            )
                        }
                        itemsIndexed(items, key = { _, s -> "group-$initial-${s.id}" }) { idx, school ->
                            SchoolRow(
                                shape = groupedItemShape(idx, items.size),
                                school = school,
                                onClick = { onSelectSchool(school) }
                            )
                        }
                    }
                } else if (filtered.isEmpty()) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(Icons.Default.Search, null, Modifier.size(32.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text("没有匹配的学校", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
                                Text(
                                    "可以尝试学校简称、拼音首字母，或按教务系统类型手动输入网址。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Button(onClick = onOpenCustomPortal) {
                                        Text("按教务类型输入网址")
                                    }
                                    OutlinedButton(onClick = onOpenAIImport) {
                                        Text("AI 识图导入")
                                    }
                                }
                            }
                        }
                    }
                } else {
                    item {
                        Text(
                            text = "搜索结果（${filtered.size}）",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(start = 6.dp, top = 4.dp)
                        )
                    }
                    itemsIndexed(filtered, key = { _, s -> "search-${s.id}" }) { idx, school ->
                        SchoolRow(
                            shape = groupedItemShape(idx, filtered.size),
                            school = school,
                            onClick = { onSelectSchool(school) }
                        )
                    }
                }

                item {
                    GroupedSection {
                        item { shape ->
                            GroupedNavigationRow(
                                shape = shape,
                                title = "高校入口索引致谢与开源许可",
                                onClick = onOpenLicenses
                            )
                        }
                    }
                }

                item { Spacer(Modifier.height(12.dp)) }
            }
        }
    }
}

@Composable
private fun SchoolRow(
    shape: androidx.compose.ui.graphics.Shape,
    school: SchoolEntry,
    onClick: () -> Unit
) {
    val subtitle = if (school.isSelfSchool()) {
        "本校账号 · 前往 App 登录页"
    } else if (school.adapters.size == 1) {
        val adapter = school.adapters.first()
        "${adapter.summaryShortName} · 贡献者：${adapter.maintainer}"
    } else {
        "${school.adapters.size} 个教务入口"
    }
    GroupedNavigationRow(
        shape = shape,
        title = school.name,
        subtitle = subtitle,
        onClick = onClick
    )
}

@Composable
private fun SchoolAdapterPickerStep(
    school: SchoolEntry,
    onBack: () -> Unit,
    onSelect: (UniversalImportTarget) -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(school.name, fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
                    }
                }
            )
        }
    ) { padding ->
        ResponsiveWidthBox(modifier = Modifier.padding(padding).fillMaxSize()) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    GroupedSection(title = "选择教务入口") {
                        school.adapters.forEach { adapter ->
                            item { shape ->
                                Surface(
                                    shape = shape,
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    modifier = Modifier.fillMaxWidth().clip(shape).clickable {
                                        onSelect(makeTarget(school, adapter))
                                    }
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Text(adapter.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                                                Surface(
                                                    shape = RoundedCornerShape(999.dp),
                                                    color = MaterialTheme.colorScheme.primaryContainer
                                                ) {
                                                    Text(
                                                        adapter.category.displayName,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                                    )
                                                }
                                            }
                                            Text(
                                                "${adapter.summaryDisplayName} · 贡献者：${adapter.maintainer}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            if (adapter.description.isNotBlank()) {
                                                Text(
                                                    adapter.description,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                        Icon(
                                            Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                            null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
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

@Composable
private fun CustomPortalSetupStep(
    genericTemplates: List<GenericTemplateEntry>,
    onBack: () -> Unit,
    onOpen: (UniversalImportTarget) -> Unit,
    onOpenAIImport: () -> Unit
) {
    var selectedEngine by remember { mutableStateOf(TimetableEngineID.ZF_NEW) }
    var urlText by remember { mutableStateOf("") }
    var schoolNameText by remember { mutableStateOf("") }
    var validationError by remember { mutableStateOf<String?>(null) }
    var engineMenuOpen by remember { mutableStateOf(false) }

    val matchingTemplate = remember(genericTemplates, selectedEngine) {
        genericTemplates.firstOrNull { it.engine == selectedEngine }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("自定义教务导入", fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
                    }
                }
            )
        }
    ) { padding ->
        ResponsiveWidthBox(modifier = Modifier.padding(padding).fillMaxSize()) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                item {
                    GroupedSection(
                        title = "教务系统类型",
                        footer = "如果不清楚本校教务类型，可打开网页后在右上角菜单中随时切换尝试。"
                    ) {
                        item { shape ->
                            Box {
                                GroupedNavigationRow(
                                    shape = shape,
                                    title = "教务类型",
                                    value = selectedEngine.displayName,
                                    onClick = { engineMenuOpen = true }
                                )
                                DropdownMenu(expanded = engineMenuOpen, onDismissRequest = { engineMenuOpen = false }) {
                                    TimetableEngineID.entries.forEach { engine ->
                                        DropdownMenuItem(
                                            text = { Text(engine.displayName) },
                                            onClick = {
                                                selectedEngine = engine
                                                engineMenuOpen = false
                                            }
                                        )
                                    }
                                }
                            }
                        }
                        matchingTemplate?.let { tpl ->
                            item { shape ->
                                GroupedValueRow(
                                    shape = shape,
                                    title = "通用规则参考",
                                    value = "贡献者：${tpl.maintainer}"
                                )
                            }
                        }
                    }
                }

                item {
                    GroupedSection(title = "教务网址") {
                        item { shape ->
                            Surface(
                                shape = shape,
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    OutlinedTextField(
                                        value = urlText,
                                        onValueChange = { urlText = it },
                                        label = { Text("教务系统网址") },
                                        placeholder = { Text("https://jw.example.edu.cn") },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    OutlinedTextField(
                                        value = schoolNameText,
                                        onValueChange = { schoolNameText = it },
                                        label = { Text("学校名称（选填，用于显示）") },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        }
                    }
                }

                validationError?.let { msg ->
                    item {
                        Text(msg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 6.dp))
                    }
                }

                item {
                    Button(
                        onClick = {
                            val normalized = UniversalImportCatalog.normalizePortalUrl(urlText)
                            if (normalized == null) {
                                validationError = "请输入有效的 http 或 https 教务系统网址。"
                                return@Button
                            }
                            validationError = null
                            val cleanSchool = schoolNameText.trim().ifEmpty { null }
                            val host = runCatching { java.net.URI(normalized).host }.getOrNull()
                            onOpen(
                                UniversalImportTarget(
                                    id = "custom-${selectedEngine.wireId}-$normalized",
                                    schoolName = cleanSchool,
                                    displayTitle = cleanSchool ?: host ?: "教务导入",
                                    adapterName = selectedEngine.displayName,
                                    urlString = normalized,
                                    engine = selectedEngine,
                                    maintainer = matchingTemplate?.maintainer,
                                    sourcePath = matchingTemplate?.sourcePath
                                )
                            )
                        },
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Text("打开网页登录")
                    }
                }

                item {
                    GroupedSection {
                        item { shape ->
                            GroupedNavigationRow(
                                shape = shape,
                                title = "教务系统不兼容？改用 AI 识图导入",
                                subtitle = "截图完整课表交给任意 AI，粘贴结果即可导入",
                                icon = Icons.Default.AutoAwesome,
                                iconContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                                iconTint = MaterialTheme.colorScheme.onSecondaryContainer,
                                onClick = onOpenAIImport
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AIImportSetupStep(
    onBack: () -> Unit,
    onParsed: (UniversalImportTarget, UniversalImportResult) -> Unit
) {
    val context = LocalContext.current
    var responseText by remember { mutableStateOf("") }
    var parseError by remember { mutableStateOf<String?>(null) }
    var copiedPrompt by remember { mutableStateOf(false) }
    var showPromptPreview by remember { mutableStateOf(false) }

    fun copyPrompt() {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText("XATune AI 课表提示词", AITimetableImport.PROMPT))
        copiedPrompt = true
        Toast.makeText(context, "已复制提示词，去发给 AI 吧", Toast.LENGTH_SHORT).show()
    }

    fun pasteFromClipboard() {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        val text = cm?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
        if (text.isNotEmpty()) {
            responseText = text
            parseError = null
        } else {
            Toast.makeText(context, "剪贴板为空", Toast.LENGTH_SHORT).show()
        }
    }

    fun parseAndContinue() {
        runCatching { AITimetableImport.parse(responseText) }
            .onSuccess { parsed ->
                parseError = null
                val target = UniversalImportTarget(
                    id = "ai-import",
                    schoolId = null,
                    schoolName = parsed.schoolName,
                    displayTitle = parsed.schoolName ?: "AI 识图导入",
                    adapterName = "AI 识图导入",
                    urlString = "",
                    engine = null,
                    hasDedicatedScript = false,
                    maintainer = null,
                    sourcePath = null
                )
                onParsed(target, parsed.result)
            }
            .onFailure { err ->
                parseError = err.message ?: "解析失败，请检查内容后重试"
            }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("AI 识图导入", fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
                    }
                }
            )
        },
        bottomBar = {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 2.dp
            ) {
                Column(modifier = Modifier.fillMaxWidth().navigationBarsPadding()) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 12.dp)
                    ) {
                        Button(
                            onClick = ::parseAndContinue,
                            enabled = responseText.trim().isNotEmpty(),
                            modifier = Modifier.fillMaxWidth().height(52.dp).testTag("parseAIImport"),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Text("解析并预览课表")
                        }
                    }
                }
            }
        }
    ) { padding ->
        ResponsiveWidthBox(modifier = Modifier.padding(padding).fillMaxSize()) {
            LazyColumn(
                modifier = Modifier.fillMaxSize().testTag("aiImportSetup"),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                item {
                    GroupedSection(title = "导入步骤") {
                        item { shape ->
                            AIStepRow(
                                shape = shape,
                                number = "1",
                                title = "截图学期完整课表",
                                detail = "在教务系统截取整学期的完整课表（不要只截单周课表）；若页面带有校名、作息时间或开学日期，一并截入可自动识别。"
                            )
                        }
                        item { shape ->
                            AIStepRow(
                                shape = shape,
                                number = "2",
                                title = "将提示词与截图发给 AI",
                                detail = "复制下方专用提示词，连同课表截图发给任意支持识图的 AI（建议开启「深度思考」或「专家模式」提升识别准确率）。"
                            )
                        }
                        item { shape ->
                            AIStepRow(
                                shape = shape,
                                number = "3",
                                title = "粘贴 AI 回复并解析",
                                detail = "将 AI 返回的完整 JSON 内容粘贴到下方输入框，点击底部「解析并预览课表」即可核对并导入。"
                            )
                        }
                    }
                }

                item {
                    GroupedSection(title = "专用提示词") {
                        item { shape ->
                            Surface(
                                shape = shape,
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Button(
                                        onClick = ::copyPrompt,
                                        modifier = Modifier.fillMaxWidth().height(48.dp),
                                        shape = RoundedCornerShape(14.dp)
                                    ) {
                                        Icon(
                                            if (copiedPrompt) Icons.Default.Check else Icons.Default.ContentCopy,
                                            null,
                                            Modifier.size(18.dp)
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(if (copiedPrompt) "已复制提示词，去发给 AI 吧" else "一键复制 AI 提示词")
                                    }

                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(10.dp))
                                            .clickable { showPromptPreview = !showPromptPreview }
                                            .padding(vertical = 6.dp, horizontal = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            "查看提示词全文",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Icon(
                                            if (showPromptPreview) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                            null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }

                                    if (showPromptPreview) {
                                        Surface(
                                            shape = RoundedCornerShape(12.dp),
                                            color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.6f),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text(
                                                text = AITimetableImport.PROMPT,
                                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.padding(12.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                item {
                    GroupedSection(title = "粘贴 AI 返回结果") {
                        item { shape ->
                            Surface(
                                shape = shape,
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    OutlinedTextField(
                                        value = responseText,
                                        onValueChange = {
                                            responseText = it
                                            if (parseError != null) parseError = null
                                        },
                                        placeholder = { Text("在此粘贴 AI 返回的 JSON 内容…") },
                                        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                        minLines = 6,
                                        maxLines = 12,
                                        modifier = Modifier.fillMaxWidth().testTag("aiImportInput")
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        TextButton(onClick = ::pasteFromClipboard) {
                                            Icon(Icons.Default.ContentPaste, null, Modifier.size(18.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("从剪贴板粘贴")
                                        }
                                        if (responseText.isNotEmpty()) {
                                            TextButton(
                                                onClick = {
                                                    responseText = ""
                                                    parseError = null
                                                },
                                                colors = ButtonDefaults.textButtonColors(
                                                    contentColor = MaterialTheme.colorScheme.error
                                                )
                                            ) {
                                                Text("清空")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                parseError?.let { msg ->
                    item {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.errorContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.Warning, null, tint = MaterialTheme.colorScheme.onErrorContainer)
                                Text(
                                    msg,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                        }
                    }
                }

                item { Spacer(Modifier.height(12.dp)) }
            }
        }
    }
}

@Composable
private fun AIStepRow(
    shape: androidx.compose.ui.graphics.Shape,
    number: String,
    title: String,
    detail: String
) {
    Surface(
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top
        ) {
            Box(
                modifier = Modifier
                    .padding(top = 2.dp)
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = number,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimary
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun UniversalImportPreviewStep(
    target: UniversalImportTarget,
    result: UniversalImportResult,
    currentSemesterHasCourses: Boolean,
    allowNewSemester: Boolean = true,
    onBack: () -> Unit,
    onTryAIImport: (() -> Unit)? = null,
    onConfirm: (
        semesterName: String,
        mode: StandaloneImportMode,
        weekOneMonday: LocalDate,
        courses: List<Course>,
        detectedSchedule: PeriodScheduleConfig?
    ) -> Unit
) {
    val courses = remember(result) { result.toCourses() }
    val blocks = remember(courses) { courseBlocksFrom(courses) }
    val detectedSchedule = remember(result) { result.toPeriodScheduleConfig() }

    val defaultMonday = remember(result) {
        result.parsedWeekOneMonday() ?: mondayOf(schoolToday())
    }
    var semesterName by remember(result, defaultMonday) {
        mutableStateOf(
            result.semesterName?.trim()?.takeIf { it.isNotEmpty() }
                ?: StandaloneWorkspace.defaultSemesterName(defaultMonday)
        )
    }
    var importMode by remember(currentSemesterHasCourses, allowNewSemester) {
        mutableStateOf(
            if (allowNewSemester && currentSemesterHasCourses) StandaloneImportMode.NEW_SEMESTER
            else StandaloneImportMode.OVERWRITE_CURRENT
        )
    }
    var weekOneDate by remember(defaultMonday) { mutableStateOf(defaultMonday) }
    var showDatePicker by remember { mutableStateOf(false) }
    var applyDetectedSchedule by remember(detectedSchedule) { mutableStateOf(detectedSchedule != null) }

    val alignedMonday = remember(weekOneDate) { mondayOf(weekOneDate) }
    val maxPeriod = remember(courses) { maxOf(1, courses.maxOfOrNull { it.period } ?: 0) }
    val maxWeek = remember(courses) { maxOf(1, courses.flatMap { it.weeks }.maxOrNull() ?: 0) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("确认导入", fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
                    }
                }
            )
        },
        bottomBar = {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 2.dp
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().navigationBarsPadding(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (onTryAIImport != null) {
                            TextButton(
                                onClick = onTryAIImport,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                modifier = Modifier.testTag("tryAIImportFromPreview")
                            ) {
                                Icon(Icons.Default.AutoAwesome, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("识别不正确？试试 AI 导入")
                            }
                        }
                        Button(
                            onClick = {
                                onConfirm(
                                    semesterName,
                                    importMode,
                                    alignedMonday,
                                    courses,
                                    if (applyDetectedSchedule) detectedSchedule else null
                                )
                            },
                            modifier = Modifier.fillMaxWidth().height(52.dp).testTag("confirmUniversalImport"),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Text("确认导入课表")
                        }
                    }
                }
            }
        }
    ) { padding ->
        ResponsiveWidthBox(modifier = Modifier.padding(padding).fillMaxSize()) {
            LazyColumn(
                modifier = Modifier.fillMaxSize().testTag("universalImportPreview"),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                item {
                    GroupedSection(title = "识别结果") {
                        target.schoolName?.takeIf { it.isNotBlank() }?.let { school ->
                            item { shape ->
                                GroupedValueRow(shape = shape, title = "学校", value = school)
                            }
                        }
                        item { shape ->
                            GroupedValueRow(
                                shape = shape,
                                title = "课程数",
                                value = "${blocks.size} 项（${courses.size} 个节次）"
                            )
                        }
                        item { shape ->
                            GroupedValueRow(
                                shape = shape,
                                title = "周次与节次",
                                value = "第 1–$maxWeek 周 · 最高第 $maxPeriod 节"
                            )
                        }
                    }
                }

                item {
                    GroupedSection(
                        title = "导入设置",
                        footer = "第 1 周日期将自动对齐为周一：$alignedMonday"
                    ) {
                        item { shape ->
                            Surface(
                                shape = shape,
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                OutlinedTextField(
                                    value = semesterName,
                                    onValueChange = { semesterName = if (it.length > 40) it.take(40) else it },
                                    label = { Text("学期名称") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth().padding(16.dp)
                                )
                            }
                        }
                        if (allowNewSemester) {
                            item { shape ->
                                Surface(
                                    shape = shape,
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        FilterChip(
                                            selected = importMode == StandaloneImportMode.NEW_SEMESTER,
                                            onClick = { importMode = StandaloneImportMode.NEW_SEMESTER },
                                            label = { Text("新建本地学期") }
                                        )
                                        FilterChip(
                                            selected = importMode == StandaloneImportMode.OVERWRITE_CURRENT,
                                            onClick = { importMode = StandaloneImportMode.OVERWRITE_CURRENT },
                                            label = { Text("覆盖当前学期") }
                                        )
                                    }
                                }
                            }
                        }
                        item { shape ->
                            GroupedNavigationRow(
                                shape = shape,
                                title = "第 1 周周一",
                                value = alignedMonday.toString(),
                                onClick = { showDatePicker = true }
                            )
                        }
                        detectedSchedule?.let { schedule ->
                            item { shape ->
                                GroupedToggleRow(
                                    shape = shape,
                                    title = "应用识别到的作息（${schedule.periodCount} 节）",
                                    checked = applyDetectedSchedule,
                                    onCheckedChange = { applyDetectedSchedule = it }
                                )
                            }
                        }
                    }
                }

                item {
                    Text(
                        text = "课程预览（${blocks.size}）",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 6.dp)
                    )
                }

                itemsIndexed(blocks, key = { idx, block -> "${block.id}-$idx" }) { idx, block ->
                    val shape = groupedItemShape(idx, blocks.size)
                    Surface(
                        shape = shape,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(block.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                            Text(
                                "周${block.weekdayLabel} ${block.periodText} · ${block.weeksText}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            val detail = listOf(block.teacher, block.room).filter { it.isNotBlank() }.joinToString(" · ")
                            if (detail.isNotBlank()) {
                                Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }

                item { Spacer(Modifier.height(12.dp)) }
            }
        }
    }

    if (showDatePicker) {
        val initialMillis = remember(weekOneDate) {
            weekOneDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        }
        val datePickerState = rememberDatePickerState(initialSelectedDateMillis = initialMillis)
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        datePickerState.selectedDateMillis?.let { millis ->
                            weekOneDate = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()
                        }
                        showDatePicker = false
                    }
                ) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) { Text("取消") }
            }
        ) {
            DatePicker(state = datePickerState)
        }
    }
}
