package app.aerobuds.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.aerobuds.headset.Look
import app.aerobuds.ui.theme.Aero
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot

/**
 * A field of dots with the listener as the red one. Off: a still field. Transparency: waves reach the listener.
 * Noise cancelling: waves die out at a ring and the inside stays dark.
 */
@Composable
fun NoiseVisual(look: Look, modifier: Modifier = Modifier) {
    var visible by remember { mutableStateOf(true) }
    val phase = rememberPhase(
        if (look == Look.TRANSPARENCY) 1800 else 1400,
        visible && (look == Look.TRANSPARENCY || look == Look.CANCELLING),
    )
    val description = when (look) {
        Look.UNKNOWN -> "Noise control mode unknown"
        Look.OFF -> "Noise control off"
        Look.TRANSPARENCY -> "Transparency: outside sound comes in"
        Look.CANCELLING -> "Noise cancelling: outside sound is blocked"
    }
    Canvas(modifier.fillMaxWidth().height(148.dp).trackVisible { visible = it }.semantics { contentDescription = description }) {
        val step = 9.dp.toPx()
        // Odd counts put one dot exactly in the centre.
        val halfColumns = ((size.width / step - 1) / 2).toInt()
        val halfRows = ((size.height / step - 1) / 2).toInt()
        val shell = halfRows * 0.72f
        val shift = phase.value
        for (row in -halfRows..halfRows) for (column in -halfColumns..halfColumns) {
            val d = hypot(row.toFloat(), column.toFloat())
            // Waves move inwards, one every six dots.
            val wave = ((1 + cos(2 * PI.toFloat() * (d / 6f + shift))) / 2).let { it * it }
            val edge = 1f - (d / halfColumns).coerceIn(0f, 1f)
            val light = when (look) {
                Look.UNKNOWN -> 0f
                Look.OFF -> 0.25f * edge
                Look.TRANSPARENCY -> wave * (0.25f + 0.75f * edge)
                Look.CANCELLING -> when {
                    abs(d - shell) < 0.6f -> 1f
                    d < shell -> 0f
                    else -> wave * 0.55f * ((d - shell) / (halfColumns - shell)).coerceIn(0f, 1f)
                }
            }
            val at = Offset(center.x + column * step, center.y + row * step)
            if (d == 0f && look != Look.UNKNOWN) drawCircle(Aero.Red, step * 0.5f, at)
            else drawCircle(Aero.Text.copy(alpha = 0.12f + 0.88f * light), step * (0.14f + 0.2f * light), at)
        }
    }
}
