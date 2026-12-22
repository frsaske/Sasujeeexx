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
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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

private val BgCanvas = Color(0xFF0B0D10)
private val BgBar = Color(0xFF12151B)
private val BgGutter = Color(0xFF0E1116)
private val BgButton = Color(0xFF181C24)
private val BorderSubtle = Color(0xFF232833)
private val TextPrimary = Color(0xFFF3F4F6)
private val TextSecondary = Color(0xFF9CA3AF)
private val TextMuted = Color(0xFF5B6473)
private val AccentBlue = Color(0xFF60A5FA)
private val AccentGreen = Color(0xFF34D399)
private val AccentAmber = Color(0xFFFBBF24)
private val AccentRed = Color(0xFFF87171)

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

private fun fileBadgeColor(name: String, isDir: Boolean): Color {
    if (isDir) return AccentAmber
    return when (name.substringAfterLast('.', "").lowercase()) {
        "kt", "kts", "java" -> Color(0xFFA78BFA)
        "py" -> AccentBlue
        "js", "jsx", "ts", "tsx" -> AccentAmber
        "sh", "bash" -> AccentGreen
        "json", "yaml", "yml", "xml", "toml" -> Color(0xFF2DD4BF)
        "html", "css" -> Color(0xFFFB7185)
        "md", "txt" -> TextSecondary
        else -> TextPrimary
    }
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
                .padding(horizontal = 10.dp, vertical = 10.dp),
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
                    .padding(horizontal = 10.dp)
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
            // Top-right Export ZIP button
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(BgButton)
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
                        color = AccentBlue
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
                        tint = AccentBlue,
                        modifier = Modifier.size(16.dp)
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

        // ── Secondary Action Toolbar ──────────────────────────────────────────
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(BgBar)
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
                    tint = AccentGreen,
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
                accent = AccentRed,
                onDismiss = { vm.clearError() }
            )
        }
        state.statusMessage?.let { msg ->
            StatusBanner(
                text = msg,
                accent = AccentGreen,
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
                        modifier = Modifier.size(52.dp)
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
                    contentPadding = PaddingValues(vertical = 4.dp)
                ) {
                    items(state.entries, key = { it.path }) { entry ->
                        EntryRow(
                            entry = entry,
                            onClick = {
                                if (entry.isDirectory) vm.navigate(entry.path)
                                else vm.open(entry)
                            },
                            onPreview = { vm.previewEntry(entry) },
                            onDelete = { deleteEntryTarget = entry },
                            onShare = { shareFile(entry) }
                        )
                        HorizontalDivider(thickness = 1.dp, color = Color(0xFF151820))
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
                    Text("Delete", color = AccentRed, fontWeight = FontWeight.SemiBold)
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
                    Text("Delete", color = AccentRed, fontWeight = FontWeight.SemiBold)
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
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(BgButton)
            .border(1.dp, BorderSubtle, RoundedCornerShape(9.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun ToolbarChip(
    icon: ImageVector,
    label: String,
    enabled: Boolean = true,
    tint: Color = TextPrimary,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(BgButton)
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
            modifier = Modifier.size(15.dp)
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
            .background(accent.copy(alpha = 0.12f))
            .padding(horizontal = 14.dp, vertical = 8.dp),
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
        IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
            Icon(Icons.Rounded.Close, contentDescription = "Dismiss", tint = accent, modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
private fun EntryRow(
    entry: WorkspaceManager.WorkspaceEntry,
    onClick: () -> Unit,
    onPreview: () -> Unit,
    onDelete: () -> Unit,
    onShare: () -> Unit
) {
    val accent = fileBadgeColor(entry.name, entry.isDirectory)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(accent.copy(alpha = 0.12f))
                .border(1.dp, accent.copy(alpha = 0.25f), RoundedCornerShape(8.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (entry.isDirectory) Icons.Rounded.Folder else Icons.Rounded.Description,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(18.dp)
            )
        }
        Spacer(Modifier.size(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = entry.name,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = TextPrimary,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val sub = if (entry.isDirectory) "folder" else formatBytes(entry.size)
            Text(
                text = "$sub · ${SimpleDateFormat("MMM d HH:mm", Locale.getDefault()).format(Date(entry.lastModified))}",
                style = MaterialTheme.typography.labelSmall,
                color = TextMuted
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (!entry.isDirectory) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(BgButton)
                        .clickable(onClick = onPreview),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Rounded.PlayArrow,
                        contentDescription = "Preview",
                        tint = AccentGreen,
                        modifier = Modifier.size(17.dp)
                    )
                }
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(BgButton)
                        .clickable(onClick = onShare),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Rounded.Share,
                        contentDescription = "Share",
                        tint = TextSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(BgButton)
                    .clickable(onClick = onDelete),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Rounded.Delete,
                    contentDescription = "Delete",
                    tint = AccentRed.copy(alpha = 0.85f),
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

    val lines = remember(content) { content.split('\n') }
    val lineCount = lines.size.coerceAtLeast(1)
    val gutterDigits = lineCount.toString().length.coerceAtLeast(2)
    val gutterNumbers = remember(lineCount) {
        (1..lineCount).joinToString("\n")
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
        // ── Editor Top Bar (with proper statusBarsPadding) ────────────────────
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(BgBar)
                .statusBarsPadding()
                .padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            HeaderIconBtn(
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "Back",
                onClick = onClose
            )
            Column(modifier = Modifier.weight(1f)) {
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
                                .size(7.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(AccentAmber)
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
                    tint = AccentGreen,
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
                    tint = AccentRed,
                    onClick = onDelete
                )
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(9.dp))
                        .background(if (isDirty) AccentBlue else BgButton)
                        .border(
                            1.dp,
                            if (isDirty) AccentBlue else BorderSubtle,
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
                        tint = if (isDirty) Color(0xFF08101A) else AccentGreen,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = if (isDirty) "Save" else if (saved) "Saved" else "Save",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isDirty) Color(0xFF08101A) else TextPrimary
                    )
                }
            }
        }
        HorizontalDivider(thickness = 1.dp, color = BorderSubtle)

        // ── Code Canvas (ZERO border, Line-Number Gutter + BasicTextField) ────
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
                    .height(IntrinsicSize.Min)
            ) {
                if (!isDir) {
                    // Line number gutter
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .background(BgGutter)
                            .padding(horizontal = 10.dp, vertical = 14.dp)
                    ) {
                        Text(
                            text = gutterNumbers,
                            style = codeTextStyle.copy(
                                color = TextMuted,
                                textAlign = TextAlign.End
                            ),
                            modifier = Modifier.width((gutterDigits * 9 + 6).dp)
                        )
                    }
                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .fillMaxHeight()
                            .background(Color(0xFF1B2029))
                    )
                }

                val codeModifier = if (wordWrap || isDir) {
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .padding(horizontal = 14.dp, vertical = 14.dp)
                } else {
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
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
                        cursorBrush = SolidColor(AccentBlue),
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
                color = AccentBlue
            )
            Text(
                text = "$lineCount ln · ${formatBytes(content.toByteArray().size.toLong())}",
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = TextSecondary,
                modifier = Modifier.weight(1f)
            )
            if (statusMessage != null && !isDirty) {
                Text(
                    text = statusMessage,
                    style = MaterialTheme.typography.labelSmall,
                    color = AccentGreen,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (!isDir) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (wordWrap) AccentBlue.copy(alpha = 0.18f) else BgButton)
                        .border(1.dp, if (wordWrap) AccentBlue.copy(alpha = 0.45f) else BorderSubtle, RoundedCornerShape(6.dp))
                        .clickable { wordWrap = !wordWrap }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        Icons.Rounded.WrapText,
                        contentDescription = "Word wrap",
                        tint = if (wordWrap) AccentBlue else TextSecondary,
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        "Wrap",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (wordWrap) AccentBlue else TextSecondary
                    )
                }
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(BgButton)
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
                        tint = if (copiedFeedback) AccentGreen else TextSecondary,
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        if (copiedFeedback) "Copied" else "Copy",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (copiedFeedback) AccentGreen else TextSecondary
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
            ) { Text("Create", color = AccentBlue, fontWeight = FontWeight.SemiBold) }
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
