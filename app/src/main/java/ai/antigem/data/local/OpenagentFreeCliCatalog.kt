package ai.antigem.data.local

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.CookieManager
import androidx.browser.customtabs.CustomTabsIntent
import ai.antigem.domain.model.AiModel
import ai.antigem.ui.browser.BrowserSessionManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Registry of the 6 Primary Coding CLIs, Connected Free Quota Providers (Kilo Gateway & Freebuff),
 * Official WebView Sign-In tabs, live free model sync, and cross-CLI auto-configuration.
 */
object OpenagentFreeCliCatalog {

    const val COMPANY_NAME = "Hypron Technologies"
    const val WEBSITE_URL = "https://website-eight-lilac-65.vercel.app/"
    const val PRIVACY_URL = "https://website-eight-lilac-65.vercel.app/privacy"
    const val TERMS_URL = "https://website-eight-lilac-65.vercel.app/terms"
    const val SUPPORT_EMAIL = "support@hyprontechnologies.com"
    const val REPO_URL = "https://github.com/ytcrystalbuisness24-spec/Openagent-1"
    const val KILO_GATEWAY_BASE_URL = "https://api.kilo.ai/api/gateway"
    const val KILO_GATEWAY_MODELS_URL = "https://ai-gateway.kilo.ai/api/v1/models"
    const val FREEBUFF_HOME_URL = "https://freebuff.com/"

    data class CliProviderSpec(
        val id: String,
        val displayName: String,
        val commandName: String,
        val freeTierMode: String,
        val loginUrl: String,
        val envKeyName: String,
        val installHint: String
    )

    data class QuotaProviderSpec(
        val id: String,
        val displayName: String,
        val description: String,
        val loginUrl: String,
        val envKeyName: String
    )

    data class FreeModelEntry(
        val id: String,
        val name: String,
        val sourceTag: String
    )

    /** Exactly the 6 primary coding CLIs displayed in Openagent's main UI. */
    val PRIMARY_CLIS: List<CliProviderSpec> = listOf(
        CliProviderSpec(
            id = "antigravity",
            displayName = "Antigravity",
            commandName = "agy",
            freeTierMode = "Google Official Free Tier + Connected Gateways",
            loginUrl = "https://accounts.google.com/",
            envKeyName = "GEMINI_API_KEY",
            installHint = "Built-in hub or GEMINI_API_KEY"
        ),
        CliProviderSpec(
            id = "codex",
            displayName = "OpenAI Codex",
            commandName = "codex",
            freeTierMode = "ChatGPT Official Login + Kilo Gateway Config",
            loginUrl = "https://chatgpt.com/",
            envKeyName = "OPENAI_API_KEY",
            installHint = "codex login or ~/.codex/config.toml"
        ),
        CliProviderSpec(
            id = "claude",
            displayName = "Claude Code",
            commandName = "claude",
            freeTierMode = "Anthropic Official Login + Connected Free Quota",
            loginUrl = "https://claude.ai/",
            envKeyName = "ANTHROPIC_API_KEY",
            installHint = "claude login or ~/.claude/settings.json"
        ),
        CliProviderSpec(
            id = "opencode",
            displayName = "OpenCode",
            commandName = "opencode",
            freeTierMode = "Official Models + Kilo & Freebuff Free Quotas",
            loginUrl = "https://opencode.ai/",
            envKeyName = "OPENROUTER_API_KEY",
            installHint = "Auto-wired via OPENAI_BASE_URL"
        ),
        CliProviderSpec(
            id = "cursor",
            displayName = "Cursor CLI",
            commandName = "cursor-agent",
            freeTierMode = "Official Cursor Account Quota or CURSOR_API_KEY",
            loginUrl = "https://cursor.com/dashboard",
            envKeyName = "CURSOR_API_KEY",
            installHint = "curl -fsSL https://cursor.com/install | bash"
        ),
        CliProviderSpec(
            id = "deepseek",
            displayName = "DeepSeek Harness",
            commandName = "dsh",
            freeTierMode = "DeepSeek Official + Connected Free Quotas",
            loginUrl = "https://platform.deepseek.com/",
            envKeyName = "DEEPSEEK_API_KEY",
            installHint = "Auto-wired via OpenAI gateway & keys"
        )
    )

