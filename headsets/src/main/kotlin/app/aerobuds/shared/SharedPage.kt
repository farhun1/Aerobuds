package app.aerobuds.shared

import app.aerobuds.headset.*
import app.aerobuds.headset.Choice.Style
import app.aerobuds.headset.Setting
import io.github.omegadestroyer.pairfree.protocol.Command
import io.github.omegadestroyer.pairfree.protocol.CustomKeys
import io.github.omegadestroyer.pairfree.protocol.EarbudState
import io.github.omegadestroyer.pairfree.protocol.Form
import io.github.omegadestroyer.pairfree.protocol.Model
import io.github.omegadestroyer.pairfree.protocol.SettingChange
import io.github.omegadestroyer.pairfree.protocol.SettingGroup
import io.github.omegadestroyer.pairfree.protocol.SettingTab
import io.github.omegadestroyer.pairfree.protocol.SoundpeatsSettings
import io.github.omegadestroyer.pairfree.protocol.blockedByLdac
import io.github.omegadestroyer.pairfree.protocol.offers
import io.github.omegadestroyer.pairfree.protocol.Setting as Row

/** Something the headset can be told. Only a [Drawn] page makes these, so what it does not offer cannot be sent. */
internal sealed interface Ask {
    /** One of the settings that PairFree's brands share. */
    class Shared(val command: Command, vararg val payload: Int) : Ask

    /** One of the brand's own rows. */
    class Change(val change: SettingChange) : Ask

    /** An equalizer preset or curve. */
    class Tune(val tuning: Tuning) : Ask
}

/** What the screen shows, and what each of its settings sends for the values it allows; null for any other value. */
internal class Drawn(
    val snapshot: Snapshot, private val asks: Map<String, (List<Int>) -> Ask?>, val finder: Finder,
    /** What the equalizer shows comes from the headset. */
    val reportsEqualizer: Boolean = false,
) {
    fun ask(id: String, values: List<Int>): Ask? = asks[id]?.invoke(values)
    fun setting(id: String): Setting? = snapshot.sections.flatMap { it.controls }.firstNotNullOfOrNull { c -> (c as? Setting)?.takeIf { it.id == id } }
    fun with(snapshot: Snapshot) = Drawn(snapshot, asks, finder, reportsEqualizer)

    /** Whether every setting of [other] is here too. */
    fun covers(other: Drawn) = asks.keys.containsAll(other.asks.keys)
}

/**
 * The number each option has for the screen. A number is never given to a second option of the same setting, so a tap on
 * a page that was drawn before the options changed still means what the user read, or nothing.
 */
internal class Numbers {
    private val known = HashMap<String, MutableList<String>>()

    fun of(id: String, option: String): Int {
        val options = known.getOrPut(id) { mutableListOf() }
        if (option !in options) options += option
        return options.indexOf(option)
    }
}

/** Turns what one of the shared brands reported into the page the app draws. */
internal class SharedPage(private val name: String, private val shape: Shape, private val numbers: Numbers) {
    private val asks = LinkedHashMap<String, (List<Int>) -> Ask?>()
    private val sections = mutableListOf<Section>()

    fun draw(state: EarbudState, model: Model?, groups: List<SettingGroup>, equalizer: Equalizer?, places: Places): Drawn {
        val rows = groups.flatMap { it.settings }
        noise(state)
        equalizer?.let { sound(it) }
        controls(state, model)
        connection(state, model)
        for (g in groups) group(g)
        about(state)
        val finder = Finder(rows.filterIsInstance<Row.Action>(), state)
        return Drawn(
            Snapshot(
                batteries(state, model, shape, places.charging + chargingRows(rows)),
                if (state.pairing == 0) "The earphones take no commands until they have finished pairing." else places.worn ?: wornRows(rows),
                sections, finder.ring, ownEqualizer = equalizer != null,
            ),
            asks, finder, reportsEqualizer = equalizer?.reports == true,
        )
    }

    /** Offers [setting], unless a setting with its id is on the page already. [ask] gets values of the right number and kind. */
    private fun <T : Setting> offer(setting: T, ask: (List<Int>) -> Ask?): T? {
        if (setting.id in asks) return null
        asks[setting.id] = { values -> if (values.size == setting.width && values.all { setting.takes(it) }) ask(values) else null }
        return setting
    }

