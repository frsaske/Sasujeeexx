package com.termuxagent.data.agent

import com.termuxagent.data.api.ChatMessage
import com.termuxagent.data.api.ChatRequest
import com.termuxagent.data.api.ChatStreamEvent
import com.termuxagent.data.api.OpenAIClient
import com.termuxagent.data.api.ToolCall
import com.termuxagent.data.api.ToolCallFunction
import com.termuxagent.data.settings.AppSettings
import com.termuxagent.data.settings.DEFAULT_SYSTEM_PROMPT
import com.termuxagent.data.settings.FreeApiConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.isActive
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/**
 * Events the UI renders live. Each event corresponds to a discrete update
 * (text delta, tool call, tool result, completion, error).
 */
sealed class AgentEvent {
    /** A streaming text delta for the assistant's prose. */
    data class TextDelta(val text: String) : AgentEvent()
    /** A new tool call has begun (we have id + name). */
    data class ToolCallStart(val toolCallId: String, val name: String) : AgentEvent()
    /** Args for an in-flight tool call were updated (cumulative string). */
    data class ToolCallArgs(val toolCallId: String, val argsRaw: String) : AgentEvent()
    /** Tool call args are complete and execution is starting. */
    data class ToolCallRunning(val toolCallId: String, val name: String, val argsRaw: String) : AgentEvent()
    /** A tool finished. [output] is the tool's reply that will be sent back to the model. */
    data class ToolResultEvent(
        val toolCallId: String,
        val name: String,
        val ok: Boolean,
        val output: String,
        val meta: Map<String, String>
    ) : AgentEvent()
    /** Beginning a new round-trip with the model (after tool results were appended). */
    data class Iteration(val n: Int) : AgentEvent()
    /** Token usage for the latest model round-trip. */
    data class TokenUsage(
        val promptTokens: Int,
        val completionTokens: Int,
        val totalTokens: Int,
        val isEstimated: Boolean
    ) : AgentEvent()
    /** The agent finished (either because the model stopped calling tools, or hit max iter). */
    data class Done(val reason: String, val iterations: Int) : AgentEvent()
    /** Something went wrong. */
    data class Error(val message: String) : AgentEvent()
}

/**
 * Runs the agent loop. The caller supplies prior chat history (already in
 * OpenAI message format) plus the user's new message text. The flow emits
 * AgentEvents; the caller is responsible for updating UI state in response.
 *
 * The flow is cold — collect it to start the loop. Cancelling collection
 * cancels the in-flight HTTP request + any tool execution.
 */
