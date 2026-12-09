package com.bytegif.voicerecorder.audio

import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile

/**
 * Writes 16-bit little-endian PCM samples into a standard RIFF WAV file
 * and patches the header with final byte lengths on [close].
 */
class WavFileWriter(
    file: File,
    private val sampleRate: Int = 44100,
    private val channels: Int = 1,
    private val bitsPerSample: Int = 16
) : AudioFileWriter {

    private val raf = RandomAccessFile(file, "rw")
    private var byteBuffer = ByteArray(4096)
    private var dataBytesWritten: Long = 0L
    private var closed = false

    init {
        raf.setLength(0L)
        raf.write(ByteArray(HEADER_SIZE))
    }

    override fun writeSamples(samples: ShortArray, count: Int) {
        if (closed || count <= 0) return

        val requiredBytes = count * 2
        if (byteBuffer.size < requiredBytes) {
            byteBuffer = ByteArray(requiredBytes)
        }

        var byteIndex = 0
        for (i in 0 until count) {
            val s = samples[i].toInt()
            byteBuffer[byteIndex++] = (s and 0xFF).toByte()
            byteBuffer[byteIndex++] = ((s shr 8) and 0xFF).toByte()
        }

        raf.write(byteBuffer, 0, requiredBytes)
        dataBytesWritten += requiredBytes
    }

    override fun close() {
        if (closed) return
        closed = true

        try {
            val byteRate = sampleRate * channels * (bitsPerSample / 8)
            val blockAlign = channels * (bitsPerSample / 8)
            val riffChunkSize = 36L + dataBytesWritten

            raf.seek(0L)
            raf.writeBytes("RIFF")
            raf.writeIntLE(riffChunkSize.toInt())
            raf.writeBytes("WAVE")

            raf.writeBytes("fmt ")
            raf.writeIntLE(16) // PCM fmt chunk size
            raf.writeShortLE(1) // AudioFormat = PCM
            raf.writeShortLE(channels)
            raf.writeIntLE(sampleRate)
            raf.writeIntLE(byteRate)
            raf.writeShortLE(blockAlign)
            raf.writeShortLE(bitsPerSample)

            raf.writeBytes("data")
            raf.writeIntLE(dataBytesWritten.toInt())
        } finally {
            raf.close()
        }
    }

    private fun RandomAccessFile.writeIntLE(value: Int) {
        write(value and 0xFF)
        write((value shr 8) and 0xFF)
        write((value shr 16) and 0xFF)
        write((value shr 24) and 0xFF)
    }

    private fun RandomAccessFile.writeShortLE(value: Int) {
        write(value and 0xFF)
        write((value shr 8) and 0xFF)
    }

    companion object {
        const val HEADER_SIZE = 44
    }
}