    private val Setting.width get() = if (this is Bands) gains.size else if (this is Hosts) 2 else 1

    private fun Setting.takes(value: Int) = when (this) {
        is Toggle -> value in 0..1
        is Choice -> options.any { it.value == value }
        is Level -> value in range
        is Bands -> value in min..max
        is Action -> value == 1
        is Hosts -> true
        is Steps -> false
    }

    private fun add(page: Page, title: String?, controls: List<Control?>) {
        val shown = controls.filterNotNull()
        if (shown.isNotEmpty()) sections += Section(page, title, shown)
    }

    // What the brands have in common

    private fun switch(state: EarbudState, model: Model?, command: Command, title: String): Control? {
        if (!state.offers(command, model) || command in model?.hidden.orEmpty()) return null
        val on = state.switch(command) ?: return null
        if (command in state.blocked || state.blockedByLdac(command, model)) return Note("$title: turn LDAC off to use this.", dim = true)
        return offer(Toggle("set $command", title, on)) { Ask.Shared(command, it[0]) }
    }

    private fun choice(state: EarbudState, model: Model?, command: Command, options: List<Option>): Control? {
        if (!state.offers(command, model) || command in model?.hidden.orEmpty()) return null
        return offer(Choice("set $command", "", options, state.number(command))) { Ask.Shared(command, it[0]) }
    }

    private fun noise(state: EarbudState) {
        if (!state.supports(Command.ANC_MODE)) return
        val mode = state.number(Command.ANC_MODE)
        val modes = NOISE.filter { state.noiseModeValues?.contains(it.value) != false }
        val cancelling = mode == CANCELLING
        val command = if (cancelling) Command.ANC_LEVEL else Command.TRANSPARENCY_LEVEL
        val levels = if (cancelling || mode == TRANSPARENCY) state.levels(command) else emptyList()
        add(
            Page.NOISE, "Noise control",
            listOf(
                Picture(if (mode == null) Look.UNKNOWN else if (mode == OFF) Look.OFF else if (mode == TRANSPARENCY) Look.TRANSPARENCY else Look.CANCELLING),
                if (modes.isEmpty()) null else offer(Choice(NOISE_ID, "", modes, mode, Style.BAR)) { Ask.Shared(Command.ANC_MODE, it[0]) },
                if (levels.isEmpty()) null else offer(
                    Choice("set $command", if (cancelling) "Scene" else "Level", levels.map { Option(it.code, levelName(command, it.code)) }, levels.firstOrNull { it.active }?.code),
                ) { Ask.Shared(command, it[0]) },
            ),
        )
    }

    private fun levelName(command: Command, code: Int) = when (val label = command.labels[code]) {
        "normal", "adaptive" -> "Adaptive"
        "anti_wind" -> "Wind"
        "voice_enhance" -> "Voice"
        null -> "Level $code"
        else -> label.replace('_', ' ').replaceFirstChar { it.uppercase() }
    }

    private fun sound(e: Equalizer) = add(
        Page.SOUND, "Equalizer",
        listOf(if (e.presets.isEmpty()) null else offer(Choice("equalizer", "", e.presets.map { Option(numbers.of("equalizer", it), e.label(it)) }, e.preset?.let { numbers.of("equalizer", it) })) { v ->
            e.presets.firstOrNull { numbers.of("equalizer", it) == v[0] }?.let { e.pick(it) }?.let { Ask.Tune(it) }
        }) + bands(e) + listOfNotNull(e.note?.let { Note(it, dim = true) }),
    )

    private fun bands(e: Equalizer): List<Control?> {
        val shown = e.shown ?: return emptyList()
        // Bands without a frequency have names, which only a slider of its own can show.
        if (e.names == null) return listOf(offer(Bands("equalizer bands", e.frequencies, shown, e.min, e.max)) { v -> e.curve(v)?.let { Ask.Tune(it) } })
        return e.names.mapIndexed { i, name ->
            offer(Level("equalizer band $i", name, shown[i], e.min..e.max, unit = " dB")) { v ->
                e.curve(shown.toMutableList().also { it[i] = v[0] })?.let { Ask.Tune(it) }
            }
        }
    }

