package app.aerobuds.ui

import android.content.Intent
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.aerobuds.bt.PhoneSound
import app.aerobuds.bt.PhoneSpatial
import app.aerobuds.ui.components.*
import app.aerobuds.ui.theme.Aero

/** Dolby Atmos and OReality Audio. realme Link offers both only as links to the phone's own pages. */
@Composable
fun PhoneSoundSection() {
    val context = LocalContext.current
    var sound by remember { mutableStateOf<PhoneSound?>(null) }
    var failed by remember { mutableStateOf(false) }
    // Read again on return, because the phone's pages may have changed something.
    LifecycleResumeEffect(Unit) {
        sound = PhoneSound.read(context)
        onPauseOrDispose { }
    }
    fun open(page: Intent) {
        failed = runCatching { context.startActivity(page) }.isFailure
    }
    val s = sound ?: return
    Panel(title = "Phone sound") {
        Hint("These run on the phone, not in the headset.")
        Text("Dolby Atmos")
        Hint(dolbyText(s))
        if (s.dolby) {
            if (s.dolbyPage != null) SecondaryButton("Open Dolby settings", { open(s.dolbyPage) })
            else if (s.soundPage != null) SecondaryButton("Open phone sound settings", { open(s.soundPage) })
        }
        Text("Spatial audio")
        Hint(spatialText(s))
        if (s.orealityPage != null) SecondaryButton("Open OReality Audio", { open(s.orealityPage) })
        if (failed) Text("The phone did not open that page.", Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = Aero.Error)
    }
}

internal fun dolbyText(s: PhoneSound) = when {
    !s.dolby -> "This phone does not have Dolby Atmos."
    s.dolbyPage != null -> "Built into this phone. Turn it on or change it on the phone’s own page."
    else -> "Built into this phone. Look for it in the phone’s sound settings."
}

internal fun spatialText(s: PhoneSound): String {
    val own = when (s.spatial) {
        PhoneSpatial.ON -> "The phone’s spatial audio is on for the current output."
        PhoneSpatial.OFF -> "The phone’s spatial audio is off."
        PhoneSpatial.NOT_HERE -> "The phone’s spatial audio is not available for the current output."
        PhoneSpatial.NONE -> "This phone has no spatial audio of its own."
        PhoneSpatial.UNKNOWN -> "The phone does not say whether it has spatial audio."
    }
    return if (s.orealityPage != null) own else "$own OReality Audio comes only with realme, OPPO and OnePlus phones."
}
