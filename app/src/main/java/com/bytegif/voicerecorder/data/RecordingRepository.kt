package com.bytegif.voicerecorder.data

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.documentfile.provider.DocumentFile
import com.bytegif.voicerecorder.audio.WavFileWriter
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class RecordingItem(
    val id: String,
    val uri: Uri,
    val file: File?,
    val name: String,
    val mimeType: String,
    val durationMillis: Long,
    val sizeBytes: Long,
    val lastModifiedMillis: Long
) {
    val displayName: String
        get() = name.substringBeforeLast('.')

    val extension: String
        get() = name.substringAfterLast('.', "")
}

object RecordingRepository {

    private const val SAMPLE_RATE = 44100
    private const val WAV_BYTES_PER_SECOND = SAMPLE_RATE * 2L // 16-bit mono

    fun getDefaultRecordingsDir(context: Context): File {
        val dir = context.getExternalFilesDir("Recordings")
            ?: File(context.filesDir, "Recordings")
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir
    }

    fun createWorkingRecordingFile(context: Context, format: AudioFormatOption): File {
        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        return File(getDefaultRecordingsDir(context), "REC_$timestamp.${format.extension}")
    }

    /**
     * If the user selected a custom SAF folder in Settings, copies the finished recording
     * into that folder and removes the temporary local file. Returns the final file name.
     */
    fun finalizeRecordingToPreferredFolder(
        context: Context,
        localFile: File,
        format: AudioFormatOption
    ): String {
        val treeUri = AppSettings.getSaveFolderUri(context) ?: return localFile.name
        val treeDoc = DocumentFile.fromTreeUri(context, treeUri) ?: return localFile.name
        if (!treeDoc.canWrite()) return localFile.name

        val created = treeDoc.createFile(format.mimeType, localFile.name) ?: return localFile.name
        return try {
            context.contentResolver.openOutputStream(created.uri)?.use { out ->
                localFile.inputStream().use { input ->
                    input.copyTo(out)
                }
            }
            localFile.delete()
            created.name ?: localFile.name
        } catch (_: Exception) {
            created.delete()
            localFile.name
        }
    }

    fun listRecordings(context: Context): List<RecordingItem> {
        val treeUri = AppSettings.getSaveFolderUri(context)
        if (treeUri != null) {
            val treeDoc = DocumentFile.fromTreeUri(context, treeUri)
            if (treeDoc != null && treeDoc.exists() && treeDoc.canRead()) {
                return listFromDocumentTree(context, treeDoc)
            }
        }
        return listFromLocalDir(context, getDefaultRecordingsDir(context))
    }

    private fun listFromLocalDir(context: Context, dir: File): List<RecordingItem> {
        val files = dir.listFiles { file ->
            file.isFile && isSupportedAudioName(file.name)
        } ?: return emptyList()

        return files
            .sortedByDescending { it.lastModified() }
            .map { file ->
                val uri = FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    file
                )
                val mime = mimeTypeForName(file.name)
                val duration = computeLocalDuration(context, file, uri)
                RecordingItem(
                    id = file.absolutePath,
                    uri = uri,
                    file = file,
                    name = file.name,
                    mimeType = mime,
                    durationMillis = duration,
                    sizeBytes = file.length(),
                    lastModifiedMillis = file.lastModified()
                )
            }
    }

    private fun listFromDocumentTree(context: Context, treeDoc: DocumentFile): List<RecordingItem> {
        return treeDoc.listFiles()
            .filter { doc -> doc.isFile && isSupportedAudioName(doc.name.orEmpty()) }
            .sortedByDescending { it.lastModified() }
            .map { doc ->
                val name = doc.name ?: "Recording"
                val size = doc.length()
                val duration = computeUriDuration(context, doc.uri, name, size)
                RecordingItem(
                    id = doc.uri.toString(),
                    uri = doc.uri,
                    file = null,
                    name = name,
                    mimeType = doc.type ?: mimeTypeForName(name),
                    durationMillis = duration,
                    sizeBytes = size,
                    lastModifiedMillis = doc.lastModified()
                )
            }
    }

    fun renameRecording(context: Context, item: RecordingItem, newBaseName: String): RecordingItem? {
        val sanitized = newBaseName.trim().replace(Regex("[\\\\/:*?\"<>|]"), "_")
        if (sanitized.isBlank()) return null

        val ext = item.extension
        val targetName = if (ext.isNotBlank()) "$sanitized.$ext" else sanitized
        if (targetName == item.name) return item

        return if (item.file != null) {
            val dest = File(item.file.parentFile, targetName)
            if (dest.exists()) return null
            if (item.file.renameTo(dest)) {
                val newUri = FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    dest
                )
                item.copy(
                    id = dest.absolutePath,
                    uri = newUri,
                    file = dest,
                    name = dest.name
                )
            } else {
                null
            }
        } else {
            val doc = DocumentFile.fromSingleUri(context, item.uri) ?: return null
            if (doc.renameTo(targetName)) {
                item.copy(
                    id = doc.uri.toString(),
                    uri = doc.uri,
                    name = doc.name ?: targetName
                )
            } else {
                null
            }
        }
    }

    fun deleteRecording(context: Context, item: RecordingItem): Boolean {
        return if (item.file != null) {
            item.file.exists() && item.file.delete()
        } else {
            val doc = DocumentFile.fromSingleUri(context, item.uri)
            doc?.delete() == true
        }
    }

    private fun isSupportedAudioName(name: String): Boolean {
        val lower = name.lowercase(Locale.US)
        return lower.endsWith(".wav") || lower.endsWith(".m4a") || lower.endsWith(".mp3") || lower.endsWith(".ogg")
    }

    private fun mimeTypeForName(name: String): String {
        return when (name.substringAfterLast('.', "").lowercase(Locale.US)) {
            "m4a" -> "audio/mp4"
            "mp3" -> "audio/mpeg"
            "ogg" -> "audio/ogg"
            else -> "audio/wav"
        }
    }

    private fun computeLocalDuration(context: Context, file: File, uri: Uri): Long {
        if (file.extension.equals("wav", ignoreCase = true)) {
            val dataBytes = (file.length() - WavFileWriter.HEADER_SIZE).coerceAtLeast(0L)
            return (dataBytes * 1000L) / WAV_BYTES_PER_SECOND
        }
        return extractDurationViaMetadata(context, uri)
    }

    private fun computeUriDuration(context: Context, uri: Uri, name: String, sizeBytes: Long): Long {
        if (name.endsWith(".wav", ignoreCase = true)) {
            val dataBytes = (sizeBytes - WavFileWriter.HEADER_SIZE).coerceAtLeast(0L)
            return (dataBytes * 1000L) / WAV_BYTES_PER_SECOND
        }
        return extractDurationViaMetadata(context, uri)
    }

    private fun extractDurationViaMetadata(context: Context, uri: Uri): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (_: Exception) {
            0L
        } finally {
            runCatching { retriever.release() }
        }
    }
}
