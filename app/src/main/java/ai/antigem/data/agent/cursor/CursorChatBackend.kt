package ai.antigem.data.agent.cursor

import android.app.Application
import ai.antigem.data.agent.AgentChatBackend
import ai.antigem.data.agent.ChatSessionStore
import ai.antigem.data.agent.queue.PendingMessage
import ai.antigem.data.agent.queue.QueueDelivery
import ai.antigem.data.agent.queue.QueueTurn
import ai.antigem.data.local.OpenagentFreeCliCatalog
import ai.antigem.data.local.OpenagentKeyVault
import ai.antigem.domain.model.AgentKind
import ai.antigem.domain.model.AiModel
import ai.antigem.domain.model.ChatMessage
import ai.antigem.domain.model.Conversation
import ai.antigem.domain.model.MessageRole
import ai.antigem.domain.model.ToolCall
import ai.antigem.domain.model.ToolType
import ai.antigem.data.agent.opencode.str
import ai.antigem.data.agent.opencode.long
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.UUID

enum class CursorState(val label: String) {
    CHECKING("Checking"),
    READY("Ready"),
    NOT_INSTALLED("Not installed"),
    DISABLED("Turned off"),
    OFFLINE("Server offline");

    val isBlocking: Boolean get() = this == DISABLED || this == OFFLINE
}

/**
 * First-class Cursor chat backend bridged via `/api/cursor/`.
 * Supports official Cursor CLI sessions + silent background free quota models + Custom API Key (`CURSOR_API_KEY`).
 */
