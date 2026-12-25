package app.aerobuds.nothing

import app.aerobuds.headset.*
import org.junit.Assert.*
import org.junit.Test

class NothingTest {
    /** Earbuds that keep what they are told, packed as the real ones do it. */
    private class Earbuds(val id: Int, val answers: MutableMap<Int, ByteArray>, val keeps: Boolean = true) {
        val rung = mutableListOf<List<Int>>()
        var hosts = listOf("Phone" to 0x11, "Laptop" to 0x00)

        fun answer(packet: ByteArray): List<ByteArray> = Nt.Reader().feed(packet).flatMap(::reply)

        private fun reply(m: Nt.Message): List<ByteArray> {
            val d = m.data
            fun put(question: Int, new: ByteArray) { if (keeps) answers[question] = new }
            if (m.command shr 8 == 0xC0) {
                val data = when (m.command) {
                    Nt.MODEL -> if (id == 0) return emptyList() else bytes(id, id shr 8)
                    // One device in each part.
                    Nt.HOSTS -> hosts.drop(d.u(0)).take(1).let { part -> part.fold(bytes(0, 0, part.size)) { all, (name, flags) -> all + bytes(flags, 1, 2, 3, 4, 5, name.length, name.length) + name.toByteArray() } }
                    else -> answers[m.command] ?: return emptyList()
                }
                return listOf(Nt.frame(m.command - 0x8000, 1, data))
            }
            when (m.command) {
                Nt.SET_NOISE -> put(Nt.NOISE, bytes(1, d.u(1), 0, 2, if (d.u(1) < 5) d.u(1) else answers[Nt.NOISE]!!.u(4), 0))
                Nt.SET_PRESET -> put(Nt.PRESET, bytes(d.u(0)))
                Nt.SET_LISTENING -> put(Nt.LISTENING, bytes(d.u(0)))
                Nt.SET_ADVANCED -> put(Nt.ADVANCED, bytes(d.u(0)))
                Nt.SET_GAINS -> put(Nt.GAINS, d)
                Nt.SET_ADVANCED_GAINS -> put(Nt.ADVANCED_GAINS, d)
                Nt.SET_BASS -> put(Nt.BASS, d)
                Nt.SET_SPATIAL -> put(Nt.SPATIAL, d)
                Nt.SET_LOW_LAG -> put(Nt.LOW_LAG, bytes(d.u(0)))
                Nt.SET_WEAR -> put(Nt.WEAR, d)
                Nt.SET_TWO_DEVICES -> put(Nt.TWO_DEVICES, d)
                Nt.SET_HOST -> hosts = hosts.map { (name, flags) -> if (d.u(6) == name.length) name to d.u(0) else name to flags }
                Nt.SET_BUTTON -> answers[Nt.BUTTONS]!!.let { b -> (1 until b.size step 4).filter { b.u(it) == d.u(1) && b.u(it + 1) == d.u(2) && b.u(it + 2) == d.u(3) }.forEach { b[it + 3] = d[4] } }
                Nt.RING -> rung += d.map { it.toInt() }
                Nt.FIT_TEST -> return listOf(Nt.frame(0x7014, 1), Nt.frame(Nt.FIT_RESULT, 2, bytes(0, 1)))
            }
            return listOf(Nt.frame(m.command - 0x8000, 1))
        }
    }

    private fun cmf(id: Int = 0xB172, keeps: Boolean = true) = Earbuds(
        id,
        mutableMapOf(
            Nt.BATTERY to bytes(3, 2, 80, 3, 75 or 0x80, 4, 50), Nt.NOISE to bytes(1, 5, 0, 2, 2, 0), Nt.LISTENING to bytes(3), Nt.BASS to bytes(0, 4),
            Nt.SPATIAL to bytes(0, 0), Nt.LOW_LAG to bytes(2), Nt.WEAR to bytes(1, 1, 1), Nt.TWO_DEVICES to bytes(1), Nt.CODEC to bytes(0),
            Nt.FIRMWARE to "1.0.1.58".toByteArray(), Nt.GAINS to threeBands(NothingModel.numbered(0xB172)!!, listOf(0, 0, 0)),
            // Recorded: what each button of the CMF Buds Pro 2 does when it is new.
            Nt.BUTTONS to hex("0f03010209030103080301071603010901020102090201030802010716020109010401010104010201040103010401070104010a010409020104090301").copyOf(61),
        ),
        keeps,
    )

