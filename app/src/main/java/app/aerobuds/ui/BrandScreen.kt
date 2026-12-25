package app.aerobuds.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.aerobuds.HeadsetViewModel
import app.aerobuds.Link
import app.aerobuds.bt.AudioDevice
import app.aerobuds.headset.*
import app.aerobuds.ui.components.*
import app.aerobuds.ui.theme.Aero
import kotlin.math.roundToInt

private typealias SetValue = (id: String, values: List<Int>) -> Unit

/** The page of every brand but realme. It draws the [Snapshot] and knows nothing about brands. */
@Composable
fun BrandScreen(vm: HeadsetViewModel, device: AudioDevice) {
    // Above the early return, so a reconnect does not lose it.
    var picked by rememberSaveable { mutableStateOf(Page.SOUND) }
    val s = vm.snapshot
    if (vm.link != Link.CONNECTED || s == null) return GenericScreen(device)
    val enabled = !vm.busy
    val set: SetValue = vm::set
    val phone: @Composable () -> Unit = { GenericScreen(device, showBattery = s.battery.isEmpty(), ownEqualizer = s.ownEqualizer) }

    (vm.route as? Route.Of)?.brand?.notice?.let { Hint(it) }
    if (s.battery.isNotEmpty()) BatteryPanel(s.battery.map { BatteryCell(it.part.label, it.percent, it.charging) }, Glyphs.of(device.support.shape))
    s.note?.let { Hint(it) }
    s.on(Page.NOISE).forEach { SectionCard(it, enabled, set) }

    // Headsets with little to set get one page, the others tabs.
    if (s.on(Page.SOUND).isEmpty() && s.on(Page.CONTROLS).isEmpty()) {
        if (s.ring != Ring.NONE) RingSection(s.ring == Ring.EACH, vm.finding, enabled, vm::ring)
        s.on(Page.DEVICE).forEach { SectionCard(it, enabled, set) }
        return phone()
    }
    val pages = listOf(Page.SOUND, Page.CONTROLS, Page.DEVICE)
        .filter { it == Page.SOUND || s.on(it).isNotEmpty() || (it == Page.DEVICE && s.ring != Ring.NONE) }
    val page = picked.takeIf { it in pages } ?: Page.SOUND
    if (pages.size > 1) Segments(pages.map { it.label }, pages.indexOf(page), { picked = pages[it] })
    if (vm.finding && page != Page.DEVICE) PrimaryButton("Stop sound", { vm.ring(false, false) })
    if (page == Page.DEVICE && s.ring != Ring.NONE) RingSection(s.ring == Ring.EACH, vm.finding, enabled, vm::ring)
    s.on(page).forEach { SectionCard(it, enabled, set) }
    if (page == Page.SOUND) phone()
}

private fun Snapshot.on(page: Page) = sections.filter { it.page == page }

@Composable
private fun SectionCard(section: Section, enabled: Boolean, set: SetValue) {
    if (section.title != null) return Panel(title = section.title) { section.controls.forEach { ControlView(it, enabled, set) } }
    val toggles = section.controls.filterIsInstance<Toggle>()
    if (toggles.isNotEmpty()) TileGrid(toggles) { t, modifier -> ToggleTile(t.title, t.on, enabled, modifier) { set(t.id, listOf(if (it) 1 else 0)) } }
    section.controls.forEach { if (it !is Toggle) ControlView(it, enabled, set) }
}

@Composable
private fun ControlView(c: Control, enabled: Boolean, set: SetValue) {
    when (c) {
        is Note -> if (c.dim) Hint(c.text) else Text(c.text)
        is Picture -> NoiseVisual(c.look)
        is Toggle -> ToggleRow(c.title, c.on, enabled) { set(c.id, listOf(if (it) 1 else 0)) }
        is Choice -> ChoiceView(c, enabled) { set(c.id, listOf(it)) }
        is Level -> LevelView(c, enabled) { set(c.id, listOf(it)) }
        is Steps -> c.bits.forEach { bit ->
            val on = c.value and bit.value != 0
            val next = c.with(bit.value, !on)
            ToggleRow(bit.label, on, enabled && next != null) { if (next != null) set(c.id, listOf(next)) }
        }
        is Bands -> BandsView(c, enabled) { set(c.id, it) }
        is Hosts -> HostsView(c, enabled) { host, action -> set(c.id, listOf(host.key, action.wire)) }
        is Action -> SecondaryButton(c.title, { set(c.id, listOf(1)) }, enabled = enabled)
    }
}

