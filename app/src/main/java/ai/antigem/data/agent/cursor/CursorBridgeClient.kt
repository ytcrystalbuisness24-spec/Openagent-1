package ai.antigem.data.agent.cursor

import ai.antigem.data.agent.dsh.DshJson
import ai.antigem.data.agent.opencode.long
import ai.antigem.data.agent.opencode.obj
import ai.antigem.data.agent.opencode.str
import ai.antigem.data.preferences.AuthPreferences
import ai.antigem.data.remote.AgyBridgeService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.channels.trySendBlocking
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

@Serializable
data class CursorStatus(
    val success: Boolean = false,
    val installed: Boolean = false,
    val bin: String = "",
    val version: String = "",
    val logged_in: Boolean = false,
    val has_key: Boolean = false,
    val model: String = "",
    val running: Boolean = false,
    val logs: List<String> = emptyList(),
    val job: CursorCliJob? = null
)

@Serializable
data class CursorCliJob(
    val action: String = "",
    val status: String = "",
    val error: String = "",
    val logs: List<String> = emptyList()
)

@Serializable
data class CursorModelDto(
    val id: String = "",
    val name: String = ""
)

@Serializable
data class CursorTranscriptEventDto(
    val seq: Long = 0,
    val type: String = "",
    val role: String = "",
    val content: String = "",
    val tool_name: String = "",
    val tool_input: String = "",
    val call_id: String = "",
    val status: String = "",
    val model: String = "",
    val created_at: Long = 0
)

@Serializable
data class CursorSessionDto(
    val id: String = "",
    val title: String = "",
    val cursor_session_id: String = "",
    val model: String = "",
    val cwd: String = "",
    val archived: Boolean = false,
    val created_at: Long = 0,
    val updated_at: Long = 0,
    val events: List<CursorTranscriptEventDto> = emptyList()
)

sealed class CursorSocketEvent {
    data object Opened : CursorSocketEvent()
    data class Frame(val frame: JsonObject) : CursorSocketEvent()
    data class Closed(val error: String?, val disabled: Boolean = false) : CursorSocketEvent()
}

/** HTTP & WebSocket client for `/api/cursor/` on the bridge. */
class CursorBridgeClient(private val bridge: AgyBridgeService = AgyBridgeService.instance) {
    private val jsonType = "application/json".toMediaType()
    private val client by lazy { bridge.client.newBuilder().readTimeout(120, TimeUnit.SECONDS).build() }

    private fun base() = AuthPreferences.currentBridgeHttpUrl.trimEnd('/')
    private fun url(path: String) = base() + "/api/cursor" + path
    private fun get(path: String) = Request.Builder().url(url(path)).get().build()
    private fun post(path: String, body: JsonObject = JsonObject(emptyMap())) =
        Request.Builder().url(url(path)).post(DshJson.encodeToString(JsonElement.serializer(), body).toRequestBody(jsonType)).build()

    private suspend fun execute(request: Request): String = withContext(Dispatchers.IO) {
        client.newCall(request).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                if (resp.code == 503 && text.contains("\"disabled\":true")) {
                    error("Cursor is turned off in Settings.")
                }
                error(text.trim().take(200).ifBlank { "HTTP ${resp.code}" })
            }
            text
        }
    }

    fun events(sinceSeq: Long = 0L): Flow<CursorSocketEvent> = callbackFlow {
        val wsUrl = url("/ws?since=$sinceSeq")
            .replaceFirst("https://", "wss://")
            .replaceFirst("http://", "ws://")
        val listener = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                trySend(CursorSocketEvent.Opened)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                val obj = runCatching { DshJson.parseToJsonElement(text).obj() }.getOrNull() ?: return
                trySendBlocking(CursorSocketEvent.Frame(obj))
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                trySendBlocking(CursorSocketEvent.Closed(null))
                close()
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                val body = runCatching { response?.peekBody(2048)?.string() }.getOrNull().orEmpty()
                trySend(
                    CursorSocketEvent.Closed(
                        t.message ?: "Connection closed",
                        disabled = response?.code == 503 && body.contains("\"disabled\":true")
                    )
                )
                close()
            }
        }
        val ws = bridge.wsClient.newWebSocket(Request.Builder().url(wsUrl).build(), listener)
        awaitClose { ws.close(1000, null) }
    }.buffer(8)

    suspend fun status(): Result<CursorStatus> = runCatching {
        DshJson.decodeFromString<CursorStatus>(execute(get("/status")))
    }

    suspend fun saveConfig(model: String? = null, apiKey: String? = null): Result<Unit> = runCatching {
        val body = buildJsonObject {
            model?.let { put("model", it) }
            apiKey?.let { put("api_key", it) }
        }
        execute(post("/config", body))
        Unit
    }

    @Serializable
    private data class ModelsResp(val success: Boolean = false, val models: List<CursorModelDto> = emptyList())

    suspend fun models(): Result<List<CursorModelDto>> = runCatching {
        DshJson.decodeFromString<ModelsResp>(execute(get("/models"))).models
    }

    @Serializable
    private data class LoginResp(val success: Boolean = false, val url: String = "", val logged_in: Boolean = false)

    suspend fun startLogin(): Result<Pair<String, Boolean>> = runCatching {
        val r = DshJson.decodeFromString<LoginResp>(execute(post("/login")))
        r.url to r.logged_in
    }

    suspend fun startCliJob(action: String): Result<Unit> = runCatching {
        execute(post("/cli/$action"))
        Unit
    }

    @Serializable
    private data class SessionsResp(val success: Boolean = false, val sessions: List<CursorSessionDto> = emptyList())

    suspend fun sessions(): Result<List<CursorSessionDto>> = runCatching {
        DshJson.decodeFromString<SessionsResp>(execute(get("/sessions"))).sessions
    }

    @Serializable
    private data class TranscriptResp(val success: Boolean = false, val session: CursorSessionDto? = null)

    suspend fun transcript(sessionId: String): Result<CursorSessionDto?> = runCatching {
        val encId = URLEncoder.encode(sessionId, "UTF-8")
        DshJson.decodeFromString<TranscriptResp>(execute(get("/transcript?session=$encId"))).session
    }

    @Serializable
    private data class PromptResp(val success: Boolean = false, val session_id: String = "")

    suspend fun sendPrompt(sessionId: String, prompt: String, model: String, cwd: String): Result<String> = runCatching {
        val body = buildJsonObject {
            put("session_id", sessionId)
            put("prompt", prompt)
            if (model.isNotBlank()) put("model", model)
            if (cwd.isNotBlank()) put("cwd", cwd)
        }
        DshJson.decodeFromString<PromptResp>(execute(post("/prompt", body))).session_id
    }

    suspend fun cancel(sessionId: String): Result<Unit> = runCatching {
        execute(post("/cancel", buildJsonObject { put("session_id", sessionId) }))
        Unit
    }

    suspend fun deleteSession(sessionId: String): Result<Unit> = runCatching {
        execute(post("/sessions/${URLEncoder.encode(sessionId, "UTF-8")}/delete"))
        Unit
    }

    suspend fun renameSession(sessionId: String, title: String): Result<Unit> = runCatching {
        execute(post("/sessions/${URLEncoder.encode(sessionId, "UTF-8")}/rename", buildJsonObject { put("title", title) }))
        Unit
    }
}
