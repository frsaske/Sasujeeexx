package com.termuxagent.data.chat

import com.termuxagent.data.api.ChatMessage
import com.termuxagent.data.api.ToolCall
import com.termuxagent.data.api.ToolCallFunction

/**
 * Converts UI conversation messages into OpenAI wire format with a sliding
 * history window and automatic compaction of older tool outputs & large args
 * so multi-turn chats don't re-burn thousands of tokens per message.
 */
fun List<UiMessage>.toWireFormat(): List<ChatMessage> = buildList {
    val window = this@toWireFormat.takeLast(12)
    val recentThreshold = (window.size - 2).coerceAtLeast(0)

    for ((idx, msg) in window.withIndex()) {
        val isOlderTurn = idx < recentThreshold
        when (msg) {
            is UiMessage.User -> {
                if (msg.text.isNotBlank()) add(ChatMessage(role = "user", content = msg.text))
            }
            is UiMessage.Assistant -> {
                val textParts = msg.blocks.filterIsInstance<AssistantBlock.Text>().joinToString("") { it.text }
                val toolCalls = msg.blocks.filterIsInstance<AssistantBlock.ToolCall>()
                    .filter { it.status != ToolCallStatus.STREAMING }
                    .map { tc ->
                        val args = if (isOlderTurn && tc.argsRaw.length > 400) {
                            tc.argsRaw.take(240) + "…[trimmed]"
                        } else {
                            tc.argsRaw
                        }
                        ToolCall(
                            id = tc.toolCallId,
                            function = ToolCallFunction(name = tc.name, arguments = args)
                        )
                    }
                add(
                    ChatMessage(
                        role = "assistant",
                        content = textParts.ifBlank { null },
                        toolCalls = toolCalls.ifEmpty { null }
                    )
                )
                for (tc in msg.blocks.filterIsInstance<AssistantBlock.ToolCall>()) {
                    if (tc.status !in setOf(ToolCallStatus.DONE, ToolCallStatus.FAILED)) continue
                    val raw = tc.result ?: continue
                    val maxLen = if (isOlderTurn) 220 else 4_000
                    val trimmed = if (raw.length > maxLen) raw.take(maxLen) + "…[trimmed]" else raw
                    add(
                        ChatMessage(
                            role = "tool",
                            content = (if (tc.ok != true) "[ERROR] " else "") + trimmed,
                            toolCallId = tc.toolCallId,
                            name = tc.name
                        )
                    )
                }
            }
        }
    }
}
