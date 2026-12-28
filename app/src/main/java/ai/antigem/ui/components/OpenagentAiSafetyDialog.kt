package ai.antigem.ui.components

import ai.antigem.BuildConfig
import ai.antigem.data.local.OpenagentFreeCliCatalog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject

/**
 * Google Play Generative AI Content Policy compliant reporting dialog.
 * Never attaches prompts, private workspace files, or user API keys automatically; redacts accidental tokens.
 */
@Composable
fun OpenagentAiSafetyDialog(
    modelId: String? = null,
    onDismiss: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val categories = remember {
        listOf(
            "Harmful or unsafe instruction",
            "Hate speech, harassment, or abuse",
            "Privacy / personal data concern",
            "Inaccurate or misleading code",
            "Other offensive AI output"
        )
    }
    var selectedCategory by remember { mutableStateOf(categories.first()) }
    var userNote by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                "Report Offensive / Unsafe AI Output",
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    "AI outputs come from the third-party provider account or API key you connected. " +
                        "Prompts and API keys are never sent automatically.",
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                categories.forEach { cat ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(selected = selectedCategory == cat) { selectedCategory = cat }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = selectedCategory == cat, onClick = { selectedCategory = cat })
                        Text(cat, fontSize = 13.sp, modifier = Modifier.padding(start = 6.dp))
                    }
                }
                OutlinedTextField(
                    value = userNote,
                    onValueChange = { userNote = it.take(400) },
                    label = { Text("Optional non-sensitive details") },
                    placeholder = { Text("Do not paste API keys or private secrets") },
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 3
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val cleanNote = redactSensitiveTokens(userNote.trim())
                saveLocalSafetyReceipt(context, selectedCategory, modelId, cleanNote)
                val subject = "Openagent AI Safety Report: $selectedCategory"
                val body = buildString {
                    appendLine("App: Openagent ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
                    appendLine("Category: $selectedCategory")
                    if (!modelId.isNullOrBlank()) appendLine("Provider/Model: $modelId")
                    if (cleanNote.isNotEmpty()) appendLine("Note: $cleanNote")
                }
                val mailIntent = Intent(Intent.ACTION_SENDTO).apply {
                    data = Uri.parse("mailto:")
                    putExtra(Intent.EXTRA_EMAIL, arrayOf(OpenagentFreeCliCatalog.SUPPORT_EMAIL))
                    putExtra(Intent.EXTRA_SUBJECT, subject)
                    putExtra(Intent.EXTRA_TEXT, body)
                }
                runCatching { context.startActivity(mailIntent) }
                Toast.makeText(context, "AI content report prepared (${selectedCategory})", Toast.LENGTH_SHORT).show()
                onDismiss()
            }) {
                Text("Submit Report")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

private fun redactSensitiveTokens(input: String): String =
    input.replace(Regex("(sk-[A-Za-z0-9_-]{8,}|AIza[0-9A-Za-z_-]{12,}|ghp_[A-Za-z0-9]{10,}|Bearer\\s+[A-Za-z0-9._-]+)"), "[REDACTED]")

private fun saveLocalSafetyReceipt(context: Context, category: String, modelId: String?, note: String) {
    runCatching {
        val prefs = context.getSharedPreferences("openagent_safety_reports", Context.MODE_PRIVATE)
        val existing = runCatching { JSONArray(prefs.getString("reports", "[]") ?: "[]") }.getOrElse { JSONArray() }
        val entry = JSONObject()
            .put("timestamp", System.currentTimeMillis())
            .put("category", category)
            .put("modelId", modelId.orEmpty())
            .put("hasNote", note.isNotEmpty())
        val trimmed = JSONArray()
        val start = (existing.length() - 19).coerceAtLeast(0)
        for (i in start until existing.length()) trimmed.put(existing.get(i))
        trimmed.put(entry)
        prefs.edit().putString("reports", trimmed.toString()).apply()
    }
}