    private fun controls(state: EarbudState, model: Model?) {
        // Some earbuds are asked whether touch is on, the others whether it is off.
        val touchOn = if (model?.touchInverted == true) 1 else 0
        add(
            Page.CONTROLS, null,
            listOf(
                switch(state, model, Command.GAME_MODE, "Game mode"),
                switch(state, model, Command.IN_EAR_DETECTION, "Wear detection"),
                state.switch(Command.TOUCH_DISABLED)?.let { off ->
                    offer(Toggle("set ${Command.TOUCH_DISABLED}", "Touch controls", off == (touchOn == 1))) { Ask.Shared(Command.TOUCH_DISABLED, if (it[0] == 1) touchOn else 1 - touchOn) }
                },
            ),
        )
        for ((gesture, title) in GESTURES) add(
            Page.CONTROLS, title,
            listOf("left" to "Left", "right" to "Right").map { (side, label) ->
                val number = CustomKeys.GESTURES.entries.firstOrNull { it.value == "${gesture}_$side" }?.key
                val key = state.keys.firstOrNull { it.gesture == number } ?: return@map null
                val actions = SoundpeatsSettings.touchActions(state, key.action).map { Option(it, TOUCHES[CustomKeys.ACTIONS[it]] ?: "Action $it") }
                offer(Choice("touch ${gesture}_$side", label, actions, key.action)) { Ask.Shared(Command.CUSTOM_KEYS, key.gesture, it[0]) }
            },
        )
    }

    private fun connection(state: EarbudState, model: Model?) {
        add(
            Page.DEVICE, "Connection",
            listOf(
                switch(state, model, Command.MULTIPOINT, "Two devices at once"),
                switch(state, model, Command.LDAC, "LDAC"),
                if (state.switch(Command.LDAC) == true) Note("The phone picks the codec, so LDAC may also have to be switched on in its Bluetooth settings.", dim = true) else null,
            ),
        )
        add(Page.DEVICE, "Prompt language", listOf(choice(state, model, Command.VOICE_LANGUAGE, Command.VOICE_LANGUAGE.labels.map { (code, name) -> Option(code, LANGUAGES[name] ?: name) })))
        if (state.offers(Command.PROMPT_VOLUME, model)) state.number(Command.PROMPT_VOLUME)?.let { volume ->
            add(Page.DEVICE, "Volume of the prompts", listOf(offer(Level("set ${Command.PROMPT_VOLUME}", "Volume", volume.coerceIn(0, 100), 0..100)) { Ask.Shared(Command.PROMPT_VOLUME, it[0]) }))
        }
        add(
            Page.DEVICE, "Switch off after",
            listOf(choice(state, model, Command.AUTO_SHUTDOWN, Command.AUTO_SHUTDOWN.labels.keys.sorted().map { Option(it, if (it == 0) "Never" else "$it min") })),
        )
    }

    private fun about(state: EarbudState) =
        add(Page.DEVICE, "About this headset", listOf(Note(state.modelName ?: name), state.firmware?.let { Note("Firmware ${it.version}") }))

    // The brand's own rows

    private fun group(g: SettingGroup) {
        val controls = g.settings.filter { Allowed.offers(it) && !it.isCharging && !it.isWorn }.flatMap { row(it) }
        if (controls.isEmpty()) return
        val page = ELSEWHERE[g.key] ?: when (g.tab) {
            SettingTab.HOME -> Page.NOISE
            SettingTab.SOUND -> Page.SOUND
            SettingTab.CONTROLS -> Page.CONTROLS
            SettingTab.DEVICE -> Page.DEVICE
        }
        // A brand without the shared noise modes has them as a row.
        val picture = if (page == Page.NOISE && NOISE_ID !in asks) g.settings.firstNotNullOfOrNull { look(it) } else null
        add(page, Words.group(g.key), listOf(picture) + controls + Words.groupNote(g.key)?.let { Note(it, dim = true) })
    }

    private fun look(row: Row): Picture? {
        if (row !is Row.Choice || row.options.none { it.startsWith("transparen") || it.startsWith("ambient") }) return null
        val value = row.value ?: return Picture(Look.UNKNOWN)
        return Picture(if (value == "off" || value == "normal") Look.OFF else if (value.startsWith("transparen") || value.startsWith("ambient")) Look.TRANSPARENCY else Look.CANCELLING)
    }

