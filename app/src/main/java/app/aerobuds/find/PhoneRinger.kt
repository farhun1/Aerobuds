package app.aerobuds.find

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Build

/** Rings loudly from the phone's own speaker, even when the phone is on silent. Main thread only. */
class PhoneRinger(private val context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private var player: MediaPlayer? = null
    private var tone: ToneGenerator? = null
    private var oldVolume: Int? = null

    fun start() {
        if (player != null || tone != null) return
        runCatching {
            val old = audio.getStreamVolume(AudioManager.STREAM_ALARM)
            audio.setStreamVolume(AudioManager.STREAM_ALARM, audio.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0)
            oldVolume = old
        }
        player = listOf(RingtoneManager.TYPE_ALARM, RingtoneManager.TYPE_RINGTONE).firstNotNullOfOrNull { type ->
            RingtoneManager.getDefaultUri(type)?.let(::play)
        }
        // A sound the user picked can be missing or unreadable; a plain tone always works.
        if (player == null) tone = runCatching {
            ToneGenerator(AudioManager.STREAM_ALARM, ToneGenerator.MAX_VOLUME).apply { startTone(ToneGenerator.TONE_SUP_RINGTONE) }
        }.getOrNull()
    }

    private fun play(sound: Uri): MediaPlayer? {
        val p = MediaPlayer()
        return try {
            p.setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build(),
            )
            p.setDataSource(context, sound)
            p.isLooping = true
            // Not in the headset: it may be in someone's ears.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                .firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }?.let { p.preferredDevice = it }
            p.prepare()
            p.start()
            p
        } catch (_: Exception) {
            p.release()
            null
        }
    }

    fun stop() {
        player?.release()
        player = null
        tone?.release()
        tone = null
        val old = oldVolume ?: return
        oldVolume = null
        runCatching {
            // Left alone if someone turned it down while it rang.
            if (audio.getStreamVolume(AudioManager.STREAM_ALARM) == audio.getStreamMaxVolume(AudioManager.STREAM_ALARM))
                audio.setStreamVolume(AudioManager.STREAM_ALARM, old, 0)
        }
    }
}
