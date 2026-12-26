package ai.antigem.ui.settings

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Logout
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.antigem.data.local.LocalEnvironmentManager
import ai.antigem.data.local.LocalTerminalManager
import ai.antigem.data.local.OpenagentFreeCliCatalog
import ai.antigem.data.local.OpenagentFreeQuotaRouter
import ai.antigem.data.local.OpenagentKeyVault
import ai.antigem.i18n.L
import ai.antigem.ui.settings.connections.ConnectionCard
import ai.antigem.ui.settings.connections.ConnectionColumn
import ai.antigem.ui.settings.search.SearchableSetting

/**
 * Settings -> Optional Free Ad-Supported Agents:
 * 1-Click official install & login cards for Freebuff CLI (`npm install -g freebuff` -> `freebuff`)
 * and OmniRush CLI (`npm install -g omnirush@latest` -> `omnirush login`) inside embedded Termux PTY.
 */
@Composable
fun OptionalIntegrationsScreen(
    onOpenTerminal: () -> Unit,
    onOpenBrowser: (String) -> Unit
) {
    val context = LocalContext.current
    val vaultRev by OpenagentKeyVault.revision.collectAsState()
    val termuxInstalled = remember { LocalEnvironmentManager.isTermuxInstalled(context) }
    var keyEditor by remember { mutableStateOf<Pair<String, String>?>(null) }

    ConnectionColumn {
        SearchableSetting(SettingsSection.OPTIONAL_INTEGRATIONS, L.optionalIntegrations.title) {
            ConnectionCard {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Outlined.Extension, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(26.dp))
                    Column(Modifier.weight(1f)) {
                        Text(L.optionalIntegrations.title, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                        Text(L.optionalIntegrations.subtitle, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        OpenagentFreeCliCatalog.OPTIONAL_SETTINGS_CLIS.forEach { spec ->
            val installed = termuxInstalled && OpenagentFreeCliCatalog.isBinaryInstalledInTermux(context, spec.commandName)
            val hasKey = remember(vaultRev, spec.envKeyName) { OpenagentKeyVault.hasKey(context, spec.envKeyName) }
            ConnectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(spec.displayName, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                        Text(spec.freeTierMode, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            buildString {
                                append(if (installed) L.optionalIntegrations.statusInstalled else L.optionalIntegrations.statusNotInstalled)
                                append(" · ")
                                append(if (hasKey) "Token Saved" else "Official CLI Auth")
                            },
                            fontSize = 11.5.sp,
                            color = if (installed) Color(0xFF10B981) else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Text(spec.installHint, fontSize = 11.5.sp, color = MaterialTheme.colorScheme.primary)
                Button(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        if (!termuxInstalled) {
                            Toast.makeText(context, "Finish In-App Linux setup first.", Toast.LENGTH_LONG).show()
                        } else {
                            onOpenTerminal()
                            LocalTerminalManager.createPrimaryCliSession(context, spec.id)
                        }
                    }
                ) {
                    Icon(Icons.Outlined.Terminal, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(L.optionalIntegrations.installLaunch)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        modifier = Modifier.weight(1f),
                        onClick = { onOpenBrowser(spec.loginUrl) }
                    ) {
                        Icon(Icons.Outlined.OpenInBrowser, null, Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(L.optionalIntegrations.openRepo, fontSize = 11.5.sp)
                    }
                    OutlinedButton(
                        modifier = Modifier.weight(1f),
                        onClick = { keyEditor = spec.displayName to spec.envKeyName }
                    ) {
                        Icon(Icons.Outlined.Key, null, Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (hasKey) "Token" else "API Token", fontSize = 11.5.sp)
                    }
                    if (hasKey) {
                        OutlinedButton(
                            onClick = {
                                OpenagentFreeQuotaRouter.logoutCli(context, spec.id)
                                Toast.makeText(context, "Logged out ${spec.displayName}", Toast.LENGTH_SHORT).show()
                            }
                        ) {
                            Icon(Icons.Outlined.Logout, null, Modifier.size(15.dp))
                        }
                    }
                }
            }
        }
    }

    keyEditor?.let { (label, envName) ->
        var draft by remember(envName) { mutableStateOf(OpenagentKeyVault.getKey(context, envName).orEmpty()) }
        AlertDialog(
            onDismissRequest = { keyEditor = null },
            title = { Text("$label Credential") },
            text = {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    label = { Text(envName) },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    OpenagentKeyVault.setKey(context, envName, draft)
                    OpenagentFreeQuotaRouter.syncQuotaConfigs(context)
                    Toast.makeText(context, "$envName updated", Toast.LENGTH_SHORT).show()
                    keyEditor = null
                }) { Text(L.common.save) }
            },
            dismissButton = {
                TextButton(onClick = { keyEditor = null }) { Text(L.common.cancel) }
            }
        )
    }
}
