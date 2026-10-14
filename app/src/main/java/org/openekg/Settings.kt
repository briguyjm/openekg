package org.openekg

import android.content.Context
import androidx.core.content.edit
import org.json.JSONArray
import org.openekg.audio.MicSource
import org.openekg.dsp.EcgFilterSpec

data class AppSettings(
    val carrierHz: Double = 19_000.0,
    val hzPerMv: Double = 200.0,
    val autoPolarity: Boolean = true,
    val invert: Boolean = false,
    val mainsHz: Int = 60,
    val lowpassHz: Double = 40.0,
    val durationSec: Int = 30,
    val autoStart: Boolean = true,
    val leadOffPause: Boolean = true,
    val saveAudio: Boolean = true,
    val micSource: MicSource = MicSource.AUTO,
    val questionnaireEnabled: Boolean = true,
    /** 1..5 questions prompted after a recording; user-editable, custom items allowed. */
    val questionnaireItems: List<String> = DEFAULT_QUESTIONS,
    /** User-managed tag suggestions shown in the annotate editor. */
    val customTags: List<String> = emptyList(),
    val bradyBpm: Int = 50,
    val tachyBpm: Int = 100,
    val afibSensitivity: String = "Conservative",   // Off / Conservative / Balanced / Sensitive
    val reminderEnabled: Boolean = false,
    val reminderHour: Int = 9,
    val reminderMinute: Int = 0,
    val appLock: Boolean = false,
    /** Recording id marked as the baseline reference, or empty for none. */
    val baselineId: String = "",
    /** "System", "Light" or "Dark". */
    val theme: String = "System",
) {
    val filterSpec get() = EcgFilterSpec(highpassHz = 0.5, mainsHz = mainsHz, lowpassHz = lowpassHz)

    /** True if a change requires restarting capture/demodulation. */
    fun decoderDiffers(o: AppSettings) =
        carrierHz != o.carrierHz || hzPerMv != o.hzPerMv || invert != o.invert ||
            autoPolarity != o.autoPolarity ||
            micSource != o.micSource || mainsHz != o.mainsHz || lowpassHz != o.lowpassHz

    companion object {
        val DEFAULT_QUESTIONS = listOf("Stress", "Tiredness", "Activity", "Mood", "Caffeine")
    }
}

class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    fun load(): AppSettings {
        val d = AppSettings()
        return AppSettings(
            carrierHz = prefs.getFloat("carrierHz", d.carrierHz.toFloat()).toDouble(),
            hzPerMv = prefs.getFloat("hzPerMv", d.hzPerMv.toFloat()).toDouble(),
            autoPolarity = prefs.getBoolean("autoPolarity", d.autoPolarity),
            invert = prefs.getBoolean("invert", d.invert),
            mainsHz = prefs.getInt("mainsHz", d.mainsHz),
            lowpassHz = prefs.getFloat("lowpassHz", d.lowpassHz.toFloat()).toDouble(),
            durationSec = prefs.getInt("durationSec", d.durationSec),
            autoStart = prefs.getBoolean("autoStart", d.autoStart),
            leadOffPause = prefs.getBoolean("leadOffPause", d.leadOffPause),
            saveAudio = prefs.getBoolean("saveAudio", d.saveAudio),
            micSource = runCatching { MicSource.valueOf(prefs.getString("micSource", null)!!) }
                .getOrDefault(d.micSource),
            questionnaireEnabled = prefs.getBoolean("questionnaireEnabled", d.questionnaireEnabled),
            questionnaireItems = runCatching {
                val a = JSONArray(prefs.getString("questionnaireItems", null)!!)
                List(a.length()) { a.getString(it) }
            }.getOrDefault(d.questionnaireItems),
            customTags = runCatching {
                val a = JSONArray(prefs.getString("customTags", null)!!)
                List(a.length()) { a.getString(it) }
            }.getOrDefault(d.customTags),
            bradyBpm = prefs.getInt("bradyBpm", d.bradyBpm),
            tachyBpm = prefs.getInt("tachyBpm", d.tachyBpm),
            afibSensitivity = prefs.getString("afibSensitivity", null) ?: d.afibSensitivity,
            reminderEnabled = prefs.getBoolean("reminderEnabled", d.reminderEnabled),
            reminderHour = prefs.getInt("reminderHour", d.reminderHour),
            reminderMinute = prefs.getInt("reminderMinute", d.reminderMinute),
            appLock = prefs.getBoolean("appLock", d.appLock),
            baselineId = prefs.getString("baselineId", null) ?: d.baselineId,
            theme = prefs.getString("theme", null) ?: d.theme,
        )
    }

    fun save(s: AppSettings) = prefs.edit {
        putFloat("carrierHz", s.carrierHz.toFloat())
        putFloat("hzPerMv", s.hzPerMv.toFloat())
        putBoolean("autoPolarity", s.autoPolarity)
        putBoolean("invert", s.invert)
        putInt("mainsHz", s.mainsHz)
        putFloat("lowpassHz", s.lowpassHz.toFloat())
        putInt("durationSec", s.durationSec)
        putBoolean("autoStart", s.autoStart)
        putBoolean("leadOffPause", s.leadOffPause)
        putBoolean("saveAudio", s.saveAudio)
        putString("micSource", s.micSource.name)
        putBoolean("questionnaireEnabled", s.questionnaireEnabled)
        putString("questionnaireItems", JSONArray(s.questionnaireItems).toString())
        putString("customTags", JSONArray(s.customTags).toString())
        putInt("bradyBpm", s.bradyBpm)
        putInt("tachyBpm", s.tachyBpm)
        putString("afibSensitivity", s.afibSensitivity)
        putBoolean("reminderEnabled", s.reminderEnabled)
        putInt("reminderHour", s.reminderHour)
        putInt("reminderMinute", s.reminderMinute)
        putBoolean("appLock", s.appLock)
        putString("baselineId", s.baselineId)
        putString("theme", s.theme)
    }
}
