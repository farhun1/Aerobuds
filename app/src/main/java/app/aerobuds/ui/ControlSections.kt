package app.aerobuds.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.aerobuds.headset.Look
import app.aerobuds.realme.AncMode
import app.aerobuds.realme.Feature
import app.aerobuds.realme.HeadsetState
import app.aerobuds.realme.NoiseCycle
import app.aerobuds.realme.RealmeProfile
import app.aerobuds.realme.Tl
import app.aerobuds.ui.components.*
import app.aerobuds.ui.theme.Aero

@Composable
fun NoiseSection(profile: RealmeProfile, anc: Feature<AncMode>, enabled: Boolean, act: Act, onRefresh: () -> Unit) {
    if (anc == Feature.Unsupported) return
    val current = (anc as? Feature.Value)?.value
    val levels = profile.ancModes.filter { it != AncMode.OFF && it != AncMode.TRANSPARENCY }
    val selected = when (current) {
        null -> -1
        AncMode.OFF -> 0
        AncMode.TRANSPARENCY -> 1
        else -> 2
    }
    Panel(title = "Noise control") {
        NoiseVisual(Look.entries[selected + 1])
        when (anc) {
            Feature.Unavailable -> Unreadable(onRefresh, enabled)
            Feature.Unknown -> Hint("Current mode unknown")
            else -> Unit
        }
        Segments(listOf("Off", "Transparency", "Noise cancelling"), selected, { i ->
            val mode = listOf(AncMode.OFF, AncMode.TRANSPARENCY, levels.firstOrNull { it == AncMode.NC_SMART } ?: levels.first())[i]
            act { setAnc(mode) }
        }, enabled, Role.RadioButton, Aero.PanelHigh)
        if (levels.size > 1 && current in levels) {
            Text("Strength")
            ChoiceGroup(levels.map { it.label }, levels.indexOf(current), enabled, { i -> act { setAnc(levels[i]) } })
        }
    }
}

@Composable
fun SwitchSection(state: HeadsetState, enabled: Boolean, act: Act, onRefresh: () -> Unit) {
    val shown = state.switches.filterValues { it != Feature.Unsupported }
    if (shown.isEmpty()) return
    val known = shown.entries.mapNotNull { (switch, value) -> (value as? Feature.Value)?.let { switch to it.value } }
    TileGrid(known) { (switch, on), modifier -> ToggleTile(switch.label, on, enabled, modifier) { act { setSwitch(switch, it) } } }
    val unread = shown.filterValues { it !is Feature.Value }
    if (unread.isNotEmpty()) Panel(title = "Features") {
        unread.forEach { (switch, value) ->
            Text(switch.label)
            FeatureSlot(value, onRefresh, enabled) {}
        }
    }
}

@Composable
fun NoiseButtonSection(cycle: Feature<NoiseCycle>, enabled: Boolean, act: Act, onRefresh: () -> Unit) {
    if (cycle == Feature.Unsupported) return
    Panel(title = "Noise button") {
        Hint("Modes the headset’s noise button steps through.")
        FeatureSlot(cycle, onRefresh, enabled) { current ->
            ChoiceGroup(
                NoiseCycle.entries.map { it.label }, current.ordinal, enabled,
                { i -> act { setNoiseCycle(NoiseCycle.entries[i]) } }, vertical = true,
            )
        }
    }
}

private val KEY_FUNCTIONS = mapOf(
    0 to "Off", 1 to "Play / pause", 6 to "Next", 5 to "Previous", 3 to "Voice assistant", 4 to "Voice assistant",
    8 to "Noise control", 11 to "Volume up", 12 to "Volume down", 7 to "Volume", 10 to "Switch track", 13 to "Switch device", 17 to "Game mode",
)
private val CHOICES = listOf(0, 1, 6, 5, 17)
private val SLIDE = listOf(7, 10)
private val VOLUME = listOf(11, 12)

@Composable
fun KeysSection(keys: Feature<List<Tl.Key>>, neckband: Boolean, enabled: Boolean, act: Act, onRefresh: () -> Unit) {
    if (keys == Feature.Unsupported || (keys as? Feature.Value)?.value?.isEmpty() == true) return
    fun name(f: Int) = KEY_FUNCTIONS[f] ?: "Function $f"
    Panel(title = "Buttons") {
        FeatureSlot(keys, onRefresh, enabled) { list ->
            list.forEach { key ->
                val side = if (neckband) "" else when (key.device) { 1 -> "Left "; 2 -> "Right "; else -> "" }
                val press = if (key.function in SLIDE) "slide" else when (key.action) { 1 -> "single press"; 2 -> "double press"; 3 -> "triple press"; 4, 5 -> "long press"; 6 -> "extra-long press"; else -> "action ${key.action}" }
                val label = "$side${if (key.button == 1) "Main button" else "Button ${key.button}"}, $press"
                var open by remember { mutableStateOf(false) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(label, Modifier.weight(1f))
                    Box(Modifier.weight(0.8f), Alignment.CenterEnd) {
                        // Noise-control keys use a separate cycle setting, so they are shown but not reassigned.
                        SecondaryButton(
                            name(key.function), { open = true },
                            Modifier.semantics { contentDescription = "$label: ${name(key.function)}" },
                            enabled && key.function != 8,
                        )
                        DropdownMenu(open, { open = false }) {
                            (if (key.function in SLIDE) SLIDE else if (key.function in VOLUME) VOLUME + 0 else CHOICES + key.function).distinct().forEach { f ->
                                DropdownMenuItem({ Text(name(f)) }, { open = false; act { setKey(key.copy(function = f)) } })
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun FindSection(finding: Boolean, enabled: Boolean, onFind: (Boolean) -> Unit) {
    var confirm by rememberSaveable { mutableStateOf(false) }
    Panel(title = "Find my headset") {
        // Stop stays enabled while the tone plays, even if another request is in flight.
        PrimaryButton(if (finding) "Stop sound" else "Play sound", { if (finding) onFind(false) else confirm = true }, enabled = enabled || finding)
    }
    if (confirm) ConfirmDialog(
        "Play a loud tone?", "Take the headset out of your ears first.", "Play",
        { confirm = false; onFind(true) }, { confirm = false },
    )
}
