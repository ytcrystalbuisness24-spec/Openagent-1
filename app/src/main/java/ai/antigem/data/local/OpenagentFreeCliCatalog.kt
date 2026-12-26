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
 * Registry of Openagent's 6 Primary Coding CLIs and strict separation of quota rules:
 * - Antigravity & OpenCode: ONLY their original official company account quota + Settings custom API key.
 * - Codex, Claude Code, Cursor CLI, DeepSeek Harness: Official CLI company account + Settings API key
 *   + individually attached Kilo Code, Freebuff, Omnirush, and Hermes quotas with automatic multi-provider
 *   sign-in cascade inside the app browser & embedded Termux Linux PTY.
 */
object OpenagentFreeCliCatalog {

    const val COMPANY_NAME = "Hypron Technologies"
    const val DISPLAY_VERSION = "V1.0.0 Hv-beta"
    const val WEBSITE_URL = "https://website-eight-lilac-65.vercel.app/"
    const val PRIVACY_URL = "https://website-eight-lilac-65.vercel.app/privacy"
    const val TERMS_URL = "https://website-eight-lilac-65.vercel.app/terms"
    const val SUPPORT_EMAIL = "hyprontech.pvt.ltd@gmail.com"
    const val REPO_URL = "https://github.com/ytcrystalbuisness24-spec/Openagent-1"
    const val KILO_GATEWAY_BASE_URL = "https://api.kilo.ai/api/gateway"
    const val KILO_GATEWAY_MODELS_URL = "https://ai-gateway.kilo.ai/api/v1/models"
    const val FREEBUFF_HOME_URL = "https://freebuff.com/"
    const val OMNIRUSH_HOME_URL = "https://omnirush.ai/"
    const val HERMES_REPO_URL = "https://github.com/NousResearch/hermes-agent"
    const val HERMES_INSTALL_URL = "https://raw.githubusercontent.com/NousResearch/hermes-agent/main/scripts/install.sh"

    enum class QuotaProviderId(
        val id: String,
        val displayName: String,
        val description: String,
        val loginUrl: String,
        val envKeyName: String,
        val cliCommand: String
    ) {
        KILO(
            id = "kilo",
            displayName = "Kilo Code",
            description = "Kilo Gateway (api.kilo.ai/api/gateway) · npm @kilocode/cli",
            loginUrl = "https://app.kilo.ai/",
            envKeyName = "KILOCODE_API_KEY",
            cliCommand = "kilo"
        ),
        FREEBUFF(
            id = "freebuff",
            displayName = "Freebuff",
            description = "CodebuffAI free coding agent · npm freebuff",
            loginUrl = FREEBUFF_HOME_URL,
            envKeyName = "FREEBUFF_TOKEN",
            cliCommand = "freebuff"
        ),
        OMNIRUSH(
            id = "omnirush",
            displayName = "Omnirush",
            description = "OmniRush CLI & OmniRoute · npm omnirush@latest",
            loginUrl = OMNIRUSH_HOME_URL,
            envKeyName = "OMNIRUSH_TOKEN",
            cliCommand = "omnirush"
        ),
        HERMES(
            id = "hermes",
            displayName = "Hermes",
            description = "NousResearch Hermes Agent (~/.hermes/config.yaml)",
            loginUrl = "https://github.com/login",
            envKeyName = "HERMES_API_KEY",
            cliCommand = "hermes"
        )
    }

    data class CliProviderSpec(
        val id: String,
        val displayName: String,
        val commandName: String,
        val freeTierMode: String,
        val loginUrl: String,
        val envKeyName: String,
        val installHint: String,
        val supportsExtraQuotas: Boolean
    )

    data class FreeModelEntry(
        val id: String,
        val name: String,
        val quotaProviderId: String
    )

