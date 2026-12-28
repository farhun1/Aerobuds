package app.aerobuds.shared

import app.aerobuds.headset.*
import java.io.IOException
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

/** What [SharedHeadset] does whatever the brand: coming, going, and nonsense from the other side. */
class SharedHeadsetTest {
    private val battery = hex("aa250d0100005050ffffffffffffffff")

    /** Headphones that say how full they are whenever they are asked something. */
    private fun jbl() = Tried("JBL Tune 720BT", FakeEarphones { listOf(battery) })

    private fun failure(t: Tried): String {
        val from = System.nanoTime()
        try { t.headset.start() } catch (e: IOException) {
            assertTrue("${t.name} took too long", System.nanoTime() - from < 7_000_000_000)
            assertEquals("start() says it, so nobody else is told", 0, t.lost.get())
            return e.message!!
        }
        throw AssertionError("${t.name} started")
    }

    @Test fun silentEarphonesFailInTime() = together(SAMPLES.values) { name ->
        val said = failure(Tried(name, FakeEarphones()))
        assertTrue("$name: $said", said.startsWith("The earphones opened their channel but do not answer") || said.startsWith("The earphones did not open"))
    }

    @Test fun aClosedDoorFailsInTime() = together(SAMPLES.values) { name ->
        val said = failure(Tried(name, FakeEarphones().apply { refuses = IOException("refused") }))
        assertTrue("$name: $said", said.startsWith("The earphones did not open their control channel"))
    }

    @Test fun everyReasonHasItsOwnSentence() {
        assertTrue(failure(Tried("QCY MeloBuds N70", FakeEarphones().apply { mayScan = false })).contains("Allow it in the app"))
        assertTrue(failure(Tried("QCY MeloBuds N70", FakeEarphones().apply { found = false })).contains("not found nearby"))
        assertTrue(failure(Tried("WF-1000XM5", FakeEarphones().apply { refuses = SecurityException() })).contains("no permission"))
        assertTrue(failure(Tried("WF-1000XM5", FakeEarphones().apply { refuses = IOException() })).contains("Sound Connect"))
    }

    @Test fun closingIsQuickAndSafe() {
        val waiting = Tried("WF-1000XM5", FakeEarphones())
        val said = arrayOfNulls<String>(1)
        val start = Thread { try { waiting.headset.start() } catch (e: IOException) { said[0] = e.message } }.apply { start() }
        Thread.sleep(100)
        val from = System.nanoTime()
        List(3) { Thread { waiting.headset.close() }.apply { start() } }.forEach { it.join() }
        waiting.headset.close()
        assertTrue(System.nanoTime() - from < 1_500_000_000)
        start.join(1000)
        assertEquals("Not connected", said[0])
        assertEquals("Not connected", waiting.headset.set("noise", listOf(1)))
        assertEquals("Not connected", waiting.headset.ring(left = true, right = false))
        eventually { Thread.getAllStackTraces().keys.none { it.name == "shared headset" && it.isAlive && it.state == Thread.State.RUNNABLE } }

        val never = Tried("WF-1000XM5", FakeEarphones())
        never.headset.close()
        assertEquals("Not connected", assertThrows(IOException::class.java) { never.headset.start() }.message)

        val open = jbl().started()
        open.headset.close()
        assertEquals(0, open.lost.get())
        assertEquals("Not connected", open.headset.set("noise", listOf(1)))
    }

    @Test fun aRepairedDropDoesNotFlickerAndALastingOneIsToldOnce() {
        val t = jbl().started()
        assertEquals(listOf(Cell(Part.SINGLE, 80, false)), t.snapshot.battery)
        val page = t.snapshot
        t.pages.clear()
        t.phones.hangUp()
        eventually { t.phones.opened.get() == 2 }
        Thread.sleep(400)
        assertEquals(emptyList<Snapshot>(), t.pages)
        assertEquals(page, t.snapshot)
        assertEquals(0, t.lost.get())

        // PairFree tries 5 times, for 19 seconds.
        t.phones.refuses = IOException("gone")
        t.phones.hangUp()
        repeat(230) { if (t.lost.get() == 0) Thread.sleep(100) }
        assertEquals(1, t.lost.get())
        t.headset.close()
        assertEquals(1, t.lost.get())
        assertEquals("Not connected", t.headset.set("noise", listOf(1)))
    }

