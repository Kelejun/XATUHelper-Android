package com.xatune.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.xatune.app.data.*
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun UpdateSettingsPanel(
    update: UpdateUi,
    onChannel: (UpdateChannel) -> Unit,
    onServer: (UpdateServer) -> Unit,
    onRepository: (String) -> Unit,
    onAutomatic: (Boolean) -> Unit,
    onCheck: () -> Unit
) {
    val settings = update.settings
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("更新渠道", style = MiuixTheme.textStyles.subtitle, color = MiuixTheme.colorScheme.onSurface)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            UpdateChannel.entries.forEach { channel ->
                AppFilterChip(
                    selected = settings.channel == channel,
                    onClick = { onChannel(channel) },
                    label = channel.label,
                    modifier = Modifier.testTag("updateChannel-${channel.value}")
                )
            }
        }
        Text("下载服务器", style = MiuixTheme.textStyles.subtitle, color = MiuixTheme.colorScheme.onSurface)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            AppFilterChip(
                selected = settings.server == UpdateServer.GITHUB,
                onClick = { onServer(UpdateServer.GITHUB) },
                label = "GitHub",
                modifier = Modifier.testTag("updateServer-github")
            )
            AppFilterChip(
                selected = settings.server == UpdateServer.API,
                enabled = settings.channel == UpdateChannel.RELEASE,
                onClick = { onServer(UpdateServer.API) },
                label = "国内服务器",
                modifier = Modifier.testTag("updateServer-api")
            )
            AppFilterChip(
                selected = settings.server == UpdateServer.OTHER,
                onClick = { onServer(UpdateServer.OTHER) },
                label = "其他",
                modifier = Modifier.testTag("updateServer-other")
            )
        }
        if (settings.server == UpdateServer.OTHER) {
            var url by rememberSaveable { mutableStateOf(settings.repositoryUrl) }
            AppTextField(
                value = url,
                onValueChange = { url = it; onRepository(it) },
                label = "仓库网址",
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth().testTag("updateRepositoryUrl")
            )
            Text(
                "其他服务器暂未接入，目前仅保存仓库网址。",
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
            )
        }
        HorizontalDivider(color = MiuixTheme.colorScheme.dividerLine)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("自动检测更新", style = MiuixTheme.textStyles.headline1, fontWeight = FontWeight.Medium, color = MiuixTheme.colorScheme.onSurface)
                Text(
                    "每次启动和每天 9:00 检测，系统省电限制可能延后后台检测",
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                )
            }
            Switch(
                checked = settings.automatic,
                onCheckedChange = onAutomatic,
                modifier = Modifier.testTag("automaticUpdates")
            )
        }
        if (update.logs.isEmpty()) {
            Text("暂无更新检测记录", style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
        update.logs.forEachIndexed { index, log ->
            val time = SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(Date(log.at))
            val kind = if (log.automatic) "自动" else "手动"
            val result = if (log.success) "成功：${log.detail}" else "失败，原因为：${log.detail}"
            Text(
                "$time ${kind}检测更新$result（${log.channel.label}）",
                style = MiuixTheme.textStyles.footnote1,
                color = if (log.success) MiuixTheme.colorScheme.onSurfaceVariantSummary else MiuixTheme.colorScheme.error,
                modifier = Modifier.testTag("updateLog$index")
            )
        }
        AppSecondaryButton(
            onClick = onCheck,
            enabled = !update.checking,
            modifier = Modifier.fillMaxWidth().testTag("checkUpdates")
        ) {
            if (update.checking) {
                CircularProgressIndicator(size = 18.dp, strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
            }
            Text(
                if (update.checking) "正在检查更新…" else "检查更新",
                color = MiuixTheme.colorScheme.onSecondaryVariant
            )
        }
        update.message?.let {
            Text(
                it,
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceSecondary,
                modifier = Modifier.testTag("updateStatus")
            )
        }
    }
}
