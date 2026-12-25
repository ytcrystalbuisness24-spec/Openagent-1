package ai.antigem.ui.agents

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import ai.antigem.data.local.OpenagentKeyVault
import ai.antigem.ui.ads.OpenagentTextSponsoredStrip
import kotlinx.coroutines.launch

/**
 * One-Stop Unified Account Sign-In & Official CLI Hub:
 * - Opens any official provider inside Openagent's cookie-persistent In-App Browser
 * - "Sign In to All Accounts" launches provider tabs cleanly inside the same browser session
 * - Supports Official Free Tier + Optional BYOK (Android Keystore AES-256)
 * - Launches Cursor CLI, Kilo Code (@kilocode/cli), and Freebuff inside the in-app Termux Linux PTY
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
    val freeModels by OpenagentFreeCliCatalog.kiloFreeModels.collectAsState()
    var keyEditorProvider by remember { mutableStateOf<OpenagentFreeCliCatalog.CliProviderSpec?>(null) }
    var refreshingFree by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text("Sign In to All Accounts · CLIs", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                Text(
                    "Official free quotas & optional BYOK via In-App Browser + Termux Linux",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        text = {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 430.dp),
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
                                "Unified In-App Browser Sessions",
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.5.sp
                            )
                            Text(
                                "Sign in once using Openagent's shared cookie browser. Official free tiers stay active across Google, Cursor, Claude, ChatGPT, DeepSeek, Kilo Code, Freebuff & GitHub.",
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

                item(key = "kilo_free_pool") {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text("Kilo Code & Freebuff Live Models", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                    Text("${freeModels.size} verified free models", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                IconButton(
                                    onClick = {
                                        if (!refreshingFree) {
                                            refreshingFree = true
                                            scope.launch {
                                                val updated = OpenagentFreeCliCatalog.refreshKiloFreeModels()
                                                refreshingFree = false
                                                Toast.makeText(context, "Synced ${updated.size} free models", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    }
                                ) {
                                    Icon(Icons.Outlined.Refresh, contentDescription = "Refresh free models")
                                }
                            }
                            freeModels.take(4).forEach { m ->
                                Text("• ${m.name} (${m.id})", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }

                items(OpenagentFreeCliCatalog.PROVIDERS, key = { it.id }) { spec ->
                    val hasKey = remember(vaultRev, spec.envKeyName) { OpenagentKeyVault.hasKey(context, spec.envKeyName) }
                    val hasCookie = remember(spec.loginUrl) { OpenagentFreeCliCatalog.hasCookieSession(spec.loginUrl) }
                    val badge = when {
                        hasKey -> "BYOK Active"
                        hasCookie -> "Session Active"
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
                                    Text(spec.freeTierMode, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (hasKey || hasCookie) Color(0xFF10B981).copy(alpha = 0.16f)
                                    else MaterialTheme.colorScheme.surfaceVariant
                                ) {
                                    Text(
                                        badge,
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (hasKey || hasCookie) Color(0xFF10B981) else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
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
                                    Text("Login", fontSize = 11.5.sp, maxLines = 1)
                                }
                                OutlinedButton(
                                    onClick = { keyEditorProvider = spec },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Icon(Icons.Outlined.Key, null, Modifier.size(14.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(if (hasKey) "Key Saved" else "API Key", fontSize = 11.5.sp, maxLines = 1)
                                }
                                if (spec.id in setOf("cursor", "kilo", "freebuff")) {
                                    Button(
                                        onClick = {
                                            if (!LocalEnvironmentManager.isTermuxInstalled(context)) {
                                                Toast.makeText(context, "Complete In-App Linux setup first to launch ${spec.commandName}", Toast.LENGTH_LONG).show()
                                            } else {
                                                onDismiss()
                                                onNavigateToTerminal()
                                                when (spec.id) {
                                                    "cursor" -> LocalTerminalManager.createCursorCliSession(context)
                                                    "kilo" -> LocalTerminalManager.createKiloCliSession(context)
                                                    "freebuff" -> LocalTerminalManager.createFreebuffCliSession(context)
                                                }
                                            }
                                        },
                                        modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(8.dp)
                                    ) {
                                        Icon(Icons.Outlined.Terminal, null, Modifier.size(14.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Run", fontSize = 11.5.sp, maxLines = 1)
                                    }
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

    keyEditorProvider?.let { spec ->
        var keyDraft by remember(spec.envKeyName) { mutableStateOf(OpenagentKeyVault.getKey(context, spec.envKeyName).orEmpty()) }
        AlertDialog(
            onDismissRequest = { keyEditorProvider = null },
            title = { Text("${spec.displayName} API Key", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Stored on-device in AES-256 Android Keystore (${spec.envKeyName}). Leave blank to use official Free Tier login.", fontSize = 12.sp)
                    OutlinedTextField(
                        value = keyDraft,
                        onValueChange = { keyDraft = it },
                        label = { Text(spec.envKeyName) },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    OpenagentKeyVault.setKey(context, spec.envKeyName, keyDraft)
                    Toast.makeText(context, "${spec.envKeyName} updated", Toast.LENGTH_SHORT).show()
                    keyEditorProvider = null
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { keyEditorProvider = null }) { Text("Cancel") }
            }
        )
    }
}