    @Test fun silenceAfterADropIsALostConnection() {
        val t = jbl().started()
        t.phones.deaf = true
        t.phones.hangUp()
        eventually { t.phones.opened.get() == 2 }
        eventually { t.lost.get() == 1 }
        assertEquals("Not connected", t.headset.set("noise", listOf(1)))
    }

    @Test fun nothingPrivateIsLogged() {
        val t = jbl().started()
        t.headset.close()
        assertTrue(t.log.isNotEmpty())
        for (line in t.log) assertFalse(line, line.contains("AA:BB", true) || line.contains("Tune") || Regex("[0-9a-fA-F]{10,}").containsMatchIn(line))
    }

    // Nonsense

    private val frames = javaClass.getResource("/app/aerobuds/shared/frames.txt")!!.readText().lines().filter { it.isNotEmpty() && it[0] != '#' }
        .groupBy({ it.substringBefore(' ') }, { hex(it.substringAfter(' ')) })

    /** Answers everything with noise, with real messages, and with real ones that were damaged. */
    private fun mad(brand: String, seed: Int): FakeEarphones {
        val random = Random(seed)
        val known = frames[brand].orEmpty()
        val message = {
            val real = known.randomOrNull(random)
            when {
                real == null || random.nextInt(4) == 0 -> random.nextBytes(random.nextInt(1, 60))
                random.nextInt(3) == 0 -> real.copyOf().also { it[random.nextInt(it.size)] = random.nextInt().toByte() }
                else -> real
            }
        }
        // Some messages are answered at once, which would never end.
        var left = 1000
        return FakeEarphones(List(20) { message() }) { if (left-- > 0) List(random.nextInt(3)) { message() } + if (random.nextInt(4) == 0) listOf(it) else emptyList() else emptyList() }
    }

    @Test fun nonsenseNeverBreaksAPage() = together(SAMPLES.entries.flatMap { (brand, name) -> List(3) { Triple(brand, name, it) } }) { (brand, name, seed) ->
        val t = Tried(name, mad(brand, seed))
        val came = try { t.headset.start(); true } catch (_: IOException) { false }
        check(name, t.snapshot)
        t.pages.forEach { check(name, it) }
        if (came) prod(t, Random(seed))
        t.headset.close()
        assertTrue("$name: ${t.log.filter { it.startsWith("page:") }}", t.log.none { it.startsWith("page:") })
    }

    /** Tries everything the page offers, and what it does not. */
    private fun prod(t: Tried, random: Random) {
        val old = t.snapshot
        val hidden = listOf("factory_reset", "power_off", "restart", "REBOOT", "sh_fit_test", "by_name", "ugreen_factory_reset").flatMap { listOf(it, "row $it", "set $it") }
        for (id in hidden) assertNotNull("${t.name}: $id", t.headset.set(id, listOf(1)))
        for (setting in (old.settings.shuffled(random).take(12) + t.snapshot.settings.shuffled(random).take(12))) {
            val values = when (setting) {
                is Toggle -> listOf(listOf(if (setting.on) 0 else 1), listOf(7))
                is Choice -> listOf(listOf(setting.options.random(random).value), listOf(4711))
                is Level -> listOf(listOf(setting.range.random(random)), listOf(setting.range.last + 1))
                is Bands -> listOf(setting.gains.map { (setting.min..setting.max).random(random) }, setting.gains + 0)
                is Action -> listOf(listOf(1), listOf(0))
                is Hosts -> setting.devices.map { listOf(it.key, HostAction.FORGET.wire) } + listOf(listOf(99, 2))
                is Steps -> emptyList()
            }
            for (v in values + listOf(emptyList())) t.headset.set(setting.id, v)
            check(t.name, t.snapshot)
        }
        t.headset.ring(left = true, right = false)
        t.headset.ring(left = false, right = false)
        check(t.name, t.snapshot)
        assertNotNull(t.headset.set("no such setting", listOf(1)))
    }
}
