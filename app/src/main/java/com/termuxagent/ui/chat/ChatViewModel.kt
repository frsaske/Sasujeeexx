package com.termuxagent.ui.chat

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.termuxagent.data.agent.Agent
import com.termuxagent.data.agent.AgentEvent
import com.termuxagent.data.agent.ToolRegistry
import com.termuxagent.data.agent.tools.ToolResult
import com.termuxagent.data.api.ChatMessage
import com.termuxagent.data.api.OpenAIClient
import com.termuxagent.data.chat.AssistantBlock
import com.termuxagent.data.chat.SessionStore
import com.termuxagent.data.chat.StoredSession
import com.termuxagent.data.chat.ToolCallStatus
import com.termuxagent.data.chat.UiMessage
import com.termuxagent.data.chat.deriveTitle
import com.termuxagent.data.chat.toStored
import com.termuxagent.data.chat.toUi
import com.termuxagent.data.chat.toWireFormat
import com.termuxagent.data.settings.AppSettings
import com.termuxagent.data.settings.FreeApiConfig
import com.termuxagent.data.settings.SettingsStore
import com.termuxagent.data.settings.TokenUsageStats
import com.termuxagent.data.settings.TokenUsageStore
import com.termuxagent.data.workspace.WorkspaceManager
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ChatUiState(
    val messages: List<UiMessage> = emptyList(),
    val isRunning: Boolean = false,
    val error: String? = null,
    val settings: AppSettings = AppSettings(),
    val needsConfig: Boolean = false,
    val currentSessionId: String? = null,
    val sessions: List<SessionStore.SessionMeta> = emptyList(),
    val showSessionList: Boolean = false,
    val chatTokens: Int = 0,
    val promptTokens: Int = 0,
    val completionTokens: Int = 0,
    val tokenUsage: TokenUsageStats = TokenUsageStats()
)

class ChatViewModel(private val context: Context) : ViewModel() {

    private val _state = MutableStateFlow(ChatUiState())
    val state: StateFlow<ChatUiState> = _state.asStateFlow()

    private var runJob: Job? = null
    private var saveJob: Job? = null
    private val sessionStore = SessionStore(context)

    init {
        // Observe settings continuously.
        viewModelScope.launch {
            SettingsStore.flow(context).collect { s ->
                _state.update { it.copy(settings = s, needsConfig = !s.isConfigured) }
            }
        }
        // Observe daily & all-time token usage continuously (and refresh date on launch).
        viewModelScope.launch {
            TokenUsageStore.ensureDateFresh(context)
            TokenUsageStore.flow(context).collect { stats ->
                _state.update { it.copy(tokenUsage = stats) }
            }
        }
        // Load the most recent session (or start fresh).
        viewModelScope.launch {
            val sessions = sessionStore.listSessions()
            val mostRecent = sessions.firstOrNull()
            if (mostRecent != null) {
                val loaded = sessionStore.loadSession(mostRecent.id)
                if (loaded != null) {
                    val uiMsgs = loaded.messages.toUi()
                    val (inTok, outTok) = estimateSessionTokens(uiMsgs)
                    _state.update {
                        it.copy(
                            messages = uiMsgs,
                            currentSessionId = loaded.id,
                            sessions = sessions,
                            promptTokens = inTok,
                            completionTokens = outTok,
                            chatTokens = inTok + outTok
                        )
                    }
                    return@launch
                }
            }
            // No sessions — create a new one.
            val newSession = sessionStore.createSession()
            sessionStore.saveSession(newSession)
            _state.update {
                it.copy(
                    currentSessionId = newSession.id,
                    sessions = sessionStore.listSessions()
                )
            }
        }
    }

    fun reloadSettings() { /* no-op: observed continuously */ }

    fun setFreeTierMode(tierId: String) {
        viewModelScope.launch {
            SettingsStore.update(context) { it.copy(freeTierMode = tierId) }
        }
    }

    fun refreshUsageDate() {
        viewModelScope.launch {
            TokenUsageStore.ensureDateFresh(context)
        }
    }

    fun toggleSessionList() {
        _state.update { it.copy(showSessionList = !it.showSessionList) }
    }

