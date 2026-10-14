package org.openekg.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Calendar
import kotlin.math.roundToInt

/** Identity and current medication/allergy lists; changes rarely. Stored as a singleton. */
data class Profile(
    val name: String = "",
    val birthdateMs: Long? = null,
    val sex: String = "",                       // "Female" | "Male" | "Other" | ""
    val medications: List<String> = emptyList(),
    val medAllergies: List<String> = emptyList(),
    val imperial: Boolean = true,               // weight in lb, height in inches, else kg/cm
    val labMetric: Boolean = false,             // cholesterol/triglycerides/glucose in mmol/L vs mg/dL
) {
    fun toJson() = JSONObject().apply {
        put("name", name)
        put("birthdate_ms", birthdateMs ?: JSONObject.NULL)
        put("sex", sex)
        put("medications", JSONArray(medications))
        put("med_allergies", JSONArray(medAllergies))
        put("imperial", imperial)
        put("lab_metric", labMetric)
    }

    companion object {
        fun fromJson(o: JSONObject) = Profile(
            name = o.optString("name", ""),
            birthdateMs = if (o.isNull("birthdate_ms")) null else o.optLong("birthdate_ms"),
            sex = o.optString("sex", ""),
            medications = o.optJSONArray("medications").toStringList(),
            medAllergies = o.optJSONArray("med_allergies").toStringList(),
            imperial = o.optBoolean("imperial", true),
            labMetric = o.optBoolean("lab_metric", false),
        )
    }
}

// Lab-value unit conversion (stored canonical mg/dL).
const val MGDL_PER_MMOL_CHOL = 38.67      // total / HDL / LDL cholesterol
const val MGDL_PER_MMOL_TRIG = 88.57      // triglycerides
const val MGDL_PER_MMOL_GLUCOSE = 18.0    // blood glucose

fun formatLab(mgdl: Double, metric: Boolean, factor: Double): String =
    if (metric) "%.1f mmol/L".format(mgdl / factor) else "${mgdl.roundToInt()} mg/dL"

/** A tracked vital. Values are stored canonical: cm, kg, mmHg, mg/dL. */
enum class MeasureType(val label: String, val unit: String) {
    HEIGHT("Height", "cm"),
    WEIGHT("Weight", "kg"),
    SYSTOLIC("Systolic", "mmHg"),
    DIASTOLIC("Diastolic", "mmHg"),
    CHOLESTEROL("Total cholesterol", "mg/dL"),
    HDL("HDL cholesterol", "mg/dL"),
    LDL("LDL cholesterol", "mg/dL"),
    TRIGLYCERIDES("Triglycerides", "mg/dL"),
    BLOOD_SUGAR("Blood sugar", "mg/dL"),
}

data class Measurement(val timeMs: Long, val type: MeasureType, val value: Double) {
    fun toJson() = JSONObject().apply { put("t", timeMs); put("type", type.name); put("value", value) }
    companion object {
        fun fromJson(o: JSONObject) = runCatching {
            Measurement(o.getLong("t"), MeasureType.valueOf(o.getString("type")), o.getDouble("value"))
        }.getOrNull()
    }
}

