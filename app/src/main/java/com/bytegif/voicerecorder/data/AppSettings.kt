package com.bytegif.voicerecorder.data

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile

enum class AudioFormatOption(
    val id: String,
    val label: String,
    val extension: String,
    val mimeType: String,
    val description: String
) {
    M4A(
        id = "m4a",
        label = "M4A (AAC 128 kbps)",
        extension = "m4a",
        mimeType = "audio/mp4",
        description = "Small file size (~1 MB/min), high voice clarity"
    ),
    WAV(
        id = "wav",
        label = "WAV (Uncompressed PCM)",
        extension = "wav",
        mimeType = "audio/wav",
        description = "Lossless 44.1 kHz studio quality (~5.3 MB/min)"
    );

    companion object {
        fun fromId(id: String?): AudioFormatOption {
            return entries.firstOrNull { it.id == id } ?: M4A
        }
    }
}

object AppSettings {
    private const val PREFS_NAME = "voice_recorder_prefs"
    private const val KEY_AUDIO_FORMAT = "audio_format"
    private const val KEY_SAVE_TREE_URI = "save_tree_uri"

    const val GITHUB_OWNER = "abzgif"
    const val GITHUB_REPO = "android-voice-recorder"
    const val GITHUB_REPO_URL = "https://github.com/$GITHUB_OWNER/$GITHUB_REPO"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getAudioFormat(context: Context): AudioFormatOption {
        return AudioFormatOption.fromId(prefs(context).getString(KEY_AUDIO_FORMAT, AudioFormatOption.M4A.id))
    }

    fun setAudioFormat(context: Context, format: AudioFormatOption) {
        prefs(context).edit().putString(KEY_AUDIO_FORMAT, format.id).apply()
    }

    fun getSaveFolderUri(context: Context): Uri? {
        val raw = prefs(context).getString(KEY_SAVE_TREE_URI, null) ?: return null
        return runCatching { Uri.parse(raw) }.getOrNull()
    }

    fun setSaveFolderUri(context: Context, uri: Uri?) {
        prefs(context).edit().apply {
            if (uri == null) remove(KEY_SAVE_TREE_URI)
            else putString(KEY_SAVE_TREE_URI, uri.toString())
        }.apply()
    }

    fun getSaveFolderDisplayName(context: Context): String {
        val uri = getSaveFolderUri(context) ?: return "Default (App Recordings)"
        val doc = DocumentFile.fromTreeUri(context, uri)
        val name = doc?.name
        if (!name.isNullOrBlank()) return name
        val lastSegment = uri.lastPathSegment?.substringAfterLast(':')?.substringAfterLast('/')
        return if (!lastSegment.isNullOrBlank()) lastSegment else "Custom Folder"
    }
}
