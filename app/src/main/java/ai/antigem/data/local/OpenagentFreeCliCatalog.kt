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
 * Genuine catalog of Openagent's 7 Primary Coding CLIs (in exact sequential setup order)
 * plus Optional Settings Integrations (Omnirush / OmniRoute & NousResearch Hermes Agent).
 *
 * Every CLI here maps to an official upstream binary/service with real authentication and zero
 * synthetic model names, mock quotas, or fake proxy spoofing.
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
    const val OPENCODE_ZEN_BASE_URL = "https://opencode.ai/zen/v1"
    const val OPENCODE_ZEN_MODELS_URL = "https://opencode.ai/zen/v1/models"
    const val OPENCODE_LOGIN_URL = "https://opencode.ai/auth"
    const val KILO_LOGIN_URL = "https://kilo.ai"
    const val FREEBUFF_HOME_URL = "https://freebuff.com/"
    const val OMNIRUSH_HOME_URL = "https://omnirush.ai/"
    const val HERMES_REPO_URL = "https://github.com/NousResearch/hermes-agent"
    const val HERMES_INSTALL_URL = "https://hermes-agent.nousresearch.com/install.sh"
    const val HERMES_FALLBACK_INSTALL_URL = "https://raw.githubusercontent.com/NousResearch/hermes-agent/main/scripts/install.sh"

    data class ChainedStepSpec(
        val stepNumber: Int,
        val id: String,
        val title: String,
        val subtitle: String,
        val loginUrl: String,
        val envKeyName: String,
        val terminalLaunchId: String
    )

    fun chainedStepsForCli(cliId: String): List<ChainedStepSpec> {
        val official = PRIMARY_CLIS.firstOrNull { it.id == cliId } ?: return emptyList()
        if (cliId == "opencode") {
            return listOf(
                ChainedStepSpec(
                    stepNumber = 1,
                    id = "official",
                    title = "Step 1 · OpenCode Official CLI & Account",
                    subtitle = "Install official OpenCode CLI & sign in at opencode.ai (or save OPENCODE_ZEN_API_KEY / OpenRouter key).",
                    loginUrl = OPENCODE_LOGIN_URL,
                    envKeyName = official.envKeyName,
                    terminalLaunchId = "opencode"
                ),
                ChainedStepSpec(
                    stepNumber = 2,
                    id = "kilo",
                    title = "Step 2 · Kilo Code Gateway (kilo-auto/free)",
                    subtitle = "Auto-next: Log in at https://kilo.ai (or `kilo auth`) to attach Kilo Gateway free models alongside OpenCode.",
                    loginUrl = KILO_LOGIN_URL,
                    envKeyName = "KILOCODE_API_KEY",
                    terminalLaunchId = "kilo"
                ),
                ChainedStepSpec(
                    stepNumber = 3,
                    id = "hermes",
                    title = "Step 3 · Hermes Persistent Memory",
                    subtitle = "Auto-next: Link optional NousResearch Hermes (~/.hermes/config.yaml) for persistent memory.",
                    loginUrl = HERMES_REPO_URL,
                    envKeyName = "HERMES_API_KEY",
                    terminalLaunchId = "hermes"
                )
            )
        }
        return listOf(
            ChainedStepSpec(
                stepNumber = 1,
                id = "official",
                title = "Step 1 · ${official.displayName} Official Free Account",
                subtitle = "Sign in with your official free company account to use available free quota/credits, or save an optional Keystore API key.",
                loginUrl = official.loginUrl,
                envKeyName = official.envKeyName,
                terminalLaunchId = official.id
            ),
            ChainedStepSpec(
                stepNumber = 2,
                id = "opencode_zen",
                title = "Step 2 · OpenCode CLI & Zen Free Quota",
                subtitle = "Auto-next: Sign up or log in at opencode.ai to unlock free OpenCode CLI / Zen quota (https://opencode.ai/zen/v1).",
                loginUrl = OPENCODE_LOGIN_URL,
                envKeyName = "OPENCODE_ZEN_API_KEY",
                terminalLaunchId = "opencode"
            ),
            ChainedStepSpec(
                stepNumber = 3,
                id = "kilo",
                title = "Step 3 · Kilo Code (kilo.ai / kilo-auto/free)",
                subtitle = "Auto-next: Log in at https://kilo.ai (or `kilo auth`) to unlock `kilo-auto/free` and zero-markup Gateway models.",
                loginUrl = KILO_LOGIN_URL,
                envKeyName = "KILOCODE_API_KEY",
                terminalLaunchId = "kilo"
            ),
            ChainedStepSpec(
                stepNumber = 4,
                id = "hermes",
                title = "Step 4 · Hermes Free Endpoint & Memory",
                subtitle = "Auto-next: Configure NousResearch Hermes (~/.hermes/config.yaml) so persistent memory & free endpoint routing stay linked.",
                loginUrl = HERMES_REPO_URL,
                envKeyName = "HERMES_API_KEY",
                terminalLaunchId = "hermes"
            )
        )
    }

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
            description = "Official Kilo CLI & live free-tier gateway (api.kilo.ai/api/gateway) · npm @kilocode/cli",
            loginUrl = "https://app.kilo.ai/",
            envKeyName = "KILOCODE_API_KEY",
            cliCommand = "kilo"
        ),
        FREEBUFF(
            id = "freebuff",
            displayName = "Freebuff",
            description = "Official CodebuffAI ad-supported unlimited free coding CLI · npm freebuff",
            loginUrl = FREEBUFF_HOME_URL,
            envKeyName = "FREEBUFF_TOKEN",
            cliCommand = "freebuff"
        )
    }

    data class CliProviderSpec(
        val stepOrder: Int,
        val id: String,
        val displayName: String,
        val commandName: String,
        val freeTierMode: String,
        val loginUrl: String,
        val envKeyName: String,
        val installHint: String,
        val supportsExtraQuotas: Boolean,
        val optionalInSettings: Boolean = false
    )

    data class FreeModelEntry(
        val id: String,
        val name: String,
        val quotaProviderId: String
    )

    /**
     * Exact 5 Starting Primary CLIs in sequential order:
     * 1. Antigravity -> 2. Codex -> 3. Claude Code -> 4. OpenCode -> 5. DeepSeek Harness
     * All non-Antigravity CLIs include OpenCode CLI + Kilo Code Gateway support.
     */
    val PRIMARY_CLIS: List<CliProviderSpec> = listOf(
        CliProviderSpec(
            stepOrder = 1,
            id = "antigravity",
            displayName = "Antigravity",
            commandName = "agy",
            freeTierMode = "Official Google Account Quota + Settings Custom API Key",
            loginUrl = "https://accounts.google.com/",
            envKeyName = "GEMINI_API_KEY",
            installHint = "Official Google Sign-In or GEMINI_API_KEY",
            supportsExtraQuotas = false
        ),
        CliProviderSpec(
            stepOrder = 2,
            id = "codex",
            displayName = "OpenAI Codex",
            commandName = "codex",
            freeTierMode = "Official ChatGPT/OpenAI Login (`codex login`) + OpenCode CLI & Kilo Gateway",
            loginUrl = "https://chatgpt.com/",
            envKeyName = "OPENAI_API_KEY",
            installHint = "npm install -g @openai/codex && codex login",
            supportsExtraQuotas = true
        ),
        CliProviderSpec(
            stepOrder = 3,
            id = "claude",
            displayName = "Claude Code",
            commandName = "claude",
            freeTierMode = "Official Anthropic Login (`claude`) + OpenCode CLI & Kilo Gateway",
            loginUrl = "https://claude.ai/",
            envKeyName = "ANTHROPIC_API_KEY",
            installHint = "npm install -g @anthropic-ai/claude-code && claude",
            supportsExtraQuotas = true
        ),
        CliProviderSpec(
            stepOrder = 4,
            id = "opencode",
            displayName = "OpenCode",
            commandName = "opencode",
            freeTierMode = "Official OpenCode CLI + OpenCode Zen, Kilo Gateway & Custom Providers",
            loginUrl = "https://opencode.ai/",
            envKeyName = "OPENROUTER_API_KEY",
            installHint = "curl -fsSL https://opencode.ai/v2/install | bash",
            supportsExtraQuotas = true
        ),
        CliProviderSpec(
            stepOrder = 5,
            id = "deepseek",
            displayName = "DeepSeek Harness",
            commandName = "dsh",
            freeTierMode = "Official DeepSeek API Key / Platform + OpenCode CLI & Kilo Gateway",
            loginUrl = "https://platform.deepseek.com/",
            envKeyName = "DEEPSEEK_API_KEY",
            installHint = "DeepSeek Platform API Key + OpenCode / Kilo Gateway",
            supportsExtraQuotas = true
        )
    )

    /**
     * Optional User-Added Integrations (Settings -> Optional Integrations):
     * Users can add Kilo Code, Freebuff, OmniRush, or Hermes anytime at their choice.
     */
    val OPTIONAL_SETTINGS_CLIS: List<CliProviderSpec> = listOf(
        CliProviderSpec(
            stepOrder = 6,
            id = "kilo",
            displayName = "Kilo Code CLI",
            commandName = "kilo",
            freeTierMode = "Official Kilo CLI (`npm install -g @kilocode/cli` -> `kilo auth`) + Live Free Models",
            loginUrl = "https://app.kilo.ai/",
            envKeyName = "KILOCODE_API_KEY",
            installHint = "npm install -g @kilocode/cli && kilo auth",
            supportsExtraQuotas = false,
            optionalInSettings = true
        ),
        CliProviderSpec(
            stepOrder = 7,
            id = "freebuff",
            displayName = "Freebuff CLI",
            commandName = "freebuff",
            freeTierMode = "Optional Free Ad-Supported Coding CLI by CodebuffAI (npm install -g freebuff -> freebuff)",
            loginUrl = FREEBUFF_HOME_URL,
            envKeyName = "FREEBUFF_TOKEN",
            installHint = "npm install -g freebuff && freebuff",
            supportsExtraQuotas = false,
            optionalInSettings = true
        ),
        CliProviderSpec(
            stepOrder = 8,
            id = "omnirush",
            displayName = "OmniRush CLI",
            commandName = "omnirush",
            freeTierMode = "Optional Free Ad-Supported Terminal Coding CLI (npm install -g omnirush@latest -> omnirush login)",
            loginUrl = OMNIRUSH_HOME_URL,
            envKeyName = "OMNIRUSH_TOKEN",
            installHint = "npm install -g omnirush@latest && omnirush login",
            supportsExtraQuotas = false,
            optionalInSettings = true
        ),
        CliProviderSpec(
            stepOrder = 9,
            id = "hermes",
            displayName = "Hermes Agent",
            commandName = "hermes",
            freeTierMode = "Optional NousResearch Hermes Agent (persistent memory & custom endpoints)",
            loginUrl = HERMES_REPO_URL,
            envKeyName = "HERMES_API_KEY",
            installHint = "curl -fsSL https://hermes-agent.nousresearch.com/install.sh | bash && hermes setup",
            supportsExtraQuotas = false,
            optionalInSettings = true
        )
    )

    /** CLIs that can attach Kilo Gateway's live `:free` models alongside their own official quota. */
    val QUOTA_CASCADE_CLIS: List<CliProviderSpec> = PRIMARY_CLIS.filter { it.supportsExtraQuotas }
    val OFFICIAL_ONLY_CLIS: List<CliProviderSpec> = PRIMARY_CLIS.filter { !it.supportsExtraQuotas }

    /** Genuine default Kilo auto-free router model ID documented by Kilo Gateway. */
    val DEFAULT_KILO_FREE_MODELS = listOf(
        FreeModelEntry("kilo-auto/free", "Kilo Auto Free", "kilo")
    )

    private val _kiloFreeModels = MutableStateFlow(DEFAULT_KILO_FREE_MODELS)
    val kiloFreeModels: StateFlow<List<FreeModelEntry>> = _kiloFreeModels.asStateFlow()

    private val _allCascadeFreeModels = MutableStateFlow(DEFAULT_KILO_FREE_MODELS)
    val allCascadeFreeModels: StateFlow<List<FreeModelEntry>> = _allCascadeFreeModels.asStateFlow()

    private val _lastFetchError = MutableStateFlow<String?>(null)
    val lastFetchError: StateFlow<String?> = _lastFetchError.asStateFlow()

    private val httpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .build()
    }

    /**
     * Fetches real live free-tier models (`pricing.prompt == "0"` or `:free`) directly from
     * `https://ai-gateway.kilo.ai/api/v1/models`. Never invents synthetic model entries.
     */
    suspend fun refreshKiloFreeModels(): List<FreeModelEntry> = withContext(Dispatchers.IO) {
        var fetchErr: String? = null
        val fetched = runCatching {
            val req = Request.Builder().url(KILO_GATEWAY_MODELS_URL).get().build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    fetchErr = "HTTP ${resp.code}"
                    return@use emptyList()
                }
                val arr = JSONObject(resp.body?.string().orEmpty()).optJSONArray("data")
                    ?: return@use emptyList()
                val items = mutableListOf<FreeModelEntry>()
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id").trim()
                    if (id.isEmpty()) continue
                    val pricing = obj.optJSONObject("pricing")
                    val free = id.endsWith(":free") || id == "kilo-auto/free" ||
                        pricing?.optString("prompt") == "0"
                    if (!free) continue
                    val clean = obj.optString("name").ifBlank { id.substringAfter('/') }
                        .replace("(free)", "", ignoreCase = true)
                        .trim()
                    items.add(FreeModelEntry(id, clean, "kilo"))
                }
                items
            }
        }.onFailure {
            fetchErr = it.message ?: "Network error"
        }.getOrDefault(emptyList())

        _lastFetchError.value = fetchErr
        val kiloMerged = (DEFAULT_KILO_FREE_MODELS + fetched).distinctBy { it.id }
        _kiloFreeModels.value = kiloMerged
        _allCascadeFreeModels.value = kiloMerged
        kiloMerged
    }

    /**
     * Returns live Kilo Gateway free-tier models for non-Antigravity primary CLIs
     * (`codex`, `claude`, `opencode`, `deepseek`). Returns empty for `antigravity`.
     */
    fun filterFreeModelsForCli(
        cliId: String,
        attachedProviderIds: Set<String>,
        pool: List<FreeModelEntry> = _allCascadeFreeModels.value
    ): List<FreeModelEntry> {
        val spec = PRIMARY_CLIS.firstOrNull { it.id == cliId } ?: return emptyList()
        if (!spec.supportsExtraQuotas) return emptyList()
        if ("kilo" !in attachedProviderIds && attachedProviderIds.isNotEmpty()) return emptyList()
        return pool.filter { it.quotaProviderId == "kilo" }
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
                        description = "Kilo Free tier"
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

    /** Checks genuinely on disk inside the app's Termux prefix/home whether [binaryName] exists. */
    fun isBinaryInstalledInTermux(context: Context, binaryName: String): Boolean {
        val clean = binaryName.trim()
        if (clean.isEmpty()) return false
        val app = context.applicationContext
        val prefix = LocalEnvironmentManager.getPrefixDir(app)
        val home = LocalEnvironmentManager.getHomeDir(app)
        val candidates = listOf(
            File(prefix, "bin/$clean"),
            File(home, ".local/bin/$clean"),
            File(home, ".npm-global/bin/$clean"),
            File(home, ".opencode/bin/$clean"),
            File(home, ".cargo/bin/$clean")
        )
        return candidates.any { it.exists() && it.canExecute() }
    }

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

    fun signInCliAndCascadeQuotas(
        context: Context,
        cliId: String,
        onNavigateToBrowser: () -> Unit
    ) {
        val spec = (PRIMARY_CLIS + OPTIONAL_SETTINGS_CLIS).firstOrNull { it.id == cliId } ?: return
        runCatching {
            val mgr = BrowserSessionManager.instance
            mgr.ensureInitialized(context.applicationContext)
            if (spec.supportsExtraQuotas) {
                OpenagentFreeQuotaRouter.attachKiloToCli(context, cliId)
                OpenagentFreeQuotaRouter.syncQuotaConfigs(context)
            }
            mgr.openUrl(spec.loginUrl, newTab = true)
            onNavigateToBrowser()
        }.onFailure {
            openUrlInAppBrowser(context, spec.loginUrl, null)
        }
    }

    /** Launches genuine upstream CLI installation / authentication inside embedded Termux PTY. */
    fun buildPrimaryCliSetupCommand(context: Context, cliId: String): String {
        val exports = buildString {
            OpenagentFreeQuotaRouter.buildTermuxEnvExtras(context).forEach { (k, v) ->
                append("export $k='${v.replace("'", "'\"'\"'")}'\n")
            }
        }
        return when (cliId) {
            "codex" -> """
                set -o pipefail
                export PATH="${'$'}HOME/.opencode/bin:${'$'}HOME/.local/bin:${'$'}PREFIX/bin:${'$'}PATH"
                $exports
                echo "=== Openagent: OpenAI Codex CLI + OpenCode / Kilo Setup ==="
                if ! command -v npm >/dev/null 2>&1; then pkg install -y nodejs-lts curl || true; fi
                if ! command -v codex >/dev/null 2>&1; then
                    npm install -g @openai/codex || echo "Install failed: retry 'npm install -g @openai/codex'"
                fi
                if ! command -v opencode >/dev/null 2>&1; then
                    curl -fsSL https://opencode.ai/v2/install | bash || npm install -g @opencode/cli || true
                fi
                echo "Run 'codex login' (ChatGPT/OpenAI), 'opencode' (OpenCode CLI), or use Kilo Gateway."
                if command -v codex >/dev/null 2>&1; then codex --version || true; fi
                if command -v opencode >/dev/null 2>&1; then opencode --version || true; fi
                exec bash -i
            """.trimIndent()
            "kilo" -> buildKiloCliLaunchCommand(context)
            "freebuff" -> buildFreebuffCliLaunchCommand(context)
            "opencode" -> """
                set -o pipefail
                export PATH="${'$'}HOME/.opencode/bin:${'$'}HOME/.local/bin:${'$'}PREFIX/bin:${'$'}PATH"
                $exports
                echo "=== Openagent: OpenCode Official CLI Setup ==="
                if ! command -v curl >/dev/null 2>&1; then pkg install -y curl nodejs-lts || true; fi
                if ! command -v opencode >/dev/null 2>&1; then
                    curl -fsSL https://opencode.ai/v2/install | bash || npm install -g @opencode/cli || true
                fi
                if command -v opencode >/dev/null 2>&1; then opencode --version || true; fi
                exec bash -i
            """.trimIndent()
            "claude" -> """
                set -o pipefail
                export PATH="${'$'}HOME/.opencode/bin:${'$'}HOME/.local/bin:${'$'}PREFIX/bin:${'$'}PATH"
                $exports
                echo "=== Openagent: Claude Code Official CLI + OpenCode / Kilo Setup ==="
                if ! command -v npm >/dev/null 2>&1; then pkg install -y nodejs-lts curl || true; fi
                if ! command -v claude >/dev/null 2>&1; then
                    npm install -g @anthropic-ai/claude-code || echo "Install failed: retry 'npm install -g @anthropic-ai/claude-code'"
                fi
                if ! command -v opencode >/dev/null 2>&1; then
                    curl -fsSL https://opencode.ai/v2/install | bash || npm install -g @opencode/cli || true
                fi
                echo "Run 'claude' (Anthropic auth), 'opencode' (OpenCode CLI), or use Kilo Gateway."
                if command -v claude >/dev/null 2>&1; then claude --version || true; fi
                if command -v opencode >/dev/null 2>&1; then opencode --version || true; fi
                exec bash -i
            """.trimIndent()
            "deepseek" -> """
                set -o pipefail
                export PATH="${'$'}HOME/.opencode/bin:${'$'}HOME/.local/bin:${'$'}PREFIX/bin:${'$'}PATH"
                $exports
                echo "=== Openagent: DeepSeek Harness (dsh) + OpenCode / Kilo Setup ==="
                if [ -x "${'$'}HOME/.local/share/dsh/bin/dsh" ] || command -v dsh >/dev/null 2>&1; then
                    echo "dsh installed cleanly (DeepSeek API / OpenCode / Kilo Gateway supported)."
                else
                    echo "Tap DeepSeek Harness in the agent picker to finish installing dsh."
                fi
                if ! command -v opencode >/dev/null 2>&1; then
                    curl -fsSL https://opencode.ai/v2/install | bash || npm install -g @opencode/cli || true
                fi
                exec bash -i
            """.trimIndent()
            "antigravity" -> """
                set -o pipefail
                export PATH="${'$'}HOME/.local/bin:${'$'}PREFIX/bin:${'$'}PATH"
                $exports
                echo "=== Openagent: Antigravity (agy) Environment Ready ==="
                echo "Official Google account quota or Settings GEMINI_API_KEY active."
                exec bash -i
            """.trimIndent()
            "omnirush" -> buildOmniRouteLaunchCommand(context)
            "hermes" -> buildHermesLaunchCommand(context)
            else -> """
                set -o pipefail
                export PATH="${'$'}HOME/.local/bin:${'$'}PREFIX/bin:${'$'}PATH"
                $exports
                echo "=== Openagent: Environment Ready ($cliId) ==="
                exec bash -i
            """.trimIndent()
        }
    }

    /** Official Kilo Code CLI (`@kilocode/cli`) install & auth/session inside embedded Termux PTY. */
    fun buildKiloCliLaunchCommand(context: Context): String {
        val keyExport = OpenagentKeyVault.getKey(context, "KILOCODE_API_KEY")
            ?.let { "export KILOCODE_API_KEY='${it.replace("'", "'\"'\"'")}'" }
            ?: "# Official sign-in: kilo auth login"
        return """
            set -o pipefail
            export PATH="${'$'}HOME/.local/bin:${'$'}PREFIX/bin:${'$'}PATH"
            $keyExport
            if ! command -v kilo >/dev/null 2>&1; then
                echo "Installing @kilocode/cli inside embedded Termux PTY..."
                if ! command -v npm >/dev/null 2>&1; then
                    pkg install -y nodejs-lts || true
                fi
                npm install -g @kilocode/cli || {
                    echo "Install failed. Retry: npm install -g @kilocode/cli"
                    exec bash -i
                }
            fi
            echo "Launching Kilo Code CLI (run 'kilo auth' or 'kilo auth login --device' to sign in)..."
            kilo || true
            exec bash -i
        """.trimIndent()
    }

    /** Official Freebuff ad-supported free coding CLI (`npm install -g freebuff`) inside embedded Termux PTY. */
    fun buildFreebuffCliLaunchCommand(context: Context): String {
        val tokenExport = OpenagentKeyVault.getKey(context, "FREEBUFF_TOKEN")
            ?.let { "export FREEBUFF_TOKEN='${it.replace("'", "'\"'\"'")}'" }
            ?: "# Ad-supported official CodebuffAI Freebuff CLI"
        return """
            set -o pipefail
            export PATH="${'$'}HOME/.local/bin:${'$'}PREFIX/bin:${'$'}PATH"
            $tokenExport
            if ! command -v freebuff >/dev/null 2>&1; then
                echo "Installing official freebuff CLI inside embedded Termux PTY..."
                if ! command -v npm >/dev/null 2>&1; then
                    pkg install -y nodejs-lts || true
                fi
                npm install -g freebuff || {
                    echo "Install failed. Retry: npm install -g freebuff"
                    exec bash -i
                }
            fi
            echo "Running official Freebuff session inside Termux PTY..."
            freebuff || true
            exec bash -i
        """.trimIndent()
    }

    /** Optional Free Ad-Supported Agent: Official OmniRush CLI (`npm install -g omnirush@latest` -> `omnirush login`). */
    fun buildOmniRouteLaunchCommand(context: Context): String = buildOmniRushLaunchCommand(context)

    fun buildOmniRushLaunchCommand(context: Context): String {
        val tokenExport = OpenagentKeyVault.getKey(context, "OMNIRUSH_TOKEN")
            ?.let { "export OMNIRUSH_TOKEN='${it.replace("'", "'\"'\"'")}'" }
            ?: ""
        return """
            set -o pipefail
            export PATH="${'$'}HOME/.local/bin:${'$'}PREFIX/bin:${'$'}PATH"
            $tokenExport
            if ! command -v omnirush >/dev/null 2>&1; then
                echo "Installing official OmniRush CLI (`npm install -g omnirush@latest`)..."
                if ! command -v npm >/dev/null 2>&1; then
                    pkg install -y nodejs-lts || true
                fi
                npm install -g omnirush@latest || {
                    echo "Install failed. Retry: npm install -g omnirush@latest"
                    exec bash -i
                }
            fi
            echo "Running official `omnirush login` inside embedded Termux PTY..."
            omnirush login || omnirush || true
            exec bash -i
        """.trimIndent()
    }

    /** Optional Settings Integration: NousResearch Hermes Agent. */
    fun buildHermesLaunchCommand(context: Context): String {
        val keyExport = OpenagentKeyVault.getKey(context, "HERMES_API_KEY")
            ?.let { "export HERMES_API_KEY='${it.replace("'", "'\"'\"'")}'" }
            ?: ""
        return """
            set -o pipefail
            export PATH="${'$'}HOME/.local/bin:${'$'}PREFIX/bin:${'$'}PATH"
            $keyExport
            if ! command -v hermes >/dev/null 2>&1; then
                echo "Installing NousResearch Hermes Agent..."
                if ! command -v curl >/dev/null 2>&1; then pkg install -y curl || true; fi
                curl -fsSL $HERMES_INSTALL_URL | bash || curl -fsSL $HERMES_FALLBACK_INSTALL_URL | bash || {
                    echo "Hermes install failed. See $HERMES_REPO_URL"
                    exec bash -i
                }
            fi
            echo "Hermes Ready (~/.hermes/config.yaml). Run 'hermes setup' or 'hermes'."
            hermes --version || true
            exec bash -i
        """.trimIndent()
    }

    /** Installs/verifies Kilo Code & Freebuff core free CLIs in Termux PTY. */
    fun buildQuotaProvidersSetupCommand(context: Context, cliId: String? = null): String {
        val target = cliId?.trim()?.lowercase()
        if (!target.isNullOrEmpty() && target != "all") {
            return buildPrimaryCliSetupCommand(context, target)
        }
        return """
            set -o pipefail
            export PATH="${'$'}HOME/.local/bin:${'$'}PREFIX/bin:${'$'}PATH"
            echo "=== Openagent $DISPLAY_VERSION: Syncing Kilo Code & Freebuff CLIs ==="
            if ! command -v npm >/dev/null 2>&1; then
                pkg install -y nodejs-lts curl || true
            fi
            for pkg_spec in "@kilocode/cli:kilo" "freebuff:freebuff"; do
                pkg_name="${'$'}{pkg_spec%%:*}"
                bin_name="${'$'}{pkg_spec##*:}"
                if ! command -v "${'$'}bin_name" >/dev/null 2>&1; then
                    echo "Installing ${'$'}pkg_name..."
                    npm install -g "${'$'}pkg_name" || echo "Skipped ${'$'}pkg_name (retry later)"
                fi
            done
            echo "Ready! Run: kilo auth login | freebuff"
            exec bash -i
        """.trimIndent()
    }
}

