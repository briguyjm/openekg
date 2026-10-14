package org.openekg

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.openekg.data.Measurement
import org.openekg.data.MeasureType
import org.openekg.data.Profile
import org.openekg.data.ProfileStore
import org.openekg.data.RecordingMeta
import org.openekg.data.RecordingStore
import java.io.File

sealed interface Screen {
    data object Live : Screen
    data object Recordings : Screen
    data class Detail(val id: String) : Screen
    data class Annotate(val id: String, val afterRecording: Boolean = false) : Screen
    data object Insights : Screen
    data object Health : Screen
    data object Settings : Screen
    data object Lists : Screen
}

class EcgViewModel(app: Application) : AndroidViewModel(app) {
    val store = RecordingStore(app)
    private val settingsStore = SettingsStore(app)
    private val profileStore = ProfileStore(app)
    private val backupManager = org.openekg.data.BackupManager(app)
    val engine = EcgEngine(app, store, viewModelScope)

    private val _profile = MutableStateFlow(profileStore.loadProfile())
    val profile = _profile.asStateFlow()
    private val _measurements = MutableStateFlow(profileStore.loadMeasurements())
    val measurements = _measurements.asStateFlow()

    private val _settings = MutableStateFlow(settingsStore.load())
    val settings = _settings.asStateFlow()

    private val _recordings = MutableStateFlow<List<RecordingMeta>>(emptyList())
    val recordings = _recordings.asStateFlow()

    var screen by mutableStateOf<Screen>(Screen.Live)
        private set

    /** Most recently saved recording, for the "saved" banner on the live screen. */
    var lastSaved by mutableStateOf<String?>(null)
        private set

    /** Transient status for carrier auto-tuning, shown on the live screen. */
    var carrierMessage by mutableStateOf<String?>(null)
        private set

    private var foreground = false
    private var micGranted = false

    init {
        val s0 = _settings.value
        engine.setAutoStart(if (s0.autoStart) s0.durationSec else 0)
        Reminders.apply(app, s0.reminderEnabled, s0.reminderHour, s0.reminderMinute)
        refreshRecordings()
        viewModelScope.launch {
            engine.detectedCarrier.collect { f ->
                updateSettings(_settings.value.copy(carrierHz = f))
                carrierMessage = "Carrier set to ${f.toInt()} Hz"
            }
        }
        viewModelScope.launch {
            engine.saved.collect { id ->
                // Snapshot the current health profile onto the recording, as of now.
                withContext(Dispatchers.IO) {
                    val snap = profileStore.snapshot(_profile.value, _measurements.value)
                    if (!snap.isEmpty) runCatching { store.updateMeta(store.readMeta(id).copy(health = snap)) }
                }
                lastSaved = id
                refreshRecordings()
                if (_settings.value.questionnaireEnabled) navigate(Screen.Annotate(id, afterRecording = true))
            }
        }
    }

    fun updateProfile(p: Profile) {
        _profile.value = p
        viewModelScope.launch(Dispatchers.IO) { profileStore.saveProfile(p) }
    }

    fun addMeasurement(type: MeasureType, value: Double, timeMs: Long = System.currentTimeMillis()) {
        _measurements.value = (_measurements.value + Measurement(timeMs, type, value)).sortedBy { it.timeMs }
        viewModelScope.launch(Dispatchers.IO) { profileStore.saveMeasurements(_measurements.value) }
    }

    /** Add a blood-pressure reading as paired systolic/diastolic measurements sharing a timestamp. */
    fun addBloodPressure(systolic: Double, diastolic: Double, timeMs: Long = System.currentTimeMillis()) {
        _measurements.value = (_measurements.value +
            Measurement(timeMs, MeasureType.SYSTOLIC, systolic) +
            Measurement(timeMs, MeasureType.DIASTOLIC, diastolic)).sortedBy { it.timeMs }
        viewModelScope.launch(Dispatchers.IO) { profileStore.saveMeasurements(_measurements.value) }
    }

    /** Add a lipid panel; each non-null component is stored sharing a timestamp. */
    fun addCholesterol(total: Double?, hdl: Double?, ldl: Double?, triglycerides: Double?, timeMs: Long = System.currentTimeMillis()) {
        val add = buildList {
            total?.let { add(Measurement(timeMs, MeasureType.CHOLESTEROL, it)) }
            hdl?.let { add(Measurement(timeMs, MeasureType.HDL, it)) }
            ldl?.let { add(Measurement(timeMs, MeasureType.LDL, it)) }
            triglycerides?.let { add(Measurement(timeMs, MeasureType.TRIGLYCERIDES, it)) }
        }
        if (add.isEmpty()) return
        _measurements.value = (_measurements.value + add).sortedBy { it.timeMs }
        viewModelScope.launch(Dispatchers.IO) { profileStore.saveMeasurements(_measurements.value) }
    }

    fun deleteMeasurement(m: Measurement) {
        _measurements.value = _measurements.value.filterNot { it === m || (it.timeMs == m.timeMs && it.type == m.type && it.value == m.value) }
        viewModelScope.launch(Dispatchers.IO) { profileStore.saveMeasurements(_measurements.value) }
    }

    /** Set by Insights' "flagged" banner; History reads and clears it to open on the Flagged filter. */
    var historyFlaggedOnce = false

    fun openFlaggedHistory() {
        historyFlaggedOnce = true
        navigate(Screen.Recordings)
    }

    /** Tab that opened Settings, so back returns there. */
    private var settingsFrom: Screen = Screen.Live

    fun navigate(to: Screen) {
        if (to == Screen.Settings && screen != Screen.Lists) settingsFrom = screen
        screen = to
        if (to == Screen.Recordings || to == Screen.Insights) refreshRecordings()
        syncEngine()
    }

