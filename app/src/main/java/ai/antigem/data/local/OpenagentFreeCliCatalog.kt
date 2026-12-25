package ai.antigem.data.local

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.CookieManager
import androidx.browser.customtabs.CustomTabsIntent
import ai.antigem.ui.browser.BrowserSessionManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Registry of all original coding CLIs, official WebView sign-in providers, and free-tier
 * Kilo Code / Freebuff integrations supported inside Openagent.
 */
object OpenagentFreeCliCatalog {

    const val WEBSITE_URL = "https://website-eight-lilac-65.vercel.app/"
    const val PRIVACY_URL = "https://website-eight-lilac-65.vercel.app/privacy"
    const val TERMS_URL = "https://website-eight-lilac-65.vercel.app/terms"
    const val SUPPORT_EMAIL = "support@hyprontechnologies.com"
    const val REPO_URL = "https://github.com/ytcrystalbuisness24-spec/Openagent-1"
    const val KILO_GATEWAY_MODELS_URL = "https://ai-gateway.kilo.ai/api/v1/models"

    data class CliProviderSpec(
        val id: String,
        val displayName: String,
        val commandName: String,
        val freeTierMode: String,
        val loginUrl: String,
        val envKeyName: String,
        val installHint: String
    )

    data class FreeModelEntry(
        val id: String,
        val name: String,
        val provider: String
    )

    val PROVIDERS: List<CliProviderSpec> = listOf(
        CliProviderSpec(
            id = "antigravity",
            displayName = "Antigravity CLI",
            commandName = "agy",
            freeTierMode = "Google Official Free Tier / BYOK",
            loginUrl = "https://accounts.google.com/",
            envKeyName = "GEMINI_API_KEY",
            installHint = "Built-in hub or GEMINI_API_KEY"
        ),
        CliProviderSpec(
            id = "codex",
            displayName = "OpenAI Codex CLI",
            commandName = "codex",
            freeTierMode = "ChatGPT Free/Plus OAuth or API Key",
            loginUrl = "https://chatgpt.com/",
            envKeyName = "OPENAI_API_KEY",
            installHint = "Built-in Codex setup or codex login"
        ),
        CliProviderSpec(
            id = "claude",
            displayName = "Claude Code",
            commandName = "claude",
            freeTierMode = "Claude.ai OAuth or Anthropic API Key",
            loginUrl = "https://claude.ai/",
            envKeyName = "ANTHROPIC_API_KEY",
            installHint = "Built-in Claude setup or claude login"
        ),
        CliProviderSpec(
            id = "cursor",
            displayName = "Cursor CLI (Official)",
            commandName = "cursor-agent",
            freeTierMode = "Cursor Official Free Quota or CURSOR_API_KEY",
            loginUrl = "https://cursor.com/dashboard",
            envKeyName = "CURSOR_API_KEY",
            installHint = "curl -fsSL https://cursor.com/install | bash"
        ),
        CliProviderSpec(
            id = "opencode",
            displayName = "OpenCode",
            commandName = "opencode",
            freeTierMode = "OpenCode Free Tier & Custom Providers",
            loginUrl = "https://opencode.ai/",
            envKeyName = "OPENROUTER_API_KEY",
            installHint = "Built-in OpenCode agent & providers"
        ),
        CliProviderSpec(
            id = "deepseek",
            displayName = "DeepSeek Harness",
            commandName = "dsh",
            freeTierMode = "DeepSeek / OpenRouter Free & API Key",
            loginUrl = "https://platform.deepseek.com/",
            envKeyName = "DEEPSEEK_API_KEY",
            installHint = "Built-in DeepSeek Harness (@deepseek-ai/dsh)"
        ),
        CliProviderSpec(
            id = "kilo",
            displayName = "Kilo Code (@kilocode/cli)",
            commandName = "kilo",
            freeTierMode = "Official Kilo Free Gateway (kilo-auto/free) + BYOK",
            loginUrl = "https://app.kilo.ai/",
            envKeyName = "KILOCODE_API_KEY",
            installHint = "npm install -g @kilocode/cli"
        ),
        CliProviderSpec(
            id = "freebuff",
            displayName = "Freebuff CLI (CodebuffAI)",
            commandName = "freebuff",
            freeTierMode = "Ad-Supported Interactive Free Terminal Agent",
            loginUrl = "https://freebuff.com/",
            envKeyName = "FREEBUFF_TOKEN",
            installHint = "npm install -g freebuff"
        ),
        CliProviderSpec(
            id = "github",
            displayName = "GitHub Account & Repos",
            commandName = "gh",
            freeTierMode = "Official GitHub OAuth / Token",
            loginUrl = "https://github.com/login",
            envKeyName = "GITHUB_TOKEN",
            installHint = "gh auth login or Settings -> GitHub"
        )
    )

