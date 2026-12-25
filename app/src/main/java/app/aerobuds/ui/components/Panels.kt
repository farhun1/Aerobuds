package app.aerobuds.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.aerobuds.realme.Feature
import app.aerobuds.ui.theme.Aero

/** Scrolling page body, centred and width-limited so landscape stays readable. */
@Composable
fun ScreenColumn(content: @Composable ColumnScope.() -> Unit) {
    Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = 16.dp).padding(top = 8.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }
}

val PanelShape = RoundedCornerShape(28.dp)

/** A flat card. */
@Composable
fun Panel(modifier: Modifier = Modifier, title: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().background(Aero.Panel, PanelShape).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (title != null) Heading(title)
        content()
    }
}

/** A card that opens another page. */
@Composable
fun NavPanel(title: String, hint: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(PanelShape).background(Aero.Panel)
            .clickable(onClickLabel = "Open", role = Role.Button, onClick = onClick).padding(18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Heading(title)
            Hint(hint)
        }
        ArrowCircle(forward = true)
    }
}

@Composable
private fun ArrowCircle(forward: Boolean) {
    Canvas(Modifier.size(44.dp).background(if (forward) Aero.PanelHigh else Aero.Panel, CircleShape)) {
        val dir = if (forward == (layoutDirection == LayoutDirection.Ltr)) 1 else -1
        val r = 7.dp.toPx()
        val tip = center + Offset(r * dir, 0f)
        val width = 2.dp.toPx()
        drawLine(Aero.Text, center - Offset(r * dir, 0f), tip, width, StrokeCap.Round)
        for (side in listOf(-1, 1)) drawLine(Aero.Text, tip, tip + Offset(-r * 0.8f * dir, r * 0.8f * side), width, StrokeCap.Round)
    }
}

/** [label] says where it leads. */
@Composable
fun BackButton(label: String, onClick: () -> Unit, enabled: Boolean = true) {
    Box(
        Modifier.size(48.dp).clip(CircleShape).clickable(enabled, role = Role.Button, onClick = onClick).semantics { contentDescription = label },
        Alignment.Center,
    ) { ArrowCircle(forward = false) }
}

@Composable
fun Heading(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)

@Composable
fun ScreenTitle(text: String) =
    Text(text, Modifier.padding(vertical = 4.dp).semantics { heading() }, style = MaterialTheme.typography.headlineMedium)

@Composable
fun Hint(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier, style = MaterialTheme.typography.bodyMedium, color = Aero.TextDim)

@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Button(onClick, modifier.heightIn(min = 48.dp), enabled) { Text(text) }
}

@Composable
fun SecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Button(
        onClick, modifier.heightIn(min = 48.dp), enabled,
        colors = ButtonDefaults.buttonColors(containerColor = Aero.PanelHigh, contentColor = Aero.Text),
    ) { Text(text) }
}

@Composable
fun LinkButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    TextButton(onClick, modifier.heightIn(min = 48.dp), enabled) { Text(text) }
}

/** Shows a value, or says why there is none. An unread value is never drawn as "off". */
@Composable
fun <T> FeatureSlot(feature: Feature<T>, onRefresh: () -> Unit, enabled: Boolean, content: @Composable (T) -> Unit) {
    when (feature) {
        is Feature.Value -> content(feature.value)
        Feature.Unknown -> Hint("— not read yet")
        Feature.Unavailable -> Unreadable(onRefresh, enabled)
        Feature.Unsupported -> Unit
    }
}

@Composable
fun Unreadable(onRefresh: () -> Unit, enabled: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Hint("Couldn’t read", Modifier.weight(1f))
        LinkButton("Refresh", onRefresh, enabled = enabled)
    }
}

@Composable
fun ConfirmDialog(title: String, text: String, confirm: String, onConfirm: () -> Unit, onDismiss: () -> Unit, dismiss: String? = "Cancel") {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) { Text(text) } },
        confirmButton = { LinkButton(confirm, onConfirm) },
        dismissButton = dismiss?.let { { LinkButton(it, onDismiss) } },
    )
}
