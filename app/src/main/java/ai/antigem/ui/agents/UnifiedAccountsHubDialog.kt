package ai.antigem.ui.agents

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.antigem.data.local.OpenagentFreeCliCatalog
import ai.antigem.data.local.OpenagentFreeQuotaRouter
import ai.antigem.data.local.OpenagentKeyVault
import ai.antigem.ui.ads.OpenagentTextSponsoredStrip
import ai.antigem.ui.ads.OpenagentWorkingLoopIndicator
import kotlinx.coroutines.launch

/**
 * Clean Accounts & Custom API Key hub showing only the 6 primary agents
 * (Antigravity, OpenCode, OpenAI Codex, Claude Code, Cursor, DeepSeek Harness).
 * Built-in free quotas and multi-provider routing stay completely automatic in the background.
 */
@Composable
fun UnifiedAccountsHubDialog(
    onDismiss: () -> Unit,
    onNavigateToBrowser: () -> Unit,
    @Suppress("UNUSED_PARAMETER") onNavigateToTerminal: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val vaultRev by OpenagentKeyVault.revision.collectAsState()
    var keyEditor by remember { mutableStateOf<Pair<String, String>?>(null) }
    var refreshingFree by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        OpenagentFreeCliCatalog.refreshKiloFreeModels()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text("Accounts & API Keys", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                Text(
                    "${OpenagentFreeCliCatalog.DISPLAY_VERSION} · ${OpenagentFreeCliCatalog.COMPANY_NAME}",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        text = {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 450.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item(key = "working_loop") {
                    OpenagentWorkingLoopIndicator(
                        active = true,
                        statusText = "Openagent Accounts Ready"
                    )
                }

                item(key = "sign_in_all") {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                "Sign In & Custom API Keys",
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp
                            )
                            Text(
                                "Sign in with your official company account to activate free quota models automatically, or add a custom API key stored in Android Keystore.",
                                fontSize = 11.5.sp,
                                lineHeight = 16.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Button(
                                onClick = {
                                    onDismiss()
                                    OpenagentFreeCliCatalog.openAllQuotaSignInsForCascadeClis(context, onNavigateToBrowser)
                                },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Icon(Icons.Outlined.OpenInBrowser, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Sign In All Accounts (Browser)", fontSize = 12.sp)
                            }
                        }
                    }
                }

                item(key = "all_agents_header") {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            "Coding Agents",
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = {
                                if (!refreshingFree) {
                                    refreshingFree = true
                                    scope.launch {
                                        OpenagentFreeCliCatalog.refreshKiloFreeModels()
                                        OpenagentFreeQuotaRouter.syncQuotaConfigs(context)
                                        refreshingFree = false
                                        Toast.makeText(context, "Models refreshed", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            }
                        ) {
                            Icon(Icons.Outlined.Refresh, contentDescription = "Refresh models")
                        }
                    }
                }

                items(OpenagentFreeCliCatalog.PRIMARY_CLIS, key = { "cli_${it.id}" }) { spec ->
                    val hasKey = remember(vaultRev, spec.envKeyName) { OpenagentKeyVault.hasKey(context, spec.envKeyName) }
                    val hasCookie = remember(spec.loginUrl) { OpenagentFreeCliCatalog.hasCookieSession(spec.loginUrl) }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(spec.displayName, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
                                    Text(
                                        spec.freeTierMode,
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                StatusPill(
                                    text = if (hasKey) "Custom Key" else if (hasCookie) "Signed In" else if (spec.supportsExtraQuotas) "Free + Login" else "Official",
                                    highlighted = hasKey || hasCookie || spec.supportsExtraQuotas
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Button(
                                    onClick = {
                                        onDismiss()
                                        OpenagentFreeCliCatalog.signInCliAndCascadeQuotas(context, spec.id, onNavigateToBrowser)
                                    },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Icon(Icons.Outlined.OpenInBrowser, null, Modifier.size(14.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Sign In", fontSize = 11.5.sp, maxLines = 1)
                                }
                                OutlinedButton(
                                    onClick = { keyEditor = spec.displayName to spec.envKeyName },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Icon(Icons.Outlined.Key, null, Modifier.size(14.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(if (hasKey) "Edit API Key" else "API Key", fontSize = 11.5.sp, maxLines = 1)
                                }
                            }
                        }
                    }
                }

                item(key = "ad_strip") {
                    OpenagentTextSponsoredStrip()
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                OpenagentFreeCliCatalog.openUrlInAppBrowser(context, OpenagentFreeCliCatalog.WEBSITE_URL, onNavigateToBrowser)
                onDismiss()
            }) { Text("Open Website") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )

    keyEditor?.let { (label, envKeyName) ->
        var keyDraft by remember(envKeyName) { mutableStateOf(OpenagentKeyVault.getKey(context, envKeyName).orEmpty()) }
        AlertDialog(
            onDismissRequest = { keyEditor = null },
            title = { Text("$label API Key", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Stored on-device in AES-256 Android Keystore ($envKeyName). Leave blank to use account login & built-in quota.",
                        fontSize = 12.sp
                    )
                    OutlinedTextField(
                        value = keyDraft,
                        onValueChange = { keyDraft = it },
                        label = { Text(envKeyName) },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    OpenagentKeyVault.setKey(context, envKeyName, keyDraft)
                    OpenagentFreeQuotaRouter.syncQuotaConfigs(context)
                    Toast.makeText(context, "$envKeyName saved", Toast.LENGTH_SHORT).show()
                    keyEditor = null
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { keyEditor = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun StatusPill(text: String, highlighted: Boolean) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (highlighted) Color(0xFF7C3AED).copy(alpha = 0.16f)
        else MaterialTheme.colorScheme.surfaceVariant
    ) {
        Text(
            text = text,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (highlighted) Color(0xFFA855F7) else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}