    /** Background free quota gateways & GitHub session powering the 6 primary CLIs. */
    val FREE_QUOTA_PROVIDERS: List<QuotaProviderSpec> = listOf(
        QuotaProviderSpec(
            id = "kilo",
            displayName = "Kilo Gateway (Free Quota)",
            description = "Auto-wires Codex, Claude, OpenCode & DeepSeek to api.kilo.ai/api/gateway",
            loginUrl = "https://app.kilo.ai/",
            envKeyName = "KILOCODE_API_KEY"
        ),
        QuotaProviderSpec(
            id = "freebuff",
            displayName = "Freebuff Quota (Termux PTY)",
            description = "Runs Freebuff free session inside embedded Termux PTY & bridges quota",
            loginUrl = FREEBUFF_HOME_URL,
            envKeyName = "FREEBUFF_TOKEN"
        ),
        QuotaProviderSpec(
            id = "github",
            displayName = "GitHub Account & Repos",
            description = "Official GitHub OAuth / Token for CLI git & repo workflows",
            loginUrl = "https://github.com/login",
            envKeyName = "GITHUB_TOKEN"
        )
    )

    val DEFAULT_KILO_FREE_MODELS = listOf(
        FreeModelEntry("kilo-auto/free", "Kilo Auto Free", "Free"),
        FreeModelEntry("nvidia/nemotron-3.5-lightning", "Nemotron 3.5 Lightning", "Free"),
        FreeModelEntry("upstage/solar-mini-4-5-free", "Solar Mini 4.5", "Free"),
        FreeModelEntry("nvidia/nemotron-3.5-super-vl:free", "Nemotron 3.5 Super VL", "Free"),
        FreeModelEntry("prime-intellect/intellect-4:free", "Intellect 4", "Free")
    )

    val DEFAULT_FREEBUFF_MODELS = listOf(
        FreeModelEntry("freebuff/auto-free", "Freebuff Auto", "Free")
    )

    private val _kiloFreeModels = MutableStateFlow(DEFAULT_KILO_FREE_MODELS)
    val kiloFreeModels: StateFlow<List<FreeModelEntry>> = _kiloFreeModels.asStateFlow()

    private val _mergedFreeModels = MutableStateFlow(DEFAULT_KILO_FREE_MODELS + DEFAULT_FREEBUFF_MODELS)
    val mergedFreeModels: StateFlow<List<FreeModelEntry>> = _mergedFreeModels.asStateFlow()

