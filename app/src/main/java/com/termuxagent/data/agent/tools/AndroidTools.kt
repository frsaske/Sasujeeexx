package com.termuxagent.data.agent.tools

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.termuxagent.data.workspace.WorkspaceManager
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File

/**
 * Holds the application Context needed by tools that touch the Android
 * framework (clipboard, share intents, browser). Set once at app start by
 * [com.termuxagent.TermuXagentApp].
 */
object AndroidContext {
    @Volatile private var ctx: Context? = null
    fun bind(context: Context) { ctx = context.applicationContext }
    fun get(): Context = ctx ?: error("AndroidContext not bound")
}

/** Copy text to the system clipboard. */
class CopyClipboardTool : AgentTool {
    override val name = "copy_to_clipboard"
    override val description = "Copy text to the Android system clipboard. The user can paste it anywhere."
    override val parametersSchema = objSchema(
        properties = mapOf(
            "text" to strProp("The text to put on the clipboard."),
            "label" to strProp("Optional short label for the clipboard entry (visible in some clipboard managers).")
        ),
        required = listOf("text")
    )

    override suspend fun invoke(args: JsonObject): ToolResult {
        val text = args["text"]?.jsonPrimitive?.content
            ?: return ToolResult(false, "Missing 'text'.")
        val label = args["label"]?.jsonPrimitive?.content ?: "sasukeX"
        return runCatching {
            val ctx = AndroidContext.get()
            val clipboard = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
            ToolResult(true, "Copied ${text.length} chars to clipboard.", meta = mapOf("label" to label))
        }.getOrElse { e ->
            ToolResult(false, "Clipboard failed: ${e.message}")
        }
    }
}

/**
 * Share a file (or arbitrary text) via Android's share sheet. The user picks
 * the target (messenger, email, drive, etc.). Files outside the workspace
 * can't be shared — only workspace paths.
 */
class ShareFileTool(private val ws: WorkspaceManager) : AgentTool {
    override val name = "share_file"
    override val description = "Open the Android share sheet for a workspace file (or arbitrary text). The user picks where to send it (messenger, email, Drive, etc.)."
    override val parametersSchema = objSchema(
        properties = mapOf(
            "path" to strProp("Workspace-relative path of the file to share. Mutually exclusive with 'text'."),
            "text" to strProp("Arbitrary text to share. Mutually exclusive with 'path'."),
            "mime_type" to strProp("Optional MIME type, e.g. 'image/png' or 'application/pdf'. Defaults to guessed from extension or 'text/plain'.")
        )
    )

    override suspend fun invoke(args: JsonObject): ToolResult {
        val path = args["path"]?.jsonPrimitive?.content
        val text = args["text"]?.jsonPrimitive?.content
        val mime = args["mime_type"]?.jsonPrimitive?.content
        if (path.isNullOrBlank() && text.isNullOrBlank()) {
            return ToolResult(false, "Provide either 'path' or 'text'.")
        }
        return runCatching {
            val ctx = AndroidContext.get()
            val intent = Intent(Intent.ACTION_SEND).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (!text.isNullOrBlank()) {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, text)
                } else {
                    val file = ws.resolve(path!!)
                    if (!file.exists()) error("File not found: $path")
                    val authority = "${ctx.packageName}.fileprovider"
                    val uri: Uri = FileProvider.getUriForFile(ctx, authority, file)
                    type = mime ?: guessMime(file) ?: "application/octet-stream"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            }
            ctx.startActivity(Intent.createChooser(intent, "Share").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
            ToolResult(true, if (path != null) "Share sheet opened for $path" else "Share sheet opened for text")
        }.getOrElse { e ->
            ToolResult(false, "Share failed: ${e.message}")
        }
    }

    private fun guessMime(file: File): String? = when (file.extension.lowercase()) {
        "txt", "md", "log" -> "text/plain"
        "json" -> "application/json"
        "html", "htm" -> "text/html"
        "csv" -> "text/csv"
        "xml" -> "application/xml"
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "gif" -> "image/gif"
        "webp" -> "image/webp"
        "pdf" -> "application/pdf"
        "zip" -> "application/zip"
        "gz", "tgz" -> "application/gzip"
        else -> null
    }
}

/** Open a URL in the user's default browser. */
class OpenUrlTool : AgentTool {
    override val name = "open_url"
    override val description = "Open a URL in the user's default Android browser. Use to launch a built website (via file:// if you wrote HTML to the workspace) or any external link."
    override val parametersSchema = objSchema(
        properties = mapOf(
            "url" to strProp("Absolute URL. http/https for external; file:// for a workspace file you want to preview as HTML.")
        ),
        required = listOf("url")
    )

