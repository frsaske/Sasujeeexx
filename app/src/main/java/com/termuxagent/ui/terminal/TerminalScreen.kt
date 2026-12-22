package com.termuxagent.ui.terminal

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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ClearAll
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.termuxagent.ui.ViewModelFactories
import com.termuxagent.ui.theme.MonoTextStyle
import com.termuxagent.ui.theme.StatusError
import com.termuxagent.ui.theme.StatusSuccess

private val BgCard = Color(0xFF141820)
private val BgBar = Color(0xFF12151B)
private val BorderSubtle = Color(0xFF232833)
private val AccentBlue = Color(0xFF60A5FA)
private val AccentGreen = Color(0xFF34D399)
private val AccentRed = Color(0xFFF87171)

@Composable
fun TerminalScreen(
    onBack: () -> Unit,
    vm: TerminalViewModel = viewModel(factory = ViewModelFactories.terminal)
) {
    val state by vm.state.collectAsState()
    var input by remember { mutableStateOf("") }
    var showUninstallDialog by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    LaunchedEffect(state.lines.size) {
        if (state.lines.isNotEmpty()) {
            listState.animateScrollToItem(state.lines.lastIndex.coerceAtLeast(0))
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Top bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(BgBar)
                .statusBarsPadding()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
            }
            Column(modifier = Modifier.weight(1f).padding(start = 4.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        "Terminal",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    if (state.prootInstalled && !state.useBasicShell) {
                        Text(
                            text = "ALPINE PROOT",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold,
                            color = AccentGreen,
                            modifier = Modifier
                                .clip(RoundedCornerShape(5.dp))
                                .background(AccentGreen.copy(alpha = 0.14f))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    } else if (state.useBasicShell && !state.prootInstalled) {
                        Text(
                            text = "INSTALL LINUX",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = AccentBlue,
                            modifier = Modifier
                                .clip(RoundedCornerShape(5.dp))
                                .background(AccentBlue.copy(alpha = 0.14f))
                                .clickable { vm.showInstallPrompt() }
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
                Text(
                    state.cwdDisplay,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (state.running) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                Spacer(Modifier.size(6.dp))
            }
            if (state.prootInstalled || state.useBasicShell) {
                IconButton(onClick = { vm.clearOutput() }) {
                    Icon(
                        Icons.Rounded.ClearAll,
                        contentDescription = "Clear terminal",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (state.prootInstalled && !state.running) {
                IconButton(onClick = { showUninstallDialog = true }) {
                    Icon(
                        Icons.Rounded.DeleteOutline,
                        contentDescription = "Uninstall Linux",
                        tint = AccentRed.copy(alpha = 0.85f)
                    )
                }
            }
        }
        HorizontalDivider(thickness = 1.dp, color = BorderSubtle)

        if (!state.prootInstalled && !state.useBasicShell) {
            ProotInstallView(
                state = state,
                onToggleDevTools = { vm.setIncludeDevTools(it) },
                onInstall = { vm.startProotInstall() },
                onUseBasicShell = { vm.useBasicShellMode() }
            )
        } else {
            // Quick command shortcuts when PRoot is active
            if (state.prootInstalled && !state.useBasicShell) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(BgBar)
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        "python3 --version",
                        "git --version",
                        "apk add ",
                        "ls -la",
                        "uname -a"
                    ).forEach { snippet ->
                        Text(
                            text = snippet.trim(),
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .clip(RoundedCornerShape(7.dp))
                                .background(BgCard)
                                .border(1.dp, BorderSubtle, RoundedCornerShape(7.dp))
                                .clickable {
                                    if (snippet.endsWith(" ")) {
                                        input = snippet
                                    } else {
                                        vm.execute(snippet)
                                    }
                                }
                                .padding(horizontal = 9.dp, vertical = 5.dp)
                        )
                    }
                }
                HorizontalDivider(thickness = 1.dp, color = BorderSubtle)
            }

            // Output area
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                SelectionContainer {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        items(state.lines, key = { it.id }) { line ->
                            TerminalLineView(line)
                        }
                    }
                }
            }

            // Input bar
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .imePadding(),
                color = MaterialTheme.colorScheme.background,
                tonalElevation = 0.dp
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        if (state.prootInstalled && !state.useBasicShell) "#" else "$",
                        style = MonoTextStyle.copy(color = AccentGreen, fontSize = 14.sp),
                        modifier = Modifier.padding(start = 6.dp)
                    )
                    OutlinedTextField(
                        value = input,
                        onValueChange = { input = it },
                        modifier = Modifier.weight(1f),
                        placeholder = {
                            Text(
                                if (state.prootInstalled && !state.useBasicShell) "python3, git, apk add…" else "Run a command…",
                                style = MonoTextStyle.copy(
                                    fontSize = 13.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                                )
                            )
                        },
                        shape = RoundedCornerShape(14.dp),
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f),
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent
                        ),
                        textStyle = MonoTextStyle.copy(color = MaterialTheme.colorScheme.onBackground, fontSize = 13.sp),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = {
                            if (input.isNotBlank() && !state.running) {
                                vm.execute(input)
                                input = ""
                            }
                        })
                    )
                    if (state.running) {
                        IconButton(
                            onClick = { vm.stopRunning() },
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(50))
                                .background(AccentRed, RoundedCornerShape(50))
                        ) {
                            Icon(
                                Icons.Rounded.Stop,
                                contentDescription = "Stop",
                                tint = Color(0xFF0B0D10)
                            )
                        }
                    } else {
                        IconButton(
                            onClick = {
                                if (input.isNotBlank()) {
                                    vm.execute(input)
                                    input = ""
                                }
                            },
                            enabled = input.isNotBlank(),
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(50))
                                .background(
                                    if (input.isNotBlank()) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.surfaceVariant,
                                    RoundedCornerShape(50)
                                )
                        ) {
                            Icon(
                                Icons.Rounded.PlayArrow,
                                contentDescription = "Run",
                                tint = if (input.isNotBlank()) MaterialTheme.colorScheme.onPrimary
                                else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }

    if (showUninstallDialog) {
        AlertDialog(
            onDismissRequest = { showUninstallDialog = false },
            containerColor = BgBar,
            title = { Text("Remove Alpine PRoot?", fontWeight = FontWeight.SemiBold) },
            text = {
                Text(
                    "This deletes the downloaded Linux environment (${state.installedSizeMb} MB) from app storage. Your Workspace files stay safe."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showUninstallDialog = false
                    vm.uninstallProot()
                }) {
                    Text("Remove", color = AccentRed, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showUninstallDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun ProotInstallView(
    state: TerminalUiState,
    onToggleDevTools: (Boolean) -> Unit,
    onInstall: () -> Unit,
    onUseBasicShell: () -> Unit
) {
    val downloadSizeLabel = if (state.includeDevTools) "~35 MB total (3.8 MB base + Python/Git)" else "~3.8 MB download"
    val diskSizeLabel = if (state.includeDevTools) "~95 MB extracted" else "~12 MB extracted"

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(20.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(BgCard)
                .border(1.dp, BorderSubtle, RoundedCornerShape(16.dp))
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(AccentGreen.copy(alpha = 0.14f))
                        .border(1.dp, AccentGreen.copy(alpha = 0.3f), RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Terminal,
                        contentDescription = null,
                        tint = AccentGreen,
                        modifier = Modifier.size(24.dp)
                    )
                }
                Column {
                    Text(
                        text = "Install Linux Terminal",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "Alpine Linux 3.20 + PRoot (no root)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xFF0B0D10))
                    .border(1.dp, BorderSubtle, RoundedCornerShape(10.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                InfoSpecRow("Architecture", state.archLabel)
                InfoSpecRow("Download size", downloadSizeLabel)
                InfoSpecRow("Storage used", diskSizeLabel)
                InfoSpecRow("RootFS source", "dl-cdn.alpinelinux.org")
                InfoSpecRow("PRoot source", "packages.termux.dev")
                InfoSpecRow("Workspace", "Mounted at /workspace")
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xFF10141B))
                    .border(1.dp, BorderSubtle, RoundedCornerShape(10.dp))
                    .clickable(enabled = !state.installing) { onToggleDevTools(!state.includeDevTools) }
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Checkbox(
                    checked = state.includeDevTools,
                    onCheckedChange = if (state.installing) null else onToggleDevTools,
                    colors = CheckboxDefaults.colors(checkedColor = AccentGreen)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Include Python 3, pip, Git, Bash & Curl",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "Run python3, git clone, pip & apk packages immediately",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (state.installing) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = state.installStage,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = AccentBlue
                        )
                        if (state.installProgress >= 0f) {
                            Text(
                                text = "${(state.installProgress * 100).toInt()}%",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    if (state.installProgress < 0f) {
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp)),
                            color = AccentGreen
                        )
                    } else {
                        LinearProgressIndicator(
                            progress = { state.installProgress },
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp)),
                            color = AccentGreen
                        )
                    }
                    Text(
                        text = state.installDetail,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            state.installError?.let { err ->
                Text(
                    text = err,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = AccentRed,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(AccentRed.copy(alpha = 0.12f))
                        .padding(10.dp)
                )
            }

            Button(
                onClick = onInstall,
                enabled = !state.installing,
                modifier = Modifier.fillMaxWidth().height(48.dp),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = AccentGreen,
                    contentColor = Color(0xFF07120D)
                )
            ) {
                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(8.dp))
                Text(
                    text = if (state.installing) "Installing…" else "Download & Install",
                    fontWeight = FontWeight.SemiBold
                )
            }

            if (!state.installing) {
                TextButton(
                    onClick = onUseBasicShell,
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                ) {
                    Text(
                        text = "Use basic Android shell without installing",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun InfoSpecRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelSmall,
            fontFamily = FontFamily.Monospace,
            color = MaterialTheme.colorScheme.onBackground
        )
    }
}

@Composable
private fun TerminalLineView(line: TerminalLine) {
    val color = when (line.kind) {
        TerminalLine.Kind.Input -> AccentGreen
        TerminalLine.Kind.Output -> MaterialTheme.colorScheme.onSurface
        TerminalLine.Kind.Error -> StatusError
        TerminalLine.Kind.Info -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val weight = if (line.kind == TerminalLine.Kind.Input) FontWeight.SemiBold else FontWeight.Normal
    Text(
        text = line.text,
        style = MonoTextStyle.copy(color = color, fontSize = 12.sp, fontWeight = weight),
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 1.dp)
    )
}
