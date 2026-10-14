package org.openekg.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.openekg.EcgViewModel
import org.openekg.Screen

@Composable
fun AnnotateScreen(vm: EcgViewModel, id: String, afterRecording: Boolean) {
    val settings by vm.settings.collectAsState()
    var loaded by remember(id) { mutableStateOf(false) }
    val tags = remember(id) { mutableStateListOf<String>() }
    val ratings = remember(id) { mutableStateMapOf<String, Int>() }
    var notes by remember(id) { mutableStateOf("") }
    var newTag by remember(id) { mutableStateOf("") }

    LaunchedEffect(id) {
        val m = vm.meta(id)
        tags.clear(); tags.addAll(m.tags)
        ratings.clear(); ratings.putAll(m.ratings)
        notes = m.notes
        loaded = true
    }

    if (!loaded) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }

    fun save(withRatings: Boolean) {
        vm.saveAnnotations(id, tags.toList(), notes, if (withRatings) ratings.toMap() else emptyMap())
        vm.navigate(Screen.Detail(id))
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (afterRecording) {
            Text("Recording saved", style = MaterialTheme.typography.titleLarge)
            Text(
                "Add a few details so you can make sense of this reading later. Everything is optional.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        SectionTitle("Tags")
        if (tags.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                tags.toList().forEach { t ->
                    InputChip(selected = true, onClick = { tags.remove(t) },
                        label = { Text(t) }, trailingIcon = { Text("✕") })
                }
            }
        }
        val suggestions = (settings.customTags + COMMON_TAGS + vm.knownTags()).distinct().sorted().filter { it !in tags }
        if (suggestions.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                suggestions.take(12).forEach { t ->
                    AssistChip(onClick = { tags.add(t) }, label = { Text(t) })
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = newTag, onValueChange = { newTag = it },
                label = { Text("Add tag") }, singleLine = true, modifier = Modifier.weight(1f),
            )
            OutlinedButton(
                onClick = {
                    val t = newTag.trim()
                    if (t.isNotEmpty() && t !in tags) tags.add(t)
                    newTag = ""
                },
                enabled = newTag.isNotBlank(),
            ) { Text("Add") }
        }

        SectionTitle("Notes / symptoms")
        OutlinedTextField(
            value = notes, onValueChange = { notes = it },
            placeholder = { Text("e.g. felt palpitations, after coffee…") },
            modifier = Modifier.fillMaxWidth(), minLines = 2,
        )

        if (settings.questionnaireItems.isNotEmpty()) {
            SectionTitle("How were you feeling?")
            Text("Tap a number (1 low → 5 high), or leave blank to skip.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            settings.questionnaireItems.forEach { q -> RatingRow(q, ratings) }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = { save(withRatings = true) }, Modifier.weight(1f)) { Text("Save") }
            OutlinedButton(onClick = { save(withRatings = false) }, Modifier.weight(1f)) {
                Text(if (afterRecording) "Skip" else "Clear ratings")
            }
        }
    }
}

@Composable
private fun RatingRow(label: String, ratings: SnapshotStateMap<String, Int>) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            if (ratings[label] != null) {
                Text("✕ clear", Modifier.padding(start = 8.dp).clickable { ratings.remove(label) },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary)
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            (1..5).forEach { n ->
                FilterChip(
                    selected = ratings[label] == n,
                    onClick = { if (ratings[label] == n) ratings.remove(label) else ratings[label] = n },
                    label = { Text("$n") },
                )
            }
        }
    }
}

@Composable
private fun SectionTitle(t: String) =
    Text(t, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)

private val COMMON_TAGS = listOf("Resting", "Post-exercise", "Morning", "Evening", "Symptom", "Medication")
