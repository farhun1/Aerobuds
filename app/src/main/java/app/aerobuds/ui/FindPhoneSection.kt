package app.aerobuds.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import app.aerobuds.find.FinderStatus
import app.aerobuds.find.PhoneFinder
import app.aerobuds.realme.Feature
import app.aerobuds.ui.components.*

/** [onHeadset]: the headset's own switch for this. It rings the phone only when that and the app's service are on. */
@Composable
fun FindPhoneSection(onHeadset: Feature<Boolean>, neckband: Boolean, enabled: Boolean, onRefresh: () -> Unit, onChange: (Boolean) -> Unit) {
    if (onHeadset == Feature.Unsupported) return
    val context = LocalContext.current
    val inApp by PhoneFinder.on.collectAsState()
    val status by PhoneFinder.status.collectAsState()
    // Works either way; without this permission Android only hides its notifications.
    val askNotification = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    Panel(title = "Find my phone") {
        FeatureSlot(onHeadset, onRefresh, enabled) { headset ->
            ToggleRow("Ring this phone from the headset", headset && inApp, enabled) { on ->
                onChange(on)
                if (on && Build.VERSION.SDK_INT >= 33 &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                ) askNotification.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            Hint(if (neckband) "Press the play/pause button four times quickly." else "Tap the left or right earbud four times quickly.")
            Hint(
                if (headset && inApp && status == FinderStatus.FAILED) "This phone does not let Aerobuds run in the background, so this will not work."
                else "Aerobuds stays connected in the background for this, so the maker’s app can’t control the headset meanwhile. After a phone restart, open Aerobuds once. Some phones also stop it when you swipe Aerobuds away from recent apps; open it again to turn it back on.",
            )
            if (headset && inApp && status != FinderStatus.FAILED) LinkButton("Test the ringing", PhoneFinder::startRinging)
        }
    }
}

/** Shown over any page while the phone rings. */
@Composable
fun RingingDialog() {
    val ringing by PhoneFinder.ringing.collectAsState()
    if (ringing) ConfirmDialog(
        "Phone is ringing", "Your headset is looking for this phone.", "Stop ringing",
        PhoneFinder::stopRinging, PhoneFinder::stopRinging, dismiss = null,
    )
}
