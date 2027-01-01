@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package com.xatune.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable fun PrivacyPolicyDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val text = remember { context.assets.open("privacy-policy.txt").bufferedReader().use { it.readText() } }
    AppModalBottomSheet(onDismissRequest = onDismiss, skipPartiallyExpanded = true) { dismiss ->
        Column(modifier = Modifier.fillMaxWidth().fillMaxHeight(0.88f)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                SemanticIconBadge(
                    icon = Icons.Default.PrivacyTip,
                    tint = MaterialTheme.colorScheme.primary,
                    size = 38.dp,
                    iconSize = 20.dp,
                    cornerRadius = 11.dp
                )
                Text(
                    "隐私政策",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(Modifier.height(10.dp))
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
            ) {
                ContentCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text,
                        modifier = Modifier.padding(18.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Spacer(Modifier.height(12.dp))
            }
            Button(
                onClick = dismiss,
                shape = CircleShape,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp).height(48.dp)
            ) {
                Text("关闭")
            }
        }
    }
}
