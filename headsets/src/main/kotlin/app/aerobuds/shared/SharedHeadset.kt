package app.aerobuds.shared

import app.aerobuds.headset.Action
import app.aerobuds.headset.Control
import app.aerobuds.headset.Headset
import app.aerobuds.headset.HostAction
import app.aerobuds.headset.Hosts
import app.aerobuds.headset.Picture
import app.aerobuds.headset.Setting
import app.aerobuds.headset.Snapshot
import app.aerobuds.headset.shows
import io.github.omegadestroyer.pairfree.bluetooth.EarbudsConnection
import io.github.omegadestroyer.pairfree.bluetooth.LinkStatus
import io.github.omegadestroyer.pairfree.bluetooth.LinkStatus.Reason
import io.github.omegadestroyer.pairfree.bluetooth.Paired
import io.github.omegadestroyer.pairfree.brands.Brands
import io.github.omegadestroyer.pairfree.brands.PlatformInfo
import io.github.omegadestroyer.pairfree.brands.Transport
import io.github.omegadestroyer.pairfree.eq.EqSetting
import java.io.IOException
import java.util.concurrent.Executors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/**
 * A headset of any of [SharedBrands]. PairFree's connection does the talking, on a thread of its own that nothing else
 * may touch it from; this turns what it knows into a [Snapshot] and the user's changes into its commands.
 *
 * A change is only called done when the earphones answered it, because PairFree shows it before they do.
 */
