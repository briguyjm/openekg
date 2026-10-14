package org.openekg.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.roundToInt

data class RecordingMeta(
    val id: String,
    val startedAtMillis: Long,
    val sampleRate: Int,
    val sampleCount: Int,
    val heartRateBpm: Double?,
    val rPeaks: IntArray,
    val carrierHz: Double,
    val carrierOffsetHz: Double?,
    val hzPerMv: Double,
    val inverted: Boolean,
    val filters: String,
    val micSource: String,
    val goodSignalFraction: Double,
    val heartRateReliable: Boolean,
    /** Signal quality per [qualityWindowSec] window over the whole recording: 0 none, 1 fair, 2 good. */
    val qualityCodes: IntArray,
    val qualityWindowSec: Double,
    val hasAudio: Boolean,
    val audioSampleRate: Int,
    val decoderLatencySec: Double,
    val appVersion: String,
    val device: String,
    // User-editable annotations (added after the recording; see RecordingStore.updateMeta).
    val tags: List<String> = emptyList(),
    val notes: String = "",
    /** Questionnaire answers: question label -> 1..5 rating. Skipped questions are absent. */
    val ratings: Map<String, Int> = emptyMap(),
    /** Coarse rhythm label (RhythmClassifier.Rhythm.label); experimental, not a diagnosis. */
    val rhythm: String = "Unclassified",
    /** Health profile values as they were at the time of this recording. */
    val health: HealthSnapshot? = null,
) {
    val durationSec: Double get() = sampleCount.toDouble() / sampleRate

    fun toJson(): JSONObject = JSONObject().apply {
        put("format", "openekg-recording/1")
        put("id", id)
        put("started_at", isoFormat().format(Date(startedAtMillis)))
        put("started_at_epoch_ms", startedAtMillis)
        put("duration_s", durationSec)
        put("sample_rate_hz", sampleRate)
        put("sample_count", sampleCount)
        put("lead", "I")
        put("units", "mV")
        put("heart_rate_bpm", heartRateBpm ?: JSONObject.NULL)
        put("heart_rate_reliable", heartRateReliable)
        put("rhythm", rhythm)
        put("r_peaks_samples", JSONArray(rPeaks.toList()))
        put("filters_applied_to_filtered_signal", filters)
        put("signal_quality_good_fraction", goodSignalFraction)
        put("signal_quality", JSONObject().apply {
            put("window_s", qualityWindowSec)
            put("legend", "0=none, 1=fair, 2=good")
            put("codes", JSONArray(qualityCodes.toList()))
        })
        put("decoder", JSONObject().apply {
            put("carrier_hz", carrierHz)
            put("carrier_offset_hz", carrierOffsetHz ?: JSONObject.NULL)
            put("hz_per_mv", hzPerMv)
            put("inverted", inverted)
            put("latency_s", decoderLatencySec)
        })
        put("audio", JSONObject().apply {
            put("file", if (hasAudio) "audio.wav" else JSONObject.NULL)
            put("sample_rate_hz", audioSampleRate)
            put("mic_source", micSource)
        })
        put("app_version", appVersion)
        put("device", device)
        put("tags", JSONArray(tags))
        put("notes", notes)
        put("questionnaire", JSONObject().apply { ratings.forEach { (k, v) -> put(k, v) } })
        put("health", health?.toJson() ?: JSONObject.NULL)
    }

    companion object {
        fun isoFormat() = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSXXX", Locale.US)

        fun fromJson(o: JSONObject): RecordingMeta {
            val dec = o.getJSONObject("decoder")
            val audio = o.getJSONObject("audio")
            val peaks = o.getJSONArray("r_peaks_samples")
            val quality = o.optJSONObject("signal_quality")
            val codes = quality?.optJSONArray("codes")
            return RecordingMeta(
                id = o.getString("id"),
                startedAtMillis = o.getLong("started_at_epoch_ms"),
                sampleRate = o.getInt("sample_rate_hz"),
                sampleCount = o.getInt("sample_count"),
                heartRateBpm = if (o.isNull("heart_rate_bpm")) null else o.getDouble("heart_rate_bpm"),
                rPeaks = IntArray(peaks.length()) { peaks.getInt(it) },
                carrierHz = dec.getDouble("carrier_hz"),
                carrierOffsetHz = if (dec.isNull("carrier_offset_hz")) null else dec.getDouble("carrier_offset_hz"),
                hzPerMv = dec.getDouble("hz_per_mv"),
                inverted = dec.getBoolean("inverted"),
                filters = o.getString("filters_applied_to_filtered_signal"),
                micSource = audio.getString("mic_source"),
                goodSignalFraction = o.getDouble("signal_quality_good_fraction"),
                heartRateReliable = o.optBoolean("heart_rate_reliable", true),
                qualityCodes = if (codes != null) IntArray(codes.length()) { codes.getInt(it) } else IntArray(0),
                qualityWindowSec = quality?.optDouble("window_s", 0.25) ?: 0.25,
                hasAudio = !audio.isNull("file"),
                audioSampleRate = audio.getInt("sample_rate_hz"),
                decoderLatencySec = dec.getDouble("latency_s"),
                appVersion = o.getString("app_version"),
                device = o.getString("device"),
                tags = o.optJSONArray("tags")?.let { a -> List(a.length()) { a.getString(it) } } ?: emptyList(),
                notes = o.optString("notes", ""),
                ratings = o.optJSONObject("questionnaire")?.let { q ->
                    buildMap { q.keys().forEach { k -> put(k, q.getInt(k)) } }
                } ?: emptyMap(),
                rhythm = o.optString("rhythm", "Unclassified"),
                health = HealthSnapshot.fromJson(o.optJSONObject("health")),
            )
        }
    }
}

