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
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import ai.antigem.data.local.LocalEnvironmentManager
import ai.antigem.data.local.LocalTerminalManager
import ai.antigem.data.local.OpenagentFreeCliCatalog
import ai.antigem.data.local.OpenagentFreeQuotaRouter
import ai.antigem.data.local.OpenagentKeyVault
import ai.antigem.ui.ads.OpenagentTextSponsoredStrip
import kotlinx.coroutines.launch

/**
 * Unified Account Sign-In & Connected Free Quota Hub:
 * - Connects Kilo Gateway (`api.kilo.ai/api/gateway`) & Freebuff (`freebuff.com`) cleanly underneath
 *   to auto-wire all 6 Primary Coding CLIs (`Antigravity`, `OpenAI Codex`, `Claude Code`, `OpenCode`,
 *   `Cursor CLI`, `DeepSeek Harness`) without showing Kilo/Freebuff as separate picker clutter.
 * - One-tap `"Sign In to All Accounts (In-App Browser)"` in shared CookieManager WebView.
 * - Runs Freebuff CLI/accounting strictly inside the embedded Termux Linux PTY engine.
 */
@Composable
fun UnifiedAccountsHubDialog(
    onDismiss: () -> Unit,
    onNavigateToBrowser: () -> Unit,
    onNavigateToTerminal: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val vaultRev by OpenagentKeyVault.revision.collectAsState()
    val freeModels by OpenagentFreeCliCatalog.mergedFreeModels.collectAsState()
    var keyEditor by remember { mutableStateOf<Pair<String, String>?>(null) }
    var refreshingFree by remember { mutableStateOf(false) }
    var claudeRouteFree by remember { mutableStateOf(OpenagentFreeQuotaRouter.isClaudeFreeRoutingEnabled(context)) }
    var syncedAt by remember { mutableStateOf(OpenagentFreeQuotaRouter.lastSyncMs(context)) }

    LaunchedEffect(Unit) {
        OpenagentFreeCliCatalog.refreshKiloFreeModels()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text("Free Quotas & Account Hub", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                Text(
                    "Connect official accounts & free gateways across all 6 CLIs",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        text = {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 440.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item(key = "sign_in_all") {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                "One-Tap Unified Sign-In",
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.5.sp
                            )
                            Text(
                                "Sign in once using Openagent's shared In-App Browser to combine official quotas with Kilo Gateway & Freebuff across Codex, Claude, OpenCode, DeepSeek, Cursor & Antigravity.",
                                fontSize = 11.5.sp,
                                lineHeight = 16.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Button(
                                onClick = {
                                    onDismiss()
                                    OpenagentFreeCliCatalog.openAllSignInTabsInBrowser(context, onNavigateToBrowser)
                                },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Icon(Icons.Outlined.OpenInBrowser, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Sign In to All Accounts (In-App Browser)", fontSize = 12.5.sp)
                            }
                        }
                    }
                }

                item(key = "cross_cli_sync") {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text("Connected Free Quotas → All 6 CLIs", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                    Text(
                                        "Codex config.toml · Claude settings.json · OpenCode/DSH env (${freeModels.size} live models)",
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        if (!refreshingFree) {
                                            refreshingFree = true
                                            scope.launch {
                                                val updated = OpenagentFreeCliCatalog.refreshKiloFreeModels()
                                                OpenagentFreeQuotaRouter.syncAllPrimaryClis(context)
                                                syncedAt = OpenagentFreeQuotaRouter.lastSyncMs(context)
                                                refreshingFree = false
                                                Toast.makeText(context, "Synced ${updated.size} free models across 6 CLIs", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    }
                                ) {
                                    Icon(Icons.Outlined.Refresh, contentDescription = "Refresh free models")
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "Route Claude Code via free gateway when no Anthropic key is set",
                                    fontSize = 11.sp,
                                    modifier = Modifier.weight(1f),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Switch(
                                    checked = claudeRouteFree,
                                    onCheckedChange = {
                                        claudeRouteFree = it
                                        OpenagentFreeQuotaRouter.setClaudeFreeRoutingEnabled(context, it)
                                        syncedAt = OpenagentFreeQuotaRouter.lastSyncMs(context)
                                    }
                                )
                            }
                            OutlinedButton(
                                onClick = {
                                    val ok = OpenagentFreeQuotaRouter.syncAllPrimaryClis(context)
                                    syncedAt = OpenagentFreeQuotaRouter.lastSyncMs(context)
                                    Toast.makeText(
                                        context,
                                        if (ok) "Auto-configured ~/.codex/config.toml & ~/.claude/settings.json" else "Termux workspace setup needed",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Icon(Icons.Outlined.Sync, null, Modifier.size(15.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    if (syncedAt > 0L) "Re-Sync All 6 CLIs Config" else "Sync Quotas to All 6 CLIs",
                                    fontSize = 12.sp
                                )
                            }
                        }
                    }
                }

                items(OpenagentFreeCliCatalog.FREE_QUOTA_PROVIDERS, key = { "q_${it.id}" }) { qp ->
                    val hasKey = remember(vaultRev, qp.envKeyName) { OpenagentKeyVault.hasKey(context, qp.envKeyName) }
                    val hasCookie = remember(qp.loginUrl) { OpenagentFreeCliCatalog.hasCookieSession(qp.loginUrl) }
                    val active = hasKey || hasCookie
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(qp.displayName, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                    Text(qp.description, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                StatusPill(
                                    text = if (hasKey) "Key Active" else if (hasCookie) "Connected" else "Setup",
                                    highlighted = active
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                OutlinedButton(
                                    onClick = {
                                        onDismiss()
                                        OpenagentFreeCliCatalog.openUrlInAppBrowser(context, qp.loginUrl, onNavigateToBrowser)
                                    },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Icon(Icons.Outlined.OpenInBrowser, null, Modifier.size(14.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Login", fontSize = 11.5.sp, maxLines = 1)
                                }
                                OutlinedButton(
                                    onClick = { keyEditor = qp.displayName to qp.envKeyName },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Icon(Icons.Outlined.Key, null, Modifier.size(14.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(if (hasKey) "Key Saved" else "Token/Key", fontSize = 11.5.sp, maxLines = 1)
                                }
                                if (qp.id == "freebuff") {
                                    Button(
                                        onClick = {
                                            if (!LocalEnvironmentManager.isTermuxInstalled(context)) {
                                                Toast.makeText(context, "Complete In-App Linux setup first to run Freebuff PTY", Toast.LENGTH_LONG).show()
                                            } else {
                                                onDismiss()
                                                onNavigateToTerminal()
                                                LocalTerminalManager.createFreebuffCliSession(context)
                                            }
                                        },
                                        modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(8.dp)
                                    ) {
                                        Icon(Icons.Outlined.Terminal, null, Modifier.size(14.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("PTY", fontSize = 11.5.sp, maxLines = 1)
                                    }
                                }
                            }
                        }
                    }
                }

                items(OpenagentFreeCliCatalog.PRIMARY_CLIS, key = { "cli_${it.id}" }) { spec ->
                    val hasKey = remember(vaultRev, spec.envKeyName) { OpenagentKeyVault.hasKey(context, spec.envKeyName) }
                    val hasCookie = remember(spec.loginUrl) { OpenagentFreeCliCatalog.hasCookieSession(spec.loginUrl) }
                    val gatewayLinked = OpenagentFreeQuotaRouter.isQuotaProviderLinked(context)
                    val badge = when {
                        hasKey -> "BYOK Active"
                        hasCookie -> "Official Active"
                        gatewayLinked -> "Free Gateway"
                        else -> "Free Tier"
                    }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(spec.displayName, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
                                    Text(spec.freeTierMode, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                                StatusPill(text = badge, highlighted = hasKey || hasCookie || gatewayLinked)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                OutlinedButton(
                                    onClick = {
                                        onDismiss()
                                        OpenagentFreeCliCatalog.openUrlInAppBrowser(context, spec.loginUrl, onNavigateToBrowser)
                                    },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Icon(Icons.Outlined.OpenInBrowser, null, Modifier.size(14.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Official Login", fontSize = 11.5.sp, maxLines = 1)
                                }
                                OutlinedButton(
                                    onClick = { keyEditor = spec.displayName to spec.envKeyName },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Icon(Icons.Outlined.Key, null, Modifier.size(14.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(if (hasKey) "Key Saved" else "API Key", fontSize = 11.5.sp, maxLines = 1)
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
            title = { Text("$label Credential", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Stored on-device in AES-256 Android Keystore ($envKeyName). Automatically wired into your 6 CLIs. Leave blank to use browser login.",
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
                    OpenagentFreeQuotaRouter.syncAllPrimaryClis(context)
                    syncedAt = OpenagentFreeQuotaRouter.lastSyncMs(context)
                    Toast.makeText(context, "$envKeyName saved & synced", Toast.LENGTH_SHORT).show()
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
        color = if (highlighted) Color(0xFF10B981).copy(alpha = 0.16f)
        else MaterialTheme.colorScheme.surfaceVariant
    ) {
        Text(
            text = text,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (highlighted) Color(0xFF10B981) else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}
