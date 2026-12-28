package io.github.omegadestroyer.pairfree.protocol

import io.github.omegadestroyer.pairfree.protocol.baseus.BaseusModels
import io.github.omegadestroyer.pairfree.protocol.beyerdynamic.BeyerModels
import io.github.omegadestroyer.pairfree.protocol.cambridge.CambridgeModels
import io.github.omegadestroyer.pairfree.protocol.sennheiser.SennheiserModels

import io.github.omegadestroyer.pairfree.protocol.earfun.EarfunModels
import io.github.omegadestroyer.pairfree.protocol.jabra.JabraModels
import io.github.omegadestroyer.pairfree.protocol.jabra.fromName
import io.github.omegadestroyer.pairfree.protocol.jbl.JblModels
import io.github.omegadestroyer.pairfree.protocol.pixel.PixelModels
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** The brand of a paired device, against the names in data/identify.json and every brand's own model names. */
class IdentifyTest {
    private fun load(path: String): JsonObject = Json.parseToJsonElement(repoFile(path).readText()).jsonObject

    /** Brands whose code and model names this copy does not have: they are known by a brand word only, and their other names are nobody's. */
    private val elsewhere = setOf(Maker.SOUNDCORE, Maker.APPLE, Maker.NOTHING, Maker.ONEPLUS, Maker.HONOR, Maker.EDIFIER, Maker.XIAOMI)

    @Test
    fun theCorpus() {
        val names = load("data/identify.json").getValue("names").jsonArray.map { it.jsonObject }
        assertTrue(names.size >= 30)
        for (e in names) {
            val name = e.getValue("name").jsonPrimitive.content
            val uuids = (e["uuids"] as? JsonArray)?.map { it.jsonPrimitive.content }.orEmpty()
            val want = e["brand"]?.takeUnless { it is JsonNull }?.jsonPrimitive?.content?.let(Maker::valueOf)
            val got = Identify.maker(name, uuids)
            if (want in elsewhere) assertTrue(got == want || got == null, "$name: $got") else assertEquals(want, got, name)
            (e["model"] as? JsonPrimitive)?.content?.takeUnless { want in elsewhere }?.let { model ->
                when (want) {
                    Maker.JBL -> assertEquals(model, JblModels.fromName(name)?.name ?: io.github.omegadestroyer.pairfree.protocol.jbl.AvneraModels.fromName(name)?.name, name)
                    Maker.PIXEL -> assertEquals(model, PixelModels.fromName(name)?.name, name)
                    Maker.EARFUN -> assertEquals(model, EarfunModels.fromName(name)?.name, name)
                    Maker.CAMBRIDGE -> assertEquals(model, CambridgeModels.fromName(name)?.name, name)
                    Maker.FAIRBUDS -> assertEquals(model, io.github.omegadestroyer.pairfree.protocol.fairbuds.FairbudsModel.fromName(name)?.bluetoothName, name)
                    Maker.MOONDROP -> assertEquals(model, io.github.omegadestroyer.pairfree.protocol.moondrop.MoondropModels.fromName(name)?.name, name)
                    Maker.JABRA -> assertEquals(model, JabraModels.fromName(name)?.name, name)
                    Maker.SKULLCANDY -> assertEquals(model, io.github.omegadestroyer.pairfree.protocol.skullcandy.SkullcandyModels.fromName(name)?.name, name)
                    Maker.BASEUS -> assertEquals(model, BaseusModels.fromName(name)?.name, name)
                    Maker.BEYERDYNAMIC -> assertEquals(model, BeyerModels.fromName(name)?.name, name)
                    Maker.SENNHEISER -> assertEquals(model, SennheiserModels.fromName(name)?.name ?: io.github.omegadestroyer.pairfree.protocol.sennheiser.Gaia2Models.fromName(name)?.name ?: io.github.omegadestroyer.pairfree.protocol.sennheiser.NautilusModels.fromName(name)?.name, name)
                    Maker.YANDEX -> assertEquals(model, io.github.omegadestroyer.pairfree.protocol.yandex.YandexModels.fromName(name)?.name, name)
                    Maker.TEUFEL -> assertEquals(model, io.github.omegadestroyer.pairfree.protocol.teufel.TeufelModels.fromName(name)?.name, name)
                    Maker.MOTOROLA -> assertEquals(model, io.github.omegadestroyer.pairfree.protocol.motorola.MotorolaModels.fromName(name)?.name, name)
                    Maker.KZ -> assertEquals(model, io.github.omegadestroyer.pairfree.protocol.kz.KzModels.fromName(name)?.name, name)
                    Maker.TOZO -> assertEquals(model, io.github.omegadestroyer.pairfree.protocol.tozo.TozoModels.fromName(name)?.name, name)
                    Maker.WALKERS -> assertEquals(model, io.github.omegadestroyer.pairfree.protocol.walkers.WalkersModels.fromName(name)?.name, name)
                    Maker.EPOS -> assertEquals(model, io.github.omegadestroyer.pairfree.protocol.epos.EposModels.fromName(name)?.name, name)
                    Maker.BOAT -> assertEquals(model, io.github.omegadestroyer.pairfree.protocol.boat.BoatModels.fromName(name)?.name, name)
                    Maker.GOBOULT -> assertEquals(model, io.github.omegadestroyer.pairfree.protocol.goboult.GoboultModels.fromName(name)?.name, name)
                    Maker.TECHNICS -> assertEquals(model, io.github.omegadestroyer.pairfree.protocol.technics.TechnicsModels.fromName(name)?.name, name)
                    Maker.HOCO -> assertEquals(model, io.github.omegadestroyer.pairfree.protocol.hoco.HocoModels.fromName(name)?.name, name)
                    Maker.LENOVO -> assertEquals(model, io.github.omegadestroyer.pairfree.protocol.lenovo.LenovoModels.fromName(name)?.name, name)
                    Maker.SHOKZ -> assertEquals(model, io.github.omegadestroyer.pairfree.protocol.shokz.ShokzModels.fromName(name)?.name, name)
                    Maker.PHILIPS -> assertEquals(model, io.github.omegadestroyer.pairfree.protocol.philips.PhilipsModels.fromName(name)?.name, name)
                    Maker.UGREEN -> assertEquals(model, io.github.omegadestroyer.pairfree.protocol.ugreen.UgreenModels.fromName(name)?.name, name)
                    Maker.VIVO -> assertEquals(model, io.github.omegadestroyer.pairfree.protocol.vivo.VivoModels.fromName(name)?.name, name)
                    Maker.DENON -> assertEquals(model, io.github.omegadestroyer.pairfree.protocol.denon.DenonCatalog.fromName(name)?.name, name)
                    else -> error("no model check for $want")
                }
            }
        }
    }

