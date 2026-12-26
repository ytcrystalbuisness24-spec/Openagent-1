package ai.antigem.data.local

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit

enum class CustomProviderType(
    val id: String,
    val label: String,
    val defaultBaseUrl: String,
    val authHeaderName: String,
    val modelsPathSuffix: String
) {
    OPENAI_COMPAT(
        id = "openai",
        label = "OpenAI-Compatible",
        defaultBaseUrl = "https://api.openai.com/v1",
        authHeaderName = "Authorization",
        modelsPathSuffix = "/models"
    ),
    ANTHROPIC_COMPAT(
        id = "anthropic",
        label = "Anthropic-Compatible",
        defaultBaseUrl = "https://api.anthropic.com/v1",
        authHeaderName = "x-api-key",
        modelsPathSuffix = "/models"
    ),
    GOOGLE_COMPAT(
        id = "google",
        label = "Google Gemini-Compatible",
        defaultBaseUrl = "https://generativelanguage.googleapis.com/v1beta/openai",
        authHeaderName = "Authorization",
        modelsPathSuffix = "/models"
    ),
    DEEPSEEK(
        id = "deepseek",
        label = "DeepSeek API",
        defaultBaseUrl = "https://api.deepseek.com/v1",
        authHeaderName = "Authorization",
        modelsPathSuffix = "/models"
    ),
    OPENROUTER(
        id = "openrouter",
        label = "OpenRouter",
        defaultBaseUrl = "https://openrouter.ai/api/v1",
        authHeaderName = "Authorization",
        modelsPathSuffix = "/models"
    ),
    CUSTOM(
        id = "custom",
        label = "Custom HTTP Endpoint",
        defaultBaseUrl = "https://",
        authHeaderName = "Authorization",
        modelsPathSuffix = "/models"
    );

    companion object {
        fun of(id: String?): CustomProviderType =
            entries.firstOrNull { it.id == id } ?: OPENAI_COMPAT
    }
}

data class CustomProviderSpec(
    val id: String,
    val displayName: String,
    val type: CustomProviderType,
    val baseUrl: String,
    val modelId: String,
    val contextLength: Int = 128_000,
    val customHeaders: Map<String, String> = emptyMap(),
    val targetClis: Set<String> = setOf("opencode"),
    val enabled: Boolean = true
) {
    val vaultKeyName: String get() = "CUSTOM_PROVIDER_${id.replace(Regex("[^A-Za-z0-9_]"), "_")}"
}

data class CustomProviderTestResult(
    val ok: Boolean,
    val statusCode: Int,
    val message: String,
    val discoveredModels: List<String> = emptyList()
)

/**
 * Unified manager for user-configured custom API endpoints across Openagent.
 * Stores metadata cleanly in SharedPreferences and encrypts every API key in
 * Android Keystore ([OpenagentKeyVault]) with AES-256-GCM.
 */
object OpenagentCustomProviders {

    private const val BASE_PREFS_NAME = "openagent_custom_providers"
    private const val KEY_LIST = "providers_json"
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

    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision.asStateFlow()

    private val httpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    fun list(context: Context): List<CustomProviderSpec> {
        val raw = context.applicationContext
            .getSharedPreferences(currentPrefsName(), Context.MODE_PRIVATE)
            .getString(KEY_LIST, null) ?: return emptyList()
        return deserializeList(raw)
    }

    fun save(context: Context, spec: CustomProviderSpec, apiKey: String? = null) {
        val app = context.applicationContext
        val current = list(app).toMutableList()
        val clean = spec.copy(
            id = spec.id.ifBlank { UUID.randomUUID().toString().take(12) },
            displayName = spec.displayName.trim(),
            baseUrl = spec.baseUrl.trim().trimEnd('/'),
            modelId = spec.modelId.trim()
        )
        val idx = current.indexOfFirst { it.id == clean.id }
        if (idx >= 0) current[idx] = clean else current.add(clean)
        persistList(app, current)
        if (apiKey != null) {
            OpenagentKeyVault.setKey(app, clean.vaultKeyName, apiKey)
        }
        syncAllToCliConfigs(app)
        _revision.value++
    }

    fun delete(context: Context, id: String) {
        val app = context.applicationContext
        val current = list(app)
        val target = current.firstOrNull { it.id == id }
        val filtered = current.filterNot { it.id == id }
        persistList(app, filtered)
        if (target != null) {
            OpenagentKeyVault.setKey(app, target.vaultKeyName, "")
        }
        syncAllToCliConfigs(app)
        _revision.value++
    }