/** Point-in-time copy of the profile + latest vitals, stored on each recording. */
data class HealthSnapshot(
    val ageYears: Int?,
    val sex: String?,
    val heightCm: Double?,
    val weightKg: Double?,
    val bmi: Double?,
    val systolic: Int?,
    val diastolic: Int?,
    val cholesterol: Double?,
    val hdl: Double?,
    val ldl: Double?,
    val triglycerides: Double?,
    val bloodSugar: Double?,
    val medications: List<String>,
    val medAllergies: List<String>,
    val imperial: Boolean = true,
    val labMetric: Boolean = false,
) {
    val isEmpty get() = ageYears == null && sex.isNullOrBlank() && heightCm == null && weightKg == null &&
        bmi == null && systolic == null && cholesterol == null && hdl == null && ldl == null &&
        triglycerides == null && bloodSugar == null && medications.isEmpty() && medAllergies.isEmpty()

    fun toJson() = JSONObject().apply {
        put("age_years", ageYears ?: JSONObject.NULL)
        put("sex", sex ?: JSONObject.NULL)
        put("height_cm", heightCm ?: JSONObject.NULL)
        put("weight_kg", weightKg ?: JSONObject.NULL)
        put("bmi", bmi ?: JSONObject.NULL)
        put("systolic", systolic ?: JSONObject.NULL)
        put("diastolic", diastolic ?: JSONObject.NULL)
        put("cholesterol_mgdl", cholesterol ?: JSONObject.NULL)
        put("hdl_mgdl", hdl ?: JSONObject.NULL)
        put("ldl_mgdl", ldl ?: JSONObject.NULL)
        put("triglycerides_mgdl", triglycerides ?: JSONObject.NULL)
        put("blood_sugar_mgdl", bloodSugar ?: JSONObject.NULL)
        put("medications", JSONArray(medications))
        put("med_allergies", JSONArray(medAllergies))
        put("imperial", imperial)
        put("lab_metric", labMetric)
    }

    companion object {
        fun fromJson(o: JSONObject?) = o?.let {
            HealthSnapshot(
                ageYears = it.optIntOrNull("age_years"),
                sex = if (it.isNull("sex")) null else it.optString("sex"),
                heightCm = it.optDoubleOrNull("height_cm"),
                weightKg = it.optDoubleOrNull("weight_kg"),
                bmi = it.optDoubleOrNull("bmi"),
                systolic = it.optIntOrNull("systolic"),
                diastolic = it.optIntOrNull("diastolic"),
                cholesterol = it.optDoubleOrNull("cholesterol_mgdl"),
                hdl = it.optDoubleOrNull("hdl_mgdl"),
                ldl = it.optDoubleOrNull("ldl_mgdl"),
                triglycerides = it.optDoubleOrNull("triglycerides_mgdl"),
                bloodSugar = it.optDoubleOrNull("blood_sugar_mgdl"),
                medications = it.optJSONArray("medications").toStringList(),
                medAllergies = it.optJSONArray("med_allergies").toStringList(),
                imperial = it.optBoolean("imperial", true),
                labMetric = it.optBoolean("lab_metric", false),
            )
        }
    }
}

fun bmiOf(heightCm: Double?, weightKg: Double?): Double? {
    if (heightCm == null || weightKg == null || heightCm <= 0) return null
    val m = heightCm / 100.0
    return weightKg / (m * m)
}

fun bmiCategory(bmi: Double?): String = when {
    bmi == null -> ""
    bmi < 18.5 -> "underweight"
    bmi < 25 -> "normal"
    bmi < 30 -> "overweight"
    else -> "obese"
}

/** Persists the profile and the measurement log as JSON in the app's private files dir. */
class ProfileStore(context: Context) {
    private val dir = File(context.filesDir, "health").apply { mkdirs() }
    private val profileFile = File(dir, "profile.json")
    private val measuresFile = File(dir, "measurements.json")

    fun loadProfile(): Profile =
        runCatching { Profile.fromJson(JSONObject(profileFile.readText())) }.getOrDefault(Profile())

    fun saveProfile(p: Profile) = profileFile.writeText(p.toJson().toString(2))

    fun loadMeasurements(): List<Measurement> = runCatching {
        val a = JSONArray(measuresFile.readText())
        (0 until a.length()).mapNotNull { Measurement.fromJson(a.getJSONObject(it)) }
    }.getOrDefault(emptyList()).sortedBy { it.timeMs }

    fun saveMeasurements(list: List<Measurement>) =
        measuresFile.writeText(JSONArray(list.map { it.toJson() }).toString())

    fun snapshot(profile: Profile, measurements: List<Measurement>, atMs: Long = System.currentTimeMillis()) =
        healthSnapshot(profile, measurements, atMs)
}

/** Latest value of [type] at or before [atMs]. */
fun latestMeasure(list: List<Measurement>, type: MeasureType, atMs: Long = Long.MAX_VALUE): Double? =
    list.filter { it.type == type && it.timeMs <= atMs }.maxByOrNull { it.timeMs }?.value

