package com.xatune.app.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.xatune.app.data.XgYjService
import com.xatune.app.model.XgYjActivityDetail
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

private val coverClient by lazy {
    OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun XgYjActivityDetailScreen(
    service: XgYjService,
    activityId: String,
    initialTitle: String,
    onBack: () -> Unit,
    onOpenWeb: (title: String, url: String) -> Unit
) {
    val auth by service.authState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    var detail by remember(activityId) { mutableStateOf<XgYjActivityDetail?>(null) }
    var isLoading by remember(activityId) { mutableStateOf(true) }
    var errorMessage by remember(activityId) { mutableStateOf<String?>(null) }
    var actionInFlight by remember { mutableStateOf(false) }
    var actionFeedback by remember { mutableStateOf<String?>(null) }
    var showCancelPrompt by remember { mutableStateOf(false) }
    var cancelReason by remember { mutableStateOf("") }

    fun load() {
        scope.launch {
            isLoading = true
            errorMessage = null
            runCatching { service.fetchActivityDetail(activityId) }
                .onSuccess { detail = it }
                .onFailure { errorMessage = it.message ?: "加载失败" }
            isLoading = false
        }
    }

    LaunchedEffect(activityId) {
        load()
    }

    val currentDetail = detail
    val webUrl = currentDetail?.webRoute ?: "https://win.9xueqi.com/#/ActivityShow/$activityId"
    val pageTitle = currentDetail?.name ?: initialTitle

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(pageTitle, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
                    }
                },
                actions = {
                    IconButton(onClick = { load() }, enabled = !isLoading) {
                        Icon(Icons.Default.Refresh, "刷新")
                    }
                    IconButton(onClick = { onOpenWeb(pageTitle, webUrl) }) {
                        Icon(Icons.Default.Language, "在网页中打开")
                    }
                }
            )
        }
    ) { padding ->
        ResponsiveWidthBox(
            modifier = Modifier
                .padding(padding)
                .consumeWindowInsets(padding)
                .fillMaxSize()
        ) {
            when {
                isLoading && currentDetail == null -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            CircularProgressIndicator()
                            Text("正在加载活动详情…", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                errorMessage != null && currentDetail == null -> {
                    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text("加载失败", style = MaterialTheme.typography.titleMedium)
                            Text(errorMessage.orEmpty(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Button(onClick = { load() }) { Text("重试") }
                                OutlinedButton(onClick = { onOpenWeb(pageTitle, webUrl) }) { Text("在网页中打开") }
                            }
                        }
                    }
                }
                currentDetail != null -> {
                    val d = currentDetail
                    val hourUnit = auth.userInfo?.effectiveHourUnit ?: "学时"
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        item {
                            ElevatedCard(shape = MaterialTheme.shapes.large) {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    if (d.logo.startsWith("http")) {
                                        ActivityCoverImage(d.logo)
                                    }
                                    Text(d.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        if (d.classifyName.isNotEmpty()) {
                                            XgYjBadge(d.classifyName, MaterialTheme.colorScheme.primary)
                                        }
                                        if (d.hoursText.isNotEmpty()) {
                                            XgYjBadge("${d.hoursText} $hourUnit", Color(0xFFE67E22))
                                        }
                                        if (d.applyStatus != null) {
                                            XgYjBadge("已报名", Color(0xFF2E7D32))
                                        }
                                    }
                                }
                            }
                        }

                        item {
                            ElevatedCard(shape = MaterialTheme.shapes.large) {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text("活动信息", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                                    if (d.startTime.isNotEmpty() || d.endTime.isNotEmpty()) {
                                        DetailInfoRow("活动时间", formatTimeRange(d.startTime, d.endTime))
                                    }
                                    if (d.enrollStartTime.isNotEmpty() || d.enrollEndTime.isNotEmpty()) {
                                        DetailInfoRow("报名时间", formatTimeRange(d.enrollStartTime, d.enrollEndTime))
                                    }
                                    if (d.address.isNotEmpty()) {
                                        DetailInfoRow("活动地点", d.address)
                                    }
                                    val limit = d.limitCount
                                    if (limit != null && limit > 0) {
                                        val countText = d.enrollCount?.let { "$it / $limit" } ?: "限 $limit 人"
                                        DetailInfoRow("人数名额", countText)
                                    }
                                    if (d.organizerRaw.isNotEmpty()) {
                                        DetailInfoRow("主办单位", d.organizerRaw)
                                    }
                                    if (d.manager.isNotEmpty()) {
                                        DetailInfoRow("负责人", d.manager)
                                    }
                                    if (d.contact.isNotEmpty()) {
                                        DetailInfoRow("联系方式", d.contact)
                                    }
                                }
                            }
                        }

                        if (d.plainIntroduce.isNotEmpty()) {
                            item {
                                ElevatedCard(shape = MaterialTheme.shapes.large) {
                                    Column(
                                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text("活动简介", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                                        Text(
                                            d.plainIntroduce,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }

                        item {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 20.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                when {
                                    d.applyStatus != null -> {
                                        Button(
                                            onClick = { onOpenWeb(d.name, d.webRoute) },
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text("在网页中查看 / 签到")
                                        }
                                        OutlinedButton(
                                            onClick = {
                                                cancelReason = ""
                                                showCancelPrompt = true
                                            },
                                            enabled = !actionInFlight,
                                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            if (actionInFlight) {
                                                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                                            } else {
                                                Text("取消报名")
                                            }
                                        }
                                    }
                                    d.enrollMaterial == 1 -> {
                                        Button(
                                            onClick = { onOpenWeb(d.name, d.webRoute) },
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text("需提交材料，前往网页报名")
                                        }
                                    }
                                    else -> {
                                        Button(
                                            onClick = {
                                                scope.launch {
                                                    actionInFlight = true
                                                    runCatching { service.enrollActivity(activityId) }
                                                        .onSuccess {
                                                            actionFeedback = "报名成功"
                                                            load()
                                                        }
                                                        .onFailure {
                                                            actionFeedback = it.message ?: "报名失败"
                                                        }
                                                    actionInFlight = false
                                                }
                                            },
                                            enabled = !actionInFlight,
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            if (actionInFlight) {
                                                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                                            } else {
                                                Text("立即报名")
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

    actionFeedback?.let { msg ->
        AlertDialog(
            onDismissRequest = { actionFeedback = null },
            title = { Text("提示") },
            text = { Text(msg) },
            confirmButton = {
                TextButton(onClick = { actionFeedback = null }) { Text("好") }
            }
        )
    }

    if (showCancelPrompt) {
        val needsReason = currentDetail?.applyStatus == 2
        AlertDialog(
            onDismissRequest = { showCancelPrompt = false },
            title = { Text("取消报名") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        if (needsReason) "当前活动需要审核或说明原因，确认取消报名吗？"
                        else "确认取消本次活动报名吗？"
                    )
                    if (needsReason) {
                        OutlinedTextField(
                            value = cancelReason,
                            onValueChange = { cancelReason = it },
                            label = { Text("请填写取消原因") },
                            singleLine = false,
                            maxLines = 3,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showCancelPrompt = false
                        scope.launch {
                            actionInFlight = true
                            runCatching { service.cancelActivity(activityId, cancelReason) }
                                .onSuccess {
                                    actionFeedback = "已取消报名"
                                    load()
                                }
                                .onFailure {
                                    actionFeedback = it.message ?: "取消报名失败"
                                }
                            actionInFlight = false
                        }
                    }
                ) {
                    Text("确认取消", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showCancelPrompt = false }) { Text("再想想") }
            }
        )
    }
}

@Composable
private fun ActivityCoverImage(url: String) {
    var bitmap by remember(url) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(url) {
        bitmap = withContext(Dispatchers.IO) {
            runCatching {
                coverClient.newCall(Request.Builder().url(url).build()).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val bytes = resp.body?.bytes() ?: return@use null
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                }
            }.getOrNull()
        }
    }
    bitmap?.let { img ->
        Image(
            bitmap = img,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxWidth()
                .height(176.dp)
                .clip(RoundedCornerShape(12.dp))
        )
    }
}

@Composable
private fun DetailInfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(72.dp)
        )
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
internal fun XgYjBadge(text: String, color: Color) {
    Surface(
        color = color.copy(alpha = 0.12f),
        shape = RoundedCornerShape(999.dp)
    ) {
        Text(
            text = text,
            color = color,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

private fun formatTimeRange(start: String, end: String): String = when {
    start.isNotEmpty() && end.isNotEmpty() -> "$start 至 $end"
    start.isNotEmpty() -> start
    else -> end
}
