package app.aerobuds.audio

import android.content.Context
import android.content.Intent
import android.os.Build
import kotlin.math.pow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** [preset] is an index into [PhoneEq.PRESETS], or [PhoneEq.CUSTOM] for [custom]. */
data class EqSettings(val on: Boolean = false, val preset: Int = 1, val custom: List<Int> = PhoneEq.FLAT) {
    val gains: List<Int> get() = PhoneEq.PRESETS.getOrNull(preset)?.second ?: custom
}

/** [BYPASSED]: it runs, but the phone's spatial audio takes music around it. */
enum class EqStatus { OFF, WAITING, ACTIVE, BYPASSED, TAKEN, FAILED }

/** One step of the curve: [gain] dB up to [cutoff] Hz. */
data class EqStep(val cutoff: Float, val gain: Float)

/**
 * An equalizer that runs on the phone, so it works with any headphones. The settings are kept in this app's
 * private storage. Use from the main thread.
 */
object PhoneEq {
    const val MIN = -10
    const val MAX = 10
    val FREQUENCIES = listOf(31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000)
    val FLAT = List(FREQUENCIES.size) { 0 }
    val PRESETS = listOf(
        "Standard" to FLAT,
        "More bass" to listOf(6, 6, 4, 2, 0, 0, 0, 0, 0, 0),
        "More treble" to listOf(0, 0, 0, 0, 0, 1, 2, 4, 6, 6),
        "Clear voice" to listOf(-4, -3, -1, 0, 2, 4, 4, 2, 0, -1),
    )
    val CUSTOM = PRESETS.size

    /** The effect it is built on arrived in Android 9. */
    val supported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P

    private val mutable = MutableStateFlow(EqSettings())
    val settings: StateFlow<EqSettings> = mutable
    private val mutableStatus = MutableStateFlow(EqStatus.OFF)
    val status: StateFlow<EqStatus> = mutableStatus

    private var loaded = false

    fun load(context: Context) {
        if (loaded) return
        loaded = true
        val p = prefs(context)
        mutable.value = EqSettings(
            p.getBoolean("on", false),
            p.getInt("preset", 1).coerceIn(0, CUSTOM),
            parseGains(p.getString("custom", null)),
        )
    }

    fun change(context: Context, new: EqSettings) {
        load(context)
        val old = mutable.value
        mutable.value = new
        prefs(context).edit().putBoolean("on", new.on).putInt("preset", new.preset)
            .putString("custom", new.custom.joinToString(",")).apply()
        if (new.on != old.on) if (new.on) start(context) else context.stopService(Intent(context, EqService::class.java))
    }

    /** Starts it again if it was left on, for example after the phone restarted. Only while the app is on screen. */
    fun resume(context: Context) {
        load(context)
        if (settings.value.on) start(context)
    }

    private fun start(context: Context) {
        if (!supported) return
        // The app is on screen here, so a plain start is allowed; the service puts itself in the foreground.
        if (runCatching { context.startService(Intent(context, EqService::class.java)) }.isFailure) report(EqStatus.FAILED)
    }

    internal fun report(status: EqStatus) {
        mutableStatus.value = status
    }

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("phone_eq", Context.MODE_PRIVATE)

    internal fun parseGains(text: String?): List<Int> {
        val list = text?.split(",")?.mapNotNull { it.toIntOrNull()?.coerceIn(MIN, MAX) }
        return if (list?.size == FREQUENCIES.size) list else FLAT
    }

    /** Lowers everything by the largest boost, so a boosted band can't clip and nothing gets louder. */
    fun preamp(gains: List<Int>): Float = -(gains.maxOrNull() ?: 0).coerceAtLeast(0).toFloat()

    /** The curve the sliders show, as quarter-octave steps. */
    fun steps(gains: List<Int>): List<EqStep> {
        val curve = smoothCurve(gains.map { it.toFloat() }, STEPS)
        return curve.mapIndexed { i, gain ->
            // Halfway to the next point; the last step takes everything above it.
            EqStep(if (i == curve.lastIndex) 24_000f else 31.25f * 2f.pow((i + 0.5f) / STEPS), gain)
        }
    }

    private const val STEPS = 4
}