class SharedHeadset(
    private val device: Paired,
    transport: Transport,
    private val platform: PlatformInfo,
    /** Must never be given a name, an address or a serial number. */
    private val log: (String) -> Unit = {},
    private val changed: () -> Unit = {},
    private val silent: () -> Unit = {},
    private val lost: () -> Unit = {},
) : Headset {
    /** How long things may take, in milliseconds. */
    internal class Times(
        /** To find the headset, open its channel and hear from it. */
        val start: Long = 45_000,
        /** To hear from it once the channel is open. */
        val silence: Long = 12_000,
        /** Without news for this long, it has said what it had to say. */
        val quiet: Long = 500,
        /** For everything it has to say when the channel opens. */
        val settle: Long = 6_000,
        /** For a change to go out; the link gives up on a write after 5 seconds. */
        val send: Long = 6_000,
        /** Several brands are asked what they hold only 3 seconds after a change. */
        val confirm: Long = 6_000,
        /** Some headsets restart their Bluetooth link to apply a change. */
        val rejoin: Long = 25_000,
    )

    internal var times = Times()

    private val wire = Watched(transport)
    private val thread = Executors.newSingleThreadExecutor { Thread(it, "shared headset").apply { isDaemon = true } }
    private val job = SupervisorJob().apply { invokeOnCompletion { thread.shutdown() } }
    private val scope = CoroutineScope(job + thread.asCoroutineDispatcher() + CoroutineExceptionHandler { _, e ->
        // A fault in a brand's code can end its session without telling the connection.
        log("stopped: ${e.javaClass.simpleName}")
        fail(LOST)
    })
    private val connection = EarbudsConnection(scope, wire, platform, log = { log(masked(it)) })
    private val numbers = Numbers()
    private val shape = SharedBrands.shape(device)

    /** Null when the first page is ready, or why there will be none. */
    private val opened = CompletableDeferred<String?>()

    // Everything below belongs to the thread, except that the page can be read from any.
    @Volatile private var drawn = Drawn(Snapshot(), emptyMap(), Finder(emptyList(), connection.state.value))
    private var settling: Job? = null
    /** The page follows the session. Not while a new session has only begun to answer, nor while a change waits for its answer. */
    private var steady = false
    private var asking = false
    private var ringing = false
    private var hush: Job? = null
    private var sent: EqSetting? = null
    private val doubts = HashMap<String, Doubt>()
    @Volatile private var closed = false

    /** A change nobody confirmed: while the session still shows the [guess], the screen shows what was [there] before. */
    private class Doubt(val guess: Setting, val there: Setting, val picture: Picture?)

    override val snapshot: Snapshot get() = drawn.snapshot

    /** The brands read their settings when the channel opens. */
    override val reconnectToRefresh get() = true
    override fun refresh(): String? = null

    override fun start() {
        // A connection that is still closing holds the channel this one needs.
        runBlocking { withTimeoutOrNull(CLOSE_MS) { closing?.join() } }
        scope.launch { merge(connection.status, connection.state, connection.settings, connection.eqEvents).collect { follow() } }
        scope.launch { connection.connect(device) }
        val problem = runBlocking { withTimeoutOrNull(times.start) { opened.await() ?: "" } } ?: failure(if (connection.status.value is LinkStatus.Connected) null else Reason.COULD_NOT_OPEN)
        if (problem.isEmpty()) return
        close()
        throw IOException(problem)
    }

    private fun follow() {
        when (val status = connection.status.value) {
            is LinkStatus.Failed -> {
                log("failed: ${status.reason}")
                fail(failure(status.reason))
            }
            is LinkStatus.Connected -> if (steady) redraw() else if (settling?.isActive != true) settling = scope.launch { settle() }
            else -> {
                steady = false
                settling?.cancel()
                settling = null
            }
        }
    }

    /** Waits until a session that has just begun has said what it knows, so the page does not grow and shrink in front of the user. */
    private suspend fun settle() {
        val since = System.nanoTime()
        while (true) {
            delay(TICK_MS)
            val told = connection.state.value.values.isNotEmpty() || connection.settings.value.any { it.settings.isNotEmpty() }
            if (wire.heard == wire.fresh || !told) {
                if (ms(since) > times.silence) return fail(failure(null))
                continue
            }
            if (ms(since) > times.settle || (ms(wire.heardAt) >= times.quiet && page().covers(drawn))) break
        }
        steady = true
        doubts.clear()
        redraw()
        opened.complete(null)
    }

    /** Ends it: [start] says why, or after that the app is told once. */
    private fun fail(reason: String) {
        if (!opened.complete(reason) && opened.getCompleted() == null && !closed) {
            close()
            lost()
        }
    }

    private fun page(): Drawn {
        val state = connection.state.value
        val driver = connection.driver
        val spec = Brands[device.brand]
        val model = spec.model(device, state)
        return SharedPage(device.name, shape, numbers)
            .draw(state, model, spec.groups(state, model, connection.settings.value), Equalizer.of(driver?.eqSource(device, model), sent), Places.of(driver))
    }

    private fun redraw() {
        if (asking || closed) return
        val before = snapshot
        val page = try { page() } catch (e: RuntimeException) { return log("page: ${e.javaClass.simpleName}") }
        drawn = if (doubts.isEmpty()) page else page.with(doubted(page.snapshot))
        if (page.finder.ringing) {
            ringing = true
            hush?.cancel()
        } else if (ringing && hush?.isActive != true) hush = scope.launch {
            // One side can say that it stopped when the other was already told to start.
            delay(HUSH_MS)
            if (closed) return@launch
            ringing = false
            silent()
        }
        if (snapshot != before) changed()
    }

    private fun doubted(s: Snapshot): Snapshot = s.copy(sections = s.sections.map { section ->
        val found = section.controls.mapNotNull { c -> (c as? Setting)?.let { doubts[it.id] }?.takeIf { it.guess == c } }
        if (found.isEmpty()) section else section.copy(controls = section.controls.map<Control, Control> { c ->
            if (c is Picture) found.firstNotNullOfOrNull { it.picture } ?: c else found.firstOrNull { it.guess == c }?.there ?: c
        })
    })

    override fun set(id: String, values: List<Int>): String? = onThread {
        val before = drawn
        val ask = before.ask(id, values) ?: return@onThread "This is not offered right now."
        if (before.snapshot.shows(id, values)) return@onThread null
        val done: ((Drawn) -> Boolean)? = when (before.setting(id)) {
            is Action -> null
            is Hosts -> { page -> (page.setting(id) as? Hosts)?.devices?.none { it.key == values[0] && HostAction.FORGET in it.actions } != false }
            else -> { page -> page.snapshot.shows(id, values) }
        }
        asking = true
        try {
            change(ask, done).also { if (it == UNCONFIRMED) doubt(id, before) else doubts.remove(id) }
        } finally {
            asking = false
            if (steady) redraw()
        }
    }

    /** Sends [ask] and waits until the earphones answered and [done] holds; null if nothing they report would show it. */
    private suspend fun change(ask: Ask, done: ((Drawn) -> Boolean)?): String? {
        send(ask)?.let { return it }
        if (done == null) return null
        if (ask is Ask.Tune && !page().reportsEqualizer) return "Sent, but these earphones do not report their equalizer, so it is not certain that they took it."
        val since = System.nanoTime()
        var rejoining = false
        var looked = -1L
        while (ms(since) < if (rejoining) times.rejoin else times.confirm) {
            delay(TICK_MS)
            if (!steady) { rejoining = true; continue }
            if (!rejoining && !wire.answered) continue
            // An answer can come in pieces, but some headsets never stop talking.
            if (ms(wire.heardAt) < times.quiet / 2 && ms(since) < times.confirm / 2) continue
            if (looked == wire.heard) continue
            looked = wire.heard
            if (done(page())) return null
        }
        return if (!steady) "The earphones have not come back yet, so it is not certain that they took the change." else if (!rejoining && !wire.answered) UNCONFIRMED else "The earphones kept their setting."
    }

    /** Null once it went out. */
    private suspend fun send(ask: Ask): String? {
        // It would only queue behind these, and their answers are not the answer to it.
        withTimeoutOrNull(times.send) { while (connection.driver?.idle == false) delay(TICK_MS) }
        if (!steady) return "The connection is being repaired. Try again in a moment."
        wire.expect()
        when (ask) {
            is Ask.Shared -> connection.set(ask.command, *ask.payload)
            is Ask.Change -> connection.changeSetting(ask.change)
            is Ask.Tune -> { sent = ask.tuning.setting; connection.sendEq(ask.tuning.frames) }
        }
        val since = System.nanoTime()
        while (!wire.sent) {
            if (ms(since) > times.send) return "The earphones cannot do this right now."
            delay(TICK_MS)
        }
        return null
    }

    private fun doubt(id: String, before: Drawn) {
        val there = before.setting(id) ?: return
        val guess = page().setting(id) ?: return
        val picture = before.snapshot.sections.firstOrNull { there in it.controls }?.controls?.firstNotNullOfOrNull { it as? Picture }
        doubts[id] = Doubt(guess, there, picture)
    }

    /** The user hears whether it works, so there is no waiting for an answer. */
    override fun ring(left: Boolean, right: Boolean): String? = onThread {
        // Changing sides stops one before the other starts, which is not the end of the sound.
        asking = true
        hush?.cancel()
        try {
            for (ask in page().finder.asks(left, right)) send(ask)?.let { return@onThread it }
            ringing = page().finder.ringing
            null
        } finally {
            asking = false
            redraw()
        }
    }

    private fun onThread(block: suspend () -> String?): String? = try {
        runBlocking { scope.async { block() }.await() }
    } catch (_: CancellationException) {
        CLOSED
    } catch (e: RuntimeException) {
        log("change: ${e.javaClass.simpleName}")
        "This did not work with these earphones."
    }

    override fun close() {
        if (closed) return
        closed = true
        opened.complete(CLOSED)
        closing = job
        scope.launch {
            try { connection.disconnect() } finally { job.cancel() }
        }
    }

    private fun failure(reason: Reason?): String {
        val app = SharedBrands.officialApp(device).let { if (it.isEmpty()) "" else " If $it is running, force-stop it, then tap Connect." }
        return when (reason) {
            Reason.BLUETOOTH_OFF -> "Bluetooth is switched off."
            Reason.NO_PERMISSION -> "Aerobuds has no permission to use Bluetooth. Allow Nearby devices in the app’s settings."
            Reason.NO_SCAN_PERMISSION -> if (platform.androidSdk < 31) "These earphones can only be found with a Bluetooth scan. Before Android 12 that needs the location permission, which Aerobuds never asks for."
            else "These earphones can only be found with a Bluetooth scan. Allow it in the app’s settings, then tap Connect."
            Reason.NOT_FOUND -> "The earphones were not found nearby. Take them out of the case and keep them close.$app"
            Reason.HIDDEN_BY_ANDROID, Reason.NEEDS_NEWER_ANDROID -> "This Android version does not let the app open these earphones’ channel."
            Reason.COULD_NOT_OPEN -> "The earphones did not open their control channel. Check that they are connected.$app"
            Reason.LOST -> LOST
            null -> "The earphones opened their channel but do not answer. This model may not be supported.$app"
        }
    }

    private companion object {
        @Volatile var closing: Job? = null

        const val TICK_MS = 20L
        const val CLOSE_MS = 500L
        const val HUSH_MS = 1_000L
        const val LOST = "Connection lost"
        const val CLOSED = "Not connected"
        const val UNCONFIRMED = "The earphones did not confirm the change. Reconnect to see what they hold."

        fun ms(since: Long) = (System.nanoTime() - since) / 1_000_000

        private val MESSAGE = Regex("^\\s*(send|recv|read|reply|write|no acknowledgement)\\b.*", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        private val ADDRESS = Regex("([0-9a-f]{2}[:_-]){5}[0-9a-f]{2}|[0-9a-f]{10,}", RegexOption.IGNORE_CASE)

        /** Messages can hold names and serial numbers, so only their direction is kept. */
        fun masked(line: String) = MESSAGE.replace(line, "$1").replace(ADDRESS, "(hidden)")
    }
}
