package com.bytegif.voicerecorder.audio

import java.io.Closeable

interface AudioFileWriter : Closeable {
    fun writeSamples(samples: ShortArray, count: Int)
}