    fun hideSessionList() {
        _state.update { it.copy(showSessionList = false) }
    }

    fun newSession() {
        // Save current first.
        saveCurrentSession()
        val newSession = sessionStore.createSession()
        sessionStore.saveSession(newSession)
        _state.update {
            it.copy(
                messages = emptyList(),
                currentSessionId = newSession.id,
                sessions = sessionStore.listSessions(),
                showSessionList = false,
                error = null,
                chatTokens = 0,
                promptTokens = 0,
                completionTokens = 0
            )
        }
    }

    fun switchToSession(id: String) {
        if (id == _state.value.currentSessionId) {
            _state.update { it.copy(showSessionList = false) }
            return
        }
        saveCurrentSession()
        val loaded = sessionStore.loadSession(id)
        if (loaded != null) {
            val uiMsgs = loaded.messages.toUi()
            val (inTok, outTok) = estimateSessionTokens(uiMsgs)
            _state.update {
                it.copy(
                    messages = uiMsgs,
                    currentSessionId = id,
                    showSessionList = false,
                    error = null,
                    promptTokens = inTok,
                    completionTokens = outTok,
                    chatTokens = inTok + outTok
                )
            }
        }
    }

    fun deleteSession(id: String) {
        sessionStore.deleteSession(id)
        val remaining = sessionStore.listSessions()
        if (id == _state.value.currentSessionId) {
            // We deleted the current session — switch to the next available or create new
            val next = remaining.firstOrNull()
            if (next != null) {
                val loaded = sessionStore.loadSession(next.id)
                val uiMsgs = loaded?.messages?.toUi() ?: emptyList()
                val (inTok, outTok) = estimateSessionTokens(uiMsgs)
                _state.update {
                    it.copy(
                        messages = uiMsgs,
                        currentSessionId = next.id,
                        sessions = remaining,
                        promptTokens = inTok,
                        completionTokens = outTok,
                        chatTokens = inTok + outTok
                    )
                }
            } else {
                val newSession = sessionStore.createSession()
                sessionStore.saveSession(newSession)
                _state.update {
                    it.copy(
                        messages = emptyList(),
                        currentSessionId = newSession.id,
                        sessions = listOf(SessionStore.SessionMeta(newSession.id, newSession.title, newSession.updatedAt, 0)),
                        chatTokens = 0,
                        promptTokens = 0,
                        completionTokens = 0
                    )
                }
            }
        } else {
            _state.update { it.copy(sessions = remaining) }
        }
    }

    private fun saveCurrentSession() {
        val sid = _state.value.currentSessionId ?: return
        val messages = _state.value.messages
        if (messages.isEmpty()) return
        val now = System.currentTimeMillis()
        val existing = sessionStore.loadSession(sid)
        val session = StoredSession(
            id = sid,
            title = existing?.title?.takeIf { it != "New chat" } ?: deriveTitle(messages),
            createdAt = existing?.createdAt ?: now,
            updatedAt = now,
            messages = messages.toStored()
        )
        sessionStore.saveSession(session)
        // Refresh session list in state.
        _state.update { it.copy(sessions = sessionStore.listSessions()) }
    }

    /** Debounced auto-save: saves 1.5s after the last message change. */
    private fun scheduleAutoSave() {
        saveJob?.cancel()
        saveJob = viewModelScope.launch {
            delay(1500)
            saveCurrentSession()
        }
    }

