package com.termuxagent.ui.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.termuxagent.R
import com.termuxagent.data.settings.FreeModelTier
import com.termuxagent.data.settings.TokenUsageStats
import com.termuxagent.data.settings.TokenUsageStore
import com.termuxagent.ui.ViewModelFactories
import com.termuxagent.ui.chat.components.ComposerBar
import com.termuxagent.ui.chat.components.MessageBubble
import com.termuxagent.ui.theme.InkBlack
import com.termuxagent.ui.theme.InkBorder
import com.termuxagent.ui.theme.InkBorderSoft
import com.termuxagent.ui.theme.InkOnBg
import com.termuxagent.ui.theme.InkOnPrimary
import com.termuxagent.ui.theme.InkOnSurfaceD
import com.termuxagent.ui.theme.InkOnSurfaceV
import com.termuxagent.ui.theme.InkPrimary
import com.termuxagent.ui.theme.InkSurface
import com.termuxagent.ui.theme.InkSurfaceHi
import com.termuxagent.ui.theme.StatusError
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    onOpenSettings: () -> Unit,
    onOpenWorkspace: () -> Unit,
    vm: ChatViewModel = viewModel(factory = ViewModelFactories.chat)
) {
    val state by vm.state.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val listState = rememberLazyListState()
    var showFreeModelSheet by remember { mutableStateOf(false) }
    var showUsageSheet by remember { mutableStateOf(false) }

    val isUsingFree = state.settings.isUsingFreeApi
    val isFreeLimitReached = isUsingFree && state.tokenUsage.isLimitReached

    LaunchedEffect(state.error) {
        state.error?.let {
            snackbarHostState.showSnackbar(it)
            vm.dismissError()
        }
    }

    LaunchedEffect(state.messages.size, state.messages.lastOrNull()?.id) {
        if (state.messages.isNotEmpty()) {
            listState.animateScrollToItem(state.messages.lastIndex.coerceAtLeast(0))
        }
    }

    Scaffold(
        containerColor = InkBlack,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(InkBlack)
                    .statusBarsPadding()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    // Left title
                    Column(
                        modifier = Modifier.align(Alignment.CenterStart)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Text(
                                text = "sasukeX",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = InkOnBg,
                                maxLines = 1
                            )
                            StatusPulseDot(isRunning = state.isRunning)
                        }
                        if (!isUsingFree) {
                            Text(
                                text = state.settings.model,
                                style = MaterialTheme.typography.labelSmall,
                                color = InkOnSurfaceD,
                                fontFamily = FontFamily.Monospace,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    // True geometric top-center free model selector (borderless, minimal)
                    if (isUsingFree) {
                        Row(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { showFreeModelSheet = true }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = state.settings.displayModelName,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Medium,
                                color = InkOnBg,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                            Icon(
                                imageVector = Icons.Rounded.KeyboardArrowDown,
                                contentDescription = "Choose model",
                                tint = InkOnSurfaceV,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }

                    // Right actions: Token Usage + History + Clear
                    Row(
                        modifier = Modifier.align(Alignment.CenterEnd),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TokenUsageBadge(
                            totalTokens = if (isUsingFree) state.tokenUsage.todayTokens else state.chatTokens,
                            isLimitReached = isFreeLimitReached,
                            isRunning = state.isRunning,
                            onClick = {
                                vm.refreshUsageDate()
                                showUsageSheet = true
                            }
                        )
                        IconButton(
                            onClick = { vm.toggleSessionList() },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                Icons.Rounded.History,
                                contentDescription = "Sessions",
                                tint = InkOnBg,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        IconButton(
                            onClick = { vm.clear() },
                            enabled = state.messages.isNotEmpty(),
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                Icons.Rounded.DeleteSweep,
                                contentDescription = "Clear",
                                tint = if (state.messages.isNotEmpty()) InkOnBg else InkOnSurfaceD,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        },
        bottomBar = {
            Column(modifier = Modifier.fillMaxWidth()) {
                if (isFreeLimitReached) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(InkSurface)
                            .clickable { onOpenSettings() }
                            .padding(horizontal = 16.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Limit reached · Add your own API key",
                            style = MaterialTheme.typography.labelMedium,
                            color = StatusError
                        )
                        Text(
                            text = "Settings",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = InkOnBg
                        )
                    }
                }
                ComposerBar(
                    isRunning = state.isRunning,
                    onSend = { vm.send(it) },
                    onStop = { vm.stop() }
                )
            }
        }
    ) { inner ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(inner)
                .background(InkBlack)
        ) {
            if (state.messages.isEmpty()) {
                EmptyChatHint(
                    modelLabel = state.settings.displayModelName,
                    isFreeLimitReached = isFreeLimitReached,
                    onOpenSettings = onOpenSettings,
                    onOpenWorkspace = onOpenWorkspace,
                    onQuickPrompt = { vm.send(it) }
                )
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    items(state.messages, key = { it.id }) { msg ->
                        Box(modifier = Modifier.animateItemPlacement()) {
                            MessageBubble(message = msg)
                        }
                    }
                    item { Spacer(Modifier.size(8.dp)) }
                }
            }
        }
    }

    // ── Free Model Picker Bottom Sheet ────────────────────────────────────────
    if (showFreeModelSheet && isUsingFree) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showFreeModelSheet = false },
            sheetState = sheetState,
            containerColor = InkSurface,
            dragHandle = null
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Select Model",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = InkOnBg
                )

                FreeModelTier.entries.forEach { tier ->
                    val selected = state.settings.freeTier == tier
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (selected) Color(0xFF191919) else Color(0xFF101010))
                            .clickable {
                                vm.setFreeTierMode(tier.id)
                                showFreeModelSheet = false
                            }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(
                                text = tier.displayName,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = InkOnBg
                            )
                            Text(
                                text = tier.subtitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = InkOnSurfaceV
                            )
                        }
                        if (selected) {
                            Box(
                                modifier = Modifier
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .background(InkPrimary),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = "Selected",
                                    tint = InkOnPrimary,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.size(4.dp))
            }
        }
    }

    // ── Half-Page Token Usage Bottom Sheet ────────────────────────────────────
    if (showUsageSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showUsageSheet = false },
            sheetState = sheetState,
            containerColor = InkSurface,
            dragHandle = null
        ) {
            TokenUsageBottomSheetContent(
                stats = state.tokenUsage,
                chatTokens = state.chatTokens,
                isUsingFree = isUsingFree,
                onAddApiKey = {
                    showUsageSheet = false
                    onOpenSettings()
                },
                onClose = { showUsageSheet = false }
            )
        }
    }

    // ── Session List Bottom Sheet ─────────────────────────────────────────────
    if (state.showSessionList) {
        ModalBottomSheet(
            onDismissRequest = { vm.hideSessionList() },
            containerColor = InkSurface
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Chats",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = InkOnBg
                    )
                    TextButton(onClick = { vm.newSession() }) {
                        Icon(Icons.Rounded.Add, contentDescription = null, tint = InkOnBg, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.size(4.dp))
                        Text("New chat", color = InkOnBg)
                    }
                }
                Spacer(Modifier.size(12.dp))
                if (state.sessions.isEmpty()) {
                    Text(
                        "No saved chats yet.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = InkOnSurfaceV,
                        modifier = Modifier.padding(vertical = 24.dp)
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.heightIn(max = 400.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        items(state.sessions, key = { it.id }) { meta ->
                            val isCurrent = meta.id == state.currentSessionId
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (isCurrent) InkSurfaceHi else Color.Transparent)
                                    .clickable { vm.switchToSession(meta.id) }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        meta.title,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                                        color = InkOnBg,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        "${meta.messageCount} msgs · ${SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(Date(meta.updatedAt))}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = InkOnSurfaceD
                                    )
                                }
                                IconButton(onClick = { vm.deleteSession(meta.id) }) {
                                    Icon(
                                        Icons.Rounded.DeleteSweep,
                                        contentDescription = "Delete",
                                        tint = InkOnSurfaceV,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.size(16.dp))
            }
        }
    }
}

