package app.aerobuds

import app.aerobuds.audio.EqSettings
import app.aerobuds.audio.PhoneEq
import org.junit.Assert.*
import org.junit.Test

class PhoneEqTest {
    @Test fun presetsMatchTheBands() {
        PhoneEq.PRESETS.forEach { (name, gains) ->
            assertEquals(name, PhoneEq.FREQUENCIES.size, gains.size)
            assertTrue(name, gains.all { it in PhoneEq.MIN..PhoneEq.MAX })
        }
    }

    @Test fun stepsFollowTheSliders() {
        val gains = listOf(6, 5, 4, 2, 0, -3, 0, 2, 4, 10)
        val steps = PhoneEq.steps(gains)
        assertTrue(steps.zipWithNext().all { (a, b) -> a.cutoff < b.cutoff })
        PhoneEq.FREQUENCIES.forEachIndexed { i, hz ->
            assertEquals("$hz Hz", gains[i].toFloat(), steps.first { hz <= it.cutoff }.gain, 0.01f)
        }
    }

    @Test fun nothingEndsUpLouder() {
        for (gains in PhoneEq.PRESETS.map { it.second } + listOf(List(10) { 10 }, List(10) { -10 })) {
            val pre = PhoneEq.preamp(gains)
            assertTrue(PhoneEq.steps(gains).all { it.gain + pre <= 0.001f })
        }
        assertEquals(0f, PhoneEq.preamp(PhoneEq.FLAT), 0f)
        assertEquals(0f, PhoneEq.preamp(List(10) { -4 }), 0f)
    }

    @Test fun savedGainsAreChecked() {
        assertEquals(PhoneEq.FLAT, PhoneEq.parseGains(null))
        assertEquals(PhoneEq.FLAT, PhoneEq.parseGains("1,2,x"))
        assertEquals(10, PhoneEq.parseGains("99,0,0,0,0,0,0,0,0,0")[0])
        assertEquals(listOf(1, 2, 3, 4, 5, 6, 7, 8, 9, -9), PhoneEq.parseGains("1,2,3,4,5,6,7,8,9,-9"))
    }

    @Test fun customIsUsedOnlyWhenPicked() {
        val custom = List(10) { 3 }
        assertEquals(custom, EqSettings(preset = PhoneEq.CUSTOM, custom = custom).gains)
        assertEquals(PhoneEq.FLAT, EqSettings(preset = 0, custom = custom).gains)
    }
}
