package app.aerobuds.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.aerobuds.realme.CustomEq
import app.aerobuds.realme.Feature
import app.aerobuds.realme.HeadsetState
import app.aerobuds.ui.components.*
import app.aerobuds.ui.theme.Aero
import kotlin.math.roundToInt

@Composable
fun SoundSection(presets: Map<Int, String>, state: HeadsetState, enabled: Boolean, act: Act, onRefresh: () -> Unit, onEdit: (CustomEq?) -> Unit) {
    if (state.eq == Feature.Unsupported && state.customEqs == Feature.Unsupported && state.bass == Feature.Unsupported &&
        state.volumeBoost == Feature.Unsupported) return
    val customs = (state.customEqs as? Feature.Value)?.value.orEmpty()
    Panel(title = "Sound") {
        if (state.eq != Feature.Unsupported) {
            Text("Presets")
            FeatureSlot(state.eq, onRefresh, enabled) { preset ->
                // A selected custom equalizer overrides whatever preset number the headset reports.
                val numbers = presets.keys.toList()
                ChoiceGroup(presets.values.toList(), if (customs.any { it.selected }) -1 else numbers.indexOf(preset), enabled, { i -> act { setEq(numbers[i]) } })
            }
        }
        if (state.customEqs != Feature.Unsupported) {
            Text("Custom equalizers", Modifier.padding(top = 4.dp))
            FeatureSlot(state.customEqs, onRefresh, enabled) { list -> CustomEqList(list, enabled, act, onEdit) }
        }
        if (state.bass != Feature.Unsupported) {
            FeatureSlot(state.bass, onRefresh, enabled) { bass ->
                if (bass.max > bass.min) {
                    var level by remember(bass) { mutableFloatStateOf(bass.current.toFloat()) }
                    Text("Bass level: ${level.roundToInt()}")
                    Slider(
                        level, { level = it }, Modifier.semantics { contentDescription = "Bass level" }, enabled = enabled,
                        valueRange = bass.min.toFloat()..bass.max.toFloat(),
                        steps = (bass.max - bass.min - 1).coerceAtLeast(0),
                        onValueChangeFinished = { act { setBass(level.roundToInt()) } },
                    )
                }
            }
        }
        if (state.volumeBoost != Feature.Unsupported) VolumeBoost(state.volumeBoost, enabled, act, onRefresh)
    }
}

@Composable
private fun VolumeBoost(boost: Feature<Boolean>, enabled: Boolean, act: Act, onRefresh: () -> Unit) {
    var confirm by rememberSaveable { mutableStateOf(false) }
    if (boost is Feature.Value) {
        ToggleRow("Volume enhancer", boost.value, enabled) { on -> if (on) confirm = true else act { setVolumeBoost(false) } }
    } else {
        Text("Volume enhancer")
        FeatureSlot(boost, onRefresh, enabled) {}
    }
    if (confirm) ConfirmDialog(
        "Turn on the volume enhancer?", "Everything gets louder. Listening at high volume can damage your hearing, so turn the volume down first.", "Turn on",
        { confirm = false; act { setVolumeBoost(true) } }, { confirm = false },
    )
}

@Composable
private fun CustomEqList(list: List<CustomEq>, enabled: Boolean, act: Act, onEdit: (CustomEq?) -> Unit) {
    var deleting by rememberSaveable { mutableStateOf<Int?>(null) }
    if (list.isEmpty()) Hint("None saved yet.")
    list.forEach { eq ->
        val name = eq.name.ifBlank { "Custom ${eq.id}" }
        Column {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .selectable(eq.selected, enabled, Role.RadioButton) { if (!eq.selected) act { saveCustomEq(eq) } },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                RadioButton(eq.selected, null, enabled = enabled, colors = RadioButtonDefaults.colors(selectedColor = Aero.Red))
                Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            }
            FlowRow(Modifier.padding(start = 16.dp)) {
                LinkButton("Edit", { onEdit(eq) }, Modifier.semantics { contentDescription = "Edit $name" }, enabled)
                LinkButton("Delete", { deleting = eq.id }, Modifier.semantics { contentDescription = "Delete $name" }, enabled)
            }
        }
    }
    if (list.size < CustomEq.MAX_SAVED) SecondaryButton("New equalizer", { onEdit(null) }, enabled = enabled)
    else Hint("All ${CustomEq.MAX_SAVED} slots are used. Delete one to add another.")

    list.firstOrNull { it.id == deleting }?.let { eq ->
        ConfirmDialog(
            "Delete equalizer?", "“${eq.name}” will be removed from the headset.", "Delete",
            { deleting = null; act { deleteCustomEq(eq) } }, { deleting = null },
        )
    }
}
