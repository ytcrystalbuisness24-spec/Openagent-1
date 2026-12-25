package ai.antigem.ui.opencode

import androidx.compose.foundation.text.input.rememberTextFieldState
import ai.antigem.ui.models.ModelPickerPanel
import ai.antigem.ui.models.ModelResults
import ai.antigem.ui.models.selectedModelRow
import ai.antigem.ui.models.NoModelMatches
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.selection.selectable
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
import androidx.compose.material.icons.outlined.Settings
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.antigem.data.agent.opencode.OpenCodeChatBackend
import ai.antigem.domain.model.AgentKind
import ai.antigem.ui.components.OpenCodeAccent
import ai.antigem.ui.models.ProviderChip
import ai.antigem.ui.models.ProviderFilterRow
import ai.antigem.i18n.L

/** OpenCode's model picker: every model of the connected providers, grouped by provider, with provider chips and search. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OpenCodeModelPicker(backend: OpenCodeChatBackend, onDismiss: () -> Unit) {
    val confirmChoice = ai.antigem.ui.components.rememberChatConfirmation()
    val models by backend.availableModels.collectAsState()
    val freeModels by ai.antigem.data.local.OpenagentFreeCliCatalog.mergedFreeModels.collectAsState()
    val selected by backend.selectedModelId.collectAsState()
    val isRunning by backend.isCurrentChatActivelyRunning.collectAsState()
    val context = androidx.compose.ui.platform.LocalContext.current
    val refreshing by backend.isRefreshingModels.collectAsState()
    val error by backend.modelsError.collectAsState()
    val search = rememberTextFieldState()
    val query = search.text.toString()
    LaunchedEffect(Unit) {
        ai.antigem.data.local.OpenagentFreeCliCatalog.refreshKiloFreeModels()
        backend.refreshModels()
    }

    val merged = remember(models, freeModels) {
        ai.antigem.data.local.OpenagentFreeCliCatalog.mergeModelsForPicker(models, freeModels)
    }
    val freeIds = remember(freeModels) { freeModels.mapTo(HashSet()) { it.id } }
    val term = query.trim()
    val shown = remember(merged, term) {
        if (term.isEmpty()) merged
        else merged.filter { it.displayName.contains(term, true) || it.id.contains(term, true) }
    }
    val selectedRow = shown.indexOfFirst { it.id == selected }
    val notice = error != null

    ModelPickerPanel(
        agent = AgentKind.OPENCODE, search = search,
        detail = if (merged.isNotEmpty()) L.models.quotaGroupUi.countModels(shown.size) else null,
        hint = L.models.modelSelectorBottom.search,
        refreshing = refreshing,
        onRefresh = { backend.refreshModels() }
    ) {
        ModelResults(
            if (selectedRow >= 0 && notice) selectedRow + 1 else selectedRow,
            query, "", null, null
        ) {
            if (notice) item {
                error?.let { Text(it, fontSize = 12.5.sp, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(vertical = 6.dp)) }
            }
            if (shown.isEmpty()) item { NoModelMatches() }
            items(shown, key = { it.id }) { m ->
                ai.antigem.ui.models.CleanVerticalModelRow(
                    displayName = m.displayName.ifBlank { m.id },
                    isSelected = m.id == selected,
                    accent = OpenCodeAccent,
                    isFreeTier = m.id in freeIds,
                    onClick = {
                        if (isRunning) {
                            android.widget.Toast.makeText(
                                context,
                                L.models.modelSelectorBottom.waitForReply,
                                android.widget.Toast.LENGTH_SHORT
                            ).show()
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
