package app.aerobuds.realme

import app.aerobuds.headset.Channel
import app.aerobuds.headset.Route
import app.aerobuds.headset.Support
import app.aerobuds.headset.bytes
import app.aerobuds.headset.hex
import app.aerobuds.realme.Feature.Value
import org.junit.Assert.*
import org.junit.Test

/** The replies are the ones owners recorded from their earbuds. */
class OnePlusTest {
    private fun profile(name: String, service: String = RealmeProfile.SERVICE) = Support.of(name, setOf(service, Channel.SPP)).profile!!

    /** Answers the noise questions with [mode] and [cycle], as bits, lowest byte first. */
    private inner class Buds(name: String) {
        var mode = hex("08")
        var cycle = hex("06")
        /** What they report after a change, by what they were sent. */
        var reports = mapOf<String, String>()
        var afterChange: () -> Unit = {}
        val sent = mutableListOf<String>()
        val headset = RealmeHeadset(profile(name), ::answer, {}).also { assertTrue(it.refresh()) }

        private fun text(d: ByteArray) = d.joinToString("") { "%02x".format(it) }

        private fun answer(cmd: Int, d: ByteArray): ByteArray? = when (cmd) {
            Tl.CAPABILITIES -> bytes(0) + ByteArray(8) { -1 }
            Tl.ANC -> if (d[0].toInt() == 2) bytes(0, 2, 1) + cycle else bytes(0, 1, 1) + mode
            Tl.SET_ANC -> {
                sent += text(d)
                val value = d.copyOfRange(2, d.size)
                if (d[0].toInt() == 2) cycle = value else mode = reports[text(value)]?.let(::hex) ?: value
                afterChange()
                bytes(0)
            }
            else -> null
        }
    }

    @Test fun readsWhatRealEarbudsReported() {
        fun mode(name: String, report: String) = Buds(name).run { mode = hex(report); headset.refresh(); headset.state.anc }
        for (name in listOf("OnePlus Buds 4", "OnePlus Buds Pro 2", "OnePlus Nord Buds 3 Pro")) {
            assertEquals(Value(AncMode.OFF), mode(name, "08"))
            assertEquals(Value(AncMode.TRANSPARENCY), mode(name, "0001"))
            assertEquals(Value(AncMode.NC_DEEP), mode(name, "10"))
            assertEquals(Value(AncMode.NC_MEDIUM), mode(name, "2000"))
            assertEquals(Value(AncMode.NC_LIGHT), mode(name, "40"))
            assertEquals(Value(AncMode.NC_SMART), mode(name, "80"))
        }
        assertEquals(Value(AncMode.ADAPTIVE), mode("OnePlus Buds 4", "0008"))
        for (strength in listOf("0010", "0020", "0040")) assertEquals(Value(AncMode.ADAPTIVE), mode("OnePlus Buds Pro 4", strength))
        assertEquals("not a mode it has", Feature.Unavailable, mode("OnePlus Buds 4", "0080"))
    }

    @Test fun sendsTheModesOwnNumbers() {
        val b = Buds("OnePlus Buds 4")
        b.reports = mapOf("01" to "08", "04" to "0001")
        val modes = listOf(AncMode.TRANSPARENCY, AncMode.NC_LIGHT, AncMode.NC_MEDIUM, AncMode.NC_DEEP, AncMode.NC_SMART, AncMode.ADAPTIVE, AncMode.OFF)
        modes.forEach { assertNull(it.name, b.headset.setAnc(it)) }
        assertEquals(listOf("010104", "010140", "010120", "010110", "010180", "01010008", "010101"), b.sent)
    }

    @Test fun noiseButton() {
        val b = Buds("OnePlus Nord Buds 3 Pro")
        assertEquals(Value(NoiseCycle.TRANSPARENCY_NC), b.headset.state.noiseCycle)
        listOf(NoiseCycle.OFF_NC, NoiseCycle.OFF_TRANSPARENCY, NoiseCycle.ALL).forEach { assertNull(b.headset.setNoiseCycle(it)) }
        assertEquals(listOf("020103", "020105", "020107"), b.sent)
    }

    /** The Nord Buds 3 Pro answer with the strength Smart settled on; only their own message says that it is Smart. */
    @Test fun smartIsConfirmedByMessage() {
        val b = Buds("OnePlus Nord Buds 3 Pro")
        b.reports = mapOf("80" to "40")
        assertNotNull("not confirmed", b.headset.setAnc(AncMode.NC_SMART))
        b.afterChange = { b.headset.onNotify(bytes(3, 1, 1, 0x80)) }
        assertNull(b.headset.setAnc(AncMode.NC_SMART))
        b.headset.onNotify(bytes(3, 4, 1, 0x20)) // the strength of the moment
        assertEquals(Value(AncMode.NC_SMART), b.headset.state.anc)
        b.afterChange = {}
        assertNull(b.headset.setAnc(AncMode.NC_LIGHT))
        assertEquals(Value(AncMode.NC_LIGHT), b.headset.state.anc)
    }

    @Test fun waitsUntilTheChangeIsMade() {
        val b = Buds("OnePlus Buds 3")
        b.reports = mapOf("10" to "08")
        b.afterChange = { Thread { Thread.sleep(150); b.mode = hex("10") }.start() }
        assertNull(b.headset.setAnc(AncMode.NC_DEEP))
    }

    @Test fun modelsWithTheirOwnNumbers() {
        val b = Buds("OnePlus Nord Buds 3")
        b.reports = emptyMap()
        assertEquals("one strength only", 3, b.headset.profile.ancModes.size)
        listOf(AncMode.OFF, AncMode.NC_DEEP, AncMode.TRANSPARENCY).forEach { assertNull(b.headset.setAnc(it)) }
        assertEquals(listOf("010102", "010101", "010104"), b.sent)
    }

    /** A wrong guess would switch to another mode than the one tapped. */
    @Test fun noGuessingForUnlistedModels() {
        for (name in listOf("OnePlus Buds 9", "OPPO Enco X")) {
            val p = profile(name)
            assertFalse(p.hasAnc)
            assertTrue(p.presets.isEmpty())
        }
        assertTrue("realme speaks its own language", profile("realme Buds Future").hasAnc)
    }

    @Test fun olderModelsUseAnotherService() {
        val old = "00001107-d102-11e1-9b23-00025b00a5a5"
        val route = Support.of("OnePlus Bullets Wireless Z2 ANC", setOf(old, Channel.SPP)).routes.single() as Route.Realme
        assertEquals(Channel.Rfcomm(old), route.channel)
        assertTrue(route.profile.neckband)
        assertTrue("other brands use this service for something else", Support.of("Some Buds", setOf(old, Channel.SPP)).routes.isEmpty())
    }

    @Test fun presetsAndBands() {
        assertEquals(mapOf(3 to "Balanced", 4 to "Serenade", 5 to "Bass"), profile("OnePlus Nord Buds 3 Pro").presets)
        assertEquals("Serenade", profile("oneplus buds 4").presets[1])
        assertEquals(10, profile("OnePlus Buds Pro 4").eqFrequencies.size)
        assertEquals(6, profile("OnePlus Buds 4").eqFrequencies.size)
    }
}