@Composable
private fun TokenUsageBottomSheetContent(
    stats: TokenUsageStats,
    chatTokens: Int,
    isUsingFree: Boolean,
    onAddApiKey: () -> Unit,
    onClose: () -> Unit
) {
    val animatedFraction by animateFloatAsState(
        targetValue = if (isUsingFree) stats.remainingFraction else 1f,
        animationSpec = tween(550),
        label = "ringProgress"
    )
    val ringColor = if (isUsingFree && stats.isLimitReached) StatusError else InkPrimary
    val resetCountdown = remember(stats.todayDateKey, stats.todayTokens) {
        TokenUsageStore.timeUntilMidnightLabel()
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "Token Usage",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = InkOnBg
                )
                Text(
                    text = if (isUsingFree) "Daily free limit · 100k tokens" else "Custom API active · Unlimited",
                    style = MaterialTheme.typography.labelSmall,
                    color = InkOnSurfaceV
                )
            }
            Text(
                text = "Done",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                color = InkOnSurfaceV,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onClose)
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }

        // Circular % Left Gauge
        Box(
            modifier = Modifier.size(132.dp),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val strokePx = 10.dp.toPx()
                drawArc(
                    color = InkBorderSoft,
                    startAngle = -90f,
                    sweepAngle = 360f,
                    useCenter = false,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round)
                )
                drawArc(
                    color = ringColor,
                    startAngle = -90f,
                    sweepAngle = 360f * animatedFraction,
                    useCenter = false,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round)
                )
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = if (isUsingFree) "${stats.remainingPercent}%" else "∞",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    color = if (isUsingFree && stats.isLimitReached) StatusError else InkOnBg
                )
                Text(
                    text = if (isUsingFree && stats.isLimitReached) "limit reached" else if (isUsingFree) "left today" else "unlimited",
                    style = MaterialTheme.typography.labelSmall,
                    color = InkOnSurfaceV
                )
            }
        }

        // 2x2 Minimal Monochrome Stat Grid
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                UsageStatCard(
                    label = "Used Today",
                    value = formatExact(stats.todayTokens),
                    sub = "${formatExact(chatTokens)} this chat",
                    modifier = Modifier.weight(1f)
                )
                UsageStatCard(
                    label = "Remaining",
                    value = if (isUsingFree) formatExact(stats.remainingTokens) else "Unlimited",
                    sub = if (isUsingFree) "of 100,000" else "Custom key",
                    highlightError = isUsingFree && stats.isLimitReached,
                    modifier = Modifier.weight(1f)
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                UsageStatCard(
                    label = "All Time",
                    value = formatExactLong(stats.allTimeTokens),
                    sub = "Total tokens",
                    modifier = Modifier.weight(1f)
                )
                UsageStatCard(
                    label = "Resets",
                    value = "12:00 AM",
                    sub = resetCountdown,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        if (isUsingFree && stats.isLimitReached) {
            Button(
                onClick = onAddApiKey,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = InkPrimary,
                    contentColor = InkOnPrimary
                )
            ) {
                Text(
                    text = "Limit reached · Add your own API key",
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
private fun UsageStatCard(
    label: String,
    value: String,
    sub: String,
    highlightError: Boolean = false,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xFF111111))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = InkOnSurfaceD
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            fontFamily = FontFamily.Monospace,
            color = if (highlightError) StatusError else InkOnBg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = sub,
            style = MaterialTheme.typography.labelSmall,
            color = InkOnSurfaceV,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun StatusPulseDot(isRunning: Boolean) {
    val infinite = rememberInfiniteTransition(label = "dotPulse")
    val pulse by infinite.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(750, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "dotAlpha"
    )
    Box(
        modifier = Modifier
            .size(6.dp)
            .alpha(if (isRunning) pulse else 1f)
            .clip(CircleShape)
            .background(if (isRunning) InkPrimary else InkOnSurfaceV)
    )
}

@Composable
private fun TokenUsageBadge(
    totalTokens: Int,
    isLimitReached: Boolean,
    isRunning: Boolean,
    onClick: () -> Unit
) {
    val bgColor by animateColorAsState(
        targetValue = when {
            isLimitReached -> StatusError.copy(alpha = 0.16f)
            isRunning -> Color(0xFF1B1B1B)
            else -> Color(0xFF121212)
        },
        animationSpec = tween(250),
        label = "tokBg"
    )
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(bgColor)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        if (isLimitReached) {
            Text(
                text = "Limit",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold
                ),
                color = StatusError
            )
        } else {
            Text(
                text = formatCompactTokens(totalTokens),
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Medium
                ),
                color = InkOnBg
            )
            Text(
                text = "tok",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace
                ),
                color = InkOnSurfaceD
            )
        }
    }
}

