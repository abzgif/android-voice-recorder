<div align="center">
  <img src="logo.webp" width="96" alt="Voice Recorder Logo" />
  <h1>Voice Recorder</h1>
  <p>A clean, lightweight Android voice recorder built with Kotlin and Jetpack Compose (Material 3), featuring background recording, real-time volume boost, multiple audio formats, and a docked mini player.</p>
</div>

## Screenshots

<p align="center">
  <img src="screenshots/voice-recorder-screenshot-1.webp" width="250" alt="Voice Recorder Screenshot 1" />
  &nbsp;&nbsp;
  <img src="screenshots/voice-recorder-screenshot-2.webp" width="250" alt="Voice Recorder Screenshot 2" />
  &nbsp;&nbsp;
  <img src="screenshots/voice-recorder-screenshot-3.webp" width="250" alt="Voice Recorder Screenshot 3" />
</p>

## Features

- **Background Recording (`ForegroundService`)** — Uses Android's `microphone` foreground service with a persistent, visible notification (live elapsed timer, boost level, Pause/Resume, and Stop controls) plus a `PARTIAL_WAKE_LOCK` so recording continues smoothly when the screen turns off.
- **Real-Time Volume Boost (`1.0x` – `4.0x` / up to `+12 dB`)** — Defaults to `2.5x` (`+8.0 dB`) and can be adjusted live before or during recording. Combines hardware `AutomaticGainControl` and `NoiseSuppressor` (when supported) with a 16-bit PCM software gain stage and `tanh` soft-clipping limiter to keep voices loud without harsh distortion.
- **Multiple Audio Formats** — Choose between:
  - **M4A (AAC 128 kbps)** — Real-time `MediaCodec` + `MediaMuxer` encoding (~1 MB/min).
  - **WAV (Uncompressed 16-bit PCM, 44.1 kHz)** — Lossless audio (~5.3 MB/min).
- **Docked Mini Player** — Expressive pill seekbar with tap/drag scrubbing, live animated waveform visualizer, playback speed toggle (`0.75x`, `1.0x`, `1.25x`, `1.5x`, `2.0x`), 5-second rewind, and Play/Pause controls.
- **File Management** — Date and time (`am/pm`) metadata on every recording, 3-dot menu (**Rename**, **Share**, **Select**, **Delete**), plus tap-and-hold multi-select and **Select All** for batch sharing or deletion.
- **Custom Save Folder** — Pick any folder on your device via Android's Storage Access Framework (`OpenDocumentTree`), or reset to the default app recordings directory.
- **Theme-Aware UI & Splash Screen** — Material 3 dynamic color support with dark and light launch screens.

## Tech Stack

- **Language:** Kotlin 2.0
- **UI:** Jetpack Compose + Material 3
- **Audio Pipeline:** `AudioRecord`, `AutomaticGainControl`, `NoiseSuppressor`, custom PCM soft-limiter (`AudioBoostProcessor`), `MediaCodec` + `MediaMuxer` (M4A), and RIFF WAV writer
- **Storage:** Scoped Storage + `DocumentFile` (SAF) + `FileProvider`
- **Package:** `com.bytegif.voicerecorder`
- **Min SDK:** 26 (Android 8.0) • **Target / Compile SDK:** 35 (Android 15)

## Building from Source

1. Open the project in **Android Studio** (Ladybug or newer).
2. Sync Gradle and run the `app` configuration on an Android 8.0+ device or emulator.
3. Grant **Microphone** (and **Notifications** on Android 13+) permissions when prompted.
