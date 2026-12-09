package com.bytegif.voicerecorder.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay5
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bytegif.voicerecorder.data.RecordingItem
import com.bytegif.voicerecorder.service.RecordingService
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.sin

@Composable
fun MiniPlayer(
    item: RecordingItem,
    isPlaying: Boolean,
    currentPositionMs: Long,
    totalDurationMs: Long,
    playbackSpeed: Float,
    onPlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onReplay5s: () -> Unit,
    onCycleSpeed: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val safeDuration = totalDurationMs.coerceAtLeast(1L)
    val serverProgress = (currentPositionMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)

    var isDragging by remember(item.id) { mutableStateOf(false) }
    var dragProgress by remember(item.id) { mutableFloatStateOf(serverProgress) }

    val displayProgress = if (isDragging) dragProgress else serverProgress
    val displayPositionMs = if (isDragging) (dragProgress * safeDuration).toLong() else currentPositionMs

    val subtitle = remember(item.lastModifiedMillis, item.sizeBytes) {
        val dateText = SimpleDateFormat("MMM dd, yyyy • hh:mm a", Locale.US)
            .format(Date(item.lastModifiedMillis))
        "Voice Recording • $dateText"
    }

    val speedLabel = remember(playbackSpeed) {
        if (playbackSpeed % 1f == 0f) {
            String.format(Locale.US, "%.1fx", playbackSpeed)
        } else {
            String.format(Locale.US, "%.2fx", playbackSpeed).trimEnd('0')
        }
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        tonalElevation = 6.dp,
        shadowElevation = 12.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 16.dp)
        ) {
            // Header row: title + subtitle + close button
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                IconButton(onClick = onClose) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close player",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Expressive pill seekbar
            ExpressiveSeekBar(
                progress = displayProgress,
                onProgressChange = { fraction ->
                    isDragging = true
                    dragProgress = fraction
                },
                onProgressChangeFinished = { fraction ->
                    isDragging = false
                    onSeekTo((fraction * safeDuration).toLong())
                },
                activeColor = MaterialTheme.colorScheme.onSurface,
                inactiveColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.20f),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(28.dp)
            )

            // Time labels
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = RecordingService.formatDuration(displayPositionMs),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = RecordingService.formatDuration(totalDurationMs),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Controls row: speed pill | waveform | replay 5s + play/pause
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Surface(
                    onClick = onCycleSpeed,
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f)
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = speedLabel,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                MiniPlayerWaveform(
                    isPlaying = isPlaying,
                    barColor = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .weight(1f)
                        .height(34.dp)
                        .padding(horizontal = 16.dp)
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    IconButton(onClick = onReplay5s) {
                        Icon(
                            imageVector = Icons.Default.Replay5,
                            contentDescription = "Replay 5 seconds",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(26.dp)
                        )
                    }

                    FilledIconButton(
                        onClick = onPlayPause,
                        modifier = Modifier.size(52.dp),
                        shape = CircleShape,
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.onSurface,
                            contentColor = MaterialTheme.colorScheme.surface
                        )
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = if (isPlaying) "Pause" else "Play",
                            modifier = Modifier.size(28.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ExpressiveSeekBar(
    progress: Float,
    onProgressChange: (Float) -> Unit,
    onProgressChangeFinished: (Float) -> Unit,
    activeColor: Color,
    inactiveColor: Color,
    modifier: Modifier = Modifier
) {
    var latestFraction by remember { mutableFloatStateOf(progress) }

    Canvas(
        modifier = modifier
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val fraction = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                    latestFraction = fraction
                    onProgressChangeFinished(fraction)
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        val fraction = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        latestFraction = fraction
                        onProgressChange(fraction)
                    },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        val fraction = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        latestFraction = fraction
                        onProgressChange(fraction)
                    },
                    onDragEnd = {
                        onProgressChangeFinished(latestFraction)
                    },
                    onDragCancel = {
                        onProgressChangeFinished(latestFraction)
                    }
                )
            }
    ) {
        val trackHeight = 14.dp.toPx()
        val thumbWidth = 4.dp.toPx()
        val thumbHeight = 26.dp.toPx()
        val gap = 6.dp.toPx()
        val centerY = size.height / 2f
        val trackTop = centerY - trackHeight / 2f
        val cornerRadius = CornerRadius(trackHeight / 2f, trackHeight / 2f)

        val thumbX = (progress.coerceIn(0f, 1f) * size.width)
            .coerceIn(thumbWidth / 2f, size.width - thumbWidth / 2f)

        // Active track (left of thumb)
        val activeEnd = (thumbX - thumbWidth / 2f - gap).coerceAtLeast(0f)
        if (activeEnd > 2f) {
            drawRoundRect(
                color = activeColor,
                topLeft = Offset(0f, trackTop),
                size = Size(activeEnd, trackHeight),
                cornerRadius = cornerRadius
            )
        }

        // Inactive track (right of thumb)
        val inactiveStart = (thumbX + thumbWidth / 2f + gap).coerceAtMost(size.width)
        val inactiveWidth = (size.width - inactiveStart).coerceAtLeast(0f)
        if (inactiveWidth > 2f) {
            drawRoundRect(
                color = inactiveColor,
                topLeft = Offset(inactiveStart, trackTop),
                size = Size(inactiveWidth, trackHeight),
                cornerRadius = cornerRadius
            )

            // Subtle end dot inside inactive track
            drawCircle(
                color = activeColor.copy(alpha = 0.65f),
                radius = 2.dp.toPx(),
                center = Offset(size.width - trackHeight / 2f, centerY)
            )
        }

        // Vertical pill thumb
        drawRoundRect(
            color = activeColor,
            topLeft = Offset(thumbX - thumbWidth / 2f, centerY - thumbHeight / 2f),
            size = Size(thumbWidth, thumbHeight),
            cornerRadius = CornerRadius(thumbWidth / 2f, thumbWidth / 2f)
        )
    }
}

@Composable
private fun MiniPlayerWaveform(
    isPlaying: Boolean,
    barColor: Color,
    modifier: Modifier = Modifier
) {
    val baseProfile = remember {
        floatArrayOf(
            0.22f, 0.36f, 0.55f, 0.78f, 0.96f, 0.84f, 0.60f, 0.34f, 0.24f,
            0.40f, 0.68f, 0.92f, 0.98f, 0.82f, 0.62f, 0.42f, 0.26f
        )
    }

    val infiniteTransition = rememberInfiniteTransition(label = "miniPlayerWave")
    val phase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "wavePhase"
    )

    Canvas(modifier = modifier) {
        val barCount = baseProfile.size
        val barWidth = 3.dp.toPx()
        val spacing = 4.dp.toPx()
        val totalWidth = barCount * barWidth + (barCount - 1) * spacing
        val startX = ((size.width - totalWidth) / 2f).coerceAtLeast(0f)
        val centerY = size.height / 2f

        for (i in 0 until barCount) {
            val base = baseProfile[i]
            val factor = if (isPlaying) {
                val wave = 0.65f + 0.35f * sin(phase + i * 0.65f)
                (base * wave).coerceIn(0.18f, 1.0f)
            } else {
                (base * 0.45f).coerceIn(0.16f, 0.55f)
            }

            val barHeight = (size.height * factor).coerceAtLeast(barWidth)
            val x = startX + i * (barWidth + spacing)
            drawRoundRect(
                color = if (isPlaying) barColor else barColor.copy(alpha = 0.55f),
                topLeft = Offset(x, centerY - barHeight / 2f),
                size = Size(barWidth, barHeight),
                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
            )
        }
    }
}
