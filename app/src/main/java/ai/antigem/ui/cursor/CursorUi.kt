package ai.antigem.ui.cursor

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.antigem.data.agent.cursor.CursorChatBackend
import ai.antigem.data.agent.cursor.CursorState
import ai.antigem.data.local.OpenagentFreeCliCatalog
import ai.antigem.data.local.OpenagentFreeQuotaRouter
import ai.antigem.data.local.OpenagentKeyVault
import ai.antigem.domain.model.AgentKind
import ai.antigem.i18n.L
import ai.antigem.ui.components.CursorAccent
import ai.antigem.ui.models.CleanVerticalModelRow
import ai.antigem.ui.models.ModelPickerPanel
import ai.antigem.ui.models.ModelResults
import ai.antigem.ui.models.NoModelMatches
import kotlinx.coroutines.launch

@Composable
fun isCursorChatOnScreen(): Boolean =
    ai.antigem.ui.chat.ChatViewModelHolder.peek()?.activeAgent?.collectAsState()?.value == AgentKind.CURSOR

fun cursorChatOnScreenNow(): Boolean =
    ai.antigem.ui.chat.ChatViewModelHolder.peek()?.currentConversation?.value?.agent == AgentKind.CURSOR

@Composable
fun cursorStateOnScreen(): CursorState =
    ai.antigem.ui.chat.ChatViewModelHolder.peek()?.cursorBackend?.state?.collectAsState()?.value ?: CursorState.CHECKING

@Composable
fun CursorControlsStripOnScreen() {
    val backend = ai.antigem.ui.chat.ChatViewModelHolder.peek()?.cursorBackend ?: return
    val status by backend.status.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (status?.installed != true) {
            OutlinedButton(
                onClick = { backend.installOrUpdateCli() },
                shape = RoundedCornerShape(10.dp)
            ) {
                Icon(Icons.Outlined.Download, null, Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp))
                Text("Install Cursor", fontSize = 11.sp)
            }
        } else if (status?.logged_in != true) {
            OutlinedButton(
                onClick = {
                    scope.launch {
                        val url = backend.requestOfficialLoginUrl().getOrNull()?.first
                            ?.takeIf { it.isNotBlank() } ?: "https://cursor.com/dashboard"
                        OpenagentFreeCliCatalog.signInCliAndCascadeQuotas(context, "cursor") {
                            Toast.makeText(context, "Opening Cursor sign-in...", Toast.LENGTH_SHORT).show()
                        }
                    }
                },
                shape = RoundedCornerShape(10.dp)
            ) {
                Icon(Icons.Outlined.OpenInBrowser, null, Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp))
                Text("Sign In", fontSize = 11.sp)
            }
        }
    }
}

@Composable
fun CursorModelPickerOnScreen(onDismiss: () -> Unit) {
    val backend = ai.antigem.ui.chat.ChatViewModelHolder.peek()?.cursorBackend ?: return
    CursorModelPicker(backend, onDismiss)
}

