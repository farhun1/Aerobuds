package app.aerobuds.realme

import app.aerobuds.headset.HostAction
import app.aerobuds.realme.Feature.Value
import org.junit.Assert.*
import org.junit.Test

class FeatureTest {
    private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

    private val profile = RealmeProfile.listed("realme Buds Air 5 Pro")!!
    private val eq = CustomEq(2, "Mine é", true, -6, 6, listOf(EqBand(100, -6), EqBand(12000, 6)))

    /** `selected, min, max, id, name, bands` as the headset lists it. */
    private fun entry(e: CustomEq) =
        bytes(if (e.selected) 1 else 0) + Tl.customEqPayload(0, e).drop(1).toByteArray()

    private fun eqReply(list: List<CustomEq>) = list.fold(bytes(0, list.size)) { a, e -> a + entry(e) }

    private val address = "11:22:33:44:55:66"
    private fun hostEntry(name: String, state: Int, extra: Int = 2): ByteArray {
        val n = name.toByteArray()
        return bytes(0x66, 0x55, 0x44, 0x33, 0x22, 0x11, n.size + 3 + extra, state, 0, n.size) + n + ByteArray(extra)
    }

    private fun assertTruncationsRejected(full: ByteArray, parse: (ByteArray) -> Any?) {
        assertNotNull(parse(full))
        for (n in 0 until full.size) assertNull("length $n", parse(full.copyOf(n)))
    }

    @Test fun customEqRoundTrip() {
        val payload = Tl.customEqPayload(2, eq)
        assertArrayEquals(bytes(2, -6, 6, 2, 7) + "Mine é".toByteArray() +
            bytes(2, 100, 0, -6, 0xE0, 0x2E, 6), payload)
        assertEquals(listOf(eq), Tl.customEqs(eqReply(listOf(eq))))
        assertEquals(emptyList<CustomEq>(), Tl.customEqs(bytes(0, 0)))
        assertNull(Tl.customEqs(bytes(1, 0)))
    }

    @Test fun truncatedListsAreRejected() {
        val full = eqReply(listOf(eq, eq.copy(id = 3, selected = false)))
        assertTruncationsRejected(full, Tl::customEqs)
        assertTruncationsRejected(full.copyOfRange(1, full.size)) { Tl.customEqList(it, 0) }
        val hosts = bytes(0, 2) + hostEntry("Phone", 2) + hostEntry("PC", 0)
        assertTruncationsRejected(hosts, Tl::hosts)
        assertTruncationsRejected(bytes(6) + hosts.copyOfRange(1, hosts.size)) { Tl.hostList(it, 1) }
        assertTruncationsRejected(bytes(4, 1, 1, 2, 1), Tl::fitResult)
    }

    @Test fun hostileBytesNeverThrow() {
        val random = java.util.Random(1)
        repeat(5000) {
            val d = ByteArray(random.nextInt(40)).also(random::nextBytes)
            if (d.isNotEmpty()) d[0] = 0
            Tl.customEqs(d); Tl.customEqList(d, 0); Tl.hosts(d); Tl.hostList(d, 1); Tl.fitResult(d)
        }
    }

    @Test fun addressIsReversedOnTheWire() {
        assertEquals(listOf(Host(address, "Phone", HostState.CONNECTING)), Tl.hosts(bytes(0, 1) + hostEntry("Phone", 1)))
        assertArrayEquals(bytes(1, 0x66, 0x55, 0x44, 0x33, 0x22, 0x11, 2), Tl.hostPayload(address, HostAction.FORGET))
        assertNull(Tl.hostPayload("nonsense", HostAction.CONNECT))
    }

    @Test fun shortEntryLengthSkipsNothing() {
        val e = hostEntry("PC", 0, 0).also { it[6] = 0 }
        assertEquals(2, Tl.hosts(bytes(0, 2) + e + e)!!.size)
    }

    @Test fun fitVerdicts() {
        fun result(l: Int, r: Int) = Tl.fitResult(bytes(4, 1, l, 2, r))
        assertEquals(FitTest.Result(true, false), result(1, 0))
        assertEquals(FitTest.NotWorn, result(7, 4))
        assertEquals(FitTest.Failed, result(1, 7))
        assertNull(result(5, 1))
        assertEquals(FitTest.Result(false, true), Tl.fitResult(bytes(4, 2, 1, 1, 0)))
    }

