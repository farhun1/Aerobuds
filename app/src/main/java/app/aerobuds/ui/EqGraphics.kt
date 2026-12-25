package app.aerobuds.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import app.aerobuds.audio.smoothCurve
import app.aerobuds.ui.theme.Aero
import kotlin.math.roundToInt

@Composable
fun EqCurve(gains: List<Int>, min: Int, max: Int, modifier: Modifier = Modifier) {
    Canvas(modifier.fillMaxWidth().height(96.dp)) {
        if (gains.size < 2 || max <= min) return@Canvas
        // A field of dots, lit from the zero line to the curve, whose end is red.
        val step = 8.dp.toPx()
        val rows = (size.height / step).toInt() / 2
        val columns = (size.width / step).toInt()
        val curve = smoothCurve(gains.map { it.toFloat() })
        val span = maxOf(max, -min).toFloat()
        val left = (size.width - (columns - 1) * step) / 2
        repeat(columns) { c ->
            val x = left + c * step
            // Each band sits in the middle of its slider's column, as below.
            val at = ((x / size.width * gains.size - 0.5f) / (gains.size - 1)).coerceIn(0f, 1f) * (curve.size - 1)
            val i = at.toInt().coerceAtMost(curve.size - 2)
            val end = ((curve[i] + (curve[i + 1] - curve[i]) * (at - i)) / span * rows).roundToInt()
            for (r in -rows..rows) {
                val lit = r in 0..end || r in end..0
                val color = if (r == end) Aero.Red else if (lit) Aero.Text else Aero.Line
                drawCircle(color, step * if (lit) 0.32f else 0.16f, Offset(x, center.y - r * step))
            }
        }
    }
}

/** The curve with one slider under each band. */
@Composable
fun EqBands(frequencies: List<Int>, gains: List<Int>, min: Int, max: Int, enabled: Boolean, onGain: (Int, Int) -> Unit) {
    val bands = frequencies.size.coerceAtLeast(1)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // Bands keep a 48dp touch width; more bands than fit scroll sideways.
        val column = max(48.dp, maxWidth / bands)
        Box(Modifier.horizontalScroll(rememberScrollState())) {
            Column(Modifier.width(column * bands)) {
                EqCurve(gains, min, max)
                Row {
                    gains.forEachIndexed { i, gain ->
                        BandSlider(frequencies[i], gain, min, max, { onGain(i, it) }, enabled, Modifier.width(column))
                    }
                }
            }
        }
    }
}

/** A vertical 1 dB slider usable by touch, keyboard and screen reader. */
@Composable
fun BandSlider(frequency: Int, value: Int, min: Int, max: Int, onChange: (Int) -> Unit, enabled: Boolean, modifier: Modifier = Modifier) {
    val set by rememberUpdatedState(onChange)
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    var height by remember { mutableIntStateOf(0) }
    var dragY by remember { mutableFloatStateOf(0f) }
    val pad = with(LocalDensity.current) { 12.dp.toPx() }
    fun at(y: Float): Int {
        val fraction = ((y - pad) / (height - 2 * pad).coerceAtLeast(1f)).coerceIn(0f, 1f)
        return (max - fraction * (max - min)).roundToInt()
    }
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(gainLabel(value), style = MaterialTheme.typography.labelLarge, maxLines = 1)
        Canvas(
            Modifier.fillMaxWidth().height(200.dp)
                .semantics {
                    contentDescription = "$frequency hertz"
                    stateDescription = "${gainLabel(value)} decibels"
                    progressBarRangeInfo = ProgressBarRangeInfo(value.toFloat(), min.toFloat()..max.toFloat(), (max - min - 1).coerceAtLeast(0))
                    if (!enabled) disabled()
                    else setProgress { target -> set(target.roundToInt().coerceIn(min, max)); true }
                }
                .onKeyEvent {
                    if (!enabled) return@onKeyEvent false
                    val delta = when (it.key) {
                        Key.DirectionUp -> 1
                        Key.DirectionDown -> -1
                        else -> return@onKeyEvent false
                    }
                    if (it.type == KeyEventType.KeyDown) set((value + delta).coerceIn(min, max))
                    true
                }
                .focusable(enabled, interactionSource = interaction)
                .onSizeChanged { height = it.height }
                .pointerInput(min, max, pad, enabled) { if (enabled) detectTapGestures { set(at(it.y)) } }
                .draggable(
                    rememberDraggableState { delta ->
                        dragY += delta
                        set(at(dragY))
                    },
                    Orientation.Vertical,
                    enabled,
                    onDragStarted = { dragY = it.y },
                ),
        ) {
            val x = size.width / 2
            fun y(v: Int) = pad + (size.height - 2 * pad) * (max - v) / (max - min).coerceAtLeast(1)
            val zero = y(0.coerceIn(min, max))
            val thumb = Offset(x, y(value))
            val spacing = (size.height - 2 * pad) / (max - min).coerceAtLeast(1)
            val lit = if (enabled) Aero.Text else Aero.TextDim
            drawLine(Aero.TextDim, Offset(x - 9.dp.toPx(), zero), Offset(x + 9.dp.toPx(), zero), 1.dp.toPx())
            for (v in min..max) {
                val on = v in 0..value || v in value..0
                drawCircle(if (on) lit else Aero.Line, minOf(3.dp.toPx(), spacing * 0.36f), Offset(x, y(v)))
            }
            drawCircle(lit, 11.dp.toPx(), thumb)
            drawCircle(if (enabled) Aero.Red else Aero.Line, 4.dp.toPx(), thumb)
            if (focused) drawRect(Aero.Text, Offset.Zero, Size(size.width, size.height), style = Stroke(2.dp.toPx()))
        }
        Text(frequencyLabel(frequency), style = MaterialTheme.typography.labelMedium, color = Aero.TextDim, maxLines = 1)
    }
}
