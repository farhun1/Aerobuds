package app.aerobuds.soundcore

import app.aerobuds.headset.*
import org.junit.Assert.*
import org.junit.Test

class SoundcoreTest {
    private fun <T> connected(fake: FakeSoundcore, name: String = "", use: (SoundcoreHeadset) -> T): T {
        val h = SoundcoreHeadset(fake.device.wire, name, replyMs = 150, settleMs = 1)
        h.start()
        return use(h).also { h.close() }
    }

    /** The messages for one change, as `command: bytes`. */
    private fun messages(recording: String, id: String, vararg values: Int, state: (State) -> State = { it }): List<String> =
        changes(state(Recording.of(recording).state), id, values.toList())!!.map { m -> "%04X: ".format(m.command) + m.body.joinToString(",") { (it.toInt() and 0xFF).toString() } }

    private fun one(recording: String, id: String, vararg values: Int, state: (State) -> State = { it }) = messages(recording, id, *values, state = state).single()

    private fun hold(n: Int, value: Int) = List(n) { value }.joinToString(",")

    @Test fun packets() {
        assertArrayEquals(hex("08EE00000001010A0002"), Sc.frame(Message(Sc.STATE, bytes())))
        val stream = hex("09FF") + Sc.reply(0x0101, bytes(1, 2, 3)) + hex("09") + Sc.reply(0x0681, bytes())
        for (cut in 0..stream.size) {
            val r = Sc.Reader()
            val got = r.feed(stream.copyOf(cut)) + r.feed(stream.copyOfRange(cut, stream.size))
            assertEquals("cut $cut", listOf(0x0101 to 3, 0x0681 to 0), got.map { it.command to it.body.size })
        }
        val random = java.util.Random(1)
        repeat(3000) { Sc.Reader().feed(hex("09FF000001") + ByteArray(random.nextInt(60)).also(random::nextBytes)) }
    }

    @Test fun everyRecordedReportMakesSense() {
        for (r in Recording.ALL) {
            val s = r.state
            assertTrue("$r fits", s.fits)
            val snapshot = snapshot(s)
            assertTrue("$r has a battery", snapshot.battery.isNotEmpty())
            for (setting in snapshot.settings.filterIsInstance<Choice>()) {
                val known = setting.options.any { it.value == setting.value }
                // Written by hand for the reference, or a value the maker's own app offers.
                val excused = r.number in setOf(3930, 3931, 3951) || setting.title == "Colour" || r.title.startsWith("3388 out")
                assertTrue("$r: ${setting.id} is ${setting.value}", known || excused)
            }
            assertEquals("$r: ids", snapshot.settings.size, snapshot.settings.map { it.id }.toSet().size)
        }
    }

    @Test fun shortAndWrongReportsAreHarmless() {
        val random = java.util.Random(1)
        for (r in Recording.ALL) {
            for (size in 0..r.body.size) State(r.model, r.body.copyOf(size)).let { if (it.fits) snapshot(it) }
            repeat(50) { snapshot(State(r.model, ByteArray(r.body.size).also(random::nextBytes))) }
        }
        // A report for another model does not pass as this one's.
        assertFalse(State(Model.numbered(3947)!!, Recording.of("3035").body).fits)
    }

    @Test fun everySettingCanBeChangedAndIsReportedBack() {
        for (r in Recording.ALL) connected(FakeSoundcore(r), "soundcore " + r.model.names[0].second) { h ->
            for (setting in h.snapshot.settings) {
                val now = h.snapshot.settings.firstOrNull { it.id == setting.id } ?: continue
                val values: List<List<Int>> = when (now) {
                    is Toggle -> listOf(listOf(if (now.on) 0 else 1), listOf(if (now.on) 1 else 0))
                    is Choice -> now.options.map { listOf(it.value) }
                    is Level -> listOf(listOf(now.range.first), listOf(now.range.last))
                    is Steps -> listOf(listOf(7), listOf(3))
                    is Bands -> listOf(listOf(-6, 6, 0, 1, 2, 3, 4, 5))
                    is Hosts, is Action -> continue
                }
                for (v in values) assertNull("$r: ${now.id} to $v", h.set(now.id, v))
            }
        }
    }

