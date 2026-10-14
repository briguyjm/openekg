package org.openekg.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.openekg.EcgViewModel
import org.openekg.Screen
import org.openekg.data.RecordingMeta
import org.openekg.ui.theme.LocalEcgColors
import org.openekg.ui.theme.LocalOekg
import org.openekg.ui.theme.MonoFamily
import kotlin.math.roundToInt

@Composable
fun AnnotateScreen(vm: EcgViewModel, id: String, afterRecording: Boolean) {
    val t = LocalOekg.current
    val settings by vm.settings.collectAsState()
    var meta by remember(id) { mutableStateOf<RecordingMeta?>(null) }
    val tags = remember(id) { mutableStateListOf<String>() }
    // Every chip shown, in a stable order so toggling a tag doesn't reshuffle the row.
    val chipOrder = remember(id) { mutableStateListOf<String>() }
    val ratings = remember(id) { mutableStateMapOf<String, Int>() }
    var notes by remember(id) { mutableStateOf("") }
    var addingTag by remember(id) { mutableStateOf(false) }
    var newTag by remember(id) { mutableStateOf("") }

    LaunchedEffect(id) {
        val m = vm.meta(id)
        tags.clear(); tags.addAll(m.tags)
        ratings.clear(); ratings.putAll(m.ratings)
        notes = m.notes
        chipOrder.clear()
        chipOrder.addAll((m.tags + settings.customTags + COMMON_TAGS + vm.knownTags()).distinct())
        meta = m
    }

    fun close() = vm.back()
    fun save() {
        vm.saveAnnotations(id, tags.toList(), notes.trim(), ratings.toMap())
        vm.navigate(Screen.Detail(id))
    }
    fun commitNewTag() {
        val tag = newTag.trim()
        if (tag.isNotEmpty()) {
            if (tag !in chipOrder) chipOrder.add(tag)
            if (tag !in tags) tags.add(tag)
        }
        newTag = ""; addingTag = false
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().height(60.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            HeaderIcon(OIcons.Close, "Close") { close() }
            Text(if (afterRecording) "Add details" else "Edit details", Modifier.weight(1f).padding(start = 4.dp),
                fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            if (afterRecording) {
                TextButton(onClick = { vm.navigate(Screen.Detail(id)) }) {
                    Text("Skip", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = t.primary)
                }
            }
        }
        val m = meta
        if (m == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = t.primary) }
            return@Column
        }

        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            SummaryCard(vm, m, afterRecording)

            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                CardTitle("Tags")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    chipOrder.forEach { tag ->
                        ToggleChip(tag, tag in tags, onClick = { if (tag in tags) tags.remove(tag) else tags.add(tag) })
                    }
                    if (!addingTag) AddChip("New tag") { addingTag = true }
                }
                if (addingTag) {
                    OutlinedTextField(
                        newTag, { newTag = it },
                        placeholder = { Text("Tag name") }, singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { commitNewTag() }),
                        trailingIcon = { TextButton(onClick = { commitNewTag() }) { Text("Add", fontWeight = FontWeight.SemiBold) } },
                        colors = fieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                CardTitle("Notes or symptoms")
                OutlinedTextField(
                    notes, { notes = it },
                    placeholder = { Text("e.g. felt a flutter about 20 minutes after coffee") },
                    shape = RoundedCornerShape(12.dp), minLines = 3,
                    colors = fieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            if (settings.questionnaireItems.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        CardTitle("How were you feeling?", Modifier.weight(1f))
                        Text("1 low · 5 high", fontSize = 13.sp, color = t.ink2)
                    }
                    settings.questionnaireItems.forEach { q -> RatingRow(q, ratings) }
                }
            }
        }

        HorizontalDivider(color = t.line)
        Box(Modifier.fillMaxWidth().background(t.ground).padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 16.dp)) {
            PrimaryPillButton("Save details", { save() }, Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun SummaryCard(vm: EcgViewModel, m: RecordingMeta, afterRecording: Boolean) {
    val t = LocalOekg.current
    val ecg = LocalEcgColors.current
    val thumb by produceState<FloatArray?>(null, m.id) { value = runCatching { vm.thumbnail(m.id, m.sampleRate) }.getOrNull() }
    OCard(Modifier.fillMaxWidth(), padding = androidx.compose.foundation.layout.PaddingValues(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (afterRecording) {
                Box(Modifier.size(36.dp).clip(CircleShape).background(t.goodBg), contentAlignment = Alignment.Center) {
                    Icon(OIcons.Check, null, Modifier.size(20.dp), tint = t.good)
                }
                Spacer(Modifier.width(12.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(if (afterRecording) "Recording saved" else formatWhen(m.startedAtMillis), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    listOfNotNull(
                        if (afterRecording) formatWhen(m.startedAtMillis) else null,
                        formatDuration(m.durationSec.roundToInt()),
                        m.rhythm.takeIf { it != "Unclassified" },
                    ).joinToString(" · "),
                    fontSize = 13.sp, color = t.ink2,
                )
            }
            m.heartRateBpm?.let {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text((if (m.heartRateReliable) "" else "~") + it.roundToInt(), fontFamily = MonoFamily, fontSize = 26.sp,
                        fontWeight = FontWeight.Medium, letterSpacing = (-1).sp)
                    Text("bpm", Modifier.padding(start = 3.dp, bottom = 4.dp), fontSize = 12.sp, color = t.ink2)
                }
            }
        }
        Canvas(Modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(8.dp))) { drawThumbnail(thumb, ecg) }
    }
}

@Composable
private fun RatingRow(label: String, ratings: SnapshotStateMap<String, Int>) {
    val t = LocalOekg.current
    val value = ratings[label]
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.heightIn(min = 24.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.Medium)
            if (value != null) {
                Text("Clear", Modifier.clip(RoundedCornerShape(6.dp)).clickable(role = Role.Button) { ratings.remove(label) }
                    .padding(horizontal = 4.dp, vertical = 2.dp), fontSize = 13.sp, color = t.ink2)
            } else {
                Text("Not answered", fontSize = 13.sp, color = t.ink2)
            }
        }
        SegmentRow((1..5).map { it to "$it" }, value, { n -> if (value == n) ratings.remove(label) else ratings[label] = n }, mono = true)
    }
}

@Composable
fun fieldColors() = LocalOekg.current.let { t ->
    OutlinedTextFieldDefaults.colors(
        focusedContainerColor = t.surface, unfocusedContainerColor = t.surface,
        unfocusedBorderColor = t.line2, focusedBorderColor = t.primary, cursorColor = t.primary,
        focusedPlaceholderColor = t.ink2, unfocusedPlaceholderColor = t.ink2,
    )
}

private val COMMON_TAGS = listOf("Resting", "Morning", "Post-exercise", "Evening", "Symptom", "Medication", "After coffee")
