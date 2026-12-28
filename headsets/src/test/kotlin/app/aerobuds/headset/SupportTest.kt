package app.aerobuds.headset

import app.aerobuds.apple.Aap
import app.aerobuds.apple.AirPods
import app.aerobuds.edifier.Edifier
import app.aerobuds.fastpair.FastPair
import app.aerobuds.honor.Honor
import app.aerobuds.nothing.NothingTech
import app.aerobuds.oraimo.Oraimo
import app.aerobuds.realme.RealmeProfile
import app.aerobuds.soundcore.Soundcore
import org.junit.Assert.*
import org.junit.Test

class SupportTest {
    private val realme = "realme"
    private val oplus = RealmeProfile.SERVICE

    /** The ways that are tried, in order. */
    private fun ways(name: String, vararg uuids: String): List<Any> =
        Support.of(name, uuids.toSet()).routes.map { (it as? Route.Of)?.brand ?: (it as? Route.Shared)?.device?.brand ?: realme }

    @Test fun everyDeviceGetsTheBestWayItOffers() {
        assertEquals(listOf(realme), ways("realme Buds Air7", FastPair.SERVICE))
        assertEquals(listOf(realme, FastPair), ways("OPPO Enco X", oplus, Channel.SPP, FastPair.SERVICE))
        assertEquals(listOf(realme), ways("realme Buds Future"))
        assertEquals(listOf(FastPair), ways("Some Brand Buds", FastPair.SERVICE, Channel.SPP))
        assertEquals(emptyList<Any>(), ways("Some Speaker", Channel.SPP))
        assertTrue(Support.of("OnePlus Buds", setOf(oplus, Channel.SPP)).profile!!.selfUuid)
        assertFalse(Support.of("realme Buds Future", setOf(oplus, Channel.SPP)).profile!!.selfUuid)
        assertFalse(Support.of("realme Buds Air7", emptySet()).profile!!.tested)
    }

    @Test fun airPods() {
        assertEquals(listOf(AirPods), ways("Sam’s earphones", Aap.SERVICE))
        assertEquals(listOf(AirPods), ways("Sam’s AirPods Pro"))
        assertEquals("a copy without Apple's service", emptyList<Any>(), ways("AirPods Pro", Channel.SPP))
    }

    @Test fun soundcoreHonorAndOraimo() {
        val own = "0cf12d31-fac3-4553-bd80-d6832e7b3947"
        assertEquals("whatever its name is", listOf(Soundcore, FastPair), ways("Sam’s buds", own, Channel.SPP, FastPair.SERVICE))
        assertEquals(Channel.Rfcomm(own), (Support.of("soundcore Liberty 4 NC", setOf(Channel.SPP, own)).routes[0] as Route.Of).channel)
        listOf("Soundcore Life Q30", "Life Note 3", "Anker Soundcore Liberty 2 Pro", "Liberty 4").forEach { assertEquals(it, listOf(Soundcore), ways(it, Channel.SPP)) }
        listOf("Lifeline Radio", "Banker Car Kit", "Liberty Speaker").forEach { assertEquals(it, emptyList<Any>(), ways(it, Channel.SPP)) }
        listOf("soundcore Space One", "Soundcore Life Q30", "Soundcore Q20i", "soundcore Space Q45").forEach { assertEquals(it, Shape.HEADPHONES, Shape.of(it)) }
        listOf("soundcore Space A40", "soundcore Life P3", "soundcore P20i").forEach { assertEquals(it, Shape.EARBUDS, Shape.of(it)) }
        assertEquals(listOf(Honor, FastPair), ways("HONOR Earbuds X10 Pro", Channel.SPP, FastPair.SERVICE))
        assertEquals(listOf(Oraimo), ways("oraimo FreePods 4", Channel.SPP))
        assertEquals(emptyList<Any>(), ways("oraimo FreePods 4"))
    }

    @Test fun nothingAndEdifier() {
        assertEquals("whatever its name is", listOf(NothingTech, FastPair), ways("Sam’s buds", NothingTech.SERVICE, Channel.SPP, FastPair.SERVICE))
        assertEquals("Fast Pair alone", listOf(FastPair), ways("CMF Buds 2", FastPair.SERVICE))
        assertEquals(listOf(Edifier, FastPair), ways("EDIFIER LolliClip", Edifier.SERVICE, FastPair.SERVICE))
        assertEquals(listOf(FastPair), ways("Redmi Buds 6 Active", FastPair.SERVICE, Channel.SPP))
        listOf("Nothing Headphone (1)", "CMF Headphone Pro", "EDIFIER W820NB Plus", "EDIFIER W860NB Pro", "Edifier WH700NB").forEach { assertEquals(it, Shape.HEADPHONES, Shape.of(it)) }
        listOf("CMF Neckband Pro", "EDIFIER W200BT Plus").forEach { assertEquals(it, Shape.NECKBAND, Shape.of(it)) }
        listOf("Nothing Ear (a)", "CMF Buds 2a", "EDIFIER W240TN", "EDIFIER X5 Pro", "EDIFIER NeoBuds Pro 2").forEach { assertEquals(it, Shape.EARBUDS, Shape.of(it)) }
    }

    @Test fun neckbandsAreRecognisedByName() {
        val neckbands = listOf(
            "OnePlus Bullets Wireless Z2", "OnePlus Bullets Wireless Z2 ANC", "OnePlus Bullets Wireless Z3", "BULLETS WIRELESS Z", "OPPO Enco M32", "Enco M31",
            "realme Buds Wireless 2 Neo", "realme Buds Wireless 5 ANC", "DIZO Wireless Power", "Beats Flex", "Mi Neckband Pro",
        )
        neckbands.forEach { assertEquals(it, Shape.NECKBAND, Support.of(it, setOf(oplus)).shape) }
        assertTrue(Support.of("OnePlus Bullets Wireless Z2", setOf(oplus)).profile!!.neckband)
        val earbuds = listOf("OnePlus Buds 3", "OnePlus Nord Buds 2", "realme Buds Air7", "OPPO Enco X", "Beats Studio Buds +", "Beats Solo Buds", "AirPods Pro", "Sony True Wireless")
        earbuds.forEach { assertEquals(it, Shape.EARBUDS, Shape.of(it)) }
        assertEquals(Shape.NECKBAND, Shape.of("HONOR CHOICE AM61 Pro"))
        listOf("AirPods Max", "Beats Studio3", "Beats Solo Pro").forEach { assertEquals(it, Shape.HEADPHONES, Shape.of(it)) }
    }
}
