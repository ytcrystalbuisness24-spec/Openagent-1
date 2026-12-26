package ai.antigem.ui.codex

import ai.antigem.ui.components.AgentControlMenu
import androidx.compose.foundation.text.input.rememberTextFieldState
import ai.antigem.ui.models.ModelPickerPanel
import ai.antigem.ui.models.ModelResults
import ai.antigem.ui.models.selectedModelRow
import ai.antigem.ui.models.NoModelMatches
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.selection.selectable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.PanTool
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.antigem.data.agent.codex.CodexChatBackend
import ai.antigem.data.agent.codex.CodexPending
import ai.antigem.data.agent.codex.CodexPreferences
import ai.antigem.data.agent.codex.CodexTranscript
import ai.antigem.data.agent.opencode.a
import ai.antigem.data.agent.opencode.o
import ai.antigem.data.agent.opencode.str
import ai.antigem.domain.model.AgentKind
import ai.antigem.domain.model.ChatMessage
import ai.antigem.ui.agents.ApprovalChoice
import ai.antigem.ui.agents.ApprovalItem
import ai.antigem.ui.components.CodexAccent
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import ai.antigem.i18n.L

/**
 * Codex's approval requests as approval-panel items: allow once, allow for the rest of the session (or always allow
 * the command prefix Codex suggests), or deny with an optional note that Codex gets right away. [messages]: the chat,
 * where a file change's diff is (its request does not carry it).
 */
fun codexApprovalItems(pending: List<CodexPending>, backend: CodexChatBackend, messages: List<ChatMessage>): List<ApprovalItem> =
    pending.map { p ->
        val prm = p.params
        val tool = p.itemId?.let { id -> CodexTranscript.safeId(id) }?.let { id -> messages.asReversed().firstNotNullOfOrNull { m -> m.toolCalls.firstOrNull { it.id == id } } }
        val reason = prm.str("reason")
        val deny: (String?) -> Unit = { backend.deny(p.key, it) }
        when (p.method) {
            "item/commandExecution/requestApproval", "execCommandApproval" -> {
                val network = prm.o("networkApprovalContext")
                val command = prm.str("command")?.let { CodexTranscript.unwrapShell(it) }
                    ?: prm.a("command")?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }?.joinToString(" ")
                    ?: tool?.command.orEmpty()
                val rule = prm.a("proposedExecpolicyAmendment")?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty()
                ApprovalItem(
                    key = p.key,
                    agent = AgentKind.CODEX,
                    icon = if (network != null) Icons.Outlined.Language else Icons.Outlined.Terminal,
                    title = if (network != null) L.codex.chatUi.allowNetworkAccess else L.common.runACommand,
                    subtitle = network?.let { "${it.str("protocol").orEmpty()} ${it.str("host").orEmpty()}".trim() } ?: prm.str("cwd"),
                    preview = command.takeIf { it.isNotBlank() }?.let { "$ $it" },
                    reason = reason,
                    primary = ApprovalChoice(L.common.allow) { backend.approve(p.key) },
                    always = buildList {
                        add(ApprovalChoice(L.codex.chatUi.allowForThisSession, L.codex.chatUi.codexAsksAgainAfterARestart) { backend.approve(p.key, always = true) })
                        if (rule.isNotEmpty()) add(ApprovalChoice(L.codex.chatUi.alwaysAllowRule(rule.joinToString(" ")), L.codex.chatUi.codexSavesThisRule) { backend.approveRule(p.key) })
                    },
                    denyPlaceholder = L.codex.chatUi.tellCodexWhatToDoInstead,
                    onDeny = deny
                )
            }
            "item/fileChange/requestApproval", "applyPatchApproval" -> ApprovalItem(
                key = p.key,
                agent = AgentKind.CODEX,
                icon = Icons.Outlined.EditNote,
                title = L.codex.chatUi.changeFiles,
                subtitle = tool?.command,
                target = prm.str("grantRoot")?.let { L.codex.chatUi.writeAccessToValue(it) },
                preview = tool?.output?.takeIf { it.isNotBlank() }?.lines()?.take(80)?.joinToString("\n") { line ->
                    // the panel colors "+ " / "- " lines
                    when {
                        line.startsWith("+") && !line.startsWith("+ ") -> "+ " + line.drop(1)
                        line.startsWith("-") && !line.startsWith("- ") -> "- " + line.drop(1)
                        else -> line
                    }
                },
                reason = reason,
                primary = ApprovalChoice(L.common.allow) { backend.approve(p.key) },
                always = listOf(ApprovalChoice(L.codex.chatUi.allowEditsForThisSession, L.codex.chatUi.codexAsksAgainAfterARestart) { backend.approve(p.key, always = true) }),
                denyPlaceholder = L.codex.chatUi.tellCodexWhatToDoInstead,
                onDeny = deny
            )
            "item/permissions/requestApproval" -> ApprovalItem(
                key = p.key,
                agent = AgentKind.CODEX,
                icon = Icons.Outlined.Lock,
                title = L.codex.chatUi.grantMoreAccess,
                subtitle = prm.str("cwd"),
                preview = prm.o("permissions")?.toString(),
                reason = reason,
                primary = ApprovalChoice(L.codex.chatUi.allowForThisTurn) { backend.approve(p.key) },
                always = listOf(ApprovalChoice(L.codex.chatUi.allowForThisSession) { backend.approve(p.key, always = true) }),
                onDeny = deny
            )
            "mcpServer/elicitation/request" -> ApprovalItem(
                key = p.key,
                agent = AgentKind.CODEX,
                icon = Icons.Outlined.Extension,
                title = prm.str("title") ?: L.codex.chatUi.nameAsks(prm.str("serverName") ?: L.codex.chatUi.anMcpServer),
                subtitle = prm.str("serverName"),
                target = prm.str("url"),
                reason = prm.str("message") ?: prm.str("description"),
                primary = ApprovalChoice(L.common.continueText) { backend.approve(p.key) },
                onDeny = deny
            )
            else -> ApprovalItem(
                key = p.key,
                agent = AgentKind.CODEX,
                icon = Icons.Outlined.Shield,
                title = L.codex.chatUi.allowThis,
                subtitle = p.method,
                reason = reason,
                primary = ApprovalChoice(L.common.allow) { backend.approve(p.key) },
                onDeny = deny
            )
        }
    }

