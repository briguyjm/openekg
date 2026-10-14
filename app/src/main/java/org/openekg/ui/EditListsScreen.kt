package org.openekg.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.openekg.AppSettings
import org.openekg.EcgViewModel
import org.openekg.ui.theme.LocalOekg

@Composable
fun EditListsScreen(vm: EcgViewModel) {
    val s by vm.settings.collectAsState()
    fun set(f: (AppSettings) -> AppSettings) = vm.updateSettings(f(s))

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        GroupLabel("Tags")
        OCard(Modifier.fillMaxWidth()) {
            Caption("Suggestions offered when adding details to a recording. Tap one to remove it.")
            ChipEditor(
                items = s.customTags.sorted(),
                addLabel = "New tag",
                onAdd = { t -> set { it.copy(customTags = (it.customTags + t).distinct()) } },
                onRemove = { t -> set { it.copy(customTags = it.customTags - t) } },
            )
        }
        GroupLabel("Questions")
        OCard(Modifier.fillMaxWidth()) {
            Caption("1–5 scale questions asked after a recording, in this order.")
            ChipEditor(
                items = s.questionnaireItems,                // keep author order (meaningful sequence)
                addLabel = "New question",
                onAdd = { q -> set { it.copy(questionnaireItems = (it.questionnaireItems + q).distinct()) } },
                onRemove = { q -> set { it.copy(questionnaireItems = it.questionnaireItems - q) } },
            )
        }
    }
}

@Composable
private fun Caption(text: String) = Text(text, fontSize = 13.sp, lineHeight = 18.sp, color = LocalOekg.current.ink2)

@Composable
private fun ChipEditor(items: List<String>, addLabel: String, onAdd: (String) -> Unit, onRemove: (String) -> Unit) {
    var adding by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf("") }
    fun commit() { val v = text.trim(); if (v.isNotEmpty()) onAdd(v); text = ""; adding = false }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items.forEach { item -> ToggleChip(item, on = true, onClick = { onRemove(item) }, trailingClose = true) }
        if (!adding) AddChip(addLabel) { adding = true }
    }
    if (adding) {
        OutlinedTextField(
            text, { text = it }, placeholder = { Text(addLabel) }, singleLine = true,
            shape = RoundedCornerShape(10.dp), colors = fieldColors(),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { commit() }),
            trailingIcon = { TextButton(onClick = { commit() }) { Text("Add", fontWeight = FontWeight.SemiBold) } },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