    @Synchronized
    fun clearAll(context: Context) {
        val app = context.applicationContext
        list(app).forEach { OpenagentKeyVault.setKey(app, it.vaultKeyName, "") }
        app.getSharedPreferences(currentPrefsName(), Context.MODE_PRIVATE).edit().clear().apply()
        syncAllToCliConfigs(app)
        _revision.value++
    }

    fun getApiKey(context: Context, spec: CustomProviderSpec): String? =
        OpenagentKeyVault.getKey(context.applicationContext, spec.vaultKeyName)

    private fun persistList(context: Context, list: List<CustomProviderSpec>) {
        context.applicationContext
            .getSharedPreferences(currentPrefsName(), Context.MODE_PRIVATE)
            .edit().putString(KEY_LIST, serializeList(list)).apply()
    }

    internal fun serializeList(items: List<CustomProviderSpec>): String = buildJsonArray {
        items.forEach { s ->
            add(buildJsonObject {
                put("id", s.id)
                put("displayName", s.displayName)
                put("type", s.type.id)
                put("baseUrl", s.baseUrl)
                put("modelId", s.modelId)
                put("contextLength", s.contextLength)
                put("enabled", s.enabled)
                put("headers", buildJsonObject {
                    s.customHeaders.forEach { (k, v) -> put(k, v) }
                })
                put("targetClis", buildJsonArray {
                    s.targetClis.forEach { add(it) }
                })
            })
        }
    }.toString()