    override suspend fun invoke(args: JsonObject): ToolResult {
        val url = args["url"]?.jsonPrimitive?.content
            ?: return ToolResult(false, "Missing 'url'.")
        return runCatching {
            val ctx = AndroidContext.get()
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            ctx.startActivity(intent)
            ToolResult(true, "Opened $url in browser.")
        }.getOrElse { e ->
            ToolResult(false, "Open URL failed: ${e.message}")
        }
    }
}

/**
 * Detect which interpreters/runtimes are available on this device. Critical
 * for the agent — it must know whether python3/node/ruby/etc. exist before
 * trying to run them. Reports PATH, the workspace root, and a list of
 * available commands with versions.
 */
class ListInterpretersTool : AgentTool {
    override val name = "list_interpreters"
    override val description = "List available runtimes."
    override val parametersSchema = objSchema(properties = emptyMap())

    override suspend fun invoke(args: JsonObject): ToolResult {
        val ctx = AndroidContext.get()
        val prootReady = runCatching { com.termuxagent.data.proot.ProotManager.isInstalled(ctx) }.getOrDefault(false)
        if (prootReady) {
            val checkCmd = "for b in python3 node git gcc bash curl sqlite3; do command -v \$b >/dev/null 2>&1 && printf '%s ' \$b; done"
            val found = runCatching {
                val proc = com.termuxagent.data.proot.ProotManager.buildProcessBuilder(ctx, checkCmd, ".").start()
                proc.waitFor(5, java.util.concurrent.TimeUnit.SECONDS)
                proc.inputStream.bufferedReader().readText().trim()
            }.getOrDefault("")
            return ToolResult(true, "proot: ready (/workspace); bins: ${found.ifBlank { "sh apk" }}", meta = mapOf("type" to "env_info"))
        }

        val probes = listOf("python3", "python", "node", "git", "curl", "gcc", "sh", "toybox", "sqlite3")
        val termuxBin = "/data/data/com.termux/files/usr/bin"
        val systemPath = System.getenv("PATH") ?: ""
        val path = if (File(termuxBin).exists()) "$termuxBin:$systemPath" else systemPath
        val bins = probes.filter { bin ->
            runCatching {
                val proc = ProcessBuilder("/system/bin/sh", "-c", "export PATH='$path'; command -v $bin 2>/dev/null")
                    .redirectErrorStream(true)
                    .start()
                proc.waitFor(2, java.util.concurrent.TimeUnit.SECONDS)
                proc.inputStream.bufferedReader().readText().trim().isNotBlank()
            }.getOrDefault(false)
        }
        return ToolResult(
            true,
            "android shell; bins: ${bins.joinToString(", ").ifBlank { "sh" }}",
            meta = mapOf("type" to "env_info")
        )
    }
}

/** Consolidated Android device tool: env, clipboard, share, open_url. */
class DeviceTool(private val ws: WorkspaceManager) : AgentTool {
    override val name = "device"
    override val description = "Device ops: env, clipboard, share, open."
    override val parametersSchema = objSchema(
        properties = mapOf(
            "op" to strProp(enum = listOf("env", "clipboard", "share", "open")),
            "value" to strProp()
        ),
        required = listOf("op")
    )

    override suspend fun invoke(args: JsonObject): ToolResult {
        val op = args["op"]?.jsonPrimitive?.content?.lowercase() ?: return ToolResult(false, "Missing 'op'.")
        val value = args["value"]?.jsonPrimitive?.content.orEmpty()
        return when (op) {
            "env" -> ListInterpretersTool().invoke(JsonObject(emptyMap()))
            "clipboard" -> CopyClipboardTool().invoke(
                kotlinx.serialization.json.buildJsonObject { put("text", kotlinx.serialization.json.JsonPrimitive(value)) }
            )
            "share" -> {
                val isPath = value.isNotBlank() && runCatching { ws.resolve(value).exists() }.getOrDefault(false)
                ShareFileTool(ws).invoke(
                    kotlinx.serialization.json.buildJsonObject {
                        if (isPath) put("path", kotlinx.serialization.json.JsonPrimitive(value))
                        else put("text", kotlinx.serialization.json.JsonPrimitive(value))
                    }
                )
            }
            "open" -> OpenUrlTool().invoke(
                kotlinx.serialization.json.buildJsonObject { put("url", kotlinx.serialization.json.JsonPrimitive(value)) }
            )
            else -> ToolResult(false, "Unknown op: $op")
        }
    }
}
