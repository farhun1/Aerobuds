package app.aerobuds.realme

import app.aerobuds.headset.HostAction
import app.aerobuds.realme.Feature.Unavailable
import app.aerobuds.realme.Feature.Unknown
import app.aerobuds.realme.Feature.Unsupported
import app.aerobuds.realme.Feature.Value

data class HeadsetState(
    val firmware: Feature<String> = Unknown,
    val battery: Feature<List<Tl.Battery>> = Unknown,
    val anc: Feature<AncMode> = Unknown,
    val switches: Map<Switch, Feature<Boolean>> = emptyMap(),
    val eq: Feature<Int> = Unknown,
    val bass: Feature<Tl.Bass> = Unknown,
    val volumeBoost: Feature<Boolean> = Unknown,
    val keys: Feature<List<Tl.Key>> = Unknown,
    val canFind: Boolean = false,
    val customEqs: Feature<List<CustomEq>> = Unknown,
    val noiseCycle: Feature<NoiseCycle> = Unknown,
    val hosts: Feature<List<Host>> = Unknown,
    val canFitTest: Boolean = false,
    /** The headset's own switch for "find my phone". */
    val findPhone: Feature<Boolean> = Unknown,
    val fitTest: FitTest = FitTest.Idle,
)

/**
 * Feature operations on one realme headset. Blocking: call from a single background thread.
 * Every setter returns null on success, otherwise what went wrong, and leaves [state]
 * holding what the headset reports rather than what was asked for.
 */
