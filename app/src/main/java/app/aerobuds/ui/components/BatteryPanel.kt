package app.aerobuds.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import app.aerobuds.ui.theme.Aero
import kotlin.math.roundToInt

class BatteryCell(val label: String, val percent: Int, val charging: Boolean)

/** One battery is drawn large next to [glyph]; several share the row, or stack when the font is large. */
@Composable
fun BatteryPanel(cells: List<BatteryCell>, glyph: List<String>) {
    Panel(title = "Battery") {
        val one = cells.singleOrNull()
        when {
            one != null -> Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Battery(one, true, Modifier.weight(1f))
                DotGlyph(glyph, Modifier.padding(start = 16.dp).width(104.dp))
            }
            LocalDensity.current.fontScale > 1.2f -> cells.forEach { Battery(it, false, Modifier.fillMaxWidth()) }
            else -> Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) { cells.forEach { Battery(it, false, Modifier.weight(1f)) } }
        }
    }
}

@Composable
private fun Battery(cell: BatteryCell, large: Boolean, modifier: Modifier) {
    val percent = cell.percent.coerceIn(0, 100)
    var visible by remember { mutableStateOf(true) }
    val phase = rememberPhase(1600, cell.charging && visible)
    Column(
        modifier.trackVisible { visible = it }.clearAndSetSemantics {
            contentDescription = "${cell.label} battery $percent percent" + if (cell.charging) ", charging" else ""
        },
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row {
            Text("$percent", Modifier.alignByBaseline(), style = if (large) MaterialTheme.typography.displayLarge else MaterialTheme.typography.displaySmall, maxLines = 1)
            Text("%", Modifier.alignByBaseline().padding(start = 2.dp), style = if (large) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleLarge, color = Aero.TextDim)
        }
        val low = percent <= 15 && !cell.charging
        Canvas(Modifier.fillMaxWidth().height(8.dp)) {
            val dots = if (large) 20 else 10
            val lit = (percent * dots / 100f).roundToInt().coerceAtLeast(if (percent > 0) 1 else 0)
            val step = size.width / dots
            val radius = minOf(size.height, step * 0.72f) / 2
            repeat(dots) { i ->
                val color = when {
                    i < lit -> if (low) Aero.Red else Aero.Text
                    // The next dot blinks while it charges.
                    i == lit && cell.charging && phase.value < 0.5f -> Aero.Red
                    else -> Aero.Line
                }
                drawCircle(color, radius, Offset(step * i + radius, size.height / 2))
            }
        }
        val state = if (cell.charging) "Charging" else if (low) "Low" else null
        val text = if (large) state else listOfNotNull(cell.label, state).joinToString(" · ")
        if (text != null) Text(text, style = MaterialTheme.typography.labelLarge, color = Aero.TextDim)
    }
}
