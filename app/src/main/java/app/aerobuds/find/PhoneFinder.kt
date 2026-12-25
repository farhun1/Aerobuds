package app.aerobuds.find

import android.content.Context
import android.content.Intent
import app.aerobuds.realme.Tl
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** [NO_ANSWER]: the headset is connected but its control channel is taken or silent. */
enum class FinderStatus { OFF, WAITING, LISTENING, NO_ANSWER, UNSUPPORTED, FAILED }

/**
 * "Find my phone": a press on the headset makes the phone ring. The headset can only say so over its control link,
 * so [FinderService] holds that link whenever the app itself does not. Only the on/off choice is saved.
 */
object PhoneFinder {
    private val mutableOn = MutableStateFlow(false)
    val on: StateFlow<Boolean> = mutableOn
    private val mutableStatus = MutableStateFlow(FinderStatus.OFF)
    val status: StateFlow<FinderStatus> = mutableStatus
    private val mutableRinging = MutableStateFlow(false)
    val ringing: StateFlow<Boolean> = mutableRinging

    /** Address of the headset the app's own page is linked to. The service keeps off that one. */
    val appLink = MutableStateFlow<String?>(null)
    /** The service has, or is opening, a control link. */
    internal val holding = MutableStateFlow(false)

    private var loaded = false

    fun load(context: Context) {
        if (loaded) return
        loaded = true
        mutableOn.value = prefs(context).getBoolean("on", false)
    }

    /** Main thread, with the app on screen or from its notification. */
    fun change(context: Context, on: Boolean) {
        load(context)
        mutableOn.value = on
        prefs(context).edit().putBoolean("on", on).apply()
        if (on) start(context) else {
            stopRinging()
            context.stopService(Intent(context, FinderService::class.java))
        }
    }

    /** Starts it again if it was left on, for example after the phone restarted. Only while the app is on screen. */
    fun resume(context: Context) {
        load(context)
        if (on.value) start(context)
    }

    private fun start(context: Context) {
        if (runCatching { context.startService(Intent(context, FinderService::class.java)) }.isFailure) report(FinderStatus.FAILED)
    }

    internal fun report(status: FinderStatus) {
        mutableStatus.value = status
    }

    /** Rings only while switched on, because the ringing is done by the service. */
    fun startRinging() {
        if (on.value) mutableRinging.value = true
    }

    fun stopRinging() {
        mutableRinging.value = false
    }

    /** What a headset asks of the phone. Its other requests are not about finding it. */
    fun onHeadsetRequest(data: ByteArray) {
        when (Tl.ringRequest(data)) {
            true -> startRinging()
            false -> stopRinging()
            null -> Unit
        }
    }

    /** Lets the app take over the control link: waits until the service has let go of it. */
    suspend fun awaitFree() {
        if (!holding.value) return
        withTimeoutOrNull(3000) { holding.first { !it } }
        delay(400) // the headset needs a moment before it accepts a new link
    }

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("phone_finder", Context.MODE_PRIVATE)
}
