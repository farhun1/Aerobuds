package app.aerobuds

import android.annotation.SuppressLint
import android.app.Application
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import android.os.Build
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.aerobuds.bt.AudioDevice
import app.aerobuds.bt.Bluetooth
import app.aerobuds.bt.Devices
import app.aerobuds.bt.shared.AndroidTransport
import app.aerobuds.bt.shared.platformInfo
import app.aerobuds.bt.socket
import app.aerobuds.find.PhoneFinder
import app.aerobuds.headset.Channel
import app.aerobuds.headset.Headset
import app.aerobuds.headset.Route
import app.aerobuds.headset.Snapshot
import app.aerobuds.headset.Wire
import app.aerobuds.realme.FitTest
import app.aerobuds.realme.HeadsetState
import app.aerobuds.realme.RealmeHeadset
import app.aerobuds.realme.RealmeProfile
import app.aerobuds.realme.Tl
import app.aerobuds.realme.TlSession
import app.aerobuds.realme.redact
import app.aerobuds.shared.SharedHeadset
import app.aerobuds.ui.EqDraft
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.Closeable
import java.io.IOException

enum class Link { IDLE, CONNECTING, CONNECTED, FAILED }

/** How long a disconnect may spend silencing the headset before the socket is closed regardless. */
private const val CLOSE_DEADLINE_MS = 5000L

/** Android never reports a failure when another app already holds the control channel. */
private const val CONNECT_DEADLINE_MS = 10_000L
private const val CHANNEL_BUSY =
    "The headset's control channel did not open. Check that the headset is connected. If the maker's own app, such as realme Link or HeyMelody, is running, force-stop it, then tap Connect."
private const val AIRPODS_OLD_ANDROID = " Before Android 17 many phones have a Bluetooth fault that prevents this."

