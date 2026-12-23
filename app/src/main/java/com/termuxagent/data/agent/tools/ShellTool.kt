package com.termuxagent.data.agent.tools

import com.termuxagent.data.proot.ProotManager
import com.termuxagent.data.settings.AppSettings
import com.termuxagent.data.ssh.SshClient
import com.termuxagent.data.workspace.WorkspaceManager
import com.termuxagent.ui.AppContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit

/**
 * Run a shell command. When SSH (Cloud Linux) is configured and enabled,
 * commands run on the REMOTE Linux machine via SSH — giving the agent
 * full Linux with package manager, Python, Node, GCC, etc.
 *
 * When SSH is not configured, falls back to Android's local shell
 * (/system/bin/sh + toybox).
 */
class ShellTool(
    private val ws: WorkspaceManager,
    private val settings: AppSettings
) : AgentTool {
    override val name = "shell"
    private val prootReady: Boolean
        get() = runCatching { ProotManager.isInstalled(AppContext.get()) }.getOrDefault(false)

    override val description = when {
        settings.sshEnabled && settings.isSshConfigured -> "Run SSH Linux cmd"
        prootReady -> "Run Alpine PRoot cmd (/workspace)"
        else -> "Run Android sh cmd"
    }
    override val parametersSchema = objSchema(
        properties = mapOf(
            "command" to strProp(),
            "timeout_ms" to intProp(min = 100, max = 60_000)
        ),
        required = listOf("command")
    )

    override suspend fun invoke(args: JsonObject): ToolResult {
        val command = args["command"]?.jsonPrimitive?.content
            ?: return ToolResult(false, "Missing 'command'.")
        val timeoutMs = (args["timeout_ms"]?.jsonPrimitive?.content?.toIntOrNull() ?: 30_000)
            .coerceIn(100, 60_000)

        if (settings.sshEnabled && settings.isSshConfigured) {
            return executeViaSsh(command, timeoutMs)
        }

        val ctx = AppContext.get()
        if (!ProotManager.isInstalled(ctx) && ProotManager.hasCoreInstallation(ctx)) {
            ProotManager.ensureLibsReady(ctx)
        }
        return executeLocally(command, timeoutMs)
    }

    private fun executeViaSsh(command: String, timeoutMs: Int): ToolResult {
        val ssh = SshClient(
            host = settings.sshHost,
            port = settings.sshPort,
            user = settings.sshUser,
            password = settings.sshPassword,
            privateKey = settings.sshPrivateKey,
            workingDir = settings.sshWorkingDir
        )
        if (!ssh.connect()) {
            val err = ssh.getLastError()
            return ToolResult(
                false,
                "SSH failed (${settings.sshHost}): $err",
                meta = mapOf("command" to command, "env" to "ssh", "exit" to "-1")
            )
        }
        ssh.use {
            val result = it.execute(command, timeoutMs)
            val body = trimOutput(cleanTerminalOutput(
                listOf(result.output, result.error).filter { s -> s.isNotBlank() }.joinToString("\n")
            ))
            val combined = if (body.isNotEmpty()) "$body\n[exit ${result.exitCode}]" else "[exit ${result.exitCode}]"
            return ToolResult(
                ok = result.exitCode == 0,
                output = combined,
                meta = mapOf("command" to command, "exit" to result.exitCode.toString(), "env" to "ssh")
            )
        }
    }

    private fun executeLocally(command: String, timeoutMs: Int): ToolResult {
        val useProot = prootReady
        val envTag = if (useProot) "proot" else "android"
        val builder = if (useProot) {
            ProotManager.buildProcessBuilder(AppContext.get(), command, ".")
        } else {
            val cwd = ws.root
            ProcessBuilder("/system/bin/sh", "-c", command)
                .directory(cwd)
                .redirectErrorStream(true).apply {
                    environment()["HOME"] = cwd.absolutePath
                    environment()["TERM"] = "xterm-256color"
                    environment()["LANG"] = "en_US.UTF-8"
                    environment()["LC_ALL"] = "en_US.UTF-8"
                    val termuxBin = "/data/data/com.termux/files/usr/bin"
                    if (java.io.File(termuxBin).exists()) {
                        val currentPath = environment()["PATH"] ?: ""
                        environment()["PATH"] = "$termuxBin:$currentPath"
                    }
                }
        }

        return runCatching {
            val proc = builder.start()
            val out = StringBuilder()
            val reader = BufferedReader(InputStreamReader(proc.inputStream, Charsets.UTF_8))
            val charBuf = CharArray(4096)
            var read: Int
            var total = 0
            val maxRead = 32_000
            while (reader.read(charBuf).also { read = it } != -1) {
                if (total < maxRead) {
                    val take = (maxRead - total).coerceAtMost(read)
                    out.append(charBuf, 0, take)
                }
                total += read
            }
            val finished = proc.waitFor(timeoutMs.toLong(), TimeUnit.MILLISECONDS)
            val cleaned = trimOutput(cleanTerminalOutput(out.toString()))
            if (!finished) {
                proc.destroyForcibly()
                ToolResult(
                    ok = false,
                    output = "$cleaned\n[TIMEOUT ${timeoutMs}ms]".trim(),
                    meta = mapOf("command" to command, "exit" to "-1", "env" to envTag)
                )
            } else {
                val exit = proc.exitValue()
                val text = if (cleaned.isNotEmpty()) "$cleaned\n[exit $exit]" else "[exit $exit]"
                ToolResult(
                    ok = exit == 0,
                    output = text,
                    meta = mapOf("command" to command, "exit" to exit.toString(), "env" to envTag)
                )
            }
        }.getOrElse { e ->
            ToolResult(false, "Exec failed: ${e.message}", meta = mapOf("command" to command))
        }
    }

    private fun cleanTerminalOutput(raw: String): String {
        val noAnsi = raw.replace(Regex("\u001B\\[[0-9;?]*[ -/]*[@-~]"), "")
        return noAnsi.lineSequence().joinToString("\n") { line ->
            if ('\r' in line) line.substringAfterLast('\r') else line
        }.trim()
    }

    private fun trimOutput(s: String, limit: Int = 3_500): String {
        if (s.length <= limit) return s
        val head = 700
        val tail = limit - head - 30
        return s.take(head) + "\n…[${s.length - head - tail} chars omitted]…\n" + s.takeLast(tail)
    }
}
