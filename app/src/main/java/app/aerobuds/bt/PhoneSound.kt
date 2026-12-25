package app.aerobuds.bt

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.Spatializer
import android.media.audiofx.AudioEffect
import android.os.Build
import android.provider.Settings

/** The phone's own spatial audio. [NOT_HERE]: the phone has it, but not for the current output or its settings. */
enum class PhoneSpatial { UNKNOWN, NONE, OFF, NOT_HERE, ON }

/**
 * Sound features that live in the phone, not in the headset. The app only reports them and opens
 * the phone's own page.
 */
data class PhoneSound(
    val dolby: Boolean,
    val dolbyPage: Intent?,
    val orealityPage: Intent?,
    val spatial: PhoneSpatial,
    val soundPage: Intent?,
) {
    companion object {
        // realme, OPPO and OnePlus; the same actions realme Link uses.
        private const val OPLUS_DOLBY = "oplus.intent.action.settings.DOLBY_MAIN"
        private const val OPLUS_OREALITY = "oplus.intent.action.settings.OREALTY_MAIN" // spelled like this by the vendor
        /** Xiaomi's sound effects page, which holds its Dolby Atmos settings. */
        private const val XIAOMI_SOUND = "miui.intent.action.HEADSET_SETTINGS"

        /** Every action here is also declared under `<queries>` in the manifest. */
        fun read(context: Context): PhoneSound {
            fun page(action: String) = Intent(action).takeIf { it.resolveActivity(context.packageManager) != null }
            val dolbyMain = page(OPLUS_DOLBY)
            val hasDolby = dolbyMain != null || hasDolbyEffect()
            // Before Android 16 those phones put Dolby behind Android's general effects action. On
            // other brands that action can lead to an unrelated equalizer, so it is not used there.
            val oplus = Build.MANUFACTURER.lowercase() in setOf("realme", "oppo", "oneplus")
            val olderPage = if (hasDolby && oplus && Build.VERSION.SDK_INT < 36) page(AudioEffect.ACTION_DISPLAY_AUDIO_EFFECT_CONTROL_PANEL) else null
            return PhoneSound(
                dolby = hasDolby,
                dolbyPage = dolbyMain ?: olderPage ?: page(XIAOMI_SOUND),
                orealityPage = page(OPLUS_OREALITY),
                spatial = spatial(context),
                soundPage = page(Settings.ACTION_SOUND_SETTINGS),
            )
        }

        private fun hasDolbyEffect() = runCatching {
            AudioEffect.queryEffects().orEmpty().any { it.implementor.orEmpty().contains("dolby", ignoreCase = true) }
        }.getOrDefault(false)

        private fun spatial(context: Context): PhoneSpatial {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S_V2) return PhoneSpatial.UNKNOWN
            return runCatching {
                val s = context.getSystemService(AudioManager::class.java).spatializer
                when {
                    s.immersiveAudioLevel == Spatializer.SPATIALIZER_IMMERSIVE_LEVEL_NONE -> PhoneSpatial.NONE
                    !s.isEnabled -> PhoneSpatial.OFF
                    !s.isAvailable -> PhoneSpatial.NOT_HERE
                    else -> PhoneSpatial.ON
                }
            }.getOrDefault(PhoneSpatial.UNKNOWN)
        }
    }
}
