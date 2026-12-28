package ai.antigem.data.local

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import java.io.File

/**
 * Brand & official metadata catalog for Openagent.
 * Keeps original CLI behavior clean so each agent runs natively with its own official auth or
 * user-configured Custom API Providers.
 */
data class PrimaryCliSpec(
    val id: String,
    val displayName: String,
    val commandName: String,
    val envKeyName: String,
    val loginUrl: String,
    val compatibilityLabel: String = "Compatible third-party AI workspace / BYOK client"
)

object OpenagentFreeCliCatalog {

    const val COMPANY_NAME = "Hypron Technologies"
    const val DISPLAY_VERSION = "v1.0.0"
    const val WEBSITE_URL = "https://website-eight-lilac-65.vercel.app/"
    const val COMMANDS_URL = "https://website-eight-lilac-65.vercel.app/commands"
    const val PRIVACY_URL = "https://website-eight-lilac-65.vercel.app/privacy"
    const val TERMS_URL = "https://website-eight-lilac-65.vercel.app/terms"
    const val SUPPORT_EMAIL = "hyprontech.pvt.ltd@gmail.com"
    const val REPO_URL = "https://github.com/ytcrystalbuisness24-spec/Openagent-1"

    val PRIMARY_CLIS: List<PrimaryCliSpec> = listOf(
        PrimaryCliSpec("agy", "Opengravity Workspace", "agy", "OPENAGENT_UNIVERSAL_API_KEY", "https://accounts.google.com"),
        PrimaryCliSpec("codex", "OpenX Compatible CLI", "codex", "OPENAI_API_KEY", "https://chatgpt.com"),
        PrimaryCliSpec("claude", "OpenCode Compatible CLI", "claude", "ANTHROPIC_API_KEY", "https://claude.ai"),
        PrimaryCliSpec("opencode", "OpenForge CLI", "opencode", "OPENCODE_API_KEY", "https://opencode.ai"),
        PrimaryCliSpec("dsh", "OpenSeek Harness CLI", "dsh", "DEEPSEEK_API_KEY", "https://platform.deepseek.com")
    )

    fun isBinaryInstalledInTermux(context: Context, commandName: String): Boolean {
        val clean = commandName.trim()
        if (clean.isEmpty()) return false
        val prefixBin = File(LocalEnvironmentManager.getBinDir(context), clean)
        val homeDir = LocalEnvironmentManager.getHomeDir(context)
        val candidates = listOf(
            prefixBin,
            File(homeDir, ".local/bin/$clean"),
            File(homeDir, ".opencode/bin/$clean"),
            File(homeDir, ".npm-global/bin/$clean"),
            File(homeDir, ".local/share/pnpm/$clean")
        )
        return candidates.any { it.exists() }
    }

    fun openUrlInAppBrowser(context: Context, url: String, onNavigateToBrowser: (() -> Unit)? = null) {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return
        if (onNavigateToBrowser != null) {
            onNavigateToBrowser()
        }
        val uri = runCatching { Uri.parse(trimmed) }.getOrNull() ?: return
        runCatching {
            val customTabs = CustomTabsIntent.Builder().setShowTitle(true).build()
            if (context !is android.app.Activity) {
                customTabs.intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            customTabs.launchUrl(context, uri)
        }.onFailure {
            runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
    }
}
