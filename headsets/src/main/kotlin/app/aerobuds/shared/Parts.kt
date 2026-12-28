package app.aerobuds.shared

import app.aerobuds.headset.Cell
import app.aerobuds.headset.Part
import app.aerobuds.headset.Ring
import app.aerobuds.headset.Shape
import io.github.omegadestroyer.pairfree.brands.BrandDriver
import io.github.omegadestroyer.pairfree.brands.SamsungDriver
import io.github.omegadestroyer.pairfree.brands.SennheiserDriver
import io.github.omegadestroyer.pairfree.protocol.Command
import io.github.omegadestroyer.pairfree.protocol.EarbudState
import io.github.omegadestroyer.pairfree.protocol.Form
import io.github.omegadestroyer.pairfree.protocol.Model
import io.github.omegadestroyer.pairfree.protocol.Setting
import io.github.omegadestroyer.pairfree.protocol.SettingChange
import io.github.omegadestroyer.pairfree.protocol.samsung.SamsungStatus

/** Batteries as this kind of headset has them: one, or one for each earbud, and the case. */
internal fun batteries(state: EarbudState, model: Model?, shape: Shape, charging: Set<Part>): List<Cell> {
    val whole = model?.wholeBattery == true || (model != null && model.form != Form.EARBUDS) || (shape != Shape.EARBUDS && !state.supports(Command.BATTERY_RIGHT))
    val parts = if (whole) mapOf(Part.SINGLE to Command.BATTERY_LEFT, Part.CASE to Command.BATTERY_CASE)
    else mapOf(Part.LEFT to Command.BATTERY_LEFT, Part.RIGHT to Command.BATTERY_RIGHT, Part.CASE to Command.BATTERY_CASE)
    return parts.mapNotNull { (part, command) ->
        val percent = state.battery(command)?.percent?.takeIf { it in 0..100 } ?: return@mapNotNull null
        // A headset that says it charges without naming a part means itself, not its case.
        Cell(part, percent, part in charging || (Part.SINGLE in charging && part != Part.CASE))
    }
}

/** What charges and where the earbuds are, from the brands that keep it outside the shared state. */
internal class Places(val charging: Set<Part> = emptySet(), val worn: String? = null) {
    companion object {
        fun of(driver: BrandDriver?): Places = when (driver) {
            is SamsungDriver -> driver.session?.status?.values?.let { samsung(it) }
            is SennheiserDriver -> driver.session?.charging?.let { states ->
                val parts = if (states.size == 1) listOf(Part.SINGLE) else listOf(Part.LEFT, Part.RIGHT, Part.CASE)
                Places(parts.zip(states).filter { it.second == 1 }.map { it.first }.toSet())
            }
            else -> null
        } ?: Places()

        private fun samsung(status: Map<String, Any>) = Places(
            mapOf(Part.LEFT to "is_left_charging", Part.RIGHT to "is_right_charging", Part.CASE to "is_case_charging").filterValues { status[it] == true }.keys,
            sides(place(status["placement_l"]), place(status["placement_r"])),
        )

        private fun place(value: Any?) = when (value) {
            SamsungStatus.PLACEMENT_WEARING -> "in ear"
            SamsungStatus.PLACEMENT_IDLE -> "out of the ear"
            SamsungStatus.PLACEMENT_CASE, SamsungStatus.CHARGING -> "in the case"
            else -> null
        }
    }
}

private fun sides(left: String?, right: String?): String? =
    if (left == right) left?.let { "Both $it" } else listOfNotNull(left?.let { "Left $it" }, right?.let { "Right $it" }).joinToString(", ")

private val CHARGING = Regex("[a-z]+_(case_)?charging(_left|_right|_case)?")

/** Shown on the batteries instead. */
internal val Setting.isCharging get() = this is Setting.Information && CHARGING.matches(key)

internal fun chargingRows(rows: List<Setting>): Set<Part> =
    rows.filter { it.isCharging && (it as Setting.Information).value in setOf("charging", "yes") }.map {
        if ("case" in it.key) Part.CASE else if (it.key.endsWith("_left")) Part.LEFT else if (it.key.endsWith("_right")) Part.RIGHT else Part.SINGLE
    }.toSet()

/** Shown under the batteries instead. */
internal val Setting.isWorn get() = this is Setting.Information && key.startsWith("sh_wear")

internal fun wornRows(rows: List<Setting>): String? =
    rows.filter { it.isWorn }.joinToString(" · ") { "${Words.title(it.key)}: ${Words.information(it.key, (it as Setting.Information).value)}" }.ifEmpty { null }

/**
 * Making the headset play a sound. Every brand has its own buttons for it, most of which stop it when pressed again;
 * the screen has one place for all of them, which asks first because the sound is loud.
 */
internal class Finder(actions: List<Setting.Action>, state: EarbudState) {
    private class Button(val ask: Ask, val on: Boolean)

    private val buttons = SIDES.mapValues { (side, name) ->
        name.firstNotNullOfOrNull { key -> actions.firstOrNull { it.key == key } }?.let { Button(Ask.Change(SettingChange.Press(it.key)), it.active) } ?: shared(state, side)
    }

    // The shared command says on or off instead of being pressed.
    private fun shared(state: EarbudState, side: Side): Button? {
        val command = if (side == Side.LEFT) Command.FIND_LEFT else if (side == Side.RIGHT) Command.FIND_RIGHT else return null
        val on = state.switch(command) ?: return null
        return Button(Ask.Shared(command, if (on) 0 else 1), on)
    }

    val ring = if (buttons[Side.LEFT] != null && buttons[Side.RIGHT] != null) Ring.EACH else if (buttons[Side.WHOLE] != null) Ring.ONE else Ring.NONE

    /** Whether the headset says it plays the sound now. */
    val ringing get() = buttons.values.any { it?.on == true }

    /** What to send so that only the chosen sides play the sound. */
    fun asks(left: Boolean, right: Boolean): List<Ask> {
        val stop = buttons[Side.STOP]
        if (!left && !right && stop != null) return listOf(stop.ask)
        val whole = buttons[Side.WHOLE]
        val wanted = when {
            ring == Ring.ONE || (left && right && whole != null) -> if (left || right) setOf(Side.WHOLE) else emptySet()
            else -> setOfNotNull(Side.LEFT.takeIf { left }, Side.RIGHT.takeIf { right })
        }
        // Stopped before others start, because starting a side can stop another one.
        return (buttons - Side.STOP).entries.filter { (side, b) -> b != null && b.on != (side in wanted) }.sortedByDescending { it.value!!.on }.map { it.value!!.ask }
    }

    private enum class Side { LEFT, RIGHT, WHOLE, STOP }

    companion object {
        private fun each(side: String) =
            listOf("fairbuds_find_", "goboult_find_", "hoco_find_", "hw_ring_", "moondrop_find_", "motorola_find_", "sh_find_", "shokz_find_").map { it + side }

        private val SIDES = mapOf(
            Side.LEFT to each("left"), Side.RIGHT to each("right"), Side.STOP to listOf("moondrop_find_stop"),
            Side.WHOLE to each("both") + listOf("find", "dell_find_sound", "fairbuds_find", "goboult_find", "hoco_find", "kz_find", "lenovo_aurora_find", "tech_find"),
        )
    }
}
