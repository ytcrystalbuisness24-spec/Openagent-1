// Model picker geometry and selection offset adapted from Mangi-11/Eta 0fbbd4b,
// AgentModelPicker.kt, 2026-12-16, GPL-3.0.
package ai.antigem.ui.models

import ai.antigem.data.local.LocalQuotaRouter
import ai.antigem.data.local.OpenagentFreeCliCatalog
import ai.antigem.data.local.OpenagentFreeQuotaRouter
import ai.antigem.data.local.OpenagentKeyVault
import ai.antigem.domain.model.AgentKind
import ai.antigem.i18n.L
import ai.antigem.theme.ChatType
import ai.antigem.ui.components.AgentLogo
import ai.antigem.ui.components.ChatDropdownMenu
import ai.antigem.ui.components.ChatMenuKind
import ai.antigem.ui.components.LocalComposerChoices
import ai.antigem.ui.components.LocalMenuEntry
import ai.antigem.ui.components.LocalTalkBackOn
import ai.antigem.ui.components.RefreshIconButton
import ai.antigem.ui.components.accent
import ai.antigem.ui.components.label
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

// Leave room for search, provider filters and usage even for a single model.
internal fun modelPickerHeightCap(count: Int) =
    if (count in 1..8) minOf(620.dp, 224.dp + 64.dp * count) else 620.dp