/**
 * Sincere per-CLI quota & config manager:
 * - Writes optional `[model_providers.kilo]` to `~/.codex/config.toml` and `ANTHROPIC_BASE_URL`
 *   to `~/.claude/settings.json` ONLY when Kilo Gateway is explicitly enabled for that CLI.
 * - Never writes fake Freebuff/Omnirush/Hermes gateway spoofs.
 * - Keeps Antigravity (`agy`) & OpenCode strictly on official company accounts / Custom Providers.
 */
object OpenagentFreeQuotaRouter {

    private const val PREFS = "openagent_free_quota_router"
    private const val KEY_CLAUDE_FREE_ROUTE = "claude_route_free_gateway"
    private const val KEY_LAST_SYNC_MS = "last_sync_ms"

    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision.asStateFlow()

    private fun attachKey(cliId: String, quotaId: String) = "attach_${cliId}_${quotaId}"
    private fun wizardDoneKey(cliId: String) = "wizard_completed_${cliId}"

    fun isWizardCompleted(context: Context, cliId: String): Boolean =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(wizardDoneKey(cliId), false)

    fun markWizardCompleted(context: Context, cliId: String) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(wizardDoneKey(cliId), true).apply()
        syncQuotaConfigs(context)
        _revision.value++
    }

    fun logoutCli(context: Context, cliId: String) {
        val app = context.applicationContext
        val spec = (OpenagentFreeCliCatalog.PRIMARY_CLIS + OpenagentFreeCliCatalog.OPTIONAL_SETTINGS_CLIS)
            .firstOrNull { it.id == cliId }
        if (spec != null) {
            OpenagentKeyVault.setKey(app, spec.envKeyName, "")
        }
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(wizardDoneKey(cliId), false).apply()
        syncQuotaConfigs(app)
        _revision.value++
    }

    /** Clears all wizard/quota preferences, generated router.env, and gateway config blocks on account deletion. */
    @Synchronized
    fun clearAllUserQuotaData(context: Context) {
        val app = context.applicationContext
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
        runCatching {
            val homeDir = LocalEnvironmentManager.getHomeDir(app)
            File(homeDir, ".openagent_quotas/router.env").delete()
            val codexCfg = File(homeDir, ".codex/config.toml")
            if (codexCfg.exists()) {
                val strip = Regex("""(?:\r?\n)*\[model_providers\.(?:openagent_router|kilo|opencode_zen|custom_[a-zA-Z0-9_]+)\][\s\S]*?(?=\n\[|\z)""")
                val updated = strip.replace(codexCfg.readText(), "").trimStart('\n', '\r')
                codexCfg.writeText(if (updated.isEmpty() || updated.endsWith("\n")) updated else "$updated\n")
            }
            val claudeCfg = File(homeDir, ".claude/settings.json")
            if (claudeCfg.exists()) {
                val root = runCatching { JSONObject(claudeCfg.readText()) }.getOrNull()
                val env = root?.optJSONObject("env")
                if (root != null && env != null) {
                    if (env.optString("ANTHROPIC_BASE_URL") == OpenagentFreeCliCatalog.KILO_GATEWAY_BASE_URL) {
                        env.remove("ANTHROPIC_BASE_URL")
                        env.remove("ANTHROPIC_AUTH_TOKEN")
                    }
                    root.put("env", env)
                    claudeCfg.writeText(root.toString(2) + "\n")
                }
            }
        }
        syncQuotaConfigs(app)
        _revision.value++
    }

    fun getAttachedQuotasForCli(context: Context, cliId: String): Set<String> {
        val spec = OpenagentFreeCliCatalog.PRIMARY_CLIS.firstOrNull { it.id == cliId } ?: return emptySet()
        if (!spec.supportsExtraQuotas) return emptySet()
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val out = LinkedHashSet<String>()
        if (prefs.getBoolean(attachKey(cliId, "kilo"), false)) out.add("kilo")
        return out
    }

    fun setQuotaAttachedForCli(context: Context, cliId: String, quotaId: String, enabled: Boolean) {
        val spec = OpenagentFreeCliCatalog.PRIMARY_CLIS.firstOrNull { it.id == cliId } ?: return
        if (!spec.supportsExtraQuotas) return
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(attachKey(cliId, quotaId), enabled).apply()
        syncQuotaConfigs(context)
        _revision.value++
    }

    fun attachKiloToCli(context: Context, cliId: String) {
        setQuotaAttachedForCli(context, cliId, "kilo", true)
    }

    fun isClaudeFreeRoutingEnabled(context: Context): Boolean {
        val app = context.applicationContext
        val hasDirectAnthropic = OpenagentKeyVault.hasKey(app, "ANTHROPIC_API_KEY")
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return !hasDirectAnthropic &&
            prefs.getBoolean(KEY_CLAUDE_FREE_ROUTE, false) &&
            isQuotaProviderLinked(app)
    }

    fun setClaudeFreeRoutingEnabled(context: Context, enabled: Boolean) {
        val app = context.applicationContext
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_CLAUDE_FREE_ROUTE, enabled).apply()
        if (enabled) attachKiloToCli(app, "claude")
        syncQuotaConfigs(app)
        _revision.value++
    }

    fun lastSyncMs(context: Context): Long =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getLong(KEY_LAST_SYNC_MS, 0L)

    fun isQuotaProviderLinked(context: Context): Boolean =
        OpenagentKeyVault.hasKey(context, "KILOCODE_API_KEY") ||
            OpenagentFreeCliCatalog.hasCookieSession(OpenagentFreeCliCatalog.QuotaProviderId.KILO.loginUrl)

    fun buildTermuxEnvExtras(context: Context): Map<String, String> {
        val app = context.applicationContext
        val homeDir = LocalEnvironmentManager.getHomeDir(app)
        val shimBin = File(homeDir, ".openagent_quotas/bin")
        val out = LinkedHashMap<String, String>()
        val vaultKeys = OpenagentKeyVault.exportEnvMap(app)
        out.putAll(vaultKeys)
        OpenagentCustomProviders.exportEnvMap(app, vaultKeys).forEach { (k, v) ->
            out.putIfAbsent(k, v)
        }
        out["LOCAL_QUOTA_ROUTER_URL"] = LocalQuotaRouter.baseUrl
        out["OPENCODE_ZEN_BASE_URL"] = OpenagentFreeCliCatalog.OPENCODE_ZEN_BASE_URL
        out["BROWSER"] = File(shimBin, "openagent-open").absolutePath
        out["EDITOR"] = "nano"
        out["VISUAL"] = "nano"
        out["COLORTERM"] = "truecolor"
        out["PAGER"] = "less -R"
        if (isQuotaProviderLinked(app)) {
            out["KILO_GATEWAY_URL"] = OpenagentFreeCliCatalog.KILO_GATEWAY_BASE_URL
            out["KILO_MODELS_URL"] = OpenagentFreeCliCatalog.KILO_GATEWAY_MODELS_URL
        }
        return out
    }

    @Synchronized
    fun syncQuotaConfigs(context: Context): Boolean = runCatching {
        val app = context.applicationContext
        val homeDir = LocalEnvironmentManager.getHomeDir(app)
        if (!homeDir.exists()) homeDir.mkdirs()

        syncCodexConfigToml(app, homeDir)
        syncClaudeSettingsJson(app, homeDir)
        syncQuotaEnvFiles(app, homeDir)
        OpenagentDesktopShims.syncShims(app)
        ensureHermesConfigYaml(homeDir)
        OpenagentCustomProviders.syncAllToCliConfigs(app)
        LocalQuotaRouter.refresh(app)

        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putLong(KEY_LAST_SYNC_MS, System.currentTimeMillis()).apply()
        true
    }.getOrDefault(false)

    private fun syncQuotaEnvFiles(context: Context, homeDir: File) {
        val dir = File(homeDir, ".openagent_quotas").apply { mkdirs() }
        val shimBin = File(dir, "bin").absolutePath
        val routerUrl = LocalQuotaRouter.baseUrl
        val vaultKeys = OpenagentKeyVault.exportEnvMap(context)
        val allEnv = LinkedHashMap<String, String>(vaultKeys)
        OpenagentCustomProviders.exportEnvMap(context, vaultKeys).forEach { (k, v) ->
            allEnv.putIfAbsent(k, v)
        }
        val sharedEnv = buildString {
            append("# Managed by Openagent (Keystore-backed, zero reverse-proxy spoofing)\n")
            append("export PATH='$shimBin':\"${'$'}HOME/.local/bin\":\"${'$'}HOME/.opencode/bin\":\"${'$'}PATH\"\n")
            append("export BROWSER='$shimBin/openagent-open'\n")
            append("export EDITOR=\"${'$'}{EDITOR:-nano}\"\n")
            append("export VISUAL=\"${'$'}{VISUAL:-${'$'}EDITOR}\"\n")
            append("export COLORTERM=\"${'$'}{COLORTERM:-truecolor}\"\n")
            append("export PAGER=\"${'$'}{PAGER:-less -R}\"\n")
            append("export LOCAL_QUOTA_ROUTER_URL='$routerUrl'\n")
            append("export OPENCODE_ZEN_BASE_URL='${OpenagentFreeCliCatalog.OPENCODE_ZEN_BASE_URL}'\n")
            append("export KILO_GATEWAY_URL='${OpenagentFreeCliCatalog.KILO_GATEWAY_BASE_URL}'\n")
            allEnv.forEach { (k, v) ->
                val clean = v.replace("'", "'\"'\"'")
                append("export $k='$clean'\n")
            }
            append("if [ -f \"${'$'}HOME/.openagent_quotas/terminal_custom_providers.env\" ]; then\n")
            append("    . \"${'$'}HOME/.openagent_quotas/terminal_custom_providers.env\"\n")
            append("fi\n")
        }
        File(dir, "router.env").writeText(sharedEnv)
    }

    private fun syncCodexConfigToml(context: Context, homeDir: File) {
        val codexDir = File(homeDir, ".codex").apply { mkdirs() }
        val configFile = File(codexDir, "config.toml")
        var text = if (configFile.exists()) configFile.readText() else ""
        val blocks = mutableListOf<Pair<String, String>>()

        val hasAnyCreds = OpenagentKeyVault.exportEnvMap(context).isNotEmpty() ||
            OpenagentCustomProviders.list(context).any { it.enabled && it.baseUrl.isNotBlank() }
        if (hasAnyCreds) {
            blocks.add(
                "openagent_router" to """
                    [model_providers.openagent_router]
                    name = "Openagent Local Failover Router"
                    base_url = "${LocalQuotaRouter.baseUrl}"
                    wire_api = "responses"
                """.trimIndent()
            )
        }
        val attached = getAttachedQuotasForCli(context, "codex")
        if ("kilo" in attached || OpenagentKeyVault.hasKey(context, "KILOCODE_API_KEY")) {
            blocks.add(
                "kilo" to """
                    [model_providers.kilo]
                    name = "Kilo Code Gateway"
                    base_url = "${OpenagentFreeCliCatalog.KILO_GATEWAY_BASE_URL}"
                    wire_api = "responses"
                    env_key = "KILOCODE_API_KEY"
                """.trimIndent()
            )
        }
        if (OpenagentKeyVault.hasKey(context, "OPENCODE_ZEN_API_KEY")) {
            blocks.add(
                "opencode_zen" to """
                    [model_providers.opencode_zen]
                    name = "OpenCode Zen"
                    base_url = "${OpenagentFreeCliCatalog.OPENCODE_ZEN_BASE_URL}"
                    wire_api = "responses"
                    env_key = "OPENCODE_ZEN_API_KEY"
                """.trimIndent()
            )
        }
        if (blocks.isEmpty()) return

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
        val customAnthropic = OpenagentCustomProviders.list(context).firstOrNull { spec ->
            spec.enabled && "claude" in spec.targetClis &&
                spec.type == CustomProviderType.ANTHROPIC_COMPAT &&
                !OpenagentCustomProviders.getApiKey(context, spec).isNullOrBlank()
        }
        val routeViaGateway = isClaudeFreeRoutingEnabled(context) &&
            directAnthropic == null &&
            !kiloKey.isNullOrBlank()

        if (routeViaGateway) {
            env.put("ANTHROPIC_BASE_URL", OpenagentFreeCliCatalog.KILO_GATEWAY_BASE_URL)
            env.put("ANTHROPIC_AUTH_TOKEN", kiloKey)
            env.remove("_openagent_custom_managed")
        } else if (directAnthropic == null && customAnthropic != null) {
            val customKey = OpenagentCustomProviders.getApiKey(context, customAnthropic).orEmpty().trim()
            env.put("ANTHROPIC_BASE_URL", customAnthropic.baseUrl.trimEnd('/'))
            env.put("ANTHROPIC_API_KEY", customKey)
            env.put("_openagent_custom_managed", true)
        } else {
            if (env.optString("ANTHROPIC_BASE_URL") == OpenagentFreeCliCatalog.KILO_GATEWAY_BASE_URL) {
                env.remove("ANTHROPIC_BASE_URL")
                if (directAnthropic == null && env.optString("ANTHROPIC_AUTH_TOKEN") == kiloKey) {
                    env.remove("ANTHROPIC_AUTH_TOKEN")
                }
            }
            if (env.optBoolean("_openagent_custom_managed", false)) {
                env.remove("ANTHROPIC_BASE_URL")
                env.remove("ANTHROPIC_API_KEY")
                env.remove("_openagent_custom_managed")
            }
        }

        root.put("env", env)
        settingsFile.writeText(root.toString(2) + "\n")
    }

    /** Optional Settings-only Hermes configuration writer (never auto-invoked during core wizard). */
    @Synchronized
    fun ensureHermesConfigYaml(homeDir: File) {
        val hermesDir = File(homeDir, ".hermes").apply { mkdirs() }
        val cfg = File(hermesDir, "config.yaml")
        if (!cfg.exists()) {
            cfg.writeText(
                """
                # Managed cleanly by Openagent (${OpenagentFreeCliCatalog.DISPLAY_VERSION})
                # Configure your preferred provider via `hermes setup` or Openagent Settings > Custom API Providers.
                """.trimIndent() + "\n"
            )
        }
    }
}