/** Point-in-time snapshot from [profile] and the latest of each measurement. Pure. */
fun healthSnapshot(profile: Profile, measurements: List<Measurement>, atMs: Long = System.currentTimeMillis()): HealthSnapshot {
    val h = latestMeasure(measurements, MeasureType.HEIGHT, atMs)
    val w = latestMeasure(measurements, MeasureType.WEIGHT, atMs)
    return HealthSnapshot(
        ageYears = profile.birthdateMs?.let { ageYears(it, atMs) },
        sex = profile.sex.ifBlank { null },
        heightCm = h, weightKg = w, bmi = bmiOf(h, w),
        systolic = latestMeasure(measurements, MeasureType.SYSTOLIC, atMs)?.toInt(),
        diastolic = latestMeasure(measurements, MeasureType.DIASTOLIC, atMs)?.toInt(),
        cholesterol = latestMeasure(measurements, MeasureType.CHOLESTEROL, atMs),
        hdl = latestMeasure(measurements, MeasureType.HDL, atMs),
        ldl = latestMeasure(measurements, MeasureType.LDL, atMs),
        triglycerides = latestMeasure(measurements, MeasureType.TRIGLYCERIDES, atMs),
        bloodSugar = latestMeasure(measurements, MeasureType.BLOOD_SUGAR, atMs),
        medications = profile.medications,
        medAllergies = profile.medAllergies,
        imperial = profile.imperial,
        labMetric = profile.labMetric,
    )
}

private const val LB_PER_KG = 2.2046226

fun formatWeight(kg: Double, imperial: Boolean): String =
    if (imperial) "${(kg * LB_PER_KG).roundToInt()} lb" else "%.1f kg".format(kg)

fun formatHeight(cm: Double, imperial: Boolean): String {
    if (!imperial) return "${cm.roundToInt()} cm"
    val totalIn = (cm / 2.54).roundToInt()
    return "${totalIn / 12}'${totalIn % 12}\""
}

/** One-line patient summary for reports, in the snapshot's units. */
fun HealthSnapshot.summaryLine(): String = buildList {
    ageYears?.let { add("age $it") }
    sex?.takeIf { it.isNotBlank() }?.let { add(it.lowercase()) }
    heightCm?.let { add(formatHeight(it, imperial)) }
    weightKg?.let { add(formatWeight(it, imperial)) }
    bmi?.let { add("BMI %.1f (%s)".format(it, bmiCategory(it))) }
    if (systolic != null && diastolic != null) add("BP $systolic/$diastolic")
    cholesterol?.let { add("total chol " + formatLab(it, labMetric, MGDL_PER_MMOL_CHOL)) }
    hdl?.let { add("HDL " + formatLab(it, labMetric, MGDL_PER_MMOL_CHOL)) }
    ldl?.let { add("LDL " + formatLab(it, labMetric, MGDL_PER_MMOL_CHOL)) }
    triglycerides?.let { add("trig " + formatLab(it, labMetric, MGDL_PER_MMOL_TRIG)) }
    bloodSugar?.let { add("glucose " + formatLab(it, labMetric, MGDL_PER_MMOL_GLUCOSE)) }
}.joinToString(" · ")

fun ageYears(birthMs: Long, atMs: Long): Int {
    val b = Calendar.getInstance().apply { timeInMillis = birthMs }
    val n = Calendar.getInstance().apply { timeInMillis = atMs }
    var age = n.get(Calendar.YEAR) - b.get(Calendar.YEAR)
    if (n.get(Calendar.DAY_OF_YEAR) < b.get(Calendar.DAY_OF_YEAR)) age--
    return age.coerceAtLeast(0)
}

private fun JSONArray?.toStringList(): List<String> =
    if (this == null) emptyList() else (0 until length()).map { getString(it) }
private fun JSONObject.optIntOrNull(k: String): Int? = if (isNull(k)) null else optInt(k)
private fun JSONObject.optDoubleOrNull(k: String): Double? = if (isNull(k)) null else optDouble(k)
