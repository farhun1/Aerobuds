package app.aerobuds.fastpair

import app.aerobuds.headset.Brand
import app.aerobuds.headset.Channel
import app.aerobuds.headset.Wire

object FastPair : Brand {
    const val SERVICE = "df21fe2c-2515-4fdb-8886-f12c4d67927c"

    override val summary = "Standard features (Fast Pair)"
    override val busy = "The earphones did not open their Fast Pair channel. Check that they are connected, then tap Connect."
    override fun channel(name: String, uuids: Set<String>) = Channel.Rfcomm(SERVICE).takeIf { SERVICE in uuids }
    override fun open(wire: Wire, name: String) = FpHeadset(wire)
}