    private fun row(row: Row): List<Control> {
        val id = "row ${row.key}"
        val title = Words.title(row.key)
        fun option(option: String) = Option(numbers.of(id, option), Words.option(row.key, option))
        val control = when (row) {
            is Row.Information -> Note("$title: ${Words.information(row.key, row.value)}")
            is Row.Toggle -> when {
                !row.enabled || row.blocked -> Note("$title: ${if (row.on) "on" else "off"}. " + (Words.blocked(row.key) ?: "It cannot be changed while another setting rules it out."), dim = true)
                else -> offer(Toggle(id, title, row.on)) { Ask.Change(SettingChange.Toggle(row.key, it[0] == 1)) }
            }
            is Row.Choice -> if (row.options.isEmpty()) null else {
                val options = row.options.distinct().map(::option)
                offer(Choice(id, title, options, row.value?.let { numbers.of(id, it) })) { v -> row.options.firstOrNull { numbers.of(id, it) == v[0] }?.let { Ask.Change(SettingChange.Choice(row.key, it)) } }
            }
            is Row.Level -> when {
                row.max <= row.min -> null
                !row.enabled -> Note("$title: ${Words.level(row.key, row.value, row.max) ?: row.value}", dim = true)
                else -> offer(Level(id, title, row.value.coerceIn(row.min, row.max), row.min..row.max)) { Ask.Change(SettingChange.Level(row.key, it[0])) }
            }
            is Row.Action -> offer(Action(id, Words.action(row.key, row.active))) { Ask.Change(SettingChange.Press(row.key)) }
            // Making and deleting them needs names and a confirmation, which the screen does not have.
            is Row.Presets -> if (row.slots.isEmpty()) null else offer(Choice(id, title, row.slots.map { Option(numbers.of(id, it.id), it.name) }, row.activeId?.let { numbers.of(id, it) })) { v ->
                row.slots.firstOrNull { numbers.of(id, it.id) == v[0] }?.let { Ask.Change(SettingChange.Preset(row.key, it.id, SettingChange.PresetAction.SELECT)) }
            }
            is Row.DeviceList -> offer(
                Hosts(id, row.entries.map { Hosts.Host(numbers.of(id, it.id), it.name, it.connected, if (it.id == row.thisDeviceId) emptyList() else listOf(HostAction.FORGET)) }),
            ) { v ->
                row.entries.firstOrNull { it.id != row.thisDeviceId && numbers.of(id, it.id) == v[0] && v[1] == HostAction.FORGET.wire }?.let { Ask.Change(SettingChange.Remove(row.key, it.id)) }
            }
            is Row.Text, is Row.Pick -> null
        } ?: return emptyList()
        val value = when {
            control is Level && row is Row.Level -> Words.level(row.key, row.value, row.max)?.let { "Now: $it" }
            // A mode that was set in the maker's app, or that cannot be picked now.
            row is Row.Choice && row.value != null && row.value !in row.options -> "Now: ${Words.option(row.key, row.value!!)}"
            else -> null
        }
        return listOfNotNull(control, value?.let { Note(it, dim = true) }, Words.note(row.key)?.takeIf { control is Setting }?.let { Note(it, dim = true) })
    }

    companion object {
        const val NOISE_ID = "noise"
        private const val OFF = 0
        private const val CANCELLING = 1
        private const val TRANSPARENCY = 2
        private val NOISE = options(OFF to "Off", CANCELLING to "Noise cancelling", TRANSPARENCY to "Transparency")

        /** Groups that PairFree has on its first page but that have nothing to do with noise. */
        private val ELSEWHERE = mapOf("connection" to Page.DEVICE, "sound" to Page.SOUND)

        private val GESTURES = listOf("tap" to "Tap", "double" to "Double tap", "triple" to "Triple tap", "hold" to "Press and hold")
        private val TOUCHES = mapOf(
            "none" to "Nothing", "volume_up" to "Volume up", "volume_down" to "Volume down", "play_pause" to "Play or pause", "game_mode" to "Game mode",
            "previous" to "Previous track", "next" to "Next track", "anc_cycle" to "Noise control", "voice_assistant" to "Voice assistant",
        )
        private val LANGUAGES = mapOf("en" to "English", "zh" to "中文", "de" to "Deutsch", "ja" to "日本語", "fr" to "Français", "es" to "Español", "it" to "Italiano")
    }
}
