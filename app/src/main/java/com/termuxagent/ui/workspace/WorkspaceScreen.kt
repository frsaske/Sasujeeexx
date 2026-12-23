package com.termuxagent.ui.workspace

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material.icons.rounded.WrapText
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import com.termuxagent.data.workspace.WorkspaceManager
import com.termuxagent.ui.ViewModelFactories
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val BgCanvas = Color(0xFF000000)
private val BgBar = Color(0xFF0A0A0A)
private val BgGutter = Color(0xFF060606)
private val BgSurface = Color(0xFF141414)
private val BorderSubtle = Color(0xFF1F1F1F)
private val DividerHairline = Color(0xFF151515)
private val TextPrimary = Color(0xFFFFFFFF)
private val TextSecondary = Color(0xFFA8A8A8)
private val TextMuted = Color(0xFF6B6B6B)
private val AccentWhite = Color(0xFFFFFFFF)
private val AccentError = Color(0xFFEF4444)

private fun guessMime(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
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
    else -> "application/octet-stream"
}

private fun languageLabel(path: String): String = when (path.substringAfterLast('.', "").lowercase()) {
    "kt", "kts" -> "KOTLIN"
    "java" -> "JAVA"
    "py" -> "PYTHON"
    "js" -> "JAVASCRIPT"
    "ts" -> "TYPESCRIPT"
    "jsx" -> "JSX"
    "tsx" -> "TSX"
    "sh", "bash" -> "SHELL"
    "json" -> "JSON"
    "xml" -> "XML"
    "html", "htm" -> "HTML"
    "css" -> "CSS"
    "md" -> "MARKDOWN"
    "yml", "yaml" -> "YAML"
    "c", "h" -> "C"
    "cpp", "hpp" -> "C++"
    "rs" -> "RUST"
    "go" -> "GO"
    else -> path.substringAfterLast('.', "TEXT").uppercase(Locale.US)
}

private fun countLines(text: String): Int {
    if (text.isEmpty()) return 1
    var count = 1
    for (i in 0 until text.length) {
        if (text[i] == '\n') count++
    }
    return count
}

private fun utf8ByteLength(text: String): Long {
    var bytes = 0L
    var i = 0
    val len = text.length
    while (i < len) {
        val c = text[i].code
        when {
            c <= 0x7F -> bytes += 1L
            c <= 0x7FF -> bytes += 2L
            c in 0xD800..0xDBFF && i + 1 < len -> {
                bytes += 4L
                i++
            }
            else -> bytes += 3L
        }
        i++
    }
    return bytes
}