    private val httpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .build()
    }

    suspend fun refreshKiloFreeModels(): List<FreeModelEntry> = withContext(Dispatchers.IO) {
        val fetched = runCatching {
            val req = Request.Builder().url(KILO_GATEWAY_MODELS_URL).get().build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyList()
                val arr = JSONObject(resp.body?.string().orEmpty()).optJSONArray("data")
                    ?: return@use emptyList()
                val items = mutableListOf<FreeModelEntry>()
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id").trim()
                    if (id.isEmpty()) continue
                    val pricing = obj.optJSONObject("pricing")
                    val free = id.endsWith(":free") || id.contains("auto/free") ||
                        id.endsWith("-free") || pricing?.optString("prompt") == "0"
                    if (!free) continue
                    val clean = obj.optString("name").ifBlank { id.substringAfter('/') }
                        .replace("(free)", "", ignoreCase = true)
                        .trim()
                    items.add(FreeModelEntry(id, clean, "Free"))
                    if (items.size >= 30) break
                }
                items
            }
        }.getOrDefault(emptyList())

        val kiloMerged = (DEFAULT_KILO_FREE_MODELS + fetched).distinctBy { it.id }
        _kiloFreeModels.value = kiloMerged
        val combined = (kiloMerged + DEFAULT_FREEBUFF_MODELS).distinctBy { it.id }
        _mergedFreeModels.value = combined
        combined
    }

    /**
     * Merges a CLI's official models with live free-tier gateway & Freebuff models into a
     * deduplicated list suitable for Openagent's clean vertical models-only selector.
     */
    fun mergeModelsForPicker(
        officialModels: List<AiModel>,
        freeModels: List<FreeModelEntry> = _mergedFreeModels.value
    ): List<AiModel> {
        val seen = HashSet<String>(officialModels.size + freeModels.size)
        val merged = ArrayList<AiModel>(officialModels.size + freeModels.size)
        officialModels.forEach { m ->
            if (seen.add(m.id)) merged.add(m)
        }
        freeModels.forEach { f ->
            if (seen.add(f.id)) {
                merged.add(
                    AiModel(
                        id = f.id,
                        displayName = f.name,
                        baseName = f.name,
                        description = "Free tier"
                    )
                )
            }
        }
        return merged
    }

    fun hasCookieSession(url: String): Boolean = runCatching {
        val cookie = CookieManager.getInstance().getCookie(url)
        !cookie.isNullOrBlank()
    }.getOrDefault(false)

    fun openUrlInAppBrowser(
        context: Context,
        url: String,
        onNavigateToBrowser: (() -> Unit)? = null
    ) {
        val clean = url.trim()
        if (clean.isEmpty()) return
        val inAppOk = if (onNavigateToBrowser != null) {
            runCatching {
                val mgr = BrowserSessionManager.instance
                mgr.ensureInitialized(context.applicationContext)
                mgr.openUrl(clean, newTab = true)
                onNavigateToBrowser()
                true
            }.getOrDefault(false)
        } else false

        if (!inAppOk) {
            runCatching {
                CustomTabsIntent.Builder().setShowTitle(true).build().launchUrl(context, Uri.parse(clean))
            }.onFailure {
                runCatching {
                    context.startActivity(
                        Intent(Intent.ACTION_VIEW, Uri.parse(clean)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
            }
        }
    }

    fun openAllSignInTabsInBrowser(
        context: Context,
        onNavigateToBrowser: () -> Unit
    ) {
        runCatching {
            OpenagentFreeQuotaRouter.syncAllPrimaryClis(context)
            val mgr = BrowserSessionManager.instance
            mgr.ensureInitialized(context.applicationContext)
            // Open Free Quota Providers (Kilo & Freebuff) + primary CLI login pages in the shared session
            FREE_QUOTA_PROVIDERS.forEach { q -> mgr.openUrl(q.loginUrl, newTab = true) }
            PRIMARY_CLIS.forEach { p -> mgr.openUrl(p.loginUrl, newTab = true) }
            onNavigateToBrowser()
        }.onFailure {
            openUrlInAppBrowser(context, WEBSITE_URL, null)
        }
    }

    /** Freebuff CLI runs strictly inside the embedded Termux Linux PTY engine. */
    fun buildFreebuffCliLaunchCommand(context: Context): String {
        val tokenExport = OpenagentKeyVault.getKey(context, "FREEBUFF_TOKEN")
            ?.let { "export FREEBUFF_TOKEN='${it.replace("'", "'\"'\"'")}'" }
            ?: "# Sign in with 'freebuff login' or Unified In-App Browser"
        return """
            set -o pipefail
            export PATH="${'$'}HOME/.local/bin:${'$'}PREFIX/bin:${'$'}PATH"
            $tokenExport
            if ! command -v freebuff >/dev/null 2>&1; then
                echo "Installing Freebuff CLI inside embedded Termux PTY..."
                if ! command -v npm >/dev/null 2>&1; then
                    pkg install -y nodejs-lts || true
                fi
                npm install -g freebuff || {
                    echo "Install failed. Retry: npm install -g freebuff"
                    exec bash -i
                }
            fi
            echo "Running Freebuff Free Quota Session inside Termux PTY..."
            freebuff || true
            exec bash -i
        """.trimIndent()
    }
}

/**
 * Automatically configures the 6 primary coding CLIs (`codex`, `claude`, `opencode`, `dsh`,
 * `cursor`, `antigravity`) inside the embedded Termux home directory when Kilo Gateway or Freebuff
 * free quotas are connected — without overwriting official account logins.
 */
object OpenagentFreeQuotaRouter {

    private const val PREFS = "openagent_free_quota_router"
    private const val KEY_CLAUDE_FREE_ROUTE = "claude_route_free_gateway"
    private const val KEY_LAST_SYNC_MS = "last_sync_ms"

    fun isClaudeFreeRoutingEnabled(context: Context): Boolean {
        val app = context.applicationContext
        val hasDirectAnthropic = OpenagentKeyVault.hasKey(app, "ANTHROPIC_API_KEY")
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_CLAUDE_FREE_ROUTE, !hasDirectAnthropic)
    }

    fun setClaudeFreeRoutingEnabled(context: Context, enabled: Boolean) {
        val app = context.applicationContext
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_CLAUDE_FREE_ROUTE, enabled).apply()
        syncAllPrimaryClis(app)
    }

    fun lastSyncMs(context: Context): Long =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getLong(KEY_LAST_SYNC_MS, 0L)

    fun isQuotaProviderLinked(context: Context): Boolean =
        OpenagentKeyVault.hasKey(context, "KILOCODE_API_KEY") ||
            OpenagentKeyVault.hasKey(context, "FREEBUFF_TOKEN") ||
            OpenagentFreeCliCatalog.hasCookieSession("https://app.kilo.ai/") ||
            OpenagentFreeCliCatalog.hasCookieSession(OpenagentFreeCliCatalog.FREEBUFF_HOME_URL)

    /**
     * Injects connected Kilo Gateway & Freebuff env vars into embedded Termux PTY sessions
     * for OpenCode, DeepSeek Harness, Codex, Claude Code, and Cursor without overriding explicit BYOK keys.
     */
    fun buildTermuxEnvExtras(context: Context): Map<String, String> {
        val app = context.applicationContext
        val out = LinkedHashMap<String, String>()
        val linked = isQuotaProviderLinked(app)
        if (linked || OpenagentKeyVault.hasKey(app, "KILOCODE_API_KEY")) {
            out["OPENAI_BASE_URL"] = OpenagentFreeCliCatalog.KILO_GATEWAY_BASE_URL
            out["KILO_GATEWAY_URL"] = OpenagentFreeCliCatalog.KILO_GATEWAY_BASE_URL
            out["KILO_MODELS_URL"] = OpenagentFreeCliCatalog.KILO_GATEWAY_MODELS_URL
        }
        if (OpenagentKeyVault.hasKey(app, "FREEBUFF_TOKEN") ||
            OpenagentFreeCliCatalog.hasCookieSession(OpenagentFreeCliCatalog.FREEBUFF_HOME_URL)
        ) {
            out["FREEBUFF_BRIDGE_ENABLED"] = "1"
        }
        return out
    }

    /**
     * Writes idempotent free-quota configuration blocks into `~/.codex/config.toml` and
     * `~/.claude/settings.json` inside the embedded Termux Linux home directory, while preserving
     * direct ChatGPT / Anthropic official logins and user customizations.
     */
    @Synchronized
    fun syncAllPrimaryClis(context: Context): Boolean = runCatching {
        val app = context.applicationContext
        val homeDir = LocalEnvironmentManager.getHomeDir(app)
        if (!homeDir.exists()) homeDir.mkdirs()

        syncCodexConfigToml(homeDir)
        syncClaudeSettingsJson(app, homeDir)

        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putLong(KEY_LAST_SYNC_MS, System.currentTimeMillis()).apply()
        true
    }.getOrDefault(false)

    private fun syncCodexConfigToml(homeDir: File) {
        val codexDir = File(homeDir, ".codex").apply { mkdirs() }
        val configFile = File(codexDir, "config.toml")
        val existing = if (configFile.exists()) configFile.readText() else ""
        val kiloBlock = """
            [model_providers.kilo]
            name = "Kilo Gateway (Free Quota)"
            base_url = "${OpenagentFreeCliCatalog.KILO_GATEWAY_BASE_URL}"
            wire_api = "responses"
            env_key = "KILOCODE_API_KEY"
        """.trimIndent()

        if (existing.contains("[model_providers.kilo]")) {
            // Update only base_url / wire_api if stale, leaving ChatGPT login and user fields intact.
            val sectionRegex = Regex(
                """\[model_providers\.kilo\][\s\S]*?(?=\n\[|\z)"""
            )
            val replaced = sectionRegex.replace(existing) { kiloBlock }
            val updated = if (replaced.endsWith("\n")) replaced else "$replaced\n"
            if (updated != existing) configFile.writeText(updated)
        } else {
            val sep = if (existing.isNotEmpty() && !existing.endsWith("\n")) "\n\n" else if (existing.isNotEmpty()) "\n" else ""
            configFile.writeText(existing + sep + kiloBlock + "\n")
        }
    }

    private fun syncClaudeSettingsJson(context: Context, homeDir: File) {
        val claudeDir = File(homeDir, ".claude").apply { mkdirs() }
        val settingsFile = File(claudeDir, "settings.json")
        val root = runCatching {
            if (settingsFile.exists()) JSONObject(settingsFile.readText()) else JSONObject()
        }.getOrElse { JSONObject() }

        val env = root.optJSONObject("env") ?: JSONObject()
        val kiloKey = OpenagentKeyVault.getKey(context, "KILOCODE_API_KEY")
        val freebuffKey = OpenagentKeyVault.getKey(context, "FREEBUFF_TOKEN")
        val directAnthropic = OpenagentKeyVault.getKey(context, "ANTHROPIC_API_KEY")
        val routeViaGateway = isClaudeFreeRoutingEnabled(context) &&
            directAnthropic == null &&
            isQuotaProviderLinked(context)

        if (routeViaGateway) {
            env.put("ANTHROPIC_BASE_URL", OpenagentFreeCliCatalog.KILO_GATEWAY_BASE_URL)
            val token = kiloKey ?: freebuffKey
            if (!token.isNullOrBlank()) {
                env.put("ANTHROPIC_AUTH_TOKEN", token)
            }
        } else if (env.optString("ANTHROPIC_BASE_URL") == OpenagentFreeCliCatalog.KILO_GATEWAY_BASE_URL) {
            env.remove("ANTHROPIC_BASE_URL")
            if (directAnthropic == null && env.optString("ANTHROPIC_AUTH_TOKEN").let { it == kiloKey || it == freebuffKey }) {
                env.remove("ANTHROPIC_AUTH_TOKEN")
            }
        }

        root.put("env", env)
        settingsFile.writeText(root.toString(2) + "\n")
    }
}
