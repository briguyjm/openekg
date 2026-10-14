package org.openekg.ui

import android.app.DatePickerDialog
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
    val profile by vm.profile.collectAsState()
    val measures by vm.measurements.collectAsState()
    val imperial = profile.imperial
    var dialog by remember { mutableStateOf<MeasureType?>(null) }
    val context = LocalContext.current

    fun latest(t: MeasureType) = measures.filter { it.type == t }.maxByOrNull { it.timeMs }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Section("Profile")
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(profile.name, { vm.updateProfile(profile.copy(name = it)) },
                    label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Birthdate", Modifier.weight(1f))
                    val age = profile.birthdateMs?.let { ageYears(it, System.currentTimeMillis()) }
                    TextButton(onClick = {
                        val cal = Calendar.getInstance().apply { profile.birthdateMs?.let { timeInMillis = it } }
                        DatePickerDialog(context, { _, y, m, day ->
                            val c = Calendar.getInstance().apply { set(y, m, day, 0, 0, 0) }
                            vm.updateProfile(profile.copy(birthdateMs = c.timeInMillis))
                        }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show()
                    }) {
                        Text(profile.birthdateMs?.let { "${fmtDate(it)}  (age $age)" } ?: "Set")
                    }
                }
                Text("Sex", style = MaterialTheme.typography.bodyMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Female", "Male", "Other").forEach { s ->
                        FilterChip(selected = profile.sex == s, onClick = { vm.updateProfile(profile.copy(sex = if (profile.sex == s) "" else s)) }, label = { Text(s) })
                    }
                }
                Text("Body units", style = MaterialTheme.typography.bodyMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = imperial, onClick = { vm.updateProfile(profile.copy(imperial = true)) }, label = { Text("US (lb, ft/in)") })
                    FilterChip(selected = !imperial, onClick = { vm.updateProfile(profile.copy(imperial = false)) }, label = { Text("Metric (kg, cm)") })
                }
                Text("Lab units", style = MaterialTheme.typography.bodyMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = !profile.labMetric, onClick = { vm.updateProfile(profile.copy(labMetric = false)) }, label = { Text("mg/dL") })
                    FilterChip(selected = profile.labMetric, onClick = { vm.updateProfile(profile.copy(labMetric = true)) }, label = { Text("mmol/L") })
                }
            }
        }

        Section("Vitals")
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val h = latest(MeasureType.HEIGHT); val w = latest(MeasureType.WEIGHT)
                VitalRow("Height", h?.let { formatHeight(it.value, imperial) }, h?.timeMs) { dialog = MeasureType.HEIGHT }
                VitalRow("Weight", w?.let { formatWeight(it.value, imperial) }, w?.timeMs) { dialog = MeasureType.WEIGHT }
                val bmi = bmiOf(h?.value, w?.value)
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("BMI", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    Text(bmi?.let { "%.1f  (%s)".format(it, bmiCategory(it)) } ?: "—",
                        fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                }
                val sys = latest(MeasureType.SYSTOLIC); val dia = latest(MeasureType.DIASTOLIC)
                VitalRow("Blood pressure", if (sys != null && dia != null) "${sys.value.roundToInt()}/${dia.value.roundToInt()} mmHg" else null,
                    sys?.timeMs) { dialog = MeasureType.SYSTOLIC }
                val lm = profile.labMetric
                val total = latest(MeasureType.CHOLESTEROL); val hdl = latest(MeasureType.HDL)
                val ldl = latest(MeasureType.LDL); val trig = latest(MeasureType.TRIGLYCERIDES)
                val cholText = listOfNotNull(
                    total?.let { "total " + formatLab(it.value, lm, MGDL_PER_MMOL_CHOL) },
                    hdl?.let { "HDL " + formatLab(it.value, lm, MGDL_PER_MMOL_CHOL) },
                    ldl?.let { "LDL " + formatLab(it.value, lm, MGDL_PER_MMOL_CHOL) },
                    trig?.let { "trig " + formatLab(it.value, lm, MGDL_PER_MMOL_TRIG) },
                ).joinToString(" · ").ifEmpty { null }
                VitalRow("Lipid panel", cholText, listOfNotNull(total, hdl, ldl, trig).maxByOrNull { it.timeMs }?.timeMs) { dialog = MeasureType.CHOLESTEROL }
                val bs = latest(MeasureType.BLOOD_SUGAR)
                VitalRow("Blood sugar", bs?.let { formatLab(it.value, lm, MGDL_PER_MMOL_GLUCOSE) }, bs?.timeMs) { dialog = MeasureType.BLOOD_SUGAR }
            }
        }

        EditableList("Medications", profile.medications,
            onAdd = { vm.updateProfile(profile.copy(medications = (profile.medications + it).distinct())) },
            onRemove = { vm.updateProfile(profile.copy(medications = profile.medications - it)) })
        EditableList("Medication allergies", profile.medAllergies,
            onAdd = { vm.updateProfile(profile.copy(medAllergies = (profile.medAllergies + it).distinct())) },
            onRemove = { vm.updateProfile(profile.copy(medAllergies = profile.medAllergies - it)) })

        if (measures.isNotEmpty()) {
            Section("History")
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    measures.sortedByDescending { it.timeMs }.take(20).forEach { m ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("${fmtDate(m.timeMs)}  ${m.type.label}: ${formatMeasure(m, imperial, profile.labMetric)}",
                                Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                            TextButton(onClick = { vm.deleteMeasurement(m) }) { Text("✕") }
                        }
                    }
                }
            }
        }

        Text("Stored only on this device. Included in reports and exports as of each recording's time.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }

    dialog?.let { type -> AddMeasureDialog(type, imperial, profile.labMetric, onDismiss = { dialog = null },
        onAddBp = { s, d -> vm.addBloodPressure(s, d); dialog = null },
        onAddCholesterol = { t, h, l, g -> vm.addCholesterol(t, h, l, g); dialog = null },
        onAdd = { v -> vm.addMeasurement(type, v); dialog = null }) }
}

@Composable
private fun Section(t: String) = Text(t, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)

@Composable
private fun VitalRow(label: String, value: String?, timeMs: Long?, onAdd: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            if (value != null && timeMs != null)
                Text("$value · ${fmtDate(timeMs)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            else Text("Not recorded", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        OutlinedButton(onClick = onAdd) { Text("Add") }
    }
}

@Composable
private fun EditableList(title: String, items: List<String>, onAdd: (String) -> Unit, onRemove: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    Section(title)
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (items.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items.forEach { InputChip(selected = true, onClick = { onRemove(it) }, label = { Text(it) }, trailingIcon = { Text("✕") }) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(text, { text = it }, label = { Text("Add") }, singleLine = true, modifier = Modifier.weight(1f))
                OutlinedButton(onClick = { val t = text.trim(); if (t.isNotEmpty()) onAdd(t); text = "" }, enabled = text.isNotBlank()) { Text("Add") }
            }
        }
    }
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
