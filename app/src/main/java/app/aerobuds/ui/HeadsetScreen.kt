package app.aerobuds.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.aerobuds.HeadsetViewModel
import app.aerobuds.Link
import app.aerobuds.audio.PhoneEq
import app.aerobuds.headset.Shape
import app.aerobuds.realme.CustomEq
import app.aerobuds.realme.Feature
import app.aerobuds.realme.HeadsetState
import app.aerobuds.realme.RealmeHeadset
import app.aerobuds.realme.RealmeProfile
import app.aerobuds.ui.components.*
import app.aerobuds.ui.theme.Aero

/** Sends one request to the headset; see [HeadsetViewModel.run]. */
typealias Act = (RealmeHeadset.() -> String?) -> Unit

/** Connection state, progress and the last error. Shown at the top of every headset page. */
@Composable
fun LinkStatus(link: Link, busy: Boolean, message: String?, onRefresh: () -> Unit, onConnect: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val (text, color) = when (link) {
                Link.IDLE -> "Not connected" to Aero.TextDim
                Link.CONNECTING -> "Connecting…" to Aero.TextDim
                Link.CONNECTED -> "Connected" to Aero.Text
                Link.FAILED -> "Could not connect" to Aero.Error
            }
            Dot(if (link == Link.CONNECTED) Aero.Red else Aero.Line, Modifier.padding(end = 8.dp))
            Text(text, Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }, color = color)
            if (link == Link.CONNECTED) SecondaryButton("Refresh", onRefresh, enabled = !busy)
            if (link == Link.FAILED || link == Link.IDLE) PrimaryButton("Connect", onConnect)
        }
        Box(Modifier.fillMaxWidth().heightIn(min = 4.dp)) {
            if (busy || link == Link.CONNECTING) {
                if (rememberMotionEnabled()) DotProgress() else Hint("Working…")
            }
        }
        if (message != null) Text(message, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = MaterialTheme.colorScheme.error)
    }
}

@Composable
private fun BatteryHero(state: HeadsetState, profile: RealmeProfile, enabled: Boolean, onRefresh: () -> Unit) {
    if (state.battery == Feature.Unsupported) return
    val cells = (state.battery as? Feature.Value)?.value
    if (cells.isNullOrEmpty()) Panel(title = "Battery") {
        FeatureSlot(state.battery, onRefresh, enabled) { Hint("The headset reported no battery.") }
    } else BatteryPanel(
        cells.map { b ->
            val label = if (profile.neckband) "Battery" else listOf("Left", "Right", "Case").getOrElse(b.slot - 1) { "Battery" }
            BatteryCell(label, b.percent, b.charging)
        },
        Glyphs.of(if (profile.neckband) Shape.NECKBAND else Shape.EARBUDS),
    )
}

private enum class Part(val label: String) { SOUND("Sound"), CONTROLS("Controls"), DEVICE("Device") }

@Composable
fun HeadsetScreen(
    vm: HeadsetViewModel,
    profile: RealmeProfile,
    act: Act,
    onEditEq: (CustomEq?) -> Unit,
    onFitTest: () -> Unit,
    onHosts: () -> Unit,
) {
    // Above the early return, so a reconnect does not lose it.
    var picked by rememberSaveable { mutableStateOf(Part.SOUND) }
    if (vm.link != Link.CONNECTED) return
    val s = vm.state
    val enabled = !vm.busy
    val refresh: () -> Unit = { vm.refresh() }
    if (!profile.tested) Hint("This model has not been tested with Aerobuds. After every change the app shows what the headset reports back.")
    BatteryHero(s, profile, enabled, refresh)
    NoiseSection(profile, s.anc, enabled, act, refresh)
    val hasControls = s.switches.values.any { it != Feature.Unsupported } || s.noiseCycle != Feature.Unsupported ||
        (s.keys != Feature.Unsupported && (s.keys as? Feature.Value)?.value?.isEmpty() != true)
    val hasDevice = s.canFind || listOf(s.hosts, s.findPhone, s.firmware).any { it != Feature.Unsupported }
    val parts = Part.entries.filter { it == Part.SOUND || (it == Part.CONTROLS && hasControls) || (it == Part.DEVICE && hasDevice) }
    val part = picked.takeIf { it in parts } ?: Part.SOUND
    if (parts.size > 1) Segments(parts.map { it.label }, parts.indexOf(part), { picked = parts[it] })
    if (vm.finding && part != Part.DEVICE) PrimaryButton("Stop sound", { vm.setFind(false) })
    when (part) {
        Part.SOUND -> {
            SoundSection(profile.presets, s, enabled, act, refresh, onEditEq)
            // The headset has its own equalizer. The phone's is offered only without one, or to turn it off if it is on here too.
            val phoneEq by PhoneEq.settings.collectAsState()
            if (phoneEq.on || (s.eq == Feature.Unsupported && s.customEqs == Feature.Unsupported)) PhoneEqSection()
            if (s.canFitTest) NavPanel("Ear-fit test", "Check that the ear tips seal well.", onFitTest)
            PhoneSoundSection()
        }
        Part.CONTROLS -> {
            SwitchSection(s, enabled, act, refresh)
            NoiseButtonSection(s.noiseCycle, enabled, act, refresh)
            KeysSection(s.keys, profile.neckband, enabled, act, refresh)
        }
        Part.DEVICE -> {
            FindPhoneSection(s.findPhone, profile.neckband, enabled, refresh) { vm.setFindPhone(it) }
            if (s.canFind) FindSection(vm.finding, enabled) { vm.setFind(it) }
            if (s.hosts != Feature.Unsupported) NavPanel("Remembered devices", "Phones and computers the headset remembers.", onHosts)
            if (s.firmware != Feature.Unsupported) Panel(title = "Firmware") {
                FeatureSlot(s.firmware, refresh, enabled) { Text(it) }
            }
        }
    }
}

@Composable
fun Diagnostics(log: List<String>, addresses: List<String>) {
    var show by rememberSaveable { mutableStateOf(false) }
    LinkButton(if (show) "Hide diagnostics" else "Diagnostics", { show = !show })
    if (show) Panel {
        if (log.isEmpty()) Hint("Nothing logged yet.")
        log.forEach { Text(redact(it, addresses), style = MaterialTheme.typography.bodySmall, color = Aero.TextDim) }
    }
}
