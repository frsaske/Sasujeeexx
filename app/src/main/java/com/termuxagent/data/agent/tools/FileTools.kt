package com.termuxagent.data.agent.tools

import com.termuxagent.data.workspace.WorkspaceManager
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val SKIP_DIRS = setOf(".git", "node_modules", "__pycache__", "build", ".gradle", ".venv", "venv")

/** Read a text file (supports optional 1-based start/end lines; capped at 6000 chars). */
class ReadFileTool(private val ws: WorkspaceManager) : AgentTool {
    override val name = "read_file"
    override val description = "Read file text (optional 1-based start/end lines)."
    override val parametersSchema = objSchema(
        properties = mapOf(
            "path" to strProp(),
            "start" to intProp(min = 1),
            "end" to intProp(min = 1)
        ),
        required = listOf("path")
    )

    override suspend fun invoke(args: JsonObject): ToolResult {
        val path = args["path"]?.jsonPrimitive?.content
            ?: return ToolResult(false, "Missing 'path'.")
        val startLine = args["start"]?.jsonPrimitive?.content?.toIntOrNull()?.coerceAtLeast(1)
        val endLine = args["end"]?.jsonPrimitive?.content?.toIntOrNull()?.coerceAtLeast(1)
        return runCatching {
            val file = ws.resolve(path)
            if (!file.exists()) return ToolResult(false, "Not found: $path", meta = mapOf("path" to path))
            if (file.isDirectory) return ToolResult(false, "Is a directory: $path", meta = mapOf("path" to path))
            if (file.length() > 512_000L && startLine == null && endLine == null) {
                val head = ws.readFile(path, maxBytes = 6_000L)
                return ToolResult(true, "$head\n…[large file ${file.length()}B — pass start/end]", meta = mapOf("path" to path))
            }
            val text = file.readText(Charsets.UTF_8)
            if (startLine != null || endLine != null) {
                val lines = text.lines()
                val s = (startLine ?: 1).coerceIn(1, lines.size.coerceAtLeast(1))
                val e = (endLine ?: (s + 150)).coerceIn(s, lines.size.coerceAtLeast(1))
                val slice = lines.subList(s - 1, e).joinToString("\n")
                val capped = if (slice.length > 6_000) slice.take(6_000) + "\n…[truncated]" else slice
                ToolResult(true, "[$path:$s..$e/${lines.size}]\n$capped", meta = mapOf("path" to path))
            } else {
                val out = if (text.length > 6_000) {
                    val totalLines = text.count { it == '\n' } + 1
                    text.take(6_000) + "\n…[truncated, $totalLines lines total — pass start/end]"
                } else text
                ToolResult(true, out, meta = mapOf("path" to path))
            }
        }.getOrElse { e ->
            ToolResult(false, e.message ?: "read failed", meta = mapOf("path" to path))
        }
    }
}

/** Write/create/append a text file (auto-creates parent dirs). */
class WriteFileTool(private val ws: WorkspaceManager) : AgentTool {
    override val name = "write_file"
    override val description = "Write or append text to a workspace file."
    override val parametersSchema = objSchema(
        properties = mapOf(
            "path" to strProp(),
            "content" to strProp(),
            "append" to boolProp()
        ),
        required = listOf("path", "content")
    )

    override suspend fun invoke(args: JsonObject): ToolResult {
        val path = args["path"]?.jsonPrimitive?.content
            ?: return ToolResult(false, "Missing 'path'.")
        val content = args["content"]?.jsonPrimitive?.content
            ?: return ToolResult(false, "Missing 'content'.")
        val append = args["append"]?.jsonPrimitive?.content?.toBooleanStrictOrNull() ?: false
        return runCatching {
            if (append) {
                ws.appendFile(path, content)
                ToolResult(true, "Appended ${content.length}B -> $path", meta = mapOf("path" to path))
            } else {
                ws.writeFile(path, content)
                ToolResult(true, "OK $path (${content.toByteArray().size}B)", meta = mapOf("path" to path))
            }
        }.getOrElse { e ->
            ToolResult(false, e.message ?: "write failed", meta = mapOf("path" to path))
        }
    }
}

/** In-place literal text replacement within a file. */
class EditFileTool(private val ws: WorkspaceManager) : AgentTool {
    override val name = "edit_file"
    override val description = "Replace literal 'find' with 'replace' in file."
    override val parametersSchema = objSchema(
        properties = mapOf(
            "path" to strProp(),
            "find" to strProp(),
            "replace" to strProp(),
            "all" to boolProp()
        ),
        required = listOf("path", "find", "replace")
    )

