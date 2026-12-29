package ai.antigem.ui.settings

import ai.antigem.data.auth.FirebaseAccountManager
import ai.antigem.data.local.LocalEnvironmentManager
import ai.antigem.data.local.OpenagentCustomProviders
import ai.antigem.data.local.OpenagentFreeCliCatalog
import ai.antigem.data.local.OpenagentKeyVault
import ai.antigem.i18n.L
import ai.antigem.ui.settings.connections.ConnectionCard
import ai.antigem.ui.settings.connections.ConnectionColumn
import ai.antigem.ui.settings.search.SearchableSetting
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/**
 * Guest-only workspace & CLI account status screen (`ai.openagt`):
 * - Local Guest Mode active (zero Google/Email login required)
 * - Genuine CLI binary & Android Keystore BYOK status for the 5 core CLIs
 * - Clear Local Keys & Data control
 */
@Composable
fun AccountScreen(onOpenBrowser: (String) -> Unit = {}) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val vaultRev by OpenagentKeyVault.revision.collectAsState()

    var statusMessage by remember { mutableStateOf<String?>(null) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    val termuxInstalled = remember { LocalEnvironmentManager.isTermuxInstalled(context) }

    ConnectionColumn {
        SearchableSetting(SettingsSection.ACCOUNT, L.account.title) {
            ConnectionCard {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Outlined.AccountCircle, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
                    Column(Modifier.weight(1f)) {
                        Text(L.account.title, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                        Text(
                            "Local Guest Workspace — sign in to CLI providers or add optional API keys directly",
                            fontSize = 11.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(L.account.guestActive, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
                        Text(
                            "Credentials and custom provider endpoints stay encrypted on this device via Android Keystore AES-256-GCM.",
                            fontSize = 11.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (!statusMessage.isNullOrBlank()) {
                    Text(statusMessage!!, fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
                }
            }
        }

        SearchableSetting(SettingsSection.ACCOUNT, L.account.cliStatusTitle) {
            ConnectionCard {
                Text(L.account.cliStatusTitle, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                Text(
                    "Compatible third-party AI workspace & BYOK status on this device (connect your own official CLI accounts, custom API keys, Connect to PC, or Remote SSH):",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(4.dp))
                OpenagentFreeCliCatalog.PRIMARY_CLIS.forEach { spec ->
                    val installed = termuxInstalled && OpenagentFreeCliCatalog.isBinaryInstalledInTermux(context, spec.commandName)
                    val hasKey = remember(vaultRev, spec.envKeyName) { OpenagentKeyVault.hasKey(context, spec.envKeyName) }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            if (installed || hasKey) Icons.Outlined.CheckCircle else Icons.Outlined.Key,
                            null,
                            modifier = Modifier.size(16.dp),
                            tint = if (installed || hasKey) Color(0xFF10B981) else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text("${spec.displayName} (${spec.commandName})", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            Text(
                                buildString {
                                    append(if (installed) "CLI Ready" else "Remote / BYOK Ready")
                                    append(" · ")
                                    append(if (hasKey) "Keystore Saved" else "Official OAuth / BYOK")
                                },
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        TextButton(onClick = { onOpenBrowser(spec.loginUrl) }) {
                            Text("Account", fontSize = 11.5.sp)
                        }
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 6.dp))
                OutlinedButton(
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    onClick = { showDeleteConfirm = true }
                ) {
                    Icon(Icons.Outlined.DeleteOutline, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Delete Account & Local Data", fontSize = 12.5.sp)
                }
                Text(
                    "Openagent is an independent client by Hypron Technologies. All AI services are accessed via users' own official accounts, custom API keys (BYOK stored in Android Keystore), Connect to PC, or Remote SSH.",
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TextButton(onClick = { onOpenBrowser(OpenagentFreeCliCatalog.PRIVACY_URL) }) {
                        Text("Privacy Policy", fontSize = 11.5.sp)
                    }
                    TextButton(onClick = { onOpenBrowser(OpenagentFreeCliCatalog.TERMS_URL) }) {
                        Text("Terms of Service", fontSize = 11.5.sp)
                    }
                }
            }
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text(L.account.deleteAccountTitle) },
            text = { Text(L.account.deleteAccountMessage) },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    onClick = {
                        showDeleteConfirm = false
                        scope.launch {
                            OpenagentKeyVault.clearAll(context.applicationContext)
                            OpenagentCustomProviders.clearAll(context.applicationContext)
                            FirebaseAccountManager.continueAsGuest()
                            statusMessage = L.account.deleted
                            Toast.makeText(context, L.account.deleted, Toast.LENGTH_LONG).show()
                        }
                    }
                ) { Text(L.account.confirmDelete) }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text(L.account.cancel) }
            }
        )
    }
}