    private fun <T> connected(earbuds: Earbuds, name: String = "Sam’s buds", use: (NothingHeadset, FakeDevice) -> T): T {
        val device = FakeDevice(earbuds::answer)
        val h = NothingHeadset(device.wire, name, replyMs = 100, settleMs = 1, fitMs = 1000)
        h.start()
        return use(h, device).also { h.close() }
    }

    /** Packets recorded from the maker's own app and an Ear (2). */
    @Test fun recordedPackets() {
        assertArrayEquals(hex("5560010ff00300cb010700c5af"), Nt.frame(Nt.SET_NOISE, 0xCB, bytes(1, TRANSPARENCY, 0)))
        assertArrayEquals(hex("5560010ff00300cd010500c447"), Nt.frame(Nt.SET_NOISE, 0xCD, bytes(1, OFF, 0)))
        assertArrayEquals(hex("55600104f0030026010101 7310"), Nt.frame(Nt.SET_WEAR, 0x26, bytes(1, 1, 1)))
        assertArrayEquals(hex("55600140f00200270100 97f7"), Nt.frame(Nt.SET_LOW_LAG, 0x27, bytes(1, 0)))
        assertArrayEquals(hex("55600114f001002a014316"), Nt.frame(Nt.FIT_TEST, 0x2A, bytes(1)))
        // The maker's app sends this for a flat custom equalizer.
        val stick = NothingModel.numbered(0xB157)!!
        assertArrayEquals(
            hex("03 00000080 01 00000000 00007544 c3f5283f 02 00000000 00c05a45 0000803f 00 00000000 00000c43 cdcc4c3f 000000000000000000"),
            threeBands(stick, listOf(0, 0, 0)),
        )
    }

    @Test fun showsWhatTheHeadsetReports() = connected(cmf()) { h, _ ->
        val s = h.snapshot
        assertEquals(listOf(Cell(Part.LEFT, 80, false), Cell(Part.RIGHT, 75, true), Cell(Part.CASE, 50, false)), s.battery)
        assertEquals(Ring.EACH, s.ring)
        assertEquals(OFF, s.setting<Choice>("noise").value)
        assertEquals("Pop", s.setting<Choice>("preset").let { p -> p.options.first { it.value == p.value }.label })
        assertEquals(listOf("noise", "preset", "bass", "spatial", "codec", "lag", "wear", "two", "hosts"), s.settings.map { it.id }.filter { !it.startsWith("button") && it != "fit" })
        val double = s.setting<Choice>("button 2 1 2")
        assertEquals(listOf("Left", 9), listOf(double.title, double.value))
        assertEquals(13, s.settings.count { it.id.startsWith("button") })
        assertTrue(s.sections.flatMap { it.controls }.contains(Note("Firmware 1.0.1.58")))
    }

    @Test fun everySettingCanBeChanged() = connected(cmf()) { h, device ->
        assertNull(h.set("noise", listOf(CANCELLING)))
        assertEquals("the strength it had last", 2, h.snapshot.setting<Choice>("strength").value)
        assertNull(h.set("strength", listOf(4)))
        assertNull(h.set("noise", listOf(TRANSPARENCY)))
        assertNull(h.set("preset", listOf(6)))
        assertNull(h.set("gains", listOf(-6, 2, 5)))
        assertEquals(listOf(-6, 2, 5), h.snapshot.setting<Bands>("gains").gains)
        assertNull(h.set("bass", listOf(1)))
        assertNull(h.set("bass:level", listOf(10)))
        assertNull(h.set("spatial", listOf(0x0100)))
        assertNull(h.set("lag", listOf(1)))
        assertNull(h.set("lag", listOf(0)))
        assertNull(h.set("wear", listOf(0)))
        assertNull(h.set("button 4 1 10", listOf(23)))
        assertNull(h.set("button 3 1 7", listOf(11)))
        assertEquals(11, h.snapshot.setting<Choice>("button 3 1 7").value)
        assertEquals("only that side", 22, h.snapshot.setting<Choice>("button 2 1 7").value)
        assertNotNull("restarts", h.set("codec", listOf(2)))
        assertNotNull(h.set("nonsense", listOf(1)))
        assertTrue("addresses and names stay out of the log", device.log.none { "Laptop" in it || "01 02 03" in it })
    }