    override suspend fun invoke(args: JsonObject): ToolResult {
        val path = args["path"]?.jsonPrimitive?.content ?: return ToolResult(false, "Missing 'path'.")
        val find = args["find"]?.jsonPrimitive?.content ?: return ToolResult(false, "Missing 'find'.")
        val replace = args["replace"]?.jsonPrimitive?.content ?: return ToolResult(false, "Missing 'replace'.")
        val all = args["all"]?.jsonPrimitive?.content?.toBooleanStrictOrNull()
            ?: args["replace_all"]?.jsonPrimitive?.content?.toBooleanStrictOrNull()
            ?: true
        return runCatching {
            val original = ws.readFile(path)
            val updated = if (all) original.replace(find, replace) else original.replaceFirst(find, replace)
            if (updated == original) {
                val lines = original.count { it == '\n' } + 1
                ToolResult(false, "Not found in $path ($lines lines)", meta = mapOf("path" to path))
            } else {
                ws.writeFile(path, updated)
                ToolResult(true, "OK $path", meta = mapOf("path" to path))
            }
        }.getOrElse { e ->
            ToolResult(false, e.message ?: "edit failed", meta = mapOf("path" to path))
        }
    }
}

/** Consolidated workspace file operations: ls, tree, grep, mkdir, rm, info. */
class FilesTool(private val ws: WorkspaceManager) : AgentTool {
    override val name = "files"
    override val description = "Workspace ops: ls, tree, grep, mkdir, rm, info."
    override val parametersSchema = objSchema(
        properties = mapOf(
            "op" to strProp(enum = listOf("ls", "tree", "grep", "mkdir", "rm", "info")),
            "path" to strProp(),
            "pattern" to strProp()
        ),
        required = listOf("op")
    )

    override suspend fun invoke(args: JsonObject): ToolResult {
        val op = args["op"]?.jsonPrimitive?.content?.lowercase()
            ?: return ToolResult(false, "Missing 'op'.")
        val path = args["path"]?.jsonPrimitive?.content ?: "."
        val pattern = args["pattern"]?.jsonPrimitive?.content

        return when (op) {
            "ls" -> runListDir(path)
            "tree" -> runTree(path)
            "grep" -> runGrep(path, pattern ?: return ToolResult(false, "Missing 'pattern'."))
            "mkdir" -> {
                if (path == ".") return ToolResult(false, "Missing 'path'.")
                runCatching {
                    ws.mkdir(path)
                    ToolResult(true, "OK mkdir $path", meta = mapOf("path" to path))
                }.getOrElse { e -> ToolResult(false, e.message ?: "mkdir failed") }
            }
            "rm", "delete" -> {
                if (path == ".") return ToolResult(false, "Refusing to delete workspace root.")
                runCatching {
                    val ok = ws.delete(path)
                    ToolResult(ok, if (ok) "OK rm $path" else "Failed rm $path", meta = mapOf("path" to path))
                }.getOrElse { e -> ToolResult(false, e.message ?: "rm failed") }
            }
            "info" -> runInfo(path)
            else -> ToolResult(false, "Unknown op: $op")
        }
    }

    private fun runListDir(path: String): ToolResult = runCatching {
        val entries = ws.listDir(path)
        if (entries.isEmpty()) {
            ToolResult(true, "(empty) $path", meta = mapOf("path" to path))
        } else {
            val sb = StringBuilder("$path (${entries.size}):\n")
            entries.take(80).forEach { e ->
                if (e.isDirectory) sb.appendLine("[D] ${e.name}")
                else sb.appendLine("${e.name} ${formatSize(e.size)}")
            }
            if (entries.size > 80) sb.appendLine("…+${entries.size - 80} more")
            ToolResult(true, sb.toString().trimEnd(), meta = mapOf("path" to path))
        }
    }.getOrElse { e -> ToolResult(false, e.message ?: "ls failed") }

    private fun runTree(path: String): ToolResult = runCatching {
        val dir = ws.resolve(path)
        if (!dir.exists()) return ToolResult(false, "Not found: $path")
        val sb = StringBuilder()
        sb.appendLine(if (path == ".") "workspace" else path)
        var count = 0
        fun walk(file: File, prefix: String, depth: Int) {
            if (depth >= 3 || count >= 80) return
            val children = file.listFiles()
                ?.filter { !(it.isDirectory && it.name in SKIP_DIRS) }
                ?.sortedWith(compareByDescending<File> { it.isDirectory }.thenBy { it.name.lowercase() })
                ?: return
            for ((i, child) in children.withIndex()) {
                if (count >= 80) {
                    sb.appendLine("${prefix}…(truncated)")
                    return
                }
                count++
                val last = i == children.lastIndex
                val branch = if (last) "└─ " else "├─ "
                sb.appendLine("$prefix$branch${child.name}${if (child.isDirectory) "/" else ""}")
                if (child.isDirectory) {
                    walk(child, prefix + if (last) "   " else "│  ", depth + 1)
                }
            }
        }
        walk(dir, "", 0)
        ToolResult(true, sb.toString().trimEnd(), meta = mapOf("path" to path))
    }.getOrElse { e -> ToolResult(false, e.message ?: "tree failed") }

