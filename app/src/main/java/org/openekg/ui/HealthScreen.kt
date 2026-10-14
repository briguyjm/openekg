package org.openekg.ui

import android.app.DatePickerDialog
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import org.openekg.data.Insights
import org.openekg.ui.theme.LocalOekg
import org.openekg.ui.theme.MonoFamily
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import org.openekg.EcgViewModel
import org.openekg.data.Measurement
import org.openekg.data.MeasureType
import org.openekg.data.Profile
import org.openekg.data.ageYears
import org.openekg.data.MGDL_PER_MMOL_CHOL
import org.openekg.data.MGDL_PER_MMOL_GLUCOSE
import org.openekg.data.MGDL_PER_MMOL_TRIG
import org.openekg.data.bmiCategory
import org.openekg.data.bmiOf
import org.openekg.data.formatHeight
import org.openekg.data.formatLab
import org.openekg.data.formatWeight
import java.text.DateFormat
import java.util.Calendar
import java.util.Date
import kotlin.math.roundToInt

private const val LB_PER_KG = 2.2046226

@Composable
fun HealthScreen(vm: EcgViewModel) {
    val t = LocalOekg.current
    val profile by vm.profile.collectAsState()
    val measures by vm.measurements.collectAsState()
    val recordings by vm.recordings.collectAsState()
    val imperial = profile.imperial
    val lm = profile.labMetric
    var dialog by remember { mutableStateOf<MeasureType?>(null) }
    var editing by remember { mutableStateOf(false) }
    val restingHr = remember(recordings) { Insights.summarize(recordings).restingHr }

    fun latest(type: MeasureType) = measures.filter { it.type == type }.maxByOrNull { it.timeMs }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        OCard(Modifier.fillMaxWidth(), padding = PaddingValues(start = 16.dp, end = 8.dp, top = 16.dp, bottom = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(56.dp).clip(CircleShape).background(t.psoft), contentAlignment = Alignment.Center) {
                    Text(initials(profile.name), color = t.onPsoft, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(profile.name.ifBlank { "Add your name" }, fontSize = 20.sp, fontWeight = FontWeight.SemiBold,
                        color = if (profile.name.isBlank()) t.ink2 else t.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        profile.birthdateMs?.let { "${ageYears(it, System.currentTimeMillis())} years · born ${fmtDate(it)}" } ?: "Birthdate not set",
                        fontSize = 14.sp, color = t.ink2,
                    )
                }
                TextButton(onClick = { editing = true }) { Text("Edit", fontWeight = FontWeight.SemiBold, color = t.primary) }
            }
            Column(Modifier.padding(end = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FieldLabel("Sex")
                SegmentedFull(listOf("Female" to "Female", "Male" to "Male", "Other" to "Other"), profile.sex,
                    { s -> vm.updateProfile(profile.copy(sex = if (profile.sex == s) "" else s)) })
                Spacer(Modifier.height(4.dp))
                FieldLabel("Units")
                SegmentedFull(listOf(true to "US · lb, ft/in", false to "Metric · kg, cm"), imperial,
                    { vm.updateProfile(profile.copy(imperial = it)) })
                Spacer(Modifier.height(4.dp))
                FieldLabel("Lab units")
                SegmentedFull(listOf(false to "mg/dL", true to "mmol/L"), lm, { vm.updateProfile(profile.copy(labMetric = it)) })
            }
        }

        Row(Modifier.padding(start = 4.dp, end = 4.dp, top = 8.dp), verticalAlignment = Alignment.Bottom) {
            Text("Vitals", Modifier.weight(1f), fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Text("Tap to add a reading", fontSize = 13.sp, color = t.ink2)
        }
        val w = latest(MeasureType.WEIGHT); val h = latest(MeasureType.HEIGHT)
        val sys = latest(MeasureType.SYSTOLIC); val dia = latest(MeasureType.DIASTOLIC)
        val bs = latest(MeasureType.BLOOD_SUGAR)
        val bmi = bmiOf(h?.value, w?.value)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val (wv, wu) = splitUnit(w?.let { formatWeight(it.value, imperial) })
                StatTile("Weight", wv, Modifier.weight(1f), unit = wu, sub = w?.let { fmtShortDate(it.timeMs) } ?: "Tap to add") { dialog = MeasureType.WEIGHT }
                val (hv, hu) = splitUnit(h?.let { formatHeight(it.value, imperial) })
                StatTile("Height", hv, Modifier.weight(1f), unit = hu, sub = h?.let { fmtShortDate(it.timeMs) } ?: "Tap to add") { dialog = MeasureType.HEIGHT }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val cat = bmiCategory(bmi)
                StatTile("BMI", bmi?.let { "%.1f".format(it) } ?: "—", Modifier.weight(1f),
                    sub = if (bmi == null) "Needs height & weight" else "${cat.replaceFirstChar { it.uppercase() }} range",
                    subColor = if (cat == "normal") t.good else null)
                StatTile("Blood pressure", if (sys != null && dia != null) "${sys.value.roundToInt()}/${dia.value.roundToInt()}" else "—",
                    Modifier.weight(1f), unit = if (sys != null) "mmHg" else null,
                    sub = sys?.let { fmtShortDate(it.timeMs) } ?: "Tap to add") { dialog = MeasureType.SYSTOLIC }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val (bv, bu) = splitUnit(bs?.let { formatLab(it.value, lm, MGDL_PER_MMOL_GLUCOSE) })
                StatTile("Blood sugar", bv, Modifier.weight(1f), unit = bu, sub = bs?.let { fmtShortDate(it.timeMs) } ?: "Tap to add") { dialog = MeasureType.BLOOD_SUGAR }
                StatTile("Resting HR", restingHr?.let { "${it.roundToInt()}" } ?: "—", Modifier.weight(1f),
                    unit = restingHr?.let { "bpm" }, sub = "From your ECGs")
            }
            LipidTile(measures, lm) { dialog = MeasureType.CHOLESTEROL }
        }

        Spacer(Modifier.height(4.dp))
        MedicationsCard(profile.medications,
            onAdd = { vm.updateProfile(profile.copy(medications = (profile.medications + it).distinct())) },
            onRemove = { vm.updateProfile(profile.copy(medications = profile.medications - it)) })
        AllergiesCard(profile.medAllergies,
            onAdd = { vm.updateProfile(profile.copy(medAllergies = (profile.medAllergies + it).distinct())) },
            onRemove = { vm.updateProfile(profile.copy(medAllergies = profile.medAllergies - it)) })

        if (measures.isNotEmpty()) {
            OCard(Modifier.fillMaxWidth(), padding = PaddingValues(start = 16.dp, end = 4.dp, top = 14.dp, bottom = 8.dp)) {
                CardTitle("Reading history")
                Column {
                    measures.sortedByDescending { it.timeMs }.take(20).forEach { m ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("${m.type.label}: ${formatMeasure(m, imperial, lm)}", fontSize = 14.sp)
                                Text(fmtDate(m.timeMs), fontSize = 12.sp, color = t.ink2)
                            }
                            HeaderIcon(OIcons.Close, "Delete ${m.type.label} reading") { vm.deleteMeasurement(m) }
                        }
                    }
                }
            }
        }

        Text("Stored only on this device. Included in reports and exports as of each recording's time.",
            Modifier.padding(horizontal = 4.dp), fontSize = 12.sp, lineHeight = 17.sp, color = t.ink2)
    }

    if (editing) EditIdentityDialog(profile, onDismiss = { editing = false }, onSave = { vm.updateProfile(it); editing = false })
    dialog?.let { type -> AddMeasureDialog(type, imperial, lm, onDismiss = { dialog = null },
        onAddBp = { s, d -> vm.addBloodPressure(s, d); dialog = null },
        onAddCholesterol = { tc, hd, ld, tg -> vm.addCholesterol(tc, hd, ld, tg); dialog = null },
        onAdd = { v -> vm.addMeasurement(type, v); dialog = null }) }
}

