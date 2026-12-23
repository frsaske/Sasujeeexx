package com.termuxagent.ui.workspace

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.termuxagent.data.api.ChatMessage
import com.termuxagent.data.api.ChatRequest
import com.termuxagent.data.api.ChatStreamEvent
import com.termuxagent.data.api.OpenAIClient
import com.termuxagent.data.settings.SettingsStore
import com.termuxagent.data.workspace.WorkspaceManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class WorkspaceUiState(
    val currentPath: String = ".",
    val entries: List<WorkspaceManager.WorkspaceEntry> = emptyList(),
    val editing: EditTarget? = null,
    val preview: PreviewTarget? = null,
    val error: String? = null,
    val statusMessage: String? = null,
    val saved: Boolean = false,
    val exporting: Boolean = false,
    val importing: Boolean = false
)

data class PreviewTarget(
    val path: String,
    val content: String
)

sealed class EditTarget {
    abstract val path: String
    abstract val initialContent: String
    data class TextFile(
        override val path: String,
        override val initialContent: String,
        val totalBytes: Long,
        val version: Int = 0
    ) : EditTarget()
    data class Directory(
        override val path: String,
        override val initialContent: String
    ) : EditTarget()
}

class WorkspaceViewModel(private val context: Context) : ViewModel() {
    private val _state = MutableStateFlow(WorkspaceUiState())
    val state: StateFlow<WorkspaceUiState> = _state.asStateFlow()

    init { refresh() }

    fun refresh() {
        viewModelScope.launch(Dispatchers.IO) {
            val path = _state.value.currentPath
            val entries = runCatching { WorkspaceManager.listDir(path) }.getOrElse { e ->
                _state.update { it.copy(error = e.message ?: "Failed to list files") }
                emptyList()
            }
            _state.update { it.copy(entries = entries, error = null) }
        }
    }

    fun navigate(path: String) {
        _state.update { it.copy(currentPath = path) }
        refresh()
    }

    fun navigateUp(): Boolean {
        val cur = _state.value.currentPath
        if (cur.isBlank() || cur == ".") return false
        val parent = cur.substringBeforeLast('/', "").ifBlank { "." }
        navigate(parent)
        return true
    }

    fun open(entry: WorkspaceManager.WorkspaceEntry) {
        viewModelScope.launch(Dispatchers.IO) {
            val target = runCatching {
                if (entry.isDirectory) {
                    EditTarget.Directory(entry.path, WorkspaceManager.tree(entry.path, maxDepth = 3))
                } else {
                    val text = WorkspaceManager.readFile(entry.path, maxBytes = 1_000_000L)
                    val size = WorkspaceManager.size(entry.path)
                    EditTarget.TextFile(entry.path, text, size)
                }
            }.getOrElse { e ->
                _state.update { it.copy(error = e.message ?: "Failed to open file") }
                return@launch
            }
            _state.update { it.copy(editing = target, saved = false, error = null) }
        }
    }