/** Stay registered through the reverse transform, including when opened via /model. */
@Composable
internal fun ModelPickerDropdown(
    expanded: Boolean,
    name: String,
    onDismiss: () -> Unit,
    modelCount: Int = 0,
    content: @Composable (dismiss: () -> Unit) -> Unit
) {
    val choices = LocalComposerChoices.current ?: return
    ChatDropdownMenu(
        anchor = choices.model,
        expanded = expanded,
        onDismissRequest = onDismiss,
        kind = ChatMenuKind.Models,
        maxHeight = modelPickerHeightCap(modelCount),
        horizontalAlignment = Alignment.CenterHorizontally,
        visual = {
            Text(name, style = ChatType.effort, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    ) {
        val entry = LocalMenuEntry.current
        content {
            if (entry == null || (entry.shown && !entry.accepted)) {
                entry?.accepted = true
                onDismiss()
            }
        }
    }
}

/** One pinned search field. When the IME leaves little space the toolbar shares
 * its row, without moving the field to a different composition or losing focus. */
@Composable
internal fun ModelPickerPanel(
    agent: AgentKind,
    search: TextFieldState,
    detail: String?,
    hint: String = L.models.modelSelectorBottom.search,
    refreshing: Boolean = false,
    onRefresh: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val title = "${agent.label()} · ${L.common.selectModel}"
    val tools: @Composable RowScope.() -> Unit = {
        if (onRefresh != null) {
            RefreshIconButton(
                refreshing = refreshing,
                modifier = Modifier.size(if (LocalTalkBackOn.current) 48.dp else 38.dp),
                iconSize = 19.dp,
                tint = colors.onSurfaceVariant,
                progressColor = agent.accent(),
                onClick = onRefresh
            )
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize().semantics { paneTitle = title }) {
        val roomy = maxHeight >= with(LocalDensity.current) { 320.sp.toDp() }
        val tiny = maxHeight < 156.dp
        val canShowQuotaFooter = !tiny && maxHeight >= 280.dp && agent != AgentKind.AGY && agent != AgentKind.LOCAL
        Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = if (tiny) 2.dp else 8.dp)) {
            if (roomy) {
                Row(Modifier.fillMaxWidth().padding(start = 5.dp).heightIn(min = 38.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    AgentLogo(agent, Modifier.size(19.dp))
                    Spacer(Modifier.width(8.dp))
                    Row(Modifier.weight(1f).semantics(mergeDescendants = true) { heading() },
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(agent.label(), style = ChatType.section, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        if (!detail.isNullOrBlank()) {
                            Text("  ·  $detail", style = ChatType.subtitle, color = colors.onSurfaceVariant,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    tools()
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { ModelSearch(search, hint) }
                if (!roomy) tools()
            }
            if (!tiny) Spacer(Modifier.height(4.dp))
            content()
            if (canShowQuotaFooter) {
                ModelPickerQuotaFooter(agent = agent, onRefresh = onRefresh)
            }
        }
    }
}

private enum class QuotaQuickAction { OPENCODE, KILO, API_KEY }

/**
 * In-picker quick quota & API key bar shown under the model list for non-Antigravity CLIs
 * (Codex, Claude Code, OpenCode, DeepSeek Harness). Allows one-tap OpenCode Zen / Kilo Code
 * sign-in + token save, dedicated per-CLI key entry, or a Universal API Key across all 4 CLIs.
 */
@Composable
private fun ModelPickerQuotaFooter(
    agent: AgentKind,
    onRefresh: (() -> Unit)?
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val vaultRev by OpenagentKeyVault.revision.collectAsState()
    val routerRev by OpenagentFreeQuotaRouter.revision.collectAsState()

    val (cliId, dedicatedEnv, dedicatedLabel) = remember(agent) {
        when (agent) {
            AgentKind.CODEX -> Triple("codex", "OPENAI_API_KEY", "OpenAI API Key")
            AgentKind.CLAUDE -> Triple("claude", "ANTHROPIC_API_KEY", "Anthropic API Key")
            AgentKind.OPENCODE -> Triple("opencode", "OPENROUTER_API_KEY", "OpenRouter / OpenCode Key")
            AgentKind.DSH -> Triple("deepseek", "DEEPSEEK_API_KEY", "DeepSeek API Key")
            else -> Triple("", "", "")
        }
    }
    if (cliId.isEmpty()) return

    val hasOpenCode = remember(vaultRev) {
        OpenagentKeyVault.hasKey(context, "OPENCODE_ZEN_API_KEY") ||
            OpenagentFreeCliCatalog.hasCookieSession(OpenagentFreeCliCatalog.OPENCODE_LOGIN_URL)
    }
    val hasKilo = remember(vaultRev, routerRev) {
        OpenagentKeyVault.hasKey(context, "KILOCODE_API_KEY") ||
            OpenagentFreeCliCatalog.hasCookieSession(OpenagentFreeCliCatalog.KILO_LOGIN_URL)
    }
    val hasCustomKey = remember(vaultRev, dedicatedEnv) {
        OpenagentKeyVault.hasKey(context, dedicatedEnv) ||
            OpenagentKeyVault.hasKey(context, "OPENAGENT_UNIVERSAL_API_KEY")
    }

    var activeDialog by remember { mutableStateOf<QuotaQuickAction?>(null) }

    HorizontalDivider(
        modifier = Modifier.padding(top = 4.dp, bottom = 6.dp),
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        QuotaQuickChip(
            label = if (hasOpenCode) "OpenCode ✓" else "+ OpenCode Quota",
            active = hasOpenCode,
            onClick = { activeDialog = QuotaQuickAction.OPENCODE }
        )
        QuotaQuickChip(
            label = if (hasKilo) "Kilo Code ✓" else "+ Kilo Code",
            active = hasKilo,
            onClick = { activeDialog = QuotaQuickAction.KILO }
        )
        QuotaQuickChip(
            label = if (hasCustomKey) "API Key ✓" else "+ API / Universal Key",
            active = hasCustomKey,
            onClick = { activeDialog = QuotaQuickAction.API_KEY }
        )
    }

    activeDialog?.let { action ->
        when (action) {
            QuotaQuickAction.OPENCODE -> {
                var draft by remember {
                    mutableStateOf(OpenagentKeyVault.getKey(context, "OPENCODE_ZEN_API_KEY").orEmpty())
                }
                AlertDialog(
                    onDismissRequest = { activeDialog = null },
                    title = { Text("Add OpenCode Quota", fontWeight = FontWeight.SemiBold) },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                "Sign in with opencode.ai in the browser or save OPENCODE_ZEN_API_KEY to use OpenCode free quota with ${agent.label()}.",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            OutlinedButton(
                                onClick = {
                                    OpenagentFreeCliCatalog.openUrlInAppBrowser(
                                        context,
                                        OpenagentFreeCliCatalog.OPENCODE_LOGIN_URL,
                                        null
                                    )
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Outlined.OpenInBrowser, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Continue with opencode.ai")
                            }
                            OutlinedTextField(
                                value = draft,
                                onValueChange = { draft = it },
                                label = { Text("OPENCODE_ZEN_API_KEY (optional)") },
                                visualTransformation = PasswordVisualTransformation(),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    },
                    confirmButton = {
                        Button(onClick = {
                            OpenagentKeyVault.setKey(context, "OPENCODE_ZEN_API_KEY", draft)
                            OpenagentFreeQuotaRouter.syncQuotaConfigs(context)
                            LocalQuotaRouter.refresh(context)
                            onRefresh?.invoke()
                            Toast.makeText(context, "OpenCode quota synced", Toast.LENGTH_SHORT).show()
                            activeDialog = null
                        }) { Text(L.common.save) }
                    },
                    dismissButton = {
                        TextButton(onClick = { activeDialog = null }) { Text(L.common.cancel) }
                    }
                )
            }
            QuotaQuickAction.KILO -> {
                var draft by remember {
                    mutableStateOf(OpenagentKeyVault.getKey(context, "KILOCODE_API_KEY").orEmpty())
                }
                AlertDialog(
                    onDismissRequest = { activeDialog = null },
                    title = { Text("Add Kilo Code Quota", fontWeight = FontWeight.SemiBold) },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                "Sign in at kilo.ai or save KILOCODE_API_KEY to attach free Kilo Gateway models inside ${agent.label()}.",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            OutlinedButton(
                                onClick = {
                                    OpenagentFreeQuotaRouter.attachKiloToCli(context, cliId)
                                    OpenagentFreeCliCatalog.openUrlInAppBrowser(
                                        context,
                                        OpenagentFreeCliCatalog.KILO_LOGIN_URL,
                                        null
                                    )
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Outlined.OpenInBrowser, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Continue with kilo.ai")
                            }
                            OutlinedTextField(
                                value = draft,
                                onValueChange = { draft = it },
                                label = { Text("KILOCODE_API_KEY (optional)") },
                                visualTransformation = PasswordVisualTransformation(),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    },
                    confirmButton = {
                        Button(onClick = {
                            OpenagentKeyVault.setKey(context, "KILOCODE_API_KEY", draft)
                            OpenagentFreeQuotaRouter.attachKiloToCli(context, cliId)
                            OpenagentFreeQuotaRouter.syncQuotaConfigs(context)
                            LocalQuotaRouter.refresh(context)
                            scope.launch { OpenagentFreeCliCatalog.refreshKiloFreeModels() }
                            onRefresh?.invoke()
                            Toast.makeText(context, "Kilo Code quota synced", Toast.LENGTH_SHORT).show()
                            activeDialog = null
                        }) { Text(L.common.save) }
                    },
                    dismissButton = {
                        TextButton(onClick = { activeDialog = null }) { Text(L.common.cancel) }
                    }
                )
            }
            QuotaQuickAction.API_KEY -> {
                var dedicatedDraft by remember {
                    mutableStateOf(OpenagentKeyVault.getKey(context, dedicatedEnv).orEmpty())
                }
                var universalDraft by remember {
                    mutableStateOf(OpenagentKeyVault.getKey(context, "OPENAGENT_UNIVERSAL_API_KEY").orEmpty())
                }
                AlertDialog(
                    onDismissRequest = { activeDialog = null },
                    title = { Text("API Keys (${agent.label()})", fontWeight = FontWeight.SemiBold) },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                "Save one dedicated key for ${agent.label()} or a Universal API Key shared across Codex, Claude Code, OpenCode & DeepSeek Harness. Encrypted on-device in Android Keystore.",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            OutlinedTextField(
                                value = dedicatedDraft,
                                onValueChange = { dedicatedDraft = it },
                                label = { Text("$dedicatedLabel ($dedicatedEnv)") },
                                visualTransformation = PasswordVisualTransformation(),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = universalDraft,
                                onValueChange = { universalDraft = it },
                                label = { Text("Universal API Key (All Non-Antigravity CLIs)") },
                                visualTransformation = PasswordVisualTransformation(),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    },
                    confirmButton = {
                        Button(onClick = {
                            OpenagentKeyVault.setKey(context, dedicatedEnv, dedicatedDraft)
                            OpenagentKeyVault.setKey(context, "OPENAGENT_UNIVERSAL_API_KEY", universalDraft)
                            OpenagentFreeQuotaRouter.syncQuotaConfigs(context)
                            LocalQuotaRouter.refresh(context)
                            onRefresh?.invoke()
                            Toast.makeText(context, "API Key saved to Keystore", Toast.LENGTH_SHORT).show()
                            activeDialog = null
                        }) { Text(L.common.save) }
                    },
                    dismissButton = {
                        TextButton(onClick = { activeDialog = null }) { Text(L.common.cancel) }
                    }
                )
            }
        }
    }
}

@Composable
private fun QuotaQuickChip(
    label: String,
    active: Boolean,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(999.dp),
        color = if (active) Color(0xFF7C3AED).copy(alpha = 0.14f) else colors.surfaceVariant.copy(alpha = 0.55f),
        border = BorderStroke(
            width = 1.dp,
            color = if (active) Color(0xFF7C3AED).copy(alpha = 0.5f) else colors.outlineVariant.copy(alpha = 0.5f)
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.Key,
                contentDescription = null,
                modifier = Modifier.size(12.dp),
                tint = if (active) Color(0xFFA855F7) else colors.onSurfaceVariant
            )
            Text(
                text = label,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                color = if (active) Color(0xFFA855F7) else colors.onSurface,
                maxLines = 1
            )
        }
    }
}

/** Keep usage in sight even if the selected model is far down the list.
 * In landscape the summary can scroll away to make room for results. */
@Composable
internal fun ColumnScope.ModelResults(
    index: Int,
    query: String,
    provider: String,
    filters: (@Composable () -> Unit)?,
    usage: ModelUsage? = null,
    content: LazyListScope.() -> Unit
) {
    BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
        val density = LocalDensity.current
        val summary = usage?.takeIf { it.windows.isNotEmpty() }
        val filterHeight = if (filters == null) 0.dp else 46.dp
        val usageHeight = if (summary == null) 0.dp else with(density) {
            (38 + 23 * summary.windows.size).sp.toDp()
        }
        val inlineFilters = filters != null && maxHeight < with(density) { 136.sp.toDp() }
        val inlineUsage = summary != null && maxHeight - filterHeight - usageHeight < with(density) { 96.sp.toDp() }
        val resultsHeight = maxHeight - filterHeight - usageHeight
        val rowsBefore = with(density) {
            when {
                resultsHeight >= 200.sp.toDp() -> 2
                resultsHeight >= 140.sp.toDp() -> 1
                else -> 0
            }
        }
        val start = when {
            inlineUsage -> 0
            inlineFilters && index >= 0 -> index + 1
            else -> index
        }
        Column(Modifier.fillMaxSize()) {
            if (!inlineFilters) filters?.invoke()
            if (!inlineUsage && summary != null) ModelUsageSummary(summary)
            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f),
                state = rememberModelListState(start, query, provider, rowsBefore),
                contentPadding = PaddingValues(bottom = 4.dp)
            ) {
                if (inlineFilters) item { filters?.invoke() }
                if (inlineUsage && summary != null) item { ModelUsageSummary(summary) }
                content()
            }
        }
    }
}

/** Group captions affect scrolling, never the number of choices for the popup. */
internal inline fun <T> selectedModelRow(
    groups: Collection<List<T>>,
    offset: Int = 0,
    headers: Boolean = true,
    selected: (T) -> Boolean
): Int {
    var index = offset
    for (group in groups) {
        if (headers) index++
        val row = group.indexOfFirst(selected)
        if (row >= 0) return index + row
        index += group.size
    }
    return -1
}

@Composable
private fun rememberModelListState(index: Int, query: String, provider: String, rowsBefore: Int): LazyListState {
    val start = (index - rowsBefore).coerceAtLeast(0)
    val state = rememberLazyListState(initialFirstVisibleItemIndex = start)
    var filter by remember { mutableStateOf(query to provider) }
    var positioned by remember { mutableStateOf(index >= 0) }
    LaunchedEffect(index, query, provider) {
        if (filter != (query to provider)) {
            filter = query to provider
            positioned = true
            state.scrollToItem(0)
        } else if (!positioned && index >= 0) {
            positioned = true
            // A provider may finish loading after the menu opens.
            if (!state.canScrollBackward && !state.isScrollInProgress) state.scrollToItem(start)
        }
    }
    return state
}

/**
 * Shared vertical single-column row showing only the clean model name (and an optional compact Free pill),
 * without technical provider IDs or clutter.
 */
@Composable
internal fun CleanVerticalModelRow(
    displayName: String,
    isSelected: Boolean,
    accent: Color,
    isFreeTier: Boolean = false,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (isSelected) accent.copy(alpha = .11f) else Color.Transparent,
        border = if (isSelected) BorderStroke(1.dp, accent.copy(alpha = .32f)) else null,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 1.dp)
            .clip(RoundedCornerShape(14.dp))
            .selectable(selected = isSelected, role = Role.RadioButton, onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = 48.dp)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = displayName,
                fontSize = 14.sp,
                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (isFreeTier) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = Color(0xFF10B981).copy(alpha = 0.14f),
                    modifier = Modifier.padding(start = 8.dp)
                ) {
                    Text(
                        text = "Free",
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFF10B981),
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                    )
                }
            }
            if (isSelected) {
                Spacer(Modifier.width(8.dp))
                Icon(Icons.Outlined.Check, contentDescription = null, tint = accent, modifier = Modifier.size(19.dp))
            }
        }
    }
}