    fun back(): Boolean = when (val s = screen) {
        Screen.Live -> false
        is Screen.Detail -> { navigate(Screen.Recordings); true }
        is Screen.Annotate -> { navigate(if (s.afterRecording) Screen.Live else Screen.Detail(s.id)); true }
        Screen.Lists -> { navigate(Screen.Settings); true }
        Screen.Settings -> { navigate(settingsFrom); true }
        else -> { navigate(Screen.Live); true }
    }

    fun onForeground(fg: Boolean, granted: Boolean) {
        foreground = fg
        micGranted = granted
        syncEngine()
    }

    /** The microphone runs only while the live screen is visible. */
    private fun syncEngine() {
        val want = foreground && micGranted && screen == Screen.Live
        if (want && !engine.isRunning) engine.start(_settings.value)
        if (!want && engine.isRunning) engine.stop()
    }

    fun record(seconds: Int = _settings.value.durationSec, auto: Boolean = _settings.value.autoStart) {
        lastSaved = null
        engine.arm(seconds, auto)
    }

    fun autoDetectCarrier() {
        carrierMessage = "Finding carrier…"
        engine.calibrateCarrier()
    }

    /** Mark [id] as the baseline reference, or clear it when already the baseline. */
    fun toggleBaseline(id: String) {
        updateSettings(_settings.value.copy(baselineId = if (_settings.value.baselineId == id) "" else id))
    }

    fun updateSettings(s: AppSettings) {
        val old = _settings.value
        _settings.value = s
        settingsStore.save(s)
        engine.setAutoStart(if (s.autoStart) s.durationSec else 0)
        if (s.reminderEnabled != old.reminderEnabled || s.reminderHour != old.reminderHour || s.reminderMinute != old.reminderMinute) {
            Reminders.apply(getApplication(), s.reminderEnabled, s.reminderHour, s.reminderMinute)
        }
        if (engine.isRunning && s.decoderDiffers(old)) {
            engine.stop()
            syncEngine()
        }
    }

    fun refreshRecordings() {
        viewModelScope.launch {
            _recordings.value = withContext(Dispatchers.IO) { store.list() }
        }
    }

    suspend fun backup(out: java.io.OutputStream) = withContext(Dispatchers.IO) { backupManager.backup(out) }

    suspend fun restore(input: java.io.InputStream): Int {
        val n = withContext(Dispatchers.IO) { backupManager.restore(input) }
        _settings.value = settingsStore.load()
        _profile.value = withContext(Dispatchers.IO) { profileStore.loadProfile() }
        _measurements.value = withContext(Dispatchers.IO) { profileStore.loadMeasurements() }
        refreshRecordings()
        return n
    }

    suspend fun meta(id: String): RecordingMeta = withContext(Dispatchers.IO) { store.readMeta(id) }

    suspend fun load(id: String): Triple<RecordingMeta, FloatArray, FloatArray> = withContext(Dispatchers.IO) {
        val meta = store.readMeta(id)
        val (raw, filtered) = store.readSignals(id)
        Triple(meta, raw, filtered)
    }

    private val thumbCache = java.util.concurrent.ConcurrentHashMap<String, FloatArray>()

    /** A few seconds of filtered signal for the History list preview, cached per recording. */
    suspend fun thumbnail(id: String, fs: Int, seconds: Float = 3f): FloatArray = thumbCache[id] ?: withContext(Dispatchers.IO) {
        val f = store.readSignals(id).second
        val len = (seconds * fs).toInt()
        val start = if (f.size >= fs + len) fs else maxOf(0, f.size - len)   // skip the first second's filter settling
        f.copyOfRange(start, minOf(f.size, start + len)).also { thumbCache[id] = it }
    }

    suspend fun zip(id: String): File = withContext(Dispatchers.IO) { store.zip(id) }

    suspend fun pdf(id: String): File = withContext(Dispatchers.IO) {
        val meta = store.readMeta(id)
        val (_, filtered) = store.readSignals(id)
        org.openekg.data.PdfReport.build(getApplication(), meta, filtered,
            File(getApplication<Application>().cacheDir, "share"))
    }

    /** Save tags/notes/questionnaire onto an existing recording's meta.json. */
    fun saveAnnotations(id: String, tags: List<String>, notes: String, ratings: Map<String, Int>) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                val meta = store.readMeta(id).copy(tags = tags, notes = notes, ratings = ratings)
                store.updateMeta(meta)
            }
            refreshRecordings()
        }
    }

    /** All tags used across recordings, for suggestions in the editor. */
    fun knownTags(): List<String> =
        _recordings.value.flatMap { it.tags }.distinct().sorted()

    suspend fun bulkExport(ids: List<String>): File = withContext(Dispatchers.IO) { store.bulkExport(ids, _measurements.value) }

    suspend fun insightsPdf(metas: List<RecordingMeta>): File = withContext(Dispatchers.IO) {
        org.openekg.data.PdfReport.buildInsightsReport(getApplication(), metas,
            File(getApplication<Application>().cacheDir, "share"))
    }

    suspend fun bundlePdf(ids: List<String>): File = withContext(Dispatchers.IO) {
        val items = ids.map { val m = store.readMeta(it); m to store.readSignals(it).second }
        org.openekg.data.PdfReport.buildBundleReport(getApplication(), items,
            File(getApplication<Application>().cacheDir, "share"))
    }

    fun delete(id: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { store.delete(id) }
            if (lastSaved == id) lastSaved = null
            if (_settings.value.baselineId == id) updateSettings(_settings.value.copy(baselineId = ""))
            navigate(Screen.Recordings)
        }
    }

    override fun onCleared() {
        engine.stop()
    }
}
