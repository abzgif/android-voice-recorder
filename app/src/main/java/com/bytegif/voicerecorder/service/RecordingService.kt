package com.bytegif.voicerecorder.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.bytegif.voicerecorder.MainActivity
import com.bytegif.voicerecorder.R
import com.bytegif.voicerecorder.audio.AacM4aWriter
import com.bytegif.voicerecorder.audio.AudioBoostProcessor
import com.bytegif.voicerecorder.audio.AudioFileWriter
import com.bytegif.voicerecorder.audio.WavFileWriter
import com.bytegif.voicerecorder.data.AppSettings
import com.bytegif.voicerecorder.data.AudioFormatOption
import com.bytegif.voicerecorder.data.RecordingRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.coroutineContext

data class RecordingState(
    val isRecording: Boolean = false,
    val isPaused: Boolean = false,
    val elapsedMillis: Long = 0L,
    val amplitude: Float = 0f,
    val boostFactor: Float = DEFAULT_BOOST_FACTOR,
    val currentFileName: String? = null,
    val lastSavedFileName: String? = null,
    val errorMessage: String? = null
) {
    companion object {
        const val DEFAULT_BOOST_FACTOR = 2.5f
    }
}

/**
 * Foreground service that records boosted audio (M4A or WAV) in the background
 * while displaying a persistent, user-visible notification as required by Android.
 */
