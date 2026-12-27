package ai.antigem.ui.settings

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Api
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.NetworkCheck
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.antigem.data.local.CustomProviderSpec
import ai.antigem.data.local.CustomProviderTestResult
import ai.antigem.data.local.CustomProviderType
import ai.antigem.data.local.OpenagentCustomProviders
import ai.antigem.i18n.L
import ai.antigem.ui.settings.connections.ConnectionCard
import ai.antigem.ui.settings.connections.ConnectionColumn
import ai.antigem.ui.settings.search.SearchableSetting
import kotlinx.coroutines.launch

private val CLI_TARGETS = listOf(
    "opencode" to "OpenCode",
    "codex" to "Codex",
    "claude" to "Claude Code",
    "deepseek" to "DeepSeek",
    "kilo" to "Kilo Code",
    "freebuff" to "Freebuff",
    "omnirush" to "OmniRush",
    "antigravity" to "Antigravity",
    "hermes" to "Hermes"
)

@Composable
fun CustomProvidersScreen() {
    val context = LocalContext.current
    val rev by OpenagentCustomProviders.revision.collectAsState()
    val providers = remember(rev) { OpenagentCustomProviders.list(context) }
    var editing by remember { mutableStateOf<CustomProviderSpec?>(null) }

    ConnectionColumn {
        SearchableSetting(SettingsSection.CUSTOM_PROVIDERS, L.customProviders.title) {
            ConnectionCard {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Outlined.Api, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(26.dp))
                    Column(Modifier.weight(1f)) {
                        Text(L.customProviders.title, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                        Text(L.customProviders.subtitle, fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Button(
                    onClick = {
                        editing = CustomProviderSpec(
                            id = "",
                            displayName = "",
                            type = CustomProviderType.OPENAI_COMPAT,
                            baseUrl = CustomProviderType.OPENAI_COMPAT.defaultBaseUrl,
                            modelId = "",
                            targetClis = OpenagentCustomProviders.DEFAULT_ALL_CLI_TARGETS
                        )
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Outlined.Add, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(L.customProviders.addProvider)
                }
            }
        }

        if (providers.isEmpty()) {
            ConnectionCard {
                Text(L.customProviders.emptyHint, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            providers.forEach { spec ->
                val hasKey = !OpenagentCustomProviders.getApiKey(context, spec).isNullOrBlank()
                ConnectionCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(spec.displayName.ifBlank { spec.type.label }, fontWeight = FontWeight.SemiBold, fontSize = 14.5.sp)
                            Text("${spec.type.label} · ${spec.baseUrl}", fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (spec.modelId.isNotBlank()) {
                                Text("Model: ${spec.modelId} · Context: ${spec.contextLength}", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text(
                                "${if (hasKey) "Keystore Encrypted" else "No Key"} · CLIs: ${spec.targetClis.joinToString(", ").ifBlank { "none" }}",
                                fontSize = 11.sp,
                                color = if (hasKey) Color(0xFF10B981) else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = spec.enabled,
                            onCheckedChange = { enabled ->
                                OpenagentCustomProviders.save(context, spec.copy(enabled = enabled))
                            }
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { editing = spec }, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Outlined.Edit, null, Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Edit & Test", fontSize = 12.sp)
                        }
                        IconButton(onClick = {
                            OpenagentCustomProviders.delete(context, spec.id)
                            Toast.makeText(context, "Removed ${spec.displayName}", Toast.LENGTH_SHORT).show()
                        }) {
                            Icon(Icons.Outlined.DeleteOutline, L.customProviders.delete, tint = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
    }

    editing?.let { initial ->
        CustomProviderEditorDialog(
            initial = initial,
            onDismiss = { editing = null },
            onSave = { updated, apiKey ->
                OpenagentCustomProviders.save(context, updated, apiKey)
                Toast.makeText(context, "${updated.displayName} saved in Keystore", Toast.LENGTH_SHORT).show()
                editing = null
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CustomProviderEditorDialog(
    initial: CustomProviderSpec,
    onDismiss: () -> Unit,
    onSave: (CustomProviderSpec, String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(initial.displayName) }
    var type by remember { mutableStateOf(initial.type) }
    var baseUrl by remember { mutableStateOf(initial.baseUrl) }
    var apiKey by remember {
        mutableStateOf(
            if (initial.id.isNotBlank()) OpenagentCustomProviders.getApiKey(context, initial).orEmpty() else ""
        )
    }
    var modelId by remember { mutableStateOf(initial.modelId) }
    var contextLen by remember { mutableStateOf(initial.contextLength.toString()) }
    var headersRaw by remember {
        mutableStateOf(initial.customHeaders.entries.joinToString("\n") { "${it.key}: ${it.value}" })
    }
    var targetClis by remember { mutableStateOf(initial.targetClis) }
    var testing by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<CustomProviderTestResult?>(null) }

    fun parseHeaders(): Map<String, String> = headersRaw.lines()
        .mapNotNull { line ->
            val idx = line.indexOf(':')
            if (idx <= 0) null else line.substring(0, idx).trim() to line.substring(idx + 1).trim()
        }.toMap()

    fun buildSpec(): CustomProviderSpec = initial.copy(
        displayName = name.ifBlank { type.label },
        type = type,
        baseUrl = baseUrl.trim(),
        modelId = modelId.trim(),
        contextLength = contextLen.toIntOrNull()?.coerceIn(1024, 2_000_000) ?: 128_000,
        customHeaders = parseHeaders(),
        targetClis = targetClis
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial.id.isBlank()) L.customProviders.addProvider else initial.displayName) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(L.customProviders.providerType, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    CustomProviderType.entries.forEach { t ->
                        FilterChip(
                            selected = type == t,
                            onClick = {
                                val oldDefault = type.defaultBaseUrl
                                type = t
                                if (baseUrl.isBlank() || baseUrl == oldDefault) {
                                    baseUrl = t.defaultBaseUrl
                                }
                            },
                            label = { Text(t.label, fontSize = 11.sp) }
                        )
                    }
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(L.customProviders.providerName) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = baseUrl,
                    onValueChange = { baseUrl = it },
                    label = { Text(L.customProviders.baseUrl) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it },
                    label = { Text(L.customProviders.apiKey) },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = modelId,
                    onValueChange = { modelId = it },
                    label = { Text(L.customProviders.modelId) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = contextLen,
                    onValueChange = { contextLen = it.filter(Char::isDigit) },
                    label = { Text(L.customProviders.contextLength) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = headersRaw,
                    onValueChange = { headersRaw = it },
                    label = { Text(L.customProviders.customHeaders) },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(L.customProviders.targetClis, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val allSelected = OpenagentCustomProviders.DEFAULT_ALL_CLI_TARGETS.all { it in targetClis }
                    FilterChip(
                        selected = allSelected,
                        onClick = {
                            targetClis = if (allSelected) emptySet() else OpenagentCustomProviders.DEFAULT_ALL_CLI_TARGETS
                        },
                        label = { Text("All CLIs", fontSize = 11.sp, fontWeight = FontWeight.SemiBold) }
                    )
                    CLI_TARGETS.forEach { (id, label) ->
                        val selected = id in targetClis
                        FilterChip(
                            selected = selected,
                            onClick = {
                                targetClis = if (selected) targetClis - id else targetClis + id
                            },
                            label = { Text(label, fontSize = 11.sp) }
                        )
                    }
                }
                OutlinedButton(
                    enabled = !testing,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        scope.launch {
                            testing = true
                            testResult = OpenagentCustomProviders.testConnection(context, buildSpec(), apiKey)
                            testing = false
                        }
                    }
                ) {
                    if (testing) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    else Icon(Icons.Outlined.NetworkCheck, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (testing) L.customProviders.testing else L.customProviders.testConnection)
                }
                testResult?.let { r ->
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = if (r.ok) Color(0xFF10B981).copy(alpha = 0.14f) else MaterialTheme.colorScheme.errorContainer
                    ) {
                        Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                r.message,
                                fontSize = 12.sp,
                                color = if (r.ok) Color(0xFF059669) else MaterialTheme.colorScheme.onErrorContainer
                            )
                            if (r.discoveredModels.isNotEmpty() && modelId.isBlank()) {
                                TextButton(onClick = { modelId = r.discoveredModels.first() }) {
                                    Text("Use ${r.discoveredModels.first()}", fontSize = 11.sp)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = baseUrl.startsWith("http://") || baseUrl.startsWith("https://"),
                onClick = { onSave(buildSpec(), apiKey) }
            ) { Text(L.customProviders.save) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(L.common.cancel) }
        }
    )
}
