package app.aerobuds.find

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothSocket
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.content.ContextCompat
import app.aerobuds.BuildConfig
import app.aerobuds.MainActivity
import app.aerobuds.R
import app.aerobuds.bt.AudioDevice
import app.aerobuds.bt.Devices
import app.aerobuds.bt.socket
import app.aerobuds.headset.Route
import app.aerobuds.realme.Tl
import app.aerobuds.realme.TlSession
import app.aerobuds.realme.redact
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Listens to the connected headset in the background and rings the phone when the headset asks for it. */
class FinderService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val changes = MutableStateFlow(0)
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) = changes.update { it + 1 }
    }
    private lateinit var ringer: PhoneRinger

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        PhoneFinder.load(this)
        ringer = PhoneRinger(this)
        // Exported because the Bluetooth process, not the system one, sends some of these. All are protected.
        ContextCompat.registerReceiver(
            this, receiver, IntentFilter().apply { Devices.CHANGES.forEach(::addAction) }, ContextCompat.RECEIVER_EXPORTED,
        )
        scope.launch {
            combine(changes, PhoneFinder.appLink) { _, taken -> target()?.takeIf { it.address != taken } }
                .distinctUntilChanged { a, b -> a?.address == b?.address }
                .collectLatest { if (it == null) PhoneFinder.report(FinderStatus.WAITING) else watch(it) }
        }
        scope.launch { PhoneFinder.ringing.collectLatest { if (it) ring() } }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_OFF -> PhoneFinder.change(this, false)
            ACTION_STOP_RINGING -> PhoneFinder.stopRinging()
        }
        if (!PhoneFinder.on.value || !toForeground()) stopSelf()
        return START_STICKY
    }

    override fun onDestroy() {
        unregisterReceiver(receiver)
        scope.cancel()
        ringer.stop()
        manager().cancel(RINGING_ID)
        PhoneFinder.stopRinging()
        // Still switched on here means Android would not let the service run.
        PhoneFinder.report(if (PhoneFinder.on.value) FinderStatus.FAILED else FinderStatus.OFF)
        super.onDestroy()
    }

    /** The connected headset that speaks the realme protocol. Null too when Bluetooth or its permission is off. */
    private fun target(): AudioDevice? =
        runCatching { Devices.bondedAudio(this).firstOrNull { it.connected && it.support.profile != null } }.getOrNull()

    /** Keeps a link to [device] until cancelled. */
    private suspend fun watch(device: AudioDevice) {
        var failures = 0
        while (true) {
            val supported = listen(device) { failures = 0 }
            if (supported == false) {
                PhoneFinder.report(FinderStatus.UNSUPPORTED)
                awaitCancellation()
            }
            PhoneFinder.report(FinderStatus.NO_ANSWER)
            // Another app may hold the channel for hours, so the pauses grow.
            delay(RETRY_MS[failures.coerceAtMost(RETRY_MS.lastIndex)])
            failures++
        }
    }

    /** One link, from opening to its end. False if the headset has no such feature or it is switched off there. */
    @SuppressLint("MissingPermission")
    private suspend fun listen(device: AudioDevice, onListening: () -> Unit): Boolean? = coroutineScope {
        val profile = device.support.profile ?: return@coroutineScope false
        PhoneFinder.holding.value = true
        var socket: BluetoothSocket? = null
        // Closing the socket is the only way to end a blocking call on it, so cancellation does exactly that.
        val closer = launch(start = CoroutineStart.UNDISPATCHED) {
            try { awaitCancellation() } finally { runCatching { socket?.close() } }
        }
        try {
            val s = Devices.device(this@FinderService, device.address)
                ?.socket(Route.Realme(profile).channel)
                ?: return@coroutineScope null
            socket = s
            val deadline = launch { delay(CONNECT_MS); runCatching { s.close() } }
            withContext(Dispatchers.IO) { s.connect() }
            deadline.cancel()
            val closed = CompletableDeferred<Unit>()
            val received = Tl.Reader()
            val log: (String) -> Unit = { line -> if (BuildConfig.DEBUG) redact(line, received).forEach { Log.i(TAG, "finder $it") } }
            val session = TlSession(s.inputStream, s.outputStream, s, log, onNotify = {}, onClosed = { closed.complete(Unit) },
                onEvent = { cmd, data -> if (cmd == Tl.PHONE_REQUEST) PhoneFinder.onHeadsetRequest(data) })
            session.start()
            val switchedOn = withContext(Dispatchers.IO) {
                val send = { cmd: Int, data: ByteArray -> session.request(cmd, data) }
                val caps = Tl.greet(send) ?: return@withContext null
                val on = session.request(Tl.SWITCHES, byteArrayOf(1, Tl.FIND_PHONE_SWITCH.toByte()))?.let { Tl.switches(it)?.get(Tl.FIND_PHONE_SWITCH) ?: false }
                if (on == true) Tl.subscribe(caps, listOf(Tl.BATTERY_EVENT), send)
                on
            }
            if (switchedOn == true) {
                PhoneFinder.report(FinderStatus.LISTENING)
                if (BuildConfig.DEBUG) Log.i(TAG, "finder: listening")
                onListening()
                closed.await()
            }
            if (switchedOn == false) false else null
        } catch (e: java.io.IOException) {
            if (BuildConfig.DEBUG) Log.i(TAG, "finder: ${e.javaClass.simpleName}")
            null
        } catch (e: SecurityException) {
            null
        } finally {
            runCatching { socket?.close() }
            closer.cancel()
            coroutineContext.cancelChildren()
            PhoneFinder.holding.value = false
        }
    }

    private suspend fun ring() {
        try {
            ringer.start()
            manager().notify(RINGING_ID, ringingNotification())
            delay(RING_MS)
        } finally {
            ringer.stop()
            manager().cancel(RINGING_ID)
        }
        PhoneFinder.stopRinging()
    }

    private fun toForeground(): Boolean = runCatching {
        val n = notification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) startForeground(LISTENING_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        else startForeground(LISTENING_ID, n)
    }.onFailure { if (BuildConfig.DEBUG) Log.w(TAG, "finder service", it) }.isSuccess

    private fun manager() = getSystemService(NotificationManager::class.java)

    private fun open() = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)

    private fun action(name: String, code: Int, label: String): Notification.Action {
        val intent = PendingIntent.getService(this, code, Intent(this, FinderService::class.java).setAction(name), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Action.Builder(null, label, intent).build()
    }

    private fun notification(): Notification {
        manager().createNotificationChannel(NotificationChannel("finder", "Find my phone", NotificationManager.IMPORTANCE_LOW))
        return Notification.Builder(this, "finder")
            .setSmallIcon(R.drawable.ic_find_phone)
            .setContentTitle("Find my phone is on")
            .setContentText("Your headset can make this phone ring.")
            .setContentIntent(open())
            .setOngoing(true)
            .addAction(action(ACTION_OFF, 2, "Turn off"))
            .build()
    }

    private fun ringingNotification(): Notification {
        // The ringing itself is the sound, so the notification has none.
        manager().createNotificationChannel(
            NotificationChannel("finder_ringing", "Phone is ringing", NotificationManager.IMPORTANCE_HIGH).apply { setSound(null, null) },
        )
        return Notification.Builder(this, "finder_ringing")
            .setSmallIcon(R.drawable.ic_find_phone)
            .setContentTitle("Your headset is looking for this phone")
            .setCategory(Notification.CATEGORY_ALARM)
            .setContentIntent(open())
            .setOngoing(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .addAction(action(ACTION_STOP_RINGING, 3, "Stop ringing"))
            .build()
    }

    private companion object {
        const val TAG = "Aerobuds"
        const val ACTION_OFF = "app.aerobuds.FINDER_OFF"
        const val ACTION_STOP_RINGING = "app.aerobuds.STOP_RINGING"
        const val LISTENING_ID = 2
        const val RINGING_ID = 3
        const val CONNECT_MS = 10_000L
        const val RING_MS = 60_000L
        val RETRY_MS = longArrayOf(3_000, 10_000, 30_000, 60_000)
    }
}
