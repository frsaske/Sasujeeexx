package com.termuxagent.data.agent.tools

import com.termuxagent.data.workspace.WorkspaceManager
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Consolidated internet tool (`web`): search, read, fetch, download.
 * Replaces 4 separate tool schemas with one compact schema (~60 tokens).
 */
class WebTool(
    private val searchTool: WebSearchTool,
    private val readTool: WebReadTool,
    private val fetchTool: HttpFetchTool,
    private val downloadTool: DownloadUrlTool
) : AgentTool {
    override val name = "web"
    override val description = "Web ops: search, read, fetch, download."
    override val parametersSchema = objSchema(
        properties = mapOf(
            "op" to strProp(enum = listOf("search", "read", "fetch", "download")),
            "target" to strProp(),
            "path" to strProp(),
            "method" to strProp(enum = listOf("GET", "POST", "PUT", "DELETE")),
            "body" to strProp()
        ),
        required = listOf("op", "target")
    )

    override suspend fun invoke(args: JsonObject): ToolResult {
        val op = args["op"]?.jsonPrimitive?.content?.lowercase()
            ?: return ToolResult(false, "Missing 'op'.")
        val target = args["target"]?.jsonPrimitive?.content
            ?: args["url"]?.jsonPrimitive?.content
            ?: args["query"]?.jsonPrimitive?.content
            ?: return ToolResult(false, "Missing 'target'.")

        return when (op) {
            "search" -> searchTool.invoke(buildJsonObject {
                put("query", JsonPrimitive(target))
                args["num_results"]?.let { put("num_results", it) }
            })
            "read" -> readTool.invoke(buildJsonObject {
                put("url", JsonPrimitive(target))
                args["max_chars"]?.let { put("max_chars", it) }
            })
            "fetch" -> fetchTool.invoke(buildJsonObject {
                put("url", JsonPrimitive(target))
                args["method"]?.let { put("method", it) }
                args["headers"]?.let { put("headers", it) }
                args["body"]?.let { put("body", it) }
                args["timeout_ms"]?.let { put("timeout_ms", it) }
            })
            "download" -> downloadTool.invoke(buildJsonObject {
                put("url", JsonPrimitive(target))
                args["path"]?.let { put("path", it) }
            })
            else -> ToolResult(false, "Unknown web op: $op")
        }
    }
}