class RecordingService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var recordingJob: Job? = null
    private val isPausedFlag = AtomicBoolean(false)
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> startRecording()
            ACTION_PAUSE -> pauseRecording()
            ACTION_RESUME -> resumeRecording()
            ACTION_STOP -> stopRecording()
        }
        return START_NOT_STICKY
    }

    private fun startRecording() {
        if (_state.value.isRecording) return

        val hasMicPermission = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        if (!hasMicPermission) {
            _state.update { it.copy(errorMessage = "Microphone permission is required.") }
            stopSelf()
            return
        }

        val format = AppSettings.getAudioFormat(this)
        val outputFile = RecordingRepository.createWorkingRecordingFile(this, format)
        isPausedFlag.set(false)

        val initialNotification = buildNotification(
            isPaused = false,
            elapsedMillis = 0L,
            boostFactor = currentBoostFactor
        )

        val foregroundType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        } else {
            0
        }

        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            initialNotification,
            foregroundType
        )

        acquireWakeLock()

        _state.update {
            it.copy(
                isRecording = true,
                isPaused = false,
                elapsedMillis = 0L,
                amplitude = 0f,
                currentFileName = outputFile.name,
                errorMessage = null
            )
        }

        recordingJob = serviceScope.launch {
            recordLoop(outputFile, format)
        }
    }

    private suspend fun recordLoop(outputFile: File, format: AudioFormatOption) {
        val minBufferBytes = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )

        if (minBufferBytes <= 0) {
            handleRecordingError("Audio hardware does not support 44.1 kHz mono recording.")
            return
        }

        val bufferBytes = maxOf(minBufferBytes * 2, 8192)
        val audioRecord = try {
            AudioRecord(
                MediaRecorder.AudioSource.MIC,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferBytes
            )
        } catch (e: SecurityException) {
            handleRecordingError("Microphone permission denied.")
            return
        }

        if (audioRecord.state != AudioRecord.STATE_INITIALIZED) {
            audioRecord.release()
            handleRecordingError("Failed to initialize microphone.")
            return
        }

        val agc = if (AutomaticGainControl.isAvailable()) {
            AutomaticGainControl.create(audioRecord.audioSessionId)?.apply { enabled = true }
        } else {
            null
        }

        val noiseSuppressor = if (NoiseSuppressor.isAvailable()) {
            NoiseSuppressor.create(audioRecord.audioSessionId)?.apply { enabled = true }
        } else {
            null
        }

        val sampleBuffer = ShortArray(bufferBytes / 2)
        var totalSamplesWritten = 0L
        var lastNotificationUpdateMs = 0L
        var writer: AudioFileWriter? = null

        try {
            writer = when (format) {
                AudioFormatOption.M4A -> AacM4aWriter(outputFile, SAMPLE_RATE, channels = 1)
                AudioFormatOption.WAV -> WavFileWriter(outputFile, SAMPLE_RATE, channels = 1, bitsPerSample = 16)
            }
            audioRecord.startRecording()

            while (coroutineContext.isActive) {
                val readCount = audioRecord.read(sampleBuffer, 0, sampleBuffer.size)
                if (readCount > 0) {
                    if (isPausedFlag.get()) {
                        _state.update { it.copy(amplitude = 0f) }
                    } else {
                        val boost = currentBoostFactor
                        val rms = AudioBoostProcessor.processInPlace(sampleBuffer, readCount, boost)
                        writer.writeSamples(sampleBuffer, readCount)

                        totalSamplesWritten += readCount
                        val elapsedMs = (totalSamplesWritten * 1000L) / SAMPLE_RATE

                        _state.update {
                            it.copy(
                                elapsedMillis = elapsedMs,
                                amplitude = rms,
                                boostFactor = boost
                            )
                        }

                        if (elapsedMs - lastNotificationUpdateMs >= 1000L) {
                            lastNotificationUpdateMs = elapsedMs
                            updateNotification(
                                isPaused = false,
                                elapsedMillis = elapsedMs,
                                boostFactor = boost
                            )
                        }
                    }
                }
            }
        } catch (e: Exception) {
            handleRecordingError("Recording stopped unexpectedly: ${e.localizedMessage ?: "unknown error"}")
        } finally {
            try {
                if (audioRecord.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    audioRecord.stop()
                }
            } catch (_: IllegalStateException) {
            }
            agc?.release()
            noiseSuppressor?.release()
            audioRecord.release()
            writer?.close()
            releaseWakeLock()

            val savedName = if (outputFile.exists() && outputFile.length() > WavFileWriter.HEADER_SIZE) {
                RecordingRepository.finalizeRecordingToPreferredFolder(this, outputFile, format)
            } else {
                outputFile.delete()
                null
            }

            _state.update {
                it.copy(
                    isRecording = false,
                    isPaused = false,
                    elapsedMillis = 0L,
                    amplitude = 0f,
                    currentFileName = null,
                    lastSavedFileName = savedName ?: it.lastSavedFileName
                )
            }
        }
    }

    private fun pauseRecording() {
        if (!_state.value.isRecording || isPausedFlag.get()) return
        isPausedFlag.set(true)
        _state.update { it.copy(isPaused = true, amplitude = 0f) }
        updateNotification(
            isPaused = true,
            elapsedMillis = _state.value.elapsedMillis,
            boostFactor = currentBoostFactor
        )
    }

    private fun resumeRecording() {
        if (!_state.value.isRecording || !isPausedFlag.get()) return
        isPausedFlag.set(false)
        _state.update { it.copy(isPaused = false) }
        updateNotification(
            isPaused = false,
            elapsedMillis = _state.value.elapsedMillis,
            boostFactor = currentBoostFactor
        )
    }

    private fun stopRecording() {
        recordingJob?.cancel()
        recordingJob = null
        releaseWakeLock()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun handleRecordingError(message: String) {
        _state.update {
            it.copy(
                isRecording = false,
                isPaused = false,
                elapsedMillis = 0L,
                amplitude = 0f,
                errorMessage = message
            )
        }
        releaseWakeLock()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun acquireWakeLock() {
        val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = powerManager.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "VoiceRecorder::RecordingWakeLock"
        ).apply {
            setReferenceCounted(false)
            acquire(MAX_WAKELOCK_DURATION_MS)
        }
    }

    private fun releaseWakeLock() {
        wakeLock?.let {
            if (it.isHeld) {
                it.release()
            }
        }
        wakeLock = null
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.notification_channel_desc)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setShowBadge(false)
        }
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(channel)
    }

    private fun updateNotification(isPaused: Boolean, elapsedMillis: Long, boostFactor: Float) {
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(NOTIFICATION_ID, buildNotification(isPaused, elapsedMillis, boostFactor))
    }

    private fun buildNotification(
        isPaused: Boolean,
        elapsedMillis: Long,
        boostFactor: Float
    ): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val toggleAction = if (isPaused) ACTION_RESUME else ACTION_PAUSE
        val toggleLabel = if (isPaused) "Resume" else "Pause"
        val togglePendingIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, RecordingService::class.java).apply { action = toggleAction },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopPendingIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, RecordingService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val statusTitle = if (isPaused) "Recording paused" else "Recording audio"
        val boostText = String.format(Locale.US, "%.1fx boost", boostFactor)
        val contentText = "${formatDuration(elapsedMillis)} • $boostText"

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_mic)
            .setContentTitle(statusTitle)
            .setContentText(contentText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(openAppIntent)
            .addAction(0, toggleLabel, togglePendingIntent)
            .addAction(0, "Stop", stopPendingIntent)
            .build()
    }

    override fun onDestroy() {
        recordingJob?.cancel()
        releaseWakeLock()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val SAMPLE_RATE = 44100
        private const val CHANNEL_ID = "voice_recording_channel"
        private const val NOTIFICATION_ID = 1001
        private const val MAX_WAKELOCK_DURATION_MS = 4 * 60 * 60 * 1000L

        const val ACTION_START = "com.bytegif.voicerecorder.action.START"
        const val ACTION_PAUSE = "com.bytegif.voicerecorder.action.PAUSE"
        const val ACTION_RESUME = "com.bytegif.voicerecorder.action.RESUME"
        const val ACTION_STOP = "com.bytegif.voicerecorder.action.STOP"

        @Volatile
        private var currentBoostFactor: Float = RecordingState.DEFAULT_BOOST_FACTOR

        private val _state = MutableStateFlow(RecordingState())
        val state: StateFlow<RecordingState> = _state.asStateFlow()

        fun setBoostFactor(factor: Float) {
            val clamped = factor.coerceIn(1.0f, 4.0f)
            currentBoostFactor = clamped
            _state.update { it.copy(boostFactor = clamped) }
        }

        fun clearError() {
            _state.update { it.copy(errorMessage = null) }
        }

        fun start(context: Context) {
            val intent = Intent(context, RecordingService::class.java).apply {
                action = ACTION_START
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun pause(context: Context) {
            val intent = Intent(context, RecordingService::class.java).apply {
                action = ACTION_PAUSE
            }
            context.startService(intent)
        }

        fun resume(context: Context) {
            val intent = Intent(context, RecordingService::class.java).apply {
                action = ACTION_RESUME
            }
            context.startService(intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, RecordingService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }

        fun formatDuration(millis: Long): String {
            val totalSeconds = millis / 1000
            val hours = totalSeconds / 3600
            val minutes = (totalSeconds % 3600) / 60
            val seconds = totalSeconds % 60
            return if (hours > 0) {
                String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
            } else {
                String.format(Locale.US, "%02d:%02d", minutes, seconds)
            }
        }
    }
}