private fun initials(name: String): String =
    name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.take(2).joinToString("") { it.first().uppercase() }.ifEmpty { "?" }

/** "178 lb" -> ("178", "lb"); values without a trailing unit come back whole. */
private fun splitUnit(s: String?): Pair<String, String?> {
    if (s == null) return "—" to null
    val i = s.lastIndexOf(' ')
    return if (i > 0) s.substring(0, i) to s.substring(i + 1) else s to null
}

@Composable
private fun LipidTile(measures: List<Measurement>, labMetric: Boolean, onClick: () -> Unit) {
    val t = LocalOekg.current
    fun latest(type: MeasureType) = measures.filter { it.type == type }.maxByOrNull { it.timeMs }
    val parts = listOf(
        Triple("Total", latest(MeasureType.CHOLESTEROL), MGDL_PER_MMOL_CHOL),
        Triple("HDL", latest(MeasureType.HDL), MGDL_PER_MMOL_CHOL),
        Triple("LDL", latest(MeasureType.LDL), MGDL_PER_MMOL_CHOL),
        Triple("Trig.", latest(MeasureType.TRIGLYCERIDES), MGDL_PER_MMOL_TRIG),
    )
    val newest = parts.mapNotNull { it.second }.maxByOrNull { it.timeMs }
    Surface(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp), color = t.surface, border = BorderStroke(1.dp, t.line),
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row {
                Text("Cholesterol · ${if (labMetric) "mmol/L" else "mg/dL"}", Modifier.weight(1f), fontSize = 12.sp, color = t.ink2)
                Text(newest?.let { fmtShortDate(it.timeMs) } ?: "Tap to add", fontSize = 12.sp, color = t.ink2)
            }
            Row {
                parts.forEach { (label, m, factor) ->
                    Column(Modifier.weight(1f)) {
                        Text(m?.let { splitUnit(formatLab(it.value, labMetric, factor)).first } ?: "—",
                            fontFamily = MonoFamily, fontSize = 20.sp, fontWeight = FontWeight.Medium)
                        Text(label, fontSize = 12.sp, color = t.ink2)
                    }
                }
            }
        }
    }
}