class Agent(
    private val settings: AppSettings,
    private val registry: ToolRegistry,
    private val client: OpenAIClient
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /**
     * @param history prior OpenAI-format messages (system prompt will be prepended by us)
     * @param userInput the user's new message
     */
    fun run(history: List<ChatMessage>, userInput: String): Flow<AgentEvent> = flow {
        require(settings.isConfigured) {
            emit(AgentEvent.Error("API not configured. Set API key, base URL, and model in Settings."))
            return@flow
        }

        val messages = buildList {
            val userPrompt = settings.systemPrompt.ifBlank { DEFAULT_SYSTEM_PROMPT }
            val tierDirective = if (settings.isUsingFreeApi) "\n\n${settings.freeTier.thinkingDirective}" else ""
            val effectiveSystemPrompt = if (settings.casualMode) {
                "$userPrompt$tierDirective"
            } else {
                "$userPrompt$tierDirective\n\n$CORE_SYSTEM_PROMPT"
            }
            add(ChatMessage(role = "system", content = effectiveSystemPrompt))
            addAll(history)
            add(ChatMessage(role = "user", content = userInput))
        }
        val useTools = registry.names().isNotEmpty() && !isTrivialGreeting(userInput, history)
        val toolDefs = if (useTools) registry.toolDefs() else null
        var iterations = 0
        val maxIter = settings.maxIterations

        // Working copy of the conversation we mutate as the loop progresses.
        val convo = messages.toMutableList()
        var lastIterToolStart = convo.size

        try {
            while (iterations < maxIter) {
                iterations++
                emit(AgentEvent.Iteration(iterations))

                if (iterations > 2) {
                    compactOlderInLoopMessages(convo, beforeIndex = lastIterToolStart)
                }

                val effectiveTemp = if (settings.isUsingFreeApi) {
                    settings.freeTier.temperature.toDouble()
                } else {
                    settings.temperature.toDouble()
                }
                val effectiveMaxTokens = when {
                    settings.fastMode -> 1024
                    settings.isUsingFreeApi -> settings.freeTier.maxTokens
                    else -> null
                }

                val request = ChatRequest(
                    model = settings.effectiveModel,
                    messages = convo.toList(),
                    temperature = effectiveTemp,
                    stream = true,
                    tools = toolDefs,
                    toolChoice = if (toolDefs != null) "auto" else null,
                    maxTokens = effectiveMaxTokens
                )

                // Accumulators for the streaming assistant turn.
                val textBuf = StringBuilder()
                // toolCallId -> (name, argsBuffer)
                val toolCalls = LinkedHashMap<String, Pair<String, StringBuilder>>()
                // Order of tool call ids as they arrived (so we can emit in order).
                val toolOrder = mutableListOf<String>()
                var finishReason: String? = null
                var streamError: String? = null
                var reportedUsage: ChatStreamEvent.UsageUpdate? = null

                client.streamChat(request).collect { ev ->
                    when (ev) {
                        is ChatStreamEvent.Delta -> {
                            if (ev.text.isNotEmpty()) {
                                textBuf.append(ev.text)
                                emit(AgentEvent.TextDelta(ev.text))
                            }
                        }
                        is ChatStreamEvent.ToolCallStart -> {
                            val id = ev.id.ifBlank { "call_${toolOrder.size}_${System.currentTimeMillis()}" }
                            if (id !in toolCalls) {
                                toolCalls[id] = ev.name to StringBuilder()
                                toolOrder.add(id)
                                emit(AgentEvent.ToolCallStart(id, ev.name))
                            }
                        }
                        is ChatStreamEvent.ToolCallArgs -> {
                            val id = toolOrder.getOrNull(ev.index) ?: toolOrder.lastOrNull() ?: return@collect
                            toolCalls[id]?.second?.append(ev.argsDelta)
                            emit(AgentEvent.ToolCallArgs(id, toolCalls[id]!!.second.toString()))
                        }
                        is ChatStreamEvent.UsageUpdate -> {
                            reportedUsage = ev
                        }
                        is ChatStreamEvent.Done -> {
                            finishReason = ev.finishReason ?: finishReason
                        }
                        is ChatStreamEvent.Error -> {
                            streamError = ev.message
                        }
                    }
                }

                streamError?.let {
                    emit(AgentEvent.Error(FreeApiConfig.sanitizeError(it, settings.isUsingFreeApi)))
                    return@flow
                }

                val usage = reportedUsage
                if (usage != null) {
                    emit(AgentEvent.TokenUsage(usage.promptTokens, usage.completionTokens, usage.totalTokens, isEstimated = false))
                } else {
                    val promptChars = convo.sumOf { (it.content?.length ?: 0) + (it.toolCalls?.sumOf { tc -> tc.function.name.length + tc.function.arguments.length } ?: 0) }
                    val outChars = textBuf.length + toolCalls.values.sumOf { (name, args) -> name.length + args.length }
                    val estIn = (promptChars / 4).coerceAtLeast(1)
                    val estOut = (outChars / 4).coerceAtLeast(1)
                    emit(AgentEvent.TokenUsage(estIn, estOut, estIn + estOut, isEstimated = true))
                }

                val assistantMsg = ChatMessage(
                    role = "assistant",
                    content = textBuf.toString().ifBlank { null },
                    toolCalls = if (toolOrder.isEmpty()) null else toolOrder.map { id ->
                        val (name, argsBuf) = toolCalls[id]!!
                        ToolCall(
                            id = id,
                            function = ToolCallFunction(name = name, arguments = argsBuf.toString())
                        )
                    }
                )
                convo.add(assistantMsg)

                if (toolOrder.isEmpty()) {
                    emit(AgentEvent.Done(finishReason ?: "stop", iterations))
                    return@flow
                }

                lastIterToolStart = convo.size
                for (id in toolOrder) {
                    val (name, argsBuf) = toolCalls[id]!!
                    val argsRaw = argsBuf.toString()
                    emit(AgentEvent.ToolCallRunning(id, name, argsRaw))

                    val parsedArgs: JsonObject = parseArgs(argsRaw)
                    val result = runCatching { registry.invoke(name, parsedArgs) }
                        .getOrElse { e ->
                            com.termuxagent.data.agent.tools.ToolResult(
                                ok = false,
                                output = "Tool threw: ${e.message}"
                            )
                        }
                    emit(AgentEvent.ToolResultEvent(id, name, result.ok, result.output, result.meta))
                    convo.add(
                        ChatMessage(
                            role = "tool",
                            content = result.toMessage().take(5_000),
                            toolCallId = id,
                            name = name
                        )
                    )
                }
            }

            emit(AgentEvent.Done("max_iterations ($maxIter)", iterations))
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            emit(AgentEvent.Error(FreeApiConfig.sanitizeError(t.message ?: t::class.simpleName, settings.isUsingFreeApi)))
        }
    }

    private fun compactOlderInLoopMessages(convo: MutableList<ChatMessage>, beforeIndex: Int) {
        val limit = beforeIndex.coerceAtMost(convo.size)
        for (i in 0 until limit) {
            val m = convo[i]
            if (m.role == "tool" && (m.content?.length ?: 0) > 320) {
                convo[i] = m.copy(content = m.content!!.take(320) + "…[trimmed]")
            } else if (m.role == "assistant" && m.toolCalls != null) {
                val compactedCalls = m.toolCalls.map { tc ->
                    if (tc.function.arguments.length > 500) {
                        tc.copy(function = tc.function.copy(arguments = compactArgsJson(tc.function.arguments)))
                    } else tc
                }
                convo[i] = m.copy(toolCalls = compactedCalls)
            }
        }
    }

    private fun compactArgsJson(raw: String): String {
        val obj = parseArgs(raw)
        val path = (obj["path"] as? JsonPrimitive)?.content
        return if (path != null) """{"path":"$path","omitted":true}""" else raw.take(300)
    }

    private fun isTrivialGreeting(userInput: String, history: List<ChatMessage>): Boolean {
        if (history.size > 4) return false
        val cleaned = userInput.trim().lowercase().trimEnd('!', '.', '?')
        return cleaned in TRIVIAL_GREETINGS
    }

    private fun parseArgs(raw: String): JsonObject {
        if (raw.isBlank()) return JsonObject(emptyMap())
        return runCatching {
            json.parseToJsonElement(raw) as? JsonObject ?: JsonObject(emptyMap())
        }.getOrElse { JsonObject(emptyMap()) }
    }

    companion object {
        private val TRIVIAL_GREETINGS = setOf(
            "hi", "hii", "hello", "helo", "hey", "yo", "yoo", "sup",
            "ok", "okay", "k", "thanks", "thank you", "thx", "ty",
            "bye", "gm", "gn", "good morning", "good night", "cool", "nice"
        )

        private const val CORE_SYSTEM_PROMPT =
            "Tools: write_file, edit_file, read_file, files, shell, web, device. Batch parallel calls; be concise; don't re-read files just written."
    }
}
