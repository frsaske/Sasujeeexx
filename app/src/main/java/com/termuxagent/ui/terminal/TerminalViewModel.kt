package com.termuxagent.ui.terminal

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.termuxagent.data.proot.ProotManager
import com.termuxagent.data.workspace.WorkspaceManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit

data class TerminalLine(
    val id: Long,
    val kind: Kind,
    val text: String
) {
    enum class Kind { Input, Output, Error, Info }
}

data class TerminalUiState(
    val lines: List<TerminalLine> = emptyList(),
    val cwd: String = ".",
    val running: Boolean = false,
    val history: List<String> = emptyList(),
    val historyIndex: Int = -1,
    val prootInstalled: Boolean = false,
    val useBasicShell: Boolean = false,
    val installing: Boolean = false,
    val includeDevTools: Boolean = true,
    val installStage: String = "",
    val installDetail: String = "",
    val installProgress: Float = 0f,
    val installError: String? = null,
    val archLabel: String = "",
    val installedSizeMb: Long = 0L
) {
    val cwdDisplay: String
        get() = if (prootInstalled && !useBasicShell) {
            if (cwd == ".") "/workspace" else "/workspace/$cwd"
        } else {
            if (cwd == ".") "workspace" else cwd
        }
}

class TerminalViewModel(private val context: Context) : ViewModel() {
    private val _state = MutableStateFlow(TerminalUiState())
    val state: StateFlow<TerminalUiState> = _state.asStateFlow()
    private var lineId: Long = 0L
    private var runningProcess: Process? = null
    private var execJob: Job? = null

    init {
        refreshEnvState()
        if (!ProotManager.isInstalled(context) && ProotManager.hasCoreInstallation(context)) {
            viewModelScope.launch {
                if (ProotManager.ensureLibsReady(context)) {
                    _state.update { it.copy(lines = emptyList()) }
                    refreshEnvState()
                }
            }
        }
    }

    private fun refreshEnvState() {
        val arch = ProotManager.detectArch()
        val installed = ProotManager.isInstalled(context)
        val sizeMb = if (installed) ProotManager.installedSizeMb(context) else 0L
        _state.update {
            it.copy(
                prootInstalled = installed,
                archLabel = "${arch.androidAbi} (${arch.alpineArch})",
                installedSizeMb = sizeMb
            )
        }
        if (_state.value.lines.isEmpty()) {
            if (installed) {
                appendLine(TerminalLine.Kind.Info, "Alpine Linux PRoot ready · /workspace mounted")
                appendLine(TerminalLine.Kind.Info, "Try: python3 --version, git --version, apk add nodejs")
                appendLine(TerminalLine.Kind.Info, "")
            } else {
                appendLine(TerminalLine.Kind.Info, "sasukeX basic shell — workspace: ${WorkspaceManager.root.absolutePath}")
                appendLine(TerminalLine.Kind.Info, "Type 'help' for built-in commands.")
                appendLine(TerminalLine.Kind.Info, "")
            }
        }
    }

    fun setIncludeDevTools(include: Boolean) {
        _state.update { it.copy(includeDevTools = include) }
    }

    fun useBasicShellMode() {
        _state.update { it.copy(useBasicShell = true) }
    }

    fun showInstallPrompt() {
        _state.update { it.copy(useBasicShell = false, installError = null) }
    }

    fun startProotInstall() {
        if (_state.value.installing) return
        val devTools = _state.value.includeDevTools
        _state.update {
            it.copy(
                installing = true,
                installStage = "Starting…",
                installDetail = "Preparing download",
                installProgress = 0.02f,
                installError = null
            )
        }

        viewModelScope.launch {
            val result = ProotManager.install(context, devTools) { prog ->
                _state.update {
                    it.copy(
                        installStage = prog.stage,
                        installDetail = prog.detail,
                        installProgress = prog.progress
                    )
                }
            }

            result.onSuccess {
                val sizeMb = ProotManager.installedSizeMb(context)
                _state.update {
                    it.copy(
                        installing = false,
                        prootInstalled = true,
                        useBasicShell = false,
                        installedSizeMb = sizeMb,
                        installError = null,
                        lines = emptyList()
                    )
                }
                appendLine(TerminalLine.Kind.Info, "Alpine Linux 3.20 PRoot installed (${sizeMb} MB)")
                appendLine(TerminalLine.Kind.Info, "Workspace mounted at /workspace · Run python3, git, pip, apk, bash")
                appendLine(TerminalLine.Kind.Info, "")
            }.onFailure { e ->
                _state.update {
                    it.copy(
                        installing = false,
                        installError = e.message ?: "Installation failed"
                    )
                }
            }
        }
    }

    fun uninstallProot() {
        if (_state.value.running || _state.value.installing) return
        viewModelScope.launch(Dispatchers.IO) {
            ProotManager.uninstall(context)
            _state.update {
                it.copy(
                    prootInstalled = false,
                    installedSizeMb = 0L,
                    useBasicShell = false,
                    lines = emptyList()
                )
            }
            appendLine(TerminalLine.Kind.Info, "PRoot environment removed.")
            appendLine(TerminalLine.Kind.Info, "")
        }
    }

    fun stopRunning() {
        runningProcess?.destroyForcibly()
        execJob?.cancel()
        _state.update { it.copy(running = false) }
        appendLine(TerminalLine.Kind.Error, "^C [stopped]")
        appendLine(TerminalLine.Kind.Output, "")
    }

    fun clearOutput() {
        _state.update { it.copy(lines = emptyList()) }
    }

