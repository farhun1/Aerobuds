package app.aerobuds.honor

import app.aerobuds.headset.*
import org.junit.Assert.*
import org.junit.Test

class HonorTest {
    /** Earbuds that keep what they are told. */
    private class Earbuds(var worn: Boolean = false) {
        var noise = bytes(3, 0)
        var cycle = 2
        var two = 1
        var ringing = mutableSetOf<Int>()
        val properties = mutableMapOf((4 to 2) to 4, (6 to 0) to 1)
        val hosts = linkedMapOf("0a" to ("Phone" to 1), "0b" to ("Laptop" to 1))

        private fun four(v: Int) = bytes(v shr 24, v shr 16, v shr 8, v)
        private fun four(d: ByteArray, at: Int = 0) = (0 until 4).fold(0) { n, i -> (n shl 8) or d.u(at + i) }

        private fun hosts(): ByteArray {
            val list = hosts.entries.fold(ByteArray(0)) { all, (id, h) ->
                val f = bytes(3, h.first.length) + h.first.toByteArray() + bytes(5, 1) + hex(id) + bytes(6, 1, h.second)
                all + bytes(2, 0x80 or f.size, 0) + f
            }
            return list
        }

        fun answer(message: ByteArray): List<ByteArray> {
            val p = Hw.Reader().feed(message).single()
            fun reply(vararg f: Pair<Int, ByteArray>) = listOf(Hw.frame(p.command, *f))
            return when (p.command) {
                Hw.INFO -> reply(7 to "1.0.0.38".toByteArray(), 15 to "ROL-T00".toByteArray())
                Hw.BATTERY -> reply(1 to bytes(70), 2 to bytes(80, 70, 0), 3 to bytes(1, 0, 0))
                Hw.NOISE -> reply(1 to noise)
                Hw.SET_NOISE -> { noise = p.field(1)!!.let { bytes(if (it.u(1) == 0xFF) 0 else it.u(1), it.u(0)) }; reply(2 to bytes(0)) }
                Hw.WORN -> if (worn) reply(1 to bytes(1), 2 to bytes(1)) else reply(1 to bytes(0), 2 to bytes(0))
                Hw.PROPERTY -> {
                    val r = p.field(1)!!
                    val key = four(r, 4) to four(r, 10)
                    val value = properties[key] ?: return emptyList()
                    // Something else is reported first, which must not be taken for the answer.
                    val other = Hw.frame(p.command, 0x81 to bytes(0x82, 0x12, 3, 4) + four(9) + bytes(4, 4) + four(9) + bytes(5, 4) + four(1))
                    listOf(other) + reply(0x81 to bytes(0x82, 0x12, 3, 4) + four(key.first) + bytes(4, 4) + four(key.second) + bytes(5, 4) + four(value))
                }
                Hw.SET_PROPERTY -> { properties[four(p.field(1)!!) to four(p.field(2)!!)] = four(p.field(3)!!); reply(Hw.RESULT to Hw.DONE) }
                Hw.CYCLE -> reply(1 to bytes(cycle), 2 to bytes(cycle))
                Hw.SET_CYCLE -> { if (p.byte(1) == p.byte(2)) cycle = p.byte(1)!!; reply(Hw.RESULT to Hw.DONE) }
                Hw.TWO_DEVICES -> reply(1 to bytes(two))
                Hw.SET_TWO_DEVICES -> { two = p.byte(1)!!; reply(Hw.RESULT to Hw.DONE) }
                Hw.HOSTS -> reply(1 to hosts())
                Hw.OWN_HOST -> reply(1 to hex("0a"))
                Hw.HOST_ACTION -> {
                    val id = p.field(1)!!.joinToString("") { "%02x".format(it) }
                    if (p.byte(2) == 2) hosts.remove(id) else hosts[id] = hosts[id]!!.first to 0
                    emptyList()
                }
                Hw.REACHABLE -> reply(1 to bytes(1), 2 to bytes(1))
                Hw.SET_RING -> { if (p.byte(2) == 1) ringing += p.byte(1)!! else ringing -= p.byte(1)!!; reply(Hw.RESULT to Hw.DONE) }
                Hw.RINGING -> reply(1 to bytes(if (1 in ringing) 1 else 0), 2 to bytes(if (2 in ringing) 1 else 0))
                else -> emptyList()
            }
        }
    }

    private fun <T> connected(earbuds: Earbuds, name: String = "HONOR Earbuds X10 Pro", use: (HonorHeadset, FakeDevice) -> T): T {
        val device = FakeDevice(earbuds::answer)
        val h = HonorHeadset(device.wire, name, replyMs = 150)
        h.start()
        return use(h, device).also { h.close() }
    }

    @Test fun recordedMessages() {
        val recorded = listOf("5a00090001397f04000186a0ddb3", "5a0009002b8b0101010201005b59", "5a0003002b33b166")
        recorded.forEach { assertEquals(it, 1, Hw.Reader().feed(hex(it)).size) }
        assertArrayEquals(hex(recorded[0]), Hw.frame(Hw.SET_PROPERTY, Hw.RESULT to Hw.DONE))
        assertArrayEquals(hex(recorded[2]), Hw.question(Hw.HOSTS))
        val stream = hex("5a 5a00 00" + recorded.joinToString(""))
        for (cut in 0..stream.size) {
            val r = Hw.Reader()
            val got = r.feed(stream.copyOf(cut)) + r.feed(stream.copyOfRange(cut, stream.size))
            assertEquals("cut $cut", listOf(Hw.SET_PROPERTY, 0x2B8B, Hw.HOSTS), got.map { it.command })
        }
    }

