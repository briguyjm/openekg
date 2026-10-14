package org.openekg

import android.content.Context
import android.os.Build
import android.os.Process
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.openekg.audio.MicCapture
import org.openekg.audio.MicSource
import org.openekg.data.RecordingMeta
import org.openekg.data.RecordingStore
import org.openekg.data.WavWriter
import org.openekg.dsp.DemodStats
import org.openekg.dsp.FloatSink
import org.openekg.dsp.FmDemodulator
import org.openekg.dsp.QrsDetector
import org.openekg.dsp.RhythmClassifier
import org.openekg.dsp.SignalQuality
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

enum class RecState { IDLE, ARMED, RECORDING, PAUSED, SAVING }

data class LiveStatus(
    val listening: Boolean = false,
    val stats: DemodStats = DemodStats.EMPTY,
    val heartRate: Int? = null,
    val recState: RecState = RecState.IDLE,
    val recordedSec: Float = 0f,
    val targetSec: Int = 30,
    val micSource: String = "",
    val error: String? = null,
    /** Seconds until an automatic start, while the countdown is running; null otherwise. */
    val autoStartIn: Float? = null,
    /** Auto-start is waiting for the fingers to lift after the last recording. */
    val awaitingLift: Boolean = false,
)

/** Ring buffer of display samples, written by the capture thread and read by the UI. */
class TraceBuffer(val capacity: Int) {
    private val data = FloatArray(capacity)
    private var write = 0
    private var filled = 0

    @Synchronized fun add(v: Float) {
        data[write] = v
        write = (write + 1) % capacity
        if (filled < capacity) filled++
    }

    /** Copies up to dst.size most recent samples, oldest first; returns the count. */
    @Synchronized fun snapshot(dst: FloatArray): Int {
        val n = minOf(dst.size, filled)
        var src = (write - n + capacity) % capacity
        for (i in 0 until n) {
            dst[i] = data[src]
            src++
            if (src == capacity) src = 0
        }
        return n
    }

    @Synchronized fun clear() {
        write = 0; filled = 0
    }
}

/**
 * Owns the microphone thread: demodulates continuously for the live view, and when armed,
 * records raw audio + decoded ECG and hands the result to [RecordingStore].
 *
 * Telemetry is logged once a second under tag "OpenEKG" so a session can be watched with
 * `adb logcat -s OpenEKG`.
 */
