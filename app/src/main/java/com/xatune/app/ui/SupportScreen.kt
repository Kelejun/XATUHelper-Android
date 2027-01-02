package com.xatune.app.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.xatune.app.R
import com.xatune.app.platform.SaveRewardQrResult
import com.xatune.app.platform.SupportActions
import com.xatune.app.platform.WechatLaunchResult
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SupportScreen(onBack: () -> Unit) {
    val dark = isSystemInDarkTheme()
    val heartColor = rememberHarmonizedSemantic(CampusSemanticColors.supportHeart(dark))
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    var saving by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var statusIsSuccess by remember { mutableStateOf(false) }

    fun performSave() {
        if (saving) return
        scope.launch {
            saving = true
            val result = SupportActions.saveRewardQrToGallery(context)
            saving = false
            when (result) {
                SaveRewardQrResult.SAVED -> {
                    statusIsSuccess = true
                    statusMessage = "赞赏码已保存到系统相册（Pictures/XATune）。点击下方「打开微信」，在微信「扫一扫」右下角选择相册中的赞赏码即可完成赞赏。"
                }
                SaveRewardQrResult.NEEDS_PERMISSION -> {
                    statusIsSuccess = false
                    statusMessage = "请授予存储权限后再保存赞赏码到相册。"
                }
                SaveRewardQrResult.FAILED -> {
                    statusIsSuccess = false
                    statusMessage = "保存赞赏码失败，请稍后重试或直接截图保存。"
                }
            }
        }
    }

    val storagePermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            performSave()
        } else {
            statusIsSuccess = false
            statusMessage = "未授予相册写入权限，无法保存赞赏码，也可以直接截图并在微信扫一扫中使用。"
        }
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(
                title = { Text("赞助支持", fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
                    }
                },
                scrollBehavior = scrollBehavior
            )
        }
    ) { padding ->
        ResponsiveWidthBox(modifier = Modifier.padding(padding).fillMaxSize()) {
            LazyColumn(
                modifier = Modifier.fillMaxSize().testTag("supportScreen"),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                item {
                    ContentCard(Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            SemanticIconBadge(
                                icon = Icons.Default.Favorite,
                                tint = heartColor,
                                size = 60.dp,
                                iconSize = 30.dp,
                                cornerRadius = 16.dp,
                                harmonize = false
                            )
                            Text(
                                "感谢喜欢 XATune",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                "XATune 是个用爱发电的非官方个人项目，承诺不添加广告，也不设会员专属功能。除了业余时间与精力，维护与运营也投入了不少经济成本。\n\n如果它帮到了你的校园生活，欢迎随心给开发者回回血；赞助纯属自愿，不影响任何功能与体验。",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }

                item {
                    ContentCard(Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            Text(
                                "微信赞赏码",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = Color.White,
                                border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                                tonalElevation = 0.dp,
                                shadowElevation = 0.dp,
                                modifier = Modifier.fillMaxWidth().widthIn(max = 280.dp)
                            ) {
                                Image(
                                    painter = painterResource(R.drawable.wechat_reward_qr),
                                    contentDescription = "微信赞赏码",
                                    contentScale = ContentScale.FillWidth,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(20.dp))
                                        .testTag("wechatRewardQr")
                                )
                            }

                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Button(
                                    onClick = {
                                        if (SupportActions.needsLegacyStoragePermission(context)) {
                                            storagePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                                        } else {
                                            performSave()
                                        }
                                    },
                                    enabled = !saving,
                                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("saveRewardQr")
                                ) {
                                    if (saving) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(18.dp),
                                            strokeWidth = 2.dp,
                                            color = MaterialTheme.colorScheme.onPrimary
                                        )
                                    } else {
                                        Icon(Icons.Default.Download, null, Modifier.size(18.dp))
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    Text(if (saving) "正在保存..." else "保存赞赏码到相册")
                                }

                                OutlinedButton(
                                    onClick = {
                                        when (SupportActions.openWechat(context)) {
                                            WechatLaunchResult.OPENED_SCANNER -> {
                                                statusIsSuccess = true
                                                statusMessage = "已尝试打开微信扫一扫，在右下角「相册」中选择刚才保存的赞赏码即可。"
                                            }
                                            WechatLaunchResult.OPENED_HOME -> {
                                                statusIsSuccess = true
                                                statusMessage = "已打开微信，请点击右上角「+ → 扫一扫」，从相册选择赞赏码。"
                                            }
                                            WechatLaunchResult.NOT_INSTALLED -> {
                                                statusIsSuccess = false
                                                statusMessage = "未检测到微信，请先安装微信，或保存赞赏码后使用其他设备扫描。"
                                            }
                                            WechatLaunchResult.FAILED -> {
                                                statusIsSuccess = false
                                                statusMessage = "无法直接拉起微信，请手动打开微信「扫一扫」并从相册选取赞赏码。"
                                            }
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("openWechat")
                                ) {
                                    Icon(Icons.Default.QrCodeScanner, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text("打开微信")
                                }
                            }

                            statusMessage?.let { message ->
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = if (statusIsSuccess) {
                                        MaterialTheme.colorScheme.secondaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.errorContainer
                                    },
                                    contentColor = if (statusIsSuccess) {
                                        MaterialTheme.colorScheme.onSecondaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onErrorContainer
                                    },
                                    modifier = Modifier.fillMaxWidth().testTag("supportStatus")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(14.dp),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        verticalAlignment = Alignment.Top
                                    ) {
                                        Icon(
                                            if (statusIsSuccess) Icons.Default.CheckCircle else Icons.Default.Info,
                                            null,
                                            Modifier.size(20.dp)
                                        )
                                        Text(message, style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }

                            Text(
                                "使用微信扫一扫识别相册中的赞赏码，感谢每一位支持者。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }

                item { Spacer(Modifier.height(16.dp)) }
            }
        }
    }
}