    @Test fun lengthsOfSeveralBytes() {
        val long = Hw.fields(bytes(1, 0x82, 0x01) + ByteArray(130), long = true).single()
        assertEquals(130, long.second.size)
        assertTrue(Hw.fields(bytes(1, 5, 0)).isEmpty())
        val random = java.util.Random(1)
        repeat(3000) {
            val d = ByteArray(random.nextInt(60)).also(random::nextBytes)
            Hw.Reader().feed(bytes(0x5A, 0) + d); Hw.fields(d, true); HonorHeadset.hosts(d)
        }
    }

    @Test fun showsWhatTheEarbudsReport() = connected(Earbuds()) { h, device ->
        val s = h.snapshot
        assertEquals(listOf(Cell(Part.LEFT, 80, true), Cell(Part.RIGHT, 70, false)), s.battery)
        assertEquals(0, s.setting<Choice>("mode").value)
        assertEquals(4, s.setting<Choice>("property 4 2").value)
        assertTrue(s.setting<Toggle>("property 6 0").on)
        assertFalse("not reported, so not shown", s.settings.any { it.id == "property 4 3" })
        assertEquals(listOf(emptyList(), listOf(HostAction.DISCONNECT, HostAction.FORGET)), s.setting<Hosts>("hosts").devices.map { it.actions })
        assertFalse(device.log.any { "Phone" in it || "ROL" in it })
    }

    /** As the HONOR CHOICE AM61 Pro answers: one battery, nothing about wearing, and settings it lacks come back without a value. */
    @Test fun neckband() {
        val e = Earbuds()
        e.properties.clear()
        e.properties[4 to 0] = 0
        val device = FakeDevice { m ->
            when (Hw.Reader().feed(m).single().command) {
                Hw.BATTERY -> listOf(Hw.frame(Hw.BATTERY, 1 to bytes(94), 2 to bytes(94, 0, 0), 3 to bytes(0, 0, 0)))
                Hw.WORN, Hw.TWO_DEVICES, Hw.HOSTS -> emptyList()
                Hw.PROPERTY -> e.answer(m).ifEmpty {
                    val asked = Hw.Reader().feed(m).single().field(1)!!
                    listOf(Hw.frame(Hw.PROPERTY, 0x81 to bytes(0x82, 0x0C, 3, 4) + asked.copyOfRange(4, 14)))
                }
                else -> e.answer(m)
            }
        }
        val h = HonorHeadset(device.wire, "HONOR CHOICE AM61 Pro", replyMs = 1000)
        val began = System.nanoTime()
        h.start()
        assertTrue("does not wait for settings it lacks", System.nanoTime() - began < 3_000_000_000)
        assertEquals(listOf("mode", "property 4 0", "cycle"), h.snapshot.settings.map { it.id })
        assertNull(h.set("property 4 0", listOf(1)))
        assertNull(h.set("cycle", listOf(3)))
        assertEquals(listOf(Cell(Part.SINGLE, 94, false)), h.snapshot.battery)
        assertNull(h.set("mode", listOf(1)))
        h.close()
    }

    @Test fun changes() {
        val e = Earbuds()
        connected(e) { h, _ ->
            assertNull(h.set("mode", listOf(1)))
            assertEquals("the strength it had", listOf<Byte>(3, 1), e.noise.toList())
            assertNull(h.set("level", listOf(2)))
            assertEquals(2, h.snapshot.setting<Choice>("level").value)
            assertNull(h.set("mode", listOf(2)))
            assertNull(h.set("property 4 2", listOf(1)))
            assertEquals(1, e.properties[4 to 2])
            assertNull(h.set("cycle", listOf(3)))
            assertNull(h.set("two", listOf(0)))
            assertFalse(h.snapshot.setting<Toggle>("two").on)
            val laptop = h.snapshot.setting<Hosts>("hosts").devices[1].key
            assertNull(h.set("hosts", listOf(laptop, HostAction.DISCONNECT.wire)))
            assertNull(h.set("hosts", listOf(laptop, HostAction.FORGET.wire)))
            assertEquals(setOf("0a"), e.hosts.keys)
        }
    }

    @Test fun refusals() {
        val e = Earbuds()
        val deaf = FakeDevice { m -> if (Hw.Reader().feed(m).single().command == Hw.SET_NOISE) listOf(Hw.frame(Hw.SET_NOISE, 2 to bytes(1))) else e.answer(m) }
        val h = HonorHeadset(deaf.wire, "HONOR Earbuds S2", replyMs = 150).also { it.start() }
        assertTrue(h.set("mode", listOf(1))!!.contains("Wear them"))
        assertEquals("two devices only on the X10 Pro", listOf("mode", "property 6 0", "property 4 2", "cycle"), h.snapshot.settings.map { it.id })
        h.close()
    }

    @Test fun neverRingsInAnEar() {
        val e = Earbuds()
        connected(e) { h, _ ->
            assertEquals(Ring.EACH, h.snapshot.ring)
            assertNull(h.ring(left = true, right = false))
            assertEquals(setOf(1), e.ringing)
            assertNull(h.ring(left = false, right = false))
            assertTrue(e.ringing.isEmpty())
            e.worn = true
            assertNotNull(h.ring(left = true, right = true))
            assertTrue(e.ringing.isEmpty())
        }
    }

    @Test fun changedOnTheEarbuds() {
        val e = Earbuds()
        connected(e) { h, device ->
            e.noise = bytes(0, 2)
            device.say(Hw.frame(Hw.NOISE_CHANGED, 1 to bytes(2)))
            eventually { h.snapshot.setting<Choice>("mode").value == 2 }
        }
    }
}