    /** The names of the brands this copy does not have are never another brand's, with or without their own brand word. */
    @Test
    fun noBrandClaimsTheNamesOfTheBrandsElsewhere() {
        val named = mapOf(
            Maker.SOUNDCORE to listOf("soundcore Space A40", "Soundcore Liberty 5"),
            Maker.APPLE to listOf("AirPods Pro", "Tyler's AirPods Max"),
            Maker.NOTHING to listOf("Nothing Ear (a)", "CMF Buds Pro 2"),
            Maker.ONEPLUS to listOf("OnePlus Buds 4", "OPPO Enco X3", "realme Buds Air 7"),
            Maker.HONOR to listOf("HONOR Earbuds X8", "HONOR CHOICE Earbuds X5"),
            Maker.EDIFIER to listOf("EDIFIER W820NB Plus"),
            Maker.XIAOMI to listOf("Xiaomi Buds 5 Pro", "Redmi Buds 6"),
        )
        assertEquals(elsewhere, named.keys)
        for ((maker, names) in named) for (n in names) assertEquals(maker, Identify.maker(n, emptyList()), n)
        val bare = listOf(
            "Liberty Buds 2", "Anker AeroClip 2", "Space 2", "Beats Studio Pro", "BeatsX", "Powerbeats Pro 2", "Ear (3)", "Ear (stick)", "Buds Pro",
            "Earbuds X5e", "Magic Earbuds", "ATOMBUDS A1", "Air X",
        )
        for (n in bare) assertEquals(null, Identify.maker(n, emptyList()), n)
    }

    /** A brand word is a whole word of the name: one glued to other letters is no brand's, unless the table lists that word (BoseRom, issue #400). */
    @Test
    fun brandWordsAreWholeWords() {
        assertEquals(Maker.BOSE, Identify.maker("LE-BoseRom", emptyList()))
        assertEquals(Maker.BOSE, Identify.maker("Bose QC Earbuds", emptyList()))
        for (name in listOf("Sonya", "Nothingness", "JBLX", "Boser", "QCYZ")) assertEquals(null, Identify.maker(name, emptyList()), name)
    }

    /** Every Skullcandy product, with the brand word in front, is Skullcandy's (its own names are too generic to stand alone: Mod, Rail, Dime). */
    @Test
    fun everySkullcandyProductWithItsBrandWord() {
        val wrong = io.github.omegadestroyer.pairfree.protocol.skullcandy.SkullcandyProducts.ALL
            .filter { Identify.maker("Skullcandy " + it.name, emptyList()) != Maker.SKULLCANDY }.map { it.name }
        assertEquals(emptyList<String>(), wrong)
    }

    /** Every name a brand's own table gives its models must come out as that brand, with no list of services. */
    @Test
    fun everyBrandsOwnNames() {
        val tables = mapOf(
            Maker.SOUNDPEATS to "data/soundpeats/devices.json",
            Maker.SAMSUNG to "data/samsung/devices.json",
            Maker.SONY to "data/sony/devices.json",
            Maker.BOSE to "data/bose/devices.json",
            Maker.JBL to "data/jbl/devices.json",
            Maker.PIXEL to "data/pixel/devices.json",
            Maker.QCY to "data/qcy/devices.json",
            Maker.ONEMORE to "data/1more/devices.json",
            Maker.EARFUN to "data/earfun/devices.json",
            Maker.CAMBRIDGE to "data/cambridge/devices.json",
        )
        val wrong = mutableListOf<String>()
        for ((maker, path) in tables) {
            for (d in load(path).getValue("devices").jsonArray.map { it.jsonObject }) {
                val names = listOfNotNull((d["name"] as? JsonPrimitive)?.content) + (d["names"] as? JsonArray)?.map { it.jsonPrimitive.content }.orEmpty()
                for (n in names) {
                    // The Capsule3 Pro is SOUNDPEATS' but speaks QCY's protocol: still SOUNDPEATS here, left out later.
                    if (Identify.maker(n, emptyList()) != maker) wrong += "$n: ${Identify.maker(n, emptyList())}, not $maker"
                }
            }
        }
        assertEquals(emptyList<String>(), wrong)
    }

    /** Issue #393: a renamed T13 ANC 2 lists only the standard services and Airoha's serial alternative, so no brand claims it; the scan for renamed earbuds (AdvertPlacementTest) places it. */
    @Test
    fun aRenamedQcyWithOnlyStandardServicesIsNotClaimed() {
        val services = listOf("0000110b-0000-1000-8000-00805f9b34fb", "0000111e-0000-1000-8000-00805f9b34fb", "fe010000-1234-5678-abcd-00805f9b34fb")
        assertEquals(null, Identify.maker("French Quack", services))
    }
}
