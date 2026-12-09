package com.bytegif.voicerecorder.audio

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File

/**
 * Encodes boosted 16-bit PCM mono samples in real time into an M4A (AAC-LC) file
 * using Android's built-in MediaCodec and MediaMuxer.
 */
class AacM4aWriter(
    file: File,
    private val sampleRate: Int = 44100,
    private val channels: Int = 1,
    private val bitRate: Int = 128_000
) : AudioFileWriter {

    private val codec: MediaCodec
    private val muxer: MediaMuxer
    private val bufferInfo = MediaCodec.BufferInfo()

    private var trackIndex = -1
    private var muxerStarted = false
    private var totalSamplesFed = 0L
    private var closed = false
    private var pcmByteBuffer = ByteArray(4096)

    init {
        val format = MediaFormat.createAudioFormat(
            MediaFormat.MIMETYPE_AUDIO_AAC,
            sampleRate,
            channels
        ).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, bitRate)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
        }

        codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()

        muxer = MediaMuxer(file.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    }

    override fun writeSamples(samples: ShortArray, count: Int) {
        if (closed || count <= 0) return

        val totalBytes = count * 2
        if (pcmByteBuffer.size < totalBytes) {
            pcmByteBuffer = ByteArray(totalBytes)
        }

        var idx = 0
        for (i in 0 until count) {
            val s = samples[i].toInt()
            pcmByteBuffer[idx++] = (s and 0xFF).toByte()
            pcmByteBuffer[idx++] = ((s shr 8) and 0xFF).toByte()
        }

        var offset = 0
        while (offset < totalBytes) {
            val inputIndex = codec.dequeueInputBuffer(TIMEOUT_US)
            if (inputIndex >= 0) {
                val inputBuffer = codec.getInputBuffer(inputIndex) ?: break
                inputBuffer.clear()
                val chunkBytes = minOf(inputBuffer.remaining(), totalBytes - offset)
                inputBuffer.put(pcmByteBuffer, offset, chunkBytes)

                val ptsUs = (totalSamplesFed * 1_000_000L) / sampleRate
                codec.queueInputBuffer(inputIndex, 0, chunkBytes, ptsUs, 0)

                totalSamplesFed += (chunkBytes / 2)
                offset += chunkBytes
            }
            drainEncoder(endOfStream = false)
        }
    }

    private fun drainEncoder(endOfStream: Boolean) {
        while (true) {
            val outputIndex = codec.dequeueOutputBuffer(
                bufferInfo,
                if (endOfStream) TIMEOUT_US else 0L
            )
            when {
                outputIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!endOfStream) break
                }
                outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    if (!muxerStarted) {
                        trackIndex = muxer.addTrack(codec.outputFormat)
                        muxer.start()
                        muxerStarted = true
                    }
                }
                outputIndex >= 0 -> {
                    val encodedData = codec.getOutputBuffer(outputIndex)
                    val isConfig = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                    if (encodedData != null && !isConfig && bufferInfo.size > 0 && muxerStarted) {
                        encodedData.position(bufferInfo.offset)
                        encodedData.limit(bufferInfo.offset + bufferInfo.size)
                        muxer.writeSampleData(trackIndex, encodedData, bufferInfo)
                    }
                    codec.releaseOutputBuffer(outputIndex, false)
                    if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        break
                    }
                }
            }
        }
    }

    override fun close() {
        if (closed) return
        closed = true

        try {
            val inputIndex = codec.dequeueInputBuffer(TIMEOUT_US)
            if (inputIndex >= 0) {
                val ptsUs = (totalSamplesFed * 1_000_000L) / sampleRate
                codec.queueInputBuffer(
                    inputIndex,
                    0,
                    0,
                    ptsUs,
                    MediaCodec.BUFFER_FLAG_END_OF_STREAM
                )
                drainEncoder(endOfStream = true)
            }
        } catch (_: Exception) {
            // Safe cleanup if encoder already stopped
        } finally {
            try {
                codec.stop()
            } catch (_: Exception) {
            }
            codec.release()

            if (muxerStarted) {
                try {
                    muxer.stop()
                } catch (_: Exception) {
                }
            }
            muxer.release()
        }
    }

    companion object {
        private const val TIMEOUT_US = 10_000L
    }
}
