package app.aerobuds.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.core.content.ContextCompat
import app.aerobuds.audio.EqStatus
import app.aerobuds.audio.PhoneEq
import app.aerobuds.bt.PhoneSound
import app.aerobuds.ui.components.*
import app.aerobuds.ui.theme.Aero

/** Sound presets and a custom equalizer that run on the phone, for headphones of any brand. */
@Composable
fun PhoneEqSection() {
    val context = LocalContext.current
    LaunchedEffect(Unit) { PhoneEq.load(context) }
    val s by PhoneEq.settings.collectAsState()
    val status by PhoneEq.status.collectAsState()
    // The equalizer works either way; without this permission Android only hides its notification.
    val askNotification = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    Panel(title = "Audio effects") {
        if (!PhoneEq.supported) {
            Hint("Presets and the custom equalizer need Android 9 or newer.")
            return@Panel
        }
        ToggleRow("Equalizer", s.on, true) { on ->
            PhoneEq.change(context, s.copy(on = on))
            if (on && Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) askNotification.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        Text(
            phoneEqText(s.on, status), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            color = if (s.on && status in PROBLEMS) Aero.Error else Aero.TextDim,
        )
        if (s.on && status == EqStatus.BYPASSED) {
            val page = remember { PhoneSound.read(context).let { it.dolbyPage ?: it.soundPage } }
            if (page != null) SecondaryButton("Open phone sound settings", { runCatching { context.startActivity(page) } })
        }
        if (s.on) {
            ChoiceGroup(PhoneEq.PRESETS.map { it.first } + "Custom", s.preset, true, { PhoneEq.change(context, s.copy(preset = it)) })
            if (s.preset == PhoneEq.CUSTOM) {
                EqBands(PhoneEq.FREQUENCIES, s.custom, PhoneEq.MIN, PhoneEq.MAX, true) { band, db ->
                    val now = PhoneEq.settings.value
                    PhoneEq.change(context, now.copy(custom = now.custom.mapIndexed { i, old -> if (i == band) db else old }))
                }
                Hint("Gain in dB, frequency in Hz. Swipe sideways for more bands. You hear changes right away.")
                LinkButton("Reset to flat", { PhoneEq.change(context, s.copy(custom = PhoneEq.FLAT)) })
            } else EqCurve(s.gains, PhoneEq.MIN, PhoneEq.MAX)
        }
    }
}

private val PROBLEMS = setOf(EqStatus.BYPASSED, EqStatus.TAKEN, EqStatus.FAILED)

internal fun phoneEqText(on: Boolean, status: EqStatus) = when {
    !on -> "Runs on the phone, so it works with any Bluetooth headphones."
    status == EqStatus.ACTIVE -> "On for your Bluetooth headphones. Boosting a band lowers the rest, so nothing gets louder."
    status == EqStatus.BYPASSED -> "No effect yet: the phone’s spatial audio (called Immersive sound on Xiaomi phones) is on and takes music around the equalizer. Turn it off to hear the equalizer."
    status == EqStatus.WAITING -> "Starts when Bluetooth headphones connect."
    status == EqStatus.TAKEN -> "Another equalizer app is in control of the phone’s sound. Close it to use this one."
    status == EqStatus.FAILED -> "This phone did not accept the equalizer."
    else -> "Starting…"
}