    fun execute(input: String) {
        if (input.isBlank() || _state.value.running) return
        val cmd = input.trim()
        val isProot = _state.value.prootInstalled && !_state.value.useBasicShell
        val promptPrefix = if (isProot) "#" else "$"
        appendLine(TerminalLine.Kind.Input, "$promptPrefix $cmd")
        _state.update {
            it.copy(history = (it.history + cmd).takeLast(100), historyIndex = -1)
        }

        when {
            cmd == "help" -> {
                if (isProot) {
                    appendLine(TerminalLine.Kind.Output, "Alpine PRoot active (/workspace = your Files tab)")
                    appendLine(TerminalLine.Kind.Output, "Packages: apk add <pkg>  (python3, nodejs, git, gcc, openjdk17)")
                    appendLine(TerminalLine.Kind.Output, "Built-in: cd <dir>, pwd, clear, help")
                } else {
                    appendLine(TerminalLine.Kind.Output, "Built-in: cd <dir>, pwd, clear, help, env")
                    appendLine(TerminalLine.Kind.Output, "Shell: runs via /system/bin/sh -c '<cmd>' in workspace.")
                }
                appendLine(TerminalLine.Kind.Output, "")
                return
            }
            cmd == "clear" -> {
                _state.update { it.copy(lines = emptyList()) }
                return
            }
            cmd == "pwd" -> {
                appendLine(TerminalLine.Kind.Output, _state.value.cwdDisplay)
                appendLine(TerminalLine.Kind.Output, "")
                return
            }
            cmd == "cd" -> {
                _state.update { it.copy(cwd = ".") }
                appendLine(TerminalLine.Kind.Output, "")
                return
            }
            cmd.startsWith("cd ") -> {
                val arg = cmd.removePrefix("cd ").trim()
                val target = when {
                    arg == "/workspace" || arg == "~" -> "."
                    arg.startsWith("/workspace/") -> arg.removePrefix("/workspace/")
                    arg.startsWith("/") -> arg
                    else -> "${_state.value.cwd}/$arg"
                }
                val resolved = runCatching { WorkspaceManager.resolve(target) }.getOrNull()
                if (resolved != null && resolved.exists() && resolved.isDirectory) {
                    val rel = resolved.toRelativeString(WorkspaceManager.root).ifBlank { "." }
                    _state.update { it.copy(cwd = rel) }
                    appendLine(TerminalLine.Kind.Output, "")
                } else {
                    appendLine(TerminalLine.Kind.Error, "cd: no such directory in workspace: $arg")
                    appendLine(TerminalLine.Kind.Output, "")
                }
                return
            }
        }

        _state.update { it.copy(running = true) }
        execJob = viewModelScope.launch(Dispatchers.IO) {
            val builder = if (isProot) {
                ProotManager.buildProcessBuilder(context, cmd, _state.value.cwd)
            } else {
                val cwdPath = WorkspaceManager.resolve(_state.value.cwd).absolutePath
                ProcessBuilder("/system/bin/sh", "-c", cmd)
                    .directory(File(cwdPath))
                    .redirectErrorStream(true).apply {
                        environment()["HOME"] = WorkspaceManager.root.absolutePath
                        environment()["TERM"] = "xterm-256color"
                        environment()["LANG"] = "en_US.UTF-8"
                        val termuxBin = "/data/data/com.termux/files/usr/bin"
                        if (File(termuxBin).exists()) {
                            val currentPath = environment()["PATH"] ?: ""
                            environment()["PATH"] = "$termuxBin:$currentPath"
                        }
                    }
            }

            try {
                val proc = builder.start()
                runningProcess = proc
                val reader = BufferedReader(InputStreamReader(proc.inputStream, Charsets.UTF_8))
                var charsTotal = 0
                val maxChars = 60_000
                var line: String?
                while (reader.readLine().also { line = it } != null) {
                    val clean = stripAnsi(line ?: "")
                    charsTotal += clean.length
                    if (charsTotal > maxChars) {
                        appendLine(TerminalLine.Kind.Info, "…[output truncated at $maxChars chars]")
                        break
                    }
                    appendLine(TerminalLine.Kind.Output, clean)
                }
                val finished = proc.waitFor(120, TimeUnit.SECONDS)
                if (!finished) {
                    proc.destroyForcibly()
                    appendLine(TerminalLine.Kind.Error, "[TIMEOUT after 120s — killed]")
                } else {
                    val exit = proc.exitValue()
                    if (exit != 0) {
                        appendLine(TerminalLine.Kind.Error, "[exit code: $exit]")
                    }
                }
                appendLine(TerminalLine.Kind.Output, "")
            } catch (e: Exception) {
                appendLine(TerminalLine.Kind.Error, "Error: ${e.message}")
                appendLine(TerminalLine.Kind.Output, "")
            } finally {
                runningProcess = null
                _state.update { it.copy(running = false) }
            }
        }
    }

    fun navigateHistory(forward: Boolean): String? {
        val s = _state.value
        if (s.history.isEmpty()) return null
        val newIndex = if (s.historyIndex == -1) {
            if (forward) return null else s.history.lastIndex
        } else {
            val next = if (forward) s.historyIndex + 1 else s.historyIndex - 1
            next.coerceIn(-1, s.history.lastIndex)
        }
        _state.update { it.copy(historyIndex = newIndex) }
        return if (newIndex == -1) "" else s.history[newIndex]
    }

    private fun stripAnsi(s: String): String {
        val noAnsi = s.replace(Regex("\u001B\\[[0-9;?]*[ -/]*[@-~]"), "")
        return if ('\r' in noAnsi) noAnsi.substringAfterLast('\r') else noAnsi
    }

    private fun appendLine(kind: TerminalLine.Kind, text: String) {
        _state.update {
            it.copy(lines = (it.lines + TerminalLine(lineId++, kind, text)).takeLast(1200))
        }
    }
}