@Composable
fun WorkspaceScreen(
    onBack: () -> Unit,
    vm: WorkspaceViewModel = viewModel(factory = ViewModelFactories.workspace)
) {
    val state by vm.state.collectAsState()
    var showNewDialog by remember { mutableStateOf<NewDialog?>(null) }
    var deleteEntryTarget by remember { mutableStateOf<WorkspaceManager.WorkspaceEntry?>(null) }
    var deletePathTarget by remember { mutableStateOf<String?>(null) }
    val ctx = LocalContext.current
    val dateFormatter = remember { SimpleDateFormat("MMM d · HH:mm", Locale.getDefault()) }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            vm.importFiles(uris)
        }
    }

    fun shareFile(entry: WorkspaceManager.WorkspaceEntry) {
        runCatching {
            val file = WorkspaceManager.resolve(entry.path)
            val authority = "${ctx.packageName}.fileprovider"
            val uri = FileProvider.getUriForFile(ctx, authority, file)
            val mime = guessMime(entry.name)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = mime
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            ctx.startActivity(
                Intent.createChooser(intent, "Share ${entry.name}").apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BgCanvas)
    ) {
        // ── Top Bar ───────────────────────────────────────────────────────────
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(BgBar)
                .statusBarsPadding()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            HeaderIconBtn(
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "Back",
                onClick = onBack
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 8.dp)
            ) {
                Text(
                    text = "Workspace",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (state.currentPath == ".") "workspace /" else "workspace/${state.currentPath}",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(10.dp))
                    .background(BgSurface)
                    .border(1.dp, BorderSubtle, RoundedCornerShape(10.dp))
                    .clickable(enabled = !state.exporting) { vm.exportZip() }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (state.exporting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 2.dp,
                        color = AccentWhite
                    )
                    Text(
                        text = "Exporting…",
                        style = MaterialTheme.typography.labelMedium,
                        color = TextPrimary,
                        fontWeight = FontWeight.Medium
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Download,
                        contentDescription = "Export ZIP",
                        tint = AccentWhite,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = "Export",
                        style = MaterialTheme.typography.labelMedium,
                        color = TextPrimary,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }
        HorizontalDivider(thickness = 1.dp, color = BorderSubtle)

        // ── Action Toolbar ────────────────────────────────────────────────────
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(BgCanvas)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (state.currentPath != ".") {
                ToolbarChip(
                    icon = Icons.Rounded.ArrowUpward,
                    label = "Up",
                    onClick = { vm.navigateUp() }
                )
            }
            ToolbarChip(
                icon = Icons.Rounded.InsertDriveFile,
                label = "New File",
                onClick = { showNewDialog = NewDialog.File }
            )
            ToolbarChip(
                icon = Icons.Rounded.CreateNewFolder,
                label = "Folder",
                onClick = { showNewDialog = NewDialog.Folder }
            )
            ToolbarChip(
                icon = Icons.Rounded.Upload,
                label = if (state.importing) "Importing…" else "Import",
                enabled = !state.importing,
                onClick = { importLauncher.launch(arrayOf("*/*")) }
            )
            val indexEntry = remember(state.entries) {
                state.entries.firstOrNull {
                    !it.isDirectory && (it.name.equals("index.html", ignoreCase = true) || it.name.equals("index.htm", ignoreCase = true))
                }
            }
            if (indexEntry != null) {
                ToolbarChip(
                    icon = Icons.Rounded.PlayArrow,
                    label = "Play",
                    tint = AccentWhite,
                    onClick = { vm.previewEntry(indexEntry) }
                )
            }
            ToolbarChip(
                icon = Icons.Rounded.Refresh,
                label = "Refresh",
                onClick = { vm.refresh() }
            )
        }
        HorizontalDivider(thickness = 1.dp, color = BorderSubtle)

        // ── Status / Error Banner ─────────────────────────────────────────────
        state.error?.let { err ->
            StatusBanner(
                text = err,
                accent = AccentError,
                onDismiss = { vm.clearError() }
            )
        }
        state.statusMessage?.let { msg ->
            StatusBanner(
                text = msg,
                accent = TextPrimary,
                onDismiss = { vm.clearStatus() }
            )
        }

        // ── File Tree List ────────────────────────────────────────────────────
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .navigationBarsPadding()
        ) {
            if (state.entries.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        Icons.Rounded.Folder,
                        contentDescription = null,
                        tint = TextMuted,
                        modifier = Modifier.size(44.dp)
                    )
                    Spacer(Modifier.size(12.dp))
                    Text(
                        "Empty directory",
                        style = MaterialTheme.typography.titleSmall,
                        color = TextPrimary,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(Modifier.size(4.dp))
                    Text(
                        "Create a file, import code, or ask sasuke to build here.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        textAlign = TextAlign.Center
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(vertical = 2.dp)
                ) {
                    items(
                        items = state.entries,
                        key = { it.path },
                        contentType = { if (it.isDirectory) "dir" else "file" }
                    ) { entry ->
                        val subtitle = remember(entry.lastModified, entry.size, entry.isDirectory) {
                            val sizePart = if (entry.isDirectory) "folder" else formatBytes(entry.size)
                            "$sizePart · ${dateFormatter.format(Date(entry.lastModified))}"
                        }
                        EntryRow(
                            entry = entry,
                            subtitle = subtitle,
                            onClick = {
                                if (entry.isDirectory) vm.navigate(entry.path)
                                else vm.open(entry)
                            },
                            onPreview = { vm.previewEntry(entry) },
                            onDelete = { deleteEntryTarget = entry },
                            onShare = { shareFile(entry) }
                        )
                        HorizontalDivider(thickness = 1.dp, color = DividerHairline)
                    }
                }
            }
        }
    }

    // ── Code Editor Overlay ───────────────────────────────────────────────────
    state.editing?.let { target ->
        BackHandler(enabled = state.preview == null) { vm.closeEditor() }
        FileEditorSheet(
            target = target,
            saved = state.saved,
            statusMessage = state.statusMessage,
            onClose = { vm.closeEditor() },
            onRefresh = { vm.reloadEditor() },
            onPreview = { liveContent -> vm.previewContent(target.path, liveContent) },
            onDelete = { deletePathTarget = target.path },
            onSave = { content -> vm.saveContent(target.path, content) }
        )
    }

    // ── In-App Code Preview Overlay ───────────────────────────────────────────
    state.preview?.let { previewTarget ->
        BackHandler { vm.closePreview() }
        CodePreviewSheet(
            target = previewTarget,
            onClose = { vm.closePreview() }
        )
    }

    // ── Delete Confirmation Dialog (File List) ────────────────────────────────
    deleteEntryTarget?.let { entry ->
        AlertDialog(
            onDismissRequest = { deleteEntryTarget = null },
            containerColor = BgBar,
            titleContentColor = TextPrimary,
            textContentColor = TextSecondary,
            title = {
                Text(
                    text = if (entry.isDirectory) "Delete folder?" else "Delete file?",
                    fontWeight = FontWeight.SemiBold
                )
            },
            text = {
                Text(
                    text = if (entry.isDirectory) {
                        "Are you sure you want to permanently delete \"${entry.name}\" and everything inside it?"
                    } else {
                        "Are you sure you want to permanently delete \"${entry.name}\"?"
                    }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        vm.delete(entry)
                        deleteEntryTarget = null
                    }
                ) {
                    Text("Delete", color = AccentError, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteEntryTarget = null }) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }

    // ── Delete Confirmation Dialog (From Code Editor) ─────────────────────────
    deletePathTarget?.let { path ->
        AlertDialog(
            onDismissRequest = { deletePathTarget = null },
            containerColor = BgBar,
            titleContentColor = TextPrimary,
            textContentColor = TextSecondary,
            title = { Text("Delete file?", fontWeight = FontWeight.SemiBold) },
            text = { Text("Are you sure you want to permanently delete \"${path.substringAfterLast('/')}\"?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        vm.deleteByPath(path)
                        deletePathTarget = null
                    }
                ) {
                    Text("Delete", color = AccentError, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { deletePathTarget = null }) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }

    // ── New File / Folder Dialog ──────────────────────────────────────────────
    when (showNewDialog) {
        NewDialog.File -> NameDialog(
            title = "New file",
            label = "File name (e.g. main.py)",
            onConfirm = { vm.newFile(it); showNewDialog = null },
            onDismiss = { showNewDialog = null }
        )
        NewDialog.Folder -> NameDialog(
            title = "New folder",
            label = "Folder name",
            onConfirm = { vm.newFolder(it); showNewDialog = null },
            onDismiss = { showNewDialog = null }
        )
        null -> {}
    }
}

private enum class NewDialog { File, Folder }

@Composable
private fun HeaderIconBtn(
    icon: ImageVector,
    contentDescription: String,
    tint: Color = TextPrimary,
    onClick: () -> Unit
) {
    IconButton(onClick = onClick) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun ToolbarChip(
    icon: ImageVector,
    label: String,
    enabled: Boolean = true,
    tint: Color = TextSecondary,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(8.dp))
            .background(BgSurface)
            .border(1.dp, BorderSubtle, RoundedCornerShape(8.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (enabled) tint else TextMuted,
            modifier = Modifier.size(14.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (enabled) TextPrimary else TextMuted
        )
    }
}

@Composable
private fun StatusBanner(
    text: String,
    accent: Color,
    onDismiss: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(BgBar)
            .padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = accent,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.weight(1f),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        IconButton(onClick = onDismiss) {
            Icon(Icons.Rounded.Close, contentDescription = "Dismiss", tint = accent, modifier = Modifier.size(16.dp))
        }
    }
    HorizontalDivider(thickness = 1.dp, color = BorderSubtle)
}

@Composable
private fun EntryRow(
    entry: WorkspaceManager.WorkspaceEntry,
    subtitle: String,
    onClick: () -> Unit,
    onPreview: () -> Unit,
    onDelete: () -> Unit,
    onShare: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(start = 16.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = if (entry.isDirectory) Icons.Rounded.Folder else Icons.Rounded.Description,
            contentDescription = null,
            tint = if (entry.isDirectory) TextPrimary else TextSecondary,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.size(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = entry.name,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (entry.isDirectory) FontWeight.SemiBold else FontWeight.Normal,
                color = TextPrimary,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = TextMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (!entry.isDirectory) {
                IconButton(onClick = onPreview) {
                    Icon(
                        Icons.Rounded.PlayArrow,
                        contentDescription = "Preview",
                        tint = AccentWhite,
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(onClick = onShare) {
                    Icon(
                        Icons.Rounded.Share,
                        contentDescription = "Share",
                        tint = TextSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            IconButton(onClick = onDelete) {
                Icon(
                    Icons.Rounded.Delete,
                    contentDescription = "Delete",
                    tint = TextMuted,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun FileEditorSheet(
    target: EditTarget,
    saved: Boolean,
    statusMessage: String?,
    onClose: () -> Unit,
    onRefresh: () -> Unit,
    onPreview: (String) -> Unit,
    onDelete: () -> Unit,
    onSave: (String) -> Unit
) {
    val version = (target as? EditTarget.TextFile)?.version ?: 0
    var content by remember(target.path, version) { mutableStateOf(target.initialContent) }
    var wordWrap by remember { mutableStateOf(false) }
    var copiedFeedback by remember { mutableStateOf(false) }
    val isDir = target is EditTarget.Directory
    val isDirty = !isDir && content != target.initialContent
    val ctx = LocalContext.current

    val verticalScroll = rememberScrollState()
    val horizontalScroll = rememberScrollState()

    val lineCount = remember(content) { countLines(content) }
    val byteCount = remember(content) { utf8ByteLength(content) }
    val gutterDigits = lineCount.toString().length.coerceAtLeast(2)
    val gutterWidth = (gutterDigits * 9 + 22).dp
    val gutterNumbers = remember(lineCount) {
        buildString(lineCount * (gutterDigits + 1)) {
            for (i in 1..lineCount) {
                if (i > 1) append('\n')
                append(i)
            }
        }
    }

    val codeTextStyle = MaterialTheme.typography.bodySmall.copy(
        fontFamily = FontFamily.Monospace,
        fontSize = 13.sp,
        lineHeight = 20.sp,
        color = TextPrimary
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BgCanvas)
            .imePadding()
    ) {
        // ── Editor Top Bar ────────────────────────────────────────────────────
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(BgBar)
                .statusBarsPadding()
                .padding(horizontal = 6.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            HeaderIconBtn(
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "Back",
                onClick = onClose
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 4.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = target.path.substringAfterLast('/'),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = FontFamily.Monospace,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (isDirty) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(AccentWhite)
                        )
                    }
                }
                Text(
                    text = if (isDir) "directory tree" else target.path,
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (!isDir) {
                HeaderIconBtn(
                    icon = Icons.Rounded.PlayArrow,
                    contentDescription = "Preview",
                    tint = AccentWhite,
                    onClick = { onPreview(content) }
                )
                HeaderIconBtn(
                    icon = Icons.Rounded.Refresh,
                    contentDescription = "Refresh",
                    tint = TextSecondary,
                    onClick = onRefresh
                )
                HeaderIconBtn(
                    icon = Icons.Rounded.Delete,
                    contentDescription = "Delete",
                    tint = AccentError,
                    onClick = onDelete
                )
                Row(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .padding(end = 6.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(if (isDirty) AccentWhite else BgSurface)
                        .border(
                            1.dp,
                            if (isDirty) AccentWhite else BorderSubtle,
                            RoundedCornerShape(9.dp)
                        )
                        .clickable { onSave(content) }
                        .padding(horizontal = 11.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = if (!isDirty && saved) Icons.Rounded.Check else Icons.Rounded.Save,
                        contentDescription = "Save",
                        tint = if (isDirty) BgCanvas else TextPrimary,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = if (isDirty) "Save" else if (saved) "Saved" else "Save",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isDirty) BgCanvas else TextPrimary
                    )
                }
            }
        }
        HorizontalDivider(thickness = 1.dp, color = BorderSubtle)

        // ── Code Canvas (ZERO border, drawBehind Gutter + BasicTextField) ─────
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(BgCanvas)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(verticalScroll)
                    .then(
                        if (!isDir) {
                            Modifier.drawBehind {
                                val gw = gutterWidth.toPx()
                                drawRect(
                                    color = BgGutter,
                                    topLeft = Offset.Zero,
                                    size = Size(gw, size.height)
                                )
                                drawLine(
                                    color = BorderSubtle,
                                    start = Offset(gw, 0f),
                                    end = Offset(gw, size.height),
                                    strokeWidth = 1.dp.toPx()
                                )
                            }
                        } else {
                            Modifier
                        }
                    )
            ) {
                if (!isDir) {
                    Text(
                        text = gutterNumbers,
                        style = codeTextStyle.copy(
                            color = TextMuted,
                            textAlign = TextAlign.End
                        ),
                        modifier = Modifier
                            .width(gutterWidth)
                            .padding(horizontal = 10.dp, vertical = 14.dp)
                    )
                }

                val codeModifier = if (wordWrap || isDir) {
                    Modifier
                        .weight(1f)
                        .padding(horizontal = 14.dp, vertical = 14.dp)
                } else {
                    Modifier
                        .weight(1f)
                        .horizontalScroll(horizontalScroll)
                        .padding(horizontal = 14.dp, vertical = 14.dp)
                }

                if (isDir) {
                    Text(
                        text = content,
                        style = codeTextStyle,
                        modifier = codeModifier
                    )
                } else {
                    BasicTextField(
                        value = content,
                        onValueChange = { content = it },
                        textStyle = codeTextStyle,
                        cursorBrush = SolidColor(AccentWhite),
                        modifier = codeModifier.fillMaxWidth(),
                        decorationBox = { innerTextField ->
                            if (content.isEmpty()) {
                                Text(
                                    text = "// Empty file",
                                    style = codeTextStyle.copy(color = TextMuted)
                                )
                            }
                            innerTextField()
                        }
                    )
                }
            }
        }

        // ── Bottom IDE Status Bar ─────────────────────────────────────────────
        HorizontalDivider(thickness = 1.dp, color = BorderSubtle)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(BgBar)
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = if (isDir) "TREE" else languageLabel(target.path),
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.SemiBold,
                color = AccentWhite
            )
            Text(
                text = "$lineCount ln · ${formatBytes(byteCount)}",
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = TextSecondary,
                modifier = Modifier.weight(1f)
            )
            if (statusMessage != null && !isDirty) {
                Text(
                    text = statusMessage,
                    style = MaterialTheme.typography.labelSmall,
                    color = AccentWhite,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (!isDir) {
                Row(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (wordWrap) AccentWhite.copy(alpha = 0.14f) else BgSurface)
                        .border(1.dp, if (wordWrap) AccentWhite.copy(alpha = 0.45f) else BorderSubtle, RoundedCornerShape(6.dp))
                        .clickable { wordWrap = !wordWrap }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        Icons.Rounded.WrapText,
                        contentDescription = "Word wrap",
                        tint = if (wordWrap) AccentWhite else TextSecondary,
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        "Wrap",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (wordWrap) AccentWhite else TextSecondary
                    )
                }
                Row(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(6.dp))
                        .background(BgSurface)
                        .border(1.dp, BorderSubtle, RoundedCornerShape(6.dp))
                        .clickable {
                            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText(target.path.substringAfterLast('/'), content))
                            copiedFeedback = true
                        }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        if (copiedFeedback) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                        contentDescription = "Copy",
                        tint = if (copiedFeedback) AccentWhite else TextSecondary,
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        if (copiedFeedback) "Copied" else "Copy",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (copiedFeedback) AccentWhite else TextSecondary
                    )
                }
            }
        }
    }
}

@Composable
private fun NameDialog(
    title: String,
    label: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = BgBar,
        titleContentColor = TextPrimary,
        title = { Text(title, fontWeight = FontWeight.SemiBold) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(label) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank(),
                onClick = { onConfirm(name.trim()) }
            ) { Text("Create", color = AccentWhite, fontWeight = FontWeight.SemiBold) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = TextSecondary) }
        }
    )
}

private fun formatBytes(bytes: Long): String = when {
    bytes < 1024 -> "${bytes}B"
    bytes < 1024 * 1024 -> "%.1fK".format(bytes / 1024.0)
    else -> "%.1fM".format(bytes / (1024.0 * 1024))
}