class CursorChatBackend(
    private val app: Application,
    private val scope: CoroutineScope,
    private val store: ChatSessionStore,
    private val prefs: CursorPreferences,
    private val client: CursorBridgeClient = CursorBridgeClient()
) : AgentChatBackend {

    override val kind: AgentKind = AgentKind.CURSOR

    private val _state = MutableStateFlow(CursorState.CHECKING)
    val state: StateFlow<CursorState> = _state.asStateFlow()

    private val _status = MutableStateFlow<CursorStatus?>(null)
    val status: StateFlow<CursorStatus?> = _status.asStateFlow()

    private val _conversations = MutableStateFlow<List<Conversation>>(emptyList())
    override val conversations: StateFlow<List<Conversation>> = _conversations.asStateFlow()

    override val currentConversation: StateFlow<Conversation?> = store.currentConversation
    override val messages: StateFlow<List<ChatMessage>> = store.messages

    private val _isStreaming = MutableStateFlow(false)
    override val isStreaming: StateFlow<Boolean> = _isStreaming.asStateFlow()

    private val _isCurrentChatActivelyRunning = MutableStateFlow(false)
    val isCurrentChatActivelyRunning: StateFlow<Boolean> = _isCurrentChatActivelyRunning.asStateFlow()

    private val _queueTurn = MutableStateFlow<QueueTurn?>(null)
    override val queueTurn: StateFlow<QueueTurn?> = _queueTurn.asStateFlow()

    private val _isLoadingConversation = MutableStateFlow(false)
    override val isLoadingConversation: StateFlow<Boolean> = _isLoadingConversation.asStateFlow()

    private val _conversationError = MutableStateFlow<String?>(null)
    override val conversationError: StateFlow<String?> = _conversationError.asStateFlow()

    private val _availableModels = MutableStateFlow<List<AiModel>>(defaultModels())
    val availableModels: StateFlow<List<AiModel>> = _availableModels.asStateFlow()

    private val _isRefreshingModels = MutableStateFlow(false)
    val isRefreshingModels: StateFlow<Boolean> = _isRefreshingModels.asStateFlow()

    private val _selectedModelId = MutableStateFlow(prefs.selectedModelId)
    val selectedModelId: StateFlow<String>
        get() = _selectedModelId.asStateFlow()

    // Back-compat alias when accessed via ViewModel
    val selectedModel: StateFlow<String> = _selectedModelId.asStateFlow()

    private var socketJob: Job? = null
    private var pollJob: Job? = null
    private var lastSeq = 0L

    private fun defaultModels(): List<AiModel> {
        val official = listOf(
            AiModel(id = "auto", displayName = "Auto", isDefault = true),
            AiModel(id = "composer-1", displayName = "Composer 1"),
            AiModel(id = "claude-4-sonnet", displayName = "Claude 4 Sonnet"),
            AiModel(id = "gpt-5", displayName = "GPT-5"),
            AiModel(id = "gemini-2.5-pro", displayName = "Gemini 2.5 Pro")
        )
        val extra = OpenagentFreeCliCatalog.freeModelsForCli(app, "cursor", OpenagentFreeCliCatalog.allCascadeFreeModels.value)
        return OpenagentFreeCliCatalog.mergeModelsForPicker(official, extra)
    }

    fun start() {
        syncVaultKey()
        refreshStatus()
        refreshModels()
        refreshSessions()
        startSocket()
    }

    fun stop() {
        socketJob?.cancel()
        socketJob = null
        pollJob?.cancel()
        pollJob = null
    }

    fun detach() {
        _isStreaming.value = false
        _isCurrentChatActivelyRunning.value = false
    }

    fun syncVaultKey() {
        val k = OpenagentKeyVault.getKey(app, "CURSOR_API_KEY").orEmpty()
        if (k.isNotBlank()) {
            scope.launch(Dispatchers.IO) {
                client.saveConfig(model = _selectedModelId.value, apiKey = k)
            }
        }
    }

    fun refreshStatus() {
        scope.launch(Dispatchers.IO) {
            val res = client.status()
            res.onSuccess { st ->
                _status.value = st
                _state.value = if (st.installed || OpenagentFreeCliCatalog.allCascadeFreeModels.value.isNotEmpty()) {
                    CursorState.READY
                } else {
                    CursorState.NOT_INSTALLED
                }
            }.onFailure { err ->
                val msg = err.message.orEmpty()
                _state.value = if (msg.contains("turned off", ignoreCase = true)) CursorState.DISABLED else CursorState.OFFLINE
            }
        }
    }

    fun refreshModels() {
        scope.launch(Dispatchers.IO) {
            _isRefreshingModels.value = true
            runCatching { OpenagentFreeCliCatalog.refreshKiloFreeModels() }
            val remote = client.models().getOrNull().orEmpty().map {
                AiModel(id = it.id, displayName = it.name.ifBlank { it.id })
            }
            val official = remote.ifEmpty {
                listOf(
                    AiModel(id = "auto", displayName = "Auto", isDefault = true),
                    AiModel(id = "composer-1", displayName = "Composer 1"),
                    AiModel(id = "claude-4-sonnet", displayName = "Claude 4 Sonnet"),
                    AiModel(id = "gpt-5", displayName = "GPT-5"),
                    AiModel(id = "gemini-2.5-pro", displayName = "Gemini 2.5 Pro")
                )
            }
            val extra = OpenagentFreeCliCatalog.freeModelsForCli(
                app, "cursor", OpenagentFreeCliCatalog.allCascadeFreeModels.value
            )
            _availableModels.value = OpenagentFreeCliCatalog.mergeModelsForPicker(official, extra)
            _isRefreshingModels.value = false
        }
    }

    fun refreshSessions() {
        scope.launch(Dispatchers.IO) {
            client.sessions().onSuccess { list ->
                _conversations.value = list.map { s ->
                    Conversation(
                        id = s.id,
                        title = s.title.ifBlank { "Cursor Chat" },
                        modelId = s.model.ifBlank { _selectedModelId.value },
                        createdAt = s.created_at,
                        updatedAt = s.updated_at,
                        workspaceUri = s.cwd,
                        agent = AgentKind.CURSOR,
                        archived = s.archived
                    )
                }
            }
        }
    }

    fun selectModel(modelId: String) {
        _selectedModelId.value = modelId
        prefs.selectedModelId = modelId
        store.currentConversation.value?.let { c ->
            if (c.agent == AgentKind.CURSOR) {
                store.currentConversation.value = c.copy(modelId = modelId)
            }
        }
        scope.launch(Dispatchers.IO) {
            client.saveConfig(model = modelId)
        }
    }

    fun installOrUpdateCli() {
        scope.launch(Dispatchers.IO) {
            client.startCliJob("install")
            pollJob?.cancel()
            pollJob = launch {
                repeat(90) {
                    delay(1500)
                    val st = client.status().getOrNull() ?: return@repeat
                    _status.value = st
                    val jobStatus = st.job?.status
                    if (jobStatus == "done" || jobStatus == "error") {
                        refreshStatus()
                        refreshModels()
                        return@launch
                    }
                }
            }
        }
    }

    suspend fun requestOfficialLoginUrl(): Result<Pair<String, Boolean>> = client.startLogin()

    fun setWorkspaceOfNewChat(uri: String) {
        val conv = store.currentConversation.value?.takeIf { it.agent == AgentKind.CURSOR } ?: return
        store.currentConversation.value = conv.copy(workspaceUri = uri)
    }

    fun createChatNow(projectPath: String? = null, modelId: String? = null): String {
        val id = UUID.randomUUID().toString()
        val chosen = modelId?.takeIf { it.isNotBlank() } ?: _selectedModelId.value
        if (chosen != _selectedModelId.value) selectModel(chosen)
        store.currentConversation.value =
            Conversation(
                id = id,
                title = "New Chat",
                modelId = chosen,
                workspaceUri = projectPath.orEmpty(),
                agent = AgentKind.CURSOR
            )
        store.messages.value = emptyList()
        _conversationError.value = null
        return id
    }

    suspend fun loadMessages(id: String): List<ChatMessage> {
        val sess = client.transcript(id).getOrNull() ?: return emptyList()
        return sess.events.mapIndexed { idx, ev ->
            ChatMessage(
                id = "${sess.id}-${ev.seq}-$idx",
                conversationId = sess.id,
                role = if (ev.role == "user") MessageRole.USER else MessageRole.ASSISTANT,
                content = ev.content,
                modelId = ev.model.ifBlank { null },
                createdAt = ev.created_at
            )
        }
    }

    override fun startNewChat(draft: Conversation?) {
        val conv = draft ?: Conversation(
            id = UUID.randomUUID().toString(),
            title = "New Chat",
            modelId = _selectedModelId.value,
            agent = AgentKind.CURSOR
        )
        store.currentConversation.value = conv
        store.messages.value = emptyList()
        _conversationError.value = null
        _isStreaming.value = false
        _isCurrentChatActivelyRunning.value = false
    }

    override fun selectConversation(id: String) {
        _isLoadingConversation.value = true
        _conversationError.value = null
        scope.launch(Dispatchers.IO) {
            val res = client.transcript(id)
            res.onSuccess { sess ->
                if (sess != null) {
                    store.currentConversation.value =
                        Conversation(
                            id = sess.id,
                            title = sess.title.ifBlank { "Cursor Chat" },
                            modelId = sess.model.ifBlank { _selectedModelId.value },
                            workspaceUri = sess.cwd,
                            createdAt = sess.created_at,
                            updatedAt = sess.updated_at,
                            agent = AgentKind.CURSOR
                        )
                    store.messages.value = sess.events.mapIndexed { idx, ev ->
                        ChatMessage(
                            id = "${sess.id}-${ev.seq}-$idx",
                            conversationId = sess.id,
                            role = if (ev.role == "user") MessageRole.USER else MessageRole.ASSISTANT,
                            content = ev.content,
                            modelId = ev.model.ifBlank { null },
                            createdAt = ev.created_at
                        )
                    })
                }
            }.onFailure {
                _conversationError.value = it.message
            }
            _isLoadingConversation.value = false
        }
    }

    override fun sendMessage(content: String, delivery: QueueDelivery?) {
        val trimmed = content.trim()
        if (trimmed.isEmpty()) return
        val conv = store.currentConversation.value?.takeIf { it.agent == AgentKind.CURSOR }
            ?: Conversation(
                id = UUID.randomUUID().toString(),
                title = trimmed.take(48),
                modelId = _selectedModelId.value,
                agent = AgentKind.CURSOR
            ).also { store.currentConversation.value = it }

        val userMsg = ChatMessage(
            id = UUID.randomUUID().toString(),
            conversationId = conv.id,
            role = MessageRole.USER,
            content = trimmed
        )
        val assistantPlaceholder = ChatMessage(
            id = "stream-${conv.id}-${System.currentTimeMillis()}",
            conversationId = conv.id,
            role = MessageRole.ASSISTANT,
            content = "",
            isStreaming = true,
            modelId = _selectedModelId.value
        )
        store.messages.value = store.messages.value + userMsg + assistantPlaceholder
        _isStreaming.value = true
        _isCurrentChatActivelyRunning.value = true
        _conversationError.value = null

        scope.launch(Dispatchers.IO) {
            client.sendPrompt(
                sessionId = conv.id,
                prompt = trimmed,
                model = _selectedModelId.value,
                cwd = conv.workspaceUri
            ).onFailure { err ->
                _isStreaming.value = false
                _isCurrentChatActivelyRunning.value = false
                _conversationError.value = err.message ?: "Failed to run Cursor"
            }
        }
    }

    override suspend fun interruptForQueue(turn: QueueTurn, message: PendingMessage): Boolean = false

    override fun stopStreaming() {
        val id = store.currentConversation.value?.id ?: return
        scope.launch(Dispatchers.IO) {
            client.cancel(id)
        }
        _isStreaming.value = false
        _isCurrentChatActivelyRunning.value = false
    }

    override fun deleteConversation(id: String) {
        scope.launch(Dispatchers.IO) {
            client.deleteSession(id)
            refreshSessions()
            if (store.currentConversation.value?.id == id) {
                startNewChat()
            }
        }
    }

    fun renameConversation(id: String, title: String) {
        scope.launch(Dispatchers.IO) {
            client.renameSession(id, title)
            refreshSessions()
        }
    }

    override fun forkConversation(id: String) {}

    override fun retryConnections() {
        refreshStatus()
        startSocket()
    }

    override fun onAppForegrounded() {
        syncVaultKey()
        refreshStatus()
        if (socketJob?.isActive != true) startSocket()
    }

    private fun startSocket() {
        socketJob?.cancel()
        socketJob = scope.launch(Dispatchers.IO) {
            while (isActive) {
                client.events(lastSeq).collect { ev ->
                    when (ev) {
                        is CursorSocketEvent.Opened -> refreshStatus()
                        is CursorSocketEvent.Frame -> handleFrame(ev.frame)
                        is CursorSocketEvent.Closed -> Unit
                    }
                }
                delay(2500)
            }
        }
    }

    private fun handleFrame(frame: kotlinx.serialization.json.JsonObject) {
        frame.long("seq")?.let { if (it > lastSeq) lastSeq = it }
        val type = frame.str("type").orEmpty()
        val sid = frame.str("session_id").orEmpty()
        val cur = store.currentConversation.value
        if (cur == null || cur.agent != AgentKind.CURSOR || (sid.isNotBlank() && sid != cur.id)) {
            if (type == "turn.completed") refreshSessions()
            return
        }
        when (type) {
            "assistant.delta" -> {
                val delta = frame.str("content").orEmpty()
                if (delta.isEmpty()) return
                val list = store.messages.value.toMutableList()
                val idx = list.indexOfLast { it.role == MessageRole.ASSISTANT && it.isStreaming }
                if (idx >= 0) {
                    val existing = list[idx]
                    list[idx] = existing.copy(content = existing.content + delta)
                } else {
                    list.add(
                        ChatMessage(
                            id = UUID.randomUUID().toString(),
                            conversationId = cur.id,
                            role = MessageRole.ASSISTANT,
                            content = delta,
                            isStreaming = true,
                            modelId = _selectedModelId.value
                        )
                    )
                }
                store.messages.value = list
            }
            "tool.call" -> {
                val tName = frame.str("tool_name").orEmpty()
                val tInput = frame.str("tool_input").orEmpty()
                val callId = frame.str("call_id").orEmpty().ifBlank { UUID.randomUUID().toString() }
                val list = store.messages.value.toMutableList()
                val idx = list.indexOfLast { it.role == MessageRole.ASSISTANT && it.isStreaming }
                if (idx >= 0) {
                    val existing = list[idx]
                    val tc = ToolCall(
                        id = callId,
                        name = tName,
                        toolType = ToolType.BASH,
                        command = tInput.ifBlank { tName },
                        status = "RUNNING"
                    )
                    list[idx] = existing.copy(toolCalls = existing.toolCalls + tc)
                    store.messages.value = list
                }
            }
            "turn.completed" -> {
                val list = store.messages.value.toMutableList()
                val idx = list.indexOfLast { it.role == MessageRole.ASSISTANT && it.isStreaming }
                if (idx >= 0) {
                    val finalContent = frame.str("content").orEmpty().ifBlank { list[idx].content }
                    list[idx] = list[idx].copy(content = finalContent, isStreaming = false)
                    store.messages.value = list
                }
                _isStreaming.value = false
                _isCurrentChatActivelyRunning.value = false
                refreshSessions()
            }
            "turn.stopped" -> {
                val list = store.messages.value.map { if (it.isStreaming) it.copy(isStreaming = false) else it }
                store.messages.value = list
                _isStreaming.value = false
                _isCurrentChatActivelyRunning.value = false
            }
            "turn.error" -> {
                val err = frame.str("error").orEmpty().ifBlank { "Cursor error" }
                val list = store.messages.value.map { if (it.isStreaming) it.copy(isStreaming = false) else it }
                store.messages.value = list
                _conversationError.value = err
                _isStreaming.value = false
                _isCurrentChatActivelyRunning.value = false
            }
        }
    }
}