    val DEFAULT_KILO_FREE_MODELS = listOf(
        FreeModelEntry("kilo-auto/free", "Kilo Code Auto (Free)", "Kilo Gateway"),
        FreeModelEntry("nvidia/nemotron-3.5-lightning", "Nemotron 3.5 Lightning (Free)", "NVIDIA"),
        FreeModelEntry("upstage/solar-mini-4-5-free", "Solar Mini 4.5 (Free)", "Upstage"),
        FreeModelEntry("nvidia/nemotron-3.5-super-vl:free", "Nemotron 3.5 Super VL (Free)", "NVIDIA"),
        FreeModelEntry("prime-intellect/intellect-4:free", "Intellect 4 (Free)", "Prime Intellect")
    )

    private val _kiloFreeModels = MutableStateFlow(DEFAULT_KILO_FREE_MODELS)
    val kiloFreeModels: StateFlow<List<FreeModelEntry>> = _kiloFreeModels.asStateFlow()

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
                        .removeSuffix("(free)").trim()
                    val owner = id.substringBefore('/', "Kilo")
                    items.add(FreeModelEntry(id, "$clean (Free)", owner))
                    if (items.size >= 24) break
                }
                items
            }
        }.getOrDefault(emptyList())

        val merged = (DEFAULT_KILO_FREE_MODELS + fetched)
            .distinctBy { it.id }
        _kiloFreeModels.value = merged
        merged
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
            val mgr = BrowserSessionManager.instance
            mgr.ensureInitialized(context.applicationContext)
            PROVIDERS.forEach { p ->
                mgr.openUrl(p.loginUrl, newTab = true)
            }
            onNavigateToBrowser()
        }.onFailure {
            openUrlInAppBrowser(context, WEBSITE_URL, null)
        }
    }

    fun buildKiloCliLaunchCommand(context: Context): String {
        val keyExport = OpenagentKeyVault.getKey(context, "KILOCODE_API_KEY")
            ?.let { "export KILOCODE_API_KEY='${it.replace("'", "'\"'\"'")}'" }
            ?: "# Using official Kilo Free Gateway / kilo login session"
        return """
            set -o pipefail
            export PATH="${'$'}HOME/.local/bin:${'$'}PREFIX/bin:${'$'}PATH"
            $keyExport
            if ! command -v kilo >/dev/null 2>&1; then
                echo "Installing @kilocode/cli (Kilo Code)..."
                if ! command -v npm >/dev/null 2>&1; then
                    pkg install -y nodejs-lts || true
                fi
                npm install -g @kilocode/cli || {
                    echo "Install failed. Try: npm install -g @kilocode/cli"
                    exec bash -i
                }
            fi
            echo "Launching Kilo Code CLI (tip: use /models and pick free, or kilo run --auto -m kilo-auto/free)"
            kilo || true
            exec bash -i
        """.trimIndent()
    }

    fun buildFreebuffCliLaunchCommand(): String = """
        set -o pipefail
        export PATH="${'$'}HOME/.local/bin:${'$'}PREFIX/bin:${'$'}PATH"
        if ! command -v freebuff >/dev/null 2>&1; then
            echo "Installing Freebuff CLI (CodebuffAI/freebuff)..."
            if ! command -v npm >/dev/null 2>&1; then
                pkg install -y nodejs-lts || true
            fi
            npm install -g freebuff || {
                echo "Install failed. Try: npm install -g freebuff"
                exec bash -i
            }
        fi
        echo "Launching Freebuff free coding TUI (run 'freebuff login' if prompted)..."
        freebuff || true
        exec bash -i
    """.trimIndent()
}
