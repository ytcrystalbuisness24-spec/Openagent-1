package ai.antigem.data.local

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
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
import java.util.Locale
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
    val targetClis: Set<String> = OpenagentCustomProviders.DEFAULT_ALL_CLI_TARGETS,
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

data class ResolvedCustomProvider(
    val spec: CustomProviderSpec,
    val apiKey: String
)

/**
 * Unified manager for user-configured custom API endpoints across Openagent.
 * Stores metadata cleanly in SharedPreferences and encrypts every API key in
 * Android Keystore ([OpenagentKeyVault]) with AES-256-GCM.
 */
object OpenagentCustomProviders {

    val DEFAULT_ALL_CLI_TARGETS: Set<String> = linkedSetOf(
        "antigravity",
        "codex",
        "claude",
        "opencode",
        "deepseek",
        "kilo",
        "freebuff",
        "omnirush",
        "hermes"
    )

    private val prettyJson = Json { prettyPrint = true; ignoreUnknownKeys = true }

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
        OpenagentFreeQuotaRouter.syncQuotaConfigs(app)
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
        OpenagentFreeQuotaRouter.syncQuotaConfigs(app)
        _revision.value++
    }

    @Synchronized
    fun clearAll(context: Context) {
        val app = context.applicationContext
        list(app).forEach { OpenagentKeyVault.setKey(app, it.vaultKeyName, "") }
        app.getSharedPreferences(currentPrefsName(), Context.MODE_PRIVATE).edit().clear().apply()
        OpenagentFreeQuotaRouter.syncQuotaConfigs(app)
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
     * Exports environment variables for all enabled custom providers and attaches standard CLI
     * fallback variables (`OPENAI_API_KEY`, `OPENAI_BASE_URL`, `DEEPSEEK_API_KEY`, `GEMINI_API_KEY`,
     * `OPENROUTER_API_KEY`, `HERMES_API_KEY`) when no explicit native Keystore key is set.
     */
    fun exportEnvMap(context: Context, existingKeys: Map<String, String> = emptyMap()): Map<String, String> {
        val app = context.applicationContext
        val resolved = list(app)
            .filter { it.enabled && it.baseUrl.isNotBlank() }
            .map { ResolvedCustomProvider(it, getApiKey(app, it).orEmpty().trim()) }
        return buildEnvExports(resolved, existingKeys)
    }

    internal fun buildEnvExports(
        resolved: List<ResolvedCustomProvider>,
        existingKeys: Map<String, String> = emptyMap()
    ): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        resolved.forEach { (p, key) ->
            val cleanUpper = p.id.replace(Regex("[^a-zA-Z0-9_]"), "_").uppercase(Locale.US)
            if (key.isNotBlank()) {
                out[p.vaultKeyName] = key
            }
            out["OPENAGENT_CUSTOM_${cleanUpper}_BASE_URL"] = p.baseUrl
            if (p.modelId.isNotBlank()) {
                out["OPENAGENT_CUSTOM_${cleanUpper}_MODEL"] = p.modelId
            }

            fun setIfUnset(envName: String, value: String) {
                if (value.isNotBlank() && !existingKeys.containsKey(envName) && !out.containsKey(envName)) {
                    out[envName] = value
                }
            }

            val targets = p.targetClis
            if (key.isNotBlank()) {
                if ("deepseek" in targets || p.type == CustomProviderType.DEEPSEEK) {
                    setIfUnset("DEEPSEEK_API_KEY", key)
                    setIfUnset("DEEPSEEK_BASE_URL", p.baseUrl)
                }
                if (p.type == CustomProviderType.OPENROUTER) {
                    setIfUnset("OPENROUTER_API_KEY", key)
                }
                if ("antigravity" in targets && p.type == CustomProviderType.GOOGLE_COMPAT) {
                    setIfUnset("GEMINI_API_KEY", key)
                }
                if ("hermes" in targets) {
                    setIfUnset("HERMES_API_KEY", key)
                }
                if ("kilo" in targets && p.type != CustomProviderType.ANTHROPIC_COMPAT) {
                    setIfUnset("OPENAI_API_KEY", key)
                    setIfUnset("OPENAI_BASE_URL", p.baseUrl)
                }
                if (("opencode" in targets || "codex" in targets || "freebuff" in targets || "omnirush" in targets || "hermes" in targets) &&
                    p.type != CustomProviderType.ANTHROPIC_COMPAT &&
                    p.type != CustomProviderType.GOOGLE_COMPAT
                ) {
                    setIfUnset("OPENAI_API_KEY", key)
                    setIfUnset("OPENAI_BASE_URL", p.baseUrl)
                }
                if ("claude" in targets && p.type == CustomProviderType.ANTHROPIC_COMPAT) {
                    setIfUnset("ANTHROPIC_API_KEY", key)
                    setIfUnset("ANTHROPIC_BASE_URL", p.baseUrl)
                }
            }
        }
        return out
    }

    /**
     * Writes enabled custom providers into `~/.openagent_custom_providers.json` and merges custom
     * entries across all targeted CLIs: Codex, Claude Code, OpenCode, DeepSeek Harness, and Hermes.
     */
    @Synchronized
    fun syncAllToCliConfigs(context: Context) {
        val app = context.applicationContext
        val homeDir = runCatching { LocalEnvironmentManager.getHomeDir(app) }.getOrNull() ?: return
        val resolved = list(app)
            .filter { it.enabled && it.baseUrl.isNotBlank() }
            .map { ResolvedCustomProvider(it, getApiKey(app, it).orEmpty().trim()) }
        syncResolvedToHomeDir(homeDir, resolved)
    }

    @Synchronized
    internal fun syncResolvedToHomeDir(homeDir: File, resolved: List<ResolvedCustomProvider>) {
        if (!homeDir.exists()) homeDir.mkdirs()

        val manifest = buildJsonArray {
            resolved.forEach { (p, _) ->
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
        File(homeDir, ".openagent_custom_providers.json").writeText(prettyJson.encodeToString(JsonArray.serializer(), manifest) + "\n")

        syncCodexToml(homeDir, resolved.filter { "codex" in it.spec.targetClis })
        syncOpenCodeConfigs(homeDir, resolved.filter { "opencode" in it.spec.targetClis })
        syncClaudeConfigs(homeDir, resolved.filter { "claude" in it.spec.targetClis })
        syncDshConfig(homeDir, resolved.filter { "deepseek" in it.spec.targetClis })
        syncHermesEnv(homeDir, resolved.filter { "hermes" in it.spec.targetClis })
    }

    private fun cleanSlug(id: String): String =
        id.replace(Regex("[^a-zA-Z0-9_]"), "_").trim('_').ifEmpty { "provider" }

    private fun cleanDashSlug(id: String): String =
        id.lowercase(Locale.US).replace(Regex("[^a-z0-9-]"), "-").trim('-').ifEmpty { "provider" }

    private fun syncCodexToml(homeDir: File, providers: List<ResolvedCustomProvider>) {
        val activeSectionIds = providers.mapTo(HashSet()) { "custom_${cleanSlug(it.spec.id)}" }
        val codexDir = File(homeDir, ".codex")
        val cfg = File(codexDir, "config.toml")
        if (!cfg.exists() && providers.isEmpty()) return

        codexDir.mkdirs()
        var text = if (cfg.exists()) cfg.readText() else ""
        val anyCustomRegex = Regex("""(?:\r?\n)*\[model_providers\.(custom_[a-zA-Z0-9_]+)\][\s\S]*?(?=\n\[|\z)""")
        text = anyCustomRegex.replace(text) { m ->
            if (m.groupValues[1] in activeSectionIds) m.value else ""
        }.trimStart('\n', '\r')

        providers.forEach { (p, _) ->
            val sectionId = "custom_${cleanSlug(p.id)}"
            val block = buildString {
                appendLine("[model_providers.$sectionId]")
                appendLine("name = \"${p.displayName.replace("\"", "\\\"")}\"")
                appendLine("base_url = \"${p.baseUrl}\"")
                appendLine("wire_api = \"responses\"")
                appendLine("env_key = \"${p.vaultKeyName}\"")
                if (p.customHeaders.isNotEmpty()) {
                    val hdrs = p.customHeaders.entries.joinToString(", ") { (k, v) ->
                        "\"${k.replace("\"", "\\\"")}\" = \"${v.replace("\"", "\\\"")}\""
                    }
                    appendLine("http_headers = { $hdrs }")
                }
            }.trimEnd()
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

    private fun syncOpenCodeConfigs(homeDir: File, providers: List<ResolvedCustomProvider>) {
        val bridgeFile = File(homeDir, ".antigem_bridge/opencode/custom_providers.json")
        if (bridgeFile.exists() || providers.isNotEmpty()) {
            val existingNonCustom = runCatching {
                if (bridgeFile.exists()) {
                    Json.parseToJsonElement(bridgeFile.readText()).jsonArray.filterNot { el ->
                        (el as? JsonObject)?.get("id")?.jsonPrimitive?.contentOrNull?.startsWith("custom_") == true
                    }
                } else emptyList()
            }.getOrDefault(emptyList())

            val merged = buildJsonArray {
                existingNonCustom.forEach { add(it) }
                providers.forEach { (p, key) ->
                    val cid = "custom_${cleanSlug(p.id).lowercase(Locale.US)}".take(40)
                    val kind = if (p.type == CustomProviderType.ANTHROPIC_COMPAT) "anthropic" else "openai"
                    val modelName = p.modelId.ifBlank { p.type.label }
                    add(buildJsonObject {
                        put("id", cid)
                        put("name", p.displayName.ifBlank { p.type.label })
                        put("kind", kind)
                        put("base_url", p.baseUrl)
                        if (key.isNotBlank()) put("api_key", key)
                        if (p.customHeaders.isNotEmpty()) {
                            put("headers", buildJsonObject { p.customHeaders.forEach { (k, v) -> put(k, v) } })
                        }
                        put("models", buildJsonArray {
                            add(buildJsonObject {
                                put("id", modelName)
                                put("name", modelName)
                                put("context_length", p.contextLength)
                                put("images", true)
                            })
                        })
                    })
                }
            }
            bridgeFile.parentFile?.mkdirs()
            bridgeFile.writeText(prettyJson.encodeToString(JsonArray.serializer(), merged) + "\n")
        }

        val cliCfg = File(homeDir, ".config/opencode/opencode.json")
        if (!cliCfg.exists() && providers.isEmpty()) return
        val existingRoot = runCatching {
            if (cliCfg.exists()) Json.parseToJsonElement(cliCfg.readText()).jsonObject else JsonObject(emptyMap())
        }.getOrElse { JsonObject(emptyMap()) }
        val existingProviders = (existingRoot["providers"] as? JsonObject) ?: JsonObject(emptyMap())
        val mergedProviders = LinkedHashMap<String, JsonElement>()
        existingProviders.forEach { (k, v) ->
            if (!k.startsWith("custom_")) mergedProviders[k] = v
        }
        providers.forEach { (p, key) ->
            val cid = "custom_${cleanSlug(p.id).lowercase(Locale.US)}".take(40)
            val pkg = if (p.type == CustomProviderType.ANTHROPIC_COMPAT) {
                "@opencode/ai/providers/anthropic-compatible"
            } else {
                "@opencode/ai/providers/openai-compatible"
            }
            val modelName = p.modelId.ifBlank { p.type.label }
            mergedProviders[cid] = buildJsonObject {
                put("name", p.displayName.ifBlank { p.type.label })
                put("package", pkg)
                put("settings", buildJsonObject {
                    put("baseURL", p.baseUrl.trimEnd('/'))
                    put("apiKey", key.ifBlank { "none" })
                })
                put("models", buildJsonObject {
                    put(modelName, buildJsonObject {
                        put("name", modelName)
                        put("limit", buildJsonObject { put("context", p.contextLength) })
                    })
                })
                if (p.customHeaders.isNotEmpty()) {
                    put("headers", buildJsonObject { p.customHeaders.forEach { (k, v) -> put(k, v) } })
                }
            }
        }
        val outRoot = buildJsonObject {
            put("\$schema", existingRoot["\$schema"] ?: JsonPrimitive("https://opencode.ai/config.json"))
            existingRoot.forEach { (k, v) ->
                if (k != "\$schema" && k != "providers") put(k, v)
            }
            put("providers", JsonObject(mergedProviders))
        }
        cliCfg.parentFile?.mkdirs()
        cliCfg.writeText(prettyJson.encodeToString(JsonObject.serializer(), outRoot) + "\n")
    }

    private fun syncClaudeConfigs(homeDir: File, providers: List<ResolvedCustomProvider>) {
        val agyFile = File(homeDir, ".claude/agy_providers.json")
        if (!agyFile.exists() && providers.isEmpty()) return
        val existingRoot = runCatching {
            if (agyFile.exists()) Json.parseToJsonElement(agyFile.readText()).jsonObject else JsonObject(emptyMap())
        }.getOrElse { JsonObject(emptyMap()) }
        val nonCustom = (existingRoot["providers"] as? JsonArray)?.filterNot { el ->
            (el as? JsonObject)?.get("id")?.jsonPrimitive?.contentOrNull?.startsWith("custom-") == true
        }.orEmpty()
        val mergedArr = buildJsonArray {
            nonCustom.forEach { add(it) }
            providers.forEach { (p, key) ->
                val cid = "custom-${cleanDashSlug(p.id)}".take(40)
                val modelName = p.modelId.ifBlank { "claude-sonnet-4-6" }
                add(buildJsonObject {
                    put("id", cid)
                    put("name", p.displayName.ifBlank { p.type.label })
                    put("base_url", p.baseUrl)
                    if (key.isNotBlank()) put("api_key", key)
                    put("auth_mode", if (p.type == CustomProviderType.ANTHROPIC_COMPAT) "x-api-key" else "bearer")
                    if (p.customHeaders.isNotEmpty()) {
                        put("headers", buildJsonObject { p.customHeaders.forEach { (k, v) -> put(k, v) } })
                    }
                    put("models", buildJsonArray {
                        add(buildJsonObject {
                            put("id", modelName)
                            put("name", modelName)
                            put("context_length", p.contextLength)
                        })
                    })
                })
            }
        }
        val outRoot = buildJsonObject {
            put("providers", mergedArr)
            existingRoot["sessions"]?.let { put("sessions", it) }
        }
        agyFile.parentFile?.mkdirs()
        agyFile.writeText(prettyJson.encodeToString(JsonObject.serializer(), outRoot) + "\n")
    }

    private fun syncDshConfig(homeDir: File, providers: List<ResolvedCustomProvider>) {
        val cfgFile = File(homeDir, ".local/share/dsh/config.json")
        if (!cfgFile.exists() && providers.isEmpty()) return
        val existingRoot = runCatching {
            if (cfgFile.exists()) Json.parseToJsonElement(cfgFile.readText()).jsonObject else JsonObject(emptyMap())
        }.getOrElse { JsonObject(emptyMap()) }

        val nonCustomProviders = (existingRoot["custom_providers"] as? JsonArray)?.filterNot { el ->
            (el as? JsonObject)?.get("id")?.jsonPrimitive?.contentOrNull?.startsWith("c-") == true
        }.orEmpty()
        val mergedCustom = buildJsonArray {
            nonCustomProviders.forEach { add(it) }
            providers.forEach { (p, _) ->
                val cid = "c-${cleanDashSlug(p.id)}".take(32)
                val apiType = when (p.type) {
                    CustomProviderType.ANTHROPIC_COMPAT -> "anthropic-messages"
                    CustomProviderType.GOOGLE_COMPAT -> "google-generative-ai"
                    else -> "openai-completions"
                }
                val modelName = p.modelId.ifBlank { p.type.label }
                add(buildJsonObject {
                    put("id", cid)
                    put("name", p.displayName.ifBlank { p.type.label })
                    put("base_url", p.baseUrl)
                    put("api", apiType)
                    put("default_context", p.contextLength)
                    if (p.customHeaders.isNotEmpty()) {
                        put("headers", buildJsonObject { p.customHeaders.forEach { (k, v) -> put(k, v) } })
                    }
                    put("models", buildJsonArray {
                        add(buildJsonObject {
                            put("id", modelName)
                            put("name", modelName)
                            put("context", p.contextLength)
                        })
                    })
                })
            }
        }

        val mergedKeys = LinkedHashMap<String, JsonElement>()
        (existingRoot["keys"] as? JsonObject)?.forEach { (k, v) ->
            if (!k.startsWith("ANTIGEM_DSH_KEY_C_")) mergedKeys[k] = v
        }
        providers.forEach { (p, key) ->
            val cid = "c-${cleanDashSlug(p.id)}".take(32)
            val envKey = "ANTIGEM_DSH_KEY_${cid.uppercase(Locale.US).replace('-', '_')}"
            mergedKeys[envKey] = JsonPrimitive(key.ifBlank { "no-key" })
        }

        val outRoot = buildJsonObject {
            put("provider", existingRoot["provider"] ?: JsonPrimitive("deepseek-official"))
            put("model", existingRoot["model"] ?: JsonPrimitive(""))
            existingRoot.forEach { (k, v) ->
                if (k != "provider" && k != "model" && k != "custom_providers" && k != "keys") put(k, v)
            }
            if (mergedCustom.isNotEmpty()) put("custom_providers", mergedCustom)
            if (mergedKeys.isNotEmpty()) put("keys", JsonObject(mergedKeys))
        }
        cfgFile.parentFile?.mkdirs()
        cfgFile.writeText(prettyJson.encodeToString(JsonObject.serializer(), outRoot) + "\n")
    }

    private fun syncHermesEnv(homeDir: File, providers: List<ResolvedCustomProvider>) {
        val envFile = File(homeDir, ".hermes/.env")
        val markerStart = "# >>> Openagent Custom Providers >>>"
        val markerEnd = "# <<< Openagent Custom Providers <<<"
        if (!envFile.exists() && providers.isEmpty()) return

        envFile.parentFile?.mkdirs()
        val existing = if (envFile.exists()) envFile.readText() else ""
        val blockRegex = Regex("""(?:\r?\n)*${Regex.escape(markerStart)}[\s\S]*?${Regex.escape(markerEnd)}(?:\r?\n)*""")
        val stripped = blockRegex.replace(existing, "\n").trim()

        val block = if (providers.isEmpty()) "" else buildString {
            appendLine(markerStart)
            providers.firstOrNull { it.apiKey.isNotBlank() }?.let { (p, key) ->
                val clean = key.replace("'", "'\"'\"'")
                appendLine("OPENAI_BASE_URL='${p.baseUrl}'")
                appendLine("OPENAI_API_KEY='$clean'")
                if (p.type == CustomProviderType.OPENROUTER) {
                    appendLine("OPENROUTER_API_KEY='$clean'")
                }
            }
            providers.forEach { (p, key) ->
                if (key.isNotBlank()) {
                    appendLine("${p.vaultKeyName}='${key.replace("'", "'\"'\"'")}'")
                }
            }
            appendLine(markerEnd)
        }

        val combined = listOf(stripped, block.trimEnd()).filter { it.isNotBlank() }.joinToString("\n\n")
        if (combined.isNotEmpty() || envFile.exists()) {
            envFile.writeText(if (combined.isEmpty()) "" else "$combined\n")
        }
    }
}