    /** Official-only vs Extra-Quota-Cascaded 6 Primary CLIs. */
    val PRIMARY_CLIS: List<CliProviderSpec> = listOf(
        CliProviderSpec(
            id = "antigravity",
            displayName = "Antigravity",
            commandName = "agy",
            freeTierMode = "Original Google Account Quota + Custom API Key only",
            loginUrl = "https://accounts.google.com/",
            envKeyName = "GEMINI_API_KEY",
            installHint = "Official Google account or Settings API Key",
            supportsExtraQuotas = false
        ),
        CliProviderSpec(
            id = "opencode",
            displayName = "OpenCode",
            commandName = "opencode",
            freeTierMode = "Original OpenCode Account Quota + Custom API Key only",
            loginUrl = "https://opencode.ai/",
            envKeyName = "OPENROUTER_API_KEY",
            installHint = "Official OpenCode login or Settings custom provider",
            supportsExtraQuotas = false
        ),
        CliProviderSpec(
            id = "codex",
            displayName = "OpenAI Codex",
            commandName = "codex",
            freeTierMode = "Official ChatGPT Login + Key + Kilo, Freebuff, Omnirush & Hermes",
            loginUrl = "https://chatgpt.com/",
            envKeyName = "OPENAI_API_KEY",
            installHint = "codex login + auto-linked 4 free quota providers",
            supportsExtraQuotas = true
        ),
        CliProviderSpec(
            id = "claude",
            displayName = "Claude Code",
            commandName = "claude",
            freeTierMode = "Official Claude Login + Key + Kilo, Freebuff, Omnirush & Hermes",
            loginUrl = "https://claude.ai/",
            envKeyName = "ANTHROPIC_API_KEY",
            installHint = "claude login + auto-linked 4 free quota providers",
            supportsExtraQuotas = true
        ),
        CliProviderSpec(
            id = "cursor",
            displayName = "Cursor CLI",
            commandName = "cursor-agent",
            freeTierMode = "Official Cursor CLI Login + Key + Kilo, Freebuff, Omnirush & Hermes",
            loginUrl = "https://cursor.com/dashboard",
            envKeyName = "CURSOR_API_KEY",
            installHint = "curl -fsSL https://cursor.com/install | bash",
            supportsExtraQuotas = true
        ),
        CliProviderSpec(
            id = "deepseek",
            displayName = "DeepSeek Harness",
            commandName = "dsh",
            freeTierMode = "Official DeepSeek Login + Key + Kilo, Freebuff, Omnirush & Hermes",
            loginUrl = "https://platform.deepseek.com/",
            envKeyName = "DEEPSEEK_API_KEY",
            installHint = "DeepSeek account + auto-linked 4 free quota providers",
            supportsExtraQuotas = true
        )
    )

    val QUOTA_CASCADE_CLIS: List<CliProviderSpec> = PRIMARY_CLIS.filter { it.supportsExtraQuotas }
    val OFFICIAL_ONLY_CLIS: List<CliProviderSpec> = PRIMARY_CLIS.filter { !it.supportsExtraQuotas }

    val DEFAULT_KILO_FREE_MODELS = listOf(
        FreeModelEntry("kilo-auto/free", "Kilo Auto Free", "kilo"),
        FreeModelEntry("nvidia/nemotron-3.5-lightning", "Nemotron 3.5 Lightning", "kilo"),
        FreeModelEntry("upstage/solar-mini-4-5-free", "Solar Mini 4.5", "kilo"),
        FreeModelEntry("nvidia/nemotron-3.5-super-vl:free", "Nemotron 3.5 Super VL", "kilo"),
        FreeModelEntry("prime-intellect/intellect-4:free", "Intellect 4", "kilo")
    )

    val DEFAULT_FREEBUFF_MODELS = listOf(
        FreeModelEntry("freebuff/auto-free", "Freebuff Auto", "freebuff")
    )

    val DEFAULT_OMNIRUSH_MODELS = listOf(
        FreeModelEntry("omnirush/gpt-6-astra", "Omnirush GPT-6 Astra", "omnirush"),
        FreeModelEntry("omnirush/gpt-6.1-sol", "Omnirush GPT-6.1 Sol", "omnirush")
    )

    val DEFAULT_HERMES_MODELS = listOf(
        FreeModelEntry("hermes/nous-hermes-3", "Hermes Agent Auto", "hermes")
    )

    private val _kiloFreeModels = MutableStateFlow(DEFAULT_KILO_FREE_MODELS)
    val kiloFreeModels: StateFlow<List<FreeModelEntry>> = _kiloFreeModels.asStateFlow()

