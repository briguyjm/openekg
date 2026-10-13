package org.openekg.audio

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log

/** Microphone sources worth trying; UNPROCESSED avoids the voice DSP that can eat 19 kHz. */
enum class MicSource(val label: String, val androidSource: Int) {
    AUTO("Auto (unprocessed if supported)", -1),
    UNPROCESSED("Unprocessed", MediaRecorder.AudioSource.UNPROCESSED),
    VOICE_RECOGNITION("Voice recognition", MediaRecorder.AudioSource.VOICE_RECOGNITION),
    MIC("Default mic", MediaRecorder.AudioSource.MIC),
    CAMCORDER("Camcorder", MediaRecorder.AudioSource.CAMCORDER);

    fun resolve(context: Context): MicSource {
        if (this != AUTO) return this
        val am = context.getSystemService(AudioManager::class.java)
        val unprocessed = am.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED)
        return if (unprocessed == "true") UNPROCESSED else VOICE_RECOGNITION
    }
}

/**
 * Blocking 16-bit mono capture loop. Call [run] from a background thread; it returns when
 * [stop] is called or the recorder fails.
 */
class MicCapture(
    private val source: MicSource,
    val sampleRate: Int = 48_000,
    private val blockSize: Int = 2_400, // 50 ms
) {
    @Volatile private var running = false

    @SuppressLint("MissingPermission") // caller checks RECORD_AUDIO
    fun run(onBlock: (pcm: ShortArray, count: Int) -> Unit) {
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        val record = AudioRecord(
            source.androidSource,
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            maxOf(minBuf, blockSize * 2) * 4,
        )
        check(record.state == AudioRecord.STATE_INITIALIZED) { "AudioRecord failed to initialize (${source.label})" }
        Log.i(TAG, "capturing ${record.sampleRate} Hz from ${source.label}")
        val buf = ShortArray(blockSize)
        running = true
        try {
            record.startRecording()
            while (running) {
                val n = record.read(buf, 0, buf.size, AudioRecord.READ_BLOCKING)
                if (n < 0) error("AudioRecord.read returned $n")
                if (n > 0) onBlock(buf, n)
            }
        } finally {
            running = false
            runCatching { record.stop() }
            record.release()
        }
    }

    fun stop() {
        running = false
    }

    companion object {
        const val TAG = "OpenEKG"
    }
}
