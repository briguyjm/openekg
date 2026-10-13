package org.openekg.data

import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Streams 16-bit mono PCM to a WAV file; sizes are patched into the header on [close]. */
class WavWriter(private val file: File, private val sampleRate: Int) : AutoCloseable {
    private val out = BufferedOutputStream(FileOutputStream(file), 1 shl 16)
    private val scratch = ByteBuffer.allocate(8192).order(ByteOrder.LITTLE_ENDIAN)
    private var dataBytes = 0L

    init {
        out.write(header(0))
    }

    fun write(pcm: ShortArray, count: Int) {
        var i = 0
        while (i < count) {
            scratch.clear()
            val n = minOf(count - i, scratch.capacity() / 2)
            for (k in 0 until n) scratch.putShort(pcm[i + k])
            out.write(scratch.array(), 0, n * 2)
            i += n
        }
        dataBytes += count * 2L
    }

    override fun close() {
        out.close()
        RandomAccessFile(file, "rw").use { it.write(header(dataBytes)) }
    }

    private fun header(dataLen: Long): ByteArray {
        val b = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt((36 + dataLen).toInt()).put("WAVE".toByteArray())
        b.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
        b.putInt(sampleRate).putInt(sampleRate * 2).putShort(2).putShort(16)
        b.put("data".toByteArray()).putInt(dataLen.toInt())
        return b.array()
    }
}