    private val _allCascadeFreeModels = MutableStateFlow(
        DEFAULT_KILO_FREE_MODELS + DEFAULT_FREEBUFF_MODELS + DEFAULT_OMNIRUSH_MODELS + DEFAULT_HERMES_MODELS
    )
    val allCascadeFreeModels: StateFlow<List<FreeModelEntry>> = _allCascadeFreeModels.asStateFlow()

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
                    items.add(FreeModelEntry(id, clean, "kilo"))
                    if (items.size >= 30) break
                }
                items
            }
        }.getOrDefault(emptyList())

        val kiloMerged = (DEFAULT_KILO_FREE_MODELS + fetched).distinctBy { it.id }
        _kiloFreeModels.value = kiloMerged
        val combined = (kiloMerged + DEFAULT_FREEBUFF_MODELS + DEFAULT_OMNIRUSH_MODELS + DEFAULT_HERMES_MODELS)
            .distinctBy { it.id }
        _allCascadeFreeModels.value = combined
        combined
    }

    /**
     * Returns free-tier models ONLY for CLIs that support the 4 connected quota providers
     * (Codex, Claude Code, Cursor CLI, DeepSeek Harness). Always returns empty for
     * Antigravity and OpenCode so they stay strictly on their official accounts + custom keys.
     */
    fun filterFreeModelsForCli(
        cliId: String,
        attachedProviderIds: Set<String>,
        pool: List<FreeModelEntry> = _allCascadeFreeModels.value
    ): List<FreeModelEntry> {
        val spec = PRIMARY_CLIS.firstOrNull { it.id == cliId } ?: return emptyList()
        if (!spec.supportsExtraQuotas) return emptyList()
        val activeIds = attachedProviderIds.ifEmpty {
            QuotaProviderId.entries.map { it.id }.toSet()
        }
        return pool.filter { it.quotaProviderId in activeIds }
    }

    fun freeModelsForCli(
        context: Context,
        cliId: String,
        pool: List<FreeModelEntry> = _allCascadeFreeModels.value
    ): List<FreeModelEntry> {
        val spec = PRIMARY_CLIS.firstOrNull { it.id == cliId } ?: return emptyList()
        if (!spec.supportsExtraQuotas) return emptyList()
        return filterFreeModelsForCli(
            cliId = cliId,
            attachedProviderIds = OpenagentFreeQuotaRouter.getAttachedQuotasForCli(context, cliId),
            pool = pool
        )
    }

    /**
     * Merges a CLI's official models with its allowed extra free models into a clean
     * deduplicated list for the vertical models-only selector.
     */
    fun mergeModelsForPicker(
        officialModels: List<AiModel>,
        extraFreeModels: List<FreeModelEntry>
    ): List<AiModel> {
        val seen = HashSet<String>(officialModels.size + extraFreeModels.size)
        val merged = ArrayList<AiModel>(officialModels.size + extraFreeModels.size)
        officialModels.forEach { m ->
            if (seen.add(m.id)) merged.add(m)
        }
        extraFreeModels.forEach { f ->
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

    /**
     * When a user signs in for Codex, Claude Code, Cursor, or DeepSeek Harness, automatically opens
     * that CLI's company login PLUS the 4 free quota providers (Kilo Code, Freebuff, Omnirush, Hermes)
     * inside Openagent's shared CookieManager browser AND binds them to that CLI's account profile.
     * For Antigravity & OpenCode, opens ONLY their official login.
     */
    fun signInCliAndCascadeQuotas(
        context: Context,
        cliId: String,
        onNavigateToBrowser: () -> Unit
    ) {
        val spec = PRIMARY_CLIS.firstOrNull { it.id == cliId } ?: return
        runCatching {
            val mgr = BrowserSessionManager.instance
            mgr.ensureInitialized(context.applicationContext)
            if (spec.supportsExtraQuotas) {
                OpenagentFreeQuotaRouter.attachAllFourQuotasToCli(context, cliId)
                OpenagentFreeQuotaRouter.syncQuotaConfigs(context)
                QuotaProviderId.entries.forEach { q ->
                    mgr.openUrl(q.loginUrl, newTab = true)
                }
            }
            mgr.openUrl(spec.loginUrl, newTab = true)
            onNavigateToBrowser()
        }.onFailure {
            openUrlInAppBrowser(context, spec.loginUrl, null)
        }
    }

    fun openAllQuotaSignInsForCascadeClis(
        context: Context,
        onNavigateToBrowser: () -> Unit
    ) {
        runCatching {
            QUOTA_CASCADE_CLIS.forEach { OpenagentFreeQuotaRouter.attachAllFourQuotasToCli(context, it.id) }
            OpenagentFreeQuotaRouter.syncQuotaConfigs(context)
            val mgr = BrowserSessionManager.instance
            mgr.ensureInitialized(context.applicationContext)
            QuotaProviderId.entries.forEach { q -> mgr.openUrl(q.loginUrl, newTab = true) }
            QUOTA_CASCADE_CLIS.forEach { c -> mgr.openUrl(c.loginUrl, newTab = true) }
            onNavigateToBrowser()
        }.onFailure {
            openUrlInAppBrowser(context, WEBSITE_URL, null)
        }
    }

    /** Installs & runs Kilo Code, Freebuff, Omnirush, and Hermes login/sync inside embedded Termux PTY. */
    fun buildQuotaProvidersSetupCommand(context: Context, cliId: String? = null): String {
        val exports = buildString {
            OpenagentFreeQuotaRouter.buildTermuxEnvExtras(context).forEach { (k, v) ->
                append("export $k='${v.replace("'", "'\"'\"'")}'\n")
            }
        }
        val label = cliId ?: "Codex/Claude/Cursor/DeepSeek"
        return """
            set -o pipefail
            export PATH="${'$'}HOME/.local/bin:${'$'}PREFIX/bin:${'$'}PATH"
            $exports
            echo "=== Openagent $DISPLAY_VERSION: Syncing Free Quotas for $label ==="
            if ! command -v npm >/dev/null 2>&1; then
                pkg install -y nodejs-lts curl || true
            fi
            for pkg_spec in "@kilocode/cli:kilo" "freebuff:freebuff" "omnirush@latest:omnirush"; do
                pkg_name="${'$'}{pkg_spec%%:*}"
                bin_name="${'$'}{pkg_spec##*:}"
                if ! command -v "${'$'}bin_name" >/dev/null 2>&1; then
                    echo "Installing ${'$'}pkg_name..."
                    npm install -g "${'$'}pkg_name" || echo "Skipped ${'$'}pkg_name (retry later)"
                fi
            done
            if ! command -v hermes >/dev/null 2>&1; then
                echo "Installing NousResearch Hermes Agent..."
                curl -fsSL $HERMES_INSTALL_URL | bash || echo "Hermes setup skipped (retry later)"
            fi
            echo "Ready! Run: kilo | freebuff | omnirush login | hermes setup"
            exec bash -i
        """.trimIndent()
    }

    /** Freebuff CLI session inside embedded Termux Linux PTY. */
    fun buildFreebuffCliLaunchCommand(context: Context): String {
        val tokenExport = OpenagentKeyVault.getKey(context, "FREEBUFF_TOKEN")
            ?.let { "export FREEBUFF_TOKEN='${it.replace("'", "'\"'\"'")}'" }
            ?: "# Sign in with 'freebuff login' or Unified Browser"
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
 * Per-CLI manager binding Kilo Code, Freebuff, Omnirush, and Hermes individually to
 * Codex, Claude Code, Cursor CLI, and DeepSeek Harness (leaving Antigravity & OpenCode strictly separate).
 */
object OpenagentFreeQuotaRouter {

    private const val PREFS = "openagent_free_quota_router"
    private const val KEY_CLAUDE_FREE_ROUTE = "claude_route_free_gateway"
    private const val KEY_LAST_SYNC_MS = "last_sync_ms"

    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision.asStateFlow()

    private fun attachKey(cliId: String, quotaId: String) = "attach_${cliId}_${quotaId}"

    fun getAttachedQuotasForCli(context: Context, cliId: String): Set<String> {
        val spec = OpenagentFreeCliCatalog.PRIMARY_CLIS.firstOrNull { it.id == cliId } ?: return emptySet()
        if (!spec.supportsExtraQuotas) return emptySet()
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return OpenagentFreeCliCatalog.QuotaProviderId.entries
            .filter { prefs.getBoolean(attachKey(cliId, it.id), true) }
            .mapTo(LinkedHashSet()) { it.id }
    }

    fun setQuotaAttachedForCli(context: Context, cliId: String, quotaId: String, enabled: Boolean) {
        val spec = OpenagentFreeCliCatalog.PRIMARY_CLIS.firstOrNull { it.id == cliId } ?: return
        if (!spec.supportsExtraQuotas) return
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(attachKey(cliId, quotaId), enabled).apply()
        syncQuotaConfigs(context)
        _revision.value++
    }

    fun attachAllFourQuotasToCli(context: Context, cliId: String) {
        val spec = OpenagentFreeCliCatalog.PRIMARY_CLIS.firstOrNull { it.id == cliId } ?: return
        if (!spec.supportsExtraQuotas) return
        val editor = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
        OpenagentFreeCliCatalog.QuotaProviderId.entries.forEach { q ->
            editor.putBoolean(attachKey(cliId, q.id), true)
        }
        editor.apply()
        _revision.value++
    }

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
        syncQuotaConfigs(app)
        _revision.value++
    }

    fun lastSyncMs(context: Context): Long =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getLong(KEY_LAST_SYNC_MS, 0L)

    fun isQuotaProviderLinked(context: Context): Boolean =
        OpenagentFreeCliCatalog.QuotaProviderId.entries.any { q ->
            OpenagentKeyVault.hasKey(context, q.envKeyName) ||
                OpenagentFreeCliCatalog.hasCookieSession(q.loginUrl)
        }

    /**
     * Termux PTY environment extras for Codex, Claude, Cursor, and DeepSeek Harness.
     * Antigravity (`agy`) & OpenCode keep their own native company auth / custom Settings keys untouched.
     */
    fun buildTermuxEnvExtras(context: Context): Map<String, String> {
        val app = context.applicationContext
        val out = LinkedHashMap<String, String>()
        if (OpenagentKeyVault.hasKey(app, "KILOCODE_API_KEY") ||
            OpenagentFreeCliCatalog.hasCookieSession(OpenagentFreeCliCatalog.QuotaProviderId.KILO.loginUrl)
        ) {
            out["OPENAI_BASE_URL"] = OpenagentFreeCliCatalog.KILO_GATEWAY_BASE_URL
            out["KILO_GATEWAY_URL"] = OpenagentFreeCliCatalog.KILO_GATEWAY_BASE_URL
            out["KILO_MODELS_URL"] = OpenagentFreeCliCatalog.KILO_GATEWAY_MODELS_URL
        }
        if (OpenagentKeyVault.hasKey(app, "FREEBUFF_TOKEN") ||
            OpenagentFreeCliCatalog.hasCookieSession(OpenagentFreeCliCatalog.FREEBUFF_HOME_URL)
        ) {
            out["FREEBUFF_BRIDGE_ENABLED"] = "1"
        }
        if (OpenagentKeyVault.hasKey(app, "OMNIRUSH_TOKEN") ||
            OpenagentFreeCliCatalog.hasCookieSession(OpenagentFreeCliCatalog.OMNIRUSH_HOME_URL)
        ) {
            out["OMNIRUSH_BRIDGE_ENABLED"] = "1"
            out["OMNIROUTE_URL"] = "http://127.0.0.1:20128/v1"
        }
        if (OpenagentKeyVault.hasKey(app, "HERMES_API_KEY") ||
            OpenagentFreeCliCatalog.hasCookieSession("https://github.com/login")
        ) {
            out["HERMES_HOME"] = "\$HOME/.hermes"
        }
        return out
    }

    /**
     * Configures ~/.codex/config.toml (Kilo, Omnirush/OmniRoute, Hermes), ~/.claude/settings.json,
     * ~/.hermes/config.yaml, and per-CLI quota profiles inside ~/.openagent_quotas/.
     * Never writes into Antigravity or OpenCode official accounts.
     */
    @Synchronized
    fun syncQuotaConfigs(context: Context): Boolean = runCatching {
        val app = context.applicationContext
        val homeDir = LocalEnvironmentManager.getHomeDir(app)
        if (!homeDir.exists()) homeDir.mkdirs()

        syncCodexConfigToml(app, homeDir)
        syncClaudeSettingsJson(app, homeDir)
        syncHermesConfigYaml(homeDir)
        syncPerCliQuotaManifests(app, homeDir)

        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putLong(KEY_LAST_SYNC_MS, System.currentTimeMillis()).apply()
        true
    }.getOrDefault(false)

    private fun syncCodexConfigToml(context: Context, homeDir: File) {
        val codexDir = File(homeDir, ".codex").apply { mkdirs() }
        val configFile = File(codexDir, "config.toml")
        var text = if (configFile.exists()) configFile.readText() else ""
        val attached = getAttachedQuotasForCli(context, "codex")

        val blocks = listOfNotNull(
            if ("kilo" in attached) {
                "kilo" to """
                    [model_providers.kilo]
                    name = "Kilo Code Gateway"
                    base_url = "${OpenagentFreeCliCatalog.KILO_GATEWAY_BASE_URL}"
                    wire_api = "responses"
                    env_key = "KILOCODE_API_KEY"
                """.trimIndent()
            } else null,
            if ("omnirush" in attached) {
                "omnirush" to """
                    [model_providers.omnirush]
                    name = "Omnirush / OmniRoute"
                    base_url = "http://127.0.0.1:20128/v1"
                    wire_api = "responses"
                    env_key = "OMNIRUSH_TOKEN"
                """.trimIndent()
            } else null,
            if ("hermes" in attached) {
                "hermes" to """
                    [model_providers.hermes]
                    name = "Hermes Agent Gateway"
                    base_url = "${OpenagentFreeCliCatalog.KILO_GATEWAY_BASE_URL}"
                    wire_api = "responses"
                    env_key = "HERMES_API_KEY"
                """.trimIndent()
            } else null
        )

        blocks.forEach { (id, block) ->
            val header = "[model_providers.$id]"
            if (text.contains(header)) {
                val regex = Regex("""\[model_providers\.$id\][\s\S]*?(?=\n\[|\z)""")
                val replaced = regex.replace(text) { block }
                text = if (replaced.endsWith("\n")) replaced else "$replaced\n"
            } else {
                val sep = if (text.isNotEmpty() && !text.endsWith("\n")) "\n\n" else if (text.isNotEmpty()) "\n" else ""
                text = text + sep + block + "\n"
            }
        }
        configFile.writeText(if (text.isEmpty() || text.endsWith("\n")) text else "$text\n")
    }

    private fun syncClaudeSettingsJson(context: Context, homeDir: File) {
        val claudeDir = File(homeDir, ".claude").apply { mkdirs() }
        val settingsFile = File(claudeDir, "settings.json")
        val root = runCatching {
            if (settingsFile.exists()) JSONObject(settingsFile.readText()) else JSONObject()
        }.getOrElse { JSONObject() }

        val env = root.optJSONObject("env") ?: JSONObject()
        val kiloKey = OpenagentKeyVault.getKey(context, "KILOCODE_API_KEY")
        val directAnthropic = OpenagentKeyVault.getKey(context, "ANTHROPIC_API_KEY")
        val attached = getAttachedQuotasForCli(context, "claude")
        val routeViaGateway = isClaudeFreeRoutingEnabled(context) &&
            directAnthropic == null &&
            ("kilo" in attached || "freebuff" in attached || "omnirush" in attached || "hermes" in attached) &&
            isQuotaProviderLinked(context)

        if (routeViaGateway) {
            env.put("ANTHROPIC_BASE_URL", OpenagentFreeCliCatalog.KILO_GATEWAY_BASE_URL)
            if (!kiloKey.isNullOrBlank()) {
                env.put("ANTHROPIC_AUTH_TOKEN", kiloKey)
            }
        } else if (env.optString("ANTHROPIC_BASE_URL") == OpenagentFreeCliCatalog.KILO_GATEWAY_BASE_URL) {
            env.remove("ANTHROPIC_BASE_URL")
            if (directAnthropic == null && env.optString("ANTHROPIC_AUTH_TOKEN") == kiloKey) {
                env.remove("ANTHROPIC_AUTH_TOKEN")
            }
        }

        root.put("env", env)
        settingsFile.writeText(root.toString(2) + "\n")
    }

    private fun syncHermesConfigYaml(homeDir: File) {
        val hermesDir = File(homeDir, ".hermes").apply { mkdirs() }
        val cfg = File(hermesDir, "config.yaml")
        if (!cfg.exists()) {
            cfg.writeText(
                """
                # Managed cleanly by Openagent (${OpenagentFreeCliCatalog.DISPLAY_VERSION})
                model:
                  provider: openrouter
                  base_url: ${OpenagentFreeCliCatalog.KILO_GATEWAY_BASE_URL}
                """.trimIndent() + "\n"
            )
        }
    }

    private fun syncPerCliQuotaManifests(context: Context, homeDir: File) {
        val dir = File(homeDir, ".openagent_quotas").apply { mkdirs() }
        OpenagentFreeCliCatalog.QUOTA_CASCADE_CLIS.forEach { cli ->
            val attached = getAttachedQuotasForCli(context, cli.id)
            val json = JSONObject().apply {
                put("cli", cli.id)
                put("command", cli.commandName)
                put("quotas", org.json.JSONArray(attached.toList()))
                put("kilo_gateway", OpenagentFreeCliCatalog.KILO_GATEWAY_BASE_URL)
                put("omnirush_home", OpenagentFreeCliCatalog.OMNIRUSH_HOME_URL)
                put("hermes_repo", OpenagentFreeCliCatalog.HERMES_REPO_URL)
                put("freebuff_home", OpenagentFreeCliCatalog.FREEBUFF_HOME_URL)
            }
            File(dir, "${cli.id}.json").writeText(json.toString(2) + "\n")
        }
    }
}