    fun send(text: String) {
        if (text.isBlank() || _state.value.isRunning) return
        val current = _state.value
        if (!current.settings.isConfigured) {
            _state.update { it.copy(error = "Add your API key, base URL, and model in Settings first.") }
            return
        }

        val userText = text.trim()
        runJob = viewModelScope.launch {
            TokenUsageStore.ensureDateFresh(context)
            val latest = _state.value
            if (latest.settings.isUsingFreeApi && latest.tokenUsage.isLimitReached) {
                _state.update { it.copy(error = "Limit reached, add your own API key.") }
                return@launch
            }

            // Append the user message immediately.
            val userMsg = UiMessage.User(text = userText)
            val assistantId = java.util.UUID.randomUUID().toString()
            val assistantMsg = UiMessage.Assistant(
                id = assistantId,
                blocks = emptyList(),
                isStreaming = true
            )
            _state.update { it.copy(messages = it.messages + userMsg + assistantMsg, isRunning = true, error = null) }
            scheduleAutoSave()

            val settings = latest.settings
            val client = OpenAIClient(
                baseUrl = settings.effectiveBaseUrl,
                apiKey = settings.effectiveApiKey,
                sanitizeFreeErrors = settings.isUsingFreeApi
            )
            val registry = ToolRegistry(WorkspaceManager, settings)
            val agent = Agent(settings = settings, registry = registry, client = client)
            val history = (_state.value.messages.dropLast(2)).toWireFormat()

            try {
                agent.run(history = history, userInput = userText).collect { ev ->
                    handleAgentEvent(assistantId, ev)
                    scheduleAutoSave()
                }
            } catch (ce: kotlinx.coroutines.CancellationException) {
                finalizeAssistant(assistantId, cancelled = true)
                throw ce
            } catch (t: Throwable) {
                val cleanErr = FreeApiConfig.sanitizeError(t.message, settings.isUsingFreeApi)
                _state.update { it.copy(error = cleanErr, isRunning = false) }
                finalizeAssistant(assistantId, error = cleanErr)
            } finally {
                _state.update { it.copy(isRunning = false) }
                saveCurrentSession()
            }
        }
    }

    fun stop() {
        runJob?.cancel()
        runJob = null
        _state.update { it.copy(isRunning = false) }
        saveCurrentSession()
    }

    fun clear() {
        if (_state.value.isRunning) stop()
        _state.update { it.copy(messages = emptyList(), error = null, chatTokens = 0, promptTokens = 0, completionTokens = 0) }
        saveCurrentSession()
    }

    fun dismissError() {
        _state.update { it.copy(error = null) }
    }