    @Test fun equalizerMessages() {
        val ff = "${hold(9, 255)},0"
        assertEquals("0387: 1,0,0,0,160,130,140,140,160,160,160,140,120,0,255,255,0,$ff,0,0,0,0,0,$ff,125,118,123,120,124,122,124,121,120,0,0", one("3035", "equalizer", 1))
        assertEquals("0387: 254,254,0,0,60,120,120,120,120,120,120,180,120,120,255,255,0,$ff,0,0,0,0,0,$ff,112,124,119,121,119,121,116,129,120,0,0", one("3035", "gains", -6, 0, 0, 0, 0, 0, 0, 6))

        val test = "143,143,128,138,150,150,143,143,60,60,143,143,128,138,150,150,143,143,60,60"
        val q45 = "3040 test_with_known_good_packet"
        assertEquals(
            "0387: 0,0,17,0,${hold(9, 120)},0,${hold(9, 120)},0,0,1,0,$test,100,152,140,205,0,$test,${hold(9, 120)},0,${hold(9, 120)},0,0",
            one(q45, "equalizer", 0),
        )
        val drc = "128,116,121,119,121,119,124,111,120,0"
        assertEquals(
            "0387: 254,254,17,0,180,${hold(6, 120)},60,120,120,180,${hold(6, 120)},60,120,120,0,1,0,$test,100,152,140,205,0,$test,$drc,$drc,0",
            one(q45, "gains", 6, 0, 0, 0, 0, 0, 0, -6),
        )
        assertEquals("0283: 2,0,160,150,130,${hold(6, 120)},0,160,150,130,${hold(6, 120)},0", one("3388", "equalizer", 2))
        assertEquals("0283: 254,254,${hold(7, 120)},180,120,120,${hold(6, 120)},121,116,129,120,0".replace("120,120,120,120,120,120,121,116", "120,120,120,120,120,121,116"), one("3876", "gains", 0, 0, 0, 0, 0, 0, 0, 6))
        assertEquals("0283: 1,0,160,130,140,140,160,160,160,140,120,0,125,118,123,120,124,122,124,121,120,0", one("3944", "equalizer", 1))
        assertEquals("0283: 14,0,120,150,150,140,160,170,150,160,120,0,119,123,122,120,123,124,120,125,120,0", one("3949 r50i_matches_soundcore_app", "equalizer", 14))
        val reducer = "120,120,120,100,90,80,80,60,120,0"
        assertEquals("0281: 21,0,$reducer,$reducer", one("3933", "equalizer", 21))

        val up = "180,60,180,60,180,60,180,60,120,120"
        val corrected = "133,100,141,98,142,99,140,106,120,0"
        assertEquals(
            "0387: 254,254,0,0,$up,$up,255,255,0,$ff,$ff,0,0,0,0,0,$ff,$ff,$corrected,$corrected,0",
            one("3955", "gains", 6, -6, 6, -6, 6, -6, 6, -6),
        )
        val down = "115,117,116,116,116,116,116,114,120,0"
        assertEquals(
            "0387: 254,254,0,0,${hold(8, 60)},120,120,${hold(8, 60)},120,120,0,0,0,${hold(20, 120)},0,0,0,0,2,${hold(20, 120)},$down,$down,0",
            one("3955 set_equalizer_with_hear_id_initialized", "gains", *IntArray(8) { -6 }),
        )
        val first = "145,147,139,141,122,111,105,100,60,60"
        val second = "145,147,139,130,122,133,133,114,60,60"
        val spaced = "180,0,120,0,120,0,120,0,120,0,120,0,120,0,60,0,120,0,120,0"
        assertEquals(
            "0387: 254,254,0,0,180,${hold(6, 120)},60,120,120,180,${hold(6, 120)},60,120,120,0,0,0,$first,$first,0,0,0,0,1,$second,$second,$spaced,$spaced,0,0",
            one("3954", "gains", 6, 0, 0, 0, 0, 0, 0, -6),
        )
        val flat = "100,100,110,120,120,120,100,100,120,0"
        val flatCorrected = "118,119,119,120,120,121,118,118,120,0"
        assertEquals("0387: 9,0,0,0,$flat,30,255,0,$ff,0,0,0,0,0,$ff,$flatCorrected,0", one("1402 issue 1", "equalizer", 9))
        assertEquals(
            "0387: 9,0,0,0,$flat,30,3,0,125,135,150,150,137,119,109,103,60,60,255,255,255,255,1,125,125,124,125,127,126,126,121,60,60,$flatCorrected,0",
            one("1402 issue 2", "equalizer", 9),
        )
    }