@Composable
fun CursorModelPicker(backend: CursorChatBackend, onDismiss: () -> Unit) {
    val confirmChoice = ai.antigem.ui.components.rememberChatConfirmation()
    val models by backend.availableModels.collectAsState()
    val pool by ai.antigem.data.local.OpenagentFreeCliCatalog.allCascadeFreeModels.collectAsState()
    val quotaRev by OpenagentFreeQuotaRouter.revision.collectAsState()
    val selected by backend.selectedModelId.collectAsState()
    val isRunning by backend.isCurrentChatActivelyRunning.collectAsState()
    val refreshing by backend.isRefreshingModels.collectAsState()
    val context = LocalContext.current
    val search = rememberTextFieldState()
    val query = search.text.toString()

    LaunchedEffect(Unit) {
        OpenagentFreeCliCatalog.refreshKiloFreeModels()
        backend.refreshModels()
    }

    val freeModels = remember(pool, quotaRev) {
        OpenagentFreeCliCatalog.freeModelsForCli(context, "cursor", pool)
    }
    val merged = remember(models, freeModels) {
        OpenagentFreeCliCatalog.mergeModelsForPicker(models, freeModels)
    }
    val freeIds = remember(freeModels) { freeModels.mapTo(HashSet()) { it.id } }
    val term = query.trim()
    val shown = remember(merged, term) {
        if (term.isEmpty()) merged
        else merged.filter { it.displayName.contains(term, true) || it.id.contains(term, true) }
    }
    val selectedRow = shown.indexOfFirst { it.id == selected }

    ModelPickerPanel(
        agent = AgentKind.CURSOR,
        search = search,
        detail = if (merged.isNotEmpty()) L.models.quotaGroupUi.countModels(shown.size) else null,
        refreshing = refreshing,
        onRefresh = { backend.refreshModels() }
    ) {
        ModelResults(selectedRow, query, "", null, null) {
            if (shown.isEmpty()) item { NoModelMatches() }
            items(shown, key = { it.id }) { m ->
                CleanVerticalModelRow(
                    displayName = m.displayName.ifBlank { m.id },
                    isSelected = m.id == selected,
                    accent = CursorAccent,
                    isFreeTier = m.id in freeIds,
                    onClick = {
                        if (isRunning) {
                            Toast.makeText(context, L.models.modelSelectorBottom.waitForReply, Toast.LENGTH_SHORT).show()
                        } else {
                            backend.selectModel(m.id)
                            confirmChoice()
                            onDismiss()
                        }
                    }
                )
            }
        }
    }
}

@Composable
fun CursorSetupPromptOnScreen(entry: ai.antigem.ui.agents.AgentStatusEntry?, onServerLogs: () -> Unit) {
    val state = cursorStateOnScreen()
    ai.antigem.ui.agents.AgentSetupPrompt(
        agent = AgentKind.CURSOR,
        title = when (state) {
            CursorState.CHECKING -> "Starting Cursor"
            CursorState.NOT_INSTALLED -> "Cursor is not installed"
            else -> "Cursor is unavailable"
        },
        message = entry?.detail ?: state.label,
        statusColor = entry?.color,
        actionLabel = entry?.action?.label,
        onAction = { entry?.action?.onClick?.invoke() },
        secondaryLabel = if (state == CursorState.CHECKING) null else "Server logs",
        onSecondary = onServerLogs
    )
}

@Composable
fun CursorSettingsScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val vm = ai.antigem.ui.chat.ChatViewModelHolder.peek()
    val backend = vm?.cursorBackend
    val status by (backend?.status ?: kotlinx.coroutines.flow.MutableStateFlow(null)).collectAsState()
    var keyDraft by remember { mutableStateOf(OpenagentKeyVault.getKey(context, "CURSOR_API_KEY").orEmpty()) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Cursor", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    text = when {
                        status?.installed == true && status?.logged_in == true -> "Installed & Signed In (${status?.version.orEmpty()})"
                        status?.installed == true -> "Installed (${status?.version.orEmpty()})"
                        else -> "Install Cursor or add a Custom API Key to use Cursor directly in chat."
                    },
                    fontSize = 12.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { backend?.installOrUpdateCli() },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Outlined.Download, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (status?.installed == true) "Update" else "Install", fontSize = 12.5.sp)
                    }
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                val res = backend?.requestOfficialLoginUrl()?.getOrNull()
                                val url = res?.first?.takeIf { it.isNotBlank() } ?: "https://cursor.com/dashboard"
                                OpenagentFreeCliCatalog.openUrlInAppBrowser(context, url) {
                                    OpenagentFreeCliCatalog.signInCliAndCascadeQuotas(context, "cursor") {}
                                }
                            }
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Outlined.OpenInBrowser, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Official Login", fontSize = 12.5.sp)
                    }
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Custom API Key (CURSOR_API_KEY)", fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
                OutlinedTextField(
                    value = keyDraft,
                    onValueChange = { keyDraft = it },
                    label = { Text("CURSOR_API_KEY") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = {
                        OpenagentKeyVault.setKey(context, "CURSOR_API_KEY", keyDraft)
                        OpenagentFreeQuotaRouter.syncQuotaConfigs(context)
                        backend?.syncVaultKey()
                        Toast.makeText(context, "CURSOR_API_KEY saved", Toast.LENGTH_SHORT).show()
                    },
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(Icons.Outlined.Key, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Save API Key")
                }
            }
        }
    }
}