@Composable
private fun EmptyChatHint(
    modelLabel: String,
    isFreeLimitReached: Boolean,
    onOpenSettings: () -> Unit,
    onOpenWorkspace: () -> Unit,
    onQuickPrompt: (String) -> Unit
) {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { visible = true }

    val quickPrompts = remember {
        listOf(
            QuickPrompt(
                icon = Icons.Rounded.Code,
                title = "Hello world script",
                subtitle = "Create hello.sh and run it in workspace",
                prompt = "Create a file called hello.sh that prints 'Hello from sasuke!' and run it with shell."
            ),
            QuickPrompt(
                icon = Icons.Rounded.Bolt,
                title = "Inspect device runtimes",
                subtitle = "Check available interpreters & tools",
                prompt = "What runtimes are available on this device? Use list_interpreters and tell me what I can run."
            ),
            QuickPrompt(
                icon = Icons.Rounded.FolderOpen,
                title = "Workspace tree",
                subtitle = "Inspect existing project files",
                prompt = "Show me what's in the workspace. Use tree to display the layout."
            ),
            QuickPrompt(
                icon = Icons.Rounded.Add,
                title = "Build a web app",
                subtitle = "Generate HTML/CSS/JS countdown project",
                prompt = "Build a minimal static site: index.html, style.css, app.js. Make it a countdown timer to 2026-12-31. Save to workspace."
            )
        )
    }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(260)) + slideInVertically(initialOffsetY = { it / 18 }, animationSpec = tween(260))
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .background(InkBlack),
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp, bottom = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.sasuke_logo),
                        contentDescription = "sasukeX logo",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.size(56.dp)
                    )
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = "Agent sasuke",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = InkOnBg
                        )
                        Text(
                            text = if (isFreeLimitReached) "Limit reached · Add your own API key" else modelLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isFreeLimitReached) StatusError else InkOnSurfaceV,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Row(
                        modifier = Modifier.padding(top = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        QuickShortcutTile(
                            icon = Icons.Rounded.FolderOpen,
                            label = "Files",
                            onClick = onOpenWorkspace
                        )
                        QuickShortcutTile(
                            icon = Icons.Rounded.Settings,
                            label = if (isFreeLimitReached) "Add API Key" else "Settings",
                            onClick = onOpenSettings
                        )
                    }
                }
            }

            item {
                Spacer(Modifier.size(8.dp))
            }

            items(quickPrompts) { qp ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xFF0E0E0E))
                        .clickable { onQuickPrompt(qp.prompt) }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Icon(
                        qp.icon,
                        contentDescription = null,
                        tint = InkOnSurfaceV,
                        modifier = Modifier.size(20.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            qp.title,
                            style = MaterialTheme.typography.bodyMedium,
                            color = InkOnBg,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            qp.subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = InkOnSurfaceD,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(
                        Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = InkOnSurfaceD,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun QuickShortcutTile(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(Color(0xFF121212))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Icon(icon, contentDescription = null, tint = InkOnBg, modifier = Modifier.size(15.dp))
        Spacer(Modifier.size(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = InkOnBg,
            fontWeight = FontWeight.Medium
        )
    }
}

private fun formatCompactTokens(tokens: Int): String = when {
    tokens >= 1_000_000 -> "%.1fM".format(tokens / 1_000_000.0)
    tokens >= 1_000 -> "%.1fk".format(tokens / 1_000.0)
    else -> tokens.toString()
}

private fun formatExact(tokens: Int): String = String.format(Locale.US, "%,d", tokens)

private fun formatExactLong(tokens: Long): String = String.format(Locale.US, "%,d", tokens)

private data class QuickPrompt(
    val icon: ImageVector,
    val title: String,
    val subtitle: String,
    val prompt: String
)