fun codexModeLabel(mode: String): String = when (mode) {
    CodexPreferences.MODE_READ_ONLY -> L.codex.chatUi.readOnly
    CodexPreferences.MODE_ASK -> L.common.askFirst
    CodexPreferences.MODE_FULL -> L.codex.chatUi.fullAccess
    else -> L.common.auto
}

fun codexModeDescription(mode: String): String = when (mode) {
    CodexPreferences.MODE_READ_ONLY -> L.codex.chatUi.readsTheProjectAsksBeforeChanging
    CodexPreferences.MODE_ASK -> L.codex.chatUi.editsFilesInTheProjectAsks
    CodexPreferences.MODE_FULL -> L.codex.chatUi.noSandboxAndNoQuestionsCodex
    else -> L.codex.chatUi.codexsDefaultEditsAndRunsCommands
}

@Composable
fun codexModeColor(mode: String): androidx.compose.ui.graphics.Color = when (mode) {
    CodexPreferences.MODE_FULL -> ai.antigem.theme.AppColors.warning
    CodexPreferences.MODE_READ_ONLY -> ai.antigem.theme.AppColors.accentTeal
    else -> CodexAccent
}

fun codexModeIcon(mode: String): ImageVector = when (mode) {
    CodexPreferences.MODE_READ_ONLY -> Icons.Outlined.Lock
    CodexPreferences.MODE_ASK -> Icons.Outlined.PanTool
    CodexPreferences.MODE_FULL -> Icons.Outlined.WarningAmber
    else -> Icons.Outlined.VerifiedUser
}

fun codexEffortLabel(effort: String): String = when (effort) {
    "" -> L.common.default
    "xhigh" -> L.codex.chatUi.extraHigh
    else -> effort.replaceFirstChar { it.uppercase() }
}

