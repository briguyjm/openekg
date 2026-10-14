package org.openekg.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.openekg.AppSettings
import org.openekg.EcgViewModel

@Composable
fun EditListsScreen(vm: EcgViewModel) {
    val s by vm.settings.collectAsState()
    fun set(f: (AppSettings) -> AppSettings) = vm.updateSettings(f(s))

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Title("Tags")
        Text("Suggestions offered when adding details to a recording.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        ChipEditor(
            items = s.customTags.sorted(),
            addLabel = "Add tag",
            onAdd = { t -> set { it.copy(customTags = (it.customTags + t).distinct()) } },
            onRemove = { t -> set { it.copy(customTags = it.customTags - t) } },
        )

        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        Title("Questionnaire questions")
        Text("1–5 scale questions asked after a recording.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        ChipEditor(
            items = s.questionnaireItems,                // keep author order (meaningful sequence)
            addLabel = "Add question",
            onAdd = { q -> set { it.copy(questionnaireItems = (it.questionnaireItems + q).distinct()) } },
            onRemove = { q -> set { it.copy(questionnaireItems = it.questionnaireItems - q) } },
        )
    }
}

@Composable
private fun Title(t: String) = Text(t, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)

@Composable
private fun ChipEditor(items: List<String>, addLabel: String, onAdd: (String) -> Unit, onRemove: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    if (items.isNotEmpty()) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items.forEach { item ->
                InputChip(selected = true, onClick = { onRemove(item) },
                    label = { Text(item) }, trailingIcon = { Text("✕") },
                    modifier = Modifier.semantics { contentDescription = "Remove $item" })
            }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(text, { text = it }, label = { Text(addLabel) }, singleLine = true, modifier = Modifier.weight(1f))
        OutlinedButton(onClick = { val t = text.trim(); if (t.isNotEmpty()) onAdd(t); text = "" }, enabled = text.isNotBlank()) { Text("Add") }
    }
}