    private fun handleAgentEvent(assistantId: String, ev: AgentEvent) {
        when (ev) {
            is AgentEvent.TextDelta -> {
                _state.update { st ->
                    st.copy(messages = st.messages.map { m ->
                        if (m.id != assistantId || m !is UiMessage.Assistant) m
                        else {
                            // Find the last Text block (if streaming) and append, else create one.
                            val blocks = m.blocks.toMutableList()
                            val lastText = blocks.lastOrNull() as? AssistantBlock.Text
                            if (lastText != null && lastText.isStreaming) {
                                blocks[blocks.lastIndex] = lastText.copy(text = lastText.text + ev.text)
                            } else {
                                blocks.add(AssistantBlock.Text(text = ev.text, isStreaming = true))
                            }
                            m.copy(blocks = blocks)
                        }
                    })
                }
            }
            is AgentEvent.ToolCallStart -> {
                _state.update { st ->
                    st.copy(messages = st.messages.map { m ->
                        if (m.id != assistantId || m !is UiMessage.Assistant) m
                        else {
                            // Finalize any streaming Text block.
                            val blocks = m.blocks.map { b ->
                                if (b is AssistantBlock.Text && b.isStreaming) b.copy(isStreaming = false) else b
                            }.toMutableList()
                            blocks.add(
                                AssistantBlock.ToolCall(
                                    toolCallId = ev.toolCallId,
                                    name = ev.name,
                                    argsRaw = "",
                                    status = ToolCallStatus.STREAMING
                                )
                            )
                            m.copy(blocks = blocks)
                        }
                    })
                }
            }
            is AgentEvent.ToolCallArgs -> {
                _state.update { st ->
                    st.copy(messages = st.messages.map { m ->
                        if (m.id != assistantId || m !is UiMessage.Assistant) m
                        else {
                            val blocks = m.blocks.map { b ->
                                if (b is AssistantBlock.ToolCall && b.toolCallId == ev.toolCallId) {
                                    b.copy(argsRaw = ev.argsRaw)
                                } else b
                            }
                            m.copy(blocks = blocks)
                        }
                    })
                }
            }
            is AgentEvent.ToolCallRunning -> {
                _state.update { st ->
                    st.copy(messages = st.messages.map { m ->
                        if (m.id != assistantId || m !is UiMessage.Assistant) m
                        else {
                            val blocks = m.blocks.map { b ->
                                if (b is AssistantBlock.ToolCall && b.toolCallId == ev.toolCallId) {
                                    b.copy(status = ToolCallStatus.RUNNING, argsRaw = ev.argsRaw)
                                } else b
                            }
                            m.copy(blocks = blocks)
                        }
                    })
                }
            }
            is AgentEvent.ToolResultEvent -> {
                _state.update { st ->
                    st.copy(messages = st.messages.map { m ->
                        if (m.id != assistantId || m !is UiMessage.Assistant) m
                        else {
                            val blocks = m.blocks.map { b ->
                                if (b is AssistantBlock.ToolCall && b.toolCallId == ev.toolCallId) {
                                    b.copy(
                                        status = if (ev.ok) ToolCallStatus.DONE else ToolCallStatus.FAILED,
                                        result = ev.output,
                                        ok = ev.ok,
                                        meta = ev.meta
                                    )
                                } else b
                            }
                            m.copy(blocks = blocks)
                        }
                    })
                }
            }
            is AgentEvent.Iteration -> {
                // Handled implicitly via tool/thinking states.
            }
            is AgentEvent.TokenUsage -> {
                _state.update { st ->
                    st.copy(
                        promptTokens = st.promptTokens + ev.promptTokens,
                        completionTokens = st.completionTokens + ev.completionTokens,
                        chatTokens = st.chatTokens + ev.totalTokens
                    )
                }
                val isFree = _state.value.settings.isUsingFreeApi
                viewModelScope.launch {
                    TokenUsageStore.recordUsage(
                        context = context,
                        promptTokens = ev.promptTokens,
                        completionTokens = ev.completionTokens,
                        totalTokens = ev.totalTokens,
                        countTowardDailyFree = isFree
                    )
                }
            }
            is AgentEvent.Done -> {
                finalizeAssistant(assistantId)
            }
            is AgentEvent.Error -> {
                val cleanErr = FreeApiConfig.sanitizeError(ev.message, _state.value.settings.isUsingFreeApi)
                _state.update { it.copy(error = cleanErr) }
                finalizeAssistant(assistantId, error = cleanErr)
            }
        }
    }

    private fun estimateSessionTokens(messages: List<UiMessage>): Pair<Int, Int> {
        if (messages.isEmpty()) return 0 to 0
        var inChars = 0
        var outChars = 0
        for (m in messages) {
            when (m) {
                is UiMessage.User -> inChars += m.text.length
                is UiMessage.Assistant -> {
                    for (b in m.blocks) {
                        when (b) {
                            is AssistantBlock.Text -> outChars += b.text.length
                            is AssistantBlock.ToolCall -> {
                                outChars += b.name.length + b.argsRaw.length
                                inChars += (b.result?.length ?: 0).coerceAtMost(4000)
                            }
                        }
                    }
                }
            }
        }
        return (inChars / 4) to (outChars / 4)
    }

    /** Mark the streaming assistant message as finalized. */
    private fun finalizeAssistant(assistantId: String, error: String? = null, cancelled: Boolean = false) {
        _state.update { st ->
            st.copy(
                isRunning = false,
                messages = st.messages.map { m ->
                    if (m.id != assistantId || m !is UiMessage.Assistant) m
                    else {
                        val blocks = m.blocks.map { b ->
                            when (b) {
                                is AssistantBlock.Text -> b.copy(isStreaming = false)
                                is AssistantBlock.ToolCall -> when (b.status) {
                                    ToolCallStatus.STREAMING, ToolCallStatus.RUNNING ->
                                        b.copy(status = ToolCallStatus.FAILED, result = b.result ?: "Interrupted")
                                    else -> b
                                }
                            }
                        }
                        // Drop trailing empty Text blocks (e.g. when only tool calls happened).
                        val cleaned = blocks.filterNot { it is AssistantBlock.Text && it.text.isBlank() }
                        m.copy(blocks = cleaned, isStreaming = false, error = error)
                    }
                }
            )
        }
    }
}
