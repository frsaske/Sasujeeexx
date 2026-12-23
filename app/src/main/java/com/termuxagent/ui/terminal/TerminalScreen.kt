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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ClearAll
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.termuxagent.ui.ViewModelFactories
import com.termuxagent.ui.theme.InkBlack
import com.termuxagent.ui.theme.InkBorder
import com.termuxagent.ui.theme.InkBorderSoft
import com.termuxagent.ui.theme.InkOnBg
import com.termuxagent.ui.theme.InkOnPrimary
import com.termuxagent.ui.theme.InkOnSurface
import com.termuxagent.ui.theme.InkOnSurfaceD
import com.termuxagent.ui.theme.InkOnSurfaceV
import com.termuxagent.ui.theme.InkPrimary
import com.termuxagent.ui.theme.InkSurface
import com.termuxagent.ui.theme.InkSurfaceHi
import com.termuxagent.ui.theme.MonoTextStyle
import com.termuxagent.ui.theme.StatusError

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
            .background(InkBlack)
    ) {
        // Top bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(InkSurface)
                .statusBarsPadding()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back",
                    tint = InkOnBg
                )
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
                        color = InkOnBg
                    )
                    if (state.prootInstalled && !state.useBasicShell) {
                        Text(
                            text = "ALPINE",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold,
                            color = InkOnBg,
                            modifier = Modifier
                                .clip(RoundedCornerShape(5.dp))
                                .background(InkSurfaceHi)
                                .border(1.dp, InkBorder, RoundedCornerShape(5.dp))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    } else if (state.useBasicShell && !state.prootInstalled) {
                        Text(
                            text = "INSTALL LINUX",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Medium,
                            color = InkOnBg,
                            modifier = Modifier
                                .clip(RoundedCornerShape(5.dp))
                                .background(InkSurfaceHi)
                                .border(1.dp, InkBorder, RoundedCornerShape(5.dp))
                                .clickable { vm.showInstallPrompt() }
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
                Text(
                    state.cwdDisplay,
                    style = MaterialTheme.typography.labelSmall,
                    color = InkOnSurfaceD,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (state.running) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = InkPrimary
                )
                Spacer(Modifier.size(8.dp))
            }
            if (state.prootInstalled || state.useBasicShell) {
                IconButton(onClick = { vm.clearOutput() }) {
                    Icon(
                        Icons.Rounded.ClearAll,
                        contentDescription = "Clear terminal",
                        tint = InkOnSurfaceV
                    )
                }
            }
            if (state.prootInstalled && !state.running) {
                IconButton(onClick = { showUninstallDialog = true }) {
                    Icon(
                        Icons.Rounded.DeleteOutline,
                        contentDescription = "Remove Linux",
                        tint = InkOnSurfaceV
                    )
                }
            }
        }
        HorizontalDivider(thickness = 1.dp, color = InkBorderSoft)

        if (!state.prootInstalled && !state.useBasicShell) {
            ProotInstallView(
                state = state,
                onToggleDevTools = { vm.setIncludeDevTools(it) },
                onInstall = { vm.startProotInstall() },
                onUseBasicShell = { vm.useBasicShellMode() }
            )
        } else {
            // Minimal monochrome shortcut strip when PRoot is active
            if (state.prootInstalled && !state.useBasicShell) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(InkBlack)
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        "python3 --version",
                        "git --version",
                        "apk add ",
                        "ls -la",
                        "pwd"
                    ).forEach { snippet ->
                        Text(
                            text = snippet.trim(),
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = InkOnSurfaceV,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(InkSurface)
                                .border(1.dp, InkBorderSoft, RoundedCornerShape(8.dp))
                                .clickable {
                                    if (snippet.endsWith(" ")) {
                                        input = snippet
                                    } else {
                                        vm.execute(snippet)
                                    }
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
                HorizontalDivider(thickness = 1.dp, color = InkBorderSoft)
            }

            // Output area
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(InkBlack)
            ) {
                SelectionContainer {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        items(state.lines, key = { it.id }) { line ->
                            TerminalLineView(line)
                        }
                    }
                }
            }

            // Clean monochrome command input bar
            HorizontalDivider(thickness = 1.dp, color = InkBorderSoft)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(InkSurface)
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(InkBlack)
                        .border(1.dp, InkBorderSoft, RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = if (state.prootInstalled && !state.useBasicShell) "#" else "$",
                        style = MonoTextStyle.copy(
                            color = InkOnBg,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    )
                    BasicTextField(
                        value = input,
                        onValueChange = { input = it },
                        singleLine = true,
                        textStyle = MonoTextStyle.copy(color = InkOnBg, fontSize = 13.sp),
                        cursorBrush = SolidColor(InkPrimary),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = {
                            if (input.isNotBlank() && !state.running) {
                                vm.execute(input)
                                input = ""
                            }
                        }),
                        modifier = Modifier.weight(1f),
                        decorationBox = { inner ->
                            if (input.isEmpty()) {
                                Text(
                                    text = if (state.prootInstalled && !state.useBasicShell) {
                                        "python3, git, apk add…"
                                    } else {
                                        "Enter command…"
                                    },
                                    style = MonoTextStyle.copy(color = InkOnSurfaceD, fontSize = 13.sp)
                                )
                            }
                            inner()
                        }
                    )
                }

                if (state.running) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(StatusError)
                            .clickable { vm.stopRunning() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Rounded.Stop,
                            contentDescription = "Stop",
                            tint = InkOnBg,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                } else {
                    val canRun = input.isNotBlank()
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(if (canRun) InkPrimary else InkSurfaceHi)
                            .border(1.dp, if (canRun) InkPrimary else InkBorderSoft, CircleShape)
                            .clickable(enabled = canRun) {
                                vm.execute(input)
                                input = ""
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Rounded.PlayArrow,
                            contentDescription = "Run",
                            tint = if (canRun) InkOnPrimary else InkOnSurfaceD,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }

    if (showUninstallDialog) {
        AlertDialog(
            onDismissRequest = { showUninstallDialog = false },
            containerColor = InkSurface,
            titleContentColor = InkOnBg,
            textContentColor = InkOnSurfaceV,
            title = { Text("Remove Linux environment?", fontWeight = FontWeight.SemiBold) },
            text = {
                Text(
                    "Deletes the Alpine PRoot installation (${state.installedSizeMb} MB). Your Workspace files stay untouched."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showUninstallDialog = false
                    vm.uninstallProot()
                }) {
                    Text("Remove", color = StatusError, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showUninstallDialog = false }) {
                    Text("Cancel", color = InkOnSurfaceV)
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
    val sizeSummary = if (state.includeDevTools) "~35 MB download · ~95 MB on disk" else "~3.8 MB download · ~12 MB on disk"

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(InkBlack)
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 460.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(InkSurface)
                .border(1.dp, InkBorderSoft, RoundedCornerShape(18.dp))
                .padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // Minimal monochrome header
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(InkSurfaceHi)
                        .border(1.dp, InkBorder, RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Terminal,
                        contentDescription = null,
                        tint = InkOnBg,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Install Terminal",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = InkOnBg
                    )
                    Text(
                        text = "Alpine Linux 3.20 · PRoot · ${state.archLabel}",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = InkOnSurfaceV
                    )
                }
            }

            // Clean 3-row spec block
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(InkBlack)
                    .border(1.dp, InkBorderSoft, RoundedCornerShape(12.dp))
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SpecRow("Size", sizeSummary)
                SpecRow("Sources", "alpinelinux.org · termux.dev")
                SpecRow("Workspace", "/workspace")
            }

            // Minimal monochrome option selector
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (state.includeDevTools) InkSurfaceHi else InkBlack)
                    .border(
                        1.dp,
                        if (state.includeDevTools) InkBorder else InkBorderSoft,
                        RoundedCornerShape(12.dp)
                    )
                    .clickable(enabled = !state.installing) { onToggleDevTools(!state.includeDevTools) }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(20.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (state.includeDevTools) InkPrimary else InkBlack)
                        .border(
                            1.dp,
                            if (state.includeDevTools) InkPrimary else InkBorder,
                            RoundedCornerShape(6.dp)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    if (state.includeDevTools) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            tint = InkOnPrimary,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Include Python, Git & Tools",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = InkOnBg
                    )
                    Text(
                        text = "python3, pip, git, bash & curl",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = InkOnSurfaceD
                    )
                }
            }

            if (state.installing) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = state.installStage,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium,
                            color = InkOnBg
                        )
                        if (state.installProgress >= 0f) {
                            Text(
                                text = "${(state.installProgress * 100).toInt()}%",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = InkOnSurfaceV
                            )
                        }
                    }
                    if (state.installProgress < 0f) {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                                .clip(RoundedCornerShape(2.dp)),
                            color = InkPrimary,
                            trackColor = InkBorderSoft
                        )
                    } else {
                        LinearProgressIndicator(
                            progress = { state.installProgress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                                .clip(RoundedCornerShape(2.dp)),
                            color = InkPrimary,
                            trackColor = InkBorderSoft
                        )
                    }
                    Text(
                        text = state.installDetail,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = InkOnSurfaceD,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            state.installError?.let { err ->
                Text(
                    text = err,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = StatusError,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(StatusError.copy(alpha = 0.1f))
                        .border(1.dp, StatusError.copy(alpha = 0.3f), RoundedCornerShape(10.dp))
                        .padding(10.dp)
                )
            }

            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Button(
                    onClick = onInstall,
                    enabled = !state.installing,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = InkPrimary,
                        contentColor = InkOnPrimary,
                        disabledContainerColor = InkSurfaceHi,
                        disabledContentColor = InkOnSurfaceD
                    )
                ) {
                    Text(
                        text = if (state.installing) "Installing…" else "Install Terminal",
                        fontWeight = FontWeight.SemiBold
                    )
                }

                if (!state.installing) {
                    TextButton(onClick = onUseBasicShell) {
                        Text(
                            text = "Use basic shell",
                            style = MaterialTheme.typography.labelMedium,
                            color = InkOnSurfaceD
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SpecRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = InkOnSurfaceD
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelSmall,
            fontFamily = FontFamily.Monospace,
            color = InkOnSurfaceV
        )
    }
}

@Composable
private fun TerminalLineView(line: TerminalLine) {
    val color = when (line.kind) {
        TerminalLine.Kind.Input -> InkOnBg
        TerminalLine.Kind.Output -> InkOnSurface
        TerminalLine.Kind.Error -> StatusError
        TerminalLine.Kind.Info -> InkOnSurfaceD
    }
    val weight = if (line.kind == TerminalLine.Kind.Input) FontWeight.SemiBold else FontWeight.Normal
    Text(
        text = line.text,
        style = MonoTextStyle.copy(
            color = color,
            fontSize = 12.5.sp,
            lineHeight = 19.sp,
            fontWeight = weight
        ),
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 1.dp)
    )
}
