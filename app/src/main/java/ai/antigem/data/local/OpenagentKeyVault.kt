package ai.antigem.data.local

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Zero-bloat AES-256-GCM Android Keystore API Key Vault for optional BYOK, custom providers,
 * and CLI quota credentials.
 */
object OpenagentKeyVault {

    private const val TAG = "OpenagentKeyVault"
    private const val BASE_PREFS_NAME = "openagent_byok_vault"
    private const val KEY_ALIAS = "openagent_vault_aes256"
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"

    @Volatile private var activeUid: String? = null

    internal fun prefsNameForUser(uid: String?): String {
        val clean = uid?.trim()?.replace(Regex("[^A-Za-z0-9_-]"), "_").orEmpty()
        return if (clean.isEmpty()) BASE_PREFS_NAME else "${BASE_PREFS_NAME}_u_$clean"
    }

    private fun currentPrefsName(): String = prefsNameForUser(activeUid)

    @Synchronized
    fun setActiveUserScope(uid: String?) {
        val normalized = uid?.trim()?.takeIf { it.isNotEmpty() }
        if (activeUid != normalized) {
            activeUid = normalized
            _revision.value++
        }
    }

    val SUPPORTED_KEYS = listOf(
        "OPENAI_API_KEY" to "OpenAI Codex CLI",
        "ANTHROPIC_API_KEY" to "Claude Code",
        "DEEPSEEK_API_KEY" to "DeepSeek Harness",
        "GEMINI_API_KEY" to "Antigravity / Gemini (Official Custom Key)",
        "OPENCODE_ZEN_API_KEY" to "OpenCode Zen (opencode.ai/zen/v1)",
        "KILOCODE_API_KEY" to "Kilo Code Gateway (api.kilo.ai/api/gateway)",
        "OPENROUTER_API_KEY" to "OpenCode / OpenRouter Key",
        "HERMES_API_KEY" to "Hermes Agent Key",
        "FREEBUFF_TOKEN" to "Freebuff CLI (Optional Ad-Supported)",
        "OMNIRUSH_TOKEN" to "OmniRush CLI (Optional Ad-Supported)",
        "GITHUB_TOKEN" to "GitHub CLI / OAuth Token"
    )

    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision.asStateFlow()

    private fun getOrCreateKey(): SecretKey? = runCatching {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (ks.getKey(KEY_ALIAS, null) as? SecretKey) ?: run {
            val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
            gen.init(
                KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build()
            )
            gen.generateKey()
        }
    }.onFailure { Log.w(TAG, "Keystore unavailable: ${it.message}") }.getOrNull()

    private fun encrypt(plain: String): String {
        val key = getOrCreateKey() ?: return "p:" + Base64.encodeToString(plain.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        return runCatching {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val iv = cipher.iv
            val enc = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
            val combined = ByteArray(iv.size + enc.size)
            System.arraycopy(iv, 0, combined, 0, iv.size)
            System.arraycopy(enc, 0, combined, iv.size, enc.size)
            "g:" + Base64.encodeToString(combined, Base64.NO_WRAP)
        }.getOrElse {
            "p:" + Base64.encodeToString(plain.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        }
    }

    private fun decrypt(stored: String): String? = runCatching {
        if (stored.startsWith("p:")) {
            return@runCatching String(Base64.decode(stored.removePrefix("p:"), Base64.NO_WRAP), Charsets.UTF_8)
        }
        val raw = Base64.decode(stored.removePrefix("g:"), Base64.NO_WRAP)
        if (raw.size < 13) return@runCatching null
        val key = getOrCreateKey() ?: return@runCatching null
        val iv = raw.copyOfRange(0, 12)
        val payload = raw.copyOfRange(12, raw.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
        String(cipher.doFinal(payload), Charsets.UTF_8)
    }.getOrNull()

    @Synchronized
    fun setKey(context: Context, envName: String, value: String) {
        val prefs = context.applicationContext.getSharedPreferences(currentPrefsName(), Context.MODE_PRIVATE)
        val trimmed = value.trim()
        if (trimmed.isEmpty()) {
            prefs.edit().remove(envName).apply()
        } else {
            prefs.edit().putString(envName, encrypt(trimmed)).apply()
        }
        _revision.value++
    }

    @Synchronized
    fun getKey(context: Context, envName: String): String? {
        val stored = context.applicationContext
            .getSharedPreferences(currentPrefsName(), Context.MODE_PRIVATE)
            .getString(envName, null) ?: return null
        return decrypt(stored)?.takeIf { it.isNotBlank() }
    }

    fun hasKey(context: Context, envName: String): Boolean = !getKey(context, envName).isNullOrBlank()

    fun exportEnvMap(context: Context): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        for ((envName, _) in SUPPORTED_KEYS) {
            getKey(context, envName)?.let { out[envName] = it }
        }
        return out
    }

    @Synchronized
    fun clearAll(context: Context, clearCustomPrefixKeys: Boolean = true) {
        val app = context.applicationContext
        app.getSharedPreferences(currentPrefsName(), Context.MODE_PRIVATE)
            .edit().clear().apply()
        if (clearCustomPrefixKeys && activeUid != null) {
            app.getSharedPreferences(BASE_PREFS_NAME, Context.MODE_PRIVATE)
                .edit().clear().apply()
        }
        _revision.value++
    }
}
