package app.aerobuds.ui

import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import app.aerobuds.realme.FitTest
import app.aerobuds.ui.components.*
import app.aerobuds.ui.theme.Aero
import kotlinx.coroutines.delay

private const val TIMEOUT_MS = 30_000L

@Composable
fun FitTestScreen(test: FitTest, enabled: Boolean, onStart: () -> Unit, onCancel: () -> Unit, onRetry: () -> Unit) {
    val running = test == FitTest.Running
    var attempt by remember { mutableIntStateOf(0) }
    var timedOut by remember { mutableStateOf(false) }
    LaunchedEffect(running, attempt) {
        timedOut = false
        if (running) {
            delay(TIMEOUT_MS)
            timedOut = true
        }
    }
    Panel {
        Text("Put both earbuds in and sit somewhere quiet. The headset plays a short sound and checks how well each tip seals.")
        when (test) {
            FitTest.Idle -> PrimaryButton("Start test", onStart, enabled = enabled)
            FitTest.Running -> {
                Status(if (timedOut) "No result after 30 seconds." else "Testing… keep still.")
                if (timedOut) PrimaryButton("Retry", { attempt++; onRetry() }, enabled = enabled)
                SecondaryButton("Cancel", onCancel)
            }
            FitTest.NotWorn -> {
                Status("The headset says it is not being worn. Put both earbuds in and try again.")
                PrimaryButton("Try again", onStart, enabled = enabled)
            }
            FitTest.Failed -> {
                Status("The test failed.")
                PrimaryButton("Try again", onStart, enabled = enabled)
            }
            is FitTest.Result -> {
                Ear("Left", test.leftGood)
                Ear("Right", test.rightGood)
                PrimaryButton("Run again", onStart, enabled = enabled)
            }
        }
    }
}

@Composable
private fun Status(text: String) {
    Text(text, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
}

@Composable
private fun Ear(side: String, good: Boolean) {
    Text(
        if (good) "✓ $side ear: good seal." else "✕ $side ear: adjust the earbud or try another tip size.",
        color = if (good) Aero.Text else Aero.Error,
    )
}
