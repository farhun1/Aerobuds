package app.aerobuds.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.aerobuds.ui.theme.Aero

/** Single choice. The picked pill is white and carries a red dot, so colour is not the only sign. */
@Composable
fun ChoiceGroup(labels: List<String>, selected: Int, enabled: Boolean, onPick: (Int) -> Unit, vertical: Boolean = false) {
    val item: @Composable (Int, Modifier) -> Unit = { i, modifier ->
        val on = i == selected
        Row(
            modifier.heightIn(min = 48.dp).alpha(if (enabled) 1f else 0.5f).clip(RoundedCornerShape(24.dp))
                .background(if (on) Aero.Text else Aero.PanelHigh)
                .selectable(on, enabled, Role.RadioButton) { if (!on) onPick(i) }
                .padding(horizontal = 18.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (on) Dot(Aero.Red)
            Text(labels[i], color = if (on) Aero.Ink else Aero.Text, style = MaterialTheme.typography.labelLarge)
        }
    }
    if (vertical) {
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            labels.indices.forEach { item(it, Modifier.fillMaxWidth()) }
        }
    } else {
        FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            labels.indices.forEach { item(it, Modifier) }
        }
    }
}

/** A few short choices side by side in one bar: parts of a page, or with [Role.RadioButton] the values of a setting. */
@Composable
fun Segments(labels: List<String>, selected: Int, onPick: (Int) -> Unit, enabled: Boolean = true, role: Role = Role.Tab, color: Color = Aero.Panel) {
    // Large text would be cut inside words, so it gets pills that wrap instead.
    if (LocalDensity.current.fontScale > 1.15f) return ChoiceGroup(labels, selected, enabled, onPick)
    Row(
        Modifier.fillMaxWidth().height(IntrinsicSize.Min).alpha(if (enabled) 1f else 0.5f).clip(RoundedCornerShape(28.dp)).background(color)
            .selectableGroup().padding(4.dp),
    ) {
        labels.forEachIndexed { i, label ->
            val on = i == selected
            Box(
                Modifier.weight(1f).fillMaxHeight().heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp))
                    .background(if (on) Aero.Text else Color.Transparent)
                    .selectable(on, enabled, role) { if (!on) onPick(i) }
                    .padding(horizontal = 4.dp, vertical = 8.dp),
                Alignment.Center,
            ) { Text(label, color = if (on) Aero.Ink else Aero.Text, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center) }
        }
    }
}

@Composable
fun Dot(color: Color, modifier: Modifier = Modifier) = Box(modifier.size(8.dp).clip(CircleShape).background(color))

/** The whole row is the switch, so the target is large and the label is read with the state. */
@Composable
fun ToggleRow(label: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(label, Modifier.weight(1f))
        Switch(
            checked, null, enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White, checkedTrackColor = Aero.Red, checkedBorderColor = Aero.Red,
                uncheckedThumbColor = Aero.TextDim, uncheckedTrackColor = Aero.PanelHigh, uncheckedBorderColor = Aero.PanelHigh,
                disabledCheckedThumbColor = Color.White.copy(alpha = 0.6f), disabledCheckedTrackColor = Aero.Red.copy(alpha = 0.5f),
                disabledUncheckedTrackColor = Aero.PanelHigh, disabledUncheckedBorderColor = Aero.PanelHigh,
            ),
        )
    }
}

/** A switch as a tile: white with "On", or dark with "Off". */
@Composable
fun ToggleTile(label: String, checked: Boolean, enabled: Boolean, modifier: Modifier = Modifier, onChange: (Boolean) -> Unit) {
    Column(
        modifier.heightIn(min = 112.dp).alpha(if (enabled) 1f else 0.6f).clip(RoundedCornerShape(24.dp))
            .background(if (checked) Aero.Text else Aero.Panel)
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
            .padding(16.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Dot(if (checked) Aero.Red else Aero.Line)
            Text(if (checked) "On" else "Off", color = if (checked) Color(0xFF4A4A4A) else Aero.TextDim, style = MaterialTheme.typography.labelLarge)
        }
        Text(label, Modifier.padding(top = 12.dp), color = if (checked) Aero.Ink else Aero.Text)
    }
}

/** Two equal columns, or one when the font is large. */
@Composable
fun <T> TileGrid(items: List<T>, tile: @Composable (T, Modifier) -> Unit) {
    val columns = if (LocalDensity.current.fontScale > 1.3f) 1 else 2
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        items.chunked(columns).forEach { row ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { tile(it, Modifier.weight(1f).fillMaxHeight()) }
                if (row.size < columns) Spacer(Modifier.weight(1f))
            }
        }
    }
}
