package ai.antigem.data.agent.local

import android.content.Context
import ai.antigem.data.local.CustomProviderType
import ai.antigem.data.local.OpenagentCustomProviders
import ai.antigem.data.local.OpenagentKeyVault
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Pure-Kotlin HTTPS BYOK chat client used on Play Store (`targetSdk = 36`) or offline-bridge
 * phones so users without PC, SSH, or GitHub can chat and generate code directly using their
 * own Keystore API keys or configured Custom Providers.
 */
object PlayDirectCloudClient {

    data class ResolvedRoute(
        val id: String,
        val displayName: String,
        val isAnthropic: Boolean,
        val baseUrl: String,
        val apiKey: String,
        val modelId: String,
        val headers: Map<String, String> = emptyMap()
    )

    private val json = Json { ignoreUnknownKeys = true }
    private val mediaJson = "application/json; charset=utf-8".toMediaType()
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .build()

    fun resolveRoute(context: Context): ResolvedRoute? {
        val custom = OpenagentCustomProviders.list(context)
            .firstOrNull { it.enabled && it.baseUrl.isNotBlank() && !OpenagentCustomProviders.getApiKey(context, it).isNullOrBlank() }
        if (custom != null) {
            val key = OpenagentCustomProviders.getApiKey(context, custom).orEmpty().trim()
            val model = custom.modelId.ifBlank { defaultModelForType(custom.type) }
            return ResolvedRoute(
                id = custom.id,
                displayName = custom.displayName.ifBlank { custom.type.label },
                isAnthropic = custom.type == CustomProviderType.ANTHROPIC_COMPAT,
                baseUrl = custom.baseUrl.trim().trimEnd('/'),
                apiKey = key,
                modelId = model,
                headers = custom.customHeaders
            )
        }

        val nativeCandidates = listOf(
            listOf("GEMINI_API_KEY", false, "https://generativelanguage.googleapis.com/v1beta/openai", "gemini-2.5-flash", "Gemini API"),
            listOf("OPENAI_API_KEY", false, "https://api.openai.com/v1", "gpt-4o-mini", "OpenAI API"),
            listOf("ANTHROPIC_API_KEY", true, "https://api.anthropic.com/v1", "claude-sonnet-4-20250514", "Anthropic API"),
            listOf("DEEPSEEK_API_KEY", false, "https://api.deepseek.com/v1", "deepseek-chat", "DeepSeek API"),
            listOf("OPENROUTER_API_KEY", false, "https://openrouter.ai/api/v1", "openrouter/auto", "OpenRouter"),
            listOf("OPENAGENT_UNIVERSAL_API_KEY", false, "https://openrouter.ai/api/v1", "openrouter/auto", "Universal BYOK")
        )
        for (item in nativeCandidates) {
            val envKey = item[0] as String
            val key = OpenagentKeyVault.getKey(context, envKey)?.trim().orEmpty()
            if (key.isNotEmpty()) {
                return ResolvedRoute(
                    id = envKey.lowercase(),
                    displayName = item[4] as String,
                    isAnthropic = item[1] as Boolean,
                    baseUrl = item[2] as String,
                    apiKey = key,
                    modelId = item[3] as String
                )
            }
        }
        return null
    }

    internal fun defaultModelForType(type: CustomProviderType): String = when (type) {
        CustomProviderType.OPENAI_COMPAT -> "gpt-4o-mini"
        CustomProviderType.ANTHROPIC_COMPAT -> "claude-sonnet-4-20250514"
        CustomProviderType.GOOGLE_COMPAT -> "gemini-2.5-flash"
        CustomProviderType.DEEPSEEK_COMPAT -> "deepseek-chat"
        CustomProviderType.OPENROUTER_COMPAT -> "openrouter/auto"
        CustomProviderType.CUSTOM -> "gpt-4o-mini"
    }

    fun hasConfiguredRoute(context: Context): Boolean = resolveRoute(context) != null

    suspend fun streamReply(
        route: ResolvedRoute,
        systemPrompt: String,
        history: List<Pair<String, String>>,
        onDelta: (String) -> Unit
    ): String = withContext(Dispatchers.IO) {
        val url = if (route.isAnthropic) {
            if (route.baseUrl.endsWith("/messages")) route.baseUrl else "${route.baseUrl}/messages"
        } else {
            if (route.baseUrl.endsWith("/chat/completions")) route.baseUrl else "${route.baseUrl}/chat/completions"
        }

        val bodyJson = if (route.isAnthropic) {
            buildJsonObject {
                put("model", route.modelId)
                put("max_tokens", 2048)
                put("stream", true)
                if (systemPrompt.isNotBlank()) put("system", systemPrompt)
                put("messages", buildJsonArray {
                    history.forEach { (role, text) ->
                        val cleanRole = if (role == "assistant") "assistant" else "user"
                        add(buildJsonObject {
                            put("role", cleanRole)
                            put("content", text)
                        })
                    }
                })
            }.toString()
        } else {
            buildJsonObject {
                put("model", route.modelId)
                put("stream", true)
                put("messages", buildJsonArray {
                    if (systemPrompt.isNotBlank()) {
                        add(buildJsonObject {
                            put("role", "system")
                            put("content", systemPrompt)
                        })
                    }
                    history.forEach { (role, text) ->
                        val cleanRole = if (role == "assistant") "assistant" else "user"
                        add(buildJsonObject {
                            put("role", cleanRole)
                            put("content", text)
                        })
                    }
                })
            }.toString()
        }

        val reqBuilder = Request.Builder()
            .url(url)
            .post(bodyJson.toRequestBody(mediaJson))
        if (route.isAnthropic) {
            reqBuilder.header("x-api-key", route.apiKey)
            reqBuilder.header("anthropic-version", "2023-06-01")
        } else {
            reqBuilder.header("Authorization", "Bearer ${route.apiKey}")
        }
        route.headers.forEach { (k, v) -> if (k.isNotBlank()) reqBuilder.header(k.trim(), v) }

        val full = StringBuilder()
        httpClient.newCall(reqBuilder.build()).execute().use { response ->
            val source = response.body?.source() ?: throw IOException("Empty response from ${route.displayName}")
            if (!response.isSuccessful) {
                val errBody = runCatching { source.readUtf8().take(240) }.getOrDefault("")
                throw IOException("HTTP ${response.code} from ${route.displayName}: $errBody")
            }
            while (!source.exhausted()) {
                val line = source.readUtf8Line() ?: break
                if (!line.startsWith("data:")) continue
                val payload = line.removePrefix("data:").trim()
                if (payload == "[DONE]" || payload.isEmpty()) continue
                val delta = extractSseDelta(payload, route.isAnthropic)
                if (!delta.isNullOrEmpty()) {
                    full.append(delta)
                    onDelta(delta)
                }
            }
        }
        full.toString()
    }

    internal fun extractSseDelta(payload: String, isAnthropic: Boolean): String? = runCatching {
        val obj = json.parseToJsonElement(payload).jsonObject
        if (isAnthropic) {
            if (obj["type"]?.jsonPrimitive?.contentOrNull == "content_block_delta") {
                obj["delta"]?.jsonObject?.get("text")?.jsonPrimitive?.contentOrNull
            } else null
        } else {
            val choices = obj["choices"] as? JsonArray ?: return@runCatching null
            val first = choices.firstOrNull() as? JsonObject ?: return@runCatching null
            val delta = first["delta"] as? JsonObject ?: return@runCatching null
            delta["content"]?.jsonPrimitive?.contentOrNull
        }
    }.getOrNull()
}
