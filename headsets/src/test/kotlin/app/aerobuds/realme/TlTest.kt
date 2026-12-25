package app.aerobuds.realme

import org.junit.Assert.*
import org.junit.Test

/** RX/TX bytes marked "captured" came from a realme Buds Wireless 5 ANC. */
class TlTest {
    private fun hex(s: String) = s.split(" ").map { it.toInt(16).toByte() }.toByteArray()

    private val capsRx = hex("AA 10 00 00 00 81 00 09 00 00 BF 1F DA 20 45 04 40 00")
    private val batteryRx = hex("AA 0B 00 00 06 81 01 04 00 00 01 01 32")

    @Test fun encodesCapturedRequests() {
        assertArrayEquals(hex("AA 07 00 00 00 01 00 00 00"), Tl.frame(Tl.CAPABILITIES, 0))
        assertArrayEquals(hex("AA 07 00 00 06 01 01 00 00"), Tl.frame(Tl.BATTERY, 1))
    }

    @Test fun decodesCapturedReplies() {
        val r = Tl.Reader()
        val caps = Tl.capabilities(r.feed(capsRx).single().data)!!
        assertTrue(caps.containsAll(listOf(Tl.BATTERY, Tl.ANC, Tl.SET_ANC, Tl.SWITCHES, Tl.EQ, Tl.BASS, Tl.KEYS)))
        assertFalse(Tl.FREE_MUSIC in caps)
        assertEquals(listOf(Tl.Battery(1, 50, false)), Tl.battery(r.feed(batteryRx).single().data))
    }

    @Test fun reassemblesSplitAndJoinedReads() {
        val r = Tl.Reader()
        val stream = byteArrayOf(0x13) + capsRx + batteryRx
        val packets = stream.toList().flatMap { r.feed(byteArrayOf(it)) }
        assertEquals(listOf(0x8100, 0x8106), packets.map { it.cmd })
        assertEquals(2, Tl.Reader().feed(capsRx + batteryRx).size)
    }

    @Test fun joinsMultiPartFrames() {
        val r = Tl.Reader()
        assertTrue(r.feed(hex("AA 09 01 00 00 06 81 01 04 00 00")).isEmpty())
        val p = r.feed(hex("AA 06 03 00 01 01 01 32")).single()
        assertEquals(listOf(Tl.Battery(1, 50, false)), Tl.battery(p.data))
    }

    @Test fun longFrameUsesTwoByteLength() {
        val data = ByteArray(200) { it.toByte() }
        val p = Tl.Reader().feed(Tl.frame(Tl.SET_KEYS, 7, data)).single()
        assertArrayEquals(data, p.data)
    }

    @Test fun errorStatusIsNotAValue() {
        assertNull(Tl.battery(hex("01 01 01 32")))
        assertNull(Tl.anc(hex("02")))
        assertNull(Tl.switches(hex("00 02 06 01")))
    }

    @Test fun profileForTestedModel() {
        val p = RealmeProfile.listed("realme Buds Wireless 5 ANC")!!
        assertEquals(6, p.ancModes.size)
        assertNull(RealmeProfile.listed("Some Other Buds"))
    }

    /** A fake headset checks that setters report what was observed, not what was requested. */
    @Test fun setterReportsUnchangedState() {
        val headset = RealmeHeadset(RealmeProfile.listed("realme Buds Wireless 5 ANC")!!, { cmd, _ ->
            when (cmd) {
                Tl.CAPABILITIES -> hex("00 BF 1F DA 20 45 04 40 00")
                Tl.ANC -> hex("00 01 01 01")
                Tl.SET_ANC -> hex("00")
                else -> null
            }
        }, {})
        assertTrue(headset.refresh())
        assertEquals(Feature.Value(AncMode.OFF), headset.state.anc)
        assertEquals(Feature.Unavailable, headset.state.battery)
        assertNotNull(headset.setAnc(AncMode.TRANSPARENCY))
        assertNull(headset.setAnc(AncMode.OFF))
    }

    @Test fun dropsOrphanAndOversizedFragments() {
        val r = Tl.Reader()
        assertTrue(r.feed(hex("AA 06 03 00 01 01 01 32")).isEmpty())
        fun part(flag: Int) = byteArrayOf(0xAA.toByte(), 0xD0.toByte(), 0x0F, flag.toByte(), 0, 0) + ByteArray(1997)
        r.feed(part(1))
        repeat(40) { r.feed(part(2)) }
        assertTrue(r.feed(part(3)).isEmpty())
        assertEquals(1, r.feed(batteryRx).size)
    }