    @Test fun correctedGains() {
        val examples = listOf(
            listOf(-60, 60, 23, 120, 22, -120, -4, 16) to listOf(-11, 14, -8, 16, 3, -18, 6, 1),
            List(8) { 120 } to listOf(10, 6, 7, 7, 7, 7, 7, 13),
            List(8) { 0 } to List(8) { 0 },
        )
        for ((gains, expected) in examples) assertEquals(expected, Equalizer.corrected(gains))
    }

    @Test fun buttonMessages() {
        assertEquals(listOf("0487: 0,1,15"), messages("3330", "call L", 15))
        assertEquals(listOf("0481: 1,0,99"), messages("3330", "key d", 3))
        val p30i = "3959 test_with_packet_from_github_issue_149"
        assertEquals(listOf("0481: 0,2,240"), messages(p30i, "key S", 0))
        assertEquals(listOf("0481: 1,2,241"), messages(p30i, "key s", 1))
        assertEquals(listOf("0481: 0,2,255"), messages(p30i, "key S", 15))
        val a20i = "3948 button_configuration_enabled_flags_are_ignored"
        assertEquals(listOf("0483: 1,2,1"), messages(a20i, "key s", 0))
        assertEquals(listOf("0481: 1,0,96"), messages(a20i, "key d", 0))
        assertEquals(listOf("0481: 1,1,48", "0483: 1,1,1"), messages(a20i, "key l", 0))
    }

    /** On the Space A40 both sides are switched off, and on, together. */
    @Test fun sidesThatGoTogether() = connected(FakeSoundcore(Recording.of("3936"))) { h ->
        assertNull(h.set("key D", listOf(15)))
        assertEquals(15, h.snapshot.setting<Choice>("key d").value)
        assertNull(h.set("key D", listOf(3)))
        assertEquals("what it did before", 6, h.snapshot.setting<Choice>("key d").value)
    }

    @Test fun noiseMessages() {
        assertEquals("0681: 1,80,1,0,1,5", one("3035", "noise:one 0", 1))
        assertEquals("0681: 2,80,0,1,0,5", one("3040 test_with_known_good_packet", "noise:q45 0", 2))
        assertEquals("0681: 2,80,1,0,1,1,3", one("3947", "noise:liberty4nc 0", 2))
        assertEquals("0681: 0,37,0,0,1,255,1", one("3959 test_with_packet_from_github_issue_149", "noise:p30i 2", 2))
        assertEquals("0681: 1,95,255,0,0,1", one("1402 issue 1", "noise:space2 0", 1))
        assertEquals("0681: 0,63,255,0,0,1", one("1402 issue 1", "noise:space2 1", 3))
    }

    @Test fun otherMessages() {
        val nc = "3947"
        assertEquals("1085: 1", one(nc, "game:new 0", 1))
        assertEquals("1086: 0", one(nc, "leak 0", 0))
        assertEquals("0286: 1", one(nc, "surround 0", 1))
        assertEquals("018C: 1", one(nc, "weartone 0", 1))
        assertEquals("0181: 1", one(nc, "wear 0", 1))
        assertEquals("0486: 0", one(nc, "lock 0", 0))
        assertEquals("1082: 0", one(nc, "lowbattery 0", 0))
        assertEquals("a byte that says the controls are off", "1094: 1", one("1101", "untouchable 0", 0))
        assertEquals("1081: 1,0,0", one("1202", "spatial:p31i 0", 1))
        assertTrue(one("1202", "spatial:p31i 0", 0).startsWith("0387: 0,0,0,0,"))
        val space2 = "1402 issue 1"
        assertEquals("01FF: 1", one(space2, "ldac 0", 1))
        assertEquals("01AE: 0", one(space2, "voice:noise 0", 0))
        assertEquals("0481: 0,0,7", one(space2, "double:bass 0", 7))
        assertEquals("0461: 0,1,13", one(space2, "long:space2 0", 13))
        assertEquals("0186: 1,2", one(space2, "off:long 0", 3))
        assertEquals("0186: 0,0", one(space2, "off:long 0", 0))
        assertEquals("1281: 2", one("3955", "immersive 0", 2) { it.with(extra = mapOf("immersive" to bytes(0))) })
    }