    fun reloadEditor() {
        val current = _state.value.editing as? EditTarget.TextFile ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val reloaded = runCatching {
                val text = WorkspaceManager.readFile(current.path, maxBytes = 1_000_000L)
                val size = WorkspaceManager.size(current.path)
                EditTarget.TextFile(
                    path = current.path,
                    initialContent = text,
                    totalBytes = size,
                    version = current.version + 1
                )
            }.getOrElse { e ->
                _state.update { it.copy(error = e.message ?: "Failed to reload file") }
                return@launch
            }
            _state.update { it.copy(editing = reloaded, saved = false, statusMessage = "Reloaded from disk") }
        }
    }

    fun closeEditor() {
        _state.update { it.copy(editing = null, saved = false) }
    }

    fun previewEntry(entry: WorkspaceManager.WorkspaceEntry) {
        if (entry.isDirectory) return
        viewModelScope.launch(Dispatchers.IO) {
            val text = runCatching {
                WorkspaceManager.readFile(entry.path, maxBytes = 1_000_000L)
            }.getOrElse { e ->
                _state.update { it.copy(error = e.message ?: "Failed to preview file") }
                return@launch
            }
            _state.update { it.copy(preview = PreviewTarget(entry.path, text), error = null) }
        }
    }

    fun previewContent(path: String, content: String) {
        _state.update { it.copy(preview = PreviewTarget(path, content), error = null) }
    }

    fun closePreview() {
        _state.update { it.copy(preview = null) }
    }

    fun saveContent(path: String, content: String) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                WorkspaceManager.writeFile(path, content)
                val size = WorkspaceManager.size(path)
                _state.update { st ->
                    val updatedEditing = (st.editing as? EditTarget.TextFile)?.let {
                        if (it.path == path) it.copy(initialContent = content, totalBytes = size) else it
                    } ?: st.editing
                    st.copy(editing = updatedEditing, saved = true, statusMessage = "Saved ${path.substringAfterLast('/')}")
                }
                refresh()
            }.onFailure { e ->
                _state.update { it.copy(error = e.message ?: "Failed to save file") }
            }
        }
    }

    fun delete(entry: WorkspaceManager.WorkspaceEntry) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { WorkspaceManager.delete(entry.path) }
                .onSuccess {
                    _state.update { st ->
                        val close = st.editing?.path == entry.path
                        val closePrev = st.preview?.path == entry.path
                        st.copy(
                            editing = if (close) null else st.editing,
                            preview = if (closePrev) null else st.preview,
                            statusMessage = "Deleted ${entry.name}"
                        )
                    }
                    refresh()
                }
                .onFailure { e ->
                    _state.update { it.copy(error = e.message ?: "Delete failed") }
                }
        }
    }

    fun deleteByPath(path: String) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { WorkspaceManager.delete(path) }
                .onSuccess {
                    _state.update { st ->
                        st.copy(
                            editing = if (st.editing?.path == path) null else st.editing,
                            preview = if (st.preview?.path == path) null else st.preview,
                            statusMessage = "Deleted ${path.substringAfterLast('/')}"
                        )
                    }
                    refresh()
                }
                .onFailure { e ->
                    _state.update { it.copy(error = e.message ?: "Delete failed") }
                }
        }
    }

    fun newFile(name: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val rel = if (_state.value.currentPath == ".") name else "${_state.value.currentPath}/$name"
            runCatching { WorkspaceManager.writeFile(rel, "") }
                .onFailure { e -> _state.update { it.copy(error = e.message ?: "Create failed") } }
            refresh()
        }
    }

    fun newFolder(name: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val rel = if (_state.value.currentPath == ".") name else "${_state.value.currentPath}/$name"
            runCatching { WorkspaceManager.mkdir(rel) }
                .onFailure { e -> _state.update { it.copy(error = e.message ?: "Create folder failed") } }
            refresh()
        }
    }

    fun importFiles(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            _state.update { it.copy(importing = true, error = null) }
            var importedCount = 0
            val curDir = _state.value.currentPath
            runCatching {
                for (uri in uris) {
                    val rawName = resolveDisplayName(uri) ?: "imported_${System.currentTimeMillis()}"
                    val safeName = rawName.replace("/", "_").replace("\\", "_").trim().ifBlank { "imported_file" }
                    val rel = if (curDir == ".") safeName else "$curDir/$safeName"
                    val dest = WorkspaceManager.resolve(rel)
                    dest.parentFile?.mkdirs()
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        FileOutputStream(dest).use { output ->
                            input.copyTo(output)
                        }
                    } ?: error("Cannot read $safeName")
                    importedCount++
                }
            }.onSuccess {
                _state.update {
                    it.copy(
                        importing = false,
                        statusMessage = "Imported $importedCount file${if (importedCount == 1) "" else "s"}"
                    )
                }
                refresh()
            }.onFailure { e ->
                _state.update {
                    it.copy(
                        importing = false,
                        error = e.message ?: "Import failed"
                    )
                }
                refresh()
            }
        }
    }

    fun exportZip() {
        if (_state.value.exporting) return
        viewModelScope.launch(Dispatchers.IO) {
            _state.update { it.copy(exporting = true, error = null, statusMessage = null) }
            val curPath = _state.value.currentPath
            val targetDir = runCatching { WorkspaceManager.resolve(curPath) }.getOrNull()
            if (targetDir == null || !targetDir.exists()) {
                _state.update { it.copy(exporting = false, error = "Directory not found") }
                return@launch
            }
            val files = targetDir.walkTopDown().filter { it.isFile }.toList()
            if (files.isEmpty()) {
                _state.update { it.copy(exporting = false, error = "Nothing to export") }
                return@launch
            }

            val baseName = generateAiZipName(curPath, targetDir)
            val stamp = SimpleDateFormat("MMdd-HHmm", Locale.US).format(Date())
            val zipFileName = "$baseName-$stamp.zip"

            runCatching {
                val tempZip = File(context.cacheDir, zipFileName)
                ZipOutputStream(BufferedOutputStream(FileOutputStream(tempZip))).use { zos ->
                    val buffer = ByteArray(8192)
                    for (file in files) {
                        val rel = file.relativeTo(targetDir).path.replace("\\", "/")
                        zos.putNextEntry(ZipEntry(rel))
                        FileInputStream(file).use { fis ->
                            var read: Int
                            while (fis.read(buffer).also { read = it } != -1) {
                                zos.write(buffer, 0, read)
                            }
                        }
                        zos.closeEntry()
                    }
                }

                saveZipToDownloads(tempZip, zipFileName)
                tempZip.delete()
            }.onSuccess { savedName ->
                _state.update {
                    it.copy(
                        exporting = false,
                        statusMessage = "Saved to Downloads/$savedName"
                    )
                }
            }.onFailure { e ->
                _state.update {
                    it.copy(
                        exporting = false,
                        error = "Export failed: ${e.message ?: "unknown error"}"
                    )
                }
            }
        }
    }

    private suspend fun generateAiZipName(curPath: String, targetDir: File): String {
        val fallback = when {
            curPath != "." && targetDir.name.isNotBlank() -> sanitizeZipSlug(targetDir.name)
            else -> "sasukex-workspace"
        }.ifBlank { "sasukex-workspace" }

        val settings = runCatching { SettingsStore.flow(context).first() }.getOrNull() ?: return fallback
        if (!settings.hasCustomApi) return fallback

        val tree = runCatching { WorkspaceManager.tree(curPath, maxDepth = 2, maxEntries = 60) }.getOrNull()
            ?: return fallback

        val prompt = """
            Given this workspace file tree, reply with ONLY a short, clean lowercase kebab-case project name (2 to 4 words, letters/numbers/hyphens only, no .zip, no quotes, no explanation).
            
            $tree
        """.trimIndent()

        val aiReply = withTimeoutOrNull(5000L) {
            val sb = StringBuilder()
            val client = OpenAIClient(
                baseUrl = settings.effectiveBaseUrl,
                apiKey = settings.effectiveApiKey,
                sanitizeFreeErrors = settings.isUsingFreeApi
            )
            val req = ChatRequest(
                model = settings.effectiveModel,
                messages = listOf(
                    ChatMessage(role = "system", content = "You name code projects concisely using only lowercase kebab-case slugs."),
                    ChatMessage(role = "user", content = prompt)
                ),
                temperature = 0.2,
                stream = true,
                maxTokens = 24
            )
            runCatching {
                client.streamChat(req).collect { ev ->
                    if (ev is ChatStreamEvent.Delta) sb.append(ev.text)
                }
            }
            sb.toString()
        }

        val cleaned = sanitizeZipSlug(aiReply.orEmpty())
        return cleaned.ifBlank { fallback }
    }

    private fun sanitizeZipSlug(raw: String): String {
        return raw
            .lineSequence()
            .firstOrNull { it.isNotBlank() }
            .orEmpty()
            .trim()
            .removeSuffix(".zip")
            .lowercase(Locale.US)
            .replace(Regex("[^a-z0-9_-]+"), "-")
            .trim('-', '_')
            .take(40)
    }

    private fun saveZipToDownloads(sourceZip: File, fileName: String): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, "application/zip")
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: error("Could not create Downloads entry")
            try {
                resolver.openOutputStream(uri)?.use { out ->
                    FileInputStream(sourceZip).use { input -> input.copyTo(out) }
                } ?: error("Could not open Downloads stream")
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            } catch (t: Throwable) {
                resolver.delete(uri, null, null)
                throw t
            }
            return fileName
        } else {
            @Suppress("DEPRECATION")
            val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            if (!downloadsDir.exists()) downloadsDir.mkdirs()
            val outFile = File(downloadsDir, fileName)
            FileInputStream(sourceZip).use { input ->
                FileOutputStream(outFile).use { out -> input.copyTo(out) }
            }
            return outFile.name
        }
    }

    private fun resolveDisplayName(uri: Uri): String? {
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) return cursor.getString(idx)
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')
    }

    fun clearStatus() {
        _state.update { it.copy(statusMessage = null) }
    }

    fun clearError() {
        _state.update { it.copy(error = null) }
    }
}