class HeadsetViewModel(app: Application) : AndroidViewModel(app) {
    var bluetooth by mutableStateOf(Bluetooth.ON)
        private set
    var devices by mutableStateOf(emptyList<AudioDevice>())
        private set
    var selected by mutableStateOf<AudioDevice?>(null)
        private set
    /** To be opened once the user has answered a permission question. Kept here, so turning the phone does not lose it. */
    var asking: AudioDevice? = null
    var link by mutableStateOf(Link.IDLE)
        private set
    var state by mutableStateOf(HeadsetState())
        private set
    var busy by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)
        private set
    var finding by mutableStateOf(false)
        private set
    /** The equalizer being edited. Kept here, not in saved instance state, so it never reaches disk. */
    var draft by mutableStateOf<EqDraft?>(null)
    var savingDraft by mutableStateOf(false)
        private set
    val log = mutableStateListOf<String>()

    /** What a headset of any brand but realme reports; realme ones use [state]. */
    var snapshot by mutableStateOf<Snapshot?>(null)
        private set
    /** The way in use, or while not connected the one that is tried first. */
    private var active by mutableStateOf<Route?>(null)
    val route: Route? get() = active.takeIf { link == Link.CONNECTED } ?: selected?.support?.routes?.firstOrNull()

    val profile: RealmeProfile? get() = (route as? Route.Realme)?.profile

    /** One attempt to hold the control link. A stale one can never touch the screen again. */
    private class Connection {
        private var socket: BluetoothSocket? = null
        private var session: Closeable? = null
        private var closed = false
        @Volatile var realme: RealmeHeadset? = null
        /** Any other brand. */
        @Volatile var headset: Headset? = null
        /** The headset may be playing the find tone. */
        @Volatile var tone = false
        var pending = 0 // main thread only
        val received = Tl.Reader() // reader thread only

        /** False, and [s] is closed, if the connection was closed in the meantime. */
        @Synchronized fun hold(s: BluetoothSocket): Boolean {
            if (closed) runCatching { s.close() } else socket = s
            return !closed
        }

        @Synchronized fun hold(s: Closeable): Boolean {
            if (closed) s.close() else session = s
            return !closed
        }

        /** Drops what the current attempt opened, so that another one can follow. */
        @Synchronized fun release() {
            session?.close()
            runCatching { socket?.close() }
            session = null
            socket = null
            realme = null
            headset = null
        }

        @Synchronized fun close() {
            closed = true
            session?.close()
            runCatching { socket?.close() }
        }
    }

    // Every Bluetooth call runs here, so requests never overlap.
    private val io = Dispatchers.IO.limitedParallelism(1)
    // Outlives viewModelScope, which is already cancelled when onCleared() runs.
    private val closer = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var connection: Connection? = null // main thread only
    private var ringEnd: Job? = null
    /** For the brands of [Route.Shared]. Kept, because it remembers where a scan found the earphones. */
    private val transport by lazy { AndroidTransport(app) }

    private fun onMain(block: () -> Unit) {
        viewModelScope.launch(Dispatchers.Main) { block() }
    }

    /** Runs [block] on the main thread unless [c] has been replaced or dropped. */
    private fun onMain(c: Connection, block: () -> Unit) = onMain { if (c === connection) block() }

    /** Diagnostics stay in memory; logcat sees them in debug builds only. */
    private fun logLine(line: String, received: Tl.Reader) {
        for (safe in redact(line, received)) {
            if (BuildConfig.DEBUG) Log.i("Aerobuds", safe)
            onMain { log.add(safe); if (log.size > 300) log.removeAt(0) }
        }
    }

    fun reload() {
        bluetooth = Devices.bluetooth(getApplication())
        devices = Devices.bondedAudio(getApplication())
        val found = selected?.let { s -> devices.firstOrNull { it.address == s.address } }
        if (selected != null && found == null) disconnect()
        // What the open link was chosen from must not change under it.
        val open = selected?.takeIf { connection != null }
        selected = if (open != null) found?.copy(name = open.name, uuids = open.uuids) else found
    }

    /** Bluetooth, a pairing or a connection changed while the app is on screen. */
    fun onBluetoothChanged() {
        val before = selected
        reload()
        val now = selected ?: return
        // Android learned the services of a newly paired headset only after it was opened here.
        val learned = before?.support?.routes?.isEmpty() == true && now.support.routes.isNotEmpty()
        // Switched off and on again, or back in range.
        val returned = link == Link.FAILED && before?.connected == false && now.connected
        if (learned || returned) connect()
    }

    fun select(device: AudioDevice?) {
        disconnect()
        selected = device
        draft = null
        state = HeadsetState()
        snapshot = null
        message = null
        if (device != null) connect()
    }

    @SuppressLint("MissingPermission")
    fun connect() {
        val target = selected ?: return
        disconnect()
        val support = target.support
        if (support.routes.isEmpty()) return
        val c = Connection()
        connection = c
        PhoneFinder.appLink.value = target.address
        link = Link.CONNECTING
        state = HeadsetState()
        snapshot = null
        message = null
        // Queued behind the previous connection's shutdown, so two sockets are never open at once.
        viewModelScope.launch(io) {
            val device = runCatching { Devices.device(getApplication(), target.address) }.getOrNull()
            var failure: String? = null
            if (support.profile != null) PhoneFinder.awaitFree()
            if (device != null) for (route in support.routes) {
                val attempt = Attempt()
                try {
                    when (route) {
                        is Route.Realme -> openRealme(c, attempt, device, route)
                        is Route.Of -> openBrand(c, attempt, device, route, target.name)
                        is Route.Shared -> openShared(c, attempt, route, target.address)
                    }
                    attempt.ready = true
                    if (attempt.lost) throw IOException("Connection lost")
                    onMain(c) { if (!attempt.lost) { active = route; link = Link.CONNECTED } }
                    return@launch
                } catch (e: Exception) {
                    c.release()
                    val reason = e.message ?: "Could not connect"
                    // The first way is the one the user expects, so its reason is the one worth reading.
                    failure = failure ?: reason
                    logLine("connect: $reason", c.received)
                }
            }
            c.close()
            onMain(c) { drop(failure ?: "Bluetooth unavailable") }
        }
    }

    /** One way tried on a connection. */
    private class Attempt {
        @Volatile var ready = false
        @Volatile var lost = false
    }

    /** The link closed by itself. Before [Attempt.ready] the connecting code notices and may try the next way. */
    private fun lost(c: Connection, attempt: Attempt) {
        attempt.lost = true
        if (attempt.ready) onMain(c) { drop("Connection lost") }
    }

    @SuppressLint("MissingPermission")
    private fun open(c: Connection, device: BluetoothDevice, channel: Channel, busy: String): BluetoothSocket {
        val socket = device.socket(channel)
        if (!c.hold(socket)) throw IOException("Cancelled")
        val deadline = closer.launch { delay(CONNECT_DEADLINE_MS); runCatching { socket.close() } }
        try {
            socket.connect()
        } catch (e: IOException) {
            logLine("connect: ${e.message}", c.received)
            throw IOException(busy)
        } finally {
            deadline.cancel()
        }
        return socket
    }

    private fun openRealme(c: Connection, attempt: Attempt, device: BluetoothDevice, route: Route.Realme) {
        val socket = open(c, device, route.channel, CHANNEL_BUSY)
        lateinit var h: RealmeHeadset
        val s = TlSession(socket.inputStream, socket.outputStream, socket, { logLine(it, c.received) },
            onNotify = { h.onNotify(it) },
            onClosed = { lost(c, attempt) },
            onEvent = { cmd, data -> if (cmd == Tl.PHONE_REQUEST) PhoneFinder.onHeadsetRequest(data) else h.onEvent(cmd, data) })
        // Publishes can arrive out of order, so always take the newest state.
        h = RealmeHeadset(route.profile, { cmd, data -> s.request(cmd, data) }) { onMain(c) { state = h.state } }
        if (!c.hold(s)) throw IOException("Cancelled")
        c.realme = h
        s.start()
        if (!h.refresh()) throw IOException("The headset did not answer")
    }

    private fun openBrand(c: Connection, attempt: Attempt, device: BluetoothDevice, route: Route.Of, name: String) {
        val old = if (route.channel is Channel.L2cap && Build.VERSION.SDK_INT < 37) AIRPODS_OLD_ANDROID else ""
        val socket = open(c, device, route.channel, route.brand.busy + old)
        lateinit var h: Headset
        val wire = Wire(
            socket.inputStream, socket.outputStream, socket,
            log = { logLine(it, c.received) },
            // Always the newest state, because these can arrive out of order.
            changed = { onMain(c) { snapshot = h.snapshot } },
            silent = { c.tone = false; onMain(c) { finding = false } },
            lost = { lost(c, attempt) },
        )
        h = route.brand.open(wire, name)
        if (!c.hold(h)) throw IOException("Cancelled")
        c.headset = h
        h.start()
        onMain(c) { snapshot = h.snapshot }
    }

    private fun openShared(c: Connection, attempt: Attempt, route: Route.Shared, address: String) {
        lateinit var h: Headset
        h = SharedHeadset(
            route.device.copy(address = address), transport, platformInfo(),
            log = { logLine(it, c.received) },
            changed = { onMain(c) { snapshot = h.snapshot } },
            silent = { c.tone = false; onMain(c) { finding = false } },
            lost = { lost(c, attempt) },
        )
        if (!c.hold(h)) throw IOException("Cancelled")
        c.headset = h
        h.start()
        onMain(c) { snapshot = h.snapshot }
    }

    /** The link failed: forget it and clear everything that described it. */
    private fun drop(reason: String?) {
        connection?.close()
        connection = null
        PhoneFinder.appLink.value = null
        link = Link.FAILED
        message = reason
        busy = false
        savingDraft = false
        finding = false
        state = state.copy(fitTest = FitTest.Idle)
    }

    /** Frees the control channel so other apps, including realme Link, can use it. */
    fun disconnect() {
        val c = connection
        connection = null
        PhoneFinder.appLink.value = null
        link = Link.IDLE
        busy = false
        savingDraft = false
        finding = false
        state = state.copy(fitTest = FitTest.Idle)
        if (c != null) shutDown(c)
    }

    /** Stops a fit test or find tone, then closes. Never blocks the caller. */
    private fun shutDown(c: Connection) {
        // Nothing to silence and nothing queued that could start something: close now. This also
        // aborts a connect() that is still blocked.
        if (!c.tone && c.realme?.state?.fitTest != FitTest.Running && c.pending == 0) {
            c.close()
            return
        }
        // A headset that stops answering must not keep the socket open.
        val deadline = closer.launch { delay(CLOSE_DEADLINE_MS); c.close() }
        closer.launch(io) {
            try {
                c.realme?.let { h ->
                    if (h.state.fitTest == FitTest.Running) runCatching { h.fitTest(false) }
                    if (c.tone) runCatching { h.find(false) }
                }
                if (c.tone) runCatching { c.headset?.ring(left = false, right = false) }
            } finally {
                c.close()
                deadline.cancel()
            }
        }
    }

    fun run(action: RealmeHeadset.() -> String?) {
        perform(action) {}
    }

    private fun perform(action: RealmeHeadset.() -> String?, done: (String?) -> Unit) {
        val h = connection?.realme ?: return
        request(done) { h.action() }
    }

    private fun request(done: (String?) -> Unit, action: () -> String?) {
        val c = connection ?: return
        if (link != Link.CONNECTED) return
        c.pending++
        busy = true
        message = null
        viewModelScope.launch(io) {
            var error: String? = "The action failed"
            try {
                error = action()
            } catch (e: Exception) {
                logLine("action: ${e.javaClass.simpleName}: ${e.message}", c.received)
            } finally {
                onMain(c) {
                    busy = --c.pending > 0
                    message = error
                    done(error)
                }
            }
        }
    }

    /** Closes the draft once the headset holds it; a failed save keeps the edits. */
    fun saveDraft() {
        val eq = draft?.toEq() ?: return
        if (savingDraft || link != Link.CONNECTED) return
        savingDraft = true
        perform({ saveCustomEq(eq) }) { error ->
            savingDraft = false
            if (error == null) draft = null
        }
    }

    /** Changes a setting of any brand but realme; see [Headset.set]. */
    fun set(id: String, values: List<Int>) {
        val h = connection?.headset ?: return
        request({}) { h.set(id, values) }
    }

    fun refresh() {
        val h = connection?.headset ?: return run { if (refresh()) null else "The headset did not answer" }
        if (h.reconnectToRefresh) connect() else request({}) { h.refresh() }
    }

    /** Rings earbuds of any brand but realme; both false stops the sound. */
    fun ring(left: Boolean, right: Boolean) {
        val c = connection ?: return
        val h = c.headset ?: return
        if (link != Link.CONNECTED) return
        val on = left || right
        val before = finding
        finding = on
        ringEnd?.cancel()
        // Those that stop by themselves do not all say so.
        val seconds = h.ringSeconds
        if (on && seconds != null) ringEnd = viewModelScope.launch {
            delay(seconds * 1000L)
            if (c === connection) { c.tone = false; finding = false }
        }
        request({ error -> if (error != null) finding = before }) {
            if (on) c.tone = true
            h.ring(left, right).also { if (!on && it == null) c.tone = false }
        }
    }

    /** Switches the headset's side first; the phone's side follows only if the headset agreed. */
    fun setFindPhone(on: Boolean) {
        if (!on) PhoneFinder.change(getApplication(), false)
        perform({ setFindPhone(on) }) { error -> if (on && error == null) PhoneFinder.change(getApplication(), true) }
    }

    fun setFind(on: Boolean) {
        val c = connection ?: return
        if (link != Link.CONNECTED) return
        finding = on
        perform({
            // Set before sending: a lost reply does not mean the tone did not start.
            if (on) c.tone = true
            find(on).also { if (!on && it == null) c.tone = false }
        }) { error ->
            // A failed start shows "off"; a failed stop keeps the stop button.
            if (error != null) finding = !on
        }
    }

    override fun onCleared() {
        disconnect()
    }
}