/** Codex controls for plan mode, reasoning effort and approvals. */
@Composable
fun CodexControlsStrip(backend: CodexChatBackend) {
    val efforts by backend.efforts.collectAsState()
    val effort by backend.effort.collectAsState()
    val mode by backend.permissionMode.collectAsState()
    val plan by backend.planMode.collectAsState()
    val lastPlan by backend.lastPlan.collectAsState()
    val running by backend.isStreaming.collectAsState()
    AgentControlMenu(
        AgentKind.CODEX,
        indicator = when {
            mode == CodexPreferences.MODE_FULL -> codexModeColor(mode)
            plan -> ai.antigem.theme.AppColors.accentTeal
            else -> null
        },
        status = if (plan) "${L.codex.chatUi.planMode}, ${codexModeLabel(mode)}" else codexModeLabel(mode)
    ) {
        Toggle(L.codex.chatUi.planMode, Icons.Outlined.Lightbulb, plan) { backend.setPlanMode(it) }
        if (plan && lastPlan != null && !running) {
            Action(L.codex.chatUi.implementPlan, Icons.Outlined.PlayArrow, tint = ai.antigem.theme.AppColors.success) {
                backend.implementPlan()
            }
        }
        Choice(
            L.common.approvals, codexModeIcon(mode), codexModeLabel(mode), codexModeColor(mode),
            options = CodexPreferences.MODES, selected = mode, label = ::codexModeLabel,
            select = { backend.setPermissionMode(it) }
        )
        if (efforts.isNotEmpty()) Choice(
            L.common.reasoning, Icons.Outlined.Psychology, codexEffortLabel(effort), CodexAccent, effortChip = true,
            options = efforts, selected = effort, label = ::codexEffortLabel,
            off = { it == "none" || it == "off" }, select = { backend.selectEffort(it) }
        )
    }
    CodexProviderSwitchDialog(backend)
}

/**
 * Moving a chat that already ran to another provider: Codex continues it as a copy there (the whole history is sent
 * to the new provider with the next message) and archives the old one. A new chat is usually the better choice.
 */
@Composable
fun CodexProviderSwitchDialog(backend: CodexChatBackend) {
    val sw by backend.pendingProviderSwitch.collectAsState()
    val pending = sw ?: return
    var wait by remember(pending) { mutableStateOf(3) }
    LaunchedEffect(pending) {
        while (wait > 0) {
            kotlinx.coroutines.delay(1_000)
            wait--
        }
    }
    val muted = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
    androidx.compose.material3.AlertDialog(
        onDismissRequest = { backend.cancelProviderSwitch() },
        title = { Text(L.codex.providers.switchProviderInThisChat, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(L.codex.providers.thisChatRunsOnFromMovingIt(pending.fromLabel, pending.toLabel), fontSize = 13.5.sp)
                Text(L.codex.providers.codexKeepsAChatOnOneProvider, fontSize = 13.sp, color = muted)
                Text(L.codex.providers.theWholeConversationIsSentAgain, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = ai.antigem.theme.QuotaRed)
                Text(L.codex.providers.startingANewChatIsUsuallyBetter, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
            }
        },
        confirmButton = {
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                androidx.compose.material3.Button(
                    onClick = { backend.startNewChatWithPendingModel() },
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = CodexAccent, contentColor = androidx.compose.ui.graphics.Color.White)
                ) { Text(L.codex.providers.startANewChatWithIt) }
                TextButton(onClick = { backend.cancelProviderSwitch() }) { Text(L.common.cancel) }
                TextButton(onClick = { backend.confirmProviderSwitch() }, enabled = wait == 0) {
                    Text(
                        L.codex.providers.moveThisChat + if (wait > 0) " ($wait)" else "",
                        color = if (wait == 0) ai.antigem.theme.QuotaRed else ai.antigem.theme.QuotaRed.copy(alpha = 0.4f),
                        fontSize = 12.5.sp
                    )
                }
            }
        }
    )
}