    @Test fun ignoredChangesAreReported() = connected(cmf(keeps = false)) { h, _ ->
        listOf("noise" to TRANSPARENCY, "preset" to 1, "bass" to 1, "lag" to 1, "spatial" to 0x0100).forEach { (id, v) -> assertNotNull(id, h.set(id, listOf(v))) }
        assertEquals(OFF, h.snapshot.setting<Choice>("noise").value)
    }

    @Test fun otherDevices() = connected(cmf()) { h, _ ->
        val hosts = h.snapshot.setting<Hosts>("hosts").devices
        assertEquals(listOf("Phone" to emptyList(), "Laptop" to listOf(HostAction.CONNECT)), hosts.map { it.name to it.actions })
        assertNull(h.set("hosts", listOf(hosts[1].key, HostAction.CONNECT.wire)))
        assertEquals(listOf(HostAction.DISCONNECT), h.snapshot.setting<Hosts>("hosts").devices[1].actions)
        assertNotNull("never this phone itself", h.set("hosts", listOf(hosts[0].key, HostAction.DISCONNECT.wire)))
    }

    @Test fun ringingAndFit() {
        val buds = cmf()
        connected(buds) { h, device ->
            assertNull(h.ring(left = true, right = false))
            assertNull(h.ring(left = false, right = false))
            assertEquals(listOf(listOf(2, 1), listOf(3, 0), listOf(2, 0), listOf(3, 0)), buds.rung)
            assertNull(h.set("fit", listOf(1)))
            assertTrue(h.snapshot.sections.flatMap { it.controls }.filterIsInstance<Note>().any { it.text.startsWith("Left: good seal\nRight: adjust") })
            device.say(Nt.frame(0xE003, 9, bytes(1, 7, 0)))
            eventually { h.snapshot.setting<Choice>("noise").value == TRANSPARENCY }
        }
        val first = cmf(0xB181)
        connected(first) { h, _ -> h.ring(left = true, right = true); assertEquals(listOf(listOf(1)), first.rung); assertEquals(Ring.ONE, h.snapshot.ring) }
        val over = cmf(0xB170)
        connected(over) { h, _ -> h.ring(left = true, right = true); assertEquals(listOf(listOf(6, 1)), over.rung) }
    }

    @Test fun advancedEqualizer() {
        val ear = Earbuds(0xB171, mutableMapOf(Nt.BATTERY to bytes(1, 2, 80), Nt.PRESET to bytes(0), Nt.ADVANCED to bytes(0), Nt.GAINS to threeBands(NothingModel.numbered(0xB171)!!, listOf(1, 2, 3)), Nt.ADVANCED_GAINS to bytes(0, 0, 0, 0, 0, 0)))
        connected(ear) { h, _ ->
            assertNull(h.set("preset", listOf(6)))
            val bands = h.snapshot.setting<Bands>("gains:8")
            assertEquals(listOf(55, 110, 220, 440, 1320, 3300, 6600, 13200), bands.frequencies)
            assertNull(h.set("gains:8", listOf(1, -2, 3, -4, 5, -6, 0, 6)))
            assertEquals(listOf(1, -2, 3, -4, 5, -6, 0, 6), h.snapshot.setting<Bands>("gains:8").gains)
            assertNull("back to a plain preset", h.set("preset", listOf(3)))
            assertNull(h.set("preset", listOf(5)))
            assertEquals("bass, middle, treble", listOf(1, 2, 3), h.snapshot.setting<Bands>("gains").gains)
        }
    }