    internal fun deserializeList(raw: String): List<CustomProviderSpec> = runCatching {
        val arr = Json.parseToJsonElement(raw).jsonArray
        buildList(arr.size) {
            for (el in arr) {
                val obj = el as? JsonObject ?: continue
                val headersObj = obj["headers"] as? JsonObject
                val headers = LinkedHashMap<String, String>()
                headersObj?.forEach { (k, v) ->
                    headers[k] = v.jsonPrimitive.contentOrNull.orEmpty()
                }
                val clisArr = obj["targetClis"] as? JsonArray
                val targetClis = LinkedHashSet<String>()
                clisArr?.forEach { item ->
                    item.jsonPrimitive.contentOrNull?.takeIf { it.isNotBlank() }?.let { targetClis.add(it) }
                }
                add(
                    CustomProviderSpec(
                        id = obj["id"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                        displayName = obj["displayName"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                        type = CustomProviderType.of(obj["type"]?.jsonPrimitive?.contentOrNull),
                        baseUrl = obj["baseUrl"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                        modelId = obj["modelId"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                        contextLength = obj["contextLength"]?.jsonPrimitive?.intOrNull ?: 128_000,
                        enabled = obj["enabled"]?.jsonPrimitive?.booleanOrNull ?: true,
                        customHeaders = headers,
                        targetClis = targetClis
                    )
                )
            }
        }
    }.getOrDefault(emptyList())

    /**
     * Performs a real HTTPS/HTTP request against `[spec.baseUrl]/models` with the Keystore-decrypted
     * API key and custom headers. Reports actual HTTP status codes and returned model IDs.
     */
    suspend fun testConnection(
        context: Context,
        spec: CustomProviderSpec,
        overrideApiKey: String? = null
    ): CustomProviderTestResult = withContext(Dispatchers.IO) {
        val base = spec.baseUrl.trim().trimEnd('/')
        if (base.isEmpty() || (!base.startsWith("http://") && !base.startsWith("https://"))) {
            return@withContext CustomProviderTestResult(false, 0, "Invalid Base URL (must start with http:// or https://)")
        }
        val key = (overrideApiKey ?: getApiKey(context, spec)).orEmpty().trim()
        val url = if (base.endsWith("/models")) base else "$base${spec.type.modelsPathSuffix}"
        runCatching {
            val reqBuilder = Request.Builder().url(url).get()
            if (key.isNotEmpty()) {
                when (spec.type) {
                    CustomProviderType.ANTHROPIC_COMPAT -> {
                        reqBuilder.header("x-api-key", key)
                        reqBuilder.header("anthropic-version", "2023-06-01")
                    }
                    else -> reqBuilder.header(spec.type.authHeaderName, "Bearer $key")
                }
            }
            spec.customHeaders.forEach { (k, v) ->
                if (k.isNotBlank()) reqBuilder.header(k.trim(), v)
            }
            httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                val bodyStr = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val snippet = bodyStr.take(180).replace('\n', ' ')
                    return@use CustomProviderTestResult(
                        ok = false,
                        statusCode = resp.code,
                        message = "HTTP ${resp.code}${if (snippet.isNotBlank()) ": $snippet" else ""}"
                    )
                }
                val models = mutableListOf<String>()
                runCatching {
                    val root = Json.parseToJsonElement(bodyStr).jsonObject
                    val data = root["data"] as? JsonArray
                    if (data != null) {
                        for (i in 0 until minOf(data.size, 25)) {
                            val id = (data[i] as? JsonObject)?.get("id")?.jsonPrimitive?.contentOrNull.orEmpty().trim()
                            if (id.isNotEmpty()) models.add(id)
                        }
                    }
                }
                CustomProviderTestResult(
                    ok = true,
                    statusCode = resp.code,
                    message = if (models.isNotEmpty()) "HTTP ${resp.code} · ${models.size} models verified" else "HTTP ${resp.code} OK",
                    discoveredModels = models
                )
            }
        }.getOrElse { e ->
            CustomProviderTestResult(false, 0, e.message ?: "Connection failed")
        }
    }

    /**
     * Writes enabled custom providers into `~/.openagent_custom_providers.json` and merges custom
     * `[model_providers.*]` entries for `codex` into `~/.codex/config.toml` when targeted.
     */
    @Synchronized
    fun syncAllToCliConfigs(context: Context) {
        val app = context.applicationContext
        val homeDir = runCatching { LocalEnvironmentManager.getHomeDir(app) }.getOrNull() ?: return
        if (!homeDir.exists()) homeDir.mkdirs()

        val active = list(app).filter { it.enabled && it.baseUrl.isNotBlank() }
        val manifest = buildJsonArray {
            active.forEach { p ->
                add(buildJsonObject {
                    put("id", p.id)
                    put("name", p.displayName)
                    put("type", p.type.id)
                    put("baseUrl", p.baseUrl)
                    put("modelId", p.modelId)
                    put("contextLength", p.contextLength)
                    put("envKey", p.vaultKeyName)
                    put("targetClis", buildJsonArray { p.targetClis.forEach { add(it) } })
                })
            }
        }
        File(homeDir, ".openagent_custom_providers.json").writeText(manifest.toString() + "\n")

        // Sync Codex TOML entries cleanly for providers targeting `codex`, removing disabled/deleted ones
        val codexProviders = active.filter { "codex" in it.targetClis }
        val activeSectionIds = codexProviders.mapTo(HashSet()) {
            "custom_${it.id.replace(Regex("[^a-zA-Z0-9_]"), "_")}"
        }
        val codexDir = File(homeDir, ".codex")
        val cfg = File(codexDir, "config.toml")
        if (cfg.exists() || codexProviders.isNotEmpty()) {
            codexDir.mkdirs()
            var text = if (cfg.exists()) cfg.readText() else ""
            // Strip any stale `[model_providers.custom_*]` sections no longer active
            val anyCustomRegex = Regex("""(?:\r?\n)*\[model_providers\.(custom_[a-zA-Z0-9_]+)\][\s\S]*?(?=\n\[|\z)""")
            text = anyCustomRegex.replace(text) { m ->
                if (m.groupValues[1] in activeSectionIds) m.value else ""
            }.trimStart('\n', '\r')

            codexProviders.forEach { p ->
                val sectionId = "custom_${p.id.replace(Regex("[^a-zA-Z0-9_]"), "_")}"
                val block = """
                    [model_providers.$sectionId]
                    name = "${p.displayName.replace("\"", "\\\"")}"
                    base_url = "${p.baseUrl}"
                    wire_api = "responses"
                    env_key = "${p.vaultKeyName}"
                """.trimIndent()
                val header = "[model_providers.$sectionId]"
                if (text.contains(header)) {
                    val regex = Regex("""\[model_providers\.$sectionId\][\s\S]*?(?=\n\[|\z)""")
                    text = regex.replace(text) { block }
                } else {
                    val sep = if (text.isNotEmpty() && !text.endsWith("\n")) "\n\n" else if (text.isNotEmpty()) "\n" else ""
                    text = text + sep + block + "\n"
                }
            }
            if (cfg.exists() || text.isNotBlank()) {
                cfg.writeText(if (text.isEmpty() || text.endsWith("\n")) text else "$text\n")
            }
        }
    }
}
