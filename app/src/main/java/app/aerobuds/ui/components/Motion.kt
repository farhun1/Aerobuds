package app.aerobuds.ui.components

import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner

private const val FRAME_MS = 33L

/** False when the user turned animations off in the system settings. */
@Composable
fun rememberMotionEnabled(): Boolean {
    val resolver = LocalContext.current.contentResolver
    fun read() = Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f
    var enabled by remember { mutableStateOf(read()) }
    DisposableEffect(resolver) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                enabled = read()
            }
        }
        resolver.registerContentObserver(Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, observer)
        enabled = read()
        onDispose { resolver.unregisterContentObserver(observer) }
    }
    return enabled
}

/** Reports whether any part of the element is inside the window, so scrolled-away animations can stop. */
fun Modifier.trackVisible(onChange: (Boolean) -> Unit): Modifier =
    onGloballyPositioned { onChange(!it.boundsInWindow().isEmpty) }

/**
 * A 0..1 value that repeats every [periodMillis]. No frames are requested while [run] is false,
 * the app is stopped or system animations are off. Read it in a draw block only.
 */
@Composable
fun rememberPhase(periodMillis: Int, run: Boolean): State<Float> {
    val motion = rememberMotionEnabled()
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    val active = run && motion && lifecycle.isAtLeast(Lifecycle.State.STARTED)
    val phase = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(active, periodMillis) {
        // The same value again draws nothing, so rounding the time down caps the drawing at 30 frames a second.
        while (active) withFrameMillis { phase.floatValue = ((it - it % FRAME_MS) % periodMillis) / periodMillis.toFloat() }
    }
    return phase
}
