package com.bytegif.voicerecorder.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bytegif.voicerecorder.data.RecordingItem
import com.bytegif.voicerecorder.data.RecordingRepository
import com.bytegif.voicerecorder.service.RecordingService
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.log10

private val PLAYBACK_SPEEDS = listOf(1.0f, 1.25f, 1.5f, 2.0f, 0.75f)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VoiceRecorderScreen() {
    val context = LocalContext.current
    val state by RecordingService.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    var showSettings by remember { mutableStateOf(false) }
    var recordings by remember { mutableStateOf(RecordingRepository.listRecordings(context)) }

    // MiniPlayer state
    var activeItem by remember { mutableStateOf<RecordingItem?>(null) }
    var isPlaying by remember { mutableStateOf(false) }
    var currentPositionMs by remember { mutableLongStateOf(0L) }
    var totalDurationMs by remember { mutableLongStateOf(0L) }
    var playbackSpeed by remember { mutableFloatStateOf(1.0f) }
    var mediaPlayer by remember { mutableStateOf<MediaPlayer?>(null) }

    // Selection & dialog state
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    val isSelectionMode = selectedIds.isNotEmpty()
    var renameTarget by remember { mutableStateOf<RecordingItem?>(null) }
    var deleteConfirmItems by remember { mutableStateOf<List<RecordingItem>>(emptyList()) }

    fun refreshRecordings() {
        recordings = RecordingRepository.listRecordings(context)
        val validIds = recordings.map { it.id }.toSet()
        selectedIds = selectedIds.intersect(validIds)
    }

    fun applySpeed(player: MediaPlayer, speed: Float) {
        try {
            player.playbackParams = player.playbackParams.setSpeed(speed)
        } catch (_: Exception) {
        }
    }

    fun closePlayer() {
        mediaPlayer?.let { player ->
            try {
                if (player.isPlaying) player.stop()
            } catch (_: IllegalStateException) {
            }
            player.release()
        }
        mediaPlayer = null
        activeItem = null
        isPlaying = false
        currentPositionMs = 0L
        totalDurationMs = 0L
    }

    fun startItem(item: RecordingItem) {
        closePlayer()
        try {
            val player = MediaPlayer().apply {
                setDataSource(context, item.uri)
                setOnCompletionListener {
                    isPlaying = false
                    currentPositionMs = 0L
                }
                prepare()
                totalDurationMs = duration.toLong().coerceAtLeast(item.durationMillis)
                applySpeed(this, playbackSpeed)
                start()
            }
            mediaPlayer = player
            activeItem = item
            isPlaying = true
            currentPositionMs = 0L
        } catch (_: Exception) {
            Toast.makeText(context, "Unable to play recording", Toast.LENGTH_SHORT).show()
            closePlayer()
        }
    }

    fun togglePlayPauseForCurrent() {
        val player = mediaPlayer ?: return
        try {
            if (player.isPlaying) {
                player.pause()
                isPlaying = false
            } else {
                applySpeed(player, playbackSpeed)
                player.start()
                isPlaying = true
            }
        } catch (_: IllegalStateException) {
            activeItem?.let { startItem(it) }
        }
    }

    fun onRowPlayClick(item: RecordingItem) {
        if (activeItem?.id == item.id) {
            togglePlayPauseForCurrent()
        } else {
            startItem(item)
        }
    }

    fun toggleSelection(item: RecordingItem) {
        selectedIds = if (item.id in selectedIds) {
            selectedIds - item.id
        } else {
            selectedIds + item.id
        }
    }

    fun toggleSelectAll() {
        selectedIds = if (selectedIds.size == recordings.size && recordings.isNotEmpty()) {
            emptySet()
        } else {
            recordings.map { it.id }.toSet()
        }
    }

    fun seekTo(targetMs: Long) {
        val player = mediaPlayer ?: return
        val clamped = targetMs.coerceIn(0L, totalDurationMs.coerceAtLeast(0L))
        try {
            player.seekTo(clamped.toInt())
            currentPositionMs = clamped
        } catch (_: IllegalStateException) {
        }
    }

    fun replay5Seconds() {
        seekTo((currentPositionMs - 5000L).coerceAtLeast(0L))
    }

    fun cyclePlaybackSpeed() {
        val currentIndex = PLAYBACK_SPEEDS.indexOf(playbackSpeed)
        val nextSpeed = PLAYBACK_SPEEDS[(currentIndex + 1) % PLAYBACK_SPEEDS.size]
        playbackSpeed = nextSpeed
        mediaPlayer?.let { player ->
            if (isPlaying) {
                applySpeed(player, nextSpeed)
            }
        }
    }

    if (showSettings) {
        SettingsScreen(
            onBack = {
                showSettings = false
                refreshRecordings()
            },
            onSaveFolderChanged = {
                closePlayer()
                selectedIds = emptySet()
                refreshRecordings()
            }
        )
        return
    }

    BackHandler(enabled = isSelectionMode) {
        selectedIds = emptySet()
    }

    LaunchedEffect(activeItem, isPlaying) {
        while (activeItem != null && isPlaying) {
            val player = mediaPlayer
            if (player != null) {
                try {
                    currentPositionMs = player.currentPosition.toLong()
                } catch (_: IllegalStateException) {
                    break
                }
            }
            delay(100L)
        }
    }

    DisposableEffect(Unit) {
        onDispose { closePlayer() }
    }

    LaunchedEffect(state.isRecording, state.lastSavedFileName) {
        if (!state.isRecording) {
            refreshRecordings()
        }
    }

    LaunchedEffect(state.errorMessage) {
        state.errorMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            RecordingService.clearError()
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val micGranted = results[Manifest.permission.RECORD_AUDIO] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

        if (micGranted) {
            closePlayer()
            RecordingService.start(context)
        } else {
            Toast.makeText(context, "Microphone permission is required to record", Toast.LENGTH_LONG).show()
        }
    }

    fun requestPermissionsAndRecord() {
        val needed = buildList {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                add(Manifest.permission.RECORD_AUDIO)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        if (needed.isEmpty()) {
            closePlayer()
            RecordingService.start(context)
        } else {
            permissionLauncher.launch(needed.toTypedArray())
        }
    }

    Scaffold(
        topBar = {
            if (isSelectionMode) {
                TopAppBar(
                    navigationIcon = {
                        IconButton(onClick = { selectedIds = emptySet() }) {
                            Icon(Icons.Default.Close, contentDescription = "Exit selection")
                        }
                    },
                    title = {
                        Text(
                            text = "${selectedIds.size} selected",
                            fontWeight = FontWeight.SemiBold
                        )
                    },
                    actions = {
                        IconButton(onClick = { toggleSelectAll() }) {
                            Icon(Icons.Default.SelectAll, contentDescription = "Select all")
                        }
                        IconButton(
                            onClick = {
                                val chosen = recordings.filter { it.id in selectedIds }
                                if (chosen.isNotEmpty()) {
                                    shareRecordings(context, chosen)
                                }
                            }
                        ) {
                            Icon(Icons.Default.Share, contentDescription = "Share selected")
                        }
                        IconButton(
                            onClick = {
                                deleteConfirmItems = recordings.filter { it.id in selectedIds }
                            }
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete selected")
                        }
                    }
                )
            } else {
                TopAppBar(
                    title = { Text("Voice Recorder", fontWeight = FontWeight.SemiBold) },
                    actions = {
                        IconButton(onClick = { showSettings = true }) {
                            Icon(Icons.Default.Settings, contentDescription = "Settings")
                        }
                    }
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            AnimatedVisibility(
                visible = activeItem != null && !isSelectionMode,
                enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
                exit = slideOutVertically(targetOffsetY = { it }) + fadeOut()
            ) {
                activeItem?.let { item ->
                    MiniPlayer(
                        item = item,
                        isPlaying = isPlaying,
                        currentPositionMs = currentPositionMs,
                        totalDurationMs = totalDurationMs,
                        playbackSpeed = playbackSpeed,
                        onPlayPause = { togglePlayPauseForCurrent() },
                        onSeekTo = { seekTo(it) },
                        onReplay5s = { replay5Seconds() },
                        onCycleSpeed = { cyclePlaybackSpeed() },
                        onClose = { closePlayer() }
                    )
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            RecorderControlCard(
                isRecording = state.isRecording,
                isPaused = state.isPaused,
                elapsedMillis = state.elapsedMillis,
                amplitude = state.amplitude,
                boostFactor = state.boostFactor,
                onBoostChange = { RecordingService.setBoostFactor(it) },
                onStart = { requestPermissionsAndRecord() },
                onPause = { RecordingService.pause(context) },
                onResume = { RecordingService.resume(context) },
                onStop = { RecordingService.stop(context) }
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Recordings (${recordings.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                if (recordings.isNotEmpty() && !isSelectionMode) {
                    TextButton(onClick = { selectedIds = recordings.map { it.id }.toSet() }) {
                        Text("Select all")
                    }
                }
            }

            if (recordings.isEmpty()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    tonalElevation = 1.dp
                ) {
                    Text(
                        text = "No recordings yet. Tap the microphone button to start recording.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(20.dp)
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 16.dp)
                ) {
                    items(recordings, key = { it.id }) { item ->
                        val isCurrent = activeItem?.id == item.id
                        val isSelected = item.id in selectedIds
                        RecordingRow(
                            item = item,
                            isCurrent = isCurrent,
                            isPlaying = isCurrent && isPlaying,
                            isSelectionMode = isSelectionMode,
                            isSelected = isSelected,
                            onClick = {
                                if (isSelectionMode) {
                                    toggleSelection(item)
                                } else {
                                    onRowPlayClick(item)
                                }
                            },
                            onLongClick = { toggleSelection(item) },
                            onRename = { renameTarget = item },
                            onShare = { shareRecordings(context, listOf(item)) },
                            onDelete = { deleteConfirmItems = listOf(item) },
                            onSelect = { toggleSelection(item) }
                        )
                    }
                }
            }
        }
    }

    // Rename Dialog
    renameTarget?.let { target ->
        RenameRecordingDialog(
            initialName = target.displayName,
            onDismiss = { renameTarget = null },
            onConfirm = { newName ->
                val renamed = RecordingRepository.renameRecording(context, target, newName)
                if (renamed != null) {
                    if (activeItem?.id == target.id) {
                        activeItem = renamed
                    }
                    refreshRecordings()
                    renameTarget = null
                } else {
                    Toast.makeText(context, "Could not rename file (name may already exist)", Toast.LENGTH_SHORT).show()
                }
            }
        )
    }

    // Delete Confirmation Dialog
    if (deleteConfirmItems.isNotEmpty()) {
        val count = deleteConfirmItems.size
        AlertDialog(
            onDismissRequest = { deleteConfirmItems = emptyList() },
            title = {
                Text(if (count == 1) "Delete recording?" else "Delete $count recordings?")
            },
            text = {
                Text(
                    if (count == 1) {
                        "\"${deleteConfirmItems.first().displayName}\" will be permanently deleted."
                    } else {
                        "The $count selected recordings will be permanently deleted."
                    }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val idsToDelete = deleteConfirmItems.map { it.id }.toSet()
                        if (activeItem?.id in idsToDelete) {
                            closePlayer()
                        }
                        deleteConfirmItems.forEach { RecordingRepository.deleteRecording(context, it) }
                        selectedIds = selectedIds - idsToDelete
                        deleteConfirmItems = emptyList()
                        refreshRecordings()
                    }
                ) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteConfirmItems = emptyList() }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun RenameRecordingDialog(
    initialName: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var text by remember(initialName) { mutableStateOf(initialName) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rename recording") },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                label = { Text("File name") },
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(
                enabled = text.isNotBlank(),
                onClick = { onConfirm(text) }
            ) {
                Text("Rename")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
private fun RecorderControlCard(
    isRecording: Boolean,
    isPaused: Boolean,
    elapsedMillis: Long,
    amplitude: Float,
    boostFactor: Float,
    onBoostChange: (Float) -> Unit,
    onStart: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onStop: () -> Unit
) {
    val animatedLevel by animateFloatAsState(
        targetValue = if (isRecording && !isPaused) amplitude.coerceIn(0f, 1f) else 0f,
        label = "audioLevel"
    )
    val boostDb = 20.0 * log10(boostFactor.toDouble())
    val statusText = when {
        isRecording && isPaused -> "Paused"
        isRecording -> "Recording in background"
        else -> "Ready to record"
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = statusText,
                style = MaterialTheme.typography.labelLarge,
                color = if (isRecording && !isPaused) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = RecordingService.formatDuration(elapsedMillis),
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Bold
            )

            Spacer(modifier = Modifier.height(14.dp))

            LinearProgressIndicator(
                progress = { animatedLevel },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(4.dp))
            )

            Spacer(modifier = Modifier.height(18.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                        contentDescription = "Volume boost",
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Volume Boost",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                }
                Text(
                    text = String.format(Locale.US, "%.1fx (+%.1f dB)", boostFactor, boostDb),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            Slider(
                value = boostFactor,
                onValueChange = onBoostChange,
                valueRange = 1.0f..4.0f,
                steps = 5,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(20.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (!isRecording) {
                    FilledIconButton(
                        onClick = onStart,
                        modifier = Modifier.size(68.dp),
                        shape = CircleShape,
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Default.Mic,
                            contentDescription = "Start recording",
                            modifier = Modifier.size(32.dp)
                        )
                    }
                } else {
                    FilledTonalIconButton(
                        onClick = { if (isPaused) onResume() else onPause() },
                        modifier = Modifier.size(56.dp),
                        shape = CircleShape
                    ) {
                        Icon(
                            imageVector = if (isPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                            contentDescription = if (isPaused) "Resume recording" else "Pause recording",
                            modifier = Modifier.size(28.dp)
                        )
                    }

                    FilledIconButton(
                        onClick = onStop,
                        modifier = Modifier.size(68.dp),
                        shape = CircleShape,
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Default.Stop,
                            contentDescription = "Stop recording",
                            modifier = Modifier.size(32.dp)
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RecordingRow(
    item: RecordingItem,
    isCurrent: Boolean,
    isPlaying: Boolean,
    isSelectionMode: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onRename: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
    onSelect: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }

    val dateTimeText = remember(item.lastModifiedMillis) {
        SimpleDateFormat("MMM dd, yyyy • hh:mm a", Locale.US)
            .format(Date(item.lastModifiedMillis))
            .replace("AM", "am")
            .replace("PM", "pm")
    }

    val containerColor = when {
        isSelected -> MaterialTheme.colorScheme.primaryContainer
        isCurrent -> MaterialTheme.colorScheme.secondaryContainer
        else -> MaterialTheme.colorScheme.surfaceContainerHigh
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            ),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isSelectionMode) {
                IconButton(onClick = onClick) {
                    Icon(
                        imageVector = if (isSelected) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                        contentDescription = if (isSelected) "Selected" else "Not selected",
                        tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                FilledTonalIconButton(onClick = onClick) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = if (isPlaying) "Pause recording" else "Play recording"
                    )
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.displayName,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "$dateTimeText • ${RecordingService.formatDuration(item.durationMillis)} • ${formatFileSize(item.sizeBytes)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (!isSelectionMode) {
                Box {
                    IconButton(onClick = { menuExpanded = true }) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = "More options"
                        )
                    }

                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("Rename") },
                            leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onRename()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Share") },
                            leadingIcon = { Icon(Icons.Default.Share, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onShare()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Select") },
                            leadingIcon = { Icon(Icons.Default.CheckCircle, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onSelect()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                            leadingIcon = {
                                Icon(
                                    Icons.Default.Delete,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                onDelete()
                            }
                        )
                    }
                }
            }
        }
    }
}

private fun shareRecordings(context: Context, items: List<RecordingItem>) {
    if (items.isEmpty()) return

    val intent = if (items.size == 1) {
        val single = items.first()
        Intent(Intent.ACTION_SEND).apply {
            type = single.mimeType
            putExtra(Intent.EXTRA_STREAM, single.uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    } else {
        val uris = ArrayList<Uri>(items.map { it.uri })
        Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "audio/*"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    val title = if (items.size == 1) "Share recording" else "Share ${items.size} recordings"
    context.startActivity(Intent.createChooser(intent, title))
}

private fun formatFileSize(bytes: Long): String {
    return when {
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
        else -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
    }
}
