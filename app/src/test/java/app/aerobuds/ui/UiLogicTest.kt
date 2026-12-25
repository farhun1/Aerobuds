package app.aerobuds.ui

import app.aerobuds.audio.smoothCurve
import app.aerobuds.bt.PhoneSound
import app.aerobuds.bt.PhoneSpatial
import app.aerobuds.realme.CustomEq
import app.aerobuds.realme.RealmeProfile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UiLogicTest {
    @Test fun nameIsCutAtWholeCharacters() {
        assertEquals("a".repeat(24), limitUtf8("a".repeat(30)))
        assertEquals("é".repeat(12), limitUtf8("é".repeat(13)))
        assertEquals("a".repeat(23), limitUtf8("a".repeat(23) + "é"))
        val emoji = "\uD83C\uDFA7"
        assertEquals(emoji.repeat(6), limitUtf8(emoji.repeat(7)))
        assertEquals("", limitUtf8(""))
    }

    @Test fun curvePassesThroughBandsWithoutOvershoot() {
        val points = listOf(0f, 6f, 6f, -6f, 0f)
        val curve = smoothCurve(points, 10)
        assertEquals(41, curve.size)
        points.forEachIndexed { i, p -> assertEquals(p, curve[i * 10], 0.001f) }
        assertTrue(curve.all { it in -6.001f..6.001f })
    }

    @Test fun draftDirtyCheck() {
        val draft = EqDraft.of(CustomEq.flat(RealmeProfile("realme Buds Air7"), ""))
        assertFalse(draft.dirty)
        assertTrue(draft.copy(name = "x").dirty)
        assertTrue(draft.withGain(0, 1).dirty)
        assertFalse(draft.withGain(0, 1).withGain(0, 0).dirty)
        assertEquals(6, draft.withGain(0, 99).gains[0])
        assertEquals(List(6) { 0 }, draft.withGain(2, -3).flat().gains)
    }

    @Test fun newEqualizerBandsDependOnModel() {
        assertEquals(62, CustomEq.flat(RealmeProfile("realme Buds Air7"), "").bands.first().frequency)
        assertEquals(100, CustomEq.flat(RealmeProfile("realme Buds Air6 Pro"), "").bands.first().frequency)
        assertEquals(listOf("62", "1k", "4.3k", "12k"), listOf(62, 1000, 4300, 12000).map(::frequencyLabel))
    }

    @Test fun addressesAreNeverShown() {
        assertEquals("Unnamed device", displayName("AA:BB:CC:DD:EE:FF"))
        assertEquals("<< 01 [address] 02", redact("<< 01 FF EE DD CC BB AA 02", listOf("AA:BB:CC:DD:EE:FF")))
        assertEquals("x [address]", redact("x aa:bb:cc:dd:ee:ff", emptyList()))
    }

    @Test fun phoneSoundNeverClaimsWhatThePhoneLacks() {
        val none = PhoneSound(false, null, null, PhoneSpatial.NONE, null)
        assertTrue("does not have" in dolbyText(none))
        assertTrue("OReality Audio comes only with" in spatialText(none))
        PhoneSpatial.entries.forEach { assertEquals(it == PhoneSpatial.ON, " is on " in spatialText(none.copy(spatial = it))) }
    }
}