/** Codex's plan limits as quota meters ("5h ▬▬▭ 72% · 2h 4m"): the primary window, then the secondary one. */
fun codexQuotaWindows(limits: ai.antigem.data.agent.codex.CodexRateLimits?): List<ai.antigem.domain.model.QuotaWindowUi> =
    listOfNotNull(limits?.primary, limits?.secondary).map { w ->
        val label = w.windowMinutes?.let { m ->
            when {
                m >= 60 * 24 -> "${m / (60 * 24)}d"
                m >= 60 -> "${m / 60}h"
                else -> "${m}m"
            }
        } ?: L.codex.chatUi.limit
        ai.antigem.domain.model.QuotaWindowUi(
            label = label,
            remaining = (1f - (w.usedPercent / 100.0).toFloat()).coerceIn(0f, 1f),
            resetIso = w.resetsAt?.let { secs ->
                java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US)
                    .apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.format(java.util.Date(secs * 1000))
            }
        )
    }

/** Codex's model picker: the models the signed-in account can use, under the plan's usage limits. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CodexModelPicker(backend: CodexChatBackend, apiModelsOnly: Boolean, onDismiss: () -> Unit) {
    val confirmChoice = ai.antigem.ui.components.rememberChatConfirmation()
    val availableModels by backend.availableModels.collectAsState()
    val officialModels = remember(availableModels, apiModelsOnly) {
        if (apiModelsOnly) availableModels.filter { ai.antigem.data.agent.codex.codexProviderOf(it.id).isNotEmpty() } else availableModels
    }
    val pool by ai.antigem.data.local.OpenagentFreeCliCatalog.allCascadeFreeModels.collectAsState()
    val quotaRev by ai.antigem.data.local.OpenagentFreeQuotaRouter.revision.collectAsState()
    val selected by backend.selectedModelId.collectAsState()
    val isRunning by backend.isCurrentChatActivelyRunning.collectAsState()
    val context = androidx.compose.ui.platform.LocalContext.current
    val refreshing by backend.isRefreshingModels.collectAsState()
    val error by backend.modelsError.collectAsState()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val search = rememberTextFieldState()
    val query = search.text.toString()
    suspend fun refreshPicker() {
        ai.antigem.data.local.OpenagentFreeCliCatalog.refreshKiloFreeModels()
        backend.refreshModels()
        backend.refreshRateLimits()
    }
    LaunchedEffect(backend) {
        refreshPicker()
    }

    val freeModels = remember(pool, quotaRev) {
        ai.antigem.data.local.OpenagentFreeCliCatalog.freeModelsForCli(context, "codex", pool)
    }
    val mergedModels = remember(officialModels, freeModels) {
        ai.antigem.data.local.OpenagentFreeCliCatalog.mergeModelsForPicker(officialModels, freeModels)
    }
    val freeIds = remember(freeModels) { freeModels.mapTo(HashSet()) { it.id } }
    val term = query.trim()
    val shownModels = remember(mergedModels, term) {
        if (term.isEmpty()) mergedModels
        else mergedModels.filter { it.displayName.contains(term, true) || it.id.contains(term, true) }
    }
    val onPickModel: (String) -> Unit = { id ->
        if (isRunning) {
            android.widget.Toast.makeText(
                context,
                L.models.modelSelectorBottom.waitForReply,
                android.widget.Toast.LENGTH_SHORT
            ).show()
        } else {
            backend.selectModel(id)
            confirmChoice()
            onDismiss()
        }
    }
    val selectedRow = shownModels.indexOfFirst { it.id == selected }
    val notice = error != null

    ModelPickerPanel(
        agent = AgentKind.CODEX, search = search,
        detail = if (mergedModels.isNotEmpty()) L.models.quotaGroupUi.countModels(shownModels.size) else null,
        refreshing = refreshing,
        onRefresh = { scope.launch { refreshPicker() } }
    ) {
        ModelResults(
            if (selectedRow >= 0 && notice) selectedRow + 1 else selectedRow,
            query, "", null, null
        ) {
            if (notice) item {
                error?.let { Text(it, fontSize = 12.5.sp, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(vertical = 6.dp)) }
            }
            if (shownModels.isEmpty()) item { NoModelMatches() }
            items(shownModels, key = { it.id }) { m ->
                ai.antigem.ui.models.CleanVerticalModelRow(
                    displayName = m.displayName.ifBlank { m.id },
                    isSelected = m.id == selected,
                    accent = CodexAccent,
                    isFreeTier = m.id in freeIds,
                    onClick = { onPickModel(m.id) }
                )
            }
        }
    }
}
