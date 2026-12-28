package app.aerobuds.shared

import io.github.omegadestroyer.pairfree.protocol.Setting
import io.github.omegadestroyer.pairfree.rows.Rows

/**
 * What may be offered. The screen asks for no confirmation, so nothing here may lose something of the user's, end the
 * connection for good or need more than one tap. What is not named or known is left out.
 */
internal object Allowed {
    /** Buttons are allowed by name only. */
    private val ACTIONS = setOf(
        "jbl_auracast_scan", "jbl_auracast_stop", "sh_auracast_scan", "tech_bc_scan", "tech_bc_stop",
        "kz_next", "kz_previous", "kz_play_pause", "moondrop_sleep_next", "moondrop_sleep_previous", "moondrop_sleep_stop",
        "nc_optimizer", "shokz_ring_preview", "sk_voice_on", "sk_voice_off", "tech_play_prompt", "tozo_calibrate_head", "boat_recenter",
    )

    // Resets, pairing, tests and files; switching off the gesture for one of them is not worth the risk either.
    private val RISKY = Regex(
        "(^|_)(factory|reset|restart|reboot|pair|pairing|unpair|delete|erase|forget|upload|test|disconnect)(_|$)",
    )

    /** Modes that can be made or renamed but, without the confirmation deleting needs, not be deleted again. */
    private val ONE_WAY = setOf("bose_mode_new", "bose_mode_rename")

    /** They mute an earbud while it is being looked for, and the ring buttons have no place for them. */
    private const val WHILE_FINDING = "find_mute"

    fun offers(row: Setting): Boolean {
        val key = row.key
        return when (row) {
            is Setting.Information -> true
            is Setting.Action -> key in ACTIONS && !Rows.words.confirmsAction(key, row.active)
            is Setting.Toggle, is Setting.Choice, is Setting.Level ->
                !Rows.words.confirmsChoice(key) && key !in ONE_WAY && !key.startsWith(WHILE_FINDING) && (key.startsWith("by_prompt_") || !RISKY.containsMatchIn(key))
            is Setting.DeviceList, is Setting.Presets -> true
            is Setting.Text, is Setting.Pick -> false
        }
    }
}