    @Test fun equalizerNeedsBothEarbuds() {
        val s = Recording.of("3959 test_with_packet_from_github_issue_149_modified_to_disable_tws").state
        assertFalse(s.both)
        assertFalse(snapshot(s).settings.any { it.id == "equalizer" || it.id == "gains" })
        assertNull(changes(s, "equalizer", listOf(1)))
        val lone = Recording.of("1202").let { r -> State(r.model, r.body.copyOf().also { it[1] = 0 }) }
        assertEquals(0x1081, changes(lone, "spatial:p31i 0", listOf(0))!!.single().command)
    }

    @Test fun gameModeNeedsNewFirmware() {
        fun has(title: String) = snapshot(Recording.of(title).state).settings.any { it.id == "game:p30i 0" }
        assertFalse(has("3959 has_no_gaming_mode_on_old_firmware"))
        assertTrue(has("3959"))
    }

    @Test fun olderModelsAreRecognisedToo() = connected(FakeSoundcore(Recording.of("3951")), "Soundcore Liberty Air 2 Pro") { h ->
        assertTrue(h.snapshot.sections.last().controls.contains(Note("soundcore Liberty Air 2 Pro")))
    }

    @Test fun unknownModelsAreLeftToOthers() {
        val r = Recording.of("3947")
        val body = r.body.copyOf().also { "9999".toByteArray().copyInto(it, 16) }
        val fake = FakeSoundcore(Recording("3947", "", mapOf(Sc.STATE to body)))
        val h = SoundcoreHeadset(fake.device.wire, "soundcore Something", replyMs = 50)
        assertThrows(java.io.IOException::class.java) { h.start() }
        h.close()
        assertEquals(3953, Model.called("soundcore Liberty 4")!!.names[0].first)
        assertNull(Model.called("Liberty 4 Ultra"))
    }

    @Test fun ignoredChangesAreReported() = connected(FakeSoundcore(Recording.of("3947"), keeps = false)) { h ->
        assertNotNull(h.set("lock 0", listOf(0)))
        assertTrue(h.snapshot.setting<Toggle>("lock 0").on)
    }

    @Test fun rememberedDevices() {
        val fake = FakeSoundcore(Recording.of("3947"))
        connected(fake) { h ->
            val (phone, laptop) = h.snapshot.setting<Hosts>("hosts").devices
            assertEquals(listOf("Phone", "Laptop"), listOf(phone.name, laptop.name))
            assertEquals("the phone in use cannot be forgotten", listOf(HostAction.DISCONNECT), phone.actions)
            assertNull(h.set("hosts", listOf(laptop.key, HostAction.CONNECT.wire)))
            assertNull(h.set("hosts", listOf(laptop.key, HostAction.DISCONNECT.wire)))
            assertNull(h.set("hosts", listOf(laptop.key, HostAction.FORGET.wire)))
            assertEquals(1, h.snapshot.setting<Hosts>("hosts").devices.size)
            assertFalse(fake.device.log.any { "Phone" in it || "3947" in it })
        }
    }

    @Test fun newsLeadToOneQuestion() {
        val fake = FakeSoundcore(Recording.of("3947"))
        connected(fake) { h ->
            val before = fake.device.sent.size
            fake.answers[Sc.STATE] = fake.answers.getValue(Sc.STATE).copyOf().also { it[2] = 5 }
            repeat(3) { fake.device.say(Sc.reply(0x0103, bytes(5, 4))) }
            eventually { h.snapshot.battery.first().percent == 100 }
            Thread.sleep(50)
            assertEquals(before + 1, fake.device.sent.size)
        }
    }
}