class EcgEngine(
    private val context: Context,
    private val store: RecordingStore,
    private val scope: CoroutineScope,
) {
    val status = MutableStateFlow(LiveStatus())
    val trace = TraceBuffer(FmDemodulator.OUTPUT_RATE * 10)
    val traceVersion = MutableStateFlow(0L)
    val saved = MutableSharedFlow<String>(extraBufferCapacity = 4)
    /** Emits the detected carrier frequency (Hz) after calibrateCarrier(). */
    val detectedCarrier = MutableSharedFlow<Double>(extraBufferCapacity = 1)

    @Volatile private var calibrateRequested = false

    private var thread: Thread? = null
    private var capture: MicCapture? = null

    // requests from the UI thread, consumed by the capture thread
    @Volatile private var armSeconds = 0
    @Volatile private var armAuto = true
    @Volatile private var startNowRequested = false
    @Volatile private var finishRequested = false
    @Volatile private var cancelRequested = false
    /** Hands-free auto-start: recording length in seconds, or 0 when auto-start is off. */
    @Volatile private var autoStartSeconds = 0
    /** Set after a recording ends or is cancelled, so auto-start waits for the fingers to lift first. */
    @Volatile private var awaitContactLoss = false

    val isRunning get() = thread != null

    fun start(settings: AppSettings) {
        if (thread != null) return
        val source = settings.micSource.resolve(context)
        val cap = MicCapture(source)
        capture = cap
        thread = Thread({ runCapture(cap, source, settings) }, "ecg-capture").apply { start() }
    }

    fun stop() {
        capture?.stop()
        thread?.join(2_000)
        thread = null
        capture = null
    }

    /** Arms a recording; it begins when the signal is good (or immediately if not [auto]). */
    fun arm(seconds: Int, auto: Boolean) {
        cancelRequested = false
        finishRequested = false
        armAuto = auto
        startNowRequested = !auto
        armSeconds = seconds
    }

    /**
     * With auto-start on, a recording of [seconds] begins by itself once the signal is steady,
     * without tapping Record (like the Kardia app). Pass 0 to require a tap.
     */
    fun setAutoStart(seconds: Int) {
        autoStartSeconds = seconds
    }

    fun startNow() {
        startNowRequested = true
    }

    /** Capture a short window and find the true carrier; result arrives on [detectedCarrier]. */
    fun calibrateCarrier() {
        calibrateRequested = true
    }

    /** Stops an in-progress recording early and saves it. */
    fun finish() {
        finishRequested = true
    }

    /** Disarms, or discards an in-progress recording. */
    fun cancel() {
        cancelRequested = true
    }

    private class Active(
        val id: String,
        val startedAt: Long,
        val targetSamples: Int,
        val wav: WavWriter?,
        val settings: AppSettings,
        val source: MicSource,
        val latency: Double,
    ) {
        val raw = FloatSink(targetSamples + 1024)
        var windows = 0
        var goodWindows = 0
        var offsetSum = 0.0
        var offsetN = 0
        // (output-sample index at tick, quality code) — the interval since the previous tick
        val qualityMarks = ArrayList<IntArray>()
    }

    private fun runCapture(cap: MicCapture, source: MicSource, s: AppSettings) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        val fsOut = FmDemodulator.OUTPUT_RATE
        // In auto-polarity mode the demodulator stays un-inverted and polarity is decided from the
        // decoded beats (live, for the trace; and authoritatively from the full recording on save).
        val demod = FmDemodulator(cap.sampleRate, s.carrierHz, s.hzPerMv, if (s.autoPolarity) false else s.invert)
        var liveInvert = false
        // Lead-off auto-pause: when contact is lost mid-recording, stop appending (audio + ECG) so
        // the saved strip stays continuous, and resume when a clean signal returns.
        var paused = false
        var noneTicks = 0
        var goodTicks = 0
        // Carrier calibration: accumulate ~0.5 s of audio then scan off-thread for the tone peak.
        val calBuf = FloatArray(cap.sampleRate / 2)
        var calN = 0
        var calibrating = false
        val liveFilter = s.filterSpec.chain(fsOut.toDouble())
        val sink = FloatSink()
        val floats = FloatArray(8192)
        val statsEvery = cap.sampleRate / 4
        var sinceStats = 0
        var statTicks = 0
        // Steadiness for auto-start: good ticks add up, a weak tick holds, no signal resets.
        var steady = 0
        var heartRate: Int? = null
        val hrWindow = FloatArray(fsOut * 8)
        var rec: Active? = null

        trace.clear()
        status.update { it.copy(listening = true, micSource = source.label, error = null) }
        Log.i(TAG, "listening: carrier=${s.carrierHz} Hz, ${s.hzPerMv} Hz/mV, " +
            "polarity=${if (s.autoPolarity) "auto" else if (s.invert) "inverted" else "normal"}, source=${source.label}")

        fun finalize(r: Active, keep: Boolean) {
            r.wav?.close()
            val dir = store.dir(r.id)
            if (!keep || r.raw.size < fsOut * 3) {
                dir.deleteRecursively()
                status.update { it.copy(recState = RecState.IDLE, recordedSec = 0f) }
                Log.i(TAG, "recording ${r.id} discarded")
                return
            }
            status.update { it.copy(recState = RecState.SAVING) }
            val raw = r.raw.toArray()
            val marks = ArrayList(r.qualityMarks)
            val windows = r.windows
            val goodWindows = r.goodWindows
            scope.launch(Dispatchers.IO) {
                val filtered = r.settings.filterSpec.applyOffline(raw, fsOut)
                val peaks = QrsDetector.detect(filtered, fsOut)
                // Decide polarity from the full recording (most reliable) and flip so R waves are
                // upright. In manual mode the demodulator already applied the user's invert setting.
                val inverted = if (r.settings.autoPolarity)
                    QrsDetector.isInverted(filtered, peaks, fsOut) else r.settings.invert
                if (r.settings.autoPolarity && inverted) {
                    for (i in raw.indices) raw[i] = -raw[i]
                    for (i in filtered.indices) filtered[i] = -filtered[i]
                    Log.i(TAG, "recording ${r.id}: auto-polarity flipped signal (R waves were inverted)")
                }
                // Signal-quality timeline: a usable mask over good/fair samples so heart rate ignores
                // lead-off and motion segments, plus a per-window code series saved for inspection.
                val perSample = perSampleQuality(marks, raw.size)
                val keep = BooleanArray(raw.size) { perSample[it] >= SignalQuality.FAIR.ordinal }
                val hr = QrsDetector.heartRate(peaks, fsOut, keep) ?: QrsDetector.heartRate(peaks, fsOut)
                val goodFraction = if (windows > 0) goodWindows.toDouble() / windows else 0.0
                val usableBeats = peaks.count { it in keep.indices && keep[it] }
                val reliable = hr != null && goodFraction >= 0.5 && usableBeats >= 5
                val rhythmCfg = RhythmClassifier.config(r.settings.bradyBpm, r.settings.tachyBpm, r.settings.afibSensitivity)
                val rhythm = RhythmClassifier.classify(peaks, fsOut, keep, reliable, rhythmCfg).rhythm.label
                if (!reliable) {
                    Log.i(TAG, "recording ${r.id}: quality low (good ${(goodFraction * 100).toInt()}%, " +
                        "$usableBeats usable beats) — heart rate flagged unreliable")
                }
                val meta = RecordingMeta(
                    id = r.id,
                    startedAtMillis = r.startedAt,
                    sampleRate = fsOut,
                    sampleCount = raw.size,
                    heartRateBpm = hr,
                    rPeaks = peaks,
                    carrierHz = r.settings.carrierHz,
                    carrierOffsetHz = if (r.offsetN > 0) r.offsetSum / r.offsetN else null,
                    hzPerMv = r.settings.hzPerMv,
                    inverted = inverted,
                    filters = r.settings.filterSpec.describe(),
                    micSource = r.source.label,
                    goodSignalFraction = goodFraction,
                    heartRateReliable = reliable,
                    qualityCodes = downsampleQuality(perSample, (fsOut * QUALITY_WINDOW_SEC).roundToInt()),
                    qualityWindowSec = QUALITY_WINDOW_SEC,
                    rhythm = rhythm,
                    hasAudio = r.wav != null,
                    audioSampleRate = cap.sampleRate,
                    decoderLatencySec = r.latency,
                    appVersion = BuildConfigInfo.versionName(context),
                    device = "${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE})",
                )
                runCatching { store.save(meta, raw, filtered) }
                    .onSuccess {
                        Log.i(TAG, "saved ${r.id}: ${raw.size} samples, hr=${meta.heartRateBpm}, dir=${dir.absolutePath}")
                        saved.tryEmit(r.id)
                    }
                    .onFailure { e ->
                        Log.e(TAG, "save failed", e)
                        status.update { it.copy(error = "Save failed: ${e.message}") }
                    }
                status.update { it.copy(recState = RecState.IDLE, recordedSec = 0f) }
            }
        }

        fun begin() {
            val now = System.currentTimeMillis()
            val id = store.newId(now)
            val dir = store.dir(id).apply { mkdirs() }
            val seconds = armSeconds
            rec = Active(
                id = id,
                startedAt = now,
                targetSamples = seconds * fsOut,
                wav = if (s.saveAudio) WavWriter(File(dir, RecordingStore.WAV), cap.sampleRate) else null,
                settings = s,
                source = source,
                latency = demod.latencySec,
            )
            armSeconds = 0
            startNowRequested = false
            finishRequested = false
            paused = false; noneTicks = 0; goodTicks = 0
            status.update { it.copy(recState = RecState.RECORDING, recordedSec = 0f, targetSec = seconds, autoStartIn = null) }
            Log.i(TAG, "recording $id started (${seconds}s)")
        }

        try {
            cap.run { pcm, n ->
                // control requests
                if (cancelRequested) {
                    cancelRequested = false
                    awaitContactLoss = true
                    armSeconds = 0
                    rec?.let { finalize(it, keep = false) }
                    rec = null
                    status.update { it.copy(recState = RecState.IDLE, recordedSec = 0f) }
                }
                if (rec == null && armSeconds == 0 && autoStartSeconds > 0 && !awaitContactLoss &&
                    steady >= STEADY_TICKS && status.value.recState == RecState.IDLE) {
                    armAuto = true; startNowRequested = false; finishRequested = false
                    armSeconds = autoStartSeconds
                    Log.i(TAG, "auto-start: signal steady")
                }
                if (rec == null && armSeconds > 0) {
                    if (status.value.recState != RecState.ARMED) {
                        status.update { it.copy(recState = RecState.ARMED, targetSec = armSeconds) }
                    }
                    if (startNowRequested || (armAuto && steady >= STEADY_TICKS)) begin()
                }

                for (i in 0 until n) floats[i] = pcm[i] / 32768f

                if (calibrateRequested && !calibrating) { calibrating = true; calN = 0 }
                if (calibrating) {
                    val take = minOf(n, calBuf.size - calN)
                    System.arraycopy(floats, 0, calBuf, calN, take); calN += take
                    if (calN >= calBuf.size) {
                        calibrating = false; calibrateRequested = false
                        val snap = calBuf.copyOf()
                        val rate = cap.sampleRate
                        scope.launch(Dispatchers.Default) { detectedCarrier.emit(scanCarrier(snap, rate)) }
                    }
                }

                sink.clear()
                demod.process(floats, n, sink)
                val sign = if (liveInvert) -1f else 1f
                for (k in 0 until sink.size) trace.add(sign * liveFilter.process(sink.data[k].toDouble()).toFloat())
                traceVersion.value++

                rec?.let { r ->
                    if (!paused) {
                        r.wav?.write(pcm, n)
                        for (k in 0 until sink.size) r.raw.add(sink.data[k])
                    }
                    status.update {
                        it.copy(
                            recordedSec = r.raw.size.toFloat() / fsOut,
                            recState = if (paused) RecState.PAUSED else RecState.RECORDING,
                        )
                    }
                    if (finishRequested || (!paused && r.raw.size >= r.targetSamples)) {
                        finishRequested = false
                        awaitContactLoss = true
                        rec = null
                        finalize(r, keep = true)
                    }
                }

                sinceStats += n
                if (sinceStats >= statsEvery) {
                    sinceStats = 0
                    statTicks++
                    val st = demod.takeStats()
                    steady = when (st.quality) {
                        SignalQuality.GOOD -> steady + 1
                        SignalQuality.FAIR -> steady
                        else -> 0
                    }
                    if (st.quality == SignalQuality.NONE) awaitContactLoss = false
                    rec?.let { r ->
                        if (s.leadOffPause) {
                            noneTicks = if (st.quality == SignalQuality.NONE) noneTicks + 1 else 0
                            goodTicks = if (st.quality == SignalQuality.GOOD) goodTicks + 1 else 0
                            if (!paused && noneTicks >= LEAD_OFF_TICKS) {
                                paused = true
                                Log.i(TAG, "recording ${r.id}: lead-off, paused at ${r.raw.size / fsOut}s")
                            } else if (paused && goodTicks >= RESUME_TICKS) {
                                paused = false
                                Log.i(TAG, "recording ${r.id}: signal restored, resumed")
                            }
                        }
                        // Only account for samples actually recorded (paused time is skipped).
                        if (!paused) {
                            r.windows++
                            r.qualityMarks.add(intArrayOf(r.raw.size, st.quality.ordinal))
                            if (st.quality == SignalQuality.GOOD) {
                                r.goodWindows++
                                r.offsetSum += st.meanOffsetHz; r.offsetN++
                            }
                        }
                    }
                    if (statTicks % 4 == 0) {
                        val got = trace.snapshot(hrWindow)
                        val window = hrWindow.copyOf(got)
                        val peaks = if (st.quality == SignalQuality.NONE) IntArray(0)
                            else QrsDetector.detect(window, fsOut)
                        heartRate = if (st.quality == SignalQuality.NONE) null else
                            QrsDetector.heartRate(peaks, fsOut)?.roundToInt()
                        // Self-correcting: the window already carries liveInvert, so if it still reads
                        // inverted, flip; it settles upright within a couple of ticks.
                        if (s.autoPolarity && st.quality == SignalQuality.GOOD &&
                            QrsDetector.isInverted(window, peaks, fsOut)) {
                            liveInvert = !liveInvert
                        }
                        val r = rec
                        Log.i(TAG, String.format(Locale.US,
                            "q=%-4s carrier=%6.1fdBFS total=%6.1fdBFS jitter=%7.1fHz offset=%+7.1fHz hr=%s %s",
                            st.quality, st.carrierDbfs, st.totalDbfs, st.noiseHz, st.meanOffsetHz,
                            heartRate?.toString() ?: "-",
                            if (r != null) "REC ${r.raw.size / fsOut}/${r.targetSamples / fsOut}s" else status.value.recState.name))
                    }
                    // Countdown shown while auto-start is building up to STEADY_TICKS of good signal.
                    val autoPending = rec == null &&
                        ((armSeconds > 0 && armAuto) || (armSeconds == 0 && autoStartSeconds > 0 && !awaitContactLoss))
                    val countdown = if (autoPending && steady in 1 until STEADY_TICKS)
                        (STEADY_TICKS - steady) * QUALITY_WINDOW_SEC.toFloat() else null
                    val awaitingLift = rec == null && armSeconds == 0 && autoStartSeconds > 0 && awaitContactLoss
                    status.update { it.copy(stats = st, heartRate = heartRate, autoStartIn = countdown, awaitingLift = awaitingLift) }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "capture failed", e)
            status.update { it.copy(error = e.message ?: e.toString()) }
        } finally {
            rec?.let { awaitContactLoss = true; finalize(it, keep = true) }
            status.update {
                it.copy(listening = false, stats = DemodStats.EMPTY, heartRate = null,
                    recState = if (it.recState == RecState.SAVING) RecState.SAVING else RecState.IDLE)
            }
            Log.i(TAG, "stopped listening")
        }
    }

    /** Expand (sample-index, code) ticks into a per-sample quality code, labelling each interval. */
    private fun perSampleQuality(marks: List<IntArray>, n: Int): IntArray {
        val codes = IntArray(n) { SignalQuality.GOOD.ordinal }
        if (marks.isEmpty()) return codes
        var prev = 0
        for (mk in marks) {
            val end = mk[0].coerceIn(prev, n)
            for (i in prev until end) codes[i] = mk[1]
            prev = end
        }
        val last = marks.last()[1]
        for (i in prev until n) codes[i] = last
        return codes
    }

    /** Downsample per-sample codes to windows, keeping the worst (lowest) code in each window. */
    private fun downsampleQuality(perSample: IntArray, win: Int): IntArray {
        if (win < 1 || perSample.isEmpty()) return IntArray(0)
        val nWin = (perSample.size + win - 1) / win
        return IntArray(nWin) { w ->
            var worst = SignalQuality.GOOD.ordinal
            for (i in w * win until minOf(perSample.size, (w + 1) * win)) {
                if (perSample[i] < worst) worst = perSample[i]
            }
            worst
        }
    }

    /** Scan 15–23.5 kHz with the Goertzel algorithm and return the strongest tone frequency. */
    private fun scanCarrier(x: FloatArray, fs: Int, lo: Double = 15_000.0, hi: Double = 23_500.0, step: Double = 20.0): Double {
        val n = x.size
        var bestF = 19_000.0; var bestP = -1.0
        var f = lo
        while (f <= minOf(hi, fs / 2.0 - 100)) {
            val w = 2 * Math.PI * f / fs
            val cw = 2 * kotlin.math.cos(w)
            var s1 = 0.0; var s2 = 0.0
            for (i in 0 until n) { val s0 = x[i] + cw * s1 - s2; s2 = s1; s1 = s0 }
            val p = s1 * s1 + s2 * s2 - cw * s1 * s2
            if (p > bestP) { bestP = p; bestF = f }
            f += step
        }
        return bestF
    }

    companion object {
        const val TAG = "OpenEKG"
        const val QUALITY_WINDOW_SEC = 0.25
        // Stats tick every 0.25 s: pause after ~1.5 s with no carrier, resume after ~0.75 s of good.
        const val LEAD_OFF_TICKS = 6
        const val RESUME_TICKS = 3
        // Auto-start after ~3 s of good signal (weak ticks pause the count rather than resetting it).
        const val STEADY_TICKS = 12
    }
}

object BuildConfigInfo {
    fun versionName(context: Context): String =
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }
            .getOrNull() ?: "?"
}
