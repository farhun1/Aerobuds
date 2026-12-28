package app.aerobuds.shared

import app.aerobuds.edifier.Edifier
import app.aerobuds.fastpair.FastPair
import app.aerobuds.headset.*
import app.aerobuds.nothing.NothingModel
import app.aerobuds.nothing.NothingTech
import app.aerobuds.realme.RealmeProfile
import app.aerobuds.realme.REALME_PROFILES
import app.aerobuds.soundcore.MODELS
import app.aerobuds.soundcore.Soundcore
import io.github.omegadestroyer.pairfree.brands.Brands
import org.junit.Assert.*
import org.junit.Test

class SharedBrandsTest {
    @Test fun everyBrandIsFoundByName() {
        assertEquals(Brands.ALL.map { it.brand.name }.toSet(), SAMPLES.keys)
        for ((brand, name) in SAMPLES) {
            val route = Support.of(name, emptySet()).routes.first() as Route.Shared
            assertEquals(name, brand, route.device.brand.name)
            assertEquals("", route.device.address)
            assertTrue(SharedBrands.summary(route.device).isNotBlank())
            SharedBrands.needsScan(route.device)
        }
        assertEquals("1MORE settings, not yet tested", SharedBrands.summary(SharedBrands.find("1MORE Aero", emptySet())!!))
        assertEquals("Galaxy Wearable", SharedBrands.officialApp(SharedBrands.find("Galaxy Buds2 (A1B2)", emptySet())!!))
        assertTrue(SharedBrands.needsScan(SharedBrands.find("QCY MeloBuds N70", emptySet())!!))
        assertFalse(SharedBrands.needsScan(SharedBrands.find("WF-1000XM5", emptySet())!!))
    }

    @Test fun fastPairStaysLast() {
        val routes = Support.of("WF-1000XM5", setOf(Channel.SPP, FastPair.SERVICE)).routes
        assertTrue(routes[0] is Route.Shared)
        assertEquals(FastPair, (routes[1] as Route.Of).brand)
        assertEquals(2, routes.size)
    }

    @Test fun whatIsNoHeadsetIsLeftAlone() {
        val others = listOf(
            "", "My Car", "Some Buds", "LG TV", "Samsung Soundbar K", "Bose SoundLink Flex", "Bose Home Speaker 500", "Bose Portable Smart Speaker", "JBL Flip 6", "JBL Charge 5",
            "JBL PartyBox 110", "HUAWEI WATCH GT 4", "Galaxy Watch6 (1234)", "Jabra Speak2 75", "JBL Smart Tx", "Lenovo ThinkPad", "Lenovo Tab P11", "Lenovo Smart Clock", "vivo Y20", "Sony TV", "Pixel 8", "Redmi Buds 6",
            "Bose Revolve+ SoundLink", "Philips TAS5505", "boAt Stone 650", "Denon AVR-X1700H",
        )
        others.forEach { assertNull(it, SharedBrands.find(it, setOf(Channel.SPP))) }
    }

    @Test fun thePictureComesFromTheModel() {
        fun shape(name: String) = Support.of(name, emptySet()).shape
        listOf("WH-1000XM5", "Bose QC Ultra Headphones", "JBL Tune 770NC", "Crusher ANC 2", "AVENTHO 300", "Philips TAH8506").forEach { assertEquals(it, Shape.HEADPHONES, shape(it)) }
        listOf("WI-1000XM2", "HUAWEI FreeLace Pro", "OpenRun Pro by Shokz", "Bose QuietControl 30", "Rockerz 255 Pro").forEach { assertEquals(it, Shape.NECKBAND, shape(it)) }
        listOf("WF-1000XM5", "Galaxy Buds2 (A1B2)", "Pixel Buds Pro", "Bose QC Ultra Earbuds", "JBL Tune Flex 2").forEach { assertEquals(it, Shape.EARBUDS, shape(it)) }
    }

    @Test fun ourOwnBrandsKeepTheirHeadsets() {
        fun own(name: String, uuids: Set<String>, isIt: (Route?) -> Boolean) {
            val routes = Support.of(name, uuids).routes
            assertTrue("$name: $routes", isIt(routes.firstOrNull()) && routes.none { it is Route.Shared })
        }
        val plain = setOf(Channel.SPP)
        for (p in REALME_PROFILES) for (uuids in listOf(emptySet(), plain, setOf(p.service))) own(p.name, uuids) { it is Route.Realme }
        val onePlus = listOf(
            "Buds Pro 4", "Buds Pro 3", "Buds Pro 2", "Buds Pro 2R", "Buds 4", "Buds 3", "Buds 3V", "Buds Ace 3", "Buds Ace 2", "Nord Buds 4 Pro", "Nord Buds 4", "Nord Buds 3 Pro",
            "Nord Buds 3", "Nord Buds 3r", "Nord Buds CE", "Flow Buds", "Buds Clip", "Open Buds", "Buds Pro", "Buds Z2", "Buds N", "Buds Ace", "Buds V", "Nord Buds 2", "Nord Buds 2r",
            "Bullets Wireless Z2 ANC", "Bullets Wireless Z3",
        )
        for (p in onePlus) own("OnePlus $p", setOf(RealmeProfile.SERVICE, Channel.SPP)) { it is Route.Realme }
        for ((_, m) in MODELS.flatMap { it.names }) own("soundcore $m", plain) { (it as? Route.Of)?.brand == Soundcore }
        for (m in NothingModel.KNOWN) own(m.name, setOf(NothingTech.SERVICE)) { (it as? Route.Of)?.brand == NothingTech }
        listOf("EDIFIER W820NB Plus", "EDIFIER NeoBuds Pro 2").forEach { name -> own(name, setOf(Edifier.SERVICE)) { (it as? Route.Of)?.brand == Edifier } }
        listOf("HONOR Earbuds X10 Pro", "HONOR CHOICE AM61 Pro", "oraimo FreePods 4", "AirPods Pro", "Beats Studio Buds +").forEach {
            assertNull("without its service it is still not one of the others: $it", SharedBrands.find(it, emptySet()))
        }
    }
}