@Composable
private fun ChoiceView(c: Choice, enabled: Boolean, onPick: (Int) -> Unit) {
    val labels = c.options.map { it.label }
    val selected = c.options.indexOfFirst { it.value == c.value }
    val pick = { i: Int -> onPick(c.options[i].value) }
    if (c.title.isNotEmpty()) Text(c.title)
    // More than three names do not fit side by side.
    if (c.style == Choice.Style.BAR && labels.size <= 3) Segments(labels, selected, pick, enabled, Role.RadioButton, Aero.PanelHigh)
    else ChoiceGroup(labels, selected, enabled, pick, vertical = c.style == Choice.Style.LIST)
}

/** Sent when the finger is lifted, not while it moves. */
@Composable
private fun LevelView(c: Level, enabled: Boolean, onSet: (Int) -> Unit) {
    var level by remember(c) { mutableFloatStateOf(c.value.coerceIn(c.range).toFloat()) }
    fun value() = c.range.first + ((level - c.range.first) / c.step).roundToInt() * c.step
    val stops = (c.range.last - c.range.first) / c.step - 1
    Column {
        Text("${c.title}: ${value()}${c.unit}")
        Slider(
            level, { level = it }, Modifier.semantics { contentDescription = c.title }, enabled = enabled,
            valueRange = c.range.first.toFloat()..c.range.last.toFloat(),
            // A mark for every stop only where they can be told apart.
            steps = if (stops in 1..20) stops else 0,
            onValueChangeFinished = { onSet(value()) },
        )
    }
}

@Composable
private fun BandsView(c: Bands, enabled: Boolean, onSet: (List<Int>) -> Unit) {
    var gains by remember(c) { mutableStateOf(c.gains) }
    EqBands(c.frequencies, gains, c.min, c.max, enabled) { i, db -> gains = gains.toMutableList().also { it[i] = db } }
    Hint("Gain in dB, frequency in Hz. Nothing is sent until you tap Apply.")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PrimaryButton("Apply", { onSet(gains) }, enabled = enabled && gains != c.gains)
        SecondaryButton("Reset to flat", { gains = c.gains.map { 0 } }, enabled = enabled)
    }
}

@Composable
private fun HostsView(c: Hosts, enabled: Boolean, onAction: (Hosts.Host, HostAction) -> Unit) {
    // Held only while the dialog is open; never saved, so names do not leave memory.
    var pending by remember { mutableStateOf<Pair<Hosts.Host, HostAction>?>(null) }
    if (c.devices.isEmpty()) Hint("The headset reported no devices.")
    c.devices.forEach { host ->
        val name = displayName(host.name)
        Text(name, style = MaterialTheme.typography.titleMedium)
        Hint(if (host.connected) "Connected" else "Not connected")
        if (host.actions.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            host.actions.forEach { action ->
                val label = Modifier.semantics { contentDescription = "${action.label} $name" }
                val tap = { if (action == HostAction.CONNECT) onAction(host, action) else pending = host to action }
                if (action == HostAction.FORGET) LinkButton(action.label, tap, label, enabled) else SecondaryButton(action.label, tap, label, enabled)
            }
        }
    }
    pending?.let { (host, action) ->
        ConfirmDialog(
            "${action.label} ${displayName(host.name)}?", "If this entry is this phone, the connection to the headset drops.", action.label,
            { pending = null; onAction(host, action) }, { pending = null },
        )
    }
}

@Composable
private fun RingSection(each: Boolean, ringing: Boolean, enabled: Boolean, ring: (Boolean, Boolean) -> Unit) {
    // Which sides to ring once confirmed: 1 left, 2 right, 3 both.
    var pending by rememberSaveable { mutableIntStateOf(0) }
    Panel(title = "Find my earphones") {
        if (ringing) PrimaryButton("Stop sound", { ring(false, false) })
        else FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (each) {
                SecondaryButton("Left", { pending = 1 }, enabled = enabled)
                SecondaryButton("Right", { pending = 2 }, enabled = enabled)
                SecondaryButton("Both", { pending = 3 }, enabled = enabled)
            } else PrimaryButton("Play sound", { pending = 3 }, enabled = enabled)
        }
    }
    if (pending != 0) ConfirmDialog(
        "Play a loud tone?", "Take the earphones out of your ears first.", "Play",
        { val sides = pending; pending = 0; ring(sides and 1 != 0, sides and 2 != 0) }, { pending = 0 },
    )
}
