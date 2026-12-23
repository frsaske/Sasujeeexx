package com.termuxagent.data.agent

import com.termuxagent.data.agent.tools.AgentTool
import com.termuxagent.data.agent.tools.AppendFileTool
import com.termuxagent.data.agent.tools.CopyClipboardTool
import com.termuxagent.data.agent.tools.DeleteTool
import com.termuxagent.data.agent.tools.DeviceTool
import com.termuxagent.data.agent.tools.DownloadUrlTool
import com.termuxagent.data.agent.tools.EditFileTool
import com.termuxagent.data.agent.tools.FileInfoTool
import com.termuxagent.data.agent.tools.FilesTool
import com.termuxagent.data.agent.tools.GrepTool
import com.termuxagent.data.agent.tools.HttpFetchTool
import com.termuxagent.data.agent.tools.ListDirTool
import com.termuxagent.data.agent.tools.ListInterpretersTool
import com.termuxagent.data.agent.tools.MkdirTool
import com.termuxagent.data.agent.tools.OpenUrlTool
import com.termuxagent.data.agent.tools.ReadFileTool
import com.termuxagent.data.agent.tools.ShareFileTool
import com.termuxagent.data.agent.tools.ShellTool
import com.termuxagent.data.agent.tools.ToolResult
import com.termuxagent.data.agent.tools.TreeTool
import com.termuxagent.data.agent.tools.WebReadTool
import com.termuxagent.data.agent.tools.WebSearchTool
import com.termuxagent.data.agent.tools.WebTool
import com.termuxagent.data.agent.tools.WriteFileTool
import com.termuxagent.data.api.ToolDef
import com.termuxagent.data.api.ToolFunction
import com.termuxagent.data.settings.AppSettings
import com.termuxagent.data.workspace.WorkspaceManager
import kotlinx.serialization.json.JsonObject

/**
 * Holds the tool implementations and produces a compact OpenAI-style `tools`
 * array (~300 tokens total instead of ~1,800) while supporting legacy tool
 * names inside [invoke].
 */
class ToolRegistry(ws: WorkspaceManager, settings: AppSettings) {

    // Compact primary tools advertised to the model in toolDefs()
    private val tools: List<AgentTool> = buildList {
        if (settings.casualMode) return@buildList

        if (settings.toolShell) {
            add(ShellTool(ws, settings))
        }
        if (settings.toolFiles) {
            add(ReadFileTool(ws))
            add(WriteFileTool(ws))
            add(EditFileTool(ws))
            add(FilesTool(ws))
        }
        if (settings.toolWeb && settings.webSearchEnabled) {
            val search = WebSearchTool(
                provider = settings.webSearchProvider,
                exaApiKey = settings.exaApiKey,
                firecrawlApiKey = settings.firecrawlApiKey,
                tavilyApiKey = settings.tavilyApiKey
            )
            add(WebTool(search, WebReadTool(), HttpFetchTool(), DownloadUrlTool(ws)))
        }
        if (settings.toolAndroid) {
            add(DeviceTool(ws))
        }
    }

    // Legacy tool aliases for backward compatibility (zero extra schema tokens)
    private val legacyTools: Map<String, AgentTool> = buildMap {
        if (settings.casualMode) return@buildMap
        if (settings.toolFiles) {
            listOf(
                AppendFileTool(ws),
                ListDirTool(ws),
                TreeTool(ws),
                GrepTool(ws),
                MkdirTool(ws),
                DeleteTool(ws),
                FileInfoTool(ws),
                DownloadUrlTool(ws)
            ).forEach { put(it.name, it) }
        }
        if (settings.toolWeb && settings.webSearchEnabled) {
            put("web_search", WebSearchTool(
                provider = settings.webSearchProvider,
                exaApiKey = settings.exaApiKey,
                firecrawlApiKey = settings.firecrawlApiKey,
                tavilyApiKey = settings.tavilyApiKey
            ))
            put("web_read", WebReadTool())
            put("http_fetch", HttpFetchTool())
        }
        if (settings.toolAndroid) {
            listOf(
                ListInterpretersTool(),
                CopyClipboardTool(),
                ShareFileTool(ws),
                OpenUrlTool()
            ).forEach { put(it.name, it) }
        }
    }

    private val byName: Map<String, AgentTool> = legacyTools + tools.associateBy { it.name }

    fun names(): List<String> = tools.map { it.name }

    fun has(name: String): Boolean = byName.containsKey(name)

    suspend fun invoke(name: String, args: JsonObject): ToolResult =
        byName[name]?.invoke(args)
            ?: ToolResult(
                ok = false,
                output = "Unknown tool: $name. Available: ${names().joinToString(", ")}"
            )

    fun toolDefs(): List<ToolDef> = tools.map { t ->
        ToolDef(
            function = ToolFunction(
                name = t.name,
                description = t.description,
                parameters = t.parametersSchema
            )
        )
    }
}