    private fun runGrep(path: String, pattern: String): ToolResult = runCatching {
        val root = ws.resolve(path)
        if (!root.exists()) return ToolResult(false, "Not found: $path")
        val matches = mutableListOf<String>()
        val needle = pattern.lowercase()
        root.walkTopDown()
            .onEnter { dir -> dir.name !in SKIP_DIRS }
            .filter { it.isFile && it.length() < 256_000 }
            .forEach { f ->
                if (matches.size >= 25) return@forEach
                runCatching {
                    f.readLines().forEachIndexed { idx, line ->
                        if (matches.size < 25 && line.lowercase().contains(needle)) {
                            val rel = f.toRelativeString(ws.root)
                            matches.add("$rel:${idx + 1}: ${line.trim().take(120)}")
                        }
                    }
                }
            }
        val out = if (matches.isEmpty()) "No matches: $pattern" else matches.joinToString("\n")
        ToolResult(true, out, meta = mapOf("path" to path, "matches" to matches.size.toString()))
    }.getOrElse { e -> ToolResult(false, e.message ?: "grep failed") }

    private fun runInfo(path: String): ToolResult = runCatching {
        val f = ws.resolve(path)
        if (!f.exists()) return ToolResult(false, "Not found: $path")
        val type = if (f.isDirectory) "dir" else "file"
        val size = if (f.isDirectory) ws.size(path) else f.length()
        val mod = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(f.lastModified()))
        ToolResult(true, "$path ($type, ${size}B, $mod)", meta = mapOf("path" to path))
    }.getOrElse { e -> ToolResult(false, e.message ?: "info failed") }

    private fun formatSize(bytes: Long): String = when {
        bytes < 1024 -> "${bytes}B"
        bytes < 1024 * 1024 -> "${bytes / 1024}K"
        else -> "${bytes / (1024 * 1024)}M"
    }
}

// Legacy thin wrappers kept for backward compatibility inside ToolRegistry.invoke() only (not exposed in toolDefs)
class AppendFileTool(private val ws: WorkspaceManager) : AgentTool {
    override val name = "append_file"
    override val description = "Append text to file."
    override val parametersSchema = objSchema(mapOf("path" to strProp(), "content" to strProp()), listOf("path", "content"))
    override suspend fun invoke(args: JsonObject) = WriteFileTool(ws).invoke(
        JsonObject(args.toMutableMap().apply { put("append", kotlinx.serialization.json.JsonPrimitive(true)) })
    )
}

class ListDirTool(private val ws: WorkspaceManager) : AgentTool {
    override val name = "list_dir"
    override val description = "List dir."
    override val parametersSchema = objSchema(mapOf("path" to strProp()))
    override suspend fun invoke(args: JsonObject) = FilesTool(ws).invoke(
        JsonObject(args.toMutableMap().apply { put("op", kotlinx.serialization.json.JsonPrimitive("ls")) })
    )
}

class TreeTool(private val ws: WorkspaceManager) : AgentTool {
    override val name = "tree"
    override val description = "Dir tree."
    override val parametersSchema = objSchema(mapOf("path" to strProp()))
    override suspend fun invoke(args: JsonObject) = FilesTool(ws).invoke(
        JsonObject(args.toMutableMap().apply { put("op", kotlinx.serialization.json.JsonPrimitive("tree")) })
    )
}

class GrepTool(private val ws: WorkspaceManager) : AgentTool {
    override val name = "grep"
    override val description = "Search files."
    override val parametersSchema = objSchema(mapOf("pattern" to strProp(), "path" to strProp()), listOf("pattern"))
    override suspend fun invoke(args: JsonObject) = FilesTool(ws).invoke(
        JsonObject(args.toMutableMap().apply { put("op", kotlinx.serialization.json.JsonPrimitive("grep")) })
    )
}

class MkdirTool(private val ws: WorkspaceManager) : AgentTool {
    override val name = "mkdir"
    override val description = "Make dir."
    override val parametersSchema = objSchema(mapOf("path" to strProp()), listOf("path"))
    override suspend fun invoke(args: JsonObject) = FilesTool(ws).invoke(
        JsonObject(args.toMutableMap().apply { put("op", kotlinx.serialization.json.JsonPrimitive("mkdir")) })
    )
}

class DeleteTool(private val ws: WorkspaceManager) : AgentTool {
    override val name = "delete"
    override val description = "Delete path."
    override val parametersSchema = objSchema(mapOf("path" to strProp()), listOf("path"))
    override suspend fun invoke(args: JsonObject) = FilesTool(ws).invoke(
        JsonObject(args.toMutableMap().apply { put("op", kotlinx.serialization.json.JsonPrimitive("rm")) })
    )
}
