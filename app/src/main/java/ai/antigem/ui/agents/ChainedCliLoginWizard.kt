package ai.antigem.ui.agents

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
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

/**
 * One-time 4-Step Sequential Login Wizard for Codex, Claude Code, and DeepSeek Harness:
 * 1. Official Company Account -> 2. OpenCode Zen -> 3. Kilo Code -> 4. Hermes Agent.
 *
 * Captures any user-supplied API keys into encrypted Android Keystore ([OpenagentKeyVault]),
 * writes CLI config files once, supports skipping any step, and marks completion so users
 * are never prompted again unless they explicitly log out in Settings.
 */
@Composable
fun ChainedCliLoginWizard(
    cliId: String,
    onDismiss: () -> Unit,
    onNavigateToBrowser: () -> Unit,
    onNavigateToTerminal: () -> Unit
) {
    val context = LocalContext.current
    val steps = remember(cliId) { OpenagentFreeCliCatalog.chainedStepsForCli(cliId) }
    if (steps.isEmpty()) {
        LaunchedEffect(cliId) { onDismiss() }
        return
    }
    var stepIndex by rememberSaveable(cliId) { mutableIntStateOf(0) }
    val step = steps[stepIndex.coerceIn(0, steps.lastIndex)]
    var keyDraft by remember(step.envKeyName) {
        mutableStateOf(OpenagentKeyVault.getKey(context, step.envKeyName).orEmpty())
    }
    val termuxInstalled = remember { LocalEnvironmentManager.isTermuxInstalled(context) }

    fun persistCurrentStep() {
        if (keyDraft.isNotBlank()) {
            OpenagentKeyVault.setKey(context, step.envKeyName, keyDraft)
        }
        OpenagentFreeQuotaRouter.attachKiloToCli(context, cliId)
        OpenagentFreeQuotaRouter.syncQuotaConfigs(context)
    }

    fun advanceOrFinish() {
        persistCurrentStep()
        if (stepIndex < steps.lastIndex) {
            stepIndex++
        } else {
            OpenagentFreeQuotaRouter.markWizardCompleted(context, cliId)
            Toast.makeText(context, "$cliId setup saved cleanly to Keystore", Toast.LENGTH_SHORT).show()
            onDismiss()
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text("${step.stepNumber} / ${steps.size} · Chained Login", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { (stepIndex + 1).toFloat() / steps.size.toFloat() },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                Text(step.title, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Text(step.subtitle, fontSize = 12.sp, lineHeight = 17.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(8.dp),
                        onClick = {
                            OpenagentFreeCliCatalog.openUrlInAppBrowser(
                                context,
                                step.loginUrl,
                                onNavigateToBrowser
                            )
                        }
                    ) {
                        Icon(Icons.Outlined.OpenInBrowser, null, Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Official Login", fontSize = 11.5.sp)
                    }
                    OutlinedButton(
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(8.dp),
                        onClick = {
                            if (!termuxInstalled) {
                                Toast.makeText(context, "Finish In-App Linux setup first.", Toast.LENGTH_LONG).show()
                            } else {
                                onNavigateToTerminal()
                                LocalTerminalManager.createPrimaryCliSession(context, step.terminalLaunchId)
                            }
                        }
                    ) {
                        Icon(Icons.Outlined.Terminal, null, Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Run in PTY", fontSize = 11.5.sp)
                    }
                }

                OutlinedTextField(
                    value = keyDraft,
                    onValueChange = { keyDraft = it },
                    label = { Text("Optional ${step.envKeyName} (Keystore AES-256)") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                val saved = OpenagentKeyVault.hasKey(context, step.envKeyName)
                if (saved) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Outlined.CheckCircle, null, Modifier.size(15.dp), tint = Color(0xFF10B981))
                        Text("Credential already stored in Android Keystore", fontSize = 11.5.sp, color = Color(0xFF10B981))
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { advanceOrFinish() }) {
                Text(if (stepIndex < steps.lastIndex) "Save & Next Step" else "Complete Setup")
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = {
                    if (stepIndex < steps.lastIndex) {
                        stepIndex++
                    } else {
                        OpenagentFreeQuotaRouter.markWizardCompleted(context, cliId)
                        onDismiss()
                    }
                }) { Text("Skip") }
                TextButton(onClick = onDismiss) { Text("Close") }
            }
        }
    )
}