@Composable
private fun MedicationsCard(items: List<String>, onAdd: (String) -> Unit, onRemove: (String) -> Unit) {
    val t = LocalOekg.current
    var text by remember { mutableStateOf("") }
    OCard(Modifier.fillMaxWidth(), padding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 16.dp)) {
        CardTitle("Medications")
        Column {
            items.forEach { med ->
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(med, Modifier.weight(1f), fontSize = 15.sp)
                    HeaderIcon(OIcons.Close, "Remove $med") { onRemove(med) }
                }
                HorizontalDivider(color = t.line)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(text, { text = it }, placeholder = { Text("Add medication") }, singleLine = true,
                shape = RoundedCornerShape(10.dp), colors = fieldColors(), modifier = Modifier.weight(1f))
            OutlinePillButton("Add", { val v = text.trim(); if (v.isNotEmpty()) onAdd(v); text = "" }, height = 44.dp,
                enabled = text.isNotBlank())
        }
    }
}

@Composable
private fun AllergiesCard(items: List<String>, onAdd: (String) -> Unit, onRemove: (String) -> Unit) {
    var adding by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf("") }
    fun commit() { val v = text.trim(); if (v.isNotEmpty()) onAdd(v); text = ""; adding = false }
    OCard(Modifier.fillMaxWidth()) {
        CardTitle("Medication allergies")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items.forEach { a -> ToggleChip(a, on = true, onClick = { onRemove(a) }, trailingClose = true) }
            if (!adding) AddChip("Add") { adding = true }
        }
        if (adding) {
            OutlinedTextField(text, { text = it }, placeholder = { Text("Allergy") }, singleLine = true,
                shape = RoundedCornerShape(10.dp), colors = fieldColors(),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { commit() }),
                trailingIcon = { TextButton(onClick = { commit() }) { Text("Add", fontWeight = FontWeight.SemiBold) } },
                modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun EditIdentityDialog(profile: Profile, onDismiss: () -> Unit, onSave: (Profile) -> Unit) {
    val context = LocalContext.current
    var name by remember { mutableStateOf(profile.name) }
    var birth by remember { mutableStateOf(profile.birthdateMs) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit profile") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Birthdate", Modifier.weight(1f))
                    TextButton(onClick = {
                        val cal = Calendar.getInstance().apply { birth?.let { timeInMillis = it } }
                        DatePickerDialog(context, { _, y, m, day ->
                            birth = Calendar.getInstance().apply { set(y, m, day, 0, 0, 0) }.timeInMillis
                        }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show()
                    }) { Text(birth?.let { fmtDate(it) } ?: "Set") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(profile.copy(name = name.trim(), birthdateMs = birth)) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun AddMeasureDialog(type: MeasureType, imperial: Boolean, labMetric: Boolean, onDismiss: () -> Unit,
                            onAddBp: (Double, Double) -> Unit, onAddCholesterol: (Double?, Double?, Double?, Double?) -> Unit, onAdd: (Double) -> Unit) {
    val lu = if (labMetric) "mmol/L" else "mg/dL"
    fun chol(v: Double?) = v?.let { if (labMetric) it * MGDL_PER_MMOL_CHOL else it }
    fun trig(v: Double?) = v?.let { if (labMetric) it * MGDL_PER_MMOL_TRIG else it }
    fun glucose(v: Double?) = v?.let { if (labMetric) it * MGDL_PER_MMOL_GLUCOSE else it }
    var a by remember { mutableStateOf("") }
    var b by remember { mutableStateOf("") }
    var cc by remember { mutableStateOf("") }
    var dd by remember { mutableStateOf("") }
    val bp = type == MeasureType.SYSTOLIC
    val chol = type == MeasureType.CHOLESTEROL
    val height = type == MeasureType.HEIGHT
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add ${if (bp) "blood pressure" else if (chol) "cholesterol" else type.label.lowercase()}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    bp -> {
                        NumField(a, { a = it }, "Systolic (mmHg)")
                        NumField(b, { b = it }, "Diastolic (mmHg)")
                    }
                    chol -> {
                        Text("All fields optional ($lu).", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        NumField(a, { a = it }, "Total")
                        NumField(b, { b = it }, "HDL")
                        NumField(cc, { cc = it }, "LDL")
                        NumField(dd, { dd = it }, "Triglycerides")
                    }
                    type == MeasureType.BLOOD_SUGAR -> NumField(a, { a = it }, "Blood sugar ($lu)")
                    height && imperial -> {
                        NumField(a, { a = it }, "Feet")
                        NumField(b, { b = it }, "Inches")
                    }
                    else -> NumField(a, { a = it }, fieldLabel(type, imperial))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val av = a.toDoubleOrNull(); val bv = b.toDoubleOrNull(); val cv = cc.toDoubleOrNull(); val dv = dd.toDoubleOrNull()
                when {
                    bp -> if (av != null && bv != null) onAddBp(av, bv)
                    chol -> if (av != null || bv != null || cv != null || dv != null) onAddCholesterol(chol(av), chol(bv), chol(cv), trig(dv))
                    type == MeasureType.BLOOD_SUGAR -> glucose(av)?.let { onAdd(it) }
                    height && imperial -> if (av != null) onAdd(((av * 12) + (bv ?: 0.0)) * 2.54)   // ft/in -> cm
                    height -> if (av != null) onAdd(av)                                             // cm
                    type == MeasureType.WEIGHT && imperial -> if (av != null) onAdd(av / LB_PER_KG) // lb -> kg
                    else -> if (av != null) onAdd(av)
                }
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun NumField(value: String, onChange: (String) -> Unit, label: String) =
    OutlinedTextField(value, onChange, label = { Text(label) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())

private fun fieldLabel(type: MeasureType, imperial: Boolean) = when (type) {
    MeasureType.WEIGHT -> if (imperial) "Weight (lb)" else "Weight (kg)"
    MeasureType.HEIGHT -> "Height (cm)"
    else -> "${type.label} (${type.unit})"
}

private fun formatMeasure(m: Measurement, imperial: Boolean, labMetric: Boolean) = when (m.type) {
    MeasureType.WEIGHT -> formatWeight(m.value, imperial)
    MeasureType.HEIGHT -> formatHeight(m.value, imperial)
    MeasureType.CHOLESTEROL, MeasureType.HDL, MeasureType.LDL -> formatLab(m.value, labMetric, MGDL_PER_MMOL_CHOL)
    MeasureType.TRIGLYCERIDES -> formatLab(m.value, labMetric, MGDL_PER_MMOL_TRIG)
    MeasureType.BLOOD_SUGAR -> formatLab(m.value, labMetric, MGDL_PER_MMOL_GLUCOSE)
    else -> "${m.value.roundToInt()} ${m.type.unit}"
}

private fun fmtDate(ms: Long) = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(ms))
private fun fmtShortDate(ms: Long): String = java.text.SimpleDateFormat("MMM d", java.util.Locale.getDefault()).format(Date(ms))