class RealmeHeadset(
    val profile: RealmeProfile,
    private val send: (Int, ByteArray) -> ByteArray?,
    private val publish: (HeadsetState) -> Unit,
) {
    private var caps: Set<Int> = emptySet()
    /** The mode the headset announced last. */
    @Volatile private var announced: AncMode? = null
    @Volatile var state = HeadsetState()
        private set

    private fun update(change: (HeadsetState) -> HeadsetState) {
        // Published inside the lock so two threads cannot deliver states out of order.
        synchronized(this) {
            state = change(state)
            publish(state)
        }
    }

    private fun <T : Any> read(cmd: Int, data: ByteArray = ByteArray(0), parse: (ByteArray) -> T?): Feature<T> {
        if (cmd !in caps) return Unsupported
        val reply = send(cmd, data) ?: return Unavailable
        return parse(reply)?.let { Value(it) } ?: Unavailable
    }

    /** False if the headset did not answer the capability query. */
    fun refresh(): Boolean {
        caps = Tl.greet(send) ?: return false
        update { it.copy(canFind = Tl.FIND_BUDS in caps, canFitTest = Tl.FIT_TEST in caps) }
        read(Tl.VERSIONS, parse = Tl::firmware).let { v -> update { it.copy(firmware = v) } }
        readBattery()
        readAnc()
        readNoiseCycle()
        readSwitches()
        readFindPhone()
        readEq()
        readCustomEqs()
        readBass()
        readVolumeBoost()
        readKeys()
        readHosts()
        registerEvents()
        return true
    }

    private fun registerEvents() {
        val known = listOfNotNull(
            Tl.BATTERY_EVENT.takeIf { Tl.BATTERY in caps },
            EVENT_ANC.takeIf { profile.hasAnc && Tl.ANC in caps },
            EVENT_FIT.takeIf { Tl.FIT_TEST in caps },
            EVENT_HOSTS.takeIf { Tl.HOSTS in caps },
        )
        Tl.subscribe(caps, known, send)
    }

    private fun readBattery() = read(Tl.BATTERY, parse = Tl::battery).let { v -> update { it.copy(battery = v) } }

    private fun readAnc() {
        val v = if (!profile.hasAnc) Unsupported
        else read(Tl.ANC, byteArrayOf(1, 1)) { d -> Tl.anc(d)?.takeIf { it.action != 2 }?.let { profile.noise.mode(it.value) } }
        // OnePlus earbuds answer with the strength that Smart settled on, and only announce Smart itself.
        val smart = profile.noise == NoiseCode.ONEPLUS && announced == AncMode.NC_SMART && (v as? Value)?.value in profile.levels
        update { it.copy(anc = if (smart) Value(AncMode.NC_SMART) else v) }
    }

    private fun readNoiseCycle() {
        val v = if (!profile.hasAnc) Unsupported
        else read(Tl.ANC, byteArrayOf(2, 1)) { d -> Tl.anc(d)?.takeIf { it.action == 2 }?.let { profile.noise.cycle(it.value) } }
        update { it.copy(noiseCycle = v) }
    }

    private fun readCustomEqs() = read(Tl.CUSTOM_EQS, parse = Tl::customEqs).let { v -> update { it.copy(customEqs = v) } }
    private fun readHosts() = read(Tl.HOSTS, parse = Tl::hosts).let { v -> update { it.copy(hosts = v) } }

    private val customEqList get() = (state.customEqs as? Value)?.value

    private fun readSwitches() {
        val ids = profile.switches.map { it.id.toByte() }.toByteArray()
        val reply = read(Tl.SWITCHES, byteArrayOf(ids.size.toByte()) + ids, Tl::switches)
        // Only switches the headset actually reports are shown.
        val found = (reply as? Value)?.value.orEmpty()
        update { s -> s.copy(switches = profile.switches.filter { it.id in found }.associateWith { Value(found.getValue(it.id)) }) }
    }

    /** Asked for by itself, so a headset that does not know this switch can't spoil the reply about the others. */
    private fun readFindPhone() {
        val v = when (val reply = read(Tl.SWITCHES, byteArrayOf(1, Tl.FIND_PHONE_SWITCH.toByte()), Tl::switches)) {
            is Value -> reply.value[Tl.FIND_PHONE_SWITCH]?.let { Value(it) } ?: Unsupported
            else -> Unsupported
        }
        update { it.copy(findPhone = v) }
    }

    private fun readEq() {
        // Without their names the presets are of no use.
        val v = if (profile.presets.isEmpty()) Unsupported else read(Tl.EQ, parse = Tl::eq)
        update { it.copy(eq = v) }
    }
    private fun readVolumeBoost() = read(Tl.VOLUME_BOOST, parse = Tl::volumeBoost).let { v -> update { it.copy(volumeBoost = v) } }
    private fun readBass() {
        val v = if (profile.queriesBass) read(Tl.BASS, parse = Tl::bass) else Unsupported
        update { it.copy(bass = v) }
    }

    private fun readKeys() {
        val ids = byteArrayOf(1, 3, 4, 5, 6, 11, 12, 8, 13, 17, 31, 26, 27, 0)
        read(Tl.KEYS, byteArrayOf(ids.size.toByte()) + ids, Tl::keys).let { v -> update { it.copy(keys = v) } }
    }

    private fun write(cmd: Int, data: ByteArray): String? {
        if (cmd !in caps) return "Not supported by this headset"
        val reply = send(cmd, data) ?: return "No reply from the headset"
        val status = reply.firstOrNull()?.toInt() ?: return "Empty reply"
        return when (status) {
            0 -> null
            NOT_WORN -> "The headset refused. Wear it and try again."
            else -> "Rejected by the headset (status $status)"
        }
    }

    private fun observed(error: String?, matches: Boolean) =
        error ?: if (matches) null else "Accepted, but the headset still reports the old value"

    fun setAnc(mode: AncMode): String? {
        val type: Byte = if (profile.standardNoise) 1 else 2
        announced = null
        val error = write(Tl.SET_ANC, byteArrayOf(1, type) + profile.noise.bytes(mode))
        readAnc()
        // Some OnePlus earbuds say yes first and change a moment later.
        for (wait in listOf(300L, 600L)) {
            if (error != null || state.anc == Value(mode)) break
            Thread.sleep(wait)
            readAnc()
        }
        return observed(error, state.anc == Value(mode))
    }

    fun setSwitch(s: Switch, on: Boolean): String? {
        val error = write(Tl.SET_SWITCH, byteArrayOf(s.id.toByte(), if (on) 1 else 0))
        readSwitches()
        return observed(error, state.switches[s] == Value(on))
    }

    fun setFindPhone(on: Boolean): String? {
        val error = write(Tl.SET_SWITCH, byteArrayOf(Tl.FIND_PHONE_SWITCH.toByte(), if (on) 1 else 0))
        readFindPhone()
        return observed(error, state.findPhone == Value(on))
    }

    fun setEq(preset: Int): String? {
        val error = write(Tl.SET_EQ, byteArrayOf(preset.toByte()))
        readEq()
        readCustomEqs()
        return observed(error, state.eq == Value(preset) && customEqList?.none { it.selected } != false)
    }

    fun setBass(level: Int): String? {
        val current = (state.bass as? Value)?.value ?: return "Bass level has not been read"
        val target = current.copy(current = level.coerceIn(current.min, current.max))
        val error = write(Tl.SET_BASS, Tl.bassPayload(target))
        readBass()
        return observed(error, (state.bass as? Value)?.value?.current == target.current)
    }

    /** Makes everything louder. The caller warns about hearing damage first. */
    fun setVolumeBoost(on: Boolean): String? {
        val error = write(Tl.SET_VOLUME_BOOST, byteArrayOf(if (on) 1 else 0))
        readVolumeBoost()
        return observed(error, state.volumeBoost == Value(on))
    }

    fun setKey(key: Tl.Key): String? {
        val error = write(Tl.SET_KEYS, Tl.keyPayload(key))
        readKeys()
        return observed(error, (state.keys as? Value)?.value?.contains(key) == true)
    }

    /** Adds ([CustomEq.id] 0) or updates a custom equalizer, and makes it the active one. */
    fun saveCustomEq(wanted: CustomEq): String? {
        var eq = wanted
        if (Tl.SET_CUSTOM_EQ !in caps) return "Not supported by this headset"
        invalid(eq)?.let { return it }
        if (eq.id == 0) {
            if (customEqList == null) readCustomEqs()
            val saved = customEqList ?: return "Custom equalizers have not been read"
            // An earlier save whose reply was lost already added it: select that one, not a second copy.
            saved.firstOrNull { it.soundsLike(eq) }?.let { eq = it }
            if (eq.id == 0 && saved.size >= CustomEq.MAX_SAVED) return "The headset holds at most ${CustomEq.MAX_SAVED} custom equalizers"
        }
        val error = write(Tl.SET_CUSTOM_EQ, Tl.customEqPayload(if (eq.id == 0) 1 else 2, eq))
        readEq()
        readCustomEqs()
        // The list decides: the reply can be lost although the headset saved the equalizer.
        if (customEqList?.any { it.selected && it.soundsLike(eq) } == true) return null
        return observed(error, false)
    }

    /** Frequencies are left out: a headset may store its own band centres instead of the ones sent. */
    private fun CustomEq.soundsLike(other: CustomEq) = name == other.name && bands.map { it.db } == other.bands.map { it.db }

    private fun invalid(eq: CustomEq): String? = when {
        eq.name.isBlank() -> "Enter a name"
        // A longer name already on the headset, saved by another app, may stay as it is.
        eq.name.toByteArray(Charsets.UTF_8).size > CustomEq.MAX_NAME_BYTES &&
            customEqList?.none { it.id == eq.id && it.name == eq.name } != false -> "The name is too long"
        eq.id !in 0..255 || eq.bands.size !in 1..255 || eq.bands.any { it.frequency !in 0..0xFFFF } -> "Invalid equalizer"
        eq.min < -128 || eq.max > 127 || eq.bands.any { it.db !in eq.min..eq.max } -> "A band level is out of range"
        else -> null
    }

    fun deleteCustomEq(eq: CustomEq): String? {
        if (eq.id !in 1..255) return "This equalizer is not saved on the headset"
        val error = write(Tl.SET_CUSTOM_EQ, Tl.customEqPayload(3, eq))
        readEq()
        readCustomEqs()
        return observed(error, customEqList?.none { it.id == eq.id } == true)
    }

    /** Starts or cancels the test. The result arrives later in [HeadsetState.fitTest]. */
    fun fitTest(on: Boolean): String? {
        if (Tl.FIT_TEST !in caps) return "Not supported by this headset"
        // Set before sending: the result can arrive before this thread sees the reply.
        update { it.copy(fitTest = if (on) FitTest.Running else FitTest.Idle) }
        val error = write(Tl.FIT_TEST, byteArrayOf(if (on) 1 else 0))
        if (error != null) finishFitTest(FitTest.Idle)
        return error
    }

    private fun finishFitTest(result: FitTest) =
        update { if (it.fitTest == FitTest.Running) it.copy(fitTest = result) else it }

    fun setNoiseCycle(cycle: NoiseCycle): String? {
        if (!profile.hasAnc) return "Not supported by this headset"
        val type: Byte = if (profile.standardNoise) 1 else 2
        val error = write(Tl.SET_ANC, byteArrayOf(2, type, profile.noise.mask(cycle).toByte()))
        readNoiseCycle()
        return observed(error, state.noiseCycle == Value(cycle))
    }

    fun hostAction(host: Host, action: HostAction): String? {
        val payload = Tl.hostPayload(host.address, action) ?: return "Invalid device address"
        val error = write(Tl.HOST_ACTION, payload)
        readHosts()
        // Connecting finishes later, and a disconnected or forgotten device needs no further proof.
        if (action != HostAction.CONNECT) return error
        return observed(error, (state.hosts as? Value)?.value?.any { it.address.equals(host.address, true) } == true)
    }

    fun find(on: Boolean): String? = write(Tl.FIND_BUDS, byteArrayOf(if (on) 1 else 0))

    fun onNotify(d: ByteArray) {
        if (d.isEmpty()) return
        when (d[0]) {
            Tl.BATTERY_EVENT -> Tl.batteryList(d, 1)?.let { b -> update { it.copy(battery = Value(b)) } }
            EVENT_FIT -> Tl.fitResult(d)?.let(::finishFitTest)
            EVENT_HOSTS -> Tl.hostList(d, 1)?.let { l -> update { it.copy(hosts = Value(l)) } }
            EVENT_ANC -> {
                // Action 2 is the noise button's cycle, not the current mode.
                if (profile.hasAnc && d.size >= 4 && d[1] == 2.toByte()) {
                    profile.noise.cycle(Tl.noiseNumber(d, 3))?.let { c -> update { it.copy(noiseCycle = Value(c)) } }
                    return
                }
                // `event, type, value` or `event, action, type, value`; only action 1 is the current mode.
                val value = when {
                    d.size == 3 -> Tl.noiseNumber(d, 2)
                    d.size >= 4 && d[1] == 1.toByte() -> Tl.noiseNumber(d, 3)
                    else -> return
                }
                profile.noise.mode(value)?.let { m ->
                    announced = m
                    update { it.copy(anc = Value(m)) }
                }
            }
        }
    }

    /** Unsolicited packets other than notifications; they carry no status byte. */
    fun onEvent(cmd: Int, data: ByteArray) {
        when (cmd) {
            Tl.EQ_CHANGED -> if (data.size == 1) {
                // A custom equalizer is announced by its own id, which lies above the preset numbers.
                val active = data[0].toInt() and 0xFF
                update { s ->
                    val customs = (s.customEqs as? Value)?.let { l -> Value(l.value.map { it.copy(selected = it.id == active) }) }
                    s.copy(eq = if (s.eq == Unsupported) s.eq else Value(active), customEqs = customs ?: s.customEqs)
                }
            }
            Tl.CUSTOM_EQS_CHANGED -> Tl.customEqList(data, 0)?.let { l -> update { it.copy(customEqs = Value(l)) } }
        }
    }

    private companion object {
        const val EVENT_ANC: Byte = 3
        const val EVENT_FIT: Byte = 4
        const val EVENT_HOSTS: Byte = 6
        const val NOT_WORN = 14
    }
}