    /** Capabilities are given directly by a bitmask with every bit set. */
    private inner class Fake {
        val sent = mutableListOf<Pair<Int, List<Byte>>>()
        var eqs = listOf<CustomEq>()
        var preset = 0
        var boost = 0
        var hosts = listOf(hostEntry("Phone", 0))
        var apply = true
        var loseReply = false
        var firstBand: Int? = null
        var fitReply: ByteArray? = bytes(0)
        var caps = bytes(0) + ByteArray(8) { -1 }
        val headset = RealmeHeadset(profile, ::handle, {}).also { assertTrue(it.refresh()) }

        private fun handle(cmd: Int, d: ByteArray): ByteArray? {
            sent += cmd to d.toList()
            return when (cmd) {
                Tl.CAPABILITIES -> caps
                Tl.EQ -> bytes(0, preset)
                Tl.CUSTOM_EQS -> eqReply(eqs)
                Tl.VOLUME_BOOST -> bytes(0, boost)
                Tl.SET_VOLUME_BOOST -> ok { boost = d[0].toInt() }
                Tl.SET_EQ -> ok { preset = d[0].toInt(); eqs = eqs.map { it.copy(selected = false) } }
                Tl.SET_CUSTOM_EQ -> ok { applyEq(d) }.takeUnless { loseReply }
                Tl.ANC -> if (d[0] == 2.toByte()) bytes(0, 2, 1, mask) else bytes(0, 1, 1, 1)
                Tl.SET_ANC -> ok { if (d[0] == 2.toByte()) mask = d[2].toInt() }
                Tl.HOSTS -> hosts.fold(bytes(0, hosts.size)) { a, e -> a + e }
                Tl.HOST_ACTION -> ok { if (d[7] == 2.toByte()) hosts = emptyList() }
                Tl.FIT_TEST -> fitReply
                else -> null
            }
        }

        var mask = 11

        private fun ok(change: () -> Unit) = bytes(0).also { if (apply) change() }

        private fun applyEq(d: ByteArray) {
            val e = Tl.customEqList(bytes(1, 0) + d.copyOfRange(1, d.size), 0)!!.single()
            val id = if (d[0] == 1.toByte()) (eqs.maxOfOrNull { it.id } ?: 0) + 1 else e.id
            eqs = eqs.filter { it.id != id }.map { it.copy(selected = false) }
            if (d[0] != 3.toByte()) eqs = eqs +
                e.copy(id = id, selected = true, bands = e.bands.mapIndexed { i, b -> if (i == 0) b.copy(frequency = firstBand ?: b.frequency) else b })
        }
    }

    @Test fun customEqAddSelectDelete() {
        val f = Fake()
        val h = f.headset
        val new = CustomEq.flat(profile, "Flat")
        assertEquals(listOf(100, 170, 400, 4300, 9500, 12000), new.bands.map { it.frequency })
        assertNull(h.saveCustomEq(new))
        assertNull(h.saveCustomEq(new.copy(name = "Two")))
        val first = (h.state.customEqs as Value).value.first { it.name == "Flat" }
        assertFalse(first.selected)
        assertNull(h.saveCustomEq(first))
        assertNull(h.setEq(2))
        assertTrue((h.state.customEqs as Value).value.none { it.selected })
        f.apply = false
        assertNotNull(h.saveCustomEq(first))
        assertNotNull(h.deleteCustomEq(first))
        f.apply = true
        assertNull(h.deleteCustomEq(first))
        assertEquals(listOf("Two"), (h.state.customEqs as Value).value.map { it.name })
    }

    @Test fun lostReplyDoesNotDuplicateAnEqualizer() {
        val f = Fake()
        val new = CustomEq.flat(profile, "Flat")
        f.loseReply = true
        assertNull(f.headset.saveCustomEq(new))
        f.loseReply = false
        assertNull(f.headset.saveCustomEq(new))
        assertEquals(1, f.eqs.size)
        // Saving the same one again selects the stored copy, even when every slot is used.
        f.headset.saveCustomEq(new.copy(name = "Two"))
        f.headset.saveCustomEq(new.copy(name = "Three"))
        assertNull(f.headset.saveCustomEq(new))
        assertEquals("Flat", f.eqs.single { it.selected }.name)
        assertEquals(3, f.eqs.size)
    }

    @Test fun headsetMayStoreItsOwnBandCentres() {
        val f = Fake()
        f.firstBand = 50
        val new = CustomEq.flat(profile, "Flat")
        assertNull(f.headset.saveCustomEq(new))
        assertNull(f.headset.saveCustomEq(new))
        assertEquals(1, f.eqs.size)
    }

    @Test fun volumeBoostIsReadBack() {
        val f = Fake()
        assertEquals(Value(false), f.headset.state.volumeBoost)
        assertNull(f.headset.setVolumeBoost(true))
        assertEquals(Tl.SET_VOLUME_BOOST to listOf<Byte>(1), f.sent.last { it.first == Tl.SET_VOLUME_BOOST })
        f.apply = false
        assertNotNull(f.headset.setVolumeBoost(false))
        assertEquals(Value(true), f.headset.state.volumeBoost)
        assertNull(Tl.volumeBoost(bytes(0)))
        assertNull(Tl.volumeBoost(bytes(1, 1)))
    }

