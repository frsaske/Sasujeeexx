package com.termuxagent.ui.chat.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp

private val BarBg = Color(0xFF0B0D10)
private val InputBg = Color(0xFF13171F)
private val BorderIdle = Color(0xFF232833)
private val BorderActive = Color(0xFF60A5FA)

@Composable
fun ComposerBar(
    isRunning: Boolean,
    onSend: (String) -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier
) {
    var text by remember { mutableStateOf("") }
    val canSend = text.isNotBlank() && !isRunning

    val infinite = rememberInfiniteTransition(label = "composerPulse")
    val borderAlpha by infinite.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.9f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "borderAlpha"
    )
    val borderColor by animateColorAsState(
        targetValue = if (isRunning) BorderActive.copy(alpha = borderAlpha) else BorderIdle,
        animationSpec = tween(250),
        label = "borderColor"
    )

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .imePadding(),
        color = BarBg,
        tonalElevation = 0.dp
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            HorizontalDivider(thickness = 1.dp, color = Color(0xFF1A1E26))
            Row(
                verticalAlignment = Alignment.Bottom,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                TextField(
                    value = text,
                    onValueChange = { text = it },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 46.dp, max = 150.dp)
                        .border(1.dp, borderColor, RoundedCornerShape(22.dp)),
                    placeholder = {
                        Text(
                            if (isRunning) "sasuke is working…" else "Message sasuke…",
                            color = Color(0xFF6B7280)
                        )
                    },
                    shape = RoundedCornerShape(22.dp),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = InputBg,
                        unfocusedContainerColor = InputBg,
                        disabledContainerColor = InputBg,
                        focusedTextColor = Color(0xFFF3F4F6),
                        unfocusedTextColor = Color(0xFFF3F4F6),
                        cursorColor = BorderActive,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                        disabledIndicatorColor = Color.Transparent
                    ),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Default),
                    keyboardActions = KeyboardActions(onAny = {
                        if (!isRunning && text.isNotBlank()) {
                            onSend(text)
                            text = ""
                        }
                    }),
                    maxLines = 5
                )

                ActionButton(
                    isRunning = isRunning,
                    canSend = canSend,
                    onSendClick = {
                        if (text.isNotBlank()) {
                            onSend(text)
                            text = ""
                        }
                    },
                    onStopClick = onStop
                )
            }
        }
    }
}

@Composable
private fun ActionButton(
    isRunning: Boolean,
    canSend: Boolean,
    onSendClick: () -> Unit,
    onStopClick: () -> Unit
) {
    val btnScale by animateFloatAsState(
        targetValue = if (canSend || isRunning) 1f else 0.94f,
        animationSpec = tween(180),
        label = "btnScale"
    )
    val sendBg by animateColorAsState(
        targetValue = if (canSend) Color(0xFFF3F4F6) else Color(0xFF181C24),
        animationSpec = tween(180),
        label = "sendBg"
    )

    Box(
        modifier = Modifier
            .size(46.dp)
            .scale(btnScale),
        contentAlignment = Alignment.Center
    ) {
        AnimatedContent(
            targetState = isRunning,
            transitionSpec = {
                (fadeIn(tween(180)) + scaleIn(initialScale = 0.85f, animationSpec = tween(180))) togetherWith
                    (fadeOut(tween(150)) + scaleOut(targetScale = 0.85f, animationSpec = tween(150)))
            },
            label = "actionMorph"
        ) { running ->
            if (running) {
                WorkingProgressStopButton(onClick = onStopClick)
            } else {
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .clip(CircleShape)
                        .background(sendBg)
                        .border(
                            1.dp,
                            if (canSend) Color.Transparent else BorderIdle,
                            CircleShape
                        )
                        .clickable(enabled = canSend, onClick = onSendClick),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ArrowUpward,
                        contentDescription = "Send",
                        tint = if (canSend) Color(0xFF0B0D10) else Color(0xFF5B6473),
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun WorkingProgressStopButton(onClick: () -> Unit) {
    val infinite = rememberInfiniteTransition(label = "workSpinner")
    val angle by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1050, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "spinAngle"
    )
    val sweep by infinite.animateFloat(
        initialValue = 70f,
        targetValue = 230f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "sweepAngle"
    )

    Box(
        modifier = Modifier
            .size(46.dp)
            .clip(CircleShape)
            .background(Color(0xFF141820))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize().padding(3.dp)) {
            val strokePx = 2.6.dp.toPx()
            // Subtle track
            drawArc(
                color = Color(0xFF232A38),
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                style = Stroke(width = strokePx)
            )
            // Rotating active processing arc
            drawArc(
                color = Color(0xFF60A5FA),
                startAngle = angle,
                sweepAngle = sweep,
                useCenter = false,
                style = Stroke(width = strokePx, cap = StrokeCap.Round)
            )
        }
        Icon(
            imageVector = Icons.Rounded.Stop,
            contentDescription = "Stop",
            tint = Color(0xFFF87171),
            modifier = Modifier.size(16.dp)
        )
    }
}