/**
 * One folder per recording under the app's external files dir, so it can be fetched with
 * `adb pull /sdcard/Android/data/org.openekg/files/recordings`.
 *
 *   meta.json            metadata, heart rate, R-peak sample indices
 *   ecg.csv              time_s, ecg_raw_mV, ecg_filtered_mV
 *   ecg.hea + ecg.dat    the same two signals as a PhysioNet WFDB record (format 16, 1 uV/LSB)
 *   audio.wav            the raw 48 kHz microphone capture (optional), for re-decoding
 */
class RecordingStore(context: Context) {
    val root: File = File(context.getExternalFilesDir(null) ?: context.filesDir, "recordings").apply { mkdirs() }
    private val shareDir = File(context.cacheDir, "share")

    fun newId(startedAt: Long): String =
        SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date(startedAt))

    fun dir(id: String) = File(root, id)

    fun list(): List<RecordingMeta> =
        root.listFiles { f -> f.isDirectory }.orEmpty()
            .mapNotNull { d -> runCatching { readMeta(d.name) }.getOrNull() }
            .sortedByDescending { it.startedAtMillis }

    fun readMeta(id: String): RecordingMeta =
        RecordingMeta.fromJson(JSONObject(File(dir(id), META).readText()))

    /** Returns (raw, filtered) in mV. */
    fun readSignals(id: String): Pair<FloatArray, FloatArray> {
        val bytes = File(dir(id), DAT).readBytes()
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val n = bytes.size / 4
        val raw = FloatArray(n)
        val filt = FloatArray(n)
        for (i in 0 until n) {
            raw[i] = bb.short / WFDB_GAIN
            filt[i] = bb.short / WFDB_GAIN
        }
        return raw to filt
    }

    fun save(meta: RecordingMeta, raw: FloatArray, filtered: FloatArray) {
        val d = dir(meta.id).apply { mkdirs() }
        writeCsv(File(d, CSV), meta.sampleRate, raw, filtered)
        writeWfdb(d, meta, raw, filtered)
        File(d, META).writeText(meta.toJson().toString(2))
    }

    /** Rewrites only meta.json (annotations); the signal files are left untouched. */
    fun updateMeta(meta: RecordingMeta) {
        File(dir(meta.id), META).writeText(meta.toJson().toString(2))
    }

    fun delete(id: String) {
        dir(id).deleteRecursively()
    }

    fun zip(id: String): File {
        shareDir.mkdirs()
        val zip = File(shareDir, "openekg-$id.zip")
        ZipOutputStream(FileOutputStream(zip)).use { zos ->
            dir(id).listFiles().orEmpty().sortedBy { it.name }.forEach { f ->
                zos.putNextEntry(ZipEntry("openekg-$id/${f.name}"))
                FileInputStream(f).use { it.copyTo(zos) }
                zos.closeEntry()
            }
        }
        return zip
    }

    /** Zips several recordings together with a summary.csv index, for bulk export. */
    fun bulkExport(ids: List<String>, measurements: List<Measurement> = emptyList()): File {
        shareDir.mkdirs()
        val zip = File(shareDir, "openekg-export-${ids.size}.zip")
        val metas = ids.mapNotNull { runCatching { readMeta(it) }.getOrNull() }
        ZipOutputStream(FileOutputStream(zip)).use { zos ->
            zos.putNextEntry(ZipEntry("summary.csv"))
            zos.write(summaryCsv(metas).toByteArray())
            zos.closeEntry()
            if (measurements.isNotEmpty()) {
                zos.putNextEntry(ZipEntry("health_log.csv"))
                zos.write(healthLogCsv(measurements).toByteArray())
                zos.closeEntry()
            }
            metas.forEach { m ->
                dir(m.id).listFiles().orEmpty().sortedBy { it.name }.forEach { f ->
                    zos.putNextEntry(ZipEntry("${m.id}/${f.name}"))
                    FileInputStream(f).use { it.copyTo(zos) }
                    zos.closeEntry()
                }
            }
        }
        return zip
    }

    fun summaryCsv(metas: List<RecordingMeta>): String {
        fun esc(s: String) = if (s.any { it == ',' || it == '"' || it == '\n' }) "\"${s.replace("\"", "\"\"")}\"" else s
        fun num(d: Double?) = d?.let { "%.1f".format(Locale.US, it) } ?: ""
        val sb = StringBuilder(
            "id,started_at,heart_rate_bpm,reliable,rhythm,duration_s,good_fraction,tags,ratings,notes," +
                "age,sex,height_cm,weight_kg,bmi,systolic,diastolic,cholesterol_mgdl,hdl_mgdl,ldl_mgdl,triglycerides_mgdl,blood_sugar_mgdl,medications,med_allergies\n")
        metas.sortedBy { it.startedAtMillis }.forEach { m ->
            val h = m.health
            sb.append(m.id).append(',')
                .append(RecordingMeta.isoFormat().format(Date(m.startedAtMillis))).append(',')
                .append(num(m.heartRateBpm)).append(',')
                .append(m.heartRateReliable).append(',')
                .append(esc(m.rhythm)).append(',')
                .append("%.1f".format(Locale.US, m.durationSec)).append(',')
                .append("%.2f".format(Locale.US, m.goodSignalFraction)).append(',')
                .append(esc(m.tags.joinToString(";"))).append(',')
                .append(esc(m.ratings.entries.joinToString(";") { "${it.key}=${it.value}" })).append(',')
                .append(esc(m.notes)).append(',')
                .append(h?.ageYears?.toString() ?: "").append(',')
                .append(esc(h?.sex ?: "")).append(',')
                .append(num(h?.heightCm)).append(',')
                .append(num(h?.weightKg)).append(',')
                .append(num(h?.bmi)).append(',')
                .append(h?.systolic?.toString() ?: "").append(',')
                .append(h?.diastolic?.toString() ?: "").append(',')
                .append(num(h?.cholesterol)).append(',')
                .append(num(h?.hdl)).append(',')
                .append(num(h?.ldl)).append(',')
                .append(num(h?.triglycerides)).append(',')
                .append(num(h?.bloodSugar)).append(',')
                .append(esc(h?.medications?.joinToString(";") ?: "")).append(',')
                .append(esc(h?.medAllergies?.joinToString(";") ?: "")).append('\n')
        }
        return sb.toString()
    }

    /** CSV of the full measurement log, for bulk export. */
    fun healthLogCsv(measurements: List<Measurement>): String {
        val sb = StringBuilder("time,type,value,unit\n")
        measurements.sortedBy { it.timeMs }.forEach { m ->
            sb.append(RecordingMeta.isoFormat().format(Date(m.timeMs))).append(',')
                .append(m.type.name).append(',')
                .append("%.2f".format(Locale.US, m.value)).append(',')
                .append(m.type.unit).append('\n')
        }
        return sb.toString()
    }

    private fun writeCsv(file: File, fs: Int, raw: FloatArray, filtered: FloatArray) {
        file.bufferedWriter().use { w ->
            w.write("time_s,ecg_raw_mV,ecg_filtered_mV\n")
            for (i in raw.indices) {
                w.write(String.format(Locale.US, "%.4f,%.4f,%.4f\n", i.toDouble() / fs, raw[i], filtered[i]))
            }
        }
    }

    private fun writeWfdb(d: File, meta: RecordingMeta, raw: FloatArray, filtered: FloatArray) {
        val a = toAdu(raw)
        val b = toAdu(filtered)
        val bb = ByteBuffer.allocate(a.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (i in a.indices) {
            bb.putShort(a[i]); bb.putShort(b[i])
        }
        File(d, DAT).writeBytes(bb.array())

        val time = SimpleDateFormat("HH:mm:ss dd/MM/yyyy", Locale.US).apply { timeZone = TimeZone.getDefault() }
        fun checksum(s: ShortArray) = s.fold(0) { acc, v -> acc + v }.toShort()
        fun line(s: ShortArray, desc: String) =
            "$DAT 16 ${WFDB_GAIN.roundToInt()}(0)/mV 16 0 ${s.firstOrNull() ?: 0} ${checksum(s)} 0 $desc"
        val hea = buildString {
            append("ecg 2 ${meta.sampleRate} ${a.size} ${time.format(Date(meta.startedAtMillis))}\n")
            append(line(a, "ECG lead I raw")).append('\n')
            append(line(b, "ECG lead I filtered")).append('\n')
            append("# OpenEKG ${meta.appVersion}, KardiaMobile acoustic decode\n")
            append("# filtered signal: ${meta.filters} (zero-phase)\n")
            meta.heartRateBpm?.let { append("# heart rate: ${"%.1f".format(Locale.US, it)} bpm\n") }
        }
        File(d, HEA).writeText(hea)
    }

    private fun toAdu(x: FloatArray) = ShortArray(x.size) {
        (x[it] * WFDB_GAIN).roundToInt().coerceIn(-32767, 32767).toShort()
    }

    companion object {
        const val META = "meta.json"
        const val CSV = "ecg.csv"
        const val HEA = "ecg.hea"
        const val DAT = "ecg.dat"
        const val WAV = "audio.wav"
        const val WFDB_GAIN = 1000f // ADC units per mV
    }
}