    @Test fun announcedEqMovesTheSelection() {
        val f = Fake()
        f.eqs = listOf(eq.copy(id = 4, selected = false), eq.copy(id = 5, selected = true))
        val h = f.headset.also { it.refresh() }
        h.onEvent(Tl.EQ_CHANGED, bytes(4))
        assertEquals(listOf(true, false), (h.state.customEqs as Value).value.map { it.selected })
        h.onEvent(Tl.EQ_CHANGED, bytes(1))
        assertTrue((h.state.customEqs as Value).value.none { it.selected })
        assertEquals(Value(1), h.state.eq)
    }

    @Test fun invalidCustomEqIsNotSent() {
        val f = Fake()
        val new = CustomEq.flat(profile, "x")
        val bad = listOf(new.copy(name = " "), new.copy(name = "é".repeat(13)), new.copy(bands = emptyList()),
            new.copy(bands = listOf(EqBand(100, 7))))
        bad.forEach { assertNotNull(f.headset.saveCustomEq(it)) }
        repeat(3) { assertNull(f.headset.saveCustomEq(new.copy(name = "n$it"))) }
        f.sent.clear()
        assertNotNull(f.headset.saveCustomEq(new))
        assertTrue(f.sent.none { it.first == Tl.SET_CUSTOM_EQ })
    }

    @Test fun fitTestStates() {
        val f = Fake()
        val h = f.headset
        val good = bytes(4, 1, 1, 2, 1)
        h.onNotify(good)
        assertEquals(FitTest.Idle, h.state.fitTest)
        assertNull(h.fitTest(true))
        assertEquals(FitTest.Running, h.state.fitTest)
        h.onNotify(bytes(4, 1, 5, 2, 5))
        assertEquals(FitTest.Running, h.state.fitTest)
        h.onNotify(good)
        assertEquals(FitTest.Result(true, true), h.state.fitTest)
        h.fitTest(true)
        assertNull(h.fitTest(false))
        h.onNotify(good)
        assertEquals(FitTest.Idle, h.state.fitTest)
        for (reply in listOf(null, bytes(1))) {
            f.fitReply = reply
            assertNotNull(h.fitTest(true))
            assertEquals(FitTest.Idle, h.state.fitTest)
        }
    }

    @Test fun noiseCycleLeavesAncAlone() {
        val f = Fake()
        val h = f.headset
        assertEquals(Value(AncMode.OFF), h.state.anc)
        assertNull(h.setNoiseCycle(NoiseCycle.OFF_NC))
        h.onNotify(bytes(3, 2, 1, 10))
        assertEquals(Value(NoiseCycle.TRANSPARENCY_NC), h.state.noiseCycle)
        assertEquals(Value(AncMode.OFF), h.state.anc)
    }

    @Test fun hostActions() {
        val h = Fake().headset
        val host = (h.state.hosts as Value).value.single()
        assertNull(h.hostAction(host, HostAction.CONNECT))
        assertNull(h.hostAction(host, HostAction.FORGET))
        assertEquals(Value(emptyList<Host>()), h.state.hosts)
        assertNotNull(h.hostAction(host, HostAction.CONNECT))
    }

    @Test fun registersOnlyUsableEvents() {
        val f = Fake()
        assertEquals(listOf<Byte>(4, 1, 3, 4, 6), f.sent.single { it.first == Tl.REGISTER_MANY }.second)
        f.caps = bytes(0, 0x02, 0, 0x40) // battery and registration only
        f.sent.clear()
        f.headset.refresh()
        assertEquals(listOf<Byte>(1, 1), f.sent.single { it.first == Tl.REGISTER_MANY }.second)
        assertFalse(f.headset.state.canFitTest)
        assertEquals(Feature.Unsupported, f.headset.state.hosts)
        assertNotNull(f.headset.fitTest(true))
        assertEquals(FitTest.Idle, f.headset.state.fitTest)
    }

    @Test fun unsolicitedEqPacketsReachTheHeadset() {
        val h = Fake().headset
        val list = eqReply(listOf(eq)).let { it.copyOfRange(1, it.size) }
        val stream = Tl.frame(Tl.EQ_CHANGED, 0, bytes(3)) + Tl.frame(Tl.CUSTOM_EQS_CHANGED, 1, list)
        val done = java.util.concurrent.CountDownLatch(1)
        TlSession(stream.inputStream(), java.io.ByteArrayOutputStream(), {}, {}, {}, { done.countDown() },
            onEvent = h::onEvent).start()
        assertTrue(done.await(2, java.util.concurrent.TimeUnit.SECONDS))
        assertEquals(Value(3), h.state.eq)
        assertEquals(Value(listOf(eq)), h.state.customEqs)
    }
}
