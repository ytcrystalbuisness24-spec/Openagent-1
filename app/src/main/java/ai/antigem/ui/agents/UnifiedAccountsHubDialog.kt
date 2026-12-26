package ai.antigem.ui.agents

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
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
import ai.antigem.ui.ads.OpenagentWorkingLoopIndicator
import kotlinx.coroutines.launch

/**
 * Unified Account & Separate Quota Hub:
 * - Antigravity & OpenCode: Official company login + user's Settings custom API key ONLY.
 * - Codex, Claude Code, Cursor CLI & DeepSeek Harness: Official CLI install & company login
 *   + individually attached Kilo Code, Freebuff, Omnirush & Hermes quotas that auto-link & sign in
 *   together when logging into any of those 4 CLIs.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun UnifiedAccountsHubDialog(
    onDismiss: () -> Unit,
    onNavigateToBrowser: () -> Unit,
    onNavigateToTerminal: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val vaultRev by OpenagentKeyVault.revision.collectAsState()
    val routerRev by OpenagentFreeQuotaRouter.revision.collectAsState()
    val pool by OpenagentFreeCliCatalog.allCascadeFreeModels.collectAsState()
    var keyEditor by remember { mutableStateOf<Pair<String, String>?>(null) }
    var refreshingFree by remember { mutableStateOf(false) }
    var claudeRouteFree by remember(routerRev) {
        mutableStateOf(OpenagentFreeQuotaRouter.isClaudeFreeRoutingEnabled(context))
    }

    LaunchedEffect(Unit) {
        OpenagentFreeCliCatalog.refreshKiloFreeModels()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text("Accounts & CLI Quotas", fontWeight = FontWeight.Bold, fontSize = 17.sp)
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
                        statusText = "Openagent Quotas Live · Auto-Syncing 4 Providers"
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
                                "Auto-Cascade Sign-In (Codex · Claude · Cursor · DeepSeek)",
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp
                            )
                            Text(
                                "Signing in automatically links Kilo Code, Freebuff, Omnirush & Hermes quotas into that CLI. Antigravity & OpenCode remain strictly on their own official account + custom API key.",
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
                                Text("Sign In All 4 CLIs + Quotas (Browser)", fontSize = 12.sp)
                            }
                            OutlinedButton(
                                onClick = {
                                    if (!LocalEnvironmentManager.isTermuxInstalled(context)) {
                                        Toast.makeText(context, "Complete In-App Linux setup first to install Termux CLIs.", Toast.LENGTH_LONG).show()
                                    } else {
                                        onDismiss()
                                        onNavigateToTerminal()
                                        LocalTerminalManager.createQuotaProvidersSetupSession(context)
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Icon(Icons.Outlined.Terminal, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Install / Auth Termux CLIs (Kilo · Freebuff · Omnirush · Hermes)", fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }

                item(key = "quota_providers_header") {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.weight(1f)) {
                            Text("4 Connected Free Quota Providers", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                            Text("${pool.size} live models ready for Codex, Claude, Cursor & DeepSeek", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(
                            onClick = {
                                if (!refreshingFree) {
                                    refreshingFree = true
                                    scope.launch {
                                        val updated = OpenagentFreeCliCatalog.refreshKiloFreeModels()
                                        OpenagentFreeQuotaRouter.syncQuotaConfigs(context)
                                        refreshingFree = false
                                        Toast.makeText(context, "Synced ${updated.size} models", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            }
                        ) {
                            Icon(Icons.Outlined.Refresh, contentDescription = "Refresh free models")
                        }
                    }
                }

                items(OpenagentFreeCliCatalog.QuotaProviderId.entries, key = { "qp_${it.id}" }) { qp ->
                    val hasKey = remember(vaultRev, qp.envKeyName) { OpenagentKeyVault.hasKey(context, qp.envKeyName) }
                    val hasCookie = remember(qp.loginUrl) { OpenagentFreeCliCatalog.hasCookieSession(qp.loginUrl) }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(qp.displayName, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                    Text(qp.description, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                StatusPill(
                                    text = if (hasKey) "Key Active" else if (hasCookie) "Signed In" else "Free Ready",
                                    highlighted = hasKey || hasCookie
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
                                    Text("Sign Up / Login", fontSize = 11.sp, maxLines = 1)
                                }
                                OutlinedButton(
                                    onClick = { keyEditor = qp.displayName to qp.envKeyName },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Icon(Icons.Outlined.Key, null, Modifier.size(14.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(if (hasKey) "Key Saved" else "Token/Key", fontSize = 11.sp, maxLines = 1)
                                }
                            }
                        }
                    }
                }

                item(key = "official_only_header") {
                    Text(
                        "Official Account + Custom Key Only (No Extra Free Quotas)",
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.5.sp,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }

                items(OpenagentFreeCliCatalog.OFFICIAL_ONLY_CLIS, key = { "off_${it.id}" }) { spec ->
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
                                    Text(spec.freeTierMode, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                StatusPill(
                                    text = if (hasKey) "Custom Key" else if (hasCookie) "Official Active" else "Official Quota",
                                    highlighted = hasKey || hasCookie
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                OutlinedButton(
                                    onClick = {
                                        onDismiss()
                                        OpenagentFreeCliCatalog.signInCliAndCascadeQuotas(context, spec.id, onNavigateToBrowser)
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
                                    Text(if (hasKey) "Key Saved" else "Custom Key", fontSize = 11.5.sp, maxLines = 1)
                                }
                            }
                        }
                    }
                }

                item(key = "cascade_cli_header") {
                    Text(
                        "CLIs with Auto-Linked Kilo · Freebuff · Omnirush · Hermes",
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.5.sp,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }

                items(OpenagentFreeCliCatalog.QUOTA_CASCADE_CLIS, key = { "cas_${it.id}" }) { spec ->
                    val hasKey = remember(vaultRev, spec.envKeyName) { OpenagentKeyVault.hasKey(context, spec.envKeyName) }
                    val hasCookie = remember(spec.loginUrl) { OpenagentFreeCliCatalog.hasCookieSession(spec.loginUrl) }
                    val attached = remember(routerRev, spec.id) {
                        OpenagentFreeQuotaRouter.getAttachedQuotasForCli(context, spec.id)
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
                                StatusPill(
                                    text = "${attached.size}/4 Quotas",
                                    highlighted = attached.isNotEmpty() || hasKey || hasCookie
                                )
                            }
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                OpenagentFreeCliCatalog.QuotaProviderId.entries.forEach { q ->
                                    val on = q.id in attached
                                    FilterChip(
                                        selected = on,
                                        onClick = {
                                            OpenagentFreeQuotaRouter.setQuotaAttachedForCli(context, spec.id, q.id, !on)
                                        },
                                        label = { Text(q.displayName, fontSize = 10.5.sp) }
                                    )
                                }
                            }
                            if (spec.id == "claude") {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        "Route Claude Code via linked gateway when no Anthropic key",
                                        fontSize = 11.sp,
                                        modifier = Modifier.weight(1f),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Switch(
                                        checked = claudeRouteFree,
                                        onCheckedChange = {
                                            claudeRouteFree = it
                                            OpenagentFreeQuotaRouter.setClaudeFreeRoutingEnabled(context, it)
                                        }
                                    )
                                }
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
                                    Text("Login + 4 Quotas", fontSize = 11.sp, maxLines = 1)
                                }
                                OutlinedButton(
                                    onClick = { keyEditor = spec.displayName to spec.envKeyName },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Icon(Icons.Outlined.Key, null, Modifier.size(14.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(if (hasKey) "Key Saved" else "API Key", fontSize = 11.sp, maxLines = 1)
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
                        "Stored on-device in AES-256 Android Keystore ($envKeyName). Leave blank to use browser login & connected quotas.",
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