    @Test fun modelsAreFoundByNumberThenByName() {
        fun shown(id: Int, name: String) = connected(cmf(id), name) { h, _ -> (h.snapshot.sections.last().controls[0] as Note).text }
        assertEquals("CMF Buds 2", shown(0xB179, "Sam’s buds"))
        assertEquals("CMF Buds 2 Plus", shown(0, "CMF Buds 2 Plus"))
        assertEquals("CMF Buds 2a", shown(0, "CMF Buds 2a"))
        assertEquals("CMF Buds", shown(0, "CMF Buds"))
        assertEquals("CMF Buds Pro 2", shown(0, "Buds Pro 2"))
        assertEquals("Nothing Ear (1)", shown(0, "Nothing ear (1)"))
        assertEquals("Nothing Ear (a)", shown(0, "Nothing Ear (a)"))
        assertEquals("Nothing Ear", shown(0, "Nothing Ear"))
        connected(cmf(0xB999), "Nothing Ear (9)") { h, _ ->
            val offered = h.snapshot.settings.map { it.id }
            assertEquals("only what all have in common", listOf("noise", "lag", "wear"), offered)
        }
        val ids = NothingModel.KNOWN.flatMap { it.ids }
        assertEquals(ids.size, ids.toSet().size)
        NothingModel.KNOWN.flatMap { it.slots }.forEach { s -> s.actions.forEach { assertNotNull("$it", NothingModel.ACTIONS[it]) } }
    }

    /** One project says that cancelling is 4 on models with one strength, two say 1. */
    @Test fun oneStrengthUnderEitherNumber() {
        val picky = cmf(0xB185)
        val device = FakeDevice { p -> if (Nt.Reader().feed(p).any { it.command == Nt.SET_NOISE && it.data.u(1) == 1 }) listOf(Nt.frame(0x700F, 1)) else picky.answer(p) }
        picky.answers[Nt.NOISE] = bytes(1, 5, 0)
        val h = NothingHeadset(device.wire, "", replyMs = 100, settleMs = 1)
        h.start()
        picky.answers[Nt.NOISE] = bytes(1, 5, 0, 0, 0, 0)
        assertNull(h.set("noise", listOf(CANCELLING)))
        assertEquals(CANCELLING, h.snapshot.setting<Choice>("noise").value)
        h.close()
    }

    @Test fun anySplitGivesTheSameMessages() {
        val firmware = Nt.frame(0x4042, 4, "1.0".toByteArray())
        val stream = hex("0013") + Nt.frame(0x4007, 3, bytes(1, 2, 80)) + firmware + Nt.frame(0x4041, 5, bytes(1)).also { it[1] = 0x40 }.copyOf(9)
        assertEquals("a count beyond the end", 1, nothingSnapshot(NothingState(NothingModel.numbered(0xB172)!!, mapOf(Nt.BATTERY to bytes(200, 2, 80)))).battery.size)
        for (cut in 0..stream.size) {
            val r = Nt.Reader()
            val got = r.feed(stream.copyOf(cut)) + r.feed(stream.copyOfRange(cut, stream.size))
            assertEquals("cut $cut", listOf(0x4007, 0x4042, 0x4041), got.map { it.command })
        }
        val broken = Nt.frame(0x4007, 3, bytes(1, 2, 80)).also { it[9] = 9 }
        assertEquals(listOf(0x4041), Nt.Reader().feed(broken + Nt.frame(0x4041, 5, bytes(1))).map { it.command })
        val random = java.util.Random(1)
        repeat(3000) { ByteArray(random.nextInt(80)).also(random::nextBytes).let { d ->
            Nt.Reader().feed(d)
            for (m in NothingModel.KNOWN) if (it % 50 == 0) nothingSnapshot(NothingState(m, (0xC000..0xC0FF).associateWith { d }))
        } }
    }

    @Test fun silentHeadsetFails() {
        val h = NothingHeadset(FakeDevice { emptyList() }.wire, "CMF Buds", replyMs = 20)
        assertThrows(java.io.IOException::class.java) { h.start() }
        h.close()
    }
}
