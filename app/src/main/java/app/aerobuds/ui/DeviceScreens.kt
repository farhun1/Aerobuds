package app.aerobuds.ui

import android.content.Intent
import android.media.audiofx.AudioEffect
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.aerobuds.bt.AudioDevice
import app.aerobuds.bt.Bluetooth
import app.aerobuds.audio.PhoneEq
import app.aerobuds.headset.Route
import app.aerobuds.headset.Support
import app.aerobuds.shared.SharedBrands
import app.aerobuds.ui.components.*
import app.aerobuds.ui.theme.Aero

@Composable
fun PermissionScreen(refused: Boolean, onAllow: () -> Unit) {
    val context = LocalContext.current
    ScreenTitle("Aerobuds")
    Panel {
        Text("Allow “Nearby devices” so the app can talk to your paired headphones.")
        PrimaryButton("Allow", onAllow)
        // After two refusals Android stops showing its dialog, so the button above does nothing.
        if (refused) SecondaryButton("Open app settings", {
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
                )
            }
        })
    }
}

@Composable
fun DeviceList(bluetooth: Bluetooth, devices: List<AudioDevice>, onReload: () -> Unit, onSelect: (AudioDevice) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        DotGlyph(Glyphs.LOGO, Modifier.padding(end = 12.dp).width(44.dp))
        Box(Modifier.weight(1f)) { ScreenTitle("Aerobuds") }
        SecondaryButton("Reload", onReload)
    }
    if (devices.isEmpty()) Panel {
        val context = LocalContext.current
        Text(
            when (bluetooth) {
                Bluetooth.MISSING -> "This device has no Bluetooth."
                Bluetooth.OFF -> "Bluetooth is off. Turn it on to see your headphones."
                Bluetooth.ON -> "No paired audio devices. Pair one in Bluetooth settings."
            },
        )
        if (bluetooth != Bluetooth.MISSING) {
            SecondaryButton("Bluetooth settings", { runCatching { context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) } })
        }
    }
    devices.forEach { d ->
        Row(
            Modifier.fillMaxWidth().clip(PanelShape).background(Aero.Panel)
                .clickable(onClickLabel = "Open", role = Role.Button) { onSelect(d) }.padding(18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(displayName(d.name), style = MaterialTheme.typography.titleLarge)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Dot(if (d.connected) Aero.Red else Aero.Line)
                    Text(
                        listOfNotNull(if (d.connected) "Connected" else "Paired", d.battery?.let { "Battery $it%" }).joinToString(" · "),
                        color = if (d.connected) Aero.Text else Aero.TextDim,
                    )
                }
                Hint(supportText(d.support))
            }
            DotGlyph(Glyphs.of(d.support.shape), Modifier.width(72.dp))
        }
    }
}

internal fun supportText(s: Support) = when (val route = s.routes.firstOrNull()) {
    is Route.Realme -> if (route.profile.tested) "Full control" else "Full control, not yet tested on this model"
    is Route.Of -> route.brand.summary
    is Route.Shared -> SharedBrands.summary(route.device)
    null -> "Basic features"
}

/** What Android itself offers for every brand. */
@Composable
fun GenericScreen(device: AudioDevice, showBattery: Boolean = true, ownEqualizer: Boolean = false) {
    val context = LocalContext.current
    fun open(action: String) {
        runCatching {
            context.startActivity(Intent(action).putExtra(AudioEffect.EXTRA_PACKAGE_NAME, context.packageName))
        }
    }
    val limits = device.support.routes.firstNotNullOfOrNull { (it as? Route.Of)?.brand?.limits } ?: "Noise control and button settings that are missing here need the maker’s own app."
    val battery = device.battery
    if (battery != null && showBattery) BatteryPanel(listOf(BatteryCell("Headset", battery, false)), Glyphs.of(device.support.shape))
    // Next to the headset's own equalizer, the phone's is offered only to turn it off.
    val phoneEq by PhoneEq.settings.collectAsState()
    if (phoneEq.on || !ownEqualizer) PhoneEqSection()
    Panel {
        if (battery == null && showBattery) Text("Battery: not reported")
        Hint(
            if (device.support.routes.isEmpty()) "This model offers no control this app can use. Its battery level and these phone settings still work."
            else limits,
        )
        PrimaryButton("Bluetooth settings", { open(Settings.ACTION_BLUETOOTH_SETTINGS) })
        SecondaryButton("Phone maker’s equalizer (if available)", { open(AudioEffect.ACTION_DISPLAY_AUDIO_EFFECT_CONTROL_PANEL) })
    }
    PhoneSoundSection()
}