    @Test fun notificationBeforeFirstRequestIsDelivered() {
        val got = java.util.concurrent.LinkedBlockingQueue<ByteArray>()
        val s = TlSession(java.io.ByteArrayInputStream(hex("AA 0B 08 00 04 02 02 04 00 01 01 01 3C")),
            java.io.ByteArrayOutputStream(), {}, {}, { got.add(it) }, {})
        s.start()
        assertArrayEquals(hex("01 01 01 3C"), got.poll(2, java.util.concurrent.TimeUnit.SECONDS))
    }

    @Test fun headsetAsksThePhoneToRing() {
        val got = java.util.concurrent.LinkedBlockingQueue<Pair<Int, ByteArray>>()
        val sent = java.io.ByteArrayOutputStream()
        val s = TlSession(java.io.ByteArrayInputStream(Tl.frame(Tl.PHONE_REQUEST, 9, hex("05")) + Tl.frame(Tl.PHONE_REQUEST, 10, hex("06"))),
            sent, {}, {}, {}, {}, { cmd, data -> got.add(cmd to data) })
        s.start()
        fun next() = got.poll(2, java.util.concurrent.TimeUnit.SECONDS)!!.also { assertEquals(Tl.PHONE_REQUEST, it.first) }.second
        assertEquals(true, Tl.ringRequest(next()))
        assertEquals(false, Tl.ringRequest(next()))
        assertNull(Tl.ringRequest(hex("01")))
        assertNull(Tl.ringRequest(ByteArray(0)))
        assertEquals(0, sent.size())
    }

    @Test fun greetsTheHeadsetBeforeAnythingElse() {
        fun sent(answer: ByteArray?) = mutableListOf<Pair<Int, List<Byte>>>().let { out ->
            Tl.greet { cmd, data -> out += cmd to data.toList(); answer.takeIf { cmd == Tl.CAPABILITIES } } to out.toList()
        }
        val (caps, all) = sent(hex("00 BF 1F DA 20 45 04 40 00"))
        assertTrue(Tl.REGISTER_MANY in caps!!)
        assertEquals(listOf(Tl.CAPABILITIES to emptyList(), Tl.PACKET_SIZE to hex("00 02").toList(), Tl.COLOR to emptyList<Byte>()), all)
        assertEquals(null to listOf(Tl.CAPABILITIES to emptyList<Byte>()), sent(null))
    }

    @Test fun subscribesToEveryEventTheHeadsetLists() {
        fun sent(caps: Set<Int>, list: ByteArray?) = buildList {
            Tl.subscribe(caps, listOf(1, 3)) { cmd, data -> if (cmd == Tl.EVENTS) list else null.also { add(cmd to data.toList()) } }
        }
        val many = setOf(Tl.REGISTER_MANY)
        assertEquals(listOf(Tl.REGISTER_MANY to hex("09 01 02 03 04 05 06 0D F1 F4").toList()), sent(many, hex("00 09 01 02 03 04 05 06 0D F1 F4")))
        val fallback = listOf(Tl.REGISTER_MANY to hex("02 01 03").toList())
        assertEquals(fallback, sent(many, null))
        assertEquals(fallback, sent(many, hex("01")))
        assertEquals(fallback, sent(many, hex("00 03 01")))
        assertEquals(emptyList<Any>(), sent(emptySet(), hex("00 01 01")))
    }

    @Test fun findPhoneSwitchIsReadOnItsOwn() {
        fun headset(answer: (ByteArray) -> ByteArray?) = RealmeHeadset(RealmeProfile.listed("realme Buds Wireless 5 ANC")!!, { cmd, data ->
            when (cmd) {
                Tl.CAPABILITIES -> hex("00 BF 1F DA 20 45 04 40 00")
                Tl.SWITCHES -> if (data.contentEquals(hex("01 26"))) answer(data) else hex("00 01 06 01")
                Tl.SET_SWITCH -> hex("00")
                else -> null
            }
        }, {}).also { assertTrue(it.refresh()) }
        assertEquals(Feature.Value(true), headset { hex("00 01 26 01") }.state.findPhone)
        assertEquals(Feature.Value(false), headset { hex("00 01 26 00") }.state.findPhone)
        assertEquals(Feature.Unsupported, headset { hex("00 00") }.state.findPhone)
        assertEquals(Feature.Unsupported, headset { hex("01") }.state.findPhone)
        val stubborn = headset { hex("00 01 26 00") }
        assertNotNull(stubborn.setFindPhone(true))
        assertNull(stubborn.setFindPhone(false))
    }

    @Test fun readerFailureClosesTheLink() {
        val closed = java.util.concurrent.CountDownLatch(2)
        val s = TlSession(java.io.ByteArrayInputStream(hex("AA 0B 08 00 04 02 02 04 00 01 01 01 3C")),
            java.io.ByteArrayOutputStream(), { closed.countDown() }, {}, { error("boom") }, { closed.countDown() })
        s.start()
        assertTrue(closed.await(2, java.util.concurrent.TimeUnit.SECONDS))
        assertNull(s.request(Tl.BATTERY))
    }
}
