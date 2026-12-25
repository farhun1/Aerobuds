package app.aerobuds.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.aerobuds.headset.HostAction
import app.aerobuds.realme.Feature
import app.aerobuds.realme.Host
import app.aerobuds.realme.HostState
import app.aerobuds.ui.components.*

private const val WARNING =
    "If this entry is this phone, the connection to the headset drops. The app cannot always tell which entry is this phone."

@Composable
fun HostsScreen(hosts: Feature<List<Host>>, enabled: Boolean, act: Act, onRefresh: () -> Unit) {
    // Held only while the dialog is open; never saved, so addresses do not leave memory.
    var pending by remember { mutableStateOf<Pair<Host, HostAction>?>(null) }
    Hint("Disconnecting or forgetting this phone drops the connection, and the app cannot always tell which entry is this phone.")
    if (hosts !is Feature.Value) {
        if (hosts == Feature.Unsupported) Hint("This headset does not list its devices.")
        else Panel { FeatureSlot(hosts, onRefresh, enabled) {} }
    } else {
        if (hosts.value.isEmpty()) Hint("The headset reported no devices.")
        hosts.value.forEach { host ->
            val name = displayName(host.name)
            Panel {
                Text(name, style = MaterialTheme.typography.titleMedium)
                Hint(
                    when (host.state) {
                        HostState.DISCONNECTED -> "Not connected"
                        HostState.CONNECTING -> "Connecting…"
                        HostState.CONNECTED -> "Connected"
                    },
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val off = host.state == HostState.DISCONNECTED
                    val verb = if (off) "Connect" else "Disconnect"
                    SecondaryButton(
                        verb, { if (off) act { hostAction(host, HostAction.CONNECT) } else pending = host to HostAction.DISCONNECT },
                        Modifier.semantics { contentDescription = "$verb $name" }, enabled,
                    )
                    LinkButton("Forget", { pending = host to HostAction.FORGET }, Modifier.semantics { contentDescription = "Forget $name" }, enabled)
                }
            }
        }
    }
    pending?.let { (host, action) ->
        val verb = if (action == HostAction.FORGET) "Forget" else "Disconnect"
        ConfirmDialog(
            "$verb ${displayName(host.name)}?", WARNING, verb,
            { pending = null; act { hostAction(host, action) } }, { pending = null },
        )
    }
}
