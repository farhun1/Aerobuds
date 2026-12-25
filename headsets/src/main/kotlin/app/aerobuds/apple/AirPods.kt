package app.aerobuds.apple

import app.aerobuds.headset.Brand
import app.aerobuds.headset.Channel
import app.aerobuds.headset.Wire

/** AirPods, and Beats that speak the same language. */
object AirPods : Brand {
    override val summary = "Noise control and settings, not yet tested"
    override val busy = "The AirPods did not open their control channel. Check that they are connected to this phone, then tap Connect."
    override val notice = "Aerobuds has not been tested with AirPods yet. They confirm only noise control changes; tap Refresh to read the other settings back."
    override val limits = "Firmware updates, the hearing test and hearing aid need an iPhone, iPad or Mac."

    override fun channel(name: String, uuids: Set<String>) =
        Channel.L2cap(Aap.CHANNEL).takeIf { Aap.SERVICE in uuids || (uuids.isEmpty() && name.contains("AirPods", true)) }

    override fun open(wire: Wire, name: String) = AirHeadset(wire)
}
