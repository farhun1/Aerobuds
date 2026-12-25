package app.aerobuds.audio

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.Spatializer
import android.media.audiofx.DynamicsProcessing
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.annotation.RequiresApi
import app.aerobuds.BuildConfig
import app.aerobuds.MainActivity
import app.aerobuds.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Keeps the phone equalizer alive while it is switched on. Without a foreground service Android would end it. */
class EqService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + worker)
    private val bluetoothOutput = MutableStateFlow(false)
    private val spatial = MutableStateFlow(false)
    private var spatialWatch: SpatialWatch? = null
    private lateinit var audio: AudioManager

    private val outputs = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = checkOutputs()
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = checkOutputs()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        PhoneEq.load(this)
        audio = getSystemService(AudioManager::class.java)
        checkOutputs()
        audio.registerAudioDeviceCallback(outputs, null)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S_V2) spatialWatch = runCatching { SpatialWatch(this, audio) { spatial.value = it } }.getOrNull()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) scope.launch { run() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_OFF) PhoneEq.change(this, PhoneEq.settings.value.copy(on = false))
        // Android may refuse the foreground when it restarts the service by itself; the app starts it again when opened.
        if (!PhoneEq.settings.value.on || !toForeground()) stopSelf()
        return START_STICKY
    }

    override fun onDestroy() {
        audio.unregisterAudioDeviceCallback(outputs)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S_V2) spatialWatch?.stop()
        scope.cancel()
        super.onDestroy()
    }

    private fun checkOutputs() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S_V2) spatialWatch?.check()
        bluetoothOutput.value = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { it.type in BLUETOOTH_TYPES }
    }

    @RequiresApi(Build.VERSION_CODES.P)
    private suspend fun run() {
        // Another equalizer app can take or give back control at any time, so look again when that happens.
        val control = MutableStateFlow(0)
        val effect = Effect { control.update { it + 1 } }
        try {
            combine(PhoneEq.settings, bluetoothOutput, spatial, control) { s, bluetooth, spatial, _ -> Triple(s, bluetooth, spatial) }.collect { (s, bluetooth, spatial) ->
                val status = when {
                    !s.on -> EqStatus.OFF
                    !bluetooth -> EqStatus.WAITING.also { effect.release() }
                    else -> effect.apply(s.gains).let { if (it == EqStatus.ACTIVE && spatial) EqStatus.BYPASSED else it }
                }
                PhoneEq.report(status)
            }
        } finally {
            effect.release()
            // Still switched on here means Android would not let the service run.
            PhoneEq.report(if (PhoneEq.settings.value.on) EqStatus.FAILED else EqStatus.OFF)
        }
    }

    private fun toForeground(): Boolean = runCatching {
        val n = notification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        else startForeground(1, n)
    }.onFailure { if (BuildConfig.DEBUG) Log.w("Aerobuds", "equalizer service", it) }.isSuccess

    private fun notification(): Notification {
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel("eq", "Equalizer", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val off = PendingIntent.getService(this, 1, Intent(this, EqService::class.java).setAction(ACTION_OFF), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, "eq")
            .setSmallIcon(R.drawable.ic_equalizer)
            .setContentTitle("Equalizer is on")
            .setContentText("Shapes the sound of your Bluetooth headphones.")
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Turn off", off).build())
            .build()
    }

    /**
     * Reports whether the phone sends ordinary stereo music through its spatial audio. That path has its own mixer,
     * which Android closes to equalizers from apps.
     */
    @RequiresApi(Build.VERSION_CODES.S_V2)
    private class SpatialWatch(context: Context, audio: AudioManager, private val report: (Boolean) -> Unit) : Spatializer.OnSpatializerStateChangedListener {
        private val spatializer = audio.spatializer

        init {
            spatializer.addOnSpatializerStateChangedListener(context.mainExecutor, this)
            check()
        }

        fun check() = report(runCatching { spatializer.isEnabled && spatializer.isAvailable && takesStereo() }.getOrDefault(false))

        private fun takesStereo(): Boolean {
            val music = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
            val stereo = AudioFormat.Builder().setSampleRate(48_000).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build()
            val can = spatializer.canBeSpatialized(music, stereo)
            if (BuildConfig.DEBUG) Log.i("Aerobuds", "spatial audio on, takes stereo: $can")
            return can
        }

        override fun onSpatializerEnabledChanged(s: Spatializer, enabled: Boolean) = check()
        override fun onSpatializerAvailableChanged(s: Spatializer, available: Boolean) = check()

        fun stop() = spatializer.removeOnSpatializerStateChangedListener(this)
    }

    /** The system effect on the phone's main output. Used by one coroutine only. */
    @RequiresApi(Build.VERSION_CODES.P)
    private class Effect(private val onControl: () -> Unit) {
        private var effect: DynamicsProcessing? = null

        fun apply(gains: List<Int>): EqStatus {
            // The audio server can restart and leave a dead effect behind, so a failure is retried once with a new one.
            repeat(2) {
                val result = runCatching { set(gains) }
                    .onFailure { if (BuildConfig.DEBUG) Log.w("Aerobuds", "equalizer", it) }.getOrNull()
                if (result != null) return result
                release()
            }
            return EqStatus.FAILED
        }

        /** Null when the effect did not take the change. */
        private fun set(gains: List<Int>): EqStatus? {
            val steps = PhoneEq.steps(gains)
            val fx = effect ?: create(steps.size).also { effect = it; it.setControlStatusListener { _, _ -> onControl() } }
            if (!fx.hasControl()) return EqStatus.TAKEN
            fx.setInputGainAllChannelsTo(PhoneEq.preamp(gains))
            val eq = DynamicsProcessing.Eq(true, true, steps.size)
            steps.forEachIndexed { i, s -> eq.setBand(i, DynamicsProcessing.EqBand(true, s.cutoff, s.gain)) }
            fx.setPreEqAllChannelsTo(eq)
            fx.enabled = true
            // Reported as working only if the effect itself says so.
            val middle = steps.size / 2
            val kept = fx.getPreEqBandByChannelIndex(0, middle).gain
            return if (fx.enabled && kotlin.math.abs(kept - steps[middle].gain) < 0.1f) EqStatus.ACTIVE else null
        }

        /** Session 0 is the phone's mixed output: every app that plays through it. */
        @SuppressLint("InlinedApi")
        private fun create(bands: Int) = DynamicsProcessing(
            0, 0,
            DynamicsProcessing.Config.Builder(
                DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION, 2, true, bands, false, 0, false, 0, false,
            ).setPreferredFrameDuration(FRAME_MS).build(),
        )

        fun release() {
            runCatching { effect?.release() }
            effect = null
        }
    }

    private companion object {
        // One worker for all instances, so an old service finishes with the effect before a new one starts.
        val worker = Dispatchers.Default.limitedParallelism(1)
        /** Longer frames shape deep bass better but delay the sound. The default of 10 gave only 4 dB of a 10 dB cut at 62 Hz, this gives 7. */
        const val FRAME_MS = 40f
        const val ACTION_OFF = "app.aerobuds.EQ_OFF"
        // A2DP, hearing aid, LE headset, LE speaker. The numbers, because the names are newer than Android 8.
        val BLUETOOTH_TYPES = setOf(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, 23, 26, 27)
    }
}
